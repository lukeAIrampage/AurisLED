package com.luke.aurisled;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.SurfaceTexture;
import android.opengl.EGL14;
import android.opengl.EGLConfig;
import android.opengl.EGLContext;
import android.opengl.EGLDisplay;
import android.opengl.EGLSurface;
import android.opengl.GLES20;
import android.opengl.GLUtils;
import android.os.SystemClock;
import android.view.Choreographer;
import android.view.MotionEvent;
import android.view.TextureView;
import android.view.View;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;
import java.util.HashMap;

/**
 * MODERN liquid glass, port of the preview's WebGL layer (same shaders, same passes, same numbers):
 * pass 1 = background picture (Teal silk, still) + zone glow + the glass pieces + the zone labels -> texture (only the parts that changed are repainted),
 * pass 2 = the lifting lens over the zone bar while its thumb travels / is held.
 * The glass geometry is baked into a texture only when a glass piece changes. The views (dots, fill, wheel, icons) ride on top.
 * Units: everything is measured in dp ("CSS px" of the preview); the render buffer is dp × K (K = min(1.5, density)).
 */
final class ModernGlass extends TextureView implements TextureView.SurfaceTextureListener, Choreographer.FrameCallback {

    /** The preview's material constants (G). */
    static final float SOFT = 3.2f, THICK = 26, IOR = 1.5f, BEVEL = 18, FROST = .55f, BLUR = 2.4f, SAT = 1.6f, TINT = .16f, CA = .08f,
            SPEC = 1.0f, SHADOW = .22f, MERGE = 6, TOUCH = .42f, LENS_MAG = 1.05f, LENS_THICK = 15, LENS_CA = .05f;

    /** Background picture under the glass (an image file, resized for the screen). Teal silk turned 180° = the default. */

    // ---------------------------------------------------------------- what the glass sits on (set by the activity)
    private View host;            // the whole app (the glass covers it 1:1)
    private View[] pieces;        // [zone bar, presets tray, brightness bar, colour/white switch, gear, wheel (disc)]
    private ZoneCards cards;
    private ModeSwitch wmode;
    private ColorWheel wheel;
    private CarView car;
    private int[] zoneCols = {0x00aaff, 0xff3366};

    private static final float[] RAD = {33, 33, 39, 26, 22, 999};
    private static final float[] SWELL = {0, 0, 0, 1.06f, 1.1f, 0};

    private final float dens;

    ModernGlass(Context c) {
        super(c);
        dens = getResources().getDisplayMetrics().density;
        setOpaque(true);
        setSurfaceTextureListener(this);
        for (int i = 0; i < 6; i++) press[i] = new Spring(1, 380, 17);
    }

    void bind(View host, View bar, View tray, View slider, ModeSwitch wm, View gear, ColorWheel wh, ZoneCards zc, CarView cv) {
        this.host = host;
        pieces = new View[]{bar, tray, slider, wm, gear, wh};
        wmode = wm;
        wheel = wh;
        cards = zc;
        car = cv;
    }

    /** Zone colours for the glow under the glass (first and last zone); they glide. */
    void glow(int a, int b) {
        if (zoneCols[0] == a && zoneCols[1] == b) return;
        zoneCols[0] = a;
        zoneCols[1] = b;
        GA = rgb3(a);
        GB = rgb3(b);
        markFull();
    }

    /** Something under the glass changed (labels, selection, layout): look again for a while. */
    /** The background's breath: still, except for ~1.8 s after a zone / colour / brightness change (then the same still pose). */
    private static final long BG_DUR = 1800;
    static final boolean WAVE = false;   // the breath is off: too much for the radio's chip (the silk stays still)
    private long bgT0 = -1;
    private float bgT = 0;

    void wave() {
        if (WAVE && bgT0 < 0) {
            bgT0 = SystemClock.uptimeMillis();
            dirty = true;
            run();
        }
    }

    void poke() {
        watch(900);
        labDirty = true;
        dirty = true;
        run();
    }

    // ---------------------------------------------------------------- springs (semi-implicit Euler, 4 substeps), as in the lab
    static final class Spring {
        float x, v, t, k, c;

        Spring(float x, float k, float c) {
            this.x = x;
            this.t = x;
            this.k = k;
            this.c = c;
        }

        void step(float dt) {
            float a = -k * (x - t) - c * v;
            v += a * dt;
            x += v * dt;
        }

        boolean busy() {
            return Math.abs(v) > .0005f || Math.abs(x - t) > .0005f;
        }
    }

    private final Spring[] press = new Spring[6];
    private final Spring lift = new Spring(0, 300, 34.6f), press0 = new Spring(0, 120, 21.9f), touch = new Spring(0, 300, 24), w2x = new Spring(-1, 300, 34.6f);
    private float Tx, Ty;
    private int held = -1;

    // ---------------------------------------------------------------- state measured from the views (dp)
    private final float[] U = new float[24], Q = new float[24], SEL = new float[6], SEL2 = new float[6], LAB = {0, 0, 1, 1};
    private float[] pSel = null, pSelA = null, pSel2A = null;
    private String pSelS = "", pSel2S = "", lastGeo = "", last = "";
    private float[] LA = new float[0];
    private float[] GA, GB, GA0, GB0;
    private boolean dirty = true, labDirty = true, geoDirty = true, rFull = true;
    private long lastGlowFull;
    /** Performance read-out (long-press the title): GL time per frame, frames per second, share of full repaints. */
    static volatile float statMs, statFps, statFull;
    private float rx0 = 1e9f, ry0 = 1e9f, rx1 = -1e9f, ry1 = -1e9f;
    private float lastL = 0, lastTx = 0, pTx = 0, pTy = 0;
    private final float[] carU = new float[4];
    private boolean carOk;
    private long watchUntil = 0, lastFull = 0, prevNs = 0;
    private boolean running;
    private int vw, vh;          // view size, px

