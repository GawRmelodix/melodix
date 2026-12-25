package br.valkeyluz;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * O piano "mobile" do jogo: teclas grandes que mostram só um pedaço das 88, com uma barra que desliza.
 * Para tocar sem deslizar no meio da música, liga o modo de dois teclados com teclas estreitas e aponta
 * o de baixo para os graves e o de cima para os agudos. Trabalha só com a foto: a cada passo devolve os
 * toques que faltam ou o teclado pronto.
 */
final class Movel {
    static final class Passo {
        Teclado teclado;
        Vigia vigia;                            // vem junto com o teclado: serve para notar se alguém mexer no piano depois
        float[][] toques;                       // {x, y, x final, y final, ms[, espera depois]}
        boolean abriu, deslizou, tom, semVisor;     // semVisor: algo tapa o visor azul, então não deu para conferir o tom
        int faltam;                             // teclas da música que ficaram escondidas (tocam uma oitava ao lado)
    }

    private static final class Fileira {
        float larg, fase, yBranca, yPreta;      // fase: x da divisa que fica à esquerda da branca de grau `grau`
        int topo, base, grau;
    }

    private static final int TODAS = 52;        // brancas de A0 a C8
    private static final int[] SEMI = {0, 2, 4, 5, 7, 9, 11};
    private static final float COBERTO = .13f;  // canto esquerdo: o jogo põe avisos em cima das teclas

    private final int[] px;
    private final int w, h;
    private final List<Fileira> fileiras = new ArrayList<>();
    private final List<int[]> barras = new ArrayList<>();       // {topo, base, esquerda, direita}, de cima para baixo
    private int esq, dir;
    private int morto0, morto1;                 // coluna invisível do jogo embaixo dos botões da direita: engole os toques

    private Movel(int[] px, int w, int h) { this.px = px; this.w = w; this.h = h; }

    /**
     * `lo` e `hi`: nota mais grave e mais aguda da música. Null se este piano não está na foto.
     * `desvio`: quanto errar de propósito em cada barra (de baixo para cima). Quando a Samsung encolhe o jogo, a barra
     * para longe do dedo: a cada foto ele mede onde as teclas foram parar e compensa. Começa com zeros.
     */
    static Passo proximo(int[] px, int w, int h, int lo, int hi, boolean jaAbriu, int arrastes, float[] desvio) {
        return proximo(px, w, h, lo, hi, jaAbriu, arrastes, desvio, 0);
    }
    /** `tons`: quantas vezes já tentou voltar o tom para 0. */
    static Passo proximo(int[] px, int w, int h, int lo, int hi, boolean jaAbriu, int arrastes, float[] desvio, int tons) {
        Movel m = new Movel(px, w, h);
        Passo p = new Passo();
        float[][] painel = m.painel();
        if (painel != null) { p.toques = painel; return p; }
        m.acharVisor();
        p.semVisor = m.visor == null;
        int tom = m.visor == null || tons >= 3 ? 0 : m.tom();
        if (tom != 0) {                         // com o tom fora do 0 a música inteira sai errada
            float l = m.visor[1] - m.visor[0], x = m.visor[1] + l * (tom > 0 ? .444f : .79f), y = (m.visor[2] + m.visor[3]) / 2f;
            p.toques = new float[Math.min(40, Math.abs(tom))][];
            Arrays.fill(p.toques, new float[]{x, y, x, y, 50, 180});
            p.tom = true;
            return p;
        }
        if (!m.ler()) return m.visor == null || jaAbriu ? null : m.abrir(p);       // é o piano mobile, mas com teclas que não dá para usar
        int a = indice(lo, false), b = indice(hi, true);
        float W = m.dir - m.esq, d = m.fileiras.get(0).larg;
        float util = (m.morto1 > 0 ? m.morto0 : m.dir) - m.esq, cabem = (util - W * COBERTO) / d - 1 + (m.fileiras.size() - 1) * (util / d - 1);
        float altas = 0;
        for (Fileira f : m.fileiras) altas += f.base - f.topo;
        // teclas compridas demais passam por trás dos botões do jogo, que engolem os toques
        if ((b - a + 1 > cabem || altas > W * .16f) && !jaAbriu) return m.abrir(p);
        if (arrastes < 3) {
            List<float[]> t = new ArrayList<>();
            float fimBaixo = 0;
            for (int i = m.fileiras.size() - 1; i >= 0; i--) {
                float l = m.fileiras.get(i).larg, total = TODAS * l, quero;
                if (i == m.fileiras.size() - 1) {
                    quero = Math.max(0, Math.min(total - W, a * l - COBERTO * W));
                    fimBaixo = (float) Math.floor((quero + util) / l - 1);
                } else quero = Math.max(0, Math.min(total - W, Math.min((b + 1.15f) * l - util, (fimBaixo + .9f) * l)));
                int[] c = m.barras.get(i);
                float centro = m.esquerdaDaBarra(quero, l) + (W - 2 * m.margem()) * W / total / 2, atual = (c[2] + c[3]) / 2f, y = (c[0] + c[1]) / 2f;
                int k = m.fileiras.size() - 1 - i, g = m.primeira(i);
                float falta = g == PERDIDA ? centro - atual : (quero - (g * l - m.fileiras.get(i).fase + m.esq)) * (W - 2 * m.margem()) / total;
                if (Math.abs(falta) <= W * .006f) continue;
                if (arrastes > 0) desvio[k] += falta;
                float ate = Math.max(m.esq + W * .02f, Math.min(m.dir - W * .02f, centro + desvio[k]));
                t.add(new float[]{atual, y, ate, y, 350});
            }
            if (!t.isEmpty()) { p.toques = t.toArray(new float[0][]); p.deslizou = true; return p; }
        }
        m.montar(p, lo, hi);                    // se não deu certo, volta sem teclado: o app tenta outra foto
        return p;
    }

