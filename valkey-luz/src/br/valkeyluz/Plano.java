package br.valkeyluz;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Divide a música em gestos do Android.
 *
 * REGRA DE SEGURANÇA: cada gesto tem no máximo DEDOS toques e solta todos antes do próximo. O Android numera os
 * dedos de 0 a 9 e só reaproveita os números quando todos soltam; ao passar disso, o sistema de toque da Xiaomi
 * aborta e o celular reinicia (aconteceu na 1.0.1). Não usar continueStroke/willContinue aqui.
 */
final class Plano {
    static final int DEDOS = 10;
    private static final int FOLGA = 25, MINIMO = 30, REPETIR = 25, SOLTA = 75, MAIS_LONGO = 8000, ACORDE_LEVE = 6;
    private static final int MESMO_ACORDE = 17; // o conversor deixa 16 ms entre as pretas e as brancas de um acorde, e pelo menos 18 entre acordes

    private static final int ESFRIA_BATIDAS = 35, ESFRIA_MS = 8300;

    static final class Nota {
        final int altura;
        long ini, fim;
        final int marca;                        // início na música original: o mesmo em qualquer quantidade de notas
        Nota(int altura, long ini, long fim, int marca) { this.altura = altura; this.ini = ini; this.fim = fim; this.marca = marca; }
    }

    final List<Nota> notas = new ArrayList<>();
    private int[] corte;                        // corte[i] = onde termina o gesto que começa na nota i
    private int prox;
    private double demora = 10;                 // quanto este celular leva para trocar de gesto, em ms

    /** `dados` = [altura, início, fim] em ordem de início, como o Melodix calcula a partir do .ahk. */
    /** `folego`: ms que o jogo precisa por nota nos trechos cheios (ver aliviar), 0 toca todas; `atraso`: quanto este celular demora a mais para soar uma tecla fria (ver adiantar). */
    Plano(int[][] dados, double folego, int atraso) {
        if (folego > 0) dados = aliviar(dados, folego);
        if (atraso > 0) dados = adiantar(dados, atraso);
        ArrayDeque<Nota> ativas = new ArrayDeque<>();
        Nota[] tecla = new Nota[128];
        long ultimo = 0;
        for (int[] d : dados) {
            int a = d[0];
            while (a < Teclado.DE) a += 12;
            while (a > Teclado.ATE) a -= 12;
            long ini = Math.max(d[1], ultimo);
            Nota antes = tecla[a];
            // o jogo só olha os dedos a cada quadro: solta por pouco tempo, a mesma tecla de novo se perdia em celular fraco
            long solta = antes == null ? 0 : Math.max(REPETIR, Math.min(SOLTA, (ini - antes.ini) * 35 / 100));
            if (antes != null && antes.fim > ini - solta) {
                if (ini - antes.ini < MINIMO + REPETIR) { antes.fim = Math.max(antes.fim, d[2]); continue; }  // mesma tecla quase junto
                antes.fim = ini - solta;
            }
            final long agora = ini;
            ativas.removeIf(n -> n.fim <= agora);
            if (ativas.size() >= DEDOS) {       // faltou dedo: solta o mais antigo, mas deixa ele soar um mínimo
                Nota velha = ativas.poll();
                ini = Math.max(ini, velha.ini + MINIMO);
                velha.fim = Math.min(velha.fim, ini);
            }
            Nota n = new Nota(a, ini, Math.max(d[2], ini + MINIMO), d.length > 3 ? d[3] : d[1]);
            ultimo = ini;
            tecla[a] = n;
            ativas.add(n);
            notas.add(n);
        }
        dividir();
    }

    private static final int JANELA = 3000, PESADA = 12;
    /** Teclas por segundo no trecho de 3 segundos mais cheio. */
    static float peso(int[][] d) {
        int maior = 0;
        for (int i = 0, j = 0; i < d.length; i++) {
            while (d[i][1] - d[j][1] >= JANELA) j++;
            maior = Math.max(maior, i - j + 1);
        }
        return maior * 1000f / JANELA;
    }
    /** Só vale a pena tirar notas de música pesada: até umas 13 teclas por segundo o jogo quase não perde velocidade, nem no A05. */
    static boolean pesada(int[][] d) { return peso(d) > PESADA; }

