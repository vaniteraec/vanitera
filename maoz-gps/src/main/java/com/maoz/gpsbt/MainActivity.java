package com.maoz.gpsbt;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.NotificationManager;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothClass;
import android.bluetooth.BluetoothDevice;
import android.content.BroadcastReceiver;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.ParcelUuid;
import android.os.Parcelable;
import android.os.PowerManager;
import android.os.SystemClock;
import android.provider.Settings;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

/** Pantalla de MAOZ GPS: eliges la pantalla del carro, empiezas a enviar y, si algo falla, «Probar conexión» dice qué. */
public class MainActivity extends Activity {
    static final int BG = 0xFF120C22, CARD = 0xFF1E1535, CARD2 = 0xFF2A2045, PURPLE = 0xFF8E5CF7, RED = 0xFFE53935,
            GREEN = 0xFF2EAD5B, AMBER = 0xFFF2A007, TEXT = 0xFFF7F5FC, MUTED = 0xFFB3ABCB;

    private TextView stTitle, stDetail, stExtra, devName, devSub, goBtn, autoKnob;
    private View dot;
    private LinearLayout autoSw;
    private final Handler h = new Handler(Looper.getMainLooper());
    private final Runnable tick = new Runnable() { public void run() { refresh(); h.postDelayed(this, 1000); } };
    private boolean pendingStart;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        if (Build.VERSION.SDK_INT >= 21) getWindow().setStatusBarColor(BG);
        ScrollView sv = new ScrollView(this);
        sv.setBackgroundColor(BG);
        sv.setFillViewport(true);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        int pad = dp(20);
        root.setPadding(pad, dp(28), pad, pad);
        sv.addView(root);

        TextView title = text("GPS Android", 30, TEXT, true);
        root.addView(title);
        TextView sub = text("Tu ubicación en la pantalla del carro, por Bluetooth. Sin datos ni internet.", 15, MUTED, false);
        sub.setPadding(0, dp(2), 0, dp(14));
        root.addView(sub);

        // estado
        LinearLayout st = card(root);
        LinearLayout top = new LinearLayout(this);
        top.setGravity(Gravity.CENTER_VERTICAL);
        dot = new View(this);
        top.addView(dot, new LinearLayout.LayoutParams(dp(14), dp(14)));
        stTitle = text("", 19, TEXT, true);
        stTitle.setPadding(dp(12), 0, 0, 0);
        top.addView(stTitle, new LinearLayout.LayoutParams(0, -2, 1f));
        st.addView(top);
        stDetail = text("", 14, MUTED, false);
        stDetail.setPadding(0, dp(8), 0, 0);
        st.addView(stDetail);
        stExtra = text("", 13, 0xFF9C92B8, false);
        stExtra.setPadding(0, dp(4), 0, 0);
        st.addView(stExtra);

