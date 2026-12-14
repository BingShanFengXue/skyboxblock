package dev.yg.skyboxblock.client.surface;

import dev.yg.skyboxblock.surface.network.SurfaceWire;

/** One ordered transfer at a time; a transfer ID gap alone does not imply lost document revisions. */
final class SurfaceTransfers {
    private long newest;
    private StringBuilder document;
    private int next, total, bytes;
    private long deadline;

    String accept(long id, int index, int count, String data, long now) {
        if (id <= 0) throw invalid();
        if (id < newest || id == newest && document == null) return null;
        if (count < 1 || count > SurfaceWire.MAX_CHUNKS || index < 0 || index >= count
                || data.isEmpty() || data.length() > SurfaceWire.MAX_CHUNK_CHARS) throw invalid();
        if (id > newest) {
            if (document != null) { newest = id; throw invalid(); }
            newest = id;
            if (index != 0) throw invalid();
            document = new StringBuilder(data.length());
            next = bytes = 0;
            total = count;
            deadline = now + 8_000_000_000L;
        }
        if (now >= deadline || index != next || count != total) throw invalid();
        int size;
        try { size = SurfaceWire.utf8Length(data); }
        catch (IllegalArgumentException malformed) { throw invalid(); }
        if (size > SurfaceWire.MAX_TRANSFER_BYTES - bytes) throw invalid();
        bytes += size;
        document.append(data);
        if (++next < total) return null;
        String result = document.toString();
        document = null;
        return result;
    }

    boolean expire(long now) {
        if (document == null || now < deadline) return false;
        document = null;
        return true;
    }

    void clear() { newest = 0; document = null; }

    private IllegalArgumentException invalid() {
        document = null;
        return new IllegalArgumentException("Invalid or incomplete surface transfer.");
    }
}
