package ec.mao.maozapk;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.content.res.ColorStateList;
import android.provider.Settings;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * Reproductor flotante que queda encima de Google Maps, Waze o cualquier app
 * para cambiar la música del Bluetooth sin tocar el teléfono. Se arrastra con el dedo.
 */
final class FloatingPlayer {
    interface Control { void key(int keyCode); void openMusic(); }

    private final Context app;
    private final WindowManager wm;
    private final SharedPreferences prefs;
    private final Control control;
    private LinearLayout root;
    private WindowManager.LayoutParams lp;
    private ImageView art, play;
    private TextView title, artist;
    private boolean shown;
    private String curTitle = "Música por Bluetooth", curArtist = "Toca ⏯ para reproducir";
    private Bitmap curArt;
    private boolean curPlaying;

    FloatingPlayer(Context c, SharedPreferences p, Control ctl) {
        app = c.getApplicationContext();
        wm = app.getSystemService(WindowManager.class);
        prefs = p;
        control = ctl;
    }

    static boolean allowed(Context c) { return Settings.canDrawOverlays(c); }

    boolean enabled() { return prefs.getBoolean("floatPlayer", true); }

    void setEnabled(boolean e) {
        prefs.edit().putBoolean("floatPlayer", e).apply();
        if (!e) hide();
    }

    void show() {
        if (shown) return;
        if (!enabled() || !allowed(app)) {
            android.util.Log.i("MAOZAPK", "reproductor flotante no se muestra: activado=" + enabled() + " permiso=" + allowed(app));
            return;
        }
        if (root == null) build();
        try {
            wm.addView(root, lp);
            shown = true;
            refresh();
            android.util.Log.i("MAOZAPK", "reproductor flotante visible");
            root.postDelayed(() -> android.util.Log.i("MAOZAPK", "flotante tamaño " + root.getWidth() + "x" + root.getHeight()
                    + " en " + lp.x + "," + lp.y + " adjunto=" + root.isAttachedToWindow()), 1500);
        } catch (Exception e) {
            android.util.Log.w("MAOZAPK", "no se pudo mostrar el reproductor flotante: " + e);
        }
    }

    void hide() {
        if (!shown) return;
        try { wm.removeView(root); } catch (Exception ignored) {}
        shown = false;
    }

    void update(String t, String a, Bitmap b, boolean playing) {
        curTitle = t == null || t.isEmpty() ? "Música por Bluetooth" : t;
        curArtist = a == null ? "" : a;
        curArt = b;
        curPlaying = playing;
        if (root != null) refresh();
    }

    private void refresh() {
        title.setText(curTitle);
        artist.setText(curArtist);
        play.setImageResource(curPlaying ? R.drawable.ic_pause : R.drawable.ic_play);
        if (curArt != null) {
            art.setPadding(0, 0, 0, 0);
            art.setImageTintList(null);
            art.setScaleType(ImageView.ScaleType.CENTER_CROP);
            art.setImageBitmap(curArt);
        } else {
            int p = U.px(11);
            art.setPadding(p, p, p, p);
            art.setImageResource(R.drawable.ic_music);
            art.setImageTintList(ColorStateList.valueOf(Color.WHITE));
            art.setScaleType(ImageView.ScaleType.FIT_CENTER);
        }
    }

    private void build() {
        Context c = app;
        root = U.row(c);
        root.setBackground(U.glassStrong(22));
        root.setElevation(U.px(10));
        root.setPadding(U.px(8), U.px(7), U.px(10), U.px(7));
        art = new ImageView(c);
        art.setBackground(U.round(0xFF3F7BEA, 12));
        art.setClipToOutline(true);
        root.addView(art, U.lp(U.px(52), U.px(52)));
        LinearLayout t = U.col(c);
        t.setPadding(U.px(10), 0, U.px(4), 0);
        title = U.text(c, curTitle, 15, U.INK, true);
        title.setSingleLine(true);
        title.setEllipsize(TextUtils.TruncateAt.END);
        artist = U.text(c, curArtist, 12, U.INK2, false);
        artist.setSingleLine(true);
        artist.setEllipsize(TextUtils.TruncateAt.END);
        t.addView(title);
        t.addView(artist);
        root.addView(t, U.lp(U.px(170), LinearLayout.LayoutParams.WRAP_CONTENT));
        ImageView prev = U.icon(c, R.drawable.ic_prev, 34, U.INK);
        play = U.icon(c, R.drawable.ic_play, 40, U.INK);
        ImageView next = U.icon(c, R.drawable.ic_next, 34, U.INK);
        int pad = U.px(9);
        for (ImageView b : new ImageView[]{prev, play, next}) {
            b.setPadding(pad, pad, pad, pad);
            b.setBackground(U.round(0x14203048, 26));
        }
        root.addView(prev, U.margins(U.lp(U.px(56), U.px(56)), 2, 0, 4, 0));
        root.addView(play, U.margins(U.lp(U.px(60), U.px(60)), 0, 0, 4, 0));
        root.addView(next, U.lp(U.px(56), U.px(56)));
        prev.setOnClickListener(v -> control.key(KeyEvent.KEYCODE_MEDIA_PREVIOUS));
        next.setOnClickListener(v -> control.key(KeyEvent.KEYCODE_MEDIA_NEXT));
        play.setOnClickListener(v -> {
            control.key(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE);
            curPlaying = !curPlaying;
            refresh();
        });

        lp = new WindowManager.LayoutParams(
                WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                PixelFormat.TRANSLUCENT);
        lp.gravity = Gravity.TOP | Gravity.START;
        lp.x = prefs.getInt("floatX", U.px(24));
        lp.y = prefs.getInt("floatY", U.px(560));

        // Arrastrar desde la carátula o el nombre; un toque abre la música en MAOZAPK.
        final float[] d = new float[5];
        View.OnTouchListener drag = (v, e) -> {
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    d[0] = e.getRawX(); d[1] = e.getRawY(); d[2] = lp.x; d[3] = lp.y; d[4] = 0;
                    return true;
                case MotionEvent.ACTION_MOVE: {
                    float dx = e.getRawX() - d[0], dy = e.getRawY() - d[1];
                    d[4] = Math.max(d[4], Math.abs(dx) + Math.abs(dy));
                    lp.x = Math.max(0, (int) (d[2] + dx));
                    lp.y = Math.max(0, (int) (d[3] + dy));
                    if (shown) try { wm.updateViewLayout(root, lp); } catch (Exception ignored) {}
                    return true;
                }
                case MotionEvent.ACTION_UP:
                    if (d[4] < U.px(10)) control.openMusic();
                    else prefs.edit().putInt("floatX", lp.x).putInt("floatY", lp.y).apply();
                    return true;
            }
            return false;
        };
        art.setOnTouchListener(drag);
        t.setOnTouchListener(drag);
    }

    static Intent permissionIntent(Context c) {
        return new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, android.net.Uri.parse("package:" + c.getPackageName()))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
    }
}
