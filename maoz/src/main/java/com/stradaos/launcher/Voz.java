package com.stradaos.launcher;

import android.content.Context;
import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioTrack;
import android.os.Build;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * MAOZ 3.6: la voz propia de la guía, como los paquetes de voz de Waze. Son frases grabadas (assets/maoz/voz.pak,
 * hecho con tools/voz_clips.py) que se juntan al hablar: «En 300 metros,» + «gira a la derecha.». Habla sin internet
 * y aunque la radio no tenga ningún motor de voz (texto a voz) instalado. Las frases van en IMA ADPCM y se
 * decodifican aquí mismo, sin depender de los códecs de la radio. Ocupa ~0,7 MB mientras se navega.
 */
final class Voz {
    static final String ASSET = "maoz/voz.pak";
    /** Distancias grabadas (metros), de menor a mayor. */
    static final int[] DIST = {50, 100, 150, 200, 250, 300, 400, 500, 600, 700, 800, 1000, 1500, 2000};

    private static final int[] STEP = {7, 8, 9, 10, 11, 12, 13, 14, 16, 17, 19, 21, 23, 25, 28, 31, 34, 37, 41, 45, 50, 55,
            60, 66, 73, 80, 88, 97, 107, 118, 130, 143, 157, 173, 190, 209, 230, 253, 279, 307, 337, 371, 408, 449, 494, 544,
            598, 658, 724, 796, 876, 963, 1060, 1166, 1282, 1411, 1552, 1707, 1878, 2066, 2272, 2499, 2749, 3024, 3327, 3660,
            4026, 4428, 4871, 5358, 5894, 6484, 7132, 7845, 8630, 9493, 10442, 11487, 12635, 13899, 15289, 16818, 18500, 20350,
            22385, 24623, 27086, 29794, 32767};
    private static final int[] IDX = {-1, -1, -1, -1, 2, 4, 6, 8, -1, -1, -1, -1, 2, 4, 6, 8};

    private static byte[] pak;
    private static int rate, base;
    private static HashMap<String, int[]> index;
    private static boolean failed;
    private static AudioTrack track;
    private static final Object LOCK = new Object();
    /** Última frase dicha (para el diagnóstico y las pruebas). */
    static volatile String lastSaid = "";
    static volatile int said;

    private Voz() { }

    /** ¿Se usa la voz de MAOZ? (Ajustes → Avisos de MAOZ → «Voz de la guía»; con millas habla la voz del sistema). */
    static boolean on(Context c, boolean mph) {
        if (c == null || mph) return false;
        if (!c.getSharedPreferences("launcher", 0).getBoolean("nav_voz_maoz", true)) return false;
        return load(c);
    }

    static boolean load(Context c) {
        synchronized (LOCK) {
            if (index != null) return true;
            if (failed || c == null) return false;
            try {
                InputStream in = c.getAssets().open(ASSET);
                ByteArrayOutputStream bo = new ByteArrayOutputStream(800 * 1024);
                byte[] buf = new byte[16384];
                int n;
                while ((n = in.read(buf)) > 0) bo.write(buf, 0, n);
                in.close();
                parse(bo.toByteArray());
                return true;
            } catch (Throwable e) {
                failed = true;
                return false;
            }
        }
    }

    static void parse(byte[] d) {
        if (d.length < 12 || d[0] != 'M' || d[1] != 'V' || d[2] != 'Z' || d[3] != '1') throw new IllegalArgumentException("voz.pak");
        int sr = i32(d, 4), n = i32(d, 8), o = 12;
        HashMap<String, int[]> ix = new HashMap<String, int[]>(n * 2);
        for (int i = 0; i < n; i++) {
            int l = ((d[o] & 0xff) << 8) | (d[o + 1] & 0xff);
            o += 2;
            String k;
            try { k = new String(d, o, l, "UTF-8"); } catch (java.io.UnsupportedEncodingException e) { k = ""; }
            o += l;
            ix.put(k, new int[]{i32(d, o), i32(d, o + 4), i32(d, o + 8)});
            o += 12;
        }
        pak = d;
        rate = sr;
        base = o;
        index = ix;
    }

    /** Suelta la voz al terminar la ruta (no ocupa memoria mientras no se navega). Lo que suena termina igual. */
    static void release() {
        synchronized (LOCK) {
            pak = null;
            index = null;
        }
    }

    private static int i32(byte[] d, int o) {
        return ((d[o] & 0xff) << 24) | ((d[o + 1] & 0xff) << 16) | ((d[o + 2] & 0xff) << 8) | (d[o + 3] & 0xff);
    }

    static boolean has(String key) {
        HashMap<String, int[]> ix = index;
        return ix != null && ix.containsKey(key);
    }

