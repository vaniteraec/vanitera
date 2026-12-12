package ec.mao.maozapk;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PointF;
import android.graphics.drawable.GradientDrawable;
import android.location.Location;
import android.view.Gravity;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.maplibre.android.camera.CameraPosition;
import org.maplibre.android.camera.CameraUpdateFactory;
import org.maplibre.android.geometry.LatLng;
import org.maplibre.android.geometry.LatLngBounds;
import org.maplibre.android.maps.MapLibreMap;
import org.maplibre.android.maps.MapLibreMapOptions;
import org.maplibre.android.maps.MapView;
import org.maplibre.android.maps.Style;
import org.maplibre.android.style.expressions.Expression;
import org.maplibre.android.style.layers.CircleLayer;
import org.maplibre.android.style.layers.LineLayer;
import org.maplibre.android.style.layers.Property;
import org.maplibre.android.style.layers.PropertyFactory;
import org.maplibre.android.style.layers.SymbolLayer;
import org.maplibre.android.style.sources.GeoJsonSource;
import org.maplibre.geojson.Feature;
import org.maplibre.geojson.FeatureCollection;
import org.maplibre.geojson.LineString;
import org.maplibre.geojson.Point;

import java.text.DateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;

/**
 * Tarjeta del mapa: mapa vectorial (OpenFreeMap) con estilos tipo Google,
 * tu flecha, pines de búsqueda y navegación con voz dentro del launcher.
 */
public class MapCard extends FrameLayout {
    static final String[][] STYLES = {
            {"gmaps", "Google Maps", "El mapa real de Google, con tráfico en vivo", "@google"},
            {"gsat", "Google satélite", "Fotos satelitales de Google con nombres de calles", "@googlesat"},
            {"google", "Estilo Google", "Colores y lugares como Google Maps", "liberty"},
            {"claro", "Claro", "Suave y limpio, combina con el launcher", "positron"},
            {"brillante", "Brillante", "Calles anchas y muy legibles", "bright"},
            {"noche", "Noche", "Oscuro, para manejar de noche", "dark"},
    };
    private static final LatLng GUAYAQUIL = new LatLng(-2.1894, -79.8891);

    interface OnPick { void pick(int i); }

    private final MainActivity act;
    final MapView mapView;
    private MapLibreMap map;
    private Style style;
    private boolean follow = true, searching;
    private double lat = Double.NaN, lon, heading;
    private float speedKmh;
    private OnPick onPick;

    private List<Places.Place> results = new ArrayList<>();
    private int resultSel = -1;
    private Route route;
    private NavEngine nav;

    private final LinearLayout navPanel, idlePill, navTools;
    private final ImageView navIcon, muteBtn;
    private final TextView navDist, navStreet, navEta, navEtaSub;
    private NavListener.Nav extNav;
    private CompassView compass;
    private GoogleLayer google;
    private double[] extDest;
    private boolean headingUp;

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

