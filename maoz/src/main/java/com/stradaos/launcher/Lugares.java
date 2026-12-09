package com.stradaos.launcher;

import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;

/**
 * MAOZ 3.5: todos los lugares de Guayas y Manabí sin internet (consultorios, torres médicas, gasolineras, farmacias,
 * restaurantes, bancos…), unos 71 mil, desde Overture Maps (© Overture Maps Foundation, licencia CDLA Permissive 2.0).
 *
 * El archivo assets/maoz/lugares.db (SQLite con índice de texto FTS4) se copia una sola vez a la memoria de la radio
 * y se consulta en milisegundos: así salen «Omni Hospital Torre 1», «Primax Juan Tanca Marengo» o «Clínica Úraga»
 * mientras se escribe. Se arma con tools/lugares_db.py.
 */
final class Lugares {
    private Lugares() { }

    /** Subirlo cada vez que cambie el archivo de assets (se vuelve a copiar). */
    static final int VERSION = 1;
    private static final String ASSET = "maoz/lugares.db";

    private static Context app;
    private static SQLiteDatabase db;
    private static boolean failed;
    private static Thread copying;

    static final class Hit {
        long id;
        String name, sub;
        double lat, lon, cf, score, distM;
        int group;
    }

    /** Al arrancar: copia la base en segundo plano para que la primera búsqueda ya sea instantánea. */
    static void warm(Context c) {
        if (c == null) return;
        synchronized (Lugares.class) {
            if (app == null) app = c.getApplicationContext();
            if (db != null || failed || copying != null) return;
            copying = new Thread(new Runnable() { public void run() { open(); } }, "MaozLugares");
            copying.setPriority(Thread.MIN_PRIORITY);
            copying.start();
        }
    }

    static boolean ready() { return db != null; }

    private static synchronized SQLiteDatabase open() {
        if (db != null || failed) return db;
        if (app == null) return null;
        try {
            File dir = app.getFilesDir();
            File f = new File(dir, "lugares-" + VERSION + ".db");
            if (!f.exists() || f.length() < 1024 * 1024) {
                File tmp = new File(dir, "lugares.tmp");
                InputStream in = app.getAssets().open(ASSET);
                FileOutputStream out = new FileOutputStream(tmp);
                try {
                    byte[] b = new byte[64 * 1024];
                    int n;
                    while ((n = in.read(b)) > 0) out.write(b, 0, n);
                    out.getFD().sync();
                } finally {
                    try { in.close(); } catch (Throwable ignored) { }
                    out.close();
                }
                if (!tmp.renameTo(f)) throw new IllegalStateException("rename");
                for (int v = 0; v < VERSION; v++) new File(dir, "lugares-" + v + ".db").delete();
            }
            db = SQLiteDatabase.openDatabase(f.getPath(), null, SQLiteDatabase.OPEN_READONLY | SQLiteDatabase.NO_LOCALIZED_COLLATORS);
            LiveMapView.redrawFileTiles();
        } catch (Throwable e) {
            failed = true;
            android.util.Log.w("MaozLugares", "sin base de lugares: " + e);
        }
        return db;
    }

    private static SQLiteDatabase get(Context c) {
        if (db != null) return db;
        if (app == null && c != null) app = c.getApplicationContext();
        return open();
    }

    // ───────────────────────── texto ─────────────────────────

    static String norm(String s) {
        if (s == null) return "";
        String d = Normalizer.normalize(s.toLowerCase(Locale.ROOT), Normalizer.Form.NFD).replaceAll("\\p{M}+", "");
        return d.replaceAll("[^a-z0-9]+", " ").trim();
    }

    private static final HashSet<String> STOP = new HashSet<String>(java.util.Arrays.asList(
        "de", "del", "la", "las", "el", "los", "y", "en", "a", "al", "por", "the"));
    /** Palabras que describen el tipo de lugar: ayudan poco a distinguir y que falten no importa tanto. */
    private static final HashSet<String> GENERIC = new HashSet<String>(java.util.Arrays.asList(
        "centro", "clinica", "clinicas", "hospital", "consultorio", "consultorios", "dr", "dra", "doctor", "doctora",
        "medico", "medica", "medicos", "dermatologico", "dermatologica", "dermatologo", "dermatologia", "odontologico",
        "odontologia", "dental", "farmacia", "farmacias", "gasolinera", "restaurante", "tienda", "edificio", "laboratorio",
        "especialidades", "policlinico", "almacen", "supermercado", "banco", "hotel", "colegio", "escuela", "iglesia",
        "parque", "local", "oficina", "cdla", "ciudadela", "avenida", "av", "calle", "via"));

    private static String[] tokens(String q) {
        String[] all = norm(q).split(" ");
        ArrayList<String> t = new ArrayList<String>();
        for (String w : all) if (w.length() > 0 && !STOP.contains(w)) t.add(w);
        if (t.isEmpty()) for (String w : all) if (w.length() > 0) t.add(w);
        if (t.size() > 6) t = new ArrayList<String>(t.subList(0, 6));
        return t.toArray(new String[0]);
    }

