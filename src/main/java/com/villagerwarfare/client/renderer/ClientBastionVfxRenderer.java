package com.villagerwarfare.client.renderer;

import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.villagerwarfare.entity.mech.BastionMechEntity;
import com.villagerwarfare.item.mech.MechWeaponKind;
import com.villagerwarfare.network.S2CArtilleryBeaconPayload;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import org.joml.Matrix4f;

/**
 * Renders world-space holographic telegraph VFX for Bastion Mech dorsal weapons:
 * (1) Super-Heavy Railgun charging aiming lasers;
 * (2) Beacon-Guided Artillery pulsing target zones & orbital laser columns.
 * Uses COLOR_WRITE (depth write OFF) in AFTER_BLOCK_ENTITIES so entities inside remain 100% visible.
 */
public final class ClientBastionVfxRenderer {
    private static final List<ActiveBeacon> ACTIVE_BEACONS = new ArrayList<>();

    private static final class ActiveBeacon {
        final int id;
        final double x, y, z;
        final float radius;
        final int durationTicks;
        int ageTicks = 0;

        ActiveBeacon(int id, double x, double y, double z, float radius, int durationTicks) {
            this.id = id;
            this.x = x;
            this.y = y;
            this.z = z;
            this.radius = radius;
            this.durationTicks = Math.max(10, durationTicks);
        }
    }

    public static void handleBeaconPayload(S2CArtilleryBeaconPayload payload) {
        if (payload.cancelled()) {
            ACTIVE_BEACONS.removeIf(b -> b.id == payload.beaconId());
            return;
        }
        ACTIVE_BEACONS.removeIf(b -> b.id == payload.beaconId());
        if (ACTIVE_BEACONS.size() >= 32) {
            ACTIVE_BEACONS.remove(0);
        }
        ACTIVE_BEACONS.add(new ActiveBeacon(
                payload.beaconId(), payload.x(), payload.y(), payload.z(),
                payload.radius(), payload.durationTicks()
        ));
    }

    public static void onClientTick(ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) {
            ACTIVE_BEACONS.clear();
            return;
        }
        if (mc.isPaused() || ACTIVE_BEACONS.isEmpty()) {
            return;
        }
        Iterator<ActiveBeacon> it = ACTIVE_BEACONS.iterator();
        while (it.hasNext()) {
            ActiveBeacon b = it.next();
            b.ageTicks++;
            if (b.ageTicks >= b.durationTicks + 12) {
                it.remove();
            }
        }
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
        List<BastionMechEntity> chargingRailguns = null;
        for (Entity e : level.entitiesForRendering()) {
            if (e instanceof BastionMechEntity mech
                    && !mech.isInGuiPreview()
                    && mech.getBackWeapon() == MechWeaponKind.BACK_RAILGUN
                    && mech.getBackChargeTicksClient() > 0) {
                if (chargingRailguns == null) {
                    chargingRailguns = new ArrayList<>(2);
                }
                chargingRailguns.add(mech);
            }
        }
        if (chargingRailguns == null && ACTIVE_BEACONS.isEmpty()) {
            return;
        }

        PoseStack poseStack = event.getPoseStack();
        Vec3 camPos = event.getCamera().getPosition();
        MultiBufferSource.BufferSource bufferSource = mc.renderBuffers().bufferSource();

        poseStack.pushPose();
        poseStack.translate(-camPos.x, -camPos.y, -camPos.z);
        Matrix4f mat = poseStack.last().pose();

        VertexConsumer consumer = bufferSource.getBuffer(BastionVfxRenderTypes.HOLO_BEAM);
        if (chargingRailguns != null) {
            for (BastionMechEntity mech : chargingRailguns) {
                renderRailgunAimBeam(mech, partialTick, mat, consumer);
            }
        }
        for (ActiveBeacon beacon : ACTIVE_BEACONS) {
            renderArtilleryBeacon(beacon, partialTick, mat, consumer);
        }

