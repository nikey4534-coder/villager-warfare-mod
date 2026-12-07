package com.villagerwarfare.registry;

import com.villagerwarfare.VillagerWarfareMod;
import com.villagerwarfare.combat.BleedingMobEffect;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.effect.MobEffect;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

public final class ModEffects {
    public static final DeferredRegister<MobEffect> MOB_EFFECTS =
            DeferredRegister.create(Registries.MOB_EFFECT, VillagerWarfareMod.MOD_ID);

    public static final DeferredHolder<MobEffect, BleedingMobEffect> BLEEDING =
            MOB_EFFECTS.register("bleeding", BleedingMobEffect::new);

    private ModEffects() {
    }
}
