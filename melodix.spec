# -*- mode: python -*-
# pyinstaller melodix.spec  ->  dist/Melodix/
import re
import shutil
from PyInstaller.utils.hooks import collect_all, copy_metadata
from PyInstaller.utils.win32.versioninfo import (FixedFileInfo, StringFileInfo, StringStruct, StringTable, VarFileInfo,
                                                 VarStruct, VSVersionInfo)

datas = [("scripts/" + n, "scripts") for n in ("arrange_keys.py", "build_gen.py", "merge_mid.py", "base_legato.ahk")]
datas += [("melodix.ico", "."), ("tema", "tema"), ("testes", "testes")]
binaries, hidden = [], ["mido", "pymupdf"]
for pacote in ("homr", "rapidocr", "gradio", "gradio_client", "safehttpx", "groovy", "onnxruntime"):
    d, b, h = collect_all(pacote, include_py_files=True)
    datas, binaries, hidden = datas + d, binaries + b, hidden + h
for pacote in ("gradio", "gradio_client", "safehttpx", "groovy", "homr"):
    datas += copy_metadata(pacote)

VERSAO = re.search(r'^VERSAO = "([\d.]+)"', open("versao.py", encoding="utf-8").read(), re.M)[1]
numeros = tuple(map(int, VERSAO.split("."))) + (0,)
versao = VSVersionInfo(ffi=FixedFileInfo(filevers=numeros, prodvers=numeros), kids=[
    StringFileInfo([StringTable("041604B0", [
        StringStruct("ProductName", "Melodix"), StringStruct("FileDescription", "Melodix"),
        StringStruct("FileVersion", VERSAO), StringStruct("ProductVersion", VERSAO),
        StringStruct("OriginalFilename", "Melodix.exe"), StringStruct("LegalCopyright", "AGPL-3.0")])]),
    VarFileInfo([VarStruct("Translation", [0x0416, 1200])])])

a = Analysis(["app.py"], datas=datas, binaries=binaries, hiddenimports=hidden,
             module_collection_mode={"gradio": "py"})   # o Gradio lê o próprio código-fonte
pyz = PYZ(a.pure)
# sem console: a janela é a do janela.py, e os erros vão para arquivos/logs (registro.py)
exe = EXE(pyz, a.scripts, exclude_binaries=True, name="Melodix", console=False, upx=False,
          icon="melodix.ico", version=versao, contents_directory="arquivos")
COLLECT(exe, a.binaries, a.datas, name="Melodix", upx=False)

# código-fonte legível junto do programa (as licenças AGPL do HOMR e do PyMuPDF pedem o fonte)
fonte = DISTPATH + "/Melodix/arquivos/codigo_fonte"
shutil.copytree("scripts", fonte + "/scripts", dirs_exist_ok=True, ignore=shutil.ignore_patterns("__pycache__"))
shutil.copytree("tema", fonte + "/tema", dirs_exist_ok=True)
shutil.copytree("testes", fonte + "/testes", dirs_exist_ok=True)
for n in ("app.py", "versao.py", "tela.py", "janela.py", "visual.py", "personalizar.py", "historico.py", "piano.py", "registro.py", "melodix.ico", "melodix.spec", "preparar.py", "GERAR_EXE.bat",
          "INICIAR.bat", "requirements.txt", "LEIA-ME.txt", "README.md", "LICENSE"):
    shutil.copy(n, fonte)
