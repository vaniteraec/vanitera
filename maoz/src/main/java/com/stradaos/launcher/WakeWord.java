package com.stradaos.launcher;

import android.content.Context;
import android.media.AudioFormat;
import android.media.AudioRecord;
import android.media.MediaRecorder;
import android.os.Handler;
import android.os.Looper;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.util.ArrayList;
import java.util.List;

/**
 * MAOZ: «Hola Jarvis» sin internet y casi sin RAM.
 * La persona graba la frase 3 veces; cada grabación se guarda como una secuencia de coeficientes MFCC (cómo suena
 * cada 10 ms). Mientras MAOZ está a la vista, el micrófono se compara en vivo con esas grabaciones usando DTW
 * de subsecuencia (alinea la frase aunque se diga más rápido o más lento). Todo en Java: unos pocos KB de memoria
 * y un porcentaje mínimo de CPU. Al detectar la frase se suelta el micrófono para que escuche el reconocedor de voz.
 */
final class WakeWord {
    static final int RATE = 16000, HOP = 160, WIN = 400, NFFT = 512, NMEL = 26, NCEP = 12;
    static final String FILE = "jarvis_wake.bin";
    static double MEL_LO = 250, MEL_HI = 5000;
    /** Por cada dB que el carro suena más fuerte que al aprender la voz (música, ventanas), el umbral se afloja un poco. */
    static float NOISE_K = 0.055f, NOISE_MAX = 2.0f;

    interface Listener { void onWake(); }
    interface EnrollCb { void onLevel(float level); void onDone(float[][] seg, String err); }

    // ───────────────────────── características (MFCC) ─────────────────────────

    private static float[] hamming, melFb;
    private static int[] melLo, melHi;
    private static float[][] dct;

    private static synchronized void init() {
        if (hamming != null) return;
        hamming = new float[WIN];
        for (int i = 0; i < WIN; i++) hamming[i] = (float) (0.54 - 0.46 * Math.cos(2 * Math.PI * i / (WIN - 1)));
        // banco de filtros mel solo en la zona de la voz (250–5000 Hz): el bombo y el bajo de la música quedan afuera
        double mLo = mel(MEL_LO), mHi = mel(MEL_HI);
        int[] bins = new int[NMEL + 2];
        for (int i = 0; i < NMEL + 2; i++) bins[i] = (int) Math.floor((NFFT + 1) * imel(mLo + (mHi - mLo) * i / (NMEL + 1)) / RATE);
        melLo = new int[NMEL]; melHi = new int[NMEL];
        melFb = new float[NMEL * (NFFT / 2 + 1)];
        for (int m = 0; m < NMEL; m++) {
            int a = bins[m], b = bins[m + 1], c = bins[m + 2];
            melLo[m] = a; melHi[m] = c;
            for (int k = a; k < c && k <= NFFT / 2; k++) {
                float w = k < b ? (k - a) / (float) Math.max(1, b - a) : (c - k) / (float) Math.max(1, c - b);
                melFb[m * (NFFT / 2 + 1) + k] = w;
            }
        }
        dct = new float[NCEP][NMEL];
        for (int i = 0; i < NCEP; i++)
            for (int j = 0; j < NMEL; j++) dct[i][j] = (float) Math.cos(Math.PI * (i + 1) * (j + 0.5) / NMEL);
    }

    private static double mel(double f) { return 2595 * Math.log10(1 + f / 700); }
    private static double imel(double m) { return 700 * (Math.pow(10, m / 2595) - 1); }

    /** Calcula los MFCC de una ventana (WIN muestras). Devuelve la energía logarítmica en out[NCEP]. */
    static final class Frontend {
        final float[] re = new float[NFFT], im = new float[NFFT], mels = new float[NMEL];
        float prev;

        Frontend() { init(); }

