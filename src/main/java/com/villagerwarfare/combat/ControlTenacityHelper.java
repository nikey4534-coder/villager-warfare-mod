package com.villagerwarfare.combat;

import com.villagerwarfare.entity.common.IFactionUnit;
import com.villagerwarfare.entity.mech.AbstractModularMechEntity;
import com.villagerwarfare.registry.ModEffects;
import net.minecraft.core.Holder;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.event.entity.EntityLeaveLevelEvent;
import net.neoforged.neoforge.event.entity.living.LivingKnockBackEvent;
import net.neoforged.neoforge.event.entity.living.MobEffectEvent;
import net.neoforged.neoforge.event.level.ExplosionKnockbackEvent;
import net.neoforged.neoforge.event.tick.EntityTickEvent;

import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 单位控制韧性与免疫工具类。
 * <p>
 * 负责统一处理两类控制抗性：
 * 1. 位移韧性：固定建筑 100% 免疫所有击退与位移；所有带 ARMORED 标签的单位（无论来源武器特性）
 *    取消正向 Y 轴浮空并压缩水平冲量（22% 基础系数并与 KNOCKBACK_RESISTANCE 联动，下限 8%）；
 *    其它实体在通过 applyControlledImpulse 施加自定义冲量时也会正确应用 KNOCKBACK_RESISTANCE。
 * 2. 状态/环境控制韧性：固定建筑免疫所有控制减益与细雪冻结；机械单位免疫生物毒素与细雪冻结；
 *    重甲单位控制类减益持续时间与细雪冻结累积减半。
 */
public final class ControlTenacityHelper {
    public static final double ARMORED_HORIZONTAL_SCALE = 0.22D;
    public static final double ARMORED_MIN_HORIZONTAL_SCALE = 0.08D;
    public static final float ARMORED_CC_DURATION_SCALE = 0.50F;

    private static final Set<Holder<MobEffect>> CONTROL_EFFECTS = Set.of(
            MobEffects.MOVEMENT_SLOWDOWN,
            MobEffects.DIG_SLOWDOWN,
            MobEffects.WEAKNESS,
            MobEffects.LEVITATION,
            MobEffects.BLINDNESS,
            MobEffects.DARKNESS,
            MobEffects.CONFUSION,
            MobEffects.WIND_CHARGED,
            MobEffects.WEAVING
    );

    private static final Set<Holder<MobEffect>> BIOLOGICAL_TOXINS = Set.of(
            MobEffects.POISON,
            MobEffects.HUNGER,
            MobEffects.CONFUSION,
            MobEffects.OOZING,
            MobEffects.INFESTED
    );

    private static final Map<UUID, Map<Holder<MobEffect>, Integer>> PENDING_DURATION_CAPS = new ConcurrentHashMap<>();
    private static final Map<UUID, Integer> PREV_TICKS_FROZEN = new ConcurrentHashMap<>();

    private ControlTenacityHelper() {
    }

    public static boolean isControlEffect(Holder<MobEffect> effect) {
        return CONTROL_EFFECTS.contains(effect);
    }

    public static boolean isBiologicalToxin(Holder<MobEffect> effect) {
        return BIOLOGICAL_TOXINS.contains(effect);
    }

    public static boolean isDisplacementImmune(Entity root) {
        return UnitTagHelper.isStructure(root)
                || (root instanceof AbstractModularMechEntity mech && mech.isDisplacementAnchored());
    }

    /**
     * 统一施加可控的实体冲量，修复原版 Entity#push 无视 KNOCKBACK_RESISTANCE 与重甲韧性的问题。
     */
    public static void applyControlledImpulse(Entity target, double dx, double dy, double dz) {
        Entity root = IFactionUnit.rootEntity(target);
        if (root == null || root.level().isClientSide()) {
            return;
        }
        if (isDisplacementImmune(root)) {
            return;
        }

        double scaledDx;
        double scaledDy;
        double scaledDz;
        if (UnitTagHelper.hasTag(root, UnitTag.ARMORED)) {
            double hScale = computeArmoredHorizontalScale(root);
            scaledDx = dx * hScale;
            scaledDy = Math.min(0.0D, dy);
            scaledDz = dz * hScale;
        } else {
            double resistFactor = computeLivingKnockbackFactor(root);
            if (resistFactor <= 1.0E-4D) {
                return;
            }
            scaledDx = dx * resistFactor;
            scaledDy = dy * resistFactor;
            scaledDz = dz * resistFactor;
        }

        if (scaledDx * scaledDx + scaledDy * scaledDy + scaledDz * scaledDz <= 1.0E-8D) {
            return;
        }
        root.push(scaledDx, scaledDy, scaledDz);
        root.hurtMarked = true;
    }

    public static void onLivingKnockBack(LivingKnockBackEvent event) {
        LivingEntity entity = event.getEntity();
        if (entity.level().isClientSide()) {
            return;
        }
        if (isDisplacementImmune(entity)) {
            event.setCanceled(true);
            return;
        }
        if (!UnitTagHelper.hasTag(entity, UnitTag.ARMORED)) {
            return;
        }

        double rx = event.getRatioX();
        double rz = event.getRatioZ();
        double lenSq = rx * rx + rz * rz;
        double strength = event.getStrength() * computeArmoredHorizontalScale(entity);
        event.setCanceled(true);
        if (lenSq <= 1.0E-8D || strength <= 1.0E-5D) {
            return;
        }

        double invLen = 1.0D / Math.sqrt(lenSq);
        Vec3 cur = entity.getDeltaMovement();
        entity.setDeltaMovement(
                cur.x - rx * invLen * strength,
                Math.min(0.0D, cur.y),
                cur.z - rz * invLen * strength
        );
        entity.hasImpulse = true;
        entity.hurtMarked = true;
    }

