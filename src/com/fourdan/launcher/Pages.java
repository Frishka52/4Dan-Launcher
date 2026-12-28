package com.fourdan.launcher;
import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.JComponent;
import javax.swing.JPanel;
import javax.swing.JTextArea;
import java.awt.BasicStroke;
import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.event.KeyAdapter;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.geom.RoundRectangle2D;
import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

final class Pages {
    private Pages() {}
    static JPanel page(String title, String subtitle, Component action, Component body) {
        JPanel page = new JPanel(new BorderLayout(0, 20));
        page.setOpaque(false);
        page.setBorder(BorderFactory.createEmptyBorder(4, 72, 34, 40));
        JPanel heading = new JPanel(new BorderLayout(16, 0));
        heading.setOpaque(false);
        JPanel texts = Widgets.column();
        texts.add(Widgets.text(title.toUpperCase(java.util.Locale.ROOT), Theme.heavy(32f), Theme.text()));
        if (subtitle != null) {
            texts.add(Widgets.space(4));
            texts.add(Widgets.text(subtitle, Theme.medium(12f), Theme.muted()));
        }
        heading.add(texts, BorderLayout.CENTER);
        if (action != null) {
            JPanel holder = Widgets.column();
            holder.add(Box.createVerticalGlue());
            holder.add(action);
            heading.add(holder, BorderLayout.EAST);
        }
        page.add(heading, BorderLayout.NORTH);
        page.add(body, BorderLayout.CENTER);
        return page;
    }

