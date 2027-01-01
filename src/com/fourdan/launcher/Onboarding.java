package com.fourdan.launcher;

import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JPanel;
import javax.swing.JPasswordField;
import javax.swing.JSlider;
import javax.swing.JTextField;
import javax.swing.SwingUtilities;
import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.GridBagLayout;
import java.util.Arrays;

/** The setup shown in the whole window on the very first start. */
final class Onboarding extends JPanel {
    private static final int LANGUAGE = 0, LOOK = 1, MEMORY = 2, PROFILE = 3, DONE = 4;
    private static final int WIDTH = 460;

    private final LauncherFrame frame;
    private final Stage stage = new Stage();
    private final JPanel top = new JPanel(new FlowLayout(FlowLayout.RIGHT, 6, 10));
    private final JPanel dots;
    private int step;

    Onboarding(LauncherFrame frame, int first) {
        super(new BorderLayout());
        this.frame = frame;
        this.step = first;
        setOpaque(false);
        top.setOpaque(false);
        dots = new JPanel() {
            @Override protected void paintComponent(Graphics g) {
                Graphics2D g2 = (Graphics2D) g.create();
                Theme.smooth(g2);
                int x = (getWidth() - (DONE * 18 + 22)) / 2;
                for (int i = 0; i <= DONE; i++) {
                    int width = i == step ? 22 : 8;
                    g2.setColor(i <= step ? Theme.accent() : Theme.raised());
                    g2.fillRoundRect(x, getHeight() / 2 - 4, width, 8, 8, 8);
                    x += width + 10;
                }
                g2.dispose();
            }
        };
        dots.setOpaque(false);
        dots.setPreferredSize(new Dimension(0, 48));
        add(top, BorderLayout.NORTH);
        add(stage, BorderLayout.CENTER);
        add(dots, BorderLayout.SOUTH);
        show(first, false);
    }

    int step() { return step; }

    private void show(int next, boolean animate) {
        java.awt.image.BufferedImage old = animate ? Stage.snapshot(stage) : null;
        step = next;
        top.removeAll();
        top.add(windowButton(Icons.Type.MINIMIZE, "minimize", frame::smoothMinimize));
        top.add(windowButton(Icons.Type.CLOSE, "close", frame::closeLauncher));

        Widgets.Card card = new Widgets.Card(26);
        card.setLayout(new BoxLayout(card, BoxLayout.Y_AXIS));
        card.setBorder(BorderFactory.createEmptyBorder(30, 34, 28, 34));
        switch (next) {
            case LANGUAGE -> language(card);
            case LOOK -> look(card);
            case MEMORY -> memory(card);
            case PROFILE -> profile(card);
            default -> done(card);
        }
        JPanel centre = new JPanel(new GridBagLayout());
        centre.setOpaque(false);
        centre.add(card);
        stage.removeAll();
        stage.add(centre, BorderLayout.CENTER);
        revalidate();
        validate();
        if (animate) stage.play(old);
        repaint();
    }

    private static Widgets.Button windowButton(Icons.Type icon, String key, Runnable action) {
        Widgets.Button button = Widgets.button(null, icon, Widgets.Kind.GHOST, action);
        button.getAccessibleContext().setAccessibleName(I18n.t(key));
        button.setToolTipText(I18n.t(key));
        return button;
    }

    // ------------------------------------------------------------------ steps

    private void language(Widgets.Card card) {
        // Nothing is chosen yet, so this page speaks both languages.
        add(card, Widgets.text("Welcome to 4Dan Launcher!", Theme.bold(24f), Theme.text()), 6);
        add(card, Widgets.text("Добро пожаловать в 4Dan Launcher!", Theme.bold(20f), Theme.text()), 16);
        add(card, paragraph("Let's set up the launcher. Choose your language."), 4);
        add(card, paragraph("Давайте настроим лаунчер. Выберите язык."), 22);
        add(card, actions(choice("ENGLISH", "en"), choice("РУССКИЙ", "ru")), 0);
    }

