package dev.yg.skyboxblock.client.surface;

import java.util.Arrays;
import java.util.List;

/** Network-order-independent GUI feedback; no game or graphics dependencies. */
final class SurfaceFeedback {
    record Text(String fallback, List<Object> args) {}
    private boolean ready;
    private long generation, refreshId, refreshGeneration, pendingId, pendingGeneration, revision;
    private int surfaces;
    private Text current = new Text("", List.of());
    boolean ready() { return ready; }
    Text text() { return current; }
    void info(String fallback, Object... args) {
        generation++;
        current = new Text(fallback == null ? "" : fallback, List.copyOf(Arrays.asList(args)));
    }
    void document(long revision, int surfaces) {
        this.revision = revision; this.surfaces = surfaces;
        if (ready && pendingId == 0 && current.fallback().equals("Synchronized · revision %s · %s surfaces")) synced();
    }
    void refresh(long id) {
        if (id <= 0) throw new IllegalArgumentException("Positive refresh request required");
        ready = false; refreshId = id;
        info("Refreshing the surface document…"); refreshGeneration = generation;
    }
    boolean snapshot(long incomingRevision, long retainedRevision, int count) {
        if (incomingRevision < retainedRevision) return false;
        ready = true; revision = retainedRevision; surfaces = count;
        if (pendingId == 0) synced();
        return true;
    }
    private void synced() { info("Synchronized · revision %s · %s surfaces", revision, surfaces); }
    boolean refreshResult(long id, boolean success, String diagnostic) {
        if (id == 0 || id != refreshId) return false;
        refreshId = 0;
        // Only a validated snapshot marks ready. A late ACK never replaces newer UI feedback.
        if (!success && !ready) info("Refresh failed: %s", diagnostic);
        return true;
    }
    void request(long id) {
        if (id <= 0 || pendingId != 0) throw new IllegalStateException("One positive request at a time");
        pendingId = id; info("Working…"); pendingGeneration = generation;
    }
    void pendingMessage() {
        if(pendingId!=0){info("A surface request is still pending.");pendingGeneration=generation;}
    }
    boolean result(long id, boolean success, String diagnostic, long revision) {
        if (id == 0 || id != pendingId) return false;
        pendingId = 0; this.revision = revision;
        if (generation == pendingGeneration) {
            if (success) info("Completed · revision %s", revision);
            else info("Operation failed: %s", diagnostic);
        }
        return true;
    }
    void recover(String reason) {
        ready = false; refreshId = pendingId = 0; info(reason);
    }
    void unavailable() {
        ready = false; refreshId = pendingId = 0; info("This server has no surface editor channel.");
    }
    void reset() {
        ready = false; generation = refreshId = refreshGeneration = pendingId = pendingGeneration = revision = 0;
        surfaces = 0; current = new Text("", List.of());
    }
}
