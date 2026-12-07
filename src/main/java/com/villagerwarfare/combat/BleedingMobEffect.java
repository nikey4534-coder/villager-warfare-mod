package com.villagerwarfare.combat;

import com.villagerwarfare.config.ModServerConfig;
import com.villagerwarfare.registry.ModDamageTypes;
import com.villagerwarfare.registry.ModEffects;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectCategory;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;

/**
 * Biological laceration bleeding debuff inflicted by the Heavy Chainfist horizontal cleave:
 * lasts 4 seconds, deals 1.0 armor-piercing lethal damage per stack every 0.5 seconds (max 2 stacks).
 * Mechanical units and structures are completely immune.
 */
public class BleedingMobEffect extends MobEffect {
    public static final int DURATION_TICKS = 80;
    public static final int TICK_INTERVAL = 10;
    public static final float DAMAGE_PER_STACK = 1.0F;
    public static final int MAX_STACKS = 2;

    private static final DustParticleOptions BLOOD_DUST =
            new DustParticleOptions(new Vector3f(0.76F, 0.05F, 0.05F), 1.0F);

    public BleedingMobEffect() {
        super(MobEffectCategory.HARMFUL, 0xB81414);
    }

    @Override
    public boolean shouldApplyEffectTickThisTick(int duration, int amplifier) {
        return duration > 0 && duration % TICK_INTERVAL == 0;
    }

    @Override
    public boolean applyEffectTick(LivingEntity entity, int amplifier) {
        if (!entity.level().isClientSide && entity.level() instanceof ServerLevel serverLevel) {
            if (!canBleed(entity)) {
                return false;
            }
            int stacks = Math.min(MAX_STACKS, amplifier + 1);
            float dmg = (float) (stacks * DAMAGE_PER_STACK * ModServerConfig.GLOBAL_DAMAGE_MULTIPLIER.get());
            entity.hurt(ModDamageTypes.source(serverLevel, ModDamageTypes.BLEEDING, null, null), dmg);
            Vec3 center = entity.getBoundingBox().getCenter();
            serverLevel.sendParticles(BLOOD_DUST, center.x, center.y, center.z, 4 * stacks, 0.25D, 0.30D, 0.25D, 0.02D);
        }
        return true;
    }

    public static boolean canBleed(@Nullable LivingEntity entity) {
        return entity != null
                && UnitTagHelper.hasTag(entity, UnitTag.BIOLOGICAL)
                && !UnitTagHelper.hasTag(entity, UnitTag.MECHANICAL)
                && !UnitTagHelper.isStructure(entity);
    }

    public static void applyBleed(LivingEntity target) {
        if (!canBleed(target)) {
            return;
        }
        MobEffectInstance existing = target.getEffect(ModEffects.BLEEDING);
        int nextAmp = existing == null ? 0 : Math.min(MAX_STACKS - 1, existing.getAmplifier() + 1);
        target.addEffect(new MobEffectInstance(ModEffects.BLEEDING, DURATION_TICKS, nextAmp, false, true, true));
    }
}
