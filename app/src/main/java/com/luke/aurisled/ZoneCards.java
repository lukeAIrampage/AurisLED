package com.luke.aurisled;

import android.content.Context;
import android.animation.ValueAnimator;
import android.graphics.Bitmap;
import android.graphics.BitmapShader;
import android.graphics.BlurMaskFilter;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffXfermode;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Path;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Shader;
import android.view.MotionEvent;
import android.view.View;
import android.view.animation.AccelerateDecelerateInterpolator;

import java.util.List;

/** One card per zone plus "Wszystkie", tinted with the zone's color. The selected card gets a breathing neon edge in its color(s). */
final class ZoneCards extends View {

    interface Listener {
        void onSelect(int index); // -1 = all
    }

    private List<Zone> zones;
    private int selected = -1;
    private Listener listener;
    private final float d;
    private final Paint bg = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint title = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint sub = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint dot = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF r = new RectF();
    private final RectF gr = new RectF();
    private final Paint glow = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint base = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint rim = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint inner = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path clip = new Path();
    private BlurMaskFilter innerSoft, innerHot;
    private final Paint haze = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint grain = new Paint();
    private final RectF hr = new RectF();
    private float pulse = 0f;
    private float fade = 1f;          // 0..1 crossfade between previous and new selection
    private int prevSel = -99;
    private ValueAnimator fader;
    private final RectF big = new RectF();
    private ValueAnimator pulser;

