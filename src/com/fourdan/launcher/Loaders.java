package com.fourdan.launcher;

import java.io.*;
import java.net.URI;
import java.net.http.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.time.Duration;
import java.util.*;
import java.util.regex.*;
import java.util.concurrent.ExecutorService;
import java.util.zip.*;

final class Loaders {
    private static final String PROMOTIONS = "https://files.minecraftforge.net/net/minecraftforge/forge/promotions_slim.json";
    private static final String FORGE_MAVEN = "https://maven.minecraftforge.net/net/minecraftforge/forge/";
    private static final String OPTIFINE = "https://optifine.net/";
    private static final Pattern OPTIFINE_FILE = Pattern.compile(
            "(?i)(preview_)?(OptiFine_(\\d+(?:\\.\\d+)+)_[A-Za-z0-9_]+\\.jar)");
    private static final HttpClient HTTP = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NORMAL)
            .connectTimeout(Duration.ofSeconds(8)).build();

    private Loaders() {}

    static String title(String loader) {
        return switch (loader == null ? "" : loader.toLowerCase(Locale.ROOT)) {
            case "fabric" -> "Fabric";
            case "forge" -> "Forge";
            case "optifine" -> "OptiFine";
            default -> "Vanilla";
        };
    }

    static String shortVersion(String loader, String version) {
        if (version == null) return "";
        if (!"optifine".equalsIgnoreCase(loader)) return version.trim();
        return version.replaceFirst("^(?:preview_)?OptiFine_[0-9.]+_", "").replaceFirst("\\.jar$", "");
    }

    static boolean loadsMods(String loader) {
        return "fabric".equalsIgnoreCase(loader) || "forge".equalsIgnoreCase(loader);
    }

    private static <T> T get(String url, HttpResponse.BodyHandler<T> handler) throws IOException, InterruptedException {
        return get(url, handler, Duration.ofSeconds(12), 1);
    }

    /** Installer archives are larger and their CDN may be slow; metadata keeps the short timeout above. */
    private static <T> T get(String url, HttpResponse.BodyHandler<T> handler, Duration timeout, int attempts)
            throws IOException, InterruptedException {
        URI uri;
        try { uri = URI.create(url); }
        catch (IllegalArgumentException ex) { throw new IOException("Invalid loader metadata URL.", ex); }
        if (!"https".equalsIgnoreCase(uri.getScheme()) || uri.getHost() == null || uri.getUserInfo() != null)
            throw new IOException("Refusing an unsafe loader metadata URL.");
        HttpRequest request = HttpRequest.newBuilder(uri).timeout(timeout)
                .header("User-Agent", "Mozilla/5.0 4DanLauncher")
                .header("Accept", "application/java-archive, application/zip, */*").GET().build();
        HttpResponse<T> response = Net.send(HTTP, request, handler, attempts, 1200L);
        if (response.statusCode() == 404) throw new java.io.FileNotFoundException("HTTP 404 from " + url);
        if (response.statusCode() != 200) throw new IOException("HTTP " + response.statusCode() + " from " + url);
        return response.body();
    }

    private static boolean validArchive(Path path) {
        if (!Files.isRegularFile(path)) return false;
        try (ZipFile zip = new ZipFile(path.toFile())) { return zip.size() > 0; }
        catch (IOException ex) { return false; }
    }

    private static void save(String url, Path target) throws IOException, InterruptedException {
        if (validArchive(target)) return;
        Files.createDirectories(target.toAbsolutePath().getParent());
        Path part = target.resolveSibling(target.getFileName() + ".part");
        Files.deleteIfExists(part);
        try {
            // Do not impose the metadata timeout on installer JAR downloads. A slow Forge CDN
            // used to fail after 12 seconds and was not retried, even when the link was healthy.
            get(url, HttpResponse.BodyHandlers.ofFile(part, StandardOpenOption.CREATE,
                            StandardOpenOption.TRUNCATE_EXISTING, StandardOpenOption.WRITE),
                    Duration.ofMinutes(3), 2);
            if (!validArchive(part)) {
                throw new IOException("The download from " + url + " was not a readable JAR/ZIP archive. "
                        + "The server may have returned an HTML error page instead of the installer.");
            }
            moveReplace(part, target);
        } finally {
            Files.deleteIfExists(part);
        }
    }

    static Map<String, String> forge() throws IOException, InterruptedException {
        var promos = Json.object(Json.object(Json.parse(get(PROMOTIONS, HttpResponse.BodyHandlers.ofString()))).get("promos"));
        Map<String, String> result = new HashMap<>();
        for (String suffix : new String[]{"-latest", "-recommended"}) {
            for (var entry : promos.entrySet()) {
                String key = entry.getKey();
                if (key.endsWith(suffix) && supportedForge(key.substring(0, key.length() - suffix.length()))) {
                    result.put(key.substring(0, key.length() - suffix.length()), String.valueOf(entry.getValue()));
                }
            }
        }
        return result;
    }

    private static boolean supportedForge(String version) {
        Matcher m = Pattern.compile("1\\.(\\d+)(\\.(\\d+))?").matcher(version);
        if (!m.matches()) return version.matches("\\d{2,}\\..*");
        int minor = Integer.parseInt(m.group(1));
        return minor > 7 || minor == 7 && "10".equals(m.group(3));
    }

    static Map<String, String> optifine() throws IOException, InterruptedException {
        IOException failure = null;
        for (String endpoint : new String[]{"downloads", "downloads.php"}) {
            try {
                Map<String, String> result = parseOptifine(
                        get(OPTIFINE + endpoint, HttpResponse.BodyHandlers.ofString()));
                if (!result.isEmpty()) return result;
                failure = new IOException("OptiFine's " + endpoint + " page contained no supported build links.");
            } catch (IOException ex) {
                if (failure == null) failure = ex;
                else failure.addSuppressed(ex);
            }
        }
        throw failure == null ? new IOException("Could not load OptiFine's downloads page.") : failure;
    }

    static Map<String, String> parseOptifine(String page) {
        Map<String, String> result = new LinkedHashMap<>();
        Matcher m = OPTIFINE_FILE.matcher(page == null ? "" : page);
        while (m.find()) {
            String version = normalizeMinecraftVersion(m.group(3));
            String file = (m.group(1) == null ? "" : m.group(1)) + m.group(2);
            if (supportedForge(version)) result.putIfAbsent(version, file);
        }
        return result;
    }

    private static String normalizeMinecraftVersion(String version) {
        int firstDot = version.indexOf('.');
        int lastDot = version.lastIndexOf('.');
        return version.endsWith(".0") && lastDot > firstDot ? version.substring(0, lastDot) : version;
    }

    private static void run(List<String> command, Path folder, MinecraftService.Progress progress)
            throws IOException, InterruptedException {
        Process process = new ProcessBuilder(command).directory(folder.toFile()).redirectErrorStream(true).start();
        java.util.concurrent.ConcurrentLinkedDeque<String> tail = new java.util.concurrent.ConcurrentLinkedDeque<>();
        Thread output = new Thread(() -> {
            try (var reader = new BufferedReader(new InputStreamReader(process.getInputStream(), StandardCharsets.UTF_8))) {
                for (String line; (line = reader.readLine()) != null; ) {
                    if (tail.size() >= 40) tail.pollFirst();
                    tail.addLast(line);
                    progress.log(line);
                }
            } catch (IOException ex) {
                progress.log("Installer output stream closed: " + ex.getMessage());
            }
        }, "4dan-loader-installer-output");
        output.setDaemon(true);
        output.start();
        boolean finished;
        try {
            finished = process.waitFor(15, java.util.concurrent.TimeUnit.MINUTES);
        } catch (InterruptedException ex) {
            process.destroy();
            if (!process.waitFor(2, java.util.concurrent.TimeUnit.SECONDS)) process.destroyForcibly();
            throw ex;
        }
        if (!finished) {
            process.destroy();
            if (!process.waitFor(2, java.util.concurrent.TimeUnit.SECONDS)) process.destroyForcibly();
            output.join(2000);
            throw new IOException("Forge installer timed out after 15 minutes. Last output: " + formatTail(tail));
        }
        output.join(3000);
        if (process.exitValue() != 0) {
            throw new IOException("Forge installer failed with exit code " + process.exitValue()
                    + (tail.isEmpty() ? ". No installer output was produced." : ". Last output: " + formatTail(tail)));
        }
    }

    private static String formatTail(java.util.Collection<String> lines) {
        String joined = String.join("\n", lines);
        if (joined.length() > 5000) joined = joined.substring(joined.length() - 5000);
        return joined;
    }

    private static Map<String, Object> entry(ZipFile zip, String name) throws IOException {
        ZipEntry entry = zip.getEntry(name);
        if (entry == null) return null;
        try (InputStream in = zip.getInputStream(entry)) {
            return Json.object(Json.parse(new String(in.readAllBytes(), StandardCharsets.UTF_8)));
        }
    }

    private static void extract(ZipFile zip, String name, Path target) throws IOException {
        ZipEntry entry = zip.getEntry(name);
        if (entry == null) throw new IOException(name + " is missing from " + zip.getName());
        Files.createDirectories(target.getParent());
        try (InputStream in = zip.getInputStream(entry)) { Files.copy(in, target, StandardCopyOption.REPLACE_EXISTING); }
    }

    private static Path maven(LauncherData data, String name) throws IOException {
        return libraryPath(data, mavenRelativePath(name));
    }

    static void ensureLauncherProfiles(Path gameRoot) throws IOException {
        Files.createDirectories(gameRoot);
        Path profiles = gameRoot.resolve("launcher_profiles.json");
        Map<String, Object> root = Json.map();
        if (Files.isRegularFile(profiles)) {
            try { root.putAll(Json.object(Json.read(profiles, Json.map()))); }
            catch (RuntimeException ignored) { /* Rebuild only this launcher's private profile file. */ }
        }
        // If the legacy profile file is missing or unreadable, preserve the newer
        // Microsoft Store launcher's profiles rather than replacing them with an empty map.
        if (root.isEmpty()) {
            Path microsoftProfiles = gameRoot.resolve("launcher_profiles_microsoft_store.json");
            if (Files.isRegularFile(microsoftProfiles)) {
                try { root.putAll(Json.object(Json.read(microsoftProfiles, Json.map()))); }
                catch (RuntimeException ignored) { }
            }
        }
        if (!(root.get("profiles") instanceof Map<?, ?>)) root.put("profiles", Json.map());
        if (!(root.get("authenticationDatabase") instanceof Map<?, ?>)) root.put("authenticationDatabase", Json.map());
        if (!(root.get("launcherVersion") instanceof Map<?, ?>))
            root.put("launcherVersion", Json.map("name", "4Dan Launcher", "format", 21));
        Json.write(profiles, root);
    }

    private record ForgeLibrary(Path target, String relativePath, String url, String sha1, long size, String name) {}

    /**
     * Forge's bundled downloader has very short socket timeouts. Prepare its declared
     * client/processor libraries first, in parallel, using the launcher's retrying downloader.
     * The official installer then finds verified files in its normal libraries directory.
     */
    static void prepareForgeLibraries(ZipFile installer, LauncherData data, Map<String, Object> installProfile,
                                      MinecraftService.Progress progress) throws IOException, InterruptedException {
        List<ForgeLibrary> missing = new ArrayList<>();
        Map<Path, ForgeLibrary> unique = new LinkedHashMap<>();
        for (Object raw : Json.array(installProfile.get("libraries"))) {
            Map<String, Object> library = Json.object(raw);
            if (Boolean.FALSE.equals(library.get("clientreq"))) continue;
            Map<String, Object> downloads = Json.object(library.get("downloads"));
            Map<String, Object> artifact = Json.object(downloads.get("artifact"));
            String coordinate = Json.string(library.get("name"), "");
            String relative = Json.string(artifact.get("path"), "").trim();
            if (relative.isBlank()) relative = mavenRelativePath(coordinate);
            Path target = libraryPath(data, relative);
            String sha1 = Json.string(artifact.get("sha1"), "").trim().toLowerCase(Locale.ROOT);
            long size = Json.longValue(artifact.get("size"), -1);
            if (!sha1.isBlank() && !sha1.matches("[0-9a-f]{40}"))
                throw new IOException("Forge supplied an invalid SHA-1 for " + coordinate + ".");
            if (isValidForgeLibrary(target, sha1, size)) continue;

            // Forge installers often bundle their own Maven artifacts under /maven.
            // Extract these before going to the network, just as Forge's own downloader does.
            ZipEntry embedded = installer.getEntry("maven/" + relative);
            if (embedded != null) {
                Path part = target.resolveSibling(target.getFileName() + ".forge.part");
                Files.createDirectories(target.getParent());
                try {
                    try (InputStream in = installer.getInputStream(embedded)) {
                        Files.copy(in, part, StandardCopyOption.REPLACE_EXISTING);
                    }
                    if (isValidForgeLibrary(part, sha1, size)) {
                        moveReplace(part, target);
                        continue;
                    }
                    Files.deleteIfExists(part);
                    progress.log("Embedded Forge dependency failed validation: " + coordinate);
                } finally {
                    Files.deleteIfExists(part);
                }
            }

            String url = Json.string(artifact.get("url"), "").trim();
            if (url.isBlank()) {
                String repository = Json.string(library.get("url"), "https://libraries.minecraft.net/").trim();
                if (repository.startsWith("http://")) repository = "https://" + repository.substring("http://".length());
                repository = repository.replace("https://files.minecraftforge.net/maven/", "https://maven.minecraftforge.net/");
                if (!repository.endsWith("/")) repository += "/";
                url = repository + relative;
            }
            validateHttpsUrl(url, "Forge library " + coordinate);
            unique.putIfAbsent(target, new ForgeLibrary(target, relative, url, sha1, size,
                    coordinate.isBlank() ? target.getFileName().toString() : coordinate));
        }
        missing.addAll(unique.values());
        if (missing.isEmpty()) {
            progress.update(0.16, "Forge dependencies are already prepared.");
            return;
        }

        progress.update(0.11, "Preparing Forge dependencies (0 / " + missing.size() + ")…");
        ExecutorService pool = java.util.concurrent.Executors.newFixedThreadPool(
                Math.min(8, Math.max(2, Runtime.getRuntime().availableProcessors())), task -> {
                    Thread thread = new Thread(task, "4dan-forge-library-download");
                    thread.setDaemon(true);
                    return thread;
                });
        java.util.concurrent.CompletionService<Void> completion = new java.util.concurrent.ExecutorCompletionService<>(pool);
        List<java.util.concurrent.Future<Void>> submitted = new ArrayList<>();
        boolean completed = false;
        try {
            for (ForgeLibrary library : missing) {
                submitted.add(completion.submit(() -> {
                    downloadForgeLibrary(library);
                    return null;
                }));
            }
            int finished = 0;
            while (finished < submitted.size()) {
                java.util.concurrent.Future<Void> future = completion.take();
                try { future.get(); }
                catch (java.util.concurrent.ExecutionException ex) {
                    Throwable cause = ex.getCause();
                    if (cause instanceof InterruptedException interrupted) throw interrupted;
                    if (cause instanceof IOException io) throw io;
                    throw new IOException("Could not prepare Forge dependencies: " + cause.getMessage(), cause);
                }
                finished++;
                double fraction = 0.11 + 0.05 * finished / missing.size();
                progress.update(fraction, "Preparing Forge dependencies (" + finished + " / " + missing.size() + ")…");
            }
            completed = true;
        } finally {
            if (!completed) submitted.forEach(future -> future.cancel(true));
            pool.shutdownNow();
            if (!pool.awaitTermination(10, java.util.concurrent.TimeUnit.SECONDS))
                progress.log("Some Forge dependency downloads did not stop promptly after cancellation.");
        }
    }

    private static String mavenRelativePath(String coordinate) throws IOException {
        String[] parts = coordinate.split(":", -1);
        if (parts.length < 3 || parts.length > 4)
            throw new IOException("Forge supplied a library without a usable Maven coordinate: " + coordinate);
        for (String part : parts) {
            if (part.isBlank() || part.equals(".") || part.equals("..")
                    || part.indexOf('/') >= 0 || part.indexOf('\\') >= 0)
                throw new IOException("Forge supplied an invalid Maven coordinate: " + coordinate);
        }
        String group = parts[0].replace('.', '/');
        for (String segment : group.split("/"))
            if (segment.isBlank() || segment.equals(".") || segment.equals(".."))
                throw new IOException("Forge supplied an invalid Maven group: " + parts[0]);

        String version = parts[2];
        String classifier = parts.length == 4 ? parts[3] : "";
        String extension = "jar";
        String extensionPart = classifier.isEmpty() ? version : classifier;
        int at = extensionPart.lastIndexOf('@');
        if (at >= 0) {
            extension = extensionPart.substring(at + 1);
            if (extensionPart.substring(0, at).isBlank() || !extension.matches("[A-Za-z0-9]{1,10}"))
                throw new IOException("Forge supplied an invalid artifact extension: " + coordinate);
            if (classifier.isEmpty()) version = extensionPart.substring(0, at);
            else classifier = extensionPart.substring(0, at);
        }
        if (version.isBlank() || classifier.equals(".") || classifier.equals(".."))
            throw new IOException("Forge supplied an invalid artifact version or classifier: " + coordinate);
        String filename = parts[1] + "-" + version + (classifier.isEmpty() ? "" : "-" + classifier)
                + "." + extension;
        return group + "/" + parts[1] + "/" + version + "/" + filename;
    }

    private static Path libraryPath(LauncherData data, String relative) throws IOException {
        if (relative == null || relative.isBlank()) throw new IOException("Forge supplied an empty library path.");
        String normalized = relative.replace('\\', '/');
        Path relativePath;
        try { relativePath = Path.of(normalized); }
        catch (RuntimeException ex) { throw new IOException("Forge supplied an invalid library path: " + relative, ex); }
        if (relativePath.isAbsolute()) throw new IOException("Forge supplied an absolute library path: " + relative);
        Path root = data.librariesDir.toAbsolutePath().normalize();
        Path target = root.resolve(relativePath).normalize();
        if (!target.startsWith(root) || target.equals(root))
            throw new IOException("Forge library path escapes the libraries directory: " + relative);
        return target;
    }

    private static void validateHttpsUrl(String raw, String description) throws IOException {
        try {
            URI uri = URI.create(raw);
            if (!"https".equalsIgnoreCase(uri.getScheme()) || uri.getHost() == null || uri.getUserInfo() != null)
                throw new IOException("Refusing an unsafe download URL for " + description + ".");
        } catch (IllegalArgumentException ex) {
            throw new IOException("Invalid download URL for " + description + ".", ex);
        }
    }

    private static boolean isValidForgeLibrary(Path file, String sha1, long expectedSize) throws IOException {
        if (!Files.isRegularFile(file)) return false;
        long size = Files.size(file);
        if (size <= 0 || expectedSize > 0 && size != expectedSize) return false;
        return sha1 == null || sha1.isBlank() || sha1.equals(hashSha1(file));
    }

    private static String hashSha1(Path file) throws IOException {
        try {
            java.security.MessageDigest digest = java.security.MessageDigest.getInstance("SHA-1");
            try (InputStream in = Files.newInputStream(file)) {
                byte[] buffer = new byte[32 * 1024];
                for (int count; (count = in.read(buffer)) != -1; ) digest.update(buffer, 0, count);
            }
            return java.util.HexFormat.of().formatHex(digest.digest());
        } catch (java.security.NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-1 is not available in this Java runtime.", ex);
        }
    }

    private static void downloadForgeLibrary(ForgeLibrary library) throws IOException, InterruptedException {
        Files.createDirectories(library.target().getParent());
        Path part = library.target().resolveSibling(library.target().getFileName() + ".forge.part");
        IOException failure = null;
        try {
            for (int attempt = 1; attempt <= 3; attempt++) {
                Files.deleteIfExists(part);
                try {
                    HttpRequest request = HttpRequest.newBuilder(URI.create(library.url()))
                            .timeout(Duration.ofMinutes(2))
                            .header("User-Agent", "Mozilla/5.0 4DanLauncher")
                            .header("Accept", "application/java-archive, application/zip, */*")
                            .GET().build();
                    HttpResponse<Path> response = HTTP.send(request, HttpResponse.BodyHandlers.ofFile(part,
                            StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING, StandardOpenOption.WRITE));
                    int status = response.statusCode();
                    if (status != 200) {
                        if (status >= 400 && status < 500 && status != 408 && status != 429)
                            throw new NonRetryableDownloadException("HTTP " + status + " for " + library.name());
                        throw new IOException("HTTP " + status + " for " + library.name());
                    }
                    if (!isValidForgeLibrary(part, library.sha1(), library.size()))
                        throw new IOException("Checksum or size validation failed for " + library.name());
                    moveReplace(part, library.target());
                    return;
                } catch (NonRetryableDownloadException ex) {
                    throw ex;
                } catch (IOException ex) {
                    failure = ex;
                    if (attempt < 3) Thread.sleep(1000L * attempt);
                }
            }
            throw new IOException("Could not download Forge dependency " + library.name() + " from "
                    + library.url() + ": " + (failure == null ? "unknown network error" : failure.getMessage()), failure);
        } finally {
            Files.deleteIfExists(part);
        }
    }

    private static void moveReplace(Path source, Path target) throws IOException {
        try { Files.move(source, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE); }
        catch (AtomicMoveNotSupportedException ex) { Files.move(source, target, StandardCopyOption.REPLACE_EXISTING); }
    }

    private static final class NonRetryableDownloadException extends IOException {
        NonRetryableDownloadException(String message) { super(message); }
    }

    static Map<String, Object> installForge(LauncherData data, LauncherData.Build build, Path java,
                                            MinecraftService.Progress progress) throws IOException, InterruptedException {
        if (build.loaderVersion == null || !build.loaderVersion.matches("[A-Za-z0-9][A-Za-z0-9._+-]{0,79}")
                || build.loaderVersion.contains("..") || !LauncherData.safeFolder(build.minecraftVersion))
            throw new IOException("Invalid Forge version for Minecraft " + build.minecraftVersion + ".");
        String version = build.minecraftVersion + "-" + build.loaderVersion;
        if (!LauncherData.safeFolder("forge-" + version)) throw new IOException("Invalid Forge install path.");
        Path saved = data.versionsDir.resolve("forge-" + version).resolve("4dan-profile.json");
        if (Files.isRegularFile(saved)) {
            try {
                Map<String, Object> cached = Json.object(Json.read(saved, Json.map()));
                if (!Json.string(cached.get("mainClass"), "").isBlank()
                        && cached.get("libraries") instanceof List<?>) return cached;
            } catch (RuntimeException ignored) { }
            Files.deleteIfExists(saved);
        }
        Path installer = data.cacheDir.resolve("forge-" + version + "-installer.jar");
        progress.update(0.05, "Downloading Forge…");
        try {
            save(FORGE_MAVEN + version + "/forge-" + version + "-installer.jar", installer);
        } catch (java.io.FileNotFoundException ex) {
            String old = version + "-" + build.minecraftVersion;
            save(FORGE_MAVEN + old + "/forge-" + old + "-installer.jar", installer);
        }
        Map<String, Object> profile;
        try (ZipFile zip = new ZipFile(installer.toFile())) {
            profile = entry(zip, "version.json");
            if (profile == null) {     
                Map<String, Object> old = entry(zip, "install_profile.json");
                if (old == null) throw new IOException("Unknown Forge installer format.");
                Map<String, Object> install = Json.object(old.get("install"));
                String filePath = Json.string(install.get("filePath"), "");
                String coordinate = Json.string(install.get("path"), "");
                if (filePath.isBlank() || coordinate.isBlank()) throw new IOException("Forge installer profile is incomplete.");
                extract(zip, filePath, maven(data, coordinate));
                profile = Json.object(old.get("versionInfo"));
                if (profile.isEmpty()) throw new IOException("Forge installer did not contain version information.");
            } else {
                Map<String, Object> installProfile = entry(zip, "install_profile.json");
                if (installProfile != null)
                    prepareForgeLibraries(zip, data, installProfile, progress);
                ensureLauncherProfiles(data.gameRoot);
                progress.update(0.18, "Installing Forge components…");
                // Forge resolves relative cache artifacts against the game directory. Running
                // from the private .minecraft root also makes the target unambiguous.
                run(List.of(java.toAbsolutePath().toString(), "-jar", installer.toAbsolutePath().toString(), "--installClient",
                        data.gameRoot.toAbsolutePath().toString()), data.gameRoot, progress);
            }
        }
        if (Json.string(profile.get("mainClass"), "").isBlank())
            throw new IOException("Forge installer did not provide a valid Minecraft launch profile.");
        Files.createDirectories(saved.getParent());
        Json.write(saved, profile);
        return profile;
    }

    static String canonicalOptifineFileName(String file) {
        if (file != null && file.matches("(?i)OptiFine_[A-Za-z0-9._]+_pre\\d+\\.jar"))
            return "preview_" + file;
        return file;
    }

    static Map<String, Object> installOptifine(LauncherData data, LauncherData.Build build, Path java, Path client,
                                               MinecraftService.Progress progress) throws IOException, InterruptedException {
        String file = canonicalOptifineFileName(build.loaderVersion);
        if (file == null || !file.matches("(?i)(?:preview_)?OptiFine_[A-Za-z0-9._]+\\.jar"))
            throw new IOException("Bad OptiFine file name: " + file);
        Path installer = data.cacheDir.resolve(file);
        if (!validArchive(installer)) {
            Files.deleteIfExists(installer);
            progress.update(0.05, "Downloading OptiFine…");
            String page = get(OPTIFINE + "adloadx?f=" + file, HttpResponse.BodyHandlers.ofString());
            Matcher m = Pattern.compile("downloadx\\?f=[^'\"<> ]+").matcher(page);
            if (!m.find()) throw new IOException("OptiFine's site did not give a download link.");
            save(OPTIFINE + m.group().replace("&amp;", "&"), installer);
        }
        
        String optifineName = file.startsWith("preview_") ? file.substring("preview_".length()) : file;
        String id = optifineName.substring("OptiFine_".length(), optifineName.length() - 4);
        Path patched = maven(data, "optifine:OptiFine:" + id);
        if (Files.exists(patched) && !validArchive(patched)) Files.deleteIfExists(patched);
        List<Object> libraries = new ArrayList<>();
        libraries.add(Json.map("name", "optifine:OptiFine:" + id, "downloads",
                Json.map("artifact", Json.map("path", relative(data, patched), "url", ""))));
        try (ZipFile zip = new ZipFile(installer.toFile())) {
            if (!Files.isRegularFile(patched)) {
                Files.createDirectories(patched.getParent());
                if (zip.getEntry("optifine/Patcher.class") != null) {
                    progress.update(0.1, "Installing OptiFine…");
                    Path part = patched.resolveSibling("patching.jar");
                    Files.deleteIfExists(part);
                    try {
                        run(List.of(java.toAbsolutePath().toString(), "-cp", installer.toAbsolutePath().toString(), "optifine.Patcher", client.toAbsolutePath().toString(),
                                installer.toString(), part.toString()), data.cacheDir, progress);
                        if (!validArchive(part)) throw new IOException("OptiFine patcher did not produce a valid JAR.");
                        Files.move(part, patched, StandardCopyOption.REPLACE_EXISTING);
                    } finally {
                        Files.deleteIfExists(part);
                    }
                } else {
                    Files.copy(installer, patched);
                }
            }
            ZipEntry wrapper = zip.getEntry("launchwrapper-of.txt");
            if (wrapper != null) {
                String version;
                try (InputStream in = zip.getInputStream(wrapper)) { version = new String(in.readAllBytes()).trim(); }
                String name = "optifine:launchwrapper-of:" + version;
                extract(zip, "launchwrapper-of-" + version + ".jar", maven(data, name));
                libraries.add(Json.map("name", name, "downloads",
                        Json.map("artifact", Json.map("path", relative(data, maven(data, name)), "url", ""))));
            } else {
                libraries.add(Json.map("name", "net.minecraft:launchwrapper:1.12", "url", "https://libraries.minecraft.net/"));
                libraries.add(Json.map("name", "org.ow2.asm:asm-all:5.2", "url", "https://repo1.maven.org/maven2/"));
            }
        }
        return Json.map("id", build.minecraftVersion + "-OptiFine_" + id, "mainClass", "net.minecraft.launchwrapper.Launch",
                "libraries", libraries, "extraGameArgs", List.of("--tweakClass", "optifine.OptiFineTweaker"));
    }

    private static String relative(LauncherData data, Path library) {
        return data.librariesDir.relativize(library).toString().replace('\\', '/');
    }
}
