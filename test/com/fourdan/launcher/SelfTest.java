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
        testAnimationCompletion();
        testJavaRuntimePlatformMapping();
        testJavaRuntimeArchiveExtraction();
        testMinecraftManifestCache();
        testBuildDisplayName();
        testVersionModeNavigationAndSwitcher();
        testLaunchPickerModeVisibility();
        testLauncherVersionMetadata();
        testNativeFileDialogFilters();
        testOptifineVersionParsing();
        testLoaderMetadataCache();
        testLoaderMetadataRequestDeduplication();
        testDiscordApplicationIdValidation();
        testDiscordIpcHandshake();
        testLocalAccounts();
        testBugReportRedaction();
        testSkinHead();
        testElyTextureFallbackParsing();
        testChromeWindowShape();
        testForgeLauncherProfilePreparation();
        testForgeEmbeddedLibraryPreparation();
        testFolderNames();
        require(DiscordPresence.isValidApplicationId(DiscordConfig.applicationId()), "Discord ID decrypts");
        require("HD_U_J9".equals(Loaders.shortVersion("optifine", "OptiFine_1.21.4_HD_U_J9.jar")), "OptiFine edition");
        require("1.8.9".equals(Loaders.parseOptifine("x?f=OptiFine_1.8.9_HD_U_M5.jar").keySet().iterator().next()), "OptiFine list");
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


    private static void testAnimationCompletion() throws Exception {
        java.util.concurrent.atomic.AtomicInteger completed = new java.util.concurrent.atomic.AtomicInteger();
        javax.swing.SwingUtilities.invokeAndWait(() -> {
            Anim immediate = new Anim(20, 0, ignored -> {});
            immediate.to(0, completed::incrementAndGet);
            Anim cancelled = new Anim(100, 0, ignored -> {});
            cancelled.to(1, completed::incrementAndGet);
            cancelled.set(0);
        });
        require(completed.get() == 1, "animation callback runs when its target is already reached");
        Thread.sleep(180);
        require(completed.get() == 1, "setting an animation cancels its pending completion callback");
    }

    private static void testJavaRuntimePlatformMapping() throws Exception {
        require("x64".equals(JavaRuntimeManager.archKey("amd64")), "AMD64 maps to Adoptium x64");
        require("aarch64".equals(JavaRuntimeManager.archKey("arm64")), "ARM64 maps to Adoptium aarch64");
        require("x86".equals(JavaRuntimeManager.archKey("i686")), "32-bit x86 maps to Adoptium x86");
        require(MinecraftService.parseJavaMajor("1.8.0_402") == 8, "legacy Java version parsing");
        require(MinecraftService.parseJavaMajor("21.0.5") == 21, "modern Java version parsing");
        boolean rejected = false;
        try { JavaRuntimeManager.archKey("unknown-cpu"); }
        catch (java.io.IOException expected) { rejected = true; }
        require(rejected, "unsupported runtime architectures fail with a useful error");
    }

    private static void testJavaRuntimeArchiveExtraction() throws Exception {
        Path temp = Files.createTempDirectory("4dan-java-archive-test-");
        try {
            Path archive = temp.resolve("runtime.tar.gz");
            try (var file = Files.newOutputStream(archive);
                 var gzip = new java.util.zip.GZIPOutputStream(file)) {
                writeTarEntry(gzip, "temurin-jre/bin/java", "java-runtime".getBytes(java.nio.charset.StandardCharsets.UTF_8), '0', "");
                gzip.write(new byte[1024]);
            }
            Path destination = temp.resolve("runtime");
            JavaRuntimeManager.extractArchive(archive, destination);
            require("java-runtime".equals(Files.readString(destination.resolve("bin/java"))),
                    "Adoptium tar.gz runtimes extract into the launcher runtime folder");

            Path unsafeArchive = temp.resolve("unsafe.tar.gz");
            try (var file = Files.newOutputStream(unsafeArchive);
                 var gzip = new java.util.zip.GZIPOutputStream(file)) {
                writeTarEntry(gzip, "temurin-jre/../../escaped", new byte[]{1}, '0', "");
                gzip.write(new byte[1024]);
            }
            boolean rejected = false;
            try { JavaRuntimeManager.extractArchive(unsafeArchive, temp.resolve("unsafe-runtime")); }
            catch (java.io.IOException expected) { rejected = true; }
            require(rejected && !Files.exists(temp.resolve("escaped")),
                    "Java runtime tar extraction rejects path traversal entries");

            String oldOs = System.getProperty("os.name");
            try {
                System.setProperty("os.name", "Darwin");
                Path macJava = new LauncherData(temp.resolve("mac-store")).runtimeJava(21);
                require(macJava.toString().contains("Contents" + java.io.File.separator + "Home"),
                        "Darwin Adoptium runtime resolves Java from Contents/Home/bin");
                require("mac".equals(JavaRuntimeManager.osKey()),
                        "Darwin is detected as macOS rather than Windows");
            } finally {
                if (oldOs == null) System.clearProperty("os.name");
                else System.setProperty("os.name", oldOs);
            }
        } finally {
            try (var walk = Files.walk(temp)) {
                walk.sorted(java.util.Comparator.reverseOrder()).forEach(path -> {
                    try { Files.deleteIfExists(path); } catch (Exception ignored) { }
                });
            }
        }
    }

    private static void testMinecraftManifestCache() throws Exception {
        Path temp = Files.createTempDirectory("4dan-manifest-cache-test-");
        try {
            LauncherData data = new LauncherData(temp.resolve("store"));
            data.load();
            List<Object> versions = List.of(
                    Json.map("id", "1.21.4", "type", "release", "url", "https://example.invalid/release.json", "sha1", "a".repeat(40)),
                    Json.map("id", "24w14a", "type", "snapshot", "url", "https://example.invalid/snapshot.json", "sha1", "b".repeat(40)));
            Json.write(data.cacheDir.resolve("minecraft-version-manifest.json"), Json.map(
                    "fetchedAt", System.currentTimeMillis(),
                    "manifest", Json.map("latest", Json.map("release", "1.21.4", "snapshot", "24w14a"), "versions", versions)));
            MinecraftService service = new MinecraftService(data);
            List<MinecraftService.VersionEntry> stable = service.versions(false);
            List<MinecraftService.VersionEntry> all = service.versions(true);
            require(stable.size() == 1 && "1.21.4".equals(stable.get(0).id()),
                    "fresh cached Minecraft manifest supplies release versions without a network request");
            require(all.size() == 2 && "24w14a".equals(all.get(1).id()),
                    "cached Minecraft manifest retains snapshots when requested");
            require("1.21.4".equals(service.latestRelease()), "latest release is read from the shared manifest cache");
        } finally {
            try (var walk = Files.walk(temp)) {
                walk.sorted(java.util.Comparator.reverseOrder()).forEach(path -> {
                    try { Files.deleteIfExists(path); } catch (Exception ignored) { }
                });
            }
        }
    }

    private static void writeTarEntry(java.io.OutputStream out, String name, byte[] data, char type, String linkName)
            throws java.io.IOException {
        byte[] header = new byte[512];
        putTarString(header, 0, 100, name);
        putTarOctal(header, 100, 8, 0755);
        putTarOctal(header, 108, 8, 0);
        putTarOctal(header, 116, 8, 0);
        putTarOctal(header, 124, 12, data.length);
        putTarOctal(header, 136, 12, 0);
        java.util.Arrays.fill(header, 148, 156, (byte) ' ');
        header[156] = (byte) type;
        putTarString(header, 157, 100, linkName);
        putTarString(header, 257, 6, "ustar");
        putTarString(header, 263, 2, "00");
        long checksum = 0;
        for (byte value : header) checksum += value & 0xff;
        String check = String.format(java.util.Locale.ROOT, "%06o", checksum);
        putTarString(header, 148, 6, check);
        header[154] = 0;
        header[155] = (byte) ' ';
        out.write(header);
        out.write(data);
        int padding = (512 - data.length % 512) % 512;
        if (padding > 0) out.write(new byte[padding]);
    }

    private static void putTarString(byte[] header, int offset, int length, String value) {
        byte[] bytes = value.getBytes(java.nio.charset.StandardCharsets.UTF_8);
        System.arraycopy(bytes, 0, header, offset, Math.min(bytes.length, length));
    }

    private static void putTarOctal(byte[] header, int offset, int length, long value) {
        String octal = String.format(java.util.Locale.ROOT, "%0" + (length - 1) + "o", value);
        putTarString(header, offset, length - 1, octal);
        header[offset + length - 1] = 0;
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

    private static void testElyTextureFallbackParsing() throws Exception {
        String url = SkinHead.textureUrl("{\"SKIN\":{\"url\":\"http://ely.by/storage/skins/test.png\"}}");
        require("http://ely.by/storage/skins/test.png".equals(url), "Ely.by texture metadata fallback reads the skin URL");
        require(SkinHead.textureUrl("{} ").isBlank(), "missing Ely.by skin metadata is handled as no skin");
        String profilePayload = java.util.Base64.getEncoder().encodeToString(
                "{\"textures\":{\"SKIN\":{\"url\":\"http://ely.by/storage/skins/profile.png\"}}}"
                        .getBytes(java.nio.charset.StandardCharsets.UTF_8));
        String profileJson = "{\"properties\":[{\"name\":\"textures\",\"value\":\"" + profilePayload + "\"}]}";
        require("http://ely.by/storage/skins/profile.png".equals(SkinHead.profileTextureUrl(profileJson)),
                "Ely.by signed profile fallback decodes its base64 skin texture");
        require(SkinHead.profileTextureUrl("{\"properties\":[]}").isBlank(),
                "profile without textures is handled as no skin");
        var upgraded = SkinHead.secureTextureUri(url);
        require("https".equals(upgraded.getScheme()) && "ely.by".equals(upgraded.getHost()),
                "trusted Ely.by texture URLs are upgraded to HTTPS");
        boolean rejected = false;
        try { SkinHead.secureTextureUri("https://example.invalid/skin.png"); }
        catch (java.io.IOException expected) { rejected = true; }
        require(rejected, "skin fallback rejects untrusted texture hosts");
    }

    private static void testChromeWindowShape() {
        java.awt.Shape normal = Chrome.shapeFor(1000, 700, false);
        require(normal != null && normal.contains(500, 350), "normal window receives a rounded shape");
        require(!normal.contains(0, 0), "rounded window excludes square corner pixels");
        require(Chrome.shapeFor(1000, 700, true) == null, "maximized window clears its rounded shape");
        require(Chrome.shapeFor(0, 700, false) == null, "shape is not created for an unlaid-out window");
    }

    private static void testForgeLauncherProfilePreparation() throws Exception {
        Path temp = Files.createTempDirectory("4dan-forge-profile-test-");
        try {
            Path gameRoot = temp.resolve(".minecraft");
            Loaders.ensureLauncherProfiles(gameRoot);
            Map<String, Object> saved = Json.object(Json.read(gameRoot.resolve("launcher_profiles.json"), Json.map()));
            require(saved.get("profiles") instanceof Map<?, ?>, "Forge installer gets a valid launcher profiles map");
            require(saved.get("authenticationDatabase") instanceof Map<?, ?>,
                    "Forge installer gets a valid authentication database map");
            require(saved.get("launcherVersion") instanceof Map<?, ?>,
                    "Forge installer gets launcher version metadata");

            Path secondRoot = temp.resolve("microsoft-store");
            Files.createDirectories(secondRoot);
            Json.write(secondRoot.resolve("launcher_profiles_microsoft_store.json"),
                    Json.map("profiles", Json.map("existing-profile", Json.map("name", "Existing"))));
            Loaders.ensureLauncherProfiles(secondRoot);
            Map<String, Object> recovered = Json.object(Json.read(secondRoot.resolve("launcher_profiles.json"), Json.map()));
            require(Json.object(recovered.get("profiles")).containsKey("existing-profile"),
                    "Forge profile preparation preserves Microsoft Store launcher profiles");
        } finally {
            try (var walk = Files.walk(temp)) {
                walk.sorted(java.util.Comparator.reverseOrder()).forEach(path -> {
                    try { Files.deleteIfExists(path); } catch (Exception ignored) { }
                });
            }
        }
    }

    private static void testForgeEmbeddedLibraryPreparation() throws Exception {
        Path temp = Files.createTempDirectory("4dan-forge-library-test-");
        try {
            LauncherData data = new LauncherData(temp.resolve("store"));
            data.load();
            String relative = "com/example/demo/1.0/demo-1.0.jar";
            byte[] library = "embedded-forge-library".getBytes(java.nio.charset.StandardCharsets.UTF_8);
            String sha1 = java.util.HexFormat.of().formatHex(
                    java.security.MessageDigest.getInstance("SHA-1").digest(library));
            Path installer = temp.resolve("forge-installer.jar");
            try (var output = new java.util.zip.ZipOutputStream(Files.newOutputStream(installer))) {
                output.putNextEntry(new java.util.zip.ZipEntry("maven/" + relative));
                output.write(library);
                output.closeEntry();
            }
            Map<String, Object> profile = Json.map("libraries", List.of(Json.map(
                    "name", "com.example:demo:1.0",
                    "downloads", Json.map("artifact", Json.map("path", relative, "sha1", sha1, "size", library.length)))));
            try (var zip = new java.util.zip.ZipFile(installer.toFile())) {
                Loaders.prepareForgeLibraries(zip, data, profile, (fraction, message) -> {});
            }
            Path installed = data.librariesDir.resolve(relative);
            require(Files.isRegularFile(installed) && java.util.Arrays.equals(library, Files.readAllBytes(installed)),
                    "Forge installer libraries are extracted from embedded Maven artifacts and checksum-verified");

            // Older Forge profiles sometimes omit artifact.path and rely on Maven coordinates.
            // Exercise classifier + extension and non-JAR artifacts so the prefetcher derives the
            // same on-disk filenames as Maven/Forge.
            Path coordinateInstaller = temp.resolve("forge-coordinate-installer.jar");
            String classifierPath = "org/example/lib/1.2/lib-1.2-native.zip";
            String pomPath = "org/example/lib/1.2/lib-1.2.pom";
            byte[] classifierBytes = "native-archive".getBytes(java.nio.charset.StandardCharsets.UTF_8);
            byte[] pomBytes = "pom-metadata".getBytes(java.nio.charset.StandardCharsets.UTF_8);
            try (var output = new java.util.zip.ZipOutputStream(Files.newOutputStream(coordinateInstaller))) {
                output.putNextEntry(new java.util.zip.ZipEntry("maven/" + classifierPath));
                output.write(classifierBytes);
                output.closeEntry();
                output.putNextEntry(new java.util.zip.ZipEntry("maven/" + pomPath));
                output.write(pomBytes);
                output.closeEntry();
            }
            Map<String, Object> coordinateProfile = Json.map("libraries", List.of(
                    Json.map("name", "org.example:lib:1.2:native@zip", "downloads", Json.map("artifact", Json.map("size", classifierBytes.length))),
                    Json.map("name", "org.example:lib:1.2@pom", "downloads", Json.map("artifact", Json.map("size", pomBytes.length)))));
            try (var zip = new java.util.zip.ZipFile(coordinateInstaller.toFile())) {
                Loaders.prepareForgeLibraries(zip, data, coordinateProfile, (fraction, message) -> {});
            }
            require(Files.isRegularFile(data.librariesDir.resolve(classifierPath)),
                    "Forge Maven coordinates preserve classifiers and non-JAR extensions");
            require(Files.isRegularFile(data.librariesDir.resolve(pomPath)),
                    "Forge Maven coordinates handle version-level extensions");

            Map<String, Object> unsafe = Json.map("libraries", List.of(Json.map(
                    "name", "com.example:bad:1.0",
                    "downloads", Json.map("artifact", Json.map("path", "../../outside.jar")))));
            boolean rejected = false;
            try (var zip = new java.util.zip.ZipFile(installer.toFile())) {
                Loaders.prepareForgeLibraries(zip, data, unsafe, (fraction, message) -> {});
            } catch (java.io.IOException expected) { rejected = true; }
            require(rejected, "Forge installer library paths cannot escape the libraries directory");
        } finally {
            try (var walk = Files.walk(temp)) {
                walk.sorted(java.util.Comparator.reverseOrder()).forEach(path -> {
                    try { Files.deleteIfExists(path); } catch (Exception ignored) { }
                });
            }
        }
    }

    private static void testFolderNames() throws Exception {
        var root = java.nio.file.Files.createTempDirectory("4dan-folders");
        var first = new LauncherData(root);
        first.load();
        require(!first.setupDone, "a new install asks for setup");
        for (String id : new String[]{"aaaa", "bbbb"}) {
            var build = new LauncherData.Build();
            build.id = id;
            build.minecraftVersion = "1.20.1";
            build.loader = "forge";
            first.builds.add(build);
            java.nio.file.Files.createDirectories(first.instancesDir.resolve(id).resolve("saves/world"));
        }
        first.saveBuilds();
        var second = new LauncherData(root);
        second.load();
        require(second.setupDone, "an existing install is not asked again");
        require("1.20.1-Forge".equals(second.builds.get(0).folder), "folder named after the version");
        require("1.20.1-Forge (2)".equals(second.builds.get(1).folder), "second folder numbered");
        require(java.nio.file.Files.isDirectory(second.builds.get(1).gameDir(second).resolve("saves/world")), "worlds moved");
        require(!java.nio.file.Files.exists(second.instancesDir.resolve("aaaa")), "old folder gone");
        var third = new LauncherData(root);
        third.load();
        require("1.20.1-Forge (2)".equals(third.builds.get(1).folder), "name kept");
    }

    private static void testArgumentParser() {
        List<String> args = MinecraftService.splitArgs("-Xmx4G \"-Dmessage=hello world\" -Dflag=true");
        require(args.size() == 3, "argument count");
        require(args.get(1).equals("-Dmessage=hello world"), "quoted JVM argument");
    }

    private static void testVersionModeNavigationAndSwitcher() {
        require(Sidebar.showBuildNavigation(0), "per-build mode shows the build navigation entry");
        require(!Sidebar.showBuildNavigation(1), "version mode hides the build navigation entry");
        require(!Sidebar.showBuildNavigation(2), "no-builds mode hides the build navigation entry");

        LauncherData.Build vanilla = new LauncherData.Build();
        vanilla.id = "vanilla-1181";
        vanilla.minecraftVersion = "1.18.1";
        vanilla.loader = "vanilla";
        LauncherData.Build forge = new LauncherData.Build();
        forge.id = "forge-1181";
        forge.minecraftVersion = "1.18.1";
        forge.loader = "forge";
        forge.loaderVersion = "39.1.0";
        LauncherData.Build newer = new LauncherData.Build();
        newer.id = "vanilla-1204";
        newer.minecraftVersion = "1.20.4";
        newer.loader = "vanilla";

        List<LauncherData.Build> unique = HeroPage.uniqueVersionEntries(List.of(vanilla, forge, newer), forge.id);
        require(unique.size() == 2, "version-mode selector removes duplicate Minecraft versions");
        require(unique.get(0) == forge, "version-mode selector prefers the selected build among duplicate versions");
        require(unique.get(1) == newer, "version-mode selector preserves version order");
        require("1.18.1".equals(HeroPage.switcherLabel(forge, 1)),
                "version-mode selector label omits modification names");
        require("1.18.1  ·  Forge".equals(HeroPage.switcherLabel(forge, 0)),
                "per-build selector keeps its loader label");
    }

    private static void testLaunchPickerModeVisibility() {
        require(!Dialogs.shouldShowVersionSelection(true, 1),
                "version-mode launch picker hides the Minecraft version search and list");
        require(Dialogs.shouldShowVersionSelection(false, 1),
                "version-mode Add Build flow retains the Minecraft version selector");
        require(Dialogs.shouldShowVersionSelection(true, 0),
                "per-build launch picker retains the Minecraft version selector");
        require(Dialogs.shouldShowVersionSelection(true, 2),
                "direct/no-build launch picker retains the Minecraft version selector");
    }

    private static void testLauncherVersionMetadata() throws Exception {
        try (var input = SelfTest.class.getResourceAsStream("/launcher.json")) {
            require(input != null, "launcher version metadata is packaged as a resource");
            String json = new String(input.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
            String fromFile = LauncherVersion.parse(json);
            require(!fromFile.isBlank() && !"unknown".equals(fromFile),
                    "launcher version metadata contains a usable version");
            require(fromFile.equals(LauncherVersion.current()),
                    "settings version label reads its value from launcher.json");
        }
        require("unknown".equals(LauncherVersion.parse("{\"version\":\"\"}")),
                "invalid launcher version metadata fails safely");
    }

    private static void testNativeFileDialogFilters() {
        require(NativeFileDialog.isImageName("wallpaper.PNG"), "native wallpaper picker accepts PNG files");
        require(NativeFileDialog.isImageName("wallpaper.jpeg"), "native wallpaper picker accepts JPEG files");
        require(!NativeFileDialog.isImageName("readme.txt"), "native wallpaper picker filters unrelated files");
        require(NativeFileDialog.isJavaExecutableName("java.exe", true), "Windows Java picker accepts java.exe");
        require(NativeFileDialog.isJavaExecutableName("javaw.exe", true), "Windows Java picker accepts javaw.exe");
        require(NativeFileDialog.isJavaExecutableName("java", false), "Unix Java picker accepts java");
        require(!NativeFileDialog.isJavaExecutableName("javaw.exe", false), "Unix Java picker filters Windows executables");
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

    private static void testOptifineVersionParsing() {
        String page = """
                <a href="adloadx?f=OptiFine_26.3_HD_U_K3.jar">Download</a>
                <a href="adloadx?f=OptiFine_1.21.11_HD_U_J9.jar">Download</a>
                <a href="adloadx?f=OptiFine_1.21.11_HD_U_J8.jar">Older build</a>
                <a href="adloadx?f=OptiFine_1.20_HD_U_I5.jar">Download</a>
                <a href="adloadx?f=OptiFine_1.20.0_HD_U_I5.jar">Normalized build</a>
                """;
        Map<String, String> builds = Loaders.parseOptifine(page);
        require("OptiFine_26.3_HD_U_K3.jar".equals(builds.get("26.3")), "OptiFine parser supports current major Minecraft versions");
        require("OptiFine_1.21.11_HD_U_J9.jar".equals(builds.get("1.21.11")), "OptiFine parser keeps newest build for each game version");
        require("OptiFine_1.20_HD_U_I5.jar".equals(builds.get("1.20")), "OptiFine parser preserves 1.20 instead of truncating it to 1.2");
        Map<String, String> normalized = Loaders.parseOptifine("OptiFine_1.20.0_HD_U_I5.jar");
        require("OptiFine_1.20.0_HD_U_I5.jar".equals(normalized.get("1.20")),
                "three-part trailing zero versions normalize to their two-part game version");
        Map<String, String> previews = Loaders.parseOptifine("""
                <a href="adloadx?f=preview_OptiFine_1.21.10_HD_U_J7_pre11.jar">Preview</a>
                <a href="adloadx?f=OptiFine_1.21.10_HD_U_J7.jar">Release</a>
                """);
        require("preview_OptiFine_1.21.10_HD_U_J7_pre11.jar".equals(previews.get("1.21.10")),
                "OptiFine preview prefix is retained for download requests");
        require("HD_U_J7_pre11".equals(Loaders.shortVersion("optifine", previews.get("1.21.10"))),
                "preview prefix is omitted from the displayed OptiFine edition");
        require("preview_OptiFine_1.21.10_HD_U_J7_pre11.jar".equals(
                        Loaders.canonicalOptifineFileName("OptiFine_1.21.10_HD_U_J7_pre11.jar")),
                "legacy saved preview builds are upgraded to the required download filename");
        require("OptiFine_1.21.10_HD_U_J7.jar".equals(
                        Loaders.canonicalOptifineFileName("OptiFine_1.21.10_HD_U_J7.jar")),
                "regular OptiFine filenames remain unchanged");
    }

    private static void testDiscordApplicationIdValidation() {
        require(DiscordPresence.isValidApplicationId("123456789012345678"), "valid Discord app ID accepted");
        require(!DiscordPresence.isValidApplicationId("PASTE_YOUR_DISCORD_APPLICATION_ID_HERE"), "placeholder Discord app ID rejected");
        require(!DiscordPresence.isValidApplicationId(""), "blank Discord app ID rejected");
    }

    private static void testLoaderMetadataCache() throws Exception {
        Path temp = Files.createTempDirectory("4dan-loader-cache-test-");
        try {
            LauncherData data = new LauncherData(temp.resolve("store"));
            data.load();
            Path file = data.cacheDir.resolve("metadata/optifine-game-versions.json");
            Json.write(file, Json.map("fetchedAt", System.currentTimeMillis(),
                    "data", Json.map("1.21.10", "preview_OptiFine_1.21.10_HD_U_J7_pre11.jar")));
            java.util.concurrent.atomic.AtomicInteger calls = new java.util.concurrent.atomic.AtomicInteger();
            var fresh = LoaderMetadataCache.optifine(data, () -> {
                calls.incrementAndGet();
                return Map.of("1.21.10", "fresh.jar");
            }, ignored -> {});
            require("preview_OptiFine_1.21.10_HD_U_J7_pre11.jar".equals(fresh.get().get("1.21.10")),
                    "fresh OptiFine metadata is served from disk cache");
            require(calls.get() == 0, "fresh loader cache avoids network lookup");

            java.util.concurrent.CountDownLatch refreshed = new java.util.concurrent.CountDownLatch(1);
            Json.write(file, Json.map("fetchedAt", System.currentTimeMillis() - java.time.Duration.ofHours(8).toMillis(),
                    "data", Json.map("1.21.10", "stale.jar")));
            var stale = LoaderMetadataCache.optifine(data, () -> {
                calls.incrementAndGet();
                refreshed.countDown();
                return Map.of("1.21.10", "fresh.jar");
            }, ignored -> {});
            require("stale.jar".equals(stale.get().get("1.21.10")),
                    "stale loader metadata is returned immediately while refreshing");
            require(refreshed.await(3, java.util.concurrent.TimeUnit.SECONDS),
                    "stale loader metadata refresh runs asynchronously");
            long deadline = System.currentTimeMillis() + 3000;
            Map<String, Object> saved;
            do {
                saved = Json.object(Json.read(file, Json.map()));
                if ("fresh.jar".equals(Json.object(saved.get("data")).get("1.21.10"))) break;
                Thread.sleep(25);
            } while (System.currentTimeMillis() < deadline);
            require("fresh.jar".equals(Json.object(saved.get("data")).get("1.21.10")),
                    "refreshed loader metadata is persisted");
        } finally {
            try (var walk = Files.walk(temp)) {
                walk.sorted(java.util.Comparator.reverseOrder()).forEach(path -> {
                    try { Files.deleteIfExists(path); } catch (Exception ignored) { }
                });
            }
        }
    }


    private static void testLoaderMetadataRequestDeduplication() throws Exception {
        Path temp = Files.createTempDirectory("4dan-loader-dedupe-test-");
        try {
            LauncherData data = new LauncherData(temp.resolve("store"));
            data.load();
            java.util.concurrent.atomic.AtomicInteger calls = new java.util.concurrent.atomic.AtomicInteger();
            java.util.concurrent.CountDownLatch started = new java.util.concurrent.CountDownLatch(1);
            java.util.concurrent.CountDownLatch release = new java.util.concurrent.CountDownLatch(1);
            java.util.concurrent.Callable<Map<String, String>> fetch = () -> {
                calls.incrementAndGet();
                started.countDown();
                if (!release.await(3, java.util.concurrent.TimeUnit.SECONDS))
                    throw new java.io.IOException("test fetch release timed out");
                return Map.of("1.21.4", "47.3.0");
            };
            var first = LoaderMetadataCache.forge(data, fetch, ignored -> {});
            require(started.await(2, java.util.concurrent.TimeUnit.SECONDS), "first loader metadata request starts");
            var second = LoaderMetadataCache.forge(data, fetch, ignored -> {});
            release.countDown();
            require("47.3.0".equals(first.get().get("1.21.4")), "first caller receives fetched loader metadata");
            require("47.3.0".equals(second.get().get("1.21.4")), "concurrent caller shares in-flight loader metadata request");
            require(calls.get() == 1, "concurrent requests are coalesced into a single network fetch");
        } finally {
            try (var walk = Files.walk(temp)) {
                walk.sorted(java.util.Comparator.reverseOrder()).forEach(path -> {
                    try { Files.deleteIfExists(path); } catch (Exception ignored) { }
                });
            }
        }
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