        MapLibreMapOptions opts = MapLibreMapOptions.createFromAttributes(c)
                .textureMode(true)
                .compassEnabled(false)
                .logoEnabled(false)
                .attributionEnabled(true)
                .tiltGesturesEnabled(false)
                .camera(new CameraPosition.Builder().target(GUAYAQUIL).zoom(15.5).build());
        mapView = new MapView(c, opts);
        mapView.onCreate(null);
        inner.addView(mapView, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
        mapView.getMapAsync(m -> {
            map = m;
            m.getUiSettings().setAttributionGravity(Gravity.BOTTOM | Gravity.END);
            m.getUiSettings().setAttributionMargins(0, 0, U.px(6), U.px(6));
            m.addOnCameraMoveListener(() -> { if (compass != null) compass.setBearing((float) m.getCameraPosition().bearing); });
            m.addOnCameraIdleListener(() -> { if (compass != null) compass.setBearing((float) m.getCameraPosition().bearing); });
            m.addOnCameraMoveStartedListener(reason -> {
                if (reason == MapLibreMap.OnCameraMoveStartedListener.REASON_API_GESTURE) {
                    follow = false;
                    // Como Google Maps: si estás navegando o manejando, a los 8 s vuelve a seguir al carro.
                    removeCallbacks(refollow);
                    postDelayed(refollow, 8000);
                }
            });
            m.addOnMapLongClickListener(p -> {
                act.pickPoint(p.getLatitude(), p.getLongitude());
                return true;
            });
            m.addOnMapClickListener(p -> {
                if (style == null || results.isEmpty() || onPick == null) return false;
                PointF sp = m.getProjection().toScreenLocation(p);
                List<Feature> fs = m.queryRenderedFeatures(sp, "res-circle");
                if (fs.isEmpty()) return false;
                Feature f = fs.get(0);
                if (f.hasProperty("i")) onPick.pick(f.getNumberProperty("i").intValue());
                return true;
            });
            applyStyle(act.mapStyle());
        });

        // Mapa real de Google, encima del mapa propio cuando se elige ese estilo.
        google = new GoogleLayer(c, new GoogleLayer.Host() {
            @Override public void userMoved() {
                follow = false;
                removeCallbacks(refollow);
                postDelayed(refollow, 8000);
            }
            @Override public void longPress(double la, double lo) { act.pickPoint(la, lo); }
            @Override public void pickResult(int i) { if (onPick != null) onPick.pick(i); }
            @Override public void bearing(float b) { if (compass != null) compass.setBearing(b); }
        });
        inner.addView(google, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));

