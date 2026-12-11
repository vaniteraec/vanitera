package ec.mao.gpscarro;

import android.app.Service;
import android.content.Intent;
import android.location.Criteria;
import android.location.Location;
import android.location.LocationManager;
import android.net.DhcpInfo;
import android.net.wifi.WifiManager;
import android.os.Build;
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
import java.util.Locale;

/**
 * Modo RECEPTOR (radio del carro): recibe la ubicación del teléfono y la publica
 * como ubicación simulada, para que Waze, Maps y el navegador de la radio la usen.
 */
public class ReceiverService extends Service {
    private static final int NOTIF_ID = 2;
    private static final String[] PROVIDERS = {LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER};

    private LocationManager lm;
    private HandlerThread thread;
    private Handler handler;
    private DatagramSocket socket;
    private Thread listenThread;
    private WifiManager.MulticastLock mlock;
    private PowerManager.WakeLock wakeLock;
    private volatile boolean active;
    private volatile boolean mockOk;
    private volatile String mockError = "";

    private volatile Common.Fix lastFix;
    private volatile long lastFixElapsed;
    private volatile InetAddress phone;
    private long received;
    private long lastNotif;

    private final Runnable tick = new Runnable() {
        @Override public void run() {
            if (!active) return;
            sayHello();
            pushMock();
            refreshStatus();
            handler.postDelayed(this, 1000);
        }
    };

    @Override public IBinder onBind(Intent intent) { return null; }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        Common.startInForeground(this, NOTIF_ID,
                Common.notification(this, "GPS Carro: recibiendo ubicación", "Iniciando..."));
        if (active) return START_STICKY;
        active = true;
        Common.running = true;
        Common.status = "Esperando al teléfono...";
        Common.detail = "";

