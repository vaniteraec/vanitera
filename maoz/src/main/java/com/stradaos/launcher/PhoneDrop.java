package com.stradaos.launcher;

import android.app.AlertDialog;
import android.content.Context;
import android.graphics.Typeface;
import android.net.wifi.WifiManager;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.InetAddress;
import java.net.NetworkInterface;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.URL;
import java.net.URLDecoder;
import java.util.Collections;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * MAOZ: «Recibir ubicación». Una página mínima en la red del punto de acceso del iPhone: se abre en Safari,
 * se pega la ubicación que llegó por WhatsApp (o un enlace de Google Maps, Apple Maps o Waze, o una dirección)
 * y la pantalla empieza a guiar. No usa servidores de internet: el celular le habla directo a la pantalla.
 * También acepta http://<pantalla>:8765/ir?u=<enlace> (para un Atajo de iOS en el menú Compartir).
 */
final class PhoneDrop {
    private PhoneDrop() { }

    static final int PORT = 8765;
    private static ServerSocket ss;
    private static volatile boolean running;
    static int port;
    private static Main host;
    private static final Handler ui = new Handler(Looper.getMainLooper());

    static void attach(Main m) { host = m; start(); }
    static void detach(Main m) { if (host == m) host = null; }

    static synchronized void start() {
        if (running) return;
        for (int pt = PORT; pt < PORT + 5; pt++) {
            try { ss = new ServerSocket(pt); port = pt; break; } catch (Throwable ignored) { }
        }
        if (ss == null) return;
        running = true;
        Thread t = new Thread(new Runnable() { public void run() {
            while (running) {
                try {
                    Socket so = ss.accept();
                    so.setSoTimeout(10000);
                    handle(so);
                } catch (Throwable ignored) { }
            }
        } }, "MaozUbicacion");
        t.setPriority(Thread.MIN_PRIORITY);
        t.setDaemon(true);
        t.start();
    }

    static String url(Context c) {
        String ip = localIp(c);
        return ip == null ? null : "http://" + ip + (port == 80 ? "" : ":" + (port == 0 ? PORT : port));
    }

    // ───────────────────────── panel en la pantalla ─────────────────────────

    static void open(Main a) {
        float s = a.getResources().getDisplayMetrics().density;
        LinearLayout box = new LinearLayout(a);
        box.setOrientation(LinearLayout.HORIZONTAL);
        int pad = (int) (20 * s);
        box.setPadding(pad, (int) (8 * s), pad, pad);
        String u = url(a);
        if (u != null) {
            ImageView qr = new ImageView(a);
            qr.setImageBitmap(Main.maozQr(u, (int) (190 * s)));
            qr.setBackgroundColor(0xFFFFFFFF);
            qr.setPadding((int) (8 * s), (int) (8 * s), (int) (8 * s), (int) (8 * s));
            LinearLayout.LayoutParams ql = new LinearLayout.LayoutParams((int) (190 * s), (int) (190 * s));
            ql.rightMargin = (int) (20 * s);
            box.addView(qr, ql);
        }
        LinearLayout col = new LinearLayout(a);
        col.setOrientation(LinearLayout.VERTICAL);
        TextView big = new TextView(a);
        big.setTextSize(22);
        big.setTypeface(Typeface.DEFAULT_BOLD);
        big.setTextColor(Main.TEXT);
        big.setText(u != null ? u.replace("http://", "") : "Conecta la pantalla al punto de acceso del iPhone");
        col.addView(big);
        TextView t = new TextView(a);
        t.setTextSize(15);
        t.setTextColor(Main.SOFT);
        t.setLineSpacing(0, 1.15f);
        t.setPadding(0, (int) (10 * s), 0, 0);
        t.setText("1. Con la pantalla conectada al punto de acceso del iPhone, escanea el código o escribe esa dirección en Safari.\n"
            + "2. En WhatsApp toca la ubicación → ábrela en Google Maps o Apple Maps → Compartir → Copiar.\n"
            + "3. En la página de MAOZ mantén presionado el cuadro → Pegar → Llevarme. La pantalla empieza a guiarte.\n\n"
            + "Consejo: en Safari usa Compartir → «Agregar a inicio» para tener la página a un toque.");
        col.addView(t);
        box.addView(col, new LinearLayout.LayoutParams(0, -2, 1));
        box.setGravity(Gravity.CENTER_VERTICAL);
        new TB(a, Main.dlg()).setTitle("Recibir ubicación del celular").setView(box).setPositiveButton("Listo", null).show();
    }

