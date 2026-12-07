package com.villagerwarfare.client.renderer;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import com.villagerwarfare.VillagerWarfareMod;
import com.villagerwarfare.entity.projectile.GuidedMissileEntity;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import org.joml.Matrix3f;
import org.joml.Matrix4f;

/**
 * Renders a 3D sub-voxel warhead (olive fuselage, dark warhead body, crimson seeker nose,
 * and 4 tail stabilizer fins) plus a bright rocket thruster exhaust plume.
 */
public class GuidedMissileRenderer extends EntityRenderer<GuidedMissileEntity> {
    private static final ResourceLocation MISSILE_TEXTURE =
            VillagerWarfareMod.id("textures/particle/debris_metal.png");

    public GuidedMissileRenderer(EntityRendererProvider.Context context) {
        super(context);
    }

    @Override
    public void render(
            GuidedMissileEntity entity,
            float entityYaw,
            float partialTick,
            PoseStack poseStack,
            MultiBufferSource bufferSource,
            int packedLight
    ) {
        poseStack.pushPose();
        float yaw = Mth.rotLerp(partialTick, entity.yRotO, entity.getYRot());
        float pitch = Mth.lerp(partialTick, entity.xRotO, entity.getXRot());
        poseStack.mulPose(Axis.YP.rotationDegrees(yaw));
        poseStack.mulPose(Axis.XP.rotationDegrees(-pitch));

        VertexConsumer solid = bufferSource.getBuffer(RenderType.entitySolid(MISSILE_TEXTURE));
        PoseStack.Pose pose = poseStack.last();
        int light = Math.max(packedLight, LightTexture.pack(10, 12));

        // Fuselage: dark rear motor, olive mid-body, crimson warhead nose
        drawBox(solid, pose, light, -0.075F, -0.075F, -0.34F, 0.075F, 0.075F, 0.06F, 0.24F, 0.27F, 0.30F);
        drawBox(solid, pose, light, -0.082F, -0.082F, 0.06F, 0.082F, 0.082F, 0.24F, 0.33F, 0.40F, 0.26F);
        drawBox(solid, pose, light, -0.060F, -0.060F, 0.24F, 0.060F, 0.060F, 0.38F, 0.85F, 0.22F, 0.18F);

        // 4 rear cruciform stabilizer fins
        drawBox(solid, pose, light, -0.15F, -0.015F, -0.33F, 0.15F, 0.015F, -0.21F, 0.36F, 0.40F, 0.44F);
        drawBox(solid, pose, light, -0.015F, -0.15F, -0.33F, 0.015F, 0.15F, -0.21F, 0.36F, 0.40F, 0.44F);

        // Thruster exhaust flame plume
        int rgb = entity.getThrusterColor();
        float tr = ((rgb >> 16) & 0xFF) / 255.0F;
        float tg = ((rgb >> 8) & 0xFF) / 255.0F;
        float tb = (rgb & 0xFF) / 255.0F;
        float plumeLen = entity.isGuiding() ? 0.42F : 0.24F;
        float plumeW = entity.isGuiding() ? 0.085F : 0.060F;

        VertexConsumer flame = bufferSource.getBuffer(RenderType.lightning());
        Matrix4f m = pose.pose();
        flame.addVertex(m, -plumeW, 0.0F, -0.34F).setColor(1.0F, 0.96F, 0.85F, 1.0F);
        flame.addVertex(m, plumeW, 0.0F, -0.34F).setColor(1.0F, 0.96F, 0.85F, 1.0F);
        flame.addVertex(m, 0.0F, 0.0F, -0.34F - plumeLen).setColor(tr, tg, tb, 0.05F);
        flame.addVertex(m, 0.0F, 0.0F, -0.34F - plumeLen).setColor(tr, tg, tb, 0.05F);

        flame.addVertex(m, 0.0F, -plumeW, -0.34F).setColor(1.0F, 0.96F, 0.85F, 1.0F);
        flame.addVertex(m, 0.0F, plumeW, -0.34F).setColor(1.0F, 0.96F, 0.85F, 1.0F);
        flame.addVertex(m, 0.0F, 0.0F, -0.34F - plumeLen).setColor(tr, tg, tb, 0.05F);
        flame.addVertex(m, 0.0F, 0.0F, -0.34F - plumeLen).setColor(tr, tg, tb, 0.05F);

        poseStack.popPose();
        super.render(entity, entityYaw, partialTick, poseStack, bufferSource, packedLight);
    }

