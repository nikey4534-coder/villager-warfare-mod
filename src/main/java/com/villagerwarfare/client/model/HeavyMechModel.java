package com.villagerwarfare.client.model;

import com.villagerwarfare.VillagerWarfareMod;
import com.villagerwarfare.entity.mech.HeavyMechEntity;
import com.villagerwarfare.item.mech.MechWeaponKind;
import net.minecraft.util.Mth;
import software.bernie.geckolib.animation.AnimationState;
import software.bernie.geckolib.cache.object.GeoBone;
import software.bernie.geckolib.model.DefaultedEntityGeoModel;

/**
 * Dynamic GeckoLib model for {@link HeavyMechEntity}: toggles modular 3D arm/shoulder bones
 * in real time, explicitly resets unkeyframed arm bones every frame to prevent drift,
 * compensates for body-yaw lag and torso recoil/brace rotations so weapon barrels align 1:1
 * with bullet/shell trajectories, and drives axial recoil + barrel spin + leg stride.
 */
public class HeavyMechModel extends DefaultedEntityGeoModel<HeavyMechEntity> {
    public HeavyMechModel() {
        super(VillagerWarfareMod.id("heavy_mech"), true);
    }

    @Override
    public void setCustomAnimations(HeavyMechEntity animatable, long instanceId, AnimationState<HeavyMechEntity> animationState) {
        super.setCustomAnimations(animatable, instanceId, animationState);
        float partialTick = animationState.getPartialTick();

        // 1. Heavy mech leg stride & explicit unkeyframed arm reset (never accumulate getRotX() + delta!)
        float stridePhase = animatable.getInterpolatedStridePhase(partialTick);
        float strideAmp = animatable.getInterpolatedStrideAmplitude(partialTick);
        float swing = Mth.sin(stridePhase) * 0.54F * strideAmp;

        GeoBone leftLeg = this.getAnimationProcessor().getBone("left_leg");
        if (leftLeg != null) {
            leftLeg.setRotX(swing);
        }
        GeoBone rightLeg = this.getAnimationProcessor().getBone("right_leg");
        if (rightLeg != null) {
            rightLeg.setRotX(-swing);
        }
        GeoBone pelvis = this.getAnimationProcessor().getBone("pelvis");
        if (pelvis != null) {
            pelvis.setPosY(Math.abs(Mth.cos(stridePhase)) * 1.15F * strideAmp);
            pelvis.setRotZ(Mth.sin(stridePhase) * 0.05F * strideAmp);
        }

        // 1b. Apply chainfist horizontal-sweep torso twist ONLY during cleave (immediately release torso when sawing!)
        GeoBone torsoBone = this.getAnimationProcessor().getBone("torso");
        if (torsoBone != null && !animatable.isLeftMeleeSwingingClient() && !animatable.isRightMeleeSwingingClient()) {
            float chainSweepTorsoYaw = this.computeChainSweepTorsoYaw(animatable, partialTick);
            torsoBone.setRotY(chainSweepTorsoYaw);
        }

        // 2. Synced body-yaw discrepancy & torso animation compensation for 1:1 world barrel alignment
        float renderedBodyYaw = Mth.rotLerp(partialTick, animatable.yBodyRotO, animatable.yBodyRot);
        float bodyYawDeltaDeg = (!animatable.isInGuiPreview() && !animatable.isUnderModification())
                ? Mth.clamp(Mth.wrapDegrees(animatable.getInterpolatedSyncedBodyYaw(partialTick) - renderedBodyYaw), -85.0F, 85.0F)
                : 0.0F;

        float torsoRotX = torsoBone != null ? torsoBone.getRotX() : 0.0F;
        float torsoRotY = torsoBone != null ? torsoBone.getRotY() : 0.0F;
        float torsoRotZ = torsoBone != null ? torsoBone.getRotZ() : 0.0F;

        if (!animatable.isLeftMeleeSwingingClient()) {
            this.applyProceduralArmPose(
                    "left_arm",
                    true,
                    animatable.getLeftArmWeapon(),
                    animatable.getLeftArmRuntime(),
                    animatable,
                    -swing,
                    torsoRotX,
                    torsoRotY,
                    partialTick
            );
        }
        if (!animatable.isRightMeleeSwingingClient()) {
            this.applyProceduralArmPose(
                    "right_arm",
                    false,
                    animatable.getRightArmWeapon(),
                    animatable.getRightArmRuntime(),
                    animatable,
                    swing,
                    torsoRotX,
                    torsoRotY,
                    partialTick
            );
        }

        // 3. Modular Left & Right Arms (fist vs Gatling/Shotgun/Burst Rifle vs Chainfist/Seismic Hammer/Pile Bunker)
        this.applyArmModule(
                animatable,
                "right",
                animatable.getRightArmWeapon(),
                animatable.getRightArmRuntime(),
                animatable.isRightMeleeSwingingClient(),
                bodyYawDeltaDeg,
                torsoRotX,
                torsoRotY,
                torsoRotZ,
                partialTick
        );
        this.applyArmModule(
                animatable,
                "left",
                animatable.getLeftArmWeapon(),
                animatable.getLeftArmRuntime(),
                animatable.isLeftMeleeSwingingClient(),
                bodyYawDeltaDeg,
                torsoRotX,
                torsoRotY,
                torsoRotZ,
                partialTick
        );

        // 4. Modular Left Shoulder Hardpoint (bare cap vs missile pod / howitzer / anti-materiel / shield generator)
        MechWeaponKind shoulderKind = animatable.getShoulderWeapon();
        this.setBoneHidden("shoulder_bare_cap", shoulderKind != MechWeaponKind.NONE);
        this.setBoneHidden("missile_mount", shoulderKind != MechWeaponKind.SHOULDER_MISSILE_POD);
        this.setBoneHidden("howitzer_mount", shoulderKind != MechWeaponKind.SHOULDER_HOWITZER);
        this.setBoneHidden("am_mount", shoulderKind != MechWeaponKind.SHOULDER_ANTI_MATERIEL);
        this.setBoneHidden("shield_gen_mount", shoulderKind != MechWeaponKind.SHOULDER_SHIELD_GENERATOR);

        GeoBone shieldCore = this.getAnimationProcessor().getBone("shield_gen_core");
        if (shieldCore != null) {
            shieldCore.setRotY(shoulderKind == MechWeaponKind.SHOULDER_SHIELD_GENERATOR
                    ? animatable.getInterpolatedShieldCoreSpin(partialTick)
                    : 0.0F);
        }

        if (shoulderKind == MechWeaponKind.SHOULDER_MISSILE_POD) {
            float lidOpen = animatable.getInterpolatedLidOpen(partialTick);
            float podElev = animatable.getInterpolatedPodElevationRad(partialTick);
            GeoBone pod = this.getAnimationProcessor().getBone("missile_pod");
            if (pod != null) {
                pod.setRotX(podElev);
            }
            GeoBone lidTop = this.getAnimationProcessor().getBone("missile_lid_top");
            if (lidTop != null) {
                lidTop.setRotX(lidOpen * 1.85F);
            }
            GeoBone lidBot = this.getAnimationProcessor().getBone("missile_lid_bottom");
            if (lidBot != null) {
                lidBot.setRotX(-lidOpen * 1.85F);
            }
        } else if (shoulderKind == MechWeaponKind.SHOULDER_HOWITZER) {
            this.applyShoulderTurretAim(
                    "howitzer_turret",
                    "howitzer_cradle",
                    "howitzer_barrel",
                    animatable.getInterpolatedShoulderRelYaw(partialTick) + bodyYawDeltaDeg,
                    animatable.getInterpolatedShoulderPitch(partialTick),
                    animatable.getInterpolatedShoulderRecoil(partialTick) * 2.2F,
                    torsoRotX,
                    torsoRotY
            );
        } else if (shoulderKind == MechWeaponKind.SHOULDER_ANTI_MATERIEL) {
            this.applyShoulderTurretAim(
                    "am_turret",
                    "am_gun",
                    "am_barrel",
                    animatable.getInterpolatedShoulderRelYaw(partialTick) + bodyYawDeltaDeg,
                    animatable.getInterpolatedShoulderPitch(partialTick),
                    animatable.getInterpolatedShoulderRecoil(partialTick) * 2.4F,
                    torsoRotX,
                    torsoRotY
            );
        }
    }