    private static float[] rgb3(int c) {
        return new float[]{(c >> 16 & 255) / 255f, (c >> 8 & 255) / 255f, (c & 255) / 255f};
    }

    private void watch(long ms) {
        watchUntil = Math.max(watchUntil, SystemClock.uptimeMillis() + ms);
    }

    private void markFull() {
        rFull = true;
        dirty = true;
    }

    private void mark(float x0, float y0, float x1, float y1) {
        rx0 = Math.min(rx0, x0);
        ry0 = Math.min(ry0, y0);
        rx1 = Math.max(rx1, x1);
        ry1 = Math.max(ry1, y1);
        dirty = true;
    }

    private void markSel(float[] s, float pad) {
        if (s != null && s[2] != 0) mark(s[0] - s[2] - pad, s[1] - s[3] - pad, s[0] + s[2] + pad, s[1] + s[3] + pad);
    }

    private final int[] la = new int[2], lb = new int[2];

    /** Opacity of a view as seen on screen (its own alpha × every parent's up to the app); 0 when hidden. */
    private float alphaOf(View v) {
        float a = 1;
        for (View e = v; e != null && e != host; e = e.getParent() instanceof View ? (View) e.getParent() : null) {
            if (e.getVisibility() != View.VISIBLE) return 0;
            a *= e.getAlpha();
        }
        return a;
    }

    /** Where a view sits, in dp from the app's top-left: centre x, centre y (with its scale), unscaled half width / half height. */
    private boolean geo(View v, float[] o) {
        if (v == null || v.getWidth() == 0) return false;
        v.getLocationInWindow(la);
        host.getLocationInWindow(lb);
        float sx = v.getScaleX(), sy = v.getScaleY();
        o[0] = (la[0] - lb[0] + v.getWidth() * sx / 2f) / dens;
        o[1] = (la[1] - lb[1] + v.getHeight() * sy / 2f) / dens;
        o[2] = v.getWidth() / 2f / dens;
        o[3] = v.getHeight() / 2f / dens;
        o[4] = (la[0] - lb[0]) / dens;   // left / top, as drawn
        o[5] = (la[1] - lb[1]) / dens;
        return true;
    }

    private final float[] g = new float[6];

    /** measure(): read positions / fades of everything the glass follows. Returns true when anything changed. */
    private boolean measure() {
        if (host == null || pieces == null) return false;
        // the car (the background bends around it)
        carOk = false;
        if (car != null && car.getWidth() > 0) {
            android.graphics.RectF cr = new android.graphics.RectF();
            car.getCarRect(cr);
            car.getLocationInWindow(la);
            host.getLocationInWindow(lb);
            float W = host.getWidth(), H = host.getHeight();
            float l = la[0] - lb[0] + cr.left * car.getScaleX(), t = la[1] - lb[1] + cr.top * car.getScaleY();
            float w = cr.width() * car.getScaleX(), h = cr.height() * car.getScaleY();
            carU[0] = (l + w / 2) / W;
            carU[1] = 1 - (t + h / 2) / H;
            carU[2] = w * .62f / W;
            carU[3] = h * .56f / H;
            carOk = W > 0;
        }
        for (int i = 0; i < 6; i++) {
            View e = pieces[i];
            float a = e != null ? alphaOf(e) : 0;
            if (i == 5) {   // the wheel: a round piece of glass around the colour disc (bezel)
                boolean ok = wheel != null && wheel.getWidth() > 0 && wheel.discR() > 0 && geo(wheel, g);
                float R0 = ok ? wheel.discR() / dens + 12 : 0;
                U[i * 4] = ok ? g[4] + wheel.discCx() / dens : 0;
                U[i * 4 + 1] = ok ? g[5] + wheel.discCy() / dens : 0;
                U[i * 4 + 2] = U[i * 4 + 3] = R0;
                Q[i * 4] = R0;
                Q[i * 4 + 1] = 1;
                Q[i * 4 + 2] = ok ? a : 0;
                Q[i * 4 + 3] = 0;
                continue;
            }
            if (!geo(e, g)) {
                a = 0;
                g[0] = g[1] = g[2] = g[3] = 0;
            }
            float sc = press[i].x;
            U[i * 4] = g[0];
            U[i * 4 + 1] = g[1];
            U[i * 4 + 2] = g[2];
            U[i * 4 + 3] = g[3];
            Q[i * 4] = Math.min(RAD[i], Math.min(U[i * 4 + 2], U[i * 4 + 3]));
            Q[i * 4 + 1] = sc;
            Q[i * 4 + 2] = a;
            Q[i * 4 + 3] = 0;
            if (SWELL[i] > 0 && e != null) {
                e.setScaleX(sc);
                e.setScaleY(sc);
            }
        }
        // the zone thumb (flat droplet), in the bar's layout
        float[] th = cards != null ? cards.thumbRect() : null;
        if (th != null && geo(cards, g)) {
            SEL[0] = g[4] + (th[0] + th[2]) / 2f / dens;
            SEL[1] = g[5] + (th[1] + th[3]) / 2f / dens;
            SEL[2] = (th[2] - th[0]) / 2f / dens;
            SEL[3] = (th[3] - th[1]) / 2f / dens;
            SEL[4] = Math.min(28, Math.min(SEL[2], SEL[3]));
            SEL[5] = 0;   // the zone pill is plain drawing in ZoneCards now: no glass droplet, no lens
        } else SEL[5] = 0;
        // the colour / white switch: the same droplet under the chosen button, gliding on a spring
        if (wmode != null && geo(wmode, g) && wmode.getWidth() > 0) {
            float[] b = wmode.onRect();
            float tx = g[4] + (b[0] + b[2]) / 2f / dens;
            if (w2x.x < 0) w2x.x = w2x.t = tx;
            w2x.t = tx;
            SEL2[0] = w2x.x;
            SEL2[1] = g[5] + (b[1] + b[3]) / 2f / dens;
            SEL2[2] = (b[2] - b[0]) / 2f / dens;
            SEL2[3] = (b[3] - b[1]) / 2f / dens;
            SEL2[4] = Math.min(SEL2[2], SEL2[3]);
            SEL2[5] = alphaOf(wmode);
        } else SEL2[5] = 0;
        // the lens lifts while the selection travels or the bar is held, then sinks back: it follows the travel's own curve
        float bell = cards != null && cards.thumbAnim() ? cards.thumbLift() : 0;   // up fast, stays up while it travels, settles
        if (Float.isNaN(press0.x) || Float.isInfinite(press0.x)) {
            press0.x = press0.t;
            press0.v = 0;
        }
        press0.t = cards != null && cards.thumbDrag() ? 1 : (held == 0 ? 1 : 0);
        lift.x = lift.t = 0;   // no lens
        lift.v = 0;
        // label fades count as changes
        int n = cards != null ? cards.cardCount() : 0;
        if (LA.length != n + 1) LA = new float[n + 1];
        float ca = cards != null ? alphaOf(cards) : 0;
        for (int i = 0; i < n; i++) LA[i] = 0;   // the icons are drawn by ZoneCards on top (not into the glass)
        LA[n] = SEL[5];
        {
            String a = key(SEL), b = key(SEL2);
            if (!a.equals(pSelS)) {
                markSel(pSelA, 8);
                markSel(SEL, 8);
                pSelS = a;
                pSelA = SEL.clone();
            }
            if (!b.equals(pSel2S)) {
                markSel(pSel2A, 8);
                markSel(SEL2, 8);
                pSel2S = b;
                pSel2A = SEL2.clone();
            }
        }
        String gk = key(U) + "," + key(Q);
        if (!gk.equals(lastGeo)) {
            lastGeo = gk;
            geoDirty = true;
        }
        String k = gk + "," + key(SEL) + "," + key(SEL2) + "," + key(LA);
        if (!k.equals(last)) {
            last = k;
            labDirty = true;
            return true;
        }
        return false;
    }

