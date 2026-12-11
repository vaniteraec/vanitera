package ec.mao.maozapk;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorMatrix;
import android.graphics.ColorMatrixColorFilter;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Point;
import android.location.Location;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.osmdroid.config.Configuration;
import org.osmdroid.config.IConfigurationProvider;
import org.osmdroid.tileprovider.tilesource.TileSourceFactory;
import org.osmdroid.util.GeoPoint;
import org.osmdroid.views.CustomZoomButtonsController;
import org.osmdroid.views.MapView;
import org.osmdroid.views.overlay.Overlay;

import java.io.File;

/**
 * Tarjeta del mapa: mapa claro y liviano (OpenStreetMap con colores suavizados),
 * flecha con tu posición, la indicación de Google Maps en verde y el tiempo de llegada.
 */
public class MapCard extends FrameLayout {
    private static final GeoPoint GUAYAQUIL = new GeoPoint(-2.1894, -79.8891);

    final MapView map;
    private final PositionOverlay pos = new PositionOverlay();
    private final LinearLayout banner;
    private final ImageView bannerIcon;
    private final TextView bannerTitle, bannerText;
    private final TextView etaTitle, etaSub;
    private boolean follow = true;
    private double zoom = 16.5;
    private final MainActivity act;

    static void configure(Context c) {
        IConfigurationProvider cfg = Configuration.getInstance();
        cfg.load(c, c.getSharedPreferences("osmdroid", Context.MODE_PRIVATE));
        cfg.setUserAgentValue("MAOZAPK/1.0 (launcher personal)");
        cfg.setOsmdroidBasePath(new File(c.getFilesDir(), "osmdroid"));
        cfg.setOsmdroidTileCache(new File(c.getCacheDir(), "tiles"));
        cfg.setTileFileSystemCacheMaxBytes(300L * 1024 * 1024);
        cfg.setTileFileSystemCacheTrimBytes(250L * 1024 * 1024);
        cfg.setCacheMapTileCount((short) 12);
        cfg.setTileDownloadThreads((short) 2);
    }

    @SuppressLint("ClickableViewAccessibility")
    MapCard(MainActivity a) {
        super(a);
        act = a;
        Context c = a;
        setBackground(U.round(0xFFEFF2F5, 22));
        setClipToOutline(true);
        setElevation(U.px(6));

        map = new MapView(c);
        // Al mover el mapa entre Inicio y Mapa no debe destruirse.
        map.setDestroyMode(false);
        map.setTileSource(TileSourceFactory.MAPNIK);
        // Colores suaves y claros, al estilo de la referencia.
        ColorMatrix cm = new ColorMatrix();
        cm.setSaturation(0.6f);
        cm.postConcat(new ColorMatrix(new float[]{
                0.9f, 0, 0, 0, 24,
                0, 0.9f, 0, 0, 24,
                0, 0, 0.9f, 0, 28,
                0, 0, 0, 1, 0}));
        map.getOverlayManager().getTilesOverlay().setColorFilter(new ColorMatrixColorFilter(cm));
        map.getOverlayManager().getTilesOverlay().setLoadingBackgroundColor(0xFFF2F0EC);
        map.getOverlayManager().getTilesOverlay().setLoadingLineColor(0xFFF2F0EC);
        map.setMultiTouchControls(true);
        map.getZoomController().setVisibility(CustomZoomButtonsController.Visibility.NEVER);
        map.setTilesScaledToDpi(true);
        map.setMinZoomLevel(4.0);
        map.setMaxZoomLevel(19.0);
        map.getController().setZoom(zoom);
        map.getController().setCenter(GUAYAQUIL);
        map.getOverlays().add(pos);
        map.setOnTouchListener((v, e) -> {
            if (e.getActionMasked() == MotionEvent.ACTION_MOVE) follow = false;
            return false;
        });
        addView(map, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));

        // Indicación de navegación (verde, arriba a la izquierda).
        banner = U.row(c);
        banner.setBackground(U.round(U.GREEN, 14));
        banner.setElevation(U.px(4));
        banner.setPadding(U.px(14), U.px(10), U.px(18), U.px(10));
        bannerIcon = U.icon(c, R.drawable.ic_turn, 40, Color.WHITE);
        banner.addView(bannerIcon);
        LinearLayout bt = U.col(c);
        bt.setPadding(U.px(12), 0, 0, 0);
        bannerTitle = U.text(c, "", 24, Color.WHITE, true);
        bannerText = U.text(c, "", 16, 0xDDFFFFFF, false);
        bt.addView(bannerTitle);
        bt.addView(bannerText);
        banner.addView(bt, U.lp(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        banner.setOnClickListener(v -> act.openNavApp());
        LayoutParams blp = new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.TOP | Gravity.START);
        blp.setMargins(U.px(14), U.px(14), U.px(80), 0);
        addView(banner, blp);

        // Botones a la derecha: voz, buscar, centrar.
        LinearLayout btns = U.col(c);
        ImageView mic = U.roundButton(c, R.drawable.ic_mic, 46, U.INK);
        ImageView search = U.roundButton(c, R.drawable.ic_search, 46, U.INK);
        ImageView center = U.roundButton(c, R.drawable.ic_my_location, 46, U.ACCENT);
        btns.addView(mic);
        btns.addView(search, U.margins(U.lp(U.px(46), U.px(46)), 0, 12, 0, 0));
        btns.addView(center, U.margins(U.lp(U.px(46), U.px(46)), 0, 12, 0, 0));
        mic.setOnClickListener(v -> act.voiceDestination());
        search.setOnClickListener(v -> act.askDestination());
        center.setOnClickListener(v -> recenter());
        LayoutParams rlp = new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.TOP | Gravity.END);
        rlp.setMargins(0, U.px(14), U.px(14), 0);
        btns.setPadding(U.px(4), U.px(4), U.px(4), U.px(4));
        addView(btns, rlp);

