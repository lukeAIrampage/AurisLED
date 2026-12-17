package com.luke.aurisled;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffXfermode;
import android.graphics.RadialGradient;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.MotionEvent;
import android.view.View;

import java.util.List;

/**
 * AURIS skin, 2018 Toyota look: Bobas' photoreal leather panel (one base plate) with a live LCD on top.
 * Everything sits in a 1280x720 design space scaled to the view. Same layout and behaviour as the preview:
 * - keys sink in as one hard piece (pressed sprite faded in), diodes are drawn lit on top
 * - the LCD (colour bars, pointer, 7-segment digits, brightness bars, slider lights) is one Toyota blue with a
 *   deep blue glow and a fine pixel grid, rendered into a cached bitmap only when a value changes
 * - colour strip = hue, rocker switches = +/-1 hue / white (hold keeps stepping), brightness strip + arrows,
 *   DASH / FEET / ALL, presets (tap = apply, hold = store), rotation key = colour cycling, gear = settings,
 *   hold the Toyota logo 2 s = the easter egg
 */
final class AurisPanel extends View {

    interface Host {
        int selected();                 // -1 = all
        int zoneColor();                // colour of the shown zone
        int zoneBrightness();
        List<Favorite> favorites();
        void onSelect(int index);
        void onColor(int rgb, boolean done);
        void onBrightness(int percent, boolean done);
        void onPresetTap(int slot);
        void onPresetHold(int slot);
        void onGear();
        void onEgg();
    }

    // key faces: x0, x1 (y 570..661); 7 = the rotation key (1119..1233, 569..657)
    private static final int[][] KEY = {{51, 175}, {178, 301}, {304, 428}, {446, 569}, {572, 695}, {698, 821}, {823, 948}, {1119, 1233}};
    private static final int[] ZONE = {0, 1, -1};
    private static final float[] DIO_X = {76, 202, 328, 470, 596, 722, 848, 1138};
    private static final float[][] CAR = {{223, 282}, {304, 282}, {223, 328}, {304, 328}};
    private static final String[] SEG = {"abcdef", "bc", "abged", "abgcd", "fgbc", "afgcd", "afgedc", "abc", "abcdefg", "abcdfg"};
    private static final int BLUE = 0xFF5CB9F7, GREEN = 0x46FF3C, AMBER = 0xFFA01C;
    private static final float H0 = 572f, HP = (360f - 30 * 7) / 29f + 7f;   // colour bars: same 7 px bar / gap as the brightness bars

    private final Host host;
    private final Handler h = new Handler(Looper.getMainLooper());
    private final Paint img = new Paint(Paint.FILTER_BITMAP_FLAG | Paint.ANTI_ALIAS_FLAG);
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF r = new RectF();
    private final Rect sr = new Rect();
    private final float dens;
    private final Bitmap base, keysPr, dashBar;

    private float s = 1f, ox = 0f, oy = 0f;

    // state
    private float hue = 0f, sat = 1f;
    private int br = 100;
    private boolean cycling;
    private long cycT;

    // animation
    private final float[] kp = new float[8];          // key depth 0..1
    private final boolean[] kDown = new boolean[8], kHit = new boolean[8];
    private final float[] dio = new float[8];         // key diode on-amount
    private final float[] car = new float[2];         // 0 = feet diodes, 1 = dash bar
    private final float[] sw = new float[2];          // rocker cap offset
    private long lastFrame;

    // LCD cache
    private Bitmap lcd, g8, g3;
    private Canvas lcdC, g8C, g3C;
    private boolean lcdDirty = true;
    private int[] tmp;

    private Bitmap bmp(String name) {
        int id = getResources().getIdentifier(name, "drawable", getContext().getPackageName());
        BitmapFactory.Options o = new BitmapFactory.Options();
        o.inScaled = false;
        return BitmapFactory.decodeResource(getResources(), id, o);
    }