    private float computeChainSweepTorsoYaw(HeavyMechEntity animatable, float partialTick) {
        float torsoYaw = 0.0F;
        if (animatable.getLeftArmWeapon() == MechWeaponKind.ARM_CHAINFIST) {
            HeavyMechEntity.ArmRuntime left = animatable.getLeftArmRuntime();
            if (left.isClientSweepActive() && left.getChainStateClient(animatable.getEntityData()) != HeavyMechEntity.CHAIN_STATE_SAWING) {
                torsoYaw += this.evalSweepTorsoFactor(left.getInterpolatedChainSweepProgress(partialTick)) * 0.24F;
            }
        }
        if (animatable.getRightArmWeapon() == MechWeaponKind.ARM_CHAINFIST) {
            HeavyMechEntity.ArmRuntime right = animatable.getRightArmRuntime();
            if (right.isClientSweepActive() && right.getChainStateClient(animatable.getEntityData()) != HeavyMechEntity.CHAIN_STATE_SAWING) {
                torsoYaw -= this.evalSweepTorsoFactor(right.getInterpolatedChainSweepProgress(partialTick)) * 0.24F;
            }
        }
        return torsoYaw;
    }

    private float evalSweepTorsoFactor(float t) {
        if (t <= 0.25F) {
            return Mth.lerp(t / 0.25F, 0.0F, 0.75F);
        }
        if (t <= 0.65F) {
            return Mth.lerp((t - 0.25F) / 0.40F, 0.75F, -1.0F);
        }
        return Mth.lerp((t - 0.65F) / 0.35F, -1.0F, 0.0F);
    }

