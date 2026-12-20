package com.villagerwarfare.ai;

import com.villagerwarfare.combat.ControlTenacityHelper;
import com.villagerwarfare.entity.common.BarrelPartEntity;
import com.villagerwarfare.entity.common.IFactionUnit;
import java.util.List;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;

/**
 * Reusable barrel obstacle-avoidance solver and sweep-push helper for turrets, tanks, IFVs, and naval guns.
 * Handles elevation over low cover, tall-wall edge stops, long-arc reverse routing, and clear-arc idle patrols.
 */
public final class TurretBarrelObstacleSolver {
    public record BarrelGeometry(
            double trunnionYOffset,
            double trunnionForwardOffset,
            double barrelLengthFromTrunnion,
            double barrelRadius,
            float minPitchDeg,
            float maxPitchDeg
    ) {
    }

    public record StepResult(float yawDeg, float pitchDeg, boolean obstructed) {
    }

    private static final double[] BARREL_SAMPLE_FRACTIONS = {0.30D, 0.53D, 0.77D, 1.00D};
    private static final Vec3 WORLD_UP = new Vec3(0.0D, 1.0D, 0.0D);

    public static Vec3 computeTrunnionPos(Entity turret, float yawDeg, BarrelGeometry geom) {
        Vec3 fwdH = Vec3.directionFromRotation(0.0F, yawDeg).normalize();
        return new Vec3(turret.getX(), turret.getY() + geom.trunnionYOffset(), turret.getZ())
                .add(fwdH.scale(geom.trunnionForwardOffset()));
    }

    public static Vec3 computeBarrelPoint(Entity turret, float yawDeg, float pitchDeg, BarrelGeometry geom, double distFromTrunnion) {
        Vec3 trunnion = computeTrunnionPos(turret, yawDeg, geom);
        Vec3 dir = Vec3.directionFromRotation(pitchDeg, yawDeg).normalize();
        return trunnion.add(dir.scale(distFromTrunnion));
    }

    public static boolean isBarrelClear(Level level, Entity turret, float yawDeg, float pitchDeg, BarrelGeometry geom) {
        Vec3 trunnion = computeTrunnionPos(turret, yawDeg, geom);
        return isBarrelClearFromPivot(
                level,
                turret,
                trunnion,
                yawDeg,
                pitchDeg,
                geom.barrelLengthFromTrunnion(),
                geom.barrelRadius()
        );
    }

    /**
     * Variant of {@link #isBarrelClear} that accepts an explicit world-space trunnion pivot
     * (for offset turrets such as the Main Battle Tank whose turret ring sits behind hull center).
     */
    public static boolean isBarrelClearFromPivot(
            Level level,
            Entity turret,
            Vec3 trunnion,
            float yawDeg,
            float pitchDeg,
            double barrelLengthFromTrunnion,
            double barrelRadius
    ) {
        Vec3 dir = Vec3.directionFromRotation(pitchDeg, yawDeg).normalize();
        Vec3 muzzle = trunnion.add(dir.scale(barrelLengthFromTrunnion));

        BlockHitResult clip = level.clip(new ClipContext(
                trunnion,
                muzzle,
                ClipContext.Block.COLLIDER,
                ClipContext.Fluid.NONE,
                CollisionContext.empty()
        ));
        if (clip.getType() != HitResult.Type.MISS) {
            return false;
        }

        AABB[] sampleBoxes = new AABB[BARREL_SAMPLE_FRACTIONS.length];
        AABB sweepBox = null;

        for (int i = 0; i < BARREL_SAMPLE_FRACTIONS.length; i++) {
            Vec3 p = trunnion.add(dir.scale(barrelLengthFromTrunnion * BARREL_SAMPLE_FRACTIONS[i]));
            AABB sampleBox = new AABB(
                    p.x - barrelRadius, p.y - barrelRadius, p.z - barrelRadius,
                    p.x + barrelRadius, p.y + barrelRadius, p.z + barrelRadius
            );
            if (!level.noBlockCollision(turret, sampleBox)) {
                return false;
            }
            sampleBoxes[i] = sampleBox;
            sweepBox = (sweepBox == null) ? sampleBox : sweepBox.minmax(sampleBox);
        }

        if (sweepBox != null) {
            List<Entity> hardEntities = level.getEntities(
                    turret,
                    sweepBox,
                    e -> e.isAlive()
                            && IFactionUnit.rootEntity(e) != turret
                            && e.canBeCollidedWith()
                            && !e.isPushable()
            );
            for (Entity hardEntity : hardEntities) {
                AABB entityBox = hardEntity.getBoundingBox();
                for (AABB sampleBox : sampleBoxes) {
                    if (entityBox.intersects(sampleBox)) {
                        return false;
                    }
                }
            }
        }
        return true;
    }

