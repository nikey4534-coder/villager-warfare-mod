package com.villagerwarfare.combat;

import com.villagerwarfare.combat.WeaponDamageProfile.WeaponTrait;
import com.villagerwarfare.config.ModServerConfig;
import com.villagerwarfare.entity.common.Faction;
import com.villagerwarfare.entity.common.IFactionUnit;
import com.villagerwarfare.entity.projectile.ShellStats;
import com.villagerwarfare.registry.ModDamageTypes;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageType;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;
import org.jetbrains.annotations.Nullable;

/**
 * Coordinates the 5.0-block radius energy dome projected by a Heavy Mech's Shoulder Shield Generator:
 * intercepts hostile ranged hitscan rays, ballistic/missile projectiles, explosion splash, and vanilla
 * ranged damage originating outside the 5.0-block perimeter while allowing outgoing allied fire and
 * close-quarters enemies inside the 5.0-block radius to bypass freely.
 */
public final class ShieldFieldHelper {
    public static final double SHIELD_RADIUS = 5.0D;
    public static final double SHIELD_RADIUS_SQR = SHIELD_RADIUS * SHIELD_RADIUS;
    public static final double DOME_CENTER_Y_OFFSET = 0.25D;

    public static Vec3 getDomeCenter(IShieldFieldProjector projector) {
        Entity mech = projector.asShieldEntity();
        return new Vec3(mech.getX(), mech.getY() + DOME_CENTER_Y_OFFSET, mech.getZ());
    }

    public static boolean isPointInsideField(IShieldFieldProjector projector, Vec3 pos) {
        Entity mech = projector.asShieldEntity();
        double dx = pos.x - mech.getX();
        double dz = pos.z - mech.getZ();
        if (dx * dx + dz * dz > SHIELD_RADIUS_SQR) {
            return false;
        }
        return pos.y >= mech.getY() - 0.5D && pos.y <= mech.getY() + SHIELD_RADIUS + 0.5D;
    }

    @Nullable
    public static Vec3 intersectRayWithDome(Vec3 segStart, Vec3 segEnd, IShieldFieldProjector projector) {
        Entity mech = projector.asShieldEntity();
        Vec3 center = getDomeCenter(projector);
        if (segStart.distanceToSqr(center) <= SHIELD_RADIUS_SQR && segStart.y >= mech.getY() - 0.25D) {
            return null;
        }
        Vec3 d = segEnd.subtract(segStart);
        double a = d.lengthSqr();
        if (a < 1.0E-8D) {
            return null;
        }
        Vec3 m = segStart.subtract(center);
        double b = m.dot(d);
        double c = m.lengthSqr() - SHIELD_RADIUS_SQR;
        if (c > 0.0D && b > 0.0D) {
            return null;
        }
        double disc = b * b - a * c;
        if (disc < 0.0D) {
            return null;
        }
        double sqrtDisc = Math.sqrt(disc);
        double t = (-b - sqrtDisc) / a;
        if (t < 0.0D || t > 1.0D) {
            return null;
        }
        Vec3 hit = segStart.add(d.scale(t));
        if (hit.y < mech.getY() - 0.25D) {
            return null;
        }
        return hit;
    }

    public static float computeBatteryDrain(
            float baseDamage,
            @Nullable WeaponDamageProfile profile,
            @Nullable ResourceKey<DamageType> damageType
    ) {
        if (damageType != null && (damageType.equals(ModDamageTypes.HIGH_EXPLOSIVE_SHELL)
                || damageType.equals(ModDamageTypes.ARMOR_PIERCING))) {
            return baseDamage * 2.0F;
        }
        if ((damageType != null && damageType.equals(ModDamageTypes.GUIDED_MISSILE))
                || (profile != null && (profile.traits().contains(WeaponTrait.ANTI_ARMORED)
                || profile.traits().contains(WeaponTrait.ANTI_STRUCTURE)))) {
            return baseDamage * 1.5F;
        }
        return baseDamage;
    }

