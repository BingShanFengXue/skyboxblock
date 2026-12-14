package dev.yg.skyboxblock.surface;

import java.util.LinkedHashMap;
import dev.yg.skyboxblock.surface.SurfaceModel.Bounds;
import dev.yg.skyboxblock.surface.SurfaceModel.Mesh;
import dev.yg.skyboxblock.surface.SurfaceModel.Spec;

final class SurfaceGeometry {
    private static final int MAX_CACHED_DOUBLES = 4_194_304;
    private static final int MAX_CACHE_ENTRIES = 512;
    private static final LinkedHashMap<Key, Local> CACHE = new LinkedHashMap<>(32, 0.75f, true);
    private static int cachedDoubles;

    private SurfaceGeometry() {}

    static int triangles(Spec s) {
        return switch (s.shape()) {
            case "plane" -> 2;
            case "cylinder" -> 2 * s.segments();
            case "sphere" -> s.segments() * (2 * s.rings() - (s.latitudeMin() == -90 ? 1 : 0)
                    - (s.latitudeMax() == 90 ? 1 : 0));
            default -> throw new AssertionError(s.shape());
        };
    }

    static Mesh mesh(Spec s) {
        Local local = cached(s);
        Bounds b = local.bounds();
        return new Mesh(local.positions(), new Bounds(s.x() + b.minX(), s.y() + b.minY(), s.z() + b.minZ(),
                s.x() + b.maxX(), s.y() + b.maxY(), s.z() + b.maxZ()), local.positions().length / 9);
    }

    private static synchronized Local cached(Spec s) {
        boolean plane = s.shape().equals("plane"), sphere = s.shape().equals("sphere");
        Key key = new Key(s.shape(), plane ? s.width() : s.radius(), sphere ? 0 : s.height(), plane ? 0 : s.arc(),
                sphere ? s.latitudeMin() : 0, sphere ? s.latitudeMax() : 0, plane ? 0 : s.segments(), sphere ? s.rings() : 0,
                angle(s.yaw()), angle(s.pitch()), angle(s.roll()));
        Local found = CACHE.get(key);
        if (found != null) return found;
        Local local = build(s, rotation(key.yaw(), key.pitch(), key.roll()));
        CACHE.put(key, local);
        cachedDoubles += local.positions().length;
        while (cachedDoubles > MAX_CACHED_DOUBLES || CACHE.size() > MAX_CACHE_ENTRIES) {
            var it = CACHE.entrySet().iterator();
            cachedDoubles -= it.next().getValue().positions().length;
            it.remove();
        }
        return local;
    }

    private record Key(String shape, double widthOrRadius, double height, double arc, double latitudeMin,
                       double latitudeMax, int segments, int rings, double yaw, double pitch, double roll) {}
    private record Local(double[] positions, Bounds bounds) {}

