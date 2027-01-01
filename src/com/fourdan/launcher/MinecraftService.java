package com.fourdan.launcher;
import java.io.BufferedInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletionService;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorCompletionService;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

final class MinecraftService {
    private static final String MANIFEST_URL = "https://piston-meta.mojang.com/mc/game/version_manifest_v2.json";
    private static final String FABRIC_META = "https://meta.fabricmc.net/v2";
    private static final String AUTHLIB_META = "https://authlib-injector.yushi.moe/artifact/latest.json";
    private static final String USER_AGENT = "4Dan-Launcher/2.1 (desktop launcher)";
    private static final HttpClient HTTP = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(30))
            .followRedirects(HttpClient.Redirect.NORMAL).build();
    private static final int ATTEMPTS = 4;
    private static final long MANIFEST_TTL_MILLIS = Duration.ofHours(6).toMillis();
    private static final ExecutorService MANIFEST_REFRESH = Executors.newSingleThreadExecutor(task -> {
        Thread thread = new Thread(task, "4dan-minecraft-manifest-refresh");
        thread.setDaemon(true);
        return thread;
    });
    interface Progress {
        void update(double fraction, String message);
        default void log(String message) {}
    }
    record VersionEntry(String id, String type, String url, String sha1, String releaseTime) {
        @Override public String toString() { return id + ("release".equals(type) ? "" : "  ·  " + type); }
    }
    record ElySession(String username, String uuid, String accessToken, String clientToken) {}
    private final LauncherData data;
    private final JavaRuntimeManager javaRuntime;
    private final Path verifiedFilesPath;
    private final Path versionManifestPath;
    private final AtomicBoolean manifestRefreshInFlight = new AtomicBoolean();
    private final Map<String, String> verifiedFiles = new ConcurrentHashMap<>();
    private final AtomicBoolean verifiedFilesDirty = new AtomicBoolean();
    MinecraftService(LauncherData data) {
        this.data = data;
        this.javaRuntime = new JavaRuntimeManager(data);
        this.verifiedFilesPath = data.cacheDir.resolve("verified-downloads.json");
        this.versionManifestPath = data.cacheDir.resolve("minecraft-version-manifest.json");
        Map<String, Object> saved = Json.object(Json.read(verifiedFilesPath, Json.map()));
        Map<String, Object> entries = Json.object(saved.get("files"));
        String root = data.root.toAbsolutePath().normalize().toString();
        entries.forEach((path, stamp) -> {
            String value = Json.string(stamp, "");
            if (path.startsWith(root) && !value.isBlank()) verifiedFiles.put(path, value);
        });
    }
    List<VersionEntry> versions(boolean includeSnapshots) throws IOException, InterruptedException {
        Map<String, Object> manifest = versionManifest();
        List<VersionEntry> result = new ArrayList<>();
        for (Object value : Json.array(manifest.get("versions"))) {
            Map<String, Object> row = Json.object(value);
            String type = Json.string(row.get("type"), "release");
            if (!includeSnapshots && !"release".equals(type)) continue;
            result.add(new VersionEntry(Json.string(row.get("id"), ""), type,
                    Json.string(row.get("url"), ""), Json.string(row.get("sha1"), ""),
                    Json.string(row.get("releaseTime"), "")));
        }
        return result;
    }
    String latestRelease() throws IOException, InterruptedException {
        Map<String, Object> manifest = versionManifest();
        return Json.string(Json.object(manifest.get("latest")).get("release"), "");
    }
    Set<String> fabricGameVersions() throws IOException, InterruptedException {
        Set<String> result = new java.util.HashSet<>();
        for (Object item : Json.array(getValue(FABRIC_META + "/versions/game")))
            result.add(Json.string(Json.object(item).get("version"), ""));
        if (result.isEmpty()) throw new IOException("Fabric returned no game versions.");
        return result;
    }
    String latestFabricLoader(String minecraftVersion) throws IOException, InterruptedException {
        List<Object> loaders = Json.array(getValue(FABRIC_META + "/versions/loader/" + encodePath(minecraftVersion)));
        for (Object item : loaders) {
            Map<String, Object> row = Json.object(item);
            Map<String, Object> loader = Json.object(row.get("loader"));
            if (Json.bool(loader.get("stable"), false)) return Json.string(loader.get("version"), "");
        }
        if (!loaders.isEmpty()) return Json.string(Json.object(Json.object(loaders.get(0)).get("loader")).get("version"), "");
        throw new IOException("Fabric has no compatible loader build for Minecraft " + minecraftVersion);
    }
    Process launch(LauncherData.Build build, LauncherData.Account account, ElySession ely,
                   Progress progress) throws Exception {
        progress.update(0.01, "Reading Minecraft metadata…");
        Map<String, Object> manifest = versionManifest();
        Map<String, Object> versionEntry = null;
        for (Object item : Json.array(manifest.get("versions"))) {
            Map<String, Object> row = Json.object(item);
            if (build.minecraftVersion.equals(Json.string(row.get("id"), ""))) { versionEntry = row; break; }
        }
        if (versionEntry == null) throw new IOException("Minecraft version was not found in Mojang's version manifest: " + build.minecraftVersion);
        String versionUrl = Json.string(versionEntry.get("url"), "");
        String expectedSha = Json.string(versionEntry.get("sha1"), "");
        Path baseJson = data.versionsDir.resolve(build.minecraftVersion).resolve(build.minecraftVersion + ".json");
        String versionJsonText;
        if (Files.isRegularFile(baseJson) && !expectedSha.isBlank() && hashMatches(baseJson, expectedSha)) {
            // Version JSON is immutable for a Minecraft version; reuse its verified local copy.
            versionJsonText = Files.readString(baseJson, StandardCharsets.UTF_8);
            progress.log("Using cached Minecraft metadata for " + build.minecraftVersion + ".");
        } else {
            versionJsonText = getText(versionUrl);
            if (!expectedSha.isBlank() && !hashMatchesText(versionJsonText, expectedSha))
                throw new IOException("Minecraft metadata checksum verification failed for " + build.minecraftVersion + ".");
            writeText(baseJson, versionJsonText);
        }
        Map<String, Object> base = Json.object(Json.parse(versionJsonText));
        if (!expectedSha.isBlank()) progress.log("Mojang metadata SHA-1: " + expectedSha);
        Map<String, Object> fabric = null;
        if ("fabric".equalsIgnoreCase(build.loader)) {
            String loaderVersion = build.loaderVersion;
            if (loaderVersion == null || loaderVersion.isBlank()) {
                loaderVersion = latestFabricLoader(build.minecraftVersion);
                build.loaderVersion = loaderVersion;
            }
            String fabricUrl = FABRIC_META + "/versions/loader/" + encodePath(build.minecraftVersion) + "/"
                    + encodePath(loaderVersion) + "/profile/json";
            fabric = getJson(fabricUrl);
            progress.log("Fabric loader " + loaderVersion + " selected.");
        }
        String requiredJava = Json.string(Json.object(base.get("javaVersion")).get("majorVersion"), "").trim();
        int requiredMajor = requiredJava.isBlank() ? 8 : safeInt(requiredJava, -1);
        if (requiredMajor < 8 || requiredMajor > 99)
            throw new IOException("Minecraft metadata contains an invalid required Java version: " + requiredJava);
        Path javaExe;
        if (data.javaPath != null && !data.javaPath.isBlank()) {
            javaExe = resolveJava(data.javaPath);
            int actualMajor = javaMajor(javaExe, true);
            if (actualMajor < requiredMajor) {
                throw new IOException("Minecraft " + build.minecraftVersion + " requires Java " + requiredMajor
                        + ", but the selected runtime is Java " + actualMajor + ". Install Java " + requiredMajor
                        + " or choose it in Settings → Java executable.");
            }
        } else {
            javaExe = javaRuntime.ensureJava(requiredMajor, progress);
        }
        Files.createDirectories(build.gameDir(data));
        Path versionDir = data.versionsDir.resolve(build.minecraftVersion);
        Files.createDirectories(versionDir);
        Path clientJar = versionDir.resolve(build.minecraftVersion + ".jar");
        Map<String, Object> downloads = Json.object(base.get("downloads"));
        Map<String, Object> client = Json.object(downloads.get("client"));
        download(Json.string(client.get("url"), ""), clientJar,
                Json.string(client.get("sha1"), ""), Json.longValue(client.get("size"), -1), progress, "Minecraft client");
        Map<String, Object> patch = null;
        boolean forge = "forge".equalsIgnoreCase(build.loader);
        if (forge || "optifine".equalsIgnoreCase(build.loader)) {
            if (requiredMajor <= 8 && javaMajor(javaExe, true) > 8) {
                throw new IOException(Loaders.title(build.loader) + " for Minecraft " + build.minecraftVersion
                        + " needs Java 8. Clear the Java path in Settings and turn on auto-download.");
            }
            patch = forge ? Loaders.installForge(data, build, javaExe, progress)
                    : Loaders.installOptifine(data, build, javaExe, clientJar, progress);
        }
        List<Map<String, Object>> libraries = new ArrayList<>();
        Set<String> replaced = new java.util.HashSet<>();
        if (patch != null) {
            for (Object lib : Json.array(patch.get("libraries"))) {
                Map<String, Object> item = Json.object(lib);
                if (!allowed(item.get("rules")) || Boolean.FALSE.equals(item.get("clientreq"))) continue;
                libraries.add(item);
                replaced.add(libraryKey(item));
            }
        }
        for (Object lib : Json.array(base.get("libraries"))) {
            Map<String, Object> item = Json.object(lib);
            if (allowed(item.get("rules")) && (item.get("natives") != null || !replaced.contains(libraryKey(item)))) libraries.add(item);
        }
        if (fabric != null) {
            for (Object lib : Json.array(fabric.get("libraries"))) {
                Map<String, Object> item = Json.object(lib);
                if (allowed(item.get("rules"))) libraries.add(item);
            }
        }
        Set<Path> classpath = new LinkedHashSet<>();
        Path nativesDir = versionDir.resolve("natives-" + osKey() + "-" + System.getProperty("os.arch", "x64"));
        Files.createDirectories(nativesDir);
        List<RunnableDownload> libraryTasks = new ArrayList<>();
        List<Path> nativeArchives = new ArrayList<>();
        for (Map<String, Object> library : libraries) {
            Map<String, Object> libDownloads = Json.object(library.get("downloads"));
            Map<String, Object> artifact = Json.object(libDownloads.get("artifact"));
            if (!artifact.isEmpty()) {
                Path target = libraryPath(artifact, library);
                if (target != null) {
                    classpath.add(target);
                    libraryTasks.add(new RunnableDownload(Json.string(artifact.get("url"), ""), target,
                            Json.string(artifact.get("sha1"), ""), Json.longValue(artifact.get("size"), -1),
                            "Library " + target.getFileName()));
                }
            } else if (library.get("downloads") == null) {
                Path target = mavenPath(library);
                String url = mavenUrl(library, target);
                if (target != null && url != null) {
                    classpath.add(target);
                    libraryTasks.add(new RunnableDownload(url, target, "", -1, "Library " + target.getFileName()));
                }
            }
            Map<String, Object> classifiers = Json.object(libDownloads.get("classifiers"));
            String nativeKey = nativeClassifier(Json.object(library.get("natives")));
            if (nativeKey != null) {
                Map<String, Object> classifier = Json.object(classifiers.get(nativeKey));
                if (!classifier.isEmpty()) {
                    Path nativeJar = libraryPath(classifier, library);
                    if (nativeJar != null) {
                        nativeArchives.add(nativeJar);
                        libraryTasks.add(new RunnableDownload(Json.string(classifier.get("url"), ""), nativeJar,
                                Json.string(classifier.get("sha1"), ""), Json.longValue(classifier.get("size"), -1),
                                "Native library " + nativeJar.getFileName()));
                    }
                }
            }
        }
        runDownloads(libraryTasks, progress, 0.06, 0.35);
        extractNativesCached(nativeArchives, nativesDir);
        progress.update(0.42, "Preparing game assets…");
        String assetIndexId = "";
        Map<String, Object> assetIndex = Json.object(base.get("assetIndex"));
        if (!assetIndex.isEmpty()) {
            assetIndexId = Json.string(assetIndex.get("id"), build.minecraftVersion);
            if (!LauncherData.safeFolder(assetIndexId)) throw new IOException("Minecraft metadata contains an unsafe asset-index identifier.");
            Path indexPath = data.assetsDir.resolve("indexes").resolve(assetIndexId + ".json");
            download(Json.string(assetIndex.get("url"), ""), indexPath,
                    Json.string(assetIndex.get("sha1"), ""), Json.longValue(assetIndex.get("size"), -1),
                    progress, "Asset index");
            Map<String, Object> index = Json.object(Json.read(indexPath, Json.map()));
            Map<String, Object> objects = Json.object(index.get("objects"));
            List<RunnableDownload> assetTasks = new ArrayList<>();
            for (Object value : objects.values()) {
                Map<String, Object> object = Json.object(value);
                String hash = Json.string(object.get("hash"), "");
                if (!hash.matches("(?i)[0-9a-f]{40}")) throw new IOException("Minecraft asset index contains an invalid SHA-1 hash.");
                Path target = data.assetsDir.resolve("objects").resolve(hash.substring(0, 2)).resolve(hash);
                String url = "https://resources.download.minecraft.net/" + hash.substring(0, 2) + "/" + hash;
                assetTasks.add(new RunnableDownload(url, target, hash,
                        Json.longValue(object.get("size"), -1), "Asset " + hash));
            }
            runDownloads(assetTasks, progress, 0.44, 0.78);
            boolean resources = Json.bool(index.get("map_to_resources"), false);
            if (resources || Json.bool(index.get("virtual"), false)) {
                Path legacyRoot = (resources ? build.gameDir(data).resolve("resources")
                        : legacyAssets(build, assetIndexId)).toAbsolutePath().normalize();
                for (Map.Entry<String, Object> entry : objects.entrySet()) {
                    Map<String, Object> object = Json.object(entry.getValue());
                    String hash = Json.string(object.get("hash"), "");
                    if (hash.length() < 2) continue;
                    Path source = data.assetsDir.resolve("objects").resolve(hash.substring(0, 2)).resolve(hash);
                    Path target = legacyRoot.resolve(entry.getKey()).normalize();
                    if (!target.startsWith(legacyRoot) || !Files.isRegularFile(source)) continue;
                    if (Files.isRegularFile(target) && Files.size(target) == Files.size(source)) continue;
                    Files.createDirectories(target.getParent());
                    Files.copy(source, target, StandardCopyOption.REPLACE_EXISTING);
                }
            }
        }
        Path loggingPath = downloadLogging(base, versionDir, progress);
        List<String> jvm = new ArrayList<>();
        List<String> game = new ArrayList<>();
        Map<String, Object> baseArgs = Json.object(base.get("arguments"));
        if (baseArgs.isEmpty()) {
            addLegacyArgs(game, Json.string(base.get("minecraftArguments"), ""));
        } else {
            appendArguments(jvm, baseArgs.get("jvm"));
            appendArguments(game, baseArgs.get("game"));
        }
        String mainClass = Json.string(base.get("mainClass"), "net.minecraft.client.main.Main");
        if (fabric != null) {
            mainClass = Json.string(fabric.get("mainClass"), mainClass);
            Map<String, Object> fabricArgs = Json.object(fabric.get("arguments"));
            appendArguments(jvm, fabricArgs.get("jvm"));
            appendArguments(game, fabricArgs.get("game"));
        }
        if (patch != null) {
            mainClass = Json.string(patch.get("mainClass"), mainClass);
            String legacy = Json.string(patch.get("minecraftArguments"), "");
            if (!legacy.isBlank()) {        // old Forge lists every game argument again
                game.clear();
                addLegacyArgs(game, legacy);
            }
            Map<String, Object> patchArgs = Json.object(patch.get("arguments"));
            appendArguments(jvm, patchArgs.get("jvm"));
            appendArguments(game, patchArgs.get("game"));
            for (Object argument : Json.array(patch.get("extraGameArgs"))) game.add(String.valueOf(argument));
        }
        String uuid = ely == null ? account.offlineUuid() : ely.uuid();
        String username = ely == null ? account.username : ely.username();
        String token = ely == null ? "0" : ely.accessToken();
        String javaExecutable = javaExe.toAbsolutePath().toString();
        List<String> command = new ArrayList<>();
        command.add(javaExecutable);
        command.add("-Xms512M");
        command.add("-Xmx" + data.clampRam(data.ramGb) + "G");
        command.add("-Djava.library.path=" + nativesDir.toAbsolutePath());
        if (ely != null) {
            Path injector = ensureAuthlibInjector(progress);
            command.add("-javaagent:" + injector.toAbsolutePath() + "=ely.by");
        }
        command.addAll(splitArgs(data.jvmArgs));
        Map<String, String> replacements = new HashMap<>();
        replacements.put("${auth_player_name}", username);
        replacements.put("${version_name}", fabric == null ? build.minecraftVersion : Json.string(fabric.get("id"), "fabric-loader-" + build.loaderVersion + "-" + build.minecraftVersion));
        replacements.put("${library_directory}", data.librariesDir.toAbsolutePath().toString());
        replacements.put("${game_directory}", build.gameDir(data).toAbsolutePath().toString());
        replacements.put("${assets_root}", data.assetsDir.toAbsolutePath().toString());
        replacements.put("${assets_index_name}", assetIndexId);
        replacements.put("${auth_uuid}", uuid);
        replacements.put("${auth_access_token}", token);
        replacements.put("${clientid}", "");
        replacements.put("${auth_xuid}", "");
        replacements.put("${user_type}", ely == null ? "legacy" : "legacy");
        replacements.put("${version_type}", Json.string(base.get("type"), "release"));
        replacements.put("${natives_directory}", nativesDir.toAbsolutePath().toString());
        replacements.put("${launcher_name}", "4Dan Launcher");
        replacements.put("${launcher_version}", "2.1.0");
        replacements.put("${classpath_separator}", FileSeparator.VALUE);
        String cp = classpath.stream().filter(Files::isRegularFile).map(p -> p.toAbsolutePath().toString())
                .collect(java.util.stream.Collectors.joining(FileSeparator.VALUE));
        replacements.put("${classpath}", cp + (cp.isBlank() ? "" : FileSeparator.VALUE) + clientJar.toAbsolutePath());
        replacements.put("${user_properties}", "{}");
        replacements.put("${auth_session}", token);
        replacements.put("${game_assets}", legacyAssets(build, assetIndexId).toAbsolutePath().toString());
        boolean hasClasspath = false;
        for (String arg : jvm) {
            if ("-cp".equals(arg) || "-classpath".equals(arg)) hasClasspath = true;
            String value = replace(arg, replacements);
            if (loggingPath != null) value = value.replace("${path}", loggingPath.toAbsolutePath().toString());
            command.add(value);
        }
        if (!hasClasspath) {
            command.add("-cp");
            command.add(replacements.get("${classpath}"));
        }
        command.add(mainClass);
        for (String arg : game) command.add(replace(arg, replacements));
        if (game.stream().noneMatch(a -> a.equals("--username") || a.contains("${auth_player_name}"))) {
            Collections.addAll(command, "--username", username, "--version", build.minecraftVersion,
                    "--gameDir", build.gameDir(data).toAbsolutePath().toString(), "--assetsDir", data.assetsDir.toAbsolutePath().toString(),
                    "--uuid", uuid, "--accessToken", token, "--userType", "legacy");
            if (!assetIndexId.isBlank()) Collections.addAll(command, "--assetIndex", assetIndexId);
        }
        saveVerifiedFiles();
        progress.update(0.91, "Starting Minecraft…");
        progress.log("Launching " + build.displayName());
        progress.log("Java: " + javaExecutable);
        progress.log("Game directory: " + build.gameDir(data));
        ProcessBuilder builder = new ProcessBuilder(command);
        builder.directory(build.gameDir(data).toFile());
        builder.redirectErrorStream(true);
        Process process = builder.start();
        try {
            markInstalled(build);
        } catch (IOException markerError) {
            progress.log("Minecraft started, but the installed-build marker could not be saved: " + markerError.getMessage());
        }
        return process;
    }
    private static String stamp(LauncherData.Build build) {
        return build.minecraftVersion + "|" + build.loader + "|" + build.loaderVersion;
    }
    private void markInstalled(LauncherData.Build build) throws IOException {
        writeText(build.gameDir(data).resolve(".4dan-installed"), stamp(build));
    }
    static boolean isInstalled(LauncherData data, LauncherData.Build build) {
        try { return stamp(build).equals(Files.readString(build.gameDir(data).resolve(".4dan-installed")).trim()); }
        catch (IOException ex) { return false; }
    }
    /** group:artifact[:classifier], so two versions of one library are recognised. */
    private static String libraryKey(Map<String, Object> library) {
        String[] parts = Json.string(library.get("name"), "").split(":");
        if (parts.length < 3) return String.join(":", parts);
        return parts[0] + ":" + parts[1] + (parts.length > 3 ? ":" + parts[3] : "");
    }
    private Path legacyAssets(LauncherData.Build build, String assetIndexId) {
        return "pre-1.6".equals(assetIndexId) ? build.gameDir(data).resolve("resources")
                : data.assetsDir.resolve("virtual").resolve(assetIndexId.isBlank() ? "legacy" : assetIndexId);
    }
    private Path downloadLogging(Map<String, Object> base, Path versionDir, Progress progress) throws IOException, InterruptedException {
        Map<String, Object> logging = Json.object(Json.object(base.get("logging")).get("client"));
        Map<String, Object> file = Json.object(logging.get("file"));
        if (file.isEmpty()) return null;
        String id = Json.string(file.get("id"), "client-log4j.xml");
        Path root = versionDir.toAbsolutePath().normalize();
        Path target = root.resolve(id.replace('\\', '/')).normalize();
        if (id.isBlank() || !target.startsWith(root) || target.equals(root))
            throw new IOException("Unsafe logging configuration path in Minecraft metadata.");
        download(Json.string(file.get("url"), ""), target, Json.string(file.get("sha1"), ""),
                Json.longValue(file.get("size"), -1), progress, "Logging configuration");
        return target;
    }
    private Path ensureAuthlibInjector(Progress progress) throws IOException, InterruptedException {
        Map<String, Object> artifact = getJson(AUTHLIB_META);
        String url = Json.string(artifact.get("download_url"), "");
        String sha256 = Json.string(Json.object(artifact.get("checksums")).get("sha256"), "");
        if (url.isBlank()) throw new IOException("Could not find the authlib-injector download URL.");
        Path target = data.librariesDir.resolve("authlib-injector").resolve("authlib-injector.jar");
        download(url, target, sha256, progress, "Ely.by skin/authentication support");
        return target;
    }
    private void appendArguments(List<String> target, Object raw) {
        for (Object item : Json.array(raw)) {
            if (item instanceof String text) { target.add(text); continue; }
            Map<String, Object> conditional = Json.object(item);
            if (!allowed(conditional.get("rules"))) continue;
            Object value = conditional.get("value");
            if (value instanceof List<?> list) for (Object arg : list) target.add(String.valueOf(arg));
            else if (value != null) target.add(String.valueOf(value));
        }
    }
    private boolean allowed(Object rawRules) {
        List<Object> rules = Json.array(rawRules);
        if (rules.isEmpty()) return true;
        boolean result = false;
        for (Object item : rules) {
            Map<String, Object> rule = Json.object(item);
            if (!ruleMatches(rule)) continue;
            String action = Json.string(rule.get("action"), "disallow");
            result = "allow".equals(action);
        }
        return result;
    }
    private boolean ruleMatches(Map<String, Object> rule) {
        Map<String, Object> os = Json.object(rule.get("os"));
        if (!os.isEmpty()) {
            String name = Json.string(os.get("name"), "");
            if (!name.isBlank() && !name.equals(osKey())) return false;
            String arch = Json.string(os.get("arch"), "");
            if (!arch.isBlank() && !regexFinds(arch, System.getProperty("os.arch", ""))) return false;
            String version = Json.string(os.get("version"), "");
            if (!version.isBlank() && !regexFinds(version, System.getProperty("os.version", ""))) return false;
        }
        Map<String, Object> features = Json.object(rule.get("features"));
        for (Map.Entry<String, Object> feature : features.entrySet()) {
            boolean actual = false;
            if (actual != Json.bool(feature.getValue(), false)) return false;
        }
        return true;
    }
    private static boolean regexFinds(String pattern, String value) {
        try { return Pattern.compile(pattern).matcher(value).find(); }
        catch (java.util.regex.PatternSyntaxException ex) { return false; }
    }

    private String nativeClassifier(Map<String, Object> natives) {
        String template = Json.string(natives.get(osKey()), "");
        if (template.isBlank()) return null;
        String arch = System.getProperty("os.arch", "").contains("64") ? "64" : "32";
        return template.replace("${arch}", arch);
    }
    private Path libraryPath(Map<String, Object> artifact, Map<String, Object> library) {
        String path = Json.string(artifact.get("path"), "");
        if (path.isBlank()) return mavenPath(library);
        Path root = data.librariesDir.toAbsolutePath().normalize();
        Path target = root.resolve(path.replace('\\', '/').replace('/', java.io.File.separatorChar)).normalize();
        return target.startsWith(root) ? target : null;
    }
    private Path mavenPath(Map<String, Object> library) {
        String name = Json.string(library.get("name"), "");
        String[] parts = name.split(":", -1);
        if (parts.length < 3 || parts.length > 4) return null;
        for (String part : parts) {
            if (part.isBlank() || part.equals(".") || part.equals("..")
                    || part.indexOf('/') >= 0 || part.indexOf('\\') >= 0) return null;
        }
        String group = parts[0].replace('.', '/');
        for (String segment : group.split("/")) if (segment.isBlank() || segment.equals("..")) return null;
        String artifact = parts[1];
        String version = parts[2];
        String classifier = parts.length > 3 ? "-" + parts[3] : "";
        Path root = data.librariesDir.toAbsolutePath().normalize();
        Path target = root.resolve(group).resolve(artifact).resolve(version)
                .resolve(artifact + "-" + version + classifier + ".jar").normalize();
        return target.startsWith(root) ? target : null;
    }
    private String mavenUrl(Map<String, Object> library, Path target) {
        String repo = Json.string(library.get("url"), "https://libraries.minecraft.net/").trim();
        if (repo.startsWith("http://")) repo = "https://" + repo.substring("http://".length());
        repo = repo.replace("https://files.minecraftforge.net/maven/", "https://maven.minecraftforge.net/");
        try {
            URI repository = URI.create(repo);
            if (!"https".equalsIgnoreCase(repository.getScheme()) || repository.getHost() == null
                    || repository.getUserInfo() != null) return null;
        } catch (IllegalArgumentException ex) { return null; }
        if (!repo.endsWith("/")) repo += "/";
        return repo + data.librariesDir.relativize(target).toString().replace(java.io.File.separatorChar, '/');
    }
    private record RunnableDownload(String url, Path path, String sha1, long size, String description) {}
    private void runDownloads(List<RunnableDownload> tasks, Progress progress, double start, double end) throws IOException, InterruptedException {
        if (tasks.isEmpty()) { progress.update(end, "Files are ready."); return; }
        Map<Path, RunnableDownload> unique = new java.util.LinkedHashMap<>();
        for (RunnableDownload task : tasks) unique.putIfAbsent(task.path().toAbsolutePath().normalize(), task);
        tasks = unique.values().stream().filter(task -> needsDownload(task)).toList();
        if (tasks.isEmpty()) { progress.update(end, "All game files are already prepared."); return; }
        // Downloads are network-bound, so keep several requests active even on small CPUs.
        ExecutorService pool = Executors.newFixedThreadPool(Math.min(8, Math.max(4, Runtime.getRuntime().availableProcessors())));
        CompletionService<Void> completion = new ExecutorCompletionService<>(pool);
        List<Future<Void>> submitted = new ArrayList<>();
        for (RunnableDownload task : tasks) {
            submitted.add(completion.submit(() -> {
                download(task.url(), task.path(), task.sha1(), task.size(), progress, task.description());
                return null;
            }));
        }
        int finished = 0;
        boolean completed = false;
        try {
            while (finished < submitted.size()) {
                Future<Void> future = completion.take();
                try { future.get(); }
                catch (ExecutionException ex) {
                    Throwable cause = ex.getCause();
                    if (cause instanceof IOException io) throw io;
                    if (cause instanceof InterruptedException interrupted) throw interrupted;
                    throw new IOException("Download failed: " + cause.getMessage(), cause);
                }
                finished++;
                if (finished % 10 == 0 || finished == submitted.size()) {
                    double fraction = start + (end - start) * finished / submitted.size();
                    progress.update(fraction, "Preparing files " + finished + " / " + submitted.size());
                }
            }
            completed = true;
        } finally {
            if (!completed) submitted.forEach(task -> task.cancel(true));
            pool.shutdownNow();
            if (!pool.awaitTermination(10, TimeUnit.SECONDS))
                progress.log("Some download workers did not stop promptly after cancellation.");
        }
    }
    private boolean needsDownload(RunnableDownload task) {
        try { return !isCachedFileValid(task.path(), task.sha1(), task.size()); }
        catch (IOException ex) { return true; }
    }

    private void download(String url, Path target, String expectedHash, Progress progress, String label) throws IOException, InterruptedException {
        download(url, target, expectedHash, -1, progress, label);
    }

    private void download(String url, Path target, String expectedHash, long expectedSize,
                          Progress progress, String label) throws IOException, InterruptedException {
        Files.createDirectories(target.toAbsolutePath().getParent());
        // Installer-created artifacts have no URL/hash; downloaded files are checked against
        // Mojang's published size and digest. A small persistent stamp avoids re-hashing them
        // on every launch while still detecting files changed outside the launcher.
        if (isCachedFileValid(target, expectedHash, expectedSize)) return;
        Files.deleteIfExists(target);
        if (url == null || url.isBlank()) throw new IOException("No download URL for " + label);
        for (int attempt = 1; ; attempt++) {
            Path temp = target.resolveSibling(target.getFileName() + "." + System.nanoTime() + ".part");
            try {
                URI downloadUri = httpsUri(url, label);
                HttpRequest request = HttpRequest.newBuilder(downloadUri).timeout(Duration.ofMinutes(5))
                        .header("User-Agent", USER_AGENT).GET().build();
                HttpResponse<InputStream> response = HTTP.send(request, HttpResponse.BodyHandlers.ofInputStream());
                int status = response.statusCode();
                try (InputStream in = new BufferedInputStream(response.body())) {
                    if (status < 200 || status >= 300) {
                        String message = "Download failed for " + label + " (HTTP " + status + ")";
                        if (status < 500 && status != 408 && status != 429) throw new Refused(message);
                        throw new IOException(message);
                    }
                    Files.copy(in, temp, StandardCopyOption.REPLACE_EXISTING);
                }
                if (expectedSize > 0 && Files.size(temp) != expectedSize)
                    throw new IOException("Downloaded size mismatch for " + label);
                if (expectedHash != null && !expectedHash.isBlank() && !hashMatches(temp, expectedHash))
                    throw new IOException("Checksum verification failed for " + label);
                try { Files.move(temp, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE); }
                catch (IOException ignored) { Files.move(temp, target, StandardCopyOption.REPLACE_EXISTING); }
                rememberVerified(target, expectedHash, expectedSize);
                return;
            } catch (IOException ex) {
                if (ex instanceof Refused || attempt >= ATTEMPTS) throw ex;
                progress.log("Retrying " + label + " (" + ex.getMessage() + ")");
                Thread.sleep(1500L * attempt);
            } finally {
                Files.deleteIfExists(temp);
            }
        }
    }
    private boolean isCachedFileValid(Path file, String expectedHash, long expectedSize) throws IOException {
        if (!Files.isRegularFile(file)) return false;
        long size = Files.size(file);
        if (size <= 0 || expectedSize > 0 && size != expectedSize) return false;
        if (expectedHash == null || expectedHash.isBlank()) return true;
        String key = file.toAbsolutePath().normalize().toString();
        String stamp = fileStamp(file, size, expectedHash);
        if (stamp.equals(verifiedFiles.get(key))) return true;
        if (!hashMatches(file, expectedHash)) {
            verifiedFiles.remove(key);
            verifiedFilesDirty.set(true);
            return false;
        }
        verifiedFiles.put(key, stamp);
        verifiedFilesDirty.set(true);
        return true;
    }

    private void rememberVerified(Path file, String expectedHash, long expectedSize) throws IOException {
        if (expectedHash == null || expectedHash.isBlank()) return;
        long size = Files.size(file);
        verifiedFiles.put(file.toAbsolutePath().normalize().toString(), fileStamp(file, size, expectedHash));
        verifiedFilesDirty.set(true);
    }

    private static String fileStamp(Path file, long size, String expectedHash) throws IOException {
        return size + ":" + Files.getLastModifiedTime(file) + ":" + expectedHash.toLowerCase(Locale.ROOT);
    }

    private void saveVerifiedFiles() {
        if (!verifiedFilesDirty.getAndSet(false)) return;
        Json.write(verifiedFilesPath, Json.map("files", new java.util.TreeMap<>(verifiedFiles)));
    }

    private static final class Refused extends IOException {
        Refused(String message) { super(message); }
    }
    private static boolean hashMatches(Path file, String expected) throws IOException {
        if (expected == null || !(expected.matches("(?i)[0-9a-f]{40}") || expected.matches("(?i)[0-9a-f]{64}"))) return false;
        String algorithm = expected.length() == 64 ? "SHA-256" : "SHA-1";
        try (InputStream in = Files.newInputStream(file)) {
            MessageDigest digest = MessageDigest.getInstance(algorithm);
            byte[] buffer = new byte[64 * 1024];
            int read;
            while ((read = in.read(buffer)) != -1) digest.update(buffer, 0, read);
            String actual = java.util.HexFormat.of().formatHex(digest.digest());
            return actual.equalsIgnoreCase(expected);
        } catch (java.security.NoSuchAlgorithmException ex) { throw new IOException(ex); }
    }

    private static boolean hashMatchesText(String text, String expected) throws IOException {
        String algorithm = expected.length() == 64 ? "SHA-256" : "SHA-1";
        try {
            byte[] digest = MessageDigest.getInstance(algorithm).digest(text.getBytes(StandardCharsets.UTF_8));
            return java.util.HexFormat.of().formatHex(digest).equalsIgnoreCase(expected);
        } catch (java.security.NoSuchAlgorithmException ex) { throw new IOException(ex); }
    }

    private void extractNativesCached(List<Path> archives, Path target) throws IOException {
        Files.createDirectories(target);
        List<Path> ordered = archives.stream().filter(Files::isRegularFile)
                .map(path -> path.toAbsolutePath().normalize()).distinct().sorted().toList();
        StringBuilder fingerprint = new StringBuilder();
        for (Path archive : ordered) {
            fingerprint.append(archive).append('|').append(Files.size(archive)).append('|')
                    .append(Files.getLastModifiedTime(archive)).append('\n');
        }
        Path marker = target.resolve(".4dan-native-set");
        if (Files.isRegularFile(marker) && Files.readString(marker).equals(fingerprint.toString())) return;

        // The native directory is specific to one Minecraft version and platform. Rebuild it
        // as a set so files from a previous loader version cannot shadow current native binaries.
        try (var walk = Files.walk(target)) {
            for (Path path : walk.sorted(java.util.Comparator.reverseOrder()).toList()) {
                if (!path.equals(target)) Files.deleteIfExists(path);
            }
        }
        for (Path archive : ordered) extractNatives(archive, target);
        Files.writeString(marker, fingerprint.toString(), StandardCharsets.UTF_8);
    }

    private void extractNatives(Path archive, Path target) throws IOException {
        if (!Files.isRegularFile(archive)) return;
        Files.createDirectories(target);
        try (ZipInputStream zip = new ZipInputStream(Files.newInputStream(archive))) {
            ZipEntry entry;
            while ((entry = zip.getNextEntry()) != null) {
                if (entry.isDirectory()) continue;
                String name = entry.getName().replace('\\', '/');
                if (name.startsWith("META-INF/") || name.contains("../") || name.startsWith("/")) continue;
                Path out = target.resolve(name).normalize();
                if (!out.startsWith(target.normalize())) continue;
                Files.createDirectories(out.getParent());
                Files.copy(zip, out, StandardCopyOption.REPLACE_EXISTING);
            }
        }
    }
    private Map<String, Object> versionManifest() throws IOException, InterruptedException {
        Map<String, Object> saved = Json.object(Json.read(versionManifestPath, Json.map()));
        Map<String, Object> cached = Json.object(saved.get("manifest"));
        long fetchedAt = Json.longValue(saved.get("fetchedAt"), 0);
        if (!Json.array(cached.get("versions")).isEmpty()) {
            if (fetchedAt <= 0 || System.currentTimeMillis() - fetchedAt > MANIFEST_TTL_MILLIS) refreshManifestInBackground();
            return cached;
        }
        Map<String, Object> fresh = getJson(MANIFEST_URL);
        if (Json.array(fresh.get("versions")).isEmpty()) throw new IOException("Mojang returned an empty Minecraft version manifest.");
        saveVersionManifest(fresh);
        return fresh;
    }

    private void refreshManifestInBackground() {
        if (!manifestRefreshInFlight.compareAndSet(false, true)) return;
        try {
            MANIFEST_REFRESH.execute(() -> {
                try {
                    Map<String, Object> fresh = getJson(MANIFEST_URL);
                    if (!Json.array(fresh.get("versions")).isEmpty()) saveVersionManifest(fresh);
                } catch (Exception ignored) {
                    // A stale manifest is still useful offline; try again the next time it is needed.
                } finally {
                    manifestRefreshInFlight.set(false);
                }
            });
        } catch (java.util.concurrent.RejectedExecutionException ex) {
            manifestRefreshInFlight.set(false);
        }
    }

    private void saveVersionManifest(Map<String, Object> manifest) {
        Json.write(versionManifestPath, Json.map("fetchedAt", System.currentTimeMillis(), "manifest", manifest));
    }

    private Map<String, Object> getJson(String url) throws IOException, InterruptedException {
        return Json.object(getValue(url));
    }
    private Object getValue(String url) throws IOException, InterruptedException {
        return Json.parse(getText(url));
    }
    private String getText(String url) throws IOException, InterruptedException {
        HttpRequest request = HttpRequest.newBuilder(httpsUri(url, "metadata request")).timeout(Duration.ofSeconds(45))
                .header("User-Agent", USER_AGENT).GET().build();
        HttpResponse<String> response = null;
        for (int attempt = 1; response == null; attempt++) {
            try { response = HTTP.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8)); }
            catch (IOException ex) {
                if (attempt >= ATTEMPTS) throw ex;
                Thread.sleep(1500L * attempt);
            }
        }
        if (response.statusCode() < 200 || response.statusCode() >= 300)
            throw new IOException("Request failed (HTTP " + response.statusCode() + "): " + url);
        return response.body();
    }
    private static URI httpsUri(String raw, String label) throws IOException {
        try {
            URI uri = URI.create(raw == null ? "" : raw);
            if (!"https".equalsIgnoreCase(uri.getScheme()) || uri.getHost() == null || uri.getUserInfo() != null)
                throw new IOException("Refusing an unsafe download URL for " + label + ".");
            return uri;
        } catch (IllegalArgumentException ex) {
            throw new IOException("Invalid download URL for " + label + ".", ex);
        }
    }

    private static void writeText(Path path, String text) throws IOException {
        Files.createDirectories(path.getParent());
        Files.writeString(path, text, StandardCharsets.UTF_8);
    }
    private static String replace(String source, Map<String, String> values) {
        String result = source;
        for (Map.Entry<String, String> entry : values.entrySet()) result = result.replace(entry.getKey(), entry.getValue());
        return result;
    }
    private static void addLegacyArgs(List<String> target, String raw) {
        if (raw == null || raw.isBlank()) return;
        target.addAll(splitArgs(raw));
    }
    static List<String> splitArgs(String raw) {
        List<String> result = new ArrayList<>();
        if (raw == null || raw.isBlank()) return result;
        StringBuilder current = new StringBuilder();
        boolean quoted = false;
        char quote = 0;
        boolean escaped = false;
        for (char c : raw.toCharArray()) {
            if (escaped) { current.append(c); escaped = false; continue; }
            if (c == '\\') { escaped = true; continue; }
            if (quoted) {
                if (c == quote) quoted = false; else current.append(c);
            } else if (c == '"' || c == '\'') { quoted = true; quote = c; }
            else if (Character.isWhitespace(c)) {
                if (!current.isEmpty()) { result.add(current.toString()); current.setLength(0); }
            } else current.append(c);
        }
        if (escaped) current.append('\\');
        if (!current.isEmpty()) result.add(current.toString());
        return result;
    }
    private static String osKey() {
        String os = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
        if (os.contains("windows")) return "windows";
        if (os.contains("mac") || os.contains("darwin")) return "osx";
        return "linux";
    }
    private static int javaMajor(Path javaPath, boolean custom) throws IOException, InterruptedException {
        String version = System.getProperty("java.version", "17");
        if (!custom) return parseJavaMajor(version);
        if (!Files.isRegularFile(javaPath)) throw new IOException("The selected Java executable does not exist: " + javaPath);
        Process probe = new ProcessBuilder(javaPath.toString(), "-version").redirectErrorStream(true).start();
        java.io.ByteArrayOutputStream output = new java.io.ByteArrayOutputStream();
        Thread reader = new Thread(() -> {
            try (InputStream input = probe.getInputStream()) {
                byte[] buffer = new byte[1024];
                int count, stored = 0;
                while ((count = input.read(buffer)) != -1) {
                    int keep = Math.min(count, Math.max(0, 16 * 1024 - stored));
                    if (keep > 0) { output.write(buffer, 0, keep); stored += keep; }
                }
            } catch (IOException ignored) { }
        }, "4dan-java-version-probe");
        reader.setDaemon(true);
        reader.start();
        if (!probe.waitFor(10, TimeUnit.SECONDS)) {
            probe.destroyForcibly();
            probe.waitFor(2, TimeUnit.SECONDS);
            reader.join(1000);
            throw new IOException("Could not check the selected Java executable (timeout).");
        }
        reader.join(1500);
        String text = output.toString(StandardCharsets.UTF_8);
        if (probe.exitValue() != 0)
            throw new IOException("The selected Java executable could not run: " + javaPath);
        int major = parseJavaMajorFromOutput(text);
        if (major < 1) throw new IOException("Could not read the Java version from: " + javaPath);
        return major;
    }

    static int parseJavaMajor(String version) {
        java.util.regex.Matcher matcher = Pattern.compile("^(?:1\\.)?(\\d+)").matcher(version == null ? "" : version.trim());
        if (!matcher.find()) return 17;
        try { return Integer.parseInt(matcher.group(1)); }
        catch (NumberFormatException ex) { return 17; }
    }

    private static int parseJavaMajorFromOutput(String output) {
        java.util.regex.Matcher matcher = Pattern.compile("version\\s+\"?(\\d+)(?:\\.(\\d+))?").matcher(output);
        if (!matcher.find()) return -1;
        try {
            int first = Integer.parseInt(matcher.group(1));
            return first == 1 && matcher.group(2) != null ? Integer.parseInt(matcher.group(2)) : first;
        } catch (NumberFormatException ex) { return -1; }
    }

    private static Path resolveJava(String configured) throws IOException {
        if (configured != null && !configured.isBlank()) {
            Path custom;
            try { custom = Path.of(configured).toAbsolutePath().normalize(); }
            catch (RuntimeException ex) { throw new IOException("The configured Java path is invalid: " + configured, ex); }
            if (!Files.isRegularFile(custom)) throw new IOException("The selected Java executable does not exist: " + custom);
            if (custom.getFileName() != null && custom.getFileName().toString().equalsIgnoreCase("javaw.exe")) {
                Path consoleJava = custom.resolveSibling("java.exe");
                if (Files.isRegularFile(consoleJava)) return consoleJava;
            }
            return custom;
        }
        String home = System.getProperty("java.home");
        if (home != null) {
            Path bin = Path.of(home, "bin");
            for (String name : new String[]{"java.exe", "javaw.exe", "java"}) {
                Path candidate = bin.resolve(name);
                if (Files.isRegularFile(candidate)) return candidate;
            }
        }
        return Path.of("java");
    }
    private static int safeInt(String value, int fallback) {
        try { return Integer.parseInt(value); } catch (RuntimeException ex) { return fallback; }
    }
    private static String encodePath(String input) {
        return URLEncoder.encode(input, StandardCharsets.UTF_8).replace("+", "%20");
    }
    private static final class FileSeparator { static final String VALUE = java.io.File.pathSeparator; }
}