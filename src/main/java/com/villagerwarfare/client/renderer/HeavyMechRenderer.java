package com.villagerwarfare.client.renderer;

import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.villagerwarfare.client.model.HeavyMechModel;
import com.villagerwarfare.combat.ShieldFieldHelper;
import com.villagerwarfare.entity.mech.HeavyMechEntity;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import org.joml.Matrix4f;
import software.bernie.geckolib.renderer.GeoEntityRenderer;
import software.bernie.geckolib.renderer.layer.AutoGlowingGeoLayer;

public class HeavyMechRenderer extends GeoEntityRenderer<HeavyMechEntity> {
    public HeavyMechRenderer(EntityRendererProvider.Context context) {
        super(context, new HeavyMechModel());
        this.shadowRadius = 0.95F;
        this.addRenderLayer(new AutoGlowingGeoLayer<>(this));
    }

    public static void onRenderLevelStage(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_BLOCK_ENTITIES) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        ClientLevel level = mc.level;
        if (level == null) {
            return;
        }

        float partialTick = event.getPartialTick().getGameTimeDeltaPartialTick(false);
        Frustum frustum = event.getFrustum();
        List<HeavyMechEntity> activeDomes = null;
        for (Entity entity : level.entitiesForRendering()) {
            if (entity instanceof HeavyMechEntity mech
                    && !mech.isInGuiPreview()
                    && mech.getInterpolatedShieldFieldAlpha(partialTick) > 0.02F
                    && frustum.isVisible(mech.getBoundingBoxForCulling())) {
                if (activeDomes == null) {
                    activeDomes = new ArrayList<>(4);
                }
                activeDomes.add(mech);
            }
        }
        if (activeDomes == null) {
            return;
        }

        PoseStack poseStack = event.getPoseStack();
        Vec3 camPos = event.getCamera().getPosition();
        MultiBufferSource.BufferSource bufferSource = mc.renderBuffers().bufferSource();

        // Pass 1: depth-sorted translucent hemispherical shell with NO depth writes (never hides entities inside)
        VertexConsumer shellConsumer = bufferSource.getBuffer(ShieldRenderTypes.SHIELD_DOME_SHELL);
        for (HeavyMechEntity mech : activeDomes) {
            poseStack.pushPose();
            poseStack.translate(
                    Mth.lerp(partialTick, mech.xOld, mech.getX()) - camPos.x,
                    Mth.lerp(partialTick, mech.yOld, mech.getY()) - camPos.y,
                    Mth.lerp(partialTick, mech.zOld, mech.getZ()) - camPos.z
            );
            renderShieldDomeShell(mech, partialTick, poseStack.last().pose(), shellConsumer);
            poseStack.popPose();
        }
        bufferSource.endBatch(ShieldRenderTypes.SHIELD_DOME_SHELL);

