package com.villagerwarfare.client.model;

import com.villagerwarfare.VillagerWarfareMod;
import com.villagerwarfare.entity.turret.QuadMgTurretEntity;
import net.minecraft.util.Mth;
import software.bernie.geckolib.animation.AnimationState;
import software.bernie.geckolib.cache.object.GeoBone;
import software.bernie.geckolib.model.DefaultedEntityGeoModel;

public class QuadMgTurretModel extends DefaultedEntityGeoModel<QuadMgTurretEntity> {
    private static final String[] BARREL_BONES = {"barrel_tl", "barrel_tr", "barrel_bl", "barrel_br"};

    public QuadMgTurretModel() {
        super(VillagerWarfareMod.id("quad_mg_turret"));
    }

    @Override
    public void setCustomAnimations(QuadMgTurretEntity animatable, long instanceId, AnimationState<QuadMgTurretEntity> animationState) {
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

        for (int i = 0; i < BARREL_BONES.length; i++) {
            GeoBone barrelBone = this.getAnimationProcessor().getBone(BARREL_BONES[i]);
            if (barrelBone != null) {
                float recoil = animatable.getBarrelRecoil(i);
                barrelBone.setPosZ(recoil * 3.0F);
            }
        }
    }
}
