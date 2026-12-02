package dev.yg.skyboxblock.client;

import com.mojang.blaze3d.vertex.PoseStack;
import dev.yg.skyboxblock.SkyBlock;
import dev.yg.skyboxblock.SkyBlockEntity;
import dev.yg.skyboxblock.client.state.SkyBoxRenderState;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.feature.ModelFeatureRenderer;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.core.Direction;
import net.minecraft.world.phys.Vec3;

/**
 * Extraction only: sky windows are not entities/materials in the world's lighting pipeline.
 * Geometry is consumed once, in the owning view's opaque pass, before translucent depth copies.
 * No per-vertex screen/equirectangular UVs: those are necessarily wrong under perspective/bob.
 */
public final class SkyBlockEntityRenderer implements BlockEntityRenderer<SkyBlockEntity, SkyBoxRenderState> {
    @Override public SkyBoxRenderState createRenderState() { return new SkyBoxRenderState(); }
    /** The cached root mesh is complete; otherwise preserve the configured range needed by the index fallback. */
    @Override public int getViewDistance() { return SkyWindowRenderer.viewDistanceInView(); }

    @Override public void extractRenderState(SkyBlockEntity entity, SkyBoxRenderState state, float partialTick,
                                             Vec3 cameraPos, ModelFeatureRenderer.CrumblingOverlay crumbling) {
        if(SkyWindowRenderer.reusesGeometryInView()||SkyWindowRenderer.usesSectionGeometryInView()) {
            state.skin=null;
            state.north=state.south=state.east=state.west=state.up=state.down=false;
            return;
        }
        BlockEntityRenderer.super.extractRenderState(entity, state, partialTick, cameraPos, crumbling);
        if (!SkyWindowRenderer.renderSkyboxInView()) {
            state.skin = null;
            return;
        }
        state.skin = !entity.isRemoved() && entity.getBlockState().getBlock() instanceof SkyBlock sky
                ? sky.skin() : null;
        int faces=entity.visibleFaceMask();
        state.north=(faces&(1<<Direction.NORTH.ordinal()))!=0;
        state.south=(faces&(1<<Direction.SOUTH.ordinal()))!=0;
        state.east=(faces&(1<<Direction.EAST.ordinal()))!=0;
        state.west=(faces&(1<<Direction.WEST.ordinal()))!=0;
        state.up=(faces&(1<<Direction.UP.ordinal()))!=0;
        state.down=(faces&(1<<Direction.DOWN.ordinal()))!=0;
    }

    @Override public void submit(SkyBoxRenderState state, PoseStack pose, SubmitNodeCollector collector,
                                 CameraRenderState camera) {
        if (state.skin != null) SkyWindowRenderer.collect(state, pose.last().pose());
    }
}
