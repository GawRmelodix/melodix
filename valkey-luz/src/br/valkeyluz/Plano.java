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

    static final class Nota {
        final int altura;
        long ini, fim;
        Nota(int altura, long ini, long fim) { this.altura = altura; this.ini = ini; this.fim = fim; }
    }

    final List<Nota> notas = new ArrayList<>();
    private int[] corte;                        // corte[i] = onde termina o gesto que começa na nota i
    private int prox;
    private double demora = 10;                 // quanto este celular leva para trocar de gesto, em ms

    /** `dados` = [altura, início, fim] em ordem de início, como o Melodix calcula a partir do .ahk. */
    Plano(int[][] dados) { this(dados, false); }

    /** `leve`: em celular fraco, acordes enormes ficam com as notas das pontas, que são as que mais se ouvem. */
    Plano(int[][] dados, boolean leve) {
        if (leve) dados = aliviar(dados);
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
            Nota n = new Nota(a, ini, Math.max(d[2], ini + MINIMO));
            ultimo = ini;
            tecla[a] = n;
            ativas.add(n);
            notas.add(n);
        }
        dividir();
    }

    private static int[][] aliviar(int[][] d) {
        List<int[]> r = new ArrayList<>();
        for (int i = 0, j; i < d.length; i = j) {
            for (j = i + 1; j < d.length && d[j][1] - d[j - 1][1] <= MESMO_ACORDE; ) j++;
            int[][] acorde = Arrays.copyOfRange(d, i, j);
            Arrays.sort(acorde, (a, b) -> Integer.compare(a[0], b[0]));
            for (int k = 0; k < acorde.length; k++)
                if (k < ACORDE_LEVE / 2 || k >= acorde.length - (ACORDE_LEVE - ACORDE_LEVE / 2)) r.add(acorde[k]);
        }
        r.sort((a, b) -> Integer.compare(a[1], b[1]));
        return r.toArray(new int[0][]);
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
