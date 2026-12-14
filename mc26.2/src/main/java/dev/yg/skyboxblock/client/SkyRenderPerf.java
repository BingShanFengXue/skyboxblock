package dev.yg.skyboxblock.client;

import org.lwjgl.opengl.GL;
import org.lwjgl.opengl.GL15;
import org.lwjgl.opengl.GL33;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.Map;
import java.lang.reflect.Field;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4fc;

/** Opt-in fixture telemetry. Timestamp results are read only after the driver marks them ready. */
public final class SkyRenderPerf {
    static final boolean ENABLED = Boolean.getBoolean("skyboxblock.perf.capture");
    enum Stage { OPAQUE, SUPPLEMENT, WORLD_CANVAS, DISPLAY_CANVAS, RESOLVE, TRANS_BEFORE, TRANS_AFTER }
    private static final Stage[] STAGES = Stage.values();
    private static final int QUERY_PAIRS = 48;
    private static Capture active;

    private SkyRenderPerf() { }

    public static void arm(int frames) {
        if (!ENABLED || active != null || frames < 60 || frames > 3000)
            throw new IllegalStateException("Invalid or overlapping skybox performance capture");
        active = new Capture(frames);
    }

    public static final int FRAME_LOCKED_FRAMES = 720;

    public static void armFrameLocked(boolean turn) throws ReflectiveOperationException {
        if (!ENABLED || active != null || System.getProperty("skyboxblock.fixture.control", "").isBlank())
            throw new IllegalStateException("Frame-locked capture requires an idle, owned performance fixture");
        FrameLock lock = new FrameLock(turn);
        active = new Capture(FRAME_LOCKED_FRAMES, lock);
        applyFrameLockedPose();
    }

    /** Called after GameRenderer.render, before the next extract/Camera.update, and after client ticks. */
    public static void applyFrameLockedPose() {
        Capture c = active;
        if (c == null || c.lock == null) return;
        FrameLock lock = c.lock;
        var player = net.minecraft.client.Minecraft.getInstance().player;
        if (player == null) {lock.fail("Player disappeared"); return;}
        float yaw = lock.warming() ? lock.warmYaw() : lock.sampleYaw(Math.min(c.row, c.frames - 1));
        player.setYRot(yaw); player.yRotO = yaw;
        player.setXRot(0); player.xRotO = 0;
    }

    public static void cancelFrameLocked() {
        Capture c = active;
        if (c == null || c.lock == null) return;
        active = null;
        c.deleteQueries();
    }

    public static boolean done() {
        Capture c = active;
        if (c == null) return false;
        if (c.lock != null && c.lock.error != null) throw new IllegalStateException(c.lock.error);
        return c.row == c.frames && c.tail >= 12;
    }

    static void beginFrame() {
        Capture c = active;
        if (!ENABLED || c == null || (c.lock != null && c.lock.warming())) return;
        c.drain();
        long now = System.nanoTime();
        if (c.row < c.frames) {
            c.interval[c.row] = c.previous == 0 ? -1 : now - c.previous;
            c.inFrame = true;
        } else c.tail++;
        c.previous = now;
    }

    static void endFrame(boolean complete) {
        Capture c = active;
        if (!ENABLED || c == null) return;
        FrameLock lock = c.lock;
        if (lock != null && lock.warming()) {
            if (complete) {
                lock.camera(lock.warmYaw());
                lock.warmRow++;
                if (!lock.warming()) lock.builds = SkySectionGeometryCache.buildCount();
            } else lock.fail("Aborted root render during frame-lock warmup");
            return;
        }
        if (!c.inFrame) {
            if (lock != null && c.row == c.frames) lock.camera(lock.sampleYaw(c.frames - 1));
            return;
        }
        c.inFrame = false;
        if (complete) {
            // All measured stage spans are closed. Only now read batches/geometry and hash matrices.
            if (lock != null) lock.record(c);
            c.row++;
        } else {
            c.aborted = true;
            if (lock != null) lock.fail("Aborted root render during frame-lock sample");
        }
    }

