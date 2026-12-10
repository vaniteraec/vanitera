package com.stradaos.launcher;

import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothClass;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothServerSocket;
import android.bluetooth.BluetoothSocket;
import android.content.Context;
import android.location.Location;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;

/**
 * Recibe la ubicación en tiempo real de un celular Android por Bluetooth (app «MAOZ GPS»).
 * Cada línea es: lat,lon,velocidad_kmh,rumbo,precision_m. Las líneas que empiezan con «#» solo mantienen viva la
 * conexión. Si llega una posición de este canal en los últimos 5 segundos, el GPS de la pantalla se ignora, así el
 * mapa y la velocidad siguen el celular.
 *
 * MAOZ 3.4: en 3.2/3.3 el canal se abría una sola vez al mostrar el inicio; si el Bluetooth de la radio arrancaba
 * después (al encender el carro) o se reiniciaba, la radio dejaba de escuchar para siempre y el celular decía
 * «Sin conexión con la pantalla». Ahora un vigilante reabre el canal cuando hace falta y escucha de tres formas
 * (con seguridad, sin seguridad y en un canal fijo sin SDP), y además la radio llama ella misma al celular.
 * Al conectar, la radio saluda con {@link #HELLO} para que el celular sepa que llegó a MAOZ.
 */
final class BtGps {
    private BtGps() { }

    /** Canal con seguridad (el de 3.2/3.3, el celular viejo lo busca por este). */
    static final UUID UUID_GPS = UUID.fromString("6f1c2b7e-3a4d-4c8e-9b21-7d5a0e9f4c10");
    /** Canal sin seguridad (para radios cuyo Bluetooth no acepta la conexión cifrada). */
    static final UUID UUID_GPS_OPEN = UUID.fromString("6f1c2b7e-3a4d-4c8e-9b21-7d5a0e9f4c11");
    /** Lo que escucha la app del celular: la radio lo llama ahí. */
    static final UUID UUID_PHONE = UUID.fromString("6f1c2b7e-3a4d-4c8e-9b21-7d5a0e9f4c12");
    /** Canales RFCOMM fijos (sin SDP), por si la radio no publica el servicio. El celular los prueba en este orden. */
    static final int[] CHANNELS = {23, 24, 25};
    static final String HELLO = "MAOZ-GPS 3";   // 3 = MAOZ 3.5: entiende ubicaciones sin velocidad (kmh -1)

    private static final Handler ui = new Handler(Looper.getMainLooper());

    /** Última posición llegada por Bluetooth (elapsedRealtime), 0 si nunca. */
    static volatile long lastFix, lastApprox;
    /** Texto de estado corto (diagnóstico del mapa y ajustes). */
    static volatile String status = "apagado";
    /** Por dónde está escuchando la radio, p. ej. «seguro, abierto, canal 23». */
    static volatile String listening = "";
    /** Último problema al abrir o usar el canal. */
    static volatile String lastErr = "";
    /** Con quién está conectado y cómo. */
    static volatile String peer, how;
    static volatile long connectedAt, lastLine, lastOutTry;
    static volatile String lastOutResult = "";
    static volatile int sessions, lines;

    private static volatile boolean running;
    private static volatile Main main;
    private static Context app;
    static final List<BluetoothServerSocket> servers = new ArrayList<BluetoothServerSocket>();
    private static volatile BluetoothSocket active;
    private static volatile boolean reopen, triedEnable;
    private static volatile long droppedAt;
    private static Thread sup;

    static boolean fresh() { return lastFix > 0 && SystemClock.elapsedRealtime() - lastFix < 5000; }
    static boolean connected() { return active != null; }

    static synchronized void start(final Main a) {
        main = a;
        app = a.getApplicationContext();
        if (running) return;
        running = true;
        status = "abriendo el canal…";
        sup = new Thread(new Runnable() { public void run() { supervise(); } }, "MaozBtGps");
        sup.setDaemon(true);
        sup.start();
    }

    /** El Main nuevo (tras recrearse) recibe las posiciones; el viejo deja de recibirlas. */
    static void attach(Main a) { if (a != null) { main = a; app = a.getApplicationContext(); } }

    static void detach(Main a) { if (main == a) main = null; }

    static synchronized void stop() {
        running = false;
        closeServers();
        closeActive();
        status = "apagado";
        listening = "";
    }

