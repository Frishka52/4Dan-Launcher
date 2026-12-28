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
import java.awt.GraphicsDevice;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.Window;
import java.awt.geom.AffineTransform;
import java.awt.image.BufferedImage;

final class ComboList extends BasicComboPopup {
    private static final int SLIDE_IN = 6;
    private static final int SLIDE_OUT = 4;

    private final Anim shown = new Anim(Anim.SHORT, 1, v -> frame());
    private Window own;
    private Point home;

    ComboList(JComboBox<Object> box) {
        super(box);
        setOpaque(false);
        setBorder(BorderFactory.createLineBorder(Theme.raised()));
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
        Window window = SwingUtilities.getWindowAncestor(this);
        if (window != null && window != SwingUtilities.getWindowAncestor(comboBox)) {
            if (!window.getGraphicsConfiguration().getDevice()
                    .isWindowTranslucencySupported(GraphicsDevice.WindowTranslucency.TRANSLUCENT)) {
                shown.set(1);
                return;
            }
            own = window;
            home = window.getLocation();
            frame();
        } else if (getParent() instanceof JComponent holder) {
            holder.setOpaque(false);
        }
        shown.to(1);
    }

    private void frame() {
        if (own == null) {
            repaint();
            return;
        }
        double v = shown.get();
        own.setOpacity((float) v);
        own.setLocation(home.x, home.y - (int) Math.round((1 - v) * SLIDE_IN));
    }

    private void leaveGhost() {
        double alpha = shown.get();
        if (own != null) {
            own.setOpacity(1f);
            own = null;
        }
        shown.set(1);
        JRootPane root = SwingUtilities.getRootPane(comboBox);
        if (root == null || !isShowing() || getWidth() <= 0 || getHeight() <= 0) return;
        JLayeredPane layers = root.getLayeredPane();
        Point at = getLocationOnScreen();
        SwingUtilities.convertPointFromScreen(at, layers);
        Rectangle bounds = new Rectangle(at, getSize());
        if (!new Rectangle(layers.getSize()).contains(bounds)) return;

        AffineTransform device = getGraphicsConfiguration().getDefaultTransform();
        BufferedImage picture = new BufferedImage((int) Math.ceil(getWidth() * device.getScaleX()),
                (int) Math.ceil(getHeight() * device.getScaleY()), BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = picture.createGraphics();
        g.scale(device.getScaleX(), device.getScaleY());
        printAll(g);
        g.dispose();
        fadeAway(layers, picture, bounds, alpha);
    }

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

    @Override protected boolean isPaintingOrigin() { return shown != null && own == null && shown.running(); }

    @Override public void paint(Graphics graphics) {
        double v = shown == null || own != null ? 1 : shown.get();
        if (v >= 1) {
            super.paint(graphics);
            return;
        }
        Graphics2D g = (Graphics2D) graphics.create();
        g.setComposite(AlphaComposite.SrcOver.derive((float) v));
        g.translate(0, -(int) Math.round((1 - v) * SLIDE_IN));
        super.paint(g);
        g.dispose();
    }
}
