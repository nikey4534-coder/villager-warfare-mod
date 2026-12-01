package com.villagerwarfare.client.model;

import net.minecraft.util.Mth;
import software.bernie.geckolib.cache.object.BakedGeoModel;
import software.bernie.geckolib.cache.object.GeoBone;

/**
 * Utility for driving independent turret yaw and barrel pitch bones on GeckoLib 4 models.
 */
public final class TurretBoneHelper {
    public static void applyTurretRotation(
            BakedGeoModel model,
            String turretYawBoneName,
            String barrelPitchBoneName,
            float relativeYawDegrees,
            float pitchDegrees
    ) {
        model.getBone(turretYawBoneName).ifPresent((GeoBone yawBone) ->
                yawBone.setRotY(-relativeYawDegrees * Mth.DEG_TO_RAD)
        );
        model.getBone(barrelPitchBoneName).ifPresent((GeoBone pitchBone) ->
                pitchBone.setRotX(-pitchDegrees * Mth.DEG_TO_RAD)
        );
    }

    private TurretBoneHelper() {
    }
}
