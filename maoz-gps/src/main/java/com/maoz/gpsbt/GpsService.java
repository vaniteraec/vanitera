package com.maoz.gpsbt;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothSocket;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.location.Location;
import android.location.LocationListener;
import android.location.LocationManager;
import android.os.Build;
import android.os.Bundle;
import android.os.IBinder;
import android.os.SystemClock;

import java.io.OutputStream;
import java.util.Locale;
import java.util.UUID;

/**
 * Envía la ubicación de este celular a la pantalla del carro por Bluetooth, una vez por segundo.
 * Formato de cada línea: lat,lon,kmh,rumbo,precisión. No usa internet ni datos.
 */
public class GpsService extends Service {
    static final UUID UUID_GPS = UUID.fromString("6f1c2b7e-3a4d-4c8e-9b21-7d5a0e9f4c10");
    static final String PREFS = "gps", K_DEV = "dev_addr", K_NAME = "dev_name";
    static volatile boolean running;
    static volatile String state = "Detenido";
    static volatile Location last;

    private LocationManager lm;
    private Thread worker;
    private final LocationListener listener = new LocationListener() {
        public void onLocationChanged(Location l) { last = l; }
        public void onStatusChanged(String p, int st, Bundle e) { }
        public void onProviderEnabled(String p) { }
        public void onProviderDisabled(String p) { state = "El GPS del celular está apagado"; }
    };

    @Override public IBinder onBind(Intent i) { return null; }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        if (running) return START_STICKY;
        running = true;
        startForegroundCompat();
        lm = (LocationManager) getSystemService(Context.LOCATION_SERVICE);
        try {
            lm.requestLocationUpdates(LocationManager.GPS_PROVIDER, 1000, 0, listener);
        } catch (SecurityException e) {
            state = "Falta el permiso de ubicación";
        }
        worker = new Thread(new Runnable() { public void run() { loop(); } }, "MaozGpsSend");
        worker.start();
        return START_STICKY;
    }

    @Override public void onDestroy() {
        running = false;
        try { if (lm != null) lm.removeUpdates(listener); } catch (Throwable ignored) { }
        state = "Detenido";
        super.onDestroy();
    }

    private void loop() {
        BluetoothSocket so = null;
        OutputStream out = null;
        while (running) {
            try {
                if (so == null) {
                    SharedPreferences p = getSharedPreferences(PREFS, 0);
                    String addr = p.getString(K_DEV, null);
                    BluetoothAdapter bt = BluetoothAdapter.getDefaultAdapter();
                    if (addr == null || bt == null) { state = "Elige primero la pantalla del carro"; sleep(2000); continue; }
                    BluetoothDevice d = bt.getRemoteDevice(addr);
                    state = "Conectando con " + p.getString(K_NAME, "la pantalla") + "…";
                    so = d.createRfcommSocketToServiceRecord(UUID_GPS);
                    so.connect();
                    out = so.getOutputStream();
                    state = "Conectado · enviando ubicación";
                }
                Location l = last;
                if (l != null && System.currentTimeMillis() - l.getTime() < 4000) {
                    String line = String.format(Locale.US, "%.6f,%.6f,%.1f,%.1f,%.1f\n",
                            l.getLatitude(), l.getLongitude(), Math.max(0, l.getSpeed() * 3.6f),
                            l.hasBearing() ? l.getBearing() : 0f, l.hasAccuracy() ? l.getAccuracy() : 0f);
                    out.write(line.getBytes("UTF-8"));
                    out.flush();
                    state = String.format(Locale.US, "Enviando · %.0f km/h", l.getSpeed() * 3.6f);
                } else {
                    state = "Buscando señal GPS del celular…";
                }
                sleep(1000);
            } catch (Throwable e) {
                try { if (so != null) so.close(); } catch (Throwable ignored) { }
                so = null;
                out = null;
                state = "Sin conexión con la pantalla · reintentando…";
                sleep(3000);
            }
        }
        try { if (so != null) so.close(); } catch (Throwable ignored) { }
    }

    private static void sleep(long ms) {
        try { Thread.sleep(ms); } catch (InterruptedException ignored) { }
    }

    private void startForegroundCompat() {
        Notification n;
        if (Build.VERSION.SDK_INT >= 26) {
            NotificationManager nm = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
            NotificationChannel ch = new NotificationChannel("gps", "Ubicación para MAOZ", NotificationManager.IMPORTANCE_LOW);
            nm.createNotificationChannel(ch);
            n = new Notification.Builder(this, "gps").setContentTitle("MAOZ GPS").setContentText("Enviando tu ubicación a la pantalla")
                    .setSmallIcon(android.R.drawable.ic_menu_mylocation).setOngoing(true).build();
        } else {
            n = new Notification.Builder(this).setContentTitle("MAOZ GPS").setContentText("Enviando tu ubicación a la pantalla")
                    .setSmallIcon(android.R.drawable.ic_menu_mylocation).setOngoing(true).build();
        }
        if (Build.VERSION.SDK_INT >= 29) startForeground(1, n, android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION);
        else startForeground(1, n);
    }
}
