package com.luke.aurisled;

/** One controllable light zone in the car. */
final class Zone {
    final String name;
    final int code;      // zone byte sent to the controller
    final int[] parts;   // which parts of the car drawing belong to it (CarView.PART_*)
    int color = 0xFFFFFF;
    int brightness = 100;

    static final int FEET = 0x10, DASH = 0x40;
    /** The doors' own channel (found with the channel test; to be confirmed in the car). */
    static final int DOORS = 0x20;

    static Zone byCode(java.util.List<Zone> zones, int code) {
        for (Zone z : zones) if (z.code == code) return z;
        return zones.get(0);
    }

    Zone(String name, int code, int... parts) {
        this.name = name;
        this.code = code;
        this.parts = parts;
    }
}
