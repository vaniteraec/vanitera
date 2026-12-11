package ec.mao.maozapk;

import android.annotation.SuppressLint;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorMatrix;
import android.graphics.ColorMatrixColorFilter;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Point;
import android.graphics.drawable.GradientDrawable;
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
 * Tarjeta de vidrio con el mapa (OpenStreetMap en tonos suaves), tu posición y,
 * cuando Google Maps está guiando, un panel con la siguiente maniobra.
 */
public class MapCard extends FrameLayout {
    private static final GeoPoint GUAYAQUIL = new GeoPoint(-2.1894, -79.8891);

    final MapView map;
    private final PositionOverlay pos = new PositionOverlay();
    private final LinearLayout navPanel, idlePill;
    private final ImageView navIcon;
    private final TextView navDist, navStreet, navEta;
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
        setBackground(U.glass(26));
        int pad = U.px(7);
        setPadding(pad, pad, pad, pad);

        FrameLayout inner = new FrameLayout(c);
        inner.setBackground(U.round(0xFFF1F3F6, 20));
        inner.setClipToOutline(true);
        addView(inner, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));

        map = new MapView(c);
        map.setDestroyMode(false);
        map.setTileSource(TileSourceFactory.MAPNIK);
        ColorMatrix cm = new ColorMatrix();
        cm.setSaturation(0.45f);
        cm.postConcat(new ColorMatrix(new float[]{
                0.86f, 0, 0, 0, 30,
                0, 0.88f, 0, 0, 32,
                0, 0, 0.9f, 0, 40,
                0, 0, 0, 1, 0}));
        map.getOverlayManager().getTilesOverlay().setColorFilter(new ColorMatrixColorFilter(cm));
        map.getOverlayManager().getTilesOverlay().setLoadingBackgroundColor(0xFFEEF2F7);
        map.getOverlayManager().getTilesOverlay().setLoadingLineColor(0xFFEEF2F7);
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
        inner.addView(map, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));

        // Panel de navegación (izquierda), como en la referencia.
        navPanel = U.col(c);
        GradientDrawable fade = new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT,
                new int[]{0xF7FFFFFF, 0xF0FFFFFF, 0x00FFFFFF});
        navPanel.setBackground(fade);
        navPanel.setPadding(U.px(26), U.px(22), U.px(60), U.px(20));
        navDist = U.text(c, "", 34, U.INK, true);
        navStreet = U.text(c, "", 17, U.INK2, false);
        navStreet.setMaxLines(2);
        navStreet.setSingleLine(false);
        navIcon = U.icon(c, R.drawable.ic_turn, 78, U.INK);
        navEta = U.text(c, "", 16, U.INK, true);
        navEta.setSingleLine(false);
        navEta.setMaxLines(2);
        navPanel.addView(navDist);
        navPanel.addView(navStreet, U.margins(U.lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT), 0, 4, 0, 0));
        navPanel.addView(navIcon, U.margins(U.lp(U.px(78), U.px(78)), 0, 18, 0, 0));
        android.view.View sp = new android.view.View(c);
        navPanel.addView(sp, new LinearLayout.LayoutParams(1, 0, 1f));
        TextView lbl = U.text(c, "LLEGADA", 12, U.INK2, true);
        lbl.setLetterSpacing(0.08f);
        navPanel.addView(lbl);
        navPanel.addView(navEta, U.margins(U.lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT), 0, 4, 0, 0));
        navPanel.setOnClickListener(v -> act.openNavApp());
        inner.addView(navPanel, new LayoutParams(U.px(300), LayoutParams.MATCH_PARENT, Gravity.START));

        // Botones de vidrio a la derecha.
        LinearLayout btns = U.col(c);
        ImageView mic = U.roundButton(c, R.drawable.ic_mic, 48, U.INK);
        ImageView search = U.roundButton(c, R.drawable.ic_search, 48, U.INK);
        ImageView center = U.roundButton(c, R.drawable.ic_my_location, 48, U.ACCENT);
        btns.addView(mic);
        btns.addView(search, U.margins(U.lp(U.px(48), U.px(48)), 0, 10, 0, 0));
        btns.addView(center, U.margins(U.lp(U.px(48), U.px(48)), 0, 10, 0, 0));
        mic.setOnClickListener(v -> act.voiceDestination());
        search.setOnClickListener(v -> act.askDestination());
        center.setOnClickListener(v -> recenter());
        LayoutParams rlp = new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.TOP | Gravity.END);
        rlp.setMargins(0, U.px(12), U.px(12), 0);
        inner.addView(btns, rlp);

        // Píldora "sin ruta".
        idlePill = U.row(c);
        idlePill.setBackground(U.glassStrong(18));
        idlePill.setPadding(U.px(14), U.px(10), U.px(18), U.px(10));
        idlePill.addView(U.icon(c, R.drawable.ic_search, 22, U.ACCENT));
        LinearLayout it = U.col(c);
        it.setPadding(U.px(10), 0, 0, 0);
        it.addView(U.text(c, "¿A dónde vamos?", 17, U.INK, true));
        it.addView(U.text(c, "Toca para buscar o di el destino con 🎤", 13, U.INK2, false));
        idlePill.addView(it);
        idlePill.setOnClickListener(v -> act.askDestination());
        LayoutParams ilp = new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.BOTTOM | Gravity.START);
        ilp.setMargins(U.px(12), 0, 0, U.px(12));
        inner.addView(idlePill, ilp);

        TextView attr = U.text(c, "© OpenStreetMap", 10.5f, U.INK2, false);
        attr.setBackground(U.round(0xB3FFFFFF, 6));
        attr.setPadding(U.px(6), U.px(2), U.px(6), U.px(2));
        LayoutParams alp = new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.BOTTOM | Gravity.END);
        alp.setMargins(0, 0, U.px(10), U.px(8));
        inner.addView(attr, alp);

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
            navPanel.setVisibility(GONE);
            idlePill.setVisibility(VISIBLE);
            return;
        }
        idlePill.setVisibility(GONE);
        navPanel.setVisibility(VISIBLE);
        navDist.setText(n.title);
        navStreet.setText(n.text);
        navStreet.setVisibility(n.text.isEmpty() ? GONE : VISIBLE);
        if (n.icon != null) {
            navIcon.setImageTintList(ColorStateList.valueOf(U.INK));
            navIcon.setImageBitmap(n.icon);
        } else {
            navIcon.setImageResource(R.drawable.ic_turn);
            navIcon.setImageTintList(ColorStateList.valueOf(U.INK));
        }
        navEta.setText(n.sub.isEmpty() ? (NavListener.WAZE.equals(n.app) ? "Waze" : "Google Maps") : n.sub);
    }

    void resume() { map.onResume(); }

    void pause() { map.onPause(); }

    void destroy() { map.onDetach(); }

    /** Flecha de tu posición. */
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
