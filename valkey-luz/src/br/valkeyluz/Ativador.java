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
import android.provider.Settings;

import java.net.NetworkInterface;
import java.net.SocketException;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/** Ativação guiada: espera a pessoa ligar a Depuração por Wi-Fi, recebe o código dela na notificação e liga a Mao. */
public final class Ativador extends Service {
    private static final String CANAL = "ativar", CODIGO = "codigo", PAREAR = "_adb-tls-pairing._tcp", CONECTAR = "_adb-tls-connect._tcp";
    static Ativador atual;

    private final Handler fio = new Handler(Looper.getMainLooper());
    private final List<NsdManager.DiscoveryListener> buscas = new ArrayList<>();
    private final ArrayDeque<NsdServiceInfo> fila = new ArrayDeque<>();
    private NsdManager rede;
    private String nomeParear, nomeConectar;       // há outros celulares na mesma rede
    private boolean resolvendo, ocupado;
    private int portaParear, portaConectar, falhou;       // falhou: porta que já não deu certo
    private final Runnable desistir = this::stopSelf, demorou = () -> {
        if (!ocupado && !Ligacao.viva()) dizer("O código deu certo, falta ligar", "Desligue e ligue de novo a Depuração por Wi-Fi. Não precisa de outro código.", false);
    };

    private static Consumer<Boolean> sozinho;      // quem espera a religação silenciosa
    private boolean quieto;                        // religando por trás do jogo: sem avisos e sem abrir o app
    private static void responder(boolean ok) { Consumer<Boolean> s = sozinho; sozinho = null; if (s != null) s.accept(ok); }

