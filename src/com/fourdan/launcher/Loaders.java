package com.fourdan.launcher;

import java.io.*;
import java.net.URI;
import java.net.http.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.time.Duration;
import java.util.*;
import java.util.regex.*;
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
        HttpResponse<T> response = Net.send(HTTP, HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(12))
                .header("User-Agent", "Mozilla/5.0 4DanLauncher").build(), handler, 1, 0L);
        if (response.statusCode() == 404) throw new java.io.FileNotFoundException("HTTP 404 from " + url);
        if (response.statusCode() != 200) throw new IOException("HTTP " + response.statusCode() + " from " + url);
        return response.body();
    }

    private static void save(String url, Path target) throws IOException, InterruptedException {
        if (Files.isRegularFile(target)) {
            try (ZipFile ignored = new ZipFile(target.toFile())) {
                return;
            } catch (IOException invalidCache) {
                Files.deleteIfExists(target);
            }
        }
        Files.createDirectories(target.getParent());
        Path part = target.resolveSibling(target.getFileName() + ".part");
        Files.deleteIfExists(part);
        try {
            get(url, HttpResponse.BodyHandlers.ofFile(part));
            try (ZipFile ignored = new ZipFile(part.toFile())) {
            } catch (IOException invalidDownload) {
                throw new IOException("OptiFine/Forge download was not a valid JAR/ZIP archive. "
                        + "The server may have returned an HTML error page instead of the installer. URL: " + url,
                        invalidDownload);
            }
            Files.move(part, target, StandardCopyOption.REPLACE_EXISTING);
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
        try (var out = new BufferedReader(new InputStreamReader(process.getInputStream(), StandardCharsets.UTF_8))) {
            for (String line; (line = out.readLine()) != null; ) progress.log(line);
        }
        int code = process.waitFor();
        if (code != 0) throw new IOException("Installer failed with exit code " + code + " (see the console).");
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

    private static Path maven(LauncherData data, String name) {
        String[] p = name.split(":");
        String file = p[1] + "-" + p[2] + (p.length > 3 ? "-" + p[3] : "") + ".jar";
        return data.librariesDir.resolve(p[0].replace('.', '/')).resolve(p[1]).resolve(p[2]).resolve(file);
    }

    static Map<String, Object> installForge(LauncherData data, LauncherData.Build build, Path java,
                                            MinecraftService.Progress progress) throws IOException, InterruptedException {
        String version = build.minecraftVersion + "-" + build.loaderVersion;
        Path saved = data.versionsDir.resolve("forge-" + version).resolve("4dan-profile.json");
        if (Files.isRegularFile(saved)) return Json.object(Json.read(saved, Json.map()));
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
                extract(zip, Json.string(install.get("filePath"), ""), maven(data, Json.string(install.get("path"), "")));
                profile = Json.object(old.get("versionInfo"));
            } else {
                Path profiles = data.gameRoot.resolve("launcher_profiles.json");
                if (!Files.exists(profiles)) Files.writeString(profiles, "{\"profiles\":{}}");
                progress.update(0.1, "Installing Forge (this takes a few minutes)…");
                run(List.of(java.toString(), "-jar", installer.toString(), "--installClient",
                        data.gameRoot.toString()), data.cacheDir, progress);
            }
        }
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
        if (!Files.isRegularFile(installer)) {
            progress.update(0.05, "Downloading OptiFine…");
            String page = get(OPTIFINE + "adloadx?f=" + file, HttpResponse.BodyHandlers.ofString());
            Matcher m = Pattern.compile("downloadx\\?f=[^'\"<> ]+").matcher(page);
            if (!m.find()) throw new IOException("OptiFine's site did not give a download link.");
            save(OPTIFINE + m.group().replace("&amp;", "&"), installer);
        }
        
        String optifineName = file.startsWith("preview_") ? file.substring("preview_".length()) : file;
        String id = optifineName.substring("OptiFine_".length(), optifineName.length() - 4);
        Path patched = maven(data, "optifine:OptiFine:" + id);
        List<Object> libraries = new ArrayList<>();
        libraries.add(Json.map("name", "optifine:OptiFine:" + id, "downloads",
                Json.map("artifact", Json.map("path", relative(data, patched), "url", ""))));
        try (ZipFile zip = new ZipFile(installer.toFile())) {
            if (!Files.isRegularFile(patched)) {
                Files.createDirectories(patched.getParent());
                if (zip.getEntry("optifine/Patcher.class") != null) {
                    progress.update(0.1, "Installing OptiFine…");
                    Path part = patched.resolveSibling("patching.jar");
                    run(List.of(java.toString(), "-cp", installer.toString(), "optifine.Patcher", client.toString(),
                            installer.toString(), part.toString()), data.cacheDir, progress);
                    Files.move(part, patched, StandardCopyOption.REPLACE_EXISTING);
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
