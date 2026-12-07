package com.villagerwarfare.registry;

import com.villagerwarfare.VillagerWarfareMod;
import java.util.function.Supplier;
import net.minecraft.core.particles.ParticleType;
import net.minecraft.core.particles.SimpleParticleType;
import net.minecraft.core.registries.Registries;
import net.neoforged.neoforge.registries.DeferredRegister;

public final class ModParticles {
    public static final DeferredRegister<ParticleType<?>> PARTICLES =
            DeferredRegister.create(Registries.PARTICLE_TYPE, VillagerWarfareMod.MOD_ID);

    public static final Supplier<SimpleParticleType> VOXEL_SMOKE = PARTICLES.register(
            "voxel_smoke",
            () -> new SimpleParticleType(false)
    );

    public static final Supplier<SimpleParticleType> MUZZLE_FLASH = PARTICLES.register(
            "muzzle_flash",
            () -> new SimpleParticleType(false)
    );

    public static final Supplier<SimpleParticleType> VOXEL_DEBRIS = PARTICLES.register(
            "voxel_debris",
            () -> new SimpleParticleType(false)
    );

    private ModParticles() {
    }
}