    private Widgets.Button choice(String label, String code) {
        return Widgets.button(label, null, code.equals(frame.data().language) ? Widgets.Kind.PRIMARY : Widgets.Kind.DARK, () -> {
            frame.data().language = code;
            frame.data().saveSettings();
            I18n.use(code);
            show(LOOK, true);
        });
    }

    private void look(Widgets.Card card) {
        LauncherData data = frame.data();
        heading(card, "setup_look", "setup_look_sub");
        JComboBox<String> theme = Widgets.combo(new String[]{I18n.t("dark"), I18n.t("light")});
        theme.setSelectedIndex("light".equals(data.theme) ? 1 : 0);
        labelled(card, I18n.t("theme"), theme);
        String[] names = new String[SettingsPage.ACCENTS.length];
        for (int i = 0; i < names.length; i++) names[i] = I18n.t("accent_" + i);
        JComboBox<String> accent = Widgets.combo(names);
        for (int i = 0; i < names.length; i++) if (SettingsPage.ACCENTS[i].equalsIgnoreCase(data.accent)) accent.setSelectedIndex(i);
        labelled(card, I18n.t("accent"), accent);
        // The choice is shown at once; the window fades from the old colours to the new ones.
        Runnable preview = () -> SwingUtilities.invokeLater(() -> {
            String newTheme = theme.getSelectedIndex() == 1 ? "light" : "dark";
            String newAccent = SettingsPage.ACCENTS[Math.max(0, accent.getSelectedIndex())];
            if (newTheme.equals(data.theme) && newAccent.equalsIgnoreCase(data.accent)) return;
            data.theme = newTheme;
            data.accent = newAccent;
            frame.restyleSetup();
        });
        theme.addActionListener(e -> preview.run());
        accent.addActionListener(e -> preview.run());
        JCheckBox snow = Widgets.toggle(data.snow, I18n.t("snow"));
        snow.addActionListener(e -> {
            data.snow = snow.isSelected();
            frame.previewSnow(data.snow);
        });
        JPanel line = new JPanel(new BorderLayout());
        line.setOpaque(false);
        line.add(Widgets.text(I18n.t("snow"), Theme.semibold(13f), Theme.text()), BorderLayout.CENTER);
        line.add(snow, BorderLayout.EAST);
        add(card, fixed(line, 30), 22);
        navigation(card, LANGUAGE, () -> show(MEMORY, true));
    }

    private void memory(Widgets.Card card) {
        LauncherData data = frame.data();
        heading(card, "setup_memory", "setup_memory_sub");
        int maximum = data.maxAllocatableRamGb();
        JSlider slider = new JSlider(1, Math.max(1, maximum), data.clampRam(data.ramGb));
        Widgets.styleSlider(slider);
        slider.getAccessibleContext().setAccessibleName(I18n.t("setup_memory"));
        Widgets.Text value = Widgets.text("", Theme.bold(20f), Theme.accent());
        Runnable update = () -> {
            data.ramGb = data.clampRam(slider.getValue());
            value.setText(data.ramGb + " " + I18n.t("gb"));
        };
        update.run();
        slider.addChangeListener(e -> update.run());
        add(card, fixed(value, 30), 10);
        add(card, fixed(slider, 30), 24);
        navigation(card, LOOK, () -> show(PROFILE, true));
    }

