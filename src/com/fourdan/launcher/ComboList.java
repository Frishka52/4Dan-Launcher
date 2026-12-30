package com.fourdan.launcher;

import javax.swing.BorderFactory;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JLayeredPane;
import javax.swing.JRootPane;
import javax.swing.JScrollPane;
import javax.swing.SwingUtilities;
import javax.swing.plaf.basic.BasicComboPopup;
import java.awt.AlphaComposite;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.geom.AffineTransform;
import java.awt.image.BufferedImage;

/**
 * The list under a drop-down field. It fades and slides like the Configure menu, on the way in and on the way out.
 * Swing still opens, closes and handles keys and selection; only the picture is animated.
 */
final class ComboList extends BasicComboPopup {
    private static final int SLIDE_IN = 6;
    private static final int SLIDE_OUT = 4;

    private final Anim shown = new Anim(Anim.SHORT, 1, v -> repaint());
    private BufferedImage under;  // what is behind the list, kept while it fades in
    private BufferedImage face;   // the finished list, faded as one piece
    private boolean hidden;       // true while that picture is being taken

    ComboList(JComboBox<Object> box) {
        super(box);
        setOpaque(true);
        setBorder(BorderFactory.createLineBorder(Theme.raised()));
        setBackground(Theme.solid());
        // No part of the list keeps a light system colour, which showed as white edges.
        scroller.setBackground(Theme.solid());
        scroller.setOpaque(true);
        scroller.getViewport().setBackground(Theme.solid());
        list.setBackground(Theme.solid());
    }

    /**
     * Keeps the list inside the launcher window: below the field, else above it, else shortened.
     * A list that sticks out gets a system window of its own, which flashes before it can be faded.
     */
    @Override protected Rectangle computePopupBounds(int px, int py, int pw, int ph) {
        Rectangle bounds = super.computePopupBounds(px, py, pw, ph);
        JRootPane root = SwingUtilities.getRootPane(comboBox);
        if (root == null) return bounds;
        int top = SwingUtilities.convertPoint(comboBox, 0, 0, root.getLayeredPane()).y;
        int below = root.getLayeredPane().getHeight() - top - comboBox.getHeight() - 2;
        int above = top - 2;
        int height = ph <= below || ph <= above ? ph : Math.max(below, above);
        boolean down = height <= below;
        return new Rectangle(bounds.x, down ? py : -height - 2, bounds.width, height);
    }

    @Override protected JScrollPane createScroller() {
        JScrollPane scroller = super.createScroller();
        scroller.setBorder(BorderFactory.createEmptyBorder());
        Widgets.styleBar(scroller.getVerticalScrollBar());
        return scroller;
    }

    @Override public void setVisible(boolean on) {
        if (on == isVisible()) {
            super.setVisible(on);
        } else if (on) {
            shown.set(0);
            super.setVisible(true);
            appear();
        } else {
            // The real list closes at once, so clicks and keys behave as before. A picture of it fades away.
            leaveGhost();
            super.setVisible(false);
        }
    }

    private void appear() {
        JRootPane root = SwingUtilities.getRootPane(comboBox);
        // A list in its own system window is shown as it is.
        if (root == null || SwingUtilities.getRootPane(this) != root || !isShowing() || getWidth() <= 0) {
            shown.set(1);
            return;
        }
        if (getParent() instanceof JComponent holder) holder.setOpaque(false);
        JLayeredPane layers = root.getLayeredPane();
        Point at = getLocationOnScreen();
        SwingUtilities.convertPointFromScreen(at, layers);
        hidden = true;
        under = picture(layers, at.x, at.y, getWidth(), getHeight());
        hidden = false;
        // Fading each shape separately would let the light default backgrounds show through.
        face = picture(this, 0, 0, getWidth(), getHeight());
        shown.to(1, this::settle);
    }

    private void settle() {
        under = null;
        face = null;
        repaint();
    }

    private static BufferedImage picture(JComponent source, int x, int y, int width, int height) {
        AffineTransform device = source.getGraphicsConfiguration().getDefaultTransform();
        BufferedImage image = new BufferedImage((int) Math.ceil(width * device.getScaleX()),
                (int) Math.ceil(height * device.getScaleY()), BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = image.createGraphics();
        g.scale(device.getScaleX(), device.getScaleY());
        g.translate(-x, -y);
        g.clipRect(x, y, width, height);
        source.printAll(g);
        g.dispose();
        return image;
    }

    private void leaveGhost() {
        double alpha = shown.get();
        shown.set(1);
        settle();
        JRootPane root = SwingUtilities.getRootPane(comboBox);
        if (root == null || !isShowing() || getWidth() <= 0 || getHeight() <= 0) return;
        JLayeredPane layers = root.getLayeredPane();
        Point at = getLocationOnScreen();
        SwingUtilities.convertPointFromScreen(at, layers);
        Rectangle bounds = new Rectangle(at, getSize());
        if (!new Rectangle(layers.getSize()).contains(bounds)) return;

        BufferedImage picture = picture(this, 0, 0, getWidth(), getHeight());
        fadeAway(layers, picture, bounds, alpha);
    }

    /** Shows the closed list's picture on top of the window while it fades. It ignores the mouse. */
    private static void fadeAway(JLayeredPane layers, BufferedImage picture, Rectangle bounds, double alpha) {
        double[] value = {alpha};
        JComponent ghost = new JComponent() {
            @Override protected void paintComponent(Graphics graphics) {
                Graphics2D g = (Graphics2D) graphics.create();
                g.setComposite(AlphaComposite.SrcOver.derive((float) value[0]));
                g.drawImage(picture, 0, -(int) Math.round((1 - value[0]) * SLIDE_OUT), getWidth(), getHeight(), null);
                g.dispose();
            }
        };
        ghost.setBounds(bounds);
        layers.add(ghost, JLayeredPane.POPUP_LAYER);
        Anim fade = new Anim(Anim.SHORT, alpha, v -> {
            value[0] = v;
            ghost.repaint();
        });
        fade.to(0, () -> {
            layers.remove(ghost);
            layers.repaint(bounds.x, bounds.y, bounds.width, bounds.height);
        });
    }

    /** While fading in, a row repainting itself must go through this list's fade. */
    @Override protected boolean isPaintingOrigin() { return under != null; }

    @Override public void paint(Graphics graphics) {
        if (hidden) return;
        if (face == null) {
            super.paint(graphics);
            return;
        }
        double v = shown.get();
        Graphics2D g = (Graphics2D) graphics.create();
        g.drawImage(under, 0, 0, getWidth(), getHeight(), null);
        g.setComposite(AlphaComposite.SrcOver.derive((float) v));
        g.drawImage(face, 0, -(int) Math.round((1 - v) * SLIDE_IN), getWidth(), getHeight(), null);
        g.dispose();
    }
}
