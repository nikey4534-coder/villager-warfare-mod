package com.villagerwarfare.network;

import com.villagerwarfare.VillagerWarfareMod;
import com.villagerwarfare.item.IFirearmItem;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.network.handling.IPayloadContext;

/**
 * C2S notification sent when the player presses the manual weapon reload keybind.
 */
public record C2SReloadWeaponPayload() implements CustomPacketPayload {
    public static final C2SReloadWeaponPayload INSTANCE = new C2SReloadWeaponPayload();

    public static final Type<C2SReloadWeaponPayload> TYPE =
            new Type<>(VillagerWarfareMod.id("reload_weapon"));

    public static final StreamCodec<FriendlyByteBuf, C2SReloadWeaponPayload> STREAM_CODEC =
            StreamCodec.of((buf, payload) -> {
            }, buf -> INSTANCE);

    public static void handleServer(C2SReloadWeaponPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            if (context.player() instanceof ServerPlayer player) {
                ItemStack main = player.getMainHandItem();
                if (main.getItem() instanceof IFirearmItem firearm) {
                    firearm.onFirearmManualReload(player, main);
                    return;
                }
                ItemStack off = player.getOffhandItem();
                if (off.getItem() instanceof IFirearmItem firearm) {
                    firearm.onFirearmManualReload(player, off);
                }
            }
        });
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
