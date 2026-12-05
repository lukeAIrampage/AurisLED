package com.luke.aurisled;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Shader;
import android.view.MotionEvent;
import android.view.View;

import java.util.List;

/** One card per zone plus "Wszystkie", tinted with the zone's color. The selected card lifts and gets a white ring. */
final class ZoneCards extends View {

    interface Listener {
        void onSelect(int index); // -1 = all
    }

    private List<Zone> zones;
    private int selected = -1;
    private Listener listener;
    private final float d;
    private final Paint bg = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint title = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint sub = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint dot = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF r = new RectF();

    ZoneCards(Context c) {
        super(c);
        d = getResources().getDisplayMetrics().density;
        setLayerType(LAYER_TYPE_SOFTWARE, null);
        stroke.setStyle(Paint.Style.STROKE);
        title.setColor(0xFFFFFFFF);
        title.setTextSize(14 * d);
        title.setTypeface(Fonts.semibold(c));
        sub.setColor(0xA0FFFFFF);
        sub.setTextSize(12 * d);
        sub.setTypeface(Fonts.regular(c));
    }

    void setZones(List<Zone> z) {
        zones = z;
        invalidate();
    }

    void setSelected(int i) {
        selected = i;
        invalidate();
    }

    void setListener(Listener l) {
        listener = l;
    }

    private int count() {
        return zones == null ? 0 : zones.size() + 1;
    }

    private float cardW() {
        float gap = 8 * d;
        return (getWidth() - gap * (count() - 1)) / count();
    }

    private static int argb(int rgb, float a) {
        return ((int) (a * 255) << 24) | (rgb & 0xFFFFFF);
    }

    @Override
    protected void onDraw(Canvas c) {
        if (count() == 0) return;
        float w = cardW(), gap = 8 * d, rad = 16 * d, lift = 2 * d;
        for (int i = 0; i < count(); i++) {
            int idx = i < zones.size() ? i : -1;
            boolean on = idx == selected;
            int c1 = idx >= 0 ? zones.get(idx).color : zones.get(0).color;
            int c2 = idx >= 0 ? zones.get(idx).color : zones.get(zones.size() - 1).color;
            float x = i * (w + gap);
            float top = on ? 0 : lift;
            r.set(x + d, top + d, x + w - d, getHeight() - lift + top - d);

            if (on) {
                bg.setShader(new LinearGradient(r.left, r.top, r.right, r.bottom,
                        new int[]{argb(c1, .55f), argb(c2, .35f), 0xFF14181E}, new float[]{0f, .7f, 1f}, Shader.TileMode.CLAMP));
                bg.setShadowLayer(12 * d, 0, 5 * d, argb(c1, .6f));
            } else {
                bg.setShader(new LinearGradient(r.left, r.top, r.right, r.bottom,
                        new int[]{argb(c1, .14f), 0xFF14181E}, new float[]{0f, .7f}, Shader.TileMode.CLAMP));
                bg.clearShadowLayer();
            }
            // solid base under the translucent gradient
            Paint base = new Paint(Paint.ANTI_ALIAS_FLAG);
            base.setColor(0xFF14181E);
            c.drawRoundRect(r, rad, rad, base);
            c.drawRoundRect(r, rad, rad, bg);
            stroke.setStrokeWidth(on ? 2 * d : 1 * d);
            stroke.setColor(on ? 0xFFFFFFFF : 0x10FFFFFF);
            c.drawRoundRect(r, rad, rad, stroke);

            // title (wraps to two lines if needed)
            String name = idx >= 0 ? zones.get(idx).name : "Wszystkie";
            float tx = r.left + 11 * d, avail = r.width() - 22 * d;
            float ty = r.top + 21 * d;
            if (title.measureText(name) > avail && name.contains(" ")) {
                int cut = name.lastIndexOf(' ');
                c.drawText(name.substring(0, cut), tx, ty, title);
                c.drawText(name.substring(cut + 1), tx, ty + 16 * d, title);
            } else {
                c.drawText(name, tx, ty, title);
            }

            // dot + value
            float dy = r.bottom - 14 * d, dr = 5 * d, dx = tx + dr;
            // dot: top half = dash + doors, bottom half = feet (front of the car at the top)
            int feet = zones.get(0).color, dash = zones.get(zones.size() - 1).color;
            int topCol, botCol;
            String label;
            if (idx < 0) {
                topCol = dash;
                botCol = feet;
                label = "Wszystko";
            } else if (idx == 0) {
                topCol = -1;
                botCol = feet;
                label = zones.get(idx).brightness + "%";
            } else {
                topCol = dash;
                botCol = -1;
                label = zones.get(idx).brightness + "%";
            }
            dot.setColor(topCol < 0 ? 0xFF0A0C10 : 0xFF000000 | topCol);
            c.drawArc(dx - dr, dy - dr, dx + dr, dy + dr, 180, 180, true, dot);
            dot.setColor(botCol < 0 ? 0xFF0A0C10 : 0xFF000000 | botCol);
            c.drawArc(dx - dr, dy - dr, dx + dr, dy + dr, 0, 180, true, dot);
            stroke.setStrokeWidth(d);
            stroke.setColor(0x40FFFFFF);
            c.drawCircle(dx, dy, dr, stroke);
            c.drawText(label, dx + dr + 6 * d, dy + 4 * d, sub);
        }
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        if (e.getAction() == MotionEvent.ACTION_DOWN) return true;
        if (e.getAction() != MotionEvent.ACTION_UP || count() == 0) return false;
        float w = cardW(), gap = 8 * d;
        int i = (int) (e.getX() / (w + gap));
        if (i < 0 || i >= count()) return true;
        if (listener != null) listener.onSelect(i < zones.size() ? i : -1);
        return true;
    }
}
