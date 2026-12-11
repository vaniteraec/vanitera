package ec.mao.maozapk;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.os.SystemClock;
import android.view.View;

/**
 * Vista "en marcha": carretera en perspectiva con líneas que avanzan según la
 * velocidad, y el carro visto desde atrás en vidrio azul.
 */
public class DriveView extends View {
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();
    private float speedMs;
    private float offset;
    private long lastFrame;
    private boolean animating;

    public DriveView(Context c) { super(c); }

    void setSpeed(float kmh) {
        speedMs = kmh / 3.6f;
        if (!animating && getVisibility() == VISIBLE) { animating = true; lastFrame = 0; postInvalidateOnAnimation(); }
    }

    void stop() { animating = false; }

    @Override
    protected void onDraw(Canvas c) {
        int w = getWidth(), h = getHeight();
        if (w == 0 || h == 0) return;
        float hy = h * 0.10f, cx = w / 2f;

        long now = SystemClock.uptimeMillis();
        if (lastFrame > 0) offset += speedMs * (now - lastFrame) / 1000f * 0.06f;
        lastFrame = now;
        offset -= (float) Math.floor(offset);

        // Superficie de la carretera.
        path.reset();
        path.moveTo(cx - w * 0.03f, hy);
        path.lineTo(cx + w * 0.03f, hy);
        path.lineTo(w * 1.02f, h);
        path.lineTo(-w * 0.02f, h);
        path.close();
        p.setStyle(Paint.Style.FILL);
        p.setShader(new LinearGradient(0, hy, 0, h, 0x00FFFFFF, 0x99FFFFFF, Shader.TileMode.CLAMP));
        c.drawPath(path, p);

        // Bordes azules que brillan.
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeCap(Paint.Cap.ROUND);
        for (int side = -1; side <= 1; side += 2) {
            float x0 = cx + side * w * 0.03f, x1 = cx + side * w * 0.40f;
            p.setShader(new LinearGradient(0, hy, 0, h, 0x002F6FED, 0xCC2F6FED, Shader.TileMode.CLAMP));
            p.setStrokeWidth(U.px(3));
            c.drawLine(x0, hy, x1, h, p);
            p.setShader(new LinearGradient(0, hy, 0, h, 0x002F6FED, 0x332F6FED, Shader.TileMode.CLAMP));
            p.setStrokeWidth(U.px(14));
            c.drawLine(x0, hy, x1, h, p);
        }
        p.setShader(null);

        // Líneas centrales que vienen hacia el carro.
        p.setStyle(Paint.Style.FILL);
        int n = 7;
        for (int i = 0; i < n; i++) {
            float t = ((i + offset) / n);
            float t2 = t * t;
            float y0 = hy + (h - hy) * t2;
            float t1 = Math.min(1f, t + 0.045f);
            float y1 = hy + (h - hy) * t1 * t1;
            float half = U.px(1) + U.px(5) * t;
            int a = (int) (40 + 160 * t);
            p.setColor((a << 24) | 0x00FFFFFF);
            c.drawRect(cx - half, y0, cx + half, y1, p);
        }

        drawCar(c, w, h);
        if (animating && getVisibility() == VISIBLE && isAttachedToWindow()) postInvalidateOnAnimation();
    }

    private void drawCar(Canvas c, int w, int h) {
        float cw = Math.min(w * 0.42f, h * 0.62f), s = cw / 200f;
        float left = (w - cw) / 2f, top = h * 0.93f - 150 * s;
        c.save();
        c.translate(left, top);
        c.scale(s, s);

        // Sombra.
        p.setStyle(Paint.Style.FILL);
        p.setShader(new RadialGradient(100, 146, 110, 0x55203860, 0x00203860, Shader.TileMode.CLAMP));
        c.save();
        c.scale(1f, 0.16f, 100, 146);
        c.drawCircle(100, 146, 110, p);
        c.restore();
        p.setShader(null);

        // Llantas.
        p.setColor(0xFF243042);
        c.drawRoundRect(new RectF(18, 112, 50, 146), 8, 8, p);
        c.drawRoundRect(new RectF(150, 112, 182, 146), 8, 8, p);

        // Carrocería de vidrio azul.
        path.reset();
        path.moveTo(22, 136);
        path.lineTo(178, 136);
        path.quadTo(194, 134, 194, 118);
        path.lineTo(191, 84);
        path.quadTo(188, 68, 170, 64);
        path.lineTo(30, 64);
        path.quadTo(12, 68, 9, 84);
        path.lineTo(6, 118);
        path.quadTo(6, 134, 22, 136);
        path.close();
        p.setShader(new LinearGradient(0, 60, 0, 136, 0xF28DB8F2, 0xF2366CC8, Shader.TileMode.CLAMP));
        c.drawPath(path, p);

        // Techo y luneta.
        path.reset();
        path.moveTo(38, 66);
        path.lineTo(52, 28);
        path.quadTo(56, 20, 66, 20);
        path.lineTo(134, 20);
        path.quadTo(144, 20, 148, 28);
        path.lineTo(162, 66);
        path.close();
        p.setShader(new LinearGradient(0, 20, 0, 66, 0xF2B9D5FA, 0xF27FA9E8, Shader.TileMode.CLAMP));
        c.drawPath(path, p);
        path.reset();
        path.moveTo(50, 62);
        path.lineTo(60, 33);
        path.quadTo(63, 27, 69, 27);
        path.lineTo(131, 27);
        path.quadTo(137, 27, 140, 33);
        path.lineTo(150, 62);
        path.close();
        p.setShader(new LinearGradient(0, 27, 0, 62, 0xFF2A4670, 0xFF16263F, Shader.TileMode.CLAMP));
        c.drawPath(path, p);
        p.setShader(null);
        p.setColor(0x33FFFFFF);
        c.drawRect(66, 30, 76, 58, p);

        // Faros traseros con brillo.
        p.setShader(new RadialGradient(100, 86, 110, 0x66FF4D5E, 0x00FF4D5E, Shader.TileMode.CLAMP));
        c.drawRect(-10, 70, 210, 104, p);
        p.setShader(new LinearGradient(16, 0, 184, 0, new int[]{0xFFFF5A68, 0xFFE0384B, 0xFFFF5A68}, null, Shader.TileMode.CLAMP));
        c.drawRoundRect(new RectF(16, 80, 184, 90), 5, 5, p);
        p.setShader(null);

        // Placa y reflejos.
        p.setColor(0xE6FFFFFF);
        c.drawRoundRect(new RectF(80, 100, 120, 112), 3, 3, p);
        p.setColor(0x55FFFFFF);
        c.drawRoundRect(new RectF(14, 68, 186, 72), 2, 2, p);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(1.2f);
        p.setColor(0x99FFFFFF);
        c.drawLine(24, 122, 176, 122, p);
        p.setStyle(Paint.Style.FILL);
        c.restore();
    }
}