    /** Muestras PCM de una frase (null si no está). */
    static short[] pcm(String key) {
        HashMap<String, int[]> ix = index;
        byte[] d = pak;
        if (ix == null || d == null) return null;
        int[] e = ix.get(key);
        if (e == null) return null;
        int cnt = e[0], off = base + e[1];
        short[] out = new short[cnt];
        int pred = 0, idx = 0;
        for (int i = 0; i < cnt; i++) {
            int code = (d[off + (i >> 1)] >> ((i & 1) * 4)) & 15;
            int st = STEP[idx], diff = st >> 3;
            if ((code & 4) != 0) diff += st;
            if ((code & 2) != 0) diff += st >> 1;
            if ((code & 1) != 0) diff += st >> 2;
            pred = (code & 8) != 0 ? pred - diff : pred + diff;
            if (pred > 32767) pred = 32767; else if (pred < -32768) pred = -32768;
            idx += IDX[code];
            if (idx < 0) idx = 0; else if (idx > 88) idx = 88;
            out[i] = (short) pred;
        }
        return out;
    }

    /** Junta varias frases con una pausa corta entre ellas (como habla Waze). */
    static short[] join(String... keys) {
        List<short[]> parts = new ArrayList<short[]>();
        int gap = rate * 55 / 1000, total = 0;
        for (String k : keys) {
            if (k == null) continue;
            short[] p = pcm(k);
            if (p == null) return null;
            parts.add(p);
            total += p.length;
        }
        if (parts.isEmpty()) return null;
        total += gap * (parts.size() - 1) + rate / 20;          // + 50 ms al final: la radio no corta la última sílaba
        short[] out = new short[total];
        int o = 0;
        for (int i = 0; i < parts.size(); i++) {
            short[] p = parts.get(i);
            System.arraycopy(p, 0, out, o, p.length);
            o += p.length + (i < parts.size() - 1 ? gap : 0);
        }
        return out;
    }

    /** Dice las frases (corta lo que estuviera diciendo). false = no se pudo: el que llama usa la voz del sistema. */
    @SuppressWarnings("deprecation")
    static boolean say(Context c, String... keys) {
        if (!load(c)) return false;
        final short[] pcm = join(keys);
        if (pcm == null) return false;
        StringBuilder sb = new StringBuilder();
        for (String k : keys) if (k != null) sb.append(sb.length() > 0 ? " + " : "").append(k);
        lastSaid = sb.toString();
        said++;
        int ms = (int) (pcm.length * 1000L / rate);
        Nav.duck(c, ms + 600);
        synchronized (LOCK) {
            stopTrack();
            try {
                AudioTrack t;
                if (Build.VERSION.SDK_INT >= 21) {
                    android.media.AudioAttributes at = new android.media.AudioAttributes.Builder()
                            .setUsage(android.media.AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE)
                            .setContentType(android.media.AudioAttributes.CONTENT_TYPE_SPEECH).build();
                    AudioFormat af = new AudioFormat.Builder().setSampleRate(rate)
                            .setEncoding(AudioFormat.ENCODING_PCM_16BIT).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build();
                    t = new AudioTrack(at, af, pcm.length * 2, AudioTrack.MODE_STATIC, AudioManager.AUDIO_SESSION_ID_GENERATE);
                } else {
                    t = new AudioTrack(AudioManager.STREAM_MUSIC, rate, AudioFormat.CHANNEL_OUT_MONO,
                            AudioFormat.ENCODING_PCM_16BIT, pcm.length * 2, AudioTrack.MODE_STATIC);
                }
                if (t.write(pcm, 0, pcm.length) < pcm.length || t.getState() != AudioTrack.STATE_INITIALIZED) {
                    t.release();
                    return stream(pcm, ms);                    // radios que no aceptan el modo estático
                }
                t.play();
                track = t;
                final AudioTrack mine = t;
                Nav.UI.postDelayed(new Runnable() {
                    public void run() {
                        synchronized (LOCK) { if (track == mine) stopTrack(); }
                        Nav.abandonNavFocus();
                    }
                }, ms + 400);
                return true;
            } catch (Throwable e) {
                stopTrack();
                return false;
            }
        }
    }

    /** Plan B: la frase por partes en un hilo (modo «stream», el que usa cualquier reproductor). */
    @SuppressWarnings("deprecation")
    private static boolean stream(final short[] pcm, int ms) {
        try {
            int min = AudioTrack.getMinBufferSize(rate, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT);
            if (min <= 0) return false;
            final AudioTrack t;
            if (Build.VERSION.SDK_INT >= 21) {
                android.media.AudioAttributes at = new android.media.AudioAttributes.Builder()
                        .setUsage(android.media.AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE)
                        .setContentType(android.media.AudioAttributes.CONTENT_TYPE_SPEECH).build();
                AudioFormat af = new AudioFormat.Builder().setSampleRate(rate)
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build();
                t = new AudioTrack(at, af, Math.max(min, 8192), AudioTrack.MODE_STREAM, AudioManager.AUDIO_SESSION_ID_GENERATE);
            } else {
                t = new AudioTrack(AudioManager.STREAM_MUSIC, rate, AudioFormat.CHANNEL_OUT_MONO,
                        AudioFormat.ENCODING_PCM_16BIT, Math.max(min, 8192), AudioTrack.MODE_STREAM);
            }
            if (t.getState() != AudioTrack.STATE_INITIALIZED) { t.release(); return false; }
            track = t;
            t.play();
            new Thread(new Runnable() { public void run() {
                try {
                    int o = 0;
                    while (o < pcm.length && track == t) {
                        int n = t.write(pcm, o, Math.min(2048, pcm.length - o));
                        if (n <= 0) break;
                        o += n;
                    }
                } catch (Throwable ignored) { }
            } }, "MaozVoz").start();
            final AudioTrack mine = t;
            Nav.UI.postDelayed(new Runnable() {
                public void run() {
                    synchronized (LOCK) { if (track == mine) stopTrack(); }
                    Nav.abandonNavFocus();
                }
            }, ms + 500);
            return true;
        } catch (Throwable e) {
            return false;
        }
    }