        // Panel de navegación (izquierda).
        navPanel = U.col(c);
        GradientDrawable fade = new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT,
                new int[]{0xF7FFFFFF, 0xF0FFFFFF, 0x00FFFFFF});
        navPanel.setBackground(fade);
        navPanel.setPadding(U.px(24), U.px(20), U.px(56), U.px(16));
        navIcon = U.icon(c, R.drawable.ic_m_straight, 70, U.ACCENT);
        navDist = U.text(c, "", 36, U.INK, true);
        navStreet = U.text(c, "", 17, U.INK2, false);
        navStreet.setSingleLine(false);
        navStreet.setMaxLines(3);
        navPanel.addView(navIcon, U.lp(U.px(70), U.px(70)));
        navPanel.addView(navDist, U.margins(U.lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT), 0, 6, 0, 0));
        navPanel.addView(navStreet, U.margins(U.lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT), 0, 6, 0, 0));
        navPanel.addView(new android.widget.Space(c), new LinearLayout.LayoutParams(1, 0, 1f));
        navEta = U.text(c, "", 22, U.GREEN, true);
        navEtaSub = U.text(c, "", 14, U.INK2, false);
        navPanel.addView(navEta);
        navPanel.addView(navEtaSub, U.margins(U.lp(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT), 0, 2, 0, 10));
        navTools = U.row(c);
        muteBtn = U.roundButton(c, R.drawable.ic_volume, 46, U.INK);
        muteBtn.setOnClickListener(v -> act.toggleMute());
        TextView end = U.text(c, "Terminar", 16, Color.WHITE, true);
        end.setGravity(Gravity.CENTER);
        end.setBackground(U.round(0xFFE0453A, 23));
        end.setPadding(U.px(18), 0, U.px(18), 0);
        end.setOnClickListener(v -> act.stopNavigation(true));
        navTools.addView(muteBtn);
        navTools.addView(end, U.margins(U.lp(ViewGroup.LayoutParams.WRAP_CONTENT, U.px(46)), 10, 0, 0, 0));
        navPanel.addView(navTools);
        inner.addView(navPanel, new LayoutParams(U.px(300), LayoutParams.MATCH_PARENT, Gravity.START));

        // Botones de vidrio a la derecha.
        LinearLayout btns = U.col(c);
        headingUp = act.headingUp();
        compass = new CompassView(c);
        compass.setHeadingUp(headingUp);
        compass.setOnClickListener(v -> toggleHeadingUp());
        btns.addView(compass, U.margins(U.lp(U.px(48), U.px(48)), 0, 0, 0, 10));
        ImageView layers = U.roundButton(c, R.drawable.ic_layers, 48, U.INK);
        ImageView mic = U.roundButton(c, R.drawable.ic_mic, 48, U.INK);
        ImageView search = U.roundButton(c, R.drawable.ic_search, 48, U.INK);
        ImageView center = U.roundButton(c, R.drawable.ic_my_location, 48, U.ACCENT);
        btns.addView(layers);
        btns.addView(mic, U.margins(U.lp(U.px(48), U.px(48)), 0, 10, 0, 0));
        btns.addView(search, U.margins(U.lp(U.px(48), U.px(48)), 0, 10, 0, 0));
        btns.addView(center, U.margins(U.lp(U.px(48), U.px(48)), 0, 10, 0, 0));
        layers.setOnClickListener(v -> act.chooseMap());
        mic.setOnClickListener(v -> act.voiceDestination());
        search.setOnClickListener(v -> act.askDestination());
        center.setOnClickListener(v -> recenter());
        LayoutParams rlp = new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.TOP | Gravity.END);
        rlp.setMargins(0, U.px(12), U.px(12), 0);
        inner.addView(btns, rlp);

        // Píldora "¿A dónde vamos?".
        idlePill = U.row(c);
        idlePill.setBackground(U.glassStrong(18));
        idlePill.setPadding(U.px(14), U.px(10), U.px(18), U.px(10));
        idlePill.addView(U.icon(c, R.drawable.ic_search, 22, U.ACCENT));
        LinearLayout it = U.col(c);
        it.setPadding(U.px(10), 0, 0, 0);
        it.addView(U.text(c, "¿A dónde vamos?", 17, U.INK, true));
        it.addView(U.text(c, "O mantén presionado un punto del mapa", 13, U.INK2, false));
        idlePill.addView(it);
        idlePill.setOnClickListener(v -> act.askDestination());
        LayoutParams ilp = new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.BOTTOM | Gravity.START);
        ilp.setMargins(U.px(12), 0, 0, U.px(12));
        inner.addView(idlePill, ilp);

        refreshPanels();
    }

    // ------------------------------------------------------------ estilo y capas

    void applyStyle(String key) {
        if (key.equals("gmaps") || key.equals("gsat")) {
            google.enable(key.equals("gsat"));
            mapView.setVisibility(INVISIBLE);
            if (map != null && style == null) loadStyle("liberty");
            post(() -> camera(0));
            return;
        }
        google.disable();
        mapView.setVisibility(VISIBLE);
        String name = "liberty";
        for (String[] s : STYLES) if (s[0].equals(key)) name = s[3];
        loadStyle(name);
    }

    private void loadStyle(String name) {
        if (map == null) return;
        style = null;
        map.setStyle(new Style.Builder().fromUri("https://tiles.openfreemap.org/styles/" + name), st -> {
            style = st;
            st.addImage("me-arrow", arrowBitmap());
            st.addSource(new GeoJsonSource("route"));
            st.addSource(new GeoJsonSource("results"));
            st.addSource(new GeoJsonSource("dest"));
            st.addSource(new GeoJsonSource("me"));
            st.addLayer(new LineLayer("route-casing", "route").withProperties(
                    PropertyFactory.lineColor(Color.WHITE), PropertyFactory.lineWidth(13f),
                    PropertyFactory.lineCap(Property.LINE_CAP_ROUND), PropertyFactory.lineJoin(Property.LINE_JOIN_ROUND)));
            st.addLayer(new LineLayer("route-line", "route").withProperties(
                    PropertyFactory.lineColor(Color.parseColor("#1A73E8")), PropertyFactory.lineWidth(8f),
                    PropertyFactory.lineCap(Property.LINE_CAP_ROUND), PropertyFactory.lineJoin(Property.LINE_JOIN_ROUND)));
            st.addLayer(new CircleLayer("dest-circle", "dest").withProperties(
                    PropertyFactory.circleRadius(11f), PropertyFactory.circleColor(Color.parseColor("#E0453A")),
                    PropertyFactory.circleStrokeWidth(4f), PropertyFactory.circleStrokeColor(Color.WHITE)));
            st.addLayer(new CircleLayer("res-circle", "results").withProperties(
                    PropertyFactory.circleRadius(Expression.switchCase(Expression.toBool(Expression.get("sel")), Expression.literal(17f), Expression.literal(13f))),
                    PropertyFactory.circleColor(Expression.switchCase(Expression.toBool(Expression.get("sel")),
                            Expression.color(Color.parseColor("#E0453A")), Expression.color(U.ACCENT))),
                    PropertyFactory.circleStrokeWidth(3f), PropertyFactory.circleStrokeColor(Color.WHITE)));
            st.addLayer(new SymbolLayer("res-num", "results").withProperties(
                    PropertyFactory.textField(Expression.get("n")), PropertyFactory.textColor(Color.WHITE),
                    PropertyFactory.textSize(13f), PropertyFactory.textFont(new String[]{"Noto Sans Bold"}),
                    PropertyFactory.textAllowOverlap(true), PropertyFactory.textIgnorePlacement(true)));
            st.addLayer(new CircleLayer("me-halo", "me").withProperties(
                    PropertyFactory.circleRadius(24f), PropertyFactory.circleColor(Color.parseColor("#1A73E8")),
                    PropertyFactory.circleOpacity(0.18f), PropertyFactory.circlePitchAlignment(Property.CIRCLE_PITCH_ALIGNMENT_MAP)));
            st.addLayer(new CircleLayer("me-dot", "me").withProperties(
                    PropertyFactory.circleRadius(11f), PropertyFactory.circleColor(Color.parseColor("#1A73E8")),
                    PropertyFactory.circleStrokeWidth(3.5f), PropertyFactory.circleStrokeColor(Color.WHITE)));
            st.addLayer(new SymbolLayer("me-layer", "me").withProperties(
                    PropertyFactory.iconImage("me-arrow"), PropertyFactory.iconAllowOverlap(true),
                    PropertyFactory.iconIgnorePlacement(true),
                    PropertyFactory.iconRotationAlignment(Property.ICON_ROTATION_ALIGNMENT_MAP),
                    PropertyFactory.iconPitchAlignment(Property.ICON_PITCH_ALIGNMENT_MAP),
                    PropertyFactory.iconSize(0.75f)));
            redrawAll();
        });
    }

    private static Bitmap arrowBitmap() {
        int s = 96;
        Bitmap b = Bitmap.createBitmap(s, s, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(b);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        Path a = new Path();
        a.moveTo(s / 2f, s * 0.30f);
        a.lineTo(s * 0.64f, s * 0.64f);
        a.lineTo(s / 2f, s * 0.56f);
        a.lineTo(s * 0.36f, s * 0.64f);
        a.close();
        p.setColor(Color.WHITE);
        c.drawPath(a, p);
        return b;
    }

    private void redrawAll() {
        drawMe();
        drawResults();
        drawRoute();
    }

    private void drawMe() {
        google.setMe(lat, lon, heading);
        if (style == null || Double.isNaN(lat)) return;
        GeoJsonSource s = style.getSourceAs("me");
        if (s != null) s.setGeoJson(Point.fromLngLat(lon, lat));
        if (style.getLayer("me-layer") != null)
            style.getLayer("me-layer").setProperties(PropertyFactory.iconRotate((float) heading));
    }

    private void drawResults() {
        google.setResults(results, resultSel);
        if (style == null) return;
        List<Feature> fs = new ArrayList<>();
        for (int i = 0; i < results.size(); i++) {
            Places.Place p = results.get(i);
            Feature f = Feature.fromGeometry(Point.fromLngLat(p.lon, p.lat));
            f.addStringProperty("n", String.valueOf(i + 1));
            f.addNumberProperty("i", i);
            f.addBooleanProperty("sel", i == resultSel);
            fs.add(f);
        }
        GeoJsonSource s = style.getSourceAs("results");
        if (s != null) s.setGeoJson(FeatureCollection.fromFeatures(fs));
    }

    private void drawRoute() {
        if (route != null) google.setRoute(route.pts, route.pts.get(route.pts.size() - 1));
        else google.setRoute(null, extDest);
        if (style == null) return;
        GeoJsonSource rs = style.getSourceAs("route"), ds = style.getSourceAs("dest");
        if (route == null) {
            if (rs != null) rs.setGeoJson(FeatureCollection.fromFeatures(new ArrayList<>()));
            if (ds != null) {
                if (extDest != null) ds.setGeoJson(Point.fromLngLat(extDest[1], extDest[0]));
                else ds.setGeoJson(FeatureCollection.fromFeatures(new ArrayList<>()));
            }
            return;
        }
        List<Point> pts = new ArrayList<>();
        for (double[] p : route.pts) pts.add(Point.fromLngLat(p[1], p[0]));
        if (rs != null) rs.setGeoJson(LineString.fromLngLats(pts));
        double[] last = route.pts.get(route.pts.size() - 1);
        if (ds != null) ds.setGeoJson(Point.fromLngLat(last[1], last[0]));
    }

    // ------------------------------------------------------------ ubicación y cámara

    void onLocation(Location l) {
        lat = l.getLatitude();
        lon = l.getLongitude();
        speedKmh = l.hasSpeed() ? l.getSpeed() * 3.6f : 0f;
        if (l.hasBearing() && speedKmh > 4) heading = l.getBearing();
        if (nav != null && nav.snapped != null) {
            lat = nav.snapped[0];
            lon = nav.snapped[1];
            if (speedKmh > 3 || Double.isNaN(heading)) heading = nav.heading;
        }
        drawMe();
        if (follow) camera(900);
    }

    /** Cambia entre "dirección de viaje arriba" (como Google Maps) y "norte arriba". */
    void toggleHeadingUp() {
        headingUp = !headingUp;
        act.setHeadingUp(headingUp);
        compass.setHeadingUp(headingUp);
        android.widget.Toast.makeText(getContext(), headingUp ? "El mapa gira según hacia dónde vas" : "Norte arriba", android.widget.Toast.LENGTH_SHORT).show();
        follow = true;
        camera(600);
    }

    private final Runnable refollow = () -> {
        if (!follow && (nav != null || speedKmh > 5) && !searching) {
            follow = true;
            camera(800);
        }
    };

    private void camera(int ms) {
        if (Double.isNaN(lat)) return;
        boolean navigating = nav != null || extNav != null;
        boolean moving = speedKmh > 5;
        double z = navigating ? (speedKmh > 70 ? 15.0 : speedKmh > 35 ? 16.0 : 17.0) : (speedKmh > 60 ? 15.0 : 16.0);
        double left = navPanel.getVisibility() == VISIBLE ? navPanel.getWidth() : 0;
        boolean rotate = headingUp && heading != 0;
        if (rotate) act.rotating();
        double tilt = headingUp && navigating ? 45 : 0;
        if (google.isActive()) {
            google.camera(lat, lon, z, rotate ? heading : 0, tilt, (int) left, tilt > 0 ? (int) (getHeight() * 0.35) : 0, ms);
            return;
        }
        if (map == null) return;
        CameraPosition cp = new CameraPosition.Builder().target(new LatLng(lat, lon)).zoom(z)
                .bearing(rotate ? heading : 0).tilt(tilt)
                .padding(left, tilt > 0 ? getHeight() * 0.35 : 0, 0, 0).build();
        if (ms <= 0) map.moveCamera(CameraUpdateFactory.newCameraPosition(cp));
        else map.animateCamera(CameraUpdateFactory.newCameraPosition(cp), ms);
    }

    void recenterIfFollowing() { if (follow) camera(0); }

    void recenter() {
        follow = true;
        camera(600);
    }

    // ------------------------------------------------------------ búsqueda

    void setOnPick(OnPick p) { onPick = p; }

    void setSearching(boolean s) {
        searching = s;
        if (!s) { results = new ArrayList<>(); resultSel = -1; drawResults(); }
        refreshPanels();
    }

    void showResults(List<Places.Place> list, int sel) {
        results = list;
        resultSel = sel;
        drawResults();
        if (list.isEmpty()) return;
        follow = false;
        int left = U.px(500);
        if (google.isActive()) { google.fitResults(list, sel, left); return; }
        if (map == null) return;
        if (sel >= 0 && sel < list.size()) {
            Places.Place p = list.get(sel);
            map.animateCamera(CameraUpdateFactory.newCameraPosition(new CameraPosition.Builder()
                    .target(new LatLng(p.lat, p.lon)).zoom(Math.max(15.5, map.getCameraPosition().zoom))
                    .bearing(0).tilt(0).padding(left, 0, 0, 0).build()), 600);
        } else if (list.size() > 1) {
            LatLngBounds.Builder bb = new LatLngBounds.Builder();
            for (Places.Place p : list) bb.include(new LatLng(p.lat, p.lon));
            try { map.animateCamera(CameraUpdateFactory.newLatLngBounds(bb.build(), left, 60, 60, 60), 600); } catch (Exception ignored) {}
        }
    }

    // ------------------------------------------------------------ navegación interna

    void startRoute(Route r, NavEngine n) {
        route = r;
        nav = n;
        results = new ArrayList<>();
        resultSel = -1;
        drawResults();
        drawRoute();
        follow = true;
        refreshPanels();
        showNav();
        post(() -> camera(800));
    }

    void stopRoute() {
        route = null;
        nav = null;
        drawRoute();
        refreshPanels();
        follow = true;
        camera(800);
    }

    void setMuted(boolean m) {
        muteBtn.setImageResource(m ? R.drawable.ic_volume_off : R.drawable.ic_volume);
    }

    void showNav() {
        NavEngine n = nav;
        if (n == null) return;
        Route.Maneuver m = n.nextManeuver;
        if (m != null) {
            int[] ic = NavEngine.icon(m.type);
            navIcon.setImageResource(ic[0]);
            navIcon.setScaleX(ic[1] == 1 ? -1f : 1f);
            navIcon.setImageTintList(ColorStateList.valueOf(U.ACCENT));
            navDist.setText(Route.showDist(n.distToNext > 0 ? n.distToNext : m.lengthM));
            navStreet.setText(m.text);
        }
        long arrive = System.currentTimeMillis() + (long) (n.remainingS * 1000);
        navEta.setText("Llegada " + DateFormat.getTimeInstance(DateFormat.SHORT).format(new Date(arrive)));
        navEtaSub.setText(Math.max(1, Math.round(n.remainingS / 60)) + " min · " + Route.showDist(n.remainingM));
    }

    /** Indicaciones de Google Maps o Waze si se usan por fuera. */
    void updateNav(NavListener.Nav n) {
        boolean was = extNav != null;
        extNav = n;
        if (nav != null) return;
        if (n == null && was) { extDest = null; drawRoute(); }
        if (n != null && !was) { follow = true; post(() -> camera(800)); }
        refreshPanels();
        if (n != null && !searching) {
            if (n.icon != null) {
                navIcon.setScaleX(1f);
                navIcon.setImageTintList(ColorStateList.valueOf(U.ACCENT));
                navIcon.setImageBitmap(n.icon);
            }
            navDist.setText(n.title);
            navStreet.setText(n.text);
            navEta.setText(n.sub);
            navEtaSub.setText(NavListener.WAZE.equals(n.app) ? "Waze" : "Google Maps");
        }
    }

    private void refreshPanels() {
        boolean internal = nav != null;
        boolean showNav = !searching && (internal || extNav != null);
        navPanel.setVisibility(showNav ? VISIBLE : GONE);
        navTools.setVisibility(internal || extNav != null ? VISIBLE : GONE);
        muteBtn.setVisibility(internal ? VISIBLE : GONE);
        idlePill.setVisibility(!searching && !showNav ? VISIBLE : GONE);
    }

    // ------------------------------------------------------------ ciclo de vida

    void moveTo(ViewGroup parent) {
        if (getParent() == parent) return;
        if (getParent() != null) ((ViewGroup) getParent()).removeView(this);
        parent.addView(this, new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        post(() -> { if (follow) camera(0); });
    }

    void start() { mapView.onStart(); google.start(); }
    void resume() { mapView.onResume(); google.resume(); }
    void pause() { mapView.onPause(); google.pause(); }
    void stop() { mapView.onStop(); google.stop(); }
    void lowMemory() { mapView.onLowMemory(); google.lowMemory(); }
    void destroy() { mapView.onDestroy(); google.destroy(); }

    /** Destino de una ruta que guía Google Maps en segundo plano. */
    void setExtDest(double[] d) {
        extDest = d;
        drawRoute();
        follow = true;
        camera(800);
    }
}
