"""Histórico do PC: tudo que a pessoa converte, junto das músicas do test drive.

Fica fora da pasta do programa, para não sumir quando ela troca de versão. O nome da pasta de cada música sai do
arquivo de origem: converter o mesmo arquivo com outro nome ou BPM troca a linha, sem repetir."""
import hashlib
import json
import os
import re
import shutil
import tempfile
import threading
import time
from pathlib import Path

from starlette.concurrency import run_in_threadpool
from starlette.responses import JSONResponse, Response
from starlette.routing import Route

import registro
from personalizar import _corpo, _da_tela
from scripts import previa
from versao import BASE

PASTA = Path(os.environ.get("LOCALAPPDATA") or Path.home()) / "Melodix" / "historico"
TESTES = sorted((BASE / "testes").glob("*.ahk"))        # "1 Nome da música.ahk": o número só dá a ordem
LIMITE = 500                                            # as favoritas e as do test drive não contam e nunca saem
_trava = threading.RLock()
MOTOR = Path(previa.__file__).with_name("base_legato.ahk")
CIFRA = re.compile(r'Sheet := "\n\(\n(.*?)\n\)"', re.S)
NOTAS = ("C", "C#", "D", "D#", "E", "F", "F#", "G", "G#", "A", "A#", "B")
SIMBOLOS = {"!": "1", "@": "2", "$": "4", "%": "5", "^": "6", "*": "8", "(": "9"}


def titulos_de_teste():
    return [t.stem[2:] for t in TESTES]


def identidade(arquivos):
    soma = hashlib.sha256()
    for a in arquivos:
        soma.update(hashlib.sha256(Path(a).read_bytes()).digest())
    return soma.hexdigest()[:24]


def _ler():
    try:
        dados = json.loads((PASTA / "lista.json").read_text(encoding="utf-8"))
        return _com_as_de_teste([m for m in dados if isinstance(m, dict) and re.fullmatch(r"\w{1,40}", str(m.get("id")))
                                 and all(isinstance(m.get(k), int) for k in ("notas", "dura", "quando")) and isinstance(m.get("titulo"), str)])
    except FileNotFoundError:
        pass
    except (ValueError, TypeError):                     # arquivo ocupado (OSError) nao passa por aqui: nao pode zerar a lista
        registro.erro("Lista do histórico ilegível")
        try:                                            # fica guardada, para não apagar nada por engano
            os.replace(PASTA / "lista.json", PASTA / "lista.estragada.json")
        except OSError:
            pass
    return _com_as_de_teste([])


def _com_as_de_teste(lista):
    """As do test drive ficam sempre na lista, no fim: não têm lixeira nem saem quando ela enche."""
    tem, mudou = {m["id"]: m for m in lista}, False
    for n, arquivo in enumerate(TESTES):
        id_, quando = f"teste{n + 1}", 100 - n
        if id_ not in tem:
            lista.append(_guardar_arquivo(id_, arquivo, arquivo.stem[2:]) | {"quando": quando, "teste": True})
            mudou = True
        elif tem[id_]["quando"] != quando or not tem[id_].get("teste"):
            tem[id_].update(quando=quando, teste=True)
            mudou = True
    if mudou:
        _gravar(lista)
    return lista


def _gravar(lista):
    PASTA.mkdir(parents=True, exist_ok=True)
    novo = PASTA / "lista.novo"
    novo.write_text(json.dumps(lista, ensure_ascii=False), encoding="utf-8")
    os.replace(novo, PASTA / "lista.json")


def _guardar_arquivo(id_, origem, titulo):
    notas = previa.ler(origem)
    pasta = PASTA / id_
    pasta.mkdir(parents=True, exist_ok=True)
    nome = f"{titulo}.ahk"
    shutil.copy(origem, pasta / nome)
    for velho in pasta.glob("*.ahk"):                   # o mesmo arquivo convertido antes com outro nome
        if velho.name != nome:
            velho.unlink(missing_ok=True)
    return {"id": id_, "titulo": titulo, "notas": len(notas), "dura": max(n[2] for n in notas),
            "quando": int(time.time() * 1000), "favorita": False, "teste": False}


