package com.luke.aurisled;

/**
 * Commands for the HRS-MBLEM controller (Magic CarLight protocol),
 * read from the original app's own logs.
 *
 *   Color:      8E 07 05 03 RR GG BB 10 ZZ
 *   Brightness: 8E 03 01 VV ZZ          (VV = 0x02..0x63, i.e. 2..99 %)
 *
 * ZZ is the zone: 0x10, 0x20, 0x40 (outputs of the controller).
 */
final class Led {
    private Led() {}

    static byte[] color(int rgb, int zone) {
        return new byte[]{
                (byte) 0x8E, 0x07, 0x05, 0x03,
                (byte) ((rgb >> 16) & 0xFF),
                (byte) ((rgb >> 8) & 0xFF),
                (byte) (rgb & 0xFF),
                0x10,
                (byte) zone
        };
    }

    /** @param percent 1..100 as shown in the app */
    static byte[] brightness(int percent, int zone) {
        int v = Math.round(percent * 99f / 100f);
        if (v < 2) v = 2;
        if (v > 99) v = 99;
        return new byte[]{(byte) 0x8E, 0x03, 0x01, (byte) v, (byte) zone};
    }
}
