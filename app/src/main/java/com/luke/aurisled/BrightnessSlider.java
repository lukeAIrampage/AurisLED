package com.luke.aurisled;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Shader;
import android.view.MotionEvent;
import android.view.View;

/** Tall pill slider, filled with the zone's color, 1–100 %. */
final class BrightnessSlider extends View {

    interface Listener {
        void onBrightness(int percent, boolean done);
    }

    private Listener listener;
    private int value = 100;
    private int tint = 0xFFFFFF;
    private final Paint track = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint border = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint text = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint icon = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rect = new RectF();
    private final RectF fr = new RectF();
    private final float d;

    BrightnessSlider(Context c) {
        super(c);
        d = getResources().getDisplayMetrics().density;
        setLayerType(LAYER_TYPE_SOFTWARE, null); // for the glow
        track.setColor(0xFF12161C);
        border.setStyle(Paint.Style.STROKE);
        border.setStrokeWidth(1 * d);
        border.setColor(0x0DFFFFFF);
        text.setTextAlign(Paint.Align.CENTER);
        text.setTextSize(17 * d);
        text.setTypeface(Fonts.semibold(c));
        icon.setStyle(Paint.Style.STROKE);
        icon.setStrokeWidth(2 * d);
        icon.setStrokeCap(Paint.Cap.ROUND);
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
        float inset = 12 * d; // room for the glow
        rect.set(0, 0, getWidth(), getHeight());
        float rad = rect.width() / 2f;
        c.drawRoundRect(rect, rad, rad, track);

        float h = Math.max(rect.height() * value / 100f, rect.height() * 0.22f);
        fr.set(rect.left, rect.bottom - h, rect.right, rect.bottom);
        int solid = 0xFF000000 | tint;
        int faded = 0x8C000000 | tint;
        fill.setShader(new LinearGradient(0, fr.top, 0, fr.bottom, solid, faded, Shader.TileMode.CLAMP));
        fill.setShadowLayer(inset, 0, 0, 0x80000000 | tint);
        c.save();
        c.clipRect(rect);
        c.drawRoundRect(fr, rad, rad, fill);
        c.restore();
        c.drawRoundRect(rect, rad, rad, border);

        int lum = (int) (0.3 * ((tint >> 16) & 0xFF) + 0.59 * ((tint >> 8) & 0xFF) + 0.11 * (tint & 0xFF));
        boolean light = lum > 150;
        text.setColor(value > 88 && light ? 0xFF0D1014 : 0xFFFFFFFF);
        c.drawText(value + "%", rect.centerX(), rect.top + 34 * d, text);

        // sun icon
        icon.setColor(light ? 0xCC0D1014 : 0xCCFFFFFF);
        float sx = rect.centerX(), sy = rect.bottom - 28 * d;
        c.drawCircle(sx, sy, 4 * d, icon);
        for (int i = 0; i < 8; i++) {
            double a = Math.PI / 4 * i;
            float cos = (float) Math.cos(a), sin = (float) Math.sin(a);
            c.drawLine(sx + cos * 7.5f * d, sy + sin * 7.5f * d, sx + cos * 10 * d, sy + sin * 10 * d, icon);
        }
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        int a = e.getActionMasked();
        if (a == MotionEvent.ACTION_CANCEL) return true;
        if (a != MotionEvent.ACTION_DOWN && a != MotionEvent.ACTION_MOVE && a != MotionEvent.ACTION_UP) return false;
        float frac = 1f - e.getY() / getHeight();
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
