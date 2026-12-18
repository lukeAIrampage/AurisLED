package com.luke.aurisled;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Bitmap;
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
    private final Paint whiteP = new Paint(Paint.ANTI_ALIAS_FLAG);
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
        whiteP.setShader(new RadialGradient(cx, cy, r,
                new int[]{0xFFFFFFFF, 0xEBFFFFFF, 0x00FFFFFF}, new float[]{0f, .15f, 1f}, Shader.TileMode.CLAMP));
    }

    @Override
    protected void onDraw(Canvas c) {
        if (Skin.modern) {
            drawModern(c);
            return;
        }
        c.drawCircle(cx, cy, r + 6 * d, base);
        c.drawCircle(cx, cy, r, hues);
        c.drawCircle(cx, cy, r, whiteP);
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
        if (Skin.modern) return modernTouch(e);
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

    // ================================================================ MODERN
    // A true colour disc (every point is exactly the colour you get), lit softly; a clean ring as the cursor.
    // Hue layout: yellow up at the top right, the rainbow running anticlockwise (screen angle = 15° − hue).
    // Two modes (the switch above the wheel): COLOUR and WHITE (one disc from cool at the top through neutral to warm).

    private boolean white;           // WHITE mode
    private float wT = .5f, wX = 0;  // the cursor in WHITE mode: 0..1 top→bottom, -1..1 left→right
    private boolean fromWhite;       // crossfade between the two discs
    private float fadeT = 1f;
    private ValueAnimator fadeA;
    private Bitmap disc;
    private int discKey;
    private final Paint mPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final Paint mLine = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint kShadow = new Paint(Paint.ANTI_ALIAS_FLAG), kFill = new Paint(Paint.ANTI_ALIAS_FLAG), kRing = new Paint(Paint.ANTI_ALIAS_FLAG);

    /** The colour disc: radius and centre, in this view's pixels (the glass bezel is built around it). */
    float discR() {
        return Skin.modern ? r : 0;
    }

    float discCx() {
        return cx;
    }

    float discCy() {
        return cy;
    }

    /** Start-up: the saved mode, quietly (no colour is sent). */
    void initWhite(boolean wh) {
        white = wh;
        fromWhite = wh;
        fadeT = 1f;
        invalidate();
    }

    boolean isWhite() {
        return white;
    }

    private static float angOf(float h) {
        return ((15 - h) % 360 + 360) % 360;
    }

    private static float hueOf(float a) {
        return ((15 - a) % 360 + 360) % 360;
    }

    private static final float[][] WHC = {{0, 178, 204, 255}, {.5f, 255, 245, 230}, {1, 255, 165, 45}};   // calibrated for RGB strips (their full white leans blue): colder top, centre a touch warm, warmer yellow bottom

    static int whiteAt(float t) {
        t = Math.max(0, Math.min(1, t));
        for (int i = 1; i < WHC.length; i++) {
            if (t <= WHC[i][0]) {
                float[] a = WHC[i - 1], b = WHC[i];
                float k = (t - a[0]) / (b[0] - a[0]);
                int rr = Math.round(a[1] + (b[1] - a[1]) * k), gg = Math.round(a[2] + (b[2] - a[2]) * k), bb = Math.round(a[3] + (b[3] - a[3]) * k);
                return rr << 16 | gg << 8 | bb;
            }
        }
        return 255 << 16 | 178 << 8 | 96;
    }

    /** The preview's hsv(): value 1. */
    private static int hsv(float h, float s) {
        return Color.HSVToColor(new float[]{h, s, 1f}) & 0xFFFFFF;
    }

    /** A smooth hue circle for the screen (no bright spokes at yellow / cyan / magenta), mixed toward white in linear light. */
    private static int smoothCol(float h, float sv) {
        float r = sm(5, h), g = sm(3, h), b = sm(1, h);
        float e = sv * sv * (3 - 2 * sv);
        return enc(1 + (lin(r) - 1) * e) << 16 | enc(1 + (lin(g) - 1) * e) << 8 | enc(1 + (lin(b) - 1) * e);
    }

    private static float sm(int n, float h) {
        float k = (n + h / 60f) % 6, x = Math.max(0, Math.min(Math.min(k, 4 - k), 1)), e = x * x * (3 - 2 * x);
        return 1 - e;
    }

    private static float lin(float v) {
        return (float) Math.pow(v, 2.2);
    }

    private static int enc(float v) {
        return Math.round(255 * (float) Math.pow(Math.max(0, v), 1 / 2.2));
    }

    private Bitmap discImg() {
        int n = (int) Math.ceil(2 * r);
        int key = n * 31 + Math.round(r * 10);
        if (disc != null && discKey == key) return disc;
        float R = r, kR = r - 22 * d;
        int[] px = new int[n * n];
        for (int y = 0; y < n; y++) {
            for (int x = 0; x < n; x++) {
                float dx = x + .5f - R, dy = y + .5f - R, dd = (float) Math.hypot(dx, dy);
                if (dd > R + 1) continue;
                float a = (float) Math.toDegrees(Math.atan2(dy, dx));
                if (a < 0) a += 360;
                int col = smoothCol(hueOf(a), Math.min(1, dd / kR));
                int al = Math.round(255 * Math.max(0, Math.min(1, R + .5f - dd)));
                px[y * n + x] = al << 24 | col;
            }
        }
        disc = Bitmap.createBitmap(px, n, n, Bitmap.Config.ARGB_8888);
        discKey = key;
        return disc;
    }

    private void paintDisc(Canvas c, boolean wh, float alpha) {
        if (alpha <= 0.002f) return;
        if (!wh) {
            mPaint.setShader(null);
            mPaint.setAlpha(Math.round(255 * alpha));
            Bitmap b = discImg();
            c.drawBitmap(b, null, new android.graphics.RectF(cx - r, cy - r, cx + r, cy + r), mPaint);
        } else {
            int[] cols = new int[WHC.length];
            float[] pos = new float[WHC.length];
            for (int i = 0; i < WHC.length; i++) {
                cols[i] = 0xFF000000 | Math.round(WHC[i][1]) << 16 | Math.round(WHC[i][2]) << 8 | Math.round(WHC[i][3]);
                pos[i] = WHC[i][0];
            }
            mPaint.setShader(new LinearGradient(0, cy - r, 0, cy + r, cols, pos, Shader.TileMode.CLAMP));
            mPaint.setAlpha(Math.round(255 * alpha));
            c.drawCircle(cx, cy, r, mPaint);
            mPaint.setShader(null);
        }
    }

    /** The cursor's place for a mode, and its colour. */
    private float[] knobAt(boolean wh) {
        if (wh) {
            int v = whiteAt(wT);
            return new float[]{cx + wX * r, cy - r + wT * 2 * r, v};
        }
        double a = Math.toRadians(angOf(hue));
        float kR = Math.max(0, r - 22 * d);
        return new float[]{cx + (float) Math.cos(a) * sat * kR, cy + (float) Math.sin(a) * sat * kR, hsv(hue, sat)};
    }

    private void drawModern(Canvas c) {
        if (r <= 1) return;
        boolean fd = fadeT < 1f && fromWhite != white;
        if (fd) {   // a true crossfade: old × (1 − t) + new × t, added
            int l = c.saveLayer(cx - r - 2, cy - r - 2, cx + r + 2, cy + r + 2, null);
            paintDisc(c, fromWhite, 1 - fadeT);
            mPaint.setXfermode(new android.graphics.PorterDuffXfermode(android.graphics.PorterDuff.Mode.ADD));
            paintDisc(c, white, fadeT);
            mPaint.setXfermode(null);
            c.restoreToCount(l);
        } else paintDisc(c, white, 1f);
        // soft light on the disc + a fine hairline
        mPaint.setShader(new RadialGradient(cx - r * .4f, cy - r * .5f, r * 1.2f, 0x1AFFFFFF, 0x00FFFFFF, Shader.TileMode.CLAMP));
        mPaint.setAlpha(255);
        c.drawCircle(cx, cy, r, mPaint);
        mPaint.setShader(null);
        mLine.setStyle(Paint.Style.STROKE);
        mLine.setStrokeWidth(d);
        mLine.setColor(0x38FFFFFF);
        c.drawCircle(cx, cy, r, mLine);
        // the cursor: one cursor glides to its place in the new disc
        float kx, ky;
        int col;
        if (fd) {
            float[] A = knobAt(fromWhite), B = knobAt(white);
            float t = fadeT;
            kx = A[0] + (B[0] - A[0]) * t;
            ky = A[1] + (B[1] - A[1]) * t;
            int a = (int) A[2], b = (int) B[2];
            col = Math.round((a >> 16 & 255) + ((b >> 16 & 255) - (a >> 16 & 255)) * t) << 16
                    | Math.round((a >> 8 & 255) + ((b >> 8 & 255) - (a >> 8 & 255)) * t) << 8
                    | Math.round((a & 255) + ((b & 255) - (a & 255)) * t);
        } else {
            float[] P = knobAt(white);
            kx = P[0];
            ky = P[1];
            col = (int) P[2];
        }
        drawKnob(c, kx, ky, col);
    }

    /** 34 px: the picked colour inside a 4 px white ring, a faint dark line inside it, a hairline outside, a soft shadow. */
    private Bitmap kShadowBmp;

    private void drawKnob(Canvas c, float x, float y, int col) {
        float R = 17 * d;
        if (kShadowBmp == null) {   // the soft shadow, blurred once (dragging only moves it)
            int n = Math.round(2 * R + 40 * d);
            kShadowBmp = Bitmap.createBitmap(n, n, Bitmap.Config.ALPHA_8);
            Paint q = new Paint(Paint.ANTI_ALIAS_FLAG);
            q.setColor(0xFF000000);
            q.setMaskFilter(new android.graphics.BlurMaskFilter(8.5f * d, android.graphics.BlurMaskFilter.Blur.NORMAL));
            new Canvas(kShadowBmp).drawCircle(n / 2f, n / 2f, R, q);
        }
        kShadow.setColor(0x73000000);
        c.drawBitmap(kShadowBmp, x - kShadowBmp.getWidth() / 2f, y + 3 * d - kShadowBmp.getHeight() / 2f, kShadow);
        kRing.setStyle(Paint.Style.STROKE);
        kRing.setStrokeWidth(.6f * d);
        kRing.setColor(0x38000000);
        c.drawCircle(x, y, R + .3f * d, kRing);
        kFill.setColor(0xFF000000 | col);
        c.drawCircle(x, y, R, kFill);
        kRing.setStrokeWidth(4.6f * d);
        kRing.setColor(0x1F000000);
        c.drawCircle(x, y, R - 2.3f * d, kRing);
        kRing.setStrokeWidth(4 * d);
        kRing.setColor(0xFFFFFFFF);
        c.drawCircle(x, y, R - 2 * d, kRing);
    }

    private static final android.view.animation.Interpolator EASE = t -> t < .5f ? 4 * t * t * t : 1 - (float) Math.pow(-2 * t + 2, 3) / 2;

    /** COLOUR / WHITE: the two discs crossfade, the cursor glides, and the lights take the new mode's colour. */
    void setWhite(boolean wh, boolean animate) {
        if (wh == white) return;
        fromWhite = white;
        white = wh;
        if (fadeA != null) fadeA.cancel();
        if (animate && Anim.on) {
            fadeT = 0;
            fadeA = ValueAnimator.ofFloat(0f, 1f);
            fadeA.setDuration(480);
            fadeA.setInterpolator(EASE);
            fadeA.addUpdateListener(a -> {
                fadeT = (float) a.getAnimatedValue();
                invalidate();
            });
            fadeA.start();
        } else fadeT = 1;
        if (white) {
            if (listener != null) listener.onColor(whiteAt(wT), true);
        } else {
            if (sat < .05f) sat = .85f;
            if (listener != null) listener.onColor(hsv(hue, sat), true);
        }
        invalidate();
    }

    private ValueAnimator tw;

    private interface Step {
        void at(float t);
    }

    /** Double tap to white: a slow sine glide (cursor and lights together, like a synth's portamento). */
    private static final android.view.animation.Interpolator SINE_IO = t -> (float) (-(Math.cos(Math.PI * t) - 1) / 2);

    private void tween(long ms, Step s) {
        tween(ms, s, EASE);
    }

    private void tween(long ms, Step s, android.view.animation.Interpolator ip) {
        if (tw != null) tw.cancel();
        if (anim != null) anim.cancel();
        tw = ValueAnimator.ofFloat(0f, 1f);
        tw.setDuration(Anim.ms(ms));
        tw.setInterpolator(ip);
        tw.addUpdateListener(a -> {
            s.at((float) a.getAnimatedValue());
            invalidate();
        });
        tw.start();
    }

    private void stopTween() {
        if (tw != null) tw.cancel();
        if (anim != null) anim.cancel();
    }

    private float[] clampDisc(float dx, float dy) {
        float dd = (float) Math.hypot(dx, dy), m = r - 6 * d, k = dd > m ? m / dd : 1;
        return new float[]{dx * k, dy * k};
    }

    private boolean mDown, mDrag;
    private float mx0, my0;
    private long mLast;

    private boolean modernTouch(MotionEvent e) {
        float dx = e.getX() - cx, dy = e.getY() - cy, dd = (float) Math.hypot(dx, dy);
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN: {
                if (dd > r + 30 * d) return false;
                stopTween();
                mDown = true;
                mDrag = false;
                mx0 = e.getX();
                my0 = e.getY();
                if (white) {   // tap: the cursor and the colour glide there; double tap: dead centre, pure white
                    long now = e.getEventTime();
                    boolean dbl = now - mLast < 300;
                    mLast = dbl ? 0 : now;
                    float[] q = clampDisc(dx, dy);
                    final float tt = dbl ? .5f : (q[1] + r) / (2 * r), tx = dbl ? 0 : q[0] / r, ft = wT, fx = wX;
                    tween(dbl ? 800 : 360, t -> {
                        wT = ft + (tt - ft) * t;
                        wX = fx + (tx - fx) * t;
                        if (listener != null) listener.onColor(whiteAt(wT), t >= 1);
                    }, dbl ? SINE_IO : EASE);
                    return true;
                }
                long now = e.getEventTime();
                if (now - mLast < 300) {   // double tap: dead centre, perfect white
                    mLast = 0;
                    final float fs = sat;
                    tween(800, t -> {
                        sat = fs * (1 - t);
                        if (listener != null) listener.onColor(t >= 1 ? 0xFFFFFF : hsv(hue, sat), t >= 1);
                    }, SINE_IO);
                    return true;
                }
                mLast = now;
                float a = (float) Math.toDegrees(Math.atan2(dy, dx));
                if (a < 0) a += 360;
                a = hueOf(a);
                float ts = Math.min(1, dd / Math.max(1, r - 22 * d));
                if (ts > .93f) ts = 1;
                final float fs = sat, fh = fs < .02f ? a : hue, dh = fs < .02f ? 0 : ((a - fh + 540) % 360) - 180, tsF = ts;
                tween(420, t -> {
                    hue = (fh + dh * t + 360) % 360;
                    sat = fs + (tsF - fs) * t;
                    if (listener != null) listener.onColor(hsv(hue, sat), t >= 1);
                });
                return true;
            }
            case MotionEvent.ACTION_MOVE:
                if (!mDown) return false;
                if (!mDrag) {
                    if (Math.hypot(e.getX() - mx0, e.getY() - my0) < 8 * d) return true;
                    mDrag = true;
                    stopTween();
                    getParent().requestDisallowInterceptTouchEvent(true);
                }
                mMove(dx, dy, dd, false);
                return true;
            case MotionEvent.ACTION_UP:
                if (!mDown) return false;
                mDown = false;
                if (mDrag) mMove(dx, dy, dd, true);
                return true;
            case MotionEvent.ACTION_CANCEL:
                mDown = false;
                return true;
        }
        return false;
    }

    private void mMove(float dx, float dy, float dd, boolean done) {
        if (white) {
            float[] q = clampDisc(dx, dy);
            wT = (q[1] + r) / (2 * r);
            wX = q[0] / r;
            invalidate();
            if (listener != null) listener.onColor(whiteAt(wT), done);
            return;
        }
        float a = (float) Math.toDegrees(Math.atan2(dy, dx));
        if (a < 0) a += 360;
        hue = hueOf(a);
        sat = Math.min(1, dd / Math.max(1, r - 22 * d));
        if (sat > .93f) sat = 1;
        invalidate();
        if (listener != null) listener.onColor(hsv(hue, sat), done);
    }
}