    /** Término para FTS: prefijo, salvo números que no son lo último que se escribió. */
    private static String term(String t, boolean last) {
        if (t.length() == 1 && !Character.isDigit(t.charAt(0)) && !last) return null;   // una letra suelta frena la búsqueda
        if (Character.isDigit(t.charAt(0)) && !last) return t;
        return t + "*";
    }

    private static String match(String[] t, int skip, int joinAt) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < t.length; i++) {
            if (i == skip) continue;
            String w = t[i];
            boolean last = i == t.length - 1;
            if (i == joinAt && i + 1 < t.length) { w = t[i] + t[i + 1]; last = i + 1 == t.length - 1; i++; }
            String x = term(w, last);
            if (x == null) continue;
            if (sb.length() > 0) sb.append(' ');
            sb.append(x);
        }
        return sb.toString();
    }

    private static void run(SQLiteDatabase d, String m, double lat, double lon, int limit, HashMap<Long, Hit> into) {
        if (m == null || m.length() == 0) return;
        String order = Double.isNaN(lat) ? "p.cf DESC"
            : "(p.la-(" + lat + "))*(p.la-(" + lat + "))+(p.lo-(" + lon + "))*(p.lo-(" + lon + "))";
        Cursor c = null;
        try {
            c = d.rawQuery("SELECT p.id,p.n,p.s,p.la,p.lo,p.cf,p.g FROM f JOIN p ON p.id=f.docid WHERE f MATCH ? ORDER BY " + order
                + " LIMIT " + limit, new String[]{m});
            while (c.moveToNext()) {
                long id = c.getLong(0);
                if (into.containsKey(id)) continue;
                Hit h = new Hit();
                h.id = id; h.name = c.getString(1); h.sub = c.getString(2);
                h.lat = c.getDouble(3); h.lon = c.getDouble(4); h.cf = c.getDouble(5); h.group = c.getInt(6);
                into.put(id, h);
            }
        } catch (Throwable e) {
            android.util.Log.w("MaozLugares", "consulta «" + m + "»: " + e);
        } finally {
            if (c != null) c.close();
        }
    }

    private static boolean wordStarts(String[] words, String t) {
        for (String w : words) if (w.startsWith(t)) return true;
        return false;
    }

    /**
     * Búsqueda por nombre o dirección, de lo más parecido a lo menos, con la distancia de desempate.
     * Primero todas las palabras; si salen pocos, prueba sin una palabra o con palabras sueltas (por si falta un
     * nombre como «centro dermatológico» y el lugar se llama «Clínica Úraga»).
     */
    static List<Hit> search(Context ctx, String q, double lat, double lon, int limit) {
        List<Hit> out = new ArrayList<Hit>();
        SQLiteDatabase d = get(ctx);
        if (d == null || q == null) return out;
        final String[] t = tokens(q);
        if (t.length == 0) return out;
        HashMap<Long, Hit> c = new HashMap<Long, Hit>();
        run(d, match(t, -1, -1), lat, lon, 400, c);
        for (int i = 0; i + 1 < t.length; i++) run(d, match(t, -1, i), lat, lon, 200, c);     // «omni hospital» → «omnihospital»
        if (c.size() < limit && t.length >= 2) {
            for (int i = 0; i < t.length; i++) run(d, match(t, i, -1), lat, lon, 150, c);
            if (c.size() < limit) {
                for (String w : t) if (w.length() >= 3 && !GENERIC.contains(w)) run(d, term(w, true), lat, lon, 120, c);
            }
        }
        String qn = norm(q);
        int specific = 0;
        for (String w : t) if (!GENERIC.contains(w)) specific++;
        double total = 0;
        for (String w : t) total += 3 * (GENERIC.contains(w) ? 0.35 : 1);
        for (Hit h : c.values()) {
            String nn = norm(h.name);
            String[] nw = nn.split(" ");
            String joined = nn.replace(" ", "");
            String[] sw = norm(h.sub).split(" ");
            double s = 0, miss = 0;
            int nameHits = 0;
            for (String w : t) {
                double wt = GENERIC.contains(w) ? 0.35 : 1;
                if (wordStarts(nw, w) || (w.length() >= 4 && joined.contains(w))) { s += 3 * wt; if (wt == 1) nameHits++; }
                else if (wordStarts(sw, w)) s += 1.2 * wt;
                else miss += wt == 1 ? 25 : 8;
            }
            double sc = s / total * 100 - miss;
            if (specific > 0 && nameHits == specific) sc += 25;
            if (nn.startsWith(qn)) sc += 20;
            if (nn.equals(qn)) sc += 15;
            sc += h.cf * 8;
            if (h.group == 1) sc += 3;
            if (h.sub != null && h.sub.startsWith("Edificio")) sc += 3;
            if (!Double.isNaN(lat)) {
                h.distM = dist(lat, lon, h.lat, h.lon);
                sc -= 9 * Math.log10(1 + h.distM / 1000.0);
            } else h.distM = Double.NaN;
            h.score = sc;
            out.add(h);
        }
        Collections.sort(out, new Comparator<Hit>() {
            public int compare(Hit a, Hit b) { return Double.compare(b.score, a.score); }
        });
        // el mismo nombre repetido muy cerca (sucursal y su cajero, etc.) se muestra una vez
        List<Hit> res = new ArrayList<Hit>();
        for (Hit h : out) {
            boolean dup = false;
            for (Hit o : res) if (o.name.equalsIgnoreCase(h.name) && dist(o.lat, o.lon, h.lat, h.lon) < 120) { dup = true; break; }
            if (!dup) res.add(h);
            if (res.size() >= limit) break;
        }
        return res;
    }

    /** Lugares de una categoría (las de los botones del buscador y de la voz), del más cercano al más lejano. */
    static List<Hit> near(Context ctx, String cat, double lat, double lon, int limit) {
        List<Hit> out = new ArrayList<Hit>();
        SQLiteDatabase d = get(ctx);
        if (d == null || cat == null) return out;
        String where;
        if ("pharmacy".equals(cat)) where = "g=2";
        else if ("hospital".equals(cat)) where = "c IN ('hospital','emergency_or_urgent_care_facility','emergency_department','outpatient_care_facility','specialized_medical_facility','primary_care_or_general_clinic','building') AND (g=1)";
        else if ("health".equals(cat)) where = "g IN (1,2)";
        else if ("fuel".equals(cat)) where = "c='gas_station'";
        else if ("food".equals(cat)) where = "g=4";
        else if ("parking".equals(cat)) where = "c='parking'";
        else if ("cafe".equals(cat)) where = "c IN ('cafe','coffee_shop')";
        else if ("bank".equals(cat)) where = "c IN ('bank_or_credit_union','atm')";
        else return out;
        if (Double.isNaN(lat) || Double.isNaN(lon)) { lat = -2.17; lon = -79.92; }
        double[] boxes = {0.03, 0.08, 0.25, 4};
        for (double b : boxes) {
            out.clear();
            Cursor c = null;
            try {
                c = d.rawQuery("SELECT id,n,s,la,lo,cf,g FROM p WHERE la BETWEEN ? AND ? AND lo BETWEEN ? AND ? AND " + where,
                    new String[]{String.valueOf(lat - b), String.valueOf(lat + b), String.valueOf(lon - b), String.valueOf(lon + b)});
                while (c.moveToNext()) {
                    Hit h = new Hit();
                    h.id = c.getLong(0); h.name = c.getString(1); h.sub = c.getString(2);
                    h.lat = c.getDouble(3); h.lon = c.getDouble(4); h.cf = c.getDouble(5); h.group = c.getInt(6);
                    h.distM = dist(lat, lon, h.lat, h.lon);
                    if (h.cf < 0.35 && !"building".equals(cat)) h.distM += 400;     // poco confiables: un poco más atrás
                    out.add(h);
                }
            } catch (Throwable e) {
                android.util.Log.w("MaozLugares", "categoría " + cat + ": " + e);
            } finally {
                if (c != null) c.close();
            }
            if (out.size() >= limit) break;
        }
        Collections.sort(out, new Comparator<Hit>() {
            public int compare(Hit a, Hit b) { return Double.compare(a.distM, b.distM); }
        });
        for (Hit h : out) h.distM = dist(lat, lon, h.lat, h.lon);
        return out.size() > limit ? new ArrayList<Hit>(out.subList(0, limit)) : out;
    }

    /** Puntos para dibujar en el mapa de cerca (solo los grupos que sirven al manejar). */
    static List<Hit> inBox(double s, double w, double n, double e, int max) {
        List<Hit> out = new ArrayList<Hit>();
        SQLiteDatabase d = db;
        if (d == null) return out;
        Cursor c = null;
        try {
            c = d.rawQuery("SELECT id,n,la,lo,g,cf FROM p WHERE la BETWEEN ? AND ? AND lo BETWEEN ? AND ? AND g IN (1,2,3,4,5,6,11) AND cf>=0.5 ORDER BY cf DESC LIMIT " + max,
                new String[]{String.valueOf(s), String.valueOf(n), String.valueOf(w), String.valueOf(e)});
            while (c.moveToNext()) {
                Hit h = new Hit();
                h.id = c.getLong(0); h.name = c.getString(1); h.lat = c.getDouble(2); h.lon = c.getDouble(3);
                h.group = c.getInt(4); h.cf = c.getDouble(5);
                out.add(h);
            }
        } catch (Throwable ex) {
            android.util.Log.w("MaozLugares", "mapa: " + ex);
        } finally {
            if (c != null) c.close();
        }
        return out;
    }

    static Nav.Place place(Hit h) {
        Nav.Place p = new Nav.Place();
        p.name = h.name;
        p.sub = h.sub;
        p.lat = h.lat;
        p.lon = h.lon;
        p.offline = true;
        return p;
    }

    static double dist(double la1, double lo1, double la2, double lo2) {
        double dy = (la2 - la1) * 111320.0, dx = (lo2 - lo1) * 111320.0 * Math.cos(Math.toRadians((la1 + la2) * 0.5));
        return Math.sqrt(dx * dx + dy * dy);
    }
}
