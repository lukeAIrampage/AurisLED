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

    static final int MAX = 9;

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

    private int slots() {
        if (colors == null) return 0;
        return colors.size() < MAX ? colors.size() + 1 : colors.size();
    }

    private boolean isAdd(int slot) {
        return colors != null && slot == colors.size() && colors.size() < MAX;
    }

    private float slotW() {
        return (getWidth() - 16 * d) / Math.max(1, slots());
    }

    float slotCenter(int slot) {
        return 8 * d + slotW() * slot + slotW() / 2f;
    }

    @Override
    protected void onDraw(Canvas c) {
        r.set(d / 2, d / 2, getWidth() - d / 2, getHeight() - d / 2);
        c.drawRoundRect(r, 18 * d, 18 * d, tray);
        c.drawRoundRect(r, 18 * d, 18 * d, trayBorder);
        float rad = Math.min(17 * d, slotW() / 2f - 3 * d);
        float cy = getHeight() / 2f;
        for (int i = 0; i < slots(); i++) {
            float cx = slotCenter(i);
            if (isAdd(i)) {
                ring.setColor(0x40FFFFFF);
                c.drawCircle(cx, cy, rad - d, ring);
                c.drawLine(cx - 7 * d, cy, cx + 7 * d, cy, plus);
                c.drawLine(cx, cy - 7 * d, cx, cy + 7 * d, plus);
            } else {
                Favorite f = colors.get(i);
                if (f.type == Favorite.SCENE && zones != null && zones.size() > 1) {
                    int a = f.colorFor(zones.get(0).code), b = f.colorFor(zones.get(zones.size() - 1).code);
                    fill.setColor(0xFF000000 | (a < 0 ? f.color() : a));
                    c.drawArc(cx - rad, cy - rad, cx + rad, cy + rad, 90, 180, true, fill);
                    fill.setColor(0xFF000000 | (b < 0 ? f.color() : b));
                    c.drawArc(cx - rad, cy - rad, cx + rad, cy + rad, 270, 180, true, fill);
                } else {
                    fill.setColor(0xFF000000 | f.color());
                    c.drawCircle(cx, cy, rad, fill);
                }
                shine.setShader(new RadialGradient(cx - rad * 0.3f, cy - rad * 0.4f, rad * 0.9f,
                        0x55FFFFFF, 0x00FFFFFF, Shader.TileMode.CLAMP));
                c.drawCircle(cx, cy, rad, shine);
                ring.setColor(0x30FFFFFF);
                c.drawCircle(cx, cy, rad - d, ring);
                if (f.type == Favorite.ZONE && zones != null) {
                    String l = "";
                    for (Zone z : zones) if (z.code == f.codes[0]) l = z.name.substring(0, 1).toUpperCase();
                    int col = f.color();
                    int lum = (int) (0.3 * ((col >> 16) & 0xFF) + 0.59 * ((col >> 8) & 0xFF) + 0.11 * (col & 0xFF));
                    letter.setColor(lum > 150 ? 0xE6101317 : 0xF2FFFFFF);
                    c.drawText(l, cx, cy + 5.5f * d, letter);
                }
            }
        }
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
