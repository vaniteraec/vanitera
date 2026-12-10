package com.maoz.gpsbt;

import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;

/**
 * 2.4: manda la misma línea de ubicación que por Bluetooth, una vez por segundo, por la red Wi-Fi del punto de acceso de
 * este celular (puerto 8765). La radio se conecta a la dirección de ese punto de acceso. Todo viaja dentro de esa red
 * local: no sale a internet y no usa los datos del plan.
 *
 * Solo una radio a la vez: si vuelve a conectarse, la conexión vieja se cierra y gana la nueva.
 */
final class WifiSender {
    static final int PORT = 8765;

    /** Da la línea de este segundo (la misma que por Bluetooth). */
    interface LineSource { String line(); }

    static volatile String status = "apagado";
    private static volatile boolean on;
    private static volatile Socket client;
    private static volatile ServerSocket server;

    private WifiSender() { }

    static synchronized void start(final LineSource src) {
        if (on) return;
        on = true;
        Thread t = new Thread(new Runnable() { public void run() { listen(src); } }, "MaozGpsWifi");
        t.setDaemon(true);
        t.start();
    }

    static synchronized void stop() {
        on = false;
        close(server);
        server = null;
        close(client);
        client = null;
        status = "apagado";
    }

    static boolean connected() { return client != null; }

    private static void listen(LineSource src) {
        while (on) {
            ServerSocket ss = null;
            try {
                ss = new ServerSocket();
                ss.setReuseAddress(true);
                ss.bind(new InetSocketAddress(PORT));
                server = ss;
                status = "esperando la radio por Wi-Fi";
                while (on) {
                    final Socket s = ss.accept();
                    Socket old = client;
                    client = s;
                    close(old);
                    final LineSource fsrc = src;
                    Thread t = new Thread(new Runnable() { public void run() { session(s, fsrc); } }, "MaozGpsWifi-s");
                    t.setDaemon(true);
                    t.start();
                }
            } catch (Throwable e) {
                // al parar (stop) el socket se cierra a propósito: eso no es un error
                if (on) {
                    status = "Wi-Fi: " + e.getClass().getSimpleName();
                    sleep(3000);
                }
            } finally {
                close(ss);
                if (server == ss) server = null;
            }
        }
    }

    private static void session(Socket s, LineSource src) {
        try {
            OutputStream out = s.getOutputStream();
            status = "la radio está conectada por Wi-Fi";
            while (on && client == s) {
                out.write(src.line().getBytes("UTF-8"));
                out.flush();
                sleep(1000);
            }
        } catch (Throwable ignored) {
            // la radio se apagó o se salió de la red: se vuelve a esperar
        } finally {
            close(s);
            if (client == s) {
                client = null;
                if (on) status = "esperando la radio por Wi-Fi";
            }
        }
    }

    private static void close(java.io.Closeable c) {
        if (c == null) return;
        try { c.close(); } catch (Throwable ignored) { }
    }

    private static void sleep(long ms) {
        try { Thread.sleep(ms); } catch (InterruptedException ignored) { }
    }
}
