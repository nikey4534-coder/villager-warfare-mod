package com.villagerwarfare.client.particle;

import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.particle.Particle;
import net.minecraft.client.particle.ParticleProvider;
import net.minecraft.client.particle.ParticleRenderType;
import net.minecraft.client.particle.SpriteSet;
import net.minecraft.client.particle.TextureSheetParticle;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.core.particles.SimpleParticleType;

/**
 * Cyan / blue / violet / white glowing voxel impact shards inspired by voxel military combat hits.
 */
public class VoxelDebrisParticle extends TextureSheetParticle {
    private static final int[] PALETTE = {
            0x66F2FF, // bright cyan
            0x4DA6FF, // electric blue
            0xB88CFF, // neon violet
            0xFFFFFF  // pure white spark
    };

    private final boolean tracked;

    protected VoxelDebrisParticle(
            ClientLevel level,
            double x,
            double y,
            double z,
            double vx,
            double vy,
            double vz,
            SpriteSet sprites
    ) {
        super(level, x, y, z, vx, vy, vz);
        this.tracked = CombatParticleLimiter.tryAcquire();
        this.pickSprite(sprites);
        if (!this.tracked) {
            this.lifetime = 0;
            this.remove();
            return;
        }
        this.xd = vx + (this.random.nextDouble() - 0.5D) * 0.24D;
        this.yd = Math.abs(vy) * 0.4D + 0.08D + this.random.nextDouble() * 0.16D;
        this.zd = vz + (this.random.nextDouble() - 0.5D) * 0.24D;
        this.quadSize = 0.065F + this.random.nextFloat() * 0.06F;
        this.lifetime = 8 + this.random.nextInt(7);
        this.gravity = 0.75F;
        this.hasPhysics = true;

        int rgb = PALETTE[this.random.nextInt(PALETTE.length)];
        this.rCol = ((rgb >> 16) & 0xFF) / 255.0F;
        this.gCol = ((rgb >> 8) & 0xFF) / 255.0F;
        this.bCol = (rgb & 0xFF) / 255.0F;
        this.alpha = 1.0F;
    }

    @Override
    public void tick() {
        super.tick();
        float progress = (float) this.age / (float) Math.max(1, this.lifetime);
        this.alpha = Math.max(0.0F, 1.0F - progress * progress);
    }

    @Override
    protected int getLightColor(float partialTick) {
        return LightTexture.FULL_BRIGHT;
    }

    @Override
    public void remove() {
        if (!this.removed && this.tracked) {
            CombatParticleLimiter.release();
        }
        super.remove();
    }

    @Override
    public ParticleRenderType getRenderType() {
        return ParticleRenderType.PARTICLE_SHEET_TRANSLUCENT;
    }

    public static class Provider implements ParticleProvider<SimpleParticleType> {
        private final SpriteSet sprites;

        public Provider(SpriteSet sprites) {
            this.sprites = sprites;
        }

        @Override
        public Particle createParticle(
                SimpleParticleType type,
                ClientLevel level,
                double x,
                double y,
                double z,
                double vx,
                double vy,
                double vz
        ) {
            return new VoxelDebrisParticle(level, x, y, z, vx, vy, vz, this.sprites);
        }
    }
}
