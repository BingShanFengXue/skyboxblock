package dev.yg.skyboxblock.client;

import java.util.Arrays;
import java.util.Random;
import org.joml.Matrix4f;

/** Runs without Minecraft or OpenGL. */
public final class SkySurfaceGeometryRegression {
    private static int cases;
    public static void main(String[] args) {
        double center = 29_999_999.875, camera = 29_999_999.75;
        double[] vertices = { .0625,0,0, .25,0,0, .0625,1,0, 0,0,1, 0,1,1, 0,0,2 };
        float[] front = new float[20], back = new float[20];
        check(SkyGeometryMath.appendSurface(front,1,vertices,center-camera,0,0,false)==19,
                "append respects output offsets");
        SkyGeometryMath.appendSurface(back,1,vertices,center-camera,0,0,true);
        check(front[1]==.1875f && front[4]==.375f,
                "far-coordinate translation subtracts camera in double before float conversion");
        check(front[0]==0 && front[19]==0,"append preserves adjacent ranges");
        for(int i=1;i<19;i+=9) {
            check(Arrays.equals(Arrays.copyOfRange(front,i,i+3),Arrays.copyOfRange(back,i,i+3)),
                    "triangle first vertex preserved");
            check(Arrays.equals(Arrays.copyOfRange(front,i+3,i+6),Arrays.copyOfRange(back,i+6,i+9))
                    && Arrays.equals(Arrays.copyOfRange(front,i+6,i+9),Arrays.copyOfRange(back,i+3,i+6)),
                    "each triangle reverses independently, not the whole curved surface");
        }
        long signature=SkyGeometryMath.contribution(42,2,18);
        var history=new SkyGeometryMath.HistoryKey(11,5,"preview A",signature);
        check(history.equals(new SkyGeometryMath.HistoryKey(11,5,new String("preview A"),signature)),
                "stationary cache hit keeps history");
        check(!history.equals(new SkyGeometryMath.HistoryKey(12,5,"preview A",signature)),
                "same count/material/position section rebuild loses history on terrain epoch change");
        check(!history.equals(new SkyGeometryMath.HistoryKey(11,6,"preview A",signature)),
                "server document revision invalidates history");
        check(!history.equals(new SkyGeometryMath.HistoryKey(11,5,"preview B",signature)),
                "uncommitted preview change invalidates history");
        check(!history.equals(new SkyGeometryMath.HistoryKey(11,5,"preview A",SkyGeometryMath.contribution(43,2,18))),
                "same counts but different accepted section positions invalidate history");
        check(signature!=SkyGeometryMath.contribution(42,3,18),"material ownership affects signature");
        var random=new Random(20261212); int proven=0;
        for(int i=0;i<400;i++) {
            int ox=i%2==0?29_999_984:-29_999_984, oy=-64, oz=-64-16*(i%4);
            double cx=ox+8+(random.nextDouble()-.5)*80, cy=oy+8+(random.nextDouble()-.5)*80, cz=8;
            double distance=64+random.nextDouble()*256;double limit=distance*distance;
            Matrix4f clip=new Matrix4f().perspective((float)(.4+random.nextDouble()*1.3),1,0.05f,1024);
            if(!SkyGeometryMath.containsSection(ox,oy,oz,cx,cy,cz,limit,clip))continue;
            proven++;
            for(int x=ox;x<ox+16;x++)for(int y=oy;y<oy+16;y++)for(int z=oz;z<oz+16;z++) {
                double dx=x+.5-cx,dy=y+.5-cy,dz=z+.5-cz;
                check(dx*dx+dy*dy+dz*dz<limit && !SkyWindowCull.outsideSidePlanes(x,y,z,cx,cy,cz,clip),
                        "whole-section accepted implies old per-block acceptance for every member");
            }
        }
        check(proven>100,"positive fast-path coverage");
        check(!SkyGeometryMath.containsSection(0,0,0,.5,.5,.5,675,null),"exact strict distance boundary falls back");
        check(!SkyGeometryMath.containsSection(0,0,-16,8,8,0,4096,new Matrix4f().perspective(1,1,.05f,100)),
                "camera plane crossing falls back");
        check(!SkyGeometryMath.containsSection(0,0,0,8,8,8,4096,new Matrix4f().m00(Float.NaN)),
                "nonfinite matrix falls back");
        sectionIndex();
        System.out.println("SkySurfaceGeometryRegression: "+cases+" checks, "+proven+" proven section cases");
    }

    private static void sectionIndex() {
        var index=new dev.yg.skyboxblock.SkyBlockSectionIndex<Object>();
        Object world=new Object(), otherWorld=new Object(), member=new Object();
        var handles=new java.util.LinkedHashMap<SkySectionGeometryCache.SectionKey,dev.yg.skyboxblock.SkyBlockSectionIndex.Handle<Object>>();
        var random=new Random(20261212);
        for(int i=0;i<1536;i++) {
            int x=random.nextInt(-16,17)*16,y=random.nextInt(-4,5)*16,z=random.nextInt(-16,17)*16;
            var key=SkySectionGeometryCache.SectionKey.atBlock(x,y,z);
            if(!handles.containsKey(key))handles.put(key,index.add(world,x,y,z,member));
        }
        index.add(otherWorld,-16,0,-16,member);
        for(int i=0;i<400;i++) {
            double x=i==0?-16:random.nextInt(-256,257)+random.nextDouble();
            double z=i==0?-16:random.nextInt(-256,257)+random.nextDouble();
            double radius=i==0?0:i==1?Double.MAX_VALUE:random.nextDouble()*128;
            int minX=(int)Math.floor((x-radius)/16),maxX=(int)Math.floor((x+radius)/16);
            int minZ=(int)Math.floor((z-radius)/16),maxZ=(int)Math.floor((z+radius)/16);
            var expected=new java.util.HashSet<SkySectionGeometryCache.SectionKey>();
            for(var key:handles.keySet())if(key.x()>=minX && key.x()<=maxX && key.z()>=minZ && key.z()<=maxZ)expected.add(key);
            check(index.near(world,x,z,radius).equals(expected),"range index equals old full scan after insert/remove");
            if(i%2==0) {
                var it=handles.entrySet().iterator();
                var entry=it.next();index.remove(entry.getValue());it.remove();
            }
        }
        check(index.near(otherWorld,-16,-16,0).equals(java.util.Set.of(new SkySectionGeometryCache.SectionKey(-1,0,-1))),
                "world isolation at negative section boundary");
        for(var handle:handles.values())index.remove(handle);
        check(index.near(world,0,0,Double.MAX_VALUE).isEmpty(),"final removal clears range buckets");
    }
    private static void check(boolean result,String label) {cases++;if(!result)throw new AssertionError(label);}
}
