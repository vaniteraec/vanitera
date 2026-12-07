package com.twcore.launcher;

import android.app.Activity;
import android.app.ActivityManager;
import android.app.AlertDialog;
import android.app.SearchManager;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.graphics.PorterDuff;
import android.media.AudioManager;
import android.net.ConnectivityManager;
import android.net.NetworkInfo;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.os.StatFs;
import android.os.SystemClock;
import android.provider.Settings;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.style.ForegroundColorSpan;
import android.util.DisplayMetrics;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AdapterView;
import android.widget.BaseAdapter;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;

import java.io.BufferedReader;
import java.io.FileReader;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
import java.util.Locale;

public class MainActivity extends Activity {

    static final String[] IDS = {"nav", "music", "carplay", "phone", "radio", "camera", "eq", "vehicle", "apps"};
    static final String[] NAMES = {"Navegación", "Música", "CarPlay", "Bluetooth", "Radio", "Cámara", "Ecualizador", "Vehículo", "Apps"};
    static final int[] ICONS = {R.drawable.ic_nav2, R.drawable.ic_music2, R.drawable.ic_link2, R.drawable.ic_phone2,
            R.drawable.ic_radio2, R.drawable.ic_cam2, R.drawable.ic_eq, R.drawable.ic_car, R.drawable.ic_apps2};
    static final int[] COLORS = {0xFF3FB950, 0xFF1DB954, 0xFF1793D1, 0xFF58A6FF, 0xFFD29922, 0xFFF85149,
            0xFFBC8CFF, 0xFF39C5CF, 0xFF8B949E};
    // apps que se pueden instalar desde la tienda si faltan (slot -> paquete)
    static final String[] STORE = {"com.waze", "com.spotify.music", null, null, null, null, null, null, null};

    static final int EQ = 6, VEHICLE = 7, APPS = 8;
    static final String PS1 = "twcore@car:~$ ";

    private static boolean sAutoLaunched = false; // una vez por arranque del launcher

    private final Handler h = new Handler(Looper.getMainLooper());
    private SharedPreferences prefs;
    private Voice voice;
    private TextView clock, date, info, prompt;
    private final TextView[] subs = new TextView[IDS.length];
    private String chip;
    private boolean resumed;
    private final Locale es = new Locale("es");

    private final Runnable ticker = new Runnable() {
        @Override public void run() {
            refreshInfo();
            if (resumed) h.postDelayed(this, 5000);
        }
    };

