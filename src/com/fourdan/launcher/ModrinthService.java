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
        String safeType = switch (type) {
            case "mod", "modpack", "resourcepack", "shader" -> type;
            default -> "mod";
        };
        List<Object> facets = new ArrayList<>();
        facets.add(List.of("project_type:" + safeType));
        if (build != null && !build.minecraftVersion.isBlank()) facets.add(List.of("versions:" + build.minecraftVersion));
        if (build != null && safeType.equals("mod") && Loaders.loadsMods(build.loader)) facets.add(List.of("categories:" + build.loader));
        String encodedFacets = URLEncoder.encode(Json.stringify(facets), StandardCharsets.UTF_8);
        String url = API + "/search?query=" + URLEncoder.encode(query == null ? "" : query.trim(), StandardCharsets.UTF_8)
                + "&facets=" + encodedFacets + "&index=downloads&limit=24";
        Map<String, Object> body = getJson(url);
        List<Project> result = new ArrayList<>();
        for (Object value : Json.array(body.get("hits"))) {
            Map<String, Object> row = Json.object(value);
            result.add(new Project(Json.string(row.get("project_id"), ""), Json.string(row.get("slug"), ""),
                    Json.string(row.get("title"), "Unknown project"), Json.string(row.get("description"), ""),
                    Json.string(row.get("author"), "Unknown author"), Json.string(row.get("project_type"), safeType),
                    Json.longValue(row.get("downloads"), 0), Json.string(row.get("icon_url"), "")));
        }
        return result;
    }

    Path install(Project project, LauncherData.Build build) throws IOException, InterruptedException {
        if (project.projectType().equals("mod") && !Loaders.loadsMods(build.loader)) {
            throw new IOException("Mods need a Fabric or Forge build. Create one first, then install this mod.");
        }
        if (project.projectType().equals("modpack")) {
            throw new IOException("Modpack import is not enabled in this first build. Open the project page to inspect its install instructions.");
        }
        String loaders = switch (project.projectType()) {
            case "mod" -> "[\"" + build.loader + "\"]";
            case "resourcepack" -> "[]";
            case "shader" -> "[]";
            default -> "[]";
        };
        String url = API + "/project/" + project.id() + "/version?game_versions="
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
        String filename = Path.of(Json.string(file.get("filename"), project.slug() + ".jar")).getFileName().toString();
        if (downloadUrl.isBlank()) throw new IOException("Modrinth did not provide a download URL.");
        String sha1 = Json.string(Json.object(file.get("hashes")).get("sha1"), "");
        String folder = switch (project.projectType()) {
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
        if (Files.isRegularFile(target) && (expectedSha1.isBlank() || checksum(target, expectedSha1))) return;
        Path temp = target.resolveSibling(target.getFileName() + ".part");
        HttpRequest request = HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofMinutes(5))
                .header("User-Agent", "4Dan-Launcher/2.1").GET().build();
        HttpResponse<InputStream> response = HTTP.send(request, HttpResponse.BodyHandlers.ofInputStream());
        if (response.statusCode() < 200 || response.statusCode() >= 300) throw new IOException("Modrinth file download failed (HTTP " + response.statusCode() + ").");
        try (InputStream input = response.body()) { Files.copy(input, temp, StandardCopyOption.REPLACE_EXISTING); }
        if (!expectedSha1.isBlank() && !checksum(temp, expectedSha1)) {
            Files.deleteIfExists(temp);
            throw new IOException("Modrinth file checksum mismatch.");
        }
        try { Files.move(temp, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE); }
        catch (IOException ignored) { Files.move(temp, target, StandardCopyOption.REPLACE_EXISTING); }
    }

    private static boolean checksum(Path file, String expected) throws IOException {
        try (InputStream input = Files.newInputStream(file)) {
            MessageDigest digest = MessageDigest.getInstance("SHA-1");
            byte[] buffer = new byte[32 * 1024];
            int count;
            while ((count = input.read(buffer)) != -1) digest.update(buffer, 0, count);
            return java.util.HexFormat.of().formatHex(digest.digest()).equalsIgnoreCase(expected);
        } catch (java.security.NoSuchAlgorithmException ex) { throw new IOException(ex); }
    }
}
