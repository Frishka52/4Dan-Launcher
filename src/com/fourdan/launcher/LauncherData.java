package com.fourdan.launcher;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.lang.management.ManagementFactory;
import java.util.regex.Pattern;

final class LauncherData {
    static final Pattern PLAYER_NAME = Pattern.compile("[A-Za-z0-9_]{3,16}");
    static final int PASSWORD_ITERATIONS = 240_000;
    private static final int MIN_PASSWORD_ITERATIONS = 100_000;
    private static final int MAX_PASSWORD_ITERATIONS = 1_000_000;
    private static final Pattern VERSION_ID = Pattern.compile("[A-Za-z0-9][A-Za-z0-9._ -]{0,79}");
    final Path root;
    final Path gameRoot;
    final Path versionsDir;
    final Path librariesDir;
    final Path assetsDir;
    final Path instancesDir;
    final Path cacheDir;
    final Path accountsFile;
    final Path settingsFile;
    final Path cacheFile;
    String language = Locale.getDefault().getLanguage().equals("ru") ? "ru" : "en";
    String theme = "dark";
    String accent = "#8B72D8";
    String customWallpaper = "";
    int ramGb = 4;
    String javaPath = "";
    String jvmArgs = "";
    boolean discordEnabled = false;
    boolean closeAfterLaunch = false;
    boolean snow = false;
    boolean autoDownloadJava = true;
    int zoom = 100;
    boolean hideConsole = false;
    boolean setupDone = false;
    int mode = 0;   // 0 builds, 1 one entry per version, 2 no builds
    String lastVersion = "", lastLoader = "vanilla", lastLoaderVersion = "";
    String selectedBuildId = "";
    String lastAccountId = "";
    private boolean signedOut;
    final List<Account> accounts = new ArrayList<>();
    final List<Build> builds = new ArrayList<>();
    static final class Account {
        String id;
        String username;
        String salt;
        String passwordHash;
        int iterations;
        long createdAt;
        long playSeconds;
        Account() {}
        String offlineUuid() {
            return UUID.nameUUIDFromBytes(("OfflinePlayer:" + username).getBytes(StandardCharsets.UTF_8))
                    .toString().replace("-", "");
        }
        int level() { return 1 + (int) Math.sqrt(Math.max(0, playSeconds) / 3600.0); }
    }
    static final class Build {
        String id = UUID.randomUUID().toString();
        String folder = "";      // name of the folder in instances; empty for one not yet renamed
        String name = "Classic";
        String minecraftVersion = "";
        String loader = "vanilla";
        String loaderVersion = "";
        boolean snapshots = false;
        String displayName() {
            String safeName = name == null || name.isBlank() ? "Minecraft" : name.trim();
            String safeVersion = minecraftVersion == null || minecraftVersion.isBlank() ? "Unknown version" : minecraftVersion.trim();
            String edition = Loaders.shortVersion(loader, loaderVersion);
            String safeLoader = Loaders.title(loader)
                    + ("vanilla".equals(Loaders.title(loader).toLowerCase(Locale.ROOT)) || edition.isBlank() ? "" : " " + edition);
            return safeName + "  ·  " + safeVersion + "  ·  " + safeLoader;
        }
        @Override public String toString() { return displayName(); }
        Path gameDir(LauncherData data) { return data.instancesDir.resolve(folder.isEmpty() ? id : folder); }
    }
    LauncherData() { this(null); }
    LauncherData(Path customRoot) {
        String os = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
        Path home = Path.of(System.getProperty("user.home", "."));
        if (customRoot != null) {
            root = customRoot.toAbsolutePath().normalize();
        } else if (os.contains("windows")) {
            String appData = System.getenv("APPDATA");
            root = (appData == null || appData.isBlank() ? home : Path.of(appData)).resolve("4DanLauncher");
        } else if (os.contains("mac") || os.contains("darwin")) {
            root = home.resolve("Library/Application Support/4DanLauncher");
        } else {
            root = home.resolve(".local/share/4dan-launcher");
        }
        gameRoot = root.resolve(".minecraft");
        versionsDir = gameRoot.resolve("versions");
        librariesDir = gameRoot.resolve("libraries");
        assetsDir = gameRoot.resolve("assets");
        instancesDir = gameRoot.resolve("instances");
        cacheDir = root.resolve("cache");
        accountsFile = root.resolve("accounts.json");
        settingsFile = root.resolve("settings.json");
        cacheFile = root.resolve("cache.json");
    }