    private final BroadcastReceiver timeRx = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) { updateClock(); }
    };

    private final BroadcastReceiver pkgRx = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) { Apps.invalidate(); refreshTiles(); }
    };

    // ------------------------------------------------------------------ ciclo de vida

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        prefs = getSharedPreferences("tw", MODE_PRIVATE);
        voice = new Voice(this);
        chip = readChip();
        setContentView(build());

        IntentFilter tf = new IntentFilter();
        tf.addAction(Intent.ACTION_TIME_TICK);
        tf.addAction(Intent.ACTION_TIME_CHANGED);
        tf.addAction(Intent.ACTION_TIMEZONE_CHANGED);
        registerReceiver(timeRx, tf);

        IntentFilter pf = new IntentFilter();
        pf.addAction(Intent.ACTION_PACKAGE_ADDED);
        pf.addAction(Intent.ACTION_PACKAGE_REMOVED);
        pf.addAction(Intent.ACTION_PACKAGE_CHANGED);
        pf.addAction(Intent.ACTION_PACKAGE_REPLACED);
        pf.addDataScheme("package");
        registerReceiver(pkgRx, pf);

        say("bienvenido · mantén presionado un acceso para cambiar su app");
    }

    @Override protected void onResume() {
        super.onResume();
        resumed = true;
        updateClock();
        refreshTiles();
        h.removeCallbacks(ticker);
        h.post(ticker);
        maybeAutoLaunch();
    }

    /** Abre la app elegida (p. ej. CarPlay) una sola vez al arrancar el carro. */
    private void maybeAutoLaunch() {
        if (sAutoLaunched) return;
        final String flat = prefs.getString("boot_flat", null);
        if (flat == null) return;
        sAutoLaunched = true;
        h.postDelayed(new Runnable() {
            @Override public void run() {
                Apps.App a = Apps.byFlat(MainActivity.this, flat);
                if (a != null) { say("auto: " + a.label); Apps.launch(MainActivity.this, a); }
            }
        }, 2500); // espera a que el sistema termine de arrancar
    }

    @Override protected void onPause() {
        super.onPause();
        resumed = false;
        h.removeCallbacks(ticker);
    }

    @Override protected void onDestroy() {
        super.onDestroy();
        try { unregisterReceiver(timeRx); } catch (Exception ignored) {}
        try { unregisterReceiver(pkgRx); } catch (Exception ignored) {}
        voice.destroy();
    }

    @Override public void onBackPressed() { /* es el escritorio: no salir */ }

    // ------------------------------------------------------------------ interfaz

    private View build() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Ui.BG);
        int pad = Ui.dp(this, 12);
        root.setPadding(pad, pad, pad, Ui.dp(this, 8));

        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.HORIZONTAL);
        root.addView(body, Ui.weight(1, false));

        // ---- panel izquierdo
        LinearLayout left = new LinearLayout(this);
        left.setOrientation(LinearLayout.VERTICAL);
        left.setPadding(0, 0, Ui.dp(this, 12), 0);
        body.addView(left, Ui.weight(34, true));

        clock = Ui.text(this, "--:--", 60, Ui.FG);
        clock.setTypeface(android.graphics.Typeface.create("sans-serif-light", android.graphics.Typeface.NORMAL));
        clock.setOnLongClickListener(new View.OnLongClickListener() {
            @Override public boolean onLongClick(View v) { menu(); return true; }
        });
        left.addView(clock);
        date = Ui.oneLine(Ui.text(this, "", 15, Ui.DIM));
        date.setPadding(Ui.dp(this, 3), Ui.dp(this, 4), 0, 0);
        left.addView(date);
        left.addView(Ui.spacer(this, 12));

        info = Ui.text(this, "", 12.5f, Ui.FG);
        info.setLineSpacing(Ui.dp(this, 3), 1f);
        info.setPadding(Ui.dp(this, 3), 0, 0, 0);
        left.addView(info, Ui.weight(1, false));

        // fila multimedia: prev / play / next / voz
        LinearLayout media = new LinearLayout(this);
        media.setOrientation(LinearLayout.HORIZONTAL);
        left.addView(media, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, Ui.dp(this, 56)));
        media.addView(mediaBtn(R.drawable.ic_prev, KeyEvent.KEYCODE_MEDIA_PREVIOUS, Ui.FG), btnLp(0, 4));
        media.addView(mediaBtn(R.drawable.ic_play, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, Ui.FG), btnLp(4, 4));
        media.addView(mediaBtn(R.drawable.ic_next, KeyEvent.KEYCODE_MEDIA_NEXT, Ui.FG), btnLp(4, 4));
        ImageView mic = new ImageView(this);
        mic.setImageResource(R.drawable.ic_mic2);
        mic.setColorFilter(Ui.ACC, PorterDuff.Mode.SRC_IN);
        mic.setScaleType(ImageView.ScaleType.CENTER);
        mic.setBackgroundResource(R.drawable.tile_bg);
        mic.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { voice.listen(); }
        });
        media.addView(mic, btnLp(4, 0));

        left.addView(Ui.spacer(this, 8));
        TextView ram = Ui.text(this, "[ liberar RAM ]", 14, Ui.ACC);
        ram.setGravity(Gravity.CENTER);
        ram.setBackgroundResource(R.drawable.tile_bg);
        ram.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { freeRam(); }
        });
        left.addView(ram, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, Ui.dp(this, 44)));

        // ---- cuadrícula 3x3
        LinearLayout grid = new LinearLayout(this);
        grid.setOrientation(LinearLayout.VERTICAL);
        body.addView(grid, Ui.weight(66, true));
        for (int r = 0; r < 3; r++) {
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            grid.addView(row, Ui.weight(1, false));
            for (int col = 0; col < 3; col++) {
                int i = r * 3 + col;
                LinearLayout.LayoutParams lp = Ui.weight(1, true);
                int m = Ui.dp(this, 4);
                lp.setMargins(m, m, m, m);
                row.addView(tile(i), lp);
            }
        }

        prompt = Ui.oneLine(Ui.text(this, PS1, 13, Ui.ACC));
        prompt.setPadding(Ui.dp(this, 3), Ui.dp(this, 8), 0, 0);
        root.addView(prompt);
        return root;
    }

    private LinearLayout.LayoutParams btnLp(int l, int r) {
        LinearLayout.LayoutParams lp = Ui.weight(1, true);
        lp.setMargins(Ui.dp(this, l), 0, Ui.dp(this, r), 0);
        return lp;
    }

    private View mediaBtn(int icon, final int key, int tint) {
        ImageView b = new ImageView(this);
        b.setImageResource(icon);
        b.setColorFilter(tint, PorterDuff.Mode.SRC_IN);
        b.setScaleType(ImageView.ScaleType.CENTER);
        b.setBackgroundResource(R.drawable.tile_bg);
        b.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { media(key); }
        });
        return b;
    }

    private View tile(final int i) {
        LinearLayout t = new LinearLayout(this);
        t.setOrientation(LinearLayout.VERTICAL);
        t.setGravity(Gravity.CENTER_VERTICAL);
        int p = Ui.dp(this, 14);
        t.setPadding(p, p, p, p);
        t.setBackgroundResource(R.drawable.tile_bg);

        ImageView iv = new ImageView(this);
        iv.setImageResource(ICONS[i]);
        iv.setColorFilter(COLORS[i], PorterDuff.Mode.SRC_IN);
        iv.setScaleType(ImageView.ScaleType.FIT_START);
        t.addView(iv, new LinearLayout.LayoutParams(Ui.dp(this, 34), Ui.dp(this, 34)));

        TextView name = Ui.oneLine(Ui.text(this, NAMES[i], 17, Ui.FG));
        name.setTypeface(Ui.MONO_B);
        name.setPadding(0, Ui.dp(this, 10), 0, 0);
        t.addView(name);

        TextView sub = Ui.oneLine(Ui.text(this, "", 11.5f, Ui.DIM));
        sub.setPadding(0, Ui.dp(this, 5), 0, 0);
        t.addView(sub);
        subs[i] = sub;

        t.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { open(i); }
        });
        t.setOnLongClickListener(new View.OnLongClickListener() {
            @Override public boolean onLongClick(View v) {
                if (i == APPS) menu();
                else if (i == EQ) openDsp();
                else pick(i);
                return true;
            }
        });
        return t;
    }

    void say(String s) { if (prompt != null) prompt.setText(PS1 + s); }

    void setListening(boolean on) { if (prompt != null) prompt.setTextColor(on ? Ui.OK : Ui.ACC); }

    private void updateClock() {
        Date now = new Date();
        clock.setText(new SimpleDateFormat("HH:mm", es).format(now));
        String d = new SimpleDateFormat("EEEE d 'de' MMMM", es).format(now);
        if (d.length() > 0) d = Character.toUpperCase(d.charAt(0)) + d.substring(1);
        date.setText(d);
    }

    private void refreshTiles() {
        for (int i = 0; i < IDS.length; i++) {
            if (subs[i] == null) continue;
            String s;
            if (i == APPS) {
                s = Apps.load(this).size() + " instaladas";
            } else if (i == EQ) {
                s = "ajusta el sonido";
            } else {
                Apps.App a = resolve(i);
                if (a != null) s = "→ " + a.label;
                else if (STORE[i] != null) s = "toca para instalar";
                else if (i == VEHICLE) s = "cámara y ajustes";
                else s = "mantén para asignar";
            }
            subs[i].setText(s);
        }
    }

    // ------------------------------------------------------------------ información (neofetch)

    private void refreshInfo() {
        SpannableStringBuilder sb = new SpannableStringBuilder();
        String model = Build.MODEL == null ? "android" : Build.MODEL.toLowerCase(Locale.ROOT).replaceAll("\\s+", "");
        if (model.length() > 16) model = model.substring(0, 16);
        line(sb, null, "twcore@" + model);
        line(sb, null, "────────────────────");
        line(sb, "os   ", "Android " + realVersion());
        line(sb, "cpu  ", chip + " · " + Runtime.getRuntime().availableProcessors() + " núcleos");

        ActivityManager am = (ActivityManager) getSystemService(ACTIVITY_SERVICE);
        ActivityManager.MemoryInfo mi = new ActivityManager.MemoryInfo();
        am.getMemoryInfo(mi);
        line(sb, "ram  ", size(mi.totalMem - mi.availMem) + " / " + size(mi.totalMem));

        try {
            StatFs fs = new StatFs(Environment.getDataDirectory().getPath());
            line(sb, "disco", size(fs.getAvailableBytes()) + " libre de " + size(fs.getTotalBytes()));
        } catch (Exception ignored) {}

        DisplayMetrics dm = new DisplayMetrics();
        getWindowManager().getDefaultDisplay().getRealMetrics(dm);
        line(sb, "pant ", dm.widthPixels + "x" + dm.heightPixels);
        line(sb, "red  ", network());
        long up = SystemClock.elapsedRealtime() / 60000;
        line(sb, "up   ", (up / 60) + "h " + (up % 60) + "m");
        if (sb.length() > 0) sb.delete(sb.length() - 1, sb.length());
        info.setText(sb);
    }

    private static void line(SpannableStringBuilder sb, String key, String val) {
        if (key != null) {
            int s = sb.length();
            sb.append(key).append(' ');
            sb.setSpan(new ForegroundColorSpan(Ui.ACC), s, sb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            sb.append(val).append('\n');
        } else if (sb.length() == 0) {
            sb.append(val).append('\n');
            sb.setSpan(new ForegroundColorSpan(Ui.ACC), 0, sb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        } else {
            sb.append(val).append('\n');
        }
    }

    static String realVersion() {
        String v;
        switch (Build.VERSION.SDK_INT) {
            case 21: v = "5.0"; break;
            case 22: v = "5.1"; break;
            case 23: v = "6.0"; break;
            case 24: v = "7.0"; break;
            case 25: v = "7.1"; break;
            case 26: v = "8.0 Oreo"; break;
            case 27: v = "8.1 Oreo"; break;
            case 28: v = "9"; break;
            case 29: v = "10"; break;
            case 30: v = "11"; break;
            case 31: v = "12"; break;
            case 32: v = "12L"; break;
            case 33: v = "13"; break;
            case 34: v = "14"; break;
            case 35: v = "15"; break;
            default: v = Build.VERSION.RELEASE;
        }
        return v + " (sdk " + Build.VERSION.SDK_INT + ")";
    }

    private static String readChip() {
        BufferedReader br = null;
        try {
            br = new BufferedReader(new FileReader("/proc/cpuinfo"));
            String l;
            while ((l = br.readLine()) != null) {
                if (l.startsWith("Hardware")) {
                    int c = l.indexOf(':');
                    if (c > 0) {
                        String v = l.substring(c + 1).trim();
                        if (v.length() > 0) return v.length() > 18 ? v.substring(0, 18) : v;
                    }
                }
            }
        } catch (Exception ignored) {
        } finally {
            try { if (br != null) br.close(); } catch (Exception ignored) {}
        }
        String hw = Build.HARDWARE;
        return hw == null || hw.length() == 0 ? "?" : hw;
    }

    private String network() {
        try {
            ConnectivityManager cm = (ConnectivityManager) getSystemService(CONNECTIVITY_SERVICE);
            NetworkInfo ni = cm.getActiveNetworkInfo();
            if (ni == null || !ni.isConnected()) return "sin conexión";
            return ni.getType() == ConnectivityManager.TYPE_WIFI ? "wifi ✓" : ni.getTypeName().toLowerCase(Locale.ROOT) + " ✓";
        } catch (Exception e) {
            return "?";
        }
    }

    static String size(long b) {
        double g = b / 1073741824.0;
        if (g >= 1) return String.format(Locale.US, "%.1fG", g);
        return (b / 1048576) + "M";
    }

    // ------------------------------------------------------------------ acciones

    Apps.App resolve(int i) {
        String flat = prefs.getString("slot_" + IDS[i], null);
        if (flat != null) {
            Apps.App a = Apps.byFlat(this, flat);
            if (a != null) return a;
        }
        if (i == EQ || i == APPS) return null;
        return Apps.auto(this, IDS[i]);
    }

    void open(int i) {
        if (i == APPS) {
            say("ls /apps");
            startActivity(new Intent(this, AppsActivity.class));
            overridePendingTransition(0, 0);
            return;
        }
        if (i == EQ) {
            say("ecualizador");
            startActivity(new Intent(this, EqActivity.class));
            overridePendingTransition(0, 0);
            return;
        }
        if (i == VEHICLE) {
            Apps.App a = resolve(VEHICLE);
            if (a != null) { say("exec " + a.label); if (Apps.launch(this, a)) return; }
            if (startSafe(new Intent(Settings.ACTION_SETTINGS))) { say("ajustes del sistema"); return; }
            say("no encontré los ajustes del vehículo");
            return;
        }
        Apps.App a = resolve(i);
        if (a != null) {
            say("exec " + a.label);
            if (Apps.launch(this, a)) return;
        }
        if (i == 1) { // música: cualquier reproductor del sistema
            Intent m = Intent.makeMainSelectorActivity(Intent.ACTION_MAIN, Intent.CATEGORY_APP_MUSIC);
            if (startSafe(m)) { say("exec música"); return; }
        }
        if (STORE[i] != null) { installOrInfo(i); return; }
        say(NAMES[i] + ": sin app · mantén presionado para elegir una");
        pick(i);
    }

    /** Ofrece instalar la app recomendada (Waze/Spotify) desde la tienda. */
    private void installOrInfo(final int i) {
        final String pkg = STORE[i];
        new AlertDialog.Builder(this, R.style.TWDialog)
                .setTitle(NAMES[i])
                .setMessage("No tienes una app para " + NAMES[i] + ".\n\n¿Instalar la recomendada desde la tienda?\n(necesitas internet; comparte datos desde tu teléfono)")
                .setPositiveButton("Instalar", new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int w) {
                        if (!startSafe(new Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=" + pkg)))
                                && !startSafe(new Intent(Intent.ACTION_VIEW,
                                Uri.parse("https://play.google.com/store/apps/details?id=" + pkg)))) {
                            say("no hay tienda de apps · usa el Instalador APK");
                        }
                    }
                })
                .setNeutralButton("Elegir otra", new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int w) { pick(i); }
                })
                .setNegativeButton("Cancelar", null)
                .show();
    }

    void openDsp() {
        Apps.App a = Apps.auto(this, "dsp");
        if (a != null) { say("exec " + a.label); Apps.launch(this, a); }
        else { say("ecualizador"); startActivity(new Intent(this, EqActivity.class)); overridePendingTransition(0, 0); }
    }

    boolean startSafe(Intent i) {
        try {
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(i);
            overridePendingTransition(0, 0);
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    void media(int code) {
        AudioManager am = (AudioManager) getSystemService(AUDIO_SERVICE);
        long t = SystemClock.uptimeMillis();
        am.dispatchMediaKeyEvent(new KeyEvent(t, t, KeyEvent.ACTION_DOWN, code, 0));
        am.dispatchMediaKeyEvent(new KeyEvent(t, t, KeyEvent.ACTION_UP, code, 0));
        String n = code == KeyEvent.KEYCODE_MEDIA_NEXT ? "siguiente"
                : code == KeyEvent.KEYCODE_MEDIA_PREVIOUS ? "anterior"
                : code == KeyEvent.KEYCODE_MEDIA_PAUSE ? "pausa"
                : code == KeyEvent.KEYCODE_MEDIA_PLAY ? "play" : "play/pausa";
        say("media " + n);
    }

    void freeRam() {
        say("liberando memoria...");
        new Thread(new Runnable() {
            @Override public void run() {
                final ActivityManager am = (ActivityManager) getSystemService(ACTIVITY_SERVICE);
                ActivityManager.MemoryInfo m1 = new ActivityManager.MemoryInfo();
                am.getMemoryInfo(m1);
                PackageManager pm = getPackageManager();
                List<ApplicationInfo> list = pm.getInstalledApplications(0);
                for (ApplicationInfo ai : list) {
                    if (ai.packageName.equals(getPackageName())) continue;
                    if ((ai.flags & ApplicationInfo.FLAG_PERSISTENT) != 0) continue;
                    try { am.killBackgroundProcesses(ai.packageName); } catch (Exception ignored) {}
                }
                SystemClock.sleep(700);
                final ActivityManager.MemoryInfo m2 = new ActivityManager.MemoryInfo();
                am.getMemoryInfo(m2);
                final long freed = Math.max(0, (m2.availMem - m1.availMem) / 1048576);
                h.post(new Runnable() {
                    @Override public void run() {
                        say("liberados " + freed + " MB · libre " + size(m2.availMem));
                        refreshInfo();
                    }
                });
            }
        }).start();
    }

    private static boolean has(String s, String... keys) {
        for (String k : keys) if (s.contains(k)) return true;
        return false;
    }

    private static String after(String s, String... prefixes) {
        for (String p : prefixes) if (s.startsWith(p)) return s.substring(p.length()).trim();
        return null;
    }

    void command(String raw) {
        String s = Apps.norm(raw);
        String stripped = after(s, "ok ", "oye ", "hey ");
        if (stripped != null) s = stripped;
        say("\"" + raw + "\"");

        String dest = after(s, "navega a ", "navegar a ", "llevame a ", "ir a ", "como llego a ", "ruta a ", "vamos a ", "navegacion a ");
        if (dest != null && dest.length() > 0) { navigate(dest); return; }

        if (has(s, "siguiente", "proxima", "adelanta")) { media(KeyEvent.KEYCODE_MEDIA_NEXT); return; }
        if (has(s, "anterior", "atras", "regresa la")) { media(KeyEvent.KEYCODE_MEDIA_PREVIOUS); return; }
        if (has(s, "pausa", "pausar", "deten", "para la musica", "detener")) { media(KeyEvent.KEYCODE_MEDIA_PAUSE); return; }
        if (s.equals("play") || has(s, "reproduc", "continua", "reanuda")) { media(KeyEvent.KEYCODE_MEDIA_PLAY); return; }
        if (has(s, "libera", "limpia")) { freeRam(); return; }
        if (has(s, "ecualizador", "sonido", "graves")) { open(EQ); return; }

        String q = after(s, "abre ", "abrir ", "abra ", "inicia ", "iniciar ", "lanza ", "pon ", "ejecuta ", "muestra ");
        if (q == null) q = s;
        String q2 = after(q, "el ", "la ", "los ", "las ");
        if (q2 != null) q = q2;

        Apps.App a = Apps.match(this, q);
        if (a != null && (a.norm.equals(q) || a.norm.startsWith(q) || q.contains(a.norm))) {
            say("exec " + a.label);
            Apps.launch(this, a);
            return;
        }
        int slot = slotFor(q);
        if (slot >= 0) { open(slot); return; }
        if (a != null) { say("exec " + a.label); Apps.launch(this, a); return; }

        Intent w = new Intent(Intent.ACTION_WEB_SEARCH);
        w.putExtra(SearchManager.QUERY, raw);
        if (!startSafe(w)) say("no encontré: " + raw);
    }

    private static int slotFor(String q) {
        if (has(q, "mapa", "naveg", "waze", "gps")) return 0;
        if (has(q, "musica", "cancion", "spotify")) return 1;
        if (has(q, "carplay", "car play", "android auto", "tlink", "t link", "espejo")) return 2;
        if (has(q, "telefono", "bluetooth", "llamada", "llamar")) return 3;
        if (has(q, "radio", "emisora")) return 4;
        if (has(q, "camara", "reversa", "retro")) return 5;
        if (has(q, "ecualizador", "graves")) return 6;
        if (has(q, "vehiculo", "coche", "carro", "ajustes")) return 7;
        if (has(q, "aplicaciones", "apps")) return 8;
        return -1;
    }

    private void navigate(String dest) {
        Apps.App nav = resolve(0);
        Intent i;
        if (nav != null && nav.pkg.equals("com.waze")) {
            i = new Intent(Intent.ACTION_VIEW, Uri.parse("https://waze.com/ul?q=" + Uri.encode(dest) + "&navigate=yes"));
            i.setPackage("com.waze");
        } else if (nav != null && nav.pkg.equals("com.google.android.apps.maps")) {
            i = new Intent(Intent.ACTION_VIEW, Uri.parse("google.navigation:q=" + Uri.encode(dest)));
            i.setPackage(nav.pkg);
        } else {
            i = new Intent(Intent.ACTION_VIEW, Uri.parse("geo:0,0?q=" + Uri.encode(dest)));
        }
        say("navegar → " + dest);
        if (!startSafe(i) && !startSafe(new Intent(Intent.ACTION_VIEW, Uri.parse("geo:0,0?q=" + Uri.encode(dest))))) {
            say("no hay app de mapas instalada");
        }
    }

    // ------------------------------------------------------------------ diálogos

    void pick(final int slot) {
        final List<Apps.App> list = Apps.load(this);
        final ListView lv = new ListView(this);
        lv.setDivider(null);
        lv.setAdapter(new BaseAdapter() {
            @Override public int getCount() { return list.size() + 1; }
            @Override public Object getItem(int p) { return p == 0 ? null : list.get(p - 1); }
            @Override public long getItemId(int p) { return p; }
            @Override public View getView(int p, View v, ViewGroup parent) {
                if (v == null) v = Ui.row(MainActivity.this);
                ImageView iv = (ImageView) v.findViewById(android.R.id.icon);
                TextView tv = (TextView) v.findViewById(android.R.id.text1);
                if (p == 0) {
                    iv.setImageResource(ICONS[slot]);
                    iv.setColorFilter(COLORS[slot], PorterDuff.Mode.SRC_IN);
                    tv.setText("↺ automático (por defecto)");
                    tv.setTextColor(Ui.ACC);
                } else {
                    Apps.App a = list.get(p - 1);
                    iv.setColorFilter(null);
                    iv.setImageDrawable(Apps.icon(MainActivity.this, a));
                    tv.setText(a.label);
                    tv.setTextColor(Ui.FG);
                }
                return v;
            }
        });
        final AlertDialog d = new AlertDialog.Builder(this, R.style.TWDialog)
                .setTitle("Asignar → " + NAMES[slot])
                .setView(lv)
                .setNegativeButton("Cancelar", null)
                .create();
        lv.setOnItemClickListener(new AdapterView.OnItemClickListener() {
            @Override public void onItemClick(AdapterView<?> parent, View view, int p, long id) {
                SharedPreferences.Editor e = prefs.edit();
                if (p == 0) {
                    e.remove("slot_" + IDS[slot]);
                    say(NAMES[slot] + " → automático");
                } else {
                    Apps.App a = list.get(p - 1);
                    e.putString("slot_" + IDS[slot], a.flat());
                    say(NAMES[slot] + " → " + a.label);
                }
                e.apply();
                d.dismiss();
                refreshTiles();
            }
        });
        d.show();
    }

    /** Elegir qué app se abre sola al encender el carro (o desactivar). */
    void bootPick() {
        final List<Apps.App> list = Apps.load(this);
        final ListView lv = new ListView(this);
        lv.setDivider(null);
        lv.setAdapter(new BaseAdapter() {
            @Override public int getCount() { return list.size() + 1; }
            @Override public Object getItem(int p) { return p == 0 ? null : list.get(p - 1); }
            @Override public long getItemId(int p) { return p; }
            @Override public View getView(int p, View v, ViewGroup parent) {
                if (v == null) v = Ui.row(MainActivity.this);
                ImageView iv = (ImageView) v.findViewById(android.R.id.icon);
                TextView tv = (TextView) v.findViewById(android.R.id.text1);
                if (p == 0) {
                    iv.setImageResource(R.drawable.ic_car);
                    iv.setColorFilter(Ui.WARN, PorterDuff.Mode.SRC_IN);
                    tv.setText("✕ desactivado (no abrir nada)");
                    tv.setTextColor(Ui.WARN);
                } else {
                    Apps.App a = list.get(p - 1);
                    iv.setColorFilter(null);
                    iv.setImageDrawable(Apps.icon(MainActivity.this, a));
                    tv.setText(a.label);
                    tv.setTextColor(Ui.FG);
                }
                return v;
            }
        });
        final AlertDialog d = new AlertDialog.Builder(this, R.style.TWDialog)
                .setTitle("Abrir al encender el carro")
                .setView(lv)
                .setNegativeButton("Cancelar", null)
                .create();
        lv.setOnItemClickListener(new AdapterView.OnItemClickListener() {
            @Override public void onItemClick(AdapterView<?> parent, View view, int p, long id) {
                SharedPreferences.Editor e = prefs.edit();
                if (p == 0) { e.remove("boot_flat"); say("auto-abrir desactivado"); }
                else {
                    Apps.App a = list.get(p - 1);
                    e.putString("boot_flat", a.flat());
                    say("al iniciar se abrirá: " + a.label);
                }
                e.apply();
                d.dismiss();
            }
        });
        d.show();
    }

    void menu() {
        String bootFlat = prefs.getString("boot_flat", null);
        Apps.App bootApp = bootFlat == null ? null : Apps.byFlat(this, bootFlat);
        String bootLabel = bootApp != null ? bootApp.label : (bootFlat != null ? "app no instalada" : "desactivado");
        String[] items = {
                "Auto-abrir al iniciar: " + bootLabel,
                "Elegir launcher predeterminado",
                "Ajustes de Android",
                "Comando de voz",
                "Recargar lista de apps",
                "Restablecer todos los accesos",
                "Acerca de TW Core",
        };
        new AlertDialog.Builder(this, R.style.TWDialog)
                .setTitle("TW Core")
                .setItems(items, new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int w) {
                        switch (w) {
                            case 0: bootPick(); break;
                            case 1:
                                if (!startSafe(new Intent(Settings.ACTION_HOME_SETTINGS)))
                                    startSafe(new Intent(Settings.ACTION_SETTINGS));
                                break;
                            case 2: startSafe(new Intent(Settings.ACTION_SETTINGS)); break;
                            case 3: voice.listen(); break;
                            case 4: Apps.invalidate(); refreshTiles(); say("apps recargadas"); break;
                            case 5:
                                SharedPreferences.Editor e = prefs.edit();
                                for (String id : IDS) e.remove("slot_" + id);
                                e.apply();
                                refreshTiles();
                                say("accesos restablecidos");
                                break;
                            default:
                                say("TW Core 2.1 · launcher ligero · ecualizador integrado");
                        }
                    }
                })
                .show();
    }
}
