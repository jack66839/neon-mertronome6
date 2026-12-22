package com.jack.metronome;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.text.InputFilter;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.TextView;

import java.util.function.IntConsumer;

public class MainActivity extends Activity {
    static final int BG = 0xFF07070F, CYAN = 0xFF00F0FF, PINK = 0xFFFF2BD6;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private RingView ring;
    private Button play, beatsButton, modeButton;
    private SeekBar tempo;
    private TextView volumeLabel;
    private long lastTap;
    private boolean wasRunning;
    private int shownBpm;

    // Keeps the screen in step when playback is stopped from the notification.
    private final Runnable watch = new Runnable() {
        @Override public void run() {
            if (wasRunning != Engine.isRunning() || shownBpm != Engine.bpm) refresh();
            handler.postDelayed(this, 200);
        }
    };

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        if (!Engine.isRunning()) {
            Engine.load(this);
            Engine.restoreVolume(this); // in case the app was killed while playing
        }

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(BG);
        root.setFitsSystemWindows(true);
        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(dp(20), dp(16), dp(20), dp(20));
        root.addView(body, new LinearLayout.LayoutParams(-1, -1));

        TextView title = label("NEON METRONOME", CYAN, 18);
        title.setLetterSpacing(0.3f);
        title.setShadowLayer(dp(8), 0, 0, CYAN);
        body.addView(title);

        ring = new RingView(this);
        body.addView(ring, new LinearLayout.LayoutParams(-1, 0, 1));

        ring.setOnClickListener(v -> inputBpm());
        LinearLayout.LayoutParams inputParams = new LinearLayout.LayoutParams(-1, dp(48));
        inputParams.setMargins(dp(4), 0, dp(4), dp(8));
        body.addView(button("BPMを入力", CYAN, v -> inputBpm()), inputParams);

        LinearLayout row = new LinearLayout(this);
        row.addView(button("−1", CYAN, v -> setBpm(Engine.bpm - 1)), cell());
        row.addView(button("TAP", PINK, v -> tap()), cell());
        row.addView(button("+1", CYAN, v -> setBpm(Engine.bpm + 1)), cell());
        body.addView(row);

        tempo = slider(270, Engine.bpm - 30, CYAN, i -> setBpm(i + 30));
        body.addView(tempo);

        beatsButton = button("", CYAN, v -> {
            Engine.beats = Engine.beats % 8 + 1;
            refresh();
        });
        body.addView(beatsButton, new LinearLayout.LayoutParams(-1, dp(48)));

        modeButton = button("", PINK, v -> {
            Engine.setMode(this, (Engine.mode + 1) % 3);
            Engine.save(this);
            refresh();
        });
        LinearLayout.LayoutParams modeParams = new LinearLayout.LayoutParams(-1, dp(48));
        modeParams.topMargin = dp(8);
        body.addView(modeButton, modeParams);

        volumeLabel = label("", PINK, 14);
        volumeLabel.setPadding(0, dp(18), 0, 0);
        body.addView(volumeLabel);
        body.addView(slider(100, Engine.volume, PINK, i -> {
            Engine.volume = i;
            Engine.applyVolume(this);
            refresh();
        }));

        play = button("", PINK, v -> toggle());
        play.setTextSize(22);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, dp(68));
        lp.topMargin = dp(12);
        body.addView(play, lp);

        setContentView(root);
        refresh();

        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 1);
        }
    }

    @Override protected void onResume() { super.onResume(); refresh(); handler.post(watch); }

    @Override protected void onPause() {
        super.onPause();
        handler.removeCallbacks(watch);
        Engine.save(this);
    }

    private void toggle() {
        Intent i = new Intent(this, MetronomeService.class);
        Engine.save(this);
        if (Engine.isRunning()) {
            startService(i.setAction(MetronomeService.TOGGLE));
        } else {
            startForegroundService(i.setAction(MetronomeService.PLAY));
        }
    }

    private void setBpm(int value) {
        Engine.bpm = Math.max(30, Math.min(300, value));
        refresh();
    }

    private void inputBpm() {
        EditText field = new EditText(this);
        field.setInputType(InputType.TYPE_CLASS_NUMBER);
        field.setImeOptions(EditorInfo.IME_ACTION_DONE);
        field.setFilters(new InputFilter[]{new InputFilter.LengthFilter(3)});
        field.setGravity(Gravity.CENTER);
        field.setTextSize(36);
        field.setTextColor(CYAN);
        field.setHint(String.valueOf(Engine.bpm));

        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle("BPMを入力（30〜300）")
                .setView(field)
                .setPositiveButton("OK", (d, w) -> applyInput(field))
                .setNegativeButton("キャンセル", null)
                .create();
        field.setOnEditorActionListener((v, action, event) -> {
            if (action != EditorInfo.IME_ACTION_DONE) return false;
            applyInput(field);
            dialog.dismiss();
            return true;
        });
        dialog.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE);
        dialog.show();
        field.requestFocus();
    }

    private void applyInput(EditText field) {
        String text = field.getText().toString();
        if (!text.isEmpty()) setBpm(Integer.parseInt(text)); // digits only, max 3
    }

    private void tap() {
        long now = SystemClock.uptimeMillis();
        long diff = now - lastTap;
        lastTap = now;
        if (diff >= 200 && diff <= 2000) setBpm(Math.round(60000f / diff));
    }

    private void refresh() {
        wasRunning = Engine.isRunning();
        shownBpm = Engine.bpm;
        MetronomeService.sync();
        play.setText(wasRunning ? "■  STOP" : "▶  START");
        beatsButton.setText("拍子　" + Engine.beats + " 拍");
        modeButton.setText("音の出し方：" + new String[]{"システム音", "アラーム音", "メディア音"}[Engine.mode]);
        volumeLabel.setText("メトロノーム音量　" + Engine.volume + "%");
        if (tempo.getProgress() != Engine.bpm - 30) tempo.setProgress(Engine.bpm - 30);
        ring.invalidate();
    }

    private int dp(int v) { return Math.round(v * getResources().getDisplayMetrics().density); }

    private LinearLayout.LayoutParams cell() {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(52), 1);
        lp.setMargins(dp(4), 0, dp(4), 0);
        return lp;
    }

    private TextView label(String text, int color, int size) {
        TextView t = new TextView(this);
        t.setText(text);
        t.setTextColor(color);
        t.setTextSize(size);
        t.setGravity(Gravity.CENTER);
        return t;
    }

    private Button button(String text, int color, View.OnClickListener click) {
        Button b = new Button(this);
        GradientDrawable g = new GradientDrawable();
        g.setColor((color & 0x00FFFFFF) | 0x1A000000);
        g.setStroke(dp(2), color);
        g.setCornerRadius(dp(16));
        b.setBackground(g);
        b.setText(text);
        b.setTextColor(color);
        b.setTextSize(16);
        b.setAllCaps(false);
        b.setStateListAnimator(null);
        b.setOnClickListener(click);
        return b;
    }

    private SeekBar slider(int max, int value, int color, IntConsumer onChange) {
        SeekBar s = new SeekBar(this);
        s.setMax(max);
        s.setProgress(value);
        s.setProgressTintList(ColorStateList.valueOf(color));
        s.setThumbTintList(ColorStateList.valueOf(color));
        s.setPadding(dp(16), dp(14), dp(16), dp(14));
        s.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar bar, int progress, boolean fromUser) {
                if (fromUser) onChange.accept(progress);
            }
            @Override public void onStartTrackingTouch(SeekBar bar) { }
            @Override public void onStopTrackingTouch(SeekBar bar) { }
        });
        return s;
    }
}
