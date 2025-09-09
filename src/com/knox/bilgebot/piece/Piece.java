package com.knox.bilgebot.piece;

import java.awt.Color;
import java.util.ArrayList;

/**
 * Base tile type. Holds two reference colors:
 *  - centerColor: above-water
 *  - centerColorWater: underwater
 *
 * Matching is tolerance-based (per-channel ΔRGB).
 */
public abstract class Piece {

    private static final int DEFAULT_TOL = 12; // tighten to 8–10 if you see collisions

    private final Color centerColor;
    private final Color centerColorWater;

    /** Global registry for non-standard pieces (specials/sentinels). */
    public static final ArrayList<Piece> pieces = populatePieces();

    protected Piece(Color centerColor, Color centerColorWater) {
        this.centerColor = centerColor;
        this.centerColorWater = centerColorWater;
    }

    /** Populate with your non-standard types; keep normals in StandardPiece.pieces. */
    private static ArrayList<Piece> populatePieces() {
        ArrayList<Piece> list = new ArrayList<>();
        // Sentinels (optional)
        try { list.add(new NullPiece()); } catch (Throwable ignore) {}
        try { list.add(new FuturePiece()); } catch (Throwable ignore) {}
        // Specials
        try { list.add(new BlowfishPiece()); } catch (Throwable ignore) {}
        try { list.add(new CrabPiece()); } catch (Throwable ignore) {}
        try { list.add(new JellyfishPiece()); } catch (Throwable ignore) {}
        return list;
    }

    // ---------- Matching helpers ------------------------------------------------------

    private static boolean closeRgb(Color a, Color b, int tol) {
        if (a == null || b == null) return false;
        return Math.abs(a.getRed()   - b.getRed())   <= tol &&
               Math.abs(a.getGreen() - b.getGreen()) <= tol &&
               Math.abs(a.getBlue()  - b.getBlue())  <= tol;
    }

    private static int manhattan(Color a, Color b) {
        return Math.abs(a.getRed() - b.getRed())
             + Math.abs(a.getGreen() - b.getGreen())
             + Math.abs(a.getBlue() - b.getBlue());
    }

    /** Soft match against either "air" or "water" reference using DEFAULT_TOL. */
    public boolean isColorPiece(Color sampled) {
        return closeRgb(sampled, centerColor, DEFAULT_TOL)
            || closeRgb(sampled, centerColorWater, DEFAULT_TOL);
    }

    /** Lower is better; min distance to either reference color. */
    public int bestScore(Color sampled) {
        int a = (centerColor == null) ? Integer.MAX_VALUE : manhattan(sampled, centerColor);
        int w = (centerColorWater == null) ? Integer.MAX_VALUE : manhattan(sampled, centerColorWater);
        return Math.min(a, w);
    }

    public Color getCenterColor() { return centerColor; }
    public Color getCenterColorWater() { return centerColorWater; }

    // ---------- Identity contract -----------------------------------------------------

    @Override public boolean equals(Object o) { return o != null && o.getClass().equals(this.getClass()); }
    @Override public int hashCode() { return getClass().hashCode(); }
    @Override public String toString() { return getClass().getSimpleName(); }
}
