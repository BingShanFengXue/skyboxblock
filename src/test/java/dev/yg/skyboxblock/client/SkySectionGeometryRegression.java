package dev.yg.skyboxblock.client;

import dev.yg.skyboxblock.SkySkin;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Headless regression for section geometry, cache behavior, and production vertex appends. */
public final class SkySectionGeometryRegression {
    private static int checks;
    public static void main(String[] args) throws Exception {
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
        vertexWriterBits();
        productionAppend();
        productionWiring();
        System.out.println("SkySectionGeometryRegression: "+checks+" checks passed");
    }

    private static void vertexWriterBits() {
        float[] source=new float[3*19];
        for(int p=0;p<=16;p++) {
            source[3+p*3]=p; source[4+p*3]=16-p; source[5+p*3]=(p+8)%17;
        }
        int[][] origins={{0,0,0},{-32,16,-16},{29_999_984,-64,-29_999_984},
                {Integer.MIN_VALUE,Integer.MAX_VALUE-31,-16}};
        for(int[] origin:origins) {
            Vec3 camera=new Vec3(origin[0]-.125,origin[1]+.333333333333,origin[2]+15.9375);
            float[] expected=new float[57],actual=new float[57];
            Arrays.fill(expected,-123.5f); Arrays.fill(actual,-123.5f);
            int end=SkySectionVertexWriter.appendRelative(source,3,54,actual,3,origin[0],origin[1],origin[2],camera.x,camera.y,camera.z);
            check(end==54,"append returns the post-range cursor");
            oldAppend(expected,3,source,3,54,origin[0],origin[1],origin[2],camera);
            checkBits(expected,actual,"0..16 endpoints, offset and untouched sentinels");
            check(SkySectionVertexWriter.appendRelative(source,3,3,actual,end,origin[0],origin[1],origin[2],camera.x,camera.y,camera.z)==end,
                    "empty range leaves the output cursor unchanged");
            checkBits(expected,actual,"empty range leaves the output untouched");
        }
        float[] left=new float[3],right=new float[3];
        Vec3 seamCamera=new Vec3(-16.123456789,15.875,29_999_999.625);
        SkySectionVertexWriter.appendRelative(new float[]{16,16,16},0,3,left,0,-32,0,29_999_984,seamCamera.x,seamCamera.y,seamCamera.z);
        SkySectionVertexWriter.appendRelative(new float[]{0,0,0},0,3,right,0,-16,16,30_000_000,seamCamera.x,seamCamera.y,seamCamera.z);
        checkBits(left,right,"neighboring section endpoints share exact bits on all axes");
    }

    private static void productionAppend() throws Exception {
        SkySkin vanilla=new SkySkin("regression:vanilla",0,null,0), panorama=new SkySkin("regression:panorama",3,null,1);
        var key=new SkySectionGeometryCache.SectionKey(-1,1,2);
        Vec3 camera=new Vec3(-15.9375,16.125,33.333333333333);
        int aRange=54,bRange=18,aCount=20;
        float[] a=new float[aCount*aRange],b=new float[bRange];
        for(int i=0;i<a.length;i++)a[i]=i%17;
        for(int i=0;i<b.length;i++)b[i]=(16-i%17);
        var ranges=new ArrayList<SkySectionGeometryCache.Mesh.BlockRange<SkySkin>>();
        var first=new SkySectionGeometryCache.Mesh.BlockRange<>(new BlockPos(-16,16,32).asLong(),vanilla,0,aRange);
        ranges.add(first);
        ranges.add(new SkySectionGeometryCache.Mesh.BlockRange<>(new BlockPos(-16,16,33).asLong(),panorama,0,bRange));
        ranges.add(new SkySectionGeometryCache.Mesh.BlockRange<>(new BlockPos(-15,16,33).asLong(),panorama,bRange,bRange));
        ranges.add(first); // Actual renderer must still deduplicate the first position.
        for(int i=1;i<aCount;i++) ranges.add(new SkySectionGeometryCache.Mesh.BlockRange<>(
                new BlockPos(-16+i%16,16+i/16,32).asLong(),vanilla,i*aRange,(i+1)*aRange));
        int blocks=aCount+2, faces=(a.length+b.length)/18;
        var mesh=new SkySectionGeometryCache.Mesh<>(Map.of(panorama,b,vanilla,a),blocks,faces,ranges);
        float[] expectedA=new float[a.length],expectedB=new float[b.length],combined=new float[a.length+b.length];
        oldAppend(expectedA,0,a,0,a.length,-16,16,32,camera);
        oldAppend(expectedB,0,b,0,b.length,-16,16,32,camera);
        oldAppend(combined,0,a,0,aRange,-16,16,32,camera);
        oldAppend(combined,aRange,b,0,b.length,-16,16,32,camera);
        oldAppend(combined,aRange+b.length,a,aRange,a.length,-16,16,32,camera);

        var append=SkyWorldRenderer.class.getDeclaredMethod("appendSectionMesh",SkyWorldRenderer.Frame.class,
                SkySectionGeometryCache.SectionKey.class,SkySectionGeometryCache.Mesh.class,Matrix4f.class);
        append.setAccessible(true);
        for(boolean keepCombined:List.of(false,true)) {
            var frame=testFrame();
            var materials=new LinkedHashMap<SkySkin,SkyWorldRenderer.MaterialBatch>();
            var seen=new LongOpenHashSet();
            frameField("camera").set(frame,camera);
            frameField("renderDistance").setInt(frame,128);
            frameField("viewSlot").setInt(frame,keepCombined?1:0);
            frameField("materials").set(frame,materials);
            frameField("seen").set(frame,seen);
            frameField("keepCombinedVertices").setBoolean(frame,keepCombined);
            if(keepCombined)frameField("vertices").set(frame,new float[1]);
            int accepted=(int)append.invoke(null,frame,key,mesh,null);
            check(accepted==blocks && seen.size()==blocks,"production accepts empty ranges and rejects duplicate positions");
            check(frame.floatCount==combined.length && frame.culledFaces==blocks*6-faces,"production float and culled-face totals");
            check(frameField("usesVanillaCanvas").getBoolean(frame),"vanilla skin still requests the canvas");
            check(new ArrayList<>(materials.keySet()).equals(List.of(vanilla,panorama)),"production material insertion order");
            var aBatch=materials.get(vanilla); var bBatch=materials.get(panorama);
            check(aBatch.count==a.length && aBatch.vertices.length>1024 && bBatch.count==b.length,"production grows material batch and preserves independent offsets");
            checkBits(expectedA,Arrays.copyOf(aBatch.vertices,aBatch.count),"production first material");
            checkBits(expectedB,Arrays.copyOf(bBatch.vertices,bBatch.count),"production second material");
            float[] actual=(float[])frameField("vertices").get(frame);
            if(keepCombined)checkBits(combined,Arrays.copyOf(actual,frame.floatCount),"production grows and copies combined ranges in submission order");
            else check(actual==null,"production leaves combined array absent when disabled");
        }
    }

