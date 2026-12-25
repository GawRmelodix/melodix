"""Janela do Melodix: pertence ao próprio programa (WebView2, que já vem no Windows 11 e no 10 atualizado).
Se ela não puder abrir, usa o Edge ou o Chrome em modo aplicativo."""
import base64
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

import personalizar
import registro
from versao import BASE

DADOS = Path(os.environ.get("LOCALAPPDATA") or Path.home()) / "Melodix"
PORTA_ARQ = DADOS / "porta.txt"

CARREGANDO = """<!doctype html><html lang="pt-BR"><meta charset="utf-8"><title>Melodix</title>
<style>
body{margin:0;height:100vh;display:grid;place-content:center;justify-items:center;gap:18px;
background:var(--fundo);color:var(--texto);font:16px "Segoe UI",sans-serif}
h1{margin:0;font-size:30px;font-weight:650}p{margin:0}
img{width:144px;height:144px;border-radius:32px;animation:a 1.8s ease-in-out infinite}
@keyframes a{0%,100%{transform:scale(.96);box-shadow:0 0 0 0 transparent}50%{transform:scale(1);box-shadow:0 0 44px -6px var(--azul)}}
@media(prefers-reduced-motion:reduce){img{animation:none}}
</style><img src="data:image/webp;base64,LOGO" alt=""><h1>Melodix</h1><p id="m">Abrindo...</p>
<script>
const inicio=Date.now();
setInterval(async()=>{
  try{const r=await fetch('/config',{cache:'no-store'});if(r.ok)location.replace('/?__theme=dark');
    if(r.status===500)document.getElementById('m').textContent=
      'O Melodix não conseguiu abrir. Envie o arquivo mais recente da pasta arquivos\\\\logs.'}catch(e){}
  if(Date.now()-inicio>90000)document.getElementById('m').textContent=
    'Está demorando mais que o normal. Se não abrir, feche esta janela e tente de novo.';
},500);
</script></html>"""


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


def _tem_webview2():
    import winreg
    chave = r"Microsoft\EdgeUpdate\Clients\{F3017226-FE2A-4295-8BDF-00C3A9A7E4C5}"
    for raiz, pasta in ((winreg.HKEY_LOCAL_MACHINE, "SOFTWARE\\WOW6432Node\\"), (winreg.HKEY_LOCAL_MACHINE, "SOFTWARE\\"),
                        (winreg.HKEY_CURRENT_USER, "Software\\")):
        try:
            with winreg.OpenKey(raiz, pasta + chave) as k:
                if winreg.QueryValueEx(k, "pv")[0] not in ("", "0.0.0.0"):
                    return True
        except OSError:
            pass
    return False


def _trazer_para_frente():
    """Mostra a janela que já está aberta. False se não achar."""
    import ctypes
    from ctypes import wintypes
    u = ctypes.windll.user32
    u.FindWindowExW.restype = wintypes.HWND
    u.FindWindowExW.argtypes = [wintypes.HWND, wintypes.HWND, wintypes.LPCWSTR, wintypes.LPCWSTR]
    u.GetClassNameW.argtypes = [wintypes.HWND, wintypes.LPWSTR, ctypes.c_int]
    for f in (u.IsIconic, u.SetForegroundWindow):
        f.argtypes = [wintypes.HWND]
    u.ShowWindow.argtypes = [wintypes.HWND, ctypes.c_int]
    classe = ctypes.create_unicode_buffer(256)
    hwnd = None
    while hwnd := u.FindWindowExW(None, hwnd, None, "Melodix"):
        u.GetClassNameW(hwnd, classe, 256)
        if classe.value.startswith("WindowsForms"):     # uma pasta "Melodix" aberta tem o mesmo título
            break
    if not hwnd:
        return False
    if u.IsIconic(hwnd):
        u.ShowWindow(hwnd, 9)
    u.SetForegroundWindow(hwnd)
    return True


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
    registro.fechar()
    os._exit(0)


class _Carregando(BaseHTTPRequestHandler):
    def do_GET(self):
        inicio = self.path.split("?")[0] == "/"
        corpo = b""
        if inicio:
            logo = (personalizar.TEMA / "logo-abrir.webp").read_bytes()
            pagina = CARREGANDO.replace("LOGO", base64.b64encode(logo).decode())
            for nome, reserva in (("fundo", "#0b1a33"), ("texto", "#f3f9ff"), ("azul", "#8fe6ff")):
                pagina = pagina.replace(f"var(--{nome})", personalizar.cor(nome, reserva))
            corpo = pagina.encode("utf-8")
        self.send_response(200 if inicio else 500 if self.server.falhou else 404)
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
            _trazer_para_frente() or _abrir(url + "?__theme=dark") or webbrowser.open(url)
            registro.fechar(descartar=True)
            sys.exit(0)
        with socket.socket() as s:
            s.bind(("127.0.0.1", 0))
            self.porta = s.getsockname()[1]
        self.url = f"http://127.0.0.1:{self.porta}/"
        self.no_navegador = False      # True = aberto numa aba comum, que não avisa quando é fechada
        self.servidor = ThreadingHTTPServer(("127.0.0.1", self.porta), _Carregando)
        self.servidor.falhou = False   # True = a tela não carregou, e a página de espera avisa
        threading.Thread(target=self.servidor.serve_forever, daemon=True).start()
        PORTA_ARQ.write_text(str(self.porta))

    def mostrar(self, servir):
        """Abre a janela e só volta quando ela é fechada; `servir(self)` carrega a tela em paralelo."""
        threading.Thread(target=servir, args=(self,), daemon=True).start()
        try:
            abriu = self._propria()
        except Exception:
            registro.erro("Janela própria não abriu")
            abriu = False
        if not abriu:
            self._no_navegador()
        encerrar()

    def _propria(self):
        if not _tem_webview2():
            registro.anotar("WebView2 não instalado: usando o Edge ou o Chrome")
            return False
        # o Windows marca como "da internet" o que sai de um zip baixado, e o .NET se recusa a carregar as
        # bibliotecas da janela; esta opção do .NET vale só para este processo
        os.environ["COMPLUS_LoadFromRemoteSources"] = "1"
        import webview
        webview.settings["ALLOW_DOWNLOADS"] = True
        janela = webview.create_window("Melodix", self.url, width=1160, height=840, min_size=(420, 560),
                                       background_color=personalizar.cor("fundo", "#0b1a33"), text_select=True)
        carregou = threading.Event()
        janela.events.loaded += lambda: carregou.set()
        webview.start(gui="edgechromium", storage_path=str(DADOS / "tela"), icon=str(BASE / "melodix.ico"))
        return carregou.is_set()

    def _no_navegador(self):
        inicio = time.monotonic()
        processo = _abrir(self.url)
        if processo:
            processo.wait()
        if not processo or time.monotonic() - inicio < 3:   # não abriu: usa o navegador padrão
            self.no_navegador = True
            webbrowser.open(self.url)
            threading.Event().wait()                        # até a pessoa clicar em Encerrar

    def liberar_porta(self):
        self.servidor.shutdown()
        self.servidor.server_close()
