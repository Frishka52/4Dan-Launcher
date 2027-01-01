package com.fourdan.launcher;
import javax.swing.BorderFactory;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JSlider;
import javax.swing.JSpinner;
import javax.swing.JTextField;
import javax.swing.SpinnerNumberModel;
import javax.swing.plaf.basic.BasicSpinnerUI;
import javax.swing.plaf.basic.BasicFormattedTextFieldUI;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Dimension;
import java.nio.file.Files;
import java.nio.file.Path;

final class SettingsPage {
    static final String[] ACCENTS = {"#8B72D8", "#4D7CFF", "#1FA8A0", "#3FAE5A", "#E0567A", "#E08A2E"};
    private SettingsPage() {}
    static JPanel create(LauncherFrame frame) {
        LauncherData data = frame.data();
        Widgets.Column sections = new Widgets.Column();
        Widgets.Card appearance = section(I18n.t("appearance"));
        JComboBox<String> language = Widgets.combo(new String[]{"English", "Русский"});
        language.setSelectedIndex("ru".equals(data.language) ? 1 : 0);
        row(appearance, I18n.t("language"), language);
        JComboBox<String> theme = Widgets.combo(new String[]{I18n.t("dark"), I18n.t("light")});
        theme.setSelectedIndex("light".equals(data.theme) ? 1 : 0);
        row(appearance, I18n.t("theme"), theme);
        JComboBox<String> mode = Widgets.combo(new String[]{I18n.t("mode_builds"), I18n.t("mode_versions"), I18n.t("mode_direct")});
        mode.setSelectedIndex(data.mode);
        row(appearance, I18n.t("build_mode"), mode);
        String[] names = new String[ACCENTS.length];
        for (int i = 0; i < names.length; i++) names[i] = I18n.t("accent_" + i);
        JComboBox<String> accent = Widgets.combo(names);
        for (int i = 0; i < ACCENTS.length; i++) if (ACCENTS[i].equalsIgnoreCase(data.accent)) accent.setSelectedIndex(i);
        row(appearance, I18n.t("accent"), accent);
        JTextField wallpaper = Widgets.field(data.customWallpaper);
        row(appearance, I18n.t("wallpaper"), chooser(wallpaper, () -> {
            String selected = NativeFileDialog.chooseImage(frame, I18n.t("images"), wallpaper.getText());
            if (selected != null) wallpaper.setText(selected);
        }));
        JCheckBox snow = Widgets.toggle(data.snow, I18n.t("snow"));
        row(appearance, I18n.t("snow"), snow);
        java.util.List<Integer> zooms = Zoom.supported() ? Zoom.choices(data.zoom) : java.util.List.of(data.zoom);
        JComboBox<String> zoom = Widgets.combo(zooms.stream().map(z -> z + "%").toArray(String[]::new));
        zoom.setSelectedIndex(zooms.indexOf(data.zoom));
        if (Zoom.supported()) row(appearance, I18n.t("zoom"), zoom);
        sections.add(appearance);
        sections.add(Widgets.space(14));
        Widgets.Card game = section(I18n.t("game_java"));
        int maximum = Math.max(1, data.maxAllocatableRamGb());
        int initial = Math.max(1, Math.min(maximum, data.clampRam(data.ramGb)));
        JSlider slider = new JSlider(1, maximum, initial);
        Widgets.styleSlider(slider);
        JSpinner exact = spinner(initial, maximum);
        slider.addChangeListener(e -> {
            if (((Number) exact.getValue()).intValue() != slider.getValue()) exact.setValue(slider.getValue());
        });
        exact.addChangeListener(e -> {
            int value = ((Number) exact.getValue()).intValue();
            if (slider.getValue() != value) slider.setValue(value);
        });
        JPanel ram = new JPanel(new BorderLayout(10, 0));
        ram.setOpaque(false);
        ram.add(slider, BorderLayout.CENTER);
        ram.add(Widgets.row(8, exact, Widgets.text(I18n.t("gb"), Theme.bold(12f), Theme.accent())), BorderLayout.EAST);
        row(game, I18n.t("ram"), ram);
        JTextField javaField = Widgets.field(data.javaPath);
        row(game, I18n.t("java"), chooser(javaField, () -> {
            String selected = NativeFileDialog.chooseJavaExecutable(frame, I18n.t("choose_java"), javaField.getText());
            if (selected != null) javaField.setText(selected);
        }));
        JCheckBox autoJava = Widgets.toggle(data.autoDownloadJava, I18n.t("auto_download_java"));
        row(game, I18n.t("auto_download_java"), autoJava);
        game.add(Widgets.paragraph(I18n.t("auto_download_java_desc"),
                Theme.medium(11f), Theme.muted(), 520));
        game.add(Widgets.space(8));
        Widgets.Button clearCache = Widgets.button(I18n.t("clear_java_cache"), Icons.Type.TRASH, Widgets.Kind.REVERSE, () -> {
            try {
                Path runtimesDir = data.root.resolve("runtimes");
                if (Files.exists(runtimesDir)) {
                    try (var stream = Files.walk(runtimesDir)) {
                        stream.sorted(java.util.Comparator.reverseOrder())
                                .map(Path::toFile)
                                .forEach(java.io.File::delete);
                    }
                    JOptionPane.showMessageDialog(frame, I18n.t("cache_cleared"), I18n.t("cache_cleared_desc"), JOptionPane.INFORMATION_MESSAGE);
                } else {
                    JOptionPane.showMessageDialog(frame, I18n.t("cache_empty"), I18n.t("cache_empty_desc"), JOptionPane.INFORMATION_MESSAGE);
                }
            } catch (Exception ex) {
                JOptionPane.showMessageDialog(frame, ex.getMessage(), I18n.t("error_unknown"), JOptionPane.ERROR_MESSAGE);
            }
        });
        row(game, "", clearCache);
        JTextField jvm = Widgets.field(data.jvmArgs);
        row(game, I18n.t("extra_args"), jvm);
        JCheckBox minimize = Widgets.toggle(data.closeAfterLaunch, I18n.t("close_after"));
        row(game, I18n.t("close_after"), minimize);
        sections.add(game);
        sections.add(Widgets.space(14));
        Widgets.Card integrations = section(I18n.t("integrations"));
        JCheckBox discord = Widgets.toggle(data.discordEnabled, I18n.t("discord"));
        row(integrations, I18n.t("discord"), discord);
        boolean configured = DiscordPresence.isValidApplicationId(LauncherFrame.DISCORD_APPLICATION_ID);
        integrations.add(Widgets.paragraph(I18n.t(configured ? "discord_id_configured" : "discord_id_missing"),
                Theme.medium(11f), configured ? Theme.faint() : Theme.danger(), 520));
        sections.add(integrations);
        sections.add(Widgets.space(14));
        Widgets.Card help = section(I18n.t("help"));
        help.add(Widgets.paragraph(I18n.t("bug_hint"), Theme.medium(11f), Theme.muted(), 520));
        help.add(Widgets.space(10));
        help.add(Widgets.button(I18n.t("bug_report"), null, Widgets.Kind.DARK, frame::reportBug));
        sections.add(help);
        sections.add(Widgets.space(18));
        sections.add(Widgets.button(I18n.t("experimental_open"), Icons.Type.GEAR, Widgets.Kind.GHOST,
                () -> frame.show(LauncherFrame.Page.EXPERIMENTAL)));
        sections.add(Widgets.space(18));
        JPanel versionFooter = new JPanel(new BorderLayout());
        versionFooter.setOpaque(false);
        versionFooter.setAlignmentX(Component.LEFT_ALIGNMENT);
        javax.swing.JLabel versionLabel = Widgets.text(I18n.f("launcher_version", LauncherVersion.current()),
                Theme.medium(10.5f), Theme.faint());
        versionLabel.setHorizontalAlignment(javax.swing.SwingConstants.CENTER);
        versionFooter.add(versionLabel, BorderLayout.CENTER);
        versionFooter.setMaximumSize(new Dimension(Integer.MAX_VALUE, 24));
        sections.add(versionFooter);
        Widgets.Button save = Widgets.button(I18n.t("save"), Icons.Type.CHECK, Widgets.Kind.PRIMARY, () -> {
            try {
                exact.commitEdit();
            } catch (java.text.ParseException ex) {
                JOptionPane.showMessageDialog(frame, I18n.f("ram_invalid", maximum), I18n.t("ram_invalid_title"), JOptionPane.ERROR_MESSAGE);
                return;
            }
            data.language = language.getSelectedIndex() == 1 ? "ru" : "en";
            data.theme = theme.getSelectedIndex() == 1 ? "light" : "dark";
            data.accent = ACCENTS[Math.max(0, accent.getSelectedIndex())];
            data.customWallpaper = wallpaper.getText().trim();
            data.ramGb = ((Number) exact.getValue()).intValue();
            data.javaPath = javaField.getText().trim();
            data.jvmArgs = jvm.getText().trim();
            data.discordEnabled = discord.isSelected();
            data.closeAfterLaunch = minimize.isSelected();
            data.snow = snow.isSelected();
            data.mode = Math.max(0, mode.getSelectedIndex());
            data.zoom = zooms.get(Math.max(0, zoom.getSelectedIndex()));
            data.autoDownloadJava = autoJava.isSelected();
            frame.applySettings();
        });
        Widgets.Button reset = Widgets.button(I18n.t("reset"), Icons.Type.TRASH, Widgets.Kind.DARK, frame::resetSettings);
        return Pages.page(I18n.t("settings"), null, Widgets.row(10, reset, save), Widgets.scroll(sections));
    }
    /** The hidden menu behind the button at the end of Settings. */
    static JPanel experimental(LauncherFrame frame) {
        Widgets.Column sections = new Widgets.Column();
        Widgets.Card interfaceCard = section(I18n.t("exp_interface"));
        JCheckBox hide = Widgets.toggle(frame.data().hideConsole, I18n.t("hide_console"));
        hide.addActionListener(e -> frame.setHideConsole(hide.isSelected()));
        row(interfaceCard, I18n.t("hide_console"), hide);
        interfaceCard.add(Widgets.paragraph(I18n.t("hide_console_desc"), Theme.medium(11f), Theme.muted(), 520));
        interfaceCard.add(Widgets.space(10));
        interfaceCard.add(Widgets.button(I18n.t("open_console"), Icons.Type.CONSOLE, Widgets.Kind.DARK,
                () -> frame.show(LauncherFrame.Page.CONSOLE)));
        sections.add(interfaceCard);
        sections.add(Widgets.space(14));
        // Placeholder only: these buttons do nothing until the feature is written.
        Widgets.Card content = section(I18n.t("exp_content"));
        content.add(Widgets.paragraph(I18n.t("exp_content_desc"), Theme.medium(11f), Theme.muted(), 520));
        content.add(Widgets.space(12));
        Widgets.Button[] planned = {
                Widgets.button(I18n.t("resource_packs"), Icons.Type.FOLDER, Widgets.Kind.DARK, () -> { }),
                Widgets.button(I18n.t("mods_manage"), Icons.Type.GRID, Widgets.Kind.DARK, () -> { }),
                Widgets.button(I18n.t("shaders"), Icons.Type.GLOBE, Widgets.Kind.DARK, () -> { })};
        for (Widgets.Button button : planned) button.setEnabled(false);
        JPanel buttons = Widgets.row(10, planned);
        buttons.setAlignmentX(Component.LEFT_ALIGNMENT);
        content.add(buttons);
        sections.add(content);
        Widgets.Button back = Widgets.button(I18n.t("back"), Icons.Type.BACK, Widgets.Kind.DARK,
                () -> frame.show(LauncherFrame.Page.SETTINGS));
        return Pages.page(I18n.t("experimental"), null, back, Widgets.scroll(sections));
    }

