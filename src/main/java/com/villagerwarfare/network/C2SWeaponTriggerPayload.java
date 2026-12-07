package com.villagerwarfare.network;

import com.villagerwarfare.VillagerWarfareMod;
import com.villagerwarfare.combat.ServerWeaponTriggerManager;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.handling.IPayloadContext;

/**
 * C2S state synchronization for Left-Click trigger hold and Right-Click ADS state.
 */
public record C2SWeaponTriggerPayload(boolean firing, boolean aiming) implements CustomPacketPayload {
    public static final Type<C2SWeaponTriggerPayload> TYPE =
            new Type<>(VillagerWarfareMod.id("weapon_trigger"));

    public static final StreamCodec<FriendlyByteBuf, C2SWeaponTriggerPayload> STREAM_CODEC = StreamCodec.of(
            (buf, payload) -> {
                buf.writeBoolean(payload.firing());
                buf.writeBoolean(payload.aiming());
            },
            buf -> new C2SWeaponTriggerPayload(buf.readBoolean(), buf.readBoolean())
    );

    public static void handleServer(C2SWeaponTriggerPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            if (context.player() instanceof ServerPlayer player) {
                ServerWeaponTriggerManager.updateTrigger(player, payload.firing(), payload.aiming());
            }
        });
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
