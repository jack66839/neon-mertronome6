package com.jack.metronome;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.os.Build;
import android.os.IBinder;
import android.os.PowerManager;

/** Keeps the click running while another app (e.g. YouTube) is in front. */
public class MetronomeService extends Service {
    static final String STOP = "com.jack.metronome.STOP";
    private PowerManager.WakeLock lock;

    @Override public IBinder onBind(Intent intent) { return null; }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent == null || STOP.equals(intent.getAction())) {
            stopSelf();
            return START_NOT_STICKY;
        }
        NotificationManager nm = getSystemService(NotificationManager.class);
        nm.createNotificationChannel(new NotificationChannel("play", "再生中", NotificationManager.IMPORTANCE_LOW));
        PendingIntent open = PendingIntent.getActivity(this, 0,
                new Intent(this, MainActivity.class), PendingIntent.FLAG_IMMUTABLE);
        PendingIntent stop = PendingIntent.getService(this, 1,
                new Intent(this, MetronomeService.class).setAction(STOP), PendingIntent.FLAG_IMMUTABLE);
        Notification n = new Notification.Builder(this, "play")
                .setSmallIcon(R.drawable.ic_launcher)
                .setContentTitle("Neon Metronome")
                .setContentText(Engine.bpm + " BPM")
                .setContentIntent(open)
                .addAction(new Notification.Action.Builder(null, "停止", stop).build())
                .setOngoing(true)
                .build();
        if (Build.VERSION.SDK_INT >= 29) {
            startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK);
        } else {
            startForeground(1, n);
        }
        if (lock == null) {
            lock = getSystemService(PowerManager.class)
                    .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "metronome:play");
            lock.acquire(3 * 60 * 60 * 1000L);
        }
        // No audio focus request on purpose: other apps keep playing.
        Engine.start(this);
        return START_NOT_STICKY;
    }

    @Override public void onTaskRemoved(Intent root) { stopSelf(); }

    @Override public void onDestroy() {
        Engine.stop(this);
        if (lock != null && lock.isHeld()) lock.release();
        super.onDestroy();
    }
}
