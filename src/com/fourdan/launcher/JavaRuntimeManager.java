package com.fourdan.launcher;
import java.io.*;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.*;
import java.time.Duration;
import java.util.Locale;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
/** Скачивает и кэширует нужные версии Java с Adoptium (Temurin). */
final class JavaRuntimeManager {
    private static final String ADOPTIUM_URL =
            "https://api.adoptium.net/v3/binary/latest/%d/ga/%s/%s/jre/hotspot/normal/eclipse";
    private static final HttpClient HTTP = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(30))
            .followRedirects(HttpClient.Redirect.NORMAL)
            .build();
    private final LauncherData data;
    JavaRuntimeManager(LauncherData data) { this.data = data; }
    /**
     * Возвращает путь к java.exe нужной версии.
     * Если в кэше нет — скачивает с Adoptium.
     */
    Path ensureJava(int majorVersion, MinecraftService.Progress progress) throws IOException, InterruptedException {
        Path javaExe = data.runtimeJava(majorVersion);
        if (Files.isRegularFile(javaExe)) {
            progress.log("Using cached Java " + majorVersion + ": " + javaExe);
            return javaExe;
        }
        if (!data.autoDownloadJava) {
            throw new IOException("Java " + majorVersion + " is required but not found at "
                    + javaExe + " and auto-download is disabled. Enable it in Settings or specify Java path manually.");
        }
        downloadAndExtract(majorVersion, progress);
        if (!Files.isRegularFile(javaExe)) {
            throw new IOException("Java " + majorVersion + " was not installed correctly at " + javaExe);
        }
        return javaExe;
    }
    private void downloadAndExtract(int majorVersion, MinecraftService.Progress progress) throws IOException, InterruptedException {
        String os = osKey();
        String arch = System.getProperty("os.arch", "").contains("64") ? "x64" : "x32";
        String url = String.format(ADOPTIUM_URL, majorVersion, os, arch);
        Path targetDir = data.runtimeDir(majorVersion);
        Files.createDirectories(targetDir);
        progress.update(0.01, "Downloading Java " + majorVersion + "…");
        progress.log("Downloading Java " + majorVersion + " from Adoptium…");
        Path tempZip = targetDir.resolveSibling("java-" + majorVersion + ".download");
        try {
            HttpRequest request = HttpRequest.newBuilder(URI.create(url))
                    .timeout(Duration.ofMinutes(15))
                    .header("User-Agent", "4Dan-Launcher/2.1")
                    .GET()
                    .build();
            HttpResponse<InputStream> response = HTTP.send(request, HttpResponse.BodyHandlers.ofInputStream());
            if (response.statusCode() < 200 || response.statusCode() >= 300) {
                throw new IOException("Failed to download Java " + majorVersion + " (HTTP " + response.statusCode() + ")");
            }
            long total = response.headers().firstValueAsLong("Content-Length").orElse(-1);
            try (InputStream in = new BufferedInputStream(response.body());
                 OutputStream out = Files.newOutputStream(tempZip, StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING)) {
                byte[] buf = new byte[64 * 1024];
                long downloaded = 0;
                int read;
                while ((read = in.read(buf)) != -1) {
                    out.write(buf, 0, read);
                    downloaded += read;
                    if (total > 0) {
                        double frac = 0.05 + 0.90 * (downloaded / (double) total);
                        progress.update(frac, "Downloading Java " + majorVersion + " (" + (downloaded / 1048576) + " MB)");
                    }
                }
            }
            progress.update(0.95, "Extracting Java " + majorVersion + "…");
            extractArchive(tempZip, targetDir, majorVersion);
        } finally {
            Files.deleteIfExists(tempZip);
        }
    }
    private void extractArchive(Path zip, Path targetDir, int majorVersion) throws IOException {
        try (ZipInputStream zis = new ZipInputStream(Files.newInputStream(zip))) {
            ZipEntry entry;
            while ((entry = zis.getNextEntry()) != null) {
                String name = entry.getName();
                String relative;
                if (name.contains("/")) {
                    relative = name.substring(name.indexOf('/') + 1);
                } else {
                    continue;
                }
                if (relative.isBlank()) continue;
                Path out = targetDir.resolve(relative).normalize();
                if (!out.startsWith(targetDir.normalize())) continue;
                if (entry.isDirectory()) {
                    Files.createDirectories(out);
                } else {
                    Files.createDirectories(out.getParent());
                    Files.copy(zis, out, StandardCopyOption.REPLACE_EXISTING);
                }
            }
        }
    }
    private static String osKey() {
        String os = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
        if (os.contains("win")) return "windows";
        if (os.contains("mac") || os.contains("darwin")) return "mac";
        return "linux";
    }
}