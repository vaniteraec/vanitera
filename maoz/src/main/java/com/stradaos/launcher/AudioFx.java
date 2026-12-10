package com.stradaos.launcher;

import android.app.AlertDialog;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.media.audiofx.Equalizer;
import android.media.audiofx.LoudnessEnhancer;
import android.os.Build;
import android.view.Gravity;
import android.view.View;
import android.widget.CompoundButton;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.Switch;
import android.widget.TextView;

/**
 * MAOZ: ecualizador sencillo para toda la pantalla (sesión de audio 0 = la salida general).
 * Tres perillas que cualquiera entiende (bajo, voz, instrumentos), estilos listos por género,
 * «Volumen extra» y «Proteger parlantes» (quita el retumbe muy grave que hace vibrar las puertas).
 * Usa los efectos de Android (no consume RAM aparte ni datos).
 */
final class AudioFx {
    private AudioFx() { }

    static final String P_ON = "fx_on", P_STYLE = "fx_style", P_BASS = "fx_bass", P_VOICE = "fx_voice", P_TREBLE = "fx_treble",
        P_LOUD = "fx_loud", P_PROTECT = "fx_protect";
    /** Cada paso de una perilla = 1,2 dB; de −5 a +5 pasos (±6 dB: suficiente y seguro para parlantes de fábrica). */
    static final int STEPS = 5;
    static final float DB_PER_STEP = 1.2f;

    /** Estilos: nombre, bajo, voz, instrumentos (en pasos). */
    static final Object[][] STYLES = {
        {"Normal", 0, 0, 0},
        {"Reggaetón", 4, 1, 2},
        {"Trap", 5, 0, 3},
        {"Pop", 2, 2, 3},
        {"Bachata", 1, 3, 2},
        {"Voz clara", -2, 4, 1},
    };

    private static Equalizer eq;
    private static LoudnessEnhancer loud;
    static String lastError;

    static void apply(Context c) {
        SharedPreferences p = c.getSharedPreferences("launcher", 0);
        boolean on = p.getBoolean(P_ON, true);
        try {
            if (eq == null) eq = new Equalizer(0, 0);
            short[] range = eq.getBandLevelRange();
            int bass = p.getInt(P_BASS, 0), voice = p.getInt(P_VOICE, 0), treble = p.getInt(P_TREBLE, 0);
            boolean protect = p.getBoolean(P_PROTECT, true);
            for (short b = 0; b < eq.getNumberOfBands(); b++) {
                float hz = eq.getCenterFreq(b) / 1000f;
                float db = gainFor(hz, bass, voice, treble, protect);
                int mb = Math.round(db * 100);
                mb = Math.max(range[0], Math.min(range[1], mb));
                eq.setBandLevel(b, (short) mb);
            }
            eq.setEnabled(on);
            lastError = null;
        } catch (Throwable e) {
            lastError = e.getClass().getSimpleName();
            if (e.getStackTrace().length > 0) android.util.Log.w("MAOZ", "ecualizador: " + e + " @ " + e.getStackTrace()[0]);
            release();
        }
        if (Build.VERSION.SDK_INT >= 19) {
            try {
                int g = on ? p.getInt(P_LOUD, 0) : 0;     // 0..8 pasos de 1 dB
                if (g > 0) {
                    if (loud == null) loud = new LoudnessEnhancer(0);
                    loud.setTargetGain(g * 100);
                    loud.setEnabled(true);
                } else if (loud != null) { loud.setEnabled(false); loud.release(); loud = null; }
            } catch (Throwable e) {
                if (loud != null) try { loud.release(); } catch (Throwable ignored) { }
                loud = null;
            }
        }
    }