    Path runtimeDir(int majorVersion) {
        return root.resolve("runtimes").resolve("java-" + majorVersion);
    }

    Path runtimeJava(int majorVersion) {
        String os = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
        String executable = os.contains("windows") ? "java.exe" : "java";
        Path home = runtimeDir(majorVersion);
        if (os.contains("mac") || os.contains("darwin")) home = home.resolve("Contents").resolve("Home");
        return home.resolve("bin").resolve(executable);
    }
    private static int clampZoom(int value) { return Math.max(75, Math.min(150, value)); }
    
    static int savedZoom() {
        try {
            var settings = Json.object(Json.read(new LauncherData().settingsFile, Json.map()));
            return clampZoom(Json.integer(settings.get("zoom"), 100));
        } catch (Exception ex) {
            return 100;
        }
    }
    void load() {
        try {
            Files.createDirectories(root);
            Files.createDirectories(gameRoot);
            Files.createDirectories(instancesDir);
            Files.createDirectories(cacheDir);
        } catch (Exception ex) {
            throw new IllegalStateException("Cannot create launcher data folder: " + root, ex);
        }
        // Someone who already used the launcher is not asked to set it up again.
        boolean usedBefore = Files.exists(settingsFile) || Files.exists(accountsFile) || Files.exists(root.resolve("builds.json"));
        var settings = Json.object(Json.read(settingsFile, Json.map()));
        mode = Math.max(0, Math.min(2, Json.integer(settings.get("mode"), 0)));
        String savedVersion = Json.string(settings.get("lastVersion"), "").trim();
        lastVersion = validMinecraftVersion(savedVersion) ? savedVersion : "";
        String savedLoader = Json.string(settings.get("lastLoader"), "vanilla").toLowerCase(Locale.ROOT);
        lastLoader = List.of("vanilla", "fabric", "forge", "optifine").contains(savedLoader) ? savedLoader : "vanilla";
        String savedLoaderVersion = bounded(Json.string(settings.get("lastLoaderVersion"), ""), 160, "");
        lastLoaderVersion = validLoaderVersion(lastLoader, savedLoaderVersion) ? savedLoaderVersion : "";
        setupDone = Json.bool(settings.get("setupDone"), usedBefore);
        language = Json.string(settings.get("language"), language);
        theme = Json.string(settings.get("theme"), theme);
        accent = Json.string(settings.get("accent"), accent);
        customWallpaper = bounded(Json.string(settings.get("customWallpaper"), ""), 4096, "");
        ramGb = clampRam(Json.integer(settings.get("ramGb"), ramGb));
        javaPath = bounded(Json.string(settings.get("javaPath"), ""), 4096, "");
        jvmArgs = Json.string(settings.get("jvmArgs"), "");
        if (jvmArgs.length() > 8192) jvmArgs = jvmArgs.substring(0, 8192);
        discordEnabled = Json.bool(settings.get("discordEnabled"), false);
        closeAfterLaunch = Json.bool(settings.get("closeAfterLaunch"), false);
        snow = Json.bool(settings.get("snow"), false);
        autoDownloadJava = Json.bool(settings.get("autoDownloadJava"), true);
        zoom = clampZoom(Json.integer(settings.get("zoom"), 100));
        hideConsole = Json.bool(settings.get("hideConsole"), false);
        var accountData = Json.object(Json.read(accountsFile, Json.map()));
        java.util.Set<String> accountIds = new java.util.HashSet<>();
        for (Object item : Json.array(accountData.get("accounts"))) {
            var map = Json.object(item);
            Account a = new Account();
            a.id = Json.string(map.get("id"), UUID.randomUUID().toString());
            if (a.id.isBlank() || a.id.length() > 128 || !accountIds.add(a.id)) {
                a.id = UUID.randomUUID().toString();
                accountIds.add(a.id);
            }
            a.username = Json.string(map.get("username"), "Player");
            a.salt = Json.string(map.get("salt"), "");
            a.passwordHash = Json.string(map.get("passwordHash"), "");
            a.iterations = clampPasswordIterations(Json.integer(map.get("iterations"), PASSWORD_ITERATIONS));
            a.createdAt = Math.max(0, Json.longValue(map.get("createdAt"), System.currentTimeMillis()));
            a.playSeconds = Math.max(0, Json.longValue(map.get("playSeconds"), 0));
            if (PLAYER_NAME.matcher(a.username).matches()
                    && a.salt.matches("[A-Za-z0-9+/]{22}==")
                    && a.passwordHash.matches("[A-Za-z0-9+/]{43}=")) accounts.add(a);
        }
        var cache = Json.object(Json.read(cacheFile, Json.map()));
        selectedBuildId = Json.string(cache.get("selectedBuildId"), "");
        lastAccountId = Json.string(cache.get("lastAccountId"), "");
        signedOut = Json.bool(cache.get("signedOut"), false);
        if (!signedOut && lastAccountId.isBlank() && accounts.size() == 1) {
            lastAccountId = accounts.get(0).id;
            saveCache();
        }
        var buildData = Json.object(Json.read(root.resolve("builds.json"), Json.map()));
        java.util.Set<String> buildIds = new java.util.HashSet<>();
        java.util.Set<String> buildFolders = new java.util.HashSet<>();
        for (Object item : Json.array(buildData.get("builds"))) {
            var map = Json.object(item);
            Build b = new Build();
            b.id = Json.string(map.get("id"), UUID.randomUUID().toString());
            if (!safeFolder(b.id) || !buildIds.add(b.id)) {
                b.id = UUID.randomUUID().toString();
                buildIds.add(b.id);
            }
            b.name = bounded(Json.string(map.get("name"), "Minecraft"), 80, "Minecraft");
            b.minecraftVersion = Json.string(map.get("minecraftVersion"), "").trim();
            b.loader = Json.string(map.get("loader"), "vanilla").toLowerCase(Locale.ROOT);
            if (!List.of("vanilla", "fabric", "forge", "optifine").contains(b.loader)) b.loader = "vanilla";
            b.loaderVersion = bounded(Json.string(map.get("loaderVersion"), ""), 160, "");
            if (!validLoaderVersion(b.loader, b.loaderVersion)) b.loaderVersion = "";
            b.snapshots = Json.bool(map.get("snapshots"), false);
            String folder = Json.string(map.get("folder"), "");
            if (safeFolder(folder) && buildFolders.add(folder.toLowerCase(Locale.ROOT))) b.folder = folder;
            if (validMinecraftVersion(b.minecraftVersion) && safeFolder(b.minecraftVersion)) builds.add(b);
        }
        nameFolders();
    }
    static boolean safeFolder(String name) {
        if (name == null || name.isBlank() || name.length() > 128 || name.equals(".") || name.equals("..")
                || !name.equals(name.trim()) || name.endsWith(".")) return false;
        for (int i = 0; i < name.length(); i++) {
            char c = name.charAt(i);
            if (c < 32 || "<>:\"/\\|?*".indexOf(c) >= 0) return false;
        }
        String deviceName = name.split("\\.", 2)[0].toUpperCase(Locale.ROOT);
        return !deviceName.matches("CON|PRN|AUX|NUL|COM[1-9]|LPT[1-9]");
    }

