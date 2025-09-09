package com.knox.bilgebot.util;

import javax.swing.*;
import java.awt.*;
import java.awt.datatransfer.StringSelection;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.image.BufferedImage;
import java.util.Arrays;

public class ColorSampler extends JWindow {
    private final BufferedImage screen;
    private Point start, end;
    private Rectangle selection;
    private static final int CENTER_PATCH = 3; // 3x3 center sample

    public ColorSampler() throws AWTException {
        // Capture full screen
        Robot robot = new Robot(GraphicsEnvironment.getLocalGraphicsEnvironment()
                .getDefaultScreenDevice());
        Rectangle bounds = new Rectangle(Toolkit.getDefaultToolkit().getScreenSize());
        screen = robot.createScreenCapture(bounds);

        setAlwaysOnTop(true);
        setBounds(bounds);
        setBackground(new Color(0, 0, 0, 40)); // slight dim overlay

        MouseAdapter ma = new MouseAdapter() {
            @Override public void mousePressed(MouseEvent e) {
                start = e.getPoint();
                end = start;
                selection = new Rectangle(start);
                repaint();
            }
            @Override public void mouseDragged(MouseEvent e) {
                end = e.getPoint();
                selection = rectFromPoints(start, end);
                repaint();
            }
            @Override public void mouseReleased(MouseEvent e) {
                end = e.getPoint();
                selection = rectFromPoints(start, end);
                if (selection.width > 0 && selection.height > 0) {
                    analyze(selection);
                }
                // keep the window up so you can take multiple samples; press ESC to exit
            }
        };
        addMouseListener(ma);
        addMouseMotionListener(ma);

        // ESC to close
        getRootPane().registerKeyboardAction(
                ev -> System.exit(0),
                KeyStroke.getKeyStroke("ESCAPE"),
                JComponent.WHEN_IN_FOCUSED_WINDOW
        );
    }

    private static Rectangle rectFromPoints(Point a, Point b) {
        int x = Math.min(a.x, b.x);
        int y = Math.min(a.y, b.y);
        int w = Math.abs(a.x - b.x);
        int h = Math.abs(a.y - b.y);
        return new Rectangle(x, y, w, h);
    }

    @Override
    public void paint(Graphics g) {
        // darken screen and draw selection
        Graphics2D g2 = (Graphics2D) g.create();
        g2.drawImage(screen, 0, 0, null);

        // translucent overlay
        g2.setColor(new Color(0, 0, 0, 80));
        g2.fillRect(0, 0, getWidth(), getHeight());

        if (selection != null) {
            // show the selected area
            BufferedImage sub = screen.getSubimage(selection.x, selection.y, selection.width, selection.height);
            g2.drawImage(sub, selection.x, selection.y, null);

            g2.setStroke(new BasicStroke(2f));
            g2.setColor(Color.WHITE);
            g2.drawRect(selection.x, selection.y, selection.width, selection.height);

            // center point
            int cx = selection.x + selection.width / 2;
            int cy = selection.y + selection.height / 2;
            int r = 3;
            g2.setColor(Color.RED);
            g2.drawOval(cx - r, cy - r, r * 2, r * 2);
        }
        g2.dispose();
    }

    private void analyze(Rectangle r) {
        // Clamp to screen bounds
        Rectangle bounds = new Rectangle(0, 0, screen.getWidth(), screen.getHeight());
        Rectangle region = r.intersection(bounds);
        if (region.isEmpty()) {
            System.out.println("Selection out of bounds.");
            return;
        }

        int w = region.width, h = region.height;
        long sumR = 0, sumG = 0, sumB = 0;
        int[] rs = new int[w * h];
        int[] gs = new int[w * h];
        int[] bs = new int[w * h];
        int idx = 0;

        for (int y = region.y; y < region.y + h; y++) {
            for (int x = region.x; x < region.x + w; x++) {
                int rgb = screen.getRGB(x, y);
                int rC = (rgb >> 16) & 0xFF;
                int gC = (rgb >> 8) & 0xFF;
                int bC = rgb & 0xFF;
                sumR += rC; sumG += gC; sumB += bC;
                rs[idx] = rC; gs[idx] = gC; bs[idx] = bC;
                idx++;
            }
        }

        int count = w * h;
        int avgR = (int) Math.round(sumR / (double) count);
        int avgG = (int) Math.round(sumG / (double) count);
        int avgB = (int) Math.round(sumB / (double) count);

        // medians
        Arrays.sort(rs); Arrays.sort(gs); Arrays.sort(bs);
        int medR = rs[count / 2];
        int medG = gs[count / 2];
        int medB = bs[count / 2];

        // 3x3 center patch average (helps ignore edge/lighting)
        Point c = new Point(region.x + region.width / 2, region.y + region.height / 2);
        Rectangle patch = new Rectangle(c.x - CENTER_PATCH/2, c.y - CENTER_PATCH/2, CENTER_PATCH, CENTER_PATCH)
                .intersection(bounds);
        int pCount = Math.max(1, patch.width * patch.height);
        long psR = 0, psG = 0, psB = 0;
        for (int y = patch.y; y < patch.y + patch.height; y++) {
            for (int x = patch.x; x < patch.x + patch.width; x++) {
                int rgb = screen.getRGB(x, y);
                psR += (rgb >> 16) & 0xFF;
                psG += (rgb >> 8) & 0xFF;
                psB += rgb & 0xFF;
            }
        }
        int cR = (int) Math.round(psR / (double) pCount);
        int cG = (int) Math.round(psG / (double) pCount);
        int cB = (int) Math.round(psB / (double) pCount);

        // Console output
        System.out.println("=== ColorSampler Result ===");
        System.out.printf("Area  : %dx%d at (%d,%d)%n", region.width, region.height, region.x, region.y);
        System.out.printf("AVG   : R=%d G=%d B=%d   -> new Color(%d,%d,%d)%n", avgR, avgG, avgB, avgR, avgG, avgB);
        System.out.printf("MEDIAN: R=%d G=%d B=%d   -> new Color(%d,%d,%d)%n", medR, medG, medB, medR, medG, medB);
        System.out.printf("CENTER(%dx%d) AVG: R=%d G=%d B=%d -> new Color(%d,%d,%d)%n",
                CENTER_PATCH, CENTER_PATCH, cR, cG, cB, cR, cG, cB);

        // Copy the center patch (usually the best reference) to clipboard
        String clip = String.format("new Color(%d,%d,%d)", cR, cG, cB);
        Toolkit.getDefaultToolkit().getSystemClipboard().setContents(new StringSelection(clip), null);
        System.out.println("Copied to clipboard: " + clip);
        System.out.println("Press ESC to exit, or drag another region to sample again.");
    }

    public static void main(String[] args) throws Exception {
        // High-DPI tip (Windows): Java 9+ generally respects scaling. If values look off,
        // disable display scaling for Java or run with -Dsun.java2d.uiScale=1
        EventQueue.invokeAndWait(() -> {
            try {
                ColorSampler cs = new ColorSampler();
                cs.setVisible(true);
            } catch (AWTException e) {
                e.printStackTrace();
            }
        });
    }
}
