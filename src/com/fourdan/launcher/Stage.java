package com.fourdan.launcher;

import javax.swing.JComponent;
import javax.swing.JPanel;
import java.awt.AlphaComposite;
import java.awt.BorderLayout;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.geom.AffineTransform;
import java.awt.image.BufferedImage;

final class Stage extends JPanel {
    private static final int RISE = 12;

    private final Anim anim = new Anim(Anim.PAGE, 1, v -> frame(v));
    private BufferedImage previous;

    Stage() {
        super(new BorderLayout());
        setOpaque(false);
    }

    static BufferedImage snapshot(JComponent source) {
        if (!source.isShowing() || source.getWidth() <= 0 || source.getHeight() <= 0) return null;
        var configuration = source.getGraphicsConfiguration();
        AffineTransform device = configuration == null ? new AffineTransform() : configuration.getDefaultTransform();
        int width = Math.max(1, (int) Math.ceil(source.getWidth() * device.getScaleX()));
        int height = Math.max(1, (int) Math.ceil(source.getHeight() * device.getScaleY()));
        if ((long) width * height > 40_000_000L) return null;
        BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = image.createGraphics();
        try {
            g.scale(device.getScaleX(), device.getScaleY());
            source.print(g);
        } finally {
            g.dispose();
        }
        return image;
    }

    void play(BufferedImage old) {
        previous = old;
        anim.set(0);
        anim.to(1);
    }

    private void frame(double value) {
        if (value >= 1) previous = null;
        repaint();
    }

    @Override protected boolean isPaintingOrigin() { return anim.running(); }

    @Override protected void paintChildren(Graphics g) {
        double t = anim.get();
        if (t >= 1) {
            super.paintChildren(g);
            return;
        }

        float out = (float) Math.max(0, 1 - t / 0.55);
        float in = (float) Math.max(0, (t - 0.25) / 0.75);
        if (previous != null && out > 0) {
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setComposite(AlphaComposite.getInstance(AlphaComposite.SRC_OVER, out));
            g2.drawImage(previous, 0, 0, getWidth(), getHeight(), null);
            g2.dispose();
        }
        if (in > 0) {
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setComposite(AlphaComposite.getInstance(AlphaComposite.SRC_OVER, Math.min(1f, in)));
            g2.translate(0, (int) Math.round((1 - t) * RISE));
            super.paintChildren(g2);
            g2.dispose();
        }
    }
}