    /** Aperta o botão que abre o painel de tamanho das teclas. */
    private Passo abrir(Passo p) {
        float x, y;
        if (visor != null) { x = visor[0] - (visor[1] - visor[0]) * .186f; y = (visor[2] + visor[3]) / 2f; }
        else { x = esq + (dir - esq) * .2008f; y = barras.get(0)[0] - (dir - esq) * .023f; }
        p.toques = new float[][]{{x, y, x, y, 60}};
        p.abriu = true;
        return p;
    }

    // ---------- visor azul e número do tom ----------
    private int[] visor;                        // {esquerda, direita, topo, base} do retângulo azul com o nome do instrumento
    private static boolean azul(int c) { int r = c >> 16 & 255, g = c >> 8 & 255; return (c & 255) > 190 && r < 90 && g > 110 && g < 190; }

    /** O visor continua igual com qualquer tamanho de tecla, então serve de guia quando elas estão irreconhecíveis. */
    private void acharVisor() {
        List<int[]> faixas = new ArrayList<>();             // {esquerda, direita, topo, base, linhas}
        for (int y = 0; y < h; y++) {
            int a = 0, b = 0;
            for (int x = 0; x < w; x++) {
                if (!azul(cor(x, y))) continue;
                int i = x;
                while (x < w && azul(cor(x, y))) x++;
                if (x - i > b - a) { a = i; b = x; }
            }
            if (b - a < w * .18f) continue;                 // o visor do piano pc é mais estreito
            int[] f = null;
            for (int[] q : faixas) if (Math.abs(q[0] - a) <= 3 && Math.abs(q[1] - b) <= 3) f = q;
            if (f == null) faixas.add(f = new int[]{a, b, y, y, 0});
            f[3] = y;
            f[4]++;
        }
        for (int[] f : faixas) {
            float p = (f[3] - f[2]) / (float) (f[1] - f[0]);
            if (f[4] > 6 && p > .12f && p < .2f && (visor == null || f[4] > visor[4])) visor = f;
        }
    }

    /** Algarismos de 0 a 9 do jogo em 6 x 9 casas: quanto de branco há em cada uma, de 0 a 9. */
    private static final String[] ALGARISMOS = {
            "059960396694691087890078980069890078691087396694048850", "148920599920128920007920007920007920007920668976999999",
            "279960784794110296000295000792005950059600599666999999", "279961385695000296003793009971002496100089685697379861",
            "003991008991039691086491491491986896888898000491000491", "099995298663294000297651286896000089100089685696278861",
            "027973298685692000881420998895981078880069496496048961", "999999888898000492001960005920008800019700039600039600",
            "169961594495690086497393089981682597960079883388269962", "058840596694880087980079597799045369000087384793379840"};

