package com.stradaos.launcher;

import android.app.AlertDialog;
import android.content.ClipData;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Matrix;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.view.animation.DecelerateInterpolator;
import android.view.animation.LinearInterpolator;
import android.widget.FrameLayout;
import android.widget.ImageView;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/**
 * MAOZ: «Mis fotos». El recuadro del carro puede mostrar, en lugar del carro, las fotos de la persona pasando solas
 * (fundido suave y un acercamiento lento). Las fotos se guardan achicadas (máx. 1280 px, JPEG) en la memoria de MAOZ:
 * pocas decenas de KB cada una, y en pantalla solo hay dos a la vez, del tamaño del recuadro (casi nada de RAM).
 * Llegan desde el iPhone por la página local (Safari las achica antes de mandarlas) o desde una memoria/USB.
 */
final class Fotos {
    private Fotos() { }

    static final String P_MODE = "card_mode", P_SECS = "fotos_secs";
    static final int REQ_PICK = 4310, MAX = 200;
    private static final Handler ui = new Handler(Looper.getMainLooper());

    static File dir(Context c) { File d = new File(c.getFilesDir(), "fotos"); d.mkdirs(); return d; }

    static List<File> list(Context c) {
        File[] fs = dir(c).listFiles();
        List<File> out = new ArrayList<File>();
        if (fs != null) for (File f : fs) if (f.getName().endsWith(".jpg")) out.add(f);
        Collections.sort(out);
        return out;
    }

    static int count(Context c) { return list(c).size(); }

    /** El recuadro muestra las fotos (y hay al menos una). */
    static boolean active(Context c) {
        return "fotos".equals(c.getSharedPreferences("launcher", 0).getString(P_MODE, "carro")) && count(c) > 0;
    }

    // ───────────────────────── guardar ─────────────────────────

    /** Guarda un JPEG que ya viene achicado (desde Safari). Devuelve cuántas hay. */
    static synchronized int saveJpeg(Context c, byte[] data) throws Exception {
        if (data.length < 1000) throw new Exception("Imagen vacía");
        BitmapFactory.Options o = new BitmapFactory.Options();
        o.inJustDecodeBounds = true;
        BitmapFactory.decodeByteArray(data, 0, data.length, o);
        if (o.outWidth <= 0) throw new Exception("No es una foto");
        if (Math.max(o.outWidth, o.outHeight) > 1600) {   // vino grande: se achica aquí
            Bitmap b = decodeScaled(data, 1280);
            return saveBitmap(c, b);
        }
        trim(c);
        FileOutputStream out = new FileOutputStream(next(c));
        try { out.write(data); } finally { out.close(); }
        return count(c);
    }

    static synchronized int saveBitmap(Context c, Bitmap b) throws Exception {
        if (b == null) throw new Exception("No es una foto");
        trim(c);
        FileOutputStream out = new FileOutputStream(next(c));
        try { b.compress(Bitmap.CompressFormat.JPEG, 85, out); } finally { out.close(); b.recycle(); }
        return count(c);
    }

    private static File next(Context c) {
        return new File(dir(c), String.format(java.util.Locale.US, "f%013d.jpg", System.currentTimeMillis()));
    }

    private static void trim(Context c) {
        List<File> l = list(c);
        for (int i = 0; i <= l.size() - MAX; i++) l.get(i).delete();   // las más viejas
    }

    private static Bitmap decodeScaled(byte[] data, int max) {
        BitmapFactory.Options o = new BitmapFactory.Options();
        o.inJustDecodeBounds = true;
        BitmapFactory.decodeByteArray(data, 0, data.length, o);
        o.inSampleSize = sample(o.outWidth, o.outHeight, max);
        o.inJustDecodeBounds = false;
        Bitmap b = BitmapFactory.decodeByteArray(data, 0, data.length, o);
        return fit(b, max);
    }

    private static int sample(int w, int h, int max) {
        int s = 1;
        while (Math.max(w, h) / (s * 2) >= max) s *= 2;
        return s;
    }

    private static Bitmap fit(Bitmap b, int max) {
        if (b == null) return null;
        int w = b.getWidth(), h = b.getHeight();
        if (Math.max(w, h) <= max) return b;
        float k = max / (float) Math.max(w, h);
        Bitmap r = Bitmap.createScaledBitmap(b, Math.round(w * k), Math.round(h * k), true);
        if (r != b) b.recycle();
        return r;
    }

