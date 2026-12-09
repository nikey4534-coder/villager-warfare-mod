package com.villagerwarfare.client.model;

import com.villagerwarfare.VillagerWarfareMod;
import com.villagerwarfare.entity.mech.BastionMechEntity;
import com.villagerwarfare.item.mech.MechWeaponKind;
import net.minecraft.util.Mth;
import software.bernie.geckolib.animation.AnimationState;
import software.bernie.geckolib.cache.object.GeoBone;
import software.bernie.geckolib.model.DefaultedEntityGeoModel;

/**
 * Dynamic GeckoLib 4 model for {@link BastionMechEntity}:
 * drives anchor/deploy outrigger legs and pelvis drop, dorsal stow-to-deploy gantry lift,
 * all 5 modular hardpoints (dual arms, dual mirrored shoulders, 4 back deploy weapons),
 * torso rotation cancellation on every ranged/turret bone, child-only axial recoil,
 * and GUI preview isolation strictly obeying all AGENTS.md invariants.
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

        float rawDeploy = suppressAnim ? 0.0F : animatable.getInterpolatedDeployProgress(partialTick);
        float deployEase = rawDeploy * rawDeploy * (3.0F - 2.0F * rawDeploy);
        float stowedFrac = 1.0F - deployEase;

        // 1. Leg stride, deploy outrigger stabilizers & pelvis stance
        float stridePhase = animatable.getInterpolatedStridePhase(partialTick);
        float strideAmp = animatable.getInterpolatedStrideAmplitude(partialTick) * stowedFrac;
        float swing = Mth.sin(stridePhase) * 0.50F * strideAmp;

        ChainfistModelAnimator.BodyPose bodyPose = ChainfistModelAnimator.computeBodyPose(
                animatable, suppressAnim, partialTick
        );

        float legBlend = 1.0F - 0.55F * bodyPose.maxWeight();
        GeoBone leftLeg = this.getAnimationProcessor().getBone("left_leg");
        if (leftLeg != null) {
            leftLeg.setRotX(swing * legBlend + bodyPose.leftLegRotX());
        }
        GeoBone rightLeg = this.getAnimationProcessor().getBone("right_leg");
        if (rightLeg != null) {
            rightLeg.setRotX(-swing * legBlend + bodyPose.rightLegRotX());
        }

        // Hydraulic outriggers: fold forward/backward & up when stowed, plant flush on y=0 when anchored
        this.applyAnchorLeg("anchor_fl", 0.92F * stowedFrac, 2.5F * stowedFrac);
        this.applyAnchorLeg("anchor_fr", 0.92F * stowedFrac, 2.5F * stowedFrac);
        this.applyAnchorLeg("anchor_rl", -0.92F * stowedFrac, 2.5F * stowedFrac);
        this.applyAnchorLeg("anchor_rr", -0.92F * stowedFrac, 2.5F * stowedFrac);

        GeoBone pelvis = this.getAnimationProcessor().getBone("pelvis");
        if (pelvis != null) {
            float walkBob = Math.abs(Mth.cos(stridePhase)) * 0.95F * strideAmp;
            pelvis.setPosY(walkBob + bodyPose.pelvisDropY() - BastionMechEntity.DEPLOY_PELVIS_DROP_PX * deployEase);
            pelvis.setPosZ(bodyPose.pelvisShiftZ());
            pelvis.setRotZ(Mth.sin(stridePhase) * 0.04F * strideAmp);
        }

        GeoBone torsoBone = this.getAnimationProcessor().getBone("torso");
        if (torsoBone != null && !animatable.isLeftMeleeSwingingClient() && !animatable.isRightMeleeSwingingClient()) {
            if (bodyPose.maxWeight() > 0.001F) {
                torsoBone.setRotX(bodyPose.torsoRotX());
                torsoBone.setRotY(bodyPose.torsoRotY());
                torsoBone.setRotZ(bodyPose.torsoRotZ());
            } else if (!animatable.isGatlingActive() && !animatable.isAnyShoulderMissileLaunching()) {
                torsoBone.setRotX(0.0F);
                torsoBone.setRotY(0.0F);
                torsoBone.setRotZ(0.0F);
            }
        }

        ChainfistModelAnimator.applyHeadStabilization(
                this.getAnimationProcessor(),
                bodyPose,
                animatable.isLeftMeleeSwingingClient() || animatable.isRightMeleeSwingingClient()
        );

        // 2. Body yaw delta compensation (zeroed during GUI preview & modification)
        float renderedBodyYaw = Mth.rotLerp(partialTick, animatable.yBodyRotO, animatable.yBodyRot);
        float bodyYawDeltaDeg = !suppressAnim
                ? Mth.clamp(Mth.wrapDegrees(animatable.getInterpolatedSyncedBodyYaw(partialTick) - renderedBodyYaw), -85.0F, 85.0F)
                : 0.0F;
        float effectiveBodyYawDeg = renderedBodyYaw + bodyYawDeltaDeg;

        float torsoRotX = torsoBone != null ? torsoBone.getRotX() : 0.0F;
        float torsoRotY = torsoBone != null ? torsoBone.getRotY() : 0.0F;
        float torsoRotZ = torsoBone != null ? torsoBone.getRotZ() : 0.0F;

        // 3. Dual Arms
        if (!animatable.isLeftMeleeSwingingClient()) {
            this.applyProceduralArmPose("left_arm", true, animatable.getLeftArmWeapon(),
                    animatable.getLeftArmRuntime(), animatable, bodyPose, -swing, effectiveBodyYawDeg, suppressAnim, partialTick);
        }
        if (!animatable.isRightMeleeSwingingClient()) {
            this.applyProceduralArmPose("right_arm", false, animatable.getRightArmWeapon(),
                    animatable.getRightArmRuntime(), animatable, bodyPose, swing, effectiveBodyYawDeg, suppressAnim, partialTick);
        }

        this.applyArmModule(animatable, "right", animatable.getRightArmWeapon(), animatable.getRightArmRuntime(),
                animatable.isRightMeleeSwingingClient(), bodyYawDeltaDeg, torsoRotX, torsoRotY, torsoRotZ, suppressAnim, partialTick);
        this.applyArmModule(animatable, "left", animatable.getLeftArmWeapon(), animatable.getLeftArmRuntime(),
                animatable.isLeftMeleeSwingingClient(), bodyYawDeltaDeg, torsoRotX, torsoRotY, torsoRotZ, suppressAnim, partialTick);

        // 4. Dual Mirrored Shoulders (Left & Right)
        this.applyShoulderHardpoint(animatable, "left_sh", animatable.getLeftShoulderWeapon(),
                animatable.getLeftShoulderRuntime(), bodyYawDeltaDeg, torsoRotX, torsoRotY, torsoRotZ, partialTick);
        this.applyShoulderHardpoint(animatable, "right_sh", animatable.getRightShoulderWeapon(),
                animatable.getRightShoulderRuntime(), bodyYawDeltaDeg, torsoRotX, torsoRotY, torsoRotZ, partialTick);

        // 5. Dorsal Back Deployable Heavy Weapon Gantry
        this.applyBackDeployModule(animatable, deployEase, stowedFrac, bodyYawDeltaDeg, torsoRotX, torsoRotY, torsoRotZ, partialTick);
    }

    private void applyAnchorLeg(String boneName, float rotXRad, float liftPx) {
        GeoBone bone = this.getAnimationProcessor().getBone(boneName);
        if (bone != null) {
            bone.setRotX(rotXRad);
            bone.setPosY(liftPx);
        }
    }

    private void applyProceduralArmPose(
            String armBoneName, boolean isLeft, MechWeaponKind weapon, BastionMechEntity.ArmRuntime runtime,
            BastionMechEntity animatable, ChainfistModelAnimator.BodyPose bodyPose, float walkSwing,
            float effectiveBodyYawDeg, boolean suppressAnim, float partialTick
    ) {
        GeoBone armBone = this.getAnimationProcessor().getBone(armBoneName);
        if (armBone == null) {
            return;
        }
        float idleRotX = weapon.isRangedArmWeapon() ? 0.0F : walkSwing * 0.45F;
        ChainfistModelAnimator.ArmPose armPose;
        if (!suppressAnim
                && !weapon.isRangedArmWeapon()
                && runtime.getChainChannel().getInterpolatedPoseWeight(partialTick) <= 0.001F
                && bodyPose.maxWeight() > 0.001F) {
            armPose = ChainfistModelAnimator.computeCounterArmPose(bodyPose, isLeft, idleRotX, 0.0F, 0.0F);
        } else {
            armPose = ChainfistModelAnimator.computeArmPose(
                    animatable, runtime.getChainChannel(), effectiveBodyYawDeg, idleRotX, 0.0F, 0.0F, suppressAnim, partialTick
            );
        }
        float rotX = armPose.rotX();
        if (weapon == MechWeaponKind.ARM_PILE_BUNKER) {
            float recoil = runtime.getInterpolatedRecoil(partialTick);
            if (recoil > 0.01F) {
                rotX = 0.12F * recoil;
            }
        }
        armBone.setPosX(armPose.posX());
        armBone.setPosY(armPose.posY());
        armBone.setPosZ(armPose.posZ());
        armBone.setRotX(rotX);
        armBone.setRotY(armPose.rotY());
        armBone.setRotZ(armPose.rotZ());
    }

    private void applyArmModule(
            BastionMechEntity animatable, String side, MechWeaponKind weapon, BastionMechEntity.ArmRuntime runtime,
            boolean swingingMelee, float bodyYawDeltaDeg, float torsoRotX, float torsoRotY, float torsoRotZ,
            boolean suppressAnim, float partialTick
    ) {
        boolean isRanged = weapon.isRangedArmWeapon();
        this.setBoneHidden(side + "_fist", weapon != MechWeaponKind.NONE);
        this.setBoneHidden(side + "_weapon_gimbal", !isRanged);
        this.setBoneHidden(side + "_gatling", weapon != MechWeaponKind.ARM_GATLING);
        this.setBoneHidden(side + "_ammo_feed", weapon != MechWeaponKind.ARM_GATLING);
        this.setBoneHidden(side + "_shotgun", weapon != MechWeaponKind.ARM_SHOTGUN);
        this.setBoneHidden(side + "_burst_rifle", weapon != MechWeaponKind.ARM_BURST_RIFLE);
        this.setBoneHidden(side + "_chainfist", weapon != MechWeaponKind.ARM_CHAINFIST);
        this.setBoneHidden(side + "_seismic_hammer", weapon != MechWeaponKind.ARM_SEISMIC_HAMMER);
        this.setBoneHidden(side + "_pile_bunker", weapon != MechWeaponKind.ARM_PILE_BUNKER);

        ChainfistModelAnimator.applyChainfistWeaponBones(
                this.getAnimationProcessor(), side, animatable, runtime.getChainChannel(),
                runtime.getInterpolatedBarrelSpin(partialTick), suppressAnim, partialTick
        );
        this.setBonePosZ(side + "_pile_bunker_spike",
                weapon == MechWeaponKind.ARM_PILE_BUNKER ? -runtime.getInterpolatedRecoil(partialTick) * 9.5F : 0.0F);

        GeoBone gimbal = this.getAnimationProcessor().getBone(side + "_weapon_gimbal");
        if (!isRanged || swingingMelee) {
            if (gimbal != null) {
                gimbal.setRotX(0.0F);
                gimbal.setRotY(0.0F);
                gimbal.setRotZ(0.0F);
                gimbal.setPosZ(0.0F);
            }
            return;
        }
        if (gimbal != null) {
            float effectiveRelYawDeg = runtime.getInterpolatedRelYaw(partialTick) + bodyYawDeltaDeg;
            float pitchDeg = runtime.getInterpolatedPitch(partialTick);
            gimbal.setRotY(-effectiveRelYawDeg * Mth.DEG_TO_RAD - torsoRotY);
            gimbal.setRotX(-pitchDeg * Mth.DEG_TO_RAD - torsoRotX);
            gimbal.setRotZ(-torsoRotZ);
            gimbal.setPosZ(0.0F);
        }

        float kick = switch (weapon) {
            case ARM_GATLING -> 0.55F;
            case ARM_SHOTGUN -> 1.85F;
            case ARM_BURST_RIFLE -> 1.15F;
            default -> 0.0F;
        };
        float recoilPx = runtime.getInterpolatedRecoil(partialTick) * kick;
        this.setBonePosZ(side + "_gatling", weapon == MechWeaponKind.ARM_GATLING ? recoilPx : 0.0F);
        this.setBonePosZ(side + "_shotgun", weapon == MechWeaponKind.ARM_SHOTGUN ? recoilPx : 0.0F);
        this.setBonePosZ(side + "_burst_rifle", weapon == MechWeaponKind.ARM_BURST_RIFLE ? recoilPx : 0.0F);
        if (weapon == MechWeaponKind.ARM_GATLING) {
            GeoBone barrels = this.getAnimationProcessor().getBone(side + "_gatling_barrels");
            if (barrels != null) {
                barrels.setRotZ(runtime.getInterpolatedBarrelSpin(partialTick));
            }
        }
    }

    private void applyShoulderHardpoint(
            BastionMechEntity animatable, String prefix, MechWeaponKind kind, BastionMechEntity.ShoulderRuntime sh,
            float bodyYawDeltaDeg, float torsoRotX, float torsoRotY, float torsoRotZ, float partialTick
    ) {
        this.setBoneHidden(prefix + "_bare_cap", kind != MechWeaponKind.NONE);
        this.setBoneHidden(prefix + "_missile_mount", kind != MechWeaponKind.SHOULDER_MISSILE_POD);
        this.setBoneHidden(prefix + "_howitzer_mount", kind != MechWeaponKind.SHOULDER_HOWITZER);
        this.setBoneHidden(prefix + "_am_mount", kind != MechWeaponKind.SHOULDER_ANTI_MATERIEL);
        this.setBoneHidden(prefix + "_shield_gen_mount", kind != MechWeaponKind.SHOULDER_SHIELD_GENERATOR);

        GeoBone shieldCore = this.getAnimationProcessor().getBone(prefix + "_shield_gen_core");
        if (shieldCore != null) {
            shieldCore.setRotY(kind == MechWeaponKind.SHOULDER_SHIELD_GENERATOR
                    ? animatable.getInterpolatedShieldCoreSpin(partialTick)
                    : 0.0F);
        }

        if (kind == MechWeaponKind.SHOULDER_MISSILE_POD) {
            float lidOpen = sh.getInterpolatedLidOpen(partialTick);
            float podElev = sh.getInterpolatedPodElev(partialTick);
            this.setBoneRotX(prefix + "_missile_pod", podElev);
            this.setBoneRotX(prefix + "_missile_lid_top", lidOpen * 1.85F);
            this.setBoneRotX(prefix + "_missile_lid_bottom", -lidOpen * 1.85F);
        } else {
            this.setBoneRotX(prefix + "_missile_pod", 0.0F);
            this.setBoneRotX(prefix + "_missile_lid_top", 0.0F);
            this.setBoneRotX(prefix + "_missile_lid_bottom", 0.0F);
        }

        if (kind == MechWeaponKind.SHOULDER_HOWITZER) {
            this.applyTurretAim(prefix + "_howitzer_turret", prefix + "_howitzer_cradle", prefix + "_howitzer_barrel",
                    sh.getInterpolatedRelYaw(partialTick) + bodyYawDeltaDeg,
                    sh.getInterpolatedPitch(partialTick),
                    sh.getInterpolatedRecoil(partialTick) * 2.2F,
                    torsoRotX, torsoRotY, torsoRotZ);
        } else {
            this.resetTurretAim(prefix + "_howitzer_turret", prefix + "_howitzer_cradle", prefix + "_howitzer_barrel");
        }

        if (kind == MechWeaponKind.SHOULDER_ANTI_MATERIEL) {
            this.applyTurretAim(prefix + "_am_turret", prefix + "_am_gun", prefix + "_am_barrel",
                    sh.getInterpolatedRelYaw(partialTick) + bodyYawDeltaDeg,
                    sh.getInterpolatedPitch(partialTick),
                    sh.getInterpolatedRecoil(partialTick) * 2.4F,
                    torsoRotX, torsoRotY, torsoRotZ);
        } else {
            this.resetTurretAim(prefix + "_am_turret", prefix + "_am_gun", prefix + "_am_barrel");
        }
    }

    private void applyBackDeployModule(
            BastionMechEntity animatable, float deployEase, float stowedFrac, float bodyYawDeltaDeg,
            float torsoRotX, float torsoRotY, float torsoRotZ, float partialTick
    ) {
        MechWeaponKind back = animatable.getBackWeapon();
        boolean hasBack = back.isBackDeployWeapon();

        this.setBoneHidden("back_bare_cap", hasBack);
        this.setBoneHidden("back_weapon_turret", !hasBack);
        this.setBoneHidden("back_railgun", back != MechWeaponKind.BACK_RAILGUN);
        this.setBoneHidden("back_siege_cannon", back != MechWeaponKind.BACK_SIEGE_CANNON);
        this.setBoneHidden("back_saturation_rocket", back != MechWeaponKind.BACK_SATURATION_ROCKET);
        this.setBoneHidden("back_beacon_artillery", back != MechWeaponKind.BACK_BEACON_ARTILLERY);

        GeoBone lift = this.getAnimationProcessor().getBone("back_weapon_lift");
        if (lift != null) {
            lift.setPosY(-10.0F * stowedFrac);
            lift.setPosZ(13.0F * stowedFrac);
        }

        GeoBone turret = this.getAnimationProcessor().getBone("back_weapon_turret");
        GeoBone pitchBone = this.getAnimationProcessor().getBone("back_weapon_pitch");
        if (!hasBack) {
            if (turret != null) {
                turret.setRotY(0.0F);
                turret.setRotZ(0.0F);
            }
            if (pitchBone != null) {
                pitchBone.setRotX(0.0F);
            }
            this.setBonePosZ("back_railgun_barrel", 0.0F);
            this.setBonePosZ("back_siege_barrel", 0.0F);
            this.setBonePosZ("back_rocket_pod", 0.0F);
            this.setBonePosZ("back_beacon_tube", 0.0F);
            return;
        }

        float effectiveRelYawDeg = (animatable.getInterpolatedBackRelYaw(partialTick) + bodyYawDeltaDeg) * deployEase;
        float aimedPitchRad = -animatable.getInterpolatedBackPitch(partialTick) * Mth.DEG_TO_RAD;
        // Blend smoothly between stowed vertical pack tilt (+rotX pitches -Z barrel upward/back) and deployed combat pitch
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
        this.setBonePosZ("back_railgun_barrel", back == MechWeaponKind.BACK_RAILGUN ? backRecoil * 3.0F : 0.0F);
        this.setBonePosZ("back_siege_barrel", back == MechWeaponKind.BACK_SIEGE_CANNON ? backRecoil * 3.4F : 0.0F);
        this.setBonePosZ("back_rocket_pod", back == MechWeaponKind.BACK_SATURATION_ROCKET ? backRecoil * 1.4F : 0.0F);
        this.setBonePosZ("back_beacon_tube", back == MechWeaponKind.BACK_BEACON_ARTILLERY ? backRecoil * 2.6F : 0.0F);
    }

    private void applyTurretAim(
            String turretBoneName, String pitchBoneName, String recoilBoneName,
            float effectiveRelYawDeg, float pitchDeg, float recoilPx,
            float torsoRotX, float torsoRotY, float torsoRotZ
    ) {
        GeoBone turret = this.getAnimationProcessor().getBone(turretBoneName);
        if (turret != null) {
            turret.setRotY(-effectiveRelYawDeg * Mth.DEG_TO_RAD - torsoRotY);
            turret.setRotZ(-torsoRotZ);
        }
        GeoBone elev = this.getAnimationProcessor().getBone(pitchBoneName);
        if (elev != null) {
            elev.setRotX(-pitchDeg * Mth.DEG_TO_RAD - torsoRotX);
        }
        this.setBonePosZ(recoilBoneName, recoilPx);
    }

    private void resetTurretAim(String turretBoneName, String pitchBoneName, String recoilBoneName) {
        GeoBone turret = this.getAnimationProcessor().getBone(turretBoneName);
        if (turret != null) {
            turret.setRotY(0.0F);
            turret.setRotZ(0.0F);
        }
        GeoBone elev = this.getAnimationProcessor().getBone(pitchBoneName);
        if (elev != null) {
            elev.setRotX(0.0F);
        }
        this.setBonePosZ(recoilBoneName, 0.0F);
    }

    private void setBonePosZ(String name, float val) {
        GeoBone b = this.getAnimationProcessor().getBone(name);
        if (b != null) b.setPosZ(val);
    }

    private void setBoneRotX(String name, float val) {
        GeoBone b = this.getAnimationProcessor().getBone(name);
        if (b != null) b.setRotX(val);
    }

    private void setBoneHidden(String name, boolean hidden) {
        GeoBone b = this.getAnimationProcessor().getBone(name);
        if (b != null) b.setHidden(hidden);
    }
}
