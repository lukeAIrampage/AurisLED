package com.luke.aurisled;

import android.content.Context;
import android.animation.ValueAnimator;
import android.graphics.Bitmap;
import android.graphics.BitmapShader;
import android.graphics.BlurMaskFilter;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffXfermode;
import android.graphics.Canvas;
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
        if (Skin.modern) {   // MODERN: the glass (bar, thumb, labels) is drawn by ModernGlass under this view
            if (!Skin.glassOk) {
                c.save();
                c.scale(d, d);
                float[] la = new float[count() + 1];
                for (int i = 0; i < count(); i++) la[i] = cardAlpha[i];
                la[count()] = thumbAlpha();
                drawLabels(c, la, 1f);
                c.restore();
            }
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
        final boolean right = L2 > L1;
        if (thVa != null) thVa.cancel();
        thAnim = true;
        thP = 0;
        thVa = ValueAnimator.ofFloat(0f, 1f);
        thVa.setDuration(540);
        thVa.setInterpolator(new android.view.animation.LinearInterpolator());
        thVa.addUpdateListener(a -> {
            float t = (float) a.getAnimatedValue(), lead = ez(t / .88f), trail = ez((t - .12f) / .88f);
            if (right) {
                thR = R1 + (R2 - R1) * lead;
                thL = L1 + (L2 - L1) * trail;
            } else {
                thL = L1 + (L2 - L1) * lead;
                thR = R1 + (R2 - R1) * trail;
            }
            thP = t;
            if (t >= 1) {
                thL = L2;
                thR = R2;
                thAnim = false;
            }
        });
        thVa.start();
    }

    /** The thumb in this view's pixels (left, top, right, bottom), or null outside MODERN. */
    float[] thumbRect() {
        if (!Skin.modern || count() == 0 || thL < 0) return null;
        return new float[]{thL, mPad(), thR, getHeight() - mPad()};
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
        int n = count();
        if (n == 0) return;
        float W = getWidth() / d, H = getHeight() / d, cw = (W - 2 * M_PAD) / n;
        int onI = cardOf(selected);
        mName.setTypeface(Fonts.inter(getContext(), 500, 13));
        mName.setTextSize(12.5f);
        mName.setLetterSpacing(-.004f);
        mSmall.setTypeface(Fonts.inter(getContext(), 400, 13));
        mSmall.setTextSize(13);
        mSmall.setLetterSpacing(-.006f);
        mRing.setStyle(Paint.Style.STROKE);
        mRing.setStrokeWidth(1);
        mRing.setColor(0x40FFFFFF);
        float thumbA = Math.min(1f, la[n] / Math.max(.001f, barA));
        int feet = Zone.byCode(zones, Zone.FEET).color, dash = Zone.byCode(zones, Zone.DASH).color;
        Paint.FontMetrics fn = mName.getFontMetrics(), fs = mSmall.getFontMetrics();
        for (int i = 0; i < n; i++) {
            float x = M_PAD + i * cw, top = M_PAD, bot = H - M_PAD;
            float ca = i < la.length ? la[i] : 1f;
            if (ca <= .002f) continue;
            if (i != 0 && i != onI && i - 1 != onI) {   // dividers
                mDiv.setColor(0x1AFFFFFF);
                mDiv.setAlpha(Math.round(0x1A * ca));
                c.drawRect(x - .5f, top + 16, x + .5f, bot - 16, mDiv);
            }
            boolean on = i == onI;
            int zi = zoneOf(i), code = zi < 0 ? -1 : zones.get(zi).code;
            float cx = x + cw / 2f;
            zoneIcon(c, cx, top + 20, ca * (on ? 1f : .78f), code == Zone.DASH ? 0 : code == Zone.FEET ? 1 : 2, dash, feet);
            // the name under the icon (iOS-style tab); the selected one rises with its thumb
            mName.setTextAlign(Paint.Align.CENTER);
            mName.setColor(0xFFFFFFFF);
            mName.setAlpha(Math.round((on ? .95f : .6f) * 255 * ca * (on ? .65f + .35f * thumbA : 1f)));
            c.drawText(name(i), cx, bot - 9, mName);
        }
    }

    private final Paint iStroke = new Paint(Paint.ANTI_ALIAS_FLAG), iFill = new Paint(Paint.ANTI_ALIAS_FLAG), iGlow = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final android.graphics.Path iPath = new android.graphics.Path();

    /** Bobas' Auris seat icon (no heating arrows), centre-line points in his 1328x1138 drawing + corner radius; light strip under it. */
    private static final float SEAT_K = .03835f, SEAT_CX = 695, SEAT_CY = 540, SEAT_W = 38;
    private static final float[][] SEAT = {{340, 556, 88}, {839, 574, 35}, {970, 197, 20}, {1050, 207, 15}, {921, 805, 30}, {501, 805, 25}};
    private static final float[] SEAT_STRIP = {487, 936, 882};

    /**
     * Zone icons (drawn into the glass, so the lens refracts them): Deska = steering wheel (dash colour),
     * Nogi = the Auris seat with its light strip (feet colour), Wszystkie = split ring (top = dash, bottom = feet).
     */
    private void zoneIcon(Canvas c, float x, float y, float a, int kind, int dashCol, int feetCol) {
        iStroke.setStyle(Paint.Style.STROKE);
        iStroke.setStrokeCap(Paint.Cap.ROUND);
        iStroke.setStrokeJoin(Paint.Join.ROUND);
        if (kind == 0) {   // steering wheel
            iPath.reset();
            iPath.addCircle(x, y, 11, android.graphics.Path.Direction.CW);
            glow(c, iPath, dashCol, 2.2f, a);
            iPath.reset();
            iPath.moveTo(x - 10.6f, y + 1.2f);
            iPath.cubicTo(x - 6, y - .4f, x - 4.5f, y + .2f, x - 3.6f, y + 1.6f);
            iPath.moveTo(x + 10.6f, y + 1.2f);
            iPath.cubicTo(x + 6, y - .4f, x + 4.5f, y + .2f, x + 3.6f, y + 1.6f);
            iPath.moveTo(x - 1.6f, y + 4.4f);
            iPath.lineTo(x - 1.8f, y + 10.8f);
            iPath.moveTo(x + 1.6f, y + 4.4f);
            iPath.lineTo(x + 1.8f, y + 10.8f);
            glow(c, iPath, dashCol, 2.4f, a);
            iFill.setMaskFilter(null);
            iFill.setColor(0xFF000000 | dashCol);
            iFill.setAlpha(Math.round(255 * a));
            c.drawCircle(x, y + 1.6f, 3.4f, iFill);
        } else if (kind == 1) {   // the Auris seat + its light strip
            iPath.reset();
            int n = SEAT.length;
            for (int i = 0; i < n; i++) {
                float[] A = SEAT[(i + n - 1) % n], Q = SEAT[i], B = SEAT[(i + 1) % n];
                float qx = mx(x, Q[0]), qy = my(y, Q[1]), r = Q[2] * SEAT_K;
                float[] p1 = toward(qx, qy, mx(x, A[0]), my(y, A[1]), r), p2 = toward(qx, qy, mx(x, B[0]), my(y, B[1]), r);
                if (i == 0) iPath.moveTo(p1[0], p1[1]);
                else iPath.lineTo(p1[0], p1[1]);
                iPath.quadTo(qx, qy, p2[0], p2[1]);
            }
            iPath.close();
            iStroke.setMaskFilter(null);
            iStroke.setStrokeWidth(SEAT_W * SEAT_K);
            iStroke.setColor(0xFFFFFFFF);
            iStroke.setAlpha(Math.round(.92f * 255 * a));
            c.drawPath(iPath, iStroke);
            iPath.reset();
            iPath.moveTo(mx(x, SEAT_STRIP[0]), my(y, SEAT_STRIP[2]));
            iPath.lineTo(mx(x, SEAT_STRIP[1]), my(y, SEAT_STRIP[2]));
            glow(c, iPath, feetCol, SEAT_W * SEAT_K, a);
        } else {   // both: split ring
            android.graphics.RectF o = new android.graphics.RectF(x - 10.5f, y - 10.5f, x + 10.5f, y + 10.5f);
            iPath.reset();
            iPath.addArc(o, 189, 162);
            glow(c, iPath, dashCol, 2.2f, a);
            iPath.reset();
            iPath.addArc(o, 9, 162);
            glow(c, iPath, feetCol, 2.2f, a);
            iFill.setMaskFilter(null);
            iFill.setColor(0xFFFFFFFF);
            iFill.setAlpha(Math.round(.85f * 255 * a));
            c.drawCircle(x, y, 3, iFill);
        }
    }

    private static float mx(float x, float px) {
        return x + (px - SEAT_CX) * SEAT_K;
    }

    private static float my(float y, float py) {
        return y + (py - SEAT_CY) * SEAT_K;
    }

    private static float[] toward(float qx, float qy, float tx, float ty, float r) {
        float dx = tx - qx, dy = ty - qy, l = (float) Math.hypot(dx, dy);
        if (l < 1e-4f) return new float[]{qx, qy};
        float rr = Math.min(r, l / 2);
        return new float[]{qx + dx / l * rr, qy + dy / l * rr};
    }

    /** A coloured line with a soft glow of its own colour (as canvas shadowBlur 5 in the preview). */
    private void glow(Canvas c, android.graphics.Path p, int col, float w, float a) {
        iGlow.setStyle(Paint.Style.STROKE);
        iGlow.setStrokeCap(Paint.Cap.ROUND);
        iGlow.setStrokeJoin(Paint.Join.ROUND);
        iGlow.setStrokeWidth(w);
        iGlow.setMaskFilter(new android.graphics.BlurMaskFilter(5.6f, android.graphics.BlurMaskFilter.Blur.NORMAL));
        iGlow.setColor(0xFF000000 | col);
        iGlow.setAlpha(Math.round(255 * a));
        c.drawPath(p, iGlow);
        iStroke.setMaskFilter(null);
        iStroke.setStrokeWidth(w);
        iStroke.setColor(0xFF000000 | col);
        iStroke.setAlpha(Math.round(255 * a));
        c.drawPath(p, iStroke);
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
                return true;
            }
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL: {
                boolean was = moved;
                moved = false;
                thDrag = false;
                if (was) {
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