    /** Fotos elegidas en el selector del sistema (memoria o USB): se copian achicadas, en segundo plano. */
    static void picked(final Main a, Intent data) {
        final List<Uri> uris = new ArrayList<Uri>();
        if (data == null) return;
        ClipData cd = data.getClipData();
        if (cd != null) for (int i = 0; i < cd.getItemCount(); i++) uris.add(cd.getItemAt(i).getUri());
        else if (data.getData() != null) uris.add(data.getData());
        if (uris.isEmpty()) return;
        a.maozToast("Copiando " + uris.size() + (uris.size() == 1 ? " foto…" : " fotos…"));
        final Context c = a.getApplicationContext();
        new Thread(new Runnable() { public void run() {
            int ok = 0;
            for (Uri u : uris) {
                try {
                    BitmapFactory.Options o = new BitmapFactory.Options();
                    o.inJustDecodeBounds = true;
                    InputStream in = c.getContentResolver().openInputStream(u);
                    BitmapFactory.decodeStream(in, null, o);
                    in.close();
                    o.inSampleSize = sample(o.outWidth, o.outHeight, 1280);
                    o.inJustDecodeBounds = false;
                    in = c.getContentResolver().openInputStream(u);
                    Bitmap b = BitmapFactory.decodeStream(in, null, o);
                    in.close();
                    saveBitmap(c, rotate(c, u, fit(b, 1280)));
                    ok++;
                } catch (Throwable ignored) { }
            }
            final int fok = ok;
            ui.post(new Runnable() { public void run() { added(a, fok); } });
        } }, "MaozFotos").start();
    }

    /** Las fotos de celular suelen venir «acostadas» con la orientación en el EXIF. */
    private static Bitmap rotate(Context c, Uri u, Bitmap b) {
        if (b == null) return null;
        try {
            InputStream in = c.getContentResolver().openInputStream(u);
            android.media.ExifInterface ex = new android.media.ExifInterface(in);
            in.close();
            int or = ex.getAttributeInt(android.media.ExifInterface.TAG_ORIENTATION, 1);
            int deg = or == 6 ? 90 : or == 3 ? 180 : or == 8 ? 270 : 0;
            if (deg == 0) return b;
            Matrix m = new Matrix();
            m.postRotate(deg);
            Bitmap r = Bitmap.createBitmap(b, 0, 0, b.getWidth(), b.getHeight(), m, true);
            if (r != b) b.recycle();
            return r;
        } catch (Throwable e) { return b; }
    }

    /** Llegaron fotos: se pasa el recuadro a «Mis fotos» y se rehace. */
    static void added(Main a, int n) {
        if (n <= 0) { a.maozToast("No pude copiar las fotos"); return; }
        a.getSharedPreferences("launcher", 0).edit().putString(P_MODE, "fotos").apply();
        a.maozToast(n == 1 ? "Foto agregada" : n + " fotos agregadas");
        a.maozRebuild();
    }

    // ───────────────────────── menú del recuadro ─────────────────────────

    static void menu(final Main a) {
        final SharedPreferences p = a.getSharedPreferences("launcher", 0);
        final boolean fotos = active(a);
        final int n = count(a);
        List<String> o = new ArrayList<String>();
        final List<Runnable> r = new ArrayList<Runnable>();
        if (fotos) { o.add("Mostrar el carro"); r.add(new Runnable() { public void run() { p.edit().putString(P_MODE, "carro").apply(); a.maozRebuild(); } }); }
        else if (n > 0) { o.add("Mostrar mis fotos (" + n + ")"); r.add(new Runnable() { public void run() { p.edit().putString(P_MODE, "fotos").apply(); a.maozRebuild(); } }); }
        o.add("Agregar fotos desde el iPhone"); r.add(new Runnable() { public void run() { PhoneDrop.openFotos(a); } });
        o.add("Agregar fotos desde memoria o USB"); r.add(new Runnable() { public void run() { pick(a); } });
        if (n > 0) {
            final int secs = p.getInt(P_SECS, 8);
            o.add("Cambiar cada: " + secs + " s"); r.add(new Runnable() { public void run() {
                int[] opts = {5, 8, 15, 30};
                int i = Arrays.binarySearch(opts, secs);
                p.edit().putInt(P_SECS, opts[(Math.max(0, i) + 1) % opts.length]).apply();
                a.maozRebuild();
                menu(a);
            } });
            o.add("Borrar todas las fotos"); r.add(new Runnable() { public void run() {
                new AlertDialog.Builder(a, Main.dlg()).setTitle("¿Borrar las " + n + " fotos?").setMessage("Solo se borran de la pantalla del carro; en tu iPhone siguen.")
                    .setPositiveButton("Borrar", new DialogInterface.OnClickListener() { public void onClick(DialogInterface d, int w) {
                        for (File f : list(a)) f.delete();
                        p.edit().putString(P_MODE, "carro").apply();
                        a.maozRebuild();
                    } }).setNegativeButton("Cancelar", null).show();
            } });
        }
        o.add("Foto del carro…"); r.add(new Runnable() { public void run() { a.maozCarPhotoMenu(); } });
        new AlertDialog.Builder(a, Main.dlg()).setTitle("Recuadro de la izquierda")
            .setItems(o.toArray(new String[0]), new DialogInterface.OnClickListener() { public void onClick(DialogInterface d, int w) { r.get(w).run(); } })
            .show();
    }

