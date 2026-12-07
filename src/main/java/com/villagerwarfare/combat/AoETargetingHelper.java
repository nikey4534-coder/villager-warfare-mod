package com.villagerwarfare.combat;

import com.villagerwarfare.entity.common.Faction;
import com.villagerwarfare.entity.common.IFactionUnit;
import java.util.List;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;

/**
 * Shared target-qualification and cluster-density utilities for AoE / splash weaponry
 * (Heavy Cannon Turret, Heavy Mech Shoulder Howitzer, and 6-Tube Guided Missile Pod).
 * Heavy targets (ARMORED / MASSIVE / STRUCTURE) qualify unconditionally; non-heavy targets
 * require at least 4 living hostile units within a 2.0-block center-to-center radius.
 */
public final class AoETargetingHelper {
    public static final double NON_HEAVY_CLUSTER_RADIUS = 2.0D;
    public static final double NON_HEAVY_CLUSTER_RADIUS_SQR = NON_HEAVY_CLUSTER_RADIUS * NON_HEAVY_CLUSTER_RADIUS;
    public static final int NON_HEAVY_MIN_CLUSTER_UNITS = 4;

    public static boolean isCountableHostileUnit(
            LivingEntity shooter,
            Faction shooterFaction,
            LivingEntity candidate,
            boolean excludeAir
    ) {
        return candidate != shooter
                && candidate.isAlive()
                && !candidate.isSpectator()
                && (!excludeAir || !UnitTagHelper.isAir(candidate))
                && shooterFaction.isHostileTo(IFactionUnit.resolveFaction(candidate));
    }

    public static int countHostileUnitsInRadius(
            LivingEntity center,
            List<LivingEntity> hostilePool,
            double radiusSqr
    ) {
        int count = 0;
        for (LivingEntity other : hostilePool) {
            if (center.distanceToSqr(other) <= radiusSqr) {
                count++;
            }
        }
        return count;
    }

    public static int countHostileUnitsInRadius(
            Level level,
            LivingEntity shooter,
            Faction shooterFaction,
            LivingEntity center,
            double radius,
            boolean excludeAir
    ) {
        double radiusSqr = radius * radius;
        AABB box = new AABB(center.position(), center.position()).inflate(radius + 0.5D);
        List<LivingEntity> nearby = level.getEntitiesOfClass(
                LivingEntity.class,
                box,
                other -> isCountableHostileUnit(shooter, shooterFaction, other, excludeAir)
                        && center.distanceToSqr(other) <= radiusSqr
        );
        return nearby.size();
    }

    public static boolean isQualifiedAoETarget(LivingEntity candidate, int denseHostileCount) {
        return UnitTagHelper.isHeavyTarget(candidate) || denseHostileCount >= NON_HEAVY_MIN_CLUSTER_UNITS;
    }

    public static boolean isQualifiedAoETarget(
            Level level,
            LivingEntity shooter,
            Faction shooterFaction,
            LivingEntity candidate,
            boolean excludeAir
    ) {
        if (!isCountableHostileUnit(shooter, shooterFaction, candidate, excludeAir)) {
            return false;
        }
        if (UnitTagHelper.isHeavyTarget(candidate)) {
            return true;
        }
        return countHostileUnitsInRadius(
                level,
                shooter,
                shooterFaction,
                candidate,
                NON_HEAVY_CLUSTER_RADIUS,
                excludeAir
        ) >= NON_HEAVY_MIN_CLUSTER_UNITS;
    }

    private AoETargetingHelper() {
    }
}
