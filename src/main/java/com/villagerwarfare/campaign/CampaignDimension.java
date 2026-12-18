package com.villagerwarfare.campaign;

import com.villagerwarfare.VillagerWarfareMod;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;

/**
 * Constants and helpers for the dedicated campaign void dimension ({@code villagerwarfare:campaign}).
 */
public final class CampaignDimension {
    public static final ResourceKey<Level> KEY =
            ResourceKey.create(Registries.DIMENSION, VillagerWarfareMod.id("campaign"));

    public static final BlockPos DEFAULT_ORIGIN = new BlockPos(0, 64, 0);

    public static boolean isCampaignLevel(Level level) {
        return level.dimension().equals(KEY);
    }

    private CampaignDimension() {
    }
}
