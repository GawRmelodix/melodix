"""Roda o pipeline.py do PC dentro do navegador (Pyodide). Só troca o que não existe ali: abrir PDF (quem abre é o
PDF.js, na página), chamar outro programa e as bibliotecas em C que a leitura não precisa de verdade."""
import json
import math
import sys
import time
import types
from pathlib import Path

import numpy as np
from PIL import Image


def _falso(nome, **conteudo):
    m = types.ModuleType(nome)
    m.__dict__.update(conteudo)
    sys.modules[nome] = m


class _Poligono:
    """shapely: o RapidOCR só usa a área e o contorno de um retângulo."""

    def __init__(self, pontos):
        p = np.asarray(pontos, float).reshape(-1, 2)
        q = np.roll(p, -1, 0)
        self.area = abs(float((p[:, 0] * q[:, 1] - q[:, 0] * p[:, 1]).sum())) / 2
        self.length = float(np.hypot(*(p - q).T).sum())


class _Folga:
    """pyclipper: alarga o retângulo com cantos redondos. Só o retângulo em volta do resultado é usado depois."""

    def AddPath(self, pontos, *_):
        self.pontos = np.asarray(pontos).astype(int).reshape(-1, 2)

    def Execute(self, d):
        a = np.arange(0, 2 * math.pi, math.pi / 90)
        volta = np.stack([np.cos(a), np.sin(a)], 1) * d
        return [np.rint((self.pontos[:, None] + volta[None]).reshape(-1, 2)).astype(int).tolist()]


class _SemRede:
    class exceptions:
        RequestException = ConnectionError = OSError
    ConnectionError = OSError


_falso("shapely")
_falso("shapely.geometry", Polygon=_Poligono)
_falso("pyclipper", PyclipperOffset=_Folga, JT_ROUND=1, ET_CLOSEDPOLYGON=0)
_falso("pypdfium2")
_falso("pymupdf")
_falso("requests", exceptions=_SemRede.exceptions, ConnectionError=OSError, get=None, Session=None)

from homr import main as homr, staff_dewarping, staff_parsing  # noqa: E402
from homr.segmentation import inference_segnet as segnet  # noqa: E402
from homr.transformer import decoder_inference as decoder  # noqa: E402
from homr.transformer.vocabulary import EncodedSymbol  # noqa: E402
from homr.music_xml_generator import XmlGeneratorArguments  # noqa: E402
from rapidocr.inference_engine.base import InferSession  # noqa: E402

import rapidocr  # noqa: E402
from rapidocr.utils.download_file import DownloadFile  # noqa: E402

from scripts import andamento, instrumentos, pipeline  # noqa: E402

InferSession._verify_model = staticmethod(lambda *_: None)      # os modelos já chegam prontos pelo leitor.js
DownloadFile.run = classmethod(lambda *_: None)
_ocr_params = {}
RAMOS = 1               # quantos pedaços da página são lidos ao mesmo tempo (o leitor.js decide pelo aparelho)
NATIVO = False          # app Android com o Nucleo.java
LENTO = 75              # uma leitura mais demorada que isso (s): aparelho fraco, sem releituras
PDFS = {}               # nome -> {"paginas": [png], "textos": [str], "origem": fração ou None}
gasto = {"leituras": 0, "tempo": 0.0, "puladas": 0, "sem_texto": 0}
_extrair = homr.extract
homr.extract = lambda *a, **k: _extrair(*a, **{**k, "batch_size": 1 if RAMOS > 1 else 2})      # menos memória, mesmo resultado
_config = homr.ProcessingConfig(False, False, False, False, -1, False, False, False, False)


def ter_pressa():
    """Celular: reler os trechos difíceis triplicaria a espera, então lê cada página uma vez só."""
    global LENTO
    LENTO = -1


def economizar():
    """Aparelho com pouca memória: procura os textos numa cópia menor e corta a imagem em lotes menores."""
    homr.extract = lambda *a, **k: _extrair(*a, **{**k, "batch_size": 1})
    _ocr_params["Global.max_side_len"] = 1280
    completo = rapidocr.RapidOCR
    rapidocr.RapidOCR = lambda params=None: completo(params={**(params or {}), **_ocr_params})


