package com.maoz.gpsbt;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.location.Location;
import android.location.LocationListener;
import android.location.LocationManager;
import android.os.Build;
import android.os.Bundle;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;
import android.os.SystemClock;

import java.util.Locale;

/**
 * Envía la ubicación de este celular a la radio MAOZ por Wi-Fi, una vez por segundo.
 * La radio se une al punto de acceso de este celular (Zona Wi-Fi) y lee la línea por el puerto 8765.
 * Formato de cada línea: lat,lon,kmh,rumbo,precisión. Sin señal GPS manda «#gps».
 *
 * 2.6: solo Wi-Fi. Se quitó el envío por Bluetooth. No usa internet: el GPS viaja solo entre este celular y la radio.
 */
public class GpsService extends Service {
    static final String ACT_STOP = "com.maoz.gpsbt.STOP";

    static volatile boolean running, connected;
    static volatile String state = "Detenido", detail = "";
    static volatile Location last;
    /** Ubicación aproximada (red / «fused») mientras el GPS todavía no fija. */
    static volatile Location approx;
    static volatile int sent;
    static volatile long connectedSince;
    /** Por qué el GPS del celular no da ubicación (permiso aproximado, ubicación apagada…), null si nada. */
    static volatile String gpsProblem;

    private LocationManager lm;
    private Thread monitor;
    private PowerManager.WakeLock wake;
    private long startedAt;
    /** Cuándo se pidió la ubicación por última vez (para volver a pedirla si no llega). */
    private volatile long gpsTryAt;
    private long notifAt;
    private String notifText = "";
    private boolean wasConnected;

    private final LocationListener approxListener = new LocationListener() {
        public void onLocationChanged(Location l) { approx = l; }
        public void onStatusChanged(String p, int st, Bundle e) { }
        public void onProviderEnabled(String p) { }
        public void onProviderDisabled(String p) { }
    };

    /** Edad de una ubicación medida con el reloj del arranque (no le afecta que cambie la hora del celular). */
    static long ageMs(Location l) {
        if (l == null) return Long.MAX_VALUE;
        if (Build.VERSION.SDK_INT >= 17 && l.getElapsedRealtimeNanos() > 0)
            return (SystemClock.elapsedRealtimeNanos() - l.getElapsedRealtimeNanos()) / 1000000L;
        return Math.abs(System.currentTimeMillis() - l.getTime());
    }

    static boolean freshGps() { return ageMs(last) < 4000; }

    /** La línea de este segundo: la que la radio lee por Wi-Fi. */
    static String lineNow() {
        Location l = last, ap = approx;
        if (l != null && ageMs(l) < 4000) {
            float kmh = l.hasSpeed() ? Math.max(0, l.getSpeed() * 3.6f) : -1f;
            return String.format(Locale.US, "%.6f,%.6f,%.1f,%.1f,%.1f\n", l.getLatitude(), l.getLongitude(), kmh,
                    l.hasBearing() ? l.getBearing() : 0f, l.hasAccuracy() ? l.getAccuracy() : 0f);
        }
        if (approxOk(ap)) {
            return String.format(Locale.US, "%.6f,%.6f,-1,0,%.1f\n", ap.getLatitude(), ap.getLongitude(),
                    ap.hasAccuracy() ? ap.getAccuracy() : 100f);
        }
        return "#gps\n";
    }

    /** Ubicación aproximada reciente y no demasiado imprecisa: se manda sin velocidad (-1). */
    static boolean approxOk(Location ap) {
        return ap != null && ageMs(ap) < 30000 && (!ap.hasAccuracy() || ap.getAccuracy() <= 400);
    }

    private final LocationListener listener = new LocationListener() {
        public void onLocationChanged(Location l) { last = l; gpsProblem = null; }
        public void onStatusChanged(String p, int st, Bundle e) { }
        // si el GPS se vuelve a encender, se vuelve a pedir la ubicación
        public void onProviderEnabled(String p) { if (LocationManager.GPS_PROVIDER.equals(p) && running) requestGps(); }
        public void onProviderDisabled(String p) { detail = "El GPS (ubicación) del celular está apagado"; }
    };

