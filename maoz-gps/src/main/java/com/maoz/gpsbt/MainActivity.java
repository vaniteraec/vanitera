package com.maoz.gpsbt;

import android.app.Activity;
import android.app.AlertDialog;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Typeface;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/** Pantalla simple: eliges la pantalla del carro (emparejada por Bluetooth) y empiezas a enviar. */
public class MainActivity extends Activity {
    private TextView status, device;
    private Button go;
    private final Handler h = new Handler(Looper.getMainLooper());
    private final Runnable tick = new Runnable() { public void run() { refresh(); h.postDelayed(this, 1000); } };

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setGravity(Gravity.CENTER_HORIZONTAL);
        int pad = dp(24);
        root.setPadding(pad, pad, pad, pad);
        root.setBackgroundColor(0xFF120C22);

        TextView title = text("MAOZ GPS", 28, 0xFFFFFFFF);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        root.addView(title);
        root.addView(text("Envía la ubicación de este celular a la pantalla del carro, por Bluetooth.", 15, 0xFFCFC6E6));

        device = text("", 16, 0xFFB9A4FF);
        device.setPadding(0, dp(18), 0, dp(6));
        root.addView(device);

        Button pick = button("1. Elegir la pantalla del carro");
        pick.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { chooseDevice(); } });
        root.addView(pick);

        go = button("2. Iniciar envío");
        go.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { toggle(); } });
        root.addView(go);

        status = text("", 16, 0xFFFFFFFF);
        status.setPadding(0, dp(18), 0, 0);
        root.addView(status);

        root.addView(text("Antes de empezar: en los ajustes de este celular, empareja la pantalla del carro por Bluetooth. "
                + "Mantén el GPS encendido. Puedes dejar el celular en el tablero, sin tocarlo.", 13, 0xFF9C92B8));
        setContentView(root);
    }

    @Override protected void onResume() { super.onResume(); refresh(); h.post(tick); }
    @Override protected void onPause() { super.onPause(); h.removeCallbacks(tick); }

    private void refresh() {
        SharedPreferences p = getSharedPreferences(GpsService.PREFS, 0);
        String name = p.getString(GpsService.K_NAME, null);
        device.setText(name == null ? "Pantalla: no elegida" : "Pantalla: " + name);
        go.setText(GpsService.running ? "Detener envío" : "2. Iniciar envío");
        status.setText(GpsService.running ? GpsService.state : "Detenido");
    }

    private void chooseDevice() {
        if (!permissionsOk()) return;
        BluetoothAdapter bt = BluetoothAdapter.getDefaultAdapter();
        if (bt == null) { toast("Este celular no tiene Bluetooth"); return; }
        Set<BluetoothDevice> set = bt.getBondedDevices();
        final List<BluetoothDevice> devs = new ArrayList<BluetoothDevice>(set);
        if (devs.isEmpty()) { toast("Primero empareja la pantalla del carro en Bluetooth"); return; }
        String[] names = new String[devs.size()];
        for (int i = 0; i < devs.size(); i++) names[i] = devs.get(i).getName() + "  (" + devs.get(i).getAddress() + ")";
        new AlertDialog.Builder(this).setTitle("¿Cuál es la pantalla del carro?").setItems(names, new android.content.DialogInterface.OnClickListener() {
            public void onClick(android.content.DialogInterface d, int which) {
                BluetoothDevice dev = devs.get(which);
                getSharedPreferences(GpsService.PREFS, 0).edit()
                        .putString(GpsService.K_DEV, dev.getAddress()).putString(GpsService.K_NAME, dev.getName()).apply();
                refresh();
            }
        }).show();
    }

    private void toggle() {
        if (GpsService.running) {
            stopService(new Intent(this, GpsService.class));
            refresh();
            return;
        }
        if (getSharedPreferences(GpsService.PREFS, 0).getString(GpsService.K_DEV, null) == null) {
            toast("Primero elige la pantalla del carro");
            return;
        }
        if (!permissionsOk()) return;
        startService(new Intent(this, GpsService.class));
        h.postDelayed(new Runnable() { public void run() { refresh(); } }, 500);
    }

    /** Pide los permisos que faltan. Devuelve true si ya están todos. */
    private boolean permissionsOk() {
        List<String> need = new ArrayList<String>();
        if (checkSelfPermission("android.permission.ACCESS_FINE_LOCATION") != android.content.pm.PackageManager.PERMISSION_GRANTED)
            need.add("android.permission.ACCESS_FINE_LOCATION");
        if (Build.VERSION.SDK_INT >= 31 && checkSelfPermission("android.permission.BLUETOOTH_CONNECT") != android.content.pm.PackageManager.PERMISSION_GRANTED)
            need.add("android.permission.BLUETOOTH_CONNECT");
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission("android.permission.POST_NOTIFICATIONS") != android.content.pm.PackageManager.PERMISSION_GRANTED)
            need.add("android.permission.POST_NOTIFICATIONS");
        if (need.isEmpty()) return true;
        requestPermissions(need.toArray(new String[0]), 7);
        return false;
    }

    @Override public void onRequestPermissionsResult(int req, String[] perms, int[] res) {
        refresh();
        if (res.length == 0 || res[0] != android.content.pm.PackageManager.PERMISSION_GRANTED)
            toast("Sin el permiso de ubicación no se puede enviar el GPS");
    }

    private void toast(String m) { Toast.makeText(this, m, Toast.LENGTH_LONG).show(); }

    private TextView text(String t, int sp, int color) {
        TextView v = new TextView(this);
        v.setText(t);
        v.setTextSize(sp);
        v.setTextColor(color);
        v.setPadding(0, dp(6), 0, dp(6));
        return v;
    }

    private Button button(String t) {
        Button b = new Button(this);
        b.setText(t);
        b.setAllCaps(false);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = dp(12);
        b.setLayoutParams(lp);
        return b;
    }

    private int dp(int v) { return (int) (v * getResources().getDisplayMetrics().density + 0.5f); }
}
