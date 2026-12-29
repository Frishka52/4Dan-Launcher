package com.fourdan.launcher;

import javax.swing.JComponent;
import javax.swing.JFrame;
import javax.swing.Timer;
import java.awt.Color;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.KeyboardFocusManager;
import java.awt.RenderingHints;
import java.awt.geom.Ellipse2D;
import java.util.Random;

/** Slowly falling snowflakes drawn over the launcher. They never take mouse clicks. */
final class Snow {
    private static final int COUNT = 90;
    private final Random random = new Random();
    private final double[] x = new double[COUNT];       // fraction of the width
    private final double[] y = new double[COUNT];       // fraction of the height
    private final double[] size = new double[COUNT];    // diameter in pixels
    private final double[] phase = new double[COUNT];   // where each flake is in its sway
    private final JFrame frame;
    private final JComponent surface;
    private final Timer timer = new Timer(40, e -> step());
    private long last;
    private double time;

    Snow(JFrame frame, JComponent surface) {
        this.frame = frame;
        this.surface = surface;
        for (int i = 0; i < COUNT; i++) {
            x[i] = random.nextDouble();
            y[i] = random.nextDouble();
            size[i] = 1.8 + random.nextDouble() * random.nextDouble() * 4;
            phase[i] = random.nextDouble() * Math.PI * 2;
        }
    }

    void set(boolean on) {
        if (on == timer.isRunning()) return;
        if (on) {
            last = System.nanoTime();
            timer.start();
        } else {
            timer.stop();
        }
        surface.repaint();
    }

    private void step() {
        long now = System.nanoTime();
        double seconds = Math.min(0.1, (now - last) / 1e9);  // no jump after the computer sleeps
        last = now;
        // Rest while minimised or while the person is in another program, such as the game.
        if ((frame.getExtendedState() & JFrame.ICONIFIED) != 0 || !surface.isShowing()
                || KeyboardFocusManager.getCurrentKeyboardFocusManager().getActiveWindow() == null) return;
        time += seconds;
        int height = Math.max(1, surface.getHeight());
        for (int i = 0; i < COUNT; i++) {
            y[i] += (12 + size[i] * 6) * seconds / height;  // bigger flakes are nearer, so they fall faster
            if (y[i] > 1.02) {
                y[i] = -0.02;
                x[i] = random.nextDouble();
            }
        }
        surface.repaint();
    }

    void paint(Graphics graphics) {
        if (!timer.isRunning()) return;
        Graphics2D g = (Graphics2D) graphics.create();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
        int w = surface.getWidth(), h = surface.getHeight();
        for (int i = 0; i < COUNT; i++) {
            int alpha = (int) Math.min(200, 55 + size[i] * 26);
            // White would vanish on the light theme, so flakes are blue-grey there.
            g.setColor(Theme.light() ? new Color(112, 142, 186, alpha) : new Color(255, 255, 255, alpha));
            double sway = Math.sin(time * 0.7 + phase[i]) * 12;
            g.fill(new Ellipse2D.Double(x[i] * w + sway, y[i] * h, size[i], size[i]));
        }
        g.dispose();
    }
}
