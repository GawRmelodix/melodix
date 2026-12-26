package br.valkeyluz;

import android.os.SystemClock;
import android.view.InputDevice;
import android.view.InputEvent;
import android.view.KeyEvent;
import android.view.MotionEvent;

import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.RandomAccessFile;
import java.lang.reflect.Method;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.channels.FileChannel;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.locks.LockSupport;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * A "mão": roda fora do app, com o acesso que a pessoa liberou na Depuração por Wi-Fi, e só sabe fazer cinco coisas:
 * encostar na tela, fotografar a tela, ir para a tela inicial, dizer qual app está na frente e contar os quadros por segundo dele. Só obedece a quem souber
 * a senha sorteada pelo app, e termina quando o celular reinicia ou o app é apagado ou atualizado.
 */
public final class Mao {
    static final int VERSAO = 7;
    static final byte GESTO = 1, SOLTAR = 2, FOTO = 3, CASA = 4, SAIR = 5, FOCO = 6, ERRO = 7, QUADROS = 8, OLHAR = 9;

    private static final int DEDOS = Plano.DEDOS;       // ver a REGRA DE SEGURANÇA no Plano
    private static Object entrada;
    private static Method injetar;
    private static DataOutputStream para;
    private static final Object TRAVA = new Object();
    private static volatile int vez;
    private static Thread tocando;

    public static void main(String[] a) throws Exception {
        byte[] senha = new BufferedReader(new InputStreamReader(System.in)).readLine().trim().getBytes("US-ASCII");
        if (senha.length < 32) return;
        String apk = System.getenv("CLASSPATH");
        preparar();
        try (ServerSocket s = new ServerSocket(0, 2, InetAddress.getByName("127.0.0.1"))) {
            s.setSoTimeout(30000);
            System.out.println("porta " + s.getLocalPort());
            System.out.flush();
            for (; ; ) {
                try (Socket c = s.accept()) {
                    c.setSoTimeout(3000);
                    c.setTcpNoDelay(true);
                    DataInputStream de = new DataInputStream(c.getInputStream());
                    byte[] veio = new byte[senha.length];
                    de.readFully(veio);
                    if (!MessageDigest.isEqual(veio, senha)) continue;
                    c.setSoTimeout(0);
                    para = new DataOutputStream(c.getOutputStream());
                    para.writeInt(VERSAO);
                    if (atender(c, de)) System.exit(0);
                } catch (SocketTimeoutException nada) {
                } catch (IOException foiEmbora) { }
                parar();
                if (apk != null && !new File(apk).exists() && !instalado()) System.exit(0);       // atualizar muda o caminho: só sai se foi apagado
            }
        }
    }

    private static boolean instalado() {
        try (InputStream e = new ProcessBuilder("/system/bin/pm", "path", "br.valkeyluz").start().getInputStream()) { return e.read() >= 0; }
        catch (IOException x) { return true; }
    }

    private static void preparar() throws Exception {
        Class<?> k;
        try { k = Class.forName("android.hardware.input.InputManagerGlobal"); }         // Android 14 em diante
        catch (ClassNotFoundException antigo) { k = Class.forName("android.hardware.input.InputManager"); }
        entrada = k.getMethod("getInstance").invoke(null);
        injetar = k.getMethod("injectInputEvent", InputEvent.class, int.class);
        try (RandomAccessFile r = new RandomAccessFile("/data/local/tmp/valkey_dedos", "rw")) { apertados = r.getChannel().map(FileChannel.MapMode.READ_WRITE, 0, TAMANHO); }
        catch (IOException semArquivo) { }
        int antes = apertados.getInt(0), depois = apertados.getInt(4);
        if ((antes | depois) != 0) { if (!levantar(depois) && !levantar(antes)) { cancelar(depois); cancelar(antes); } }
        anotar(0, 0);
    }

