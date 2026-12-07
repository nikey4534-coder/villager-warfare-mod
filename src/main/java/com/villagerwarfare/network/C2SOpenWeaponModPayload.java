package com.villagerwarfare.network;

import com.villagerwarfare.VillagerWarfareMod;
import com.villagerwarfare.item.IModifiableWeapon;
import com.villagerwarfare.menu.WeaponModMenu;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.SimpleMenuProvider;
import net.neoforged.neoforge.network.handling.IPayloadContext;

/**
 * C2S request sent when the player presses E while hovering over a modifiable weapon in an inventory screen.
 */
public record C2SOpenWeaponModPayload(int weaponSlot) implements CustomPacketPayload {
    public static final Type<C2SOpenWeaponModPayload> TYPE =
            new Type<>(VillagerWarfareMod.id("open_weapon_mod"));

    public static final StreamCodec<FriendlyByteBuf, C2SOpenWeaponModPayload> STREAM_CODEC = StreamCodec.of(
            (buf, payload) -> buf.writeVarInt(payload.weaponSlot()),
            buf -> new C2SOpenWeaponModPayload(buf.readVarInt())
    );

    public static void handleServer(C2SOpenWeaponModPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            if (!(context.player() instanceof ServerPlayer player) || !player.isAlive() || player.isSpectator()) {
                return;
            }
            int slot = payload.weaponSlot();
            if (slot < 0 || slot >= player.getInventory().getContainerSize()) {
                return;
            }
            if (!(player.getInventory().getItem(slot).getItem() instanceof IModifiableWeapon)) {
                return;
            }
            player.openMenu(
                    new SimpleMenuProvider(
                            (id, inv, p) -> new WeaponModMenu(id, inv, slot),
                            Component.translatable("screen.villagerwarfare.weapon_mod")
                    ),
                    buf -> buf.writeVarInt(slot)
            );
        });
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
