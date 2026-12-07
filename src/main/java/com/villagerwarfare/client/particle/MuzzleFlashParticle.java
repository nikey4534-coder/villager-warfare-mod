package com.villagerwarfare.client.particle;

import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.particle.Particle;
import net.minecraft.client.particle.ParticleProvider;
import net.minecraft.client.particle.ParticleRenderType;
import net.minecraft.client.particle.SpriteSet;
import net.minecraft.client.particle.TextureSheetParticle;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.core.particles.SimpleParticleType;

public class MuzzleFlashParticle extends TextureSheetParticle {
    private final boolean tracked;

    protected MuzzleFlashParticle(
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
        this.xd = vx * 0.08D;
        this.yd = vy * 0.08D;
        this.zd = vz * 0.08D;
        this.quadSize = 0.28F + this.random.nextFloat() * 0.14F;
        this.lifetime = 2 + this.random.nextInt(2);
        this.rCol = 1.0F;
        this.gCol = 0.92F;
        this.bCol = 0.55F;
        this.alpha = 1.0F;
        this.roll = this.random.nextFloat() * (float) Math.PI;
        this.oRoll = this.roll;
        this.hasPhysics = false;
    }

    @Override
    public void tick() {
        super.tick();
        this.quadSize *= 0.78F;
        this.alpha *= 0.72F;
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
            return new MuzzleFlashParticle(level, x, y, z, vx, vy, vz, this.sprites);
        }
    }
}