    private static Local build(Spec s, Rotation r) {
        double[] p = new double[triangles(s) * 9];
        if (s.shape().equals("plane")) {
            double w = s.width() / 2, h = s.height() / 2;
            double[] corners = {-w, -h, 0, w, -h, 0, w, h, 0, -w, h, 0};
            for (int n = 0; n < corners.length; n += 3) r.rotate(corners, n);
            emit(p, 0, corners, 0, 3, 6);
            emit(p, 9, corners, 0, 6, 9);
        } else {
            boolean sphere = s.shape().equals("sphere");
            boolean south = sphere && s.latitudeMin() == -90, north = sphere && s.latitudeMax() == 90;
            // Cylinders are linear in height; only spheres need vertical subdivision.
            int bands = sphere ? s.rings() : 1;
            int stride = (s.segments() + 1) * 3;
            double[] grid = new double[(bands + 1) * stride];
            for (int j = 0; j <= bands; j++) {
                double v = (double) j / bands;
                double latitude = Math.toRadians(s.latitudeMin() + v * (s.latitudeMax() - s.latitudeMin()));
                boolean pole = j == 0 && south || j == bands && north;
                double y = sphere ? (pole ? (j == 0 ? -s.radius() : s.radius()) : s.radius() * Math.sin(latitude))
                        : (v - 0.5) * s.height();
                double radius = sphere ? (pole ? 0 : s.radius() * Math.cos(latitude)) : s.radius();
                for (int i = 0; i <= s.segments(); i++) {
                    int off = j * stride + i * 3;
                    if (i > 0 && (pole || i == s.segments() && s.arc() == 360)) {
                        System.arraycopy(grid, j * stride, grid, off, 3);
                    } else {
                        double t = Math.toRadians(((double) i / s.segments() - 0.5) * s.arc());
                        grid[off] = pole ? 0 : radius * Math.sin(t);
                        grid[off + 1] = y;
                        grid[off + 2] = pole ? 0 : radius * Math.cos(t);
                        r.rotate(grid, off);
                    }
                }
            }
            int out = 0;
            for (int j = 0; j < bands; j++) {
                for (int i = 0; i < s.segments(); i++) {
                    int a = j * stride + i * 3, b = a + 3, d = a + stride, c = d + 3;
                    if (!south || j != 0) out = emit(p, out, grid, a, b, c);
                    if (!north || j != bands - 1) out = emit(p, out, grid, a, c, d);
                }
            }
        }
        double loX = p[0], hiX = p[0], loY = p[1], hiY = p[1], loZ = p[2], hiZ = p[2];
        for (int i = 3; i < p.length; i += 3) {
            loX = Math.min(loX, p[i]); hiX = Math.max(hiX, p[i]);
            loY = Math.min(loY, p[i + 1]); hiY = Math.max(hiY, p[i + 1]);
            loZ = Math.min(loZ, p[i + 2]); hiZ = Math.max(hiZ, p[i + 2]);
        }
        return new Local(p, new Bounds(loX, loY, loZ, hiX, hiY, hiZ));
    }

    private static int emit(double[] out, int off, double[] grid, int a, int b, int c) {
        System.arraycopy(grid, a, out, off, 3);
        System.arraycopy(grid, b, out, off + 3, 3);
        System.arraycopy(grid, c, out, off + 6, 3);
        return off + 9;
    }

    private static double angle(double deg) {
        double n = Math.IEEEremainder(deg, 360);
        return n == 0 ? 0 : n == -180 ? 180 : n;
    }

    static Rotation rotation(double yaw, double pitch, double roll) {
        double y = Math.toRadians(angle(yaw)), p = Math.toRadians(angle(pitch)), r = Math.toRadians(angle(roll));
        double cy = Math.cos(y), sy = Math.sin(y), cp = Math.cos(p), sp = Math.sin(p), cr = Math.cos(r), sr = Math.sin(r);
        // R_y(-yaw) * R_x(pitch) * R_z(roll).
        return new Rotation(cy * cr - sy * sp * sr, -cy * sr - sy * sp * cr, -sy * cp,
                cp * sr, cp * cr, -sp, sy * cr + cy * sp * sr, -sy * sr + cy * sp * cr, cy * cp);
    }

    record Rotation(double a, double b, double c, double d, double e, double f, double g, double h, double i) {
        double x(double x, double y, double z) { return a * x + b * y + c * z; }
        double y(double x, double y, double z) { return d * x + e * y + f * z; }
        double z(double x, double y, double z) { return g * x + h * y + i * z; }

        void rotate(double[] v, int off) {
            double x = v[off], y = v[off + 1], z = v[off + 2];
            v[off] = x(x, y, z); v[off + 1] = y(x, y, z); v[off + 2] = z(x, y, z);
        }

        Rotation compose(Rotation r) {
            return new Rotation(x(r.a, r.d, r.g), x(r.b, r.e, r.h), x(r.c, r.f, r.i),
                    y(r.a, r.d, r.g), y(r.b, r.e, r.h), y(r.c, r.f, r.i),
                    z(r.a, r.d, r.g), z(r.b, r.e, r.h), z(r.c, r.f, r.i));
        }

        double[] angles() {
            double cp = Math.hypot(c, i);
            // At gimbal lock set roll to zero and fold it into yaw.
            return new double[] { Math.toDegrees(cp > 1e-12 ? Math.atan2(-c, i) : Math.atan2(g, a)),
                    Math.toDegrees(Math.atan2(-f, cp)), cp > 1e-12 ? Math.toDegrees(Math.atan2(d, e)) : 0 };
        }
    }
}
