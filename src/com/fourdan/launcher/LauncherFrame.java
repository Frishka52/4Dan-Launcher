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
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;

final class LauncherFrame extends JFrame {
    enum Page { HOME, BUILDS, DETAIL, MODS, PROFILE, SETTINGS, CONSOLE, EXPERIMENTAL }

    static final String DISCORD_APPLICATION_ID = DiscordConfig.applicationId();

    static final String WEBSITE_URL = "";
    static final String VK_URL = "";

    private static final int CONSOLE_LIMIT = 200_000;
    private static final int WINDOW_RISE = 16;

    private final LauncherData data = new LauncherData();
    private final MinecraftService minecraft = new MinecraftService(data);
    private final ElyByService elyBy = new ElyByService();
    private final DiscordPresence discord = new DiscordPresence(msg -> appendLog("Discord IPC: " + msg));
    private final ExecutorService credentialIo = Executors.newSingleThreadExecutor(task -> {
        Thread thread = new Thread(task, "4dan-credential-store");
        thread.setDaemon(true);
        return thread;
    });
    private final JTextArea consoleOutput = new JTextArea();
    private final Chrome chrome;

    private LauncherData.Account account;
    private MinecraftService.ElySession elySession;
    private volatile Process gameProcess;
    private volatile boolean gameRunning;
    private volatile Thread launchThread;
    private final Object launchLifecycle = new Object();
    private boolean launching;
    private boolean elyRefreshPending;
    private boolean elyStoreLoading = true;
    private int elySessionGeneration;
    private boolean addBuildLoading;
    private String runningVersion = "";

    private Page page = Page.HOME;
    private Page modsOrigin = Page.DETAIL;
    private Backdrop backdrop;
    private Sidebar sidebar;
    private TopBar topBar;
    private Stage content;
    private Onboarding setup;
    private String shownKey = "";
    private JPanel settingsPage;
    private Timer messageTimer;
    private String progressTitle = "";
    private String progressDetail = "";
    private double progressValue;
    private final Anim windowAnim = new Anim(Anim.PAGE, 0, this::windowFrame);
    private java.awt.Point windowHome;
    private volatile boolean closing;
    private boolean minimized;
    private boolean restoring;
    private String builtLook = "";
    private int chosenZoom;
    private boolean restart;
    private java.awt.image.BufferedImage skinHead;
    private String skinName = "";
    private String skinHeadLoading = "";
    private int skinHeadRequestGeneration;
    private long skinHeadRetryAfter;

    LauncherFrame() {
        super("4Dan Launcher");
        data.load();
        account = data.rememberedAccount();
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
        loadSavedElySession();
    }

    void showLauncher() {
        if (!canFade()) {
            setVisible(true);
            chrome.refreshShape();
            SwingUtilities.invokeLater(this::afterShown);
            return;
        }
        windowHome = getLocation();
        windowAnim.set(0);
        setVisible(true);
        chrome.refreshShape();
        chrome.holdSnow(true);
        SwingUtilities.invokeLater(() -> {
            getRootPane().paintImmediately(0, 0, getRootPane().getWidth(), getRootPane().getHeight());
            Timer start = new Timer(60, e -> {
                if (!closing) windowAnim.to(1, () -> SwingUtilities.invokeLater(this::afterShown));
            });
            start.setRepeats(false);
            start.start();
        });
    }

    private void afterShown() {
        chrome.refreshShape();
        chrome.holdSnow(false);
        if (!data.setupDone) return;        // the rest waits until the first-start setup is over
        updateSkinHead();
        backdrop.requestFocusInWindow();
        if (account == null) switchProfile();
        if (account != null && data.builds.isEmpty()) createDefaultBuildFromLatest();
        refreshSavedElySession();
    }

    private boolean canFade() {
        java.awt.GraphicsConfiguration configuration = getGraphicsConfiguration();
        return configuration != null && configuration.getDevice() != null
                && configuration.getDevice().isWindowTranslucencySupported(
                        java.awt.GraphicsDevice.WindowTranslucency.TRANSLUCENT);
    }

