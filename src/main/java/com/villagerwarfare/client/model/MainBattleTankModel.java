package com.villagerwarfare.client.model;

import com.villagerwarfare.VillagerWarfareMod;
import com.villagerwarfare.entity.vehicle.MainBattleTankEntity;
import net.minecraft.util.Mth;
import software.bernie.geckolib.animation.AnimationState;
import software.bernie.geckolib.cache.object.GeoBone;
import software.bernie.geckolib.model.DefaultedEntityGeoModel;

/**
 * GeckoLib 4 model for MainBattleTankEntity.
 * Strictly overwrites programmatic aim bones every frame (AGENTS.md §1/§2/§3/§4).
 */
public class MainBattleTankModel extends DefaultedEntityGeoModel<MainBattleTankEntity> {
    public MainBattleTankModel() {
        super(VillagerWarfareMod.id("main_battle_tank"));
    }

    @Override
    public void setCustomAnimations(
            MainBattleTankEntity animatable,
            long instanceId,
            AnimationState<MainBattleTankEntity> animationState
    ) {
        super.setCustomAnimations(animatable, instanceId, animationState);
        float partialTick = animationState.getPartialTick();

        // Body yaw residual compensation (isolated in GUI preview per AGENTS.md §2)
        float bodyResidualDeg = 0.0F;
        if (!animatable.isInGuiPreview()) {
            float renderedBodyYaw = Mth.rotLerp(partialTick, animatable.yBodyRotO, animatable.yBodyRot);
            bodyResidualDeg = Mth.wrapDegrees(animatable.getSyncedBodyYaw() - renderedBodyYaw);
        }

        float turretRelYawDeg = animatable.getInterpolatedTurretRelYaw(partialTick) + bodyResidualDeg;
        float gunPitchDeg = animatable.getInterpolatedGunPitch(partialTick);
        float commanderYawDeg = animatable.getInterpolatedCommanderYaw(partialTick);
        byte deployState = animatable.getDeployState();

        GeoBone turretYawBone = this.getAnimationProcessor().getBone("turret_yaw");
        if (turretYawBone != null) {
            turretYawBone.setRotY(-turretRelYawDeg * Mth.DEG_TO_RAD);
        }

        GeoBone commanderSightBone = this.getAnimationProcessor().getBone("commander_sight_yaw");
        if (commanderSightBone != null) {
            commanderSightBone.setRotY(-commanderYawDeg * Mth.DEG_TO_RAD);
        }

        GeoBone twinGunPitchBone = this.getAnimationProcessor().getBone("twin_gun_pitch");
        if (twinGunPitchBone != null) {
            if (deployState == MainBattleTankEntity.STATE_TANK) {
                twinGunPitchBone.setRotX(-gunPitchDeg * Mth.DEG_TO_RAD);
            } else {
                twinGunPitchBone.setRotX(0.0F);
            }
        }

        GeoBone siegeMountPitchBone = this.getAnimationProcessor().getBone("siege_cannon_mount_pitch");
        GeoBone siegeGunPitchBone = this.getAnimationProcessor().getBone("siege_cannon_pitch");
        if (siegeGunPitchBone != null) {
            if (deployState == MainBattleTankEntity.STATE_SIEGE) {
                // Compensate for parent siege_cannon_mount_pitch animated elevation (-32 deg -> +32 deg rotX)
                float mountRotX = siegeMountPitchBone != null ? siegeMountPitchBone.getRotX() : 0.0F;
                siegeGunPitchBone.setRotX((-gunPitchDeg * Mth.DEG_TO_RAD) - mountRotX);
            } else {
                siegeGunPitchBone.setRotX(0.0F);
            }
        }
    }
}
