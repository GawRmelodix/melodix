package br.valkeyluz;

import android.content.Context;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.Point;
import android.graphics.drawable.GradientDrawable;
import android.text.TextUtils;
import android.text.format.DateUtils;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.List;
import java.util.function.Consumer;

/** A telinha no meio do jogo com as músicas convertidas. Fecha antes de tocar: por cima das teclas ela engoliria os toques. */
final class Lista {
    private final Context c;
    private final WindowManager janelas;
    private final Consumer<Historico.Musica> escolheu;
    private final Runnable fechou;
    private final LinearLayout tudo, linhas;
    private final ScrollView rolo;
    private final TextView nome, menor;
    private final WindowManager.LayoutParams lugar;
    private final int[] cor;
    private boolean mini;

    Lista(Context c, WindowManager janelas, Consumer<Historico.Musica> escolheu, Runnable fechou) {
        this.c = c;
        this.janelas = janelas;
        this.escolheu = escolheu;
        this.fechou = fechou;
        cor = Papel.cores(c, Papel.HISTORICO);
        tudo = new LinearLayout(c);
        tudo.setOrientation(LinearLayout.VERTICAL);
        tudo.setPadding(dp(8), dp(6), dp(8), dp(8));
        tudo.setBackground(new Papel(Papel.imagem(c, Papel.HISTORICO), cor[0], cor[1], dp(13), dp(1)));
        LinearLayout topo = new LinearLayout(c);
        topo.setGravity(Gravity.CENTER_VERTICAL);
        nome = letra("Suas músicas", 16);
        nome.setPadding(dp(6), 0, dp(6), 0);
        nome.setGravity(Gravity.CENTER_VERTICAL);
        nome.setMinHeight(dp(42));
        menor = botao("\u2013", "Minimizar a lista de músicas");
        TextView x = botao("X", "Fechar a lista de músicas");
        topo.addView(nome, new LinearLayout.LayoutParams(0, -2, 1));
        topo.addView(menor);
        topo.addView(x);
        tudo.addView(topo);
        linhas = new LinearLayout(c);
        linhas.setOrientation(LinearLayout.VERTICAL);
        rolo = new ScrollView(c);
        rolo.addView(linhas);
        tudo.addView(rolo, new LinearLayout.LayoutParams(-1, 0, 1));
        menor.setOnClickListener(v -> minimizar(!mini));
        x.setOnClickListener(v -> fechou.run());
        lugar = new WindowManager.LayoutParams(-2, -2, WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE, PixelFormat.TRANSLUCENT);
        lugar.gravity = Gravity.TOP | Gravity.CENTER_HORIZONTAL;
        nome.setOnTouchListener(new View.OnTouchListener() {       // arrasta pelo nome; minimizada, um toque abre
            float x, y, x0, y0;
            @Override public boolean onTouch(View v, MotionEvent e) {
                if (e.getAction() == MotionEvent.ACTION_DOWN) { x0 = e.getRawX(); y0 = e.getRawY(); x = x0 - lugar.x; y = y0 - lugar.y; }
                else if (e.getAction() == MotionEvent.ACTION_MOVE) {
                    lugar.x = Math.round(e.getRawX() - x);
                    lugar.y = Math.max(0, Math.round(e.getRawY() - y));
                    janelas.updateViewLayout(tudo, lugar);
                } else if (e.getAction() == MotionEvent.ACTION_UP && mini && Math.hypot(e.getRawX() - x0, e.getRawY() - y0) < dp(10)) minimizar(false);
                return true;
            }
        });
        encher();
        medir();
        janelas.addView(tudo, lugar);
    }

    boolean minimizada() { return mini; }
    void fechar() { janelas.removeView(tudo); }

    void minimizar(boolean sim) {
        mini = sim;
        rolo.setVisibility(sim ? View.GONE : View.VISIBLE);
        menor.setText(sim ? "+" : "\u2013");
        menor.setContentDescription(sim ? "Abrir a lista de músicas" : "Minimizar a lista de músicas");
        medir();
        janelas.updateViewLayout(tudo, lugar);
    }

    /** No meio da tela, mas abaixo da barrinha. */
    private void medir() {
        Point p = new Point();
        janelas.getDefaultDisplay().getSize(p);
        lugar.x = 0;
        lugar.width = Math.min(dp(mini ? 240 : 440), p.x - dp(16));
        lugar.height = mini ? -2 : Math.min(dp(330), p.y - dp(68));
        lugar.y = mini ? dp(60) : Math.max(dp(60), (p.y - lugar.height) / 2);
    }