    @Nullable
    public static Vec3 tryInterceptRay(
            ServerLevel level,
            @Nullable Entity shooter,
            Vec3 originPos,
            Vec3 segStart,
            Vec3 segEnd,
            float appliedBaseDamage,
            ShellStats stats
    ) {
        Faction attackerFaction = shooter != null ? IFactionUnit.resolveFaction(shooter) : Faction.NEUTRAL;
        AABB box = new AABB(segStart, segEnd).inflate(SHIELD_RADIUS + 1.5D);
        List<IShieldFieldProjector> projectors = findActiveProjectors(level, box);
        if (projectors.isEmpty()) {
            return null;
        }

        IShieldFieldProjector closestProjector = null;
        Vec3 closestHit = null;
        double closestDistSqr = Double.MAX_VALUE;

        for (IShieldFieldProjector projector : projectors) {
            if (!isHostileOrExternal(projector.getFaction(), attackerFaction, shooter, projector)) {
                continue;
            }
            if (isPointInsideField(projector, originPos)) {
                continue;
            }
            Vec3 hit = intersectRayWithDome(segStart, segEnd, projector);
            if (hit != null) {
                double distSqr = segStart.distanceToSqr(hit);
                if (distSqr < closestDistSqr) {
                    closestDistSqr = distSqr;
                    closestProjector = projector;
                    closestHit = hit;
                }
            }
        }

        if (closestProjector != null && closestHit != null) {
            float drain = computeBatteryDrain(appliedBaseDamage, stats.damageProfile(), stats.damageType());
            closestProjector.absorbShieldEnergyDamage(level, drain, closestHit, shooter);
            return closestHit;
        }
        return null;
    }

    @Nullable
    public static Vec3 tryInterceptProjectile(
            ServerLevel level,
            Projectile projectile,
            @Nullable Entity owner,
            Vec3 originPos,
            Vec3 segStart,
            Vec3 segEnd,
            float baseDamage,
            ShellStats stats
    ) {
        Faction attackerFaction = owner != null ? IFactionUnit.resolveFaction(owner) : Faction.NEUTRAL;
        AABB box = new AABB(segStart, segEnd).inflate(SHIELD_RADIUS + 1.5D);
        List<IShieldFieldProjector> projectors = findActiveProjectors(level, box);
        if (projectors.isEmpty()) {
            return null;
        }

        IShieldFieldProjector closestProjector = null;
        Vec3 closestHit = null;
        double closestDistSqr = Double.MAX_VALUE;

        for (IShieldFieldProjector projector : projectors) {
            if (!isHostileOrExternal(projector.getFaction(), attackerFaction, owner, projector)) {
                continue;
            }
            if (isPointInsideField(projector, originPos)) {
                continue;
            }
            Vec3 hit = intersectRayWithDome(segStart, segEnd, projector);
            if (hit != null) {
                double distSqr = segStart.distanceToSqr(hit);
                if (distSqr < closestDistSqr) {
                    closestDistSqr = distSqr;
                    closestProjector = projector;
                    closestHit = hit;
                }
            }
        }

        if (closestProjector != null && closestHit != null) {
            float scaledDamage = (float) (baseDamage * ModServerConfig.GLOBAL_DAMAGE_MULTIPLIER.get());
            float drain = computeBatteryDrain(scaledDamage, stats.damageProfile(), stats.damageType());
            closestProjector.absorbShieldEnergyDamage(level, drain, closestHit, owner != null ? owner : projectile);
            return closestHit;
        }
        return null;
    }

    public static boolean tryInterceptExplosionVictim(
            ServerLevel level,
            @Nullable Entity owner,
            Vec3 explosionCenter,
            Entity victimRoot,
            float computedDamage,
            ResourceKey<DamageType> damageType,
            @Nullable WeaponDamageProfile profile,
            Set<Integer> alreadyDrainedMechIds
    ) {
        Faction attackerFaction = owner != null ? IFactionUnit.resolveFaction(owner) : Faction.NEUTRAL;
        Faction victimFaction = IFactionUnit.resolveFaction(victimRoot);
        Vec3 victimCenter = victimRoot.getBoundingBox().getCenter();

        AABB box = new AABB(victimRoot.position(), victimRoot.position()).inflate(SHIELD_RADIUS + 1.5D);
        List<IShieldFieldProjector> projectors = findActiveProjectors(level, box);
        for (IShieldFieldProjector projector : projectors) {
            Entity mechEntity = projector.asShieldEntity();
            boolean protectedAlly = victimRoot == mechEntity || projector.getFaction().isAlliedTo(victimFaction);
            if (!protectedAlly) {
                continue;
            }
            if (!isPointInsideField(projector, victimCenter)) {
                continue;
            }
            if (isPointInsideField(projector, explosionCenter)) {
                continue;
            }
            if (owner != null && !projector.getFaction().isHostileTo(attackerFaction)) {
                continue;
            }
            if (alreadyDrainedMechIds.add(mechEntity.getId())) {
                Vec3 domeCenter = getDomeCenter(projector);
                Vec3 toBlast = explosionCenter.subtract(domeCenter);
                Vec3 surfacePos = toBlast.lengthSqr() > 1.0E-4D
                        ? domeCenter.add(toBlast.normalize().scale(SHIELD_RADIUS))
                        : domeCenter.add(0.0D, SHIELD_RADIUS, 0.0D);
                float drain = computeBatteryDrain(computedDamage, profile, damageType);
                projector.absorbShieldEnergyDamage(level, drain, surfacePos, owner);
            }
            return true;
        }
        return false;
    }