    /** O número entre "-" e "+". Devolve 0 também quando não dá para ler: melhor não mexer. */
    private int tom() {
        float l = visor[1] - visor[0], c = (visor[2] + visor[3]) / 2f;
        int x0 = Math.round(visor[1] + l * .485f), x1 = Math.round(visor[1] + l * .745f), y0 = Math.round(c - l * .1f), y1 = Math.round(c + l * .1f), n = 0, lidos = 0;
        boolean menos = false;
        if (x1 >= w || y0 < 0 || y1 >= h) return 0;
        for (int x = x0; x < x1; x++) {
            int a = x, t = h, b = -1;
            for (; x < x1; x++) {
                boolean tem = false;
                for (int y = y0; y < y1; y++) if (branco(x, y)) { tem = true; t = Math.min(t, y); b = Math.max(b, y); }
                if (!tem) break;
            }
            if (b < 0) continue;
            if (b - t + 1 < l * .035f) { if (lidos > 0) return 0; menos = true; continue; }
            int d = algarismo(a, t, x, b + 1);
            if (d < 0 || ++lidos > 2) return 0;
            n = n * 10 + d;
        }
        return menos ? -n : n;
    }
    private boolean branco(int x, int y) { int c = cor(x, y); return (c >> 16 & 255) > 200 && (c >> 8 & 255) > 200 && (c & 255) > 200; }

    private int algarismo(int x0, int y0, int x1, int y1) {
        int larg = x1 - x0, alt = y1 - y0, melhor = -1, erro = 999, segundo = 999;
        int[] casa = new int[54];
        for (int i = 0; i < 54; i++) {
            int a = y0 + i / 6 * alt / 9, b = Math.max(a + 1, y0 + (i / 6 + 1) * alt / 9), c = x0 + i % 6 * larg / 6, d = Math.max(c + 1, x0 + (i % 6 + 1) * larg / 6), n = 0;
            for (int y = a; y < b; y++) for (int x = c; x < d; x++) if (branco(x, y)) n++;
            casa[i] = Math.round(n * 9f / ((b - a) * (d - c)));
        }
        for (int k = 0; k < 10; k++) {
            int e = 0;
            for (int i = 0; i < 54; i++) e += Math.abs(casa[i] - (ALGARISMOS[k].charAt(i) - '0'));
            if (e < erro) { segundo = erro; erro = e; melhor = k; } else segundo = Math.min(segundo, e);
        }
        return erro < 85 && segundo > erro * 1.3f ? melhor : -1;
    }

    /** Pontos que só mudam se a pessoa mexer: o número do tom, o visor (anda com a altura) e as barras (andam com a largura). */
    private Vigia vigia() {
        Vigia v = new Vigia(w, h);
        for (int[] b : barras) v.area(px, esq, (b[0] + b[1]) / 2, dir, (b[0] + b[1]) / 2 + 1, 2, .01f);
        if (visor == null) return v;
        float l = visor[1] - visor[0], c = (visor[2] + visor[3]) / 2f;
        v.area(px, Math.round(visor[1] + l * .485f), Math.round(c - l * .045f), Math.round(visor[1] + l * .745f), Math.round(c + l * .045f), 1, .03f);
        for (int y : new int[]{visor[2] - 4, visor[2] + 3, visor[3] - 3, visor[3] + 4}) v.area(px, visor[0] + 4, y, visor[1] - 4, y + 1, 2, .05f);
        return v;
    }

    private static final int PERDIDA = -99;
    /** Número (A0 = 0) da branca à direita de `fase`: a barra diz a oitava e o desenho das pretas diz a tecla. */
    private int primeira(int i) {
        Fileira f = fileiras.get(i);
        float W = dir - esq, desloc = (barras.get(i)[2] - esq - margem()) * TODAS * f.larg / (W - 2 * margem());
        float conta = (f.fase - esq + desloc) / f.larg;
        int g = Math.round(conta);
        while (((g + 5) % 7 + 7) % 7 != f.grau) g--;
        if (conta - g > 3.5f) g += 7;
        return Math.abs(conta - g) > 2.2f ? PERDIDA : g;    // a barra diz uma oitava e as teclas outra: melhor não tocar errado
    }

