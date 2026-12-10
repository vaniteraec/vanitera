package com.stradaos.launcher;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.util.DisplayMetrics;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;

/**
 * MAOZ 3.3: el buscador de destinos a pantalla completa, al estilo de Waze.
 *
 * Sin escribir: «Recomendado para ti» (lo que sueles visitar a esta hora y este día, aprendido de tus rutas, sin
 * internet), Casa y Trabajo con el tiempo estimado, categorías grandes (farmacias, hospitales, gasolina…), favoritos
 * y recientes con la distancia. Al escribir: sugerencias en vivo del mapa incluido y «buscar en internet».
 * Reemplaza la ventanita de antes (que quedaba chica y se leía mal en la pantalla del carro).
 */
final class NavPanel {
    private NavPanel() { }

    private static FrameLayout overlay;
    private static Main host;
    private static float S = 1;
    private static boolean insertActive, stopMode;
    private static EditText field;
    private static LinearLayout list, side;
    private static View sideBox;
    /** Lo que está en la lista ahora (para las sugerencias del teclado). */
    private static List<Nav.Place> shown;
    private static int seq;
    private static final Handler ui = new Handler(Looper.getMainLooper());
    private static Runnable pending;

    static boolean isOpen() { return overlay != null; }

    private static int px(float v) { return Math.round(v * S); }

    static void open(final Main a, boolean insert) {
        close();
        host = a;
        insertActive = insert;
        stopMode = false;
        View root = a.findViewById(android.R.id.content);
        if (!(root instanceof FrameLayout)) return;
        DisplayMetrics dm = a.getResources().getDisplayMetrics();
        int sw = dm.widthPixels, sh = dm.heightPixels;
        S = sw >= sh ? Math.min(sw / 1024f, sh / 600f) : Math.min(sw / 600f, sh / 1024f);
        if (S <= 0) S = 1;
        boolean narrow = sw < sh;

        overlay = new FrameLayout(a);
        GradientDrawable bg = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, new int[]{Main.solidCard(), Main.BG});
        overlay.setBackground(bg);
        overlay.setClickable(true);
        LinearLayout col = new LinearLayout(a);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(px(18), px(14), px(18), 0);
        overlay.addView(col, new FrameLayout.LayoutParams(-1, -1));

