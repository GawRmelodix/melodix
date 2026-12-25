package br.valkeyluz;

import java.util.Arrays;

/**
 * O piano "pc" do jogo. As teclas já cabem todas na tela; o que a pessoa pode ter mudado é o tom (Transposition), o modo de
 * 88 teclas, uma janelinha aberta por cima do visor ou o piano minimizado. As medidas são em larguras de tecla branca,
 * que valem para qualquer tela e para os dois modos.
 */
final class Computador {
    private final int[] px;
    private final int w, h;
    private Teclado t;

    private Computador(int[] px, int w, int h) { this.px = px; this.w = w; this.h = h; }

    /** Null se este piano não está na foto. `tons`: quantas vezes já tentou voltar o tom para 0. */
    static Movel.Passo proximo(int[] px, int w, int h, int tons) {
        Computador c = new Computador(px, w, h);
        Movel.Passo p = new Movel.Passo();
        c.t = Teclado.achar(px, w, h);
        if (c.t == null || !c.moldura()) {      // minimizado, só aparece o piano 3D do cenário: esse não toca
            if (h > w) return null;             // o jogo é sempre deitado: em pé é outro app na tela
            float[] a = c.alca(), b = a == null && tons < 3 ? c.aceso() : a;
            if (b == null) return null;
            p.toques = new float[][]{{b[0], b[1], b[0], b[1], 60, 1300}};
            p.tom = a == null;                  // conta como tentativa, para não ficar abrindo e fechando
            return p;
        }
        float l = c.t.larg, topo = c.t.topo;
        if (!c.visor()) {
            p.semVisor = true;
            float[] x = c.fechar();
            if (x != null && tons < 3) { p.toques = new float[][]{{x[0], x[1], x[0], x[1], 60, 900}}; p.tom = true; return p; }
        } else {
            int tom = tons >= 3 ? 0 : c.tom();
            if (tom != 0) {
                float x = c.t.meio - l * (tom > 0 ? 10.55f : 7.7f), y = topo - l * 1.87f;
                p.toques = new float[Math.min(40, Math.abs(tom))][];
                Arrays.fill(p.toques, new float[]{x, y, x, y, 50, 180});
                p.tom = true;
                return p;
            }
        }
        p.teclado = c.t;
        if (!p.semVisor) {
            Vigia v = p.vigia = new Vigia(w, h);
            float m = c.t.meio;
            v.area(px, Math.round(m - l * .55f), Math.round(topo - l * 4.1f), Math.round(m + l * .55f), Math.round(topo - l * 3.6f), 1, .03f);
            v.area(px, Math.round(m - l * 4.2f), Math.round(topo - l * 5), Math.round(m - l * 3), Math.round(topo - l * 2.7f), 2, .05f);   // a beirada do visor anda se o piano mudar
        }
        return p;
    }

    private int cor(float x, float y) {
        int a = Math.max(0, Math.min(w - 1, Math.round(x))), b = Math.max(0, Math.min(h - 1, Math.round(y)));
        return px[b * w + a];
    }
    private static boolean cinza(int c) { int r = c >> 16 & 255, g = c >> 8 & 255, b = c & 255; return Math.max(r, Math.max(g, b)) - Math.min(r, Math.min(g, b)) <= 6; }
    private static boolean azul(int c) { return (c & 255) > 190 && (c >> 16 & 255) < 90; }

    /** Em cima das teclas do piano de verdade fica a caixa dele, de um cinza neutro; o cenário é azulado. */
    private boolean moldura() {
        int n = 0;
        for (int k : new int[]{-17, -14, -9, -6, 6, 9, 14, 17}) if (cinza(cor(t.meio + k * t.larg, t.topo - .6f * t.larg))) n++;
        return n >= 6;
    }

    private boolean visor() {
        int n = 0;
        for (float k : new float[]{-3, -2.5f, -2, 2, 2.5f, 3}) if (azul(cor(t.meio + k * t.larg, t.topo - 3.85f * t.larg))) n++;
        return n == 6;
    }

