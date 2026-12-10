package com.villagerwarfare.combat;

import net.minecraft.world.phys.Vec3;

/**
 * Capability interface for entities projecting a charging holographic railgun aim beam,
 * decoupling client VFX rendering from concrete mech classes.
 */
public interface IRailgunBeamEmitter {
    boolean isEmittingRailgunAimBeam();

    int getRailgunChargeTicksClient();

    int getRailgunChargeMaxTicks();

    int getRailgunLockStartTick();

    float getRailgunLaserLengthClient();

    double getRailgunBarrelLength();

    Vec3 getRailgunPivotPos(float partialTick);

    Vec3 getInterpolatedRailgunAimDirection(float partialTick);
}
