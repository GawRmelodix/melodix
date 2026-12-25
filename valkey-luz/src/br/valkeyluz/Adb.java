package br.valkeyluz;

import java.io.Closeable;
import java.io.DataInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Arrays;

import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

/** Conversa com a "Depuração sem fio" do próprio celular: parear uma vez com o código e depois rodar um comando com entrada e saída. */
final class Adb implements Closeable {
    private static final int CNXN = 0x4e584e43, STLS = 0x534c5453, OPEN = 0x4e45504f, OKAY = 0x59414b4f, CLSE = 0x45534c43, WRTE = 0x45545257;
    private static final int TAMANHO = 256 * 1024;

    static final class CodigoErrado extends IOException { CodigoErrado() { super("codigo errado"); } }
    static final class NaoPareado extends IOException { NaoPareado(Throwable e) { super("nao pareado", e); } }

    private static Socket ligar(String host, int porta) throws IOException {
        Socket s = new Socket();
        s.connect(new InetSocketAddress(host, porta), 5000);
        s.setTcpNoDelay(true);
        s.setSoTimeout(10000);
        return s;
    }

    // ---------- parear ----------
    static void parear(String host, int porta, String codigo, Identidade id) throws Exception {
        try (Socket s = ligar(host, porta)) {
            Tls t = new Tls(s.getInputStream(), s.getOutputStream(), id);
            Curva.Spake k = new Curva.Spake(Tls.junta(codigo.getBytes("US-ASCII"), t.exportar("adb-label\0", 64)));
            pacote(t, 0, k.mensagem);
            byte[] comum = k.chave(pacote(t, 0), "adb pair client\0", "adb pair server\0");
            byte[] chave = Tls.expandir(Tls.hmac(new byte[0], comum), "adb pairing_auth aes-128-gcm key".getBytes("US-ASCII"), 16);
            byte[] eu = Arrays.copyOf(Tls.junta(new byte[]{0}, id.paraAdb()), 8192);
            pacote(t, 1, cifra(Cipher.ENCRYPT_MODE, chave, eu));
            // com o código errado, o Android desliga aqui ou a resposta não abre
            try { cifra(Cipher.DECRYPT_MODE, chave, pacote(t, 1)); } catch (Exception e) { throw new CodigoErrado(); }
        }
    }
    private static byte[] cifra(int modo, byte[] chave, byte[] c) throws Exception {
        Cipher x = Cipher.getInstance("AES/GCM/NoPadding");
        x.init(modo, new SecretKeySpec(chave, "AES"), new GCMParameterSpec(128, new byte[12]));
        return x.doFinal(c);
    }
    private static void pacote(Tls t, int tipo, byte[] c) throws IOException {
        t.escrever(ByteBuffer.allocate(6 + c.length).put((byte) 1).put((byte) tipo).putInt(c.length).put(c).array());
    }
    private static byte[] pacote(Tls t, int tipo) throws IOException {
        ByteBuffer c = ByteBuffer.wrap(t.ler(6));
        c.get();
        int veio = c.get(), n = c.getInt();
        if (veio != tipo || n <= 0 || n > 16384) throw new IOException("pacote inesperado");
        return t.ler(n);
    }

    // ---------- conectar e rodar ----------
    private final Socket fio;
    private final Tls tls;
    private int meu = 1, dele, livre;           // livre: 1 quando o outro lado já aceitou o último pedaço
    private byte[] chegou = new byte[0];
    private int usado;
    private volatile boolean fechado;

