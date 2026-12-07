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

    public static final ModConfigSpec.BooleanValue REQUIRE_STRUCTURE_PLACEMENT_CHECK = BUILDER
            .comment("Require clear space, solid flat foundation, and no overlaps when deploying military structures such as turrets.")
            .define("requireStructurePlacementCheck", true);

    public static final ModConfigSpec.DoubleValue MECH_WEAPON_SALVAGE_CHANCE = BUILDER
            .comment("Probability (0.0 - 1.0) for each installed Heavy Mech weapon module to survive intact as salvageable loot upon mech destruction.")
            .defineInRange("mechWeaponSalvageChance", 0.50D, 0.0D, 1.0D);

    public static final ModConfigSpec SPEC = BUILDER.build();

    private ModServerConfig() {
    }
}
