package com.villagerwarfare.client.renderer;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import com.villagerwarfare.entity.projectile.BaseShellEntity;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.inventory.InventoryMenu;
import org.joml.Matrix4f;

public class BaseShellRenderer extends EntityRenderer<BaseShellEntity> {
    public BaseShellRenderer(EntityRendererProvider.Context context) {
        super(context);
    }

    @Override
    public void render(
            BaseShellEntity entity,
            float entityYaw,
            float partialTick,
            PoseStack poseStack,
            MultiBufferSource bufferSource,
            int packedLight
    ) {
        poseStack.pushPose();
        float yaw = Mth.lerp(partialTick, entity.yRotO, entity.getYRot());
        float pitch = Mth.lerp(partialTick, entity.xRotO, entity.getXRot());
        poseStack.mulPose(Axis.YP.rotationDegrees(yaw));
        poseStack.mulPose(Axis.XP.rotationDegrees(-pitch));

        float r = ((entity.getTracerColor() >> 16) & 0xFF) / 255.0F;
        float g = ((entity.getTracerColor() >> 8) & 0xFF) / 255.0F;
        float b = (entity.getTracerColor() & 0xFF) / 255.0F;
        float w = entity.getShellScale() * 0.5F;
        float l = entity.getShellScale() * 2.4F;

        VertexConsumer consumer = bufferSource.getBuffer(RenderType.lightning());
        Matrix4f m = poseStack.last().pose();

        // Crossed glowing shell core
        consumer.addVertex(m, -w, 0, -l).setColor(r, g, b, 0.9F);
        consumer.addVertex(m, w, 0, -l).setColor(r, g, b, 0.9F);
        consumer.addVertex(m, w, 0, l).setColor(1.0F, 1.0F, 1.0F, 1.0F);
        consumer.addVertex(m, -w, 0, l).setColor(1.0F, 1.0F, 1.0F, 1.0F);

        consumer.addVertex(m, 0, -w, -l).setColor(r, g, b, 0.9F);
        consumer.addVertex(m, 0, w, -l).setColor(r, g, b, 0.9F);
        consumer.addVertex(m, 0, w, l).setColor(1.0F, 1.0F, 1.0F, 1.0F);
        consumer.addVertex(m, 0, -w, l).setColor(1.0F, 1.0F, 1.0F, 1.0F);

        poseStack.popPose();
        super.render(entity, entityYaw, partialTick, poseStack, bufferSource, packedLight);
    }

    @Override
    public ResourceLocation getTextureLocation(BaseShellEntity entity) {
        return InventoryMenu.BLOCK_ATLAS;
    }
}