    /** X branco da janelinha (configurações, sons) aberta por cima do visor. */
    private float[] fechar() {
        int x0 = Math.max(0, Math.round(t.meio - 12 * t.larg)), x1 = Math.min(w, Math.round(t.meio + 12 * t.larg)), y1 = Math.round(t.topo - 2 * t.larg), y0 = Math.max(0, Math.round(t.topo - 14 * t.larg));
        int L = x1 - x0, A = y1 - y0;
        if (A <= 0) return null;
        boolean[] visto = new boolean[L * A];
        int[] fila = new int[L * A];
        for (int s = 0; s < L * A; s++) {
            if (visto[s] || !branco(x0 + s % L, y0 + s / L)) continue;
            int a = L, b = 0, c = A, d = 0, n = 1;
            visto[s] = true;
            fila[0] = s;
            for (int i = 0; i < n; i++) {
                int x = fila[i] % L, y = fila[i] / L;
                a = Math.min(a, x); b = Math.max(b, x); c = Math.min(c, y); d = Math.max(d, y);
                for (int k = 0; k < 4; k++) {
                    int u = x + (k == 0 ? 1 : k == 1 ? -1 : 0), v = y + (k == 2 ? 1 : k == 3 ? -1 : 0);
                    if (u < 0 || v < 0 || u >= L || v >= A || visto[v * L + u] || !branco(x0 + u, y0 + v)) continue;
                    visto[v * L + u] = true;
                    fila[n++] = v * L + u;
                }
            }
            float lado = b - a + 1, alt = d - c + 1;
            if (lado < t.larg * .6f || lado > t.larg * 1.4f || Math.abs(lado - alt) > lado * .15f) continue;
            float cx = x0 + (a + b) / 2f, cy = y0 + (c + d) / 2f, m = lado * .42f;
            if (branco(cx, cy) && !branco(cx - m, cy) && !branco(cx + m, cy) && !branco(cx, cy - m) && !branco(cx, cy + m)
                    && branco(cx - lado * .3f, cy - lado * .3f) && branco(cx + lado * .3f, cy + lado * .3f)) return new float[]{cx, cy};
        }
        return null;
    }
    private boolean branco(float x, float y) { int c = cor(x, y); return (c >> 16 & 255) > 200 && (c >> 8 & 255) > 200 && (c & 255) > 200; }

    /** Piano minimizado: sobra na beirada de baixo uma alcinha cinza com dois risquinhos, bem no meio. */
    private float[] alca() {
        for (int y = h - 2; y > h * .75f; y--) {
            int a = -1, b = -1;
            for (int x = Math.round(w * .44f); x < w * .56f; x++) {
                int c = cor(x, y);
                if (!cinza(c) || Math.abs((c & 255) - 96) > 8) { if (b - a > w * .01f) break; a = b = -1; continue; }
                if (a < 0) a = x;
                b = x;
            }
            if (a < 0 || b - a < w * .01f || b - a > w * .05f) continue;
            float m = (a + b) / 2f;
            int e = Math.round(m), d = e;
            while (e > 0 && caixa(cor(e - 1, y - h * .005f))) e--;
            while (d < w - 1 && caixa(cor(d + 1, y - h * .005f))) d++;
            if (d - e > w * .045f && d - e < w * .11f && Math.abs((d + e) / 2f - m) < w * .01f) return new float[]{m, y};
        }
        return null;
    }
    /** A janela de partituras tapa as teclas do meio. Enquanto está aberta, o botão dela fica com um contorno azul: devolve o meio dele. */
    private float[] aceso() {
        for (int y = Math.round(h * .3f); y < h * .8f; y++) for (int x = 0; x < w * .6f; x++) {
            if (!azul(cor(x, y))) continue;
            int a = x;
            while (x < w && azul(cor(x, y))) x++;
            float l = x - a;
            if (l < w * .015f || l > w * .06f) continue;
            float cx = a + l / 2;
            int fim = y, e = 0, d = 0;
            while (fim < h - 1 && azul(cor(cx, fim))) fim++;
            int miolo = fim;
            while (miolo < h - 1 && miolo - fim < l && cinza(cor(cx, miolo)) && (cor(cx, miolo) & 255) < 110) miolo++;
            if (miolo - fim < l * .3f || !azul(cor(cx, miolo + 2))) continue;
            float cy = (fim + miolo) / 2f;
            for (int k = 0; k < l * .3f; k++) { if (azul(cor(a - l * .1f + k, cy))) e++; if (azul(cor(a + l * 1.1f - k, cy))) d++; }
            if (e > 1 && d > 1) return new float[]{cx, cy};
        }
        return null;
    }
    private static boolean caixa(int c) { return cinza(c) && Math.abs((c & 255) - 32) <= 5; }

