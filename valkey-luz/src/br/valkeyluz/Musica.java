package br.valkeyluz;

import android.app.ActivityManager;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.os.BatteryManager;
import android.os.Build;
import android.os.SystemClock;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

/** O que fica guardado no celular: a última música, o modo leve e um registro curto para achar defeitos. */
final class Musica {
    private static final long TRES_HORAS = 3 * 3600_000L;

    private static SharedPreferences p(Context c) { return c.getSharedPreferences("valkey", 0); }
    private static File arquivo(Context c) { return new File(c.getFilesDir(), "musica.txt"); }

    static void guardar(Context c, String titulo, String dados) {
        try { Files.write(arquivo(c).toPath(), (titulo.replace('\n', ' ') + "\n" + dados).getBytes(StandardCharsets.UTF_8)); }
        catch (IOException semEspaco) { anotar(c, "nao guardou a musica"); }
    }

    /** Apaga do Histórico e, se era a última usada, ela também não volta quando o app abrir. */
    static void apagar(Context c, Historico.Musica m) {
        if (!Historico.apagar(c, m.id)) return;
        String[] a = arquivada(c);
        if (a != null && Historico.chave(a[1]) == m.chave) arquivo(c).delete();
        if (Tocador.atual == null && Historico.chave(Tocador.dados) == m.chave) { Tocador.titulo = null; Tocador.dados = null; }
    }

    /** Traz a última música de volta para o Tocador. */
    static boolean ler(Context c) {
        String[] a = arquivada(c);
        if (a != null) { Tocador.titulo = a[0]; Tocador.dados = a[1]; return true; }
        java.util.List<Historico.Musica> l = Historico.lista(c);           // nunca tocou nada, mas o Melodix Mobile já mandou uma
        if (l.isEmpty()) return false;
        Historico.Musica nova = java.util.Collections.max(l, (a1, b1) -> Long.compare(a1.quando, b1.quando));
        String d = Historico.dados(c, nova.id);
        if (d == null) return false;
        Tocador.titulo = nova.titulo;
        Tocador.dados = d;
        return true;
    }
    /** Nome e notas da última música, ou null. */
    static String[] arquivada(Context c) {
        try {
            String s = new String(Files.readAllBytes(arquivo(c).toPath()), StandardCharsets.UTF_8);
            int i = s.indexOf('\n');
            return i < 0 || i + 1 >= s.length() ? null : new String[]{s.substring(0, i), s.substring(i + 1)};
        } catch (IOException naoTem) { return null; }
    }

    static String ultima(Context c) {
        if (Tocador.dados != null) return Tocador.titulo;
        return ler(c) ? Tocador.titulo : "";
    }

    static void barraAberta(Context c, boolean sim) { p(c).edit().putLong("barra", sim ? System.currentTimeMillis() : 0).apply(); }
    /** Só vale para o mesmo jogo: não reaparece no dia seguinte nem depois de reiniciar o celular. */
    static boolean barraEstavaAberta(Context c) {
        long ha = System.currentTimeMillis() - p(c).getLong("barra", 0);
        return ha >= 0 && ha < TRES_HORAS && ha < SystemClock.elapsedRealtime();
    }

    private static long memoria(Context c) {
        ActivityManager.MemoryInfo m = new ActivityManager.MemoryInfo();
        ((ActivityManager) c.getSystemService(Context.ACTIVITY_SERVICE)).getMemoryInfo(m);
        return m.totalMem;
    }
    /** Liga sozinho em celular de até 4 GB; a escolha da pessoa vale mais. */
    static boolean leve(Context c) { return p(c).getBoolean("leve", memoria(c) < 4_600_000_000L); }
    /**
     * A velocidade que vale para decidir quantas notas tocar (ver Plano.folego). Quem manda é o jogo na hora, não o modelo do
     * celular; a chave do modo leve, se a pessoa mexeu nela, vale mais. `quadros` 0: não deu para medir.
     */
    static float velocidade(Context c, float quadros, boolean movel) {
        if (p(c).contains("leve")) return leve(c) ? Math.min(28, quadros > 0 ? quadros : 28) : 60;
        return quadros > 0 ? noCalor(quadros, calor(c)) : leve(c) && !movel ? 28 : 60;
    }
    /** Temperatura da bateria em graus, 0 se o celular não disser. É só ler um aviso que o Android já deixa pronto: não pesa no jogo. */
    static float calor(Context c) {
        try {
            Intent i = c.registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
            return i == null ? 0 : i.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0) / 10f;
        } catch (RuntimeException naoDeixou) { return 0; }
    }
    /**
     * Quem manda é o FPS; o calor é só precaução. Celular forte esquenta justamente por rodar rápido: com o jogo solto, o calor
     * não tira nada. Com o jogo já no limite, desconta 2% por grau acima de 40, no máximo 10%. Abaixo de 28 quadros a queda já conta sozinha.
     */
    private static final float QUENTE = 40, SOLTO = 40;
    static float noCalor(float quadros, float graus) {
        if (quadros >= SOLTO) return quadros;
        return Math.max(Math.min(quadros, 28), quadros * (1 - Math.min(.1f, Math.max(0, graus - QUENTE) * .02f)));
    }
    /** A pessoa ligou o modo leve: o aviso não pode pôr a culpa no jogo. */
    static boolean pediuLeve(Context c) { return p(c).contains("leve") && leve(c); }
    /** Quanto este celular demora a mais para soar uma tecla que o jogo esqueceu (ver Plano.adiantar). Medido no A05: 100 a 140 ms no piano pc, 90 a 120 no mobile; no POCO, 45. */
    static int atraso(Context c, boolean movel) { return memoria(c) >= 4_600_000_000L ? 45 : movel ? 100 : 120; }
    static void leve(Context c, boolean sim) { p(c).edit().putBoolean("leve", sim).apply(); }

    static String versao(Context c) {
        try { return c.getPackageManager().getPackageInfo(c.getPackageName(), 0).versionName; } catch (Exception e) { return "?"; }
    }

    static synchronized void anotar(Context c, String s) {
        String r = p(c).getString("registro", "") + String.format("%tT ", System.currentTimeMillis()) + s + "\n";
        p(c).edit().putString("registro", r.length() > 4000 ? r.substring(r.indexOf('\n', r.length() - 4000) + 1) : r).apply();
    }
    /** Sem nome de música, conta ou qualquer dado da pessoa. */
    static String informacoes(Context c) {
        return "valkey-luz " + versao(c) + "\n" + Build.MANUFACTURER + " " + Build.MODEL + ", Android " + Build.VERSION.RELEASE + ", "
                + Math.round(memoria(c) / 1e8) / 10f + " GB\nmodo leve: " + (leve(c) ? "sim" : "nao") + ", ativado: " + (Ligacao.viva() ? "sim" : "nao") + ", ultimo erro: " + Ligacao.ultimoErro
                + "\n" + p(c).getString("registro", "");
    }
}
