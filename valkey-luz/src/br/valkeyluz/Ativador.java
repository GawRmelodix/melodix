package br.valkeyluz;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.RemoteInput;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.graphics.drawable.Icon;
import android.net.nsd.NsdManager;
import android.net.nsd.NsdServiceInfo;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;

import java.net.NetworkInterface;
import java.net.SocketException;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;

/** Ativação guiada: espera a pessoa ligar a Depuração por Wi-Fi, recebe o código dela na notificação e liga a Mao. */
public final class Ativador extends Service {
    private static final String CANAL = "ativar", CODIGO = "codigo", PAREAR = "_adb-tls-pairing._tcp", CONECTAR = "_adb-tls-connect._tcp";
    static Ativador atual;

    private final Handler fio = new Handler(Looper.getMainLooper());
    private final List<NsdManager.DiscoveryListener> buscas = new ArrayList<>();
    private final ArrayDeque<NsdServiceInfo> fila = new ArrayDeque<>();
    private NsdManager rede;
    private boolean resolvendo, ocupado;
    private int portaParear, portaConectar;

    static void comecar(Context c) { c.startForegroundService(new Intent(c, Ativador.class)); }
    static void parar(Context c) { c.stopService(new Intent(c, Ativador.class)); }

    @Override public IBinder onBind(Intent i) { return null; }
    @Override public void onCreate() {
        atual = this;
        avisos().createNotificationChannel(new NotificationChannel(CANAL, "Ativação", NotificationManager.IMPORTANCE_HIGH));
        startForeground(1, aviso("Ligue a Depuração por Wi-Fi", "Depois toque em \"Parear o dispositivo com um código de pareamento\".", false));
        rede = (NsdManager) getSystemService(NSD_SERVICE);
        procurar(PAREAR);
        procurar(CONECTAR);
        fio.postDelayed(this::stopSelf, 10 * 60_000);      // desistiu no meio: não fica para sempre
    }
    @Override public int onStartCommand(Intent i, int f, int id) {
        Bundle r = i == null ? null : RemoteInput.getResultsFromIntent(i);
        if (r != null && r.getCharSequence(CODIGO) != null) codigo(r.getCharSequence(CODIGO).toString().replaceAll("\\D", ""));
        else ligarSePuder();
        return START_NOT_STICKY;
    }
    @Override public void onDestroy() {
        atual = null;
        fio.removeCallbacksAndMessages(null);
        for (NsdManager.DiscoveryListener b : buscas) try { rede.stopServiceDiscovery(b); } catch (IllegalArgumentException jaParou) { }
        super.onDestroy();
    }

    // ---------- notificação ----------
    private NotificationManager avisos() { return getSystemService(NotificationManager.class); }
    private Notification aviso(String titulo, String texto, boolean pede) {
        Notification.Builder b = new Notification.Builder(this, CANAL).setSmallIcon(R.drawable.piano).setColor(0xFF7A48F0)
                .setContentTitle(titulo).setContentText(texto).setStyle(new Notification.BigTextStyle().bigText(texto)).setOngoing(true).setOnlyAlertOnce(!pede)
                .setContentIntent(PendingIntent.getActivity(this, 0, new Intent(this, Principal.class), PendingIntent.FLAG_IMMUTABLE));
        if (pede) {
            PendingIntent p = PendingIntent.getForegroundService(this, 1, new Intent(this, Ativador.class),
                    PendingIntent.FLAG_UPDATE_CURRENT | (Build.VERSION.SDK_INT >= 31 ? PendingIntent.FLAG_MUTABLE : 0));
            b.addAction(new Notification.Action.Builder((Icon) null, "Digitar o código", p)
                    .addRemoteInput(new RemoteInput.Builder(CODIGO).setLabel("Os 6 números").build()).build());
        }
        return b.build();
    }
    private void dizer(String titulo, String texto, boolean pede) { avisos().notify(1, aviso(titulo, texto, pede)); }

