package dev.yg.skyboxblock.surface;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashSet;
import java.util.Map;
import dev.yg.skyboxblock.surface.SurfaceModel.Spec;

/** Runs with Java 21 and Gson only; no game or graphics context. */
public final class SurfaceCoreRegression {
    private static int checks;
    public static void main(String[] args) throws Exception {
        Path root = Files.createTempDirectory("surface-core-regression-");
        try {
            geometry();
            validation();
            operations(root.resolve("world/surfaces.json"));
            synchronization(root.resolve("sync.json"));
            history(root.resolve("history.json"));
            persistence(root);
        } finally {
            try (var paths = Files.walk(root)) {
                for (Path path : paths.sorted(Comparator.reverseOrder()).toList()) Files.delete(path);
            }
        }
        System.out.println("SurfaceCoreRegression: " + checks + " checks passed (6 suites)");
    }

    private static void geometry() {
        Spec flat = model("width", "8", "height", "6", "x", "-30000000.125", "y", "-18.25", "z", "20");
        var mesh = SurfaceModel.mesh(flat);
        check(mesh.triangles() == 2 && mesh.positions().length == 18, "Plane tessellation");
        check(crossDot(mesh.positions(), 0, 0, 0, 1) > 0, "Plane front faces +Z");
        near(mesh.bounds().minX(), flat.x() - 4);
        near(mesh.bounds().maxY(), flat.y() + 3);
        near(mesh.bounds().distanceSquared(flat.x() + 7, flat.y(), flat.z() + 4), 25);
        Spec turned = SurfaceModel.patch(flat, Map.of("yaw", "90", "roll", "90"));
        var t = SurfaceModel.mesh(turned);
        near(t.bounds().maxZ(), 23); near(t.bounds().minY(), flat.y() - 4);
        check(crossDot(t.positions(), 0, -1, 0, 0) > 0, "MC yaw and roll");
        Spec moved = SurfaceModel.patch(flat, Map.of("x", "10", "frontStyle", "skyboxblock:custom_style", "revision", "4"));
        var movedMesh = SurfaceModel.mesh(moved);
        check(mesh.positions() == movedMesh.positions() && mesh.positions() == SurfaceModel.mesh(flat).positions(), "Warm geometry cache reuses array across centers, style and revision");
        near(movedMesh.bounds().minX(), 6);

        Spec cylinder = model("shape", "cylinder", "radius", "11", "height", "6", "arc", "360", "segments", "8", "rings", "2");
        var cy = SurfaceModel.mesh(cylinder);
        check(cy.triangles() == 16, "Cylinder uses one strip along height");
        var ignoredRings = SurfaceModel.mesh(SurfaceModel.patch(cylinder, Map.of("rings", "64")));
        check(ignoredRings.positions() == cy.positions(), "Cylinder rings do not affect mesh or cache key");
        check(SurfaceModel.mesh(model("shape", "cylinder")).triangles() == 48, "Default cylinder has 48 triangles");
        outward(cy.positions(), false);
        near(cy.bounds().minX(), -11); near(cy.bounds().maxZ(), 11); near(cy.bounds().minY(), -3);
        check(Arrays.equals(cy.positions(), 0, 3, cy.positions(), 7 * 18 + 3, 7 * 18 + 6), "Cylinder seam is bit-identical");
        Spec ball = model("shape", "sphere", "radius", "12", "arc", "360", "latitudeMin", "-90", "latitudeMax", "90", "segments", "8", "rings", "4");
        var sp = SurfaceModel.mesh(ball);
        check(sp.triangles() == 48, "Sphere omits both polar degeneracies");
        outward(sp.positions(), true);
        near(sp.bounds().maxY(), 12); near(sp.bounds().minY(), -12); near(sp.bounds().minZ(), -12);
        check(Arrays.equals(sp.positions(), 6, 9, sp.positions(), 7 * 9 + 3, 7 * 9 + 6), "Sphere seam is bit-identical");
        var patch = SurfaceModel.mesh(model("shape", "sphere", "arc", "83", "latitudeMin", "10", "latitudeMax", "65", "segments", "5", "rings", "3"));
        check(patch.triangles() == 30, "Partial sphere tessellation"); outward(patch.positions(), true);
    }