    private void applyProceduralArmPose(
            String armBoneName,
            boolean isLeft,
            MechWeaponKind weapon,
            HeavyMechEntity.ArmRuntime runtime,
            HeavyMechEntity animatable,
            float walkSwing,
            float torsoRotX,
            float torsoRotY,
            float partialTick
    ) {
        GeoBone armBone = this.getAnimationProcessor().getBone(armBoneName);
        if (armBone == null) {
            return;
        }
        float armGeoSign = isLeft ? 1.0F : -1.0F;
        float rotX = weapon.isRangedArmWeapon() ? 0.0F : walkSwing * 0.45F;
        float rotY = 0.0F;
        float rotZ = 0.0F;

        if (weapon == MechWeaponKind.ARM_CHAINFIST) {
            float sawBlend = runtime.getInterpolatedChainSawBlend(partialTick);
            boolean sweeping = runtime.isClientSweepActive() && sawBlend < 0.95F;
            if (sweeping) {
                float t = runtime.getInterpolatedChainSweepProgress(partialTick);
                float sweepYaw;
                float sweepPitch;
                float sweepRoll;
                if (t <= 0.25F) {
                    float u = t / 0.25F;
                    sweepYaw = armGeoSign * 0.95F * u;
                    sweepPitch = 0.24F * u;
                    sweepRoll = armGeoSign * 0.48F * u;
                } else if (t <= 0.65F) {
                    float u = (t - 0.25F) / 0.40F;
                    sweepYaw = Mth.lerp(u, armGeoSign * 0.95F, -armGeoSign * 0.85F);
                    sweepPitch = Mth.lerp(u, 0.24F, 0.08F);
                    sweepRoll = armGeoSign * 0.52F;
                } else {
                    float u = (t - 0.65F) / 0.35F;
                    sweepYaw = Mth.lerp(u, -armGeoSign * 0.85F, 0.0F);
                    sweepPitch = Mth.lerp(u, 0.08F, walkSwing * 0.45F);
                    sweepRoll = Mth.lerp(u, armGeoSign * 0.52F, 0.0F);
                }
                rotX = sweepPitch;
                rotY = sweepYaw;
                rotZ = sweepRoll;
            }
            if (sawBlend > 0.01F) {
                float ramp = Mth.clamp(runtime.getChainRampClient(animatable.getEntityData()), 1.0F, 3.0F);
                float vibAmp = 0.035F + (ramp - 1.0F) * 0.025F;
                float vib = Mth.sin((animatable.tickCount + partialTick) * 2.2F) * vibAmp;
                float sawRotX = 0.08F + vib - torsoRotX * 0.5F;
                float sawRotY = -armGeoSign * 0.42F - torsoRotY;
                float sawRotZ = armGeoSign * 0.38F + vib * 0.5F;
                rotX = Mth.lerp(sawBlend, rotX, sawRotX);
                rotY = Mth.lerp(sawBlend, rotY, sawRotY);
                rotZ = Mth.lerp(sawBlend, rotZ, sawRotZ);
            }
        } else if (weapon == MechWeaponKind.ARM_PILE_BUNKER) {
            float recoil = runtime.getInterpolatedRecoil(partialTick);
            if (recoil > 0.01F) {
                rotX = 0.12F * recoil;
            }
        }

        armBone.setRotX(rotX);
        armBone.setRotY(rotY);
        armBone.setRotZ(rotZ);
    }

