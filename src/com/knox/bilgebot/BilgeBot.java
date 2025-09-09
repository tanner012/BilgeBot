package com.knox.bilgebot;

import com.knox.bilgebot.gui.OverlayFrame;
import com.knox.bilgebot.gui.StatusFrame;
import com.knox.bilgebot.piece.Piece;

import javax.imageio.ImageIO;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.net.URL;
import java.util.ArrayList;
import java.util.List;

/**
 * The base of the bot that decides what action needs to be done
 */
public class BilgeBot
{
    private static final boolean SKIP_IF_UNKNOWN_PIECE = true;
    private static final int PIECE_LENGTH = 45;

    // Anti-repeat & settle tuning
    private static final int HISTORY_SIZE = 4;
    private final List<Point> swapHistory = new ArrayList<>();
    private final List<Integer> sigHistory = new ArrayList<>();
    private Point lastSwapCell = null;
    private int lastPiecesSig = 0; // signature of Piece[][]
    private static final long POST_SWAP_COOLDOWN_MS = 2200; // allow animation to complete

    // After dispatching a swap, wait for the recognized grid to change
    private boolean awaitingResolution = false;
    private long awaitStartMs = 0L;
    private static final long AWAIT_MAX_MS = 5000; // don't wait forever

    private Status status;

    private TickThread tickThread;
    private OverlayFrame overlayFrame;
    private StatusFrame statusFrame;

    private ExternalWindowManager exWinMan;
    private Robot robot;

    private boolean operable = true;
    private Point puzzlePosition;

    private BufferedImage puzzleCorner;
    private BufferedImage selectionCorner;
    private BufferedImage selectionCornerWater;

    private List<Swap> swapQueue = new ArrayList<>();
    private long lastSwapTime = 0;

    private boolean isRunning;

    private MouseMoveThread mouseMoveThread = new MouseMoveThread();

    private boolean autoMode;
    private int depth = 3;
    private int numThreads;

    /**
     * Loads necessary components and launches the StatusFrame to wait for user instruction
     */
    public BilgeBot()
    {
        this.statusFrame = new StatusFrame(this);
        statusFrame.setVisible(true);
        status = new Status(statusFrame);

        status.log("Bilge Bot initializing...");
        status.setStatus("Initializing");

        numThreads = Runtime.getRuntime().availableProcessors();
        status.log("Found " + numThreads + " processors; will run " + numThreads + " threads");

        try
        {
            robot = new Robot();
            status.log("Robot created");
        } catch (AWTException e)
        {
            status.log("Couldn't create robot instance: " + e.getMessage(), Status.Severity.ERROR);
            e.printStackTrace();
            operable = false;
            return;
        }

        status.setStatus("Initializing: loading images");

        URL puzzleCornerUrl = this.getClass().getClassLoader().getResource("puzzle-corner.png");
        if(puzzleCornerUrl == null) {
            status.log("Failed to load puzzle-corner.png from classpath. Ensure it exists at rsc/puzzle-corner.png (case-sensitive).", Status.Severity.ERROR);
            listLocalRscDirectory();
            operable = false;
            return;
        } else {
            try {
                puzzleCorner = ImageIO.read(puzzleCornerUrl);
            } catch (IOException e) {
                status.log("Failed to read puzzle-corner.png: " + e.getMessage(), Status.Severity.ERROR);
                operable = false;
                e.printStackTrace();
                return;
            }
            if(puzzleCorner == null) {
                status.log("puzzle-corner.png decoded to null image", Status.Severity.ERROR);
                operable = false;
                return;
            }
        }

        URL selectionCornerUrl = this.getClass().getClassLoader().getResource("selection-corner.png");
        if(selectionCornerUrl == null) {
            status.log("Failed to load selection-corner.png from classpath", Status.Severity.WARNING);
        } else {
            try {
                selectionCorner = ImageIO.read(selectionCornerUrl);
            } catch (IOException e) {
                status.log("Failed to read selection-corner.png: " + e.getMessage(), Status.Severity.WARNING);
            }
        }

        URL selectionCornerWaterUrl = this.getClass().getClassLoader().getResource("selection-corner-underwater.png");
        if(selectionCornerWaterUrl == null) {
            status.log("Failed to load selection-corner-underwater.png from classpath", Status.Severity.WARNING);
        } else {
            try {
                selectionCornerWater = ImageIO.read(selectionCornerWaterUrl);
            } catch (IOException e) {
                status.log("Failed to read selection-corner-underwater.png: " + e.getMessage(), Status.Severity.WARNING);
            }
        }

        if(!operable) {
            status.log("Initialization aborted due to missing critical resources.", Status.Severity.ERROR);
            return;
        }

        status.log("Done initializing");
        status.setStatus("Waiting to start");
    }