    static JPanel builds(LauncherFrame frame) {
        Grid grid = new Grid();
        for (LauncherData.Build build : frame.builds()) grid.add(new BuildCard(frame, build));
        grid.add(new AddCard(frame));
        return page(I18n.t("builds"), I18n.t("builds_sub"), null, Widgets.scroll(grid));
    }
    private static final class Grid extends Widgets.Column {
        private static final int GAP = 16, MIN = 230, HEIGHT = 196;
        private int columns(int width) { return Math.max(1, (width + GAP) / (MIN + GAP)); }
        @Override public void doLayout() {
            int columns = columns(getWidth());
            int width = (getWidth() - GAP * (columns - 1)) / columns;
            for (int i = 0; i < getComponentCount(); i++) {
                getComponent(i).setBounds((i % columns) * (width + GAP), (i / columns) * (HEIGHT + GAP), width, HEIGHT);
            }
        }
        @Override public Dimension getPreferredSize() {
            int width = getParent() == null ? 800 : getParent().getWidth();
            int rows = (getComponentCount() + columns(width) - 1) / columns(width);
            return new Dimension(width, Math.max(0, rows * (HEIGHT + GAP) - GAP));
        }
    }
    private abstract static class Tile extends JPanel {
        final Anim hover = new Anim(Anim.HOVER, 0, v -> repaint());
        Tile(String name, Runnable open) {
            setOpaque(false);
            setLayout(null);
            setFocusable(true);
            setRequestFocusEnabled(false);
            setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            getAccessibleContext().setAccessibleName(name);
            addMouseListener(new MouseAdapter() {
                @Override public void mouseEntered(MouseEvent e) { hover.to(1); }
                @Override public void mouseExited(MouseEvent e) { hover.to(contains(e.getPoint()) ? 1 : 0); }
                @Override public void mouseReleased(MouseEvent e) {
                    if (e.getButton() == MouseEvent.BUTTON1 && contains(e.getPoint())) open.run();
                }
            });
            addKeyListener(new KeyAdapter() {
                @Override public void keyPressed(KeyEvent e) {
                    if (e.getKeyCode() == KeyEvent.VK_ENTER || e.getKeyCode() == KeyEvent.VK_SPACE) open.run();
                }
            });
            addFocusListener(new java.awt.event.FocusAdapter() {
                @Override public void focusGained(java.awt.event.FocusEvent e) {
                    scrollRectToVisible(new java.awt.Rectangle(getSize()));
                    repaint();
                }
                @Override public void focusLost(java.awt.event.FocusEvent e) { repaint(); }
            });
        }
    }
    private static final class BuildCard extends Tile {
        private final LauncherFrame frame;
        private final LauncherData.Build build;
        private final BufferedImage thumbnail;
        private final Widgets.Button play;
        private final Widgets.Button more;
        BuildCard(LauncherFrame frame, LauncherData.Build build) {
            super(build.displayName(), () -> frame.openBuild(build));
            this.frame = frame;
            this.build = build;
            this.thumbnail = Art.scene(build.id.hashCode(), 360, 150);
            play = Widgets.button(null, Icons.Type.PLAY, Widgets.Kind.PRIMARY, () -> frame.playBuild(build));
            play.height(40).iconSize(14);
            play.setToolTipText(I18n.t("play"));
            play.getAccessibleContext().setAccessibleName(I18n.t("play"));
            play.setEnabled(!frame.launching() && !frame.running());
            more = Widgets.button(null, Icons.Type.MORE, Widgets.Kind.GHOST, () -> { });
            more.height(32).iconSize(16);
            more.setToolTipText(I18n.t("more"));
            more.getAccessibleContext().setAccessibleName(I18n.t("more"));
            more.addMouseListener(new MouseAdapter() {
                @Override public void mouseClicked(MouseEvent e) {
                    boolean hasOpenPopup = false;
                    for (Component c : frame.getLayeredPane().getComponentsInLayer(javax.swing.JLayeredPane.POPUP_LAYER)) {
                        if (c instanceof Widgets.Popup) {
                            hasOpenPopup = true;
                            break;
                        }
                    }
                    if (hasOpenPopup) {
                        for (Component c : frame.getLayeredPane().getComponentsInLayer(javax.swing.JLayeredPane.POPUP_LAYER)) {
                            if (c instanceof Widgets.Popup popup) popup.closePopup();
                        }
                    } else {
                        Widgets.Popup popup = Widgets.popup(frame);
                        popup.add(I18n.t("open_folder"), Icons.Type.FOLDER, () -> frame.openFolder(build.gameDir(frame.data())));
                        popup.add(I18n.t("remove_build"), Icons.Type.TRASH, () -> frame.removeBuild(build));
                        popup.show(more, 0, more.getHeight() + 4);
                    }
                }
            });
            add(play);
            add(more);
        }
        @Override public void doLayout() {
            play.setBounds(getWidth() - 56, 92, 40, 40);
            more.setBounds(getWidth() - 46, getHeight() - 46, 32, 32);
        }
        @Override protected void paintComponent(Graphics graphics) {
            Graphics2D g = (Graphics2D) graphics.create();
            Theme.smooth(g);
            int w = getWidth(), h = getHeight();
            double t = hover.get();
            g.setColor(Theme.mix(Theme.surface(), Theme.raised(), t));
            g.fillRoundRect(0, 0, w, h, 24, 24);
            Graphics2D art = (Graphics2D) g.create();
            art.clip(new RoundRectangle2D.Double(0, 0, w, 140, 24, 24));
            art.clipRect(0, 0, w, 112);
            art.drawImage(thumbnail, 0, 0, w, Math.max(112, w * 150 / 360), null);
            art.setColor(Theme.alpha(java.awt.Color.BLACK, (int) Math.round(60 - 40 * t)));
            art.fillRect(0, 0, w, 112);
            art.dispose();
            if (build.id.equals(frame.data().selectedBuildId)) {
                g.setFont(Theme.bold(10f));
                String badge = I18n.t("selected");
                int width = g.getFontMetrics().stringWidth(badge) + 34;
                g.setColor(Theme.accent());
                g.fillRoundRect(12, 12, width, 24, 24, 24);
                Icons.draw(g, Icons.Type.CHECK, 20, 18, 11, java.awt.Color.WHITE);
                g.setColor(java.awt.Color.WHITE);
                g.drawString(badge, 35, 28);
            }
            g.setFont(Theme.fit(build.name, Theme.bold(15f)));
            g.setColor(Theme.text());
            FontMetrics fm = g.getFontMetrics();
            g.drawString(Widgets.clip(build.name, fm, w - 36), 18, 146);
            String meta = "Minecraft " + build.minecraftVersion;
            String loader = "fabric".equalsIgnoreCase(build.loader) ? "Fabric " + build.loaderVersion : "Vanilla";
            g.setFont(Theme.medium(11f));
            g.setColor(Theme.muted());
            g.drawString(Widgets.clip(meta, g.getFontMetrics(), w - 66), 18, 165);
            g.setFont(Theme.semibold(10.5f));
            g.setColor(Theme.accent());
            g.drawString(Widgets.clip(loader, g.getFontMetrics(), w - 66), 18, 182);
            if (isFocusOwner()) {
                g.setColor(Theme.accent());
                g.setStroke(new BasicStroke(2f));
                g.drawRoundRect(1, 1, w - 3, h - 3, 22, 22);
            }
            g.dispose();
        }
    }
    private static final class AddCard extends Tile {
        AddCard(LauncherFrame frame) { super(I18n.t("add_build"), frame::addBuild); }
        @Override protected void paintComponent(Graphics graphics) {
            Graphics2D g = (Graphics2D) graphics.create();
            Theme.smooth(g);
            int w = getWidth(), h = getHeight();
            double t = hover.get();
            boolean over = t > 0.5;
            if (t > 0) {
                g.setColor(Theme.alpha(Theme.surface(), (int) Math.round(Theme.surface().getAlpha() * t)));
                g.fillRoundRect(0, 0, w, h, 24, 24);
            }
            g.setColor(over || isFocusOwner() ? Theme.accent() : Theme.alpha(Theme.muted(), 110));
            g.setStroke(new BasicStroke(1.5f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND, 1f, new float[]{6, 7}, 0));
            g.drawRoundRect(1, 1, w - 3, h - 3, 24, 24);
            Icons.draw(g, Icons.Type.PLUS, w / 2.0 - 13, h / 2.0 - 28, 26, over ? Theme.accent() : Theme.muted());
            g.setFont(Theme.bold(11.5f));
            g.setColor(over ? Theme.text() : Theme.muted());
            String label = I18n.t("add_build");
            g.drawString(label, (w - g.getFontMetrics().stringWidth(label)) / 2, h / 2 + 26);
            g.dispose();
        }
    }

