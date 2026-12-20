package com.villagerwarfare.combat;

import com.villagerwarfare.config.ModServerConfig;
import com.villagerwarfare.entity.common.IFactionUnit;
import com.villagerwarfare.network.S2CExplosionVfxPayload;
import com.villagerwarfare.registry.ModDamageTypes;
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
import net.neoforged.neoforge.entity.PartEntity;
import net.neoforged.neoforge.network.PacketDistributor;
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
        byte defaultStyle = radius >= 4.5F
                ? S2CExplosionVfxPayload.STYLE_HEAVY_ARTILLERY
                : S2CExplosionVfxPayload.STYLE_STANDARD_HE;
        explode(level, directSource, owner, center, radius, maxDamage, knockbackStrength,
                damageTypeKey, excludedRootId, damageProfile, allowBlockDamage, defaultStyle);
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
            boolean allowBlockDamage,
            byte vfxStyle
    ) {
        if (radius <= 0.0F) {
            return;
        }

        boolean vanillaExplode = allowBlockDamage && ModServerConfig.EXPLOSION_BLOCK_DAMAGE.get();
        if (vanillaExplode) {
            level.explode(directSource, center.x, center.y, center.z, radius * 0.75F, Level.ExplosionInteraction.MOB);
        }
        playLayeredDetonationSound(level, center, radius, vfxStyle, vanillaExplode);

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
            double dist = computeClosestDistanceToEntity(center, root);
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

        PacketDistributor.sendToPlayersNear(
                level,
                null,
                center.x,
                center.y,
                center.z,
                160.0D,
                new S2CExplosionVfxPayload(center.x, center.y, center.z, radius, vfxStyle)
        );
    }

    private static void playLayeredDetonationSound(
            ServerLevel level,
            Vec3 center,
            float radius,
            byte vfxStyle,
            boolean alreadyPlayedVanillaExplode
    ) {
        if (vfxStyle == S2CExplosionVfxPayload.STYLE_PULSE_SIEGE_SHOCK) {
            if (!alreadyPlayedVanillaExplode) {
                level.playSound(null, center.x, center.y, center.z,
                        SoundEvents.GENERIC_EXPLODE.value(), SoundSource.HOSTILE,
                        4.0F, 0.46F + level.random.nextFloat() * 0.08F);
            }
            level.playSound(null, center.x, center.y, center.z,
                    SoundEvents.FIREWORK_ROCKET_LARGE_BLAST, SoundSource.HOSTILE,
                    3.8F, 0.40F + level.random.nextFloat() * 0.06F);
            level.playSound(null, center.x, center.y, center.z,
                    SoundEvents.WARDEN_SONIC_BOOM, SoundSource.HOSTILE,
                    1.6F, 1.32F + level.random.nextFloat() * 0.10F);
            level.playSound(null, center.x, center.y, center.z,
                    SoundEvents.ANVIL_LAND, SoundSource.HOSTILE,
                    1.2F, 0.42F + level.random.nextFloat() * 0.06F);
        } else if (vfxStyle == S2CExplosionVfxPayload.STYLE_HEAVY_ARTILLERY) {
            if (!alreadyPlayedVanillaExplode) {
                level.playSound(null, center.x, center.y, center.z,
                        SoundEvents.GENERIC_EXPLODE.value(), SoundSource.HOSTILE,
                        4.0F, 0.54F + level.random.nextFloat() * 0.10F);
            }
            level.playSound(null, center.x, center.y, center.z,
                    SoundEvents.FIREWORK_ROCKET_LARGE_BLAST, SoundSource.HOSTILE,
                    3.2F, 0.46F + level.random.nextFloat() * 0.08F);
            level.playSound(null, center.x, center.y, center.z,
                    SoundEvents.WITHER_BREAK_BLOCK, SoundSource.HOSTILE,
                    1.3F, 0.52F + level.random.nextFloat() * 0.08F);
        } else {
            if (!alreadyPlayedVanillaExplode) {
                level.playSound(null, center.x, center.y, center.z,
                        SoundEvents.GENERIC_EXPLODE.value(), SoundSource.HOSTILE,
                        Math.min(3.2F, 1.8F + radius * 0.35F), 0.76F + level.random.nextFloat() * 0.16F);
            }
            level.playSound(null, center.x, center.y, center.z,
                    SoundEvents.FIREWORK_ROCKET_LARGE_BLAST, SoundSource.HOSTILE,
                    Math.min(2.2F, 0.9F + radius * 0.30F), 0.70F + level.random.nextFloat() * 0.12F);
        }
    }

    private static double computeClosestDistanceToEntity(Vec3 center, Entity root) {
        double best = distanceToAabb(center, root.getBoundingBox());
        if (root.isMultipartEntity() && root.getParts() != null) {
            for (PartEntity<?> part : root.getParts()) {
                if (part != null && part.isPickable()) {
                    best = Math.min(best, distanceToAabb(center, part.getBoundingBox()));
                }
            }
        }
        return best;
    }

    private static double distanceToAabb(Vec3 point, AABB bb) {
        double closestX = Mth.clamp(point.x, bb.minX, bb.maxX);
        double closestY = Mth.clamp(point.y, bb.minY, bb.maxY);
        double closestZ = Mth.clamp(point.z, bb.minZ, bb.maxZ);
        return point.distanceTo(new Vec3(closestX, closestY, closestZ));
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
