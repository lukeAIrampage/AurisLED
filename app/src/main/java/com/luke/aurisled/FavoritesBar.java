package com.luke.aurisled;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.os.Handler;
import android.os.Looper;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;

import java.util.List;

/**
 * Tray of favorite colors with a "+" at the end.
 * Tap a dot = use it. Tap + = save the current color. Hold a dot = replace / delete menu.
 */
final class FavoritesBar extends View {

    static final int MAX = 8;

    interface Listener {
        void onPick(Favorite f);

        void onAdd();

        void onHold(int slot, float centerX);
    }

    private Listener listener;
    private List<Favorite> colors;
    private List<Zone> zones;
    private final Paint letter = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint tray = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint trayBorder = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint shine = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint ring = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint plus = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF r = new RectF();
    private final Handler h = new Handler(Looper.getMainLooper());
    private final float d;
    private int downSlot = -1;
    private boolean longFired;

    FavoritesBar(Context c) {
        super(c);
        d = getResources().getDisplayMetrics().density;
        setLayerType(LAYER_TYPE_SOFTWARE, null);
        tray.setColor(0xFF12161C);
        trayBorder.setStyle(Paint.Style.STROKE);
        trayBorder.setStrokeWidth(d);
        trayBorder.setColor(0x0DFFFFFF);
        ring.setStyle(Paint.Style.STROKE);
        ring.setStrokeWidth(2 * d);
        plus.setStyle(Paint.Style.STROKE);
        plus.setStrokeWidth(2 * d);
        plus.setStrokeCap(Paint.Cap.ROUND);
        plus.setColor(0xB0FFFFFF);
        fill.setShadowLayer(5 * d, 0, 3 * d, 0x80000000);
        letter.setTextAlign(Paint.Align.CENTER);
        letter.setTextSize(15 * d);
        letter.setTypeface(Fonts.semibold(c));
    }

    void setListener(Listener l) {
        listener = l;
    }

    void setZones(List<Zone> z) {
        zones = z;
        invalidate();
    }

    void setColors(List<Favorite> c) {
        colors = c;
        invalidate();
    }

    // Fixed set of favorite slots; hold one to overwrite it with the current color.
    private int slots() {
        return colors == null ? 0 : colors.size();
    }

    private boolean isAdd(int slot) {
        return false;
    }

    private float slotW() {
        if (Skin.carbon) return (getWidth() - d - 52 * d) / Math.max(1, slots());
        return (getWidth() - 16 * d) / Math.max(1, slots());
    }

    float slotCenter(int slot) {
        if (Skin.carbon) return d / 2 + 26 * d + slotW() * slot + slotW() / 2f;
        return 8 * d + slotW() * slot + slotW() / 2f;
    }

    private final Paint cPanel = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint cFrame = new Paint(Paint.FILTER_BITMAP_FLAG | Paint.ANTI_ALIAS_FLAG);
    private final android.graphics.RectF cr = new android.graphics.RectF();
    private float trayAlpha() { // CARBON: the tray and its frame fade with the first dot
        return Skin.carbon ? dotAlpha[0] : 1f;
    }

