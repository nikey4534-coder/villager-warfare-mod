package com.villagerwarfare.network;

import com.villagerwarfare.VillagerWarfareMod;
import java.util.function.Consumer;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.neoforged.neoforge.network.handling.IPayloadContext;

/**
 * S2C notification emitted when a mechanical unit (turret, tank, vehicle, mech, ship) is destroyed,
 * triggering client-side 3D scattering mechanical parts and wreckage physics.
 */
public record S2CMachineDestructionPayload(
        double x,
        double y,
        double z,
        float turretYaw,
        float turretPitch,
        byte profileId
) implements CustomPacketPayload {
    public static final byte PROFILE_QUAD_MG_TURRET = 0;
    public static final byte PROFILE_CANNON_TURRET = 1;
    public static final byte PROFILE_DROPPED_SHIELD = 2;
    public static final byte PROFILE_HEAVY_MECH = 3;
    public static final byte PROFILE_BASTION_MECH = 4;
    public static final byte PROFILE_MAIN_BATTLE_TANK = 5;

    public static final Type<S2CMachineDestructionPayload> TYPE =
            new Type<>(VillagerWarfareMod.id("machine_destruction"));

    public static final StreamCodec<FriendlyByteBuf, S2CMachineDestructionPayload> STREAM_CODEC =
            new StreamCodec<>() {
                @Override
                public S2CMachineDestructionPayload decode(FriendlyByteBuf buf) {
                    return new S2CMachineDestructionPayload(
                            buf.readDouble(),
                            buf.readDouble(),
                            buf.readDouble(),
                            buf.readFloat(),
                            buf.readFloat(),
                            buf.readByte()
                    );
                }

                @Override
                public void encode(FriendlyByteBuf buf, S2CMachineDestructionPayload value) {
                    buf.writeDouble(value.x());
                    buf.writeDouble(value.y());
                    buf.writeDouble(value.z());
                    buf.writeFloat(value.turretYaw());
                    buf.writeFloat(value.turretPitch());
                    buf.writeByte(value.profileId());
                }
            };

    private static volatile Consumer<S2CMachineDestructionPayload> clientHandler = payload -> {
    };

    public static void setClientHandler(Consumer<S2CMachineDestructionPayload> handler) {
        clientHandler = handler;
    }

    public static void handleClient(S2CMachineDestructionPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> clientHandler.accept(payload));
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