    // ───────────────────────── servidor ─────────────────────────

    private static void handle(Socket so) throws Exception {
        try {
            java.io.InputStream in = new java.io.BufferedInputStream(so.getInputStream(), 16384);
            String first = line(in);
            if (first == null) return;
            String[] parts = first.split(" ");
            String path = parts.length > 1 ? parts[1] : "/";
            int len = 0;
            String l;
            while ((l = line(in)) != null && l.length() > 0) {
                if (l.toLowerCase(Locale.ROOT).startsWith("content-length:")) len = Integer.parseInt(l.substring(15).trim());
            }
            if (path.startsWith("/favicon")) { reply(so, 404, "text/plain", ""); return; }
            if ("POST".equals(parts[0]) && path.startsWith("/foto")) {
                if (len <= 0 || len > 6 * 1024 * 1024) { reply(so, 200, "text/plain; charset=utf-8", "La foto es muy grande."); return; }
                byte[] b = new byte[len];
                int got = 0;
                while (got < len) { int n = in.read(b, got, len - got); if (n < 0) break; got += n; }
                boolean ok = false;
                Main h = host;
                if (got == len && h != null) { try { Fotos.saveJpeg(h, b); ok = true; } catch (Throwable e) { android.util.Log.w("MAOZ", "foto", e); } }
                if (ok) fotoLlego();
                reply(so, 200, "text/plain; charset=utf-8", ok ? "ok" : "error");
                return;
            }
            if (path.startsWith("/fotos")) { reply(so, 200, "text/html; charset=utf-8", fotosPage()); return; }
            String sent = null;
            if ("POST".equals(parts[0])) {
                byte[] buf = new byte[Math.min(Math.max(len, 0), 8192)];
                int got = 0;
                while (got < buf.length) { int n = in.read(buf, got, buf.length - got); if (n < 0) break; got += n; }
                for (String kv : new String(buf, 0, got, "UTF-8").split("&")) if (kv.startsWith("u=")) sent = URLDecoder.decode(kv.substring(2), "UTF-8");
            } else if (path.startsWith("/ir?")) {
                for (String kv : path.substring(4).split("&")) if (kv.startsWith("u=")) sent = URLDecoder.decode(kv.substring(2), "UTF-8");
            }
            String html;
            boolean plain = path.startsWith("/ir?");
            if (sent != null && sent.trim().length() > 0) {
                String r = receive(sent.trim());
                html = plain ? r : page(r, false);
            } else html = page(null, true);
            reply(so, 200, plain ? "text/plain; charset=utf-8" : "text/html; charset=utf-8", html);
        } finally {
            try { so.close(); } catch (Throwable ignored) { }
        }
    }

    private static String line(java.io.InputStream in) throws java.io.IOException {
        java.io.ByteArrayOutputStream b = new java.io.ByteArrayOutputStream(128);
        int c;
        while ((c = in.read()) >= 0) {
            if (c == '\n') break;
            if (c != '\r') b.write(c);
            if (b.size() > 8192) break;
        }
        if (c < 0 && b.size() == 0) return null;
        return b.toString("UTF-8");
    }

    private static int nuevas;
    private static final Runnable avisar = new Runnable() { public void run() {
        int n = nuevas; nuevas = 0;
        Main a = host;
        if (a != null && n > 0) Fotos.added(a, n);
    } };

    /** Las fotos llegan una por una: se espera un momento para refrescar la tarjeta una sola vez. */
    private static void fotoLlego() {
        ui.post(new Runnable() { public void run() {
            nuevas++;
            ui.removeCallbacks(avisar);
            ui.postDelayed(avisar, 1500);
        } });
    }

