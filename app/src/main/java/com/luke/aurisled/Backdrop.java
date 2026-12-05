package com.luke.aurisled;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.Shader;
import android.view.View;

/** Dark cabin background with a faint glow of the zone colors, like light spilling into the car. */
final class Backdrop extends View {
    private int a = 0xFFFFFF, b = 0xFFFFFF;
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);

    Backdrop(Context c) {
        super(c);
    }

    void setColors(int first, int last) {
        a = first;
        b = last;
        invalidate();
    }

    @Override
    protected void onDraw(Canvas c) {
        c.drawColor(0xFF0A0C10);
        int w = getWidth(), h = getHeight();
        if (w == 0 || h == 0) return;
        p.setShader(new RadialGradient(w * .2f, h * .58f, h * .62f, 0x21000000 | a, a & 0xFFFFFF, Shader.TileMode.CLAMP));
        c.drawRect(0, 0, w, h, p);
        p.setShader(new RadialGradient(w * .2f, h * .3f, h * .5f, 0x1F000000 | b, b & 0xFFFFFF, Shader.TileMode.CLAMP));
        c.drawRect(0, 0, w, h, p);
    }
}