    /** Cierra y vuelve a abrir todo (botón «Reintentar» de los ajustes). */
    static void restart() {
        reopen = true;
        triedEnable = false;
        closeActive();
        lastOutTry = 0;
    }

    // ── vigilante ──

    private static void supervise() {
        while (running) {
            try {
                BluetoothAdapter bt = BluetoothAdapter.getDefaultAdapter();
                if (bt == null) {
                    closeServers();
                    status = "esta radio no deja usar su Bluetooth a las apps";
                    sleep(30000);
                    continue;
                }
                if (!bt.isEnabled()) {
                    closeServers();
                    status = "el Bluetooth de la radio está apagado";
                    if (!triedEnable) {   // una vez por arranque: si luego lo apagas a propósito, se respeta
                        triedEnable = true;
                        try { bt.enable(); status = "encendiendo el Bluetooth de la radio…"; } catch (Throwable ignored) { }
                    }
                    sleep(3000);
                    continue;
                }
                if (reopen || serverCount() == 0) {
                    reopen = false;
                    closeServers();
                    openServers(bt);
                    if (serverCount() == 0) { status = "no se pudo abrir el canal (" + lastErr + ")"; sleep(10000); continue; }
                }
                BluetoothSocket so = active;
                if (so != null) {
                    // el celular manda algo cada segundo: si calla 20 s, la conexión quedó colgada
                    if (SystemClock.elapsedRealtime() - lastLine > 20000) { lastErr = "el celular dejó de mandar datos"; closeActive(); }
                } else {
                    status = "esperando el celular";
                    // 3.10: reintenta cada 8 s (antes 20 s): tras un bache el GPS vuelve antes
                    if (SystemClock.elapsedRealtime() - lastOutTry > 8000) callPhone(bt);
                }
                sleep(2000);
            } catch (Throwable e) {
                lastErr = msg(e);
                sleep(3000);
            }
        }
        closeServers();
    }

    private static int serverCount() { synchronized (servers) { return servers.size(); } }

    private interface Opener { BluetoothServerSocket open() throws Exception; }

    private static void openServers(final BluetoothAdapter bt) {
        String errBefore = lastErr;
        StringBuilder sb = new StringBuilder();
        if (listen("seguro", new Opener() { public BluetoothServerSocket open() throws Exception {
                return bt.listenUsingRfcommWithServiceRecord("MAOZ GPS", UUID_GPS); } })) sb.append("seguro");
        if (listen("abierto", new Opener() { public BluetoothServerSocket open() throws Exception {
                return bt.listenUsingInsecureRfcommWithServiceRecord("MAOZ GPS abierto", UUID_GPS_OPEN); } })) sb.append(sb.length() > 0 ? ", " : "").append("abierto");
        // canal fijo: método oculto de Android (en 8.1 se puede usar); sin SDP, el celular llega directo al número
        for (final int ch : CHANNELS) {
            if (listen("canal " + ch, new Opener() { public BluetoothServerSocket open() throws Exception {
                    Method m = BluetoothAdapter.class.getMethod("listenUsingInsecureRfcommOn", int.class);
                    return (BluetoothServerSocket) m.invoke(bt, ch); } })) {
                sb.append(sb.length() > 0 ? ", " : "").append("canal ").append(ch);
                break;
            }
        }
        listening = sb.toString();
        // si alguna forma abrió, lo que no se pudo (normalmente el canal fijo) no es «el problema»
        if (listening.length() > 0) lastErr = errBefore;
    }

    private static boolean listen(final String kind, Opener o) {
        final BluetoothServerSocket s;
        try {
            s = o.open();
            if (s == null) return false;
        } catch (Throwable e) {
            Throwable c = e instanceof java.lang.reflect.InvocationTargetException && e.getCause() != null ? e.getCause() : e;
            lastErr = kind + ": " + msg(c);
            return false;
        }
        synchronized (servers) { servers.add(s); }
        Thread t = new Thread(new Runnable() { public void run() {
            while (running) {
                BluetoothSocket so;
                try {
                    so = s.accept();
                } catch (Throwable e) {
                    boolean mine;
                    synchronized (servers) { mine = servers.remove(s); }
                    if (mine && running) { lastErr = kind + ": " + msg(e); reopen = true; }
                    try { s.close(); } catch (Throwable ignored) { }
                    return;
                }
                if (so == null) continue;
                // cada conexión en su hilo: este sigue aceptando (si el celular se reconecta, gana la nueva)
                final BluetoothSocket fso = so;
                Thread st = new Thread(new Runnable() { public void run() { session(fso, kind); } }, "MaozBtGps-s");
                st.setDaemon(true);
                st.start();
            }
        } }, "MaozBtGps-" + kind);
        t.setDaemon(true);
        t.start();
        return true;
    }

