"""Descobre se a partitura é de outro instrumento, pelos nomes escritos à esquerda das pautas."""
import re
import unicodedata

from PIL import Image

# começo de nomes inteiros: um já basta
NOMES = ("trompet", "trumpet", "tuba", "bateria", "drum", "percuss", "sax", "clarinet", "flaut", "flute", "oboe", "fagot",
         "bassoon", "trombon", "trompa", "horn", "cornet", "flugel", "eufon", "euphon", "bombardin", "violin", "violon",
         "viola", "violao", "cello", "contrabai", "contrabass", "guitar", "ukulele", "banjo", "cavaquinho", "soprano",
         "contralto", "tenor", "baritono", "baritone", "vocal", "voice", "choir", "xilofon", "xylophon", "marimba",
         "vibrafon", "vibraphon", "glockenspiel", "timpan", "acordeon", "accordion")
# abreviaturas e palavras curtas: o OCR pode inventar uma, então precisam ser duas
CURTOS = {"tpt", "trp", "tu", "bat", "perc", "dr", "cl", "fl", "ob", "fg", "bsn", "tbn", "hn", "vln", "vla", "vlc", "vc",
          "cb", "gtr", "voz", "coro", "alto", "baixo", "bass", "caixa", "bumbo", "harpa", "harp", "strings", "cordas"}
# palavras que acompanham o nome sem dizer nada: "Trompete em Bb 1"
JUNTO = {"em", "in", "a", "b", "bb", "eb", "f", "c", "d", "sib", "mib", "fa", "do", "si", "mi", "bemol", "flat", "i", "ii",
         "iii", "iv", "solo", "set", "kit", "acustica", "eletrica", "eletrico", "acoustic", "electric", "ten", "bar", "sop",
         "bh", "ingles", "english", "french", "frances", "de", "doce", "transversal", "picc", "piccolo", "clef"}


class NaoEhPiano(RuntimeError):
    """A partitura é de outros instrumentos."""


def _palavras(texto):
    sem_acento = unicodedata.normalize("NFKD", texto).encode("ascii", "ignore").decode()
    return re.findall(r"[a-z]+", sem_acento.lower())


def pontos(texto):
    """2 = nome de instrumento, 1 = abreviatura, 0 = outra coisa. Só vale se não sobrar palavra desconhecida
    ("Trumpet Voluntary" é título, não nome de pauta)."""
    valor = 0
    for p in _palavras(texto):
        if p.startswith(NOMES):
            valor = 2
        elif p in CURTOS:
            valor = max(valor, 1)
        elif p not in JUNTO:
            return 0
    return valor


def outros_instrumentos(textos):
    """Nomes achados, se eles provarem que não é de piano; senão []. Canto com piano é aceito."""
    if any(p.startswith("pian") or p == "pno" for t in textos for p in _palavras(t)):
        return []
    achados = [t for t in textos if pontos(t)]
    return achados if sum(map(pontos, achados)) >= 2 else []


def conferir(paginas):
    """Levanta NaoEhPiano se alguma página for de outros instrumentos."""
    from scripts.andamento import _ler_texto
    for n, caminho in enumerate(paginas, 1):
        with Image.open(caminho) as img:
            margem = img.crop((0, 0, int(img.width * .2), img.height))
            textos = [t for *_, t in _ler_texto(margem)]
        if nomes := outros_instrumentos(textos):
            lista = ", ".join(list(dict.fromkeys(nomes))[:4])
            raise NaoEhPiano(f"A página {n} é de outros instrumentos ({lista}). "
                             "Procure a versão dessa música para piano.")
