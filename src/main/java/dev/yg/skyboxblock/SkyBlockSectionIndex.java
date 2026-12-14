package dev.yg.skyboxblock;

import dev.yg.skyboxblock.client.SkySectionGeometryCache;
import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.Map;
import java.util.NavigableMap;
import java.util.TreeMap;
import java.util.Set;
import java.util.WeakHashMap;

/** Weak per-world/section entity membership index; section queries never visit entities. */
public final class SkyBlockSectionIndex<T> {
    public static final class Handle<T> {
        private final WeakReference<Object> world;
        private final WeakReference<T> entity;
        private final SkySectionGeometryCache.SectionKey section;
        private Handle(Object world,T entity,SkySectionGeometryCache.SectionKey section) {
            this.world=new WeakReference<>(world);this.entity=new WeakReference<>(entity);this.section=section;
        }
    }
    private static final class World<T> {
        final Map<SkySectionGeometryCache.SectionKey,ArrayList<Handle<T>>> sections=new HashMap<>();
        final NavigableMap<Integer,NavigableMap<Integer,Set<SkySectionGeometryCache.SectionKey>>> columns=new TreeMap<>();
        ArrayList<Handle<T>> addSection(SkySectionGeometryCache.SectionKey key) {
            columns.computeIfAbsent(key.x(),x->new TreeMap<>()).computeIfAbsent(key.z(),z->new HashSet<>()).add(key);
            return new ArrayList<>();
        }
        void removeSection(SkySectionGeometryCache.SectionKey key) {
            sections.remove(key);
            var row=columns.get(key.x());
            var stack=row.get(key.z());
            stack.remove(key);
            if(stack.isEmpty())row.remove(key.z());
            if(row.isEmpty())columns.remove(key.x());
        }
    }
    private final WeakHashMap<Object,World<T>> worlds=new WeakHashMap<>();
    public synchronized Handle<T> add(Object world,int x,int y,int z,T entity) {
        if(world==null||entity==null)return null;
        var key=SkySectionGeometryCache.SectionKey.atBlock(x,y,z);
        Handle<T> handle=new Handle<>(world,entity,key);
        var indexed=worlds.computeIfAbsent(world,w->new World<>());
        indexed.sections.computeIfAbsent(key,indexed::addSection).add(handle);
        return handle;
    }
    public synchronized void remove(Handle<T> handle) {
        if(handle==null)return;
        Object world=handle.world.get();if(world==null)return;
        World<T> indexed=worlds.get(world);
        if(indexed==null)return;
        ArrayList<Handle<T>> members=indexed.sections.get(handle.section);if(members==null)return;
        members.remove(handle);if(members.isEmpty())indexed.removeSection(handle.section);
        if(indexed.sections.isEmpty())worlds.remove(world);
    }
    /** Enumerate occupied section keys, not block entities. */
    public synchronized Set<SkySectionGeometryCache.SectionKey> near(Object world,double x,double z,double radius) {
        if(world==null || !Double.isFinite(x) || !Double.isFinite(z) || !Double.isFinite(radius) || radius<0)
            return Set.of();
        World<T> indexed=worlds.get(world);
        if(indexed==null)return Set.of();
        int minX=(int)Math.floor((x-radius)/16d),maxX=(int)Math.floor((x+radius)/16d);
        int minZ=(int)Math.floor((z-radius)/16d),maxZ=(int)Math.floor((z+radius)/16d);
        Set<SkySectionGeometryCache.SectionKey> result=new HashSet<>();
        for(var row:indexed.columns.subMap(minX,true,maxX,true).values())
            for(var stack:row.subMap(minZ,true,maxZ,true).values())result.addAll(stack);
        return Set.copyOf(result);
    }
    /** Materialize live members only when a dirty mesh must be rebuilt. */
    public synchronized java.util.List<T> members(Object world,SkySectionGeometryCache.SectionKey key) {
        World<T> indexed=worlds.get(world);
        if(indexed==null)return java.util.List.of();
        ArrayList<Handle<T>> handles=indexed.sections.get(key);if(handles==null)return java.util.List.of();
        ArrayList<T> result=new ArrayList<>();
        Iterator<Handle<T>> it=handles.iterator();while(it.hasNext()) {
            Handle<T> handle=it.next();T entity=handle.entity.get();
            if(entity==null||handle.world.get()!=world)it.remove();else result.add(entity);
        }
        if(handles.isEmpty())indexed.removeSection(key);
        if(indexed.sections.isEmpty())worlds.remove(world);
        return java.util.List.copyOf(result);
    }
}