    static void openFotos(Main a) {
        float s = a.getResources().getDisplayMetrics().density;
        LinearLayout box = new LinearLayout(a);
        box.setOrientation(LinearLayout.HORIZONTAL);
        int pad = (int) (20 * s);
        box.setPadding(pad, (int) (8 * s), pad, pad);
        String u = url(a);
        if (u != null) {
            ImageView qr = new ImageView(a);
            qr.setImageBitmap(Main.maozQr(u + "/fotos", (int) (190 * s)));
            qr.setBackgroundColor(0xFFFFFFFF);
            qr.setPadding((int) (8 * s), (int) (8 * s), (int) (8 * s), (int) (8 * s));
            LinearLayout.LayoutParams ql = new LinearLayout.LayoutParams((int) (190 * s), (int) (190 * s));
            ql.rightMargin = (int) (20 * s);
            box.addView(qr, ql);
        }
        LinearLayout col = new LinearLayout(a);
        col.setOrientation(LinearLayout.VERTICAL);
        TextView big = new TextView(a);
        big.setTextSize(22);
        big.setTypeface(Typeface.DEFAULT_BOLD);
        big.setTextColor(Main.TEXT);
        big.setText(u != null ? u.replace("http://", "") + "/fotos" : "Conecta la pantalla al punto de acceso del iPhone");
        col.addView(big);
        TextView t = new TextView(a);
        t.setTextSize(15);
        t.setTextColor(Main.SOFT);
        t.setLineSpacing(0, 1.15f);
        t.setPadding(0, (int) (10 * s), 0, 0);
        t.setText("1. Con la pantalla conectada al punto de acceso del iPhone, escanea el código con la cámara (o escribe la dirección en Safari).\n"
            + "2. Toca «Elegir fotos» y marca las fotos de tu galería que quieras ver (puedes elegir varias).\n"
            + "3. Toca «Enviar a MAOZ». Se achican en el iPhone antes de enviarse, así viajan rápido y ocupan poco.\n\n"
            + "Ya tienes " + Fotos.count(a) + " fotos en la pantalla. Van pasando solas en la tarjeta del carro.");
        col.addView(t);
        box.addView(col, new LinearLayout.LayoutParams(0, -2, 1));
        box.setGravity(Gravity.CENTER_VERTICAL);
        new TB(a, Main.dlg()).setTitle("Pasar fotos del iPhone").setView(box).setPositiveButton("Listo", null).show();
    }