    private static void stopTrack() {
        AudioTrack t = track;
        track = null;
        if (t != null) {
            try { t.stop(); } catch (Throwable ignored) { }
            try { t.release(); } catch (Throwable ignored) { }
        }
    }

    // ───────────────────────── qué decir ─────────────────────────

    /** Clave de la distancia grabada más cercana (null si es menos de 40 m: se dice solo la maniobra). */
    static String dist(double m) {
        if (m < 40) return null;
        int best = DIST[0];
        for (int d : DIST) if (Math.abs(d - m) < Math.abs(best - m)) best = d;
        return "d" + best;
    }

    private static final Pattern EXIT = Pattern.compile("salida (\\d)");

    /** Frase de la maniobra de un paso (null = no hay que decir nada, p. ej. el paso de salida). */
    static String maneuver(Nav.Step st, boolean ahead) {
        if (st == null) return null;
        String ins = st.instruction == null ? "" : st.instruction;
        switch (st.icon) {
            case 9: return ahead ? "llegaras" : "llegaste";
            case 8: {
                Matcher m = EXIT.matcher(ins);
                if (m.find()) {
                    int n = ins.charAt(m.start(1)) - '0';
                    if (n >= 1 && n <= 5) return "red" + n;
                }
                return "red";
            }
            case 4: return "retorno";
            case 1: return "der_s";
            case 7: return "izq_s";
            case 2: return "der";
            case 6: return "izq";
            case 3: return "der_f";
            case 5: return "izq_f";
            default:
                if (ins.startsWith("Sal por") || ins.startsWith("Inicia")) return null;
                if (ins.startsWith("Incorpórate")) return "incorp";
                if (ins.startsWith("Toma el desvío")) return "salida";
                return "recto";
        }
    }

    /**
     * Frases para avisar un paso. distM: lo que falta al giro (NaN = «ahora»); next: el paso siguiente si viene muy
     * pegado (se agrega «Luego, …» como Google), sideDest: -1 izquierda / 1 derecha para la llegada.
     */
    static String[] forStep(Nav.Step st, double distM, Nav.Step next, int sideDest) {
        boolean ahead = !Double.isNaN(distM) && distM >= 40;
        String man = maneuver(st, ahead);
        if (man == null) return null;
        List<String> k = new ArrayList<String>(4);
        if (ahead) k.add(dist(distM));
        if (!ahead && st.icon == 9 && sideDest != 0) man = sideDest > 0 ? "dest_der" : "dest_izq";
        k.add(man);
        if (!ahead && next != null) {
            String nm = maneuver(next, false);
            if (nm != null && !"recto".equals(nm) && next.icon != 9) { k.add("luego"); k.add(nm); }
        }
        return k.toArray(new String[0]);
    }

    /** Motores de voz (texto a voz) instalados en la radio, p. ej. «Google» o «ninguno». */
    static String systemEngines(Context c) {
        try {
            android.content.pm.PackageManager pm = c.getPackageManager();
            List<android.content.pm.ResolveInfo> l = pm.queryIntentServices(new android.content.Intent("android.intent.action.TTS_SERVICE"), 0);
            StringBuilder sb = new StringBuilder();
            if (l != null) for (android.content.pm.ResolveInfo ri : l) {
                CharSequence lab = ri.loadLabel(pm);
                if (sb.length() > 0) sb.append(", ");
                sb.append(lab != null ? lab : ri.serviceInfo.packageName);
            }
            return sb.length() > 0 ? sb.toString() : "ninguno";
        } catch (Throwable e) {
            return "?";
        }
    }

    /** Para el diagnóstico: «voz de MAOZ · 42 frases · última: d300 + der». */
    static String diag(Context c) {
        boolean ok = load(c);
        HashMap<String, int[]> ix = index;
        return String.format(Locale.US, "voz de MAOZ: %s · %d frases · dichas %d · última: %s",
                ok ? "lista" : "no carga", ix == null ? 0 : ix.size(), said, lastSaid.length() == 0 ? "—" : lastSaid);
    }
}
