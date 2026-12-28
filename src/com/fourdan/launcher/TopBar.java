package com.fourdan.launcher;

import javax.swing.JComponent;
import javax.swing.JPanel;
import javax.swing.Timer;
import java.awt.Cursor;
import java.awt.FontMetrics;
import java.awt.Frame;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.event.KeyAdapter;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;

final class TopBar extends JPanel {
    static final int HEIGHT = 108;

    private final LauncherFrame frame;
    private final Stat stat = new Stat();
    private final Activity activity = new Activity();
    private final User user = new User();
    private final Widgets.Button minimize;
    private final Widgets.Button close;

    TopBar(LauncherFrame frame) {
        this.frame = frame;
        setOpaque(false);
        setLayout(null);
        minimize = windowButton(Icons.Type.MINIMIZE, "minimize", () -> frame.setExtendedState(Frame.ICONIFIED));
        close = windowButton(Icons.Type.CLOSE, "close", frame::closeLauncher);
        add(stat);
        add(activity);
        add(user);
        activity.setVisible(false);
    }

    private Widgets.Button windowButton(Icons.Type icon, String key, Runnable action) {
        Widgets.Button button = Widgets.button(null, icon, Widgets.Kind.GHOST, action);
        button.height(28).iconSize(13);
        button.setToolTipText(I18n.t(key));
        button.getAccessibleContext().setAccessibleName(I18n.t(key));
        add(button);
        return button;
    }

    void activity(String title, String detail, double progress) {
        activity.title = title;
        activity.detail = detail;
        activity.progress = progress;
        activity.setToolTipText(detail == null ? title : title + " — " + detail);
        activity.setVisible(true);
        activity.fade.to(1);
        if (progress < 0) activity.shown.set(0);
        else activity.shown.to(progress);
        revalidate();
        repaint();
    }

    void clearActivity() {
        if (activity.fade.get() == 0) activity.setVisible(false);
        activity.fade.to(0);
        repaint();
    }

    void refresh() {
        revalidate();
        repaint();
    }

    @Override public void doLayout() {
        int w = getWidth();
        close.setBounds(w - 42, 12, 28, 28);
        minimize.setBounds(w - 76, 12, 28, 28);

        int userWidth = user.naturalWidth();
        user.setBounds(w - userWidth - 16, 44, userWidth, 52);
        stat.setBounds(62, 46, stat.naturalWidth(), 48);

        if (activity.isVisible()) {
            int left = stat.getX() + stat.getWidth() + 16;
            int right = user.getX() - 16;
            int width = Math.max(0, Math.min(activity.naturalWidth(), right - left));
            int x = Math.max(left, Math.min((w - width) / 2, right - width));
            activity.setBounds(x, 46, width, 48);
        }
    }

    private static void pill(Graphics2D g, JComponent c) {
        g.setColor(Theme.surface());
        g.fillRoundRect(0, 0, c.getWidth(), c.getHeight(), c.getHeight(), c.getHeight());
    }

    private final class Stat extends JComponent {
        private String value() {
            LauncherData.Account account = frame.account();
            long seconds = account == null ? 0 : account.playSeconds;
            String hours = seconds < 36_000 ? String.format(java.util.Locale.ROOT, "%.1f", seconds / 3600.0) : Long.toString(seconds / 3600);
            return I18n.f("hours", hours);
        }
        int naturalWidth() {
            return Math.max(getFontMetrics(Theme.medium(10.5f)).stringWidth(I18n.t("played")),
                    getFontMetrics(Theme.bold(12f)).stringWidth(value()) + 20) + 44;
        }
        @Override protected void paintComponent(Graphics graphics) {
            Graphics2D g = (Graphics2D) graphics.create();
            Theme.smooth(g);
            pill(g, this);
            g.setFont(Theme.medium(10.5f));
            g.setColor(Theme.muted());
            g.drawString(I18n.t("played"), 22, 20);
            Icons.draw(g, Icons.Type.USER, 22, 26, 13, Theme.text());
            g.setFont(Theme.bold(12f));
            g.setColor(Theme.text());
            g.drawString(value(), 42, 37);
            g.dispose();
        }
    }

    private static final class Activity extends JComponent {
        private String title = "";
        private String detail;
        private double progress = -1;
        final Anim shown = new Anim(Anim.PAGE, 0, v -> repaint());
        final Anim fade = new Anim(Anim.SHORT, 0, v -> {
            if (v == 0) setVisible(false);
            repaint();
        });

