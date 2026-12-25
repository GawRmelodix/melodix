"""Tela "Ver no piano": o teclado do jogo tocando a prévia do .ahk. O som é gerado na hora, sem arquivos de áudio."""

CSS = """
body:not(.ver-piano) #tela-piano{display:none!important}
body.ver-piano #tela-principal{display:none!important}
#piano-topo{display:flex;align-items:center;gap:14px;flex-wrap:wrap}
#piano-topo h2{overflow-wrap:anywhere;min-width:0}
#tela-piano button.pb{min-height:42px;padding:0 18px;border-radius:10px;border:1px solid var(--linha);background:#3d2b6b;
color:var(--texto);font:600 15px "Segoe UI",sans-serif;cursor:pointer}
#tela-piano button.pb:hover{background:#4c3784}
#tela-piano #p-tocar{background:#7a48f0;border-color:#7a48f0;min-width:112px}
#tela-piano #p-tocar:hover{background:#8a5cf6}
#piano-caixa{border-radius:14px;background:#120b24;border:1px solid var(--linha);padding:16px}
#piano-painel{display:flex;align-items:center;gap:16px;flex-wrap:wrap;margin-bottom:14px}
#piano-visor{flex:1 1 220px;min-width:0;background:var(--azul);color:#1a1130;border-radius:8px;padding:9px 14px;
font:600 15px Consolas,monospace;box-shadow:inset 0 0 0 3px #7fbfe8}
#piano-visor div{color:#1a1130!important;white-space:pre;overflow:hidden;text-overflow:ellipsis;min-height:1.35em;line-height:1.35}
#piano-vol{display:flex;align-items:center;gap:8px;color:var(--suave);font-size:14px}
#piano-caixa input[type=range]{accent-color:var(--azul);cursor:pointer}
#p-barra{display:block;width:100%;margin:0 0 14px}
#piano-rolo{overflow-x:auto;border-top:4px solid #7a48f0}
#piano{position:relative;height:200px;user-select:none;-webkit-user-select:none;touch-action:none}
#piano .t{position:absolute;top:0;box-sizing:border-box;display:flex;align-items:flex-end;justify-content:center;cursor:pointer}
#piano .b{height:100%;background:#fff;border:1px solid #37294f;border-top:0;border-radius:0 0 5px 5px;color:#6a6180;
padding-bottom:12px;font:500 17px "Segoe UI",sans-serif}
#piano .p{height:59%;background:#0d0818;border-radius:0 0 4px 4px;color:#fff;z-index:1;padding-bottom:7px;font:500 15px "Segoe UI",sans-serif}
#piano.g .b{font-size:14px}#piano.g .p{font-size:11px}
#piano .c{color:#7a48f0}#piano .p.c{color:var(--azul)}
#piano .b.on{background:var(--azul);color:#1a1130}
#piano .p.on{background:#8a5cf6;color:#fff;box-shadow:inset 0 0 0 2px var(--azul)}
"""

HTML = """<div id="piano-caixa">
<div id="piano-painel">
<button class="pb" id="p-tocar" type="button">Tocar</button>
<button class="pb" id="p-inicio" type="button">Do começo</button>
<div id="piano-visor"><div id="p-tempo">0:00 / 0:00</div><div id="p-teclas"></div></div>
<label id="piano-vol">Volume <input id="p-vol" type="range" min="0" max="100" value="70"></label>
</div>
<input id="p-barra" type="range" min="0" max="1000" value="0" aria-label="Posição da música">
<div id="piano-rolo"><div id="piano" role="group" aria-label="Teclado do piano"></div></div>
</div>
<p class="nota" id="p-dica"></p>"""

