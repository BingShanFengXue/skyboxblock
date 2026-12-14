package dev.yg.skyboxblock.client;

import org.joml.Matrix4fc;

/** CPU-only geometry rules shared by the two renderers. */
final class SkyGeometryMath {
    private SkyGeometryMath() {}

    record HistoryKey(long blockEpoch, long surfaceRevision, Object preview, long signature) {}

    static long contribution(long id, int material, int topology) {
        long x = id ^ (0x9e3779b97f4a7c15L * (material + 1L)) ^ (0xd6e8feb86659fd93L * topology);
        x ^= x >>> 33; x *= 0xff51afd7ed558ccdL;
        x ^= x >>> 33; x *= 0xc4ceb9fe1a85ec53L;
        return x ^ (x >>> 33);
    }

    /** Core vertices are local doubles, CCW. Reverse each triangle in place in the output only. */
    static int appendSurface(float[] out, int offset, double[] local, double x, double y, double z, boolean back) {
        for (int i = 0; i < local.length; i += 9) {
            for (int vertex = 0; vertex < 3; vertex++) {
                int j = i + 3 * (back && vertex != 0 ? 3 - vertex : vertex);
                out[offset++] = (float)(x + local[j]);
                out[offset++] = (float)(y + local[j + 1]);
                out[offset++] = (float)(z + local[j + 2]);
            }
        }
        return offset;
    }

    static boolean containsSection(int x, int y, int z, double cx, double cy, double cz,
                                   double distanceSquared, Matrix4fc clip) {
        double dx = Math.max(Math.abs(x + .5 - cx), Math.abs(x + 15.5 - cx));
        double dy = Math.max(Math.abs(y + .5 - cy), Math.abs(y + 15.5 - cy));
        double dz = Math.max(Math.abs(z + .5 - cz), Math.abs(z + 15.5 - cz));
        if (!(dx*dx + dy*dy + dz*dz < distanceSquared)) return false;
        if (clip == null) return true;
        // A strict convex inclusion test: each unit cube lies in this enclosing section box.
        // Keep a margin for arithmetic differences against the unchanged per-block test.
        for (int corner = 0; corner < 8; corner++) {
            double rx = x + ((corner & 1) == 0 ? 0 : 16.0) - cx;
            double ry = y + ((corner & 2) == 0 ? 0 : 16.0) - cy;
            double rz = z + ((corner & 4) == 0 ? 0 : 16.0) - cz;
            double px = clip.m00()*rx + clip.m10()*ry + clip.m20()*rz + clip.m30();
            double py = clip.m01()*rx + clip.m11()*ry + clip.m21()*rz + clip.m31();
            double w = clip.m03()*rx + clip.m13()*ry + clip.m23()*rz + clip.m33();
            double error = Math.abs(clip.m00()*rx) + Math.abs(clip.m10()*ry) + Math.abs(clip.m20()*rz) + Math.abs(clip.m30())
                    + Math.abs(clip.m01()*rx) + Math.abs(clip.m11()*ry) + Math.abs(clip.m21()*rz) + Math.abs(clip.m31())
                    + Math.abs(clip.m03()*rx) + Math.abs(clip.m13()*ry) + Math.abs(clip.m23()*rz) + Math.abs(clip.m33());
            double margin = 1e-4 * Math.max(1, w) + 1e-12 * error;
            if (!(Double.isFinite(w) && w - margin > 1e-6 && Math.abs(px) < w - margin && Math.abs(py) < w - margin))
                return false;
        }
        return true;
    }
}
