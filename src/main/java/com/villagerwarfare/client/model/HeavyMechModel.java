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

        if (!animatable.isLeftMeleeSwingingClient()) {
            GeoBone leftArm = this.getAnimationProcessor().getBone("left_arm");
            if (leftArm != null) {
                leftArm.setRotY(0.0F);
                leftArm.setRotZ(0.0F);
                leftArm.setRotX(!animatable.getLeftArmWeapon().isRangedArmWeapon() ? -swing * 0.45F : 0.0F);
            }
        }
        if (!animatable.isRightMeleeSwingingClient()) {
            GeoBone rightArm = this.getAnimationProcessor().getBone("right_arm");
            if (rightArm != null) {
                rightArm.setRotY(0.0F);
                rightArm.setRotZ(0.0F);
                rightArm.setRotX(!animatable.getRightArmWeapon().isRangedArmWeapon() ? swing * 0.45F : 0.0F);
            }
        }

        // 2. Synced body-yaw discrepancy & torso animation compensation for 1:1 world barrel alignment
        float renderedBodyYaw = Mth.rotLerp(partialTick, animatable.yBodyRotO, animatable.yBodyRot);
        float bodyYawDeltaDeg = (!animatable.isInGuiPreview() && !animatable.isUnderModification())
                ? Mth.clamp(Mth.wrapDegrees(animatable.getInterpolatedSyncedBodyYaw(partialTick) - renderedBodyYaw), -85.0F, 85.0F)
                : 0.0F;

        GeoBone torsoBone = this.getAnimationProcessor().getBone("torso");
        float torsoRotX = torsoBone != null ? torsoBone.getRotX() : 0.0F;
        float torsoRotY = torsoBone != null ? torsoBone.getRotY() : 0.0F;
        float torsoRotZ = torsoBone != null ? torsoBone.getRotZ() : 0.0F;

        // 3. Modular Left & Right Arms (fist vs Gatling / Heavy Shotgun / Burst Rifle + ammo feed)
        this.applyArmModule(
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

        // 4. Modular Left Shoulder Hardpoint (bare cap vs 6-tube missile pod / howitzer / anti-materiel)
        MechWeaponKind shoulderKind = animatable.getShoulderWeapon();
        this.setBoneHidden("shoulder_bare_cap", shoulderKind != MechWeaponKind.NONE);
        this.setBoneHidden("missile_mount", shoulderKind != MechWeaponKind.SHOULDER_MISSILE_POD);
        this.setBoneHidden("howitzer_mount", shoulderKind != MechWeaponKind.SHOULDER_HOWITZER);
        this.setBoneHidden("am_mount", shoulderKind != MechWeaponKind.SHOULDER_ANTI_MATERIEL);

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

    private void applyArmModule(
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
        boolean isBare = weapon == MechWeaponKind.NONE || !weapon.isRangedArmWeapon();
        this.setBoneHidden(side + "_fist", !isBare);
        this.setBoneHidden(side + "_weapon_gimbal", isBare);
        this.setBoneHidden(side + "_gatling", weapon != MechWeaponKind.ARM_GATLING);
        this.setBoneHidden(side + "_ammo_feed", weapon != MechWeaponKind.ARM_GATLING);
        this.setBoneHidden(side + "_shotgun", weapon != MechWeaponKind.ARM_SHOTGUN);
        this.setBoneHidden(side + "_burst_rifle", weapon != MechWeaponKind.ARM_BURST_RIFLE);

        GeoBone gimbal = this.getAnimationProcessor().getBone(side + "_weapon_gimbal");
        if (isBare || swingingMelee) {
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

    private void setBonePosZ(String boneName, float posZ) {
        GeoBone bone = this.getAnimationProcessor().getBone(boneName);
        if (bone != null) {
            bone.setPosZ(posZ);
        }
    }

    private void setBoneHidden(String boneName, boolean hidden) {
        GeoBone bone = this.getAnimationProcessor().getBone(boneName);
        if (bone != null) {
            bone.setHidden(hidden);
        }
    }
}
