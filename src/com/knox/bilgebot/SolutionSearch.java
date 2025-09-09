
package com.knox.bilgebot;

import com.knox.bilgebot.piece.FuturePiece;
import com.knox.bilgebot.piece.NullPiece;
import com.knox.bilgebot.piece.Piece;
import com.knox.bilgebot.piece.StandardPiece;
import com.knox.bilgebot.solution.Solution;

import java.awt.Point;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Created by Jacob on 7/13/2015.
 *
 * Null-safe + thread-aggregation hardened + safer tickBoard.
 */
public class SolutionSearch {
    // Static penalty map: board signature -> swap position -> penalty
    private static final Map<Integer, Map<Point, Integer>> repeatPenalties = new HashMap<>();
    private static final int REPEAT_PENALTY = 200; // Tune as needed
    private final Piece[][] board;
    private Piece[][] cleanBoard;
    private final int startIndex;
    private final int endIndex; //exclusive

    public SolutionSearch(final Piece[][] board, int depth, int startIndex, int endIndex)
    {
        this.board = new Piece[board.length][board[0].length];
        for (int i = 0; i < board.length; i++) //Copy array
        {
            System.arraycopy(board[i], 0, this.board[i], 0, board[0].length);
        }
        cleanBoard = new Piece[board.length][board[0].length];
        this.startIndex = startIndex;
        this.endIndex = endIndex;
    }

    /** Single-threaded depth search across a segment. Never returns null. */
    public List<Swap> searchDepth(int depth)
    {
    List<Swap> bestSwap = null;

        // New: Prioritize larger clears, combos, and chain reactions. Look ahead up to 3 moves.
        int maxLookahead = Math.max(2, Math.min(3, depth));
        boolean foundClear = false;
        List<Swap> bestClearSwap = null;
        int bestClearScore = Integer.MIN_VALUE;
        List<Swap> bestSetupSwap = null;
        int bestSetupScore = Integer.MIN_VALUE;
        for (int i = startIndex; i < endIndex; i++) {
            int y = i / board[0].length;
            int x = i % board[0].length;
            if (x == board[0].length - 1) continue;
            if (!(board[y][x] instanceof StandardPiece) || !(board[y][x + 1] instanceof StandardPiece)) continue;
            if (board[y][x].equals(board[y][x + 1])) continue;

            swapAdjacent(x, y);
            for (int k = 0; k < board.length; k++) {
                System.arraycopy(board[k], 0, cleanBoard[k], 0, board[0].length);
            }
            // Score the immediate clear
            ScoreSearch scoreSearch = new ScoreSearch(board);
            Solution solution = scoreSearch.search();
            int initialScore = solution.getScore();
            int clearSize = getClearSize(solution);
            int score = 0;
            // Reward larger clears
            if (clearSize >= 5) score += 100;
            else if (clearSize == 4) score += 40;
            else if (clearSize == 3) score += 10;
            // Reward combos (chain reactions)
            int comboCount = 0;
            Solution tempSolution;
            while ((tempSolution = scoreSearch.search()).getScore() > 0) {
                comboCount++;
                int tempClear = getClearSize(tempSolution);
                if (tempClear >= 5) score += 80;
                else if (tempClear == 4) score += 30;
                else if (tempClear == 3) score += 8;
                cleanBoard = ScoreSearch.searchAndRemove(cleanBoard);
                cleanBoard = SolutionSearch.tickBoard(cleanBoard);
                scoreSearch = new ScoreSearch(cleanBoard);
            }
            if (comboCount > 0) score += comboCount * 25; // bonus for chains
            score += initialScore;

            // Look ahead: simulate up to 2 more moves
            boolean setupLeadsToCombo = false;
            if (initialScore == 0) {
                // Only allow dry/setup moves if they set up a combo in the next move
                if (depth > 1 && maxLookahead > 1) {
                    SolutionSearch solDepthSearch = new SolutionSearch(cleanBoard, depth - 1, 0, board.length * board[0].length);
                    List<Swap> depthSwaps = solDepthSearch.searchDepth(depth - 1);
                    if (depthSwaps != null && !depthSwaps.isEmpty()) {
                        // Simulate the next move
                        Swap nextSwap = depthSwaps.get(0);
                        if (nextSwap != null && nextSwap.getSolution() != null && nextSwap.getSolution().getScore() > 0 && !(nextSwap.getSolution() instanceof com.knox.bilgebot.solution.NoSolution)) {
                            setupLeadsToCombo = true;
                        }
                    }
                }
                // Penalize dry moves that do not set up a combo
                if (!setupLeadsToCombo) {
                    score -= 1000; // Large penalty to avoid these moves
                }
            }

            // Discount future value for non-dry moves
            if (initialScore > 0 && depth > 1 && maxLookahead > 1) {
                SolutionSearch solDepthSearch = new SolutionSearch(cleanBoard, depth - 1, 0, board.length * board[0].length);
                List<Swap> depthSwaps = solDepthSearch.searchDepth(depth - 1);
                int lookaheadScore = sumSwapScores(depthSwaps);
                score += lookaheadScore * 0.7; // discount future value
            }

            // Penalize repeated swaps for this board state
            int boardSig = boardSignature(board);
            Point swapPoint = new Point(x, y);
            if (repeatPenalties.containsKey(boardSig)) {
                Integer penalty = repeatPenalties.get(boardSig).get(swapPoint);
                if (penalty != null) {
                    System.out.println("[DEBUG] Penalizing repeated swap " + swapPoint + " on board " + boardSig + " by " + penalty);
                    score -= penalty;
                }
            }

            // Track best clear and best setup
            if (clearSize >= 3) {
                foundClear = true;
                if (score > bestClearScore) {
                    bestClearScore = score;
                    bestClearSwap = new ArrayList<>();
                    bestClearSwap.add(new Swap(x, y, solution));
                }
            } else {
                // Setup move: doesn't clear, but may be needed
                if (setupLeadsToCombo && score > bestSetupScore) {
                    bestSetupScore = score;
                    bestSetupSwap = new ArrayList<>();
                    bestSetupSwap.add(new Swap(x, y, solution));
                }
            }
            swapAdjacent(x, y);
        }
        // Prefer clears, but fallback to best setup if no clears available
        if (foundClear && bestClearSwap != null) {
            return bestClearSwap;
        } else if (bestSetupSwap != null) {
            return bestSetupSwap;
        } else {
            return Collections.emptyList();
        }
    }

