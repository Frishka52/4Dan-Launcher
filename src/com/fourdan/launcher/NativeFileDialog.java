package com.fourdan.launcher;

import java.awt.FileDialog;
import java.awt.Frame;
import java.io.File;
import java.io.FilenameFilter;
import java.nio.file.Path;
import java.util.Locale;

/** Uses the operating system's native file picker instead of Swing's legacy file chooser. */
final class NativeFileDialog {
    private NativeFileDialog() { }

    static String chooseImage(Frame owner, String title, String currentPath) {
        return choose(owner, title, currentPath, (directory, name) -> isImageName(name));
    }

    static String chooseJavaExecutable(Frame owner, String title, String currentPath) {
        boolean windows = isWindows();
        return choose(owner, title, currentPath, (directory, name) -> isJavaExecutableName(name, windows));
    }

    static boolean isImageName(String name) {
        if (name == null) return false;
        String lower = name.toLowerCase(Locale.ROOT);
        return lower.endsWith(".png") || lower.endsWith(".jpg") || lower.endsWith(".jpeg");
    }

    static boolean isJavaExecutableName(String name, boolean windows) {
        if (name == null) return false;
        String lower = name.toLowerCase(Locale.ROOT);
        return windows ? lower.equals("java.exe") || lower.equals("javaw.exe")
                : lower.equals("java") || lower.equals("javaw");
    }

    private static String choose(Frame owner, String title, String currentPath, FilenameFilter filter) {
        FileDialog dialog = new FileDialog(owner, title, FileDialog.LOAD);
        dialog.setFilenameFilter((directory, name) -> {
            File candidate = new File(directory, name);
            return candidate.isDirectory() || filter.accept(directory, name);
        });
        setInitialLocation(dialog, currentPath);
        dialog.setLocationRelativeTo(owner);
        try {
            dialog.setVisible(true);
            String file = dialog.getFile();
            String directory = dialog.getDirectory();
            if (file == null || directory == null || file.isBlank()) return null;
            try {
                return Path.of(directory, file).toAbsolutePath().normalize().toString();
            } catch (RuntimeException ex) {
                return null;
            }
        } finally {
            dialog.dispose();
        }
    }

    private static void setInitialLocation(FileDialog dialog, String currentPath) {
        if (currentPath == null || currentPath.isBlank()) return;
        try {
            Path path = Path.of(currentPath).toAbsolutePath().normalize();
            if (path.toFile().isDirectory()) {
                dialog.setDirectory(path.toString());
            } else {
                Path parent = path.getParent();
                if (parent != null) dialog.setDirectory(parent.toString());
                Path file = path.getFileName();
                if (file != null) dialog.setFile(file.toString());
            }
        } catch (RuntimeException ignored) {
            // A stale or malformed saved path should not prevent opening the native picker.
        }
    }

    private static boolean isWindows() {
        return System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("win");
    }
}
