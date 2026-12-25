package br.melodix.mobile;

import ai.onnxruntime.OnnxJavaType;
import ai.onnxruntime.OnnxTensor;
import ai.onnxruntime.OnnxValue;
import ai.onnxruntime.OrtEnvironment;
import ai.onnxruntime.OrtException;
import ai.onnxruntime.OrtSession;
import ai.onnxruntime.TensorInfo;

import android.util.Log;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;
import java.nio.LongBuffer;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.locks.ReentrantReadWriteLock;

/** Roda os modelos com o ONNX Runtime do próprio Android, em vários núcleos (o WebView só deixa usar um). As contas são as do modelos.js.
 *  Pedido e resposta: [tamanho do cabeçalho][cabeçalho JSON][números crus, na ordem do cabeçalho]. */
final class Nucleo {
    interface Pecas { ByteBuffer abrir(String nome) throws IOException; }
    private static final String[] NOTA = {"out_rhythms", "out_pitchs", "out_lifts", "out_positions", "out_articulations", "out_slurs"};
    private final Pecas pecas;
    private final int fios;
    private final Map<String, OrtSession> sessoes = new ConcurrentHashMap<>();
    private final ReentrantReadWriteLock uso = new ReentrantReadWriteLock();      // várias contas ao mesmo tempo; fechar tudo espera as que já começaram
    private final OrtEnvironment[] ambiente = new OrtEnvironment[1];
    private OrtEnvironment ort;

    Nucleo(Pecas pecas, int fios) { this.pecas = pecas; this.fios = fios; }

    /** Os núcleos mais fortes fazem quase tudo; usar todos deixaria o resto do celular travado. */
    static int fiosBons() { return Math.max(1, Math.min(6, Runtime.getRuntime().availableProcessors() - 2)); }

    byte[] atender(byte[] pedido) {
        long t0 = System.nanoTime();
        String feito = "";
        try {
            ByteBuffer b = ByteBuffer.wrap(pedido).order(ByteOrder.LITTLE_ENDIAN);
            byte[] c = new byte[b.getInt()];
            b.get(c);
            JSONObject o = new JSONObject(new String(c, StandardCharsets.UTF_8));
            feito = o.getString("op") + " " + o.optString("nome");
            synchronized (ambiente) { if (ort == null) ort = OrtEnvironment.getEnvironment(); }
            if (o.getString("op").equals("fechar") && !o.has("nomes")) { fechar(); return pacote(new JSONObject(), Collections.emptyList()); }
            uso.readLock().lock();
            try { switch (o.getString("op")) {
                case "abrir": return abrir(o.getString("nome"));
                case "fechar":       // só os que ninguém mais usa: quem garante é o leitor.js
                    JSONArray n = o.getJSONArray("nomes");
                    for (int i = 0; i < n.length(); i++) for (String parte : new String[]{"", "cruz_"}) { OrtSession s = sessoes.remove(parte + n.getString(i)); if (s != null) s.close(); }
                    return pacote(new JSONObject(), Collections.emptyList());
                case "decodificar": return decodificar(sessoes.get(o.getString("nome")), sessoes.get("cruz_" + o.getString("nome")), o.getJSONObject("pauta"), b);
                default: return rodar(sessoes.get(o.getString("nome")), o, b);
            } } finally { uso.readLock().unlock(); }
        } catch (Throwable e) {        // sem memória ou sem a biblioteca: o leitor segue pelo caminho antigo
            try { return pacote(new JSONObject().put("erro", String.valueOf(e)), Collections.emptyList()); }
            catch (Exception impossivel) { throw new IllegalStateException(impossivel); }
        } finally { Log.d("melodix", feito + " " + (System.nanoTime() - t0) / 1_000_000 + " ms"); }
    }

    void fechar() {
        uso.writeLock().lock();
        try {
            for (OrtSession s : sessoes.values()) try { s.close(); } catch (OrtException ignorado) { }
            sessoes.clear();
        } finally { uso.writeLock().unlock(); }
    }