    private static SkyWorldRenderer.Frame testFrame() throws Exception {
        // The real Frame constructor takes a live renderer and level. Supply only the CPU append fields in this headless test.
        Class<?> unsafe=Class.forName("sun.misc.Unsafe");
        var singleton=unsafe.getDeclaredField("theUnsafe"); singleton.setAccessible(true);
        return (SkyWorldRenderer.Frame)unsafe.getMethod("allocateInstance",Class.class)
                .invoke(singleton.get(null),SkyWorldRenderer.Frame.class);
    }

    private static java.lang.reflect.Field frameField(String name) throws Exception {
        var field=SkyWorldRenderer.Frame.class.getDeclaredField(name);
        field.setAccessible(true); return field;
    }

    private static void productionWiring() throws Exception {
        String source=Files.readString(Path.of("src/main/java/dev/yg/skyboxblock/client/SkyWorldRenderer.java"));
        int start=source.indexOf("private static int appendSectionMesh(");
        check(start>=0,"production section append exists");
        int end=source.indexOf("private SkyWorldRenderer()",start);
        check(end>start,"production section append source boundary exists");
        String method=source.substring(start,end).replaceAll("\\s+","");
        check(method.contains("batch.count=SkySectionVertexWriter.appendRelative(source,range.start(),range.end(),batch.vertices,write,"),
                "actual renderer calls the tested writer and commits its end cursor");
        check(method.contains("if(frame.keepCombinedVertices)System.arraycopy(batch.vertices,write,frame.vertices,frame.floatCount,length);")
                        && method.indexOf("System.arraycopy(")==method.lastIndexOf("System.arraycopy("),
                "actual renderer bulk-copies exactly one whole range only when combined is enabled");
        check(!method.contains("Math.floor("),"old per-vertex floor/decompose path stays out of production");
    }

    private static void oldAppend(float[] target,int write,float[] source,int start,int end,int x,int y,int z,Vec3 camera) {
        for(int i=start;i<end;i+=3) {
            int lx=(int)Math.floor(source[i]),ly=(int)Math.floor(source[i+1]),lz=(int)Math.floor(source[i+2]);
            target[write++]=SkyRenderMath.relativeGridVertex(x+lx,source[i]-lx,camera.x);
            target[write++]=SkyRenderMath.relativeGridVertex(y+ly,source[i+1]-ly,camera.y);
            target[write++]=SkyRenderMath.relativeGridVertex(z+lz,source[i+2]-lz,camera.z);
        }
    }

    private static void checkBits(float[] expected,float[] actual,String label) {
        check(expected.length==actual.length,label+" length");
        for(int i=0;i<expected.length;i++)
            check(Float.floatToRawIntBits(expected[i])==Float.floatToRawIntBits(actual[i]),label+" float "+i);
    }

    private static void check(boolean condition,String message) { checks++; if(!condition)throw new AssertionError(message); }
}
