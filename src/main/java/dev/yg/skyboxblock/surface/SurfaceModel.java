package dev.yg.skyboxblock.surface;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import java.util.regex.Pattern;

/** Pure Java surface values and geometry entry points. */
public final class SurfaceModel {
    public static final String DEFAULT_STYLE = "skyboxblock:sky_block";
    private static final String DEFAULT_DIMENSION = "minecraft:overworld";
    static final int MAX_SURFACES = 512;
    static final int MAX_TRIANGLES = 262_144;
    static final int MAX_TEMPLATES = 128;
    static final int MAX_TEMPLATE_SURFACES = 1024;
    static final double MAX_COORD = 1_000_000_000;
    private static final double MAX_SIZE = 8192;
    private static final double MIN_SIZE = 0.0001;
    private static final Pattern RESOURCE = Pattern.compile("[a-z0-9_.-]+:[a-z0-9_./-]+");
    private static final Set<String> SHAPES = Set.of("plane", "cylinder", "sphere");
    private static final Set<String> SIDES = Set.of("front", "back", "both");
    private static final Set<String> KEYS = Set.of("id", "name", "dimension", "shape", "x", "y", "z",
            "yaw", "pitch", "roll", "width", "height", "radius", "arc", "latitudeMin", "latitudeMax",
            "segments", "rings", "frontStyle", "backStyle", "sides", "enabled", "locked", "group", "tags", "revision");

    private SurfaceModel() {}

    public static Spec create(Map<String, String> properties) {
        checkKeys(properties, KEYS);
        String id = UUID.randomUUID().toString();
        return build(id, properties, null);
    }

    public static Spec patch(Spec source, Map<String, String> properties) {
        checkKeys(properties, KEYS);
        if (properties.containsKey("id") && !source.id().equals(properties.get("id"))) {
            throw error("Surface id is immutable");
        }
        return build(source.id(), properties, source.properties());
    }

    static Spec restore(Map<String, String> properties) {
        checkKeys(properties, KEYS);
        if (!KEYS.equals(properties.keySet())) throw error("Incomplete surface record");
        return build(uuid(properties.get("id")), properties, null);
    }

    private static Spec build(String id, Map<String, String> changes, Map<String, String> base) {
        var p = new LinkedHashMap<String, String>();
        if (base != null) p.putAll(base);
        p.putAll(changes);
        return new Spec(id, p.getOrDefault("name", "surface-" + id.substring(0, 8)),
                p.getOrDefault("dimension", DEFAULT_DIMENSION), p.getOrDefault("shape", "plane"),
                num(p, "x", 0), num(p, "y", 0), num(p, "z", 0),
                num(p, "yaw", 0), num(p, "pitch", 0), num(p, "roll", 0),
                num(p, "width", 16), num(p, "height", 16), num(p, "radius", 8), num(p, "arc", 90),
                num(p, "latitudeMin", -45), num(p, "latitudeMax", 45), integer(p, "segments", 24, 1, 128),
                integer(p, "rings", 12, 1, 64), p.getOrDefault("frontStyle", DEFAULT_STYLE),
                p.getOrDefault("backStyle", "same"), p.getOrDefault("sides", "both"), bool(p, "enabled", true),
                bool(p, "locked", false), p.getOrDefault("group", ""), parseTags(p.getOrDefault("tags", "")),
                nonnegativeLong("revision", p.getOrDefault("revision", "0")));
    }