    private void profile(Widgets.Card card) {
        heading(card, "setup_profile", "setup_profile_sub");
        LauncherData.Account existing = frame.account();
        if (existing != null) {
            add(card, Widgets.text(existing.username, Theme.bold(18f), Theme.accent()), 24);
            navigation(card, MEMORY, () -> show(DONE, true));
            return;
        }
        JTextField name = Widgets.field("");
        labelled(card, I18n.t("username"), name);
        JPasswordField password = Widgets.password();
        labelled(card, I18n.t("password"), password);
        JPasswordField repeat = Widgets.password();
        labelled(card, I18n.t("repeat"), repeat);
        javax.swing.JTextArea error = Widgets.paragraph(" ", Theme.medium(11.5f), Theme.danger(), WIDTH);
        add(card, error, 10);
        Runnable create = () -> {
            char[] first = password.getPassword(), second = repeat.getPassword();
            try {
                frame.useAccount(frame.data().register(name.getText(), first, second));
                show(DONE, true);
            } catch (LauncherData.AuthException ex) {
                error.setText(translated(ex.getMessage()));
                revalidate();
            } finally {
                Arrays.fill(first, '\0');
                Arrays.fill(second, '\0');
            }
        };
        repeat.addActionListener(e -> create.run());
        add(card, actions(Widgets.button(I18n.t("back"), Icons.Type.BACK, Widgets.Kind.DARK, () -> show(MEMORY, true)),
                Widgets.button(I18n.t("register"), Icons.Type.CHECK, Widgets.Kind.PRIMARY, create)), 10);
        // Signing in to an existing profile stays with the usual window, shown after the setup.
        add(card, actions(Widgets.button(I18n.t("setup_later"), null, Widgets.Kind.GHOST, () -> show(DONE, true))), 0);
    }

    private void done(Widgets.Card card) {
        heading(card, "setup_done", "setup_done_sub");
        add(card, actions(Widgets.button(I18n.t("back"), Icons.Type.BACK, Widgets.Kind.DARK, () -> show(PROFILE, true)),
                Widgets.button(I18n.t("setup_start"), Icons.Type.PLAY, Widgets.Kind.PRIMARY, frame::finishSetup)), 0);
    }

    /** The profile errors come in English; the setup shows them in the chosen language. */
    private static String translated(String message) {
        String key = message.startsWith("Username must") ? "setup_err_name"
                : message.startsWith("Password must") ? "setup_err_password"
                : message.startsWith("Passwords do not") ? "setup_err_match"
                : message.startsWith("This username") ? "setup_err_taken" : null;
        return key == null ? message : I18n.t(key);
    }

    // ---------------------------------------------------------------- pieces

    private void heading(Widgets.Card card, String title, String subtitle) {
        add(card, Widgets.text(I18n.t(title), Theme.bold(22f), Theme.text()), 8);
        add(card, paragraph(I18n.t(subtitle)), 20);
    }

    private void navigation(Widgets.Card card, int back, Runnable next) {
        add(card, actions(Widgets.button(I18n.t("back"), Icons.Type.BACK, Widgets.Kind.DARK, () -> show(back, true)),
                Widgets.button(I18n.t("setup_next"), null, Widgets.Kind.PRIMARY, next)), 0);
    }

    private static javax.swing.JTextArea paragraph(String text) {
        return Widgets.paragraph(text, Theme.medium(12.5f), Theme.muted(), WIDTH);
    }

    private static void labelled(Widgets.Card card, String label, JComponent input) {
        add(card, Widgets.text(label, Theme.semibold(11.5f), Theme.muted()), 6);
        add(card, fixed(input, 40), 12);
    }

    private static <T extends JComponent> T fixed(T component, int height) {
        component.setPreferredSize(new Dimension(WIDTH, height));
        component.setMaximumSize(new Dimension(WIDTH, height));
        return component;
    }

    private static JPanel actions(Component... buttons) {
        JPanel row = Widgets.row(10, buttons);
        row.setMaximumSize(new Dimension(WIDTH, row.getPreferredSize().height));
        return row;
    }

    private static void add(Widgets.Card card, JComponent part, int gap) {
        part.setAlignmentX(Component.LEFT_ALIGNMENT);
        card.add(part);
        if (gap > 0) {
            // The spacer shares the parts' left alignment; a centred one would push them sideways.
            JComponent space = (JComponent) Box.createRigidArea(new Dimension(WIDTH, gap));
            space.setAlignmentX(Component.LEFT_ALIGNMENT);
            card.add(space);
        }
    }
}
