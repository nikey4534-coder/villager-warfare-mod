package com.villagerwarfare.registry;

import com.villagerwarfare.VillagerWarfareMod;
import net.minecraft.core.registries.Registries;
import net.minecraft.sounds.SoundEvent;
import net.neoforged.neoforge.registries.DeferredRegister;

public final class ModSounds {
    public static final DeferredRegister<SoundEvent> SOUNDS =
            DeferredRegister.create(Registries.SOUND_EVENT, VillagerWarfareMod.MOD_ID);

    private ModSounds() {
    }
}
