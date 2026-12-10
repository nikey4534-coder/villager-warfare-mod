package com.villagerwarfare.client.model;

import com.villagerwarfare.entity.mech.AbstractModularMechEntity;
import com.villagerwarfare.entity.mech.MechArmRuntime;
import com.villagerwarfare.entity.mech.MechShoulderRuntime;
import com.villagerwarfare.item.mech.MechWeaponKind;
import net.minecraft.util.Mth;
import software.bernie.geckolib.animation.AnimationProcessor;
import software.bernie.geckolib.cache.object.GeoBone;

/**
 * Shared GeckoLib bone manipulation helper for all modular mechs
 * ({@link HeavyMechModel}, {@link BastionMechModel}, and future variants):
 * guarantees explicit absolute overwrites (never incremental accumulation),
 * torso rotation cancellation on gimbals/turrets, child-only axial recoil,
 * and GUI-preview/maintenance lag compensation isolation per {@code AGENTS.md}.
 */
public final class MechModelBoneHelper {
    private MechModelBoneHelper() {
    }

    public static float computeBodyYawDeltaDeg(
            AbstractModularMechEntity animatable,
            float renderedBodyYaw,
            boolean suppressAnim,
            float partialTick
    ) {
        if (suppressAnim) {
            return 0.0F;
        }
        return Mth.clamp(
                Mth.wrapDegrees(animatable.getInterpolatedSyncedBodyYaw(partialTick) - renderedBodyYaw),
                -85.0F,
                85.0F
        );
    }

    public static GeoBone applyLegsPelvisTorsoAndHead(
            AnimationProcessor<?> processor,
            AbstractModularMechEntity animatable,
            ChainfistModelAnimator.BodyPose bodyPose,
            float stridePhase,
            float strideAmp,
            float legSwingFactor,
            float pelvisBobFactor,
            float pelvisTiltFactor,
            float extraPelvisOffsetY
    ) {
        float swing = Mth.sin(stridePhase) * legSwingFactor * strideAmp;
        float legBlend = 1.0F - 0.55F * bodyPose.maxWeight();

        GeoBone leftLeg = processor.getBone("left_leg");
        if (leftLeg != null) {
            leftLeg.setRotX(swing * legBlend + bodyPose.leftLegRotX());
        }
        GeoBone rightLeg = processor.getBone("right_leg");
        if (rightLeg != null) {
            rightLeg.setRotX(-swing * legBlend + bodyPose.rightLegRotX());
        }

        GeoBone pelvis = processor.getBone("pelvis");
        if (pelvis != null) {
            float walkBob = Math.abs(Mth.cos(stridePhase)) * pelvisBobFactor * strideAmp;
            pelvis.setPosY(walkBob + bodyPose.pelvisDropY() + extraPelvisOffsetY);
            pelvis.setPosZ(bodyPose.pelvisShiftZ());
            pelvis.setRotZ(Mth.sin(stridePhase) * pelvisTiltFactor * strideAmp);
        }

        GeoBone torsoBone = processor.getBone("torso");
        if (torsoBone != null
                && !animatable.isLeftMeleeSwingingClient()
                && !animatable.isRightMeleeSwingingClient()) {
            if (bodyPose.maxWeight() > 0.001F) {
                torsoBone.setRotX(bodyPose.torsoRotX());
                torsoBone.setRotY(bodyPose.torsoRotY());
                torsoBone.setRotZ(bodyPose.torsoRotZ());
            } else if (animatable.shouldResetIdleTorsoPose()) {
                // Explicit reset prevents unkeyframed channel carryover from previous cleave
                torsoBone.setRotX(0.0F);
                torsoBone.setRotY(0.0F);
                torsoBone.setRotZ(0.0F);
            }
        }

        ChainfistModelAnimator.applyHeadStabilization(
                processor,
                bodyPose,
                animatable.isLeftMeleeSwingingClient() || animatable.isRightMeleeSwingingClient()
        );
        return torsoBone;
    }

