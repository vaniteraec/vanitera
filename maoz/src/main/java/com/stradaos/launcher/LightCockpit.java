package com.stradaos.launcher;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.view.View;

/**
 * Tema «Light Cockpit» (3.13): la misma distribución de tres columnas que Cobalto (temperatura arriba, reproductor,
 * vehículo con el velocímetro y el mantenimiento) con superficies planas: fondo perla (o grafito de noche) de un solo
 * color, tarjetas blancas sin inclinar y sin brillos, y el auto dibujado de perfil en vez de la foto. Pensado para la
 * radio: sin degradados, grano, desenfoques ni animaciones continuas. Si tienes foto de tu auto, esa se sigue viendo.
 */
final class LightCockpit {
    private LightCockpit() { }

    static final String ID = "lightcockpit";
    /** Acento azul suave: el borde de la miniatura seleccionada. */
    static final int ACCENT = 0xFF5F8FE0;

    static int base(boolean light) { return light ? 0xFFF3F5F8 : 0xFF121820; }
    // tarjetas: superficie plana (blanca de día, grafito de noche); un solo color, sin degradado
    static int glassTop(boolean light) { return light ? 0xFFFFFFFF : 0xFF1C232E; }
    static int glassBottom(boolean light) { return glassTop(light); }
    static int glassEdge(boolean light) { return light ? 0xFFDCE2EB : 0xFF2B3442; }
    static int pill(boolean light) { return light ? 0xFFFFFFFF : 0xFF1C232E; }
    static int pillEdge(boolean light) { return glassEdge(light); }
    static int pillIcon(boolean light) { return light ? 0xFF3A4455 : 0xFFD7DEE8; }
    static int soft(boolean light) { return light ? 0x12202B3A : 0x1FFFFFFF; }
    static float mapAlpha(boolean light) { return light ? 0.92f : 0.85f; }

    /** Fondo liso: un solo color. Sin degradados, resplandores ni grano: cuesta lo mismo que un rectángulo. */
    static void paint(Canvas c, float w, float h, boolean light, int accent) {
        c.drawColor(base(light));
    }

    // Dibujo del auto de perfil (mirando a la derecha) en unidades propias: la caja que ocupa es BX, BY, BW x BH.
    static final float BX = 6, BY = 21, BW = 190, BH = 66;
    private static final Path BODY = new Path(), GLASS = new Path();
    static {
        BODY.moveTo(6, 66);
        BODY.cubicTo(6, 58, 12, 56, 20, 55);
        BODY.lineTo(36, 53);
        BODY.cubicTo(46, 50, 52, 42, 62, 36);
        BODY.lineTo(88, 26);
        BODY.cubicTo(94, 22, 100, 21, 108, 21);
        BODY.lineTo(128, 22);
        BODY.cubicTo(142, 23, 150, 32, 160, 44);
        BODY.lineTo(176, 48);
        BODY.cubicTo(188, 50, 196, 56, 196, 66);
        BODY.lineTo(196, 70);
        BODY.cubicTo(196, 74, 192, 76, 186, 76);
        BODY.lineTo(16, 76);
        BODY.cubicTo(10, 76, 6, 72, 6, 66);
        BODY.close();
        GLASS.moveTo(62, 44);
        GLASS.lineTo(88, 29);
        GLASS.cubicTo(94, 25, 100, 24, 110, 24);
        GLASS.lineTo(126, 25);
        GLASS.cubicTo(136, 26, 144, 33, 150, 44);
        GLASS.close();
    }

