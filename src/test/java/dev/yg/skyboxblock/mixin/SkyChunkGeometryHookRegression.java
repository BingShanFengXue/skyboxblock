package dev.yg.skyboxblock.mixin;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

/** Classfile-level regression: confirms the production mixin targets the actual 1.21.1 hook descriptor. */
public final class SkyChunkGeometryHookRegression {
    public static void main(String[] args) throws IOException {
        String resource="/dev/yg/skyboxblock/mixin/SkyChunkGeometryMixin.class";
        byte[] bytes;
        try(var stream=SkyChunkGeometryHookRegression.class.getResourceAsStream(resource)) {
            if(stream==null)throw new AssertionError("compiled mixin class missing: "+resource);
            bytes=stream.readAllBytes();
        }
        if(bytes.length<10 || bytes[0]!=(byte)0xca || bytes[1]!=(byte)0xfe || bytes[2]!=(byte)0xba || bytes[3]!=(byte)0xbe)
            throw new AssertionError("mixin class resource is not a classfile");
        String constants=new String(bytes,StandardCharsets.ISO_8859_1);
        require(constants,"setBlockState(Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;Z)Lnet/minecraft/world/level/block/state/BlockState;", "target method descriptor");
        require(constants,"skyboxblock$invalidateSkyGeometry","injected hook callback");
        require(constants,"invalidateGeometry","position-aware invalidation call");
        System.out.println("SkyChunkGeometryHookRegression: 4 classfile checks passed");
    }
    private static void require(String haystack,String needle,String label) {
        if(!haystack.contains(needle))throw new AssertionError("missing "+label+": "+needle);
    }
}
