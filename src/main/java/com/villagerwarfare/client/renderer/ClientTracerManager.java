package com.villagerwarfare.client.renderer;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.villagerwarfare.config.ModClientConfig;
import com.villagerwarfare.network.S2CTracerPayload;
import com.villagerwarfare.registry.ModParticles;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import org.joml.Matrix4f;

/**
 * Renders fullbright crossed-ribbon glowing tracers for hitscan rounds and spawns client muzzle/impact voxel particles.
 */
public final class ClientTracerManager {
    private static final int MAX_ACTIVE_TRACERS = 512;
    private static final List<TracerBeam> ACTIVE_TRACERS = new ArrayList<>();

    private static final class TracerBeam {
        final Vec3 start;
        final Vec3 end;
        final int colorRgb;
        final float width;
        int ageTicks;
        final int maxAgeTicks;

        TracerBeam(Vec3 start, Vec3 end, int colorRgb, float width, int maxAgeTicks) {
            this.start = start;
            this.end = end;
            this.colorRgb = colorRgb;
            this.width = width;
            this.maxAgeTicks = maxAgeTicks;
        }
    }

    public static void handleTracerPayload(S2CTracerPayload payload) {
        Minecraft mc = Minecraft.getInstance();
        ClientLevel level = mc.level;
        if (level == null) {
            return;
        }

        Vec3 start = new Vec3(payload.startX(), payload.startY(), payload.startZ());
        Vec3 end = new Vec3(payload.endX(), payload.endY(), payload.endZ());

        if (ModClientConfig.ENABLE_TRACER_GLOW.get()) {
            if (ACTIVE_TRACERS.size() >= MAX_ACTIVE_TRACERS) {
                ACTIVE_TRACERS.remove(0);
            }
            ACTIVE_TRACERS.add(new TracerBeam(start, end, payload.colorRgb(), payload.width(), 4));
        }

        if (payload.spawnMuzzleFlash()) {
            Vec3 dir = end.subtract(start);
            Vec3 norm = dir.lengthSqr() > 1.0E-5D ? dir.normalize() : Vec3.ZERO;
            level.addParticle(ModParticles.MUZZLE_FLASH.get(), start.x, start.y, start.z, norm.x, norm.y, norm.z);
            level.addParticle(ModParticles.VOXEL_SMOKE.get(), start.x, start.y + 0.04D, start.z, norm.x * 0.12D, 0.04D, norm.z * 0.12D);
        }

        if (payload.hitKind() == 2) {
            for (int i = 0; i < 4; i++) {
                level.addParticle(ModParticles.VOXEL_DEBRIS.get(), end.x, end.y, end.z, 0.0D, 0.08D, 0.0D);
            }
            level.addParticle(ModParticles.VOXEL_SMOKE.get(), end.x, end.y, end.z, 0.0D, 0.03D, 0.0D);
        } else if (payload.hitKind() == 1) {
            for (int i = 0; i < 2; i++) {
                level.addParticle(ModParticles.VOXEL_DEBRIS.get(), end.x, end.y, end.z, 0.0D, 0.05D, 0.0D);
            }
            level.addParticle(ModParticles.VOXEL_SMOKE.get(), end.x, end.y, end.z, 0.0D, 0.02D, 0.0D);
        }
    }

    public static void onClientTick(ClientTickEvent.Post event) {
        if (ACTIVE_TRACERS.isEmpty()) {
            return;
        }
        Iterator<TracerBeam> it = ACTIVE_TRACERS.iterator();
        while (it.hasNext()) {
            TracerBeam beam = it.next();
            beam.ageTicks++;
            if (beam.ageTicks >= beam.maxAgeTicks) {
                it.remove();
            }
        }
    }

