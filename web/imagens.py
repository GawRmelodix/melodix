"""As imagens do visual padrão para os apps de celular.  python web/imagens.py <pasta>
O GIF vira WebP com metade dos quadros: mesmo movimento, menos trabalho para um celular fraco."""
import sys
from pathlib import Path

from PIL import Image

padrao = Path(__file__).resolve().parent.parent / "tema/padrao"
destino = Path(sys.argv[1])
destino.mkdir(parents=True, exist_ok=True)
(destino / "entrada.webp").write_bytes((padrao / "entrada").read_bytes())
gif = Image.open(padrao / "fundo")
quadros, tempo = [], 0
for i in range(gif.n_frames):
    gif.seek(i)
    tempo += gif.info.get("duration") or 100
    if i % 2 == 0:
        quadros.append(gif.convert("RGB"))
quadros[0].save(destino / "fundo.webp", save_all=True, append_images=quadros[1:], duration=round(tempo / len(quadros)), loop=0, quality=70, method=2)
print("imagens:", round(sum(f.stat().st_size for f in destino.iterdir()) / 1024), "KB,", len(quadros), "quadros")
