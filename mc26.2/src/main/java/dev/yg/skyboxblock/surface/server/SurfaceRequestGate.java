package dev.yg.skyboxblock.surface.server;

/** Single live connection's replay and rate state, accessed only on the server thread. */
final class SurfaceRequestGate {
    private static final long REFILL_NANOS = 250_000_000L;
    private static final long SNAPSHOT_INTERVAL_NANOS = 1_000_000_000L;
    private static final int BURST = 8;
    private long lastId;
    private long lastRefill;
    private int tokens = BURST;
    private boolean hasSnapshot;
    private long lastSnapshot;

    SurfaceRequestGate(long now) { lastRefill = now; }

    String admit(long id, long now) {
        if (id <= 0 || id <= lastId) return "Surface request ID is stale or invalid";
        lastId = id;
        long refill = (now - lastRefill) / REFILL_NANOS;
        if (refill > 0) {
            if (refill >= BURST) tokens = BURST;
            else tokens = Math.min(BURST, tokens + (int) refill);
            lastRefill += refill * REFILL_NANOS;
        }
        if (tokens == 0) return "Surface requests are rate limited; retry shortly";
        tokens--;
        return null;
    }

    boolean canResync(long now) {
        return !hasSnapshot || now - lastSnapshot >= SNAPSHOT_INTERVAL_NANOS;
    }

    void onSnapshot(long now) {
        hasSnapshot = true;
        lastSnapshot = now;
    }
}