    private static String key(float[] a) {
        StringBuilder sb = new StringBuilder(a.length * 6);
        for (float v : a) sb.append(Math.round(v * 100)).append(',');
        return sb.toString();
    }

    // ---------------------------------------------------------------- touch: the glass lights up under the finger; the two small buttons swell
    /** Called by the activity with every touch (before the views get it). */
    void peek(MotionEvent e) {
        if (!running || pieces == null) return;
        int a = e.getActionMasked();
        float x = (e.getRawX()) / dens, y = (e.getRawY()) / dens;
        host.getLocationOnScreen(lb);
        x -= lb[0] / dens;
        y -= lb[1] / dens;
        if (a == MotionEvent.ACTION_DOWN) {
            for (int i = 0; i < 5; i++) {
                View v = pieces[i];
                if (v == null || alphaOf(v) < .05f || !geo(v, g)) continue;
                if (Math.abs(x - g[0]) <= g[2] && Math.abs(y - g[1]) <= g[3]) {
                    held = i;
                    if (SWELL[i] > 0) press[i].t = SWELL[i];
                    Tx = x;
                    Ty = y;
                    touch.t = i == 0 ? 0 : 1;   // no touch light on the zone bar
                    if (i == 0) press0.t = .4f;
                    dirty = true;
                    watch(900);
                    run();
                    break;
                }
            }
        } else if (a == MotionEvent.ACTION_MOVE) {
            if (held >= 0) {
                Tx = x;
                Ty = y;
                dirty = true;
            }
        } else if (a == MotionEvent.ACTION_UP || a == MotionEvent.ACTION_CANCEL) {
            if (held >= 0) {
                press0.t = 0;
                press[held].t = 1;
                touch.t = 0;
                held = -1;
                dirty = true;
                watch(900);
            }
        }
    }

    // ---------------------------------------------------------------- the frame loop (UI thread): springs, measuring, then hand a frame to the GL thread
    private boolean active() {
        return Skin.modern && getVisibility() == VISIBLE && host != null && getParent() instanceof View && ((View) getParent()).getAlpha() > .004f
                && ((View) getParent()).getVisibility() == VISIBLE && surface != null;
    }

    /** Start the loop (it stops by itself while MODERN isn't on screen). */
    void run() {
        if (running) return;
        running = true;
        prevNs = 0;
        Choreographer.getInstance().postFrameCallback(this);
    }

    private boolean wasActive;

