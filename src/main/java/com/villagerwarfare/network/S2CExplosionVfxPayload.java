package com.villagerwarfare.network;

import com.villagerwarfare.VillagerWarfareMod;
import java.util.function.Consumer;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.neoforged.neoforge.network.handling.IPayloadContext;

/**
 * S2C notification emitted when a combat shell / artillery round detonates,
 * triggering long-range (160-block) 3D shockwave domes, fireballs, mushroom smoke plumes,
 * 3D terrain debris chunks, and distance-attenuated camera shake on clients.
 */
public record S2CExplosionVfxPayload(
        double x,
        double y,
        double z,
        float radius,
        byte styleId
) implements CustomPacketPayload {
    public static final byte STYLE_STANDARD_HE = 0;
    public static final byte STYLE_HEAVY_ARTILLERY = 1;
    public static final byte STYLE_PULSE_SIEGE_SHOCK = 2;

    public static final Type<S2CExplosionVfxPayload> TYPE =
            new Type<>(VillagerWarfareMod.id("explosion_vfx"));

    public static final StreamCodec<FriendlyByteBuf, S2CExplosionVfxPayload> STREAM_CODEC =
            new StreamCodec<>() {
                @Override
                public S2CExplosionVfxPayload decode(FriendlyByteBuf buf) {
                    return new S2CExplosionVfxPayload(
                            buf.readDouble(),
                            buf.readDouble(),
                            buf.readDouble(),
                            buf.readFloat(),
                            buf.readByte()
                    );
                }

                @Override
                public void encode(FriendlyByteBuf buf, S2CExplosionVfxPayload value) {
                    buf.writeDouble(value.x());
                    buf.writeDouble(value.y());
                    buf.writeDouble(value.z());
                    buf.writeFloat(value.radius());
                    buf.writeByte(value.styleId());
                }
            };

    private static volatile Consumer<S2CExplosionVfxPayload> clientHandler = payload -> {
    };

    public static void setClientHandler(Consumer<S2CExplosionVfxPayload> handler) {
        clientHandler = handler;
    }

    public static void handleClient(S2CExplosionVfxPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> clientHandler.accept(payload));
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
