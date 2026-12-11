package ec.mao.maozapk;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.view.View;

/** Tu carro detenido: la foto sin fondo sobre un piso de luz blanca y una sombra suave. */
public class ParkedView extends View {
    private Bitmap car;
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final RectF dst = new RectF();

    public ParkedView(Context c) {
        super(c);
        useDefault();
    }

    void useDefault() {
        BitmapFactory.Options o = new BitmapFactory.Options();
        o.inScaled = false;
        car = BitmapFactory.decodeResource(getResources(), R.drawable.car_sail, o);
        invalidate();
    }

    void setPhoto(Bitmap b) {
        if (b == null) useDefault(); else { car = b; invalidate(); }
    }

    @Override
    protected void onDraw(Canvas c) {
        int w = getWidth(), h = getHeight();
        if (w == 0 || h == 0 || car == null) return;
        float floorY = h * 0.86f;

        // Piso de luz.
        p.setShader(new RadialGradient(w / 2f, floorY, w * 0.55f, 0xCCFFFFFF, 0x00FFFFFF, Shader.TileMode.CLAMP));
        c.save();
        c.scale(1f, 0.22f, w / 2f, floorY);
        c.drawCircle(w / 2f, floorY, w * 0.55f, p);
        c.restore();

        float s = Math.min(w * 0.92f / car.getWidth(), h * 0.92f / car.getHeight());
        float cw = car.getWidth() * s, ch = car.getHeight() * s;
        float left = (w - cw) / 2f, top = floorY - ch;

        // Sombra bajo las ruedas.
        p.setShader(new RadialGradient(w / 2f, floorY - ch * 0.03f, cw * 0.5f, 0x55203048, 0x00203048, Shader.TileMode.CLAMP));
        c.save();
        c.scale(1f, 0.12f, w / 2f, floorY - ch * 0.03f);
        c.drawCircle(w / 2f, floorY - ch * 0.03f, cw * 0.5f, p);
        c.restore();
        p.setShader(null);

        dst.set(left, top, left + cw, floorY);
        c.drawBitmap(car, null, dst, p);
    }
}
