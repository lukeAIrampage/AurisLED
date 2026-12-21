package com.luke.aurisled;

import android.graphics.Color;
import android.os.Handler;
import android.os.Looper;

import java.util.HashMap;
import java.util.Map;

/**
 * Drives the physical LEDs smoothly toward what the UI asks for.
 *
 * - Colors move in HSV, the hue taking the shortest way round the wheel
 *   (red → blue goes through magenta, not through green).
 * - Brightness is applied by scaling the RGB values, because the controller
 *   jumps back to 100 % brightness on every color command. Its own brightness
 *   therefore simply stays at 100 % and never flashes.
 * - Every channel uses a critically-damped spring, which gives a soft ease-in
 *   and ease-out and follows a moving finger without lagging behind much.
 */
final class LightEngine {

    private static final long TICK_MS = 30;
    private static final float COLOR_TIME = 0.14f;   // seconds, smoothing of color
    private static final float BRIGHT_TIME = 0.18f;  // seconds, smoothing of brightness
    private static final float POWER_UP = 0.03f, POWER_DOWN = 0.05f;   // switch up: a very quick, slight fade-in (~0.1 s); down: immediate (see setPower)

    private static final class State {
        float h, s, v, b;          // current output
        float p = 1, tp = 1, vp;   // power (IMPERIAL TIE flip switches): 0 = off, 1 = on
        float th, ts, tv, tb;      // target
        float vh, vs, vv, vb;      // spring velocities
        int lastSent = -1;
        int flash = -1;            // a flash colour sent as is (blaster / easter egg), -1 = none
    }

    private final BleLed ble;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Map<Integer, State> states = new HashMap<>();
    private boolean running;

    LightEngine(BleLed ble) {
        this.ble = ble;
    }

    /** Start from a zone's saved state without sending anything. */
    void init(Zone z) {
        State st = new State();
        float[] hsv = hsv(z.color);
        st.h = st.th = hsv[0];
        st.s = st.ts = hsv[1];
        st.v = st.tv = hsv[2];
        st.b = st.tb = z.brightness;
        st.lastSent = output(st);
        states.put(z.code, st);
    }

    /** New color / brightness for a zone: the LEDs ease toward it. */
    void setTarget(Zone z) {
        State st = states.get(z.code);
        if (st == null) {
            init(z);
            st = states.get(z.code);
            st.lastSent = -1;
        }
        float[] hsv = hsv(z.color);
        float th = hsv[0];
        if (hsv[1] < 0.02f) th = st.h;   // going to white: keep the hue, only saturation moves
        if (st.s < 0.02f) st.h = th;     // coming from white: hue change is invisible, jump it
        st.h = ((st.h % 360f) + 360f) % 360f;   // keep the current hue in 0..360: during colour cycling it kept growing past 360, and
        // from the second lap on the "shortest way" maths went negative and sent the LEDs the long way round (all colours flashing by)
        float d = ((((th - st.h) % 360f) + 540f) % 360f) - 180f; // shortest way round
        st.th = st.h + d;
        st.ts = hsv[1];
        st.tv = hsv[2];
        st.tb = z.brightness;
        start();
    }

    /** Ease a zone to an exact colour at full level (the easter egg's LED show). */
    void setTargetRgb(Zone z, int rgb) {
        Zone t = new Zone(z.name, z.code);
        t.color = rgb;
        t.brightness = 100;
        setTarget(t);
    }

    /** Ease a zone to a colour without changing the zone itself (effects: the Emperor's transmission). */
    void setTargetColor(Zone z, int rgb) {
        Zone t = new Zone(z.name, z.code);
        t.color = rgb;
        t.brightness = z.brightness;
        setTarget(t);
    }

    /** Ease a zone to a colour at a given level, without changing the zone itself (the Emperor's transmission). */
    void setTargetColorLevel(Zone z, int rgb, int percent) {
        Zone t = new Zone(z.name, z.code);
        t.color = rgb;
        t.brightness = percent;
        setTarget(t);
    }

    /** IMPERIAL TIE flip switch: power a zone on (fades up) or off (drops out). */
    void setPower(int code, boolean on) {
        State st = states.get(code);
        if (st == null) return;
        st.tp = on ? 1f : 0f;
        if (!on) { st.p = 0f; st.vp = 0f; }   // switch down: dark at once
        start();
    }