    private synchronized byte[] abrir(String nome) throws Exception {
        if (nome.startsWith("decoder")) abrir("cruz_" + nome);
        OrtSession s = sessoes.get(nome);
        if (s == null) try (OrtSession.SessionOptions op = new OrtSession.SessionOptions()) {
            op.setIntraOpNumThreads(nome.startsWith("decoder") ? 1 : fios);      // nota a nota as contas são pequenas: medido no A05, rende mais ler duas pautas juntas do que dividir uma
            if (nome.startsWith("decoder")) op.addConfigEntry("session.intra_op.allow_spinning", "0");
            s = ort.createSession(pecas.abrir(nome), op);
            sessoes.put(nome, s);
        }
        return pacote(new JSONObject().put("entradas", new JSONArray(s.getInputNames())).put("saidas", new JSONArray(s.getOutputNames())), Collections.emptyList());
    }

    private byte[] rodar(OrtSession s, JSONObject o, ByteBuffer b) throws Exception {
        Map<String, OnnxTensor> entradas = new HashMap<>();
        Set<String> saidas = new LinkedHashSet<>();
        JSONArray e = o.getJSONArray("entradas"), n = o.getJSONArray("saidas");
        for (int i = 0; i < n.length(); i++) saidas.add(n.getString(i));
        try {
            for (int i = 0; i < e.length(); i++) {
                JSONObject t = e.getJSONObject(i);
                entradas.put(t.getString("nome"), tensor(t.getString("type"), formato(t.getJSONArray("dims")), direto(b, t.getInt("bytes"))));
            }
            try (OrtSession.Result r = s.run(entradas, saidas)) {
                JSONArray lista = new JSONArray();
                List<ByteBuffer> dados = new ArrayList<>();
                for (int i = 0; i < n.length(); i++) {
                    OnnxTensor t = tensorDe(r, n.getString(i));
                    if (o.optBoolean("classes")) {
                        long[] f = t.getInfo().getShape();
                        dados.add(ByteBuffer.wrap(classes(t.getFloatBuffer(), f)));
                        lista.put(new JSONObject().put("type", "uint8").put("dims", new JSONArray(new long[]{f[0], f[2], f[3]})).put("bytes", f[0] * f[2] * f[3]));
                        continue;
                    }
                    ByteBuffer d = t.getByteBuffer();
                    dados.add(d);
                    lista.put(new JSONObject().put("type", tipo(t.getInfo().type)).put("dims", new JSONArray(t.getInfo().getShape())).put("bytes", d.remaining()));
                }
                return pacote(new JSONObject().put("lista", lista), dados);
            }
        } finally { for (OnnxTensor t : entradas.values()) t.close(); }
    }