    private static void validation() throws Exception {
        Spec s = model("tags", "beta, alpha,beta");
        check(s.tags().size() == 2 && s.properties().get("tags").equals("alpha,beta"), "Canonical tags");
        check(s.frontStyle().equals("skyboxblock:sky_block") && s.backStyle().equals("same"), "Default styles");
        check(!model("id", s.id()).id().equals(s.id()), "Create cannot reuse source identity");
        check(SurfaceModel.patch(s, s.properties()).equals(s), "Canonical properties round trip");
        fails(UnsupportedOperationException.class, () -> s.tags().clear());
        fails(UnsupportedOperationException.class, () -> s.properties().clear());
        fails(IllegalArgumentException.class, () -> SurfaceModel.patch(s, Map.of("id", SurfaceModel.create(Map.of()).id())));
        for (String[] bad : new String[][] {{"width", "0"}, {"height", "-2"}, {"radius", "Infinity"}, {"x", "NaN"},
                {"y", "1e100"}, {"arc", "361"}, {"latitudeMin", "46"}, {"segments", "129"}, {"rings", "0"},
                {"shape", "triangle"}, {"enabled", "1"}, {"sides", "neither"}, {"dimension", "overworld"},
                {"frontStyle", "same"}, {"tags", "hello,"}, {"name", "all"}, {"doesNotExist", "0"}}) {
            fails(IllegalArgumentException.class, () -> SurfaceModel.create(Map.of(bad[0], bad[1])));
        }
        fails(IllegalArgumentException.class, () -> model("shape", "sphere", "latitudeMin", "-90", "latitudeMax", "90", "rings", "1"));
        fails(IllegalArgumentException.class, () -> model("shape", "cylinder", "arc", "360", "segments", "2"));
    }

    private static void operations(Path path) throws Exception {
        var r = new SurfaceRepository(path);
        op(r, "A", "create", "", "name", "first", "group", "pair", "tags", "red");
        op(r, "A", "create", "", "name", "second", "group", "pair", "tags", "red", "x", "2", "pitch", "34", "roll", "27");
        String first = r.find("first").id(), second = r.find("second").id();
        var beforeRotation = SurfaceModel.mesh(r.find(second)).positions();
        check(op(r, "A", "transform", "#pair", "yaw", "90", "dx", "10").affected() == 2, "Batch transform");
        near(r.find(first).x(), 10); near(r.find(second).x(), 10); near(r.find(second).z(), 2);
        double[] rot = SurfaceModel.mesh(r.find(second)).positions();
        for (int i = 0; i < rot.length; i += 3) {
            near(rot[i], -beforeRotation[i + 2]); near(rot[i + 1], beforeRotation[i + 1]); near(rot[i + 2], beforeRotation[i]);
        }
        op(r, "A", "update", "ids:" + first + "," + second, "locked", "true");
        long lockedAt = r.revision();
        fails(IllegalArgumentException.class, () -> op(r, "A", "delete", "tag:red"));
        fails(IllegalArgumentException.class, () -> op(r, "A", "update", "#pair", "locked", "false", "x", "7"));
        check(r.revision() == lockedAt && r.list().size() == 2, "Locked batch leaves no partial writes");
        op(r, "A", "update", "tag:red", "locked", "false");
        var client = new SurfaceClientState();
        client.applyJson(r.snapshotJson());
        var saved = op(r, "A", "template_save", "#pair", "name", "arch");
        check(saved.affected() == 2 && client.applyJson(saved.json()) && client.templates().equals(r.templates()), "Template delta");
        check(r.templates().get("arch").getFirst().x() == 0 && r.templates().get("arch").get(1).z() == 2, "Relative template layout");
        check(client.applyJson(op(r, "A", "undo", "").json()) && client.templates().isEmpty(), "Template removal delta");
        check(client.applyJson(op(r, "A", "redo", "").json()) && client.templates().containsKey("arch"), "Redo template save");
        long beforePlace = r.revision();
        fails(IllegalArgumentException.class, () -> op(r, "A", "template_place", "arch", "x", "1", "y", "2", "z", "3", "dimension", "invalid dimension"));
        check(r.revision() == beforePlace && r.list().size() == 2, "Invalid target dimension never publishes a placement");
        var placed = op(r, "A", "template_place", "", "name", "arch", "x", "1", "y", "2", "z", "3", "yaw", "90", "group", "placed", "dimension", "minecraft:the_end");
        check(placed.affected() == 2 && client.applyJson(placed.json()), "Place group template atomically");
        check(client.effective("minecraft:the_end").size() == 2 && r.templates().get("arch").stream()
                .allMatch(s -> s.dimension().equals("minecraft:overworld")), "Placement override applies to all members without altering the template");
        client.applyJson(op(r, "A", "template_place", "arch", "x", "1", "y", "2", "z", "3").json());
        check(client.effective("minecraft:overworld").size() == 4, "Placement without override preserves source dimensions");
        client.applyJson(op(r, "A", "undo", "").json());
        near(r.find("first-2").x(), 1); near(r.find("second-2").x(), -1); near(r.find("second-2").z(), 3);
        check(!r.find("second-2").id().equals(second) && r.find("second-2").group().equals("placed"), "Placement identity and group override");
        var dup = op(r, "A", "duplicate", "tag:red", "dx", "5", "name", "copy");
        check(dup.affected() == 4 && r.find("copy-4") != null, "Duplicate group, collision-safe naming");
        var array = op(r, "A", "array", first, "countX", "2", "gapX", "-2", "countY", "3", "gapY", "5");
        check(array.affected() == 5 && r.list().size() == 13 && r.find("first-0-0-0") == null, "Array skips only grid origin");
        near(r.find("first-1-2-0").x(), 8); near(r.find("first-1-2-0").y(), 10);
        fails(IllegalArgumentException.class, () -> op(r, "A", "array", first, "countX", "512", "countY", "512", "gapX", "1", "gapY", "1"));
        op(r, "A", "create", "", "name", "dense", "shape", "sphere", "segments", "128", "rings", "64");
        fails(IllegalArgumentException.class, () -> op(r, "A", "array", "dense", "countX", "17", "gapX", "5"));
        fails(IllegalArgumentException.class, () -> op(r, "A", "update", "all", "name", "same-name"));
        var ids = new HashSet<String>();
        check(r.list().stream().allMatch(s -> ids.add(s.id())), "UUIDs are unique across batch operations");
        var reopened = new SurfaceRepository(path);
        check(reopened.snapshotJson().equals(r.snapshotJson()), "Persisted document round trip");
    }

