package com.twcore.launcher;

import android.content.Context;
import android.graphics.Typeface;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

/** Ayudantes de interfaz: colores y vistas sin animaciones. */
final class Ui {
    static final int BG = 0xFF0D0F12;
    static final int PANEL = 0xFF14171C;
    static final int LINE = 0xFF262B33;
    static final int FG = 0xFFE6E6E6;
    static final int DIM = 0xFF7D8590;
    static final int ACC = 0xFF1793D1;
    static final int OK = 0xFF3FB950;
    static final int WARN = 0xFFD29922;

    static final Typeface MONO = Typeface.MONOSPACE;
    static final Typeface MONO_B = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD);

    private Ui() {}

    static int dp(Context c, float v) {
        return (int) TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, c.getResources().getDisplayMetrics());
    }

    static TextView text(Context c, CharSequence s, float sp, int color) {
        TextView t = new TextView(c);
        t.setText(s);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        t.setTextColor(color);
        t.setTypeface(MONO);
        t.setIncludeFontPadding(false);
        return t;
    }

    static TextView oneLine(TextView t) {
        t.setSingleLine(true);
        t.setEllipsize(TextUtils.TruncateAt.END);
        return t;
    }

    static LinearLayout.LayoutParams weight(float w, boolean horizontal) {
        return horizontal
                ? new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, w)
                : new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, w);
    }

    /** Fila de lista: icono + nombre (para el selector de apps). */
    static LinearLayout row(Context c) {
        LinearLayout r = new LinearLayout(c);
        r.setOrientation(LinearLayout.HORIZONTAL);
        r.setGravity(Gravity.CENTER_VERTICAL);
        int p = dp(c, 10);
        r.setPadding(dp(c, 16), p, dp(c, 16), p);
        ImageView iv = new ImageView(c);
        iv.setId(android.R.id.icon);
        r.addView(iv, new LinearLayout.LayoutParams(dp(c, 36), dp(c, 36)));
        TextView t = oneLine(text(c, "", 16, FG));
        t.setId(android.R.id.text1);
        t.setPadding(dp(c, 14), 0, 0, 0);
        r.addView(t, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1));
        return r;
    }

    static View spacer(Context c, int dpH) {
        View v = new View(c);
        v.setLayoutParams(new LinearLayout.LayoutParams(1, dp(c, dpH)));
        return v;
    }
}
