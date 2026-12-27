package de.freiphone;

import android.app.*;
import android.content.*;
import android.net.wifi.WifiManager;
import android.os.*;

abstract class BaseService extends Service {
    private PowerManager.WakeLock wake;
    private WifiManager.WifiLock wifi;
    protected volatile boolean running;

    @Override public IBinder onBind(Intent i) { return null; }

    protected void foreground(String text, int type) {
        NotificationManager nm = getSystemService(NotificationManager.class);
        nm.createNotificationChannel(new NotificationChannel("run", "Überwachung",
                NotificationManager.IMPORTANCE_LOW));
        PendingIntent open = PendingIntent.getActivity(this, 0,
                new Intent(this, MainActivity.class), PendingIntent.FLAG_IMMUTABLE);
        Notification n = new Notification.Builder(this, "run")
                .setSmallIcon(android.R.drawable.ic_btn_speak_now)
                .setContentTitle("Freiphone").setContentText(text)
                .setContentIntent(open).setOngoing(true).build();
        if (Build.VERSION.SDK_INT >= 29) startForeground(1, n, type);
        else startForeground(1, n);
    }

    @SuppressWarnings("deprecation")
    protected void lock() {
        wake = getSystemService(PowerManager.class)
                .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "freiphone:wake");
        wake.acquire();
        wifi = getApplicationContext().getSystemService(WifiManager.class)
                .createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, "freiphone:wifi");
        wifi.acquire();
    }

    @Override public void onDestroy() {
        running = false;
        if (wake != null && wake.isHeld()) wake.release();
        if (wifi != null && wifi.isHeld()) wifi.release();
        super.onDestroy();
    }
}