    private static void synchronization(Path path) throws Exception {
        var r = new SurfaceRepository(path); var c = new SurfaceClientState();
        String empty = r.snapshotJson();
        var one = op(r, "A", "create", "", "name", "show");
        var two = op(r, "B", "create", "", "name", "hidden", "enabled", "false");
        fails(IllegalArgumentException.class, () -> c.applyJson(one.json()));
        check(c.applyJson(empty), "Initial empty snapshot is accepted");
        fails(IllegalArgumentException.class, () -> c.applyJson(two.json()));
        check(c.revision() == 0 && c.list().isEmpty(), "Gap is atomic");
        check(c.applyJson(one.json()) && c.applyJson(two.json()) && !c.applyJson(one.json()), "Contiguous/stale deltas");
        var spec = c.effective("minecraft:overworld").getFirst();
        var preview = SurfaceModel.patch(spec, Map.of("x", "44", "enabled", "false"));
        c.select(spec.id()); c.setPreview(preview);
        check(c.effective("minecraft:overworld").equals(java.util.List.of(preview)) && c.list().contains(spec), "Local preview replaces UUID, remains visible and does not mutate snapshot");
        check(c.effective("minecraft:the_end").isEmpty(), "Exact dimension filter");
        var three = op(r, "A", "delete", spec.id()); c.setPreview(null);
        check(c.applyJson(three.json()) && c.selectedId() == null, "Delete delta clears removed selection");
        c.clear();
        check(c.revision() == 0 && c.preview() == null && c.selectedId() == null && c.templates().isEmpty(), "Disconnect clears replica");
        check(c.applyJson(r.snapshotJson()) && c.list().equals(r.list()), "Reconnect replaces replica");
        fails(IllegalArgumentException.class, () -> c.applyJson(r.snapshotJson().replace("\"version\":1", "\"version\":99")));
    }

    private static void history(Path path) throws Exception {
        var r = new SurfaceRepository(path);
        op(r, "A", "create", "", "name", "a"); op(r, "A", "update", "a", "x", "2");
        op(r, "B", "create", "", "name", "b"); op(r, "B", "update", "a", "x", "3");
        fails(IllegalArgumentException.class, () -> op(r, "A", "undo", ""));
        op(r, "B", "undo", ""); near(r.find("a").x(), 2);
        op(r, "A", "undo", ""); near(r.find("a").x(), 0);
        op(r, "A", "undo", ""); check(r.find("a") == null && r.find("b") != null, "Independent actor history");
        op(r, "A", "redo", ""); op(r, "A", "redo", ""); near(r.find("a").x(), 2);
        op(r, "B", "redo", ""); near(r.find("a").x(), 3);
        op(r, "B", "delete", "a");
        fails(IllegalArgumentException.class, () -> op(r, "A", "undo", ""));
        op(r, "B", "undo", ""); check(r.find("a").revision() == r.revision(), "Restoration stamps fresh published revision");
        op(r, "A", "template_save", "a", "name", "replaceable");
        op(r, "B", "template_save", "b", "name", "replaceable");
        fails(IllegalArgumentException.class, () -> op(r, "A", "undo", ""));
        op(r, "B", "undo", ""); check(r.templates().get("replaceable").getFirst().name().equals("a"), "Template overwrite is reversible");
        for (int i = 1; i <= 34; i++) op(r, "C", "update", "b", "y", Integer.toString(i));
        for (int i = 0; i < 32; i++) op(r, "C", "undo", "");
        near(r.find("b").y(), 2);
        fails(IllegalArgumentException.class, () -> op(r, "C", "undo", ""));
        op(r, "C", "update", "b", "y", "100");
        fails(IllegalArgumentException.class, () -> op(r, "C", "redo", ""));
    }

