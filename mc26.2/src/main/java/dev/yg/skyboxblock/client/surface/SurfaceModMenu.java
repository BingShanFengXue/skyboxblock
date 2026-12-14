package dev.yg.skyboxblock.client.surface;

import com.terraformersmc.modmenu.api.ConfigScreenFactory;
import com.terraformersmc.modmenu.api.ModMenuApi;

/** Loaded only through Mod Menu's custom Fabric entrypoint. */
public final class SurfaceModMenu implements ModMenuApi {
    @Override
    public ConfigScreenFactory<?> getModConfigScreenFactory() {
        return SurfaceGridScreen::new;
    }
}
