package com.stradaos.launcher;

import android.content.Context;
import android.net.DhcpInfo;
import android.net.wifi.WifiManager;
import android.os.SystemClock;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.InetSocketAddress;
import java.net.Socket;

/**
 * MAOZ 3.12: la ubicación del celular por Wi-Fi. El Android personal crea un punto de acceso; la radio se conecta a esa
 * red y la app «MAOZ GPS» del celular manda una línea por segundo al puerto 8765 de su propia dirección (la puerta de
 * enlace que da el Wi-Fi). Todo viaja dentro de esa red local: no usa los datos del plan del celular.
 *
 * Cada línea entra por el mismo camino que la del Bluetooth (BtGps.feedLine).
 */
final class WifiGps {
    static final int PORT = 8765;
    static volatile String status = "apagado";
    static volatile long lastAt;
    private static volatile boolean running;
    private static volatile Thread worker;

    private WifiGps() { }

    /** Arranca el hilo (si no está ya). Vuelve a intentar sola cuando la radio se conecta al punto de acceso. */
    static synchronized void start(final Context c) {
        if (running) return;
        running = true;
        final Context app = c.getApplicationContext();
        worker = new Thread(new Runnable() { public void run() { loop(app); } }, "MaozWifiGps");
        worker.setDaemon(true);
        worker.start();
    }

    static synchronized void stop() {
        running = false;
        status = "apagado";
        Thread t = worker;
        worker = null;
        if (t != null) t.interrupt();
    }

    /** Dirección del punto de acceso al que está conectada la radio por Wi-Fi, o null si no está en ninguno. */
    static String gateway(Context c) {
        try {
            WifiManager wm = (WifiManager) c.getSystemService(Context.WIFI_SERVICE);
            if (wm == null || !wm.isWifiEnabled()) return null;
            DhcpInfo d = wm.getDhcpInfo();
            if (d == null || d.gateway == 0) return null;
            int g = d.gateway;
            return (g & 0xff) + "." + ((g >> 8) & 0xff) + "." + ((g >> 16) & 0xff) + "." + ((g >>> 24) & 0xff);
        } catch (Throwable e) {
            return null;
        }
    }

    private static void loop(Context c) {
        while (running) {
            try {
                String host = gateway(c);
                if (host == null) {
                    status = "sin Wi-Fi: conecta la radio al punto de acceso del celular";
                    sleep(4000);
                    continue;
                }
                status = "buscando el celular en " + host + "…";
                Socket s = new Socket();
                try {
                    s.connect(new InetSocketAddress(host, PORT), 4000);
                    s.setSoTimeout(12000);   // el celular manda una línea por segundo; si calla 12 s, se cortó
                    status = "conectado al celular por Wi-Fi";
                    BufferedReader in = new BufferedReader(new InputStreamReader(s.getInputStream(), "UTF-8"));
                    String line;
                    while (running && (line = in.readLine()) != null) {
                        lastAt = SystemClock.elapsedRealtime();
                        line = line.trim();
                        if (line.length() == 0 || line.startsWith("#")) {
                            status = "conectado · el celular todavía no tiene señal GPS";
                            continue;
                        }
                        BtGps.feedLine(line);
                        status = "recibiendo la ubicación del celular por Wi-Fi";
                    }
                } finally {
                    try { s.close(); } catch (Throwable ignored) { }
                }
                if (running) {
                    status = "se cortó la conexión · reconectando";
                    sleep(2000);
                }
            } catch (Throwable e) {
                status = "sin conexión con el celular (" + e.getClass().getSimpleName() + ")";
                sleep(3000);
            }
        }
    }

    private static void sleep(long ms) {
        try { Thread.sleep(ms); } catch (InterruptedException ignored) { }
    }
}