    @Override
    public void doFrame(long ns) {
        if (surface == null || host == null) {
            running = false;
            return;
        }
        if (!active()) {   // MODERN off screen or still black under the film: nothing is drawn, look again in a moment
            wasActive = false;
            prevNs = 0;
            Choreographer.getInstance().postFrameCallbackDelayed(this, 100);
            return;
        }
        if (!wasActive) {   // back on screen: measure everything and repaint it all
            wasActive = true;
            rFull = true;
            labDirty = true;
            labSig = "";
            last = "";
            dirty = true;
            watch(1500);
        }
        float dt = prevNs == 0 ? 1 / 60f : Math.min(.05f, (ns - prevNs) / 1e9f);
        prevNs = ns;
        long now = SystemClock.uptimeMillis();
        Spring[] sp = {press[0], press[1], press[2], press[3], press[4], press[5], lift, touch, w2x, press0};
        for (int k = 0; k < 4; k++) for (Spring s : sp) s.step(dt / 4);
        boolean any = false;
        for (Spring s : sp) any |= s.busy();
        if (any) dirty = true;
        else for (Spring s : sp) {
            s.x = s.t;
            s.v = 0;
        }
        if (bgT0 >= 0) {
            float q = Math.min(1, (now - bgT0) / (float) BG_DUR);
            bgT = q * q * (3 - 2 * q);
            if (q >= 1) {
                bgT0 = -1;
                bgT = 0;
            }
            rFull = true;
            dirty = true;
        }
        boolean busyP = w2x.busy() || press0.busy();
        for (int i = 0; i < 6; i++) busyP |= press[i].busy();
        boolean za = false;   // the pill moving no longer touches the glass
        if (now < watchUntil || held == 0 || busyP || za || now - lastFull > 500) {
            lastFull = now;
            if (measure()) dirty = true;
        }
        if (GA == null) {
            GA = rgb3(zoneCols[0]);
            GB = rgb3(zoneCols[1]);
        }
        if (GA0 == null) {
            GA0 = GA.clone();
            GB0 = GB.clone();
        }
        {   // glow colours glide
            float f = (float) (1 - Math.exp(-dt / .16));
            float m = 0;
            for (int i = 0; i < 3; i++) {
                GA0[i] += (GA[i] - GA0[i]) * f;
                GB0[i] += (GB[i] - GB0[i]) * f;
                m = Math.max(m, Math.max(Math.abs(GA[i] - GA0[i]), Math.abs(GB[i] - GB0[i])));
            }
            if (m > .002f) {
                if (now - lastGlowFull > 66) {   // the glow glide repaints everything: at most ~15 times a second
                    lastGlowFull = now;
                    markFull();
                }
            }
            else if (m > 0) {
                GA0 = GA.clone();
                GB0 = GB.clone();
                markFull();
            }
        }
        if (labDirty) dirty = true;
        {   // the flat droplet fades while the lens is up
            float Lc = lift.x;
            if (Math.abs(Lc - lastL) > 1e-4f) {
                markSel(SEL, 8);
                lastL = Lc;
            }
        }
        {   // light under the finger
            float tx = Math.max(0, touch.x);
            if (tx > 5e-4f || lastTx > 5e-4f) {
                float R0 = 150;
                mark(pTx - R0, pTy - R0, pTx + R0, pTy + R0);
                mark(Tx - R0, Ty - R0, Tx + R0, Ty + R0);
                pTx = Tx;
                pTy = Ty;
            }
            lastTx = tx;
        }
        if (dirty) {
            if (labDirty) drawLabels();
            submit();
            dirty = false;
        }
        Choreographer.getInstance().postFrameCallback(this);
    }

    // ---------------------------------------------------------------- the zone labels, drawn into a small texture (so the lens magnifies them)
    private Bitmap labBmp, labBmp2;   // as they rest | all in their colours (the lens shows this one, as iOS)
    private final Object labLock = new Object();
    private boolean labNew;
    private String labSig = "";

    private void drawLabels() {
        labDirty = false;
        if (cards == null || cards.getWidth() == 0 || !geo(cards, g)) return;
        float K = renderK();
        float m = 24;
        float X0 = g[4] - m, Y0 = g[5] - m, W0 = cards.getWidth() / dens + 2 * m, H0 = cards.getHeight() / dens + 2 * m;
        String sg = cards.labelSignature() + "|" + key(LA) + "|" + X0 + "," + Y0 + "," + W0 + "," + H0;
        if (sg.equals(labSig)) return;
        labSig = sg;
        LAB[0] = X0;
        LAB[1] = Y0;
        LAB[2] = W0;
        LAB[3] = H0;
        int pw = (int) Math.ceil(W0 * K), ph = (int) Math.ceil(H0 * K);
        synchronized (labLock) {
            if (labBmp == null || labBmp.getWidth() != pw || labBmp.getHeight() != ph) {
                labBmp = Bitmap.createBitmap(pw, ph, Bitmap.Config.ARGB_8888);
                labBmp2 = Bitmap.createBitmap(pw, ph, Bitmap.Config.ARGB_8888);
            }
            for (int pass = 0; pass < 2; pass++) {
                Bitmap bm = pass == 0 ? labBmp : labBmp2;
                bm.eraseColor(0);
                Canvas c = new Canvas(bm);
                // flipped (row 0 = bottom), as WebGL's UNPACK_FLIP_Y: the shader samples it the same way
                c.translate(0, ph);
                c.scale(1, -1);
                c.scale(K, K);
                c.translate(m, m);
                cards.drawLabels(c, LA, Math.max(.001f, alphaOf(cards)), pass == 1);
            }
            labNew = true;
        }
        mark(X0, Y0, X0 + W0, Y0 + H0);
    }

    private float renderK() {
        return Math.min(1f, dens);   // the radio's chip: never more than 1 px per dp
    }

