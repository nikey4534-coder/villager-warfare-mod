package com.villagerwarfare.client.renderer;

import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.villagerwarfare.network.S2CExplosionVfxPayload;
import com.villagerwarfare.registry.ModParticles;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import net.neoforged.neoforge.client.event.ViewportEvent;
import org.joml.Matrix4f;

/**
 * Renders high-impact 3D volumetric explosion VFX (fireball core, expanding pressure dome,
 * double ground shockwave rings, blinding core flash pillar, rising mushroom smoke plumes,
 * 3D crater debris, and distance-attenuated camera shake) visible up to 160 blocks away.
 * Uses COLOR_WRITE (depth write OFF) in AFTER_BLOCK_ENTITIES so units inside never vanish.
 */
public final class ClientExplosionVfxRenderer {
    private static final int MAX_ACTIVE_EXPLOSIONS = 28;
    private static final List<ActiveExplosion> ACTIVE_EXPLOSIONS = new ArrayList<>();

    // Camera screen-shake state
    private static float shakeIntensity = 0.0F;
    private static float shakePhase = 0.0F;

    private static final class ActiveExplosion {
        final double x, y, z;
        final float radius;
        final byte styleId;
        final int durationTicks;
        int ageTicks = 0;

        ActiveExplosion(double x, double y, double z, float radius, byte styleId) {
            this.x = x;
            this.y = y;
            this.z = z;
            this.radius = Math.max(1.2F, radius);
            this.styleId = styleId;
            this.durationTicks = switch (styleId) {
                case S2CExplosionVfxPayload.STYLE_PULSE_SIEGE_SHOCK -> 24;
                case S2CExplosionVfxPayload.STYLE_HEAVY_ARTILLERY -> 20;
                default -> 14;
            };
        }
    }

    public static void handleExplosionPayload(S2CExplosionVfxPayload payload) {
        Minecraft mc = Minecraft.getInstance();
        ClientLevel level = mc.level;
        if (level == null) {
            return;
        }
        if (ACTIVE_EXPLOSIONS.size() >= MAX_ACTIVE_EXPLOSIONS) {
            ACTIVE_EXPLOSIONS.remove(0);
        }
        ActiveExplosion exp = new ActiveExplosion(
                payload.x(), payload.y(), payload.z(), payload.radius(), payload.styleId()
        );
        ACTIVE_EXPLOSIONS.add(exp);

        Vec3 center = new Vec3(payload.x(), payload.y(), payload.z());
        spawnDetonationParticles(level, center, exp.radius, exp.styleId);
        ClientDebrisManager.spawnExplosionDebris(level, center, exp.radius, exp.styleId);

        // Distance-attenuated camera shake for visceral impact feel
        if (mc.player != null) {
            double dist = mc.player.position().distanceTo(center);
            double maxShakeDist = Math.max(18.0D, exp.radius * 5.6D);
            if (dist < maxShakeDist) {
                float falloff = (float) Math.pow(1.0D - (dist / maxShakeDist), 1.65D);
                float basePower = switch (exp.styleId) {
                    case S2CExplosionVfxPayload.STYLE_PULSE_SIEGE_SHOCK -> 2.35F;
                    case S2CExplosionVfxPayload.STYLE_HEAVY_ARTILLERY -> 1.75F;
                    default -> 0.85F;
                };
                float impulse = basePower * falloff;
                shakeIntensity = Math.min(2.60F, Math.max(shakeIntensity, impulse) + impulse * 0.25F);
            }
        }
    }

    public static void onClientTick(ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        ClientLevel level = mc.level;
        if (level == null) {
            ACTIVE_EXPLOSIONS.clear();
            shakeIntensity = 0.0F;
            return;
        }
        if (mc.isPaused()) {
            return;
        }

        if (shakeIntensity > 0.01F) {
            shakeIntensity *= 0.78F;
            shakePhase += 1.85F;
            if (shakeIntensity < 0.015F) {
                shakeIntensity = 0.0F;
            }
        }

        if (ACTIVE_EXPLOSIONS.isEmpty()) {
            return;
        }
        Iterator<ActiveExplosion> it = ACTIVE_EXPLOSIONS.iterator();
        while (it.hasNext()) {
            ActiveExplosion exp = it.next();
            exp.ageTicks++;
            tickRisingPlumeParticles(level, exp);
            if (exp.ageTicks >= exp.durationTicks) {
                it.remove();
            }
        }
    }