    public static void applyDualArms(
            AnimationProcessor<?> processor,
            AbstractModularMechEntity animatable,
            ChainfistModelAnimator.BodyPose bodyPose,
            float walkSwing,
            float effectiveBodyYawDeg,
            float bodyYawDeltaDeg,
            float torsoRotX,
            float torsoRotY,
            float torsoRotZ,
            boolean suppressAnim,
            float partialTick
    ) {
        if (!animatable.isLeftMeleeSwingingClient()) {
            applyProceduralArmPose(
                    processor, "left_arm", true,
                    animatable.getLeftArmWeapon(), animatable.getLeftArmRuntime(),
                    animatable, bodyPose, -walkSwing, effectiveBodyYawDeg, suppressAnim, partialTick
            );
        }
        if (!animatable.isRightMeleeSwingingClient()) {
            applyProceduralArmPose(
                    processor, "right_arm", false,
                    animatable.getRightArmWeapon(), animatable.getRightArmRuntime(),
                    animatable, bodyPose, walkSwing, effectiveBodyYawDeg, suppressAnim, partialTick
            );
        }

        applyArmModule(
                processor, animatable, "right",
                animatable.getRightArmWeapon(), animatable.getRightArmRuntime(),
                animatable.isRightMeleeSwingingClient(),
                bodyYawDeltaDeg, torsoRotX, torsoRotY, torsoRotZ, suppressAnim, partialTick
        );
        applyArmModule(
                processor, animatable, "left",
                animatable.getLeftArmWeapon(), animatable.getLeftArmRuntime(),
                animatable.isLeftMeleeSwingingClient(),
                bodyYawDeltaDeg, torsoRotX, torsoRotY, torsoRotZ, suppressAnim, partialTick
        );
    }

