package br.valkeyluz;

import android.content.Context;
import android.provider.Settings;
import android.text.format.DateFormat;

import java.util.Date;

/**
 * O "Bloqueador automático" da Samsung é uma proteção do celular: ligado, ele corta a Depuração por Wi-Fi, e quem o pausou
 * por 30 minutos vê a ligação cair quando ele volta. O app só lê o estado para explicar; quem decide e mexe nele é a pessoa.
 */
final class Bloqueador {
    private static int seguro(Context c, String nome) {
        try { return Settings.Secure.getInt(c.getContentResolver(), nome, 0); } catch (RuntimeException semAcesso) { return 0; }
    }
    static boolean ligado(Context c) { return seguro(c, "rampart_main_switch_enabled") == 1; }

    /** Hora em que ele volta sozinho ("14:30"), ou null se não estiver só pausado. */
    static String volta(Context c) {
        try {
            long t = Settings.Global.getLong(c.getContentResolver(), "auto_enabled_deadline_wall", 0), falta = t - System.currentTimeMillis();
            return ligado(c) || falta <= 0 || falta > 24 * 3600_000L ? null : DateFormat.getTimeFormat(c).format(new Date(t));
        } catch (RuntimeException semAcesso) { return null; }
    }

    /** O que dizer quando a ligação caiu. */
    static String caiu(Context c, String comum) {
        return ligado(c) ? "O Bloqueador automático da Samsung ligou e cortou a ligação. Abra o valkey-luz e toque em Ativar." : comum;
    }
}