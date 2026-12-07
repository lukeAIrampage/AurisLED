package com.luke.aurisled;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.BlurMaskFilter;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.DashPathEffect;
import android.graphics.Paint;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffXfermode;
import android.graphics.RectF;
import android.view.MotionEvent;
import android.view.View;
import android.view.animation.AccelerateDecelerateInterpolator;

import java.util.List;

/**
 * The user's top-down photo of his silver Auris Touring Sports (900×1860), with the interior
 * light strips glowing through the glass roof in their live colors.
 * All coordinates are in the photo's pixels, same as the preview page.
 */
final class CarView extends View {

    static final int PART_FEET = 0, PART_DASH = 1, PART_DOORS = 2;

    interface Listener {
        void onZoneTap(int zoneIndex);
    }

    // view box around the photo (room for the shadow)
    private static final float VB_X = -40, VB_Y = -20, VB_W = 980, VB_H = 1900;
    private static final float IMG_W = 900, IMG_H = 1860;

    // shapes: {0, cx, cy, rx, ry} = ellipse, {1, x, y, w, h, r} = rounded rect
    private static final float[][][] GLOW = {
            {{0, 340, 782, 78, 30}, {0, 560, 782, 78, 30}, {0, 340, 1072, 72, 26}, {0, 560, 1072, 72, 26}},
            {{1, 236, 672, 428, 18, 9}},
            {{1, 228, 745, 16, 240, 8}, {1, 656, 745, 16, 240, 8}}
    };
    private static final float[][][] CORE = {
            {{0, 340, 782, 46, 11}, {0, 560, 782, 46, 11}, {0, 340, 1072, 42, 9}, {0, 560, 1072, 42, 9}},
            {{1, 244, 677, 412, 8, 4}},
            {{1, 232, 750, 7, 230, 3.5f}, {1, 661, 750, 7, 230, 3.5f}}
    };
    private static final float[][][] RING = {
            {{250, 740, 180, 84}, {470, 740, 180, 84}, {258, 1036, 164, 72}, {478, 1036, 164, 72}},
            {{222, 656, 456, 50}},
            {{210, 728, 52, 274}, {638, 728, 52, 274}}
    };
    private static final float[][][] HIT = {
            {{240, 730, 420, 110}, {240, 1025, 420, 95}},
            {{180, 600, 540, 125}},
            {{90, 725, 170, 290}, {640, 725, 170, 290}}
    };

    private List<Zone> zones;
    private int selected = -1;
    private int prevSel = -99;
    private float fade = 1f;
    private ValueAnimator fader;
    private Listener listener;

    private final Bitmap car;
    private final Paint bmp = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final Paint roofPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final Paint shadow = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint haze = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint glow = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint soft = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint core = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint ring = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF r = new RectF();
    private float scale = 1, ox = 0, oy = 0;
    private Bitmap carSized; // photo pre-shrunk to screen size, so thin lines stay smooth
    private final Bitmap carClosed;
    private Bitmap carClosedSized;
    private float roof = 0f;                     // closed-roof overlay (intro), 0..1
    private float shadowLevel = 0f;              // car shadow: off (looked like a dark halo)
    private final float[] level = {1f, 1f, 1f};  // per light part (intro), 0..1
    private float fixedCarH = -1f;               // car height in px, locked to the intro video

    CarView(Context c) {
        super(c);
        setLayerType(LAYER_TYPE_SOFTWARE, null); // blur + screen blending
        BitmapFactory.Options o = new BitmapFactory.Options();
        o.inScaled = false;
        car = BitmapFactory.decodeResource(getResources(), R.drawable.car, o);
        carClosed = BitmapFactory.decodeResource(getResources(), R.drawable.car_closed, o);

        shadow.setColor(0x99000000);
        shadow.setMaskFilter(new BlurMaskFilter(48, BlurMaskFilter.Blur.NORMAL));
        PorterDuffXfermode screen = new PorterDuffXfermode(PorterDuff.Mode.SCREEN);
        haze.setMaskFilter(new BlurMaskFilter(72, BlurMaskFilter.Blur.NORMAL));
        haze.setXfermode(screen);
        haze.setAlpha(190);
        glow.setMaskFilter(new BlurMaskFilter(34, BlurMaskFilter.Blur.NORMAL));
        glow.setXfermode(screen);
        soft.setMaskFilter(new BlurMaskFilter(9, BlurMaskFilter.Blur.NORMAL));
        soft.setXfermode(screen);
        core.setXfermode(screen);
        ring.setStyle(Paint.Style.STROKE);
        ring.setStrokeWidth(5);
        ring.setColor(Color.WHITE);
        ring.setPathEffect(new DashPathEffect(new float[]{14, 10}, 0));
    }

