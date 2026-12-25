"""Monta o Melodix de navegador em docs/ (a pasta que o GitHub Pages publica).  python web/gerar.py
index.html funciona sozinho; os outros arquivos servem para instalar na tela inicial e abrir sem internet."""
import hashlib
import json
import sys
from pathlib import Path

from PIL import Image, ImageDraw

RAIZ = Path(__file__).resolve().parent.parent
sys.path.insert(0, str(RAIZ))
import piano  # noqa: E402

SW = """const CACHE = 'melodix-%s', ARQUIVOS = ['./', 'manifest.webmanifest', 'icone-192.png', 'icone-512.png'];
self.addEventListener('install', e => e.waitUntil(caches.open(CACHE).then(c => c.addAll(ARQUIVOS)).then(() => self.skipWaiting())));
self.addEventListener('activate', e => e.waitUntil(caches.keys().then(ks => Promise.all(
  ks.filter(k => k.startsWith('melodix-') && k !== CACHE).map(k => caches.delete(k)))).then(() => self.clients.claim())));
// com internet usa a versão nova; sem internet, a guardada
self.addEventListener('fetch', e => {
  if (e.request.method !== 'GET' || new URL(e.request.url).origin !== location.origin) return;
  e.respondWith(fetch(e.request).then(r => {
    if (r.ok) { const c = r.clone(); e.waitUntil(caches.open(CACHE).then(k => k.put(e.request, c))); }
    return r;
  }).catch(() => caches.match(e.request, {ignoreSearch: true}).then(r => r || (e.request.mode === 'navigate' ? caches.match('./') : Response.error()))));
});
"""


def icone(lado):
    e = lado * 4 / 44
    img = Image.new("RGB", (lado * 4, lado * 4), "#8a5cf6")
    d = ImageDraw.Draw(img)
    for x, y, w, h, cor in ((9, 10, 8, 24, "#f6f2ff"), (18, 10, 8, 24, "#f6f2ff"), (27, 10, 8, 24, "#f6f2ff"),
                            (14.5, 10, 5, 14, "#1a1130"), (24.5, 10, 5, 14, "#1a1130"), (27, 29, 8, 5, "#a8dcff")):
        d.rectangle((x * e, y * e, (x + w) * e - 1, (y + h) * e - 1), fill=cor)
    return img.resize((lado, lado), Image.LANCZOS)


def main():
    docs = RAIZ / "docs"
    docs.mkdir(exist_ok=True)
    base = (RAIZ / "scripts/base_legato.ahk").read_text(encoding="utf-8-sig")
    html = (RAIZ / "web/pagina.html").read_text(encoding="utf-8")
    for marca, texto in (("/*PIANO_CSS*/", piano.CSS), ("<!--PIANO_HTML-->", piano.HTML), ("/*PIANO_JS*/", piano.JS),
                         ("/*MOTOR_JS*/", (RAIZ / "web/motor.js").read_text(encoding="utf-8")),
                         ("/*BASE_AHK*/", json.dumps(base, ensure_ascii=False).replace("<", "\\u003c"))):
        assert html.count(marca) == 1, marca
        html = html.replace(marca, texto)
    (docs / "index.html").write_text(html, encoding="utf-8", newline="\n")
    (docs / "sw.js").write_text(SW % hashlib.sha256(html.encode()).hexdigest()[:10], encoding="utf-8", newline="\n")
    (docs / "manifest.webmanifest").write_text(json.dumps({
        "id": "./", "name": "Melodix", "short_name": "Melodix", "lang": "pt-BR", "description": "Transforma MIDI em script .ahk e toca a prévia no piano.", "start_url": "./", "scope": "./", "display": "standalone",
        "background_color": "#1a1130", "theme_color": "#1a1130",
        "icons": [{"src": f"icone-{n}.png", "sizes": f"{n}x{n}", "type": "image/png", "purpose": "any maskable"} for n in (192, 512)],
    }, ensure_ascii=False, indent=1), encoding="utf-8", newline="\n")
    for n in (192, 512):
        icone(n).save(docs / f"icone-{n}.png", optimize=True)
    (docs / ".nojekyll").write_text("")
    print("docs/index.html:", round(len(html.encode()) / 1024), "KB")


main()