    // ---------- dedos esquecidos ----------
    // Se a Mao é morta no meio da música (Wi-Fi caiu, bloqueador da Samsung), o Android segue achando que os dedos dela
    // estão na tela e recusa todo toque novo até reiniciar. Este pedaço de memória fica num arquivo e sobrevive à morte.
    static final String RECUSOU = "o Android recusou o toque";
    private static final int TAMANHO = 8 + DEDOS * 8;            // dedos antes, dedos depois e o lugar de cada um
    private static ByteBuffer apertados = ByteBuffer.allocate(TAMANHO);
    private static void anotar(int antes, int depois) { apertados.putInt(0, antes); apertados.putInt(4, depois); }
    private static int conjunto(List<Integer> dedos) { int c = 0; for (int d : dedos) c |= 1 << d; return c; }

    /** Levanta os dedos um por um, como gente. Só cancelar não serve: o Android esquece os dedos, mas o piano mobile do jogo deixa a tecla presa. */
    private static boolean levantar(long desceu, List<Integer> dedos, float[][] onde) {
        for (int i = dedos.size() - 1; i >= 0; i--) {
            if (!injeta(evento(desceu, SystemClock.uptimeMillis(), i == 0 ? MotionEvent.ACTION_UP : MotionEvent.ACTION_POINTER_UP | i << 8, dedos, onde))) return false;
            int antes = conjunto(dedos);
            dedos.remove(i);
            anotar(antes, conjunto(dedos));
        }
        return true;
    }
    /** Os dedos que a Mao anterior deixou na tela, nos lugares que ela anotou. */
    private static boolean levantar(int c) {
        List<Integer> dedos = new ArrayList<>();
        float[][] onde = new float[DEDOS][2];
        for (int d = 0; d < DEDOS; d++) {
            if ((c >> d & 1) != 0) dedos.add(d);
            onde[d][0] = apertados.getFloat(8 + d * 8);
            onde[d][1] = apertados.getFloat(12 + d * 8);
        }
        try { return !dedos.isEmpty() && levantar(SystemClock.uptimeMillis(), dedos, onde); }
        catch (RuntimeException e) { return false; }
    }

    /** O Android só aceita o cancelamento com exatamente os dedos que ele acha que estão na tela. */
    private static boolean cancelar(int c) {
        List<Integer> dedos = new ArrayList<>();
        for (int d = 0; d < DEDOS; d++) if ((c >> d & 1) != 0) dedos.add(d);
        long t = SystemClock.uptimeMillis();
        try { return !dedos.isEmpty() && injeta(evento(t, t, MotionEvent.ACTION_CANCEL, dedos, new float[DEDOS][2])); }
        catch (RuntimeException e) { return false; }
    }
    /** Sem anotação que sirva: tenta todos os conjuntos de dedos. */
    private static boolean desgrudar() {
        for (int c = 1; c < 1 << DEDOS; c++) if (cancelar(c)) return true;
        return false;
    }

    private static boolean atender(Socket c, DataInputStream de) throws IOException {
        Thread foco = new Thread(() -> vigiarFoco(c));
        foco.setDaemon(true);
        foco.start();
        for (; ; ) {
            byte o = de.readByte();
            if (o == GESTO) {
                int id = de.readInt(), n = de.readInt();
                long zero = de.readLong();
                float[][] t = new float[n][6];
                for (float[] x : t) for (int i = 0; i < 6; i++) x[i] = de.readFloat();
                parar();
                final int v = ++vez;
                tocando = new Thread(() -> gesto(v, id, zero, t));
                tocando.setPriority(Thread.MAX_PRIORITY);
                tocando.start();
            } else if (o == SOLTAR) parar();
            else if (o == FOTO) { int id = de.readInt(); new Thread(() -> foto(id)).start(); }
            else if (o == QUADROS) { int id = de.readInt(); String app = de.readUTF(); new Thread(() -> { float q = quadros(app); responder(s -> { s.writeByte(QUADROS); s.writeInt(id); s.writeFloat(q); }); }).start(); }
            else if (o == OLHAR) { int id = de.readInt(), ms = de.readInt(); int eu = ++olhando; new Thread(() -> olhar(id, ms, eu)).start(); }
            else if (o == CASA) { tecla(KeyEvent.KEYCODE_HOME); }
            else if (o == SAIR) { parar(); return true; }        // sair com um dedo na tela o deixaria preso
        }
    }