    @Override
    protected void onDraw(Canvas c) {
        if (Skin.modern) {
            drawModern(c);
            return;
        }
        r.set(d / 2, ZoneCards.PAD_TOP_DP * d, getWidth() - d / 2, getHeight() - ZoneCards.PAD_BOTTOM_DP * d);
        boolean cb = Skin.carbon;
        if (cb) {
            cr.set(r.left + 6 * d, r.top + 3 * d, r.right - 6 * d, r.bottom - 3 * d);
            cPanel.setShader(new android.graphics.LinearGradient(0, cr.top, 0, cr.bottom, new int[]{0xFF1A1C1F, 0xFF0B0C0E, 0xFF060607}, new float[]{0f, .55f, 1f}, Shader.TileMode.CLAMP));
            cPanel.setAlpha((int) (255 * trayAlpha()));
            c.drawRoundRect(cr, 16 * d, 16 * d, cPanel);
        } else {
            c.drawRoundRect(r, 16 * d, 16 * d, tray);
            c.drawRoundRect(r, 16 * d, 16 * d, trayBorder);
        }
        float rad = cb ? 13 * d : Math.min(17 * d, slotW() / 2f - 3 * d);
        float cy = getHeight() / 2f;
        for (int i = 0; i < slots(); i++) {
            float cx = slotCenter(i);
            float da = i < dotAlpha.length ? dotAlpha[i] : 1f; // intro: dots appear one by one
            if (da <= 0.004f) continue;
            int dotLayer = -1;
            if (da < 0.999f) dotLayer = c.saveLayerAlpha(cx - rad - 4 * d, cy - rad - 4 * d, cx + rad + 4 * d, cy + rad + 4 * d, (int) (255 * da));
            if (isAdd(i)) {
                ring.setColor(0x40FFFFFF);
                c.drawCircle(cx, cy, rad - d, ring);
                c.drawLine(cx - 7 * d, cy, cx + 7 * d, cy, plus);
                c.drawLine(cx, cy - 7 * d, cx, cy + 7 * d, plus);
            } else {
                Favorite f = colors.get(i);
                if (f.type == Favorite.GENERIC || zones == null || zones.size() < 2) {
                    fill.setColor(0xFF000000 | f.color());
                    c.drawCircle(cx, cy, rad, fill);
                } else {
                    // top half = dash + doors, bottom half = feet (like the car: front at the top)
                    int top = f.colorFor(Zone.DASH);
                    int bottom = f.colorFor(Zone.FEET);
                    fill.setColor(top < 0 ? 0xFF0A0C10 : 0xFF000000 | top);
                    c.drawArc(cx - rad, cy - rad, cx + rad, cy + rad, 180, 180, true, fill);
                    fill.setColor(bottom < 0 ? 0xFF0A0C10 : 0xFF000000 | bottom);
                    c.drawArc(cx - rad, cy - rad, cx + rad, cy + rad, 0, 180, true, fill);
                }
                shine.setShader(new RadialGradient(cx - rad * 0.3f, cy - rad * 0.4f, rad * 0.9f,
                        0x55FFFFFF, 0x00FFFFFF, Shader.TileMode.CLAMP));
                c.drawCircle(cx, cy, rad, shine);
                ring.setColor(cb ? 0x38FFFFFF : 0x30FFFFFF);
                c.drawCircle(cx, cy, rad - d, ring);
                if (cb) { // black ring, then a faint light one around it
                    float sw = ring.getStrokeWidth();
                    ring.setStrokeWidth(2 * d);
                    ring.setColor(0xFF000000);
                    c.drawCircle(cx, cy, rad + d, ring);
                    ring.setStrokeWidth(d);
                    ring.setColor(0x1AFFFFFF);
                    c.drawCircle(cx, cy, rad + 2.5f * d, ring);
                    ring.setStrokeWidth(sw);
                }
            }
            if (dotLayer >= 0) c.restoreToCount(dotLayer);
        }
        if (cb) {
            cFrame.setAlpha((int) (255 * trayAlpha()));
            c.drawBitmap(Skin.bitmap(getResources(), R.drawable.frame_tray), null, r, cFrame);
        }
    }

    private final float[] dotAlpha = {1f, 1f, 1f, 1f, 1f, 1f, 1f, 1f, 1f, 1f};

    void setDotAlpha(int i, float a) {
        if (i >= 0 && i < dotAlpha.length) dotAlpha[i] = a;
        invalidate();
    }

    int dotCount() {
        return slots();
    }

    private final Runnable longPress = new Runnable() {
        @Override
        public void run() {
            if (downSlot >= 0 && !isAdd(downSlot) && listener != null) {
                longFired = true;
                performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
                listener.onHold(downSlot, slotCenter(downSlot));
            }
        }
    };

