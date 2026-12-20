package com.villagerwarfare.client.model;

import com.villagerwarfare.VillagerWarfareMod;
import com.villagerwarfare.entity.vehicle.MainBattleTankEntity;
import net.minecraft.util.Mth;
import software.bernie.geckolib.animation.AnimationState;
import software.bernie.geckolib.cache.object.GeoBone;
import software.bernie.geckolib.model.DefaultedEntityGeoModel;

/**
 * GeckoLib 4 model for MainBattleTankEntity.
 * Strictly overwrites all 4 programmatic aim bones every frame (AGENTS.md §1/§2/§3/§4),
 * guarantees zero-snap pitch handoffs across DEPLOYING/UNDEPLOYING, and drives reload-end rail charge glow.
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
        float deployProgress = animatable.getDeployProgress();

        GeoBone turretYawBone = this.getAnimationProcessor().getBone("turret_yaw");
        if (turretYawBone != null) {
            turretYawBone.setRotY(-turretRelYawDeg * Mth.DEG_TO_RAD);
        }

        GeoBone commanderSightBone = this.getAnimationProcessor().getBone("commander_sight_yaw");
        if (commanderSightBone != null) {
            commanderSightBone.setRotY(-commanderYawDeg * Mth.DEG_TO_RAD);
        }

        // Twin cannon pitch: smooth level-out in early DEPLOYING, strictly 0 in SIEGE / UNDEPLOYING
        GeoBone twinGunPitchBone = this.getAnimationProcessor().getBone("twin_gun_pitch");
        if (twinGunPitchBone != null) {
            if (deployState == MainBattleTankEntity.STATE_TANK) {
                twinGunPitchBone.setRotX(-gunPitchDeg * Mth.DEG_TO_RAD);
            } else if (deployState == MainBattleTankEntity.STATE_DEPLOYING && deployProgress < 0.40F) {
                float blend = 1.0F - (deployProgress / 0.40F);
                twinGunPitchBone.setRotX(-gunPitchDeg * blend * Mth.DEG_TO_RAD);
            } else {
                twinGunPitchBone.setRotX(0.0F);
            }
        }

        // Siege cannon pitch: compensates animated siege_cannon_mount_pitch (-32 deg) with zero-snap handoff
        GeoBone siegeMountPitchBone = this.getAnimationProcessor().getBone("siege_cannon_mount_pitch");
        GeoBone siegeGunPitchBone = this.getAnimationProcessor().getBone("siege_cannon_pitch");
        if (siegeGunPitchBone != null) {
            float mountRotX = siegeMountPitchBone != null ? siegeMountPitchBone.getRotX() : 0.0F;
            if (deployState == MainBattleTankEntity.STATE_SIEGE) {
                siegeGunPitchBone.setRotX((-gunPitchDeg * Mth.DEG_TO_RAD) - mountRotX);
            } else if (deployState == MainBattleTankEntity.STATE_UNDEPLOYING && deployProgress > 0.72F) {
                float blend = (deployProgress - 0.72F) / 0.28F;
                siegeGunPitchBone.setRotX(((-gunPitchDeg * Mth.DEG_TO_RAD) - mountRotX) * blend);
            } else {
                siegeGunPitchBone.setRotX(0.0F);
            }
        }

        // Reload-end capacitor charge pulse on siege_energy_rails_pulse (only during STATE_SIEGE pre-fire window)
        if (deployState == MainBattleTankEntity.STATE_SIEGE && !animatable.isInGuiPreview()) {
            float chargeGlow = animatable.getSiegeChargeGlow();
            if (chargeGlow > 0.05F) {
                GeoBone railsPulseBone = this.getAnimationProcessor().getBone("siege_energy_rails_pulse");
                if (railsPulseBone != null) {
                    float pulse = chargeGlow * (0.72F + 0.28F * Mth.sin((animatable.tickCount + partialTick) * 0.65F));
                    railsPulseBone.setScaleX(pulse);
                    railsPulseBone.setScaleY(pulse);
                    railsPulseBone.setScaleZ(pulse);
                }
            }
        }
    }
}
