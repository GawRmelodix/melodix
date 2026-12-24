"""Prepara um MIDI baixado da internet para virar .ahk: só as notas de piano, com início e fim certos."""
import io
from collections import Counter, defaultdict

import mido

from scripts.instrumentos import NaoEhPiano

PERCUSSAO = 9                   # canal 10 do MIDI é sempre bateria
FAMILIAS = ("piano", "percussão melódica", "órgão", "violão ou guitarra", "baixo", "cordas", "orquestra", "metais",
            "sax ou palheta", "flauta", "sintetizador", "sintetizador", "sintetizador", "instrumento étnico",
            "percussão", "efeitos")


def _abrir(caminho):
    with open(caminho, "rb") as f:
        dados = f.read()
    inicio = dados[:4096].find(b"MThd")         # alguns .mid vêm dentro de um arquivo RIFF
    if inicio < 0:
        raise RuntimeError("Esse arquivo não é um MIDI de verdade. Baixe de novo ou tente outro.")
    try:
        m = mido.MidiFile(file=io.BytesIO(dados[inicio:]), clip=True)
    except Exception as e:
        raise RuntimeError(f"Não consegui ler esse MIDI: o arquivo parece estragado ({type(e).__name__}). "
                           "Baixe de novo ou tente outro.") from e
    if m.ticks_per_beat <= 0:
        raise RuntimeError("Esse MIDI marca o tempo de um jeito que o Melodix não entende. Tente outro arquivo.")
    return m


def _notas(m):
    """[(início, fim, altura, faixa, canal, programa)] em ticks. Nota sem fim termina na repetição dela ou no
    fim da faixa; fim sem nota é ignorado."""
    eventos, fins = [], []
    for i, faixa in enumerate(m.tracks):
        t = 0
        for msg in faixa:
            t += msg.time
            if msg.type in ("note_on", "note_off", "program_change"):
                eventos.append((t, msg.type != "program_change", i, msg))
        fins.append(t)
    # no mesmo instante, a troca de instrumento vale antes da nota, mesmo que esteja em outra faixa
    eventos.sort(key=lambda e: e[:2])
    programa, abertas, notas = defaultdict(int), defaultdict(list), []
    for t, _, i, msg in eventos:
        if msg.type == "program_change":
            programa[msg.channel] = msg.program
            continue
        fila = abertas[i, msg.channel, msg.note]
        if msg.type == "note_on" and msg.velocity:
            fila.append(len(notas))
            notas.append([t, None, msg.note, i, msg.channel, programa[msg.channel]])
        elif fila:
            notas[fila.pop(0)][1] = t
    proxima = {}
    for n in reversed(notas):
        chave = (n[3], n[4], n[2])
        if n[1] is None:
            n[1] = proxima.get(chave, fins[n[3]])
        n[1] = max(n[1], n[0] + 1)
        proxima[chave] = n[0]
    return notas


def preparar(origem, destino):
    """Grava em `destino` um MIDI só com o piano. Devolve (avisos, [BPMs])."""
    m = _abrir(origem)
    notas = _notas(m)
    if not notas:
        raise RuntimeError("Esse MIDI não tem nenhuma nota.")
    piano = [n for n in notas if n[4] != PERCUSSAO and n[5] < 8]
    outros = Counter("bateria" if n[4] == PERCUSSAO else FAMILIAS[n[5] // 8]
                     for n in notas if n[4] == PERCUSSAO or n[5] >= 8)
    lista = ", ".join(nome for nome, _ in outros.most_common(4))
    if not piano:
        raise NaoEhPiano(f"Esse MIDI é de outros instrumentos ({lista}). Procure a versão dessa música para piano.")
    avisos = [f"Esse MIDI tem outros instrumentos ({lista}). Usei só a parte do piano, então pode faltar melodia."] if outros else []

    tempos, t = {}, 0
    for faixa in m.tracks:
        t = 0
        for msg in faixa:
            t += msg.time
            if msg.type == "set_tempo" and msg.tempo > 0:
                tempos[t] = msg.tempo
    tempos.setdefault(0, 500000)
    limpo = mido.MidiFile(type=1, ticks_per_beat=m.ticks_per_beat)

    def gravar(eventos):
        faixa, antes = mido.MidiTrack(), 0
        for t, _, msg in sorted(eventos, key=lambda e: e[:2]):
            faixa.append(msg.copy(time=t - antes))
            antes = t
        limpo.tracks.append(faixa)

    gravar([(t, 0, mido.MetaMessage("set_tempo", tempo=v)) for t, v in tempos.items()])
    for grupo in sorted({(n[3], n[4]) for n in piano}):
        gravar([e for a, b, altura, i, canal, _ in piano if (i, canal) == grupo
                for e in ((a, 1, mido.Message("note_on", note=altura, velocity=80)),
                          (b, 0, mido.Message("note_off", note=altura)))])
    limpo.save(destino)

    fim = max(n[1] for n in piano)
    bpms = []
    for t in sorted(tempos):
        if t < fim and (not bpms or bpms[-1] != round(mido.tempo2bpm(tempos[t]))):
            bpms.append(round(mido.tempo2bpm(tempos[t])))
    return avisos, bpms