        int naturalWidth() {
            int width = getFontMetrics(Theme.fit(title, Theme.bold(11.5f))).stringWidth(title);
            if (detail != null) width = Math.max(width, getFontMetrics(Theme.fit(detail, Theme.medium(10.5f))).stringWidth(detail));
            return Math.max(progress >= 0 ? 260 : 180, width + 76);
        }

        @Override protected void paintComponent(Graphics graphics) {
            Graphics2D g = (Graphics2D) graphics.create();
            Theme.smooth(g);
            g.setComposite(java.awt.AlphaComposite.getInstance(java.awt.AlphaComposite.SRC_OVER, (float) fade.get()));
            pill(g, this);
            Icons.draw(g, progress >= 0 ? Icons.Type.CLOUD : Icons.Type.CONSOLE, 20, (getHeight() - 18) / 2.0, 18, Theme.text());
            int textWidth = getWidth() - 74;
            g.setFont(Theme.fit(title, Theme.bold(11.5f)));
            FontMetrics fm = g.getFontMetrics();
            g.setColor(Theme.text());
            g.drawString(Widgets.clip(title, fm, textWidth), 52, detail == null ? 29 : 20);
            if (detail != null) {
                g.setFont(Theme.fit(detail, Theme.medium(10.5f)));
                g.setColor(Theme.muted());
                g.drawString(Widgets.clip(detail, g.getFontMetrics(), textWidth), 52, 34);
            }
            if (progress >= 0) {
                g.setColor(Theme.line());
                g.fillRoundRect(52, 40, textWidth, 3, 3, 3);
                g.setColor(Theme.accent());
                g.fillRoundRect(52, 40, (int) (textWidth * Math.min(1, shown.get())), 3, 3, 3);
            }
            g.dispose();
        }
    }

    private final class User extends JComponent {
        private boolean over;
        User() {
            setFocusable(true);
            setRequestFocusEnabled(false);
            setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            addMouseListener(new MouseAdapter() {
                @Override public void mouseEntered(MouseEvent e) { over = true; repaint(); }
                @Override public void mouseExited(MouseEvent e) { over = false; repaint(); }
                @Override public void mouseReleased(MouseEvent e) { if (contains(e.getPoint())) frame.show(LauncherFrame.Page.PROFILE); }
            });
            addKeyListener(new KeyAdapter() {
                @Override public void keyPressed(KeyEvent e) {
                    if (e.getKeyCode() == KeyEvent.VK_ENTER || e.getKeyCode() == KeyEvent.VK_SPACE) frame.show(LauncherFrame.Page.PROFILE);
                }
            });
            addFocusListener(new java.awt.event.FocusAdapter() {
                @Override public void focusGained(java.awt.event.FocusEvent e) { repaint(); }
                @Override public void focusLost(java.awt.event.FocusEvent e) { repaint(); }
            });
        }
        private String name() { return frame.account() == null ? I18n.t("sign_in") : frame.account().username; }
        private String detail() {
            if (frame.account() == null) return I18n.t("local_profile");
            String level = I18n.f("level", frame.account().level());
            return frame.elyLinked() ? level + " · Ely.by" : level;
        }
        int naturalWidth() {
            int nameW = getFontMetrics(Theme.fit(name(), Theme.bold(15f))).stringWidth(name());
            int detailW = getFontMetrics(Theme.medium(12f)).stringWidth(detail());
            return Math.min(300, Math.max(nameW, detailW) + 40);
        }
        @Override protected void paintComponent(Graphics graphics) {
            Graphics2D g = (Graphics2D) graphics.create();
            Theme.smooth(g);
            int right = getWidth() - 20;
            g.setFont(Theme.fit(name(), Theme.bold(15f)));
            FontMetrics fm = g.getFontMetrics();
            String name = Widgets.clip(name(), fm, right - 20);
            g.setColor(over || isFocusOwner() ? Theme.accent() : Theme.text());
            g.drawString(name, right - fm.stringWidth(name), 25);
            g.setFont(Theme.medium(12f));
            g.setColor(Theme.muted());
            String detail = detail();
            g.drawString(detail, right - g.getFontMetrics().stringWidth(detail), 42);
            g.dispose();
        }
    }

    static Timer later(int millis, Runnable action) {
        Timer timer = new Timer(millis, e -> action.run());
        timer.setRepeats(false);
        timer.start();
        return timer;
    }
}
