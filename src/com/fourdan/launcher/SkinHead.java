package com.fourdan.launcher;

import javax.imageio.ImageIO;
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

/** The face of an Ely.by skin, used as the profile picture. */
final class SkinHead {
    static final String SKINS = "https://skinsystem.ely.by/skins/";
    private static final int SIZE = 112;            // 8 skin pixels x 14
    private static final int LIMIT = 1024 * 1024;

    private SkinHead() {}

    private static Path cached(Path cacheDir, String name) {
        return cacheDir.resolve("head-" + name.toLowerCase(java.util.Locale.ROOT).replaceAll("[^a-z0-9_]", "_") + ".png");
    }

    /** The head saved last time, or null. */
    static BufferedImage saved(Path cacheDir, String name) {
        try {
            Path file = cached(cacheDir, name);
            return Files.isRegularFile(file) ? ImageIO.read(file.toFile()) : null;
        } catch (IOException ex) {
            return null;
        }
    }

    /** Downloads the skin. Returns null if the player has none. Call off the event thread. */
    static BufferedImage download(Path cacheDir, String name) throws IOException {
        URI uri = URI.create(SKINS + URLEncoder.encode(name, StandardCharsets.UTF_8) + ".png");
        for (int hop = 0; hop < 5; hop++) {
            HttpURLConnection connection = (HttpURLConnection) uri.toURL().openConnection();
            connection.setConnectTimeout(8000);
            connection.setReadTimeout(8000);
            connection.setInstanceFollowRedirects(false);
            connection.setRequestProperty("User-Agent", "4DanLauncher");
            int status = connection.getResponseCode();
            if (status >= 300 && status < 400 && connection.getHeaderField("Location") != null) {
                uri = uri.resolve(connection.getHeaderField("Location"));
                if ("http".equals(uri.getScheme())) uri = URI.create("https" + uri.toString().substring(4));
                continue;
            }
            if (status == 404 || status == 204) {
                Files.deleteIfExists(cached(cacheDir, name));
                return null;
            }
            if (status != 200) throw new IOException("HTTP " + status);
            byte[] bytes;
            try (InputStream in = connection.getInputStream()) { bytes = in.readNBytes(LIMIT); }
            BufferedImage head = crop(ImageIO.read(new ByteArrayInputStream(bytes)));
            if (head != null) {
                Files.createDirectories(cacheDir);
                ImageIO.write(head, "png", cached(cacheDir, name).toFile());
            }
            return head;
        }
        throw new IOException("Too many redirects");
    }

    /** Cuts the face and the hat layer out of a 64x32 or 64x64 skin (or a multiple of it). */
    static BufferedImage crop(BufferedImage skin) {
        if (skin == null || skin.getWidth() < 64 || skin.getWidth() % 64 != 0
                || skin.getHeight() < skin.getWidth() / 2) return null;
        int unit = skin.getWidth() / 64;
        BufferedImage head = new BufferedImage(SIZE, SIZE, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = head.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.fillRoundRect(0, 0, SIZE, SIZE, 26, 26);  // the rounded mask
        g.setComposite(AlphaComposite.SrcIn);
        g.drawImage(face(skin, unit), 0, 0, SIZE, SIZE, null);
        g.dispose();
        return head;
    }

    private static BufferedImage face(BufferedImage skin, int unit) {
        int side = 8 * unit;
        BufferedImage face = new BufferedImage(side, side, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = face.createGraphics();
        g.drawImage(skin.getSubimage(8 * unit, 8 * unit, side, side), 0, 0, null);
        BufferedImage hat = skin.getSubimage(40 * unit, 8 * unit, side, side);
        // Old 64x32 skins often fill the unused hat area with a solid colour; the game ignores it.
        if (skin.getHeight() * 2 != skin.getWidth() || hasTransparency(hat)) g.drawImage(hat, 0, 0, null);
        g.dispose();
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
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
        g.drawImage(head, x, y, size, size, null);
        g.dispose();
    }
}
