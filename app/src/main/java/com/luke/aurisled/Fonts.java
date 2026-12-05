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
