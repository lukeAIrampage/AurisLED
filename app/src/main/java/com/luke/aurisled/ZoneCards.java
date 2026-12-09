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
        if (e.getAction() == MotionEvent.ACTION_DOWN) return true;
        if (e.getAction() != MotionEvent.ACTION_UP || count() == 0) return false;
        float w = cardW(), gap = 8 * d;
        int i = (int) ((e.getX() - padX()) / (w + gap));
        if (i < 0 || i >= count()) return true;
        if (listener != null) listener.onSelect(i < zones.size() ? i : -1);
        return true;
    }
}
