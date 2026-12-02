package dev.yg.skyboxblock.client;

import dev.yg.skyboxblock.SkySkin;
import dev.yg.skyboxblock.SkyStyle;

/** Section mesh cache ownership, precision, invalidation and reuse regression. */
public final class SkySectionGeometryCacheRegression {
    private static int checks;
    private SkySectionGeometryCacheRegression() { }
    private static void check(boolean value,String message) { checks++; if(!value)throw new AssertionError(message); }
    public static void main(String[] args) { run(); }
    public static int run() {
        checks=0;
        Object world=new Object(),otherWorld=new Object();
        long section=SkySectionGeometryCache.sectionKey(31,-1,48);
        long neighbor=SkySectionGeometryCache.sectionKey(32,-1,48);
        check(section==SkySectionGeometryCache.sectionKey(16,-16,48),"block positions map to 16-cubed section coordinates");
        check(SkySectionGeometryCache.localX(-1)==15&&SkySectionGeometryCache.localY(-1)==15
                &&SkySectionGeometryCache.localZ(16)==0,"negative coordinates and section edges use floor-correct local coordinates");
        SkySkin skin=SkyStyle.VANILLA.skin();
        long before=SkySectionGeometryCache.buildCount();
        SkySectionGeometryCache.Mesh first=SkySectionGeometryCache.getOrBuild(world,section,7,11,()->mesh(skin));
        SkySectionGeometryCache.Mesh clean=SkySectionGeometryCache.getOrBuild(world,section,7,11,()->{throw new AssertionError("clean section rebuilt");});
        check(first==clean&&SkySectionGeometryCache.buildCount()==before+1,"clean same-world section reuses persistent CPU mesh");
        check(first.blocks().size()==1&&first.blocks().get(0).x()==15&&first.blocks().get(0).length()==18,
                "section stores per-block local slice metadata for exact range filtering");
        check(first.vertexCount(skin)==6&&first.vertices().get(skin)[6]==1F,"mesh keeps section-local face coordinates and six-vertex triangle order");
        SkySectionGeometryCache.Mesh isolated=SkySectionGeometryCache.getOrBuild(otherWorld,section,7,11,()->mesh(skin));
        check(isolated!=first&&SkySectionGeometryCache.sectionCount(otherWorld)==1,"cache namespaces identical section coordinates by world identity");
        SkySectionGeometryCache.getOrBuild(world,section,8,11,()->mesh(skin));
        check(SkySectionGeometryCache.buildCount()==before+3,"candidate signature change rebuilds only dirty geometry");
        SkySectionGeometryCache.Mesh neighborMesh=SkySectionGeometryCache.getOrBuild(world,neighbor,1,11,()->mesh(skin));
        SkySectionGeometryCache.Mesh epochClean=SkySectionGeometryCache.getOrBuild(world,neighbor,1,12,()->{throw new AssertionError("global epoch invalidated clean section");});
        check(neighborMesh==epochClean&&SkySectionGeometryCache.buildCount()==before+4,"global face epoch preserves untouched section mesh");
        SkySectionGeometryCache.invalidateAround(world,31,-1,48);
        check(SkySectionGeometryCache.sectionCount(world)==0,"edit at section edge invalidates current and face-adjacent sections");
        SkySectionGeometryCache.getOrBuild(world,section,7,12,()->mesh(skin));
        check(SkySectionGeometryCache.buildCount()==before+5,"locally invalidated section rebuilds after face-mask epoch change");
        System.out.println("SkySectionGeometryCacheRegression: PASS "+checks+" checks (local mesh, cache reuse, world isolation, edit/epoch invalidation)");
        return checks;
    }
    private static SkySectionGeometryCache.Mesh mesh(SkySkin skin) {
        SkySectionGeometryCache.Builder builder=new SkySectionGeometryCache.Builder();
        builder.addBlock(skin,15,0,0,new float[]{0,1,0, 0,1,1, 1,1,1, 0,1,0, 1,1,1, 1,1,0},0,18);
        return builder.finish();
    }
}
