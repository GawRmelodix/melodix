package br.valkeyluz;

import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.math.BigInteger;
import java.security.MessageDigest;
import java.util.Arrays;

import javax.crypto.Cipher;
import javax.crypto.Mac;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

/** O mínimo de TLS 1.3 para falar com o adbd do próprio celular. O pareamento precisa do "exporter" do TLS, que o Android só abre para apps
 *  no 15; assim funciona do 11 em diante. Quem prova quem é quem é o código de 6 números, não o certificado: por isso ele não é conferido aqui. */
final class Tls {
    private final DataInputStream de;
    private final OutputStream para;
    private final MessageDigest conversa = sha();
    private byte[] chaveMinha, ivMeu, chaveDele, ivDele, exportador;
    private long meus, deles;
    private byte[] sobra = new byte[0];       // pedaço de mensagem do aperto de mão ainda não lido
    private byte[] dados = new byte[0];
    private int lido;

    private static MessageDigest sha() { try { return MessageDigest.getInstance("SHA-256"); } catch (Exception e) { throw new IllegalStateException(e); } }
    private byte[] resumo() throws IOException { try { return ((MessageDigest) conversa.clone()).digest(); } catch (CloneNotSupportedException e) { throw new IOException(e); } }

    static byte[] hmac(byte[] chave, byte[]... partes) throws Exception {
        Mac m = Mac.getInstance("HmacSHA256");
        m.init(new SecretKeySpec(chave.length == 0 ? new byte[32] : chave, "HmacSHA256"));
        for (byte[] p : partes) m.update(p);
        return m.doFinal();
    }
    static byte[] expandir(byte[] chave, byte[] info, int n) throws Exception {
        byte[] t = new byte[0], r = new byte[n];
        for (int i = 1, p = 0; p < n; i++) { t = hmac(chave, t, info, new byte[]{(byte) i}); int k = Math.min(32, n - p); System.arraycopy(t, 0, r, p, k); p += k; }
        return r;
    }
    private static byte[] rotulo(byte[] chave, String nome, byte[] contexto, int n) throws Exception {
        byte[] r = ("tls13 " + nome).getBytes("ISO-8859-1");
        return expandir(chave, junta(new byte[]{(byte) (n >> 8), (byte) n, (byte) r.length}, r, new byte[]{(byte) contexto.length}, contexto), n);
    }
    static byte[] junta(byte[]... ps) {
        int n = 0;
        for (byte[] p : ps) n += p.length;
        byte[] r = new byte[n];
        n = 0;
        for (byte[] p : ps) { System.arraycopy(p, 0, r, n, p.length); n += p.length; }
        return r;
    }
    private static byte[] com(int bytes, byte[]... ps) {       // conteúdo com o tamanho na frente
        byte[] c = junta(ps), t = new byte[bytes];
        for (int i = 0; i < bytes; i++) t[i] = (byte) (c.length >> 8 * (bytes - 1 - i));
        return junta(t, c);
    }
    private static byte[] b(int... v) { byte[] r = new byte[v.length]; for (int i = 0; i < r.length; i++) r[i] = (byte) v[i]; return r; }

    Tls(InputStream e, OutputStream s, Identidade id) throws Exception {
        de = new DataInputStream(e);
        para = s;
        byte[] segredo = Curva.sortear(32);
        byte[] ext = junta(b(0, 43), com(2, com(1, b(3, 4))), b(0, 10), com(2, com(2, b(0, 0x1d))), b(0, 13), com(2, com(2, b(8, 4, 8, 5, 8, 6, 4, 3, 4, 1))),
                b(0, 51), com(2, com(2, b(0, 0x1d), com(2, Curva.publica(segredo)))));
        byte[] ola = junta(b(1), com(3, b(3, 3), Curva.sortear(32), com(1), com(2, b(0x13, 1)), com(1, b(0)), com(2, ext)));
        registro(22, ola);
        conversa.update(ola);

        byte[] sh = mensagem(2);
        int p = 4 + 2 + 32;
        p += 1 + (sh[p] & 255);
        if (sh[p] != 0x13 || sh[p + 1] != 1) throw new IOException("cifra nao combinada");
        p += 3 + 2;
        byte[] dele = null;
        while (p + 4 <= sh.length) {
            int tipo = u16(sh, p), n = u16(sh, p + 2);
            if (tipo == 51 && n == 36) dele = Arrays.copyOfRange(sh, p + 8, p + 40);
            p += 4 + n;
        }
        if (dele == null) throw new IOException("sem chave do outro lado");
        byte[] vazio = sha().digest(), zero = new byte[32];
        byte[] cedo = hmac(zero, zero), mao = hmac(rotulo(cedo, "derived", vazio, 32), Curva.x25519(segredo, dele));
        byte[] t = resumo(), meu = rotulo(mao, "c hs traffic", t, 32), seu = rotulo(mao, "s hs traffic", t, 32);
        chaveDele = rotulo(seu, "key", new byte[0], 16); ivDele = rotulo(seu, "iv", new byte[0], 12);

        boolean pediu = false;
        for (; ; ) {
            byte[] antes = resumo(), m = mensagem(0);
            if (m[0] == 13) pediu = true;
            if (m[0] != 20) continue;
            if (!Arrays.equals(Arrays.copyOfRange(m, 4, 36), hmac(rotulo(seu, "finished", new byte[0], 32), antes))) throw new IOException("aperto de mao nao confere");
            break;
        }
        byte[] mestre = hmac(rotulo(mao, "derived", vazio, 32), zero), fim = resumo();
        exportador = rotulo(mestre, "exp master", fim, 32);
        chaveMinha = rotulo(meu, "key", new byte[0], 16); ivMeu = rotulo(meu, "iv", new byte[0], 12);
        if (pediu) {
            manda(junta(b(11), com(3, com(1), com(3, com(3, id.certificado), com(2)))));
            byte[] texto = new byte[64];
            Arrays.fill(texto, (byte) 32);
            manda(junta(b(15), com(3, b(8, 4), com(2, id.assinarPss(junta(texto, "TLS 1.3, client CertificateVerify\0".getBytes("US-ASCII"), resumo()))))));
        }
        manda(junta(b(20), com(3, hmac(rotulo(meu, "finished", new byte[0], 32), resumo()))));
        byte[] c = rotulo(mestre, "c ap traffic", fim, 32), d = rotulo(mestre, "s ap traffic", fim, 32);
        chaveMinha = rotulo(c, "key", new byte[0], 16); ivMeu = rotulo(c, "iv", new byte[0], 12);
        chaveDele = rotulo(d, "key", new byte[0], 16); ivDele = rotulo(d, "iv", new byte[0], 12);
        meus = deles = 0;
    }