    static void view(boolean root, boolean enabled, int faces) {
        Capture c = active;
        if (!ENABLED || c == null || !c.inFrame || !root) return;
        c.faces[c.row] = faces;
        c.visible[c.row] = enabled ? 1 : 0;
        if (c.lock != null) c.lock.bind();
    }

    static void supplement(boolean root, dev.yg.skyboxblock.SkyBlockSpatialIndex.VisitStats query,
                           int distanceCandidates, int frustumRejected, int frustumAccepted) {
        Capture c = active;
        if (!ENABLED || c == null || !c.inFrame || !root) return;
        int row = c.row;
        c.indexColumns[row] = query.occupiedColumnsVisited();
        c.indexChunks[row] = query.occupiedChunksVisited();
        c.indexEntries[row] = query.indexedEntriesVisited();
        c.emptyChunkLookups[row] = query.emptyChunkKeyLookups();
        c.distanceCandidates[row] = distanceCandidates;
        c.frustumRejected[row] = frustumRejected;
        c.frustumAccepted[row] = frustumAccepted;
    }

    static void copies(boolean root, long pixels) {
        Capture c = active;
        if (!ENABLED || c == null || !c.inFrame || !root) return;
        c.copyPixels[c.row] += pixels;
    }

    static Span cpuSpan(Stage stage, boolean root) {
        Capture c = active;
        if (!ENABLED || c == null || !c.inFrame || !root) return Span.NONE;
        return new Span(c, c.row, stage.ordinal(), null, System.nanoTime());
    }

    static Span span(Stage stage, boolean root) {
        Capture c = active;
        if (!ENABLED || c == null || !c.inFrame || !root) return Span.NONE;
        Pair pair = c.free.pollFirst();
        if (pair != null) GL33.glQueryCounter(pair.start, GL33.GL_TIMESTAMP);
        return new Span(c, c.row, stage.ordinal(), pair, System.nanoTime());
    }

    static final class Span implements AutoCloseable {
        private static final Span NONE = new Span(null, 0, 0, null, 0);
        private final Capture capture;
        private final int row, stage;
        private final Pair pair;
        private final long start;

        Span(Capture capture, int row, int stage, Pair pair, long start) {
            this.capture = capture; this.row = row; this.stage = stage; this.pair = pair; this.start = start;
        }

        @Override public void close() {
            if (capture == null) return;
            capture.cpu[row][stage] += System.nanoTime() - start;
            if (pair != null) {
                GL33.glQueryCounter(pair.end, GL33.GL_TIMESTAMP);
                pair.row = row; pair.stage = stage;
                capture.pending.addLast(pair);
            }
        }
    }

    private static final class Pair {
        final int start = GL15.glGenQueries(), end = GL15.glGenQueries();
        int row, stage;
        void delete() { GL15.glDeleteQueries(start); GL15.glDeleteQueries(end); }
    }

    /** Allocated/resolved only by the frame-locked fixture request; legacy captures allocate none of this. */
    private static final class FrameLock {
        private static final String HEADER = ",camera_x,camera_y,camera_z,camera_yaw,camera_pitch,view_signature,geometry_reused,frame_faces,section_blocks,fallback_entities,culled_faces,section_mesh_rebuilds,geometry_append_floats";
        private final boolean turn;
        private final ArrayDeque<?> rootFrames;
        private final Field cameraField, view, projection, reused, cacheable, enabled, faces, blocks, fallback, culled, batches;
        private final Sample[] samples = new Sample[FRAME_LOCKED_FRAMES];
        private final float[] matrix = new float[16];
        private Object bound;
        private Vec3 anchor;
        private int warmRow;
        private long builds;
        private String error;

        FrameLock(boolean turn) throws ReflectiveOperationException {
            this.turn = turn;
            rootFrames = (ArrayDeque<?>) field(SkyWindowRenderer.class, "FRAMES").get(null);
            Class<?> frame = Class.forName(SkyWindowRenderer.class.getName() + "$Frame");
            cameraField = field(frame, "camera"); view = field(frame, "view"); projection = field(frame, "projection");
            reused = field(frame, "geometryReused"); cacheable = field(frame, "geometryCacheable");
            enabled = field(frame, "renderSkybox"); faces = field(frame, "faces"); blocks = field(frame, "sectionBlockCount");
            fallback = field(frame, "fallbackEntities"); culled = field(frame, "culledFaces"); batches = field(frame, "batches");
        }

