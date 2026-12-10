package com.maoz.gpsbt;

import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.provider.Settings;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.List;

/** Pantalla de GPS Android (2.6, solo Wi-Fi): tocas «Iniciar envío» y la radio se conecta al punto de acceso de este celular. */
public class MainActivity extends Activity {
    static final int BG = 0xFF120C22, CARD = 0xFF1E1535, CARD2 = 0xFF2A2045, PURPLE = 0xFF8E5CF7, RED = 0xFFE53935,
            GREEN = 0xFF2EAD5B, AMBER = 0xFFF2A007, TEXT = 0xFFF7F5FC, MUTED = 0xFFB3ABCB;

    private TextView stTitle, stDetail, stExtra, goBtn;
    private View dot;
    private final Handler h = new Handler(Looper.getMainLooper());
    private final Runnable tick = new Runnable() { public void run() { refresh(); h.postDelayed(this, 1000); } };
    private boolean pendingStart;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        if (Build.VERSION.SDK_INT >= 21) getWindow().setStatusBarColor(BG);
        ScrollView sv = new ScrollView(this);
        sv.setBackgroundColor(BG);
        sv.setFillViewport(true);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        int pad = dp(20);
        root.setPadding(pad, dp(28), pad, pad);
        sv.addView(root);

        TextView title = text("GPS Android", 30, TEXT, true);
        root.addView(title);
        TextView sub = text("Tu ubicación en la pantalla del carro, por Wi-Fi. No usa Bluetooth ni internet.", 15, MUTED, false);
        sub.setPadding(0, dp(2), 0, dp(14));
        root.addView(sub);

        // estado
        LinearLayout st = card(root);
        LinearLayout top = new LinearLayout(this);
        top.setGravity(Gravity.CENTER_VERTICAL);
        dot = new View(this);
        top.addView(dot, new LinearLayout.LayoutParams(dp(14), dp(14)));
        stTitle = text("", 19, TEXT, true);
        stTitle.setPadding(dp(12), 0, 0, 0);
        top.addView(stTitle, new LinearLayout.LayoutParams(0, -2, 1f));
        st.addView(top);
        stDetail = text("", 14, MUTED, false);
        stDetail.setPadding(0, dp(8), 0, 0);
        st.addView(stDetail);
        stExtra = text("", 13, 0xFF9C92B8, false);
        stExtra.setPadding(0, dp(4), 0, 0);
        st.addView(stExtra);