        poseStack.popPose();
        bufferSource.endBatch(BastionVfxRenderTypes.HOLO_BEAM);
    }

    private static void renderRailgunAimBeam(
            BastionMechEntity mech,
            float partialTick,
            Matrix4f mat,
            VertexConsumer consumer
    ) {
        int charge = mech.getBackChargeTicksClient();
        int maxCharge = mech.getBackRailgunChargeMaxTicks();
        boolean lockedPhase = charge >= mech.getBackRailgunLockStartTick();
        float progress = Mth.clamp(charge / (float) maxCharge, 0.0F, 1.0F);
        float beamLen = Math.max(4.0F, mech.getBackLaserLengthClient());

        Vec3 pivot = mech.getBackWeaponPivotPos(partialTick);
        Vec3 dir = mech.getInterpolatedBackAimDirection(partialTick);
        Vec3 muzzle = pivot.add(dir.scale(BastionMechEntity.getBackBarrelLen(MechWeaponKind.BACK_RAILGUN)));
        Vec3 end = pivot.add(dir.scale(beamLen));

        float pulse = 0.85F + 0.15F * Mth.sin((mech.tickCount + partialTick) * (lockedPhase ? 1.4F : 0.65F));
        float outerHalfW = (0.045F + 0.065F * progress) * pulse;
        float coreHalfW = outerHalfW * 0.42F;

        float r = lockedPhase ? 1.00F : 0.25F;
        float g = lockedPhase ? 0.92F : 0.94F;
        float b = 1.00F;
        float alpha = (0.38F + 0.50F * progress) * pulse;

        drawCrossedBeam(consumer, mat, muzzle, end, outerHalfW, r, g, b, alpha);
        drawCrossedBeam(consumer, mat, muzzle, end, coreHalfW, 1.0F, 1.0F, 1.0F, Math.min(1.0F, alpha + 0.2F));
    }

    private static void renderArtilleryBeacon(
            ActiveBeacon beacon,
            float partialTick,
            Matrix4f mat,
            VertexConsumer consumer
    ) {
        float age = beacon.ageTicks + partialTick;
        float progress = Mth.clamp(age / beacon.durationTicks, 0.0F, 1.0F);
        float fadeOut = age > beacon.durationTicks
                ? 1.0F - Mth.clamp((age - beacon.durationTicks) / 10.0F, 0.0F, 1.0F)
                : 1.0F;
        if (fadeOut <= 0.02F) {
            return;
        }
        float pulse = 0.82F + 0.18F * Mth.sin(age * (0.35F + 0.45F * progress));
        float r = 1.00F;
        float g = Mth.lerp(progress, 0.36F, 0.18F);
        float b = 0.12F;
        float baseAlpha = (0.55F + 0.35F * progress) * fadeOut * pulse;

        float cx = (float) beacon.x;
        float cy = (float) beacon.y + 0.08F;
        float cz = (float) beacon.z;

        // Outer blast perimeter ring + converging countdown inner ring
        drawGroundRing(consumer, mat, cx, cy, cz, beacon.radius - 0.14F, beacon.radius + 0.08F, 40, r, g, b, baseAlpha);
        float innerR = Math.max(0.45F, beacon.radius * (1.0F - progress));
        drawGroundRing(consumer, mat, cx, cy + 0.02F, cz, Math.max(0.2F, innerR - 0.16F), innerR, 32, 1.0F, 0.80F, 0.25F, baseAlpha * 0.85F);

        // Vertical orbital targeting laser beam
        Vec3 bot = new Vec3(beacon.x, beacon.y, beacon.z);
        Vec3 top = bot.add(0.0D, 32.0D, 0.0D);
        float colW = (0.08F + 0.14F * progress) * pulse;
        drawCrossedBeam(consumer, mat, bot, top, colW, r, g, b, baseAlpha * 0.55F);
        drawCrossedBeam(consumer, mat, bot, top, colW * 0.40F, 1.0F, 0.92F, 0.65F, baseAlpha * 0.80F);
    }

    private static void drawGroundRing(
            VertexConsumer consumer, Matrix4f mat, float cx, float y, float cz,
            float innerR, float outerR, int segs, float r, float g, float b, float alpha
    ) {
        for (int i = 0; i < segs; i++) {
            float t0 = (Mth.TWO_PI * i) / segs;
            float t1 = (Mth.TWO_PI * (i + 1)) / segs;
            float c0 = Mth.cos(t0), s0 = Mth.sin(t0);
            float c1 = Mth.cos(t1), s1 = Mth.sin(t1);
            consumer.addVertex(mat, cx + c0 * innerR, y, cz + s0 * innerR).setColor(r, g, b, alpha);
            consumer.addVertex(mat, cx + c1 * innerR, y, cz + s1 * innerR).setColor(r, g, b, alpha);
            consumer.addVertex(mat, cx + c1 * outerR, y, cz + s1 * outerR).setColor(r, g, b, alpha);
            consumer.addVertex(mat, cx + c0 * outerR, y, cz + s0 * outerR).setColor(r, g, b, alpha);
        }
    }

    private static void drawCrossedBeam(
            VertexConsumer consumer, Matrix4f mat, Vec3 start, Vec3 end,
            float halfWidth, float r, float g, float b, float a
    ) {
        Vec3 dir = end.subtract(start);
        if (dir.lengthSqr() < 1.0E-5D) {
            return;
        }
        Vec3 fwd = dir.normalize();
        Vec3 ref = Math.abs(fwd.y) > 0.92D ? new Vec3(1.0D, 0.0D, 0.0D) : new Vec3(0.0D, 1.0D, 0.0D);
        Vec3 side1 = fwd.cross(ref).normalize().scale(halfWidth);
        Vec3 side2 = fwd.cross(side1).normalize().scale(halfWidth);
        emitQuad(consumer, mat, start, end, side1, r, g, b, a);
        emitQuad(consumer, mat, start, end, side2, r, g, b, a);
    }

    private static void emitQuad(
            VertexConsumer consumer, Matrix4f mat, Vec3 start, Vec3 end, Vec3 offset,
            float r, float g, float b, float a
    ) {
        consumer.addVertex(mat, (float) (start.x - offset.x), (float) (start.y - offset.y), (float) (start.z - offset.z)).setColor(r, g, b, a);
        consumer.addVertex(mat, (float) (start.x + offset.x), (float) (start.y + offset.y), (float) (start.z + offset.z)).setColor(r, g, b, a);
        consumer.addVertex(mat, (float) (end.x + offset.x), (float) (end.y + offset.y), (float) (end.z + offset.z)).setColor(r, g, b, a);
        consumer.addVertex(mat, (float) (end.x - offset.x), (float) (end.y - offset.y), (float) (end.z - offset.z)).setColor(r, g, b, a);
    }

    private static final class BastionVfxRenderTypes extends RenderType {
        static final RenderType HOLO_BEAM = RenderType.create(
                "villagerwarfare_bastion_holo_beam",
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

        private BastionVfxRenderTypes() {
            super("", DefaultVertexFormat.POSITION_COLOR, VertexFormat.Mode.QUADS, 0, false, false, () -> {}, () -> {});
        }
    }

    private ClientBastionVfxRenderer() {
    }
}
