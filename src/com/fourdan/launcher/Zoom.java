package com.fourdan.launcher;

import java.awt.GraphicsEnvironment;
import java.awt.Rectangle;
import java.lang.management.ManagementFactory;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.TimeUnit;

/**
 * Interface zoom. Java only reads its UI scale at start-up, so a zoomed launcher is a
 * second Java process started with -Dsun.java2d.uiScale.
 */
final class Zoom {
    static final int[] CHOICES = {75, 90, 100, 110, 125, 150};
    private static final String APPLIED = "fourdan.zoom";
    private static final String BASE = "fourdan.baseScale";

    private Zoom() {}

    static boolean supported() {
        // Only Windows honours fractional values: macOS ignores the property, and Linux rounds it down.
        return System.getProperty("os.name", "").toLowerCase(Locale.ROOT).startsWith("windows");
    }

    /** The zoom this process is running at. */
    static int applied() { return Integer.getInteger(APPLIED, 100); }

    private static double screenScale() {
        return GraphicsEnvironment.getLocalGraphicsEnvironment().getDefaultScreenDevice()
                .getDefaultConfiguration().getDefaultTransform().getScaleX();
    }

    /** The operating system's own scale, without our zoom. */
    private static double baseScale() {
        String saved = System.getProperty(BASE);
        if (saved != null) {
            try { return Double.parseDouble(saved); }
            catch (NumberFormatException ignored) { }
        }
        return screenScale();
    }

    /** The largest zoom at which the smallest launcher window (980 x 640) still fits the screen. */
    static int largest() {
        Rectangle usable = GraphicsEnvironment.getLocalGraphicsEnvironment().getMaximumWindowBounds();
        double now = screenScale(), base = baseScale();
        double fit = Math.min(usable.width * now / (980 * base), usable.height * now / (640 * base));
        return Math.max(100, (int) Math.floor(fit * 100));
    }

    static int fit(int zoom) {
        return Math.max(CHOICES[0], Math.min(zoom, largest()));
    }

    static List<Integer> choices(int current) {
        List<Integer> list = new ArrayList<>();
        int largest = largest();
        for (int choice : CHOICES) if (choice <= largest || choice == current) list.add(choice);
        if (!list.contains(current)) list.add(current);
        list.sort(null);
        return list;
    }

    /** Starts the launcher again at the given zoom. Returns false if that was not possible. */
    static boolean relaunch(int zoom) {
        try {
            double base = baseScale();
            int target = fit(zoom);
            List<String> command = new ArrayList<>();
            command.add(Path.of(System.getProperty("java.home"), "bin", supported() ? "javaw.exe" : "java").toString());
            for (String argument : ManagementFactory.getRuntimeMXBean().getInputArguments()) {
                if (argument.startsWith("-Dsun.java2d.uiScale") || argument.startsWith("-Dfourdan.")
                        || argument.startsWith("-agentlib:jdwp")) continue;
                command.add(argument);
            }
            command.add("-Dsun.java2d.uiScale=" + base * target / 100.0);
            command.add("-D" + APPLIED + "=" + target);
            command.add("-D" + BASE + "=" + base);
            command.add("-cp");
            command.add(System.getProperty("java.class.path"));
            command.add(Main.class.getName());
            Process child = new ProcessBuilder(command).inheritIO().start();
            // A child that dies straight away means this did not work, so stay open instead.
            return !child.waitFor(700, TimeUnit.MILLISECONDS) || child.exitValue() == 0;
        } catch (Exception ex) {
            System.err.println("Could not apply the zoom: " + ex.getMessage());
            return false;
        }
    }
}
