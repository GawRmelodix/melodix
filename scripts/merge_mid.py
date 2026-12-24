"""Concatenate .mid files in numeric order.  python3 -I merge_mid.py out.mid a.mid b.mid ..."""
import sys, re, os, mido
out, files = sys.argv[1], sorted(sys.argv[2:], key=lambda f: [int(x) for x in re.findall(r'\d+', os.path.basename(f))])
mids = [mido.MidiFile(f) for f in files]; tpb = mids[0].ticks_per_beat
HEAD = ('set_tempo', 'time_signature', 'key_signature')
tracks = {}; heads = []; names = {}; off = 0
for m in mids:
    end = 0; k = 0; found = []  # hands match by track name RH/LH, else by order
    for tr in m.tracks:
        t = 0; ev = []
        for x in tr:
            t += x.time; a = off + round(t * tpb / m.ticks_per_beat)
            if x.type in HEAD: found.append((a, x))
            elif x.type not in ('track_name', 'end_of_track'): ev.append((a, x))
        end = max(end, round(t * tpb / m.ticks_per_beat))
        nm = next((x for x in tr if x.type == 'track_name'), None)
        key = nm.name if nm and nm.name in ('RH', 'LH') else None
        if key or any(x.type == 'note_on' for x in tr):
            if not key: key = ('RH', 'LH')[k] if k < 2 else k
            k += 1
            if key not in names: names[key] = nm; tracks[key] = []
            tracks[key] += ev
    heads += sorted(found, key=lambda e: e[0]); off += end
last = {}; kept = []
for a, x in heads:
    v = x.copy(time=0)
    if x.type not in last or last[x.type] != v: kept.append((a, v)); last[x.type] = v
order = sorted(tracks, key=lambda k: {'RH': 0, 'LH': 1}.get(k, k))
o = mido.MidiFile(type=1, ticks_per_beat=tpb)
for i, ev in enumerate([kept] + [tracks[k] for k in order]):
    tr = mido.MidiTrack(); o.tracks.append(tr); p = 0
    if i and names[order[i - 1]]: tr.append(names[order[i - 1]].copy(time=0))
    for a, x in ev: tr.append(x.copy(time=a - p)); p = a
    tr.append(mido.MetaMessage('end_of_track', time=off - p))
o.save(out); print(len(files), "files,", round(o.length, 1), "s")