    // Helper to estimate the size of a clear from a Solution (override for real logic)
    private int getClearSize(Solution solution) {
        // TODO: Replace with real logic if Solution subclasses provide clear size
        String s = solution.toString();
        if (s.contains("5")) return 5;
        if (s.contains("4")) return 4;
        if (s.contains("3")) return 3;
        return 0;
    }

    /** Multi-threaded segmentation. Never returns null. */
    // Helper to generate a simple signature for a board state
    private static int boardSignature(Piece[][] board) {
        int sig = 0;
        for (int y = 0; y < board.length; y++) {
            for (int x = 0; x < board[0].length; x++) {
                sig = 31 * sig + (board[y][x] == null ? 0 : board[y][x].hashCode());
            }
        }
        return sig;
    }

    // Public method to add a penalty for a swap on a board signature
    public static void addRepeatPenalty(int boardSig, Point swapPoint) {
        Map<Point, Integer> map = repeatPenalties.computeIfAbsent(boardSig, k -> new HashMap<>());
        map.put(swapPoint, REPEAT_PENALTY);
    }
    public List<Swap> searchDepthThreads(int numThreads, int depth)
    {
        int totalCells = board.length * board[0].length;
        int threads = Math.max(1, numThreads);
        int segmentSize = Math.max(1, totalCells / threads);

        SolutionSearchThread[] t = new SolutionSearchThread[threads];
        for (int i = 0; i < threads; i++)
        {
            int start = i * segmentSize;
            int end = (i == threads - 1) ? totalCells : Math.min(totalCells, (i + 1) * segmentSize);
            SolutionSearch worker = new SolutionSearch(board, depth, start, end);
            t[i] = new SolutionSearchThread(worker, depth);
            t[i].start();
        }

        List<Swap> bestSwaps = null;
        for (int i = 0; i < threads; i++)
        {
            try { t[i].join(); } catch (InterruptedException e) { e.printStackTrace(); }
            List<Swap> solSwaps = t[i].getSwaps();
            if (solSwaps == null) solSwaps = Collections.emptyList();
            boolean isBetter = false;
            if (bestSwaps == null) {
                isBetter = true;
            } else {
                int solScore = sumSwapScores(solSwaps);
                int bestScore = sumSwapScores(bestSwaps);
                if (solScore > bestScore) {
                    isBetter = true;
                } else if (solScore == bestScore) {
                    if (bestSwaps.size() > solSwaps.size()) {
                        isBetter = true;
                    }
                }
            }
            if (isBetter) {
                bestSwaps = solSwaps;
            }
        }

        return (bestSwaps == null) ? Collections.emptyList() : bestSwaps;
    }

    private static int sumSwapScores(List<Swap> swaps)
    {
        if (swaps == null || swaps.isEmpty()) return 0;
        int sum = 0;
        for (Swap swap : swaps)
        {
            if (swap != null) sum += swap.getScore();
        }
        return sum;
    }

    private void swapAdjacent(int xPos, int yPos)
    {
        StandardPiece tempPiece = (StandardPiece) board[yPos][xPos]; //Swap
        board[yPos][xPos] = board[yPos][xPos + 1];
        board[yPos][xPos + 1] = tempPiece;
    }

    /** Gravity tick: compact columns; treat FuturePiece/NullPiece as empty; fill with NullPiece. */
    public static Piece[][] tickBoard(Piece[][] board)
    {
        int rows = board.length;
        int cols = board[0].length;

        for (int x = 0; x < cols; x++)
        {
            int writeY = rows - 1; // bottom-most solid destination
            // move solids down
            for (int y = rows - 1; y >= 0; y--)
            {
                Piece p = board[y][x];
                if (!(p instanceof FuturePiece) && !(p instanceof NullPiece))
                {
                    if (writeY != y) board[writeY][x] = p;
                    writeY--;
                }
            }
            // fill remainder with NullPiece
            for (int y = writeY; y >= 0; y--)
            {
                board[y][x] = new NullPiece();
            }
        }
        return board;
    }

    public static void printBoard(Piece[][] board)
    {
        for (int i = 0; i < board.length; i++)
        {
            for (int j = 0; j < board[0].length; j++)
            {
                if (board[i][j] != null)
                {
                    int idx = StandardPiece.pieces.indexOf(board[i][j]);
                    if (idx >= 0) System.out.printf("%d ", idx); else System.out.print("S ");
                } else
                {
                    System.out.print("N ");
                }
            }
            System.out.println();
        }
        System.out.println("========");
    }
}
