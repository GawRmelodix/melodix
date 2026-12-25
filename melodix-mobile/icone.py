"""O logo do Melodix no formato adaptável do Android."""
import sys
from pathlib import Path

from PIL import Image

img = Image.new("RGB", (432, 432), "#060e17")
# o Android recorta no formato de cada marca e mostra só o miolo, de 288
lado = 300
img.paste(Image.open(Path(__file__).resolve().parent.parent / "tema/logo.webp").convert("RGB").resize((lado, lado), Image.LANCZOS), ((432 - lado) // 2,) * 2)
res = Path(sys.argv[1])
for p in ("mipmap-xxxhdpi", "mipmap-anydpi-v26"):
    (res / p).mkdir(parents=True, exist_ok=True)
img.save(res / "mipmap-xxxhdpi/frente.png", optimize=True)
(res / "mipmap-anydpi-v26/icone.xml").write_text("""<?xml version="1.0" encoding="utf-8"?>
<adaptive-icon xmlns:android="http://schemas.android.com/apk/res/android">
    <background android:drawable="@color/icone"/>
    <foreground android:drawable="@mipmap/frente"/>
</adaptive-icon>
""", encoding="utf-8")
