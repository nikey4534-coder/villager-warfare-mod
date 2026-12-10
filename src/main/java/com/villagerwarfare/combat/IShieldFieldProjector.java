package com.villagerwarfare.combat;

import com.villagerwarfare.entity.common.IFactionUnit;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/**
 * Capability interface for entities capable of projecting a 3D hemispherical energy shield dome,
 * decoupling both {@link ShieldFieldHelper} and client shield dome rendering from concrete mech classes.
 */
public interface IShieldFieldProjector extends IFactionUnit {
    Entity asShieldEntity();

    boolean canInterceptWithShield();

    void absorbShieldEnergyDamage(
            ServerLevel serverLevel,
            float rawDrain,
            Vec3 impactPos,
            @Nullable Entity attacker
    );

    boolean isShieldHiddenInPreview();

    int getShieldBattery();

    int getShieldMaxBattery();

    float getInterpolatedShieldFieldAlpha(float partialTick);

    float getInterpolatedShieldHitFlash(float partialTick);
}
