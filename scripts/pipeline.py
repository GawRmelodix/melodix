"""Print/PDF -> páginas limpas -> HOMR -> revisão Ollama (opcional) -> MIDI -> arrange_keys -> .ahk"""
import base64, copy, io, json, os, re, shutil, subprocess, sys, tempfile, time, zipfile
from fractions import Fraction
from pathlib import Path
import xml.etree.ElementTree as ET

import mido
import numpy as np
import pymupdf
import requests
from PIL import Image, ImageFilter, ImageOps

from scripts import andamento, instrumentos, midi

HERE = Path(__file__).resolve().parent
CONGELADO = getattr(sys, "frozen", False)
SAIDA = HERE.parent / "saida"          # no .exe: arquivos/saida
TPB = 480
LARGURA_FINAL = 2200          # entre 2000 e 2400 px, já contando a margem
MARGEM = 80                   # borda branca em cada lado
MAX_PIXELS = 40_000_000
Image.MAX_IMAGE_PIXELS = 150_000_000
OLLAMA = "http://localhost:11434/api"
SEM_OLLAMA = "Desativado (Apenas HOMR)"


def _http():
    s = requests.Session()
    s.trust_env = False       # nunca passa localhost por proxy
    return s


def ollama_models():
    try:
        r = _http().get(f"{OLLAMA}/tags", timeout=3)
        r.raise_for_status()
        return [m["name"] for m in r.json()["models"]]
    except Exception:
        return []


def eh_visao(nome):
    return re.search(r"vl\b|vl:|vision|llava|minicpm-v", nome or "", re.I) is not None


def modelo_visao(nomes):
    """Modelo de visão a usar por padrão (de preferência qwen*vl), ou None."""
    visao = [n for n in nomes if eh_visao(n)]
    return next((n for n in visao if re.search(r"qwen[\d.]*vl", n, re.I)), visao[0] if visao else None)