    private void animateRestore() {
        if (closing || !minimized) return;
        minimized = false;
        chrome.refreshShape();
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
        if (windowHome != null && !restoring && getExtendedState() == NORMAL) {
            setLocation(windowHome.x, windowHome.y + (int) Math.round((1 - value) * WINDOW_RISE));
        }
    }

    private void buildSetup(int step) {
        Theme.apply(data.theme, data.accent);
        Widgets.installTooltips();
        setIconImage(createIcon());
        backdrop = new Backdrop(data.customWallpaper);
        backdrop.setLayout(new BorderLayout());
        backdrop.setFocusable(true);
        chrome.installDrag(backdrop);
        setup = new Onboarding(this, step);
        backdrop.add(setup, BorderLayout.CENTER);
        setContentPane(backdrop);
        chrome.setSnow(data.snow);
        revalidate();
        repaint();
    }

    /** Rebuilds the current setup page in the newly picked colours, fading from the old ones. */
    void restyleSetup() {
        java.awt.image.BufferedImage old = Stage.snapshot(backdrop);
        data.saveSettings();
        buildSetup(setup.step());
        chrome.fadeFrom(old);
    }

    void previewSnow(boolean on) {
        data.saveSettings();
        chrome.setSnow(on);
    }


    LauncherData.Account account() { return account; }

    void useAccount(LauncherData.Account created) {
        account = created;
        data.rememberAccount(created);
    }

    void finishSetup() {
        if (setup == null) return;
        java.awt.image.BufferedImage old = Stage.snapshot(backdrop);
        data.setupDone = true;
        data.saveSettings();
        buildWindow();
        chrome.fadeFrom(old);
        afterShown();
    }