    /** A flash on a zone (FIRE, easter egg): the colour goes out at once, no easing; -1 ends it. Only on a powered zone. */
    void flash(int code, int rgb) {
        State st = states.get(code);
        if (st == null) return;
        int f = rgb >= 0 && st.tp > 0.5f ? rgb : -1;
        if (f == st.flash) return;
        st.flash = f;
        st.lastSent = -1;
        start();
    }

    boolean powered(int code) {
        State st = states.get(code);
        return st == null || st.tp > 0.5f;
    }

    /** Make sure anything not yet delivered gets sent (e.g. after reconnecting). */
    void start() {
        if (running) return;
        running = true;
        handler.post(tick);
    }

    /** Send every zone's current colour again (after a channel test overwrote the lights). */
    void resendAll() {
        for (State st : states.values()) st.lastSent = -1;
        start();
    }

    void stop() {
        running = false;
        handler.removeCallbacks(tick);
    }

    private final Runnable tick = new Runnable() {
        @Override
        public void run() {
            if (!running) return;
            float dt = TICK_MS / 1000f;
            boolean busy = false;
            boolean ready = ble.isReady();
            for (Map.Entry<Integer, State> e : states.entrySet()) {
                State st = e.getValue();
                float[] r;
                r = damp(st.h, st.th, st.vh, COLOR_TIME, dt); st.h = r[0]; st.vh = r[1];
                r = damp(st.s, st.ts, st.vs, COLOR_TIME, dt); st.s = r[0]; st.vs = r[1];
                r = damp(st.v, st.tv, st.vv, COLOR_TIME, dt); st.v = r[0]; st.vv = r[1];
                r = damp(st.b, st.tb, st.vb, BRIGHT_TIME, dt); st.b = r[0]; st.vb = r[1];
                r = damp(st.p, st.tp, st.vp, st.tp > st.p ? POWER_UP : POWER_DOWN, dt); st.p = r[0]; st.vp = r[1];

                boolean settled = Math.abs(st.h - st.th) < 0.3f && Math.abs(st.s - st.ts) < 0.003f
                        && Math.abs(st.v - st.tv) < 0.003f && Math.abs(st.b - st.tb) < 0.2f && Math.abs(st.p - st.tp) < 0.004f;
                if (settled) {
                    st.h = st.th = ((st.th % 360f) + 360f) % 360f;
                    st.s = st.ts;
                    st.v = st.tv;
                    st.b = st.tb;
                    st.p = st.tp;
                    st.vh = st.vs = st.vv = st.vb = st.vp = 0;
                }

                int rgb = st.flash >= 0 ? st.flash : output(st);
                if (rgb != st.lastSent) {
                    if (ready) {
                        ble.send("c" + e.getKey(), Led.color(rgb, e.getKey()));
                        st.lastSent = rgb;
                    }
                }
                if (!settled) busy = true;
            }
            if (busy) handler.postDelayed(this, TICK_MS);
            else running = false;
        }
    };

    /** The RGB actually sent: color scaled by brightness. */
    private static int output(State st) {
        float h = ((st.h % 360f) + 360f) % 360f;
        float s = clamp(st.s), v = clamp(st.v);
        int c = Color.HSVToColor(new float[]{h, s, v});
        float k = clamp(st.b / 100f) * clamp(st.p);
        int r = Math.round(((c >> 16) & 0xFF) * k);
        int g = Math.round(((c >> 8) & 0xFF) * k);
        int b = Math.round((c & 0xFF) * k);
        return (r << 16) | (g << 8) | b;
    }

    private static float[] hsv(int rgb) {
        float[] hsv = new float[3];
        Color.colorToHSV(0xFF000000 | rgb, hsv);
        return hsv;
    }

    private static float clamp(float x) {
        return x < 0 ? 0 : (x > 1 ? 1 : x);
    }

    /** Critically-damped spring step (as in game engines' SmoothDamp). Returns {value, velocity}. */
    private static float[] damp(float cur, float target, float vel, float smoothTime, float dt) {
        float omega = 2f / smoothTime;
        float x = omega * dt;
        float exp = 1f / (1f + x + 0.48f * x * x + 0.235f * x * x * x);
        float change = cur - target;
        float temp = (vel + omega * change) * dt;
        float newVel = (vel - omega * temp) * exp;
        float out = target + (change + temp) * exp;
        return new float[]{out, newVel};
    }
}
