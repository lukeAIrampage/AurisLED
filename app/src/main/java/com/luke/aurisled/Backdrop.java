package com.luke.aurisled;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.Rect;
import android.graphics.Shader;
import android.view.View;
import android.view.animation.PathInterpolator;

/**
 * Cabin background: plain dark (REGULAR) or a picture (CARBON, ORZECH), with a faint glow
 * of the zone colors on top, like light spilling into the car.
 */
final class Backdrop extends View {
    static final int REGULAR = 0, CARBON = 1, WALNUT = 2, LEATHER = 3, AURIS = 4, IMPERIAL = 5, COUNT = 6;
    static final String[] NAMES = {"MODERN", "CARBON", "ORZECH", "SKÓRA", "AURIS", "TIE ADVANCED"};
    /** Skins offered in the menu (CARBON, ORZECH and SKÓRA are kept in the code, hidden). */
    static final int[] MENU = {REGULAR, AURIS, IMPERIAL};
    // AURIS draws its own panel on top; under it (during the intro) the cabin stays plain dark
    private static final int[] RES = {0, R.drawable.bg_carbon, R.drawable.bg_walnut, R.drawable.bg_leather, 0, 0};
    private static final int[] TILE = {R.drawable.modern_thumb, R.drawable.bg_carbon, R.drawable.bg_walnut, R.drawable.bg_leather, R.drawable.auris_thumb, R.drawable.imp_thumb};
    private static final java.util.HashMap<Integer, Bitmap> CACHE = new java.util.HashMap<>();

    /** Carbon look (chrome frames, black panels, round car screen): CARBON and SKÓRA. */
    static boolean carbonLook(int m) {
        return m == CARBON || m == LEATHER;
    }

    private int a = 0xFFFFFF, b = 0xFFFFFF;
    private int mode = REGULAR, prev = -1;
    private float mix = 1f; // 0 = previous background, 1 = current
    private boolean glow = true;
    private ValueAnimator anim;
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint img = new Paint(Paint.FILTER_BITMAP_FLAG | Paint.ANTI_ALIAS_FLAG);
    private final Rect src = new Rect(), dst = new Rect();
    private static final android.graphics.PorterDuffXfermode SCREEN = new android.graphics.PorterDuffXfermode(android.graphics.PorterDuff.Mode.SCREEN);

    Backdrop(Context c) {
        super(c);
    }

    void setColors(int first, int last) {
        a = first;
        b = last;
        invalidate();
    }

    /** Small preview tiles in the settings menu: background only, no colored glow. */
    void setGlow(boolean on) {
        glow = on;
        invalidate();
    }

    int mode() {
        return mode;
    }

    void setMode(int m, boolean animate) {
        if (m < 0 || m >= COUNT) m = REGULAR;
        if (m == mode) return;
        if (anim != null) anim.cancel();
        prev = mode;
        mode = m;
        if (!animate) {
            mix = 1f;
            prev = -1;
            invalidate();
            return;
        }
        mix = 0f;
        anim = ValueAnimator.ofFloat(0f, 1f);
        anim.setDuration(Anim.ms(650));
        anim.setInterpolator(new PathInterpolator(0.4f, 0f, 0.2f, 1f));
        anim.addUpdateListener(v -> {
            mix = (float) v.getAnimatedValue();
            if (mix >= 1f) prev = -1;
            invalidate();
        });
        anim.start();
    }

    /** Decode the skin-menu tiles ahead of time (called shortly after start), so the menu opens with them ready. */
    static void preloadTiles(android.content.res.Resources r) {
        for (int m : MENU) {
            int id = TILE[m];
            if (id == 0 || CACHE.containsKey(id)) continue;
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inScaled = false;
            CACHE.put(id, BitmapFactory.decodeResource(r, id, o));
        }
    }

    private Bitmap bitmap(int m) {
        int id = glow ? RES[m] : TILE[m];
        if (id == 0) return null;
        Bitmap bm = CACHE.get(id);
        if (bm == null) {
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inScaled = false;
            bm = BitmapFactory.decodeResource(getResources(), id, o);
            CACHE.put(id, bm);
        }
        return bm;
    }

    /** Picture scaled to cover the view, pinned to the bottom (the radio's top bar hides the top strip of a 1280×720 file), or the plain dark cabin. */
    private void drawBase(Canvas c, int m, int alpha) {
        int w = getWidth(), h = getHeight();
        Bitmap bm = bitmap(m);
        if (bm == null) {
            p.setShader(null);
            p.setColor(0xFF0A0C10);
            p.setAlpha(alpha);
            c.drawRect(0, 0, w, h, p);
            return;
        }
        float s = Math.max(w / (float) bm.getWidth(), h / (float) bm.getHeight());
        int sw = Math.round(w / s), sh = Math.round(h / s);
        int sx = (bm.getWidth() - sw) / 2, sy = bm.getHeight() - sh;
        src.set(sx, sy, sx + sw, sy + sh);
        dst.set(0, 0, w, h);
        img.setAlpha(alpha);
        c.drawBitmap(bm, src, dst, img);
    }

    @Override
    protected void onDraw(Canvas c) {
        int w = getWidth(), h = getHeight();
        if (w == 0 || h == 0) return;
        c.drawColor(0xFF000000);
        if (prev >= 0 && mix < 1f) drawBase(c, prev, 255);
        drawBase(c, mode, Math.round(255 * mix));
        if (!glow) return;
        p.setAlpha(255);
        // on a picture the glow adds light (screen) instead of tinting it, so a warm leather doesn't turn grey under cyan light
        boolean pic = bitmap(mode) != null;
        p.setXfermode(pic ? SCREEN : null);
        p.setAlpha(pic ? 140 : 255); // softer on a texture: the material keeps its own colour
        p.setShader(new RadialGradient(w * .2f, h * .58f, h * .62f, 0x21000000 | a, a & 0xFFFFFF, Shader.TileMode.CLAMP));
        c.drawRect(0, 0, w, h, p);
        p.setShader(new RadialGradient(w * .2f, h * .3f, h * .5f, 0x1F000000 | b, b & 0xFFFFFF, Shader.TileMode.CLAMP));
        c.drawRect(0, 0, w, h, p);
        p.setShader(null);
        p.setXfermode(null);
    }
}
