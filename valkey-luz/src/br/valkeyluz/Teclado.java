package br.valkeyluz;

import java.util.ArrayList;
import java.util.List;

/** Onde fica cada tecla do piano do jogo na tela. Trabalha em pixels da foto, então não depende da DPI. */
final class Teclado {
    static final int DE = 36, ATE = 96;                 // C2 a C7, as 61 teclas do jogo
    private static final int BRANCAS = 36, PRETAS = 25;
    private static final int[] GRAU = {0, 0, 1, 1, 2, 3, 3, 4, 4, 5, 5, 6};
    private static final boolean[] PRETA = {false, true, false, true, false, false, true, false, true, false, true, false};
    // desvio do centro da preta em relação à divisa das brancas (em larguras de branca), medido no jogo
    private static final float[] DESVIO = {0, -.11f, 0, .11f, 0, 0, -.11f, 0, 0, 0, .11f, 0};

    final float[] x, y;
    float larg, topo, meio;                             // piano pc: largura da branca, topo das teclas e meio do piano

    private Teclado(float x0, float largura, float yBranca, float yPreta, float[] pretas) {
        x = new float[128];
        y = new float[128];
        for (int m = DE, p = 0; m <= ATE; m++) {
            y[m] = PRETA[m % 12] ? yPreta : yBranca;
            if (!PRETA[m % 12]) x[m] = x0 + (branca(m) + .5f) * largura;
            else x[m] = pretas != null ? pretas[p++] : x0 + (branca(m) + 1 + DESVIO[m % 12]) * largura;
        }
    }

    /** Piano mobile: cada tecla já com o seu lugar. */
    Teclado(float[] x, float[] y) { this.x = x; this.y = y; }

    static boolean preta(int m) { return PRETA[m % 12]; }
    private static int branca(int m) { return (m / 12 - 3) * 7 + GRAU[m % 12]; }

    /** Marcação feita à mão: centro da primeira branca, da última branca e altura das pretas. */
    static Teclado manual(float xPrimeira, float xUltima, float yBranca, float yPreta) {
        float l = (xUltima - xPrimeira) / (BRANCAS - 1);
        return new Teclado(xPrimeira - l / 2, l, yBranca, yPreta, null);
    }

    private static int brilho(int c) { return ((c >> 16 & 255) + (c >> 8 & 255) + (c & 255)) / 3; }

    /** Procura as 25 teclas pretas no padrão 2-3-2-3... Devolve null se o piano não estiver inteiro na foto. */
    static Teclado achar(int[] px, int w, int h) {
        List<float[]> linhas = new ArrayList<>();
        List<Integer> ys = new ArrayList<>();
        int minimo = Math.max(4, w / 280);
        for (int y = 0; y < h; y += Math.max(1, h / 450)) {
            float[] c = pretasDaLinha(px, w, y, minimo);
            if (c != null) { linhas.add(c); ys.add(y); }
        }
        // o piano 3D do cenário é inclinado: só o do jogo repete as mesmas posições em várias linhas
        int melhor = -1, quantas = 0;
        for (int i = 0; i < linhas.size(); i++) {
            int n = 0;
            for (float[] o : linhas) if (igual(o, linhas.get(i))) n++;
            if (n > quantas) { quantas = n; melhor = i; }
        }
        if (quantas < 5) return null;
        float[] pretas = new float[PRETAS];
        int ultima = 0, primeira = h;
        for (int i = 0; i < linhas.size(); i++) {
            if (!igual(linhas.get(i), linhas.get(melhor))) continue;
            for (int k = 0; k < PRETAS; k++) pretas[k] += linhas.get(i)[k] / quantas;
            ultima = Math.max(ultima, ys.get(i));
            primeira = Math.min(primeira, ys.get(i));
        }
        // reta que melhor liga cada preta à divisa de brancas onde ela fica
        double sx = 0, sy = 0, sxx = 0, sxy = 0;
        for (int m = DE, p = 0; m <= ATE; m++) if (preta(m)) {
            double d = branca(m) + 1 + DESVIO[m % 12], c = pretas[p++];
            sx += d; sy += c; sxx += d * d; sxy += d * c;
        }
        float larg = (float) ((PRETAS * sxy - sx * sy) / (PRETAS * sxx - sx * sx)), x0 = (float) ((sy - larg * sx) / PRETAS);
        if (x0 < -larg * .3f || x0 + larg * BRANCAS > w + larg * .3f) return null;

        int topo = primeira;
        while (topo > 0 && fracaoBranca(px, w, topo - 1, x0, larg) > .6f) topo--;
        int fimPretas = ultima, base = ultima;
        for (int y = ultima, falhas = 0; y < h && falhas < 4; y++) {
            if (fracaoBranca(px, w, y, x0, larg) < .6f) { falhas++; continue; }
            falhas = 0;
            base = y;
            if (fracaoPreta(px, w, y, pretas, larg) > .5f) fimPretas = y;
        }
        if (base - topo < larg || base - fimPretas < larg * .25f) return null;
        // modo de 88 teclas: sobram duas brancas (A0 e B0) antes do primeiro grupo, então o que achou é uma oitava mais grave
        boolean todas = temBranca(px, w, topo, base, x0 - larg * .5f) && temBranca(px, w, topo, base, x0 - larg * 1.5f);
        if (todas) {
            x0 += 7 * larg;
            for (int k = 0; k < PRETAS; k++) pretas[k] += 7 * larg;
            if (x0 + larg * BRANCAS > w + larg * .3f) return null;
        }
        Teclado t = new Teclado(x0, larg, fimPretas + (base - fimPretas) * .5f, topo + (fimPretas - topo) * .5f, pretas);
        t.larg = larg;
        t.topo = topo;
        t.meio = x0 + larg * (todas ? 17 : BRANCAS / 2f);
        return t;
    }

