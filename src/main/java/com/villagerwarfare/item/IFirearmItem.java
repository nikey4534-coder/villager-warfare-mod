package com.villagerwarfare.item;

import com.villagerwarfare.item.attachment.OpticStyle;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;

/**
 * Shared contract for player-wielded firearms using FPS controls:
 * Left-Click (attack key) triggers full-auto/semi-auto fire, Right-Click aims down sights
 * (only when an optic is equipped), and R performs manual reload.
 * <p>
 * Rifle-type player firearms must preserve wide hip-fire spread
 * ({@code >= RIFLE_DEFAULT_HIP_SPREAD_DEGREES}, making hip-fire beyond 5 blocks difficult)
 * and only apply optic spread reductions while aiming down sights ({@code ads == true}).
 */
public interface IFirearmItem {
    float RIFLE_DEFAULT_HIP_SPREAD_DEGREES = 14.0F;

    void onFirearmTriggerTick(ServerPlayer player, ItemStack stack, boolean aiming);

    void onFirearmClientRecoilTick(Player player, ItemStack stack, boolean aiming);

    void onFirearmManualReload(ServerPlayer player, ItemStack stack);

    default float getHipSpreadDegrees(ItemStack stack) {
        return RIFLE_DEFAULT_HIP_SPREAD_DEGREES;
    }

    default float getAdsSpreadDegrees(ItemStack stack) {
        return 0.7F;
    }

    @Nullable
    default OpticStyle getInstalledOptic(ItemStack stack) {
        return null;
    }

    default boolean hasOptic(ItemStack stack) {
        return this.getInstalledOptic(stack) != null;
    }

    default boolean canAimDownSights(ItemStack stack, long gameTime) {
        return this.hasOptic(stack);
    }

    default float getAdsFovMultiplier(ItemStack stack) {
        OpticStyle optic = this.getInstalledOptic(stack);
        return optic != null ? optic.adsFovMultiplier() : 1.0F;
    }

    default float getAdsSpeed(ItemStack stack) {
        OpticStyle optic = this.getInstalledOptic(stack);
        return optic != null ? optic.adsSpeed() : 0.25F;
    }

    default float getAdsSensitivityScale(ItemStack stack) {
        OpticStyle optic = this.getInstalledOptic(stack);
        return optic != null ? optic.sensitivityScale() : 1.0F;
    }
}
