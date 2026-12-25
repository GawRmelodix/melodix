// Lê partitura no próprio aparelho: Pyodide roda o conversor do PC e o ONNX Runtime Web roda os modelos.
// Recebe {arquivos:[{nome, bytes} | {nome, paginas:[bytes], textos, origem}]}; devolve progresso e, no fim, o MIDI.
const AQUI = new URL('./', self.location.href).href, GUARDADO = 'melodix-leitor-1';
const NO_APP = self.location.hostname === 'melodix.local';      // no app Android as peças já vêm dentro dele
const diz = m => self.postMessage(m);
let lista = null, baixado = 0;

async function pega(nome) {      // da memória do aparelho; se não tiver, baixa mostrando quanto falta
  const u = AQUI + nome, cofre = self.caches && !NO_APP ? await caches.open(GUARDADO).catch(() => null) : null;
  let r = await cofre?.match(u);
  if (!r) {
    r = await fetch(u);
    if (!r.ok) throw new Error('rede: ' + nome);
    if (NO_APP) return new Uint8Array(await r.arrayBuffer());      // já está no aparelho: uma cópia só na memória
    const partes = [], leitura = r.body.getReader();
    for (let q; !(q = await leitura.read()).done;) { partes.push(q.value); baixado += q.value.length; diz({baixando: baixado, total: lista.total}); }
    const b = new Blob(partes), certo = lista.tamanhos[nome];
    if (certo && b.size !== certo) throw new Error('rede: ' + nome + ' incompleto');
    // sem espaço para guardar ainda dá para usar agora
    await cofre?.put(u, new Response(b, {headers: {'Content-Type': 'application/octet-stream'}})).catch(() => {});
    return new Uint8Array(await b.arrayBuffer());
  }
  baixado += lista.tamanhos[nome] || 0;
  return new Uint8Array(await r.arrayBuffer());
}

// abre o Python; no app isso já começa enquanto a página ainda desenha o PDF
const registro = [];
const guarda = s => { registro.push(s.slice(0, 300)); if (registro.length > 60) registro.shift(); };
async function abrirPython() {
  const {loadPyodide} = await import(AQUI + 'pyodide.mjs');
  const py = await loadPyodide({indexURL: AQUI, stdout: guarda, stderr: guarda, packages: ['numpy', 'opencv-python', 'pillow']});
  py.unpackArchive(await pega('leitor.zip'), 'zip', {extractDir: '/app'});
  return py;
}
const aquecido = NO_APP ? abrirPython() : null;
aquecido?.catch(() => {});       // se falhar, quem avisa é o ler()

