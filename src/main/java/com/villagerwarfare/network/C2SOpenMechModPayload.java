package com.villagerwarfare.network;

import com.villagerwarfare.VillagerWarfareMod;
import com.villagerwarfare.entity.mech.AbstractModularMechEntity;
import com.villagerwarfare.menu.MechModMenu;
import net.minecraft.ChatFormatting;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.entity.Entity;
import net.neoforged.neoforge.network.handling.IPayloadContext;

/**
 * C2S request sent when a player presses E while aiming at a Heavy Iron Golem Mech within 6 blocks.
 */
public record C2SOpenMechModPayload(int entityId) implements CustomPacketPayload {
    public static final Type<C2SOpenMechModPayload> TYPE =
            new Type<>(VillagerWarfareMod.id("open_mech_mod"));

    public static final StreamCodec<FriendlyByteBuf, C2SOpenMechModPayload> STREAM_CODEC = StreamCodec.of(
            (buf, payload) -> buf.writeVarInt(payload.entityId()),
            buf -> new C2SOpenMechModPayload(buf.readVarInt())
    );

    public static void handleServer(C2SOpenMechModPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            if (!(context.player() instanceof ServerPlayer player) || !player.isAlive() || player.isSpectator()) {
                return;
            }
            Entity target = player.level().getEntity(payload.entityId());
            if (!(target instanceof AbstractModularMechEntity mech) || !mech.isAlive() || mech.isRemoved()) {
                return;
            }
            if (player.distanceToSqr(mech) > 6.5D * 6.5D) {
                return;
            }
            if (!mech.canBeModifiedBy(player)) {
                player.displayClientMessage(
                        Component.translatable("message.villagerwarfare.mech_mod_hostile")
                                .withStyle(ChatFormatting.RED),
                        true
                );
                return;
            }
            if (!mech.tryBeginModification(player)) {
                player.displayClientMessage(
                        Component.translatable("message.villagerwarfare.mech_mod_busy")
                                .withStyle(ChatFormatting.YELLOW),
                        true
                );
                return;
            }
            var opened = player.openMenu(
                    new SimpleMenuProvider(
                            (id, inv, p) -> new MechModMenu(id, inv, mech),
                            Component.translatable(mech.getChassisSpec().screenTitleKey())
                    ),
                    buf -> buf.writeVarInt(mech.getId())
            );
            if (opened.isEmpty()) {
                mech.endModification(player);
            }
        });
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
