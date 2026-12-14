package dev.yg.skyboxblock.client.surface;

import dev.yg.skyboxblock.surface.SurfaceModel;
import dev.yg.skyboxblock.surface.network.SurfaceWire;
import net.minecraft.world.phys.Vec3;

import java.util.List;
import java.util.Map;
import java.util.Objects;

/** CPU-only entry point; no Minecraft instance, screen, renderer or Fabric events. */
public final class SurfaceClientRegression {
    private static int checks;
    private SurfaceClientRegression() {}

    public static void main(String[] args) throws java.io.IOException {
        SurfaceGridSettingsRegression.main(args);
        SurfaceGuiRegression.main(args);
        transfers(); picking(); guides(); twoPoint(); template();
        System.out.println("SurfaceClientRegression passed: "+checks+" checks");
    }

    private static void transfers() {
        var t=new SurfaceTransfers();
        eq(null,t.accept(1,0,2,"a",0),"wait for second fragment");
        eq("a天空",t.accept(1,1,2,"天空",1),"ordered UTF-8 assembly");
        eq(null,t.accept(1,0,1,"old",2),"ignore duplicate transfer");
        eq("new",t.accept(4,0,1,"new",3),"transfer ID may skip");
        bad(() -> t.accept(5,1,2,"incomplete",4));
        eq(null,t.accept(6,0,2,"a",5),"recovery transfer");
        bad(() -> t.accept(6,0,2,"duplicated index",6));
        eq(null,t.accept(7,0,2,"a",7),"begin transfer to expire");
        yes(!t.expire(8_000_000_006L),"do not expire early");
        yes(t.expire(8_000_000_007L),"expire at deadline");
        eq(null,t.accept(7,1,2,"late",8_000_000_008L),"ignore expired tail");
        bad(() -> t.accept(8,0,SurfaceWire.MAX_CHUNKS+1,"over count",9));
        bad(() -> t.accept(9,0,1,"x".repeat(SurfaceWire.MAX_CHUNK_CHARS+1),10));
        bad(() -> t.accept(10,0,1,String.valueOf((char)0xd800),11));
        eq(null,t.accept(11,0,2,"a",12),"begin interrupted transfer");
        bad(() -> t.accept(12,0,1,"interruption",13));
        eq("retry",t.accept(13,0,1,"retry",14),"recovery after interruption");
        t.clear(); eq("reset",t.accept(1,0,1,"reset",0),"connection resets transfer IDs");
    }

    private static void picking() {
        var near=SurfaceModel.create(Map.of("z","2","sides","front"));
        var far=SurfaceModel.create(Map.of("z","0"));
        var hidden=SurfaceModel.create(Map.of("z","3","enabled","false"));
        var elsewhere=SurfaceModel.create(Map.of("z","4","dimension","minecraft:the_nether"));
        Vec3 forward=new Vec3(0,0,-1), eye=new Vec3(0,0,5);
        eq(near,SurfaceGuides.pick(List.of(far,near,hidden,elsewhere),near.dimension(),eye,forward.scale(2),3),"nearest, exact reach and normalized ray");
        eq(null,SurfaceGuides.pick(List.of(near),near.dimension(),eye,forward,2.99),"reach occlusion");
        eq(null,SurfaceGuides.pick(List.of(near),near.dimension(),Vec3.ZERO,forward.scale(-1),10),"front-only back ray");
        var back=SurfaceModel.patch(near,Map.of("sides","back"));
        eq(back,SurfaceGuides.pick(List.of(back),near.dimension(),Vec3.ZERO,forward.scale(-1),10),"back-only valid ray");
        eq(null,SurfaceGuides.pick(List.of(back),near.dimension(),eye,forward,10),"back-only front ray");
        eq(null,SurfaceGuides.pick(List.of(near),near.dimension(),eye,Vec3.ZERO,10),"zero ray");
        eq(null,SurfaceGuides.pick(List.of(near),near.dimension(),new Vec3(9,0,5),forward,10),"parallel slab miss");
        var other=SurfaceModel.create(Map.of("z","2"));
        var first=near.id().compareTo(other.id())<0?near:other;
        eq(first,SurfaceGuides.pick(List.of(near,other),near.dimension(),eye,forward,10),"stable coplanar order");
        var cylinder=SurfaceModel.create(Map.of("shape","cylinder","radius","2","arc","360","sides","front"));
        eq(cylinder,SurfaceGuides.pick(List.of(cylinder),cylinder.dimension(),eye,forward,5),"curved mesh front pick");
    }