    public static float findLowestClearPitch(Level level, Entity turret, float yawDeg, float preferredPitchDeg, BarrelGeometry geom) {
        float start = Mth.clamp(preferredPitchDeg, geom.minPitchDeg(), geom.maxPitchDeg());
        if (isBarrelClear(level, turret, yawDeg, start, geom)) {
            return start;
        }
        for (float p = start - 4.0F; p >= geom.minPitchDeg(); p -= 4.0F) {
            if (isBarrelClear(level, turret, yawDeg, p, geom)) {
                return p;
            }
        }
        if (start > geom.minPitchDeg() && isBarrelClear(level, turret, yawDeg, geom.minPitchDeg(), geom)) {
            return geom.minPitchDeg();
        }
        return Float.NaN;
    }

    public static StepResult stepToward(
            Level level,
            Entity turret,
            float currentYaw,
            float currentPitch,
            float desiredYaw,
            float desiredPitch,
            float maxYawSpeed,
            float maxPitchSpeed,
            BarrelGeometry geom
    ) {
        float clampedDesiredPitch = Mth.clamp(desiredPitch, geom.minPitchDeg(), geom.maxPitchDeg());
        float shortDiff = Mth.wrapDegrees(desiredYaw - currentYaw);
        float shortStepYaw = Mth.wrapDegrees(currentYaw + Mth.clamp(shortDiff, -maxYawSpeed, maxYawSpeed));
        float shortSafePitch = findLowestClearPitch(level, turret, shortStepYaw, clampedDesiredPitch, geom);

        float chosenYaw;
        float targetPitch;
        if (!Float.isNaN(shortSafePitch)) {
            chosenYaw = shortStepYaw;
            targetPitch = shortSafePitch;
        } else if (Math.abs(shortDiff) > 10.0F && isLongArcClear(level, turret, currentYaw, desiredYaw, shortDiff, geom)) {
            float longDir = -Math.signum(shortDiff);
            float longStepYaw = Mth.wrapDegrees(currentYaw + longDir * maxYawSpeed);
            float longSafePitch = findLowestClearPitch(level, turret, longStepYaw, clampedDesiredPitch, geom);
            if (!Float.isNaN(longSafePitch)) {
                chosenYaw = longStepYaw;
                targetPitch = longSafePitch;
            } else {
                chosenYaw = currentYaw;
                float holdPitch = findLowestClearPitch(level, turret, currentYaw, clampedDesiredPitch, geom);
                targetPitch = Float.isNaN(holdPitch) ? currentPitch : holdPitch;
            }
        } else {
            chosenYaw = currentYaw;
            float holdPitch = findLowestClearPitch(level, turret, currentYaw, clampedDesiredPitch, geom);
            targetPitch = Float.isNaN(holdPitch) ? currentPitch : holdPitch;
        }

        float nextPitch = Mth.clamp(
                currentPitch + Mth.clamp(targetPitch - currentPitch, -maxPitchSpeed, maxPitchSpeed),
                geom.minPitchDeg(),
                geom.maxPitchDeg()
        );

        float finalYaw;
        if (isBarrelClear(level, turret, chosenYaw, nextPitch, geom)) {
            finalYaw = chosenYaw;
        } else if (isBarrelClear(level, turret, currentYaw, nextPitch, geom)) {
            // Elevate over low cover before sweeping horizontally across it
            finalYaw = currentYaw;
        } else {
            float halfYaw = Mth.rotLerp(0.5F, currentYaw, chosenYaw);
            if (isBarrelClear(level, turret, halfYaw, nextPitch, geom)) {
                finalYaw = halfYaw;
            } else {
                finalYaw = currentYaw;
                if (!isBarrelClear(level, turret, currentYaw, nextPitch, geom)) {
                    nextPitch = currentPitch;
                }
            }
        }

        boolean obstructed = !isBarrelClear(level, turret, desiredYaw, clampedDesiredPitch, geom)
                || Math.abs(Mth.wrapDegrees(chosenYaw - finalYaw)) > 0.5F
                || Math.abs(targetPitch - clampedDesiredPitch) > 1.0F;
        return new StepResult(finalYaw, nextPitch, obstructed);
    }

