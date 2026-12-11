package ec.mao.maozapk;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.util.TypedValue;
import android.view.Gravity;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

/** Medidas y estilo. Todo se dibuja sobre una pantalla de referencia de 1280x720. */
final class U {
    private U() {}

    static float u = 1f;

    static final int BG_TOP = 0xFFF4F7FA;
    static final int BG_BOTTOM = 0xFFE6EBF1;
    static final int CARD = 0xFFFFFFFF;
    static final int INK = 0xFF17202B;
    static final int INK2 = 0xFF6B7785;
    static final int LINE = 0xFFDDE3EA;
    static final int CHIP = 0xFFE9EDF2;
    static final int ACCENT = 0xFF2F6FED;
    static final int GREEN = 0xFF1E7B53;
    static final int ORANGE = 0xFFD9822B;

    static int px(float v) { return Math.round(v * u); }

    static GradientDrawable round(int color, float r) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(px(r));
        return g;
    }

    /** Tarjeta "liquid glass": blanco translúcido con brillo arriba y borde blanco. */
    static GradientDrawable glass(float r) {
        GradientDrawable g = new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                new int[]{0xC8FFFFFF, 0x8CFFFFFF, 0x73F4F8FF});
        g.setCornerRadius(px(r));
        g.setStroke(Math.max(1, px(1.3f)), 0xE6FFFFFF);
        return g;
    }

    /** Vidrio más opaco, para textos sobre el mapa. */
    static GradientDrawable glassStrong(float r) {
        GradientDrawable g = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{0xF2FFFFFF, 0xDDF7FAFF});
        g.setCornerRadius(px(r));
        g.setStroke(Math.max(1, px(1.2f)), 0xFFFFFFFF);
        return g;
    }

    static GradientDrawable roundStroke(int color, float r, int strokeColor) {
        GradientDrawable g = round(color, r);
        g.setStroke(Math.max(1, px(1.2f)), strokeColor);
        return g;
    }

    static TextView text(Context c, String s, float size, int color, boolean bold) {
        TextView t = new TextView(c);
        t.setText(s);
        t.setTextSize(TypedValue.COMPLEX_UNIT_PX, size * u);
        t.setTextColor(color);
        t.setIncludeFontPadding(false);
        t.setSingleLine(true);
        t.setEllipsize(android.text.TextUtils.TruncateAt.END);
        t.setTypeface(Typeface.create(bold ? "sans-serif-medium" : "sans-serif", Typeface.NORMAL));
        return t;
    }

    static ImageView icon(Context c, int res, float size, int tint) {
        ImageView iv = new ImageView(c);
        iv.setImageResource(res);
        iv.setImageTintList(ColorStateList.valueOf(tint));
        iv.setLayoutParams(new LinearLayout.LayoutParams(px(size), px(size)));
        iv.setScaleType(ImageView.ScaleType.FIT_CENTER);
        return iv;
    }

    /** Botón redondo blanco con un ícono, como los del mapa. */
    static ImageView roundButton(Context c, int res, float size, int tint) {
        ImageView iv = icon(c, res, size, tint);
        int p = px(size * 0.26f);
        iv.setPadding(p, p, p, p);
        iv.setBackground(glassStrong(size / 2f));
        return iv;
    }

    static LinearLayout row(Context c) {
        LinearLayout l = new LinearLayout(c);
        l.setOrientation(LinearLayout.HORIZONTAL);
        l.setGravity(Gravity.CENTER_VERTICAL);
        return l;
    }

    static LinearLayout col(Context c) {
        LinearLayout l = new LinearLayout(c);
        l.setOrientation(LinearLayout.VERTICAL);
        return l;
    }

    static LinearLayout.LayoutParams lp(int w, int h) { return new LinearLayout.LayoutParams(w, h); }

    static LinearLayout.LayoutParams lpw(float weight) {
        return new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, weight);
    }

    static LinearLayout.LayoutParams margins(LinearLayout.LayoutParams p, float l, float t, float r, float b) {
        p.setMargins(px(l), px(t), px(r), px(b));
        return p;
    }
}