    private int slotAt(float x) {
        int s = (int) ((x - 8 * d) / slotW());
        return s >= 0 && s < slots() ? s : -1;
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        int slot = slotAt(e.getX());
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                downSlot = slot;
                longFired = false;
                h.postDelayed(longPress, 600);
                if (Skin.modern) pressDot(slot, true);
                return true;
            case MotionEvent.ACTION_MOVE:
                if (slot != downSlot) {
                    h.removeCallbacks(longPress);
                    downSlot = -1;
                    if (Skin.modern) pressDot(-1, false);
                }
                return true;
            case MotionEvent.ACTION_UP:
                h.removeCallbacks(longPress);
                if (Skin.modern) pressDot(-1, false);
                if (!longFired && downSlot >= 0 && slot == downSlot && listener != null) {
                    if (isAdd(slot)) listener.onAdd();
                    else {
                        listener.onPick(colors.get(slot));
                        if (Skin.modern) tapPop(slot);
                    }
                }
                downSlot = -1;
                return true;
            case MotionEvent.ACTION_CANCEL:
                h.removeCallbacks(longPress);
                if (Skin.modern) pressDot(-1, false);
                downSlot = -1;
                return true;
        }
        return false;
    }

    // ================================================================ MODERN
    // The tray is one piece of glass (ModernGlass); the dots are 34 px glass beads on it, spaced evenly (space-around).
    // A tapped preset springs back from the press and a soft ring leaves it.

    private final Paint mFill = new Paint(Paint.ANTI_ALIAS_FLAG), mShadow = new Paint(Paint.ANTI_ALIAS_FLAG), mIn = new Paint(Paint.ANTI_ALIAS_FLAG),
            mHi = new Paint(Paint.ANTI_ALIAS_FLAG), mPop = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final android.graphics.Path mClip = new android.graphics.Path();
    private int pressed = -1;
    private float pressK = 1f;                       // .92 while held (0.12 s)
    private android.animation.ValueAnimator pressA;
    private int popSlot = -1;
    private float popT = 1f;                         // 0..1 over 520 ms
    private android.animation.ValueAnimator popA;
    private static final android.view.animation.PathInterpolator POP_E = new android.view.animation.PathInterpolator(.33f, 0f, .25f, 1f);
    private static final android.view.animation.PathInterpolator RING_E = new android.view.animation.PathInterpolator(.2f, .6f, .3f, 1f);

    private void pressDot(int slot, boolean down) {
        if (pressA != null) pressA.cancel();
        if (down) pressed = slot;
        final float from = pressK, to = down && slot >= 0 ? .92f : 1f;
        pressA = android.animation.ValueAnimator.ofFloat(0f, 1f);
        pressA.setDuration(120);
        pressA.addUpdateListener(a -> {
            pressK = from + (to - from) * (float) a.getAnimatedValue();
            invalidate();
        });
        pressA.start();
    }

    private void tapPop(int slot) {
        if (pressA != null) pressA.cancel();
        pressK = 1f;
        pressed = -1;
        popSlot = slot;
        if (popA != null) popA.cancel();
        popT = 0f;
        popA = android.animation.ValueAnimator.ofFloat(0f, 1f);
        popA.setDuration(Anim.ms(520));
        popA.setInterpolator(new android.view.animation.LinearInterpolator());
        popA.addUpdateListener(a -> {
            popT = (float) a.getAnimatedValue();
            invalidate();
        });
        popA.start();
    }

    /** Scale of the popped dot: .9 → 1.08 (at 45 %) → 1 over 460 ms. */
    private float popScale() {
        float t = Math.min(1f, popT * 520f / 460f);
        if (t >= 1f) return 1f;
        if (t < .45f) return .9f + (1.08f - .9f) * POP_E.getInterpolation(t / .45f);
        return 1.08f + (1f - 1.08f) * POP_E.getInterpolation((t - .45f) / .55f);
    }

    private final Paint mBead = new Paint(Paint.FILTER_BITMAP_FLAG | Paint.ANTI_ALIAS_FLAG);
    private final java.util.HashMap<String, Bitmap> beads = new java.util.HashMap<>();

    /** One preset bead, drawn once per colour (its blurs never run again while you tap or the bar redraws). */
    private Bitmap bead(Favorite f, float rad) {
        String k = f.encode() + "/" + Math.round(rad);
        Bitmap bm = beads.get(k);
        if (bm != null) return bm;
        if (beads.size() > 32) beads.clear();
        int n = Math.round(rad * 4f);
        bm = Bitmap.createBitmap(n, n, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(bm);
        float cx = n / 2f, cy = n / 2f;
        // drop shadow: 0 4px 10px -4px #000
        mShadow.setColor(0xFF000000);
        mShadow.setMaskFilter(new android.graphics.BlurMaskFilter(Math.max(1, 8.2f * d), android.graphics.BlurMaskFilter.Blur.NORMAL));
        c.drawCircle(cx, cy + 4 * d, rad - 4 * d, mShadow);
        // the colour (split: top = dash + doors, bottom = feet)
        if (f.type == Favorite.GENERIC || zones == null || zones.size() < 2) {
            mFill.setColor(0xFF000000 | f.color());
            c.drawCircle(cx, cy, rad, mFill);
        } else {
            int top = f.colorFor(Zone.DASH), bottom = f.colorFor(Zone.FEET);
            mFill.setColor(top < 0 ? 0xFF0A0C10 : 0xFF000000 | top);
            c.drawArc(cx - rad, cy - rad, cx + rad, cy + rad, 180, 180, true, mFill);
            mFill.setColor(bottom < 0 ? 0xFF0A0C10 : 0xFF000000 | bottom);
            c.drawArc(cx - rad, cy - rad, cx + rad, cy + rad, 0, 180, true, mFill);
        }
        // highlight: radial at 35 % / 30 %, #ffffff55 fading out at 45 % of the farthest corner
        float hx = cx - rad + .35f * 2 * rad, hy = cy - rad + .30f * 2 * rad;
        float far = (float) Math.hypot(cx + rad - hx, cy + rad - hy);
        mHi.setShader(new RadialGradient(hx, hy, far * .45f, 0x55FFFFFF, 0x00FFFFFF, Shader.TileMode.CLAMP));
        c.drawCircle(cx, cy, rad, mHi);
        // inset light at the top edge (0 1px 1px white .6) and a darker lower edge (0 -3px 6px black .25)
        c.save();
        mClip.reset();
        mClip.addCircle(cx, cy, rad, android.graphics.Path.Direction.CW);
        c.clipPath(mClip);
        mIn.setStyle(Paint.Style.STROKE);
        mIn.setStrokeWidth(6 * d);
        mIn.setColor(0x99FFFFFF);
        mIn.setMaskFilter(new android.graphics.BlurMaskFilter(Math.max(.5f, .5f * d), android.graphics.BlurMaskFilter.Blur.NORMAL));
        c.drawCircle(cx, cy + d, rad + 3 * d, mIn);
        mIn.setStrokeWidth(20 * d);
        mIn.setColor(0x40000000);
        mIn.setMaskFilter(new android.graphics.BlurMaskFilter(Math.max(1, 5.2f * d), android.graphics.BlurMaskFilter.Blur.NORMAL));
        c.drawCircle(cx, cy - 3 * d, rad + 10 * d, mIn);
        c.restore();
        beads.put(k, bm);
        return bm;
    }

    private void drawModern(Canvas c) {
        float cy = getHeight() / 2f, rad = 17 * d;
        for (int i = 0; i < slots(); i++) {
            float cx = slotCenter(i);
            float da = i < dotAlpha.length ? dotAlpha[i] : 1f;
            if (da <= 0.004f) continue;
            int layer = c.saveLayerAlpha(cx - rad * 1.7f, cy - rad * 1.7f, cx + rad * 1.7f, cy + rad * 1.7f, Math.round(255 * da));
            float sc = 1f;
            if (i == pressed) sc *= pressK;
            if (i == popSlot && popT < 1f) sc *= popScale();
            c.save();
            c.scale(sc, sc, cx, cy);
            Bitmap bead = bead(colors.get(i), rad);
            c.drawBitmap(bead, cx - bead.getWidth() / 2f, cy - bead.getHeight() / 2f, mBead);
            c.restore();
            // the ring that leaves a tapped preset: 1.5 px white .75, grows to 1.55×, fades out
            if (i == popSlot && popT < 1f) {
                float e = RING_E.getInterpolation(popT), k = 1f + .55f * e;
                mPop.setStyle(Paint.Style.STROKE);
                mPop.setStrokeWidth(1.5f * d * k);
                mPop.setColor(0xFFFFFFFF);
                mPop.setAlpha(Math.round(255 * .75f * .9f * (1f - e)));
                c.drawCircle(cx, cy, (rad + .75f * d) * k, mPop);
            }
            c.restoreToCount(layer);
        }
    }
}
