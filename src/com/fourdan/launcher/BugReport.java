package com.fourdan.launcher;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.regex.Pattern;

/** Writes a bug report to a text file on this computer. Nothing is sent anywhere. */
final class BugReport {
    private static final Pattern SECRETS = Pattern.compile(
            "(?i)(token:|--(?:accessToken|session|clientToken)[ =]+|\"?(?:access|refresh|client)_?token\"?\\s*[=:]\\s*\"?|bearer\\s+)[^\\s\",}]+");
    private static final Pattern JWT = Pattern.compile("eyJ[\\w-]+\\.[\\w-]+\\.[\\w-]*");

    private BugReport() {}

    /** Removes sign-in tokens and the name of the home folder. */
    static String redact(String text, String home) {
        String clean = SECRETS.matcher(text).replaceAll("$1[hidden]");
        clean = JWT.matcher(clean).replaceAll("[hidden]");
        if (home != null && home.length() > 3) {
            clean = clean.replace(home, "~").replace(home.replace('\\', '/'), "~");
        }
        return clean;
    }

    static Path write(LauncherData data, String description, String console) throws IOException {
        StringBuilder report = new StringBuilder("4Dan Launcher bug report\n");
        LocalDateTime now = LocalDateTime.now();
        line(report, "Created", now.withNano(0));
        report.append("\n--- What happened ---\n").append(description.strip()).append('\n');
        report.append("\n--- System ---\n");
        line(report, "OS", System.getProperty("os.name") + " " + System.getProperty("os.version")
                + " (" + System.getProperty("os.arch") + ")");
        line(report, "Java", System.getProperty("java.version") + " · " + System.getProperty("java.vendor"));
        line(report, "Java home", System.getProperty("java.home"));
        line(report, "CPU threads", Runtime.getRuntime().availableProcessors());
        line(report, "System RAM, GB", data.maxAllocatableRamGb());
        report.append("\n--- Settings ---\n");
        line(report, "Language / theme / accent", data.language + " / " + data.theme + " / " + data.accent);
        line(report, "Zoom", data.zoom + "%");
        line(report, "Minecraft RAM, GB", data.ramGb);
        line(report, "Java path", data.javaPath.isBlank() ? "(automatic)" : data.javaPath);
        line(report, "Auto-download Java", data.autoDownloadJava);
        line(report, "JVM arguments", data.jvmArgs);
        line(report, "Discord / close after launch / snow", data.discordEnabled + " / " + data.closeAfterLaunch + " / " + data.snow);
        report.append("\n--- Builds ---\n");
        for (LauncherData.Build build : data.builds) {
            line(report, build.id.equals(data.selectedBuildId) ? "* selected" : "-", build.displayName());
        }
        report.append("\n--- Console ---\n").append(console.isBlank() ? "(empty)\n" : console);

        Path folder = data.root.resolve("reports");
        Files.createDirectories(folder);
        String stamp = now.format(DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss"));
        Path file = folder.resolve("bug-" + stamp + ".txt");
        for (int i = 2; Files.exists(file); i++) file = folder.resolve("bug-" + stamp + "-" + i + ".txt");
        Files.writeString(file, redact(report.toString(), System.getProperty("user.home")), StandardCharsets.UTF_8);
        return file;
    }

    private static void line(StringBuilder report, String name, Object value) {
        report.append(name).append(": ").append(value).append('\n');
    }
}
