package br.valkeyluz;

import java.math.BigInteger;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Arrays;

/** Contas na curva 25519: a troca de chaves do TLS (X25519) e o SPAKE2 com que o Android confere o código de 6 números. */
final class Curva {
    private static final BigInteger UM = BigInteger.ONE, DOIS = BigInteger.valueOf(2);
    private static final BigInteger P = DOIS.pow(255).subtract(BigInteger.valueOf(19));
    private static final BigInteger L = DOIS.pow(252).add(new BigInteger("27742317777372353535851937790883648493"));
    private static final BigInteger D = BigInteger.valueOf(-121665).multiply(BigInteger.valueOf(121666).modInverse(P)).mod(P);
    private static final BigInteger RAIZ = DOIS.modPow(P.subtract(UM).shiftRight(2), P);      // raiz de -1
    static final SecureRandom SORTE = new SecureRandom();

    static byte[] sortear(int n) { byte[] b = new byte[n]; SORTE.nextBytes(b); return b; }

    private static BigInteger ler(byte[] b) {        // número com o byte menor primeiro
        byte[] r = new byte[b.length];
        for (int i = 0; i < b.length; i++) r[i] = b[b.length - 1 - i];
        return new BigInteger(1, r);
    }
    static byte[] gravar(BigInteger n, int tam) {
        byte[] b = n.toByteArray(), r = new byte[tam];
        for (int i = 0; i < tam && i < b.length; i++) r[i] = b[b.length - 1 - i];
        return r;
    }

    // ---------- X25519 ----------
    static byte[] x25519(byte[] segredo, byte[] u) {
        byte[] k = segredo.clone(), v = u.clone();
        k[0] &= (byte) 248; k[31] &= 127; k[31] |= 64; v[31] &= 127;
        BigInteger s = ler(k), x1 = ler(v).mod(P), x2 = UM, z2 = BigInteger.ZERO, x3 = x1, z3 = UM, a24 = BigInteger.valueOf(121665);
        boolean troca = false;
        for (int t = 254; t >= 0; t--) {
            boolean bit = s.testBit(t);
            if (troca != bit) { BigInteger w = x2; x2 = x3; x3 = w; w = z2; z2 = z3; z3 = w; }
            troca = bit;
            BigInteger a = x2.add(z2).mod(P), aa = a.multiply(a).mod(P), b = x2.subtract(z2).mod(P), bb = b.multiply(b).mod(P), e = aa.subtract(bb).mod(P);
            BigInteger da = x3.subtract(z3).multiply(a).mod(P), cb = x3.add(z3).multiply(b).mod(P);
            x3 = da.add(cb).modPow(DOIS, P);
            z3 = x1.multiply(da.subtract(cb).modPow(DOIS, P)).mod(P);
            x2 = aa.multiply(bb).mod(P);
            z2 = e.multiply(aa.add(a24.multiply(e))).mod(P);
        }
        if (troca) { x2 = x3; z2 = z3; }
        return gravar(x2.multiply(z2.modInverse(P)).mod(P), 32);
    }
    static byte[] publica(byte[] segredo) { byte[] nove = new byte[32]; nove[0] = 9; return x25519(segredo, nove); }

