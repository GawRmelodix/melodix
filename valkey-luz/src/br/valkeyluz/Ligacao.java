package br.valkeyluz;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.provider.Settings;

import java.io.BufferedInputStream;
import java.io.BufferedReader;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.BufferedOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStreamReader;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;

/** O fio entre o app e a Mao. Tudo que chega é entregue na thread da tela. */
final class Ligacao {
    static final class Foto { int w, h; int[] px; }

    private static final Handler TELA = new Handler(Looper.getMainLooper());
    private static final ExecutorService FILA = Executors.newSingleThreadExecutor();     // nada de rede na thread da tela
    private static volatile Ligacao atual;

    static volatile String emFoco;             // app que está na frente
    static volatile String ultimoErro;
    /** Lê e apaga: um erro antigo não pode explicar uma recusa nova. */
    static String erroDoToque() { String e = String.valueOf(ultimoErro); ultimoErro = null; return e; }
    static Runnable mudouFoco;

    private final Socket fio;
    private final DataInputStream de;
    private final DataOutputStream para;
    private final Map<Integer, Consumer<Boolean>> gestos = new HashMap<>();
    private final Map<Integer, Consumer<Foto>> fotos = new HashMap<>();
    private final Map<Integer, Consumer<Float>> medidas = new HashMap<>();
    private final Map<Integer, Consumer<float[]>> olhares = new HashMap<>();
    private int numero;

    private Ligacao(int porta, String senha) throws IOException {
        fio = new Socket();
        fio.connect(new InetSocketAddress("127.0.0.1", porta), 2000);
        fio.setTcpNoDelay(true);
        fio.setSoTimeout(3000);
        de = new DataInputStream(new BufferedInputStream(fio.getInputStream(), 1 << 16));
        para = new DataOutputStream(new BufferedOutputStream(fio.getOutputStream()));
        para.write(senha.getBytes("US-ASCII"));
        para.flush();
        if (de.readInt() != Mao.VERSAO) { para.writeByte(Mao.SAIR); para.flush(); fio.close(); throw new IOException("mao de outra versao"); }
        fio.setSoTimeout(0);
    }

    static boolean viva() { Ligacao l = atual; return l != null && !l.fio.isClosed(); }

    private static SharedPreferences guardado(Context c) { return c.getSharedPreferences("ligacao", 0); }
    private static int partida(Context c) { return Settings.Global.getInt(c.getContentResolver(), Settings.Global.BOOT_COUNT, 0); }

    /** Volta a falar com a mão que já está ligada desde a última ativação. */
    static void tentar(Context c, Consumer<Boolean> fim) {
        final Context app = c.getApplicationContext();
        FILA.execute(() -> {
            if (!viva()) try {
                SharedPreferences g = guardado(app);
                if (g.getInt("porta", 0) > 0 && g.getInt("partida", -1) == partida(app)) abrir(g.getInt("porta", 0), g.getString("senha", ""));
            } catch (IOException desligada) { }
            final boolean ok = viva();
            TELA.post(() -> fim.accept(ok));
        });
    }

    private static void abrir(int porta, String senha) throws IOException {
        Ligacao l = new Ligacao(porta, senha);
        atual = l;
        Thread t = new Thread(l::ouvir);
        t.setDaemon(true);
        t.start();
    }

    /** Liga a mão pela Depuração por Wi-Fi. Fora da thread da tela. */
    static void ligar(Context c, int porta, Identidade id) throws Exception {
        StringBuilder senha = new StringBuilder();
        for (byte b : Curva.sortear(32)) senha.append(String.format("%02x", b));
        String apk = c.getApplicationInfo().sourceDir;
        try (Adb a = new Adb("127.0.0.1", porta, id)) {
            // sai do grupo do adbd para continuar ligada quando a depuração ou o Wi-Fi desligarem
            a.rodar("exec:pkill valkey_mao; for g in /acct /sys/fs/cgroup /dev/cg2_bpf; do echo $$ > $g/cgroup.procs; done 2>/dev/null; "
                    + "appops set " + c.getPackageName() + " SYSTEM_ALERT_WINDOW allow; cmd statusbar collapse; export CLASSPATH='" + apk + "'; "
                    + "exec setsid app_process /system/bin --nice-name=valkey_mao br.valkeyluz.Mao 2>/dev/null");
            a.saida.write((senha + "\n").getBytes("US-ASCII"));
            Thread guarda = new Thread(() -> { try { Thread.sleep(20000); a.close(); } catch (InterruptedException | IOException e) { } });
            guarda.start();
            String s;
            BufferedReader r = new BufferedReader(new InputStreamReader(a.entrada));
            while ((s = r.readLine()) != null && !s.startsWith("porta ")) ultimoErro = s;
            guarda.interrupt();
            if (s == null) throw new IOException("a mao nao abriu: " + ultimoErro);
            int p = Integer.parseInt(s.substring(6).trim());
            abrir(p, senha.toString());
            guardado(c).edit().putInt("porta", p).putString("senha", senha.toString()).putInt("partida", partida(c)).apply();
        }
    }

    static Identidade identidade(Context c) throws Exception { return new Identidade(new File(c.getNoBackupFilesDir(), "identidade")); }
    static boolean pareado(Context c) { return guardado(c).getBoolean("pareado", false); }
    static void pareado(Context c, boolean sim) { guardado(c).edit().putBoolean("pareado", sim).apply(); }