    static void pick(Main a) {
        Intent i = new Intent(Intent.ACTION_GET_CONTENT);
        i.setType("image/*");
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
        try { a.startActivityForResult(Intent.createChooser(i, "Elige las fotos"), REQ_PICK); }
        catch (Throwable e) { a.maozToast("Esta pantalla no tiene selector de fotos. Usa «Agregar fotos desde el iPhone»."); }
    }

    // ───────────────────────── el marco que pasa las fotos ─────────────────────────

    /** Dos imágenes que se turnan con un fundido; cada foto se acerca muy despacio mientras se ve. */
    static final class Frame extends FrameLayout {
        private final ImageView[] iv = new ImageView[2];
        private final Bitmap[] bm = new Bitmap[2];
        private int cur = -1, idx;
        private final int w, h;
        private final float radius;
        private final long period;
        private boolean running;
        private List<File> files;

        Frame(Context c, int w, int h, float radius) {
            super(c);
            this.w = w; this.h = h; this.radius = radius;
            period = c.getSharedPreferences("launcher", 0).getInt(P_SECS, 8) * 1000L;
            for (int i = 0; i < 2; i++) {
                iv[i] = new ImageView(c);
                iv[i].setScaleType(ImageView.ScaleType.FIT_XY);
                iv[i].setAlpha(0f);
                addView(iv[i], new LayoutParams(-1, -1));
            }
            if (android.os.Build.VERSION.SDK_INT >= 21) {
                setOutlineProvider(new android.view.ViewOutlineProvider() {
                    public void getOutline(View v, android.graphics.Outline o) { o.setRoundRect(0, 0, v.getWidth(), v.getHeight(), Frame.this.radius); }
                });
                setClipToOutline(true);
            }
            files = list(c);
            Collections.shuffle(files);
            setOnClickListener(new OnClickListener() { public void onClick(View v) { ui.removeCallbacks(tick); show(); } });
        }

        private final Runnable tick = new Runnable() { public void run() { show(); } };

        @Override protected void onWindowVisibilityChanged(int v) {
            super.onWindowVisibilityChanged(v);
            if (v == VISIBLE) start(); else stop();
        }

        @Override protected void onDetachedFromWindow() {
            super.onDetachedFromWindow();
            stop();
            for (int i = 0; i < 2; i++) { iv[i].setImageBitmap(null); if (bm[i] != null) bm[i].recycle(); bm[i] = null; }
        }

        private void start() {
            if (running || files.isEmpty()) return;
            running = true;
            if (cur < 0) show(); else ui.postDelayed(tick, period);
        }

        private void stop() { running = false; ui.removeCallbacks(tick); }

        private void show() {
            if (files.isEmpty()) return;
            final File f = files.get(idx++ % files.size());
            final int nx = cur < 0 ? 0 : 1 - cur;
            new Thread(new Runnable() { public void run() {
                Bitmap b = null;
                try {
                    BitmapFactory.Options o = new BitmapFactory.Options();
                    o.inJustDecodeBounds = true;
                    BitmapFactory.decodeFile(f.getPath(), o);
                    o.inSampleSize = sample(o.outWidth, o.outHeight, Math.max(w, h) * 2);
                    o.inJustDecodeBounds = false;
                    Bitmap src = BitmapFactory.decodeFile(f.getPath(), o);
                    if (src != null) { b = CarPhoto.cardCrop(src, w, h, radius); if (b != src) src.recycle(); }
                } catch (Throwable ignored) { }
                final Bitmap fb = b;
                ui.post(new Runnable() { public void run() { swap(nx, fb); } });
            } }, "MaozFoto").start();
        }

        private void swap(int nx, Bitmap b) {
            if (b == null || getParent() == null) { if (b != null) b.recycle(); return; }
            final Bitmap old = bm[nx];
            bm[nx] = b;
            final ImageView in = iv[nx];
            in.setImageBitmap(b);
            in.bringToFront();
            in.setScaleX(1f); in.setScaleY(1f);
            in.animate().alpha(1f).setDuration(cur < 0 ? 300 : 900).setInterpolator(new DecelerateInterpolator()).start();
            // acercamiento lento mientras se ve (efecto «Ken Burns»)
            in.animate().scaleX(1.06f).scaleY(1.06f).setDuration(period + 900).setInterpolator(new LinearInterpolator()).start();
            if (cur >= 0) {
                final ImageView out = iv[cur];
                out.animate().alpha(0f).setDuration(900).withEndAction(new Runnable() { public void run() {
                    out.setImageBitmap(null);
                } }).start();
            }
            if (old != null) ui.postDelayed(new Runnable() { public void run() { old.recycle(); } }, 1200);
            cur = nx;
            ui.removeCallbacks(tick);
            if (running) ui.postDelayed(tick, period);
        }
    }
}