    public static void onRenderLevelStage(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_PARTICLES || ACTIVE_TRACERS.isEmpty()) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) {
            return;
        }

        PoseStack poseStack = event.getPoseStack();
        Vec3 camPos = event.getCamera().getPosition();
        float partialTick = event.getPartialTick().getGameTimeDeltaPartialTick(false);
        MultiBufferSource.BufferSource bufferSource = mc.renderBuffers().bufferSource();
        VertexConsumer consumer = bufferSource.getBuffer(RenderType.lightning());

        poseStack.pushPose();
        poseStack.translate(-camPos.x, -camPos.y, -camPos.z);
        Matrix4f matrix = poseStack.last().pose();

        for (TracerBeam beam : ACTIVE_TRACERS) {
            float life = 1.0F - ((beam.ageTicks + partialTick) / (float) beam.maxAgeTicks);
            if (life <= 0.02F) {
                continue;
            }
            float r = ((beam.colorRgb >> 16) & 0xFF) / 255.0F;
            float g = ((beam.colorRgb >> 8) & 0xFF) / 255.0F;
            float b = (beam.colorRgb & 0xFF) / 255.0F;

            drawCrossedBeam(consumer, matrix, beam.start, beam.end, beam.width * (0.6F + 0.4F * life), r, g, b, life * 0.85F);
            drawCrossedBeam(consumer, matrix, beam.start, beam.end, beam.width * 0.45F * life, 1.0F, 1.0F, 1.0F, life);
        }

        poseStack.popPose();
        bufferSource.endBatch(RenderType.lightning());
    }

    private static void drawCrossedBeam(
            VertexConsumer consumer,
            Matrix4f matrix,
            Vec3 start,
            Vec3 end,
            float halfWidth,
            float r,
            float g,
            float b,
            float a
    ) {
        Vec3 dir = end.subtract(start);
        if (dir.lengthSqr() < 1.0E-5D) {
            return;
        }
        Vec3 forward = dir.normalize();
        Vec3 ref = Math.abs(forward.y) > 0.92D ? new Vec3(1.0D, 0.0D, 0.0D) : new Vec3(0.0D, 1.0D, 0.0D);
        Vec3 side1 = forward.cross(ref).normalize().scale(halfWidth);
        Vec3 side2 = forward.cross(side1).normalize().scale(halfWidth);

        emitDoubleSidedQuad(consumer, matrix, start, end, side1, r, g, b, a);
        emitDoubleSidedQuad(consumer, matrix, start, end, side2, r, g, b, a);
    }

    private static void emitDoubleSidedQuad(
            VertexConsumer consumer,
            Matrix4f matrix,
            Vec3 start,
            Vec3 end,
            Vec3 offset,
            float r,
            float g,
            float b,
            float a
    ) {
        float sx1 = (float) (start.x - offset.x);
        float sy1 = (float) (start.y - offset.y);
        float sz1 = (float) (start.z - offset.z);
        float sx2 = (float) (start.x + offset.x);
        float sy2 = (float) (start.y + offset.y);
        float sz2 = (float) (start.z + offset.z);

        float ex1 = (float) (end.x - offset.x);
        float ey1 = (float) (end.y - offset.y);
        float ez1 = (float) (end.z - offset.z);
        float ex2 = (float) (end.x + offset.x);
        float ey2 = (float) (end.y + offset.y);
        float ez2 = (float) (end.z + offset.z);

        consumer.addVertex(matrix, sx1, sy1, sz1).setColor(r, g, b, a * 0.35F);
        consumer.addVertex(matrix, sx2, sy2, sz2).setColor(r, g, b, a * 0.35F);
        consumer.addVertex(matrix, ex2, ey2, ez2).setColor(r, g, b, a);
        consumer.addVertex(matrix, ex1, ey1, ez1).setColor(r, g, b, a);

        consumer.addVertex(matrix, ex1, ey1, ez1).setColor(r, g, b, a);
        consumer.addVertex(matrix, ex2, ey2, ez2).setColor(r, g, b, a);
        consumer.addVertex(matrix, sx2, sy2, sz2).setColor(r, g, b, a * 0.35F);
        consumer.addVertex(matrix, sx1, sy1, sz1).setColor(r, g, b, a * 0.35F);
    }

    private ClientTracerManager() {
    }
}