    private static void closeServers() {
        List<BluetoothServerSocket> l;
        synchronized (servers) { l = new ArrayList<BluetoothServerSocket>(servers); servers.clear(); }
        for (BluetoothServerSocket s : l) try { s.close(); } catch (Throwable ignored) { }
        listening = "";
    }

    private static void closeActive() {
        BluetoothSocket so = active;
        active = null;
        if (so != null) try { so.close(); } catch (Throwable ignored) { }
    }

    /**
     * La radio llama al celular (si el celular no logra llegar a la radio, a veces sí funciona al revés). Prueba primero
     * el último celular que se conectó y luego los emparejados que son teléfonos, sin los iPhone (no tienen la app).
     */
    private static void callPhone(BluetoothAdapter bt) {
        lastOutTry = SystemClock.elapsedRealtime();
        if (app == null || !app.getSharedPreferences("launcher", 0).getBoolean("bt_gps_call", true)) return;
        List<BluetoothDevice> cands = candidates(bt);
        if (cands.isEmpty()) { lastOutResult = "no hay celulares Android emparejados con la radio"; return; }
        try { if (bt.isDiscovering()) bt.cancelDiscovery(); } catch (Throwable ignored) { }
        StringBuilder res = new StringBuilder();
        for (BluetoothDevice d : cands) {
            if (!running || active != null) return;
            BluetoothSocket so = null;
            try {
                so = d.createInsecureRfcommSocketToServiceRecord(UUID_PHONE);
                so.connect();
                lastOutResult = "conectado a " + name(d);
                final BluetoothSocket fso = so;
                Thread t = new Thread(new Runnable() { public void run() { session(fso, "la radio llamó"); } }, "MaozBtGps-out");
                t.setDaemon(true);
                t.start();
                return;
            } catch (Throwable e) {
                if (so != null) try { so.close(); } catch (Throwable ignored) { }
                res.append(res.length() > 0 ? " · " : "").append(name(d)).append(": ").append(short_(e));
            }
        }
        lastOutResult = res.toString();
    }

    static List<BluetoothDevice> candidates(BluetoothAdapter bt) {
        List<BluetoothDevice> out = new ArrayList<BluetoothDevice>();
        Set<BluetoothDevice> bonded;
        try { bonded = bt.getBondedDevices(); } catch (Throwable e) { return out; }
        if (bonded == null) return out;
        String last = app == null ? null : app.getSharedPreferences("launcher", 0).getString("bt_gps_last", null);
        for (BluetoothDevice d : bonded) if (d.getAddress().equals(last)) out.add(d);
        for (BluetoothDevice d : bonded) {
            if (out.contains(d) || !isAndroidPhone(d)) continue;
            out.add(d);
            if (out.size() >= 3) break;
        }
        return out;
    }

    static boolean isAndroidPhone(BluetoothDevice d) {
        String n = name(d).toLowerCase(Locale.US);
        if (n.contains("iphone") || n.contains("ipad")) return false;
        try {
            BluetoothClass c = d.getBluetoothClass();
            return c != null && c.getMajorDeviceClass() == BluetoothClass.Device.Major.PHONE;
        } catch (Throwable e) {
            return false;
        }
    }

    // ── una conexión ──

