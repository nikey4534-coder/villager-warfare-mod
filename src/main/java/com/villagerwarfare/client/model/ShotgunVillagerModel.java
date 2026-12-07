package com.villagerwarfare.client.model;

import com.villagerwarfare.VillagerWarfareMod;
import com.villagerwarfare.entity.infantry.ShotgunVillagerEntity;
import net.minecraft.util.Mth;
import software.bernie.geckolib.animation.AnimationState;
import software.bernie.geckolib.cache.object.GeoBone;
import software.bernie.geckolib.constant.DataTickets;
import software.bernie.geckolib.model.DefaultedEntityGeoModel;
import software.bernie.geckolib.model.data.EntityModelData;

public class ShotgunVillagerModel extends DefaultedEntityGeoModel<ShotgunVillagerEntity> {
    public ShotgunVillagerModel() {
        super(VillagerWarfareMod.id("shotgun_villager"), true);
    }

    @Override
    public void setCustomAnimations(ShotgunVillagerEntity animatable, long instanceId, AnimationState<ShotgunVillagerEntity> animationState) {
        super.setCustomAnimations(animatable, instanceId, animationState);
        if (!animatable.isAiming()) {
            return;
        }
        EntityModelData modelData = animationState.getData(DataTickets.ENTITY_MODEL_DATA);
        if (modelData == null) {
            return;
        }
        GeoBone rightArm = this.getAnimationProcessor().getBone("right_arm");
        if (rightArm != null) {
            float pitchRad = Mth.clamp(modelData.headPitch(), -35.0F, 35.0F) * Mth.DEG_TO_RAD;
            rightArm.setRotX(rightArm.getRotX() + pitchRad * 0.65F);
        }
    }
}
