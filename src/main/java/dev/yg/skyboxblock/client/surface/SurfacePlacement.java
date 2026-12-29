package dev.yg.skyboxblock.client.surface;

import dev.yg.skyboxblock.client.surface.SurfaceGridSettings.Options;
import dev.yg.skyboxblock.surface.SurfaceModel;
import dev.yg.skyboxblock.surface.SurfaceModel.Spec;
import net.minecraft.world.phys.Vec3;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Map;

/** Quantize inputs, never derived centers or stored fields. */
final class SurfacePlacement {
    private SurfacePlacement() {}
    static double number(double value,double step,int digits) {
        if (!Double.isFinite(value) || step==0 && digits<0) return value;
        BigDecimal decimal=BigDecimal.valueOf(value);
        if (step==0) return decimal.setScale(digits,RoundingMode.HALF_UP).doubleValue();
        BigDecimal unit=BigDecimal.valueOf(step);
        return decimal.divide(unit,0,RoundingMode.HALF_UP).multiply(unit).doubleValue();
    }
    static String display(String raw,int digits) {
        if (digits<0 || raw.isBlank()) return raw;
        try {
            double value=Double.parseDouble(raw);
            if (!Double.isFinite(value)) return raw;
            return BigDecimal.valueOf(value).setScale(digits,RoundingMode.HALF_UP).stripTrailingZeros().toPlainString();
        } catch (NumberFormatException unfinished) { return raw; }
    }
    static Vec3 position(Vec3 v,double step,int digits,Options options) {
        return new Vec3(number(v.x,options.x()?step:0,digits),number(v.y,options.y()?step:0,digits),
                number(v.z,options.z()?step:0,digits));
    }
    // A local edge that crosses a free world axis must not pull it onto a grid.
    static boolean enabled(Vec3 axis,Options o) {
        return (o.x() || Math.abs(axis.x)<1e-10) && (o.y() || Math.abs(axis.y)<1e-10)
                && (o.z() || Math.abs(axis.z)<1e-10);
    }
    static Map<String,String> coordinates(Vec3 v) {
        return Map.of("x",Double.toString(v.x),"y",Double.toString(v.y),"z",Double.toString(v.z));
    }

    enum Action { EDIT, SWITCH, GRAB, IGNORE }

    /** One decision per Use press, independent of key repeats, hit changes and Shift release. */
    static final class Gesture {
        private boolean moving, latched;
        boolean moving() { return moving; }
        boolean latched() { return latched; }
        void tick(boolean held,boolean available) {
            if (!held) latched=false;
            if (!available) moving=false;
        }
        void reset() { moving=latched=false; }
        Action press(boolean leftShift,boolean visible,boolean available) {
            if (latched) return Action.IGNORE;
            latched=true;
            if (!available) moving=false;
            if (available && leftShift && !visible) {
                moving=!moving;
                return Action.SWITCH;
            }
            return moving ? Action.GRAB : Action.EDIT;
        }
    }

    enum Plane { FACE, SECTION, HORIZONTAL, TANGENT }
    private static final Vec3 X=new Vec3(1,0,0), Y=new Vec3(0,1,0), Z=new Vec3(0,0,1);
    private static Vec3 rotated(Spec s,Vec3 axis) {
        return SurfaceGuides.rotate(axis,s.yaw(),s.pitch(),s.roll());
    }
    /** Freeze a basis through the grab point. Quantizing its two coordinates cannot move off plane. */
    record Frame(Plane plane, Vec3 u, Vec3 v) {
        Vec3 normal() { return u.cross(v); }
        Vec3 movement(Vec3 delta,Options o) {
            double a=number(delta.dot(u),enabled(u,o)?o.drag():0,-1);
            double b=number(delta.dot(v),enabled(v,o)?o.drag():0,-1);
            return u.scale(a).add(v.scale(b));
        }
        static Frame choose(Spec s,Vec3 hit,Vec3 look) {
            Vec3 ray=look.normalize();
            if (Math.abs(ray.y)>=Math.sqrt(.5)-1e-10) return new Frame(Plane.HORIZONTAL,X,Z);
            Vec3 up=rotated(s,Y), front=rotated(s,Z), right=rotated(s,X);
            boolean curved=!s.shape().equals("plane");
            if (curved) {
                Vec3 radial=hit.subtract(s.x(),s.y(),s.z());
                if (s.shape().equals("cylinder")) radial=radial.subtract(up.scale(radial.dot(up)));
                if (radial.lengthSqr()>1e-12) {
                    front=radial.normalize();
                    Vec3 tangent=up.cross(front);
                    if (tangent.lengthSqr()<1e-10) tangent=right.cross(front);
                    right=tangent.normalize(); up=front.cross(right).normalize();
                }
            }
            double side=Math.abs(ray.dot(right)), face=Math.abs(ray.dot(front));
            // On nearly horizontal or rolled faces the ray can follow local up. The two
            // usual planes then both graze the ray; choose the better conditioned cross-section.
            if (Math.max(side,face)<.15) return new Frame(Plane.SECTION,right,front);
            if (side>face+1e-10) return new Frame(Plane.SECTION,up,front);
            return new Frame(curved?Plane.TANGENT:Plane.FACE,right,up);
        }
    }
    record Drag(Spec source,long revision,Vec3 hit,Frame frame,Options options) {
        Drag(Spec source,long revision,Vec3 hit,Vec3 look,Options options) {
            this(source,revision,hit,Frame.choose(source,hit,look),options);
        }
        boolean active(String dimension,long current) {
            return revision==current && source.dimension().equals(dimension) && source.enabled() && !source.locked() && options.draggable();
        }
        Vec3 center() { return new Vec3(source.x(),source.y(),source.z()); }
        Spec move(Vec3 eye,Vec3 look) {
            Vec3 ray=look.normalize();
            Vec3 normal=frame.normal();
            double denom=normal.dot(ray);
            if (!(Math.abs(denom)>1e-6)) return null;
            double distance=normal.dot(hit.subtract(eye))/denom;
            if (!(distance>0 && distance<=128)) return null;
            Vec3 delta=eye.add(ray.scale(distance)).subtract(hit);
            if (delta.lengthSqr()<1e-16) return source;
            Vec3 movement=frame.movement(delta,options);
            if (movement.lengthSqr()==0) return source;
            try { return SurfaceModel.patch(source,coordinates(center().add(movement))); }
            catch (IllegalArgumentException outside) { return null; }
        }
    }
}
