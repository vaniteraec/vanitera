package ec.mao.maozapk;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.view.Gravity;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.google.android.gms.common.ConnectionResult;
import com.google.android.gms.common.GoogleApiAvailability;
import com.google.android.gms.maps.CameraUpdateFactory;
import com.google.android.gms.maps.GoogleMap;
import com.google.android.gms.maps.GoogleMapOptions;
import com.google.android.gms.maps.MapView;
import com.google.android.gms.maps.model.BitmapDescriptorFactory;
import com.google.android.gms.maps.model.CameraPosition;
import com.google.android.gms.maps.model.JointType;
import com.google.android.gms.maps.model.LatLng;
import com.google.android.gms.maps.model.LatLngBounds;
import com.google.android.gms.maps.model.Marker;
import com.google.android.gms.maps.model.MarkerOptions;
import com.google.android.gms.maps.model.Polyline;
import com.google.android.gms.maps.model.PolylineOptions;
import com.google.android.gms.maps.model.RoundCap;

import java.util.ArrayList;
import java.util.List;

/**
 * El mapa real de Google (Maps SDK) dentro de la tarjeta del mapa, con tráfico en vivo.
 * Se dibuja encima del mapa propio cuando el estilo elegido es "Google Maps".
 */
final class GoogleLayer extends FrameLayout {
    interface Host {
        void userMoved();
        void longPress(double lat, double lon);
        void pickResult(int i);
        void bearing(float b);
    }

    private final Host host;
    private MapView view;
    private GoogleMap map;
    private boolean satellite, started, resumed, active;
    private Marker me, dest;
    private Polyline casing, line;
    private final List<Marker> resMarkers = new ArrayList<>();
    private Bitmap arrow;

    // Último estado conocido para redibujar cuando el mapa termina de cargar.
    private double meLat = Double.NaN, meLon, meHeading;
    private List<double[]> routePts;
    private double[] destPt;
    private List<Places.Place> results = new ArrayList<>();
    private int resultSel = -1;
    private CameraPosition pendingCam;
    private int padL, padT;

    GoogleLayer(Context c, Host h) {
        super(c);
        host = h;
        setVisibility(GONE);
    }

    /** null si se puede usar; si no, el motivo para mostrar al usuario. */
    static String problem(Context c) {
        if (!BuildConfig.HAS_MAPS_KEY) return "Falta la clave de Google Maps en esta versión de MAOZAPK.";
        try {
            int r = GoogleApiAvailability.getInstance().isGooglePlayServicesAvailable(c);
            if (r != ConnectionResult.SUCCESS) return "Esta radio no tiene los servicios de Google Play actualizados.";
        } catch (Throwable t) {
            return "Esta radio no tiene los servicios de Google Play.";
        }
        return null;
    }

    boolean isActive() { return active; }