    private static boolean validMinecraftVersion(String version) {
        return version != null && VERSION_ID.matcher(version).matches()
                && safeFolder(version) && !version.contains("..");
    }

    private static boolean validLoaderVersion(String loader, String version) {
        if (version == null || version.isBlank()) return true;
        if (version.contains("..") || version.contains("/") || version.contains("\\")) return false;
        if ("optifine".equals(loader))
            return version.matches("(?i)(?:preview_)?OptiFine_[A-Za-z0-9._]+\\.jar");
        return version.matches("[A-Za-z0-9][A-Za-z0-9._+ -]{0,159}");
    }

    private static String bounded(String value, int maxLength, String fallback) {
        if (value == null) return fallback;
        String clean = value.trim();
        if (clean.isEmpty()) return fallback;
        return clean.length() <= maxLength ? clean : clean.substring(0, maxLength);
    }

    static int clampPasswordIterations(int iterations) {
        return Math.max(MIN_PASSWORD_ITERATIONS, Math.min(MAX_PASSWORD_ITERATIONS, iterations));
    }

    /** "1.21.4", "1.20.1-Forge"; a second build of the same kind gets " (2)". */
    private String freeFolder(Build build) {
        String loader = Loaders.title(build.loader);
        String base = (build.minecraftVersion + ("Vanilla".equals(loader) ? "" : "-" + loader))
                .replaceAll("[^A-Za-z0-9._ -]", "_").replaceAll("[. ]+$", "");
        if (base.isEmpty()) base = "build";
        String name = base;
        for (int i = 2; folderTaken(name); i++) name = base + " (" + i + ")";
        return name;
    }

