package com.villagerwarfare.network;

import com.villagerwarfare.VillagerWarfareMod;
import java.util.function.Consumer;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.neoforged.neoforge.network.handling.IPayloadContext;

/**
 * Lightweight server-to-client visual tracer and impact FX payload for hitscan weapons.
 */
public record S2CTracerPayload(
        float startX,
        float startY,
        float startZ,
        float endX,
        float endY,
        float endZ,
        int colorRgb,
        float width,
        byte hitKind,
        boolean spawnMuzzleFlash
) implements CustomPacketPayload {
    public static final Type<S2CTracerPayload> TYPE = new Type<>(VillagerWarfareMod.id("tracer_fx"));

    private static volatile Consumer<S2CTracerPayload> clientHandler = payload -> {
    };

    public static final StreamCodec<RegistryFriendlyByteBuf, S2CTracerPayload> STREAM_CODEC = StreamCodec.of(
            (buf, payload) -> {
                buf.writeFloat(payload.startX);
                buf.writeFloat(payload.startY);
                buf.writeFloat(payload.startZ);
                buf.writeFloat(payload.endX);
                buf.writeFloat(payload.endY);
                buf.writeFloat(payload.endZ);
                buf.writeInt(payload.colorRgb);
                buf.writeFloat(payload.width);
                buf.writeByte(payload.hitKind);
                buf.writeBoolean(payload.spawnMuzzleFlash);
            },
            buf -> new S2CTracerPayload(
                    buf.readFloat(),
                    buf.readFloat(),
                    buf.readFloat(),
                    buf.readFloat(),
                    buf.readFloat(),
                    buf.readFloat(),
                    buf.readInt(),
                    buf.readFloat(),
                    buf.readByte(),
                    buf.readBoolean()
            )
    );

    public static void setClientHandler(Consumer<S2CTracerPayload> handler) {
        clientHandler = handler;
    }

    public static void handleClient(S2CTracerPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> clientHandler.accept(payload));
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