    /** Lê uma pauta nota a nota, igual ao ScoreDecoder.generate do HOMR. A imagem entra uma vez só (cruz_*.onnx): 1280 linhas e mais uma,
     *  que o modelo original copiaria de novo a cada nota; "repete" diz quantas vezes ela já vale (web/compilar/decodificador.py). */
    private byte[] decodificar(OrtSession s, OrtSession olhar, JSONObject p, ByteBuffer b) throws Exception {
        int n = 4 * p.getInt("profundidade"), limite = p.getInt("limite"), fim = p.getInt("fim");
        long[] dims = formato(p.getJSONArray("dims"));
        ByteBuffer contexto = direto(b, (int) (dims[0] * dims[1] * dims[2] * 4));
        Set<String> saidas = new LinkedHashSet<>();
        Collections.addAll(saidas, NOTA);
        saidas.add("attention");
        for (int i = 0; i < n; i++) if (i % 4 < 2) saidas.add("cache_out" + i);
        ByteArrayOutputStream lidos = new ByteArrayOutputStream(), atencao = new ByteArrayOutputStream();
        long[] forma = {0};
        long ritmo = 1, altura = 0, sinal = 0, artic = 0, ligadura = 0;
        OrtSession.Result antes = null;
        int linhas = (int) dims[1], cabecas = p.getInt("cabecas"), tamanho = p.getInt("tamanho");
        Map<String, OnnxTensor> fixos = new HashMap<>();
        FloatBuffer repete = ByteBuffer.allocateDirect((linhas + 1) * 4).order(ByteOrder.nativeOrder()).asFloatBuffer();
        try (OnnxTensor inteiro = tensor("float32", dims, contexto.duplicate().order(ByteOrder.nativeOrder()));
             OnnxTensor curto = tensor("float32", new long[]{dims[0], 1, dims[2]}, (ByteBuffer) contexto.duplicate().order(ByteOrder.nativeOrder()).limit((int) dims[2] * 4));
             OnnxTensor vazio = OnnxTensor.createTensor(ort, ByteBuffer.allocateDirect(0).order(ByteOrder.nativeOrder()).asFloatBuffer(), new long[]{1, cabecas, 0, tamanho})) {
            try (OrtSession.Result todas = olhar.run(Collections.singletonMap("context", inteiro)); OrtSession.Result uma = olhar.run(Collections.singletonMap("context", curto))) {
                for (String k : olhar.getOutputNames()) {
                    ByteBuffer t = tensorDe(todas, k).getByteBuffer(), u = tensorDe(uma, k).getByteBuffer(), d = ByteBuffer.allocateDirect(cabecas * (linhas + 1) * tamanho * 4).order(ByteOrder.nativeOrder());
                    for (int h = 0; h < cabecas; h++) { d.put(parte(t, h * linhas * tamanho * 4, linhas * tamanho * 4)); d.put(parte(u, h * tamanho * 4, tamanho * 4)); }
                    d.flip();
                    fixos.put(k, OnnxTensor.createTensor(ort, d.asFloatBuffer(), new long[]{1, cabecas, linhas + 1, tamanho}));
                }
            }
            for (int passo = 0; passo < limite; passo++) {
                repete.put(linhas, passo == 0 ? -1e9f : (float) Math.log(passo));
                Map<String, OnnxTensor> f = new HashMap<>(fixos);
                List<OnnxTensor> meus = new ArrayList<>();
                String[] nomes = {"rhythms", "pitchs", "lifts", "articulations", "slurs"};
                long[] valores = {ritmo, altura, sinal, artic, ligadura};
                for (int i = 0; i < 5; i++) { OnnxTensor t = OnnxTensor.createTensor(ort, LongBuffer.wrap(new long[]{valores[i]}), new long[]{1, 1}); meus.add(t); f.put(nomes[i], t); }
                OnnxTensor quanto = OnnxTensor.createTensor(ort, LongBuffer.wrap(new long[]{passo}), new long[]{1});
                meus.add(quanto);
                f.put("cache_len", quanto);
                OnnxTensor vezes = OnnxTensor.createTensor(ort, repete.duplicate(), new long[]{1, 1, 1, linhas + 1});
                meus.add(vezes);
                f.put("repete", vezes);
                for (int i = 0; i < n; i++) if (i % 4 < 2) f.put("cache_in" + i, antes == null ? vazio : tensorDe(antes, "cache_out" + i));
                OrtSession.Result r;
                try { r = s.run(f, saidas); } finally { for (OnnxTensor t : meus) t.close(); }
                if (antes != null) antes.close();
                antes = r;
                int[] v = new int[6];
                for (int i = 0; i < 6; i++) v[i] = maior(tensorDe(r, NOTA[i]));
                if (v[0] == fim) break;
                ritmo = v[0]; altura = v[1]; sinal = v[2]; artic = v[4]; ligadura = v[5];
                ByteBuffer q = ByteBuffer.allocate(24).order(ByteOrder.LITTLE_ENDIAN);
                for (int x : v) q.putInt(x);
                lidos.write(q.array());
                OnnxTensor a = tensorDe(r, "attention");
                forma = a.getInfo().getShape();
                atencao.write(bytes(a.getByteBuffer()));
            }
        } finally { if (antes != null) antes.close(); for (OnnxTensor t : fixos.values()) t.close(); }
        List<ByteBuffer> dados = new ArrayList<>();
        dados.add(ByteBuffer.wrap(lidos.toByteArray()));
        dados.add(ByteBuffer.wrap(atencao.toByteArray()));
        return pacote(new JSONObject().put("formato", new JSONArray(forma)).put("lidos", lidos.size()).put("atencao", atencao.size()), dados);
    }

