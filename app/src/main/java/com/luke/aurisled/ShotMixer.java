package com.luke.aurisled;

import android.content.Context;
import android.media.AudioAttributes;
import android.media.AudioFormat;
import android.media.AudioTrack;
import android.os.Process;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.util.ArrayList;

/**
 * IMPERIAL TIE sound: a tiny mixer on its own audio thread.
 *
 * Blaster shots are placed sample-exact on a 166.7 ms grid (8000 samples at 48 kHz), so holding FIRE gives
 * a perfectly even burst. On release no extra shot is fired: the last shot rings on with the trail, so the rhythm
 * never skips. The door flashes follow the same clock: {@link #doorsOn()} asks the audio hardware which
 * sample is playing right now.
 */
final class ShotMixer {

    static final int RATE = 48000;
    private static final int CHUNK = 480;          // 10 ms per write
    private static final int PER = RATE / 6;       // 8000 samples = 166.7 ms
    private static final int LOOKAHEAD = CHUNK * 3;
    private static final int FLASH = RATE * 110 / 1000;

    static final int SHOT_A = 0, SHOT_B = 1, TAIL = 2, FLIP = 3, BTN = 6;   // FLIP / BTN: three recorded takes each

    private static final class Voice {
        final short[] d;
        final long at;
        Voice(short[] d, long at) {
            this.d = d;
            this.at = at;
        }
    }

    private final short[][] snd = new short[9][];
    private final ArrayList<Voice> voices = new ArrayList<>();
    private final ArrayList<Long> shots = new ArrayList<>();   // start sample of every shot (for the doors)
    private AudioTrack track;
    private Thread thread;
    private volatile boolean run;
    private long written;          // samples handed to the track so far
    private boolean held, releaseReq;
    private short[] trail;
    private long lastAt = -1;   // start sample of the last shot fired
    private float lim = 1f;
    private long t0;
    private int n;
    // brightness sub tone: a quiet low hum whose pitch follows the gauge level
    private volatile float toneHzT = 80, toneGT = 0;
    private float toneHz = 80, toneG = 0;
    private double ph1, ph2;

    ShotMixer(Context c) {
        snd[SHOT_A] = pcm(c, "imp_shot_a");
        snd[SHOT_B] = pcm(c, "imp_shot_b");
        snd[TAIL] = pcm(c, "imp_shot_tail");
        // every held shot = the shot + a quieter copy (35 %) of the echo, so the echoes overlap into one continuous roll;
        // on release the last shot gets the rest of its echo (65 %), so a burst ends exactly like one full shot
        int cut = Math.min(snd[TAIL].length, RATE / 5);
        short[] tr = java.util.Arrays.copyOfRange(snd[TAIL], cut, snd[TAIL].length);
        snd[SHOT_A] = withEcho(snd[SHOT_A], tr, 0.35f);
        snd[SHOT_B] = withEcho(snd[SHOT_B], tr, 0.35f);
        trail = new short[tr.length];
        for (int i = 0; i < tr.length; i++) trail[i] = (short) (tr[i] * 0.65f);
        for (int i = 0; i < 3; i++) {
            snd[FLIP + i] = pcm(c, "imp_flip" + i);
            snd[BTN + i] = pcm(c, "imp_btn_press" + i);
        }
    }

    private static short[] withEcho(short[] shot, short[] echo, float g) {
        short[] o = new short[shot.length + echo.length];
        System.arraycopy(shot, 0, o, 0, shot.length);
        for (int i = 0; i < echo.length; i++) o[shot.length + i] = (short) (echo[i] * g);
        return o;
    }

    private static short[] pcm(Context c, String name) {
        try {
            int id = c.getResources().getIdentifier(name, "raw", c.getPackageName());
            InputStream in = c.getResources().openRawResource(id);
            ByteArrayOutputStream bo = new ByteArrayOutputStream();
            byte[] b = new byte[16384];
            int k;
            while ((k = in.read(b)) > 0) bo.write(b, 0, k);
            in.close();
            byte[] a = bo.toByteArray();
            short[] s = new short[a.length / 2];
            for (int i = 0; i < s.length; i++) s[i] = (short) ((a[2 * i] & 255) | (a[2 * i + 1] << 8));
            return s;
        } catch (Exception e) {
            return new short[0];
        }
    }

    synchronized void start() {
        if (run) return;
        int min = AudioTrack.getMinBufferSize(RATE, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT);
        try {
            track = new AudioTrack.Builder()
                    .setAudioAttributes(new AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_GAME)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build())
                    .setAudioFormat(new AudioFormat.Builder()
                            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                            .setSampleRate(RATE)
                            .setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
                    .setBufferSizeInBytes(Math.max(min, CHUNK * 2 * 4))
                    .setTransferMode(AudioTrack.MODE_STREAM)
                    .setPerformanceMode(AudioTrack.PERFORMANCE_MODE_LOW_LATENCY)
                    .build();
            track.play();
        } catch (Exception e) {
            track = null;
            return;
        }
        written = 0;
        voices.clear();
        shots.clear();
        held = false;
        releaseReq = false;
        run = true;
        thread = new Thread(this::loop, "imp-mixer");
        thread.start();
    }

    void stop() {
        Thread t;
        synchronized (this) {
            run = false;
            t = thread;
            thread = null;
        }
        if (t != null) {
            try {
                t.join(300);
            } catch (InterruptedException ignored) {
            }
        }
        synchronized (this) {
            if (track != null) {
                try {
                    track.stop();
                    track.release();
                } catch (Exception ignored) {
                }
                track = null;
            }
            held = false;
        }
    }

