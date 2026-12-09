package com.luke.aurisled;

import android.animation.Animator;
import android.animation.ObjectAnimator;
import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.RectF;
import android.graphics.SurfaceTexture;
import android.media.MediaPlayer;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.Surface;
import android.view.TextureView;
import android.view.View;
import android.view.animation.PathInterpolator;
import android.widget.FrameLayout;
import android.widget.TextView;
import android.graphics.drawable.GradientDrawable;
import android.util.TypedValue;

import java.util.ArrayList;
import java.util.List;

/**
 * Start-up intro: the video plays UNDER the UI and lands the car exactly where CarView
 * draws it. While the car settles, the right side, header and cards fade in over the video;
 * at the end the live car crossfades over the identical last frame, strips light up
 * (dash, doors, feet) and the coloured backdrop follows last. "Pomiń" skips.
 */
final class Intro {

    // the video's last frame: 1280×720, car 189×390 with its top-left at (168,120)
    private static final float VIDEO_W = 1280, VIDEO_H = 720, VIDEO_CAR_H = 390;
    private static final float VIDEO_CAR_X = 168, VIDEO_CAR_Y = 120;
    private static final float IMG_W = 900, IMG_H = 1860;

    /** Scale of the video when shown centre-cropped in the given view. */
    static float videoScale(View root) {
        return Math.max(root.getWidth() / VIDEO_W, root.getHeight() / VIDEO_H);
    }

    static float carHeight(View root) {
        return VIDEO_CAR_H * videoScale(root);
    }

    private final Context ctx;
    private final FrameLayout root;
    private final CarView carView;
    private final View[] ui; // backdrop, header, cards, right column
    private final Handler h = new Handler(Looper.getMainLooper());
    private final List<Animator> anims = new ArrayList<>();

    private FrameLayout layer;
    private TextureView video;
    private TextView skipBtn;
    private MediaPlayer player;
    private boolean done;

    Intro(Context ctx, FrameLayout root, CarView carView, View[] ui) {
        this.ctx = ctx;
        this.root = root;
        this.carView = carView;
        this.ui = ui;
    }

