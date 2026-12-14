package dev.yg.skyboxblock.client;

import dev.yg.skyboxblock.SkyBlock;
import dev.yg.skyboxblock.SkySkin;
import dev.yg.skyboxblock.SkyStyle;
import dev.yg.skyboxblock.surface.SurfaceClientState;
import dev.yg.skyboxblock.surface.SurfaceModel;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import java.util.List;
import java.util.Objects;

/** Adapts the independent document to the existing view's position-only material geometry. */
final class SurfaceRenderBridge {
    record Stamp(long revision, SurfaceModel.Spec preview) {}
    record Snapshot(Stamp stamp, List<SurfaceModel.Spec> surfaces) {}
    private static final Snapshot EMPTY = new Snapshot(new Stamp(-1, null), List.of());
    private static Snapshot previous = EMPTY;
    private static String previousDimension;
    private static java.lang.ref.WeakReference<Object> previousLevel = new java.lang.ref.WeakReference<>(null);
    private SurfaceRenderBridge() {}

    static Snapshot capture(Object level, String dimension) {
        if (level == null || dimension == null) return EMPTY;
        var state = SurfaceClientState.INSTANCE;
        synchronized (state) {
            var preview = state.preview();
            if (preview != null && !dimension.equals(preview.dimension())) preview = null;
            long revision = state.revision();
            if (previousLevel.get() == level && dimension.equals(previousDimension) && previous.stamp.revision == revision
                    && Objects.equals(previous.stamp.preview, preview)) return previous;
            // effective supplies the stable document ordering and replaces a same-UUID preview.
            previous = new Snapshot(new Stamp(revision, preview), List.copyOf(state.effective(dimension)));
            previousDimension = dimension;
            previousLevel = new java.lang.ref.WeakReference<>(level);
            return previous;
        }
    }

    static void clear() { previous = EMPTY; previousDimension = null; previousLevel.clear(); }

    @FunctionalInterface interface Sink {
        void append(SkySkin skin, double[] local, double relativeX, double relativeY, double relativeZ, boolean back);
    }

    static long collect(Snapshot snapshot, double cameraX, double cameraY, double cameraZ, int distance, Sink sink) {
        double limit = (double)distance * distance;
        long signature = 0;
        for (var spec : snapshot.surfaces) {
            var mesh = SurfaceModel.mesh(spec);
            if (mesh.triangles() == 0 || mesh.bounds().distanceSquared(cameraX, cameraY, cameraZ) > limit) continue;
            var vertices = mesh.positions();
            double x = spec.x() - cameraX, y = spec.y() - cameraY, z = spec.z() - cameraZ;
            SkySkin front = skin(spec.frontStyle());
            if (!spec.sides().equals("back")) sink.append(front, vertices, x, y, z, false);
            if (!spec.sides().equals("front")) {
                SkySkin back = spec.backStyle().equals("same") ? front : skin(spec.backStyle());
                sink.append(back, vertices, x, y, z, true);
            }
            signature += SkyGeometryMath.contribution(spec.hashCode(), front.material(), vertices.length);
        }
        return signature;
    }

    private static SkySkin skin(String id) {
        var key = ResourceLocation.tryParse(id);
        if (key != null && BuiltInRegistries.BLOCK.get(key) instanceof SkyBlock block) return block.skin();
        var fallback = ResourceLocation.parse(SurfaceModel.DEFAULT_STYLE);
        if (BuiltInRegistries.BLOCK.get(fallback) instanceof SkyBlock block) return block.skin();
        return SkySkin.of(SkyStyle.values()[0]);
    }
}
