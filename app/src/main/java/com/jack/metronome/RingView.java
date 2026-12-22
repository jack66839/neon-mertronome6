package com.jack.metronome;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.os.SystemClock;
import android.view.View;

/** Neon ring with the BPM in the middle and one dot per beat. */
class RingView extends View {
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF r = new RectF();
    private long lastCount, flashAt;

    RingView(Context c) {
        super(c);
        setLayerType(LAYER_TYPE_SOFTWARE, null); // needed for the glow
    }

    @Override protected void onDraw(Canvas canvas) {
        long now = SystemClock.uptimeMillis();
        if (Engine.beatCount() != lastCount) {
            lastCount = Engine.beatCount();
            flashAt = now;
        }
        float flash = Engine.isRunning() ? Math.max(0f, 1f - (now - flashAt) / 220f) : 0f;
        int beat = Engine.currentBeat();
        int color = beat == 0 && Engine.beats > 1 ? MainActivity.PINK : MainActivity.CYAN;
        float d = getResources().getDisplayMetrics().density;
        float cx = getWidth() / 2f, cy = getHeight() / 2f;
        float radius = Math.min(cx, cy) - 28 * d;

        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth((6 + 8 * flash) * d);
        p.setColor(color);
        p.setShadowLayer((12 + 14 * flash) * d, 0, 0, color);
        r.set(cx - radius, cy - radius, cx + radius, cy + radius);
        canvas.drawOval(r, p);

        p.setStyle(Paint.Style.FILL);
        p.setTextAlign(Paint.Align.CENTER);
        p.setTypeface(Typeface.create("sans-serif-thin", Typeface.NORMAL));
        p.setTextSize(radius * 0.8f);
        p.setColor(0xFFFFFFFF);
        canvas.drawText(String.valueOf(Engine.bpm), cx, cy + radius * 0.2f, p);
        p.setTypeface(Typeface.DEFAULT_BOLD);
        p.setTextSize(radius * 0.13f);
        p.setColor(color);
        canvas.drawText("B P M", cx, cy + radius * 0.45f, p);

        int n = Engine.beats;
        float gap = Math.min(20 * d, radius * 1.4f / n);
        float x = cx - gap * (n - 1) / 2f;
        for (int i = 0; i < n; i++) {
            boolean on = i == beat;
            p.setColor(on ? color : 0xFF33334A);
            if (on) p.setShadowLayer(8 * d, 0, 0, color); else p.clearShadowLayer();
            canvas.drawCircle(x + i * gap, cy + radius * 0.66f, Math.min(5 * d, gap / 3), p);
        }
        p.clearShadowLayer();
        if (Engine.isRunning()) postInvalidateOnAnimation();
    }
}