    public static void onLivingIncomingDamage(LivingIncomingDamageEvent event) {
        LivingEntity victim = event.getEntity();
        if (!(victim.level() instanceof ServerLevel serverLevel) || event.getAmount() <= 0.0F) {
            return;
        }
        DamageSource source = event.getSource();
        if (source.is(DamageTypeTags.BYPASSES_INVULNERABILITY)) {
            return;
        }
        if (isHandledModDamageType(source)) {
            return;
        }
        boolean isRangedAttack = source.is(DamageTypeTags.IS_PROJECTILE)
                || source.getDirectEntity() instanceof Projectile
                || source.is(DamageTypeTags.IS_EXPLOSION);
        if (!isRangedAttack) {
            return;
        }

        Vec3 originPos = resolveAttackOrigin(source);
        if (originPos == null) {
            return;
        }

        Entity attacker = source.getEntity();
        Faction attackerFaction = attacker != null ? IFactionUnit.resolveFaction(attacker) : Faction.NEUTRAL;
        Faction victimFaction = IFactionUnit.resolveFaction(victim);
        Vec3 victimCenter = victim.getBoundingBox().getCenter();

        AABB box = victim.getBoundingBox().inflate(SHIELD_RADIUS + 1.5D);
        List<IShieldFieldProjector> projectors = findActiveProjectors(serverLevel, box);
        for (IShieldFieldProjector projector : projectors) {
            Entity mechEntity = projector.asShieldEntity();
            boolean protectedUnit = victim == mechEntity || projector.getFaction().isAlliedTo(victimFaction);
            if (!protectedUnit) {
                continue;
            }
            if (!isPointInsideField(projector, victimCenter) || isPointInsideField(projector, originPos)) {
                continue;
            }
            if (attacker != null && !isHostileOrExternal(projector.getFaction(), attackerFaction, attacker, projector)) {
                continue;
            }

            Vec3 impactPos = source.getDirectEntity() != null ? source.getDirectEntity().position() : originPos;
            Vec3 domeCenter = getDomeCenter(projector);
            Vec3 dir = impactPos.subtract(domeCenter);
            Vec3 surfacePos = dir.lengthSqr() > 1.0E-4D
                    ? domeCenter.add(dir.normalize().scale(SHIELD_RADIUS))
                    : domeCenter.add(0.0D, SHIELD_RADIUS, 0.0D);

            float drain = event.getAmount() * (source.is(DamageTypeTags.IS_EXPLOSION) ? 1.5F : 1.0F);
            projector.absorbShieldEnergyDamage(serverLevel, drain, surfacePos, attacker);
            event.setCanceled(true);
            if (source.getDirectEntity() instanceof Projectile proj) {
                proj.discard();
            }
            return;
        }
    }

    private static boolean isHandledModDamageType(DamageSource source) {
        return source.is(ModDamageTypes.RAPID_BALLISTIC)
                || source.is(ModDamageTypes.ARMOR_PIERCING)
                || source.is(ModDamageTypes.HIGH_EXPLOSIVE_SHELL)
                || source.is(ModDamageTypes.GUIDED_MISSILE)
                || source.is(ModDamageTypes.MECH_CHAINSAW)
                || source.is(ModDamageTypes.SEISMIC_SLAM)
                || source.is(ModDamageTypes.MECH_PILE_BUNKER)
                || source.is(ModDamageTypes.BLEEDING);
    }

    private static List<IShieldFieldProjector> findActiveProjectors(ServerLevel level, AABB box) {
        List<Entity> found = level.getEntities(
                (Entity) null,
                box,
                e -> e instanceof IShieldFieldProjector p && p.canInterceptWithShield()
        );
        if (found.isEmpty()) {
            return List.of();
        }
        List<IShieldFieldProjector> result = new ArrayList<>(found.size());
        for (Entity e : found) {
            result.add((IShieldFieldProjector) e);
        }
        return result;
    }

    private static boolean isHostileOrExternal(
            Faction mechFaction,
            Faction attackerFaction,
            @Nullable Entity attacker,
            IShieldFieldProjector projector
    ) {
        if (attacker == null) {
            return true;
        }
        if (IFactionUnit.rootEntity(attacker) == projector.asShieldEntity()) {
            return false;
        }
        return attackerFaction == Faction.NEUTRAL || mechFaction.isHostileTo(attackerFaction);
    }

    @Nullable
    private static Vec3 resolveAttackOrigin(DamageSource source) {
        if (source.getEntity() != null) {
            return source.getEntity().position();
        }
        if (source.getSourcePosition() != null) {
            return source.getSourcePosition();
        }
        if (source.getDirectEntity() != null) {
            return source.getDirectEntity().position();
        }
        return null;
    }

    private ShieldFieldHelper() {
    }
}
