package com.fourdan.launcher;

import javax.swing.JPanel;
import java.awt.Color;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;

final class Sidebar extends JPanel {
    static final int WIDTH = 88;

    private final Widgets.Button profile;
    private final Widgets.Button home;
    private final Widgets.Button builds;
    private final Widgets.Button settings;
    private final Widgets.Button console;
    private LauncherFrame.Page active = LauncherFrame.Page.HOME;

    private final Anim slot = new Anim(Anim.SHORT, 0, v -> repaint());
    private final Anim slotShown = new Anim(Anim.SHORT, 1, v -> repaint());
    private boolean placed;
    private final LauncherFrame frame;

    Sidebar(LauncherFrame frame) {
        this.frame = frame;
        setOpaque(false);
        setLayout(null);
        profile = nav(Icons.Type.USER, "profile", () -> frame.show(LauncherFrame.Page.PROFILE));
        home = nav(Icons.Type.HOME, "home", () -> frame.show(LauncherFrame.Page.HOME));
        builds = nav(Icons.Type.GRID, "builds", () -> frame.show(LauncherFrame.Page.BUILDS));
        settings = nav(Icons.Type.GEAR, "settings", () -> frame.show(LauncherFrame.Page.SETTINGS));
        console = nav(Icons.Type.CONSOLE, "console", () -> frame.show(LauncherFrame.Page.CONSOLE));
        console.setVisible(!frame.data().hideConsole);
        builds.setVisible(showBuildNavigation(frame.data().mode));
    }

    void showConsole(boolean shown) {
        console.setVisible(shown);
        repaint();
    }

    private Widgets.Button nav(Icons.Type icon, String key, Runnable action) {
        Widgets.Button button = new Widgets.Button(null, icon, Widgets.Kind.GHOST) {
            @Override protected void paintComponent(Graphics g) {
                boolean current = isActive(this);
                Graphics2D g2 = (Graphics2D) g.create();
                Theme.smooth(g2);
                int size = getWidth();
                boolean round = this == profile || this == console;
                double t = hover.get();
                if (round) {
                    g2.setColor(current ? Theme.alpha(Theme.accent(), 40) : Theme.alpha(Theme.text(), (int) Math.round(10 + 14 * t)));
                    g2.fillOval(0, 0, size, size);
                } else if (!current && t > 0) {
                    g2.setColor(Theme.alpha(Theme.text(), (int) Math.round(24 * t)));
                    g2.fillOval(0, 0, size, size);
                }
                if (isFocusOwner()) {
                    g2.setColor(Theme.accent());
                    g2.drawOval(1, 1, size - 3, size - 3);
                }
                Color ink = current ? Theme.accent() : Theme.mix(Theme.muted(), Theme.text(), t);
                java.awt.image.BufferedImage head = this == profile ? frame.skinHead() : null;
                if (head != null) SkinHead.paint(g2, head, (size - 28) / 2, (size - 28) / 2, 28);
                else Icons.draw(g2, icon, (size - 18) / 2.0, (size - 18) / 2.0, 18, ink);
                g2.dispose();
            }
        };
        button.setToolTipText(I18n.t(key));
        button.getAccessibleContext().setAccessibleName(I18n.t(key));
        button.addActionListener(e -> action.run());
        add(button);
        return button;
    }

    private boolean isActive(Widgets.Button button) {
        return switch (active) {
            case HOME -> button == home;
            case BUILDS, DETAIL, MODS -> button == builds;
            case SETTINGS, EXPERIMENTAL -> button == settings;
            case PROFILE -> button == profile;
            case CONSOLE -> button == console;
        };
    }

    void setActive(LauncherFrame.Page page) {
        active = page;
        int index = switch (page) {
            case HOME -> 0;
            case BUILDS, DETAIL, MODS -> 1;
            case SETTINGS, EXPERIMENTAL -> compactNavigation() ? 1 : 2;
            default -> -1;
        };
        if (index >= 0) {
            if (!placed || slotShown.get() == 0) slot.set(index);
            else slot.to(index);
            placed = true;
        }
        slotShown.to(index >= 0 ? 1 : 0);
        repaint();
    }

    /** The build grid is only part of the per-build mode. */
    static boolean showBuildNavigation(int mode) { return mode == 0; }

    /** Modes 1 and 2 use the compact Home/Settings sidebar layout. */
    private boolean compactNavigation() { return frame.data().mode != 0; }
    private int capsuleTop() { return profileTop() + 62; }
    private int profileTop() { return Math.max(130, (int) (getHeight() * 0.34)); }

    @Override public void doLayout() {
        int x = (getWidth() - 46) / 2;
        profile.setBounds(x, profileTop(), 46, 46);
        int top = capsuleTop() + 6;
        home.setBounds(x + 3, top, 40, 40);
        builds.setBounds(x + 3, top + 48, 40, 40);
        settings.setBounds(x + 3, top + (compactNavigation() ? 48 : 96), 40, 40);
        console.setBounds(x, getHeight() - 90, 46, 46);
    }

    @Override protected void paintComponent(Graphics g) {
        Graphics2D g2 = (Graphics2D) g.create();
        Theme.smooth(g2);
        g2.setColor(Theme.sidebar());
        g2.fillRect(0, 0, getWidth(), getHeight());
        g2.setColor(Theme.alpha(Theme.text(), 10));
        g2.fillRoundRect((getWidth() - 46) / 2, capsuleTop(), 46, compactNavigation() ? 100 : 148, 46, 46);
        g2.setColor(Theme.alpha(Theme.accent(), (int) Math.round(40 * slotShown.get())));
        g2.fillOval((getWidth() - 46) / 2 + 3, capsuleTop() + 6 + (int) Math.round(48 * slot.get()), 40, 40);
        g2.setFont(Theme.heavy(25f));
        g2.setColor(Theme.accent());
        FontMetrics fm = g2.getFontMetrics();
        g2.drawString("4D", (getWidth() - fm.stringWidth("4D")) / 2, 66);
        g2.dispose();
    }
}
