package dev.yg.skyboxblock.client;

import dev.yg.skyboxblock.SkySkin;

import java.util.*;
import java.util.function.Supplier;

/** Camera-independent CPU meshes grouped by world identity and 16x16x16 section. */
public final class SkySectionGeometryCache {
    static final int SECTION_SIZE = 16;
    private static final Map<Object, WorldMeshes> WORLDS = new WeakHashMap<>();
    private static long builds;

    private SkySectionGeometryCache() { }

    /** One skin's packed XYZ vertices in section-local block coordinates. */
    static final class Mesh {
        private final LinkedHashMap<SkySkin, float[]> bySkin;
        private final LinkedHashMap<SkySkin, Integer> counts;
        private final int blockCount;
        private final List<BlockSlice> blocks;
        Mesh(LinkedHashMap<SkySkin, float[]> bySkin, LinkedHashMap<SkySkin, Integer> counts) {
            this(bySkin,counts,0,List.of());
        }
        Mesh(LinkedHashMap<SkySkin, float[]> bySkin, LinkedHashMap<SkySkin, Integer> counts,int blockCount,List<BlockSlice> blocks) {
            this.bySkin = bySkin;
            this.counts = counts;
            this.blockCount=blockCount;
            this.blocks=List.copyOf(blocks);
        }
        int blockCount(){return blockCount;}
        List<BlockSlice> blocks(){return blocks;}
        /** Arrays are borrowed immutable-by-contract; render path reads and transforms them directly. */
        Map<SkySkin, float[]> vertices() { return Collections.unmodifiableMap(bySkin); }
        int vertexCount(SkySkin skin) { return counts.getOrDefault(skin, 0); }
        boolean isEmpty() { return counts.isEmpty(); }
    }
    record BlockSlice(SkySkin skin,int x,int y,int z,int offset,int length) { }
    static final class Builder {
        private final LinkedHashMap<SkySkin, FloatList> positions = new LinkedHashMap<>();
        private final ArrayList<BlockSlice> blocks=new ArrayList<>();
        private int blockCount;
        void addBlock(){blockCount++;}
        void addBlock(SkySkin skin,int x,int y,int z,float[] source,int offset,int length) {
            FloatList list=positions.computeIfAbsent(skin,ignored->new FloatList());
            int start=list.size;
            list.add(source,offset,length);
            blocks.add(new BlockSlice(skin,x,y,z,start,length));
            blockCount++;
        }
        void add(SkySkin skin, float[] source, int offset, int length) {
            positions.computeIfAbsent(skin, ignored -> new FloatList()).add(source, offset, length);
        }
        Mesh finish() {
            LinkedHashMap<SkySkin, float[]> vertices = new LinkedHashMap<>();
            LinkedHashMap<SkySkin, Integer> counts = new LinkedHashMap<>();
            positions.forEach((skin, list) -> {
                if (list.size == 0) return;
                vertices.put(skin, Arrays.copyOf(list.data, list.size));
                counts.put(skin, list.size / 3);
            });
            return new Mesh(vertices, counts,blockCount,blocks);
        }
    }
    private static final class FloatList {
        float[] data = new float[128]; int size;
        void add(float[] source, int offset, int length) {
            if (size + length > data.length) data = Arrays.copyOf(data, Math.max(size + length, data.length * 2));
            System.arraycopy(source, offset, data, size, length); size += length;
        }
    }
    private static final class WorldMeshes {
        final Map<Long, Entry> entries = new HashMap<>();
        final Map<Long, Long> revisions = new HashMap<>();
        final Map<Long, ArrayList<java.lang.ref.WeakReference<dev.yg.skyboxblock.SkyBlockEntity>>> members = new HashMap<>();
        final TreeMap<Integer,TreeMap<Integer,TreeMap<Integer,Long>>> occupied = new TreeMap<>();
        long revision(long key) { return revisions.getOrDefault(key, 0L); }
        void invalidate(long key) {
            entries.remove(key);
            revisions.put(key, revision(key) + 1);
        }
        void register(int x,int y,int z,dev.yg.skyboxblock.SkyBlockEntity entity) {
            long key=sectionKey(x,y,z);
            ArrayList<java.lang.ref.WeakReference<dev.yg.skyboxblock.SkyBlockEntity>> list=members.computeIfAbsent(key,ignored->new ArrayList<>());
            list.removeIf(ref->ref.get()==null||ref.get()==entity);
            list.add(new java.lang.ref.WeakReference<>(entity));
            occupied.computeIfAbsent(x>>4,ignored->new TreeMap<>()).computeIfAbsent(z>>4,ignored->new TreeMap<>()).put(y>>4,key);
            invalidate(key);
        }
        void remove(int x,int y,int z,dev.yg.skyboxblock.SkyBlockEntity entity) {
            long key=sectionKey(x,y,z);
            ArrayList<java.lang.ref.WeakReference<dev.yg.skyboxblock.SkyBlockEntity>> list=members.get(key);
            if(list==null)return;
            list.removeIf(ref->ref.get()==null||ref.get()==entity);
            invalidate(key);
            if(list.isEmpty()) {
                members.remove(key);
                TreeMap<Integer,TreeMap<Integer,Long>> column=occupied.get(x>>4);
                if(column!=null){TreeMap<Integer,Long> row=column.get(z>>4);if(row!=null){row.remove(y>>4);if(row.isEmpty())column.remove(z>>4);}if(column.isEmpty())occupied.remove(x>>4);}
            }
        }
        void invalidateChunk(int chunkX,int chunkZ) {
            invalidateColumn(chunkX,chunkZ);
            invalidateColumn(chunkX-1,chunkZ);
            invalidateColumn(chunkX+1,chunkZ);
            invalidateColumn(chunkX,chunkZ-1);
            invalidateColumn(chunkX,chunkZ+1);
        }
        private void invalidateColumn(int sectionX,int sectionZ) {
            TreeMap<Integer,TreeMap<Integer,Long>> column=occupied.get(sectionX);
            if(column==null)return;
            TreeMap<Integer,Long> row=column.get(sectionZ);
            if(row==null)return;
            for(long key:new ArrayList<>(row.values()))invalidate(key);
        }
        List<dev.yg.skyboxblock.SkyBlockEntity> liveMembers(long key) {
            ArrayList<dev.yg.skyboxblock.SkyBlockEntity> out=new ArrayList<>();
            ArrayList<java.lang.ref.WeakReference<dev.yg.skyboxblock.SkyBlockEntity>> refs=members.get(key);
            if(refs!=null)refs.removeIf(ref->{var entity=ref.get();if(entity==null)return true;out.add(entity);return false;});
            return out;
        }
        List<Long> query(int minX,int maxX,int minY,int maxY,int minZ,int maxZ) {
            ArrayList<Long> out=new ArrayList<>();
            var xs=occupied.subMap(minX,true,maxX,true);
            for(var x:xs.values())for(var z:x.subMap(minZ,true,maxZ,true).values())
                out.addAll(z.subMap(minY,true,maxY,true).values());
            return out;
        }
    }
    private record Entry(long signature, long revision, Mesh mesh) { }

