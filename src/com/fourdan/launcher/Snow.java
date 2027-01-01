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

final class Snow {
    private static final int COUNT = 90;
    private static final double FADE = 1.2;   
    private final Random random = new Random();
    private final double[] x = new double[COUNT];     
    private final double[] y = new double[COUNT];       
    private final double[] size = new double[COUNT];   
    private final double[] phase = new double[COUNT];  
    private final JFrame frame;
    private final JComponent surface;
    private final Timer timer = new Timer(40, e -> step());
    private long last;
    private double time;
    private boolean wanted;
    private double shown;       
    private boolean held;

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
        wanted = on;
        if (on && !timer.isRunning()) {
            last = System.nanoTime();
            timer.start();
        }
    }

    void hold(boolean value) { held = value; }

    private void step() {
        long now = System.nanoTime();
        double seconds = Math.min(0.1, (now - last) / 1e9); 
        last = now;
        if (held) return;
        if ((frame.getExtendedState() & JFrame.ICONIFIED) != 0 || !surface.isShowing()
                || KeyboardFocusManager.getCurrentKeyboardFocusManager().getActiveWindow() == null) return;
        time += seconds;
        shown = wanted ? Math.min(1, shown + seconds / FADE) : Math.max(0, shown - seconds / FADE);
        if (!wanted && shown == 0) timer.stop();
        int height = Math.max(1, surface.getHeight());
        for (int i = 0; i < COUNT; i++) {
            y[i] += (12 + size[i] * 6) * seconds / height;  
            if (y[i] > 1.02) {
                y[i] = -0.02;
                x[i] = random.nextDouble();
            }
        }
        surface.repaint();
    }

    void paint(Graphics graphics) {
        if (shown <= 0) return;
        Graphics2D g = (Graphics2D) graphics.create();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
        int w = surface.getWidth(), h = surface.getHeight();
        for (int i = 0; i < COUNT; i++) {
            double eased = shown * shown * (3 - 2 * shown);
            int alpha = (int) Math.round(Math.min(200, 55 + size[i] * 26) * eased);
            g.setColor(Theme.light() ? new Color(112, 142, 186, alpha) : new Color(255, 255, 255, alpha));
            double sway = Math.sin(time * 0.7 + phase[i]) * 12;
            g.fill(new Ellipse2D.Double(x[i] * w + sway, y[i] * h, size[i], size[i]));
        }
        g.dispose();
    }
}
