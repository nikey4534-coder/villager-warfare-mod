package com.villagerwarfare.client.model;

import com.villagerwarfare.VillagerWarfareMod;
import com.villagerwarfare.entity.mech.HeavyMechEntity;
import com.villagerwarfare.item.mech.MechWeaponKind;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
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
        boolean suppressChainAnim = animatable.isInGuiPreview() || animatable.isUnderModification();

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

        // 1b. Heavy tonnage pelvis drop & torso coil/press for single-arm 45-degree 150-degree chainfist cleave
        float rightChainW = (!suppressChainAnim && animatable.getRightArmWeapon() == MechWeaponKind.ARM_CHAINFIST)
                ? animatable.getRightArmRuntime().getInterpolatedChainPoseWeight(partialTick)
                : 0.0F;
        float rightChainU = (!suppressChainAnim && animatable.getRightArmWeapon() == MechWeaponKind.ARM_CHAINFIST)
                ? animatable.getRightArmRuntime().getInterpolatedChainArcU(partialTick)
                : 0.0F;
        float leftChainW = (!suppressChainAnim && animatable.getLeftArmWeapon() == MechWeaponKind.ARM_CHAINFIST)
                ? animatable.getLeftArmRuntime().getInterpolatedChainPoseWeight(partialTick)
                : 0.0F;
        float leftChainU = (!suppressChainAnim && animatable.getLeftArmWeapon() == MechWeaponKind.ARM_CHAINFIST)
                ? animatable.getLeftArmRuntime().getInterpolatedChainArcU(partialTick)
                : 0.0F;

        float chainTorsoX = 0.0F;
        float chainTorsoY = 0.0F;
        float chainTorsoZ = 0.0F;
        float chainPelvisDrop = 0.0F;
        if (rightChainW > 0.001F) {
            chainTorsoX += (8.0F - 16.0F * rightChainU) * Mth.DEG_TO_RAD * rightChainW;
            chainTorsoY += (-22.0F + 48.0F * rightChainU) * Mth.DEG_TO_RAD * rightChainW;
            chainTorsoZ += (-4.0F + 8.0F * rightChainU) * Mth.DEG_TO_RAD * rightChainW;
            chainPelvisDrop += (-0.2F - 1.6F * rightChainU) * rightChainW;
        }
        if (leftChainW > 0.001F) {
            chainTorsoX += (8.0F - 16.0F * leftChainU) * Mth.DEG_TO_RAD * leftChainW;
            chainTorsoY -= (-22.0F + 48.0F * leftChainU) * Mth.DEG_TO_RAD * leftChainW;
            chainTorsoZ -= (-4.0F + 8.0F * leftChainU) * Mth.DEG_TO_RAD * leftChainW;
            chainPelvisDrop += (-0.2F - 1.6F * leftChainU) * leftChainW;
        }
        float anyChainWeight = Math.max(rightChainW, leftChainW);
        float clampedPelvisDrop = Mth.clamp(chainPelvisDrop, -2.0F, 0.0F);
        float clampedTorsoX = Mth.clamp(chainTorsoX, -20.0F * Mth.DEG_TO_RAD, 14.0F * Mth.DEG_TO_RAD);
        float clampedTorsoY = Mth.clamp(chainTorsoY, -38.0F * Mth.DEG_TO_RAD, 38.0F * Mth.DEG_TO_RAD);
        float clampedTorsoZ = Mth.clamp(chainTorsoZ, -12.0F * Mth.DEG_TO_RAD, 12.0F * Mth.DEG_TO_RAD);

        GeoBone pelvis = this.getAnimationProcessor().getBone("pelvis");
        if (pelvis != null) {
            pelvis.setPosY(Math.abs(Mth.cos(stridePhase)) * 1.15F * strideAmp + clampedPelvisDrop);
            pelvis.setRotZ(Mth.sin(stridePhase) * 0.05F * strideAmp);
        }

        GeoBone torsoBone = this.getAnimationProcessor().getBone("torso");
        if (torsoBone != null && !animatable.isLeftMeleeSwingingClient() && !animatable.isRightMeleeSwingingClient()) {
            if (anyChainWeight > 0.001F) {
                torsoBone.setRotX(clampedTorsoX);
                torsoBone.setRotY(clampedTorsoY);
                torsoBone.setRotZ(clampedTorsoZ);
            } else if (!animatable.isGatlingActive() && !animatable.isMissileLaunchingPhase()) {
                // Explicit reset prevents unkeyframed channel carryover from previous cleave
                torsoBone.setRotX(0.0F);
                torsoBone.setRotY(0.0F);
                torsoBone.setRotZ(0.0F);
            }
        }

        // 2. Synced body-yaw discrepancy & torso animation compensation for 1:1 world barrel alignment
        float renderedBodyYaw = Mth.rotLerp(partialTick, animatable.yBodyRotO, animatable.yBodyRot);
        float bodyYawDeltaDeg = (!suppressChainAnim)
                ? Mth.clamp(Mth.wrapDegrees(animatable.getInterpolatedSyncedBodyYaw(partialTick) - renderedBodyYaw), -85.0F, 85.0F)
                : 0.0F;
        float effectiveBodyYawDeg = renderedBodyYaw + bodyYawDeltaDeg;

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
                    swing,
                    -swing,
                    effectiveBodyYawDeg,
                    suppressChainAnim,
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
                    swing,
                    effectiveBodyYawDeg,
                    suppressChainAnim,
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
                suppressChainAnim,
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
                suppressChainAnim,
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
                    torsoRotY,
                    torsoRotZ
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
                    torsoRotY,
                    torsoRotZ
            );
        }
    }

    private void applyProceduralArmPose(
            String armBoneName,
            boolean isLeft,
            MechWeaponKind weapon,
            HeavyMechEntity.ArmRuntime runtime,
            HeavyMechEntity animatable,
            float legSwing,
            float walkSwing,
            float effectiveBodyYawDeg,
            boolean suppressChainAnim,
            float partialTick
    ) {
        GeoBone armBone = this.getAnimationProcessor().getBone(armBoneName);
        if (armBone == null) {
            return;
        }
        float idleRotX = weapon.isRangedArmWeapon() ? 0.0F : walkSwing * 0.45F;
        float idleRotY = 0.0F;
        float idleRotZ = 0.0F;

        float rotX = idleRotX;
        float rotY = idleRotY;
        float rotZ = idleRotZ;

        if (weapon == MechWeaponKind.ARM_CHAINFIST && !suppressChainAnim) {
            float weight = runtime.getInterpolatedChainPoseWeight(partialTick);
            if (weight > 0.001F) {
                float u = runtime.getInterpolatedChainArcU(partialTick);
                float sawBlend = runtime.getInterpolatedChainSawBlend(partialTick);
                float mirror = isLeft ? -1.0F : 1.0F;

                float embedPitchAdj = 0.0F;
                float embedYawAdj = 0.0F;
                if (sawBlend > 0.01F) {
                    Entity sawTarget = animatable.level().getEntity(runtime.getSawTargetIdClient(animatable.getEntityData()));
                    if (sawTarget != null && sawTarget.isAlive()) {
                        Vec3 targetCenter = sawTarget.getBoundingBox().getCenter();
                        double dy = targetCenter.y - (animatable.getY() + 1.65D);
                        double dx = targetCenter.x - animatable.getX();
                        double dz = targetCenter.z - animatable.getZ();
                        float targetWorldYaw = (float) (Mth.atan2(dz, dx) * Mth.RAD_TO_DEG) - 90.0F;
                        float relYawDeg = Mth.wrapDegrees(targetWorldYaw - effectiveBodyYawDeg);
                        embedPitchAdj = Mth.clamp((float) dy * 0.18F, -0.28F, 0.24F) * sawBlend;
                        embedYawAdj = Mth.clamp(-relYawDeg * Mth.DEG_TO_RAD * 0.55F, -0.35F, 0.35F) * sawBlend;
                    }
                }

                // Single-arm 30-deg downward wide horizontal 155-deg cleave (over right shoulder u=0 -> center u~0.56 -> lower-left u=1)
                float armRotX = (60.0F - 88.0F * u) * Mth.DEG_TO_RAD + embedPitchAdj;
                float armRotY = mirror * (-2.0F + 16.0F * u) * Mth.DEG_TO_RAD + embedYawAdj;
                float armRotZ = mirror * (-54.0F) * Mth.DEG_TO_RAD;

                if (sawBlend > 0.01F) {
                    float ramp = Mth.clamp(runtime.getChainRampClient(animatable.getEntityData()), 1.0F, 3.0F);
                    float time = animatable.tickCount + partialTick;
                    float amp = (0.022F + (ramp - 1.0F) * 0.014F) * sawBlend;
                    armRotX += Mth.sin(time * 3.4F) * amp;
                    armRotY += Mth.cos(time * 4.1F) * (amp * 0.65F);
                    armRotZ += Mth.sin(time * 5.2F) * (amp * 0.55F);
                }

                rotX = Mth.lerp(weight, idleRotX, armRotX);
                rotY = Mth.lerp(weight, idleRotY, armRotY);
                rotZ = Mth.lerp(weight, idleRotZ, armRotZ);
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
            boolean suppressChainAnim,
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
        float wristRotX = 0.0F;
        float bladeJitterX = 0.0F;
        float bladeJitterY = 0.0F;
        float bladeJitterZ = 0.0F;
        float bladeRotX = 0.0F;
        float bladeRotZ = 0.0F;
        if (isChainfist) {
            float spin = runtime.getInterpolatedBarrelSpin(partialTick);
            float phase = ((spin / Mth.TWO_PI) % 1.0F + 1.0F) % 1.0F;
            this.setBonePosZ(side + "_chain_teeth_top", -phase * 3.6F);
            this.setBonePosZ(side + "_chain_teeth_bot", phase * 3.6F);
            this.setBoneRotX(side + "_chainfist_sprocket_front", spin);
            this.setBoneRotX(side + "_chainfist_sprocket_rear", spin);

            if (!suppressChainAnim) {
                float weight = runtime.getInterpolatedChainPoseWeight(partialTick);
                float u = runtime.getInterpolatedChainArcU(partialTick);
                wristRotX = Mth.lerp(weight, 0.0F, (8.0F - 16.0F * u) * Mth.DEG_TO_RAD);

                float sawBlend = runtime.getInterpolatedChainSawBlend(partialTick);
                if (sawBlend > 0.02F) {
                    float ramp = Mth.clamp(runtime.getChainRampClient(animatable.getEntityData()), 1.0F, 3.0F);
                    float time = animatable.tickCount + partialTick;
                    float scale = (0.32F + (ramp - 1.0F) * 0.18F) * sawBlend;
                    bladeJitterX = Mth.sin(time * 4.7F) * (scale * 0.35F);
                    bladeJitterY = Mth.cos(time * 3.9F) * (scale * 0.45F);
                    bladeJitterZ = Mth.sin(time * 3.1F) * scale;
                    bladeRotX = Mth.cos(time * 5.3F) * (0.028F * sawBlend);
                    bladeRotZ = Mth.sin(time * 6.1F) * (0.032F * sawBlend);
                }
            }
        } else {
            this.setBonePosZ(side + "_chain_teeth_top", 0.0F);
            this.setBonePosZ(side + "_chain_teeth_bot", 0.0F);
            this.setBoneRotX(side + "_chainfist_sprocket_front", 0.0F);
            this.setBoneRotX(side + "_chainfist_sprocket_rear", 0.0F);
        }

        GeoBone wristBone = this.getAnimationProcessor().getBone(side + "_chainfist");
        if (wristBone != null) {
            wristBone.setRotX(wristRotX);
            wristBone.setRotY(0.0F);
            wristBone.setRotZ(0.0F);
        }

        GeoBone bladeBone = this.getAnimationProcessor().getBone(side + "_chainfist_blade");
        if (bladeBone != null) {
            bladeBone.setPosX(bladeJitterX);
            bladeBone.setPosY(bladeJitterY);
            bladeBone.setPosZ(bladeJitterZ);
            bladeBone.setRotX(bladeRotX);
            bladeBone.setRotY(0.0F);
            bladeBone.setRotZ(bladeRotZ);
        }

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
            float torsoRotY,
            float torsoRotZ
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
