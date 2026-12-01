package com.villagerwarfare.config;

import net.neoforged.neoforge.common.ModConfigSpec;

public final class ModClientConfig {
    private static final ModConfigSpec.Builder BUILDER = new ModConfigSpec.Builder();

    public static final ModConfigSpec.IntValue MAX_COMBAT_PARTICLES = BUILDER
            .comment("Maximum active custom combat particles (muzzle flash, smoke, debris) on client to protect FPS in large battles.")
            .defineInRange("maxCombatParticles", 1024, 64, 8192);

    public static final ModConfigSpec.BooleanValue ENABLE_TRACER_GLOW = BUILDER
            .comment("Render emissive fullbright tracers for hitscan and ballistic weapons.")
            .define("enableTracerGlow", true);

    public static final ModConfigSpec SPEC = BUILDER.build();

    private ModClientConfig() {
    }
}
