package com.fourdan.launcher;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

/** Offline smoke tests for the core pieces (no network or GUI required). */
public final class SelfTest {
    public static void main(String[] args) throws Exception {
        testJsonRoundTrip();
        testArgumentParser();
        testBuildDisplayName();
        testDiscordApplicationIdValidation();
        testDiscordIpcHandshake();
        testLocalAccounts();
        testBugReportRedaction();
        testSkinHead();
        System.out.println("4Dan Launcher self-tests passed.");
    }

    private static void testJsonRoundTrip() {
        Map<String, Object> input = Json.map(
                "title", "Möbius \"test\"",
                "enabled", true,
                "count", 42,
                "values", List.of("one", "two", 3.5));
        String encoded = Json.stringify(input);
        Map<String, Object> decoded = Json.object(Json.parse(encoded));
        require("Möbius \"test\"".equals(decoded.get("title")), "JSON unicode and quotes");
        require(Boolean.TRUE.equals(decoded.get("enabled")), "JSON boolean");
        require(Json.integer(decoded.get("count"), 0) == 42, "JSON integer");
        require(Json.array(decoded.get("values")).size() == 3, "JSON array");
    }

    private static void testBugReportRedaction() {
        String clean = BugReport.redact("Session ID is token:abc123:ffff\n--accessToken qwerty \"accessToken\": \"zzz\" C:\\Users\\Dan\\x",
                "C:\\Users\\Dan");
        require(!clean.contains("abc123") && !clean.contains("qwerty") && !clean.contains("zzz"), "tokens hidden");
        require(clean.contains("~\\x"), "home folder hidden");
    }

    private static void testSkinHead() {
        var skin = new java.awt.image.BufferedImage(64, 64, java.awt.image.BufferedImage.TYPE_INT_ARGB);
        var g = skin.createGraphics();
        g.setColor(java.awt.Color.RED);
        g.fillRect(8, 8, 8, 8);
        g.dispose();
        var head = SkinHead.crop(skin);
        require(head != null && head.getRGB(head.getWidth() / 2, head.getHeight() / 2) == 0xFFFF0000, "skin face cropped");
        require(SkinHead.crop(new java.awt.image.BufferedImage(10, 10, java.awt.image.BufferedImage.TYPE_INT_ARGB)) == null,
                "bad skin size rejected");
    }

    private static void testArgumentParser() {
        List<String> args = MinecraftService.splitArgs("-Xmx4G \"-Dmessage=hello world\" -Dflag=true");
        require(args.size() == 3, "argument count");
        require(args.get(1).equals("-Dmessage=hello world"), "quoted JVM argument");
    }

    private static void testBuildDisplayName() {
        LauncherData.Build build = new LauncherData.Build();
        build.name = "My Survival";
        build.minecraftVersion = "1.21.4";
        build.loader = "fabric";
        build.loaderVersion = "0.16.9";
        require(build.toString().equals(build.displayName()), "build combo display uses a readable name");
        require(build.toString().contains("My Survival") && build.toString().contains("1.21.4"), "build display contains build and game version");
    }

    private static void testDiscordApplicationIdValidation() {
        require(DiscordPresence.isValidApplicationId("123456789012345678"), "valid Discord app ID accepted");
        require(!DiscordPresence.isValidApplicationId("PASTE_YOUR_DISCORD_APPLICATION_ID_HERE"), "placeholder Discord app ID rejected");
        require(!DiscordPresence.isValidApplicationId(""), "blank Discord app ID rejected");
    }


    private static void testDiscordIpcHandshake() throws Exception {
        if (System.getProperty("os.name", "").toLowerCase().contains("win")) return;
        Path temp = Files.createTempDirectory("4dan-discord-test-");
        String previousIpcDir = System.getProperty("fourdan.discord.ipcDir");
        java.util.concurrent.CountDownLatch activityReceived = new java.util.concurrent.CountDownLatch(1);
        java.util.concurrent.atomic.AtomicReference<Throwable> serverFailure = new java.util.concurrent.atomic.AtomicReference<>();
        try (var server = java.nio.channels.ServerSocketChannel.open(java.net.StandardProtocolFamily.UNIX)) {
            Path socketPath = temp.resolve("discord-ipc-0");
            server.bind(java.net.UnixDomainSocketAddress.of(socketPath));
            System.setProperty("fourdan.discord.ipcDir", temp.toString());
            Thread fakeDiscord = new Thread(() -> {
                try (var client = server.accept()) {
                    var handshake = readIpcPacket(client);
                    require(handshake.opcode == 0, "Discord IPC sends handshake opcode");
                    require(handshake.payload.contains("123456789012345678"), "Discord IPC handshake carries the configured application ID: " + handshake.payload);
                    writeIpcPacket(client, 1, "{\"cmd\":\"DISPATCH\",\"evt\":\"READY\",\"data\":{}}" );
                    var activity = readIpcPacket(client);
                    require(activity.opcode == 1, "Discord activity uses FRAME opcode");
                    require(activity.payload.contains("SET_ACTIVITY"), "Discord sends SET_ACTIVITY after READY: " + activity.payload);
                    require(activity.payload.contains("\"Playing Minecraft\""), "Discord activity includes game details");
                    activityReceived.countDown();
                } catch (Throwable ex) {
                    serverFailure.set(ex);
                    activityReceived.countDown();
                }
            }, "fake-discord-ipc-test");
            fakeDiscord.setDaemon(true);
            fakeDiscord.start();
            try (DiscordPresence presence = new DiscordPresence(message -> {})) {
                presence.setActivity("123456789012345678", "Playing Minecraft", "1.21.4 · Test_Player", 1_700_000_000L);
                require(activityReceived.await(3, java.util.concurrent.TimeUnit.SECONDS), "Discord IPC activity received by fake server");
                if (serverFailure.get() != null) throw new AssertionError("Fake Discord IPC failed", serverFailure.get());
            }
            fakeDiscord.join(1000);
        } finally {
            if (previousIpcDir == null) System.clearProperty("fourdan.discord.ipcDir");
            else System.setProperty("fourdan.discord.ipcDir", previousIpcDir);
            try (var walk = Files.walk(temp)) {
                walk.sorted(java.util.Comparator.reverseOrder()).forEach(path -> {
                    try { Files.deleteIfExists(path); } catch (Exception ignored) { }
                });
            }
        }
    }