    public static void onComputeCameraAngles(ViewportEvent.ComputeCameraAngles event) {
        if (shakeIntensity <= 0.015F) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc.isPaused() || mc.level == null) {
            return;
        }
        float pt = (float) event.getPartialTick();
        float t = shakePhase + pt * 1.85F;
        float mag = shakeIntensity * (1.0F - pt * 0.20F);
        event.setPitch(event.getPitch() + Mth.sin(t * 2.9F) * mag * 0.95F);
        event.setYaw(event.getYaw() + Mth.cos(t * 2.3F) * mag * 0.75F);
        event.setRoll(event.getRoll() + Mth.sin(t * 3.7F) * mag * 1.15F);
    }

    public static void onRenderLevelStage(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_BLOCK_ENTITIES || ACTIVE_EXPLOSIONS.isEmpty()) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) {
            return;
        }

        float partialTick = event.getPartialTick().getGameTimeDeltaPartialTick(false);
        PoseStack poseStack = event.getPoseStack();
        Vec3 camPos = event.getCamera().getPosition();
        MultiBufferSource.BufferSource bufferSource = mc.renderBuffers().bufferSource();

        poseStack.pushPose();
        poseStack.translate(-camPos.x, -camPos.y, -camPos.z);
        Matrix4f mat = poseStack.last().pose();

        // Pass 1: Translucent volumetric fireball & outer pressure dome (depth-write OFF)
        VertexConsumer shellConsumer = bufferSource.getBuffer(ExplosionRenderTypes.BLAST_SHELL);
        for (ActiveExplosion exp : ACTIVE_EXPLOSIONS) {
            renderBlastShells(exp, partialTick, mat, shellConsumer);
        }
        bufferSource.endBatch(ExplosionRenderTypes.BLAST_SHELL);

        // Pass 2: Additive blinding core flash, vertical shock pillar & double ground Mach rings
        VertexConsumer glowConsumer = bufferSource.getBuffer(ExplosionRenderTypes.BLAST_ADDITIVE);
        for (ActiveExplosion exp : ACTIVE_EXPLOSIONS) {
            renderAdditiveShockwaves(exp, partialTick, mat, glowConsumer);
        }
        bufferSource.endBatch(ExplosionRenderTypes.BLAST_ADDITIVE);

        poseStack.popPose();
    }

    // -------------------------------------------------------------------------
    // 3D Volumetric Geometry Rendering
    // -------------------------------------------------------------------------
    private static void renderBlastShells(
            ActiveExplosion exp,
            float partialTick,
            Matrix4f mat,
            VertexConsumer consumer
    ) {
        float age = exp.ageTicks + partialTick;
        float norm = Mth.clamp(age / exp.durationTicks, 0.0F, 1.0F);
        if (norm >= 1.0F) {
            return;
        }

        boolean pulseSiege = exp.styleId == S2CExplosionVfxPayload.STYLE_PULSE_SIEGE_SHOCK;
        boolean heavy = pulseSiege || exp.styleId == S2CExplosionVfxPayload.STYLE_HEAVY_ARTILLERY;
        float cx = (float) exp.x;
        float cy = (float) exp.y;
        float cz = (float) exp.z;

        // 1. Expanding fiery core hemisphere (white-hot -> bright orange-gold -> dark scorching crimson)
        float fireProgress = Mth.clamp(age / (exp.durationTicks * 0.72F), 0.0F, 1.0F);
        if (fireProgress < 1.0F) {
            float ease = 1.0F - (float) Math.pow(1.0F - fireProgress, 3.0D);
            float fireR = exp.radius * (pulseSiege ? 0.74F : (heavy ? 0.80F : 0.72F)) * (0.22F + 0.78F * ease);
            float fireAlpha = (1.0F - fireProgress * fireProgress) * (heavy ? 0.62F : 0.56F);

            float r = Mth.lerp(fireProgress, 1.00F, 0.88F);
            float g = Mth.lerp(fireProgress, 0.94F, 0.24F);
            float b = Mth.lerp(fireProgress, 0.68F, 0.04F);
            float riseY = cy + fireProgress * (heavy ? 1.15F : 0.45F);
            drawHemisphere(consumer, mat, cx, riseY, cz, fireR, 1.08F, 7, 24, r, g, b, fireAlpha);
        }

        // 2. Outer translucent shockwave pressure dome (cyan-emerald for 180mm Pulse Siege, golden heat wave for Heavy)
        float domeProgress = Mth.clamp(age / (exp.durationTicks * 0.65F), 0.0F, 1.0F);
        if (domeProgress < 1.0F && (heavy || exp.radius >= 2.8F)) {
            float ease = 1.0F - (float) Math.pow(1.0F - domeProgress, 3.2D);
            float domeR = exp.radius * (pulseSiege ? 1.24F : (heavy ? 1.15F : 1.02F)) * (0.18F + 0.82F * ease);
            float domeAlpha = (1.0F - domeProgress) * (1.0F - domeProgress) * (pulseSiege ? 0.42F : (heavy ? 0.26F : 0.18F));

            float r = pulseSiege ? 0.20F : 1.00F;
            float g = pulseSiege ? 1.00F : 0.72F;
            float b = pulseSiege ? 0.76F : 0.34F;
            drawHemisphere(consumer, mat, cx, cy + 0.04F, cz, domeR, pulseSiege ? 0.92F : 0.85F, 8, 28, r, g, b, domeAlpha);
        }
    }

    private static void renderAdditiveShockwaves(
            ActiveExplosion exp,
            float partialTick,
            Matrix4f mat,
            VertexConsumer consumer
    ) {
        float age = exp.ageTicks + partialTick;
        float norm = Mth.clamp(age / exp.durationTicks, 0.0F, 1.0F);
        if (norm >= 1.0F) {
            return;
        }

        boolean pulseSiege = exp.styleId == S2CExplosionVfxPayload.STYLE_PULSE_SIEGE_SHOCK;
        boolean heavy = pulseSiege || exp.styleId == S2CExplosionVfxPayload.STYLE_HEAVY_ARTILLERY;
        float cx = (float) exp.x;
        float cy = (float) exp.y;
        float cz = (float) exp.z;

        // 1. Instant blinding core flash sphere + vertical shock flash pillar (0..6 ticks)
        float flashLen = pulseSiege ? 6.5F : (heavy ? 5.0F : 3.5F);
        if (age < flashLen) {
            float f = age / flashLen;
            float alpha = (1.0F - f) * (1.0F - f);
            float coreR = exp.radius * (pulseSiege ? 0.46F : 0.36F) * (0.35F + 0.90F * f);
            float fr = pulseSiege ? 0.76F : 1.00F;
            float fg = 1.00F;
            float fb = pulseSiege ? 0.94F : 0.82F;
            drawHemisphere(consumer, mat, cx, cy + 0.15F, cz, coreR, 1.15F, 5, 16, fr, fg, fb, alpha * 0.85F);

            if (heavy) {
                float pillarH = exp.radius * (pulseSiege ? 2.4F : 1.7F) * (0.4F + 0.6F * f);
                float halfW = exp.radius * (pulseSiege ? 0.24F : 0.16F) * (1.0F - f * 0.65F);
                Vec3 bot = new Vec3(cx, cy, cz);
                Vec3 top = new Vec3(cx, cy + pillarH, cz);
                drawCrossedBeam(consumer, mat, bot, top, halfW,
                        pulseSiege ? 0.22F : 1.00F,
                        pulseSiege ? 1.00F : 0.78F,
                        pulseSiege ? 0.78F : 0.32F,
                        alpha * 0.62F);
                drawCrossedBeam(consumer, mat, bot, top, halfW * 0.42F, 1.0F, 1.0F, 1.0F, alpha * 0.80F);
            }
        }

        // 2. Primary fast ground Mach shockwave ring (races out to 1.48x radius!)
        float ring1Prog = Mth.clamp(age / (exp.durationTicks * 0.58F), 0.0F, 1.0F);
        if (ring1Prog < 1.0F) {
            float ease = 1.0F - (float) Math.pow(1.0F - ring1Prog, 2.8D);
            float outerR = exp.radius * (pulseSiege ? 1.50F : (heavy ? 1.38F : 1.20F)) * (0.12F + 0.88F * ease);
            float bandW = Math.max(0.28F, exp.radius * (pulseSiege ? 0.16F : 0.12F) * (1.0F - ring1Prog * 0.55F));
            float innerR = Math.max(0.05F, outerR - bandW);
            float alpha = (1.0F - ring1Prog) * (1.0F - ring1Prog) * (pulseSiege ? 0.92F : 0.78F);

            float r = pulseSiege ? 0.28F : 1.00F;
            float g = pulseSiege ? 1.00F : 0.84F;
            float b = pulseSiege ? 0.80F : 0.42F;
            drawGroundRing(consumer, mat, cx, cy + 0.14F, cz, innerR, outerR, 40, r, g, b, alpha);
            // Bright leading edge filament
            drawGroundRing(consumer, mat, cx, cy + 0.18F, cz, Math.max(0.05F, outerR - bandW * 0.28F), outerR, 40,
                    1.0F, 1.0F, 1.0F, alpha * 0.72F);
        }

        // 3. Secondary warm thermal shock ring & elevated pulse halo (for heavy / 180mm Pulse Siege)
        if (heavy) {
            float ring2Prog = Mth.clamp((age - 1.5F) / (exp.durationTicks * 0.72F), 0.0F, 1.0F);
            if (age > 1.5F && ring2Prog < 1.0F) {
                float ease = 1.0F - (float) Math.pow(1.0F - ring2Prog, 2.4D);
                float outerR = exp.radius * 1.12F * (0.18F + 0.82F * ease);
                float bandW = Math.max(0.32F, exp.radius * 0.14F * (1.0F - ring2Prog * 0.45F));
                float alpha = (1.0F - ring2Prog) * (1.0F - ring2Prog) * 0.65F;
                drawGroundRing(consumer, mat, cx, cy + 0.24F, cz, Math.max(0.05F, outerR - bandW), outerR, 36,
                        1.00F, 0.58F, 0.14F, alpha);

                if (pulseSiege) {
                    // Rising cyan-emerald energy ring lifting into the air
                    float liftY = cy + 0.35F + ease * (exp.radius * 0.55F);
                    float airR = exp.radius * 0.88F * (0.25F + 0.75F * ease);
                    drawGroundRing(consumer, mat, cx, liftY, cz, Math.max(0.05F, airR - 0.35F), airR, 32,
                            0.20F, 1.00F, 0.74F, alpha * 0.75F);
                }
            }
        }
    }

    // -------------------------------------------------------------------------
    // Client-Side Multi-Wave Particle Choreography (160-block range!)
    // -------------------------------------------------------------------------
    private static void spawnDetonationParticles(ClientLevel level, Vec3 center, float radius, byte styleId) {
        RandomSource rng = level.random;
        boolean pulseSiege = styleId == S2CExplosionVfxPayload.STYLE_PULSE_SIEGE_SHOCK;
        boolean heavy = pulseSiege || styleId == S2CExplosionVfxPayload.STYLE_HEAVY_ARTILLERY;

        // 1. Iconic explosion blast emitters around core
        level.addParticle(ParticleTypes.EXPLOSION_EMITTER, true, center.x, center.y + 0.5D, center.z, 0.0D, 0.0D, 0.0D);
        if (heavy) {
            int extraEmitters = pulseSiege ? 3 : 2;
            double spread = Math.min(2.6D, radius * 0.32D);
            for (int i = 0; i < extraEmitters; i++) {
                double a = (Math.PI * 2.0D * i) / extraEmitters + rng.nextDouble() * 0.6D;
                level.addParticle(ParticleTypes.EXPLOSION_EMITTER, true,
                        center.x + Math.cos(a) * spread,
                        center.y + 0.8D + rng.nextDouble() * 1.4D,
                        center.z + Math.sin(a) * spread,
                        0.0D, 0.0D, 0.0D);
            }
        }

        // 2. 360-degree high-speed ground shockwave dust & smoke ring
        int ringCount = pulseSiege ? 36 : (heavy ? 26 : 16);
        double ringSpeed = pulseSiege ? 0.52D : (heavy ? 0.42D : 0.28D);
        for (int i = 0; i < ringCount; i++) {
            double ang = (Math.PI * 2.0D * i) / ringCount + (rng.nextDouble() - 0.5D) * 0.12D;
            double vx = Math.cos(ang) * ringSpeed * (0.80D + rng.nextDouble() * 0.40D);
            double vz = Math.sin(ang) * ringSpeed * (0.80D + rng.nextDouble() * 0.40D);
            double px = center.x + Math.cos(ang) * (radius * 0.16D);
            double pz = center.z + Math.sin(ang) * (radius * 0.16D);

            level.addParticle(ModParticles.VOXEL_SMOKE.get(), true, px, center.y + 0.22D, pz, vx * 1.35D, 0.06D + rng.nextDouble() * 0.06D, vz * 1.35D);
            if (i % 2 == 0) {
                level.addParticle(ParticleTypes.POOF, true, px, center.y + 0.18D, pz, vx, 0.04D, vz);
            }
            if (pulseSiege && i % 2 == 0) {
                level.addParticle(ParticleTypes.SOUL_FIRE_FLAME, true, px, center.y + 0.32D, pz, vx * 1.15D, 0.14D + rng.nextDouble() * 0.16D, vz * 1.15D);
            }
        }

        // 3. Blazing core flames, glowing lava embers & cyan pulse sparks
        int flameCount = pulseSiege ? 32 : (heavy ? 24 : 14);
        for (int i = 0; i < flameCount; i++) {
            double ang = rng.nextDouble() * Math.PI * 2.0D;
            double spd = (0.14D + rng.nextDouble() * 0.34D) * (heavy ? 1.35D : 0.90D);
            double vy = (0.12D + rng.nextDouble() * 0.42D) * (heavy ? 1.40D : 0.90D);
            level.addParticle(ParticleTypes.FLAME, true,
                    center.x + (rng.nextDouble() - 0.5D) * 0.9D,
                    center.y + 0.35D + rng.nextDouble() * 0.5D,
                    center.z + (rng.nextDouble() - 0.5D) * 0.9D,
                    Math.cos(ang) * spd, vy, Math.sin(ang) * spd);
            if (i % 3 == 0) {
                level.addParticle(ParticleTypes.LAVA, true, center.x, center.y + 0.45D, center.z, 0.0D, 0.0D, 0.0D);
            }
            if (pulseSiege && i % 2 == 0) {
                level.addParticle(ParticleTypes.END_ROD, true,
                        center.x, center.y + 0.55D, center.z,
                        Math.cos(ang) * spd * 1.5D, vy * 1.25D, Math.sin(ang) * spd * 1.5D);
            }
        }

        // 4. Ground-sampled dirt/stone fountain & voxel debris
        BlockPos groundPos = BlockPos.containing(center.x, center.y - 0.65D, center.z);
        BlockState groundState = level.getBlockState(groundPos);
        BlockParticleOption blockOpt = !groundState.isAir() ? new BlockParticleOption(ParticleTypes.BLOCK, groundState) : null;
        int debrisCount = pulseSiege ? 32 : (heavy ? 24 : 14);
        for (int i = 0; i < debrisCount; i++) {
            double ang = rng.nextDouble() * Math.PI * 2.0D;
            double h = (0.14D + rng.nextDouble() * 0.32D) * (heavy ? 1.30D : 0.85D);
            double vy = (0.28D + rng.nextDouble() * 0.48D) * (heavy ? 1.25D : 0.85D);
            level.addParticle(ModParticles.VOXEL_DEBRIS.get(), true,
                    center.x, center.y + 0.25D, center.z,
                    Math.cos(ang) * h, vy, Math.sin(ang) * h);
            if (blockOpt != null && i % 2 == 0) {
                level.addParticle(blockOpt, true,
                        center.x + (rng.nextDouble() - 0.5D) * 1.2D,
                        center.y + 0.25D,
                        center.z + (rng.nextDouble() - 0.5D) * 1.2D,
                        Math.cos(ang) * h * 0.9D, vy * 1.15D, Math.sin(ang) * h * 0.9D);
            }
        }
    }

    private static void tickRisingPlumeParticles(ClientLevel level, ActiveExplosion exp) {
        boolean pulseSiege = exp.styleId == S2CExplosionVfxPayload.STYLE_PULSE_SIEGE_SHOCK;
        boolean heavy = pulseSiege || exp.styleId == S2CExplosionVfxPayload.STYLE_HEAVY_ARTILLERY;
        int maxPlumeTick = pulseSiege ? 14 : (heavy ? 10 : 5);
        if (exp.ageTicks > maxPlumeTick) {
            return;
        }

        RandomSource rng = level.random;
        float progress = exp.ageTicks / (float) maxPlumeTick;
        double stemY = exp.y + 0.6D + progress * (pulseSiege ? 7.2D : (heavy ? 5.5D : 2.6D));

        // Central rising dark smoke column
        int stemCount = heavy ? 3 : 2;
        for (int i = 0; i < stemCount; i++) {
            double rSpread = (heavy ? 0.95D : 0.45D) * (0.4D + progress * 0.8D);
            double ox = (rng.nextDouble() - 0.5D) * rSpread * 2.0D;
            double oz = (rng.nextDouble() - 0.5D) * rSpread * 2.0D;
            level.addParticle(
                    heavy ? ParticleTypes.CAMPFIRE_SIGNAL_SMOKE : ParticleTypes.CAMPFIRE_COSY_SMOKE,
                    true,
                    exp.x + ox, stemY, exp.z + oz,
                    ox * 0.04D, 0.14D + rng.nextDouble() * 0.08D, oz * 0.04D
            );
            if (exp.ageTicks <= maxPlumeTick / 2) {
                level.addParticle(ParticleTypes.LARGE_SMOKE, true,
                        exp.x + ox * 1.3D, exp.y + 0.5D + progress * 2.5D, exp.z + oz * 1.3D,
                        ox * 0.08D, 0.12D, oz * 0.08D);
            }
        }

        // Billowing mushroom cap at peak of heavy / 180mm Pulse Siege plumes
        if (heavy && exp.ageTicks >= maxPlumeTick - 4) {
            int capPts = pulseSiege ? 8 : 5;
            double capR = exp.radius * (pulseSiege ? 0.36D : 0.28D);
            for (int i = 0; i < capPts; i++) {
                double ang = (Math.PI * 2.0D * i) / capPts + rng.nextDouble() * 0.4D;
                double px = exp.x + Math.cos(ang) * capR;
                double pz = exp.z + Math.sin(ang) * capR;
                level.addParticle(ParticleTypes.CAMPFIRE_COSY_SMOKE, true,
                        px, stemY + 0.4D, pz,
                        Math.cos(ang) * 0.12D, 0.05D, Math.sin(ang) * 0.12D);
                if (exp.ageTicks == maxPlumeTick - 4) {
                    level.addParticle(pulseSiege ? ParticleTypes.SOUL_FIRE_FLAME : ParticleTypes.FLAME, true,
                            px, stemY, pz,
                            Math.cos(ang) * 0.08D, 0.06D, Math.sin(ang) * 0.08D);
                }
            }
        }
    }

    // -------------------------------------------------------------------------
    // Primitive Geometry Helpers
    // -------------------------------------------------------------------------
    private static void drawHemisphere(
            VertexConsumer consumer, Matrix4f mat,
            float cx, float cy, float cz,
            float radius, float yScale,
            int latBands, int lonSegs,
            float r, float g, float b, float alpha
    ) {
        if (alpha <= 0.01F || radius <= 0.05F) {
            return;
        }
        for (int band = 0; band < latBands; band++) {
            float phi0 = (Mth.HALF_PI * band) / latBands;
            float phi1 = (Mth.HALF_PI * (band + 1)) / latBands;
            float y0 = cy + Mth.sin(phi0) * radius * yScale;
            float y1 = cy + Mth.sin(phi1) * radius * yScale;
            float r0 = Mth.cos(phi0) * radius;
            float r1 = Mth.cos(phi1) * radius;
            float fade0 = 1.0F - (band / (float) latBands) * 0.42F;
            float fade1 = 1.0F - ((band + 1) / (float) latBands) * 0.42F;

            for (int seg = 0; seg < lonSegs; seg++) {
                float t0 = (Mth.TWO_PI * seg) / lonSegs;
                float t1 = (Mth.TWO_PI * (seg + 1)) / lonSegs;
                float c0 = Mth.cos(t0), s0 = Mth.sin(t0);
                float c1 = Mth.cos(t1), s1 = Mth.sin(t1);
                consumer.addVertex(mat, cx + c0 * r0, y0, cz + s0 * r0).setColor(r, g, b, alpha * fade0);
                consumer.addVertex(mat, cx + c1 * r0, y0, cz + s1 * r0).setColor(r, g, b, alpha * fade0);
                consumer.addVertex(mat, cx + c1 * r1, y1, cz + s1 * r1).setColor(r, g, b, alpha * fade1);
                consumer.addVertex(mat, cx + c0 * r1, y1, cz + s0 * r1).setColor(r, g, b, alpha * fade1);
            }
        }
    }

    private static void drawGroundRing(
            VertexConsumer consumer, Matrix4f mat,
            float cx, float y, float cz,
            float innerR, float outerR, int segs,
            float r, float g, float b, float alpha
    ) {
        if (alpha <= 0.01F || outerR <= innerR) {
            return;
        }
        for (int i = 0; i < segs; i++) {
            float t0 = (Mth.TWO_PI * i) / segs;
            float t1 = (Mth.TWO_PI * (i + 1)) / segs;
            float c0 = Mth.cos(t0), s0 = Mth.sin(t0);
            float c1 = Mth.cos(t1), s1 = Mth.sin(t1);
            consumer.addVertex(mat, cx + c0 * innerR, y, cz + s0 * innerR).setColor(r, g, b, alpha * 0.35F);
            consumer.addVertex(mat, cx + c1 * innerR, y, cz + s1 * innerR).setColor(r, g, b, alpha * 0.35F);
            consumer.addVertex(mat, cx + c1 * outerR, y, cz + s1 * outerR).setColor(r, g, b, alpha);
            consumer.addVertex(mat, cx + c0 * outerR, y, cz + s0 * outerR).setColor(r, g, b, alpha);
        }
    }

    private static void drawCrossedBeam(
            VertexConsumer consumer, Matrix4f mat,
            Vec3 start, Vec3 end, float halfWidth,
            float r, float g, float b, float alpha
    ) {
        Vec3 dir = end.subtract(start);
        if (dir.lengthSqr() < 1.0E-5D || alpha <= 0.01F) {
            return;
        }
        Vec3 fwd = dir.normalize();
        Vec3 ref = Math.abs(fwd.y) > 0.92D ? new Vec3(1.0D, 0.0D, 0.0D) : new Vec3(0.0D, 1.0D, 0.0D);
        Vec3 side1 = fwd.cross(ref).normalize().scale(halfWidth);
        Vec3 side2 = fwd.cross(side1).normalize().scale(halfWidth);
        emitQuad(consumer, mat, start, end, side1, r, g, b, alpha);
        emitQuad(consumer, mat, start, end, side2, r, g, b, alpha);
    }

    private static void emitQuad(
            VertexConsumer consumer, Matrix4f mat,
            Vec3 start, Vec3 end, Vec3 offset,
            float r, float g, float b, float alpha
    ) {
        consumer.addVertex(mat, (float) (start.x - offset.x), (float) (start.y - offset.y), (float) (start.z - offset.z)).setColor(r, g, b, alpha);
        consumer.addVertex(mat, (float) (start.x + offset.x), (float) (start.y + offset.y), (float) (start.z + offset.z)).setColor(r, g, b, alpha);
        consumer.addVertex(mat, (float) (end.x + offset.x), (float) (end.y + offset.y), (float) (end.z + offset.z)).setColor(r, g, b, 0.0F);
        consumer.addVertex(mat, (float) (end.x - offset.x), (float) (end.y - offset.y), (float) (end.z - offset.z)).setColor(r, g, b, 0.0F);
    }

    private static final class ExplosionRenderTypes extends RenderType {
        static final RenderType BLAST_SHELL = RenderType.create(
                "villagerwarfare_explosion_shell",
                DefaultVertexFormat.POSITION_COLOR,
                VertexFormat.Mode.QUADS,
                2048,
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

        static final RenderType BLAST_ADDITIVE = RenderType.create(
                "villagerwarfare_explosion_additive",
                DefaultVertexFormat.POSITION_COLOR,
                VertexFormat.Mode.QUADS,
                2048,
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

        private ExplosionRenderTypes() {
            super("", DefaultVertexFormat.POSITION_COLOR, VertexFormat.Mode.QUADS, 0, false, false, () -> {}, () -> {});
        }
    }

    private ClientExplosionVfxRenderer() {
    }
}
