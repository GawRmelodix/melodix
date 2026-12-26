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
import android.media.AudioManager;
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
    private TextView botao, texto, pare, musicas, menor, fechar;
    private Lista lista;                        // a telinha das músicas, quando aberta
    private boolean abrindo;                    // a lista vai abrir assim que as teclas presas forem soltas
    private boolean mini;                       // a barra está minimizada: só o piano redondo
    private Teclado teclado;
    private Plano plano;
    private boolean movel;                      // o piano achado é o mobile, que deixa o jogo mais leve
    private boolean menos, avisou;              // vai tocar menos notas; a pessoa já foi avisada
    private double folego;                      // do plano que está tocando (ver Plano.folego)
    private float nivel;                        // velocidade do jogo, acompanhada durante a música
    private Plano outro;                        // com outra quantidade de notas, esperando a próxima batida para entrar
    private double outroFolego;
    private int[] alcance;                      // nota mais grave e mais aguda da música inteira
    private float quadros;                      // por segundo, com o jogo parado; 0: não deu para medir
    private int voltas;                         // quantas vezes saiu do jogo e voltou para endireitar a tela
    private boolean tocando, preparando, chatFechado, voltando;       // voltando: o próprio app saiu do jogo e está voltando
    private long zero, parouEm;                 // relógio: instante em que a música está no ms 0
    private int geracao;                        // muda a cada tocar/parar: respostas atrasadas do Android são ignoradas
    private String jogo, emFoco, tamanho;
    private int passo, cancelados, tentativas;
    private float[] desvio = new float[2];
    private int escondidas;                     // teclas da música que não estão à vista: tocariam uma oitava ao lado
    private boolean refez;                      // já recomeçou o ajuste do zero neste Tocar
    private int esperas;                        // fotos perdidas porque o jogo estava com o véu de neve
    private boolean conferiu;                   // antes de abrir de novo o painel das teclas, tira outra foto para ter certeza
    private int ajustes, aberturas, arrastes, tons;     // piano mobile: o que já foi feito para a música caber na tela
    private Vigia vigia;                        // como o piano estava quando a música começou
    private boolean olhando, religando;
    private final java.util.TreeSet<Integer> presas = new java.util.TreeSet<>();       // teclas que o toque da pessoa interrompeu
    private List<int[]> ultimo = new ArrayList<>();         // último gesto mandado e quando
    private long mandou;
    private boolean acesas;
    private boolean escolhendo, escolheu;       // respondendo à pergunta Mobile ou Desktop; já respondeu nesta entrada no mapa
    private int perguntas;                      // vezes que respondeu neste Tocar
    private long tocouEm;                       // último toque da pessoa com a música parada
    private long encostou;                      // última vez que a pessoa encostou na tela durante a música
    private final BroadcastReceiver telaApagou = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) { interromper("Pausei: a tela apagou"); }
    };

    /** O Melodix Mobile mandou uma música: se a lista estiver aberta, ela aparece na hora. */
    static void chegouMusica() {
        Tocador t = atual;
        if (t != null) t.fio.post(() -> { if (t.lista != null) t.lista.encher(); });
    }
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
        Historico.comecar(this);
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
        if (!Ligacao.viva()) { interromper("Pausei: a ligação caiu"); religar(false); return; }
        String p = Ligacao.emFoco;
        if (p == null || porCima(p)) return;
        emFoco = p;
        // saiu do jogo: não pode continuar tocando na tela de outro app
        if (tocando && jogo != null && !jogo.equals(emFoco)) interromper("Pausei: você saiu do jogo");
    }

    /** Volta sozinho quando a depuração continua ligada; a Mao nova solta os dedos que a antiga deixou presos na tela. */
    private void religar(boolean toca) {
        if (barra == null || religando) return;
        religando = true;
        avisar("A ligação caiu. Religando sozinho, só um instante...");
        Ativador.religar(this, ok -> {
            religando = false;
            Musica.anotar(this, ok ? "religou sozinho" : "nao religou sozinho");
            if (barra == null || tocando || preparando) return;
            if (!ok) texto.setText(Bloqueador.caiu(this, "A ligação caiu. Abra o valkey-luz e toque em Ativar."));
            else if (toca) fio.postDelayed(this::tocar, 400);
            else texto.setText("Pronto, religuei. Aperte Tocar para continuar.");
        });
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
        fecharLista();
        caber();
        if (!voltando) { escolheu = false; if (barra != null) espiar(); }          // entrar no mapa deita a tela: o jogo vai perguntar de novo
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
        int[] c = Papel.cores(this, Papel.BARRA);
        barra.setBackground(new Papel(Papel.imagem(this, Papel.BARRA), c[0], c[1], dp(13), dp(1)));
        pintar(botao, c[2], c[3]);
        pintar(pare, c[4], c[5]);
        musicas.setTextColor(c[5]);
        menor.setTextColor(c[5]);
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
        musicas = item("\u266B", "Suas músicas: trocar de música");
        menor = item("\u2013", "Minimizar a barra");
        fechar = item("X", "Fechar a barra");
        mini = false;
        texto = item("", null);
        vestir();
        texto.setMaxLines(5);
        texto.setTextSize(12);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -1);
        lp.rightMargin = dp(5);
        ImageView piano = desenho();
        piano.setContentDescription("Piano: toque para abrir a barra minimizada");
        LinearLayout.LayoutParams li = new LinearLayout.LayoutParams(dp(38), dp(38));
        li.gravity = Gravity.CENTER_VERTICAL;
        li.rightMargin = dp(6);
        barra.addView(piano, li);
        for (View v : new View[]{botao, pare, texto, musicas, menor, fechar}) barra.addView(v, lp);
        LinearLayout.LayoutParams lt = new LinearLayout.LayoutParams(dp(190), -2);      // se faltar espaço, só o texto encolhe (ver caber); é ele que dá a altura da barra
        lt.gravity = Gravity.CENTER_VERTICAL;
        lt.rightMargin = dp(5);
        texto.setLayoutParams(lt);
        botao.setMinWidth(dp(76));
        aoTocar(botao, () -> { if (tocando) pausar(); else tocar(); });
        aoTocar(pare, () -> confirmar(pare, "Toque de novo em Parar para parar", () -> { parouEm = 0; parar("Do começo"); }));
        musicas.setTextSize(20);
        aoTocar(musicas, this::abrirLista);
        aoTocar(menor, () -> { minimizar(true); if (tocando) pessoaEncostou(); });
        aoTocar(fechar, () -> confirmar(fechar, "Toque de novo no X para fechar", this::sair));
        barra.setOnTouchListener((v, e) -> {        // só um toque da pessoa faz o app conferir o piano: fotografar a música toda pesaria
            if (e.getAction() == MotionEvent.ACTION_OUTSIDE && e.getDeviceId() > 0) { if (tocando) pessoaEncostou(); else espiar(); }      // os toques do app vêm do aparelho 0
            return false;
        });
        View.OnTouchListener arrastar = new View.OnTouchListener() {      // arrastar a barra pelo texto ou pelo desenho
            float x, y, x0, y0;
            @Override public boolean onTouch(View v, MotionEvent e) {
                if (e.getAction() == MotionEvent.ACTION_DOWN) { x0 = e.getRawX(); y0 = e.getRawY(); x = x0 - lugar.x; y = y0 - lugar.y; }
                else if (e.getAction() == MotionEvent.ACTION_MOVE) {
                    lugar.x = Math.round(e.getRawX() - x);
                    lugar.y = Math.max(0, Math.round(e.getRawY() - y));
                    janelas.updateViewLayout(barra, lugar);
                } else if (e.getAction() == MotionEvent.ACTION_UP && mini && Math.hypot(e.getRawX() - x0, e.getRawY() - y0) < dp(10)) {
                    minimizar(false);
                    if (tocando) pessoaEncostou();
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

    /** Minimizada, sobra só o piano redondo: a música continua, e tocar nele abre a barra de novo. */
    private void minimizar(boolean sim) {
        if (barra == null || mini == sim) return;
        mini = sim;
        for (View v : new View[]{botao, pare, texto, musicas, menor, fechar}) v.setVisibility(sim ? View.GONE : View.VISIBLE);
        caber();
    }
    /** Aviso que a pessoa precisa ler: minimizada, a barra se abre. */
    private void avisar(String s) {
        minimizar(false);
        texto.setText(s);
    }

    /** O Android limita a largura das janelas que se ajustam sozinhas, e o X ficava de fora: calcula aqui. */
    private void caber() {
        if (barra == null) return;
        Point p = new Point();
        janelas.getDefaultDisplay().getSize(p);
        if (!mini) musicas.setVisibility(p.x < dp(420) ? View.GONE : View.VISIBLE);        // em pé não cabe, e o piano só aparece deitado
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
                if (feito[0]) {
                    lembrar();
                    acao.run();
                    fio.postDelayed(() -> { if (!tocando && !preparando) sanar(() -> { }); }, 350);
                }
            }
            return feito[0];
        });
    }

    /** Com a música tocando, o primeiro toque só avisa e ela continua: um esbarrão não perde o ponto da música. */
    private View pediu;
    private long pediuEm;
    private boolean pedindo() { return pediu != null && SystemClock.uptimeMillis() - pediuEm < 4000; }
    private void confirmar(View v, String aviso, Runnable acao) {
        boolean mesmo = pedindo() && pediu == v;
        if (tocando && !(mesmo && SystemClock.uptimeMillis() - pediuEm >= 300)) {      // dois toques colados contam como um
            if (!mesmo) { pediu = v; pediuEm = SystemClock.uptimeMillis(); }
            texto.setText(aviso);
            pessoaEncostou();
            return;
        }
        pediu = null;
        acao.run();
    }

    // ---------- trocar de música sem sair do jogo ----------
    private void abrirLista() {
        if (lista != null) { if (lista.minimizada()) lista.minimizar(false); else fecharLista(); return; }
        if (abrindo) return;
        boolean tocava = tocando;
        interromper("Pausei para você escolher a música");       // tocando, a lista ficaria na frente das teclas
        abrindo = true;
        // soltar as teclas presas é um toque nelas: com a lista já aberta, ele escolhia uma música sozinho
        if (tocava) fio.postDelayed(() -> sanar(() -> fio.postDelayed(this::mostrarLista, 120)), 350);
        else mostrarLista();
    }
    private void mostrarLista() {
        abrindo = false;
        if (barra == null || lista != null || tocando || preparando) return;       // apertou Tocar enquanto ela abria
        try { lista = new Lista(this, janelas, this::trocar, () -> { fecharLista(); espiar(); }); }
        catch (RuntimeException e) { Musica.anotar(this, "lista: " + e); }
    }
    private void fecharLista() {
        if (lista == null) return;
        lista.fechar();
        lista = null;
    }
    private void trocar(Historico.Musica m) {
        String d = Historico.dados(this, m.id);
        if (d == null) { lista.encher(); return; }
        fecharLista();
        if (d.equals(dados)) { texto.setText(titulo + "\nAperte Tocar"); return; }      // a mesma: continua de onde parou
        titulo = m.titulo;
        dados = d;
        Musica.guardar(this, titulo, dados);
        carregar();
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
        quadros = 0;
        menos = avisou = false;
        try {
            int[][] d = Plano.ler(dados);
            plano = new Plano(d, 0, 0);          // inteira: serve para saber quais teclas têm de estar à vista
            alcance = plano.alcance();
            Musica.anotar(this, "peso " + Math.round(Plano.peso(d)) + " teclas por segundo");
        }
        catch (RuntimeException e) { Musica.anotar(this, "musica invalida: " + e); return; }
        Musica.anotar(this, "carregou " + plano.notas.size() + " notas");
        Musica.barraAberta(this, true);
        mostrarBarra();
        texto.setText(titulo + "\nSente no piano e aperte Tocar");
        escolheu = false;
        espiar();           // pode já estar sentada, com a pergunta na tela
    }

    /** Menos notas só quando os dois acontecem: o jogo está lento e a música é pesada. Quanto mais lento, menos notas. */
    private void planejar() {
        int[][] d = Plano.ler(dados);
        folego = Plano.pesada(d) ? Plano.folego(Musica.velocidade(this, nivel, movel)) : 0;
        plano = new Plano(d, folego, Musica.atraso(this, movel));
        menos = plano.notas.size() < d.length * .97f;
        outro = null;
    }

    private static final float TOCANDO = 30;    // com a música tocando: daí para cima, todas as notas (no A05 frio, 28 a 32 no trecho cheio soou igual ao PC)
    /** Durante a música pesada, mede de tempos em tempos e muda aos poucos: um engasgo só não tira notas. */
    private void acompanhar(int g) {
        if (g != geracao || !tocando) return;
        Ligacao.quadros(emFoco, q -> {
            if (g != geracao || !tocando) return;
            if (q > 0 && agora() > 1500) {
                nivel += (Math.min(60, q * Plano.CHEIA / TOCANDO) - nivel) * .4f;
                float vale = Musica.velocidade(this, nivel, movel);
                double f = Plano.folego(folego == 0 ? vale + 4 : vale - 1);            // tocando tudo, só tira notas abaixo de uns 27 quadros; volta a todas com 31
                if ((f == 0) != (folego == 0) || Math.abs(f - folego) > 8) mudar(g, f);
            }
            fio.postDelayed(() -> acompanhar(g), 14000);       // medir também pesa no jogo (uns 15% por um instante, no A05): poucas vezes
        });
    }
    private void mudar(int g, double f) {
        final String musica = dados;
        final int atraso = Musica.atraso(this, movel);
        new Thread(() -> {
            final Plano p = new Plano(Plano.ler(musica), f, atraso);
            fio.post(() -> { if (g == geracao && tocando) { outro = p; outroFolego = f; } });
        }).start();
    }

    private void sair() {
        parar(null);
        Musica.barraAberta(this, false);
        tirarJanelas();
        stopSelf();
    }

    private void tirarJanelas() {
        fecharLista();
        if (barra != null) { janelas.removeView(barra); barra = null; }
    }

    // ---------- a pessoa sentou: Mobile ou Desktop? ----------
    // sempre o mobile, que deixa o jogo mais leve em qualquer celular; se a pessoa já estiver no pc, a música toca nele do mesmo jeito
    /** Sentar no piano é um toque: logo depois de cada um, fica olhando se o jogo perguntou. */
    private void espiar() {
        final long toque = tocouEm = SystemClock.uptimeMillis();
        fio.postDelayed(() -> { if (toque == tocouEm && podeEspiar()) Ligacao.pergunta(8000, r -> { if (r != null && toque == tocouEm && podeEspiar()) escolher(r, 0); }); }, 300);
    }
    private boolean podeEspiar() {
        return barra != null && lista == null && !tocando && !preparando && !escolhendo && !escolheu && !voltando && Ligacao.viva() && emFoco != null && emFoco.startsWith("com.roblox")
                && getResources().getConfiguration().orientation == Configuration.ORIENTATION_LANDSCAPE;
    }

    /** Responde e olha de novo, para ter certeza de que o jogo ouviu: com ele travando, às vezes só um dos dois toques vale. */
    private void escolher(float[] r, int vez) {
        escolhendo = true;
        responder(r, vez);
        fio.postDelayed(() -> Ligacao.pergunta(0, sobrou -> {
            if (sobrou != null) { insistir(sobrou, vez); return; }
            fio.postDelayed(() -> Ligacao.pergunta(0, voltou -> {       // sumiu mesmo? uma foto só pode pegar o quadro mudando de cor
                if (voltou != null) { insistir(voltou, vez); return; }
                escolhendo = false;
                if (barra == null || !Ligacao.viva()) return;
                escolheu = true;
                Musica.anotar(this, "escolheu o piano mobile, vez " + (vez + 1));
                avisar("Escolhi o piano Mobile para você. Aperte Tocar.");
            }), 350);
        }), r[3] > 0 || vez == 0 ? 900 : 1900);
    }

    private void insistir(float[] r, int vez) {
        if (vez < 5 && barra != null) { escolher(r, vez + 1); return; }
        escolhendo = false;
        if (barra != null) avisar("O jogo não respondeu. Toque duas vezes em Mobile.");
    }

    /** O jogo pede dois toques no mesmo quadro; se o primeiro já valeu, só falta um. */
    private void responder(float[] r, int vez) {
        float x = r[0], y = r[2];
        int entre = vez == 0 ? 300 : 1000;          // celular travando pode juntar dois toques colados num só
        List<float[]> d = new ArrayList<>();
        d.add(new float[]{x, y, x, y, 0, 70});
        if (r[3] == 0) d.add(new float[]{x, y, x, y, entre, entre + 70});
        Ligacao.gesto(d, ok -> { });
    }
    // ---------- achar o piano ----------
    private void tocar() {
        if (plano == null || preparando || religando) return;
        fecharLista();          // não pode sair na foto do piano nem engolir as notas
        if (escolhendo) { texto.setText("Escolhendo o piano..."); fio.postDelayed(this::tocar, 500); return; }
        if (!Ligacao.viva()) {
            texto.setText("Conectando...");
            Ligacao.tentar(this, ok -> { if (ok) fio.postDelayed(this::tocar, 400); else religar(true); });
            return;
        }
        preparando = true;
        tentativas = ajustes = aberturas = arrastes = tons = perguntas = 0;
        vigia = null;
        acesas = false;
        desvio = new float[2];
        voltas = 0;
        chatFechado = voltando = refez = conferiu = false;
        esperas = 0;
        escondidas = 0;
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

    /** Celular lento pode demorar a desenhar o piano ou a esconder a barra: tenta cinco vezes antes de desistir.
     *  Logo depois de tocar as teclas ficam verdes uns 4 segundos e não dá para reconhecer o teclado: aí espera apagarem. */
    private void achou(int g, Teclado t, String detalhe) {
        if (g != geracao) return;
        if (t == null && ++tentativas < (acesas ? 8 : 5)) { fio.postDelayed(() -> { if (g == geracao) procurar(g); }, 400); return; }
        Musica.anotar(this, (t != null ? "achou o piano" : "nao achou o piano") + ", tentativa " + (tentativas + 1) + ", " + detalhe);
        teclado = t;
        if (t == null || escondidas > MUITAS || barra == null) { pronto(g); return; }
        if (parouEm > 0 && quadros > 0) { planejar(); pronto(g); return; }      // continuando a mesma música: nada muda no meio
        barra.setVisibility(View.VISIBLE);
        texto.setText("Medindo a velocidade do jogo...");
        final boolean[] mediu = {false};
        java.util.function.Consumer<Float> fim = q -> {
            if (mediu[0] || g != geracao) return;
            mediu[0] = true;
            quadros = nivel = q;
            planejar();
            Musica.anotar(this, Math.round(q) + " quadros por segundo, " + Math.round(Musica.calor(this)) + " graus, " + (movel ? "piano mobile, " : "piano pc, ") + plano.notas.size() + " notas");
            pronto(g);
        };
        final float[] melhor = {0};
        fio.postDelayed(() -> fim.accept(melhor[0]), 7000);        // celular travado não pode impedir a música
        medir(g, 1, melhor, fim);
    }

    /** Um engasgo de um segundo não pode tirar notas da música: só é lento se for lento em três medidas. */
    private void medir(int g, int vez, float[] melhor, java.util.function.Consumer<Float> fim) {
        Ligacao.quadros(emFoco, q -> {
            if (g != geracao) return;
            melhor[0] = Math.max(melhor[0], q);
            Musica.anotar(this, "medida " + vez + ": " + Math.round(q));
            if (melhor[0] >= Plano.CHEIA || vez >= 3) fim.accept(melhor[0]);
            else medir(g, vez + 1, melhor, fim);
        });
    }

    private void fotografar(int g) {
        final boolean[] veio = {false};
        fio.postDelayed(() -> {         // sem isso, uma foto que nunca chega deixaria a barra escondida para sempre
            if (veio[0]) return;
            veio[0] = true;
            achou(g, null, "a foto nao chegou");
        }, 12000);
        Ligacao.foto(b -> {
                if (veio[0]) return;
                veio[0] = true;
                new Thread(() -> {
                    Teclado t = null;
                    Movel.Passo passo = null;
                    String como = "sem imagem";
                    boolean fora = false, verdes = false, neve = false;
                    float[] chat = null, pergunta = null;
                    if (b != null) try {
                        como = b.w + "x" + b.h;
                        int[] px = b.px;
                        pergunta = Pergunta.achar(px, b.w, b.h);
                        neve = Movel.veu(px, b.w, b.h);
                        verdes = Teclado.acesas(px);
                        fora = Movel.deslocado(px, b.w, b.h);
                        int[] a = alcance;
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
                    final boolean cortado = fora, verde = verdes, nevando = neve;
                    final float[] icone = chat, opcoes = pergunta;
                    final boolean noMovel = como.contains(" mobile, ");
                    fio.post(() -> {
                        if (g != geracao) return;
                        if (opcoes != null && ++perguntas <= 4) {
                            Musica.anotar(this, "respondeu a pergunta: mobile");
                            escolheu = true;
                            responder(opcoes, perguntas - 1);
                            fio.postDelayed(() -> { if (g == geracao) procurar(g); }, 1900);
                            return;
                        }
                        if (nevando && ++esperas <= 40) {       // dura uns segundos: mexer agora seria mexer às cegas
                            if (barra == null) return;
                            barra.setVisibility(View.VISIBLE);
                            texto.setText("Esperando a neve do jogo passar...");
                            fio.postDelayed(() -> { if (g == geracao) procurar(g); }, 900);
                            return;
                        }
                        if (falta != null && movel != noMovel) { movel = noMovel; quadros = 0; }
                        acesas = verde;
                        if (falta != null && falta.abriu && aberturas > 0 && !conferiu) {       // o véu pode estar começando ou acabando
                            conferiu = true;
                            fio.postDelayed(() -> { if (g == geracao) procurar(g); }, 1500);
                            return;
                        }
                        if (cortado && voltas == 0) { voltarAoJogo(g); return; }
                        if (icone != null) { chatFechado = true; ajeitar(g, new float[][]{{icone[0], icone[1], icone[0], icone[1], 60}}, 0); return; }
                        if (falta == null || falta.toques == null || ++ajustes > 12) { vigia = falta == null ? null : falta.vigia; escondidas = falta == null ? 0 : falta.faltam;
                            if (escondidas > MUITAS && !refez) {        // um toque do ajuste pode ter se perdido: recomeça do zero uma vez
                                Musica.anotar(this, "refez o ajuste, " + detalhe);
                                refez = true;
                                ajustes = aberturas = arrastes = tons = 0;
                                desvio = new float[2];
                                procurar(g);
                                return;
                            }
                            if (cortado && achado == null && voltas < 2) {       // a primeira volta às vezes não endireita
                                ajustes = aberturas = arrastes = tons = 0;
                                desvio = new float[2];
                                voltarAoJogo(g);
                                return;
                            }
                            achou(g, achado, detalhe);
                            return;
                        }
                        if (falta.abriu) aberturas++;
                        if (falta.deslizou) arrastes++;
                        if (falta.tom) tons++;
                        ajeitar(g, falta.toques, 0);
                    });
                }).start();
        });
    }

    /** O jogo ficou metade fora da tela (Samsung): sair para a tela inicial e voltar põe tudo no lugar. No máximo duas vezes por Tocar. */
    private void voltarAoJogo(int g) {
        voltas++;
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
        final long pausa = t.length > 5 ? (long) t[5] : t[4] > 500 ? 1000 : 400;      // o jogo demora a aplicar a largura
        final boolean[] respondeu = {false};
        boolean foi = Ligacao.gesto(dedo, ok -> {
            if (respondeu[0] || g != geracao) return;
            respondeu[0] = true;
            if (!ok && Ligacao.viva()) {
                String e = Ligacao.erroDoToque(), aviso = semToque(e);
                Musica.anotar(this, "ajuste recusado: " + e);
                if (aviso != null) { parar(aviso); return; }
            }
            fio.postDelayed(() -> ajeitar(g, toques, i + 1), pausa);
        });
        if (!foi) { achou(g, null, "ajuste recusado"); return; }
        fio.postDelayed(() -> { if (!respondeu[0]) { respondeu[0] = true; ajeitar(g, toques, i + 1); } }, (long) t[4] + pausa + 8000);
    }

    /** O que a pessoa precisa fazer quando o Android não aceita toque nenhum; null: foi só um toque interrompido. */
    private static String semToque(String e) {
        return e.contains("INJECT_EVENTS") ? "Falta ligar \"Depuração USB (Configurações de segurança)\" nas Opções do desenvolvedor."
                : e.contains(Mao.RECUSOU) ? "O celular não está aceitando os toques. Reinicie o celular, abra o valkey-luz e toque em Ativar." : null;
    }

    private void pronto(int g) {
        preparando = false;
        if (barra == null) return;
        barra.setVisibility(View.VISIBLE);
        caber();
        if (teclado == null) {
            avisar(!Ligacao.viva() ? Bloqueador.caiu(this, "A ligação caiu. Aperte Tocar de novo.") : "Não achei o piano. Sente nele, feche o que estiver na frente das teclas e aperte Tocar.");
            return;
        }
        if (escondidas > MUITAS) {           // poucas quase não se notam; muitas estragam a música inteira
            Musica.anotar(this, "nao tocou: " + escondidas + " teclas escondidas");
            avisar(escondidas + " teclas da música estão escondidas. Feche o chat e o que estiver na frente do piano, levante, sente de novo e aperte Tocar.");
            return;
        }
        jogo = emFoco;
        tamanho = chave();
        tocando = true;
        botao.setText("Pausar");
        boolean aviso = menos && !avisou;
        if (aviso) avisar((Musica.pediuLeve(this) ? "Modo leve" : Plano.folego(nivel) == 0 ? "Celular quente" : "Jogo lento") + ": vou tocar menos notas nas partes cheias.");
        else texto.setText("Piano encontrado");
        avisou |= aviso;
        cancelados = 0;
        acordada(true);
        plano.irPara(parouEm);
        zero = SystemClock.uptimeMillis() + (aviso ? 3500 : 900) - parouEm;
        fio.postDelayed(() -> sanar(() -> seguir(g)), 300);
        relogio(g);
        if (Plano.pesada(Plano.ler(dados))) fio.postDelayed(() -> acompanhar(g), 6000);
    }

    private static final int MUITAS = 4;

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
        boolean mudo = getSystemService(AudioManager.class).getStreamVolume(AudioManager.STREAM_MUSIC) == 0;      // tocava certo e a pessoa não ouvia nada
        if (agora() > 0 && !pedindo()) texto.setText(String.format("%s\n%d:%02d / %d:%02d", mudo ? "Volume no zero: aumente o som do celular" : titulo, t / 60, t % 60, f / 60, f % 60));
        fio.postDelayed(() -> relogio(g), 1000);
    }

    private void seguir(int g) {
        if (g != geracao || !tocando) return;
        if (plano.acabou()) { parouEm = 0; parar("Fim da música"); return; }
        if (outro != null && outro.assumir(plano)) {
            plano = outro;
            folego = outroFolego;
            outro = null;
            Musica.anotar(this, "em " + agora() / 1000 + " s mudou para " + plano.notas.size() + " notas, velocidade " + Math.round(nivel) + ", " + Math.round(Musica.calor(this)) + " graus");
        }
        long t = agora(), tarde = t - plano.proxima();
        if (tarde > 350) { zero += tarde; t = plano.proxima(); }    // o celular engasgou: continua daqui em vez de despejar as notas juntas
        if (plano.proxima() - t > 60) { fio.postDelayed(() -> seguir(g), Math.min(200, plano.proxima() - t - 40)); return; }
        List<float[]> dedos = new ArrayList<>();
        int dura = 0;
        ultimo = new ArrayList<>();
        mandou = SystemClock.uptimeMillis();
        for (int[] x : plano.gesto(t)) {
            ultimo.add(x);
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
        if (!foi) { interromper("Pausei: a ligação caiu"); religar(false); return; }
        fio.postDelayed(() -> { if (n == passo) cancelado(g); }, dura + 2000L);     // a mão esqueceu de responder
    }

    /** O Android não deixou a mão encostar na tela: insistir não adianta, então diz o que fazer. */
    private void recusado(int g) {
        String e = Ligacao.erroDoToque(), aviso = semToque(e);
        Musica.anotar(this, "toque recusado: " + e);
        if (aviso != null) interromper(aviso);
        else cancelado(g);
    }

    private void pessoaEncostou() {
        boolean outra = SystemClock.uptimeMillis() - encostou > 250;
        encostou = SystemClock.uptimeMillis();
        if (tocando && outra) {         // o dedo da pessoa interrompe o gesto do app: recomeça das próximas notas
            passo++;
            lembrar();
            Ligacao.soltar();
            final int g = geracao, n = passo;
            fio.postDelayed(() -> { if (g == geracao && tocando && n == passo) sanar(() -> { if (g == geracao && tocando && n == passo) { plano.irPara(agora() - 60); seguir(g); } }); }, 250);
        }
        if (!olhando) conferir(geracao, 1);
    }

    /** Quando a pessoa encosta, o Android cancela os dedos do app, e no piano mobile a tecla cancelada fica presa até ser tocada de novo. */
    private void lembrar() {
        long t = SystemClock.uptimeMillis() - mandou;
        for (int[] x : ultimo) if (x[1] <= t && t < x[2] + 60) presas.add(x[0]);
        ultimo = new ArrayList<>();
    }

    /** Um toque curto nas teclas presas solta todas; depois segue. */
    private void sanar(Runnable depois) {
        List<float[]> d = new ArrayList<>();
        if (teclado != null && jogo != null && jogo.equals(emFoco))
            for (int a : presas) if (d.size() < Plano.DEDOS) d.add(new float[]{teclado.x[a], teclado.y[a], teclado.x[a], teclado.y[a], 0, 60});
        if (!d.isEmpty()) presas.clear();
        final boolean[] foi = {false};
        Runnable um = () -> { if (!foi[0]) { foi[0] = true; depois.run(); } };
        if (d.isEmpty() || !Ligacao.gesto(d, ok -> um.run())) um.run();
        else fio.postDelayed(um, 600);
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
            final boolean neve = f != null && Movel.veu(f.px, f.w, f.h), mudou = f != null && !neve && v.mudou(f.px, f.w, f.h, tapado);
            fio.post(() -> {
                olhando = false;
                if (g != geracao || !tocando) return;
                if (neve) { conferir(g, vez); return; }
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
            if (aviso != null) avisar(aviso);
        }
    }

    private void soltar() { Ligacao.soltar(); }
}

