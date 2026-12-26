package br.melodix.mobile;

import android.app.Activity;
import android.Manifest;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.res.AssetFileDescriptor;
import android.database.Cursor;
import android.graphics.Color;
import android.graphics.Insets;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.OpenableColumns;
import android.util.Base64;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.webkit.JavascriptInterface;
import android.webkit.RenderProcessGoneDetail;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.FrameLayout;
import android.widget.Toast;

import org.json.JSONObject;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.zip.GZIPOutputStream;

/** O Melodix no celular: lê PDF, print ou MIDI, gera o .mid para o valkey-luz (ou .ahk para o PC) e toca a prévia. Tudo dentro do aparelho: não usa a internet, e a única permissão que pergunta é a de avisar quando a música fica pronta. */
public final class Principal extends Activity {
    private static final int ESCOLHER = 1, SALVAR = 2;
    private static final String VALKEY = "br.valkeyluz", CASA = "melodix.local";      // endereço só de dentro do app
    private WebView tela;
    private FrameLayout base;
    private ValueCallback<Uri[]> escolha;
    private boolean carregou, lendo, visivel;
    private Uri pendente;
    private final Map<String, CompletableFuture<byte[]>> respostas = new ConcurrentHashMap<>();
    private final Nucleo nucleo = new Nucleo(this::modelo, Nucleo.fiosBons());
    private final ExecutorService contas = Executors.newFixedThreadPool(4);

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        // o WebView congela a página depois de um minuto fora da tela; lendo uma partitura, ela conta como visível
        tela = new WebView(this) {
            @Override protected void onWindowVisibilityChanged(int v) { super.onWindowVisibilityChanged(lendo ? VISIBLE : v); }
        };
        tela.setBackgroundColor(0xFF0B1A33);
        base = new FrameLayout(this);
        base.setBackgroundColor(0xFF0B1A33);
        base.addView(tela);
        // do Android 15 em diante o app ocupa a tela toda: afasta a página das barras, do recorte da câmera e do teclado
        if (Build.VERSION.SDK_INT >= 35) base.setOnApplyWindowInsetsListener((v, i) -> {
            Insets m = i.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout() | WindowInsets.Type.ime());
            v.setPadding(m.left, m.top, m.right, m.bottom);
            return WindowInsets.CONSUMED;
        });
        setContentView(base);
        tela.getSettings().setJavaScriptEnabled(true);
        tela.getSettings().setDomStorageEnabled(true);      // guarda a última partitura lida
        tela.getSettings().setMediaPlaybackRequiresUserGesture(false);
        tela.addJavascriptInterface(new Ponte(), "MelodixApp");
        tela.setWebViewClient(new WebViewClient() {
            // aqui dentro só abre a página do app; um link que a pessoa tocou vai para o navegador dela
            @Override public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest r) {
                Uri u = r.getUrl();
                if (r.hasGesture() && "https".equals(u.getScheme()) && !CASA.equals(u.getHost())) try {
                    startActivity(new Intent(Intent.ACTION_VIEW, u).addCategory(Intent.CATEGORY_BROWSABLE));
                } catch (RuntimeException e) { avisar("Não achei um navegador neste celular"); }
                return true;
            }
            @Override public WebResourceResponse shouldInterceptRequest(WebView v, WebResourceRequest r) { return peca(r.getUrl()); }
            @Override public void onPageFinished(WebView v, String u) {
                carregou = true;
                v.evaluateJavascript("typeof Motor==='object'&&!!''.replaceAll&&!!document.body.replaceChildren&&!![].at", ok -> {
                    if ("true".equals(ok)) abrirPendente(); else webviewAntigo();
                });
            }
            @Override public boolean onRenderProcessGone(WebView v, RenderProcessGoneDetail d) {    // faltou memória
                carregou = false;
                String s = "Faltou memória para continuar. Feche outros apps e abra o Melodix Mobile de novo.";
                if (lendo) Leitura.parar(Principal.this);
                if (lendo && !visivel) Leitura.avisarFim(Principal.this, "A leitura parou", s); else avisar(s);
                lendo = false;
                finishAndRemoveTask();
                return true;
            }
        });
        tela.setWebChromeClient(new WebChromeClient() {
            @Override public boolean onShowFileChooser(WebView v, ValueCallback<Uri[]> c, FileChooserParams p) {
                if (escolha != null) escolha.onReceiveValue(null);
                escolha = c;
                try {
                    String[] t = p.getAcceptTypes();
                    boolean foto = t != null && t.length > 0 && t[0].startsWith("image/");       // papel de parede: abre direto nas imagens
                    startActivityForResult(new Intent(Intent.ACTION_GET_CONTENT).addCategory(Intent.CATEGORY_OPENABLE).setType(foto ? "image/*" : "*/*")
                            .putExtra(Intent.EXTRA_ALLOW_MULTIPLE, p.getMode() == FileChooserParams.MODE_OPEN_MULTIPLE), ESCOLHER);
                } catch (Exception e) { escolha = null; return false; }
                return true;
            }
        });
        tela.loadUrl("https://" + CASA + "/index.html");
        receber(getIntent());
    }

    @Override protected void onNewIntent(Intent i) { super.onNewIntent(i); receber(i); }
    @Override public void onBackPressed() {
        if (!carregou) { super.onBackPressed(); return; }
        tela.evaluateJavascript("!!(window.melodixVisual&&melodixVisual.voltar())", fechou -> {
            if ("true".equals(fechou) || isDestroyed()) return;
            if (tela.canGoBack()) tela.goBack(); else if (lendo) moveTaskToBack(true); else super.onBackPressed();
        });
    }
    @Override protected void onStart() { super.onStart(); visivel = true; tela.onResume(); }
    @Override protected void onStop() { visivel = false; if (!lendo) tela.onPause(); super.onStop(); }      // lendo uma partitura, continua por trás
    @Override protected void onResume() {
        super.onResume();
        if (carregou) tela.evaluateJavascript("window.melodixEstado&&melodixEstado()", null);
    }
    @Override protected void onDestroy() {
        contas.execute(nucleo::fechar);
        contas.shutdown();
        Leitura.parar(this);
        ((ViewGroup) tela.getParent()).removeView(tela);
        tela.destroy();
        super.onDestroy();
    }

    @Override protected void onActivityResult(int pedido, int r, Intent d) {
        Uri u = r == RESULT_OK && d != null ? d.getData() : null;
        if (pedido == ESCOLHER && escolha != null) {
            escolha.onReceiveValue(r == RESULT_OK ? escolhidos(d) : null);
            escolha = null;
        } else if (pedido == SALVAR && u != null) {
            try (OutputStream s = getContentResolver().openOutputStream(u)) {
                Files.copy(new File(getCacheDir(), "salvar").toPath(), s);
                avisar("Salvo");
            } catch (Exception e) { avisar("Não consegui salvar. Tente outra pasta."); }
        }
    }

    private static Uri[] escolhidos(Intent d) {
        ClipData c = d == null ? null : d.getClipData();
        if (c == null) return d != null && d.getData() != null ? new Uri[]{d.getData()} : null;
        Uri[] us = new Uri[c.getItemCount()];
        for (int i = 0; i < us.length; i++) us[i] = c.getItemAt(i).getUri();
        return us;
    }

    // a página e o leitor de partitura saem de dentro do APK; qualquer outro endereço não existe para o app
    private WebResourceResponse peca(Uri u) {
        String c = u.getPath() == null ? "" : u.getPath().substring(1);
        Map<String, String> cab = new HashMap<>();
        cab.put("Cross-Origin-Opener-Policy", "same-origin");
        cab.put("Cross-Origin-Embedder-Policy", "require-corp");
        if (CASA.equals(u.getHost()) && c.startsWith("_nucleo/"))
            return new WebResourceResponse("application/octet-stream", null, 200, "OK", cab, new Resposta(resposta(c.substring(8)), c.substring(8)));
        if (CASA.equals(u.getHost()) && !c.contains("..")) try {
            String tipo = c.endsWith(".html") ? "text/html" : c.endsWith("js") ? "text/javascript" : c.endsWith(".wasm") ? "application/wasm"
                    : c.endsWith(".json") ? "application/json" : c.endsWith(".webp") ? "image/webp" : "application/octet-stream";
            return new WebResourceResponse(tipo, tipo.startsWith("text") || tipo.endsWith("json") ? "utf-8" : null, 200, "OK", cab, getAssets().open(c));
        } catch (IOException falta) { }
        return new WebResourceResponse("text/plain", "utf-8", 404, "Nao existe", cab, new ByteArrayInputStream(new byte[0]));
    }

    private CompletableFuture<byte[]> resposta(String id) { return respostas.computeIfAbsent(id, k -> new CompletableFuture<>()); }

    /** A resposta do Nucleo como arquivo: quem lê espera a conta terminar. */
    private final class Resposta extends InputStream {
        private final CompletableFuture<byte[]> futuro;
        private final String id;
        private InputStream pronta;
        Resposta(CompletableFuture<byte[]> futuro, String id) { this.futuro = futuro; this.id = id; }
        private InputStream pronta() throws IOException {
            if (pronta == null) try { pronta = new ByteArrayInputStream(futuro.get()); respostas.remove(id); }
            catch (Exception e) { throw new IOException(e); }
            return pronta;
        }
        @Override public int read() throws IOException { return pronta().read(); }
        @Override public int read(byte[] b, int i, int n) throws IOException { return pronta().read(b, i, n); }
        @Override public int available() throws IOException { return pronta().available(); }
    }

    // os modelos ficam sem compressão no APK: são usados direto do arquivo, sem copiar para a memória
    private ByteBuffer modelo(String nome) throws IOException {
        if (!nome.matches("[\\w.-]+\\.onnx")) throw new IOException(nome);
        try (AssetFileDescriptor a = getAssets().openFd("leitor/" + nome); FileInputStream e = a.createInputStream()) {
            return e.getChannel().map(FileChannel.MapMode.READ_ONLY, a.getStartOffset(), a.getLength());
        }
    }

    // "Abrir com Melodix" num PDF, print ou MIDI
    private void receber(Intent i) {
        Uri u = i == null ? null : Intent.ACTION_VIEW.equals(i.getAction()) ? i.getData()
                : Intent.ACTION_SEND.equals(i.getAction()) ? (Uri) i.getParcelableExtra(Intent.EXTRA_STREAM) : null;
        if (u == null || !"content".equals(u.getScheme()) || Entrega.ENDERECO.equals(u.getAuthority())) return;
        pendente = u;
        abrirPendente();
    }

    private void abrirPendente() {
        if (!carregou || pendente == null) return;
        Uri u = pendente;
        pendente = null;
        String nome = "musica.mid";
        try (Cursor c = getContentResolver().query(u, new String[]{OpenableColumns.DISPLAY_NAME}, null, null, null)) {
            if (c != null && c.moveToFirst() && c.getString(0) != null) nome = c.getString(0);
        } catch (Exception ignorado) { }
        try (InputStream e = getContentResolver().openInputStream(u)) {
            ByteArrayOutputStream s = new ByteArrayOutputStream();
            byte[] b = new byte[16384];
            for (int n; (n = e.read(b)) > 0 && s.size() < 40_000_000; ) s.write(b, 0, n);
            tela.evaluateJavascript("melodixAbrir(" + JSONObject.quote(nome) + ",\"" + Base64.encodeToString(s.toByteArray(), Base64.NO_WRAP) + "\")", null);
        } catch (Exception e) { avisar("Não consegui abrir esse arquivo"); }
    }

    private void avisar(String s) { Toast.makeText(this, s, Toast.LENGTH_LONG).show(); }

    private static String nomeDeArquivo(String s) {
        String fim = s.endsWith(".ahk") ? ".ahk" : ".mid";
        s = s.replaceAll("\\.(ahk|mid)$", "").replaceAll("[\\\\/:*?\"<>|\\p{Cntrl}]", "_").trim();
        return (s.isEmpty() || s.startsWith(".") ? "musica" + s : s.length() > 80 ? s.substring(0, 80) : s) + fim;
    }

    private final class Ponte {
        @JavascriptInterface public void salvar(String nome, String b64) {
            runOnUiThread(() -> {
                try {
                    Files.write(new File(getCacheDir(), "salvar").toPath(), Base64.decode(b64, Base64.DEFAULT));
                    startActivityForResult(new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                            .setType("application/octet-stream").putExtra(Intent.EXTRA_TITLE, nomeDeArquivo(nome)), SALVAR);
                } catch (Exception e) { avisar("Não consegui salvar neste celular"); }
            });
        }
        @JavascriptInterface public void compartilhar(String nome, String b64) {
            runOnUiThread(() -> enviar(nome, b64, null));
        }
        @JavascriptInterface public void valkey(String nome, String b64) {
            runOnUiThread(() -> enviar(nome, b64, VALKEY));
        }
        /** Deixa a música no histórico do valkey-luz sem abrir nada. Sem ele instalado, ou com um antigo, só não guarda. */
        @JavascriptInterface public void historico(String id, String titulo, String notas) {
            try { contas.execute(() -> {
                boolean foi = false;
                try {
                    ByteArrayOutputStream s = new ByteArrayOutputStream();
                    try (GZIPOutputStream z = new GZIPOutputStream(s)) { z.write(notas.getBytes(StandardCharsets.UTF_8)); }
                    Bundle b = new Bundle();
                    b.putString("titulo", titulo);
                    b.putByteArray("notas", s.toByteArray());
                    if (s.size() < 700_000) {               // o Android recusa recados perto de 1 MB
                        Bundle r = getContentResolver().call(Uri.parse("content://br.valkeyluz.entrada"), "guardar", id, b);
                        foi = r != null && r.getBoolean("ok");
                    }
                } catch (IOException | RuntimeException semValkey) { }
                final boolean ok = foi;
                runOnUiThread(() -> { if (carregou && !isDestroyed()) tela.evaluateJavascript("window.melodixGuardou&&melodixGuardou(" + JSONObject.quote(id) + "," + ok + ")", null); });
            }); } catch (RejectedExecutionException fechando) { }
        }
        @JavascriptInterface public boolean temValkey() { return getPackageManager().getLaunchIntentForPackage(VALKEY) != null; }
        @JavascriptInterface public void lendo(boolean sim) {
            runOnUiThread(() -> {
                if (lendo == sim) return;
                lendo = sim;
                if (!sim) { contas.execute(() -> { nucleo.fechar(); respostas.values().removeIf(CompletableFuture::isDone); });Leitura.parar(Principal.this); if (!visivel) { tela.dispatchWindowVisibilityChanged(View.GONE); tela.onPause(); } return; }
                if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED)
                    requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 0);
                Leitura.comecar(Principal.this);
            });
        }
        @JavascriptInterface public void nucleo(String id, String b64) {
            contas.execute(() -> resposta(id).complete(nucleo.atender(Base64.decode(b64, Base64.DEFAULT))));
        }
        @JavascriptInterface public void andamento(String texto, int parte) { runOnUiThread(() -> { if (lendo) Leitura.andamento(Principal.this, texto, parte); }); }
        @JavascriptInterface public void terminou(String titulo) {        // só avisa quem saiu da tela
            runOnUiThread(() -> {
                if (visivel) return;
                if (titulo.isEmpty()) Leitura.avisarFim(Principal.this, "Não deu para ler a partitura", "Toque para ver o motivo.");
                else Leitura.avisarFim(Principal.this, "Música pronta", titulo + ". Toque para abrir.");
            });
        }
        @JavascriptInterface public void cor(String hex, boolean claro) {       // as barras do celular acompanham a cor escolhida
            if (!hex.matches("#[0-9a-fA-F]{6}")) return;
            int c = Color.parseColor(hex);
            runOnUiThread(() -> {
                base.setBackgroundColor(c);
                tela.setBackgroundColor(c);
                getWindow().setStatusBarColor(c);
                getWindow().setNavigationBarColor(c);
                base.setSystemUiVisibility(claro ? View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR : 0);
            });
        }
        @JavascriptInterface public void acesa(boolean sim) {       // a tela não apaga durante a prévia
            runOnUiThread(() -> {
                if (sim) getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
                else getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
            });
        }
    }

    private void enviar(String nome, String b64, String app) {
        try {
            Uri u = Entrega.guardar(this, nomeDeArquivo(nome), Base64.decode(b64, Base64.DEFAULT));
            Intent i = new Intent(Intent.ACTION_SEND).setType("audio/midi")
                    .putExtra(Intent.EXTRA_STREAM, u).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            i.setClipData(ClipData.newRawUri("", u));
            startActivity(app == null ? Intent.createChooser(i, "Enviar a música") : i.setPackage(app));
        } catch (IOException | RuntimeException e) { avisar("Não consegui enviar o arquivo"); }
    }

    private void webviewAntigo() {
        new AlertDialog.Builder(this).setTitle("Falta uma atualização")
                .setMessage("O Melodix Mobile usa o \"Android System WebView\" para mostrar esta tela, e o deste celular está antigo. Atualize pela Play Store e abra o app de novo.")
                .setPositiveButton("Abrir Play Store", (d, w) -> {
                    try { startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=com.google.android.webview"))); }
                    catch (Exception e) { avisar("Abra a Play Store e procure Android System WebView"); }
                }).setNegativeButton("Fechar", null).show();
    }
}
