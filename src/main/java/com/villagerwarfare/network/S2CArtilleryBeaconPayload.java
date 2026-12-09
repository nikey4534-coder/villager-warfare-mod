package com.villagerwarfare.network;

import com.villagerwarfare.VillagerWarfareMod;
import java.util.function.Consumer;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.neoforged.neoforge.network.handling.IPayloadContext;

/**
 * S2C notification emitted when a Bastion Mech's Beacon-Guided Artillery paints a target zone
 * (or cancels an unlaunched strike), triggering the pulsing ground warning ring & laser designator.
 */
public record S2CArtilleryBeaconPayload(
        int beaconId,
        double x,
        double y,
        double z,
        float radius,
        int durationTicks,
        boolean cancelled
) implements CustomPacketPayload {
    public static final Type<S2CArtilleryBeaconPayload> TYPE =
            new Type<>(VillagerWarfareMod.id("artillery_beacon"));

    public static final StreamCodec<FriendlyByteBuf, S2CArtilleryBeaconPayload> STREAM_CODEC =
            new StreamCodec<>() {
                @Override
                public S2CArtilleryBeaconPayload decode(FriendlyByteBuf buf) {
                    return new S2CArtilleryBeaconPayload(
                            buf.readVarInt(),
                            buf.readDouble(),
                            buf.readDouble(),
                            buf.readDouble(),
                            buf.readFloat(),
                            buf.readVarInt(),
                            buf.readBoolean()
                    );
                }

                @Override
                public void encode(FriendlyByteBuf buf, S2CArtilleryBeaconPayload value) {
                    buf.writeVarInt(value.beaconId());
                    buf.writeDouble(value.x());
                    buf.writeDouble(value.y());
                    buf.writeDouble(value.z());
                    buf.writeFloat(value.radius());
                    buf.writeVarInt(value.durationTicks());
                    buf.writeBoolean(value.cancelled());
                }
            };

    private static volatile Consumer<S2CArtilleryBeaconPayload> clientHandler = payload -> {
    };

    public static void setClientHandler(Consumer<S2CArtilleryBeaconPayload> handler) {
        clientHandler = handler;
    }

    public static void handleClient(S2CArtilleryBeaconPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> clientHandler.accept(payload));
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
