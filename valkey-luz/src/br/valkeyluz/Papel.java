package br.valkeyluz;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;
import android.util.Base64;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;

/** O fundo da barrinha: a cor ou a imagem escolhida na Personalização, com cantos redondos e contorno. */
final class Papel extends Drawable {
    private static final String PADRAO = "#12294d,#3f8fe0,#1a7ef0,#ffffff,#154685,#f3f9ff";      // fundo, contorno, Tocar, letra do Tocar, Parar, letras
    private final Paint cheio = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG), linha = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Bitmap foto;
    private final float canto;

    Papel(Bitmap foto, int fundo, int contorno, float canto, float grossura) {
        this.foto = foto;
        this.canto = canto;
        cheio.setColor(fundo);
        cheio.setAlpha(240);
        if (foto != null) cheio.setShader(new BitmapShader(foto, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP));
        linha.setStyle(Paint.Style.STROKE);
        linha.setStrokeWidth(grossura);
        linha.setColor(contorno);
    }

    @Override protected void onBoundsChange(Rect r) {
        if (foto == null) return;
        float k = Math.max(r.width() / (float) foto.getWidth(), r.height() / (float) foto.getHeight());       // preenche sem esticar
        Matrix m = new Matrix();
        m.setScale(k, k);
        m.postTranslate(r.left + (r.width() - foto.getWidth() * k) / 2, r.top + (r.height() - foto.getHeight() * k) / 2);
        cheio.getShader().setLocalMatrix(m);
    }
    @Override public void draw(Canvas c) {
        Rect r = getBounds();
        float g = linha.getStrokeWidth() / 2;
        c.drawRoundRect(r.left + g, r.top + g, r.right - g, r.bottom - g, canto, canto, cheio);
        c.drawRoundRect(r.left + g, r.top + g, r.right - g, r.bottom - g, canto, canto, linha);
    }
    @Override public void setAlpha(int a) { }
    @Override public void setColorFilter(ColorFilter f) { }
    @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }

    // ---------- guardado no celular ----------
    private static File arquivo(Context c) { return new File(c.getFilesDir(), "barra.jpg"); }

    static synchronized boolean guardar(Context c, String cores, String jpg) {
        if (cores == null || !cores.matches("#[0-9a-fA-F]{6}(,#[0-9a-fA-F]{6}){5}") || jpg == null || jpg.length() > 2_000_000) return false;
        File f = arquivo(c), novo = new File(c.getFilesDir(), "barra.novo");
        try {
            if (jpg.isEmpty()) f.delete();
            else {                                  // grava ao lado e troca: se faltar espaço, a imagem antiga continua inteira
                try (FileOutputStream s = new FileOutputStream(novo)) { s.write(Base64.decode(jpg, Base64.DEFAULT)); }
                if (!novo.renameTo(f)) return false;
            }
        } catch (IOException | IllegalArgumentException e) { novo.delete(); return false; }
        c.getSharedPreferences("valkey", 0).edit().putString("barra_cores", cores).apply();
        return true;
    }
    static int[] cores(Context c) {
        String[] s = c.getSharedPreferences("valkey", 0).getString("barra_cores", PADRAO).split(",");
        int[] r = new int[6];
        for (int i = 0; i < 6; i++) r[i] = Color.parseColor(s[i]);
        return r;
    }
    static synchronized Bitmap imagem(Context c) {
        File f = arquivo(c);
        return f.exists() ? BitmapFactory.decodeFile(f.getPath()) : null;      // estragada também dá null: fica só a cor
    }
}
