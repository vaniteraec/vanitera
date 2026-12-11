package ec.mao.gpscarro;

import android.Manifest;
import android.app.Service;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.location.Location;
import android.location.LocationListener;
import android.location.LocationManager;
import android.os.Bundle;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.IBinder;
import android.os.PowerManager;
import android.os.SystemClock;

import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Modo EMISOR (teléfono): lee el GPS y envía la ubicación cada segundo a las
 * radios conectadas al hotspot.
 */
public class SenderService extends Service {
    private static final int NOTIF_ID = 1;

    private LocationManager lm;
    private HandlerThread thread;
    private Handler handler;
    private DatagramSocket socket;
    private Thread listenThread;
    private PowerManager.WakeLock wakeLock;
    private volatile boolean active;

    private volatile Location lastGps;
    private volatile Location lastAny;
    private volatile long lastGpsElapsed;
    private long sentCount;
    private long lastNotif;

    /** Radios que saludaron: dirección -> último saludo (elapsedRealtime). */
    private final Map<InetAddress, Long> radios = new ConcurrentHashMap<>();

    private final LocationListener gpsListener = new SimpleListener() {
        @Override public void onLocationChanged(Location l) {
            lastGps = l;
            lastAny = l;
            lastGpsElapsed = SystemClock.elapsedRealtime();
        }
    };

    private final LocationListener netListener = new SimpleListener() {
        @Override public void onLocationChanged(Location l) {
            // Solo se usa mientras el GPS todavía no tiene señal.
            if (SystemClock.elapsedRealtime() - lastGpsElapsed > 5000) lastAny = l;
        }
    };

    private final Runnable tick = new Runnable() {
        @Override public void run() {
            if (!active) return;
            sendNow();
            handler.postDelayed(this, 1000);
        }
    };

    @Override public IBinder onBind(Intent intent) { return null; }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        try {
            Common.startInForeground(this, NOTIF_ID,
                    Common.notification(this, "GPS Carro: enviando ubicación", "Iniciando..."));
        } catch (Exception e) {
            Common.status = "Android no dejó iniciar el servicio: " + e.getMessage();
            stopSelf();
            return START_NOT_STICKY;
        }
        if (active) return START_STICKY;

        if (checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION)
                != PackageManager.PERMISSION_GRANTED) {
            Common.status = "Falta el permiso de ubicación";
            stopSelf();
            return START_NOT_STICKY;
        }

        active = true;
        Common.running = true;
        Common.status = "Buscando señal GPS...";
        Common.detail = "";

        PowerManager pm = getSystemService(PowerManager.class);
        wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "gpscarro:emisor");
        wakeLock.acquire();

        thread = new HandlerThread("gpscarro-emisor");
        thread.start();
        handler = new Handler(thread.getLooper());

        lm = getSystemService(LocationManager.class);
        try {
            lm.requestLocationUpdates(LocationManager.GPS_PROVIDER, 1000, 0, gpsListener, thread.getLooper());
        } catch (Exception e) {
            Common.status = "No se pudo abrir el GPS: " + e.getMessage();
        }
        try {
            if (lm.isProviderEnabled(LocationManager.NETWORK_PROVIDER)) {
                lm.requestLocationUpdates(LocationManager.NETWORK_PROVIDER, 2000, 0, netListener, thread.getLooper());
            }
        } catch (Exception ignored) {
        }

        openSocket();
        handler.post(tick);
        return START_STICKY;
    }

    private void openSocket() {
        try {
            socket = new DatagramSocket(null);
            socket.setReuseAddress(true);
            socket.setBroadcast(true);
            socket.bind(new InetSocketAddress(Common.SENDER_PORT));
        } catch (Exception e) {
            Common.status = "Error de red: " + e.getMessage();
            return;
        }
        listenThread = new Thread(() -> {
            byte[] buf = new byte[256];
            while (active) {
                try {
                    DatagramPacket p = new DatagramPacket(buf, buf.length);
                    socket.receive(p);
                    String msg = new String(p.getData(), 0, p.getLength(), StandardCharsets.UTF_8);
                    if (msg.startsWith(Common.HELLO)) {
                        radios.put(p.getAddress(), SystemClock.elapsedRealtime());
                    }
                } catch (Exception e) {
                    if (!active) break;
                    SystemClock.sleep(200);
                }
            }
        }, "gpscarro-escucha");
        listenThread.start();
    }

    private void sendNow() {
        // Olvida radios que no saludan hace más de 15 s.
        long now = SystemClock.elapsedRealtime();
        for (Iterator<Map.Entry<InetAddress, Long>> it = radios.entrySet().iterator(); it.hasNext(); ) {
            if (now - it.next().getValue() > 15000) it.remove();
        }

        Location l = lastAny;
        boolean gpsOk = now - lastGpsElapsed < 5000;
        if (l == null) {
            Common.status = "Buscando señal GPS...";
            Common.detail = "Radios conectadas: " + radios.size();
            maybeNotify("Buscando señal GPS", "Radios conectadas: " + radios.size());
            return;
        }

        if (socket != null) {
            byte[] data = Common.encode(l).getBytes(StandardCharsets.UTF_8);
            for (InetAddress a : radios.keySet()) send(data, a);
            List<InetAddress> bcast = Common.broadcastAddresses();
            for (InetAddress b : bcast) send(data, b);
            sentCount++;
        }

        String fuente = gpsOk ? "GPS" : "red (sin GPS todavía)";
        Common.status = radios.isEmpty()
                ? "Enviando ubicación (esperando a la radio)"
                : "Enviando a " + radios.size() + (radios.size() == 1 ? " radio" : " radios");
        Common.detail = String.format(Locale.US,
                "Fuente: %s\nLat %.6f  Lon %.6f\nPrecisión: %.0f m   Velocidad: %.0f km/h\nPaquetes enviados: %d",
                fuente, l.getLatitude(), l.getLongitude(),
                l.hasAccuracy() ? l.getAccuracy() : 0f,
                l.hasSpeed() ? l.getSpeed() * 3.6f : 0f, sentCount);
        maybeNotify(Common.status, String.format(Locale.US, "Precisión %.0f m · %s",
                l.hasAccuracy() ? l.getAccuracy() : 0f, fuente));
    }

    private void send(byte[] data, InetAddress a) {
        try {
            socket.send(new DatagramPacket(data, data.length, a, Common.RECEIVER_PORT));
        } catch (Exception ignored) {
        }
    }

    private void maybeNotify(String title, String text) {
        long now = SystemClock.elapsedRealtime();
        if (now - lastNotif < 5000) return;
        lastNotif = now;
        Common.updateNotification(this, NOTIF_ID, title, text);
    }

    @Override
    public void onDestroy() {
        active = false;
        Common.running = false;
        Common.status = "Detenido";
        Common.detail = "";
        try { if (lm != null) { lm.removeUpdates(gpsListener); lm.removeUpdates(netListener); } } catch (Exception ignored) {}
        try { if (socket != null) socket.close(); } catch (Exception ignored) {}
        if (handler != null) handler.removeCallbacksAndMessages(null);
        if (thread != null) thread.quitSafely();
        if (wakeLock != null && wakeLock.isHeld()) wakeLock.release();
        super.onDestroy();
    }

    /** LocationListener con métodos vacíos para Android 8 (que exige implementarlos). */
    abstract static class SimpleListener implements LocationListener {
        @Override public void onStatusChanged(String provider, int status, Bundle extras) {}
        @Override public void onProviderEnabled(String provider) {}
        @Override public void onProviderDisabled(String provider) {}
    }
}
