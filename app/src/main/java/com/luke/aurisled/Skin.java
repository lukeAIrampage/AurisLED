package com.luke.aurisled;

import android.content.Context;
import android.content.res.Resources;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.Shader;
import android.view.View;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;

/** Which look the main screen wears. CARBON (and SKÓRA): chrome frames, black climate-style panels, round car screen. */
final class Skin {
    private Skin() {
    }

    static boolean carbon;
    /** MODERN (liquid glass) is the current skin: the base views draw only what rides on top of the glass. */
    static boolean modern;
    /** The glass renderer is up (GLES 2 compiled the shaders); without it the views draw a plain fallback. */
    static volatile boolean glassOk;

    private static final java.util.HashMap<Integer, Bitmap> CACHE = new java.util.HashMap<>();

    static Bitmap bitmap(Resources res, int id) {
        Bitmap b = CACHE.get(id);
        if (b == null) {
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inScaled = false;
            b = BitmapFactory.decodeResource(res, id, o);
            CACHE.put(id, b);
        }
        return b;
    }

    /**
     * Glass over the round car screen (CARBON): a crescent of light along the rim, like the climate display,
     * a slight dark-to-light wash and a thin bright edge. Sits exactly over the screen baked into the background.
     */
    static final class Glass extends View {
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path clip = new Path();
        private final float d;

        Glass(Context c) {
            super(c);
            d = getResources().getDisplayMetrics().density;
        }

        @Override
        protected void onDraw(Canvas c) {
            float w = getWidth(), cx = w / 2f, cy = getHeight() / 2f, r = w / 2f;
            if (r <= 0) return;
            float k = w / (228 * d); // designed at 228 dp
            clip.reset();
            clip.addCircle(cx, cy, r, Path.Direction.CW);
            c.save();
            c.clipPath(clip);
            // crescent: off-centre radial ramp (centre at 56 % / 62 %), only the far rim lights up
            float gx = w * .56f, gy = getHeight() * .62f, R = 138 * d * k;
            p.setShader(new RadialGradient(gx, gy, R, new int[]{0x00FFFFFF, 0x00FFFFFF, 0x29FFFFFF, 0x99FFFFFF, 0xD9FFFFFF},
                    new float[]{0f, 118f / 138f, 124f / 138f, 131f / 138f, 1f}, Shader.TileMode.CLAMP));
            c.drawCircle(cx, cy, r, p);
            p.setShader(new LinearGradient(0, 0, 0, getHeight(), new int[]{0x2E000000, 0x00FFFFFF, 0x12FFFFFF}, new float[]{0f, .45f, 1f}, Shader.TileMode.CLAMP));
            c.drawCircle(cx, cy, r, p);
            p.setShader(null);
            p.setStyle(Paint.Style.STROKE);
            p.setColor(0x24FFFFFF);
            p.setStrokeWidth(5 * d);
            c.drawCircle(cx, cy, r - 2.5f * d, p); // soft inner glow
            p.setColor(0x6BFFFFFF);
            p.setStrokeWidth(d);
            c.drawCircle(cx, cy, r - d / 2, p);    // bright edge
            c.restore();
            p.setColor(0x99000000);
            c.drawCircle(cx, cy, r + d / 2, p);    // dark outline
            p.setStyle(Paint.Style.FILL);
        }
    }
}
