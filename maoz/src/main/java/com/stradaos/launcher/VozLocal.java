package com.stradaos.launcher;

import android.content.Context;
import android.media.AudioFormat;
import android.media.AudioRecord;
import android.media.MediaRecorder;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;

import java.io.BufferedInputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * MAOZ 3.3: reconocimiento de voz SIN INTERNET con Vosk (Apache 2.0) y su modelo pequeño de español (~40 MB, se
 * descarga una vez con Wi-Fi). Así Jarvis entiende en el carro aunque no haya datos ni app de Google.
 *
 * Usa la grabadora directamente (y no el SpeechService de Vosk) para probar varias fuentes de micrófono: en las
 * pantallas chinas el micrófono a veces solo responde como MIC o CAMCORDER y no como VOICE_RECOGNITION.
 * El modelo ocupa memoria (~100 MB) solo mientras Jarvis escucha; se libera 2 minutos después.
 */
final class VozLocal {
    private VozLocal() { }

    static final String MODEL_URL = "https://alphacephei.com/vosk/models/vosk-model-small-es-0.42.zip";
    static final String MODEL_SIZE = "39 MB";
    private static final int RATE = 16000;
    private static final Handler ui = new Handler(Looper.getMainLooper());

    interface Cb {
        void ready();                // ya graba (el modelo cargó)
        void partial(String text);
        void level(float v);         // 0..1
        void result(String text);    // "" = no se escuchó nada
        void error(String msg);
    }

    interface Progress {
        void on(int pct, String msg);   // pct = -1 al terminar con error, 100 al terminar bien
    }

    static File dir(Context c) { return new File(c.getFilesDir(), "vosk-es"); }

    /** Modelo descargado y completo. */
    static boolean ready(Context c) {
        File d = dir(c);
        return new File(d, "ok").isFile() && new File(d, "am/final.mdl").isFile();
    }

    /** La librería nativa viene en el APK (armeabi-v7a). Si falla al cargar, no se ofrece. */
    static boolean libOk() {
        try { Class.forName("org.vosk.Model"); return true; } catch (Throwable e) { return false; }
    }

    static volatile boolean downloading;
    static volatile int downloadPct;

    /** Descarga y descomprime el modelo en segundo plano. Llama a p en la vista principal. */
    static void download(final Context ctx, final Progress p) {
        if (downloading) return;
        downloading = true;
        downloadPct = 0;
        final Context c = ctx.getApplicationContext();
        new Thread(new Runnable() { public void run() {
            File tmp = new File(c.getFilesDir(), "vosk-es.zip.part");
            File out = dir(c), work = new File(c.getFilesDir(), "vosk-es.tmp");
            try {
                HttpURLConnection h = null;
                String url = MODEL_URL;
                for (int hop = 0; hop < 5; hop++) {   // sigue redirecciones http→https
                    h = (HttpURLConnection) new URL(url).openConnection();
                    h.setConnectTimeout(15000);
                    h.setReadTimeout(30000);
                    h.setInstanceFollowRedirects(true);
                    int code = h.getResponseCode();
                    if (code / 100 == 3 && h.getHeaderField("Location") != null) { url = h.getHeaderField("Location"); h.disconnect(); continue; }
                    if (code != 200) throw new Exception("el servidor respondió " + code);
                    break;
                }
                long total = h.getContentLength();
                InputStream in = new BufferedInputStream(h.getInputStream(), 64 * 1024);
                OutputStream o = new FileOutputStream(tmp);
                byte[] buf = new byte[64 * 1024];
                long got = 0; int n, last = -1;
                while ((n = in.read(buf)) > 0) {
                    o.write(buf, 0, n);
                    got += n;
                    int pct = total > 0 ? (int) (got * 90 / total) : 0;
                    if (pct != last) { last = pct; post(p, pct, "Descargando la voz sin internet… " + pct + " %"); }
                }
                o.close(); in.close(); h.disconnect();
                post(p, 92, "Instalando…");
                delete(work);
                work.mkdirs();
                ZipInputStream z = new ZipInputStream(new BufferedInputStream(new java.io.FileInputStream(tmp), 64 * 1024));
                ZipEntry e;
                while ((e = z.getNextEntry()) != null) {
                    String name = e.getName().replace('\\', '/');
                    int slash = name.indexOf('/');
                    if (slash < 0) continue;
                    name = name.substring(slash + 1);   // quita «vosk-model-small-es-0.42/»
                    if (name.length() == 0 || name.contains("..")) continue;
                    File f = new File(work, name);
                    if (e.isDirectory()) { f.mkdirs(); continue; }
                    f.getParentFile().mkdirs();
                    OutputStream fo = new FileOutputStream(f);
                    while ((n = z.read(buf)) > 0) fo.write(buf, 0, n);
                    fo.close();
                }
                z.close();
                if (!new File(work, "am/final.mdl").isFile()) throw new Exception("el archivo descargado no es el modelo de voz");
                new FileOutputStream(new File(work, "ok")).close();
                release();
                delete(out);
                if (!work.renameTo(out)) throw new Exception("no se pudo guardar");
                tmp.delete();
                downloading = false;
                post(p, 100, "Voz sin internet lista");
            } catch (Throwable ex) {
                tmp.delete();
                delete(work);
                downloading = false;
                String m = ex.getMessage();
                post(p, -1, "No se pudo descargar: " + (ex instanceof java.net.UnknownHostException ? "sin internet" : m != null ? m : ex.getClass().getSimpleName()));
            }
        } }, "MaozVozDl").start();
    }