def transcribe(png, outdir):
    outdir.mkdir(parents=True)
    local = outdir / Path(png).name
    local.write_bytes(Path(png).read_bytes())
    t = time.time()
    try:
        return Path(homr.process_image(str(local), _config, XmlGeneratorArguments(False, None, None)))
    except homr.NoStaffDetectedError:
        return None
    finally:
        gasto["leituras"] += 1
        gasto["tempo"] += time.time() - t


def _ler_texto(img):
    try:
        return _ler_texto_original(img)
    except Exception:
        gasto["sem_texto"] += 1
        raise


def _aparelho_lento():
    return LENTO < 0 or gasto["leituras"] and gasto["tempo"] / gasto["leituras"] > LENTO


def _melhor(png, xml, base, fifths, bar=4):
    if _aparelho_lento():
        try:
            defeitos = pipeline._nota_leitura(xml, fifths, bar)[0]
        except Exception:
            defeitos = 1
        gasto["puladas"] += bool(defeitos)
        return xml
    return _melhor_original(png, xml, base, fifths, bar)


def _extras(png, base):
    if _aparelho_lento():
        gasto["puladas"] += 1
        return []
    return _extras_original(png, base)


def _ler(caminho):
    nome = Path(caminho).name
    if nome not in PDFS:
        yield from _ler_original(caminho)
        return
    for n, png in enumerate(PDFS[nome]["paginas"], 1):
        with Image.open(png) as img:
            g = np.array(img.convert("L"))
        yield f"{nome} p.{n}", 255 - g if (g > 128).mean() < .5 else g, True


def _bpm_do_pdf(files):
    for f in files:
        for texto in PDFS.get(Path(f).name, {}).get("textos", []):
            achou = pipeline.re.search(r"(?:^|[♩\ue000-\uf8ff])\s*=\s*(\d{2,3})\b", texto, pipeline.re.M)
            if achou and 30 <= int(achou[1]) <= 300:
                return int(achou[1])
    return None


def _px_origem(caminho, largura):
    return PDFS[Path(caminho).name]["origem"]


def _topo_b64(caminho):
    pdf = PDFS.get(Path(caminho).name)
    return _topo_original(pdf["paginas"][0] if pdf else caminho)


_ler_texto_original, andamento._ler_texto = andamento._ler_texto, _ler_texto
_ler_original, _topo_original = pipeline._ler, pipeline._topo_b64
_melhor_original, _extras_original = pipeline._melhor_leitura, pipeline._leituras_extras
pipeline._ler, pipeline._bpm_do_pdf = _ler, _bpm_do_pdf
pipeline._px_origem, pipeline._topo_b64 = _px_origem, _topo_b64
pipeline._melhor_leitura, pipeline._leituras_extras = _melhor, _extras


