package dev.yg.skyboxblock.client;

/** Appends packed section-local XYZ triples to a pre-sized camera-relative batch. */
final class SkySectionVertexWriter {
    private SkySectionVertexWriter() { }

    static int appendRelative(float[] source,int start,int end,float[] target,int write,
                              int originX,int originY,int originZ,double cameraX,double cameraY,double cameraZ) {
        for(int i=start;i<end;i+=3,write+=3) {
            target[write]=SkyRenderMath.relativeGridVertex(originX,source[i],cameraX);
            target[write+1]=SkyRenderMath.relativeGridVertex(originY,source[i+1],cameraY);
            target[write+2]=SkyRenderMath.relativeGridVertex(originZ,source[i+2],cameraZ);
        }
        return write;
    }
}
