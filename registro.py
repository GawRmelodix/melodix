"""Registros (logs) para descobrir problemas: um arquivo por vez que o programa abre, na pasta escondida "logs".

Guarda versão, ajustes, etapas e erros. Não guarda a partitura, e troca a pasta do usuário por "~"."""
import io
import os
import platform
import re
import sys
import time
from datetime import datetime
from pathlib import Path

QUANTOS = 10                    # arquivos guardados; os mais antigos são apagados
RESERVA = Path(os.environ.get("LOCALAPPDATA") or Path.home()) / "Melodix" / "logs"
PASTA = None                    # definida por iniciar()
_CASA = re.compile("|".join(re.escape(c) for c in {str(Path.home()), str(Path.home()).replace("\\", "\\\\"),
                                                  Path.home().as_posix()}), re.I)


class _Arquivo(io.TextIOWrapper):
    def write(self, texto):
        super().write(_CASA.sub("~", texto))
        self.flush()
        return len(texto)


def _esconder(pasta):
    if os.name == "nt":
        import ctypes
        ctypes.windll.kernel32.SetFileAttributesW(str(pasta), 0x2)


def _criar(base):
    """Pasta de logs ao lado do programa; se não der para gravar ali, a do usuário."""
    for pasta in (Path(base) / "logs", RESERVA):
        try:
            pasta.mkdir(parents=True, exist_ok=True)
            nome = f"melodix_{datetime.now():%Y-%m-%d_%H-%M-%S}_{os.getpid()}.txt"
            arquivo = _Arquivo(open(pasta / nome, "wb"), encoding="utf-8", errors="replace")
            _esconder(pasta)
            return pasta, arquivo
        except OSError:
            continue
    return None, open(os.devnull, "w", encoding="utf-8")


def iniciar(base, versao):
    """Sem console, tudo que iria para a tela preta vai para o registro."""
    global PASTA
    PASTA, arquivo = _criar(base)
    if PASTA:
        for velho in sorted(PASTA.glob("melodix_*.txt"))[:-QUANTOS]:
            try:
                velho.unlink()
            except OSError:
                pass
    sys.stdout = sys.stdout or arquivo
    sys.stderr = sys.stderr or arquivo
    anotar(f"Melodix {versao} | {platform.platform()} | Python {platform.python_version()} | "
           f"{os.cpu_count()} núcleos")


def anotar(texto):
    print(f"[{time.strftime('%H:%M:%S')}] {texto}", file=sys.stderr, flush=True)
