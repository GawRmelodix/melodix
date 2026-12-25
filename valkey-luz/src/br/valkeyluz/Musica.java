package br.valkeyluz;

import android.app.ActivityManager;
import android.content.Context;
import android.content.SharedPreferences;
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

    /** Traz a última música de volta para o Tocador. */
    static boolean ler(Context c) {
        try {
            String s = new String(Files.readAllBytes(arquivo(c).toPath()), StandardCharsets.UTF_8);
            int i = s.indexOf('\n');
            if (i < 0 || i + 1 >= s.length()) return false;
            Tocador.titulo = s.substring(0, i);
            Tocador.dados = s.substring(i + 1);
            return true;
        } catch (IOException naoTem) { return false; }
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
