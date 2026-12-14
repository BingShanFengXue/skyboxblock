package dev.yg.skyboxblock.surface;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import dev.yg.skyboxblock.surface.SurfaceGeometry.Rotation;
import dev.yg.skyboxblock.surface.SurfaceModel.Spec;

import static dev.yg.skyboxblock.surface.SurfaceModel.checkKeys;
import static dev.yg.skyboxblock.surface.SurfaceModel.error;

final class SurfaceOperations {
    private SurfaceOperations() {}

    static void mutate(String action, String target, Map<String, String> p, Map<String, Spec> surfaces,
                       Map<String, List<Spec>> templates, List<Spec> ordered) {
        if (action.equals("create")) {
            requireEmpty(target);
            Spec spec = SurfaceModel.create(p).stamped(0);
            surfaces.put(spec.id(), spec);
            return;
        }
        if (action.equals("template_place")) {
            place(target, p, surfaces, templates);
            return;
        }
        var selected = select(target, surfaces, ordered);
        switch (action) {
            case "update" -> {
                for (Spec s : selected) {
                    Spec changed = SurfaceModel.patch(s, p).stamped(s.revision());
                    if (s.locked() && (!"false".equals(p.get("locked")) || p.size() != 1)) throw locked(s);
                    surfaces.put(s.id(), changed);
                }
            }
            case "delete" -> {
                checkKeys(p, Set.of());
                requireUnlocked(selected);
                for (Spec s : selected) surfaces.remove(s.id());
            }
            case "duplicate" -> {
                checkKeys(p, Set.of("dx", "dy", "dz", "name"));
                requireUnlocked(selected);
                checkExpansion(surfaces, selected, 1);
                double dx = number(p, "dx"), dy = number(p, "dy"), dz = number(p, "dz");
                String name = p.containsKey("name") ? SurfaceModel.surfaceName(p.get("name")) : null;
                var names = names(surfaces);
                for (Spec s : selected) {
                    copy(surfaces, s, names, name == null ? s.name() + "-copy" : name,
                            coordinates(s.x() + dx, s.y() + dy, s.z() + dz));
                }
            }
            case "array" -> {
                checkKeys(p, Set.of("countX", "countY", "countZ", "gapX", "gapY", "gapZ"));
                requireUnlocked(selected);
                int nx = count(p, "countX"), ny = count(p, "countY"), nz = count(p, "countZ");
                long copies = (long) nx * ny * nz - 1;
                if (copies == 0) throw error("Array requires more than one position");
                checkExpansion(surfaces, selected, copies);
                double gx = number(p, "gapX"), gy = number(p, "gapY"), gz = number(p, "gapZ");
                if (nx > 1 && gx == 0 || ny > 1 && gy == 0 || nz > 1 && gz == 0) {
                    throw error("Array axes with multiple positions require a nonzero gap");
                }
                var names = names(surfaces);
                for (int x = 0; x < nx; x++) for (int y = 0; y < ny; y++) for (int z = 0; z < nz; z++) {
                    if (x == 0 && y == 0 && z == 0) continue;
                    for (Spec s : selected) {
                        copy(surfaces, s, names, withSuffix(s.name(), "-" + x + "-" + y + "-" + z),
                                coordinates(s.x() + x * gx, s.y() + y * gy, s.z() + z * gz));
                    }
                }
            }
            case "transform" -> {
                checkKeys(p, Set.of("dx", "dy", "dz", "yaw", "pitch", "roll", "pivotX", "pivotY", "pivotZ"));
                requireUnlocked(selected);
                Spec first = selected.getFirst();
                double px = number(p, "pivotX", first.x()), py = number(p, "pivotY", first.y()), pz = number(p, "pivotZ", first.z());
                double dx = number(p, "dx"), dy = number(p, "dy"), dz = number(p, "dz");
                Rotation r = rotation(p);
                for (Spec s : selected) {
                    Map<String, String> changed = rigid(s, r, px, py, pz, px + dx, py + dy, pz + dz);
                    surfaces.put(s.id(), SurfaceModel.patch(s, changed));
                }
            }
            case "template_save" -> {
                checkKeys(p, Set.of("name"));
                String name = SurfaceJson.templateName(p.get("name"));
                Spec first = selected.getFirst();
                var relative = new ArrayList<Spec>();
                for (Spec s : selected) {
                    relative.add(SurfaceModel.patch(s, coordinates(s.x() - first.x(), s.y() - first.y(), s.z() - first.z())).stamped(0));
                }
                templates.put(name, List.copyOf(relative));
            }
            default -> throw error("Unknown surface action: " + action);
        }
    }

    private static void place(String target, Map<String, String> p, Map<String, Spec> surfaces, Map<String, List<Spec>> templates) {
        checkKeys(p, Set.of("name", "x", "y", "z", "yaw", "pitch", "roll", "group", "dimension"));
        String name = SurfaceJson.templateName(p.getOrDefault("name", target));
        if (!target.isEmpty() && !target.equals(name)) throw error("Conflicting template names");
        List<Spec> selected = templates.get(name);
        if (selected == null) throw error("Unknown surface template: " + name);
        if (!p.keySet().containsAll(Set.of("x", "y", "z"))) throw error("Template placement requires x, y and z");
        checkExpansion(surfaces, selected, 1);
        double x = number(p, "x"), y = number(p, "y"), z = number(p, "z");
        Rotation r = rotation(p);
        var names = names(surfaces);
        for (Spec s : selected) {
            Map<String, String> changed = rigid(s, r, 0, 0, 0, x, y, z);
            if (p.containsKey("group")) changed.put("group", p.get("group"));
            if (p.containsKey("dimension")) changed.put("dimension", p.get("dimension"));
            copy(surfaces, s, names, s.name(), changed);
        }
    }

