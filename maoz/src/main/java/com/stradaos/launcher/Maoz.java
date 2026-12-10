package com.stradaos.launcher;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.Shader;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.regex.Pattern;

/**
 * MAOZ: ajustes de fábrica, mapa incluido, foto del carro y tema Liquid Glass, sobre la base de StradaOS (GPL-3.0).
 * Los ajustes se aplican una vez por versión de ajustes; después manda lo que la persona cambie en Ajustes.
 */
final class Maoz {
    private Maoz() { }

    static final String NAME = "MAOZ";
    static final int PURPLE = 0xFF8E5CF7;
    /** Mapa incluido en el APK: Guayas, Santa Elena y toda Manabí (Guayaquil, Manta, Puerto Viejo). */
    static final String MAP_ASSET = "maoz/gye-manabi.map";
    static final String MAP_FILE = "gye-manabi.map";
    static final String CAR_ASSET = "maoz/sail.png";
    private static final int DEFAULTS_VERSION = 7;

    static void defaults(Context c, SharedPreferences p) {
        int v = p.getInt("maoz_defaults_v", p.getBoolean("maoz_defaults", false) ? 1 : 0);
        if (v >= DEFAULTS_VERSION) return;
        SharedPreferences.Editor e = p.edit();
        e.putInt("maoz_defaults_v", DEFAULTS_VERSION);
        // versión 7 (3.10): carátula por internet para la pista que manda el Bluetooth (título y artista, sin carátula)
        if (v < 7) e.putBoolean("cover_online", true);
        if (v < 1) {
            e.putString("lang", "es");
            e.putString("nav_app", "internal");      // navegación en el mismo mapa: la música sigue sonando
            e.putBoolean("nav_voice", true);
            e.putBoolean("cover_online", true);      // carátulas recibidas por Bluetooth (se guardan en el equipo)
            e.putBoolean("bt_open_connect", true);   // audio Bluetooth como un parlante
            e.putBoolean("auto_update", false);      // ahorro de datos
            e.putString("speed_unit", "kmh");
        }
        if (v < 2) {
        // versión 2 (pedidos de diciembre de 2026)
        e.putString("conn_buttons", "both");         // Android Auto y CarPlay en el centro, como en StradaOS
        e.putString("car_name", "Chevrolet Sail 1.4");
        e.putString("car_tag", "");                  // sin etiqueta de año
        e.putBoolean("weather_on", false);           // sin temperatura
        e.putInt("accent", PURPLE);
        e.putBoolean("maoz_glass", true);
        e.putInt("dock_count", 8);
        for (int i = 0; i < 10; i++) e.remove("dock_" + i).remove("dock_" + i + "_name");
        if (!p.contains("last_lat")) e.putFloat("last_lat", -2.1700f).putFloat("last_lon", -79.9224f);   // Guayaquil
        }
        // versión 3: saludo para Mao y foto con sombra.
        if (p.getString("user_name", "").trim().length() == 0) e.putString("user_name", "Mao");
        for (int i = 0; i < 10; i++) if ("fn:claude".equals(p.getString("dock_" + i, ""))) e.remove("dock_" + i).remove("dock_" + i + "_name");
        e.remove("claude_key").remove("claude_wake");
        // versión 4: barra inferior ampliada en versiones antiguas.
        if (v < 4) e.putInt("dock_count", 9);
        // versión 5 (3.3): sin el botón de CarPlay en el mapa (Mao no lo usa); queda Android Auto
        if (v < 5 && "both".equals(p.getString("conn_buttons", "both"))) e.putString("conn_buttons", "aa");
        // versión 6: sin escucha del micrófono; cámara siguiendo el rumbo por defecto.
        if (v < 6) {
            if (p.getInt("dock_count", 9) > 8) e.putInt("dock_count", 8);
            if (!p.contains("map_heading")) e.putBoolean("map_heading", true);
            e.remove("voice_engine").remove("jarvis_wake").remove("jarvis_voice").remove("jarvis_deep").remove("jarvis_sens");
            for (int i = 0; i < 10; i++) {
                String dock = p.getString("dock_" + i, "");
                if ("fn:voz".equals(dock) || "voz".equals(dock) || "fn:jarvis".equals(dock) || "jarvis".equals(dock))
                    e.remove("dock_" + i).remove("dock_" + i + "_name");
            }
            deleteLegacyVoiceData(c);
        }
        e.apply();
        installCar(c, v >= 1 && v < 3);
    }

    private static void deleteLegacyVoiceData(final Context c) {
        final File dir = c.getFilesDir();
        new Thread(new Runnable() { public void run() {
            for (String name : new String[]{"vosk-es", "vosk-es.tmp", "vosk-es.zip.part", "jarvis_wake.bin"})
                deleteTree(new File(dir, name));
        } }, "MaozVoiceCleanup").start();
    }

    private static void deleteTree(File f) {
        if (f.isDirectory()) {
            File[] children = f.listFiles();
            if (children != null) for (File child : children) deleteTree(child);
        }
        f.delete();
    }

    // ───────────────────────── kilómetros de hoy ─────────────────────────

