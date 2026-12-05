package com.luke.aurisled;

/** One controllable light zone in the car. */
final class Zone {
    final String name;
    final int code;      // zone byte sent to the controller
    final int[] parts;   // which parts of the car drawing belong to it (CarView.PART_*)
    int color = 0xFFFFFF;
    int brightness = 100;

    Zone(String name, int code, int... parts) {
        this.name = name;
        this.code = code;
        this.parts = parts;
    }
}
