package br.valkeyluz;

import java.math.BigInteger;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.io.File;
import java.security.KeyFactory;
import java.security.KeyPairGenerator;
import java.security.MessageDigest;
import java.security.Signature;
import java.security.interfaces.RSAPrivateCrtKey;
import java.security.spec.PKCS8EncodedKeySpec;
import java.util.Arrays;

/** A chave deste aparelho: criada aqui, guardada só na pasta particular do app, e aceita pelo Android depois do código de 6 números. */
final class Identidade {
    final RSAPrivateCrtKey chave;
    final byte[] certificado;

    Identidade(File onde) throws Exception {
        byte[] der;
        if (onde.exists()) der = Files.readAllBytes(onde.toPath());
        else {
            KeyPairGenerator g = KeyPairGenerator.getInstance("RSA");
            g.initialize(2048);
            der = g.generateKeyPair().getPrivate().getEncoded();
            File novo = new File(onde.getPath() + ".novo");
            Files.write(novo.toPath(), der);
            if (!novo.renameTo(onde)) throw new java.io.IOException("nao guardou a chave");
        }
        chave = (RSAPrivateCrtKey) KeyFactory.getInstance("RSA").generatePrivate(new PKCS8EncodedKeySpec(der));
        certificado = certificar();
    }

    private static byte[] der(int tipo, byte[]... ps) {
        byte[] c = Tls.junta(ps);
        byte[] t = c.length < 128 ? new byte[]{(byte) tipo, (byte) c.length} : new byte[]{(byte) tipo, (byte) 0x82, (byte) (c.length >> 8), (byte) c.length};
        return Tls.junta(t, c);
    }
    private byte[] certificar() throws Exception {
        byte[] nulo = {5, 0}, sha256rsa = der(0x30, der(6, new byte[]{0x2a, (byte) 0x86, 0x48, (byte) 0x86, (byte) 0xf7, 0x0d, 1, 1, 0x0b}), nulo);
        byte[] rsa = der(0x30, der(6, new byte[]{0x2a, (byte) 0x86, 0x48, (byte) 0x86, (byte) 0xf7, 0x0d, 1, 1, 1}), nulo);
        byte[] nome = der(0x30, der(0x31, der(0x30, der(6, new byte[]{0x55, 4, 3}), der(0x0c, "valkey-luz".getBytes("UTF-8")))));
        byte[] prazo = der(0x30, der(0x17, "200101000000Z".getBytes("US-ASCII")), der(0x17, "491231235959Z".getBytes("US-ASCII")));
        byte[] publica = der(0x30, rsa, der(3, new byte[]{0}, der(0x30, der(2, chave.getModulus().toByteArray()), der(2, chave.getPublicExponent().toByteArray()))));
        byte[] corpo = der(0x30, der(0xa0, der(2, new byte[]{2})), der(2, new byte[]{1}), sha256rsa, nome, prazo, nome, publica);
        Signature s = Signature.getInstance("SHA256withRSA");
        s.initSign(chave);
        s.update(corpo);
        return der(0x30, corpo, sha256rsa, der(3, new byte[]{0}, s.sign()));
    }

    /** RSA-PSS com SHA-256: o nome desse algoritmo muda entre versões do Android, então a conta é feita aqui. */
    byte[] assinarPss(byte[] texto) throws Exception {
        MessageDigest h = MessageDigest.getInstance("SHA-256");
        byte[] sal = Curva.sortear(32), m = h.digest(texto);
        byte[] hs = h.digest(Tls.junta(new byte[8], m, sal)), db = new byte[256 - 33];
        db[db.length - 33] = 1;
        System.arraycopy(sal, 0, db, db.length - 32, 32);
        for (int i = 0, p = 0; p < db.length; i++) {
            byte[] k = h.digest(Tls.junta(hs, new byte[]{0, 0, 0, (byte) i}));
            for (int j = 0; j < 32 && p < db.length; j++) db[p++] ^= k[j];
        }
        db[0] &= 127;
        BigInteger c = new BigInteger(1, Tls.junta(db, hs, new byte[]{(byte) 0xbc}));
        BigInteger a = c.modPow(chave.getPrimeExponentP(), chave.getPrimeP()), b = c.modPow(chave.getPrimeExponentQ(), chave.getPrimeQ());
        BigInteger r = a.subtract(b).multiply(chave.getCrtCoefficient()).mod(chave.getPrimeP()).multiply(chave.getPrimeQ()).add(b);
        return fixo(r);
    }
    private static byte[] fixo(BigInteger n) {
        byte[] b = n.toByteArray(), r = new byte[256];
        int k = Math.min(256, b.length);
        System.arraycopy(b, b.length - k, r, 256 - k, k);
        return r;
    }

    /** A chave pública no formato do adb, em Base64. */
    byte[] paraAdb() throws Exception {
        BigInteger n = chave.getModulus(), dois32 = BigInteger.ONE.shiftLeft(32);
        ByteBuffer b = ByteBuffer.allocate(524).order(ByteOrder.LITTLE_ENDIAN);
        b.putInt(64).putInt(dois32.subtract(n.modInverse(dois32)).intValue());
        b.put(Curva.gravar(n, 256)).put(Curva.gravar(BigInteger.ONE.shiftLeft(4096).mod(n), 256)).putInt(chave.getPublicExponent().intValue());
        return Tls.junta(java.util.Base64.getEncoder().encode(b.array()), " valkey-luz\0".getBytes("US-ASCII"));
    }
}
