package com.villagerwarfare.client.renderer;

import com.mojang.blaze3d.vertex.PoseStack;
import com.villagerwarfare.client.model.CannonTurretModel;
import com.villagerwarfare.entity.turret.CannonTurretEntity;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import software.bernie.geckolib.renderer.GeoEntityRenderer;
import software.bernie.geckolib.renderer.layer.AutoGlowingGeoLayer;

public class CannonTurretRenderer extends GeoEntityRenderer<CannonTurretEntity> {
    public CannonTurretRenderer(EntityRendererProvider.Context context) {
        super(context, new CannonTurretModel());
        this.shadowRadius = 1.85F;
        this.addRenderLayer(new AutoGlowingGeoLayer<>(this));
    }

    @Override
    protected float getDeathMaxRotation(CannonTurretEntity animatable) {
        return 0.0F;
    }

    @Override
    public void render(
            CannonTurretEntity entity,
            float entityYaw,
            float partialTick,
            PoseStack poseStack,
            MultiBufferSource bufferSource,
            int packedLight
    ) {
        if (entity.isDeadOrDying()) {
            return;
        }
        super.render(entity, entityYaw, partialTick, poseStack, bufferSource, packedLight);
    }
}
