package com.fourdan.launcher;

import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.zip.GZIPInputStream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

final class JavaRuntimeManager {
    private static final String ADOPTIUM_URL =
            "https://api.adoptium.net/v3/binary/latest/%d/ga/%s/%s/jre/hotspot/normal/eclipse";
    private static final long MAX_ARCHIVE_BYTES = 800L * 1024 * 1024;
    private static final HttpClient HTTP = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(30))
            .followRedirects(HttpClient.Redirect.NORMAL)
            .build();
    private final LauncherData data;

    JavaRuntimeManager(LauncherData data) { this.data = data; }

    Path ensureJava(int majorVersion, MinecraftService.Progress progress) throws IOException, InterruptedException {
        Path javaExe = data.runtimeJava(majorVersion);
        if (Files.isRegularFile(javaExe)) {
            makeExecutable(javaExe);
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
        makeExecutable(javaExe);
        return javaExe;
    }

    private void downloadAndExtract(int majorVersion, MinecraftService.Progress progress)
            throws IOException, InterruptedException {
        String url = String.format(ADOPTIUM_URL, majorVersion, osKey(), archKey(System.getProperty("os.arch", "")));
        Path targetDir = data.runtimeDir(majorVersion);
        Files.createDirectories(targetDir);
        progress.update(0.01, "Downloading Java " + majorVersion + "…");
        progress.log("Downloading Java " + majorVersion + " from Adoptium…");
        Path tempArchive = targetDir.resolveSibling("java-" + majorVersion + ".download");
        boolean extractionStarted = false;
        boolean extractionCompleted = false;
        try {
            HttpRequest request = HttpRequest.newBuilder(URI.create(url))
                    .timeout(Duration.ofMinutes(15))
                    .header("User-Agent", "4Dan-Launcher/2.1")
                    .GET()
                    .build();
            HttpResponse<InputStream> response = Net.send(HTTP, request, HttpResponse.BodyHandlers.ofInputStream());
            try (InputStream body = response.body()) {
                if (response.statusCode() < 200 || response.statusCode() >= 300) {
                    throw new IOException("Failed to download Java " + majorVersion + " (HTTP " + response.statusCode() + ")");
                }
                long total = response.headers().firstValueAsLong("Content-Length").orElse(-1);
                try (InputStream in = new BufferedInputStream(body);
                     OutputStream out = Files.newOutputStream(tempArchive, StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING)) {
                    byte[] buf = new byte[64 * 1024];
                    long downloaded = 0;
                    int read;
                    while ((read = in.read(buf)) != -1) {
                        downloaded += read;
                        if (downloaded > MAX_ARCHIVE_BYTES) throw new IOException("Java runtime archive is unexpectedly large.");
                        out.write(buf, 0, read);
                        if (total > 0) {
                            double frac = 0.05 + 0.90 * Math.min(1.0, downloaded / (double) total);
                            progress.update(frac, "Downloading Java " + majorVersion + " (" + (downloaded / 1048576) + " MB)");
                        }
                    }
                }
            }
            if (Files.size(tempArchive) == 0) throw new IOException("Adoptium returned an empty Java archive.");
            progress.update(0.95, "Extracting Java " + majorVersion + "…");
            clearDirectory(targetDir);
            extractionStarted = true;
            extractArchive(tempArchive, targetDir);
            extractionCompleted = true;
        } finally {
            try {
                Files.deleteIfExists(tempArchive);
            } finally {
                if (extractionStarted && !extractionCompleted) {
                    try { clearDirectory(targetDir); } catch (IOException ignored) { }
                }
            }
        }
    }

    private static void clearDirectory(Path directory) throws IOException {
        if (!Files.exists(directory)) { Files.createDirectories(directory); return; }
        try (var walk = Files.walk(directory)) {
            for (Path path : walk.sorted(java.util.Comparator.reverseOrder()).toList()) {
                if (!path.equals(directory)) Files.deleteIfExists(path);
            }
        }
    }

    static void extractArchive(Path archive, Path targetDir) throws IOException {
        Path normalizedRoot = targetDir.toAbsolutePath().normalize();
        Files.createDirectories(normalizedRoot);
        try (InputStream probe = Files.newInputStream(archive)) {
            int first = probe.read();
            int second = probe.read();
            if (first == 0x1f && second == 0x8b) extractTarGz(archive, normalizedRoot);
            else extractZip(archive, normalizedRoot);
        }
    }

    private static void extractZip(Path archive, Path root) throws IOException {
        int extracted = 0;
        try (ZipInputStream zis = new ZipInputStream(new BufferedInputStream(Files.newInputStream(archive)))) {
            ZipEntry entry;
            while ((entry = zis.getNextEntry()) != null) {
                String relative = stripArchiveRoot(entry.getName());
                if (relative.isEmpty()) continue;
                Path out = safeArchivePath(root, relative);
                if (entry.isDirectory()) Files.createDirectories(out);
                else {
                    ensureNoSymlinkParents(root, out.getParent());
                    Files.createDirectories(out.getParent());
                    Files.copy(zis, out, StandardCopyOption.REPLACE_EXISTING);
                    extracted++;
                }
                zis.closeEntry();
            }
        }
        if (extracted == 0) throw new IOException("Downloaded Java archive contained no files.");
    }

    private record TarLink(Path path, String target, boolean symbolic) {}

    private static void extractTarGz(Path archive, Path root) throws IOException {
        int extracted = 0;
        List<TarLink> links = new ArrayList<>();
        Map<String, String> globalPax = new HashMap<>();
        Map<String, String> nextPax = new HashMap<>();
        String longName = null;
        String longLink = null;
        try (InputStream in = new BufferedInputStream(new GZIPInputStream(Files.newInputStream(archive)))) {
            byte[] header = new byte[512];
            while (readBlock(in, header)) {
                if (isZeroBlock(header)) break;
                verifyTarChecksum(header);
                String name = tarString(header, 0, 100);
                String prefix = tarString(header, 345, 155);
                if (!prefix.isBlank()) name = prefix + "/" + name;
                String linkName = tarString(header, 157, 100);
                long size = tarNumber(header, 124, 12);
                long mode = tarNumber(header, 100, 8);
                if (size < 0 || size > 1_500_000_000L) throw new IOException("Unsafe file size in Java runtime archive.");
                int type = header[156] & 0xff;

                if (type == 'x' || type == 'g' || type == 'L' || type == 'K') {
                    byte[] metadata = readTarPayload(in, size);
                    skipTarPadding(in, size);
                    if (type == 'x') nextPax.putAll(parsePax(metadata));
                    else if (type == 'g') globalPax.putAll(parsePax(metadata));
                    else {
                        String value = new String(metadata, StandardCharsets.UTF_8).replace("\0", "").trim();
                        if (type == 'L') longName = value;
                        else longLink = value;
                    }
                    continue;
                }

                String effectiveName = nextPax.getOrDefault("path", globalPax.getOrDefault("path", longName == null ? name : longName));
                String effectiveLink = nextPax.getOrDefault("linkpath", globalPax.getOrDefault("linkpath", longLink == null ? linkName : longLink));
                nextPax.clear();
                longName = null;
                longLink = null;
                String relative = stripArchiveRoot(effectiveName);
                if (relative.isEmpty()) {
                    skipTarPayload(in, size);
                    continue;
                }
                Path out = safeArchivePath(root, relative);
                if (type == '5') {
                    skipTarPayload(in, size);
                    ensureNoSymlinkParents(root, out);
                    Files.createDirectories(out);
                } else if (type == '2' || type == '1') {
                    skipTarPayload(in, size);
                    links.add(new TarLink(out, effectiveLink, type == '2'));
                } else if (type == 0 || type == '0' || type == '7') {
                    ensureNoSymlinkParents(root, out.getParent());
                    Files.createDirectories(out.getParent());
                    try (OutputStream output = Files.newOutputStream(out)) { copyExactly(in, output, size); }
                    skipTarPadding(in, size);
                    if ((mode & 0111) != 0 && !isWindows()) out.toFile().setExecutable(true, true);
                    extracted++;
                } else {
                    skipTarPayload(in, size);
                }
            }
        }
        for (TarLink link : links) {
            ensureNoSymlinkParents(root, link.path().getParent());
            Files.createDirectories(link.path().getParent());
            Path target;
            if (link.symbolic()) {
                String value = link.target().replace('\\', '/');
                if (value.isBlank() || value.startsWith("/") || value.matches("^[A-Za-z]:.*"))
                    throw new IOException("Unsafe symbolic link in Java runtime archive.");
                target = link.path().getParent().resolve(value).normalize();
            } else {
                target = safeArchivePath(root, stripArchiveRoot(link.target()));
            }
            if (!target.startsWith(root) || target.equals(root))
                throw new IOException("Unsafe link target in Java runtime archive: " + link.target());
            ensureNoSymlinkParents(root, target.getParent());
            if (!link.symbolic() && !Files.exists(target))
                throw new IOException("Missing hard-link target in Java runtime archive: " + link.target());
            Files.deleteIfExists(link.path());
            try {
                if (link.symbolic()) Files.createSymbolicLink(link.path(), link.path().getParent().relativize(target));
                else Files.createLink(link.path(), target);
            } catch (UnsupportedOperationException | SecurityException ex) {
                throw new IOException("Could not create a link from the Java runtime archive.", ex);
            }
            extracted++;
        }
        if (extracted == 0) throw new IOException("Downloaded Java archive contained no files.");
    }

    private static String stripArchiveRoot(String rawName) throws IOException {
        if (rawName == null || rawName.indexOf('\0') >= 0) throw new IOException("Invalid path in Java runtime archive.");
        String name = rawName.replace('\\', '/');
        while (name.startsWith("./")) name = name.substring(2);
        if (name.startsWith("/") || name.matches("^[A-Za-z]:.*"))
            throw new IOException("Unsafe absolute path in Java runtime archive: " + rawName);
        Path normalized = Path.of(name).normalize();
        if (normalized.isAbsolute() || normalized.startsWith(".."))
            throw new IOException("Unsafe path in Java runtime archive: " + rawName);
        String clean = normalized.toString().replace('\\', '/');
        int slash = clean.indexOf('/');
        return slash < 0 ? "" : clean.substring(slash + 1);
    }

    private static Path safeArchivePath(Path root, String relative) throws IOException {
        Path out = root.resolve(relative).normalize();
        if (!out.startsWith(root) || out.equals(root))
            throw new IOException("Unsafe path in Java runtime archive: " + relative);
        return out;
    }

    private static void ensureNoSymlinkParents(Path root, Path parent) throws IOException {
        if (parent == null) return;
        Path current = root;
        if (Files.isSymbolicLink(current)) throw new IOException("Runtime directory must not be a symbolic link.");
        for (Path part : root.relativize(parent.normalize())) {
            current = current.resolve(part);
            if (Files.isSymbolicLink(current)) throw new IOException("Archive path traverses a symbolic link.");
        }
    }

    private static boolean readBlock(InputStream in, byte[] block) throws IOException {
        int offset = 0;
        while (offset < block.length) {
            int count = in.read(block, offset, block.length - offset);
            if (count < 0) {
                if (offset == 0) return false;
                throw new IOException("Truncated Java runtime archive header.");
            }
            offset += count;
        }
        return true;
    }

    private static boolean isZeroBlock(byte[] block) {
        for (byte value : block) if (value != 0) return false;
        return true;
    }

    private static String tarString(byte[] header, int offset, int length) {
        int end = offset;
        while (end < offset + length && header[end] != 0) end++;
        return new String(header, offset, end - offset, StandardCharsets.UTF_8);
    }

    private static long tarNumber(byte[] header, int offset, int length) throws IOException {
        if ((header[offset] & 0x80) != 0) throw new IOException("Unsupported numeric field in Java runtime archive.");
        String value = new String(header, offset, length, StandardCharsets.US_ASCII).replace("\0", "").trim();
        if (value.isEmpty()) return 0;
        try { return Long.parseLong(value, 8); }
        catch (NumberFormatException ex) { throw new IOException("Invalid numeric field in Java runtime archive.", ex); }
    }

    private static void verifyTarChecksum(byte[] header) throws IOException {
        long expected = tarNumber(header, 148, 8);
        long actual = 0;
        for (int i = 0; i < header.length; i++) actual += i >= 148 && i < 156 ? 32 : header[i] & 0xff;
        if (expected != actual) throw new IOException("Invalid checksum in Java runtime archive header.");
    }

    private static byte[] readTarPayload(InputStream in, long size) throws IOException {
        if (size > 1024 * 1024) throw new IOException("Oversized metadata entry in Java runtime archive.");
        ByteArrayOutputStream out = new ByteArrayOutputStream((int) size);
        copyExactly(in, out, size);
        return out.toByteArray();
    }

    private static Map<String, String> parsePax(byte[] bytes) throws IOException {
        Map<String, String> values = new HashMap<>();
        int offset = 0;
        while (offset < bytes.length) {
            int space = offset;
            while (space < bytes.length && bytes[space] != ' ') space++;
            if (space == bytes.length) throw new IOException("Invalid PAX metadata in Java runtime archive.");
            int recordLength;
            try { recordLength = Integer.parseInt(new String(bytes, offset, space - offset, StandardCharsets.US_ASCII)); }
            catch (NumberFormatException ex) { throw new IOException("Invalid PAX record length.", ex); }
            if (recordLength <= space - offset + 1 || offset + recordLength > bytes.length)
                throw new IOException("Invalid PAX metadata length.");
            String record = new String(bytes, space + 1, offset + recordLength - space - 2, StandardCharsets.UTF_8);
            int equals = record.indexOf('=');
            if (equals > 0) values.put(record.substring(0, equals), record.substring(equals + 1));
            offset += recordLength;
        }
        return values;
    }

    private static void skipTarPayload(InputStream in, long size) throws IOException {
        copyExactly(in, OutputStream.nullOutputStream(), size);
        skipTarPadding(in, size);
    }

    private static void skipTarPadding(InputStream in, long size) throws IOException {
        long padding = (512 - size % 512) % 512;
        copyExactly(in, OutputStream.nullOutputStream(), padding);
    }

    private static void copyExactly(InputStream in, OutputStream out, long bytes) throws IOException {
        byte[] buffer = new byte[32 * 1024];
        long remaining = bytes;
        while (remaining > 0) {
            int count = in.read(buffer, 0, (int) Math.min(buffer.length, remaining));
            if (count < 0) throw new IOException("Truncated Java runtime archive entry.");
            out.write(buffer, 0, count);
            remaining -= count;
        }
    }

    private static void makeExecutable(Path javaExe) throws IOException {
        if (isWindows()) return;
        if (!javaExe.toFile().setExecutable(true, true) && !Files.isExecutable(javaExe)) {
            throw new IOException("Could not mark the downloaded Java runtime as executable: " + javaExe);
        }
    }

    static String osKey() throws IOException {
        String os = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
        if (os.contains("windows")) return "windows";
        if (os.contains("mac") || os.contains("darwin")) return "mac";
        if (os.contains("linux")) return "linux";
        throw new IOException("Automatic Java downloads are not supported on this operating system: " + os);
    }

    static String archKey(String architecture) throws IOException {
        String arch = architecture == null ? "" : architecture.toLowerCase(Locale.ROOT).replace('-', '_');
        return switch (arch) {
            case "amd64", "x86_64", "x64" -> "x64";
            case "x86", "i386", "i486", "i586", "i686", "x86_32" -> "x86";
            case "aarch64", "arm64" -> "aarch64";
            case "arm", "arm32" -> "arm";
            case "ppc64le" -> "ppc64le";
            case "s390x" -> "s390x";
            case "riscv64" -> "riscv64";
            default -> throw new IOException("Automatic Java downloads are not supported for CPU architecture: " + architecture);
        };
    }

    private static boolean isWindows() {
        return System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("windows");
    }
}
