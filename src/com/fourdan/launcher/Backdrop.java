package com.fourdan.launcher;

import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.stream.ImageInputStream;
import javax.swing.JPanel;
import java.awt.Color;
import java.awt.GradientPaint;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.util.Iterator;
import java.nio.file.Path;

final class Backdrop extends JPanel {
    private BufferedImage picture;
    private BufferedImage cache;
    private final Anim dim = new Anim(Anim.PAGE, 0, v -> repaint());

    Backdrop(String wallpaperPath) {
        setOpaque(true);
        if (wallpaperPath != null && !wallpaperPath.isBlank()) {
            try { picture = loadWallpaper(Path.of(wallpaperPath)); }
            catch (Exception ignored) { picture = null; }
        }
        if (picture == null) picture = Art.blur(Art.scene(4, 420, 270), 5);
    }
    

    private static BufferedImage loadWallpaper(Path path) throws IOException {
        if (!java.nio.file.Files.isRegularFile(path) || java.nio.file.Files.size(path) > 64L * 1024 * 1024) return null;
        try (ImageInputStream input = ImageIO.createImageInputStream(path.toFile())) {
            if (input == null) return null;
            Iterator<ImageReader> readers = ImageIO.getImageReaders(input);
            if (!readers.hasNext()) return null;
            ImageReader reader = readers.next();
            try {
                reader.setInput(input, true, true);
                int width = reader.getWidth(0), height = reader.getHeight(0);
                if (width <= 0 || height <= 0 || width > 100_000 || height > 100_000) return null;
                long pixels = (long) width * height;
                int sample = Math.max(1, (int) Math.ceil(Math.max(
                        Math.max(width / 4096.0, height / 4096.0), Math.sqrt(pixels / 16_000_000.0))));
                var parameters = reader.getDefaultReadParam();
                parameters.setSourceSubsampling(sample, sample, 0, 0);
                return reader.read(0, parameters);
            } finally {
                reader.dispose();
            }
        }
    }

    void setFocused(boolean value) {
        dim.to(value ? 0 : 1);
    }

    @Override protected void paintComponent(Graphics graphics) {
        int w = getWidth(), h = getHeight();
        if (w <= 0 || h <= 0) return;
        if (cache == null || cache.getWidth() != w || cache.getHeight() != h) cache = render(w, h);
        graphics.drawImage(cache, 0, 0, null);
        int extra = (int) Math.round(141 * dim.get()); // 141 takes the veil from 168 to 216
        if (extra > 0) {
            graphics.setColor(Theme.alpha(Theme.light() ? new Color(242, 242, 247) : new Color(17, 18, 22), extra));
            graphics.fillRect(0, 0, w, h);
        }
    }

    private BufferedImage render(int w, int h) {
        BufferedImage image = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = image.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
        double scale = Math.max((double) w / picture.getWidth(), (double) h / picture.getHeight());
        int sw = (int) Math.ceil(picture.getWidth() * scale), sh = (int) Math.ceil(picture.getHeight() * scale);
        g.drawImage(picture, (w - sw) / 2, (h - sh) / 2, sw, sh, null);
        Color veil = Theme.light() ? new Color(242, 242, 247) : new Color(17, 18, 22);
        int base = Theme.light() ? 188 : 168;
        g.setColor(Theme.alpha(veil, base));
        g.fillRect(0, 0, w, h);
        g.setPaint(new GradientPaint(0, 0, Theme.alpha(veil, 150), w * 0.75f, 0, Theme.alpha(veil, 0)));
        g.fillRect(0, 0, w, h);
        g.setPaint(new GradientPaint(0, h * 0.55f, Theme.alpha(veil, 0), 0, h, Theme.alpha(veil, 140)));
        g.fillRect(0, 0, w, h);
        g.dispose();
        return image;
    }
}
