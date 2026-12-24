@echo off
chcp 65001 >nul
cd /d "%~dp0"
if exist ".venv\ok_homr" goto run
echo Primeira execucao: instalando dependencias (precisa de internet so desta vez)...
py -3 -m venv .venv 2>nul || python -m venv .venv
if errorlevel 1 goto erro
".venv\Scripts\python.exe" -c "import sys; sys.exit(not (3,11) <= sys.version_info[:2] < (3,16))"
if errorlevel 1 goto versao
".venv\Scripts\python.exe" -m pip install -r requirements.txt
if errorlevel 1 goto erro
echo Baixando os modelos do HOMR (so na primeira vez)...
".venv\Scripts\python.exe" -m homr.main --init
if errorlevel 1 goto erro
echo ok> ".venv\ok_homr"
:run
".venv\Scripts\python.exe" app.py
if errorlevel 1 goto erro
exit /b 0
:versao
echo O HOMR exige Python 3.11 a 3.15. Apague a pasta .venv e instale uma dessas versoes.
pause
exit /b 1
:erro
echo.
echo Falhou. Verifique se o Python 3.11+ esta instalado (marque "Add to PATH").
pause
exit /b 1
