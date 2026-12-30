package com.fourdan.launcher;

import javax.swing.BorderFactory;
import javax.swing.JFrame;
import javax.swing.JPanel;
import javax.swing.JTextArea;
import javax.swing.SwingUtilities;
import javax.swing.SwingWorker;
import javax.swing.Timer;
import javax.swing.plaf.basic.BasicTextAreaUI;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Desktop;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.awt.image.BufferedImage;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.TimeUnit;

final class LauncherFrame extends JFrame {
    enum Page { HOME, BUILDS, DETAIL, MODS, PROFILE, SETTINGS, CONSOLE, EXPERIMENTAL }

    static final String DISCORD_APPLICATION_ID = "1586092930349932757";

    static final String WEBSITE_URL = "";
    static final String VK_URL = "";

    private static final int CONSOLE_LIMIT = 200_000;
    private static final int WINDOW_RISE = 16;

    private final LauncherData data = new LauncherData();
    private final MinecraftService minecraft = new MinecraftService(data);
    private final ElyByService elyBy = new ElyByService();
    private final DiscordPresence discord = new DiscordPresence(msg -> appendLog("Discord IPC: " + msg));
    private final JTextArea consoleOutput = new JTextArea();
    private final Chrome chrome;

    private LauncherData.Account account;
    private MinecraftService.ElySession elySession;
    private volatile Process gameProcess;
    private volatile boolean gameRunning;
    private boolean launching;
    private boolean elyRefreshPending;
    private String runningVersion = "";

    private Page page = Page.HOME;
    private Page modsOrigin = Page.DETAIL;
    private Backdrop backdrop;
    private Sidebar sidebar;
    private TopBar topBar;
    private Stage content;
    private String shownKey = "";
    private JPanel settingsPage;
    private Timer messageTimer;
    private String progressTitle = "";
    private String progressDetail = "";
    private double progressValue;
    // Use real elapsed time for this animation. Capping progress per timer tick made
    // it lag behind whenever the EDT was busy.
    private final Anim windowAnim = new Anim(Anim.PAGE, 0, this::windowFrame);
    private java.awt.Point windowHome;
    private boolean closing;
    private boolean minimized;
    private boolean restoring;
    private String builtLook = "";
    private int chosenZoom;
    private boolean restart;
    private java.awt.image.BufferedImage skinHead;
    private String skinName = "";

