package com.luke.aurisled;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.os.Handler;
import android.os.Looper;
import android.view.MotionEvent;
import android.view.View;

/** Row of favorite colors. Tap = use it. Hold = save the current color into that slot. */
final class FavoritesBar extends View {

    interface Listener {
        void onPick(int rgb);

        void onSave(int slot);
    }

    private Listener listener;
    private int[] colors = new int[0];
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint ring = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Handler h = new Handler(Looper.getMainLooper());
    private final float d;
    private int downSlot = -1;
    private boolean longFired;

    FavoritesBar(Context c) {
        super(c);
        d = getResources().getDisplayMetrics().density;
        ring.setStyle(Paint.Style.STROKE);
        ring.setStrokeWidth(2 * d);
        ring.setColor(0x55FFFFFF);
    }

    void setListener(Listener l) {
        listener = l;
    }

    void setColors(int[] c) {
        colors = c;
        invalidate();
    }

    private float slotW() {
        return colors.length == 0 ? 1 : getWidth() / (float) colors.length;
    }

    @Override
    protected void onDraw(Canvas c) {
        float w = slotW();
        float rad = Math.min(w, getHeight()) / 2f - 6 * d;
        for (int i = 0; i < colors.length; i++) {
            float x = w * i + w / 2f, y = getHeight() / 2f;
            fill.setColor(0xFF000000 | colors[i]);
            c.drawCircle(x, y, rad, fill);
            c.drawCircle(x, y, rad, ring);
        }
    }

    private final Runnable longPress = new Runnable() {
        @Override
        public void run() {
            if (downSlot >= 0 && listener != null) {
                longFired = true;
                performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS);
                listener.onSave(downSlot);
            }
        }
    };

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        int slot = (int) (e.getX() / slotW());
        if (slot < 0 || slot >= colors.length) slot = -1;
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                downSlot = slot;
                longFired = false;
                h.postDelayed(longPress, 700);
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
                    listener.onPick(colors[slot]);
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
