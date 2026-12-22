package com.jack.metronome;

import android.content.Context;
import android.content.SharedPreferences;
import android.media.AudioAttributes;
import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioTrack;

/** Generates clicks on the ALARM stream, so media (YouTube) volume stays independent. */
final class Engine {
    private static final int RATE = 44100;
    static volatile int bpm = 120;
    static volatile int beats = 4;
    static volatile int volume = 80; // 0..100
    private static volatile float gain = 1f;
    private static volatile boolean running;
    private static volatile int currentBeat = -1;
    private static volatile long beatCount;
    private static Thread thread;

    static boolean isRunning() { return running; }
    static int currentBeat() { return currentBeat; }
    static long beatCount() { return beatCount; }

    static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences("metronome", Context.MODE_PRIVATE);
    }

    static void load(Context c) {
        SharedPreferences p = prefs(c);
        bpm = p.getInt("bpm", 120);
        beats = p.getInt("beats", 4);
        volume = p.getInt("volume", 80);
    }

    static void save(Context c) {
        prefs(c).edit().putInt("bpm", bpm).putInt("beats", beats).putInt("volume", volume).apply();
    }

    /** Sets the alarm stream while playing. The user's own level is restored on stop. */
    static void applyVolume(Context c) {
        if (!running) return;
        AudioManager am = (AudioManager) c.getSystemService(Context.AUDIO_SERVICE);
        float wanted = volume / 100f * am.getStreamMaxVolume(AudioManager.STREAM_ALARM);
        int index = (int) Math.ceil(wanted);
        gain = index == 0 ? 0f : wanted / index;
        try {
            am.setStreamVolume(AudioManager.STREAM_ALARM, index, 0);
        } catch (SecurityException | IllegalArgumentException e) {
            gain = volume / 100f;
        }
    }

    static void restoreVolume(Context c) {
        int old = prefs(c).getInt("oldAlarm", -1);
        if (old < 0) return;
        AudioManager am = (AudioManager) c.getSystemService(Context.AUDIO_SERVICE);
        try {
            am.setStreamVolume(AudioManager.STREAM_ALARM, old, 0);
        } catch (SecurityException | IllegalArgumentException ignored) { }
        prefs(c).edit().remove("oldAlarm").apply();
    }

    static synchronized void start(Context c) {
        if (running) return;
        AudioManager am = (AudioManager) c.getSystemService(Context.AUDIO_SERVICE);
        if (!prefs(c).contains("oldAlarm")) {
            prefs(c).edit().putInt("oldAlarm", am.getStreamVolume(AudioManager.STREAM_ALARM)).commit();
        }
        running = true;
        applyVolume(c);
        thread = new Thread(Engine::loop, "metronome");
        thread.start();
    }

    static synchronized void stop(Context c) {
        running = false;
        if (thread != null) {
            try { thread.join(500); } catch (InterruptedException ignored) { }
            thread = null;
        }
        currentBeat = -1;
        restoreVolume(c);
    }

    private static short[] click(double freq) {
        short[] s = new short[RATE * 35 / 1000];
        for (int i = 0; i < s.length; i++) {
            double env = Math.exp(-4.0 * i / s.length);
            // Overdriven sine: louder and easier to hear over music.
            double v = Math.max(-1, Math.min(1, 2.5 * Math.sin(2 * Math.PI * freq * i / RATE)));
            s[i] = (short) (v * env * 32000);
        }
        return s;
    }

    private static void loop() {
        android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_AUDIO);
        short[] high = click(2600), low = click(1700);
        short[] buf = new short[512];
        int min = AudioTrack.getMinBufferSize(RATE, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT);
        AudioTrack track = new AudioTrack.Builder()
                .setAudioAttributes(new AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ALARM)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build())
                .setAudioFormat(new AudioFormat.Builder()
                        .setSampleRate(RATE)
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                        .build())
                .setBufferSizeInBytes(Math.max(min, 4096))
                .build();
        track.play();
        int pos = 0, beat = 0;
        short[] sound = high;
        boolean first = true;
        while (running) {
            float g = gain;
            for (int i = 0; i < buf.length; i++) {
                int interval = RATE * 60 / bpm;
                if (first || pos >= interval) {
                    first = false;
                    pos = 0;
                    int n = beats;
                    if (beat >= n) beat = 0;
                    sound = (beat == 0 && n > 1) ? high : low;
                    currentBeat = beat;
                    beatCount++;
                    beat++;
                }
                buf[i] = pos < sound.length ? (short) (sound[pos] * g) : 0;
                pos++;
            }
            if (track.write(buf, 0, buf.length) < 0) break;
        }
        track.pause();
        track.flush();
        track.release();
    }
}
