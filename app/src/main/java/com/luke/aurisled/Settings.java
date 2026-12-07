package com.luke.aurisled;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.drawable.GradientDrawable;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.PathInterpolator;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

/** Gear button (top right of the wheel, next to the brightness bar) and its menu: background + UI animation. */
final class Settings {
    interface Listener {
        void onBackground(int mode);

        void onUiAnimation(boolean on);
    }

    private static final PathInterpolator SOFT = new PathInterpolator(0.4f, 0f, 0.2f, 1f);

    private Settings() {
    }

    /** Outline gear icon, drawn like the sun icon on the brightness bar. */
    static final class Gear extends View {
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint bg = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path path = new Path();
        private final float d;
        private boolean down;

        Gear(Context c) {
            super(c);
            d = getResources().getDisplayMetrics().density;
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(1.7f * d);
            p.setStrokeJoin(Paint.Join.ROUND);
            p.setColor(0xCCFFFFFF);
            bg.setColor(0x14FFFFFF);
            setContentDescription("Ustawienia");
        }

        @Override
        protected void onSizeChanged(int w, int h, int ow, int oh) {
            path.reset();
            float cx = w / 2f, cy = h / 2f;
            float ro = 10.5f * d, ri = 7.8f * d;
            int teeth = 8;
            for (int i = 0; i < teeth * 4; i++) {
                double a = Math.PI * 2 * i / (teeth * 4) - Math.PI / 2 - Math.PI * 2 / (teeth * 8);
                float r = (i % 4 == 1 || i % 4 == 2) ? ro : ri;
                float x = cx + (float) Math.cos(a) * r, y = cy + (float) Math.sin(a) * r;
                if (i == 0) path.moveTo(x, y);
                else path.lineTo(x, y);
            }
            path.close();
            path.addCircle(cx, cy, 3.4f * d, Path.Direction.CW);
        }

        @Override
        public boolean onTouchEvent(MotionEvent e) {
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    down = true;
                    invalidate();
                    return true;
                case MotionEvent.ACTION_UP:
                    if (down) performClick();
                case MotionEvent.ACTION_CANCEL:
                    down = false;
                    invalidate();
                    return true;
            }
            return true;
        }

        @Override
        public boolean performClick() {
            return super.performClick();
        }

