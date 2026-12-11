package ec.mao.maozapk;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Ruta en auto con indicaciones en español, calculada por Valhalla (OpenStreetMap). */
final class Route {
    static final class Maneuver {
        int type, shapeIndex;
        String text = "", verbal = "", street = "";
        double lengthM, timeS;
    }

    final List<double[]> pts = new ArrayList<>();   // {lat, lon}
    final double[] cum;                              // distancia acumulada en metros
    final List<Maneuver> maneuvers = new ArrayList<>();
    final double totalM, totalS;
    String destName = "";

    private Route(List<double[]> p, List<Maneuver> m, double totalS) {
        pts.addAll(p);
        maneuvers.addAll(m);
        cum = new double[pts.size()];
        for (int i = 1; i < pts.size(); i++) cum[i] = cum[i - 1] + dist(pts.get(i - 1), pts.get(i));
        totalM = cum.length == 0 ? 0 : cum[cum.length - 1];
        this.totalS = totalS;
    }

    static Route request(double fromLat, double fromLon, double toLat, double toLon, double heading) throws Exception {
        JSONObject req = new JSONObject();
        JSONArray locs = new JSONArray();
        JSONObject a = new JSONObject().put("lat", fromLat).put("lon", fromLon);
        if (heading >= 0) a.put("heading", (int) heading).put("heading_tolerance", 60);
        locs.put(a);
        locs.put(new JSONObject().put("lat", toLat).put("lon", toLon));
        req.put("locations", locs);
        req.put("costing", "auto");
        req.put("directions_options", new JSONObject().put("language", "es-ES").put("units", "kilometers"));
        String url = "https://valhalla1.openstreetmap.de/route?json=" + URLEncoder.encode(req.toString(), "UTF-8");
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setConnectTimeout(10000);
        c.setReadTimeout(20000);
        c.setRequestProperty("User-Agent", "MAOZAPK/1.0 (launcher personal de auto)");
        String body;
        try (InputStream in = c.getResponseCode() >= 400 ? c.getErrorStream() : c.getInputStream()) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while (in != null && (n = in.read(buf)) > 0) out.write(buf, 0, n);
            body = out.toString("UTF-8");
        } finally {
            c.disconnect();
        }
        JSONObject root = new JSONObject(body);
        if (!root.has("trip")) throw new Exception(root.optString("error", "Sin ruta"));
        JSONObject trip = root.getJSONObject("trip");
        JSONObject leg = trip.getJSONArray("legs").getJSONObject(0);
        List<double[]> pts = decode(leg.getString("shape"));
        List<Maneuver> ms = new ArrayList<>();
        JSONArray arr = leg.getJSONArray("maneuvers");
        for (int i = 0; i < arr.length(); i++) {
            JSONObject o = arr.getJSONObject(i);
            Maneuver m = new Maneuver();
            m.type = o.optInt("type");
            m.shapeIndex = o.optInt("begin_shape_index");
            m.text = o.optString("instruction", "");
            m.verbal = o.optString("verbal_pre_transition_instruction", m.text);
            JSONArray sn = o.optJSONArray("street_names");
            if (sn != null && sn.length() > 0) m.street = sn.optString(0);
            m.lengthM = o.optDouble("length", 0) * 1000.0;
            m.timeS = o.optDouble("time", 0);
            ms.add(m);
        }
        return new Route(pts, ms, trip.getJSONObject("summary").optDouble("time", 0));
    }

    /** Polilínea codificada con precisión 6. */
    private static List<double[]> decode(String s) {
        List<double[]> out = new ArrayList<>();
        int i = 0, lat = 0, lon = 0;
        while (i < s.length()) {
            int r = 0, sh = 0, b;
            do { b = s.charAt(i++) - 63; r |= (b & 0x1f) << sh; sh += 5; } while (b >= 0x20);
            lat += (r & 1) != 0 ? ~(r >> 1) : (r >> 1);
            r = 0; sh = 0;
            do { b = s.charAt(i++) - 63; r |= (b & 0x1f) << sh; sh += 5; } while (b >= 0x20);
            lon += (r & 1) != 0 ? ~(r >> 1) : (r >> 1);
            out.add(new double[]{lat / 1e6, lon / 1e6});
        }
        return out;
    }

    static double dist(double[] a, double[] b) {
        double R = 6371000, dLat = Math.toRadians(b[0] - a[0]), dLon = Math.toRadians(b[1] - a[1]);
        double x = Math.sin(dLat / 2) * Math.sin(dLat / 2)
                + Math.cos(Math.toRadians(a[0])) * Math.cos(Math.toRadians(b[0])) * Math.sin(dLon / 2) * Math.sin(dLon / 2);
        return 2 * R * Math.atan2(Math.sqrt(x), Math.sqrt(1 - x));
    }

    static String speakDist(double m) {
        if (m >= 950) {
            double km = Math.round(m / 100.0) / 10.0;
            if (km == Math.floor(km)) return (int) km + (km == 1 ? " kilómetro" : " kilómetros");
            return String.format(new Locale("es"), "%.1f kilómetros", km);
        }
        int r = m > 300 ? (int) (Math.round(m / 100.0) * 100) : (int) (Math.round(m / 50.0) * 50);
        return Math.max(r, 50) + " metros";
    }

    static String showDist(double m) {
        if (m >= 1000) return String.format(Locale.US, "%.1f km", m / 1000.0);
        int r = m > 300 ? (int) (Math.round(m / 50.0) * 50) : (int) (Math.round(m / 10.0) * 10);
        return Math.max(r, 0) + " m";
    }
}