    static final float CHEIA = 35;              // quadros por segundo, com o jogo parado: daí para cima toca todas as notas
    /** Quanto mais lento o jogo, mais fôlego cada nota pede. No A05, 28 quadros aguentavam uma nota a cada 70 ms. */
    static double folego(float quadros) {
        if (quadros >= CHEIA) return 0;
        return quadros >= 28 ? 70 - (quadros - 28) * 30 / (CHEIA - 28) : 1960 / Math.max(1, quadros);
    }

    /**
     * Cada tecla nova deixa o jogo mais lento em celular fraco, e aí o ritmo quebra. O celular ganha fôlego para uma nota a
     * cada `ms` e guarda até ACORDE_LEVE; cada acorde gasta o que tem. Fica primeiro a mais aguda (a melodia), depois as
     * outras de baixo para cima, para a mão esquerda não perder força. Trecho calmo toca inteiro, e nenhuma batida some.
     */
    private static int[][] aliviar(int[][] d, double ms) {
        List<int[]> r = new ArrayList<>();
        double folego = ACORDE_LEVE;
        for (int i = 0, j; i < d.length; i = j) {
            for (j = i + 1; j < d.length && d[j][1] - d[j - 1][1] <= MESMO_ACORDE; ) j++;
            if (i > 0) folego = Math.min(ACORDE_LEVE, folego + (d[i][1] - d[i - 1][1]) / ms);
            int[][] acorde = Arrays.copyOfRange(d, i, j);
            Arrays.sort(acorde, (a, b) -> Integer.compare(a[0], b[0]));
            int cabe = Math.min(acorde.length, Math.max(1, (int) (folego + .01)));
            r.add(acorde[acorde.length - 1]);
            for (int k = 0; k < cabe - 1; k++) r.add(acorde[k]);
            folego = Math.max(0, folego - cabe);
        }
        r.sort((a, b) -> Integer.compare(a[1], b[1]));
        return r.toArray(new int[0][]);
    }

    /**
     * O jogo no celular esquece o som das teclas que não usa há um tempo, e a próxima batida delas sai atrasada: os acordes
     * se quebravam. Medido no A05 (uns 140 ms) e no POCO (uns 45 ms); no PC não acontece. As teclas dividem o som de duas em
     * duas. Aqui essas batidas saem antes, para soarem na hora. A música toda anda `sobra` para a primeira não cair antes do zero.
     */
    private static int[][] adiantar(int[][] d, int atraso) {
        int[] batida = new int[64], quando = new int[64];
        Arrays.fill(batida, -1);
        int sobra = atraso * 3 / 2;
        int[][] r = new int[d.length][];
        boolean[] frias = new boolean[d.length];
        for (int i = 0; i < d.length; i++) {
            int a = d[i][0], ini = d[i][1];
            while (a < Teclado.DE) a += 12;
            while (a > Teclado.ATE) a -= 12;
            int p = a / 2;
            frias[i] = batida[p] < 0 || i - batida[p] > ESFRIA_BATIDAS || ini - quando[p] > ESFRIA_MS;
            batida[p] = i;
            quando[p] = ini;
            r[i] = new int[]{a, ini + sobra, Math.max(d[i][2], ini + MINIMO) + sobra, ini};
        }
        for (int i = 0; i < d.length; i++) if (frias[i]) {      // várias frias juntas: o celular demora mais
            int juntas = 0;
            for (int j = i - 1; j >= 0 && d[i][1] - d[j][1] <= 60; j--) if (frias[j]) juntas++;
            for (int j = i + 1; j < d.length && d[j][1] - d[i][1] <= 60; j++) if (frias[j]) juntas++;
            int antes = Math.min(sobra, atraso + juntas * atraso * 18 / 100);
            r[i][1] -= antes;
            r[i][2] -= antes;
        }
        Arrays.sort(r, (x, y) -> Integer.compare(x[1], y[1]));
        return r;
    }

    /** Celular lento demora mais entre um gesto e outro: solta um pouco antes para a próxima nota não atrasar. */
    void mediu(long ms) { demora += (Math.max(0, Math.min(150, ms)) - demora) * .15; }
    int folga() { return (int) Math.max(FOLGA, Math.min(90, demora * 1.3 + 8)); }

