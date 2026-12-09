package com.stradaos.launcher;

import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothServerSocket;
import android.bluetooth.BluetoothSocket;
import android.location.Location;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.util.UUID;

/**
 * MAOZ 3.2: recibe la ubicación en tiempo real de un celular Android por Bluetooth (app «MAOZ GPS»).
 * Cada línea es: lat,lon,velocidad_kmh,rumbo,precision_m. Si llega una posición de este canal en los últimos
 * 5 segundos, el GPS de la pantalla se ignora, así el mapa y la velocidad siguen el celular.
 */
final class BtGps {
    private BtGps() { }

    static final UUID UUID_GPS = UUID.fromString("6f1c2b7e-3a4d-4c8e-9b21-7d5a0e9f4c10");
    private static final Handler ui = new Handler(Looper.getMainLooper());

    /** Última posición llegada por Bluetooth (elapsedRealtime), 0 si nunca. */
    static volatile long lastFix;
    /** Texto de estado para el diagnóstico del mapa. */
    static volatile String status = "apagado";
    private static volatile boolean running;
    private static BluetoothServerSocket server;

    static boolean fresh() { return lastFix > 0 && SystemClock.elapsedRealtime() - lastFix < 5000; }

    static synchronized void start(final Main a) {
        if (running) return;
        BluetoothAdapter bt = BluetoothAdapter.getDefaultAdapter();
        if (bt == null) { status = "esta pantalla no tiene Bluetooth"; return; }
        try {
            server = bt.listenUsingRfcommWithServiceRecord("MAOZ GPS", UUID_GPS);
        } catch (Throwable e) {
            status = "no se pudo abrir el canal (" + e.getClass().getSimpleName() + ")";
            return;
        }
        running = true;
        status = "esperando el celular";
        Thread t = new Thread(new Runnable() { public void run() {
            while (running) {
                try {
                    BluetoothSocket so = server.accept();
                    final String who = so.getRemoteDevice().getName();
                    status = "conectado a " + who;
                    if (Aviso.on(a, "aviso_btgps"))
                        Aviso.show(a, "bluetooth_connected", Aviso.BLUE, "GPS del celular conectado", who == null ? "Ubicación en tiempo real por Bluetooth" : who + " · ubicación en tiempo real", 5000, null);
                    read(a, so);
                    status = "esperando el celular";
                    if (running && Aviso.on(a, "aviso_btgps"))
                        Aviso.show(a, "bluetooth_disabled", Aviso.AMBER, "Se desconectó el GPS del celular", "Abre «MAOZ GPS» en el Android y toca Iniciar", 6000, null);
                } catch (Throwable e) {
                    if (!running) break;
                    try { Thread.sleep(2000); } catch (InterruptedException ignored) { }
                }
            }
        } }, "MaozBtGps");
        t.setDaemon(true);
        t.start();
    }

    static void stop() {
        running = false;
        try { if (server != null) server.close(); } catch (Throwable ignored) { }
        status = "apagado";
    }

    private static void read(final Main a, BluetoothSocket so) throws Exception {
        BufferedReader in = new BufferedReader(new InputStreamReader(so.getInputStream(), "UTF-8"));
        try {
            String line;
            while (running && (line = in.readLine()) != null) {
                final Location l = parse(line);
                if (l == null) continue;
                lastFix = SystemClock.elapsedRealtime();
                ui.post(new Runnable() { public void run() { a.maozBtFix(l); } });
            }
        } finally {
            try { so.close(); } catch (Throwable ignored) { }
        }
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
            l.setSpeed(Math.max(0, kmh) / 3.6f);
            l.setBearing(rumbo);
            l.setAccuracy(acc);
            l.setTime(System.currentTimeMillis());
            return l;
        } catch (Throwable e) {
            return null;
        }
    }
}
