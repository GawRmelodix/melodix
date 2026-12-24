"""Mudanças de andamento escritas na partitura: "♩ = 80", accel., rit., a tempo.

O HOMR não lê essas marcas. Aqui o RapidOCR acha o texto acima de cada sistema, as barras de compasso dizem
em que compasso ele está, e o accel./rit. vira uma rampa até a próxima marca com número."""
import re
from fractions import Fraction

import numpy as np
from PIL import Image

BPM_MIN, BPM_MAX = 30, 300
SEM_ALVO = 1.2                # accel./rit. sem número depois: muda 20% ...
COMPASSOS_SEM_ALVO = 4        # ... ao longo de 4 compassos
PADROES = (
    # o OCR às vezes lê "=" como "-"; o sinal é exigido para não pegar número de compasso
    ("bpm", re.compile(r"(?<!\d)(?:=|(?:(?<=^)|(?<=^.)|(?<=^..))[-–—](?=\s*\d{2,3}\s*$))\s*(?:c(?:a)?\.\s*)?(\d{2,3})(?!\d)")),
    ("acelera", re.compile(r"\b(?:accel|string(?:endo)?\b|affrett)", re.I)),
    ("freia", re.compile(r"\b(?:rit(?:\b|ard|en)|rall)", re.I)),
    ("volta", re.compile(r"\ba\s*tempo\b|\btempo\s*(?:primo|I\b|1)", re.I)),
)
_ocr = None


def _ler_texto(img):
    global _ocr
    if _ocr is None:
        from rapidocr import RapidOCR
        _ocr = RapidOCR()
    r = _ocr(np.array(img.convert("RGB")))
    if r.boxes is None or not r.txts:
        return []
    return [(float(b[:, 0].min()), float(b[:, 1].min()), float(b[:, 0].max()), float(b[:, 1].max()), t)
            for b, t in zip(r.boxes, r.txts)]


def achar_marcas(texto):
    """[(posição relativa no texto, tipo, valor)] de uma linha lida pelo OCR."""
    achadas = []
    for tipo, padrao in PADROES:
        for m in padrao.finditer(texto):
            valor = int(m[1]) if tipo == "bpm" else None
            if valor is None or BPM_MIN <= valor <= BPM_MAX:
                achadas.append((m.start() / max(1, len(texto)), tipo, valor))
    return sorted(achadas, key=lambda a: a[0])


def _corridas(coluna, minimo):
    """Trechos verticais escuros com pelo menos `minimo` pixels."""
    d = np.diff(np.concatenate(([0], coluna.view(np.int8), [0])))
    return [(int(a), int(b)) for a, b in zip(np.flatnonzero(d == 1), np.flatnonzero(d == -1)) if b - a >= minimo]


def sistemas(g, espaco):
    """[(y0, y1, [x das barras])] de cima para baixo. As barras cruzam as duas pautas do piano: são os únicos
    traços verticais com mais de 9 espaços."""
    escuro = g < 170
    largo = escuro.copy()                       # tolera barra levemente inclinada
    largo[:, 1:] |= escuro[:, :-1]
    largo[:, :-1] |= escuro[:, 1:]
    grupos = []                                 # [y0, y1, [x]]
    for x in np.flatnonzero(largo.sum(0) >= 9 * espaco):
        for a, b in _corridas(largo[:, x], 9 * espaco):
            for s in grupos:
                if min(b, s[1]) - max(a, s[0]) > .7 * min(b - a, s[1] - s[0]):
                    s[0], s[1] = min(s[0], a), max(s[1], b)
                    s[2].append(int(x))
                    break
            else:
                grupos.append([a, b, [int(x)]])
    saida = []
    for y0, y1, xs in sorted(grupos):
        barras = []
        for x in sorted(xs):
            if barras and x - barras[-1][1] <= 1.5 * espaco:    # barra dupla, final ou de ritornelo
                barras[-1][1] = x
            else:
                barras.append([x, x])
        # colchete e linha de abertura ficam juntos no começo: vale a borda direita deles
        xs = [barras[0][1]] + [(a + b) / 2 for a, b in barras[1:]]
        if len(xs) > 1 and xs[1] - xs[0] < 3 * espaco:
            xs.pop(0)
        if len(xs) > 1:
            saida.append((y0, y1, xs))
    return saida