JS = r"""
(() => {
const BRANCAS = '1234567890qwertyuiopasdfghjklzxcvbnm', SHIFT = {1:'!',2:'@',3:'#',4:'$',5:'%',6:'^',7:'&',8:'*',9:'(',0:')'};
const PRETA = [0,1,0,1,0,0,1,0,1,0,1,0], GRAU = [0,0,1,1,2,3,3,4,4,5,5,6], ANTES = 1.2;
const $ = id => document.getElementById(id);
let notas = [], fim = 0, pos = 0, tocando = false, base = 0, prox = 0, relogio = 0, quadro = 0;
let ctx, mestre, onda, vozes = new Set(), teclas = {}, acesas = new Set(), minhas = new Map(), porCodigo = {}, grande = false;

function rotulo(m) {
  if (m < 36) return '1234567890qwert'[m - 21];
  if (m > 96) return 'yuiopasdfghj'[m - 97];
  const k = BRANCAS[(Math.floor(m / 12) - 3) * 7 + GRAU[m % 12]];
  return PRETA[m % 12] ? SHIFT[k] || k.toUpperCase() : k;
}
const comCtrl = m => m < 36 || m > 96;

// numa tela estreita (versão de navegador) o teclado se divide em fileiras, sempre começando num dó
function montar() {
  const p = $('piano'), de = grande ? 21 : 36, ate = grande ? 108 : 96, lista = [];
  for (let m = de; m <= ate; m++) lista.push(m);
  const total = lista.filter(m => !PRETA[m % 12]).length, cabem = window.melodixLinhas?.(total) ?? total, linha = [], quantas = [0];
  let feitas = 0;
  for (const m of lista) {
    if (m % 12 === 0 && quantas.at(-1) >= cabem && total - feitas > 1) quantas.push(0);
    linha.push(quantas.length - 1);
    if (!PRETA[m % 12]) { quantas[quantas.length - 1]++; feitas++; }
  }
  const n = Math.max(...quantas), L = 100 / n, H = 100 / quantas.length;
  p.className = grande && n > 40 ? 'g' : ''; p.style.minWidth = quantas.length > 1 ? '' : n * (grande ? 18 : 20) + 'px';
  p.style.height = quantas.length > 1 ? quantas.length * 118 + 'px' : ''; p.replaceChildren(); teclas = {};
  let i = 0;
  for (const [ordem, m] of lista.entries()) {
    if (ordem && linha[ordem] !== linha[ordem - 1]) i = 0;
    const d = document.createElement('div'), preta = PRETA[m % 12];
    d.className = 't ' + (preta ? 'p' : 'b') + (comCtrl(m) ? ' c' : '');
    d.dataset.m = m; d.textContent = rotulo(m);
    d.style.width = (preta ? L * .56 : L) + '%'; d.style.left = (preta ? i * L - L * .28 : i * L) + '%';
    d.style.top = linha[ordem] * H + '%'; d.style.height = (preta ? H * .59 : H) + '%';
    if (!preta) i++;
    p.append(d); teclas[m] = d;
  }
}

function audio() {
  if (!ctx) {
    ctx = new AudioContext(); mestre = ctx.createGain();
    const c = ctx.createDynamicsCompressor(); mestre.connect(c); c.connect(ctx.destination);
    const h = [0, 1, .55, .32, .2, .12, .08, .05, .03];
    onda = ctx.createPeriodicWave(new Float32Array(h.length), new Float32Array(h)); volume();
  }
  if (ctx.state !== 'running') ctx.resume();
}
function volume() { if (mestre) mestre.gain.setTargetAtTime(($('p-vol').value / 100) ** 2 * .65, ctx.currentTime, .01); }

// uma nota de piano simples: ataque rápido, som que vai morrendo e abafador ao soltar
function soar(m, quando, ate) {
  const f = 440 * 2 ** ((m - 69) / 12), o = ctx.createOscillator(), g = ctx.createGain(), lp = ctx.createBiquadFilter();
  const queda = Math.max(.25, 1.5 - (m - 36) * .017), t = Math.max(quando, ctx.currentTime);
  o.setPeriodicWave(onda); o.frequency.value = f;
  lp.type = 'lowpass'; lp.frequency.setValueAtTime(Math.min(f * 8 + 800, 14000), t); lp.frequency.setTargetAtTime(f * 2 + 300, t, queda * .5);
  g.gain.setValueAtTime(0, t); g.gain.linearRampToValueAtTime(.32, t + .005); g.gain.setTargetAtTime(0, t + .005, queda);
  o.connect(lp); lp.connect(g); g.connect(mestre); o.start(t);
  const v = {soltar(q) {
    q = Math.max(q, ctx.currentTime, t + .02);
    if (g.gain.cancelAndHoldAtTime) g.gain.cancelAndHoldAtTime(q); else g.gain.cancelScheduledValues(q);
    g.gain.setTargetAtTime(0, q, .06); o.stop(q + .5);
  }, calar() {
    const a = ctx.currentTime;
    g.gain.cancelScheduledValues(a); g.gain.setTargetAtTime(0, a, .015); o.stop(a + .15);
  }};
  o.onended = () => { vozes.delete(v); g.disconnect(); };
  if (ate !== undefined) { vozes.add(v); v.soltar(ate); }
  return v;
}

const agora = () => tocando ? Math.max(0, (ctx.currentTime - base) * 1000) : pos;
const texto = ms => { const s = Math.floor(ms / 1000); return Math.floor(s / 60) + ':' + String(s % 60).padStart(2, '0'); };

function agendar() {
  const limite = agora() + ANTES * 1000;
  while (prox < notas.length && notas[prox][1] < limite) {
    const [m, a, b] = notas[prox++]; soar(m, base + a / 1000, base + b / 1000);
  }
  if (agora() >= fim) { parar(); pos = 0; pintar(); }
}
function pintar() {
  const t = agora(), novas = new Set(minhas.values());
  if (tocando) for (const [m, a, b] of notas) { if (a > t) break; if (b > t) novas.add(m); }
  for (const m of acesas) if (!novas.has(m)) teclas[m]?.classList.remove('on');
  for (const m of novas) if (!acesas.has(m)) teclas[m]?.classList.add('on');
  acesas = novas;
  $('p-tempo').textContent = texto(t) + ' / ' + texto(fim);
  $('p-teclas').textContent = [...novas].sort((a, b) => a - b).map(m => (comCtrl(m) ? 'Ctrl+' : '') + rotulo(m)).join(' ');
  $('p-barra').value = fim ? t / fim * 1000 : 0;
  $('p-tocar').textContent = tocando ? 'Pausar' : 'Tocar';
}
function girar() { pintar(); if (tocando) quadro = requestAnimationFrame(girar); }
function parar() {
  if (tocando) { pos = agora(); window.aoTocar?.(false); }
  tocando = false; clearInterval(relogio); cancelAnimationFrame(quadro);
  for (const v of vozes) v.calar();
  vozes.clear();
}
function tocar() {
  if (tocando || !notas.length) return;
  audio(); if (pos >= fim) pos = 0;
  base = ctx.currentTime + .08 - pos / 1000; prox = notas.findIndex(n => n[1] >= pos);
  if (prox < 0) prox = notas.length;
  tocando = true; relogio = setInterval(agendar, 100); agendar(); girar(); window.aoTocar?.(true);
}
function ir(ms) { const seguia = tocando; parar(); pos = ms; if (seguia) tocar(); else pintar(); }

const vozMinha = new Map();
function apertar(dono, m) {
  if (minhas.get(dono) === m || !teclas[m]) return;
  soltar(dono); audio(); minhas.set(dono, m); vozMinha.set(dono, soar(m, ctx.currentTime)); pintar();
}
function soltar(dono) {
  if (!minhas.has(dono)) return;
  vozMinha.get(dono).soltar(ctx.currentTime); vozMinha.delete(dono); minhas.delete(dono); pintar();
}
const soltarTudo = () => { for (const d of [...minhas.keys()]) soltar(d); };
const aberto = () => document.body.classList.contains('ver-piano');

function ligar() {
  if ($('piano').dataset.pronto) return;
  $('piano').dataset.pronto = 1;
  $('p-tocar').onclick = () => { if (tocando) { parar(); pintar(); } else tocar(); };
  $('p-inicio').onclick = () => ir(0);
  $('p-barra').oninput = e => ir(e.target.value / 1000 * fim);
  $('p-vol').oninput = volume;
  const p = $('piano'), alvo = e => document.elementFromPoint(e.clientX, e.clientY)?.closest('#piano .t');
  p.onpointerdown = e => { const d = alvo(e); if (d && !e.button) { p.setPointerCapture(e.pointerId); apertar('m' + e.pointerId, +d.dataset.m); } };
  p.onpointermove = e => { if (!minhas.has('m' + e.pointerId)) return; const d = alvo(e); if (d) apertar('m' + e.pointerId, +d.dataset.m); };
  p.onpointerup = p.onpointercancel = e => soltar('m' + e.pointerId);
}
for (let m = 36; m <= 96; m++) if (!PRETA[m % 12]) {
  const k = BRANCAS[(Math.floor(m / 12) - 3) * 7 + GRAU[m % 12]];
  porCodigo[(/\d/.test(k) ? 'Digit' : 'Key') + k.toUpperCase()] = m;
}
document.addEventListener('keydown', e => {
  if (!aberto() || e.ctrlKey || e.altKey || e.metaKey) return;
  if (e.code === 'Space' && !e.target.closest('button')) { e.preventDefault(); if (!e.repeat) $('p-tocar').click(); return; }
  let m = porCodigo[e.code];
  if (m === undefined || e.repeat) return;
  if (e.shiftKey) { if (!PRETA[(m + 1) % 12]) return; m++; }
  apertar(e.code, m);
});
document.addEventListener('keyup', e => soltar(e.code));
window.addEventListener('blur', soltarTudo);

window.melodixPiano = {
  abrir(dados) {
    if (!dados) return;
    parar(); soltarTudo(); ligar();
    notas = JSON.parse(dados); pos = 0; fim = Math.max(...notas.map(n => n[2]));
    grande = notas.some(n => comCtrl(n[0]));
    montar(); acesas = new Set();
    $('p-dica').textContent = matchMedia('(pointer:coarse)').matches ? 'Encoste nas teclas para tocar junto. Sem som no iPhone? Tire do modo silencioso.' : 'Clique nas teclas ou use o teclado do computador para tocar junto. Shift faz as pretas e Espaço pausa.' +
      (grande ? ' Nas pontas, as letras coloridas são com Ctrl no jogo; aqui, só clicando.' : '');
    document.body.classList.add('ver-piano'); scrollTo(0, 0); pintar();
  },
  remontar() { montar(); acesas = new Set(); pintar(); },
  fechar() { parar(); soltarTudo(); pos = 0; pintar(); document.body.classList.remove('ver-piano'); },
};
})();
"""
HEAD = f"<script>{JS}</script>"
