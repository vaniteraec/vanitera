package com.stradaos.launcher;

import android.app.Activity;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.util.DisplayMetrics;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.DecelerateInterpolator;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.io.InputStream;
import java.util.ArrayDeque;

/**
 * MAOZ 3.3: avisos arriba de la pantalla (como los de Waze): bajan, se quedan unos segundos y se van solos;
 * tocarlos los cierra. Si llegan varios, salen uno tras otro. Son vistas del launcher, no notificaciones del
 * sistema: no necesitan permisos y se leen bien sobre el mapa (tarjeta opaca, texto grande).
 */
final class Aviso {
    private Aviso() { }

    static final int RED = 0xFFE53935, GREEN = 0xFF2EAD5B, BLUE = 0xFF2F7CF6, AMBER = 0xFFF2A007;

    private static final class Item {
        String icon, title, sub; int color, ms; Runnable tap;
    }

    private static final ArrayDeque<Item> queue = new ArrayDeque<Item>();
    private static final Handler ui = new Handler(Looper.getMainLooper());
    private static View showing;
    private static Activity host;
    /** Último aviso (para el historial y las pruebas). */
    static volatile String last = "";

    static boolean on(Activity a, String key) {
        return a.getSharedPreferences("launcher", 0).getBoolean(key, true);
    }

    static void show(Activity a, String icon, int color, String title, String sub) { show(a, icon, color, title, sub, 6000, null); }

