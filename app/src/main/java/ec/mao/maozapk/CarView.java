package ec.mao.maozapk;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.view.View;

/**
 * Dibujo vectorial de un sedán blanco (genérico, sin logos). Si el usuario elige
 * una foto de su carro en Ajustes, se muestra esa imagen en su lugar.
 */
public class CarView extends View {
    private static final float W = 420f, H = 190f;
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path body = new Path(), glassF = new Path(), glassR = new Path();
    private Bitmap photo;
    private boolean streaks = true;

    public CarView(Context c) {
        super(c);
        buildPaths();
    }

    void setPhoto(Bitmap b) { photo = b; invalidate(); }

    void setStreaks(boolean s) { streaks = s; invalidate(); }

    private void buildPaths() {
        body.moveTo(22, 140);
        body.lineTo(18, 118);
        body.quadTo(20, 104, 44, 99);
        body.lineTo(128, 88);
        body.quadTo(158, 84, 182, 64);
        body.lineTo(214, 50);
        body.quadTo(250, 42, 300, 47);
        body.quadTo(332, 52, 356, 76);
        body.lineTo(388, 82);
        body.quadTo(404, 86, 404, 104);
        body.lineTo(404, 128);
        body.quadTo(402, 142, 388, 142);
        body.lineTo(30, 142);
        body.close();

        glassF.moveTo(190, 70);
        glassF.lineTo(220, 56);
        glassF.quadTo(246, 51, 270, 52);
        glassF.lineTo(270, 80);
        glassF.lineTo(184, 82);
        glassF.close();

        glassR.moveTo(277, 52);
        glassR.quadTo(310, 54, 338, 78);
        glassR.lineTo(277, 80);
        glassR.close();
    }

    @Override
    protected void onDraw(Canvas c) {
        int vw = getWidth(), vh = getHeight();
        if (vw == 0 || vh == 0) return;

        if (photo != null) {
            float s = Math.min(vw / (float) photo.getWidth(), vh / (float) photo.getHeight());
            float dw = photo.getWidth() * s, dh = photo.getHeight() * s;
            RectF dst = new RectF((vw - dw) / 2f, (vh - dh) / 2f, (vw + dw) / 2f, (vh + dh) / 2f);
            p.setShader(null);
            p.setAlpha(255);
            c.drawBitmap(photo, null, dst, p);
            return;
        }

        float s = Math.min(vw / W, vh / H);
        c.save();
        c.translate((vw - W * s) / 2f, (vh - H * s) / 2f);
        c.scale(s, s);

        // Estelas de velocidad.
        if (streaks) {
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeCap(Paint.Cap.ROUND);
            float[][] lines = {{0, 150, 150, 172}, {40, 162, 260, 182}, {150, 158, 400, 176}};
            for (float[] l : lines) {
                p.setShader(new LinearGradient(l[0], 0, l[2], 0, 0x0086B8F0, 0x6686B8F0, Shader.TileMode.CLAMP));
                p.setStrokeWidth(3f);
                c.drawLine(l[0], l[1], l[2], l[3], p);
            }
            p.setShader(null);
        }

        // Sombra en el piso.
        p.setStyle(Paint.Style.FILL);
        p.setShader(new RadialGradient(212, 150, 200, 0x33000000, 0x00000000, Shader.TileMode.CLAMP));
        c.save();
        c.scale(1f, 0.12f, 212, 150);
        c.drawCircle(212, 150, 200, p);
        c.restore();
        p.setShader(null);

        // Carrocería.
        p.setShader(new LinearGradient(0, 44, 0, 142, 0xFFFFFFFF, 0xFFD9DFE6, Shader.TileMode.CLAMP));
        c.drawPath(body, p);
        p.setShader(null);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(1.6f);
        p.setColor(0xFFAEB8C3);
        c.drawPath(body, p);

        // Línea de carácter lateral.
        p.setStrokeWidth(1.2f);
        p.setColor(0xFFC3CBD4);
        c.drawLine(40, 108, 396, 100, p);

        // Ventanas.
        p.setStyle(Paint.Style.FILL);
        p.setShader(new LinearGradient(0, 50, 0, 82, 0xFF3C4A5A, 0xFF1E2833, Shader.TileMode.CLAMP));
        c.drawPath(glassF, p);
        c.drawPath(glassR, p);
        p.setShader(null);
        p.setColor(0x33FFFFFF);
        c.drawRect(200, 60, 214, 80, p);

        // Puertas y manijas.
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(1.2f);
        p.setColor(0xFFB9C2CC);
        c.drawLine(186, 84, 182, 138, p);
        c.drawLine(273, 82, 276, 138, p);
        p.setStyle(Paint.Style.FILL);
        p.setColor(0xFFC9D0D8);
        c.drawRoundRect(new RectF(240, 92, 258, 96), 2, 2, p);
        c.drawRoundRect(new RectF(322, 90, 338, 94), 2, 2, p);

        // Faros.
        p.setColor(0xFF9DB6CC);
        c.drawRoundRect(new RectF(22, 104, 52, 112), 4, 4, p);
        p.setColor(0xFFC9444E);
        c.drawRoundRect(new RectF(392, 88, 404, 100), 3, 3, p);

        // Ruedas.
        wheel(c, 104, 140);
        wheel(c, 334, 140);
        c.restore();
    }

    private void wheel(Canvas c, float x, float y) {
        p.setShader(null);
        p.setStyle(Paint.Style.FILL);
        p.setColor(0xFFCDD4DC);
        c.drawCircle(x, y - 2, 30, p);
        p.setColor(0xFF23272E);
        c.drawCircle(x, y, 26, p);
        p.setShader(new RadialGradient(x - 4, y - 4, 16, 0xFFF2F4F7, 0xFF9AA4AF, Shader.TileMode.CLAMP));
        c.drawCircle(x, y, 15, p);
        p.setShader(null);
        p.setColor(0xFF6F7A86);
        for (int i = 0; i < 5; i++) {
            double a = Math.toRadians(i * 72 - 90);
            c.drawCircle(x + (float) Math.cos(a) * 9, y + (float) Math.sin(a) * 9, 2.4f, p);
        }
        p.setColor(0xFF4A535E);
        c.drawCircle(x, y, 3.2f, p);
    }
}