    // ---------------------------------------------------------------- hand-over to the GL thread
    private static final class Frame {
        float[] U = new float[24], Q = new float[24], SEL = new float[6], SEL2 = new float[6], LAB = new float[4], carU = new float[4];
        float[] GA = new float[3], GB = new float[3], lens = new float[8];
        float T0x, T0y, touchS, L, sel5, bgT;
        boolean full, geo, lensOn, useW;
        float x0, y0, x1, y1;   // dirty rect, dp (x1 < x0 = nothing)
    }

    private final Object lock = new Object();
    private Frame pending;
    private GLThread gl;
    private SurfaceTexture surface;

    private void submit() {
        Frame f = new Frame();
        System.arraycopy(U, 0, f.U, 0, 24);
        System.arraycopy(Q, 0, f.Q, 0, 24);
        System.arraycopy(SEL, 0, f.SEL, 0, 6);
        System.arraycopy(SEL2, 0, f.SEL2, 0, 6);
        System.arraycopy(LAB, 0, f.LAB, 0, 4);
        System.arraycopy(carU, 0, f.carU, 0, 4);
        System.arraycopy(GA0, 0, f.GA, 0, 3);
        System.arraycopy(GB0, 0, f.GB, 0, 3);
        f.useW = carOk;   // background still: its bend around the car is baked
        f.T0x = Tx;
        f.T0y = Ty;
        f.touchS = Math.max(0, touch.x) * TOUCH;
        float L = Math.max(0, lift.x);
        f.L = L;
        f.lensOn = L > .003f && SEL[5] > 0;
        // the lifted lens is bigger than the bar (it overhangs it a little, as iOS) and magnifies what is under it
        float lf = Math.max(0, Math.min(1, lift.x)), grow = 0,   // no lift: the pill turns to glass at its own size
                lhh = SEL[3] + grow, lhw = SEL[2] + grow * .8f;
        float lcx = Math.max(U[0] - U[2] + lhw - 7, Math.min(U[0] + U[2] - lhw + 7, SEL[0]));
        f.lens[0] = lcx;
        f.lens[1] = U[1];
        f.lens[2] = Math.max(1, lhw);
        f.lens[3] = Math.max(1, lhh);
        f.lens[4] = Math.min(lhw, lhh);
        f.lens[5] = Math.min(1, L) * (SEL[5] > 0 ? 1 : 0);   // glass fades with the lift (long, soft)   // the lens is solid glass almost at once; its size and zoom follow the lift
        f.lens[6] = 1 + (LENS_MAG - 1) * Math.min(1, L);
        f.geo = geoDirty;
        geoDirty = false;
        f.bgT = bgT;
        f.full = rFull;
        f.x0 = rx0;
        f.y0 = ry0;
        f.x1 = rx1;
        f.y1 = ry1;
        rFull = false;
        rx0 = ry0 = 1e9f;
        rx1 = ry1 = -1e9f;
        synchronized (lock) {
            if (pending != null) {   // not drawn yet: nothing it asked for may be lost
                f.full |= pending.full;
                f.geo |= pending.geo;
                f.x0 = Math.min(f.x0, pending.x0);
                f.y0 = Math.min(f.y0, pending.y0);
                f.x1 = Math.max(f.x1, pending.x1);
                f.y1 = Math.max(f.y1, pending.y1);
            }
            pending = f;
            lock.notifyAll();
        }
    }

    // ---------------------------------------------------------------- TextureView
    @Override
    public void onSurfaceTextureAvailable(SurfaceTexture st, int w, int h) {
        surface = st;
        vw = w;
        vh = h;
        float K = renderK();
        int PW = Math.round(w / dens * K), PH = Math.round(h / dens * K);
        if (PW != w || PH != h) st.setDefaultBufferSize(PW, PH);
        gl = new GLThread(st, PW, PH, K);
        gl.start();
        rFull = true;
        geoDirty = true;
        labDirty = true;
        labSig = "";
        dirty = true;
        watch(1500);
        run();
    }

    @Override
    public void onSurfaceTextureSizeChanged(SurfaceTexture st, int w, int h) {
        // the app's size never changes on the radio; a new size = start over
        onSurfaceTextureDestroyed(st);
        onSurfaceTextureAvailable(st, w, h);
    }

    @Override
    public boolean onSurfaceTextureDestroyed(SurfaceTexture st) {
        if (gl != null) gl.quit();
        gl = null;
        surface = null;
        return true;
    }

    @Override
    public void onSurfaceTextureUpdated(SurfaceTexture st) {
    }

    // ================================================================ GL thread
    private final class GLThread extends Thread {
        private final SurfaceTexture st;
        private final int PW, PH;
        private final float K;
        private volatile boolean quit;
        private EGLDisplay dpy;
        private EGLContext ctx;
        private EGLSurface surf;

        GLThread(SurfaceTexture st, int pw, int ph, float k) {
            super("ModernGlass");
            this.st = st;
            PW = pw;
            PH = ph;
            K = k;
        }

        void quit() {
            quit = true;
            synchronized (lock) {
                lock.notifyAll();
            }
            try {
                join(500);
            } catch (InterruptedException ignored) {
            }
        }