    // ---------- pontos {X, Y, Z, T} ----------
    private static BigInteger[] somar(BigInteger[] p, BigInteger[] q) {
        BigInteger a = p[1].subtract(p[0]).multiply(q[1].subtract(q[0])).mod(P), b = p[1].add(p[0]).multiply(q[1].add(q[0])).mod(P);
        BigInteger c = p[3].multiply(DOIS).multiply(D).mod(P).multiply(q[3]).mod(P), d = p[2].multiply(DOIS).multiply(q[2]).mod(P);
        BigInteger e = b.subtract(a), f = d.subtract(c), g = d.add(c), h = b.add(a);
        return new BigInteger[]{e.multiply(f).mod(P), g.multiply(h).mod(P), f.multiply(g).mod(P), e.multiply(h).mod(P)};
    }
    private static BigInteger[] vezes(BigInteger[] p, BigInteger k) {
        BigInteger[] r = {BigInteger.ZERO, UM, UM, BigInteger.ZERO};
        for (int i = k.bitLength() - 1; i >= 0; i--) { r = somar(r, r); if (k.testBit(i)) r = somar(r, p); }
        return r;
    }
    private static BigInteger[] negar(BigInteger[] p) { return new BigInteger[]{P.subtract(p[0]).mod(P), p[1], p[2], P.subtract(p[3]).mod(P)}; }
    private static byte[] empacotar(BigInteger[] p) {
        BigInteger zi = p[2].modInverse(P), x = p[0].multiply(zi).mod(P), y = p[1].multiply(zi).mod(P);
        byte[] b = gravar(y, 32);
        if (x.testBit(0)) b[31] |= (byte) 128;
        return b;
    }
    /** null se não for um ponto da curva. */
    static BigInteger[] abrir(byte[] s) {
        byte[] b = s.clone();
        boolean impar = (b[31] & 128) != 0;
        b[31] &= 127;
        BigInteger y = ler(b);
        if (y.compareTo(P) >= 0) return null;
        BigInteger y2 = y.multiply(y).mod(P), xx = y2.subtract(UM).multiply(D.multiply(y2).add(UM).modInverse(P)).mod(P);
        BigInteger x = xx.modPow(P.add(BigInteger.valueOf(3)).shiftRight(3), P);
        if (x.multiply(x).subtract(xx).mod(P).signum() != 0) x = x.multiply(RAIZ).mod(P);
        if (x.multiply(x).subtract(xx).mod(P).signum() != 0) return null;
        if (x.testBit(0) != impar) x = P.subtract(x);
        return new BigInteger[]{x, y, UM, x.multiply(y).mod(P)};
    }
    /** Os pontos M e N são sorteados a partir de um texto fixo, igual ao BoringSSL. */
    static BigInteger[] semente(String s) throws Exception {
        MessageDigest h = MessageDigest.getInstance("SHA-256");
        byte[] v = h.digest(s.getBytes("US-ASCII"));
        BigInteger[] p;
        while ((p = abrir(v)) == null) v = h.digest(v);
        return p;
    }

    /** Lado do cliente (alice) do SPAKE2. */
    static final class Spake {
        private final BigInteger segredo, senha;
        private final byte[] resumo;
        final byte[] mensagem;

        Spake(byte[] codigo) throws Exception {
            segredo = ler(sortear(64)).mod(L).shiftLeft(3);
            resumo = MessageDigest.getInstance("SHA-512").digest(codigo);
            BigInteger w = ler(resumo).mod(L);
            for (int i = 0; i < 3; i++) if (w.testBit(i)) w = w.add(L.shiftLeft(i));        // o BoringSSL deixa os 3 bits de baixo em zero
            senha = w;
            byte[] base = gravar(BigInteger.valueOf(4).multiply(BigInteger.valueOf(5).modInverse(P)).mod(P), 32);
            mensagem = empacotar(somar(vezes(abrir(base), segredo), vezes(semente("edwards25519 point generation seed (M)"), senha)));
        }
        byte[] chave(byte[] dele, String eu, String ele) throws Exception {
            BigInteger[] q = abrir(dele);
            if (q == null) throw new java.io.IOException("ponto invalido");
            byte[] comum = empacotar(vezes(somar(q, negar(vezes(semente("edwards25519 point generation seed (N)"), senha))), segredo));
            MessageDigest h = MessageDigest.getInstance("SHA-512");
            for (byte[] b : new byte[][]{eu.getBytes("US-ASCII"), ele.getBytes("US-ASCII"), mensagem, dele, comum, resumo}) {
                h.update(gravar(BigInteger.valueOf(b.length), 8));
                h.update(b);
            }
            return h.digest();
        }
    }

    static String conferir() throws Exception {      // só para teste no PC
        return hex(empacotar(semente("edwards25519 point generation seed (M)"))) + " " + hex(empacotar(semente("edwards25519 point generation seed (N)")));
    }
    private static String hex(byte[] b) { StringBuilder s = new StringBuilder(); for (byte x : b) s.append(String.format("%02x", x)); return s.toString(); }
}
