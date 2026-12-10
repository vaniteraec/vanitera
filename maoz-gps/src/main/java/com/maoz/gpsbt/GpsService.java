package com.maoz.gpsbt;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothServerSocket;
import android.bluetooth.BluetoothSocket;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.location.Location;
import android.location.LocationListener;
import android.location.LocationManager;
import android.os.Build;
import android.os.Bundle;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;
import android.os.SystemClock;

import java.io.InputStream;
import java.io.OutputStream;
import java.lang.reflect.Method;
import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Envía la ubicación de este celular a la pantalla del carro (launcher MAOZ) por Bluetooth, una vez por segundo.
 * Formato de cada línea: lat,lon,kmh,rumbo,precisión. Sin señal GPS manda «#» para que la radio sepa que sigue aquí.
 * No usa internet ni datos.
 *
 * 2.0: prueba varias formas de llegar a la radio (con seguridad, sin seguridad y por canal fijo), recuerda la que
 * funcionó, escucha por si la radio lo llama a él, y dice en palabras simples por qué no conecta.
 */
public class GpsService extends Service {
    static final UUID UUID_GPS = UUID.fromString("6f1c2b7e-3a4d-4c8e-9b21-7d5a0e9f4c10");
    static final UUID UUID_GPS_OPEN = UUID.fromString("6f1c2b7e-3a4d-4c8e-9b21-7d5a0e9f4c11");
    static final UUID UUID_PHONE = UUID.fromString("6f1c2b7e-3a4d-4c8e-9b21-7d5a0e9f4c12");
    static final int[] CHANNELS = {23, 24, 25};
    static final String HELLO = "MAOZ-GPS";

    static final String PREFS = "gps", K_DEV = "dev_addr", K_NAME = "dev_name", K_METHOD = "method", K_AUTO = "auto";
    static final String ACT_STOP = "com.maoz.gpsbt.STOP", ACT_CAR_GONE = "com.maoz.gpsbt.CAR_GONE", ACT_CAR_BACK = "com.maoz.gpsbt.CAR_BACK";

    /** Formas de conectar, en el orden en que se prueban (empezando por la última que funcionó). */
    static final String[] METHODS = {"seguro", "abierto", "abierto (2)", "canal 23", "canal 24", "canal 25"};

    static volatile boolean running, connected;
    static volatile String state = "Detenido", detail = "", how = "";
    static volatile Location last;
    /** 2.1: ubicación aproximada (red / «fused») mientras el GPS todavía no fija; la radio 3.5+ la usa sin velocidad. */
    static volatile Location approx;
    /** Versión del saludo de la radio («MAOZ-GPS 3» = MAOZ 3.5). */
    static volatile int peerVer;
    static volatile int sent;
    static volatile long connectedSince;
    static volatile boolean oldScreen;

    private LocationManager lm;
    private Thread worker, server;
    private PowerManager.WakeLock wake;
    private BluetoothServerSocket ss;
    private final AtomicReference<BluetoothSocket> incoming = new AtomicReference<BluetoothSocket>();
    private volatile long carGoneAt;
    private long startedAt;
    /** 2.3: cuándo se pidió la ubicación por última vez (para volver a pedirla si no llega). */
    private volatile long gpsTryAt;
    /** 2.2: por qué el GPS del celular no da ubicación (permiso aproximado, ubicación apagada…), null si nada. */
    static volatile String gpsProblem;
    private long notifAt;
    private String notifText = "";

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

    /** 2.4: la línea de este segundo, la misma que por Bluetooth (la usa la radio por Wi-Fi). */
    static String lineNow() {
        Location l = last, ap = approx;
        if (l != null && ageMs(l) < 4000) {
            float kmh = l.hasSpeed() ? Math.max(0, l.getSpeed() * 3.6f) : -1f;
            return String.format(Locale.US, "%.6f,%.6f,%.1f,%.1f,%.1f\n", l.getLatitude(), l.getLongitude(), kmh,
                    l.hasBearing() ? l.getBearing() : 0f, l.hasAccuracy() ? l.getAccuracy() : 0f);
        }
        if (ap != null && ageMs(ap) < 30000 && (!ap.hasAccuracy() || ap.getAccuracy() <= 400)) {
            return String.format(Locale.US, "%.6f,%.6f,-1,0,%.1f\n", ap.getLatitude(), ap.getLongitude(),
                    ap.hasAccuracy() ? ap.getAccuracy() : 100f);
        }
        return "#gps\n";
    }

