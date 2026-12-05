package com.luke.aurisled;

/**
 * A saved favorite:
 *  GENERIC – just a color, applied to whatever zone is selected (the built-in presets)
 *  ZONE    – a color for one zone (shown with the zone's letter, N / D)
 *  SCENE   – a color per zone (shown as a split dot)
 */
final class Favorite {
    static final int GENERIC = 0, ZONE = 1, SCENE = 2;

    final int type;
    final int[] codes;   // zone codes (ZONE: one, SCENE: all)
    final int[] colors;  // matching colors (GENERIC: one)

    private Favorite(int type, int[] codes, int[] colors) {
        this.type = type;
        this.codes = codes;
        this.colors = colors;
    }

    static Favorite generic(int rgb) {
        return new Favorite(GENERIC, new int[0], new int[]{rgb});
    }

    static Favorite zone(int code, int rgb) {
        return new Favorite(ZONE, new int[]{code}, new int[]{rgb});
    }

    static Favorite scene(int[] codes, int[] colors) {
        return new Favorite(SCENE, codes.clone(), colors.clone());
    }

    /** Main color (first one). */
    int color() {
        return colors[0];
    }

    /** Color for a zone code, or -1. */
    int colorFor(int code) {
        for (int i = 0; i < codes.length; i++) if (codes[i] == code) return colors[i];
        return -1;
    }

    // g:RRGGBB   z:CODE:RRGGBB   s:CODE=RRGGBB,CODE=RRGGBB
    String encode() {
        switch (type) {
            case ZONE:
                return "z:" + codes[0] + ":" + colors[0];
            case SCENE: {
                StringBuilder sb = new StringBuilder("s:");
                for (int i = 0; i < codes.length; i++) {
                    if (i > 0) sb.append(',');
                    sb.append(codes[i]).append('=').append(colors[i]);
                }
                return sb.toString();
            }
            default:
                return "g:" + colors[0];
        }
    }

    static Favorite decode(String s) {
        try {
            if (s.startsWith("z:")) {
                String[] p = s.substring(2).split(":");
                return zone(Integer.parseInt(p[0]), Integer.parseInt(p[1]));
            }
            if (s.startsWith("s:")) {
                String[] items = s.substring(2).split(",");
                int[] codes = new int[items.length], cols = new int[items.length];
                for (int i = 0; i < items.length; i++) {
                    String[] kv = items[i].split("=");
                    codes[i] = Integer.parseInt(kv[0]);
                    cols[i] = Integer.parseInt(kv[1]);
                }
                return scene(codes, cols);
            }
            if (s.startsWith("g:")) return generic(Integer.parseInt(s.substring(2)));
            return generic(Integer.parseInt(s)); // old format: plain number
        } catch (Exception e) {
            return null;
        }
    }
}
