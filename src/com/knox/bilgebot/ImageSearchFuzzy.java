package com.knox.bilgebot;

import java.awt.*;
import java.awt.image.BufferedImage;

/**
 * Fuzzy image search that allows a per-channel tolerance and a percentage of mismatching pixels.
 * Useful when DPI scaling / filtering alters raw pixel values so exact matching fails.
 */
public class ImageSearchFuzzy {
    private final BufferedImage source;
    private final BufferedImage search;

    public ImageSearchFuzzy(BufferedImage source, BufferedImage search) {
        this.source = source;
        this.search = search;
    }

    /**
     * @param perChannelTolerance maximum absolute difference allowed per RGB channel
     * @param allowedMismatchRatio fraction (0-1) of pixels that may exceed tolerance
     * @return top-left Point if found; null otherwise
     */
    public Point search(int perChannelTolerance, double allowedMismatchRatio) {
        if (source == null || search == null) return null;
        int maxY = source.getHeight() - search.getHeight();
        int maxX = source.getWidth() - search.getWidth();
        if (maxX <= 0 || maxY <= 0) return null;

        int searchW = search.getWidth();
        int searchH = search.getHeight();
        int totalPixels = searchW * searchH;
        int allowedMismatch = (int) Math.round(totalPixels * allowedMismatchRatio);

        for (int y = 0; y <= maxY; y++) {
            for (int x = 0; x <= maxX; x++) {
                int mismatches = 0;
                // Quick reject on first pixel
                if (!withinTolerance(source.getRGB(x, y), search.getRGB(0, 0), perChannelTolerance)) continue;
                boolean stillPossible = true;
                for (int sy = 0; sy < searchH && stillPossible; sy++) {
                    for (int sx = 0; sx < searchW; sx++) {
                        int src = source.getRGB(x + sx, y + sy);
                        int tgt = search.getRGB(sx, sy);
                        if (!withinTolerance(src, tgt, perChannelTolerance)) {
                            mismatches++;
                            if (mismatches > allowedMismatch) { // fail fast
                                stillPossible = false;
                                break;
                            }
                        }
                    }
                }
                if (stillPossible) {
                    return new Point(x, y);
                }
            }
        }
        return null;
    }

    private static boolean withinTolerance(int rgbA, int rgbB, int tol) {
        int rA = (rgbA >> 16) & 0xFF, gA = (rgbA >> 8) & 0xFF, bA = rgbA & 0xFF;
        int rB = (rgbB >> 16) & 0xFF, gB = (rgbB >> 8) & 0xFF, bB = rgbB & 0xFF;
        return Math.abs(rA - rB) <= tol && Math.abs(gA - gB) <= tol && Math.abs(bA - bB) <= tol;
    }
}
