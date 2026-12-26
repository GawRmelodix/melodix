/* Aba Histórico do PC. No celular quem faz isto é web/pagina.html; o visual (.hist) é o mesmo. */
(() => {
const $ = id => document.getElementById(id), corpo = () => document.body.classList;
const el = (tag, classe, texto) => { const e = document.createElement(tag); if (classe) e.className = classe; if (texto !== undefined) e.textContent = texto; return e; };
const faz = q => { const s = (Date.now() - q) / 1000, r = new Intl.RelativeTimeFormat('pt-BR', { numeric: 'auto' }); return s < 60 ? 'agora' : s < 3600 ? r.format(-Math.floor(s / 60), 'minute') : s < 86400 ? r.format(-Math.floor(s / 3600), 'hour') : r.format(-Math.floor(s / 86400), 'day'); };
let favorita = ['❤️', '#ff4d5e'], pedido = 0;
window.melodixFavorita = (emoji, cor) => { favorita = [emoji, cor]; window.melodixHistorico(); };

const simples = s => s.normalize('NFD').replace(/[\u0300-\u036f]/g, '').toLowerCase();
function filtrar() {
  const b = $('hist-busca'), q = b.hidden ? '' : simples(b.value.trim()); let tem = false;
  for (const d of $('hist-lista').querySelectorAll('.hist')) { d.hidden = !d.dataset.nome.includes(q); tem ||= !d.hidden; }
  $('hist-nada').hidden = tem || !q;
}
document.addEventListener('input', e => { if (e.target.id === 'hist-busca') filtrar(); });

function usar(id) {
  document.querySelector('#abas [data-aba=converter]')?.click();
  if ($('converter')?.disabled) return;               // convertendo: mostra o andamento, sem trocar a música
  window.melodixEscolha = id; $('hist-abrir').click();
  $('resultado-painel')?.scrollIntoView({ behavior: 'smooth', block: 'nearest' });
}
window.melodixHistorico = async () => {
  const lista = $('hist-lista'); if (!lista || !corpo().contains('ver-historico')) return;
  const eu = ++pedido; let l;
  try { const r = await fetch('/historico/lista', { cache: 'no-store' }); if (!r.ok) throw 0; l = await r.json(); } catch { l = null; }
  if (eu !== pedido) return;
  if (!l?.length) { const v = el('div', 'vazio'); v.append(el('b', '', l ? 'Nenhuma música ainda' : 'O histórico não abriu'), el('span', '', l ? 'Converta uma na aba Converter.' : 'Feche o Melodix e abra de novo.')); lista.replaceChildren(v); return; }
  lista.replaceChildren(...l.map(m => {
    const d = el('div', 'hist'), c = el('button', 'cor', m.favorita ? favorita[0] : '♡'), a = el('button', 'abre'), seg = Math.floor(m.dura / 1000);
    c.type = a.type = 'button'; c.title = m.favorita ? 'Tirar das favoritas' : 'Favoritar'; c.setAttribute('aria-label', c.title + ': ' + m.titulo); if (m.favorita) d.style.borderColor = favorita[1];
    a.append(el('b', '', m.titulo), el('small', '', `${Math.floor(seg / 60)}:${String(seg % 60).padStart(2, '0')}, ${m.notas} notas, ${m.teste ? 'para testar' : faz(m.quando)}`));
    c.onclick = async () => { await fetch('/historico/favorita/' + m.id, { method: 'PUT', headers: { 'X-Melodix': '1' }, body: String(!m.favorita) }).catch(() => {}); window.melodixHistorico(); };
    a.onclick = () => usar(m.id);
    const x = el('button', 'lixo'), LIXO = '<svg viewBox="0 0 24 24" width="20" height="20" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><path d="M4 7h16M9 7V4h6v3M6 7l1 13h10l1-13M10 11v5M14 11v5"/></svg>';
    if (!m.teste) {       // as do test drive ficam sempre na lista
      x.type = 'button'; x.innerHTML = LIXO; x.title = 'Apagar da lista'; x.setAttribute('aria-label', 'Apagar da lista: ' + m.titulo);
      x.onclick = async () => {
        if (!x.classList.contains('certeza')) { x.classList.add('certeza'); x.textContent = 'Apagar?'; setTimeout(() => { x.classList.remove('certeza'); x.innerHTML = LIXO; }, 4000); return; }
        await fetch('/historico/musica/' + m.id, { method: 'DELETE', headers: { 'X-Melodix': '1' } }).catch(() => {}); window.melodixHistorico();
      };
    }
    d.append(c, a); if (!m.teste) d.append(x); d.dataset.nome = simples(m.titulo); return d;
  }));
  const busca = $('hist-busca'); busca.hidden = l.length < 10; filtrar();
};
document.addEventListener('click', e => {
  if (e.target.closest?.('#abas [data-aba=historico], #abas [data-aba=converter]') && corpo().contains('ver-piano')) window.melodixPiano.fechar();
  if (e.target.closest?.('#abas [data-aba=historico]')) setTimeout(() => { scrollTo(0, 0); window.melodixHistorico(); });
  const t = e.target.closest?.('[data-teste]'); if (t) { window.melodixVisual.fecharAjuda(); usar(t.dataset.teste); }      // test drive das boas-vindas
});
})();