    private void buildWindow() {
        if (!data.setupDone) {
            buildSetup(0);
            return;
        }
        setup = null;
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

    private String look() {
        return String.join("|", String.valueOf(data.mode), data.language, data.theme, data.accent, data.customWallpaper);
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

    private void updateSkinHead() {
        String name = elyName() == null ? "" : elyName();
        if (!name.equals(skinName)) {
            // Invalidate any previous user's request before switching the displayed avatar.
            skinHeadRequestGeneration++;
            skinHeadLoading = "";
            skinHeadRetryAfter = 0;
            skinName = name;
            skinHead = name.isBlank() ? null : SkinHead.saved(data.cacheDir, name);
            repaintSkinViews();
        }
        if (name.isBlank() || name.equals(skinHeadLoading) || System.currentTimeMillis() < skinHeadRetryAfter) return;
        int generation = skinHeadRequestGeneration;
        skinHeadLoading = name;
        new SwingWorker<java.awt.image.BufferedImage, Void>() {
            @Override protected java.awt.image.BufferedImage doInBackground() throws Exception {
                return SkinHead.download(data.cacheDir, name);
            }
            @Override protected void done() {
                if (generation != skinHeadRequestGeneration || !name.equals(skinName)) return;
                skinHeadLoading = "";
                try {
                    java.awt.image.BufferedImage downloaded = get();
                    // A missing/temporary service response must not erase a valid cached head.
                    if (downloaded != null) skinHead = downloaded;
                    // Avoid re-querying all Ely.by endpoints on every profile/sidebar refresh.
                    // A no-skin result is retried after five minutes; a successful image after thirty.
                    skinHeadRetryAfter = System.currentTimeMillis() + (downloaded == null ? 5 : 30) * 60_000L;
                    repaintSkinViews();
                } catch (Exception ex) {
                    // Back off after transient service or network failures too; otherwise
                    // ordinary profile refreshes can start another slow request immediately.
                    skinHeadRetryAfter = System.currentTimeMillis() + 5 * 60_000L;
                    repaintSkinViews();
                    appendLog("Could not load the Ely.by skin: " + rootMessage(ex));
                }
            }
        }.execute();
    }

    private void repaintSkinViews() {
        repaint();
        if (sidebar != null) sidebar.repaint();
        if (topBar != null) topBar.repaint();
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
    List<LauncherData.Build> builds() { return data.builds; }
    boolean launching() { return launching; }
    boolean running() { return gameRunning; }
    boolean elyLinked() { return elySession != null; }
    String elyName() { return elySession == null ? "" : elySession.username(); }

    java.util.function.Consumer<LauncherData.Build> picking;   // set while choosing what to launch
    private LauncherData.Build picked;

    private LauncherData.Build selectedEntry() {
        for (LauncherData.Build build : data.builds) if (build.id.equals(data.selectedBuildId)) return build;
        return data.builds.isEmpty() ? null : data.builds.get(0);
    }

    private LauncherData.Build currentBuild() {
        if (picked != null) return picked;
        LauncherData.Build entry = selectedEntry();
        if (data.mode == 0) return entry;
        if (data.mode == 1) {
            if (entry == null) return null;
            boolean last = entry.minecraftVersion.equals(data.lastVersion);
            return view(entry.id, entry.minecraftVersion, last ? data.lastLoader : entry.loader,
                    last ? data.lastLoaderVersion : entry.loaderVersion);
        }
        return view("direct", data.lastVersion.isEmpty() && entry != null ? entry.minecraftVersion : data.lastVersion, data.lastLoader, data.lastLoaderVersion);
    }

    /** A build that is not in the list, with the game folder that belongs to the current mode. */
    private LauncherData.Build view(String id, String version, String loader, String loaderVersion) {
        LauncherData.Build build = new LauncherData.Build();
        build.id = id;
        build.name = "Minecraft";
        build.minecraftVersion = version;
        build.loader = loader;
        build.loaderVersion = loaderVersion;
        build.folder = data.mode == 1 ? "versions/" + version + "/" + Loaders.title(loader)
                : version.isEmpty() ? "play" : "play/" + version + "-" + Loaders.title(loader);
        return build;
    }

    /** Per build: its own folder. Per version: the version's folder, one subfolder per loader. */
    Path folderOf(LauncherData.Build build) {
        return data.mode == 1 ? data.instancesDir.resolve("versions").resolve(build.minecraftVersion) : build.gameDir(data);
    }

    /** Whether everything for this version and loader was already fetched, in the current mode's folder. */
    boolean downloaded(String version, String loader) {
        String kind = loader.toLowerCase(java.util.Locale.ROOT);
        Path marker = view("check", version, kind, "").gameDir(data).resolve(".4dan-installed");
        try {
            return java.nio.file.Files.readString(marker).startsWith(version + "|" + kind + "|")
                    && java.nio.file.Files.exists(data.versionsDir.resolve(version).resolve(version + ".jar"));
        } catch (java.io.IOException ex) {
            return false;
        }
    }

    private void pickAndLaunch() {
        if (addBuildLoading) return;
        LauncherData.Build entry = selectedEntry();
        if (data.mode == 1 && entry == null) { addBuild(); return; }
        addBuild();
        picking = choice -> {
            data.lastVersion = choice.minecraftVersion;
            data.lastLoader = choice.loader;
            data.lastLoaderVersion = choice.loaderVersion;
            data.saveSettings();
            picked = view(data.mode == 1 ? entry.id : "direct", choice.minecraftVersion, choice.loader, choice.loaderVersion);
            try { startGame(); }
            finally { picked = null; }
            refresh();
        };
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
                    data.assignFolder(build);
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
        if (addBuildLoading) return;
        picking = null;
        addBuildLoading = true;
        setStatus(I18n.t("loading_versions"));

        var fabric = LoaderMetadataCache.fabric(data, minecraft::fabricGameVersions, this::appendLog);
        var forge = LoaderMetadataCache.forge(data, Loaders::forge, this::appendLog);
        var optifine = LoaderMetadataCache.optifine(data, Loaders::optifine, this::appendLog);

        new SwingWorker<List<MinecraftService.VersionEntry>, Void>() {
            @Override protected List<MinecraftService.VersionEntry> doInBackground() throws Exception {
                return minecraft.versions(true);
            }
            @Override protected void done() {
                addBuildLoading = false;
                try {
                    List<MinecraftService.VersionEntry> versions = get();
                    clearStatus();
                    if (picking != null && data.mode == 1) {
                        String only = selectedEntry().minecraftVersion;
                        versions = versions.stream().filter(v -> v.id().equals(only)).toList();
                    }
                    Dialogs.newBuild(LauncherFrame.this, versions, fabric, forge, optifine);
                } catch (Exception ex) {
                    clearStatus();
                    showError(I18n.t("versions_fail_title"), rootMessage(ex));
                }
            }
        }.execute();
    }

    void createBuild(String name, MinecraftService.VersionEntry selected, String loader, String loaderVersion,
                     java.util.function.BooleanSupplier mayCommit, Runnable created, Runnable failed) {
        setStatus(I18n.t("creating"));
        new SwingWorker<LauncherData.Build, Void>() {
            @Override protected LauncherData.Build doInBackground() throws Exception {
                LauncherData.Build build = new LauncherData.Build();
                build.name = name.isBlank() ? selected.id() : name.trim();
                build.minecraftVersion = selected.id();
                build.loader = loader;
                if ("fabric".equals(loader)) build.loaderVersion = minecraft.latestFabricLoader(build.minecraftVersion);
                else if (loaderVersion != null) build.loaderVersion = loaderVersion;
                return build;
            }
            @Override protected void done() {
                if (!mayCommit.getAsBoolean()) {
                    clearStatus();
                    return;
                }
                try {
                    LauncherData.Build build = get();
                    if (picking != null) {
                        var chosen = picking;
                        picking = null;
                        created.run();
                        clearStatus();
                        chosen.accept(build);
                        return;
                    }
                    data.assignFolder(build);
                    data.builds.add(build);
                    data.selectedBuildId = build.id;
                    data.saveBuilds();
                    created.run();
                    refresh();
                    setStatus(I18n.f("created", build.displayName()));
                } catch (Exception ex) {
                    if (mayCommit.getAsBoolean()) failed.run();
                    clearStatus();
                    if (mayCommit.getAsBoolean()) showError(I18n.t("create_fail_title"), rootMessage(ex));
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
        builtLook = "";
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
            int generation = ++elySessionGeneration;
            elySession = session;
            dialog.dispose();
            refresh();
            updateSkinHead();
            setStatus("Ely.by connected. Saving the session securely…");
            saveElySessionInBackground(session, generation, true);
        });
    }

    void disconnectEly() {
        int generation = ++elySessionGeneration;
        elySession = null;
        refresh();
        updateSkinHead();
        setStatus(I18n.t("ely_disconnected"));
        clearElySessionInBackground(generation);
    }

    private void loadSavedElySession() {
        int generation = elySessionGeneration;
        submitCredentialTask(() -> {
            MinecraftService.ElySession saved = null;
            Exception failure = null;
            try { saved = ElySessionStore.load(data.root); }
            catch (Exception ex) { failure = ex; }
            MinecraftService.ElySession result = saved;
            Exception error = failure;
            SwingUtilities.invokeLater(() -> {
                elyStoreLoading = false;
                if (generation != elySessionGeneration) return;
                if (error != null) appendLog("Could not restore Ely.by session: " + rootMessage(error));
                elySession = result;
                if (result != null) refreshAfterEly();
            });
        });
    }

    private void saveElySessionInBackground(MinecraftService.ElySession session, int generation, boolean notify) {
        submitCredentialTask(() -> {
            boolean saved = false;
            Exception failure = null;
            try { saved = ElySessionStore.save(data.root, session); }
            catch (Exception ex) { failure = ex; }
            boolean stored = saved;
            Exception error = failure;
            SwingUtilities.invokeLater(() -> {
                if (generation != elySessionGeneration) return;
                if (error != null) appendLog("Could not securely save Ely.by session: " + rootMessage(error));
                if (!notify) {
                    if (error == null && stored) appendLog("Ely.by session refreshed and saved securely.");
                    return;
                }
                setStatus(I18n.t(error == null && stored ? "ely_saved" : "ely_nostore"));
                appendLog(error == null && stored
                        ? "Ely.by session stored in the operating system credential store."
                        : "Ely.by session remains active only until the launcher closes.");
            });
        });
    }

    private void clearElySessionInBackground(int generation) {
        submitCredentialTask(() -> {
            Exception failure = null;
            try { ElySessionStore.clear(data.root); }
            catch (Exception ex) { failure = ex; }
            Exception error = failure;
            if (error != null) SwingUtilities.invokeLater(() -> {
                if (generation == elySessionGeneration)
                    appendLog("Could not remove saved Ely.by credentials: " + rootMessage(error));
            });
        });
    }

    private void submitCredentialTask(Runnable task) {
        try { credentialIo.execute(task); }
        catch (RejectedExecutionException ex) { appendLog("Credential storage is unavailable because the launcher is closing."); }
    }

    private void refreshSavedElySession() {
        if (elySession == null || elyStoreLoading) return;
        MinecraftService.ElySession saved = elySession;
        int generation = elySessionGeneration;
        elyRefreshPending = true;
        new SwingWorker<MinecraftService.ElySession, Void>() {
            @Override protected MinecraftService.ElySession doInBackground() throws Exception {
                return elyBy.refresh(saved);
            }
            @Override protected void done() {
                if (generation != elySessionGeneration || elySession != saved) {
                    elyRefreshPending = false;
                    return;
                }
                try {
                    elySession = get();
                    elyRefreshPending = false;
                    saveElySessionInBackground(elySession, generation, false);
                    appendLog("Ely.by session refreshed successfully.");
                    refreshAfterEly();
                } catch (Exception ex) {
                    elyRefreshPending = false;
                    Throwable cause = ex.getCause() == null ? ex : ex.getCause();
                    if (cause instanceof ElyByService.AuthException) {
                        int nextGeneration = ++elySessionGeneration;
                        elySession = null;
                        clearElySessionInBackground(nextGeneration);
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
        if (data.mode != 0 && picked == null && !launching && !gameRunning && account != null) {
            pickAndLaunch();
            return;
        }
        if (gameRunning) { stopGame(); return; }
        if (launching) return;
        if (elyStoreLoading) { setStatus("Checking saved Ely.by session…"); return; }
        if (account == null) { switchProfile(); return; }
        if (elyRefreshPending) { setStatus(I18n.t("refreshing_ely")); return; }
        LauncherData.Build build = currentBuild();
        if (build == null) { addBuild(); return; }
        LauncherData.Account player = account;
        MinecraftService.ElySession session = elySession;
        launching = true;
        showProgress(I18n.f("downloading", build.name), I18n.f("preparing_x", build.displayName()), 0);
        refresh();
        Thread worker = new Thread(() -> {
            launchThread = Thread.currentThread();
            try {
                if (closing || Thread.currentThread().isInterrupted()) return;
                Process process = minecraft.launch(build, player, session, new MinecraftService.Progress() {
                    @Override public void update(double fraction, String message) {
                        SwingUtilities.invokeLater(() -> {
                            if (launching) showProgress(I18n.f("downloading", build.name), message, Math.max(0, Math.min(1, fraction)));
                        });
                    }
                    @Override public void log(String message) { appendLog(message); }
                });
                synchronized (launchLifecycle) {
                    if (closing || Thread.currentThread().isInterrupted()) {
                        process.destroyForcibly();
                        return;
                    }
                    gameProcess = process;
                    gameRunning = true;
                }
                long sessionStartMillis = System.currentTimeMillis();
                long sessionStartedAt = sessionStartMillis / 1000;
                SwingUtilities.invokeLater(() -> {
                    launching = false;
                    runningVersion = build.minecraftVersion;
                    refresh();
                    restoreActivity();
                    if (data.discordEnabled && gameRunning) {
                        if (DiscordPresence.isValidApplicationId(DISCORD_APPLICATION_ID)) {
                            discord.setActivity(DISCORD_APPLICATION_ID, "Playing Minecraft", build.minecraftVersion + " · " + player.username, sessionStartedAt);
                        } else {
                            appendLog("Discord Rich Presence is enabled, but the application ID in resources/discord.json could not be read.");
                        }
                    }
                    if (data.closeAfterLaunch) setExtendedState(ICONIFIED);
                });
                try (BufferedReader reader = new BufferedReader(new InputStreamReader(process.getInputStream()))) {
                    String line;
                    while ((line = reader.readLine()) != null) appendLog(line);
                }
                int exitCode = process.waitFor();
                long played = Math.max(0, (System.currentTimeMillis() - sessionStartMillis) / 1000);
                player.playSeconds = Math.max(0, player.playSeconds) + played;
                try { data.saveAccounts(); }
                catch (RuntimeException saveError) { appendLog("Could not save play time: " + rootMessage(saveError)); }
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
                if (closing || Thread.currentThread().isInterrupted()) {
                    appendLog("Minecraft preparation was cancelled because the launcher is closing.");
                    return;
                }
                discord.clear();
                appendLog("Launch error: " + rootMessage(ex));
                SwingUtilities.invokeLater(() -> {
                    launching = false;
                    refresh();
                    setStatus(I18n.t("launch_failed"));
                    showError(I18n.t("launch_failed_title"), rootMessage(ex));
                });
            } finally {
                launchThread = null;
            }
        }, "4dan-game-launch");
        launchThread = worker;
        worker.start();
    }

    private void stopGame() {
        Process process = gameProcess;
        if (process == null) return;
        setStatus(I18n.t("stopping"));
        process.descendants().forEach(ProcessHandle::destroy);
        process.destroy();
        new Thread(() -> {
            try {
                if (!process.waitFor(5, TimeUnit.SECONDS)) {
                    process.descendants().forEach(ProcessHandle::destroyForcibly);
                    process.destroyForcibly();
                }
            }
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
        openFolder(build == null ? data.gameRoot : folderOf(build));
    }

    void openFolder(Path folder) {
        try {
            Files.createDirectories(folder);
            if (Desktop.isDesktopSupported()) Desktop.getDesktop().open(folder.toFile());
            else {
                String os = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
                new ProcessBuilder(os.contains("windows") ? "explorer" : (os.contains("mac") || os.contains("darwin")) ? "open" : "xdg-open", folder.toString()).start();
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
        boolean preparing = launching && !gameRunning;
        Process observed = gameProcess;
        if (preparing) {
            if (!Dialogs.confirm(this, "Minecraft is being prepared", "The launcher is still downloading or installing game files. Exit and cancel this operation?", "EXIT")) {
                restart = false;
                return;
            }
        } else if (observed != null && observed.isAlive()) {
            if (!Dialogs.confirm(this, I18n.t("exit_title"), I18n.t("exit_msg"), I18n.t("exit_yes"))) {
                restart = false;
                return;
            }
        }
        if (restart) {
            if (!Zoom.relaunch(data.zoom)) {
                restart = false;
                showError("Could not apply display scaling", "The launcher could not restart with the selected zoom level. The current window and its services have been left running.");
                return;
            }
            restart = false;
        }
        Process processToStop;
        Thread workerToStop;
        synchronized (launchLifecycle) {
            if (closing) return;
            closing = true;
            processToStop = gameProcess;
            workerToStop = launchThread;
        }
        if (workerToStop != null && workerToStop != Thread.currentThread()) workerToStop.interrupt();
        if (processToStop != null && processToStop.isAlive()) {
            processToStop.descendants().forEach(ProcessHandle::destroy);
            processToStop.destroy();
        }
        discord.clear();
        discord.close();
        credentialIo.shutdown();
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
        Process process = gameProcess;
        if (process != null && process.isAlive()) {
            process.descendants().forEach(ProcessHandle::destroyForcibly);
            process.destroyForcibly();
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