async function ler(arquivos, leve, umSo) {
  lista = await (await fetch(AQUI + 'lista.json')).json();
  const fios = self.crossOriginIsolated ? Math.min(4, Math.max(1, (navigator.hardwareConcurrency || 2) - 1)) : 1;
  // o WebView do Android não deixa os núcleos dividirem memória: em vez de fios, vários processos, cada um com sua parte da página
  const ramos = leve || umSo || fios > 1 ? 1 : (navigator.hardwareConcurrency || 2) >= 8 ? 3 : (navigator.hardwareConcurrency || 2) >= 4 ? 2 : 1;
  // cada processo tem um grupo de modelos vivo por vez, para caber em celular
  const nomes = [], grupo = n => /segnet/.test(n) ? 1 : /coder|numbers/.test(n) ? 2 : /ocr/i.test(n) ? 3 : 4;
  const pedidos = []; let reservado = false;
  const codigo = await (await fetch(AQUI + 'modelos.js')).text();
  const processo = URL.createObjectURL(new Blob([`const AQUI = ${JSON.stringify(AQUI)};\n${codigo}`], {type: 'text/javascript'}));
  const novoPosto = () => {
    const p = {livre: true, grupo: 0, abertos: new Set(), fila: [], quebrou: null, w: null};
    p.pede = (m, levar) => new Promise((sim, nao) => {
      if (p.quebrou) return nao(p.quebrou);
      if (!p.w) {
        p.w = new Worker(processo, {type: 'module'});
        p.w.onmessage = ({data}) => { const q = p.fila.shift(); data.erro ? q.nao(new Error(data.erro)) : q.sim(data.r); };     // responde na ordem dos pedidos
        p.w.onerror = e => { p.quebrou = new Error('modelos.js: ' + (e.message || 'não abriu')); p.fila.splice(0).forEach(q => q.nao(p.quebrou)); };
      }
      p.fila.push({sim, nao}); p.w.postMessage({...m, fios}, levar);
    });
    return p;
  };
  const postos = Array.from({length: ramos}, novoPosto);
  const atender = async (i, {nome, trabalho, sim, nao}) => {
    let p = postos[i];
    try {
      if (p.grupo && p.grupo !== grupo(nome)) { p.w?.terminate(); p = postos[i] = novoPosto(); p.livre = false; }
      p.grupo = grupo(nome); let r = null;
      if (!p.abertos.has(nome)) { const bytes = await pega(nome); r = await p.pede({op: 'abrir', nome, bytes}, [bytes.buffer]); p.abertos.add(nome); }
      sim(trabalho ? await trabalho(p) : r);
    } catch (e) { nao(e); } finally { postos[i].livre = true; distribuir(); }
  };
  // quem está livre pega primeiro o que já sabe fazer; só troca de modelo quando não há mais nada para ele
  function distribuir() {
    const deixa = (i, q) => !reservado || i || grupo(q.nome) === 3;      // conferir se é de piano não espera na fila
    for (const cabe of [(p, q) => p.abertos.has(q.nome), (p, q) => p.grupo === grupo(q.nome), p => !p.grupo, () => true])
      postos.forEach((p, i) => { if (!p.livre) return; const k = pedidos.findIndex(q => deixa(i, q) && cabe(p, q)); if (k >= 0) { p.livre = false; atender(i, pedidos.splice(k, 1)[0]); } });
  }
  const usar = (nome, trabalho) => new Promise((sim, nao) => { pedidos.push({nome, trabalho, sim, nao}); distribuir(); });
  // baixa tudo antes de começar: se a internet cair, cai no começo e não no meio da música
  if (!NO_APP) for (const n of lista.modelos) if (!(await self.caches?.match(AQUI + n))) await pega(n); else baixado += lista.tamanhos[n];
  self.melodixModelos = {
    tensor: (type, data, dims) => ({type, data, dims, size: data.length}),
    abrir: async caminho => {
      const nome = caminho.split('/').pop(); let i = nomes.findIndex(x => x.nome === nome);
      if (i < 0) { const r = await usar(nome); i = nomes.findIndex(x => x.nome === nome); if (i < 0) i = nomes.push({nome, ...r}) - 1; }
      return i;
    },
    rodar: async (i, ns, valores, saidas) => {
      const {nome} = nomes[i], entradas = {}; ns.forEach((n, k) => { entradas[n] = valores[k]; });
      return usar(nome, p => p.pede({op: 'rodar', nome, entradas, saidas}, [...new Set(valores.map(v => v.data.buffer))].filter(b => b.byteLength)));
    },
    decodificar: (i, contexto, dims, profundidade, cabecas, tamanho, limite, fim) =>
      usar(nomes[i].nome, p => p.pede({op: 'decodificar', nome: nomes[i].nome, pauta: {contexto, dims, profundidade, cabecas, tamanho, limite, fim}}, [contexto.buffer])),
    reservar: sim => { reservado = sim && ramos > 1; if (!sim) distribuir(); },
    varios: async (f, n) => { let k = 0; await Promise.all(Array.from({length: Math.min(ramos, n)}, async () => { while (k < n) await f.callPromising(k++); })); },
    entradas: i => nomes[i].entradas, saidas: i => nomes[i].saidas,
    dados: i => JSON.stringify(lista.dados[nomes[i].nome] || {}),
  };
  diz({progresso: .01, texto: 'Abrindo o leitor'});
  const py = await (aquecido || abrirPython());
  py.FS.mkdir('/entrada');
  const caminhos = [], pdfs = {}; let n = 0;
  for (const a of arquivos) {
    const c = '/entrada/' + a.nome.replace(/[\\/]/g, '_'); caminhos.push(c);
    if (a.paginas) pdfs[c.slice(9)] = {textos: a.textos, origem: a.origem, paginas: a.paginas.map(b => { const p = `/entrada/_${n++}.png`; py.FS.writeFile(p, b); return p; })};
    else py.FS.writeFile(c, a.bytes);
  }
  arquivos = null;
  py.globals.set('_dados', JSON.stringify({caminhos, pdfs, leve, ramos, celular: NO_APP || /Android|iPhone|iPad/i.test(navigator.userAgent)}));
  py.globals.set('_progresso', (f, m) => diz({progresso: f, texto: m}));
  try {
    const r = JSON.parse(await py.runPythonAsync(`
import sys, json
sys.path.insert(0, "/app")
import leitor
_d = json.loads(_dados)
leitor.PDFS.update(_d["pdfs"])
leitor.RAMOS = _d["ramos"]
if _d["leve"]: leitor.economizar()
if _d["celular"]: leitor.ter_pressa()
leitor.ler(_d["caminhos"], _progresso)`));
    if (r.erro) return {erro: r.erro, piano: r.piano};
    return {...r, registro: registro.join('\n'), midi: py.FS.readFile('/tmp/saida.mid'), memoria: Math.round(py._module.HEAPU8.length / 1e6)};
  } catch (e) { e.registro = registro.join('\n'); throw e; }
}

self.onmessage = async ({data}) => {
  try { diz({fim: await ler(data.arquivos, !!data.leve, !!data.umSo)}); }
  catch (e) {
    const s = String(e?.stack || e) + '\n' + (e?.registro || '');
    diz({falha: s.slice(-6000), motivo: /memory|allocat|OOM|bad_alloc|RangeError/i.test(s) ? 'memoria' : /rede:|Failed to fetch|NetworkError|dynamically imported/i.test(s) ? 'rede' : 'outro'});
  }
};
