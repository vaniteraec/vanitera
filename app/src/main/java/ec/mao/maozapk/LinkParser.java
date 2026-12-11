package ec.mao.maozapk;

import android.net.Uri;

import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLDecoder;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Saca la ubicación de lo que te mandan: enlaces de Google Maps (también los cortos
 * maps.app.goo.gl), Waze, geo:, ubicaciones de WhatsApp o coordenadas escritas.
 */
final class LinkParser {
    private LinkParser() {}

    static final class Result {
        double lat = Double.NaN, lon = Double.NaN;
        String name = "";
        boolean hasCoords() { return !Double.isNaN(lat); }
    }

    private static final Pattern URL = Pattern.compile("(https?://[^\\s]+|geo:[^\\s]+|google\\.navigation:[^\\s]+)", Pattern.CASE_INSENSITIVE);
    private static final Pattern PLACE_EXACT = Pattern.compile("!3d(-?\\d+\\.\\d+)!4d(-?\\d+\\.\\d+)");
    private static final Pattern AT = Pattern.compile("@(-?\\d+\\.\\d+),(-?\\d+\\.\\d+)");
    private static final Pattern PAIR = Pattern.compile("(-?\\d{1,2}\\.\\d{3,})\\s*,\\s*(-?\\d{1,3}\\.\\d{3,})");

    /** Hace peticiones de red: llamar fuera del hilo principal. */
    static Result parse(String text) {
        Result r = new Result();
        if (text == null) return r;
        text = text.trim();
        Matcher um = URL.matcher(text);
        String link = um.find() ? um.group(1) : null;
        if (link != null) {
            String low = link.toLowerCase();
            if (low.contains("goo.gl") || low.contains("g.co/") || low.contains("waze.com/ul/h")) link = expand(link);
            fromLink(link, r);
            if (r.hasCoords()) return r;
        }
        // Coordenadas escritas en el texto ("-2.1712, -79.9012").
        Matcher pm = PAIR.matcher(text);
        if (pm.find() && valid(pm.group(1), pm.group(2))) {
            r.lat = Double.parseDouble(pm.group(1));
            r.lon = Double.parseDouble(pm.group(2));
            if (r.name.isEmpty()) r.name = "Ubicación compartida";
            return r;
        }
        if (r.name.isEmpty() && link == null) r.name = text;
        return r;
    }

    private static void fromLink(String link, Result r) {
        String dec;
        try { dec = URLDecoder.decode(link, "UTF-8"); } catch (Exception e) { dec = link; }
        Matcher m = PLACE_EXACT.matcher(dec);
        if (m.find() && valid(m.group(1), m.group(2))) { set(r, m.group(1), m.group(2)); }
        // Nombre del lugar: /place/Nombre+del+negocio/
        int pi = dec.indexOf("/place/");
        if (pi >= 0) {
            int end = dec.indexOf('/', pi + 7);
            String n = dec.substring(pi + 7, end > 0 ? end : dec.length()).replace('+', ' ').trim();
            if (!n.isEmpty() && !PAIR.matcher(n).matches()) r.name = n;
        }
        if (r.hasCoords()) return;
        try {
            Uri u = Uri.parse(link);
            String scheme = u.getScheme() == null ? "" : u.getScheme().toLowerCase();
            if (scheme.equals("geo")) {
                String ssp = u.getEncodedSchemeSpecificPart();
                String q = null;
                int qi = ssp.indexOf("?q=");
                if (qi >= 0) q = URLDecoder.decode(ssp.substring(qi + 3), "UTF-8");
                String head = qi >= 0 ? ssp.substring(0, qi) : ssp;
                if (q != null) {
                    Matcher qm = PAIR.matcher(q);
                    if (qm.find() && valid(qm.group(1), qm.group(2))) {
                        set(r, qm.group(1), qm.group(2));
                        int lp = q.indexOf('('), rp = q.lastIndexOf(')');
                        if (lp >= 0 && rp > lp) r.name = q.substring(lp + 1, rp);
                        return;
                    }
                    r.name = q;
                }
                Matcher hm = PAIR.matcher(head);
                if (hm.find() && valid(hm.group(1), hm.group(2)) && !(Double.parseDouble(hm.group(1)) == 0 && Double.parseDouble(hm.group(2)) == 0))
                    set(r, hm.group(1), hm.group(2));
                return;
            }
            for (String k : new String[]{"q", "query", "ll", "destination", "daddr", "center", "sll"}) {
                String v = null;
                try { v = u.getQueryParameter(k); } catch (Exception ignored) {}
                if (scheme.startsWith("google.navigation")) {
                    String ssp = u.getSchemeSpecificPart();
                    int qi = ssp.indexOf("q=");
                    v = qi >= 0 ? ssp.substring(qi + 2).split("&")[0] : null;
                }
                if (v == null) continue;
                Matcher qm = PAIR.matcher(v);
                if (qm.find() && valid(qm.group(1), qm.group(2))) { set(r, qm.group(1), qm.group(2)); return; }
                if (r.name.isEmpty() && (k.equals("q") || k.equals("query") || k.equals("destination") || k.equals("daddr"))) r.name = v;
            }
        } catch (Exception ignored) {
        }
        Matcher am = AT.matcher(dec);
        if (am.find() && valid(am.group(1), am.group(2))) set(r, am.group(1), am.group(2));
    }

    /** Sigue las redirecciones de los enlaces cortos hasta el enlace largo. */
    private static String expand(String link) {
        String cur = link;
        for (int i = 0; i < 6; i++) {
            HttpURLConnection c = null;
            try {
                c = (HttpURLConnection) new URL(cur).openConnection();
                c.setInstanceFollowRedirects(false);
                c.setConnectTimeout(8000);
                c.setReadTimeout(8000);
                c.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 8.1) AppleWebKit/537.36 Chrome/120 Mobile Safari/537.36");
                int code = c.getResponseCode();
                String loc = c.getHeaderField("Location");
                if (code >= 300 && code < 400 && loc != null) {
                    cur = new URL(new URL(cur), loc).toString();
                    if (PLACE_EXACT.matcher(cur).find() || AT.matcher(cur).find()) return cur;
                    continue;
                }
                return cur;
            } catch (Exception e) {
                return cur;
            } finally {
                if (c != null) c.disconnect();
            }
        }
        return cur;
    }

    private static boolean valid(String a, String b) {
        try {
            double la = Double.parseDouble(a), lo = Double.parseDouble(b);
            return Math.abs(la) <= 90 && Math.abs(lo) <= 180;
        } catch (Exception e) {
            return false;
        }
    }

    private static void set(Result r, String a, String b) {
        r.lat = Double.parseDouble(a);
        r.lon = Double.parseDouble(b);
    }
}
