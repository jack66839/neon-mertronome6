package com.jack.metronome;

import android.content.Context;
import android.content.SharedPreferences;
import android.media.AudioAttributes;
import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioTrack;

/** Generates clicks; the output type is selectable because devices mix them differently. */
final class Engine {
    private static final int RATE = 44100;
    static volatile int bpm = 120;
    static volatile int beats = 4;
    static volatile int volume = 80; // 0..100
    private static volatile float gain = 1f;
    /** 0 = system sound, 1 = alarm, 2 = media */
    static volatile int mode = 0;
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
        mode = p.getInt("mode", 0);
    }

    static void save(Context c) {
        prefs(c).edit().putInt("bpm", bpm).putInt("beats", beats).putInt("volume", volume).putInt("mode", mode).apply();
    }

    private static int stream() {
        return mode == 1 ? AudioManager.STREAM_ALARM : AudioManager.STREAM_SYSTEM;
    }

    private static int usage() {
        if (mode == 1) return AudioAttributes.USAGE_ALARM;
        if (mode == 2) return AudioAttributes.USAGE_MEDIA;
        return AudioAttributes.USAGE_ASSISTANCE_SONIFICATION;
    }

    /** Sets the chosen stream while playing. The user's own level is restored on stop. */
    static void applyVolume(Context c) {
        if (!running) return;
        if (mode == 2) { // shares the media volume with YouTube: only scale our own sound
            gain = volume / 100f;
            return;
        }
        AudioManager am = (AudioManager) c.getSystemService(Context.AUDIO_SERVICE);
        float wanted = volume / 100f * am.getStreamMaxVolume(stream());
        int index = (int) Math.ceil(wanted);
        gain = index == 0 ? 0f : wanted / index;
        try {
            am.setStreamVolume(stream(), index, 0);
        } catch (SecurityException | IllegalArgumentException e) {
            gain = volume / 100f;
        }
    }

    static void restoreVolume(Context c) {
        int old = prefs(c).getInt("oldAlarm", -1);
        if (old < 0) return;
        AudioManager am = (AudioManager) c.getSystemService(Context.AUDIO_SERVICE);
        try {
            am.setStreamVolume(prefs(c).getInt("oldStream", AudioManager.STREAM_ALARM), old, 0);
        } catch (SecurityException | IllegalArgumentException ignored) { }
        prefs(c).edit().remove("oldAlarm").remove("oldStream").apply();
    }

    static synchronized void start(Context c) {
        if (running) return;
        AudioManager am = (AudioManager) c.getSystemService(Context.AUDIO_SERVICE);
        if (mode != 2 && !prefs(c).contains("oldAlarm")) {
            prefs(c).edit().putInt("oldAlarm", am.getStreamVolume(stream()))
                    .putInt("oldStream", stream()).commit();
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

    /** Switches the output type, restarting playback if needed. */
    static synchronized void setMode(Context c, int newMode) {
        boolean wasRunning = running;
        if (wasRunning) stop(c);
        mode = newMode;
        if (wasRunning) start(c);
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
                        .setUsage(usage())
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