    static int verOf(String h) {
        if (h == null || !h.startsWith(HELLO)) return 0;
        try { return Integer.parseInt(h.substring(HELLO.length()).trim()); } catch (Throwable e) { return 1; }
    }

    private final LocationListener listener = new LocationListener() {
        public void onLocationChanged(Location l) { last = l; gpsProblem = null; }
        public void onStatusChanged(String p, int st, Bundle e) { }
        // 2.3: si el GPS se vuelve a encender, se vuelve a pedir la ubicación
        public void onProviderEnabled(String p) { if (LocationManager.GPS_PROVIDER.equals(p) && running) requestGps(); }
        public void onProviderDisabled(String p) { detail = "El GPS (ubicación) del celular está apagado"; }
    };

    @Override public IBinder onBind(Intent i) { return null; }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        String act = intent == null ? null : intent.getAction();
        if (ACT_STOP.equals(act)) { stopSelf(); return START_NOT_STICKY; }
        if (ACT_CAR_GONE.equals(act)) { carGoneAt = SystemClock.elapsedRealtime(); if (!running) stopSelf(); return START_NOT_STICKY; }
        if (ACT_CAR_BACK.equals(act)) carGoneAt = 0;
        if (running) return START_STICKY;
        if (!startForegroundCompat()) { stopSelf(); return START_NOT_STICKY; }
        running = true;
        connected = false;
        sent = 0;
        state = "Iniciando…";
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
        server = new Thread(new Runnable() { public void run() { serve(); } }, "MaozGpsListen");
        server.setDaemon(true);
        server.start();
        worker = new Thread(new Runnable() { public void run() { loop(); } }, "MaozGpsSend");
        worker.start();
        // 2.4: la misma línea también por Wi-Fi (punto de acceso de este celular), para la radio
        WifiSender.start(new WifiSender.LineSource() { public String line() { return lineNow(); } });
        return START_STICKY;
    }

    /**
     * 2.3: pide la ubicación del GPS. Se llama al arrancar, cada 10 s mientras no llega ninguna, y cuando el GPS se
     * vuelve a encender. Antes solo se pedía una vez al arrancar: si el permiso llegaba después (o Android lo negaba
     * en ese momento), el celular quedaba para siempre en «buscando señal GPS» aunque Google Maps sí tuviera GPS.
     */
    private void requestGps() {
        gpsTryAt = SystemClock.elapsedRealtime();
        try {
            if (lm == null) lm = (LocationManager) getSystemService(Context.LOCATION_SERVICE);
            if (Build.VERSION.SDK_INT >= 23 && checkSelfPermission("android.permission.ACCESS_FINE_LOCATION") != android.content.pm.PackageManager.PERMISSION_GRANTED)
                throw new SecurityException("solo ubicación aproximada");
            lm.requestLocationUpdates(LocationManager.GPS_PROVIDER, 1000, 0, listener, Looper.getMainLooper());
        } catch (SecurityException e) {
            // 2.2: con «Ubicación aproximada» (Android 12+) el GPS no se puede pedir, pero la red sí: igual se manda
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
        try { if (ss != null) ss.close(); } catch (Throwable ignored) { }
        BluetoothSocket in = incoming.getAndSet(null);
        if (in != null) try { in.close(); } catch (Throwable ignored) { }
        try { if (wake != null && wake.isHeld()) wake.release(); } catch (Throwable ignored) { }
        if (worker != null) worker.interrupt();
        state = "Detenido";
        detail = "";
        super.onDestroy();
    }

    // ── envío ──

    private void loop() {
        BluetoothSocket so = null;
        OutputStream out = null;
        int fails = 0;
        while (running) {
            try {
                if (so == null) {
                    connected = false;
                    BluetoothSocket in = incoming.getAndSet(null);
                    if (in != null) {
                        so = in;
                        how = "la radio llamó al celular";
                        oldScreen = false;
                        peerVer = verOf(readHello(in, 1500));
                    } else {
                        SharedPreferences p = getSharedPreferences(PREFS, 0);
                        String addr = p.getString(K_DEV, null);
                        BluetoothAdapter bt = BluetoothAdapter.getDefaultAdapter();
                        if (bt == null) { state = "Este celular no tiene Bluetooth"; sleep(5000); continue; }
                        if (!bt.isEnabled()) { state = "Enciende el Bluetooth del celular"; detail = ""; sleep(3000); continue; }
                        if (addr == null) { state = "Elige primero la pantalla del carro"; sleep(2000); continue; }
                        state = "Buscando la pantalla «" + p.getString(K_NAME, "del carro") + "»…";
                        Attempt a = connect(this, bt.getRemoteDevice(addr), p.getInt(K_METHOD, 0), incoming);
                        if (a.socket == null) {
                            fails++;
                            state = "Sin conexión con la pantalla · reintentando";
                            detail = explain(a.error, fails);
                            if (stopIfCarGone()) return;
                            for (int i = 0; i < 15 && running && incoming.get() == null; i++) sleep(200);
                            continue;
                        }
                        so = a.socket;
                        how = a.method;
                        oldScreen = !a.hello;
                        peerVer = a.ver;
                        p.edit().putInt(K_METHOD, a.index).apply();
                    }
                    out = so.getOutputStream();
                    connected = true;
                    connectedSince = SystemClock.elapsedRealtime();
                    fails = 0;
                    carGoneAt = 0;
                    detail = oldScreen ? "La radio tiene MAOZ 3.3 o anterior: actualízala a 3.4" : "";
                }
                if (!freshGps() && SystemClock.elapsedRealtime() - gpsTryAt > 10000) requestGps();   // 2.3: vuelve a pedirlo
                Location l = last, ap = approx;
                String line;
                if (l != null && ageMs(l) < 4000) {
                    float kmh = l.hasSpeed() ? Math.max(0, l.getSpeed() * 3.6f) : (peerVer >= 3 ? -1f : 0f);
                    line = String.format(Locale.US, "%.6f,%.6f,%.1f,%.1f,%.1f\n",
                            l.getLatitude(), l.getLongitude(), kmh,
                            l.hasBearing() ? l.getBearing() : 0f, l.hasAccuracy() ? l.getAccuracy() : 0f);
                    sent++;
                    state = String.format(Locale.US, "Conectado · GPS · %.0f km/h", Math.max(0, kmh));
                } else if (peerVer >= 3 && ap != null && ageMs(ap) < 30000 && (!ap.hasAccuracy() || ap.getAccuracy() <= 400)) {
                    // sin velocidad (-1): la radio solo mueve el mapa, no toca el velocímetro
                    line = String.format(Locale.US, "%.6f,%.6f,-1,0,%.1f\n", ap.getLatitude(), ap.getLongitude(), ap.hasAccuracy() ? ap.getAccuracy() : 100f);
                    sent++;
                    state = "Conectado · ubicación aproximada (esperando señal GPS)";
                } else {
                    line = "#gps\n";
                    state = "Conectado · buscando señal GPS del celular…";
                }
                if (!oldScreen && (l == null || ageMs(l) >= 4000)) detail = whyNoGps();
                else if (detail.equals(lastWhy)) detail = "";
                out.write(line.getBytes("UTF-8"));
                out.flush();
                notifyState();
                sleep(1000);
            } catch (Throwable e) {
                try { if (so != null) so.close(); } catch (Throwable ignored) { }
                so = null;
                out = null;
                connected = false;
                if (running) { state = "Se cortó la conexión · reconectando"; detail = ""; }
                sleep(1500);
            }
        }
        try { if (so != null) so.close(); } catch (Throwable ignored) { }
    }

    private String lastWhy = "";

    /** 2.2: en palabras simples, por qué todavía no hay GPS (lo que se ve debajo del estado). */
    private String whyNoGps() {
        String w;
        if (gpsProblem != null) w = gpsProblem;
        else if (!gpsOn(this)) w = "La ubicación del celular está apagada: actívala en el menú rápido (deslizando desde arriba)";
        else if (SystemClock.elapsedRealtime() - startedAt > 90000) w = "El GPS no fija: deja el celular donde vea el cielo (tablero o parabrisas), no en el bolsillo";
        else w = "";
        lastWhy = w;
        return w;
    }

    static boolean gpsOn(Context c) {
        try {
            LocationManager m = (LocationManager) c.getSystemService(Context.LOCATION_SERVICE);
            return m.isProviderEnabled(LocationManager.GPS_PROVIDER);
        } catch (Throwable e) { return true; }
    }

    /** Con «Empezar solo al subir al carro»: si el carro se desconectó hace 2 min y no hay conexión, se detiene. */
    private boolean stopIfCarGone() {
        if (carGoneAt > 0 && SystemClock.elapsedRealtime() - carGoneAt > 120000) {
            state = "Detenido: te bajaste del carro";
            stopSelf();
            return true;
        }
        return false;
    }

    /** Escucha por si la radio (MAOZ 3.4) llama ella al celular. */
    private void serve() {
        while (running) {
            try {
                BluetoothAdapter bt = BluetoothAdapter.getDefaultAdapter();
                if (bt == null || !bt.isEnabled()) { sleep(5000); continue; }
                ss = bt.listenUsingInsecureRfcommWithServiceRecord("MAOZ GPS celular", UUID_PHONE);
                while (running) {
                    BluetoothSocket s = ss.accept();
                    if (s == null) continue;
                    if (connected) { try { s.close(); } catch (Throwable ignored) { } continue; }
                    BluetoothSocket old = incoming.getAndSet(s);
                    if (old != null) try { old.close(); } catch (Throwable ignored) { }
                }
            } catch (Throwable e) {
                try { if (ss != null) ss.close(); } catch (Throwable ignored) { }
                ss = null;
                sleep(5000);
            }
        }
    }

    // ── conexión (también la usa «Probar conexión») ──

    static final class Attempt {
        BluetoothSocket socket;
        String method = "", error = "";
        int index, ver;
        boolean hello;
    }

    /** Prueba las formas de conectar empezando por {@code first}. Para si llega una llamada de la radio. */
    static Attempt connect(Context c, BluetoothDevice d, int first, AtomicReference<BluetoothSocket> stopIf) {
        Attempt a = new Attempt();
        StringBuilder errs = new StringBuilder();
        for (int k = 0; k < METHODS.length; k++) {
            int i = (first + k) % METHODS.length;
            if (stopIf != null && stopIf.get() != null) break;
            Try t = tryOne(d, i);
            if (t.socket != null) {
                a.socket = t.socket; a.method = METHODS[i]; a.index = i; a.hello = t.hello; a.ver = t.ver;
                return a;
            }
            if (errs.length() > 0) errs.append('\n');
            errs.append(METHODS[i]).append(": ").append(t.error);
        }
        a.error = errs.toString();
        return a;
    }

    static final class Try {
        BluetoothSocket socket;
        boolean hello;
        int ver;
        String error = "";
        long ms;
    }

    /** Una forma de conectar. Por canal fijo exige el saludo de MAOZ (si no, podría ser otro servicio de la radio). */
    static Try tryOne(BluetoothDevice d, int i) {
        Try t = new Try();
        long t0 = SystemClock.elapsedRealtime();
        BluetoothSocket s = null;
        try {
            if (i == 0) s = d.createRfcommSocketToServiceRecord(UUID_GPS);
            else if (i == 1) s = d.createInsecureRfcommSocketToServiceRecord(UUID_GPS_OPEN);
            else if (i == 2) s = d.createInsecureRfcommSocketToServiceRecord(UUID_GPS);
            else s = channelSocket(d, CHANNELS[i - 3]);
            s.connect();
            String h = readHello(s, i >= 3 ? 3000 : 2000);
            t.hello = h != null && h.startsWith(HELLO);
            t.ver = verOf(h);
            if (i >= 3 && !t.hello) throw new java.io.IOException("ese canal no es MAOZ");
            t.socket = s;
        } catch (Throwable e) {
            if (s != null) try { s.close(); } catch (Throwable ignored) { }
            Throwable c = e instanceof java.lang.reflect.InvocationTargetException && e.getCause() != null ? e.getCause() : e;
            t.error = c.getClass().getSimpleName() + (c.getMessage() != null ? ": " + c.getMessage() : "");
        }
        t.ms = SystemClock.elapsedRealtime() - t0;
        return t;
    }

    /** Conexión directa a un número de canal, sin buscar el servicio (métodos ocultos de Android, por reflexión). */
    private static BluetoothSocket channelSocket(BluetoothDevice d, int ch) throws Exception {
        try {
            Method m = d.getClass().getMethod("createInsecureRfcommSocket", int.class);
            return (BluetoothSocket) m.invoke(d, ch);
        } catch (NoSuchMethodException e) {
            Method m = d.getClass().getMethod("createRfcommSocket", int.class);
            return (BluetoothSocket) m.invoke(d, ch);
        }
    }

    /** Lee el saludo de la radio si llega en {@code ms}; null si no saludó (MAOZ 3.3 o anterior no saluda). */
    private static String readHello(BluetoothSocket s, long ms) {
        try {
            InputStream in = s.getInputStream();
            StringBuilder sb = new StringBuilder();
            long end = SystemClock.elapsedRealtime() + ms;
            while (SystemClock.elapsedRealtime() < end) {
                while (in.available() > 0) {
                    int b = in.read();
                    if (b < 0 || b == '\n') return sb.toString().trim();
                    sb.append((char) b);
                    if (sb.length() > 64) return sb.toString();
                }
                sleep(50);
            }
            return sb.length() > 0 ? sb.toString() : null;
        } catch (Throwable e) {
            return null;
        }
    }

    /** El error técnico en palabras simples, con qué hacer. */
    static String explain(String err, int fails) {
        String e = err == null ? "" : err.toLowerCase(Locale.US);
        if (e.contains("securityexception") || e.contains("permission"))
            return "Falta el permiso «Dispositivos cercanos» (Bluetooth). Ábrelo en Ajustes → Apps → GPS Android → Permisos.";
        if (e.contains("discovery") || e.contains("read failed") || e.contains("ret: -1") || e.contains("refused") || e.contains("no es maoz"))
            return "La radio responde, pero MAOZ no la está escuchando por ahí. Revisa en la radio que MAOZ 3.4 esté instalado y abierto, "
                    + "y que el nombre que elegiste sea el que muestra MAOZ en Ajustes → MAOZ → GPS del celular. Toca «Probar conexión» para más detalle.";
        if (e.contains("timeout") || e.contains("timed out") || e.contains("host is down") || e.contains("unreachable"))
            return "La radio no responde. ¿Está encendida, con Bluetooth, y elegiste la correcta?";
        return fails >= 3 ? "Toca «Probar conexión» y mándale una foto del resultado a Claude." : "";
    }

    static boolean isCar(BluetoothDevice d, SharedPreferences p) {
        if (d == null) return false;
        if (d.getAddress().equals(p.getString(K_DEV, null))) return true;
        try {
            int dc = d.getBluetoothClass().getDeviceClass();
            return dc == android.bluetooth.BluetoothClass.Device.AUDIO_VIDEO_CAR_AUDIO
                    || dc == android.bluetooth.BluetoothClass.Device.AUDIO_VIDEO_HANDSFREE;
        } catch (Throwable e) {
            return false;
        }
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
        String t = connected ? "Conectado a la pantalla · " + (freshGps()
                ? String.format(Locale.US, "%.0f km/h", Math.max(0, last.getSpeed() * 3.6f)) : "esperando señal GPS") : state;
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
            Notification n = build("Buscando la pantalla del carro…");
            if (Build.VERSION.SDK_INT >= 29) startForeground(1, n, android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION);
            else startForeground(1, n);
            return true;
        } catch (Throwable e) {
            state = "Android no dejó empezar: abre GPS Android y toca Iniciar";
            return false;
        }
    }
}
