package com.twcore.launcher;

import android.app.Activity;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.drawable.Drawable;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

/** Lista de apps instaladas (con caché) y reglas para auto-asignar accesos. */
public final class Apps {

    public static final class App {
        public String label;
        public String norm;
        public String pkg;
        public String cls;
        ResolveInfo ri;
        Drawable icon;

        public String flat() { return pkg + "/" + cls; }
    }

    private static List<App> cache;
    public static int version = 0;

    private Apps() {}

    public static synchronized void invalidate() {
        cache = null;
        version++;
    }

    public static synchronized List<App> load(Context c) {
        if (cache != null) return cache;
        PackageManager pm = c.getPackageManager();
        Intent i = new Intent(Intent.ACTION_MAIN);
        i.addCategory(Intent.CATEGORY_LAUNCHER);
        List<ResolveInfo> ris = pm.queryIntentActivities(i, 0);
        List<App> out = new ArrayList<App>();
        for (ResolveInfo ri : ris) {
            if (ri.activityInfo == null) continue;
            if (ri.activityInfo.packageName.equals(c.getPackageName())) continue;
            App a = new App();
            a.ri = ri;
            a.pkg = ri.activityInfo.packageName;
            a.cls = ri.activityInfo.name;
            CharSequence l = ri.loadLabel(pm);
            a.label = l == null ? a.pkg : l.toString().trim();
            a.norm = norm(a.label);
            out.add(a);
        }
        Collections.sort(out, new Comparator<App>() {
            @Override public int compare(App x, App y) { return x.norm.compareTo(y.norm); }
        });
        cache = out;
        return out;
    }

    public static Drawable icon(Context c, App a) {
        if (a.icon == null) {
            try { a.icon = a.ri.loadIcon(c.getPackageManager()); } catch (Exception e) { a.icon = null; }
        }
        return a.icon;
    }

    /** minúsculas y sin tildes: "Música" -> "musica" */
    public static String norm(String s) {
        if (s == null) return "";
        String n = Normalizer.normalize(s, Normalizer.Form.NFD).replaceAll("\\p{M}", "");
        return n.toLowerCase(Locale.ROOT).replace('-', ' ').replaceAll("\\s+", " ").trim();
    }

    public static App byFlat(Context c, String flat) {
        if (flat == null) return null;
        for (App a : load(c)) if (a.flat().equals(flat)) return a;
        // la actividad cambió de nombre tras una actualización: buscar por paquete
        int slash = flat.indexOf('/');
        if (slash > 0) {
            String p = flat.substring(0, slash);
            for (App a : load(c)) if (a.pkg.equals(p)) return a;
        }
        return null;
    }

    public static boolean launch(Activity act, App a) {
        try {
            Intent i = new Intent(Intent.ACTION_MAIN);
            i.addCategory(Intent.CATEGORY_LAUNCHER);
            i.setComponent(new ComponentName(a.pkg, a.cls));
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED);
            act.startActivity(i);
            act.overridePendingTransition(0, 0);
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    /** Busca una app por nombre hablado/escrito. */
    public static App match(Context c, String q) {
        q = norm(q);
        if (q.length() < 2) return null;
        App best = null;
        int bestScore = 0;
        for (App a : load(c)) {
            int s = 0;
            if (a.norm.equals(q)) s = 100;
            else if (a.norm.startsWith(q)) s = 80;
            else if (q.length() >= 3 && a.norm.contains(q)) s = 60;
            else if (a.norm.length() >= 3 && q.contains(a.norm)) s = 40 + a.norm.length();
            if (s > bestScore) { bestScore = s; best = a; }
        }
        return best;
    }

    // ---------- auto-asignación por acceso ----------

    public static App auto(Context c, String id) {
        if ("nav".equals(id)) return find(c,
                new String[]{"waze", "mapas", "maps"},
                new String[]{"com.waze", "com.google.android.apps.maps", "com.google.android.apps.mapslite",
                        "net.osmand", "net.osmand.plus", "com.here.app.maps", "com.sygic.aura"},
                new String[]{"waze", "navi", "gps", "mapa"},
                new String[]{"waze", "navi", "maps"});
        if ("music".equals(id)) return find(c,
                new String[]{"musica", "music"},
                new String[]{"com.google.android.apps.youtube.music", "com.spotify.music", "com.spotify.lite"},
                new String[]{"musica", "music", "audio"},
                new String[]{"music"});
        if ("carplay".equals(id)) return find(c,
                new String[]{"t link 5", "tlink 5", "tlink5", "t link", "do phone play", "zlink", "carplay"},
                new String[]{},
                new String[]{"t link", "tlink", "zlink", "carplay", "car play", "autokit", "carlink", "phone play", "android auto"},
                new String[]{"tlink", "zlink", "carplay", "autokit", "carlink", "phonelink"});
        if ("phone".equals(id)) return find(c,
                new String[]{"bluetooth", "telefono", "phone", "bt"},
                new String[]{},
                new String[]{"bluetooth", "telefono", "phone", "llamada"},
                new String[]{"btphone", "bluetooth", "bt.phone", ".bt"});
        if ("radio".equals(id)) return find(c,
                new String[]{"radio", "fm"},
                new String[]{},
                new String[]{"radio", " fm"},
                new String[]{"radio"});
        if ("camera".equals(id)) return find(c,
                new String[]{"camara", "camera", "reversa", "avin", "dvr"},
                new String[]{},
                new String[]{"camara", "camera", "reversa", "avin", "dvr", "rear", "aux"},
                new String[]{"backcar", "rearview", "reverse", "avin", "camera", "dvr"});
        if ("vehicle".equals(id)) return find(c,
                new String[]{"ajustes del vehiculo", "ajustes del coche", "car settings", "vehiculo", "ajustes del carro"},
                new String[]{"com.syu.carinfo", "com.syu.carsetting", "com.syu.ms"},
                new String[]{"vehiculo", "coche", "del carro", "car setting", "car info"},
                new String[]{"carinfo", "carset", "carsetting"});
        if ("dsp".equals(id)) return find(c,
                new String[]{"dsp", "ecualizador", "equalizer", "sonido"},
                new String[]{"com.syu.dsp"},
                new String[]{"dsp", "ecualizador"},
                new String[]{"dsp"});
        if ("settings".equals(id)) return find(c,
                new String[]{"ajustes", "settings", "configuracion"},
                new String[]{"com.android.settings"},
                new String[]{},
                new String[]{});
        return null;
    }

    private static App find(Context c, String[] exactLabels, String[] pkgs, String[] labelKeys, String[] pkgKeys) {
        List<App> all = load(c);
        for (String l : exactLabels) for (App a : all) if (a.norm.equals(l)) return a;
        for (String p : pkgs) for (App a : all) if (a.pkg.equals(p)) return a;
        for (String k : labelKeys) for (App a : all) if (a.norm.contains(k)) return a;
        for (String k : pkgKeys) for (App a : all) {
            if (a.pkg.equals("com.android.settings")) continue;
            if (a.pkg.toLowerCase(Locale.ROOT).contains(k)) return a;
        }
        return null;
    }
}