        WifiManager wm = (WifiManager) getApplicationContext().getSystemService(WIFI_SERVICE);
        try {
            mlock = wm.createMulticastLock("gpscarro");
            mlock.setReferenceCounted(false);
            mlock.acquire();
        } catch (Exception ignored) {
        }
        PowerManager pm = getSystemService(PowerManager.class);
        wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "gpscarro:receptor");
        wakeLock.acquire();

        lm = getSystemService(LocationManager.class);
        setupMock();

        thread = new HandlerThread("gpscarro-receptor");
        thread.start();
        handler = new Handler(thread.getLooper());

        openSocket();
        handler.post(tick);
        return START_STICKY;
    }

    private void setupMock() {
        mockOk = false;
        int ok = 0;
        for (String p : PROVIDERS) {
            try {
                try { lm.removeTestProvider(p); } catch (Exception ignored) {}
                lm.addTestProvider(p, false, false, false, false, true, true, true,
                        Criteria.POWER_LOW, Criteria.ACCURACY_FINE);
                lm.setTestProviderEnabled(p, true);
                ok++;
            } catch (SecurityException e) {
                mockError = "Falta elegir GPS Carro como \"app de ubicación simulada\" en Opciones de desarrollador";
            } catch (Exception e) {
                if (LocationManager.GPS_PROVIDER.equals(p)) mockError = "Error de ubicación simulada: " + e.getMessage();
            }
        }
        mockOk = ok > 0;
        if (mockOk) mockError = "";
    }

    private void openSocket() {
        try {
            socket = new DatagramSocket(null);
            socket.setReuseAddress(true);
            socket.setBroadcast(true);
            socket.bind(new InetSocketAddress(Common.RECEIVER_PORT));
        } catch (Exception e) {
            Common.status = "Error de red: " + e.getMessage();
            return;
        }
        listenThread = new Thread(() -> {
            byte[] buf = new byte[512];
            while (active) {
                try {
                    DatagramPacket p = new DatagramPacket(buf, buf.length);
                    socket.receive(p);
                    String msg = new String(p.getData(), 0, p.getLength(), StandardCharsets.UTF_8);
                    Common.Fix f = Common.decode(msg);
                    if (f != null) {
                        phone = p.getAddress();
                        boolean first = lastFix == null;
                        lastFix = f;
                        lastFixElapsed = SystemClock.elapsedRealtime();
                        received++;
                        if (first || handler == null) continue;
                        handler.post(this::pushMock);
                    }
                } catch (Exception e) {
                    if (!active) break;
                    SystemClock.sleep(200);
                }
            }
        }, "gpscarro-escucha");
        listenThread.start();
    }

    /** Saluda al teléfono para que sepa a dónde enviar (además del broadcast). */
    private void sayHello() {
        if (socket == null) return;
        byte[] data = Common.HELLO.getBytes(StandardCharsets.UTF_8);
        try {
            InetAddress gw = gateway();
            if (gw != null) socket.send(new DatagramPacket(data, data.length, gw, Common.SENDER_PORT));
        } catch (Exception ignored) {
        }
        try {
            InetAddress ph = phone;
            if (ph != null) socket.send(new DatagramPacket(data, data.length, ph, Common.SENDER_PORT));
        } catch (Exception ignored) {
        }
        for (InetAddress b : Common.broadcastAddresses()) {
            try {
                socket.send(new DatagramPacket(data, data.length, b, Common.SENDER_PORT));
            } catch (Exception ignored) {
            }
        }
    }

    @SuppressWarnings("deprecation")
    private InetAddress gateway() {
        try {
            WifiManager wm = (WifiManager) getApplicationContext().getSystemService(WIFI_SERVICE);
            DhcpInfo d = wm.getDhcpInfo();
            if (d == null || d.gateway == 0) return null;
            int g = d.gateway;
            byte[] b = {(byte) (g & 0xff), (byte) ((g >> 8) & 0xff), (byte) ((g >> 16) & 0xff), (byte) ((g >> 24) & 0xff)};
            return InetAddress.getByAddress(b);
        } catch (Exception e) {
            return null;
        }
    }

    private void pushMock() {
        Common.Fix f = lastFix;
        if (f == null) return;
        // Si el teléfono dejó de enviar hace más de 30 s, no inventa ubicaciones.
        if (SystemClock.elapsedRealtime() - lastFixElapsed > 30000) return;
        if (!mockOk) setupMock();
        if (!mockOk) return;
        for (String p : PROVIDERS) {
            try {
                Location l = new Location(p);
                l.setLatitude(f.lat);
                l.setLongitude(f.lon);
                if (f.hasAlt) l.setAltitude(f.alt);
                if (f.hasSpeed) l.setSpeed(f.speed);
                if (f.hasBearing) l.setBearing(f.bearing);
                l.setAccuracy(f.accuracy > 0 ? f.accuracy : 5f);
                if (Build.VERSION.SDK_INT >= 26) {
                    l.setVerticalAccuracyMeters(f.accuracy > 0 ? f.accuracy * 1.5f : 8f);
                    if (f.hasSpeed) l.setSpeedAccuracyMetersPerSecond(0.5f);
                    if (f.hasBearing) l.setBearingAccuracyDegrees(5f);
                }
                l.setTime(System.currentTimeMillis());
                l.setElapsedRealtimeNanos(SystemClock.elapsedRealtimeNanos());
                lm.setTestProviderLocation(p, l);
            } catch (SecurityException e) {
                mockOk = false;
                mockError = "Falta elegir GPS Carro como \"app de ubicación simulada\" en Opciones de desarrollador";
                return;
            } catch (Exception ignored) {
            }
        }
    }

    private void refreshStatus() {
        Common.Fix f = lastFix;
        long age = SystemClock.elapsedRealtime() - lastFixElapsed;
        String st;
        if (!mockOk) {
            st = "Atención: " + mockError;
        } else if (f == null) {
            st = "Esperando al teléfono... (¿la radio está conectada al hotspot?)";
        } else if (age > 5000) {
            st = "Sin datos del teléfono hace " + (age / 1000) + " s";
        } else {
            st = "Recibiendo GPS del teléfono";
        }
        Common.status = st;
        InetAddress gw = gateway();
        Common.detail = f == null
                ? "Puerta de enlace Wi-Fi: " + (gw == null ? "sin Wi-Fi" : gw.getHostAddress())
                : String.format(Locale.US,
                "Teléfono: %s\nLat %.6f  Lon %.6f\nPrecisión: %.0f m   Velocidad: %.0f km/h\nPaquetes recibidos: %d",
                phone == null ? "?" : phone.getHostAddress(), f.lat, f.lon, f.accuracy,
                f.hasSpeed ? f.speed * 3.6f : 0f, received);
        long now = SystemClock.elapsedRealtime();
        if (now - lastNotif > 5000) {
            lastNotif = now;
            Common.updateNotification(this, NOTIF_ID, "GPS Carro (radio)", st);
        }
    }

    @Override
    public void onDestroy() {
        active = false;
        Common.running = false;
        Common.status = "Detenido";
        Common.detail = "";
        try { if (socket != null) socket.close(); } catch (Exception ignored) {}
        if (handler != null) handler.removeCallbacksAndMessages(null);
        if (thread != null) thread.quitSafely();
        if (lm != null) {
            for (String p : PROVIDERS) {
                try { lm.removeTestProvider(p); } catch (Exception ignored) {}
            }
        }
        try { if (mlock != null && mlock.isHeld()) mlock.release(); } catch (Exception ignored) {}
        if (wakeLock != null && wakeLock.isHeld()) wakeLock.release();
        super.onDestroy();
    }
}
