package com.fourdan.launcher;

import javax.swing.AbstractAction;
import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JDialog;
import javax.swing.JPanel;
import javax.swing.JPasswordField;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.KeyStroke;
import javax.swing.SwingWorker;
import javax.swing.SwingUtilities;
import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.GraphicsDevice;
import java.awt.Point;
import java.awt.event.ActionEvent;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.geom.RoundRectangle2D;
import java.util.Arrays;
import java.util.List;
import java.util.function.BiConsumer;

final class Dialogs {
    private Dialogs() {}

    static final class Modal extends JDialog {
        private static final int WIDTH = 440;
        static final int INNER = WIDTH - 56;

        private final LauncherFrame frame;
        final JPanel body = Widgets.column();

        Modal(LauncherFrame frame, String title) {
            super(frame, title, true);
            this.frame = frame;
            setUndecorated(true);
            setDefaultCloseOperation(DISPOSE_ON_CLOSE);

            JPanel root = new JPanel(new BorderLayout(0, 16));
            root.setBackground(Theme.solid());
            root.setBorder(BorderFactory.createCompoundBorder(BorderFactory.createLineBorder(Theme.raised()),
                    BorderFactory.createEmptyBorder(18, 27, 24, 27)));

            JPanel header = new JPanel(new BorderLayout(12, 0));
            header.setOpaque(false);
            header.add(Widgets.text(title, Theme.bold(17f), Theme.text()), BorderLayout.CENTER);
            Widgets.Button close = Widgets.button(null, Icons.Type.CLOSE, Widgets.Kind.GHOST, this::dispose);
            close.height(30).iconSize(13);
            close.setFocusable(false); // Escape closes; initial focus belongs to the form
            close.getAccessibleContext().setAccessibleName(I18n.t("close"));
            header.add(close, BorderLayout.EAST);
            MouseAdapter drag = new MouseAdapter() {
                private Point offset;
                @Override public void mousePressed(MouseEvent e) { offset = e.getPoint(); }
                @Override public void mouseDragged(MouseEvent e) {
                    Point screen = e.getLocationOnScreen();
                    setLocation(screen.x - offset.x - 28, screen.y - offset.y - 19);
                }
            };
            header.addMouseListener(drag);
            header.addMouseMotionListener(drag);
            root.add(header, BorderLayout.NORTH);
            root.add(body, BorderLayout.CENTER);
            setContentPane(root);

            getRootPane().getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW)
                    .put(KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0), "close");
            getRootPane().getActionMap().put("close", new AbstractAction() {
                @Override public void actionPerformed(ActionEvent e) { dispose(); }
            });
        }

        void actions(Component left, Component... buttons) {
            JPanel row = Widgets.row(0);
            if (left != null) row.add(left);
            row.add(Box.createHorizontalGlue());
            for (Component button : buttons) {
                row.add(Box.createHorizontalStrut(8));
                row.add(button);
            }
            row.setMaximumSize(new Dimension(INNER, 44));
            row.setPreferredSize(new Dimension(INNER, 44));
            body.add(Widgets.space(18));
            body.add(row);
        }

        void labelled(String title, JComponent control) {
            control.setPreferredSize(new Dimension(INNER, 40));
            control.setMaximumSize(new Dimension(INNER, 40));
            control.getAccessibleContext().setAccessibleName(title);
            body.add(Widgets.text(title, Theme.semibold(10.5f), Theme.muted()));
            body.add(Widgets.space(6));
            body.add(control);
            body.add(Widgets.space(12));
        }

        void fit() {
            pack();
            setSize(WIDTH, getHeight());
            var configuration = getGraphicsConfiguration();
            GraphicsDevice device = configuration == null ? null : configuration.getDevice();
            if (device != null && device.isWindowTranslucencySupported(GraphicsDevice.WindowTranslucency.PERPIXEL_TRANSPARENT)) {
                setShape(new RoundRectangle2D.Double(0, 0, getWidth(), getHeight(), 24, 24));
            }
        }

        void open() {
            fit();
            setLocationRelativeTo(frame);
            frame.chrome().dim(true);
            var configuration = getGraphicsConfiguration();
            GraphicsDevice device = configuration == null ? null : configuration.getDevice();
            if (device != null && device.isWindowTranslucencySupported(GraphicsDevice.WindowTranslucency.TRANSLUCENT)) {
                setOpacity(0f);
                new Anim(Anim.SHORT, 0, v -> setOpacity((float) v)).to(1);
            }
            try { setVisible(true); }
            finally { frame.chrome().dim(false); }
        }
    }

    private static JTextArea message(String text) {
        return Widgets.paragraph(text, Theme.medium(12f), Theme.muted(), Modal.INNER);
    }

    static void message(LauncherFrame frame, String title, String text) {
        Modal modal = new Modal(frame, title);
        JTextArea area = message(text);
        if (area.getPreferredSize().height > 260) {
            var scroll = Widgets.scroll(area);
            scroll.setPreferredSize(new Dimension(Modal.INNER, 260));
            scroll.setMaximumSize(new Dimension(Modal.INNER, 260));
            scroll.setAlignmentX(Component.LEFT_ALIGNMENT);
            modal.body.add(scroll);
        } else {
            modal.body.add(area);
        }
        Widgets.Button ok = Widgets.button(I18n.t("ok"), null, Widgets.Kind.PRIMARY, modal::dispose);
        modal.actions(null, ok);
        modal.getRootPane().setDefaultButton(ok);
        modal.open();
    }

    static boolean confirm(LauncherFrame frame, String title, String text, String yes) {
        Modal modal = new Modal(frame, title);
        modal.body.add(message(text));
        boolean[] result = {false};
        modal.actions(null,
                Widgets.button(I18n.t("cancel"), null, Widgets.Kind.DARK, modal::dispose),
                Widgets.button(yes, null, Widgets.Kind.PRIMARY, () -> { result[0] = true; modal.dispose(); }));
        modal.open();
        return result[0];
    }

    static String bugReport(LauncherFrame frame) {
        Modal modal = new Modal(frame, I18n.t("bug_title"));
        modal.body.add(message(I18n.t("bug_msg")));
        modal.body.add(Widgets.space(12));
        javax.swing.JTextArea text = new javax.swing.JTextArea();
        text.setUI(new javax.swing.plaf.basic.BasicTextAreaUI());
        text.setLineWrap(true);
        text.setWrapStyleWord(true);
        text.setFont(Theme.medium(12.5f));
        text.setBackground(Theme.raised());
        text.setForeground(Theme.text());
        text.setCaretColor(Theme.text());
        text.setSelectionColor(Theme.accent());
        text.setSelectedTextColor(java.awt.Color.WHITE);
        text.setBorder(BorderFactory.createEmptyBorder(10, 12, 10, 12));
        text.getAccessibleContext().setAccessibleName(I18n.t("bug_title"));
        javax.swing.JScrollPane scroll = Widgets.scroll(text);
        scroll.setAlignmentX(Component.LEFT_ALIGNMENT);
        scroll.setPreferredSize(new Dimension(Modal.INNER, 140));
        scroll.setMaximumSize(new Dimension(Modal.INNER, 140));
        scroll.setOpaque(true);
        scroll.setBackground(Theme.raised());
        scroll.getViewport().setOpaque(true);
        scroll.getViewport().setBackground(Theme.raised());
        modal.body.add(scroll);
        String[] result = {null};
        Widgets.Button save = Widgets.button(I18n.t("bug_save"), Icons.Type.CHECK, Widgets.Kind.PRIMARY, () -> {
            if (text.getText().isBlank()) { text.requestFocusInWindow(); return; }
            result[0] = text.getText();
            modal.dispose();
        });
        modal.actions(null, Widgets.button(I18n.t("cancel"), null, Widgets.Kind.DARK, modal::dispose), save);
        modal.addWindowListener(new java.awt.event.WindowAdapter() {
            @Override public void windowOpened(java.awt.event.WindowEvent e) { text.requestFocusInWindow(); }
        });
        modal.open();
        return result[0];
    }

    private static String input(LauncherFrame frame, String title, String text) {
        Modal modal = new Modal(frame, title);
        modal.body.add(message(text));
        modal.body.add(Widgets.space(12));
        JTextField field = Widgets.field("");
        field.setPreferredSize(new Dimension(Modal.INNER, 40));
        field.setMaximumSize(new Dimension(Modal.INNER, 40));
        modal.body.add(field);
        String[] result = {null};
        Widgets.Button ok = Widgets.button(I18n.t("ok"), null, Widgets.Kind.PRIMARY, () -> { result[0] = field.getText(); modal.dispose(); });
        modal.actions(null, Widgets.button(I18n.t("cancel"), null, Widgets.Kind.DARK, modal::dispose), ok);
        modal.getRootPane().setDefaultButton(ok);
        modal.open();
        return result[0];
    }

    static void newBuild(LauncherFrame frame, List<MinecraftService.VersionEntry> versions,
                         java.util.concurrent.CompletableFuture<java.util.Set<String>> fabricVersions,
                         java.util.concurrent.CompletableFuture<java.util.Map<String, String>> forgeVersions,
                         java.util.concurrent.CompletableFuture<java.util.Map<String, String>> optifineVersions) {
        Modal modal = new Modal(frame, I18n.t(frame.picking != null ? "pick_title" : "new_build"));
        JTextField name = Widgets.field("Classic");
        if (frame.picking == null) modal.labelled(I18n.t("name"), name);
        JComboBox<MinecraftService.VersionEntry> version = Widgets.combo(versions.toArray(MinecraftService.VersionEntry[]::new));
        boolean showVersionSelection = shouldShowVersionSelection(frame.picking != null, frame.data().mode);
        if (showVersionSelection) {
            // In the version-mode launch picker the Minecraft version is already fixed;
            // only the loader is a user choice. Other modes keep the searchable picker.
            JTextField search = Widgets.field("");
            search.getAccessibleContext().setAccessibleName(I18n.t("version_search"));
            modal.labelled(I18n.t("version_search"), search);
            var found = new javax.swing.DefaultListModel<MinecraftService.VersionEntry>();
            var list = new javax.swing.JList<>(found);
            list.setBackground(Theme.raised());
            list.setForeground(Theme.text());
            list.setSelectionBackground(Theme.accent());
            list.setSelectionForeground(java.awt.Color.WHITE);
            list.setFont(Theme.medium(12f));
            list.setFixedCellHeight(24);
            ((javax.swing.JLabel) list.getCellRenderer()).setBorder(null);
            list.setBorder(javax.swing.BorderFactory.createEmptyBorder(4, 8, 4, 8));
            Runnable filter = () -> {
                String typed = search.getText().trim().toLowerCase(java.util.Locale.ROOT);
                found.clear();
                for (var entry : versions) if (entry.id().toLowerCase(java.util.Locale.ROOT).contains(typed)) found.addElement(entry);
                if (!found.isEmpty()) {
                    // The exact version first if it exists, otherwise the newest match.
                    int best = 0;
                    for (int i = 0; i < found.size(); i++) if (found.get(i).id().equalsIgnoreCase(typed)) best = i;
                    list.setSelectedIndex(best);
                    list.ensureIndexIsVisible(best);
                }
            };
            list.addListSelectionListener(e -> { if (list.getSelectedValue() != null) version.setSelectedItem(list.getSelectedValue()); });
            search.getDocument().addDocumentListener(new javax.swing.event.DocumentListener() {
                public void insertUpdate(javax.swing.event.DocumentEvent e) { filter.run(); }
                public void removeUpdate(javax.swing.event.DocumentEvent e) { filter.run(); }
                public void changedUpdate(javax.swing.event.DocumentEvent e) { }
            });
            var scroll = Widgets.scroll(list);
            scroll.setAlignmentX(Component.LEFT_ALIGNMENT);
            scroll.setPreferredSize(new Dimension(Modal.INNER, 124));
            scroll.setMaximumSize(new Dimension(Modal.INNER, 124));
            modal.body.add(scroll);
            modal.body.add(Widgets.space(12));
            filter.run();
        }
        JComboBox<String> loader = Widgets.combo(LOADERS.clone());
        // One entry per version: the loader is chosen at launch, not when the entry is added.
        boolean chooseLoader = frame.picking != null || frame.data().mode != 1;
        if (chooseLoader) modal.labelled(I18n.t("loader"), loader);
        JTextArea note = message(I18n.t("loader_auto"));
        if (chooseLoader) modal.body.add(note);
        Widgets.Text state = Widgets.text(" ", Theme.semibold(11.5f), Theme.muted());
        if (frame.picking != null) modal.body.add(state);

        LoaderLists lists = new LoaderLists();
        Runnable refreshAvailability = lockMissingLoaders(modal, version, loader, note, lists);
        observeList(modal, fabricVersions, (value, error) -> {
            lists.fabric = error == null ? value : null;
            refreshAvailability.run();
        });
        observeList(modal, forgeVersions, (value, error) -> {
            lists.forge = error == null ? value : null;
            lists.forgeDone = true;
            refreshAvailability.run();
        });
        observeList(modal, optifineVersions, (value, error) -> {
            lists.optifine = error == null ? value : null;
            lists.optifineDone = true;
            refreshAvailability.run();
        });

        Widgets.Button create = new Widgets.Button(I18n.t(frame.picking != null ? "play" : "create_build"), Icons.Type.PLUS, Widgets.Kind.PRIMARY);
        create.addActionListener(e -> {
            MinecraftService.VersionEntry selected = (MinecraftService.VersionEntry) version.getSelectedItem();
            if (selected == null) return;
            create.setEnabled(false);
            String kind = LOADERS[Math.max(0, loader.getSelectedIndex())].toLowerCase(java.util.Locale.ROOT);
            var builds = "forge".equals(kind) ? lists.forge : "optifine".equals(kind) ? lists.optifine : null;
            frame.createBuild(name.getText(), selected, kind, builds == null ? null : builds.get(selected.id()),
                    modal::isDisplayable, modal::dispose, () -> create.setEnabled(true));
        });
        if (frame.picking != null) {
            // Which loaders of this version are already on disk.
            var base = loader.getRenderer();
            loader.setRenderer((options, value, index, selected, focus) -> {
                Component cell = base.getListCellRendererComponent(options, value, index, selected, focus);
                var picked = (MinecraftService.VersionEntry) version.getSelectedItem();
                if (picked != null && cell instanceof javax.swing.JLabel label && label.getText().equals(value)) {
                    label.setText(value + "  ·  " + I18n.t(frame.downloaded(picked.id(), value) ? "dl_yes" : "dl_no"));
                }
                return cell;
            });
            Runnable show = () -> {
                var picked = (MinecraftService.VersionEntry) version.getSelectedItem();
                if (picked == null) return;
                boolean here = frame.downloaded(picked.id(), (String) loader.getSelectedItem());
                state.setText(picked.id() + " " + loader.getSelectedItem() + ": " + I18n.t(here ? "dl_yes" : "dl_no"));
                create.setText(I18n.t(here ? "play" : "download"));
                loader.repaint();
            };
            version.addActionListener(e -> show.run());
            loader.addActionListener(e -> show.run());
            show.run();
        }
        modal.actions(null, Widgets.button(I18n.t("cancel"), null, Widgets.Kind.DARK, modal::dispose), create);
        modal.getRootPane().setDefaultButton(create);
        modal.open();
    }

    static boolean shouldShowVersionSelection(boolean launchPicker, int mode) {
        return !(launchPicker && mode == 1);
    }

    private static final String[] LOADERS = {"Vanilla", "Fabric", "Forge", "OptiFine"};

    private static final class LoaderLists {
        java.util.Set<String> fabric;
        java.util.Map<String, String> forge;
        java.util.Map<String, String> optifine;
        boolean forgeDone;
        boolean optifineDone;
    }

    private static <T> void observeList(Modal modal, java.util.concurrent.CompletableFuture<T> future,
                                        BiConsumer<T, Throwable> completed) {
        if (future == null) return;
        future.whenComplete((value, error) -> SwingUtilities.invokeLater(() -> {
            if (modal.isDisplayable()) completed.accept(value, error);
        }));
    }

    private static Runnable lockMissingLoaders(Modal modal, JComboBox<MinecraftService.VersionEntry> version,
                                                JComboBox<String> loader, JTextArea note, LoaderLists lists) {
        java.util.Set<String> off = new java.util.HashSet<>();
        java.util.Set<String> unknown = new java.util.HashSet<>();
        loader.setModel(new javax.swing.DefaultComboBoxModel<>(LOADERS.clone()) {
            @Override public void setSelectedItem(Object item) {
                if (!off.contains(item)) super.setSelectedItem(item);
            }
        });
        var plain = loader.getRenderer();
        loader.setRenderer((list, value, index, selected, focus) -> {
            boolean blocked = off.contains(value);
            Component cell = plain.getListCellRendererComponent(list, value, index, selected && !blocked, focus);
            if (blocked && cell instanceof javax.swing.JLabel label) {
                boolean pending = "Forge".equals(value) && !lists.forgeDone
                        || "OptiFine".equals(value) && !lists.optifineDone;
                String key = unknown.contains(value) ? (pending ? "loader_checking" : "loader_unknown") : "loader_off";
                label.setText(I18n.f(key, value));
                label.setForeground(Theme.faint());
            }
            return cell;
        });
        Runnable check = () -> {
            var picked = (MinecraftService.VersionEntry) version.getSelectedItem();
            off.clear();
            unknown.clear();
            if (lists.forge == null) unknown.add("Forge");
            if (lists.optifine == null) unknown.add("OptiFine");
            off.addAll(unknown);
            java.util.List<String> missing = new java.util.ArrayList<>();
            if (picked != null) {
                if (lists.fabric != null && !lists.fabric.contains(picked.id())) missing.add("Fabric");
                if (lists.forge != null && !lists.forge.containsKey(picked.id())) missing.add("Forge");
                if (lists.optifine != null && !lists.optifine.containsKey(picked.id())) missing.add("OptiFine");
            }
            off.addAll(missing);
            if (off.contains(loader.getSelectedItem())) loader.setSelectedIndex(0);
            note.setText(missing.isEmpty() ? I18n.t("loader_auto")
                    : I18n.f("loaders_missing", picked.id(), String.join(", ", missing)));
            modal.fit();
        };
        version.addActionListener(e -> check.run());
        check.run();
        return check;
    }

    static void localLogin(LauncherFrame frame) {
        LauncherData data = frame.data();
        boolean initial = data.accounts.isEmpty();
        Modal modal = new Modal(frame, I18n.t("account_title"));
        Widgets.Text subtitle = Widgets.text(I18n.t(initial ? "create_sub" : "login_sub"), Theme.medium(12f), Theme.muted());
        modal.body.add(subtitle);
        modal.body.add(Widgets.space(16));

        JTextField username = Widgets.field("");
        JPasswordField password = Widgets.password();
        JPasswordField repeat = Widgets.password();
        modal.labelled(I18n.t("username"), username);
        modal.labelled(I18n.t("password"), password);
        JPanel repeatBox = Widgets.column();
        repeat.setPreferredSize(new Dimension(Modal.INNER, 40));
        repeat.setMaximumSize(new Dimension(Modal.INNER, 40));
        repeat.getAccessibleContext().setAccessibleName(I18n.t("repeat"));
        repeatBox.add(Widgets.text(I18n.t("repeat"), Theme.semibold(10.5f), Theme.muted()));
        repeatBox.add(Widgets.space(6));
        repeatBox.add(repeat);
        repeatBox.add(Widgets.space(12));
        repeatBox.setVisible(initial);
        modal.body.add(repeatBox);
        JPanel errorBox = Widgets.column();
        modal.body.add(errorBox);

        boolean[] registering = {initial};
        Widgets.Button submit = new Widgets.Button(I18n.t(initial ? "register" : "login"), null, Widgets.Kind.PRIMARY);
        Widgets.Button mode = new Widgets.Button(I18n.t(initial ? "have_profile" : "need_profile"), null, Widgets.Kind.GHOST);
        mode.setFont(Theme.semibold(10.5f));
        mode.setVisible(!data.accounts.isEmpty());
        mode.addActionListener(e -> {
            registering[0] = !registering[0];
            repeatBox.setVisible(registering[0]);
            errorBox.removeAll();
            subtitle.setText(I18n.t(registering[0] ? "create_sub" : "login_sub"));
            submit.setText(I18n.t(registering[0] ? "register" : "login"));
            mode.setText(I18n.t(registering[0] ? "have_profile" : "need_profile"));
            modal.fit();
        });
        submit.addActionListener(e -> {
            char[] pass = password.getPassword();
            char[] again = repeat.getPassword();
            try {
                LauncherData.Account account = registering[0]
                        ? data.register(username.getText(), pass, again)
                        : data.login(username.getText(), pass);
                modal.dispose();
                frame.signedIn(account);
            } catch (Exception ex) {
                errorBox.removeAll();
                errorBox.add(Widgets.paragraph(ex.getMessage(), Theme.medium(11.5f), Theme.danger(), Modal.INNER));
                modal.fit();
            } finally {
                Arrays.fill(pass, '\0');
                Arrays.fill(again, '\0');
            }
        });
        modal.actions(mode, submit);
        modal.getRootPane().setDefaultButton(submit);
        modal.open();
    }

    static void elyLogin(LauncherFrame frame, ElyByService elyBy, BiConsumer<Modal, MinecraftService.ElySession> connected) {
        Modal modal = new Modal(frame, I18n.t("ely_auth"));
        modal.body.add(message(I18n.t("ely_note")));
        modal.body.add(Widgets.space(16));
        JTextField username = Widgets.field("");
        JPasswordField password = Widgets.password();
        modal.labelled(I18n.t("ely_user"), username);
        modal.labelled(I18n.t("password"), password);
        JPanel status = Widgets.column();
        modal.body.add(status);

        Widgets.Button connect = new Widgets.Button(I18n.t("connect"), null, Widgets.Kind.PRIMARY);
        connect.addActionListener(e -> {
            connect.setEnabled(false);
            status(modal, status, I18n.t("connecting"), false);
            authenticate(frame, elyBy, username.getText(), password.getPassword(), "", modal, connect, status, connected);
        });
        modal.actions(null, Widgets.button(I18n.t("cancel"), null, Widgets.Kind.DARK, modal::dispose), connect);
        modal.getRootPane().setDefaultButton(connect);
        modal.open();
    }

    private static void status(Modal modal, JPanel holder, String text, boolean error) {
        holder.removeAll();
        holder.add(Widgets.paragraph(text, Theme.medium(11.5f), error ? Theme.danger() : Theme.muted(), Modal.INNER));
        modal.fit();
    }

    private static void authenticate(LauncherFrame frame, ElyByService elyBy, String username, char[] password, String totp,
                                     Modal modal, Widgets.Button button, JPanel status,
                                     BiConsumer<Modal, MinecraftService.ElySession> connected) {
        new SwingWorker<MinecraftService.ElySession, Void>() {
            @Override protected MinecraftService.ElySession doInBackground() throws Exception {
                return elyBy.authenticate(username, password, totp);
            }
            @Override protected void done() {
                if (!modal.isDisplayable()) {
                    Arrays.fill(password, '\0');
                    return;
                }
                try {
                    MinecraftService.ElySession session = get();
                    Arrays.fill(password, '\0');
                    if (modal.isDisplayable()) connected.accept(modal, session);
                } catch (Exception ex) {
                    Throwable cause = ex.getCause() == null ? ex : ex.getCause();
                    if (cause instanceof ElyByService.TwoFactorRequired && modal.isDisplayable()) {
                        String code = input(frame, I18n.t("tfa_title"), I18n.t("tfa_msg"));
                        if (code != null && !code.isBlank() && modal.isDisplayable()) {
                            char[] secondPass = password.clone();
                            Arrays.fill(password, '\0');
                            authenticate(frame, elyBy, username, secondPass, code.trim(), modal, button, status, connected);
                            return;
                        }
                        Arrays.fill(password, '\0');
                        if (!modal.isDisplayable()) return;
                        status(modal, status, "Two-factor authentication was cancelled. Try again to connect.", true);
                        button.setEnabled(true);
                        return;
                    }
                    Arrays.fill(password, '\0');
                    if (modal.isDisplayable()) {
                        status(modal, status, LauncherFrame.rootMessage(ex), true);
                        button.setEnabled(true);
                    }
                }
            }
        }.execute();
    }
}
