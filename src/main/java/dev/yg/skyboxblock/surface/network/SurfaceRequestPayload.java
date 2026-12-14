package dev.yg.skyboxblock.surface.network;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

public record SurfaceRequestPayload(long requestId, long expectedRevision, String action, String target, String json) implements CustomPacketPayload {
    public static final Type<SurfaceRequestPayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath("skyboxblock", "surface_request"));
    public static final StreamCodec<RegistryFriendlyByteBuf, SurfaceRequestPayload> CODEC = new StreamCodec<>() {
        @Override public SurfaceRequestPayload decode(RegistryFriendlyByteBuf b) { return new SurfaceRequestPayload(b.readVarLong(), b.readVarLong(), b.readUtf(32), b.readUtf(SurfaceWire.MAX_TARGET_CHARS), b.readUtf(SurfaceWire.MAX_REQUEST_JSON_CHARS)); }
        @Override public void encode(RegistryFriendlyByteBuf b, SurfaceRequestPayload p) { b.writeVarLong(p.requestId); b.writeVarLong(p.expectedRevision); b.writeUtf(p.action, 32); b.writeUtf(p.target, SurfaceWire.MAX_TARGET_CHARS); b.writeUtf(p.json, SurfaceWire.MAX_REQUEST_JSON_CHARS); }
    };
    @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
}
