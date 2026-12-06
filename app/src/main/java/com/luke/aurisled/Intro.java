package com.luke.aurisled;

import android.animation.Animator;
import android.animation.ObjectAnimator;
import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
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
import android.widget.ImageView;
import android.widget.TextView;
import android.graphics.drawable.GradientDrawable;
import android.util.TypedValue;

import java.util.ArrayList;
import java.util.List;

/**
 * Start-up intro:
 * video (camera rises over the car) → its last frame becomes the real car →
 * car glides into place → closed roof dissolves to glass → strips light up
 * (dash, doors, feet) → the rest of the UI fades in. Tap to skip.
 */
final class Intro {

    // the video's last frame: 1280×720, car 390 px tall, centred
    private static final float VIDEO_W = 1280, VIDEO_H = 720, VIDEO_CAR_H = 390;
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
    private ImageView still;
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
        carView.setRoof(1f);
        for (int p = 0; p < 3; p++) carView.setPartLevel(p, 0f);

        layer = new FrameLayout(ctx);
        layer.setBackgroundColor(0xFF000000);
        layer.setClickable(true); // swallow touches during the intro (only the button skips)
        root.addView(layer, new FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
        addSkipButton();

        root.post(new Runnable() {
            @Override
            public void run() {
                if (done) return;
                float s = videoScale(root);
                video = new TextureView(ctx);
                layer.addView(video, 0, new FrameLayout.LayoutParams(Math.round(VIDEO_W * s), Math.round(VIDEO_H * s), Gravity.CENTER)); // under the skip button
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
    private final Runnable watchEnd = new Runnable() {
        @Override
        public void run() {
            if (done || handedOff || player == null) return;
            try {
                if (player.getCurrentPosition() >= player.getDuration() - 70) {
                    player.pause();
                    handoff();
                    return;
                }
            } catch (Exception ignored) {
            }
            h.postDelayed(this, 8);
        }
    };

    /** The video's last frame is replaced by the real car, which then glides into its place. */
    private void handoff() {
        if (done || handedOff) return;
        handedOff = true;
        float carH = carHeight(root);
        int w = Math.round(IMG_W * carH / IMG_H), hh = Math.round(carH);
        int x0 = (root.getWidth() - w) / 2, y0 = (root.getHeight() - hh) / 2;

        Bitmap closed = BitmapFactory.decodeResource(ctx.getResources(), R.drawable.car_closed);
        still = new ImageView(ctx);
        still.setImageBitmap(CarView.shrink(closed, w, hh));
        still.setScaleType(ImageView.ScaleType.FIT_XY);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(w, hh, Gravity.TOP | Gravity.START);
        lp.leftMargin = x0;
        lp.topMargin = y0;
        layer.addView(still, lp);
        // hold the video's last frame and crossfade into the real car first
        still.setAlpha(0f);
        still.animate().alpha(1f).setDuration(350).setInterpolator(new PathInterpolator(0.4f, 0f, 0.6f, 1f)).start();
        final long hold = 380;

        // target: where CarView draws the car, in root coordinates
        RectF t = new RectF();
        carView.getCarRect(t);
        int[] a = new int[2], b = new int[2];
        carView.getLocationInWindow(a);
        root.getLocationInWindow(b);
        float tx = a[0] - b[0] + t.left, ty = a[1] - b[1] + t.top;

        final float dx = tx - x0, dy = ty - y0;
        h.postDelayed(new Runnable() {
            @Override
            public void run() {
                if (done || layer == null) return;
                if (video != null) video.setVisibility(View.INVISIBLE);
                PathInterpolator glide = new PathInterpolator(0.65f, 0f, 0.35f, 1f);
                still.animate().translationX(dx).translationY(dy).setDuration(1000).setInterpolator(glide).start();
                ObjectAnimator bg = ObjectAnimator.ofArgb(layer, "backgroundColor", 0xFF000000, 0x00000000);
                bg.setDuration(900);
                bg.setInterpolator(glide);
                bg.start();
                anims.add(bg);
            }
        }, hold);

        h.postDelayed(new Runnable() {
            @Override
            public void run() {
                afterGlide();
            }
        }, hold + 1020);
    }

    private void afterGlide() {
        if (done) return;
        carView.setAlpha(1f);
        // let the real car draw underneath first, then remove the moving copy on top
        h.postDelayed(new Runnable() {
            @Override
            public void run() {
                removeLayer();
            }
        }, 120);

        PathInterpolator soft = new PathInterpolator(0.4f, 0f, 0.2f, 1f);
        // roof dissolves to glass
        animate(1100, 130, soft, new Setter() {
            @Override
            public void set(float v) {
                carView.setRoof(1f - v);
            }
        });
        // strips light up: dash, doors, feet
        lightUp(CarView.PART_DASH, 730, soft);
        lightUp(CarView.PART_DOORS, 980, soft);
        lightUp(CarView.PART_FEET, 1230, soft);
        // UI fades in: header, cards, right side; the coloured backdrop last and slowest,
        // like light spilling out of the car
        long[] delays = {1080, 930, 1130, 1330};
        long[] durations = {1800, 800, 800, 800};
        for (int i = 0; i < ui.length; i++) {
            int k = Math.min(i, delays.length - 1);
            ui[i].animate().alpha(1f).setDuration(durations[k]).setStartDelay(delays[k]).setInterpolator(soft).start();
        }
        h.postDelayed(new Runnable() {
            @Override
            public void run() {
                done = true;
            }
        }, 3000);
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
        layer.addView(b, lp);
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
        layer.animate().alpha(0f).setDuration(400).withEndAction(new Runnable() {
            @Override
            public void run() {
                removeLayer();
                carView.setRoof(0f);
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

    /** Skip / clean up: jump straight to the final state. */
    void finish() {
        done = true;
        h.removeCallbacksAndMessages(null);
        for (Animator a : anims) a.cancel();
        anims.clear();
        if (still != null) still.animate().cancel();
        for (View v : ui) {
            v.animate().cancel();
            v.setAlpha(1f);
        }
        carView.setAlpha(1f);
        carView.setRoof(0f);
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
    }
}