    // ---------- encostar ----------
    private static void parar() {
        vez++;
        Thread t = tocando;
        if (t == null) return;
        LockSupport.unpark(t);
        try { t.join(500); } catch (InterruptedException e) { }
        tocando = null;
    }

    private static boolean injeta(InputEvent e) {
        try { return (Boolean) injetar.invoke(entrada, e, 0); }
        catch (java.lang.reflect.InvocationTargetException x) { throw new IllegalStateException(String.valueOf(x.getCause())); }
        catch (IllegalAccessException x) { throw new IllegalStateException(x.toString()); }
    }
    private static void tecla(int k) {
        long t = SystemClock.uptimeMillis();
        try { for (int acao = 0; acao < 2; acao++) injeta(new KeyEvent(t, t, acao, k, 0, 0, -1, 0, 0, InputDevice.SOURCE_KEYBOARD)); }
        catch (IllegalStateException e) { erro(e.getMessage()); }
    }

    /** `t`: {x, y, x final, y final, início, fim} de cada dedo, em ms a partir de `zero`. */
    private static void gesto(int v, int id, long zero, float[][] t) { synchronized (DEDO) { umGesto(v, id, zero, t); } }       // nunca dois ao mesmo tempo
    private static final Object DEDO = new Object();
    private static void umGesto(int v, int id, long zero, float[][] t) {
        List<float[]> fila = new ArrayList<>();          // {quando, 0 = soltar, 1 = mover, 2 = encostar, dedo}
        int n = Math.min(DEDOS, t.length);
        for (int i = 0; i < n; i++) {
            fila.add(new float[]{t[i][4], 2, i});
            fila.add(new float[]{t[i][5], 0, i});
            if (t[i][0] != t[i][2] || t[i][1] != t[i][3]) for (float q = t[i][4] + 8; q < t[i][5]; q += 8) fila.add(new float[]{q, 1, i});
        }
        fila.sort((a, b) -> a[0] != b[0] ? Float.compare(a[0], b[0]) : Float.compare(a[1], b[1]));
        List<Integer> dedos = new ArrayList<>();
        float[][] onde = new float[n][2];
        long desceu = 0;
        boolean inteiro = true;
        try {
            for (float[] q : fila) {
                for (long falta; (falta = zero + (long) q[0] - SystemClock.uptimeMillis()) > 0 && v == vez; ) LockSupport.parkNanos(falta * 1000000);
                if (v != vez) { inteiro = false; break; }
                int d = (int) q[2];
                float parte = t[d][5] > t[d][4] ? Math.min(1, (q[0] - t[d][4]) / (t[d][5] - t[d][4])) : 0;
                onde[d][0] = t[d][0] + (t[d][2] - t[d][0]) * parte;
                onde[d][1] = t[d][1] + (t[d][3] - t[d][1]) * parte;
                long agora = SystemClock.uptimeMillis();
                if (q[1] == 2) {
                    if (dedos.isEmpty()) desceu = agora;
                    int antes = conjunto(dedos);
                    dedos.add(d);
                    apertados.putFloat(8 + d * 8, onde[d][0]);
                    apertados.putFloat(12 + d * 8, onde[d][1]);
                    anotar(antes, conjunto(dedos));
                    boolean foi = injeta(evento(desceu, agora, dedos.size() == 1 ? MotionEvent.ACTION_DOWN : MotionEvent.ACTION_POINTER_DOWN | dedos.size() - 1 << 8, dedos, onde));
                    if (!foi && dedos.size() == 1 && desgrudar()) {        // o Android recusou o primeiro dedo: havia dedos esquecidos na tela
                        desceu = SystemClock.uptimeMillis();
                        foi = injeta(evento(desceu, desceu, MotionEvent.ACTION_DOWN, dedos, onde));
                    }
                    if (!foi && dedos.size() == 1) {
                        erro(RECUSOU);
                        anotar(0, 0);
                        dedos.clear();
                        inteiro = false;
                        break;
                    }
                } else if (q[1] == 1) injeta(evento(desceu, agora, MotionEvent.ACTION_MOVE, dedos, onde));
                else {
                    int i = dedos.indexOf(d);
                    injeta(evento(desceu, agora, dedos.size() == 1 ? MotionEvent.ACTION_UP : MotionEvent.ACTION_POINTER_UP | i << 8, dedos, onde));
                    int antes = conjunto(dedos);
                    dedos.remove(i);
                    anotar(antes, conjunto(dedos));
                }
            }
            if (!dedos.isEmpty() && !levantar(desceu, dedos, onde)) injeta(evento(desceu, SystemClock.uptimeMillis(), MotionEvent.ACTION_CANCEL, dedos, onde));
            anotar(0, 0);
        } catch (RuntimeException e) { erro(String.valueOf(e.getMessage())); inteiro = false; }
        final boolean ok = inteiro;
        responder(s -> { s.writeByte(GESTO); s.writeInt(id); s.writeBoolean(ok); });
    }
    private static MotionEvent evento(long desceu, long agora, int acao, List<Integer> dedos, float[][] onde) {
        int n = dedos.size();
        MotionEvent.PointerProperties[] p = new MotionEvent.PointerProperties[n];
        MotionEvent.PointerCoords[] c = new MotionEvent.PointerCoords[n];
        for (int i = 0; i < n; i++) {
            p[i] = new MotionEvent.PointerProperties();
            p[i].id = dedos.get(i);
            p[i].toolType = MotionEvent.TOOL_TYPE_FINGER;
            c[i] = new MotionEvent.PointerCoords();
            c[i].x = onde[p[i].id][0];
            c[i].y = onde[p[i].id][1];
            c[i].pressure = c[i].size = 1;
        }
        // aparelho 0: a barrinha usa isso para saber que não foi a pessoa que encostou
        return MotionEvent.obtain(desceu, agora, acao, n, p, c, 0, 0, 1, 1, 0, 0, InputDevice.SOURCE_TOUCHSCREEN,
                acao == MotionEvent.ACTION_CANCEL && android.os.Build.VERSION.SDK_INT >= 33 ? 0x20 : 0);       // FLAG_CANCELED: o Android novo exige
    }

