package com.luke.aurisled;

/** "UI ANIMATION" switch: when off, every UI transition is instant (the intro and the LEDs' own fading are not affected). */
final class Anim {
    private Anim() {
    }

    static boolean on = true;

    static long ms(long duration) {
        return on ? duration : 0;
    }
}