        // botón principal
        goBtn = pill("", PURPLE, 0xFFFFFFFF);
        goBtn.setTextSize(19);
        goBtn.setPadding(0, dp(18), 0, dp(18));
        goBtn.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { toggle(); } });
        LinearLayout.LayoutParams glp = new LinearLayout.LayoutParams(-1, -2);
        glp.topMargin = dp(4);
        glp.bottomMargin = dp(12);
        root.addView(goBtn, glp);

        // ayuda: pasos (solo la primera vez)
        LinearLayout hp = card(root);
        hp.addView(text("Cómo se usa (solo la primera vez)", 16, TEXT, true));
        TextView steps = text("1. Enciende el punto de acceso de este celular: Ajustes → Red → Zona Wi-Fi (o «Punto de acceso»). Déjalo encendido.\n"
                + "2. En la radio, ve a Ajustes → Wi-Fi y conéctate a ese mismo nombre de red, con su clave.\n"
                + "3. Aquí toca «Iniciar envío». La radio se conecta sola y el mapa empieza a seguirte.\n\n"
                + "El GPS no gasta datos ni usa internet: solo viaja de este celular a la radio. Si la radio también usa ese punto "
                + "de acceso para internet (Spotify, Waze), eso sí gasta datos del celular.\n\n"
                + "Si la radio no conecta, revisa que el punto de acceso siga encendido y que la radio esté en esa red.", 14, MUTED, false);
        steps.setPadding(0, dp(6), 0, 0);
        steps.setLineSpacing(dp(3), 1f);
        hp.addView(steps);

        LinearLayout two = new LinearLayout(this);
        TextView net = pill("Ajustes de red", CARD2, TEXT);
        net.setOnClickListener(new View.OnClickListener() { public void onClick(View v) {
            try { startActivity(new Intent(Settings.ACTION_WIRELESS_SETTINGS)); } catch (Throwable ignored) { } } });
        LinearLayout.LayoutParams nlp = new LinearLayout.LayoutParams(-1, -2);
        nlp.topMargin = dp(12);
        two.addView(net, new LinearLayout.LayoutParams(-1, -2));
        root.addView(two, nlp);

        setContentView(sv);
    }

    @Override protected void onResume() { super.onResume(); refresh(); h.post(tick); }
    @Override protected void onPause() { super.onPause(); h.removeCallbacks(tick); }

    private void refresh() {
        String t, d = GpsService.detail, x = "";
        int c;
        if (!GpsService.running) {
            c = 0xFF6B6385;
            t = GpsService.state.startsWith("Android no") ? GpsService.state : "Detenido";
            d = "Enciende el punto de acceso de este celular y toca «Iniciar envío».";
        } else if (GpsService.connected) {
            c = GpsService.state.contains("buscando") || GpsService.state.contains("aproximada") ? AMBER : GREEN;
            t = GpsService.state;
            long s = (SystemClock.elapsedRealtime() - GpsService.connectedSince) / 1000;
            x = GpsService.sent + " ubicaciones enviadas · la radio conectada hace " + (s < 120 ? s + " s" : (s / 60) + " min");
        } else {
            c = GpsService.state.startsWith("No se pudo") ? RED : AMBER;
            t = GpsService.state;
        }
        GradientDrawable g = new GradientDrawable();
        g.setShape(GradientDrawable.OVAL);
        g.setColor(c);
        dot.setBackground(g);
        stTitle.setText(t);
        stDetail.setText(d == null ? "" : d);
        stDetail.setVisibility(d == null || d.length() == 0 ? View.GONE : View.VISIBLE);
        stExtra.setText(x);
        stExtra.setVisibility(x.length() == 0 ? View.GONE : View.VISIBLE);
        goBtn.setText(GpsService.running ? "Detener envío" : "Iniciar envío");
        goBtn.setBackground(round(GpsService.running ? RED : PURPLE, 16));
    }

    // ── iniciar / detener ──

    private void toggle() {
        if (GpsService.running) {
            stopService(new Intent(this, GpsService.class));
            refresh();
            return;
        }
        if (!permissionsOk()) { pendingStart = true; return; }
        pendingStart = false;
        try {
            Intent s = new Intent(this, GpsService.class);
            if (Build.VERSION.SDK_INT >= 26) startForegroundService(s); else startService(s);
        } catch (Throwable e) {
            toast("Android no dejó empezar: " + e.getClass().getSimpleName());
        }
        h.postDelayed(new Runnable() { public void run() { refresh(); } }, 500);
    }

    /** Pide los permisos que faltan. Devuelve true si ya están todos. */
    private boolean permissionsOk() {
        if (Build.VERSION.SDK_INT < 23) return true;
        List<String> need = new ArrayList<String>();
        if (checkSelfPermission("android.permission.ACCESS_FINE_LOCATION") != PackageManager.PERMISSION_GRANTED)
            need.add("android.permission.ACCESS_FINE_LOCATION");
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission("android.permission.POST_NOTIFICATIONS") != PackageManager.PERMISSION_GRANTED)
            need.add("android.permission.POST_NOTIFICATIONS");
        if (need.isEmpty()) return true;
        requestPermissions(need.toArray(new String[0]), 7);
        return false;
    }

    @Override public void onRequestPermissionsResult(int req, String[] perms, int[] res) {
        refresh();
        if (req != 7) return;
        boolean ok = true;
        for (int i = 0; i < perms.length; i++)
            if (res[i] != PackageManager.PERMISSION_GRANTED && !perms[i].endsWith("POST_NOTIFICATIONS")) ok = false;
        if (!ok) { toast("Sin el permiso de ubicación no se puede enviar el GPS"); pendingStart = false; return; }
        if (pendingStart) toggle();
    }



    // ── vista ──

    private LinearLayout card(LinearLayout root) {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setBackground(round(CARD, 18));
        c.setPadding(dp(18), dp(16), dp(18), dp(16));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.bottomMargin = dp(12);
        root.addView(c, lp);
        return c;
    }

    private GradientDrawable round(int color, int r) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(dp(r));
        return g;
    }

    private TextView pill(String t, int bg, int fg) {
        TextView v = text(t, 15, fg, true);
        v.setGravity(Gravity.CENTER);
        v.setBackground(round(bg, 14));
        v.setPadding(dp(18), dp(12), dp(18), dp(12));
        return v;
    }

    private void toast(String m) { Toast.makeText(this, m, Toast.LENGTH_LONG).show(); }

    private TextView text(String t, float sp, int color, boolean bold) {
        TextView v = new TextView(this);
        v.setText(t);
        v.setTextSize(sp);
        v.setTextColor(color);
        if (bold) v.setTypeface(Typeface.DEFAULT_BOLD);
        return v;
    }

    private int dp(int v) { return (int) (v * getResources().getDisplayMetrics().density + 0.5f); }
}