    private static String fotosPage() {
        return "<!DOCTYPE html><html lang=es><head><meta charset=utf-8><meta name=viewport content='width=device-width,initial-scale=1'>"
            + "<title>MAOZ · Fotos</title><style>body{font-family:-apple-system,system-ui,sans-serif;background:linear-gradient(160deg,#2a1752,#0e0a1a);"
            + "color:#f4f1fb;margin:0;padding:26px;min-height:100vh;box-sizing:border-box}h1{font-size:26px;margin:4px 0 6px}p{color:#cfc6e6;line-height:1.45}"
            + "label,button{display:block;text-align:center;margin-top:12px;width:100%;box-sizing:border-box;padding:16px;font-size:18px;font-weight:600;border:0;border-radius:16px;background:rgba(255,255,255,.12);color:#fff}"
            + "button{background:#8e5cf7}button:disabled{opacity:.45}input{display:none}#g{display:grid;grid-template-columns:repeat(4,1fr);gap:6px;margin-top:14px}"
            + "#g img{width:100%;aspect-ratio:1;object-fit:cover;border-radius:10px}.m{padding:14px 16px;border-radius:14px;background:rgba(142,92,247,.25);margin:12px 0;display:none}"
            + "progress{width:100%;height:10px;margin-top:12px;display:none}</style></head><body>"
            + "<h1>Fotos para MAOZ</h1><p>Elige las fotos de tu galería que quieres ver en la pantalla del carro. Se envían directo, sin internet.</p>"
            + "<label for=i>Elegir fotos</label><input id=i type=file accept='image/*' multiple>"
            + "<div id=g></div><button id=b disabled>Enviar a MAOZ</button><progress id=p value=0 max=1></progress><div class=m id=m></div>"
            + "<script>var fs=[],i=document.getElementById('i'),g=document.getElementById('g'),b=document.getElementById('b'),p=document.getElementById('p'),m=document.getElementById('m');"
            + "i.onchange=function(){fs=[].slice.call(i.files);g.innerHTML='';fs.slice(0,40).forEach(function(f){var im=new Image();im.src=URL.createObjectURL(f);g.appendChild(im)});"
            + "b.disabled=!fs.length;b.textContent=fs.length?'Enviar '+fs.length+(fs.length>1?' fotos':' foto')+' a MAOZ':'Enviar a MAOZ';m.style.display='none'};"
            + "function shrink(f){return new Promise(function(ok,no){var im=new Image();im.onload=function(){var k=Math.min(1,1280/Math.max(im.width,im.height)),c=document.createElement('canvas');"
            + "c.width=Math.round(im.width*k);c.height=Math.round(im.height*k);c.getContext('2d').drawImage(im,0,0,c.width,c.height);URL.revokeObjectURL(im.src);c.toBlob(function(x){x?ok(x):no()},'image/jpeg',.85)};"
            + "im.onerror=no;im.src=URL.createObjectURL(f)})}"
            + "async function send(){b.disabled=true;p.style.display='block';p.max=fs.length;var ok=0;for(var k=0;k<fs.length;k++){b.textContent='Enviando '+(k+1)+' de '+fs.length+'…';p.value=k;"
            + "try{var x=await shrink(fs[k]);var r=await fetch('/foto',{method:'POST',headers:{'Content-Type':'image/jpeg'},body:x});if((await r.text())=='ok')ok++}catch(e){}}"
            + "p.value=fs.length;m.style.display='block';m.textContent=ok==fs.length?'¡Listo! '+ok+(ok>1?' fotos llegaron':' foto llegó')+' a la pantalla. Ya van pasando.':'Llegaron '+ok+' de '+fs.length+'. Revisa que sigas conectado al punto de acceso e intenta otra vez.';"
            + "b.textContent='Enviar a MAOZ';fs=[];i.value='';g.innerHTML=''}"
            + "b.onclick=send;</script></body></html>";
    }

    private static void reply(Socket so, int code, String type, String body) throws Exception {
        byte[] out = body.getBytes("UTF-8");
        OutputStream o = so.getOutputStream();
        o.write(("HTTP/1.1 " + code + (code == 200 ? " OK" : " Not Found") + "\r\nContent-Type: " + type + "\r\nContent-Length: " + out.length
            + "\r\nCache-Control: no-store\r\nConnection: close\r\n\r\n").getBytes("UTF-8"));
        o.write(out);
        o.flush();
    }

    private static String page(String msg, boolean form) {
        return "<!DOCTYPE html><html lang=es><head><meta charset=utf-8><meta name=viewport content='width=device-width,initial-scale=1'>"
            + "<meta name=apple-mobile-web-app-capable content=yes><meta name=apple-mobile-web-app-title content=MAOZ>"
            + "<title>MAOZ · Ubicación</title><style>body{font-family:-apple-system,system-ui,sans-serif;background:linear-gradient(160deg,#2a1752,#0e0a1a);"
            + "color:#f4f1fb;margin:0;padding:26px;min-height:100vh;box-sizing:border-box}h1{font-size:26px;margin:4px 0 6px}"
            + "p{color:#cfc6e6;line-height:1.45}textarea{font-family:inherit;width:100%;box-sizing:border-box;height:120px;padding:14px;font-size:16px;"
            + "border-radius:16px;border:1px solid rgba(255,255,255,.18);background:rgba(255,255,255,.08);color:#fff}"
            + "button{margin-top:12px;width:100%;padding:16px;font-size:18px;font-weight:600;border:0;border-radius:16px;background:#8e5cf7;color:#fff}"
            + ".s{background:rgba(255,255,255,.12)}.m{padding:14px 16px;border-radius:14px;background:rgba(142,92,247,.25);margin:12px 0}</style></head><body>"
            + "<h1>Enviar a MAOZ</h1>"
            + (msg != null ? "<div class=m>" + esc(msg) + "</div>" : "")
            + (form ? "<p>Mantén presionado el cuadro → Pegar. Sirve la ubicación de WhatsApp, un enlace de Google Maps, Apple Maps o Waze, unas coordenadas o una dirección.</p>"
                + "<form method=post id=f><textarea name=u id=u placeholder='https://maps.app.goo.gl/…  ·  -2.1543, -79.8971  ·  Mall del Sol'></textarea>"
                + "<button type=submit>Llevarme</button></form>"
                : "<form method=get action=/><button type=submit class=s>Enviar otra</button></form>")
            + "</body></html>";
    }

