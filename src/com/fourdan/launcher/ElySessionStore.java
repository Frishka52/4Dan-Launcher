package com.fourdan.launcher;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.TimeUnit;

final class ElySessionStore {
    private static final String SERVICE = "com.fourdan.launcher.ely-session";
    private static final String ACCOUNT = "4dan-launcher";
    private static final String APP_ATTRIBUTE = "4dan-launcher";
    private static final String ACCOUNT_ATTRIBUTE = "ely.by";
    private static final String WINDOWS_FILE = "ely-session.dpapi";

    private ElySessionStore() {}

    static MinecraftService.ElySession load(Path dataRoot) throws Exception {
        String os = osName();
        String payload;
        if (os.contains("win")) {
            Path encrypted = dataRoot.resolve(WINDOWS_FILE);
            if (!Files.exists(encrypted)) return null;
            payload = powershell(false, Files.readString(encrypted, StandardCharsets.UTF_8));
        } else if (os.contains("mac")) {
            String encoded = commandOutput("security", "find-generic-password", "-a", ACCOUNT, "-s", SERVICE, "-w");
            if (encoded == null || encoded.isBlank()) return null;
            payload = new String(java.util.Base64.getDecoder().decode(encoded), StandardCharsets.UTF_8);
        } else if (os.contains("linux")) {
            payload = commandOutput("secret-tool", "lookup", "application", APP_ATTRIBUTE, "account", ACCOUNT_ATTRIBUTE);
            if (payload == null || payload.isBlank()) return null;
        } else {
            return null;
        }
        Map<String, Object> map = Json.object(Json.parse(payload));
        String username = Json.string(map.get("username"), "");
        String uuid = Json.string(map.get("uuid"), "");
        String accessToken = Json.string(map.get("accessToken"), "");
        String clientToken = Json.string(map.get("clientToken"), "");
        if (username.isBlank() || uuid.isBlank() || accessToken.isBlank() || clientToken.isBlank()) return null;
        return new MinecraftService.ElySession(username, uuid, accessToken, clientToken);
    }

    static boolean save(Path dataRoot, MinecraftService.ElySession session) throws Exception {
        String payload = Json.stringify(Json.map(
                "username", session.username(), "uuid", session.uuid(),
                "accessToken", session.accessToken(), "clientToken", session.clientToken()));
        String os = osName();
        if (os.contains("win")) {
            String encrypted = powershell(true, payload);
            Files.createDirectories(dataRoot);
            Files.writeString(dataRoot.resolve(WINDOWS_FILE), encrypted, StandardCharsets.UTF_8);
            return true;
        }
        if (os.contains("mac")) {
            macKeychainStore(payload);
            return true;
        }
        if (os.contains("linux")) {
            commandWithInput(payload, "secret-tool", "store", "--label=4Dan Launcher Ely.by session",
                    "application", APP_ATTRIBUTE, "account", ACCOUNT_ATTRIBUTE);
            return true;
        }
        return false;
    }

    static void clear(Path dataRoot) throws Exception {
        String os = osName();
        if (os.contains("win")) {
            Files.deleteIfExists(dataRoot.resolve(WINDOWS_FILE));
        } else if (os.contains("mac")) {
            runAllowMissing("security", "delete-generic-password", "-a", ACCOUNT, "-s", SERVICE);
        } else if (os.contains("linux")) {
            runAllowMissing("secret-tool", "clear", "application", APP_ATTRIBUTE, "account", ACCOUNT_ATTRIBUTE);
        }
    }

    private static String powershell(boolean protect, String input) throws Exception {
        String script;
        if (protect) {
            script = "$s=[Console]::In.ReadToEnd(); $ss=ConvertTo-SecureString -String $s -AsPlainText -Force; " +
                    "$out=ConvertFrom-SecureString -SecureString $ss; [Console]::Out.Write($out)";
        } else {
            script = "$s=[Console]::In.ReadToEnd(); $ss=ConvertTo-SecureString -String $s; " +
                    "$p=[Runtime.InteropServices.Marshal]::SecureStringToBSTR($ss); " +
                    "try { [Console]::Out.Write([Runtime.InteropServices.Marshal]::PtrToStringBSTR($p)) } " +
                    "finally { [Runtime.InteropServices.Marshal]::ZeroFreeBSTR($p) }";
        }
        Process process = new ProcessBuilder("powershell.exe", "-NoProfile", "-NonInteractive", "-ExecutionPolicy", "Bypass", "-Command", script)
                .redirectErrorStream(true).start();
        try (var writer = process.getOutputStream()) { writer.write(input.getBytes(StandardCharsets.UTF_8)); }
        if (!process.waitFor(15, TimeUnit.SECONDS)) {
            process.destroyForcibly();
            throw new IOException("Windows credential protection timed out.");
        }
        String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8).trim();
        if (process.exitValue() != 0 || output.isBlank()) throw new IOException("Windows DPAPI credential storage is unavailable: " + output);
        return output;
    }

    private static String commandOutput(String... command) throws Exception {
        Process process;
        try { process = new ProcessBuilder(command).redirectErrorStream(true).start(); }
        catch (IOException ex) {
            if (ex.getMessage() != null && ex.getMessage().contains("Cannot run program")) return null;
            throw ex;
        }
        if (!process.waitFor(12, TimeUnit.SECONDS)) {
            process.destroyForcibly();
            throw new IOException("Credential-store command timed out.");
        }
        String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8).trim();
        if (process.exitValue() != 0) return null;
        return output;
    }

    private static void macKeychainStore(String payload) throws Exception {
        // Use security's interactive batch mode so the token is sent over stdin, not exposed in argv.
        String encoded = java.util.Base64.getEncoder().encodeToString(payload.getBytes(StandardCharsets.UTF_8));
        Process process = new ProcessBuilder("security", "-i").redirectErrorStream(true).start();
        try (var writer = new java.io.OutputStreamWriter(process.getOutputStream(), StandardCharsets.UTF_8)) {
            writer.write("add-generic-password -U -a " + ACCOUNT + " -s " + SERVICE + " -w " + encoded + "\n");
            writer.write("quit\n");
        }
        if (!process.waitFor(12, TimeUnit.SECONDS)) {
            process.destroyForcibly();
            throw new IOException("macOS Keychain command timed out.");
        }
        String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8).trim();
        if (process.exitValue() != 0) throw new IOException("Could not save Ely.by session in macOS Keychain: " + output);
    }

    private static void commandWithInput(String input, String... command) throws Exception {
        Process process = new ProcessBuilder(command).redirectErrorStream(true).start();
        try (var writer = process.getOutputStream()) { writer.write(input.getBytes(StandardCharsets.UTF_8)); }
        if (!process.waitFor(12, TimeUnit.SECONDS)) {
            process.destroyForcibly();
            throw new IOException("Credential-store command timed out.");
        }
        String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8).trim();
        if (process.exitValue() != 0) throw new IOException("Could not save Ely.by session in the system credential store: " + output);
    }

    private static void runAllowMissing(String... command) throws Exception {
        try {
            Process process = new ProcessBuilder(command).redirectErrorStream(true).start();
            process.waitFor(10, TimeUnit.SECONDS);
        } catch (IOException ignored) { }
    }

    private static String osName() { return System.getProperty("os.name", "").toLowerCase(Locale.ROOT); }
}
