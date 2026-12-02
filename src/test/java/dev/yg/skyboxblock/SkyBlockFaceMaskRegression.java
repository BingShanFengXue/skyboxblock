package dev.yg.skyboxblock;

import net.minecraft.SharedConstants;
import net.minecraft.core.Direction;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

/** Regression for the skin-independent shared-face culling rule on 1.21.1. */
public final class SkyBlockFaceMaskRegression {
    private static int checks;

    public static void main(String[] args) {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();

        BlockState air=Blocks.AIR.defaultBlockState();
        BlockState glass=Blocks.GLASS.defaultBlockState();

        for(Direction direction:Direction.values()) {
            // The two true inputs stand for sky blocks of any two independent skins; skin is not part of the rule.
            check(SkyBlockEntity.cullsSharedSkyBlockFace(true,true),"shared face is culled for same or different skin: "+direction);
            check(!SkyBlockEntity.cullsSharedSkyBlockFace(true,false),"air/ordinary neighbor keeps exposed face: "+direction);
            check(!SkyBlockEntity.cullsSharedSkyBlockFace(false,true),"ordinary own block is outside sky-face culling: "+direction);
            check(!SkyBlockEntity.cullsSharedSkyBlockFace(air,glass),"non-sky block states do not enter sky culling: "+direction);
        }
        System.out.println("SkyBlockFaceMaskRegression: "+checks+" checks passed");
    }

    private static void check(boolean condition,String message) {
        checks++;
        if(!condition) throw new AssertionError(message);
    }
}