    // ---------- fotografar: vai direto para o app, sem passar por arquivo ----------
    private static void foto(int id) {
        byte[] b = new byte[0];
        try {
            Process p = new ProcessBuilder("/system/bin/screencap").redirectErrorStream(false).start();
            ByteArrayOutputStream s = new ByteArrayOutputStream(12 << 20);
            byte[] q = new byte[1 << 16];
            try (InputStream e = p.getInputStream()) { for (int n; (n = e.read(q)) > 0; ) s.write(q, 0, n); }
            p.waitFor();
            b = s.toByteArray();
        } catch (IOException | InterruptedException | OutOfMemoryError e) { erro("foto: " + e); }
        int w = 0, h = 0;
        if (b.length > 16) { ByteBuffer c = ByteBuffer.wrap(b).order(ByteOrder.LITTLE_ENDIAN); w = c.getInt(); h = c.getInt(); }
        long pontos = (long) w * h * 4;
        if (pontos <= 0 || pontos > b.length || b.length - pontos > 64) w = h = 0;
        final int lw = w, lh = h, n = w * h * 4;
        final byte[] f = b;
        responder(s -> { s.writeByte(FOTO); s.writeInt(id); s.writeInt(lw); s.writeInt(lh); s.write(f, f.length - n, n); });
    }

