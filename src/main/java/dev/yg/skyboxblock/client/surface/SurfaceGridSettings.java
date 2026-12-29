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
    enum Preview { OUTLINE, FULL, TINT, POINTS }
    // A zero step disables that grid. -1 digits preserves the original double.
    record Options(Mode mode, double create, double corner, double drag, boolean x, boolean y, boolean z,
                   Preview preview, int auto, int display, boolean draggable) {
        Options {
            Objects.requireNonNull(mode); Objects.requireNonNull(preview);
            if (!validStep(create) || !validStep(corner) || !validStep(drag)
                    || auto < -1 || auto > 12 || display < -1 || display > 12) throw new IllegalArgumentException();
        }
        static boolean validStep(double step) { return step == 0 || step >= .0001 && step <= 8192; }
        Options withMode(Mode next) { return new Options(next,create,corner,drag,x,y,z,preview,auto,display,draggable); }
        String encode() {
            String header = "mode=" + mode + "\n";
            if (equals(DEFAULTS.withMode(mode))) return header;
            return header + "create="+create+"\ncorner="+corner+"\ndrag="+drag+"\nx="+x+"\ny="+y+"\nz="+z
                    +"\npreview="+preview+"\nauto="+auto+"\ndisplay="+display+"\ndraggable="+draggable+"\n";
        }
    }
    static final Options DEFAULTS = new Options(Mode.EDITING,1,.5,.5,true,true,true,Preview.OUTLINE,4,4,true);

    private static final Logger LOGGER = LoggerFactory.getLogger("skyboxblock");

    private final Path file;
    private volatile Options current;

    private static final class Local {
        private static final SurfaceGridSettings SETTINGS = new SurfaceGridSettings(
                FabricLoader.getInstance().getConfigDir().resolve("skyboxblock-surface-grid.properties"));
    }

    SurfaceGridSettings(Path file) {
        this.file = file.toAbsolutePath();
        current = read();
    }

    public static Mode mode() {
        return Local.SETTINGS.currentMode();
    }

    static Options options() { return Local.SETTINGS.current; }
    static void publish(Options options) throws IOException { Local.SETTINGS.save(options); }
    Options snapshot() { return current; }

    Mode currentMode() {
        return current.mode();
    }

    private static <T> T parse(Properties p,String key,T fallback,java.util.function.Function<String,T> convert) {
        String text=p.getProperty(key);
        if (text==null) return fallback;
        try { return convert.apply(text.strip().toUpperCase(Locale.ROOT)); }
        catch (IllegalArgumentException bad) { return fallback; }
    }
    private static double step(Properties p,String key,double fallback) {
        double n=parse(p,key,fallback,Double::valueOf);
        return Options.validStep(n)?n:fallback;
    }
    private static int digits(Properties p,String key,int fallback) {
        int n=parse(p,key,fallback,Integer::valueOf);
        return n>=-1 && n<=12?n:fallback;
    }
    private static boolean enabled(Properties p,String key) { return !"false".equalsIgnoreCase(p.getProperty(key,"").strip()); }
    private Options read() {
        try (var reader = Files.newBufferedReader(file)) {
            Properties properties = new Properties();
            properties.load(reader);
            return new Options(parse(properties,"mode",DEFAULTS.mode(),Mode::valueOf),
                    step(properties,"create",DEFAULTS.create()),step(properties,"corner",DEFAULTS.corner()),
                    step(properties,"drag",DEFAULTS.drag()),enabled(properties,"x"),enabled(properties,"y"),enabled(properties,"z"),
                    parse(properties,"preview",DEFAULTS.preview(),Preview::valueOf),digits(properties,"auto",DEFAULTS.auto()),
                    digits(properties,"display",DEFAULTS.display()),enabled(properties,"draggable"));
        } catch (NoSuchFileException absent) {
            return DEFAULTS;
        } catch (IOException | IllegalArgumentException | SecurityException exception) {
            LOGGER.warn("Could not read editor settings from {}; using defaults", file, exception);
            return DEFAULTS;
        }
    }

    synchronized void save(Mode mode) throws IOException {
        save(current.withMode(mode));
    }

    synchronized void save(Options options) throws IOException {
        Objects.requireNonNull(options);
        Path directory = Files.createDirectories(file.getParent());
        Path temporary = Files.createTempFile(directory, "surface-grid-", ".tmp");
        try {
            Files.writeString(temporary, options.encode());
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
        current = options;
    }
}