    static JPanel mods(LauncherFrame frame, LauncherData.Build build) {
        boolean fabric = "fabric".equalsIgnoreCase(build.loader);
        Path folder = build.gameDir(frame.data()).resolve("mods");
        List<Path> files;
        try (var stream = Files.list(folder)) {
            files = stream.filter(p -> p.getFileName().toString().toLowerCase(java.util.Locale.ROOT).endsWith(".jar"))
                    .sorted().toList();
        } catch (Exception ex) {
            files = List.of();
        }
        Widgets.Column list = new Widgets.Column();
        if (files.isEmpty() || !fabric) {
            String message = !fabric ? I18n.t(files.isEmpty() ? "mods_none_vanilla" : "mods_vanilla_files")
                    : I18n.f("mods_none_fabric", build.minecraftVersion);
            list.add(Widgets.paragraph(message, Theme.medium(12.5f), Theme.muted(), 480));
            list.add(Widgets.space(16));
        }
        if (!files.isEmpty()) {
            list.add(Widgets.text(I18n.f("mods_count", files.size()), Theme.semibold(11f), Theme.faint()));
            list.add(Widgets.space(10));
            for (Path file : files) {
                long bytes;
                try { bytes = Files.size(file); } catch (Exception ex) { bytes = 0; }
                String size = String.format(java.util.Locale.ROOT, "%.1f MB", bytes / 1_048_576.0);
                Widgets.Card row = new Widgets.Card(20);
                row.setLayout(new BorderLayout(14, 0));
                row.setBorder(BorderFactory.createEmptyBorder(12, 18, 12, 18));
                row.add(Widgets.text(file.getFileName().toString(), Theme.semibold(12f), Theme.text()), BorderLayout.CENTER);
                row.add(Widgets.text(size, Theme.medium(11f), Theme.muted()), BorderLayout.EAST);
                row.setMaximumSize(new Dimension(Short.MAX_VALUE, 42));
                list.add(row);
                list.add(Widgets.space(8));
            }
        }
        JPanel body = new JPanel(new BorderLayout(0, 16));
        body.setOpaque(false);
        body.add(Widgets.scroll(list), BorderLayout.CENTER);
        body.add(Widgets.row(10,
                        Widgets.button(I18n.t("open_mods"), Icons.Type.FOLDER, Widgets.Kind.PRIMARY, () -> frame.openFolder(folder)),
                        Widgets.button("MODRINTH", Icons.Type.GLOBE, Widgets.Kind.DARK, frame::openModrinth),
                        Widgets.button(I18n.t("back"), Icons.Type.BACK, Widgets.Kind.DARK, frame::closeMods)),
                BorderLayout.SOUTH);
        return page(I18n.t("mods"), build.displayName(), null, body);
    }