    ZoneCards(Context c) {
        super(c);
        d = getResources().getDisplayMetrics().density;
        setLayerType(LAYER_TYPE_SOFTWARE, null);
        stroke.setStyle(Paint.Style.STROKE);
        title.setColor(0xFFFFFFFF);
        title.setTextSize(13 * d);
        title.setLetterSpacing(0.01f); // clean, uppercase labels
        title.setTypeface(Fonts.semibold(c));
        sub.setColor(0xA0FFFFFF);
        sub.setTextSize(12 * d);
        sub.setTypeface(Fonts.regular(c));
        glow.setMaskFilter(new BlurMaskFilter(6 * d, BlurMaskFilter.Blur.NORMAL));
        base.setColor(0xFF14181E);
        haze.setMaskFilter(new BlurMaskFilter(7 * d, BlurMaskFilter.Blur.NORMAL));
        // film-grain mask for the outer haze
        int n = 128;
        Bitmap noise = Bitmap.createBitmap(n, n, Bitmap.Config.ALPHA_8);
        java.util.Random rnd = new java.util.Random(7);
        for (int y = 0; y < n; y++) {
            for (int x = 0; x < n; x++) {
                float v = (float) Math.pow(rnd.nextFloat(), 0.7);
                noise.setPixel(x, y, ((int) (v * 255)) << 24);
            }
        }
        grain.setShader(new BitmapShader(noise, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT));
        grain.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.DST_IN));
        rim.setStyle(Paint.Style.STROKE);
        inner.setStyle(Paint.Style.STROKE);
        innerSoft = new BlurMaskFilter(9 * d, BlurMaskFilter.Blur.NORMAL);
        innerHot = new BlurMaskFilter(2.5f * d, BlurMaskFilter.Blur.NORMAL);
    }

    void setZones(List<Zone> z) {
        zones = z;
        invalidate();
    }

    void setSelected(int i) {
        if (i == selected) return;
        prevSel = selected;
        selected = i;
        if (Skin.modern) glideThumb();
        if (fader != null) fader.cancel();
        fader = ValueAnimator.ofFloat(0f, 1f);
        fader.setDuration(Anim.ms(550));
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

    /** Set the selection without animation (first layout). */
    void setSelectedNow(int i) {
        selected = i;
        prevSel = -99;
        fade = 1f;
        putThumb();
        invalidate();
    }

    void setListener(Listener l) {
        listener = l;
    }

    private int count() {
        return zones == null ? 0 : zones.size() + 1;
    }

    // room around the cards so the glow isn't cut off
    private float padX() { return 20 * d; }
    // same insets as the favorites tray, so both rows line up
    static final float PAD_TOP_DP = 16, PAD_BOTTOM_DP = 16;
    private float padTop() { return PAD_TOP_DP * d; }
    private float padBottom() { return PAD_BOTTOM_DP * d; }

    private float cardW() {
        float gap = 8 * d;
        return (getWidth() - 2 * padX() - gap * (count() - 1)) / count();
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        refreshAnim();
    }

    /** Breathing edge only while UI animation is on; otherwise it stays still at half strength. */
    void refreshAnim() {
        if (pulser != null) pulser.cancel();
        pulser = null;
        if (!Anim.on) {
            pulse = 0.5f;
            invalidate();
            return;
        }
        pulser = ValueAnimator.ofFloat(0f, 1f);
        pulser.setDuration(2000);
        pulser.setRepeatMode(ValueAnimator.REVERSE);
        pulser.setRepeatCount(ValueAnimator.INFINITE);
        pulser.setInterpolator(new AccelerateDecelerateInterpolator());
        pulser.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
            @Override
            public void onAnimationUpdate(ValueAnimator a) {
                pulse = (float) a.getAnimatedValue();
                invalidate();
            }
        });
        pulser.start();
    }

    @Override
    protected void onDetachedFromWindow() {
        if (pulser != null) pulser.cancel();
        super.onDetachedFromWindow();
    }

    private static int argb(int rgb, float a) {
        return ((int) (a * 255) << 24) | (rgb & 0xFFFFFF);
    }

    @Override
    protected void onDraw(Canvas c) {
        if (count() == 0) return;
        if (Skin.carbon) {
            drawCarbon(c);
            return;
        }
        if (Skin.modern) {   // MODERN: the bar is glass (ModernGlass, under this view); the pill and the icons are plain drawing on top
            drawPillAndIcons(c);
            return;
        }
        float w = cardW(), gap = 8 * d, rad = 16 * d, lift = 2 * d;
        for (int i = 0; i < count(); i++) {
            int idx = i < zones.size() ? i : -1;
            int c1 = idx >= 0 ? zones.get(idx).color : zones.get(0).color;
            int c2 = idx >= 0 ? zones.get(idx).color : zones.get(zones.size() - 1).color;
            float x = padX() + i * (w + gap);
            r.set(x, padTop(), x + w, getHeight() - padBottom());
            float ca = i < cardAlpha.length ? cardAlpha[i] : 1f; // intro: cards appear one by one
            if (ca <= 0.004f) continue;
            int cardLayer = -1;
            if (ca < 0.999f) {
                big.set(r.left - 32 * d, r.top - 32 * d, r.right + 32 * d, r.bottom + 32 * d);
                cardLayer = c.saveLayerAlpha(big, (int) (255 * ca));
            }

            // resting look
                base.setColor(0xFF14181E);
                c.drawRoundRect(r, rad, rad, base);
                bg.setShader(new LinearGradient(r.left, r.top, r.right, r.bottom,
                        new int[]{argb(c1, .14f), 0xFF14181E}, new float[]{0f, .7f}, Shader.TileMode.CLAMP));
                c.drawRoundRect(r, rad, rad, bg);
                stroke.setStrokeWidth(d);
                stroke.setColor(0x10FFFFFF);
                c.drawRoundRect(r, rad, rad, stroke);
            // selected (neon) look, cross-faded in/out when the selection changes
            float amt = idx == selected ? fade : (idx == prevSel ? 1f - fade : 0f);
            if (amt > 0.004f) {
                big.set(r.left - 30 * d, r.top - 30 * d, r.right + 30 * d, r.bottom + 30 * d);
                int fadeLayer = c.saveLayerAlpha(big, (int) (255 * amt));
                // neon look: outer halo all around, dark inside, glow along the inner edge, bright thin rim
                LinearGradient grad = new LinearGradient(r.left, 0, r.right, 0,
                        0xFF000000 | c1, 0xFF000000 | c2, Shader.TileMode.CLAMP);
                // 1) wide, faint, grainy haze
                float hg = 4 * d;
                hr.set(r.left - hg - 12 * d, r.top - hg - 12 * d, r.right + hg + 12 * d, r.bottom + hg + 14 * d);
                int layer = c.saveLayer(hr, null);
                gr.set(r.left - hg, r.top - hg, r.right + hg, r.bottom + hg + 3 * d);
                haze.setShader(grad);
                haze.setAlpha((int) (255 * (0.18f + 0.27f * pulse)));
                c.drawRoundRect(gr, rad + hg, rad + hg, haze);
                c.drawRect(hr, grain);
                c.restoreToCount(layer);

                // 2) tight, bright halo right at the edge
                float grow = 1 * d + pulse * 1.5f * d;
                gr.set(r.left - grow, r.top - grow, r.right + grow, r.bottom + grow + 1 * d);
                glow.setShader(grad);
                glow.setAlpha((int) (255 * (0.32f + 0.43f * pulse)));
                c.drawRoundRect(gr, rad + grow, rad + grow, glow);

                base.setColor(0xFF080B11);
                c.drawRoundRect(r, rad, rad, base);
                bg.setShader(new LinearGradient(r.left, r.top, r.right, r.bottom,
                        argb(c1, .10f), argb(c2, .10f), Shader.TileMode.CLAMP));
                c.drawRoundRect(r, rad, rad, bg);

                c.save();
                clip.reset();
                clip.addRoundRect(r, rad, rad, Path.Direction.CW);
                c.clipPath(clip);
                inner.setShader(grad);
                inner.setAlpha((int) (255 * (0.32f + 0.35f * pulse)));
                inner.setStrokeWidth(14 * d);
                inner.setMaskFilter(innerSoft);
                c.drawRoundRect(r, rad, rad, inner);
                inner.setAlpha((int) (133 + 57 * pulse));
                inner.setStrokeWidth(5 * d);
                inner.setMaskFilter(innerHot);
                c.drawRoundRect(r, rad, rad, inner);
                c.restore();

                rim.setShader(grad);
                rim.setStrokeWidth(1.6f * d);
                c.drawRoundRect(r, rad, rad, rim);
                c.restoreToCount(fadeLayer);
            }

            // title (wraps to two lines if needed)
            String name = (idx >= 0 ? zones.get(idx).name : "Wszystkie").toUpperCase(java.util.Locale.ROOT);
            float tx = r.left + 11 * d, avail = r.width() - 22 * d;
            float ty = r.top + 21 * d;
            if (title.measureText(name) > avail && name.contains(" ")) {
                int cut = name.lastIndexOf(' ');
                c.drawText(name.substring(0, cut), tx, ty, title);
                c.drawText(name.substring(cut + 1), tx, ty + 16 * d, title);
            } else {
                c.drawText(name, tx, ty, title);
            }

            // dot + value
            float dy = r.bottom - 14 * d, dr = 5 * d, dx = tx + dr;
            // dot: top half = dash + doors, bottom half = feet (front of the car at the top)
            int feet = Zone.byCode(zones, Zone.FEET).color, dash = Zone.byCode(zones, Zone.DASH).color;
            int code = idx >= 0 ? zones.get(idx).code : 0;
            int topCol, botCol;
            String label;
            if (idx < 0) {
                topCol = dash;
                botCol = feet;
                // just the split dot; the % only when both zones share it
                boolean same = true;
                for (Zone q : zones) same &= q.brightness == zones.get(0).brightness;
                label = same ? zones.get(0).brightness + "%" : "";
            } else if (code == Zone.FEET) {
                topCol = -1;
                botCol = feet;
                label = zones.get(idx).brightness + "%";
            } else {
                topCol = dash;
                botCol = -1;
                label = zones.get(idx).brightness + "%";
            }
            dot.setColor(topCol < 0 ? 0xFF0A0C10 : 0xFF000000 | topCol);
            c.drawArc(dx - dr, dy - dr, dx + dr, dy + dr, 180, 180, true, dot);
            dot.setColor(botCol < 0 ? 0xFF0A0C10 : 0xFF000000 | botCol);
            c.drawArc(dx - dr, dy - dr, dx + dr, dy + dr, 0, 180, true, dot);
            stroke.setStrokeWidth(d);
            stroke.setColor(0x40FFFFFF);
            c.drawCircle(dx, dy, dr, stroke);
            c.drawText(label, dx + dr + 6 * d, dy + 4 * d, sub);
            if (cardLayer >= 0) c.restoreToCount(cardLayer);
        }
    }

    // ---- CARBON: one black climate-style panel in Bobas' chrome rim; blue lettering, a small orange indicator on the selected zone
    private final Paint cPanel = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint cLine = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint cText = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint cInd = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint cFrame = new Paint(Paint.FILTER_BITMAP_FLAG | Paint.ANTI_ALIAS_FLAG);
    private final RectF cr = new RectF();
    private final Path cp = new Path();

    private void drawCarbon(Canvas c) {
        // the whole panel appears as one piece (with the presets tray), not card by card
        float ca = cardAlpha[0];
        if (ca <= 0.004f) return;
        int layer = ca < 0.999f ? c.saveLayerAlpha(0, 0, getWidth(), getHeight(), (int) (255 * ca)) : -1;
        float fl = padX(), ft = padTop(), fr = getWidth() - padX(), fb = getHeight() - padBottom();
        float il = fl + 11.2f * d, it = ft + 5.8f * d, ir = fr - 11.2f * d, ib = fb - 6.2f * d;
        int n = count();
        float cw = (ir - il) / n, rad = 15 * d;
        cPanel.setShader(new LinearGradient(0, it, 0, ib, new int[]{0xFF1A1C1F, 0xFF0B0C0E, 0xFF060607}, new float[]{0f, .55f, 1f}, Shader.TileMode.CLAMP));
        cText.setTypeface(Fonts.semibold(getContext()));
        cText.setTextSize(13 * d);
        cText.setLetterSpacing(0.06f);
        cText.setTextAlign(Paint.Align.CENTER);
        cText.setColor(0xFF8FC1FF);
        cText.setShadowLayer(7 * d, 0, 0, 0x8C5AA0FF);
        for (int i = 0; i < n; i++) {
            int idx = i < zones.size() ? i : -1;
            float x0 = il + i * cw, x1 = x0 + cw;
            cr.set(x0, it, x1, ib);
            float rl = i == 0 ? rad : 0, rr = i == n - 1 ? rad : 0;
            cp.reset();
            cp.addRoundRect(cr, new float[]{rl, rl, rr, rr, rr, rr, rl, rl}, Path.Direction.CW);
            c.drawPath(cp, cPanel);
            c.save();
            c.clipPath(cp);
            cLine.setStyle(Paint.Style.FILL);
            cLine.setColor(0x12FFFFFF);
            c.drawRect(x0, it, x1, it + d, cLine);           // top highlight
            cLine.setColor(0x0AFFFFFF);
            c.drawRect(x0, it, x0 + d, ib, cLine);           // left highlight
            cLine.setColor(0xFF000000);
            c.drawRect(x1 - d, it, x1, ib, cLine);           // dark seam on the right
            c.restore();
            // label + indicator, centred as one block
            String name = (idx >= 0 ? zones.get(idx).name : "Wszystkie").toUpperCase(java.util.Locale.ROOT);
            Paint.FontMetrics fm = cText.getFontMetrics();
            float th = fm.descent - fm.ascent, block = th + 9 * d + 4 * d;
            float top = (it + ib) / 2f - block / 2f;
            c.drawText(name, (x0 + x1) / 2f, top - fm.ascent, cText);
            float amt = idx == selected ? fade : (idx == prevSel ? 1f - fade : 0f);
            float iy = top + th + 9 * d, ix = (x0 + x1) / 2f - 10 * d;
            cr.set(ix, iy, ix + 20 * d, iy + 4 * d);
            cInd.clearShadowLayer();
            cInd.setColor(0xFF2B2D30);
            c.drawRoundRect(cr, 2 * d, 2 * d, cInd);
            if (amt > 0.004f) {
                cInd.setColor(0xFFFF8A1F);
                cInd.setAlpha((int) (255 * amt));
                cInd.setShadowLayer(6 * d, 0, 0, ((int) (0xB3 * amt) << 24) | 0xFF8A1F);
                c.drawRoundRect(cr, 2 * d, 2 * d, cInd);
                cInd.clearShadowLayer();
            }
        }
        cr.set(fl, ft, fr, fb);
        c.drawBitmap(Skin.bitmap(getResources(), R.drawable.frame_cards), null, cr, cFrame);
        if (layer >= 0) c.restoreToCount(layer);
    }

    private float[] cardAlpha = {1f, 1f, 1f, 1f, 1f};

    void setCardAlpha(int i, float a) {
        if (i >= 0 && i < cardAlpha.length) cardAlpha[i] = a;
        invalidate();
    }

    int cardCount() {
        return count();
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        if (Skin.modern) return modernTouch(e);
        if (e.getAction() == MotionEvent.ACTION_DOWN) return true;
        if (e.getAction() != MotionEvent.ACTION_UP || count() == 0) return false;
        float w = cardW(), gap = 8 * d;
        int i = (int) ((e.getX() - padX()) / (w + gap));
        if (i < 0 || i >= count()) return true;
        if (listener != null) listener.onSelect(i < zones.size() ? i : -1);
        return true;
    }

    // ================================================================ MODERN (liquid glass)
    // One piece of glass holds the zones (a segmented control); one glass thumb slides under the chosen zone like liquid:
    // the leading edge runs ahead, the trailing edge catches up. Drag it: it follows the finger, its width eases between
    // the zones, and on release it glides into the nearest one. The labels are drawn into the glass (ModernGlass) so its lens magnifies them.

    private static final float M_PAD = 5;     // the bar's padding (dp)
    private float thL = -1, thR = -1, thP = 0;
    private boolean thAnim, thDrag;
    private ValueAnimator thVa;
    private boolean relNext, rel;   // glide after a drag: one smooth slide, the lens just sinks on the way
    private float thSq;            // slight squeeze while it slides (dp)

    private float mPad() {
        return M_PAD * d;
    }

    private float mCardW() {
        return (getWidth() - 2 * mPad()) / Math.max(1, count());
    }

    /** Index of the card on screen for a zone index (-1 = "Wszystkie", the last card). */
    private int cardOf(int zoneIdx) {
        return zoneIdx < 0 ? count() - 1 : zoneIdx;
    }

    private int zoneOf(int card) {
        return card < zones.size() ? card : -1;
    }

    private void putThumb() {
        if (count() == 0 || getWidth() == 0) return;
        if (thVa != null) thVa.cancel();
        thAnim = false;
        int ci = cardOf(selected);
        thL = mPad() + ci * mCardW();
        thR = thL + mCardW();
    }

    @Override
    protected void onSizeChanged(int w, int h, int ow, int oh) {
        super.onSizeChanged(w, h, ow, oh);
        putThumb();
    }

    /** strong ease in + ease out (quart) for the pill's slide */
    private static float ezq(float x) {
        return x <= 0 ? 0 : x >= 1 ? 1 : x < .5f ? 8 * x * x * x * x : 1 - (float) Math.pow(-2 * x + 2, 4) / 2;
    }

    private static float ez(float x) {
        return x <= 0 ? 0 : x >= 1 ? 1 : (float) (-(Math.cos(Math.PI * x) - 1) / 2);
    }

    /** One continuous gesture: both edges on the same soft ease-in-out, the front edge just slightly ahead (gentle stretch), no overshoot. */
    private void glideThumb() {
        if (count() == 0 || getWidth() == 0) return;
        if (thL < 0 || !Anim.on) {
            putThumb();
            return;
        }
        int ci = cardOf(selected);
        final float L1 = thL, R1 = thR, L2 = mPad() + ci * mCardW(), R2 = L2 + mCardW();
        final float c1 = (L1 + R1) / 2, c2 = (L2 + R2) / 2, w1 = R1 - L1, w2 = R2 - L2, dist = Math.abs(c2 - c1) / d;
        if (thVa != null) thVa.cancel();
        thAnim = true;
        thP = 0;
        rel = relNext;
        thVa = ValueAnimator.ofFloat(0f, 1f);
        thVa.setDuration(Math.round(Math.min(420, 260 + dist * .3f)));   // plain pill: a quick, simple slide
        thVa.setInterpolator(new android.view.animation.LinearInterpolator());
        // the pill turns to glass, slides (stretched along the move, squeezed in height by its speed), turns flat again at its new place
        thVa.addUpdateListener(a -> {
            float t = (float) a.getAnimatedValue(), e = ezq(t), v = (float) Math.sin(Math.PI * e);
            float c = c1 + (c2 - c1) * e, w = w1 + (w2 - w1) * e;
            float st = Math.min(12, dist * .07f) * v * d;
            thSq = Math.min(3, dist * .02f) * v;
            thL = c - w / 2 - st;
            thR = c + w / 2 + st;
            thP = t;
            if (t >= 1) {
                thL = L2;
                thR = R2;
                thSq = 0;
                thAnim = false;
            }
            invalidate();   // the pill is drawn here now (not in the glass)
        });
        thVa.start();
    }

    private final Paint pillF = new Paint(Paint.ANTI_ALIAS_FLAG), pillS = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF pillR = new RectF();

    /** MODERN selection: a plain, clearly visible pill (no glass), then the icons - the one under the pill full white, the others dimmed. */
    private void drawPillAndIcons(Canvas c) {
        int n = count();
        float pa = thumbAlpha();
        float[] th = thumbRect();
        if (th != null && pa > .001f) {
            pillF.setStyle(Paint.Style.FILL);
            pillF.setColor(0x2BFFFFFF);   // white 17 %
            pillF.setAlpha(Math.round(0x2B * pa));
            pillS.setStyle(Paint.Style.STROKE);
            pillS.setStrokeWidth(d);
            pillS.setColor(0x47FFFFFF);   // white 28 %
            pillS.setAlpha(Math.round(0x47 * pa));
            pillR.set(th[0], th[1], th[2], th[3]);
            float r = (th[3] - th[1]) / 2;
            c.drawRoundRect(pillR, r, r, pillF);
            pillR.inset(d / 2, d / 2);
            c.drawRoundRect(pillR, r - d / 2, r - d / 2, pillS);
        }
        float[] la = new float[n + 1];
        float cw = mCardW();
        for (int i = 0; i < n; i++) {
            float x0 = mPad() + i * cw, cov = 0;
            if (th != null && pa > .001f) cov = Math.max(0, Math.min(x0 + cw, th[2]) - Math.max(x0, th[0])) / cw;
            la[i] = cardAlpha[i] * (.5f + .5f * Math.min(1, cov * 1.15f));
        }
        la[n] = pa;
        pillDp = null;
        if (th != null && pa > .001f) {
            pillDpPath.reset();
            float rr = (th[3] - th[1]) / 2 / d;
            pillDpPath.addRoundRect(new RectF(th[0] / d, th[1] / d, th[2] / d, th[3] / d), rr, rr, android.graphics.Path.Direction.CW);
            pillDp = pillDpPath;
        }
        c.save();
        c.scale(d, d);
        drawLabels(c, la, 1f);
        pillDp = null;
        c.restore();
        // the colour comes in exactly where the pill covers the wheel / seat (and leaves as it slides off); the car stays white
        if (th != null && pa > .001f) {
            c.save();
            pillPath.reset();
            float r = (th[3] - th[1]) / 2;
            pillR.set(th[0], th[1], th[2], th[3]);
            pillPath.addRoundRect(pillR, r, r, android.graphics.Path.Direction.CW);
            c.clipPath(pillPath);
            c.scale(d, d);
            float W = getWidth() / d, H = getHeight() / d, cwd = (W - 2 * M_PAD) / n;
            for (int i = 0; i < n; i++) {
                int zi = zoneOf(i);
                if (zi < 0) continue;
                Zone z = zones.get(zi);
                float cx = M_PAD + i * cwd + cwd / 2f, cy = H / 2f - 7;
                int col = 0xFF000000 | z.color;
                if (z.code == Zone.DASH) maskIcon(c, R.drawable.zone_wheel, cx, cy, col, cardAlpha[i] * pa, 25);
                else if (z.code == Zone.FEET) maskIcon(c, R.drawable.zone_seat, cx, cy, col, cardAlpha[i] * pa, 28);
            }
            c.restore();
        }
    }

    private final android.graphics.Path pillPath = new android.graphics.Path(), pillDpPath = new android.graphics.Path();
    private android.graphics.Path pillDp;   // the pill (dp), while drawPillAndIcons draws the white icons

    /** save() + clip away the pill (callers restore()). */
    private void clipOutPill(Canvas c) {
        c.save();
        if (pillDp == null) return;
        if (android.os.Build.VERSION.SDK_INT >= 26) c.clipOutPath(pillDp);
        else c.clipPath(pillDp, android.graphics.Region.Op.DIFFERENCE);
    }

    /** The thumb in this view's pixels (left, top, right, bottom), or null outside MODERN. */
    float[] thumbRect() {
        if (!Skin.modern || count() == 0 || thL < 0) return null;
        return new float[]{thL, mPad() + thSq * d, thR, getHeight() - mPad() - thSq * d};
    }

    /** The thumb comes in with the cards after the film. */
    float thumbAlpha() {
        int ci = cardOf(selected);
        return ci >= 0 && ci < cardAlpha.length ? cardAlpha[ci] : 1f;
    }

    boolean thumbAnim() {
        return thAnim;
    }

    boolean thumbDrag() {
        return thDrag;
    }

    float thumbP() {
        return thP;
    }

    /** How far the lens is lifted during a glide: up fast, up while it travels, then it settles (as iOS). */
    float thumbLift() {
        float p = Math.max(0, Math.min(1, thP));
        if (p > .45f) return 1 - (float) (-(Math.cos(Math.PI * (p - .45f) / .55f) - 1) / 2);   // glass -> flat: a long soft fade over the second half
        return rel ? 1 : sst(Math.min(1, p / .12f));
    }

    private static float sst(float x) {
        return x * x * (3 - 2 * x);
    }

    float cardAlphaAt(int i) {
        return i >= 0 && i < cardAlpha.length ? cardAlpha[i] : 1f;
    }

    private String name(int ci) {
        int idx = zoneOf(ci);
        return idx >= 0 ? zones.get(idx).name : "Wszystkie";
    }

    private String pctOf(int ci) {
        int idx = zoneOf(ci);
        if (idx >= 0) return zones.get(idx).brightness + "%";
        for (Zone q : zones) if (q.brightness != zones.get(0).brightness) return "";
        return zones.get(0).brightness + "%";   // 'Wszystkie': just the split dot, plus % when both zones share it
    }

    /** Everything the labels show: when it is unchanged the label texture is kept (no redraw, no upload). */
    String labelSignature() {
        StringBuilder sb = new StringBuilder();
        sb.append(selected).append('|').append(getWidth()).append('|');
        for (int i = 0; i < count(); i++) sb.append(name(i)).append(pctOf(i)).append(',');
        for (Zone z : zones) sb.append(z.color).append(',');
        return sb.toString();
    }

    private final Paint mName = new Paint(Paint.ANTI_ALIAS_FLAG), mSmall = new Paint(Paint.ANTI_ALIAS_FLAG), mDiv = new Paint(), mDot = new Paint(Paint.ANTI_ALIAS_FLAG), mRing = new Paint(Paint.ANTI_ALIAS_FLAG);

    /**
     * The zone labels as the preview draws them into its glass (dp units, origin = the bar's top-left):
     * name (Inter 500 16), dot + percent (Inter 400 13), hairline dividers (hidden next to the selected zone).
     * la = per card opacity, then the thumb's.
     */
    void drawLabels(Canvas c, float[] la, float barA) {
        drawLabels(c, la, barA, false);
    }

    /**
     * App Store tab bar layout: icon on top, small label under it, no dividers. This layer is all white;
     * tinted = the same in zone colours, which the selection pill / lifted lens reveal (in the shader, progressively).
     */
    void drawLabels(Canvas c, float[] la, float barA, boolean tinted) {
        tinted = false;   // icons stay white always (no zone colours in the bar)
        int n = count();
        if (n == 0) return;
        float W = getWidth() / d, H = getHeight() / d, cw = (W - 2 * M_PAD) / n;
        mName.setTypeface(Fonts.inter(getContext(), 600, 11));
        mName.setTextSize(10.5f);
        mName.setLetterSpacing(.1f / 10.5f);
        mName.setTextAlign(Paint.Align.CENTER);
        int feet = 0xFF000000 | Zone.byCode(zones, Zone.FEET).color, dash = 0xFF000000 | Zone.byCode(zones, Zone.DASH).color;
        int white = 0xEBFFFFFF;
        for (int i = 0; i < n; i++) {
            float x = M_PAD + i * cw, top = M_PAD, bot = H - M_PAD;
            float a = i < la.length ? la[i] : 1f;
            if (a <= .002f) continue;
            int zi = zoneOf(i), code = zi < 0 ? -1 : zones.get(zi).code;
            float cx = x + cw / 2f, cy = (top + bot) / 2f - 7;
            String name;
            if (code == Zone.DASH) {
                clipOutPill(c);
                maskIcon(c, R.drawable.zone_wheel, cx, cy, white, a, 25);   // white, never under the pill (there the coloured copy shows alone)
                c.restore();
                name = zones.get(zi).name;
            } else if (code == Zone.FEET) {
                clipOutPill(c);
                maskIcon(c, R.drawable.zone_seat, cx, cy, white, a, 28);
                c.restore();
                name = zones.get(zi).name;
            } else {   // both: the whole car (traced from Bobas' photo, facing like the seat); tinted = dash colour on top, feet below
                name = "Wszystkie";
                float w = 51, h = 17, cyc = cy + 3;
                maskIcon(c, R.drawable.zone_car, cx, cyc, tinted ? dash : white, a, w, h);
                if (tinted) {
                    c.save();
                    c.clipRect(cx - w / 2, cyc - h / 2 + h * .52f, cx + w / 2, cyc + h / 2);
                    maskIcon(c, R.drawable.zone_car, cx, cyc, feet, a, w, h);
                    c.restore();
                }
            }
            mName.setShader(null);
            mName.setColor(white);   // labels always white: only the icons take the colour
            mName.setAlpha(Math.round(Color.alpha(mName.getColor()) * a));
            c.drawText(name, cx, cy + 28, mName);
        }
        mName.setShader(null);
        mName.setTextAlign(Paint.Align.LEFT);
    }

    private final Paint iFill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint seatP = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final android.util.SparseArray<android.graphics.Bitmap> masks = new android.util.SparseArray<>();

    /** Bobas' drawings (Auris wheel, Auris seat) as alpha masks, tinted. */
    private void maskIcon(Canvas c, int res, float x, float y, int col, float a, float size) {
        maskIcon(c, res, x, y, col, a, size, size);
    }

    private void maskIcon(Canvas c, int res, float x, float y, int col, float a, float size, float hgt) {
        android.graphics.Bitmap m = masks.get(res);
        if (m == null) {
            m = Skin.bitmap(getResources(), res);
            if (m == null) return;
            masks.put(res, m);
        }
        seatP.setColorFilter(new android.graphics.PorterDuffColorFilter(col | 0xFF000000, android.graphics.PorterDuff.Mode.SRC_IN));
        seatP.setAlpha(Math.round(Color.alpha(col) * a));
        c.drawBitmap(m, null, new android.graphics.RectF(x - size / 2, y - hgt / 2, x + size / 2, y + hgt / 2), seatP);
    }

    private float downX;
    private boolean moved;
    private long eatUntil;

    private boolean modernTouch(MotionEvent e) {
        int n = count();
        if (n == 0) return false;
        float cw = mCardW();
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                downX = e.getX();
                moved = false;
                relNext = false;
                return true;
            case MotionEvent.ACTION_MOVE: {
                if (!moved && Math.abs(e.getX() - downX) / d < 6) return true;
                if (!moved) {
                    moved = true;
                    if (thVa != null) thVa.cancel();
                    thAnim = false;
                    thDrag = true;
                    getParent().requestDisallowInterceptTouchEvent(true);
                }
                float x = e.getX(), w = cw;   // equal cards: the width stays the zone width
                float lo = mPad(), hi = mPad() + n * cw;
                float l = Math.max(lo, Math.min(hi - w, x - w / 2));
                thL = l;
                thR = l + w;
                invalidate();
                return true;
            }
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL: {
                boolean was = moved;
                moved = false;
                thDrag = false;
                if (was) {
                    relNext = true;
                    float mid = (thL + thR) / 2;
                    int best = 0;
                    float bd = 1e9f;
                    for (int i = 0; i < n; i++) {
                        float cx = mPad() + i * cw + cw / 2, dd = Math.abs(cx - mid);
                        if (dd < bd) {
                            bd = dd;
                            best = i;
                        }
                    }
                    int idx = zoneOf(best);
                    if (idx != selected && listener != null) listener.onSelect(idx);
                    else glideThumb();
                    return true;
                }
                if (e.getActionMasked() == MotionEvent.ACTION_CANCEL) return true;
                int i = (int) ((e.getX() - mPad()) / cw);
                if (i < 0 || i >= n) return true;
                if (listener != null) listener.onSelect(zoneOf(i));
                return true;
            }
        }
        return false;
    }
}