    public record Spec(String id, String name, String dimension, String shape, double x, double y, double z,
                       double yaw, double pitch, double roll, double width, double height, double radius, double arc,
                       double latitudeMin, double latitudeMax, int segments, int rings, String frontStyle,
                       String backStyle, String sides, boolean enabled, boolean locked, String group,
                       Set<String> tags, long revision) {
        public Spec {
            id = uuid(id);
            name = surfaceName(name);
            dimension = resource("dimension", dimension);
            shape = choice("shape", shape, SHAPES);
            x = range("x", x, -MAX_COORD, MAX_COORD);
            y = range("y", y, -MAX_COORD, MAX_COORD);
            z = range("z", z, -MAX_COORD, MAX_COORD);
            // Keep entered Euler angles intact; use reduced angles for rotation and caching.
            yaw = range("yaw", yaw, -MAX_COORD, MAX_COORD);
            pitch = range("pitch", pitch, -MAX_COORD, MAX_COORD);
            roll = range("roll", roll, -MAX_COORD, MAX_COORD);
            width = range("width", width, MIN_SIZE, MAX_SIZE);
            height = range("height", height, MIN_SIZE, MAX_SIZE);
            radius = range("radius", radius, MIN_SIZE, MAX_SIZE);
            arc = range("arc", arc, MIN_SIZE, 360);
            latitudeMin = range("latitudeMin", latitudeMin, -90, 90);
            latitudeMax = range("latitudeMax", latitudeMax, -90, 90);
            if (latitudeMax - latitudeMin < MIN_SIZE) throw error("Invalid latitude interval");
            range("segments", segments, 1, 128);
            range("rings", rings, 1, 64);
            if (!shape.equals("plane") && arc / segments >= 180) throw error("Arc is too large for the segment count");
            if (shape.equals("sphere") && rings == 1 && latitudeMin == -90 && latitudeMax == 90) {
                throw error("A sphere between both poles needs at least two rings");
            }
            frontStyle = resource("frontStyle", frontStyle);
            backStyle = "same".equals(backStyle) ? backStyle : resource("backStyle", backStyle);
            sides = choice("sides", sides, SIDES);
            group = label("group", group, 64, true);
            if (tags == null || tags.size() > 16) throw error("At most 16 tags are allowed");
            var sorted = new TreeSet<String>();
            for (String tag : tags) {
                String value = label("tag", tag, 32, false);
                if (value.indexOf(',') >= 0) throw error("Tag contains a comma");
                sorted.add(value);
            }
            tags = Collections.unmodifiableSet(new LinkedHashSet<>(sorted));
            if (revision < 0) throw error("Invalid revision");
        }

        public Map<String, String> properties() {
            var p = new LinkedHashMap<String, String>();
            p.put("id", id); p.put("name", name); p.put("dimension", dimension); p.put("shape", shape);
            p.put("x", Double.toString(x)); p.put("y", Double.toString(y)); p.put("z", Double.toString(z));
            p.put("yaw", Double.toString(yaw)); p.put("pitch", Double.toString(pitch)); p.put("roll", Double.toString(roll));
            p.put("width", Double.toString(width)); p.put("height", Double.toString(height)); p.put("radius", Double.toString(radius));
            p.put("arc", Double.toString(arc)); p.put("latitudeMin", Double.toString(latitudeMin));
            p.put("latitudeMax", Double.toString(latitudeMax)); p.put("segments", Integer.toString(segments));
            p.put("rings", Integer.toString(rings)); p.put("frontStyle", frontStyle); p.put("backStyle", backStyle);
            p.put("sides", sides); p.put("enabled", Boolean.toString(enabled)); p.put("locked", Boolean.toString(locked));
            p.put("group", group); p.put("tags", String.join(",", tags)); p.put("revision", Long.toString(revision));
            return Collections.unmodifiableMap(p);
        }

        Spec stamped(long nextRevision) {
            return new Spec(id, name, dimension, shape, x, y, z, yaw, pitch, roll, width, height, radius, arc,
                    latitudeMin, latitudeMax, segments, rings, frontStyle, backStyle, sides, enabled, locked, group, tags, nextRevision);
        }
    }

    /** Positions are shared by the geometry cache and must be treated as read-only. */
    public record Mesh(double[] positions, Bounds bounds, int triangles) {}

    public record Bounds(double minX, double minY, double minZ, double maxX, double maxY, double maxZ) {
        public double distanceSquared(double x, double y, double z) {
            double dx = Math.max(0, Math.max(minX - x, x - maxX));
            double dy = Math.max(0, Math.max(minY - y, y - maxY));
            double dz = Math.max(0, Math.max(minZ - z, z - maxZ));
            return dx * dx + dy * dy + dz * dz;
        }
    }

