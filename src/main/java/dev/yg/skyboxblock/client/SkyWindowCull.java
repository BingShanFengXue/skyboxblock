package dev.yg.skyboxblock.client;

import org.joml.Matrix4fc;

/** Conservative side-plane cull for one world-space unit cube in camera-relative coordinates. */
public final class SkyWindowCull {
    private static final double CLIP_EPSILON = 1.0e-4;

    private SkyWindowCull() { }

    /**
     * Return true only when all eight cube corners are beyond the same left/right/top/bottom side
     * plane. Near/far and portal clip planes are deliberately ignored. Any non-finite or near-zero
     * homogeneous w fails open, as do mirrored/portal callers which disable this test entirely.
     */
    public static boolean outsideSidePlanes(int blockX, int blockY, int blockZ,
                                            double cameraX, double cameraY, double cameraZ,
                                            Matrix4fc clipFromCamera) {
        return outsideSidePlanesAabb(blockX,blockY,blockZ,blockX+1,blockY+1,blockZ+1,
                cameraX,cameraY,cameraZ,clipFromCamera);
    }

    /** Conservatively cull an axis-aligned box only when all corners lie beyond one side plane. */
    public static boolean outsideSidePlanesAabb(int minX,int minY,int minZ,int maxX,int maxY,int maxZ,
                                                double cameraX,double cameraY,double cameraZ,Matrix4fc clipFromCamera) {
        if(clipFromCamera==null || !Double.isFinite(cameraX) || !Double.isFinite(cameraY) || !Double.isFinite(cameraZ)
                || minX>=maxX || minY>=maxY || minZ>=maxZ)return false;
        boolean left=true,right=true,bottom=true,top=true;
        for(int corner=0;corner<8;corner++) {
            double x=((corner&1)==0?minX:maxX)-cameraX;
            double y=((corner&2)==0?minY:maxY)-cameraY;
            double z=((corner&4)==0?minZ:maxZ)-cameraZ;
            double cx=clipFromCamera.m00()*x+clipFromCamera.m10()*y+clipFromCamera.m20()*z+clipFromCamera.m30();
            double cy=clipFromCamera.m01()*x+clipFromCamera.m11()*y+clipFromCamera.m21()*z+clipFromCamera.m31();
            double cw=clipFromCamera.m03()*x+clipFromCamera.m13()*y+clipFromCamera.m23()*z+clipFromCamera.m33();
            if(!Double.isFinite(cx)||!Double.isFinite(cy)||!Double.isFinite(cw)||cw<=1.0e-6)return false;
            double epsilon=CLIP_EPSILON*Math.max(1D,Math.abs(cw));
            left &= cx < -cw-epsilon;right &= cx > cw+epsilon;
            bottom &= cy < -cw-epsilon;top &= cy > cw+epsilon;
            if(!left&&!right&&!bottom&&!top)return false;
        }
        return left||right||bottom||top;
    }

    /** Portal/mirror or otherwise uncertain matrix paths explicitly fail open. */
    public static boolean visible(boolean allowSideCull, int blockX, int blockY, int blockZ,
                                  double cameraX, double cameraY, double cameraZ, Matrix4fc clipFromCamera) {
        return !allowSideCull || !outsideSidePlanes(blockX, blockY, blockZ,
                cameraX, cameraY, cameraZ, clipFromCamera);
    }
}
