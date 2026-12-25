package br.melodix.mobile;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.Intent;
import android.database.Cursor;
import android.graphics.Insets;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.OpenableColumns;
import android.util.Base64;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.webkit.JavascriptInterface;
import android.webkit.RenderProcessGoneDetail;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.FrameLayout;
import android.widget.Toast;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

/** O Melodix no celular: converte MIDI em .ahk e toca a prévia. Não pede nenhuma permissão e não usa a internet. */
public final class Principal extends Activity {
    private static final int ESCOLHER = 1, SALVAR = 2;
    private static final String VALKEY = "br.valkeyluz";
    private WebView tela;
    private ValueCallback<Uri[]> escolha;
    private boolean carregou;
    private Uri pendente;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        tela = new WebView(this);
        tela.setBackgroundColor(0xFF1A1130);
        FrameLayout base = new FrameLayout(this);
        base.setBackgroundColor(0xFF1A1130);
        base.addView(tela);
        // do Android 15 em diante o app ocupa a tela toda: afasta a página das barras, do recorte da câmera e do teclado
        if (Build.VERSION.SDK_INT >= 35) base.setOnApplyWindowInsetsListener((v, i) -> {
            Insets m = i.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout() | WindowInsets.Type.ime());
            v.setPadding(m.left, m.top, m.right, m.bottom);
            return WindowInsets.CONSUMED;
        });
        setContentView(base);
        tela.getSettings().setJavaScriptEnabled(true);
        tela.getSettings().setMediaPlaybackRequiresUserGesture(false);
        tela.addJavascriptInterface(new Ponte(), "MelodixApp");
        tela.setWebViewClient(new WebViewClient() {
            @Override public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest r) { return true; }   // só a página do app
            @Override public void onPageFinished(WebView v, String u) {
                carregou = true;
                v.evaluateJavascript("typeof Motor==='object'&&!!''.replaceAll&&!!document.body.replaceChildren&&!![].at", ok -> {
                    if ("true".equals(ok)) abrirPendente(); else webviewAntigo();
                });
            }
            @Override public boolean onRenderProcessGone(WebView v, RenderProcessGoneDetail d) {    // faltou memória
                carregou = false;
                finishAndRemoveTask();
                return true;
            }
        });
        tela.setWebChromeClient(new WebChromeClient() {
            @Override public boolean onShowFileChooser(WebView v, ValueCallback<Uri[]> c, FileChooserParams p) {
                if (escolha != null) escolha.onReceiveValue(null);
                escolha = c;
                try {
                    startActivityForResult(new Intent(Intent.ACTION_GET_CONTENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"), ESCOLHER);
                } catch (Exception e) { escolha = null; return false; }
                return true;
            }
        });
        tela.loadUrl("file:///android_asset/index.html");
        receber(getIntent());
    }

    @Override protected void onNewIntent(Intent i) { super.onNewIntent(i); receber(i); }
    @Override public void onBackPressed() { if (tela.canGoBack()) tela.goBack(); else super.onBackPressed(); }
    @Override protected void onStart() { super.onStart(); tela.onResume(); }
    @Override protected void onStop() { tela.onPause(); super.onStop(); }
    @Override protected void onResume() {
        super.onResume();
        if (carregou) tela.evaluateJavascript("window.melodixEstado&&melodixEstado()", null);
    }
    @Override protected void onDestroy() {
        ((ViewGroup) tela.getParent()).removeView(tela);
        tela.destroy();
        super.onDestroy();
    }

    @Override protected void onActivityResult(int pedido, int r, Intent d) {
        Uri u = r == RESULT_OK && d != null ? d.getData() : null;
        if (pedido == ESCOLHER && escolha != null) {
            escolha.onReceiveValue(u != null ? new Uri[]{u} : null);
            escolha = null;
        } else if (pedido == SALVAR && u != null) {
            try (OutputStream s = getContentResolver().openOutputStream(u)) {
                Files.copy(new File(getCacheDir(), "salvar.ahk").toPath(), s);
                avisar("Salvo");
            } catch (Exception e) { avisar("Não consegui salvar. Tente outra pasta."); }
        }
    }

    // "Abrir com Melodix" num MIDI baixado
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
            for (int n; (n = e.read(b)) > 0 && s.size() < 20_000_000; ) s.write(b, 0, n);
            tela.evaluateJavascript("melodixAbrir(" + JSONObject.quote(nome) + ",\"" + Base64.encodeToString(s.toByteArray(), Base64.NO_WRAP) + "\")", null);
        } catch (Exception e) { avisar("Não consegui abrir esse arquivo"); }
    }

    private void avisar(String s) { Toast.makeText(this, s, Toast.LENGTH_LONG).show(); }

    private static String nomeDeArquivo(String s) {
        s = s.replaceAll("[\\\\/:*?\"<>|\\p{Cntrl}]", "_").trim();
        return (s.isEmpty() ? "musica" : s.length() > 80 ? s.substring(0, 80) : s) + ".ahk";
    }

    private final class Ponte {
        @JavascriptInterface public void salvar(String titulo, String ahk) {
            runOnUiThread(() -> {
                try {
                    Files.write(new File(getCacheDir(), "salvar.ahk").toPath(), ahk.getBytes(StandardCharsets.UTF_8));
                    startActivityForResult(new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                            .setType("application/octet-stream").putExtra(Intent.EXTRA_TITLE, nomeDeArquivo(titulo)), SALVAR);
                } catch (Exception e) { avisar("Não consegui salvar neste celular"); }
            });
        }
        @JavascriptInterface public void compartilhar(String titulo, String ahk) {
            runOnUiThread(() -> enviar(titulo, ahk, null));
        }
        @JavascriptInterface public void valkey(String titulo, String ahk) {
            runOnUiThread(() -> enviar(titulo, ahk, VALKEY));
        }
        @JavascriptInterface public boolean temValkey() { return getPackageManager().getLaunchIntentForPackage(VALKEY) != null; }
        @JavascriptInterface public void acesa(boolean sim) {       // a tela não apaga durante a prévia
            runOnUiThread(() -> {
                if (sim) getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
                else getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
            });
        }
    }

    private void enviar(String titulo, String ahk, String app) {
        try {
            Uri u = Entrega.guardar(this, nomeDeArquivo(titulo), ahk.getBytes(StandardCharsets.UTF_8));
            Intent i = new Intent(Intent.ACTION_SEND).setType(app == null ? "application/octet-stream" : "audio/midi")
                    .putExtra(Intent.EXTRA_STREAM, u).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            i.setClipData(ClipData.newRawUri("", u));
            startActivity(app == null ? Intent.createChooser(i, "Enviar o .ahk") : i.setPackage(app));
        } catch (IOException | RuntimeException e) { avisar("Não consegui enviar o arquivo"); }
    }

    private void webviewAntigo() {
        new AlertDialog.Builder(this).setTitle("Falta uma atualização")
                .setMessage("O Melodix usa o \"Android System WebView\" para mostrar esta tela, e o deste celular está antigo. Atualize pela Play Store e abra o app de novo.")
                .setPositiveButton("Abrir Play Store", (d, w) -> {
                    try { startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=com.google.android.webview"))); }
                    catch (Exception e) { avisar("Abra a Play Store e procure Android System WebView"); }
                }).setNegativeButton("Fechar", null).show();
    }
}