    AurisPanel(Context c, Host host) {
        super(c);
        this.host = host;
        dens = getResources().getDisplayMetrics().density;
        setClickable(true);
        base = bmp("ab_base");
        keysPr = bmp("ab_keys_pr");
        dashBar = bmp("ab_dashbar");
        sync(false);
    }

    void setStatus(boolean ok, String text) {
        // the Bluetooth icon is part of the panel; nothing to show here
    }

    /** Pull the state from the app (selection, colour, brightness, presets). */
    void sync(boolean animate) {
        if (!cycling && touch != T_HUE && fl < 0) {
            float[] hsv = new float[3];
            Color.colorToHSV(0xFF000000 | host.zoneColor(), hsv);
            if (hsv[1] > 0.01f) hue = hsv[0];
            sat = hsv[1];
        }
        br = host.zoneBrightness();
        if (!animate) {
            int sel = host.selected();
            for (int i = 0; i < 3; i++) dio[i] = ZONE[i] == sel ? 1 : 0;
            car[0] = sel == 1 || sel < 0 ? 1 : 0;
            car[1] = sel == 0 || sel < 0 ? 1 : 0;
        }
        lcdDirty = true;
        invalidate();
    }

    @Override
    protected void onSizeChanged(int w, int hh, int ow, int oh) {
        s = Math.min(w / 1280f, hh / 720f);
        ox = (w - 1280f * s) / 2f;
        oy = (hh - 720f * s) / 2f;
        int lw = Math.max(1, Math.round(1280 * s)), lh = Math.max(1, Math.round(720 * s));
        lcd = Bitmap.createBitmap(lw, lh, Bitmap.Config.ARGB_8888);
        lcdC = new Canvas(lcd);
        g8 = Bitmap.createBitmap(160, 90, Bitmap.Config.ARGB_8888);
        g8C = new Canvas(g8);
        g3 = Bitmap.createBitmap(427, 240, Bitmap.Config.ARGB_8888);
        g3C = new Canvas(g3);
        lcdDirty = true;
    }

    // ------------------------------------------------------------------ LCD

    private static int hsv(float h, float s) {
        return Color.HSVToColor(new float[]{((h % 360) + 360) % 360, Math.max(0, Math.min(1, s)), 1f}) & 0xFFFFFF;
    }

    private static int hsvv(float h, float s, float v) {
        return Color.HSVToColor(new float[]{h, s, v});
    }

    private int white() {
        return Math.round((1 - sat) * 100);
    }

    private final Path segP = new Path();
    private final Matrix segM = new Matrix();

    /** 7-segment digits (no ghost segments), same geometry as the preview. */
    private Path seg(String txt, float tx, float ty, float sc) {
        segP.reset();
        float w = 22, hh = 40, t = 4.2f;
        for (int k = 0; k < txt.length(); k++) {
            char ch = txt.charAt(k);
            if (ch == ' ') continue;
            float x = 2 + k * 28;
            for (char n : SEG[ch - '0'].toCharArray()) {
                float[] q;
                switch (n) {
                    case 'a': q = hs(x, 2, w, t); break;
                    case 'g': q = hs(x, hh / 2, w, t); break;
                    case 'd': q = hs(x, hh - 2, w, t); break;
                    case 'f': q = vs(x + 2, 0, hh, t); break;
                    case 'b': q = vs(x + w - 2, 0, hh, t); break;
                    case 'e': q = vs(x + 2, hh / 2, hh, t); break;
                    default: q = vs(x + w - 2, hh / 2, hh, t); break;
                }
                segP.moveTo(q[0], q[1]);
                for (int i = 2; i < q.length; i += 2) segP.lineTo(q[i], q[i + 1]);
                segP.close();
            }
        }
        segM.reset();
        segM.setTranslate(6, 0);
        segM.postSkew((float) Math.tan(Math.toRadians(-8)), 0);
        segM.postScale(sc, sc);
        segM.postTranslate(tx, ty);
        Path out = new Path();
        segP.transform(segM, out);
        return out;
    }

