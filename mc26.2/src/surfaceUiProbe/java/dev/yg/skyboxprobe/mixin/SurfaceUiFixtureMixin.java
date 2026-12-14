package dev.yg.skyboxprobe.mixin;
import com.google.gson.JsonObject;
import dev.yg.skyboxblock.client.surface.SurfaceUiProbe;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
@Mixin(targets="dev.yg.skyboxblock.client.SurfaceFixtureActions",remap=false)
public abstract class SurfaceUiFixtureMixin {
    @Inject(method="apply",at=@At("HEAD"),cancellable=true,remap=false)
    private static void gui(Minecraft mc,JsonObject request,CallbackInfo ci) throws Exception {
        if(request.has("guiScenario")){SurfaceUiProbe.apply(mc,request);ci.cancel();}
    }
    @Inject(method="state",at=@At("RETURN"),remap=false)
    private static void state(Minecraft mc,CallbackInfoReturnable<JsonObject> result){result.getReturnValue().add("guiDetails",SurfaceUiProbe.details(mc));}
}
