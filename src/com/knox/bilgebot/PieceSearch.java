package com.knox.bilgebot;

import com.knox.bilgebot.piece.CrabPiece;
import com.knox.bilgebot.piece.NullPiece;
import com.knox.bilgebot.piece.Piece;
import com.knox.bilgebot.piece.StandardPiece;

import java.awt.Color;
import java.awt.image.BufferedImage;
import java.util.HashMap;
import java.util.Map;
import java.util.function.Supplier;

/**
 * 3×3 center sampling with foam handling, tolerance matching, nearest-neighbor fallback,
 * and NullPiece fill so the solver always gets a complete board.
 */
public class PieceSearch {

    private final BufferedImage screenCapture;
    private Piece[][] lastGrid; // optional debounce

    public PieceSearch(BufferedImage image) {
        this.screenCapture = image;
    }

    public Piece[][] searchPieces() {
        Piece[][] out = new Piece[PIECES_PER_COL][PIECES_PER_ROW];

        for (int y = 0; y < PIECES_PER_COL; y++) {
            for (int x = 0; x < PIECES_PER_ROW; x++) {

                final int cx = BORDER_WIDTH + PIECE_LENGTH / 2 + PIECE_LENGTH * x + PIECE_OFFSET;
                final int cy = BORDER_WIDTH + PIECE_LENGTH / 2 + PIECE_LENGTH * y + PIECE_OFFSET;

                // Stabilized sample; if bright & low saturation (foam), probe slightly lower
                Color sampled = sampleCenterAvg3x3(screenCapture, cx, cy);
                if (washedOut(sampled)) sampled = sampleCenterAvg3x3(screenCapture, cx, cy + 6);

                // 1) Standard pieces (tolerance + tie-break)
                Piece best = null;
                int bestScore = Integer.MAX_VALUE;
                for (int i = 0; i < StandardPiece.pieces.size(); i++) {
                    Piece p = StandardPiece.pieces.get(i);
                    if (p.isColorPiece(sampled)) {
                        int score = p.bestScore(sampled);
                        if (score < bestScore) { best = p; bestScore = score; }
                    }
                }

                // 2) Specials/sentinels
                if (best == null) {
                    for (int i = 0; i < Piece.pieces.size(); i++) {
                        Piece p = Piece.pieces.get(i);
                        if (p.isColorPiece(sampled)) {
                            int score = p.bestScore(sampled);
                            if (score < bestScore) { best = p; bestScore = score; }
                        }
                    }
                }

                // 2.5) Nearest-known standard if reasonably close (reduces spurious NullPiece)
                if (best == null) {
                    int cap = 60; // Manhattan distance cap
                    Piece nearest = null; int nn = Integer.MAX_VALUE;
                    for (int i = 0; i < StandardPiece.pieces.size(); i++) {
                        Piece p = StandardPiece.pieces.get(i);
                        int score = p.bestScore(sampled);
                        if (score < nn) { nn = score; nearest = p; }
                    }
                    if (nn <= cap) best = nearest;
                }

                // 3) Legacy lower probe for Crab
                if (best == null) {
                    Color lower = sampleCenterAvg3x3(screenCapture, cx, cy + 10);
                    Piece crab = new CrabPiece();
                    if (crab.isColorPiece(lower)) best = crab;
                }

                // FINAL: never return null — fill as NullPiece
                if (best == null) best = new NullPiece();

                out[y][x] = best;
            }
        }

        // Optional debounce: persist previous class for one frame to dampen flicker
        if (lastGrid != null) {
            for (int r = 0; r < out.length; r++) {
                for (int c = 0; c < out[r].length; c++) {
                    Piece prev = lastGrid[r][c], now = out[r][c];
                    if (prev != null && now != null && !prev.getClass().equals(now.getClass())) {
                        out[r][c] = prev;
                    }
                }
            }
        }
        lastGrid = out;

        logScanSummary(out);
        return out;
    }