def _decodificar(self, start_tokens, nonote_tokens, **k):
    """O mesmo que ScoreDecoder.generate: quem repete nota a nota é o modelos.js, e aqui os números viram símbolos."""
    from js import melodixModelos
    from pyodide.ffi import run_sync, to_js
    contexto = np.ascontiguousarray(k["context"])
    if self.fp16 or contexto.dtype != np.float32 or contexto.shape[0] != 1 or start_tokens.tolist() != [[1]] or nonote_tokens.tolist() != [[0]]:
        return _decodificar_original(self, start_tokens, nonote_tokens, **k)
    c = self.config
    r = run_sync(melodixModelos.decodificar(self.net.id, to_js(contexto.reshape(-1)), to_js(list(contexto.shape)), c.decoder_depth,
                                            c.decoder_heads, c.decoder_dim // c.decoder_heads, self.max_seq_len, self.eos_token))
    lidos = np.array(r.lidos.to_py(), dtype=np.int64).reshape(-1, 6)
    if not len(lidos):
        return []
    atencao = np.empty(r.atencao.length, np.float32)
    r.atencao.assign_to(atencao)
    atencao = atencao.reshape(len(lidos), *r.formato.to_py())
    um = lambda valor, tabela: decoder.detokenize(np.array([[valor]]), tabela)[0]
    return [EncodedSymbol(rhythm=um(a, self.inv_rhythm_vocab), pitch=um(b, self.inv_pitch_vocab), lift=um(s, self.inv_lift_vocab),
                          position=um(d, self.inv_position_vocab), articulation=um(e, self.inv_articulation_vocab),
                          slur=um(g, self.inv_slur_vocab), coordinates=atencao[i]) for i, (a, b, s, d, e, g) in enumerate(lidos)]


_decodificar_original, decoder.ScoreDecoder.generate = decoder.ScoreDecoder.generate, _decodificar


def _achar_triangulo(self, points):
    """O mesmo que find_simplex do HOMR (o primeiro triângulo que contém o ponto), com todos testados de uma vez."""
    points = np.atleast_2d(points)
    saida = np.full(len(points), -1, dtype=np.int32)
    if self.simplices is None or len(self.simplices) == 0:
        return saida
    lados = getattr(self, "_lados", None)
    if lados is None:
        t = self.points[self.simplices]
        (x0, y0), (x1, y1), (x2, y2) = (t[:, k].T for k in range(3))
        d = (y1 - y2) * (x0 - x2) + (x2 - x1) * (y0 - y2)
        lados = self._lados = (y1 - y2, x2 - x1, y2 - y0, x0 - x2, x2, y2, d, ~(abs(d) < 1e-10))
    ya, xa, yb, xb, x2, y2, d, serve = lados
    for i, (x, y) in enumerate(points):
        with np.errstate(all="ignore"):
            a = (ya * (x - x2) + xa * (y - y2)) / d
            b = (yb * (x - x2) + xb * (y - y2)) / d
            dentro = serve & (a >= -1e-10) & (b >= -1e-10) & (1 - a - b >= -1e-10)
        k = int(dentro.argmax())
        if dentro[k]:
            saida[i] = k
    return saida


staff_dewarping.DelaunayTriangulation.find_simplex = _achar_triangulo


# ---- vários pedaços ao mesmo tempo: as contas são as mesmas, só a espera diminui ----
def _varios(funcao, n):
    """[(resultado, erro)] de funcao(0) ... funcao(n - 1), até RAMOS por vez."""
    saidas = [None] * n

    def uma(i):
        try:
            saidas[i] = (funcao(i), None)
        except Exception as e:
            saidas[i] = (None, e)
    if RAMOS < 2 or n < 2:
        for i in range(n):
            uma(i)
        return saidas
    from js import melodixModelos
    from pyodide.ffi import create_proxy, run_sync
    ponte = create_proxy(uma)
    try:
        run_sync(melodixModelos.varios(ponte, n))
    finally:
        ponte.destroy()
    return saidas


def _adiantar(funcao, modulo, nome, antes=lambda: None):
    """`funcao` chama modulo.nome um pedaço por vez. Aqui ela passa uma vez só anotando os pedidos, eles rodam
    juntos e a segunda passada, a que vale, recebe cada resposta na ordem."""
    def nova(*a, **k):
        if RAMOS < 2:
            return funcao(*a, **k)
        real, pedidos = getattr(modulo, nome), []

        def anotar(*x, **y):
            pedidos.append((x, y))
            return []
        setattr(modulo, nome, anotar)
        try:
            funcao(*a, **k)
        except Exception:
            pass                        # se for erro de verdade, aparece na segunda passada
        finally:
            setattr(modulo, nome, real)
        if len(pedidos) < 2:
            return funcao(*a, **k)
        try:
            antes()
        except Exception:
            return funcao(*a, **k)
        prontos = iter(_varios(lambda i: real(*pedidos[i][0], **pedidos[i][1]), len(pedidos)))

        def entregar(*x, **y):
            r = next(prontos, None)
            if r is None:
                return real(*x, **y)
            if r[1] is not None:
                raise r[1]
            return r[0]
        setattr(modulo, nome, entregar)
        try:
            return funcao(*a, **k)
        finally:
            setattr(modulo, nome, real)
    return nova


def _ocr_leve():
    """O RapidOCR amplia toda faixa estreita até 736 pontos de altura; com 480 ele acha as mesmas marcas em metade do tempo (com 320 já perde algumas)."""
    return rapidocr.RapidOCR(params={"Det.limit_side_len": 480, **_ocr_params})


def _abrir_ocr():
    """O RapidOCR abre os modelos com uma trava: dois pedaços abrindo juntos ficariam presos para sempre."""
    if andamento._ocr is None:
        andamento._ocr = _ocr_leve()
    for abrir in (andamento._ocr._load_det_model, andamento._ocr._load_cls_model, andamento._ocr._load_rec_model):
        abrir()


def _inferencia(image_org, use_gpu_inference, batch_size, step_size, win_size):
    """O mesmo que segnet.inference, com os lotes divididos entre os ramos."""
    if step_size < 0 or RAMOS < 2 and not NATIVO:
        return _inferencia_original(image_org, use_gpu_inference, batch_size, step_size, win_size)
    if segnet._segnet_inference is None:
        segnet._segnet_inference = segnet.Segnet(use_gpu_inference)
    imagem = np.transpose(segnet.cv2.cvtColor(image_org, segnet.cv2.COLOR_GRAY2BGR), (2, 0, 1)).astype(np.float32)
    _, h, w = imagem.shape
    cantos = [(min(y, h - win_size), min(x, w - win_size)) for y in range(0, max(h, win_size), step_size)
              for x in range(0, max(w, win_size), step_size)]

    def lote(i):
        parte = cantos[i * batch_size:(i + 1) * batch_size]
        saida = segnet._segnet_inference.run(np.stack([segnet.extract_patch(imagem, y, x, win_size) for y, x in parte], axis=0))
        return [s if s.ndim == 2 else np.argmax(s, axis=0) for s in saida]      # no app Android a classe de cada ponto já vem escolhida
    dados = []
    for r, erro in _varios(lote, -(-len(cantos) // batch_size)):
        if erro is not None:
            raise erro
        dados += r
    junto = segnet.merge_patches(dados, (int(image_org.shape[0]), int(image_org.shape[1])), win_size, step_size)
    hastes, cabecas, claves, pautas, simbolos = ((junto == k).astype(np.uint8) for k in range(1, 6))
    return pautas, simbolos, hastes, cabecas, claves


def _conferir(paginas):
    """Confere se é de piano (e já procura o BPM da primeira página) com as páginas já na linha de montagem."""
    global _bpm_pronto, RAMOS
    _bpm_pronto = None
    _prontas.clear()
    try:
        _abrir_ocr()
    except Exception:
        RAMOS = 1                       # sem o OCR aberto antes, dois pedaços juntos poderiam travar
        return _conferir_original(paginas)
    if RAMOS < 2:
        return _conferir_original(paginas)
    from js import melodixModelos
    melodixModelos.reservar(True)
    _comecar(paginas)                   # se não for de piano, a página encerra o leitor e isto para junto
    if _primeiro and not _bpm_do_pdf(_primeiro):
        (r, erro), _bpm_pronto = _varios(lambda i: _bpm_original(_primeiro[0]) if i else _conferir_original(paginas), 2)
    else:
        (r, erro), = _varios(lambda i: _conferir_original(paginas), 1)
    melodixModelos.reservar(False)
    if erro is not None:
        raise erro
    return r


def _comecar(paginas):
    """Começa a ler todas as metades de página de uma vez; o pipeline depois busca cada uma na ordem."""
    from js import melodixModelos
    from pyodide.ffi import create_proxy
    partes = [Path(parte) for png in paginas for parte in pipeline._dividir(Path(png))]
    if not partes:
        return
    for parte in partes:
        _prontas[parte.name] = {}

    def uma(i):
        parte, fim = partes[i], _prontas[partes[i].name]
        try:
            fim["xml"] = _transcrever(parte, parte.parent / f"adiantada{i:04d}")
        except Exception as e:
            fim["erro"] = e
            return
        if fim["xml"] is not None:
            fim["marcas"] = _marcas_original(parte)
    # a ponte fica viva até o fim da leitura: quem a usa continua rodando depois que esta função volta
    _pontes.append(create_proxy(uma))
    _pontes.append(melodixModelos.varios(_pontes[-1], len(partes)))


def _esperar(png, chave):
    """Resultado adiantado de `png`, ou None se ele não entrou na linha de montagem."""
    fim = _prontas.get(Path(png).name)
    if fim is None:
        return None
    import asyncio
    from pyodide.ffi import run_sync
    while chave not in fim and "erro" not in fim:
        run_sync(asyncio.sleep(.03))
    return fim


def _transcribe(png, outdir):
    fim = _esperar(png, "xml")
    if fim is None:
        return _transcrever(png, outdir)
    if "erro" in fim:
        raise fim["erro"]
    return fim["xml"]


def _marcas(caminho):
    fim = _prontas.get(Path(caminho).name)
    if not fim or fim.get("xml") is None:
        return _marcas_original(caminho)
    return _esperar(caminho, "marcas")["marcas"]


def _bpm_ocr(caminho):
    if _bpm_pronto and _primeiro and caminho == _primeiro[0] and _bpm_pronto[1] is None:
        return _bpm_pronto[0]
    return _bpm_original(caminho)


_primeiro, _bpm_pronto = [], None
_prontas, _pontes = {}, []
_transcrever, pipeline.transcribe = transcribe, _transcribe
_marcas_original, pipeline._marcas_de_andamento = pipeline._marcas_de_andamento, _marcas
_inferencia_original, segnet.inference = segnet.inference, _inferencia
_conferir_original, instrumentos.conferir = instrumentos.conferir, _conferir
_bpm_original, pipeline._bpm_ocr = pipeline._bpm_ocr, _bpm_ocr
homr.parse_staffs = _adiantar(homr.parse_staffs, staff_parsing, "parse_staff_image")
andamento.ler_marcas = _adiantar(andamento.ler_marcas, andamento, "_ler_texto", _abrir_ocr)


def ler(arquivos, progresso):
    """arquivos: caminhos na ordem escolhida. Devolve JSON {avisos, andamento, paginas} e grava /tmp/saida.mid."""
    guardado = {}
    _primeiro[:] = arquivos[:1]

    def fica_no_midi(mids, *_):           # o .ahk/.mid final quem monta é o motor.js, igual para MIDI e partitura
        m = pipeline.mido.MidiFile(mids[0])
        for faixa in m.tracks:
            for msg in faixa:
                if msg.type == "set_tempo":     # partitura toca 5% mais devagar, como no PC
                    msg.tempo = min(0xFFFFFF, round(msg.tempo * 1.05))
        m.save("/tmp/saida.mid")
        return Path("/tmp/saida.mid"), guardado
    pipeline.midi_to_ahk = fica_no_midi
    pipeline._entregar = lambda out, avisos: (out, None)
    try:
        _, info = pipeline.convert(arquivos, progress=lambda f, m="": progresso(float(f), m), model=None)
    except instrumentos.NaoEhPiano as e:
        return json.dumps({"erro": str(e), "piano": False})
    except RuntimeError as e:
        return json.dumps({"erro": str(e)})
    avisos = info["avisos"]
    if gasto["sem_texto"]:
        avisos.append("Não consegui ler os textos da partitura: confira o BPM e se ela é mesmo de piano.")
    if gasto["puladas"]:
        avisos.append("No celular eu leio cada página uma vez só, para ser rápido. O Melodix do PC confere de novo os trechos difíceis.")
    return json.dumps({"avisos": avisos, "andamento": info["andamento"], "paginas": info["paginas"], "leituras": gasto["leituras"],
                       "media": round(gasto["tempo"] / max(1, gasto["leituras"]), 1)})