    private static boolean isLongArcClear(
            Level level,
            Entity turret,
            float currentYaw,
            float desiredYaw,
            float shortDiff,
            BarrelGeometry geom
    ) {
        float longDir = -Math.signum(shortDiff);
        float longSpan = 360.0F - Math.abs(shortDiff);
        int steps = Math.max(1, Mth.floor(longSpan / 30.0F));
        for (int i = 1; i <= steps; i++) {
            float probeYaw = Mth.wrapDegrees(currentYaw + longDir * (longSpan * (i / (float) steps)));
            if (Float.isNaN(findLowestClearPitch(level, turret, probeYaw, -4.0F, geom))) {
                return false;
            }
        }
        return !Float.isNaN(findLowestClearPitch(level, turret, desiredYaw, -4.0F, geom));
    }

    public static boolean canPatrolAt(Level level, Entity turret, float yawDeg, float patrolPitchDeg, BarrelGeometry geom) {
        return !Float.isNaN(findLowestClearPitch(level, turret, yawDeg, patrolPitchDeg, geom));
    }

    public static void pushEntitiesOutOfParts(
            Level level,
            Entity turret,
            BarrelPartEntity[] parts,
            float deltaYawDeg,
            float currentYawDeg
    ) {
        if (level.isClientSide || Math.abs(deltaYawDeg) <= 0.15F) {
            return;
        }
        Vec3 fwd = Vec3.directionFromRotation(0.0F, currentYawDeg).normalize();
        Vec3 right = fwd.cross(WORLD_UP);
        right = right.lengthSqr() > 1.0E-5D ? right.normalize() : new Vec3(1.0D, 0.0D, 0.0D);
        Vec3 sweepDir = deltaYawDeg > 0.0F ? right.scale(-1.0D) : right;

        for (BarrelPartEntity part : parts) {
            AABB partBox = part.getBoundingBox().inflate(0.18D);
            Vec3 partCenter = partBox.getCenter();
            List<Entity> pushables = level.getEntities(
                    turret,
                    partBox,
                    e -> e.isAlive()
                            && e.isPushable()
                            && !e.isSpectator()
                            && IFactionUnit.rootEntity(e) != turret
            );
            for (Entity entity : pushables) {
                Vec3 out = entity.getBoundingBox().getCenter().subtract(partCenter);
                Vec3 horizOut = new Vec3(out.x, 0.0D, out.z);
                Vec3 outDir = horizOut.lengthSqr() > 1.0E-4D ? horizOut.normalize() : Vec3.ZERO;
                Vec3 impulse = sweepDir.scale(0.16D).add(outDir.scale(0.08D));
                ControlTenacityHelper.applyControlledImpulse(entity, impulse.x, 0.04D, impulse.z);
            }
        }
    }

    private TurretBarrelObstacleSolver() {
    }
}
