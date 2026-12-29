package dev.yg.skyboxblock.client.surface;

import dev.yg.skyboxblock.client.surface.SurfaceGridSettings.Mode;
import dev.yg.skyboxblock.client.surface.SurfaceGridSettings.Options;
import dev.yg.skyboxblock.client.surface.SurfaceGridSettings.Preview;
import dev.yg.skyboxblock.surface.SurfaceModel;
import net.minecraft.world.phys.Vec3;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

final class SurfacePlacementRegression {
    private static void check(boolean ok,String description) {
        if (!ok) throw new AssertionError(description);
    }
    private static void near(double expected,double value) {
        check(Math.abs(expected-value)<1e-9,expected+" != "+value);
    }
    static void run(Path file) throws IOException {
        Files.writeString(file,"mode=HOLDING\n");
        var settings=new SurfaceGridSettings(file);
        var defaults=settings.snapshot();
        check(defaults.equals(new Options(Mode.HOLDING,1,.5,.5,true,true,true,Preview.OUTLINE,4,4,true)),"legacy mode + defaults");
        var custom=new Options(Mode.OFF,0,.03125,2,true,false,true,Preview.TINT,-1,6,false);
        settings.save(custom);
        check(new SurfaceGridSettings(file).snapshot().equals(custom),"all settings persist");
        settings.save(Mode.AIMING);
        check(new SurfaceGridSettings(file).snapshot().equals(custom.withMode(Mode.AIMING)),"mode update retains others");
        Files.writeString(file,"mode=OFF\ncorner=0.125\ncreate=NaN\ndisplay=-5\ndrag=Infinity\npreview=INVALID\n");
        var fixed=new SurfaceGridSettings(file).snapshot();
        check(fixed.mode()==Mode.OFF && fixed.corner()==.125 && fixed.create()==1 && fixed.display()==4
                && fixed.drag()==.5 && fixed.preview()==Preview.OUTLINE,"invalid fields only fall back individually");
        Vec3 raw=new Vec3(-2.5,1.12345678,3.49);
        near(-3,SurfacePlacement.position(raw,1,4,defaults).x);
        near(1.1235,SurfacePlacement.position(raw,1,4,custom).y);
        near(raw.y,SurfacePlacement.position(raw,0,-1,custom).y);
        near(.03125,SurfacePlacement.number(.034,.03125,2));
        check(SurfacePlacement.display("-0.000001",4).equals("0"),"negative zero");
        check(SurfacePlacement.display("1.12345678",4).equals("1.1235"),"compact display");
        check(SurfacePlacement.display("1.12345678",-1).equals("1.12345678"),"full precision");
        check(SurfacePlacement.display("1e-",4).equals("1e-"),"incomplete input");
        var fit=SurfaceGuides.corners(Vec3.ZERO,0,0,new Vec3(0,0,4),new Vec3(-1.6,1.23,-4),128,.5,custom,-1);
        near(-.75,fit.center().x); near(1.23,fit.height()); near(1.5,fit.width());
        Vec3 normal=new Vec3(-1,0,1).normalize();
        var slope=SurfaceGuides.corners(Vec3.ZERO,45,0,normal.scale(5),new Vec3(1,2,1).subtract(normal.scale(5)),128,.5,defaults,4);
        near(0,slope.center().dot(normal)); near(1.5,slope.width()); near(2,slope.height());
        var surface=SurfaceModel.create(Map.of("x","0.12345678","width","4","height","4","y","0","z","0"));
        Vec3 eye=new Vec3(1,0,4),look=new Vec3(0,0,-1);
        var hit=SurfaceGuides.hit(List.of(surface),surface.dimension(),eye,look,128);
        check(hit!=null,"hit plane"); near(1,hit.point().x); near(0,hit.point().z);
        var drag=new SurfacePlacement.Drag(surface,11,hit.point(),look,defaults);
        check(drag.active(surface.dimension(),11) && !drag.active(surface.dimension(),12) && !drag.active("other",11),"reject stale drag");
        check(drag.move(eye,look)==surface,"no initial jump");
        var moved=drag.move(eye,new Vec3(1.21,-.76,-4));
        near(1.12345678,moved.x()); near(-1,moved.y());
        check(moved.id().equals(surface.id()) && moved.width()==surface.width() && surface.x()==.12345678,"only translation, source intact");
        check(drag.move(eye,new Vec3(1,0,0))==null,"parallel cancels");
        check(drag.move(eye,look.scale(-1))==null,"behind cancels");
        var gesture=new SurfacePlacement.Gesture();
        check(!gesture.moving(),"starts in edit mode");
        check(gesture.press(false,false,true)==SurfacePlacement.Action.EDIT,"plain use opens editor");
        gesture.tick(false,true);
        check(gesture.press(true,true,true)==SurfacePlacement.Action.EDIT,"sneak on visible face still edits");
        gesture.tick(false,true);
        check(gesture.press(true,false,true)==SurfacePlacement.Action.SWITCH && gesture.moving(),"empty shift use switches");
        for(int i=0;i<20;i++) {
            gesture.tick(true,true);
            check(gesture.press(i<10,i>5,true)==SurfacePlacement.Action.IGNORE && gesture.moving(),"held use cannot switch again or grab");
        }
        gesture.tick(false,true);
        check(gesture.press(false,true,true)==SurfacePlacement.Action.GRAB,"new use begins grab");
        gesture.tick(true,false);
        check(!gesture.moving() && gesture.latched(),"disable cancels without retrigger");
        gesture.tick(false,false);
        check(gesture.press(true,false,false)==SurfacePlacement.Action.EDIT,"disabled or offline remains usable");
        gesture.reset(); gesture.press(true,false,true); gesture.tick(false,true);
        check(gesture.press(true,false,true)==SurfacePlacement.Action.SWITCH && !gesture.moving(),"switch back");
        gesture.reset(); check(!gesture.latched() && !gesture.moving(),"connection reset");
        var front=SurfaceModel.patch(surface,Map.of("sides","front"));
        check(SurfaceGuides.pick(List.of(front),surface.dimension(),eye.scale(-1),look.scale(-1),128)==null,"back is not visible for switching");
        check(SurfaceGuides.hit(List.of(front),surface.dimension(),eye.scale(-1),look.scale(-1),128,true)!=null,"move can grab reverse");
        check(SurfaceGuides.hit(List.of(front),surface.dimension(),eye.scale(-1),look.scale(-1),2,true)==null,"occlusion still applies");
        Vec3 x=new Vec3(1,0,0),y=new Vec3(0,1,0),z=new Vec3(0,0,1);
        var turned=SurfaceModel.patch(surface,Map.of("yaw","37","pitch","17","roll","26"));
        Vec3 right=SurfaceGuides.rotate(x,37,17,26),up=SurfaceGuides.rotate(y,37,17,26),normal2=SurfaceGuides.rotate(z,37,17,26);
        for (double sign:new double[]{1,-1}) {
            checkFrame(turned,normal2.scale(sign),SurfacePlacement.Plane.FACE,normal2,defaults);
            checkFrame(turned,right.scale(sign).add(normal2.scale(.1)),SurfacePlacement.Plane.SECTION,right,defaults);
            checkFrame(turned,y.scale(sign).add(z.scale(.15)),SurfacePlacement.Plane.HORIZONTAL,y,defaults);
            checkFrame(surface,z.scale(sign),SurfacePlacement.Plane.FACE,z,defaults);
        }
        var flat=SurfaceModel.patch(surface,Map.of("pitch","90"));
        checkFrame(flat,y,SurfacePlacement.Plane.HORIZONTAL,y,defaults);
        checkFrame(flat,z.add(y.scale(.01)),SurfacePlacement.Plane.SECTION,z,defaults);
        var curved=SurfaceModel.patch(surface,Map.of("shape","sphere"));
        var tangent=SurfacePlacement.Frame.choose(curved,new Vec3(curved.x()+3,curved.y(),curved.z()),x);
        check(tangent.plane()==SurfacePlacement.Plane.TANGENT,"sphere tangent"); near(1,Math.abs(tangent.normal().dot(x)));
        var section=SurfacePlacement.Frame.choose(turned,right,right);
        near(0,section.normal().dot(up)); near(0,section.normal().dot(normal2));
        var noDrag=new SurfacePlacement.Drag(surface,11,hit.point(),look,custom);
        check(!noDrag.active(surface.dimension(),11),"disabled rejects drag");
        System.out.println("SurfacePlacementRegression passed");
    }
    private static void checkFrame(SurfaceModel.Spec s,Vec3 direction,SurfacePlacement.Plane expected,Vec3 expectedNormal,Options o) {
        var center=new Vec3(s.x(),s.y(),s.z()); var origin=center.subtract(direction.normalize().scale(5));
        var session=new SurfacePlacement.Drag(s,1,center,direction,o);
        check(session.frame().plane()==expected,"frame "+expected);
        near(1,Math.abs(session.frame().normal().dot(expectedNormal)));
        check(session.move(origin,direction)==s,"no jump on pickup");
        Vec3 target=center.add(session.frame().u().scale(.77)).add(session.frame().v().scale(-.45));
        var moved=session.move(origin,target.subtract(origin)); check(moved!=null,"valid motion");
        Vec3 delta=new Vec3(moved.x(),moved.y(),moved.z()).subtract(center);
        near(0,delta.dot(expectedNormal)); near(1,delta.dot(session.frame().u())); near(-.5,delta.dot(session.frame().v()));
        check(session.move(origin,session.frame().u())==null,"parallel rejected");
    }
}
