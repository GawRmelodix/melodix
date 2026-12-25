package br.valkeyluz;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Intent;
import android.database.Cursor;
import android.graphics.Insets;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.OpenableColumns;
import android.provider.Settings;
import android.util.Base64;
import android.view.ViewGroup;
import android.view.WindowInsets;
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
import java.io.InputStream;

/** O Melodix dentro do app (sem internet) e o botão que manda a música para a barra do jogo. */
public final class Principal extends Activity {
    private static final String[] JOGOS = {"com.roblox.client", "com.roblox.client.vnggames"};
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
        tela.addJavascriptInterface(new Ponte(), "Valkey");
        tela.setWebViewClient(new WebViewClient() {
            @Override public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest r) { return true; }   // só a página do app
            @Override public void onPageFinished(WebView v, String u) {
                carregou = true;
                v.evaluateJavascript("typeof Motor==='object'&&!!''.replaceAll&&!!document.body.replaceChildren&&!![].at", ok -> {
                    if ("true".equals(ok)) abrirPendente(); else webviewAntigo();
                });
            }
            // faltou memória para a página: fecha só ela. Sem isto o Android derrubaria também a barra que está tocando
            @Override public boolean onRenderProcessGone(WebView v, RenderProcessGoneDetail d) {
                Musica.anotar(Principal.this, "pagina fechada por falta de memoria");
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
                    startActivityForResult(new Intent(Intent.ACTION_GET_CONTENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"), 1);
                } catch (Exception e) { escolha = null; return false; }
                return true;
            }
        });
        tela.loadUrl("file:///android_asset/index.html");
        receber(getIntent());
    }

    @Override protected void onNewIntent(Intent i) { super.onNewIntent(i); receber(i); }

    @Override protected void onActivityResult(int pedido, int r, Intent d) {
        if (pedido != 1 || escolha == null) return;
        escolha.onReceiveValue(r == RESULT_OK && d != null && d.getData() != null ? new Uri[]{d.getData()} : null);
        escolha = null;
    }

    @Override public void onBackPressed() { if (tela.canGoBack()) tela.goBack(); else super.onBackPressed(); }
    @Override protected void onStart() { super.onStart(); tela.onResume(); }
    @Override protected void onStop() { tela.onPause(); super.onStop(); }      // não gasta processador atrás do jogo
    @Override protected void onResume() {
        super.onResume();
        if (carregou) tela.evaluateJavascript("window.valkeyEstado&&valkeyEstado()", null);
    }
    @Override protected void onDestroy() {
        ((ViewGroup) tela.getParent()).removeView(tela);
        tela.destroy();
        super.onDestroy();
    }

    private void webviewAntigo() {
        new AlertDialog.Builder(this).setTitle("Falta uma atualização")
                .setMessage("O valkey-luz usa o \"Android System WebView\" para mostrar esta tela, e o deste celular está antigo. Atualize pela Play Store e abra o app de novo.")
                .setPositiveButton("Abrir Play Store", (d, w) -> {
                    try { startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=com.google.android.webview"))); }
                    catch (Exception e) { Toast.makeText(this, "Abra a Play Store e procure Android System WebView", Toast.LENGTH_LONG).show(); }
                }).setNegativeButton("Fechar", null).show();
    }

    // "Abrir com valkey-luz" num MIDI baixado
    private void receber(Intent i) {
        Uri u = i == null ? null : Intent.ACTION_VIEW.equals(i.getAction()) ? i.getData()
                : Intent.ACTION_SEND.equals(i.getAction()) ? (Uri) i.getParcelableExtra(Intent.EXTRA_STREAM) : null;
        if (u == null || !"content".equals(u.getScheme())) return;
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
            tela.evaluateJavascript("valkeyAbrir(" + JSONObject.quote(nome) + ",\"" + Base64.encodeToString(s.toByteArray(), Base64.NO_WRAP) + "\")", null);
        } catch (Exception e) { Toast.makeText(this, "Não consegui abrir esse arquivo", Toast.LENGTH_LONG).show(); }
    }

    private final class Ponte {
        @JavascriptInterface public void tocar(String titulo, String notas) {
            runOnUiThread(() -> {
                Tocador.titulo = titulo;
                Tocador.dados = notas;
                Musica.guardar(Principal.this, titulo, notas);
                comecar();
            });
        }
        @JavascriptInterface public void repetir() { runOnUiThread(() -> { if (Musica.ler(Principal.this)) comecar(); }); }
        @JavascriptInterface public void ativar() { runOnUiThread(Principal.this::pedirPermissao); }
        @JavascriptInterface public void leve(boolean sim) { Musica.leve(Principal.this, sim); }
        @JavascriptInterface public void copiar() {
            runOnUiThread(() -> {
                ((ClipboardManager) getSystemService(CLIPBOARD_SERVICE)).setPrimaryClip(ClipData.newPlainText("valkey-luz", Musica.informacoes(Principal.this)));
                Toast.makeText(Principal.this, "Copiado: cole na conversa", Toast.LENGTH_SHORT).show();
            });
        }
        @JavascriptInterface public String estado() {
            try {
                return new JSONObject().put("ativo", Tocador.atual != null).put("leve", Musica.leve(Principal.this))
                        .put("versao", Musica.versao(Principal.this)).put("ultima", Musica.ultima(Principal.this)).toString();
            } catch (org.json.JSONException e) { return "{}"; }
        }
    }

    private void comecar() {
        if (Tocador.atual == null) { pedirPermissao(); return; }
        Tocador.atual.carregar();
        abrirJogo();
        if (Musica.leve(this)) finishAndRemoveTask();       // devolve a memória desta tela para o jogo
    }

    private void abrirJogo() {
        for (String p : JOGOS) {
            Intent i = getPackageManager().getLaunchIntentForPackage(p);
            if (i != null) { startActivity(i); return; }
        }
        Toast.makeText(this, "Música pronta: abra o jogo e aperte Tocar na barra", Toast.LENGTH_LONG).show();
        moveTaskToBack(true);
    }

    private void pedirPermissao() {
        String extra = Build.VERSION.SDK_INT >= 33 ? "\n\nSe aparecer \"Configuração restrita\": abra Informações do app, toque nos três pontinhos e em "
                + "\"Permitir configurações restritas\". Depois volte e ative." : "";
        new AlertDialog.Builder(this)
                .setTitle("Ative o valkey-luz")
                .setMessage("Para tocar as teclas no jogo, o Android pede a permissão de Acessibilidade.\n\nEla é usada só para achar o piano na tela "
                        + "quando você aperta Tocar e encostar nas teclas. O app não tem acesso à internet, então nada sai do celular.\n\nJá está ativada e mesmo assim pede? Desative e ative de novo." + extra)
                .setPositiveButton("Abrir Acessibilidade", (d, w) -> startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)))
                .setNeutralButton("Informações do app", (d, w) -> startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + getPackageName()))))
                .setNegativeButton("Agora não", null)
                .show();
    }
}
