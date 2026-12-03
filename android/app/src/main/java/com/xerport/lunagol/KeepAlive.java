package com.xerport.lunagol;

import android.app.Notification;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.graphics.Color;
import android.os.Build;
import android.os.IBinder;
import android.os.PowerManager;

/** Uygulama arka plandayken süreci canlı tutar: canlı takip ve gol alarmları ekran kapalıyken de sürer. */
public class KeepAlive extends Service {
    private PowerManager.WakeLock lock;

    @Override public IBinder onBind(Intent i) { return null; }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        Intent open = new Intent(this, MainActivity.class);
        PendingIntent pi = PendingIntent.getActivity(this, 1, open, PendingIntent.FLAG_IMMUTABLE);
        Notification.Builder nb = Build.VERSION.SDK_INT >= 26 ? new Notification.Builder(this, "luna_run") : new Notification.Builder(this);
        Notification n = nb.setSmallIcon(R.drawable.ic_stat_moon).setContentTitle("LUNAGOL takipte")
                .setContentText("Canlı maçlar 10 sn'de bir izleniyor · gol alarmları açık")
                .setColor(Color.parseColor("#9ec8ff")).setOngoing(true).setContentIntent(pi).build();
        if (Build.VERSION.SDK_INT >= 29) startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC);
        else startForeground(1, n);
        if (lock == null) {
            PowerManager pm = (PowerManager) getSystemService(POWER_SERVICE);
            lock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "lunagol:track");
            lock.acquire(6 * 60 * 60 * 1000L);   // en fazla 6 saat; uygulama açıldıkça yenilenir
        }
        return START_STICKY;
    }

    @Override public void onDestroy() { if (lock != null && lock.isHeld()) lock.release(); super.onDestroy(); }
}
