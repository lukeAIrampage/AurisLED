package com.luke.aurisled;

/**
 * Colour glides through OKLCH (lightness, chroma, hue), as in the preview: red -> cyan passes vivid pink / violet / blue
 * instead of the muddy grey-violet a straight RGB mix gives between opposite colours.
 */
final class OkColor {
    private OkColor() {
    }

    private static double toLin(int v) {
        double x = v / 255.0;
        return x <= .04045 ? x / 12.92 : Math.pow((x + .055) / 1.055, 2.4);
    }

    private static int toS(double v) {
        double x = v <= .0031308 ? 12.92 * v : 1.055 * Math.pow(Math.max(0, v), 1 / 2.4) - .055;
        return (int) Math.round(255 * Math.max(0, Math.min(1, x)));
    }

    private static double[] lch(int c) {
        double r = toLin(c >> 16 & 255), g = toLin(c >> 8 & 255), b = toLin(c & 255);
        double l = Math.cbrt(.4122214708 * r + .5363325363 * g + .0514459929 * b), m = Math.cbrt(.2119034982 * r + .6806995451 * g + .1073969566 * b),
                s = Math.cbrt(.0883024619 * r + .2817188376 * g + .6299787005 * b);
        double L = .2104542553 * l + .793617785 * m - .0040720468 * s, A = 1.9779984951 * l - 2.428592205 * m + .4505937099 * s,
                B = .0259040371 * l + .7827717662 * m - .808675766 * s;
        return new double[]{L, Math.hypot(A, B), Math.atan2(B, A)};
    }

    private static double[] rgbOf(double L, double C, double h) {
        double A = C * Math.cos(h), B = C * Math.sin(h);
        double l = Math.pow(L + .3963377774 * A + .2158037573 * B, 3), m = Math.pow(L - .1055613458 * A - .0638541728 * B, 3),
                s = Math.pow(L - .0894841775 * A - 1.291485548 * B, 3);
        return new double[]{4.0767416621 * l - 3.3077115913 * m + .2309699292 * s, -1.2684380046 * l + 2.6097574011 * m - .3413193965 * s,
                -.0041960863 * l - .7034186147 * m + 1.707614701 * s};
    }

    private static boolean out(double[] v) {
        for (double x : v) if (x < -.002 || x > 1.002) return true;
        return false;
    }

    /** a → b at t (0..1), RGB ints without alpha. */
    static int mix(int a, int b, float t) {
        a &= 0xFFFFFF;
        b &= 0xFFFFFF;
        if (t <= 0) return a;
        if (t >= 1) return b;
        double[] p = lch(a), q = lch(b);
        double dh = q[2] - p[2];
        if (dh > Math.PI) dh -= 2 * Math.PI;
        if (dh < -Math.PI) dh += 2 * Math.PI;
        if (p[1] < .02) {
            p[2] = q[2];
            dh = 0;
        } else if (q[1] < .02) dh = 0;
        double L = p[0] + (q[0] - p[0]) * t, h = p[2] + dh * t, C = p[1] + (q[1] - p[1]) * t;
        double[] v = rgbOf(L, C, h);
        if (out(v)) {   // into the screen's gamut: lower chroma, keep lightness and hue
            double lo = 0, hi = C;
            for (int i = 0; i < 16; i++) {
                double mm = (lo + hi) / 2;
                if (out(rgbOf(L, mm, h))) hi = mm;
                else lo = mm;
            }
            v = rgbOf(L, lo, h);
        }
        return toS(v[0]) << 16 | toS(v[1]) << 8 | toS(v[2]);
    }
}
