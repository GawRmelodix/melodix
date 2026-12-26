package br.valkeyluz;

/**
 * "Use mobile UI?": quando a pessoa senta, o jogo pergunta uma vez por entrada no mapa qual piano mostrar, e guarda a resposta.
 * São dois quadros iguais, de um cinza só, lado a lado numa caixa mais escura: Mobile à esquerda e Desktop à direita.
 * Depois do primeiro toque o quadro escurece ("tap/click again to confirm") e fica assim até o segundo toque.
 */
final class Pergunta {
    private Pergunta() { }
    private static boolean tom(int c, int t) { return Math.abs((c >> 16 & 255) - t) <= 5 && Math.abs((c >> 8 & 255) - t) <= 5 && Math.abs((c & 255) - t) <= 5; }
    private static final int CAIXA = 32, QUADRO = 64, TOCADO = 49;

    private static boolean mobile(int c) { return tom(c, QUADRO) || tom(c, TOCADO) || tom(c, (QUADRO + TOCADO) / 2); }       // o do meio: ainda escurecendo

    /** {x do Mobile, x do Desktop, y, maior que 0 se o Mobile só espera a confirmação} do meio dos quadros; null: a pergunta não está na foto. */
    static float[] achar(int[] px, int w, int h) {
        if (h > w) return null;
        int d = Math.max(4, Math.round(h * .026f)), pulo = Math.max(1, w / 800);
        for (int k = 0; k <= w / 25; k = k > 0 ? -k : -k + pulo) {       // o meio da tela primeiro: o jogo encolhido fica um pouco para o lado
            int c = w / 2 + k, a = -1;
            if (c - d < 0 || c + d >= w) break;
            for (int y = 0; y <= h; y++) {
                boolean bom = y < h && tom(px[y * w + c], CAIXA) && mobile(px[y * w + c - d]) && tom(px[y * w + c + d], QUADRO);
                if (bom) { if (a < 0) a = y; continue; }
                if (a >= 0 && y - a > h * .12f) { float[] r = quadros(px, w, c, d, a, y - 1); if (r != null) return r; }
                a = -1;
            }
        }
        return null;
    }

    private static float[] quadros(int[] px, int w, int c, int d, int a, int b) {
        int y = a + (b - a) / 25 + 1, e = c - d, f = c + d;     // logo abaixo da beirada de cima não há desenho nem letra
        int cor = px[y * w + e] & 255;
        while (e > 0 && tom(px[y * w + e - 1], cor)) e--;
        while (f < w - 1 && tom(px[y * w + f + 1], QUADRO)) f++;
        int fora = Math.max(2, w / 320);
        float esq = c - e, dir = f - c, alt = b - a + 1;
        if (Math.abs(esq - dir) > alt * .06f || esq < alt * .85f || esq > alt * 1.3f || e < fora || f > w - 1 - fora) return null;
        if (!tom(px[y * w + e - fora], CAIXA) || !tom(px[y * w + f + fora], CAIXA)) return null;
        return new float[]{(e + c) / 2f, (f + c) / 2f, (a + b) / 2f, tom(cor * 0x10101, QUADRO) ? 0 : 1};
    }
}
