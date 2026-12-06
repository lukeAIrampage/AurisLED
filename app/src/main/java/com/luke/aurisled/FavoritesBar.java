package com.luke.aurisled;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.os.Handler;
import android.os.Looper;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;

import java.util.List;

/**
 * Tray of favorite colors with a "+" at the end.
 * Tap a dot = use it. Tap + = save the current color. Hold a dot = replace / delete menu.
 */
final class FavoritesBar extends View {

    static final int MAX = 8;

    interface Listener {
        void onPick(Favorite f);

        void onAdd();

        void onHold(int slot, float centerX);
    }

    private Listener listener;
    private List<Favorite> colors;
    private List<Zone> zones;
    private final Paint letter = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint tray = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint trayBorder = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint shine = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint ring = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint plus = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF r = new RectF();
    private final Handler h = new Handler(Looper.getMainLooper());
    private final float d;
    private int downSlot = -1;
    private boolean longFired;

    FavoritesBar(Context c) {
        super(c);
        d = getResources().getDisplayMetrics().density;
        setLayerType(LAYER_TYPE_SOFTWARE, null);
        tray.setColor(0xFF12161C);
        trayBorder.setStyle(Paint.Style.STROKE);
        trayBorder.setStrokeWidth(d);
        trayBorder.setColor(0x0DFFFFFF);
        ring.setStyle(Paint.Style.STROKE);
        ring.setStrokeWidth(2 * d);
        plus.setStyle(Paint.Style.STROKE);
        plus.setStrokeWidth(2 * d);
        plus.setStrokeCap(Paint.Cap.ROUND);
        plus.setColor(0xB0FFFFFF);
        fill.setShadowLayer(5 * d, 0, 3 * d, 0x80000000);
        letter.setTextAlign(Paint.Align.CENTER);
        letter.setTextSize(15 * d);
        letter.setTypeface(Fonts.semibold(c));
    }

    void setListener(Listener l) {
        listener = l;
    }

    void setZones(List<Zone> z) {
        zones = z;
        invalidate();
    }

    void setColors(List<Favorite> c) {
        colors = c;
        invalidate();
    }

    // Fixed set of favorite slots; hold one to overwrite it with the current color.
    private int slots() {
        return colors == null ? 0 : colors.size();
    }

    private boolean isAdd(int slot) {
        return false;
    }

    private float slotW() {
        return (getWidth() - 16 * d) / Math.max(1, slots());
    }

    float slotCenter(int slot) {
        return 8 * d + slotW() * slot + slotW() / 2f;
    }

    @Override
    protected void onDraw(Canvas c) {
        r.set(d / 2, ZoneCards.PAD_TOP_DP * d, getWidth() - d / 2, getHeight() - ZoneCards.PAD_BOTTOM_DP * d);
        c.drawRoundRect(r, 16 * d, 16 * d, tray);
        c.drawRoundRect(r, 16 * d, 16 * d, trayBorder);
        float rad = Math.min(17 * d, slotW() / 2f - 3 * d);
        float cy = getHeight() / 2f;
        for (int i = 0; i < slots(); i++) {
            float cx = slotCenter(i);
            float da = i < dotAlpha.length ? dotAlpha[i] : 1f; // intro: dots appear one by one
            if (da <= 0.004f) continue;
            int dotLayer = -1;
            if (da < 0.999f) dotLayer = c.saveLayerAlpha(cx - rad - 4 * d, cy - rad - 4 * d, cx + rad + 4 * d, cy + rad + 4 * d, (int) (255 * da));
            if (isAdd(i)) {
                ring.setColor(0x40FFFFFF);
                c.drawCircle(cx, cy, rad - d, ring);
                c.drawLine(cx - 7 * d, cy, cx + 7 * d, cy, plus);
                c.drawLine(cx, cy - 7 * d, cx, cy + 7 * d, plus);
            } else {
                Favorite f = colors.get(i);
                if (f.type == Favorite.GENERIC || zones == null || zones.size() < 2) {
                    fill.setColor(0xFF000000 | f.color());
                    c.drawCircle(cx, cy, rad, fill);
                } else {
                    // top half = dash + doors, bottom half = feet (like the car: front at the top)
                    int top = f.colorFor(Zone.DASH);
                    int bottom = f.colorFor(Zone.FEET);
                    fill.setColor(top < 0 ? 0xFF0A0C10 : 0xFF000000 | top);
                    c.drawArc(cx - rad, cy - rad, cx + rad, cy + rad, 180, 180, true, fill);
                    fill.setColor(bottom < 0 ? 0xFF0A0C10 : 0xFF000000 | bottom);
                    c.drawArc(cx - rad, cy - rad, cx + rad, cy + rad, 0, 180, true, fill);
                }
                shine.setShader(new RadialGradient(cx - rad * 0.3f, cy - rad * 0.4f, rad * 0.9f,
                        0x55FFFFFF, 0x00FFFFFF, Shader.TileMode.CLAMP));
                c.drawCircle(cx, cy, rad, shine);
                ring.setColor(0x30FFFFFF);
                c.drawCircle(cx, cy, rad - d, ring);
            }
            if (dotLayer >= 0) c.restoreToCount(dotLayer);
        }
    }

    private final float[] dotAlpha = {1f, 1f, 1f, 1f, 1f, 1f, 1f, 1f, 1f, 1f};

    void setDotAlpha(int i, float a) {
        if (i >= 0 && i < dotAlpha.length) dotAlpha[i] = a;
        invalidate();
    }

    int dotCount() {
        return slots();
    }

    private final Runnable longPress = new Runnable() {
        @Override
        public void run() {
            if (downSlot >= 0 && !isAdd(downSlot) && listener != null) {
                longFired = true;
                performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
                listener.onHold(downSlot, slotCenter(downSlot));
            }
        }
    };

    private int slotAt(float x) {
        int s = (int) ((x - 8 * d) / slotW());
        return s >= 0 && s < slots() ? s : -1;
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        int slot = slotAt(e.getX());
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                downSlot = slot;
                longFired = false;
                h.postDelayed(longPress, 600);
                return true;
            case MotionEvent.ACTION_MOVE:
                if (slot != downSlot) {
                    h.removeCallbacks(longPress);
                    downSlot = -1;
                }
                return true;
            case MotionEvent.ACTION_UP:
                h.removeCallbacks(longPress);
                if (!longFired && downSlot >= 0 && slot == downSlot && listener != null) {
                    if (isAdd(slot)) listener.onAdd();
                    else listener.onPick(colors.get(slot));
                }
                downSlot = -1;
                return true;
            case MotionEvent.ACTION_CANCEL:
                h.removeCallbacks(longPress);
                downSlot = -1;
                return true;
        }
        return false;
    }
}
