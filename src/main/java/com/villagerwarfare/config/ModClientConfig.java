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

    public static final ModConfigSpec.BooleanValue AUTO_MANAGE_CHINESE_IME = BUILDER
            .comment("Automatically disable Windows IME during gameplay (prevents WASD/Shift/R/E key capture) and re-enable IME in chat, search, sign, and text boxes.")
            .define("autoManageChineseIme", true);

    public static final ModConfigSpec SPEC = BUILDER.build();

    private ModClientConfig() {
    }
}
