@echo off
chcp 65001 >nul
cd /d "%~dp0"
set PY=.venv\Scripts\python.exe
if not exist "%PY%" (py -3 -m venv .venv 2>nul || python -m venv .venv)
if not exist "%PY%" goto erro
"%PY%" -m pip install -r requirements.txt pyinstaller
if errorlevel 1 goto erro
echo Empacotando (demora varios minutos)...
"%PY%" preparar.py
if errorlevel 1 goto erro
"%PY%" -m PyInstaller --noconfirm melodix.spec
if errorlevel 1 goto erro
rem o PyInstaller recria dist: o AutoHotkey entra depois
"%PY%" preparar.py
if errorlevel 1 goto erro
echo Compactando...
"%PY%" -c "import shutil; shutil.make_archive('dist/Melodix', 'zip', 'dist', 'Melodix')"
if errorlevel 1 goto erro
echo.
echo PRONTO: dist\Melodix.zip  (mande este arquivo; a pessoa extrai e abre Melodix.exe)
pause
exit /b 0
:erro
echo.
echo Falhou. Mande um print desta janela.
pause
exit /b 1
