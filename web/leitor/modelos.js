// Roda um grupo de modelos. Fica separado do leitor.js porque a memória do ONNX só volta para o aparelho quando o worker fecha.
// AQUI (a pasta das peças) vem do leitor.js, que entrega este código pronto: no app Android um worker não abre outro pelo endereço
const sessoes = new Map();
let ort = null;
// lê uma pauta nota a nota, igual ao ScoreDecoder.generate do HOMR: fica aqui para não trocar mensagem a cada nota
async function decodificar(s, {contexto, dims, profundidade, cabecas, tamanho, limite, fim}) {
  const n = 4 * profundidade, um = v => new ort.Tensor('int64', BigInt64Array.of(BigInt(v)), [1, 1]), ultimo = t => {
    const c = t.dims[t.dims.length - 1], d = t.data, i0 = d.length - c; let m = i0;
    for (let i = i0; i < d.length; i++) if (d[i] > d[m]) m = i;
    return m - i0;
  };
  const NOMES = ['out_rhythms', 'out_pitchs', 'out_lifts', 'out_positions', 'out_articulations', 'out_slurs'], saidas = [...NOMES, 'attention', ...Array.from({length: n}, (_, i) => 'cache_out' + i)];
  let cache = Array.from({length: n}, () => new ort.Tensor('float32', new Float32Array(0), [1, cabecas, 0, tamanho]));
  let [ritmo, altura, sinal, artic, ligadura] = [1, 0, 0, 0, 0]; const lidos = [], atencao = []; let formato = null;
  const inteiro = new ort.Tensor('float32', contexto, dims), curto = new ort.Tensor('float32', contexto.slice(0, dims[2]), [dims[0], 1, dims[2]]);
  for (let passo = 0; passo < limite; passo++) {
    const f = {rhythms: um(ritmo), pitchs: um(altura), lifts: um(sinal), articulations: um(artic), slurs: um(ligadura), context: passo ? curto : inteiro,
      cache_len: new ort.Tensor('int64', BigInt64Array.of(BigInt(passo)), [1])};
    cache.forEach((c, i) => { f['cache_in' + i] = c; });
    const r = await s.run(f, saidas), [a, b, c, d, e, g] = NOMES.map(x => ultimo(r[x]));
    cache = saidas.slice(7).map(x => r[x]);
    if (a === fim) break;
    [ritmo, altura, sinal, artic, ligadura] = [a, b, c, e, g];
    lidos.push(a, b, c, d, e, g); atencao.push(...r.attention.data); formato = [...r.attention.dims];
  }
  return {lidos, atencao: Float32Array.from(atencao), formato};
}
async function atender({op, nome, bytes, fios, entradas, saidas, pauta}) {
  if (!ort) {
    ort = await import(AQUI + 'ort.wasm.min.mjs');
    Object.assign(ort.env.wasm, {wasmPaths: AQUI, numThreads: fios}); ort.env.logLevel = 'error';
  }
  if (op === 'abrir') {
    const s = await ort.InferenceSession.create(bytes, {executionProviders: ['wasm']}); sessoes.set(nome, s);
    return [{entradas: s.inputNames, saidas: s.outputNames}, []];
  }
  const s = sessoes.get(nome), f = {};
  if (op === 'decodificar') return [await decodificar(s, pauta), []];
  for (const [n, t] of Object.entries(entradas)) f[n] = new ort.Tensor(t.type, t.data, t.dims);
  const r = await s.run(f, saidas), lista = saidas.map(n => ({type: r[n].type, data: r[n].data, dims: [...r[n].dims], size: r[n].size}));
  return [lista, lista.map(t => t.data.buffer).filter(b => b.byteLength)];
}
let fila = Promise.resolve();
self.onmessage = ({data}) => { fila = fila.then(() => atender(data)).then(([r, levar]) => self.postMessage({r}, levar), e => self.postMessage({erro: String(e?.stack || e)})); };
