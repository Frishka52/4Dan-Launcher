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
/** Persistent launcher configuration, local profiles, and per-instance settings. */
final class LauncherData {
    static final Pattern PLAYER_NAME = Pattern.compile("[A-Za-z0-9_]{3,16}");
    static final int PASSWORD_ITERATIONS = 240_000;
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
        String name = "Classic";
        String minecraftVersion = "";
        String loader = "vanilla";
        String loaderVersion = "";
        boolean snapshots = false;
        String displayName() {
            String safeName = name == null || name.isBlank() ? "Minecraft" : name.trim();
            String safeVersion = minecraftVersion == null || minecraftVersion.isBlank() ? "Unknown version" : minecraftVersion.trim();
            String safeLoader = "fabric".equalsIgnoreCase(loader)
                    ? "Fabric" + (loaderVersion == null || loaderVersion.isBlank() ? "" : " " + loaderVersion.trim())
                    : "Vanilla";
            return safeName + "  ·  " + safeVersion + "  ·  " + safeLoader;
        }
        @Override public String toString() { return displayName(); }
        Path gameDir(LauncherData data) { return data.instancesDir.resolve(id); }
    }
    LauncherData() { this(null); }
    LauncherData(Path customRoot) {
        String os = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
        Path home = Path.of(System.getProperty("user.home", "."));
        if (customRoot != null) {
            root = customRoot.toAbsolutePath().normalize();
        } else if (os.contains("win")) {
            String appData = System.getenv("APPDATA");
            root = (appData == null || appData.isBlank() ? home : Path.of(appData)).resolve("4DanLauncher");
        } else if (os.contains("mac")) {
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
    /** Возвращает папку для кэша JDK нужной версии (например runtimes/java-8). */
    Path runtimeDir(int majorVersion) {
        return root.resolve("runtimes").resolve("java-" + majorVersion);
    }
    /** Возвращает путь к java.exe для указанной версии. */
    Path runtimeJava(int majorVersion) {
        String executable = System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("win") ? "java.exe" : "java";
        return runtimeDir(majorVersion).resolve("bin").resolve(executable);
    }
    private static int clampZoom(int value) { return Math.max(75, Math.min(150, value)); }
    /** The zoom is needed before the launcher starts, so it can be read on its own. */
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
        var settings = Json.object(Json.read(settingsFile, Json.map()));
        language = Json.string(settings.get("language"), language);
        theme = Json.string(settings.get("theme"), theme);
        accent = Json.string(settings.get("accent"), accent);
        customWallpaper = Json.string(settings.get("customWallpaper"), "");
        ramGb = clampRam(Json.integer(settings.get("ramGb"), ramGb));
        javaPath = Json.string(settings.get("javaPath"), "");
        jvmArgs = Json.string(settings.get("jvmArgs"), "");
        discordEnabled = Json.bool(settings.get("discordEnabled"), false);
        closeAfterLaunch = Json.bool(settings.get("closeAfterLaunch"), false);
        snow = Json.bool(settings.get("snow"), false);
        autoDownloadJava = Json.bool(settings.get("autoDownloadJava"), true);
        zoom = clampZoom(Json.integer(settings.get("zoom"), 100));
        hideConsole = Json.bool(settings.get("hideConsole"), false);
        var accountData = Json.object(Json.read(accountsFile, Json.map()));
        for (Object item : Json.array(accountData.get("accounts"))) {
            var map = Json.object(item);
            Account a = new Account();
            a.id = Json.string(map.get("id"), UUID.randomUUID().toString());
            a.username = Json.string(map.get("username"), "Player");
            a.salt = Json.string(map.get("salt"), "");
            a.passwordHash = Json.string(map.get("passwordHash"), "");
            a.iterations = Json.integer(map.get("iterations"), PASSWORD_ITERATIONS);
            a.createdAt = Json.longValue(map.get("createdAt"), System.currentTimeMillis());
            a.playSeconds = Json.longValue(map.get("playSeconds"), 0);
            if (!a.passwordHash.isBlank()) accounts.add(a);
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
        for (Object item : Json.array(buildData.get("builds"))) {
            var map = Json.object(item);
            Build b = new Build();
            b.id = Json.string(map.get("id"), UUID.randomUUID().toString());
            b.name = Json.string(map.get("name"), "Minecraft");
            b.minecraftVersion = Json.string(map.get("minecraftVersion"), "");
            b.loader = Json.string(map.get("loader"), "vanilla");
            b.loaderVersion = Json.string(map.get("loaderVersion"), "");
            b.snapshots = Json.bool(map.get("snapshots"), false);
            if (!b.minecraftVersion.isBlank()) builds.add(b);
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
                "zoom", zoom, "hideConsole", hideConsole,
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
        for (Build b : builds) rows.add(Json.map("id", b.id, "name", b.name,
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
            byte[] actual = hash(password, salt, account.iterations);
            return MessageDigest.isEqual(expected, actual);
        } catch (Exception ex) { return false; }
    }
    private static byte[] hash(char[] password, byte[] salt, int iterations) throws Exception {
        PBEKeySpec spec = new PBEKeySpec(password, salt, Math.max(100_000, iterations), 256);
        try { return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).getEncoded(); }
        finally { spec.clearPassword(); }
    }
    static final class AuthException extends Exception {
        AuthException(String message) { super(message); }
    }
}