        // Pass 2: holographic boundary halo, horizontal ribs, and rotating meridian arcs
        VertexConsumer latticeConsumer = bufferSource.getBuffer(ShieldRenderTypes.SHIELD_DOME_LATTICE);
        for (HeavyMechEntity mech : activeDomes) {
            poseStack.pushPose();
            poseStack.translate(
                    Mth.lerp(partialTick, mech.xOld, mech.getX()) - camPos.x,
                    Mth.lerp(partialTick, mech.yOld, mech.getY()) - camPos.y,
                    Mth.lerp(partialTick, mech.zOld, mech.getZ()) - camPos.z
            );
            renderShieldDomeLattice(mech, partialTick, poseStack.last().pose(), latticeConsumer);
            poseStack.popPose();
        }
        bufferSource.endBatch(ShieldRenderTypes.SHIELD_DOME_LATTICE);
    }

    private static void renderShieldDomeShell(
            HeavyMechEntity entity,
            float partialTick,
            Matrix4f mat,
            VertexConsumer consumer
    ) {
        float fieldAlpha = entity.getInterpolatedShieldFieldAlpha(partialTick);
        float hitFlash = entity.getInterpolatedShieldHitFlash(partialTick);
        float pulse = 0.90F + 0.10F * Mth.sin((entity.tickCount + partialTick) * 0.22F);

        float batteryRatio = (float) entity.getShieldBattery() / (float) Math.max(1, entity.getShieldMaxBattery());
        float baseR = batteryRatio > 0.35F ? 0.18F : 1.00F;
        float baseG = batteryRatio > 0.35F ? 0.88F : 0.66F;
        float baseB = batteryRatio > 0.35F ? 1.00F : 0.18F;
        float r = Mth.lerp(hitFlash * 0.85F, baseR, 1.00F);
        float g = Mth.lerp(hitFlash * 0.85F, baseG, 1.00F);
        float b = Mth.lerp(hitFlash * 0.85F, baseB, 1.00F);

        float radius = (float) ShieldFieldHelper.SHIELD_RADIUS;
        float centerY = (float) ShieldFieldHelper.DOME_CENTER_Y_OFFSET;

        int latBands = 8;
        int lonSegs = 32;
        float shellAlpha = (0.14F + hitFlash * 0.16F) * fieldAlpha * pulse;
        for (int band = 0; band < latBands; band++) {
            float phi0 = (Mth.HALF_PI * band) / latBands;
            float phi1 = (Mth.HALF_PI * (band + 1)) / latBands;
            float y0 = centerY + Mth.sin(phi0) * radius;
            float y1 = centerY + Mth.sin(phi1) * radius;
            float r0 = Mth.cos(phi0) * radius;
            float r1 = Mth.cos(phi1) * radius;
            float fade0 = 1.0F - (band / (float) latBands) * 0.55F;
            float fade1 = 1.0F - ((band + 1) / (float) latBands) * 0.55F;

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

                emitQuad(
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
    }

    private static void renderShieldDomeLattice(
            HeavyMechEntity entity,
            float partialTick,
            Matrix4f mat,
            VertexConsumer consumer
    ) {
        float fieldAlpha = entity.getInterpolatedShieldFieldAlpha(partialTick);
        float hitFlash = entity.getInterpolatedShieldHitFlash(partialTick);
        float pulse = 0.90F + 0.10F * Mth.sin((entity.tickCount + partialTick) * 0.22F);

        float batteryRatio = (float) entity.getShieldBattery() / (float) Math.max(1, entity.getShieldMaxBattery());
        float baseR = batteryRatio > 0.35F ? 0.18F : 1.00F;
        float baseG = batteryRatio > 0.35F ? 0.88F : 0.66F;
        float baseB = batteryRatio > 0.35F ? 1.00F : 0.18F;
        float r = Mth.lerp(hitFlash * 0.85F, baseR, 1.00F);
        float g = Mth.lerp(hitFlash * 0.85F, baseG, 1.00F);
        float b = Mth.lerp(hitFlash * 0.85F, baseB, 1.00F);

        float radius = (float) ShieldFieldHelper.SHIELD_RADIUS;
        float centerY = (float) ShieldFieldHelper.DOME_CENTER_Y_OFFSET;

        int lonSegs = 32;
        float ringAlpha = (0.48F + hitFlash * 0.30F) * fieldAlpha * pulse;
        drawHorizontalRibbonRing(consumer, mat, 0.06F, radius - 0.075F, radius + 0.075F, lonSegs, r, g, b, ringAlpha);
        for (int lat = 1; lat <= 3; lat++) {
            float phi = (Mth.HALF_PI * lat) / 4.2F;
            float ry = centerY + Mth.sin(phi) * radius;
            float rr = Mth.cos(phi) * radius;
            drawHorizontalRibbonRing(consumer, mat, ry, rr - 0.025F, rr + 0.025F, lonSegs, r, g, b, ringAlpha * 0.30F);
        }

        float spinAngle = (entity.tickCount + partialTick) * 0.015F;
        int arcSegs = 14;
        for (int m = 0; m < 4; m++) {
            float theta = spinAngle + (Mth.PI * m) / 4.0F;
            float cosT = Mth.cos(theta);
            float sinT = Mth.sin(theta);
            float offX = -sinT * 0.028F;
            float offZ = cosT * 0.028F;
            for (int seg = 0; seg < arcSegs; seg++) {
                float a0 = Mth.PI * (seg / (float) arcSegs);
                float a1 = Mth.PI * ((seg + 1) / (float) arcSegs);
                float hx0 = Mth.cos(a0) * radius * cosT;
                float hz0 = Mth.cos(a0) * radius * sinT;
                float hy0 = centerY + Mth.sin(a0) * radius;
                float hx1 = Mth.cos(a1) * radius * cosT;
                float hz1 = Mth.cos(a1) * radius * sinT;
                float hy1 = centerY + Mth.sin(a1) * radius;
                emitQuad(
                        consumer, mat,
                        hx0 - offX, hy0, hz0 - offZ,
                        hx0 + offX, hy0, hz0 + offZ,
                        hx1 + offX, hy1, hz1 + offZ,
                        hx1 - offX, hy1, hz1 - offZ,
                        r, g, b,
                        ringAlpha * 0.28F,
                        ringAlpha * 0.28F
                );
            }
        }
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
            emitQuad(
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

    private static void emitQuad(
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
    }

    private static final class ShieldRenderTypes extends RenderType {
        static final RenderType SHIELD_DOME_SHELL = RenderType.create(
                "villagerwarfare_shield_dome_shell",
                DefaultVertexFormat.POSITION_COLOR,
                VertexFormat.Mode.QUADS,
                1536,
                false,
                true,
                RenderType.CompositeState.builder()
                        .setShaderState(POSITION_COLOR_SHADER)
                        .setTransparencyState(TRANSLUCENT_TRANSPARENCY)
                        .setCullState(NO_CULL)
                        .setDepthTestState(LEQUAL_DEPTH_TEST)
                        .setWriteMaskState(COLOR_WRITE)
                        .createCompositeState(false)
        );

        static final RenderType SHIELD_DOME_LATTICE = RenderType.create(
                "villagerwarfare_shield_dome_lattice",
                DefaultVertexFormat.POSITION_COLOR,
                VertexFormat.Mode.QUADS,
                1536,
                false,
                false,
                RenderType.CompositeState.builder()
                        .setShaderState(POSITION_COLOR_SHADER)
                        .setTransparencyState(LIGHTNING_TRANSPARENCY)
                        .setCullState(NO_CULL)
                        .setDepthTestState(LEQUAL_DEPTH_TEST)
                        .setWriteMaskState(COLOR_WRITE)
                        .createCompositeState(false)
        );

        private ShieldRenderTypes() {
            super("", DefaultVertexFormat.POSITION_COLOR, VertexFormat.Mode.QUADS, 0, false, false, () -> {}, () -> {});
        }
    }
}
