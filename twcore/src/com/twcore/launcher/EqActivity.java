package com.twcore.launcher;

import android.app.Activity;
import android.media.audiofx.BassBoost;
import android.media.audiofx.Equalizer;
import android.media.audiofx.Virtualizer;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.Spinner;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Ecualizador integrado (API AudioFx de Android, sesión global 0).
 * En algunas pantallas chinas el DSP de fábrica tiene prioridad; si no se
 * nota el cambio, se avisa al usuario para que use el DSP del sistema.
 */
public class EqActivity extends Activity {

    private Equalizer eq;
    private BassBoost bass;
    private Virtualizer virt;
    private android.content.SharedPreferences prefs;
    private short bands, minL, maxL;
    private TextView status;
    private final List<SeekBar> sliders = new ArrayList<SeekBar>();
    private Spinner presets;
    private boolean applyingPreset;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        prefs = getSharedPreferences("tw", MODE_PRIVATE);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Ui.BG);
        int p = Ui.dp(this, 16);
        root.setPadding(p, p, p, p);
        setContentView(root);

        // encabezado
        LinearLayout head = new LinearLayout(this);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        root.addView(head);
        TextView title = Ui.text(this, "Ecualizador", 22, Ui.FG);
        title.setTypeface(Ui.MONO_B);
        head.addView(title, Ui.weight(1, true));
        TextView close = Ui.text(this, "[ x ]", 16, Ui.FG);
        close.setPadding(Ui.dp(this, 16), Ui.dp(this, 8), Ui.dp(this, 16), Ui.dp(this, 8));
        close.setBackgroundResource(R.drawable.tile_bg);
        close.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { finish(); }
        });
        head.addView(close);

        status = Ui.text(this, "", 12.5f, Ui.DIM);
        status.setPadding(0, Ui.dp(this, 6), 0, Ui.dp(this, 12));
        root.addView(status);

        try {
            eq = new Equalizer(0, 0);
            eq.setEnabled(true);
            try { bass = new BassBoost(0, 0); bass.setEnabled(true); } catch (Throwable t) { bass = null; }
            try { virt = new Virtualizer(0, 0); virt.setEnabled(true); } catch (Throwable t) { virt = null; }
        } catch (Throwable t) {
            status.setTextColor(Ui.WARN);
            status.setText("Este equipo no permite ecualizador global.\nUsa el DSP del sistema para el sonido.");
            TextView dsp = bigButton("Abrir DSP del sistema");
            dsp.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) { openDsp(); }
            });
            root.addView(dsp);
            return;
        }

        bands = eq.getNumberOfBands();
        short[] range = eq.getBandLevelRange();
        minL = range[0];
        maxL = range[1];
        status.setText("Afecta a Spotify, YouTube, radio y más. Si no se nota, tu pantalla usa su propio DSP.");

        // presets
        List<String> names = new ArrayList<String>();
        names.add("Personalizado");
        for (short i = 0; i < eq.getNumberOfPresets(); i++) names.add(eq.getPresetName(i));
        presets = new Spinner(this);
        ArrayAdapter<String> ad = new ArrayAdapter<String>(this, android.R.layout.simple_spinner_dropdown_item, names) {
            @Override public View getView(int pos, View cv, android.view.ViewGroup parent) {
                TextView t = (TextView) super.getView(pos, cv, parent);
                t.setTextColor(Ui.FG); t.setTypeface(Ui.MONO); return t;
            }
            @Override public View getDropDownView(int pos, View cv, android.view.ViewGroup parent) {
                TextView t = (TextView) super.getDropDownView(pos, cv, parent);
                t.setTextColor(Ui.FG); t.setBackgroundColor(Ui.PANEL); t.setTypeface(Ui.MONO); return t;
            }
        };
        presets.setAdapter(ad);
        presets.setBackgroundResource(R.drawable.tile_bg);
        LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, Ui.dp(this, 52));
        plp.topMargin = Ui.dp(this, 4);
        root.addView(presets, plp);
        presets.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override public void onItemSelected(AdapterView<?> parent, View v, int pos, long id) {
                if (applyingPreset) return;
                if (pos == 0) return;
                try {
                    eq.usePreset((short) (pos - 1));
                    for (short i = 0; i < bands; i++) sliders.get(i).setProgress(eq.getBandLevel(i) - minL);
                    save();
                } catch (Exception ignored) {}
            }
            @Override public void onNothingSelected(AdapterView<?> parent) {}
        });

        root.addView(Ui.spacer(this, 8));

        // bandas
        for (short i = 0; i < bands; i++) {
            final short band = i;
            int freq = eq.getCenterFreq(i) / 1000;
            String fl = freq >= 1000 ? (freq / 1000) + "k" : String.valueOf(freq);

            LinearLayout rowBox = new LinearLayout(this);
            rowBox.setOrientation(LinearLayout.VERTICAL);
            LinearLayout.LayoutParams rb = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1);
            root.addView(rowBox, rb);

            TextView lbl = Ui.text(this, fl + " Hz", 13, Ui.ACC);
            rowBox.addView(lbl);

            SeekBar sb = new SeekBar(this);
            sb.setMax(maxL - minL);
            sb.setProgress(eq.getBandLevel(i) - minL);
            sb.getProgressDrawable().setColorFilter(Ui.ACC, android.graphics.PorterDuff.Mode.SRC_IN);
            tintThumb(sb);
            sb.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
                @Override public void onProgressChanged(SeekBar s, int prog, boolean user) {
                    if (!user) return;
                    try { eq.setBandLevel(band, (short) (prog + minL)); } catch (Exception ignored) {}
                    markCustom();
                }
                @Override public void onStartTrackingTouch(SeekBar s) {}
                @Override public void onStopTrackingTouch(SeekBar s) { save(); }
            });
            LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, Ui.dp(this, 36));
            rowBox.addView(sb, slp);
            sliders.add(sb);
        }

        // graves
        if (bass != null) root.addView(extraRow("Refuerzo de graves", new OnStrength() {
            @Override public void set(int v) { try { bass.setStrength((short) v); } catch (Exception ignored) {} }
            @Override public int get() { try { return bass.getRoundedStrength(); } catch (Exception e) { return 0; } }
        }, "bass"));
        // sonido envolvente
        if (virt != null) root.addView(extraRow("Sonido envolvente", new OnStrength() {
            @Override public void set(int v) { try { virt.setStrength((short) v); } catch (Exception ignored) {} }
            @Override public int get() { try { return virt.getRoundedStrength(); } catch (Exception e) { return 0; } }
        }, "virt"));

        // plano + DSP
        LinearLayout actions = new LinearLayout(this);
        actions.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams alp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, Ui.dp(this, 52));
        alp.topMargin = Ui.dp(this, 10);
        root.addView(actions, alp);
        TextView flat = bigButton("Plano (0 dB)");
        flat.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                short mid = (short) ((minL + maxL) / 2);
                for (short i = 0; i < bands; i++) {
                    try { eq.setBandLevel(i, mid); } catch (Exception ignored) {}
                    sliders.get(i).setProgress(mid - minL);
                }
                markCustom(); save();
            }
        });
        actions.addView(flat, Ui.weight(1, true));
        TextView dsp = bigButton("DSP del sistema");
        dsp.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { openDsp(); }
        });
        LinearLayout.LayoutParams dlp = Ui.weight(1, true);
        dlp.leftMargin = Ui.dp(this, 8);
        actions.addView(dsp, dlp);

        restore();
    }

    private interface OnStrength { void set(int v); int get(); }

    private View extraRow(String name, final OnStrength h, final String key) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(0, Ui.dp(this, 6), 0, 0);
        box.addView(Ui.text(this, name, 13, Ui.DIM));
        SeekBar sb = new SeekBar(this);
        sb.setMax(1000);
        sb.setProgress(prefs.getInt("eq_" + key, 0));
        sb.getProgressDrawable().setColorFilter(Ui.ACC, android.graphics.PorterDuff.Mode.SRC_IN);
        sb.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar s, int prog, boolean user) { if (user) h.set(prog); }
            @Override public void onStartTrackingTouch(SeekBar s) {}
            @Override public void onStopTrackingTouch(SeekBar s) { prefs.edit().putInt("eq_" + key, s.getProgress()).apply(); }
        });
        box.addView(sb, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, Ui.dp(this, 36)));
        h.set(sb.getProgress());
        return box;
    }

    private void tintThumb(SeekBar sb) {
        try { sb.getThumb().setColorFilter(Ui.ACC, android.graphics.PorterDuff.Mode.SRC_IN); } catch (Throwable ignored) {}
    }

    private void markCustom() {
        if (presets != null) { applyingPreset = true; presets.setSelection(0); applyingPreset = false; }
    }

    private TextView bigButton(String s) {
        TextView t = Ui.text(this, s, 15, Ui.ACC);
        t.setGravity(Gravity.CENTER);
        t.setBackgroundResource(R.drawable.tile_bg);
        t.setLayoutParams(new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, Ui.dp(this, 52)));
        return t;
    }

    private void openDsp() {
        String[] pk = {"com.syu.dsp", "com.android.dsp", "com.sunwavetech.dsp"};
        for (String p : pk) {
            try {
                android.content.Intent i = getPackageManager().getLaunchIntentForPackage(p);
                if (i != null) { i.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK); startActivity(i); return; }
            } catch (Exception ignored) {}
        }
        Apps.App a = Apps.auto(this, "dsp");
        if (a == null) for (Apps.App x : Apps.load(this)) if (x.norm.contains("dsp")) { a = x; break; }
        if (a != null) Apps.launch(this, a);
        else if (status != null) status.setText("No encontré una app de DSP en el sistema.");
    }

    private void save() {
        if (eq == null) return;
        StringBuilder sb = new StringBuilder();
        for (short i = 0; i < bands; i++) {
            try { sb.append((int) eq.getBandLevel(i)); } catch (Exception e) { sb.append(0); }
            if (i < bands - 1) sb.append(',');
        }
        prefs.edit().putString("eq_bands", sb.toString()).apply();
    }

    private void restore() {
        String s = prefs.getString("eq_bands", null);
        if (s == null) return;
        String[] parts = s.split(",");
        for (short i = 0; i < bands && i < parts.length; i++) {
            try {
                short lvl = (short) Integer.parseInt(parts[i].trim());
                eq.setBandLevel(i, lvl);
                sliders.get(i).setProgress(lvl - minL);
            } catch (Exception ignored) {}
        }
    }

    @Override protected void onDestroy() {
        super.onDestroy();
        // no se liberan los efectos: así el ecualizador sigue aplicándose a la música
    }

    @Override public void finish() {
        super.finish();
        overridePendingTransition(0, 0);
    }
}