    LauncherFrame() {
        super("4Dan Launcher");
        data.load();
        account = data.rememberedAccount();
        try {
            elySession = ElySessionStore.load(data.root);
        } catch (Exception ex) {
            System.err.println("Could not restore Ely.by session: " + ex.getMessage());
        }
        I18n.use(data.language);
        Theme.apply(data.theme, data.accent);
        setUndecorated(true);
        setDefaultCloseOperation(DO_NOTHING_ON_CLOSE);
        setMinimumSize(new Dimension(980, 640));
        chosenZoom = data.zoom;
        java.awt.Rectangle usable = java.awt.GraphicsEnvironment.getLocalGraphicsEnvironment().getMaximumWindowBounds();
        setSize(Math.max(980, Math.min(1160, usable.width)), Math.max(640, Math.min(740, usable.height)));
        setLocationRelativeTo(null);
        addWindowListener(new WindowAdapter() {
            @Override public void windowClosing(WindowEvent e) { closeLauncher(); }

            @Override public void windowIconified(WindowEvent e) {
                if (closing) return;
                // The OS/taskbar can minimize the frame without using smoothMinimize().
                // Store its position and make it transparent while it is still iconified,
                // so the native window cannot flash at full opacity on the next restore.
                if (!minimized) windowHome = getLocation();
                minimized = true;
                if (canFade()) windowAnim.set(0);
            }

            @Override public void windowDeiconified(WindowEvent e) {
                animateRestore();
            }
        });
        consoleOutput.setUI(new BasicTextAreaUI());
        consoleOutput.setOpaque(false);
        consoleOutput.setEditable(false);
        consoleOutput.setLineWrap(true);
        consoleOutput.setWrapStyleWord(true);
        consoleOutput.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 12));
        consoleOutput.setBorder(BorderFactory.createEmptyBorder(4, 6, 4, 6));
        chrome = new Chrome(this);
        setGlassPane(chrome);
        chrome.setVisible(true);
        buildWindow();
    }

    void showLauncher() {
        if (!canFade()) {
            setVisible(true);
            SwingUtilities.invokeLater(this::afterShown);
            return;
        }
        windowHome = getLocation();
        windowAnim.set(0);
        setVisible(true);
        chrome.holdSnow(true);
        SwingUtilities.invokeLater(() -> {
            getRootPane().paintImmediately(0, 0, getRootPane().getWidth(), getRootPane().getHeight());
            // A short pause lets the system put the window on screen before it starts to move.
            Timer start = new Timer(60, e -> {
                if (!closing) windowAnim.to(1, () -> SwingUtilities.invokeLater(this::afterShown));
            });
            start.setRepeats(false);
            start.start();
        });
    }

    private void afterShown() {
        chrome.holdSnow(false);
        updateSkinHead();
        backdrop.requestFocusInWindow();
        if (account == null) switchProfile();
        if (account != null && data.builds.isEmpty()) createDefaultBuildFromLatest();
        refreshSavedElySession();
    }

    private boolean canFade() {
        return getGraphicsConfiguration().getDevice()
                .isWindowTranslucencySupported(java.awt.GraphicsDevice.WindowTranslucency.TRANSLUCENT);
    }

    /**
     * Restore only on WINDOW_DEICONIFIED. WINDOW_ACTIVATED can arrive before the
     * native restore is complete and caused the old animation to race the window
     * manager. The frame is already transparent from windowIconified(), so this
     * starts the fade before its first restored paint.
     */
    private void animateRestore() {
        if (closing || !minimized) return;
        minimized = false;
        if (!canFade()) {
            restoring = false;
            return;
        }

        restoring = true;
        windowAnim.set(0);
        windowAnim.to(1, () -> restoring = false);
    }

    private void windowFrame(double value) {
        setOpacity((float) value);
        // Moving a heavyweight native window on every timer tick causes visible
        // judder on some desktops. Keep restore in-place; retain the rise effect
        // for the launch, custom minimize, and close transitions.
        if (windowHome != null && !restoring && getExtendedState() == NORMAL) {
            setLocation(windowHome.x, windowHome.y + (int) Math.round((1 - value) * WINDOW_RISE));
        }
    }

    private void buildWindow() {
        Theme.apply(data.theme, data.accent);
        Widgets.installTooltips();
        setIconImage(createIcon());
        settingsPage = null;
        backdrop = new Backdrop(data.customWallpaper);
        backdrop.setLayout(new BorderLayout());
        backdrop.setFocusable(true);
        chrome.installDrag(backdrop);
        sidebar = new Sidebar(this);
        sidebar.setPreferredSize(new Dimension(Sidebar.WIDTH, 0));
        topBar = new TopBar(this);
        topBar.setPreferredSize(new Dimension(0, TopBar.HEIGHT));
        content = new Stage();
        shownKey = "";
        JPanel main = new JPanel(new BorderLayout());
        main.setOpaque(false);
        main.add(topBar, BorderLayout.NORTH);
        main.add(content, BorderLayout.CENTER);
        backdrop.add(sidebar, BorderLayout.WEST);
        backdrop.add(main, BorderLayout.CENTER);
        setContentPane(backdrop);
        chrome.setSnow(data.snow);
        refresh();
        restoreActivity();
        revalidate();
        repaint();
        builtLook = look();
    }

    /** The settings that change how the window looks. */
    private String look() {
        return String.join("|", data.language, data.theme, data.accent, data.customWallpaper);
    }

    void closeMods() { show(modsOrigin); }

    void show(Page target) {
        for (java.awt.Component c : getLayeredPane().getComponentsInLayer(javax.swing.JLayeredPane.POPUP_LAYER)) {
            if (c instanceof Widgets.Popup popup) popup.closePopup();
        }
        if (target == Page.MODS && page != Page.MODS) modsOrigin = page;
        page = target;
        refresh();
    }

    private void refresh() {
        LauncherData.Build build = currentBuild();
        if (build == null && (page == Page.DETAIL || page == Page.MODS)) page = Page.BUILDS;
        String key = page + (build != null && (page == Page.HOME || page == Page.DETAIL || page == Page.MODS) ? build.id : "");
        boolean moved = !shownKey.isEmpty() && !shownKey.equals(key);
        shownKey = key;
        java.awt.image.BufferedImage old = moved ? Stage.snapshot(content) : null;
        JPanel view = switch (page) {
            case HOME -> new HeroPage(this, build, false);
            case DETAIL -> new HeroPage(this, build, true);
            case BUILDS -> Pages.builds(this);
            case MODS -> Pages.mods(this, build);
            case PROFILE -> Pages.profile(this);
            case CONSOLE -> Pages.console(this, consoleOutput);
            case EXPERIMENTAL -> SettingsPage.experimental(this);
            case SETTINGS -> settingsPage != null ? settingsPage : (settingsPage = SettingsPage.create(this));
        };
        backdrop.setFocused(page == Page.HOME || page == Page.DETAIL);
        sidebar.setActive(page);
        topBar.refresh();
        java.awt.Component focused = getFocusOwner();
        if (focused != null && SwingUtilities.isDescendingFrom(focused, content)) backdrop.requestFocusInWindow();
        content.removeAll();
        content.add(view, BorderLayout.CENTER);
        content.revalidate();
        content.validate();
        if (moved) content.play(old);
        repaint();
    }

    void applySettings() {
        data.saveSettings();
        I18n.use(data.language);
        // Saving memory, Java or toggles leaves the screen alone.
        if (!look().equals(builtLook)) buildWindow();
        chrome.setSnow(data.snow);
        setStatus(I18n.t("saved"));
        if (data.zoom != chosenZoom) {
            chosenZoom = data.zoom;
            offerRestart();
        }
    }

    private void offerRestart() {
        if (!Zoom.supported() || Zoom.fit(data.zoom) == Zoom.applied()) return;
        if (launching || gameRunning) {
            setStatus(I18n.t("zoom_later"));
        } else if (Dialogs.confirm(this, I18n.t("zoom_title"), I18n.t("zoom_msg"), I18n.t("zoom_yes"))) {
            restart = true;
            closeLauncher();
        }
    }

    void setHideConsole(boolean hide) {
        data.hideConsole = hide;
        data.saveSettings();
        sidebar.showConsole(!hide);
    }

    java.awt.image.BufferedImage skinHead() { return skinHead; }

    /** Shows the Ely.by skin's head as the profile picture, or the usual one without Ely.by. */
    private void updateSkinHead() {
        String name = elyName() == null ? "" : elyName();
        if (!name.equals(skinName)) {
            skinName = name;
            skinHead = name.isBlank() ? null : SkinHead.saved(data.cacheDir, name);
            repaint();
        }
        if (name.isBlank()) return;
        new SwingWorker<java.awt.image.BufferedImage, Void>() {
            @Override protected java.awt.image.BufferedImage doInBackground() throws Exception {
                return SkinHead.download(data.cacheDir, name);
            }
            @Override protected void done() {
                if (!name.equals(skinName)) return;
                try {
                    skinHead = get();
                    repaint();
                } catch (Exception ex) {
                    appendLog("Could not load the Ely.by skin: " + rootMessage(ex));
                }
            }
        }.execute();
    }

    void reportBug() {
        String description = Dialogs.bugReport(this);
        if (description == null) return;
        try {
            Path file = BugReport.write(data, description, consoleOutput.getText());
            Dialogs.message(this, I18n.t("bug_saved_title"), I18n.f("bug_saved", file.toString()));
            openFolder(file.getParent());
        } catch (Exception ex) { showError(I18n.t("bug_fail"), ex.getMessage()); }
    }

    LauncherData data() { return data; }
    Chrome chrome() { return chrome; }
    LauncherData.Account account() { return account; }
    List<LauncherData.Build> builds() { return data.builds; }
    boolean launching() { return launching; }
    boolean running() { return gameRunning; }
    boolean elyLinked() { return elySession != null; }
    String elyName() { return elySession == null ? "" : elySession.username(); }

    private LauncherData.Build currentBuild() {
        for (LauncherData.Build build : data.builds) if (build.id.equals(data.selectedBuildId)) return build;
        return data.builds.isEmpty() ? null : data.builds.get(0);
    }

    void selectBuild(LauncherData.Build build) {
        data.selectedBuildId = build.id;
        data.saveCache();
        refresh();
    }

    void openBuild(LauncherData.Build build) {
        page = Page.DETAIL;
        selectBuild(build);
    }

    void playBuild(LauncherData.Build build) {
        if (launching || gameRunning) { setStatus(I18n.t("already_running")); return; }
        openBuild(build);
        startGame();
    }

    private void createDefaultBuildFromLatest() {
        setStatus(I18n.t("checking_latest"));
        new SwingWorker<String, Void>() {
            @Override protected String doInBackground() throws Exception { return minecraft.latestRelease(); }
            @Override protected void done() {
                try {
                    String version = get();
                    if (version.isBlank() || !data.builds.isEmpty()) return;
                    LauncherData.Build build = new LauncherData.Build();
                    build.name = "Classic";
                    build.minecraftVersion = version;
                    data.builds.add(build);
                    data.selectedBuildId = build.id;
                    data.saveBuilds();
                    refresh();
                    setStatus(I18n.f("added_latest", version));
                } catch (Exception ex) {
                    setStatus(I18n.t("version_fail"));
                    appendLog("Version manifest error: " + rootMessage(ex));
                }
            }
        }.execute();
    }

    void addBuild() {
        if (account == null) { switchProfile(); return; }
        setStatus(I18n.t("loading_versions"));
        new SwingWorker<List<MinecraftService.VersionEntry>, Void>() {
            private java.util.Set<String> fabricVersions; // null if Fabric could not be asked
            @Override protected List<MinecraftService.VersionEntry> doInBackground() throws Exception {
                var fabric = java.util.concurrent.CompletableFuture.supplyAsync(() -> {
                    try { return minecraft.fabricGameVersions(); }
                    catch (Exception ex) { appendLog("Fabric version list error: " + rootMessage(ex)); return null; }
                });
                List<MinecraftService.VersionEntry> versions = minecraft.versions(true);
                try { fabricVersions = fabric.get(6, java.util.concurrent.TimeUnit.SECONDS); }
                catch (java.util.concurrent.TimeoutException ex) { appendLog("Fabric version list is slow to answer."); }
                return versions;
            }
            @Override protected void done() {
                try {
                    List<MinecraftService.VersionEntry> versions = get();
                    clearStatus();
                    Dialogs.newBuild(LauncherFrame.this, versions, fabricVersions);
                } catch (Exception ex) {
                    clearStatus();
                    showError(I18n.t("versions_fail_title"), rootMessage(ex));
                }
            }
        }.execute();
    }

    void createBuild(String name, MinecraftService.VersionEntry selected, boolean fabric, Runnable created, Runnable failed) {
        setStatus(I18n.t("creating"));
        new SwingWorker<LauncherData.Build, Void>() {
            @Override protected LauncherData.Build doInBackground() throws Exception {
                LauncherData.Build build = new LauncherData.Build();
                build.name = name.isBlank() ? selected.id() : name.trim();
                build.minecraftVersion = selected.id();
                build.loader = fabric ? "fabric" : "vanilla";
                if (fabric) build.loaderVersion = minecraft.latestFabricLoader(build.minecraftVersion);
                return build;
            }
            @Override protected void done() {
                try {
                    LauncherData.Build build = get();
                    data.builds.add(build);
                    data.selectedBuildId = build.id;
                    data.saveBuilds();
                    created.run();
                    refresh();
                    setStatus(I18n.f("created", build.displayName()));
                } catch (Exception ex) {
                    failed.run();
                    clearStatus();
                    showError(I18n.t("create_fail_title"), rootMessage(ex));
                }
            }
        }.execute();
    }

    void removeBuild(LauncherData.Build build) {
        if (!Dialogs.confirm(this, I18n.t("remove_build"), I18n.f("remove_msg", build.name), I18n.t("remove"))) return;
        data.builds.remove(build);
        if (data.selectedBuildId.equals(build.id)) data.selectedBuildId = data.builds.isEmpty() ? "" : data.builds.get(0).id;
        data.saveBuilds();
        if (page == Page.DETAIL || page == Page.MODS) page = Page.BUILDS;
        refresh();
    }

    void switchProfile() { Dialogs.localLogin(this); }

    void signOut() {
        account = null;
        data.rememberAccount(null);
        refresh();
        setStatus(I18n.t("signed_out"));
    }

    void resetSettings() {
        if (!Dialogs.confirm(this, I18n.t("reset_title"), I18n.t("reset_msg"), I18n.t("reset_yes"))) return;
        data.resetSettings();
        builtLook = ""; // the form must show the defaults
        applySettings();
    }

    void signedIn(LauncherData.Account signedIn) {
        account = signedIn;
        data.rememberAccount(account);
        refresh();
        setStatus(I18n.f("signed_in", account.username));
        if (data.builds.isEmpty()) createDefaultBuildFromLatest();
    }

    void connectEly() {
        Dialogs.elyLogin(this, elyBy, (dialog, session) -> {
            elySession = session;
            boolean saved = false;
            try { saved = ElySessionStore.save(data.root, elySession); }
            catch (Exception storeError) { appendLog("Could not securely save Ely.by session: " + storeError.getMessage()); }
            dialog.dispose();
            refresh();
            updateSkinHead();
            setStatus(I18n.t(saved ? "ely_saved" : "ely_nostore"));
            appendLog(saved ? "Ely.by session stored in the operating system credential store."
                    : "Ely.by session remains active only until the launcher closes.");
        });
    }

    void disconnectEly() {
        elySession = null;
        try { ElySessionStore.clear(data.root); }
        catch (Exception ex) { appendLog("Could not remove saved Ely.by credentials: " + ex.getMessage()); }
        refresh();
        updateSkinHead();
        setStatus(I18n.t("ely_disconnected"));
    }

    private void refreshSavedElySession() {
        if (elySession == null) return;
        MinecraftService.ElySession saved = elySession;
        elyRefreshPending = true;
        new SwingWorker<MinecraftService.ElySession, Void>() {
            @Override protected MinecraftService.ElySession doInBackground() throws Exception {
                return elyBy.refresh(saved);
            }
            @Override protected void done() {
                if (elySession != saved) { elyRefreshPending = false; return; }
                try {
                    elySession = get();
                    elyRefreshPending = false;
                    ElySessionStore.save(data.root, elySession);
                    appendLog("Ely.by session refreshed successfully.");
                    refreshAfterEly();
                } catch (Exception ex) {
                    elyRefreshPending = false;
                    Throwable cause = ex.getCause() == null ? ex : ex.getCause();
                    if (cause instanceof ElyByService.AuthException) {
                        elySession = null;
                        try { ElySessionStore.clear(data.root); } catch (Exception ignored) { }
                        appendLog("Saved Ely.by session is no longer valid. Connect Ely.by again from Profile.");
                        refreshAfterEly();
                    } else {
                        appendLog("Could not refresh Ely.by session right now; keeping the saved session: " + rootMessage(cause));
                    }
                }
            }
        }.execute();
    }

    private void refreshAfterEly() {
        updateSkinHead();
        if (page == Page.PROFILE) refresh();
        else topBar.refresh();
    }

    void startGame() {
        if (gameRunning) { stopGame(); return; }
        if (launching) return;
        if (account == null) { switchProfile(); return; }
        if (elyRefreshPending) { setStatus(I18n.t("refreshing_ely")); return; }
        LauncherData.Build build = currentBuild();
        if (build == null) { addBuild(); return; }
        LauncherData.Account player = account;
        MinecraftService.ElySession session = elySession;
        launching = true;
        showProgress(I18n.f("downloading", build.name), I18n.f("preparing_x", build.displayName()), 0);
        refresh();
        long startTime = System.currentTimeMillis();
        new Thread(() -> {
            try {
                Process process = minecraft.launch(build, player, session, new MinecraftService.Progress() {
                    @Override public void update(double fraction, String message) {
                        SwingUtilities.invokeLater(() -> {
                            if (launching) showProgress(I18n.f("downloading", build.name), message, Math.max(0, Math.min(1, fraction)));
                        });
                    }
                    @Override public void log(String message) { appendLog(message); }
                });
                gameProcess = process;
                gameRunning = true;
                long sessionStartedAt = System.currentTimeMillis() / 1000;
                SwingUtilities.invokeLater(() -> {
                    launching = false;
                    runningVersion = build.minecraftVersion;
                    refresh();
                    restoreActivity();
                    if (data.discordEnabled && gameRunning) {
                        if (DiscordPresence.isValidApplicationId(DISCORD_APPLICATION_ID)) {
                            discord.setActivity(DISCORD_APPLICATION_ID, "Playing Minecraft", build.minecraftVersion + " · " + player.username, sessionStartedAt);
                        } else {
                            appendLog("Discord Rich Presence is enabled, but DISCORD_APPLICATION_ID is still a placeholder. Set your numeric Discord Application ID in LauncherFrame.java and rebuild.");
                        }
                    }
                    if (data.closeAfterLaunch) setExtendedState(ICONIFIED);
                });
                try (BufferedReader reader = new BufferedReader(new InputStreamReader(process.getInputStream()))) {
                    String line;
                    while ((line = reader.readLine()) != null) appendLog(line);
                }
                int exitCode = process.waitFor();
                long played = Math.max(0, (System.currentTimeMillis() - startTime) / 1000);
                player.playSeconds += played;
                data.saveAccounts();
                gameRunning = false;
                gameProcess = null;
                discord.clear();
                SwingUtilities.invokeLater(() -> {
                    launching = false;
                    refresh();
                    setStatus(I18n.f("closed_exit", exitCode));
                });
            } catch (Exception ex) {
                gameRunning = false;
                gameProcess = null;
                discord.clear();
                appendLog("Launch error: " + rootMessage(ex));
                SwingUtilities.invokeLater(() -> {
                    launching = false;
                    refresh();
                    setStatus(I18n.t("launch_failed"));
                    showError(I18n.t("launch_failed_title"), rootMessage(ex));
                });
            }
        }, "4dan-game-launch").start();
    }

    private void stopGame() {
        Process process = gameProcess;
        if (process == null) return;
        setStatus(I18n.t("stopping"));
        process.destroy();
        new Thread(() -> {
            try { if (!process.waitFor(5, TimeUnit.SECONDS)) process.destroyForcibly(); }
            catch (InterruptedException ex) { Thread.currentThread().interrupt(); process.destroyForcibly(); }
        }, "4dan-game-stop").start();
    }

    private void showProgress(String title, String detail, double value) {
        progressTitle = title;
        progressDetail = detail;
        progressValue = value;
        if (messageTimer != null) messageTimer.stop();
        topBar.activity(title, detail, value);
    }

    private void restoreActivity() {
        if (launching) topBar.activity(progressTitle, progressDetail, progressValue);
        else if (gameRunning) topBar.activity(I18n.t("running"), "Minecraft " + runningVersion, -1);
        else topBar.clearActivity();
    }

    void setStatus(String message) {
        SwingUtilities.invokeLater(() -> {
            if (launching) return;
            if (messageTimer != null) messageTimer.stop();
            topBar.activity(message, null, -1);
            messageTimer = TopBar.later(5000, this::restoreActivity);
        });
    }

    private void clearStatus() {
        SwingUtilities.invokeLater(() -> {
            if (messageTimer != null) messageTimer.stop();
            restoreActivity();
        });
    }

    void openGameFolder() {
        LauncherData.Build build = currentBuild();
        openFolder(build == null ? data.gameRoot : build.gameDir(data));
    }

    void openFolder(Path folder) {
        try {
            Files.createDirectories(folder);
            if (Desktop.isDesktopSupported()) Desktop.getDesktop().open(folder.toFile());
            else {
                String os = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
                new ProcessBuilder(os.contains("win") ? "explorer" : os.contains("mac") ? "open" : "xdg-open", folder.toString()).start();
            }
        } catch (Exception ex) { showError(I18n.t("folder_fail"), ex.getMessage()); }
    }

    void openModrinth() {
        try {
            ModrinthAppLauncher.open();
            setStatus(I18n.t("modrinth_opened"));
        } catch (Exception ex) {
            showError(I18n.t("modrinth_fail"), ex.getMessage());
        }
    }

    void openExternal(String url) {
        try {
            if (!Desktop.isDesktopSupported()) throw new UnsupportedOperationException("Desktop browser integration is not available.");
            Desktop.getDesktop().browse(URI.create(url));
        } catch (Exception ex) { showError(I18n.t("link_fail"), ex.getMessage() + "\n" + url); }
    }

    private void appendLog(String line) {
        String text = "[" + java.time.LocalTime.now().withNano(0) + "] " + line;
        System.out.println(text);
        SwingUtilities.invokeLater(() -> {
            consoleOutput.append(text + "\n");
            int excess = consoleOutput.getDocument().getLength() - CONSOLE_LIMIT;
            if (excess > 0) consoleOutput.replaceRange("", 0, excess);
            consoleOutput.setCaretPosition(consoleOutput.getDocument().getLength());
        });
    }

    void showError(String title, String message) {
        Dialogs.message(this, title, message == null ? I18n.t("error_unknown") : message);
    }

    static String rootMessage(Throwable error) {
        Throwable current = error;
        while (current.getCause() != null && current.getCause() != current) current = current.getCause();
        return current.getMessage() == null ? current.getClass().getSimpleName() : current.getMessage();
    }
    void smoothMinimize() {
        if (closing) return;
        if (!canFade() || !isShowing() || (getExtendedState() & ICONIFIED) != 0) {
            setExtendedState(ICONIFIED);
            return;
        }
        minimized = true;
        windowHome = getLocation();
        if (!windowAnim.running()) {
            windowAnim.set(windowAnim.get());
        }
        windowAnim.to(0, () -> setExtendedState(ICONIFIED));
    }
    void closeLauncher() {
        if (closing) return;
        if (gameProcess != null && gameProcess.isAlive()) {
            if (!Dialogs.confirm(this, I18n.t("exit_title"), I18n.t("exit_msg"), I18n.t("exit_yes"))) return;
            Process process = gameProcess;
            if (process != null) {
                process.destroy();
                process.descendants().forEach(ProcessHandle::destroy);
            }
        }
        closing = true;
        discord.clear();
        discord.close();
        data.saveSettings();
        data.saveAccounts();
        data.saveBuilds();
        if (!canFade() || !isShowing() || (getExtendedState() & ICONIFIED) != 0) {
            exit();
            return;
        }
        if (!windowAnim.running()) {
            windowHome = getLocation();
            windowAnim.set(1);
        }
        chrome.holdSnow(true);
        windowAnim.to(0, this::exit);
    }

    private void exit() {
        if (restart) {
            setVisible(false);
            Zoom.relaunch(data.zoom);
        }
        dispose();
        System.exit(0);
    }

    private BufferedImage createIcon() {
        BufferedImage image = new BufferedImage(64, 64, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = image.createGraphics();
        Theme.smooth(g);
        g.setColor(Theme.accent());
        g.fillRoundRect(0, 0, 64, 64, 18, 18);
        g.setColor(Color.WHITE);
        g.setFont(Theme.heavy(30f));
        g.drawString("4D", (64 - g.getFontMetrics().stringWidth("4D")) / 2, 43);
        g.dispose();
        return image;
    }
}
