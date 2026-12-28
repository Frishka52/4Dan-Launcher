package com.fourdan.launcher;

import java.awt.Color;
import java.awt.GradientPaint;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.awt.image.ConvolveOp;
import java.awt.image.Kernel;
import java.util.Arrays;
import java.util.Random;

final class Art {
    private Art() {}

    private static final int[][] SKIES = {
            {0x1B2340, 0x8A5A4A}, {0x14283A, 0x3F7A72}, {0x241C40, 0x7A4E86}, {0x102332, 0x4C6E8F}
    };

    static BufferedImage scene(long seed, int width, int height) {
        BufferedImage image = new BufferedImage(Math.max(1, width), Math.max(1, height), BufferedImage.TYPE_INT_RGB);
        Graphics2D g = image.createGraphics();
        Random random = new Random(seed);
        int[] sky = SKIES[(int) Math.floorMod(seed, (long) SKIES.length)];
        g.setPaint(new GradientPaint(0, 0, new Color(sky[0]), 0, height * 0.75f, new Color(sky[1])));
        g.fillRect(0, 0, width, height);
        int block = Math.max(4, width / 42);

        // square sun
        g.setColor(new Color(255, 214, 140, 170));
        g.fillRect((int) (width * 0.68), (int) (height * 0.14), block * 3, block * 3);

        hills(g, random, width, height, block, height * 0.50, new Color(0x2E3552), new Color(0x2E3552));
        hills(g, random, width, height, block, height * 0.64, new Color(0x2F5B45), new Color(0x27423A));
        for (int i = 0; i < 9; i++) {
            int x = random.nextInt(width / block + 1) * block;
            int y = (int) (height * 0.66 / block) * block + (random.nextInt(3) - 1) * block;
            tree(g, random, x, y, block);
        }
        hills(g, random, width, height, block, height * 0.80, new Color(0x3F7A45), new Color(0x4A3428));
        g.dispose();
        return image;
    }

    private static void hills(Graphics2D g, Random random, int width, int height, int block, double base, Color top, Color body) {
        int level = 0;
        for (int x = 0; x < width; x += block) {
            if (random.nextInt(3) == 0) level = Math.max(-4, Math.min(4, level + (random.nextBoolean() ? 1 : -1)));
            int y = ((int) base / block + level) * block;
            g.setColor(body);
            g.fillRect(x, y, block, height - y);
            g.setColor(top);
            g.fillRect(x, y, block, block);
            for (int yy = y + block; yy < height; yy += block) {
                if (random.nextInt(4) == 0) {
                    g.setColor(body.darker());
                    g.fillRect(x, yy, block, block);
                }
            }
        }
    }

    private static void tree(Graphics2D g, Random random, int x, int y, int block) {
        g.setColor(new Color(0x3B2A20));
        g.fillRect(x, y - block * 3, block, block * 4);
        for (int dx = -2; dx <= 2; dx++) {
            for (int dy = -6; dy <= -3; dy++) {
                if (Math.abs(dx) == 2 && (dy == -6 || random.nextBoolean())) continue;
                g.setColor(random.nextInt(3) == 0 ? new Color(0x2C5C38) : new Color(0x24492F));
                g.fillRect(x + dx * block, y + dy * block, block, block);
            }
        }
    }

    static BufferedImage blur(BufferedImage source, int size) {
        float[] weights = new float[size];
        Arrays.fill(weights, 1f / size);
        BufferedImage pass = new ConvolveOp(new Kernel(size, 1, weights), ConvolveOp.EDGE_NO_OP, null).filter(source, null);
        return new ConvolveOp(new Kernel(1, size, weights), ConvolveOp.EDGE_NO_OP, null).filter(pass, null);
    }
    
    static void avatar(Graphics2D source, String name, int x, int y, int size) {
        Graphics2D g = (Graphics2D) source.create();
        Theme.smooth(g);
        long hash = name == null ? 0 : name.toLowerCase(java.util.Locale.ROOT).hashCode();
        Random random = new Random(hash * 31 + 7);
        float hue = random.nextFloat();
        g.clip(new java.awt.geom.RoundRectangle2D.Double(x, y, size, size, size * 0.34, size * 0.34));

        // Фон аватара — акцентный цвет темы (затемнённый)
        Color bgColor = name == null ? Theme.raised() : Theme.accent();
        g.setColor(bgColor);
        g.fillRect(x, y, size, size);

        if (name == null) {
            Icons.draw(g, Icons.Type.USER, x + size * 0.22, y + size * 0.22, size * 0.56, Theme.muted());
        } else {
            // Пиксели — светлый вариант акцентного цвета (или Theme.surface())
            Color ink = Theme.surface(); // или можно сделать светлее: lighten(Theme.accent(), 0.3f)
            double cell = size / 8.0;
            for (int col = 0; col < 3; col++) {
                for (int row = 0; row < 6; row++) {
                    if (random.nextBoolean()) continue;
                    g.setColor(ink);
                    for (int c : new int[]{col, 5 - col}) {
                        int left = (int) Math.round(x + cell * (c + 1));
                        int top = (int) Math.round(y + cell * (row + 1));
                        g.fillRect(left, top, (int) Math.ceil(cell), (int) Math.ceil(cell));
                    }
                }
            }
        }
        g.dispose();
    }
}