        // Tarjeta de llegada (abajo a la izquierda).
        LinearLayout eta = U.row(c);
        eta.setBackground(U.round(U.CARD, 14));
        eta.setElevation(U.px(4));
        eta.setPadding(U.px(14), U.px(10), U.px(18), U.px(10));
        eta.addView(U.icon(c, R.drawable.ic_time, 26, U.INK2));
        LinearLayout et = U.col(c);
        et.setPadding(U.px(10), 0, 0, 0);
        etaTitle = U.text(c, "Sin ruta activa", 18, U.INK, true);
        etaSub = U.text(c, "Toca la lupa o el micrófono", 14, U.INK2, false);
        et.addView(etaTitle);
        et.addView(etaSub);
        eta.addView(et);
        eta.setOnClickListener(v -> act.openNavApp());
        LayoutParams elp = new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.BOTTOM | Gravity.START);
        elp.setMargins(U.px(14), 0, U.px(120), U.px(14));
        addView(eta, elp);

        // Créditos del mapa (obligatorios).
        TextView attr = U.text(c, "© OpenStreetMap", 11, U.INK2, false);
        attr.setBackground(U.round(0xB3FFFFFF, 6));
        attr.setPadding(U.px(6), U.px(3), U.px(6), U.px(3));
        LayoutParams alp = new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.BOTTOM | Gravity.END);
        alp.setMargins(0, 0, U.px(10), U.px(8));
        addView(attr, alp);

        updateNav(null);
    }

    void moveTo(ViewGroup parent) {
        if (getParent() == parent) return;
        if (getParent() != null) ((ViewGroup) getParent()).removeView(this);
        parent.addView(this, new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        if (pos.gp != null && follow) map.getController().setCenter(pos.gp);
        map.invalidate();
    }

    void recenter() {
        follow = true;
        if (pos.gp != null) map.getController().animateTo(pos.gp, zoom, 600L);
    }

    void onLocation(Location l) {
        pos.gp = new GeoPoint(l.getLatitude(), l.getLongitude());
        float kmh = l.hasSpeed() ? l.getSpeed() * 3.6f : 0f;
        if (l.hasBearing() && kmh > 4) {
            pos.bearing = l.getBearing();
            pos.hasBearing = true;
        }
        double target = kmh > 70 ? 15.0 : kmh > 35 ? 16.0 : 16.5;
        if (follow) {
            if (Math.abs(target - zoom) >= 0.5) zoom = target;
            map.getController().animateTo(pos.gp, zoom, 900L);
        }
        map.invalidate();
    }

    void updateNav(NavListener.Nav n) {
        if (n == null) {
            banner.setVisibility(GONE);
            etaTitle.setText("Sin ruta activa");
            etaSub.setText("Toca la lupa o el micrófono para ir a un destino");
            return;
        }
        banner.setVisibility(VISIBLE);
        bannerTitle.setText(n.title);
        bannerText.setText(n.text);
        bannerText.setVisibility(n.text.isEmpty() ? GONE : VISIBLE);
        if (n.icon != null) {
            bannerIcon.setImageTintList(null);
            bannerIcon.setImageBitmap(n.icon);
        } else {
            bannerIcon.setImageResource(R.drawable.ic_turn);
            bannerIcon.setImageTintList(android.content.res.ColorStateList.valueOf(Color.WHITE));
        }
        etaTitle.setText(n.sub.isEmpty() ? "Ruta activa" : n.sub);
        etaSub.setText(NavListener.WAZE.equals(n.app) ? "Waze · toca para abrir" : "Google Maps · toca para abrir");
    }

    void resume() { map.onResume(); }

    void pause() { map.onPause(); }

    void destroy() { map.onDetach(); }

    /** Flecha azul de tu posición. */
    static final class PositionOverlay extends Overlay {
        GeoPoint gp;
        float bearing;
        boolean hasBearing;
        private final Paint halo = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint ring = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path arrow = new Path();
        private final Point pt = new Point();

        PositionOverlay() {
            halo.setColor(0x332F6FED);
            fill.setColor(U.ACCENT);
            ring.setColor(Color.WHITE);
        }

        @Override
        public void draw(Canvas c, MapView mv, boolean shadow) {
            if (shadow || gp == null) return;
            mv.getProjection().toPixels(gp, pt);
            float r = U.px(15);
            c.drawCircle(pt.x, pt.y, r * 2.4f, halo);
            c.drawCircle(pt.x, pt.y, r * 1.25f, ring);
            c.drawCircle(pt.x, pt.y, r, fill);
            c.save();
            c.rotate(hasBearing ? bearing : 0f, pt.x, pt.y);
            arrow.reset();
            arrow.moveTo(pt.x, pt.y - r * 0.7f);
            arrow.lineTo(pt.x + r * 0.5f, pt.y + r * 0.55f);
            arrow.lineTo(pt.x, pt.y + r * 0.28f);
            arrow.lineTo(pt.x - r * 0.5f, pt.y + r * 0.55f);
            arrow.close();
            c.drawPath(arrow, ring);
            c.restore();
        }
    }
}
