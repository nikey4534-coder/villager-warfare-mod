package com.villagerwarfare.combat;

import com.villagerwarfare.config.ModServerConfig;
import com.villagerwarfare.entity.common.IFactionUnit;
import com.villagerwarfare.registry.ModDamageTypes;
import com.villagerwarfare.registry.ModParticles;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageType;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/**
 * Custom combat explosion with closest-AABB distance falloff, dramatic launch impulse,
 * PartEntity root deduplication, and config-gated terrain destruction (off by default).
 */
public final class CustomExplosion {
    public static void explode(
            ServerLevel level,
            @Nullable Entity directSource,
            @Nullable Entity owner,
            Vec3 center,
            float radius,
            float maxDamage,
            float knockbackStrength,
            ResourceKey<DamageType> damageTypeKey
    ) {
        explode(level, directSource, owner, center, radius, maxDamage, knockbackStrength, damageTypeKey, -1);
    }

    public static void explode(
            ServerLevel level,
            @Nullable Entity directSource,
            @Nullable Entity owner,
            Vec3 center,
            float radius,
            float maxDamage,
            float knockbackStrength,
            ResourceKey<DamageType> damageTypeKey,
            int excludedRootId
    ) {
        explode(level, directSource, owner, center, radius, maxDamage, knockbackStrength, damageTypeKey, excludedRootId, null);
    }

    public static void explode(
            ServerLevel level,
            @Nullable Entity directSource,
            @Nullable Entity owner,
            Vec3 center,
            float radius,
            float maxDamage,
            float knockbackStrength,
            ResourceKey<DamageType> damageTypeKey,
            int excludedRootId,
            @Nullable WeaponDamageProfile damageProfile
    ) {
        explode(level, directSource, owner, center, radius, maxDamage, knockbackStrength, damageTypeKey, excludedRootId, damageProfile, true);
    }

    public static void explode(
            ServerLevel level,
            @Nullable Entity directSource,
            @Nullable Entity owner,
            Vec3 center,
            float radius,
            float maxDamage,
            float knockbackStrength,
            ResourceKey<DamageType> damageTypeKey,
            int excludedRootId,
            @Nullable WeaponDamageProfile damageProfile,
            boolean allowBlockDamage
    ) {
        if (radius <= 0.0F) {
            return;
        }

        if (allowBlockDamage && ModServerConfig.EXPLOSION_BLOCK_DAMAGE.get()) {
            level.explode(directSource, center.x, center.y, center.z, radius * 0.75F, Level.ExplosionInteraction.MOB);
        } else {
            level.playSound(
                    null,
                    center.x,
                    center.y,
                    center.z,
                    SoundEvents.GENERIC_EXPLODE.value(),
                    SoundSource.HOSTILE,
                    Math.min(4.0F, 1.4F + radius * 0.35F),
                    0.85F + level.random.nextFloat() * 0.25F
            );
        }

        double damageScale = ModServerConfig.GLOBAL_DAMAGE_MULTIPLIER.get();
        AABB box = new AABB(center, center).inflate(radius);
        List<Entity> entities = level.getEntities((Entity) null, box, entity -> RaycastHelper.canHit(owner, entity));
        Set<Integer> damagedRoots = new HashSet<>();
        if (excludedRootId >= 0) {
            damagedRoots.add(excludedRootId);
        }
        Set<Integer> drainedShieldMechs = new HashSet<>();

        for (Entity entity : entities) {
            Entity root = IFactionUnit.rootEntity(entity);
            if (!damagedRoots.add(root.getId())) {
                continue;
            }
            AABB bb = root.getBoundingBox();
            double closestX = Mth.clamp(center.x, bb.minX, bb.maxX);
            double closestY = Mth.clamp(center.y, bb.minY, bb.maxY);
            double closestZ = Mth.clamp(center.z, bb.minZ, bb.maxZ);
            double dist = center.distanceTo(new Vec3(closestX, closestY, closestZ));
            if (dist > radius) {
                continue;
            }
            double factor = Math.max(0.25D, 1.0D - (dist / radius));
            float profileMult = damageProfile != null ? damageProfile.computeMultiplier(root) : 1.0F;
            float damage = (float) (maxDamage * factor * damageScale * profileMult);
            if (damage <= 0.01F) {
                continue;
            }
            if (ShieldFieldHelper.tryInterceptExplosionVictim(
                    level, owner, center, root, damage, damageTypeKey, damageProfile, drainedShieldMechs
            )) {
                continue;
            }

            DamageSource damageSource = ModDamageTypes.source(level, damageTypeKey, directSource, owner);
            if (root.hurt(damageSource, damage) && knockbackStrength > 0.0F) {
                applyLaunchImpulse(root, center, knockbackStrength, factor);
            }
        }

        int smokeCount = Math.min(36, Math.max(8, (int) (radius * 7)));
        level.sendParticles(ModParticles.MUZZLE_FLASH.get(), center.x, center.y + 0.15D, center.z, 2, radius * 0.12D, radius * 0.12D, radius * 0.12D, 0.02D);
        level.sendParticles(ModParticles.VOXEL_SMOKE.get(), center.x, center.y + 0.2D, center.z, smokeCount, radius * 0.35D, radius * 0.25D, radius * 0.35D, 0.08D);
        level.sendParticles(ModParticles.VOXEL_DEBRIS.get(), center.x, center.y + 0.2D, center.z, smokeCount, radius * 0.3D, radius * 0.2D, radius * 0.3D, 0.22D);
    }

    public static void applyLaunchImpulse(Entity root, Vec3 center, float knockbackStrength, double factor) {
        Vec3 targetCenter = root.getBoundingBox().getCenter();
        Vec3 dir = targetCenter.subtract(center);
        Vec3 horiz = new Vec3(dir.x, 0.0D, dir.z);
        Vec3 pushDir = horiz.lengthSqr() > 1.0E-4D ? horiz.normalize() : Vec3.ZERO;
        double launch = knockbackStrength * (0.45D + 0.55D * factor);
        ControlTenacityHelper.applyControlledImpulse(root, pushDir.x * launch, Math.min(1.1D, 0.28D + launch * 0.55D), pushDir.z * launch);
    }

    private CustomExplosion() {
    }
}
