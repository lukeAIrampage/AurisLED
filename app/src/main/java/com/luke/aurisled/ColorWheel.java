package com.luke.aurisled;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.Shader;
import android.graphics.SweepGradient;
import android.view.MotionEvent;
import android.view.View;

/** Hue around the circle, white in the middle. Drag anywhere on it. */
final class ColorWheel extends View {

    interface Listener {
        void onColor(int rgb, boolean done);
    }

    private Listener listener;
    private final Paint hues = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint white = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint knobFill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint knobRing = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint knobShadow = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final float d;
    private float cx, cy, r;
    private float hue = 0f, sat = 1f;
    private boolean dragging;

    ColorWheel(Context c) {
        super(c);
        d = getResources().getDisplayMetrics().density;
        knobRing.setStyle(Paint.Style.STROKE);
        knobRing.setStrokeWidth(4 * d);
        knobRing.setColor(Color.WHITE);
        knobShadow.setStyle(Paint.Style.STROKE);
        knobShadow.setStrokeWidth(2 * d);
        knobShadow.setColor(0x99000000);
    }

    void setListener(Listener l) {
        listener = l;
    }

    void setColor(int rgb) {
        float[] hsv = new float[3];
        Color.colorToHSV(0xFF000000 | rgb, hsv);
        hue = hsv[0];
        sat = hsv[1];
        invalidate();
    }

    private int current() {
        return Color.HSVToColor(new float[]{hue, sat, 1f}) & 0xFFFFFF;
    }

    @Override
    protected void onSizeChanged(int w, int h, int ow, int oh) {
        cx = w / 2f;
        cy = h / 2f;
        r = Math.min(w, h) / 2f - 20 * d;
        int[] cols = new int[13];
        for (int i = 0; i < 13; i++) cols[i] = Color.HSVToColor(new float[]{(i * 30) % 360, 1f, 1f});
        hues.setShader(new SweepGradient(cx, cy, cols, null));
        white.setShader(new RadialGradient(cx, cy, Math.max(r, 1f), Color.WHITE, 0x00FFFFFF, Shader.TileMode.CLAMP));
    }

    @Override
    protected void onDraw(Canvas c) {
        c.drawCircle(cx, cy, r, hues);
        c.drawCircle(cx, cy, r, white);
        double a = Math.toRadians(hue);
        float kx = cx + (float) Math.cos(a) * sat * r;
        float ky = cy + (float) Math.sin(a) * sat * r;
        float kr = 17 * d;
        knobFill.setColor(0xFF000000 | current());
        c.drawCircle(kx, ky, kr, knobFill);
        c.drawCircle(kx, ky, kr + 3 * d, knobShadow);
        c.drawCircle(kx, ky, kr, knobRing);
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        float dx = e.getX() - cx, dy = e.getY() - cy;
        float dist = (float) Math.sqrt(dx * dx + dy * dy);
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                if (dist > r + 30 * d) return false;
                dragging = true;
                // fall through
            case MotionEvent.ACTION_MOVE:
                if (!dragging) return false;
                update(dx, dy, dist, false);
                return true;
            case MotionEvent.ACTION_UP:
                if (!dragging) return false;
                dragging = false;
                update(dx, dy, dist, true);
                return true;
            case MotionEvent.ACTION_CANCEL:
                dragging = false;
                return true;
        }
        return false;
    }

    private void update(float dx, float dy, float dist, boolean done) {
        float a = (float) Math.toDegrees(Math.atan2(dy, dx));
        if (a < 0) a += 360f;
        hue = a;
        sat = Math.min(1f, dist / r);
        if (sat > 0.93f) sat = 1f; // easy to hit fully saturated colors at the edge
        invalidate();
        if (listener != null) listener.onColor(current(), done);
    }
}
