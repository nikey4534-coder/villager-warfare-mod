package com.villagerwarfare.client.renderer;

import com.mojang.blaze3d.vertex.PoseStack;
import com.villagerwarfare.client.model.QuadMgTurretModel;
import com.villagerwarfare.entity.turret.QuadMgTurretEntity;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import software.bernie.geckolib.renderer.GeoEntityRenderer;
import software.bernie.geckolib.renderer.layer.AutoGlowingGeoLayer;

public class QuadMgTurretRenderer extends GeoEntityRenderer<QuadMgTurretEntity> {
    public QuadMgTurretRenderer(EntityRendererProvider.Context context) {
        super(context, new QuadMgTurretModel());
        this.shadowRadius = 1.25F;
        this.addRenderLayer(new AutoGlowingGeoLayer<>(this));
    }

    @Override
    protected float getDeathMaxRotation(QuadMgTurretEntity animatable) {
        return 0.0F;
    }

    @Override
    public void render(
            QuadMgTurretEntity entity,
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
