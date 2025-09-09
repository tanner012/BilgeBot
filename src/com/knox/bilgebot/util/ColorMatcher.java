package com.knox.bilgebot.util;

import java.awt.Color;

public final class ColorMatcher {
    private ColorMatcher() {}

    public static boolean closeRgb(Color a, Color b, int tolPerChannel) {
        return Math.abs(a.getRed() - b.getRed())   <= tolPerChannel &&
               Math.abs(a.getGreen() - b.getGreen()) <= tolPerChannel &&
               Math.abs(a.getBlue() - b.getBlue())  <= tolPerChannel;
    }

    public static int manhattan(Color a, Color b) {
        return Math.abs(a.getRed() - b.getRed()) +
               Math.abs(a.getGreen() - b.getGreen()) +
               Math.abs(a.getBlue() - b.getBlue());
    }

    public static int scoreAgainst(Color s, Color refA, Color refB) {
        int sa = (refA == null) ? Integer.MAX_VALUE : manhattan(s, refA);
        int sb = (refB == null) ? Integer.MAX_VALUE : manhattan(s, refB);
        return Math.min(sa, sb);
    }
}
