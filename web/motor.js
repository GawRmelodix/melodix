// MIDI -> .ahk e .ahk -> prévia, sem servidor. É a mesma conta de scripts/midi.py, arrange_keys.py, build_gen.py e
// previa.py: se mudar lá, mude aqui.
const Motor = (() => {
'use strict';
const FAMILIAS = ['piano', 'percussão melódica', 'órgão', 'violão ou guitarra', 'baixo', 'cordas', 'orquestra', 'metais',
  'sax ou palheta', 'flauta', 'sintetizador', 'sintetizador', 'sintetizador', 'instrumento étnico', 'percussão', 'efeitos'];
const BRANCAS = '1234567890qwertyuiopasdfghjklzxcvbnm', NOMES = ['C', 'C#', 'D', 'D#', 'E', 'F', 'F#', 'G', 'G#', 'A', 'A#', 'B'];
const GRAU = [0, 0, 1, 1, 2, 3, 3, 4, 4, 5, 5, 6], PRETAS = [1, 3, 6, 8, 10];

class Aviso extends Error { constructor(m, titulo) { super(m); this.titulo = titulo; } }
// arredonda como o Python: meio vai para o par
function arred(x) { const f = Math.floor(x), d = x - f; return d < .5 ? f : d > .5 ? f + 1 : f % 2 ? f + 1 : f; }
const bpmDe = tempo => arred(6e7 / tempo);
function grupo(mapa, chave) { if (!mapa.has(chave)) mapa.set(chave, []); return mapa.get(chave); }

// ---------- leitura do MIDI ----------
function lerMidi(b) {
  let p = -1;
  for (let i = 0; i < Math.min(b.length, 4096) - 3; i++) if (b[i] === 77 && b[i + 1] === 84 && b[i + 2] === 104 && b[i + 3] === 100) { p = i; break; }
  if (p < 0) throw new Aviso('Esse arquivo não é um MIDI de verdade. Baixe de novo ou tente outro.');
  const u8 = () => { if (p >= b.length) throw new RangeError('fim'); return b[p++]; };
  const n = k => { let v = 0; while (k--) v = v * 256 + u8(); return v; };
  const variavel = () => { let v = 0, c; do { c = u8(); v = v * 128 + (c & 127); } while (c & 128); return v; };
  const dado = () => Math.min(u8(), 127);
  try {
    p += 4; const cab = n(4), ini = p; n(2); const quantas = n(2), tpb = n(2); p = ini + cab;
    if (!tpb || tpb & 0x8000) throw new Aviso('Esse MIDI marca o tempo de um jeito que o Melodix não entende. Tente outro arquivo.');
    const faixas = [];
    while (faixas.length < quantas) {
      const nome = String.fromCharCode(u8(), u8(), u8(), u8()), tam = n(4), fim = p + tam;
      if (fim > b.length) throw new RangeError('fim');
      if (nome !== 'MTrk') { p = fim; continue; }
      const ev = []; let t = 0, ultimo = 0;
      while (p < fim) {
        t += variavel();
        let s = u8();
        if (s < 128) { if (!ultimo) throw new RangeError('status'); s = ultimo; p--; } else if (s !== 255) ultimo = s;
        if (s === 255) {
          const tipo = u8(), k = variavel();
          if (tipo === 0x51 && k >= 3) { ev.push({t, tipo: 'tempo', v: b[p] * 65536 + b[p + 1] * 256 + b[p + 2]}); }
          p += k; if (p > b.length) throw new RangeError('fim');
        } else if (s === 0xf0 || s === 0xf7) { const k = variavel(); p += k; if (p > b.length) throw new RangeError('fim'); }
        else {
          const alto = s >> 4, canal = s & 15;
          if (alto === 15) { p += s === 0xf2 ? 2 : s === 0xf1 || s === 0xf3 ? 1 : 0; continue; }
          const a = dado(), v = alto === 12 || alto === 13 ? 0 : dado();
          if (alto === 9 && v) ev.push({t, tipo: 'on', canal, nota: a});
          else if (alto === 9 || alto === 8) ev.push({t, tipo: 'off', canal, nota: a});
          else if (alto === 12) ev.push({t, tipo: 'prog', canal, v: a});
        }
      }
      faixas.push({ev, fim: t});
    }
    return {tpb, faixas};
  } catch (e) {
    if (e instanceof Aviso) throw e;
    throw new Aviso('Não consegui ler esse MIDI: o arquivo parece estragado. Baixe de novo ou tente outro.');
  }
}

// notas = [início, fim, altura, faixa, canal, programa]
function juntarNotas(m) {
  const ev = [];
  m.faixas.forEach((f, i) => { for (const e of f.ev) if (e.tipo !== 'tempo') ev.push([e.t, e.tipo === 'prog' ? 0 : 1, i, e]); });
  ev.sort((a, b) => a[0] - b[0] || a[1] - b[1]);
  const prog = Array(16).fill(0), abertas = new Map(), notas = [];
  for (const [t, , i, e] of ev) {
    if (e.tipo === 'prog') { prog[e.canal] = e.v; continue; }
    const fila = grupo(abertas, i + '/' + e.canal + '/' + e.nota);
    if (e.tipo === 'on') { fila.push(notas.length); notas.push([t, null, e.nota, i, e.canal, prog[e.canal]]); }
    else if (fila.length) notas[fila.shift()][1] = t;
  }
  const prox = new Map();
  for (let k = notas.length - 1; k >= 0; k--) {
    const n = notas[k], c = n[3] + '/' + n[4] + '/' + n[2];
    if (n[1] === null) n[1] = prox.has(c) ? prox.get(c) : m.faixas[n[3]].fim;
    n[1] = Math.max(n[1], n[0] + 1); prox.set(c, n[0]);
  }
  return notas;
}

function preparar(bytes) {
  const m = lerMidi(bytes), notas = juntarNotas(m);
  if (!notas.length) throw new Aviso('Esse MIDI não tem nenhuma nota.');
  const ePiano = n => n[4] !== 9 && n[5] < 8, piano = notas.filter(ePiano), conta = new Map();
  for (const n of notas) if (!ePiano(n)) { const f = n[4] === 9 ? 'bateria' : FAMILIAS[n[5] >> 3]; conta.set(f, (conta.get(f) || 0) + 1); }
  const lista = [...conta].sort((a, b) => b[1] - a[1]).slice(0, 4).map(x => x[0]).join(', ');
  if (!piano.length) throw new Aviso(`Esse MIDI é de outros instrumentos (${lista}). Procure a versão dessa música para piano.`, 'Isso não é de piano');
  const avisos = conta.size ? [`Esse MIDI tem outros instrumentos (${lista}). Usei só a parte do piano, então pode faltar melodia.`] : [];
  const tempos = new Map();
  for (const f of m.faixas) for (const e of f.ev) if (e.tipo === 'tempo' && e.v > 0) tempos.set(e.t, e.v);
  if (!tempos.has(0)) tempos.set(0, 500000);
  const ordem = [...tempos].sort((a, b) => a[0] - b[0]), fim = piano.reduce((x, n) => Math.max(x, n[1]), 0), bpms = [];
  for (const [t, v] of ordem) if (t < fim && bpms[bpms.length - 1] !== bpmDe(v)) bpms.push(bpmDe(v));
  return {tpb: m.tpb, piano, tempos: ordem, avisos, bpms};
}

// ---------- teclado ----------
function tecla(p) {
  if (p >= 21 && p < 36) return ['^', '1234567890qwert'[p - 21]];
  if (p > 96 && p <= 108) return ['^', 'yuiopasdfghj'[p - 97]];
  if (p < 36 || p > 96) return null;
  return [PRETAS.includes(p % 12) ? '+' : '', BRANCAS[(Math.floor(p / 12) - 3) * 7 + GRAU[p % 12]]];
}

function encaixar(piano, LO, HI) {
  const faixas = new Map();
  for (const n of piano) grupo(faixas, n[3] * 16 + n[4]).push(n);
  // cada faixa em ordem de fim da nota, como sai da leitura do MIDI intermediário
  let notas = [];
  for (const k of [...faixas.keys()].sort((a, b) => a - b)) {
    const ev = [];
    for (const n of faixas.get(k)) ev.push([n[0], 1, n[2]], [n[1], 0, n[2]]);
    ev.sort((a, b) => a[0] - b[0] || a[1] - b[1]);
    const on = new Map();
    for (const [t, liga, p] of ev) if (liga) grupo(on, p).push(t); else { const s = on.get(p).shift(); notas.push([s, t - s, p]); }
  }
  const juntas = new Map(), fora = new Set(), k = p => tecla(p)[1];
  for (const n of notas) grupo(juntas, n[0]).push(n);
  for (const l of juntas.values()) {
    const usadas = new Set(), ocupadas = new Set(), classes = new Set(), longe = p => p < LO || p > HI;
    for (const n of [...l].sort((a, b) => longe(a[2]) - longe(b[2]) || b[2] - a[2])) {
      const orig = n[2]; let p = orig;
      while (p < LO) p += 12;
      while (p > HI) p -= 12;
      if ((longe(orig) && classes.has(orig % 12)) || (p === orig && usadas.has(p))) { fora.add(n); continue; }
      const c = [0, 12, -12, 24, -24, 36, -36, 48, -48].map(d => p + d).find(q => q >= LO && q <= HI && !ocupadas.has(k(q)));
      if (c === undefined) { fora.add(n); continue; }
      usadas.add(c); ocupadas.add(k(c)); classes.add(orig % 12); n[2] = c;
    }
  }
  return notas.filter(n => !fora.has(n));
}

// "Screenshot_20261225_204723_Samsung Browser" não diz nada: vira "Partitura 25-12 20h47". O navegador da Samsung salva "x.mid.rtx"
const PRINT = /^(?:screenshot|captura(?: de tela)?|print|img)[ _-]*\d{4}-?(\d\d)-?(\d\d)[ _-]+(\d\d)[-.h]?(\d\d).*$/i;
function tituloDe(nome, arquivo) {
  let s = nome && nome.trim() ? nome.replace(/[\\/]/g, ' ').trim() : arquivo.replace(/^.*[\\/]/, '').replace(/(?!^)\.[^.]*$/, '').replace(/(?!^)\.midi?$/i, '')
    .replace(PRINT, (_, mes, dia, h, min) => `Partitura ${dia}-${mes} ${h}h${min}`);
  s = s.replace(/^(?:[0-9a-fA-F]{8}(?:-[0-9a-fA-F]{4}){3}-[0-9a-fA-F]{12}|(?=[a-fA-F]*\d)[0-9a-fA-F]{8,})[-_]/, '');
  s = s.replaceAll('___', ' - ').replaceAll('_', ' ').replace(/[^\p{L}\p{N}_\- ]/gu, '');
  s = [...s.split(/\s+/).filter(Boolean).map(w => { const [a, ...r] = w; return a.toUpperCase() + r.join(''); }).join(' ')].slice(0, 80).join('').trim() || 'Musica';
  return /^(con|prn|aux|nul|com\d|lpt\d)$/i.test(s) ? s + ' musica' : s;
}

// ---------- MIDI -> .ahk ----------
function converter(bytes, arquivo, base, {teclas = 61, bpm = null, nome = ''} = {}) {
  const {tpb, piano, tempos, avisos, bpms} = preparar(bytes);
  const [LO, HI] = teclas === 88 ? [21, 108] : [36, 96], titulo = tituloDe(nome, arquivo);
  const mapa = bpm ? [[0, arred(6e7 / bpm)]] : tempos;
  const seg = tick => {
    let s = 0, ult = 0, tp = 500000;
    for (const [t, v] of mapa) { if (t >= tick) break; s += (t - ult) * tp; ult = t; tp = v; }
    return (s + (tick - ult) * tp) / 1e6 / tpb;
  };
  const ev = encaixar(piano, LO, HI).map(n => { const a = seg(n[0]); return [a * 1000, n[2], (seg(n[0] + n[1]) - a) * 1000]; });
  ev.sort((a, b) => a[0] - b[0] || a[1] - b[1] || a[2] - b[2]);
  let gr = [];
  for (const e of ev) if (gr.length && e[0] - gr[gr.length - 1][0] < 45) gr[gr.length - 1][1].push(e); else gr.push([e[0], [e]]);
  const res = [];
  for (const [t, es] of gr) if (res.length && t - res[res.length - 1][0] < 60) res[res.length - 1][1].push(...es); else res.push([t, [...es]]);
  for (const r of res) {
    const m = new Map();
    for (const [, p, d] of r[1]) m.set(p, Math.max(m.get(p) || 0, d));
    r[1] = [...m].sort((a, b) => a[0] - b[0]);
  }
  const nota = ([p, d]) => `${NOMES[p % 12]}${Math.floor(p / 12) - 1}/${Math.max(40, arred(d))}`;
  const partes = res.map(([t, ns], i) => (ns.length === 1 ? nota(ns[0]) : '[' + ns.map(nota).join('') + ']') +
    (i < res.length - 1 ? '~' + arred(res[i + 1][0] - t) : ''));
  let cifra = '';
  for (let i = 0; i < partes.length; i += 8) cifra += (i ? '\n' : '') + partes.slice(i, i + 8).join('');
  const total = res.reduce((s, r) => s + r[1].length, 0), maior = res.reduce((x, r) => Math.max(x, r[1].length), 0);
  let j = 0, soma = 0, pico = 0;
  for (const [t, ns] of res) { soma += ns.length; while (res[j][0] < t - 1000) soma -= res[j++][1].length; pico = Math.max(pico, soma); }
  const limite = Math.max(pico, 25), dur = arred((res[res.length - 1][0] - res[0][0]) / 1000);
  const cab = `;  Cifra gerada de ${titulo} (~${dur} s) - motor v8.1 legato (DurFrac 1.0)\n` +
    `;  ${ev.length} notas -> ${total} teclas (mesma tecla no mesmo instante vira uma so), ${res.length} grupos, ate ${maior} teclas juntas.\n` +
    ';  Final: o ultimo acorde soa a duracao escrita (v8.1).\n';
  const texto = base.replace(/^\ufeff/, '').replace(/\r\n/g, '\n')
    .replace(/^(MaxKeysPerSec\s*:=\s*)25(\s)/m, (_, a, b) => a + limite + b)
    .replace(/Sheet := "\n\(\n[\s\S]*?\n\)"/, () => 'Sheet := "\n(\n' + cifra + '\n)"')
    .replace(/;  Cifra gerada do[\s\S]*?;  Final: o ultimo acorde soa a duracao escrita \(v8\.1\)\.\n/, () => cab)
    .replace(/Piano v8\.1 legato \(.*?\) carregado!/, () => `Piano v8.1 legato (${titulo}) carregado!`);
  // mesma previsão de cortes do build_gen.py
  let tocam = 0, tt = 0; const ons = res.map(([t, ns], i) => {
    const r = [tt, new Set(ns.map(n => tecla(n[0])[1])).size]; if (i < res.length - 1) tt += arred(res[i + 1][0] - t); return r;
  });
  ons.forEach(([t, k], i) => { tocam += i < ons.length - 1 ? Math.min(k, Math.max(1, 1 + Math.trunc(Math.floor((.7 * (ons[i + 1][0] - t) - 16) / 2.5)))) : k; });
  return {titulo, ahk: '\ufeff' + texto.replace(/\n/g, '\r\n'), avisos, notas: ev.length, tocam, pico, bpms: bpm || bpms.length > 12 ? [] : bpms};
}

// ---------- .ahk -> o que o jogo recebe ----------
function lerAhk(texto) {
  texto = texto.replace(/^\ufeff/, '').replace(/\r\n/g, '\n');
  const cifra = /Sheet := "\n\(\n([\s\S]*?)\n\)"/.exec(texto);
  if (!cifra) throw new Aviso('Não achei a música dentro desse .ahk. Use um feito pelo Melodix.');
  const aj = {};
  for (const n of ['TimeScale', 'MinHold', 'RetriggerGap', 'KeyGap', 'ShiftGap', 'MinKeyGap', 'SendCost', 'MaxHoldMs', 'MaxHeldKeys', 'MinGroupGap', 'MaxKeysPerSec']) {
    const v = new RegExp(`^${n}\\s*:=\\s*([\\d.]+)`, 'm').exec(texto);
    if (!v) throw new Aviso(`Não achei o ajuste ${n} nesse .ahk.`);
    aj[n] = +v[1];
  }
  const grupos = []; let t = 0;
  for (const m of cifra[1].matchAll(/~(\d+)|\[([^\]]*)\]|[A-G]#?\d(?:\/\d+)?/g)) {
    if (m[1]) { t += +m[1] * aj.TimeScale; continue; }
    const notas = [];
    for (const [, l, sus, oit, dur] of (m[2] ?? m[0]).matchAll(/([A-G])(#?)(\d)(?:\/(\d+))?/g)) {
      const altura = 12 * (+oit + 1) + NOMES.indexOf(l) + (sus ? 1 : 0), k = tecla(altura);
      if (k) notas.push({altura, mod: k[0], tecla: k[1], dur: +(dur || 0)});
    }
    if (notas.length) grupos.push([t, notas]);
  }
  if (!grupos.length) throw new Aviso('Esse .ahk não tem nenhuma nota.');
  const nome = /Cifra gerada de (.*?) \(~\d+ s\)/.exec(texto);
  return {grupos, aj, nome: nome ? nome[1] : null};
}

function escolher(notas, lim) {
  if (notas.length <= lim) return notas;
  const i = notas.map((_, k) => k), por = f => i.reduce((a, b) => f(notas[b].altura, notas[a].altura) ? b : a);
  const fica = [por((x, y) => x > y)], grave = por((x, y) => x < y);
  if (lim >= 2 && !fica.includes(grave)) fica.push(grave);
  const resto = [...i].sort((a, b) => notas[b].dur - notas[a].dur || notas[b].altura - notas[a].altura).filter(k => !fica.includes(k));
  fica.push(...resto.slice(0, Math.max(0, Math.trunc(lim) - fica.length)));
  return fica.sort((a, b) => a - b).map(k => notas[k]);
}

function simular(texto) {
  const {grupos, aj, nome} = lerAhk(texto), ultima = new Map(), todas = [], recentes = [], acoes = [];
  grupos.forEach(([t, lidas], i) => {
    const vistas = new Map(), cand = [];
    for (const n of lidas) {
      const v = vistas.get(n.tecla);
      if (v) v.dur = Math.max(v.dur, n.dur); else { vistas.set(n.tecla, n); cand.push(n); }
    }
    let lim = 99; const vao = i + 1 < grupos.length ? grupos[i + 1][0] - t : null;
    if (vao !== null) lim = Math.min(lim, Math.max(1, 1 + Math.floor((.7 * vao - 2 * aj.ShiftGap) / (aj.MinKeyGap + aj.SendCost))));
    if (aj.MaxKeysPerSec > 0) {
      let usadas = 0;
      for (let k = recentes.length - 1; k >= 0 && recentes[k][0] > t - 1000; k--) usadas += recentes[k][1];
      lim = Math.min(lim, Math.max(1, aj.MaxKeysPerSec - usadas));
    }
    const notas = escolher(cand, lim); recentes.push([t, notas.length]);
    let espaco = aj.KeyGap;
    if (notas.length > 1 && vao !== null) {
      const cabe = .7 * vao - 2 * aj.ShiftGap * (notas.some(n => n.mod === '+') + notas.some(n => n.mod === '^'));
      if ((notas.length - 1) * (espaco + aj.SendCost) > cabe) espaco = Math.max(aj.MinKeyGap, cabe / (notas.length - 1) - aj.SendCost);
    }
    for (const n of notas) {
      n.t = t; n.prox = 1e12;
      if (ultima.has(n.tecla)) ultima.get(n.tecla).prox = t;
      ultima.set(n.tecla, n); todas.push(n);
    }
    acoes.push([t, 1, notas, espaco]);
  });
  const final = grupos[grupos.length - 1][0];
  for (const n of todas) {
    const dur = n.dur ? n.dur * aj.TimeScale : 70;
    let segura = Math.min(Math.max(dur, aj.MinHold), aj.MaxHoldMs);
    if (n.t >= final && n.prox === 1e12) segura = Math.max(dur, 300);
    acoes.push([Math.min(Math.max(Math.min(n.t + segura, n.prox - aj.RetriggerGap), n.t + 20), n.prox - 3), 0, n.tecla]);
  }
  acoes.sort((a, b) => a[0] - b[0] || a[1] - b[1]);
  const saida = [], presas = new Map(); let agora = 0, ultimo = -1e9;
  const soltar = (k, t) => { const n = saida[presas.get(k)]; presas.delete(k); n[2] = Math.max(t, n[1] + 1); };
  for (const [t, aperta, dado, espaco] of acoes) {
    agora = Math.max(agora, t);
    if (!aperta) { if (presas.has(dado)) soltar(dado, agora); continue; }
    agora = ultimo = Math.max(agora, ultimo + aj.MinGroupGap);
    while (aj.MaxHeldKeys && presas.size && presas.size + dado.length > aj.MaxHeldKeys)
      soltar([...presas].reduce((a, b) => saida[b[1]][1] < saida[a[1]][1] ? b : a)[0], agora);
    ['^', '+', ''].map(m => [m, dado.filter(n => n.mod === m)]).filter(b => b[1].length).forEach(([mod, bloco], i) => {
      agora += (i ? espaco : 0); agora += (mod ? aj.ShiftGap : 0);
      bloco.forEach((n, j) => {
        agora += j ? espaco : 0;
        if (presas.has(n.tecla)) soltar(n.tecla, agora);
        presas.set(n.tecla, saida.length); saida.push([n.altura, agora, agora]);
      });
      agora += mod ? aj.ShiftGap : 0;
    });
  }
  for (const k of [...presas.keys()]) soltar(k, agora + 300);
  return {nome, notas: saida.map(([a, i, f]) => [a, arred(i), Math.max(arred(f), arred(i) + 1)])};
}

const PRONTO = 'melodix:pronto';
// As mesmas notas e tempos do .ahk num .mid: 1 tique = 1 ms. A marca diz ao valkey-luz para não recalcular nada
function paraMidi(notas, titulo) {
  const b = [], variavel = v => { const r = [v & 127]; while (v >>= 7) r.unshift(v & 127 | 128); return r; };
  const nome = [...new TextEncoder().encode(titulo)];
  b.push(0, 0xff, 1, PRONTO.length, ...new TextEncoder().encode(PRONTO), 0, 0xff, 3, ...variavel(nome.length), ...nome, 0, 0xff, 0x51, 3, 0x07, 0xa1, 0x20, 0, 0xc0, 0);
  const ev = [];
  for (const [a, i, f] of notas) ev.push([i, 1, a], [f, 0, a]);
  ev.sort((x, y) => x[0] - y[0] || x[1] - y[1]);      // solta antes de apertar de novo
  let t = 0;
  for (const [q, liga, a] of ev) { for (const v of variavel(q - t)) b.push(v); b.push(liga ? 0x90 : 0x80, a, liga ? 90 : 0); t = q; }
  b.push(0, 0xff, 0x2f, 0);
  const n = b.length;
  return new Uint8Array([0x4d, 0x54, 0x68, 0x64, 0, 0, 0, 6, 0, 0, 0, 1, 500 >> 8, 500 & 255, 0x4d, 0x54, 0x72, 0x6b, n >>> 24, n >> 16 & 255, n >> 8 & 255, n & 255, ...[]].concat(b));
}
// Lê de volta um .mid feito por paraMidi; null se for um MIDI qualquer
function lerPronto(b) {
  const marca = new TextEncoder().encode(PRONTO), v = new DataView(b.buffer, b.byteOffset, b.byteLength);
  if (b.length < 45 || v.getUint32(0) !== 0x4d546864 || v.getUint16(12) !== 500 || b[23] !== 0xff || b[24] !== 1 || b[25] !== marca.length || marca.some((c, i) => b[26 + i] !== c)) return null;
  let p = 26 + marca.length, t = 0, titulo = '';
  const variavel = () => { let r = 0, c; do { if (p >= b.length) throw new Aviso('O arquivo .mid está incompleto.'); c = b[p++]; r = r * 128 + (c & 127); } while (c & 128); return r; };
  const notas = [], soando = new Map();
  while (p < b.length) {
    t += variavel(); const s = b[p++];
    if (s === 0xff) { const tipo = b[p++], n = variavel(); if (tipo === 3) titulo = new TextDecoder().decode(b.subarray(p, p + n)); p += n; if (tipo === 0x2f) break; }
    else if (s === 0xc0) p++;
    else if (s === 0x90) { const n = [b[p], t, t + 1]; p += 2; soando.set(n[0], n); notas.push(n); }
    else if (s === 0x80) { const n = soando.get(b[p]); p += 2; if (n) { n[2] = Math.max(t, n[1] + 1); soando.delete(n[0]); } }
    else return null;       // alguém editou o arquivo: trata como MIDI comum
  }
  return notas.length ? {titulo, notas} : null;
}
return {converter, simular, paraMidi, lerPronto, Aviso};
})();
if (typeof module !== 'undefined') module.exports = Motor;