    synchronized void fireDown() {
        if (!run) return;
        held = true;
        releaseReq = false;
        t0 = written + CHUNK;
        n = 0;
    }

    synchronized void fireUp() {
        if (!held) return;
        held = false;
        releaseReq = true;
    }

    synchronized void play(int id) {
        if (!run) return;
        voices.add(new Voice(snd[id], written));
    }

    private static float hz(int level) {
        return (float) (40 * Math.pow(2, level / 100.0));   // 1 octave: 40 Hz at 0 %, 80 Hz at 100 %
    }

    void toneOn(int level) {
        toneHzT = hz(level);
        if (toneG < 0.001f) toneHz = toneHzT;
        toneGT = 0.16f;
    }

    void toneSet(int level) {
        toneHzT = hz(level);
    }

    void toneOff() {
        toneGT = 0;
    }

    /** True while a shot is audible right now (the first 110 ms of it): the doors flash green. */
    synchronized boolean doorsOn() {
        if (track == null || shots.isEmpty()) return false;
        long head = track.getPlaybackHeadPosition() & 0xFFFFFFFFL;
        for (int i = shots.size() - 1; i >= 0; i--) {
            long s = shots.get(i);
            if (head - s > RATE) shots.remove(i);
            else if (head >= s && head - s < FLASH) return true;
        }
        return false;
    }

    /** Green blaster light on the panel: 1 at each shot, fading out over ~150 ms (same clock as the sound). */
    synchronized float flash() {
        if (track == null || shots.isEmpty()) return 0;
        long head = track.getPlaybackHeadPosition() & 0xFFFFFFFFL;
        float lv = 0;
        long atk = RATE * 15 / 1000, dec = RATE * 135 / 1000;
        for (long s : shots) {
            long dt = head - s;
            if (dt < 0 || dt >= atk + dec) continue;
            lv = Math.max(lv, dt < atk ? 1f : 1f - (dt - atk) / (float) dec);
        }
        return lv;
    }

    synchronized boolean firing() {
        return held || releaseReq || !shots.isEmpty();
    }

    private void addShot(int id, long at) {
        voices.add(new Voice(snd[id], at));
        shots.add(at);
    }

    private void loop() {
        Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_AUDIO);
        float[] mix = new float[CHUNK];
        short[] out = new short[CHUNK];
        while (run) {
            AudioTrack tr;
            synchronized (this) {
                tr = track;
                if (held) {
                    while (t0 + (long) n * PER < written + LOOKAHEAD) {
                        addShot(n % 2 == 0 ? SHOT_A : SHOT_B, t0 + (long) n * PER);
                        lastAt = t0 + (long) n * PER;
                        n++;
                    }
                }
                if (releaseReq) {
                    releaseReq = false;
                    while (n < 2) {   // a tap is always a double shot (two shots, two door flashes)
                        addShot(n % 2 == 0 ? SHOT_A : SHOT_B, t0 + (long) n * PER);
                        lastAt = t0 + (long) n * PER;
                        n++;
                    }
                    // no extra shot on release: the last shot just rings on (trail starts where that shot ends)
                    if (lastAt >= 0 && trail != null) voices.add(new Voice(trail, lastAt + RATE / 5));
                }
                java.util.Arrays.fill(mix, 0f);
                for (int v = voices.size() - 1; v >= 0; v--) {
                    Voice vc = voices.get(v);
                    long off = written - vc.at;           // index into the sound for sample 0 of this chunk
                    if (off >= vc.d.length) {
                        voices.remove(v);
                        continue;
                    }
                    for (int i = 0; i < CHUNK; i++) {
                        long k = off + i;
                        if (k < 0 || k >= vc.d.length) continue;
                        mix[i] += vc.d[(int) k] / 32768f;
                    }
                }
            }
            float gT = toneGT, fT = toneHzT;
            if (toneG > 0.0001f || gT > 0) {
                float ga = (float) Math.exp(-1.0 / (RATE * (gT > toneG ? 0.06 : 0.16)));
                float fa = (float) Math.exp(-1.0 / (RATE * 0.06));
                for (int i = 0; i < CHUNK; i++) {
                    toneG = gT + (toneG - gT) * ga;
                    toneHz = fT + (toneHz - fT) * fa;
                    ph1 += 2 * Math.PI * toneHz / RATE;
                    ph2 += 4 * Math.PI * toneHz / RATE;
                    if (ph1 > 2 * Math.PI) ph1 -= 2 * Math.PI;
                    if (ph2 > 2 * Math.PI) ph2 -= 2 * Math.PI;
                    mix[i] += toneG * (float) (Math.sin(ph1) + 0.22 * Math.sin(ph2));
                }
            }
            float pk = 0;   // limiter: a long burst piles echoes up; pull the level down fast, let it back up slowly
            for (int i = 0; i < CHUNK; i++) pk = Math.max(pk, Math.abs(mix[i]));
            float tgt = pk > 0.85f ? 0.85f / pk : 1f;
            lim = tgt < lim ? tgt : lim + (tgt - lim) * 0.05f;
            for (int i = 0; i < CHUNK; i++) {
                float x = mix[i] * lim;
                if (x > 0.9f) x = 0.9f + (float) Math.tanh((x - 0.9f) * 4) * 0.1f;     // soft ceiling, no harsh clipping
                else if (x < -0.9f) x = -0.9f - (float) Math.tanh((-x - 0.9f) * 4) * 0.1f;
                out[i] = (short) (x * 32767);
            }
            if (tr == null) break;
            tr.write(out, 0, CHUNK);
            synchronized (this) {
                written += CHUNK;
            }
        }
    }
}