        @Override
        public void run() {
            try {
                if (!initEgl()) return;
                if (!initGl()) return;
                while (!quit) {
                    Frame f;
                    synchronized (lock) {
                        while (pending == null && !quit) {
                            try {
                                lock.wait();
                            } catch (InterruptedException e) {
                                return;
                            }
                        }
                        f = pending;
                        pending = null;
                    }
                    if (quit || f == null) break;
                    long t0 = System.nanoTime();
                    render(f);
                    if (!EGL14.eglSwapBuffers(dpy, surf)) break;
                    long t1 = System.nanoTime();
                    stN++;
                    stMs += (t1 - t0) / 1e6f;
                    if (f.full) stFull++;
                    if (t1 - stT0 > 1_000_000_000L) {
                        float s = (t1 - stT0) / 1e9f;
                        statMs = stMs / stN;
                        statFps = stN / s;
                        statFull = stFull / (float) stN;
                        stN = stFull = 0;
                        stMs = 0;
                        stT0 = t1;
                    }
                }
            } catch (Throwable t) {
                android.util.Log.w("ModernGlass", "glass", t);
            } finally {
                releaseEgl();
            }
        }

        private boolean initEgl() {
            dpy = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY);
            int[] v = new int[2];
            if (!EGL14.eglInitialize(dpy, v, 0, v, 1)) return false;
            int[] attr = {EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT, EGL14.EGL_RED_SIZE, 8, EGL14.EGL_GREEN_SIZE, 8, EGL14.EGL_BLUE_SIZE, 8,
                    EGL14.EGL_ALPHA_SIZE, 8, EGL14.EGL_DEPTH_SIZE, 0, EGL14.EGL_STENCIL_SIZE, 0, EGL14.EGL_NONE};
            EGLConfig[] cfg = new EGLConfig[1];
            int[] n = new int[1];
            if (!EGL14.eglChooseConfig(dpy, attr, 0, cfg, 0, 1, n, 0) || n[0] == 0) return false;
            ctx = EGL14.eglCreateContext(dpy, cfg[0], EGL14.EGL_NO_CONTEXT, new int[]{EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE}, 0);
            if (ctx == null || ctx == EGL14.EGL_NO_CONTEXT) return false;
            surf = EGL14.eglCreateWindowSurface(dpy, cfg[0], st, new int[]{EGL14.EGL_NONE}, 0);
            if (surf == null || surf == EGL14.EGL_NO_SURFACE) return false;
            return EGL14.eglMakeCurrent(dpy, surf, surf, ctx);
        }

        private void releaseEgl() {
            if (dpy == null) return;
            EGL14.eglMakeCurrent(dpy, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT);
            if (surf != null) EGL14.eglDestroySurface(dpy, surf);
            if (ctx != null) EGL14.eglDestroyContext(dpy, ctx);
            EGL14.eglTerminate(dpy);
            dpy = null;
        }

        // ---- programs
        private final class Prog {
            final int p;
            final HashMap<String, Integer> u = new HashMap<>();

            Prog(String fs) {
                p = GLES20.glCreateProgram();
                GLES20.glAttachShader(p, shader(GLES20.GL_VERTEX_SHADER, GlassShaders.VS));
                GLES20.glAttachShader(p, shader(GLES20.GL_FRAGMENT_SHADER, fs));
                GLES20.glBindAttribLocation(p, 0, "a");
                GLES20.glLinkProgram(p);
                int[] ok = new int[1];
                GLES20.glGetProgramiv(p, GLES20.GL_LINK_STATUS, ok, 0);
                if (ok[0] == 0) throw new RuntimeException(GLES20.glGetProgramInfoLog(p));
            }

            int u(String n) {
                Integer l = u.get(n);
                if (l == null) {
                    l = GLES20.glGetUniformLocation(p, n);
                    u.put(n, l);
                }
                return l;
            }
        }

        private int shader(int type, String src) {
            int s = GLES20.glCreateShader(type);
            GLES20.glShaderSource(s, src);
            GLES20.glCompileShader(s);
            int[] ok = new int[1];
            GLES20.glGetShaderiv(s, GLES20.GL_COMPILE_STATUS, ok, 0);
            if (ok[0] == 0) throw new RuntimeException(GLES20.glGetShaderInfoLog(s));
            return s;
        }

        private final class Fbo {
            final int t, f, w, h;