    /**
     * Los avisos importantes (velocidad, descanso) también como notificación del sistema cuando MAOZ no está en
     * pantalla (por ejemplo, con Spotify abierto): sale encima de cualquier app y se va sola.
     */
    @SuppressWarnings("deprecation")
    static void system(android.content.Context c, int id, String title, String sub) {
        try {
            android.app.NotificationManager nm = (android.app.NotificationManager) c.getSystemService(android.content.Context.NOTIFICATION_SERVICE);
            if (nm == null) return;
            android.app.Notification.Builder b;
            if (android.os.Build.VERSION.SDK_INT >= 26) {
                if (nm.getNotificationChannel("maoz_avisos") == null) {
                    android.app.NotificationChannel ch = new android.app.NotificationChannel("maoz_avisos", "Avisos de manejo", android.app.NotificationManager.IMPORTANCE_HIGH);
                    ch.setDescription("Velocidad y descanso, cuando MAOZ no está en pantalla");
                    ch.setSound(null, null);
                    nm.createNotificationChannel(ch);
                }
                b = new android.app.Notification.Builder(c, "maoz_avisos");
                b.setTimeoutAfter(15000);
            } else {
                b = new android.app.Notification.Builder(c);
                b.setPriority(android.app.Notification.PRIORITY_HIGH);
                b.setVibrate(new long[0]);   // sin esto, Android 5–7 no la muestra arriba
            }
            b.setSmallIcon(R.drawable.ic_launcher).setContentTitle(title).setContentText(sub).setAutoCancel(true)
                .setContentIntent(android.app.PendingIntent.getActivity(c, id, new android.content.Intent(c, Main.class)
                    .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK | android.content.Intent.FLAG_ACTIVITY_SINGLE_TOP), 0));
            if (android.os.Build.VERSION.SDK_INT >= 21) b.setCategory(android.app.Notification.CATEGORY_NAVIGATION);
            nm.notify(id, b.build());
            if (android.os.Build.VERSION.SDK_INT < 26) {
                final android.app.NotificationManager fnm = nm; final int fid = id;
                ui.postDelayed(new Runnable() { public void run() { fnm.cancel(fid); } }, 15000);
            }
        } catch (Throwable ignored) { }
    }

    static void show(final Activity a, String icon, int color, String title, String sub, int ms, Runnable tap) {
        if (a == null || a.isFinishing()) return;
        Item it = new Item();
        it.icon = icon; it.color = color; it.title = title; it.sub = sub; it.ms = Math.max(2500, ms); it.tap = tap;
        last = title + (sub != null && sub.length() > 0 ? " · " + sub : "");
        log(a, it);
        if (Looper.myLooper() != Looper.getMainLooper()) {
            final Item f = it;
            ui.post(new Runnable() { public void run() { enqueue(a, f); } });
        } else enqueue(a, it);
    }

    private static void enqueue(Activity a, Item it) {
        // el mismo aviso dos veces seguidas (por ejemplo, el GPS que se conecta y se desconecta) no se repite
        for (Item q : queue) if (q.title.equals(it.title)) return;
        queue.add(it);
        host = a;
        if (showing == null) next();
    }

    /** Guarda los últimos 20 avisos (Ajustes → Avisos → Historial). */
    private static void log(Activity a, Item it) {
        SharedPreferences p = a.getSharedPreferences("launcher", 0);
        String h = p.getString("aviso_log", "");
        String t = new java.text.SimpleDateFormat("dd/MM HH:mm", Main.ES).format(new java.util.Date());
        String line = t + "  " + it.title + (it.sub != null && it.sub.length() > 0 ? " — " + it.sub : "");
        String[] old = h.length() == 0 ? new String[0] : h.split("\n");
        StringBuilder b = new StringBuilder(line.replace('\n', ' '));
        for (int i = 0; i < old.length && i < 19; i++) b.append('\n').append(old[i]);
        p.edit().putString("aviso_log", b.toString()).apply();
    }

    static String history(Activity a) { return a.getSharedPreferences("launcher", 0).getString("aviso_log", ""); }

    private static void next() {
        final Item it = queue.poll();
        final Activity a = host;
        if (it == null || a == null || a.isFinishing()) { showing = null; return; }
        View root = a.findViewById(android.R.id.content);
        if (!(root instanceof FrameLayout)) { showing = null; return; }
        final FrameLayout content = (FrameLayout) root;
        DisplayMetrics dm = a.getResources().getDisplayMetrics();
        int sw = dm.widthPixels, sh = dm.heightPixels;
        float S = sw >= sh ? Math.min(sw / 1024f, sh / 600f) : Math.min(sw / 600f, sh / 1024f);
        if (S <= 0) S = 1;

        LinearLayout card = new LinearLayout(a);
        card.setOrientation(LinearLayout.HORIZONTAL);
        card.setGravity(Gravity.CENTER_VERTICAL);
        card.setPadding((int) (14 * S), (int) (12 * S), (int) (22 * S), (int) (12 * S));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(Main.solidCard());
        bg.setCornerRadius(24 * S);
        bg.setStroke(Math.max(2, (int) (2 * S)), it.color);
        card.setBackground(bg);
        if (android.os.Build.VERSION.SDK_INT >= 21) card.setElevation(12 * S);

        FrameLayout circle = new FrameLayout(a);
        GradientDrawable cg = new GradientDrawable();
        cg.setShape(GradientDrawable.OVAL);
        cg.setColor(it.color);
        circle.setBackground(cg);
        ImageView iv = new ImageView(a);
        Bitmap b = icon(a, it.icon);
        if (b != null) iv.setImageBitmap(b);
        FrameLayout.LayoutParams ilp = new FrameLayout.LayoutParams((int) (32 * S), (int) (32 * S));
        ilp.gravity = Gravity.CENTER;
        circle.addView(iv, ilp);
        card.addView(circle, new LinearLayout.LayoutParams((int) (56 * S), (int) (56 * S)));

        LinearLayout col = new LinearLayout(a);
        col.setOrientation(LinearLayout.VERTICAL);
        TextView t = new TextView(a);
        t.setText(it.title);
        t.setTextColor(Main.TEXT);
        t.setTextSize(TypedValue.COMPLEX_UNIT_PX, 26 * S * Main.FONT);
        t.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        t.setMaxLines(2);
        t.setEllipsize(TextUtils.TruncateAt.END);
        col.addView(t);
        if (it.sub != null && it.sub.length() > 0) {
            TextView u = new TextView(a);
            u.setText(it.sub);
            u.setTextColor(Main.MUTED);
            u.setTextSize(TypedValue.COMPLEX_UNIT_PX, 20 * S * Main.FONT);
            u.setMaxLines(2);
            u.setEllipsize(TextUtils.TruncateAt.END);
            u.setPadding(0, (int) (2 * S), 0, 0);
            col.addView(u);
        }
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1);
        clp.leftMargin = (int) (16 * S);
        card.addView(col, clp);

        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams((int) Math.min(sw * 0.92f, 640 * S), ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.gravity = Gravity.TOP | Gravity.CENTER_HORIZONTAL;
        lp.topMargin = (int) (14 * S);
        content.addView(card, lp);
        showing = card;
        final float hide = -260 * S;
        card.setTranslationY(hide);
        card.setAlpha(0f);
        card.animate().translationY(0).alpha(1f).setDuration(260).setInterpolator(new DecelerateInterpolator()).start();

        final View me = card;
        final Runnable gone = new Runnable() { public void run() {
            if (showing != me) return;
            me.animate().translationY(hide).alpha(0f).setDuration(220).withEndAction(new Runnable() { public void run() {
                content.removeView(me);
                if (showing == me) showing = null;
                ui.postDelayed(new Runnable() { public void run() { if (showing == null) next(); } }, 150);
            } }).start();
        } };
        card.setOnClickListener(new View.OnClickListener() { public void onClick(View v) {
            ui.removeCallbacks(gone);
            if (it.tap != null) try { it.tap.run(); } catch (Throwable ignored) { }
            gone.run();
        } });
        ui.postDelayed(gone, it.ms);
    }

    private static Bitmap icon(Activity a, String name) {
        try {
            InputStream in = a.getAssets().open("ic/" + name + ".png");
            Bitmap b = BitmapFactory.decodeStream(in);
            in.close();
            return b;
        } catch (Throwable e) { return null; }
    }

    /** Quita lo que está en pantalla y la cola (por ejemplo, al reconstruir la vista o salir). */
    static void clear() {
        queue.clear();
        View v = showing;
        showing = null;
        if (v != null && v.getParent() instanceof ViewGroup) ((ViewGroup) v.getParent()).removeView(v);
    }

    // ───────────────────────── avisos del manejo ─────────────────────────

    private static long driveStart, lastMoving, lastBreakAviso;
    private static float tripStartKm = -1;
    private static boolean tripShown = true;

    /**
     * Cada lectura de velocidad (GPS de la pantalla o del celular): descanso tras 2 h de manejo seguido
     * y resumen del viaje al estacionar (parado 3 min tras más de 2 km).
     */
    static void driving(Main a, float kmh) {
        long now = android.os.SystemClock.elapsedRealtime();
        if (kmh > 12) {
            if (driveStart == 0 || now - lastMoving > 15 * 60_000L) {        // 15 min parado = otro viaje
                driveStart = now; lastBreakAviso = 0;
                tripStartKm = Maoz.tripKm(a); tripShown = false;
            }
            lastMoving = now;
            long drove = now - driveStart;
            if (on(a, "aviso_break") && drove > 2 * 3600_000L && now - lastBreakAviso > 3600_000L) {
                lastBreakAviso = now;
                int h = (int) (drove / 3600_000L), m = (int) (drove / 60_000L % 60);
                String sub = "Llevas " + h + " h " + (m > 0 ? m + " min " : "") + "manejando. Para 10 minutos.";
                show(a, "local_cafe", AMBER, "Hora de un descanso", sub, 9000, null);
                if (!a.maozResumed()) system(a, 7302, "Hora de un descanso", sub);
                Nav.speakRaw(a, "Llevas más de dos horas manejando. Te recomiendo un descanso de diez minutos.");
            }
        } else if (!tripShown && lastMoving > 0 && now - lastMoving > 3 * 60_000L) {
            tripShown = true;
            float km = Maoz.tripKm(a) - Math.max(0, tripStartKm);
            if (km >= 2 && on(a, "aviso_trip")) {
                long min = Math.max(1, (lastMoving - driveStart) / 60_000L);
                show(a, "route", BLUE, String.format(Main.ES, "Viaje: %.1f km en %d min", km, min),
                    String.format(Main.ES, "Hoy llevas %.1f km", Maoz.tripKm(a)), 8000, null);
            }
        }
    }
}