    /**
     * Stops the bot's threads, shutting down the bot
     */
    public void stop()
    {
        if(mouseMoveThread != null)
        {
            mouseMoveThread.shutdown();
        }
        if(tickThread != null)
        {
            tickThread.shutdown();
        }
        swapQueue.clear();
        if(overlayFrame != null)
        {
            overlayFrame.setVisible(false);
        }
        isRunning = false;
        status.setStatus("Stopped");
    }

    /**
     * Prepares the bot to run by waiting on the PP window and bilge puzzle, then launches the threads
     */
    public void init(int depth, boolean auto, boolean overlay)
    {
        this.depth = depth;
        this.autoMode = auto;

        if(!operable)
        {
            return;
        }

        isRunning = true;

        exWinMan = new ExternalWindowManager();
        status.log("External window manager created");

        status.log("Waiting on PP window...");
        status.setStatus("Waiting for Puzzle Pirates window");

        while(!exWinMan.isWindowAvailable())
        {
            try
            {
                Thread.sleep(1000);
            } catch (InterruptedException e)
            {
            }
            if(!isRunning)
            {
                return;
            }
        }

        status.log("Window found. Focusing window");
        exWinMan.restoreWindow();

        status.log("Waiting on bilge puzzle...");
        status.setStatus("Waiting for bilge puzzle");

        boolean foundPuzzle = false;
        Point puzzleCoords = null;
        int attempts = 0;
        long firstAttemptTime = System.currentTimeMillis();
        while (!foundPuzzle)
        {
            Rectangle bounds = exWinMan.getWindowBounds();
            BufferedImage screenCapture = robot.createScreenCapture(bounds);

            ImageSearch exactSearch = new ImageSearch(screenCapture, puzzleCorner);
            puzzleCoords = exactSearch.search();

            if(puzzleCoords == null && attempts >= 3) {
                // try fuzzy search with tolerance
                ImageSearchFuzzy fuzzy = new ImageSearchFuzzy(screenCapture, puzzleCorner);
                puzzleCoords = fuzzy.search(25, 0.08); // allow 8% mismatches at tolerance 25
                if(puzzleCoords != null) {
                    status.log("Puzzle corner found using fuzzy match (tolerance mode)");
                }
            }

            if(puzzleCoords != null)
            {
                foundPuzzle = true;
            }
            else
            {
                attempts++;
                if(attempts == 3) {
                    status.log("Exact match failed after 3 attempts; trying fuzzy image matching...");
                }
                if(attempts % 10 == 0) {
                    status.log("Still searching for bilge puzzle (" + attempts + " attempts, " + (System.currentTimeMillis()-firstAttemptTime)/1000 + "s elapsed)");
                }
                try { Thread.sleep(1000); } catch (InterruptedException ignored) {}
                if(!isRunning) { return; }
            }
        }
        status.log("Bilge puzzle found at (" + puzzleCoords.x + ", " + puzzleCoords.y + ") after " + attempts + " attempts");

        overlayFrame = new OverlayFrame(puzzleCoords.x, puzzleCoords.y, exWinMan);
        overlayFrame.setLocation(statusFrame.getX(), statusFrame.getY() + statusFrame.getHeight());
        overlayFrame.setVisible(overlay);

        int adjustedX = exWinMan.getWindowBounds().x + puzzleCoords.x;
        int adjustedY = exWinMan.getWindowBounds().y + puzzleCoords.y;
        overlayFrame.setImage(robot.createScreenCapture(new Rectangle(adjustedX, adjustedY, 285, 555)));

        puzzlePosition = puzzleCoords;

        status.log("Starting tick thread");
        status.setStatus("Running");

        tickThread = new TickThread(this);
        tickThread.start();

        if(auto)
        {
            mouseMoveThread = new MouseMoveThread();
            mouseMoveThread.start();
        }
    }