            Fbo(int w, int h, boolean nearest) {
                this.w = w;
                this.h = h;
                t = tex(w, h, nearest);
                int[] a = new int[1];
                GLES20.glGenFramebuffers(1, a, 0);
                f = a[0];
                GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, f);
                GLES20.glFramebufferTexture2D(GLES20.GL_FRAMEBUFFER, GLES20.GL_COLOR_ATTACHMENT0, GLES20.GL_TEXTURE_2D, t, 0);
            }
        }

        private int tex(int w, int h, boolean nearest) {
            int[] a = new int[1];
            GLES20.glGenTextures(1, a, 0);
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, a[0]);
            int flt = nearest ? GLES20.GL_NEAREST : GLES20.GL_LINEAR;
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, flt);
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, flt);
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE);
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE);
            if (w > 0) GLES20.glTexImage2D(GLES20.GL_TEXTURE_2D, 0, GLES20.GL_RGBA, w, h, 0, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE,
                    w == 1 && h == 1 ? ByteBuffer.allocateDirect(4) : null);
            return a[0];
        }

        private Prog pDown, pBlur, pComp, pLens, pGeo, pCopy, pWarp, pSilk;
        private int stN, stFull;
        private float stMs;
        private long stT0 = System.nanoTime();
        private int sharp, labT, labT2;
        private Fbo half, hb, qa, qb, scn, geo, hW, qW;
        private String warpKey = "";
        private boolean baked;

        private boolean initGl() {
            try {
                pDown = new Prog(GlassShaders.DOWN);
                pBlur = new Prog(GlassShaders.BLUR);
                pComp = new Prog(GlassShaders.COMP);
                pLens = new Prog(GlassShaders.LENS);
                pGeo = new Prog(GlassShaders.GEO);
                pCopy = new Prog(GlassShaders.COPY);
                pWarp = new Prog(GlassShaders.WARP);
                pSilk = new Prog(GlassShaders.SILK);
            } catch (RuntimeException e) {
                android.util.Log.w("ModernGlass", "glass shader " + e.getMessage());
                return false;
            }
            FloatBuffer vb = ByteBuffer.allocateDirect(8 * 4).order(ByteOrder.nativeOrder()).asFloatBuffer();
            vb.put(new float[]{-1, -1, 1, -1, -1, 1, 1, 1}).position(0);
            int[] b = new int[1];
            GLES20.glGenBuffers(1, b, 0);
            GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, b[0]);
            GLES20.glBufferData(GLES20.GL_ARRAY_BUFFER, 8 * 4, vb, GLES20.GL_STATIC_DRAW);
            GLES20.glEnableVertexAttribArray(0);
            GLES20.glVertexAttribPointer(0, 2, GLES20.GL_FLOAT, false, 0, 0);
            sharp = tex(0, 0, false);
            labT = tex(1, 1, false);   // empty (transparent) until the first labels arrive
            labT2 = tex(1, 1, false);
            half = new Fbo(PW >> 1, PH >> 1, false);
            hb = new Fbo(PW >> 1, PH >> 1, false);
            qa = new Fbo(PW >> 2, PH >> 2, false);
            qb = new Fbo(PW >> 2, PH >> 2, false);
            scn = new Fbo(PW, PH, false);
            hW = new Fbo(PW >> 1, PH >> 1, false);
            qW = new Fbo(PW >> 2, PH >> 2, false);
            geo = new Fbo(PW, PH, true);
            return true;
        }

        private interface Set {
            void set(Prog p);
        }

        private void pass(Prog pr, Fbo target, int src, Set s) {
            GLES20.glUseProgram(pr.p);
            GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, target != null ? target.f : 0);
            GLES20.glViewport(0, 0, target != null ? target.w : PW, target != null ? target.h : PH);
            GLES20.glActiveTexture(GLES20.GL_TEXTURE0);
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, src);
            int t = pr.u("t");
            if (t >= 0) GLES20.glUniform1i(t, 0);
            if (s != null) s.set(pr);
            GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4);
        }

        /** The content under the glass: the navy silk drawn in code (SILK) straight at half resolution, softened; blurred copies for the frost. */
        private float bakedT = -1;

        private void rebuild(final float t) {
            bakedT = t;
            pass(pSilk, half, 0, p -> {
                GLES20.glUniform2f(p.u("R"), half.w, half.h);
                GLES20.glUniform1f(p.u("T"), t);
            });
            pass(pDown, qa, half.t, p -> GLES20.glUniform2f(p.u("px"), 1f / half.w, 1f / half.h));
            final float r = BLUR;
            for (int k = 0; k < 2; k++) {
                pass(pBlur, qb, qa.t, p -> GLES20.glUniform2f(p.u("dir"), r / qa.w, 0));
                pass(pBlur, qa, qb.t, p -> GLES20.glUniform2f(p.u("dir"), 0, r / qa.h));
            }
            // the picture itself softened (~30 %): a blurred half-res copy becomes the base the glass sits on
            final float sr = SOFT;
            pass(pBlur, hb, half.t, p -> GLES20.glUniform2f(p.u("dir"), sr / half.w, 0));
            pass(pBlur, half, hb.t, p -> GLES20.glUniform2f(p.u("dir"), 0, sr / half.h));
            baked = true;
            warpKey = "";
        }

        private void render(final Frame f) {
            boolean full = f.full;
            if (!baked || f.bgT != bakedT) {   // the silk is redrawn only while it breathes
                rebuild(f.bgT);
                full = true;
            }
            synchronized (labLock) {
                if (labNew && labBmp != null) {
                    GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, labT);
                    GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, labBmp, 0);
                    GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, labT2);
                    GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, labBmp2, 0);
                    labNew = false;
                }
            }
            // background bend baked into the textures while the background stands still
            final boolean useW = f.useW;
            if (useW) {
                String wk = String.format(java.util.Locale.ROOT, "%.4f,%.4f,%.4f,%.4f", f.carU[0], f.carU[1], f.carU[2], f.carU[3]);
                if (!wk.equals(warpKey)) {
                    warpKey = wk;
                    full = true;
                    pass(pWarp, hW, half.t, p -> GLES20.glUniform4f(p.u("uCar"), f.carU[0], f.carU[1], f.carU[2], f.carU[3]));
                    pass(pWarp, qW, qa.t, p -> GLES20.glUniform4f(p.u("uCar"), f.carU[0], f.carU[1], f.carU[2], f.carU[3]));
                }
            }
            if (f.geo) {
                full = true;
                pass(pGeo, geo, 0, p -> {
                    GLES20.glUniform2f(p.u("uRes"), PW, PH);
                    GLES20.glUniform1f(p.u("uDpr"), K);
                    GLES20.glUniform4fv(p.u("uS"), 6, f.U, 0);
                    GLES20.glUniform4fv(p.u("uQ"), 6, f.Q, 0);
                    GLES20.glUniform1f(p.u("uMerge"), MERGE);
                    GLES20.glUniform1f(p.u("uBevel"), BEVEL);
                    GLES20.glUniform1f(p.u("uThick"), THICK);
                    GLES20.glUniform1f(p.u("uIor"), IOR);
                    GLES20.glUniform1f(p.u("uShadow"), SHADOW);
                });
            }
            // repaint only what changed (labels, droplets, finger light); everything else keeps its last pixels
            int[] sc = null;
            if (!full) {
                if (f.x1 < f.x0) sc = new int[]{0, 0, 0, 0};
                else {
                    int x0 = Math.max(0, (int) Math.floor(f.x0 * K) - 2), x1 = Math.min(PW, (int) Math.ceil(f.x1 * K) + 2);
                    int y0 = Math.max(0, (int) Math.floor(f.y0 * K) - 2), y1 = Math.min(PH, (int) Math.ceil(f.y1 * K) + 2);
                    sc = new int[]{x0, PH - y1, Math.max(0, x1 - x0), Math.max(0, y1 - y0)};
                }
            }
            if (sc == null || (sc[2] > 0 && sc[3] > 0)) {
                if (sc != null) {
                    GLES20.glEnable(GLES20.GL_SCISSOR_TEST);
                    GLES20.glScissor(sc[0], sc[1], sc[2], sc[3]);
                }
                pass(pComp, scn, useW ? hW.t : half.t, p -> {   // base = the softened half-res picture (pre-bent around the car while still)
                    GLES20.glActiveTexture(GLES20.GL_TEXTURE3);
                    GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, geo.t);
                    GLES20.glUniform1i(p.u("uGeo"), 3);
                    GLES20.glActiveTexture(GLES20.GL_TEXTURE1);
                    GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, useW ? qW.t : qa.t);
                    GLES20.glUniform1i(p.u("uBlur"), 1);
                    GLES20.glUniform1i(p.u("uSharp"), 0);
                    GLES20.glUniform1f(p.u("uWarped"), useW ? 1 : 0);
                    GLES20.glActiveTexture(GLES20.GL_TEXTURE2);
                    GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, labT);
                    GLES20.glUniform1i(p.u("uLab"), 2);
                    GLES20.glActiveTexture(GLES20.GL_TEXTURE4);
                    GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, labT2);
                    GLES20.glUniform1i(p.u("uLab2"), 4);
                    GLES20.glUniform2f(p.u("uRes"), PW, PH);
                    GLES20.glUniform1f(p.u("uDpr"), K);
                    GLES20.glUniform4f(p.u("uSel"), f.SEL[0], f.SEL[1], f.SEL[2], f.SEL[3]);
                    GLES20.glUniform2f(p.u("uSelQ"), f.SEL[4], f.SEL[5] * (1 - Math.min(1, f.L)));
                    GLES20.glUniform4f(p.u("uSel2"), f.SEL2[0], f.SEL2[1], f.SEL2[2], f.SEL2[3]);
                    GLES20.glUniform2f(p.u("uSel2Q"), f.SEL2[4], f.SEL2[5]);
                    GLES20.glUniform4f(p.u("uLabR"), f.LAB[0], f.LAB[1], f.LAB[2], f.LAB[3]);
                    GLES20.glUniform4f(p.u("uT"), f.T0x, f.T0y, 64, f.touchS);
                    GLES20.glUniform1f(p.u("uFrost"), FROST);
                    GLES20.glUniform1f(p.u("uSat"), SAT);
                    GLES20.glUniform1f(p.u("uTint"), TINT);
                    GLES20.glUniform1f(p.u("uCA"), CA);
                    GLES20.glUniform1f(p.u("uSpec"), SPEC);
                    GLES20.glUniform4f(p.u("uCar"), f.carU[0], f.carU[1], f.carU[2], f.carU[3]);
                    GLES20.glUniform3fv(p.u("uGa"), 1, f.GA, 0);
                    GLES20.glUniform3fv(p.u("uGb"), 1, f.GB, 0);
                    GLES20.glActiveTexture(GLES20.GL_TEXTURE0);
                });
                if (sc != null) GLES20.glDisable(GLES20.GL_SCISSOR_TEST);
            }
            if (!f.lensOn) pass(pCopy, null, scn.t, null);
            else pass(pLens, null, scn.t, p -> {
                GLES20.glUniform1i(p.u("uScn"), 0);
                GLES20.glActiveTexture(GLES20.GL_TEXTURE1);
                GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, labT2);
                GLES20.glUniform1i(p.u("uLab2"), 1);
                GLES20.glActiveTexture(GLES20.GL_TEXTURE0);
                GLES20.glUniform4f(p.u("uLabR"), f.LAB[0], f.LAB[1], f.LAB[2], f.LAB[3]);
                GLES20.glUniform2f(p.u("uRes"), PW, PH);
                GLES20.glUniform1f(p.u("uDpr"), K);
                GLES20.glUniform4f(p.u("uL"), f.lens[0], f.lens[1], f.lens[2], f.lens[3]);
                GLES20.glUniform2f(p.u("uLC"), f.SEL[0], f.SEL[1]);
                GLES20.glUniform4f(p.u("uLQ"), f.lens[4], f.lens[5], f.lens[6], 0);
                GLES20.glUniform1f(p.u("uThick"), LENS_THICK);
                GLES20.glUniform1f(p.u("uIor"), IOR);
                GLES20.glUniform1f(p.u("uSpec"), SPEC);
                GLES20.glUniform1f(p.u("uCA"), LENS_CA);
            });
        }
    }
}
