package com.luke.aurisled;

import android.animation.ValueAnimator;
import android.view.View;
import android.view.animation.PathInterpolator;

/**
 * The UI fade-in wave (used when the app comes back to the front, without the intro video):
 * koło → presety (dots one by one) → jasność → nagłówek → karty (one by one), every 200 ms,
 * each a slow, even 1.3 s fade.
 * ui = {backdrop, head, cards, right, wheel, favBar, slider}
 */
final class UiWave {
    private UiWave() {
    }

    private static final PathInterpolator EVEN = new PathInterpolator(0.45f, 0.05f, 0.55f, 0.95f);

    static void hide(View[] ui) {
        for (int i = 1; i < ui.length; i++) {
            ui[i].animate().cancel();
            ui[i].setAlpha(i == 3 ? 1f : 0f);
        }
    }

    static void run(View[] ui) {
        run(ui, 1f, null);
    }

    /** k = time scale (0.7 = 30 % faster); car, if given, fades in first. */
    static void run(View[] ui, float k, View car) {
        if (ui.length < 7) return;
        hide(ui);
        if (car != null) {
            car.animate().cancel();
            car.setAlpha(0f);
            car.animate().alpha(1f).setStartDelay(0).setDuration(Math.round(1300 * k)).setInterpolator(EVEN).start();
        }
        View[] seq = {ui[4], ui[5], ui[6], ui[1]};
        for (int i = 0; i < seq.length; i++) {
            seq[i].animate().alpha(1f).setStartDelay(Math.round(200 * i * k)).setDuration(Math.round(1300 * k)).setInterpolator(EVEN).start();
        }
        if (ui[5] instanceof FavoritesBar) {
            final FavoritesBar fb = (FavoritesBar) ui[5];
            final int n = fb.dotCount();
            for (int i = 0; i < n; i++) fb.setDotAlpha(i, 0f);
            for (int i = 0; i < n; i++) {
                final int di = i;
                fade(Math.round((200 + i * 1000f / Math.max(1, n - 1)) * k), k, v -> fb.setDotAlpha(di, v));
            }
        }
        if (ui[2] instanceof ZoneCards) {
            final ZoneCards zc = (ZoneCards) ui[2];
            for (int i = 0; i < zc.cardCount(); i++) zc.setCardAlpha(i, 0f);
            zc.setAlpha(1f);
            for (int i = 0; i < zc.cardCount(); i++) {
                final int ci = i;
                fade(Math.round(200 * (seq.length + i) * k), k, v -> zc.setCardAlpha(ci, v));
            }
        } else {
            ui[2].animate().alpha(1f).setStartDelay(Math.round(200 * seq.length * k)).setDuration(Math.round(1300 * k)).setInterpolator(EVEN).start();
        }
    }

    private interface Set {
        void set(float v);
    }

    private static void fade(long delay, float k, final Set s) {
        ValueAnimator a = ValueAnimator.ofFloat(0f, 1f);
        a.setStartDelay(delay);
        a.setDuration(Math.round(1300 * k));
        a.setInterpolator(EVEN);
        a.addUpdateListener(an -> s.set((float) an.getAnimatedValue()));
        a.start();
    }
}
