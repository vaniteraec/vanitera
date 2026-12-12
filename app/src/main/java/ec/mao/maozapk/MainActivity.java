package ec.mao.maozapk;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.bluetooth.BluetoothAdapter;
import android.content.ActivityNotFoundException;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.content.res.ColorStateList;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.location.GnssStatus;
import android.location.Location;
import android.location.LocationListener;
import android.location.LocationManager;
import android.media.AudioManager;
import android.media.MediaMetadata;
import android.media.session.MediaController;
import android.media.session.MediaSession;
import android.media.session.MediaSessionManager;
import android.media.session.PlaybackState;
import android.net.ConnectivityManager;
import android.net.NetworkInfo;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.provider.Settings;
import android.speech.RecognizerIntent;
import android.text.InputType;
import android.text.format.DateFormat;
import android.util.DisplayMetrics;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Launcher MAOZAPK: inicio, mapa, música, apps y ajustes en una sola pantalla. */
public class MainActivity extends Activity {
    private static final int REQ_LOC = 1, REQ_VOICE = 2, REQ_CAR = 3;
    private static final int P_HOME = 0, P_MAP = 1, P_MUSIC = 2, P_BT = 3, P_APPS = 4, P_SET = 5;

    private final Handler ui = new Handler(Looper.getMainLooper());
    private final ExecutorService bg = Executors.newSingleThreadExecutor();
    private SharedPreferences prefs;

    private FrameLayout pages;
    private View homePage, mapPage, musicPage, appsPage, setPage;
    private FrameLayout homeMapSlot, mapPageSlot;
    private MapCard mapCard;
    private View homeLeft, homeMini, homeStats;
    private LinearLayout homeRight;
    private FrameLayout mapArea;
    private Speaker speaker;
    private NavEngine nav;
    private Places.Place navDest;
    private long lastRouteAt;
    private boolean routing;
    private SearchPanel search;
    private FrameLayout rootFrame;
    private View sheet;
    private final LinearLayout[] navItems = new LinearLayout[6];
    private int page = P_HOME;

    // Barra superior.
    private TextView tvTrip, tvTime, tvTemp;
    private ImageView ivWifi, ivBt, ivGps;

    // Velocidad (inicio y música).
    private TextView tvSpeed, tvSpeed2, tvGpsChip, tvInfoKm, tvInfoTime, tvInfoGps, tvInfoTemp;
    private ParkedView parked, parkedMusic;
    private DriveView drive;
    private boolean driving;
    private long slowSince;
    private float demoSpeed = -1f;
    private float lastKmh;

    // Inicio: mini reproductor y tarjetas.
    private ImageView miniArt, miniPlay, mmArt, mmPlay;
    private TextView mmTitle, mmArtist;
    private View mapMusic;
    private TextView miniTitle, miniArtist, statTrip, statTripSub, statTemp, statTempSub;
    private SeekLine miniSeek;
    private Charts.Spark spark;
    private Charts.Ring ring;
    private long movingSecs;

    // Música.
    private ImageView ivArt, ivPlay;
    private TextView tvSrc, tvTitle, tvArtist, tvPos, tvDur;
    private SeekLine seek;
    private MediaSessionManager msm;
    private MediaController controller;
    private boolean mediaReady;

    // Reproductor propio.
    private static final int REQ_STORAGE = 4;
    private TextView chipLocal, chipPhone, chipBt, chipYt, tvLibTitle, tvLibStatus;
    private List<Library.Song> localSongs = new ArrayList<>(), phoneSongs = new ArrayList<>();
    private boolean phoneView;
    private ImageView ivShuffle, ivRepeat;
    private android.widget.ListView songList;
    private SongAdapter songAdapter;
    private List<Library.Song> songs = new ArrayList<>();
    private boolean scanning;

    // Apps.
    private LinearLayout appsGrid;
    private boolean appsLoaded;

    // Ajustes.
    private FloatingPlayer floatPlayer;
    private TextView tvSetFloat;
    private TextView tvSetMap, tvSetNav, tvSetNotif, tvSetLoc, tvSetHome, tvSetWork;

    // GPS.
    private LocationManager lm;
    private Location lastLoc;
    private float tripKm;
    private int satsUsed;
    private long lastFixAt;
    private long lastWeatherAt;
    private String temp = "--°C";

    private final LocationListener locListener = new LocationListener() {
        @Override public void onLocationChanged(Location l) { onLocation(l); }
        @Override public void onStatusChanged(String p, int s, Bundle b) {}
        @Override public void onProviderEnabled(String p) {}
        @Override public void onProviderDisabled(String p) {}
    };

    private final GnssStatus.Callback gnss = new GnssStatus.Callback() {
        @Override public void onSatelliteStatusChanged(GnssStatus s) {
            int n = 0;
            for (int i = 0; i < s.getSatelliteCount(); i++) if (s.usedInFix(i)) n++;
            satsUsed = n;
        }
    };

    private final Runnable tick = new Runnable() {
        @Override public void run() {
            updateStatus();
            updateProgress();
            ui.postDelayed(this, 1000);
        }
    };

