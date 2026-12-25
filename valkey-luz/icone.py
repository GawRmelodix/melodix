"""Transforma icone.jpg no ícone do app (formato adaptável do Android) e no desenho do topo da tela."""
import sys
from pathlib import Path

from PIL import Image

res = Path(sys.argv[1])
arte = Image.open(Path(__file__).with_name("icone.jpg")).convert("RGB")
fundo = arte.getpixel((20, 20))
# o Android recorta no formato de cada marca e só garante o miolo: o círculo dourado (centro 511,518) ocupa a parte visível
lado = round(432 * arte.width / 1024 * .88)
desenho = arte.resize((lado, lado), Image.LANCZOS)
frente = Image.new("RGB", (432, 432), fundo)
frente.paste(desenho, (216 - round(lado * 511 / 1024), 216 - round(lado * 518 / 1024)))
for p in ("mipmap-xxxhdpi", "mipmap-anydpi-v26"):
    (res / p).mkdir(parents=True, exist_ok=True)
frente.save(res / "mipmap-xxxhdpi/frente.png", optimize=True)
(res / "values/icone.xml").write_text(f"""<?xml version="1.0" encoding="utf-8"?>
<resources><color name="icone">#{'%02x%02x%02x' % fundo}</color></resources>
""", encoding="utf-8")
(res / "mipmap-anydpi-v26/icone.xml").write_text("""<?xml version="1.0" encoding="utf-8"?>
<adaptive-icon xmlns:android="http://schemas.android.com/apk/res/android">
    <background android:drawable="@color/icone"/>
    <foreground android:drawable="@mipmap/frente"/>
</adaptive-icon>
""", encoding="utf-8")
k = arte.width / 1024
arte.crop([round(v * k) for v in (141, 148, 881, 888)]).resize((160, 160), Image.LANCZOS).save(res.parent / "assets/icone.png", optimize=True)
