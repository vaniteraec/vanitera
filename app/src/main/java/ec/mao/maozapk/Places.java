package ec.mao.maozapk;

import android.location.Location;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/**
 * Búsqueda de lugares con datos de OpenStreetMap, sin claves:
 * Photon para sugerencias mientras escribes y Overpass para "cerca de mí".
 */
final class Places {
    private Places() {}

    static final class Place {
        String name, detail, cat;
        double lat, lon;
        float dist = -1f;
    }

    /** Categorías rápidas: etiqueta, filtros de OpenStreetMap. */
    static final String[][] CATS = {
            {"Gasolineras", "[amenity=fuel]", "gasolinera"},
            {"Restaurantes", "[amenity~\"^(restaurant|fast_food)$\"]", "restaurante"},
            {"Farmacias", "[amenity=pharmacy]", "farmacia"},
            {"Cajeros y bancos", "[amenity~\"^(atm|bank)$\"]", "banco"},
            {"Supermercados", "[shop~\"^(supermarket|convenience)$\"]", "supermercado"},
            {"Hospitales", "[amenity~\"^(hospital|clinic)$\"]", "hospital"},
            {"Parqueaderos", "[amenity=parking]", "parqueadero"},
            {"Cafeterías", "[amenity=cafe]", "cafeteria"},
            {"Talleres", "[shop~\"^(car_repair|tyres)$\"]", "taller"},
            {"Centros comerciales", "[shop=mall]", "centro comercial"},
    };

    static List<Place> search(String q, double lat, double lon) throws Exception {
        // Solo Ecuador continental y Galápagos.
        String url = "https://photon.komoot.io/api/?limit=20&bbox=-92.1,-5.1,-75.1,1.7&q=" + URLEncoder.encode(q, "UTF-8")
                + String.format(Locale.US, "&lat=%.5f&lon=%.5f&location_bias_scale=0.3", lat, lon);
        JSONObject root = new JSONObject(get(url));
        JSONArray feats = root.getJSONArray("features");
        List<Place> out = new ArrayList<>();
        for (int i = 0; i < feats.length(); i++) {
            JSONObject f = feats.getJSONObject(i);
            JSONObject pr = f.getJSONObject("properties");
            JSONArray c = f.getJSONObject("geometry").getJSONArray("coordinates");
            Place p = new Place();
            p.lon = c.getDouble(0);
            p.lat = c.getDouble(1);
            String street = pr.optString("street", "");
            String hn = pr.optString("housenumber", "");
            String name = pr.optString("name", "");
            if (name.isEmpty()) name = (street + " " + hn).trim();
            if (name.isEmpty()) continue;
            p.name = name;
            p.cat = catName(pr.optString("osm_value", ""), pr.optString("type", ""));
            List<String> parts = new ArrayList<>();
            if (!street.isEmpty() && !name.startsWith(street)) parts.add((street + " " + hn).trim());
            for (String k : new String[]{"district", "city", "state"}) {
                String v = pr.optString(k, "");
                if (!v.isEmpty() && !parts.contains(v) && !v.equals(name)) parts.add(v);
            }
            p.detail = android.text.TextUtils.join(", ", parts);
            p.dist = dist(lat, lon, p.lat, p.lon);
            if (p.dist > 1_200_000f) continue;
            boolean dup = false;
            for (Place o : out) if (o.name.equalsIgnoreCase(p.name) && dist(o.lat, o.lon, p.lat, p.lon) < 300) { dup = true; break; }
            if (!dup) out.add(p);
        }
        return out;
    }

    private static final String[] OVERPASS = {
            "https://overpass-api.de/api/interpreter",
            "https://overpass.kumi.systems/api/interpreter",
            "https://overpass.private.coffee/api/interpreter"};

    /** Lugares cercanos de una categoría; prueba varios servidores y, si fallan, busca por palabra. */
    static List<Place> nearby(String[] cat, double lat, double lon) throws Exception {
        for (String ep : OVERPASS) {
            try {
                return overpass(ep, cat[1], cat[0], lat, lon);
            } catch (Exception ignored) {
            }
        }
        List<Place> r = search(cat[2], lat, lon);
        Collections.sort(r, (a, b) -> Float.compare(a.dist, b.dist));
        for (Place p : r) p.cat = cat[0];
        return r;
    }