    private static android.location.Location tripLast;

    /** Suma la distancia entre lecturas buenas del GPS. Devuelve true si cambió el total que se muestra. */
    static boolean tripStep(Context c, android.location.Location l) {
        SharedPreferences p = c.getSharedPreferences("launcher", 0);
        int today = java.util.Calendar.getInstance().get(java.util.Calendar.DAY_OF_YEAR);
        if (p.getInt("maoz_trip_day", -1) != today) { p.edit().putInt("maoz_trip_day", today).putFloat("maoz_trip_m", 0).apply(); tripM = 0; }
        if (l.hasAccuracy() && l.getAccuracy() > 35) return false;
        if (tripLast == null) { tripLast = l; return false; }
        float d = tripLast.distanceTo(l);
        float dt = Math.max(1, (l.getTime() - tripLast.getTime()) / 1000f);
        if (d < 8 || (l.hasSpeed() && l.getSpeed() < 0.8f && d < 25)) return false;   // carro quieto: ruido del GPS
        tripLast = l;
        if (d / dt > 70) return false;                                                 // salto imposible
        if (Float.isNaN(tripM)) tripM = p.getFloat("maoz_trip_m", 0);
        float before = tripM;
        tripM += d;
        boolean step = (int) (before / 100) != (int) (tripM / 100);                    // cada 100 m
        if (step) p.edit().putFloat("maoz_trip_m", tripM).apply();
        return step;
    }

    private static float tripM = Float.NaN;

    static float tripKm(Context c) {
        SharedPreferences p = c.getSharedPreferences("launcher", 0);
        int today = java.util.Calendar.getInstance().get(java.util.Calendar.DAY_OF_YEAR);
        if (p.getInt("maoz_trip_day", -1) != today) return 0f;
        return (Float.isNaN(tripM) ? p.getFloat("maoz_trip_m", 0) : tripM) / 1000f;
    }

    /** Foto del Chevrolet Sail (sin fondo) si la persona no ha puesto una propia. */
    private static void installCar(Context c, boolean refresh) {
        File f = new File(c.getFilesDir(), CarPhoto.FILE);
        if (f.exists() && !refresh) return;
        copyAsset(c, CAR_ASSET, f);
    }

    private static boolean speedAlerted;

    /** MAOZ 3.2: aviso en pantalla y por voz al pasar el límite (110 por defecto; 0 = apagado). Se rearma al bajar 5. */
    static void speedCheck(Main a, float kmh) {
        int lim = a.getSharedPreferences("launcher", 0).getInt("speed_alert", 110);
        if (lim <= 0) { speedAlerted = false; return; }
        if (kmh >= lim && !speedAlerted) {
            speedAlerted = true;
            Aviso.show(a, "speed", Aviso.RED, "Vas a " + Math.round(kmh) + " km/h", "Límite " + lim + " km/h · baja un poco", 7000, null);
            if (!a.maozResumed()) Aviso.system(a, 7301, "Vas a " + Math.round(kmh) + " km/h", "Límite " + lim + " km/h · baja un poco");
            if (a.getSharedPreferences("launcher", 0).getBoolean("aviso_voice", true))
                Nav.speakRaw(a, "Vas a " + Math.round(kmh) + " kilómetros por hora. Baja un poco.");
        } else if (kmh < lim - 5) speedAlerted = false;
        Aviso.driving(a, kmh);
    }

    /** Copia el mapa incluido a la carpeta de mapas (una vez) y lo deja como mapa sin conexión. */
    static void installMap(final Context ctx, final SharedPreferences p) {
        final Context c = ctx.getApplicationContext();
        String cur = p.getString("map_file", "");
        if (cur.length() > 0 && new File(cur).isFile()) return;
        new Thread(new Runnable() { public void run() {
            File dir = MapDownload.folder(c);
            dir.mkdirs();
            final File dest = new File(dir, MAP_FILE);
            if (!dest.isFile() && !copyAsset(c, MAP_ASSET, dest)) {
                File alt = new File(c.getFilesDir(), MAP_FILE);   // sin permiso de almacenamiento: memoria de la app
                if (!copyAsset(c, MAP_ASSET, alt)) return;
                p.edit().putString("map_file", alt.getAbsolutePath()).apply();
            } else {
                p.edit().putString("map_file", dest.getAbsolutePath()).apply();
            }
            new Handler(Looper.getMainLooper()).post(new Runnable() { public void run() {
                try { LiveMapView.loadFile(c); } catch (Throwable ignored) { }
            }});
        }}, "MaozMapa").start();
    }

    private static boolean copyAsset(Context c, String asset, File dest) {
        File tmp = new File(dest.getAbsolutePath() + ".tmp");
        try {
            InputStream in = c.getAssets().open(asset);
            OutputStream out = new FileOutputStream(tmp);
            byte[] buf = new byte[64 * 1024];
            int n;
            while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
            out.close();
            in.close();
            return tmp.renameTo(dest);
        } catch (Throwable e) {
            tmp.delete();
            return false;
        }
    }

    // ───────────────────────── Liquid Glass ─────────────────────────

