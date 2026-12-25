/* Efeitos de fundo do Melodix: tudo desenhado na hora, sem imagens baixadas. */
window.melodixEfeitos = (() => {
const V = Math.PI * 2, R = (a, b) => a + Math.random() * (b - a), { sin, cos, max, min, floor } = Math;
const um = l => l[floor(Math.random() * l.length)];
const rgba = (h, a) => `rgba(${parseInt(h.slice(1, 3), 16)},${parseInt(h.slice(3, 5), 16)},${parseInt(h.slice(5, 7), 16)},${a})`;

// cada desenho é feito uma vez só e depois carimbado: é o que deixa tudo leve
let carimbos = new Map();
function carimbo(chave, lado, pintar) {
  let c = carimbos.get(chave);
  if (!c) {
    c = document.createElement('canvas'); c.width = c.height = lado;
    const x = c.getContext('2d'); x.translate(lado / 2, lado / 2); x.lineCap = x.lineJoin = 'round';
    pintar(x, lado / 2); carimbos.set(chave, c);
  }
  return c;
}
function por(c, img, x, y, lado, ang = 0, alfa = 1, largura = 1) {
  c.globalAlpha = max(0, min(1, alfa));
  if (!ang && largura === 1) return c.drawImage(img, x - lado / 2, y - lado / 2, lado, lado);
  c.save(); c.translate(x, y); c.rotate(ang); c.scale(largura, 1); c.drawImage(img, -lado / 2, -lado / 2, lado, lado); c.restore();
}
const brilho = cor => carimbo('b' + cor, 64, (x, r) => {
  const g = x.createRadialGradient(0, 0, 0, 0, 0, r);
  g.addColorStop(0, '#fff'); g.addColorStop(.18, rgba(cor, .95)); g.addColorStop(.5, rgba(cor, .28)); g.addColorStop(1, rgba(cor, 0));
  x.fillStyle = g; x.fillRect(-r, -r, r * 2, r * 2);
});
const mancha = cor => carimbo('m' + cor, 128, (x, r) => {
  const g = x.createRadialGradient(0, 0, 0, 0, 0, r);
  g.addColorStop(0, rgba(cor, .8)); g.addColorStop(.5, rgba(cor, .3)); g.addColorStop(1, rgba(cor, 0));
  x.fillStyle = g; x.fillRect(-r, -r, r * 2, r * 2);
});

/* coisas que caem ou sobem balançando */
function flutua({ qtd, tam, vel, sobe, balanco = 20, gira = 0, vira = 0, alfa = [.5, .95], img }) {
  return {
    qtd,
    cria(w, h, cor) {
      const s = R(...tam);
      return { x: R(0, w), y: R(-h * .1, h * 1.1), s, v: R(...vel) * (sobe ? -1 : 1) * (.6 + s / tam[1] * .4), f: R(0, V), b: R(.5, 1) * balanco,
               r: R(.4, 1.1), a: gira ? R(0, V) : 0, g: R(-gira, gira), o: R(...alfa), i: img(cor) };
    },
    passo(p, t, w, h) {
      p.y += p.v * t; p.f += p.r * t; p.x += cos(p.f) * p.b * t; p.a += p.g * t;
      if (sobe ? p.y < -p.s : p.y > h + p.s) { p.y = sobe ? h + p.s : -p.s; p.x = R(0, w); }
      if (p.x < -p.s) p.x = w + p.s; else if (p.x > w + p.s) p.x = -p.s;
    },
    pinta(c, p) { por(c, p.i, p.x, p.y, p.s, p.a + (gira ? 0 : sin(p.f) * .18), p.o, vira ? max(.15, Math.abs(cos(p.f * vira))) : 1); },
  };
}
const bolha = cor => carimbo('bolha' + cor, 96, (x, r) => {
  r -= 3;
  const g = x.createRadialGradient(-r * .2, -r * .25, r * .2, 0, 0, r);
  g.addColorStop(0, rgba(cor, .03)); g.addColorStop(.72, rgba(cor, .12)); g.addColorStop(1, rgba(cor, .62));
  x.fillStyle = g; x.beginPath(); x.arc(0, 0, r, 0, V); x.fill();
  x.strokeStyle = rgba(cor, .9); x.lineWidth = 2; x.stroke();
  x.strokeStyle = 'rgba(255,255,255,.95)'; x.lineWidth = 5; x.beginPath(); x.arc(0, 0, r * .74, V * .54, V * .68); x.stroke();
  x.fillStyle = 'rgba(255,255,255,.9)'; x.beginPath(); x.arc(r * .42, r * .45, r * .08, 0, V); x.fill();
});
const floco = (cor, n) => carimbo('floco' + n + cor, 72, (x, r) => {
  x.strokeStyle = cor; x.lineWidth = 3;
  for (let i = 0; i < 6; i++) {
    x.rotate(V / 6); x.beginPath(); x.moveTo(0, 0); x.lineTo(0, -r + 4);
    for (const d of n ? [.42, .68] : [.55]) { const k = r * (n ? .22 : .32); x.moveTo(-k, -r * d - k); x.lineTo(0, -r * d); x.lineTo(k, -r * d - k); }
    x.stroke();
  }
});
const petala = cor => carimbo('petala' + cor, 48, (x, r) => {
  const g = x.createLinearGradient(0, -r, 0, r); g.addColorStop(0, '#fff'); g.addColorStop(.45, cor); g.addColorStop(1, cor);
  x.fillStyle = g; x.beginPath(); x.moveTo(0, r * .9); x.bezierCurveTo(-r, r * .2, -r * .7, -r * .8, -r * .12, -r * .8);
  x.lineTo(0, -r * .55); x.lineTo(r * .12, -r * .8); x.bezierCurveTo(r * .7, -r * .8, r, r * .2, 0, r * .9); x.fill();
});
const folha = cor => carimbo('folha' + cor, 56, (x, r) => {
  x.fillStyle = cor; x.beginPath(); x.moveTo(0, -r * .9); x.quadraticCurveTo(r * .85, -r * .1, 0, r * .7); x.quadraticCurveTo(-r * .85, -r * .1, 0, -r * .9); x.fill();
  x.strokeStyle = 'rgba(0,0,0,.35)'; x.lineWidth = 2; x.beginPath(); x.moveTo(0, -r * .7); x.lineTo(0, r * .95);
  for (const y of [-.25, .05, .35]) { x.moveTo(-r * .3, r * (y - .2)); x.lineTo(0, r * y); x.lineTo(r * .3, r * (y - .2)); }
  x.stroke();
});
const coracao = cor => carimbo('coracao' + cor, 56, (x, r) => {
  x.fillStyle = cor; x.beginPath(); x.moveTo(0, r * .8); x.bezierCurveTo(-r * 1.3, -r * .15, -r * .65, -r, 0, -r * .35);
  x.bezierCurveTo(r * .65, -r, r * 1.3, -r * .15, 0, r * .8); x.fill();
  x.strokeStyle = 'rgba(255,255,255,.65)'; x.lineWidth = 3; x.beginPath(); x.arc(-r * .38, -r * .22, r * .24, V * .5, V * .72); x.stroke();
});
const nota = (cor, n) => carimbo('nota' + n + cor, 64, (x, r) => {
  x.fillStyle = x.strokeStyle = cor; x.lineWidth = 4;
  const cabeca = (a, b) => { x.beginPath(); x.ellipse(a, b, r * .26, r * .19, -.4, 0, V); x.fill(); };
  if (n) { cabeca(-r * .45, r * .6); cabeca(r * .35, r * .42); x.beginPath(); x.moveTo(-r * .22, r * .55); x.lineTo(-r * .22, -r * .5); x.lineTo(r * .58, -r * .7); x.lineTo(r * .58, r * .38); x.stroke();
    x.lineWidth = 8; x.beginPath(); x.moveTo(-r * .2, -r * .46); x.lineTo(r * .56, -r * .65); x.stroke(); }
  else { cabeca(-r * .15, r * .6); x.beginPath(); x.moveTo(r * .08, r * .55); x.lineTo(r * .08, -r * .8); x.quadraticCurveTo(r * .2, -r * .3, r * .55, -r * .15); x.stroke(); }
});
const balao = cor => carimbo('balao' + cor, 96, (x, r) => {
  const g = x.createRadialGradient(-r * .2, -r * .5, 2, 0, -r * .25, r * .7); g.addColorStop(0, '#fff'); g.addColorStop(.25, cor); g.addColorStop(1, cor);
  x.fillStyle = g; x.beginPath(); x.ellipse(0, -r * .32, r * .46, r * .58, 0, 0, V); x.fill();
  x.beginPath(); x.moveTo(0, r * .24); x.lineTo(-r * .1, r * .36); x.lineTo(r * .1, r * .36); x.fill();
  x.strokeStyle = 'rgba(255,255,255,.6)'; x.lineWidth = 1.5; x.beginPath(); x.moveTo(0, r * .36); x.bezierCurveTo(r * .2, r * .55, -r * .2, r * .7, 0, r * .97); x.stroke();
});
const papel = (cor, n) => carimbo('papel' + n + cor, 24, (x, r) => {
  x.fillStyle = cor; if (n) { x.beginPath(); x.arc(0, 0, r * .6, 0, V); x.fill(); } else x.fillRect(-r * .8, -r * .4, r * 1.6, r * .8);
});
const pena = cor => carimbo('pena' + cor, 80, (x, r) => {
  x.fillStyle = rgba(cor, .85); x.beginPath(); x.moveTo(0, -r * .95); x.bezierCurveTo(r * .5, -r * .5, r * .38, r * .35, 0, r * .55); x.bezierCurveTo(-r * .38, r * .35, -r * .5, -r * .5, 0, -r * .95); x.fill();
  x.strokeStyle = 'rgba(30,50,90,.35)'; x.lineWidth = 1.5; x.beginPath(); x.moveTo(0, -r * .8); x.lineTo(0, r * .95);
  for (let k = -.5; k < .5; k += .2) { x.moveTo(-r * .27, r * (k - .16)); x.lineTo(0, r * k); x.lineTo(r * .27, r * (k - .16)); }
  x.stroke();
});
const peixe = cor => carimbo('peixe' + cor, 72, (x, r) => {
  x.fillStyle = cor; x.beginPath(); x.ellipse(r * .12, 0, r * .62, r * .34, 0, 0, V); x.fill();
  x.beginPath(); x.moveTo(-r * .4, 0); x.lineTo(-r * .92, -r * .4); x.lineTo(-r * .75, 0); x.lineTo(-r * .92, r * .4); x.fill();
  x.fillStyle = 'rgba(255,255,255,.45)'; x.beginPath(); x.ellipse(r * .12, r * .13, r * .45, r * .12, 0, 0, V); x.fill();
  x.fillStyle = '#fff'; x.beginPath(); x.arc(r * .46, -r * .07, r * .1, 0, V); x.fill();
  x.fillStyle = '#10182c'; x.beginPath(); x.arc(r * .48, -r * .07, r * .055, 0, V); x.fill();
});

const morcego = cor => carimbo('morcego' + cor, 72, (x, r) => {
  x.fillStyle = cor; x.beginPath(); x.moveTo(0, -r * .12);
  for (const d of [1, -1]) { x.moveTo(0, -r * .2); x.quadraticCurveTo(d * r * .45, -r * .75, d * r * .97, -r * .42); x.quadraticCurveTo(d * r * .72, -r * .16, d * r * .74, r * .16); x.quadraticCurveTo(d * r * .5, -r * .08, d * r * .36, r * .22); x.quadraticCurveTo(d * r * .2, r * .04, 0, r * .42); }
  x.fill(); x.beginPath(); x.arc(0, -r * .2, r * .17, 0, V); x.fill();
  x.beginPath(); for (const d of [1, -1]) { x.moveTo(d * r * .02, -r * .3); x.lineTo(d * r * .15, -r * .55); x.lineTo(d * r * .17, -r * .2); } x.fill();
  x.fillStyle = '#ffd23f'; for (const d of [1, -1]) { x.beginPath(); x.arc(d * r * .07, -r * .21, r * .035, 0, V); x.fill(); }
});
const abobora = cor => carimbo('abobora' + cor, 72, (x, r) => {
  x.fillStyle = '#4e8f3a'; x.fillRect(-r * .07, -r * .82, r * .16, r * .3);
  x.strokeStyle = 'rgba(90,35,0,.5)'; x.lineWidth = 2;
  for (const k of [-.42, .42, 0]) { x.fillStyle = cor; x.beginPath(); x.ellipse(r * k, r * .1, r * (k ? .42 : .36), r * .66, 0, 0, V); x.fill(); x.stroke(); }
  x.fillStyle = '#ffe46b'; for (const d of [1, -1]) { x.beginPath(); x.moveTo(d * r * .18, r * .02); x.lineTo(d * r * .52, r * .02); x.lineTo(d * r * .36, -r * .28); x.fill(); }
  x.beginPath(); x.moveTo(-r * .55, r * .24); x.lineTo(-r * .2, r * .32); x.lineTo(-r * .1, r * .24); x.lineTo(r * .1, r * .33); x.lineTo(r * .22, r * .24); x.lineTo(r * .55, r * .24); x.quadraticCurveTo(0, r * .82, -r * .55, r * .24); x.fill();
});
const ovo = (cor, n) => carimbo('ovo' + n + cor, 64, (x, r) => {
  x.beginPath(); x.moveTo(0, -r * .9); x.bezierCurveTo(r * .55, -r * .9, r * .72, 0, r * .66, r * .3); x.bezierCurveTo(r * .56, r, -r * .56, r, -r * .66, r * .3); x.bezierCurveTo(-r * .72, 0, -r * .55, -r * .9, 0, -r * .9);
  x.fillStyle = cor; x.fill(); x.save(); x.clip(); x.strokeStyle = x.fillStyle = 'rgba(255,255,255,.92)'; x.lineWidth = 5;
  if (n) for (const y of [-.32, .38]) { x.beginPath(); for (let k = -4; k <= 4; k++) x.lineTo(k * r * .22, r * (y + (k & 1 ? .11 : -.11))); x.stroke(); }
  else for (const [a, b] of [[-.3, -.3], [.3, -.38], [0, .04], [-.42, .3], [.42, .26], [-.05, .56]]) { x.beginPath(); x.arc(r * a, r * b, r * .11, 0, V); x.fill(); }
  x.restore(); x.fillStyle = 'rgba(255,255,255,.35)'; x.beginPath(); x.ellipse(-r * .28, -r * .42, r * .1, r * .2, .4, 0, V); x.fill();
});
const COLORIDO = ['#ff5d73', '#ffd166', '#5de0a5', '#58b8ff', '#c08cff', '#ff9ee5'];
const varia = lista => cor => cor ? [cor] : lista;
const lista = {};
const efeito = (id, nome, e) => { lista[id] = { nome, ...e }; };

efeito('bolhas', 'Bolhas', flutua({ qtd: 26, tam: [10, 58], vel: [16, 46], sobe: 1, balanco: 16, img: c => bolha(c || '#a8e4ff') }));
efeito('neve', 'Neve', flutua({ qtd: 60, tam: [7, 26], vel: [18, 48], gira: .7, img: c => floco(c || '#ffffff', Math.random() < .5) }));
efeito('fogo', 'Fogo', {
  qtd: 90, soma: 1,
  cria(w, h, cor) { const p = { cor }; this.nasce(p, w, h); p.l = R(0, p.d); p.y -= p.v * p.l; return p; },
  nasce(p, w, h) { Object.assign(p, { x: R(-20, w + 20), y: h + R(0, 24), v: R(40, 130), d: R(.9, 2.3), l: 0, s: R(50, 130), f: R(0, V), i: brilho(p.cor || um(['#ff4d12', '#ff7a1a', '#ffb02e'])), q: Math.random() < .3 }); if (p.q) { p.s = R(5, 11); p.d *= 2.4; } },
  passo(p, t, w, h) { p.l += t; p.y -= p.v * t; p.x += sin(p.f + p.l * 4) * 22 * t; if (p.l > p.d) this.nasce(p, w, h); },
  pinta(c, p) { const k = 1 - p.l / p.d; por(c, p.i, p.x, p.y, p.q ? p.s : p.s * (.35 + k * .65), 0, p.q ? k : k * .5 * min(1, p.l * 5)); },
});
efeito('fogos', 'Fogos de artifício', {
  qtd: 5, soma: 1,
  cria(w, h, cor) { const p = { cor }; this.nasce(p, w, h); p.l = R(-2.5, .5); return p; },
  nasce(p, w, h) { const n = floor(R(26, 44)), c = p.cor || um(COLORIDO); Object.assign(p, { x: R(w * .08, w * .92), y: R(h * .1, h * .55), h, l: R(-1.6, 0), r: R(.55, 1) * min(150, max(34, h * .3)), i: brilho(c), g: Array.from({ length: n }, (_, k) => [k / n * V, R(.45, 1)]) }); },
  passo(p, t, w, h) { p.l += t; if (p.l > 2.6) this.nasce(p, w, h); },
  pinta(c, p) {
    if (p.l < 0) return;
    if (p.l < .7) { const k = p.l / .7, y = p.h + (p.y - p.h) * (1 - (1 - k) ** 2); for (let i = 0; i < 5; i++) por(c, p.i, p.x, y + i * 7, 9 - i, 0, .8 - i * .15); return; }
    const t = (p.l - .7) / 1.9, d = 1 - (1 - t) ** 3;
    for (const [a, v] of p.g) for (let j = 0; j < 3; j++) { const e = max(0, d - j * .05) * p.r * v; por(c, p.i, p.x + cos(a) * e, p.y + sin(a) * e + t * t * 46, 11 - j * 3, 0, (1 - t) * (1 - j * .3)); }
  },
});
efeito('raizes', 'Raízes', {
  qtd: 1, quadro: 1,
  cria(w, h, cor) { const p = { cor }; this.nasce(p, w, h); return p; },
  nasce(p, w, h) {
    p.l = 0; p.s = []; const passo = max(4, min(w, h) / 60);
    const cresce = (x, y, a, g, t0, n) => {
      for (let i = 0; i < n; i++) {
        const nx = x + cos(a) * passo, ny = y + sin(a) * passo; p.s.push([x, y, nx, ny, g, t0 + i]); x = nx; y = ny; a += R(-.32, .32); g *= .975;
        if (g > .9 && Math.random() < .13) cresce(x, y, a + um([-1, 1]) * R(.4, 1), g * .62, t0 + i, floor((n - i) * .75));
      }
    };
    const g = max(2, min(w, h) / 110);
    for (const [x, y, a] of [[0, h, -.7], [w, h, -2.4], [0, 0, .7], [w, 0, 2.4], [w * .33, h, -1.3], [w * .7, 0, 1.8]]) cresce(x, y, a, g, R(0, 12), 52);
    p.f = max(...p.s.map(s => s[5]));
  },
  passo(p, t, w, h) { p.l += t * 9; if (p.l > p.f + 190) this.nasce(p, w, h); },
  pinta(c, p) {
    const some = min(1, max(0, (p.f + 190 - p.l) / 40)); c.strokeStyle = p.cor || '#7fcf8a'; c.lineCap = 'round';
    for (const [x, y, a, b, g, t] of p.s) { const k = min(1, p.l - t); if (k <= 0) continue; c.globalAlpha = .75 * some; c.lineWidth = g; c.beginPath(); c.moveTo(x, y); c.lineTo(x + (a - x) * k, y + (b - y) * k); c.stroke(); }
  },
});
efeito('petalas', 'Pétalas', flutua({ qtd: 34, tam: [11, 24], vel: [22, 50], balanco: 34, gira: 1.2, vira: 1.3, img: c => petala(c || um(['#ffb7d5', '#ff9cc4', '#ffd0e4'])) }));
efeito('folhas', 'Folhas', flutua({ qtd: 26, tam: [16, 34], vel: [22, 48], balanco: 42, gira: 1.1, vira: 1.1, img: c => folha(c || um(['#e8893c', '#d9572f', '#f0b13d', '#a7b84a'])) }));
efeito('coracoes', 'Corações', flutua({ qtd: 24, tam: [11, 32], vel: [18, 42], sobe: 1, img: c => coracao(c || um(['#ff5d7d', '#ff8fab', '#e63960'])) }));
efeito('notas', 'Notas musicais', flutua({ qtd: 26, tam: [18, 40], vel: [16, 40], sobe: 1, balanco: 26, img: c => nota(c || um(['#7fe3ff', '#ffffff', '#a9c8ff']), Math.random() < .5) }));
efeito('baloes', 'Balões', flutua({ qtd: 13, tam: [44, 92], vel: [18, 38], sobe: 1, balanco: 14, alfa: [.7, .95], img: c => balao(c || um(COLORIDO)) }));
efeito('confete', 'Confete', flutua({ qtd: 70, tam: [8, 15], vel: [36, 90], balanco: 30, gira: 3, vira: 2.6, img: c => papel(c || um(COLORIDO), Math.random() < .3) }));
efeito('penas', 'Penas', flutua({ qtd: 15, tam: [30, 60], vel: [14, 30], balanco: 46, gira: .5, img: c => pena(c || '#ffffff') }));
efeito('faiscas', 'Faíscas', { ...flutua({ qtd: 46, tam: [5, 13], vel: [30, 90], sobe: 1, balanco: 36, img: c => brilho(c || um(['#ffb347', '#ff7a1a', '#ffe08a'])) }), soma: 1 });
efeito('halloween', 'Halloween', flutua({ qtd: 20, tam: [26, 60], vel: [14, 34], sobe: 1, balanco: 60, img: c => Math.random() < .6 ? morcego(c || '#a678e8') : abobora(c || '#f5821f') }));
efeito('ovos', 'Ovos de Páscoa', flutua({ qtd: 24, tam: [20, 42], vel: [18, 40], balanco: 24, gira: .6, img: c => ovo(c || um(['#ff9ec7', '#8fd3ff', '#ffd76a', '#a5e6a0', '#c9a5ff']), Math.random() < .5) }));
efeito('bandeirinhas', 'Bandeirinhas', {
  qtd: 4, fixo: 1,
  cria: (w, h, cor, k) => ({ k, w, h, f: R(0, V), s: max(17, min(w, h) / 24), c: Array.from({ length: 90 }, () => cor || um(COLORIDO)) }),
  passo(p, t) { p.f += t * .9; },
  pinta(c, p) {
    const y0 = p.h * (.02 + p.k * .27), queda = p.h * .075, l = p.w / (p.k % 2 ? 2 : 3), y = x => y0 + queda * sin(Math.PI * ((x % l) / l)) + sin(p.f + x / 130) * 2.5;
    c.globalAlpha = .8; c.strokeStyle = 'rgba(255,255,255,.6)'; c.lineWidth = 1.2; c.beginPath(); for (let x = 0; x <= p.w; x += 8) x ? c.lineTo(x, y(x)) : c.moveTo(x, y(x)); c.stroke();
    for (let x = p.s * .4, i = 0; x < p.w; x += p.s * 1.35, i++) { const a = y(x), b = p.s * 1.2, m = sin(p.f * 1.6 + i) * p.s * .08; c.fillStyle = p.c[i % 90]; c.beginPath(); c.moveTo(x, a); c.lineTo(x + p.s, y(x + p.s)); c.lineTo(x + p.s + m, a + b); c.lineTo(x + p.s / 2 + m, a + b * .68); c.lineTo(x + m, a + b); c.fill(); }
  },
});
efeito('chuva', 'Chuva', {
  qtd: 90,
  cria: (w, h, cor) => ({ x: R(0, w * 1.1), y: R(-h, h), v: R(420, 760), t: R(9, 22), o: R(.25, .7), cor: cor || '#a9d8ff' }),
  passo(p, t, w, h) { p.y += p.v * t; p.x -= p.v * .12 * t; if (p.y > h) { p.y = -p.t; p.x = R(0, w * 1.1); } },
  pinta(c, p) { c.globalAlpha = p.o; c.strokeStyle = p.cor; c.lineWidth = 1.4; c.beginPath(); c.moveTo(p.x, p.y); c.lineTo(p.x + p.t * .12, p.y - p.t); c.stroke(); },
});
efeito('estrelas', 'Estrelas', {
  qtd: 80, soma: 1,
  cria: (w, h, cor) => ({ x: R(0, w), y: R(0, h), s: R(4, 13), f: R(0, V), r: R(.6, 2), i: brilho(cor || um(['#ffffff', '#bfe0ff', '#ffe9b8'])), cad: Math.random() < .05, k: R(0, 8) }),
  passo(p, t, w, h) { p.f += p.r * t; if (p.cad && (p.k += t) > 9) { p.k = 0; p.x = R(w * .2, w); p.y = R(0, h * .45); } },
  pinta(c, p) { if (!p.cad) return por(c, p.i, p.x, p.y, p.s, 0, .35 + .6 * (sin(p.f) * .5 + .5)); if (p.k < 1) for (let j = 0; j < 14; j++) por(c, p.i, p.x - p.k * 260 + j * 6, p.y + p.k * 110 - j * 2.5, 11 - j * .6, 0, sin(p.k * Math.PI) * (1 - j / 14)); },
});
efeito('galaxia', 'Galáxia', {
  qtd: 210, soma: 1,
  cria: (w, h, cor) => { const d = Math.random() ** .7, b = floor(R(0, 3)); return { d, a: b * V / 3 + d * 4.2 + R(-.38, .38), s: R(3, 9) * (1.3 - d * .5), i: brilho(cor || (d < .25 ? '#ffe3b0' : um(['#8fb8ff', '#c79bff', '#ff9fdc']))), w, h }; },
  passo(p, t) { p.a += t * .1 * (1.4 - p.d); },
  pinta(c, p) { const r = max(p.w, p.h) * .52 * p.d; por(c, p.i, p.w / 2 + cos(p.a) * r, p.h / 2 + sin(p.a) * r * .55, p.s, 0, .85 - p.d * .35); },
});
efeito('vagalumes', 'Vaga-lumes', {
  qtd: 34, soma: 1,
  cria: (w, h, cor) => ({ x: R(0, w), y: R(0, h), a: R(0, V), v: R(10, 30), f: R(0, V), r: R(.7, 1.8), s: R(12, 26), i: brilho(cor || '#d9ff66') }),
  passo(p, t, w, h) { p.a += R(-2, 2) * t; p.f += p.r * t; p.x = (p.x + cos(p.a) * p.v * t + w) % w; p.y = (p.y + sin(p.a) * p.v * t + h) % h; },
  pinta(c, p) { por(c, p.i, p.x, p.y, p.s, 0, max(0, sin(p.f)) * .95); },
});
efeito('ondas', 'Ondas', {
  qtd: 4, fixo: 1, n: 0,
  cria: (w, h, cor, k) => ({ k, f: R(0, V), w, h, cor: cor || ['#2f8fe8', '#37b6f0', '#67d4ff', '#b8efff'][k % 4] }),
  passo(p, t) { p.f += t * (.35 + p.k * .16); },
  pinta(c, p) { const y0 = p.h * (.7 + p.k * .075), a = p.h * .032; c.globalAlpha = .3; c.fillStyle = p.cor; c.beginPath(); c.moveTo(0, p.h); for (let x = 0; x <= p.w + 12; x += 12) c.lineTo(x, y0 + sin(x / p.w * (7 + p.k * 2) + p.f) * a + sin(x / p.w * 15 - p.f * 1.4) * a * .4); c.lineTo(p.w + 12, p.h); c.fill(); },
});
efeito('aurora', 'Aurora', {
  qtd: 7, fixo: 1, soma: 1,
  cria: (w, h, cor, k) => ({ k, w, h, f: R(0, V), i: mancha(cor || ['#35e0a1', '#3bc4ff', '#9b6bff'][k % 3]) }),
  passo(p, t) { p.f += t * .3; },
  pinta(c, p) { c.globalAlpha = .55; const x = p.w * (.05 + p.k * .15) + sin(p.f) * p.w * .07; c.save(); c.translate(x, p.h * .28 + cos(p.f * .8) * p.h * .06); c.rotate(.25 + sin(p.f * .6) * .12); c.drawImage(p.i, -p.w * .1, -p.h * .5, p.w * .2, p.h); c.restore(); },
});
efeito('nevoa', 'Névoa', {
  qtd: 12, fixo: 1,
  cria: (w, h, cor) => ({ x: R(0, w), y: R(h * .25, h), s: R(.4, .8) * max(w, h), v: R(8, 24) * um([-1, 1]), o: R(.16, .34), i: mancha(cor || '#cfe2f5') }),
  passo(p, t, w) { p.x += p.v * t; if (p.x < -p.s / 2) p.x = w + p.s / 2; if (p.x > w + p.s / 2) p.x = -p.s / 2; },
  pinta(c, p) { c.globalAlpha = p.o; c.drawImage(p.i, p.x - p.s / 2, p.y - p.s / 4, p.s, p.s / 2); },
});
efeito('codigo', 'Código', {
  qtd: 34,
  cria: (w, h, cor) => ({ x: floor(R(0, w) / 16) * 16, y: R(-h * .4, h * 1.2), v: R(40, 120), n: floor(R(7, 18)), s: R(10, 15), z: floor(R(0, 99)), cor: cor || '#4ddcff' }),
  passo(p, t, w, h) { p.y += p.v * t; if (p.y - p.n * p.s > h) { p.y = 0; p.x = floor(R(0, w) / 16) * 16; } },
  pinta(c, p) { c.fillStyle = p.cor; c.font = `600 ${p.s}px Consolas,monospace`; const b = floor(p.y / p.s); for (let j = 0; j < p.n; j++) { c.globalAlpha = (1 - j / p.n) * .8; c.fillText(((b - j) * 7 + p.z) * 13 % 5 & 1 ? '1' : '0', p.x, (b - j) * p.s); } },
});
efeito('peixes', 'Peixes', {
  qtd: 14,
  cria: (w, h, cor) => { const s = R(22, 58); return { x: R(0, w), y: R(h * .05, h * .95), s, d: um([-1, 1]), v: R(16, 46), f: R(0, V), i: peixe(cor || um(['#ff9d4d', '#58b8ff', '#ffd166', '#ff7f9f', '#5de0c0'])) }; },
  passo(p, t, w, h) { p.f += t * 3; p.x += p.d * p.v * t; p.y += sin(p.f * .4) * 7 * t; if (p.x < -p.s || p.x > w + p.s) { p.d = p.x < 0 ? 1 : -1; p.y = R(h * .05, h * .95); } },
  pinta(c, p) { c.globalAlpha = .85; c.save(); c.translate(p.x, p.y); c.scale(p.d, 1); c.rotate(sin(p.f) * .07); c.drawImage(p.i, -p.s / 2, -p.s / 2, p.s, p.s); c.restore(); },
});
efeito('constelacao', 'Constelação', {
  qtd: 46,
  cria: (w, h, cor) => { const a = R(0, V), v = R(6, 18); return { x: R(0, w), y: R(0, h), vx: cos(a) * v, vy: sin(a) * v, cor: cor || '#a8dcff' }; },
  passo(p, t, w, h) { p.x += p.vx * t; p.y += p.vy * t; if (p.x < 0 || p.x > w) { p.vx *= -1; p.x = max(0, min(w, p.x)); } if (p.y < 0 || p.y > h) { p.vy *= -1; p.y = max(0, min(h, p.y)); } },
  tudo(c, l, w, h) {
    const lim = min(140, max(w, h) * .2); c.lineWidth = 1;
    for (let i = 0; i < l.length; i++) { const p = l[i]; c.strokeStyle = c.fillStyle = p.cor; c.globalAlpha = .9; c.beginPath(); c.arc(p.x, p.y, 2, 0, V); c.fill();
      for (let j = i + 1; j < l.length; j++) { const d = Math.hypot(p.x - l[j].x, p.y - l[j].y); if (d < lim) { c.globalAlpha = (1 - d / lim) * .6; c.beginPath(); c.moveTo(p.x, p.y); c.lineTo(l[j].x, l[j].y); c.stroke(); } } }
  },
});
// sem clarões na tela inteira: piscar forte faz mal para quem tem epilepsia fotossensível
efeito('raios', 'Raios', {
  qtd: 3, soma: 1,
  cria(w, h, cor) { const p = { cor: cor || '#9fd0ff' }; this.nasce(p, w, h); p.l = R(-3, .4); return p; },
  nasce(p, w, h) { let x = R(w * .1, w * .9), y = 0; p.l = R(-4, -1); p.s = [[x, y]]; p.r = []; const fim = h * R(.45, .85); while (y < fim) { x += R(-1, 1) * h * .045; y += R(.4, 1) * h * .05; p.s.push([x, y]); if (Math.random() < .28) { let a = x, b = y; const r = [[a, b]], d = um([-1, 1]); for (let i = 0; i < 5; i++) { a += d * R(.2, 1) * h * .035; b += R(.3, 1) * h * .03; r.push([a, b]); } p.r.push(r); } } },
  passo(p, t, w, h) { p.l += t; if (p.l > 1.5) this.nasce(p, w, h); },
  pinta(c, p) { if (p.l < 0) return; const k = min(1, p.l * 5) * (1 - p.l / 1.5); c.lineJoin = 'round'; for (const [l, g] of [[p.s, 1], ...p.r.map(r => [r, .55])]) for (const [e, a, cor] of [[9, .22, p.cor], [2, .9, '#ffffff']]) { c.globalAlpha = k * a * g; c.strokeStyle = cor; c.lineWidth = e * g; c.beginPath(); l.forEach(([x, y], i) => i ? c.lineTo(x, y) : c.moveTo(x, y)); c.stroke(); } },
});

function povoar(e, w, h, cor, quanto) {
  const area = e.quadro || e.fixo ? 1 : max(.12, min(1.5, w * h / 900000)), n = max(1, Math.round(e.qtd * (e.quadro || e.fixo ? 1 : area * quanto)));
  return Array.from({ length: n }, (_, k) => e.cria(w, h, cor, k));
}
function pintar(e, c, l, w, h) {
  c.globalCompositeOperation = e.soma ? 'lighter' : 'source-over';
  if (e.tudo) e.tudo(c, l, w, h); else for (const p of l) e.pinta(c, p, w, h);
  c.globalAlpha = 1; c.globalCompositeOperation = 'source-over';
}

/** Miniatura parada de um efeito, para a escolha. */
function miniatura(tela, id) {
  const e = lista[id], c = tela.getContext('2d'), k = 2.1, w = tela.width * k / 2, h = tela.height * k / 2;
  c.scale(2 / k, 2 / k);
  const l = povoar(e, w, h, null, 2.6);
  for (let i = 0; i < (e.quadro ? 300 : 40); i++) for (const p of l) e.passo(p, .05, w, h);
  if (id === 'fogos') l.forEach((p, i) => { p.l = 1.1 + i * .12; p.r = 42; p.x = w * (.2 + i * .15); p.y = h * (.3 + i % 2 * .32); });
  if (id === 'raios') l.forEach(p => { p.l = .3; });
  pintar(e, c, l, w, h);
}

let tela, c, atual, particulas = [], w = 0, h = 0, opc = {}, quadro = 0, antes = 0;
const parado = matchMedia('(prefers-reduced-motion: reduce)');
function medir() {
  if (!tela) return;
  w = innerWidth; h = innerHeight; const d = min(devicePixelRatio || 1, 1.5);
  tela.width = w * d; tela.height = h * d; c.setTransform(d, 0, 0, d, 0, 0); recriar();
}
function recriar() {
  if (carimbos.size > 160) carimbos = new Map();
  particulas = atual ? povoar(atual, w, h, opc.cor, opc.quanto) : [];
  if (atual?.quadro && parado.matches) for (let i = 0; i < 300; i++) for (const p of particulas) atual.passo(p, .05, w, h);
  c.clearRect(0, 0, w, h); if (atual) pintar(atual, c, particulas, w, h);
}
function girar(t) {
  quadro = 0;
  if (!atual || document.hidden || parado.matches || api.pausado) return;
  quadro = requestAnimationFrame(girar);
  if (w !== innerWidth || h !== innerHeight) medir();      // nem todo aparelho avisa que a tela mudou de tamanho
  if (t - antes < 31) return;                       // 30 quadros por segundo bastam e gastam a metade
  const dt = min(.1, (t - antes) / 1000) * opc.vel; antes = t;
  for (const p of particulas) atual.passo(p, dt, w, h);
  c.clearRect(0, 0, w, h); pintar(atual, c, particulas, w, h);
}
const ligar = () => { if (!quadro) quadro = requestAnimationFrame(girar); };
const api = {
  lista, miniatura, pausado: false,
  usar(id, { cor = null, quanto = 1, vel = 1, forca = .8 } = {}) {
    if (!tela) {
      tela = document.createElement('canvas'); tela.id = 'm-efeito'; tela.setAttribute('aria-hidden', 'true'); document.body.append(tela);
      c = tela.getContext('2d'); let espera; addEventListener('resize', () => { clearTimeout(espera); espera = setTimeout(medir, 120); });
      document.addEventListener('visibilitychange', ligar); parado.addEventListener('change', ligar);
    }
    const novo = lista[id] || null, mudou = novo !== atual || cor !== opc.cor || quanto !== opc.quanto;
    atual = novo; opc = { cor, quanto, vel }; tela.style.opacity = forca;
    if (!w) medir(); else if (mudou) recriar();
    ligar();
  },
  pausar(sim) { api.pausado = sim; ligar(); },
};
return api;
})();