        private static Field field(Class<?> owner, String name) throws ReflectiveOperationException {
            Field field = owner.getDeclaredField(name);
            field.setAccessible(true);
            return field;
        }

        // Warm all headings before timing. Fixed mode then repeats yaw 0 for two cache-settling frames.
        boolean warming() { return warmRow < FRAME_LOCKED_FRAMES + (turn ? 0 : 2); }
        float warmYaw() { return warmRow < FRAME_LOCKED_FRAMES ? warmRow * .5f : 0f; }
        float sampleYaw(int row) { return turn ? row * .5f : 0f; }
        void fail(String message) { if (error == null) error = message; }

        Camera camera(float expectedYaw) {
            var mc = Minecraft.getInstance();
            Camera actual = mc.gameRenderer.mainCamera();
            if (anchor == null) anchor = actual.position();
            if (actual.entity() != mc.player || !anchor.equals(actual.position())
                    || Math.abs(Math.IEEEremainder(actual.yRot() - expectedYaw, 360)) > 1e-4 || actual.xRot() != 0f) {
                fail("Frame-lock pose drift: warm=" + warmRow + " expected yaw=" + expectedYaw
                        + " actual yaw/pitch=" + actual.yRot() + "/" + actual.xRot()
                        + " position=" + actual.position() + " anchor=" + anchor);
            }
            return actual;
        }

        void bind() {
            Object frame = rootFrames.peek();
            if (bound != null || frame == null) fail("Expected exactly one renderer root observation in the sample row");
            bound = frame;
        }

        void record(Capture capture) {
            int row = capture.row;
            Object frame = bound;
            bound = null;
            Camera actual = camera(sampleYaw(row));
            if (frame == null) {fail("Root renderer did not publish sample row " + row); return;}
            try {
                Vec3 position = (Vec3) cameraField.get(frame);
                int faceCount = faces.getInt(frame);
                boolean render = enabled.getBoolean(frame), cacheHit = reused.getBoolean(frame);
                int floats = 0;
                for (Object batch : ((Map<?, ?>) batches.get(frame)).values())
                    floats += ((SkyWindowRenderer.PositionBatch) batch).count;
                long currentBuilds = SkySectionGeometryCache.buildCount();
                long rebuilt = currentBuilds - builds;
                builds = currentBuilds;
                if (!actual.position().equals(position) || faceCount != capture.faces[row]
                        || capture.visible[row] != (render ? 1 : 0) || render != cacheable.getBoolean(frame)
                        || (cacheHit && capture.indexEntries[row] != 0) || floats != faceCount * 18 || rebuilt < 0) {
                    fail("Perf/root camera, branch, face or emitted buffer mismatch at row " + row);
                }
                long signature = hashMatrix((Matrix4fc) view.get(frame), 0xcbf29ce484222325L);
                signature = hashMatrix((Matrix4fc) projection.get(frame), signature);
                samples[row] = new Sample(position, actual.yRot(), actual.xRot(), signature, cacheHit, faceCount,
                        blocks.getInt(frame), fallback.getInt(frame), culled.getInt(frame), rebuilt, cacheHit ? 0 : floats);
            } catch (ReflectiveOperationException e) {fail("Cannot inspect production frame at row " + row + ": " + e);}
        }

        private long hashMatrix(Matrix4fc source, long hash) {
            source.get(matrix);
            for (float value : matrix) hash = (hash ^ Integer.toUnsignedLong(Float.floatToRawIntBits(value))) * 0x100000001b3L;
            return hash;
        }

        private record Sample(Vec3 camera, float yaw, float pitch, long signature, boolean reused, int faces,
                              int blocks, int fallback, int culled, long rebuilt, int appendFloats) {
            void appendTo(StringBuilder text) {
                text.append(',').append(camera.x).append(',').append(camera.y).append(',').append(camera.z)
                        .append(',').append(yaw).append(',').append(pitch).append(',').append(Long.toHexString(signature))
                        .append(',').append(reused ? 1 : 0).append(',').append(faces).append(',').append(blocks)
                        .append(',').append(fallback).append(',').append(culled).append(',').append(rebuilt).append(',').append(appendFloats);
            }
        }
    }

