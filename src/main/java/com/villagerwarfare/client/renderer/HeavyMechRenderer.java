package com.villagerwarfare.client.renderer;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.villagerwarfare.client.model.HeavyMechModel;
import com.villagerwarfare.combat.ShieldFieldHelper;
import com.villagerwarfare.entity.mech.HeavyMechEntity;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.util.Mth;
import org.joml.Matrix4f;
import software.bernie.geckolib.renderer.GeoEntityRenderer;
import software.bernie.geckolib.renderer.layer.AutoGlowingGeoLayer;

public class HeavyMechRenderer extends GeoEntityRenderer<HeavyMechEntity> {
    public HeavyMechRenderer(EntityRendererProvider.Context context) {
        super(context, new HeavyMechModel());
        this.shadowRadius = 0.95F;
        this.addRenderLayer(new AutoGlowingGeoLayer<>(this));
    }

    @Override
    public void render(
            HeavyMechEntity entity,
            float entityYaw,
            float partialTick,
            PoseStack poseStack,
            MultiBufferSource bufferSource,
            int packedLight
    ) {
        super.render(entity, entityYaw, partialTick, poseStack, bufferSource, packedLight);

        float fieldAlpha = entity.getInterpolatedShieldFieldAlpha(partialTick);
        if (fieldAlpha > 0.02F && !entity.isInGuiPreview()) {
            this.renderShieldDome(entity, partialTick, poseStack, bufferSource, fieldAlpha);
        }
    }

    private void renderShieldDome(
            HeavyMechEntity entity,
            float partialTick,
            PoseStack poseStack,
            MultiBufferSource bufferSource,
            float fieldAlpha
    ) {
        float hitFlash = entity.getInterpolatedShieldHitFlash(partialTick);
        float batteryRatio = (float) entity.getShieldBattery() / (float) entity.getShieldMaxBattery();
        float pulse = 0.90F + 0.10F * Mth.sin((entity.tickCount + partialTick) * 0.22F);

        float baseR = batteryRatio > 0.35F ? 0.18F : 1.00F;
        float baseG = batteryRatio > 0.35F ? 0.88F : 0.66F;
        float baseB = batteryRatio > 0.35F ? 1.00F : 0.18F;
        float r = Mth.lerp(hitFlash * 0.85F, baseR, 1.00F);
        float g = Mth.lerp(hitFlash * 0.85F, baseG, 1.00F);
        float b = Mth.lerp(hitFlash * 0.85F, baseB, 1.00F);

        float radius = (float) ShieldFieldHelper.SHIELD_RADIUS;
        float centerY = (float) ShieldFieldHelper.DOME_CENTER_Y_OFFSET;

        VertexConsumer consumer = bufferSource.getBuffer(RenderType.lightning());
        poseStack.pushPose();
        Matrix4f mat = poseStack.last().pose();

        // 1. Translucent hemispherical dome shell
        int latBands = 6;
        int lonSegs = 20;
        float shellAlpha = (0.08F + hitFlash * 0.16F) * fieldAlpha * pulse;
        for (int band = 0; band < latBands; band++) {
            float phi0 = (Mth.HALF_PI * band) / latBands;
            float phi1 = (Mth.HALF_PI * (band + 1)) / latBands;
            float y0 = centerY + Mth.sin(phi0) * radius;
            float y1 = centerY + Mth.sin(phi1) * radius;
            float r0 = Mth.cos(phi0) * radius;
            float r1 = Mth.cos(phi1) * radius;
            float fade0 = 1.0F - (band / (float) latBands) * 0.35F;
            float fade1 = 1.0F - ((band + 1) / (float) latBands) * 0.35F;

            for (int seg = 0; seg < lonSegs; seg++) {
                float theta0 = (Mth.TWO_PI * seg) / lonSegs;
                float theta1 = (Mth.TWO_PI * (seg + 1)) / lonSegs;
                float x00 = Mth.cos(theta0) * r0;
                float z00 = Mth.sin(theta0) * r0;
                float x01 = Mth.cos(theta1) * r0;
                float z01 = Mth.sin(theta1) * r0;
                float x11 = Mth.cos(theta1) * r1;
                float z11 = Mth.sin(theta1) * r1;
                float x10 = Mth.cos(theta0) * r1;
                float z10 = Mth.sin(theta0) * r1;

                emitQuadDoubleSided(
                        consumer, mat,
                        x00, y0, z00,
                        x01, y0, z01,
                        x11, y1, z11,
                        x10, y1, z10,
                        r, g, b,
                        shellAlpha * fade0,
                        shellAlpha * fade1
                );
            }
        }

        // 2. Crisp 3.0-block ground boundary halo + glowing horizontal energy ribs
        float ringAlpha = (0.55F + hitFlash * 0.35F) * fieldAlpha * pulse;
        drawHorizontalRibbonRing(consumer, mat, 0.08F, radius - 0.06F, radius + 0.06F, lonSegs, r, g, b, ringAlpha);
        for (int lat = 1; lat <= 3; lat++) {
            float phi = (Mth.HALF_PI * lat) / 4.2F;
            float ry = centerY + Mth.sin(phi) * radius;
            float rr = Mth.cos(phi) * radius;
            drawHorizontalRibbonRing(consumer, mat, ry, rr - 0.025F, rr + 0.025F, lonSegs, r, g, b, ringAlpha * 0.50F);
        }

        // 3. Rotating meridian lattice arcs for sci-fi forcefield readability
        float spinAngle = (entity.tickCount + partialTick) * 0.015F;
        for (int m = 0; m < 4; m++) {
            float theta = spinAngle + (Mth.PI * m) / 4.0F;
            float cosT = Mth.cos(theta);
            float sinT = Mth.sin(theta);
            float offX = -sinT * 0.03F;
            float offZ = cosT * 0.03F;
            for (int seg = 0; seg < 10; seg++) {
                float a0 = Mth.PI * (seg / 10.0F);
                float a1 = Mth.PI * ((seg + 1) / 10.0F);
                float hx0 = Mth.cos(a0) * radius * cosT;
                float hz0 = Mth.cos(a0) * radius * sinT;
                float hy0 = centerY + Mth.sin(a0) * radius;
                float hx1 = Mth.cos(a1) * radius * cosT;
                float hz1 = Mth.cos(a1) * radius * sinT;
                float hy1 = centerY + Mth.sin(a1) * radius;
                emitQuadDoubleSided(
                        consumer, mat,
                        hx0 - offX, hy0, hz0 - offZ,
                        hx0 + offX, hy0, hz0 + offZ,
                        hx1 + offX, hy1, hz1 + offZ,
                        hx1 - offX, hy1, hz1 - offZ,
                        r, g, b,
                        ringAlpha * 0.42F,
                        ringAlpha * 0.42F
                );
            }
        }

        poseStack.popPose();
    }

