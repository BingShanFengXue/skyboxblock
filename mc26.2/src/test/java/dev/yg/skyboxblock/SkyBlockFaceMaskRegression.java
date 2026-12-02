package dev.yg.skyboxblock;

import net.minecraft.core.Direction;
import net.minecraft.SharedConstants;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

import java.io.IOException;
import java.io.InputStream;
import java.util.EnumMap;

/** Guard the cached visibility-mask semantics and geometry-epoch invalidation contract. */
public final class SkyBlockFaceMaskRegression {
    private static int checks;

    public static void main(String[] args) throws Exception {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        BlockState own=Blocks.AIR.defaultBlockState();
        BlockState adjacent=Blocks.STONE.defaultBlockState();
        BlockState ordinary=Blocks.GLASS.defaultBlockState();
        EnumMap<Direction,BlockState> neighbors=new EnumMap<>(Direction.class);
        for(Direction direction:Direction.values()) {
            check(!SkyBlockEntity.faceVisible(own,own,direction,true,true),
                    "same-skin sky blocks suppress their shared face "+direction);
            check(!SkyBlockEntity.faceVisible(own,adjacent,direction,true,true),
                    "different-skin sky blocks suppress their shared interface "+direction);
            check(SkyBlockEntity.faceVisible(own,adjacent,direction,true,false)==Block.shouldRenderFace(own,adjacent,direction),
                    "non-sky neighbors preserve vanilla face rule "+direction);
            neighbors.put(direction,adjacent);
        }
        neighbors.put(Direction.EAST,own);
        neighbors.put(Direction.NORTH,ordinary);
        int[] lookups=new int[Direction.values().length];
        int mask=SkyBlockEntity.computeFaceMask(own,direction -> {
            lookups[direction.ordinal()]++;
            return neighbors.get(direction);
        },state -> state==own);
        for(Direction direction:Direction.values()) {
            boolean expected=SkyBlockEntity.faceVisible(own,neighbors.get(direction),direction,true,neighbors.get(direction)==own);
            check(((mask&(1<<direction.ordinal()))!=0)==expected,"cached mask bit matches face rule "+direction);
            check(lookups[direction.ordinal()]==1,"mask visits each neighbor exactly once "+direction);
        }
        check((mask&(1<<Direction.EAST.ordinal()))==0,"adjacent sky face is suppressed");
        BlockState air=Blocks.AIR.defaultBlockState();
        int differentSkinMask=SkyBlockEntity.computeFaceMask(own,direction -> direction==Direction.EAST?adjacent:air,
                state -> state==own||state==adjacent);
        check((differentSkinMask&(1<<Direction.EAST.ordinal()))==0,
                "different-skin sky blocks suppress the actual cached shared-face mask");
        long before=SkyBlockEntity.faceVisibilityEpoch();
        SkyBlockEntity.invalidateFaceVisibility();
        check(SkyBlockEntity.faceVisibilityEpoch()==before+1,"world geometry changes advance the cache epoch");
        check(invalidatesFaceMasks(SkyBlock.class,"onPlace"),"placing a sky block invalidates face masks");
        check(invalidatesFaceMasks(SkyBlock.class,"neighborChanged"),"neighbor edits invalidate adjacent sky masks");
        check(invalidatesFaceMasks(SkyBlockEntity.class,"setLevel"),"chunk entity load/unload invalidates masks");
        check(invalidatesFaceMasks(SkyBlockEntity.class,"setRemoved"),"removed sky entities invalidate masks");
        check(invalidatesFaceMasks(SkyBlockEntity.class,"setBlockState"),"own block-state changes invalidate masks");
        check(calls(SkyBlockEntity.class,"setBlockState","dev/yg/skyboxblock/SkyBlockEntity","invalidateSection"),
                "block-entity state writes invalidate its local section neighborhood");
        check(calls(SkyBlockEntity.class,"setLevel","dev/yg/skyboxblock/client/SkySectionGeometryCache","registerEntity"),
                "client block-entity load registers weak section membership");
        check(calls(SkyBlockEntity.class,"setRemoved","dev/yg/skyboxblock/client/SkySectionGeometryCache","unregisterEntity"),
                "block-entity removal unregisters section membership");
        check(calls("dev.yg.skyboxblock.mixin.SkyChunkGeometryMixin","skyboxblock$invalidateSkyGeometry",
                        "dev/yg/skyboxblock/client/SkySectionGeometryCache","invalidateAround"),
                "block edits invalidate the current and boundary-adjacent section meshes");
        check(calls("dev.yg.skyboxblock.client.SkyboxBlockClient","*",
                        "dev/yg/skyboxblock/client/SkySectionGeometryCache","invalidateChunk"),
                "chunk load/unload invalidate occupied section meshes in adjacent chunks without dropping the world index");
        System.out.println("SkyBlockFaceMaskRegression: "+checks+" checks passed");
    }

    private static boolean invalidatesFaceMasks(Class<?> type,String methodName) throws IOException {
        String resource=type.getName().replace('.','/')+".class";
        try(InputStream stream=type.getClassLoader().getResourceAsStream(resource)) {
            if(stream==null)return false;
            boolean[] found={false};
            new ClassReader(stream).accept(new ClassVisitor(Opcodes.ASM9) {
                @Override public MethodVisitor visitMethod(int access,String name,String descriptor,String signature,String[] exceptions) {
                    if(!methodName.equals("*")&&!name.equals(methodName))return null;
                    return new MethodVisitor(Opcodes.ASM9) {
                        @Override public void visitMethodInsn(int opcode,String owner,String called,String desc,boolean isInterface) {
                            if(owner.equals("dev/yg/skyboxblock/SkyBlockEntity") && called.equals("invalidateFaceVisibility")) found[0]=true;
                        }
                    };
                }
            },ClassReader.SKIP_FRAMES);
            return found[0];
        }
    }

    private static boolean calls(Class<?> type,String methodName,String calledOwner,String calledName) throws IOException {
        return calls(type.getName(),methodName,calledOwner,calledName);
    }
    private static boolean calls(String className,String methodName,String calledOwner,String calledName) throws IOException {
        String resource=className.replace('.','/')+".class";
        try(InputStream stream=SkyBlockFaceMaskRegression.class.getClassLoader().getResourceAsStream(resource)) {
            if(stream==null)return false;
            boolean[] found={false};
            new ClassReader(stream).accept(new ClassVisitor(Opcodes.ASM9) {
                @Override public MethodVisitor visitMethod(int access,String name,String descriptor,String signature,String[] exceptions) {
                    if(!methodName.equals("*")&&!name.equals(methodName))return null;
                    return new MethodVisitor(Opcodes.ASM9) {
                        @Override public void visitMethodInsn(int opcode,String owner,String called,String desc,boolean isInterface) {
                            if(owner.equals(calledOwner)&&called.equals(calledName))found[0]=true;
                        }
                    };
                }
            },ClassReader.SKIP_FRAMES);
            return found[0];
        }
    }
    private static void check(boolean condition,String message) {
        checks++;
        if(!condition) throw new AssertionError(message);
    }
}
