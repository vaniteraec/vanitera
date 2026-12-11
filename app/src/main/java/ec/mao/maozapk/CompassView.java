package ec.mao.maozapk;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.view.View;

/** Brújula de vidrio: la aguja roja siempre apunta al norte del mapa. */
public class CompassView extends View {
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();
    private float bearing;
    private boolean headingUp = true;

    public CompassView(Context c) {
        super(c);
        setBackground(U.glassStrong(24));
    }

    /** Rotación actual del mapa en grados. */
    void setBearing(float b) {
        if (Math.abs(b - bearing) < 0.5f) return;
        bearing = b;
        invalidate();
    }

    void setHeadingUp(boolean h) {
        headingUp = h;
        invalidate();
    }

    @Override
    protected void onDraw(Canvas c) {
        float w = getWidth(), h = getHeight(), cx = w / 2f, cy = h / 2f, r = Math.min(w, h) * 0.32f;
        c.save();
        c.rotate(-bearing, cx, cy);
        p.setStyle(Paint.Style.FILL);
        path.reset();
        path.moveTo(cx, cy - r);
        path.lineTo(cx + r * 0.34f, cy);
        path.lineTo(cx - r * 0.34f, cy);
        path.close();
        p.setColor(Color.parseColor("#E0453A"));
        c.drawPath(path, p);
        path.reset();
        path.moveTo(cx, cy + r);
        path.lineTo(cx + r * 0.34f, cy);
        path.lineTo(cx - r * 0.34f, cy);
        path.close();
        p.setColor(0xFF9AA7B6);
        c.drawPath(path, p);
        p.setColor(Color.WHITE);
        c.drawCircle(cx, cy, r * 0.14f, p);
        p.setColor(U.INK);
        p.setTextAlign(Paint.Align.CENTER);
        p.setTextSize(r * 0.55f);
        p.setFakeBoldText(true);
        c.drawText("N", cx, cy - r - r * 0.12f, p);
        c.restore();
        if (!headingUp) {
            // Punto azul pequeño: modo "norte arriba" fijo.
            p.setColor(U.ACCENT);
            c.drawCircle(w - r * 0.35f, h - r * 0.35f, r * 0.18f, p);
        }
    }
}
