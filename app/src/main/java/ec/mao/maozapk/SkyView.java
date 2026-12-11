package ec.mao.maozapk;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.Shader;
import android.view.View;

/**
 * Fondo celeste con degradado blanco difuminado. Se dibuja una sola vez en un
 * bitmap para no gastar procesador.
 */
public class SkyView extends View {
    private Bitmap cache;
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.DITHER_FLAG);

    public SkyView(Context c) { super(c); }

    @Override
    protected void onSizeChanged(int w, int h, int ow, int oh) {
        if (w <= 0 || h <= 0) return;
        cache = Bitmap.createBitmap(w, h, Bitmap.Config.RGB_565);
        Canvas c = new Canvas(cache);
        p.setShader(new LinearGradient(0, 0, 0, h,
                new int[]{0xFFE9F2FD, 0xFFD6E6FA, 0xFFC4DAF6}, new float[]{0f, 0.55f, 1f}, Shader.TileMode.CLAMP));
        c.drawRect(0, 0, w, h, p);
        blob(c, w * 0.18f, h * 0.30f, w * 0.38f, 0xB3FFFFFF);
        blob(c, w * 0.70f, h * 0.10f, w * 0.30f, 0x80FFFFFF);
        blob(c, w * 0.30f, h * 0.62f, w * 0.30f, 0x40FFE7DA);
        blob(c, w * 0.92f, h * 0.85f, w * 0.25f, 0x406E9BE8);
        blob(c, w * 0.05f, h * 0.95f, w * 0.22f, 0x33FFFFFF);
        p.setShader(null);
    }

    private void blob(Canvas c, float x, float y, float r, int color) {
        p.setShader(new RadialGradient(x, y, r, color, color & 0x00FFFFFF, Shader.TileMode.CLAMP));
        c.drawCircle(x, y, r, p);
    }

    @Override
    protected void onDraw(Canvas c) {
        if (cache != null) c.drawBitmap(cache, 0, 0, null);
    }
}
