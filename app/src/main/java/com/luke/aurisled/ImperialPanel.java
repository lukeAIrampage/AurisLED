package com.luke.aurisled;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.ColorMatrix;
import android.graphics.ColorMatrixColorFilter;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffXfermode;
import android.graphics.RadialGradient;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.media.MediaPlayer;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.MotionEvent;
import android.view.View;

import java.util.Random;

/**
 * IMPERIAL TIE skin: Bobas' cockpit panel. Same layout and behaviour as the preview, in its own 1280x720 design
 * space, scaled to the app and centred.
 *
 *  - car scope (animated pale-blue readouts, thin lines, progress bar, grain, scan band)
 *  - colour scope (CRT picture; the colour is read from the clean picture, at full brightness; double tap = white)
 *  - brightness CRT: 20 blocks, 5 % each, one block at a time
 *  - DESKA / NOGI toggle switches: flipped by a short vertical swipe; both up = ALL, both down = nothing selected
 *  - FIRE: hold = 6 shots a second, doors flash pure green with each shot, trail on release (see {@link ShotMixer})
 *  - three sound buttons: glow while their sound plays (stand-in 4 s until the sounds arrive)
 *  - status lamp (blinks while connected), white settings diode (blinks, opens settings)
 */
final class ImperialPanel extends View {

    interface Host {
        int selected();                 // -1 = all
        int zoneColor();
        int zoneBrightness();
        void onSelect(int index);
        void onColor(int rgb, boolean done);
        void onBrightness(int percent, boolean done);
        void onGear();
        void onDoors(boolean green);
    }

    // ---- layout (design px; the radio gives the app the full 1280x720, its top bar is hidden)
    private static final float CAR_X = 30, COL_X = 532, SC_Y = 114, SC = 452, GR = 196;
    private static final float ST_X = 1046, ST_Y = 70, ST_W = 196, ST_H = 600;
    private static final float TOP = 67.1f, BOT = 541.3f, PITCH = 24.259f;
    private static final float[] SW_X = {156.5f, 266.5f};
    private static final float SW_Y = 563, SW_W = 89, SW_H = 137;
    private static final float FIRE_X = -9, FIRE_Y = 558, FIRE = 124;
    private static final float BTN_Y = 582, BTN_W = 98, BTN_H = 75;
    private static final float[] BTN_X = {599, 709, 819};
    private static final int[][] LIT = {{0xBFFFFAC8, 0x59FFEB5A, 0x26FFDC3C}, {0xBFFFE196, 0x59FFA014, 0x26FF8C00}, {0xB3FFAA8C, 0x59FF2814, 0x26FF1400}};
    private static final int[] HALO = {0x52FFE150, 0x52FF9614, 0x52FF2814};
    private static final String[] SND = {"imp_snd_march", "imp_snd_vader", "imp_snd_sidious"};

    private final Host host;
    private final ShotMixer mixer;
    private final Handler h = new Handler(Looper.getMainLooper());
    private final Random rnd = new Random();
    private final Paint img = new Paint(Paint.FILTER_BITMAP_FLAG | Paint.ANTI_ALIAS_FLAG);
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint scr = new Paint(Paint.FILTER_BITMAP_FLAG | Paint.ANTI_ALIAS_FLAG);
    private final Paint txt = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF r = new RectF();
    private final Rect src = new Rect();
    private final Path path = new Path();
    private final Typeface aur;

    private final Bitmap panel, carScope, colCrt, sample, strip, logo, lampOn, lampOff, wOn, wOff, swUpB, swDownB, fire, noise;
    private final Bitmap[] btn = new Bitmap[3];
    private final BitmapShader noiseShader;

    private float s = 1f, ox, oy;
    private boolean statusOk;
    private String statusText = "searching";
    private final long t0 = SystemClock.uptimeMillis();

    // ---- state
    private final boolean[] swUp = {true, true};
    private boolean none;
    private float noneA;              // 0..1, dimming of the screens when both switches are down
    private boolean firePressed, doors;
    private final boolean[] btnPr = new boolean[3];
    private final float[] actA = new float[3];
    private int act = -1;
    private MediaPlayer actMp;
    private float[] ring;             // ring position (scope px), null = find it from the colour
    private int ringFor = -1;
    private long lastTap;

