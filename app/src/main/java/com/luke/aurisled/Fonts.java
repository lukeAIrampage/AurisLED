package com.luke.aurisled;

import android.content.Context;
import android.graphics.Typeface;

import java.io.InputStream;

/** Outfit (bundled at build time as assets/outfit.ttf), with a system fallback. */
final class Fonts {
    private Fonts() {}

    private static Typeface regular, medium, semibold;

    static Typeface regular(Context c) {
        if (regular == null) regular = load(c, 400, Typeface.create("sans-serif", Typeface.NORMAL));
        return regular;
    }

    static Typeface medium(Context c) {
        if (medium == null) medium = load(c, 500, Typeface.create("sans-serif-medium", Typeface.NORMAL));
        return medium;
    }

    static Typeface semibold(Context c) {
        if (semibold == null) semibold = load(c, 600, Typeface.create("sans-serif-medium", Typeface.NORMAL));
        return semibold;
    }

    private static final java.util.HashMap<String, Typeface> INTER = new java.util.HashMap<>();

    /** Inter (bundled at build time as assets/inter.ttf, variable: weight + optical size), the MODERN skin's type, as in the preview. */
    static Typeface inter(Context c, int weight, float size) {
        String k = weight + "/" + Math.round(size);
        Typeface t = INTER.get(k);
        if (t != null) return t;
        try {
            InputStream in = c.getAssets().open("inter.ttf");
            in.close();
            t = new Typeface.Builder(c.getAssets(), "inter.ttf")
                    .setFontVariationSettings("'wght' " + weight + ", 'opsz' " + Math.max(14, Math.min(32, Math.round(size))))
                    .build();
        } catch (Exception e) {
            t = null;
        }
        if (t == null) t = Typeface.create(weight >= 500 ? "sans-serif-medium" : "sans-serif", Typeface.NORMAL);
        INTER.put(k, t);
        return t;
    }

    private static Typeface load(Context c, int weight, Typeface fallback) {
        try {
            InputStream in = c.getAssets().open("outfit.ttf");
            in.close();
            Typeface t = new Typeface.Builder(c.getAssets(), "outfit.ttf")
                    .setFontVariationSettings("'wght' " + weight)
                    .build();
            return t != null ? t : fallback;
        } catch (Exception e) {
            return fallback;
        }
    }
}
