package ec.mao.maozapk;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Shader;
import android.view.View;

/** Gráficos pequeños de las tarjetas: línea de velocidad y anillo de satélites. */
final class Charts {
    private Charts() {}

    /** Línea de la velocidad de los últimos 60 segundos. */
    static final class Spark extends View {
        private final float[] v = new float[60];
        private int n;
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path path = new Path();

        Spark(Context c) { super(c); }

        void add(float kmh) {
            System.arraycopy(v, 1, v, 0, v.length - 1);
            v[v.length - 1] = kmh;
            n = Math.min(v.length, n + 1);
            invalidate();
        }

        @Override
        protected void onDraw(Canvas c) {
            int w = getWidth(), h = getHeight();
            if (w == 0) return;
            float max = 40f;
            for (float f : v) max = Math.max(max, f);
            path.reset();
            for (int i = 0; i < v.length; i++) {
                float x = w * i / (float) (v.length - 1);
                float y = h - 4 - (h - 8) * (v[i] / max);
                if (i == 0) path.moveTo(x, y); else path.lineTo(x, y);
            }
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(U.px(2.5f));
            p.setStrokeCap(Paint.Cap.ROUND);
            p.setStrokeJoin(Paint.Join.ROUND);
            p.setShader(new LinearGradient(0, 0, w, 0, 0x332F6FED, 0xFF2F6FED, Shader.TileMode.CLAMP));
            c.drawPath(path, p);
            p.setShader(null);
            p.setStyle(Paint.Style.FILL);
            p.setColor(U.ACCENT);
            float y = h - 4 - (h - 8) * (v[v.length - 1] / max);
            c.drawCircle(w - U.px(3), y, U.px(4), p);
        }
    }

    /** Anillo de 0 a 1 con un texto al centro. */
    static final class Ring extends View {
        private float value;
        private String label = "";
        private int color = U.GREEN;
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF r = new RectF();

        Ring(Context c) { super(c); }

        void set(float v, String text, int col) {
            value = Math.max(0f, Math.min(1f, v));
            label = text;
            color = col;
            invalidate();
        }

        @Override
        protected void onDraw(Canvas c) {
            float s = Math.min(getWidth(), getHeight()), sw = U.px(6);
            r.set((getWidth() - s) / 2f + sw, (getHeight() - s) / 2f + sw, (getWidth() + s) / 2f - sw, (getHeight() + s) / 2f - sw);
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(sw);
            p.setStrokeCap(Paint.Cap.ROUND);
            p.setColor(0x33FFFFFF | 0x1A000000);
            p.setColor(0x4DB5C7DE);
            c.drawArc(r, 0, 360, false, p);
            p.setColor(color);
            c.drawArc(r, -90, 360 * value, false, p);
            p.setStyle(Paint.Style.FILL);
            p.setColor(U.INK);
            p.setTextAlign(Paint.Align.CENTER);
            p.setTextSize(U.px(17));
            p.setFakeBoldText(true);
            c.drawText(label, r.centerX(), r.centerY() + U.px(6), p);
        }
    }
}