    private static void session(BluetoothSocket so, String kind) {
        BluetoothSocket old;
        synchronized (BtGps.class) { old = active; active = so; }
        // si el celular vuelve a conectarse, la conexión vieja quedó colgada: gana la nueva
        if (old != null && old != so) try { old.close(); } catch (Throwable ignored) { }
        String who = null;
        BluetoothDevice dev = null;
        try { dev = so.getRemoteDevice(); who = dev.getName(); } catch (Throwable ignored) { }
        if (who == null || who.length() == 0) who = "el celular";
        peer = who;
        how = kind;
        connectedAt = lastLine = SystemClock.elapsedRealtime();
        sessions++;
        status = "conectado a " + who;
        try {
            if (dev != null && app != null)
                app.getSharedPreferences("launcher", 0).edit().putString("bt_gps_last", dev.getAddress()).putString("bt_gps_last_name", who).apply();
        } catch (Throwable ignored) { }
        try {
            OutputStream out = so.getOutputStream();
            out.write((HELLO + "\n").getBytes("UTF-8"));
            out.flush();
        } catch (Throwable ignored) { }
        // si se cayó hace menos de 30 s, es una reconexión: sin aviso (no molestar en cada bache)
        boolean reconnect = droppedAt > 0 && SystemClock.elapsedRealtime() - droppedAt < 30000;
        final String fwho = who;
        if (!reconnect) ui.post(new Runnable() { public void run() {
            Main a = main;
            if (a != null && Aviso.on(a, "aviso_btgps"))
                Aviso.show(a, "bluetooth_connected", Aviso.BLUE, "GPS del celular conectado", fwho + " · ubicación en tiempo real", 5000, null);
        } });
        try {
            read(so);
        } catch (Throwable e) {
            if (running && active == so) lastErr = "se cortó: " + msg(e);
        } finally {
            try { so.close(); } catch (Throwable ignored) { }
            boolean mine;
            synchronized (BtGps.class) { mine = active == so; if (mine) active = null; }
            if (mine && running) {
                status = "esperando el celular";
                droppedAt = SystemClock.elapsedRealtime();
                final long at = droppedAt;
                // avisa solo si en 10 s no volvió
                ui.postDelayed(new Runnable() { public void run() {
                    Main a = main;
                    if (active == null && droppedAt == at && a != null && Aviso.on(a, "aviso_btgps"))
                        Aviso.show(a, "bluetooth_disabled", Aviso.AMBER, "Se desconectó el GPS del celular", "Se vuelve a conectar solo. Si no, abre «MAOZ GPS» en el Android", 6000, null);
                } }, 10000);
            }
        }
    }

    private static void read(BluetoothSocket so) throws Exception {
        BufferedReader in = new BufferedReader(new InputStreamReader(so.getInputStream(), "UTF-8"));
        String line;
        while (running && active == so && (line = in.readLine()) != null) {
            lastLine = SystemClock.elapsedRealtime();
            if (line.startsWith("#")) continue;   // «sigo aquí» del celular (sin señal GPS todavía)
            final Location l = parse(line);
            if (l == null) continue;
            lines++;
            if (l.hasSpeed()) lastFix = SystemClock.elapsedRealtime();   // la aproximada (sin velocidad) no cuenta como GPS
            else lastApprox = SystemClock.elapsedRealtime();
            ui.post(new Runnable() { public void run() { Main a = main; if (a != null) a.maozBtFix(l); } });
        }
    }

    /**
     * MAOZ 3.9: una línea «lat,lon,kmh,rumbo,precision» que llega por otra fuente (la ubicación del iPhone por internet,
     * NetGps). Usa el mismo camino que la línea del Bluetooth.
     */
    static void feedLine(String line) {
        final Location l = parse(line);
        if (l == null) return;
        lines++;
        if (l.hasSpeed()) lastFix = SystemClock.elapsedRealtime();
        else lastApprox = SystemClock.elapsedRealtime();
        ui.post(new Runnable() { public void run() { Main a = main; if (a != null) a.maozBtFix(l); } });
    }

    /** Una línea «lat,lon,kmh,rumbo,precision» a Location. Null si no sirve. */
    static Location parse(String s) {
        try {
            String[] p = s.trim().split(",");
            if (p.length < 5) return null;
            double la = Double.parseDouble(p[0]), lo = Double.parseDouble(p[1]);
            float kmh = Float.parseFloat(p[2]), rumbo = Float.parseFloat(p[3]), acc = Float.parseFloat(p[4]);
            if (Math.abs(la) > 90 || Math.abs(lo) > 180 || (Math.abs(la) < 0.0001 && Math.abs(lo) < 0.0001)) return null;
            Location l = new Location("btgps");
            l.setLatitude(la);
            l.setLongitude(lo);
            if (kmh >= 0) l.setSpeed(kmh / 3.6f);
            else l.setProvider("btgps-aprox");   // aproximada (red del celular): sin velocidad
            l.setBearing(rumbo);
            l.setAccuracy(acc);
            l.setTime(System.currentTimeMillis());
            return l;
        } catch (Throwable e) {
            return null;
        }
    }

    // ── diagnóstico ──