    /**
     * Searches for the pieces and the corresponding solution, then schedules the mouse move
     */
    public void tick()
    {
        if(!operable)
        {
            throw new RuntimeException("tick() was called, but the bot is inoperable");
        }

        int adjustedX = exWinMan.getWindowBounds().x + puzzlePosition.x;
        int adjustedY = exWinMan.getWindowBounds().y + puzzlePosition.y;
        Rectangle boardRect = new Rectangle(adjustedX, adjustedY, 285, 555);

        // After every swap and clear, always re-evaluate the board and add debug output
        while (true) {
            // If we recently swapped, give the animation time, then wait for visual stability.
            if (System.currentTimeMillis() - lastSwapTime < POST_SWAP_COOLDOWN_MS) {
                try { Thread.sleep(200); } catch (InterruptedException ignored) {}
                PieceSearch.waitUntilStable(() -> robot.createScreenCapture(boardRect), 4, 5000, 120);
                try { Thread.sleep(150); } catch (InterruptedException ignored) {}
            }

            BufferedImage puzzleCapture = robot.createScreenCapture(boardRect);

            ImageSearch imageSearch = new ImageSearch(puzzleCapture, selectionCorner);
            Point selectionPos = imageSearch.search();
            if(selectionPos == null)
            {
                imageSearch = new ImageSearch(puzzleCapture, selectionCornerWater);
                selectionPos = imageSearch.search();
            }

            PieceSearch pieceSearch = new PieceSearch(puzzleCapture);
            Piece[][] pieces = pieceSearch.searchPieces();

            overlayFrame.setPuzzlePieces(pieces);
            overlayFrame.setSelectorPosition(selectionPos);
            overlayFrame.setImage(puzzleCapture);

            // Only block if cells are truly unread (null). NullPiece is allowed.
            if(isAnyUnknown(pieces))
            {
                status.setStatus("Waiting for board to clear");
                return;
            }

            // ==== Pending resolution gate: don't act again until the recognized grid changes ====
            int currentPiecesSig = piecesSignature(pieces);
            if (awaitingResolution) {
                // If nothing changed yet and we're still within a reasonable time window, hold
                if (currentPiecesSig == lastPiecesSig && (System.currentTimeMillis() - awaitStartMs) < AWAIT_MAX_MS) {
                    // keep waiting for animation/resolution
                    return;
                }
                // Either changed (good) or timed out (fail safe): clear waiting state
                awaitingResolution = false;
            }

            // Automode swapping
            if(autoMode && System.currentTimeMillis() - lastSwapTime > 450 && !mouseMoveThread.hasMove())
            {
                if (swapQueue == null || swapQueue.isEmpty()) //Find a move
                {
                    overlayFrame.setSolution(null);
                    System.out.println("Searching for new swaps...");
                    status.setStatus("Searching for new swaps");

                    // Debug: print current board signature before searching for new swaps
                    System.out.println("[DEBUG] Board signature before search: " + piecesSignature(pieces));
                    SolutionSearch solutionSearch = new SolutionSearch(pieces, 0, 0, 72);
                    swapQueue = solutionSearch.searchDepthThreads(numThreads, depth);

                    if (swapQueue == null || swapQueue.isEmpty()) {
                        System.out.println("No swaps found (empty queue). Rescanning next tick.");
                        // Debug output: print the current board state
                        System.out.println("[DEBUG] No combos/swaps found. Current board:");
                        SolutionSearch.printBoard(pieces);
                        return;
                    }

                    // Log swaps safely
                    StringBuilder sb = new StringBuilder();
                    for (Swap swap : swapQueue)
                    {
                        sb.append("=> ").append(swap).append(' ');
                    }
                    System.out.println(sb.toString());

                    // Re-capture and re-classify in case the board changed while searching
                    pieceSearch = new PieceSearch(robot.createScreenCapture(boardRect));
                    pieces = pieceSearch.searchPieces();
                    currentPiecesSig = piecesSignature(pieces);
                }

                if(!swapQueue.isEmpty() && swapQueue.get(0).getXPos() == -1)
                {
                    swapQueue.remove(0);
                }
                else if(!isAnyUnknown(pieces) && !swapQueue.isEmpty())
                {
                    // Anti-repeat & anti-oscillation: don't hit same cell again if the logic-level grid didn't change, or if we're oscillating
                    Swap candidate = swapQueue.get(0);
                    Point candidateCell = new Point(candidate.getXPos(), candidate.getYPos());

                    boolean isRepeat = lastSwapCell != null && candidateCell.equals(lastSwapCell) && currentPiecesSig == lastPiecesSig;

                    // Oscillation detection: check if this swap/cell and board sig occurred recently
                    boolean isOscillation = false;
                    for (int i = 0; i < sigHistory.size(); i++) {
                        if (sigHistory.get(i) == currentPiecesSig && swapHistory.get(i).equals(candidateCell)) {
                            isOscillation = true;
                            break;
                        }
                    }
                    if (isRepeat || isOscillation) {
                        System.out.println("[DEBUG] Oscillation or repeat detected, penalizing and forcing replan.");
                        // Penalize this swap for this board state
                        com.knox.bilgebot.SolutionSearch.addRepeatPenalty(currentPiecesSig, candidateCell);
                        swapQueue.clear(); // force replan next tick
                        return;
                    }

                    Swap swap = swapQueue.remove(0);
                    System.out.println("Executing swap: " + swap);
                    status.setStatus("Performing swap: " + swap.toString());
                    // Debug: print board signature after swap is executed (before awaiting resolution)
                    System.out.println("[DEBUG] Board signature after swap: " + piecesSignature(pieces));

                    mouseMoveThread.setDestination(
                            (int) (adjustedX + 7 + swap.getXPos() * PIECE_LENGTH + PIECE_LENGTH * Math.random() + PIECE_LENGTH / 2),
                            (int) (adjustedY + 7 + swap.getYPos() * PIECE_LENGTH + PIECE_LENGTH * Math.random())
                    );

                    lastSwapTime = System.currentTimeMillis();
                    lastSwapCell = new Point(swap.getXPos(), swap.getYPos());
                    lastPiecesSig = currentPiecesSig;

                    // Update oscillation history
                    swapHistory.add(new Point(lastSwapCell));
                    sigHistory.add(lastPiecesSig);
                    if (swapHistory.size() > HISTORY_SIZE) {
                        swapHistory.remove(0);
                        sigHistory.remove(0);
                    }

                    // Enter awaiting state until the recognized grid changes
                    awaitingResolution = true;
                    awaitStartMs = System.currentTimeMillis();

                    // Draw overlay and force replanning next tick (so we don't follow a stale queue)
                    overlayFrame.setSolution(new Point(swap.getXPos(), swap.getYPos()));
                    swapQueue.clear();

                    // After swap, re-evaluate the board for more combos
                    // Loop will continue and re-capture the board
                    continue;
                }
            }
            // If we reach here, no more swaps are available
            break;
        }
        // If not in autoMode or no more swaps, exit
    // End of tick()
    // End of tick()
    }