def _de_teclas(cifra, ajuste):
    """O formato mais antigo traz as teclas do jogo, com um tempo por toque ("@170", "[4qe] 8 q ~500 -"). Devolve
    em notas, com as mesmas esperas que aquele script fazia."""
    batida, segura, linhas, resto = ajuste("Beat", 170), round(ajuste("HoldMs", 70)), [], 0.0
    for linha in map(str.strip, cifra.split("\n")):
        if re.match(r"@\d+$", linha):
            batida = int(linha[1:])
            continue
        if linha.startswith(("***", "!pause")):
            continue
        saida = ""
        for tok in linha.split():
            if re.fullmatch(r"~\d+", tok):
                espera = int(tok[1:])
            elif tok == "-":
                espera = batida * ajuste("DashFactor", 1)
            else:
                teclas, notas, pretas = tok.strip("[]"), "", 0
                for c in teclas:
                    fisica = SIMBOLOS.get(c, c.lower())
                    if (i := previa.BRANCAS.find(fisica)) >= 0:
                        preta = fisica != c
                        pretas += preta
                        altura = 36 + i // 7 * 12 + (0, 2, 4, 5, 7, 9, 11)[i % 7] + preta
                        notas += f"{NOTAS[altura % 12]}{altura // 12 - 1}/{segura}"
                if notas:
                    saida += f"[{notas}]"
                espera = batida + segura + pretas * 2 * ajuste("ShiftGap", 12) + (len(teclas) * ajuste("ChordGap", 12) if len(teclas) > 1 else 0)
            espera += resto
            resto = espera - round(espera)
            saida += f"~{round(espera)}"
        linhas.append(saida)
    return "\n".join(linhas)


def _montar(caminho):
    """Só as notas de um .ahk qualquer deste tipo, dentro do motor atual: os antigos passam a tocar igual aos novos,
    e nenhum outro comando de um arquivo baixado vem junto."""
    texto = Path(caminho).read_text(encoding="utf-8-sig", errors="replace").replace("\r\n", "\n")
    cifra = CIFRA.search(texto)
    antigo = re.search(r"(?m)^Beat\s*:=", texto)
    if not cifra or not antigo and not re.search(r"(?m)^TimeScale\s*:=", texto):
        raise RuntimeError("Esse .ahk não tem a música num formato que o Melodix lê.")

    def ajuste(nome, padrao):
        valor = re.search(rf"(?m)^{nome}\s*:=\s*([\d.]+)", texto)
        return float(valor[1]) if valor else padrao
    escala, fracao = ajuste("TimeScale", 1), ajuste("DurFrac", 1)
    toque_curto = re.search(r"(?mi)^UseDuration\s*:=\s*false", texto)
    so_notas, resto = [], 0.0
    for p in re.finditer(r"~(\d+)|\[([^\]\n]*)\]|[A-G]#?\d(?:/\d+)?|(\n)", _de_teclas(cifra[1], ajuste) if antigo else cifra[1]):
        if p[3]:
            so_notas.append("\n")
        elif p[1]:                                      # o que o arredondamento tira de uma espera vai para a próxima
            espera = int(p[1]) * escala + resto
            resto = espera - round(espera)
            so_notas.append(f"~{round(espera)}")
        else:
            notas = [f"{a}{b}{c}/{round(ajuste('HoldMs', 70)) if toque_curto or not d else max(40, round(int(d) * escala * fracao))}"
                     for a, b, c, d in previa.NOTA.findall(p[2] if p[2] is not None else p[0])]
            so_notas.append(f"[{''.join(notas)}]" if len(notas) != 1 else notas[0])
    titulo = re.sub(r"[\s_]+", " ", re.sub(r"\s*\(\d+\)$|\s*-\s*legato$", "", Path(caminho).stem, flags=re.I)).strip()[:120] or "Música"
    novo = CIFRA.sub(lambda _: 'Sheet := "\n(\n' + "".join(so_notas) + '\n)"', MOTOR.read_text(encoding="utf-8-sig").replace("\r\n", "\n"))
    novo = re.sub(r"(?m)^(MaxKeysPerSec\s*:=\s*)\d+", lambda x: x[1] + str(round(ajuste("MaxKeysPerSec", 0))), novo)
    novo = re.sub(r";  Cifra gerada do.*?;  Final: o ultimo acorde soa a duracao escrita \(v8\.1\)\.\n",
                  lambda _: f";  Cifra gerada de {titulo} - motor v8.1 legato (DurFrac 1.0)\n", novo, flags=re.S)
    novo = re.sub(r"Piano v8\.1 legato \(.*?\) carregado!", lambda _: "Piano v8.1 legato (" + titulo.replace("`", "").replace(";", ",") + ") carregado!", novo)
    return titulo, novo


