package com.villagerwarfare.client.model;

import com.villagerwarfare.VillagerWarfareMod;
import com.villagerwarfare.entity.turret.CannonTurretEntity;
import net.minecraft.util.Mth;
import software.bernie.geckolib.animation.AnimationState;
import software.bernie.geckolib.cache.object.GeoBone;
import software.bernie.geckolib.model.DefaultedEntityGeoModel;

public class CannonTurretModel extends DefaultedEntityGeoModel<CannonTurretEntity> {
    public CannonTurretModel() {
        super(VillagerWarfareMod.id("cannon_turret"));
    }

    @Override
    public void setCustomAnimations(CannonTurretEntity animatable, long instanceId, AnimationState<CannonTurretEntity> animationState) {
        super.setCustomAnimations(animatable, instanceId, animationState);
        float partialTick = animationState.getPartialTick();

        GeoBone yawBone = this.getAnimationProcessor().getBone("turret_yaw");
        if (yawBone != null) {
            float yawDeg = animatable.getInterpolatedTurretYaw(partialTick);
            yawBone.setRotY(-yawDeg * Mth.DEG_TO_RAD);
        }

        GeoBone pitchBone = this.getAnimationProcessor().getBone("barrel_pitch");
        if (pitchBone != null) {
            float pitchDeg = animatable.getInterpolatedTurretPitch(partialTick);
            pitchBone.setRotX(-pitchDeg * Mth.DEG_TO_RAD);
        }

        GeoBone barrelBone = this.getAnimationProcessor().getBone("cannon_barrel");
        if (barrelBone != null) {
            float recoil = animatable.getInterpolatedRecoil(partialTick);
            barrelBone.setPosZ(recoil * 6.0F);
        }
    }
}
