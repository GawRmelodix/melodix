package br.valkeyluz;

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.GestureDescription;
import android.accessibilityservice.GestureDescription.StrokeDescription;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.Point;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.provider.Settings;
import android.view.Display;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityEvent;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

/** A barrinha que fica por cima do jogo e toca as teclas. Faz o papel do F1/F2/F3 do AutoHotkey. */
public final class Tocador extends AccessibilityService {
    static Tocador atual;
    static String titulo, dados;                // música escolhida no app

    private final Handler fio = new Handler(Looper.getMainLooper());
    private WindowManager janelas;
    private LinearLayout barra;
    private WindowManager.LayoutParams lugar;
    private TextView botao, texto, marcar;
    private FrameLayout marcacao;
    private Teclado teclado;
    private Plano plano;
    private boolean tocando, preparando;
    private long zero, parouEm;                 // relógio: instante em que a música está no ms 0
    private int geracao;                        // muda a cada tocar/parar: respostas atrasadas do Android são ignoradas
    private String jogo, emFoco, tamanho;
    private int passo, cancelados, tentativas;  // passo: número do gesto atual
    private final BroadcastReceiver telaApagou = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) { interromper("Pausei: a tela apagou"); }
    };

    @Override protected void onServiceConnected() {
        atual = this;
        janelas = (WindowManager) getSystemService(WINDOW_SERVICE);
        registerReceiver(telaApagou, new IntentFilter(Intent.ACTION_SCREEN_OFF));
        // faltou memória e o Android fechou o app no meio do jogo: a barra volta com a mesma música
        if (dados == null && Musica.barraEstavaAberta(this)) Musica.ler(this);
        if (dados != null) carregar();
    }
    @Override public void onDestroy() {
        parar(null);
        tirarJanelas();
        try { unregisterReceiver(telaApagou); } catch (IllegalArgumentException jaSaiu) { }
        if (atual == this) atual = null;
        super.onDestroy();
    }
    @Override public void onInterrupt() { interromper("Pausado"); }

    @Override public void onAccessibilityEvent(AccessibilityEvent e) {
        CharSequence p = e.getPackageName();
        if (p == null || porCima(p.toString())) return;
        emFoco = p.toString();
        // saiu do jogo: não pode continuar tocando na tela de outro app
        if (tocando && jogo != null && !jogo.equals(emFoco)) interromper("Pausei: você saiu do jogo");
    }

    /** Janelas que aparecem por cima do jogo sem a pessoa sair dele: barra do sistema, teclado, Game Booster... */
    private boolean porCima(String p) {
        if (p.equals(getPackageName()) || p.equals("android") || p.equals("com.android.systemui") || p.contains("gametools")
                || p.contains("game.gos") || p.equals("com.miui.securitycenter") || p.equals("com.xiaomi.gameboosterglobal")) return true;
        String t = Settings.Secure.getString(getContentResolver(), Settings.Secure.DEFAULT_INPUT_METHOD);
        return t != null && t.startsWith(p + "/");
    }
    @Override public void onConfigurationChanged(Configuration c) {
        super.onConfigurationChanged(c);
        if (chave().equals(tamanho)) return;     // mudou só o tema, a fonte...
        teclado = null;
        interromper("Pausei: a tela mudou de posição");
    }

    // ---------- barra ----------
    private int dp(float v) { return Math.round(v * getResources().getDisplayMetrics().density); }

    private TextView item(String s, int fundo, String descricao) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setContentDescription(descricao);
        t.setTextColor(Color.WHITE);
        t.setTextSize(15);
        t.setGravity(Gravity.CENTER);
        t.setMinWidth(dp(44));
        t.setMinHeight(dp(40));
        t.setPadding(dp(10), 0, dp(10), 0);
        if (fundo != 0) { GradientDrawable g = new GradientDrawable(); g.setColor(fundo); g.setCornerRadius(dp(9)); t.setBackground(g); }
        return t;
    }

    private void mostrarBarra() {
        if (barra != null) return;
        barra = new LinearLayout(this);
        barra.setPadding(dp(5), dp(5), dp(5), dp(5));
        GradientDrawable g = new GradientDrawable();
        g.setColor(0xF0271A47);
        g.setCornerRadius(dp(13));
        g.setStroke(dp(1), 0xFFA8DCFF);
        barra.setBackground(g);
        botao = item("Tocar", 0xFF7A48F0, "Tocar ou pausar");
        TextView pare = item("Parar", 0xFF3D2B6B, "Parar e voltar ao começo"), fechar = item("X", 0, "Fechar a barra");
        marcar = item("Marcar teclas", 0xFF3D2B6B, "Marcar a posição do piano");
        marcar.setVisibility(Build.VERSION.SDK_INT < 30 ? View.VISIBLE : View.GONE);
        texto = item("", 0, null);
        texto.setTextColor(0xFFA8DCFF);
        texto.setMaxWidth(dp(230));
        texto.setMaxLines(2);
        texto.setTextSize(13);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -1);
        lp.rightMargin = dp(5);
        for (View v : new View[]{botao, pare, marcar, texto, fechar}) barra.addView(v, lp);
        aoTocar(botao, () -> { if (tocando) pausar(); else tocar(); });
        aoTocar(pare, () -> { parouEm = 0; parar("Do começo"); });
        marcar.setOnClickListener(v -> marcarNaMao());
        aoTocar(fechar, this::sair);
        texto.setOnTouchListener(new View.OnTouchListener() {      // arrastar a barra
            float x, y;
            @Override public boolean onTouch(View v, MotionEvent e) {
                if (e.getAction() == MotionEvent.ACTION_DOWN) { x = e.getRawX() - lugar.x; y = e.getRawY() - lugar.y; }
                else if (e.getAction() == MotionEvent.ACTION_MOVE) {
                    lugar.x = Math.round(e.getRawX() - x);
                    lugar.y = Math.max(0, Math.round(e.getRawY() - y));
                    janelas.updateViewLayout(barra, lugar);
                }
                return true;
            }
        });
        lugar = new WindowManager.LayoutParams(-2, -2, WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE, PixelFormat.TRANSLUCENT);
        lugar.gravity = Gravity.TOP | Gravity.CENTER_HORIZONTAL;
        lugar.y = dp(4);
        janelas.addView(barra, lugar);
    }

    /** Durante a música age já no encostar: o próximo gesto do app cancelaria o clique antes de soltar o dedo. */
    private void aoTocar(View v, Runnable acao) {
        v.setOnClickListener(x -> acao.run());
        final boolean[] feito = {false};
        v.setOnTouchListener((x, e) -> {
            if (e.getAction() == MotionEvent.ACTION_DOWN) {
                feito[0] = tocando;
                if (feito[0]) acao.run();
            }
            return feito[0];
        });
    }

    private void acordada(boolean sim) {        // a tela não apaga enquanto toca
        if (barra == null) return;
        int f = WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON;
        lugar.flags = sim ? lugar.flags | f : lugar.flags & ~f;
        janelas.updateViewLayout(barra, lugar);
    }

    void carregar() {
        parar(null);
        parouEm = 0;
        boolean leve = Musica.leve(this);
        try { plano = new Plano(Plano.ler(dados), leve); }
        catch (RuntimeException e) { Musica.anotar(this, "musica invalida: " + e); return; }
        Musica.anotar(this, "carregou " + plano.notas.size() + " notas" + (leve ? ", modo leve" : ""));
        Musica.barraAberta(this, true);
        mostrarBarra();
        texto.setText(titulo + (Build.VERSION.SDK_INT < 30 && guardado() == null ? "\nAbra o piano e aperte Marcar teclas" : "\nAbra o piano e aperte Tocar"));
    }

    private void sair() {
        parar(null);
        Musica.barraAberta(this, false);
        tirarJanelas();
    }

    private void tirarJanelas() {
        if (marcacao != null) { janelas.removeView(marcacao); marcacao = null; }
        if (barra != null) { janelas.removeView(barra); barra = null; }
    }

    // ---------- achar o piano ----------
    private void tocar() {
        if (plano == null || preparando) return;
        preparando = true;
        tentativas = 0;
        final int g = ++geracao;
        if (Build.VERSION.SDK_INT < 30) { teclado = guardado(); pronto(g); return; }
        texto.setText("Procurando o piano...");
        procurar(g);
    }

    private void procurar(int g) {
        if (barra == null) return;
        barra.setVisibility(View.INVISIBLE);    // a barra não pode sair na foto
        fio.postDelayed(() -> {
            if (g != geracao) return;
            try { fotografar(g); } catch (Exception e) { achou(g, null, "foto: " + e); }
        }, 180 + tentativas * 250);
    }

    /** Celular lento pode demorar a desenhar o piano ou a esconder a barra: tenta três vezes antes de desistir. */
    private void achou(int g, Teclado t, String detalhe) {
        if (g != geracao) return;
        if (t == null && ++tentativas < 3) { fio.postDelayed(() -> { if (g == geracao) procurar(g); }, 400); return; }
        Musica.anotar(this, (t != null ? "achou o piano" : "nao achou o piano") + ", tentativa " + Math.min(3, tentativas + 1) + ", " + detalhe);
        teclado = t != null ? t : guardado();
        pronto(g);
    }

    @android.annotation.TargetApi(30)
    private void fotografar(int g) {
        takeScreenshot(Display.DEFAULT_DISPLAY, Runnable::run, new TakeScreenshotCallback() {
            @Override public void onSuccess(ScreenshotResult r) {
                Bitmap gpu = Bitmap.wrapHardwareBuffer(r.getHardwareBuffer(), r.getColorSpace());
                Bitmap b = gpu == null ? null : gpu.copy(Bitmap.Config.ARGB_8888, false);
                r.getHardwareBuffer().close();
                if (gpu != null) gpu.recycle();
                new Thread(() -> {
                    Teclado t = null;
                    String como = "sem imagem";
                    if (b != null) try {
                        como = b.getWidth() + "x" + b.getHeight();
                        int[] px = new int[b.getWidth() * b.getHeight()];
                        b.getPixels(px, 0, b.getWidth(), 0, 0, b.getWidth(), b.getHeight());
                        t = Teclado.achar(px, b.getWidth(), b.getHeight());
                    } catch (OutOfMemoryError | RuntimeException e) { como += " " + e; }
                    finally { b.recycle(); }
                    final Teclado achado = t;
                    final String detalhe = como;
                    fio.post(() -> achou(g, achado, detalhe));
                }).start();
            }
            @Override public void onFailure(int erro) {
                fio.post(() -> achou(g, null, "foto recusada " + erro));
            }
        });
    }

    private void pronto(int g) {
        preparando = false;
        if (barra == null) return;
        barra.setVisibility(View.VISIBLE);
        marcar.setVisibility(teclado == null || Build.VERSION.SDK_INT < 30 ? View.VISIBLE : View.GONE);
        if (teclado == null) {
            texto.setText(Build.VERSION.SDK_INT < 30 ? "Neste Android, marque as teclas uma vez para começar" : "Não achei o piano. Deixe o teclado inteiro na tela ou marque as teclas.");
            return;
        }
        jogo = emFoco;
        tamanho = chave();
        tocando = true;
        botao.setText("Pausar");
        texto.setText("Piano encontrado");
        cancelados = 0;
        acordada(true);
        plano.irPara(parouEm);
        zero = SystemClock.uptimeMillis() + 900 - parouEm;
        fio.postDelayed(() -> seguir(g), 300);
        relogio(g);
    }

    // ---------- marcação à mão (Android 10 ou mais antigo, ou se a foto falhar) ----------
    private String chave() {
        Point p = new Point();
        janelas.getDefaultDisplay().getRealSize(p);
        return p.x + "x" + p.y;
    }
    private Teclado guardado() {
        String[] v = getSharedPreferences("piano", 0).getString(chave(), "").split(",");
        return v.length == 4 ? Teclado.manual(Float.parseFloat(v[0]), Float.parseFloat(v[1]), Float.parseFloat(v[2]), Float.parseFloat(v[3])) : null;
    }
    private void marcarNaMao() {
        if (marcacao != null) return;
        final String[] passos = {"Toque na tecla 1 (a primeira branca), perto da letra", "Toque na tecla m (a última branca), perto da letra",
                "Toque na primeira tecla preta (!)"};
        final float[][] p = new float[3][];
        final int[] n = {0};
        marcacao = new FrameLayout(this);
        marcacao.setBackgroundColor(0x33000000);
        final TextView aviso = item(passos[0], 0xF0271A47, null), desistir = item("Cancelar", 0xFF7A48F0, "Cancelar a marcação");
        desistir.setOnClickListener(v -> { janelas.removeView(marcacao); marcacao = null; });
        LinearLayout linha = new LinearLayout(this);
        linha.addView(aviso);
        linha.addView(desistir);
        marcacao.addView(linha, new FrameLayout.LayoutParams(-2, -2, Gravity.TOP | Gravity.CENTER_HORIZONTAL));
        WindowManager.LayoutParams l = new WindowManager.LayoutParams(-1, -1, WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS, PixelFormat.TRANSLUCENT);
        marcacao.setOnTouchListener((v, e) -> {
            if (e.getAction() != MotionEvent.ACTION_DOWN) return true;
            p[n[0]++] = new float[]{e.getRawX(), e.getRawY()};
            if (n[0] < 3) { aviso.setText(passos[n[0]]); return true; }
            janelas.removeView(marcacao);
            marcacao = null;
            boolean certo = p[1][0] - p[0][0] > dp(120) && p[2][1] < p[0][1];
            if (certo) {
                SharedPreferences.Editor ed = getSharedPreferences("piano", 0).edit();
                ed.putString(chave(), p[0][0] + "," + p[1][0] + "," + (p[0][1] + p[1][1]) / 2 + "," + p[2][1]).apply();
                marcar.setVisibility(Build.VERSION.SDK_INT < 30 ? View.VISIBLE : View.GONE);
            }
            texto.setText(certo ? "Teclas marcadas. Aperte Tocar." : "Não entendi a marcação. Tente de novo.");
            return true;
        });
        janelas.addView(marcacao, l);
    }

    // ---------- tocar ----------
    private long agora() { return SystemClock.uptimeMillis() - zero; }

    private void relogio(int g) {
        if (g != geracao || !tocando) return;
        long t = Math.max(0, agora()) / 1000, f = plano.duracao() / 1000;
        if (agora() > 0) texto.setText(String.format("%s\n%d:%02d / %d:%02d", titulo, t / 60, t % 60, f / 60, f % 60));
        fio.postDelayed(() -> relogio(g), 1000);
    }

    private void seguir(int g) {
        if (g != geracao || !tocando) return;
        if (plano.acabou()) { parouEm = 0; parar("Fim da música"); return; }
        long t = agora(), tarde = t - plano.proxima();
        if (tarde > 350) { zero += tarde; t = plano.proxima(); }    // o celular engasgou: continua daqui em vez de despejar as notas juntas
        if (plano.proxima() - t > 60) { fio.postDelayed(() -> seguir(g), Math.min(200, plano.proxima() - t - 40)); return; }
        GestureDescription.Builder b = new GestureDescription.Builder();
        int dura = 0;
        for (int[] x : plano.gesto(t)) {
            dura = Math.max(dura, x[2]);
            Path p = new Path();
            p.moveTo(teclado.x[x[0]], teclado.y(x[0]));
            b.addStroke(new StrokeDescription(p, x[1], x[2] - x[1]));
        }
        final int n = ++passo;
        final long acaba = SystemClock.uptimeMillis() + dura;
        boolean foi;
        try {
            foi = dispatchGesture(b.build(), new GestureResultCallback() {
                @Override public void onCompleted(GestureDescription d) {
                    if (n != passo || g != geracao) return;
                    cancelados = 0;
                    plano.mediu(SystemClock.uptimeMillis() - acaba);
                    seguir(g);
                }
                @Override public void onCancelled(GestureDescription d) { if (n == passo) cancelado(g); }
            }, fio);
        } catch (RuntimeException e) { Musica.anotar(this, "gesto recusado: " + e); foi = false; }
        if (!foi) { cancelado(g); return; }
        fio.postDelayed(() -> { if (n == passo) cancelado(g); }, dura + 2000L);     // o Android esqueceu de responder
    }

    private void cancelado(int g) {             // a pessoa encostou na tela: continua logo depois
        if (g != geracao || !tocando) return;
        passo++;
        if (++cancelados > 20) { interromper("Pausei: não encoste na tela durante a música"); return; }
        fio.postDelayed(() -> { if (g == geracao && tocando) { plano.irPara(agora() - 60); seguir(g); } }, 250);
    }

    private void pausar() { interromper("Pausado"); }

    /** Para guardando o ponto da música: Tocar continua daqui. */
    private void interromper(String aviso) {
        if (!tocando) { if (preparando) parar(aviso); return; }
        parouEm = Math.max(0, agora());
        parar(aviso);
    }

    private void parar(String aviso) {
        boolean tocava = tocando;
        geracao++;
        tocando = preparando = false;
        if (tocava) {
            Musica.anotar(this, (aviso == null ? "parou" : aviso) + " em " + Math.max(0, agora()) / 1000 + " s, folga " + plano.folga() + " ms");
            soltar();
            acordada(false);
        }
        if (barra != null) {
            barra.setVisibility(View.VISIBLE);
            botao.setText("Tocar");
            if (aviso != null) texto.setText(aviso);
        }
    }

    /** Um gesto novo cancela o anterior e solta todos os dedos: encosta no texto da própria barra, que não faz nada. */
    private void soltar() {
        if (barra == null || !texto.isAttachedToWindow()) return;
        int[] o = new int[2];
        texto.getLocationOnScreen(o);
        Path p = new Path();
        p.moveTo(Math.max(0, o[0] + texto.getWidth() / 2f), Math.max(0, o[1] + texto.getHeight() / 2f));
        try { dispatchGesture(new GestureDescription.Builder().addStroke(new StrokeDescription(p, 0, 1)).build(), null, null); }
        catch (RuntimeException semServico) { }
    }
}
