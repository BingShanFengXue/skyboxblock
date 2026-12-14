package dev.yg.skyboxblock.surface.network;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

public record SurfaceResultPayload(long requestId, boolean success, String message) implements CustomPacketPayload {
    public static final Type<SurfaceResultPayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath("skyboxblock", "surface_result"));
    public static final StreamCodec<RegistryFriendlyByteBuf, SurfaceResultPayload> CODEC = new StreamCodec<>() {
        @Override public SurfaceResultPayload decode(RegistryFriendlyByteBuf b) { return new SurfaceResultPayload(b.readVarLong(), b.readBoolean(), b.readUtf(SurfaceWire.MAX_RESULT_CHARS)); }
        @Override public void encode(RegistryFriendlyByteBuf b, SurfaceResultPayload p) { b.writeVarLong(p.requestId); b.writeBoolean(p.success); b.writeUtf(p.message, SurfaceWire.MAX_RESULT_CHARS); }
    };
    @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
}
