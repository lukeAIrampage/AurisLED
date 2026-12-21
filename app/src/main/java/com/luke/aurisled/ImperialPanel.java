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
import android.view.ViewGroup;
import android.view.Surface;
import android.view.TextureView;
import android.widget.FrameLayout;

import java.util.Random;

/**
 * IMPERIAL TIE skin: Bobas' cockpit panel. Same layout and behaviour as the preview, in its own 1280x720 design
 * space, scaled to the app and centred.
 *
 *  - car scope (animated pale-blue readouts, thin lines, progress bar, grain, scan band)
 *  - colour scope (CRT picture; the colour is read from the clean picture, at full brightness; double tap = white)
 *  - brightness CRT: 20 blocks, 5 % each, one block at a time
 *  - DESKA / NOGI toggle switches: flipped by a short vertical swipe; they power their zone on / off,
 *    and the wheel works on the zones that are on (both up = ALL, both down = nothing)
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
        void onPower(int index, boolean on);   // flip switch: zone 0 = DESKA (with the doors), 1 = NOGI
        void onTransmission(boolean on);
        void onEgg();       // red button: dash, then doors go white, feet red; off = your colours back
    }

    // ---- layout (design px; the radio gives the app the full 1280x720, its top bar is hidden)
    private static final float CAR_X = 45, COL_X = 542, SC_Y = 102, SC = 452, GR = 188, GCX = 225.5f, GCY = 227.2f;   // glass of the photographed colour scope
    private static final float ST_X = 1039, ST_Y = 70, ST_W = 196, ST_H = 600;
    private static final float TOP = 67.1f, BOT = 541.3f, PITCH = 24.259f;
    private static final float[] SW_X = {171.5f, 281.5f};
    private static final float SW_Y = 563, SW_W = 89, SW_H = 137;
    private static final float FIRE_X = 19, FIRE_Y = 558, FIRE = 124;
    private static final float BTN_Y = 582, BTN_W = 98, BTN_H = 75;
    private static final float[] BTN_X = {609, 719, 829};
    private static final String[] SND = {"imp_snd_march2", "imp_snd_vader_loop", "imp_snd_sidious"};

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

    // ---- the photographed panel: everything off + light layers (added) + patches (switch down, buttons pressed, unlit gauge)
    private static final String[] LAY = {"l_deska", "l_nogi", "l_btn0", "l_btn1", "l_btn2", "fire_weak", "fire_strong", "l_status", "l_settings",
            "sw0_down", "sw1_down", "btn0_pr", "btn1_pr", "btn2_pr", "gauge_off", "l_blaster"};
    private static final int[][] LR = {{62, 468, 296, 244}, {173, 468, 285, 244}, {474, 440, 375, 276}, {579, 478, 368, 228}, {677, 439, 401, 281},
            {34, 456, 209, 256}, {0, 449, 255, 271}, {217, 12, 124, 112}, {931, 0, 135, 128},
            {161, 561, 99, 123}, {273, 561, 99, 123}, {605, 578, 103, 84}, {716, 578, 102, 84}, {827, 578, 103, 84}, {1090, 124, 87, 504}, {0, 0, 1280, 720}};
    private static final int L_DESKA = 0, L_NOGI = 1, L_BTN = 2, L_FIRE = 5, L_FIRE_PR = 6, L_STATUS = 7, L_SETTINGS = 8, P_SW = 9, P_BTN = 11, P_GAUGE = 14, L_BLASTER = 15;
    private static final float G_TOP = 137.64f, G_PITCH = 24.191f;
    private final Bitmap base, sample, noise;
    private final Bitmap[] lay = new Bitmap[LAY.length];
    private final Paint add = new Paint(Paint.FILTER_BITMAP_FLAG);
    private final float[] fireA = {1, 0};
    private final float[] ledA = {1, 1};
    // hologram "about" card (tap the Empire emblem): 0 = hidden
    private long holoIn, holoOut;   // switch LEDs: warm up gently when flipped up
    // status window: Aurebesh that now and then scrambles; while connected it swaps "connection" <-> "established"
    private String[] stWords = {"searching"};
    private int stWi;
    private String stShown = "searching", stFrom = "", stTo = "searching";
    private long stT0, stDur, stNext = SystemClock.uptimeMillis() + 3000;
    private final BitmapShader noiseShader;

    private float s = 1f, ox, oy;
    private boolean statusOk;
    private String statusText = "searching";
    private final long t0 = SystemClock.uptimeMillis();

    // ---- red button: the Emperor's transmission (Bobas' PALP_CHAT edit) in the colour scope
    private static final long PRE = 450;                                     // the wheel fades to black (and back) in this time
    private static final float EZV = 1.156f, ESR = 195, EOX = 6, EOY = -9;   // clip size, screen radius, face centred
    private TextureView tv;
    private MediaPlayer emp;

    /** Where the Emperor's video is (ms), or -1 when it is not playing: the LEDs breathe with it. */
    int holoPosMs() {
        try {
            return emp != null && emp.isPlaying() ? emp.getCurrentPosition() : -1;
        } catch (IllegalStateException e) {
            return -1;
        }
    }
    private Bitmap empFrame, glassB;
    private boolean wheelOff, empPlaying;
    private long empT0, empReveal, empStopT, holoLast;
    private float holoA, vidA, empVol0;
    private boolean rbOn;                                   // red button: was in the slow transmission blink
    private long rbEnd = -100000;                           // when that blink finished (call-waiting blink counts from here)
    private final Paint vidP = new Paint(Paint.FILTER_BITMAP_FLAG);
    private final Paint fx = new Paint(Paint.ANTI_ALIAS_FLAG);

    // ---- state
    private final boolean[] swUp = {true, true};
    private boolean none;
    private float noneA;              // 0..1, dimming of the screens when both switches are down
    private boolean firePressed, doors;
    private final boolean[] btnPr = new boolean[3];
    private final float[] actA = new float[3];
    // sound buttons run on their own: yellow + amber can play together, red (the Emperor) cancels both and they cancel him
    private final boolean[] act = new boolean[3];
    private final MediaPlayer[] actMp = new MediaPlayer[3];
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
        base = bmp("imp2_base5");
        sample = bmp("imp2_col_sample4");
        for (int i = 0; i < LAY.length; i++) lay[i] = bmp("imp2_" + LAY[i]);
        add.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.ADD));
        glassB = bmp("imp_holo_glass");
        vidP.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.ADD));
        {   // the clip a little brighter (x1.35) with a touch more contrast (x1.06)
            float k = 1.1f * 1.03f, o = 255 * 1.1f * (-0.015f);   // the boost on the Emperor: +10 % brightness, +3 % contrast
            vidP.setColorFilter(new ColorMatrixColorFilter(new ColorMatrix(new float[]{k, 0, 0, 0, o, 0, k, 0, 0, o, 0, 0, k, 0, o, 0, 0, 0, 1, 0})));
        }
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
        String[] w = ok ? new String[]{"connection", "established"} : new String[]{text};
        if (!java.util.Arrays.equals(w, stWords)) {
            stWords = w;
            stWi = 0;
            stGo(w[0], 520);
            stNext = SystemClock.uptimeMillis() + 3000;
        }
        invalidate();
    }

    private void stGo(String to, long dur) {
        stFrom = stShown;
        stTo = to;
        stT0 = SystemClock.uptimeMillis();
        stDur = dur;
    }

    private void stTick(long now) {
        if (stDur > 0) {
            float k = Math.min(1, (now - stT0) / (float) stDur);
            int n = Math.max(stFrom.length(), stTo.length()), fix = (int) (k * n * 1.15f);
            StringBuilder o = new StringBuilder();
            for (int i = 0; i < n; i++) {
                char c = i < stTo.length() ? stTo.charAt(i) : 0;
                if (i < fix) {
                    if (c != 0) o.append(c);
                } else if (c == ' ' || (c == 0 && k > .6f)) {
                    if (c != 0) o.append(c);
                } else o.append((char) ('a' + rnd.nextInt(26)));
            }
            stShown = o.toString();
            if (k >= 1) {
                stShown = stTo;
                stDur = 0;
            }
            return;
        }
        if (now > stNext) {
            if (stWords.length > 1 && rnd.nextFloat() < .65f) {
                stWi = (stWi + 1) % stWords.length;
                stGo(stWords[stWi], 520);
            } else stGo(stWords[stWi], 300);   // just a scramble, same word back
            stNext = now + 2600 + rnd.nextInt(4400);
        }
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
            stopAllButtons();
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
        if (tv == null && getParent() instanceof ViewGroup) {
            tv = new TextureView(getContext());
            ((ViewGroup) getParent()).addView(tv, 0, new FrameLayout.LayoutParams(480, 480));
            tv.setSurfaceTextureListener(new TextureView.SurfaceTextureListener() {
                @Override
                public void onSurfaceTextureAvailable(android.graphics.SurfaceTexture st, int w, int hh) {
                    h.postDelayed(ImperialPanel.this::empPrep, 1500);
                }

                @Override
                public void onSurfaceTextureSizeChanged(android.graphics.SurfaceTexture st, int w, int hh) {
                }

                @Override
                public boolean onSurfaceTextureDestroyed(android.graphics.SurfaceTexture st) {
                    releaseEmp();
                    return true;
                }

                @Override
                public void onSurfaceTextureUpdated(android.graphics.SurfaceTexture st) {
                }
            });
        }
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
            float tg = act[i] ? 1 : 0;
            actA[i] += (tg - actA[i]) * 0.17f;
            if (Math.abs(tg - actA[i]) < 0.01f) actA[i] = tg;
        }

        for (int i = 0; i < 2; i++) {
            float tg = (i == 0) != firePressed ? 1 : 0;
            if (i == 0 && liveT >= 0) {   // launch: the fire button heats up slowly
                float k = Math.max(0, Math.min(1, (now - liveT - 500) / 2200f));
                tg *= k * k * (3 - 2 * k);
            }
            fireA[i] += (tg - fireA[i]) * 0.5f;
        }

        // anything outside the 1280x720 stage stays plain black (no second, enlarged copy of the panel peeking out at the edges)
        c.drawColor(0xFF000000);
        c.save();
        c.translate(ox, oy);
        c.scale(s, s);
        blit(c, base, 0, 0, 1280, 720, img);
        // physical states: switches down, buttons pressed, unlit gauge blocks
        for (int i = 0; i < 2; i++) if (!swUp[i]) patch(c, P_SW + i);
        for (int i = 0; i < 3; i++) if (btnPr[i]) patch(c, P_BTN + i);
        int n = Math.max(1, (int) Math.ceil(host.zoneBrightness() / 5f));
        if (liveT >= 0) n = Math.min(n, Math.max(0, Math.min(20, (int) ((now - liveT - 650) / 22))));   // launch: the bars fill up from the bottom
        if (n < 20) {
            c.save();
            c.clipRect(0, 0, 1280, G_TOP - 5.4f + (20 - n) * G_PITCH);
            patch(c, P_GAUGE);
            c.restore();
        }
        // lights: each one adds its own glow and reflections, and takes them away again when it goes off
        for (int i = 0; i < 2; i++) {
            if (!swUp[i]) ledA[i] = 0;                       // flipped down: off at once
            else ledA[i] += (1 - ledA[i]) * 0.11f;           // flipped up: the switch LED warms up over ~0.5 s
            if (ledA[i] > .995f) ledA[i] = 1;
        }
        light(c, L_DESKA, ledA[0] * ledA[0]);
        light(c, L_NOGI, ledA[1] * ledA[1]);
        for (int i = 0; i < 2; i++) light(c, L_BTN + i, actA[i]);
        boolean diodes = liveT < 0 || now - liveT > 1150;   // launch: the diodes start blinking last
        light(c, L_BTN + 2, diodes ? redButton(now) : 0);
        light(c, L_FIRE, fireA[0]);
        light(c, L_FIRE_PR, fireA[1]);
        if (diodes) {
            light(c, L_STATUS, !statusOk || (t % 1400) < 770 ? 1 : 0);
            light(c, L_SETTINGS, (t % 2400) < 1200 ? 1 : 0);
        }
        light(c, L_BLASTER, mixer.flash());   // green blaster light with every shot
        if (onK(now, 900) > 0) drawStatus(c);

        drawCarScope(c, t, now);
        drawColScope(c, t);
        if (liveT >= 0) {   // launch: the scopes are dead, then switch on one after the other
            scopeDead(c, CAR_X + 226.5f, SC_Y + 227, 1 - onK(now, 0), .55f);
            scopeDead(c, COL_X + GCX, SC_Y + GCY, 1 - onK(now, 300), 1);
            if (now - liveT > 3000) liveT = -1;   // launch over
        }
        drawEmperor(c, now);
        drawStrip(c);
        drawHolo(c, now);
        c.restore();
    }

    private static float lerp(float a, float b, float k) {
        return a + (b - a) * k;
    }

    /** Blue hologram with the copyright: projects in as a thin line, opens up, flickers, collapses back. */
    private void drawHolo(Canvas c, long now) {
        if (holoIn == 0) return;
        if (holoOut == 0 && now - holoIn > 4500) holoOut = now;
        float sx, sy = 1, op;
        if (holoOut != 0) {
            float k = (now - holoOut) / 200f;
            if (k >= 1) {
                holoIn = holoOut = 0;
                return;
            }
            if (k < .7f) {
                sx = lerp(1, .02f, k / .7f);
                op = 1;
            } else {
                sx = lerp(.02f, 0, (k - .7f) / .3f);
                op = 1 - (k - .7f) / .3f;
            }
        } else {
            float k = Math.min(1, (now - holoIn) / 750f);
            float e = 1 - (1 - k) * (1 - k);
            if (e < .12f) {
                sx = lerp(0, .02f, e / .12f);
                op = e / .12f;
            } else if (e < .62f) {
                sx = lerp(.02f, 1.05f, (e - .12f) / .5f);
                op = 1;
            } else if (e < .8f) {
                sx = lerp(1.05f, .97f, (e - .62f) / .18f);
                op = 1;
            } else {
                sx = lerp(.97f, 1, (e - .8f) / .2f);
                op = 1;
            }
        }
        float fl = rnd.nextFloat() < .07f ? .7f : 1f;   // flicker now and then
        holoBuild();
        if (now - holoMaskT > 110) {
            holoMaskT = now;
            holoMask();
        }
        // the striped light: text, tinted, cut by the brick mask
        Canvas w = new Canvas(holoWork);
        holoWork.eraseColor(0);
        Paint tp = new Paint(Paint.FILTER_BITMAP_FLAG);
        tp.setColorFilter(new android.graphics.PorterDuffColorFilter(0xFF2A62FF, PorterDuff.Mode.SRC_IN));
        w.drawBitmap(holoTextSoft, 0, 0, tp);
        Paint mp = new Paint();
        mp.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.DST_IN));
        w.drawBitmap(holoMaskB, 0, 0, mp);
        float L = 390, T = 150, cx = 640, cy = 275;
        c.save();
        c.scale(sx, sy, cx, cy);
        // dark haze so it reads over the colour scope
        p.setStyle(Paint.Style.FILL);
        p.setShader(new RadialGradient(cx, cy, 360, new int[]{0x8C00040E, 0x4D00040E, 0x0000040E}, new float[]{0, .5f / .75f, 1}, Shader.TileMode.CLAMP));
        p.setAlpha(Math.round(255 * op));
        c.save();
        c.scale(1, .55f, cx, cy);
        c.drawCircle(cx, cy, 360, p);
        c.restore();
        p.setShader(null);
        // bloom + bricks (added light), a glitching row now and then
        add.setAlpha(Math.round(255 * op * fl));
        r.set(L, T, L + 500, T + 250);
        c.drawBitmap(holoGlow, null, r, add);
        c.drawBitmap(holoGlow, null, r, add);
        c.drawBitmap(holoGlow, null, r, add);
        c.drawBitmap(holoMid, null, r, add);
        add.setAlpha(Math.round(255 * .9f * op * fl));
        c.drawBitmap(holoSoft, null, r, add);
        c.drawBitmap(holoSoft, null, r, add);
        c.drawBitmap(holoSoft, null, r, add);
        // big slow waves now and then + micro jitter on single lines
        if (now > holoWaveNext) {
            holoWave = 10 + rnd.nextFloat() * 12;
            holoWaveT = now;
            holoWaveNext = now + 1800 + rnd.nextInt(3200);
        }
        float amp = (1.6f + holoWave * Math.max(0, 1 - (now - holoWaveT) / 700f)) / 2f, ph = now / 140f;
        add.setAlpha(Math.round(255 * .95f * op * fl));
        for (int y = 0; y < 250; y += 2) {
            float o = amp * (float) Math.sin(y * 2 / 38f + ph) * 2;
            if (rnd.nextFloat() < .06f) o += (rnd.nextFloat() - .5f) * 5;
            src.set(0, y, 500, y + 2);
            r.set(L + o, T + y, L + o + 500, T + y + 2);
            c.drawBitmap(holoWork, src, r, add);
        }
        add.setAlpha(255);
        c.restore();
    }

    // ---- hologram bitmaps (500x250, the card's size on the stage)
    private Bitmap holoText, holoTextSoft, holoGlow, holoMid, holoSoft, holoMaskB, holoWork;
    private float holoWave;
    private long holoWaveT, holoWaveNext;
    private long holoMaskT;

    private void holoBuild() {
        if (holoText != null) return;
        holoText = Bitmap.createBitmap(500, 250, Bitmap.Config.ARGB_8888);
        Canvas g = new Canvas(holoText);
        Paint tp = new Paint(Paint.ANTI_ALIAS_FLAG);
        tp.setColor(0xFFFFFFFF);
        tp.setTextAlign(Paint.Align.CENTER);
        tp.setTypeface(Typeface.create(Fonts.semibold(getContext()), Typeface.BOLD));
        tp.setTextSize(75);
        tp.setLetterSpacing(13f / 75f);
        g.drawText("AURIS LED", 250, 131, tp);
        tp.setTypeface(Fonts.semibold(getContext()));
        tp.setTextSize(23);
        tp.setLetterSpacing(6f / 23f);
        g.drawText("\u00A9 2026 BOBAS", 250, 181, tp);
        holoGlow = blurTint(30, 0xFF0624FF);
        holoMid = blurTint(14, 0xFF0624FF);
        holoSoft = blurTint(8, 0xFF2A62FF);
        holoTextSoft = blurTint(1.6f, 0xFFFFFFFF);
        holoMaskB = Bitmap.createBitmap(500, 250, Bitmap.Config.ARGB_8888);
        holoWork = Bitmap.createBitmap(500, 250, Bitmap.Config.ARGB_8888);
    }

    private Bitmap blurTint(float radius, int color) {
        Bitmap b = Bitmap.createBitmap(500, 250, Bitmap.Config.ARGB_8888);
        Canvas g = new Canvas(b);
        Paint bp = new Paint(Paint.FILTER_BITMAP_FLAG);
        bp.setMaskFilter(new android.graphics.BlurMaskFilter(radius / 2, android.graphics.BlurMaskFilter.Blur.NORMAL));
        bp.setColor(color);
        g.drawBitmap(holoText.extractAlpha(), 0, 0, bp);
        return b;
    }

    /** Scan bands of short bright "bricks", renewed ~9x a second. */
    private void holoMask() {
        holoMaskB.eraseColor(0);
        Canvas g = new Canvas(holoMaskB);
        Paint mp = new Paint();
        for (int y = 0; y < 250; y += 5) {
            float rowA = .72f + rnd.nextFloat() * .28f;
            for (float x = 0; x < 500; ) {
                float w = 8 + rnd.nextFloat() * 15;
                mp.setColor(0xFFFFFFFF);
                mp.setAlpha(Math.round(255 * rowA * (.7f + rnd.nextFloat() * .3f)));
                g.drawRect(x, y, x + w - 1, y + 4, mp);
                x += w;
            }
        }
    }

    private void patch(Canvas c, int i) {
        int[] q = LR[i];
        blit(c, lay[i], q[0], q[1], q[2], q[3], img);
    }

    private void light(Canvas c, int i, float a) {
        if (a <= 0.01f) return;
        int[] q = LR[i];
        add.setAlpha(Math.round(Math.min(1, a) * 255));
        blit(c, lay[i], q[0], q[1], q[2], q[3], add);
    }

    private void drawStatus(Canvas c) {
        txt.setTypeface(aur);
        txt.setTextSize(17);
        txt.setTextAlign(Paint.Align.LEFT);
        txt.setLetterSpacing(.85f / 17f);
        Paint.FontMetrics fm = txt.getFontMetrics();
        float y = 62 - (fm.ascent + fm.descent) / 2;   // centred in the panel's display window
        c.save();
        c.clipRect(312, 46, 490, 79);
        txt.setColor(0xFFFF3B30);
        txt.setShadowLayer(14, 0, 0, 0x80FF281E);
        c.drawText(stShown, 318, y, txt);
        txt.setShadowLayer(6, 0, 0, 0xCCFF3B30);
        c.drawText(stShown, 318, y, txt);
        txt.clearShadowLayer();
        txt.setLetterSpacing(0);
        c.restore();
    }

    private void tickFx(long now) {
        if (now - fxT < 50) return;
        fxT = now;
        stTick(now);
        fl = .948f + rnd.nextFloat() * .052f;
        carFl = rnd.nextFloat() * .028f;
        carGrA = (.04f + rnd.nextFloat() * .03f) * .52f;
        colGrA = (.06f + rnd.nextFloat() * .05f) * .52f * .5f;   // colour scope CRT 50 % calmer (as the preview)
        colFl = rnd.nextFloat() * .008f;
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
        path.addCircle(226.5f, 227, GR, Path.Direction.CW);
        c.clipPath(path);
        if (noneA < 1) {
            grain(c, carGrA * (1 - noneA), gx, gy);
            scr.setColor(0xFFFFFFFF);
            scr.setAlpha(Math.round(carFl * 255 * (1 - noneA)));
            c.drawCircle(226.5f, 227, GR, scr);
            scr.setAlpha(255);
        }
        c.restore();
        c.save();
        path.reset();
        path.addCircle(226.5f, 227, 190, Path.Direction.CW);
        c.clipPath(path);
        scan(c, t);
        c.restore();
        c.restore();
    }

    private void drawColScope(Canvas c, float t) {
        c.save();
        c.translate(COL_X, SC_Y);
        if (noneA < 1) {
            c.save();
            path.reset();
            path.addCircle(226.5f, 227, GR, Path.Direction.CW);
            c.clipPath(path);
            float k = 1 - noneA;
            grain(c, colGrA * k, cgx, cgy);
            float by = ((t / 22f) % 560f) - 80;
            scr.setShader(new LinearGradient(0, by, 0, by + 70, new int[]{0x00FFFFFF, 0x05FFFFFF, 0x00FFFFFF}, null, Shader.TileMode.CLAMP));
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
            path.addCircle(226.5f, 227, 190, Path.Direction.CW);
            c.clipPath(path);
            scan(c, t + 1300);
            c.restore();
        }
        // pointer: a white CRT phosphor dot that leaves ghost trails (phosphor persistence)
        float[] rp = ringPos();
        long tn = SystemClock.uptimeMillis() - t0;
        if (rp != null) {
            // a ghost only where the dot really was: no filling in between, so a jump leaves no streak
            float[] l = trail.isEmpty() ? null : trail.get(trail.size() - 1);
            if (l == null || Math.hypot(rp[0] - l[0], rp[1] - l[1]) >= 2) trail.add(new float[]{rp[0], rp[1], tn});
            else l[2] = tn;
        }
        while (trail.size() > 1 && tn - trail.get(0)[2] > TLIFE) trail.remove(0);
        int dotLayer = c.saveLayer(0, 0, 452, 452, null);   // the dot lives UNDER the glass reflections
        if (rp != null) {
            c.save();
            c.translate(rp[0], rp[1]);
            c.drawCircle(0, 0, 24, haloP);
            c.restore();
        }
        for (int k = 0; k < trail.size() - 1; k++) {
            float u = 1 - (tn - trail.get(k)[2]) / (float) TLIFE;
            if (u > 0) phos(c, trail.get(k)[0], trail.get(k)[1], (float) Math.pow(u, 1.5) * .6f, .7f + .25f * u);
        }
        if (rp != null) phos(c, rp[0], rp[1], 1, 1);
        if (glassMask == null && glassB != null) glassMask = maskOf(glassB);
        if (glassMask != null) blit(c, glassMask, GCX - GR, GCY - GR, 2 * GR, 2 * GR, dstOut);
        c.restoreToCount(dotLayer);
        if (noneA > 0) {
            p.setColor(0x9E000000);
            p.setAlpha(Math.round(0x9E * noneA));
            c.drawCircle(225.5f, 227, 191, p);
            p.setAlpha(255);
        }
        c.restore();
    }

    private void drawStrip(Canvas c) {
        r.set(1058, 99, 1207, 641);   // the gauge's screen in the photograph
        if (noneA < 1) {
            float k = 1 - noneA;
            Matrix m = new Matrix();
            m.setTranslate(sgx, sgy);
            noiseShader.setLocalMatrix(m);
            scr.setShader(noiseShader);
            scr.setAlpha(Math.round(stGrA * 255 * k));
            c.drawRoundRect(r, 8, 8, scr);
            scr.setShader(null);
            scr.setColor(0xFFFFFFFF);
            scr.setAlpha(Math.round(stFl * 255 * k));
            c.drawRoundRect(r, 8, 8, scr);
            scr.setAlpha(255);
        }
        if (noneA > 0) {
            p.setColor(0xFF000000);
            p.setAlpha(Math.round(0x9E * noneA));
            c.drawRoundRect(r, 8, 8, p);
            p.setAlpha(255);
        }
    }

    // ---- the colour scope's curved glass: content radius <-> what you see (squeezed toward the edge)
    private static final float LENS = 192;

    private static float[] lensIn(float dx, float dy) {
        float r = (float) Math.hypot(dx, dy);
        if (r < 1e-3f) return new float[]{dx, dy};
        float rc = (float) (LENS * 2 / Math.PI * Math.asin(Math.min(.999, r / LENS)));
        return new float[]{dx * rc / r, dy * rc / r};
    }

    private static float[] lensOut(float cx, float cy) {
        float r = (float) Math.hypot(cx, cy);
        if (r < 1e-3f) return new float[]{cx, cy};
        float rd = (float) (LENS * Math.sin(Math.min(Math.PI / 2, r / LENS * Math.PI / 2)));
        return new float[]{cx * rd / r, cy * rd / r};
    }

    // ------------------------------------------------------------------ colour scope helpers

    private Bitmap glassMask;
    private final Paint dstOut = new Paint(Paint.FILTER_BITMAP_FLAG);

    {
        dstOut.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.DST_OUT));
    }

    /** The glass reflections as an alpha mask (brightness -> alpha), so the dot can sit under them. */
    private static Bitmap maskOf(Bitmap g) {
        int w = g.getWidth(), hh = g.getHeight();
        int[] px = new int[w * hh];
        g.getPixels(px, 0, w, 0, 0, w, hh);
        for (int i = 0; i < px.length; i++) {
            int c = px[i];
            float l = ((c >> 16 & 255) * .3f + (c >> 8 & 255) * .55f + (c & 255) * .15f) / 255f;
            px[i] = Math.min(178, Math.round(l * 255)) << 24;
        }
        return Bitmap.createBitmap(px, w, hh, Bitmap.Config.ARGB_8888);
    }

    private static final long TLIFE = 650;
    private final java.util.ArrayList<float[]> trail = new java.util.ArrayList<>();
    private final Paint haloP = new Paint(Paint.ANTI_ALIAS_FLAG), glowP = new Paint(Paint.ANTI_ALIAS_FLAG), cellP = new Paint();

    {
        haloP.setShader(new RadialGradient(0, 0, 24, 0x80000000, 0x00000000, Shader.TileMode.CLAMP));
        glowP.setShader(new RadialGradient(0, 0, 30, new int[]{0x66C8E6FF, 0x1FC8E6FF, 0x00C8E6FF}, new float[]{0, .45f, 1}, Shader.TileMode.CLAMP));
        glowP.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.ADD));
        cellP.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.ADD));
    }

    /** One phosphor dot: cells on the wheel's own CRT grid (3 px pitch, cell centres at 3n+1.5) plus a soft glow. */
    private void phos(Canvas c, float x, float y, float a, float sc) {
        float gx = Math.round((x - 1.5f) / 3) * 3 + 1.5f, gy = Math.round((y - 1.5f) / 3) * 3 + 1.5f;
        c.save();
        c.translate(gx, gy);
        c.scale(sc, sc);
        glowP.setAlpha(Math.round(255 * Math.min(1, a)));
        c.drawCircle(0, 0, 30, glowP);
        c.restore();
        for (int j = -6; j <= 6; j++)
            for (int i = -6; i <= 6; i++) {
                float d = (float) Math.hypot(i, j) * 3, q = d / (11.5f * sc), in = (float) Math.exp(-(q * q * q * q)) * a;
                if (in < .04f) continue;
                cellP.setColor(0xF2FAFF | Math.round(255 * Math.min(1, in)) << 24);
                c.drawRect(gx + i * 3 - 1.2f, gy + j * 3 - .9f, gx + i * 3 + 1.2f, gy + j * 3 + .9f, cellP);
            }
    }

    private int pick(float x, float y) {
        float sx = x * 113 / 452f - 56.5f, sy = y * 113 / 452f - 56.5f, r = (float) Math.hypot(sx, sy), f = r > 43 ? 43 / r : 1;
        int px = Math.max(0, Math.min(112, Math.round(56.5f + sx * f)));   // hue read inside r 43 (glare on the photo's rim)
        int py = Math.max(0, Math.min(112, Math.round(56.5f + sy * f)));
        return vivid(sample.getPixel(px, py), sx, sy);
    }

    /** The photo's rim is washed out by the glass (max ~80% saturation, red = FF1E1F = pink on the strip).
     *  Keep the photo's hue, push saturation to 100% towards the rim, snap near-red to pure FF0000. */
    private static int vivid(int c, float dx, float dy) {
        float[] hsv = new float[3];
        android.graphics.Color.RGBToHSV(c >> 16 & 255, c >> 8 & 255, c & 255, hsv);
        float t = (float) Math.hypot(dx, dy) / (GR * .94f * 113 / 452f);
        float k = Math.max(0, Math.min(1, (t - .55f) / .35f));
        k = k * k * (3 - 2 * k);
        hsv[1] = hsv[1] + (1 - hsv[1]) * k;
        if (k > .5f && (hsv[0] < 4 || hsv[0] > 356)) hsv[0] = 0;
        hsv[2] = 1;
        return android.graphics.Color.HSVToColor(hsv) & 0xFFFFFF;
    }

    private float[] ringPos() {
        if (ring != null) return ring;
        int col = host.zoneColor() & 0xFFFFFF;
        if (col == 0xFFFFFF) return new float[]{GCX, GCY};
        if (col == ringFor && ringCache != null) return ringCache;
        int r0 = col >> 16 & 255, g0 = col >> 8 & 255, b0 = col & 255;
        float lim = GR * .96f * 113 / 452f, best = Float.MAX_VALUE;
        int bx = 56, by = 56;
        for (int y = 0; y < 113; y++)
            for (int x = 0; x < 113; x++) {
                float dx = x - 56.5f, dy = y - 56.5f;
                if (dx * dx + dy * dy > lim * lim) continue;
                float rr = (float) Math.hypot(dx, dy), ff = rr > 43 ? 43 / rr : 1;
                int c = vivid(sample.getPixel(Math.round(56.5f + dx * ff), Math.round(56.5f + dy * ff)), dx, dy);
                float e = sq((c >> 16 & 255) - r0) + sq((c >> 8 & 255) - g0) + sq((c & 255) - b0);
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
        if (i == 1 && loopEnding && loopTrack != null) {   // still finishing its breath: it just carries on
            h.removeCallbacks(loopEnd);
            loopEnding = false;
            stopAct(2);
            act[1] = true;
            invalidate();
            return;
        }
        if (i == 2) {
            stopAct(0);
            stopAct(1);
        } else stopAct(2);
        stopAct(i);
        act[i] = true;
        if (i == 2 && empStart()) return;
        if (i == 1 && startLoop()) return;   // Vader's breathing: sample-exact seamless loop until pressed again
        int id = getResources().getIdentifier(SND[i], "raw", getContext().getPackageName());
        if (id != 0) {
            try {
                MediaPlayer mp0 = Sfx.player(getContext(), id);
                if (mp0 == null) throw new IllegalStateException();
                actMp[i] = mp0;
                mp0.setOnCompletionListener(mp -> {
                    if (actMp[i] == mp) stopAct(i);
                });
                mp0.start();
                return;
            } catch (Exception ignored) {
                actMp[i] = null;
            }
        }
        h.postDelayed(actEnd[i], 4000); // no sound yet: glow for 4 s
    }

    private final Runnable[] actEnd = {() -> stopAct(0), () -> stopAct(1), () -> stopAct(2)};

    /** Everything off (the easter egg takes over, the panel goes away). */
    void stopAllButtons() {
        for (int i = 0; i < 3; i++) stopAct(i);
    }

    private android.media.AudioTrack loopTrack;
    /** Vader's breathing: start offset, and the quiet points between breaths in the loop (s), as in the preview. */
    private static final float BR_OFF = .30f;
    private static final float[] BR_B = {.36f, 2.34f, 6.34f, 8.31f, 12.30f, 14.28f, 18.27f, 20.25f};
    private long loopT0;
    private boolean loopEnding;
    private final Runnable loopEnd = () -> {
        loopEnding = false;
        stopAct(1);
    };

    /** Switched off: the breath it is in (inhale or exhale) finishes, then it stops in the quiet. Pressed again while it finishes, it just carries on. */
    private boolean breathOut() {
        if (loopTrack == null || loopPcm == null || loopEnding) return false;
        float L = loopPcm.length / 32000f, p = (BR_OFF + (android.os.SystemClock.uptimeMillis() - loopT0) / 1000f) % L, w = 1e9f;
        for (float b : BR_B) for (float bb : new float[]{b, b + L}) {
            float d = bb - p;
            if (d > .05f && d < w) w = d;
        }
        if (w > 1e8f) return false;
        loopEnding = true;
        h.postDelayed(loopEnd, Math.round(w * 1000));
        act[1] = false;   // the button goes dark at once; only the breath plays out
        invalidate();
        return true;
    }
    private short[] loopPcm;

    private boolean startLoop() {
        try {
            if (loopPcm == null) {
                java.io.InputStream in = getResources().openRawResource(getResources().getIdentifier("imp_snd_vader_loop", "raw", getContext().getPackageName()));
                java.io.ByteArrayOutputStream bo = new java.io.ByteArrayOutputStream();
                byte[] b = new byte[16384];
                int k;
                while ((k = in.read(b)) > 0) bo.write(b, 0, k);
                in.close();
                byte[] a = bo.toByteArray();
                loopPcm = new short[a.length / 2];
                for (int j = 0; j < loopPcm.length; j++) loopPcm[j] = (short) ((a[2 * j] & 255) | (a[2 * j + 1] << 8));
            }
            loopTrack = new android.media.AudioTrack.Builder()
                    .setAudioAttributes(new android.media.AudioAttributes.Builder()
                            .setUsage(android.media.AudioAttributes.USAGE_MEDIA)
                            .setContentType(android.media.AudioAttributes.CONTENT_TYPE_MUSIC).build())
                    .setAudioFormat(new android.media.AudioFormat.Builder()
                            .setEncoding(android.media.AudioFormat.ENCODING_PCM_16BIT)
                            .setSampleRate(32000)
                            .setChannelMask(android.media.AudioFormat.CHANNEL_OUT_MONO).build())
                    .setBufferSizeInBytes(loopPcm.length * 2)
                    .setTransferMode(android.media.AudioTrack.MODE_STATIC)
                    .build();
            loopTrack.write(loopPcm, 0, loopPcm.length);
            loopTrack.setLoopPoints(0, loopPcm.length, -1);
            loopTrack.setPlaybackHeadPosition(Math.round(BR_OFF * 32000));   // just before the first inhale
            loopTrack.play();
            loopT0 = android.os.SystemClock.uptimeMillis();
            loopEnding = false;
            return true;
        } catch (Exception e) {
            loopTrack = null;
            return false;
        }
    }

    private void stopAct(int i) {
        h.removeCallbacks(actEnd[i]);
        if (i == 2) {
            empPending = false;
            empStop();
        }
        if (i == 1) {
            h.removeCallbacks(loopEnd);
            loopEnding = false;
        }
        if (i == 1 && loopTrack != null) {
            try {
                loopTrack.stop();
                loopTrack.release();
            } catch (Exception ignored) {
            }
            loopTrack = null;
        }
        if (actMp[i] != null) {
            try {
                actMp[i].stop();
                actMp[i].release();
            } catch (Exception ignored) {
            }
            actMp[i] = null;
        }
        act[i] = false;
        invalidate();
    }

    // ------------------------------------------------------------------ the Emperor's transmission

    /** Power-up flicker (the app opens straight into IMPERIAL TIE: no Auris film here). */
    /** IMPERIAL TIE appears: a dead panel (switches down, car LEDs off, scopes dark, lamps out); about a second
     *  after it shows up it comes online on its own. The switches stay down: the pilot flicks them. */
    void launch() {
        long now = SystemClock.uptimeMillis();
        stopAllButtons();
        holoIn = holoOut = 0;
        for (int i = 0; i < 2; i++) {
            swUp[i] = false;
            ledA[i] = 0;
            host.onPower(i, false);
        }
        none = true;
        noneA = 1;
        liveT = now + LIVE_DELAY;
        mixer.start();   // open the audio path now, in the dark: the car's amplifier needs a moment, or the start of the launch sound gets cut off
        h.removeCallbacks(onlineSound);
        h.postDelayed(onlineSound, LIVE_DELAY);
        invalidate();
    }

    private static final long LIVE_DELAY = 1600;   // black fades away (~0.7 s), then about a second of a dead panel
    private long liveT = -1;                       // when the panel goes online (-1: it is online)

    /** 0..1 how far the launch has got for a part that switches on at 'at' ms: one soft flicker, then a smooth warm-up. */
    private float onK(long now, long at) {
        if (liveT < 0) return 1;
        long d = now - liveT - at;
        if (d < 0) return 0;
        if (d < 60) return .4f;                  // one soft flicker...
        if (d < 120) return .08f;
        float k = Math.min(1, (d - 120) / 300f);  // ...then it warms up smoothly
        return .08f + .92f * k * k * (3 - 2 * k);
    }

    private boolean live(long now) {
        return liveT < 0 || now - liveT > 900;
    }

    private final Runnable onlineSound = this::playOnline;

    private void playOnline() {
        mixer.start();
        mixer.play(ShotMixer.ONLINE);   // through our own low-latency mixer: starts on the frame the car scope flickers on
    }

    /** A scope with its screen off: black up to the bezel, the glass still catching the light. */
    private void scopeDead(Canvas c, float cx, float cy, float a, float glassK) {
        if (a <= 0.003f) return;
        int ai = Math.round(Math.min(1, a) * 255);
        fx.setXfermode(null);
        fx.setShader(new RadialGradient(cx, cy, GR + 8, new int[]{0xFF050607, 0xFF050607, 0x00000000}, new float[]{0, (GR + 5) / (GR + 8), 1}, Shader.TileMode.CLAMP));
        fx.setAlpha(ai);
        c.drawCircle(cx, cy, GR + 8, fx);
        fx.setShader(null);
        add.setAlpha(Math.round(ai * glassK));
        if (glassB != null) blit(c, glassB, cx - GR, cy - GR, 2 * GR, 2 * GR, add);
    }

    // The Emperor's video is decoded ahead of time in the background, so pressing the red button never waits on it
    // (a blocking prepare() here froze the panel for a moment with the button lit).
    private boolean empReady, empPending, empPreparing;

    private void empPrep() {
        if (emp != null || empPreparing) return;
        int id = getResources().getIdentifier("imp_holo_emperor3", "raw", getContext().getPackageName());
        if (id == 0 || tv == null || tv.getSurfaceTexture() == null) return;
        try {
            emp = new MediaPlayer();
            android.content.res.AssetFileDescriptor afd = getResources().openRawResourceFd(id);
            emp.setDataSource(afd.getFileDescriptor(), afd.getStartOffset(), afd.getLength());
            afd.close();
            emp.setSurface(new Surface(tv.getSurfaceTexture()));
            emp.setVolume(0, 0);
            emp.setOnCompletionListener(mp -> {
                if (act[2]) stopAct(2);
            });
            final MediaPlayer mine = emp;
            emp.setOnPreparedListener(mp -> {
                if (emp != mine) return;
                empPreparing = false;
                empReady = true;
                if (empPending) {
                    empPending = false;
                    if (act[2]) empGo();
                }
            });
            emp.setOnErrorListener((mp, what, extra) -> {
                releaseEmp();
                return true;
            });
            empPreparing = true;
            empReady = false;
            emp.prepareAsync();
        } catch (Exception e) {
            releaseEmp();
        }
    }

    private boolean empStart() {
        if (tv == null || tv.getSurfaceTexture() == null) return false;
        if (empReady) empGo();
        else {
            empPending = true;
            empPrep();
            if (emp == null) {
                empPending = false;
                return false;
            }
        }
        return true;
    }

    private void empGo() {
        try {
            emp.seekTo(0);
            emp.start();                        // runs silent and hidden while the wheel fades out, then shows up
        } catch (Exception e) {
            releaseEmp();
            return;
        }
        long now = SystemClock.uptimeMillis();
        empT0 = now;
        empReveal = now + PRE * 85 / 100;
        empStopT = 0;
        empPlaying = true;
        vidA = 0;
        wheelOff = true;
        mixer.play(ShotMixer.WHINE_DN);
        host.onTransmission(true);
        invalidate();
    }

    private void empStop() {
        if (!empPlaying) return;
        empPlaying = false;
        boolean running = emp != null && emp.isPlaying();
        empStopT = SystemClock.uptimeMillis();
        empVol0 = curVol;
        h.removeCallbacks(empFinish);
        h.postDelayed(empFinish, running ? 450 : 0);   // a cut-off message fades out first (picture and sound)
    }

    private final Runnable empFinish = this::empFinishNow;

    private void empFinishNow() {
        releaseEmp();
        h.postDelayed(this::empPrep, 600);
        vidA = 0;
        empStopT = 0;
        wheelOff = false;                               // the wheel comes back
        mixer.play(ShotMixer.WHINE_UP);
        host.onTransmission(false);
        invalidate();
    }

    private float curVol;

    private void releaseEmp() {
        empReady = false;
        empPreparing = false;
        if (emp != null) {
            try {
                emp.stop();
            } catch (Exception ignored) {
            }
            try {
                emp.release();
            } catch (Exception ignored) {
            }
            emp = null;
        }
    }

    /** Red button: slow blink while the transmission runs; when it ends a lit blink finishes its beat, then
     *  "call waiting": a quick double blink every 5 s. */
    private float redButton(long now) {
        float tg;
        boolean fast = false;
        if (act[2]) {
            rbOn = true;
            tg = (now / 800) % 2 == 0 ? 1 : .12f;
        } else {
            if (rbOn) {
                rbOn = false;
                rbEnd = (now / 800) % 2 == 0 ? (now / 800 + 1) * 800 : now;
            }
            if (now < rbEnd) tg = 1;
            else if (now - rbEnd < 450) tg = 0;
            else {
                long ph = (now - rbEnd) % 5000;
                tg = ph < 110 || (ph >= 240 && ph < 350) ? 1 : 0;
                fast = true;
            }
        }
        actA[2] += (tg - actA[2]) * (fast ? 1f : .3f);
        return actA[2];
    }

    private void drawEmperor(Canvas c, long now) {
        long dt = holoLast == 0 ? 0 : now - holoLast;
        holoLast = now;
        holoA = Math.max(0, Math.min(1, holoA + (wheelOff ? 1 : -1) * dt / (float) PRE));
        if (empPlaying && now >= empReveal) vidA = 1;
        if (empStopT != 0) {
            float k = Math.max(0, 1 - (now - empStopT) / 450f);
            vidA = Math.min(vidA, k);
            setVol(empVol0 * k);
        } else if (empPlaying && emp != null) {
            float g = 0;
            if (now >= empReveal) {
                try {
                    float t = emp.getCurrentPosition() / 1000f, d = Math.max(1, emp.getDuration() / 1000f);
                    g = Math.max(0, Math.min(1, Math.min((t - .25f) / .7f, (d - t) / .9f)));   // smooth in, smooth out
                } catch (Exception ignored) {
                }
            }
            setVol(g);
        }
        if (holoA <= 0 && vidA <= 0) return;
        float cx = COL_X + GCX, cy = SC_Y + GCY;
        int a = Math.round(holoA * 255);
        fx.setXfermode(null);
        fx.setAlpha(255);
        // 1) the wheel goes black (its coloured rim too, right up to the bezel)
        fx.setShader(new RadialGradient(cx, cy, GR + 8, new int[]{0xFF000000, 0xFF000000, 0x00000000}, new float[]{0, (GR + 5) / (GR + 8), 1}, Shader.TileMode.CLAMP));
        fx.setAlpha(a);
        c.drawCircle(cx, cy, GR + 8, fx);
        // 2) the lit screen surface (dark grey glass, faint scan lines), so the screen reads edge to edge
        fx.setShader(new RadialGradient(cx, cy, ESR, new int[]{0xFF1D2126, 0xFF16191D, 0xFF101215}, new float[]{0, .65f, 1}, Shader.TileMode.CLAMP));
        fx.setAlpha(a);
        c.drawCircle(cx, cy, ESR, fx);
        fx.setShader(null);
        c.save();
        path.reset();
        path.addCircle(cx, cy, ESR, Path.Direction.CW);
        c.clipPath(path);
        fx.setColor(0xFFFFFFFF);
        fx.setAlpha(Math.round(.035f * a));
        for (float y = cy - ESR; y < cy + ESR; y += 3) c.drawRect(cx - ESR, y, cx + ESR, y + 1, fx);
        // 3) the Emperor, added on top (black = nothing)
        if (vidA > 0 && tv != null) {
            try {
                if (empFrame == null) empFrame = Bitmap.createBitmap(480, 480, Bitmap.Config.ARGB_8888);
                tv.getBitmap(empFrame);
                float w = 2 * GR * EZV;
                vidP.setAlpha(Math.round(vidA * 255));
                blit(c, empFrame, cx + EOX - w / 2, cy + EOY - w / 2, w, w, vidP);
            } catch (Exception ignored) {
            }
        }
        // 4) shadow on the sides, like on the car scope
        fx.setShader(new LinearGradient(cx - ESR, 0, cx + ESR, 0, new int[]{0x73000000, 0, 0, 0x73000000}, new float[]{0, .22f, .78f, 1}, Shader.TileMode.CLAMP));
        fx.setAlpha(a);
        c.drawRect(cx - ESR, cy - ESR, cx + ESR, cy + ESR, fx);
        c.restore();
        // 5) the edge: the bezel's own shadow, measured on the wheel in the photo (full to 183 px, nothing at 195 px)
        fx.setShader(new RadialGradient(cx, cy, ESR, new int[]{0x00000000, 0x00000000, 0x2B000000, 0x91000000, 0xDE000000, 0xFF000000},
                new float[]{0, 183 / ESR, 186 / ESR, 189 / ESR, 192 / ESR, 1}, Shader.TileMode.CLAMP));
        fx.setAlpha(a);
        c.drawCircle(cx, cy, ESR, fx);
        fx.setShader(null);
        // 6) the glass keeps its reflections on top
        add.setAlpha(a);
        if (glassB != null) blit(c, glassB, cx - GR, cy - GR, 2 * GR, 2 * GR, add);
    }

    private void setVol(float v) {
        curVol = v;
        if (emp != null) try {
            emp.setVolume(v, v);
        } catch (Exception ignored) {
        }
    }

    // ------------------------------------------------------------------ touch

    private static final int T_NONE = 0, T_GEAR = 1, T_SW = 2, T_FIRE = 3, T_BTN = 4, T_COL = 5, T_STRIP = 6, T_LOGO = 7, T_LAMP = 8;
    private int lampTaps;
    private long lampLast;   // the easter egg: three quick taps on the blinking red status lamp
    private long tDownT;
    private int flipRot, btnRot;   // rotate the three recorded takes
    private float tX0, tY0d;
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
                tDownT = SystemClock.uptimeMillis();
                tX0 = x;
                tY0d = y;
                if (x >= 46 && x <= 122 && y >= 38 && y <= 102) tKind = T_LOGO;   // tap: the hologram card
                else if (Math.hypot(x - 277, y - 62) <= 40) tKind = T_LAMP;      // the red status lamp: 3 quick taps = the easter egg
                if (tKind != T_LOGO && tKind != T_LAMP && holoIn != 0 && holoOut == 0) holoOut = SystemClock.uptimeMillis();
                if (x >= 963 && x <= 1039 && y >= 24 && y <= 100) tKind = T_GEAR;
                for (int i = 0; i < 2; i++)
                    if (x >= SW_X[i] && x <= SW_X[i] + SW_W && y >= SW_Y && y <= SW_Y + SW_H) {
                        tKind = T_SW;
                        tIdx = i;
                        tY0 = y;
                    }
                if (!live(SystemClock.uptimeMillis()) && tKind != T_SW) {   // launching: only the switches answer
                    h.removeCallbacks(eggHold);
                    tKind = T_NONE;
                    return true;
                }
                if (Math.hypot(x - 81, y - 620) <= 62) {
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
                        mixer.play(ShotMixer.BTN + (btnRot++ % 3));
                    }
                if (!none && Math.hypot(x - (COL_X + GCX), y - (SC_Y + GCY)) <= GR + 10) {
                    tKind = T_COL;
                    long now = SystemClock.uptimeMillis();
                    if (now - lastTap < 300) {
                        lastTap = 0;
                        tDone = true;
                        mixer.toneOn(wheelLevel(x, y));   // the hum: highest in the white centre, lowest at the rim
                        glideWhite();
                    } else {
                        lastTap = now;
                        if (whiteGlide != null) whiteGlide.cancel();
                        colorAt(x, y, false);
                        mixer.toneOn(wheelLevel(x, y));
                    }
                }
                if (!none && x >= ST_X && x <= ST_X + ST_W && y >= ST_Y && y <= ST_Y + ST_H) {
                    tKind = T_STRIP;
                    mixer.toneOn(brightnessAt(y, false));
                }
                invalidate();
                return true;
            }
            case MotionEvent.ACTION_MOVE:
                if (tKind == T_LOGO && Math.hypot(x - tX0, y - tY0d) > 10) h.removeCallbacks(eggHold);
                if (tKind == T_SW && !tDone) {
                    float dy = y - tY0;
                    if (dy < -22 && !swUp[tIdx]) flip(tIdx, true);
                    else if (dy > 22 && swUp[tIdx]) flip(tIdx, false);
                } else if (tKind == T_COL && !tDone) {
                    colorAt(x, y, false);
                    mixer.toneSet(wheelLevel(x, y));
                }
                else if (tKind == T_STRIP) mixer.toneSet(brightnessAt(y, false));
                return true;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL: {
                boolean up = e.getActionMasked() == MotionEvent.ACTION_UP;
                h.removeCallbacks(eggHold);
                if (tKind == T_FIRE) {
                    firePressed = false;
                    mixer.fireUp();
                } else if (tKind == T_BTN) {
                    btnPr[tIdx] = false;
                    if (up) {
                        if (act[tIdx]) {
                            if (!(tIdx == 1 && breathOut())) stopAct(tIdx);   // breathing: finishes its breath first
                        } else startAct(tIdx);
                    }
                } else if (tKind == T_GEAR && up) host.onGear();
                else if (tKind == T_LOGO && up && SystemClock.uptimeMillis() - tDownT < 350 && Math.hypot(x - tX0, y - tY0d) < 10) {
                    long now = SystemClock.uptimeMillis();
                    if (holoIn != 0 && holoOut == 0) holoOut = now;
                    else {
                        holoIn = now;
                        holoOut = 0;
                    }
                }
                else if (tKind == T_LAMP && up && SystemClock.uptimeMillis() - tDownT < 400) {
                    long now = SystemClock.uptimeMillis();
                    lampTaps = now - lampLast < 650 ? lampTaps + 1 : 1;
                    lampLast = now;
                    if (lampTaps >= 3) {
                        lampTaps = 0;
                        eggNow();
                    }
                }
                else if (tKind == T_COL) {
                    if (!tDone) colorAt(x, y, true);
                    if (whiteGlide != null && whiteGlide.isRunning()) glideToneOff = true;   // the hum rides the glide to the end
                    else mixer.toneOff();
                }
                else if (tKind == T_STRIP) {
                    brightnessAt(y, true);
                    mixer.toneOff();
                }
                tKind = T_NONE;
                invalidate();
                return true;
            }
        }
        return true;
    }

    private final Runnable eggHold = this::eggNow;

    private void eggNow() {
        tKind = T_NONE;
        holoIn = 0;
        holoOut = 0;
        stopAllButtons();   // the egg takes over: all sound buttons off
        host.onEgg();
    }

    private int wheelLevel(float x, float y) {
        float d = (float) Math.hypot(x - (COL_X + GCX), y - (SC_Y + GCY));
        return Math.round(100 * (1 - Math.min(1, d / (GR * .94f))));
    }

    boolean switchUp(int i) {
        return swUp[i];
    }

    private int glideRot;

    private void flip(int i, boolean up) {
        tDone = true;
        swUp[i] = up;
        mixer.play(ShotMixer.FLIP + (flipRot++ % 3));
        if (up) mixer.play(ShotMixer.GLIDE + (glideRot++ % 2));   // two takes, alternated   // the LEDs coming on get their own rising glide
        host.onPower(i, up);
        none = !swUp[0] && !swUp[1];
        if (!none) {
            int want = swUp[0] && swUp[1] ? -1 : swUp[0] ? 0 : 1;
            if (want != host.selected()) host.onSelect(want);
        }
        invalidate();
    }

    private android.animation.ValueAnimator whiteGlide;
    private boolean glideToneOff;

    /** Double tap: the dot glides to the white centre on a slow sine (0.8 s); the colour and the hum glide with it. */
    private void glideWhite() {
        if (whiteGlide != null) whiteGlide.cancel();
        float[] f0 = ring != null ? ring : ringPos();
        final float fx = f0 != null ? f0[0] : GCX, fy = f0 != null ? f0[1] : GCY;
        glideToneOff = false;
        whiteGlide = android.animation.ValueAnimator.ofFloat(0f, 1f);
        whiteGlide.setDuration(800);
        whiteGlide.setInterpolator(t -> (float) (-(Math.cos(Math.PI * t) - 1) / 2));
        whiteGlide.addUpdateListener(a -> {
            float e = (float) a.getAnimatedValue(), px = fx + (GCX - fx) * e, py = fy + (GCY - fy) * e;
            boolean end = a.getAnimatedFraction() >= 1f;
            ring = new float[]{px, py};
            host.onColor(end ? 0xFFFFFF : pick(px, py), end);
            mixer.toneSet(wheelLevel(COL_X + px, SC_Y + py));
            if (end) {
                ring = null;
                ringFor = 0xFFFFFF;
                ringCache = new float[]{GCX, GCY};
                if (glideToneOff || tKind != T_COL) mixer.toneOff();
                glideToneOff = false;
            }
            invalidate();
        });
        whiteGlide.start();
    }

    private void colorAt(float x, float y, boolean done) {
        float lx = x - COL_X, ly = y - SC_Y, dx = lx - GCX, dy = ly - GCY, d = (float) Math.hypot(dx, dy), lim = GR * .96f;
        if (d > lim) {
            lx = GCX + dx * lim / d;
            ly = GCY + dy * lim / d;
        }
        ring = new float[]{lx, ly};
        host.onColor(pick(lx, ly), done);
        if (done) ring = null;
        if (done) {
            ringFor = host.zoneColor() & 0xFFFFFF;
            ringCache = new float[]{lx, ly};
        }
    }

    private int brightnessAt(float y, boolean done) {
        float ly = y - ST_Y;
        float v = (BOT - ly) / (BOT - TOP) * 100;
        int b = (int) (Math.ceil(v / 5) * 5);
        b = Math.max(5, Math.min(100, b));
        host.onBrightness(b, done);
        return b;
    }
}