    public static Mesh mesh(Spec spec) {
        return SurfaceGeometry.mesh(spec);
    }

    public static String encodeSnapshot(long revision, List<Spec> surfaces, Map<String, List<Spec>> templates) {
        return SurfaceJson.snapshot(revision, surfaces, templates);
    }

    static void checkKeys(Map<String, String> properties, Set<String> allowed) {
        if (properties == null || properties.size() > allowed.size()) throw error("Invalid surface properties");
        for (var e : properties.entrySet()) {
            if (e.getKey() == null || !allowed.contains(e.getKey())) throw error("Unknown surface property: " + e.getKey());
            if (e.getValue() == null || e.getValue().length() > 1024) throw error("Invalid value for " + e.getKey());
        }
    }

    static double num(Map<String, String> p, String key, double fallback) {
        if (!p.containsKey(key)) return fallback;
        try {
            double value = Double.parseDouble(p.get(key));
            if (Double.isFinite(value)) return value == 0 ? 0 : value;
        } catch (NumberFormatException ignored) { }
        throw error("Invalid number for " + key);
    }

    static int integer(Map<String, String> p, String key, int fallback, int low, int high) {
        if (!p.containsKey(key)) return fallback;
        try {
            int value = Integer.parseInt(p.get(key));
            if (value >= low && value <= high) return value;
        } catch (NumberFormatException ignored) { }
        throw error("Invalid integer for " + key);
    }

    static long nonnegativeLong(String key, String value) {
        try {
            long n = Long.parseLong(value);
            if (n >= 0) return n;
        } catch (NumberFormatException ignored) { }
        throw error("Invalid " + key);
    }

    static double range(String key, double value, double low, double high) {
        if (!Double.isFinite(value) || value < low || value > high) throw error("Out of range: " + key + " [" + low + ", " + high + "]");
        return value == 0 ? 0 : value;
    }

    static String label(String key, String value, int max, boolean blank) {
        if (value == null || value.length() > max || !value.equals(value.strip())
                || (!blank && value.isBlank()) || value.codePoints().anyMatch(c -> Character.isISOControl(c) || c >= 0xd800 && c <= 0xdfff)) {
            throw error("Invalid " + key);
        }
        return value;
    }

    static String surfaceName(String value) {
        value = label("name", value, 64, false);
        if (value.equals("all") || value.startsWith("#") || value.startsWith("tag:") || value.startsWith("ids:")) throw error("Reserved surface name: " + value);
        return value;
    }

    static String uuid(String value) {
        if (value != null && value.length() == 36) {
            try {
                if (UUID.fromString(value).toString().equals(value)) return value;
            } catch (IllegalArgumentException ignored) { }
        }
        throw error("Invalid surface UUID");
    }

    private static Set<String> parseTags(String input) {
        if (input.isEmpty()) return Set.of();
        String[] items = input.split(",", -1);
        if (items.length > 16) throw error("At most 16 tags are allowed");
        var tags = new LinkedHashSet<String>();
        for (String item : items) tags.add(item.strip());
        return tags;
    }

    private static boolean bool(Map<String, String> p, String key, boolean fallback) {
        if (!p.containsKey(key)) return fallback;
        return switch (p.get(key)) {
            case "true" -> true;
            case "false" -> false;
            default -> throw error("Invalid boolean for " + key);
        };
    }

    private static String choice(String key, String value, Set<String> choices) {
        if (value == null || !choices.contains(value)) throw error("Invalid " + key + ": " + value);
        return value;
    }

    private static String resource(String key, String value) {
        if (value == null || value.length() > 128 || !RESOURCE.matcher(value).matches()) throw error("Invalid " + key);
        return value;
    }

    static IllegalArgumentException error(String message) {
        return new IllegalArgumentException(message);
    }
}