    public static void applyProceduralArmPose(
            AnimationProcessor<?> processor,
            String armBoneName,
            boolean isLeft,
            MechWeaponKind weapon,
            MechArmRuntime runtime,
            AbstractModularMechEntity animatable,
            ChainfistModelAnimator.BodyPose bodyPose,
            float walkSwing,
            float effectiveBodyYawDeg,
            boolean suppressAnim,
            float partialTick
    ) {
        GeoBone armBone = processor.getBone(armBoneName);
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
                    animatable,
                    runtime.getChainChannel(),
                    effectiveBodyYawDeg,
                    idleRotX,
                    0.0F,
                    0.0F,
                    suppressAnim,
                    partialTick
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

    public static void applyArmModule(
            AnimationProcessor<?> processor,
            AbstractModularMechEntity animatable,
            String side,
            MechWeaponKind weapon,
            MechArmRuntime runtime,
            boolean swingingMelee,
            float bodyYawDeltaDeg,
            float torsoRotX,
            float torsoRotY,
            float torsoRotZ,
            boolean suppressAnim,
            float partialTick
    ) {
        boolean isRanged = weapon.isRangedArmWeapon();
        setBoneHidden(processor, side + "_fist", weapon != MechWeaponKind.NONE);
        setBoneHidden(processor, side + "_weapon_gimbal", !isRanged);
        setBoneHidden(processor, side + "_gatling", weapon != MechWeaponKind.ARM_GATLING);
        setBoneHidden(processor, side + "_ammo_feed", weapon != MechWeaponKind.ARM_GATLING);
        setBoneHidden(processor, side + "_shotgun", weapon != MechWeaponKind.ARM_SHOTGUN);
        setBoneHidden(processor, side + "_burst_rifle", weapon != MechWeaponKind.ARM_BURST_RIFLE);
        setBoneHidden(processor, side + "_chainfist", weapon != MechWeaponKind.ARM_CHAINFIST);
        setBoneHidden(processor, side + "_seismic_hammer", weapon != MechWeaponKind.ARM_SEISMIC_HAMMER);
        setBoneHidden(processor, side + "_pile_bunker", weapon != MechWeaponKind.ARM_PILE_BUNKER);

        ChainfistModelAnimator.applyChainfistWeaponBones(
                processor,
                side,
                animatable,
                runtime.getChainChannel(),
                runtime.getInterpolatedBarrelSpin(partialTick),
                suppressAnim,
                partialTick
        );

        float spikeThrustPx = (weapon == MechWeaponKind.ARM_PILE_BUNKER)
                ? -runtime.getInterpolatedRecoil(partialTick) * 9.5F
                : 0.0F;
        setBonePosZ(processor, side + "_pile_bunker_spike", spikeThrustPx);

        GeoBone gimbal = processor.getBone(side + "_weapon_gimbal");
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

        // Axial recoil applied ONLY to child weapon bone AFTER gimbal rotation
        float kickStrength = switch (weapon) {
            case ARM_GATLING -> 0.55F;
            case ARM_SHOTGUN -> 1.85F;
            case ARM_BURST_RIFLE -> 1.15F;
            default -> 0.0F;
        };
        float recoilPx = runtime.getInterpolatedRecoil(partialTick) * kickStrength;
        setBonePosZ(processor, side + "_gatling", weapon == MechWeaponKind.ARM_GATLING ? recoilPx : 0.0F);
        setBonePosZ(processor, side + "_shotgun", weapon == MechWeaponKind.ARM_SHOTGUN ? recoilPx : 0.0F);
        setBonePosZ(processor, side + "_burst_rifle", weapon == MechWeaponKind.ARM_BURST_RIFLE ? recoilPx : 0.0F);

        if (weapon == MechWeaponKind.ARM_GATLING) {
            GeoBone barrels = processor.getBone(side + "_gatling_barrels");
            if (barrels != null) {
                barrels.setRotZ(runtime.getInterpolatedBarrelSpin(partialTick));
            }
        }
    }

    public static void applyShoulderHardpoint(
            AnimationProcessor<?> processor,
            AbstractModularMechEntity animatable,
            String bareCapBone,
            String mountPrefix,
            MechWeaponKind kind,
            MechShoulderRuntime sh,
            float bodyYawDeltaDeg,
            float torsoRotX,
            float torsoRotY,
            float torsoRotZ,
            float partialTick
    ) {
        setBoneHidden(processor, bareCapBone, kind != MechWeaponKind.NONE);
        setBoneHidden(processor, mountPrefix + "missile_mount", kind != MechWeaponKind.SHOULDER_MISSILE_POD);
        setBoneHidden(processor, mountPrefix + "howitzer_mount", kind != MechWeaponKind.SHOULDER_HOWITZER);
        setBoneHidden(processor, mountPrefix + "am_mount", kind != MechWeaponKind.SHOULDER_ANTI_MATERIEL);
        setBoneHidden(processor, mountPrefix + "shield_gen_mount", kind != MechWeaponKind.SHOULDER_SHIELD_GENERATOR);

        GeoBone shieldCore = processor.getBone(mountPrefix + "shield_gen_core");
        if (shieldCore != null) {
            shieldCore.setRotY(kind == MechWeaponKind.SHOULDER_SHIELD_GENERATOR
                    ? animatable.getInterpolatedShieldCoreSpin(partialTick)
                    : 0.0F);
        }

        if (kind == MechWeaponKind.SHOULDER_MISSILE_POD) {
            float lidOpen = sh.getInterpolatedLidOpen(partialTick);
            float podElev = sh.getInterpolatedPodElev(partialTick);
            setBoneRotX(processor, mountPrefix + "missile_pod", podElev);
            setBoneRotX(processor, mountPrefix + "missile_lid_top", lidOpen * 1.85F);
            setBoneRotX(processor, mountPrefix + "missile_lid_bottom", -lidOpen * 1.85F);
        } else {
            setBoneRotX(processor, mountPrefix + "missile_pod", 0.0F);
            setBoneRotX(processor, mountPrefix + "missile_lid_top", 0.0F);
            setBoneRotX(processor, mountPrefix + "missile_lid_bottom", 0.0F);
        }

        if (kind == MechWeaponKind.SHOULDER_HOWITZER) {
            applyTurretAim(
                    processor,
                    mountPrefix + "howitzer_turret",
                    mountPrefix + "howitzer_cradle",
                    mountPrefix + "howitzer_barrel",
                    sh.getInterpolatedRelYaw(partialTick) + bodyYawDeltaDeg,
                    sh.getInterpolatedPitch(partialTick),
                    sh.getInterpolatedRecoil(partialTick) * 2.2F,
                    torsoRotX,
                    torsoRotY,
                    torsoRotZ
            );
        } else {
            resetTurretAim(
                    processor,
                    mountPrefix + "howitzer_turret",
                    mountPrefix + "howitzer_cradle",
                    mountPrefix + "howitzer_barrel"
            );
        }

        if (kind == MechWeaponKind.SHOULDER_ANTI_MATERIEL) {
            applyTurretAim(
                    processor,
                    mountPrefix + "am_turret",
                    mountPrefix + "am_gun",
                    mountPrefix + "am_barrel",
                    sh.getInterpolatedRelYaw(partialTick) + bodyYawDeltaDeg,
                    sh.getInterpolatedPitch(partialTick),
                    sh.getInterpolatedRecoil(partialTick) * 2.4F,
                    torsoRotX,
                    torsoRotY,
                    torsoRotZ
            );
        } else {
            resetTurretAim(
                    processor,
                    mountPrefix + "am_turret",
                    mountPrefix + "am_gun",
                    mountPrefix + "am_barrel"
            );
        }
    }

    public static void applyTurretAim(
            AnimationProcessor<?> processor,
            String turretBoneName,
            String pitchBoneName,
            String recoilBoneName,
            float effectiveRelYawDeg,
            float pitchDeg,
            float recoilPx,
            float torsoRotX,
            float torsoRotY,
            float torsoRotZ
    ) {
        GeoBone turret = processor.getBone(turretBoneName);
        if (turret != null) {
            turret.setRotY(-effectiveRelYawDeg * Mth.DEG_TO_RAD - torsoRotY);
            turret.setRotZ(-torsoRotZ);
        }
        GeoBone elev = processor.getBone(pitchBoneName);
        if (elev != null) {
            elev.setRotX(-pitchDeg * Mth.DEG_TO_RAD - torsoRotX);
        }
        setBonePosZ(processor, recoilBoneName, recoilPx);
    }

    public static void resetTurretAim(
            AnimationProcessor<?> processor,
            String turretBoneName,
            String pitchBoneName,
            String recoilBoneName
    ) {
        GeoBone turret = processor.getBone(turretBoneName);
        if (turret != null) {
            turret.setRotY(0.0F);
            turret.setRotZ(0.0F);
        }
        GeoBone elev = processor.getBone(pitchBoneName);
        if (elev != null) {
            elev.setRotX(0.0F);
        }
        setBonePosZ(processor, recoilBoneName, 0.0F);
    }

    public static void setBonePosZ(AnimationProcessor<?> processor, String name, float val) {
        GeoBone b = processor.getBone(name);
        if (b != null) {
            b.setPosZ(val);
        }
    }

    public static void setBoneRotX(AnimationProcessor<?> processor, String name, float val) {
        GeoBone b = processor.getBone(name);
        if (b != null) {
            b.setRotX(val);
        }
    }

    public static void setBoneHidden(AnimationProcessor<?> processor, String name, boolean hidden) {
        GeoBone b = processor.getBone(name);
        if (b != null) {
            b.setHidden(hidden);
        }
    }
}
