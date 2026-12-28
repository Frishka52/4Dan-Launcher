package com.fourdan.launcher;

import javax.swing.JComponent;
import javax.swing.JFrame;
import java.awt.Color;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.Frame;
import java.awt.Graphics;
import java.awt.GraphicsConfiguration;
import java.awt.GraphicsDevice;
import java.awt.Insets;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.Toolkit;
import java.awt.event.ComponentAdapter;
import java.awt.event.ComponentEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.geom.RoundRectangle2D;

final class Chrome extends JComponent {
    private static final int EDGE = 6;
    private static final int DRAG_HEIGHT = 108;

    private final JFrame frame;
    private int dim;
    private final Anim shade = new Anim(Anim.SHORT, 0, v -> repaint());
    private final Anim dissolve = new Anim(Anim.PAGE, 0, v -> repaint());
    private java.awt.image.BufferedImage previous;
    private int edges; // bit mask: 1 left, 2 right, 4 top, 8 bottom
    private Point pressed;
    private Rectangle start;

    Chrome(JFrame frame) {
        this.frame = frame;
        MouseAdapter resize = new MouseAdapter() {
            @Override public void mouseMoved(MouseEvent e) { setCursor(Cursor.getPredefinedCursor(cursorFor(edgesAt(e.getX(), e.getY())))); }
            @Override public void mousePressed(MouseEvent e) {
                edges = edgesAt(e.getX(), e.getY());
                pressed = e.getLocationOnScreen();
                start = frame.getBounds();
            }
            @Override public void mouseDragged(MouseEvent e) { resizeTo(e.getLocationOnScreen()); }
            @Override public void mouseReleased(MouseEvent e) { edges = 0; }
        };
        addMouseListener(resize);
        addMouseMotionListener(resize);
        frame.addComponentListener(new ComponentAdapter() {
            @Override public void componentResized(ComponentEvent e) { applyShape(); }
        });
        frame.addWindowStateListener(e -> applyShape());
    }

    void installDrag(JComponent surface) {
        MouseAdapter drag = new MouseAdapter() {
            private Point offset;
            @Override public void mousePressed(MouseEvent e) {
                offset = e.getY() <= DRAG_HEIGHT && e.getButton() == MouseEvent.BUTTON1 ? e.getPoint() : null;
            }
            @Override public void mouseDragged(MouseEvent e) {
                if (offset == null || maximized()) return;
                Point screen = e.getLocationOnScreen();
                frame.setLocation(screen.x - offset.x, screen.y - offset.y);
            }
            @Override public void mouseClicked(MouseEvent e) {
                if (e.getClickCount() == 2 && e.getY() <= DRAG_HEIGHT && e.getButton() == MouseEvent.BUTTON1) toggleMaximize();
            }
        };
        surface.addMouseListener(drag);
        surface.addMouseMotionListener(drag);
    }

    void dim(boolean on) {
        dim = Math.max(0, dim + (on ? 1 : -1));
        shade.to(dim > 0 ? 1 : 0);
        setCursor(Cursor.getDefaultCursor());
        repaint();
    }

    private boolean maximized() { return (frame.getExtendedState() & Frame.MAXIMIZED_BOTH) == Frame.MAXIMIZED_BOTH; }

    private void toggleMaximize() {
        if (maximized()) {
            frame.setExtendedState(Frame.NORMAL);
            return;
        }
        // Undecorated windows would otherwise cover the taskbar.
        GraphicsConfiguration config = frame.getGraphicsConfiguration();
        Rectangle screen = config.getBounds();
        Insets insets = Toolkit.getDefaultToolkit().getScreenInsets(config);
        frame.setMaximizedBounds(new Rectangle(insets.left, insets.top,
                screen.width - insets.left - insets.right, screen.height - insets.top - insets.bottom));
        frame.setExtendedState(Frame.MAXIMIZED_BOTH);
    }

    private void applyShape() {
        GraphicsDevice device = frame.getGraphicsConfiguration().getDevice();
        if (!device.isWindowTranslucencySupported(GraphicsDevice.WindowTranslucency.PERPIXEL_TRANSPARENT)) return;
        frame.setShape(maximized() ? null : new RoundRectangle2D.Double(0, 0, frame.getWidth(), frame.getHeight(), 22, 22));
    }

    private int edgesAt(int x, int y) {
        if (maximized()) return 0;
        int mask = 0;
        if (x < EDGE) mask |= 1;
        if (x >= getWidth() - EDGE) mask |= 2;
        if (y < EDGE) mask |= 4;
        if (y >= getHeight() - EDGE) mask |= 8;
        return mask;
    }

    private static int cursorFor(int mask) {
        return switch (mask) {
            case 1 -> Cursor.W_RESIZE_CURSOR;
            case 2 -> Cursor.E_RESIZE_CURSOR;
            case 4 -> Cursor.N_RESIZE_CURSOR;
            case 8 -> Cursor.S_RESIZE_CURSOR;
            case 5 -> Cursor.NW_RESIZE_CURSOR;
            case 6 -> Cursor.NE_RESIZE_CURSOR;
            case 9 -> Cursor.SW_RESIZE_CURSOR;
            case 10 -> Cursor.SE_RESIZE_CURSOR;
            default -> Cursor.DEFAULT_CURSOR;
        };
    }

    private void resizeTo(Point now) {
        if (edges == 0 || start == null) return;
        Dimension min = frame.getMinimumSize();
        int dx = now.x - pressed.x, dy = now.y - pressed.y;
        Rectangle r = new Rectangle(start);
        if ((edges & 1) != 0) { r.width = Math.max(min.width, start.width - dx); r.x = start.x + start.width - r.width; }
        if ((edges & 2) != 0) r.width = Math.max(min.width, start.width + dx);
        if ((edges & 4) != 0) { r.height = Math.max(min.height, start.height - dy); r.y = start.y + start.height - r.height; }
        if ((edges & 8) != 0) r.height = Math.max(min.height, start.height + dy);
        frame.setBounds(r);
        frame.validate();
    }

    void fadeFrom(java.awt.image.BufferedImage old) {
        previous = old;
        dissolve.set(1);
        dissolve.to(0);
    }

    @Override public boolean contains(int x, int y) {
        if (dim > 0) return true;
        return edges != 0 || edgesAt(x, y) != 0;
    }

    @Override protected void paintComponent(Graphics g) {
        if (previous != null && dissolve.get() > 0) {
            java.awt.Graphics2D g2 = (java.awt.Graphics2D) g.create();
            g2.setComposite(java.awt.AlphaComposite.getInstance(java.awt.AlphaComposite.SRC_OVER, (float) dissolve.get()));
            g2.drawImage(previous, 0, 0, getWidth(), getHeight(), null);
            g2.dispose();
        } else {
            previous = null;
        }
        if (shade.get() <= 0) return;
        g.setColor(new Color(6, 7, 10, (int) Math.round(150 * shade.get())));
        g.fillRect(0, 0, getWidth(), getHeight());
    }
}
