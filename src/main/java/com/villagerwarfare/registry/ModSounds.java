package com.villagerwarfare.registry;

import com.villagerwarfare.VillagerWarfareMod;
import net.minecraft.core.registries.Registries;
import net.minecraft.sounds.SoundEvent;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

public final class ModSounds {
    public static final DeferredRegister<SoundEvent> SOUNDS =
            DeferredRegister.create(Registries.SOUND_EVENT, VillagerWarfareMod.MOD_ID);

    public static final DeferredHolder<SoundEvent, SoundEvent> HEAVY_MECH_CHAINFIST_SWEEP =
            registerVariable("entity.heavy_mech.chainfist_sweep");
    public static final DeferredHolder<SoundEvent, SoundEvent> HEAVY_MECH_CHAINFIST_BITE =
            registerVariable("entity.heavy_mech.chainfist_bite");
    public static final DeferredHolder<SoundEvent, SoundEvent> HEAVY_MECH_CHAINFIST_SAW =
            registerVariable("entity.heavy_mech.chainfist_saw");
    public static final DeferredHolder<SoundEvent, SoundEvent> HEAVY_MECH_CHAINFIST_WINDDOWN =
            registerVariable("entity.heavy_mech.chainfist_winddown");
    public static final DeferredHolder<SoundEvent, SoundEvent> HEAVY_MECH_CHAINFIST_REV =
            registerVariable("entity.heavy_mech.chainfist_rev");

    private static DeferredHolder<SoundEvent, SoundEvent> registerVariable(String name) {
        return SOUNDS.register(name, () -> SoundEvent.createVariableRangeEvent(VillagerWarfareMod.id(name)));
    }

    private ModSounds() {
    }
}
