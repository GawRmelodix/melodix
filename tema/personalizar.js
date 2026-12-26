/* Aba Personalização: cores, imagens e efeito, aplicados na hora e guardados sozinhos. */
(() => {
const PC = !window.melodixGuarda;
const AREAS = { fundo: 'Fundo do app', entrada: 'Entrada dos arquivos', partitura: 'Painel Partitura', resultado: 'Painel Resultado', piano: 'Ver no piano', ...window.melodixNomes };
const Toque = matchMedia('(pointer:coarse)').matches ? 'Toque' : 'Clique', copia = o => JSON.parse(JSON.stringify(o));
const CORES = { fundo: 'Fundo', painel: 'Painéis', linha: 'Contorno', botao: 'Botões', azul: 'Detalhes', texto: 'Texto' };
const ESTILOS = {
  Oceano: ['#0b1a33', '#12294d', '#3f8fe0', '#1a7ef0', '#8fe6ff', '#f3f9ff', 'bolhas'],
  Clássico: ['#1a1130', '#271a47', '#523d86', '#7a48f0', '#a8dcff', '#f6f2ff', 'estrelas'],
  Sakura: ['#3a1830', '#532443', '#e889b5', '#d6458a', '#ffc4de', '#fff4f9', 'petalas'],
  Brasa: ['#1f0f0c', '#351a14', '#c85a2b', '#d9481f', '#ffc169', '#fff6ee', 'fogo'],
  Floresta: ['#10231a', '#1b3627', '#5c9a68', '#2f8a52', '#c6ee9a', '#f4fcf0', 'raizes'],
  Festa: ['#14122e', '#231f4b', '#7f74e0', '#e0428f', '#ffd75e', '#fbf9ff', 'fogos'],
  Grafite: ['#121417', '#1e2227', '#59636f', '#3f7fd0', '#a9d4ff', '#f5f7fa', 'constelacao'],
  Nuvem: ['#dcecfa', '#ffffff', '#7fb2e0', '#1f6fd0', '#1b5fae', '#12263d', 'penas'],
};
const DATAS = {
  'Ano Novo': ['#0d0f22', '#1a1d3b', '#d9b65a', '#b8860f', '#ffe08a', '#fffbee', 'fogos'],
  Verão: ['#0a3a4a', '#0f5063', '#ffc44d', '#e8652d', '#ffe27a', '#f4feff', 'ondas'],
  Carnaval: ['#1d0f3a', '#33195e', '#ffcf3f', '#d6267e', '#5ff0c8', '#fff8ff', 'confete'],
  Páscoa: ['#2d2350', '#45377a', '#ffb3d6', '#a05ae0', '#ffe48a', '#fdf9ff', 'ovos'],
  Outono: ['#2a1710', '#43261a', '#d98a3d', '#b5521f', '#ffc978', '#fff7ec', 'folhas'],
  Namorados: ['#360f1e', '#54182f', '#f07f9c', '#d62850', '#ffc2d0', '#fff3f6', 'coracoes'],
  'São João': ['#121b45', '#1f2c66', '#ff9a3d', '#cf3b2a', '#ffd84f', '#fff9ec', 'bandeirinhas'],
  Inverno: ['#12283b', '#1d3e58', '#9fd2ee', '#2f7fb5', '#c9f0ff', '#f5fcff', 'neve'],
  Primavera: ['#16341f', '#23502f', '#f2a0c8', '#c9427f', '#ffe08f', '#f8fff4', 'petalas'],
  Halloween: ['#170d22', '#291839', '#f5821f', '#c9560c', '#ffc05a', '#fff5ea', 'halloween'],
  Natal: ['#0f2a20', '#173c2e', '#d0a545', '#c8303c', '#ffd98a', '#fffaf0', 'neve'],
  'Dia das Crianças': ['#122a52', '#1d3f75', '#ffcf4a', '#e0483e', '#7fe0ff', '#f8fcff', 'baloes'],
};
// as favoritas da lista de músicas no jogo: cada emoji já traz a cor da borda
const FAVORITAS = { '❤️': '#ff4d5e', '🧡': '#ff9a3d', '💛': '#ffd84f', '💚': '#4fd06a', '💙': '#4aa8ff', '💜': '#b57bff', '🖤': '#6b7280', '🤍': '#ffffff', '💖': '#ff5fb0', '⭐': '#ffc93c', '🌟': '#ffe066', '✨': '#ffeb99', '🔥': '#ff6a2b', '⚡': '#ffe21f', '☀️': '#ffb52e', '🌙': '#ffe9a8', '❄️': '#9fdcff', '💧': '#4fb4ff', '🌊': '#2f8fe0', '🍀': '#3fbf5f', '🌸': '#ff9ccb', '🌹': '#e02b45', '🌻': '#ffb81f', '🦋': '#3f9dff', '🍓': '#ff3f55', '🎄': '#2fa85a', '🎀': '#ff6fa8', '👑': '#f5c02e', '💎': '#6fd8ff', '🎵': '#8fa8ff' };
const BORDAS = ['#ff4d5e', '#ff7a45', '#ffa53d', '#ffd84f', '#c6f04a', '#4fd06a', '#2fd6b0', '#4fe3ff', '#4aa8ff', '#5b6cff', '#b57bff', '#ff5fd0', '#ff9ccb', '#c98a5a', '#ffffff', '#9aa6b8', '#5a6372', '#000000'];
const vazia = forca => ({ img: null, v: 0, forca, x: 50, y: 50, modo: 'cover', borda: null, claro: 128, escuro: 128 });
const BASE = {
  cores: Object.fromEntries(Object.keys(CORES).map((k, i) => [k, ESTILOS.Oceano[i]])),
  areas: Object.fromEntries(Object.keys(AREAS).map(k => [k, vazia({ fundo: 45, entrada: 90, piano: 70 }[k] || 85)])),
  efeito: { id: 'bolhas', cor: null, quanto: 100, vel: 100, forca: 80 },
  ...((AREAS.historico || PC) && { favorita: { emoji: '❤️', borda: null } }),
  visto: false,                                   // já dispensou as boas-vindas
};

// onde fica guardado; no celular é outro lugar com as mesmas funções (web/pagina.html)
const pedir = async (u, o = {}) => { const r = await fetch(u, { ...o, headers: { 'X-Melodix': '1' } }); if (!r.ok) throw Object.assign(new Error(), { status: r.status }); return r; };
const guarda = window.melodixGuarda || {
  ler: async () => (await pedir('/visual/config', { cache: 'no-store' })).json(),
  gravar: d => pedir('/visual/config', { method: 'PUT', body: JSON.stringify(d) }),
  limpar: async () => (await pedir('/visual/config', { method: 'DELETE' })).json(),
  por: (area, b) => pedir('/visual/imagem/' + area, { method: 'PUT', body: b }),
  tirar: area => pedir('/visual/imagem/' + area, { method: 'DELETE' }),
  url: (area, a) => `/visual/imagem/${area}?o=${a.img}&v=${a.v}`,
  agora: d => { fetch('/visual/config', { method: 'PUT', keepalive: true, headers: { 'X-Melodix': '1' }, body: JSON.stringify(d) }).catch(() => {}); },
};

/* ---- contas de cor ---- */
const rgb = h => [1, 3, 5].map(i => parseInt(h.slice(i, i + 2), 16));
const hex = l => '#' + l.map(n => Math.round(Math.max(0, Math.min(255, n))).toString(16).padStart(2, '0')).join('');
const mistura = (a, b, k) => { const x = rgb(a), y = rgb(b); return hex(x.map((n, i) => n + (y[i] - n) * k)); };
const luz = h => { const [r, g, b] = rgb(h).map(n => (n /= 255) <= .03928 ? n / 12.92 : ((n + .055) / 1.055) ** 2.4); return .2126 * r + .7152 * g + .0722 * b; };
const contraste = (a, b) => { const x = luz(a), y = luz(b); return (Math.max(x, y) + .05) / (Math.min(x, y) + .05); };
const melhor = (fundo, bom = 99) => contraste('#ffffff', fundo) >= Math.min(bom, contraste('#0b1220', fundo)) ? '#ffffff' : '#0b1220';
// se a cor escolhida para o texto sumir no fundo, ela é puxada para o claro ou o escuro até dar para ler
function legivel(texto, fundo, minimo = 7) { const alvo = melhor(fundo); let k = 0, c = texto; while (contraste(c, fundo) < minimo && k < 1) c = mistura(texto, alvo, k += .1); return c; }
// atrás de uma imagem a cor fica mais funda: sobra contraste, e a imagem pode aparecer mais
const funda = (h, texto) => mistura(h, luz(texto) > .4 ? '#000000' : '#ffffff', .5);
const cinza = n => hex([n, n, n]);
/** O máximo que a imagem pode aparecer sem atrapalhar a leitura, medido nas partes mais claras e mais escuras dela. */
function limite(a, base, texto) { for (let k = .92; k > .1; k -= .02) if (contraste(texto, mistura(base, cinza(a.claro), k)) >= 4.5 && contraste(texto, mistura(base, cinza(a.escuro), k)) >= 4.5) return k; return .1; }

/* ---- estado ---- */
let cfg = copia(BASE), area = 'fundo', relogio = 0, aba;
const $ = id => document.getElementById(id), raiz = document.documentElement;
const corOk = c => typeof c === 'string' && /^#[0-9a-f]{6}$/i.test(c);
const num = (n, a, b, r) => Number.isFinite(n) ? Math.max(a, Math.min(b, n)) : r;
function arrumar(d) {                              // um arquivo antigo ou estragado não pode quebrar a tela
  const n = copia(BASE); d = d && typeof d === 'object' ? d : {};
  for (const k in CORES) if (corOk(d.cores?.[k])) n.cores[k] = d.cores[k];
  for (const k in AREAS) {
    const o = d.areas?.[k], a = n.areas[k]; if (!o) continue;
    if (['meu', 'padrao'].includes(o.img)) a.img = o.img;
    a.v = num(o.v, 0, 1e15, 0); a.forca = num(o.forca, 0, 100, a.forca); a.x = num(o.x, 0, 100, 50); a.y = num(o.y, 0, 100, 50);
    a.claro = num(o.claro, 0, 255, 255); a.escuro = num(o.escuro, 0, 255, 0);
    if (['cover', 'contain', 'mosaico'].includes(o.modo)) a.modo = o.modo;
    if (corOk(o.borda)) a.borda = o.borda;
  }
  const e = d.efeito || {}, m = n.efeito;
  if (e.id === null || window.melodixEfeitos.lista[e.id]) m.id = e.id;
  if (corOk(e.cor)) m.cor = e.cor;
  m.quanto = num(e.quanto, 30, 200, 100); m.vel = num(e.vel, 20, 250, 100); m.forca = num(e.forca, 10, 100, 80); n.visto = d.visto === true;
  if (n.favorita && d.favorita) { if (FAVORITAS[d.favorita.emoji]) n.favorita.emoji = d.favorita.emoji; if (corOk(d.favorita.borda)) n.favorita.borda = d.favorita.borda; }
  return n;
}

let paradas = {};
function aplicar() {
  const c = cfg.cores, s = (k, v) => raiz.style.setProperty('--' + k, v);
  const texto = legivel(c.texto, c.painel), suave = legivel(mistura(texto, c.painel, .1), c.painel, 6), fora = legivel(c.texto, c.fundo), claro = luz(c.painel) > .35;
  for (const k of ['fundo', 'painel', 'linha', 'botao']) s(k, c[k]);
  s('azul', legivel(c.azul, c.painel, 4.5)); s('sobre-azul', melhor(legivel(c.azul, c.painel, 4.5)));
  s('texto', texto); s('suave', suave); s('texto-fora', fora); s('suave-fora', legivel(mistura(fora, c.fundo, .12), c.fundo, 6));
  s('campo', mistura(c.painel, texto, .1)); s('texto-botao', melhor(c.botao, 3.2)); s('botao-forte', mistura(c.botao, texto, .16));
  const b2 = mistura(c.painel, c.botao, claro ? .16 : .34); s('botao2', b2); s('botao2-forte', mistura(b2, c.botao, .3));
  const transparente = (h, a) => `rgba(${rgb(h)},${a})`;
  s('vidro', transparente(c.painel, .62)); s('vidro-forte', transparente(c.painel, .82)); s('sombra', transparente(claro ? '#ffffff' : '#000000', .75));
  raiz.style.colorScheme = claro ? 'light' : 'dark';

  const regra = [];
  const partes = (k, a) => [`url("${paradas[k] || guarda.url(k, a)}")`, `${a.x}% ${a.y}%`, a.modo === 'mosaico' ? '180px' : a.modo, a.modo === 'mosaico' ? 'repeat' : 'no-repeat'];
  const f = cfg.areas.fundo, e = cfg.areas.entrada;
  const limpa = k => ['img', 'pos', 'tam', 'rep'].forEach(p => raiz.style.removeProperty(`--${p}-${k}`));
  for (const [k, a] of [['fundo', f], ['entrada', e]]) {
    if (a.img) ['img', 'pos', 'tam', 'rep'].forEach((p, i) => s(`${p}-${k}`, partes(k, a)[i])); else limpa(k);
  }
  s('op-fundo', f.img ? (f.forca / 100 * limite(f, funda(c.fundo, fora), fora)).toFixed(3) : 0);
  raiz.style.background = f.img ? mistura(c.fundo, funda(c.fundo, fora), f.forca / 100) : c.fundo;
  s('op-entrada', e.img ? (e.forca / 100).toFixed(3) : 0); s('b-entrada', e.borda || c.linha);
  for (const [k, id] of [['partitura', 'partitura'], ['resultado', 'resultado-painel,#tela-historico'], ['piano', 'tela-piano']]) {
    const a = cfg.areas[k], usa = a.img ? a : f, [img, pos, tam, rep] = usa.img ? partes(a.img ? k : 'fundo', usa) : ['none', '0 0', 'auto', 'repeat'];
    // sem imagem própria, o painel mostra o mesmo papel de parede do fundo, alinhado com ele
    regra.push(`#${id}{--img:${img};--pos:${pos};--tam:${tam};--rep:${rep};--preso:${a.img ? 'scroll' : 'fixed'};--op:${usa.img ? (a.forca / 100 * limite(usa, funda(c.painel, texto), texto)).toFixed(3) : 0};--base:${usa.img ? mistura(c.painel, funda(c.painel, texto), a.forca / 100) : c.painel}}`);
    s('b-' + k, a.borda || c.linha);
  }
  window.melodixCor?.(c.fundo, luz(c.fundo) > .35);
  for (const k of ['barra', 'historico']) {        // as janelas do valkey-luz no jogo: quem desenha é o Android, com o que sair daqui
    const j = cfg.areas[k]; if (!j || !window.melodixBarra) continue;
    const base = j.img ? mistura(c.painel, funda(c.painel, texto), j.forca / 100) : c.painel;
    window.melodixBarra(k, { url: j.img ? guarda.url(k, j) : '', x: j.x, y: j.y, modo: j.modo, op: j.img ? j.forca / 100 * limite(j, funda(c.painel, texto), texto) : 0, cores: [base, j.borda || c.linha, c.botao, melhor(c.botao, 3.2), b2, texto] });
  }
  if (cfg.favorita) window.melodixFavorita?.(cfg.favorita.emoji, cfg.favorita.borda || FAVORITAS[cfg.favorita.emoji]);
  let folha = $('m-regras'); if (!folha) { folha = document.createElement('style'); folha.id = 'm-regras'; document.head.append(folha); }
  folha.textContent = regra.join('\n');
  if (document.body) { const x = cfg.efeito; window.melodixEfeitos.usar(x.id, { cor: x.cor, quanto: x.quanto / 100, vel: x.vel / 100, forca: x.forca / 100 }); }
}

/* ---- guardar ---- */
let fila = Promise.resolve();
const dizer = (t, estado = 'fazendo') => { const b = $('m-salvo'); if (b) { b.textContent = t || 'Salvar'; b.dataset.estado = t ? estado : ''; } };
function avisar(t) { const e = $('m-erro'); if (!e) return; e.textContent = t || ''; e.hidden = !t; if (t) e.scrollIntoView({ block: 'nearest' }); }
function gravar() {
  clearTimeout(relogio); relogio = 0; const d = copia(cfg);
  return fila = fila.then(() => guarda.gravar(d)).then(() => { dizer(relogio ? 'Salvando...' : '✓ Salvo', relogio ? 'fazendo' : 'ok'); }, () => { dizer(''); avisar('Não consegui salvar. Veja se o disco está cheio.'); });
}
function mudou(refazer) { avisar(''); aplicar(); if (refazer) preencher(); dizer('Salvando...'); clearTimeout(relogio); relogio = setTimeout(gravar, 400); }
const jaSaindo = () => { if (relogio) { clearTimeout(relogio); relogio = 0; guarda.agora(cfg); dizer('✓ Salvo', 'ok'); } };
addEventListener('pagehide', jaSaindo); document.addEventListener('visibilitychange', () => { if (document.hidden) jaSaindo(); });

/* ---- imagens ---- */
function medirLuz(img, w, h) {
  const t = document.createElement('canvas'); t.width = t.height = 48; const x = t.getContext('2d', { willReadFrequently: true });
  x.fillStyle = '#808080'; x.fillRect(0, 0, 48, 48); x.drawImage(img, 0, 0, w, h, 0, 0, 48, 48);
  const d = x.getImageData(0, 0, 48, 48).data, l = [];
  for (let i = 0; i < d.length; i += 4) l.push(.3 * d[i] + .59 * d[i + 1] + .11 * d[i + 2]);
  l.sort((a, b) => a - b); return [Math.round(l[Math.floor(l.length * .95)]), Math.round(l[Math.floor(l.length * .05)])];
}
async function escolher(arquivo) {
  if (!arquivo) return;
  const onde = area; avisar(''); dizer('Preparando a imagem...');
  try {
    const inicio = new Uint8Array(await arquivo.slice(0, 64).arrayBuffer()), letras = String.fromCharCode(...inicio);
    const animada = letras.startsWith('GIF8') || letras.startsWith('RIFF') && letras.includes('ANIM');
    const foto = await createImageBitmap(arquivo), [claro, escuro] = medirLuz(foto, foto.width, foto.height);
    let corpo = arquivo;
    if (animada) { if (arquivo.size > 20 * 1048576) throw new Error('Esse GIF passa de 20 MB e deixaria o app pesado. Escolha um menor.'); }
    else {                                          // foto parada: reduz ao tamanho de uma tela
      const k = Math.min(1, 1920 / Math.max(foto.width, foto.height)), t = document.createElement('canvas');
      t.width = Math.max(1, Math.round(foto.width * k)); t.height = Math.max(1, Math.round(foto.height * k));
      const x = t.getContext('2d'); x.imageSmoothingQuality = 'high'; x.drawImage(foto, 0, 0, t.width, t.height);
      corpo = await new Promise(r => t.toBlob(r, 'image/webp', .88));
    }
    foto.close(); await guarda.por(onde, corpo);
    Object.assign(cfg.areas[onde], { img: 'meu', v: Date.now(), claro, escuro, x: 50, y: 50 }); mudou(true);
  } catch (e) {
    dizer(''); avisar(e.status === 507 ? 'Não consegui salvar. Veja se o disco está cheio.' : e.name === 'Error' && e.message ? e.message : 'Não consegui abrir essa imagem. Use PNG, JPG, WEBP ou GIF.');
  }
}

/* ---- a aba ---- */
const barra = (id, nome, a, b) => `<label class="m-linha"><span>${nome}</span><input type="range" id="${id}" min="${a}" max="${b}"></label>`;
const estilos = l => `<div class="m-estilos">${Object.entries(l).map(([n, e]) => `<button type="button" data-estilo="${n}"><i>${[0, 1, 3, 4].map(i => `<u style="background:${e[i]}"></u>`).join('')}</i>${n}</button>`).join('')}</div>`;
/** Leva a imagem desta parte para todas as outras, menos o fundo. */
async function espalhar() {
  const de = area, origem = cfg.areas[de]; if (!origem.img) return;
  avisar(''); dizer('Copiando...');
  try {
    const corpo = await (await fetch(guarda.url(de, origem))).blob();
    for (const k of Object.keys(AREAS)) if (k !== 'fundo' && k !== de) { await guarda.por(k, corpo); Object.assign(cfg.areas[k], { img: 'meu', v: Date.now(), claro: origem.claro, escuro: origem.escuro, x: origem.x, y: origem.y, modo: origem.modo }); }
    mudou(true);
  } catch { dizer(''); avisar('Não consegui copiar a imagem. Veja se o disco está cheio.'); }
}
function montar() {
  const ef = window.melodixEfeitos;
  aba = document.createElement('aside'); aba.id = 'm-aba'; aba.setAttribute('aria-label', 'Personalização');
  aba.innerHTML = `<header><b>Personalização</b><button type="button" id="m-salvo" aria-live="polite" title="Tudo é salvo sozinho. ${Toque} para salvar agora." data-estado="ok">✓ Salvo</button><button type="button" id="m-fechar">Fechar</button></header>
<div id="m-corpo"><div id="m-erro" role="alert" hidden></div>
<h3>Estilos prontos</h3><p>Trocam as cores e o efeito. As suas imagens ficam.</p>
${estilos(ESTILOS)}
<h3>Datas e estações</h3>${estilos(DATAS)}
<h3>Cores</h3><div class="m-cores">${Object.entries(CORES).map(([k, n]) => `<label><input type="color" data-cor="${k}">${n}</label>`).join('')}</div>
<h3>Imagens</h3><select id="m-area" aria-label="Onde colocar a imagem">${Object.entries(AREAS).map(([k, n]) => `<option value="${k}">${n}</option>`).join('')}</select>
<div class="m-foto" id="m-foto"></div><div class="m-dupla"><button type="button" class="forte" id="m-escolher">Escolher imagem ou GIF</button><button type="button" id="m-tirar">Tirar</button></div>
<button type="button" id="m-espalhar">Usar em todas as partes, menos no fundo</button>
<input type="file" id="m-arquivo" accept="image/png,image/jpeg,image/webp,image/gif" hidden>
<div id="m-ajustes">${barra('m-forca', 'Força da imagem', 0, 100)}<div id="m-so-imagem">${barra('m-x', 'Lado', 0, 100)}${barra('m-y', 'Altura', 0, 100)}
<label class="m-linha"><span>Encaixe</span><select id="m-modo"><option value="cover">Preencher</option><option value="contain">Imagem inteira</option><option value="mosaico">Repetir</option></select></label></div></div>
<div class="m-linha" id="m-borda-linha"><span>Contorno daqui</span><input type="color" id="m-borda" aria-label="Cor do contorno desta parte"><button type="button" id="m-borda-geral">Igual ao geral</button></div>
${cfg.favorita ? `<h3>Músicas favoritas</h3><p>${PC ? 'Na aba Histórico, clique' : 'No Histórico ou na lista do jogo (♫), toque'} no coração da música. Ela sobe para o alto da lista, com a borda da cor do emoji.</p>
<div class="m-favoritas">${Object.keys(FAVORITAS).map(e => `<button type="button" data-favorita="${e}">${e}</button>`).join('')}</div>
<div id="m-fav-exemplo"><span></span><div>Sua música favorita<br><small>1:27, 679 notas</small></div></div>
<p>Cor da borda</p><div class="m-bordas">${BORDAS.map(c => `<button type="button" data-borda="${c}" style="background:${c}" aria-label="Borda ${c}"></button>`).join('')}</div>
<div class="m-linha"><span>Outra cor</span><input type="color" id="m-fav-cor" aria-label="Outra cor para a borda das favoritas"><button type="button" id="m-fav-igual">Igual ao emoji</button></div>
` : ''}<h3>Efeito de fundo</h3><div class="m-efeitos"><button type="button" data-efeito=""><i>✕</i>Nenhum</button>${Object.entries(ef.lista).map(([k, e]) => `<button type="button" data-efeito="${k}"><canvas width="216" height="112"></canvas>${e.nome}</button>`).join('')}</div>
<div id="m-ef-ajustes">${barra('m-quanto', 'Quantidade', 30, 200)}${barra('m-vel', 'Velocidade', 20, 250)}${barra('m-ef-forca', 'Força', 10, 100)}
<div class="m-linha"><span>Cor do efeito</span><input type="color" id="m-ef-cor" aria-label="Cor do efeito"><button type="button" id="m-ef-natural">Cor natural</button></div></div>
<h3>Recomeçar</h3><p>Apaga as suas cores e imagens daqui e volta ao visual que veio no app.</p><button type="button" id="m-padrao">Voltar ao padrão</button></div>`;
  document.body.append(aba);
  for (const b of aba.querySelectorAll('[data-efeito] canvas')) ef.miniatura(b, b.parentElement.dataset.efeito);
  const lig = (id, ev, f) => $(id).addEventListener(ev, f), faixa = (id, f) => lig(id, 'input', e => { f(+e.target.value); mudou(); });
  aba.addEventListener('click', e => {
    const b = e.target.closest('button'); if (!b) return;
    if (b.dataset.estilo) { const s = ESTILOS[b.dataset.estilo] || DATAS[b.dataset.estilo]; Object.keys(CORES).forEach((k, i) => { cfg.cores[k] = s[i]; }); for (const a of Object.values(cfg.areas)) a.borda = null; Object.assign(cfg.efeito, { id: s[6], cor: null }); mudou(true); }
    if (b.dataset.favorita) { cfg.favorita = { emoji: b.dataset.favorita, borda: null }; mudou(true); }
    if (b.dataset.borda) { cfg.favorita.borda = b.dataset.borda; mudou(true); }
    if (b.dataset.efeito !== undefined) { cfg.efeito.id = b.dataset.efeito || null; mudou(true); }
  });
  for (const i of aba.querySelectorAll('[data-cor]')) i.addEventListener('input', () => { cfg.cores[i.dataset.cor] = i.value; mudou(); });
  lig('m-fechar', 'click', () => abrir(false));
  lig('m-salvo', 'click', () => { dizer('Salvando...'); gravar(); });
  lig('m-espalhar', 'click', espalhar);
  lig('m-area', 'change', e => { area = e.target.value; preencher(); });
  lig('m-escolher', 'click', () => $('m-arquivo').click());
  lig('m-arquivo', 'change', e => { escolher(e.target.files[0]); e.target.value = ''; });
  lig('m-tirar', 'click', () => { const a = cfg.areas[area], minha = a.img === 'meu'; a.img = null; mudou(true); if (minha) guarda.tirar(area).catch(() => {}); });
  faixa('m-forca', v => { cfg.areas[area].forca = v; }); faixa('m-x', v => { cfg.areas[area].x = v; }); faixa('m-y', v => { cfg.areas[area].y = v; });
  lig('m-modo', 'change', e => { cfg.areas[area].modo = e.target.value; mudou(); });
  lig('m-borda', 'input', e => { cfg.areas[area].borda = e.target.value; mudou(); });
  lig('m-borda-geral', 'click', () => { cfg.areas[area].borda = null; mudou(true); });
  faixa('m-quanto', v => { cfg.efeito.quanto = v; }); faixa('m-vel', v => { cfg.efeito.vel = v; }); faixa('m-ef-forca', v => { cfg.efeito.forca = v; });
  lig('m-ef-cor', 'input', e => { cfg.efeito.cor = e.target.value; mudou(); });
  lig('m-ef-natural', 'click', () => { cfg.efeito.cor = null; mudou(true); });
  if (cfg.favorita) {
    lig('m-fav-cor', 'input', e => { cfg.favorita.borda = e.target.value; mudou(true); });
    lig('m-fav-igual', 'click', () => { cfg.favorita.borda = null; mudou(true); });
  }
  let certeza = 0;
  lig('m-padrao', 'click', async e => {
    const b = e.target;
    if (!certeza) { b.textContent = Toque + ' de novo para confirmar'; certeza = setTimeout(() => { certeza = 0; b.textContent = 'Voltar ao padrão'; }, 4000); return; }
    clearTimeout(certeza); certeza = 0; b.textContent = 'Voltar ao padrão'; clearTimeout(relogio); relogio = 0; await fila;
    try { const visto = cfg.visto; cfg = arrumar(await guarda.limpar()); aplicar(); preencher(); if (visto) { cfg.visto = true; await gravar(); } dizer('✓ Salvo', 'ok'); } catch { avisar('Não consegui voltar ao padrão. Tente de novo.'); }
  });
  // soltar uma imagem em cima desta aba também funciona
  aba.addEventListener('dragover', e => e.preventDefault());
  aba.addEventListener('drop', e => { e.preventDefault(); escolher(e.dataTransfer.files[0]); });
}
function preencher() {
  if (!aba) return;
  const a = cfg.areas[area], e = cfg.efeito, painel = ['partitura', 'resultado', 'piano'].includes(area), f = $('m-foto');
  for (const i of aba.querySelectorAll('[data-cor]')) i.value = cfg.cores[i.dataset.cor];
  $('m-area').value = area; f.style.backgroundImage = a.img ? `url("${guarda.url(area, a)}")` : '';
  f.textContent = a.img ? '' : painel ? 'Usando o papel de parede do fundo' : 'Sem imagem';
  $('m-tirar').hidden = $('m-espalhar').hidden = !a.img; $('m-so-imagem').hidden = !a.img; $('m-ajustes').hidden = !a.img && !(painel && cfg.areas.fundo.img);
  $('m-forca').value = a.forca; $('m-x').value = a.x; $('m-y').value = a.y; $('m-modo').value = a.modo;
  $('m-borda-linha').hidden = area === 'fundo'; $('m-borda').value = a.borda || cfg.cores.linha; $('m-borda-geral').hidden = !a.borda;
  for (const b of aba.querySelectorAll('[data-efeito]')) b.setAttribute('aria-pressed', b.dataset.efeito === (e.id || ''));
  $('m-ef-ajustes').hidden = !e.id; $('m-quanto').value = e.quanto; $('m-vel').value = e.vel; $('m-ef-forca').value = e.forca;
  if (cfg.favorita) {
    const v = cfg.favorita, cor = v.borda || FAVORITAS[v.emoji], x = $('m-fav-exemplo');
    for (const b of aba.querySelectorAll('[data-favorita]')) b.setAttribute('aria-pressed', b.dataset.favorita === v.emoji);
    for (const b of aba.querySelectorAll('[data-borda]')) b.setAttribute('aria-pressed', b.dataset.borda === v.borda);
    x.style.borderColor = $('m-fav-cor').value = cor; x.firstChild.textContent = v.emoji; $('m-fav-igual').hidden = !v.borda;
  }
  $('m-ef-cor').value = e.cor || cfg.cores.azul; $('m-ef-natural').hidden = !e.cor;
}
/* ---- boas-vindas: a primeira coisa que se vê, até a pessoa dizer que entendeu ---- */
const AJUDA = window.melodixAjuda || `<div class="m-alerta m-teste"><h1 id="m-bv-titulo">Comece pelo test drive</h1>
<p>O Melodix já vem com ${(window.melodixTestes || []).length} músicas prontas. Você testa sem baixar nem converter nada.</p></div>
<section class="m-drive"><h2>Escolha uma música</h2>
<div class="m-testes">${(window.melodixTestes || []).map((t, i) => `<button type="button" data-teste="teste${i + 1}">${t}</button>`).join('')}</div>
<ol><li><b>Ouvir agora:</b> escolha uma acima e clique em <b>Ver no piano</b>. Não precisa abrir o jogo.</li>
<li><b>Tocar no Roblox:</b> clique em <b>Abrir no AutoHotkey</b> e aceite o pedido do Windows. Depois clique no piano do jogo e aperte <kbd>F1</kbd>.</li>
<li><kbd>F2</kbd> para, <kbd>F3</kbd> pausa e <kbd>Esc</kbd> fecha a música.</li>
<li>Quer outra? Todas ficam na aba <b>Histórico</b>, junto com tudo que você converter.</li></ol></section>
<p class="sub">Agora a sua música. O Melodix não acha sozinho: ele precisa de um <b>MIDI</b> ou de uma <b>partitura de piano</b>. Escolha um dos três caminhos:</p>
<div class="m-caminhos">
<section class="melhor"><h2>Baixar o MIDI <em>Comece por este</em></h2>
<ol><li>Abra o Online Sequencer, entre em <b>Sequences</b> e pesquise a música.</li>
<li>Abra uma e aperte play. <b>Ouça até o fim</b> para ver se está boa.</li>
<li>Gostou? Baixe o <b>MIDI</b>, na direita da página.</li>
<li>Solte o arquivo no Melodix.</li></ol>
<p>Prefira versões só de piano. O arquivo certo termina em <b>.mid</b>.</p>
<a href="https://onlinesequencer.net/sequences" target="_blank" rel="noopener noreferrer">Abrir o Online Sequencer</a></section>
<section><h2>Achar a partitura</h2>
<ol><li>No MuseScore, procure a música com a palavra <b>piano</b>.</li>
<li>Se tiver o botão <b>Download</b>, baixe em <b>MIDI</b> ou <b>PDF</b>.</li>
<li>Se não tiver, tire um print de cada página: <kbd>Windows</kbd> <kbd>Shift</kbd> <kbd>S</kbd></li></ol>
<p>A conta grátis baixa músicas de domínio público e as marcadas como Original. As outras pedem assinatura.</p>
<a href="https://musescore.com/sheetmusic" target="_blank" rel="noopener noreferrer">Abrir o MuseScore</a></section>
<section><h2>Só tenho o áudio</h2>
<ol><li>No Songscription, envie um <b>MP3</b> ou cole o link do <b>YouTube</b>.</li>
<li>Escolha <b>piano</b> e espere a partitura aparecer.</li>
<li>Baixe em <b>MIDI</b> ou <b>PDF</b>, ou tire prints dela.</li></ol>
<p>O grátis faz só 30 segundos de cada música, e baixar é pago. Pode errar notas.</p>
<a href="https://www.songscription.ai/" target="_blank" rel="noopener noreferrer">Abrir o Songscription</a></section>
</div>
<section class="m-depois"><h2>Depois, no Melodix</h2>
<p>Solte o arquivo em <b>"Solte o arquivo aqui"</b>. O MIDI converte na hora, e também dá para usar o botão <b>Converter um arquivo MIDI</b>. Com prints ou PDF, coloque as páginas na ordem e clique em <b>Converter</b>. Print bom é a página inteira, nítida e sem nada na frente.</p></section>
<section class="m-depois"><h2>Suas músicas</h2>
<p>A aba <b>Histórico</b> guarda tudo que você converte: clique em uma para usar de novo, sem converter outra vez. Ficam as 500 últimas. Clique no <b>coração</b> para favoritar: ela sobe para o alto e nunca sai da lista. A <b>lixeira</b> tira a música só do Melodix. Já tem arquivos <b>.ahk</b>? Clique em <b>Adicionar arquivos .ahk</b> e escolha todos de uma vez. O emoji e a cor da borda você escolhe em <b>Personalização</b>.</p></section>`;
let bv;
function boasVindas(sim) {
  if (sim && !bv) {
    bv = document.createElement('div'); bv.id = 'm-bv'; bv.setAttribute('role', 'dialog'); bv.setAttribute('aria-modal', 'true'); bv.setAttribute('aria-labelledby', 'm-bv-titulo');
    bv.innerHTML = `<div id="m-bv-caixa"><div id="m-bv-texto" tabindex="0">${AJUDA}</div><div id="m-bv-pe"><button type="button" id="m-bv-agora">Fechar só desta vez</button><button type="button" id="m-bv-nunca">Já entendi, não mostrar mais</button></div></div>`;
    document.body.append(bv);
    $('m-bv-agora').onclick = () => boasVindas(false);
    $('m-bv-nunca').onclick = () => { boasVindas(false); if (!cfg.visto) { cfg.visto = true; gravar(); } };
  }
  if (sim) abrir(false);
  document.body.classList.toggle('boas-vindas', sim);
  if (sim) { $('m-bv-texto').scrollTop = 0; if (cfg.visto || segurar.feito) $('m-bv-nunca').focus({ preventScroll: true }); else { segurar.feito = true; segurar(5); } }
}
/** Enquanto a pessoa não marcou que entendeu, os botões esperam uns segundos: dá tempo de ver que é importante. */
function segurar(s) {
  clearTimeout(segurar.relogio); const b = $('m-bv-nunca'); b.disabled = $('m-bv-agora').disabled = s > 0;
  b.textContent = s > 0 ? `Leia primeiro (${s})` : 'Já entendi, não mostrar mais';
  if (s > 0) segurar.relogio = setTimeout(segurar, 1000, s - 1); else b.focus({ preventScroll: true });
}
document.addEventListener('keydown', e => { if (e.key === 'Escape' && !$('m-bv-agora')?.disabled && document.body.classList.contains('boas-vindas')) boasVindas(false); });
function abrir(sim) {
  if (sim && !aba) montar();
  if (sim) preencher();
  document.body.classList.toggle('personalizando', sim);
  for (const b of document.querySelectorAll('#abas [aria-pressed]')) b.setAttribute('aria-pressed', b.dataset.aba === (sim ? 'personalizar' : document.body.classList.contains('ver-historico') ? 'historico' : 'converter'));
}
document.addEventListener('click', e => { const b = e.target.closest?.('#abas [data-aba]'); if (!b) return; const qual = b.dataset.aba;
  if (qual === 'converter' || qual === 'historico') document.body.classList.toggle('ver-historico', qual === 'historico');      // no Melodix Mobile e no site ela não existe
  qual === 'ajuda' ? boasVindas(true) : abrir(qual === 'personalizar'); });

/* ---- soltar um MIDI em qualquer lugar da janela; e soltar fora do lugar não pode trocar a tela pelo arquivo ---- */
addEventListener('dragover', e => { if (e.dataTransfer?.types.includes('Files')) e.preventDefault(); });
addEventListener('drop', e => {
  if (!e.dataTransfer?.files.length || e.target.closest?.('#m-aba')) return;
  e.preventDefault();
  const midi = [...e.dataTransfer.files].find(f => /\.midi?$/i.test(f.name)), entrada = [...document.querySelectorAll('input[type=file]')].find(i => i.accept.includes('mid'));
  if (!midi || !entrada) return;
  e.stopImmediatePropagation(); if ($('midi')?.disabled || entrada.disabled) return;      // já está convertendo
  boasVindas(false); abrir(false); window.melodixPiano?.fechar();
  const d = new DataTransfer(); d.items.add(midi); entrada.files = d.files; entrada.dispatchEvent(new Event('change', { bubbles: true }));
}, true);

/* ---- para o app do celular ---- */
let calado = false;
window.melodixVisual = {
  fecharAjuda() { boasVindas(false); },
  /** Enquanto lê uma partitura, o fundo fica parado: todo o processador vai para a leitura. */
  async quieto(sim) {
    calado = sim; window.melodixEfeitos.pausar(sim);
    if (!sim) { const velhas = Object.values(paradas); paradas = {}; if (velhas.length) aplicar(); velhas.forEach(u => URL.revokeObjectURL(u)); return; }
    const novas = {};
    for (const [k, a] of Object.entries(cfg.areas)) if (a.img) try {
      const b = await (await fetch(guarda.url(k, a))).blob(), inicio = String.fromCharCode(...new Uint8Array(await b.slice(0, 64).arrayBuffer()));
      if (!inicio.startsWith('GIF8') && !inicio.includes('ANIM')) continue;
      const foto = await createImageBitmap(b), t = document.createElement('canvas'); t.width = foto.width; t.height = foto.height;
      t.getContext('2d').drawImage(foto, 0, 0); foto.close(); novas[k] = URL.createObjectURL(await new Promise(r => t.toBlob(r, 'image/jpeg', .85)));
    } catch { }
    if (calado) { Object.values(paradas).forEach(u => URL.revokeObjectURL(u)); paradas = novas; aplicar(); } else Object.values(novas).forEach(u => URL.revokeObjectURL(u));
  },
  /** O botão voltar do celular fecha primeiro o que estiver por cima. */
  voltar() {
    const l = document.body.classList;
    if (l.contains('boas-vindas')) { if (!$('m-bv-agora').disabled) boasVindas(false); return true; }
    if (l.contains('personalizando')) { abrir(false); return true; }
    if (l.contains('ver-historico') && !l.contains('ver-piano')) { l.remove('ver-historico'); abrir(false); return true; }
    return false;
  },
};

aplicar();
const pronto = new Promise(r => document.body ? r() : addEventListener('DOMContentLoaded', r));
Promise.all([guarda.ler().catch(() => ({})), pronto]).then(([d]) => {
  const p = document.createElement('div'); p.id = 'm-papel'; p.setAttribute('aria-hidden', 'true'); document.body.prepend(p);
  cfg = arrumar(d); aplicar(); if (!cfg.visto) boasVindas(true);
});
})();
