package com.luke.aurisled;

import android.content.Context;
import android.graphics.BlurMaskFilter;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.DashPathEffect;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.view.MotionEvent;
import android.view.View;

import java.util.List;

/**
 * Silver Auris Touring Sports from above, roof cut away, interior light strips glowing live.
 * Drawn in the same coordinates as the preview's SVG (viewBox -8 -2 216 446).
 */
final class CarView extends View {

    static final int PART_FEET = 0, PART_DASH = 1, PART_DOORS = 2;

    interface Listener {
        void onZoneTap(int zoneIndex);
    }

    private static final float VB_X = -8, VB_Y = -2, VB_W = 216, VB_H = 446;

    // --- light parts: glow shapes {type 0=ellipse(cx,cy,rx,ry) 1=rect(x,y,w,h,r)}, core shapes, selection rings, tap areas
    private static final float[][][] GLOW = {
            {{0, 64, 217, 22, 9}, {0, 136, 217, 22, 9}, {0, 64, 298, 20, 7}, {0, 136, 298, 20, 7}},
            {{1, 38, 197, 124, 5, 2.5f}},
            {{1, 28.5f, 206, 4, 78, 2}, {1, 167.5f, 206, 4, 78, 2}}
    };
    private static final float[][][] CORE = {
            {{0, 64, 217, 12, 3.5f}, {0, 136, 217, 12, 3.5f}, {0, 64, 298, 11, 3}, {0, 136, 298, 11, 3}},
            {{1, 40, 198.5f, 120, 2.4f, 1.2f}},
            {{1, 29.5f, 208, 2, 74, 1}, {1, 168.5f, 208, 2, 74, 1}}
    };
    private static final float[][][] RING = {
            {{38, 205, 52, 24}, {110, 205, 52, 24}, {40, 289, 48, 18}, {112, 289, 48, 18}},
            {{34, 192, 132, 13}},
            {{24, 201, 13, 88}, {163, 201, 13, 88}}
    };
    private static final float[][][] HIT = {
            {{36, 203, 128, 34}, {36, 287, 128, 22}},
            {{30, 178, 140, 24}},
            {{8, 198, 32, 96}, {160, 198, 32, 96}}
    };

    private List<Zone> zones;
    private int selected = -1;
    private Listener listener;

    private final Path body = SvgPath.parse("M100,5 C142,5 168,11 177,30 L183,80 L184,150 L184,384 C184,412 177,428 158,433 L42,433 C23,428 16,412 16,384 L16,150 L17,80 L23,30 C32,11 58,5 100,5 Z");
    private final Path hood = SvgPath.parse("M30,24 C44,12 70,9 100,9 C130,9 156,12 170,24 L172,130 L28,130 Z");
    private final Path creases = SvgPath.parse("M70,16 Q65,74 62,129 M130,16 Q135,74 138,129");
    private final Path lamps = SvgPath.parse("M25,28 Q33,14 60,11 L62,21 Q42,25 30,40 Z M175,28 Q167,14 140,11 L138,21 Q158,25 170,40 Z");
    private final Path mirrors = SvgPath.parse("M18,150 L3,145 Q-2,151 3,162 L18,164 Z M182,150 L197,145 Q202,151 197,162 L182,164 Z");
    private final Path windshield = SvgPath.parse("M29,131 L171,131 L163,178 L37,178 Z");
    private final Path reflection = SvgPath.parse("M58,135 L112,135 L84,175 L48,175 Z");
    private final Path floor = SvgPath.parse("M31,178 L169,178 L171,372 L29,372 Z");
    private final Path rearGlass = SvgPath.parse("M35,372 L165,372 L159,404 L41,404 Z");
    private final Path tail = SvgPath.parse("M18,396 Q20,420 36,429 L40,421 Q28,414 26,396 Z M182,396 Q180,420 164,429 L160,421 Q172,414 174,396 Z");

    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint silver = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint silverWide = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint hoodP = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint glass1 = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint glass2 = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint floorP = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint glow = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint shadow = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint ring = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF r = new RectF();
    private float scale = 1, ox = 0, oy = 0;