    private static List<Place> overpass(String ep, String filter, String label, double lat, double lon) throws Exception {
        String q = String.format(Locale.US,
                "[out:json][timeout:12];nwr%s(around:5000,%.5f,%.5f);out center 50;", filter, lat, lon);
        JSONObject root = new JSONObject(get(ep + "?data=" + URLEncoder.encode(q, "UTF-8"), 14000));
        JSONArray els = root.getJSONArray("elements");
        List<Place> out = new ArrayList<>();
        for (int i = 0; i < els.length(); i++) {
            JSONObject e = els.getJSONObject(i);
            JSONObject t = e.optJSONObject("tags");
            Place p = new Place();
            if (e.has("lat")) { p.lat = e.getDouble("lat"); p.lon = e.getDouble("lon"); }
            else if (e.has("center")) { p.lat = e.getJSONObject("center").getDouble("lat"); p.lon = e.getJSONObject("center").getDouble("lon"); }
            else continue;
            String name = t == null ? "" : t.optString("name", t.optString("brand", t.optString("operator", "")));
            p.name = name.isEmpty() ? label.replaceAll("s$", "").replace("Cajeros y banco", "Cajero o banco") : name;
            p.cat = label;
            String street = t == null ? "" : t.optString("addr:street", "");
            p.detail = street;
            p.dist = dist(lat, lon, p.lat, p.lon);
            out.add(p);
        }
        Collections.sort(out, (a, b) -> Float.compare(a.dist, b.dist));
        return out.size() > 25 ? new ArrayList<>(out.subList(0, 25)) : out;
    }

    /** Dirección aproximada de un punto (calle, barrio). */
    static String reverse(double lat, double lon) {
        try {
            JSONObject root = new JSONObject(get(String.format(Locale.US,
                    "https://photon.komoot.io/reverse?lat=%.6f&lon=%.6f&limit=1", lat, lon)));
            JSONArray f = root.getJSONArray("features");
            if (f.length() == 0) return null;
            JSONObject pr = f.getJSONObject(0).getJSONObject("properties");
            List<String> parts = new ArrayList<>();
            String name = pr.optString("name", "");
            String street = (pr.optString("street", "") + " " + pr.optString("housenumber", "")).trim();
            if (!name.isEmpty()) parts.add(name);
            if (!street.isEmpty() && !street.equals(name)) parts.add(street);
            String d = pr.optString("district", "");
            if (parts.size() < 2 && !d.isEmpty()) parts.add(d);
            return parts.isEmpty() ? null : android.text.TextUtils.join(", ", parts);
        } catch (Exception e) {
            return null;
        }
    }

    static float dist(double la1, double lo1, double la2, double lo2) {
        float[] r = new float[1];
        Location.distanceBetween(la1, lo1, la2, lo2, r);
        return r[0];
    }

    static String fmtDist(float m) {
        if (m < 0) return "";
        if (m < 1000) return Math.round(m / 10f) * 10 + " m";
        return String.format(Locale.US, "%.1f km", m / 1000f);
    }

    private static String catName(String v, String type) {
        switch (v) {
            case "restaurant": return "Restaurante";
            case "fast_food": return "Comida rápida";
            case "fuel": return "Gasolinera";
            case "pharmacy": return "Farmacia";
            case "hospital": return "Hospital";
            case "clinic": return "Clínica";
            case "bank": return "Banco";
            case "atm": return "Cajero";
            case "supermarket": return "Supermercado";
            case "mall": return "Centro comercial";
            case "cafe": return "Cafetería";
            case "school": return "Escuela";
            case "university": return "Universidad";
            case "parking": return "Parqueadero";
            case "hotel": return "Hotel";
            case "residential": case "house": return "Residencial";
            case "city": case "town": case "village": return "Ciudad";
            default:
                if ("street".equals(type)) return "Calle";
                if ("house".equals(type)) return "Dirección";
                return "Lugar";
        }
    }

    private static String get(String u) throws Exception { return get(u, 15000); }

    private static String get(String u, int readMs) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(u).openConnection();
        c.setConnectTimeout(8000);
        c.setReadTimeout(readMs);
        c.setRequestProperty("User-Agent", "MAOZAPK/1.0 (launcher personal de auto)");
        c.setRequestProperty("Accept-Language", "es");
        if (c.getResponseCode() >= 400) { c.disconnect(); throw new Exception("HTTP " + c.getResponseCode()); }
        try (InputStream in = c.getInputStream()) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
            return out.toString("UTF-8");
        } finally {
            c.disconnect();
        }
    }
}