    // ------------------------------------------------------------------ ciclo de vida

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        prefs = getSharedPreferences("maozapk", MODE_PRIVATE);
        if (prefs.getBoolean("rotPending", false) && !prefs.getBoolean("rotOk", false)) {
            // El mapa se cerró mientras giraba: queda en norte arriba para que nunca vuelva a pasar.
            prefs.edit().putBoolean("rotPending", false).putBoolean("headingUpV2", false).commit();
            android.util.Log.i("MAOZAPK", "giro del mapa desactivado tras un cierre");
            new Handler(Looper.getMainLooper()).postDelayed(() -> android.widget.Toast.makeText(this,
                    "El mapa quedó con el norte arriba porque esta pantalla falló al girarlo. Puedes probar de nuevo con la brújula.",
                    android.widget.Toast.LENGTH_LONG).show(), 2500);
        }
        tripKm = prefs.getFloat("trip", 0f);
        DisplayMetrics dm = new DisplayMetrics();
        getWindowManager().getDefaultDisplay().getRealMetrics(dm);
        int w = Math.max(dm.widthPixels, dm.heightPixels), h = Math.min(dm.widthPixels, dm.heightPixels);
        U.u = Math.min(w / 1280f, h / 720f);
        Net.init();
        org.maplibre.android.MapLibre.getInstance(getApplicationContext());
        floatPlayer = new FloatingPlayer(this, prefs, new FloatingPlayer.Control() {
            @Override public void key(int k) { mediaAction(k); }
            @Override public void openMusic() {
                Intent i = new Intent(MainActivity.this, MainActivity.class).setAction("ec.mao.maozapk.MUSICA")
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_REORDER_TO_FRONT);
                try { startActivity(i); } catch (Exception ignored) {}
            }
        });
        speaker = new Speaker(this);
        speaker.music = new Speaker.Music() {
            @Override public boolean pauseIfPlaying() {
                if (MusicService.active() || !btMusicPlaying()) return false;
                mediaKeyDirect(KeyEvent.KEYCODE_MEDIA_PAUSE);
                return true;
            }
            @Override public void resume() { mediaKeyDirect(KeyEvent.KEYCODE_MEDIA_PLAY); }
        };
        setContentView(buildRoot());
        loadCarPhoto();
        registerTrackReceiver();
        registerUsbReceiver();
        android.content.IntentFilter uf = new android.content.IntentFilter(USB_PERM);
        uf.addAction(android.hardware.usb.UsbManager.ACTION_USB_DEVICE_ATTACHED);
        uf.addAction(android.hardware.usb.UsbManager.ACTION_USB_DEVICE_DETACHED);
        try { registerReceiver(phoneRx, uf); } catch (Exception ignored) {}
        MusicService.onState = this::useOwnPlayer;
        NavListener.onMusic = this::useNotificationSession;
        NavListener.onChange = () -> {
            if (mapCard != null) mapCard.updateNav(NavListener.current);
            NavListener.Nav cn = NavListener.current;
            if (waitingGoogle && cn != null && NavListener.MAPS.equals(cn.app)) {
                waitingGoogle = false;
                ui.removeCallbacks(bringFront);
                ui.postDelayed(bringFront, 2500);
            }
        };
        mapCard.updateNav(NavListener.current);
        updateMusicUi();
        showPage(P_HOME);
        startGps();
        readDemo(getIntent());
        handleShared(getIntent());
    }

    /** Solo para capturas de prueba: am start --ei demo_speed 45 */
    /** Enlace o ubicación que llegó desde WhatsApp, Google Maps, Waze o "Compartir". */
    private void handleShared(Intent i) {
        if (i == null) return;
        String text = null;
        if (Intent.ACTION_VIEW.equals(i.getAction()) && i.getData() != null) text = i.getDataString();
        else if (Intent.ACTION_SEND.equals(i.getAction())) {
            CharSequence t = i.getCharSequenceExtra(Intent.EXTRA_TEXT);
            if (t != null) text = t.toString();
            String subj = i.getStringExtra(Intent.EXTRA_SUBJECT);
            if (subj != null && text != null && !text.contains(subj)) text = subj + " " + text;
        }
        if (text == null || text.trim().isEmpty()) return;
        String ft = text;
        i.setAction(Intent.ACTION_MAIN);
        i.setData(null);
        ui.postDelayed(() -> resolveShared(ft), 400);
    }

    private void resolveShared(String text) {
        if (page != P_MAP) showPageInternal(P_MAP);
        mapCard.setSearching(true);
        search.open(null, false);
        search.hideKeyboard();
        search.setStatus("LEYENDO LA UBICACIÓN…");
        bg.execute(() -> {
            LinkParser.Result r = LinkParser.parse(text);
            android.util.Log.i("MAOZAPK", "ubicación compartida: " + r.lat + "," + r.lon + " " + r.name);
            ui.post(() -> {
                if (r.hasCoords()) {
                    Places.Place p = new Places.Place();
                    p.lat = r.lat;
                    p.lon = r.lon;
                    p.name = r.name.isEmpty() ? "Ubicación compartida" : r.name;
                    p.cat = "Ubicación exacta";
                    p.detail = String.format(Locale.US, "%.5f, %.5f", r.lat, r.lon);
                    if (lastLoc != null) p.dist = Places.dist(lastLoc.getLatitude(), lastLoc.getLongitude(), p.lat, p.lon);
                    List<Places.Place> one = new ArrayList<>();
                    one.add(p);
                    search.showPlaces(one, "UBICACIÓN COMPARTIDA · TOCA IR");
                } else if (!r.name.isEmpty() && !r.name.startsWith("http")) {
                    search.open(r.name);
                } else {
                    search.setStatus("ESE ENLACE NO TRAE COORDENADAS. PIDE QUE TE ENVÍEN LA UBICACIÓN DESDE WHATSAPP O GOOGLE MAPS.");
                }
            });
        });
    }

    /** Mantener presionado el mapa: pin en ese punto con su dirección y el botón Ir. */
    void pickPoint(double la, double lo) {
        if (page != P_MAP) showPageInternal(P_MAP);
        mapCard.setSearching(true);
        search.open(null, false);
        search.hideKeyboard();
        Places.Place p = new Places.Place();
        p.lat = la;
        p.lon = lo;
        p.name = "Punto en el mapa";
        p.cat = "Punto elegido";
        p.detail = String.format(Locale.US, "%.5f, %.5f", la, lo);
        if (lastLoc != null) p.dist = Places.dist(lastLoc.getLatitude(), lastLoc.getLongitude(), la, lo);
        List<Places.Place> one = new ArrayList<>();
        one.add(p);
        search.showPlaces(one, "PUNTO ELEGIDO · TOCA IR");
        bg.execute(() -> {
            String addr = Places.reverse(la, lo);
            if (addr == null || addr.isEmpty()) return;
            ui.post(() -> {
                if (search.getVisibility() != View.VISIBLE) return;
                p.name = addr;
                search.showPlaces(one, "PUNTO ELEGIDO · TOCA IR");
            });
        });
    }

    private void readDemo(Intent i) {
        if (i != null && i.hasExtra("demo_left")) ui.postDelayed(() -> setLeftWeight(i.getFloatExtra("demo_left", 30f), true), 400);
        if (i != null && i.hasExtra("demo_style")) ui.postDelayed(() -> {
            String k = i.getStringExtra("demo_style");
            prefs.edit().putString("mapStyleV2", k).apply();
            mapCard.applyStyle(k);
        }, 400);
        if (i != null && i.hasExtra("demo_pick")) ui.postDelayed(() -> pickPoint(-2.1830, -79.8870), 600);
        if (i != null && i.hasExtra("demo_search")) {
            String q = i.getStringExtra("demo_search");
            ui.postDelayed(() -> openSearch(q), 300);
        }
        if (i != null && i.hasExtra("demo_nav")) {
            ui.postDelayed(() -> {
                Places.Place d = new Places.Place();
                d.name = "Mall del Sol";
                d.lat = -2.1554;
                d.lon = -79.8929;
                startInternalNav(d);
            }, 1500);
        }
        if (i != null && i.hasExtra("demo_choose")) {
            ui.postDelayed(this::chooseMap, 300);
        }
        if (i != null && i.hasExtra("demo_cat")) {
            ui.postDelayed(() -> openSearch(null), 300);
        }
        if (i != null && i.hasExtra("demo_speed")) {
            demoSpeed = i.getIntExtra("demo_speed", 0);
            setSpeedUi(demoSpeed);
        }
    }

    @Override
    protected void onStart() {
        super.onStart();
        mapCard.start();
        if (floatPlayer != null) floatPlayer.hide();
    }

    @Override
    protected void onStop() {
        mapCard.stop();
        // Al abrir Google Maps, Waze u otra app, queda el reproductor flotante encima.
        if (floatPlayer != null) floatPlayer.show();
        super.onStop();
    }

    @Override
    public void onLowMemory() {
        super.onLowMemory();
        mapCard.lowMemory();
    }

    @Override
    protected void onResume() {
        super.onResume();
        hideSystemBars();
        mapCard.resume();
        setupMedia();
        refreshSettings();
        ui.removeCallbacks(tick);
        ui.post(tick);
    }

    @Override
    protected void onPause() {
        super.onPause();
        mapCard.pause();
        if (prefs.getBoolean("rotPending", false)) prefs.edit().putBoolean("rotPending", false).apply();
        ui.removeCallbacks(tick);
        prefs.edit().putFloat("trip", tripKm).apply();
    }

    @Override
    protected void onDestroy() {
        NavListener.onChange = null;
        NavListener.onMusic = null;
        try { unregisterReceiver(trackRx); } catch (Exception ignored) {}
        try { unregisterReceiver(usbRx); } catch (Exception ignored) {}
        try { unregisterReceiver(phoneRx); } catch (Exception ignored) {}
        PhoneUsb.close();
        MusicService.onState = null;
        try { if (lm != null) { lm.removeUpdates(locListener); lm.unregisterGnssStatusCallback(gnss); } } catch (Exception ignored) {}
        bg.shutdownNow();
        mapCard.destroy();
        speaker.shutdown();
        super.onDestroy();
    }

    @Override
    protected void onNewIntent(Intent i) {
        super.onNewIntent(i);
        if (Intent.ACTION_VIEW.equals(i.getAction()) || Intent.ACTION_SEND.equals(i.getAction())) handleShared(i);
        else if ("ec.mao.maozapk.VOLVER".equals(i.getAction())) showPage(pageBeforeGoogle);
        else if ("ec.mao.maozapk.MUSICA".equals(i.getAction())) showPage(P_MUSIC);
        else showPage(P_HOME);
        readDemo(i);
    }

    @Override
    public void onBackPressed() {
        if (sheet != null) { closeSheet(); return; }
        if (search != null && search.getVisibility() == View.VISIBLE) { closeSearch(); return; }
        if (page != P_HOME) showPage(P_HOME);
    }

    @Override
    public void onWindowFocusChanged(boolean f) {
        super.onWindowFocusChanged(f);
        if (f) hideSystemBars();
    }

    @SuppressWarnings("deprecation")
    private void hideSystemBars() {
        getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                | View.SYSTEM_UI_FLAG_FULLSCREEN | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                | View.SYSTEM_UI_FLAG_LAYOUT_STABLE);
    }

    // ------------------------------------------------------------------ estructura

    private View buildRoot() {
        FrameLayout frame = new FrameLayout(this);
        rootFrame = frame;
        frame.addView(new SkyView(this), new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        LinearLayout root = U.col(this);
        frame.addView(root, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        root.addView(buildTopBar(), U.lp(ViewGroup.LayoutParams.MATCH_PARENT, U.px(60)));

        pages = new FrameLayout(this);
        LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f);
        plp.setMargins(U.px(18), U.px(2), U.px(18), U.px(10));
        root.addView(pages, plp);

        mapCard = new MapCard(this);
        homePage = buildHome();
        mapPage = buildMapPage();
        musicPage = buildMusic();
        appsPage = buildApps();
        setPage = buildSettings();
        for (View v : new View[]{homePage, mapPage, musicPage, appsPage, setPage}) {
            v.setVisibility(View.GONE);
            pages.addView(v, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        }

        LinearLayout.LayoutParams nlp = U.lp(ViewGroup.LayoutParams.MATCH_PARENT, U.px(76));
        nlp.setMargins(U.px(18), 0, U.px(18), U.px(14));
        root.addView(buildNavBar(), nlp);
        return frame;
    }

    private View buildTopBar() {
        LinearLayout bar = U.row(this);
        bar.setPadding(U.px(24), 0, U.px(26), 0);
        ImageView avatar = U.icon(this, R.drawable.ic_person, 36, U.ACCENT);
        int p = U.px(6);
        avatar.setPadding(p, p, p, p);
        avatar.setBackground(U.glassStrong(18));
        avatar.setOnClickListener(v -> showPage(P_SET));
        bar.addView(avatar);
        TextView brand = U.text(this, "MAO", 18, U.INK, true);
        brand.setPadding(U.px(12), 0, 0, 0);
        bar.addView(brand);
        View sp = new View(this);
        bar.addView(sp, new LinearLayout.LayoutParams(0, 1, 1f));

        bar.addView(U.icon(this, R.drawable.ic_turn, 20, U.INK2));
        tvTrip = U.text(this, "0.0 km", 18, U.INK, true);
        tvTrip.setPadding(U.px(6), 0, U.px(24), 0);
        tvTrip.setOnLongClickListener(v -> { resetTrip(); return true; });
        bar.addView(tvTrip);
        tvTime = U.text(this, "--:--", 18, U.INK, true);
        tvTime.setPadding(0, 0, U.px(24), 0);
        bar.addView(tvTime);
        ivWifi = U.icon(this, R.drawable.ic_wifi, 22, U.INK);
        bar.addView(ivWifi);
        ivBt = U.icon(this, R.drawable.ic_bluetooth, 22, U.INK);
        bar.addView(ivBt, U.margins(U.lp(U.px(22), U.px(22)), 16, 0, 0, 0));
        ivGps = U.icon(this, R.drawable.ic_nav, 21, U.INK2);
        bar.addView(ivGps, U.margins(U.lp(U.px(21), U.px(21)), 16, 0, 0, 0));
        tvTemp = U.text(this, temp, 18, U.INK, true);
        tvTemp.setPadding(U.px(22), 0, 0, 0);
        bar.addView(tvTemp);
        return bar;
    }

    private View buildNavBar() {
        LinearLayout bar = U.row(this);
        bar.setBackground(U.glass(26));
        bar.setPadding(U.px(10), U.px(9), U.px(10), U.px(9));
        String[] names = {"Inicio", "Mapa", "Música", "Bluetooth", "Apps", "Ajustes"};
        int[] icons = {R.drawable.ic_home, R.drawable.ic_place, R.drawable.ic_music, R.drawable.ic_bluetooth, R.drawable.ic_apps, R.drawable.ic_settings};
        for (int i = 0; i < 6; i++) {
            LinearLayout it = U.row(this);
            it.setGravity(Gravity.CENTER);
            it.addView(U.icon(this, icons[i], 26, U.INK2));
            TextView t = U.text(this, names[i], 19, U.INK2, true);
            t.setPadding(U.px(10), 0, 0, 0);
            it.addView(t);
            final int idx = i;
            it.setOnClickListener(v -> showPage(idx));
            LinearLayout.LayoutParams lp = U.lpw(1f);
            lp.setMargins(U.px(4), 0, U.px(4), 0);
            bar.addView(it, lp);
            navItems[i] = it;
        }
        return bar;
    }

    private void styleNav() {
        for (int i = 0; i < 6; i++) {
            boolean sel = i == page;
            LinearLayout it = navItems[i];
            it.setBackground(sel ? U.glassStrong(18) : null);
            int col = sel ? U.INK : U.INK2;
            ((ImageView) it.getChildAt(0)).setImageTintList(ColorStateList.valueOf(sel ? U.ACCENT : U.INK2));
            ((TextView) it.getChildAt(1)).setTextColor(col);
        }
    }

    private String mapApp() { return prefs.getString("mapApp", "maozapk"); }

    private void showPage(int p) { showPageInternal(p); }

    String mapStyle() { return prefs.getString("mapStyleV2", BuildConfig.HAS_MAPS_KEY ? "gmaps" : prefs.getString("mapStyle", "google")); }

    boolean headingUp() { return prefs.getBoolean("headingUpV2", true); }

    void setHeadingUp(boolean h) { prefs.edit().putBoolean("headingUpV2", h).putBoolean("rotOk", false).apply(); }

    private long rotSince;

    /** Se llama cada vez que el mapa gira. Tras 20 s girando sin problemas queda confirmado. */
    void rotating() {
        if (prefs.getBoolean("rotOk", false)) return;
        long now = System.currentTimeMillis();
        if (!prefs.getBoolean("rotPending", false)) {
            rotSince = now;
            prefs.edit().putBoolean("rotPending", true).commit();
        } else if (rotSince > 0 && now - rotSince > 20000) {
            prefs.edit().putBoolean("rotPending", false).putBoolean("rotOk", true).apply();
            android.util.Log.i("MAOZAPK", "giro del mapa confirmado");
        }
    }

    private void showPageInternal(int p) {
        if (p == P_BT) {
            openBluetoothApp();
            return;
        }
        if (p != P_MAP) closeSearch();
        page = p;
        boolean mapFull = p == P_MAP;
        homePage.setVisibility(p == P_HOME || mapFull ? View.VISIBLE : View.GONE);
        mapPage.setVisibility(View.GONE);
        homeLeft.setVisibility(mapFull ? View.GONE : View.VISIBLE);
        homeMini.setVisibility(mapFull ? View.GONE : View.VISIBLE);
        if (mapMusic != null) mapMusic.setVisibility(mapFull ? View.VISIBLE : View.GONE);
        if (splitHandle != null) splitHandle.setVisibility(mapFull ? View.GONE : View.VISIBLE);
        homeStats.setVisibility(mapFull ? View.GONE : View.VISIBLE);
        LinearLayout.LayoutParams hrl = (LinearLayout.LayoutParams) homeRight.getLayoutParams();
        hrl.leftMargin = mapFull ? 0 : U.px(14);
        hrl.weight = 100f - leftW;
        homeRight.setLayoutParams(hrl);
        musicPage.setVisibility(p == P_MUSIC ? View.VISIBLE : View.GONE);
        appsPage.setVisibility(p == P_APPS ? View.VISIBLE : View.GONE);
        setPage.setVisibility(p == P_SET ? View.VISIBLE : View.GONE);
        mapCard.moveTo(homeMapSlot);
        if (p == P_APPS && !appsLoaded) loadApps();
        if (p == P_MUSIC) { setupMedia(); useOwnPlayer(); if (!phoneView && localSongs.isEmpty()) rescan(true); }
        if (p == P_SET) refreshSettings();
        styleNav();
    }

    // ------------------------------------------------------------------ páginas

    private View buildHome() {
        LinearLayout home = U.row(this);
        home.setGravity(Gravity.NO_GRAVITY);

        // Izquierda: velocidad + carro (detenido) o carretera (en marcha).
        FrameLayout left = new FrameLayout(this);
        left.setBackground(U.glass(28));
        left.setClipToOutline(true);
        LinearLayout sp = U.col(this);
        sp.setGravity(Gravity.CENTER_HORIZONTAL);
        sp.setPadding(0, U.px(18), 0, 0);
        TextView cap = U.text(this, "VELOCIDAD", 13, U.ACCENT, true);
        cap.setLetterSpacing(0.25f);
        sp.addView(cap, U.lp(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        LinearLayout num = U.row(this);
        num.setGravity(Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        tvSpeed = U.text(this, "0", 104, U.INK, true);
        tvSpeed.setTypeface(android.graphics.Typeface.create("sans-serif-light", android.graphics.Typeface.NORMAL));
        num.addView(tvSpeed);
        TextView unit = U.text(this, "km/h", 22, U.INK2, false);
        unit.setPadding(U.px(8), 0, 0, U.px(16));
        num.addView(unit);
        sp.addView(num, U.lp(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        tvGpsChip = U.text(this, "Buscando GPS", 14, U.INK, true);
        tvGpsChip.setBackground(U.glassStrong(12));
        tvGpsChip.setPadding(U.px(12), U.px(6), U.px(12), U.px(6));
        sp.addView(tvGpsChip, U.margins(U.lp(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT), 0, 4, 0, 0));

        parked = new ParkedView(this);
        drive = new DriveView(this);
        drive.setVisibility(View.GONE);
        FrameLayout.LayoutParams stage = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
        stage.topMargin = U.px(190);
        FrameLayout.LayoutParams stage2 = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
        stage2.topMargin = U.px(200);
        left.addView(drive, stage2);
        FrameLayout.LayoutParams pk = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
        pk.setMargins(U.px(20), U.px(232), U.px(20), U.px(4));
        left.addView(parked, pk);
        left.addView(sp, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP));
        homeLeft = left;
        home.addView(left, U.lpw(43f));

        // Derecha: mapa, reproductor y dos tarjetas.
        LinearLayout right = U.col(this);
        homeMapSlot = new FrameLayout(this);
        mapArea = new FrameLayout(this);
        mapArea.addView(homeMapSlot, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        right.addView(mapArea, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        mapMusic = buildMapMusic();
        FrameLayout.LayoutParams mml = new FrameLayout.LayoutParams(U.px(470), U.px(78), Gravity.BOTTOM | Gravity.END);
        mml.setMargins(0, 0, U.px(84), U.px(16));
        mapArea.addView(mapMusic, mml);
        mapMusic.setVisibility(View.GONE);
        homeMini = buildMiniPlayer();
        right.addView(homeMini, U.margins(U.lp(ViewGroup.LayoutParams.MATCH_PARENT, U.px(92)), 0, 12, 0, 0));
        LinearLayout stats = U.row(this);
        stats.setGravity(Gravity.NO_GRAVITY);
        stats.addView(buildTripCard(), U.lpw(1f));
        LinearLayout.LayoutParams s2 = U.lpw(1f);
        s2.leftMargin = U.px(12);
        stats.addView(buildGpsCard(), s2);
        homeStats = stats;
        right.addView(stats, U.margins(U.lp(ViewGroup.LayoutParams.MATCH_PARENT, U.px(92)), 0, 12, 0, 0));
        homeRight = right;
        LinearLayout.LayoutParams rl = U.lpw(57f);
        rl.leftMargin = U.px(14);
        home.addView(right, rl);

        // Agarradera para deslizar el mapa hacia la izquierda y achicar el panel del carro.
        splitHandle = buildSplitHandle(home);
        FrameLayout.LayoutParams hl = new FrameLayout.LayoutParams(U.px(26), U.px(110), Gravity.START | Gravity.CENTER_VERTICAL);
        mapArea.addView(splitHandle, hl);
        home.post(() -> setLeftWeight(prefs.getFloat("leftW", 43f), false));
        return home;
    }

    private View buildMiniPlayer() {
        FrameLayout card = new FrameLayout(this);
        card.setBackground(U.glass(22));
        LinearLayout row = U.row(this);
        row.setPadding(U.px(14), U.px(10), U.px(18), U.px(14));
        miniArt = new ImageView(this);
        miniArt.setBackground(U.round(0x803F7BEA, 14));
        miniArt.setClipToOutline(true);
        miniArt.setScaleType(ImageView.ScaleType.CENTER_CROP);
        row.addView(miniArt, U.lp(U.px(62), U.px(62)));
        LinearLayout t = U.col(this);
        t.setPadding(U.px(14), 0, U.px(8), 0);
        miniTitle = U.text(this, "Sin música sonando", 19, U.INK, true);
        miniArtist = U.text(this, "Toca para abrir el reproductor", 14, U.INK2, false);
        t.addView(miniTitle);
        t.addView(miniArtist, U.margins(U.lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT), 0, 5, 0, 0));
        row.addView(t, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        ImageView prev = U.icon(this, R.drawable.ic_prev, 34, U.INK);
        miniPlay = U.icon(this, R.drawable.ic_play, 44, U.INK);
        ImageView next = U.icon(this, R.drawable.ic_next, 34, U.INK);
        row.addView(prev);
        row.addView(miniPlay, U.margins(U.lp(U.px(44), U.px(44)), 20, 0, 20, 0));
        row.addView(next);
        prev.setOnClickListener(v -> mediaAction(KeyEvent.KEYCODE_MEDIA_PREVIOUS));
        next.setOnClickListener(v -> mediaAction(KeyEvent.KEYCODE_MEDIA_NEXT));
        miniPlay.setOnClickListener(v -> mediaAction(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE));
        card.addView(row, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        miniSeek = new SeekLine(this);
        miniSeek.thin = true;
        FrameLayout.LayoutParams sl = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, U.px(8), Gravity.BOTTOM);
        sl.setMargins(U.px(16), 0, U.px(16), U.px(6));
        card.addView(miniSeek, sl);
        card.setOnClickListener(v -> showPage(P_MUSIC));
        return card;
    }

    /** Reproductor pequeño encima del mapa grande (pestaña Mapa) para cambiar de canción sin salir. */
    private View buildMapMusic() {
        LinearLayout row = U.row(this);
        row.setBackground(U.glassStrong(20));
        row.setElevation(U.px(6));
        row.setPadding(U.px(10), U.px(8), U.px(12), U.px(8));
        mmArt = new ImageView(this);
        mmArt.setBackground(U.round(0x803F7BEA, 12));
        mmArt.setClipToOutline(true);
        mmArt.setImageResource(R.drawable.ic_music);
        mmArt.setImageTintList(ColorStateList.valueOf(Color.WHITE));
        int mp = U.px(13);
        mmArt.setPadding(mp, mp, mp, mp);
        row.addView(mmArt, U.lp(U.px(58), U.px(58)));
        LinearLayout t = U.col(this);
        t.setPadding(U.px(12), 0, U.px(6), 0);
        mmTitle = U.text(this, "Sin música sonando", 16, U.INK, true);
        mmTitle.setSingleLine(true);
        mmTitle.setEllipsize(android.text.TextUtils.TruncateAt.END);
        mmArtist = U.text(this, "Bluetooth", 13, U.INK2, false);
        mmArtist.setSingleLine(true);
        mmArtist.setEllipsize(android.text.TextUtils.TruncateAt.END);
        t.addView(mmTitle);
        t.addView(mmArtist, U.margins(U.lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT), 0, 3, 0, 0));
        row.addView(t, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        ImageView prev = U.icon(this, R.drawable.ic_prev, 34, U.INK);
        mmPlay = U.icon(this, R.drawable.ic_play, 40, U.INK);
        ImageView next = U.icon(this, R.drawable.ic_next, 34, U.INK);
        int pad = U.px(8);
        for (ImageView b : new ImageView[]{prev, mmPlay, next}) b.setPadding(pad, pad, pad, pad);
        row.addView(prev, U.lp(U.px(54), U.px(54)));
        row.addView(mmPlay, U.margins(U.lp(U.px(58), U.px(58)), 4, 0, 4, 0));
        row.addView(next, U.lp(U.px(54), U.px(54)));
        prev.setOnClickListener(v -> mediaAction(KeyEvent.KEYCODE_MEDIA_PREVIOUS));
        next.setOnClickListener(v -> mediaAction(KeyEvent.KEYCODE_MEDIA_NEXT));
        mmPlay.setOnClickListener(v -> mediaAction(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE));
        row.setOnClickListener(v -> showPage(P_MUSIC));
        return row;
    }

    private View splitHandle;
    private float leftW = 43f;
    static final float LEFT_MIN = 27f, LEFT_MAX = 43f;

    private View buildSplitHandle(View home) {
        View h = new View(this) {
            final android.graphics.Paint gp = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
            @Override protected void onDraw(android.graphics.Canvas c) {
                gp.setColor(0x995A6B85);
                float cx = getWidth() / 2f, r = U.px(2.2f);
                for (int k = -2; k <= 2; k++) c.drawCircle(cx, getHeight() / 2f + k * U.px(9), r, gp);
            }
        };
        h.setBackground(U.glassStrong(13));
        h.setElevation(U.px(4));
        h.setContentDescription("Deslizar para agrandar el mapa");
        final float[] st = new float[3];
        h.setOnTouchListener((v, e) -> {
            switch (e.getActionMasked()) {
                case android.view.MotionEvent.ACTION_DOWN:
                    st[0] = e.getRawX(); st[1] = leftW; st[2] = 0;
                    v.getParent().requestDisallowInterceptTouchEvent(true);
                    return true;
                case android.view.MotionEvent.ACTION_MOVE: {
                    float dx = e.getRawX() - st[0];
                    st[2] = Math.max(st[2], Math.abs(dx));
                    if (st[2] > U.px(8)) setLeftWeight(st[1] + dx / Math.max(1, home.getWidth()) * 100f, false);
                    return true;
                }
                case android.view.MotionEvent.ACTION_UP:
                case android.view.MotionEvent.ACTION_CANCEL:
                    if (st[2] <= U.px(8)) setLeftWeight(leftW > (LEFT_MIN + LEFT_MAX) / 2 ? LEFT_MIN : LEFT_MAX, true);
                    else setLeftWeight(leftW, true);
                    return true;
            }
            return false;
        });
        return h;
    }

    /** Ancho del panel del carro (en % del ancho); el carro y la velocidad se adaptan sin cortarse. */
    private void setLeftWeight(float w, boolean save) {
        leftW = Math.max(LEFT_MIN, Math.min(LEFT_MAX, w));
        if (homeLeft == null || homeRight == null) return;
        LinearLayout.LayoutParams l = (LinearLayout.LayoutParams) homeLeft.getLayoutParams();
        LinearLayout.LayoutParams r = (LinearLayout.LayoutParams) homeRight.getLayoutParams();
        l.weight = leftW;
        r.weight = 100f - leftW;
        homeLeft.setLayoutParams(l);
        homeRight.setLayoutParams(r);
        float f = 0.78f + 0.22f * (leftW - LEFT_MIN) / (LEFT_MAX - LEFT_MIN);
        if (tvSpeed != null) tvSpeed.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, U.px(104 * f));
        if (save) prefs.edit().putFloat("leftW", leftW).apply();
        if (mapCard != null) mapCard.post(mapCard::recenterIfFollowing);
    }

    private View buildTripCard() {
        LinearLayout c = U.row(this);
        c.setBackground(U.glass(22));
        c.setPadding(U.px(18), U.px(12), U.px(16), U.px(12));
        LinearLayout t = U.col(this);
        statTrip = U.text(this, "0.0 km", 28, U.INK, true);
        statTripSub = U.text(this, "Viaje de hoy", 13, U.INK2, false);
        t.addView(statTrip);
        t.addView(statTripSub, U.margins(U.lp(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT), 0, 6, 0, 0));
        c.addView(t, new LinearLayout.LayoutParams(U.px(150), ViewGroup.LayoutParams.WRAP_CONTENT));
        spark = new Charts.Spark(this);
        c.addView(spark, U.margins(new LinearLayout.LayoutParams(0, U.px(52), 1f), 14, 0, 0, 0));
        c.setOnLongClickListener(v -> { resetTrip(); return true; });
        return c;
    }

    private View buildGpsCard() {
        LinearLayout c = U.row(this);
        c.setBackground(U.glass(22));
        c.setPadding(U.px(18), U.px(12), U.px(14), U.px(12));
        LinearLayout t = U.col(this);
        statTemp = U.text(this, "--°C", 28, U.INK, true);
        statTempSub = U.text(this, "Guayaquil", 13, U.INK2, false);
        t.addView(statTemp);
        t.addView(statTempSub, U.margins(U.lp(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT), 0, 6, 0, 0));
        c.addView(t, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        ring = new Charts.Ring(this);
        c.addView(ring, U.lp(U.px(64), U.px(64)));
        return c;
    }

    private View buildMapPage() {
        FrameLayout pg = new FrameLayout(this);
        mapPageSlot = new FrameLayout(this);
        pg.addView(mapPageSlot, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        search = new SearchPanel(this, new SearchPanel.Host() {
            @Override public double[] here() {
                return lastLoc != null ? new double[]{lastLoc.getLatitude(), lastLoc.getLongitude()} : new double[]{-2.1894, -79.8891};
            }
            @Override public void go(Places.Place p) { navigateTo(p); }
            @Override public void goText(String t) { closeSearch(); navigateToText(t); }
            @Override public void showOnMap(List<Places.Place> list, int sel) { mapCard.showResults(list, sel); }
            @Override public void voice() { voiceDestination(); }
            @Override public void resolveText(String t) { resolveShared(t); }
            @Override public void close() { closeSearch(); }
            @Override public List<String> recents() { return MainActivity.this.recents(); }
            @Override public String place(String key) { return prefs.getString(key, null); }
        });
        search.setVisibility(View.GONE);
        FrameLayout.LayoutParams sl = new FrameLayout.LayoutParams(U.px(480), ViewGroup.LayoutParams.MATCH_PARENT, Gravity.START);
        sl.setMargins(U.px(14), U.px(14), 0, U.px(14));
        mapArea.addView(search, sl);
        mapCard.setOnPick(i -> search.selectFromMap(i));
        return pg;
    }

    void openSearch(String query) {
        if (page != P_MAP) showPageInternal(P_MAP);
        mapCard.setSearching(true);
        search.open(query);
    }

    private void closeSearch() {
        if (search == null || search.getVisibility() != View.VISIBLE) return;
        search.hideKeyboard();
        search.setVisibility(View.GONE);
        mapCard.setSearching(false);
        mapCard.recenter();
    }

    private boolean openApp(String pkg) {
        Intent i = getPackageManager().getLaunchIntentForPackage(pkg);
        if (i != null && launch(i)) return true;
        if (!launch(new Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=" + pkg))))
            launch(new Intent(Intent.ACTION_VIEW, Uri.parse("https://play.google.com/store/apps/details?id=" + pkg)));
        return false;
    }

    /** Hoja de vidrio: cambia el estilo de ESTE mapa (no abre otras apps). */
    void chooseMap() {
        closeSheet();
        FrameLayout scrim = new FrameLayout(this);
        scrim.setBackgroundColor(0x66203048);
        scrim.setOnClickListener(v -> closeSheet());
        LinearLayout card = U.col(this);
        card.setBackground(U.glassStrong(28));
        card.setPadding(U.px(26), U.px(20), U.px(26), U.px(16));
        card.setClickable(true);
        card.addView(U.text(this, "Estilo del mapa", 24, U.INK, true));
        TextView sub = U.text(this, "Cambia el mapa aquí mismo, sin abrir otra app. Google Maps y Google satélite muestran el mapa real de Google con tráfico.", 15, U.INK2, false);
        sub.setSingleLine(false);
        card.addView(sub, U.margins(U.lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT), 0, 6, 0, 8));
        int[] colors = {0xFF1A73E8, 0xFF3C6E47, 0xFF1E8E3E, 0xFF8FA3BF, 0xFFF2A33A, 0xFF2B3445};
        for (int k = 0; k < MapCard.STYLES.length; k++) {
            String[] st = MapCard.STYLES[k];
            styleOption(card, st[0], st[1], st[2], colors[k]);
        }
        LinearLayout ext = U.row(this);
        ext.setGravity(Gravity.CENTER_VERTICAL);
        ext.addView(U.text(this, "Abrir aparte:", 15, U.INK2, false));
        TextView gm = U.text(this, "Google Maps", 15, U.ACCENT, true);
        gm.setPadding(U.px(14), U.px(10), U.px(10), U.px(10));
        gm.setOnClickListener(v -> { closeSheet(); openApp(NavListener.MAPS); });
        TextView wz = U.text(this, "Waze", 15, U.ACCENT, true);
        wz.setPadding(U.px(10), U.px(10), U.px(10), U.px(10));
        wz.setOnClickListener(v -> { closeSheet(); openApp(NavListener.WAZE); });
        ext.addView(gm);
        ext.addView(wz);
        card.addView(ext, U.margins(U.lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT), 4, 6, 0, 0));
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(U.px(640), ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER);
        scrim.addView(card, lp);
        rootFrame.addView(scrim, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        sheet = scrim;
    }

    private void styleOption(LinearLayout card, String key, String title, String desc, int color) {
        boolean cur = key.equals(mapStyle());
        LinearLayout r = U.row(this);
        r.setPadding(U.px(12), U.px(10), U.px(14), U.px(10));
        r.setBackground(cur ? U.roundStroke(0xE6FFFFFF, 18, 0xFF9FBDF2) : null);
        ImageView ic = U.icon(this, R.drawable.ic_layers, 46, Color.WHITE);
        int p = U.px(11);
        ic.setPadding(p, p, p, p);
        ic.setBackground(U.round(color, 14));
        r.addView(ic);
        LinearLayout t = U.col(this);
        t.setPadding(U.px(16), 0, U.px(8), 0);
        t.addView(U.text(this, title, 19, U.INK, true));
        t.addView(U.text(this, desc, 14, U.INK2, false));
        r.addView(t, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        if (cur) r.addView(U.icon(this, R.drawable.ic_check, 28, U.ACCENT));
        r.setOnClickListener(v -> {
            closeSheet();
            prefs.edit().putString("mapStyleV2", key).apply();
            mapCard.applyStyle(key);
            refreshSettings();
        });
        card.addView(r, U.margins(U.lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT), 0, 4, 0, 0));
    }

    private void closeSheet() {
        if (sheet != null) { rootFrame.removeView(sheet); sheet = null; }
    }

    private void navigateTo(Places.Place p) {
        saveRecent(p.name);
        closeSearch();
        String mode = navMode();
        if ("gbg".equals(mode)) { googleBackground(p); return; }
        if (!"maozapk".equals(mode)) { externalNav(p.lat, p.lon, p.name, "waze".equals(mode)); return; }
        startInternalNav(p);
    }

    private String navMode() { return prefs.getString("navModeV2", "gbg"); }

    /**
     * Google Maps guía en segundo plano (sus rutas y su voz) y MAOZAPK vuelve al frente
     * mostrando sus indicaciones sobre el mapa.
     */
    private boolean waitingGoogle;
    private int pageBeforeGoogle = P_HOME;
    private final Runnable bringFront = () -> {
        waitingGoogle = false;
        Intent i = new Intent(this, MainActivity.class);
        i.setAction("ec.mao.maozapk.VOLVER");
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_REORDER_TO_FRONT | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        try { startActivity(i); } catch (Exception ignored) {}
    };

    private void googleBackground(Places.Place p) {
        if (!installed(NavListener.MAPS)) { startInternalNav(p); return; }
        if (nav != null) stopNavigation(false);
        pageBeforeGoogle = page == P_MAP ? P_MAP : P_HOME;
        mapCard.setExtDest(new double[]{p.lat, p.lon});
        String ll = String.format(Locale.US, "%.6f,%.6f", p.lat, p.lon);
        Intent i = new Intent(Intent.ACTION_VIEW, Uri.parse("google.navigation:q=" + ll + "&mode=d"));
        i.setPackage(NavListener.MAPS);
        if (!launch(i)) { startInternalNav(p); return; }
        android.util.Log.i("MAOZAPK", "Google Maps guía en segundo plano hacia " + p.name);
        waitingGoogle = true;
        ui.removeCallbacks(bringFront);
        ui.postDelayed(bringFront, 15000);
        if (!notifAllowed())
            Toast.makeText(this, "Activa el acceso a notificaciones en Ajustes para ver las indicaciones de Google aquí", Toast.LENGTH_LONG).show();
    }

    private void externalNav(double la, double lo, String name, boolean waze) {
        String ll = String.format(Locale.US, "%.6f,%.6f", la, lo);
        Intent i;
        if (waze && installed(NavListener.WAZE)) {
            i = new Intent(Intent.ACTION_VIEW, Uri.parse("https://waze.com/ul?ll=" + ll + "&navigate=yes"));
            i.setPackage(NavListener.WAZE);
        } else {
            i = new Intent(Intent.ACTION_VIEW, Uri.parse("google.navigation:q=" + ll));
            if (installed(NavListener.MAPS)) i.setPackage(NavListener.MAPS);
        }
        if (!launch(i)) Toast.makeText(this, "No se pudo abrir la app de mapas", Toast.LENGTH_LONG).show();
    }

    /** Navegación con voz dentro del launcher. */
    private void startInternalNav(Places.Place p) {
        android.util.Log.i("MAOZAPK", "navegar a " + p.name + " desde " + lastLoc);
        double[] here = lastLoc != null ? new double[]{lastLoc.getLatitude(), lastLoc.getLongitude()} : null;
        if (here == null) { Toast.makeText(this, "Esperando señal GPS para calcular la ruta…", Toast.LENGTH_LONG).show(); return; }
        navDest = p;
        if (page != P_MAP) showPageInternal(P_MAP);
        requestRoute(here[0], here[1], lastLoc.hasBearing() && lastLoc.getSpeed() > 2 ? lastLoc.getBearing() : -1, false);
    }

    private void requestRoute(double la, double lo, double bearing, boolean reroute) {
        if (routing || navDest == null) return;
        routing = true;
        lastRouteAt = SystemClock.elapsedRealtime();
        if (!reroute) Toast.makeText(this, "Calculando ruta a " + navDest.name + "…", Toast.LENGTH_SHORT).show();
        Places.Place d = navDest;
        bg.execute(() -> {
            Route r = null;
            String err = null;
            try { r = Route.request(la, lo, d.lat, d.lon, bearing); } catch (Exception e) { err = e.toString(); }
            android.util.Log.i("MAOZAPK", "ruta: " + (r != null ? r.maneuvers.size() + " maniobras, " + Math.round(r.totalM) + " m" : "error " + err));
            Route fr = r;
            String fe = err;
            ui.post(() -> {
                routing = false;
                if (navDest != d) return;
                if (fr == null) {
                    if (!reroute) {
                        Toast.makeText(this, "No se pudo calcular la ruta. Revisa la conexión Wi-Fi e intenta otra vez.", Toast.LENGTH_LONG).show();
                        navDest = null;
                    }
                    return;
                }
                fr.destName = d.name;
                if (!reroute && !speaker.hasSpanish())
                    Toast.makeText(this, "La radio no tiene voz en español: instala \"Google Text-to-Speech\" para escuchar las indicaciones.", Toast.LENGTH_LONG).show();
                nav = new NavEngine(fr, speaker::say);
                mapCard.startRoute(fr, nav);
                if (lastLoc != null) { nav.update(lastLoc); mapCard.onLocation(lastLoc); mapCard.showNav(); }
            });
        });
        if (reroute) speaker.say("Recalculando.");
    }

    void stopNavigation(boolean byUser) {
        if (nav == null && byUser && NavListener.current != null) {
            waitingGoogle = false;
            ui.removeCallbacks(bringFront);
            if (!NavListener.exitNav()) openNavApp();
            mapCard.setExtDest(null);
            Toast.makeText(this, "Navegación terminada", Toast.LENGTH_SHORT).show();
            return;
        }
        mapCard.setExtDest(null);
        nav = null;
        navDest = null;
        speaker.stop();
        mapCard.stopRoute();
        if (byUser) Toast.makeText(this, "Navegación terminada", Toast.LENGTH_SHORT).show();
    }

    void toggleMute() {
        speaker.muted = !speaker.muted;
        if (speaker.muted) speaker.stop();
        mapCard.setMuted(speaker.muted);
        Toast.makeText(this, speaker.muted ? "Voz silenciada" : "Voz activada", Toast.LENGTH_SHORT).show();
    }

    /** Casa, Trabajo o un texto: busca la dirección y arranca la ruta. */
    private void navigateToText(String text) {
        Toast.makeText(this, "Buscando " + text + "…", Toast.LENGTH_SHORT).show();
        double[] h = lastLoc != null ? new double[]{lastLoc.getLatitude(), lastLoc.getLongitude()} : new double[]{-2.1894, -79.8891};
        bg.execute(() -> {
            List<Places.Place> r;
            try { r = Places.search(text, h[0], h[1]); } catch (Exception e) { r = new ArrayList<>(); }
            List<Places.Place> fr = r;
            ui.post(() -> {
                if (fr.isEmpty()) { openSearch(text); return; }
                Places.Place p = fr.get(0);
                p.name = text;
                navigateTo(p);
            });
        });
    }

    private View buildMusic() {
        LinearLayout pg = U.row(this);
        pg.setGravity(Gravity.NO_GRAVITY);
        pg.setPadding(0, U.px(6), 0, U.px(10));

        // Reproductor.
        LinearLayout player = U.col(this);
        player.setBackground(U.glass(28));
        player.setPadding(U.px(26), U.px(20), U.px(26), U.px(20));
        LinearLayout head = U.row(this);
        chipLocal = chip("Memoria USB", v -> showSource(false));
        chipPhone = chip("Teléfono (cable)", v -> connectPhone(true));
        chipBt = chip("Bluetooth", v -> openBluetoothMusic());
        TextView chipSp = chip("Spotify", v -> openSpotify());
        chipYt = chip("YouTube", v -> openYouTube());
        head.addView(chipLocal);
        for (TextView ch : new TextView[]{chipPhone, chipBt, chipSp, chipYt}) {
            head.addView(ch, U.margins(U.lp(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT), 8, 0, 0, 0));
        }
        android.widget.HorizontalScrollView hsv = new android.widget.HorizontalScrollView(this);
        hsv.setHorizontalScrollBarEnabled(false);
        hsv.addView(head);
        player.addView(hsv);

        LinearLayout body = U.row(this);
        player.addView(body, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        ivArt = new ImageView(this);
        ivArt.setScaleType(ImageView.ScaleType.CENTER_CROP);
        ivArt.setBackground(U.glassStrong(22));
        ivArt.setClipToOutline(true);
        body.addView(ivArt, U.margins(U.lp(U.px(190), U.px(190)), 0, 0, 24, 0));

        LinearLayout info = U.col(this);
        tvSrc = U.text(this, "", 15, U.INK2, false);
        tvTitle = U.text(this, "Sin música sonando", 28, U.INK, true);
        tvArtist = U.text(this, "", 18, U.INK2, false);
        info.addView(tvSrc);
        info.addView(tvTitle, U.margins(U.lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT), 0, 8, 0, 6));
        info.addView(tvArtist);
        seek = new SeekLine(this);
        seek.setOnSeek(f -> {
            if (controller != null && controller.getMetadata() != null) {
                long d = controller.getMetadata().getLong(MediaMetadata.METADATA_KEY_DURATION);
                if (d > 0) controller.getTransportControls().seekTo((long) (d * f));
            }
        });
        info.addView(seek, U.margins(U.lp(ViewGroup.LayoutParams.MATCH_PARENT, U.px(32)), 0, 18, 0, 0));
        LinearLayout times = U.row(this);
        tvPos = U.text(this, "0:00", 14, U.INK2, false);
        tvDur = U.text(this, "0:00", 14, U.INK2, false);
        times.addView(tvPos, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        times.addView(tvDur);
        info.addView(times);
        body.addView(info, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        LinearLayout ctr = U.row(this);
        ctr.setGravity(Gravity.CENTER);
        ivShuffle = U.roundButton(this, R.drawable.ic_shuffle, 50, U.INK2);
        ImageView prev = U.roundButton(this, R.drawable.ic_prev, 62, U.INK);
        ivPlay = U.roundButton(this, R.drawable.ic_play, 82, U.INK);
        ImageView next = U.roundButton(this, R.drawable.ic_next, 62, U.INK);
        ivRepeat = U.roundButton(this, R.drawable.ic_repeat, 50, U.ACCENT);
        ctr.addView(ivShuffle);
        ctr.addView(prev, U.margins(U.lp(U.px(62), U.px(62)), 26, 0, 0, 0));
        ctr.addView(ivPlay, U.margins(U.lp(U.px(82), U.px(82)), 20, 0, 20, 0));
        ctr.addView(next);
        ctr.addView(ivRepeat, U.margins(U.lp(U.px(50), U.px(50)), 26, 0, 0, 0));
        prev.setOnClickListener(v -> mediaAction(KeyEvent.KEYCODE_MEDIA_PREVIOUS));
        next.setOnClickListener(v -> mediaAction(KeyEvent.KEYCODE_MEDIA_NEXT));
        ivPlay.setOnClickListener(v -> mediaAction(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE));
        ivShuffle.setOnClickListener(v -> { MusicService.shuffle = !MusicService.shuffle; tintModes(); });
        ivRepeat.setOnClickListener(v -> { MusicService.repeat = !MusicService.repeat; tintModes(); });
        player.addView(ctr, U.margins(U.lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT), 0, 10, 0, 0));
        pg.addView(player, U.lpw(56f));

        // Biblioteca: memoria USB e interna.
        LinearLayout lib = U.col(this);
        lib.setBackground(U.glass(28));
        lib.setPadding(U.px(18), U.px(18), U.px(18), U.px(12));
        LinearLayout lh = U.row(this);
        tvLibTitle = U.text(this, "MIS CANCIONES", 16, U.INK, true);
        tvLibTitle.setLetterSpacing(0.05f);
        lh.addView(tvLibTitle, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView refresh = U.text(this, "Actualizar", 15, U.ACCENT, true);
        refresh.setPadding(U.px(12), U.px(6), U.px(4), U.px(6));
        refresh.setOnClickListener(v -> { if (phoneView) { phoneSongs = new ArrayList<>(); PhoneUsb.close(); connectPhone(true); } else rescan(true); });
        lh.addView(refresh);
        lib.addView(lh);
        tvLibStatus = U.text(this, "", 15, U.INK2, false);
        tvLibStatus.setSingleLine(false);
        lib.addView(tvLibStatus, U.margins(U.lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT), 0, 8, 0, 4));
        songList = new android.widget.ListView(this);
        songList.setDivider(null);
        songList.setSelector(new android.graphics.drawable.ColorDrawable(0));
        songList.setVerticalScrollBarEnabled(false);
        songAdapter = new SongAdapter();
        songList.setAdapter(songAdapter);
        songList.setOnItemClickListener((parent, v, pos, id) -> MusicService.play(this, songs, pos));
        lib.addView(songList, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        LinearLayout.LayoutParams llp = U.lpw(44f);
        llp.leftMargin = U.px(14);
        pg.addView(lib, llp);

        // Vistas que ya no se muestran aquí pero se siguen actualizando.
        tvSpeed2 = U.text(this, "0", 10, U.INK, false);
        parkedMusic = new ParkedView(this);
        tvInfoKm = U.text(this, "", 10, U.INK, false);
        tvInfoGps = U.text(this, "", 10, U.INK, false);
        tvInfoTime = U.text(this, "", 10, U.INK, false);
        tvInfoTemp = U.text(this, "", 10, U.INK, false);
        tintModes();
        return pg;
    }

    private TextView chip(String t, View.OnClickListener l) {
        TextView c = U.text(this, t, 16, U.INK, true);
        c.setBackground(U.glass(16));
        c.setPadding(U.px(16), U.px(9), U.px(16), U.px(9));
        c.setOnClickListener(l);
        return c;
    }

    private void tintModes() {
        if (ivShuffle == null) return;
        ivShuffle.setImageTintList(ColorStateList.valueOf(MusicService.shuffle ? U.ACCENT : 0xFF9AA7B6));
        ivRepeat.setImageTintList(ColorStateList.valueOf(MusicService.repeat ? U.ACCENT : 0xFF9AA7B6));
    }

    private void markChips(boolean ignored) {
        chipLocal.setBackground(!phoneView ? U.round(U.ACCENT, 16) : U.glass(16));
        chipLocal.setTextColor(!phoneView ? Color.WHITE : U.INK);
        chipPhone.setBackground(phoneView ? U.round(U.ACCENT, 16) : U.glass(16));
        chipPhone.setTextColor(phoneView ? Color.WHITE : U.INK);
    }

    /** Cambia la lista entre memoria USB/interna y teléfono por cable. */
    private void showSource(boolean phone) {
        phoneView = phone;
        songs = phone ? phoneSongs : localSongs;
        songAdapter.notifyDataSetChanged();
        markChips(false);
        if (phone) {
            tvLibTitle.setText("TELÉFONO · " + phoneSongs.size());
            if (phoneSongs.isEmpty()) tvLibStatus.setText(PhoneUsb.connected() ? "No encontré canciones en el teléfono." : "Conecta el teléfono por cable USB.");
            else tvLibStatus.setText(PhoneUsb.name + " por cable · toca una canción");
        } else {
            tvLibTitle.setText("MEMORIA USB · " + localSongs.size());
            if (localSongs.isEmpty()) rescan(true);
            else {
                int usb = 0;
                for (Library.Song x : localSongs) if (x.usb) usb++;
                tvLibStatus.setText(usb + " en memoria USB · " + (localSongs.size() - usb) + " en la radio");
            }
        }
    }

    private static final String USB_PERM = "ec.mao.maozapk.USB_PERMISSION";

    private void connectPhone(boolean ask) {
        android.hardware.usb.UsbManager um = getSystemService(android.hardware.usb.UsbManager.class);
        showSource(true);
        if (PhoneUsb.connected() && !phoneSongs.isEmpty()) return;
        android.hardware.usb.UsbDevice d = PhoneUsb.find(um);
        if (d == null) {
            tvLibStatus.setText("No veo el teléfono. Conéctalo por cable USB y en el teléfono elige \u201cTransferencia de archivos\u201d (Android Auto o Samsung DeX deben estar desactivados para ese cable).");
            return;
        }
        if (!um.hasPermission(d)) {
            if (!ask) return;
            tvLibStatus.setText("Acepta el permiso en la pantalla para leer la música del teléfono…");
            int fl = android.os.Build.VERSION.SDK_INT >= 31 ? 0x02000000 : 0;
            um.requestPermission(d, android.app.PendingIntent.getBroadcast(this, 9, new Intent(USB_PERM).setPackage(getPackageName()), fl));
            return;
        }
        tvLibStatus.setText("Leyendo canciones del teléfono… (la primera vez puede tardar un minuto)");
        bg.execute(() -> {
            boolean ok = PhoneUsb.open(getApplicationContext(), d);
            List<Library.Song> list = ok ? PhoneUsb.listAudio() : new ArrayList<>();
            ui.post(() -> {
                phoneSongs = list;
                if (!ok) tvLibStatus.setText("No se pudo abrir el teléfono. En el teléfono baja la barra de notificaciones, toca \u201cUSB\u201d y elige \u201cTransferencia de archivos\u201d. Luego toca otra vez Teléfono.");
                if (phoneView) showSource(true);
                if (!ok) tvLibStatus.setText("No se pudo abrir el teléfono. En el teléfono elige \u201cTransferencia de archivos\u201d en la notificación USB y toca otra vez \u201cTeléfono (cable)\u201d.");
            });
        });
    }

    private final android.content.BroadcastReceiver phoneRx = new android.content.BroadcastReceiver() {
        @Override
        public void onReceive(Context c, Intent i) {
            String a = i.getAction();
            if (USB_PERM.equals(a)) {
                if (i.getBooleanExtra(android.hardware.usb.UsbManager.EXTRA_PERMISSION_GRANTED, false)) connectPhone(false);
                else tvLibStatus.setText("Permiso rechazado. Toca \u201cTeléfono (cable)\u201d para intentar de nuevo.");
            } else if (android.hardware.usb.UsbManager.ACTION_USB_DEVICE_DETACHED.equals(a)) {
                PhoneUsb.close();
                phoneSongs = new ArrayList<>();
                if (phoneView) showSource(true);
            } else if (android.hardware.usb.UsbManager.ACTION_USB_DEVICE_ATTACHED.equals(a)) {
                ui.postDelayed(() -> {
                    if (PhoneUsb.find(getSystemService(android.hardware.usb.UsbManager.class)) != null)
                        Toast.makeText(c, "Teléfono conectado por cable: abre Música > Teléfono (cable)", Toast.LENGTH_LONG).show();
                }, 2000);
            }
        }
    };

    private void openSpotify() {
        Intent i = getPackageManager().getLaunchIntentForPackage("com.spotify.music");
        if (i != null && launch(i)) return;
        if (!launch(new Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=com.spotify.music"))))
            launch(new Intent(Intent.ACTION_VIEW, Uri.parse("https://play.google.com/store/apps/details?id=com.spotify.music")));
    }

    // ---- biblioteca de canciones

    private boolean storageAllowed() {
        String perm = android.os.Build.VERSION.SDK_INT >= 33 ? "android.permission.READ_MEDIA_AUDIO" : Manifest.permission.READ_EXTERNAL_STORAGE;
        return checkSelfPermission(perm) == PackageManager.PERMISSION_GRANTED;
    }

    private void rescan(boolean ask) {
        if (!storageAllowed()) {
            tvLibStatus.setText("Toca \"Actualizar\" y permite el acceso a la música para ver tus canciones de la memoria USB.");
            if (ask) {
                String perm = android.os.Build.VERSION.SDK_INT >= 33 ? "android.permission.READ_MEDIA_AUDIO" : Manifest.permission.READ_EXTERNAL_STORAGE;
                requestPermissions(new String[]{perm}, REQ_STORAGE);
            }
            return;
        }
        if (scanning) return;
        scanning = true;
        tvLibStatus.setText("Buscando canciones en la memoria USB…");
        bg.execute(() -> {
            List<Library.Song> found = Library.scan(getApplicationContext());
            ui.post(() -> {
                scanning = false;
                localSongs = found;
                if (phoneView) return;
                songs = found;
                songAdapter.notifyDataSetChanged();
                int usb = 0;
                for (Library.Song x : found) if (x.usb) usb++;
                tvLibTitle.setText("MEMORIA USB · " + found.size());
                tvLibStatus.setText(found.isEmpty()
                        ? "No encontré canciones. Conecta una memoria USB con música (MP3, M4A, FLAC, WAV) y toca Actualizar."
                        : usb + " en memoria USB · " + (found.size() - usb) + " en la radio");
            });
        });
    }

    private final android.content.BroadcastReceiver usbRx = new android.content.BroadcastReceiver() {
        @Override
        public void onReceive(Context c, Intent i) {
            if (Intent.ACTION_MEDIA_MOUNTED.equals(i.getAction())) {
                Toast.makeText(c, "Memoria USB conectada: buscando canciones", Toast.LENGTH_SHORT).show();
            }
            ui.postDelayed(() -> rescan(false), 1500);
        }
    };

    private void registerUsbReceiver() {
        android.content.IntentFilter f = new android.content.IntentFilter();
        f.addAction(Intent.ACTION_MEDIA_MOUNTED);
        f.addAction(Intent.ACTION_MEDIA_UNMOUNTED);
        f.addAction(Intent.ACTION_MEDIA_REMOVED);
        f.addAction(Intent.ACTION_MEDIA_SCANNER_FINISHED);
        f.addDataScheme("file");
        try { registerReceiver(usbRx, f); } catch (Exception ignored) {}
    }

    /** Usa la sesión del reproductor propio cuando está activo. */
    private void useOwnPlayer() {
        MediaSession.Token t = MusicService.token;
        if (t != null && MusicService.active()) {
            if (controller == null || !t.equals(controller.getSessionToken())) {
                if (controller != null) { try { controller.unregisterCallback(mediaCb); } catch (Exception ignored) {} }
                controller = new MediaController(this, t);
                controller.registerCallback(mediaCb, ui);
            }
        }
        markChips(MusicService.active());
        updateMusicUi();
        if (songAdapter != null) songAdapter.notifyDataSetChanged();
    }

    private void openBluetoothMusic() { openBluetoothApp(); }

    /** Pausa o reanuda la música Bluetooth (para que se escuche la voz de navegación). */
    private void mediaKeyDirect(int key) {
        MediaController c = controller;
        if (c != null && !isStockMusic(c.getPackageName()) && !getPackageName().equals(c.getPackageName())) {
            if (key == KeyEvent.KEYCODE_MEDIA_PAUSE) c.getTransportControls().pause(); else c.getTransportControls().play();
            return;
        }
        if (!sendKeyToBt(key)) {
            AudioManager am = getSystemService(AudioManager.class);
            am.dispatchMediaKeyEvent(new KeyEvent(KeyEvent.ACTION_DOWN, key));
            am.dispatchMediaKeyEvent(new KeyEvent(KeyEvent.ACTION_UP, key));
        }
    }

    private void openYouTube() {
        for (String pkg : new String[]{"com.google.android.apps.youtube.music", "com.google.android.youtube"}) {
            Intent i = getPackageManager().getLaunchIntentForPackage(pkg);
            if (i != null && launch(i)) return;
        }
        launch(new Intent(Intent.ACTION_VIEW, Uri.parse("https://m.youtube.com")));
    }

    private final class SongAdapter extends android.widget.BaseAdapter {
        @Override public int getCount() { return songs.size(); }
        @Override public Object getItem(int i) { return songs.get(i); }
        @Override public long getItemId(int i) { return i; }

        @Override
        public View getView(int i, View cv, ViewGroup parent) {
            LinearLayout row;
            if (cv instanceof LinearLayout) row = (LinearLayout) cv;
            else {
                row = U.row(MainActivity.this);
                row.setPadding(U.px(10), U.px(9), U.px(10), U.px(9));
                ImageView ic = U.icon(MainActivity.this, R.drawable.ic_music, 38, Color.WHITE);
                int p = U.px(9);
                ic.setPadding(p, p, p, p);
                row.addView(ic);
                LinearLayout t = U.col(MainActivity.this);
                t.setPadding(U.px(12), 0, U.px(8), 0);
                t.addView(U.text(MainActivity.this, "", 17, U.INK, true));
                t.addView(U.text(MainActivity.this, "", 13, U.INK2, false));
                row.addView(t, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
                row.addView(U.text(MainActivity.this, "", 13, U.INK2, false));
            }
            Library.Song s = songs.get(i);
            Library.Song now = MusicService.current();
            boolean cur = MusicService.active() && now != null && now.path.equals(s.path);
            ImageView ic = (ImageView) row.getChildAt(0);
            ic.setBackground(U.round(cur ? U.ACCENT : (s.usb ? 0xFF6F8FC4 : 0xFF9AAAC0), 19));
            LinearLayout t = (LinearLayout) row.getChildAt(1);
            TextView tt = (TextView) t.getChildAt(0);
            tt.setText(s.title);
            tt.setTextColor(cur ? U.ACCENT : U.INK);
            ((TextView) t.getChildAt(1)).setText((s.artist.isEmpty() ? "" : s.artist + " · ") + (s.phone ? "Teléfono · " : s.usb ? "USB · " : "") + s.folder);
            ((TextView) row.getChildAt(2)).setText(s.duration > 0 ? mmss(s.duration) : "");
            row.setBackground(cur ? U.roundStroke(0xCCFFFFFF, 16, 0xFFA9C4F2) : null);
            return row;
        }
    }

    private View buildApps() {
        ScrollView sv = new ScrollView(this);
        sv.setVerticalScrollBarEnabled(false);
        FrameLayout card = new FrameLayout(this);
        card.setBackground(U.glass(28));
        card.setPadding(U.px(20), U.px(16), U.px(20), U.px(16));
        appsGrid = U.col(this);
        card.addView(appsGrid);
        sv.addView(card);
        FrameLayout wrap = new FrameLayout(this);
        wrap.setPadding(0, U.px(6), 0, U.px(10));
        wrap.addView(sv);
        return wrap;
    }

    private View buildSettings() {
        ScrollView sv = new ScrollView(this);
        LinearLayout list = U.col(this);
        list.setBackground(U.glass(28));
        list.setPadding(U.px(28), U.px(12), U.px(28), U.px(12));
        sv.addView(list);

        tvSetNav = setRow(list, "Rutas con voz", "", "Cambiar", v -> toggleNavApp());
        tvSetFloat = setRow(list, "Reproductor flotante", "", "Configurar", v -> {
            if (!FloatingPlayer.allowed(this)) { launch(FloatingPlayer.permissionIntent(this)); return; }
            floatPlayer.setEnabled(!floatPlayer.enabled());
            refreshSettings();
        });
        tvSetNotif = setRow(list, "Indicaciones en el mapa y control de música", "", "Dar permiso", v -> openNotifAccess());
        tvSetLoc = setRow(list, "Permiso de ubicación (GPS)", "", "Dar permiso", v -> requestLocation());
        setRow(list, "Imagen del carro", "Por defecto: tu Chevrolet Sail. Puedes usar otra foto (PNG sin fondo)", "Elegir foto", v -> pickCarPhoto());
        setRow(list, "Volver a la foto del Sail", "Quita la foto elegida", "Restablecer", v -> clearCarPhoto());
        tvSetHome = setRow(list, "Casa", "", "Editar", v -> editPlace("home", "Dirección de tu casa"));
        tvSetWork = setRow(list, "Trabajo", "", "Editar", v -> editPlace("work", "Dirección de tu trabajo"));
        setRow(list, "Kilómetros del viaje", "También puedes mantener presionado el contador de arriba", "Reiniciar", v -> resetTrip());
        setRow(list, "Apps ocultas", "Mantén presionada una app en Apps para ocultarla", "Mostrar todas", v -> {
            prefs.edit().putStringSet("hidden", new java.util.HashSet<>()).apply();
            appsLoaded = false;
            Toast.makeText(this, "Todas las apps vuelven a aparecer", Toast.LENGTH_SHORT).show();
        });
        tvSetMap = setRow(list, "Mapa", "", "Cambiar", v -> chooseMap());
        setRow(list, "Pantalla de inicio", "Elige MAOZAPK y toca \"Siempre\"", "Elegir", v -> openHomeSettings());
        setRow(list, "Ajustes de Android", "Wi-Fi, Bluetooth, pantalla, sonido", "Abrir", v -> launch(new Intent(Settings.ACTION_SETTINGS)));
        setRow(list, "MAOZAPK 3.1", "Launcher liviano para la radio del Chevrolet Sail", null, null);

        FrameLayout wrap = new FrameLayout(this);
        wrap.setPadding(0, U.px(6), 0, U.px(10));
        wrap.addView(sv);
        return wrap;
    }

    private TextView setRow(LinearLayout list, String title, String sub, String btn, View.OnClickListener l) {
        LinearLayout r = U.row(this);
        r.setPadding(0, U.px(14), 0, U.px(14));
        LinearLayout t = U.col(this);
        t.addView(U.text(this, title, 21, U.INK, true));
        TextView s = U.text(this, sub, 16, U.INK2, false);
        s.setPadding(0, U.px(5), 0, 0);
        t.addView(s);
        r.addView(t, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        if (btn != null) {
            TextView b = U.text(this, btn, 18, Color.WHITE, true);
            b.setBackground(U.round(U.ACCENT, 14));
            b.setPadding(U.px(22), U.px(12), U.px(22), U.px(12));
            b.setOnClickListener(l);
            r.addView(b);
        }
        list.addView(r);
        View line = new View(this);
        line.setBackgroundColor(0x80FFFFFF);
        list.addView(line, U.lp(ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, U.px(1))));
        return s;
    }

    private void refreshSettings() {
        if (tvSetNav == null) return;
        String sty = mapStyle(), styName = "Estilo Google";
        for (String[] st : MapCard.STYLES) if (st[0].equals(sty)) styName = st[1];
        tvSetMap.setText(styName);
        String nm = navMode();
        tvSetNav.setText("gbg".equals(nm) ? "Google Maps en segundo plano: sus rutas y su voz, viendo MAOZAPK (recomendado)"
                : "waze".equals(nm) ? "Se abre Waze aparte" : "maps".equals(nm) ? "Se abre Google Maps aparte" : "Rutas propias de MAOZAPK con voz");
        boolean notif = notifAllowed();
        tvSetNotif.setText(notif ? "Activado" : "Desactivado: la tarjeta verde y los controles de música no funcionarán");
        tvSetNotif.setTextColor(notif ? U.GREEN : U.ORANGE);
        boolean fa = FloatingPlayer.allowed(this), fe = floatPlayer.enabled();
        tvSetFloat.setText(!fa ? "Falta permiso \"Mostrar sobre otras apps\": toca Configurar y actívalo para MAOZAPK"
                : fe ? "Activado: encima de Google Maps, Waze y otras apps para cambiar la música (toca Configurar para apagarlo)"
                : "Apagado (toca Configurar para encenderlo)");
        tvSetFloat.setTextColor(fa && fe ? U.GREEN : U.ORANGE);
        boolean loc = checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED;
        tvSetLoc.setText(loc ? "Activado" : "Desactivado: no se verá la velocidad ni tu posición");
        tvSetLoc.setTextColor(loc ? U.GREEN : U.ORANGE);
        tvSetHome.setText(prefs.getString("home", "Sin guardar"));
        tvSetWork.setText(prefs.getString("work", "Sin guardar"));
    }

    // ------------------------------------------------------------------ GPS y estado

    private void startGps() {
        if (checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
            requestLocation();
            return;
        }
        lm = getSystemService(LocationManager.class);
        try {
            lm.requestLocationUpdates(LocationManager.GPS_PROVIDER, 1000, 0, locListener, Looper.getMainLooper());
            lm.registerGnssStatusCallback(gnss);
            Location l = lm.getLastKnownLocation(LocationManager.GPS_PROVIDER);
            if (l == null) l = lm.getLastKnownLocation(LocationManager.NETWORK_PROVIDER);
            if (l != null) mapCard.onLocation(l);
        } catch (SecurityException | IllegalArgumentException ignored) {
        }
    }

    private void requestLocation() {
        requestPermissions(new String[]{Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION}, REQ_LOC);
    }

    @Override
    public void onRequestPermissionsResult(int code, String[] p, int[] r) {
        super.onRequestPermissionsResult(code, p, r);
        if (code == REQ_STORAGE) rescan(false);
        if (code == REQ_LOC && checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED) {
            startGps();
        }
        refreshSettings();
    }

    // Muchas radios entregan la posición sin rumbo ni velocidad: se calculan aquí.
    private Location rawPrev;
    private float derivedBearing = -1f;

    private Location enrich(Location l) {
        Location out = new Location(l);
        if (rawPrev == null) { rawPrev = l; return out; }
        float d = rawPrev.distanceTo(l);
        long dt = l.getTime() - rawPrev.getTime();
        if (dt <= 0) dt = (l.getElapsedRealtimeNanos() - rawPrev.getElapsedRealtimeNanos()) / 1_000_000L;
        boolean noSpeed = !l.hasSpeed() || l.getSpeed() == 0f;
        if (noSpeed && dt > 0 && d > 2 && d < 400) out.setSpeed(d / (dt / 1000f));
        boolean goodFix = !l.hasAccuracy() || l.getAccuracy() < 30;
        if (d >= 7 && goodFix) {
            float b = rawPrev.bearingTo(l);
            derivedBearing = b < 0 ? b + 360 : b;
            rawPrev = l;
        } else if (dt > 15000 && d < 3) {
            rawPrev = l;
        }
        boolean noBearing = !l.hasBearing() || (l.getBearing() == 0f && derivedBearing >= 0);
        if (noBearing && derivedBearing >= 0) out.setBearing(derivedBearing);
        return out;
    }

    private void onLocation(Location l) {
        l = enrich(l);
        lastFixAt = SystemClock.elapsedRealtime();
        float kmh = l.hasSpeed() ? l.getSpeed() * 3.6f : 0f;
        if (kmh < 2f) kmh = 0f;
        if (demoSpeed < 0) setSpeedUi(kmh);
        if (lastLoc != null && l.hasAccuracy() && l.getAccuracy() < 30 && kmh > 3) {
            float d = lastLoc.distanceTo(l);
            if (d < 200) tripKm += d / 1000f;
        }
        lastLoc = l;
        if (nav != null) {
            boolean off = nav.update(l);
            mapCard.onLocation(l);
            mapCard.showNav();
            if (nav.arrived) ui.postDelayed(() -> stopNavigation(false), 4000);
            else if (off && SystemClock.elapsedRealtime() - lastRouteAt > 10000)
                requestRoute(l.getLatitude(), l.getLongitude(), l.hasBearing() ? l.getBearing() : -1, true);
        } else {
            mapCard.onLocation(l);
        }
        long now = SystemClock.elapsedRealtime();
        if (lastWeatherAt == 0 || now - lastWeatherAt > 30 * 60 * 1000L) {
            lastWeatherAt = now;
            fetchWeather(l.getLatitude(), l.getLongitude());
        }
    }

    private void setSpeedUi(float kmh) {
        lastKmh = kmh;
        String s = String.valueOf(Math.round(kmh));
        tvSpeed.setText(s);
        tvSpeed2.setText(s);
        long now = SystemClock.elapsedRealtime();
        if (kmh > 6f) {
            slowSince = 0;
            if (!driving) setDriving(true);
            drive.setSpeed(kmh);
        } else if (driving) {
            drive.setSpeed(kmh);
            if (kmh < 2f) {
                if (slowSince == 0) slowSince = now;
                else if (now - slowSince > 4000) setDriving(false);
            }
        }
    }

    /** Cambia con un fundido entre el carro detenido y la carretera. */
    private void setDriving(boolean d) {
        driving = d;
        View in = d ? drive : parked, out = d ? parked : drive;
        in.setAlpha(0f);
        in.setVisibility(View.VISIBLE);
        in.animate().alpha(1f).setDuration(500).start();
        out.animate().alpha(0f).setDuration(500).withEndAction(() -> {
            out.setVisibility(View.GONE);
            out.setAlpha(1f);
        }).start();
        if (!d) drive.stop(); else drive.setSpeed(lastKmh);
    }

    private void updateStatus() {
        String time = DateFormat.getTimeFormat(this).format(new Date());
        tvTime.setText(time);
        tvInfoTime.setText(time);
        String km = String.format(Locale.US, "%.1f km", tripKm);
        tvTrip.setText(km);
        tvInfoKm.setText(km);
        tvTemp.setText(temp);
        tvInfoTemp.setText(temp);

        boolean fix = lastFixAt > 0 && SystemClock.elapsedRealtime() - lastFixAt < 5000;
        ivGps.setImageTintList(ColorStateList.valueOf(fix ? U.GREEN : U.ORANGE));
        String chip = fix ? "GPS  ·  " + satsUsed + " satélites" : "Buscando GPS…";
        tvGpsChip.setText(chip);
        tvGpsChip.setTextColor(fix ? U.GREEN : U.ORANGE);
        tvInfoGps.setText(fix ? "GPS ✓" : "GPS …");
        if (!fix && demoSpeed < 0) setSpeedUi(0f);
        if (lastKmh > 3f) movingSecs++;
        spark.add(lastKmh);
        statTrip.setText(km);
        statTripSub.setText(movingSecs < 60 ? "Viaje de hoy" : "Viaje · " + (movingSecs / 60) + " min en marcha");
        statTemp.setText(temp);
        statTempSub.setText(fix ? "GPS · " + satsUsed + " satélites" : "Guayaquil · buscando GPS");
        ring.set(fix ? Math.min(1f, satsUsed / 12f) : 0.05f, fix ? String.valueOf(satsUsed) : "…", fix ? U.GREEN : U.ORANGE);

        boolean wifi = false;
        try {
            ConnectivityManager cm = getSystemService(ConnectivityManager.class);
            NetworkInfo ni = cm.getActiveNetworkInfo();
            wifi = ni != null && ni.isConnected() && ni.getType() == ConnectivityManager.TYPE_WIFI;
        } catch (Exception ignored) {}
        ivWifi.setImageTintList(ColorStateList.valueOf(wifi ? U.INK : 0xFFB5BEC8));
        boolean bt = false;
        try {
            BluetoothAdapter ba = BluetoothAdapter.getDefaultAdapter();
            bt = ba != null && ba.isEnabled();
        } catch (Exception ignored) {}
        ivBt.setImageTintList(ColorStateList.valueOf(bt ? U.INK : 0xFFB5BEC8));
    }

    private void resetTrip() {
        tripKm = 0f;
        prefs.edit().putFloat("trip", 0f).apply();
        updateStatus();
        Toast.makeText(this, "Kilómetros del viaje en cero", Toast.LENGTH_SHORT).show();
    }

    private void fetchWeather(double lat, double lon) {
        bg.execute(() -> {
            HttpURLConnection c = null;
            try {
                URL url = new URL(String.format(Locale.US,
                        "https://api.open-meteo.com/v1/forecast?latitude=%.3f&longitude=%.3f&current=temperature_2m", lat, lon));
                c = (HttpURLConnection) url.openConnection();
                c.setConnectTimeout(8000);
                c.setReadTimeout(8000);
                InputStream in = c.getInputStream();
                ByteArrayOutputStream out = new ByteArrayOutputStream();
                byte[] buf = new byte[2048];
                int n;
                while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
                double t = new JSONObject(out.toString("UTF-8")).getJSONObject("current").getDouble("temperature_2m");
                temp = Math.round(t) + "°C";
            } catch (Exception e) {
                lastWeatherAt = SystemClock.elapsedRealtime() - 25 * 60 * 1000L; // reintenta en 5 min
            } finally {
                if (c != null) c.disconnect();
            }
        });
    }

    // ------------------------------------------------------------------ navegación

    boolean isWaze() { return "waze".equals(navMode()); }

    private boolean installed(String pkg) {
        try { getPackageManager().getPackageInfo(pkg, 0); return true; } catch (Exception e) { return false; }
    }

    private void toggleNavApp() {
        String m = navMode();
        String n = "gbg".equals(m) ? "maozapk" : "maozapk".equals(m) ? "maps" : "maps".equals(m) ? "waze" : "gbg";
        prefs.edit().putString("navModeV2", n).apply();
        refreshSettings();
    }

    void openNavApp() {
        String pkg = isWaze() ? NavListener.WAZE : NavListener.MAPS;
        NavListener.Nav n = NavListener.current;
        if (n != null) pkg = n.app;
        Intent i = getPackageManager().getLaunchIntentForPackage(pkg);
        if (i == null) i = getPackageManager().getLaunchIntentForPackage(NavListener.MAPS);
        if (i == null) { Toast.makeText(this, "Instala Google Maps en la radio", Toast.LENGTH_LONG).show(); return; }
        launch(i);
    }

    void startNavigation(String dest) {
        dest = dest.trim();
        if (dest.isEmpty()) return;
        saveRecent(dest);
        Intent i;
        if (isWaze() && installed(NavListener.WAZE)) {
            i = new Intent(Intent.ACTION_VIEW, Uri.parse("https://waze.com/ul?q=" + Uri.encode(dest) + "&navigate=yes"));
            i.setPackage(NavListener.WAZE);
        } else if (installed(NavListener.MAPS)) {
            i = new Intent(Intent.ACTION_VIEW, Uri.parse("google.navigation:q=" + Uri.encode(dest)));
            i.setPackage(NavListener.MAPS);
        } else {
            i = new Intent(Intent.ACTION_VIEW, Uri.parse("geo:0,0?q=" + Uri.encode(dest)));
        }
        if (!launch(i)) Toast.makeText(this, "Instala Google Maps o Waze en la radio", Toast.LENGTH_LONG).show();
    }

    void voiceDestination() {
        Intent i = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
        i.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);
        i.putExtra(RecognizerIntent.EXTRA_LANGUAGE, "es-EC");
        i.putExtra(RecognizerIntent.EXTRA_PROMPT, "¿A dónde vamos?");
        try {
            startActivityForResult(i, REQ_VOICE);
        } catch (ActivityNotFoundException e) {
            Toast.makeText(this, "La radio no tiene dictado por voz. Escribe el destino.", Toast.LENGTH_LONG).show();
            askDestination();
        }
    }

    void askDestination() { openSearch(null); }

    private List<String> recents() {
        List<String> out = new ArrayList<>();
        String s = prefs.getString("recents", "");
        for (String r : s.split("\n")) if (!r.trim().isEmpty()) out.add(r);
        return out;
    }

    private void saveRecent(String d) {
        List<String> r = recents();
        r.remove(d);
        r.add(0, d);
        while (r.size() > 6) r.remove(r.size() - 1);
        prefs.edit().putString("recents", android.text.TextUtils.join("\n", r)).apply();
    }

    private void editPlace(String key, String title) {
        EditText et = new EditText(this);
        et.setSingleLine(true);
        et.setText(prefs.getString(key, ""));
        FrameLayout f = new FrameLayout(this);
        f.setPadding(U.px(28), U.px(10), U.px(28), 0);
        f.addView(et);
        new AlertDialog.Builder(this).setTitle(title).setView(f)
                .setPositiveButton("Guardar", (d, w) -> {
                    String v = et.getText().toString().trim();
                    if (v.isEmpty()) prefs.edit().remove(key).apply(); else prefs.edit().putString(key, v).apply();
                    refreshSettings();
                })
                .setNegativeButton("Cancelar", null).show();
    }

    @Override
    protected void onActivityResult(int code, int result, Intent data) {
        super.onActivityResult(code, result, data);
        if (result != RESULT_OK || data == null) return;
        if (code == REQ_VOICE) {
            ArrayList<String> r = data.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS);
            if (r != null && !r.isEmpty()) openSearch(r.get(0));
        } else if (code == REQ_CAR && data.getData() != null) {
            saveCarPhoto(data.getData());
        }
    }

    // ------------------------------------------------------------------ música

    private boolean notifAllowed() {
        String s = Settings.Secure.getString(getContentResolver(), "enabled_notification_listeners");
        return s != null && s.contains(getPackageName());
    }

    private void openNotifAccess() {
        if (!launch(new Intent("android.settings.ACTION_NOTIFICATION_LISTENER_SETTINGS"))) {
            launch(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + getPackageName())));
        }
    }

    private final MediaSessionManager.OnActiveSessionsChangedListener sessions = this::pickController;

    private final MediaController.Callback mediaCb = new MediaController.Callback() {
        @Override public void onPlaybackStateChanged(PlaybackState s) { updateMusicUi(); }
        @Override public void onMetadataChanged(MediaMetadata m) { updateMusicUi(); }
        @Override public void onSessionDestroyed() { controller = null; setupMediaAgain(); useNotificationSession(); }
    };

    private void setupMediaAgain() { mediaReady = false; setupMedia(); }

    private void setupMedia() {
        if (mediaReady || !notifAllowed()) return;
        try {
            msm = getSystemService(MediaSessionManager.class);
            ComponentName cn = new ComponentName(this, NavListener.class);
            msm.addOnActiveSessionsChangedListener(sessions, cn, ui);
            pickController(msm.getActiveSessions(cn));
            mediaReady = true;
        } catch (SecurityException ignored) {
        }
    }

    private void pickController(List<MediaController> list) {
        MediaController best = null;
        if (list != null) {
            List<MediaController> ok = new ArrayList<>();
            for (MediaController c : list) if (!isStockMusic(c.getPackageName())) ok.add(c);
            for (MediaController c : ok) {
                PlaybackState s = c.getPlaybackState();
                if (isBtSession(c.getPackageName()) && s != null && s.getState() == PlaybackState.STATE_PLAYING) { best = c; break; }
            }
            if (best == null) for (MediaController c : ok) {
                PlaybackState s = c.getPlaybackState();
                if (s != null && s.getState() == PlaybackState.STATE_PLAYING) { best = c; break; }
            }
            if (best == null) for (MediaController c : ok) if (isBtSession(c.getPackageName())) { best = c; break; }
            if (best == null && !ok.isEmpty()) best = ok.get(0);
        }
        if (controller != null) {
            try { controller.unregisterCallback(mediaCb); } catch (Exception ignored) {}
        }
        controller = best;
        if (controller != null) controller.registerCallback(mediaCb, ui);
        if (MusicService.active()) {
            PlaybackState ps = best == null ? null : best.getPlaybackState();
            boolean otherPlaying = ps != null && ps.getState() == PlaybackState.STATE_PLAYING
                    && !best.getPackageName().equals(getPackageName());
            if (!otherPlaying) { useOwnPlayer(); return; }
        }
        updateMusicUi();
    }

    // Respaldo: lo que llega por Bluetooth (AVRCP) o por avisos de otras apps.
    private String fbTitle, fbArtist, fbSource;
    private boolean fbPlaying;
    private long fbDur, fbPos, fbPosAt;

    private final android.content.BroadcastReceiver trackRx = new android.content.BroadcastReceiver() {
        @Override
        public void onReceive(Context c, Intent i) {
            String a = i.getAction();
            if (a == null) return;
            try {
                if (a.startsWith("android.bluetooth.avrcp-controller")) {
                    MediaMetadata md = i.getParcelableExtra("android.bluetooth.avrcp-controller.profile.extra.TRACK");
                    PlaybackState ps = i.getParcelableExtra("android.bluetooth.avrcp-controller.profile.extra.PLAYBACK");
                    if (md != null) {
                        fbTitle = md.getString(MediaMetadata.METADATA_KEY_TITLE);
                        fbArtist = md.getString(MediaMetadata.METADATA_KEY_ARTIST);
                        fbDur = md.getLong(MediaMetadata.METADATA_KEY_DURATION);
                        fbSource = "Bluetooth del teléfono";
                    }
                    if (ps != null) {
                        fbPlaying = ps.getState() == PlaybackState.STATE_PLAYING;
                        fbPos = ps.getPosition();
                        fbPosAt = SystemClock.elapsedRealtime();
                    }
                } else if (a.startsWith("com.android.music")) {
                    return; // es la app Música del radio (USB): no se usa
                } else {
                    String t = i.getStringExtra("track");
                    if (t != null) {
                        fbTitle = t;
                        fbArtist = i.getStringExtra("artist");
                        fbSource = a.contains("spotify") ? "Spotify" : "Reproductor";
                    }
                    if (i.hasExtra("playing")) fbPlaying = i.getBooleanExtra("playing", false);
                    if (i.hasExtra("isPlaying")) fbPlaying = i.getBooleanExtra("isPlaying", false);
                    long d = i.getLongExtra("duration", 0);
                    if (d == 0) d = i.getIntExtra("length", 0);
                    if (d > 0) fbDur = d;
                    long ps = i.getLongExtra("position", -1);
                    if (ps == -1) ps = i.getIntExtra("playbackPosition", -1);
                    if (ps >= 0) { fbPos = ps; fbPosAt = SystemClock.elapsedRealtime(); }
                }
            } catch (Exception ignored) {
            }
            updateMusicUi();
        }
    };

    private void registerTrackReceiver() {
        android.content.IntentFilter f = new android.content.IntentFilter();
        f.addAction("android.bluetooth.avrcp-controller.profile.action.TRACK_EVENT");
        f.addAction("com.android.music.metachanged");
        f.addAction("com.android.music.playstatechanged");
        f.addAction("com.android.music.queuechanged");
        f.addAction("com.spotify.music.metadatachanged");
        f.addAction("com.spotify.music.playbackstatechanged");
        f.addAction("com.sec.android.app.music.metachanged");
        f.addAction("com.htc.music.metachanged");
        f.addAction("com.miui.player.metachanged");
        try { registerReceiver(trackRx, f); } catch (Exception ignored) {}
    }

    /** Si hay una notificación de música con sesión, la usa para controlar. */
    private void useNotificationSession() {
        NavListener.Music m = NavListener.music;
        if (controller == null && m != null && m.token != null && !isStockMusic(m.pkg)) {
            try {
                controller = new MediaController(this, m.token);
                controller.registerCallback(mediaCb, ui);
            } catch (Exception ignored) {
            }
        }
        updateMusicUi();
    }

    private void showSong(String source, String title, String artist, Bitmap art, boolean playing) {
        tvSrc.setText(source);
        tvTitle.setText(title);
        tvArtist.setText(artist == null ? "" : artist);
        miniTitle.setText(title);
        miniArtist.setText(artist == null || artist.isEmpty() ? source : artist);
        if (floatPlayer != null) floatPlayer.update(title, artist == null || artist.isEmpty() ? source : artist, art, playing);
        if (mmTitle != null) {
            mmTitle.setText(title);
            mmArtist.setText(artist == null || artist.isEmpty() ? source : artist);
            mmPlay.setImageResource(playing ? R.drawable.ic_pause : R.drawable.ic_play);
            if (art != null) {
                mmArt.setPadding(0, 0, 0, 0);
                mmArt.setImageTintList(null);
                mmArt.setScaleType(ImageView.ScaleType.CENTER_CROP);
                mmArt.setImageBitmap(art);
            } else {
                int mp = U.px(13);
                mmArt.setImageResource(R.drawable.ic_music);
                mmArt.setImageTintList(ColorStateList.valueOf(Color.WHITE));
                mmArt.setPadding(mp, mp, mp, mp);
                mmArt.setScaleType(ImageView.ScaleType.FIT_CENTER);
            }
        }
        if (art != null) {
            ivArt.setPadding(0, 0, 0, 0);
            ivArt.setImageTintList(null);
            ivArt.setScaleType(ImageView.ScaleType.CENTER_CROP);
            ivArt.setImageBitmap(art);
            miniArt.setPadding(0, 0, 0, 0);
            miniArt.setImageTintList(null);
            miniArt.setScaleType(ImageView.ScaleType.CENTER_CROP);
            miniArt.setImageBitmap(art);
        } else {
            ivArt.setImageResource(R.drawable.ic_music);
            ivArt.setScaleType(ImageView.ScaleType.FIT_CENTER);
            ivArt.setImageTintList(ColorStateList.valueOf(source.startsWith("Desde") ? U.ACCENT : 0xFFB5BEC8));
            int p = U.px(60);
            ivArt.setPadding(p, p, p, p);
            miniArt.setImageResource(R.drawable.ic_music);
            miniArt.setImageTintList(ColorStateList.valueOf(Color.WHITE));
            int mp = U.px(16);
            miniArt.setPadding(mp, mp, mp, mp);
            miniArt.setScaleType(ImageView.ScaleType.FIT_CENTER);
        }
        ivPlay.setImageResource(playing ? R.drawable.ic_pause : R.drawable.ic_play);
        miniPlay.setImageResource(playing ? R.drawable.ic_pause : R.drawable.ic_play);
    }

    private void updateMusicUi() {
        if (tvTitle == null) return;
        MediaController c = controller;
        MediaMetadata m = c == null ? null : c.getMetadata();
        String mt = m == null ? null : m.getString(MediaMetadata.METADATA_KEY_TITLE);
        if (m != null && mt != null && !mt.isEmpty()) {
            String artist = m.getString(MediaMetadata.METADATA_KEY_ARTIST);
            if (artist == null) artist = m.getString(MediaMetadata.METADATA_KEY_ALBUM_ARTIST);
            Bitmap art = m.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART);
            if (art == null) art = m.getBitmap(MediaMetadata.METADATA_KEY_ART);
            if (art == null) art = m.getBitmap(MediaMetadata.METADATA_KEY_DISPLAY_ICON);
            PlaybackState s = c.getPlaybackState();
            showSong("Desde: " + appLabel(c.getPackageName()), mt, artist, art,
                    s != null && s.getState() == PlaybackState.STATE_PLAYING);
            updateProgress();
            return;
        }
        if (fbTitle != null && !fbTitle.isEmpty()) {
            showSong("Desde: " + fbSource, fbTitle, fbArtist, null, fbPlaying);
            updateProgress();
            return;
        }
        NavListener.Music nm = NavListener.music;
        if (nm != null && !isStockMusic(nm.pkg)) {
            boolean playing = false;
            if (c != null && c.getPlaybackState() != null) playing = c.getPlaybackState().getState() == PlaybackState.STATE_PLAYING;
            showSong("Desde: " + appLabel(nm.pkg), nm.title, nm.text, nm.art, playing);
            tvPos.setText("");
            tvDur.setText("");
            seek.setProgress(0f);
            miniSeek.setProgress(0f);
            return;
        }
        showSong(notifAllowed() ? "Reproductor" : "Falta el permiso en Ajustes > Indicaciones y música",
                "Sin música sonando", "Pon música por Bluetooth o en una app", null, false);
        tvPos.setText("0:00");
        tvDur.setText("0:00");
        seek.setProgress(0f);
        miniSeek.setProgress(0f);
    }

    private void updateProgress() {
        if (seek == null) return;
        MediaController c = controller;
        long dur = 0, pos = 0;
        if (c != null && c.getMetadata() != null && c.getMetadata().getString(MediaMetadata.METADATA_KEY_TITLE) != null) {
            dur = c.getMetadata().getLong(MediaMetadata.METADATA_KEY_DURATION);
            PlaybackState s = c.getPlaybackState();
            if (s != null) {
                pos = s.getPosition();
                if (s.getState() == PlaybackState.STATE_PLAYING && s.getLastPositionUpdateTime() > 0) {
                    pos += (long) ((SystemClock.elapsedRealtime() - s.getLastPositionUpdateTime()) * s.getPlaybackSpeed());
                }
            }
        } else if (fbTitle != null) {
            dur = fbDur;
            pos = fbPos + (fbPlaying && fbPosAt > 0 ? SystemClock.elapsedRealtime() - fbPosAt : 0);
        } else {
            return;
        }
        if (dur > 0) pos = Math.min(pos, dur);
        tvPos.setText(mmss(pos));
        tvDur.setText(dur > 0 ? mmss(dur) : "--:--");
        float f = dur > 0 ? pos / (float) dur : 0f;
        seek.setProgress(f);
        miniSeek.setProgress(f);
    }

    private static String mmss(long ms) {
        long s = Math.max(0, ms / 1000);
        return String.format(Locale.US, "%d:%02d", s / 60, s % 60);
    }

    private void mediaAction(int key) {
        MediaController c = controller;
        if (c != null && isStockMusic(c.getPackageName())) c = null;
        if (c != null) {
            MediaController.TransportControls t = c.getTransportControls();
            if (key == KeyEvent.KEYCODE_MEDIA_NEXT) { t.skipToNext(); return; }
            if (key == KeyEvent.KEYCODE_MEDIA_PREVIOUS) { t.skipToPrevious(); return; }
            PlaybackState s = c.getPlaybackState();
            if (s != null && s.getState() == PlaybackState.STATE_PLAYING) t.pause(); else t.play();
            return;
        }
        if (!sendKeyToBt(key)) {
            AudioManager am = getSystemService(AudioManager.class);
            am.dispatchMediaKeyEvent(new KeyEvent(KeyEvent.ACTION_DOWN, key));
            am.dispatchMediaKeyEvent(new KeyEvent(KeyEvent.ACTION_UP, key));
        }
        if (key == KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE && fbTitle != null) { fbPlaying = !fbPlaying; updateMusicUi(); }
    }

    private void openMusicApp() {
        MediaController c = controller;
        if (c != null && !isStockMusic(c.getPackageName()) && !isBtSession(c.getPackageName())
                && !getPackageName().equals(c.getPackageName())) {
            Intent i = getPackageManager().getLaunchIntentForPackage(c.getPackageName());
            if (i != null && launch(i)) return;
        }
        openBluetoothApp();
    }

    private void openBluetoothApp() {
        scanSystemApps();
        Intent i = btApp != null ? launchIntent(btApp) : findApp(new String[]{"teléfono", "telefono", "phone"}, new String[]{"dialer", "phone"});
        if (i == null || !launch(i)) launch(new Intent(Settings.ACTION_BLUETOOTH_SETTINGS));
    }

    // La app "Bluetooth" del radio es la que reproduce la música del teléfono.
    // La app "Música" del radio solo lee USB o micro SD, así que MAOZAPK no la usa para nada.
    private ResolveInfo btApp;
    private String btPkg;
    private final java.util.HashSet<String> stockMusic = new java.util.HashSet<>();
    private boolean sysScanned;

    private void scanSystemApps() {
        if (sysScanned) return;
        sysScanned = true;
        PackageManager pm = getPackageManager();
        ResolveInfo exact = null, partial = null, byPkg = null;
        for (ResolveInfo r : launchables()) {
            String label = String.valueOf(r.loadLabel(pm)).toLowerCase(Locale.ROOT).trim();
            String pkg = r.activityInfo.packageName.toLowerCase(Locale.ROOT);
            boolean other = pkg.contains("spotify") || pkg.contains("youtube") || pkg.contains("google") || pkg.contains("deezer");
            boolean btish = label.contains("bluetooth") || label.equals("bt") || label.contains("bt music") || pkg.contains("bluetooth")
                    || pkg.contains(".bt") || pkg.endsWith("bt") || pkg.contains("a2dp") || pkg.contains("btmusic");
            if (label.equals("bluetooth")) { if (exact == null) exact = r; }
            else if (label.contains("bluetooth") && !label.contains("ajuste") && !label.contains("setting")) { if (partial == null) partial = r; }
            else if (btish && !pkg.contains("settings") && byPkg == null) byPkg = r;
            boolean musicLabel = label.equals("música") || label.equals("musica") || label.equals("music") || label.contains("usb")
                    || label.startsWith("música ") || label.startsWith("musica ") || label.startsWith("music ") || label.contains("reproductor");
            boolean musicPkg = pkg.contains("music") || pkg.contains("audio") || pkg.contains("player");
            if (!btish && !other && (musicLabel || (musicPkg && label.contains("mús")))) stockMusic.add(r.activityInfo.packageName);
        }
        btApp = exact != null ? exact : partial != null ? partial : byPkg;
        btPkg = btApp == null ? null : btApp.activityInfo.packageName;
        android.util.Log.i("MAOZAPK", "app Bluetooth: " + btPkg + " · app Música ignorada: " + stockMusic);
    }

    private boolean isStockMusic(String pkg) {
        scanSystemApps();
        return pkg != null && stockMusic.contains(pkg);
    }

    private boolean isBtSession(String pkg) {
        if (pkg == null) return false;
        scanSystemApps();
        String p = pkg.toLowerCase(Locale.ROOT);
        return pkg.equals(btPkg) || p.contains("bluetooth") || p.contains("a2dp") || p.contains("avrcp") || p.contains(".bt");
    }

    /** Envía una tecla de música directamente a la app Bluetooth del radio. */
    private boolean sendKeyToBt(int key) {
        scanSystemApps();
        if (btPkg == null) return false;
        for (int action : new int[]{KeyEvent.ACTION_DOWN, KeyEvent.ACTION_UP}) {
            Intent i = new Intent(Intent.ACTION_MEDIA_BUTTON);
            i.setPackage(btPkg);
            i.putExtra(Intent.EXTRA_KEY_EVENT, new KeyEvent(action, key));
            try { sendBroadcast(i); } catch (Exception ignored) {}
        }
        return true;
    }

    /** ¿Suena ahora música del teléfono por Bluetooth? */
    boolean btMusicPlaying() {
        MediaController c = controller;
        if (c != null && !getPackageName().equals(c.getPackageName())) {
            PlaybackState ps = c.getPlaybackState();
            return ps != null && ps.getState() == PlaybackState.STATE_PLAYING;
        }
        return fbPlaying && fbTitle != null;
    }

    private String appLabel(String pkg) {
        try {
            return getPackageManager().getApplicationLabel(getPackageManager().getApplicationInfo(pkg, 0)).toString();
        } catch (Exception e) {
            return pkg;
        }
    }

    // ------------------------------------------------------------------ apps

    private List<ResolveInfo> launchables() {
        Intent i = new Intent(Intent.ACTION_MAIN);
        i.addCategory(Intent.CATEGORY_LAUNCHER);
        List<ResolveInfo> all = getPackageManager().queryIntentActivities(i, 0);
        List<ResolveInfo> out = new ArrayList<>();
        for (ResolveInfo r : all) if (!getPackageName().equals(r.activityInfo.packageName)) out.add(r);
        return out;
    }

    /** Busca una app por palabras en su nombre o en su paquete. */
    private Intent findApp(String[] labelWords, String[] pkgWords) {
        PackageManager pm = getPackageManager();
        for (ResolveInfo r : launchables()) {
            String label = String.valueOf(r.loadLabel(pm)).toLowerCase(Locale.ROOT);
            for (String w : labelWords) {
                if (w.length() <= 2 ? label.equals(w) || label.startsWith(w + " ") : label.contains(w)) return launchIntent(r);
            }
        }
        if (pkgWords != null) {
            for (ResolveInfo r : launchables()) {
                String pkg = r.activityInfo.packageName.toLowerCase(Locale.ROOT);
                for (String w : pkgWords) if (pkg.contains("." + w) || pkg.endsWith(w)) return launchIntent(r);
            }
        }
        return null;
    }

    private Intent launchIntent(ResolveInfo r) {
        Intent i = new Intent(Intent.ACTION_MAIN);
        i.addCategory(Intent.CATEGORY_LAUNCHER);
        i.setComponent(new ComponentName(r.activityInfo.packageName, r.activityInfo.name));
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED);
        return i;
    }

    private static final String[] ORDER = {"maps", "waze", "música", "music", "teléfono", "phone", "bluetooth", "radio", "spotify",
            "youtube", "archivo", "file", "easy", "cámara", "camera", "reloj", "clock", "ecualiz", "equaliz", "ajustes", "settings"};

    private static int rank(String label) {
        String l = label.toLowerCase(Locale.ROOT);
        for (int i = 0; i < ORDER.length; i++) if (l.contains(ORDER[i])) return i;
        return ORDER.length;
    }

    private void loadApps() {
        appsLoaded = true;
        appsGrid.removeAllViews();
        PackageManager pm = getPackageManager();
        List<ResolveInfo> list = launchables();
        java.util.Set<String> hidden = new java.util.HashSet<>(prefs.getStringSet("hidden", new java.util.HashSet<>()));
        boolean first = !prefs.getBoolean("hiddenInit", false);
        List<Object[]> items = new ArrayList<>();
        for (ResolveInfo r : list) {
            String label = String.valueOf(r.loadLabel(pm));
            String pkg = r.activityInfo.packageName;
            // La app "Música" de la radio se traba: se oculta por defecto, MAOZAPK tiene su propio reproductor.
            if (first && (label.equalsIgnoreCase("Música") || label.equalsIgnoreCase("Musica") || label.equalsIgnoreCase("Music"))) hidden.add(pkg);
            if (hidden.contains(pkg)) continue;
            items.add(new Object[]{label, r});
        }
        if (first) prefs.edit().putBoolean("hiddenInit", true).putStringSet("hidden", hidden).apply();
        Collections.sort(items, (a, b) -> {
            int ra = rank((String) a[0]), rb = rank((String) b[0]);
            if (ra != rb) return ra - rb;
            return ((String) a[0]).compareToIgnoreCase((String) b[0]);
        });
        final int cols = 6;
        LinearLayout row = null;
        for (int i = 0; i < items.size(); i++) {
            if (i % cols == 0) {
                row = U.row(this);
                row.setGravity(Gravity.TOP);
                appsGrid.addView(row, U.margins(U.lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT), 0, 8, 0, 8));
            }
            String label = (String) items.get(i)[0];
            ResolveInfo r = (ResolveInfo) items.get(i)[1];
            LinearLayout cell = U.col(this);
            cell.setGravity(Gravity.CENTER_HORIZONTAL);
            ImageView iv = new ImageView(this);
            int p = U.px(14);
            iv.setPadding(p, p, p, p);
            iv.setBackground(U.glassStrong(22));
            cell.addView(iv, U.lp(U.px(84), U.px(84)));
            TextView t = U.text(this, label, 16, U.INK, false);
            t.setGravity(Gravity.CENTER);
            cell.addView(t, U.margins(U.lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT), 4, 10, 4, 0));
            cell.setOnClickListener(v -> launch(launchIntent(r)));
            cell.setOnLongClickListener(v -> {
                new AlertDialog.Builder(this).setTitle("Ocultar \u201c" + label + "\u201d")
                        .setMessage("Ya no aparecerá en Apps. Puedes volver a mostrarla en Ajustes.")
                        .setPositiveButton("Ocultar", (d, w) -> {
                            java.util.Set<String> h = new java.util.HashSet<>(prefs.getStringSet("hidden", new java.util.HashSet<>()));
                            h.add(r.activityInfo.packageName);
                            prefs.edit().putStringSet("hidden", h).apply();
                            loadApps();
                        })
                        .setNegativeButton("Cancelar", null).show();
                return true;
            });
            row.addView(cell, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            bg.execute(() -> {
                Drawable d;
                try { d = r.loadIcon(pm); } catch (Exception e) { d = null; }
                Drawable fd = d;
                ui.post(() -> { if (fd != null) iv.setImageDrawable(fd); });
            });
        }
        if (row != null) {
            int missing = cols - row.getChildCount();
            for (int k = 0; k < missing && items.size() % cols != 0; k++) {
                row.addView(new View(this), new LinearLayout.LayoutParams(0, 1, 1f));
            }
        }
    }

    // ------------------------------------------------------------------ foto del carro

    private void pickCarPhoto() {
        Intent i = new Intent(Intent.ACTION_GET_CONTENT);
        i.setType("image/*");
        try { startActivityForResult(Intent.createChooser(i, "Foto del carro"), REQ_CAR); }
        catch (ActivityNotFoundException e) { Toast.makeText(this, "No hay galería ni explorador de archivos", Toast.LENGTH_LONG).show(); }
    }

    private File carFile() { return new File(getFilesDir(), "car.png"); }

    private void saveCarPhoto(Uri uri) {
        bg.execute(() -> {
            try (InputStream in = getContentResolver().openInputStream(uri)) {
                Bitmap b = BitmapFactory.decodeStream(in);
                if (b == null) return;
                float s = Math.min(1f, 900f / Math.max(b.getWidth(), b.getHeight()));
                if (s < 1f) b = Bitmap.createScaledBitmap(b, Math.round(b.getWidth() * s), Math.round(b.getHeight() * s), true);
                try (FileOutputStream out = new FileOutputStream(carFile())) { b.compress(Bitmap.CompressFormat.PNG, 100, out); }
                Bitmap fb = b;
                ui.post(() -> { parked.setPhoto(fb); parkedMusic.setPhoto(fb); });
            } catch (Exception e) {
                ui.post(() -> Toast.makeText(this, "No se pudo abrir la imagen", Toast.LENGTH_LONG).show());
            }
        });
    }

    private void loadCarPhoto() {
        File f = carFile();
        if (!f.exists()) return;
        Bitmap b = BitmapFactory.decodeFile(f.getAbsolutePath());
        if (b != null) { parked.setPhoto(b); parkedMusic.setPhoto(b); }
    }

    private void clearCarPhoto() {
        //noinspection ResultOfMethodCallIgnored
        carFile().delete();
        parked.setPhoto(null);
        parkedMusic.setPhoto(null);
    }

    // ------------------------------------------------------------------ utilidades

    private void openHomeSettings() {
        if (!launch(new Intent(Settings.ACTION_HOME_SETTINGS))) {
            Toast.makeText(this, "Presiona el botón de inicio y elige MAOZAPK > Siempre", Toast.LENGTH_LONG).show();
        }
    }

    private boolean launch(Intent i) {
        try {
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(i);
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    /** Barra de progreso de la canción; se puede tocar para adelantar. */
    static final class SeekLine extends View {
        interface OnSeek { void seek(float f); }
        private float progress;
        boolean thin;
        private OnSeek cb;
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);

        SeekLine(Context c) { super(c); }

        void setOnSeek(OnSeek s) { cb = s; }

        void setProgress(float f) { progress = Math.max(0f, Math.min(1f, f)); invalidate(); }

        @Override
        protected void onDraw(Canvas c) {
            float h = getHeight() / 2f, r = thin ? U.px(2) : U.px(9), w = getWidth() - 2 * r;
            if (thin) {
                p.setStrokeCap(Paint.Cap.ROUND);
                p.setStrokeWidth(U.px(4));
                p.setColor(0x4D2F6FED);
                c.drawLine(r, h, r + w, h, p);
                p.setColor(U.ACCENT);
                c.drawLine(r, h, r + w * progress, h, p);
                return;
            }
            p.setStrokeCap(Paint.Cap.ROUND);
            p.setStrokeWidth(U.px(6));
            p.setColor(0xFFDCE2EA);
            c.drawLine(r, h, r + w, h, p);
            p.setColor(U.ACCENT);
            c.drawLine(r, h, r + w * progress, h, p);
            p.setColor(Color.WHITE);
            c.drawCircle(r + w * progress, h, r, p);
            p.setColor(U.ACCENT);
            c.drawCircle(r + w * progress, h, r * 0.55f, p);
        }

        @Override
        public boolean onTouchEvent(MotionEvent e) {
            if (thin) return false;
            if (e.getAction() == MotionEvent.ACTION_UP && cb != null) {
                float f = e.getX() / Math.max(1, getWidth());
                setProgress(f);
                cb.seek(progress);
            }
            return true;
        }
    }
}