    void setZones(List<Zone> z) {
        zones = z;
        invalidate();
    }

    void setSelected(int index) {
        if (index == selected) return;
        prevSel = selected;
        selected = index;
        if (fader != null) fader.cancel();
        fader = ValueAnimator.ofFloat(0f, 1f);
        fader.setDuration(Anim.ms(450));
        fader.setInterpolator(new AccelerateDecelerateInterpolator());
        fader.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
            @Override
            public void onAnimationUpdate(ValueAnimator a) {
                fade = (float) a.getAnimatedValue();
                invalidate();
            }
        });
        fader.start();
    }

    void setListener(Listener l) {
        listener = l;
    }

    @Override
    protected void onSizeChanged(int w, int h, int ow, int oh) {
        layoutCar(w, h);
    }

    private void layoutCar(int w, int h) {
        if (w <= 0 || h <= 0) return;
        scale = fixedCarH > 0 ? fixedCarH / IMG_H : Math.min(w / VB_W, h / VB_H) * 0.88f;
        ox = (w - VB_W * scale) / 2f;
        oy = (h - VB_H * scale) / 2f;
        int bw = Math.round(IMG_W * scale), bh = Math.round(IMG_H * scale);
        carSized = shrink(car, bw, bh);
        carClosedSized = shrink(carClosed, bw, bh);
        invalidate();
    }

    /** Lock the car to an exact on-screen height (matches the intro video's last frame). */
    void setCarHeightPx(float h) {
        fixedCarH = h;
        layoutCar(getWidth(), getHeight());
    }

    /** Where the car photo sits, in this view's coordinates. */
    void getCarRect(RectF out) {
        float left = ox - VB_X * scale, top = oy - VB_Y * scale;
        out.set(left, top, left + IMG_W * scale, top + IMG_H * scale);
    }

    void setShadow(float a) {
        shadowLevel = a;
        invalidate();
    }

    private float body = 1f;
    private android.graphics.Matrix lightMatrix;

    /** Extra transform (in car-image units) for the light strips only; null = none. */
    void setLightMatrix(android.graphics.Matrix m) {
        lightMatrix = m;
        invalidate();
    }

    /** 0 = draw only the light strips (used over the intro video's last frame), 1 = normal. */
    void setBody(float b) {
        body = b;
        invalidate();
    }

    void setRoof(float a) {
        roof = a;
        invalidate();
    }

    void setPartLevel(int part, float v) {
        level[part] = v;
        invalidate();
    }

    /** High-quality downscale: halve step by step, then a final resize. One big jump looks jagged. */
    static Bitmap shrink(Bitmap src, int w, int h) {
        if (src == null || w <= 0 || h <= 0) return src;
        Bitmap b = src;
        while (b.getWidth() / 2 >= w && b.getHeight() / 2 >= h) {
            Bitmap half = Bitmap.createScaledBitmap(b, b.getWidth() / 2, b.getHeight() / 2, true);
            if (b != src) b.recycle();
            b = half;
        }
        if (b.getWidth() != w || b.getHeight() != h) {
            Bitmap fin = Bitmap.createScaledBitmap(b, w, h, true);
            if (b != src) b.recycle();
            b = fin;
        }
        return b;
    }

    @Override
    protected void onDraw(Canvas c) {
        c.save();
        c.translate(ox - VB_X * scale, oy - VB_Y * scale);
        c.scale(scale, scale);

        if (shadowLevel > 0.004f) {
            r.set(30, 10, IMG_W - 30, IMG_H - 10);
            shadow.setAlpha((int) (0x99 * shadowLevel));
            c.drawOval(r, shadow);
        }
        Bitmap pic = carSized != null ? carSized : car;
        if (pic != null && body > 0.004f) {
            r.set(0, 0, IMG_W, IMG_H);
            bmp.setAlpha((int) (255 * body));
            c.drawBitmap(pic, null, r, bmp);
            bmp.setAlpha(255);
        }

        boolean easing = stepBrightness();
        if (zones != null) {
            c.save();
            if (lightMatrix != null) c.concat(lightMatrix); // lights ride along with the car while the intro video settles
            for (Zone z : zones) {
                int zc = lit(z);
                for (int part : z.parts) {
                    if (level[part] <= 0.004f) continue;
                    int col = dim(zc, level[part]);
                    haze.setColor(col);
                    haze.setAlpha(190);
                    glow.setColor(col);
                    soft.setColor(col);
                    for (float[] s : GLOW[part]) {
                        shape(c, s, haze, true);
                        shape(c, s, glow, false);
                    }
                    for (float[] s : CORE[part]) {
                        shape(c, s, soft, false);
                        core.setColor(col);
                        shape(c, s, core, false);
                        core.setColor(((int) (0x66 * level[part]) << 24) | 0xFFFFFF);
                        shape(c, s, core, false);
                    }
                }
            }
            c.restore();
        }
        // closed roof on top (only during the intro)
        if (roof > 0.004f) {
            Bitmap rp = carClosedSized != null ? carClosedSized : carClosed;
            if (rp != null) {
                r.set(0, 0, IMG_W, IMG_H);
                roofPaint.setAlpha((int) (255 * roof));
                c.drawBitmap(rp, null, r, roofPaint);
            }
        }
        c.restore();
        if (easing) postInvalidateOnAnimation(); // lights still dimming / brightening
    }

    private void drawRing(Canvas c, int zi, float alpha) {
        alpha *= (1f - roof); // no selection outline while the roof is still closed (intro)
        if (zi < 0 || zi >= zones.size() || alpha <= 0.004f) return;
        ring.setAlpha((int) (255 * alpha));
        for (int part : zones.get(zi).parts) {
            for (float[] q : RING[part]) {
                r.set(q[0], q[1], q[0] + q[2], q[1] + q[3]);
                c.drawRoundRect(r, 22, 22, ring);
            }
        }
    }

    /** Draw an ellipse or rounded rect; "wide" inflates it for the outer haze. */
    private void shape(Canvas c, float[] s, Paint paint, boolean wide) {
        if (s[0] == 0) {
            float rx = wide ? s[3] * 1.6f : s[3], ry = wide ? s[4] * 2.4f : s[4];
            r.set(s[1] - rx, s[2] - ry, s[1] + rx, s[2] + ry);
            c.drawOval(r, paint);
        } else {
            float g = wide ? 24 : 0;
            r.set(s[1] - g, s[2] - g, s[1] + s[3] + g, s[2] + s[4] + g);
            c.drawRoundRect(r, s[5] + g, s[5] + g, paint);
        }
    }

    private static int dim(int c, float k) {
        return Color.rgb((int) (((c >> 16) & 0xFF) * k), (int) (((c >> 8) & 0xFF) * k), (int) ((c & 0xFF) * k));
    }

    // brightness the drawing shows per zone: eases toward the real value (instant when UI animation is off)
    private final java.util.IdentityHashMap<Zone, Float> shownBr = new java.util.IdentityHashMap<>();

    /** Moves every zone's shown brightness one frame closer; true while still on its way. */
    private boolean stepBrightness() {
        if (zones == null) return false;
        boolean moving = false;
        for (Zone z : zones) {
            float target = z.brightness;
            Float cur = shownBr.get(z);
            float v = cur == null || !Anim.on ? target : cur + (target - cur) * 0.2f;
            if (Math.abs(target - v) < 0.4f) v = target;
            else moving = true;
            shownBr.put(z, v);
        }
        return moving;
    }

    /** Zone color at its (shown) brightness, never fully dark so it stays visible. */
    private int lit(Zone z) {
        Float b = shownBr.get(z);
        float k = 0.3f + 0.7f * ((b != null ? b : z.brightness) / 100f);
        return Color.rgb((int) (((z.color >> 16) & 0xFF) * k), (int) (((z.color >> 8) & 0xFF) * k), (int) ((z.color & 0xFF) * k));
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        if (e.getAction() == MotionEvent.ACTION_DOWN) return true;
        if (e.getAction() != MotionEvent.ACTION_UP || zones == null || listener == null) return false;
        float x = (e.getX() - ox) / scale + VB_X;
        float y = (e.getY() - oy) / scale + VB_Y;
        for (int zi = 0; zi < zones.size(); zi++) {
            for (int part : zones.get(zi).parts) {
                for (float[] q : HIT[part]) {
                    if (x >= q[0] && x <= q[0] + q[2] && y >= q[1] && y <= q[1] + q[3]) {
                        listener.onZoneTap(zi);
                        return true;
                    }
                }
            }
        }
        return true;
    }
}