    static boolean glass(SharedPreferences p) { return p.getBoolean("maoz_glass", true); }

    /**
     * Colores de las tarjetas sobre el fondo degradado. 3.3: casi opacas (antes eran 86 % transparentes en oscuro
     * y el texto se mezclaba con las manchas del fondo); queda el brillo de arriba y el borde de luz del vidrio.
     */
    static void glassColors(boolean light) {
        if (light) {
            Main.BG = 0xFFEEE8FB; Main.CARD = 0xEBFFFFFF; Main.INNER = 0x1A5A3FA0; Main.BTN = 0x245A3FA0; Main.DOCK = 0xE6FFFFFF;
            Main.TEXT = 0xFF14101F; Main.MUTED = 0xFF5B5276; Main.SOFT = 0xFF2E2745; Main.CIRCLE = 0xEBFFFFFF; Main.ICON = 0xFF2C2445;
        } else {
            Main.BG = 0xFF120C22; Main.CARD = 0xE01B1332; Main.INNER = 0x1FFFFFFF; Main.BTN = 0x2EFFFFFF; Main.DOCK = 0xD9100A1F;
            Main.TEXT = 0xFFF7F5FC; Main.MUTED = 0xFFB3ABCB; Main.SOFT = 0xFFDCD6EC; Main.CIRCLE = 0xE6261C42; Main.ICON = 0xFFFFFFFF;
        }
    }

    /** Vidrio: relleno translúcido con brillo arriba y un borde fino de luz. */
    static GradientDrawable glassDrawable(int color, float radiusPx, float density, boolean light) {
        int a = (color >>> 24) & 0xFF;
        // En oscuro, un blanco casi opaco (pastillas sobre el mapa) sería ilegible con texto claro: vidrio violeta oscuro.
        if (!light && (color & 0xFFFFFF) == 0xFFFFFF && a > 0x80) color = (Math.min(a, 0xD9) << 24) | 0x2A2140;
        a = (color >>> 24) & 0xFF;
        int top = (Math.min(255, a + (light ? 40 : 22)) << 24) | (color & 0xFFFFFF);
        GradientDrawable d = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, new int[]{top, color});
        d.setCornerRadius(radiusPx);
        d.setStroke(Math.max(1, Math.round(density)), light ? 0xB3FFFFFF : 0x33FFFFFF);
        return d;
    }

    /** Un color translúcido ya mezclado sobre otro opaco (ventanas y paneles: nada se ve a través). */
    static int solid(int c, int base) {
        int a = (c >>> 24) & 0xFF;
        if (a == 255) return c;
        float f = a / 255f;
        int r = Math.round(((c >> 16) & 0xFF) * f + ((base >> 16) & 0xFF) * (1 - f));
        int g = Math.round(((c >> 8) & 0xFF) * f + ((base >> 8) & 0xFF) * (1 - f));
        int b = Math.round((c & 0xFF) * f + (base & 0xFF) * (1 - f));
        return 0xFF000000 | (r << 16) | (g << 8) | b;
    }

    /** Fondo del inicio: degradado morado con manchas de luz suaves (pintado una vez, a media resolución). */
    static Bitmap glassBackground(int w, int h, boolean light, int accent) {
        int bw = Math.max(2, w / 2), bh = Math.max(2, h / 2);
        Bitmap b = Bitmap.createBitmap(bw, bh, Bitmap.Config.RGB_565);
        Canvas cv = new Canvas(b);
        Paint pt = new Paint(Paint.ANTI_ALIAS_FLAG);
        int c0 = light ? 0xFFF4EFFF : 0xFF22124A, c1 = light ? 0xFFD9CEF7 : 0xFF0B0816;
        pt.setShader(new LinearGradient(0, 0, bw, bh, c0, c1, Shader.TileMode.CLAMP));
        cv.drawRect(0, 0, bw, bh, pt);
        blob(cv, pt, bw * 0.18f, bh * 0.25f, bw * 0.45f, (accent & 0xFFFFFF) | (light ? 0x55000000 : 0x66000000));
        blob(cv, pt, bw * 0.85f, bh * 0.15f, bw * 0.35f, light ? 0x4D6FA8FF : 0x553B6CFF);
        blob(cv, pt, bw * 0.65f, bh * 0.95f, bw * 0.50f, light ? 0x40E07BD8 : 0x4DB04BD0);
        return b;
    }

    private static void blob(Canvas cv, Paint pt, float x, float y, float r, int color) {
        pt.setShader(new RadialGradient(x, y, r, color, color & 0xFFFFFF, Shader.TileMode.CLAMP));
        cv.drawCircle(x, y, r, pt);
    }

    // «StradaOS» → «MAOZ» en lo que se ve, sin tocar direcciones web, StradaOS Link ni el crédito del proyecto base
    private static final Pattern BRAND = Pattern.compile("(?<![/@.\\w])StradaOS(?! Link)(?![\\w./-])");

    static String brand(String s) {
        if (s == null || s.indexOf("StradaOS") < 0 || s.contains("Basado en")) return s;
        return BRAND.matcher(s).replaceAll(NAME);
    }
}
