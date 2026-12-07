package com.villagerwarfare.ai;

import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;

/**
 * Reusable smooth yaw/pitch turret tracking controller for fixed turrets, vehicle gunners, and naval batteries.
 */
public class TurretAimController {
    private float currentYaw;
    private float currentPitch;
    private float targetYaw;
    private float targetPitch;

    private final float maxYawSpeedDeg;
    private final float maxPitchSpeedDeg;
    private final float minPitchDeg;
    private final float maxPitchDeg;

    public TurretAimController(
            float maxYawSpeedDeg,
            float maxPitchSpeedDeg,
            float minPitchDeg,
            float maxPitchDeg
    ) {
        this.maxYawSpeedDeg = maxYawSpeedDeg;
        this.maxPitchSpeedDeg = maxPitchSpeedDeg;
        this.minPitchDeg = minPitchDeg;
        this.maxPitchDeg = maxPitchDeg;
    }

    public void setAngles(float yawDeg, float pitchDeg) {
        this.currentYaw = Mth.wrapDegrees(yawDeg);
        this.currentPitch = Mth.clamp(pitchDeg, this.minPitchDeg, this.maxPitchDeg);
    }

    public void aimAt(Vec3 pivotPos, Vec3 targetPos) {
        Vec3 delta = targetPos.subtract(pivotPos);
        double horizDist = Math.sqrt(delta.x * delta.x + delta.z * delta.z);
        if (horizDist < 1.0E-5D && Math.abs(delta.y) < 1.0E-5D) {
            return;
        }
        this.targetYaw = (float) (Mth.atan2(-delta.x, delta.z) * Mth.RAD_TO_DEG);
        this.targetPitch = Mth.clamp(
                (float) (-Mth.atan2(delta.y, Math.max(1.0E-5D, horizDist)) * Mth.RAD_TO_DEG),
                this.minPitchDeg,
                this.maxPitchDeg
        );
    }

    public void setTargetAngles(float targetYawDeg, float targetPitchDeg) {
        this.targetYaw = Mth.wrapDegrees(targetYawDeg);
        this.targetPitch = Mth.clamp(targetPitchDeg, this.minPitchDeg, this.maxPitchDeg);
    }

    public void tick() {
        float yawDiff = Mth.wrapDegrees(this.targetYaw - this.currentYaw);
        float yawStep = Mth.clamp(yawDiff, -this.maxYawSpeedDeg, this.maxYawSpeedDeg);
        this.currentYaw = Mth.wrapDegrees(this.currentYaw + yawStep);

        float pitchDiff = this.targetPitch - this.currentPitch;
        float pitchStep = Mth.clamp(pitchDiff, -this.maxPitchSpeedDeg, this.maxPitchSpeedDeg);
        this.currentPitch = Mth.clamp(this.currentPitch + pitchStep, this.minPitchDeg, this.maxPitchDeg);
    }

    public boolean isAlignedWithin(float toleranceDeg) {
        float yawErr = Math.abs(Mth.wrapDegrees(this.targetYaw - this.currentYaw));
        float pitchErr = Math.abs(this.targetPitch - this.currentPitch);
        return yawErr <= toleranceDeg && pitchErr <= toleranceDeg;
    }

    public float getCurrentYaw() {
        return this.currentYaw;
    }

    public float getCurrentPitch() {
        return this.currentPitch;
    }

    public Vec3 getAimDirection() {
        return Vec3.directionFromRotation(this.currentPitch, this.currentYaw).normalize();
    }
}
