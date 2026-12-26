package br.valkeyluz;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.net.Uri;
import android.os.Bundle;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.zip.GZIPInputStream;

/** Recebe do Melodix Mobile as músicas convertidas, sem abrir tela nenhuma. Só ele entra, e só para guardar: ninguém lê nada por aqui. */
public final class Entrada extends ContentProvider {
    private static final String MELODIX = "br.melodix.mobile", ASSINATURA = "d51ceefa8e7815e4669494fd9e76bb36dee1cb077ca5db7c8c902e30faa27f37";
    private static final int LIMITE = 8_000_000;

    private boolean conhecido() {
        String q = getCallingPackage();         // o Android confere que este nome é mesmo de quem chamou
        if (!MELODIX.equals(q)) return false;
        byte[] a = new byte[32];
        for (int i = 0; i < 32; i++) a[i] = (byte) Integer.parseInt(ASSINATURA.substring(i * 2, i * 2 + 2), 16);
        return getContext().getPackageManager().hasSigningCertificate(q, a, PackageManager.CERT_INPUT_SHA256);
    }

    @Override public Bundle call(String metodo, String id, Bundle b) {
        if (!conhecido()) throw new SecurityException("só o Melodix Mobile");
        if (!"guardar".equals(metodo) || b == null) return null;
        byte[] z = b.getByteArray("notas");
        Bundle r = new Bundle();
        boolean foi = false;
        if (z != null) try (GZIPInputStream e = new GZIPInputStream(new ByteArrayInputStream(z))) {
            ByteArrayOutputStream s = new ByteArrayOutputStream();
            byte[] p = new byte[16384];
            for (int n; (n = e.read(p)) > 0; ) { s.write(p, 0, n); if (s.size() > LIMITE) throw new IOException("grande demais"); }
            foi = Historico.guardar(getContext(), id, b.getString("titulo"), new String(s.toByteArray(), StandardCharsets.UTF_8));
        } catch (IOException e) { Musica.anotar(getContext(), "entrada: " + e); }
        if (foi) Tocador.chegouMusica();
        r.putBoolean("ok", foi);
        return r;
    }

    @Override public boolean onCreate() { return true; }
    @Override public String getType(Uri u) { return null; }
    @Override public Cursor query(Uri u, String[] c, String s, String[] a, String o) { throw new UnsupportedOperationException(); }
    @Override public Uri insert(Uri u, ContentValues v) { throw new UnsupportedOperationException(); }
    @Override public int delete(Uri u, String s, String[] a) { throw new UnsupportedOperationException(); }
    @Override public int update(Uri u, ContentValues v, String s, String[] a) { throw new UnsupportedOperationException(); }
}