    byte[] exportar(String nome, int n) throws Exception {
        byte[] vazio = sha().digest();
        return rotulo(rotulo(exportador, nome, vazio, 32), "exporter", vazio, n);
    }

    private static int u16(byte[] v, int p) { return (v[p] & 255) << 8 | v[p + 1] & 255; }
    private void manda(byte[] m) throws Exception { registro(22, m); conversa.update(m); }

    /** Próxima mensagem do aperto de mão. */
    private byte[] mensagem(int tipo) throws Exception {
        for (; ; ) {
            if (sobra.length >= 4) {
                int n = 4 + ((sobra[1] & 255) << 16 | u16(sobra, 2));
                if (sobra.length >= n) {
                    byte[] m = Arrays.copyOf(sobra, n);
                    sobra = Arrays.copyOfRange(sobra, n, sobra.length);
                    if (tipo != 0 && m[0] != tipo) throw new IOException("mensagem inesperada " + m[0]);
                    conversa.update(m);
                    return m;
                }
            }
            int[] t = {0};
            byte[] r = receber(t);
            if (t[0] != 22) throw new IOException("registro inesperado " + t[0]);
            sobra = junta(sobra, r);
        }
    }

    private static byte[] vez(byte[] iv, long n) {
        byte[] r = iv.clone();
        for (int i = 0; i < 8; i++) r[11 - i] ^= (byte) (n >> 8 * i);
        return r;
    }
    private void registro(int tipo, byte[] c) throws Exception { synchronized (para) {
        if (chaveMinha == null) { para.write(junta(b(tipo, 3, 1), com(2, c))); para.flush(); return; }
        int n = c.length + 17;
        byte[] cab = b(23, 3, 3, n >> 8, n);
        Cipher x = Cipher.getInstance("AES/GCM/NoPadding");
        x.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(chaveMinha, "AES"), new GCMParameterSpec(128, vez(ivMeu, meus++)));
        x.updateAAD(cab);
        para.write(junta(cab, x.doFinal(junta(c, b(tipo)))));
        para.flush();
    } }
    private byte[] receber(int[] tipo) throws Exception {
        for (; ; ) {
            byte[] cab = new byte[5];
            de.readFully(cab);
            byte[] c = new byte[u16(cab, 3)];
            de.readFully(c);
            if (cab[0] == 20) continue;
            if (cab[0] == 23 && chaveDele != null) {
                Cipher x = Cipher.getInstance("AES/GCM/NoPadding");
                x.init(Cipher.DECRYPT_MODE, new SecretKeySpec(chaveDele, "AES"), new GCMParameterSpec(128, vez(ivDele, deles++)));
                x.updateAAD(cab);
                c = x.doFinal(c);
                int n = c.length - 1;
                while (n > 0 && c[n] == 0) n--;
                cab[0] = c[n];
                c = Arrays.copyOf(c, n);
            }
            if (cab[0] == 21) throw new IOException("alerta do TLS " + (c.length > 1 ? c[1] & 255 : -1));
            tipo[0] = cab[0];
            return c;
        }
    }

    void escrever(byte[] c) throws IOException {
        try { for (int p = 0; p < c.length; p += 16000) registro(23, Arrays.copyOfRange(c, p, Math.min(c.length, p + 16000))); }
        catch (IOException e) { throw e; } catch (Exception e) { throw new IOException(e); }
    }
    byte[] ler(int n) throws IOException {
        byte[] r = new byte[n];
        for (int p = 0; p < n; ) {
            if (lido == dados.length) {
                int[] t = {0};
                try { dados = receber(t); } catch (IOException e) { throw e; } catch (Exception e) { throw new IOException(e); }
                lido = 0;
                if (t[0] == 22) { boolean trocou = dados.length > 0 && dados[0] == 24; dados = new byte[0]; if (trocou) throw new IOException("chave trocada"); }
                continue;
            }
            int k = Math.min(n - p, dados.length - lido);
            System.arraycopy(dados, lido, r, p, k);
            p += k; lido += k;
        }
        return r;
    }
}
