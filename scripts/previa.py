"""Lê um .ahk gerado e calcula quando cada tecla é apertada e solta, com as mesmas regras do base_legato.ahk
(ParseSheet, BuildActions e PressGroup). Se mudar o motor lá, mude aqui."""
import math
import re
from pathlib import Path

NOMES = {"C": 0, "D": 2, "E": 4, "F": 5, "G": 7, "A": 9, "B": 11}
BRANCAS = "1234567890qwertyuiopasdfghjklzxcvbnm"
AJUSTES = ("TimeScale", "MinHold", "RetriggerGap", "KeyGap", "ShiftGap", "MinKeyGap", "SendCost", "MaxHoldMs",
           "MaxHeldKeys", "MinGroupGap", "MaxKeysPerSec")
NOTA = re.compile(r"([A-G])(#?)(\d)(?:/(\d+))?")


def _tecla(altura):
    """(modificador, tecla física): '^' = Ctrl, '+' = Shift, '' = nenhum. None se estiver fora do piano."""
    if 21 <= altura < 36:
        return "^", "1234567890qwert"[altura - 21]
    if 96 < altura <= 108:
        return "^", "yuiopasdfghj"[altura - 97]
    if not 36 <= altura <= 96:
        return None
    grau = [0, 0, 1, 1, 2, 3, 3, 4, 4, 5, 5, 6][altura % 12]
    return "+" if altura % 12 in (1, 3, 6, 8, 10) else "", BRANCAS[(altura // 12 - 3) * 7 + grau]


def _ler(texto):
    cifra = re.search(r'Sheet := "\n\(\n(.*?)\n\)"', texto, re.S)
    if not cifra:
        raise RuntimeError("Não achei a música dentro desse .ahk.")
    aj = {}
    for nome in AJUSTES:
        valor = re.search(rf"(?m)^{nome}\s*:=\s*([\d.]+)", texto)
        if not valor:
            raise RuntimeError(f"Não achei o ajuste {nome} nesse .ahk.")
        aj[nome] = float(valor[1])
    grupos, t = [], 0.0
    for m in re.finditer(r"~(\d+)|\[([^\]]*)\]|[A-G]#?\d(?:/\d+)?", cifra[1]):
        if m[1]:
            t += int(m[1]) * aj["TimeScale"]
            continue
        notas = []
        for letra, sus, oitava, dur in NOTA.findall(m[2] if m[2] is not None else m[0]):
            altura = 12 * (int(oitava) + 1) + NOMES[letra] + bool(sus)
            if tecla := _tecla(altura):
                notas.append({"altura": altura, "mod": tecla[0], "tecla": tecla[1], "dur": int(dur or 0)})
        if notas:
            grupos.append([t, notas])
    return grupos, aj


def _escolher(notas, lim):
    """A mais aguda, a mais grave e depois as mais longas, na ordem original."""
    if len(notas) <= lim:
        return notas
    ordem = sorted(range(len(notas)), key=lambda i: (-notas[i]["dur"], -notas[i]["altura"]))
    fica = [max(range(len(notas)), key=lambda i: notas[i]["altura"])]
    grave = min(range(len(notas)), key=lambda i: notas[i]["altura"])
    if lim >= 2 and grave not in fica:
        fica.append(grave)
    fica += [i for i in ordem if i not in fica][:max(0, int(lim) - len(fica))]
    return [notas[i] for i in sorted(fica)]


def agenda(texto):
    """[(instante ms, aperta?, grupo ou tecla)], como o BuildActions; cada grupo é (notas, espaço entre teclas)."""
    grupos, aj = _ler(texto)
    ultima, todas, recentes, prontos = {}, [], [], []
    for i, (t, notas) in enumerate(grupos):
        vistas, cand = {}, []
        for n in notas:
            if n["tecla"] in vistas:
                vistas[n["tecla"]]["dur"] = max(vistas[n["tecla"]]["dur"], n["dur"])
                continue
            vistas[n["tecla"]] = n
            cand.append(n)
        lim, vao = 99, None
        if i + 1 < len(grupos):
            vao = grupos[i + 1][0] - t
            lim = min(lim, max(1, 1 + math.floor((0.7 * vao - 2 * aj["ShiftGap"]) / (aj["MinKeyGap"] + aj["SendCost"]))))
        if aj["MaxKeysPerSec"] > 0:
            usadas = 0
            for quando, quantas in reversed(recentes):
                if quando <= t - 1000:
                    break
                usadas += quantas
            lim = min(lim, max(1, aj["MaxKeysPerSec"] - usadas))
        notas = _escolher(cand, lim)
        recentes.append((t, len(notas)))
        mods = {n["mod"] for n in notas}
        espaco = aj["KeyGap"]
        if len(notas) > 1 and vao is not None:
            cabe = 0.7 * vao - 2 * aj["ShiftGap"] * (("+" in mods) + ("^" in mods))
            if (len(notas) - 1) * (espaco + aj["SendCost"]) > cabe:
                espaco = max(aj["MinKeyGap"], cabe / (len(notas) - 1) - aj["SendCost"])
        for n in notas:
            n["t"], n["prox"] = t, 1e12
            if n["tecla"] in ultima:
                ultima[n["tecla"]]["prox"] = t
            ultima[n["tecla"]] = n
            todas.append(n)
        prontos.append((t, notas, espaco))
    if not prontos:
        raise RuntimeError("Esse .ahk não tem nenhuma nota.")
    acoes = [(t, 1, (notas, espaco)) for t, notas, espaco in prontos]
    for n in todas:
        dur = n["dur"] * aj["TimeScale"] if n["dur"] else 70
        segura = min(max(dur, aj["MinHold"]), aj["MaxHoldMs"])
        if n["t"] >= prontos[-1][0] and n["prox"] == 1e12:
            segura = max(dur, 300)
        fim = max(min(n["t"] + segura, n["prox"] - aj["RetriggerGap"]), n["t"] + 20)
        acoes.append((min(fim, n["prox"] - 3), 0, n["tecla"]))
    acoes.sort(key=lambda a: a[:2])
    return acoes, aj


def simular(texto):
    """[[altura, início ms, fim ms]] do que o jogo recebe, em ordem de início."""
    acoes, aj = agenda(texto)
    saida, presas = [], {}          # presas: tecla física -> posição em `saida`
    agora, ultimo = 0.0, -1e9

    def soltar(tecla, t):
        nota = saida[presas.pop(tecla)]
        nota[2] = max(t, nota[1] + 1)

    for t, aperta, dado in acoes:
        agora = max(agora, t)
        if not aperta:
            if dado in presas:
                soltar(dado, agora)
            continue
        notas, espaco = dado
        agora = ultimo = max(agora, ultimo + aj["MinGroupGap"])
        while aj["MaxHeldKeys"] and presas and len(presas) + len(notas) > aj["MaxHeldKeys"]:
            soltar(min(presas, key=lambda k: saida[presas[k]][1]), agora)
        # o script aperta primeiro as do Ctrl, depois as do Shift e por fim as brancas
        blocos = [(m, [n for n in notas if n["mod"] == m]) for m in ("^", "+", "")]
        blocos = [b for b in blocos if b[1]]
        for i, (mod, bloco) in enumerate(blocos):
            agora += espaco if i else 0
            agora += aj["ShiftGap"] if mod else 0
            for j, n in enumerate(bloco):
                agora += espaco if j else 0
                if n["tecla"] in presas:
                    soltar(n["tecla"], agora)
                presas[n["tecla"]] = len(saida)
                saida.append([n["altura"], agora, agora])
            agora += aj["ShiftGap"] if mod else 0
    for tecla in list(presas):
        soltar(tecla, agora + 300)
    return [[a, round(i), max(round(f), round(i) + 1)] for a, i, f in saida]


def ler(caminho):
    return simular(Path(caminho).read_text(encoding="utf-8-sig"))
