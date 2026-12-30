package com.fourdan.launcher;

import javax.swing.SwingUtilities;
import javax.swing.UIManager;

public final class Main {
    private Main() {}
    public static void main(String[] args) {
        int zoom = LauncherData.savedZoom();
        if (zoom != Zoom.applied() && Zoom.supported() && !java.awt.GraphicsEnvironment.isHeadless()
                && Zoom.fit(zoom) != Zoom.applied() && Zoom.relaunch(zoom)) return;
        System.setProperty("awt.useSystemAAFontSettings", "on");
        System.setProperty("swing.aatext", "true");
        System.setProperty("sun.awt.noerasebackground", "true");
        try { UIManager.setLookAndFeel(UIManager.getSystemLookAndFeelClassName()); }
        catch (Exception ignored) { }
        SwingUtilities.invokeLater(() -> new LauncherFrame().showLauncher());
    }
}