    private static final class Capture {
        final int frames;
        final FrameLock lock;
        final long[] interval, copyPixels;
        final int[] faces, visible, indexColumns, indexChunks, indexEntries, emptyChunkLookups;
        final int[] distanceCandidates, frustumRejected, frustumAccepted;
        final long[][] cpu, gpu;
        final ArrayDeque<Pair> free = new ArrayDeque<>(), pending = new ArrayDeque<>();
        int row, tail;
        long previous;
        boolean inFrame, aborted;
        Capture(int frames) { this(frames, null); }
        Capture(int frames, FrameLock lock) {
            this.frames = frames; this.lock = lock;
            interval = new long[frames]; copyPixels = new long[frames];
            faces = new int[frames]; visible = new int[frames];
            indexColumns = new int[frames]; indexChunks = new int[frames]; indexEntries = new int[frames];
            emptyChunkLookups = new int[frames]; distanceCandidates = new int[frames];
            frustumRejected = new int[frames]; frustumAccepted = new int[frames];
            java.util.Arrays.fill(faces, -1);
            java.util.Arrays.fill(visible, -1);
            cpu = new long[frames][STAGES.length]; gpu = new long[frames][STAGES.length];
            if (GL.getCapabilities().OpenGL33 || GL.getCapabilities().GL_ARB_timer_query)
                for (int i = 0; i < QUERY_PAIRS; i++) free.addLast(new Pair());
        }
        void deleteQueries() {
            for (Pair p : pending) p.delete();
            for (Pair p : free) p.delete();
        }
        void drain() {
            while (!pending.isEmpty()) {
                Pair p = pending.peekFirst();
                if (GL15.glGetQueryObjecti(p.end, GL15.GL_QUERY_RESULT_AVAILABLE) == 0) break;
                pending.removeFirst();
                gpu[p.row][p.stage] += GL33.glGetQueryObjectui64(p.end, GL15.GL_QUERY_RESULT)
                        - GL33.glGetQueryObjectui64(p.start, GL15.GL_QUERY_RESULT);
                free.addLast(p);
            }
        }
    }

    public static void save(Path path) throws IOException {
        Capture c = active;
        if (!done() || c.aborted) throw new IllegalStateException("Skybox performance capture did not complete");
        active = null;
        c.drain();
        c.deleteQueries();
        StringBuilder text = new StringBuilder("frame,frame_interval_ns,faces,render_enabled,copy_pixels,index_columns,index_chunks,index_entries,empty_chunk_lookups,distance_candidates,frustum_rejected,frustum_accepted");
        for (Stage stage : STAGES) text.append(',').append(stage).append("_CPU_ns,").append(stage).append("_GPU_ns");
        if (c.lock != null) text.append(FrameLock.HEADER);
        text.append('\n');
        for (int row = 0; row < c.frames; row++) {
            text.append(row).append(',').append(c.interval[row]).append(',').append(c.faces[row])
                    .append(',').append(c.visible[row]).append(',').append(c.copyPixels[row])
                    .append(',').append(c.indexColumns[row]).append(',').append(c.indexChunks[row])
                    .append(',').append(c.indexEntries[row]).append(',').append(c.emptyChunkLookups[row])
                    .append(',').append(c.distanceCandidates[row]).append(',').append(c.frustumRejected[row])
                    .append(',').append(c.frustumAccepted[row]);
            for (int i = 0; i < STAGES.length; i++) {
                text.append(',').append(c.cpu[row][i]).append(',');
                if (c.gpu[row][i] != 0) text.append(c.gpu[row][i]);
            }
            if (c.lock != null) c.lock.samples[row].appendTo(text);
            text.append('\n');
        }
        Files.createDirectories(path.toAbsolutePath().getParent());
        Files.writeString(path, text, StandardCharsets.UTF_8);
    }
}
