package dev.yg.skyboxblock.client.surface;

import dev.yg.skyboxblock.client.surface.SurfaceGridSettings.Mode;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;

/** Standalone regression using a temporary directory and a fresh settings instance for each reload. */
public final class SurfaceGridSettingsRegression {
    private SurfaceGridSettingsRegression() {}

    public static void main(String[] args) throws IOException {
        Path directory = Files.createTempDirectory("surface-grid-settings-regression-");
        try {
            checkRoundTrip(directory.resolve("config/skyboxblock-surface-grid.properties"));
            checkReadFallback(directory.resolve("fallback.properties"));
            checkFailedSave(directory.resolve("blocked.properties"));
            SurfacePlacementRegression.run(directory.resolve("editor.properties"));
            System.out.println("Surface grid settings regression passed");
        } finally {
            try (var paths = Files.walk(directory)) {
                for (Path path : paths.sorted(Comparator.reverseOrder()).toList()) {
                    Files.delete(path);
                }
            }
        }
    }

    private static void checkRoundTrip(Path file) throws IOException {
        var settings = new SurfaceGridSettings(file);
        require(settings.currentMode() == Mode.EDITING, "Missing config defaults to EDITING");
        require(Files.notExists(file), "Reading the default does not create a file");
        for (Mode mode : Mode.values()) {
            settings.save(mode);
            require(settings.currentMode() == mode, "Save publishes " + mode);
            require(Files.readString(file).equals("mode=" + mode.name() + "\n"), "Stable config encoding for " + mode);
            require(new SurfaceGridSettings(file).currentMode() == mode, "Reload restores " + mode);
        }
    }

    private static void checkReadFallback(Path file) throws IOException {
        Files.writeString(file, "mode = aImInG  \n");
        require(new SurfaceGridSettings(file).currentMode() == Mode.AIMING, "Manual edits accept whitespace and mixed case");
        for (String content : new String[]{"", "mode=", "mode=UNKNOWN\n", "mode=\\uZZZZ\n"}) {
            Files.writeString(file, content);
            require(new SurfaceGridSettings(file).currentMode() == Mode.EDITING, "Invalid or absent mode defaults to EDITING");
            require(Files.readString(file).equals(content), "Reading an invalid config preserves the file");
        }
    }

    private static void checkFailedSave(Path file) throws IOException {
        Files.writeString(file, "mode=OFF\n");
        var settings = new SurfaceGridSettings(file);
        Files.delete(file);
        Path blocker = Files.createDirectory(file).resolve("blocker");
        Files.writeString(blocker, "preserved");
        try {
            settings.save(Mode.HOLDING);
            throw new AssertionError("Expected the replacement to fail");
        } catch (IOException expected) {
            require(settings.currentMode() == Mode.OFF, "A failed save preserves the active mode");
            require(Files.readString(blocker).equals("preserved"), "A failed save preserves the existing target");
            try (var files = Files.list(file.getParent())) {
                require(files.noneMatch(path -> path.getFileName().toString().endsWith(".tmp")),
                        "A failed save cleans up its temporary file");
            }
        }
        Files.delete(blocker);
        Files.delete(file);
        settings.save(Mode.HOLDING);
        require(new SurfaceGridSettings(file).currentMode() == Mode.HOLDING, "Save can be retried after a failure");
    }

    private static void require(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