    /**
     * O jogo às vezes joga por cima de tudo um véu azulado com neve, mais forte nas beiradas, por uns segundos: todas as cores
     * mudam e o piano fica irreconhecível. Sem o véu, a volta inteira da tela nunca é azul-clara ao mesmo tempo.
     */
    static boolean veu(int[] px, int w, int h) {
        int[] azuis = new int[4], todos = new int[4];
        for (int lado = 0; lado < 4; lado++) for (int i = 5; i < 95; i++) {
            int x = lado == 0 ? w / 250 : lado == 1 ? w - 1 - w / 250 : w * i / 100, y = lado == 2 ? h / 150 : lado == 3 ? h - 1 - h / 150 : h * i / 100;
            int c = px[y * w + x], r = c >> 16 & 255, g = c >> 8 & 255, b = c & 255;
            todos[lado]++;
            if (b - r >= 18 && b >= g && g >= r && r >= 45) azuis[lado]++;
        }
        for (int lado = 0; lado < 4; lado++) if (azuis[lado] < todos[lado] * (lado == 2 ? .5f : .7f)) return false;      // em cima ficam os botões
        return true;
    }

    /** A Samsung às vezes empurra o jogo para baixo e para a direita: sobra preto em cima e à esquerda e o resto sai da tela. */
    static boolean deslocado(int[] px, int w, int h) {
        return pretos(px, w, h, false, false) > w / 50 && pretos(px, w, h, true, false) > h / 50
                && pretos(px, w, h, false, true) < 3 && pretos(px, w, h, true, true) < 3;
    }
    /**
     * O chat do Roblox, mesmo apagado, engole os toques na esquerda da tela e atrapalha o painel das teclas. Com ele aberto o
     * ícone lá de cima fica cheio (fechado é só o contorno). Devolve onde tocar para fechar, ou null se já está fechado.
     * O ícone fica sempre à mesma distância do logotipo do Roblox, um quadrado branco com um furo.
     */
    static float[] chatAberto(int[] px, int w, int h) {
        int W = w * 35 / 100, H = h / 5, n;
        boolean[] visto = new boolean[W * H];
        int[] fila = new int[W * H];
        for (int s = 0; s < W * H; s++) {
            if (visto[s] || !clara(px[s / W * w + s % W])) continue;
            int x0 = W, x1 = 0, y0 = H, y1 = 0;
            visto[s] = true;
            fila[0] = s;
            n = 1;
            for (int i = 0; i < n; i++) {
                int x = fila[i] % W, y = fila[i] / W;
                x0 = Math.min(x0, x); x1 = Math.max(x1, x); y0 = Math.min(y0, y); y1 = Math.max(y1, y);
                for (int k = 0; k < 4; k++) {
                    int a = x + (k == 0 ? 1 : k == 1 ? -1 : 0), b = y + (k == 2 ? 1 : k == 3 ? -1 : 0);
                    if (a < 0 || b < 0 || a >= W || b >= H || visto[b * W + a] || !clara(px[b * w + a])) continue;
                    visto[b * W + a] = true;
                    fila[n++] = b * W + a;
                }
            }
            float l = x1 - x0 + 1, cheio = n / (l * (y1 - y0 + 1));
            if (l < h * .03f || l > h * .08f || Math.abs(l - (y1 - y0 + 1)) > l * .12f || cheio < .5f || cheio > .7f) continue;
            float cx = x0 + 5.35f * l, cy = y0 + .5f * l;
            int brancos = 0, todos = 0;
            for (int y = Math.round(cy - .4f * l); y < cy + .1f * l; y++) for (int x = Math.round(cx - .4f * l); x < cx + .4f * l; x++) {
                if (x < 0 || y < 0 || x >= w || y >= h) continue;
                todos++;
                if (clara(px[y * w + x])) brancos++;
            }
            if (todos > 0 && brancos > todos * .6f) return new float[]{cx, cy};
        }
        return null;
    }
    /** Quantas linhas (ou colunas) totalmente pretas há a partir da borda; `fim`: conta de baixo ou da direita. */
    private static int pretos(int[] px, int w, int h, boolean linhas, boolean fim) {
        int total = linhas ? h : w, outro = linhas ? w : h;
        for (int n = 0; n < total; n++) {
            int k = fim ? total - 1 - n : n;
            for (int i = 0; i < outro; i++) if ((linhas ? px[k * w + i] : px[i * w + k]) << 8 != 0) return n;
        }
        return total;
    }

