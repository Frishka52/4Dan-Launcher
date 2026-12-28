package com.fourdan.launcher;

import java.awt.Color;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.GraphicsEnvironment;
import java.awt.RenderingHints;
import java.io.InputStream;
import java.util.Arrays;
import java.util.List;

final class Theme {
    static final String DEFAULT_ACCENT = "#8B72D8";

    private static boolean light;
    private static Color accent = new Color(0x8B72D8);

    private static final Font MEDIUM = load("Montserrat-Medium", Font.PLAIN);
    private static final Font SEMIBOLD = load("Montserrat-SemiBold", Font.BOLD);
    private static final Font BOLD = load("Montserrat-Bold", Font.BOLD);
    private static final Font HEAVY = load("Montserrat-ExtraBold", Font.BOLD);

    private Theme() {}

    static void apply(String theme, String accentHex) {
        light = "light".equalsIgnoreCase(theme);
        try { accent = Color.decode(accentHex); }
        catch (RuntimeException ex) { accent = Color.decode(DEFAULT_ACCENT); }
    }

    static boolean light() { return light; }
    static Color accent() { return accent; }
    static Color window() { return light ? new Color(0xEEEEF3) : new Color(0x15161B); }
    static Color sidebar() { return light ? new Color(255, 255, 255, 225) : new Color(23, 24, 30, 232); }
    static Color surface() { return light ? new Color(255, 255, 255, 222) : new Color(30, 32, 40, 214); }
    static Color solid() { return light ? new Color(0xFFFFFF) : new Color(0x202229); }
    static Color raised() { return light ? new Color(0xE6E7EE) : new Color(0x2B2D37); }
    static Color text() { return light ? new Color(0x1D1E27) : new Color(0xF4F4F8); }
    static Color muted() { return light ? new Color(0x5C6272) : new Color(0x969AA8); }
    static Color faint() { return light ? new Color(0x8A90A0) : new Color(0x6B6F7D); }
    static Color line() { return light ? new Color(0, 0, 0, 26) : new Color(255, 255, 255, 20); }
    static Color danger() { return light ? new Color(0xC0394B) : new Color(0xF08B96); }

    static Color alpha(Color c, int a) { return new Color(c.getRed(), c.getGreen(), c.getBlue(), a); }

    static Color mix(Color a, Color b, double t) {
        return new Color((int) (a.getRed() + (b.getRed() - a.getRed()) * t),
                (int) (a.getGreen() + (b.getGreen() - a.getGreen()) * t),
                (int) (a.getBlue() + (b.getBlue() - a.getBlue()) * t),
                (int) (a.getAlpha() + (b.getAlpha() - a.getAlpha()) * t));
    }

    static Font medium(float size) { return MEDIUM.deriveFont(size); }
    static Font semibold(float size) { return SEMIBOLD.deriveFont(size); }
    static Font bold(float size) { return BOLD.deriveFont(size); }
    static Font heavy(float size) { return HEAVY.deriveFont(size); }

    static Font fit(String text, Font font) {
        if (text == null || font.canDisplayUpTo(text) == -1) return font;
        return new Font(Font.SANS_SERIF, font.getStyle(), font.getSize());
    }

    static void smooth(Graphics2D g) {
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
    }

    private static Font load(String name, int fallbackStyle) {
        try (InputStream in = Theme.class.getResourceAsStream("/fonts/" + name + ".ttf")) {
            if (in != null) return Font.createFont(Font.TRUETYPE_FONT, in);
        } catch (Exception ex) {
            System.err.println("Could not load bundled font " + name + ": " + ex.getMessage());
        }
        List<String> installed = Arrays.asList(GraphicsEnvironment.getLocalGraphicsEnvironment().getAvailableFontFamilyNames());
        String family = installed.contains("Segoe UI") ? "Segoe UI" : Font.SANS_SERIF;
        return new Font(family, fallbackStyle, 12);
    }
}