    private static void post(final Progress p, final int pct, final String msg) {
        downloadPct = pct;
        if (p != null) ui.post(new Runnable() { public void run() { p.on(pct, msg); } });
    }

    static void delete(File f) {
        if (f == null || !f.exists()) return;
        File[] k = f.listFiles();
        if (k != null) for (File x : k) delete(x);
        f.delete();
    }

    // ───────────────────────── escuchar ─────────────────────────

    private static Object model;              // org.vosk.Model (Object para no cargar la clase si no se usa)
    private static volatile int gen;
    private static volatile Thread worker;

    private static final Runnable freeModel = new Runnable() { public void run() { if (worker == null) release(); } };

    static synchronized void release() {
        if (model != null) { try { ((org.vosk.Model) model).close(); } catch (Throwable ignored) { } model = null; }
    }

    static void stop() { gen++; }

    static boolean busy() { return worker != null; }

    /** El modelo ya está en memoria (la próxima escucha arranca al instante). */
    static boolean loaded() { return model != null; }

    /**
     * Escucha una frase (hasta 9 s; termina sola al quedar en silencio). Carga el modelo la primera vez (unos segundos
     * en esta pantalla). Las respuestas llegan en la vista principal.
     */
    static void listen(final Context ctx, final Cb cb) {
        final int my = ++gen;   // una escucha anterior que siga viva se detiene sola
        ui.removeCallbacks(freeModel);
        final Context c = ctx.getApplicationContext();
        Thread t = new Thread(new Runnable() { public void run() {
            AudioRecord rec = null;
            Object recognizer = null;
            try {
                synchronized (VozLocal.class) {
                    if (model == null) {
                        if (!ready(c)) throw new Exception("La voz sin internet no está descargada");
                        try { org.vosk.LibVosk.setLogLevel(org.vosk.LogLevel.WARNINGS); } catch (Throwable ignored) { }
                        model = new org.vosk.Model(dir(c).getAbsolutePath());
                    }
                }
                org.vosk.Recognizer r = new org.vosk.Recognizer((org.vosk.Model) model, RATE);
                recognizer = r;
                rec = openMic();
                if (rec == null) throw new Exception("No pude abrir el micrófono (¿lo está usando otra app?)");
                rec.startRecording();
                if (rec.getRecordingState() != AudioRecord.RECORDSTATE_RECORDING) throw new Exception("El micrófono no empezó a grabar");
                if (my == gen) ui.post(new Runnable() { public void run() { cb.ready(); } });
                short[] buf = new short[RATE / 10];   // 100 ms
                long start = SystemClock.elapsedRealtime(), lastVoice = start;
                boolean heard = false, gotAudio = false;
                String lastPartial = "";
                while (my == gen) {
                    int n = rec.read(buf, 0, buf.length);
                    if (n <= 0) {
                        long el = SystemClock.elapsedRealtime() - start;
                        if (el > 2500 && !gotAudio) throw new Exception("No llega sonido del micrófono");
                        if (el > 9000) break;
                        try { Thread.sleep(20); } catch (InterruptedException ignored) { }
                        continue;
                    }
                    gotAudio = true;
                    final float lv = level(buf, n);
                    ui.post(new Runnable() { public void run() { cb.level(lv); } });
                    if (lv > 0.08f) lastVoice = SystemClock.elapsedRealtime();
                    if (r.acceptWaveForm(buf, n)) {
                        final String txt = field(r.getResult(), "text");
                        if (txt.length() > 0) { done(cb, txt); return; }
                    } else {
                        final String pt = field(r.getPartialResult(), "partial");
                        if (pt.length() > 0) heard = true;
                        if (!pt.equals(lastPartial)) {
                            lastPartial = pt;
                            ui.post(new Runnable() { public void run() { cb.partial(pt); } });
                        }
                    }
                    long now = SystemClock.elapsedRealtime();
                    if (now - start > 9000 || (heard && now - lastVoice > 1400) || (!heard && now - start > 6000)) break;
                }
                if (my != gen) return;   // la cancelaron: no responde
                done(cb, field(r.getFinalResult(), "text"));
            } catch (final Throwable e) {
                final String m = e instanceof UnsatisfiedLinkError || e instanceof NoClassDefFoundError
                    ? "La voz sin internet no funciona en esta pantalla (" + e.getClass().getSimpleName() + ")"
                    : e.getMessage() != null ? e.getMessage() : e.getClass().getSimpleName();
                if (my == gen) ui.post(new Runnable() { public void run() { cb.error(m); } });
            } finally {
                if (rec != null) { try { rec.stop(); } catch (Throwable ignored) { } rec.release(); }
                if (recognizer != null) try { ((org.vosk.Recognizer) recognizer).close(); } catch (Throwable ignored) { }
                if (worker == Thread.currentThread()) worker = null;
                ui.postDelayed(freeModel, 120_000);
            }
        } }, "MaozVoz");
        worker = t;
        t.start();
    }

