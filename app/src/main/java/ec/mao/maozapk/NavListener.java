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

    static final class Nav {
        String title = "", text = "", sub = "", app = "";
        Bitmap icon;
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

    private void handle(StatusBarNotification sbn, boolean removed) {
        String pkg = sbn.getPackageName();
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

    private static void notifyChange() {
        Runnable r = onChange;
        if (r != null) main.post(r);
    }
}
