package com.villagerwarfare.network;

import com.villagerwarfare.VillagerWarfareMod;
import com.villagerwarfare.entity.vehicle.MainBattleTankEntity;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.handling.IPayloadContext;

/**
 * C2S toggle request emitted when a player piloting a deployable vehicle presses the deploy hotkey (default G).
 */
public record C2SVehicleDeployTogglePayload() implements CustomPacketPayload {
    public static final C2SVehicleDeployTogglePayload INSTANCE = new C2SVehicleDeployTogglePayload();

    public static final Type<C2SVehicleDeployTogglePayload> TYPE =
            new Type<>(VillagerWarfareMod.id("vehicle_deploy_toggle"));

    public static final StreamCodec<FriendlyByteBuf, C2SVehicleDeployTogglePayload> STREAM_CODEC =
            StreamCodec.unit(INSTANCE);

    public static void handleServer(C2SVehicleDeployTogglePayload payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            if (!(context.player() instanceof ServerPlayer player)) {
                return;
            }
            if (player.getVehicle() instanceof MainBattleTankEntity tank && tank.isAlive()
                    && tank.getDriverPassenger() == player) {
                tank.togglePlayerDeploy(player);
            }
        });
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
