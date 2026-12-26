const CACHE = 'melodix-5f9f089750', ARQUIVOS = ['./', 'manifest.webmanifest', 'icone-192.png', 'icone-512.png'];
// estes cabeçalhos liberam o uso de vários núcleos do processador para ler a partitura
function nucleos(r) {
  if (!r || !r.status || r.type === 'error' || r.type === 'opaque') return r;
  const h = new Headers(r.headers); h.set('Cross-Origin-Opener-Policy', 'same-origin'); h.set('Cross-Origin-Embedder-Policy', 'require-corp');
  return new Response(r.body, {status: r.status, statusText: r.statusText, headers: h});
}
self.addEventListener('install', e => e.waitUntil(caches.open(CACHE).then(c => c.addAll(ARQUIVOS)).then(() => self.skipWaiting())));
self.addEventListener('activate', e => e.waitUntil(caches.keys().then(ks => Promise.all(
  ks.filter(k => k.startsWith('melodix-') && k !== CACHE && k !== 'melodix-leitor-1').map(k => caches.delete(k)))).then(() => self.clients.claim())));
// com internet usa a versão nova; sem internet, a guardada
self.addEventListener('fetch', e => {
  if (e.request.method !== 'GET' || new URL(e.request.url).origin !== location.origin) return;
  // o leitor de partitura é grande e não muda: guardado uma vez, não baixa de novo
  if (e.request.url.includes('/leitor/') && !/(lista\.json|(leitor|modelos)\.js)$/.test(e.request.url)) {
    e.respondWith(caches.open('melodix-leitor-1').then(c => c.match(e.request.url).then(g => g || fetch(e.request).then(r => {
      if (r.ok && !r.redirected && /\.(m?js|wasm|zip|whl|json)$/.test(e.request.url)) e.waitUntil(c.put(e.request.url, r.clone()).catch(() => {}));
      return r;
    }))).then(nucleos));
    return;
  }
  e.respondWith(fetch(e.request).then(r => {
    if (r.ok) { const c = r.clone(); e.waitUntil(caches.open(CACHE).then(k => k.put(e.request, c))); }
    return r;
  }).catch(() => caches.match(e.request, {ignoreSearch: true}).then(r => r || (e.request.mode === 'navigate' ? caches.match('./') : Response.error()))).then(nucleos));
});
