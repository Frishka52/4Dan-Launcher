package com.fourdan.launcher;

import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.stream.ImageInputStream;
import java.awt.AlphaComposite;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Base64;
import java.util.Iterator;
import java.util.Locale;
import java.util.Map;

final class SkinHead {
    static final String SKINS = "https://skinsystem.ely.by/skins/";
    private static final String TEXTURES = "https://skinsystem.ely.by/textures/";
    private static final String PROFILE = "https://skinsystem.ely.by/profile/";
    private static final int SIZE = 112;
    private static final int LIMIT = 1024 * 1024;

    private SkinHead() {}

    private static Path cached(Path cacheDir, String name) {
        return cacheDir.resolve("head-" + name.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9_]", "_") + ".png");
    }

    static BufferedImage saved(Path cacheDir, String name) {
        Path file = cached(cacheDir, name);
        try {
            if (!Files.isRegularFile(file)) return null;
            BufferedImage image = ImageIO.read(file.toFile());
            if (image != null && image.getWidth() == SIZE && image.getHeight() == SIZE) return image;
            Files.deleteIfExists(file);
        } catch (IOException ignored) { }
        return null;
    }

    /**
     * Loads a skin using the documented Ely.by skin URL first and the texture metadata
     * endpoint as a fallback. A 204/404 response is not treated as a reason to erase a
     * previously cached avatar; the caller can keep showing the last known image.
     */
    static BufferedImage download(Path cacheDir, String name) throws IOException {
        if (name == null || !name.matches("[A-Za-z0-9_]{1,16}"))
            throw new IOException("Ely.by returned an invalid Minecraft username for the skin lookup.");

        IOException failure = null;
        BufferedImage head = null;
        try {
            byte[] skin = readUrl(URI.create(SKINS + URLEncoder.encode(name, StandardCharsets.UTF_8) + ".png"), "image/png");
            if (skin != null) head = crop(decodeSkin(skin));
        } catch (IOException ex) {
            failure = ex;
        }

        // The image endpoint can return 404/204 while the profile texture is already
        // available. Try both documented metadata forms before treating it as missing.
        if (head == null) {
            try {
                String metadata = readText(URI.create(TEXTURES + URLEncoder.encode(name, StandardCharsets.UTF_8)));
                String textureUrl = textureUrl(metadata);
                if (!textureUrl.isBlank()) {
                    byte[] skin = readUrl(secureTextureUri(textureUrl), "image/png,image/*;q=0.9,*/*;q=0.1");
                    if (skin != null) head = crop(decodeSkin(skin));
                }
            } catch (IOException ex) {
                if (failure == null) failure = ex;
                else failure.addSuppressed(ex);
            }
        }
        if (head == null) {
            try {
                String profile = readText(URI.create(PROFILE + URLEncoder.encode(name, StandardCharsets.UTF_8)));
                String textureUrl = profileTextureUrl(profile);
                if (!textureUrl.isBlank()) {
                    byte[] skin = readUrl(secureTextureUri(textureUrl), "image/png,image/*;q=0.9,*/*;q=0.1");
                    if (skin != null) head = crop(decodeSkin(skin));
                }
            } catch (IOException ex) {
                if (failure == null) failure = ex;
                else failure.addSuppressed(ex);
            }
        }
        if (head != null) saveCached(cacheDir, name, head);
        else if (failure != null) throw failure;
        return head;
    }

    static String textureUrl(String json) throws IOException {
        try {
            Map<String, Object> root = Json.object(Json.parse(json));
            return Json.string(Json.object(root.get("SKIN")).get("url"), "");
        } catch (RuntimeException ex) {
            throw new IOException("Ely.by returned invalid skin texture metadata.", ex);
        }
    }

    /** Reads the base64-encoded textures property from Ely.by's documented /profile endpoint. */
    static String profileTextureUrl(String json) throws IOException {
        try {
            Map<String, Object> profile = Json.object(Json.parse(json));
            for (Object value : Json.array(profile.get("properties"))) {
                Map<String, Object> property = Json.object(value);
                if (!"textures".equalsIgnoreCase(Json.string(property.get("name"), ""))) continue;
                String encoded = Json.string(property.get("value"), "");
                if (encoded.isBlank()) continue;
                byte[] decoded = Base64.getDecoder().decode(encoded);
                Map<String, Object> payload = Json.object(Json.parse(new String(decoded, StandardCharsets.UTF_8)));
                Map<String, Object> textures = Json.object(payload.get("textures"));
                return Json.string(Json.object(textures.get("SKIN")).get("url"), "");
            }
            return "";
        } catch (RuntimeException ex) {
            throw new IOException("Ely.by returned invalid profile texture metadata.", ex);
        }
    }

    static URI secureTextureUri(String raw) throws IOException {
        try {
            URI uri = URI.create(raw.trim());
            String host = uri.getHost();
            if (host == null || !trustedHost(host) || uri.getUserInfo() != null)
                throw new IOException("Ely.by returned an untrusted skin texture URL.");
            if ("http".equalsIgnoreCase(uri.getScheme()))
                uri = new URI("https", uri.getUserInfo(), host, uri.getPort(), uri.getPath(), uri.getQuery(), uri.getFragment());
            if (!"https".equalsIgnoreCase(uri.getScheme()))
                throw new IOException("Ely.by returned a non-HTTPS skin texture URL.");
            return uri;
        } catch (IllegalArgumentException | java.net.URISyntaxException ex) {
            throw new IOException("Ely.by returned an invalid skin texture URL.", ex);
        }
    }

