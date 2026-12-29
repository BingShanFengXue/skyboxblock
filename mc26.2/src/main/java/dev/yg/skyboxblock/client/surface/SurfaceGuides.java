package dev.yg.skyboxblock.client.surface;

import dev.yg.skyboxblock.surface.SurfaceModel;
import dev.yg.skyboxblock.surface.SurfaceModel.Spec;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;

/** Absolute world-space guides matching the model's rotation and parameterization. */
public final class SurfaceGuides {
    public record Line(double x1, double y1, double z1, double x2, double y2, double z2, boolean arrow) {}
    private static Spec cachedSpec;
    private static List<Line> cachedLines = List.of();
    private SurfaceGuides() {}

    /** A world-space wire cube plus three crosshair axes; no surface object is fabricated. */
    public static List<Line> pointMarker(Vec3 point,double radius,boolean secondary) {
        if(point==null || !Double.isFinite(point.x) || !Double.isFinite(point.y) || !Double.isFinite(point.z)
                || !Double.isFinite(radius) || radius<=0)return List.of();
        var out=new ArrayList<Line>(15);
        for(int corner=0;corner<8;corner++)for(int bit:new int[]{1,2,4})if((corner&bit)==0) {
            int end=corner|bit;
            out.add(new Line(point.x+((corner&1)==0?-radius:radius),point.y+((corner&2)==0?-radius:radius),point.z+((corner&4)==0?-radius:radius),
                    point.x+((end&1)==0?-radius:radius),point.y+((end&2)==0?-radius:radius),point.z+((end&4)==0?-radius:radius),secondary));
        }
        out.add(new Line(point.x-radius*1.7,point.y,point.z,point.x+radius*1.7,point.y,point.z,secondary));
        out.add(new Line(point.x,point.y-radius*1.7,point.z,point.x,point.y+radius*1.7,point.z,secondary));
        out.add(new Line(point.x,point.y,point.z-radius*1.7,point.x,point.y,point.z+radius*1.7,secondary));
        return List.copyOf(out);
    }

    public static synchronized List<Line> lines(Spec s) {
        if (s == null) return List.of();
        if (s.equals(cachedSpec)) return cachedLines;
        var lines = new ArrayList<Line>();
        if (s.shape().equals("plane")) {
            Vec3 a = new Vec3(-s.width()/2, -s.height()/2, 0), b = new Vec3(s.width()/2, -s.height()/2, 0);
            Vec3 c = new Vec3(s.width()/2, s.height()/2, 0), d = new Vec3(-s.width()/2, s.height()/2, 0);
            add(lines,s,a,b,false); add(lines,s,b,c,false); add(lines,s,c,d,false); add(lines,s,d,a,false);
        } else {
            int u = s.segments(), v = s.shape().equals("sphere") ? s.rings() : 1;
            for (int j : java.util.stream.IntStream.of(0, v / 2, v).distinct().toArray()) {
                for (int i=0; i<u; i++) add(lines,s,point(s,i,u,j,v),point(s,i+1,u,j,v),false);
            }
            for (int i : java.util.stream.IntStream.of(0, u / 4, u / 2, 3*u / 4, s.arc() == 360 ? 0 : u).distinct().toArray()) {
                for (int j=0; j<v; j++) add(lines,s,point(s,i,u,j,v),point(s,i,u,j+1,v),false);
            }
        }
        double latitude = s.shape().equals("sphere") ? Math.toRadians((s.latitudeMin()+s.latitudeMax())/2) : 0;
        Vec3 normal = new Vec3(0, Math.sin(latitude), Math.cos(latitude));
        Vec3 base = s.shape().equals("plane") ? Vec3.ZERO : normal.scale(s.radius());
        double length = Math.max(0.08, Math.min(6, (s.shape().equals("plane") ? Math.min(s.width(), s.height()) : s.radius()) * 0.22));
        Vec3 tip = base.add(normal.scale(length));
        add(lines,s,base,tip,true);
        for (double side : new double[]{-1,1}) add(lines,s,tip,tip.subtract(normal.scale(length*.32)).add(side*length*.23,0,0),true);
        cachedSpec = s;
        return cachedLines = List.copyOf(lines);
    }

