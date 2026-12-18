package com.villagerwarfare.client.model;

import com.villagerwarfare.VillagerWarfareMod;
import com.villagerwarfare.entity.mech.BastionMechEntity;
import com.villagerwarfare.item.mech.MechWeaponKind;
import net.minecraft.util.Mth;
import software.bernie.geckolib.animation.AnimationProcessor;
import software.bernie.geckolib.animation.AnimationState;
import software.bernie.geckolib.cache.object.GeoBone;
import software.bernie.geckolib.model.DefaultedEntityGeoModel;

/**
 * Dynamic GeckoLib 4 model for {@link BastionMechEntity}:
 * drives dorsal back-gantry deployment and heavy armored leg bracing on top of the
 * shared {@link MechModelBoneHelper} pipeline for legs, dual arms, and dual mirrored shoulders.
 */
public class BastionMechModel extends DefaultedEntityGeoModel<BastionMechEntity> {
    public BastionMechModel() {
        super(VillagerWarfareMod.id("bastion_mech"), true);
    }

    @Override
    public void setCustomAnimations(
            BastionMechEntity animatable,
            long instanceId,
            AnimationState<BastionMechEntity> animationState
    ) {
        super.setCustomAnimations(animatable, instanceId, animationState);
        float partialTick = animationState.getPartialTick();
        boolean suppressAnim = animatable.isInGuiPreview() || animatable.isUnderModification();
        AnimationProcessor<?> processor = this.getAnimationProcessor();

        float rawDeploy = suppressAnim ? 0.0F : animatable.getInterpolatedDeployProgress(partialTick);
        float deployEase = rawDeploy * rawDeploy * (3.0F - 2.0F * rawDeploy);
        float stowedFrac = 1.0F - deployEase;

        // 1. Shared leg/pelvis/torso/head animation (heavy fortress legs brace on deploy)
        float stridePhase = animatable.getInterpolatedStridePhase(partialTick);
        float strideAmp = animatable.getInterpolatedStrideAmplitude(partialTick) * stowedFrac;
        float walkSwing = Mth.sin(stridePhase) * 0.38F * strideAmp;

        ChainfistModelAnimator.BodyPose bodyPose = ChainfistModelAnimator.computeBodyPose(
                animatable, suppressAnim, partialTick
        );

        GeoBone torsoBone = MechModelBoneHelper.applyLegsPelvisTorsoAndHead(
                processor,
                animatable,
                bodyPose,
                stridePhase,
                strideAmp,
                0.38F,
                1.15F,
                0.04F,
                -BastionMechEntity.DEPLOY_PELVIS_DROP_PX * deployEase
        );

        // Explicit per-frame overwrite for inner diagonal thigh hydraulic pistons (AGENTS.md §3)
        float pistonTiltRad = (20.0F + 2.5F * deployEase) * Mth.DEG_TO_RAD;
        GeoBone leftThighPiston = processor.getBone("left_thigh_piston");
        if (leftThighPiston != null) {
            leftThighPiston.setRotX(0.0F);
            leftThighPiston.setRotY(0.0F);
            leftThighPiston.setRotZ(-pistonTiltRad);
        }
        GeoBone rightThighPiston = processor.getBone("right_thigh_piston");
        if (rightThighPiston != null) {
            rightThighPiston.setRotX(0.0F);
            rightThighPiston.setRotY(0.0F);
            rightThighPiston.setRotZ(pistonTiltRad);
        }

        // 2. Body yaw delta compensation (zeroed during GUI preview & modification)
        float renderedBodyYaw = Mth.rotLerp(partialTick, animatable.yBodyRotO, animatable.yBodyRot);
        float bodyYawDeltaDeg = MechModelBoneHelper.computeBodyYawDeltaDeg(
                animatable, renderedBodyYaw, suppressAnim, partialTick
        );
        float effectiveBodyYawDeg = renderedBodyYaw + bodyYawDeltaDeg;

        float torsoRotX = torsoBone != null ? torsoBone.getRotX() : 0.0F;
        float torsoRotY = torsoBone != null ? torsoBone.getRotY() : 0.0F;
        float torsoRotZ = torsoBone != null ? torsoBone.getRotZ() : 0.0F;

        // 3. Dual Arms
        MechModelBoneHelper.applyDualArms(
                processor,
                animatable,
                bodyPose,
                walkSwing,
                effectiveBodyYawDeg,
                bodyYawDeltaDeg,
                torsoRotX,
                torsoRotY,
                torsoRotZ,
                suppressAnim,
                partialTick
        );

        // 4. Dual Mirrored Shoulders (Left & Right)
        MechModelBoneHelper.applyShoulderHardpoint(
                processor,
                animatable,
                "left_sh_bare_cap",
                "left_sh_",
                animatable.getLeftShoulderWeapon(),
                animatable.getLeftShoulderRuntime(),
                bodyYawDeltaDeg,
                torsoRotX,
                torsoRotY,
                torsoRotZ,
                partialTick
        );
        MechModelBoneHelper.applyShoulderHardpoint(
                processor,
                animatable,
                "right_sh_bare_cap",
                "right_sh_",
                animatable.getRightShoulderWeapon(),
                animatable.getRightShoulderRuntime(),
                bodyYawDeltaDeg,
                torsoRotX,
                torsoRotY,
                torsoRotZ,
                partialTick
        );

        // 5. Dorsal Back Deployable Heavy Weapon Gantry
        this.applyBackDeployModule(
                processor, animatable, deployEase, stowedFrac,
                bodyYawDeltaDeg, torsoRotX, torsoRotY, torsoRotZ, partialTick
        );
    }