    private static String esc(String s) { return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;"); }

    /** Lo que llegó del celular: si hay coordenadas, se guía a ese punto; si no, se busca como dirección. */
    static String receive(String text) {
        double[] ll = coords(text);
        if (ll == null && text.matches("(?s).*https?://\\S+.*")) {
            Matcher m = Pattern.compile("https?://\\S+").matcher(text);
            if (m.find()) {
                String expanded = expand(m.group());
                if (expanded != null) ll = coords(expanded);
            }
        }
        final Main a = host;
        if (a == null) return "Abre MAOZ en la pantalla y vuelve a enviar.";
        if (ll != null) {
            final double la = ll[0], lo = ll[1];
            final String name = placeName(text);
            ui.post(new Runnable() { public void run() {
                a.maozNavigateTo(la, lo, name);
                Nav.speakRaw(a, "Listo. Te llevo a " + (name != null ? name : "la ubicación que me enviaste") + ".");
            } });
            return "¡Listo! La pantalla te está guiando a " + (name != null ? name : String.format(Locale.US, "%.5f, %.5f", la, lo)) + ".";
        }
        if (text.startsWith("http")) return "No encontré coordenadas en ese enlace. Prueba copiando el enlace desde Google Maps o Apple Maps.";
        final String q = text.length() > 120 ? text.substring(0, 120) : text;
        ui.post(new Runnable() { public void run() {
            a.maozNavigate(q, null, new Main.MaozDone() { public void on(String r) { Nav.speakRaw(a, r); } });
        } });
        return "Buscando «" + q + "» en la pantalla…";
    }

    private static final Pattern[] PATS = {
        Pattern.compile("!3d(-?\\d{1,2}\\.\\d+)!4d(-?\\d{1,3}\\.\\d+)"),                                   // lugar exacto en Google Maps
        Pattern.compile("[?&](?:q|query|ll|sll|daddr|destination|coordinate|center|loc)=(?:loc:)?(-?\\d{1,2}\\.\\d+)(?:,|%2C|\\s)+(-?\\d{1,3}\\.\\d+)"),
        Pattern.compile("geo:(-?\\d{1,2}\\.\\d+),(-?\\d{1,3}\\.\\d+)"),
        Pattern.compile("@(-?\\d{1,2}\\.\\d+),(-?\\d{1,3}\\.\\d+)"),
        Pattern.compile("(-?\\d{1,2}\\.\\d{3,})\\s*(?:,|%2C|\\s)\\s*(-?\\d{1,3}\\.\\d{3,})"),             // «-2.1543, -79.8971»
    };

    static double[] coords(String s) {
        if (s == null) return null;
        for (Pattern p : PATS) {
            Matcher m = p.matcher(s);
            while (m.find()) {
                try {
                    double la = Double.parseDouble(m.group(1)), lo = Double.parseDouble(m.group(2));
                    if (Math.abs(la) <= 90 && Math.abs(lo) <= 180 && (Math.abs(la) > 0.0001 || Math.abs(lo) > 0.0001)) return new double[]{la, lo};
                } catch (Throwable ignored) { }
            }
        }
        // Waze: waze.com/ul/h<geohash>
        Matcher w = Pattern.compile("waze\\.com/ul/h([0-9b-hjkmnp-z]{5,12})").matcher(s);
        if (w.find()) return geohash(w.group(1));
        // Apple: &address=… sin coordenadas → se busca por nombre afuera
        return null;
    }

    static double[] geohash(String h) {
        String B = "0123456789bcdefghjkmnpqrstuvwxyz";
        double[] la = {-90, 90}, lo = {-180, 180};
        boolean even = true;
        for (char c : h.toCharArray()) {
            int cd = B.indexOf(c);
            if (cd < 0) return null;
            for (int mask = 16; mask > 0; mask >>= 1) {
                double[] r = even ? lo : la;
                double mid = (r[0] + r[1]) / 2;
                if ((cd & mask) != 0) r[0] = mid; else r[1] = mid;
                even = !even;
            }
        }
        return new double[]{(la[0] + la[1]) / 2, (lo[0] + lo[1]) / 2};
    }

    /** Nombre del lugar si viene en el enlace (Apple: &q=Nombre o &name=Nombre; Google: /place/Nombre/). */
    static String placeName(String s) {
        try {
            Matcher m = Pattern.compile("/place/([^/@?]+)").matcher(s);
            if (m.find()) return clean(URLDecoder.decode(m.group(1).replace('+', ' '), "UTF-8"));
            m = Pattern.compile("[?&](?:name|q)=([^&]+)").matcher(s);
            while (m.find()) {
                String v = URLDecoder.decode(m.group(1).replace('+', ' '), "UTF-8");
                if (coords(v) == null && v.trim().length() > 1) return clean(v);
            }
        } catch (Throwable ignored) { }
        return null;
    }

    private static String clean(String v) { v = v.trim(); return v.length() > 60 ? v.substring(0, 60) : v; }

    /** Enlaces cortos (maps.app.goo.gl, goo.gl/maps, maps.apple/p…): se siguen las redirecciones (unos pocos KB). */
    static String expand(String u) {
        try {
            String cur = u;
            for (int i = 0; i < 6; i++) {
                HttpURLConnection c = (HttpURLConnection) new URL(cur).openConnection();
                c.setInstanceFollowRedirects(false);
                c.setConnectTimeout(8000);
                c.setReadTimeout(8000);
                c.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 8.1)");
                int code = c.getResponseCode();
                String loc = c.getHeaderField("Location");
                if (code >= 300 && code < 400 && loc != null) {
                    cur = new URL(new URL(cur), loc).toString();
                    c.disconnect();
                    if (coords(cur) != null) return cur;
                    continue;
                }
                // página final: a veces las coordenadas solo vienen en el HTML
                java.io.InputStream in = c.getInputStream();
                byte[] b = new byte[65536];
                int n, tot = 0;
                while (tot < b.length && (n = in.read(b, tot, b.length - tot)) > 0) tot += n;
                in.close();
                c.disconnect();
                return cur + " " + new String(b, 0, tot, "UTF-8");
            }
            return cur;
        } catch (Throwable e) { return null; }
    }

    static String localIp(Context c) {
        try {
            WifiManager wm = (WifiManager) c.getApplicationContext().getSystemService(Context.WIFI_SERVICE);
            int ip = wm != null && wm.getConnectionInfo() != null ? wm.getConnectionInfo().getIpAddress() : 0;
            if (ip != 0) return (ip & 255) + "." + ((ip >> 8) & 255) + "." + ((ip >> 16) & 255) + "." + ((ip >> 24) & 255);
        } catch (Throwable ignored) { }
        try {
            for (NetworkInterface ni : Collections.list(NetworkInterface.getNetworkInterfaces())) {
                if (!ni.isUp() || ni.isLoopback()) continue;
                for (InetAddress ad : Collections.list(ni.getInetAddresses())) {
                    String h = ad.getHostAddress();
                    if (h != null && h.indexOf(':') < 0 && (h.startsWith("192.168.") || h.startsWith("10.") || h.startsWith("172."))) return h;
                }
            }
        } catch (Throwable ignored) { }
        return null;
    }
}