    private record IpcPacket(int opcode, String payload) {}

    private static IpcPacket readIpcPacket(java.nio.channels.SocketChannel channel) throws Exception {
        java.nio.ByteBuffer header = java.nio.ByteBuffer.allocate(8).order(java.nio.ByteOrder.LITTLE_ENDIAN);
        while (header.hasRemaining()) if (channel.read(header) < 0) throw new java.io.EOFException("IPC closed during header");
        header.flip();
        int opcode = header.getInt();
        int length = header.getInt();
        if (length < 0 || length > 1024 * 1024) throw new java.io.IOException("Bad IPC frame length");
        java.nio.ByteBuffer body = java.nio.ByteBuffer.allocate(length);
        while (body.hasRemaining()) if (channel.read(body) < 0) throw new java.io.EOFException("IPC closed during payload");
        return new IpcPacket(opcode, java.nio.charset.StandardCharsets.UTF_8.decode((java.nio.ByteBuffer) body.flip()).toString());
    }

    private static void writeIpcPacket(java.nio.channels.SocketChannel channel, int opcode, String payload) throws Exception {
        byte[] bytes = payload.getBytes(java.nio.charset.StandardCharsets.UTF_8);
        java.nio.ByteBuffer frame = java.nio.ByteBuffer.allocate(8 + bytes.length).order(java.nio.ByteOrder.LITTLE_ENDIAN);
        frame.putInt(opcode).putInt(bytes.length).put(bytes).flip();
        while (frame.hasRemaining()) channel.write(frame);
    }

    private static void testLocalAccounts() throws Exception {
        Path temp = Files.createTempDirectory("4dan-self-test-");
        try {
            LauncherData store = new LauncherData(temp.resolve("store"));
            store.load();
            char[] password = "sample-pass".toCharArray();
            char[] repeat = "sample-pass".toCharArray();
            LauncherData.Account account = store.register("Test_Player", password, repeat);
            store.rememberAccount(account);
            require(account.offlineUuid().length() == 32, "offline UUID");
            require(store.login("test_player", "sample-pass".toCharArray()).id.equals(account.id), "case-insensitive login");
            LauncherData reloaded = new LauncherData(temp.resolve("store"));
            reloaded.load();
            require(reloaded.rememberedAccount() != null && reloaded.rememberedAccount().id.equals(account.id), "remember last local profile after restart");
            Json.write(store.cacheFile, Json.map("selectedBuildId", ""));
            LauncherData migrated = new LauncherData(temp.resolve("store"));
            migrated.load();
            require(migrated.rememberedAccount() != null && migrated.rememberedAccount().id.equals(account.id), "migrate existing single-profile 2.0 installation");
            require(reloaded.maxAllocatableRamGb() >= 1, "physical RAM detection returns a safe allocation limit");
            require(reloaded.clampRam(Integer.MAX_VALUE) == reloaded.maxAllocatableRamGb(), "RAM allocation is clamped to physical-memory limit");
            if (reloaded.maxAllocatableRamGb() >= 2) require(reloaded.clampRam(2) == 2, "even whole-number RAM allocation remains selectable");
            boolean rejected = false;
            try { store.login("Test_Player", "wrong-password".toCharArray()); }
            catch (LauncherData.AuthException expected) { rejected = true; }
            require(rejected, "wrong password must be rejected");
            String json = Files.readString(store.accountsFile);
            require(!json.contains("sample-pass"), "plaintext password must not be stored");
            store.saveSettings();
        } finally {
            try (var walk = Files.walk(temp)) {
                walk.sorted(java.util.Comparator.reverseOrder()).forEach(path -> {
                    try { Files.deleteIfExists(path); } catch (Exception ignored) { }
                });
            }
        }
    }

    private static void require(boolean value, String test) {
        if (!value) throw new AssertionError("Failed: " + test);
    }
}