    private float margem() { return (dir - esq) * .03f; }
    private float esquerdaDaBarra(float desloc, float l) { return esq + margem() + desloc * (dir - esq - 2 * margem()) / (TODAS * l); }

    /** Posição da branca (A0 = 0); para uma preta, a vizinha de baixo ou de cima. */
    private static int indice(int midi, boolean cima) {
        while (Teclado.preta(midi)) midi += cima ? 1 : -1;
        int g = Arrays.binarySearch(SEMI, midi % 12);
        return (midi / 12 - 1) * 7 + g - 5;
    }
    private static int midi(int indice) { return ((indice + 5) / 7 + 1) * 12 + SEMI[(indice + 5) % 7]; }

    // ---------- cores ----------
    private int cor(int x, int y) { return px[y * w + x]; }
    private static boolean perto(int c, int r, int g, int b, int t) {
        return Math.abs((c >> 16 & 255) - r) <= t && Math.abs((c >> 8 & 255) - g) <= t && Math.abs((c & 255) - b) <= t;
    }
    private static boolean divisa(int c) { return perto(c, 27, 42, 53, 14); }
    private static boolean clara(int c) { return (c >> 16 & 255) > 225 && (c >> 8 & 255) > 225 && (c & 255) > 225; }
    private static boolean escura(int c) { return (c >> 16 & 255) < 60 && (c >> 8 & 255) < 60 && (c & 255) < 70; }
    private static boolean fundo(int c) { return perto(c, 24, 24, 24, 4); }
    private static boolean barra(int c) { return perto(c, 50, 50, 50, 6) || perto(c, 64, 64, 64, 6); }

    // ---------- teclas ----------
    private boolean ler() {
        int passo = Math.max(1, h / 600), y0 = -1, y1 = -1;
        float[] grupo = null;
        List<float[]> zonas = new ArrayList<>();            // {largura, fase, de, até}: só a parte de baixo das brancas
        for (int y = 0; y < h; y += passo) {
            float[] g = grade(y);
            boolean segue = g != null && grupo != null && y - y1 <= passo * 3 && Math.abs(g[0] - grupo[0]) < 1.5f && resto(g[1] - grupo[1], grupo[0]) < 3;
            if (g != null && !segue) {
                if (grupo != null && y1 - y0 >= passo * 4) zonas.add(new float[]{grupo[0], grupo[1], y0, y1});
                grupo = g;
                y0 = y;
            }
            if (g != null) y1 = y;
        }
        if (grupo != null && y1 - y0 >= passo * 4) zonas.add(new float[]{grupo[0], grupo[1], y0, y1});
        for (float[] z : zonas) { Fileira f = fileira(z); if (f != null) fileiras.add(f); }
        if (fileiras.isEmpty() || fileiras.size() > 2) return false;
        return painelEBarras();
    }

    private static float resto(float v, float d) { v = Math.abs(v) % d; return Math.min(v, d - v); }

    /** Divisas iguais e bem espaçadas numa linha: {largura da branca, x de uma divisa}. Avisos do jogo podem tapar algumas. */
    private float[] grade(int y) {
        int maior = Math.max(6, w / 100), n = 0;
        float[] c = new float[80];
        for (int x = 1; x < w && n < 80; ) {
            if (!divisa(cor(x, y))) { x++; continue; }
            int a = x;
            while (x < w && divisa(cor(x, y))) x++;
            if (x - a >= 2 && x - a <= maior && x + 3 < w && a > 3 && clara(cor(a - 3, y)) && clara(cor(x + 2, y))) c[n++] = (a + x - 1) / 2f;
        }
        if (n < 8) return null;
        float[] dif = new float[n - 1];
        for (int i = 0; i < n - 1; i++) dif[i] = c[i + 1] - c[i];
        Arrays.sort(dif);
        float d = dif[(n - 1) / 2];
        if (d < w / 60f) return null;
        double si = 0, sc = 0, sii = 0, sic = 0;
        int k = 0, i0 = 0;
        for (int i = 0; i < n; i++) {
            if (i > 0) { float r = (c[i] - c[i - 1]) / d; if (Math.abs(r - Math.round(r)) > .08f) return null; i0 += Math.round(r); }
            si += i0; sc += c[i]; sii += (double) i0 * i0; sic += (double) i0 * c[i];
            k++;
        }
        float larg = (float) ((k * sic - si * sc) / (k * sii - si * si));
        return new float[]{larg, (float) ((sc - larg * si) / k)};
    }

