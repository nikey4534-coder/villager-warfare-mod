package com.villagerwarfare.combat;

import com.villagerwarfare.item.IFirearmItem;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;

/**
 * Authoritative server-side trigger and ADS state tracker for all {@link IFirearmItem} weapons.
 */
public final class ServerWeaponTriggerManager {
    private record TriggerState(boolean firing, boolean aiming) {
    }

    private static final Map<UUID, TriggerState> STATES = new ConcurrentHashMap<>();

    public static void updateTrigger(ServerPlayer player, boolean firing, boolean aiming) {
        ItemStack mainHand = player.getMainHandItem();
        boolean validAiming = aiming
                && mainHand.getItem() instanceof IFirearmItem f
                && f.canAimDownSights(mainHand, player.serverLevel().getGameTime());

        if (!firing && !validAiming) {
            STATES.remove(player.getUUID());
            return;
        }
        if (validAiming && player.isSprinting()) {
            player.setSprinting(false);
        }
        STATES.put(player.getUUID(), new TriggerState(firing, validAiming));
        if (firing && player.isAlive() && !player.isSpectator()) {
            if (mainHand.getItem() instanceof IFirearmItem firearm) {
                firearm.onFirearmTriggerTick(player, mainHand, validAiming);
            }
        }
    }

    public static void onPlayerTick(PlayerTickEvent.Post event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) {
            return;
        }
        TriggerState state = STATES.get(player.getUUID());
        if (state == null) {
            return;
        }
        ItemStack mainHand = player.getMainHandItem();
        if (!player.isAlive() || player.isSpectator() || !(mainHand.getItem() instanceof IFirearmItem firearm)) {
            STATES.remove(player.getUUID());
            return;
        }
        boolean validAiming = state.aiming() && firearm.canAimDownSights(mainHand, player.serverLevel().getGameTime());
        if (validAiming && player.isSprinting()) {
            player.setSprinting(false);
        }
        if (state.firing()) {
            firearm.onFirearmTriggerTick(player, mainHand, validAiming);
        }
    }

    public static void onLeftClickBlock(PlayerInteractEvent.LeftClickBlock event) {
        if (event.getEntity().getMainHandItem().getItem() instanceof IFirearmItem) {
            event.setCanceled(true);
        }
    }

    public static void onPlayerLoggedOut(PlayerEvent.PlayerLoggedOutEvent event) {
        STATES.remove(event.getEntity().getUUID());
    }

    private ServerWeaponTriggerManager() {
    }
}