    // ---- live readouts on the car scope
    private static final String GL = "abcdefghijklmnopqrstuvwxyz0123456789";
    private final float[][] slots = {{104, 290}, {302, 190}};
    private final String[] sTxt = {"", ""};
    private final int[] sShown = new int[2], sPh = new int[2], sBl = new int[2];
    private final long[] sT = new long[2];
    private final float[][] lines = {{98, 150, 1}, {96, 200, 1}, {300, 150, -1}, {296, 300, -1}, {96, 334, 1}, {305, 248, -1}};
    private final int[] lPh = new int[6];
    private final long[] lT = new long[6], lT0 = new long[6];
    private final float[] lLen = new float[6], lDy = new float[6];
    private final boolean[] lTick = new boolean[6], lDbl = new boolean[6];
    private float barV = .5f, barTgt = .5f;
    private long barNext, barStep;
    // flicker / grain (renewed 20x a second)
    private long fxT;
    private float fl = 1, carFl, carGrA, colGrA, colFl, stGrA, stFl;
    private float gx, gy, cgx, cgy, sgx, sgy;

    private final Runnable frame = new Runnable() {
        @Override
        public void run() {
            if (getVisibility() != VISIBLE || getWindowToken() == null) return;
            invalidate();
            h.postDelayed(this, 33);
        }
    };

    private final Runnable doorPoll = new Runnable() {
        @Override
        public void run() {
            boolean d = mixer.doorsOn();
            if (d != doors) {
                doors = d;
                host.onDoors(d);
            }
            if (mixer.firing() || doors) h.postDelayed(this, 8);
            else if (doors) {
                doors = false;
                host.onDoors(false);
            }
        }
    };

    private Bitmap bmp(String name) {
        int id = getResources().getIdentifier(name, "drawable", getContext().getPackageName());
        BitmapFactory.Options o = new BitmapFactory.Options();
        o.inScaled = false;
        return BitmapFactory.decodeResource(getResources(), id, o);
    }

