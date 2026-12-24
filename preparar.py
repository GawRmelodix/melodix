"""Baixa, antes de empacotar, tudo que o programa baixaria no primeiro uso."""
import io, subprocess, sys, urllib.request, zipfile
from pathlib import Path
import numpy as np

subprocess.run([sys.executable, "-m", "homr.main", "--init"], check=True)
from rapidocr import RapidOCR
RapidOCR()(np.full((64, 256, 3), 255, np.uint8))

if sys.platform == "win32":
    url = "https://github.com/AutoHotkey/AutoHotkey/releases/download/v2.0.19/AutoHotkey_2.0.19.zip"
    pasta = Path("dist/Melodix/arquivos/AutoHotkey")
    pasta.mkdir(parents=True, exist_ok=True)
    with zipfile.ZipFile(io.BytesIO(urllib.request.urlopen(url, timeout=120).read())) as z:
        for nome in z.namelist():
            if nome in ("AutoHotkey64.exe", "license.txt"):
                z.extract(nome, pasta)
    if not (pasta / "AutoHotkey64.exe").is_file():
        sys.exit("AutoHotkey64.exe não veio no download")