    /** Planes also get internal grid lines. Curves already have a sampled wireframe. */
    public static List<Line> gridLines(Spec s) {
        var outline=lines(s);
        if (s==null || !s.shape().equals("plane")) return outline;
        var grid=new ArrayList<>(outline);
        double a=s.width()/2, b=s.height()/2;
        for (int i=-1;i<=1;i++) {
            add(grid,s,new Vec3(a*i/2,-b,0),new Vec3(a*i/2,b,0),false);
            add(grid,s,new Vec3(-a,b*i/2,0),new Vec3(a,b*i/2,0),false);
        }
        return List.copyOf(grid);
    }

    /** Called on the client tick while holding the tool, never during normal rendering. */
    static List<Spec> held(SurfaceGridSettings.Mode mode,List<Spec> specs,String dimension,Vec3 eye,Vec3 look,double reach) {
        if (mode==SurfaceGridSettings.Mode.AIMING) {
            Spec hit=pick(specs,dimension,eye,look,reach);
            return hit==null ? List.of() : List.of(hit);
        }
        if (mode!=SurfaceGridSettings.Mode.HOLDING || specs.isEmpty()) return List.of();
        record Nearby(Spec spec,double distance) {}
        var candidates=new ArrayList<Nearby>();
        for (Spec s:specs) {
            if (!s.enabled() || !s.dimension().equals(dimension)) continue;
            double d=SurfaceModel.mesh(s).bounds().distanceSquared(eye.x,eye.y,eye.z);
            if (d<=128*128) candidates.add(new Nearby(s,d));
        }
        candidates.sort(java.util.Comparator.comparingDouble(Nearby::distance).thenComparing(n -> n.spec.id()));
        return candidates.stream().limit(16).map(Nearby::spec).toList();
    }

    private static Vec3 point(Spec s, int i, int u, int j, int v) {
        if (i == u && s.arc() == 360) i = 0;
        double t = Math.toRadians((i/(double)u-.5)*s.arc());
        if (s.shape().equals("cylinder")) return new Vec3(s.radius()*Math.sin(t),(j/(double)v-.5)*s.height(),s.radius()*Math.cos(t));
        double degrees = j == v ? s.latitudeMax() : s.latitudeMin()+(s.latitudeMax()-s.latitudeMin())*j/v;
        if (Math.abs(degrees) == 90) return new Vec3(0, Math.copySign(s.radius(), degrees), 0);
        double lat = Math.toRadians(degrees);
        return new Vec3(s.radius()*Math.sin(t)*Math.cos(lat),s.radius()*Math.sin(lat),s.radius()*Math.cos(t)*Math.cos(lat));
    }

    private static void add(List<Line> lines, Spec s, Vec3 a, Vec3 b, boolean arrow) {
        if (a.distanceToSqr(b) < 1e-22) return;
        Vec3 p = world(s,a), q = world(s,b);
        lines.add(new Line(p.x,p.y,p.z,q.x,q.y,q.z,arrow));
    }

    private static Vec3 world(Spec s, Vec3 p) {
        return rotate(p,s.yaw(),s.pitch(),s.roll()).add(s.x(),s.y(),s.z());
    }

    static Vec3 rotate(Vec3 p, double yaw, double pitch, double roll) {
        yaw = Math.toRadians(-Math.IEEEremainder(yaw,360));
        pitch = Math.toRadians(Math.IEEEremainder(pitch,360));
        roll = Math.toRadians(Math.IEEEremainder(roll,360));
        double x = p.x*Math.cos(roll)-p.y*Math.sin(roll), y = p.x*Math.sin(roll)+p.y*Math.cos(roll);
        double py = y*Math.cos(pitch)-p.z*Math.sin(pitch), z = y*Math.sin(pitch)+p.z*Math.cos(pitch);
        return new Vec3(x*Math.cos(yaw)+z*Math.sin(yaw),py,-x*Math.sin(yaw)+z*Math.cos(yaw));
    }