    private static void persistence(Path root) throws Exception {
        Path dest = root.resolve("disk.json");
        var r = new SurfaceRepository(dest);
        check(!Files.exists(dest) && r.revision() == 0, "Missing file opens empty");
        op(r, "A", "create", "", "name", "sky");
        byte[] good = Files.readAllBytes(dest);
        fails(IllegalArgumentException.class, () -> r.apply("B", "update", "sky", Map.of("x", "1"), 0));
        check(Arrays.equals(good, Files.readAllBytes(dest)), "Stale transaction leaves bytes untouched");
        Path blocked = root.resolve("blocked.json"); var denied = new SurfaceRepository(blocked); Files.createDirectory(blocked);
        fails(IOException.class, () -> op(denied, "A", "create", ""));
        check(denied.revision() == 0 && denied.list().isEmpty() && Files.isDirectory(blocked), "Atomic replacement failure leaves state and target untouched");
        Files.delete(blocked);
        fails(IllegalArgumentException.class, () -> op(denied, "A", "undo", ""));
        op(denied, "A", "create", "");
        try (var files = Files.list(root)) { check(files.noneMatch(p -> p.getFileName().toString().endsWith(".tmp")), "Temporary files cleaned up"); }
        for (String bad : new String[] {"{", r.snapshotJson().replace("\"version\":1", "\"version\":2"), r.snapshotJson() + "{}",
                r.snapshotJson().replace("\"version\":1", "\"version\":1,\"version\":1")}) {
            Files.writeString(dest, bad);
            fails(IOException.class, () -> new SurfaceRepository(dest));
            check(Files.readString(dest).equals(bad), "Corrupt or future file is preserved");
        }
    }

    private static SurfaceRepository.Change op(SurfaceRepository r, String actor, String action, String target, String... kv) throws IOException {
        return r.apply(actor, action, target, pairs(kv), -1);
    }
    private static Spec model(String... kv) { return SurfaceModel.create(pairs(kv)); }
    private static Map<String, String> pairs(String... kv) {
        var p = new java.util.LinkedHashMap<String, String>();
        for (int i = 0; i < kv.length; i += 2) p.put(kv[i], kv[i + 1]);
        return p;
    }
    private static void outward(double[] p, boolean sphere) {
        for (int i = 0; i < p.length; i += 9) {
            check(crossDot(p, i, p[i] + p[i + 3] + p[i + 6], sphere ? p[i + 1] + p[i + 4] + p[i + 7] : 0,
                    p[i + 2] + p[i + 5] + p[i + 8]) > 0, "Every curved triangle is nondegenerate and outward CCW");
        }
    }
    private static double crossDot(double[] p, int i, double x, double y, double z) {
        double ax = p[i + 3] - p[i], ay = p[i + 4] - p[i + 1], az = p[i + 5] - p[i + 2];
        double bx = p[i + 6] - p[i], by = p[i + 7] - p[i + 1], bz = p[i + 8] - p[i + 2];
        return (ay * bz - az * by) * x + (az * bx - ax * bz) * y + (ax * by - ay * bx) * z;
    }
    private static void near(double a, double b) { check(Math.abs(a - b) < 1e-8, "Expected " + b + ", got " + a); }
    private static void check(boolean result, String message) {
        if (!result) throw new AssertionError(message);
        checks++;
    }
    @FunctionalInterface private interface Checked { void run() throws Exception; }
    private static void fails(Class<? extends Throwable> type, Checked action) throws Exception {
        try { action.run(); } catch (Exception e) {
            if (!type.isInstance(e)) throw e;
            checks++; return;
        }
        throw new AssertionError("Expected " + type.getSimpleName());
    }
}
