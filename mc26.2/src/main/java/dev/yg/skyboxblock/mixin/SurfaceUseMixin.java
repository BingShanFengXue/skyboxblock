package dev.yg.skyboxblock.mixin;

import dev.yg.skyboxblock.client.surface.SurfaceEditorClient;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Claim editor gestures before vanilla can send a block/entity interaction or try the other hand. */
@Mixin(Minecraft.class)
abstract class SurfaceUseMixin {
    @Inject(method = "startUseItem", at = @At("HEAD"), cancellable = true)
    private void skyboxblock$useEditor(CallbackInfo ci) {
        if (SurfaceEditorClient.interceptUse()) ci.cancel();
    }
}
