package dev.yg.skyboxblock.client;

/** Shared invalidation bridge used by world/chunk hooks and render collection. */
public final class SkySectionCacheAccess {
    private static final SkySectionGeometryCache<dev.yg.skyboxblock.SkySkin> CACHE = new SkySectionGeometryCache<>();
    private SkySectionCacheAccess() {}
    public static SkySectionGeometryCache<dev.yg.skyboxblock.SkySkin> cache() { return CACHE; }
    public static void invalidateBlock(Object level,int x,int y,int z) { CACHE.invalidateBlock(level,x,y,z); }
    public static void invalidateChunk(Object level,int chunkX,int chunkZ) { CACHE.invalidateChunk(level,chunkX,chunkZ); }
}
