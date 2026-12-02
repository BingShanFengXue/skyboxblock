package dev.yg.skyboxblock.mixin;

import dev.yg.skyboxblock.SkyBlockEntity;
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

/** Client world block-state writes invalidate cached face masks and root sky meshes before mutation. */
@Mixin(LevelChunk.class)
abstract class SkyChunkGeometryMixin {
    @Shadow @Final Level level;

    @Inject(method="setBlockState(Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;Z)Lnet/minecraft/world/level/block/state/BlockState;",
            at=@At("HEAD"))
    private void skyboxblock$invalidateSkyGeometry(BlockPos pos,BlockState state,boolean moved,
                                                   CallbackInfoReturnable<BlockState> cir) {
        if(level.isClientSide) SkyBlockEntity.invalidateGeometry(level,pos);
    }
}