    /** Para cada ponto, qual camada tem o maior valor (o argmax do segnet.py; no empate fica a primeira). */
    private static byte[] classes(FloatBuffer b, long[] f) {
        float[] v = new float[b.remaining()];
        b.get(v);
        int camadas = (int) f[1], area = (int) (f[2] * f[3]), total = (int) f[0];
        byte[] c = new byte[total * area];
        for (int k = 0; k < total; k++) for (int p = 0, i0 = k * camadas * area; p < area; p++) {
            int m = 0;
            float maior = v[i0 + p];
            for (int a = 1, i = i0 + p + area; a < camadas; a++, i += area) if (v[i] > maior) { maior = v[i]; m = a; }
            c[k * area + p] = (byte) m;
        }
        return c;
    }

    private static int maior(OnnxTensor t) {      // o maior da última linha; no empate fica o primeiro
        FloatBuffer f = t.getFloatBuffer();
        long[] d = t.getInfo().getShape();
        int c = (int) d[d.length - 1], i0 = f.remaining() - c, m = i0;
        for (int i = i0; i < i0 + c; i++) if (f.get(i) > f.get(m)) m = i;
        return m - i0;
    }

    private static OnnxTensor tensorDe(OrtSession.Result r, String nome) {
        OnnxValue v = r.get(nome).orElseThrow(() -> new IllegalStateException("falta " + nome));
        return (OnnxTensor) v;
    }

    private OnnxTensor tensor(String tipo, long[] dims, ByteBuffer d) throws OrtException {
        switch (tipo) {
            case "float32": return OnnxTensor.createTensor(ort, d.asFloatBuffer(), dims);
            case "pontos":
                FloatBuffer f = ByteBuffer.allocateDirect(d.remaining() * 4).order(ByteOrder.nativeOrder()).asFloatBuffer();
                while (d.hasRemaining()) f.put(d.get() & 255);
                f.flip();
                return OnnxTensor.createTensor(ort, f, dims);
            case "int64": return OnnxTensor.createTensor(ort, d.asLongBuffer(), dims);
            case "int32": return OnnxTensor.createTensor(ort, d.asIntBuffer(), dims);
            case "uint8": return OnnxTensor.createTensor(ort, d, dims, OnnxJavaType.UINT8);
            default: throw new IllegalArgumentException(tipo);
        }
    }

    private static String tipo(OnnxJavaType t) {
        switch (t) {
            case FLOAT: return "float32";
            case INT64: return "int64";
            case INT32: return "int32";
            case UINT8: return "uint8";
            case BOOL: return "bool";
            default: throw new IllegalArgumentException(String.valueOf(t));
        }
    }

    private static long[] formato(JSONArray a) throws JSONException {
        long[] d = new long[a.length()];
        for (int i = 0; i < d.length; i++) d[i] = a.getLong(i);
        return d;
    }

    private static ByteBuffer direto(ByteBuffer b, int bytes) {
        ByteBuffer parte = b.duplicate(), d = ByteBuffer.allocateDirect(bytes).order(ByteOrder.nativeOrder());
        parte.limit(parte.position() + bytes);
        d.put(parte).flip();
        b.position(b.position() + bytes);
        return d;
    }

    private static ByteBuffer parte(ByteBuffer b, int inicio, int bytes) { ByteBuffer v = b.duplicate(); v.position(inicio).limit(inicio + bytes); return v; }

    private static byte[] bytes(ByteBuffer b) { byte[] v = new byte[b.remaining()]; b.duplicate().get(v); return v; }

    private static byte[] pacote(JSONObject cabecalho, List<ByteBuffer> dados) {
        byte[] c = cabecalho.toString().getBytes(StandardCharsets.UTF_8);
        int total = 4 + c.length;
        for (ByteBuffer d : dados) total += d.remaining();
        ByteBuffer b = ByteBuffer.allocate(total).order(ByteOrder.LITTLE_ENDIAN).putInt(c.length).put(c);
        for (ByteBuffer d : dados) b.put(d.duplicate());
        return b.array();
    }
}
