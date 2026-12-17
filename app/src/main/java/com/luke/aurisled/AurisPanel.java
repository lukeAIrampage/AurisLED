package com.luke.aurisled;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffColorFilter;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.SweepGradient;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.MotionEvent;
import android.view.View;

import java.util.List;

/**
 * AURIS skin: Bobas' Auris 2018 dashboard. Everything sits in its own 1280x720 design space
 * (his layout), scaled to the app's height and centred; the leather strip repeats out to the edges.
 * Same layout and behaviour as the preview.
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
    }

    private static final float[][] DOTS = {{0, 214.5f, 270.5f}, {0, 350, 270.5f}, {0, 214.5f, 329.5f}, {0, 349.5f, 329.5f}, {1, 379, 292}}; // 0 = feet, 1 = dash
    private static final int[] BTN_I = {0, 1, -1};
    private static final String[] BTN_N = {"dash", "feet", "all"};
    private static final float[] BTN_X = {51, 206, 360};
    private static final String[] ST = {"off", "pressed", "on"};
    private static final String[] SEG = {"abcdef", "bc", "abged", "abgcd", "fgbc", "afgcd", "afgedc", "abc", "abcdefg", "abcdfg"};
    private static final int CYAN = 0xFF12D3F2;

    private final Host host;
    private final Handler h = new Handler(Looper.getMainLooper());
    private final Paint img = new Paint(Paint.FILTER_BITMAP_FLAG | Paint.ANTI_ALIAS_FLAG);
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint glow = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF r = new RectF();
    private final Path gear = new Path();
    private final float dens;

    private Bitmap bg, car, strip, logo, dOff, dOrange, dGreen, arrow;
    private final Bitmap[][] btn = new Bitmap[3][3];

    private float s = 1f, ox = 0f; // stage scale and left offset
    private String statusText = "searching…";
    private boolean statusOk = false;

    // ---- animated bits (time based, driven from onDraw)
    private final int[] btnSt = new int[3];
    private final float[][] btnA = new float[3][3], btnFrom = new float[3][3];
    private final long[] btnT0 = new long[3];
    private final long[] btnDur = new long[3];
    private final float[] dotA = new float[5], dotFrom = new float[5];
    private final boolean[] dotOn = new boolean[5];
    private final long[] dotT0 = new long[5];

    // ---- wheel
    private float hue = 0f, sat = 0f;
    private boolean glide;
    private long glideT0;
    private float gHue0, gDh, gSat0, gSat1;
    private boolean glideWhite;

    Bitmap bmp(String name) {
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
        bg = bmp("auris_bg");
        car = bmp("auris_car");
        strip = bmp("auris_strip");
        logo = bmp("logo_auris_led");
        dOff = bmp("dioda_off");
        dOrange = bmp("dioda_orange");
        dGreen = bmp("dioda_green");
        arrow = bmp("arrow_up");
        for (int b = 0; b < 3; b++) for (int k = 0; k < 3; k++) btn[b][k] = bmp("btn_" + BTN_N[b] + "_" + ST[k]);
        // gear: the settings gear's outline, 34 px across, in a 65 px box
        float cx = 1146 + 39f, cy = 587.5f + 32.5f, k = 65f / 40f;   // centred under the brightness bar (1146 + 78/2)
        float ro = 10.5f * k, ri = 7.8f * k;
        for (int i = 0; i < 32; i++) {
            double a = Math.PI * 2 * i / 32 - Math.PI / 2 - Math.PI * 2 / 64;
            float rr = (i % 4 == 1 || i % 4 == 2) ? ro : ri;
            float x = cx + (float) Math.cos(a) * rr, y = cy + (float) Math.sin(a) * rr;
            if (i == 0) gear.moveTo(x, y);
            else gear.lineTo(x, y);
        }
        gear.close();
        gear.addCircle(cx, cy, 3.4f * k, Path.Direction.CW);
        sync(false);
    }

    void setStatus(boolean ok, String text) {
        statusOk = ok;
        statusText = text;
        invalidate();
    }

    /** Pull the state from the app (selection, colour, brightness, presets). */
    void sync(boolean animate) {
        int sel = host.selected();
        for (int b = 0; b < 3; b++) {
            if (btnSt[b] == 1) continue; // finger still down
            setBtn(b, BTN_I[b] == sel ? 2 : 0, animate);
        }
        for (int d = 0; d < 5; d++) {
            boolean on = DOTS[d][0] == 0 ? (sel == 1 || sel < 0) : (sel == 0 || sel < 0);
            if (on != dotOn[d] || !animate) {
                dotFrom[d] = dotA[d];
                dotOn[d] = on;
                dotT0[d] = animate ? SystemClock.uptimeMillis() : 0;
                if (!animate) dotA[d] = on ? 1f : 0f;
            }
        }
        if (!glide && !dragging) {
            float[] hsv = new float[3];
            Color.colorToHSV(0xFF000000 | host.zoneColor(), hsv);
            if (hsv[1] > 0.01f) hue = hsv[0];
            sat = hsv[1];
        }
        invalidate();
    }

    // Each zone button moves along one path: 0 = OFF, 1 = fully pressed, 2 = ON.
    // Press: eases into "pressed" and stays there while held. Release: from wherever it is, it carries on
    // through the rest of the way into ON. A button that goes from ON to OFF only lets its diode fade (fade mode).
    private final float[] bp = new float[3], bp0 = new float[3], bp1 = new float[3];
    private final boolean[] bFade = new boolean[3];

    private float bpAt(int b, long now) {
        if (btnDur[b] <= 0) return bp1[b];
        float t = Math.min(1f, (now - btnT0[b]) / (float) btnDur[b]);
        float e = 1 - (1 - t) * (1 - t) * (1 - t);   // ease-out: starts moving at once, settles softly
        return bp0[b] + (bp1[b] - bp0[b]) * e;
    }

    private void setBtn(int b, int st, boolean animate) {
        if (btnSt[b] == st && btnT0[b] != 0) return;
        long now = SystemClock.uptimeMillis();
        float cur = btnT0[b] == 0 ? (st == 2 ? 2 : 0) : bpAt(b, now);
        if (bFade[b] && btnDur[b] > 0 && now - btnT0[b] >= btnDur[b]) cur = 0;
        btnSt[b] = st;
        btnT0[b] = now;
        bFade[b] = false;
        float to = st;
        long dur;
        if (st == 0 && cur > 1) {                 // ON -> OFF: just the diode going out
            bFade[b] = true;
            to = 1;
            dur = 220;
        } else if (st == 1) dur = Math.round(130 * Math.abs(1 - cur));
        else if (st == 2) dur = Math.round((cur < 1 ? (1 - cur) * 130 : 0) + 200 * (2 - Math.max(cur, 1)));
        else dur = Math.round(150 * cur);
        bp0[b] = cur;
        bp1[b] = to;
        btnDur[b] = animate ? Anim.ms(dur) : 0;
        if (!animate) {
            bp1[b] = st;
            bFade[b] = false;
        }
        invalidate();
    }

    private static float ease(float t) { // CSS "ease"-like
        t = Math.max(0f, Math.min(1f, t));
        return t * t * (3f - 2f * t);
    }

    private static float cubic(float t) { // easeInOutCubic
        return t < .5f ? 4 * t * t * t : 1 - (float) Math.pow(-2 * t + 2, 3) / 2;
    }

    @Override
    protected void onSizeChanged(int w, int hh, int ow, int oh) {
        s = hh / 720f;
        ox = (w - 1280f * s) / 2f;
    }

    // ------------------------------------------------------------------ drawing

    @Override
    protected void onDraw(Canvas c) {
        int w = getWidth(), hh = getHeight();
        if (w == 0) return;
        long now = SystemClock.uptimeMillis();
        boolean more = false;
        c.drawColor(0xFF000000);
        // leather strip under the stage, repeated out to the screen edges
        float sh = hh * 0.2847f, sw = strip.getWidth() * sh / strip.getHeight();
        for (float x = 0; x < w; x += sw) {
            r.set(x, hh - sh, x + sw + 1, hh);
            c.drawBitmap(strip, null, r, img);
        }
        c.save();
        c.translate(ox, 0);
        c.scale(s, s);
        img.setAlpha(255);
        r.set(0, 0, 1280, 720);
        c.drawBitmap(bg, null, r, img);
        r.set(38, 27, 38 + 222, 27 + 222f * logo.getHeight() / logo.getWidth());
        c.drawBitmap(logo, null, r, img);

        // status: diode + text
        r.set(353, 31, 387, 65);
        c.drawBitmap(statusOk ? dGreen : dOrange, null, r, img);
        p.reset();
        p.setAntiAlias(true);
        p.setColor(0xFFE9ECEF);
        p.setTextSize(25);
        p.setTypeface(Fonts.regular(getContext()));
        Paint.FontMetrics fm = p.getFontMetrics();
        c.drawText(statusText, 396, 48 - (fm.ascent + fm.descent) / 2, p);

        // car + diodes
        r.set(58, 184.5f, 58 + 462, 184.5f + 224);
        c.drawBitmap(car, null, r, img);
        for (int d = 0; d < 5; d++) {
            float t = dotT0[d] == 0 ? 1f : (now - dotT0[d]) / (float) Math.max(1, Anim.ms(150));
            if (t < 1f) more = true;
            dotA[d] = dotFrom[d] + ((dotOn[d] ? 1f : 0f) - dotFrom[d]) * ease(t);
            float x = DOTS[d][1], y = DOTS[d][2];
            if (dotA[d] < 1f) {
                img.setAlpha(Math.round(255 * (1 - dotA[d])));
                r.set(x - 11.5f, y - 11.5f, x + 11.5f, y + 11.5f);
                c.drawBitmap(dOff, null, r, img);
            }
            if (dotA[d] > 0f) {
                img.setAlpha(Math.round(255 * dotA[d]));
                r.set(x - 26, y - 26, x + 26, y + 26);
                c.drawBitmap(dOrange, null, r, img);
            }
        }
        img.setAlpha(255);

        more |= drawWheel(c, now);
        drawNumber(c);
        drawBar(c);

        // arrows: white up, cyan down
        img.setColorFilter(new PorterDuffColorFilter(0xFFFFFFFF, PorterDuff.Mode.SRC_IN));
        r.set(1110, 234, 1122, 283);
        c.drawBitmap(arrow, null, r, img);
        img.setColorFilter(new PorterDuffColorFilter(CYAN, PorterDuff.Mode.SRC_IN));
        c.save();
        c.scale(1, -1, 0, 295 + 24.5f);
        r.set(1110, 295, 1122, 344);
        c.drawBitmap(arrow, null, r, img);
        c.restore();
        img.setColorFilter(null);

        // zone buttons: OFF always underneath; PRESSED and ON on top, following each button's press path
        for (int b = 0; b < 3; b++) {
            if (btnDur[b] > 0 && now - btnT0[b] < btnDur[b]) more = true;
            float pv = bpAt(b, now);
            if (bFade[b] && btnDur[b] > 0 && now - btnT0[b] >= btnDur[b]) {
                bFade[b] = false;
                bp0[b] = bp1[b] = 0;
                btnDur[b] = 0;
                pv = 0;
            }
            btnA[b][0] = 1f;
            btnA[b][1] = bFade[b] ? 0f : (pv <= 1 ? pv : 2 - pv);
            btnA[b][2] = Math.max(0f, pv - 1);
            for (int k = 0; k < 3; k++) {
                float a = btnA[b][k];
                if (a <= 0.002f) continue;
                img.setAlpha(Math.round(255 * a));
                Bitmap bm = btn[b][k];
                r.set(BTN_X[b], 576, BTN_X[b] + bm.getWidth(), 576 + bm.getHeight());
                c.drawBitmap(bm, null, r, img);
            }
        }
        img.setAlpha(255);

        drawPresets(c);

        // gear
        p.reset();
        p.setAntiAlias(true);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(1.7f * 65f / 40f);
        p.setStrokeJoin(Paint.Join.ROUND);
        p.setColor(gearDown ? 0xFFFFFFFF : 0xFFCFD3D8);
        c.drawPath(gear, p);
        c.restore();
        if (more) postInvalidateOnAnimation();
    }

    private boolean drawWheel(Canvas c, long now) {
        boolean more = false;
        if (glide) {
            float t = Math.min(1f, (now - glideT0) / (float) Math.max(1, Anim.ms(420)));
            float e = cubic(t);
            if (glideWhite) sat = gSat0 * (1 - t);
            else {
                hue = ((gHue0 + gDh * e) % 360 + 360) % 360;
                sat = gSat0 + (gSat1 - gSat0) * e;
            }
            int rgb = t >= 1f && glideWhite ? 0xFFFFFF : hsv(hue, sat);
            host.onColor(rgb, t >= 1f);
            if (t >= 1f) glide = false;
            else more = true;
        }
        float cx = 828, cy = 287, rad = 190;
        int[] cols = new int[13];
        for (int i = 0; i <= 12; i++) cols[i] = 0xFF000000 | hsv(i * 30 % 360, 1);
        p.reset();
        p.setAntiAlias(true);
        p.setShader(new SweepGradient(cx, cy, cols, null));
        c.drawCircle(cx, cy, rad, p);
        p.setShader(new RadialGradient(cx, cy, rad, new int[]{0xFFFFFFFF, 0xEBFFFFFF, 0x00FFFFFF}, new float[]{0f, .15f, 1f}, Shader.TileMode.CLAMP));
        c.drawCircle(cx, cy, rad, p);
        p.setShader(null);
        double an = Math.toRadians(hue);
        float kR = rad - 22, kx = cx + (float) Math.cos(an) * sat * kR, ky = cy + (float) Math.sin(an) * sat * kR;
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(4.5f);
        p.setColor(0xFFFFFFFF);
        p.setColor(0x26000000);
        for (float sw = 12; sw > 4.5f; sw -= 2.5f) { // soft dark halo under the ring
            p.setStrokeWidth(sw);
            c.drawCircle(kx, ky, 18, p);
        }
        p.setStrokeWidth(4.5f);
        p.setColor(0xFFFFFFFF);
        c.drawCircle(kx, ky, 18, p);
        return more;
    }

    /** Preview's hsv(): value 1, hue in degrees, saturation 0..1 → 0xRRGGBB. */
    static int hsv(float hh, float ss) {
        int rr = f(5, hh, ss), g = f(3, hh, ss), b = f(1, hh, ss);
        return rr << 16 | g << 8 | b;
    }

    private static int f(int n, float hh, float ss) {
        float k = (n + hh / 60f) % 6;
        return Math.round((1 - ss * Math.max(0, Math.min(Math.min(k, 4 - k), 1))) * 255);
    }

    private void drawNumber(Canvas c) {
        int br = Math.round(host.zoneBrightness());
        String txt = String.format(java.util.Locale.US, "%03d", Math.max(0, Math.min(999, br)));
        c.save();
        // svg 86x44 viewBox shown in a 92x48 box (uniform fit, centred), then skewX(-8) translate(6 0)
        float k = 92f / 86f;
        c.translate(1140, 24 + (48 - 44 * k) / 2);
        c.scale(k, k);
        c.skew((float) Math.tan(Math.toRadians(-8)), 0);
        c.translate(6, 0);
        Path lit = new Path(), unlit = new Path();
        for (int i = 0; i < 3; i++) segDigit(txt.charAt(i) - '0', 2 + i * 28, lit, unlit);
        p.reset();
        p.setAntiAlias(true);
        p.setColor(0xFF0A252C);
        c.drawPath(unlit, p);
        glowPath(c, lit);
        c.restore();
    }

    private void glowPath(Canvas c, Path path) {
        glow.reset();
        glow.setAntiAlias(true);
        glow.setStyle(Paint.Style.STROKE);
        glow.setStrokeJoin(Paint.Join.ROUND);
        glow.setColor(0x2612D3F2);
        for (float sw = 5; sw >= 1.5f; sw -= 1.75f) { // soft halo (no blur filter: stays on the GPU)
            glow.setStrokeWidth(sw);
            c.drawPath(path, glow);
        }
        p.reset();
        p.setAntiAlias(true);
        p.setColor(CYAN);
        c.drawPath(path, p);
    }

    private static void segDigit(int n, float x, Path lit, Path unlit) {
        float w = 22, hh = 40, t = 4.2f;
        String on = SEG[Math.max(0, Math.min(9, n))];
        char[] names = {'a', 'g', 'd', 'f', 'b', 'e', 'c'};
        for (char ch : names) {
            float[] pts;
            switch (ch) {
                case 'a': pts = hs(x, 2, w, t); break;
                case 'g': pts = hs(x, hh / 2, w, t); break;
                case 'd': pts = hs(x, hh - 2, w, t); break;
                case 'f': pts = vs(x + 2, 0, hh, t); break;
                case 'b': pts = vs(x + w - 2, 0, hh, t); break;
                case 'e': pts = vs(x + 2, hh / 2, hh, t); break;
                default: pts = vs(x + w - 2, hh / 2, hh, t); break;
            }
            Path target = on.indexOf(ch) >= 0 ? lit : unlit;
            target.moveTo(pts[0], pts[1]);
            for (int i = 2; i < pts.length; i += 2) target.lineTo(pts[i], pts[i + 1]);
            target.close();
        }
    }

    private static float[] hs(float x0, float y, float w, float t) {
        return new float[]{x0 + 3, y, x0 + 5, y - t / 2, x0 + w - 5, y - t / 2, x0 + w - 3, y, x0 + w - 5, y + t / 2, x0 + 5, y + t / 2};
    }

    private static float[] vs(float xx, float y0, float hh, float t) {
        return new float[]{xx, y0 + 3, xx + t / 2, y0 + 5, xx + t / 2, y0 + hh / 2 - 5, xx, y0 + hh / 2 - 3, xx - t / 2, y0 + hh / 2 - 5, xx - t / 2, y0 + 5};
    }

    private void drawBar(Canvas c) {
        // frame: 3 px cyan border with a soft glow
        glow.reset();
        glow.setAntiAlias(true);
        glow.setStyle(Paint.Style.STROKE);
        glow.setColor(0x1212D3F2);
        r.set(1147.5f, 102.5f, 1146 + 78 - 1.5f, 101 + 388 - 1.5f);
        for (float sw = 15; sw > 3; sw -= 3) {
            glow.setStrokeWidth(sw);
            c.drawRect(r, glow);
        }
        p.reset();
        p.setAntiAlias(true);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(3);
        p.setColor(CYAN);
        c.drawRect(r, p);
        p.setStyle(Paint.Style.FILL);
        int n = (int) Math.ceil(host.zoneBrightness() / 5f);
        float gap = (374 - 20 * 14) / 19f, bottom = 101 + 388 - 7;
        Path lit = new Path();
        for (int k = 0; k < 20; k++) {
            float y1 = bottom - k * (14 + gap);
            if (k < n) lit.addRect(1153, y1 - 14, 1153 + 64, y1, Path.Direction.CW);
            else {
                p.setColor(0xFF081D22);
                c.drawRect(1153, y1 - 14, 1153 + 64, y1, p);
            }
        }
        glow.reset();
        glow.setAntiAlias(true);
        glow.setStyle(Paint.Style.STROKE);
        glow.setStrokeJoin(Paint.Join.ROUND);
        glow.setColor(0x1A12D3F2);
        for (float sw = 10; sw > 1; sw -= 3) {
            glow.setStrokeWidth(sw);
            c.drawPath(lit, glow);
        }
        p.setColor(CYAN);
        c.drawPath(lit, p);
    }

    private float dotCx(int k, int n) {
        return 545 + 540f / n * (k + .5f);
    }

    private void drawPresets(Canvas c) {
        List<Favorite> favs = host.favorites();
        int n = favs.size();
        for (int k = 0; k < n; k++) {
            float x = dotCx(k, n), y = 620, rr = 17;
            int col = 0xFF000000 | favs.get(k).color();
            p.reset();
            p.setAntiAlias(true);
            p.setColor(0x40000000);
            c.drawCircle(x, y + 2, rr + 4, p);
            p.setColor(0xFF000000);
            c.drawCircle(x, y, rr + 2, p);
            p.setColor(col);
            c.drawCircle(x, y, rr, p);
            p.setShader(new RadialGradient(x - rr * .3f, y - rr * .4f, rr * 2 * .45f, 0x55FFFFFF, 0x00FFFFFF, Shader.TileMode.CLAMP));
            c.drawCircle(x, y, rr, p);
            p.setShader(null);
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(1.5f);
            p.setColor(0x40FFFFFF);
            c.drawCircle(x, y, rr - .75f, p);
        }
    }

    // ------------------------------------------------------------------ touch

    private static final int T_NONE = 0, T_BTN = 1, T_WHEEL = 2, T_BAR = 3, T_ARROW = 4, T_DOT = 5, T_GEAR = 6;
    private int touch = T_NONE, touchIdx;
    private boolean dragging, gearDown, held;
    private float downX, downY;
    private long lastWheelTap;
    private final Runnable hold = new Runnable() {
        @Override
        public void run() {
            held = true;
            host.onPresetHold(touchIdx);
            invalidate();
        }
    };

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        float x = (e.getX() - ox) / s, y = e.getY() / s;
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                downX = e.getX();
                downY = e.getY();
                touch = T_NONE;
                dragging = false;
                held = false;
                for (int b = 0; b < 3; b++) {
                    if (x >= BTN_X[b] && x <= BTN_X[b] + 154 && y >= 576 && y <= 665) {
                        if (BTN_I[b] == host.selected()) return true; // an ON button can't be pressed again
                        touch = T_BTN;
                        touchIdx = b;
                        setBtn(b, 1, true);
                        return true;
                    }
                }
                float dx = x - 828, dy = y - 287, d = (float) Math.hypot(dx, dy);
                if (d <= 215 && x < 1100) {
                    touch = T_WHEEL;
                    long now = SystemClock.uptimeMillis();
                    if (now - lastWheelTap < 300) {
                        lastWheelTap = 0;
                        startGlideWhite();
                        return true;
                    }
                    lastWheelTap = now;
                    float a = (float) Math.toDegrees(Math.atan2(dy, dx));
                    if (a < 0) a += 360;
                    float ts = Math.min(1f, d / 168f);
                    if (ts > .93f) ts = 1f;
                    startGlide(a, ts);
                    return true;
                }
                if (x >= 1140 && x <= 1230 && y >= 95 && y <= 495) {
                    touch = T_BAR;
                    setBrFromY(y, false);
                    return true;
                }
                if (x >= 1096 && x <= 1136 && y >= 228 && y <= 350) {
                    touch = T_ARROW;
                    touchIdx = y < 289 ? 5 : -5;
                    return true;
                }
                if (x >= 1149 && x <= 1221 && y >= 584 && y <= 656) {
                    touch = T_GEAR;
                    gearDown = true;
                    invalidate();
                    return true;
                }
                int n = host.favorites().size();
                if (y >= 590 && y <= 650 && x >= 545 && x <= 1085) {
                    touch = T_DOT;
                    touchIdx = Math.max(0, Math.min(n - 1, (int) ((x - 545) / (540f / n))));
                    h.postDelayed(hold, 600);
                    return true;
                }
                return true;
            case MotionEvent.ACTION_MOVE:
                if (touch == T_WHEEL) {
                    if (!dragging && Math.hypot(e.getX() - downX, e.getY() - downY) < 8 * dens) return true;
                    dragging = true;
                    glide = false;
                    float mx = x - 828, my = y - 287;
                    float a = (float) Math.toDegrees(Math.atan2(my, mx));
                    if (a < 0) a += 360;
                    float ss = Math.min(1f, (float) Math.hypot(mx, my) / 168f);
                    if (ss > .93f) ss = 1f;
                    hue = a;
                    sat = ss;
                    host.onColor(hsv(hue, sat), false);
                    invalidate();
                } else if (touch == T_BAR) {
                    setBrFromY(y, false);
                } else if (touch == T_BTN) {
                    boolean in = x >= BTN_X[touchIdx] && x <= BTN_X[touchIdx] + 154 && y >= 576 && y <= 665;
                    if (!in) {
                        touch = T_NONE;
                        setBtn(touchIdx, BTN_I[touchIdx] == host.selected() ? 2 : 0, true);
                    }
                } else if (touch == T_DOT && Math.hypot(e.getX() - downX, e.getY() - downY) > 12 * dens) {
                    h.removeCallbacks(hold);
                    touch = T_NONE;
                }
                return true;
            case MotionEvent.ACTION_UP:
                h.removeCallbacks(hold);
                switch (touch) {
                    case T_BTN:
                        host.onSelect(BTN_I[touchIdx]);
                        setBtn(touchIdx, BTN_I[touchIdx] == host.selected() ? 2 : 0, true);
                        sync(true);
                        break;
                    case T_WHEEL:
                        if (dragging) host.onColor(hsv(hue, sat), true);
                        break;
                    case T_BAR:
                        setBrFromY(y, true);
                        break;
                    case T_ARROW:
                        setBr(host.zoneBrightness() + touchIdx, true);
                        break;
                    case T_GEAR:
                        gearDown = false;
                        invalidate();
                        host.onGear();
                        break;
                    case T_DOT:
                        if (!held) host.onPresetTap(touchIdx);
                        break;
                }
                dragging = false;
                touch = T_NONE;
                return true;
            case MotionEvent.ACTION_CANCEL:
                h.removeCallbacks(hold);
                if (touch == T_BTN) setBtn(touchIdx, BTN_I[touchIdx] == host.selected() ? 2 : 0, true);
                gearDown = false;
                dragging = false;
                touch = T_NONE;
                invalidate();
                return true;
        }
        return true;
    }

    private void setBrFromY(float y, boolean done) {
        setBr((1 - (y - 101) / 388f) * 100 + 2.5f, done);
    }

    private void setBr(float v, boolean done) {
        int b = Math.max(5, Math.min(100, Math.round(v / 5f) * 5));
        host.onBrightness(b, done);
        invalidate();
    }

    private void startGlide(float a, float ts) {
        gSat0 = sat;
        gHue0 = sat < .02f ? a : hue;
        gDh = sat < .02f ? 0 : ((a - gHue0 + 540) % 360) - 180;
        gSat1 = ts;
        glideWhite = false;
        glideT0 = SystemClock.uptimeMillis();
        glide = true;
        if (Anim.ms(420) == 0) { // UI animation off: land at once
            hue = a;
            sat = ts;
            glide = false;
            host.onColor(hsv(hue, sat), true);
        }
        invalidate();
    }

    private void startGlideWhite() {
        gSat0 = sat;
        glideWhite = true;
        glideT0 = SystemClock.uptimeMillis();
        glide = true;
        if (Anim.ms(420) == 0) {
            sat = 0;
            glide = false;
            host.onColor(0xFFFFFF, true);
        }
        invalidate();
    }
}