    /** Há tecla tocada há pouco, ainda verde? */
    static boolean acesas(int[] px) {
        int n = 0;
        for (int c : px) if ((c >> 8 & 255) > 230 && (c >> 16 & 255) < 30 && (c & 255) < 30) n++;
        return n > px.length / 3000;
    }

    private static boolean temBranca(int[] px, int w, int topo, int base, float x) {
        int c = Math.round(x), n = 0;
        if (c < 0 || c >= w) return false;
        for (int y = topo; y < base; y++) if (brilho(px[y * w + c]) > 165) n++;
        return n > (base - topo) * .5f;
    }

    private static boolean igual(float[] a, float[] b) {
        return Math.abs(a[0] - b[0]) < 2.5f && Math.abs(a[PRETAS - 1] - b[PRETAS - 1]) < 2.5f && Math.abs(a[12] - b[12]) < 2.5f;
    }

    private static float fracaoBranca(int[] px, int w, int y, float x0, float l) {
        int n = 0, t = 0;
        for (int i = 0; i < BRANCAS; i++) for (float f : new float[]{.3f, .5f, .7f}) {
            int x = Math.round(x0 + (i + f) * l);
            if (x < 0 || x >= w) continue;
            t++;
            if (brilho(px[y * w + x]) > 165) n++;
        }
        return t == 0 ? 0 : (float) n / t;
    }

    private static float fracaoPreta(int[] px, int w, int y, float[] c, float l) {
        int n = 0;
        for (float v : c) {
            int a = Math.round(v - l * .2f), b = Math.round(v + l * .2f);
            if (brilho(px[y * w + a]) < 90 && brilho(px[y * w + b]) < 90) n++;
        }
        return (float) n / c.length;
    }

    private static float[] pretasDaLinha(int[] px, int w, int y, int minimo) {
        int[] ini = new int[w / minimo + 2], fim = new int[w / minimo + 2];
        int n = 0, o = y * w;
        for (int x = 0; x < w; ) {
            if (brilho(px[o + x]) >= 90) { x++; continue; }
            int a = x;
            while (x < w && brilho(px[o + x]) < 90) x++;
            if (x - a >= minimo) { ini[n] = a; fim[n++] = x; }
        }
        busca:
        for (int i = 0; i + PRETAS <= n; i++) {
            float larguraMedia = (float) (fim[i + PRETAS / 2] - ini[i + PRETAS / 2]), curto = 0, longo = Float.MAX_VALUE;
            float[] c = new float[PRETAS];
            for (int k = 0; k < PRETAS; k++) {
                int l = fim[i + k] - ini[i + k];
                if (l > larguraMedia * 1.5f || l < larguraMedia * .6f) continue busca;
                c[k] = (ini[i + k] + fim[i + k] - 1) / 2f;
            }
            for (int k = 0; k < PRETAS - 1; k++) {
                float d = c[k + 1] - c[k];
                if (k % 5 == 1 || k % 5 == 4) longo = Math.min(longo, d); else curto = Math.max(curto, d);
            }
            if (longo < curto * 1.15f) continue;
            for (int k = 0; k < PRETAS - 1; k++) {
                int claros = 0, a = fim[i + k], b = ini[i + k + 1];
                for (int x = a; x < b; x++) if (brilho(px[o + x]) > 165) claros++;
                if (claros < (b - a) * .6f) continue busca;
            }
            return c;
        }
        return null;
    }
}
