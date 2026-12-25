package br.melodix.mobile;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.provider.OpenableColumns;

import java.io.File;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.nio.file.Files;

/** Entrega só o .ahk que a pessoa mandou enviar, e só para o app que ela escolheu. */
public final class Entrega extends ContentProvider {
    static final String ENDERECO = "br.melodix.mobile.entrega";

    static Uri guardar(Context c, String nome, byte[] dados) throws IOException {
        File pasta = new File(c.getCacheDir(), "envio");
        pasta.mkdirs();
        File[] velhos = pasta.listFiles();
        if (velhos != null) for (File f : velhos) f.delete();
        Files.write(new File(pasta, nome).toPath(), dados);
        return new Uri.Builder().scheme("content").authority(ENDERECO).appendPath(nome).build();
    }

    private File arquivo(Uri u) throws FileNotFoundException {
        String n = u.getLastPathSegment();
        File f = n == null || n.contains("/") || n.startsWith(".") ? null : new File(new File(getContext().getCacheDir(), "envio"), n);
        if (f == null || !f.isFile()) throw new FileNotFoundException();
        return f;
    }

    @Override public boolean onCreate() { return true; }
    @Override public String getType(Uri u) { return "application/octet-stream"; }
    @Override public ParcelFileDescriptor openFile(Uri u, String modo) throws FileNotFoundException {
        return ParcelFileDescriptor.open(arquivo(u), ParcelFileDescriptor.MODE_READ_ONLY);
    }
    @Override public Cursor query(Uri u, String[] colunas, String s, String[] a, String o) {
        if (colunas == null) colunas = new String[]{OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE};
        MatrixCursor c = new MatrixCursor(colunas);
        try {
            File f = arquivo(u);
            Object[] v = new Object[colunas.length];
            for (int i = 0; i < v.length; i++)
                v[i] = OpenableColumns.DISPLAY_NAME.equals(colunas[i]) ? f.getName() : OpenableColumns.SIZE.equals(colunas[i]) ? (Object) f.length() : null;
            c.addRow(v);
        } catch (FileNotFoundException naoTem) { }
        return c;
    }
    @Override public Uri insert(Uri u, ContentValues v) { throw new UnsupportedOperationException(); }
    @Override public int delete(Uri u, String s, String[] a) { throw new UnsupportedOperationException(); }
    @Override public int update(Uri u, ContentValues v, String s, String[] a) { throw new UnsupportedOperationException(); }
}
