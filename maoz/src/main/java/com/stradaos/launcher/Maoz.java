package com.stradaos.launcher;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;

import java.io.File;
import java.util.regex.Pattern;

/**
 * MAOZ: ajustes de fábrica propios sobre la base de StradaOS (GPL-3.0).
 * Solo se aplican una vez, en la primera apertura; después manda lo que la persona cambie en Ajustes.
 */
final class Maoz {
    private Maoz() { }

    static final String NAME = "MAOZ";
    /** Mapa de todo Ecuador (incluye Guayaquil, Manta, Puerto Viejo y toda la provincia de Manabí). */
    static final String MAP_PATH = "south-america/ecuador.map";
    static final String MAP_NAME = "Ecuador";

    static void defaults(SharedPreferences p) {
        if (p.getBoolean("maoz_defaults", false)) return;
        SharedPreferences.Editor e = p.edit();
        e.putBoolean("maoz_defaults", true);
        e.putString("lang", "es");
        // iPhone: solo el botón de CarPlay (abre T-Link / ZLink de la pantalla); sin Android Auto
        e.putString("conn_buttons", "cp");
        // navegación integrada en el mapa: el mapa nunca se cierra y la música sigue sonando
        e.putString("nav_app", "internal");
        e.putBoolean("nav_voice", true);
        // carátulas de Spotify por Bluetooth: se buscan por título y artista y se guardan en el equipo
        e.putBoolean("cover_online", true);
        // audio Bluetooth como un parlante: al conectar el celular abre un instante la app BT y vuelve
        e.putBoolean("bt_open_connect", true);
        // ahorro de datos: sin buscar actualizaciones en internet
        e.putBoolean("auto_update", false);
        e.putString("speed_unit", "kmh");
        e.putString("car_name", "Chevrolet Sail 1.4");
        e.putString("car_tag", "2015");
        e.apply();
    }

    /** Si no hay mapa sin conexión, empieza a bajar el de Ecuador (una sola vez; se puede pausar en Ajustes). */
    static void firstRunMap(final Context c, final SharedPreferences p) {
        if (p.getBoolean("maoz_map_started", false)) return;
        String f = p.getString("map_file", "");
        if (f.length() > 0 && new File(f).isFile()) { p.edit().putBoolean("maoz_map_started", true).apply(); return; }
        new Handler(Looper.getMainLooper()).postDelayed(new Runnable() { public void run() {
            try {
                p.edit().putBoolean("maoz_map_started", true).apply();
                MapDownload.start(c, MAP_PATH, MAP_NAME);
            } catch (Throwable ignored) { }
        }}, 8000);
    }

    // «StradaOS» → «MAOZ» en lo que se ve, sin tocar direcciones web, StradaOS Link ni el crédito del proyecto base
    private static final Pattern BRAND = Pattern.compile("(?<![/@.\\w])StradaOS(?! Link)(?![\\w./-])");

    static String brand(String s) {
        if (s == null || s.indexOf("StradaOS") < 0 || s.contains("Basado en")) return s;
        return BRAND.matcher(s).replaceAll(NAME);
    }
}