    private Fileira fileira(float[] z) {
        Fileira f = new Fileira();
        f.larg = z[0];
        f.yBranca = (z[2] + z[3]) / 2;
        f.base = (int) z[3];
        int i0 = (int) -Math.floor(z[1] / z[0]);
        f.fase = z[1] + i0 * z[0];                          // primeira divisa dentro da tela
        while (f.fase < 0) f.fase += z[0];
        int n = (int) ((w - 1 - f.fase) / f.larg) + 1, linhas = 0, fim = 0, comeco = 0;
        int[] pretas = new int[n], livres = new int[n];
        for (int y = (int) z[2], ruins = 0; y > 0 && ruins < 4; y--) {
            int claras = 0, meio = 0, pr = 0;
            for (int i = 0; i < n; i++) {
                int x = Math.round(f.fase + (i + .5f) * f.larg);
                if (x < w) { meio++; if (clara(cor(x, y))) claras++; }
            }
            if (claras < meio * .55f) { ruins++; continue; }
            ruins = 0;
            comeco = y;
            boolean[] p = new boolean[n], l = new boolean[n];
            for (int i = 0; i < n; i++) {
                int a = Math.round(f.fase + i * f.larg - f.larg * .2f), b = Math.round(f.fase + i * f.larg + f.larg * .2f);
                if (a < 0 || b >= w) continue;
                p[i] = escura(cor(a, y)) && escura(cor(b, y));
                l[i] = clara(cor(a, y)) && clara(cor(b, y)) && divisa(cor(Math.round(f.fase + i * f.larg), y));
                if (p[i]) pr++;
            }
            if (pr < n * .35f) continue;
            linhas++;
            if (fim == 0) fim = y;
            for (int i = 0; i < n; i++) { if (p[i]) pretas[i]++; if (l[i]) livres[i]++; }
        }
        if (linhas < 5) return null;
        f.topo = comeco;
        f.yPreta = (comeco + fim) / 2f;
        int melhor = -1, melhorErro = 99, segundo = 99, vistas = 0;
        for (int g = 0; g < 7; g++) {
            int erro = 0;
            vistas = 0;
            for (int i = 0; i < n; i++) {
                boolean preta = pretas[i] > linhas * .7f, livre = livres[i] > linhas * .7f;
                if (!preta && !livre) continue;             // tapada por um aviso ou fora do piano
                vistas++;
                int grau = (g + i) % 7;                     // branca à direita da divisa: C e F não têm preta antes
                if (preta == (grau == 0 || grau == 3)) erro++;
            }
            if (erro < melhorErro) { segundo = melhorErro; melhorErro = erro; melhor = g; } else segundo = Math.min(segundo, erro);
        }
        if (vistas < 8 || melhorErro > vistas * .08f || segundo <= melhorErro) return null;
        f.grau = melhor;
        return f;
    }

    // ---------- moldura e barras de deslizar ----------
    private boolean painelEBarras() {
        int topo = fileiras.get(0).topo, ate = Math.max(1, topo - Math.round(w * .11f)), nl = 0;
        int[] e = new int[topo], d = new int[topo];
        for (int y = topo - 2; y >= ate; y--) {
            int a = -1, b = -1;
            for (int x = 0, ini = 0; x < w; x++) {
                if (!fundo(cor(x, y))) { ini = x + 1; continue; }
                if (x - ini + 1 >= (a < 0 ? w / 60 : w / 300)) { if (a < 0) a = ini; b = x; }   // depois dos botões pode sobrar só uma frestinha
            }
            if (b - a > w / 3 && b > w / 2) { e[nl] = a; d[nl++] = b; }
        }
        if (nl < 5) return false;
        Arrays.sort(e, 0, nl);
        Arrays.sort(d, 0, nl);
        esq = e[nl / 2];
        dir = d[nl / 2] + 1;
        int W = dir - esq, y1 = -1, y0 = -1, mi = w, ma = 0;
        for (int y = topo - 1; y >= ate - 1; y--) {
            int a = -1, b = -1, a1 = -1, b1 = -1;            // maior trecho; um botão do jogo por cima não o divide
            if (y >= ate) for (int x = esq; x < dir; x++) {
                int ini = x;
                while (x < dir && barra(cor(x, y))) x++;
                if (x - ini < 5) continue;
                if (a1 < 0 || ini - b1 > w / 20) a1 = ini;
                b1 = x - 1;
                if (b1 - a1 > b - a) { a = a1; b = b1; }
            }
            boolean boa = b - a > W * .1f;
            if (boa) { if (y1 < 0) y1 = y; y0 = y; mi = Math.min(mi, a); ma = Math.max(ma, b); }
            else if (y1 >= 0) {
                if (y1 - y0 > W * .02f && y1 - y0 < W * .06f) barras.add(0, new int[]{y0, y1, mi, ma});
                y1 = -1;
                mi = w;
                ma = 0;
                if (barras.size() == fileiras.size()) break;
            }
        }
        acharMorto();
        acharRedondo();
        return barras.size() == fileiras.size();
    }