    public static void onExplosionKnockback(ExplosionKnockbackEvent event) {
        Entity root = IFactionUnit.rootEntity(event.getAffectedEntity());
        if (root == null || root.level().isClientSide()) {
            return;
        }
        if (isDisplacementImmune(root)) {
            event.setKnockbackVelocity(Vec3.ZERO);
            return;
        }
        if (!UnitTagHelper.hasTag(root, UnitTag.ARMORED)) {
            return;
        }
        Vec3 vel = event.getKnockbackVelocity();
        double scale = computeArmoredHorizontalScale(root);
        event.setKnockbackVelocity(new Vec3(vel.x * scale, Math.min(0.0D, vel.y), vel.z * scale));
    }

    public static void onMobEffectApplicable(MobEffectEvent.Applicable event) {
        LivingEntity entity = event.getEntity();
        if (entity.level().isClientSide()) {
            return;
        }
        MobEffectInstance instance = event.getEffectInstance();
        if (instance == null) {
            return;
        }
        Holder<MobEffect> effect = instance.getEffect();
        if (UnitTagHelper.isStructure(entity) && isControlEffect(effect)) {
            event.setResult(MobEffectEvent.Applicable.Result.DO_NOT_APPLY);
            return;
        }
        if (UnitTagHelper.hasTag(entity, UnitTag.MECHANICAL) && isBiologicalToxin(effect)) {
            event.setResult(MobEffectEvent.Applicable.Result.DO_NOT_APPLY);
            return;
        }
        if (effect.equals(ModEffects.BLEEDING) && !BleedingMobEffect.canBleed(entity)) {
            event.setResult(MobEffectEvent.Applicable.Result.DO_NOT_APPLY);
        }
    }

    public static void onMobEffectAdded(MobEffectEvent.Added event) {
        LivingEntity entity = event.getEntity();
        if (entity.level().isClientSide() || !UnitTagHelper.hasTag(entity, UnitTag.ARMORED)) {
            return;
        }
        MobEffectInstance added = event.getEffectInstance();
        if (added == null) {
            return;
        }
        Holder<MobEffect> effect = added.getEffect();
        if (!isControlEffect(effect) || added.isInfiniteDuration() || added.getDuration() <= 1) {
            return;
        }
        int cappedDuration = Math.max(1, Math.round(added.getDuration() * ARMORED_CC_DURATION_SCALE));
        PENDING_DURATION_CAPS
                .computeIfAbsent(entity.getUUID(), ignored -> new ConcurrentHashMap<>())
                .put(effect, cappedDuration);
    }

    public static void onEntityTickPost(EntityTickEvent.Post event) {
        Entity entity = event.getEntity();
        if (entity.level().isClientSide()) {
            return;
        }
        UUID uuid = entity.getUUID();

        Map<Holder<MobEffect>, Integer> pending = PENDING_DURATION_CAPS.remove(uuid);
        if (pending != null && entity instanceof LivingEntity living) {
            for (Map.Entry<Holder<MobEffect>, Integer> entry : pending.entrySet()) {
                Holder<MobEffect> effect = entry.getKey();
                int maxDuration = entry.getValue();
                MobEffectInstance active = living.getEffect(effect);
                if (active != null && !active.isInfiniteDuration() && active.getDuration() > maxDuration) {
                    living.forceAddEffect(new MobEffectInstance(
                            effect,
                            maxDuration,
                            active.getAmplifier(),
                            active.isAmbient(),
                            active.isVisible(),
                            active.showIcon()
                    ), null);
                }
            }
        }

        if (UnitTagHelper.isStructure(entity) || UnitTagHelper.hasTag(entity, UnitTag.MECHANICAL)) {
            if (entity.getTicksFrozen() > 0) {
                entity.setTicksFrozen(0);
            }
            PREV_TICKS_FROZEN.remove(uuid);
            return;
        }

        if (UnitTagHelper.hasTag(entity, UnitTag.ARMORED)) {
            int current = entity.getTicksFrozen();
            int prev = PREV_TICKS_FROZEN.getOrDefault(uuid, 0);
            if (current > prev) {
                int delta = current - prev;
                int halvedDelta = delta == 1 ? ((entity.tickCount & 1) == 0 ? 1 : 0) : (delta / 2);
                int adjusted = prev + halvedDelta;
                if (adjusted != current) {
                    entity.setTicksFrozen(adjusted);
                }
                PREV_TICKS_FROZEN.put(uuid, adjusted);
            } else if (current > 0) {
                PREV_TICKS_FROZEN.put(uuid, current);
            } else {
                PREV_TICKS_FROZEN.remove(uuid);
            }
        }
    }

    public static void onEntityLeaveLevel(EntityLeaveLevelEvent event) {
        if (event.getLevel().isClientSide()) {
            return;
        }
        UUID uuid = event.getEntity().getUUID();
        PENDING_DURATION_CAPS.remove(uuid);
        PREV_TICKS_FROZEN.remove(uuid);
    }

    private static double computeArmoredHorizontalScale(Entity root) {
        double resistFactor = computeLivingKnockbackFactor(root);
        return Math.max(ARMORED_MIN_HORIZONTAL_SCALE, ARMORED_HORIZONTAL_SCALE * resistFactor);
    }

    private static double computeLivingKnockbackFactor(Entity root) {
        if (root instanceof LivingEntity living) {
            double kbResist = living.getAttributeValue(Attributes.KNOCKBACK_RESISTANCE);
            return Math.max(0.0D, Math.min(1.0D, 1.0D - kbResist));
        }
        return 1.0D;
    }
}
