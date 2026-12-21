package com.luke.aurisled;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffXfermode;
import android.graphics.RadialGradient;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.media.MediaPlayer;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.MotionEvent;
import android.view.View;

import java.util.Random;

/**
 * EASTER EGG (Star Wars 50), Bobas' targeting console: hold the Empire emblem for 2 s.
 * The panel fades to black, the console fades in: a target hops round the scope, LOCK, PEW PEW (8 shots, the doors
 * flash green with every one), the target breaks up and is gone, the scope sinks back; then it fades to black and the
 * panel comes back. Tap = abort. Built from his stills (egg_*.webp) in the 1280x720 design space, pinned to the bottom.
 */
final class EggView extends View {

    interface Host {
        /** LEDs during the egg: dash, feet, doors as final RGB (already scaled by level). */
        /** flash: the green shot colour for DESKA + DRZWI, sent as is; -1 = none. */
        void onEggLeds(int dash, int feet, int flash);
        void onEggEnd();
    }

    // timeline (ms)
    private static final int LOCK0 = 5200, FIRE0 = 6100, BOOM0 = 8266, BOOM1 = 8436, EMPTY0 = 8436, EMPTY1 = 11436, END = 12436;
    private static final int RED = 0xFF0000, PALE = 0x8CC8FF;   // pure red: the tiny green/blue in the old one turned the strips pinkish
    private static final long BLACK = 420;   // the panel fades to black before the egg comes in

    private final Host host;
    private final Handler h = new Handler(Looper.getMainLooper());
    private final Random rnd = new Random();
    private final Paint img = new Paint(Paint.FILTER_BITMAP_FLAG);
    private final Paint add = new Paint(Paint.FILTER_BITMAP_FLAG);
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint soft = new Paint(Paint.FILTER_BITMAP_FLAG);
    private final RectF r = new RectF();
    private final Rect src = new Rect();
    private final Path path = new Path();
    private final int[] shots = new int[8];
    private final Bitmap base, dark, jit, green, lempty, lock;
    private final Bitmap[] lamp = new Bitmap[2];
    private final String[] SH = {"ul", "low", "lr", "near", "ll", "jll", "jcen", "lock"};
    private final Bitmap[] ship = new Bitmap[SH.length];
    private final int[][] SHXY = {{395, 213}, {497, 362}, {644, 360}, {533, 288}, {400, 370}, {400, 370}, {540, 318}, {470, 282}};
    // search path: [sprite, start ms, jump sprite (-1 none), how long it shows]
    private final int[][] HOPS = {{0, 1000, -1, 0}, {2, 1650, -1, 0}, {4, 2250, 5, 140}, {1, 2900, -1, 0}, {0, 3450, -1, 0},
            {3, 4000, -1, 0}, {2, 4500, -1, 0}, {6, 4950, 6, 1000000000}};
    private final Bitmap noise;
    private final BitmapShader noiseShader;

    private MediaPlayer au;
    private boolean running;
    private long tBlack, t0, tOut, tAbort;
    private int lastT;
    private long jitUntil, jitNext;
    private float jx, jy;
    private final float[] lampLv = {1, 1};
    private final boolean[] lampOn = {true, true};
    private final long[] lampNext = new long[2];

    private Bitmap bmp(String n) {
        int id = getResources().getIdentifier(n, "drawable", getContext().getPackageName());
        BitmapFactory.Options o = new BitmapFactory.Options();
        o.inScaled = false;
        return id == 0 ? null : BitmapFactory.decodeResource(getResources(), id, o);
    }