    private static void done(final Cb cb, final String txt) {
        ui.post(new Runnable() { public void run() { cb.result(txt == null ? "" : txt); } });
    }

    /** Prueba varias fuentes: VOICE_RECOGNITION, MIC, CAMCORDER, DEFAULT. */
    static AudioRecord openMic() {
        int min = AudioRecord.getMinBufferSize(RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT);
        if (min <= 0) min = RATE;
        int[] src = {MediaRecorder.AudioSource.VOICE_RECOGNITION, MediaRecorder.AudioSource.MIC, MediaRecorder.AudioSource.CAMCORDER, MediaRecorder.AudioSource.DEFAULT};
        for (int s : src) {
            AudioRecord r = null;
            try {
                r = new AudioRecord(s, RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, Math.max(min, RATE / 2) * 2);
                if (r.getState() == AudioRecord.STATE_INITIALIZED) return r;
            } catch (Throwable ignored) { }
            if (r != null) r.release();
        }
        return null;
    }

    static float level(short[] b, int n) {
        long sum = 0;
        for (int i = 0; i < n; i++) sum += (long) b[i] * b[i];
        double rms = Math.sqrt(sum / (double) Math.max(1, n));
        return (float) Math.min(1.0, rms / 6000.0);
    }

    /** Lee "text"/"partial" del JSON de Vosk sin librerías. */
    static String field(String json, String key) {
        if (json == null) return "";
        try { return new org.json.JSONObject(json).optString(key, "").trim(); } catch (Throwable e) { return ""; }
    }

    // ───────────────────────── prueba del micrófono ─────────────────────────

    interface MicTest { void level(float v); void done(float max, String msg); }

    /** Graba 4 s y dice si llega sonido (no necesita internet ni el modelo). */
    static void micTest(final MicTest cb) {
        new Thread(new Runnable() { public void run() {
            AudioRecord r = openMic();
            if (r == null) { ui.post(new Runnable() { public void run() { cb.done(0, "No pude abrir el micrófono. Revisa el permiso de micrófono de MAOZ o si otra app (T-Link, Bluetooth) lo está usando."); } }); return; }
            float max = 0;
            try {
                r.startRecording();
                short[] buf = new short[RATE / 10];
                long end = SystemClock.elapsedRealtime() + 4000;
                while (SystemClock.elapsedRealtime() < end) {
                    int n = r.read(buf, 0, buf.length);
                    if (n <= 0) continue;
                    final float lv = level(buf, n);
                    max = Math.max(max, lv);
                    ui.post(new Runnable() { public void run() { cb.level(lv); } });
                }
            } catch (Throwable ignored) {
            } finally { try { r.stop(); } catch (Throwable ignored) { } r.release(); }
            final float m = max;
            final String msg = m < 0.01f ? "No llega sonido: el micrófono está apagado, desconectado o lo usa otra app."
                : m < 0.06f ? "Llega muy poco sonido (" + Math.round(m * 100) + " %). Habla más cerca del micrófono."
                : "El micrófono funciona bien (" + Math.round(m * 100) + " %).";
            ui.post(new Runnable() { public void run() { cb.done(m, msg); } });
        } }, "MaozMicTest").start();
    }
}