    /** Escolhe onde soltar tudo de modo a encurtar o mínimo de som (programação dinâmica, de trás para a frente). */
    private void dividir() {
        int n = notas.size();
        long[] custo = new long[n + 1];
        corte = new int[n + 1];
        for (int i = n - 1; i >= 0; i--) {
            custo[i] = Long.MAX_VALUE;
            for (int j = i + 1; j <= Math.min(n, i + DEDOS); j++) {
                if (j > i + 1 && notas.get(j - 1).ini - notas.get(i).ini > MAIS_LONGO) break;
                long c = 5 + custo[j];
                if (j < n) {
                    long limite = notas.get(j).ini - FOLGA, falta = notas.get(j - 1).ini + MINIMO - limite;
                    if (falta > 0) c += 400 + falta * 40;      // o próximo gesto sairia atrasado
                    for (int k = i; k < j; k++) c += Math.max(0, notas.get(k).fim - Math.max(limite, notas.get(k).ini + MINIMO));
                }
                if (c < custo[i]) { custo[i] = c; corte[i] = j; }
            }
        }
    }

    /** Nota mais grave e mais aguda. */
    int[] alcance() {
        int[] r = {127, 0};
        for (Nota n : notas) { r[0] = Math.min(r[0], n.altura); r[1] = Math.max(r[1], n.altura); }
        return r;
    }

    long duracao() {
        long f = 0;
        for (Nota n : notas) f = Math.max(f, n.fim);
        return f;
    }

    boolean acabou() { return prox >= notas.size(); }
    /** Começo da próxima nota, ou -1. */
    long proxima() { return acabou() ? -1 : notas.get(prox).ini; }

    void irPara(long t) {
        prox = 0;
        while (prox < notas.size() && notas.get(prox).ini < t) prox++;
    }

    /**
     * Continua no lugar de `velho`, com outra quantidade de notas, sem repetir nem pular nenhuma. Só dá entre duas batidas: tudo
     * que já tocou tem de vir antes, na música original, de tudo que falta. False: tente no próximo gesto.
     */
    boolean assumir(Plano velho) {
        if (velho.acabou()) return false;
        int corta = Integer.MAX_VALUE, k = 0;
        for (int i = velho.prox; i < velho.notas.size(); i++) corta = Math.min(corta, velho.notas.get(i).marca);
        for (int i = 0; i < velho.prox; i++) if (velho.notas.get(i).marca >= corta) return false;
        while (k < notas.size() && notas.get(k).marca < corta) k++;
        for (int i = k; i < notas.size(); i++) if (notas.get(i).marca < corta) return false;
        if (k == notas.size()) return false;
        prox = k;
        demora = velho.demora;
        return true;
    }

    /** O próximo gesto: toques {altura, início, fim} em ms a partir de `agora`, em ordem de início. */
    List<int[]> gesto(long agora) {
        List<int[]> r = new ArrayList<>();
        if (acabou()) return r;
        int ate = corte[prox];
        long limite = ate < notas.size() ? notas.get(ate).ini - folga() : Long.MAX_VALUE;
        int[] solta = new int[128];
        for (; prox < ate; prox++) {
            Nota n = notas.get(prox);
            int ini = (int) Math.max(0, n.ini - agora);
            if (solta[n.altura] > 0) ini = Math.max(ini, solta[n.altura] + REPETIR - 5);
            int fim = (int) Math.max(ini + MINIMO, Math.min(n.fim, limite) - agora);
            solta[n.altura] = fim;
            r.add(new int[]{n.altura, ini, fim});
        }
        r.sort((a, b) -> Integer.compare(a[1], b[1]));
        // soltar uma tecla no mesmo instante em que outra começa confunde a contagem de dedos do Android
        for (int[] x : r) {
            int f = x[2];
            while (f > x[1] + 15 && junto(r, f)) f--;
            if (junto(r, f)) for (f = x[2]; junto(r, f); ) f++;
            x[2] = f;
        }
        return r;
    }

    private static boolean junto(List<int[]> r, int fim) {
        for (int[] o : r) if (Math.abs(o[1] - fim) < 2) return true;
        return false;
    }

    static int[][] ler(String texto) {          // "altura,ini,fim;altura,ini,fim;..."
        String[] p = texto.split(";");
        int[][] r = new int[p.length][];
        for (int i = 0; i < p.length; i++) {
            String[] c = p[i].split(",");
            r[i] = new int[]{Integer.parseInt(c[0]), Integer.parseInt(c[1]), Integer.parseInt(c[2])};
        }
        Arrays.sort(r, (a, b) -> Integer.compare(a[1], b[1]));
        return r;
    }
}
