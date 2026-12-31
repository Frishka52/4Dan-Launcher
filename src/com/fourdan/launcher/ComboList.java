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

final class ComboList extends BasicComboPopup {
    private static final int SLIDE_IN = 6;
    private static final int SLIDE_OUT = 4;

    private final Anim shown = new Anim(Anim.SHORT, 1, v -> repaint());
    private BufferedImage under; 
    private BufferedImage face;   
    private boolean hidden;     

    ComboList(JComboBox<Object> box) {
        super(box);
        setOpaque(true);
        setBorder(BorderFactory.createEmptyBorder());
        setBackground(Theme.solid());
        scroller.setBackground(Theme.solid());
        scroller.setOpaque(true);
        scroller.getViewport().setBackground(Theme.solid());
        list.setBackground(Theme.solid());
    }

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
            leaveGhost();
            super.setVisible(false);
        }
    }

    private void appear() {
        JRootPane root = SwingUtilities.getRootPane(comboBox);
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
        face = picture(this, 0, 0, getWidth(), getHeight());
        shown.to(1, this::settle);
    }

    private void settle() {
        under = null;
        face = null;
        if (getParent() instanceof JComponent holder) {
            holder.setBackground(Theme.solid());
            holder.setOpaque(true);
        }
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

    @Override protected boolean isPaintingOrigin() { return true; }

    @Override protected void paintChildren(Graphics graphics) {
        super.paintChildren(graphics);
        Graphics2D g = (Graphics2D) graphics.create();
        AffineTransform t = g.getTransform();
        int x = (int) Math.round(t.getTranslateX()), y = (int) Math.round(t.getTranslateY());
        int w = (int) Math.round(getWidth() * t.getScaleX()), h = (int) Math.round(getHeight() * t.getScaleY());
        g.setTransform(new AffineTransform());
        g.setColor(Theme.raised());
        g.drawRect(x, y, w - 1, h - 1);
        g.dispose();
    }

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