    private static void guides() {
        var plane=SurfaceModel.create(Map.of("x","-40","y","22","z","30000000","yaw","90","width","4","height","2"));
        var p=SurfaceGuides.lines(plane);
        eq(7,p.size(),"four edges plus three arrow segments");
        coords(-40,21,29_999_998,p.getFirst().x1(),p.getFirst().y1(),p.getFirst().z1());
        yes(p.get(4).arrow() && p.get(4).x2() < p.get(4).x1(),"rotated front arrow");
        for (String shape:List.of("sphere","cylinder")) {
            var curve=SurfaceModel.create(Map.of("shape",shape,"arc","360","segments","8","rings","4","radius","8","latitudeMin","-90","latitudeMax","90"));
            var l=SurfaceGuides.lines(curve);
            var a=l.getFirst(); var b=l.get(7);
            eq(List.of(a.x1(),a.y1(),a.z1()),List.of(b.x2(),b.y2(),b.z2()),shape+" 360-degree seam uses identical bits");
            yes(l.stream().noneMatch(e -> e.x1()==e.x2() && e.y1()==e.y2() && e.z1()==e.z2()),shape+" no degenerate lines");
        }
    }

    private static void twoPoint() {
        Vec3 first=new Vec3(0,0,-8), eye=new Vec3(0,0,0);
        var fit=SurfaceGuides.corners(first,0,0,eye,new Vec3(2,1,-4),128,0);
        eq(null,fit.error(),"air ray intersects first plane, not arbitrary hit");
        coords(2,1,-8,fit.center().x,fit.center().y,fit.center().z);
        close(4,fit.width()); close(2,fit.height());
        fit=SurfaceGuides.corners(first,0,0,eye,new Vec3(1.8,-1.3,-4),128,1);
        coords(2,-1.5,-8,fit.center().x,fit.center().y,fit.center().z);
        close(4,fit.width()); close(3,fit.height());
        eq(SurfaceGuides.CornerError.PARALLEL,SurfaceGuides.corners(first,0,0,eye,new Vec3(1,0,0),128,0).error(),"parallel");
        eq(SurfaceGuides.CornerError.OUT_OF_REACH,SurfaceGuides.corners(first,0,0,eye,new Vec3(1,1,1),128,0).error(),"behind");
        eq(SurfaceGuides.CornerError.OUT_OF_REACH,SurfaceGuides.corners(first,0,0,eye,new Vec3(1,1,-1),4,0).error(),"out of reach");
        eq(SurfaceGuides.CornerError.SIZE,SurfaceGuides.corners(first,0,0,eye,new Vec3(1,0,-1),128,0).error(),"degenerate width or height");
        eq(SurfaceGuides.CornerError.INVALID_RAY,SurfaceGuides.corners(first,0,0,eye,Vec3.ZERO,128,0).error(),"invalid direction");
        Vec3[] directions={new Vec3(1,0,0),new Vec3(-1,0,0),new Vec3(0,1,0),new Vec3(0,-1,0),new Vec3(0,0,1),new Vec3(0,0,-1)};
        for (Vec3 n:directions) {
            var o=SurfaceGuides.orientation(n);
            var plane=SurfaceModel.create(Map.of("yaw",Double.toString(o.yaw()),"pitch",Double.toString(o.pitch())));
            var arrow=SurfaceGuides.lines(plane).get(4);
            var d=new Vec3(arrow.x2(),arrow.y2(),arrow.z2()).normalize();
            coords(n.x,n.y,n.z,d.x,d.y,d.z);
        }
        // A clicked UP face fixes a horizontal plane even though the second ray is oblique.
        fit=SurfaceGuides.corners(Vec3.ZERO,0,-90,new Vec3(0,5,0),new Vec3(2,-5,-4),128,0);
        eq(null,fit.error(),"top face plane"); coords(1,0,-2,fit.center().x,fit.center().y,fit.center().z);
    }

    private static void template() {
        var first=SurfaceModel.create(Map.of("x","2","y","1","dimension","minecraft:the_nether","enabled","false","yaw","45"));
        var id=SurfaceModel.create(Map.of());
        var ghost=SurfaceGuides.templatePreview(first,"minecraft:overworld",new Vec3(20,30,40),90,0,0,id);
        eq(id.id(),ghost.id(),"preview stable ID"); yes(!first.id().equals(ghost.id()),"preview does not replace saved surface");
        eq("minecraft:overworld",ghost.dimension(),"current dimension overrides template dimension");
        yes(ghost.enabled(),"hidden first surface still has a preview");
        coords(20,31,42,ghost.x(),ghost.y(),ghost.z()); close(135,ghost.yaw());
    }

    private static void coords(double x,double y,double z,double a,double b,double c) { close(x,a); close(y,b); close(z,c); }
    private static void close(double expected,double actual) { yes(Math.abs(expected-actual)<1e-8,expected+" vs "+actual); }
    private static void eq(Object expected,Object actual,String message) { yes(Objects.equals(expected,actual),message+": "+expected+" vs "+actual); }
    private static void yes(boolean condition,String message) { if (!condition) throw new AssertionError(message); checks++; }
    private static void bad(Runnable operation) {
        try { operation.run(); } catch (IllegalArgumentException expected) { checks++; return; }
        throw new AssertionError("Expected malformed transfer rejection");
    }
}
