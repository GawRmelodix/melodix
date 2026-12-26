package br.valkeyluz;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.app.NotificationManager;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.graphics.Color;
import android.graphics.Insets;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.OpenableColumns;
import android.provider.Settings;
import android.util.Base64;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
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
import java.io.FileDescriptor;
import java.io.IOException;
import java.io.InputStream;
import java.io.PrintWriter;

/** O Melodix dentro do app (não usa a internet) e o botão que manda a música para a barra do jogo. */
public final class Principal extends Activity {
    private static final String[] JOGOS = {"com.roblox.client", "com.roblox.client.vnggames"};
    private static final String CASA = "valkey.local";      // endereço só de dentro do app
    private WebView tela;
    private FrameLayout base;
    private ValueCallback<Uri[]> escolha;
    private boolean carregou;
    private Uri pendente;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        Historico.comecar(this);
        tela = new WebView(this);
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
        tela.getSettings().setDomStorageEnabled(true);      // guarda o visual escolhido
        tela.getSettings().setMediaPlaybackRequiresUserGesture(false);
        tela.addJavascriptInterface(new Ponte(), "Valkey");
        tela.setWebViewClient(new WebViewClient() {
            // aqui dentro só abre a página do app; um link que a pessoa tocou vai para o navegador dela
            @Override public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest r) {
                Uri u = r.getUrl();
                if (r.hasGesture() && "https".equals(u.getScheme()) && !CASA.equals(u.getHost())) try {
                    startActivity(new Intent(Intent.ACTION_VIEW, u).addCategory(Intent.CATEGORY_BROWSABLE));
                } catch (RuntimeException e) { Toast.makeText(Principal.this, "Não achei um navegador neste celular", Toast.LENGTH_LONG).show(); }
                return true;
            }
            @Override public WebResourceResponse shouldInterceptRequest(WebView v, WebResourceRequest r) { return peca(r.getUrl()); }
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
                String[] t = p.getAcceptTypes();
                boolean foto = t != null && t.length > 0 && t[0].startsWith("image/");       // papel de parede: abre direto nas imagens
                try {
                    startActivityForResult(new Intent(Intent.ACTION_GET_CONTENT).addCategory(Intent.CATEGORY_OPENABLE).setType(foto ? "image/*" : "*/*"), 1);
                } catch (Exception e) { escolha = null; return false; }
                return true;
            }
        });
        tela.loadUrl("https://" + CASA + "/index.html");
        receber(getIntent());
    }

    @Override protected void onNewIntent(Intent i) { super.onNewIntent(i); receber(i); }

    @Override protected void onActivityResult(int pedido, int r, Intent d) {
        if (pedido != 1 || escolha == null) return;
        escolha.onReceiveValue(r == RESULT_OK && d != null && d.getData() != null ? new Uri[]{d.getData()} : null);
        escolha = null;
    }

    @Override public void onBackPressed() {
        if (!carregou) { super.onBackPressed(); return; }
        tela.evaluateJavascript("!!(window.melodixVisual&&melodixVisual.voltar())", fechou -> {
            if ("true".equals(fechou) || isDestroyed()) return;
            if (tela.canGoBack()) tela.goBack(); else super.onBackPressed();
        });
    }

    // a página e as imagens saem de dentro do APK; qualquer outro endereço não existe para o app
    private WebResourceResponse peca(Uri u) {
        String c = u.getPath() == null || u.getPath().isEmpty() ? "" : u.getPath().substring(1);
        if (CASA.equals(u.getHost()) && !c.contains("..")) try {
            String tipo = c.endsWith(".html") ? "text/html" : c.endsWith(".webp") ? "image/webp" : c.endsWith(".png") ? "image/png" : "application/octet-stream";
            return new WebResourceResponse(tipo, tipo.startsWith("text") ? "utf-8" : null, getAssets().open(c));
        } catch (IOException falta) { }
        return new WebResourceResponse("text/plain", "utf-8", 404, "Nao existe", null, new ByteArrayInputStream(new byte[0]));
    }
    @Override protected void onStart() { super.onStart(); tela.onResume(); }
    @Override protected void onStop() { tela.onPause(); super.onStop(); }      // não gasta processador atrás do jogo
    @Override protected void onResume() {
        super.onResume();
        mostrarEstado();
        Ligacao.tentar(this, ok -> {
            if (ok) Ativador.parar(this);
            else Ativador.religar(this, foi -> { if (!isDestroyed()) mostrarEstado(); });      // já pareado e com a depuração ligada: ativa sem a pessoa tocar em nada
            mostrarEstado();
        });
    }
    private void mostrarEstado() { if (carregou && !isDestroyed()) tela.evaluateJavascript("window.valkeyEstado&&valkeyEstado()", null); }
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
        @JavascriptInterface public void guardar(String id, String titulo, String notas) { if (Historico.guardar(Principal.this, id, titulo, notas)) Tocador.chegouMusica(); }
        @JavascriptInterface public void repetir() { runOnUiThread(() -> { if (Musica.ler(Principal.this)) comecar(); }); }
        @JavascriptInterface public void ativar() { runOnUiThread(Principal.this::pedirPermissao); }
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
        @JavascriptInterface public void janela(String qual, String cores, String jpg) {      // o visual da barrinha e do histórico
            if (!Papel.guardar(Principal.this, qual, cores, jpg)) return;
            runOnUiThread(() -> { if (Tocador.atual != null) Tocador.atual.vestir(); });
        }
        /** As que já vêm no app, para o test drive das boas-vindas. */
        @JavascriptInterface public String testes() {
            org.json.JSONArray l = new org.json.JSONArray();
            try { for (String[] s : Historico.testes(Principal.this)) l.put(new JSONObject().put("titulo", s[0]).put("dados", s[1])); }
            catch (org.json.JSONException e) { Musica.anotar(Principal.this, "testes: " + e); }
            return l.toString();
        }
        /** A aba Histórico: a mesma lista da janela do jogo. */
        @JavascriptInterface public String historico() {
            org.json.JSONArray l = new org.json.JSONArray();
            try {
                for (Historico.Musica m : Historico.lista(Principal.this)) l.put(new JSONObject().put("id", m.id).put("titulo", m.titulo).put("notas", m.notas)
                        .put("dura", m.dura).put("quando", m.quando).put("favorita", m.favorita).put("teste", Historico.deTeste(m)).put("fixa", m.fixa));
            } catch (org.json.JSONException e) { Musica.anotar(Principal.this, "historico: " + e); }
            return l.toString();
        }
        @JavascriptInterface public String musica(String id) { String d = id.matches("[0-9a-f]{4,32}") ? Historico.dados(Principal.this, id) : null; return d == null ? "" : d; }
        @JavascriptInterface public void favoritar(String id, boolean sim) {
            if (!id.matches("[0-9a-f]{4,32}")) return;
            Historico.favoritar(Principal.this, id, sim);
            Tocador.chegouMusica();
        }
        @JavascriptInterface public void apagar(String id) {
            for (Historico.Musica m : Historico.lista(Principal.this)) if (m.id.equals(id)) Musica.apagar(Principal.this, m);
            Tocador.chegouMusica();
        }
        @JavascriptInterface public void favorita(String emoji, String cor) { if (Papel.favorita(Principal.this, emoji, cor)) Tocador.chegouMusica(); }
        @JavascriptInterface public void leve(boolean sim) { Musica.leve(Principal.this, sim); }
        @JavascriptInterface public void copiar() {
            runOnUiThread(() -> {
                ((ClipboardManager) getSystemService(CLIPBOARD_SERVICE)).setPrimaryClip(ClipData.newPlainText("valkey-luz", Musica.informacoes(Principal.this)));
                Toast.makeText(Principal.this, "Copiado: cole na conversa", Toast.LENGTH_SHORT).show();
            });
        }
        @JavascriptInterface public String estado() {
            try {
                return new JSONObject().put("ativo", Ligacao.viva()).put("leve", Musica.leve(Principal.this))
                        .put("versao", Musica.versao(Principal.this)).put("ultima", Musica.ultima(Principal.this)).toString();
            } catch (org.json.JSONException e) { return "{}"; }
        }
    }

    private void comecar() {
        if (!Ligacao.viva() || !Settings.canDrawOverlays(this)) { pedirPermissao(); return; }
        Tocador.comecar(this);
        abrirJogo();
        if (Musica.leve(this)) finishAndRemoveTask();       // devolve a memória desta tela para o jogo
    }

    private void abrirJogo() {
        for (String p : JOGOS) {
            Intent i = getPackageManager().getLaunchIntentForPackage(p);
            if (i != null) {
                // igual ao ícone da tela inicial: com o pacote no pedido, o Android abria o Roblox de novo e a pessoa saía do mapa
                i.setPackage(null);
                i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED);
                startActivity(i);
                return;
            }
        }
        Toast.makeText(this, "Música pronta: abra o jogo e aperte Tocar na barra", Toast.LENGTH_LONG).show();
        moveTaskToBack(true);
    }

    // ---------- ativar: uma coisa por vez, e o app abre a tela certa ----------
    private void pedirPermissao() {
        if (Ligacao.viva()) {        // ativado, mas alguém tirou a permissão da barrinha
            passo("Falta a barrinha", "Na próxima tela, ligue \"valkey-luz\" (aparecer sobre outros apps) e volte.", "Abrir a tela",
                    () -> abrir(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:" + getPackageName()))));
            return;
        }
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED && !pediuAviso) {
            pediuAviso = true;
            passo("Antes, as notificações", "Vou te guiar por uma notificação no alto da tela. É nela que você digita um código de 6 números.\n\nToque em Permitir na próxima janela.",
                    "Continuar", () -> requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 5));
            return;
        }
        if (!getSystemService(NotificationManager.class).areNotificationsEnabled()) {        // sem elas não há onde digitar o código
            passo("Faltam as notificações", "As notificações do valkey-luz estão desligadas, e é numa delas que você digita o código.\n\nLigue na próxima tela, volte e toque em Ativar.", "Abrir a tela",
                    () -> abrir(new Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, getPackageName())));
            return;
        }
        String volta = Bloqueador.volta(this);
        if (Bloqueador.ligado(this) || volta != null && !avisouVolta) {
            avisouVolta = true;
            passo(volta == null ? "O Bloqueador automático está ligado" : "O Bloqueador automático volta às " + volta,
                    (volta == null ? "Essa proteção da Samsung não deixa o valkey-luz ser ativado."
                            : "Você só pausou essa proteção da Samsung. Quando ela voltar, a música para e será preciso ativar de novo.")
                    + "\n\nPara tocar sem interrupção, você pode desativar em Configurações > Segurança e privacidade > Bloqueador automático, sem escolher \"30 minutos\".\n\n"
                    + "Enquanto ela está desativada, o celular aceita apps de fora das lojas e comandos pelo cabo USB. Ligue de novo quando terminar de jogar.\n\nDepois volte e toque em Ativar.",
                    "Abrir a tela", () -> abrir(new Intent(Settings.ACTION_SECURITY_SETTINGS)));
            return;
        }
        if (Settings.Global.getInt(getContentResolver(), Settings.Global.WIFI_ON, 1) == 0) {        // a Depuração por Wi-Fi se desliga sozinha sem ele
            passo("O Wi-Fi está desligado", "A ativação só funciona com o Wi-Fi ligado e conectado. Ligue na próxima tela, volte e toque em Ativar.", "Abrir a tela",
                    () -> abrir(new Intent(Settings.ACTION_WIFI_SETTINGS)));
            return;
        }
        if (Settings.Global.getInt(getContentResolver(), Settings.Global.DEVELOPMENT_SETTINGS_ENABLED, 0) != 1) {
            passo("Passo 1 de 2", "Na próxima tela, ache \"Número de compilação\" (Xiaomi: \"Versão do sistema\"; Samsung: fica dentro de \"Informações do software\") e toque nele 7 vezes seguidas.\n\n"
                    + "O celular vai dizer que você virou desenvolvedor. É só isso: volte aqui e toque em Ativar de novo.", "Abrir a tela", () -> abrir(new Intent(Settings.ACTION_DEVICE_INFO_SETTINGS)));
            return;
        }
        if (Ligacao.pareado(this)) {
            new AlertDialog.Builder(this).setTitle("Ligue de novo").setMessage("Ligue a \"Depuração por Wi-Fi\" (ou \"Depuração sem fio\") na próxima tela e volte. Se ela já estiver ligada, desligue e ligue. Normalmente não precisa de código.\n\nJá tentou e não ligou? Toque em \"Usar código novo\".")
                    .setPositiveButton("Abrir a tela", (d, w) -> abrirDepuracao())
                    .setNeutralButton("Usar código novo", (d, w) -> { Ligacao.pareado(this, false); pedirPermissao(); })
                    .setNegativeButton("Agora não", null).show();
            return;
        }
        passo("Passo 2 de 2", "Com o Wi-Fi ligado, na próxima tela:\n\n1. Ligue \"Depuração por Wi-Fi\" (ou \"Depuração sem fio\") e entre nela tocando no nome.\n"
                + "2. Toque em \"Parear o dispositivo com um código de pareamento\".\n3. Sem fechar a janela dos 6 números, puxe a barra do alto da tela para baixo. No aviso do valkey-luz, toque na setinha ⌄ e em \"Digitar o código\".\n\n"
                + ("xiaomi".equalsIgnoreCase(Build.MANUFACTURER) ? "Só no seu celular (Xiaomi), ligue também \"Depuração USB\" e \"Depuração USB (Configurações de segurança)\", na mesma lista.\n\n" : "")
                + "O que isso libera: o valkey-luz passa a poder tocar na tela, ver a tela quando você aperta Tocar e mostrar a barrinha. As fotos não são guardadas e nada sai do celular. "
                + "Quando terminar de jogar, pode desligar a depuração.", "Abrir a tela", this::abrirDepuracao);
    }
    private boolean pediuAviso, avisouVolta;

    /** Só o cabo ou a depuração enxergam: "dumpsys activity br.valkeyluz/.Principal" mostra o registro e a música, para achar defeitos. */
    @Override public void dump(String prefixo, FileDescriptor d, PrintWriter s, String[] a) {
        s.println(Musica.informacoes(this));
        Musica.ultima(this);
        s.println("MUSICA " + Tocador.dados);
    }
    @Override public void onRequestPermissionsResult(int n, String[] p, int[] r) { if (n == 5) pedirPermissao(); }

    private void passo(String titulo, String texto, String botao, Runnable acao) {
        new AlertDialog.Builder(this).setTitle(titulo).setMessage(texto).setPositiveButton(botao, (d, w) -> acao.run()).setNegativeButton("Agora não", null).show();
    }
    private void abrir(Intent i) {
        try { startActivity(i); } catch (RuntimeException e) { Toast.makeText(this, "Abra as Configurações do celular", Toast.LENGTH_LONG).show(); }
    }
    private void abrirDepuracao() {
        Ativador.comecar(this);
        abrir(Ativador.telaDaDepuracao().addFlags(Intent.FLAG_ACTIVITY_CLEAR_TASK));
    }
}