    private static Widgets.Card section(String title) {
        Widgets.Card card = new Widgets.Card(26) {
            @Override public Dimension getMaximumSize() { return new Dimension(Short.MAX_VALUE, getPreferredSize().height); }
        };
        card.setLayout(new javax.swing.BoxLayout(card, javax.swing.BoxLayout.Y_AXIS));
        card.setBorder(BorderFactory.createEmptyBorder(18, 24, 18, 24));
        card.add(Widgets.text(title, Theme.bold(13f), Theme.text()));
        card.add(Widgets.space(10));
        return card;
    }
    private static void row(JPanel card, String title, JComponent control) {
        JPanel row = new JPanel(new BorderLayout(14, 0));
        row.setOpaque(false);
        row.setAlignmentX(Component.LEFT_ALIGNMENT);
        Widgets.Text label = Widgets.text(title, Theme.medium(12f), Theme.muted());
        label.setPreferredSize(new Dimension(240, 38));
        label.setLabelFor(control);
        row.add(label, BorderLayout.WEST);
        control.setPreferredSize(new Dimension(360, 38));
        row.add(control, BorderLayout.CENTER);
        row.setMaximumSize(new Dimension(860, 38));
        card.add(row);
        card.add(Widgets.space(8));
    }
    private static JPanel chooser(JTextField field, Runnable browse) {
        JPanel panel = new JPanel(new BorderLayout(8, 0));
        panel.setOpaque(false);
        panel.add(field, BorderLayout.CENTER);
        panel.add(Widgets.button(I18n.t("browse"), Icons.Type.FOLDER, Widgets.Kind.DARK, browse).height(38), BorderLayout.EAST);
        return panel;
    }
    private static JSpinner spinner(int initial, int maximum) {
        JSpinner spinner = new JSpinner(new SpinnerNumberModel(initial, 1, maximum, 1));
        spinner.setUI(new BasicSpinnerUI() {
            @Override protected Component createNextButton() { return null; }
            @Override protected Component createPreviousButton() { return null; }
        });
        spinner.setOpaque(false);
        spinner.setBorder(BorderFactory.createEmptyBorder());
        spinner.setToolTipText(I18n.t("ram_hint"));
        spinner.setPreferredSize(new Dimension(58, 36));
        spinner.setMaximumSize(new Dimension(58, 36));
        var text = ((JSpinner.DefaultEditor) spinner.getEditor()).getTextField();
        ((JPanel) spinner.getEditor()).setOpaque(false);
        text.setUI(new BasicFormattedTextFieldUI());
        text.setOpaque(true);
        Color raised = Theme.raised();
        text.setBackground(raised);
        text.setForeground(Theme.text());
        text.setCaretColor(Theme.text());
        text.setSelectionColor(Theme.accent());
        text.setSelectedTextColor(Color.WHITE);
        text.setFont(Theme.semibold(12.5f));
        text.setHorizontalAlignment(JTextField.CENTER);
        text.setBorder(BorderFactory.createEmptyBorder(8, 6, 8, 6));
        return spinner;
    }
}