    // ---------- o jogo perguntou Mobile ou Desktop? ----------
    private static volatile int olhando;

    /** Olha a tela várias vezes por segundo, até a pergunta aparecer ou o tempo acabar. A foto não sai daqui. */
    private static void olhar(int id, int ms, int eu) {
        long fim = SystemClock.uptimeMillis() + ms;
        float[] r = null;
        try {
            do {
                r = rapida();
                if (r != null || SystemClock.uptimeMillis() >= fim) break;
                Thread.sleep(250);
            } while (eu == olhando);
        } catch (InterruptedException e) { }
        final float[] f = r;
        responder(s -> { s.writeByte(OLHAR); s.writeInt(id); s.writeBoolean(f != null); if (f != null) for (float q : f) s.writeFloat(q); });
    }

    private static boolean semRapida;
    /** O screencap abre um programa a cada foto e leva quase 1 segundo num celular fraco; no Android 14 em diante dá para pedir direto, em 50 ms. */
    private static float[] rapida() {
        if (!semRapida && android.os.Build.VERSION.SDK_INT >= 34) try {
            Object janelas = Class.forName("android.view.IWindowManager$Stub").getMethod("asInterface", android.os.IBinder.class)
                    .invoke(null, Class.forName("android.os.ServiceManager").getMethod("getService", String.class).invoke(null, "window"));
            Class<?> sc = Class.forName("android.window.ScreenCapture");
            Object b = Class.forName("android.window.ScreenCapture$CaptureArgs$Builder").getConstructor().newInstance();
            b.getClass().getMethod("setFrameScale", float.class).invoke(b, .5f);
            Object pedido = b.getClass().getMethod("build").invoke(b), ouve = sc.getMethod("createSyncCaptureListener").invoke(null);
            janelas.getClass().getMethod("captureDisplay", int.class, Class.forName("android.window.ScreenCapture$CaptureArgs"), Class.forName("android.window.ScreenCapture$ScreenCaptureListener"))
                    .invoke(janelas, 0, pedido, ouve);
            Object veio = ouve.getClass().getMethod("getBuffer").invoke(ouve);
            if (veio == null) throw new IllegalStateException("vazia");
            android.graphics.Bitmap g = (android.graphics.Bitmap) veio.getClass().getMethod("asBitmap").invoke(veio), c = g.copy(android.graphics.Bitmap.Config.ARGB_8888, false);
            int w = c.getWidth(), h = c.getHeight();
            int[] px = new int[w * h];
            c.getPixels(px, 0, w, 0, 0, w, h);
            c.recycle();
            g.recycle();
            ((android.hardware.HardwareBuffer) veio.getClass().getMethod("getHardwareBuffer").invoke(veio)).close();
            float[] r = Pergunta.achar(px, w, h);
            if (r != null) for (int i = 0; i < r.length; i++) r[i] *= 2;
            return r;
        } catch (Exception | LinkageError e) { semRapida = true; erro("foto rapida: " + e); }
        try {
            Process p = new ProcessBuilder("/system/bin/screencap").start();
            DataInputStream e = new DataInputStream(new java.io.BufferedInputStream(p.getInputStream(), 1 << 16));
            ByteArrayOutputStream s = new ByteArrayOutputStream(12 << 20);
            byte[] q = new byte[1 << 16];
            for (int n; (n = e.read(q)) > 0; ) s.write(q, 0, n);
            byte[] b = s.toByteArray();
            ByteBuffer c = ByteBuffer.wrap(b).order(ByteOrder.LITTLE_ENDIAN);
            int w = c.getInt(), h = c.getInt(), n = w * h, de = b.length - n * 4;
            if (n <= 0 || de < 8 || de > 64) return null;
            int[] px = new int[n];
            for (int i = 0; i < n; i++, de += 4) px[i] = (b[de] & 255) << 16 | (b[de + 1] & 255) << 8 | b[de + 2] & 255;
            return Pergunta.achar(px, w, h);
        } catch (IOException | RuntimeException | OutOfMemoryError e) { return null; }
    }

