# -*- mode: python -*-
# pyinstaller melodix.spec  ->  dist/Melodix/
from PyInstaller.utils.hooks import collect_all, copy_metadata

datas = [("scripts/" + n, "scripts") for n in ("arrange_keys.py", "build_gen.py", "merge_mid.py", "base_legato.ahk")]
binaries, hidden = [], ["mido", "pymupdf"]
for pacote in ("homr", "rapidocr", "gradio", "gradio_client", "safehttpx", "groovy", "onnxruntime"):
    d, b, h = collect_all(pacote, include_py_files=True)
    datas, binaries, hidden = datas + d, binaries + b, hidden + h
for pacote in ("gradio", "gradio_client", "safehttpx", "groovy", "homr"):
    datas += copy_metadata(pacote)

a = Analysis(["app.py"], datas=datas, binaries=binaries, hiddenimports=hidden,
             module_collection_mode={"gradio": "py"})   # o Gradio lê o próprio código-fonte
pyz = PYZ(a.pure)
# a janela preta fica: mostra erros, e fechá-la encerra o programa
exe = EXE(pyz, a.scripts, exclude_binaries=True, name="Melodix", console=True, upx=False)
COLLECT(exe, a.binaries, a.datas, name="Melodix", upx=False)

# código-fonte legível junto do programa (as licenças AGPL do HOMR e do PyMuPDF pedem o fonte)
import shutil
fonte = "dist/Melodix/codigo_fonte"
shutil.copytree("scripts", fonte + "/scripts", dirs_exist_ok=True, ignore=shutil.ignore_patterns("__pycache__"))
for n in ("app.py", "melodix.spec", "preparar.py", "GERAR_EXE.bat", "INICIAR.bat", "requirements.txt", "LEIA-ME.txt"):
    shutil.copy(n, fonte)
