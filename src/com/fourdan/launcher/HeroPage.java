package com.fourdan.launcher;
import javax.swing.Box;
import javax.swing.JComponent;
import javax.swing.JPanel;
import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.util.Locale;
import java.nio.file.Path;
import java.nio.file.Files;

final class HeroPage extends JPanel {
    HeroPage(LauncherFrame frame, LauncherData.Build build, boolean fromGrid) {
        super(new BorderLayout());
        setOpaque(false);
        setBorder(javax.swing.BorderFactory.createEmptyBorder(0, 72, 38, 40));
        JPanel hero = Widgets.column();
        hero.add(Box.createVerticalGlue());
        if (fromGrid) {
            hero.add(Widgets.button(I18n.t("back"), Icons.Type.BACK, Widgets.Kind.DARK,
                    () -> frame.show(LauncherFrame.Page.BUILDS)).height(32));
        } else if (build != null) {
            hero.add(switcher(frame, build));
        }
        hero.add(Widgets.space(26));
        hero.add(new Title(build == null ? "4DAN" : build.name.toUpperCase(Locale.ROOT)));
        hero.add(Widgets.space(14));
        hero.add(Widgets.paragraph(describe(build), Theme.medium(12f), Theme.muted(), 410));
        hero.add(Widgets.space(76));
        if (build == null) {
            hero.add(Widgets.button(I18n.t("add_build"), Icons.Type.PLUS, Widgets.Kind.PRIMARY, frame::addBuild));
        } else {
            Widgets.Button play = playButton(frame, build);
            Widgets.Button configure = Widgets.button(I18n.t("configure"), Icons.Type.GEAR, Widgets.Kind.DARK, () -> { });
            configure.addMouseListener(new java.awt.event.MouseAdapter() {
                @Override public void mouseClicked(java.awt.event.MouseEvent e) {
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
                        popup.add(I18n.t("open_folder"), Icons.Type.FOLDER, frame::openGameFolder);
                        popup.add(I18n.t("game_settings"), Icons.Type.GEAR, () -> frame.show(LauncherFrame.Page.SETTINGS));
                        popup.add(I18n.t("remove_build"), Icons.Type.TRASH, () -> frame.removeBuild(build));
                        popup.show(configure, 0, configure.getHeight() + 6);
                    }
                }
            });
            hero.add(Widgets.row(12, play, configure));
        }
        hero.add(Widgets.space(51));
        hero.add(Box.createVerticalGlue());
        add(hero, BorderLayout.CENTER);
        add(footer(frame, build), BorderLayout.SOUTH);
    }
    private static Widgets.Button playButton(LauncherFrame frame, LauncherData.Build build) {
        boolean isInstalled = false;
        if (build != null && frame.data() != null) {
            Path versionDir = frame.data().versionsDir.resolve(build.minecraftVersion);
            Path clientJar = versionDir.resolve(build.minecraftVersion + ".jar");
            isInstalled = Files.exists(clientJar);
        }

        String label;
        Icons.Type icon;

        if (frame.launching()) {
            label = I18n.t("preparing");
            icon = Icons.Type.PLAY;
        } else if (frame.running()) {
            label = I18n.t("stop");
            icon = Icons.Type.STOP;
        } else if (!isInstalled) {
            label = I18n.t("download");
            icon = Icons.Type.PLAY;
        } else {
            label = I18n.t("play");
            icon = Icons.Type.PLAY;
        }

        Widgets.Button play = Widgets.button(label, icon, Widgets.Kind.PRIMARY, frame::startGame);
        play.setEnabled(!frame.launching());
        return play;
    }
    private static Component switcher(LauncherFrame frame, LauncherData.Build build) {
        String label = build.minecraftVersion + "  ·  " + ("fabric".equalsIgnoreCase(build.loader) ? "Fabric" : "Vanilla");
        Widgets.Button button = new Widgets.Button(label, Icons.Type.CHEVRON, Widgets.Kind.DARK).height(32);
        button.addMouseListener(new java.awt.event.MouseAdapter() {
            @Override public void mouseClicked(java.awt.event.MouseEvent e) {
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
                    for (LauncherData.Build other : frame.builds()) {
                        popup.add(other.displayName(), other.id.equals(build.id) ? Icons.Type.CHECK : Icons.Type.GRID,
                                () -> frame.selectBuild(other));
                    }
                    popup.add(I18n.t("add_build"), Icons.Type.PLUS, frame::addBuild);
                    popup.show(button, 0, button.getHeight() + 6);
                }
            }
        });
        return button;
    }
    private static String describe(LauncherData.Build build) {
        if (build == null) return I18n.t("empty_desc");
        if ("fabric".equalsIgnoreCase(build.loader)) return I18n.f("desc_fabric", build.minecraftVersion, build.loaderVersion);
        return I18n.f("desc_vanilla", build.minecraftVersion);
    }
    private static JPanel footer(LauncherFrame frame, LauncherData.Build build) {
        JPanel footer = new JPanel(new BorderLayout());
        footer.setOpaque(false);
        if (build != null) {
            footer.add(Widgets.button(I18n.t("mod_list"), Icons.Type.LIST, Widgets.Kind.DARK,
                    () -> frame.show(LauncherFrame.Page.MODS)).height(38), BorderLayout.WEST);
        }
        Widgets.Button folder = Widgets.button(null, Icons.Type.FOLDER, Widgets.Kind.GHOST, frame::openGameFolder);
        folder.height(38).iconSize(17);
        folder.setToolTipText(I18n.t("open_folder"));
        folder.getAccessibleContext().setAccessibleName(I18n.t("open_folder"));
        Widgets.Button vk = null;
        if (!LauncherFrame.VK_URL.isBlank()) {
            vk = Widgets.button("VK", null, Widgets.Kind.GHOST, () -> frame.openExternal(LauncherFrame.VK_URL)).height(38);
        }
        Widgets.Button site = null;
        if (!LauncherFrame.WEBSITE_URL.isBlank()) {
            site = Widgets.button(I18n.t("website"), null, Widgets.Kind.DARK,
                    () -> frame.openExternal(LauncherFrame.WEBSITE_URL)).height(38);
        }
        Widgets.Button modrinth = Widgets.button("MODRINTH", Icons.Type.GLOBE, Widgets.Kind.DARK, frame::openModrinth).height(38);
        footer.add(Widgets.row(10, folder, vk, site, modrinth), BorderLayout.EAST);
        return footer;
    }

    private static final class Title extends JComponent {
        private final String value;
        Title(String value) {
            this.value = value;
            setAlignmentX(LEFT_ALIGNMENT);
        }
        @Override public Dimension getPreferredSize() { return new Dimension(700, 76); }
        @Override public Dimension getMaximumSize() { return new Dimension(Short.MAX_VALUE, 76); }
        @Override public Dimension getMinimumSize() { return new Dimension(200, 76); }
        @Override protected void paintComponent(Graphics graphics) {
            Graphics2D g = (Graphics2D) graphics.create();
            Theme.smooth(g);
            float size = 70f;
            g.setFont(Theme.fit(value, Theme.heavy(size)));
            while (size > 34 && g.getFontMetrics().stringWidth(value) > getWidth()) {
                size -= 2;
                g.setFont(Theme.fit(value, Theme.heavy(size)));
            }
            FontMetrics fm = g.getFontMetrics();
            g.setColor(Theme.text());
            g.drawString(Widgets.clip(value, fm, getWidth()), -3, 62);
            g.dispose();
        }
    }
}