    static JPanel profile(LauncherFrame frame) {
        LauncherData.Account account = frame.account();
        Widgets.Column stack = new Widgets.Column();
        Widgets.Card local = card();
        JComponent avatar = new JComponent() {
            @Override protected void paintComponent(Graphics g) {
                Art.avatar((Graphics2D) g, account == null ? null : account.username, 0, (getHeight() - 56) / 2, 56);
            }
        };
        avatar.setPreferredSize(new Dimension(56, 56));
        JPanel user = Widgets.column();
        user.add(Widgets.text(I18n.t("account_title"), Theme.semibold(10.5f), Theme.accent()));
        user.add(Widgets.space(4));
        user.add(Widgets.text(account == null ? "—" : account.username, Theme.bold(20f), Theme.text()));
        user.add(Widgets.space(3));
        user.add(Widgets.text(account == null ? I18n.t("local_profile")
                        : I18n.f("level", account.level()) + "  ·  " + I18n.t("played") + ": " + I18n.f("hours", account.playSeconds / 3600),
                Theme.medium(11.5f), Theme.muted()));
        local.add(avatar, BorderLayout.WEST);
        local.add(user, BorderLayout.CENTER);
        Widgets.Button change = Widgets.button(account == null ? I18n.t("sign_in") : I18n.t("switch_profile"),
                Icons.Type.USER, Widgets.Kind.DARK, frame::switchProfile);
        Widgets.Button leave = account == null ? null
                : Widgets.button(I18n.t("logout"), Icons.Type.BACK, Widgets.Kind.DARK, frame::signOut);
        local.add(centered(Widgets.row(10, change, leave)), BorderLayout.EAST);
        stack.add(fixed(local));
        stack.add(Widgets.space(14));
        Widgets.Card ely = card();
        boolean linked = frame.elyLinked();
        JPanel text = Widgets.column();
        text.add(Widgets.text(I18n.t("ely_title"), Theme.semibold(10.5f), Theme.accent()));
        text.add(Widgets.space(5));
        text.add(Widgets.text(linked ? I18n.f("ely_linked", frame.elyName()) : I18n.t("ely_unlinked"), Theme.bold(15f), Theme.text()));
        text.add(Widgets.space(5));
        text.add(Widgets.paragraph(I18n.t("ely_desc"), Theme.medium(11.5f), Theme.muted(), 400));
        ely.add(text, BorderLayout.CENTER);
        ely.add(centered(linked
                ? Widgets.button(I18n.t("ely_disconnect"), null, Widgets.Kind.DARK, frame::disconnectEly)
                : Widgets.button(I18n.t("ely_connect"), null, Widgets.Kind.PRIMARY, frame::connectEly)), BorderLayout.EAST);
        stack.add(fixed(ely));
        stack.add(Widgets.space(14));
        Widgets.Card security = card();
        JPanel note = Widgets.column();
        note.add(Widgets.text(I18n.t("security_title"), Theme.semibold(10.5f), Theme.muted()));
        note.add(Widgets.space(6));
        note.add(Widgets.paragraph(I18n.t("security_text"), Theme.medium(11.5f), Theme.muted(), 600));
        security.add(note, BorderLayout.CENTER);
        stack.add(fixed(security));
        return page(I18n.t("profile"), null, null, Widgets.scroll(stack));
    }
    private static Widgets.Card card() {
        Widgets.Card card = new Widgets.Card(26);
        card.setLayout(new BorderLayout(18, 0));
        card.setBorder(BorderFactory.createEmptyBorder(20, 24, 20, 24));
        return card;
    }
    private static <T extends JComponent> T fixed(T component) {
        component.setMaximumSize(new Dimension(Short.MAX_VALUE, component.getPreferredSize().height));
        return component;
    }
    private static JPanel centered(Component component) {
        JPanel holder = Widgets.column();
        holder.add(Box.createVerticalGlue());
        holder.add(component);
        holder.add(Box.createVerticalGlue());
        return holder;
    }

    static JPanel console(LauncherFrame frame, JTextArea output) {
        output.setForeground(Theme.light() ? Theme.text() : new java.awt.Color(0xCDD2DE));
        output.setSelectionColor(Theme.accent());
        output.setSelectedTextColor(java.awt.Color.WHITE);
        output.setCaretColor(Theme.text());
        Widgets.Card card = new Widgets.Card(26, () -> Theme.light() ? Theme.surface() : new java.awt.Color(11, 12, 16, 232));
        card.setLayout(new BorderLayout());
        card.setBorder(BorderFactory.createEmptyBorder(12, 12, 12, 8));
        card.add(Widgets.scroll(output), BorderLayout.CENTER);
        Widgets.Button folder = Widgets.button(I18n.t("open_folder"), Icons.Type.FOLDER, Widgets.Kind.DARK, frame::openGameFolder).height(36);
        return page(I18n.t("console"), null, folder, card);
    }
}