    /** Também quando o Melodix Mobile manda uma música com a lista aberta. */
    void encher() {
        linhas.removeAllViews();
        List<Historico.Musica> l = Historico.lista(c);
        if (l.isEmpty()) {
            TextView t = letra("Nenhuma música ainda.\nConverta uma no Melodix Mobile ou abra um MIDI no valkey-luz: ela aparece aqui.", 14);
            t.setPadding(dp(8), dp(12), dp(8), dp(12));
            linhas.addView(t);
            return;
        }
        long toca = Historico.chave(Tocador.dados);        // pelo nome não dá: a de teste pode já estar aqui com outro
        for (Historico.Musica m : l) {
            boolean esta = m.chave == toca;
            TextView t = letra(m.titulo + "\n" + String.format("%d:%02d, %d notas, ", m.dura / 60000, m.dura / 1000 % 60, m.notas)
                    + (Historico.deTeste(m) ? "para testar" : DateUtils.getRelativeTimeSpanString(m.quando, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS)), 14);
            t.setMaxLines(3);
            t.setEllipsize(TextUtils.TruncateAt.END);
            t.setGravity(Gravity.CENTER_VERTICAL);
            t.setMinHeight(dp(50));
            t.setPadding(0, dp(5), dp(12), dp(5));
            t.setTextColor(esta ? cor[3] : cor[5]);
            t.setContentDescription((esta ? "Escolhida: " : "Escolher ") + m.titulo);
            t.setOnClickListener(v -> escolheu.accept(m));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
            lp.topMargin = dp(6);
            LinearLayout linha = new LinearLayout(c);
            TextView coracao = letra("", 19);
            coracao.setGravity(Gravity.CENTER);
            coracao.setMinWidth(dp(48));
            linha.addView(coracao, new LinearLayout.LayoutParams(-2, -1));
            linha.addView(t, new LinearLayout.LayoutParams(0, -2, 1));
            if (!m.fixa) {
                TextView lixo = letra("\uD83D\uDDD1", 18);
                lixo.setGravity(Gravity.CENTER);
                lixo.setMinWidth(dp(52));
                lixo.setContentDescription("Apagar da lista: " + m.titulo);
                lixo.setOnClickListener(v -> {
                    if (lixo.getTag() == null) {          // um esbarrão não apaga: o segundo toque confirma
                        lixo.setTag(1);
                        lixo.setText("Apagar?");
                        lixo.setTextSize(14);
                        lixo.setPadding(dp(8), 0, dp(8), 0);
                        lixo.postDelayed(() -> { lixo.setTag(null); lixo.setText("\uD83D\uDDD1"); lixo.setTextSize(18); lixo.setPadding(0, 0, 0, 0); }, 4000);
                        return;
                    }
                    br.valkeyluz.Musica.apagar(c, m);
                    linhas.post(this::encher);
                });
                linha.addView(lixo, new LinearLayout.LayoutParams(-2, -1));
            }
            marcar(linha, coracao, m, esta);
            coracao.setOnClickListener(v -> {
                m.favorita = !m.favorita;
                Historico.favoritar(c, m.id, m.favorita);
                linhas.post(this::encher);          // a favorita sobe para o alto na hora
            });
            linhas.addView(linha, lp);
        }
    }

    /** Favorita: o emoji escolhido na Personalização e a borda da cor dele. As outras ficam com um coração vazio. */
    private void marcar(LinearLayout linha, TextView coracao, Historico.Musica m, boolean esta) {
        String[] f = Papel.favorita(c);
        boolean tem = new Paint().hasGlyph(f[0]);        // celular antigo pode não ter o emoji: vai um coração da mesma cor
        coracao.setText(!m.favorita ? "\u2661" : tem ? f[0] : "\u2665");
        coracao.setTextColor(m.favorita && !tem ? Color.parseColor(f[1]) : esta ? cor[3] : cor[5]);
        coracao.setContentDescription((m.favorita ? "Tirar das favoritas: " : "Favoritar ") + m.titulo);
        GradientDrawable g = new GradientDrawable();
        g.setColor(esta ? cor[2] : cor[4]);
        g.setCornerRadius(dp(9));
        if (m.favorita) g.setStroke(dp(2), Color.parseColor(f[1]));
        linha.setBackground(g);
    }

    private int dp(float v) { return Math.round(v * c.getResources().getDisplayMetrics().density); }
    private TextView letra(String s, int tamanho) {
        TextView t = new TextView(c);
        t.setText(s);
        t.setTextSize(tamanho);
        t.setTextColor(cor[5]);
        return t;
    }
    private TextView botao(String s, String descricao) {
        TextView t = letra(s, 17);
        t.setContentDescription(descricao);
        t.setGravity(Gravity.CENTER);
        t.setMinWidth(dp(46));
        t.setMinHeight(dp(42));
        return t;
    }
}