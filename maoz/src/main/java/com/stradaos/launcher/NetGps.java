package com.stradaos.launcher;

import android.content.Context;
import android.os.SystemClock;
import android.util.Base64;

import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.security.MessageDigest;
import java.util.Locale;

/**
 * MAOZ 3.10: la ubicación del iPhone por internet, sin app en el iPhone.
 *
 * La página de MAOZ que se abre en Safari del iPhone toma el GPS del teléfono, cifra cada posición con AES-256-GCM y la
 * publica en un canal de ntfy.sh (servicio público, sin cuenta). La radio mantiene una sola conexión abierta a ese canal
 * (sin sondeos repetidos, para gastar poco internet), descifra cada posición y la mete en el mismo camino que el GPS por
 * Bluetooth (BtGps.feedLine). ntfy.sh solo ve texto cifrado.
 *
 * Código de emparejamiento: «canal-secreto». El canal y el secreto los genera la página; el secreto nunca viaja en claro.
 * Formato de cada mensaje: {"v":1,"iv":"…","ct":"…"} (base64). Dentro: {"lat","lon","kmh","rumbo","acc","t"} con t en ms.
 */
final class NetGps {
    static final String HOST = "https://ntfy.sh/";
    static final String PREF = "net_gps_code";
    /** Un mensaje más viejo que esto (desde que lo mandó el iPhone) ya no es la posición actual. */
    static final long MAX_AGE_MS = 15000;

    static volatile String status = "apagado";
    static volatile long lastFixAt;
    static volatile int fixes;
    private static volatile boolean running;
    private static volatile Thread worker;
    private static String sinceId = "";

    private NetGps() { }

    /** Arranca el hilo (si no está ya). Revisa el código cada vez que lee, así que basta con guardarlo en ajustes. */
    static synchronized void start(final Context c) {
        if (running) return;
        running = true;
        worker = new Thread(new Runnable() { public void run() { loop(c.getApplicationContext()); } }, "MaozNetGps");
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

    /** true si el texto tiene la forma «canal-secreto» (letras minúsculas y números). */
    static boolean validCode(String code) {
        return code != null && code.trim().matches("[a-z0-9]{8,32}-[a-z0-9]{16,40}");
    }

    private static void loop(Context c) {
        String lastCode = null;
        int fails = 0;
        while (running) {
            try {
                String code = c.getSharedPreferences("launcher", 0).getString(PREF, "").trim();
                if (code.length() == 0) { status = "sin código del iPhone"; sleep(2000); continue; }
                if (!validCode(code)) { status = "código no válido (revísalo en ajustes)"; sleep(5000); continue; }
                if (!code.equals(lastCode)) { lastCode = code; sinceId = ""; }
                int dash = code.indexOf('-');
                stream(c, code, code.substring(0, dash), keyOf(code.substring(dash + 1)));
                fails = 0;
                sleep(1000);
            } catch (Throwable e) {
                fails++;
                status = "sin internet (" + e.getClass().getSimpleName() + ")";
                sleep(Math.min(30000, 3000L * fails));
            }
        }
    }

    /** Código guardado en ajustes (puede cambiar mientras la conexión está abierta). */
    private static String prefCode(Context c) {
        return c.getSharedPreferences("launcher", 0).getString(PREF, "").trim();
    }

    /**
     * Una sola conexión abierta al canal: ntfy empuja cada mensaje nuevo al instante y manda un latido de vez en cuando.
     * Así no se gastan datos repitiendo peticiones. Si la conexión se corta, se vuelve a abrir desde el último mensaje.
     */
    private static void stream(Context c, String code, String topic, byte[] key) throws Exception {
        String since = sinceId.length() > 0 ? sinceId : "30s";
        HttpURLConnection h = (HttpURLConnection) new URL(HOST + topic + "/json?since=" + since).openConnection();
        h.setConnectTimeout(6000);
        h.setReadTimeout(100000);            // sin ni un latido en 100 s: se da por caída y se reconecta
        h.setUseCaches(false);
        h.setRequestProperty("Cache-Control", "no-cache");
        try {
            int rc = h.getResponseCode();
            if (rc != 200) { status = "el canal no responde (" + rc + ")"; sleep(10000); return; }
            status = "conectada · esperando al iPhone";
            BufferedReader in = new BufferedReader(new InputStreamReader(h.getInputStream(), "UTF-8"));
            String line;
            while (running && (line = in.readLine()) != null) {
                if (!code.equals(prefCode(c))) break;                 // cambiaron el código en ajustes
                line = line.trim();
                if (line.length() == 0) continue;
                JSONObject ev = new JSONObject(line);
                if (!"message".equals(ev.optString("event", ""))) {    // open / keepalive: solo mirar si ya no llega nada
                    if (SystemClock.elapsedRealtime() - lastFixAt > 20000) status = "conectada · esperando al iPhone";
                    continue;
                }
                String id = ev.optString("id", "");
                if (id.length() > 0) sinceId = id;
                String plain = open(key, ev.optString("message", ""));
                if (plain == null) continue;
                if (feed(plain, ev.optLong("time", 0) * 1000L)) status = "recibiendo la ubicación del iPhone";
            }
            in.close();
        } finally {
            h.disconnect();
        }
    }

    /** Pasa una posición descifrada al mapa, si no es vieja. */
    private static boolean feed(String plain, long serverMs) throws Exception {
        JSONObject o = new JSONObject(plain);
        long t = o.optLong("t", 0);
        if (t <= 0 || serverMs - t > MAX_AGE_MS || serverMs - t < -60000) return false;   // reloj del iPhone vs. servidor
        double la = o.getDouble("lat"), lo = o.getDouble("lon");
        double kmh = o.isNull("kmh") ? -1 : o.optDouble("kmh", -1);
        double rumbo = o.isNull("rumbo") ? 0 : o.optDouble("rumbo", 0);
        double acc = o.isNull("acc") ? 100 : o.optDouble("acc", 100);
        if (Double.isNaN(kmh)) kmh = -1;
        if (Double.isNaN(rumbo)) rumbo = 0;
        if (Double.isNaN(acc)) acc = 100;
        BtGps.feedLine(String.format(Locale.US, "%.6f,%.6f,%.1f,%.1f,%.1f", la, lo, kmh, rumbo, acc));
        lastFixAt = SystemClock.elapsedRealtime();
        fixes++;
        return true;
    }

    /** Clave AES-256 = SHA-256 del secreto (la misma cuenta hace la página). */
    static byte[] keyOf(String secret) throws Exception {
        MessageDigest md = MessageDigest.getInstance("SHA-256");
        return md.digest(("maoz-net-v1|" + secret).getBytes("UTF-8"));
    }

    /** Descifra un mensaje del canal. Null si no es de este iPhone o está dañado. */
    static String open(byte[] key, String env) {
        try {
            JSONObject o = new JSONObject(env);
            byte[] iv = Base64.decode(o.getString("iv"), Base64.DEFAULT);
            byte[] ct = Base64.decode(o.getString("ct"), Base64.DEFAULT);
            javax.crypto.Cipher c = javax.crypto.Cipher.getInstance("AES/GCM/NoPadding");
            c.init(javax.crypto.Cipher.DECRYPT_MODE, new javax.crypto.spec.SecretKeySpec(key, "AES"),
                    new javax.crypto.spec.GCMParameterSpec(128, iv));
            return new String(c.doFinal(ct), "UTF-8");
        } catch (Throwable e) {
            return null;
        }
    }

    private static void sleep(long ms) {
        try { Thread.sleep(ms); } catch (InterruptedException ignored) { }
    }
}
