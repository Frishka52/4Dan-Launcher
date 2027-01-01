package com.fourdan.launcher;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;

final class ModrinthAppLauncher {
    private static final String URL = "https://modrinth.com/";
    private static final List<String> LINUX_BROWSERS = List.of(
            "microsoft-edge", "microsoft-edge-stable", "msedge",
            "google-chrome", "google-chrome-stable", "chrome",
            "brave-browser", "brave", "chromium", "chromium-browser");

    private ModrinthAppLauncher() {}

    static Process open() throws IOException {
        String os = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
        if (os.contains("windows")) {
            Path browser = findWindowsBrowser();
            if (browser == null) throw noBrowser();
            return new ProcessBuilder(browser.toString(), "--app=" + URL, "--new-window", "--no-first-run").start();
        }
        if (os.contains("mac") || os.contains("darwin")) {
            String app = findMacBrowser();
            if (app == null) throw noBrowser();
            return new ProcessBuilder("open", "-na", app, "--args", "--app=" + URL, "--new-window", "--no-first-run").start();
        }
        if (os.contains("linux")) {
            String browser = findOnPath(LINUX_BROWSERS);
            if (browser == null) throw noBrowser();
            return new ProcessBuilder(browser, "--app=" + URL, "--new-window", "--no-first-run").start();
        }
        throw new IOException("Modrinth app mode is not configured for this operating system. Install Edge, Chrome, Brave or Chromium.");
    }

    private static Path findWindowsBrowser() {
        String[] envNames = {"PROGRAMFILES", "PROGRAMFILES(X86)", "LOCALAPPDATA"};
        String[][] relative = {
                {"Microsoft/Edge/Application/msedge.exe", "Google/Chrome/Application/chrome.exe", "BraveSoftware/Brave-Browser/Application/brave.exe"},
                {"Microsoft/Edge/Application/msedge.exe", "Google/Chrome/Application/chrome.exe", "BraveSoftware/Brave-Browser/Application/brave.exe"},
                {"Microsoft/Edge/Application/msedge.exe", "Google/Chrome/Application/chrome.exe", "BraveSoftware/Brave-Browser/Application/brave.exe"}
        };
        for (int i = 0; i < envNames.length; i++) {
            String base = System.getenv(envNames[i]);
            if (base == null || base.isBlank()) continue;
            for (String item : relative[i]) {
                Path candidate = Path.of(base).resolve(item);
                if (Files.isRegularFile(candidate)) return candidate;
            }
        }
        return null;
    }

    private static String findMacBrowser() {
        List<String> apps = List.of("Microsoft Edge", "Google Chrome", "Brave Browser", "Chromium");
        for (String app : apps) {
            if (Files.exists(Path.of("/Applications", app + ".app")) ||
                    Files.exists(Path.of(System.getProperty("user.home", ""), "Applications", app + ".app"))) return app;
        }
        return null;
    }

    private static String findOnPath(List<String> names) {
        String path = System.getenv("PATH");
        if (path == null) return null;
        for (String folder : path.split(java.io.File.pathSeparator)) {
            if (folder.isBlank()) continue;
            for (String name : names) {
                Path candidate = Path.of(folder).resolve(name);
                if (Files.isRegularFile(candidate) && Files.isExecutable(candidate)) return candidate.toString();
            }
        }
        return null;
    }

    private static IOException noBrowser() {
        return new IOException("No supported Chromium-based browser was found. Install Microsoft Edge, Google Chrome, Brave or Chromium, then open Modrinth again.");
    }
}
