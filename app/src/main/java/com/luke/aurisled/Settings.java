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
        /** @return true when the caller covers the screen and closes the menu itself (into IMPERIAL TIE: through black) */
        boolean onBackground(int mode);

        void onUiAnimation(boolean on);

        /** Channel test: send one colour (0xRRGGBB, 0 = off) to one raw zone byte. */
        void onTest(int zone, int rgb);

        /** Channel test over: the lights go back to the app's colours. */
        void onTestRestore();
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

    /** Switch whose knob is drawn like a preset dot: green when on, grey when off. */
    static final class Toggle extends View {
        private static final int ON = 0xFF3DDC84, OFF = 0xFF6B7280;
        private final Paint track = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint trackLine = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint shine = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint ring = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final android.animation.ArgbEvaluator argb = new android.animation.ArgbEvaluator();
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
            track.setColor(0xFF12161C);
            trackLine.setStyle(Paint.Style.STROKE);
            trackLine.setStrokeWidth(d);
            trackLine.setColor(0x1AFFFFFF);
            fill.setShadowLayer(5 * d, 0, 3 * d, 0x80000000);
            ring.setStyle(Paint.Style.STROKE);
            ring.setStrokeWidth(2 * d);
            ring.setColor(0x30FFFFFF);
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
            anim.setDuration(Anim.ms(260));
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
            float w = 58 * d, h = 34 * d;
            float x = (getWidth() - w) / 2f, y = (getHeight() - h) / 2f;
            r.set(x, y, x + w, y + h);
            c.drawRoundRect(r, h / 2, h / 2, track);
            c.drawRoundRect(r, h / 2, h / 2, trackLine);
            float kr = h / 2 - 4 * d;
            float kx = x + h / 2 + (w - h) * t, ky = y + h / 2;
            fill.setColor((int) argb.evaluate(t, OFF, ON));
            c.drawCircle(kx, ky, kr, fill);
            shine.setShader(new android.graphics.RadialGradient(kx - kr * 0.3f, ky - kr * 0.4f, kr * 0.9f,
                    0x55FFFFFF, 0x00FFFFFF, android.graphics.Shader.TileMode.CLAMP));
            c.drawCircle(kx, ky, kr, shine);
            c.drawCircle(kx, ky, kr - d, ring);
        }
    }

    private static int dp(Context c, float v) {
        return Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, c.getResources().getDisplayMetrics()));
    }

    /** Small rounded button for the channel test. */
    private static TextView chip(Context c, String s, int bgColor) {
        TextView t = label(c, s, 12, 0xFFFFFFFF);
        t.setGravity(Gravity.CENTER);
        t.setPadding(dp(c, 12), dp(c, 9), dp(c, 12), dp(c, 9));
        GradientDrawable g = new GradientDrawable();
        g.setColor(bgColor);
        g.setCornerRadius(dp(c, 10));
        t.setBackground(g);
        return t;
    }

    private static LinearLayout.LayoutParams gapLp(Context c, float left) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        p.leftMargin = dp(c, left);
        return p;
    }

    private static TextView label(Context c, String s, float sp, int color) {
        TextView t = new TextView(c);
        t.setText(s);
        t.setTextColor(color);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        t.setTypeface(Fonts.semibold(c));
        t.setLetterSpacing(0.01f); // same as the zone cards
        return t;
    }

    private static View open;
    private static Runnable closer;

    /** Take the menu away at once (the screen is already black over it). */
    static void closeNow(FrameLayout root) {
        if (open == null) return;
        if (closer != null) closer.run();
        root.removeView(open);
        open = null;
        closer = null;
    }

    /** Dimmed screen with the menu card in the middle. Tap outside to close. */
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

        card.addView(label(c, "SKÓRKA", 12, 0x99FFFFFF));

        LinearLayout tiles = new LinearLayout(c);
        tiles.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tlp.topMargin = dp(c, 10);
        card.addView(tiles, tlp);

        final GradientDrawable[] frames = new GradientDrawable[Backdrop.COUNT];
        final TextView[] names = new TextView[Backdrop.COUNT];
        final int[] sel = {bgMode};
        // 3:2 beauty-shot tiles, as big as the screen allows (up to 240 dp wide)
        int tw = Math.min(dp(c, 240), (int) ((c.getResources().getDisplayMetrics().widthPixels * 0.92f - dp(c, 40 + 24 + 18)) / 3));
        int th = tw * 2 / 3;
        for (int i : Backdrop.MENU) {   // in menu order: MODERN, AURIS, IMPERIAL TIE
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
            box.addView(prev, new FrameLayout.LayoutParams(tw, th));
            col.addView(box, new LinearLayout.LayoutParams(tw + 2 * pad, th + 2 * pad));   // fixed 3:2 tile, whatever the label's width
            names[i] = label(c, Backdrop.NAMES[i], 12, 0xFFFFFFFF);
            LinearLayout.LayoutParams nlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            nlp.topMargin = dp(c, 6);
            col.addView(names[i], nlp);
            LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            clp.leftMargin = tiles.getChildCount() > 0 ? dp(c, 12) : 0;
            tiles.addView(col, clp);
            col.setOnClickListener(v -> {
                sel[0] = m;
                paintTiles(c, frames, names, m);
                if (!l.onBackground(m)) dim.performClick();   // picking a skin closes the menu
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
        row.addView(tg, new LinearLayout.LayoutParams(dp(c, 66), dp(c, 44)));
        card.addView(row);

        // ---- TEST KANAŁÓW: find which zone byte drives the doors on their own
        View line2 = new View(c);
        line2.setBackgroundColor(0x14FFFFFF);
        LinearLayout.LayoutParams l2 = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, dp(c, 1) / 2));
        l2.topMargin = dp(c, 6);
        l2.bottomMargin = dp(c, 12);
        card.addView(line2, l2);
        card.addView(label(c, "TEST KANAŁÓW", 12, 0x99FFFFFF));
        final int[] zone = {0x20};
        final boolean[] tested = {false};
        LinearLayout tz = new LinearLayout(c);
        tz.setOrientation(LinearLayout.HORIZONTAL);
        tz.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams tzl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tzl.topMargin = dp(c, 10);
        card.addView(tz, tzl);
        final TextView code = chip(c, "", 0x1FFFFFFF);
        code.setMinWidth(dp(c, 84));
        final Runnable showCode = () -> code.setText(String.format("0x%02X", zone[0]));
        showCode.run();
        TextView minus = chip(c, "\u2039", 0x12FFFFFF), plus = chip(c, "\u203A", 0x12FFFFFF);
        minus.setOnClickListener(v -> { zone[0] = (zone[0] + 255) % 256; showCode.run(); });
        plus.setOnClickListener(v -> { zone[0] = (zone[0] + 1) % 256; showCode.run(); });
        tz.addView(minus);
        tz.addView(code, gapLp(c, 6));
        tz.addView(plus, gapLp(c, 6));
        int[] quick = {0x10, 0x20, 0x40};
        for (final int q : quick) {
            TextView b = chip(c, String.format("0x%02X", q), 0x12FFFFFF);
            b.setOnClickListener(v -> { zone[0] = q; showCode.run(); });
            tz.addView(b, gapLp(c, q == 0x10 ? 18 : 6));
        }
        LinearLayout tc = new LinearLayout(c);
        tc.setOrientation(LinearLayout.HORIZONTAL);
        tc.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams tcl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tcl.topMargin = dp(c, 8);
        card.addView(tc, tcl);
        String[] cn = {"CZERWONY", "ZIELONY", "NIEBIESKI", "BIAŁY", "ZGAŚ"};
        int[] cv = {0xFF0000, 0x00FF00, 0x0000FF, 0xFFFFFF, 0x000000};
        int[] cb = {0x55FF3030, 0x5530FF50, 0x553060FF, 0x40FFFFFF, 0x12FFFFFF};
        for (int i = 0; i < cn.length; i++) {
            final int rgb = cv[i];
            TextView b = chip(c, cn[i], cb[i]);
            b.setOnClickListener(v -> { tested[0] = true; l.onTest(zone[0], rgb); });
            tc.addView(b, i == 0 ? new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT) : gapLp(c, 6));
        }
        TextView back = chip(c, "PRZYWRÓĆ", 0x12FFFFFF);
        back.setOnClickListener(v -> { tested[0] = false; l.onTestRestore(); });
        tc.addView(back, gapLp(c, 18));

        // centred on the screen
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER);
        dim.addView(card, lp);
        root.addView(dim, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        card.setScaleX(0.96f);
        card.setScaleY(0.96f);
        card.animate().scaleX(1f).scaleY(1f).setDuration(Anim.ms(260)).setInterpolator(SOFT).start();
        dim.animate().alpha(1f).setDuration(Anim.ms(260)).setInterpolator(SOFT).start();
        open = dim;
        closer = () -> {
            if (tested[0]) l.onTestRestore();
        };
        dim.setOnClickListener(v -> {
            open = null;
            if (tested[0]) l.onTestRestore(); // closing the menu puts your colours back
            dim.animate().alpha(0f).setDuration(Anim.ms(220)).setInterpolator(SOFT)
                    .withEndAction(() -> root.removeView(dim)).start();
        });
    }

    private static void paintTiles(Context c, GradientDrawable[] frames, TextView[] names, int sel) {
        for (int i = 0; i < frames.length; i++) {
            if (frames[i] == null) continue;   // skins not in the menu
            boolean s = i == sel;
            frames[i].setColor(0);
            frames[i].setStroke(dp(c, s ? 2 : 1), s ? 0xE6FFFFFF : 0x1FFFFFFF);
            names[i].setTextColor(s ? 0xFFFFFFFF : 0x80FFFFFF);
        }
    }
}