    record Orientation(double yaw, double pitch) {}
    static Orientation orientation(Vec3 normal) {
        double horizontal = Math.hypot(normal.x,normal.z);
        return new Orientation(horizontal == 0 ? 0 : Math.toDegrees(Math.atan2(-normal.x,normal.z)),
                Math.toDegrees(Math.atan2(-normal.y,horizontal)));
    }

    enum CornerError { INVALID_RAY, PARALLEL, OUT_OF_REACH, SIZE }
    record Corners(Vec3 center, double width, double height, CornerError error) {}
    static Corners corners(Vec3 first, double yaw, double pitch, Vec3 eye, Vec3 direction, double reach, double grid) {
        return corners(first,yaw,pitch,eye,direction,reach,grid,SurfaceGridSettings.DEFAULTS,-1);
    }
    static Corners corners(Vec3 first, double yaw, double pitch, Vec3 eye, Vec3 direction, double reach, double grid,
                           SurfaceGridSettings.Options options,int digits) {
        if (!finite(first) || !finite(eye) || !finite(direction) || direction.lengthSqr() < 1e-20
                || !Double.isFinite(reach) || reach <= 0 || !Double.isFinite(grid) || grid < 0
                || !Double.isFinite(yaw) || !Double.isFinite(pitch)) return cornerError(CornerError.INVALID_RAY);
        Vec3 right=rotate(new Vec3(1,0,0),yaw,pitch,0), up=rotate(new Vec3(0,1,0),yaw,pitch,0);
        Vec3 normal=right.cross(up), ray=direction.normalize();
        double denominator=normal.dot(ray);
        if (Math.abs(denominator)<1e-9) return cornerError(CornerError.PARALLEL);
        double distance=normal.dot(first.subtract(eye))/denominator;
        if (!Double.isFinite(distance) || distance<=1e-7 || distance>reach) return cornerError(CornerError.OUT_OF_REACH);
        Vec3 delta=eye.subtract(first).add(ray.scale(distance));
        double u=SurfacePlacement.number(delta.dot(right),SurfacePlacement.enabled(right,options)?grid:0,digits);
        double v=SurfacePlacement.number(delta.dot(up),SurfacePlacement.enabled(up,options)?grid:0,digits);
        if (Math.abs(u)<1e-4 || Math.abs(v)<1e-4 || Math.abs(u)>8192 || Math.abs(v)>8192) return cornerError(CornerError.SIZE);
        return new Corners(first.add(right.scale(u/2)).add(up.scale(v/2)),Math.abs(u),Math.abs(v),null);
    }
    private static Corners cornerError(CornerError error) { return new Corners(null,0,0,error); }
    private static boolean finite(Vec3 p) { return Double.isFinite(p.x) && Double.isFinite(p.y) && Double.isFinite(p.z); }

    // Match template placement's rigid transform, but use a fresh, local-only ID to avoid replacing a saved surface.
    static Spec templatePreview(Spec first, String dimension, Vec3 origin, double yaw, double pitch, double roll, Spec identity) {
        Vec3 center=origin.add(rotate(new Vec3(first.x(),first.y(),first.z()),yaw,pitch,roll));
        double a=first.yaw(), b=first.pitch(), c=first.roll();
        if (yaw%360 != 0 || pitch%360 != 0 || roll%360 != 0) {
            Vec3 right=rotate(rotate(new Vec3(1,0,0),a,b,c),yaw,pitch,roll);
            Vec3 up=rotate(rotate(new Vec3(0,1,0),a,b,c),yaw,pitch,roll);
            Vec3 front=rotate(rotate(new Vec3(0,0,1),a,b,c),yaw,pitch,roll);
            double cp=Math.hypot(front.x,front.z);
            a=Math.toDegrees(cp>1e-12?Math.atan2(-front.x,front.z):Math.atan2(right.z,right.x));
            b=Math.toDegrees(Math.atan2(-front.y,cp));
            c=cp>1e-12?Math.toDegrees(Math.atan2(right.y,up.y)):0;
        }
        var props=new java.util.LinkedHashMap<>(first.properties());
        props.remove("id"); props.remove("revision"); props.put("dimension",dimension); props.put("enabled","true");
        props.put("x",Double.toString(center.x)); props.put("y",Double.toString(center.y)); props.put("z",Double.toString(center.z));
        props.put("yaw",Double.toString(a)); props.put("pitch",Double.toString(b)); props.put("roll",Double.toString(c));
        return SurfaceModel.patch(identity,props);
    }

