package com.villagerwarfare.config;

import net.neoforged.neoforge.common.ModConfigSpec;

public final class ModServerConfig {
    private static final ModConfigSpec.Builder BUILDER = new ModConfigSpec.Builder();

    public static final ModConfigSpec.BooleanValue EXPLOSION_BLOCK_DAMAGE = BUILDER
            .comment("Whether heavy shells and missiles destroy terrain blocks. Disabled by default to prevent cratering vehicle paths.")
            .define("explosionBlockDamage", false);

    public static final ModConfigSpec.BooleanValue ALLOW_FRIENDLY_FIRE = BUILDER
            .comment("Whether projectiles and explosions can damage units of the same faction.")
            .define("allowFriendlyFire", false);

    public static final ModConfigSpec.DoubleValue GLOBAL_DAMAGE_MULTIPLIER = BUILDER
            .comment("Global multiplier applied to all Villager Warfare ballistic and explosive damage.")
            .defineInRange("globalDamageMultiplier", 1.0D, 0.1D, 10.0D);

    public static final ModConfigSpec SPEC = BUILDER.build();

    private ModServerConfig() {
    }
}
