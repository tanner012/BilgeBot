package com.knox.bilgebot;

import com.knox.bilgebot.gui.OverlayFrame;
import com.knox.bilgebot.gui.StatusFrame;
import com.knox.bilgebot.piece.Piece;

import javax.imageio.ImageIO;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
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
    private int depth;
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

        BufferedImage puzzleCapture = robot.createScreenCapture(new Rectangle(adjustedX, adjustedY, 285, 555));
        ImageSearch imageSearch = new ImageSearch(puzzleCapture, selectionCorner);
        Point selectionPos = imageSearch.search();
        if(selectionPos == null)
        {
            imageSearch = new ImageSearch(puzzleCapture, selectionCornerWater);
            selectionPos = imageSearch.search();
            if(selectionPos == null)
            {
                //do nothing- the selector isn't that important anyways
            }
        }

        PieceSearch pieceSearch = new PieceSearch(puzzleCapture);
        Piece[][] pieces = pieceSearch.searchPieces();
        //pieceSearch.retrieveColors();

        overlayFrame.setPuzzlePieces(pieces);
        overlayFrame.setSelectorPosition(selectionPos);
        overlayFrame.setImage(puzzleCapture);

        if(isAnyNull(pieces)) //Prevents the bot from making moves while the board isn't settled
        {
            status.setStatus("Waiting for board to clear");
            return;
        }

        /*if(!autoMode)
        {
            if(prevBoard == null)
            {
                prevBoard = new Piece[pieces.length][pieces[0].length];
                copy2dArray(pieces, prevBoard);
            }


        }*/

        //Automode swapping
        if(autoMode && System.currentTimeMillis() - lastSwapTime > 250 && ! mouseMoveThread.hasMove())
        {

            if (swapQueue.isEmpty()) //Finds a move if one is needed
            {
                overlayFrame.setSolution(null);
                System.out.println("Searching for new swaps...");
                status.setStatus("Searching for new swaps");
                SolutionSearch solutionSearch = new SolutionSearch(pieces, 0, 0, 72);
                swapQueue = solutionSearch.searchDepthThreads(numThreads, depth);
                String swapString = "";
                for (Swap swap : swapQueue)
                {
                    swapString += "=> ";
                    swapString += swap;
                    swapString += " ";
                }
                System.out.println(swapString);
                pieceSearch = new PieceSearch(robot.createScreenCapture(new Rectangle(adjustedX, adjustedY, 285, 555)));
                pieces = pieceSearch.searchPieces(); //Research since the board could have changed while processing
            }

            if(swapQueue.get(0).getXPos() == -1)
            {
                swapQueue.remove(0);
            }
            else if(!isAnyNull(pieces))
            {
                Swap swap = swapQueue.remove(0);
                System.out.println("Executing swap: " + swap);
                status.setStatus("Performing swap: " + swap.toString());
                mouseMoveThread.setDestination((int) (adjustedX + 7 + swap.getXPos() * PIECE_LENGTH + PIECE_LENGTH * Math.random() + PIECE_LENGTH / 2),
                        (int) (adjustedY + 7 + swap.getYPos() * PIECE_LENGTH + PIECE_LENGTH * Math.random()));

                lastSwapTime = System.currentTimeMillis();

                overlayFrame.setSolution(new Point(swap.getXPos(), swap.getYPos()));
            }
        }
    }


    /**
     * Tells if the board has an unknown piece
     * @param objects the board
     * @return is any of the board null (unknown)
     */
    private static boolean isAnyNull(Object[][] objects)
    {
        if(SKIP_IF_UNKNOWN_PIECE)
        {

            for (int i = 0; i < objects.length; i++)
            {
                for (int j = 0; j < objects[0].length; j++)
                {
                    if(objects[i][j] == null)
                    {
                        return true;
                    }
                }
            }
        }

        return false;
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