    Adb(String host, int porta, Identidade id) throws Exception {
        fio = ligar(host, porta);
        try {
            DataInputStream e = new DataInputStream(fio.getInputStream());
            byte[] eu = "host::features=cmd\0".getBytes("US-ASCII");
            fio.getOutputStream().write(quadro(CNXN, 0x01000001, TAMANHO, eu));
            byte[] cab = new byte[24];
            e.readFully(cab);
            ByteBuffer c = ByteBuffer.wrap(cab).order(ByteOrder.LITTLE_ENDIAN);
            if (c.getInt() != STLS) throw new IOException("sem TLS");
            fio.getOutputStream().write(quadro(STLS, 0x01000000, 0, new byte[0]));
            tls = new Tls(fio.getInputStream(), fio.getOutputStream(), id);
            int[] a = new int[3];
            try { quadro(a); } catch (java.net.SocketTimeoutException demorou) { throw demorou; } catch (IOException x) { throw new NaoPareado(x); }
            if (a[0] != CNXN) throw new IOException("resposta inesperada");
        } catch (Exception e) { fio.close(); throw e; }
    }

    private static byte[] quadro(int cmd, int a, int b, byte[] c) {
        int soma = 0;
        for (byte x : c) soma += x & 255;
        return ByteBuffer.allocate(24 + c.length).order(ByteOrder.LITTLE_ENDIAN).putInt(cmd).putInt(a).putInt(b).putInt(c.length).putInt(soma).putInt(~cmd).put(c).array();
    }
    private byte[] quadro(int[] a) throws IOException {
        ByteBuffer c = ByteBuffer.wrap(tls.ler(24)).order(ByteOrder.LITTLE_ENDIAN);
        for (int i = 0; i < 3; i++) a[i] = c.getInt();
        int n = c.getInt();
        if (n < 0 || n > 4 << 20) throw new IOException("quadro grande demais");
        return n == 0 ? new byte[0] : tls.ler(n);
    }

    /** Abre um comando. Um por conexão: fechar a conexão encerra o comando. */
    void rodar(String servico) throws IOException {
        tls.escrever(quadro(OPEN, meu, 0, (servico + "\0").getBytes("UTF-8")));
        int[] a = new int[3];
        for (; ; ) {
            quadro(a);
            if (a[0] == OKAY && a[2] == meu) { dele = a[1]; livre = 1; break; }
            if (a[0] == CLSE) throw new IOException("comando recusado");
        }
        fio.setSoTimeout(0);
    }

    private byte[] pedaco() throws IOException {         // null: o comando terminou
        int[] a = new int[3];
        for (; ; ) {
            byte[] c = quadro(a);
            if (a[0] == WRTE) { tls.escrever(quadro(OKAY, meu, dele, new byte[0])); if (c.length > 0) return c; }
            else if (a[0] == OKAY) synchronized (this) { livre = 1; notifyAll(); }
            else if (a[0] == CLSE) return null;
        }
    }

    final InputStream entrada = new InputStream() {      // só uma thread lê
        @Override public int read() throws IOException { byte[] b = new byte[1]; return read(b, 0, 1) < 0 ? -1 : b[0] & 255; }
        @Override public int read(byte[] b, int p, int n) throws IOException {
            if (usado == chegou.length) { if (fechado) return -1; byte[] c = pedaco(); if (c == null) { close(); return -1; } chegou = c; usado = 0; }
            int k = Math.min(n, chegou.length - usado);
            System.arraycopy(chegou, usado, b, p, k);
            usado += k;
            return k;
        }
        @Override public void close() throws IOException { Adb.this.close(); }
    };
    final OutputStream saida = new OutputStream() {
        @Override public void write(int x) throws IOException { write(new byte[]{(byte) x}, 0, 1); }
        @Override public void write(byte[] b, int p, int n) throws IOException {
            synchronized (Adb.this) {
                while (livre == 0 && !fechado) try { Adb.this.wait(2000); } catch (InterruptedException e) { throw new IOException(e); }
                if (fechado) throw new IOException("fechado");
                livre = 0;
            }
            tls.escrever(quadro(WRTE, meu, dele, Arrays.copyOfRange(b, p, p + n)));
        }
    };

    @Override public void close() throws IOException {
        synchronized (this) { fechado = true; notifyAll(); }
        fio.close();
    }
}