    private static List<Spec> select(String target, Map<String, Spec> surfaces, List<Spec> ordered) {
        if (target.isBlank() || target.length() > 4 + 37 * SurfaceModel.MAX_SURFACES) throw error("Invalid surface target");
        List<Spec> found;
        if (target.equals("all")) found = ordered;
        else if (target.startsWith("#")) {
            String group = SurfaceModel.label("group selector", target.substring(1), 64, false);
            found = ordered.stream().filter(s -> s.group().equals(group)).toList();
        } else if (target.startsWith("tag:")) {
            String tag = SurfaceModel.label("tag selector", target.substring(4), 32, false);
            found = ordered.stream().filter(s -> s.tags().contains(tag)).toList();
        } else if (target.startsWith("ids:")) {
            var picked = new ArrayList<Spec>();
            var seen = new HashSet<String>();
            for (String id : target.substring(4).split(",", -1)) {
                Spec s = surfaces.get(SurfaceModel.uuid(id));
                if (s == null || !seen.add(id)) throw error("Missing or duplicate surface in selection: " + id);
                picked.add(s);
            }
            found = picked;
        } else {
            Spec s = SurfaceRepository.find(target, surfaces, ordered);
            found = s == null ? List.of() : List.of(s);
        }
        if (found.isEmpty()) throw error("No surfaces match target: " + target);
        return found;
    }

    static void requireEmpty(String target) {
        if (!target.isEmpty()) throw error("This surface operation does not take a target");
    }

    private static void requireUnlocked(List<Spec> selected) {
        for (Spec s : selected) if (s.locked()) throw locked(s);
    }

    private static IllegalArgumentException locked(Spec s) {
        return error("Surface is locked; unlock it first: " + s.name());
    }

    private static int count(Map<String, String> p, String key) {
        return SurfaceModel.integer(p, key, 1, 1, SurfaceModel.MAX_SURFACES);
    }

    private static double number(Map<String, String> p, String key) { return number(p, key, 0); }
    private static double number(Map<String, String> p, String key, double fallback) {
        return SurfaceModel.range(key, SurfaceModel.num(p, key, fallback), -SurfaceModel.MAX_COORD, SurfaceModel.MAX_COORD);
    }

    private static void checkExpansion(Map<String, Spec> surfaces, List<Spec> selection, long copies) {
        long triangles = surfaces.values().stream().mapToLong(SurfaceGeometry::triangles).sum();
        long additional = selection.stream().mapToLong(SurfaceGeometry::triangles).sum();
        SurfaceJson.budget(surfaces.size() + copies * selection.size(), triangles + copies * additional);
    }

    private static Rotation rotation(Map<String, String> p) {
        double yaw = number(p, "yaw"), pitch = number(p, "pitch"), roll = number(p, "roll");
        return yaw % 360 == 0 && pitch % 360 == 0 && roll % 360 == 0 ? null : SurfaceGeometry.rotation(yaw, pitch, roll);
    }

    private static Map<String, String> rigid(Spec s, Rotation r, double px, double py, double pz, double x, double y, double z) {
        double a = s.x() - px, b = s.y() - py, c = s.z() - pz;
        if (r == null) return coordinates(s.x() + (x - px), s.y() + (y - py), s.z() + (z - pz));
        var result = coordinates(x + r.x(a, b, c), y + r.y(a, b, c), z + r.z(a, b, c));
        double[] angles = r.compose(SurfaceGeometry.rotation(s.yaw(), s.pitch(), s.roll())).angles();
        result.put("yaw", Double.toString(angles[0]));
        result.put("pitch", Double.toString(angles[1]));
        result.put("roll", Double.toString(angles[2]));
        return result;
    }

    private static Map<String, String> coordinates(double x, double y, double z) {
        return new LinkedHashMap<>(Map.of("x", Double.toString(x), "y", Double.toString(y), "z", Double.toString(z)));
    }

    private static Set<String> names(Map<String, Spec> surfaces) {
        var names = new HashSet<String>();
        for (Spec s : surfaces.values()) names.add(s.name());
        return names;
    }

    private static String withSuffix(String base, String suffix) {
        int end = Math.min(base.length(), 64 - suffix.length());
        if (end < base.length() && Character.isHighSurrogate(base.charAt(end - 1))) end--;
        return base.substring(0, end).stripTrailing() + suffix;
    }

    private static void copy(Map<String, Spec> surfaces, Spec s, Set<String> names, String base, Map<String, String> changes) {
        String name = withSuffix(base, "");
        for (int suffix = 2; !names.add(name); suffix++) name = withSuffix(base, "-" + suffix);
        var p = new LinkedHashMap<>(s.properties());
        p.putAll(changes);
        p.put("name", name);
        p.put("revision", "0");
        Spec copy = SurfaceModel.create(p);
        surfaces.put(copy.id(), copy);
    }
}