    private static float[] hs(float x0, float y, float w, float t) {
        return new float[]{x0 + 3, y, x0 + 5, y - t / 2, x0 + w - 5, y - t / 2, x0 + w - 3, y, x0 + w - 5, y + t / 2, x0 + 5, y + t / 2};
    }

    private static float[] vs(float xx, float y0, float hh, float t) {
        return new float[]{xx, y0 + 3, xx + t / 2, y0 + 5, xx + t / 2, y0 + hh / 2 - 5, xx, y0 + hh / 2 - 3, xx - t / 2, y0 + hh / 2 - 5, xx - t / 2, y0 + 5};
    }

    private float hueX() {
        return H0 + 3.5f + hue / 360f * (41 * HP);
    }

    /** Everything lit, in stage coordinates. blue = colour for the blue parts (glow colour or the core blue). */
    private void shapes(Canvas c, int blue, boolean bars, boolean thick) {
        Paint q = new Paint(Paint.ANTI_ALIAS_FLAG);
        if (bars) for (int i = 0; i < 42; i++) {
            q.setColor(hsvv(i / 42f * 360, .92f, .9f));
            c.drawRect(H0 + i * HP, 160, H0 + i * HP + 7, 216, q);
        }
        q.setColor(blue);
        q.setStyle(Paint.Style.FILL);
        float x = hueX();
        Path tri = new Path();
        tri.moveTo(x, 224);
        tri.lineTo(x + 11, 240);
        tri.lineTo(x - 11, 240);
        tri.close();
        c.drawPath(tri, q);
        Paint st = new Paint(q);
        st.setStyle(Paint.Style.STROKE);
        st.setStrokeJoin(Paint.Join.ROUND);
        Path d1 = seg(pad(br), 1136, 58, .85f), d2 = seg(pad(Math.round(hue) % 360), 640, 312, 1.15f), d3 = seg(pad(white()), 905, 312, 1.15f);
        for (Path d : new Path[]{d1, d2, d3}) {
            c.drawPath(d, q);
            st.setStrokeWidth(thick ? 2.5f : 1.3f);
            c.drawPath(d, st);
        }
        st.setStrokeWidth(3);
        c.drawCircle(752, 318, 5, st);
        Paint tp = new Paint(q);
        tp.setTypeface(Fonts.regular(getContext()));
        tp.setTextSize(22);
        c.drawText("%", 1018, 356, tp);
        c.drawRect(647.5f, 441, 738, 446, q);      // the light under each rocker: always on
        c.drawRect(913.5f, 441, 1003, 446, q);
        int n = (int) Math.ceil(br * 30 / 100f);
        for (int i = 0; i < n; i++) c.drawRect(1151, 466 - 7 - i * HP, 1209, 466 - i * HP, q);
        Path ln = new Path();
        ln.moveTo(1220.5f, 104);
        ln.lineTo(1220.5f, 463);
        ln.quadTo(1220.5f, 479.5f, 1204, 479.5f);
        ln.lineTo(1140, 479.5f);
        c.drawPath(ln, st);
    }

    private static String pad(int v) {
        String t = String.valueOf(Math.max(0, v));
        while (t.length() < 3) t = " " + t;
        return t;
    }

