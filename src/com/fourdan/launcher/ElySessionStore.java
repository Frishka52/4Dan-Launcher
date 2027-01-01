package com.fourdan.launcher;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.TimeUnit;

final class ElySessionStore {
    private static final String SERVICE = "com.fourdan.launcher.ely-session";
    private static final String ACCOUNT = "4dan-launcher";
    private static final String APP_ATTRIBUTE = "4dan-launcher";
    private static final String ACCOUNT_ATTRIBUTE = "ely.by";
    private static final String WINDOWS_FILE = "ely-session.dpapi";
    private static final int OUTPUT_LIMIT = 32 * 1024;

    private ElySessionStore() {}

    static MinecraftService.ElySession load(Path dataRoot) throws Exception {
        String os = osName();
        String payload;
        if (os.contains("windows")) {
            Path encrypted = dataRoot.resolve(WINDOWS_FILE);
            if (!Files.exists(encrypted)) return null;
            payload = powershell(false, Files.readString(encrypted, StandardCharsets.UTF_8));
        } else if (os.contains("mac") || os.contains("darwin")) {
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
        if (os.contains("windows")) {
            String encrypted = powershell(true, payload);
            Files.createDirectories(dataRoot);
            Path target = dataRoot.resolve(WINDOWS_FILE);
            Path temp = target.resolveSibling(target.getFileName() + ".tmp");
            try {
                Files.writeString(temp, encrypted, StandardCharsets.UTF_8);
                try { Files.move(temp, target, java.nio.file.StandardCopyOption.REPLACE_EXISTING, java.nio.file.StandardCopyOption.ATOMIC_MOVE); }
                catch (IOException ignored) { Files.move(temp, target, java.nio.file.StandardCopyOption.REPLACE_EXISTING); }
            } finally {
                Files.deleteIfExists(temp);
            }
            return true;
        }
        if (os.contains("mac") || os.contains("darwin")) {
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
        if (os.contains("windows")) {
            Files.deleteIfExists(dataRoot.resolve(WINDOWS_FILE));
        } else if (os.contains("mac") || os.contains("darwin")) {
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
        CommandResult result = execute(List.of("powershell.exe", "-NoProfile", "-NonInteractive", "-ExecutionPolicy", "Bypass", "-Command", script), input, 15);
        if (result.exitCode() != 0 || result.output().isBlank())
            throw new IOException("Windows DPAPI credential storage is unavailable: " + result.output());
        return result.output().trim();
    }

    private static String commandOutput(String... command) throws Exception {
        CommandResult result;
        try { result = execute(List.of(command), null, 12); }
        catch (IOException ex) {
            if (isMissingProgram(ex)) return null;
            throw ex;
        }
        if (result.exitCode() != 0) return null;
        return result.output().trim();
    }

    private static void macKeychainStore(String payload) throws Exception {
        // Use security's interactive batch mode so the token is sent over stdin, not exposed in argv.
        String encoded = java.util.Base64.getEncoder().encodeToString(payload.getBytes(StandardCharsets.UTF_8));
        String commands = "add-generic-password -U -a " + ACCOUNT + " -s " + SERVICE + " -w " + encoded + "\nquit\n";
        CommandResult result = execute(List.of("security", "-i"), commands, 12);
        if (result.exitCode() != 0) throw new IOException("Could not save Ely.by session in macOS Keychain: " + result.output());
    }

    private static void commandWithInput(String input, String... command) throws Exception {
        CommandResult result = execute(List.of(command), input, 12);
        if (result.exitCode() != 0)
            throw new IOException("Could not save Ely.by session in the system credential store: " + result.output());
    }

    private static void runAllowMissing(String... command) throws Exception {
        try {
            CommandResult result = execute(List.of(command), null, 10);
            if (result.exitCode() != 0) throw new IOException("Credential-store cleanup failed: " + result.output());
        } catch (IOException ex) {
            if (!isMissingProgram(ex)) throw ex;
        }
    }

    private static CommandResult execute(List<String> command, String input, long timeoutSeconds)
            throws IOException, InterruptedException {
        Process process = new ProcessBuilder(command).redirectErrorStream(true).start();
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        Thread reader = new Thread(() -> drain(process.getInputStream(), output), "4dan-credential-command-output");
        reader.setDaemon(true);
        reader.start();
        try {
            if (input != null) {
                try (OutputStream writer = process.getOutputStream()) {
                    writer.write(input.getBytes(StandardCharsets.UTF_8));
                }
            } else {
                process.getOutputStream().close();
            }
            if (!process.waitFor(timeoutSeconds, TimeUnit.SECONDS)) {
                process.destroyForcibly();
                process.waitFor(2, TimeUnit.SECONDS);
                reader.join(1000);
                throw new IOException("Credential-store command timed out.");
            }
            reader.join(1500);
            return new CommandResult(process.exitValue(), output.toString(StandardCharsets.UTF_8));
        } catch (InterruptedException ex) {
            process.destroyForcibly();
            throw ex;
        } catch (IOException ex) {
            process.destroyForcibly();
            throw ex;
        }
    }

    private static void drain(InputStream input, ByteArrayOutputStream output) {
        try (input) {
            byte[] buffer = new byte[2048];
            int read, stored = 0;
            while ((read = input.read(buffer)) != -1) {
                int keep = Math.min(read, Math.max(0, OUTPUT_LIMIT - stored));
                if (keep > 0) {
                    output.write(buffer, 0, keep);
                    stored += keep;
                }
            }
        } catch (IOException ignored) { }
    }

    private static boolean isMissingProgram(IOException ex) {
        String message = ex.getMessage();
        return message != null && message.contains("Cannot run program");
    }

    private record CommandResult(int exitCode, String output) {}

    private static String osName() { return System.getProperty("os.name", "").toLowerCase(Locale.ROOT); }
}