    /**
     * Only block when a cell is truly unread (null).
     * Do NOT block on NullPiece; those are legitimate sentinel cells.
     */
    private static boolean isAnyUnknown(Piece[][] board)
    {
        if (!SKIP_IF_UNKNOWN_PIECE) return false;
        for (int i = 0; i < board.length; i++)
        {
            for (int j = 0; j < board[0].length; j++)
            {
                if (board[i][j] == null) return true;
            }
        }
        return false;
    }

    /**
     * Deterministic signature of the recognized board. Uses class identity of pieces,
     * which is stable across frames and ignores animation/overlay noise.
     */
    private static int piecesSignature(Piece[][] grid) {
        int h = 146959810; // offset (FNV-ish)
        for (int y = 0; y < grid.length; y++) {
            for (int x = 0; x < grid[0].length; x++) {
                Piece p = grid[y][x];
                int code = (p == null) ? 0 : p.getClass().getName().hashCode();
                h ^= code;
                h *= 16777619;
            }
        }
        return h;
    }

    /**
     * Gets whether the bot is actively running or not
     * @return whether bot is running or not
     */
    public boolean isRunning()
    {
        return isRunning;
    }

    /**
     * Status getter - for logging messages
     * @return the bot's Status
     */
    public Status getStatus()
    {
        return status;
    }

    /**
     * When a required resource is missing, list local rsc/ directory to aid debugging.
     */
    private void listLocalRscDirectory() {
        try {
            File rscDir = new File("rsc");
            if(!rscDir.exists()) {
                status.log("rsc directory not found in working directory: " + new File(".").getAbsolutePath(), Status.Severity.INFO);
                return;
            }
            File[] files = rscDir.listFiles();
            if(files == null || files.length == 0) {
                status.log("rsc directory is empty: " + rscDir.getAbsolutePath(), Status.Severity.INFO);
                return;
            }
            StringBuilder sb = new StringBuilder("rsc contains: ");
            for(File f : files) { sb.append(f.getName()).append(' '); }
            status.log(sb.toString(), Status.Severity.INFO);
        } catch (Exception ignored) { }
    }
}
