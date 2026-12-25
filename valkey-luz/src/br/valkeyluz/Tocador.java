package br.valkeyluz;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.res.Configuration;
import android.graphics.BitmapFactory;
import android.graphics.Outline;
import android.graphics.PixelFormat;
import android.graphics.Point;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.SystemClock;
import android.provider.Settings;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewOutlineProvider;
import android.view.WindowManager;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;

/** A barrinha que fica por cima do jogo e toca as teclas. Faz o papel do F1/F2/F3 do AutoHotkey. */
public final class Tocador extends Service {
    static Tocador atual;
    static String titulo, dados;                // música escolhida no app

    private final Handler fio = new Handler(Looper.getMainLooper());
    private WindowManager janelas;
    private LinearLayout barra;
    private WindowManager.LayoutParams lugar;
    private TextView botao, texto, pare, fechar;
    private Teclado teclado;
    private Plano plano;
    private boolean tocando, preparando, voltou, chatFechado, voltando;       // voltando: o próprio app saiu do jogo e está voltando
    private long zero, parouEm;                 // relógio: instante em que a música está no ms 0
    private int geracao;                        // muda a cada tocar/parar: respostas atrasadas do Android são ignoradas
    private String jogo, emFoco, tamanho;
    private int passo, cancelados, tentativas;
    private float[] desvio = new float[2];
    private int ajustes, aberturas, arrastes, tons;     // piano mobile: o que já foi feito para a música caber na tela
    private Vigia vigia;                        // como o piano estava quando a música começou
    private boolean olhando;
    private boolean acesas;
    private long encostou;                      // última vez que a pessoa encostou na tela durante a música
    private final BroadcastReceiver telaApagou = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) { interromper("Pausei: a tela apagou"); }
    };

    static void comecar(Context c) { c.startForegroundService(new Intent(c, Tocador.class)); }

    @Override public IBinder onBind(Intent i) { return null; }
    @Override public void onCreate() {
        atual = this;
        janelas = (WindowManager) getSystemService(WINDOW_SERVICE);
        getSystemService(NotificationManager.class).createNotificationChannel(new NotificationChannel("tocar", "Barrinha do piano", NotificationManager.IMPORTANCE_LOW));
        registerReceiver(telaApagou, new IntentFilter(Intent.ACTION_SCREEN_OFF));
        Ligacao.mudouFoco = this::mudouFoco;
    }
    @Override public int onStartCommand(Intent i, int f, int id) {
        startForeground(2, new Notification.Builder(this, "tocar").setSmallIcon(R.drawable.piano).setColor(0xFF7A48F0)
                .setContentTitle("A barrinha está aberta").setContentText("Feche no X da barrinha quando terminar.")
                .setContentIntent(PendingIntent.getActivity(this, 0, new Intent(this, Principal.class), PendingIntent.FLAG_IMMUTABLE)).build());
        // faltou memória e o Android fechou o app no meio do jogo: a barra volta com a mesma música
        if (dados == null && Musica.barraEstavaAberta(this)) Musica.ler(this);
        if (dados == null || !android.provider.Settings.canDrawOverlays(this)) { stopSelf(); return START_NOT_STICKY; }
        carregar();
        if (!Ligacao.viva()) Ligacao.tentar(this, ok -> { });
        return START_STICKY;
    }
    @Override public void onDestroy() {
        parar(null);
        tirarJanelas();
        try { unregisterReceiver(telaApagou); } catch (IllegalArgumentException jaSaiu) { }
        if (atual == this) { atual = null; Ligacao.mudouFoco = null; }
        super.onDestroy();
    }
    private void mudouFoco() {
        if (!Ligacao.viva()) { interromper("Pausei: a ligação caiu. Aperte Tocar de novo."); return; }
        String p = Ligacao.emFoco;
        if (p == null || porCima(p)) return;
        emFoco = p;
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
        caber();
        if (voltando || chave().equals(tamanho)) return;     // mudou só o tema, a fonte...
        teclado = null;
        interromper("Pausei: a tela mudou de posição");
    }

    // ---------- barra ----------
    private int dp(float v) { return Math.round(v * getResources().getDisplayMetrics().density); }

    private TextView item(String s, String descricao) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setContentDescription(descricao);
        t.setTextSize(15);
        t.setGravity(Gravity.CENTER);
        t.setMinWidth(dp(44));
        t.setMinHeight(dp(40));
        t.setPadding(dp(10), 0, dp(10), 0);
        return t;
    }

    /** As cores e a imagem escolhidas na Personalização. */
    void vestir() {
        if (barra == null) return;
        int[] c = Papel.cores(this);
        barra.setBackground(new Papel(Papel.imagem(this), c[0], c[1], dp(13), dp(1)));
        pintar(botao, c[2], c[3]);
        pintar(pare, c[4], c[5]);
        fechar.setTextColor(c[5]);
        texto.setTextColor(c[5]);
    }
    private void pintar(TextView t, int fundo, int letra) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(fundo);
        g.setCornerRadius(dp(9));
        t.setBackground(g);
        t.setTextColor(letra);
    }

    /** O piano do ícone, o mesmo do topo do app. */
    private ImageView desenho() {
        ImageView v = new ImageView(this);
        try (InputStream e = getAssets().open("icone.png")) { v.setImageBitmap(BitmapFactory.decodeStream(e)); }
        catch (IOException semDesenho) { v.setVisibility(View.GONE); }
        v.setOutlineProvider(new ViewOutlineProvider() {
            @Override public void getOutline(View x, Outline o) { o.setOval(0, 0, x.getWidth(), x.getHeight()); }
        });
        v.setClipToOutline(true);
        return v;
    }

    private void mostrarBarra() {
        if (barra != null) return;
        barra = new LinearLayout(this);
        barra.setPadding(dp(5), dp(5), dp(5), dp(5));
        botao = item("Tocar", "Tocar ou pausar");
        pare = item("Parar", "Parar e voltar ao começo");
        fechar = item("X", "Fechar a barra");
        texto = item("", null);
        vestir();
        texto.setMaxLines(5);
        texto.setTextSize(12);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -1);
        lp.rightMargin = dp(5);
        ImageView piano = desenho();
        LinearLayout.LayoutParams li = new LinearLayout.LayoutParams(dp(38), dp(38));
        li.gravity = Gravity.CENTER_VERTICAL;
        li.rightMargin = dp(6);
        barra.addView(piano, li);
        for (View v : new View[]{botao, pare, texto, fechar}) barra.addView(v, lp);
        LinearLayout.LayoutParams lt = new LinearLayout.LayoutParams(dp(190), -2);      // se faltar espaço, só o texto encolhe (ver caber); é ele que dá a altura da barra
        lt.gravity = Gravity.CENTER_VERTICAL;
        lt.rightMargin = dp(5);
        texto.setLayoutParams(lt);
        botao.setMinWidth(dp(76));
        aoTocar(botao, () -> { if (tocando) pausar(); else tocar(); });
        aoTocar(pare, () -> { parouEm = 0; parar("Do começo"); });
        aoTocar(fechar, this::sair);
        barra.setOnTouchListener((v, e) -> {        // só um toque da pessoa faz o app conferir o piano: fotografar a música toda pesaria
            if (e.getAction() == MotionEvent.ACTION_OUTSIDE && tocando && e.getDeviceId() > 0) pessoaEncostou();      // os toques do app vêm do aparelho 0
            return false;
        });
        View.OnTouchListener arrastar = new View.OnTouchListener() {      // arrastar a barra pelo texto ou pelo desenho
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
        };
        texto.setOnTouchListener(arrastar);
        piano.setOnTouchListener(arrastar);
        lugar = new WindowManager.LayoutParams(-2, -2, WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH, PixelFormat.TRANSLUCENT);
        lugar.gravity = Gravity.TOP | Gravity.CENTER_HORIZONTAL;
        lugar.y = dp(4);
        janelas.addView(barra, lugar);
        caber();
    }

    /** O Android limita a largura das janelas que se ajustam sozinhas, e o X ficava de fora: calcula aqui. */
    private void caber() {
        if (barra == null) return;
        Point p = new Point();
        janelas.getDefaultDisplay().getSize(p);
        LinearLayout.LayoutParams l = (LinearLayout.LayoutParams) texto.getLayoutParams();
        l.width = dp(190);
        texto.setLayoutParams(l);
        barra.measure(0, 0);
        lugar.width = Math.min(barra.getMeasuredWidth(), p.x - dp(8));
        l.width = Math.max(dp(60), l.width - (barra.getMeasuredWidth() - lugar.width));      // com a largura certa, a altura acompanha as linhas
        texto.setLayoutParams(l);
        janelas.updateViewLayout(barra, lugar);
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
        texto.setText(titulo + "\nAbra o piano e aperte Tocar");
    }

    private void sair() {
        parar(null);
        Musica.barraAberta(this, false);
        tirarJanelas();
        stopSelf();
    }

    private void tirarJanelas() {
        if (barra != null) { janelas.removeView(barra); barra = null; }
    }

    // ---------- achar o piano ----------
    private void tocar() {
        if (plano == null || preparando) return;
        if (!Ligacao.viva()) {
            texto.setText("Conectando...");
            Ligacao.tentar(this, ok -> { if (ok) fio.postDelayed(this::tocar, 400); else if (barra != null) texto.setText("O celular reiniciou ou a ligação caiu. Abra o valkey-luz e toque em Ativar."); });
            return;
        }
        preparando = true;
        tentativas = ajustes = aberturas = arrastes = tons = 0;
        vigia = null;
        acesas = false;
        desvio = new float[2];
        voltou = chatFechado = voltando = false;
        final int g = ++geracao;
        texto.setText("Procurando o piano...");
        procurar(g);
    }

    private void procurar(int g) {
        if (barra == null) return;
        barra.setVisibility(View.INVISIBLE);    // a barra não pode sair na foto
        fio.postDelayed(() -> {
            if (g != geracao) return;
            try { fotografar(g); } catch (Exception e) { achou(g, null, "foto: " + e); }
        }, 180 + Math.min(tentativas, 2) * 250);
    }

    /** Celular lento pode demorar a desenhar o piano ou a esconder a barra: tenta três vezes antes de desistir.
     *  Logo depois de tocar as teclas ficam verdes uns 4 segundos e não dá para reconhecer o teclado: aí espera apagarem. */
    private void achou(int g, Teclado t, String detalhe) {
        if (g != geracao) return;
        if (t == null && ++tentativas < (acesas ? 8 : 3)) { fio.postDelayed(() -> { if (g == geracao) procurar(g); }, 400); return; }
        Musica.anotar(this, (t != null ? "achou o piano" : "nao achou o piano") + ", tentativa " + (tentativas + 1) + ", " + detalhe);
        teclado = t;
        pronto(g);
    }

    private void fotografar(int g) {
        Ligacao.foto(b -> {
                new Thread(() -> {
                    Teclado t = null;
                    Movel.Passo passo = null;
                    String como = "sem imagem";
                    boolean fora = false, verdes = false;
                    float[] chat = null;
                    if (b != null) try {
                        como = b.w + "x" + b.h;
                        int[] px = b.px;
                        verdes = Teclado.acesas(px);
                        fora = Movel.deslocado(px, b.w, b.h);
                        int[] a = plano.alcance();
                        passo = Movel.proximo(px, b.w, b.h, a[0], a[1], aberturas > 1, arrastes, desvio, tons);
                        // o mobile vem antes: atrás dele aparece o piano 3D do cenário, que parece o teclado de PC
                        String qual = " mobile, ";
                        if (passo == null) { passo = Computador.proximo(px, b.w, b.h, tons); qual = " pc, "; }
                        if (passo != null) { t = passo.teclado; como += qual + ajustes + " ajustes, " + passo.faltam + " fora"; }
                        // o chat aberto engole os toques do ajuste e tapa o número do tom
                        if (!chatFechado && (passo == null ? t == null : passo.semVisor || passo.toques != null && !passo.deslizou))
                            chat = Movel.chatAberto(px, b.w, b.h);
                    } catch (OutOfMemoryError | RuntimeException e) { como += " " + e; }
                    final Teclado achado = t;
                    final String detalhe = como;
                    final Movel.Passo falta = passo;
                    final boolean cortado = fora, verde = verdes;
                    final float[] icone = chat;
                    fio.post(() -> {
                        if (g != geracao) return;
                        acesas = verde;
                        if (cortado && !voltou) { voltarAoJogo(g); return; }
                        if (icone != null) { chatFechado = true; ajeitar(g, new float[][]{{icone[0], icone[1], icone[0], icone[1], 60}}, 0); return; }
                        if (falta == null || falta.toques == null || ++ajustes > 12) { vigia = falta == null ? null : falta.vigia; achou(g, achado, detalhe); return; }
                        if (falta.abriu) aberturas++;
                        if (falta.deslizou) arrastes++;
                        if (falta.tom) tons++;
                        ajeitar(g, falta.toques, 0);
                    });
                }).start();
        });
    }

    /** O jogo ficou metade fora da tela (Samsung): sair para a tela inicial e voltar põe tudo no lugar. Só uma vez por Tocar. */
    private void voltarAoJogo(int g) {
        voltou = true;
        Musica.anotar(this, "jogo fora da tela: saiu e voltou");
        final String app = emFoco;
        Intent i = app == null ? null : getPackageManager().getLaunchIntentForPackage(app);
        if (i == null) { procurar(g); return; }
        i.setPackage(null);
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED);
        voltando = true;
        Ligacao.casa();
        fio.postDelayed(() -> {
            try { startActivity(i); } catch (RuntimeException e) { Musica.anotar(this, "nao voltou ao jogo: " + e); }
            esperarJogo(g, app, 0);
        }, 900);
    }

    /** Celular lento demora a trazer o jogo de volta: só fotografa com ele na frente e a tela já deitada. */
    private void esperarJogo(int g, String app, int vezes) {
        if (g != geracao) return;
        boolean deitada = getResources().getConfiguration().orientation == Configuration.ORIENTATION_LANDSCAPE;
        if (vezes < 30 && !(app.equals(emFoco) && deitada)) { fio.postDelayed(() -> esperarJogo(g, app, vezes + 1), 300); return; }
        fio.postDelayed(() -> { if (g == geracao) { voltando = false; caber(); procurar(g); } }, 1800);
    }

    /** Piano mobile: faz os toques que deixam a música inteira à vista, um de cada vez, e tira outra foto. */
    private void ajeitar(int g, float[][] toques, int i) {
        if (g != geracao || barra == null) return;
        if (i == toques.length) { procurar(g); return; }
        float[] t = toques[i];
        List<float[]> dedo = new ArrayList<>();
        dedo.add(new float[]{Math.max(0, t[0]), Math.max(0, t[1]), Math.max(0, t[2]), Math.max(0, t[3]), 0, t[4]});
        boolean foi = Ligacao.gesto(dedo, null);
        if (!foi) { achou(g, null, "ajuste recusado"); return; }
        fio.postDelayed(() -> ajeitar(g, toques, i + 1), (long) t[4] + (t.length > 5 ? (long) t[5] : t[4] > 500 ? 1000 : 400));      // o jogo demora a aplicar a largura
    }

    private void pronto(int g) {
        preparando = false;
        if (barra == null) return;
        barra.setVisibility(View.VISIBLE);
        caber();
        if (teclado == null) {
            texto.setText(!Ligacao.viva() ? "A ligação caiu. Aperte Tocar de novo." : "Não achei o piano. Sente nele, feche o que estiver na frente das teclas e aperte Tocar.");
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

    private String chave() {
        Point p = new Point();
        janelas.getDefaultDisplay().getRealSize(p);
        return p.x + "x" + p.y;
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
        List<float[]> dedos = new ArrayList<>();
        int dura = 0;
        for (int[] x : plano.gesto(t)) {
            dura = Math.max(dura, x[2]);
            float px = teclado.x[x[0]], py = teclado.y[x[0]];
            dedos.add(new float[]{px, py, px, py, x[1], x[2]});
        }
        final int n = ++passo;
        final long acaba = SystemClock.uptimeMillis() + dura;
        boolean foi = Ligacao.gesto(dedos, ok -> {
            if (n != passo || g != geracao) return;
            if (!ok) { recusado(g); return; }
            passo++;                // respondeu: numa pausa longa, o aviso de "esqueceu" lá embaixo não pode disparar
            cancelados = 0;
            plano.mediu(SystemClock.uptimeMillis() - acaba);
            seguir(g);
        });
        if (!foi) { interromper("Pausei: a ligação caiu. Aperte Tocar de novo."); return; }
        fio.postDelayed(() -> { if (n == passo) cancelado(g); }, dura + 2000L);     // a mão esqueceu de responder
    }

    /** O Android não deixou a mão encostar na tela: insistir não adianta, então diz o que fazer. */
    private void recusado(int g) {
        String e = String.valueOf(Ligacao.ultimoErro);
        Musica.anotar(this, "toque recusado: " + e);
        if (e.contains("INJECT_EVENTS")) interromper("Falta ligar \"Depuração USB (Configurações de segurança)\" nas Opções do desenvolvedor.");
        else cancelado(g);
    }

    private void pessoaEncostou() {
        boolean outra = SystemClock.uptimeMillis() - encostou > 250;
        encostou = SystemClock.uptimeMillis();
        if (tocando && outra) {         // o dedo da pessoa interrompe o gesto do app: recomeça das próximas notas
            passo++;
            Ligacao.soltar();
            final int g = geracao;
            fio.postDelayed(() -> { if (g == geracao && tocando) { plano.irPara(agora() - 60); seguir(g); } }, 250);
        }
        if (!olhando) conferir(geracao, 1);
    }

    /** A pessoa encostou na tela no meio da música: espera ela soltar e vê se o piano continua como estava. */
    private void conferir(int g, int vez) {
        if (vigia == null || g != geracao || !tocando) { olhando = false; return; }
        olhando = true;
        fio.postDelayed(() -> {
            if (g != geracao || !tocando) { olhando = false; return; }
            if (SystemClock.uptimeMillis() - encostou < 600) { conferir(g, vez); return; }
            try { olhar(g, vez); } catch (RuntimeException e) { olhando = false; }
        }, 700);
    }

    private void olhar(int g, int vez) {
        final int[] o = new int[2];
        barra.getLocationOnScreen(o);
        final int[] tapado = {o[0], o[1], o[0] + barra.getWidth(), o[1] + barra.getHeight()};
        final Vigia v = vigia;
        Ligacao.foto(f -> new Thread(() -> {
            final boolean mudou = f != null && v.mudou(f.px, f.w, f.h, tapado);
            fio.post(() -> {
                olhando = false;
                if (g != geracao || !tocando) return;
                if (f == null) { if (vez < 4) conferir(g, vez + 1); return; }
                if (!mudou) return;
                if (vez < 2) { conferir(g, vez + 1); return; }      // um aviso do celular pode ter passado na frente: confirma
                interromper("Você mexeu no piano. Não mexa nele durante a música. Aperte Tocar que eu arrumo.");
            });
        }).start());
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
        tocando = preparando = voltando = olhando = false;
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

    private void soltar() { Ligacao.soltar(); }
}