    /** cheap glow: draw small, box-blur the pixels, draw back up scaled */
    private void blur(Bitmap b, int rad) {
        int w = b.getWidth(), hh = b.getHeight();
        if (tmp == null || tmp.length < w * hh) tmp = new int[w * hh];
        int[] px = new int[w * hh];
        b.getPixels(px, 0, w, 0, 0, w, hh);
        for (int pass = 0; pass < 2; pass++) {
            // horizontal
            for (int y = 0; y < hh; y++) for (int x = 0; x < w; x++) {
                int a = 0, rr = 0, g = 0, bb = 0, n = 0;
                for (int k = -rad; k <= rad; k++) {
                    int xx = x + k;
                    if (xx < 0 || xx >= w) continue;
                    int c = px[y * w + xx];
                    a += c >>> 24; rr += c >> 16 & 255; g += c >> 8 & 255; bb += c & 255; n++;
                }
                tmp[y * w + x] = (a / n) << 24 | (rr / n) << 16 | (g / n) << 8 | (bb / n);
            }
            // vertical
            for (int y = 0; y < hh; y++) for (int x = 0; x < w; x++) {
                int a = 0, rr = 0, g = 0, bb = 0, n = 0;
                for (int k = -rad; k <= rad; k++) {
                    int yy = y + k;
                    if (yy < 0 || yy >= hh) continue;
                    int c = tmp[yy * w + x];
                    a += c >>> 24; rr += c >> 16 & 255; g += c >> 8 & 255; bb += c & 255; n++;
                }
                px[y * w + x] = (a / n) << 24 | (rr / n) << 16 | (g / n) << 8 | (bb / n);
            }
        }
        b.setPixels(px, 0, w, 0, 0, w, hh);
    }