    /** Nombre y dirección del Bluetooth de Android de la radio (la dirección puede no estar disponible). */
    static String radioId(Context c) {
        BluetoothAdapter bt = BluetoothAdapter.getDefaultAdapter();
        if (bt == null) return "sin Bluetooth de Android";
        String n = null, mac = null;
        try { n = bt.getName(); } catch (Throwable ignored) { }
        try { mac = android.provider.Settings.Secure.getString(c.getContentResolver(), "bluetooth_address"); } catch (Throwable ignored) { }
        if (mac == null || mac.startsWith("02:00:00")) try { mac = bt.getAddress(); } catch (Throwable ignored) { }
        if (mac != null && mac.startsWith("02:00:00")) mac = null;
        return "«" + (n == null ? "?" : n) + "»" + (mac != null ? " (" + mac + ")" : "");
    }

    /** Celulares emparejados con el Bluetooth de Android de la radio. */
    static String bonded() {
        BluetoothAdapter bt = BluetoothAdapter.getDefaultAdapter();
        if (bt == null) return "—";
        try {
            Set<BluetoothDevice> set = bt.getBondedDevices();
            if (set == null || set.isEmpty()) return "ninguno";
            StringBuilder sb = new StringBuilder();
            for (BluetoothDevice d : set) {
                if (sb.length() > 0) sb.append(", ");
                sb.append(name(d));
                if (isAndroidPhone(d)) sb.append(" (Android)");
            }
            return sb.toString();
        } catch (Throwable e) {
            return "no se pudo leer (" + msg(e) + ")";
        }
    }

    static boolean anyAndroidBonded() {
        BluetoothAdapter bt = BluetoothAdapter.getDefaultAdapter();
        if (bt == null) return false;
        try { for (BluetoothDevice d : bt.getBondedDevices()) if (isAndroidPhone(d)) return true; } catch (Throwable ignored) { }
        return false;
    }

    /** El texto completo para la ventana «GPS del celular». */
    static String diag(Context c) {
        BluetoothAdapter bt = BluetoothAdapter.getDefaultAdapter();
        StringBuilder sb = new StringBuilder();
        long now = SystemClock.elapsedRealtime();
        sb.append("Estado: ").append(status);
        if (active != null && how != null) sb.append(" (").append(how).append(")");
        sb.append("\nBluetooth de la radio: ").append(bt == null ? "no disponible para las apps" : (bt.isEnabled() ? "encendido" : "apagado"));
        if (bt != null) sb.append("\nNombre de la radio: ").append(radioId(c));
        sb.append("\nEscuchando por: ").append(listening.length() > 0 ? listening : "nada");
        sb.append("\nCelulares emparejados con la radio: ").append(bonded());
        if (lastFix > 0) sb.append("\nÚltima ubicación del celular: hace ").append((now - lastFix) / 1000).append(" s · ").append(lines).append(" recibidas");
        if (lastApprox > 0 && (lastFix == 0 || lastApprox > lastFix)) sb.append("\nUbicación aproximada del celular (sin GPS todavía): hace ").append((now - lastApprox) / 1000).append(" s");
        if (sessions > 0) sb.append("\nConexiones desde que se abrió MAOZ: ").append(sessions);
        if (lastOutTry > 0 && lastOutResult.length() > 0) sb.append("\nLa radio llamó al celular: ").append(lastOutResult);
        if (lastErr.length() > 0) sb.append("\nÚltimo problema: ").append(lastErr);
        return sb.toString();
    }

    static String name(BluetoothDevice d) {
        try { String n = d.getName(); return n == null || n.length() == 0 ? d.getAddress() : n; } catch (Throwable e) { return "?"; }
    }

    private static String short_(Throwable e) {
        String m = String.valueOf(e.getMessage()).toLowerCase(Locale.US);
        if (m.contains("discovery") || m.contains("read failed") || m.contains("ret: -1")) return "sin la app abierta";
        if (m.contains("timeout") || m.contains("timed out") || m.contains("host is down")) return "no responde";
        return msg(e);
    }

    static String msg(Throwable e) {
        String m = e.getMessage();
        return e.getClass().getSimpleName() + (m != null && m.length() > 0 ? ": " + (m.length() > 80 ? m.substring(0, 80) : m) : "");
    }

    private static void sleep(long ms) { try { Thread.sleep(ms); } catch (InterruptedException ignored) { } }
}