    static void comecar(Context c) { responder(false); c.startForegroundService(new Intent(c, Ativador.class)); }
    /** A ligação caiu, mas a Depuração por Wi-Fi pode continuar ligada: tenta voltar sem a pessoa fazer nada. */
    static void religar(Context c, Consumer<Boolean> fim) {
        if (!Ligacao.pareado(c) || atual != null) { fim.accept(false); return; }
        sozinho = fim;
        try { c.startForegroundService(new Intent(c, Ativador.class).putExtra("quieto", true)); }
        catch (RuntimeException e) { Musica.anotar(c, "nao religou: " + e); responder(false); }
    }
    /** A tela onde se liga a depuração e já rola até ela. Sem CLEAR_TASK, só traz de volta a que está aberta, com a janela do código inteira. */
    static Intent telaDaDepuracao() {
        Bundle b = new Bundle();
        b.putString(":settings:fragment_args_key", "toggle_adb_wireless");
        return new Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS).putExtra(":settings:fragment_args_key", "toggle_adb_wireless")
                .putExtra(":settings:show_fragment_args", b).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
    }
    private void cansou() { if (ocupado) fio.postDelayed(this::cansou, 1000); else stopSelf(); }
    static void parar(Context c) { c.stopService(new Intent(c, Ativador.class)); }

    @Override public IBinder onBind(Intent i) { return null; }
    @Override public void onCreate() {
        atual = this;
        avisos().createNotificationChannel(new NotificationChannel(CANAL, "Ativação", NotificationManager.IMPORTANCE_HIGH));
        rede = (NsdManager) getSystemService(NSD_SERVICE);
    }
    @Override public int onStartCommand(Intent i, int f, int id) {
        quieto = i != null && i.getBooleanExtra("quieto", false);
        if (quieto) {
            startForeground(1, aviso("Religando...", "Só um instante.", false));
            procurar(CONECTAR);
            fio.postDelayed(this::cansou, 8000);
            return START_NOT_STICKY;
        }
        startForeground(1, aviso("Ligue a Depuração por Wi-Fi", "Depois toque em \"Parear o dispositivo com um código de pareamento\".", false));
        Bundle r = i == null ? null : RemoteInput.getResultsFromIntent(i);
        if (r != null && r.getCharSequence(CODIGO) != null) codigo(r.getCharSequence(CODIGO).toString().replaceAll("\\D", ""));
        else if (!ocupado) recomecar();
        return START_NOT_STICKY;
    }
    /** Cada toque em Ativar procura tudo do zero e mostra o aviso outra vez: a pessoa pode ter apagado o aviso, ou o Wi-Fi ter caído. */
    private void recomecar() {
        fio.removeCallbacksAndMessages(null);       // também o prazo curto da religação silenciosa
        resolvendo = false;
        fio.postDelayed(desistir, 10 * 60_000);      // desistiu no meio: não fica para sempre
        pararBuscas();
        fila.clear();
        portaParear = portaConectar = falhou = 0;
        startForeground(1, aviso("Ligue a Depuração por Wi-Fi", Ligacao.pareado(this) ? "Se já estiver ligada, desligue e ligue de novo."
                : "Depois toque em \"Parear o dispositivo com um código de pareamento\".", false));
        procurar(PAREAR);
        procurar(CONECTAR);
    }
    private void pararBuscas() {
        for (NsdManager.DiscoveryListener b : buscas) try { rede.stopServiceDiscovery(b); } catch (IllegalArgumentException jaParou) { }
        buscas.clear();
    }
    @Override public void onDestroy() {
        atual = null;
        responder(Ligacao.viva());
        fio.removeCallbacksAndMessages(null);
        pararBuscas();
        super.onDestroy();
    }

    // ---------- notificação ----------
    private NotificationManager avisos() { return getSystemService(NotificationManager.class); }
    private Notification aviso(String titulo, String texto, boolean pede) {
        Notification.Builder b = new Notification.Builder(this, quieto ? "tocar" : CANAL).setSmallIcon(R.drawable.piano).setColor(0xFF7A48F0)
                .setContentTitle(titulo).setContentText(texto).setStyle(new Notification.BigTextStyle().bigText(texto)).setOngoing(true).setOnlyAlertOnce(!pede)
                .setContentIntent(PendingIntent.getActivity(this, 0, quieto ? new Intent(this, Principal.class) : telaDaDepuracao(), PendingIntent.FLAG_IMMUTABLE));      // abrir o app aqui tirava a pessoa das configurações
        if (pede) {
            PendingIntent p = PendingIntent.getForegroundService(this, 1, new Intent(this, Ativador.class),
                    PendingIntent.FLAG_UPDATE_CURRENT | (Build.VERSION.SDK_INT >= 31 ? PendingIntent.FLAG_MUTABLE : 0));
            b.addAction(new Notification.Action.Builder((Icon) null, "Digitar o código", p)
                    .addRemoteInput(new RemoteInput.Builder(CODIGO).setLabel("Os 6 números").build()).build());
        }
        return b.build();
    }
    private void dizer(String titulo, String texto, boolean pede) { if (!quieto) avisos().notify(1, aviso(titulo, texto, pede)); }

    // ---------- achar a depuração deste celular na rede ----------
    private void procurar(String tipo) {
        NsdManager.DiscoveryListener b = new NsdManager.DiscoveryListener() {
            @Override public void onServiceFound(NsdServiceInfo s) { fio.post(() -> { if (!buscas.contains(this)) return; fila.add(s); resolver(); }); }
            @Override public void onServiceLost(NsdServiceInfo s) {
                fio.post(() -> {
                    if (!buscas.contains(this)) return;
                    if (tipo.equals(CONECTAR)) { if (s.getServiceName().equals(nomeConectar)) portaConectar = 0; return; }
                    if (portaParear == 0 || ocupado || !s.getServiceName().equals(nomeParear)) return;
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
            nomeParear = s.getServiceName();
            if (!ocupado) pedirCodigo();
        } else { nomeConectar = s.getServiceName(); portaConectar = s.getPort(); ligarSePuder(); }
    }

    private void pedirCodigo() {
        dizer("Toque na setinha ⌄ e digite o código", "Toque em \"Digitar o código\", escreva os 6 números da janela e toque em Enviar. Não feche a janela.", true);      // na barra, o aviso vem fechado e o botão só aparece pela setinha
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
                falhou = 0;
                dizer("Código certo!", "Ligando, só um instante.", false);
                fio.postDelayed(demorou, 15000);
                ligarSePuder();
            });
        }).start();
    }

    private void ligarSePuder() {
        if (ocupado || portaConectar == 0 || portaConectar == falhou || !Ligacao.pareado(this) || Ligacao.viva()) return;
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
                falhou = porta;
                fio.removeCallbacks(demorou);
                if (x instanceof Adb.NaoPareado) {
                    Ligacao.pareado(this, false);
                    if (portaParear != 0) pedirCodigo(); else dizer("Falta o código", "Toque em \"Parear o dispositivo com um código de pareamento\".", false);
                } else if (portaParear != 0) pedirCodigo();          // a janela do código está aberta: o aviso de erro não pode tomar o lugar do pedido
                else dizer("Não consegui ligar", "Desligue e ligue de novo a Depuração por Wi-Fi. Se não resolver, toque em \"Parear o dispositivo com um código de pareamento\".", false);
                ligarSePuder();          // a depuração pode ter voltado em outra porta enquanto esta falhava
            });
        }).start();
    }

    private void pronto() {
        Musica.anotar(this, "mao ligada");
        stopForeground(STOP_FOREGROUND_REMOVE);
        if (!quieto) try { startActivity(new Intent(this, Principal.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); } catch (RuntimeException e) { }
        stopSelf();
    }
}