    private void applyArmModule(
            HeavyMechEntity animatable,
            String side,
            MechWeaponKind weapon,
            HeavyMechEntity.ArmRuntime runtime,
            boolean swingingMelee,
            float bodyYawDeltaDeg,
            float torsoRotX,
            float torsoRotY,
            float torsoRotZ,
            float partialTick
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

        boolean isChainfist = weapon == MechWeaponKind.ARM_CHAINFIST;
        float bladeJitterZ = 0.0F;
        float bladeJitterY = 0.0F;
        if (isChainfist) {
            float spin = runtime.getInterpolatedBarrelSpin(partialTick);
            float phase = ((spin / Mth.TWO_PI) % 1.0F + 1.0F) % 1.0F;
            this.setBonePosZ(side + "_chain_teeth_top", -phase * 3.6F);
            this.setBonePosZ(side + "_chain_teeth_bot", phase * 3.6F);
            this.setBoneRotX(side + "_chainfist_sprocket_front", spin);
            this.setBoneRotX(side + "_chainfist_sprocket_rear", spin);

            float sawBlend = runtime.getInterpolatedChainSawBlend(partialTick);
            if (sawBlend > 0.05F) {
                float ramp = Mth.clamp(runtime.getChainRampClient(animatable.getEntityData()), 1.0F, 3.0F);
                float jitterScale = (0.35F + (ramp - 1.0F) * 0.20F) * sawBlend;
                bladeJitterZ = Mth.sin((animatable.tickCount + partialTick) * 2.6F) * jitterScale;
                bladeJitterY = Mth.cos((animatable.tickCount + partialTick) * 3.1F) * (jitterScale * 0.45F);
            }
        } else {
            this.setBonePosZ(side + "_chain_teeth_top", 0.0F);
            this.setBonePosZ(side + "_chain_teeth_bot", 0.0F);
            this.setBoneRotX(side + "_chainfist_sprocket_front", 0.0F);
            this.setBoneRotX(side + "_chainfist_sprocket_rear", 0.0F);
        }
        this.setBonePosZ(side + "_chainfist_blade", bladeJitterZ);
        this.setBonePosY(side + "_chainfist_blade", bladeJitterY);

        float spikeThrustPx = (weapon == MechWeaponKind.ARM_PILE_BUNKER)
                ? -runtime.getInterpolatedRecoil(partialTick) * 9.5F
                : 0.0F;
        this.setBonePosZ(side + "_pile_bunker_spike", spikeThrustPx);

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

        // Apply axial recoil AFTER gimbal rotation so recoil slides straight along the aimed barrel axis
        float kickStrength = switch (weapon) {
            case ARM_GATLING -> 0.55F;
            case ARM_SHOTGUN -> 1.85F;
            case ARM_BURST_RIFLE -> 1.15F;
            default -> 0.0F;
        };
        float recoilPx = runtime.getInterpolatedRecoil(partialTick) * kickStrength;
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

    private void applyShoulderTurretAim(
            String turretBoneName,
            String pitchBoneName,
            String recoilBoneName,
            float effectiveRelYawDeg,
            float pitchDeg,
            float recoilPx,
            float torsoRotX,
            float torsoRotY
    ) {
        GeoBone turret = this.getAnimationProcessor().getBone(turretBoneName);
        if (turret != null) {
            turret.setRotY(-effectiveRelYawDeg * Mth.DEG_TO_RAD - torsoRotY);
        }
        GeoBone elev = this.getAnimationProcessor().getBone(pitchBoneName);
        if (elev != null) {
            elev.setRotX(-pitchDeg * Mth.DEG_TO_RAD - torsoRotX);
        }
        this.setBonePosZ(recoilBoneName, recoilPx);
    }

    private void setBonePosY(String boneName, float posY) {
        GeoBone bone = this.getAnimationProcessor().getBone(boneName);
        if (bone != null) {
            bone.setPosY(posY);
        }
    }

    private void setBonePosZ(String boneName, float posZ) {
        GeoBone bone = this.getAnimationProcessor().getBone(boneName);
        if (bone != null) {
            bone.setPosZ(posZ);
        }
    }

    private void setBoneRotX(String boneName, float rotX) {
        GeoBone bone = this.getAnimationProcessor().getBone(boneName);
        if (bone != null) {
            bone.setRotX(rotX);
        }
    }

    private void setBoneHidden(String boneName, boolean hidden) {
        GeoBone bone = this.getAnimationProcessor().getBone(boneName);
        if (bone != null) {
            bone.setHidden(hidden);
        }
    }
}