    /** Dibuja el auto dentro del recuadro (l, t, r, b), centrado y con sus proporciones. Sin sombras difusas. */
    static void drawCar(Canvas c, float l, float t, float r, float b, boolean light, Paint p, RectF tmp) {
        float k = Math.min((r - l) / BW, (b - t) / BH);
        if (!(k > 0)) return;
        float ox = l + ((r - l) - BW * k) / 2f - BX * k, oy = t + ((b - t) - BH * k) / 2f - BY * k;
        int body = light ? 0xFF9AAEC9 : 0xFF6B7F99, glass = light ? 0xFFEEF3FA : 0xFF2A3445,
            tire = 0xFF0E131B, hub = light ? 0xFFD5DCE6 : 0xFF8A98AB, shadow = light ? 0x1F1B2433 : 0x33000000;
        c.save();
        c.translate(ox, oy);
        c.scale(k, k);
        p.setStyle(Paint.Style.FILL);
        p.setColor(shadow);
        tmp.set(20, 84, 186, 91);
        c.drawOval(tmp, p);
        p.setColor(body);
        c.drawPath(BODY, p);
        p.setColor(glass);
        c.drawPath(GLASS, p);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(3f);
        p.setColor(body);
        c.drawLine(106, 23, 106, 44, p);
        p.setStyle(Paint.Style.FILL);
        p.setColor(tire);
        c.drawCircle(48, 74, 13, p);
        c.drawCircle(150, 74, 13, p);
        p.setColor(hub);
        c.drawCircle(48, 74, 5.5f, p);
        c.drawCircle(150, 74, 5.5f, p);
        c.restore();
    }

    /** El auto de perfil como tarjeta del vehículo cuando no hay foto propia. Tocarlo elige la foto. */
    static final class Car extends View {
        private final boolean light;
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF tmp = new RectF();

        Car(Context c, boolean light) {
            super(c);
            this.light = light;
        }

        @Override protected void onDraw(Canvas c) {
            drawCar(c, 0, 0, getWidth(), getHeight(), light, p, tmp);
        }
    }

    /** Miniatura para la galería: fondo perla con tres tarjetas blancas y el auto en la del medio. */
    static final class Thumb extends View {
        final boolean portrait, light;
        boolean selected;
        private final float s;
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF r = new RectF(), tmp = new RectF();

        Thumb(Context c, float s, boolean portrait, boolean light) {
            super(c);
            this.s = s;
            this.portrait = portrait;
            this.light = light;
        }

        @Override protected void onMeasure(int wSpec, int hSpec) {
            int w = MeasureSpec.getSize(wSpec);
            setMeasuredDimension(w, (int) (w * (portrait ? 1.42f : 0.586f)));
        }

        private void box(Canvas c, float l, float t, float rt, float b, float rad, int color) {
            p.setStyle(Paint.Style.FILL);
            p.setColor(color);
            r.set(l, t, rt, b);
            c.drawRoundRect(r, rad, rad, p);
        }

        @Override protected void onDraw(Canvas c) {
            int w = getWidth(), h = getHeight();
            if (w <= 0 || h <= 0) return;
            float rad = w * 0.08f, pad = w * 0.07f;
            box(c, 0, 0, w, h, rad, base(light));
            if (portrait) {
                box(c, pad, pad, w - pad, h * 0.30f, rad, glassTop(light));
                box(c, pad, h * 0.36f, w - pad, h * 0.74f, rad, glassTop(light));
                drawCar(c, pad, h * 0.36f, w - pad, h * 0.74f, light, p, tmp);
                box(c, pad, h * 0.80f, w - pad, h - pad, rad, glassTop(light));
            } else {
                box(c, pad, pad, w * 0.30f, h - pad, rad, glassTop(light));
                box(c, w * 0.34f, pad, w * 0.66f, h - pad, rad, glassTop(light));
                drawCar(c, w * 0.34f, h * 0.20f, w * 0.66f, h * 0.80f, light, p, tmp);
                box(c, w * 0.70f, pad, w - pad, h - pad, rad, glassTop(light));
            }
            if (selected) {
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(Math.max(2f, s * 2f));
                p.setColor(ACCENT);
                r.set(1, 1, w - 1, h - 1);
                c.drawRoundRect(r, rad, rad, p);
            }
        }
    }
}
