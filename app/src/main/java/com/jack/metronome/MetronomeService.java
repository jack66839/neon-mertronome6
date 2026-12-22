package com.jack.metronome;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.media.MediaMetadata;
import android.media.session.MediaSession;
import android.media.session.PlaybackState;
import android.os.Build;
import android.os.IBinder;
import android.os.PowerManager;

/** Keeps the click running behind other apps and shows media-style controls in the shade. */
public class MetronomeService extends Service {
    static final String PLAY = "com.jack.metronome.PLAY";
    static final String TOGGLE = "com.jack.metronome.TOGGLE";
    static final String MINUS = "com.jack.metronome.MINUS";
    static final String PLUS = "com.jack.metronome.PLUS";
    static final String CLOSE = "com.jack.metronome.CLOSE";

    private static MetronomeService instance;
    private PowerManager.WakeLock lock;
    private MediaSession session;
    private Bitmap art;

    /** Called by the screen so the notification follows changes made there. */
    static void sync() {
        if (instance != null) instance.show();
    }

    @Override public IBinder onBind(Intent intent) { return null; }

    @Override public void onCreate() {
        super.onCreate();
        getSystemService(NotificationManager.class).createNotificationChannel(
                new NotificationChannel("play", "再生中", NotificationManager.IMPORTANCE_LOW));
        lock = getSystemService(PowerManager.class)
                .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "metronome:play");
        lock.setReferenceCounted(false);
        art = drawArt();
        session = new MediaSession(this, "metronome");
        session.setCallback(new MediaSession.Callback() {
            @Override public void onPlay() { handle(PLAY); }
            @Override public void onPause() { handle(TOGGLE); }
            @Override public void onStop() { handle(CLOSE); }
            @Override public void onSkipToPrevious() { handle(MINUS); }
            @Override public void onSkipToNext() { handle(PLUS); }
            @Override public void onCustomAction(String action, android.os.Bundle extras) { handle(action); }
        });
        session.setActive(true);
        instance = this;
    }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent == null || intent.getAction() == null) {
            stopSelf();
            return START_NOT_STICKY;
        }
        handle(intent.getAction());
        return START_NOT_STICKY;
    }

    private void handle(String action) {
        if (CLOSE.equals(action)) {
            stopSelf();
            return;
        }
        boolean play = Engine.isRunning();
        if (PLAY.equals(action)) play = true;
        else if (TOGGLE.equals(action)) play = !play;
        else if (MINUS.equals(action)) Engine.bpm = Math.max(30, Engine.bpm - 1);
        else if (PLUS.equals(action)) Engine.bpm = Math.min(300, Engine.bpm + 1);
        Engine.save(this);

        // No audio focus request on purpose: other apps keep playing.
        if (play) {
            Engine.start(this);
            lock.acquire(3 * 60 * 60 * 1000L);
        } else {
            Engine.stop(this);
            if (lock.isHeld()) lock.release();
        }
        show();
    }

    private PendingIntent send(String action) {
        return PendingIntent.getService(this, action.hashCode(),
                new Intent(this, MetronomeService.class).setAction(action), PendingIntent.FLAG_IMMUTABLE);
    }

    private Notification.Action button(int icon, String title, String action) {
        return new Notification.Action.Builder(
                android.graphics.drawable.Icon.createWithResource(this, icon), title, send(action)).build();
    }

    private void show() {
        boolean playing = Engine.isRunning();
        String title = Engine.bpm + " BPM";
        String sub = Engine.beats + "拍子　" + (playing ? "再生中" : "停止中");

        session.setMetadata(new MediaMetadata.Builder()
                .putString(MediaMetadata.METADATA_KEY_TITLE, title)
                .putString(MediaMetadata.METADATA_KEY_ARTIST, sub)
                .putBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART, art)
                .build());
        session.setPlaybackState(new PlaybackState.Builder()
                .setActions(PlaybackState.ACTION_PLAY | PlaybackState.ACTION_PAUSE
                        | PlaybackState.ACTION_PLAY_PAUSE | PlaybackState.ACTION_SKIP_TO_PREVIOUS
                        | PlaybackState.ACTION_SKIP_TO_NEXT)
                .addCustomAction(CLOSE, "閉じる", android.R.drawable.ic_menu_close_clear_cancel)
                .setState(playing ? PlaybackState.STATE_PLAYING : PlaybackState.STATE_PAUSED,
                        PlaybackState.PLAYBACK_POSITION_UNKNOWN, playing ? 1f : 0f)
                .build());

        Notification n = new Notification.Builder(this, "play")
                .setSmallIcon(R.drawable.ic_stat)
                .setLargeIcon(art)
                .setContentTitle(title)
                .setContentText(sub)
                .setContentIntent(PendingIntent.getActivity(this, 0,
                        new Intent(this, MainActivity.class), PendingIntent.FLAG_IMMUTABLE))
                .setDeleteIntent(send(CLOSE))
                .setOnlyAlertOnce(true)
                .setOngoing(playing)
                .setVisibility(Notification.VISIBILITY_PUBLIC)
                .addAction(button(android.R.drawable.ic_media_previous, "−1", MINUS))
                .addAction(button(playing ? android.R.drawable.ic_media_pause : android.R.drawable.ic_media_play,
                        playing ? "停止" : "再生", TOGGLE))
                .addAction(button(android.R.drawable.ic_media_next, "+1", PLUS))
                .addAction(button(android.R.drawable.ic_menu_close_clear_cancel, "閉じる", CLOSE))
                .setStyle(new Notification.MediaStyle()
                        .setMediaSession(session.getSessionToken())
                        .setShowActionsInCompactView(0, 1, 2))
                .build();
        if (Build.VERSION.SDK_INT >= 29) {
            startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK);
        } else {
            startForeground(1, n);
        }
    }

    /** Dark neon artwork for the media card. */
    private static Bitmap drawArt() {
        Bitmap b = Bitmap.createBitmap(512, 512, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(b);
        c.drawColor(MainActivity.BG);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(18);
        p.setColor(MainActivity.CYAN);
        p.setShadowLayer(30, 0, 0, MainActivity.CYAN);
        c.drawCircle(256, 256, 180, p);
        p.setColor(MainActivity.PINK);
        p.setShadowLayer(30, 0, 0, MainActivity.PINK);
        p.setStrokeCap(Paint.Cap.ROUND);
        c.drawLine(256, 350, 330, 150, p);
        return b;
    }

    @Override public void onTaskRemoved(Intent root) { stopSelf(); }

    @Override public void onDestroy() {
        instance = null;
        Engine.stop(this);
        if (lock.isHeld()) lock.release();
        session.release();
        stopForeground(true);
        super.onDestroy();
    }
}
