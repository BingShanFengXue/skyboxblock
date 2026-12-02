package dev.yg.skyboxblock.mixin;

import dev.yg.skyboxblock.client.SkySectionGeometryCache;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Client block writes invalidate face masks and cached sky-window geometry. */
@Mixin(LevelChunk.class)
abstract class SkyChunkGeometryMixin {
    @Shadow @Final private Level level;

    @Inject(method="setBlockState(Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;I)Lnet/minecraft/world/level/block/state/BlockState;",
            at=@At("HEAD"))
    private void skyboxblock$invalidateSkyGeometry(BlockPos pos,BlockState state,int flags,
                                                   CallbackInfoReturnable<BlockState> cir) {
        if(level.isClientSide()) {
            SkySectionGeometryCache.invalidateAround(level,pos.getX(),pos.getY(),pos.getZ());
            dev.yg.skyboxblock.SkyBlockEntity.invalidateFaceVisibility();
        }
    }
}
