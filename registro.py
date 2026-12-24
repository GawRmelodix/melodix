"""Registros (logs) para descobrir problemas: um arquivo por vez que o programa abre, na pasta escondida "logs".

Guarda versão, ajustes, etapas e erros. Não guarda a partitura, e troca a pasta do usuário por "~"."""
import faulthandler
import io
import os
import platform
import re
import sys
import threading
import time
import traceback
from datetime import datetime
from pathlib import Path

QUANTOS = 10                    # arquivos guardados; os mais antigos são apagados
RESERVA = Path(os.environ.get("LOCALAPPDATA") or Path.home()) / "Melodix" / "logs"
PASTA = None                    # definida por iniciar()
_CASA = re.compile("|".join(re.escape(c) for c in {str(Path.home()), str(Path.home()).replace("\\", "\\\\"),
                                                  Path.home().as_posix()}), re.I)
_arquivo = None
_queda = None                   # recebe o motivo se o programa cair de vez; some quando ele fecha normalmente


class _Registro(io.TextIOBase):
    """O Python manda um erro em vários pedaços, e várias partes do programa escrevem ao mesmo tempo:
    aqui cada parte junta os seus pedaços, e só linhas inteiras vão para o arquivo."""
    encoding, errors = "utf-8", "replace"

    def __init__(self, arquivo, console):
        self.arquivo, self.console = arquivo, console
        self.trava, self.pedacos = threading.RLock(), {}

    def writable(self):
        return True

    def write(self, texto):
        with self.trava:
            quem = threading.get_ident()
            tudo = self.pedacos.pop(quem, "") + texto
            fim = max(tudo.rfind("\n"), tudo.rfind("\r")) + 1
            if len(tudo) - fim > 20000:
                fim = len(tudo)
            if tudo[fim:]:
                self.pedacos[quem] = tudo[fim:]
            self._gravar(tudo[:fim])
        return len(texto)

    def _gravar(self, texto):
        if not texto:
            return
        texto = _CASA.sub("~", texto)
        for destino in filter(None, (self.arquivo, self.console)):
            try:
                destino.write(texto)
                destino.flush()
            except (OSError, ValueError):       # disco cheio ou console fechado não podem derrubar o programa
                pass

    def terminar(self):
        with self.trava:
            for resto in self.pedacos.values():
                self._gravar(resto + "\n")
            self.pedacos.clear()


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
            arquivo = open(pasta / nome, "w", encoding="utf-8", errors="replace")
            _esconder(pasta)
            return pasta, arquivo
        except OSError:
            continue
    return None, None


def _queda_anterior():
    """Se da última vez o programa caiu sem conseguir avisar, conta neste registro, que é o mais recente."""
    for velho in PASTA.glob("queda_*.txt"):
        try:
            motivo = velho.read_text(encoding="utf-8", errors="replace").strip()
            velho.unlink()                      # falha se for de um Melodix que ainda está aberto
        except OSError:
            continue
        anotar(f"A vez anterior ({velho.stem}) não terminou normalmente. {motivo or 'Sem motivo registrado.'}")


def iniciar(base, versao):
    """Tudo que iria para a tela preta vai para o registro (e também para o console, se houver um)."""
    global PASTA, _arquivo, _queda
    PASTA, _arquivo = _criar(base)
    if PASTA:
        for velho in sorted(PASTA.glob("melodix_*.txt"))[:-QUANTOS]:
            try:
                velho.unlink()
            except OSError:
                pass
    sys.stdout = _Registro(_arquivo, sys.stdout)
    sys.stderr = _Registro(_arquivo, sys.stderr)
    sys.stderr.trava = sys.stdout.trava         # as duas saídas vão para o mesmo arquivo
    sys.excepthook = lambda tipo, e, tb: erro("Erro no programa", e)
    threading.excepthook = lambda a: a.exc_type is SystemExit or erro("Erro em segundo plano", a.exc_value)
    anotar(f"Melodix {versao} | {platform.platform()} | Python {platform.python_version()} | "
           f"{os.cpu_count()} núcleos")
    if PASTA:
        _queda_anterior()
        try:
            _queda = open(PASTA / f"queda_{os.getpid()}.txt", "w", encoding="utf-8")
            faulthandler.enable(_queda)
        except OSError:
            pass


def anotar(texto):
    # numa escrita só: o print mandaria a quebra de linha separada, e outra mensagem poderia entrar no meio
    sys.stderr.write(f"[{time.strftime('%H:%M:%S')}] {texto}\n")


def erro(contexto, e=None):
    """Grava o erro completo de uma vez só, para nada se misturar no meio dele."""
    e = e or sys.exc_info()[1]
    anotar(f"{contexto}\n{''.join(traceback.format_exception(type(e), e, e.__traceback__)).rstrip()}")


def fechar(descartar=False):
    """Fim normal. `descartar` apaga este registro (abriram o programa de novo e ele só mostrou a janela)."""
    global _queda
    for saida in (sys.stdout, sys.stderr):
        if isinstance(saida, _Registro):
            saida.terminar()
    if _queda:
        faulthandler.disable()
        caminho = _queda.name
        _queda.close()
        _queda = None
        try:
            os.unlink(caminho)
        except OSError:
            pass
    if descartar and _arquivo:
        _arquivo.close()
        try:
            os.unlink(_arquivo.name)
        except OSError:
            pass