    /** Algarismos do visor em 7 x 7 casas: quanto de escuro há em cada uma, de 0 a 9. */
    private static final String[] ALGARISMOS = {
            "0178920182189289101889910089991008917711720088810", "0059700058970001597000049700004970001597116899988",
            "2888893882119900117980189981179981099821119998888", "1788998011189200179200078892000118889211981888892",
            "0028992008999227828929921892998899800008920000892", "9988881992111099888821111299000008989211981888892",
            "0188881178211089211109988892991118899211992888893", "9988899992119911007820017920007920000891000089100",
            "2888820992118289821711899900722898882111982788892", "2888893992119989211891788899001118901118811788910"};

    private float escuro(int x, int y) { return Math.max(0, Math.min(1, (215 - (cor(x, y) & 255)) / 130f)); }

    /** O número embaixo de "Transposition". Devolve 0 também quando não dá para ler: melhor não mexer. */
    private int tom() {
        int x0 = Math.round(t.meio - 1.3f * t.larg), x1 = Math.round(t.meio + 1.3f * t.larg), y0 = Math.round(t.topo - 4.2f * t.larg), y1 = Math.round(t.topo - 3.5f * t.larg), n = 0, lidos = 0;
        boolean menos = false;
        if (y0 < 0) return 0;
        for (int x = x0; x < x1; x++) {
            int a = x, topo = h, b = -1;
            for (; x < x1; x++) {
                boolean tem = false;
                for (int y = y0; y < y1; y++) if (escuro(x, y) > .45f) { tem = true; topo = Math.min(topo, y); b = Math.max(b, y); }
                if (!tem) break;
            }
            if (b < 0) continue;
            if (b - topo + 1 < t.larg * .15f) { if (lidos > 0) return 0; menos = true; continue; }
            int d = algarismo(a, topo, x, b + 1);
            if (d < 0 || ++lidos > 2) return 0;
            n = n * 10 + d;
        }
        return menos ? -n : n;
    }

    private int algarismo(int x0, int y0, int x1, int y1) {
        int melhor = -1;
        float erro = 999, segundo = 999, cx = (x1 - x0) / 56f, cy = (y1 - y0) / 56f;
        float[] casa = new float[49];
        for (int i = 0; i < 56; i++) for (int j = 0; j < 56; j++) casa[i / 8 * 7 + j / 8] += escuro(x0 + (int) ((j + .5f) * cx), y0 + (int) ((i + .5f) * cy)) * 9 / 64;
        for (int k = 0; k < 10; k++) {
            float e = 0;
            for (int i = 0; i < 49; i++) e += Math.abs(casa[i] - (ALGARISMOS[k].charAt(i) - '0'));
            if (e < erro) { segundo = erro; erro = e; melhor = k; } else segundo = Math.min(segundo, e);
        }
        return erro < 90 && segundo > erro * 1.3f ? melhor : -1;
    }
}