        float frame(short[] buf, int off, float[] out) {
            double e = 0;
            float p = prev;
            for (int i = 0; i < NFFT; i++) {
                if (i < WIN) {
                    float x = buf[off + i];
                    float y = x - 0.97f * p;
                    p = x;
                    re[i] = y * hamming[i];
                    e += x * (double) x;
                } else re[i] = 0;
                im[i] = 0;
            }
            prev = buf[off + HOP - 1];
            fft(re, im);
            for (int m = 0; m < NMEL; m++) {
                double s = 0;
                int base = m * (NFFT / 2 + 1);
                for (int k = melLo[m]; k < melHi[m] && k <= NFFT / 2; k++) s += melFb[base + k] * (re[k] * re[k] + im[k] * im[k]);
                mels[m] = (float) Math.log(s + 1e-3);
            }
            for (int i = 0; i < NCEP; i++) {
                double s = 0;
                for (int j = 0; j < NMEL; j++) s += dct[i][j] * mels[j];
                out[i] = (float) s;
            }
            return (float) (10 * Math.log10(e / WIN + 1));
        }
    }

    private static void fft(float[] re, float[] im) {
        int n = re.length;
        for (int i = 1, j = 0; i < n; i++) {
            int bit = n >> 1;
            for (; (j & bit) != 0; bit >>= 1) j ^= bit;
            j ^= bit;
            if (i < j) { float t = re[i]; re[i] = re[j]; re[j] = t; t = im[i]; im[i] = im[j]; im[j] = t; }
        }
        for (int len = 2; len <= n; len <<= 1) {
            double ang = -2 * Math.PI / len;
            float wr = (float) Math.cos(ang), wi = (float) Math.sin(ang);
            for (int i = 0; i < n; i += len) {
                float cr = 1, ci = 0;
                for (int j = 0; j < len / 2; j++) {
                    int a = i + j, b = i + j + len / 2;
                    float xr = re[b] * cr - im[b] * ci, xi = re[b] * ci + im[b] * cr;
                    re[b] = re[a] - xr; im[b] = im[a] - xi;
                    re[a] += xr; im[a] += xi;
                    float nr = cr * wr - ci * wi;
                    ci = cr * wi + ci * wr;
                    cr = nr;
                }
            }
        }
    }

    /** Resta el promedio de cada coeficiente (quita el «color» del micrófono y del carro). */
    static void cmn(float[][] seg) {
        if (seg.length == 0) return;
        for (int i = 0; i < NCEP; i++) {
            float m = 0;
            for (float[] f : seg) m += f[i];
            m /= seg.length;
            for (float[] f : seg) f[i] -= m;
        }
    }

    /** Igual que en vivo: a cada cuadro se le resta el promedio móvil de lo anterior (micrófono + carro). */
    static float[][] liveNorm(List<float[]> feats, int from, int to) {
        float[] mean = feats.get(0).clone();
        float[][] out = new float[to - from][];
        for (int j = 0; j < to; j++) {
            float[] f = feats.get(j);
            for (int i = 0; i < NCEP; i++) mean[i] = mean[i] * 0.993f + f[i] * 0.007f;
            if (j >= from) {
                float[] g = new float[NCEP];
                for (int i = 0; i < NCEP; i++) g[i] = f[i] - mean[i];
                out[j - from] = g;
            }
        }
        return out;
    }

    static float dist(float[] a, float[] b) {
        float s = 0;
        for (int i = 0; i < NCEP; i++) { float d = a[i] - b[i]; s += d * d; }
        return (float) Math.sqrt(s);
    }

    /** DTW completo y normalizado entre dos grabaciones (para calibrar con las 3 grabaciones). */
    static float dtw(float[][] a, float[][] b) {
        int n = a.length, m = b.length;
        float[] prev = new float[m + 1], cur = new float[m + 1];
        java.util.Arrays.fill(prev, Float.MAX_VALUE / 4);
        prev[0] = 0;
        for (int i = 1; i <= n; i++) {
            cur[0] = Float.MAX_VALUE / 4;
            for (int j = 1; j <= m; j++) {
                float d = dist(a[i - 1], b[j - 1]);
                cur[j] = d + Math.min(prev[j - 1], Math.min(prev[j], cur[j - 1]));
            }
            float[] t = prev; prev = cur; cur = t;
        }
        return prev[m] / (n + m);
    }

    // ───────────────────────── plantillas guardadas ─────────────────────────

    static boolean enrolled(Context c) { return new File(c.getFilesDir(), FILE).isFile(); }