    private boolean morto(float x) { return x > morto0 && x < morto1; }

    /** Dá para tocar aqui? O branco em volta tem de acabar nas divisas da própria tecla, não na borda de um aviso. */
    private boolean livre(float x, int y, float larg) {
        int a = Math.round(x), b = a, folga = Math.max(3, Math.round(larg * .06f));
        if (a <= esq + folga || a >= dir - folga || morto(x) || !clara(cor(a, y))) return false;
        if (y < h / 200 || y + h / 200 >= h || !clara(cor(a, y - h / 200)) || !clara(cor(a, y + h / 200))) return false;   // fresta entre dois avisos
        while (a > esq && clara(cor(a, y))) a--;
        while (b < dir - 1 && clara(cor(b, y))) b++;
        if (x - a < folga || b - x < folga) return false;
        return (a <= esq || divisa(cor(Math.max(0, a - 2), y))) && (b >= dir - 1 || divisa(cor(Math.min(w - 1, b + 2), y)));
    }

    /** Botões brancos empilhados na direita (loja, amigos, chat...): a coluna deles continua, invisível, até embaixo. */
    private void acharMorto() {
        int ate = fileiras.get(0).topo, e = -1, d = -1, lado = 0;
        for (int x = w * 3 / 4; x < w; x++) {
            int n = 0, antes = -1, l = 0;
            for (int y = 0; y < ate; ) {
                if (!clara(cor(x, y))) { y++; continue; }
                int a = y;
                while (y < ate && clara(cor(x, y))) y++;
                if (y - a < h * .05f || y - a > h * .12f) continue;
                int c = (a + y) / 2;
                if (antes >= 0 && c - antes < (y - a) * 1.6f && Math.abs(y - a - l) < h * .012f) n++; else n = 1;
                antes = c;
                l = y - a;
                if (n >= 3) { if (e < 0) e = x; d = x; lado = Math.max(lado, l); }
            }
        }
        if (e < 0 || Math.abs(d - e - lado) > lado * .3f) return;
        morto0 = Math.round(e - lado * .45f);
        morto1 = Math.round(d + lado * .12f);
    }

    /** Botão redondo e cinza que a Samsung põe por cima do jogo encolhido (tela cheia): nem as teclas de trás dele, nem ele. */
    private void acharRedondo() {
        int de = fileiras.get(0).topo, ate = fileiras.get(fileiras.size() - 1).base, a = -1, b = -1, seguidas = 0;
        for (int x = w * 3 / 4; x < dir; x++) {
            int n = 0;
            for (int y = de; y <= ate; y++) {
                int c = cor(x, y), r = c >> 16 & 255;
                if (r > 70 && r < 190 && Math.abs(r - (c >> 8 & 255)) < 14 && Math.abs(r - (c & 255)) < 14) n++;
            }
            seguidas = n > (ate - de) * .2f ? seguidas + 1 : 0;
            if (seguidas < 4) continue;                     // a beirada de uma tecla dá uma coluna cinza só
            if (a < 0) a = x - 3;
            b = x;
        }
        if (b - a < w * .02f || b - a > w * .12f) return;
        int folga = Math.max(3, w / 200);
        morto0 = morto1 > 0 ? Math.min(morto0, a - folga) : a - folga;
        morto1 = Math.max(morto1, b + folga);
    }

