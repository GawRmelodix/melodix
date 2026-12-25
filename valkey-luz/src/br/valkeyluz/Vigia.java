package br.valkeyluz;

import java.util.ArrayList;
import java.util.List;

/**
 * Guarda como estavam alguns pontos fixos da moldura do piano quando a música começou. Se a pessoa encosta na tela no meio
 * da música, compara com uma foto nova: mudou, então ela mexeu no tom, na barra ou no tamanho das teclas.
 */
final class Vigia {
    private static final class Grupo { int[] onde, cor; float limite; int x0, y0, x1, y1; }

    private final List<Grupo> grupos = new ArrayList<>();
    private final int w, h;

    Vigia(int w, int h) { this.w = w; this.h = h; }

    /** `limite`: que parte dos pontos pode mudar sem ser mudança de verdade. */
    void area(int[] px, int x0, int y0, int x1, int y1, int passo, float limite) {
        Grupo g = new Grupo();
        g.x0 = Math.max(0, x0); g.y0 = Math.max(0, y0); g.x1 = Math.min(w, x1); g.y1 = Math.min(h, y1);
        if (g.x1 <= g.x0 || g.y1 <= g.y0) return;
        int l = (g.x1 - g.x0 + passo - 1) / passo, a = (g.y1 - g.y0 + passo - 1) / passo, n = 0;
        g.onde = new int[l * a];
        g.cor = new int[l * a];
        for (int y = g.y0; y < g.y1; y += passo) for (int x = g.x0; x < g.x1; x += passo) {
            g.onde[n] = y * w + x;
            g.cor[n++] = px[y * w + x];
        }
        g.limite = limite;
        grupos.add(g);
    }

    /** `tapado`: {x0, y0, x1, y1} da barrinha do app, que não estava na foto do começo. */
    boolean mudou(int[] px, int largura, int altura, int[] tapado) {
        if (largura != w || altura != h) return true;
        for (Grupo g : grupos) {
            if (tapado != null && tapado[0] < g.x1 && tapado[2] > g.x0 && tapado[1] < g.y1 && tapado[3] > g.y0) continue;
            int n = 0;
            for (int i = 0; i < g.onde.length; i++) if (diferente(px[g.onde[i]], g.cor[i])) n++;
            if (n > g.onde.length * g.limite) return true;
        }
        return false;
    }

    /** Limite baixo de propósito: a barra de deslizar (50) quase não se destaca do fundo (24). */
    private static boolean diferente(int a, int b) {
        return Math.abs((a >> 16 & 255) - (b >> 16 & 255)) > 15 || Math.abs((a >> 8 & 255) - (b >> 8 & 255)) > 15 || Math.abs((a & 255) - (b & 255)) > 15;
    }
}
