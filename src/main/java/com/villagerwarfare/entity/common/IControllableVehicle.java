package com.villagerwarfare.entity.common;

import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import org.jetbrains.annotations.Nullable;

/**
 * Arbitrates control between autonomous AI goals and riding players.
 * Driver seat (movement/navigation) and weapon stations (turret aiming/firing) are decoupled.
 */
public interface IControllableVehicle {
    @Nullable
    Entity getDriverPassenger();

    @Nullable
    Entity getGunnerPassenger(int weaponSlot);

    default boolean isPlayerDriving() {
        return getDriverPassenger() instanceof Player;
    }

    default boolean isPlayerGunning(int weaponSlot) {
        return getGunnerPassenger(weaponSlot) instanceof Player;
    }

    default boolean shouldUseAiNavigation() {
        return !isPlayerDriving();
    }

    default boolean shouldUseAiTurret(int weaponSlot) {
        return !isPlayerGunning(weaponSlot);
    }
}
