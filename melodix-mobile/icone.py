"""O mesmo ícone do Melodix, no formato adaptável do Android."""
import sys
from pathlib import Path

from PIL import Image, ImageDraw

img = Image.new("RGBA", (1728, 1728), (0, 0, 0, 0))
d = ImageDraw.Draw(img)
e, dx, dy = 36, 72, 72
for x, y, w, h, cor in ((9, 10, 8, 24, "#f6f2ff"), (18, 10, 8, 24, "#f6f2ff"), (27, 10, 8, 24, "#f6f2ff"),
                        (14.5, 10, 5, 14, "#1a1130"), (24.5, 10, 5, 14, "#1a1130"), (27, 29, 8, 5, "#a8dcff")):
    d.rectangle((dx + x * e, dy + y * e, dx + (x + w) * e - 1, dy + (y + h) * e - 1), fill=cor)
res = Path(sys.argv[1])
for p in ("mipmap-xxxhdpi", "mipmap-anydpi-v26"):
    (res / p).mkdir(parents=True, exist_ok=True)
img.resize((432, 432), Image.LANCZOS).save(res / "mipmap-xxxhdpi/frente.png", optimize=True)
(res / "mipmap-anydpi-v26/icone.xml").write_text("""<?xml version="1.0" encoding="utf-8"?>
<adaptive-icon xmlns:android="http://schemas.android.com/apk/res/android">
    <background android:drawable="@color/roxo"/>
    <foreground android:drawable="@mipmap/frente"/>
</adaptive-icon>
""", encoding="utf-8")
