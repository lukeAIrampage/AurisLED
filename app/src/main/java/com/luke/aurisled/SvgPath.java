package com.luke.aurisled;

import android.graphics.Path;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Tiny parser for absolute SVG path data (M, L, C, Q, Z), so the car can be drawn from the same paths as the preview. */
final class SvgPath {
    private SvgPath() {}

    private static final Pattern TOKEN = Pattern.compile("[MLCQZ]|-?[0-9]*\\.?[0-9]+");

    static Path parse(String d) {
        List<String> t = new ArrayList<>();
        Matcher m = TOKEN.matcher(d);
        while (m.find()) t.add(m.group());
        Path p = new Path();
        int i = 0;
        char cmd = 'M';
        while (i < t.size()) {
            String s = t.get(i);
            char c0 = s.charAt(0);
            if (Character.isLetter(c0)) {
                cmd = c0;
                i++;
                if (cmd == 'Z') {
                    p.close();
                    continue;
                }
            }
            switch (cmd) {
                case 'M':
                    p.moveTo(f(t, i), f(t, i + 1));
                    i += 2;
                    cmd = 'L';
                    break;
                case 'L':
                    p.lineTo(f(t, i), f(t, i + 1));
                    i += 2;
                    break;
                case 'C':
                    p.cubicTo(f(t, i), f(t, i + 1), f(t, i + 2), f(t, i + 3), f(t, i + 4), f(t, i + 5));
                    i += 6;
                    break;
                case 'Q':
                    p.quadTo(f(t, i), f(t, i + 1), f(t, i + 2), f(t, i + 3));
                    i += 4;
                    break;
                default:
                    i++;
            }
        }
        return p;
    }

    private static float f(List<String> t, int i) {
        return Float.parseFloat(t.get(i));
    }
}