    private boolean montar(Passo p, int lo, int hi) {
        float[] x = new float[128], y = new float[128];
        for (int i = 0; i < fileiras.size(); i++) {
            Fileira f = fileiras.get(i);
            int g = primeira(i);
            if (g == PERDIDA) return false;
            for (int k = -1; f.fase + k * f.larg < dir; k++) {
                int t = g + k;
                if (t < 0 || t >= TODAS) continue;
                float a = f.fase + k * f.larg, c = a + f.larg / 2, b = a + f.larg;
                int m = midi(t), yb = Math.round(f.yBranca), yp = Math.round(f.yPreta);
                if (x[m] == 0) for (int yy : new int[]{yb, yp}) {       // coberta embaixo: serve a parte entre as pretas
                    for (float v = 0; v < .43f && x[m] == 0; v += .04f)
                        for (float q : new float[]{c - v * f.larg, c + v * f.larg}) if (x[m] == 0 && livre(q, yy, f.larg)) { x[m] = q; y[m] = yy; }
                }
                if (m + 1 < 109 && Teclado.preta(m + 1) && x[m + 1] == 0 && b - f.larg * .3f > esq && b + f.larg * .3f < dir) {
                    boolean livre = true;
                    for (float v = -.2f; v <= .21f; v += .1f) livre &= escura(cor(Math.round(b + v * f.larg), yp));
                    for (float v : new float[]{0, -.1f, .1f, -.18f, .18f}) if (livre && x[m + 1] == 0 && !morto(b + v * f.larg)) { x[m + 1] = b + v * f.larg; y[m + 1] = f.yPreta; }
                }
            }
        }
        float[] xs = x.clone();
        for (int m = Teclado.DE; m <= Teclado.ATE; m++) {
            if (xs[m] > 0) continue;
            if (m >= lo && m <= hi) p.faltam++;
            for (int o = 12; o <= 60 && x[m] == 0; o += 12)
                for (int v : new int[]{m - o, m + o}) if (x[m] == 0 && v >= 0 && v < 128 && xs[v] > 0) { x[m] = xs[v]; y[m] = y[v]; }
            if (x[m] == 0) return false;
        }
        p.teclado = new Teclado(x, y);
        p.vigia = vigia();
        return true;
    }

    // ---------- painel de tamanho das teclas ----------
    /** Se o painel está aberto: voltar tudo ao padrão do jogo (RESET), ligar os dois teclados, estreitar as brancas e fechar. */
    private float[][] painel() {
        for (float q : new float[]{-.1f, -.075f, -.05f, .03f, .06f, .09f, 0}) {
            int x = Math.round(w / 2f + q * w), n = 0;
            int[] c = new int[60], a = new int[60];
            for (int y = 0; y < h && n < 60; ) {
                if (!perto(cor(x, y), 48, 48, 48, 4)) { y++; continue; }
                int i = y;
                while (y < h && perto(cor(x, y), 48, 48, 48, 4)) y++;
                if (y - i > 5) { a[n] = y - i; c[n++] = (i + y - 1) / 2; }
            }
            for (int i = 0; i + 3 < n; i++) {
                float p = (c[i + 3] - c[i]) / 3f;
                boolean ok = p > a[i] * 4 && p < a[i] * 6.5f;
                for (int k = 0; k < 4; k++) ok &= Math.abs(c[i + k] - c[i] - k * p) < p * .04f && Math.abs(a[i + k] - a[i]) <= 3;
                if (!ok) continue;
                float meio = w / 2f, y = c[i], minimo = meio - 2.33f * p, bola = -1;
                for (int v = Math.round(minimo - p * .2f), ini = v; v < meio + 2.5f * p && v < w; v++) {
                    if (v < 0 || !perto(cor(v, c[i]), 128, 128, 128, 12)) { ini = v + 1; continue; }
                    if (v - ini > p * .2f) bola = (ini + v) / 2f + p * .06f;
                }
                List<float[]> t = new ArrayList<>();
                float baixo = c[i + 3] + 1.036f * p;
                t.add(new float[]{meio - 1.455f * p, baixo, meio - 1.455f * p, baixo, 60, 800});
                t.add(new float[]{meio + 1.36f * p, y - p * .95f, meio + 1.36f * p, y - p * .95f, 60});
                if (bola > 0) t.add(new float[]{bola, y, minimo - p * 1.5f, y, 600});
                t.add(new float[]{meio + 1.455f * p, baixo, meio + 1.455f * p, baixo, 60});
                return t.toArray(new float[0][]);
            }
        }
        return null;
    }
}