    private boolean folderTaken(String name) {
        // A folder left by a deleted build is never handed to a new one.
        return builds.stream().anyMatch(b -> b.folder.equalsIgnoreCase(name)) || Files.exists(instancesDir.resolve(name));
    }

    /** Call for a new build before adding it to the list. */
    void assignFolder(Build build) {
        build.folder = freeFolder(build);
        try { Files.createDirectories(instancesDir.resolve(build.folder)); }
        catch (java.io.IOException ex) { System.err.println("Could not create the build folder: " + ex.getMessage()); }
    }

    /** Renames the folders of older builds from their random id to the version name. */
    private void nameFolders() {
        for (Build build : builds) {
            Path old = instancesDir.resolve(build.id);
            if (!safeFolder(build.id)) continue;
            boolean interrupted = !build.folder.isEmpty() && Files.exists(old) && !Files.exists(instancesDir.resolve(build.folder));
            if (!build.folder.isEmpty() && !interrupted) continue;
            if (!interrupted) build.folder = freeFolder(build);
            saveBuilds();      // noted first, so a crash during the move cannot lose the worlds
            if (!Files.exists(old)) continue;
            try {
                Files.move(old, instancesDir.resolve(build.folder));
            } catch (java.io.IOException ex) {
                // In use, for example by a running game: keep the old folder and try at the next start.
                System.err.println("Could not rename " + old + ": " + ex.getMessage());
                build.folder = "";
                saveBuilds();
            }
        }
    }