    /** Ganancia en dB de una banda según su frecuencia: cada perilla pesa más en su zona y se mezcla suave en los bordes. */
    static float gainFor(float hz, int bass, int voice, int treble, boolean protect) {
        float wb, wv, wt;
        if (hz < 150) { wb = 1f; wv = 0f; wt = 0f; }
        else if (hz < 400) { wb = 0.6f; wv = 0.25f; wt = 0f; }
        else if (hz < 1200) { wb = 0.1f; wv = 0.8f; wt = 0f; }
        else if (hz < 5000) { wb = 0f; wv = 1f; wt = 0.3f; }
        else { wb = 0f; wv = 0.15f; wt = 1f; }
        float db = (bass * wb + voice * wv + treble * wt) * DB_PER_STEP;
        if (protect && hz < 90) db = Math.min(db, 0) - 4f;          // el grave más profundo es el que hace vibrar las puertas
        else if (protect && hz < 150 && db > 3f) db = 3f;
        return db;
    }

    static void release() {
        try { if (eq != null) eq.release(); } catch (Throwable ignored) { }
        eq = null;
    }

    static String styleName(SharedPreferences p) { return p.getString(P_STYLE, "Normal"); }

    /** Desde la voz: pone un estilo por nombre. Devuelve el nombre puesto o null. */
    static String setStyle(Context c, String name) {
        String n = TextNorm.norm(name);
        for (Object[] s : STYLES) {
            if (TextNorm.norm((String) s[0]).startsWith(n) || n.startsWith(TextNorm.norm((String) s[0]))) {
                c.getSharedPreferences("launcher", 0).edit().putString(P_STYLE, (String) s[0]).putInt(P_BASS, (Integer) s[1])
                    .putInt(P_VOICE, (Integer) s[2]).putInt(P_TREBLE, (Integer) s[3]).putBoolean(P_ON, true).apply();
                apply(c);
                return (String) s[0];
            }
        }
        return null;
    }

    /** Desde la voz: mueve una perilla (bass/voice/treble) unos pasos. Devuelve el valor nuevo. */
    static int nudge(Context c, String key, int delta) {
        SharedPreferences p = c.getSharedPreferences("launcher", 0);
        int v = Math.max(-STEPS, Math.min(STEPS, p.getInt(key, 0) + delta));
        p.edit().putInt(key, v).putString(P_STYLE, "Personal").putBoolean(P_ON, true).apply();
        apply(c);
        return v;
    }

    // ───────────────────────── panel «Sonido» ─────────────────────────

    private static SeekBar sBass, sVoice, sTreble;
    private static TextView vBass, vVoice, vTreble;
    private static LinearLayout chips;
    private static boolean syncing;