    void enable(boolean sat) {
        satellite = sat;
        active = true;
        setVisibility(VISIBLE);
        String why = problem(getContext());
        if (why != null) { showProblem(why); return; }
        if (view == null) {
            try {
                GoogleMapOptions o = new GoogleMapOptions()
                        .compassEnabled(false).mapToolbarEnabled(false).zoomControlsEnabled(false)
                        .tiltGesturesEnabled(false).rotateGesturesEnabled(true)
                        .camera(new CameraPosition(new LatLng(-2.1894, -79.8891), 15.5f, 0, 0));
                view = new MapView(getContext(), o);
                view.onCreate(null);
                addView(view, 0, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
                if (started) view.onStart();
                if (resumed) view.onResume();
                view.getMapAsync(this::ready);
            } catch (Throwable t) {
                android.util.Log.w("MAOZAPK", "Google Maps no disponible: " + t);
                showProblem("No se pudo abrir Google Maps en esta radio.");
                return;
            }
        }
        if (map != null) map.setMapType(satellite ? GoogleMap.MAP_TYPE_HYBRID : GoogleMap.MAP_TYPE_NORMAL);
    }

    void disable() {
        active = false;
        setVisibility(GONE);
    }

    private void showProblem(String why) {
        removeAllViews();
        view = null;
        map = null;
        setBackgroundColor(0xFFEFF3F8);
        LinearLayout box = U.col(getContext());
        box.setGravity(Gravity.CENTER_HORIZONTAL);
        box.setBackground(U.glassStrong(20));
        box.setPadding(U.px(22), U.px(18), U.px(22), U.px(18));
        TextView t = U.text(getContext(), "Google Maps", 20, U.INK, true);
        TextView s = U.text(getContext(), why + "\nToca la capa de mapas y elige otro estilo mientras tanto.", 14, U.INK2, false);
        s.setSingleLine(false);
        s.setGravity(Gravity.CENTER);
        box.addView(t);
        box.addView(s, U.margins(U.lp(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT), 0, 6, 0, 0));
        LayoutParams lp = new LayoutParams(U.px(420), LayoutParams.WRAP_CONTENT, Gravity.CENTER);
        addView(box, lp);
    }

    private void ready(GoogleMap m) {
        map = m;
        m.setMapType(satellite ? GoogleMap.MAP_TYPE_HYBRID : GoogleMap.MAP_TYPE_NORMAL);
        m.setTrafficEnabled(true);
        m.setBuildingsEnabled(true);
        m.setIndoorEnabled(false);
        m.getUiSettings().setMyLocationButtonEnabled(false);
        m.getUiSettings().setCompassEnabled(false);
        m.getUiSettings().setMapToolbarEnabled(false);
        m.getUiSettings().setTiltGesturesEnabled(false);
        m.setOnCameraMoveStartedListener(reason -> {
            if (reason == GoogleMap.OnCameraMoveStartedListener.REASON_GESTURE) host.userMoved();
        });
        m.setOnCameraMoveListener(() -> host.bearing(m.getCameraPosition().bearing));
        m.setOnMapLongClickListener(p -> host.longPress(p.latitude, p.longitude));
        m.setOnMarkerClickListener(mk -> {
            Object tag = mk.getTag();
            if (tag instanceof Integer) { host.pickResult((Integer) tag); return true; }
            return true;
        });
        m.setPadding(padL, padT, 0, 0);
        android.util.Log.i("MAOZAPK", "Google Maps listo");
        redraw();
        if (pendingCam != null) m.moveCamera(CameraUpdateFactory.newCameraPosition(pendingCam));
    }

    private void redraw() {
        setMe(meLat, meLon, meHeading);
        setRoute(routePts, destPt);
        setResults(results, resultSel);
    }

    void setMe(double lat, double lon, double heading) {
        meLat = lat; meLon = lon; meHeading = heading;
        if (map == null || Double.isNaN(lat)) return;
        LatLng p = new LatLng(lat, lon);
        if (me == null) {
            if (arrow == null) arrow = arrowBitmap();
            me = map.addMarker(new MarkerOptions().position(p).flat(true).anchor(0.5f, 0.5f)
                    .icon(BitmapDescriptorFactory.fromBitmap(arrow)).zIndex(10));
        } else me.setPosition(p);
        if (me != null) me.setRotation((float) heading);
    }

    void setRoute(List<double[]> pts, double[] d) {
        routePts = pts; destPt = d;
        if (map == null) return;
        if (casing != null) { casing.remove(); casing = null; }
        if (line != null) { line.remove(); line = null; }
        if (dest != null) { dest.remove(); dest = null; }
        if (pts != null && pts.size() > 1) {
            List<LatLng> ll = new ArrayList<>();
            for (double[] p : pts) ll.add(new LatLng(p[0], p[1]));
            casing = map.addPolyline(new PolylineOptions().addAll(ll).width(U.px(16)).color(Color.WHITE)
                    .startCap(new RoundCap()).endCap(new RoundCap()).jointType(JointType.ROUND).zIndex(1));
            line = map.addPolyline(new PolylineOptions().addAll(ll).width(U.px(10)).color(0xFF1A73E8)
                    .startCap(new RoundCap()).endCap(new RoundCap()).jointType(JointType.ROUND).zIndex(2));
        }
        if (d != null) dest = map.addMarker(new MarkerOptions().position(new LatLng(d[0], d[1])).zIndex(5));
    }

    void setResults(List<Places.Place> list, int sel) {
        results = list == null ? new ArrayList<>() : list;
        resultSel = sel;
        if (map == null) return;
        for (Marker m : resMarkers) m.remove();
        resMarkers.clear();
        for (int i = 0; i < results.size(); i++) {
            Places.Place p = results.get(i);
            Marker mk = map.addMarker(new MarkerOptions().position(new LatLng(p.lat, p.lon)).title(p.name)
                    .icon(BitmapDescriptorFactory.defaultMarker(i == sel ? BitmapDescriptorFactory.HUE_RED : BitmapDescriptorFactory.HUE_AZURE)));
            if (mk != null) { mk.setTag(i); resMarkers.add(mk); }
        }
    }

    void fitResults(List<Places.Place> list, int sel, int left) {
        if (map == null || list.isEmpty()) return;
        map.setPadding(left, 0, 0, 0);
        if (sel >= 0 && sel < list.size()) {
            Places.Place p = list.get(sel);
            map.animateCamera(CameraUpdateFactory.newCameraPosition(new CameraPosition(new LatLng(p.lat, p.lon),
                    Math.max(15.5f, map.getCameraPosition().zoom), 0, 0)), 600, null);
        } else if (list.size() > 1) {
            LatLngBounds.Builder bb = new LatLngBounds.Builder();
            for (Places.Place p : list) bb.include(new LatLng(p.lat, p.lon));
            try { map.animateCamera(CameraUpdateFactory.newLatLngBounds(bb.build(), U.px(60)), 600, null); } catch (Exception ignored) {}
        }
    }

    void camera(double lat, double lon, double zoom, double bearing, double tilt, int left, int top, int ms) {
        CameraPosition cp = new CameraPosition(new LatLng(lat, lon), (float) zoom, (float) tilt, (float) bearing);
        padL = left; padT = top;
        if (map == null) { pendingCam = cp; return; }
        map.setPadding(left, top, 0, 0);
        if (ms <= 0) map.moveCamera(CameraUpdateFactory.newCameraPosition(cp));
        else map.animateCamera(CameraUpdateFactory.newCameraPosition(cp), ms, null);
    }

    private static Bitmap arrowBitmap() {
        int s = U.px(54);
        Bitmap b = Bitmap.createBitmap(s, s, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(b);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setColor(0x331A73E8);
        c.drawCircle(s / 2f, s / 2f, s / 2f, p);
        p.setColor(Color.WHITE);
        c.drawCircle(s / 2f, s / 2f, s * 0.30f, p);
        p.setColor(0xFF1A73E8);
        c.drawCircle(s / 2f, s / 2f, s * 0.25f, p);
        Path a = new Path();
        a.moveTo(s / 2f, s * 0.31f);
        a.lineTo(s * 0.63f, s * 0.64f);
        a.lineTo(s / 2f, s * 0.56f);
        a.lineTo(s * 0.37f, s * 0.64f);
        a.close();
        p.setColor(Color.WHITE);
        c.drawPath(a, p);
        return b;
    }

    void start() { started = true; if (view != null) view.onStart(); }
    void resume() { resumed = true; if (view != null) view.onResume(); }
    void pause() { resumed = false; if (view != null) view.onPause(); }
    void stop() { started = false; if (view != null) view.onStop(); }
    void lowMemory() { if (view != null) view.onLowMemory(); }
    void destroy() { if (view != null) view.onDestroy(); }
}