        @Override
        protected void onDraw(Canvas c) {
            if (down) c.drawCircle(getWidth() / 2f, getHeight() / 2f, Math.min(getWidth(), getHeight()) / 2f, bg);
            c.drawPath(path, p);
        }
    }

    /** iOS-style switch, white knob, green-free: the track lights up in soft white. */
    static final class Toggle extends View {
        private final Paint track = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint knob = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF r = new RectF();
        private final float d;
        private float t; // 0 off … 1 on
        private boolean on;
        private ValueAnimator anim;
        private Runnable onChange;

        Toggle(Context c, boolean on) {
            super(c);
            d = getResources().getDisplayMetrics().density;
            this.on = on;
            t = on ? 1f : 0f;
            setLayerType(LAYER_TYPE_SOFTWARE, null);
            knob.setColor(0xFFFFFFFF);
            knob.setShadowLayer(3 * d, 0, 1.5f * d, 0x66000000);
            setOnClickListener(v -> set(!this.on));
        }

        boolean isOn() {
            return on;
        }

        void setOnChange(Runnable r) {
            onChange = r;
        }

        private void set(boolean v) {
            on = v;
            if (anim != null) anim.cancel();
            anim = ValueAnimator.ofFloat(t, on ? 1f : 0f);
            anim.setDuration(240);
            anim.setInterpolator(SOFT);
            anim.addUpdateListener(a -> {
                t = (float) a.getAnimatedValue();
                invalidate();
            });
            anim.start();
            if (onChange != null) onChange.run();
        }

        @Override
        protected void onDraw(Canvas c) {
            float w = 50 * d, h = 30 * d;
            float x = (getWidth() - w) / 2f, y = (getHeight() - h) / 2f;
            r.set(x, y, x + w, y + h);
            int a = Math.round(0x26 + (0xE6 - 0x26) * t);
            track.setColor((a << 24) | (t > .5f ? 0xEAF0F6 : 0xFFFFFF));
            c.drawRoundRect(r, h / 2, h / 2, track);
            float kr = h / 2 - 3 * d;
            float kx = x + h / 2 + (w - h) * t;
            knob.setColor(t > .5f ? 0xFF0D1014 : 0xFFFFFFFF);
            c.drawCircle(kx, y + h / 2, kr, knob);
        }
    }

    private static int dp(Context c, float v) {
        return Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, c.getResources().getDisplayMetrics()));
    }

    private static TextView label(Context c, String s, float sp, int color) {
        TextView t = new TextView(c);
        t.setText(s);
        t.setTextColor(color);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        t.setTypeface(Fonts.medium(c));
        t.setLetterSpacing(0.08f);
        return t;
    }

    /** Dimmed screen with the menu card under the gear. Tap outside to close. */
    static void show(final Context c, final FrameLayout root, View gear, int bgMode, boolean uiAnim, final Listener l) {
        final FrameLayout dim = new FrameLayout(c);
        dim.setBackgroundColor(0x99000000);
        dim.setAlpha(0f);
        dim.setClickable(true);

        final LinearLayout card = new LinearLayout(c);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(c, 20), dp(c, 16), dp(c, 20), dp(c, 18));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(0xF21B2027);
        bg.setCornerRadius(dp(c, 20));
        bg.setStroke(Math.max(1, dp(c, 1) / 2), 0x22FFFFFF);
        card.setBackground(bg);
        card.setElevation(dp(c, 16));
        card.setClickable(true); // taps on the card don't close it

        card.addView(label(c, "TŁO", 12, 0x99FFFFFF));

        LinearLayout tiles = new LinearLayout(c);
        tiles.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tlp.topMargin = dp(c, 10);
        card.addView(tiles, tlp);

        final GradientDrawable[] frames = new GradientDrawable[3];
        final TextView[] names = new TextView[3];
        final int[] sel = {bgMode};
        for (int i = 0; i < 3; i++) {
            final int m = i;
            LinearLayout col = new LinearLayout(c);
            col.setOrientation(LinearLayout.VERTICAL);
            col.setGravity(Gravity.CENTER_HORIZONTAL);
            FrameLayout box = new FrameLayout(c);
            int pad = dp(c, 3);
            box.setPadding(pad, pad, pad, pad);
            frames[i] = new GradientDrawable();
            frames[i].setCornerRadius(dp(c, 13));
            box.setBackground(frames[i]);
            Backdrop prev = new Backdrop(c);
            prev.setGlow(false);
            prev.setMode(m, false);
            prev.setClipToOutline(true);
            prev.setOutlineProvider(new android.view.ViewOutlineProvider() {
                @Override
                public void getOutline(View v, android.graphics.Outline o) {
                    o.setRoundRect(0, 0, v.getWidth(), v.getHeight(), dp(c, 10));
                }
            });
            box.addView(prev, new FrameLayout.LayoutParams(dp(c, 128), dp(c, 72)));
            col.addView(box);
            names[i] = label(c, Backdrop.NAMES[i], 12, 0xFFFFFFFF);
            LinearLayout.LayoutParams nlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            nlp.topMargin = dp(c, 6);
            col.addView(names[i], nlp);
            LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            if (i > 0) clp.leftMargin = dp(c, 10);
            tiles.addView(col, clp);
            col.setOnClickListener(v -> {
                sel[0] = m;
                paintTiles(c, frames, names, m);
                l.onBackground(m);
            });
        }
        paintTiles(c, frames, names, sel[0]);

        View line = new View(c);
        line.setBackgroundColor(0x14FFFFFF);
        LinearLayout.LayoutParams llp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, dp(c, 1) / 2));
        llp.topMargin = dp(c, 16);
        llp.bottomMargin = dp(c, 6);
        card.addView(line, llp);

        LinearLayout row = new LinearLayout(c);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        TextView an = label(c, "UI ANIMATION", 13, 0xFFFFFFFF);
        row.addView(an, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        final Toggle tg = new Toggle(c, uiAnim);
        tg.setOnChange(() -> l.onUiAnimation(tg.isOn()));
        row.addView(tg, new LinearLayout.LayoutParams(dp(c, 60), dp(c, 44)));
        card.addView(row);

        // card hangs under the gear, right edges aligned
        int[] g = new int[2], r = new int[2];
        gear.getLocationInWindow(g);
        root.getLocationInWindow(r);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP | Gravity.END);
        lp.topMargin = g[1] - r[1] + gear.getHeight() + dp(c, 4);
        lp.rightMargin = Math.max(dp(c, 8), root.getWidth() - (g[0] - r[0] + gear.getWidth()));
        dim.addView(card, lp);
        root.addView(dim, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        card.setPivotX(0);
        card.setScaleX(0.97f);
        card.setScaleY(0.97f);
        card.setTranslationY(-dp(c, 6));
        card.post(() -> {
            card.setPivotX(card.getWidth());
            card.setPivotY(0);
        });
        card.animate().scaleX(1f).scaleY(1f).translationY(0).setDuration(260).setInterpolator(SOFT).start();
        dim.animate().alpha(1f).setDuration(260).setInterpolator(SOFT).start();
        dim.setOnClickListener(v -> dim.animate().alpha(0f).setDuration(220).setInterpolator(SOFT)
                .withEndAction(() -> root.removeView(dim)).start());
    }

    private static void paintTiles(Context c, GradientDrawable[] frames, TextView[] names, int sel) {
        for (int i = 0; i < frames.length; i++) {
            boolean s = i == sel;
            frames[i].setColor(0);
            frames[i].setStroke(dp(c, s ? 2 : 1), s ? 0xE6FFFFFF : 0x1FFFFFFF);
            names[i].setTextColor(s ? 0xFFFFFFFF : 0x80FFFFFF);
        }
    }
}
