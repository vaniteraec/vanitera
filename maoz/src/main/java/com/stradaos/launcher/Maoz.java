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
    private static final int DEFAULTS_VERSION = 4;

    static void defaults(Context c, SharedPreferences p) {
        int v = p.getInt("maoz_defaults_v", p.getBoolean("maoz_defaults", false) ? 1 : 0);
        if (v >= DEFAULTS_VERSION) return;
        SharedPreferences.Editor e = p.edit();
        e.putInt("maoz_defaults_v", DEFAULTS_VERSION);
        if (v < 1) {
            e.putString("lang", "es");
            e.putString("nav_app", "internal");      // navegación en el mismo mapa: la música sigue sonando
            e.putBoolean("nav_voice", true);
            e.putBoolean("cover_online", true);      // carátulas de Spotify por Bluetooth (se guardan en el equipo)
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
        // versión 3: saludo para Mao, comandos de voz sin IA en lugar de Claude, foto con sombra
        if (p.getString("user_name", "").trim().length() == 0) e.putString("user_name", "Mao");
        for (int i = 0; i < 10; i++) if ("fn:claude".equals(p.getString("dock_" + i, ""))) e.remove("dock_" + i).remove("dock_" + i + "_name");
        e.remove("claude_key").remove("claude_wake");
        // versión 4: Jarvis + Sonido en la barra (9 botones: … Spotify, Jarvis, Sonido, Ajustes, Apps)
        if (v < 4) e.putInt("dock_count", 9);
        e.apply();
        installCar(c, v >= 1 && v < 3);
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
            a.maozToast("Vas a " + Math.round(kmh) + " km/h · límite " + lim);
            Jarvis.say(a, "Vas a " + Math.round(kmh) + " kilómetros por hora. Baja un poco.");
        } else if (kmh < lim - 5) speedAlerted = false;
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

    /** Colores translúcidos de las tarjetas: el fondo degradado se ve a través del vidrio. */
    static void glassColors(boolean light) {
        if (light) {
            Main.BG = 0xFFEEE8FB; Main.CARD = 0x9EFFFFFF; Main.INNER = 0x73FFFFFF; Main.BTN = 0x8CFFFFFF; Main.DOCK = 0xA6FFFFFF;
            Main.TEXT = 0xFF1B1530; Main.MUTED = 0xFF6A6185; Main.SOFT = 0xFF3B3352; Main.CIRCLE = 0xB3FFFFFF; Main.ICON = 0xFF2C2445;
        } else {
            Main.BG = 0xFF120C22; Main.CARD = 0x24FFFFFF; Main.INNER = 0x1AFFFFFF; Main.BTN = 0x26FFFFFF; Main.DOCK = 0x40000000;
            Main.TEXT = 0xFFF4F1FB; Main.MUTED = 0xFFA79FC0; Main.SOFT = 0xFFD4CDE6; Main.CIRCLE = 0x24FFFFFF; Main.ICON = 0xFFFFFFFF;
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