    EggView(Context c, Host host) {
        super(c);
        this.host = host;
        setVisibility(GONE);
        base = bmp("egg_base");
        dark = bmp("egg_dark");
        jit = bmp("egg_jit");
        green = bmp("egg_green");
        lempty = bmp("egg_lempty");
        lamp[0] = bmp("egg_lamp0");
        lamp[1] = bmp("egg_lamp1");
        for (int i = 0; i < SH.length; i++) ship[i] = bmp("egg_ship_" + SH[i]);
        lock = ship[7];
        add.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.ADD));
        for (int v = 0; v < 8; v++) shots[v] = (int) Math.floor(FIRE0 + v * 1000 / 6.0);
        noise = Bitmap.createBitmap(256, 256, Bitmap.Config.ARGB_8888);
        int[] px = new int[256 * 256];
        for (int i = 0; i < px.length; i++) {
            int v = rnd.nextInt(256);
            px[i] = 0xFF000000 | v << 16 | v << 8 | v;
        }
        noise.setPixels(px, 0, 256, 0, 0, 256, 256);
        noiseShader = new BitmapShader(noise, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT);
        soft.setShader(noiseShader);
        if (Build.VERSION.SDK_INT >= 29) soft.setBlendMode(android.graphics.BlendMode.SOFT_LIGHT);
        else soft.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.OVERLAY));
    }

    boolean running() {
        return running;
    }

    void play() {
        if (running) return;
        running = true;
        tBlack = SystemClock.uptimeMillis();
        t0 = 0;
        tOut = 0;
        tAbort = 0;
        lastDraw = 0;
        setVisibility(VISIBLE);
        bringToFront();
        h.removeCallbacks(frame);
        h.post(frame);
    }

    private void startEgg() {
        t0 = SystemClock.uptimeMillis();
        lastT = 0;
        jitUntil = 0;
        jitNext = 0;
        for (int k = 0; k < 2; k++) {
            lampNext[k] = 0;
            lampLv[k] = 1;
        }
        try {
            int id = getResources().getIdentifier("egg_audio2", "raw", getContext().getPackageName());
            if (id != 0) {
                au = Sfx.player(getContext(), id);
                if (au != null) au.start();
            }
        } catch (Exception ignored) {
        }
    }

    private void stopAudio() {
        if (au != null) {
            try {
                au.stop();
            } catch (Exception ignored) {
            }
            au.release();
            au = null;
        }
    }

    /** Abort (tap): the console fades to black, then the panel comes back. */
    void abort() {
        if (!running || tAbort != 0) return;
        tAbort = SystemClock.uptimeMillis();
        stopAudio();
    }

    private long lastDraw;

    private final Runnable frame = new Runnable() {
        @Override
        public void run() {
            if (!running) return;
            long now = SystemClock.uptimeMillis();
            // safety net: if it is not being drawn (covered / not laid out), or overran, or an abort stalled, end it
            // instead of keeping the app locked behind an invisible view
            if ((lastDraw != 0 && now - lastDraw > 1500) || (lastDraw == 0 && now - tBlack > 1500)
                    || now - tBlack > END + BLACK + 3000 || (tAbort != 0 && now - tAbort > 2500)) {
                finish();
                return;
            }
            invalidate();
            h.postDelayed(this, 16);
        }
    };

    private void finish() {
        running = false;
        h.removeCallbacks(frame);
        stopAudio();
        setVisibility(GONE);
        host.onEggEnd();
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        if (!running) return false;
        if (e.getActionMasked() == MotionEvent.ACTION_DOWN) abort();
        return true;   // the console swallows touches while it runs
    }

    private static int mix(int a, int b, float q) {
        q = Math.max(0, Math.min(1, q));
        int r = Math.round(((a >> 16) & 255) * (1 - q) + ((b >> 16) & 255) * q);
        int g = Math.round(((a >> 8) & 255) * (1 - q) + ((b >> 8) & 255) * q);
        int bl = Math.round((a & 255) * (1 - q) + (b & 255) * q);
        return r << 16 | g << 8 | bl;
    }

    private static int scale(int c, float k) {
        k = Math.max(0, Math.min(1, k));
        return Math.round(((c >> 16) & 255) * k) << 16 | Math.round(((c >> 8) & 255) * k) << 8 | Math.round((c & 255) * k);
    }

    @Override
    protected void onDraw(Canvas c) {
        long now = SystemClock.uptimeMillis();
        lastDraw = now;
        // black in front of the panel, the console over it
        float blk, eggA = 0;
        if (t0 == 0) {
            blk = Math.min(1, (now - tBlack) / 400f);
            if (now - tBlack >= BLACK && tAbort == 0) startEgg();
            else if (tAbort != 0) {   // aborted while still going dark
                finish();
                return;
            }
        } else blk = 1;
        int t = t0 == 0 ? -1 : (int) (now - t0);
        if (t >= 0) {
            eggA = Math.min(1, t / 1000f);
            if (t >= EMPTY1) eggA = Math.max(0, 1 - (t - EMPTY1) / 1000f);
            if (tAbort != 0) eggA = Math.min(eggA, Math.max(0, 1 - (now - tAbort) / 1000f));
            boolean ending = t >= END || (tAbort != 0 && now - tAbort >= 1000);
            if (ending) {
                if (tOut == 0) {
                    tOut = now;
                    stopAudio();
                    host.onEggEnd();   // your colours come back
                }
                blk = Math.max(0, 1 - (now - tOut) / 400f);
                eggA = 0;
                if (blk <= 0) {
                    running = false;
                    h.removeCallbacks(frame);
                    setVisibility(GONE);
                    return;
                }
            } else if (tAbort == 0) leds(t);
        }
        c.drawColor(Math.round(blk * 255) << 24);
        if (t < 0 || eggA <= 0) return;
        float k2 = getWidth() / 1280f, oy = getHeight() - 720 * k2;
        int layer = c.saveLayerAlpha(0, 0, getWidth(), getHeight(), Math.round(eggA * 255));
        c.translate(0, oy);
        c.scale(k2, k2);
        drawConsole(c, t);
        c.restoreToCount(layer);
    }

    private void leds(int t) {
        int dash, feet = RED, doors;
        dash = RED;
        if (t >= LOCK0 && t < BOOM0) dash = mix(RED, PALE, (t - LOCK0) / 90f);
        else if (t >= BOOM0 && t < BOOM0 + 150) dash = mix(PALE, RED, (t - BOOM0) / 150f);
        boolean shot = false, burst = t >= shots[0] && t < shots[shots.length - 1] + 167;
        for (int s0 : shots) if (t >= s0 && t - s0 < 100) shot = true;
        // DESKA + DRZWI: each shot green for 100 ms, then dark until the next (green -> dark -> green blinks clearly on the strips;
        // green -> red ran together into one long green); after the last shot straight back to red
        doors = burst ? (shot ? 0x00FF00 : 0x000000) : -1;
        host.onEggLeds(dash, feet, doors);
    }

    private void blitAt(Canvas c, Bitmap b, float x, float y, Paint pp) {
        if (b != null) c.drawBitmap(b, x, y, pp);
    }

    private int pos(int t) {
        int i = -1;
        for (int k = 0; k < HOPS.length; k++) if (t >= HOPS[k][1]) i = k;
        return i;
    }

    private void sprite(Canvas c, int n, float a, float dx, float dy) {
        if (a <= 0 || ship[n] == null) return;
        add.setAlpha(Math.round(Math.min(1, a) * 255));
        c.drawBitmap(ship[n], SHXY[n][0] + dx, SHXY[n][1] + dy, add);
    }

    private void drawConsole(Canvas c, int t) {
        int dt = t - lastT;
        lastT = t;
        img.setAlpha(255);
        blitAt(c, base, 0, 0, img);
        boolean locked = t >= LOCK0, boom = t >= BOOM0;
        float da = locked ? Math.max(0, 1 - (t - LOCK0) / 90f) : 1;
        if (da > 0) {
            img.setAlpha(Math.round(da * 255));
            blitAt(c, dark, 312, 33, img);
        }
        img.setAlpha(255);
        if (boom) blitAt(c, lempty, 312, 33, img);
        if (t >= EMPTY0) {
            img.setAlpha(Math.round(Math.min(1, (t - EMPTY0) / 250f) * 255));
            blitAt(c, dark, 312, 33, img);
        }
        c.save();
        path.reset();
        path.addCircle(640, 361, 296, Path.Direction.CW);
        c.clipPath(path);
        int i = pos(t);
        if (rnd.nextFloat() < .35f) {
            jx += (rnd.nextFloat() - .5f) * 1.6f;
            jy += (rnd.nextFloat() - .5f) * 1.2f;
            jx *= .8f;
            jy *= .8f;
        }
        if (!locked && i >= 0) {
            int[] hp = HOPS[i];
            int age = t - hp[1];
            float a = 1;
            if (i == 0) a = age < 40 ? 1 : age < 80 ? 0 : age < 120 ? 1 : age < 150 ? .3f : 1;   // CRT flicker-in
            boolean jump = hp[2] >= 0 && age < hp[3];
            sprite(c, jump ? hp[2] : hp[0], a * (.92f + rnd.nextFloat() * .08f), jx, jy);
            if (i > 0 && hp[2] < 0) {
                int pIdx = HOPS[i - 1][0];
                float g1 = Math.max(0, 1 - age / 220f) * .5f, g2 = Math.max(0, 1 - age / 150f) * .32f;
                sprite(c, pIdx, g1, 0, 0);
                float mx = (SHXY[hp[0]][0] - SHXY[pIdx][0]) / 2f, my = (SHXY[hp[0]][1] - SHXY[pIdx][1]) / 2f;
                sprite(c, pIdx, g2, mx, my);
            }
        }
        if (boom && t < BOOM1 && lock != null) {   // destroyed: blinks out, wiggles, GONE
            int d = t - BOOM0;
            float[] st = d < 30 ? new float[]{1, 3, -1} : d < 60 ? new float[]{.3f, -4, 1} : d < 100 ? new float[]{1, 2, -2} : d < 140 ? new float[]{0, 0, 0} : new float[]{1, -3, 1};
            if (st[0] > 0) {
                add.setAlpha(Math.round(st[0] * 255));
                c.drawBitmap(lock, 470 + st[1], 282 + st[2], add);
            }
        }
        if (locked && !boom) {
            int age = t - LOCK0, pp = HOPS[HOPS.length - 1][0], ppp = HOPS[HOPS.length - 2][0];
            sprite(c, pp, Math.max(0, 1 - age / 220f) * .5f, 0, 0);
            sprite(c, ppp, Math.max(0, 1 - age / 150f) * .3f, 0, 0);
            float fl = Math.max(0, 1 - age / 420f);
            if (fl > 0 && base != null) {
                add.setAlpha(Math.round(.55f * fl * 255));
                c.drawBitmap(base, 0, 0, add);
            }
            if (age > 300) {   // the locked target trembles now and then
                if (t >= jitNext) {
                    jitUntil = t + 35 + rnd.nextInt(20);
                    jitNext = t + 1200 + rnd.nextInt(1300);
                }
                if (t < jitUntil) {
                    img.setAlpha(255);
                    blitAt(c, jit, 312, 33, img);
                }
            }
        }
        // analog CRT: breathing brightness, grain, scanlines, a slow rolling band
        p.setShader(null);
        p.setColor(0xFF000000);
        p.setAlpha(Math.round((.04f + rnd.nextFloat() * .05f) * 255));
        c.drawRect(0, 0, 1280, 720, p);
        soft.setAlpha(Math.round(.16f * 255));
        android.graphics.Matrix m = new android.graphics.Matrix();
        m.setTranslate(rnd.nextInt(256), rnd.nextInt(256));
        noiseShader.setLocalMatrix(m);
        c.drawRect(0, 0, 1280, 720, soft);
        p.setColor(0xFF000000);
        p.setAlpha(Math.round(.22f * 255));
        for (int y = 2; y < 720; y += 3) c.drawRect(0, y, 1280, y + 1, p);
        float band = ((t / 2600f) % 1) * 820 - 50;
        p.setAlpha(255);
        p.setShader(new LinearGradient(0, band - 40, 0, band + 40, new int[]{0x008CAAFF, 0x098CAAFF, 0x008CAAFF}, null, Shader.TileMode.CLAMP));
        c.drawRect(0, band - 40, 1280, band + 40, p);
        p.setShader(null);
        c.restore();
        // PEW PEW: green blaster light over the whole panel with every shot
        float gl = 0;
        for (int s0 : shots) {
            int d2 = t - s0;
            if (d2 >= 0 && d2 < 500) gl = Math.max(gl, (float) Math.exp(-d2 / 110.0));
        }
        if (gl > .01f && green != null) {
            img.setAlpha(Math.round(gl * 255));
            c.drawBitmap(green, 0, 0, img);
        }
        // indicator lamps: real bulbs, random and independent
        for (int k = 0; k < 2; k++) {
            if (t >= lampNext[k]) {
                lampOn[k] = rnd.nextFloat() < (locked ? .5f : .6f);
                lampNext[k] = t + (locked ? 60 + rnd.nextInt(140) : 90 + rnd.nextInt(620));
            }
            float tgt = lampOn[k] ? 1 : 0, tau = lampOn[k] ? 22 : 65;
            lampLv[k] += (tgt - lampLv[k]) * (1 - (float) Math.exp(-Math.max(1, dt) / tau));
            if (lamp[k] != null && lampLv[k] < .999f) {
                img.setAlpha(Math.round((1 - lampLv[k]) * 255));
                c.drawBitmap(lamp[k], 157, k == 1 ? 558 : 242, img);
            }
        }
        img.setAlpha(255);
    }
}
