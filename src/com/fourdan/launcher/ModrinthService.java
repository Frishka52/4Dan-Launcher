package com.fourdan.launcher;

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
import java.util.List;
import java.util.Locale;
import java.util.Map;

final class ModrinthService {
    private static final String API = "https://api.modrinth.com/v2";
    private static final HttpClient HTTP = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(20))
            .followRedirects(HttpClient.Redirect.NORMAL).build();

    record Project(String id, String slug, String title, String description, String author,
                   String projectType, long downloads, String iconUrl) {
        String pageUrl() { return "https://modrinth.com/" + projectType + "/" + slug; }
    }

    List<Project> search(String query, String type, LauncherData.Build build) throws IOException, InterruptedException {
        String safeType = normalizeProjectType(type);
        if (safeType == null) safeType = "mod";
        String safeQuery = query == null ? "" : query.strip();
        if (safeQuery.length() > 120) safeQuery = safeQuery.substring(0, 120);
        List<Object> facets = new ArrayList<>();
        facets.add(List.of("project_type:" + safeType));
        if (build != null && build.minecraftVersion != null && !build.minecraftVersion.isBlank())
            facets.add(List.of("versions:" + build.minecraftVersion));
        if (build != null && safeType.equals("mod") && Loaders.loadsMods(build.loader))
            facets.add(List.of("categories:" + build.loader));
        String encodedFacets = URLEncoder.encode(Json.stringify(facets), StandardCharsets.UTF_8);
        String url = API + "/search?query=" + URLEncoder.encode(safeQuery, StandardCharsets.UTF_8)
                + "&facets=" + encodedFacets + "&index=downloads&limit=24";
        Map<String, Object> body = getJson(url);
        List<Project> result = new ArrayList<>();
        for (Object value : Json.array(body.get("hits"))) {
            Map<String, Object> row = Json.object(value);
            String id = Json.string(row.get("project_id"), "");
            String slug = Json.string(row.get("slug"), "");
            String projectType = normalizeProjectType(Json.string(row.get("project_type"), safeType));
            if (!id.matches("[A-Za-z0-9_-]{1,128}") || !slug.matches("[A-Za-z0-9._-]{1,128}") || projectType == null) continue;
            result.add(new Project(id, slug,
                    limit(Json.string(row.get("title"), "Unknown project"), 160),
                    limit(Json.string(row.get("description"), ""), 1200),
                    limit(Json.string(row.get("author"), "Unknown author"), 100), projectType,
                    Math.max(0, Json.longValue(row.get("downloads"), 0)), Json.string(row.get("icon_url"), "")));
        }
        return result;
    }

    Path install(Project project, LauncherData.Build build) throws IOException, InterruptedException {
        if (project == null || build == null) throw new IOException("Choose a project and a Minecraft build first.");
        String projectType = normalizeProjectType(project.projectType());
        if (project.id() == null || !project.id().matches("[A-Za-z0-9_-]{1,128}")
                || project.slug() == null || !project.slug().matches("[A-Za-z0-9._-]{1,128}") || projectType == null)
            throw new IOException("Modrinth returned invalid project metadata.");
        if (build.minecraftVersion == null || !LauncherData.safeFolder(build.minecraftVersion)
                || build.minecraftVersion.contains(".."))
            throw new IOException("The selected Minecraft version is invalid.");
        if (projectType.equals("mod") && !Loaders.loadsMods(build.loader)) {
            throw new IOException("Mods need a Fabric or Forge build. Create one first, then install this mod.");
        }
        if (projectType.equals("modpack")) {
            throw new IOException("Modpack import is not enabled in this first build. Open the project page to inspect its install instructions.");
        }
        String loaders = switch (projectType) {
            case "mod" -> "[\"" + build.loader + "\"]";
            case "resourcepack" -> "[]";
            case "shader" -> "[]";
            default -> "[]";
        };
        String url = API + "/project/" + URLEncoder.encode(project.id(), StandardCharsets.UTF_8) + "/version?game_versions="
                + URLEncoder.encode("[\"" + build.minecraftVersion + "\"]", StandardCharsets.UTF_8)
                + "&loaders=" + URLEncoder.encode(loaders, StandardCharsets.UTF_8);
        Object raw = getValue(url);
        List<Object> versions = Json.array(raw);
        if (versions.isEmpty()) throw new IOException("No compatible file was found for Minecraft " + build.minecraftVersion + ".");
        Map<String, Object> chosen = Json.object(versions.get(0));
        List<Object> files = Json.array(chosen.get("files"));
        if (files.isEmpty()) throw new IOException("This Modrinth version has no downloadable files.");
        Map<String, Object> file = files.stream().map(Json::object)
                .filter(f -> Json.bool(f.get("primary"), false)).findFirst().orElse(Json.object(files.get(0)));
        String downloadUrl = Json.string(file.get("url"), "");
        String rawFilename = Json.string(file.get("filename"), project.slug() + ".jar").replace('\\', '/');
        String filename = rawFilename.substring(rawFilename.lastIndexOf('/') + 1);
        if (!validDownloadFilename(filename)) throw new IOException("Modrinth returned an invalid file name.");
        if (downloadUrl.isBlank()) throw new IOException("Modrinth did not provide a download URL.");
        try {
            URI uri = URI.create(downloadUrl);
            if (!"https".equalsIgnoreCase(uri.getScheme()) || uri.getHost() == null
                    || uri.getUserInfo() != null || !uri.getHost().equalsIgnoreCase("cdn.modrinth.com"))
                throw new IOException("Modrinth returned an unsafe download URL.");
        } catch (IllegalArgumentException ex) {
            throw new IOException("Modrinth returned an invalid download URL.", ex);
        }
        String sha1 = Json.string(Json.object(file.get("hashes")).get("sha1"), "");
        if (!sha1.matches("(?i)[0-9a-f]{40}")) throw new IOException("Modrinth did not provide a valid SHA-1 checksum.");
        String folder = switch (projectType) {
            case "resourcepack" -> "resourcepacks";
            case "shader" -> "shaderpacks";
            default -> "mods";
        };
        Path targetDir = build.gameDir(data).resolve(folder);
        Files.createDirectories(targetDir);
        Path target = targetDir.resolve(filename);
        download(downloadUrl, target, sha1);
        return target;
    }

    private static String normalizeProjectType(String value) {
        if (value == null) return null;
        return switch (value.strip().toLowerCase(Locale.ROOT)) {
            case "mod", "modpack", "resourcepack", "shader" -> value.strip().toLowerCase(Locale.ROOT);
            default -> null;
        };
    }

    private static String limit(String value, int max) {
        if (value == null) return "";
        return value.length() <= max ? value : value.substring(0, max);
    }

    private static boolean validDownloadFilename(String filename) {
        return filename != null && !filename.isBlank() && filename.length() <= 220
                && !filename.equals(".") && !filename.equals("..")
                && !filename.endsWith(".") && !filename.endsWith(" ")
                && filename.chars().noneMatch(c -> c < 32 || c == 127 || ":*?\"<>|/\\".indexOf(c) >= 0);
    }

    private final LauncherData data;
    ModrinthService(LauncherData data) { this.data = data; }

    private Map<String, Object> getJson(String url) throws IOException, InterruptedException {
        return Json.object(getValue(url));
    }

    private Object getValue(String url) throws IOException, InterruptedException {
        HttpRequest request = HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(45))
                .header("User-Agent", "4Dan-Launcher/2.1 (desktop launcher)").GET().build();
        HttpResponse<String> response = HTTP.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        if (response.statusCode() < 200 || response.statusCode() >= 300)
            throw new IOException("Modrinth API request failed (HTTP " + response.statusCode() + ").");
        return Json.parse(response.body());
    }

    private void download(String url, Path target, String expectedSha1) throws IOException, InterruptedException {
        if (!expectedSha1.isBlank() && Files.isRegularFile(target) && Files.size(target) > 0
                && checksum(target, expectedSha1)) return;
        Files.createDirectories(target.toAbsolutePath().getParent());
        Path temp = target.resolveSibling(target.getFileName() + "." + System.nanoTime() + ".part");
        try {
            HttpRequest request = HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofMinutes(5))
                    .header("User-Agent", "4Dan-Launcher/2.1").GET().build();
            HttpResponse<InputStream> response = HTTP.send(request, HttpResponse.BodyHandlers.ofInputStream());
            try (InputStream input = response.body()) {
                if (response.statusCode() < 200 || response.statusCode() >= 300)
                    throw new IOException("Modrinth file download failed (HTTP " + response.statusCode() + ").");
                Files.copy(input, temp, StandardCopyOption.REPLACE_EXISTING);
            }
            if (!Files.isRegularFile(temp) || Files.size(temp) == 0)
                throw new IOException("Modrinth returned an empty file.");
            if (!expectedSha1.isBlank() && !checksum(temp, expectedSha1))
                throw new IOException("Modrinth file checksum mismatch.");
            try { Files.move(temp, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE); }
            catch (IOException ignored) { Files.move(temp, target, StandardCopyOption.REPLACE_EXISTING); }
        } finally {
            Files.deleteIfExists(temp);
        }
    }

    private static boolean checksum(Path file, String expected) throws IOException {
        if (expected == null || !expected.matches("(?i)[0-9a-f]{40}")) return false;
        try (InputStream input = Files.newInputStream(file)) {
            MessageDigest digest = MessageDigest.getInstance("SHA-1");
            byte[] buffer = new byte[32 * 1024];
            int count;
            while ((count = input.read(buffer)) != -1) digest.update(buffer, 0, count);
            return java.util.HexFormat.of().formatHex(digest.digest()).equalsIgnoreCase(expected);
        } catch (java.security.NoSuchAlgorithmException ex) { throw new IOException(ex); }
    }
}
