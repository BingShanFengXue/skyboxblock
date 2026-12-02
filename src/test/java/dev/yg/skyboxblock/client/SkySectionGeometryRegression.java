package dev.yg.skyboxblock.client;

import java.util.Map;

/** Pure regression for section key precision, isolation, invalidation, and cache counters. */
public final class SkySectionGeometryRegression {
    private static int checks;
    public static void main(String[] args) {
        var key=SkySectionGeometryCache.SectionKey.atBlock(-1,31,-16);
        check(key.equals(new SkySectionGeometryCache.SectionKey(-1,1,-1)),"negative coordinates floor to sections");
        check(key.localX(-1)==15 && key.localY(31)==15 && key.localZ(-16)==0,"local coordinates retain 4-bit boundaries");
        check(SkySectionGeometryCache.SectionKey.local(Integer.MIN_VALUE)==0,"minimum integer local coordinate is exact");
        var cache=new SkySectionGeometryCache<String>(); Object worldA=new Object(),worldB=new Object();
        var a=SkySectionGeometryCache.SectionKey.atBlock(15,0,3);
        cache.put(worldA,a,new SkySectionGeometryCache.Mesh<>(Map.of("same",new float[]{15,0,3},"other",new float[]{15,1,3}),2,2));
        check(cache.get(worldA,a)!=null,"mesh hit in owning world");
        check(cache.get(worldB,a)==null,"worlds remain isolated");
        check(cache.get(worldA,new SkySectionGeometryCache.SectionKey(1,0,0))==null,"empty adjacent section misses");
        cache.invalidateBlock(worldA,15,0,3);
        check(cache.get(worldA,a)==null,"boundary block update invalidates its section");
        cache.put(worldA,a,new SkySectionGeometryCache.Mesh<>(Map.of("same",new float[]{15,0,3}),1,1));
        cache.put(worldA,new SkySectionGeometryCache.SectionKey(1,0,0),new SkySectionGeometryCache.Mesh<>(Map.of("other",new float[]{0,0,0}),1,1));
        cache.invalidateBlock(worldA,16,0,3);
        check(cache.get(worldA,a)==null && cache.get(worldA,new SkySectionGeometryCache.SectionKey(1,0,0))==null,
                "update on section edge dirties both sides");
        var counters=cache.counters();
        check(counters.hits()==1 && counters.rebuilds()==3 && counters.invalidations()==3,
                "hit, rebuild, and invalidation counters are deterministic");
        var projectedMesh=new SkySectionGeometryCache.Mesh<>(Map.of("same",new float[]{15.5f,32f,0f}),1,1);
        float first=projectedMesh.reproject(key,0,0,0).get("same")[0];
        float moved=projectedMesh.reproject(key,100,0,0).get("same")[0];
        check(first==-0.5f && moved==-100.5f,"section-local vertices are recompiled against the current camera");
        check(projectedMesh.vertices().get("same")[0]==15.5f,"reprojection does not mutate persistent CPU geometry");
        check(SkyWorldRenderer.effectiveViewDistance(12,true)==0 && SkyWorldRenderer.effectiveViewDistance(12,false)==12,
                "cached root/section mode suppresses BER traversal while fallback retains configured distance");
        var sharedSkinMeshes=new SkySectionGeometryCache.Mesh<>(Map.of("vanilla",new float[]{0,0,0},"panorama",new float[]{0,1,0}),2,0);
        check(sharedSkinMeshes.vertices().size()==2,"same-section vertices preserve distinct skin/material batches");
        var identity=new org.joml.Matrix4f();
        check(SkyWindowCull.outsideSidePlanesAabb(3,-1,-1,4,1,1,0,0,0,identity),"section AABB fully outside a side plane is rejected");
        check(!SkyWindowCull.outsideSidePlanesAabb(0,-1,-1,2,1,1,0,0,0,identity),"intersecting AABB remains visible conservatively");
        check(!SkyWindowCull.outsideSidePlanesAabb(3,-1,-1,4,1,1,0,0,0,new org.joml.Matrix4f().m00(Float.NaN)),
                "non-finite matrix fails open");
        var index=new dev.yg.skyboxblock.SkyBlockSectionIndex<Object>();Object memberA=new Object(),memberB=new Object();
        var handle=index.add(worldA,15,0,3,memberA);index.add(worldA,14,0,3,memberB);
        index.add(worldB,15,0,3,new Object());
        check(index.near(worldA,15,3,0).equals(java.util.Set.of(a)),"membership index enumerates occupied sections only and isolates worlds");
        check(index.members(worldA,a).size()==2,"dirty section rebuild receives only its indexed members");
        index.remove(handle);
        check(index.members(worldA,a).equals(java.util.List.of(memberB)),"removing one entity preserves section membership");
        System.out.println("SkySectionGeometryRegression: "+checks+" checks passed");
    }
    private static void check(boolean condition,String message) { checks++; if(!condition)throw new AssertionError(message); }
}
