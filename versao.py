"""Versão e pasta do programa."""
import sys
from pathlib import Path

VERSAO = "3.1.0"
CONGELADO = getattr(sys, "frozen", False)     # rodando como Melodix.exe
# no .exe, tudo menos o Melodix.exe fica na pasta "arquivos"
BASE = Path(sys._MEIPASS) if CONGELADO else Path(__file__).resolve().parent