        // ── barra de búsqueda ──
        LinearLayout bar = new LinearLayout(a);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.addView(circle(a, "arrow_back", Main.LIGHT ? 0x14000000 : 0x1FFFFFFF, Main.ICON, new Runnable() { public void run() { close(); } }),
            new LinearLayout.LayoutParams(px(60), px(60)));
        LinearLayout pillBox = new LinearLayout(a);
        pillBox.setGravity(Gravity.CENTER_VERTICAL);
        GradientDrawable pg = new GradientDrawable();
        pg.setColor(Main.LIGHT ? 0xFFFFFFFF : Maoz.solid(0x1FFFFFFF, Main.solidCard()));
        pg.setCornerRadius(px(30));
        pg.setStroke(px(2), Main.RED);
        pillBox.setBackground(pg);
        pillBox.setPadding(px(18), 0, px(8), 0);
        ImageView si = icon(a, "search", Main.MUTED);
        pillBox.addView(si, new LinearLayout.LayoutParams(px(30), px(30)));
        field = new EditText(a) {
            /** Teclados que tapan toda la pantalla muestran las sugerencias en su barra: al tocar una, se va ahí. */
            @Override public void onCommitCompletion(android.view.inputmethod.CompletionInfo ci) {
                List<Nav.Place> l = shown;
                if (ci != null && l != null && ci.getPosition() >= 0 && ci.getPosition() < l.size()) pick(l.get(ci.getPosition()));
                else super.onCommitCompletion(ci);
            }
        };
        field.setBackground(null);
        field.setSingleLine(true);
        field.setTextColor(Main.TEXT);
        field.setHintTextColor(Main.MUTED);
        field.setTextSize(TypedValue.COMPLEX_UNIT_PX, 25 * S * Main.FONT);
        field.setHint(insert ? "Buscar una parada en la ruta" : "¿A dónde vamos?");
        field.setImeOptions(EditorInfo.IME_ACTION_SEARCH | EditorInfo.IME_FLAG_NO_EXTRACT_UI | EditorInfo.IME_FLAG_NO_FULLSCREEN);
        field.setPadding(px(12), 0, px(4), 0);
        pillBox.addView(field, new LinearLayout.LayoutParams(0, -1, 1));
        final TextView clear = text(a, "✕", 24, Main.MUTED, true);
        clear.setGravity(Gravity.CENTER);
        clear.setVisibility(View.GONE);
        clear.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { field.setText(""); } });
        pillBox.addView(clear, new LinearLayout.LayoutParams(px(48), -1));
        LinearLayout.LayoutParams pl = new LinearLayout.LayoutParams(0, px(62), 1);
        pl.leftMargin = pl.rightMargin = px(12);
        bar.addView(pillBox, pl);
        col.addView(bar);

        field.setOnEditorActionListener(new TextView.OnEditorActionListener() {
            public boolean onEditorAction(TextView v, int id, KeyEvent e) {
                if (id == EditorInfo.IME_ACTION_SEARCH || (e != null && e.getKeyCode() == KeyEvent.KEYCODE_ENTER && e.getAction() == KeyEvent.ACTION_DOWN)) {
                    search(field.getText().toString());
                    return true;
                }
                return false;
            }
        });
        field.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence c, int x, int y, int z) { }
            public void onTextChanged(CharSequence c, int x, int y, int z) { }
            public void afterTextChanged(Editable e) {
                final String q = e.toString().trim();
                clear.setVisibility(q.length() > 0 ? View.VISIBLE : View.GONE);
                if (pending != null) ui.removeCallbacks(pending);
                if (q.length() < 2) { showHome(); return; }
                final int my = ++seq;
                pending = new Runnable() { public void run() {
                    final double[] w = a.maozWhere();
                    final boolean mph = a.maozMph();
                    new Thread(new Runnable() { public void run() {
                        // MAOZ 3.5: primero la base de lugares (milisegundos), después se suman calles y barrios del mapa
                        final List<Nav.Place> lug = Nav.lugares(a, q, w[0], w[1], 30);
                        ui.post(new Runnable() { public void run() { if (my == seq && overlay != null) showTyping(q, Nav.merge(lug, null, 30)); } });
                        if (my != seq) return;
                        final List<Nav.Place> map = Nav.suggestOffline(q, w[0], w[1], mph);
                        ui.post(new Runnable() { public void run() { if (my == seq && overlay != null) showTyping(q, Nav.merge(lug, map, 36)); } });
                    } }).start();
                } };
                ui.postDelayed(pending, Lugares.ready() ? 120 : 300);
            }
        });

        // ── contenido: lista (izquierda) y accesos (derecha) ──
        LinearLayout body = new LinearLayout(a);
        body.setOrientation(narrow ? LinearLayout.VERTICAL : LinearLayout.HORIZONTAL);
        body.setPadding(0, px(14), 0, 0);
        ScrollView ls = new ScrollView(a);
        ls.setVerticalScrollBarEnabled(false);
        list = new LinearLayout(a);
        list.setOrientation(LinearLayout.VERTICAL);
        list.setPadding(0, 0, 0, px(24));
        ls.addView(list, new FrameLayout.LayoutParams(-1, -2));
        ScrollView rs = new ScrollView(a);
        rs.setVerticalScrollBarEnabled(false);
        sideBox = rs;
        side = new LinearLayout(a);
        side.setOrientation(LinearLayout.VERTICAL);
        side.setPadding(0, 0, 0, px(24));
        rs.addView(side, new FrameLayout.LayoutParams(-1, -2));
        if (narrow) {
            body.addView(rs, new LinearLayout.LayoutParams(-1, -2));
            body.addView(ls, new LinearLayout.LayoutParams(-1, 0, 1));
        } else {
            body.addView(ls, new LinearLayout.LayoutParams(0, -1, 1.35f));
            LinearLayout.LayoutParams rl = new LinearLayout.LayoutParams(0, -1, 1f);
            rl.leftMargin = px(18);
            body.addView(rs, rl);
        }
        col.addView(body, new LinearLayout.LayoutParams(-1, 0, 1));

        buildSide();
        showHome();
        ((FrameLayout) root).addView(overlay, new FrameLayout.LayoutParams(-1, -1));
        overlay.setTranslationY(px(40));
        overlay.setAlpha(0f);
        overlay.animate().translationY(0).alpha(1f).setDuration(220).start();
    }

    static void close() {
        if (pending != null) ui.removeCallbacks(pending);
        seq++;
        FrameLayout o = overlay;
        overlay = null;
        if (o == null) return;
        if (field != null) {
            try { ((InputMethodManager) o.getContext().getSystemService(Context.INPUT_METHOD_SERVICE)).hideSoftInputFromWindow(field.getWindowToken(), 0); } catch (Throwable ignored) { }
        }
        if (o.getParent() instanceof ViewGroup) ((ViewGroup) o.getParent()).removeView(o);
        field = null; list = null; side = null; sideBox = null; shown = null;
    }

    // ───────────────────────── columna derecha ─────────────────────────

    private static final String[][] CATS = {
        {"pharmacy", "Farmacias", "local_pharmacy", "#2EAD5B"},
        {"hospital", "Hospitales y clínicas", "local_hospital", "#E53935"},
        {"fuel", "Gasolina", "local_gas_station", "#F2A007"},
        {"food", "Comida", "restaurant", "#EF6C00"},
        {"parking", "Parqueo", "local_parking", "#2F7CF6"},
        {"cafe", "Café", "local_cafe", "#8D6E63"},
    };

    private static void buildSide() {
        final Main a = host;
        side.removeAllViews();
        if (Nav.active != null && !insertActive) {
            LinearLayout nr = new LinearLayout(a);
            TextView back = chip(a, "Volver a la guía", Main.RED, Color.WHITE, new Runnable() { public void run() { close(); NavFull.open(a); } });
            nr.addView(back, new LinearLayout.LayoutParams(0, px(60), 1));
            TextView stop = chip(a, "Detener", 0xFFE53935, Color.WHITE, new Runnable() { public void run() { close(); a.maozStopNav(); } });
            LinearLayout.LayoutParams sl = new LinearLayout.LayoutParams(0, px(60), 0.7f);
            sl.leftMargin = px(10);
            nr.addView(stop, sl);
            LinearLayout.LayoutParams nl = new LinearLayout.LayoutParams(-1, -2);
            nl.bottomMargin = px(14);
            side.addView(nr, nl);
        }
        // Casa y Trabajo
        LinearLayout hw = new LinearLayout(a);
        hw.addView(slot(a, "nav_home", "Casa", "home"), new LinearLayout.LayoutParams(0, -2, 1));
        View w = slot(a, "nav_work", "Trabajo", "work");
        LinearLayout.LayoutParams wl = new LinearLayout.LayoutParams(0, -2, 1);
        wl.leftMargin = px(10);
        hw.addView(w, wl);
        side.addView(hw);
        side.addView(header(a, "CERCA DE TI"));
        for (int i = 0; i < CATS.length; i += 2) {
            LinearLayout row = new LinearLayout(a);
            for (int k = i; k < i + 2 && k < CATS.length; k++) {
                final String[] c = CATS[k];
                View t = tile(a, c[2], c[1], Color.parseColor(c[3]), new Runnable() { public void run() { category(c[0], c[1], c[2], Color.parseColor(c[3])); } });
                LinearLayout.LayoutParams tl = new LinearLayout.LayoutParams(0, px(92), 1);
                if (k > i) tl.leftMargin = px(10);
                row.addView(t, tl);
            }
            LinearLayout.LayoutParams rl = new LinearLayout.LayoutParams(-1, -2);
            rl.bottomMargin = px(10);
            side.addView(row, rl);
        }
        if (!insertActive) {
            final List<Nav.Place> stops = a.maozStops();
            final TextView sp = chip(a, stopMode ? "Elige la parada intermedia…" : "+ Añadir parada intermedia", stopMode ? Main.RED : (Main.LIGHT ? 0x14000000 : 0x1FFFFFFF),
                stopMode ? Color.WHITE : Main.TEXT, null);
            sp.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { stopMode = !stopMode; buildSide(); } });
            LinearLayout.LayoutParams spl = new LinearLayout.LayoutParams(-1, px(56));
            spl.topMargin = px(4);
            side.addView(sp, spl);
            if (!stops.isEmpty()) {
                side.addView(header(a, "PARADAS (" + stops.size() + ")"));
                for (int i = 0; i < stops.size(); i++) {
                    final int idx = i;
                    View r = row(a, "location_on", Main.RED, (i + 1) + ". " + stops.get(i).name, "Toca para quitarla", null, null);
                    r.setOnClickListener(new View.OnClickListener() { public void onClick(View v) {
                        if (idx < stops.size()) stops.remove(idx);
                        buildSide();
                    } });
                    side.addView(r);
                }
            }
        }
    }

    private static View slot(final Main a, final String key, final String label, String ic) {
        final Nav.Place p = Nav.savedPlace(a, key);
        double[] w = a.maozWhere();
        String sub = p == null ? "Toca para guardar aquí" : eta(w, p.lat, p.lon);
        LinearLayout box = new LinearLayout(a);
        box.setGravity(Gravity.CENTER_VERTICAL);
        box.setBackground(press(Main.LIGHT ? 0x0F000000 : 0x1AFFFFFF, 20));
        box.setPadding(px(14), px(14), px(12), px(14));
        box.addView(iconCircle(a, ic, Main.RED, 48), new LinearLayout.LayoutParams(px(48), px(48)));
        LinearLayout t = new LinearLayout(a);
        t.setOrientation(LinearLayout.VERTICAL);
        t.addView(text(a, label, 22, Main.TEXT, true));
        TextView st = text(a, sub, 16, Main.MUTED, false);
        st.setSingleLine(true);
        st.setEllipsize(TextUtils.TruncateAt.END);
        t.addView(st);
        LinearLayout.LayoutParams tl = new LinearLayout.LayoutParams(0, -2, 1);
        tl.leftMargin = px(12);
        box.addView(t, tl);
        box.setOnClickListener(new View.OnClickListener() { public void onClick(View v) {
            if (p != null) pick(p);
            else if (a.maozSaveGps(key, label)) buildSide();
        } });
        box.setOnLongClickListener(new View.OnLongClickListener() { public boolean onLongClick(View v) {
            if (a.maozSaveGps(key, label)) { buildSide(); a.maozToast(label + ": guardado con tu ubicación actual"); }
            return true;
        } });
        return box;
    }

    // ───────────────────────── lista ─────────────────────────

    private static void showHome() {
        final Main a = host;
        if (list == null || a == null) return;
        list.removeAllViews();
        wide(false);
        double[] w = a.maozWhere();
        List<Reco> rec = insertActive ? new ArrayList<Reco>() : recommend(a, w[0], w[1], 4);
        if (!rec.isEmpty()) {
            list.addView(header(a, "RECOMENDADO PARA TI"));
            for (final Reco r : rec) {
                View v = row(a, r.icon, Main.RED, r.place.name, r.why, eta(w, r.place.lat, r.place.lon), r.place);
                v.setBackground(press(Maoz.solid((Main.RED & 0xFFFFFF) | (Main.LIGHT ? 0x1F000000 : 0x2E000000), Main.solidCard()), 20));
                list.addView(v);
            }
        } else if (!insertActive) {
            TextView tip = text(a, "Aquí aparecerán tus destinos frecuentes según el día y la hora: mientras más rutas hagas con MAOZ, mejores recomendaciones.", 17, Main.MUTED, false);
            tip.setPadding(px(6), px(6), px(6), px(10));
            list.addView(tip);
        }
        addPlaces(a, "FAVORITOS", Nav.favorites(a), "star", w);
        addPlaces(a, "RECIENTES", Nav.recents(a), "history", w);
    }

    private static void addPlaces(Main a, String title, List<Nav.Place> items, String ic, double[] w) {
        if (items == null || items.isEmpty()) return;
        list.addView(header(a, title));
        for (Nav.Place p : items) list.addView(row(a, ic, Main.LIGHT ? 0xFF8A82A3 : 0xFF5A5275, p.name, p.sub, eta(w, p.lat, p.lon), p));
    }

    /** Mientras se escribe o se ven resultados, la lista usa todo el ancho (la columna de accesos se esconde). */
    private static void wide(boolean on) {
        if (sideBox != null) sideBox.setVisibility(on ? View.GONE : View.VISIBLE);
        if (!on) completions(null);
    }

    /** Las primeras sugerencias también van a la barra del teclado (si el teclado tapa la pantalla, igual se ven). */
    private static void completions(List<Nav.Place> l) {
        shown = l;
        if (field == null) return;
        try {
            android.view.inputmethod.CompletionInfo[] ci = new android.view.inputmethod.CompletionInfo[l == null ? 0 : Math.min(8, l.size())];
            for (int i = 0; i < ci.length; i++) ci[i] = new android.view.inputmethod.CompletionInfo(i, i, l.get(i).name);
            ((InputMethodManager) field.getContext().getSystemService(Context.INPUT_METHOD_SERVICE)).displayCompletions(field, ci);
        } catch (Throwable ignored) { }
    }

    private static void showTyping(final String q, List<Nav.Place> res) {
        final Main a = host;
        if (list == null) return;
        list.removeAllViews();
        wide(true);
        List<Nav.Place> forIme = new ArrayList<Nav.Place>();
        double[] w = a.maozWhere();
        // como en Waze, primero los lugares a los que ya fuiste (historial, recientes, favoritos)
        List<Nav.Place> mine = personal(a, q);
        if (!mine.isEmpty()) {
            list.addView(header(a, "TUS LUGARES"));
            for (Nav.Place p : mine) list.addView(row(a, "history", Main.RED, p.name, p.sub, eta(w, p.lat, p.lon), p));
            forIme.addAll(mine);
        }
        if (res != null && !res.isEmpty()) {
            boolean hdr = false;
            for (Nav.Place p : res) {
                boolean dup = false;
                for (Nav.Place m : mine) if (dist(m.lat, m.lon, p.lat, p.lon) < 150) dup = true;
                if (dup) continue;
                if (!hdr) { list.addView(header(a, "SUGERENCIAS · " + res.size())); hdr = true; }
                list.addView(row(a, placeIcon(p), placeColor(p), p.name, p.sub, eta(w, p.lat, p.lon), p));
                forIme.add(p);
            }
        } else if (mine.isEmpty() && !Lugares.ready()) {
            TextView t = text(a, "Preparando la lista de lugares (solo la primera vez)…", 18, Main.MUTED, false);
            t.setPadding(px(6), px(8), px(6), px(8));
            list.addView(t);
        }
        completions(forIme);
        View all = row(a, "search", Aviso.BLUE, "Buscar «" + q + "»", "En el mapa y en internet (si hay conexión)", null, null);
        all.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { search(q); } });
        list.addView(all);
    }

    /** Ícono según lo que dice la segunda línea («Farmacia · …», «Gasolinera · …», «Calle · …»). */
    static String placeIcon(Nav.Place p) {
        String s = p.sub == null ? "" : Lugares.norm(p.sub);
        if (s.startsWith("farmacia")) return "local_pharmacy";
        if (s.startsWith("gasolinera") || s.startsWith("estacion de servicio")) return "local_gas_station";
        if (s.startsWith("edificio medico") || s.startsWith("hospital") || s.startsWith("emergencias") || s.startsWith("clinica")) return "local_hospital";
        if (s.startsWith("dentista") || s.startsWith("especialista") || s.startsWith("centro medico") || s.startsWith("salud") || s.startsWith("laboratorio")
            || s.startsWith("medicina") || s.startsWith("pediatra") || s.startsWith("cirugia") || s.startsWith("ginecologia") || s.startsWith("oftalmologo")
            || s.startsWith("servicio medico") || s.startsWith("rehabilitacion")) return "medical_services";
        if (s.startsWith("restaurante") || s.startsWith("comida") || s.startsWith("bar")) return "restaurant";
        if (s.startsWith("cafeteria")) return "local_cafe";
        if (s.startsWith("banco") || s.startsWith("cajero") || s.startsWith("finanzas")) return "account_balance";
        if (s.startsWith("centro comercial") || s.startsWith("supermercado") || s.startsWith("tienda") || s.startsWith("hipermercado")) return "shopping_cart";
        if (s.startsWith("parqueadero")) return "local_parking";
        if (s.startsWith("hotel") || s.startsWith("hospedaje") || s.startsWith("hostal")) return "hotel";
        if (s.startsWith("calle") || s.startsWith("esquina") || s.startsWith("cuadra")) return "signpost";
        if (s.startsWith("parada") || s.startsWith("terminal") || s.startsWith("estacion") || s.startsWith("muelle")) return "directions_bus";
        if (s.startsWith("escuela") || s.startsWith("colegio") || s.startsWith("universidad") || s.startsWith("educacion")
            || s.startsWith("guarderia") || s.startsWith("academia")) return "school";
        if (s.startsWith("iglesia")) return "church";
        if (s.startsWith("parque") || s.startsWith("cancha") || s.startsWith("mirador") || s.startsWith("bosque")) return "park";
        if (s.startsWith("edificio")) return "apartment";
        if (s.startsWith("ciudad") || s.startsWith("pueblo") || s.startsWith("barrio") || s.startsWith("sector")
            || s.startsWith("recinto") || s.startsWith("parroquia") || s.startsWith("canton")) return "location_city";
        return "location_on";
    }

    static int placeColor(Nav.Place p) {
        String ic = placeIcon(p);
        if (ic.equals("local_pharmacy")) return 0xFF2EAD5B;
        if (ic.equals("local_hospital") || ic.equals("medical_services")) return 0xFFE53935;
        if (ic.equals("local_gas_station")) return 0xFFF2A007;
        if (ic.equals("restaurant")) return 0xFFEF6C00;
        if (ic.equals("local_cafe")) return 0xFF8D6E63;
        if (ic.equals("account_balance")) return 0xFF2F7CF6;
        if (ic.equals("shopping_cart")) return 0xFF1E88E5;
        if (ic.equals("local_parking")) return 0xFF2F7CF6;
        if (ic.equals("directions_bus")) return 0xFF00897B;
        if (ic.equals("school")) return 0xFF8E24AA;
        if (ic.equals("church")) return 0xFF6D4C41;
        if (ic.equals("park")) return 0xFF43A047;
        if (ic.equals("signpost") || ic.equals("location_city")) return Main.LIGHT ? 0xFF8A82A3 : 0xFF7A7295;
        return Main.RED;
    }

    /** Lugares propios cuyo nombre tiene una palabra que empieza con lo escrito (máx. 3, sin repetidos). */
    static List<Nav.Place> personal(Context c, String q) {
        String f = TextNorm.norm(q);
        List<Nav.Place> all = new ArrayList<Nav.Place>();
        List<Nav.Place> fav = Nav.favorites(c), rec = Nav.recents(c);
        if (fav != null) all.addAll(fav);
        if (rec != null) all.addAll(rec);
        try {
            JSONArray h = new JSONArray(c.getSharedPreferences("launcher", 0).getString(HIST, "[]"));
            for (int i = h.length() - 1; i >= 0; i--) {
                JSONObject o = h.getJSONObject(i);
                Nav.Place p = new Nav.Place();
                p.name = o.optString("n", ""); p.sub = o.optString("s", "");
                p.lat = o.getDouble("la"); p.lon = o.getDouble("lo");
                all.add(p);
            }
        } catch (Throwable ignored) { }
        List<Nav.Place> out = new ArrayList<Nav.Place>();
        if (f.length() < 2) return out;
        for (Nav.Place p : all) {
            String n = TextNorm.norm(p.name);
            if (!(" " + n).contains(" " + f)) continue;
            boolean dup = false;
            for (Nav.Place o : out) if (dist(o.lat, o.lon, p.lat, p.lon) < 150) dup = true;
            if (!dup) out.add(p);
            if (out.size() >= 3) break;
        }
        return out;
    }

    private static void search(final String query) {
        final Main a = host;
        final String q = query == null ? "" : query.trim();
        if (a == null || list == null || q.length() == 0) return;
        hideKeyboard();
        final int my = ++seq;
        list.removeAllViews();
        list.addView(header(a, "BUSCANDO «" + q.toUpperCase(Main.ES) + "»…"));
        double[] w = a.maozWhere();
        Nav.search(a, q, w[0], w[1], a.maozMph(), new Nav.SearchCb() { public void onResult(List<Nav.Place> places, String error) {
            if (my != seq || list == null) return;
            showResults("RESULTADOS PARA «" + q.toUpperCase(Main.ES) + "»", places, error, "location_on", Main.RED);
        } });
    }

    private static void category(String cat, final String label, final String ic, final int color) {
        final Main a = host;
        if (a == null || list == null) return;
        if (field != null && field.getText().length() > 0) field.setText("");
        final int my = ++seq;
        list.removeAllViews();
        list.addView(header(a, label.toUpperCase(Main.ES) + " CERCA…"));
        double[] w = a.maozWhere();
        Nav.searchCategory(cat, w[0], w[1], a.maozMph(), new Nav.SearchCb() { public void onResult(List<Nav.Place> places, String error) {
            if (my != seq || list == null) return;
            if (places == null && error == null) error = "Esta categoría necesita el mapa sin conexión (Ajustes → Mapa y clima)";
            showResults(label.toUpperCase(Main.ES) + " MÁS CERCA", places, error, ic, color);
        } });
    }

    private static void showResults(String title, List<Nav.Place> places, String error, String ic, int color) {
        final Main a = host;
        list.removeAllViews();
        wide(true);
        list.addView(header(a, title));
        if (places == null || places.isEmpty()) {
            TextView t = text(a, error != null ? error : "No encontré resultados. Prueba con otro nombre o un barrio.", 19, Main.MUTED, false);
            t.setPadding(px(6), px(8), px(6), px(8));
            list.addView(t);
        } else {
            double[] w = a.maozWhere();
            boolean byName = "location_on".equals(ic);
            for (Nav.Place p : places) list.addView(row(a, byName ? placeIcon(p) : ic, byName ? placeColor(p) : color, p.name, p.sub, eta(w, p.lat, p.lon), p));
        }
        View back = row(a, "arrow_back", Main.LIGHT ? 0xFF8A82A3 : 0xFF5A5275, "Volver a las recomendaciones", null, null, null);
        back.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { if (field != null) field.setText(""); showHome(); } });
        list.addView(back);
    }

    private static void pick(Nav.Place p) {
        Main a = host;
        boolean ins = insertActive, st = stopMode;
        close();
        if (a != null && p != null) a.maozPick(p, ins, st);
    }

    private static void hideKeyboard() {
        if (field == null) return;
        try { ((InputMethodManager) field.getContext().getSystemService(Context.INPUT_METHOD_SERVICE)).hideSoftInputFromWindow(field.getWindowToken(), 0); } catch (Throwable ignored) { }
        field.clearFocus();
    }

    // ───────────────────────── recomendaciones ─────────────────────────

    static final class Reco {
        Nav.Place place; String why, icon = "auto_awesome"; double score;
    }

    private static final String HIST = "maoz_hist";
    private static final String[] DAYS = {"domingos", "lunes", "martes", "miércoles", "jueves", "viernes", "sábados"};

    /** Cada destino que se navega queda en el historial (los últimos 150), con la hora: de ahí salen las recomendaciones. */
    static void remember(Context c, Nav.Place p) {
        if (p == null || Double.isNaN(p.lat) || Double.isNaN(p.lon)) return;
        SharedPreferences sp = c.getSharedPreferences("launcher", 0);
        try {
            JSONArray old = new JSONArray(sp.getString(HIST, "[]"));
            JSONArray out = new JSONArray();
            int from = Math.max(0, old.length() - 149);
            for (int i = from; i < old.length(); i++) out.put(old.get(i));
            JSONObject o = new JSONObject();
            o.put("n", p.name == null ? "" : p.name);
            o.put("s", p.sub == null ? "" : p.sub);
            o.put("la", p.lat);
            o.put("lo", p.lon);
            o.put("t", System.currentTimeMillis());
            out.put(o);
            sp.edit().putString(HIST, out.toString()).apply();
        } catch (Throwable ignored) { }
    }

    /**
     * Puntaje por lugar (agrupado cada ~100 m): cada visita suma más si fue a una hora parecida (±1,5 h) y el mismo
     * día de la semana; las visitas viejas pesan menos (vida media de 45 días). Casa y Trabajo según la hora.
     */
    static List<Reco> recommend(Context c, double lat, double lon, int max) {
        long now = System.currentTimeMillis();
        Calendar cal = Calendar.getInstance();
        int dow = cal.get(Calendar.DAY_OF_WEEK) - 1;
        double hour = cal.get(Calendar.HOUR_OF_DAY) + cal.get(Calendar.MINUTE) / 60.0;
        boolean weekend = dow == 0 || dow == 6;
        HashMap<String, Reco> by = new HashMap<String, Reco>();
        HashMap<String, int[]> stats = new HashMap<String, int[]>();   // visitas, mismo día+hora, misma hora, días desde la última
        try {
            JSONArray h = new JSONArray(c.getSharedPreferences("launcher", 0).getString(HIST, "[]"));
            for (int i = 0; i < h.length(); i++) {
                JSONObject o = h.getJSONObject(i);
                double la = o.getDouble("la"), lo = o.getDouble("lo");
                if (!Double.isNaN(lat) && dist(lat, lon, la, lo) < 400) continue;   // ya estás ahí
                String key = Math.round(la * 1000) + "," + Math.round(lo * 1000);
                Calendar e = Calendar.getInstance();
                e.setTimeInMillis(o.getLong("t"));
                int edow = e.get(Calendar.DAY_OF_WEEK) - 1;
                double eh = e.get(Calendar.HOUR_OF_DAY) + e.get(Calendar.MINUTE) / 60.0;
                double dh = Math.abs(eh - hour);
                if (dh > 12) dh = 24 - dh;
                double age = Math.max(0, (now - o.getLong("t")) / 86_400_000.0);
                double timeW = Math.exp(-(dh * dh) / (2 * 1.5 * 1.5));
                boolean eWeekend = edow == 0 || edow == 6;
                double dayW = edow == dow ? 1.0 : eWeekend == weekend ? 0.5 : 0.15;
                double sc = Math.pow(0.5, age / 45.0) * (0.35 + 1.65 * timeW * dayW);
                Reco r = by.get(key);
                if (r == null) {
                    r = new Reco();
                    r.place = new Nav.Place();
                    r.place.lat = la; r.place.lon = lo;
                    by.put(key, r);
                    stats.put(key, new int[]{0, 0, 0, 9999});
                }
                r.place.name = o.optString("n", "Lugar");    // el nombre más reciente
                r.place.sub = o.optString("s", "");
                r.score += sc;
                int[] st = stats.get(key);
                st[0]++;
                if (dh <= 1.5 && edow == dow) st[1]++;
                if (dh <= 1.5) st[2]++;
                st[3] = Math.min(st[3], (int) age);
            }
        } catch (Throwable ignored) { }
        List<Reco> out = new ArrayList<Reco>();
        for (java.util.Map.Entry<String, Reco> en : by.entrySet()) {
            Reco r = en.getValue();
            int[] st = stats.get(en.getKey());
            if (r.score < 0.6 && st[0] < 2) continue;
            if (st[1] >= 1 && st[0] >= 2) { r.why = "Sueles ir los " + DAYS[dow] + " a esta hora"; r.score += 0.5; }
            else if (st[2] >= 2) r.why = "Sueles ir a esta hora";
            else if (st[0] >= 3) r.why = "Vas seguido · " + st[0] + " veces";
            else r.why = st[3] == 0 ? "Fuiste hoy" : st[3] == 1 ? "Fuiste ayer" : "Fuiste hace " + st[3] + " días";
            out.add(r);
        }
        // Casa por la tarde y noche; Trabajo las mañanas de lunes a viernes
        int hr = cal.get(Calendar.HOUR_OF_DAY);
        Nav.Place home = Nav.savedPlace(c, "nav_home"), work = Nav.savedPlace(c, "nav_work");
        if (home != null && (hr >= 17 || hr < 4) && far(lat, lon, home)) out.add(fixed(home, "Casa", "Es hora de volver a casa", "home", 9));
        if (work != null && !weekend && hr >= 6 && hr < 11 && far(lat, lon, work)) out.add(fixed(work, "Trabajo", "Rumbo al trabajo", "work", 8));
        Collections.sort(out, new Comparator<Reco>() { public int compare(Reco x, Reco y) { return Double.compare(y.score, x.score); } });
        // sin repetidos (Casa también puede estar en el historial)
        List<Reco> uniq = new ArrayList<Reco>();
        for (Reco r : out) {
            boolean dup = false;
            for (Reco u : uniq) if (dist(u.place.lat, u.place.lon, r.place.lat, r.place.lon) < 150) dup = true;
            if (!dup) uniq.add(r);
            if (uniq.size() >= max) break;
        }
        return uniq;
    }

    private static boolean far(double lat, double lon, Nav.Place p) {
        return Double.isNaN(lat) || dist(lat, lon, p.lat, p.lon) > 1000;
    }

    private static Reco fixed(Nav.Place p, String label, String why, String icon, double score) {
        Reco r = new Reco();
        r.place = new Nav.Place();
        r.place.name = label;
        r.place.sub = p.name;
        r.place.lat = p.lat; r.place.lon = p.lon;
        r.why = why; r.icon = icon; r.score = score;
        return r;
    }

    /** Al encender (una vez cada 3 h): si hay un destino muy probable a esta hora, lo propone con un aviso. */
    static void suggestOnStart(final Main a) {
        SharedPreferences p = a.getSharedPreferences("launcher", 0);
        if (Nav.active != null || !p.getBoolean("aviso_reco", true)) return;
        long now = System.currentTimeMillis();
        if (now - p.getLong("reco_shown", 0) < 3 * 3600_000L) return;
        double[] w = a.maozWhere();
        List<Reco> r = recommend(a, w[0], w[1], 1);
        if (r.isEmpty() || r.get(0).score < 1.6) return;
        final Reco best = r.get(0);
        p.edit().putLong("reco_shown", now).apply();
        Aviso.show(a, best.icon, Maoz.PURPLE, "¿Vamos a " + best.place.name + "?", best.why + " · " + eta(w, best.place.lat, best.place.lon) + " · toca para ir",
            10000, new Runnable() { public void run() { a.maozPick(best.place, false, false); } });
    }

    static double dist(double la1, double lo1, double la2, double lo2) {
        double r = 6371000, dLa = Math.toRadians(la2 - la1), dLo = Math.toRadians(lo2 - lo1);
        double h = Math.sin(dLa / 2) * Math.sin(dLa / 2) + Math.cos(Math.toRadians(la1)) * Math.cos(Math.toRadians(la2)) * Math.sin(dLo / 2) * Math.sin(dLo / 2);
        return 2 * r * Math.asin(Math.min(1, Math.sqrt(h)));
    }

    /** «4,2 km · ~12 min»: en línea recta × 1,35 y a la velocidad típica de la ciudad (sin internet). */
    static String eta(double[] w, double lat, double lon) {
        if (w == null || Double.isNaN(w[0]) || Double.isNaN(lat)) return null;
        double km = dist(w[0], w[1], lat, lon) / 1000.0 * 1.35;
        double v = km < 8 ? 24 : km < 25 ? 35 : 60;
        int min = (int) Math.max(1, Math.round(km / v * 60));
        String d = km < 10 ? String.format(Main.ES, "%.1f km", km) : String.format(Main.ES, "%.0f km", km);
        return d + " · ~" + (min >= 60 ? (min / 60) + " h " + (min % 60) + " min" : min + " min");
    }

    // ───────────────────────── piezas ─────────────────────────

    private static TextView header(Main a, String t) {
        TextView v = text(a, t, 15, Main.MUTED, true);
        v.setLetterSpacing(0.08f);
        v.setPadding(px(6), px(14), 0, px(8));
        return v;
    }

    private static View row(Main a, String ic, int color, String name, String sub, String right, final Nav.Place p) {
        LinearLayout r = new LinearLayout(a);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setBackground(press(Main.LIGHT ? 0x0D000000 : 0x14FFFFFF, 20));
        r.setPadding(px(12), px(12), px(16), px(12));
        r.addView(iconCircle(a, ic, color, 50), new LinearLayout.LayoutParams(px(50), px(50)));
        LinearLayout t = new LinearLayout(a);
        t.setOrientation(LinearLayout.VERTICAL);
        TextView nt = text(a, name == null ? "" : name, 21, Main.TEXT, true);
        nt.setMaxLines(2);
        nt.setEllipsize(TextUtils.TruncateAt.END);
        t.addView(nt);
        if (sub != null && sub.length() > 0) {
            TextView st = text(a, sub, 16, Main.MUTED, false);
            st.setSingleLine(true);
            st.setEllipsize(TextUtils.TruncateAt.END);
            st.setPadding(0, px(3), 0, 0);
            t.addView(st);
        }
        LinearLayout.LayoutParams tl = new LinearLayout.LayoutParams(0, -2, 1);
        tl.leftMargin = px(14);
        r.addView(t, tl);
        if (right != null) {
            int dot = right.indexOf(" · ");
            LinearLayout rc = new LinearLayout(a);
            rc.setOrientation(LinearLayout.VERTICAL);
            rc.setGravity(Gravity.RIGHT);
            rc.addView(text(a, dot > 0 ? right.substring(dot + 3) : right, 18, Main.TEXT, true));
            if (dot > 0) rc.addView(text(a, right.substring(0, dot), 15, Main.MUTED, false));
            LinearLayout.LayoutParams rl = new LinearLayout.LayoutParams(-2, -2);
            rl.leftMargin = px(10);
            r.addView(rc, rl);
        }
        if (p != null) {
            r.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { pick(p); } });
            r.setOnLongClickListener(new View.OnLongClickListener() { public boolean onLongClick(View v) {
                Main m = host;
                close();
                if (m != null) m.maozPlaceOptions(p);
                return true;
            } });
        }
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.bottomMargin = px(8);
        r.setLayoutParams(lp);
        return r;
    }

    private static View tile(Main a, String ic, String label, int color, final Runnable r) {
        LinearLayout t = new LinearLayout(a);
        t.setGravity(Gravity.CENTER_VERTICAL);
        t.setBackground(press(Main.LIGHT ? 0x0F000000 : 0x1AFFFFFF, 20));
        t.setPadding(px(12), 0, px(10), 0);
        t.addView(iconCircle(a, ic, color, 52), new LinearLayout.LayoutParams(px(52), px(52)));
        TextView l = text(a, label, 19, Main.TEXT, true);
        l.setMaxLines(2);
        LinearLayout.LayoutParams ll = new LinearLayout.LayoutParams(0, -2, 1);
        ll.leftMargin = px(12);
        t.addView(l, ll);
        t.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { r.run(); } });
        return t;
    }

    private static TextView chip(Main a, String label, int bg, int fg, final Runnable r) {
        TextView t = text(a, label, 20, fg, true);
        t.setGravity(Gravity.CENTER);
        t.setBackground(press(bg, 28));
        if (r != null) t.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { r.run(); } });
        return t;
    }

    private static TextView text(Main a, String t, float size, int color, boolean bold) {
        TextView v = new TextView(a);
        v.setText(t);
        v.setTextColor(color);
        v.setTextSize(TypedValue.COMPLEX_UNIT_PX, size * S * Main.FONT);
        v.setTypeface(Typeface.create(bold ? "sans-serif-medium" : "sans-serif", Typeface.NORMAL));
        v.setIncludeFontPadding(false);
        return v;
    }

    /** Fondo con estado «presionado» (se aclara/oscurece al tocar). */
    private static StateListDrawable press(int color, float r) {
        StateListDrawable d = new StateListDrawable();
        GradientDrawable on = new GradientDrawable();
        on.setColor(Main.LIGHT ? 0x26000000 : 0x33FFFFFF);
        on.setCornerRadius(px(r));
        GradientDrawable off = new GradientDrawable();
        off.setColor(color);
        off.setCornerRadius(px(r));
        d.addState(new int[]{android.R.attr.state_pressed}, on);
        d.addState(new int[0], off);
        return d;
    }

    private static ImageView icon(Main a, String name, int tint) {
        ImageView iv = new ImageView(a);
        Bitmap b = NavFull.icon(a, name);
        if (b != null) iv.setImageBitmap(b);
        if (tint != Color.WHITE) iv.setColorFilter(tint);
        return iv;
    }

    private static View iconCircle(Main a, String ic, int color, float d) {
        FrameLayout f = new FrameLayout(a);
        GradientDrawable g = new GradientDrawable();
        g.setShape(GradientDrawable.OVAL);
        g.setColor(color);
        f.setBackground(g);
        f.addView(icon(a, ic, Color.WHITE), new FrameLayout.LayoutParams(px(d * 0.56f), px(d * 0.56f), Gravity.CENTER));
        return f;
    }

    private static View circle(Main a, String ic, int bg, int tint, final Runnable r) {
        FrameLayout f = new FrameLayout(a);
        GradientDrawable g = new GradientDrawable();
        g.setShape(GradientDrawable.OVAL);
        g.setColor(bg);
        f.setBackground(g);
        f.addView(icon(a, ic, tint), new FrameLayout.LayoutParams(px(30), px(30), Gravity.CENTER));
        f.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { r.run(); } });
        return f;
    }
}