    public static void registerEntity(Object world,dev.yg.skyboxblock.SkyBlockEntity entity) {
        synchronized(WORLDS){WORLDS.computeIfAbsent(world,ignored->new WorldMeshes()).register(entity.getBlockPos().getX(),entity.getBlockPos().getY(),entity.getBlockPos().getZ(),entity);}
    }
    public static void unregisterEntity(Object world,dev.yg.skyboxblock.SkyBlockEntity entity) {
        synchronized(WORLDS){WorldMeshes state=WORLDS.get(world);if(state!=null)state.remove(entity.getBlockPos().getX(),entity.getBlockPos().getY(),entity.getBlockPos().getZ(),entity);}
    }
    static List<Long> querySections(Object world,double x,double y,double z,int distance) {
        synchronized(WORLDS){WorldMeshes state=WORLDS.get(world);if(state==null)return List.of();
            int minX=((int)Math.floor(x-distance))>>4,maxX=((int)Math.floor(x+distance))>>4;
            int minY=((int)Math.floor(y-distance))>>4,maxY=((int)Math.floor(y+distance))>>4;
            int minZ=((int)Math.floor(z-distance))>>4,maxZ=((int)Math.floor(z+distance))>>4;
            return state.query(minX,maxX,minY,maxY,minZ,maxZ);}
    }
    static List<dev.yg.skyboxblock.SkyBlockEntity> sectionMembers(Object world,long sectionKey) {
        synchronized(WORLDS){WorldMeshes state=WORLDS.get(world);return state==null?List.of():state.liveMembers(sectionKey);}
    }
    /** Build only invalid sections; clean hits avoid snapshotting weak entity members. */
    static Mesh getOrBuildIndexed(Object world,long sectionKey,long ignoredGlobalEpoch,
                                  java.util.function.Function<List<dev.yg.skyboxblock.SkyBlockEntity>,Mesh> factory) {
        long revision;
        List<dev.yg.skyboxblock.SkyBlockEntity> snapshot;
        synchronized(WORLDS) {
            WorldMeshes state=WORLDS.get(world);
            if(state==null)return new Mesh(new LinkedHashMap<>(),new LinkedHashMap<>());
            revision=state.revision(sectionKey);
            Entry found=state.entries.get(sectionKey);
            if(found!=null&&found.revision==revision)return found.mesh;
            snapshot=state.liveMembers(sectionKey);
        }
        Mesh built=Objects.requireNonNull(factory.apply(snapshot));
        synchronized(WORLDS) {
            WorldMeshes state=WORLDS.get(world);
            if(state==null)return built;
            if(state.revision(sectionKey)!=revision)return built;
            Entry current=state.entries.get(sectionKey);
            if(current!=null&&current.revision==revision)return current.mesh;
            state.entries.put(sectionKey,new Entry(Long.MIN_VALUE,revision,built));builds++;
            return built;
        }
    }
    static Mesh getOrBuild(Object world, long sectionKey, long signature, long ignoredGlobalEpoch,
                           Supplier<Mesh> factory) {
        long revision;
        synchronized (WORLDS) {
            WorldMeshes state = WORLDS.computeIfAbsent(world, ignored -> new WorldMeshes());
            revision = state.revision(sectionKey);
            Entry found = state.entries.get(sectionKey);
            if (found != null && found.signature == signature && found.revision == revision) return found.mesh;
        }
        // Building is deliberately outside the global weak-map lock; caller is the client render thread.
        Mesh built = Objects.requireNonNull(factory.get());
        synchronized (WORLDS) {
            WorldMeshes state = WORLDS.get(world);
            if (state == null) return built;
            long currentRevision = state.revision(sectionKey);
            if (currentRevision != revision) return built; // raced with a local invalidation; next frame rebuilds.
            Entry current = state.entries.get(sectionKey);
            if (current != null && current.signature == signature && current.revision == revision) return current.mesh;
            state.entries.put(sectionKey, new Entry(signature, revision, built));
            builds++;
            return built;
        }
    }
    static void invalidate(Object world, long sectionKey) {
        synchronized (WORLDS) {
            WorldMeshes state = WORLDS.get(world);
            if (state != null) state.invalidate(sectionKey);
        }
    }
    public static void invalidateChunk(Object world,int chunkX,int chunkZ) {
        synchronized(WORLDS){WorldMeshes state=WORLDS.get(world);if(state!=null)state.invalidateChunk(chunkX,chunkZ);}
    }
    public static void invalidateAround(Object world, int x, int y, int z) {
        invalidate(world, sectionKey(x,y,z));
        if ((x & 15) == 0) invalidate(world, sectionKey(x-1,y,z));
        if ((x & 15) == 15) invalidate(world, sectionKey(x+1,y,z));
        if ((y & 15) == 0) invalidate(world, sectionKey(x,y-1,z));
        if ((y & 15) == 15) invalidate(world, sectionKey(x,y+1,z));
        if ((z & 15) == 0) invalidate(world, sectionKey(x,y,z-1));
        if ((z & 15) == 15) invalidate(world, sectionKey(x,y,z+1));
    }
    static void invalidateWorld(Object world) { synchronized (WORLDS) { WORLDS.remove(world); } }
    static long buildCount() { synchronized (WORLDS) { return builds; } }
    static int sectionCount(Object world) {
        synchronized (WORLDS) { WorldMeshes state=WORLDS.get(world); return state==null?0:state.entries.size(); }
    }
    static long sectionKey(int x, int y, int z) {
        return ((long)(x >> 4) & 0x3fffffL) << 42 | ((long)(z >> 4) & 0x3fffffL) << 20
                | ((long)(y >> 4) & 0xfffffL);
    }
    static int localX(int x) { return x & 15; }
    static int localY(int y) { return y & 15; }
    static int localZ(int z) { return z & 15; }
    static long signature(long current, long value) { return (current ^ value) * 0x100000001b3L; }
}
