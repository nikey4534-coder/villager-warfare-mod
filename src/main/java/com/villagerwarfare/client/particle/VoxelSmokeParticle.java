package com.villagerwarfare.client.particle;

import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.particle.Particle;
import net.minecraft.client.particle.ParticleProvider;
import net.minecraft.client.particle.ParticleRenderType;
import net.minecraft.client.particle.SpriteSet;
import net.minecraft.client.particle.TextureSheetParticle;
import net.minecraft.core.particles.SimpleParticleType;

public class VoxelSmokeParticle extends TextureSheetParticle {
    private final boolean tracked;

    protected VoxelSmokeParticle(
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
        this.xd = vx * 0.45D + (this.random.nextDouble() - 0.5D) * 0.03D;
        this.yd = Math.max(0.02D, vy * 0.45D + 0.03D + this.random.nextDouble() * 0.03D);
        this.zd = vz * 0.45D + (this.random.nextDouble() - 0.5D) * 0.03D;
        this.quadSize = 0.14F + this.random.nextFloat() * 0.12F;
        this.lifetime = 14 + this.random.nextInt(10);
        float shade = 0.86F + this.random.nextFloat() * 0.14F;
        this.rCol = shade;
        this.gCol = shade;
        this.bCol = shade;
        this.alpha = 0.85F;
        this.gravity = -0.02F;
        this.hasPhysics = false;
    }

    @Override
    public void tick() {
        super.tick();
        float progress = (float) this.age / (float) Math.max(1, this.lifetime);
        this.quadSize += 0.008F;
        this.alpha = Math.max(0.0F, 0.85F * (1.0F - progress));
        this.xd *= 0.92D;
        this.zd *= 0.92D;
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
            return new VoxelSmokeParticle(level, x, y, z, vx, vy, vz, this.sprites);
        }
    }
}