    CarView(Context c) {
        super(c);
        setLayerType(LAYER_TYPE_SOFTWARE, null); // blur needs software drawing
        int[] sv = {0xFF70767E, 0xFFB9BEC5, 0xFFEEF1F4, 0xFFB9BEC5, 0xFF70767E};
        float[] svPos = {0f, .16f, .5f, .84f, 1f};
        silver.setShader(new LinearGradient(16, 0, 184, 0, sv, svPos, Shader.TileMode.CLAMP));
        silverWide.setShader(new LinearGradient(-2, 0, 202, 0, sv, svPos, Shader.TileMode.CLAMP));
        hoodP.setShader(new LinearGradient(0, 9, 0, 130, 0x59FFFFFF, 0x00FFFFFF, Shader.TileMode.CLAMP));
        glass1.setShader(new LinearGradient(0, 131, 0, 178, 0xFF243443, 0xFF0B1016, Shader.TileMode.CLAMP));
        glass2.setShader(new LinearGradient(0, 372, 0, 404, 0xFF243443, 0xFF0B1016, Shader.TileMode.CLAMP));
        floorP.setShader(new RadialGradient(100, 265, 140, 0xFF1A1E25, 0xFF0D1014, Shader.TileMode.CLAMP));
        glow.setMaskFilter(new BlurMaskFilter(6, BlurMaskFilter.Blur.NORMAL));
        shadow.setColor(0x8C000000);
        shadow.setMaskFilter(new BlurMaskFilter(9, BlurMaskFilter.Blur.NORMAL));
        ring.setStyle(Paint.Style.STROKE);
        ring.setStrokeWidth(1.6f);
        ring.setColor(Color.WHITE);
        ring.setPathEffect(new DashPathEffect(new float[]{4, 3}, 0));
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

    @Override
    protected void onSizeChanged(int w, int h, int ow, int oh) {
        scale = Math.min(w / VB_W, h / VB_H);
        ox = (w - VB_W * scale) / 2f;
        oy = (h - VB_H * scale) / 2f;
    }

    private void fill(Canvas c, int color) {
        p.setShader(null);
        p.setMaskFilter(null);
        p.setStyle(Paint.Style.FILL);
        p.setColor(color);
    }

    private void stroke(int color, float width) {
        p.setShader(null);
        p.setMaskFilter(null);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeCap(Paint.Cap.ROUND);
        p.setStrokeWidth(width);
        p.setColor(color);
    }

    private void rrect(Canvas c, float x, float y, float w, float h, float rad, Paint paint) {
        r.set(x, y, x + w, y + h);
        c.drawRoundRect(r, rad, rad, paint);
    }

    @Override
    protected void onDraw(Canvas c) {
        c.save();
        c.translate(ox - VB_X * scale, oy - VB_Y * scale);
        c.scale(scale, scale);

        // shadow + wheels
        r.set(4, -4, 196, 448);
        c.drawOval(r, shadow);
        fill(c, 0xFF0B0D10);
        rrect(c, 7, 62, 13, 54, 5, p);
        rrect(c, 180, 62, 13, 54, 5, p);
        rrect(c, 7, 326, 13, 54, 5, p);
        rrect(c, 180, 326, 13, 54, 5, p);

        // body
        c.drawPath(body, silver);
        c.drawPath(hood, hoodP);
        stroke(0x22000000, 1.2f);
        c.drawPath(creases, p);
        fill(c, 0xFF1C242D);
        c.drawPath(lamps, p);
        stroke(0x80C8D6E4, 0.8f);
        c.drawPath(lamps, p);
        c.drawPath(mirrors, silverWide);
        c.drawPath(windshield, glass1);
        fill(c, 0x12FFFFFF);
        c.drawPath(reflection, p);
        c.drawPath(floor, floorP);

        // roof rails, door seams
        stroke(0xFF3D434B, 2.2f);
        c.drawLine(22, 186, 22, 366, p);
        c.drawLine(178, 186, 178, 366, p);
        stroke(0x55000000, 1f);
        p.setStrokeCap(Paint.Cap.BUTT);
        c.drawLine(16, 290, 30, 290, p);
        c.drawLine(170, 290, 184, 290, p);

        // light glows (under the interior parts)
        if (zones != null) {
            for (Zone z : zones) {
                glow.setColor(lit(z));
                for (int part : z.parts) for (float[] s : GLOW[part]) shape(c, s, glow);
            }
        }

        // interior
        fill(c, 0xFF21262D);
        rrect(c, 34, 180, 132, 20, 6, p);
        stroke(0xFF3A414A, 4);
        c.drawCircle(67, 200, 12, p);
        fill(c, 0xFF1D2228);
        rrect(c, 91, 204, 18, 88, 7, p);
        fill(c, 0xFF2A3038);
        rrect(c, 44, 228, 40, 56, 11, p);
        rrect(c, 116, 228, 40, 56, 11, p);
        rrect(c, 40, 310, 120, 48, 13, p);
        fill(c, 0xFF353C45);
        rrect(c, 52, 279, 24, 9, 4, p);
        rrect(c, 124, 279, 24, 9, 4, p);
        stroke(0x40000000, 1);
        p.setStrokeCap(Paint.Cap.BUTT);
        c.drawLine(80, 312, 80, 356, p);
        c.drawLine(120, 312, 120, 356, p);

        // bright cores of the strips
        if (zones != null) {
            for (Zone z : zones) {
                int col = lit(z);
                for (int part : z.parts) {
                    for (float[] s : CORE[part]) {
                        fill(c, col);
                        shape(c, s, p);
                        fill(c, 0x59FFFFFF);
                        shape(c, s, p);
                    }
                }
            }
        }

        // rear
        c.drawPath(rearGlass, glass2);
        fill(c, 0xFF5B6168);
        rrect(c, 40, 406, 120, 6, 3, p);
        fill(c, 0xFF6D1A20);
        c.drawPath(tail, p);

        // selection outline
        if (zones != null && selected >= 0 && selected < zones.size()) {
            for (int part : zones.get(selected).parts) {
                for (float[] q : RING[part]) rrect(c, q[0], q[1], q[2], q[3], 6, ring);
            }
        }
        c.restore();
    }

    private void shape(Canvas c, float[] s, Paint paint) {
        if (s[0] == 0) {
            r.set(s[1] - s[3], s[2] - s[4], s[1] + s[3], s[2] + s[4]);
            c.drawOval(r, paint);
        } else {
            rrect(c, s[1], s[2], s[3], s[4], s[5], paint);
        }
    }

    /** Zone color at its brightness, never fully dark so it stays visible. */
    private static int lit(Zone z) {
        float k = 0.3f + 0.7f * (z.brightness / 100f);
        return Color.rgb((int) (((z.color >> 16) & 0xFF) * k), (int) (((z.color >> 8) & 0xFF) * k), (int) ((z.color & 0xFF) * k));
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        if (e.getAction() == MotionEvent.ACTION_DOWN) return true;
        if (e.getAction() != MotionEvent.ACTION_UP || zones == null || listener == null) return false;
        float x = (e.getX() - ox) / scale + VB_X;
        float y = (e.getY() - oy) / scale + VB_Y;
        for (int zi = 0; zi < zones.size(); zi++) {
            for (int part : zones.get(zi).parts) {
                for (float[] q : HIT[part]) {
                    if (x >= q[0] && x <= q[0] + q[2] && y >= q[1] && y <= q[1] + q[3]) {
                        listener.onZoneTap(zi);
                        return true;
                    }
                }
            }
        }
        return true;
    }
}