    static void open(final Main a) {
        final SharedPreferences p = a.getSharedPreferences("launcher", 0);
        final float s = a.getResources().getDisplayMetrics().density;
        ScrollView sv = new ScrollView(a);
        LinearLayout box = new LinearLayout(a);
        box.setOrientation(LinearLayout.VERTICAL);
        int pad = (int) (20 * s);
        box.setPadding(pad, (int) (8 * s), pad, pad);
        sv.addView(box);

        LinearLayout head = new LinearLayout(a);
        head.setGravity(Gravity.CENTER_VERTICAL);
        TextView ht = text(a, "Ecualizador", 17, Main.TEXT, true);
        head.addView(ht, new LinearLayout.LayoutParams(0, -2, 1));
        final Switch on = new Switch(a);
        on.setChecked(p.getBoolean(P_ON, true));
        on.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            public void onCheckedChanged(CompoundButton b, boolean v) { p.edit().putBoolean(P_ON, v).apply(); apply(a); }
        });
        head.addView(on);
        box.addView(head);

        box.addView(text(a, "Estilo", 14, Main.MUTED, false), lp(s, 14));
        HorizontalScrollView hs = new HorizontalScrollView(a);
        hs.setHorizontalScrollBarEnabled(false);
        chips = new LinearLayout(a);
        hs.addView(chips);
        for (final Object[] st : STYLES) {
            TextView c = text(a, (String) st[0], 16, Main.TEXT, true);
            c.setPadding((int) (18 * s), (int) (10 * s), (int) (18 * s), (int) (10 * s));
            c.setTag(st[0]);
            c.setOnClickListener(new View.OnClickListener() { public void onClick(View v) {
                p.edit().putString(P_STYLE, (String) st[0]).putInt(P_BASS, (Integer) st[1]).putInt(P_VOICE, (Integer) st[2])
                    .putInt(P_TREBLE, (Integer) st[3]).putBoolean(P_ON, true).apply();
                on.setChecked(true);
                apply(a);
                sync(p, s);
            } });
            LinearLayout.LayoutParams l = new LinearLayout.LayoutParams(-2, -2);
            l.rightMargin = (int) (8 * s);
            chips.addView(c, l);
        }
        box.addView(hs, lp(s, 6));

        sBass = new SeekBar(a); vBass = new TextView(a);
        sVoice = new SeekBar(a); vVoice = new TextView(a);
        sTreble = new SeekBar(a); vTreble = new TextView(a);
        knob(a, p, box, s, "Bajo", "El golpe del reggaetón y el trap", P_BASS, sBass, vBass);
        knob(a, p, box, s, "Voz", "Que el cantante se escuche más claro", P_VOICE, sVoice, vVoice);
        knob(a, p, box, s, "Instrumentos", "Brillo: guitarras, platillos y detalles", P_TREBLE, sTreble, vTreble);

        // volumen extra
        final TextView vl = new TextView(a);
        final SeekBar sl = new SeekBar(a);
        sl.setMax(8);
        sl.setProgress(p.getInt(P_LOUD, 0));
        row(a, box, s, "Volumen extra", "Sube el máximo. Si un parlante suena raro, bájalo.", sl, vl);
        vl.setText(loudText(sl.getProgress()));
        sl.setOnSeekBarChangeListener(new Seek() { public void onProgressChanged(SeekBar b, int v, boolean u) {
            vl.setText(loudText(v));
            if (u) { p.edit().putInt(P_LOUD, v).apply(); apply(a); }
        } });

        // proteger parlantes
        LinearLayout pr = new LinearLayout(a);
        pr.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout pt = new LinearLayout(a);
        pt.setOrientation(LinearLayout.VERTICAL);
        pt.addView(text(a, "Proteger parlantes", 16, Main.TEXT, true));
        pt.addView(text(a, "Quita el retumbe muy grave que hace vibrar las puertas", 13, Main.MUTED, false));
        pr.addView(pt, new LinearLayout.LayoutParams(0, -2, 1));
        Switch ps = new Switch(a);
        ps.setChecked(p.getBoolean(P_PROTECT, true));
        ps.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            public void onCheckedChanged(CompoundButton b, boolean v) { p.edit().putBoolean(P_PROTECT, v).apply(); apply(a); }
        });
        pr.addView(ps);
        box.addView(pr, lp(s, 18));

        apply(a);
        if (lastError != null) {
            box.addView(text(a, "Esta pantalla no deja ecualizar desde las apps (" + lastError + "). Usa el ecualizador de fábrica en los ajustes del carro.",
                13, Main.RED, false), lp(s, 14));
        }
        sync(p, s);
        AlertDialog d = new TB(a, Main.dlg()).setTitle("Sonido").setView(sv).setPositiveButton("Listo", null).create();
        d.setOnDismissListener(new android.content.DialogInterface.OnDismissListener() {
            public void onDismiss(android.content.DialogInterface di) { chips = null; sBass = sVoice = sTreble = null; }
        });
        d.show();
    }

    private static String loudText(int v) { return v == 0 ? "Apagado" : "+" + v; }

    private static void knob(final Main a, final SharedPreferences p, LinearLayout box, float s, String name, String hint,
                             final String key, final SeekBar sb, final TextView val) {
        sb.setMax(STEPS * 2);
        row(a, box, s, name, hint, sb, val);
        sb.setOnSeekBarChangeListener(new Seek() { public void onProgressChanged(SeekBar b, int v, boolean u) {
            val.setText(stepText(v - STEPS));
            if (!u || syncing) return;
            p.edit().putInt(key, v - STEPS).putString(P_STYLE, "Personal").putBoolean(P_ON, true).apply();
            apply(a);
            markChips(p, a.getResources().getDisplayMetrics().density);
        } });
    }

    private static void row(Context a, LinearLayout box, float s, String name, String hint, SeekBar sb, TextView val) {
        LinearLayout t = new LinearLayout(a);
        t.setGravity(Gravity.BOTTOM);
        LinearLayout col = new LinearLayout(a);
        col.setOrientation(LinearLayout.VERTICAL);
        col.addView(text(a, name, 16, Main.TEXT, true));
        col.addView(text(a, hint, 13, Main.MUTED, false));
        t.addView(col, new LinearLayout.LayoutParams(0, -2, 1));
        val.setTextSize(15);
        val.setTextColor(Main.SOFT);
        val.setTypeface(Typeface.DEFAULT_BOLD);
        t.addView(val);
        box.addView(t, lp(s, 18));
        if (Build.VERSION.SDK_INT >= 21) {
            ColorStateList c = ColorStateList.valueOf(Maoz.PURPLE);
            sb.setProgressTintList(c);
            sb.setThumbTintList(c);
        }
        sb.setPadding((int) (8 * s), (int) (10 * s), (int) (8 * s), (int) (10 * s));
        box.addView(sb, new LinearLayout.LayoutParams(-1, -2));
    }

    private static String stepText(int v) { return v == 0 ? "Normal" : v > 0 ? "+" + v : String.valueOf(v); }

    private static void sync(SharedPreferences p, float s) {
        syncing = true;
        if (sBass != null) { sBass.setProgress(p.getInt(P_BASS, 0) + STEPS); vBass.setText(stepText(p.getInt(P_BASS, 0))); }
        if (sVoice != null) { sVoice.setProgress(p.getInt(P_VOICE, 0) + STEPS); vVoice.setText(stepText(p.getInt(P_VOICE, 0))); }
        if (sTreble != null) { sTreble.setProgress(p.getInt(P_TREBLE, 0) + STEPS); vTreble.setText(stepText(p.getInt(P_TREBLE, 0))); }
        syncing = false;
        markChips(p, s);
    }

    private static void markChips(SharedPreferences p, float s) {
        if (chips == null) return;
        String cur = styleName(p);
        for (int i = 0; i < chips.getChildCount(); i++) {
            TextView c = (TextView) chips.getChildAt(i);
            boolean sel = cur.equals(c.getTag());
            GradientDrawable g = new GradientDrawable();
            g.setCornerRadius(22 * s);
            g.setColor(sel ? Maoz.PURPLE : (Main.LIGHT ? 0x14000000 : 0x1FFFFFFF));
            c.setBackground(g);
            c.setTextColor(sel ? 0xFFFFFFFF : Main.TEXT);
        }
    }

    private static TextView text(Context a, String t, int sp, int color, boolean bold) {
        TextView v = new TextView(a);
        v.setText(t);
        v.setTextSize(sp);
        v.setTextColor(color);
        if (bold) v.setTypeface(Typeface.DEFAULT_BOLD);
        return v;
    }

    private static LinearLayout.LayoutParams lp(float s, int topDp) {
        LinearLayout.LayoutParams l = new LinearLayout.LayoutParams(-1, -2);
        l.topMargin = (int) (topDp * s);
        return l;
    }

    private abstract static class Seek implements SeekBar.OnSeekBarChangeListener {
        public void onStartTrackingTouch(SeekBar b) { }
        public void onStopTrackingTouch(SeekBar b) { }
    }
}
