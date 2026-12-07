package com.villagerwarfare.combat;

import com.villagerwarfare.network.S2CMachineDestructionPayload;
import com.villagerwarfare.registry.ModParticles;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Entity;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * Triggers non-biological mechanical destruction effects (detonation sound, explosion flash/smoke,
 * sparks, and S2C 3D scattered parts collapse) for turrets, tanks, mechs, and vessels.
 */
public final class MachineDestructionHelper {
    public static void triggerCollapse(
            ServerLevel level,
            Entity machine,
            float turretYaw,
            float turretPitch,
            byte profileId,
            float scale
    ) {
        double x = machine.getX();
        double y = machine.getY();
        double z = machine.getZ();
        double midY = y + machine.getBbHeight() * 0.52D;
        double spreadXZ = Math.max(0.4D, machine.getBbWidth() * 0.36D);
        double spreadY = Math.max(0.35D, machine.getBbHeight() * 0.30D);

        // Layered detonation + structural metal shatter audio
        level.playSound(
                null,
                x,
                midY,
                z,
                SoundEvents.GENERIC_EXPLODE.value(),
                SoundSource.HOSTILE,
                Math.min(4.0F, 1.8F + scale * 0.65F),
                0.76F + level.random.nextFloat() * 0.14F
        );
        level.playSound(
                null,
                x,
                midY,
                z,
                SoundEvents.ANVIL_DESTROY,
                SoundSource.HOSTILE,
                Math.min(3.0F, 1.15F + scale * 0.35F),
                0.62F + level.random.nextFloat() * 0.16F
        );
        level.playSound(
                null,
                x,
                midY,
                z,
                SoundEvents.IRON_GOLEM_DEATH,
                SoundSource.HOSTILE,
                0.85F,
                0.52F + level.random.nextFloat() * 0.1F
        );

        // Explosive voxel flash, billowing smoke, hot sparks & shrapnel
        int flashCount = Math.max(3, Math.round(3.5F * scale));
        int smokeCount = Math.min(40, Math.max(14, Math.round(16.0F * scale)));
        int debrisCount = Math.min(36, Math.max(12, Math.round(14.0F * scale)));
        int flameCount = Math.min(28, Math.max(10, Math.round(12.0F * scale)));

        level.sendParticles(ModParticles.MUZZLE_FLASH.get(), x, midY, z, flashCount, spreadXZ * 0.5D, spreadY * 0.5D, spreadXZ * 0.5D, 0.05D);
        level.sendParticles(ModParticles.VOXEL_SMOKE.get(), x, midY, z, smokeCount, spreadXZ, spreadY, spreadXZ, 0.11D);
        level.sendParticles(ModParticles.VOXEL_DEBRIS.get(), x, midY, z, debrisCount, spreadXZ, spreadY, spreadXZ, 0.26D);
        level.sendParticles(ParticleTypes.FLAME, x, midY, z, flameCount, spreadXZ * 0.65D, spreadY * 0.65D, spreadXZ * 0.65D, 0.16D);

        S2CMachineDestructionPayload payload = new S2CMachineDestructionPayload(
                x,
                y,
                z,
                turretYaw,
                turretPitch,
                profileId
        );
        PacketDistributor.sendToPlayersNear(level, null, x, midY, z, 128.0D, payload);
    }

    private MachineDestructionHelper() {
    }
}