    // ---------- o jogo está lento? ----------
    /** Quantos quadros por segundo o app está desenhando, medido em 1 segundo; 0: não deu para saber. */
    static float quadros(String app) {
        try {
            long de = System.nanoTime();
            Thread.sleep(1000);
            String tela = telaDoJogo;
            if (tela != null && tela.contains(app)) { float q = quadros(tela, de); if (q > 0) return q; }     // procurar a tela na lista custa tanto quanto medir
            Matcher m = Pattern.compile("SurfaceView[^\\n]*?" + Pattern.quote(app) + "[^\\n]*?#\\d+").matcher(dump("--list"));
            float melhor = 0;
            for (int i = 0; i < 6 && m.find(); i++) {
                float q = quadros(m.group(), de);
                if (q > melhor) { melhor = q; telaDoJogo = m.group(); }
            }
            return melhor;
        } catch (IOException | InterruptedException | RuntimeException e) { erro("quadros: " + e); return 0; }
    }
    private static volatile String telaDoJogo;
    private static float quadros(String tela, long de) throws IOException {
        long primeiro = 0, ultimo = 0;
        int n = 0;
        for (String l : dump("--latency", tela).split("\n")) {
            String[] c = l.trim().split("\\s+");
            if (c.length != 3) continue;
            long t = Long.parseLong(c[1]);
            if (t < de || t == Long.MAX_VALUE || t <= ultimo) continue;
            if (n++ == 0) primeiro = t;
            ultimo = t;
        }
        return n > 3 ? (n - 1) * 1e9f / (ultimo - primeiro) : 0;
    }
    private static String dump(String... o) throws IOException {
        List<String> c = new ArrayList<>(java.util.Arrays.asList("/system/bin/dumpsys", "SurfaceFlinger"));
        c.addAll(java.util.Arrays.asList(o));
        ByteArrayOutputStream s = new ByteArrayOutputStream();
        byte[] q = new byte[1 << 14];
        try (InputStream e = new ProcessBuilder(c).start().getInputStream()) { for (int n; (n = e.read(q)) > 0; ) s.write(q, 0, n); }
        return s.toString("UTF-8");
    }

    // ---------- quem está na frente ----------
    private static void vigiarFoco(Socket c) {
        String antes = "";
        Object servico = null;
        Method qual = null;
        try {
            servico = Class.forName("android.app.ActivityTaskManager").getMethod("getService").invoke(null);
            try { qual = servico.getClass().getMethod("getFocusedRootTaskInfo"); }
            catch (NoSuchMethodException android11) { qual = servico.getClass().getMethod("getFocusedStackInfo"); }
        } catch (Exception e) { erro("foco: " + e); }
        while (!c.isClosed() && qual != null) {
            try {
                Object info = qual.invoke(servico);
                Object topo = info == null ? null : info.getClass().getField("topActivity").get(info);
                String p = topo == null ? "" : ((android.content.ComponentName) topo).getPackageName();
                if (!p.isEmpty() && !p.equals(antes)) { antes = p; responder(s -> { s.writeByte(FOCO); s.writeUTF(p); }); }
                Thread.sleep(250);
            } catch (Exception e) { erro("foco: " + e); return; }
        }
    }

    private interface Resposta { void em(DataOutputStream s) throws IOException; }
    private static void responder(Resposta r) {
        synchronized (TRAVA) {
            try {
                ByteArrayOutputStream b = new ByteArrayOutputStream();
                DataOutputStream s = new DataOutputStream(b);
                r.em(s);
                b.writeTo(para);
                para.flush();
            } catch (IOException semApp) { }
        }
    }
    private static void erro(String s) { responder(x -> { x.writeByte(ERRO); x.writeUTF(s.length() > 300 ? s.substring(0, 300) : s); }); }
}