    static void save(Context c, List<float[][]> t, float thr, float floorDb) throws Exception {
        DataOutputStream o = new DataOutputStream(new FileOutputStream(new File(c.getFilesDir(), FILE)));
        try {
            o.writeInt(2); o.writeFloat(thr); o.writeFloat(floorDb); o.writeInt(t.size());
            for (float[][] s : t) {
                o.writeInt(s.length);
                for (float[] f : s) for (int i = 0; i < NCEP; i++) o.writeFloat(f[i]);
            }
        } finally { o.close(); }
    }

    static float threshold, baseFloor = Float.NaN;
    /** Ruido promedio (dB) de la última grabación de aprendizaje. */
    static float lastFloor = Float.NaN;
    static float[][][] load(Context c) {
        try {
            DataInputStream in = new DataInputStream(new FileInputStream(new File(c.getFilesDir(), FILE)));
            try {
                int ver = in.readInt();
                threshold = in.readFloat();
                baseFloor = ver >= 2 ? in.readFloat() : Float.NaN;
                int n = in.readInt();
                float[][][] t = new float[n][][];
                for (int k = 0; k < n; k++) {
                    int len = in.readInt();
                    t[k] = new float[len][NCEP];
                    for (int j = 0; j < len; j++) for (int i = 0; i < NCEP; i++) t[k][j][i] = in.readFloat();
                }
                return t;
            } finally { in.close(); }
        } catch (Throwable e) { return null; }
    }

    static void forget(Context c) { new File(c.getFilesDir(), FILE).delete(); }

    /** Puntaje en vivo (el mismo que usa Detector) de la secuencia seq contra la plantilla tpl: el mejor final. */
    static float liveScore(float[][] tpl, float[][] seq) {
        int m = tpl.length;
        float[] C = new float[m], NC = new float[m];
        int[] L = new int[m], NL = new int[m];
        java.util.Arrays.fill(C, Float.MAX_VALUE / 4);
        float best = Float.MAX_VALUE;
        for (float[] g : seq) {
            NC[0] = dist(g, tpl[0]); NL[0] = 1;
            for (int j = 1; j < m; j++) {
                float d = dist(g, tpl[j]);
                float bc = C[j - 1]; int bl = L[j - 1];
                if (avg(C[j], L[j]) < avg(bc, bl)) { bc = C[j]; bl = L[j]; }
                if (avg(NC[j - 1], NL[j - 1]) < avg(bc, bl)) { bc = NC[j - 1]; bl = NL[j - 1]; }
                NC[j] = bc + d; NL[j] = bl + 1;
            }
            float[] t = C; C = NC; NC = t;
            int[] u = L; L = NL; NL = u;
            if (L[m - 1] > m * 0.6f && L[m - 1] < m * 1.8f) best = Math.min(best, avg(C[m - 1], L[m - 1]));
        }
        return best;
    }

    /** Umbral a partir de las 3 grabaciones: qué tan distintas son entre sí (puntaje en vivo), con margen según la sensibilidad (1–3). */
    static float calibrate(List<float[][]> t, int sensitivity) {
        float mx = 0;
        for (int i = 0; i < t.size(); i++) for (int j = 0; j < t.size(); j++) if (i != j) mx = Math.max(mx, liveScore(t.get(i), t.get(j)));
        float k = sensitivity <= 1 ? 1.15f : sensitivity >= 3 ? 1.45f : 1.3f;
        return mx * k;
    }

