package dev.yg.skyboxblock.surface.network;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

public record SurfaceSyncPayload(long transferId, int index, int total, String json) implements CustomPacketPayload {
    public static final Type<SurfaceSyncPayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath("skyboxblock", "surface_sync"));
    public static final StreamCodec<RegistryFriendlyByteBuf, SurfaceSyncPayload> CODEC = new StreamCodec<>() {
        @Override public SurfaceSyncPayload decode(RegistryFriendlyByteBuf b) { return new SurfaceSyncPayload(b.readVarLong(), b.readVarInt(), b.readVarInt(), b.readUtf(SurfaceWire.MAX_CHUNK_CHARS)); }
        @Override public void encode(RegistryFriendlyByteBuf b, SurfaceSyncPayload p) { b.writeVarLong(p.transferId); b.writeVarInt(p.index); b.writeVarInt(p.total); b.writeUtf(p.json, SurfaceWire.MAX_CHUNK_CHARS); }
    };
    @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
}