    private static boolean trustedHost(String host) {
        String value = host.toLowerCase(Locale.ROOT);
        return value.equals("ely.by") || value.endsWith(".ely.by") || value.equals("textures.minecraft.net");
    }

    private static byte[] readUrl(URI requested, String accept) throws IOException {
        URI uri = secureTextureUri(requested.toString());
        for (int hop = 0; hop < 6; hop++) {
            if (!trustedHost(uri.getHost())) throw new IOException("Skin service redirected to an untrusted host.");
            HttpURLConnection connection = (HttpURLConnection) uri.toURL().openConnection();
            try {
                connection.setConnectTimeout(8000);
                connection.setReadTimeout(12000);
                connection.setInstanceFollowRedirects(false);
                connection.setRequestProperty("User-Agent", "4DanLauncher/1.5");
                connection.setRequestProperty("Accept", accept);
                int status = connection.getResponseCode();
                if (status >= 300 && status < 400 && connection.getHeaderField("Location") != null) {
                    uri = secureTextureUri(uri.resolve(connection.getHeaderField("Location")).toString());
                    continue;
                }
                if (status == 404 || status == 204) return null;
                if (status != 200) throw new IOException("Skin service returned HTTP " + status);
                long contentLength = connection.getContentLengthLong();
                if (contentLength > LIMIT) throw new IOException("Skin image is larger than the allowed 1 MB.");
                try (InputStream in = connection.getInputStream()) {
                    byte[] bytes = in.readNBytes(LIMIT + 1);
                    if (bytes.length > LIMIT) throw new IOException("Skin response is larger than the allowed 1 MB.");
                    return bytes;
                }
            } finally {
                connection.disconnect();
            }
        }
        throw new IOException("Too many Ely.by skin redirects.");
    }

    private static String readText(URI requested) throws IOException {
        byte[] bytes = readUrl(requested, "application/json,*/*;q=0.8");
        if (bytes == null) return "{}";
        return new String(bytes, StandardCharsets.UTF_8);
    }

    private static void saveCached(Path cacheDir, String name, BufferedImage head) throws IOException {
        Files.createDirectories(cacheDir);
        Path target = cached(cacheDir, name);
        Path part = target.resolveSibling(target.getFileName() + ".part");
        try {
            ImageIO.write(head, "png", part.toFile());
            try { Files.move(part, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE); }
            catch (java.nio.file.AtomicMoveNotSupportedException ex) {
                Files.move(part, target, StandardCopyOption.REPLACE_EXISTING);
            }
        } finally {
            Files.deleteIfExists(part);
        }
    }

    private static BufferedImage decodeSkin(byte[] bytes) throws IOException {
        try (ImageInputStream input = ImageIO.createImageInputStream(new ByteArrayInputStream(bytes))) {
            if (input == null) return null;
            Iterator<ImageReader> readers = ImageIO.getImageReaders(input);
            if (!readers.hasNext()) return null;
            ImageReader reader = readers.next();
            try {
                reader.setInput(input, true, true);
                int width = reader.getWidth(0), height = reader.getHeight(0);
                if (width < 64 || width > 2048 || height < 32 || height > 2048) return null;
                return reader.read(0);
            } finally {
                reader.dispose();
            }
        }
    }

    static BufferedImage crop(BufferedImage skin) {
        if (skin == null || skin.getWidth() < 64 || skin.getWidth() % 64 != 0
                || skin.getHeight() < skin.getWidth() / 2 || skin.getHeight() % (skin.getWidth() / 64) != 0) return null;
        int unit = skin.getWidth() / 64;
        BufferedImage head = new BufferedImage(SIZE, SIZE, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = head.createGraphics();
        try {
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g.fillRoundRect(0, 0, SIZE, SIZE, 26, 26);
            g.setComposite(AlphaComposite.SrcIn);
            g.drawImage(face(skin, unit), 0, 0, SIZE, SIZE, null);
        } finally {
            g.dispose();
        }
        return head;
    }

    private static BufferedImage face(BufferedImage skin, int unit) {
        int side = 8 * unit;
        BufferedImage face = new BufferedImage(side, side, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = face.createGraphics();
        try {
            g.drawImage(skin.getSubimage(8 * unit, 8 * unit, side, side), 0, 0, null);
            BufferedImage hat = skin.getSubimage(40 * unit, 8 * unit, side, side);
            // Old 64x32 skins often fill the unused hat area with a solid colour; the game ignores it.
            if (skin.getHeight() * 2 != skin.getWidth() || hasTransparency(hat)) g.drawImage(hat, 0, 0, null);
        } finally {
            g.dispose();
        }
        return face;
    }

    private static boolean hasTransparency(BufferedImage image) {
        for (int y = 0; y < image.getHeight(); y++) {
            for (int x = 0; x < image.getWidth(); x++) {
                if ((image.getRGB(x, y) >>> 24) < 128) return true;
            }
        }
        return false;
    }

    static void paint(Graphics2D source, BufferedImage head, int x, int y, int size) {
        Graphics2D g = (Graphics2D) source.create();
        try {
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
            g.drawImage(head, x, y, size, size, null);
        } finally {
            g.dispose();
        }
    }
}