    private void buildLcd() {
        lcdDirty = false;
        for (Canvas cc : new Canvas[]{g8C, g3C, lcdC}) cc.drawColor(0, PorterDuff.Mode.CLEAR);
        // wide deep-blue glow (1/8 size) and a tighter brighter one (1/3 size)
        g8C.save();
        g8C.scale(160 / 1280f, 90 / 720f);
        shapes(g8C, 0xFF0A2AC8, true, true);
        g8C.restore();
        blur(g8, 2);
        g3C.save();
        g3C.scale(427 / 1280f, 240 / 720f);
        shapes(g3C, 0xFF195AFF, false, true);
        g3C.restore();
        blur(g3, 1);
        lcdC.save();
        lcdC.scale(lcd.getWidth() / 1280f, lcd.getHeight() / 720f);
        r.set(0, 0, 1280, 720);
        Paint gp = new Paint(Paint.FILTER_BITMAP_FLAG);
        gp.setAlpha(255);
        lcdC.drawBitmap(g8, null, r, gp);
        lcdC.drawBitmap(g8, null, r, gp);
        lcdC.drawBitmap(g3, null, r, gp);
        shapes(lcdC, BLUE, true, false);
        // LCD pixel grid: thin dark lines through everything lit
        Paint grid = new Paint();
        grid.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.DST_OUT));
        grid.setColor(0x29000000);
        for (float x = 0; x < 1280; x += 3) lcdC.drawRect(x, 0, x + .6f, 720, grid);
        for (float y = 0; y < 720; y += 3) lcdC.drawRect(0, y, 1280, y + .6f, grid);
        lcdC.restore();
    }

    // ------------------------------------------------------------------ drawing

    private void diode(Canvas c, float x, float y, int rgb, float a, float rad) {
        if (a <= 0.003f) return;
        int r0 = rgb >> 16 & 255, g0 = rgb >> 8 & 255, b0 = rgb & 255;
        int al = Math.round(255 * a);
        int c2 = Color.argb(al, Math.round(r0 + (255 - r0) * .45f), Math.round(g0 + (255 - g0) * .45f), Math.round(b0 + (255 - b0) * .45f));
        int c1 = Color.argb(al, r0, g0, b0), c3 = Color.argb(al, Math.round(r0 * .55f), Math.round(g0 * .55f), Math.round(b0 * .55f));
        p.reset();
        p.setAntiAlias(true);
        p.setShader(new RadialGradient(x, y, rad * 2.6f, new int[]{Color.argb(Math.round(150 * a), r0, g0, b0), Color.argb(Math.round(60 * a), r0, g0, b0), 0},
                new float[]{0f, .45f, 1f}, Shader.TileMode.CLAMP));
        c.drawCircle(x, y, rad * 2.6f, p);
        p.setShader(new RadialGradient(x, y - rad * .1f, rad, new int[]{Color.argb(al, 255, 255, 255), c2, c1, c3}, new float[]{0f, .3f, .62f, 1f}, Shader.TileMode.CLAMP));
        c.drawCircle(x, y, rad, p);
        p.setShader(null);
    }

    @Override
    protected void onDraw(Canvas c) {
        int w = getWidth();
        if (w == 0) return;
        long now = SystemClock.uptimeMillis();
        float dt = lastFrame == 0 ? 16 : Math.min(40, now - lastFrame);
        lastFrame = now;
        boolean more = false;
        c.drawColor(0xFF000000);
        c.save();
        c.translate(ox, oy);
        c.scale(s, s);
        r.set(0, 0, 1280, 720);
        img.setAlpha(255);
        c.drawBitmap(base, null, r, img);

        // rocker caps: nudge 2 px in the flick direction
        for (int i = 0; i < 2; i++) {
            float target = fl == i ? (flDir > 0 ? -2 : flDir < 0 ? 2 : 0) : 0;
            sw[i] += (target - sw[i]) * Math.min(1, dt / 40f);
            if (Math.abs(target - sw[i]) > .02f) more = true;
            if (Math.abs(sw[i]) > .02f) {
                int x0 = i == 0 ? 571 : 836;
                sr.set(x0, 393, x0 + 246, 471);
                r.set(x0, 393 + sw[i], x0 + 246, 471 + sw[i]);
                c.drawBitmap(base, sr, r, img);
            }
        }

        // keys: press depth
        int sel = host.selected();
        List<Favorite> fav = host.favorites();
        for (int i = 0; i < 8; i++) {
            if (kDown[i] || !kHit[i]) {
                kp[i] = Math.min(1, kp[i] + dt / Math.max(1, Anim.ms(90)));
                if (kp[i] >= 1) kHit[i] = true;
            } else kp[i] = Math.max(0, kp[i] - dt / Math.max(1, Anim.ms(170)));
            if (kDown[i] || kp[i] > 0) more = true;
            int y0 = i == 7 ? 569 : 570, y1 = i == 7 ? 657 : 661;
            if (kp[i] > 0) {
                sr.set(KEY[i][0] - 40, y0 - 556, KEY[i][1] - 40, y1 - 556);
                r.set(KEY[i][0], y0, KEY[i][1], y1);
                img.setAlpha(Math.round(255 * kp[i]));
                c.drawBitmap(keysPr, sr, r, img);
                img.setAlpha(255);
            }
            // diode
            boolean on;
            int col;
            if (i < 3) {
                on = ZONE[i] == sel;
                col = GREEN;
            } else if (i < 7) {
                on = i - 3 < fav.size();
                col = on ? fav.get(i - 3).color() : 0;
            } else {
                on = cycling;
                col = GREEN;
            }
            float tgt = on ? 1 : 0;
            float st = dt / Math.max(1, Anim.ms(200));
            dio[i] = tgt > dio[i] ? Math.min(tgt, dio[i] + st) : Math.max(tgt, dio[i] - st);
            if (dio[i] != tgt) more = true;
            diode(c, DIO_X[i], (i == 7 ? 614.5f : 616) + 2 * kp[i], col, dio[i], 7);
        }

        // car diodes: amber bar = DASH, four round = FEET
        float[] ct = {sel == 1 || sel < 0 ? 1 : 0, sel == 0 || sel < 0 ? 1 : 0};
        for (int k = 0; k < 2; k++) {
            float st = dt / Math.max(1, Anim.ms(200));
            car[k] = ct[k] > car[k] ? Math.min(ct[k], car[k] + st) : Math.max(ct[k], car[k] - st);
            if (car[k] != ct[k]) more = true;
        }
        for (float[] d : CAR) diode(c, d[0], d[1], AMBER, car[0], 5.5f);
        if (car[1] > 0) {
            img.setAlpha(Math.round(255 * car[1]));
            r.set(359, 279, 391, 331);
            c.drawBitmap(dashBar, null, r, img);
            img.setAlpha(255);
        }
        c.restore();

        // the LCD
        if (lcdDirty) buildLcd();
        c.drawBitmap(lcd, ox, oy, null);

        if (more) postInvalidateOnAnimation();
        else lastFrame = 0;
    }

    // ------------------------------------------------------------------ colour cycling

    private final Runnable cyc = new Runnable() {
        @Override
        public void run() {
            if (!cycling) return;
            long now = SystemClock.uptimeMillis();
            hue = (hue + (now - cycT) * 360f / 20000f) % 360;
            cycT = now;
            if (sat < .05f) sat = 1;
            host.onColor(hsv(hue, sat), false);
            lcdDirty = true;
            invalidate();
            h.postDelayed(this, 50);
        }
    };

    private void cycle(boolean on) {
        if (cycling == on) return;
        cycling = on;
        h.removeCallbacks(cyc);
        if (on) {
            cycT = SystemClock.uptimeMillis();
            h.post(cyc);
        } else host.onColor(hsv(hue, sat), true);
        invalidate();
    }

    // ------------------------------------------------------------------ touch

    private static final int T_NONE = 0, T_KEY = 1, T_HUE = 2, T_BAR = 3, T_ARROW = 4, T_GEAR = 5, T_LOGO = 6, T_ROCK = 7;
    private int touch = T_NONE, touchIdx;
    private boolean held;
    private float downY;
    private int fl = -1, flDir = 0;
    private long flIv;

    private final Runnable hold = new Runnable() {
        @Override
        public void run() {
            held = true;
            host.onPresetHold(touchIdx - 3);
            invalidate();
        }
    };
    private final Runnable egg = this::eggNow;

    private void eggNow() {
        touch = T_NONE;
        host.onEgg();
    }
    private final Runnable rep = new Runnable() {
        @Override
        public void run() {
            if (fl < 0 || flDir == 0) return;
            rockStep(fl, flDir, false);
            flIv = Math.max(45, Math.round(flIv * .8));
            h.postDelayed(this, flIv);
        }
    };

    private void rockStep(int which, int d, boolean done) {
        cycle(false);
        if (which == 0) {
            hue = ((Math.round(hue) + d) % 360 + 360) % 360;
            if (sat < .05f) sat = 1;
        } else {
            int wv = Math.max(0, Math.min(100, white() + d));
            sat = 1 - wv / 100f;
        }
        host.onColor(hsv(hue, sat), done);
        lcdDirty = true;
        invalidate();
    }

    private int keyAt(float x, float y) {
        for (int i = 0; i < 8; i++) {
            int y0 = i == 7 ? 569 : 570, y1 = i == 7 ? 657 : 661;
            if (x >= KEY[i][0] && x < KEY[i][1] && y >= y0 && y < y1) return i;
        }
        return -1;
    }

    private void press(int i, boolean down) {
        kDown[i] = down;
        if (down) kHit[i] = false;
        invalidate();
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        float x = (e.getX() - ox) / s, y = (e.getY() - oy) / s;
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN: {
                touch = T_NONE;
                held = false;
                downY = y;
                int k = keyAt(x, y);
                if (k >= 0) {
                    touch = T_KEY;
                    touchIdx = k;
                    press(k, true);
                    if (k >= 3 && k < 7) h.postDelayed(hold, 700);
                    return true;
                }
                if (x >= 560 && x <= 1090 && y >= 145 && y <= 255) {
                    touch = T_HUE;
                    setHueX(x, false);
                    return true;
                }
                if (y >= 380 && y <= 465 && ((x >= 570 && x <= 815) || (x >= 835 && x <= 1080))) {
                    touch = T_ROCK;
                    fl = x < 825 ? 0 : 1;
                    flDir = 0;
                    return true;
                }
                if (x >= 1138 && x <= 1240 && y >= 95 && y <= 490) {
                    touch = T_BAR;
                    setBrY(y, false);
                    return true;
                }
                if (x >= 1100 && x <= 1136 && y >= 235 && y <= 345) {
                    touch = T_ARROW;
                    touchIdx = y < 291 ? 5 : -5;
                    return true;
                }
                if (x >= 1036 && x <= 1094 && y >= 45 && y <= 105) {
                    touch = T_GEAR;
                    return true;
                }
                if (x >= 55 && x <= 275 && y >= 45 && y <= 100) {
                    touch = T_LOGO;
                    h.postDelayed(egg, 2000);
                    return true;
                }
                return true;
            }
            case MotionEvent.ACTION_MOVE:
                if (touch == T_HUE) setHueX(x, false);
                else if (touch == T_BAR) setBrY(y, false);
                else if (touch == T_ROCK && flDir == 0 && Math.abs(y - downY) > 10) {
                    flDir = y < downY ? 1 : -1;
                    rockStep(fl, flDir, false);
                    flIv = 380;
                    h.postDelayed(rep, flIv);
                } else if (touch == T_KEY && keyAt(x, y) != touchIdx) {
                    h.removeCallbacks(hold);
                    press(touchIdx, false);
                    touch = T_NONE;
                } else if (touch == T_LOGO && Math.abs(y - downY) > 10) {
                    h.removeCallbacks(egg);
                    touch = T_NONE;
                }
                return true;
            case MotionEvent.ACTION_UP:
                h.removeCallbacks(hold);
                h.removeCallbacks(egg);
                h.removeCallbacks(rep);
                switch (touch) {
                    case T_KEY:
                        press(touchIdx, false);
                        if (held) break;
                        if (touchIdx < 3) {
                            if (ZONE[touchIdx] != host.selected()) host.onSelect(ZONE[touchIdx]);
                        } else if (touchIdx < 7) {
                            cycle(false);
                            host.onPresetTap(touchIdx - 3);
                            sync(true);
                        } else cycle(!cycling);
                        break;
                    case T_HUE:
                        setHueX(x, true);
                        break;
                    case T_BAR:
                        setBrY(y, true);
                        break;
                    case T_ARROW:
                        setBr(host.zoneBrightness() + touchIdx, true);
                        break;
                    case T_GEAR:
                        host.onGear();
                        break;
                    case T_ROCK:
                        if (flDir != 0) host.onColor(hsv(hue, sat), true);
                        break;
                }
                touch = T_NONE;
                fl = -1;
                flDir = 0;
                invalidate();
                return true;
            case MotionEvent.ACTION_CANCEL:
                h.removeCallbacks(hold);
                h.removeCallbacks(egg);
                h.removeCallbacks(rep);
                if (touch == T_KEY) press(touchIdx, false);
                touch = T_NONE;
                fl = -1;
                flDir = 0;
                invalidate();
                return true;
        }
        return true;
    }

    private void setHueX(float x, boolean done) {
        cycle(false);
        hue = Math.max(0, Math.min(1, (x - H0 - 3.5f) / (41 * HP))) * 359.9f;
        if (sat < .05f) sat = 1;
        host.onColor(hsv(hue, sat), done);
        lcdDirty = true;
        invalidate();
    }

    private void setBrY(float y, boolean done) {
        setBr(Math.round(Math.max(0, Math.min(1, (466 - y) / (466 - 106f))) * 100), done);
    }

    private void setBr(int v, boolean done) {
        int b = Math.max(1, Math.min(100, v));
        host.onBrightness(b, done);
        br = b;
        lcdDirty = true;
        invalidate();
    }
}