def importar(arquivos):
    """Põe .ahk prontos na lista. Devolve (quantos entraram, [nomes dos que não deu para ler])."""
    entraram, ruins = 0, []
    with tempfile.TemporaryDirectory() as pasta:
        for n, a in enumerate(sorted(arquivos, key=lambda x: Path(x).name.lower(), reverse=True)):
            try:
                titulo, texto = _montar(a)
                pronto = Path(pasta) / str(n) / f"{titulo}.ahk"
                pronto.parent.mkdir()
                pronto.write_text(texto, encoding="utf-8-sig", newline="\r\n")
                if guardar(identidade([a]), pronto):
                    entraram += 1
                    continue
            except Exception as e:
                registro.anotar(f"Não li {Path(a).name}: {type(e).__name__}: {e}")
            ruins.append(Path(a).name)
    return entraram, ruins[::-1]


def apagar(id_):
    """Sai só do Melodix: o arquivo de onde a música veio continua onde está."""
    with _trava:
        musicas = _ler()
        achou = next((m for m in musicas if m["id"] == id_ and not m.get("teste")), None)
        if achou:
            _gravar([m for m in musicas if m is not achou])
            shutil.rmtree(PASTA / id_, ignore_errors=True)
        return bool(achou)


def guardar(id_, arquivo):
    """Não pode atrapalhar a conversão: se falhar, só anota."""
    try:
        with _trava:
            lista = _ler()
            antes = next((m for m in lista if m["id"] == id_), None)
            titulo = re.sub(r" \(\d+\)$", "", Path(arquivo).stem)       # o "(2)" é só da pasta saida
            nova = _guardar_arquivo(id_, arquivo, titulo)
            nova["favorita"] = bool(antes and antes.get("favorita"))
            lista = [nova, *(m for m in lista if m["id"] != id_)]
            comuns = sorted((m for m in lista if not m.get("favorita") and not m.get("teste")), key=lambda m: -m["quando"])
            saem = {m["id"] for m in comuns[LIMITE:]}
            _gravar([m for m in lista if m["id"] not in saem])
            for velha in saem:
                shutil.rmtree(PASTA / velha, ignore_errors=True)
            return True
    except Exception:
        registro.erro("Não guardei no histórico")
        return False


def lista():
    """As favoritas em cima; em cada parte, da mais nova para a mais antiga."""
    with _trava:
        return sorted(_ler(), key=lambda m: (not m.get("favorita"), -m["quando"]))


def favoritar(id_, sim):
    with _trava:
        musicas = _ler()
        achou = next((m for m in musicas if m["id"] == id_), None)
        if achou:
            achou["favorita"] = sim
            _gravar(musicas)
        return bool(achou)


def abrir(id_):
    """(música, caminho do .ahk), ou None se ela não existe mais."""
    with _trava:
        m = next((x for x in _ler() if x["id"] == id_), None)
        achado = next((PASTA / id_).glob("*.ahk"), None) if m else None
        n = int(id_[5:]) if re.fullmatch(r"teste[1-9]", str(id_)) else 0
        if not achado and 0 < n <= len(TESTES):         # o test drive abre mesmo depois de ela sair da lista
            origem = TESTES[n - 1]
            m = _guardar_arquivo(id_, origem, origem.stem[2:]) | {"teste": True}
            achado = PASTA / id_ / f"{m['titulo']}.ahk"
        return (m, str(achado)) if achado else None


def ultima():
    """A última que a pessoa converteu: já vem pronta quando o programa abre."""
    with _trava:
        minhas = [m for m in _ler() if not m.get("teste")]
        return abrir(max(minhas, key=lambda m: m["quando"])["id"]) if minhas else None


async def _rota_lista(pedido):
    try:
        return JSONResponse(await run_in_threadpool(lista), headers={"Cache-Control": "no-store"})
    except Exception:
        registro.erro("Histórico não abriu")
        return Response(status_code=507)


async def _rota_favorita(pedido):
    if not _da_tela(pedido):
        return Response(status_code=403)
    corpo = await _corpo(pedido, 10)
    if corpo not in (b"true", b"false"):
        return Response(status_code=400)
    try:
        achou = await run_in_threadpool(favoritar, pedido.path_params["id"], corpo == b"true")
    except OSError as e:
        return Response(str(e), status_code=507)
    return Response(status_code=204 if achou else 404)


async def _rota_apagar(pedido):
    if not _da_tela(pedido):
        return Response(status_code=403)
    try:
        apagou = await run_in_threadpool(apagar, pedido.path_params["id"])
    except OSError as e:
        return Response(str(e), status_code=507)
    return Response(status_code=204 if apagou else 404)


ROTAS = [Route("/historico/musica/{id}", _rota_apagar, methods=["DELETE"]),
         Route("/historico/lista", _rota_lista, methods=["GET"]),
         Route("/historico/favorita/{id}", _rota_favorita, methods=["PUT"])]