    private void ouvir() {
        try {
            for (; ; ) {
                byte o = de.readByte();
                if (o == Mao.GESTO) { int id = de.readInt(); boolean ok = de.readBoolean(); TELA.post(() -> { Consumer<Boolean> f = gestos.remove(id); if (f != null) f.accept(ok); }); }
                else if (o == Mao.FOCO) { emFoco = de.readUTF(); TELA.post(() -> { if (mudouFoco != null) mudouFoco.run(); }); }
                else if (o == Mao.QUADROS) { int id = de.readInt(); float q = de.readFloat(); TELA.post(() -> { Consumer<Float> f = medidas.remove(id); if (f != null) f.accept(q); }); }
                else if (o == Mao.OLHAR) {
                    int id = de.readInt();
                    float[] r = de.readBoolean() ? new float[]{de.readFloat(), de.readFloat(), de.readFloat(), de.readFloat()} : null;
                    TELA.post(() -> { Consumer<float[]> f = olhares.remove(id); if (f != null) f.accept(r); });
                }
                else if (o == Mao.ERRO) ultimoErro = de.readUTF();
                else if (o == Mao.FOTO) {
                    int id = de.readInt();
                    Foto f = new Foto();
                    f.w = de.readInt(); f.h = de.readInt();
                    f.px = new int[f.w * f.h];
                    byte[] linha = new byte[f.w * 4];
                    for (int y = 0, i = 0; y < f.h; y++) {
                        de.readFully(linha);
                        for (int x = 0; x < linha.length; x += 4) f.px[i++] = 0xFF000000 | (linha[x] & 255) << 16 | (linha[x + 1] & 255) << 8 | linha[x + 2] & 255;
                    }
                    TELA.post(() -> { Consumer<Foto> r = fotos.remove(id); if (r != null) r.accept(f.w == 0 ? null : f); });
                }
            }
        } catch (IOException | RuntimeException | OutOfMemoryError e) {
            try { fio.close(); } catch (IOException x) { }
            TELA.post(() -> {       // ninguém pode ficar esperando uma resposta que não vem mais
                for (Consumer<Boolean> f : gestos.values().toArray(new Consumer[0])) f.accept(false);
                for (Consumer<Foto> f : fotos.values().toArray(new Consumer[0])) f.accept(null);
                for (Consumer<Float> f : medidas.values().toArray(new Consumer[0])) f.accept(0f);
                for (Consumer<float[]> f : olhares.values().toArray(new Consumer[0])) f.accept(null);
                gestos.clear();
                medidas.clear();
                olhares.clear();
                fotos.clear();
                if (mudouFoco != null) mudouFoco.run();
            });
        }
    }

    private interface Pedido { void em(DataOutputStream s) throws IOException; }
    private void mandar(Pedido p) {
        FILA.execute(() -> { try { p.em(para); para.flush(); } catch (IOException e) { try { fio.close(); } catch (IOException x) { } } });
    }

    /** `t`: {x, y, x final, y final, início, fim} por dedo, em ms a partir de agora. */
    static boolean gesto(List<float[]> t, Consumer<Boolean> fim) {
        Ligacao l = atual;
        if (!viva()) return false;
        int id = ++l.numero;
        long zero = SystemClock.uptimeMillis();
        if (fim != null) l.gestos.put(id, fim);
        l.mandar(s -> {
            s.writeByte(Mao.GESTO); s.writeInt(id); s.writeInt(t.size()); s.writeLong(zero);
            for (float[] x : t) for (float v : x) s.writeFloat(v);
        });
        return true;
    }
    static void soltar() { if (viva()) atual.mandar(s -> s.writeByte(Mao.SOLTAR)); }
    static void casa() { if (viva()) atual.mandar(s -> s.writeByte(Mao.CASA)); }
    /** null: não deu para fotografar. */
    static void foto(Consumer<Foto> fim) {
        Ligacao l = atual;
        if (!viva()) { fim.accept(null); return; }
        int id = ++l.numero;
        l.fotos.put(id, fim);
        l.mandar(s -> { s.writeByte(Mao.FOTO); s.writeInt(id); });
    }
    /** Espera até `ms` a pergunta Mobile/Desktop aparecer (ver Pergunta.achar); null: não apareceu. Um pedido novo encerra o anterior. */
    static void pergunta(int ms, Consumer<float[]> fim) {
        Ligacao l = atual;
        if (!viva()) { fim.accept(null); return; }
        int id = ++l.numero;
        l.olhares.put(id, fim);
        l.mandar(s -> { s.writeByte(Mao.OLHAR); s.writeInt(id); s.writeInt(ms); });
    }
    /** Quantos quadros por segundo este app desenha; 0: não deu para medir. Demora um pouco mais de 1 segundo. */
    static void quadros(String app, Consumer<Float> fim) {
        Ligacao l = atual;
        if (!viva() || app == null) { fim.accept(0f); return; }
        int id = ++l.numero;
        l.medidas.put(id, fim);
        l.mandar(s -> { s.writeByte(Mao.QUADROS); s.writeInt(id); s.writeUTF(app); });
    }
}
