package com.luke.aurisled;

import android.animation.ArgbEvaluator;
import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Shader;
import android.view.MotionEvent;
import android.view.View;
import android.view.animation.PathInterpolator;

/** Tall pill slider, filled with the zone's color, 1–100 %. */
final class BrightnessSlider extends View {

    interface Listener {
        void onBrightness(int percent, boolean done);
    }

    private Listener listener;
    private int value = 100;
    private int tint = 0xFFFFFF;
    private float shown = 100;        // value as drawn (eases toward value)
    private ValueAnimator anim;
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
        border.setStrokeWidth(2 * d);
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
        if ((anim != null && anim.isRunning()) || (follow != null && follow.isRunning())) {
            value = Math.max(1, Math.min(100, v));
            return; // let the running ease finish
        }
        value = Math.max(1, Math.min(100, v));
        shown = value;
        invalidate();
    }

    /** Glide to a new level and color (used when switching zones). */
    void animateTo(int v, int newTint) {
        final int target = Math.max(1, Math.min(100, v));
        final float fromV = shown;
        final int fromC = 0xFF000000 | tint, toC = 0xFF000000 | newTint;
        final ArgbEvaluator ev = new ArgbEvaluator();
        if (anim != null) anim.cancel();
        value = target;
        anim = ValueAnimator.ofFloat(0f, 1f);
        anim.setDuration(Anim.ms(550));
        anim.setInterpolator(new PathInterpolator(0.4f, 0f, 0.2f, 1f));
        anim.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
            @Override
            public void onAnimationUpdate(ValueAnimator a) {
                float t = (float) a.getAnimatedValue();
                shown = fromV + (target - fromV) * t;
                tint = ((Integer) ev.evaluate(t, fromC, toC)) & 0xFFFFFF;
                invalidate();
            }
        });
        anim.start();
    }

    void setTint(int rgb) {
        if (anim != null && anim.isRunning()) return;
        tint = rgb;
        invalidate();
    }

    @Override
    protected void onDraw(Canvas c) {
        float inset = 12 * d; // room for the glow
        boolean cb = Skin.carbon;
        if (cb) rect.set(12.3f * d, 13.2f * d, getWidth() - 11.5f * d, getHeight() - 11.5f * d); // inside the chrome frame
        else rect.set(0, 0, getWidth(), getHeight());
        float rad = (cb ? 13 : 16) * d; // same rounding as the zone cards
        if (cb) {
            int tc = track.getColor();
            track.setColor(0xFF08090B);
            c.drawRoundRect(rect, rad, rad, track);
            track.setColor(tc);
        } else c.drawRoundRect(rect, rad, rad, track);

        // keeps moving all the way down: at 1 % the gap above the sun equals the gap below it (18 + 20 + 18 dp)
        float minH = 56 * d;
        float h = minH + (rect.height() - minH) * Math.max(0f, Math.min(1f, (shown - 1f) / 99f));
        fr.set(rect.left, rect.bottom - h, rect.right, rect.bottom);
        int solid = 0xFF000000 | tint;
        int faded = 0x8C000000 | tint;
        fill.setShader(new LinearGradient(0, fr.top, 0, fr.bottom, solid, faded, Shader.TileMode.CLAMP));
        fill.setShadowLayer(inset, 0, 0, 0x80000000 | tint);
        c.save();
        c.clipRect(rect);
        c.drawRoundRect(fr, rad, rad, fill);
        c.restore();
        // metallic rim, brighter at the top (same as the colour wheel)
        border.setShader(new LinearGradient(0, rect.top, 0, rect.bottom, new int[]{0x8CFFFFFF, 0x2EFFFFFF, 0x52FFFFFF},
                new float[]{0f, 0.5f, 1f}, Shader.TileMode.CLAMP));
        if (!cb) {
            fr.set(rect.left + d, rect.top + d, rect.right - d, rect.bottom - d);
            c.drawRoundRect(fr, rad - d, rad - d, border);
        }

        int lum = (int) (0.3 * ((tint >> 16) & 0xFF) + 0.59 * ((tint >> 8) & 0xFF) + 0.11 * (tint & 0xFF));
        boolean light = lum > 150;
        text.setColor(shown > 88 && light ? 0xFF0D1014 : 0xFFFFFFFF);
        c.drawText(Math.round(shown) + "%", rect.centerX(), rect.top + 34 * d, text);

        // sun icon
        icon.setColor(light ? 0xCC0D1014 : 0xCCFFFFFF);
        float sx = rect.centerX(), sy = rect.bottom - 28 * d;
        c.drawCircle(sx, sy, 4 * d, icon);
        for (int i = 0; i < 8; i++) {
            double a = Math.PI / 4 * i;
            float cos = (float) Math.cos(a), sin = (float) Math.sin(a);
            c.drawLine(sx + cos * 7.5f * d, sy + sin * 7.5f * d, sx + cos * 10 * d, sy + sin * 10 * d, icon);
        }
        if (cb) {
            frameDst.set(6.1f * d, 1.2f * d, 72.7f * d, getHeight() + 0.5f * d);
            c.drawBitmap(Skin.bitmap(getResources(), R.drawable.frame_slider), null, frameDst, framePaint);
        }
    }

    private final RectF frameDst = new RectF();
    private final Paint framePaint = new Paint(Paint.FILTER_BITMAP_FLAG | Paint.ANTI_ALIAS_FLAG);

    private ValueAnimator follow; // eases the bar to a tapped spot

    private void easeShownTo(final float target, long ms) {
        if (anim != null) anim.cancel();
        if (follow != null) follow.cancel();
        final float from = shown;
        follow = ValueAnimator.ofFloat(0f, 1f);
        follow.setDuration(Anim.ms(ms));
        follow.setInterpolator(new PathInterpolator(0.4f, 0f, 0.2f, 1f));
        follow.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
            @Override
            public void onAnimationUpdate(ValueAnimator a) {
                shown = from + (target - from) * (float) a.getAnimatedValue();
                invalidate();
            }
        });
        follow.start();
    }

    private boolean moved;

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        int a = e.getActionMasked();
        if (a == MotionEvent.ACTION_CANCEL) return true;
        if (a != MotionEvent.ACTION_DOWN && a != MotionEvent.ACTION_MOVE && a != MotionEvent.ACTION_UP) return false;
        float frac = 1f - e.getY() / getHeight();
        // a finger can't reach the very edge: the last 6 % at each end snap to 1 % / 100 %
        int v = Math.max(1, Math.min(100, Math.round((frac - 0.06f) / 0.88f * 100f)));
        boolean done = a == MotionEvent.ACTION_UP;
        if (a == MotionEvent.ACTION_DOWN) {
            // tap: glide the bar to the new level
            moved = false;
            value = v;
            easeShownTo(v, 420);
            if (listener != null) listener.onBrightness(value, false);
            return true;
        }
        if (a == MotionEvent.ACTION_MOVE) {
            moved = true;
            boolean easing = follow != null && follow.isRunning();
            value = v;
            if (easing && Math.abs(v - shown) > 2) easeShownTo(v, 110); // catch up softly, then follow the finger
            else {
                if (follow != null) follow.cancel();
                shown = v;
                invalidate();
            }
            if (listener != null) listener.onBrightness(value, false);
            return true;
        }
        // up
        value = v;
        if (moved && (follow == null || !follow.isRunning())) {
            shown = v;
            invalidate();
        }
        if (listener != null) listener.onBrightness(value, done);
        return true;
    }
}
