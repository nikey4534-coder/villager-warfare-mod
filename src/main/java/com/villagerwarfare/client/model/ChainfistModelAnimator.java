package com.villagerwarfare.client.model;

import com.villagerwarfare.combat.ChainfistBehavior;
import com.villagerwarfare.combat.IChainfistWielder;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.phys.Vec3;
import software.bernie.geckolib.animation.AnimationProcessor;
import software.bernie.geckolib.cache.object.GeoBone;

/**
 * 链锯剑（Heavy Chainfist）客户端 3D 骨骼动作通用驱动器。
 * <p>
 * 只要实体实现 {@link IChainfistWielder} 且其 `.geo.json` 遵循统一骨骼命名（{@code pelvis}、{@code torso}、
 * {@code head}、{@code left_arm / right_arm}、{@code <side>_chainfist*}），任意机体模型均可直接复用：
 * 1. 腰部轴承后扭蓄力与向前猛拧传导；
 * 2. 肩甲与臂部承托位抬升过肩，再向前下方 45° 猛烈下压扫出 150° 斜劈；
 * 3. 头部反向补偿保持盯紧目标；
 * 4. 铁拳紧锁剑柄、链锯齿带循环传动、蓄力空转颤振及重甲嵌刃高频剧抖。
 */
public final class ChainfistModelAnimator {
    public record BodyPose(
            float maxWeight,
            int dominantSideSign,
            float dominantArcU,
            float torsoRotX,
            float torsoRotY,
            float torsoRotZ,
            float pelvisDropY,
            float pelvisShiftZ,
            float leftLegRotX,
            float rightLegRotX
    ) {
        public static final BodyPose ZERO = new BodyPose(0.0F, 0, 0.0F, 0.0F, 0.0F, 0.0F, 0.0F, 0.0F, 0.0F, 0.0F);
    }

    public record ArmPose(
            float posX,
            float posY,
            float posZ,
            float rotX,
            float rotY,
            float rotZ
    ) {
    }

    private ChainfistModelAnimator() {
    }

    public static BodyPose computeBodyPose(IChainfistWielder wielder, boolean suppressed, float partialTick) {
        if (suppressed) {
            return BodyPose.ZERO;
        }
        SynchedEntityData data = wielder.asChainfistEntity().getEntityData();
        ChainfistBehavior.ArmChannel dominant = null;
        float dominantScore = -1.0F;
        float dominantWeight = 0.0F;

        for (ChainfistBehavior.ArmChannel channel : wielder.getChainfistChannels()) {
            if (!channel.isEquipped()) {
                continue;
            }
            float w = channel.getInterpolatedPoseWeight(partialTick);
            if (w <= 0.001F) {
                continue;
            }
            float score = (channel.isActivelyExecuting(data) ? 10.0F : 0.0F) + w;
            if (score > dominantScore) {
                dominantScore = score;
                dominant = channel;
                dominantWeight = w;
            }
        }

        if (dominant == null || dominantWeight <= 0.001F) {
            return BodyPose.ZERO;
        }

        float u = dominant.getInterpolatedArcU(partialTick);
        float mirror = dominant.isLeft() ? -1.0F : 1.0F;

        float torsoX = Mth.clamp((14.0F - 36.0F * u) * Mth.DEG_TO_RAD * dominantWeight,
                -26.0F * Mth.DEG_TO_RAD, 18.0F * Mth.DEG_TO_RAD);
        float torsoY = Mth.clamp(mirror * (-36.0F + 84.0F * u) * Mth.DEG_TO_RAD * dominantWeight,
                -52.0F * Mth.DEG_TO_RAD, 52.0F * Mth.DEG_TO_RAD);
        float torsoZ = Mth.clamp(mirror * (-10.0F + 24.0F * u) * Mth.DEG_TO_RAD * dominantWeight,
                -18.0F * Mth.DEG_TO_RAD, 18.0F * Mth.DEG_TO_RAD);
        float pelvisDrop = Mth.clamp((-0.20F - 1.20F * Math.max(0.0F, u)) * dominantWeight, -1.5F, 0.0F);
        float pelvisShiftZ = Mth.clamp((1.0F - 3.0F * u) * dominantWeight, -2.4F, 1.4F);

        float forwardLegDeg = 10.0F + 14.0F * u;
        float trailLegDeg = -8.0F - 14.0F * u;
        float leftLegRotX = (mirror > 0.0F ? forwardLegDeg : trailLegDeg) * Mth.DEG_TO_RAD * dominantWeight;
        float rightLegRotX = (mirror > 0.0F ? trailLegDeg : forwardLegDeg) * Mth.DEG_TO_RAD * dominantWeight;

        return new BodyPose(
                dominantWeight,
                dominant.sideSign(),
                u,
                torsoX,
                torsoY,
                torsoZ,
                pelvisDrop,
                pelvisShiftZ,
                leftLegRotX,
                rightLegRotX
        );
    }

