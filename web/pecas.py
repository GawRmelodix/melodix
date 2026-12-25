"""Junta em `destino` tudo que lê partitura no aparelho: o código do PC, os modelos e as peças de navegador.
As peças (Pyodide, ONNX Runtime Web e PDF.js) ficam fora do projeto, em ferramentas-web."""
import json
import shutil
import zipfile
from pathlib import Path

RAIZ = Path(__file__).resolve().parent.parent
PACOTES = RAIZ / ".venv/Lib/site-packages"
PECAS = RAIZ.parent.parent / "ferramentas-web"
SEM = ("inference_engine/pytorch/networks", "inference_engine/tensorrt", "inference_engine/openvino", "inference_engine/paddle",
       "inference_engine/mnn", "mido/scripts", "__pycache__")

CREDITOS = """O leitor de partitura do Melodix usa estes programas livres, sem alterações no código deles:

HOMR 1.0.0            AGPL-3.0           https://github.com/liebharc/homr
RapidOCR 3.10.1       Apache-2.0         https://github.com/RapidAI/RapidOCR
Pyodide 314.0.8       MPL-2.0            https://github.com/pyodide/pyodide
ONNX Runtime 1.31.1   MIT                https://github.com/microsoft/onnxruntime
PDF.js                Apache-2.0         https://github.com/mozilla/pdf.js
OpenCV, NumPy, Pillow, Mido, OmegaConf, PyYAML, tqdm, colorlog, packaging, typing_extensions
As licenças dos pacotes Python estão dentro do leitor.zip.
O código do Melodix, com a parte que liga tudo: https://github.com/GawRmelodix/melodix
"""


def _codigo(destino):
    with zipfile.ZipFile(destino, "w", zipfile.ZIP_DEFLATED, compresslevel=9) as z:
        def por(origem, nome):
            # data fixa: o mesmo código gera sempre o mesmo arquivo
            i = zipfile.ZipInfo(nome, (2024, 1, 1, 0, 0, 0))
            i.compress_type = zipfile.ZIP_DEFLATED
            z.writestr(i, origem.read_bytes())
        for p in ("homr", "rapidocr", "omegaconf", "antlr4", "yaml", "colorlog", "tqdm", "mido", "packaging"):
            for f in sorted((PACOTES / p).rglob("*")):
                nome = f.relative_to(PACOTES).as_posix()
                if f.suffix in (".py", ".json", ".yaml", ".txt") and not any(s in nome for s in SEM):
                    por(f, nome)
        for d in sorted(PACOTES.glob("*.dist-info")):
            if d.name.lower().split("-")[0] in ("homr", "rapidocr", "omegaconf", "pyyaml", "colorlog", "tqdm", "mido", "packaging", "typing_extensions"):
                for f in sorted(d.rglob("*")):
                    if f.is_file() and (f.name == "METADATA" or "licen" in f.name.lower() or "copying" in f.name.lower()):
                        por(f, f.relative_to(PACOTES).as_posix())
        por(PACOTES / "typing_extensions.py", "typing_extensions.py")
        for f in ("__init__", "andamento", "instrumentos", "midi", "pipeline"):
            por(RAIZ / f"scripts/{f}.py", f"scripts/{f}.py")
        for f in ("onnxruntime", "leitor"):
            por(RAIZ / f"web/leitor/{f}.py", f"{f}.py")


def montar(destino):
    import onnxruntime
    destino = Path(destino)
    destino.mkdir(parents=True, exist_ok=True)
    modelos = sorted([*(PACOTES / "homr").rglob("*.onnx"), *(PACOTES / "rapidocr/models").glob("*.onnx")], key=lambda f: f.stat().st_size)
    for f in [RAIZ / "web/leitor/leitor.js", RAIZ / "web/leitor/modelos.js", *modelos, *(f for f in PECAS.rglob("*") if f.is_file())]:
        alvo = destino / ("LICENSE-pdfjs" if f.name == "LICENSE" else f.name)
        if not alvo.exists() or alvo.stat().st_size != f.stat().st_size or alvo.stat().st_mtime < f.stat().st_mtime:
            shutil.copy2(f, alvo)
    (destino / "CREDITOS.txt").write_text(CREDITOS, encoding="utf-8", newline="\n")
    _codigo(destino / "leitor.zip")
    dados = {}
    for f in modelos:
        if f.parent.name == "models":
            m = onnxruntime.InferenceSession(str(f), providers=["CPUExecutionProvider"]).get_modelmeta().custom_metadata_map
            if "character" in m:
                dados[f.name] = {"character": m["character"]}
    tamanhos = {f.name: f.stat().st_size for f in sorted(destino.iterdir()) if f.name != "lista.json"}
    por_pega = [f.name for f in modelos] + ["leitor.zip"]
    (destino / "lista.json").write_text(json.dumps({"modelos": [f.name for f in modelos], "tamanhos": tamanhos, "dados": dados,
                                                    "total": sum(tamanhos[n] for n in por_pega)}, ensure_ascii=False), encoding="utf-8", newline="\n")
    return sum(tamanhos.values())


if __name__ == "__main__":
    import sys
    print("leitor:", round(montar(sys.argv[1]) / 1e6), "MB")