    private static AudioRecord openMic() {
        int min = AudioRecord.getMinBufferSize(RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT);
        AudioRecord r = new AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION, RATE, AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT, Math.max(min, RATE));
        if (r.getState() != AudioRecord.STATE_INITIALIZED) { r.release(); return null; }
        return r;
    }

    // ───────────────────────── grabar una vez (aprendizaje) ─────────────────────────

    /** Escucha hasta 5 s, corta la frase por energía (silencio → voz → silencio) y devuelve sus MFCC. */
    static void recordOnce(final EnrollCb cb) {
        final Handler ui = new Handler(Looper.getMainLooper());
        new Thread(new Runnable() { public void run() {
            AudioRecord r = null;
            float[][] res = null;
            String err = null;
            try {
                r = openMic();
                if (r == null) throw new Exception("No pude abrir el micrófono");
                r.startRecording();
                Frontend fe = new Frontend();
                short[] buf = new short[WIN + HOP * 4];
                int filled = 0;
                List<float[]> feats = new ArrayList<float[]>();
                List<Float> en = new ArrayList<Float>();
                long end = System.currentTimeMillis() + 5000;
                float floor = Float.MAX_VALUE;
                int start = -1, silence = 0;
                while (System.currentTimeMillis() < end) {
                    int n = r.read(buf, filled, buf.length - filled);
                    if (n <= 0) continue;
                    filled += n;
                    while (filled >= WIN) {
                        float[] f = new float[NCEP];
                        float e = fe.frame(buf, 0, f);
                        System.arraycopy(buf, HOP, buf, 0, filled - HOP);
                        filled -= HOP;
                        feats.add(f); en.add(e);
                        int idx = feats.size() - 1;
                        if (idx < 30) { floor = idx == 0 ? e : floor + (e - floor) / (idx + 1); continue; }   // ruido promedio del carro
                        final float lvl = Math.max(0, Math.min(1, (e - floor) / 30f));
                        ui.post(new Runnable() { public void run() { cb.onLevel(lvl); } });
                        boolean speech = e > floor + 10;
                        if (start < 0 && speech) start = Math.max(0, idx - 8);
                        else if (start >= 0) {
                            silence = speech ? 0 : silence + 1;
                            if (silence >= 30) {
                                int stop = idx - silence + 8;
                                if (stop - start >= 30) {
                                    res = liveNorm(feats, start, stop);
                                    end = 0;
                                    break;
                                }
                                start = -1; silence = 0;
                            }
                        }
                    }
                }
                lastFloor = floor;
                if (res == null) err = "No te escuché bien. Habla un poco más fuerte, con la música apagada.";
                else if (res.length > 220) { res = null; err = "Fue muy largo. Di solo «Hola Jarvis»."; }
            } catch (Throwable e) {
                err = e.getMessage() != null ? e.getMessage() : e.toString();
            } finally {
                if (r != null) try { r.stop(); r.release(); } catch (Throwable ignored) { }
            }
            final float[][] fr = res;
            final String fe2 = err;
            ui.post(new Runnable() { public void run() { cb.onDone(fr, fe2); } });
        } }, "MaozJarvisGraba").start();
    }

    // ───────────────────────── escuchar siempre (mientras MAOZ está a la vista) ─────────────────────────

    private static volatile boolean running;
    private static Thread thread;

    static boolean isRunning() { return running; }

    static synchronized void start(final Context c, final Listener l) {
        if (running) return;
        final float[][][] tpl = load(c);
        if (tpl == null || tpl.length == 0) return;
        final float thr = threshold;
        running = true;
        final Handler ui = new Handler(Looper.getMainLooper());
        thread = new Thread(new Runnable() { public void run() {
            AudioRecord r = null;
            try {
                r = openMic();
                if (r == null) { running = false; return; }
                r.startRecording();
                Detector det = new Detector(tpl, thr);
                det.baseFloor = baseFloor;
                short[] buf = new short[HOP * 8];
                while (running) {
                    int n = r.read(buf, 0, buf.length);
                    if (n <= 0) continue;
                    if (det.feed(buf, n)) {
                        running = false;
                        ui.post(new Runnable() { public void run() { l.onWake(); } });
                    }
                }
            } catch (Throwable ignored) {
            } finally {
                if (r != null) try { r.stop(); r.release(); } catch (Throwable ignored) { }
                running = false;
            }
        } }, "MaozJarvisOye");
        thread.setPriority(Thread.MIN_PRIORITY + 1);
        thread.start();
    }

    /** El detector en vivo, separado del micrófono (así también se puede probar con audio grabado). */
    static final class Detector {
        final float[][][] tpl;
        final float thr;
        final Frontend fe = new Frontend();
        final short[] buf = new short[WIN + HOP * 16];
        int filled;
        final float[] mean = new float[NCEP];
        boolean meanInit;
        final float[][] cost, ncost;
        final int[][] len, nlen;
        final float[] ring = new float[256];   // energía de los últimos cuadros
        int frames;
        float floor = 60;
        int quietFrames;
        final float[] f = new float[NCEP], g = new float[NCEP];
        float lastScore = Float.MAX_VALUE;
        /** Ruido del carro (dB) cuando se aprendió la voz; NaN si no se sabe. */
        float baseFloor = Float.NaN;

        Detector(float[][][] tpl, float thr) {
            this.tpl = tpl;
            this.thr = thr;
            int T = tpl.length;
            cost = new float[T][]; ncost = new float[T][];
            len = new int[T][]; nlen = new int[T][];
            for (int k = 0; k < T; k++) {
                cost[k] = new float[tpl[k].length]; ncost[k] = new float[tpl[k].length];
                len[k] = new int[tpl[k].length]; nlen[k] = new int[tpl[k].length];
                java.util.Arrays.fill(cost[k], Float.MAX_VALUE / 4);
            }
        }

        float extra() { return Float.isNaN(baseFloor) ? 0 : Math.max(0, floor - baseFloor - 3); }
        boolean noisy() { return extra() > 4; }
        float limit() { return thr * Math.min(NOISE_MAX, 1 + NOISE_K * extra()); }

        /** Agrega muestras; devuelve true si en ellas terminó «Hola Jarvis». */
        boolean feed(short[] in, int n) {
            boolean hit = false;
            int off = 0;
            while (off < n) {
                int c = Math.min(n - off, buf.length - filled);
                System.arraycopy(in, off, buf, filled, c);
                filled += c; off += c;
                while (filled >= WIN) {
                    if (frame()) hit = true;
                    System.arraycopy(buf, HOP, buf, 0, filled - HOP);
                    filled -= HOP;
                }
            }
            return hit;
        }

        private boolean frame() {
            float e = fe.frame(buf, 0, f);
            frames++;
            ring[frames & 255] = e;
            floor = e < floor ? floor * 0.9f + e * 0.1f : floor * 0.9995f + e * 0.0005f;
            if (!meanInit) { System.arraycopy(f, 0, mean, 0, NCEP); meanInit = true; }
            for (int i = 0; i < NCEP; i++) { mean[i] = mean[i] * 0.993f + f[i] * 0.007f; g[i] = f[i] - mean[i]; }
            if (quietFrames > 0) quietFrames--;
            boolean hit = false;
            float best = Float.MAX_VALUE;
            for (int k = 0; k < tpl.length; k++) {
                float[][] t = tpl[k];
                int m = t.length;
                float[] C = cost[k], NC = ncost[k];
                int[] L = len[k], NL = nlen[k];
                NC[0] = dist(g, t[0]); NL[0] = 1;   // la frase puede empezar en cualquier cuadro
                for (int j = 1; j < m; j++) {
                    float d = dist(g, t[j]);
                    float bc = C[j - 1]; int bl = L[j - 1];                                           // diagonal
                    if (avg(C[j], L[j]) < avg(bc, bl)) { bc = C[j]; bl = L[j]; }                        // la persona alarga
                    if (avg(NC[j - 1], NL[j - 1]) < avg(bc, bl)) { bc = NC[j - 1]; bl = NL[j - 1]; }    // la acorta
                    NC[j] = bc + d; NL[j] = bl + 1;
                }
                cost[k] = NC; ncost[k] = C; len[k] = NL; nlen[k] = L;
                float score = avg(NC[m - 1], NL[m - 1]);
                int pl = NL[m - 1];
                if (pl > m * 0.6f && pl < m * 1.8f) best = Math.min(best, score);
                float lim = limit();
                if (!hit && score < lim && pl > m * 0.6f && pl < m * 1.8f && quietFrames == 0) {
                    // que de verdad haya alguien hablando en ese tramo (no silencio ni ruido parejo)
                    float es = 0; int cnt = Math.min(pl, 255);
                    for (int q = 0; q < cnt; q++) es += ring[(frames - q) & 255];
                    if (es / cnt > floor + (noisy() ? 3 : 8)) { hit = true; quietFrames = 200; }
                }
            }
            lastScore = best;
            return hit;
        }
    }

    private static float avg(float c, int l) { return l == 0 ? Float.MAX_VALUE : c / l; }

    static synchronized void stop() {
        running = false;
        Thread t = thread;
        thread = null;
        if (t != null) try { t.join(600); } catch (Throwable ignored) { }
    }
}
