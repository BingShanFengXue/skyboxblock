package dev.yg.skyboxblock.client;

import java.lang.ref.WeakReference;
import java.util.HashMap;
import java.util.Map;
import java.util.WeakHashMap;

/** Camera-independent CPU geometry indexed by world and 16x16x16 section. */
public final class SkySectionGeometryCache<S> {
    public record SectionKey(int x, int y, int z) {
        public static SectionKey atBlock(int x, int y, int z) { return new SectionKey(x >> 4, y >> 4, z >> 4); }
        public int localX(int x) { return x & 15; }
        public int localY(int y) { return y & 15; }
        public int localZ(int z) { return z & 15; }
        public static int local(int coordinate) { return coordinate & 15; }
    }
    /** Float triples use section-local coordinates; faces are grouped by skin/material. */
    public static final class Mesh<S> {
        public record BlockRange<S>(long position,S skin,int start,int end) { }
        private final Map<S, float[]> vertices;
        private final int blocks, faces;
        private final java.util.List<BlockRange<S>> ranges;
        public Mesh(Map<S, float[]> vertices, int blocks, int faces) { this(vertices,blocks,faces,java.util.List.of()); }
        public Mesh(Map<S, float[]> vertices, int blocks, int faces,java.util.List<BlockRange<S>> ranges) {
            if (blocks < 0 || faces < 0) throw new IllegalArgumentException("negative mesh counts");
            Map<S,float[]> copy = new HashMap<>();
            vertices.forEach((skin, data) -> {
                if (data.length % 3 != 0) throw new IllegalArgumentException("vertices must be xyz triples");
                copy.put(skin, data.clone());
            });
            this.vertices = Map.copyOf(copy); this.blocks = blocks; this.faces = faces;
            this.ranges=java.util.List.copyOf(ranges);
        }
        public Map<S,float[]> vertices() {
            Map<S,float[]> copy=new HashMap<>();vertices.forEach((skin,data)->copy.put(skin,data.clone()));return Map.copyOf(copy);
        }
        public void forEachVertices(java.util.function.BiConsumer<? super S,? super float[]> visitor) { vertices.forEach(visitor); }
        float[] vertexDataReadOnly(S skin) { return vertices.get(skin); }
        public java.util.List<BlockRange<S>> ranges() { return ranges; }
        public int blocks() { return blocks; }
        public int faces() { return faces; }
        public Map<S,float[]> reproject(SectionKey key,double cameraX,double cameraY,double cameraZ) {
            Map<S,float[]> result=new HashMap<>();
            int ox=key.x()<<4,oy=key.y()<<4,oz=key.z()<<4;
            vertices.forEach((skin,data)->{
                float[] transformed=new float[data.length];
                for(int i=0;i<data.length;i+=3) {
                    int bx=(int)Math.floor(data[i]),by=(int)Math.floor(data[i+1]),bz=(int)Math.floor(data[i+2]);
                    transformed[i]=SkyRenderMath.relativeGridVertex(ox+bx,data[i]-bx,cameraX);
                    transformed[i+1]=SkyRenderMath.relativeGridVertex(oy+by,data[i+1]-by,cameraY);
                    transformed[i+2]=SkyRenderMath.relativeGridVertex(oz+bz,data[i+2]-bz,cameraZ);
                }
                result.put(skin,transformed);
            });
            return Map.copyOf(result);
        }
    }
    private static final class Entry<S> {
        final WeakReference<Object> world;
        final SectionKey key;
        Mesh<S> mesh;
        Entry(Object world, SectionKey key) { this.world = new WeakReference<>(world); this.key = key; }
    }
    private final WeakHashMap<Object, Map<SectionKey,Entry<S>>> worlds = new WeakHashMap<>();
    private long hits, rebuilds, invalidations;
    public record Counters(long hits, long rebuilds, long invalidations) {}

    public synchronized Mesh<S> get(Object world, SectionKey key) {
        if (world == null) return null;
        Map<SectionKey,Entry<S>> sections=worlds.get(world);
        Entry<S> entry=sections==null?null:sections.get(key);
        if(entry==null || entry.world.get()!=world || entry.mesh==null)return null;
        hits++; return entry.mesh;
    }
    public synchronized void put(Object world, SectionKey key, Mesh<S> mesh) {
        if(world==null || key==null || mesh==null)throw new NullPointerException();
        worlds.computeIfAbsent(world,ignored->new HashMap<>()).computeIfAbsent(key,k->new Entry<>(world,k)).mesh=mesh;
        rebuilds++;
    }
    public synchronized void invalidateSection(Object world, SectionKey key) {
        Map<SectionKey,Entry<S>> sections=worlds.get(world); Entry<S> entry=sections==null?null:sections.get(key);
        if(entry!=null && entry.mesh!=null) { entry.mesh=null; invalidations++; }
    }
    /** Dirty the containing section, and its neighbor only when the changed block lies on a seam. */
    public synchronized void invalidateBlock(Object world,int x,int y,int z) {
        SectionKey key=SectionKey.atBlock(x,y,z); invalidateSection(world,key);
        if((x&15)==0)invalidateSection(world,new SectionKey(key.x-1,key.y,key.z));
        if((x&15)==15)invalidateSection(world,new SectionKey(key.x+1,key.y,key.z));
        if((y&15)==0)invalidateSection(world,new SectionKey(key.x,key.y-1,key.z));
        if((y&15)==15)invalidateSection(world,new SectionKey(key.x,key.y+1,key.z));
        if((z&15)==0)invalidateSection(world,new SectionKey(key.x,key.y,key.z-1));
        if((z&15)==15)invalidateSection(world,new SectionKey(key.x,key.y,key.z+1));
    }
    /** Chunk topology/availability can alter every boundary section in the surrounding 3x3 chunks. */
    public synchronized void invalidateChunk(Object world,int chunkX,int chunkZ) {
        if(world==null)return;
        Map<SectionKey,Entry<S>> sections=worlds.get(world); if(sections==null)return;
        for(Entry<S> entry:sections.values()) if(entry.key.x>=chunkX-1 && entry.key.x<=chunkX+1
                && entry.key.z>=chunkZ-1 && entry.key.z<=chunkZ+1 && entry.mesh!=null) {
            entry.mesh=null; invalidations++;
        }
    }
    public synchronized Counters counters() { return new Counters(hits,rebuilds,invalidations); }
}
