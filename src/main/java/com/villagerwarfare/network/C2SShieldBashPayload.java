package com.villagerwarfare.network;

import com.villagerwarfare.VillagerWarfareMod;
import com.villagerwarfare.item.BallisticRiotShieldItem;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.handling.IPayloadContext;

/**
 * C2S notification sent when the player presses the Riot Shield Bash keybind (default: V).
 */
public record C2SShieldBashPayload() implements CustomPacketPayload {
    public static final C2SShieldBashPayload INSTANCE = new C2SShieldBashPayload();

    public static final Type<C2SShieldBashPayload> TYPE =
            new Type<>(VillagerWarfareMod.id("shield_bash"));

    public static final StreamCodec<FriendlyByteBuf, C2SShieldBashPayload> STREAM_CODEC =
            StreamCodec.of((buf, payload) -> {
            }, buf -> INSTANCE);

    public static void handleServer(C2SShieldBashPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            if (context.player() instanceof ServerPlayer player && player.isAlive() && !player.isSpectator()) {
                BallisticRiotShieldItem.tryShieldBashKeybind(player);
            }
        });
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
