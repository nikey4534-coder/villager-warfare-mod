package com.villagerwarfare.client.model;

import com.villagerwarfare.VillagerWarfareMod;
import com.villagerwarfare.entity.mech.HeavyMechEntity;
import net.minecraft.util.Mth;
import software.bernie.geckolib.animation.AnimationProcessor;
import software.bernie.geckolib.animation.AnimationState;
import software.bernie.geckolib.cache.object.GeoBone;
import software.bernie.geckolib.model.DefaultedEntityGeoModel;

/**
 * Dynamic GeckoLib model for {@link HeavyMechEntity}: delegates shared leg stride,
 * dual-arm procedural poses, gimbal aiming/recoil, and shoulder hardpoint synchronization
 * to {@link MechModelBoneHelper}.
 */
public class HeavyMechModel extends DefaultedEntityGeoModel<HeavyMechEntity> {
    public HeavyMechModel() {
        super(VillagerWarfareMod.id("heavy_mech"), true);
    }

    @Override
    public void setCustomAnimations(
            HeavyMechEntity animatable,
            long instanceId,
            AnimationState<HeavyMechEntity> animationState
    ) {
        super.setCustomAnimations(animatable, instanceId, animationState);
        float partialTick = animationState.getPartialTick();
        boolean suppressAnim = animatable.isInGuiPreview() || animatable.isUnderModification();
        AnimationProcessor<?> processor = this.getAnimationProcessor();

        float stridePhase = animatable.getInterpolatedStridePhase(partialTick);
        float strideAmp = animatable.getInterpolatedStrideAmplitude(partialTick);
        float walkSwing = Mth.sin(stridePhase) * 0.54F * strideAmp;

        ChainfistModelAnimator.BodyPose bodyPose = ChainfistModelAnimator.computeBodyPose(
                animatable, suppressAnim, partialTick
        );

        GeoBone torsoBone = MechModelBoneHelper.applyLegsPelvisTorsoAndHead(
                processor,
                animatable,
                bodyPose,
                stridePhase,
                strideAmp,
                0.54F,
                1.15F,
                0.05F,
                0.0F
        );

        float renderedBodyYaw = Mth.rotLerp(partialTick, animatable.yBodyRotO, animatable.yBodyRot);
        float bodyYawDeltaDeg = MechModelBoneHelper.computeBodyYawDeltaDeg(
                animatable, renderedBodyYaw, suppressAnim, partialTick
        );
        float effectiveBodyYawDeg = renderedBodyYaw + bodyYawDeltaDeg;

        float torsoRotX = torsoBone != null ? torsoBone.getRotX() : 0.0F;
        float torsoRotY = torsoBone != null ? torsoBone.getRotY() : 0.0F;
        float torsoRotZ = torsoBone != null ? torsoBone.getRotZ() : 0.0F;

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

        MechModelBoneHelper.applyShoulderHardpoint(
                processor,
                animatable,
                "shoulder_bare_cap",
                "",
                animatable.getShoulderWeapon(),
                animatable.getLeftShoulderRuntime(),
                bodyYawDeltaDeg,
                torsoRotX,
                torsoRotY,
                torsoRotZ,
                partialTick
        );
    }
}
