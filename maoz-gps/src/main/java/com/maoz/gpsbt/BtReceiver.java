package com.maoz.gpsbt;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.bluetooth.BluetoothDevice;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Build;

/**
 * «Empezar solo al subir al carro»: cuando el celular se conecta por Bluetooth a la radio, empieza a enviar el GPS;
 * al bajarse (se desconecta) se detiene solo a los 2 minutos. Si Android no deja empezar en segundo plano (falta
 * «Permitir siempre» en la ubicación o el ahorro de batería lo frena), deja una notificación: un toque y empieza.
 */
public class BtReceiver extends BroadcastReceiver {
    static final String EXTRA_START = "start";

    @Override public void onReceive(Context c, Intent intent) {
        try {
            SharedPreferences p = c.getSharedPreferences(GpsService.PREFS, 0);
            if (!p.getBoolean(GpsService.K_AUTO, false) || p.getString(GpsService.K_DEV, null) == null) return;
            BluetoothDevice d = intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE);
            if (!GpsService.isCar(d, p)) return;
            String a = intent.getAction();
            if (BluetoothDevice.ACTION_ACL_CONNECTED.equals(a)) {
                if (GpsService.running) { c.startService(new Intent(c, GpsService.class).setAction(GpsService.ACT_CAR_BACK)); return; }
                if (!canStartAlone(c)) { askTap(c); return; }
                try {
                    Intent s = new Intent(c, GpsService.class);
                    if (Build.VERSION.SDK_INT >= 26) c.startForegroundService(s); else c.startService(s);
                } catch (Throwable e) {
                    askTap(c);
                }
            } else if (BluetoothDevice.ACTION_ACL_DISCONNECTED.equals(a) && GpsService.running) {
                c.startService(new Intent(c, GpsService.class).setAction(GpsService.ACT_CAR_GONE));
            }
        } catch (Throwable ignored) { }
    }

    /** Ubicación «Permitir siempre» (Android 10+); sin ella Android no da el GPS a un servicio que empieza solo. */
    static boolean canStartAlone(Context c) {
        if (Build.VERSION.SDK_INT < 29) return true;
        return c.checkSelfPermission("android.permission.ACCESS_BACKGROUND_LOCATION") == android.content.pm.PackageManager.PERMISSION_GRANTED;
    }

    static void askTap(Context c) {
        try {
            NotificationManager nm = (NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE);
            if (Build.VERSION.SDK_INT >= 26)
                nm.createNotificationChannel(new NotificationChannel("auto", "Al subir al carro", NotificationManager.IMPORTANCE_HIGH));
            Intent open = new Intent(c, MainActivity.class).putExtra(EXTRA_START, true)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
            int fl = Build.VERSION.SDK_INT >= 23 ? PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT : PendingIntent.FLAG_UPDATE_CURRENT;
            PendingIntent pi = PendingIntent.getActivity(c, 3, open, fl);
            Notification.Builder b = Build.VERSION.SDK_INT >= 26 ? new Notification.Builder(c, "auto") : new Notification.Builder(c);
            b.setContentTitle("Conectado al carro").setContentText("Toca para mandar tu GPS a la pantalla")
                    .setSmallIcon(android.R.drawable.ic_menu_mylocation).setAutoCancel(true).setContentIntent(pi);
            nm.notify(2, b.build());
        } catch (Throwable ignored) { }
    }
}