    @Override public IBinder onBind(Intent i) { return null; }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null && ACT_STOP.equals(intent.getAction())) { stopSelf(); return START_NOT_STICKY; }
        if (running) return START_STICKY;
        if (!startForegroundCompat()) { stopSelf(); return START_NOT_STICKY; }
        running = true;
        connected = false;
        wasConnected = false;
        sent = 0;
        last = null;
        approx = null;
        state = "Esperando a la radio por Wi-Fi";
        detail = "";
        try {
            wake = ((PowerManager) getSystemService(Context.POWER_SERVICE)).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "maoz:gps");
            wake.acquire(12 * 3600 * 1000L);   // con la pantalla apagada el envío sigue cada segundo
        } catch (Throwable ignored) { }
        lm = (LocationManager) getSystemService(Context.LOCATION_SERVICE);
        startedAt = SystemClock.elapsedRealtime();
        gpsProblem = null;
        requestGps();
        // mientras el GPS fija (adentro, en el parqueadero) va la ubicación aproximada del propio celular
        for (String pv : new String[]{"fused", LocationManager.NETWORK_PROVIDER}) {
            try {
                if (lm.getAllProviders().contains(pv)) { lm.requestLocationUpdates(pv, 2000, 0, approxListener, Looper.getMainLooper()); break; }
            } catch (Throwable ignored) { }
        }
        WifiSender.start(new WifiSender.LineSource() { public String line() { return lineNow(); } });
        monitor = new Thread(new Runnable() { public void run() { monitorLoop(); } }, "MaozGpsMonitor");
        monitor.setDaemon(true);
        monitor.start();
        return START_STICKY;
    }

    /**
     * Pide la ubicación del GPS. Se llama al arrancar, cada 10 s mientras no llega ninguna, y cuando el GPS se
     * vuelve a encender (si el permiso llega después, el celular no se queda para siempre en «buscando»).
     */
    private void requestGps() {
        gpsTryAt = SystemClock.elapsedRealtime();
        try {
            if (lm == null) lm = (LocationManager) getSystemService(Context.LOCATION_SERVICE);
            if (Build.VERSION.SDK_INT >= 23 && checkSelfPermission("android.permission.ACCESS_FINE_LOCATION") != android.content.pm.PackageManager.PERMISSION_GRANTED)
                throw new SecurityException("solo ubicación aproximada");
            lm.requestLocationUpdates(LocationManager.GPS_PROVIDER, 1000, 0, listener, Looper.getMainLooper());
        } catch (SecurityException e) {
            // con «Ubicación aproximada» (Android 12+) el GPS no se puede pedir, pero la red sí: igual se manda
            gpsProblem = "Activa «Usar ubicación precisa» para GPS Android (Ajustes → Apps → GPS Android → Permisos → Ubicación)";
        } catch (Throwable e) {
            gpsProblem = "Este celular no tiene GPS";
        }
    }

    @Override public void onDestroy() {
        WifiSender.stop();
        running = false;
        connected = false;
        try { if (lm != null) lm.removeUpdates(listener); } catch (Throwable ignored) { }
        try { if (lm != null) lm.removeUpdates(approxListener); } catch (Throwable ignored) { }
        approx = null;
        try { if (wake != null && wake.isHeld()) wake.release(); } catch (Throwable ignored) { }
        if (monitor != null) monitor.interrupt();
        state = "Detenido";
        detail = "";
        super.onDestroy();
    }

    /** Cada segundo mira si la radio está conectada por Wi-Fi y arma el texto de la pantalla y de la notificación. */
    private void monitorLoop() {
        while (running) {
            boolean radio = WifiSender.connected();
            if (radio && !wasConnected) connectedSince = SystemClock.elapsedRealtime();
            wasConnected = radio;
            connected = radio;
            if (radio) sent++;
            if (!freshGps() && SystemClock.elapsedRealtime() - gpsTryAt > 10000) requestGps();   // vuelve a pedirla
            Location l = last, ap = approx;
            if (radio) {
                if (l != null && ageMs(l) < 4000) {
                    state = l.hasSpeed() ? String.format(Locale.US, "Conectado · GPS · %.0f km/h", Math.max(0, l.getSpeed() * 3.6f)) : "Conectado · GPS";
                    detail = "";
                } else {
                    state = approxOk(ap) ? "Conectado · ubicación aproximada (esperando señal GPS)" : "Conectado · buscando señal GPS del celular…";
                    detail = whyNoGps();
                }
            } else if (WifiSender.status.startsWith("Wi-Fi:")) {
                state = "No se pudo abrir el Wi-Fi del celular · reintentando";
                detail = "Apaga y vuelve a encender el punto de acceso del celular. Si sigue igual, toca «Detener envío» e «Iniciar envío».";
            } else {
                state = "Esperando a la radio por Wi-Fi";
                detail = "En la radio, conéctate al Wi-Fi de este celular (solo la primera vez).";
            }
            notifyState();
            sleep(1000);
        }
    }

    /** En palabras simples, por qué todavía no hay GPS (lo que se ve debajo del estado). */
    private String whyNoGps() {
        if (gpsProblem != null) return gpsProblem;
        if (!gpsOn(this)) return "La ubicación del celular está apagada: actívala en el menú rápido (deslizando desde arriba)";
        if (SystemClock.elapsedRealtime() - startedAt > 90000) return "El GPS no fija: deja el celular donde vea el cielo (tablero o parabrisas), no en el bolsillo";
        return "";
    }

    static boolean gpsOn(Context c) {
        try {
            LocationManager m = (LocationManager) c.getSystemService(Context.LOCATION_SERVICE);
            return m.isProviderEnabled(LocationManager.GPS_PROVIDER);
        } catch (Throwable e) { return true; }
    }

    private static void sleep(long ms) {
        try { Thread.sleep(ms); } catch (InterruptedException ignored) { }
    }

    // ── notificación ──

    private Notification build(String text) {
        Intent open = new Intent(this, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        int fl = Build.VERSION.SDK_INT >= 23 ? PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT : PendingIntent.FLAG_UPDATE_CURRENT;
        PendingIntent pOpen = PendingIntent.getActivity(this, 1, open, fl);
        PendingIntent pStop = PendingIntent.getService(this, 2, new Intent(this, GpsService.class).setAction(ACT_STOP), fl);
        Notification.Builder b = Build.VERSION.SDK_INT >= 26 ? new Notification.Builder(this, "gps") : new Notification.Builder(this);
        b.setContentTitle("GPS Android").setContentText(text).setSmallIcon(android.R.drawable.ic_menu_mylocation)
                .setOngoing(true).setOnlyAlertOnce(true).setContentIntent(pOpen)
                .addAction(android.R.drawable.ic_menu_close_clear_cancel, "Detener", pStop);
        return b.build();
    }

    private void notifyState() {
        String t = state;
        long now = SystemClock.elapsedRealtime();
        if (t.equals(notifText) || now - notifAt < 5000) return;
        notifText = t;
        notifAt = now;
        try { ((NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE)).notify(1, build(t)); } catch (Throwable ignored) { }
    }

    private boolean startForegroundCompat() {
        try {
            if (Build.VERSION.SDK_INT >= 26) {
                NotificationManager nm = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
                nm.createNotificationChannel(new NotificationChannel("gps", "Ubicación para MAOZ", NotificationManager.IMPORTANCE_LOW));
            }
            Notification n = build("Esperando a la radio por Wi-Fi…");
            if (Build.VERSION.SDK_INT >= 29) startForeground(1, n, android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION);
            else startForeground(1, n);
            return true;
        } catch (Throwable e) {
            state = "Android no dejó empezar: abre GPS Android y toca Iniciar";
            return false;
        }
    }
}
