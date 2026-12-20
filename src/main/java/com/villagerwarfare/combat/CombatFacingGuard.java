package com.villagerwarfare.combat;

import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.phys.Vec3;

/**
 * Universal facing guard preventing infantry, mechs, and non-turret combat units from attacking
 * enemies behind their backs. Synchronizes yRot, yBodyRot, and yHeadRot while gating melee and ranged attacks.
 */
public final class CombatFacingGuard {
    public static final float DEFAULT_RANGED_MAX_ANGLE_DEG = 22.0F;
    public static final float DEFAULT_MELEE_MAX_ANGLE_DEG = 35.0F;
    public static final float DEFAULT_TURN_SPEED_DEG = 28.0F;

    public static float yawTo(Entity from, Vec3 targetPos) {
        return (float) (Mth.atan2(-(targetPos.x - from.getX()), targetPos.z - from.getZ()) * Mth.RAD_TO_DEG);
    }

    public static boolean isFacingPos(LivingEntity attacker, Vec3 targetPos, float maxAngleDeg) {
        double dx = targetPos.x - attacker.getX();
        double dz = targetPos.z - attacker.getZ();
        if (dx * dx + dz * dz < 1.0E-4D) {
            return true;
        }
        float desiredYaw = yawTo(attacker, targetPos);
        return Math.abs(Mth.wrapDegrees(desiredYaw - attacker.getYRot())) <= maxAngleDeg
                && Math.abs(Mth.wrapDegrees(desiredYaw - attacker.yBodyRot)) <= maxAngleDeg
                && Math.abs(Mth.wrapDegrees(desiredYaw - attacker.yHeadRot)) <= maxAngleDeg + 10.0F;
    }

    public static boolean isFacingTarget(LivingEntity attacker, Entity target, float maxAngleDeg) {
        return isFacingPos(attacker, target.getBoundingBox().getCenter(), maxAngleDeg);
    }

    /**
     * Move-and-shoot facing check for advancing infantry: verifies head aim aligns within
     * {@code maxHeadAngleDeg} and the target sits within a realistic {@code ±maxBodyArcDeg}
     * frontal/flank shoulder-fire sector relative to walking direction.
     */
    public static boolean isHeadFacingForMovingFire(
            LivingEntity attacker,
            Entity target,
            float maxHeadAngleDeg,
            float maxBodyArcDeg
    ) {
        Vec3 targetPos = target.getBoundingBox().getCenter();
        double dx = targetPos.x - attacker.getX();
        double dz = targetPos.z - attacker.getZ();
        if (dx * dx + dz * dz < 1.0E-4D) {
            return true;
        }
        float desiredYaw = yawTo(attacker, targetPos);
        return Math.abs(Mth.wrapDegrees(desiredYaw - attacker.yHeadRot)) <= maxHeadAngleDeg
                && Math.abs(Mth.wrapDegrees(desiredYaw - attacker.yBodyRot)) <= maxBodyArcDeg;
    }

    public static void trackHeadTowardTarget(Mob mob, Entity target, float maxHeadTurnDeg, float maxPitchTurnDeg) {
        mob.getLookControl().setLookAt(target, maxHeadTurnDeg, maxPitchTurnDeg);
        float desiredYaw = yawTo(mob, target.getBoundingBox().getCenter());
        mob.yHeadRot = Mth.approachDegrees(mob.yHeadRot, desiredYaw, maxHeadTurnDeg);
    }

    public static void turnBodyTowardTarget(Mob mob, Entity target, float maxYawTurnDeg, float maxPitchTurnDeg) {
        mob.getLookControl().setLookAt(target, maxYawTurnDeg, maxPitchTurnDeg);
        float desiredYaw = yawTo(mob, target.getBoundingBox().getCenter());
        float nextYaw = Mth.approachDegrees(mob.getYRot(), desiredYaw, maxYawTurnDeg);
        mob.setYRot(nextYaw);
        mob.yBodyRot = nextYaw;
        mob.yHeadRot = Mth.approachDegrees(mob.yHeadRot, desiredYaw, maxYawTurnDeg * 1.35F);
    }

    private CombatFacingGuard() {
    }
}