    public static void applyHeadStabilization(AnimationProcessor<?> processor, BodyPose bodyPose, boolean skip) {
        if (skip) {
            return;
        }
        GeoBone headBone = processor.getBone("head");
        if (headBone == null) {
            return;
        }
        if (bodyPose.maxWeight() > 0.001F) {
            headBone.setRotX(-bodyPose.torsoRotX() * 0.20F);
            headBone.setRotY(-bodyPose.torsoRotY() * 0.28F);
            headBone.setRotZ(0.0F);
        } else {
            headBone.setRotX(0.0F);
            headBone.setRotY(0.0F);
            headBone.setRotZ(0.0F);
        }
    }

    public static ArmPose computeArmPose(
            IChainfistWielder wielder,
            ChainfistBehavior.ArmChannel channel,
            float effectiveBodyYawDeg,
            float idleRotX,
            float idleRotY,
            float idleRotZ,
            boolean suppressed,
            float partialTick
    ) {
        if (suppressed || !channel.isEquipped()) {
            return new ArmPose(0.0F, 0.0F, 0.0F, idleRotX, idleRotY, idleRotZ);
        }
        float weight = channel.getInterpolatedPoseWeight(partialTick);
        if (weight <= 0.001F) {
            return new ArmPose(0.0F, 0.0F, 0.0F, idleRotX, idleRotY, idleRotZ);
        }

        Mob mob = wielder.asChainfistEntity();
        SynchedEntityData data = mob.getEntityData();
        float u = channel.getInterpolatedArcU(partialTick);
        float sawBlend = channel.getInterpolatedSawBlend(partialTick);
        float mirror = channel.isLeft() ? -1.0F : 1.0F;

        float embedPitchAdj = 0.0F;
        float embedYawAdj = 0.0F;
        if (sawBlend > 0.01F) {
            Entity sawTarget = mob.level().getEntity(channel.getSawTargetId(data));
            if (sawTarget != null && sawTarget.isAlive()) {
                Vec3 targetCenter = sawTarget.getBoundingBox().getCenter();
                double dy = targetCenter.y - (mob.getY() + 1.65D);
                double dx = targetCenter.x - mob.getX();
                double dz = targetCenter.z - mob.getZ();
                float targetWorldYaw = (float) (Mth.atan2(dz, dx) * Mth.RAD_TO_DEG) - 90.0F;
                float relYawDeg = Mth.wrapDegrees(targetWorldYaw - effectiveBodyYawDeg);
                embedPitchAdj = Mth.clamp((float) dy * 0.18F, -0.28F, 0.24F) * sawBlend;
                embedYawAdj = Mth.clamp(-relYawDeg * Mth.DEG_TO_RAD * 0.55F, -0.35F, 0.35F) * sawBlend;
            }
        }

        float armRotX = (82.0F - 96.0F * u) * Mth.DEG_TO_RAD + embedPitchAdj;
        float armRotY = mirror * (-10.0F + 54.0F * u) * Mth.DEG_TO_RAD + embedYawAdj;
        float armRotZ = mirror * (-16.0F - 30.0F * u) * Mth.DEG_TO_RAD;

        if (sawBlend > 0.01F) {
            float ramp = Mth.clamp(channel.getRamp(data), 1.0F, ChainfistBehavior.SAW_MAX_RAMP);
            float time = mob.tickCount + partialTick;
            float amp = (0.022F + (ramp - 1.0F) * 0.014F) * sawBlend;
            armRotX += Mth.sin(time * 3.4F) * amp;
            armRotY += Mth.cos(time * 4.1F) * (amp * 0.65F);
            armRotZ += Mth.sin(time * 5.2F) * (amp * 0.55F);
        } else if (weight > 0.70F && u < 0.05F) {
            float time = mob.tickCount + partialTick;
            armRotX += Mth.sin(time * 3.8F) * 0.015F;
            armRotZ += Mth.cos(time * 4.5F) * 0.012F;
        }

        return new ArmPose(
                0.0F,
                Mth.lerp(weight, 0.0F, 3.2F - 4.4F * u),
                Mth.lerp(weight, 0.0F, 1.0F - 4.2F * u),
                Mth.lerp(weight, idleRotX, armRotX),
                Mth.lerp(weight, idleRotY, armRotY),
                Mth.lerp(weight, idleRotZ, armRotZ)
        );
    }

    public static ArmPose computeCounterArmPose(
            BodyPose bodyPose,
            boolean isLeft,
            float idleRotX,
            float idleRotY,
            float idleRotZ
    ) {
        int sideSign = isLeft ? -1 : 1;
        if (bodyPose.maxWeight() <= 0.001F || sideSign == bodyPose.dominantSideSign()) {
            return new ArmPose(0.0F, 0.0F, 0.0F, idleRotX, idleRotY, idleRotZ);
        }
        float u = bodyPose.dominantArcU();
        float w = bodyPose.maxWeight();
        float mirror = isLeft ? -1.0F : 1.0F;
        float counterRotX = (24.0F - 62.0F * u) * Mth.DEG_TO_RAD;
        float counterRotY = mirror * (10.0F - 26.0F * u) * Mth.DEG_TO_RAD;
        float counterRotZ = mirror * (-8.0F - 16.0F * u) * Mth.DEG_TO_RAD;
        return new ArmPose(
                0.0F,
                0.0F,
                0.0F,
                Mth.lerp(w, idleRotX, counterRotX),
                Mth.lerp(w, idleRotY, counterRotY),
                Mth.lerp(w, idleRotZ, counterRotZ)
        );
    }

