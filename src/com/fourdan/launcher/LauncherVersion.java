package com.fourdan.launcher;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Map;

/** Reads the display version from the packaged launcher metadata resource. */
final class LauncherVersion {
    private static final String RESOURCE = "/launcher.json";
    private static final String UNAVAILABLE = "unknown";

    private LauncherVersion() { }

    static String current() {
        try (InputStream input = LauncherVersion.class.getResourceAsStream(RESOURCE)) {
            if (input == null) return UNAVAILABLE;
            return parse(new String(input.readAllBytes(), StandardCharsets.UTF_8));
        } catch (IOException | RuntimeException ex) {
            return UNAVAILABLE;
        }
    }

    static String parse(String json) {
        Map<String, Object> metadata = Json.object(Json.parse(json));
        String version = Json.string(metadata.get("version"), "").trim();
        if (version.isEmpty() || version.length() > 32 || !version.matches("[0-9A-Za-z][0-9A-Za-z._+-]*")) {
            return UNAVAILABLE;
        }
        return version;
    }
}
