package ec.mao.gpscarro;

import android.Manifest;
import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.provider.Settings;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.List;

/** Pantalla única: elegir modo (teléfono o radio), iniciar/detener y ver el estado. */
public class MainActivity extends Activity {
    private static final int REQ_PERMS = 10;
    private static final int BLUE = Color.parseColor("#1565C0");
    private static final int GREEN = Color.parseColor("#2E7D32");
    private static final int RED = Color.parseColor("#C62828");
    private static final int GREY = Color.parseColor("#9E9E9E");

    private SharedPreferences prefs;
    private Button btnSender, btnReceiver, btnStart;
    private TextView tvStatus, tvDetail, tvHelp;
    private LinearLayout extras;
    private final Handler ui = new Handler(Looper.getMainLooper());

    private final Runnable refresh = new Runnable() {
        @Override public void run() {
            render();
            ui.postDelayed(this, 1000);
        }
    };

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        prefs = getSharedPreferences(Common.PREFS, Context.MODE_PRIVATE);
        buildUi();
        render();
    }

    @Override protected void onResume() { super.onResume(); ui.post(refresh); }
    @Override protected void onPause() { super.onPause(); ui.removeCallbacks(refresh); }

    private String mode() { return prefs.getString(Common.KEY_MODE, ""); }

    private int dp(int v) { return Math.round(v * getResources().getDisplayMetrics().density); }

    private Button bigButton(String text, int color) {
        Button bt = new Button(this);
        bt.setText(text);
        bt.setAllCaps(false);
        bt.setTextSize(18);
        bt.setTextColor(Color.WHITE);
        bt.setTypeface(Typeface.DEFAULT_BOLD);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(color);
        bg.setCornerRadius(dp(14));
        bt.setBackground(bg);
        bt.setPadding(dp(12), dp(14), dp(12), dp(14));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(10);
        bt.setLayoutParams(lp);
        return bt;
    }

    private void tint(Button bt, int color) {
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(color);
        bg.setCornerRadius(dp(14));
        bt.setBackground(bg);
    }

    private TextView text(float size, boolean bold) {
        TextView t = new TextView(this);
        t.setTextSize(size);
        t.setTextColor(Color.parseColor("#212121"));
        if (bold) t.setTypeface(Typeface.DEFAULT_BOLD);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(12);
        t.setLayoutParams(lp);
        return t;
    }

    private void buildUi() {
        ScrollView sv = new ScrollView(this);
        sv.setBackgroundColor(Color.parseColor("#F5F7FA"));
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(20), dp(28), dp(20), dp(28));
        sv.addView(root);

        TextView title = text(26, true);
        title.setText("GPS Carro");
        title.setTextColor(BLUE);
        title.setGravity(Gravity.CENTER_HORIZONTAL);
        root.addView(title);

        TextView sub = text(15, false);
        sub.setText("Comparte el GPS del teléfono con la radio del carro por el hotspot. Instala esta misma app en los dos equipos y elige qué es cada uno:");
        sub.setGravity(Gravity.CENTER_HORIZONTAL);
        root.addView(sub);

        btnSender = bigButton("📱  Este es el TELÉFONO (envía GPS)", GREY);
        btnReceiver = bigButton("🚗  Esta es la RADIO (recibe GPS)", GREY);
        root.addView(btnSender);
        root.addView(btnReceiver);
        btnSender.setOnClickListener(v -> setMode(Common.MODE_SENDER));
        btnReceiver.setOnClickListener(v -> setMode(Common.MODE_RECEIVER));

        btnStart = bigButton("Iniciar", GREEN);
        btnStart.setTextSize(22);
        root.addView(btnStart);
        btnStart.setOnClickListener(v -> toggle());

        tvStatus = text(19, true);
        root.addView(tvStatus);
        tvDetail = text(16, false);
        tvDetail.setTypeface(Typeface.MONOSPACE);
        root.addView(tvDetail);

        extras = new LinearLayout(this);
        extras.setOrientation(LinearLayout.VERTICAL);
        root.addView(extras);

        tvHelp = text(15, false);
        tvHelp.setTextColor(Color.parseColor("#424242"));
        root.addView(tvHelp);

        setContentView(sv);
    }

    private void setMode(String m) {
        if (Common.running && !m.equals(mode())) stopAll();
        prefs.edit().putString(Common.KEY_MODE, m).apply();
        render();
    }

    private void render() {
        String m = mode();
        tint(btnSender, Common.MODE_SENDER.equals(m) ? BLUE : GREY);
        tint(btnReceiver, Common.MODE_RECEIVER.equals(m) ? BLUE : GREY);
        btnStart.setVisibility(m.isEmpty() ? View.GONE : View.VISIBLE);
        btnStart.setText(Common.running ? "Detener" : "Iniciar");
        tint(btnStart, Common.running ? RED : GREEN);
        tvStatus.setText(m.isEmpty() ? "Elige un modo para empezar." : Common.status);
        tvDetail.setText(Common.detail);
        tvDetail.setVisibility(Common.detail.isEmpty() ? View.GONE : View.VISIBLE);

        if (!m.equals(extras.getTag())) {
            extras.removeAllViews();
            extras.setTag(m);
            if (Common.MODE_SENDER.equals(m)) {
                Button hs = bigButton("Abrir ajustes del hotspot", Color.parseColor("#455A64"));
                hs.setOnClickListener(v -> openHotspot());
                extras.addView(hs);
                Button bat = bigButton("Quitar ahorro de batería a la app", Color.parseColor("#455A64"));
                bat.setOnClickListener(v -> askBattery());
                extras.addView(bat);
                tvHelp.setText("Pasos en el teléfono:\n"
                        + "1. Activa el hotspot (Zona Wi-Fi) del teléfono.\n"
                        + "2. Activa la ubicación (GPS) del teléfono.\n"
                        + "3. Toca Iniciar y acepta los permisos (ubicación: \"Mientras se usa la app\"; notificaciones: Permitir).\n"
                        + "4. Toca \"Quitar ahorro de batería\" una sola vez para que no se corte con la pantalla apagada.\n"
                        + "La app sigue funcionando en segundo plano mientras veas la notificación de GPS Carro.");
            } else if (Common.MODE_RECEIVER.equals(m)) {
                Button wifi = bigButton("Abrir Wi-Fi (conectar al hotspot)", Color.parseColor("#455A64"));
                wifi.setOnClickListener(v -> safeStart(new Intent(Settings.ACTION_WIFI_SETTINGS)));
                extras.addView(wifi);
                Button dev = bigButton("Abrir Opciones de desarrollador", Color.parseColor("#455A64"));
                dev.setOnClickListener(v -> openDeveloper());
                extras.addView(dev);
                tvHelp.setText("Pasos en la radio (solo la primera vez):\n"
                        + "1. Conecta la radio por Wi-Fi al hotspot del teléfono.\n"
                        + "2. Activa las Opciones de desarrollador: Ajustes > Acerca de > toca 7 veces \"Número de compilación\" (en algunas radios piden la clave 7890, 8888 o 1234).\n"
                        + "3. En Opciones de desarrollador busca \"Seleccionar app de ubicación simulada\" y elige GPS Carro.\n"
                        + "4. Toca Iniciar. Desde ahí, cada vez que enciendas la radio, la app arranca sola.\n"
                        + "5. Abre Waze o Google Maps en la radio: ya usarán el GPS del teléfono.");
            } else {
                tvHelp.setText("");
            }
        }
    }

    private void toggle() {
        if (Common.running) {
            stopAll();
            render();
            return;
        }
        List<String> need = new ArrayList<>();
        if (checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
            need.add(Manifest.permission.ACCESS_FINE_LOCATION);
            need.add(Manifest.permission.ACCESS_COARSE_LOCATION);
        }
        if (Build.VERSION.SDK_INT >= 33
                && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            need.add(Manifest.permission.POST_NOTIFICATIONS);
        }
        if (!need.isEmpty()) {
            requestPermissions(need.toArray(new String[0]), REQ_PERMS);
            return;
        }
        startSelected();
    }

    @Override
    public void onRequestPermissionsResult(int code, String[] perms, int[] results) {
        super.onRequestPermissionsResult(code, perms, results);
        if (code != REQ_PERMS) return;
        if (checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED) {
            startSelected();
        } else if (Common.MODE_RECEIVER.equals(mode())) {
            // La radio no necesita su propio GPS para simular la ubicación.
            startSelected();
        } else {
            Toast.makeText(this, "Sin permiso de ubicación la app no puede leer el GPS", Toast.LENGTH_LONG).show();
        }
    }

    private void startSelected() {
        Class<?> svc = Common.MODE_SENDER.equals(mode()) ? SenderService.class : ReceiverService.class;
        try {
            startForegroundService(new Intent(this, svc));
            Common.running = true;
            Common.status = "Iniciando...";
        } catch (Exception e) {
            Common.status = "No se pudo iniciar: " + e.getMessage();
        }
        render();
    }

    private void stopAll() {
        stopService(new Intent(this, SenderService.class));
        stopService(new Intent(this, ReceiverService.class));
        Common.running = false;
        Common.status = "Detenido";
        Common.detail = "";
    }

    private void openHotspot() {
        Intent i = new Intent();
        i.setClassName("com.android.settings", "com.android.settings.TetherSettings");
        if (!safeStart(i)) {
            Intent s = new Intent("com.android.settings.WIFI_HOTSPOT_SETTINGS");
            if (!safeStart(s)) safeStart(new Intent(Settings.ACTION_WIRELESS_SETTINGS));
        }
    }

    private void openDeveloper() {
        if (!safeStart(new Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS))) {
            Toast.makeText(this, "Primero activa las Opciones de desarrollador (paso 2)", Toast.LENGTH_LONG).show();
            safeStart(new Intent(Settings.ACTION_DEVICE_INFO_SETTINGS));
        }
    }

    private void askBattery() {
        PowerManager pm = getSystemService(PowerManager.class);
        if (pm.isIgnoringBatteryOptimizations(getPackageName())) {
            Toast.makeText(this, "Listo: la app ya no tiene ahorro de batería", Toast.LENGTH_LONG).show();
            return;
        }
        Intent i = new Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                Uri.parse("package:" + getPackageName()));
        if (!safeStart(i)) safeStart(new Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS));
    }

    private boolean safeStart(Intent i) {
        try {
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(i);
            return true;
        } catch (Exception e) {
            return false;
        }
    }
}
