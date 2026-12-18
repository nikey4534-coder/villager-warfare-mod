package com.villagerwarfare.client.renderer;

import com.mojang.blaze3d.vertex.PoseStack;
import com.villagerwarfare.client.model.MainBattleTankModel;
import com.villagerwarfare.entity.vehicle.MainBattleTankEntity;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import software.bernie.geckolib.renderer.GeoEntityRenderer;
import software.bernie.geckolib.renderer.layer.AutoGlowingGeoLayer;

public class MainBattleTankRenderer extends GeoEntityRenderer<MainBattleTankEntity> {
    public MainBattleTankRenderer(EntityRendererProvider.Context context) {
        super(context, new MainBattleTankModel());
        this.shadowRadius = 3.4F;
        this.addRenderLayer(new AutoGlowingGeoLayer<>(this));
    }

    @Override
    protected float getDeathMaxRotation(MainBattleTankEntity animatable) {
        return 0.0F;
    }

    @Override
    public void render(
            MainBattleTankEntity entity,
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
