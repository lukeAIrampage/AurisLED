package com.luke.aurisled;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.MotionEvent;
import android.view.View;

/** Tall vertical brightness slider, 1–100 %. */
final class BrightnessSlider extends View {

    interface Listener {
        void onBrightness(int percent, boolean done);
    }

    private Listener listener;
    private int value = 100;
    private int tint = 0xFFFFFF;
    private final Paint track = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint text = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rect = new RectF();
    private final RectF fillRect = new RectF();
    private final float d;

    BrightnessSlider(Context c) {
        super(c);
        d = getResources().getDisplayMetrics().density;
        track.setColor(0xFF1C2128);
        text.setTextAlign(Paint.Align.CENTER);
        text.setTextSize(18 * d);
        text.setFakeBoldText(true);
    }

    void setListener(Listener l) {
        listener = l;
    }

    void setValue(int v) {
        value = Math.max(1, Math.min(100, v));
        invalidate();
    }

    void setTint(int rgb) {
        tint = rgb;
        invalidate();
    }

    @Override
    protected void onDraw(Canvas c) {
        float pad = 6 * d;
        rect.set(pad, pad, getWidth() - pad, getHeight() - pad);
        float rad = rect.width() / 2f;
        c.drawRoundRect(rect, rad, rad, track);

        float h = rect.height() * value / 100f;
        fillRect.set(rect.left, rect.bottom - Math.max(h, rect.width()), rect.right, rect.bottom);
        fill.setColor(0xFF000000 | tint);
        c.drawRoundRect(fillRect, rad, rad, fill);

        // percentage label, dark on light fill, light on dark track
        boolean onFill = fillRect.top < rect.top + 40 * d;
        int lum = (int) (0.3 * ((tint >> 16) & 0xFF) + 0.59 * ((tint >> 8) & 0xFF) + 0.11 * (tint & 0xFF));
        text.setColor(onFill && lum > 140 ? 0xFF101317 : Color.WHITE);
        c.drawText(value + "%", rect.centerX(), rect.top + 30 * d, text);
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        int a = e.getActionMasked();
        if (a == MotionEvent.ACTION_CANCEL) return true;
        if (a != MotionEvent.ACTION_DOWN && a != MotionEvent.ACTION_MOVE && a != MotionEvent.ACTION_UP) return false;
        float pad = 6 * d;
        float frac = 1f - (e.getY() - pad) / (getHeight() - 2 * pad);
        int v = Math.max(1, Math.min(100, Math.round(frac * 100f)));
        boolean done = a == MotionEvent.ACTION_UP;
        if (v != value || done) {
            value = v;
            invalidate();
            if (listener != null) listener.onBrightness(value, done);
        }
        return true;
    }
}
