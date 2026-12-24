"""Janela própria do Melodix: sem console, usando o Edge ou o Chrome em modo aplicativo."""
import os
import shutil
import socket
import subprocess
import sys
import threading
import time
import urllib.request
import webbrowser
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path

DADOS = Path(os.environ.get("LOCALAPPDATA") or Path.home()) / "Melodix"
LOG = DADOS / "melodix.log"
PORTA_ARQ = DADOS / "porta.txt"

CARREGANDO = """<!doctype html><html lang="pt-BR"><meta charset="utf-8"><title>Melodix</title>
<style>
body{margin:0;height:100vh;display:grid;place-content:center;justify-items:center;gap:18px;
background:#1a1130;color:#f6f2ff;font:16px "Segoe UI",sans-serif}
h1{margin:0;font-size:30px;font-weight:650}p{margin:0;color:#c3b8e0}
.t{display:flex;gap:4px}.t i{width:14px;height:52px;border-radius:0 0 4px 4px;background:#f6f2ff;animation:a 1.2s infinite}
.t i:nth-child(2){animation-delay:.12s}.t i:nth-child(3){animation-delay:.24s}
.t i:nth-child(4){animation-delay:.36s}.t i:nth-child(5){animation-delay:.48s}
@keyframes a{0%,60%,100%{background:#f6f2ff}25%{background:#a8dcff}}
@media(prefers-reduced-motion:reduce){.t i{animation:none}}
</style><div class="t"><i></i><i></i><i></i><i></i><i></i></div><h1>Melodix</h1><p id="m">Abrindo...</p>
<script>
const inicio=Date.now();
setInterval(async()=>{
  try{const r=await fetch('/config',{cache:'no-store'});if(r.ok)location.replace('/?__theme=dark')}catch(e){}
  if(Date.now()-inicio>90000)document.getElementById('m').textContent=
    'Está demorando mais que o normal. Se não abrir, feche esta janela e tente de novo.';
},500);
</script></html>"""


def preparar_log():
    """Sem console não há onde mostrar erros: eles vão para um arquivo."""
    if sys.stdout is not None and sys.stderr is not None:
        return
    try:
        DADOS.mkdir(parents=True, exist_ok=True)
        saida = open(LOG, "w", encoding="utf-8", errors="replace", buffering=1)
    except OSError:
        saida = open(os.devnull, "w", encoding="utf-8")
    sys.stdout = sys.stdout or saida
    sys.stderr = sys.stderr or saida


def _navegador():
    pastas = [os.environ.get(v) for v in ("ProgramFiles(x86)", "ProgramFiles", "LOCALAPPDATA")]
    for relativo in (r"Microsoft\Edge\Application\msedge.exe", r"Google\Chrome\Application\chrome.exe"):
        for pasta in filter(None, pastas):
            exe = Path(pasta) / relativo
            if exe.is_file():
                return str(exe)
    return shutil.which("msedge") or shutil.which("chrome")


def _abrir(url):
    """Abre a janela e devolve o processo dela (None = não há Edge nem Chrome)."""
    exe = _navegador()
    if not exe:
        return None
    try:
        return subprocess.Popen([exe, f"--app={url}", f"--user-data-dir={DADOS / 'janela'}", "--window-size=1160,820",
                                 "--no-first-run", "--no-default-browser-check", "--disable-background-mode"])
    except OSError:
        return None


def _ja_aberto():
    """Endereço do Melodix que já está rodando, se houver."""
    try:
        url = f"http://127.0.0.1:{int(PORTA_ARQ.read_text())}/"
        sem_proxy = urllib.request.build_opener(urllib.request.ProxyHandler({}))
        with sem_proxy.open(url, timeout=2) as r:
            return url if b"Melodix" in r.read() else None
    except (OSError, ValueError):
        return None


def encerrar():
    """Fecha o programa e uma conversão em andamento, mas deixa o AutoHotkey tocando."""
    try:
        import psutil
        for filho in psutil.Process().children(recursive=True):
            try:
                if "autohotkey" not in filho.name().lower():
                    filho.kill()
            except psutil.Error:
                pass
    except Exception:
        pass
    try:
        PORTA_ARQ.unlink()
    except OSError:
        pass
    os._exit(0)


class _Carregando(BaseHTTPRequestHandler):
    def do_GET(self):
        inicio = self.path.split("?")[0] == "/"
        corpo = CARREGANDO.encode("utf-8") if inicio else b""
        self.send_response(200 if inicio else 404)
        self.send_header("Content-Type", "text/html; charset=utf-8")
        self.send_header("Content-Length", str(len(corpo)))
        self.send_header("Cache-Control", "no-store")
        self.end_headers()
        self.wfile.write(corpo)

    def log_message(self, *args):
        pass


class Janela:
    """Mostra "Abrindo..." na hora e entrega a mesma porta ao Gradio quando ele estiver pronto."""

    def __init__(self):
        DADOS.mkdir(parents=True, exist_ok=True)
        if url := _ja_aberto():
            _abrir(url + "?__theme=dark") or webbrowser.open(url)
            sys.exit(0)
        with socket.socket() as s:
            s.bind(("127.0.0.1", 0))
            self.porta = s.getsockname()[1]
        self.url = f"http://127.0.0.1:{self.porta}/"
        self.no_navegador = False      # True = aberto numa aba comum, que não avisa quando é fechada
        self.servidor = ThreadingHTTPServer(("127.0.0.1", self.porta), _Carregando)
        threading.Thread(target=self.servidor.serve_forever, daemon=True).start()
        PORTA_ARQ.write_text(str(self.porta))
        threading.Thread(target=self._vigiar, daemon=True).start()

    def _vigiar(self):
        inicio = time.monotonic()
        processo = _abrir(self.url)
        if processo:
            processo.wait()
        if not processo or time.monotonic() - inicio < 3:   # não abriu: usa o navegador padrão
            self.no_navegador = True
            webbrowser.open(self.url)
            return
        encerrar()

    def liberar_porta(self):
        self.servidor.shutdown()
        self.servidor.server_close()
