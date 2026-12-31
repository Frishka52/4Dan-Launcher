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
    MinecraftService(LauncherData data) {
        this.data = data;
        this.javaRuntime = new JavaRuntimeManager(data);
    }
    List<VersionEntry> versions(boolean includeSnapshots) throws IOException, InterruptedException {
        Map<String, Object> manifest = getJson(MANIFEST_URL);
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
        Map<String, Object> manifest = getJson(MANIFEST_URL);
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
        Map<String, Object> manifest = getJson(MANIFEST_URL);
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
        String requiredJava = Json.string(Json.object(base.get("javaVersion")).get("majorVersion"), "");
        int requiredMajor = safeInt(requiredJava, 8);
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
        for (Path archive : nativeArchives) extractNativesCached(archive, nativesDir);
        progress.update(0.42, "Preparing game assets…");
        String assetIndexId = "";
        Map<String, Object> assetIndex = Json.object(base.get("assetIndex"));
        if (!assetIndex.isEmpty()) {
            assetIndexId = Json.string(assetIndex.get("id"), build.minecraftVersion);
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
                if (hash.length() < 2) continue;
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
        progress.update(0.91, "Starting Minecraft…");
        progress.log("Launching " + build.displayName());
        progress.log("Java: " + javaExecutable);
        progress.log("Game directory: " + build.gameDir(data));
        ProcessBuilder builder = new ProcessBuilder(command);
        builder.directory(build.gameDir(data).toFile());
        builder.redirectErrorStream(true);
        markInstalled(build);
        return builder.start();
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
        Path target = versionDir.resolve(id);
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
            if (!arch.isBlank() && !Pattern.compile(arch).matcher(System.getProperty("os.arch", "")).find()) return false;
            String version = Json.string(os.get("version"), "");
            if (!version.isBlank() && !Pattern.compile(version).matcher(System.getProperty("os.version", "")).find()) return false;
        }
        Map<String, Object> features = Json.object(rule.get("features"));
        for (Map.Entry<String, Object> feature : features.entrySet()) {
            boolean actual = false;
            if (actual != Json.bool(feature.getValue(), false)) return false;
        }
        return true;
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
        return data.librariesDir.resolve(path.replace('/', java.io.File.separatorChar));
    }
    private Path mavenPath(Map<String, Object> library) {
        String name = Json.string(library.get("name"), "");
        String[] parts = name.split(":");
        if (parts.length < 3) return null;
        String group = parts[0].replace('.', '/');
        String artifact = parts[1];
        String version = parts[2];
        String classifier = parts.length > 3 ? "-" + parts[3] : "";
        return data.librariesDir.resolve(group + "/" + artifact + "/" + version + "/" + artifact + "-" + version + classifier + ".jar");
    }
    private String mavenUrl(Map<String, Object> library, Path target) {
        String repo = Json.string(library.get("url"), "https://libraries.minecraft.net/");
        if (!repo.endsWith("/")) repo += "/";
        repo = repo.replace("http://files.minecraftforge.net/maven/", "https://maven.minecraftforge.net/");
        return repo + data.librariesDir.relativize(target).toString().replace(java.io.File.separatorChar, '/');
    }
    private record RunnableDownload(String url, Path path, String sha1, long size, String description) {}
    private void runDownloads(List<RunnableDownload> tasks, Progress progress, double start, double end) throws IOException, InterruptedException {
        if (tasks.isEmpty()) { progress.update(end, "Files are ready."); return; }
        Map<Path, RunnableDownload> unique = new java.util.LinkedHashMap<>();
        for (RunnableDownload task : tasks) unique.putIfAbsent(task.path().toAbsolutePath().normalize(), task);
        tasks = unique.values().stream().filter(MinecraftService::needsDownload).toList();
        if (tasks.isEmpty()) { progress.update(end, "All game files are already prepared."); return; }
        // Downloads are network-bound, so keep several requests active even on small CPUs.
        ExecutorService pool = Executors.newFixedThreadPool(Math.min(8, Math.max(4, Runtime.getRuntime().availableProcessors())));
        CompletionService<Void> completion = new ExecutorCompletionService<>(pool);
        int scheduled = 0;
        for (RunnableDownload task : tasks) {
            completion.submit(() -> { download(task.url(), task.path(), task.sha1(), task.size(), progress, task.description()); return null; });
            scheduled++;
        }
        int finished = 0;
        try {
            while (finished < scheduled) {
                Future<Void> future = completion.take();
                try { future.get(); }
                catch (ExecutionException ex) {
                    Throwable cause = ex.getCause();
                    if (cause instanceof IOException io) throw io;
                    throw new IOException("Download failed: " + cause.getMessage(), cause);
                }
                finished++;
                if (finished % 10 == 0 || finished == scheduled) {
                    double fraction = start + (end - start) * finished / scheduled;
                    progress.update(fraction, "Preparing files " + finished + " / " + scheduled);
                }
            }
        } finally { pool.shutdownNow(); }
    }
    private static boolean needsDownload(RunnableDownload task) {
        try {
            if (!Files.isRegularFile(task.path()) || Files.size(task.path()) <= 0) return true;
            return task.size() > 0 && Files.size(task.path()) != task.size();
        } catch (IOException ex) { return true; }
    }

    private void download(String url, Path target, String expectedHash, Progress progress, String label) throws IOException, InterruptedException {
        download(url, target, expectedHash, -1, progress, label);
    }

    private void download(String url, Path target, String expectedHash, long expectedSize,
                          Progress progress, String label) throws IOException, InterruptedException {
        Files.createDirectories(target.toAbsolutePath().getParent());
        // Files made by the Forge or OptiFine installer are on disk and have no address.
        if (Files.isRegularFile(target) && Files.size(target) > 0
                && (expectedSize <= 0 || Files.size(target) == expectedSize)) return;
        if (Files.exists(target) && expectedSize > 0 && Files.size(target) != expectedSize) Files.deleteIfExists(target);
        if (url == null || url.isBlank()) throw new IOException("No download URL for " + label);
        for (int attempt = 1; ; attempt++) {
            Path temp = target.resolveSibling(target.getFileName() + "." + System.nanoTime() + ".part");
            try {
                HttpRequest request = HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofMinutes(5))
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
    private static final class Refused extends IOException {
        Refused(String message) { super(message); }
    }
    private static boolean hashMatches(Path file, String expected) throws IOException {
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

    private void extractNativesCached(Path archive, Path target) throws IOException {
        if (!Files.isRegularFile(archive)) return;
        Files.createDirectories(target);
        String identity;
        try {
            byte[] digest = MessageDigest.getInstance("SHA-1")
                    .digest(archive.toAbsolutePath().normalize().toString().getBytes(StandardCharsets.UTF_8));
            identity = java.util.HexFormat.of().formatHex(digest).substring(0, 16);
        } catch (java.security.NoSuchAlgorithmException ex) { throw new IOException(ex); }
        Path marker = target.resolve(".4dan-native-" + identity);
        String fingerprint = Files.size(archive) + ":" + Files.getLastModifiedTime(archive).toMillis();
        if (Files.isRegularFile(marker) && Files.readString(marker).equals(fingerprint)) return;
        extractNatives(archive, target);
        Files.writeString(marker, fingerprint, StandardCharsets.UTF_8);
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
    private Map<String, Object> getJson(String url) throws IOException, InterruptedException {
        return Json.object(getValue(url));
    }
    private Object getValue(String url) throws IOException, InterruptedException {
        return Json.parse(getText(url));
    }
    private String getText(String url) throws IOException, InterruptedException {
        HttpRequest request = HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(45))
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
        if (os.contains("win")) return "windows";
        if (os.contains("mac") || os.contains("darwin")) return "osx";
        return "linux";
    }
    private static int javaMajor(Path javaPath, boolean custom) throws IOException, InterruptedException {
        String version = System.getProperty("java.version", "17");
        if (custom) {
            if (!Files.isRegularFile(javaPath)) throw new IOException("The selected Java executable does not exist: " + javaPath);
            Process probe = new ProcessBuilder(javaPath.toString(), "-version").redirectErrorStream(true).start();
            String output;
            try (InputStream input = probe.getInputStream()) {
                output = new String(input.readAllBytes(), StandardCharsets.UTF_8);
            }
            if (!probe.waitFor(10, java.util.concurrent.TimeUnit.SECONDS)) {
                probe.destroyForcibly();
                throw new IOException("Could not check the selected Java executable (timeout).");
            }
            java.util.regex.Matcher matcher = Pattern.compile("(?:version\\s+)?\\\"?(\\d+)(?:\\.(\\d+))?").matcher(output);
            if (!matcher.find()) throw new IOException("Could not read the Java version from: " + javaPath);
            int first = Integer.parseInt(matcher.group(1));
            return first == 1 && matcher.group(2) != null ? Integer.parseInt(matcher.group(2)) : first;
        }
        String[] parts = version.split("[._-]");
        try {
            int first = Integer.parseInt(parts[0]);
            return first == 1 && parts.length > 1 ? Integer.parseInt(parts[1]) : first;
        } catch (RuntimeException ex) { return 17; }
    }
    private static Path resolveJava(String configured) {
        if (configured != null && !configured.isBlank()) {
            Path custom = Path.of(configured).toAbsolutePath().normalize();
            if (Files.isRegularFile(custom)) return custom;
        }
        String home = System.getProperty("java.home");
        if (home != null) {
            Path bin = Path.of(home, "bin");
            for (String name : new String[]{"java.exe", "javaw.exe", "java"}) {
                Path c = bin.resolve(name);
                if (Files.isRegularFile(c)) return c;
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