def ler_marcas(caminho, espaco):
    """(marcas, compassos vistos). Marca: (compasso a partir de 0, fração do compasso, tipo, valor)."""
    with Image.open(caminho) as img:
        img = img.convert("L")
        g = np.array(img)
    marcas, primeiro, fim_anterior = [], 0, 0
    for y0, y1, barras in sistemas(g, espaco):
        topo = max(fim_anterior, int(y0 - 14 * espaco))
        if y0 - topo > espaco:
            for x0, _, x1, _, texto in _ler_texto(img.crop((0, topo, img.width, int(y0 + espaco)))):
                for relativo, tipo, valor in achar_marcas(texto):
                    # a nota antes do "=" faz parte da marca: num texto só com ela, vale o começo do texto
                    x = x0 if relativo < .4 else x0 + relativo * (x1 - x0)
                    i = max(0, sum(b <= x + 1.5 * espaco for b in barras[:-1]) - 1)
                    fracao = (x - barras[i]) / (barras[i + 1] - barras[i])
                    # clave, armadura e fórmula empurram as notas do 1º compasso para a direita
                    limite = .55 if i == 0 else .3
                    marcas.append((primeiro + i, 0.0 if fracao < limite else min(fracao, .95), tipo, valor))
        primeiro += len(barras) - 1
        fim_anterior = y1
    return sorted(marcas, key=lambda m: m[:2]), primeiro


def montar_tempos(marcas, duracoes, inicial):
    """[(posição em semínimas, BPM)] na ordem escrita. `marcas`: (posição, tipo, valor)."""
    total = sum(duracoes)
    bpm = base = float(inicial)
    tempos, incertas = [(Fraction(0), bpm)], 0
    marcas = sorted(marcas, key=lambda m: m[0])
    for i, (pos, tipo, valor) in enumerate(marcas):
        if tipo == "bpm":
            bpm = base = float(valor)
            tempos.append((pos, bpm))
            continue
        if tipo == "volta":
            bpm = base
            tempos.append((pos, bpm))
            continue
        sobe = tipo == "acelera"
        proxima = next((m for m in marcas[i + 1:] if m[0] > pos), None)
        fim = proxima[0] if proxima else total
        if proxima and proxima[1] == "bpm" and (proxima[2] > bpm) == sobe and proxima[2] != bpm:
            alvo = float(proxima[2])
        elif proxima and proxima[1] == tipo:
            # "accel." repetido no caminho: divide a subida até o próximo número
            numero = next((m for m in marcas[i + 1:] if m[1] != tipo), None)
            if numero and numero[1] == "bpm" and (numero[2] > bpm) == sobe:
                alvo = bpm + (numero[2] - bpm) * float((fim - pos) / (numero[0] - pos))
            else:
                alvo = None
        else:
            alvo = None
        if alvo is None:
            incertas += 1
            alvo = bpm * SEM_ALVO if sobe else bpm / SEM_ALVO
            media = Fraction(total) / max(1, len(duracoes))
            fim = min(fim, pos + COMPASSOS_SEM_ALVO * media)
        alvo = min(BPM_MAX, max(BPM_MIN, alvo))
        passos = max(1, int(fim - pos))         # um degrau por tempo
        for k in range(1, passos + 1):
            tempos.append((pos + (fim - pos) * Fraction(k, passos + 1), bpm + (alvo - bpm) * k / (passos + 1)))
        if fim < total:
            tempos.append((fim, alvo))
        bpm = alvo
    ultimos = {}
    for pos, valor in tempos:                   # na mesma posição vale a última
        ultimos[pos] = valor
    return sorted(ultimos.items()), incertas


def aplicar(compassos, marcas, inicial):
    """Grava em cada compasso os tempos dele, começando pelo BPM em vigor (assim os ritornelos também acertam).
    `marcas`: (índice do compasso, fração, tipo, valor). Devolve quantos accel./rit. ficaram sem alvo."""
    duracoes = [Fraction(c["duracao"]) for c in compassos]
    inicios = [sum(duracoes[:i], Fraction(0)) for i in range(len(duracoes))]
    posicoes = [(inicios[i] + round(Fraction(f) * duracoes[i]), tipo, valor) for i, f, tipo, valor in marcas]
    tempos, incertas = montar_tempos(posicoes, duracoes, inicial)
    for c, inicio, duracao in zip(compassos, inicios, duracoes):
        vigente = [v for p, v in tempos if p <= inicio][-1]
        c["tempos"] = [(Fraction(0), vigente)] + [(p - inicio, v) for p, v in tempos if inicio < p < inicio + duracao]
    return incertas