    void resetSettings() {
        language = Locale.getDefault().getLanguage().equals("ru") ? "ru" : "en";
        theme = "dark";
        accent = "#8B72D8";
        customWallpaper = "";
        ramGb = clampRam(4);
        javaPath = "";
        jvmArgs = "";
        discordEnabled = false;
        closeAfterLaunch = false;
        snow = false;
        autoDownloadJava = true;
        zoom = 100;
        hideConsole = false;
    }
    void saveSettings() {
        Json.write(settingsFile, Json.map(
                "language", language, "theme", theme, "accent", accent,
                "customWallpaper", customWallpaper, "ramGb", ramGb,
                "javaPath", javaPath, "jvmArgs", jvmArgs,
                "discordEnabled", discordEnabled,
                "snow", snow,
                "autoDownloadJava", autoDownloadJava,
                "zoom", zoom, "hideConsole", hideConsole, "setupDone", setupDone, "mode", mode, "lastVersion", lastVersion, "lastLoader", lastLoader, "lastLoaderVersion", lastLoaderVersion,
                "closeAfterLaunch", closeAfterLaunch));
    }
    void saveAccounts() {
        List<Object> rows = new ArrayList<>();
        for (Account a : accounts) rows.add(Json.map("id", a.id, "username", a.username,
                "salt", a.salt, "passwordHash", a.passwordHash, "iterations", a.iterations,
                "createdAt", a.createdAt, "playSeconds", a.playSeconds));
        Json.write(accountsFile, Json.map("accounts", rows));
    }
    void saveBuilds() {
        List<Object> rows = new ArrayList<>();
        for (Build b : builds) rows.add(Json.map("id", b.id, "folder", b.folder, "name", b.name,
                "minecraftVersion", b.minecraftVersion, "loader", b.loader,
                "loaderVersion", b.loaderVersion, "snapshots", b.snapshots));
        Json.write(root.resolve("builds.json"), Json.map("builds", rows));
        saveCache();
    }
    void saveCache() {
        Json.write(cacheFile, Json.map("selectedBuildId", selectedBuildId, "lastAccountId", lastAccountId, "signedOut", signedOut));
    }
    int totalPhysicalRamGb() {
        try {
            java.lang.management.OperatingSystemMXBean bean = ManagementFactory.getOperatingSystemMXBean();
            if (bean instanceof com.sun.management.OperatingSystemMXBean physical) {
                long bytes = physical.getTotalMemorySize();
                if (bytes > 0) return (int) Math.max(1, Math.min(1024, bytes / (1024L * 1024L * 1024L)));
            }
        } catch (Throwable ignored) { }
        return (int) Math.max(4, Math.min(16, Runtime.getRuntime().maxMemory() / (1024L * 1024L * 1024L) + 2));
    }
    int maxAllocatableRamGb() {
        int physical = totalPhysicalRamGb();
        int reserve = Math.max(1, Math.min(4, (int) Math.ceil(physical * 0.20)));
        return Math.max(1, Math.min(64, physical - reserve));
    }
    int clampRam(int requested) {
        return Math.max(1, Math.min(maxAllocatableRamGb(), requested));
    }
    Account rememberedAccount() {
        if (lastAccountId == null || lastAccountId.isBlank()) return null;
        return accounts.stream().filter(a -> a.id.equals(lastAccountId)).findFirst().orElse(null);
    }
    void rememberAccount(Account account) {
        lastAccountId = account == null ? "" : account.id;
        signedOut = account == null;
        saveCache();
    }
    Account register(String username, char[] password, char[] repeat) throws AuthException {
        String name = username == null ? "" : username.trim();
        if (!PLAYER_NAME.matcher(name).matches()) throw new AuthException("Username must be 3–16 characters: A–Z, 0–9 or underscore.");
        if (password == null || password.length < 6) throw new AuthException("Password must contain at least 6 characters.");
        if (!java.util.Arrays.equals(password, repeat)) throw new AuthException("Passwords do not match.");
        if (accounts.stream().anyMatch(a -> a.username.equalsIgnoreCase(name))) throw new AuthException("This username is already registered on this PC.");
        Account a = new Account();
        a.id = UUID.randomUUID().toString();
        a.username = name;
        a.createdAt = System.currentTimeMillis();
        a.iterations = PASSWORD_ITERATIONS;
        setPassword(a, password);
        accounts.add(a);
        saveAccounts();
        return a;
    }
    Account login(String username, char[] password) throws AuthException {
        Account account = accounts.stream().filter(a -> a.username.equalsIgnoreCase(username == null ? "" : username.trim())).findFirst().orElse(null);
        if (account == null || !verifyPassword(account, password)) throw new AuthException("Username or password is incorrect.");
        return account;
    }
    private static void setPassword(Account a, char[] password) throws AuthException {
        byte[] salt = new byte[16];
        new SecureRandom().nextBytes(salt);
        a.salt = Base64.getEncoder().encodeToString(salt);
        try { a.passwordHash = Base64.getEncoder().encodeToString(hash(password, salt, a.iterations)); }
        catch (Exception ex) { throw new AuthException("Could not securely hash the password: " + ex.getMessage()); }
    }
    private static boolean verifyPassword(Account account, char[] password) {
        if (password == null || account.salt == null || account.passwordHash == null) return false;
        try {
            byte[] salt = Base64.getDecoder().decode(account.salt);
            byte[] expected = Base64.getDecoder().decode(account.passwordHash);
            if (salt.length != 16 || expected.length != 32) return false;
            byte[] actual = hash(password, salt, account.iterations);
            return MessageDigest.isEqual(expected, actual);
        } catch (Exception ex) { return false; }
    }
    private static byte[] hash(char[] password, byte[] salt, int iterations) throws Exception {
        PBEKeySpec spec = new PBEKeySpec(password, salt, clampPasswordIterations(iterations), 256);
        try { return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).getEncoded(); }
        finally { spec.clearPassword(); }
    }
    static final class AuthException extends Exception {
        AuthException(String message) { super(message); }
    }
}