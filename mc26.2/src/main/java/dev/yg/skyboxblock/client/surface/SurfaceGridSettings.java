package dev.yg.skyboxblock.client.surface;

import net.fabricmc.loader.api.FabricLoader;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Locale;
import java.util.Objects;
import java.util.Properties;

/** Client-local editor preferences shared by all worlds in this game instance. */
public final class SurfaceGridSettings {
    public enum Mode { OFF, EDITING, AIMING, HOLDING }

    private static final Logger LOGGER = LoggerFactory.getLogger("skyboxblock");
    private static final Mode DEFAULT_MODE = Mode.EDITING;
    private static final String MODE_KEY = "mode";

    private final Path file;
    private volatile Mode currentMode;

    private static final class Local {
        private static final SurfaceGridSettings SETTINGS = new SurfaceGridSettings(
                FabricLoader.getInstance().getConfigDir().resolve("skyboxblock-surface-grid.properties"));
    }

    SurfaceGridSettings(Path file) {
        this.file = file.toAbsolutePath();
        currentMode = read();
    }

    public static Mode mode() {
        return Local.SETTINGS.currentMode();
    }

    static void saveMode(Mode mode) throws IOException {
        Local.SETTINGS.save(mode);
    }

    Mode currentMode() {
        return currentMode;
    }

    private Mode read() {
        try (var reader = Files.newBufferedReader(file)) {
            Properties properties = new Properties();
            properties.load(reader);
            String mode = properties.getProperty(MODE_KEY, DEFAULT_MODE.name());
            return Mode.valueOf(mode.strip().toUpperCase(Locale.ROOT));
        } catch (NoSuchFileException absent) {
            return DEFAULT_MODE;
        } catch (IOException | IllegalArgumentException | SecurityException exception) {
            LOGGER.warn("Could not read surface grid settings from {}; using {}", file, DEFAULT_MODE, exception);
            return DEFAULT_MODE;
        }
    }

    synchronized void save(Mode mode) throws IOException {
        Objects.requireNonNull(mode, "mode");
        Path directory = Files.createDirectories(file.getParent());
        Path temporary = Files.createTempFile(directory, "surface-grid-", ".tmp");
        try {
            Files.writeString(temporary, MODE_KEY + "=" + mode.name() + "\n");
            try {
                Files.move(temporary, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } catch (AtomicMoveNotSupportedException exception) {
                Files.move(temporary, file, StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (IOException | SecurityException exception) {
            try {
                Files.deleteIfExists(temporary);
            } catch (IOException | SecurityException cleanup) {
                exception.addSuppressed(cleanup);
            }
            throw exception;
        }
        currentMode = mode;
    }
}
