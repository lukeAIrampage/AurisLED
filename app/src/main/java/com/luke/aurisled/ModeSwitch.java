package com.luke.aurisled;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.Shader;
import android.graphics.SweepGradient;
import android.graphics.Matrix;
import android.view.MotionEvent;
import android.view.View;

/**
 * MODERN: the COLOUR / WHITE switch over the wheel's top-left corner, on the gear's line and the same height (44).
 * One capsule of glass (drawn by ModernGlass); the chosen button sits in a glass droplet that glides between them.
 * This view draws only the two icons: a rainbow with a white centre, and cool → warm white.
 */
final class ModeSwitch extends View {

    interface Listener {
        void onMode(boolean white);
    }

    private final float d;
    private boolean white;
    private Listener listener;
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);

    ModeSwitch(Context c) {
        super(c);
        d = getResources().getDisplayMetrics().density;
        setContentDescription("Kolor / biel");
    }

    void setListener(Listener l) {
        listener = l;
    }

    void setWhite(boolean w) {
        white = w;
        invalidate();
    }

    // layout (dp): padding 5, two 34 px buttons, 6 apart; icons 28 px in their middle
    private float bx(int i) {
        return (5 + i * 40) * d;
    }

    /** The chosen button, in this view's pixels (left, top, right, bottom). */
    float[] onRect() {
        float x = bx(white ? 1 : 0), y = 5 * d;
        return new float[]{x, y, x + 34 * d, y + 34 * d};
    }

    @Override
    protected void onDraw(Canvas c) {
        float cy = getHeight() / 2f, ir = 14 * d;
        // COLOUR: conic rainbow from the top, clockwise, under a white centre
        float x0 = bx(0) + 17 * d;
        SweepGradient sg = new SweepGradient(x0, cy, new int[]{0xFFFF5A5A, 0xFFFFD25A, 0xFF7DFF8A, 0xFF5AD8FF, 0xFF7A6BFF, 0xFFFF5AD2, 0xFFFF5A5A}, null);
        Matrix m = new Matrix();
        m.setRotate(-90, x0, cy);   // CSS conic-gradient starts at the top
        sg.setLocalMatrix(m);
        p.setShader(sg);
        c.drawCircle(x0, cy, ir, p);
        float fc = (float) Math.hypot(ir, ir);   // radial-gradient(circle) reaches the farthest corner of its 28 px box
        p.setShader(new RadialGradient(x0, cy, fc, new int[]{0xFFFFFFFF, 0x00FFFFFF}, new float[]{0f, .6f}, Shader.TileMode.CLAMP));
        c.drawCircle(x0, cy, ir, p);
        // WHITE: cool at the top, neutral, warm at the bottom
        float x1 = bx(1) + 17 * d;
        p.setShader(new LinearGradient(0, cy - ir, 0, cy + ir, new int[]{0xFFD7E4FF, 0xFFFFFFFF, 0xFFFFD29A}, new float[]{0f, .5f, 1f}, Shader.TileMode.CLAMP));
        c.drawCircle(x1, cy, ir, p);
        p.setShader(null);
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        if (e.getActionMasked() == MotionEvent.ACTION_DOWN) return true;
        if (e.getActionMasked() != MotionEvent.ACTION_UP) return true;
        float x = e.getX();
        boolean w;
        if (x < bx(1) - 3 * d) w = false;
        else w = true;
        if (w != white) {
            white = w;
            invalidate();
            if (listener != null) listener.onMode(w);
        }
        return true;
    }
}
