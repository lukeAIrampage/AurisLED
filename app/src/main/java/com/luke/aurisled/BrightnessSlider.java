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
                tint = OkColor.mix(fromC, toC, t);   // through OKLCH: no muddy middle between opposite colours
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
        if (Skin.modern) {
            drawModern(c);
            return;
        }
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
        follow.setInterpolator(Skin.modern && ms >= 400 ? new PathInterpolator(.65f, 0f, .35f, 1f) : new PathInterpolator(0.4f, 0f, 0.2f, 1f));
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
            easeShownTo(v, 420);   // MODERN: the same 420 ms, on the tap curve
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

    // ================================================================ MODERN
    // The bar is a capsule of glass (ModernGlass, radius 39); this draws the fill (lit from inside by the zone colour),
    // the percent and the sun.
    private final Paint mFill = new Paint(Paint.ANTI_ALIAS_FLAG), mGlow = new Paint(Paint.ANTI_ALIAS_FLAG), mLine = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final android.graphics.Path mp = new android.graphics.Path(), mq = new android.graphics.Path(), mClip = new android.graphics.Path();

    private static int mix(int a, int b, float k) {   // k of a, the rest b (sRGB), like CSS color-mix
        int r = Math.round((a >> 16 & 255) * k + (b >> 16 & 255) * (1 - k)), g = Math.round((a >> 8 & 255) * k + (b >> 8 & 255) * (1 - k)),
                bl = Math.round((a & 255) * k + (b & 255) * (1 - k));
        return r << 16 | g << 8 | bl;
    }

    private static final float GLOW_PAD = 60;   // dp of room around the glow mask for its blur
    private android.graphics.Bitmap glowMask, innerMask;
    private int maskW, maskH;

    /** The two soft glows of the fill, blurred once (they only move with the level and take the zone colour). */
    private void ensureMasks() {
        int W = getWidth(), H = getHeight();
        if (glowMask != null && maskW == W && maskH == H) return;
        maskW = W;
        maskH = H;
        float rad = 39 * d, pad = GLOW_PAD * d;
        // outer: the fill's capsule shrunk by 6, as tall as two screens (its lower part is always cut by the bar)
        android.graphics.Bitmap a = android.graphics.Bitmap.createBitmap(Math.round(W + 2 * pad), Math.round(2 * H + 2 * pad), android.graphics.Bitmap.Config.ALPHA_8);
        Canvas ca = new Canvas(a);
        Paint q = new Paint(Paint.ANTI_ALIAS_FLAG);
        q.setColor(0xFF000000);
        q.setMaskFilter(new android.graphics.BlurMaskFilter(29f * d, android.graphics.BlurMaskFilter.Blur.NORMAL));
        float rr = Math.max(0, rad - 6 * d);
        ca.drawRoundRect(new RectF(pad + 6 * d, pad, pad + W - 6 * d, pad + 2 * H), rr, rr, q);
        glowMask = a;
        // inner: white glow from the fill's edges inwards (inset 0 0 18px), inside a capsule as tall as two screens
        android.graphics.Bitmap b = android.graphics.Bitmap.createBitmap(W, 2 * H, android.graphics.Bitmap.Config.ALPHA_8);
        Canvas cb = new Canvas(b);
        android.graphics.Path in = new android.graphics.Path();
        in.addRoundRect(new RectF(0, 0, W, 2 * H), rad, rad, android.graphics.Path.Direction.CW);
        cb.clipPath(in);
        Paint s2 = new Paint(Paint.ANTI_ALIAS_FLAG);
        s2.setStyle(Paint.Style.STROKE);
        s2.setStrokeWidth(40 * d);
        s2.setColor(0xFF000000);
        s2.setMaskFilter(new android.graphics.BlurMaskFilter(15f * d, android.graphics.BlurMaskFilter.Blur.NORMAL));
        cb.drawRoundRect(new RectF(-20 * d, -20 * d, W + 20 * d, 2 * H + 20 * d), rad + 20 * d, rad + 20 * d, s2);
        innerMask = b;
    }

    private void drawModern(Canvas c) {
        float W = getWidth(), H = getHeight(), rad = 39 * d;
        rect.set(0, 0, W, H);
        mClip.reset();
        mClip.addRoundRect(rect, rad, rad, android.graphics.Path.Direction.CW);
        c.save();
        c.clipPath(mClip);   // overflow: hidden
        float minH = 56 * d;
        float h = minH + (H - minH) * Math.max(0f, Math.min(1f, (shown - 1f) / 99f));
        fr.set(0, H - h, W, H);
        int fc = tint & 0xFFFFFF;
        int layer = c.saveLayerAlpha(rect, Math.round(255 * .92f));
        // outer glow: 0 0 34px -6px, the colour at 70 % (blurred once into a mask, then only moved and tinted: no blur per frame)
        ensureMasks();
        mGlow.setColor(0xB3000000 | fc);
        mGlow.setMaskFilter(null);
        c.drawBitmap(glowMask, -GLOW_PAD * d, fr.top + 6 * d - GLOW_PAD * d, mGlow);
        // the fill: brighter at the top, the colour, deeper at the bottom
        mFill.setShader(new LinearGradient(0, fr.top, 0, fr.bottom, new int[]{0xFF000000 | mix(fc, 0xFFFFFF, .78f), 0xFF000000 | fc, 0xFF000000 | mix(fc, 0, .62f)},
                new float[]{0f, .32f, 1f}, Shader.TileMode.CLAMP));
        c.drawRoundRect(fr, rad, rad, mFill);
        mFill.setShader(null);
        // inside the fill: a soft white glow from its edges (inset 0 0 18px .12) and a bright line along the top (inset 0 1px 0 .55)
        mp.reset();
        mp.addRoundRect(fr, rad, rad, android.graphics.Path.Direction.CW);
        c.save();
        c.clipPath(mp);
        mLine.setColor(0x1FFFFFFF);
        c.drawBitmap(innerMask, 0, fr.top, mLine);
        mq.reset();
        android.graphics.RectF sh = new android.graphics.RectF(fr.left, fr.top + d, fr.right, fr.bottom + d);
        mq.addRoundRect(sh, rad, rad, android.graphics.Path.Direction.CW);
        android.graphics.Path edge = new android.graphics.Path(mp);
        edge.op(mq, android.graphics.Path.Op.DIFFERENCE);
        mLine.setStyle(Paint.Style.FILL);
        mLine.setColor(0x8CFFFFFF);
        c.drawPath(edge, mLine);
        c.restore();
        c.restoreToCount(layer);
        c.restore();

        int lum = (int) (0.3 * ((fc >> 16) & 0xFF) + 0.59 * ((fc >> 8) & 0xFF) + 0.11 * (fc & 0xFF));
        boolean light = lum > 150;
        // percent: Inter 600 18, top 16
        text.setTypeface(Fonts.inter(getContext(), 600, 18));
        text.setTextSize(18 * d);
        text.setLetterSpacing(-.025f);
        text.setFontFeatureSettings("'tnum'");   // steady digits: the % doesn't wobble while it counts
        text.setColor(shown > 88 && light ? 0xFF0D1014 : 0xFFFFFFFF);
        text.setShadowLayer(5.2f * d, 0, d, 0x40000000);
        Paint.FontMetrics fm = text.getFontMetrics();
        c.drawText(Math.round(shown) + "%", W / 2f, 16 * d - fm.ascent, text);
        text.clearShadowLayer();
        // the sun, 24 px at the bottom (16 from the edge)
        icon.setColor(light ? 0xCC0D1014 : 0xCCFFFFFF);
        icon.setStrokeWidth(2 * d);
        float sx = W / 2f, sy = H - 28 * d;
        c.drawCircle(sx, sy, 4 * d, icon);
        for (int i = 0; i < 8; i++) {
            double a = Math.PI / 4 * i;
            float cos = (float) Math.cos(a), sin = (float) Math.sin(a);
            float r0 = (i % 2 == 0 ? 8f : 8.06f) * d, r1 = (i % 2 == 0 ? 10f : 10.04f) * d;
            c.drawLine(sx + cos * r0, sy + sin * r0, sx + cos * r1, sy + sin * r1, icon);
        }
    }
}