    // ---------- achar a depuração deste celular na rede ----------
    private void procurar(String tipo) {
        NsdManager.DiscoveryListener b = new NsdManager.DiscoveryListener() {
            @Override public void onServiceFound(NsdServiceInfo s) { fio.post(() -> { fila.add(s); resolver(); }); }
            @Override public void onServiceLost(NsdServiceInfo s) {
                fio.post(() -> {
                    if (!tipo.equals(PAREAR) || portaParear == 0 || ocupado) return;
                    portaParear = 0;
                    dizer("A janela do código fechou", "Toque de novo em \"Parear o dispositivo com um código de pareamento\" e deixe a janela aberta.", false);
                });
            }
            @Override public void onStartDiscoveryFailed(String t, int e) { Musica.anotar(Ativador.this, "busca recusada " + e); }
            @Override public void onStopDiscoveryFailed(String t, int e) { }
            @Override public void onDiscoveryStarted(String t) { }
            @Override public void onDiscoveryStopped(String t) { }
        };
        buscas.add(b);
        rede.discoverServices(tipo, NsdManager.PROTOCOL_DNS_SD, b);
    }
    private void resolver() {            // o Android antigo só resolve um por vez
        if (resolvendo || fila.isEmpty()) return;
        resolvendo = true;
        NsdServiceInfo s = fila.poll();
        rede.resolveService(s, new NsdManager.ResolveListener() {
            @Override public void onResolveFailed(NsdServiceInfo x, int e) { fio.post(() -> { resolvendo = false; resolver(); }); }
            @Override public void onServiceResolved(NsdServiceInfo x) { fio.post(() -> { resolvendo = false; achou(x); resolver(); }); }
        });
    }
    private void achou(NsdServiceInfo s) {
        try { if (s.getHost() == null || NetworkInterface.getByInetAddress(s.getHost()) == null) return; }       // é outro celular da casa
        catch (SocketException e) { return; }
        if (s.getServiceType().contains("pairing")) {
            portaParear = s.getPort();
            dizer("Digite o código que está na tela", "Decore os 6 números da janela, toque em \"Digitar o código\" aqui, escreva e toque em Enviar. Não feche a janela.", true);
        } else { portaConectar = s.getPort(); ligarSePuder(); }
    }

    // ---------- parear e ligar ----------
    private void codigo(String c) {
        if (c.length() != 6) { dizer("O código tem 6 números", "Toque em \"Digitar o código\" e tente de novo.", true); return; }
        if (portaParear == 0 || ocupado) { dizer("A janela do código fechou", "Toque de novo em \"Parear o dispositivo com um código de pareamento\".", false); return; }
        ocupado = true;
        final int porta = portaParear;
        dizer("Conferindo o código...", "Só um instante.", false);
        new Thread(() -> {
            String erro = null;
            try { Adb.parear("127.0.0.1", porta, c, Ligacao.identidade(this)); }
            catch (Exception e) { erro = String.valueOf(e); }
            final String x = erro;
            fio.post(() -> {
                ocupado = false;
                portaParear = 0;
                if (x != null) {
                    Musica.anotar(this, "nao pareou: " + x);
                    dizer("O código não deu certo", "Toque de novo em \"Parear o dispositivo com um código de pareamento\" para receber outro.", false);
                    return;
                }
                Ligacao.pareado(this, true);
                ligarSePuder();
            });
        }).start();
    }

    private void ligarSePuder() {
        if (ocupado || portaConectar == 0 || !Ligacao.pareado(this) || Ligacao.viva()) return;
        ocupado = true;
        final int porta = portaConectar;
        dizer("Ligando...", "Só um instante.", false);
        new Thread(() -> {
            Exception erro = null;
            try { Ligacao.ligar(this, porta, Ligacao.identidade(this)); }
            catch (Exception e) { erro = e; }
            final Exception x = erro;
            fio.post(() -> {
                ocupado = false;
                if (x == null) { pronto(); return; }
                Musica.anotar(this, "nao ligou: " + x);
                if (x instanceof Adb.NaoPareado) {
                    Ligacao.pareado(this, false);
                    dizer("Falta o código", "Toque em \"Parear o dispositivo com um código de pareamento\".", false);
                } else dizer("Não consegui ligar", "Desligue e ligue de novo a Depuração por Wi-Fi.", false);
            });
        }).start();
    }

    private void pronto() {
        Musica.anotar(this, "mao ligada");
        stopForeground(STOP_FOREGROUND_REMOVE);
        try { startActivity(new Intent(this, Principal.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); } catch (RuntimeException e) { }
        stopSelf();
    }
}
