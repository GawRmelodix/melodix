"""Fit a MIDI to a keyboard. Octave doublings that do not fit are dropped instead of moved above the melody.
python3 -I arrange_keys.py in.mid out.mid out.json [low=36] [high=96]
61 keys = 36..96. 88 keys = 21..108 (only if the player script can press the Ctrl keys).
Other out-of-range or colliding notes move by whole octaves; C and C# share one physical key (Shift).
out.json is the input for the ahk skill converter."""
import sys, json, mido
from collections import defaultdict
src, om, oj = sys.argv[1:4]; LO, HI = (int(x) for x in (sys.argv[4:6] or (36, 96)))
m = mido.MidiFile(src); tpb = m.ticks_per_beat; notes = []; tempos = {}
for ti, tr in enumerate(m.tracks):
    t = 0; on = defaultdict(list)
    for x in tr:
        t += x.time
        if x.type == 'set_tempo': tempos[t] = x.tempo
        elif x.type == 'note_on' and x.velocity: on[x.note].append(t)
        elif x.type in ('note_on', 'note_off'):
            s = on[x.note].pop(0); notes.append([s, t - s, x.note, ti])
W = [0, 0, 1, 1, 2, 3, 3, 4, 4, 5, 5, 6]   # D# é Shift + a tecla do D, e A# é Shift + a do A
WK = '1234567890qwertyuiopasdfghjklzxcvbnm'
# 88 keys: 21..35 = Ctrl+1..t, 97..108 = Ctrl+y..j (same physical keys as the white keys)
key = lambda p: '1234567890qwert'[p - 21] if p < 36 else 'yuiopasdfghj'[p - 97] if p > 96 else WK[(p // 12 - 3) * 7 + W[p % 12]]
g = defaultdict(list)
for n in notes: g[n[0]].append(n)
moved = 0; dropped = set()
for s, l in g.items():
    used = set(); classes = set()
    for n in sorted(l, key=lambda n: (not LO <= n[2] <= HI, -n[2])):
        orig = p = n[2]
        while p < LO: p += 12
        while p > HI: p -= 12
        # fora do teclado e a mesma nota já soa em outra oitava: é só dobra de oitava. Levá-la para
        # cima jogava o baixo por cima da melodia (G1 virava G5). Uníssono exato também vira uma tecla só.
        fora = not LO <= orig <= HI
        if (fora and orig % 12 in classes) or (p == orig and (key(p), p) in used):
            dropped.add(id(n)); continue
        taken = {k for k, _ in used}
        c = [q for q in [p] + [p + d for d in (12, -12, 24, -24, 36, -36, 48, -48)]
             if LO <= q <= HI and key(q) not in taken]
        if not c:
            dropped.add(id(n)); continue
        used.add((key(c[0]), c[0])); classes.add(orig % 12); moved += c[0] != orig; n[2] = c[0]
notes = [n for n in notes if id(n) not in dropped]
def sec(tick):
    s = last = 0; tp = 500000
    for t, v in sorted(tempos.items()):
        if t >= tick: break
        s += (t - last) * tp; last, tp = t, v
    return (s + (tick - last) * tp) / 1e6 / tpb
ids = sorted({n[3] for n in notes})
json.dump({"header": {"bpm": round(mido.tempo2bpm(tempos.get(0, 500000)))}, "duration": max(sec(n[0] + n[1]) for n in notes),
           "tracks": [{"name": str(i), "notes": [{"midi": n[2], "time": sec(n[0]), "duration": sec(n[0] + n[1]) - sec(n[0])}
                      for n in notes if n[3] == i]} for i in ids]}, open(oj, 'w'))
o = mido.MidiFile(ticks_per_beat=tpb)
for i, tr in enumerate(m.tracks):
    T = mido.MidiTrack(); o.tracks.append(T)
    meta = []; a = 0
    for x in tr:
        a += x.time
        if x.is_meta and x.type != 'end_of_track': meta.append((a, -1, x))
    ev = sorted(meta + [(s, 1, p) for s, d, p, ti in notes if ti == i] + [(s + d, 0, p) for s, d, p, ti in notes if ti == i], key=lambda e: e[:2])
    last = 0
    for t, on_, p in ev:
        T.append(p.copy(time=t - last) if on_ < 0 else mido.Message('note_on' if on_ else 'note_off', note=p, velocity=80 if on_ else 0, time=t - last)); last = t
o.save(om)
print(len(notes), "notes, moved", moved, "dropped", len(dropped))
