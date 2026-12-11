package ec.mao.gpscarro;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.location.Location;
import android.os.Build;

import java.net.InetAddress;
import java.net.InterfaceAddress;
import java.net.NetworkInterface;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/** Constantes, protocolo y utilidades compartidas por el emisor y el receptor. */
final class Common {
    private Common() {}

    static final String PREFS = "gpscarro";
    static final String KEY_MODE = "mode";
    static final String MODE_SENDER = "emisor";
    static final String MODE_RECEIVER = "receptor";

    /** Puerto donde escucha el teléfono (emisor) los saludos de la radio. */
    static final int SENDER_PORT = 47005;
    /** Puerto donde escucha la radio (receptor) las ubicaciones. */
    static final int RECEIVER_PORT = 47006;

    static final String HELLO = "GPSCARRO-HOLA";
    static final String PREFIX = "GPSCARRO1";

    static final String CHANNEL_ID = "gpscarro_servicio";

    // Estado compartido para que la pantalla lo muestre.
    static volatile String status = "Detenido";
    static volatile String detail = "";
    static volatile boolean running = false;

    /** Convierte una ubicación en una línea de texto para enviarla por UDP. */
    static String encode(Location l) {
        return String.format(Locale.US,
                "%s,%.8f,%.8f,%.2f,%.2f,%.2f,%.2f,%d,%d,%d,%d",
                PREFIX,
                l.getLatitude(), l.getLongitude(),
                l.hasAltitude() ? l.getAltitude() : 0.0,
                l.hasSpeed() ? l.getSpeed() : 0f,
                l.hasBearing() ? l.getBearing() : 0f,
                l.hasAccuracy() ? l.getAccuracy() : 10f,
                l.hasAltitude() ? 1 : 0,
                l.hasSpeed() ? 1 : 0,
                l.hasBearing() ? 1 : 0,
                l.getTime());
    }

    /** Datos decodificados de un paquete. */
    static final class Fix {
        double lat, lon, alt;
        float speed, bearing, accuracy;
        boolean hasAlt, hasSpeed, hasBearing;
        long time;
    }

    static Fix decode(String s) {
        String[] p = s.trim().split(",");
        if (p.length < 11 || !PREFIX.equals(p[0])) return null;
        try {
            Fix f = new Fix();
            f.lat = Double.parseDouble(p[1]);
            f.lon = Double.parseDouble(p[2]);
            f.alt = Double.parseDouble(p[3]);
            f.speed = Float.parseFloat(p[4]);
            f.bearing = Float.parseFloat(p[5]);
            f.accuracy = Float.parseFloat(p[6]);
            f.hasAlt = "1".equals(p[7]);
            f.hasSpeed = "1".equals(p[8]);
            f.hasBearing = "1".equals(p[9]);
            f.time = Long.parseLong(p[10]);
            if (Math.abs(f.lat) > 90 || Math.abs(f.lon) > 180) return null;
            return f;
        } catch (NumberFormatException e) {
            return null;
        }
    }

    /** Direcciones de broadcast de todas las redes IPv4 activas (incluye el hotspot). */
    static List<InetAddress> broadcastAddresses() {
        List<InetAddress> out = new ArrayList<>();
        try {
            for (NetworkInterface ni : Collections.list(NetworkInterface.getNetworkInterfaces())) {
                if (!ni.isUp() || ni.isLoopback()) continue;
                for (InterfaceAddress ia : ni.getInterfaceAddresses()) {
                    InetAddress b = ia.getBroadcast();
                    if (b != null && !out.contains(b)) out.add(b);
                }
            }
        } catch (Exception ignored) {
        }
        try {
            InetAddress all = InetAddress.getByName("255.255.255.255");
            if (!out.contains(all)) out.add(all);
        } catch (Exception ignored) {
        }
        return out;
    }

    static void ensureChannel(Context c) {
        NotificationManager nm = c.getSystemService(NotificationManager.class);
        if (nm.getNotificationChannel(CHANNEL_ID) == null) {
            NotificationChannel ch = new NotificationChannel(CHANNEL_ID,
                    "GPS Carro en funcionamiento", NotificationManager.IMPORTANCE_LOW);
            ch.setShowBadge(false);
            nm.createNotificationChannel(ch);
        }
    }

    static Notification notification(Context c, String title, String text) {
        ensureChannel(c);
        Intent open = new Intent(c, MainActivity.class);
        PendingIntent pi = PendingIntent.getActivity(c, 0, open,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        return new Notification.Builder(c, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_gps)
                .setContentTitle(title)
                .setContentText(text)
                .setContentIntent(pi)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .build();
    }

    static void startInForeground(Service s, int id, Notification n) {
        if (Build.VERSION.SDK_INT >= 29) {
            s.startForeground(id, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION);
        } else {
            s.startForeground(id, n);
        }
    }

    static void updateNotification(Context c, int id, String title, String text) {
        NotificationManager nm = c.getSystemService(NotificationManager.class);
        try {
            nm.notify(id, notification(c, title, text));
        } catch (Exception ignored) {
        }
    }
}
