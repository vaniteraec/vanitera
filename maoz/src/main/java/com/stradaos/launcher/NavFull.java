package com.stradaos.launcher;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.util.DisplayMetrics;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.io.InputStream;
import java.util.Calendar;

/**
 * MAOZ 3.3: la navegación a pantalla completa, al estilo de Waze. Usa el MISMO mapa del inicio (se mueve a esta
 * capa y vuelve a su tarjeta al salir): no se crea un segundo mapa, así no gasta más memoria.
 *
 * Arriba a la izquierda, la flecha del próximo giro con la distancia y la calle; abajo, la hora de llegada, los
 * minutos y los kilómetros que faltan, y botones grandes (Salir, Menú, Terminar). A la izquierda la velocidad
 * (roja al pasar el límite) y a la derecha centrar.
 */
final class NavFull {
    private NavFull() { }

    private static FrameLayout overlay;
    private static LiveMapView map;
    private static ViewGroup origParent;
    private static int origIndex;
    private static ViewGroup.LayoutParams origLp;
    private static Main host;
    private static float S = 1;
    private static final Handler ui = new Handler(Looper.getMainLooper());

    private static Nav.ManeuverView turnIc, nextIc;
    private static TextView distTv, streetTv, nextTv, etaClockTv, etaRestTv, speedTv, speedUnitTv, limitTv;
    private static LinearLayout nextBox, elevBox;
    private static android.widget.ImageView elevIc;
    private static TextView elevTv;
    private static View speedBubble, recenter;

    static boolean isOpen() { return overlay != null; }

    private static int px(float v) { return Math.round(v * S); }

