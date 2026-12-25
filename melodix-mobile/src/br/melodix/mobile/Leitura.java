package br.melodix.mobile;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.os.IBinder;
import android.os.PowerManager;

/** Mantém a leitura da partitura andando com o app em segundo plano ou a tela apagada, e avisa quando termina. */
public final class Leitura extends Service {
    private static final int LENDO = 1, FIM = 2;
    private static final long LIMITE = 60 * 60_000L;       // se algo travar, não segura o celular acordado para sempre
    private static String texto = "Lendo a partitura";
    private static int parte = 0;
    private static boolean ativa;
    private PowerManager.WakeLock acordado;

    // startService, e não startForegroundService: quem começa é sempre a tela aberta, e assim uma leitura que falha na hora não derruba o app
    static void comecar(Context c) {
        texto = "Lendo a partitura";
        parte = 0;
        c.getSystemService(NotificationManager.class).cancel(FIM);
        try { c.startService(new Intent(c, Leitura.class)); } catch (RuntimeException semSegundoPlano) { }
    }

    static void parar(Context c) { c.stopService(new Intent(c, Leitura.class)); }

    static void andamento(Context c, String t, int p) {
        texto = t;
        parte = p;
        if (ativa) c.getSystemService(NotificationManager.class).notify(LENDO, aviso(c));
    }

    static void avisarFim(Context c, String titulo, String t) {
        canais(c);
        c.getSystemService(NotificationManager.class).notify(FIM, base(c, "fim").setContentTitle(titulo).setContentText(t).setAutoCancel(true).build());
    }

    private static void canais(Context c) {
        NotificationManager n = c.getSystemService(NotificationManager.class);
        n.createNotificationChannel(new NotificationChannel("lendo", "Lendo a partitura", NotificationManager.IMPORTANCE_LOW));
        n.createNotificationChannel(new NotificationChannel("fim", "Música pronta", NotificationManager.IMPORTANCE_HIGH));
    }

    private static Notification.Builder base(Context c, String canal) {
        return new Notification.Builder(c, canal).setSmallIcon(R.drawable.nota).setColor(0xFF1A7EF0)
                .setContentIntent(PendingIntent.getActivity(c, 0, new Intent(c, Principal.class), PendingIntent.FLAG_IMMUTABLE));
    }

    private static Notification aviso(Context c) {
        return base(c, "lendo").setContentTitle("Convertendo a música").setContentText(texto)
                .setProgress(100, parte, parte <= 0).setOngoing(true).setOnlyAlertOnce(true).build();
    }

    @Override public int onStartCommand(Intent i, int f, int id) {
        canais(this);
        try {
            startForeground(LENDO, aviso(this));
            ativa = true;
        } catch (RuntimeException e) {       // o Android não deixou: a leitura segue enquanto a tela estiver aberta
            stopSelf();
            return START_NOT_STICKY;
        }
        if (acordado == null) {
            acordado = getSystemService(PowerManager.class).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "melodix:leitura");
            acordado.setReferenceCounted(false);
        }
        acordado.acquire(LIMITE);
        return START_NOT_STICKY;
    }

    @Override public void onTimeout(int id, int tipo) { stopSelf(); }      // Android 15: limite de horas por dia
    @Override public void onDestroy() {
        ativa = false;
        if (acordado != null && acordado.isHeld()) acordado.release();
        super.onDestroy();
    }
    @Override public IBinder onBind(Intent i) { return null; }
}