    private static void drawHorizontalRibbonRing(
            VertexConsumer consumer,
            Matrix4f mat,
            float y,
            float innerR,
            float outerR,
            int segs,
            float r,
            float g,
            float b,
            float alpha
    ) {
        for (int s = 0; s < segs; s++) {
            float t0 = (Mth.TWO_PI * s) / segs;
            float t1 = (Mth.TWO_PI * (s + 1)) / segs;
            float c0 = Mth.cos(t0);
            float s0 = Mth.sin(t0);
            float c1 = Mth.cos(t1);
            float s1 = Mth.sin(t1);
            emitQuadDoubleSided(
                    consumer, mat,
                    c0 * innerR, y, s0 * innerR,
                    c1 * innerR, y, s1 * innerR,
                    c1 * outerR, y, s1 * outerR,
                    c0 * outerR, y, s0 * outerR,
                    r, g, b,
                    alpha,
                    alpha
            );
        }
    }

    private static void emitQuadDoubleSided(
            VertexConsumer consumer,
            Matrix4f mat,
            float x0, float y0, float z0,
            float x1, float y1, float z1,
            float x2, float y2, float z2,
            float x3, float y3, float z3,
            float r, float g, float b,
            float a0, float a1
    ) {
        consumer.addVertex(mat, x0, y0, z0).setColor(r, g, b, a0);
        consumer.addVertex(mat, x1, y1, z1).setColor(r, g, b, a0);
        consumer.addVertex(mat, x2, y2, z2).setColor(r, g, b, a1);
        consumer.addVertex(mat, x3, y3, z3).setColor(r, g, b, a1);

        consumer.addVertex(mat, x3, y3, z3).setColor(r, g, b, a1);
        consumer.addVertex(mat, x2, y2, z2).setColor(r, g, b, a1);
        consumer.addVertex(mat, x1, y1, z1).setColor(r, g, b, a0);
        consumer.addVertex(mat, x0, y0, z0).setColor(r, g, b, a0);
    }
}