    static void open(final Main a) {
        if (overlay != null || Nav.active == null) return;
        LiveMapView lm = a.maozLiveMap();
        if (lm == null || !(lm.getParent() instanceof ViewGroup)) return;
        View root = a.findViewById(android.R.id.content);
        if (!(root instanceof FrameLayout)) return;
        host = a;
        DisplayMetrics dm = a.getResources().getDisplayMetrics();
        int sw = dm.widthPixels, sh = dm.heightPixels;
        S = sw >= sh ? Math.min(sw / 1024f, sh / 600f) : Math.min(sw / 600f, sh / 1024f);
        if (S <= 0) S = 1;
        boolean narrow = sw < sh;

        overlay = new FrameLayout(a);
        overlay.setBackgroundColor(Main.BG);
        overlay.setClickable(true);

        // el mapa del inicio pasa a esta capa
        map = lm;
        origParent = (ViewGroup) lm.getParent();
        origIndex = origParent.indexOfChild(lm);
        origLp = lm.getLayoutParams();
        origParent.removeView(lm);
        overlay.addView(lm, new FrameLayout.LayoutParams(-1, -1));
        lm.setVisibility(View.VISIBLE);

        // ── giro ──
        LinearLayout turn = new LinearLayout(a);
        turn.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable tg = new GradientDrawable();
        tg.setColor(Main.RED);
        tg.setCornerRadius(px(26));
        turn.setBackground(tg);
        turn.setPadding(px(18), px(14), px(22), px(14));
        if (android.os.Build.VERSION.SDK_INT >= 21) turn.setElevation(px(10));
        LinearLayout top = new LinearLayout(a);
        top.setGravity(Gravity.CENTER_VERTICAL);
        turnIc = new Nav.ManeuverView(a);
        top.addView(turnIc, new LinearLayout.LayoutParams(px(78), px(78)));
        distTv = text(a, "", 44, Color.WHITE, true);
        LinearLayout.LayoutParams dl = new LinearLayout.LayoutParams(-2, -2);
        dl.leftMargin = px(14);
        top.addView(distTv, dl);
        turn.addView(top);
        streetTv = text(a, "", 24, 0xF2FFFFFF, false);
        streetTv.setMaxLines(2);
        streetTv.setEllipsize(TextUtils.TruncateAt.END);
        streetTv.setPadding(px(4), px(6), 0, 0);
        turn.addView(streetTv);
        FrameLayout.LayoutParams tl = new FrameLayout.LayoutParams(narrow ? -1 : px(430), -2, Gravity.TOP | Gravity.LEFT);
        tl.leftMargin = tl.topMargin = px(16);
        if (narrow) tl.rightMargin = px(16);
        overlay.addView(turn, tl);
        turn.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { a.maozNavMenu(); } });

        // ── luego ──
        nextBox = new LinearLayout(a);
        nextBox.setGravity(Gravity.CENTER_VERTICAL);
        nextBox.setBackground(round(darker(Main.RED), 18));
        nextBox.setPadding(px(14), px(8), px(18), px(8));
        nextBox.addView(text(a, "Luego", 18, 0xE6FFFFFF, true));
        nextIc = new Nav.ManeuverView(a);
        LinearLayout.LayoutParams nl = new LinearLayout.LayoutParams(px(34), px(34));
        nl.leftMargin = px(10);
        nextBox.addView(nextIc, nl);
        nextTv = text(a, "", 18, 0xE6FFFFFF, false);
        nextTv.setSingleLine(true);
        nextTv.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams ntl = new LinearLayout.LayoutParams(-2, -2);
        ntl.leftMargin = px(8);
        nextBox.addView(nextTv, ntl);
        FrameLayout.LayoutParams nbl = new FrameLayout.LayoutParams(-2, -2, Gravity.TOP | Gravity.LEFT);
        nbl.leftMargin = px(28);
        nbl.topMargin = px(16 + 150);
        overlay.addView(nextBox, nbl);
        nextBox.setVisibility(View.GONE);

        // ── MAOZ 3.5: paso elevado (subir / seguir por abajo) ──
        elevBox = new LinearLayout(a);
        elevBox.setGravity(Gravity.CENTER_VERTICAL);
        elevBox.setPadding(px(14), px(10), px(18), px(10));
        if (android.os.Build.VERSION.SDK_INT >= 21) elevBox.setElevation(px(8));
        elevIc = new android.widget.ImageView(a);
        elevBox.addView(elevIc, new LinearLayout.LayoutParams(px(34), px(34)));
        elevTv = text(a, "", 20, Color.WHITE, true);
        elevTv.setMaxLines(2);
        LinearLayout.LayoutParams etl = new LinearLayout.LayoutParams(-2, -2);
        etl.leftMargin = px(10);
        elevBox.addView(elevTv, etl);
        FrameLayout.LayoutParams ebl = new FrameLayout.LayoutParams(narrow ? -1 : px(430), -2, Gravity.TOP | Gravity.LEFT);
        ebl.leftMargin = px(16);
        if (narrow) ebl.rightMargin = px(16);
        ebl.topMargin = px(16 + 150);
        overlay.addView(elevBox, ebl);
        elevBox.setVisibility(View.GONE);

        // ── barra de abajo ──
        LinearLayout bar = new LinearLayout(a);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setBackground(round(Main.solidCard(), 30));
        bar.setPadding(px(12), px(10), px(12), px(10));
        if (android.os.Build.VERSION.SDK_INT >= 21) bar.setElevation(px(10));
        bar.addView(circle(a, "arrow_back", Main.LIGHT ? 0x1A000000 : 0x26FFFFFF, Main.ICON, new Runnable() { public void run() { close(a); } }),
            new LinearLayout.LayoutParams(px(64), px(64)));
        LinearLayout eta = new LinearLayout(a);
        eta.setOrientation(LinearLayout.VERTICAL);
        eta.setGravity(Gravity.CENTER);
        etaClockTv = text(a, "", 32, Main.TEXT, true);
        etaClockTv.setGravity(Gravity.CENTER);
        eta.addView(etaClockTv);
        etaRestTv = text(a, "", 19, Main.MUTED, false);
        etaRestTv.setGravity(Gravity.CENTER);
        eta.addView(etaRestTv);
        bar.addView(eta, new LinearLayout.LayoutParams(0, -2, 1));
        bar.addView(circle(a, "dehaze", Main.LIGHT ? 0x1A000000 : 0x26FFFFFF, Main.ICON, new Runnable() { public void run() { a.maozNavMenu(); } }),
            new LinearLayout.LayoutParams(px(64), px(64)));
        TextView end = text(a, "Terminar", 22, Color.WHITE, true);
        end.setGravity(Gravity.CENTER);
        end.setBackground(round(0xFFE53935, 32));
        end.setPadding(px(26), 0, px(26), 0);
        end.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { a.maozStopNav(); close(a); } });
        LinearLayout.LayoutParams el = new LinearLayout.LayoutParams(-2, px(64));
        el.leftMargin = px(12);
        bar.addView(end, el);
        FrameLayout.LayoutParams bl = new FrameLayout.LayoutParams(narrow ? -1 : px(600), -2, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        bl.bottomMargin = px(14);
        bl.leftMargin = bl.rightMargin = px(14);
        overlay.addView(bar, bl);
        bar.setClickable(true);

        // ── velocidad ──
        FrameLayout sp = new FrameLayout(a);
        GradientDrawable sg = new GradientDrawable();
        sg.setShape(GradientDrawable.OVAL);
        sg.setColor(Main.solidCard());
        sg.setStroke(px(3), Main.LIGHT ? 0x33000000 : 0x40FFFFFF);
        sp.setBackground(sg);
        LinearLayout sc = new LinearLayout(a);
        sc.setOrientation(LinearLayout.VERTICAL);
        sc.setGravity(Gravity.CENTER);
        speedTv = text(a, "–", 34, Main.TEXT, true);
        speedTv.setGravity(Gravity.CENTER);
        sc.addView(speedTv);
        speedUnitTv = text(a, a.maozMph() ? "mph" : "km/h", 13, Main.MUTED, false);
        speedUnitTv.setGravity(Gravity.CENTER);
        sc.addView(speedUnitTv);
        sp.addView(sc, new FrameLayout.LayoutParams(-1, -1));
        FrameLayout.LayoutParams spl = new FrameLayout.LayoutParams(px(96), px(96), Gravity.BOTTOM | Gravity.LEFT);
        spl.leftMargin = px(18);
        spl.bottomMargin = px(narrow ? 120 : 18);
        overlay.addView(sp, spl);
        speedBubble = sp;
        limitTv = text(a, "", 24, 0xFF181A1F, true);
        limitTv.setGravity(Gravity.CENTER);
        GradientDrawable lg = new GradientDrawable();
        lg.setShape(GradientDrawable.OVAL);
        lg.setColor(0xFFFDFDFE);
        lg.setStroke(px(6), 0xFFD92B2B);
        limitTv.setBackground(lg);
        FrameLayout.LayoutParams ll = new FrameLayout.LayoutParams(px(64), px(64), Gravity.BOTTOM | Gravity.LEFT);
        ll.leftMargin = px(120);
        ll.bottomMargin = px(narrow ? 136 : 34);
        overlay.addView(limitTv, ll);
        limitTv.setVisibility(View.GONE);

        // ── centrar ──
        LinearLayout right = new LinearLayout(a);
        right.setOrientation(LinearLayout.VERTICAL);
        recenter = circle(a, "my_location", Main.solidCard(), Main.ICON, new Runnable() { public void run() { if (map != null) map.follow(); update(); } });
        right.addView(recenter, new LinearLayout.LayoutParams(px(68), px(68)));
        FrameLayout.LayoutParams rl = new FrameLayout.LayoutParams(-2, -2, Gravity.RIGHT | Gravity.BOTTOM);
        rl.rightMargin = px(18);
        rl.bottomMargin = px(narrow ? 120 : 18);
        overlay.addView(right, rl);

        ((FrameLayout) root).addView(overlay, new FrameLayout.LayoutParams(-1, -1));
        overlay.setAlpha(0f);
        overlay.animate().alpha(1f).setDuration(200).start();
        a.getSharedPreferences("launcher", 0).edit().putBoolean("navfull_open", true).apply();
        update();
        ui.removeCallbacks(tick);
        ui.postDelayed(tick, 1000);
    }

    private static final Runnable tick = new Runnable() { public void run() {
        if (overlay == null) return;
        if (Nav.active == null) { Main a = host; if (a != null) close(a); return; }
        update();
        ui.postDelayed(this, 1000);
    } };

    /** Devuelve el mapa a su tarjeta del inicio. */
    static void close(Main a) {
        ui.removeCallbacks(tick);
        FrameLayout o = overlay;
        overlay = null;
        if (o == null) return;
        LiveMapView lm = map;
        map = null;
        if (lm != null) {
            o.removeView(lm);
            // la tarjeta puede ya no existir (la vista se reconstruyó): entonces este mapa se descarta
            if (origParent != null && lm == a.maozLiveMap()) {
                int idx = Math.max(0, Math.min(origIndex, origParent.getChildCount()));
                origParent.addView(lm, idx, origLp != null ? origLp : new FrameLayout.LayoutParams(-1, -1));
            }
        }
        origParent = null; origLp = null;
        if (o.getParent() instanceof ViewGroup) ((ViewGroup) o.getParent()).removeView(o);
        turnIc = nextIc = null; distTv = streetTv = nextTv = etaClockTv = etaRestTv = speedTv = speedUnitTv = limitTv = null;
        nextBox = null; speedBubble = null; recenter = null; elevBox = null; elevIc = null; elevTv = null;
        a.getSharedPreferences("launcher", 0).edit().putBoolean("navfull_open", false).apply();
    }

    /** Textos del giro, la llegada y la velocidad (también lo llama Main.updateNavHud). */
    static void update() {
        Main a = host;
        if (overlay == null || a == null) return;
        Nav.Route r = Nav.active;
        if (r == null) return;
        boolean mph = a.maozMph();
        Nav.Step st = Nav.currentStep();
        turnIc.setIcon(st != null ? st.icon : 0);
        if (Nav.rerouting) { distTv.setText("Recalculando…"); distTv.setTextSize(TypedValue.COMPLEX_UNIT_PX, 30 * S * Main.FONT); }
        else {
            distTv.setTextSize(TypedValue.COMPLEX_UNIT_PX, 44 * S * Main.FONT);
            distTv.setText(Nav.fmtStepDist(Nav.offlineOffRoute ? Nav.offRouteM : Nav.distToStepM, mph));
        }
        String street = Nav.offlineOffRoute ? "Vuelve a la ruta"
            : st != null && st.street != null && st.street.length() > 0 ? st.street
            : st != null && st.instruction != null ? I18n.t(st.instruction) : r.destName != null ? r.destName : "";
        streetTv.setText(street);
        // «luego»: el giro siguiente, si viene pronto (menos de 400 m después del próximo)
        int ni = Nav.curStepIdx + 1;
        if (ni < r.steps.size() && !Nav.rerouting) {
            Nav.Step nx = r.steps.get(ni);
            boolean soon = nx.distM > 0 && nx.distM < 400;
            nextBox.setVisibility(soon ? View.VISIBLE : View.GONE);
            if (soon) {
                nextIc.setIcon(nx.icon);
                nextTv.setText(nx.street != null && nx.street.length() > 0 ? nx.street : nx.instruction != null ? I18n.t(nx.instruction) : "");
            }
        } else nextBox.setVisibility(View.GONE);

        String ch = Elevados.chip;
        if (ch != null && !Nav.rerouting && !Nav.offlineOffRoute) {
            boolean take = Elevados.chipTake;
            elevBox.setBackground(round(take ? 0xFF2F7CF6 : 0xFFF2A007, 18));
            android.graphics.Bitmap ib = icon(a, take ? "trending_up" : "alt_route");
            if (ib != null) elevIc.setImageBitmap(ib);
            elevTv.setTextColor(take ? Color.WHITE : 0xFF1A1300);
            elevIc.setColorFilter(take ? Color.WHITE : 0xFF1A1300);
            elevTv.setText(ch + " · " + Nav.fmtStepDist(Elevados.chipDistM, mph));
            FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) elevBox.getLayoutParams();
            int want = px(16 + 150 + (nextBox.getVisibility() == View.VISIBLE ? 60 : 0));
            if (lp.topMargin != want) { lp.topMargin = want; elevBox.setLayoutParams(lp); }
            elevBox.setVisibility(View.VISIBLE);
        } else elevBox.setVisibility(View.GONE);

        double rem = Math.max(0, Nav.remDurS);
        Calendar c = Calendar.getInstance();
        c.add(Calendar.SECOND, (int) rem);
        etaClockTv.setText(String.format(Main.ES, "%d:%02d", c.get(Calendar.HOUR_OF_DAY), c.get(Calendar.MINUTE)));
        int min = (int) Math.round(rem / 60.0);
        String left = (min >= 60 ? (min / 60) + " h " + (min % 60) + " min" : Math.max(1, min) + " min") + " · " + Nav.fmtStepDist(Nav.remDistM, mph);
        int dMin = (int) Math.round(Nav.trafficDelayS / 60.0);
        if (dMin >= 1) left += " · +" + dMin + " min tráfico";
        etaRestTv.setText(left);

        float v = a.maozSpeedKmh();
        int lim = a.getSharedPreferences("launcher", 0).getInt("speed_alert", 110);
        boolean over = !Float.isNaN(v) && ((lim > 0 && v >= lim) || Nav.speedingAlert);
        speedTv.setText(Float.isNaN(v) ? "–" : String.valueOf(Math.round(mph ? v / 1.60934f : v)));
        GradientDrawable sg = (GradientDrawable) speedBubble.getBackground();
        sg.setColor(over ? 0xFFE53935 : Main.solidCard());
        speedTv.setTextColor(over ? Color.WHITE : Main.TEXT);
        speedUnitTv.setTextColor(over ? 0xE6FFFFFF : Main.MUTED);
        if (Nav.curSpeedLimitKmh > 0) {
            int val = mph ? Math.max(5, (int) (Math.round((Nav.curSpeedLimitKmh / 1.60934) / 5.0) * 5)) : Nav.curSpeedLimitKmh;
            limitTv.setText(String.valueOf(val));
            limitTv.setVisibility(View.VISIBLE);
        } else limitTv.setVisibility(View.GONE);
        recenter.setVisibility(map != null && map.isExploring() ? View.VISIBLE : View.INVISIBLE);
    }

    // ───────────────────────── piezas ─────────────────────────

    private static TextView text(Main a, String t, float size, int color, boolean bold) {
        TextView v = new TextView(a);
        v.setText(t);
        v.setTextColor(color);
        v.setTextSize(TypedValue.COMPLEX_UNIT_PX, size * S * Main.FONT);
        v.setTypeface(Typeface.create(bold ? "sans-serif-medium" : "sans-serif", bold ? Typeface.BOLD : Typeface.NORMAL));
        v.setIncludeFontPadding(false);
        return v;
    }

    private static GradientDrawable round(int color, float r) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(px(r));
        return d;
    }

    static int darker(int c) {
        return Color.argb(255, (int) (Color.red(c) * 0.72f), (int) (Color.green(c) * 0.72f), (int) (Color.blue(c) * 0.72f));
    }

    private static View circle(Main a, String icon, int bg, int tint, final Runnable r) {
        FrameLayout f = new FrameLayout(a);
        GradientDrawable g = new GradientDrawable();
        g.setShape(GradientDrawable.OVAL);
        g.setColor(bg);
        f.setBackground(g);
        if (android.os.Build.VERSION.SDK_INT >= 21) f.setElevation(px(6));
        ImageView iv = new ImageView(a);
        Bitmap b = icon(a, icon);
        if (b != null) iv.setImageBitmap(b);
        if (tint != Color.WHITE) iv.setColorFilter(tint);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(px(32), px(32), Gravity.CENTER);
        f.addView(iv, lp);
        f.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { r.run(); } });
        return f;
    }

    static Bitmap icon(android.content.Context a, String name) {
        try {
            InputStream in = a.getAssets().open("ic/" + name + ".png");
            Bitmap b = BitmapFactory.decodeStream(in);
            in.close();
            return b;
        } catch (Throwable e) { return null; }
    }
}