    private static void drawBox(
            VertexConsumer consumer,
            PoseStack.Pose pose,
            int light,
            float x0,
            float y0,
            float z0,
            float x1,
            float y1,
            float z1,
            float r,
            float g,
            float b
    ) {
        Matrix4f m = pose.pose();
        Matrix3f n = pose.normal();

        emitQuad(consumer, m, n, light, x0, y1, z0, x1, y1, z0, x1, y1, z1, x0, y1, z1, r * 1.08F, g * 1.08F, b * 1.08F, 0, 1, 0);
        emitQuad(consumer, m, n, light, x0, y0, z1, x1, y0, z1, x1, y0, z0, x0, y0, z0, r * 0.72F, g * 0.72F, b * 0.72F, 0, -1, 0);
        emitQuad(consumer, m, n, light, x0, y0, z1, x0, y1, z1, x1, y1, z1, x1, y0, z1, r * 0.95F, g * 0.95F, b * 0.95F, 0, 0, 1);
        emitQuad(consumer, m, n, light, x1, y0, z0, x1, y1, z0, x0, y1, z0, x0, y0, z0, r * 0.82F, g * 0.82F, b * 0.82F, 0, 0, -1);
        emitQuad(consumer, m, n, light, x0, y0, z0, x0, y1, z0, x0, y1, z1, x0, y0, z1, r * 0.88F, g * 0.88F, b * 0.88F, -1, 0, 0);
        emitQuad(consumer, m, n, light, x1, y0, z1, x1, y1, z1, x1, y1, z0, x1, y0, z0, r * 0.88F, g * 0.88F, b * 0.88F, 1, 0, 0);
    }

    private static void emitQuad(
            VertexConsumer consumer,
            Matrix4f m,
            Matrix3f n,
            int light,
            float x0, float y0, float z0,
            float x1, float y1, float z1,
            float x2, float y2, float z2,
            float x3, float y3, float z3,
            float r, float g, float b,
            float nx, float ny, float nz
    ) {
        float cr = Mth.clamp(r, 0.0F, 1.0F);
        float cg = Mth.clamp(g, 0.0F, 1.0F);
        float cb = Mth.clamp(b, 0.0F, 1.0F);
        int ov = OverlayTexture.NO_OVERLAY;
        consumer.addVertex(m, x0, y0, z0).setColor(cr, cg, cb, 1.0F).setUv(0.0F, 0.0F).setOverlay(ov).setLight(light).setNormal(n.m00 * nx + n.m01 * ny + n.m02 * nz, n.m10 * nx + n.m11 * ny + n.m12 * nz, n.m20 * nx + n.m21 * ny + n.m22 * nz);
        consumer.addVertex(m, x1, y1, z1).setColor(cr, cg, cb, 1.0F).setUv(1.0F, 0.0F).setOverlay(ov).setLight(light).setNormal(n.m00 * nx + n.m01 * ny + n.m02 * nz, n.m10 * nx + n.m11 * ny + n.m12 * nz, n.m20 * nx + n.m21 * ny + n.m22 * nz);
        consumer.addVertex(m, x2, y2, z2).setColor(cr, cg, cb, 1.0F).setUv(1.0F, 1.0F).setOverlay(ov).setLight(light).setNormal(n.m00 * nx + n.m01 * ny + n.m02 * nz, n.m10 * nx + n.m11 * ny + n.m12 * nz, n.m20 * nx + n.m21 * ny + n.m22 * nz);
        consumer.addVertex(m, x3, y3, z3).setColor(cr, cg, cb, 1.0F).setUv(0.0F, 1.0F).setOverlay(ov).setLight(light).setNormal(n.m00 * nx + n.m01 * ny + n.m02 * nz, n.m10 * nx + n.m11 * ny + n.m12 * nz, n.m20 * nx + n.m21 * ny + n.m22 * nz);
    }

    @Override
    public ResourceLocation getTextureLocation(GuidedMissileEntity entity) {
        return MISSILE_TEXTURE;
    }
}
