package dev.yg.skyboxblock.client;

import dev.yg.skyboxblock.SkySkin;
import dev.yg.skyboxblock.SkyStyle;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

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
        vertexWriter();
        zeroLengthSlices(skin);
        productionWriterCall();
        System.out.println("SkySectionGeometryCacheRegression: PASS "+checks+" checks (local mesh, cache reuse, world isolation, edit/epoch invalidation, vertex writer)");
        return checks;
    }

    private static void vertexWriter() {
        float[] source=new float[3+17*3+3];
        Arrays.fill(source,Float.intBitsToFloat(0x80000000));
        for(int p=0;p<=16;p++) {
            int i=3+p*3;
            source[i]=p;source[i+1]=16-p;source[i+2]=(p*7+3)%17;
        }
        int[][] origins={{0,0,0},{-32,-64,-16},{29_999_984,-64,-30_000_000},{-30_000_000,320,29_999_984}};
        for(int[] o:origins) {
            checkAgainstOldLoop(source,3,source.length-3,o,o[0]+.2,o[1]-.375,o[2]+.0078125);
            checkAgainstOldLoop(source,3,source.length-3,o,-.2,1.0/3.0,-15.875);
            checkAgainstOldLoop(source,3,3,o,-.2,1.0/3.0,-15.875);

            // The last block of one section ends at 16; its neighbor starts at local 0.
            float[] edge=new float[12];
            int next=SkySectionVertexWriter.appendRelative(new float[]{15,15,15,16,16,16},0,6,edge,0,
                    o[0],o[1],o[2],o[0]+.2,o[1]-.375,o[2]+.125);
            int end=SkySectionVertexWriter.appendRelative(new float[]{0,0,0,1,1,1},0,6,edge,next,
                    o[0]+16,o[1]+16,o[2]+16,o[0]+.2,o[1]-.375,o[2]+.125);
            check(next==6&&end==12,"successive slices advance the same cursor");
            for(int axis=0;axis<3;axis++)check(sameBits(edge[3+axis],edge[6+axis]),
                    "section 15/16 boundary shares identical grid endpoint bits on axis "+axis);
        }

        SkyWindowRenderer.PositionBatch batch=new SkyWindowRenderer.PositionBatch(4);
        batch.data[0]=-0F;batch.data[1]=2F;batch.data[2]=3F;batch.count=3;
        float[] initial=batch.data;
        int length=18;
        try {
            var ensure=SkyWindowRenderer.PositionBatch.class.getDeclaredMethod("ensure",int.class);
            ensure.setAccessible(true);
            ensure.invoke(batch,length);
        } catch(ReflectiveOperationException failure) {
            throw new AssertionError("could not invoke production batch capacity check",failure);
        }
        check(batch.data!=initial&&batch.data.length>=batch.count+length,"one production capacity check grows for the whole slice");
        float[] expected=Arrays.copyOf(initial,batch.data.length);
        oldAppend(source,3,3+length,expected,batch.count,29_999_984,-64,0,29_999_984.2,-64.125,.375);
        batch.count=SkySectionVertexWriter.appendRelative(source,3,3+length,batch.data,batch.count,
                29_999_984,-64,0,29_999_984.2,-64.125,.375);
        check(batch.count==3+length&&sameBits(expected,batch.data),"grown batch preserves existing data and the exact appended order");
    }

    private static void checkAgainstOldLoop(float[] source,int start,int end,int[] o,double cx,double cy,double cz) {
        int write=5;
        float[] actual=new float[write+end-start+7];
        Arrays.fill(actual,-0F);
        float[] expected=actual.clone();
        oldAppend(source,start,end,expected,write,o[0],o[1],o[2],cx,cy,cz);
        int cursor=SkySectionVertexWriter.appendRelative(source,start,end,actual,write,o[0],o[1],o[2],cx,cy,cz);
        check(cursor==write+end-start&&sameBits(expected,actual),
                "writer matches the old XYZ loop bitwise, including prefix and suffix outside the slice");
    }

    private static void oldAppend(float[] source,int start,int end,float[] target,int write,
                                  int ox,int oy,int oz,double cx,double cy,double cz) {
        // Oracle: original collectSectionMeshes write loop, excluding per-vertex capacity checks.
        for(int i=start;i<end;i+=3) {
            target[write++]=SkyRenderMath.relativeGridVertex(ox,source[i],cx);
            target[write++]=SkyRenderMath.relativeGridVertex(oy,source[i+1],cy);
            target[write++]=SkyRenderMath.relativeGridVertex(oz,source[i+2],cz);
        }
    }

    private static boolean sameBits(float a,float b) { return Float.floatToRawIntBits(a)==Float.floatToRawIntBits(b); }
    private static boolean sameBits(float[] a,float[] b) {
        if(a.length!=b.length)return false;
        for(int i=0;i<a.length;i++)if(!sameBits(a[i],b[i]))return false;
        return true;
    }

    private static void zeroLengthSlices(SkySkin skin) {
        var builder=new SkySectionGeometryCache.Builder();
        builder.addBlock(skin,14,1,2,new float[0],0,0);
        var empty=builder.finish();
        check(empty.blockCount()==1&&empty.blocks().size()==1&&empty.blocks().getFirst().length()==0
                &&empty.vertexCount(skin)==0&&empty.vertices().isEmpty(),
                "fully culled block remains a counted slice without a vertex batch");
        builder.addBlock(skin,15,1,2,new float[18],0,18);
        builder.addBlock(skin,15,1,3,new float[0],0,0);
        var mixed=builder.finish();
        check(mixed.blockCount()==3&&mixed.blocks().size()==3&&mixed.vertexCount(skin)==6
                &&mixed.blocks().get(1).offset()==0&&mixed.blocks().get(2).offset()==18
                &&mixed.blocks().get(2).length()==0,
                "empty slices count as blocks without consuming faces or packed offsets");
    }

    private static void productionWriterCall() {
        String renderer="dev/yg/skyboxblock/client/SkyWindowRenderer";
        List<String> events=new ArrayList<>();
        try(var stream=SkySectionGeometryCacheRegression.class.getResourceAsStream("/"+renderer+".class")) {
            if(stream==null)throw new AssertionError("missing production renderer class");
            new ClassReader(stream).accept(new ClassVisitor(Opcodes.ASM9) {
                @Override public MethodVisitor visitMethod(int access,String name,String desc,String signature,String[] exceptions) {
                    if(!name.equals("collectSectionMeshes"))return null;
                    return new MethodVisitor(Opcodes.ASM9) {
                        @Override public void visitMethodInsn(int opcode,String owner,String method,String desc,boolean iface) {
                            if(owner.equals(renderer+"$PositionBatch")&&method.equals("ensure")&&desc.equals("(I)V"))events.add("ensure");
                            if(opcode==Opcodes.INVOKESTATIC&&owner.equals("dev/yg/skyboxblock/client/SkySectionVertexWriter")
                                    &&method.equals("appendRelative")&&desc.equals("([FII[FIIIIDDD)I"))events.add("append");
                            if(owner.equals("dev/yg/skyboxblock/client/SkyRenderMath")&&method.equals("relativeGridVertex"))events.add("legacy");
                        }
                        @Override public void visitFieldInsn(int opcode,String owner,String field,String desc) {
                            if(opcode==Opcodes.PUTFIELD&&owner.equals(renderer+"$Frame")
                                    &&(field.equals("fallbackEntities")||field.equals("culledFaces")||field.equals("faces")
                                        ||field.equals("sectionBlockCount")))events.add(field);
                        }
                    };
                }
            },ClassReader.SKIP_DEBUG|ClassReader.SKIP_FRAMES);
        } catch(IOException failure) {
            throw new AssertionError("could not inspect production writer call",failure);
        }
        check(events.equals(List.of("fallbackEntities","culledFaces","faces","ensure","append","sectionBlockCount")),
                "production collection tallies blocks/faces and uses one capacity check and the actual writer: "+events);
    }

    private static SkySectionGeometryCache.Mesh mesh(SkySkin skin) {
        SkySectionGeometryCache.Builder builder=new SkySectionGeometryCache.Builder();
        builder.addBlock(skin,15,0,0,new float[]{0,1,0, 0,1,1, 1,1,1, 0,1,0, 1,1,1, 1,1,0},0,18);
        return builder.finish();
    }
}
