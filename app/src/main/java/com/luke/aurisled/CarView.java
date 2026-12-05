package com.luke.aurisled;

import android.content.Context;
import android.graphics.BlurMaskFilter;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.view.MotionEvent;
import android.view.View;

import java.util.List;

/** Car seen from above (front at the top). Each zone glows in its live color; tap a zone to select it. */
final class CarView extends View {

    static final int PART_FEET = 0, PART_DASH = 1, PART_DOORS = 2;

    interface Listener {
        void onZoneTap(int zoneIndex);
    }

    private List<Zone> zones;
    private int selected = -1; // -1 = ALL
    private Listener listener;

    private final RectF car = new RectF();
    private final Paint body = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint outline = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint glass = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint seat = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint light = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint glow = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint sel = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF tmp = new RectF();
    private final Path path = new Path();
    private final float d;

    CarView(Context c) {
        super(c);
        d = getResources().getDisplayMetrics().density;
        setLayerType(LAYER_TYPE_SOFTWARE, null); // needed for the glow blur
        body.setColor(0xFF1A1F26);
        outline.setStyle(Paint.Style.STROKE);
        outline.setStrokeWidth(2 * d);
        outline.setColor(0xFF39424E);
        glass.setColor(0xFF0F1318);
        seat.setColor(0xFF242A33);
        glow.setMaskFilter(new BlurMaskFilter(12 * d, BlurMaskFilter.Blur.NORMAL));
        sel.setStyle(Paint.Style.STROKE);
        sel.setStrokeWidth(3 * d);
        sel.setColor(Color.WHITE);
    }

    void setZones(List<Zone> z) {
        zones = z;
        invalidate();
    }

    void setSelected(int index) {
        selected = index;
        invalidate();
    }

    void setListener(Listener l) {
        listener = l;
    }

    // --- part geometry, in car coordinates: x 0..1 left→right, y 0..1 front→back
    private static float[] partRect(int part, int i) {
        switch (part) {
            case PART_DASH:
                return new float[]{0.14f, 0.315f, 0.86f, 0.35f};
            case PART_DOORS:
                return i == 0 ? new float[]{0.035f, 0.39f, 0.075f, 0.64f}
                        : new float[]{0.925f, 0.39f, 0.965f, 0.64f};
            case PART_FEET:
            default:
                return i == 0 ? new float[]{0.19f, 0.37f, 0.42f, 0.43f}
                        : new float[]{0.58f, 0.37f, 0.81f, 0.43f};
        }
    }

    private static int pieces(int part) {
        return part == PART_DASH ? 1 : 2;
    }

    private void toScreen(float[] r, RectF out) {
        out.set(car.left + r[0] * car.width(), car.top + r[1] * car.height(),
                car.left + r[2] * car.width(), car.top + r[3] * car.height());
    }

    @Override
    protected void onSizeChanged(int w, int h, int ow, int oh) {
        float carH = h * 0.94f;
        float carW = carH * 0.48f;
        if (carW > w * 0.9f) {
            carW = w * 0.9f;
            carH = carW / 0.48f;
        }
        car.set((w - carW) / 2f, (h - carH) / 2f, (w + carW) / 2f, (h + carH) / 2f);
    }

    @Override
    protected void onDraw(Canvas c) {
        float r = car.width() * 0.3f;
        c.drawRoundRect(car, r, r, body);
        c.drawRoundRect(car, r, r, outline);

        // windshield and rear window
        path.reset();
        path.moveTo(car.left + car.width() * 0.12f, car.top + car.height() * 0.30f);
        path.lineTo(car.left + car.width() * 0.88f, car.top + car.height() * 0.30f);
        path.lineTo(car.left + car.width() * 0.80f, car.top + car.height() * 0.18f);
        path.lineTo(car.left + car.width() * 0.20f, car.top + car.height() * 0.18f);
        path.close();
        c.drawPath(path, glass);
        path.reset();
        path.moveTo(car.left + car.width() * 0.16f, car.top + car.height() * 0.86f);
        path.lineTo(car.left + car.width() * 0.84f, car.top + car.height() * 0.86f);
        path.lineTo(car.left + car.width() * 0.78f, car.top + car.height() * 0.93f);
        path.lineTo(car.left + car.width() * 0.22f, car.top + car.height() * 0.93f);
        path.close();
        c.drawPath(path, glass);

        // seats for orientation
        drawSeat(c, 0.17f, 0.46f, 0.44f, 0.62f);
        drawSeat(c, 0.56f, 0.46f, 0.83f, 0.62f);
        drawSeat(c, 0.14f, 0.67f, 0.86f, 0.80f);

        if (zones == null) return;
        float rr = 6 * d;
        for (int zi = 0; zi < zones.size(); zi++) {
            Zone z = zones.get(zi);
            int col = shown(z);
            glow.setColor(col);
            light.setColor(col);
            boolean isSel = selected == -1 || selected == zi;
            for (int part : z.parts) {
                for (int i = 0; i < pieces(part); i++) {
                    toScreen(partRect(part, i), tmp);
                    c.drawRoundRect(tmp, rr, rr, glow);
                    c.drawRoundRect(tmp, rr, rr, light);
                    if (isSel) {
                        tmp.inset(-5 * d, -5 * d);
                        c.drawRoundRect(tmp, rr + 5 * d, rr + 5 * d, sel);
                    }
                }
            }
        }
    }

    private void drawSeat(Canvas c, float l, float t, float rgt, float b) {
        tmp.set(car.left + l * car.width(), car.top + t * car.height(),
                car.left + rgt * car.width(), car.top + b * car.height());
        c.drawRoundRect(tmp, 8 * d, 8 * d, seat);
    }

    /** Zone color as it looks at its brightness, never fully black so it stays visible. */
    private static int shown(Zone z) {
        float k = 0.25f + 0.75f * (z.brightness / 100f);
        int rC = (int) (((z.color >> 16) & 0xFF) * k);
        int gC = (int) (((z.color >> 8) & 0xFF) * k);
        int bC = (int) ((z.color & 0xFF) * k);
        return Color.rgb(rC, gC, bC);
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        if (e.getAction() == MotionEvent.ACTION_DOWN) return true;
        if (e.getAction() != MotionEvent.ACTION_UP || zones == null || listener == null) return false;
        float x = e.getX(), y = e.getY();
        float pad = 26 * d;
        int best = -1;
        float bestDist = Float.MAX_VALUE;
        for (int zi = 0; zi < zones.size(); zi++) {
            for (int part : zones.get(zi).parts) {
                for (int i = 0; i < pieces(part); i++) {
                    toScreen(partRect(part, i), tmp);
                    tmp.inset(-pad, -pad);
                    if (tmp.contains(x, y)) {
                        float dist = Math.abs(tmp.centerX() - x) + Math.abs(tmp.centerY() - y);
                        if (dist < bestDist) {
                            bestDist = dist;
                            best = zi;
                        }
                    }
                }
            }
        }
        if (best >= 0) listener.onZoneTap(best);
        return true;
    }
}