# ---------- 1. imagem ----------
# ---------- leitura ----------
def _remover_cursor(g, colorido):
    """Cursor de reprodução (linha vertical colorida, clara ou escura): reconstrói cada linha
    horizontal a partir dos vizinhos, para não cortar a pauta nem criar barra de compasso falsa."""
    h, w = g.shape
    esp = [p[4] for p in _pautas_pdf(g)]
    # maior que qualquer haste (~3,5 espaços), para não apagar nota destacada em cor
    minimo = max(40, int(7 * np.median(esp))) if esp else max(40, int(h * .1))
    linha = np.zeros(g.shape, bool)
    for x in np.flatnonzero(colorido.sum(0) >= minimo):
        for y0, y1 in _trechos(colorido[:, x], 6):      # vãos: cabeças de nota por cima do cursor
            if y1 - y0 >= minimo:
                linha[y0:y1, x] = True
    faixas = _trechos(linha.any(0), 2)
    for x0, x1 in faixas:
        if x1 - x0 > max(8, w // 80):                   # bloco largo é realce/barra, não cursor
            continue
        a, b = max(0, x0 - 2), min(w, x1 + 2)           # inclui a borda suavizada
        esq, dir_ = max(0, a - 1), min(w - 1, b)
        ys = np.flatnonzero(linha[:, x0:x1].any(1))
        peso = (np.arange(a, b) - esq) / max(1, dir_ - esq)
        g[ys, a:b] = np.rint(g[ys, esq, None] * (1 - peso) + g[ys, dir_, None].astype(float) * peso)
        colorido[ys, a:b] = False
    return g


def _cinza(img):
    """Cinza, já sem cursor/realce colorido (precisa ser feito antes de perder a cor)."""
    img = ImageOps.exif_transpose(img).convert("RGBA")
    fundo = Image.new("RGBA", img.size, "white")
    a = np.asarray(Image.alpha_composite(fundo, img).convert("RGB"))
    g = np.array(Image.fromarray(a).convert("L"))
    sat = a.max(axis=2).astype(np.int16) - a.min(axis=2)
    escuro = (g > 200).mean() < .2          # tema escuro: o cursor vira fundo, não branco
    colorido = sat > 50
    _remover_cursor(g, colorido)            # também altera `colorido`
    g[colorido & (g > 90)] = int(np.median(g)) if escuro else 255
    return g


def _ler(caminho):
    """Gera (nome, matriz cinza, é_pdf) para cada imagem ou página de PDF."""
    nome = Path(caminho).name
    try:
        if not nome.lower().endswith(".pdf"):
            with Image.open(caminho) as img:
                g = _cinza(img)
        else:
            doc = pymupdf.open(caminho)
            if doc.needs_pass:
                doc.close()
                raise ValueError("PDF protegido por senha")
    except Exception as e:
        raise RuntimeError(f"Não consegui abrir {nome}: {e}") from e
    if not nome.lower().endswith(".pdf"):
        yield nome, g, False
        return
    with doc:
        for n in range(1, len(doc) + 1):
            try:
                pag = doc[n - 1]
                z = min(4800 / pag.rect.width, 5000 / pag.rect.height)
                pix = pag.get_pixmap(matrix=pymupdf.Matrix(z, z), alpha=False)
                # PDF não tem cursor: sem o filtro de cor, que apagaria notas e sinais coloridos
                g = np.array(Image.frombytes("RGB", (pix.width, pix.height), pix.samples).convert("L"))
            except Exception as e:
                raise RuntimeError(f"Não consegui ler a página {n} de {nome}: {e}") from e
            yield f"{nome} p.{n}", 255 - g if (g > 128).mean() < .5 else g, True


def _px_origem(caminho, largura):
    """Fração de pixels reais por pixel renderizado, se a página for uma captura (imagem); senão None."""
    with pymupdf.open(caminho) as doc:
        for pag in doc:
            for im in pag.get_images():
                for r in pag.get_image_rects(im[0]):
                    if r.width > .8 * pag.rect.width:
                        return im[2] / (r.width * largura / pag.rect.width)
    return None


# ---------- detecção de pautas ----------
def _linhas(g):
    """Linhas horizontais finas e longas, mais escuras que o entorno: [y0, y1, x0, x1]."""
    h, w = g.shape
    k = max(3, w // 600)
    a = g.astype(np.int16)
    m = np.zeros(g.shape, bool)
    meio = a[k:-k]
    m[k:-k] = (a[:-2 * k] - meio > 25) & (a[2 * k:] - meio > 25)
    minimo, falha = max(60, int(w * .04)), max(12, int(w * .012))
    linhas, ativas = [], []
    for y in np.flatnonzero(m.sum(1) >= minimo // 2):
        xs = np.flatnonzero(m[y])
        ativas = [l for l in ativas if y - l[1] <= 2]
        for seg in np.split(xs, np.flatnonzero(np.diff(xs) > falha) + 1):
            x0, x1 = int(seg[0]), int(seg[-1])
            if x1 - x0 < minimo or len(seg) < (x1 - x0) * .5:
                continue
            for l in ativas:
                if min(x1, l[3]) - max(x0, l[2]) > .8 * min(x1 - x0, l[3] - l[2]):
                    l[1], l[2], l[3] = int(y), min(l[2], x0), max(l[3], x1)
                    break
            else:
                linhas.append([int(y), int(y), x0, x1])
                ativas.append(linhas[-1])
    return linhas


def _pautas(g):
    """Grupos de 5 linhas igualmente espaçadas: (x0, x1, y0, y1, espaço)."""
    if min(g.shape) < 100:
        return []
    ls = sorted(_linhas(g), key=lambda l: l[0] + l[1])
    y = [(l[0] + l[1]) / 2 for l in ls]
    usadas, pautas = set(), []

    def parecida(a, b):
        inter = min(a[3], b[3]) - max(a[2], b[2])
        return inter > .85 * max(a[3] - a[2], b[3] - b[2])

    for i, a in enumerate(ls):
        if i in usadas:
            continue
        cand = [j for j in range(i + 1, len(ls))
                if j not in usadas and 2 <= y[j] - y[i] <= g.shape[1] * .03 * 4 and parecida(a, ls[j])]
        for j in cand:
            s, grupo = y[j] - y[i], [i, j]
            for n in range(2, 5):
                alvo = y[grupo[-1]] + s
                perto = [c for c in cand if abs(y[c] - alvo) <= max(2, s * .25)]
                if not perto:
                    break
                grupo.append(min(perto, key=lambda c: abs(y[c] - alvo)))
            if len(grupo) == 5:
                usadas.update(grupo)
                pautas.append((min(ls[c][2] for c in grupo), max(ls[c][3] for c in grupo),
                               int(y[i]), int(y[grupo[-1]]), (y[grupo[-1]] - y[i]) / 4))
                break
    return pautas


# ---------- detecção das folhas brancas ----------
def _trechos(mascara, vao):
    """Intervalos [início, fim) verdadeiros, unindo vãos de até `vao` pixels."""
    trechos = []
    for i in np.flatnonzero(mascara):
        if trechos and i - trechos[-1][1] <= vao:
            trechos[-1][1] = int(i) + 1
        else:
            trechos.append([int(i), int(i) + 1])
    return trechos


def _folhas(g, modo):
    """Recortes das folhas claras, da esquerda para a direita, e quantas foram detectadas."""
    h, w = g.shape
    claro = g > 200
    fracao = claro.mean(0)          # parte clara de cada coluna de pixels
    if fracao.max() < .2:
        return [], 0
    colunas = [c for c in _trechos(fracao > fracao.max() * .6, 2) if c[1] - c[0] >= max(80, w * .12)]
    if not colunas:
        return [], 0
    detectadas = len(colunas)
    n = 1 if modo == "1" else int(modo) if modo in ("2", "3") else 0
    if n == 1 or (n and detectadas != n):
        cortes = np.linspace(colunas[0][0], colunas[-1][1], n + 1).astype(int)
        colunas = list(zip(cortes[:-1], cortes[1:]))
    folhas = []
    for x0, x1 in colunas:
        # linhas de pauta escurecem a fileira inteira: vãos pequenos são unidos
        linhas = _trechos(np.median(g[:, x0:x1], axis=1) > 200, max(8, h // 50))
        if not linhas:
            continue
        y0, y1 = max(linhas, key=lambda t: t[1] - t[0])
        if y1 - y0 >= 60:
            rec = g[y0:y1, x0:x1]
            folhas.append((rec, float(np.percentile(rec, 80))))
    return folhas, detectadas


# ---------- folhas dentro de uma página de PDF ----------
def _pautas_pdf(g):
    """Pautas por corridas horizontais longas. Funciona com linhas a poucos px uma da outra
    (PDF de tela com zoom baixo), onde _linhas/_pautas inventam pautas gigantes."""
    h, w = g.shape
    escuro = g < 215
    minimo = max(60, int(w * .05))
    segs = []                                   # [y0, y1, x0, x1]
    for y in np.flatnonzero(escuro.sum(1) >= minimo):
        d = np.diff(np.concatenate(([0], escuro[y].view(np.int8), [0])))
        for x0, x1 in zip(np.flatnonzero(d == 1), np.flatnonzero(d == -1)):
            if x1 - x0 < minimo:
                continue
            for s in segs:
                if y - s[1] <= 1 and min(x1, s[3]) - max(x0, s[2]) > .9 * min(x1 - x0, s[3] - s[2]):
                    if x1 - x0 > .5 * (s[3] - s[2]):    # curto: é barra de nota encostada na linha, não a linha
                        s[1], s[2], s[3] = int(y), min(s[2], int(x0)), max(s[3], int(x1))
                    break
            else:
                segs.append([int(y), int(y), int(x0), int(x1)])
    pautas, grupos = [], []                     # linhas com o mesmo início e fim
    for s in sorted(segs):
        for gr in grupos:
            if abs(gr[-1][2] - s[2]) < .01 * w and abs(gr[-1][3] - s[3]) < .01 * w:
                gr.append(s)
                break
        else:
            grupos.append([s])
    for gr in grupos:
        ys = [(s[0] + s[1]) / 2 for s in gr]
        i = 0
        while i + 4 < len(ys):
            v = np.diff(ys[i:i + 5])
            if v.max() - v.min() <= max(2, v.mean() * .3):
                pautas.append((min(s[2] for s in gr[i:i + 5]), max(s[3] for s in gr[i:i + 5]),
                               int(ys[i]), int(ys[i + 4]), float(v.mean())))
                i += 5
            else:
                i += 1
    return pautas


def _modo_efetivo(g, modo):
    """No automático, só paisagem (largura > 1,15 x altura) é separada em colunas."""
    h, w = g.shape
    return "1" if modo == "auto" and w <= h * 1.15 else modo


def _cortes_manuais(g, n):
    """Divide em n colunas: nos vãos entre pautas, se baterem com n; senão, em partes iguais."""
    w = g.shape[1]
    grupos = _colunas(_pautas_pdf(g) or _pautas(g), w, "auto")
    if len(grupos) == n:
        cortes = [0] + [(a[1] + b[0]) // 2 for a, b in zip(grupos, grupos[1:])] + [w]
    else:
        cortes = [int(c) for c in np.linspace(0, w, n + 1)]
    return [g[:, a:b] for a, b in zip(cortes, cortes[1:])]


def _folhas_pdf(g):
    """Uma folha por coluna de pautas (ex.: 3 páginas lado a lado numa só página do PDF),
    sem barra do app nem margens. [] se houver menos de 2 colunas (usa a página inteira)."""
    pautas = _pautas_pdf(g)
    if not pautas:
        return []
    h, w = g.shape
    colunas = _colunas(pautas, w, "auto")
    if len(colunas) < 2:                        # página normal: vai inteira (recortar piora o HOMR)
        return []
    folhas = []
    for x0, x1, ps in colunas:
        s = float(np.median([p[4] for p in ps]))
        y0, y1 = min(p[2] for p in ps), max(p[3] for p in ps)
        rec = g[max(0, int(y0 - 8 * s)):min(h, int(y1 + 8 * s)),
                max(0, int(x0 - 6 * s)):min(w, int(x1 + 3 * s))]
        folhas.append((rec, 255.0))
    return folhas


# ---------- recorte e limpeza ----------
def _colunas(pautas, largura, modo):
    """Une os intervalos horizontais das pautas; os vãos são as divisórias entre folhas."""
    grupos = []
    for p in sorted(pautas):
        if grupos and (modo == "1" or p[0] <= grupos[-1][1] + largura * .01):
            grupos[-1][1] = max(grupos[-1][1], p[1])
            grupos[-1][2].append(p)
        else:
            grupos.append([p[0], p[1], [p]])
    return grupos


def _recortar(g, grupos, idx):
    """Expande da área das pautas até o fim do papel (para no fundo cinza/preto)."""
    h, w = g.shape
    x0, x1, ps = grupos[idx]
    y0, y1 = min(p[2] for p in ps), max(p[3] for p in ps)
    s = float(np.median([p[4] for p in ps]))
    papel = float(np.median(np.concatenate([g[p[2]:p[3] + 1, p[0]:p[1] + 1].ravel() for p in ps])))

    def eh_papel(faixa):
        return np.percentile(faixa, 80) >= papel - 12

    esq = (grupos[idx - 1][1] + x0) // 2 if idx else 0
    dir_ = (x1 + grupos[idx + 1][0]) // 2 if idx + 1 < len(grupos) else w - 1
    cima, baixo = max(0, int(y0 - 12 * s)), min(h - 1, int(y1 + 8 * s))
    esq, dir_ = max(esq, int(x0 - 8 * s)), min(dir_, int(x1 + 6 * s))
    t, b = y0, y1
    while t > cima and eh_papel(g[t - 1, x0:x1 + 1]):
        t -= 1
    while b < baixo and eh_papel(g[b + 1, x0:x1 + 1]):
        b += 1
    l, r = x0, x1
    while l > esq and eh_papel(g[t:b + 1, l - 1]):
        l -= 1
    while r < dir_ and eh_papel(g[t:b + 1, r + 1]):
        r += 1
    return g[t:b + 1, l:r + 1], papel


def _baixa_resolucao(rec):
    """Recorte estreito ou com menos de 11 px entre as linhas da pauta."""
    if rec.shape[1] < 1200:
        return True
    esp = [p[4] for p in _pautas_pdf(rec)]
    return bool(esp) and float(np.median(esp)) < 11


def _finalizar(rec, papel, pdf=False):
    """Fundo branco puro, tinta preta, largura segura e margem branca."""
    # PDF já é limpo: contraste suave, para não apagar traços finos nem cinzas
    branco, preto = (245, 30) if pdf else (papel - 20, max(0, papel - 130))
    lim = np.clip((rec.astype(np.float32) - preto) * 255 / max(1, branco - preto), 0, 255)
    img = Image.fromarray(lim.astype(np.uint8))
    lw = LARGURA_FINAL - 2 * MARGEM
    lh = max(1, round(img.height * lw / img.width))
    if LARGURA_FINAL * (lh + 2 * MARGEM) > MAX_PIXELS:
        raise RuntimeError("Imagem alta demais: divida o print de rolagem em partes menores.")
    fraca = not pdf and _baixa_resolucao(rec)
    if fraca:
        # dobra em passos, reforçando a borda suavizada a cada passo (sem binarizar: preserva ♭, ♯ e ligaduras)
        while img.width * 2 <= lw:
            img = img.resize((img.width * 2, img.height * 2), Image.BICUBIC)
            img = img.filter(ImageFilter.UnsharpMask(radius=1.2, percent=80, threshold=2))
        img = img.resize((lw, lh), Image.LANCZOS)
    else:
        img = img.resize((lw, lh), Image.LANCZOS)
    if not pdf and not fraca:
        img = img.filter(ImageFilter.SHARPEN)
    return ImageOps.expand(img, border=MARGEM, fill=255).convert("RGB")


def _sem_barra(rec):
    """Remove só a barra escura encostada no topo (nunca linhas de pauta mais abaixo)."""
    h = rec.shape[0]
    corte = 0
    for y0, y1 in _trechos(np.median(rec[:h // 4], axis=1) <= 215, 2):
        if y0 - corte > max(3, h // 200) or y1 - y0 < max(8, h // 100):
            break
        corte = y1
    return rec[corte:]


def _separar_paginas(rec, modo):
    """Em paisagem, separa páginas lado a lado pela posição das pautas (ignora títulos largos)."""
    h, w = rec.shape
    if modo != "auto" or w < h * 1.15:
        return [rec]
    grupos = [g for g in _colunas(_pautas(rec), w, modo) if len(g[2]) >= 2]
    if len(grupos) < 2:
        return [rec]
    cortes = [0] + [(a[1] + b[0]) // 2 for a, b in zip(grupos, grupos[1:])] + [w]
    return [rec[:, x0:x1] for x0, x1 in zip(cortes, cortes[1:])]


def _cortar_cabecalho(rec):
    """Mantém 8 espaços acima da primeira pauta completa e, se houver tinta contínua mais acima
    (resto de pauta cortada pela rolagem), sobe junto com ela (até 16 espaços)."""
    pautas = _pautas_pdf(rec) or _pautas(rec)
    if not pautas:
        return rec, False
    _, _, y0, _, s = min(pautas, key=lambda p: p[2])
    topo, limite = max(0, int(y0 - 8 * s)), max(0, int(y0 - 16 * s))
    tinta = (rec < 180).sum(axis=1) > 0
    y, vazio = topo, 0
    while y > limite and vazio <= 4 * s:
        y -= 1
        if tinta[y]:
            topo, vazio = y, 0
        else:
            vazio += 1
    return rec[max(0, int(topo - s)):], True


def _avisos_de_corte(g, nome, modo="auto"):
    """Sinais de sistema cortado no topo: não há como recuperar, só avisar."""
    pautas = _pautas_pdf(g)
    if not pautas:
        return []
    avisos, primeiros, periodos = [], [], []
    for i, (_, _, ps) in enumerate(_colunas(pautas, g.shape[1], modo), 1):
        ys = sorted(p[2] for p in ps)
        if len(ys) % 2:
            avisos.append(f"ATENÇÃO: {nome}, folha {i}: número ímpar de pautas; um sistema parece cortado "
                          "(falta uma das mãos). Role a tela e tire outro print desse trecho.")
        primeiros.append(ys[0])
        if len(ys) >= 4:
            periodos.append(float(np.median(np.subtract(ys[2:], ys[:-2]))))
    for i, y in enumerate(primeiros[1:], 2):
        if periodos and y - primeiros[0] > .4 * np.median(periodos):
            avisos.append(f"ATENÇÃO: {nome}, folha {i}: começa bem abaixo da folha 1; pode faltar um sistema "
                          "no topo. Confira a numeração dos compassos.")
    return avisos


def _clarear(g):
    """Papel cinza (modo escuro do navegador): volta a preto no branco. None se não for o caso."""
    if _folhas(g, "1")[0]:
        return None
    soma = np.convolve(np.bincount(g.ravel(), minlength=256), np.ones(9), "same")
    papel = 110 + int(np.argmax(soma[110:201]))
    if soma[papel] < .15 * g.size:
        return None
    folha = np.abs(g.astype(np.int16) - papel) <= 4
    ys, xs = np.flatnonzero(folha.mean(1) > .3), np.flatnonzero(folha.mean(0) > .2)
    if not len(ys) or not len(xs):
        return None
    tinta = float(np.percentile(g[ys][:, xs], .5))
    if papel - tinta < 20:
        return None
    novo = np.clip(255 - (papel - 3 - g.astype(np.float32)) * 255 / (papel - 3 - tinta), 0, 255).astype(np.uint8)
    return novo if len(_pautas_pdf(novo)) >= 2 else None


def _folhas_de_print(g, nome, modo, avisos):
    if modo in ("2", "3"):      # escolha manual: sempre n folhas, da esquerda para a direita
        inteira = _folhas_de_print(g, nome, "1", avisos)[0]
        return [(rec, inteira[1]) for rec in _cortes_manuais(inteira[0], int(modo))]
    folhas, detectadas = _folhas(g, modo)
    if not folhas:          # folha escura (modo escuro na própria partitura)
        folhas, detectadas = _folhas(255 - g, modo)
    if not folhas:          # reserva: localiza as folhas pelas pautas
        pautas = _pautas(g)
        inv = 255 - g
        pautas_inv = _pautas(inv)
        if len(pautas_inv) > len(pautas):
            g, pautas = inv, pautas_inv
        grupos = _colunas(pautas, g.shape[1], modo)
        folhas = [_recortar(g, grupos, idx) for idx in range(len(grupos))]
        detectadas = len(grupos)
    if not folhas:          # nunca descarta: usa a imagem inteira
        return [(g, float(np.percentile(g, 80)))]
    return [(_sem_barra(rec), papel) for rec, papel in folhas]


def preprocessar(files, modo, pasta, progress, origens=None, fracas=None):
    pasta = Path(pasta)
    saidas, avisos = [], []
    for f in files:                                 # ordem exata de envio
        for nome, g, pdf in _ler(f):
            progress(0.02, f"Preparando {nome}")
            if (g < 180).mean() < .0005:
                avisos.append(f"{nome}: página em branco, ignorada.")
                continue
            claro = None if pdf else _clarear(g)
            if claro is not None:
                g = claro
                avisos.append(f"{nome}: print no modo escuro. O site pode ter apagado repetições e notas. "
                              "Para sair completo, desligue o modo escuro e tire outro print.")
            efetivo = _modo_efetivo(g, modo)        # decidido por arquivo/página
            if pdf:                                 # PDF: separa as folhas pelas pautas
                if efetivo in ("2", "3"):
                    folhas = [(rec, 255.0) for rec in _cortes_manuais(g, int(efetivo))]
                else:
                    folhas = (efetivo == "auto" and _folhas_pdf(g)) or [(g, 255.0)]
                if len(folhas) > 1:
                    avisos.append(f"{nome}: {len(folhas)} folhas lado a lado, separadas.")
            else:
                folhas = [(p, papel) for rec, papel in _folhas_de_print(g, nome, efetivo, avisos)
                          for p in _separar_paginas(rec, efetivo)]
            if claro is None:           # o modo escuro apaga pedaços das linhas: a contagem de pautas mentiria
                avisos += _avisos_de_corte(g, nome, efetivo if efetivo == "1" else "auto")
            for rec, papel in folhas:
                fraca = False       # poucos pixels reais por linha: a página ganha leituras extras
                if pdf:
                    esp = [p[4] for p in _pautas_pdf(rec)]
                    px = float(np.median(esp)) * (LARGURA_FINAL - 2 * MARGEM) / rec.shape[1] if esp else 99
                    raster = _px_origem(f, g.shape[1])
                    fraca = bool(esp and raster and px * raster < 11)
                    if esp and raster and px * raster < 8:
                        aviso = (f"ATENÇÃO: {nome}: resolução muito baixa ({px * raster:.0f} px entre linhas "
                                 "da pauta). Pode haver notas erradas; exporte o PDF com zoom maior.")
                        if aviso not in avisos:
                            avisos.append(aviso)
                if not pdf:
                    rec, cortado = _cortar_cabecalho(rec)
                    fraca = _baixa_resolucao(rec)
                    if not cortado:
                        avisos.append(f"{nome}: topo não recortado (primeira pauta não localizada).")
                # nome 100% ASCII: o OpenCV do HOMR não abre caminhos com acento no Windows
                destino = pasta / f"pagina_{len(saidas) + 1:04d}.png"
                _finalizar(rec, papel, pdf).save(destino, dpi=(200, 200))
                saidas.append(str(destino))
                if origens is not None:
                    origens.append(nome)
                if fracas is not None:
                    fracas.append(fraca)
    if not saidas:
        raise RuntimeError("Nenhuma folha encontrada. Use um print com mais zoom.")
    return saidas, avisos


def _aparar(png):
    """Cópia recortada no conteúdo, para páginas quase vazias. None se não houver o que cortar."""
    with Image.open(png) as img:
        caixa = ImageOps.invert(img.convert("L")).point(lambda v: 255 if v > 60 else 0).getbbox()
        if not caixa or caixa[3] - caixa[1] > img.height * .7:
            return None
        corte = img.crop((0, max(0, caixa[1] - MARGEM), img.width, min(img.height, caixa[3] + MARGEM)))
        destino = png.with_name(f"{png.stem}_b.png")
        corte.save(destino, dpi=(200, 200))
    return destino


def _corte_entre_sistemas(g):
    """Linha y em branco entre dois sistemas, a mais próxima do meio. None se não houver."""
    pautas = sorted(_pautas(g), key=lambda p: p[2])
    escuro = g < 160
    largo = escuro.copy()                       # tolera barra de compasso levemente inclinada
    for d in range(1, 4):
        largo[:, d:] |= escuro[:, :-d]
        largo[:, :-d] |= escuro[:, d:]
    vaos = []                                   # (início, fim, ligado por barra vertical)
    for a, b in zip(pautas, pautas[1:]):
        y0, y1 = a[3] + 1, b[2]
        if y1 - y0 < 3:
            continue
        x0 = max(0, int(min(a[0], b[0]) - 2 * a[4]))
        x1 = int(max(a[1], b[1]) + 2 * a[4])
        vaos.append((y0, y1, bool((largo[y0:y1, x0:x1].mean(0) > .95).any())))
    if any(v[2] for v in vaos):
        livres = [v for v in vaos if not v[2]]
    else:                                       # sem barras detectadas: assume pares Sol + Fá
        livres = vaos[1::2]
    if not livres:
        return None
    y0, y1, _ = min(livres, key=lambda v: abs((v[0] + v[1]) / 2 - g.shape[0] / 2))
    tinta = escuro[y0:y1].sum(1)
    vazias = _trechos(tinta == tinta.min(), 0)
    a, b = max(vazias, key=lambda t: t[1] - t[0])
    return y0 + (a + b) // 2


def _dividir(png):
    """Página vertical alta -> [topo, base]; senão, a própria página."""
    with Image.open(png) as img:
        if img.height <= img.width * 1.1:
            return [png]
        y = _corte_entre_sistemas(np.array(img.convert("L")))
        if y is None:
            return [png]
        partes = []
        for nome, caixa in (("topo", (0, 0, img.width, y)), ("base", (0, y, img.width, img.height))):
            destino = png.with_name(f"{png.stem}_{nome}.png")
            ImageOps.expand(img.crop(caixa), border=(0, MARGEM), fill="white").save(destino, dpi=(200, 200))
            partes.append(destino)
    return partes


# ---------- 2. HOMR ----------
def _registrar(titulo, codigo, *saidas):
    """Manda para o registro, de uma vez só, tudo que um programa auxiliar escreveu antes de falhar."""
    if not sys.stderr:
        return
    texto = "\n".join(s.decode("utf-8", "replace") if isinstance(s, bytes) else s for s in saidas if s).strip()
    if len(texto) > 60000:      # começo e fim: a causa costuma estar em um dos dois
        texto = f"{texto[:20000]}\n[... {len(texto) - 60000} caracteres cortados ...]\n{texto[-40000:]}"
    codigo = f"código {codigo} (0x{codigo & 0xFFFFFFFF:X})" if isinstance(codigo, int) else codigo
    sys.stderr.write(f"--- {titulo}: {codigo} ---\n{texto or '(não escreveu nada)'}\n--- fim de {titulo} ---\n")


def transcribe(png, outdir):
    """Devolve o .musicxml da página, ou None se o HOMR não achar pauta."""
    outdir.mkdir(parents=True)
    # o HOMR não tem -o: grava o .musicxml ao lado da imagem, então ela é copiada para outdir
    local = Path(shutil.copy(png, outdir / png.name))
    try:
        r = subprocess.run([sys.executable, *(["--homr"] if CONGELADO else ["-m", "homr.main"]), "--no-title", str(local)],
                           capture_output=True, encoding="utf-8", errors="replace", timeout=1800,
                           env={**os.environ, "PYTHONUTF8": "1"},
                           creationflags=getattr(subprocess, "CREATE_NO_WINDOW", 0))
    except subprocess.TimeoutExpired as e:
        _registrar(f"HOMR em {png.stem}", "demorou demais", e.stdout, e.stderr)
        raise
    xml = local.with_suffix(".musicxml")
    if r.returncode == 0 and xml.is_file():
        return xml
    log = r.stdout + r.stderr
    if re.search(r"No (staff|noteheads)", log):
        if sys.stderr:
            print(f"HOMR: nenhuma pauta em {png.stem}", file=sys.stderr)
        return None
    _registrar(f"HOMR em {png.stem}", r.returncode, r.stdout, r.stderr)
    if re.search(r"No module named ['\"]?homr", log):
        raise RuntimeError("O leitor de partituras (HOMR) não está instalado. Rode a instalação do projeto de novo.")
    if re.search(r"urlopen error|ConnectionError|getaddrinfo|Max retries|CERTIFICATE_VERIFY", log):
        raise RuntimeError("Na primeira vez o HOMR precisa de internet para baixar os modelos. "
                           "Conecte e tente de novo.")
    raise RuntimeError(f"O HOMR falhou na página {png.stem}. Tente um print com mais zoom.")


# ---------- segunda tentativa ----------
def _nota_leitura(xml, fifths, bar=Fraction(4)):
    """(defeitos, notas, compassos). Defeitos = compassos irregulares + mão sumida por 3+ compassos."""
    if xml is None:
        return 10 ** 6, 0, 0
    measures, notes = _ler_pagina(xml, {"bar": bar, "fifths": fifths})
    defeitos = sum(m["lido"] != m["esperado"] for m in measures)
    seguidos = {"RH": 0, "LH": 0}
    for m in measures:
        for mao in seguidos:
            vazia = m["notas"] and not any(n[5] == mao for n in m["notas"])
            seguidos[mao] = seguidos[mao] + 1 if vazia else 0
            if seguidos[mao] >= 3:
                defeitos += 3 if seguidos[mao] == 3 else 1
    return defeitos, len(notes["RH"]) + len(notes["LH"]), len(measures)


def _variantes(png):
    """Traço reforçado; e margem estreita + suavização (muda a escala efetiva vista pelo HOMR)."""
    with Image.open(png) as img:
        g = img.convert("L")
    forte = Image.blend(g, g.filter(ImageFilter.MinFilter(3)), .35)
    caixa = ImageOps.invert(g).point(lambda v: 255 if v > 60 else 0).getbbox() or (0, 0, *g.size)
    justa = ImageOps.expand(g.crop(caixa), border=30, fill=255).filter(ImageFilter.GaussianBlur(.6))
    for sufixo, var in (("f", forte), ("j", justa)):
        destino = png.with_name(f"{png.stem}_{sufixo}.png")
        var.convert("RGB").save(destino, dpi=(200, 200))
        yield destino


def _melhor_leitura(png, xml, base, fifths, bar=Fraction(4)):
    """Se a leitura tem defeitos, tenta variantes e fica com a melhor. Falha na retentativa mantém a original."""
    try:
        nota = _nota_leitura(xml, fifths, bar)
    except Exception:               # leitura original corrompida: qualquer variante é melhor
        xml, nota = None, (10 ** 6, 0, 0)
    if nota[0] == 0:
        return xml
    for k, var in enumerate(_variantes(png)):
        try:
            novo = transcribe(var, base.with_name(f"{base.name}_v{k}"))
            n = _nota_leitura(novo, fifths, bar)
        except Exception:
            continue
        # menos defeitos, sem perder compassos nem mais de 3% das notas
        if n[0] < nota[0] and n[2] >= nota[2] and n[1] >= .97 * nota[1]:
            xml, nota = novo, n
        if nota[0] == 0:
            break
    return xml


def _leituras_extras(png, base):
    """Mais duas leituras (margem estreita; desfoque forte) para a votação. Falhas são ignoradas."""
    with Image.open(png) as img:
        g = img.convert("L")
    caixa = ImageOps.invert(g).point(lambda v: 255 if v > 60 else 0).getbbox() or (0, 0, *g.size)
    justa = ImageOps.expand(g.crop(caixa), border=30, fill=255).filter(ImageFilter.GaussianBlur(.6))
    xmls = []
    for sufixo, var in (("vj", justa), ("vb", g.filter(ImageFilter.GaussianBlur(1.2)))):
        destino = png.with_name(f"{png.stem}_{sufixo}.png")
        var.convert("RGB").save(destino, dpi=(200, 200))
        try:
            xml = transcribe(destino, base.with_name(f"{base.name}_{sufixo}"))
        except Exception:
            continue
        if xml is not None:
            xmls.append(xml)
    return xmls


def _votar(measures, notes, outras):
    """Maioria 2 de 3, compasso a compasso: tira a nota que as duas outras leituras não viram e põe a que
    ambas viram. Muitas diferenças num compasso indicam desalinhamento: aí vale a leitura principal.
    Devolve os números dos compassos alterados."""
    if len(outras) < 2 or any(len(o) != len(measures) for o in outras):
        return []
    chave = lambda n: (n[5], n[8], n[2])
    alterados = []
    for m, a, b in zip(measures, *outras):
        va, vb = {chave(n): n for n in a["notas"]}, {chave(n): n for n in b["notas"]}
        atuais = {chave(n) for n in m["notas"]}
        sair = [n for n in m["notas"] if chave(n) not in va and chave(n) not in vb]
        entrar = [va[k] for k in va.keys() & vb.keys() if k not in atuais]
        if not (sair or entrar) or len(sair) + len(entrar) > 4 or not m["notas"]:
            continue
        inicio = m["notas"][0][0] - m["notas"][0][8]
        novas = [[inicio + n[8], n[1], n[2], n[3], m["n"], n[5], n[6], n[7], n[8]] for n in entrar]
        fora = {id(n) for n in sair}
        m["notas"] = sorted([n for n in m["notas"] if id(n) not in fora] + novas, key=lambda n: n[8])
        for mao in notes:
            notes[mao] = sorted([n for n in notes[mao] if id(n) not in fora]
                                + [n for n in novas if n[5] == mao], key=lambda n: n[0])
        alterados.append(m["n"])
    return alterados


# ---------- revisão musical (Ollama) ----------
NOMES = ["C", "C#", "D", "Eb", "E", "F", "F#", "G", "Ab", "A", "Bb", "B"]


def escala(fifths):
    return {(p + 7 * fifths) % 12 for p in (0, 2, 4, 5, 7, 9, 11)}


def _vizinhas(notes, fifths_de):
    """{id(nota): midi das vizinhas} para notas não escritas com acidente, isoladas entre duas
    notas iguais a 1-2 semitons (ex.: Eb D Eb). É só suspeita: quem decide é o modelo de visão."""
    achadas = {}
    for hand in ("RH", "LH"):
        vozes = {}
        for n in sorted(notes[hand], key=lambda n: n[0]):
            vozes.setdefault(n[0], []).append(n)
        linha = [v[0] if len(v) == 1 else None for v in vozes.values()]
        for a, n, b in zip(linha, linha[1:], linha[2:]):
            if (a and n and b and not n[3] and a[2] == b[2] and 1 <= abs(a[2] - n[2]) <= 2
                    and a[2] % 12 in escala(fifths_de[n[4]])):
                achadas[id(n)] = a[2]
    return achadas


def _imagem_b64(caminho, lado=1600):
    """PNG reduzido: a página em tamanho cheio estoura o contexto do modelo de visão."""
    with Image.open(caminho) as img:
        img = img.convert("L")
        img.thumbnail((lado, lado), Image.LANCZOS)
        buf = io.BytesIO()
        img.save(buf, "PNG")
    return base64.b64encode(buf.getvalue()).decode()


def review(notes, measures, model, state, imagem=None):
    """Pede ao Ollama correções de acidentes. Só a altura pode mudar (1 semitom, para dentro
    da escala, nunca em acidente escrito na partitura). Qualquer falha mantém o HOMR.
    Sem conexão, desiste na hora; após 2 erros seguidos, desiste do restante."""
    if state.get("ollama_falhou"):
        return
    flat = [(hand, n) for hand in ("RH", "LH") for n in notes[hand]]
    visao = bool(imagem) and eh_visao(model)
    vizinhas = _vizinhas(notes, {m["n"]: m["fifths"] for m in measures}) if visao else {}
    for i in range(0, len(measures), 8):
        block, suspects = [], {}
        for m in measures[i:i + 8]:
            item = {"compasso": m["n"], "armadura": m["fifths"], "tempos_esperados": m["esperado"],
                    "tempos_lidos": m["lido"], "RH": [], "LH": []}
            for k, (hand, n) in enumerate(flat):
                if n[4] != m["n"]:
                    continue
                fora = not n[3] and n[2] % 12 not in escala(m["fifths"])
                item[hand].append({"id": k, "nota": f"{NOMES[n[2] % 12]}{n[2] // 12 - 1}", "midi": n[2],
                                   "duracao": float(n[1]), "fora_da_escala": fora})
                if fora:
                    suspects[k] = m["fifths"]
                elif id(n) in vizinhas:
                    suspects[k] = m["fifths"]
                    item[hand][-1]["conferir_se_e"] = vizinhas[id(n)]
            block.append(item)
        if not suspects:        # nada que possa ser corrigido neste trecho
            continue
        prompt = ("Você revisa notas lidas por OMR de uma partitura de piano. Corrija apenas acidentes errados "
                  "em notas com fora_da_escala=true, mudando 1 semitom para a tonalidade da armadura. Se a nota "
                  "for um cromatismo plausível, mantenha. Não apague notas, oitavas ou acordes e não altere ritmo. "
                  'Responda só JSON: {"correcoes":[{"id":0,"midi":60}]}\n' + json.dumps(block, ensure_ascii=False))
        extra = {}
        if visao:
            prompt = ("A imagem é a partitura. Em notas com conferir_se_e, troque para esse midi somente se a "
                      "imagem mostrar claramente a cabeça da nota nessa altura.\n" + prompt)
        try:
            if visao:
                extra["images"] = [_imagem_b64(imagem)]
            r = _http().post(f"{OLLAMA}/generate", timeout=(3, 600), json={
                "model": model, "prompt": prompt, "stream": False, "format": "json", **extra,
                "options": {"temperature": 0.1, "num_ctx": 16384}})
            r.raise_for_status()
            fixes = json.loads(r.json()["response"]).get("correcoes", [])
            state["ollama_erros"] = 0
        except Exception as e:
            state["ollama_erros"] = state.get("ollama_erros", 0) + 1
            state["ollama_blocos_falhos"] = state.get("ollama_blocos_falhos", 0) + 1
            state["ollama_motivo"] = f"{type(e).__name__}: {e}"[:200]
            if isinstance(e, requests.ConnectionError) or state["ollama_erros"] >= 2:
                state["ollama_falhou"] = True
                return
            continue
        for fix in fixes if isinstance(fixes, list) else []:
            try:
                k, new = int(fix["id"]), int(fix["midi"])
                hand, n = flat[k]
                fifths = suspects[k]
            except (KeyError, ValueError, TypeError, IndexError):
                continue
            clash = any(o is not n and o[0] == n[0] and o[2] == new for o in notes[hand])
            alvo = vizinhas.get(id(n))
            fora = n[2] % 12 not in escala(fifths)
            ok = (abs(new - n[2]) == 1 and new % 12 in escala(fifths)) if fora else new == alvo
            if ok and not clash:
                n[2] = new
                del suspects[k]
                state["correcoes"] = state.get("correcoes", 0) + 1


# ---------- MusicXML -> MIDI ----------
def read_xml(path):
    if path.suffix.lower() == ".mxl":
        with zipfile.ZipFile(path) as z:
            container = ET.fromstring(z.read("META-INF/container.xml"))
            name = next(e.get("full-path") for e in container.iter() if e.tag.endswith("rootfile"))
            return ET.fromstring(z.read(name))
    return ET.parse(path).getroot()


def play_order(measures):
    """Expande ritornelos e casas 1/2 simples."""
    order, start, i, done, ending = [], 0, 0, set(), None
    passno, fechou = 1, False
    while i < len(measures):
        m = measures[i]
        # depois de um ritornelo encerrado (e das suas casas), a contagem volta à 1ª passagem
        if fechou and ending is None and m.find(".//ending[@type='start']") is None:
            passno, fechou = 1, False
        if m.find(".//repeat[@direction='forward']") is not None and i != start:
            start, passno, fechou = i, 1, False
        e = m.find(".//ending[@type='start']")
        if e is not None:
            ending = [int(x) for x in re.findall(r"\d+", e.get("number", ""))]
        if not ending or passno in ending:
            order.append(i)
        if m.find(".//ending[@type='stop']") is not None or m.find(".//ending[@type='discontinue']") is not None:
            ending = None
            if fechou:          # fim da casa 2: o próximo ritornelo sem sinal de abertura começa depois dela
                start = i + 1
        if m.find(".//repeat[@direction='backward']") is not None:
            if i not in done:
                done.add(i)
                passno += 1
                i, ending = start, None
                continue
            start, fechou = i + 1, True
        i += 1
    return order


STEPS = {"C": 0, "D": 2, "E": 4, "F": 5, "G": 7, "A": 9, "B": 11}
ACCIDENTALS = {"sharp": 1, "natural": 0, "flat": -1, "double-sharp": 2, "sharp-sharp": 2,
               "flat-flat": -2, "natural-sharp": 1, "natural-flat": -1}


def key_alters(fifths):
    """{"F": 1, "C": 1, ...} para a armadura <fifths>."""
    order = "FCGDAEB" if fifths > 0 else "BEADGCF"
    return {s: 1 if fifths > 0 else -1 for s in order[:abs(fifths)]}


def resolve_pitches(measure, keys, forced):
    """Altura de cada <note>: acidente explícito > acidente anterior no compasso > armadura.
    Devolve {nota: (midi, é_explícita)}."""
    pos = prev = Fraction(0)
    items = []
    for k, el in enumerate(measure):
        d = Fraction(int(el.findtext("duration", "0"))) if el.tag in ("note", "backup", "forward") else 0
        if el.tag == "backup":
            pos -= d
        elif el.tag == "forward":
            pos += d
        elif el.tag == "note":
            at = prev if el.find("chord") is not None else pos
            if el.find("chord") is None:
                prev, pos = pos, pos + d
            if el.find("pitch") is not None:
                items.append((at, k, el))
        elif el.tag == "attributes":
            for key in el.findall("key"):
                if key.findtext("fifths") is not None:
                    number = key.get("number")
                    if number is None:
                        keys.clear()
                    keys[number] = int(key.findtext("fifths"))
    local, result = {}, {}
    for _, _, el in sorted(items, key=lambda x: x[:2]):
        p, staff = el.find("pitch"), el.findtext("staff", "1")
        step, octave = p.findtext("step"), int(p.findtext("octave"))
        alter = round(float(p.findtext("alter", "0")))
        mark, where = el.findtext("accidental"), (staff, step, octave)
        explicit = mark is not None
        if explicit:
            alter = alter or ACCIDENTALS.get(mark, 0)
            local[where] = alter
        elif where in local:
            alter, explicit = local[where], True
        elif forced is not None:
            alter = key_alters(forced).get(step, 0)
        elif not alter:
            alter = key_alters(keys.get(staff, keys.get(None, 0))).get(step, 0)
        result[el] = (12 * (octave + 1) + STEPS[step] + alter, explicit)
    return result


def metronome_bpm(direction):
    """BPM (em semínimas) de <metronome>, usado quando não há <sound tempo>."""
    m = direction.find(".//metronome")
    if m is None:
        return None
    unit = {"whole": 4, "half": 2, "quarter": 1, "eighth": 0.5, "16th": 0.25}.get(m.findtext("beat-unit"))
    number = re.search(r"\d+(\.\d+)?", m.findtext("per-minute", ""))
    if not unit or not number:
        return None
    return float(number[0]) * unit * (1.5 if m.find("beat-unit-dot") is not None else 1)


def _ler_pagina(path, state):
    """Lê uma página. Devolve (compassos na ordem escrita, notas por mão)."""
    root = read_xml(path)
    parts = root.findall("part")
    notes = {"RH": [], "LH": []}
    parsed = []  # por parte: lista de (duração, notas, tempos)
    compasso_inicial = state["bar"]
    varios = sum(int(p.findtext(".//staves") or 1) for p in parts) >= 3
    if varios:
        state["varios"] = True
    for pi, part in enumerate(parts):
        clave = part.findtext(".//clef/sign")
        keys = state.setdefault("keys", {}).setdefault(pi, {})  # armadura continua entre páginas
        div, beats, rows = 1, compasso_inicial, []
        for m in part.findall("measure"):
            pos = top = prev = Fraction(0)
            ns, ts = [], []
            pitches = resolve_pitches(m, keys, state.get("fifths"))
            fifths = state.get("fifths")
            if fifths is None:
                fifths = keys.get("1", keys.get(None, 0))
            for el in m:
                if el.tag == "attributes":
                    div = int(el.findtext("divisions", str(div)))
                    t = el.find("time")
                    if t is not None and t.findtext("beats"):
                        beats = Fraction(4 * sum(map(int, t.findtext("beats").split("+"))), int(t.findtext("beat-type")))
                elif el.tag in ("backup", "forward"):
                    d = Fraction(int(el.findtext("duration", "0")), div)
                    pos = pos - d if el.tag == "backup" else pos + d
                elif el.tag in ("direction", "sound"):
                    snd = el if el.tag == "sound" else el.find("sound")
                    bpm = float(snd.get("tempo")) if snd is not None and snd.get("tempo") else metronome_bpm(el)
                    if bpm:
                        ts.append((pos, bpm))
                elif el.tag == "note":
                    if el.find("grace") is not None or el.find("cue") is not None:
                        continue
                    d = Fraction(int(el.findtext("duration", "0")), div)
                    chord = el.find("chord") is not None
                    at = prev if chord else pos
                    p = el.find("pitch")
                    if p is not None:
                        midi, explicit = pitches[el]
                        grave = clave == "F" if varios else pi > 0
                        hand = "LH" if (el.findtext("staff") == "2" or (grave and part.find(".//staves") is None)) else "RH"
                        ties = {x.get("type") for x in el.findall("tie")}
                        ns.append((at, d, midi, hand, ties, (p.findtext("step"), p.findtext("octave")), explicit))
                    if not chord:
                        prev, pos = pos, pos + d
                top = max(top, pos)
            rows.append((top or beats, ns, ts, beats, fifths))
        parsed.append(rows)
    if not parsed:
        return [], notes

    def formula(rows):          # pauta só com pausas não serve de referência: ali o HOMR chuta 4/4
        com_notas = [r[3] for r in rows if r[1]]
        return max(com_notas, key=com_notas.count) if com_notas else rows[0][3]

    ultimas = [next((r for r in reversed(rows) if r[1]), rows[-1]) for rows in parsed if rows]
    if ultimas:
        state["bar"] = formula(ultimas)
    offset, measures = Fraction(0), []
    com_notas = [(max(r[i][0] for r in parsed if i < len(r)), formula([r[i] for r in parsed if i < len(r)]))
                 for i in range(len(parsed[0])) if any(i < len(r) and r[i][1] for r in parsed)]
    # so conserta compassos compridos se a formula lida valer para a maior parte da pagina
    confiavel = sum(a == b for a, b in com_notas) >= .6 * len(com_notas)
    for i, el in enumerate(parts[0].findall("measure")):
        rows = [r[i] for r in parsed if i < len(r)]
        esperado = formula(rows)
        # pausa de compasso inteiro: o HOMR a lê como semibreve em qualquer fórmula
        lido = max(r[0] if r[1] else min(r[0], esperado) for r in rows)
        comp = {"n": i + 1, "el": el, "fifths": rows[0][4], "esperado": float(esperado),
                "lido": float(lido), "duracao": lido,
                "tempos": [t for r in rows for t in r[2]], "notas": []}
        for _, ns, *_ in rows:
            for at, d, midi, hand, ties, written, explicit in sorted(ns, key=lambda n: n[0]):
                # [início na página, duração, midi, explícita, compasso, mão, ligaduras, grafia, início no compasso]
                n = [offset + at, d, midi, explicit, i + 1, hand, ties, written, at]
                comp["notas"].append(n)
        if confiavel and lido > esperado and _encaixar(comp["notas"], esperado):
            comp["duracao"], comp["encaixado"] = esperado, True
            for n in comp["notas"]:
                n[0] = offset + n[8]
        for n in comp["notas"]:
            notes[n[5]].append(n)
        measures.append(comp)
        offset += comp["duracao"]
    return measures, notes


def _encaixar(notas, bar):
    """Compasso lido mais comprido que a formula: poe as notas de volta dentro dele. O HOMR soma as vozes que se
    cruzam (seminima com uma colcheia por cima do fim) como se viessem uma depois da outra, e a musica atrasa dali em
    diante. Altera `notas` e devolve True; se nao houver um jeito claro, nao mexe e devolve False."""
    maos = [sorted((n for n in notas if n[5] == mao), key=lambda n: n[8]) for mao in ("RH", "LH")]
    maos = [(m, sorted({n[8] for n in m}), max(n[8] + n[1] for n in m) - bar) for m in maos if m]
    cortes = []                                 # de onde em diante puxar cada mao; None: so as duracoes passam
    for da_mao, tempos, sobra in maos:
        corte = None
        if tempos[-1] >= bar:
            if len(tempos) > 1 and tempos[-1] - sobra > tempos[-2]:
                corte = tempos[-1]              # so a ultima nota passou: ela comeca com a anterior ainda soando
            else:                               # buraco sem nota, do tamanho exato da sobra: fecha
                corte = next((b for a, b in zip(tempos, tempos[1:])
                              if b - max(n[8] + n[1] for n in da_mao if n[8] <= a) == sobra), -1)
        cortes.append(corte)
    for k, (_, tempos, sobra) in enumerate(maos):       # as duas maos atrasaram juntas: vale o corte da outra
        if cortes[k] == -1:
            outro = next((c for c, m in zip(cortes, maos) if c not in (None, -1) and m[2] == sobra), None)
            if outro is None or any(outro - sobra <= t < outro for t in tempos):
                return False
            cortes[k] = outro
    for (da_mao, _, sobra), corte in zip(maos, cortes):
        for n in da_mao:
            if corte is not None and n[8] >= corte:
                n[8] -= sobra
            n[1] = min(n[1], bar - n[8])
    return True

def _corrigir_oitava(notes):
    """Sobe a RH 1 oitava só se a mediana ficar abaixo de Sol3 (MIDI 55): leitura em clave de Fá."""
    if not notes["RH"] or np.median([n[2] for n in notes["RH"]]) >= 55:
        return False
    for n in notes["RH"]:
        n[2] += 12
    return True


def _limpar_dinamicas(measures, notes):
    """Remove "acordes" que são uma dinâmica (mf, mp, f, p) lida como nota: cacho de semitons no grave
    (até Mi3), sem ligadura e sozinho naquela mão no compasso. Devolve [(compasso, "F2 A2 Bb2")]."""
    removidos = []
    for m in measures:
        for mao in ("RH", "LH"):
            da_mao = [n for n in m["notas"] if n[5] == mao]
            alturas = sorted({n[2] for n in da_mao})
            if (len(alturas) < 2 or alturas[-1] > 52 or len({n[8] for n in da_mao}) != 1
                    or any(n[6] for n in da_mao) or all(b - a != 1 for a, b in zip(alturas, alturas[1:]))):
                continue
            fora = {id(n) for n in da_mao}
            m["notas"] = [n for n in m["notas"] if id(n) not in fora]
            notes[mao] = [n for n in notes[mao] if id(n) not in fora]
            removidos.append((m["n"], " ".join(f"{NOMES[p % 12]}{p // 12 - 1}" for p in alturas)))
    return removidos


def xml_to_mid(paginas, out, state, model=None):
    """paginas: [(número, origem, caminho do MusicXML ou None)]. Gera um único MIDI,
    com ritornelos, casas e ligaduras resolvidos entre páginas."""
    avisos = state.setdefault("avisos", [])
    todos, contagem, marcas = [], {}, []
    for pagina, origem, path in paginas:
        rotulo = f"Página {pagina} ({origem})"
        antes = dict(state.get("keys", {}).get(0, {}))
        inicial = copy.deepcopy({k: state[k] for k in ("bar", "keys", "fifths") if k in state})
        try:
            measures, notes = _ler_pagina(path, state) if path else ([], {"RH": [], "LH": []})
        except Exception as e:
            avisos.append(f"ATENÇÃO: {rotulo}: MusicXML inválido ({type(e).__name__}: {e}).")
            measures, notes = [], {"RH": [], "LH": []}
        depois = state.get("keys", {}).get(0, {})
        if state.get("fifths") is None and antes and antes != depois:
            avisos.append(f"{rotulo}: a armadura lida mudou. Se a música não muda de tom, "
                          "escolha a Armadura e converta de novo.")
        if not notes["RH"] and not notes["LH"]:
            motivo = "nenhuma pauta reconhecida pelo HOMR" if path is None else "nenhuma nota lida"
            avisos.append(f"ATENÇÃO: {rotulo} retornou 0 notas ({motivo}). O trecho pode estar faltando "
                          "e os ritornelos podem sair errados.")
        outras = []
        for xml in state.get("votos", {}).get(path, []):
            try:
                outras.append(_ler_pagina(xml, copy.deepcopy(inicial))[0])
            except Exception:
                pass
        revisados = _votar(measures, notes, outras)
        if revisados:
            lista = ", ".join(str(c + contagem.get(pagina, 0)) for c in revisados)
            avisos.append(f"{rotulo}: imagem de baixa resolução; ajustei por releitura o(s) compasso(s) {lista}.")
        for compasso, acorde in _limpar_dinamicas(measures, notes):
            avisos.append(f"{rotulo}, compasso {compasso + contagem.get(pagina, 0)}: ignorei o acorde {acorde}, "
                          "que parece ser uma dinâmica (mf, f, p). Confira.")
        if _corrigir_oitava(notes):
            avisos.append(f"{rotulo}: mão direita estava baixa, subi 1 oitava. Confira.")
        if model:
            review(notes, measures, model, state, state.get("imagens", {}).get(path))
        for m in measures:
            m["pagina"] = pagina
            m["n"] += contagem.get(pagina, 0)     # continua a contagem do recorte anterior
        contagem[pagina] = contagem.get(pagina, 0) + len(measures)
        lidas, vistos = state.get("marcas", {}).get(path, ([], 0))
        if lidas and measures:
            if vistos != len(measures):     # HOMR juntou ou partiu compassos: posição aproximada
                avisos.append(f"{rotulo}: contei {vistos} compassos na imagem e {len(measures)} na leitura; "
                              "as mudanças de BPM podem estar um pouco fora do lugar.")
            for i, fracao, tipo, valor in lidas:
                i = min(len(measures) - 1, round(i * len(measures) / vistos))
                marcas.append((len(todos) + i, fracao, tipo, valor))
        todos += measures
    if not any(m["notas"] for m in todos):
        raise RuntimeError("Nenhuma nota reconhecida.")
    if state.get("varios"):
        avisos.append("ATENÇÃO: há 3 pautas ou mais por linha. Pode não ser de piano, e as notas podem sair erradas.")
    if marcas and not state.get("bpm_manual"):
        numeros = [m[3] for m in marcas if m[2] == "bpm"]
        no_inicio = [v for p, v in todos[0]["tempos"] if p == 0]
        inicial = (no_inicio or [state.get("bpm_texto") or (numeros or [120])[0]])[0]
        incertas = andamento.aplicar(todos, marcas, inicial)
        if incertas:
            avisos.append(f"{incertas} accel./rit. sem BPM de chegada na partitura: usei 20% de mudança. Confira.")
        if not numeros and not no_inicio and not state.get("bpm_texto"):
            avisos.append("BPM inicial não encontrado na partitura: usado 120. Digite o BPM se for outro.")
        state["andamento"] = [round(v) for v in (numeros if marcas[0][:3] == (0, 0.0, "bpm")
                                                 else [inicial, *numeros])]
    notes, tempos = {"RH": [], "LH": []}, []
    offset, open_ties = Fraction(0), {}
    for i in play_order([m["el"] for m in todos]):
        m = todos[i]
        tempos += [(offset + p, v) for p, v in m["tempos"]]
        for _, d, midi, explicit, _, hand, ties, written, at in m["notas"]:
            key = (hand, written)
            ant = open_ties.get(key)
            # só une notas contíguas (folga de até 1 tempo); evita nota "esticada" por vários compassos
            if ("stop" in ties and ant and 0 <= offset + at - (ant[0] + ant[1]) <= 1
                    and (not explicit or ant[2] == midi)):
                n = open_ties[key]
                n[1] = offset + at + d - n[0]
            else:
                n = [offset + at, d, midi]
                notes[hand].append(n)
            if "start" in ties:
                open_ties[key] = n
            else:
                open_ties.pop(key, None)
        offset += m["duracao"]
    if not tempos and not state.get("bpm_texto") and not state.get("bpm_manual"):
        avisos.append("BPM não encontrado na partitura: usado 120. Digite o BPM se for outro.")
    state["usou_bpm_texto"] = bool(state.get("bpm_texto")) and (not tempos or min(t for t, _ in tempos) > 0)
    if not tempos:
        tempos = [(Fraction(0), state.get("bpm_texto") or 120)]
    elif min(t for t, _ in tempos) > 0:     # sem marca no início: não cair no 120 implícito do MIDI
        tempos.insert(0, (Fraction(0), state.get("bpm_texto") or 120))
    state["irregulares"] = [(m["pagina"], m["n"]) for m in todos if m["lido"] != m["esperado"] and not m.get("encaixado")]
    mid = mido.MidiFile(ticks_per_beat=TPB)
    for hand in ("RH", "LH"):
        ev = []
        for start, dur, midi, *_ in notes[hand]:
            a = round(start * TPB)
            b = max(a + 1, round((start + dur) * TPB))
            ev += [(a, 1, mido.Message("note_on", note=midi, velocity=80)), (b, 0, mido.Message("note_off", note=midi))]
        if hand == "RH":
            ev += [(round(p * TPB), -1, mido.MetaMessage("set_tempo", tempo=mido.bpm2tempo(v))) for p, v in tempos]
        tr = mido.MidiTrack([mido.MetaMessage("track_name", name=hand)])
        last = 0
        for t, _, msg in sorted(ev, key=lambda e: e[:2]):
            tr.append(msg.copy(time=t - last))
            last = t
        tr.append(mido.MetaMessage("end_of_track", time=max(0, round(offset * TPB) - last)))
        mid.tracks.append(tr)
    mid.save(out)
    return sum(len(v) for v in notes.values())


def _bpm_do_pdf(files):
    """BPM escrito na camada de texto do PDF ("= 130"), que o HOMR não lê. None se não houver."""
    for f in files:
        if Path(f).suffix.lower() == ".pdf":
            with pymupdf.open(f) as doc:
                for pag in doc:
                    achou = re.search(r"(?:^|[♩\ue000-\uf8ff])\s*=\s*(\d{2,3})\b", pag.get_text(), re.M)
                    if achou and 30 <= int(achou[1]) <= 300:
                        return int(achou[1])
    return None


def _topo_b64(caminho):
    """Terço superior (com folga) da primeira página, onde fica a marca de andamento."""
    if Path(caminho).suffix.lower() == ".pdf":
        with pymupdf.open(caminho) as doc:
            pag = doc[0]
            z = 1600 / max(pag.rect.width, pag.rect.height)
            pix = pag.get_pixmap(matrix=pymupdf.Matrix(z, z), alpha=False)
            img = Image.frombytes("RGB", (pix.width, pix.height), pix.samples)
    else:
        with Image.open(caminho) as original:
            img = ImageOps.exif_transpose(original).convert("RGB")
    img = img.crop((0, 0, img.width, max(1, int(img.height * .4))))
    img.thumbnail((1600, 1600), Image.LANCZOS)
    buf = io.BytesIO()
    img.save(buf, "PNG")
    return base64.b64encode(buf.getvalue()).decode()


def _bpm_ocr(caminho):
    """BPM escrito no topo da primeira página ("= 115"), lido sem Ollama pelo RapidOCR (vem com o HOMR)."""
    try:
        from rapidocr import RapidOCR
        with Image.open(io.BytesIO(base64.b64decode(_topo_b64(caminho)))) as img:
            img = img.convert("RGB")
        res = RapidOCR()(np.array(img.resize((img.width * 2, img.height * 2), Image.LANCZOS)))
        for texto in res.txts or ():
            # "=115", "J=115", "♩ = 115"; o "=" evita pegar número de compasso
            achou = re.search(r"=\s*(\d{2,3})(?!\d)", texto)
            if achou and 30 <= int(achou[1]) <= 300:
                return int(achou[1])
    except Exception:
        pass
    return None


def _marcas_de_andamento(caminho):
    """Marcas de BPM, accel. e rit. da página. ([], 0) se não der para ler: a conversão segue sem elas."""
    try:
        with Image.open(caminho) as img:
            g = np.array(img.convert("L"))
        espacos = [p[4] for p in _pautas_pdf(g) or _pautas(g)]
        return andamento.ler_marcas(caminho, float(np.median(espacos))) if espacos else ([], 0)
    except Exception as e:
        if sys.stderr:
            print(f"Marcas de andamento não lidas: {type(e).__name__}: {e}", file=sys.stderr)
        return [], 0


def _bpm_da_imagem(caminho, model):
    """BPM (em semínimas) lido por um modelo de visão. None se não houver marca ou em qualquer falha."""
    prompt = ("Procure na imagem a marca de andamento da partitura, como '♩ = 120'. Não confunda com número "
              "de compasso, de página, relógio ou porcentagem. Responda só JSON: "
              '{"marca":"texto exatamente como escrito, ou vazio",'
              '"figura":"seminima|seminima_pontuada|minima|colcheia"}')
    try:
        r = _http().post(f"{OLLAMA}/generate", timeout=(3, 180), json={
            "model": model, "prompt": prompt, "images": [_topo_b64(caminho)], "stream": False,
            "format": "json", "options": {"temperature": 0}})
        r.raise_for_status()
        dados = json.loads(r.json()["response"])
        # só vale um número escrito depois de "=": reduz invenções do modelo
        achou = re.search(r"=\s*(?:c(?:a)?\.\s*)?(\d{2,3})\b", str(dados.get("marca", "")))
        if not achou or not 30 <= int(achou[1]) <= 300:
            return None
        # só a pontuada muda o valor: o modelo confundia a semínima com mínima e dobrava o BPM (115 -> 230)
        fator = 1.5 if str(dados.get("figura")) == "seminima_pontuada" else 1
        return round(int(achou[1]) * fator)
    except Exception:
        return None


# ---------- 3. MIDI -> AHK ----------
def run(script, *args, **env):
    try:
        r = subprocess.run([sys.executable, *(["--script"] if CONGELADO else ["-E", "-X", "utf8"]), str(HERE / script), *map(str, args)],
                           capture_output=True, encoding="utf-8", errors="replace", env={**os.environ, **env},
                           timeout=600, creationflags=getattr(subprocess, "CREATE_NO_WINDOW", 0))
    except subprocess.TimeoutExpired as e:
        _registrar(script, "demorou demais", e.stdout, e.stderr)
        raise RuntimeError(f"A etapa {script} demorou demais. Tente com menos páginas.")
    if r.returncode:
        _registrar(script, r.returncode, r.stdout, r.stderr)
        linhas = r.stderr.strip().splitlines()
        raise RuntimeError(f"Falha na etapa {script}: {linhas[-1] if linhas else 'erro desconhecido'}")
    return r.stdout


def _sem_nome_de_print(s):
    """"Screenshot_20261225_204723_Samsung Browser" não diz nada: vira "Partitura 25-12 20h47"."""
    return re.sub(r"(?i)^(?:screenshot|captura(?: de tela)?|print|img)[ _-]*[0-9]{4}-?([0-9]{2})-?([0-9]{2})[ _-]+([0-9]{2})[-.h]?([0-9]{2}).*$",
                  r"Partitura \2-\1 \3h\4", s)


def title_of(filename):
    s = re.sub(r"^(?:[0-9a-fA-F]{8}(?:-[0-9a-fA-F]{4}){3}-[0-9a-fA-F]{12}|(?=[a-fA-F]*\d)[0-9a-fA-F]{8,})[-_]", "",
               _sem_nome_de_print(re.sub(r"(?i)(?<=.)\.midi?$", "", Path(filename).stem)))      # "x.mid.rtx" do navegador da Samsung
    s = s.replace("___", " - ").replace("_", " ")
    s = " ".join(re.sub(r"[^\w\- ]", "", s).split())
    s = " ".join(w[:1].upper() + w[1:] for w in s.split())[:80].strip() or "Musica"
    # nomes reservados do Windows não podem virar arquivo
    return f"{s} musica" if re.fullmatch(r"(?i)con|prn|aux|nul|com\d|lpt\d", s) else s


def midi_to_ahk(mids, title, work, keys=61, bpm=None, lento="1.05"):
    work = Path(work)
    merged, arranged, js = work / "merged.mid", work / "arranged.mid", work / "arranged.json"
    run("merge_mid.py", merged, *mids)
    if bpm:  # BPM digitado vale para a música toda, sem os 5% de lentidão
        m = mido.MidiFile(merged)
        for tr in m.tracks:
            for msg in tr:
                if msg.type == "set_tempo":
                    msg.tempo = mido.bpm2tempo(bpm)
        m.tracks[0].insert(0, mido.MetaMessage("set_tempo", tempo=mido.bpm2tempo(bpm)))
        m.save(merged)
    lo, hi = (21, 108) if keys == 88 else (36, 96)
    run("arrange_keys.py", merged, arranged, js, lo, hi)
    env = {"LO": str(lo), "HI": str(hi), "SLOW": "1.0" if bpm else lento}
    base = HERE / "base_legato.ahk"
    out = work / f"{title}.ahk"
    log = run("build_gen.py", js, title, out, base, **env)
    cap = max(int(re.search(r"pico/s (\d+)", log)[1]), 25)
    capped = work / "base_cap.ahk"
    text, n = re.subn(r"(?m)^(MaxKeysPerSec\s*:=\s*)25(\s)", rf"\g<1>{cap}\2", base.read_text(encoding="utf-8-sig"))
    if n != 1:
        raise RuntimeError("base_legato.ahk: linha 'MaxKeysPerSec := 25' não encontrada.")
    capped.write_text(text, encoding="utf-8-sig")
    log = run("build_gen.py", js, title, out, capped, **env)
    total = int(re.search(r"^notas (\d+)", log, re.M)[1])
    ok, stuck = map(int, re.search(r"confirmadas (\d+) \| presas (\d+)", log).groups())
    teclas, pico = map(int, re.search(r"teclas (\d+) grupos.*?pico/s (\d+)", log).groups())
    return out, {"teclas": teclas, "pico": pico, "notas": total, "confirmadas": ok, "presas": stuck, "limite": cap}


def _limpar_sobras(base):
    """Apaga pastas de trabalho com mais de 1 dia (janela fechada no meio de uma conversão)."""
    for pasta in base.glob("songahk_w_*"):
        try:
            if time.time() - pasta.stat().st_mtime > 86400:
                shutil.rmtree(pasta, ignore_errors=True)
        except OSError:
            pass


def _pasta_temp():
    """Pasta de trabalho sem acentos (o %TEMP% de um usuário como "João" quebraria o HOMR)."""
    publico = Path(os.environ.get("PUBLIC", tempfile.gettempdir()))
    for base in (Path(tempfile.gettempdir()), HERE.parent / "tmp", publico / "songahk"):
        if str(base).isascii():
            try:
                base.mkdir(parents=True, exist_ok=True)
                _limpar_sobras(base)
                return Path(tempfile.mkdtemp(prefix="songahk_w_", dir=base))
            except OSError:
                continue
    raise RuntimeError("Não há pasta temporária sem acentos: crie a pasta 'tmp' do projeto num caminho sem acentos.")


def _salvar(ahk, pasta=None):
    """Copia o .ahk para saida/ (ou `pasta`) sem sobrescrever conversões anteriores."""
    pasta = pasta or SAIDA
    pasta.mkdir(exist_ok=True)
    destino, n = pasta / ahk.name, 2
    while destino.exists():
        destino, n = pasta / f"{ahk.stem} ({n}){ahk.suffix}", n + 1
    return Path(shutil.copy(ahk, destino))


def convert(files, keys=61, bpm=None, columns="auto", progress=lambda f, m: None, fifths=None, model=None,
            nome=None):
    work = _pasta_temp()
    try:
        return _converter(work, files, keys, bpm, columns, progress, fifths, model, nome)
    finally:
        shutil.rmtree(work, ignore_errors=True)


def _converter(work, files, keys, bpm, columns, progress, fifths, model, nome=None):
    progress(0.02, "Recortando e limpando")
    origens = []
    fracas = []
    pages, avisos = preprocessar(files, columns, work, progress, origens, fracas)
    progress(0.05, "Conferindo se é de piano")
    try:
        instrumentos.conferir(pages)
    except instrumentos.NaoEhPiano:
        raise
    except Exception as e:      # sem o OCR a conversão segue: a conferência é só um aviso
        if sys.stderr:
            print(f"Não conferi os instrumentos: {type(e).__name__}: {e}", file=sys.stderr)
    if model == SEM_OLLAMA:
        model = None
    paginas, state = [], {"bar": Fraction(4), "fifths": fifths, "avisos": avisos}
    state["bpm_manual"] = bpm
    state["bpm_texto"] = _bpm_do_pdf(files)
    if model and not ollama_models():
        state["ollama_falhou"] = True
    bpm_imagem = None
    if not bpm and not state["bpm_texto"]:
        progress(0.08, "Procurando o BPM na imagem")
        bpm_imagem = _bpm_ocr(files[0])
        if not bpm_imagem and model and eh_visao(model) and not state.get("ollama_falhou"):
            bpm_imagem = _bpm_da_imagem(files[0], model)
        state["bpm_texto"] = bpm_imagem
    bar = Fraction(4)           # fórmula de compasso herdada da página anterior
    for i, png in enumerate(map(Path, pages)):
        partes = _dividir(png)
        with Image.open(png) as img:
            alta = img.height > img.width * 1.1
        if alta and len(partes) == 1:
            avisos.append(f"Página {i + 1}: não achei espaço entre sistemas, enviada inteira.")
        for j, parte in enumerate(partes):
            trecho = ("topo", "base")[j] if len(partes) > 1 else ""
            progress(0.1 + 0.75 * (i + j / len(partes)) / len(pages), f"HOMR: página {i + 1}/{len(pages)} {trecho}")
            try:
                xml = transcribe(parte, work / f"omr{i:03d}_{j}")
                if xml is None and (menor := _aparar(parte)):
                    xml = transcribe(menor, work / f"omr{i:03d}_{j}_b")
            except subprocess.TimeoutExpired:
                raise RuntimeError(f"O HOMR demorou demais na página {i + 1}.")
            xml = _melhor_leitura(Path(parte), xml, work / f"omr{i:03d}_{j}", fifths, bar)
            if xml is not None:
                try:
                    leitura = {"bar": bar, "fifths": fifths}
                    _ler_pagina(xml, leitura)
                    bar = leitura["bar"]
                except Exception:
                    pass                # xml_to_mid avisa sobre o arquivo inválido
            if fracas[i] and xml is not None:
                progress(0.1 + 0.75 * (i + (j + .5) / len(partes)) / len(pages),
                         f"Conferindo a página {i + 1} (baixa resolução)")
                state.setdefault("votos", {})[xml] = _leituras_extras(Path(parte), work / f"omr{i:03d}_{j}")
            state.setdefault("imagens", {})[xml] = str(parte)
            if xml is not None and not bpm:
                state.setdefault("marcas", {})[xml] = _marcas_de_andamento(parte)
            paginas.append((i + 1, f"{origens[i]} {trecho}".strip(), xml))
    progress(0.87, f"Montando MIDI{' + Ollama' if model else ''}")
    mid = work / "completo.mid"
    xml_to_mid(paginas, mid, state, model)
    mids = [mid]
    progress(0.92, "Gerando .ahk")
    out, info = midi_to_ahk(mids, _titulo(nome, files[0]), work, keys, bpm)
    if state.get("ollama_blocos_falhos"):
        avisos.append(f"Ollama falhou em {state['ollama_blocos_falhos']} trecho(s): {state['ollama_motivo']}")
    irregulares = state.get("irregulares", [])
    if irregulares:
        lista = ", ".join(f"p{p} c{c}" for p, c in irregulares[:12])
        avisos.append(f"{len(irregulares)} compasso(s) com duração diferente da fórmula: {lista}.")
    if bpm_imagem and state.get("usou_bpm_texto"):
        avisos.append(f"BPM {bpm_imagem} lido da imagem. Confira.")
    out, salvo = _entregar(out, avisos)
    info.update(andamento=state.get("andamento", []), salvo=salvo, paginas=len(pages), avisos=avisos, correcoes=state.get("correcoes", 0),
                ollama=None if not model else not state.get("ollama_falhou"))
    return out, info


def _titulo(nome, arquivo):
    # title_of espera um nome de arquivo: barras viram espaço e ".x" protege pontos ("Mr. Brightside")
    return title_of(re.sub(r"[\\/]", " ", nome).strip() + ".x" if nome and nome.strip() else arquivo)


def convert_midi(arquivo, keys=61, bpm=None, progress=lambda f, m: None, nome=None):
    """MIDI pronto -> .ahk, sem passar pela leitura de partitura. Toca na velocidade exata do arquivo."""
    work = _pasta_temp()
    try:
        progress(0.1, "Lendo o MIDI")
        limpo = work / "limpo.mid"
        avisos, bpms = midi.preparar(arquivo, limpo)
        progress(0.5, "Gerando .ahk")
        out, info = midi_to_ahk([limpo], _titulo(nome, arquivo), work, keys, bpm, lento="1.0")
        out, salvo = _entregar(out, avisos)
        # gravação ao vivo muda de BPM o tempo todo: a lista não ajudaria
        info.update(andamento=[] if bpm or len(bpms) > 12 else bpms, salvo=salvo, paginas=None, avisos=avisos,
                    correcoes=0, ollama=None)
        return out, info
    finally:
        shutil.rmtree(work, ignore_errors=True)


def _entregar(out, avisos):
    """Salva em saida/; se não der, numa pasta temporária. Devolve (arquivo, texto do lugar ou None)."""
    salvo = None
    try:
        out = salvo = _salvar(out)
    except OSError as e:
        avisos.append(f"Não consegui salvar em {SAIDA}: {e}. Use o botão Baixar.")
        # a pasta de trabalho é apagada: guarda uma cópia na pasta temporária, que o Gradio pode servir
        out = _salvar(out, Path(tempfile.gettempdir()) / "songahk_saida")
    return out, str(salvo) if salvo else None