    public static void applyChainfistWeaponBones(
            AnimationProcessor<?> processor,
            String sidePrefix,
            IChainfistWielder wielder,
            ChainfistBehavior.ArmChannel channel,
            float interpolatedSpin,
            boolean suppressed,
            float partialTick
    ) {
        boolean equipped = channel != null && channel.isEquipped();
        float wristRotX = 0.0F;
        float bladeJitterX = 0.0F;
        float bladeJitterY = 0.0F;
        float bladeJitterZ = 0.0F;
        float bladeRotX = 0.0F;
        float bladeRotZ = 0.0F;

        if (equipped) {
            float phase = ((interpolatedSpin / Mth.TWO_PI) % 1.0F + 1.0F) % 1.0F;
            setBonePosZ(processor, sidePrefix + "_chain_teeth_top", -phase * 3.6F);
            setBonePosZ(processor, sidePrefix + "_chain_teeth_bot", phase * 3.6F);
            setBoneRotX(processor, sidePrefix + "_chainfist_sprocket_front", interpolatedSpin);
            setBoneRotX(processor, sidePrefix + "_chainfist_sprocket_rear", interpolatedSpin);

            if (!suppressed) {
                Mob mob = wielder.asChainfistEntity();
                float weight = channel.getInterpolatedPoseWeight(partialTick);
                float u = channel.getInterpolatedArcU(partialTick);
                wristRotX = Mth.lerp(weight, 0.0F, (16.0F - 28.0F * u) * Mth.DEG_TO_RAD);

                float sawBlend = channel.getInterpolatedSawBlend(partialTick);
                if (sawBlend > 0.02F) {
                    float ramp = Mth.clamp(channel.getRamp(mob.getEntityData()), 1.0F, ChainfistBehavior.SAW_MAX_RAMP);
                    float time = mob.tickCount + partialTick;
                    float scale = (0.32F + (ramp - 1.0F) * 0.18F) * sawBlend;
                    bladeJitterX = Mth.sin(time * 4.7F) * (scale * 0.35F);
                    bladeJitterY = Mth.cos(time * 3.9F) * (scale * 0.45F);
                    bladeJitterZ = Mth.sin(time * 3.1F) * scale;
                    bladeRotX = Mth.cos(time * 5.3F) * (0.028F * sawBlend);
                    bladeRotZ = Mth.sin(time * 6.1F) * (0.032F * sawBlend);
                } else if (weight > 0.65F && u < 0.06F) {
                    float time = mob.tickCount + partialTick;
                    bladeJitterY = Mth.cos(time * 4.8F) * 0.08F * weight;
                    bladeJitterZ = Mth.sin(time * 4.2F) * 0.10F * weight;
                    bladeRotZ = Mth.sin(time * 5.6F) * 0.012F * weight;
                }
            }
        } else {
            setBonePosZ(processor, sidePrefix + "_chain_teeth_top", 0.0F);
            setBonePosZ(processor, sidePrefix + "_chain_teeth_bot", 0.0F);
            setBoneRotX(processor, sidePrefix + "_chainfist_sprocket_front", 0.0F);
            setBoneRotX(processor, sidePrefix + "_chainfist_sprocket_rear", 0.0F);
        }

        GeoBone wristBone = processor.getBone(sidePrefix + "_chainfist");
        if (wristBone != null) {
            wristBone.setRotX(wristRotX);
            wristBone.setRotY(0.0F);
            wristBone.setRotZ(0.0F);
        }

        GeoBone bladeBone = processor.getBone(sidePrefix + "_chainfist_blade");
        if (bladeBone != null) {
            bladeBone.setPosX(bladeJitterX);
            bladeBone.setPosY(bladeJitterY);
            bladeBone.setPosZ(bladeJitterZ);
            bladeBone.setRotX(bladeRotX);
            bladeBone.setRotY(0.0F);
            bladeBone.setRotZ(bladeRotZ);
        }
    }

    private static void setBonePosZ(AnimationProcessor<?> processor, String boneName, float posZ) {
        GeoBone bone = processor.getBone(boneName);
        if (bone != null) {
            bone.setPosZ(posZ);
        }
    }

    private static void setBoneRotX(AnimationProcessor<?> processor, String boneName, float rotX) {
        GeoBone bone = processor.getBone(boneName);
        if (bone != null) {
            bone.setRotX(rotX);
        }
    }
}
