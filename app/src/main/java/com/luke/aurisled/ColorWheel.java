package com.luke.aurisled;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.Shader;
import android.graphics.SweepGradient;
import android.view.MotionEvent;
import android.view.View;
import android.view.animation.PathInterpolator;

/** Hue around the circle, white in the middle. Drag anywhere on it. */
final class ColorWheel extends View {

    interface Listener {
        void onColor(int rgb, boolean done);
    }

    private Listener listener;
    private final Paint base = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint hues = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint white = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint knob = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint knobFill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint innerShade = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint rim = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint outerLine = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final float d;
    private float cx, cy, r;
    private float hue = 0f, sat = 0f;
    private boolean dragging;
    private ValueAnimator anim;

    ColorWheel(Context c) {
        super(c);
        d = getResources().getDisplayMetrics().density;
        setLayerType(LAYER_TYPE_SOFTWARE, null); // for the soft shadows
        base.setColor(0xFF12161C);
        base.setShadowLayer(30 * d / 2, 0, 10 * d, 0xB3000000);
        knob.setColor(Color.WHITE);
        knob.setShadowLayer(6 * d, 0, 4 * d, 0x8C000000);
    }

    void setListener(Listener l) {
        listener = l;
    }

    /** Glide the knob to a color along the shortest way round the wheel. */
    void animateTo(int rgb) {
        float[] hsv = new float[3];
        Color.colorToHSV(0xFF000000 | rgb, hsv);
        final float fh = hue, fs = sat, th = hsv[0], ts = hsv[1];
        float diff = ((th - fh + 540f) % 360f) - 180f;
        final float dh = ts < 0.02f ? 0f : diff;
        if (anim != null) anim.cancel();
        anim = ValueAnimator.ofFloat(0f, 1f);
        anim.setDuration(Anim.ms(550));
        anim.setInterpolator(new PathInterpolator(0.4f, 0f, 0.2f, 1f));
        anim.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
            @Override
            public void onAnimationUpdate(ValueAnimator a) {
                float t = (float) a.getAnimatedValue();
                hue = (fh + dh * t + 360f) % 360f;
                sat = fs + (ts - fs) * t;
                invalidate();
            }
        });
        anim.start();
    }

    void setColor(int rgb) {
        if (anim != null) anim.cancel();
        float[] hsv = new float[3];
        Color.colorToHSV(0xFF000000 | rgb, hsv);
        hue = hsv[0];
        sat = hsv[1];
        invalidate();
    }

    /** Skin changed: re-fit the wheel. */
    void refreshSkin() {
        if (getWidth() > 0) onSizeChanged(getWidth(), getHeight(), getWidth(), getHeight());
        invalidate();
    }

    private int current() {
        return Color.HSVToColor(new float[]{hue, sat, 1f}) & 0xFFFFFF;
    }

    @Override
    protected void onSizeChanged(int w, int h, int ow, int oh) {
        cx = w / 2f;
        cy = h / 2f;
        r = Math.max(1f, Math.min(w, h) / 2f - (Skin.carbon ? 56 : 44) * d); // smaller wheel: room to breathe + a bezel later
        int[] cols = new int[13];
        for (int i = 0; i < 13; i++) cols[i] = Color.HSVToColor(new float[]{(i * 30) % 360, 1f, 1f});
        hues.setShader(new SweepGradient(cx, cy, cols, null));
        innerShade.setShader(new RadialGradient(cx, cy, r, new int[]{0x00000000, 0x00000000, 0x2E000000},
                new float[]{0f, 0.86f, 1f}, Shader.TileMode.CLAMP));
        rim.setStyle(Paint.Style.STROKE);
        rim.setStrokeWidth(2 * d);
        rim.setShader(new LinearGradient(0, cy - r, 0, cy + r, new int[]{0x8CFFFFFF, 0x2EFFFFFF, 0x52FFFFFF},
                new float[]{0f, 0.5f, 1f}, Shader.TileMode.CLAMP));
        outerLine.setStyle(Paint.Style.STROKE);
        outerLine.setStrokeWidth(d);
        outerLine.setColor(0x1AFFFFFF);
        white.setShader(new RadialGradient(cx, cy, r,
                new int[]{0xFFFFFFFF, 0xEBFFFFFF, 0x00FFFFFF}, new float[]{0f, .15f, 1f}, Shader.TileMode.CLAMP));
    }

    @Override
    protected void onDraw(Canvas c) {
        c.drawCircle(cx, cy, r + 6 * d, base);
        c.drawCircle(cx, cy, r, hues);
        c.drawCircle(cx, cy, r, white);
        c.drawCircle(cx, cy, r, innerShade);                 // colours sit slightly recessed
        c.drawCircle(cx, cy, r + 1 * d, rim);                // metallic rim, brighter at the top
        c.drawCircle(cx, cy, r + 6.5f * d, outerLine);       // faint outer edge of the dark ring
        double a = Math.toRadians(hue);
        float kr = Math.max(0f, r - 22 * d); // the knob stays fully inside, so the wheel's edge is never covered
        float kx = cx + (float) Math.cos(a) * sat * kr;
        float ky = cy + (float) Math.sin(a) * sat * kr;
        c.drawCircle(kx, ky, 20 * d, knob);
        knobFill.setColor(0xFF000000 | current());
        c.drawCircle(kx, ky, 15 * d, knobFill);
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        float dx = e.getX() - cx, dy = e.getY() - cy;
        float dist = (float) Math.sqrt(dx * dx + dy * dy);
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                if (dist > r + 30 * d) return false;
                if (anim != null) anim.cancel();
                dragging = true;
                moved = false;
                downX = e.getX();
                downY = e.getY();
                if (e.getEventTime() - lastTap < 300) { // double tap: dead centre, perfect white
                    lastTap = 0;
                    glideToWhite();
                    return true;
                }
                lastTap = e.getEventTime();
                glideTo(dx, dy, dist); // a tap glides there, same feel as the brightness bar
                return true;
            case MotionEvent.ACTION_MOVE:
                if (!dragging) return false;
                if (!moved) {
                    if (Math.hypot(e.getX() - downX, e.getY() - downY) < 8 * d) return true;
                    moved = true; // a real drag: follow the finger
                    if (anim != null) anim.cancel();
                }
                update(dx, dy, dist, false);
                return true;
            case MotionEvent.ACTION_UP:
                if (!dragging) return false;
                dragging = false;
                if (moved) update(dx, dy, dist, true); // a tap: the glide finishes on its own
                return true;
            case MotionEvent.ACTION_CANCEL:
                dragging = false;
                return true;
        }
        return false;
    }

    private boolean moved;
    private long lastTap;

    private void glideToWhite() {
        final float fs = sat;
        anim = ValueAnimator.ofFloat(0f, 1f);
        anim.setDuration(Anim.ms(420));
        anim.setInterpolator(new PathInterpolator(0.4f, 0f, 0.2f, 1f));
        anim.addUpdateListener(v -> {
            float t = (float) v.getAnimatedValue();
            sat = fs * (1f - t);
            invalidate();
            if (listener != null) listener.onColor(t >= 1f ? 0xFFFFFF : current(), t >= 1f);
        });
        anim.start();
    }
    private float downX, downY;

    private void glideTo(float dx, float dy, float dist) {
        float a = (float) Math.toDegrees(Math.atan2(dy, dx));
        if (a < 0) a += 360f;
        float ts = Math.min(1f, dist / Math.max(1f, r - 22 * d));
        if (ts > 0.93f) ts = 1f;
        final float fh = hue, fs = sat, tsF = ts;
        float diff = ((a - fh + 540f) % 360f) - 180f;
        final float dh = (fs < 0.02f) ? 0f : diff;
        if (fs < 0.02f) hue = a;
        final float fh2 = hue;
        anim = ValueAnimator.ofFloat(0f, 1f);
        anim.setDuration(Anim.ms(420));
        anim.setInterpolator(new PathInterpolator(0.4f, 0f, 0.2f, 1f));
        anim.addUpdateListener(v -> {
            float t = (float) v.getAnimatedValue();
            hue = (fh2 + dh * t + 360f) % 360f;
            sat = fs + (tsF - fs) * t;
            invalidate();
            if (listener != null) listener.onColor(current(), t >= 1f);
        });
        anim.start();
    }

    private void update(float dx, float dy, float dist, boolean done) {
        float a = (float) Math.toDegrees(Math.atan2(dy, dx));
        if (a < 0) a += 360f;
        hue = a;
        sat = Math.min(1f, dist / Math.max(1f, r - 22 * d)); // same scale the knob is drawn at
        if (sat > 0.93f) sat = 1f;
        invalidate();
        if (listener != null) listener.onColor(current(), done);
    }
}