    static Spec pick(List<Spec> specs, String dimension, Vec3 eye, Vec3 direction, double reach) {
        Hit hit=hit(specs,dimension,eye,direction,reach);
        return hit==null?null:hit.spec();
    }
    record Hit(Spec spec,Vec3 point) {}
    static Hit hit(List<Spec> specs, String dimension, Vec3 eye, Vec3 direction, double reach) {
        return hit(specs,dimension,eye,direction,reach,false);
    }
    // Only an explicit move may grab the reverse of a one-sided surface.
    static Hit hit(List<Spec> specs, String dimension, Vec3 eye, Vec3 direction, double reach, boolean bothSides) {
        if (!finite(eye) || !finite(direction) || !Double.isFinite(reach) || reach <= 0 || direction.lengthSqr() < 1e-20) return null;
        direction = direction.normalize();
        Spec best = null;
        double closest = reach;
        for (Spec s : specs) {
            if (!s.enabled() || !s.dimension().equals(dimension)) continue;
            var mesh = SurfaceModel.mesh(s);
            if (mesh.bounds().distanceSquared(eye.x,eye.y,eye.z) > closest*closest || !intersects(mesh.bounds(), eye, direction, closest)) continue;
            double[] p = mesh.positions();
            double ox = eye.x-s.x(), oy = eye.y-s.y(), oz = eye.z-s.z();
            for (int i=0; i<p.length; i+=9) {
                double ax=p[i+3]-p[i], ay=p[i+4]-p[i+1], az=p[i+5]-p[i+2];
                double bx=p[i+6]-p[i], by=p[i+7]-p[i+1], bz=p[i+8]-p[i+2];
                double px=direction.y*bz-direction.z*by, py=direction.z*bx-direction.x*bz, pz=direction.x*by-direction.y*bx;
                double det=ax*px+ay*py+az*pz;
                if (Math.abs(det) < 1e-18) continue;
                if (!bothSides && (det < 0 && s.sides().equals("front") || det > 0 && s.sides().equals("back"))) continue;
                double tx=ox-p[i], ty=oy-p[i+1], tz=oz-p[i+2];
                double u=(tx*px+ty*py+tz*pz)/det;
                if (u < -1e-9 || u > 1+1e-9) continue;
                double qx=ty*az-tz*ay, qy=tz*ax-tx*az, qz=tx*ay-ty*ax;
                double v=(direction.x*qx+direction.y*qy+direction.z*qz)/det;
                if (v < -1e-9 || u+v > 1+1e-9) continue;
                double t=(bx*qx+by*qy+bz*qz)/det;
                if (t > 1e-7 && (t < closest || (t == closest && (best == null || s.id().compareTo(best.id()) < 0)))) {
                    best=s; closest=t;
                }
            }
        }
        return best==null?null:new Hit(best,eye.add(direction.scale(closest)));
    }

    private static boolean intersects(SurfaceModel.Bounds b, Vec3 o, Vec3 d, double reach) {
        double near = 0, far = reach;
        double[] min = {b.minX(), b.minY(), b.minZ()}, max = {b.maxX(), b.maxY(), b.maxZ()};
        double[] origin = {o.x,o.y,o.z}, direction = {d.x,d.y,d.z};
        for (int i=0; i<3; i++) {
            if (Math.abs(direction[i]) < 1e-15) {
                if (origin[i] < min[i] || origin[i] > max[i]) return false;
            } else {
                double a=(min[i]-origin[i])/direction[i], z=(max[i]-origin[i])/direction[i];
                near=Math.max(near,Math.min(a,z)); far=Math.min(far,Math.max(a,z));
                if (far < near) return false;
            }
        }
        return true;
    }
}