    ImperialPanel(Context c, Host host) {
        super(c);
        this.host = host;
        setClickable(true);
        mixer = new ShotMixer(c);
        panel = bmp("imp_panel");
        carScope = bmp("imp_scope_car");
        colCrt = bmp("imp_scope_col_crt");
        sample = bmp("imp_col_sample");
        strip = bmp("imp_strip");
        logo = bmp("imp_logo");
        lampOn = bmp("imp_lamp_on");
        lampOff = bmp("imp_lamp_off");
        wOn = bmp("imp_wlamp_on");
        wOff = bmp("imp_wlamp_off");
        swUpB = bmp("imp_sw_up");
        swDownB = bmp("imp_sw_down");
        fire = bmp("imp_fire");
        for (int i = 0; i < 3; i++) btn[i] = bmp("imp_btn" + i);
        noise = Bitmap.createBitmap(128, 128, Bitmap.Config.ARGB_8888);
        int[] px = new int[128 * 128];
        for (int i = 0; i < px.length; i++) {
            int v = rnd.nextInt(256);
            px[i] = 0xFF000000 | v << 16 | v << 8 | v;
        }
        noise.setPixels(px, 0, 128, 0, 0, 128, 128);
        noiseShader = new BitmapShader(noise, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT);
        Typeface t;
        try {
            t = Typeface.createFromAsset(c.getAssets(), "aurebesh.otf");
        } catch (Exception e) {
            t = Typeface.MONOSPACE;
        }
        aur = t;
        scr.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.SCREEN));
        long now = SystemClock.uptimeMillis();
        for (int i = 0; i < 2; i++) sT[i] = now + rnd.nextInt(2500);
        for (int i = 0; i < 6; i++) lT[i] = now + rnd.nextInt(2500);
        sync();
    }

    // ------------------------------------------------------------------ host side

    void setStatus(boolean ok, String text) {
        statusOk = ok;
        statusText = text;
        invalidate();
    }

    /** Switches follow the app's selection (unless both are down: then nothing is selected here). */
    void sync() {
        if (!none) {
            int sel = host.selected();
            swUp[0] = sel < 0 || sel == 0;
            swUp[1] = sel < 0 || sel == 1;
        }
        invalidate();
    }

    void audio(boolean on) {
        if (on) mixer.start();
        else {
            mixer.fireUp();
            mixer.stop();
            stopAct();
            if (doors) {
                doors = false;
                host.onDoors(false);
            }
        }
    }

    @Override
    protected void onVisibilityChanged(View changed, int vis) {
        super.onVisibilityChanged(changed, vis);
        if (vis == VISIBLE && getVisibility() == VISIBLE) {
            h.removeCallbacks(frame);
            h.post(frame);
            mixer.start();
        } else if (getVisibility() != VISIBLE) {
            audio(false);
        }
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        h.removeCallbacks(frame);
        h.post(frame);
    }

    @Override
    protected void onDetachedFromWindow() {
        h.removeCallbacks(frame);
        audio(false);
        super.onDetachedFromWindow();
    }

    @Override
    protected void onSizeChanged(int w, int hh, int ow, int oh) {
        s = Math.min(w / 1280f, hh / 720f);
        ox = (w - 1280 * s) / 2f;
        oy = (hh - 720 * s) / 2f;
    }

    // ------------------------------------------------------------------ drawing

    private void blit(Canvas c, Bitmap b, float x, float y, float w, float hh, Paint pp) {
        r.set(x, y, x + w, y + hh);
        c.drawBitmap(b, null, r, pp);
    }

    @Override
    protected void onDraw(Canvas c) {
        long now = SystemClock.uptimeMillis();
        float t = (now - t0);
        tickFx(now);
        int target = none ? 1 : 0;
        noneA += (target - noneA) * 0.2f;
        if (Math.abs(target - noneA) < 0.01f) noneA = target;
        for (int i = 0; i < 3; i++) {
            float tg = act == i ? 1 : 0;
            actA[i] += (tg - actA[i]) * 0.17f;
            if (Math.abs(tg - actA[i]) < 0.01f) actA[i] = tg;
        }

        // panel: fills the whole view, the stage sits on it
        float k = Math.max(getWidth() / 1280f, getHeight() / 720f);
        blit(c, panel, (getWidth() - 1280 * k) / 2, (getHeight() - 720 * k) / 2, 1280 * k, 720 * k, img);
        c.save();
        c.translate(ox, oy);
        c.scale(s, s);
        blit(c, panel, 0, 0, 1280, 720, img);
        drawLines(c);

        // header
        blit(c, logo, 18, 45, 70, 70, img);
        boolean lampLit = !statusOk || (t % 1400) < 770;
        blit(c, lampLit ? lampOn : lampOff, 233, 51, 58, 58, img);
        drawStatus(c);
        blit(c, (t % 2400) < 1200 ? wOn : wOff, 979, 51, 58, 58, img);

        drawCarScope(c, t, now);
        drawColScope(c, t);
        drawStrip(c);
        for (int i = 0; i < 2; i++) drawSwitch(c, i);
        drawFire(c);
        for (int i = 0; i < 3; i++) drawButton(c, i);
        c.restore();
    }

    private void drawLines(Canvas c) {
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(1.6f);
        p.setStrokeJoin(Paint.Join.MITER);
        p.setShader(null);
        p.clearShadowLayer();
        p.setColor(0x9EE2E6EA);
        poly(c, 140, 586, 156, 570, 372, 570, 372, 696, 358, 710, 140, 710);
        poly(c, 585, 576, 915, 576, 931, 592, 931, 669, 585, 669);
        c.drawLine(372, 684, 585, 684, p);
        path.reset();
        path.moveTo(372, 691);
        path.lineTo(540, 691);
        path.lineTo(548, 699);
        path.lineTo(585, 699);
        c.drawPath(path, p);
        c.drawLine(520, 80, 968, 80, p);
        c.drawLine(520, 86, 700, 86, p);
        p.setStyle(Paint.Style.FILL);
        p.setColor(0xBFE2E6EA);
        c.drawCircle(520, 80, 2.6f, p);
        c.drawCircle(372, 684, 2.4f, p);
        p.setStyle(Paint.Style.STROKE);
        p.setColor(0xD9E0412C);
        poly(c, 518, 586, 534, 570, 980, 570, 1000, 590, 1000, 690, 540, 690, 518, 668);
        c.drawCircle(53, 620, 70, p);
        c.drawLine(123, 620, 140, 620, p);
        p.setStyle(Paint.Style.FILL);
    }

    private void poly(Canvas c, float... xy) {
        path.reset();
        path.moveTo(xy[0], xy[1]);
        for (int i = 2; i < xy.length; i += 2) path.lineTo(xy[i], xy[i + 1]);
        path.close();
        c.drawPath(path, p);
    }

    private void drawStatus(Canvas c) {
        txt.setTypeface(aur);
        txt.setTextSize(24);
        txt.setTextAlign(Paint.Align.LEFT);
        txt.setLetterSpacing(1f / 24f);
        Paint.FontMetrics fm = txt.getFontMetrics();
        float y = 64 + (-fm.ascent);
        txt.setColor(0xFFFF3B30);
        txt.setShadowLayer(14, 0, 0, 0x80FF281E);
        c.drawText(statusText, 296, y, txt);
        txt.setShadowLayer(6, 0, 0, 0xCCFF3B30);
        c.drawText(statusText, 296, y, txt);
        txt.clearShadowLayer();
        txt.setLetterSpacing(0);
    }

    private void tickFx(long now) {
        if (now - fxT < 50) return;
        fxT = now;
        fl = .948f + rnd.nextFloat() * .052f;
        carFl = rnd.nextFloat() * .028f;
        carGrA = (.04f + rnd.nextFloat() * .03f) * .52f;
        colGrA = (.06f + rnd.nextFloat() * .05f) * .52f;
        colFl = rnd.nextFloat() * .016f;
        stGrA = .028f + rnd.nextFloat() * .024f;
        stFl = rnd.nextFloat() * .024f;
        gx = -rnd.nextFloat() * 60;
        gy = -rnd.nextFloat() * 60;
        cgx = -rnd.nextFloat() * 60;
        cgy = -rnd.nextFloat() * 60;
        sgx = rnd.nextFloat() * 128;
        sgy = rnd.nextFloat() * 128;
        // readouts: type in, hold, blink twice, gone, new text
        for (int i = 0; i < 2; i++) {
            if (now < sT[i]) continue;
            switch (sPh[i]) {
                case 0: { // wait -> new text
                    int n = 3 + rnd.nextInt(5);
                    StringBuilder b = new StringBuilder();
                    for (int j = 0; j < n; j++) b.append(GL.charAt(rnd.nextInt(GL.length())));
                    if (rnd.nextFloat() < .4f && n > 3) b.insert(2, ' ');
                    sTxt[i] = b.toString();
                    sShown[i] = 0;
                    sPh[i] = 1;
                    sT[i] = now;
                    break;
                }
                case 1:
                    sShown[i]++;
                    sT[i] = now + 45 + rnd.nextInt(65);
                    if (sShown[i] >= sTxt[i].length()) {
                        sPh[i] = 2;
                        sT[i] = now + 1400 + rnd.nextInt(2800);
                    }
                    break;
                case 2:
                    sPh[i] = 3;
                    sBl[i] = 0;
                    sT[i] = now;
                    break;
                default:
                    sBl[i]++;
                    sT[i] = now + 90;
                    if (sBl[i] > 5) {
                        sPh[i] = 0;
                        sShown[i] = 0;
                        sT[i] = now + 300 + rnd.nextInt(1900);
                    }
            }
        }
        for (int i = 0; i < 6; i++) {
            if (now < lT[i]) continue;
            if (lPh[i] == 0) {
                lLen[i] = 18 + rnd.nextFloat() * 34;
                lTick[i] = rnd.nextFloat() < .6f;
                lDbl[i] = rnd.nextFloat() < .3f;
                lDy[i] = (int) (rnd.nextFloat() * 10 - 5);
                lPh[i] = 1;
                lT0[i] = now;
                lT[i] = now + 320;
            } else if (lPh[i] == 1) {
                lPh[i] = 2;
                lT[i] = now + 1200 + rnd.nextInt(2600);
            } else if (lPh[i] == 2) {
                lPh[i] = 3;
                lT0[i] = now;
                lT[i] = now + 260;
            } else {
                lPh[i] = 0;
                lT[i] = now + 400 + rnd.nextInt(2000);
            }
        }
        if (now > barNext) {
            barTgt = rnd.nextFloat() < .2f ? 1f : .08f + rnd.nextFloat() * .87f;
            barNext = now + 1200 + rnd.nextInt(2600);
        }
        if (now > barStep) {
            barStep = now + 70;
            float d = barTgt - barV;
            if (Math.abs(d) > .03f) barV += Math.signum(d) * .0625f;
        }
    }

    private void scan(Canvas c, float t) {
        float ph = (t % 2600f) / 2600f;
        float y = 26 - 80 + 560 * ph;
        p.setShader(new LinearGradient(0, y, 0, y + 70, new int[]{0x0096B4FF, 0x0F96B4FF, 0x0096B4FF}, null, Shader.TileMode.CLAMP));
        c.drawRect(26, y, 426, y + 70, p);
        p.setShader(null);
    }

    private void grain(Canvas c, float a, float dx, float dy) {
        scr.setAlpha(Math.round(a * 255));
        r.set(dx, dy, dx + 580, dy + 580);
        c.drawBitmap(noise, null, r, scr);
        scr.setAlpha(255);
    }

    private void drawCarScope(Canvas c, float t, long now) {
        c.save();
        c.translate(CAR_X, SC_Y);
        blit(c, carScope, 0, 0, SC, SC, img);
        // readouts (pale blue Aurebesh)
        txt.setTypeface(aur);
        txt.setTextSize(11);
        txt.setTextAlign(Paint.Align.LEFT);
        txt.setColor(0xFF8FD0FF);
        txt.setAlpha(Math.round(fl * 255));
        txt.setShadowLayer(6, 0, 0, 0xFF8FD0FF);
        Paint.FontMetrics fm = txt.getFontMetrics();
        float mid = -(fm.ascent + fm.descent) / 2;
        for (int i = 0; i < 2; i++) {
            boolean vis = sPh[i] == 3 ? sBl[i] % 2 == 0 : sShown[i] > 0;
            if (!vis) continue;
            String str = sTxt[i].substring(0, Math.min(sShown[i], sTxt[i].length()));
            c.drawText(str, slots[i][0], slots[i][1] + mid, txt);
            if (sPh[i] == 1) {
                float w = txt.measureText(str);
                r.set(slots[i][0] + w + 2, slots[i][1] - 4, slots[i][0] + w + 7, slots[i][1] + 4);
                c.drawRect(r, txt);
            }
        }
        txt.clearShadowLayer();
        // thin lines drawing in and out
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(.8f);
        p.setColor(0xFF8FD0FF);
        p.setAlpha(Math.round(fl * 255));
        p.setShadowLayer(4, 0, 0, 0xFF6FB8FF);
        for (int i = 0; i < 6; i++) {
            if (lPh[i] == 0) continue;
            float a, b;
            if (lPh[i] == 1) {
                a = 0;
                b = Math.min(1, (now - lT0[i]) / 320f);
            } else if (lPh[i] == 2) {
                a = 0;
                b = 1;
            } else {
                a = Math.min(1, (now - lT0[i]) / 260f);
                b = 1;
            }
            float x = lines[i][0], d = lines[i][2], y = lines[i][1] + lDy[i] + .5f;
            float x0 = x + d * lLen[i] * a, x1 = x + d * lLen[i] * b;
            c.drawLine(x0, y, x1, y, p);
            if (lDbl[i]) c.drawLine(x0, y + 3, x + d * lLen[i] * b * .6f, y + 3, p);
            if (lTick[i] && lPh[i] == 2) c.drawLine(x1, y - 3, x1, y + 3, p);
        }
        p.clearShadowLayer();
        p.setStyle(Paint.Style.FILL);
        // progress bar (digital steps)
        p.setColor(0xFF07090C);
        c.drawRect(273.2f, 331.8f, 273.2f + 54.6f, 331.8f + 5.4f, p);
        p.setColor(0xFFC8E8FF);
        p.setAlpha(Math.round(fl * 255));
        p.setShadowLayer(5, 0, 0, 0xFF6FB8FF);
        c.drawRect(273.6f, 332.6f, 273.6f + Math.max(1, 53.8f * barV), 332.6f + 3.6f, p);
        p.clearShadowLayer();
        p.setAlpha(255);
        // CRT life: grain, flicker, scan band (inside the glass only)
        c.save();
        path.reset();
        path.addCircle(226, 226, GR, Path.Direction.CW);
        c.clipPath(path);
        if (noneA < 1) {
            grain(c, carGrA * (1 - noneA), gx, gy);
            scr.setColor(0xFFFFFFFF);
            scr.setAlpha(Math.round(carFl * 255 * (1 - noneA)));
            c.drawCircle(226, 226, GR, scr);
            scr.setAlpha(255);
        }
        c.restore();
        c.save();
        path.reset();
        path.addCircle(226, 226, 200, Path.Direction.CW);
        c.clipPath(path);
        scan(c, t);
        c.restore();
        c.restore();
    }

    private void drawColScope(Canvas c, float t) {
        c.save();
        c.translate(COL_X, SC_Y);
        blit(c, colCrt, 0, 0, SC, SC, img);
        if (noneA < 1) {
            c.save();
            path.reset();
            path.addCircle(226, 226, GR, Path.Direction.CW);
            c.clipPath(path);
            float k = 1 - noneA;
            grain(c, colGrA * k, cgx, cgy);
            float by = ((t / 22f) % 560f) - 80;
            scr.setShader(new LinearGradient(0, by, 0, by + 70, new int[]{0x00FFFFFF, 0x09FFFFFF, 0x00FFFFFF}, null, Shader.TileMode.CLAMP));
            scr.setAlpha(Math.round(255 * k));
            c.drawRect(0, by, 452, by + 70, scr);
            scr.setShader(null);
            scr.setColor(0xFFFFFFFF);
            scr.setAlpha(Math.round(colFl * 255 * k));
            c.drawRect(0, 0, 452, 452, scr);
            scr.setAlpha(255);
            c.restore();
            c.save();
            path.reset();
            path.addCircle(226, 226, 200, Path.Direction.CW);
            c.clipPath(path);
            scan(c, t + 1300);
            c.restore();
        }
        // ring
        float[] rp = ringPos();
        if (rp != null) {
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(4);
            p.setColor(0xFFFFFFFF);
            p.setShadowLayer(8, 0, 0, 0xB3000000);
            c.drawCircle(rp[0], rp[1], 15, p);
            p.clearShadowLayer();
            p.setStyle(Paint.Style.FILL);
        }
        if (noneA > 0) {
            p.setColor(0x9E000000);
            p.setAlpha(Math.round(0x9E * noneA));
            c.drawCircle(226, 226, GR, p);
            p.setAlpha(255);
        }
        c.restore();
    }

    private void drawStrip(Canvas c) {
        c.save();
        c.translate(ST_X, ST_Y);
        blit(c, strip, 0, 0, ST_W, ST_H, img);
        int n = (int) Math.ceil(host.zoneBrightness() / 5f);
        if (n < 1) n = 1;
        for (int i = 0; i < 20 - n; i++) {
            float y = TOP - 5.5f + i * PITCH;
            p.setColor(0xFF15171A);
            c.drawRect(56, y, 56 + 79, y + 24.3f, p);
            p.setColor(0xFF1B1E22);
            c.drawRect(63, y + 5.5f, 63 + 65, y + 5.5f + 13.2f, p);
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(1);
            p.setColor(0x08FFFFFF);
            c.drawRect(63.5f, y + 6f, 63 + 64.5f, y + 5.5f + 12.7f, p);
            p.setStyle(Paint.Style.FILL);
        }
        r.set(14, 15, ST_W - 14, ST_H - 15);
        if (noneA < 1) {
            float k = 1 - noneA;
            Matrix m = new Matrix();
            m.setTranslate(sgx, sgy);
            noiseShader.setLocalMatrix(m);
            scr.setShader(noiseShader);
            scr.setAlpha(Math.round(stGrA * 255 * k));
            c.drawRoundRect(r, 11, 11, scr);
            scr.setShader(null);
            scr.setColor(0xFFFFFFFF);
            scr.setAlpha(Math.round(stFl * 255 * k));
            c.drawRoundRect(r, 11, 11, scr);
            scr.setAlpha(255);
        }
        if (noneA > 0) {
            r.set(12, 13, ST_W - 12, ST_H - 13);
            p.setColor(0xFF000000);
            p.setAlpha(Math.round(0x9E * noneA));
            c.drawRoundRect(r, 12, 12, p);
            p.setAlpha(255);
        }
        c.restore();
    }

    private void drawSwitch(Canvas c, int i) {
        float x = SW_X[i];
        blit(c, swUp[i] ? swUpB : swDownB, x, SW_Y, SW_W, SW_H, img);
        if (!swUp[i]) return;
        float cx = x + 44.2f, cy = SW_Y + 19.8f;
        scr.setShader(new RadialGradient(cx, cy, 75, new int[]{0xE6FFC850, 0x66FFA028, 0x24FF8C14, 0x00FF8200},
                new float[]{0f, .22f / .68f, .45f / .68f, 1f}, Shader.TileMode.CLAMP));
        c.drawCircle(cx, cy, 75, scr);
        scr.setShader(new RadialGradient(cx, cy, 16, new int[]{0xFFFFFFFF, 0xFFFFF4C0, 0xFFFFD060, 0xCCFFAA1E, 0x00FF8C00},
                new float[]{0f, .25f / .75f, .45f / .75f, .6f / .75f, 1f}, Shader.TileMode.CLAMP));
        c.drawCircle(cx, cy, 16, scr);
        scr.setShader(null);
    }

    private static ColorMatrixColorFilter light(float bright, float sat) {
        ColorMatrix m = new ColorMatrix();
        m.setSaturation(sat);
        ColorMatrix b = new ColorMatrix();
        b.setScale(bright, bright, bright, 1);
        m.postConcat(b);
        return new ColorMatrixColorFilter(m);
    }

    private void drawFire(Canvas c) {
        blit(c, fire, FIRE_X, FIRE_Y, FIRE, FIRE, img);
        float cx = FIRE_X + FIRE * .497f, cy = FIRE_Y + FIRE * .498f;
        float k = firePressed ? 1.31f : 1.36f;
        c.save();
        c.translate(cx, cy);
        c.scale(k, k);
        c.translate(-cx, -cy);
        path.reset();
        path.addCircle(cx, cy, FIRE * .28f, Path.Direction.CW);
        c.clipPath(path);
        Paint f = new Paint(img);
        if (firePressed) f.setColorFilter(light(1.22f, 1f));
        blit(c, fire, FIRE_X, FIRE_Y, FIRE, FIRE, f);
        c.restore();
        // dark lip where the big button meets the casing
        p.setStyle(Paint.Style.STROKE);
        p.setColor(0x33000000);
        p.setStrokeWidth(7);
        c.drawCircle(cx, cy, FIRE * .4f + 1, p);
        p.setColor(0x8C000000);
        p.setStrokeWidth(2);
        c.drawCircle(cx, cy, FIRE * .4f, p);
        p.setStyle(Paint.Style.FILL);
    }

    private void drawButton(Canvas c, int i) {
        float x = BTN_X[i], y = BTN_Y;
        blit(c, btn[i], x, y, BTN_W, BTN_H, img);
        float fl0 = x + 9.5f, ft = y + 10.5f, fr = x + 87.5f, fb = y + 65.5f;
        float a = actA[i];
        c.save();
        r.set(fl0, ft, fr, fb);
        c.clipRect(r);
        if (btnPr[i]) {
            c.translate(0, 1);
            c.scale(.985f, .985f, (fl0 + fr) / 2, (ft + fb) / 2);
        }
        Paint f = new Paint(img);
        float br = btnPr[i] ? .72f : 1f;
        br *= 1 + .35f * a;
        if (br != 1f || a > 0) f.setColorFilter(light(br, 1 + .25f * a));
        blit(c, btn[i], x, y, BTN_W, BTN_H, f);
        c.restore();
        if (a > 0) {
            // lit insert
            float cx = (fl0 + fr) / 2, cy = ft + (fb - ft) * .45f, rad = (float) Math.hypot(fr - fl0, fb - ft) / 2;
            scr.setShader(new RadialGradient(cx, cy, rad, LIT[i], new float[]{0f, .6f, 1f}, Shader.TileMode.CLAMP));
            scr.setAlpha(Math.round(255 * a));
            r.set(fl0, ft, fr, fb);
            c.drawRoundRect(r, 2, 2, scr);
            // halo on the panel
            float hx = x + BTN_W / 2, hy = y + BTN_H / 2;
            c.save();
            c.scale(1, .85f, hx, hy);
            scr.setShader(new RadialGradient(hx, hy, BTN_W * .75f, new int[]{HALO[i], 0x00000000}, null, Shader.TileMode.CLAMP));
            c.drawCircle(hx, hy, BTN_W * .75f, scr);
            c.restore();
            scr.setShader(null);
            scr.setAlpha(255);
        }
        if (btnPr[i]) {
            p.setStyle(Paint.Style.STROKE);
            p.setColor(0x80000000);
            p.setStrokeWidth(4);
            r.set(fl0 + 1, ft + 1.5f, fr - 1, fb - 1);
            c.drawRect(r, p);
            p.setColor(0x59000000);
            p.setStrokeWidth(2);
            r.set(fl0 + 3, ft + 4, fr - 3, fb - 3);
            c.drawRect(r, p);
            p.setStyle(Paint.Style.FILL);
        }
    }

    // ------------------------------------------------------------------ colour scope helpers

    private int pick(float x, float y) {
        int px = Math.max(0, Math.min(112, Math.round(x * 113 / 452f)));
        int py = Math.max(0, Math.min(112, Math.round(y * 113 / 452f)));
        int c = sample.getPixel(px, py);
        int r0 = c >> 16 & 255, g0 = c >> 8 & 255, b0 = c & 255;
        int m = Math.max(1, Math.max(r0, Math.max(g0, b0)));
        return (r0 * 255 / m) << 16 | (g0 * 255 / m) << 8 | (b0 * 255 / m);
    }

    private float[] ringPos() {
        if (ring != null) return ring;
        int col = host.zoneColor() & 0xFFFFFF;
        if (col == ringFor && ringCache != null) return ringCache;
        int r0 = col >> 16 & 255, g0 = col >> 8 & 255, b0 = col & 255;
        float lim = GR * .94f * 113 / 452f, best = Float.MAX_VALUE;
        int bx = 56, by = 56;
        for (int y = 0; y < 113; y++)
            for (int x = 0; x < 113; x++) {
                float dx = x - 56.5f, dy = y - 56.5f;
                if (dx * dx + dy * dy > lim * lim) continue;
                int c = sample.getPixel(x, y);
                int rr = c >> 16 & 255, gg = c >> 8 & 255, bb = c & 255;
                int m = Math.max(1, Math.max(rr, Math.max(gg, bb)));
                float e = sq(rr * 255f / m - r0) + sq(gg * 255f / m - g0) + sq(bb * 255f / m - b0);
                if (e < best) {
                    best = e;
                    bx = x;
                    by = y;
                }
            }
        ringFor = col;
        ringCache = new float[]{bx * 452f / 113, by * 452f / 113};
        return ringCache;
    }

    private float[] ringCache;

    private static float sq(float v) {
        return v * v;
    }

    // ------------------------------------------------------------------ sound buttons

    private void startAct(int i) {
        stopAct();
        act = i;
        int id = getResources().getIdentifier(SND[i], "raw", getContext().getPackageName());
        if (id != 0) {
            try {
                actMp = MediaPlayer.create(getContext(), id);
                actMp.setOnCompletionListener(mp -> {
                    if (actMp == mp) stopAct();
                });
                actMp.start();
                return;
            } catch (Exception ignored) {
                actMp = null;
            }
        }
        h.postDelayed(actEnd, 4000); // no sound yet: glow for 4 s
    }

    private final Runnable actEnd = this::stopAct;

    private void stopAct() {
        h.removeCallbacks(actEnd);
        if (actMp != null) {
            try {
                actMp.stop();
                actMp.release();
            } catch (Exception ignored) {
            }
            actMp = null;
        }
        act = -1;
        invalidate();
    }

    // ------------------------------------------------------------------ touch

    private static final int T_NONE = 0, T_GEAR = 1, T_SW = 2, T_FIRE = 3, T_BTN = 4, T_COL = 5, T_STRIP = 6;
    private int tKind, tIdx;
    private float tY0;
    private boolean tDone;

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        float x = (e.getX() - ox) / s, y = (e.getY() - oy) / s;
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN: {
                mixer.start();
                tKind = T_NONE;
                tDone = false;
                if (x >= 970 && x <= 1046 && y >= 42 && y <= 118) tKind = T_GEAR;
                for (int i = 0; i < 2; i++)
                    if (x >= SW_X[i] && x <= SW_X[i] + SW_W && y >= SW_Y && y <= SW_Y + SW_H) {
                        tKind = T_SW;
                        tIdx = i;
                        tY0 = y;
                    }
                if (Math.hypot(x - 53, y - 620) <= 62) {
                    tKind = T_FIRE;
                    firePressed = true;
                    mixer.fireDown();
                    h.removeCallbacks(doorPoll);
                    h.post(doorPoll);
                }
                for (int i = 0; i < 3; i++)
                    if (x >= BTN_X[i] && x <= BTN_X[i] + BTN_W && y >= BTN_Y && y <= BTN_Y + BTN_H) {
                        tKind = T_BTN;
                        tIdx = i;
                        btnPr[i] = true;
                    }
                if (!none && Math.hypot(x - (COL_X + 226), y - (SC_Y + 226)) <= GR + 10) {
                    tKind = T_COL;
                    long now = SystemClock.uptimeMillis();
                    if (now - lastTap < 300) {
                        lastTap = 0;
                        ring = null;
                        host.onColor(0xFFFFFF, true);
                        ringFor = 0xFFFFFF;
                        ringCache = new float[]{226, 226};
                        tDone = true;
                    } else {
                        lastTap = now;
                        colorAt(x, y, false);
                    }
                }
                if (!none && x >= ST_X && x <= ST_X + ST_W && y >= ST_Y && y <= ST_Y + ST_H) {
                    tKind = T_STRIP;
                    brightnessAt(y, false);
                }
                invalidate();
                return true;
            }
            case MotionEvent.ACTION_MOVE:
                if (tKind == T_SW && !tDone) {
                    float dy = y - tY0;
                    if (dy < -22 && !swUp[tIdx]) flip(tIdx, true);
                    else if (dy > 22 && swUp[tIdx]) flip(tIdx, false);
                } else if (tKind == T_COL && !tDone) colorAt(x, y, false);
                else if (tKind == T_STRIP) brightnessAt(y, false);
                return true;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL: {
                boolean up = e.getActionMasked() == MotionEvent.ACTION_UP;
                if (tKind == T_FIRE) {
                    firePressed = false;
                    mixer.fireUp();
                } else if (tKind == T_BTN) {
                    btnPr[tIdx] = false;
                    if (up) {
                        if (act == tIdx) stopAct();
                        else startAct(tIdx);
                    }
                } else if (tKind == T_GEAR && up) host.onGear();
                else if (tKind == T_COL && !tDone) colorAt(x, y, true);
                else if (tKind == T_STRIP) brightnessAt(y, true);
                tKind = T_NONE;
                invalidate();
                return true;
            }
        }
        return true;
    }

    private void flip(int i, boolean up) {
        tDone = true;
        swUp[i] = up;
        mixer.play(up ? ShotMixer.CLICK_UP : ShotMixer.CLICK_DOWN);
        none = !swUp[0] && !swUp[1];
        if (!none) {
            int want = swUp[0] && swUp[1] ? -1 : swUp[0] ? 0 : 1;
            if (want != host.selected()) host.onSelect(want);
        }
        invalidate();
    }

    private void colorAt(float x, float y, boolean done) {
        float lx = x - COL_X, ly = y - SC_Y, dx = lx - 226, dy = ly - 226, d = (float) Math.hypot(dx, dy), lim = GR * .94f;
        if (d > lim) {
            lx = 226 + dx * lim / d;
            ly = 226 + dy * lim / d;
        }
        ring = new float[]{lx, ly};
        host.onColor(pick(lx, ly), done);
        if (done) ring = null;
        if (done) {
            ringFor = host.zoneColor() & 0xFFFFFF;
            ringCache = new float[]{lx, ly};
        }
    }

    private void brightnessAt(float y, boolean done) {
        float ly = y - ST_Y;
        float v = (BOT - ly) / (BOT - TOP) * 100;
        int b = (int) (Math.ceil(v / 5) * 5);
        b = Math.max(5, Math.min(100, b));
        host.onBrightness(b, done);
    }
}
