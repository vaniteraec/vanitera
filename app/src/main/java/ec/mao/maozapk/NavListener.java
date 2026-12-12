package ec.mao.maozapk;

import android.app.Notification;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.Icon;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.service.notification.NotificationListenerService;
import android.service.notification.StatusBarNotification;

/**
 * Lee la notificación de navegación de Google Maps o Waze (la siguiente maniobra y
 * la distancia) para mostrarla en la tarjeta del mapa. El permiso de notificaciones
 * también permite controlar la música que suena en la radio.
 */
public class NavListener extends NotificationListenerService {
    static final String MAPS = "com.google.android.apps.maps";
    static final String WAZE = "com.waze";

    /** Indicación actual; null cuando no hay ruta activa. */
    static volatile Nav current;
    static volatile Runnable onChange;
    static volatile boolean connected;
    private static final Handler main = new Handler(Looper.getMainLooper());

    /** Última notificación de música (respaldo cuando la app no publica sesión). */
    static volatile Music music;
    static volatile Runnable onMusic;

    static final class Music {
        String pkg = "", title = "", text = "";
        Bitmap art;
        android.media.session.MediaSession.Token token;
    }

    static final class Nav {
        String title = "", text = "", sub = "", app = "";
        Bitmap icon;
        Notification.Action[] actions;
    }

    /** Pulsa "Salir" en la notificación de Google Maps o Waze para terminar su navegación. */
    static boolean exitNav() {
        Nav n = current;
        if (n == null || n.actions == null) return false;
        for (Notification.Action a : n.actions) {
            String t = a.title == null ? "" : a.title.toString().toLowerCase(java.util.Locale.ROOT);
            if (t.contains("salir") || t.contains("exit") || t.contains("terminar") || t.contains("detener")
                    || t.contains("finalizar") || t.contains("stop") || t.contains("end") || t.contains("cerrar")) {
                try { a.actionIntent.send(); return true; } catch (Exception ignored) {}
            }
        }
        return false;
    }

    @Override
    public void onListenerConnected() {
        connected = true;
        try {
            StatusBarNotification[] all = getActiveNotifications();
            if (all != null) for (StatusBarNotification s : all) handle(s, false);
        } catch (Exception ignored) {
        }
        notifyChange();
    }

    @Override
    public void onListenerDisconnected() {
        connected = false;
    }

    @Override
    public void onNotificationPosted(StatusBarNotification sbn) {
        handle(sbn, false);
    }

    @Override
    public void onNotificationRemoved(StatusBarNotification sbn) {
        handle(sbn, true);
    }

    private static boolean musicPkg(String pkg) {
        String p = pkg.toLowerCase(java.util.Locale.ROOT);
        return p.contains("music") || p.contains("bt") || p.contains("bluetooth") || p.contains("a2dp")
                || p.contains("spotify") || p.contains("player") || p.contains("audio") || p.contains("media");
    }

    private void handleMusic(StatusBarNotification sbn, boolean removed) {
        String pkg = sbn.getPackageName();
        if (pkg.equals(getPackageName()) || MAPS.equals(pkg) || WAZE.equals(pkg)) return;
        Notification n = sbn.getNotification();
        Bundle e = n.extras;
        Object tok = e == null ? null : e.get(Notification.EXTRA_MEDIA_SESSION);
        boolean transport = Notification.CATEGORY_TRANSPORT.equals(n.category);
        if (tok == null && !transport && !musicPkg(pkg)) return;
        if (removed) {
            Music m = music;
            if (m != null && m.pkg.equals(pkg)) { music = null; post(onMusic); }
            return;
        }
        if (e == null) return;
        CharSequence title = e.getCharSequence(Notification.EXTRA_TITLE);
        if (title == null || title.length() == 0) return;
        if (tok == null && !transport && (n.flags & Notification.FLAG_ONGOING_EVENT) == 0) return;
        Music m = new Music();
        m.pkg = pkg;
        m.title = title.toString();
        CharSequence text = e.getCharSequence(Notification.EXTRA_TEXT);
        m.text = text == null ? "" : text.toString();
        m.art = largeIcon(n, e);
        if (tok instanceof android.media.session.MediaSession.Token) m.token = (android.media.session.MediaSession.Token) tok;
        music = m;
        post(onMusic);
    }

    private void handle(StatusBarNotification sbn, boolean removed) {
        String pkg = sbn.getPackageName();
        try { handleMusic(sbn, removed); } catch (Exception ignored) {}
        if (!MAPS.equals(pkg) && !WAZE.equals(pkg)) return;
        Notification n = sbn.getNotification();
        boolean ongoing = (n.flags & Notification.FLAG_ONGOING_EVENT) != 0;
        if (removed) {
            Nav c = current;
            if (c != null && c.app.equals(pkg) && ongoing) {
                current = null;
                notifyChange();
            }
            return;
        }
        if (!ongoing) return;
        Bundle e = n.extras;
        if (e == null) return;
        CharSequence title = e.getCharSequence(Notification.EXTRA_TITLE);
        if (title == null || title.length() == 0) return;
        Nav nav = new Nav();
        nav.app = pkg;
        nav.title = title.toString();
        CharSequence text = e.getCharSequence(Notification.EXTRA_TEXT);
        if (text == null) text = e.getCharSequence(Notification.EXTRA_BIG_TEXT);
        nav.text = text == null ? "" : text.toString();
        CharSequence sub = e.getCharSequence(Notification.EXTRA_SUB_TEXT);
        nav.sub = sub == null ? "" : sub.toString();
        nav.icon = largeIcon(n, e);
        nav.actions = n.actions;
        current = nav;
        notifyChange();
    }

    private Bitmap largeIcon(Notification n, Bundle e) {
        try {
            Icon ic = n.getLargeIcon();
            if (ic != null) {
                Drawable d = ic.loadDrawable(this);
                if (d instanceof BitmapDrawable) return ((BitmapDrawable) d).getBitmap();
                if (d != null) {
                    int w = Math.max(1, d.getIntrinsicWidth()), h = Math.max(1, d.getIntrinsicHeight());
                    Bitmap b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
                    Canvas c = new Canvas(b);
                    d.setBounds(0, 0, w, h);
                    d.draw(c);
                    return b;
                }
            }
            Object o = e.get(Notification.EXTRA_LARGE_ICON);
            if (o instanceof Bitmap) return (Bitmap) o;
        } catch (Exception ignored) {
        }
        return null;
    }

    private static void notifyChange() { post(onChange); }

    private static void post(Runnable r) { if (r != null) main.post(r); }
}