    private void applyBackDeployModule(
            AnimationProcessor<?> processor,
            BastionMechEntity animatable,
            float deployEase,
            float stowedFrac,
            float bodyYawDeltaDeg,
            float torsoRotX,
            float torsoRotY,
            float torsoRotZ,
            float partialTick
    ) {
        MechWeaponKind back = animatable.getBackWeapon();
        boolean hasBack = back.isBackDeployWeapon();

        MechModelBoneHelper.setBoneHidden(processor, "back_bare_cap", hasBack);
        MechModelBoneHelper.setBoneHidden(processor, "back_weapon_turret", !hasBack);
        MechModelBoneHelper.setBoneHidden(processor, "back_railgun", back != MechWeaponKind.BACK_RAILGUN);
        MechModelBoneHelper.setBoneHidden(processor, "back_siege_cannon", back != MechWeaponKind.BACK_SIEGE_CANNON);
        MechModelBoneHelper.setBoneHidden(processor, "back_saturation_rocket", back != MechWeaponKind.BACK_SATURATION_ROCKET);
        MechModelBoneHelper.setBoneHidden(processor, "back_beacon_artillery", back != MechWeaponKind.BACK_BEACON_ARTILLERY);

        GeoBone lift = processor.getBone("back_weapon_lift");
        if (lift != null) {
            // Stow = pure vertical drop: the dorsal turret housing sinks back inside the pack
            // (see generate_bastion_mech_assets.add_back_deploy_weapons). No backward slide,
            // otherwise the wide housing would drop out of the back of the backpack.
            lift.setPosY(-15.0F * stowedFrac);
            lift.setPosZ(0.0F);
        }

        GeoBone turret = processor.getBone("back_weapon_turret");
        GeoBone pitchBone = processor.getBone("back_weapon_pitch");
        if (!hasBack) {
            if (turret != null) {
                turret.setRotY(0.0F);
                turret.setRotZ(0.0F);
            }
            if (pitchBone != null) {
                pitchBone.setRotX(0.0F);
            }
            MechModelBoneHelper.setBonePosZ(processor, "back_railgun_barrel", 0.0F);
            MechModelBoneHelper.setBonePosZ(processor, "back_siege_barrel", 0.0F);
            MechModelBoneHelper.setBonePosZ(processor, "back_rocket_pod", 0.0F);
            MechModelBoneHelper.setBonePosZ(processor, "back_beacon_tube", 0.0F);
            return;
        }

        float effectiveRelYawDeg = (animatable.getInterpolatedBackRelYaw(partialTick) + bodyYawDeltaDeg) * deployEase;
        float aimedPitchRad = -animatable.getInterpolatedBackPitch(partialTick) * Mth.DEG_TO_RAD;
        // Blend smoothly between stowed vertical pack tilt and deployed combat pitch
        float stowedTiltRad = 72.0F * Mth.DEG_TO_RAD;
        float finalPitchRad = Mth.lerp(deployEase, stowedTiltRad, aimedPitchRad) - torsoRotX * deployEase;

        if (turret != null) {
            turret.setRotY(-effectiveRelYawDeg * Mth.DEG_TO_RAD - torsoRotY * deployEase);
            turret.setRotZ(-torsoRotZ * deployEase);
        }
        if (pitchBone != null) {
            pitchBone.setRotX(finalPitchRad);
        }

        float backRecoil = animatable.getInterpolatedBackRecoil(partialTick) * deployEase;
        MechModelBoneHelper.setBonePosZ(processor, "back_railgun_barrel", back == MechWeaponKind.BACK_RAILGUN ? backRecoil * 3.0F : 0.0F);
        MechModelBoneHelper.setBonePosZ(processor, "back_siege_barrel", back == MechWeaponKind.BACK_SIEGE_CANNON ? backRecoil * 3.4F : 0.0F);
        MechModelBoneHelper.setBonePosZ(processor, "back_rocket_pod", back == MechWeaponKind.BACK_SATURATION_ROCKET ? backRecoil * 1.4F : 0.0F);
        MechModelBoneHelper.setBonePosZ(processor, "back_beacon_tube", back == MechWeaponKind.BACK_BEACON_ARTILLERY ? backRecoil * 2.6F : 0.0F);
    }
}