    public void retrieveColors() {
        System.out.println("==============================================================");
        for (int y = 0; y < PIECES_PER_COL; y++) {
            for (int x = 0; x < PIECES_PER_ROW; x++) {
                int xPos = BORDER_WIDTH + PIECE_LENGTH / 2 + PIECE_LENGTH * x + PIECE_OFFSET;
                int yPos = BORDER_WIDTH + PIECE_LENGTH / 2 + PIECE_LENGTH * y + PIECE_OFFSET + 10;
                Color color = new Color(screenCapture.getRGB(xPos, yPos));
                System.out.println("(" + x + ", " + y + "): " + color.getRed() + " " + color.getGreen() + " " + color.getBlue());
            }
        }
    }

    // ---------- Sampling & stability helpers -----------------------------------------

    private static Color sampleCenterAvg3x3(BufferedImage img, int cx, int cy) {
        int x0 = clamp(cx - 1, 0, img.getWidth() - 1);
        int y0 = clamp(cy - 1, 0, img.getHeight() - 1);
        int x1 = clamp(cx + 1, 0, img.getWidth() - 1);
        int y1 = clamp(cy + 1, 0, img.getHeight() - 1);

        long r = 0, g = 0, b = 0; int count = 0;
        for (int y = y0; y <= y1; y++) for (int x = x0; x <= x1; x++) {
            int rgb = img.getRGB(x, y);
            r += (rgb >> 16) & 0xFF; g += (rgb >> 8) & 0xFF; b += rgb & 0xFF; count++;
        }
        int rr = (int)Math.round(r / (double)count);
        int gg = (int)Math.round(g / (double)count);
        int bb = (int)Math.round(b / (double)count);
        return new Color(rr, gg, bb);
    }

    private static boolean washedOut(Color c) {
        int max = Math.max(c.getRed(), Math.max(c.getGreen(), c.getBlue()));
        int min = Math.min(c.getRed(), Math.min(c.getGreen(), c.getBlue()));
        return max > 200 && (max - min) < 25; // bright & low saturation → foam highlight
    }

    public static int boardSignature(BufferedImage img) {
        final int BORDER = 7, LEN = 45, OFF = -3, ROWS = 12, COLS = 6;
        int h = 0x811C9DC5; // FNV-ish
        for (int y = 0; y < ROWS; y++) for (int x = 0; x < COLS; x++) {
            int cx = BORDER + LEN/2 + LEN*x + OFF;
            int cy = BORDER + LEN/2 + LEN*y + OFF;
            Color c = sampleCenterAvg3x3(img, cx, cy);
            h ^= (c.getRed() << 16) ^ (c.getGreen() << 8) ^ c.getBlue();
            h *= 0x01000193;
        }
        return h;
    }

    public static void waitUntilStable(Supplier<BufferedImage> capture, int sameFrames, long maxMs, long pollMs) {
        long deadline = System.currentTimeMillis() + maxMs;
        int same = 0; int last = boardSignature(capture.get());
        while (System.currentTimeMillis() < deadline) {
            try { Thread.sleep(pollMs); } catch (InterruptedException ignored) {}
            int cur = boardSignature(capture.get());
            if (cur == last) { if (++same >= sameFrames) return; }
            else { same = 0; last = cur; }
        }
    }

    private static int clamp(int v, int lo, int hi) { return (v < lo) ? lo : (v > hi) ? hi : v; }

    private static void logScanSummary(Piece[][] grid) {
        int nulls = 0; Map<String,Integer> counts = new HashMap<>();
        for (int r = 0; r < grid.length; r++) for (int c = 0; c < grid[r].length; c++) {
            String name = grid[r][c].getClass().getSimpleName();
            if ("NullPiece".equals(name)) nulls++;
            counts.merge(name, 1, Integer::sum);
        }
        int cells = grid.length * grid[0].length;
        System.out.println("Vision: nulls=" + nulls + "/" + cells + " | counts=" + counts);
    }

    // ---------- Board geometry (unchanged) --------------------------------------------

    private static final int BORDER_WIDTH   = 7;
    private static final int PIECES_PER_ROW = 6;
    private static final int PIECES_PER_COL = 12;
    private static final int PIECE_LENGTH   = 45;
    private static final int PIECE_OFFSET   = -3;
}
