"""Desenha o ícone: teclas de piano com uma acesa em azul-bebê."""
import sys
from pathlib import Path

from PIL import Image, ImageDraw

L = 192 * 4
img = Image.new("RGB", (L, L), "#1a1130")
d = ImageDraw.Draw(img)
e = L / 44
for x, y, w, h, cor in ((7, 9, 9, 26, "#f6f2ff"), (17.5, 9, 9, 26, "#a8dcff"), (28, 9, 9, 26, "#f6f2ff"),
                        (13.5, 9, 6.5, 15, "#7a48f0"), (24, 9, 6.5, 15, "#7a48f0")):
    d.rounded_rectangle((x * e, y * e, (x + w) * e, (y + h) * e), radius=1.6 * e, fill=cor)
# ícone adaptável: o Android recorta no formato de cada marca, então o desenho fica no miolo
frente = Image.new("RGBA", (432, 432), (0, 0, 0, 0))
teclas = img.crop([int(v * e) for v in (6, 8, 38, 36)]).resize((252, 220), Image.LANCZOS)
frente.paste(teclas, (90, 106))
pasta = Path(sys.argv[1]) / "mipmap-xxxhdpi"
pasta.mkdir(parents=True, exist_ok=True)
frente.save(pasta / "frente.png", optimize=True)
adaptavel = Path(sys.argv[1]) / "mipmap-anydpi-v26"
adaptavel.mkdir(exist_ok=True)
(adaptavel / "icone.xml").write_text('''<?xml version="1.0" encoding="utf-8"?>
<adaptive-icon xmlns:android="http://schemas.android.com/apk/res/android">
    <background android:drawable="@color/fundo"/>
    <foreground android:drawable="@mipmap/frente"/>
</adaptive-icon>
''', encoding="utf-8")