        // pantalla elegida
        LinearLayout dv = card(root);
        LinearLayout drow = new LinearLayout(this);
        drow.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout dcol = new LinearLayout(this);
        dcol.setOrientation(LinearLayout.VERTICAL);
        TextView dl = text("PANTALLA DEL CARRO", 11, MUTED, true);
        dl.setLetterSpacing(0.08f);
        dcol.addView(dl);
        devName = text("", 18, TEXT, true);
        devName.setPadding(0, dp(4), 0, 0);
        dcol.addView(devName);
        devSub = text("", 13, MUTED, false);
        dcol.addView(devSub);
        drow.addView(dcol, new LinearLayout.LayoutParams(0, -2, 1f));
        TextView change = pill("Cambiar", CARD2, TEXT);
        change.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { chooseDevice(); } });
        drow.addView(change);
        dv.addView(drow);

        // botón principal
        goBtn = pill("", PURPLE, 0xFFFFFFFF);
        goBtn.setTextSize(19);
        goBtn.setPadding(0, dp(18), 0, dp(18));
        goBtn.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { toggle(); } });
        LinearLayout.LayoutParams glp = new LinearLayout.LayoutParams(-1, -2);
        glp.topMargin = dp(4);
        root.addView(goBtn, glp);

        LinearLayout two = new LinearLayout(this);
        TextView test = pill("Probar conexión", CARD, TEXT);
        test.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { runTest(); } });
        TextView bts = pill("Bluetooth", CARD, TEXT);
        bts.setOnClickListener(new View.OnClickListener() { public void onClick(View v) {
            try { startActivity(new Intent(Settings.ACTION_BLUETOOTH_SETTINGS)); } catch (Throwable ignored) { } } });
        LinearLayout.LayoutParams l1 = new LinearLayout.LayoutParams(0, -2, 1.4f);
        l1.rightMargin = dp(10);
        two.addView(test, l1);
        two.addView(bts, new LinearLayout.LayoutParams(0, -2, 1f));
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(-1, -2);
        tlp.topMargin = dp(10);
        tlp.bottomMargin = dp(12);
        root.addView(two, tlp);

        // empezar solo
        LinearLayout au = card(root);
        LinearLayout arow = new LinearLayout(this);
        arow.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout acol = new LinearLayout(this);
        acol.setOrientation(LinearLayout.VERTICAL);
        acol.addView(text("Empezar solo al subir al carro", 16, TEXT, true));
        TextView as = text("Cuando el celular se conecta a la radio por Bluetooth empieza a enviar, y al bajarte se detiene.", 13, MUTED, false);
        as.setPadding(0, dp(3), dp(10), 0);
        acol.addView(as);
        arow.addView(acol, new LinearLayout.LayoutParams(0, -2, 1f));
        autoSw = new LinearLayout(this);
        autoSw.setPadding(dp(3), dp(3), dp(3), dp(3));
        autoKnob = new TextView(this);
        GradientDrawable k = new GradientDrawable();
        k.setShape(GradientDrawable.OVAL);
        k.setColor(0xFFFFFFFF);
        autoKnob.setBackground(k);
        autoSw.addView(autoKnob, new LinearLayout.LayoutParams(dp(22), dp(22)));
        arow.addView(autoSw, new LinearLayout.LayoutParams(dp(52), dp(28)));
        arow.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { toggleAuto(); } });
        au.addView(arow);

        // ayuda
        LinearLayout hp = card(root);
        hp.addView(text("Cómo se usa", 16, TEXT, true));
        TextView steps = text("1. En la radio, abre MAOZ (3.6 o más nuevo). En Ajustes → MAOZ → «GPS del celular» sale el nombre de su Bluetooth.\n"
                + "2. Empareja este celular con ese nombre (Ajustes → Bluetooth). Si no aparece, en la radio toca «Hacer visible la radio».\n"
                + "3. Aquí toca «Cambiar», elige ese mismo nombre y luego «Iniciar envío».\n"
                + "4. Deja el GPS del celular encendido. Puedes bloquearlo y dejarlo en el tablero.\n\n"
                + "Si dice «Sin conexión», toca «Probar conexión»: te dice en qué paso se corta.\n\n"
                + "¿El Bluetooth del celular dice «Conectado para llamadas y audio»? Es normal: el GPS va por un canal "
                + "de datos aparte que Android no muestra en esa lista. Lo que vale es el estado de arriba: "
                + "«Conectado · GPS» quiere decir que el mapa de la radio ya te sigue. No hace falta compartir internet.", 14, MUTED, false);
        steps.setPadding(0, dp(6), 0, 0);
        steps.setLineSpacing(dp(3), 1f);
        hp.addView(steps);

        setContentView(sv);
        handleStartExtra(getIntent());
    }

    @Override protected void onNewIntent(Intent i) { super.onNewIntent(i); handleStartExtra(i); }

    /** Viene de la notificación «Conectado al carro · toca para mandar tu GPS». */
    private void handleStartExtra(Intent i) {
        if (i == null || !i.getBooleanExtra(BtReceiver.EXTRA_START, false)) return;
        i.removeExtra(BtReceiver.EXTRA_START);
        try { ((NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE)).cancel(2); } catch (Throwable ignored) { }
        if (!GpsService.running) { pendingStart = true; toggle(); }
    }

    @Override protected void onResume() { super.onResume(); refresh(); h.post(tick); }
    @Override protected void onPause() { super.onPause(); h.removeCallbacks(tick); }

    private SharedPreferences prefs() { return getSharedPreferences(GpsService.PREFS, 0); }

    private void refresh() {
        SharedPreferences p = prefs();
        String name = p.getString(GpsService.K_NAME, null);
        devName.setText(name == null ? "No elegida" : name);
        devSub.setText(name == null ? "Toca «Cambiar» y elige la radio" : p.getString(GpsService.K_DEV, "") + (GpsService.connected && GpsService.how.length() > 0 ? " · por: " + GpsService.how : ""));
        int c;
        String t, d = GpsService.detail, x = "";
        if (!GpsService.running) {
            c = 0xFF6B6385;
            t = GpsService.state.startsWith("Android no") || GpsService.state.startsWith("Detenido:") ? GpsService.state : "Detenido";
            if (name == null) d = "Primero elige la pantalla del carro.";
        } else if (GpsService.connected) {
            c = GpsService.state.contains("buscando") ? AMBER : GREEN;
            t = GpsService.state;
            long s = (SystemClock.elapsedRealtime() - GpsService.connectedSince) / 1000;
            x = GpsService.sent + " ubicaciones enviadas · conectado hace " + (s < 120 ? s + " s" : (s / 60) + " min");
        } else {
            c = GpsService.state.startsWith("Sin conexión") || GpsService.state.startsWith("Se cortó") ? RED : AMBER;
            t = GpsService.state;
        }
        GradientDrawable g = new GradientDrawable();
        g.setShape(GradientDrawable.OVAL);
        g.setColor(c);
        dot.setBackground(g);
        stTitle.setText(t);
        stDetail.setText(d);
        stDetail.setVisibility(d == null || d.length() == 0 ? View.GONE : View.VISIBLE);
        stExtra.setText(x);
        stExtra.setVisibility(x.length() == 0 ? View.GONE : View.VISIBLE);
        goBtn.setText(GpsService.running ? "Detener envío" : "Iniciar envío");
        goBtn.setBackground(round(GpsService.running ? RED : PURPLE, 16));
        boolean auto = p.getBoolean(GpsService.K_AUTO, false);
        autoSw.setBackground(round(auto ? PURPLE : CARD2, 14));
        autoSw.setGravity((auto ? Gravity.RIGHT : Gravity.LEFT) | Gravity.CENTER_VERTICAL);
    }

    // ── elegir la radio ──

    private void chooseDevice() {
        if (!permissionsOk()) return;
        BluetoothAdapter bt = BluetoothAdapter.getDefaultAdapter();
        if (bt == null) { toast("Este celular no tiene Bluetooth"); return; }
        if (!bt.isEnabled()) { toast("Enciende el Bluetooth del celular"); return; }
        final List<BluetoothDevice> devs = new ArrayList<BluetoothDevice>(bt.getBondedDevices());
        if (devs.isEmpty()) { toast("Primero empareja la pantalla del carro en Ajustes → Bluetooth"); return; }
        // primero lo que parece un carro (radio / manos libres)
        Collections.sort(devs, new Comparator<BluetoothDevice>() { public int compare(BluetoothDevice a, BluetoothDevice b) {
            return (looksCar(b) ? 1 : 0) - (looksCar(a) ? 1 : 0); } });
        String[] names = new String[devs.size()];
        for (int i = 0; i < devs.size(); i++) {
            BluetoothDevice d = devs.get(i);
            names[i] = (looksCar(d) ? "🚗 " : "") + nameOf(d) + "\n" + d.getAddress();
        }
        new AlertDialog.Builder(this, AlertDialog.THEME_DEVICE_DEFAULT_DARK).setTitle("¿Cuál es la pantalla del carro?")
                .setItems(names, new DialogInterface.OnClickListener() { public void onClick(DialogInterface di, int which) {
                    BluetoothDevice dev = devs.get(which);
                    prefs().edit().putString(GpsService.K_DEV, dev.getAddress()).putString(GpsService.K_NAME, nameOf(dev))
                            .putInt(GpsService.K_METHOD, 0).apply();
                    if (GpsService.running) { stopService(new Intent(MainActivity.this, GpsService.class)); h.postDelayed(new Runnable() { public void run() { toggle(); } }, 400); }
                    refresh();
                }})
                .setNegativeButton("Cancelar", null).show();
    }

    static boolean looksCar(BluetoothDevice d) {
        try {
            BluetoothClass c = d.getBluetoothClass();
            if (c == null) return false;
            int dc = c.getDeviceClass();
            return dc == BluetoothClass.Device.AUDIO_VIDEO_CAR_AUDIO || dc == BluetoothClass.Device.AUDIO_VIDEO_HANDSFREE;
        } catch (Throwable e) {
            return false;
        }
    }

    static String nameOf(BluetoothDevice d) {
        try { String n = d.getName(); return n == null || n.length() == 0 ? d.getAddress() : n; } catch (Throwable e) { return d.getAddress(); }
    }

    // ── iniciar / detener ──

    private void toggle() {
        if (GpsService.running) {
            stopService(new Intent(this, GpsService.class));
            refresh();
            return;
        }
        if (prefs().getString(GpsService.K_DEV, null) == null) { toast("Primero elige la pantalla del carro"); return; }
        if (!permissionsOk()) { pendingStart = true; return; }
        pendingStart = false;
        try {
            Intent s = new Intent(this, GpsService.class);
            if (Build.VERSION.SDK_INT >= 26) startForegroundService(s); else startService(s);
        } catch (Throwable e) {
            toast("Android no dejó empezar: " + e.getClass().getSimpleName());
        }
        h.postDelayed(new Runnable() { public void run() { refresh(); } }, 500);
    }

    private void toggleAuto() {
        final SharedPreferences p = prefs();
        boolean on = !p.getBoolean(GpsService.K_AUTO, false);
        p.edit().putBoolean(GpsService.K_AUTO, on).apply();
        refresh();
        if (!on) return;
        if (p.getString(GpsService.K_DEV, null) == null) toast("Elige también la pantalla del carro");
        // sin ahorro de batería, Android deja empezar el envío aunque la app esté cerrada
        try {
            PowerManager pm = (PowerManager) getSystemService(Context.POWER_SERVICE);
            if (Build.VERSION.SDK_INT >= 23 && !pm.isIgnoringBatteryOptimizations(getPackageName()))
                startActivity(new Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:" + getPackageName())));
        } catch (Throwable ignored) { }
        if (!BtReceiver.canStartAlone(this)) {
            new AlertDialog.Builder(this, AlertDialog.THEME_DEVICE_DEFAULT_DARK).setTitle("Para empezar solo")
                    .setMessage("Android solo da el GPS a una app cerrada si la ubicación está en «Permitir todo el tiempo».\n\n"
                            + "Si prefieres no darlo, al subir al carro te sale una notificación: la tocas y empieza.")
                    .setPositiveButton("Dar permiso", new DialogInterface.OnClickListener() { public void onClick(DialogInterface d, int w) {
                        if (Build.VERSION.SDK_INT >= 29) requestPermissions(new String[]{"android.permission.ACCESS_BACKGROUND_LOCATION"}, 8);
                    }})
                    .setNegativeButton("Usar la notificación", null).show();
        }
    }

    /** Pide los permisos que faltan. Devuelve true si ya están todos. */
    private boolean permissionsOk() {
        if (Build.VERSION.SDK_INT < 23) return true;
        List<String> need = new ArrayList<String>();
        if (checkSelfPermission("android.permission.ACCESS_FINE_LOCATION") != PackageManager.PERMISSION_GRANTED)
            need.add("android.permission.ACCESS_FINE_LOCATION");
        if (Build.VERSION.SDK_INT >= 31 && checkSelfPermission("android.permission.BLUETOOTH_CONNECT") != PackageManager.PERMISSION_GRANTED)
            need.add("android.permission.BLUETOOTH_CONNECT");
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission("android.permission.POST_NOTIFICATIONS") != PackageManager.PERMISSION_GRANTED)
            need.add("android.permission.POST_NOTIFICATIONS");
        if (need.isEmpty()) return true;
        requestPermissions(need.toArray(new String[0]), 7);
        return false;
    }

    @Override public void onRequestPermissionsResult(int req, String[] perms, int[] res) {
        refresh();
        if (req != 7) return;
        boolean ok = true;
        for (int i = 0; i < perms.length; i++)
            if (res[i] != PackageManager.PERMISSION_GRANTED && !perms[i].endsWith("POST_NOTIFICATIONS")) ok = false;
        if (!ok) { toast("Sin los permisos de ubicación y Bluetooth no se puede enviar el GPS"); pendingStart = false; return; }
        if (pendingStart) toggle();
    }

    // ── probar conexión ──

    private TextView testOut;
    private volatile boolean testing;

    /** Prueba paso a paso y muestra el resultado (para mandarle una foto a Claude si algo falla). */
    private void runTest() {
        if (testing) return;
        if (!permissionsOk()) return;
        final String addr = prefs().getString(GpsService.K_DEV, null);
        if (addr == null) { toast("Primero elige la pantalla del carro"); return; }
        final boolean wasRunning = GpsService.running;
        if (wasRunning) stopService(new Intent(this, GpsService.class));
        testOut = text("Probando… puede tardar hasta un minuto.\n", 14, TEXT, false);
        testOut.setTypeface(Typeface.MONOSPACE);
        testOut.setTextSize(12.5f);
        int p = dp(20);
        testOut.setPadding(p, dp(12), p, p);
        ScrollView sc = new ScrollView(this);
        sc.addView(testOut);
        new AlertDialog.Builder(this, AlertDialog.THEME_DEVICE_DEFAULT_DARK).setTitle("Probar conexión").setView(sc)
                .setPositiveButton("Cerrar", null)
                .setNeutralButton("Copiar", new DialogInterface.OnClickListener() { public void onClick(DialogInterface d, int w) {
                    try {
                        ((ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE)).setPrimaryClip(ClipData.newPlainText("GPS Android", testOut.getText()));
                        toast("Copiado");
                    } catch (Throwable ignored) { }
                }}).show();
        testing = true;
        new Thread(new Runnable() { public void run() {
            try { test(addr); } catch (Throwable e) { add("Error en la prueba: " + e); }
            testing = false;
            if (wasRunning) h.post(new Runnable() { public void run() { toggle(); } });
        } }, "MaozGpsTest").start();
    }

    private void add(final String line) {
        h.post(new Runnable() { public void run() { if (testOut != null) testOut.append(line + "\n"); } });
    }

    private void test(String addr) {
        add("Celular: Android " + Build.VERSION.RELEASE + " · " + Build.MANUFACTURER + " " + Build.MODEL);
        BluetoothAdapter bt = BluetoothAdapter.getDefaultAdapter();
        if (bt == null) { add("✗ Este celular no tiene Bluetooth"); return; }
        if (!bt.isEnabled()) { add("✗ El Bluetooth del celular está apagado"); return; }
        BluetoothDevice d = bt.getRemoteDevice(addr);
        add("Pantalla elegida: " + nameOf(d) + " (" + addr + ")");
        add((d.getBondState() == BluetoothDevice.BOND_BONDED ? "✓ Emparejada" : "✗ NO emparejada: emparéjala en Ajustes → Bluetooth")
                + " · tipo: " + kind(d));
        add("");
        add("Servicios que anuncia la radio:");
        List<UUID> uu = sdp(d);
        if (uu == null) add("  (no respondió a la consulta)");
        else if (uu.isEmpty()) add("  (ninguno)");
        boolean maoz = false;
        if (uu != null) for (UUID u : uu) {
            String n = serviceName(u);
            if (n.startsWith("MAOZ")) maoz = true;
            add("  · " + n);
        }
        add(maoz ? "✓ La radio anuncia MAOZ GPS" : "✗ La radio NO anuncia MAOZ GPS");
        add("");
        add("Formas de conectar:");
        int okIdx = -1;
        boolean hello = false;
        for (int i = 0; i < GpsService.METHODS.length; i++) {
            GpsService.Try t = GpsService.tryOne(d, i);
            String secs = String.format(Locale.US, "%.1f s", t.ms / 1000f);
            if (t.socket != null) {
                add("  ✓ " + GpsService.METHODS[i] + ": conectó" + (t.hello ? " y MAOZ saludó" : " (sin saludo: MAOZ viejo)") + " · " + secs);
                try { t.socket.close(); } catch (Throwable ignored) { }
                okIdx = i;
                hello = t.hello;
                break;
            }
            add("  ✗ " + GpsService.METHODS[i] + ": " + shorten(t.error) + " · " + secs);
        }
        add("");
        if (okIdx >= 0) {
            prefs().edit().putInt(GpsService.K_METHOD, okIdx).apply();
            add("RESULTADO: funciona por «" + GpsService.METHODS[okIdx] + "». Toca «Iniciar envío».");
            if (!hello) add("Actualiza MAOZ en la radio a la 3.4 para que se reconecte mejor.");
        } else if (maoz) {
            add("RESULTADO: la radio tiene MAOZ escuchando, pero no acepta la conexión. Reinicia el Bluetooth del celular y vuelve a probar. "
                    + "Si sigue, en la radio: Ajustes → MAOZ → GPS del celular → Reintentar.");
        } else {
            add("RESULTADO: MAOZ no está escuchando en este Bluetooth de la radio. Revisa:\n"
                    + " 1) MAOZ 3.4 instalado y abierto en la radio.\n"
                    + " 2) En la radio, Ajustes → MAOZ → GPS del celular: ¿el nombre de la radio es «" + nameOf(d) + "»? "
                    + "Si es otro, la radio tiene dos Bluetooth: empareja este celular con el nombre que sale allí y elígelo aquí.\n"
                    + " 3) La radio también intenta llamar al celular: deja esta app con «Iniciar envío» activo un minuto.");
        }
    }

    private static String kind(BluetoothDevice d) {
        try {
            BluetoothClass c = d.getBluetoothClass();
            if (c == null) return "?";
            int dc = c.getDeviceClass();
            if (dc == BluetoothClass.Device.AUDIO_VIDEO_CAR_AUDIO) return "radio de carro";
            if (dc == BluetoothClass.Device.AUDIO_VIDEO_HANDSFREE) return "manos libres";
            int mj = c.getMajorDeviceClass();
            if (mj == BluetoothClass.Device.Major.PHONE) return "teléfono";
            if (mj == BluetoothClass.Device.Major.AUDIO_VIDEO) return "audio";
            if (mj == BluetoothClass.Device.Major.COMPUTER) return "computadora/tablet";
            return "clase " + Integer.toHexString(dc);
        } catch (Throwable e) {
            return "?";
        }
    }

    /** Pide a la radio la lista fresca de sus servicios (SDP). Null si no respondió en 10 s. */
    private List<UUID> sdp(BluetoothDevice d) {
        final Object lock = new Object();
        final List<UUID> got = new ArrayList<UUID>();
        final boolean[] done = {false};
        final String addr = d.getAddress();
        BroadcastReceiver r = new BroadcastReceiver() { public void onReceive(Context c, Intent i) {
            BluetoothDevice dd = i.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE);
            if (dd == null || !addr.equals(dd.getAddress())) return;
            Parcelable[] arr = i.getParcelableArrayExtra(BluetoothDevice.EXTRA_UUID);
            synchronized (lock) {
                if (arr != null) for (Parcelable p : arr) if (p instanceof ParcelUuid) got.add(((ParcelUuid) p).getUuid());
                done[0] = true;
                lock.notifyAll();
            }
        } };
        try {
            if (Build.VERSION.SDK_INT >= 33) registerReceiver(r, new IntentFilter(BluetoothDevice.ACTION_UUID), Context.RECEIVER_EXPORTED);
            else registerReceiver(r, new IntentFilter(BluetoothDevice.ACTION_UUID));
            if (!d.fetchUuidsWithSdp()) return null;
            synchronized (lock) {
                long end = SystemClock.elapsedRealtime() + 10000;
                while (!done[0] && SystemClock.elapsedRealtime() < end) lock.wait(500);
            }
            if (!done[0]) {
                // sin respuesta: lo que el celular recuerda de la radio
                ParcelUuid[] cached = d.getUuids();
                if (cached == null) return null;
                for (ParcelUuid p : cached) got.add(p.getUuid());
            }
            return got;
        } catch (Throwable e) {
            return null;
        } finally {
            try { unregisterReceiver(r); } catch (Throwable ignored) { }
        }
    }

    /** Nombre de un servicio Bluetooth (los de MAOZ también al revés: algunos Android dan los bytes invertidos). */
    static String serviceName(UUID u) {
        if (same(u, GpsService.UUID_GPS)) return "GPS Android (seguro)";
        if (same(u, GpsService.UUID_GPS_OPEN)) return "GPS Android (abierto)";
        String s = u.toString().toLowerCase(Locale.US);
        if (s.endsWith("-0000-1000-8000-00805f9b34fb") && s.startsWith("0000")) {
            int id = Integer.parseInt(s.substring(4, 8), 16);
            switch (id) {
                case 0x1101: return "Puerto serie (SPP)";
                case 0x1105: return "Envío de archivos";
                case 0x1108: case 0x1112: return "Auricular";
                case 0x110A: return "Audio (envía música)";
                case 0x110B: return "Audio (recibe música)";
                case 0x110C: case 0x110E: case 0x110F: return "Control de música";
                case 0x111E: return "Manos libres (carro)";
                case 0x111F: return "Manos libres (teléfono)";
                case 0x112E: return "Agenda (lee contactos)";
                case 0x112F: return "Agenda (da contactos)";
                case 0x1132: case 0x1133: case 0x1134: return "Mensajes";
                case 0x1200: return "Información del equipo";
                case 0x1115: case 0x1116: return "Red";
                default: return "0x" + Integer.toHexString(id);
            }
        }
        return s;
    }

    private static boolean same(UUID u, UUID mine) {
        if (u.equals(mine)) return true;
        // invertido byte a byte
        long msb = mine.getMostSignificantBits(), lsb = mine.getLeastSignificantBits();
        return u.equals(new UUID(Long.reverseBytes(lsb), Long.reverseBytes(msb)));
    }

    private static String shorten(String e) {
        if (e == null) return "";
        String l = e.toLowerCase(Locale.US);
        String hint = l.contains("discovery") ? " (la radio no tiene ese servicio)"
                : l.contains("read failed") || l.contains("ret: -1") ? " (la radio no aceptó)"
                : l.contains("timeout") || l.contains("timed out") ? " (no respondió)" : "";
        return (e.length() > 70 ? e.substring(0, 70) + "…" : e) + hint;
    }

    // ── vista ──

    private LinearLayout card(LinearLayout root) {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setBackground(round(CARD, 18));
        c.setPadding(dp(18), dp(16), dp(18), dp(16));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.bottomMargin = dp(12);
        root.addView(c, lp);
        return c;
    }

    private GradientDrawable round(int color, int r) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(dp(r));
        return g;
    }

    private TextView pill(String t, int bg, int fg) {
        TextView v = text(t, 15, fg, true);
        v.setGravity(Gravity.CENTER);
        v.setBackground(round(bg, 14));
        v.setPadding(dp(18), dp(12), dp(18), dp(12));
        return v;
    }

    private void toast(String m) { Toast.makeText(this, m, Toast.LENGTH_LONG).show(); }

    private TextView text(String t, float sp, int color, boolean bold) {
        TextView v = new TextView(this);
        v.setText(t);
        v.setTextSize(sp);
        v.setTextColor(color);
        if (bold) v.setTypeface(Typeface.DEFAULT_BOLD);
        return v;
    }

    private int dp(int v) { return (int) (v * getResources().getDisplayMetrics().density + 0.5f); }
}