    void start() {
        for (View v : ui) v.setAlpha(0f);
        carView.setAlpha(0f);
        carView.setRoof(0f);
        for (int p = 0; p < 3; p++) carView.setPartLevel(p, 0f);

        // black video layer sits above the backdrop but under the UI
        layer = new FrameLayout(ctx);
        layer.setBackgroundColor(0xFF000000);
        layer.setClickable(true); // swallow touches on empty areas during the intro
        root.addView(layer, 1, new FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
        addSkipButton();

        root.post(new Runnable() {
            @Override
            public void run() {
                // second post: CarView has its locked size by now
                root.post(new Runnable() {
                    @Override
                    public void run() {
                        if (done || layer == null) return;
                        float s = videoScale(root);
                        RectF t = new RectF();
                        carView.getCarRect(t);
                        int[] a = new int[2], b = new int[2];
                        carView.getLocationInWindow(a);
                        root.getLocationInWindow(b);
                        float tx = a[0] - b[0] + t.left, ty = a[1] - b[1] + t.top;
                        video = new TextureView(ctx);
                        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(Math.round(VIDEO_W * s), Math.round(VIDEO_H * s), Gravity.TOP | Gravity.START);
                        lp.leftMargin = Math.round(tx - VIDEO_CAR_X * s);
                        lp.topMargin = Math.round(ty - VIDEO_CAR_Y * s);
                        lp.rightMargin = -lp.width; // allow it to hang past the edges
                        lp.bottomMargin = -lp.height;
                        layer.addView(video, lp);
                        video.setSurfaceTextureListener(new TextureView.SurfaceTextureListener() {
                            @Override
                            public void onSurfaceTextureAvailable(SurfaceTexture st, int w, int hh) {
                                play(new Surface(st));
                            }

                            @Override
                            public void onSurfaceTextureSizeChanged(SurfaceTexture st, int w, int hh) {
                            }

                            @Override
                            public boolean onSurfaceTextureDestroyed(SurfaceTexture st) {
                                return true;
                            }

                            @Override
                            public void onSurfaceTextureUpdated(SurfaceTexture st) {
                            }
                        });
                    }
                });
            }
        });
    }

    private void play(Surface surface) {
        try {
            player = new MediaPlayer();
            player.setDataSource(ctx, Uri.parse("android.resource://" + ctx.getPackageName() + "/" + R.raw.intro));
            player.setSurface(surface);
            player.setVolume(0f, 0f);
            player.setOnPreparedListener(new MediaPlayer.OnPreparedListener() {
                @Override
                public void onPrepared(MediaPlayer mp) {
                    if (done) return;
                    mp.start();
                    h.post(watchEnd);
                }
            });
            player.setOnCompletionListener(new MediaPlayer.OnCompletionListener() {
                @Override
                public void onCompletion(MediaPlayer mp) {
                    handoff();
                }
            });
            player.setOnErrorListener(new MediaPlayer.OnErrorListener() {
                @Override
                public boolean onError(MediaPlayer mp, int what, int extra) {
                    finish();
                    return true;
                }
            });
            player.prepareAsync();
        } catch (Exception e) {
            finish();
        }
    }

    // Hand off just before the very end: some players flash black when a video completes.
    private boolean handedOff;
    private int uiStage;
    private boolean lit;
    private java.util.Map<Integer, float[]> path;

    /** The car's measured path over the last ~1.2 s of the video (frame -> affine, video px, relative to the last frame). */
    private void loadPath() {
        path = new java.util.HashMap<>();
        try (java.io.BufferedReader r = new java.io.BufferedReader(new java.io.InputStreamReader(ctx.getResources().openRawResource(R.raw.lightpath)))) {
            String l;
            while ((l = r.readLine()) != null) {
                String[] t = l.trim().split(" ");
                if (t.length < 7) continue;
                float[] m = new float[6];
                for (int i = 0; i < 6; i++) m[i] = Float.parseFloat(t[i + 1]);
                path.put(Integer.parseInt(t[0]), m);
            }
        } catch (Exception ignored) {
        }
    }

    private final android.graphics.Matrix lm = new android.graphics.Matrix();

    private void followCar(int posMs) {
        if (path == null) loadPath();
        float[] m = path.get(Math.round(posMs * 60f / 1000f));
        if (m == null) { carView.setLightMatrix(null); return; }
        final float k = 390f / 1860f, px = 168f, py = 120f;
        float e = (m[0] * px + m[1] * py + m[2] - px) / k, f = (m[3] * px + m[4] * py + m[5] - py) / k;
        lm.setValues(new float[]{m[0], m[1], e, m[3], m[4], f, 0, 0, 1});
        carView.setLightMatrix(lm);
    }

    private void fadeIn(View v, long ms) {
        v.animate().alpha(1f).setDuration(ms).setInterpolator(new PathInterpolator(0.4f, 0f, 0.2f, 1f)).start();
    }
    private final Runnable watchEnd = new Runnable() {
        @Override
        public void run() {
            if (done || handedOff || player == null) return;
            try {
                int pos = player.getCurrentPosition(), dur = player.getDuration();
                // the car swings into the left half: UI appears over the video while it settles
                if (uiStage < 1 && pos >= dur - 1600) {
                    uiStage = 1;
                    // koło → presety → jasność → nagłówek → karty, one every 250 ms, each a short fade
                    ui[3].setAlpha(1f);
                    View[] seq = ui.length >= 7 ? new View[]{ui[4], ui[5], ui[6], ui[1]} : new View[]{ui[3], ui[1]};
                    for (int i = 0; i < seq.length; i++) {
                        seq[i].animate().alpha(1f).setStartDelay(200L * i).setDuration(1300)
                                .setInterpolator(new PathInterpolator(0.45f, 0.05f, 0.55f, 0.95f)).start();
                    }
                    // preset dots: one by one from the left; the last finishes together with the "Wszystkie" card
                    if (ui.length >= 7 && ui[5] instanceof FavoritesBar) {
                        final FavoritesBar fb = (FavoritesBar) ui[5];
                        final int n = fb.dotCount();
                        for (int i = 0; i < n; i++) fb.setDotAlpha(i, 0f);
                        for (int i = 0; i < n; i++) {
                            final int di = i;
                            animate(1300, 200L + Math.round(i * 1000f / Math.max(1, n - 1)), new PathInterpolator(0.45f, 0.05f, 0.55f, 0.95f), new Setter() {
                                @Override
                                public void set(float v) {
                                    fb.setDotAlpha(di, v);
                                }
                            });
                        }
                    }
                    // zone cards: the row itself shows at once, the cards come one by one from the left
                    if (ui[2] instanceof ZoneCards) {
                        final ZoneCards zc = (ZoneCards) ui[2];
                        for (int i = 0; i < zc.cardCount(); i++) zc.setCardAlpha(i, 0f);
                        zc.setAlpha(1f);
                        for (int i = 0; i < zc.cardCount(); i++) {
                            final int ci = i;
                            animate(1300, 200L * (seq.length + i), new PathInterpolator(0.45f, 0.05f, 0.55f, 0.95f), new Setter() { // slow, even, overlapping
                                @Override
                                public void set(float v) {
                                    zc.setCardAlpha(ci, v);
                                }
                            });
                        }
                    } else {
                        ui[2].animate().alpha(1f).setStartDelay(250L * seq.length).setDuration(450).start();
                    }
                    if (skipBtn != null) { // "Pomiń" fades out as the UI fades in
                        skipBtn.animate().cancel();
                        skipBtn.animate().alpha(0f).setStartDelay(0).setDuration(1200).setInterpolator(new PathInterpolator(0.4f, 0f, 0.2f, 1f)).start();
                    }
                }
                if (!lit && pos >= dur - 900) { lit = true; lightsOn(); } // lights come on while the car is still settling…
                if (lit) followCar(pos);                                  // …and ride along with it
                if (pos >= dur - 70) { // the video now shows exactly the PNG: plain swap
                    handoff();
                    return;
                }
            } catch (Exception ignored) {
            }
            h.postDelayed(this, 8);
        }
    };

    /** Car has landed: only the light strips appear, on top of the still video (which dissolves into the PNG). */
    private void lightsOn() {
        PathInterpolator soft = new PathInterpolator(0.4f, 0f, 0.2f, 1f);
        carView.setBody(0f);
        carView.animate().cancel();
        carView.setAlpha(1f);
        lightUp(CarView.PART_DASH, 0, soft);
        lightUp(CarView.PART_DOORS, 150, soft);
        lightUp(CarView.PART_FEET, 300, soft);
        // coloured backdrop last and slowest, like light spilling out of the car
        ui[0].animate().alpha(1f).setStartDelay(500).setDuration(1800).setInterpolator(soft).start();
    }

    /** Video ends on exactly the app's PNG: show the real car body and drop the video. */
    private void handoff() {
        if (done || handedOff) return;
        handedOff = true;
        carView.setLightMatrix(null);
        if (!lit) { lit = true; lightsOn(); }
        h.postDelayed(new Runnable() { // safety only
            @Override
            public void run() {
                for (int i = 1; i < ui.length; i++) if (ui[i].getAlpha() < 1f) fadeIn(ui[i], 400);
            }
        }, 2200);
        try { if (player != null) player.pause(); } catch (Exception ignored) { }
        carView.setBody(1f); // identical image over the paused video first…
        h.postDelayed(new Runnable() { // …then the video goes, so no frame is ever empty
            @Override
            public void run() {
                if (video != null) video.setVisibility(View.INVISIBLE);
            }
        }, 150);
        if (layer != null) {
            ObjectAnimator bg = ObjectAnimator.ofArgb(layer, "backgroundColor", 0xFF000000, 0x00000000);
            bg.setDuration(900);
            bg.setStartDelay(150);
            bg.setInterpolator(new PathInterpolator(0.65f, 0f, 0.35f, 1f));
            bg.start();
            anims.add(bg);
        }

        h.postDelayed(new Runnable() {
            @Override
            public void run() {
                removeLayer();
            }
        }, 950);
        h.postDelayed(new Runnable() {
            @Override
            public void run() {
                done = true;
            }
        }, 2500);
    }

    private void lightUp(final int part, long delay, PathInterpolator ip) {
        animate(1100, delay, ip, new Setter() {
            @Override
            public void set(float v) {
                carView.setPartLevel(part, v);
            }
        });
    }

    private interface Setter {
        void set(float v);
    }

    private void animate(long ms, long delay, PathInterpolator ip, final Setter s) {
        ValueAnimator va = ValueAnimator.ofFloat(0f, 1f);
        va.setDuration(ms);
        va.setStartDelay(delay);
        va.setInterpolator(ip);
        va.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
            @Override
            public void onAnimationUpdate(ValueAnimator a) {
                s.set((float) a.getAnimatedValue());
            }
        });
        va.start();
        anims.add(va);
    }

    private float dp(float v) {
        return TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, ctx.getResources().getDisplayMetrics());
    }

    private void addSkipButton() {
        TextView b = new TextView(ctx);
        b.setText("Pomiń  ›");
        b.setTextColor(0xCCFFFFFF);
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        b.setTypeface(Fonts.medium(ctx));
        int ph = Math.round(dp(18)), pv = Math.round(dp(8));
        b.setPadding(ph, pv, ph - Math.round(dp(2)), pv);
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(dp(20));
        bg.setColor(0x14FFFFFF);
        bg.setStroke(Math.round(dp(1)), 0x26FFFFFF);
        b.setBackground(bg);
        b.setAlpha(0f);
        b.animate().alpha(1f).setStartDelay(600).setDuration(600).start();
        b.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                skip();
            }
        });
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(FrameLayout.LayoutParams.WRAP_CONTENT,
                FrameLayout.LayoutParams.WRAP_CONTENT, android.view.Gravity.BOTTOM | android.view.Gravity.END);
        lp.rightMargin = Math.round(dp(18));
        lp.bottomMargin = Math.round(dp(16));
        root.addView(b, lp); // above the UI, which fades in during the video
        skipBtn = b;
    }

    /** Skip button: the intro fades out, then the app fades straight in. */
    private void skip() {
        if (done || layer == null) {
            finish();
            return;
        }
        done = true;
        h.removeCallbacksAndMessages(null);
        for (Animator a : anims) a.cancel();
        anims.clear();
        if (player != null) {
            try {
                player.pause();
            } catch (Exception ignored) {
            }
        }
        if (skipBtn != null) skipBtn.animate().alpha(0f).setStartDelay(0).setDuration(400).start();
        for (View v : ui) v.animate().alpha(0f).setStartDelay(0).setDuration(400).start();
        layer.animate().alpha(0f).setDuration(400).withEndAction(new Runnable() {
            @Override
            public void run() {
                removeLayer();
                carView.setBody(1f);
                if (ui[2] instanceof ZoneCards) for (int i = 0; i < 5; i++) ((ZoneCards) ui[2]).setCardAlpha(i, 1f);
                if (ui.length >= 7 && ui[5] instanceof FavoritesBar) for (int i = 0; i < 10; i++) ((FavoritesBar) ui[5]).setDotAlpha(i, 1f);
                for (int p = 0; p < 3; p++) carView.setPartLevel(p, 1f);
                PathInterpolator soft = new PathInterpolator(0.4f, 0f, 0.2f, 1f);
                carView.animate().alpha(1f).setDuration(600).setInterpolator(soft).start();
                long[] delays = {0, 120, 240, 360};
                long[] durations = {1400, 700, 700, 700};
                for (int i = 0; i < ui.length; i++) {
                    int k = Math.min(i, delays.length - 1);
                    ui[i].animate().alpha(1f).setStartDelay(delays[k]).setDuration(durations[k]).setInterpolator(soft).start();
                }
            }
        }).start();
    }

    /** True once the intro has handed over to the app (or was skipped). */
    boolean isDone() {
        return done;
    }

    /** Skip / clean up: jump straight to the final state. */
    void finish() {
        done = true;
        h.removeCallbacksAndMessages(null);
        for (Animator a : anims) a.cancel();
        anims.clear();
        for (View v : ui) {
            v.animate().cancel();
            v.setAlpha(1f);
        }
        carView.animate().cancel();
        carView.setAlpha(1f);
        carView.setBody(1f);
        carView.setLightMatrix(null);
        if (ui[2] instanceof ZoneCards) for (int i = 0; i < 5; i++) ((ZoneCards) ui[2]).setCardAlpha(i, 1f);
        if (ui.length >= 7 && ui[5] instanceof FavoritesBar) for (int i = 0; i < 10; i++) ((FavoritesBar) ui[5]).setDotAlpha(i, 1f);
        for (int p = 0; p < 3; p++) carView.setPartLevel(p, 1f);
        removeLayer();
    }

    private void removeLayer() {
        if (player != null) {
            try {
                player.release();
            } catch (Exception ignored) {
            }
            player = null;
        }
        if (layer != null) {
            root.removeView(layer);
            layer = null;
        }
        if (skipBtn != null) {
            root.removeView(skipBtn);
            skipBtn = null;
        }
    }
}
