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

    public static final DeferredHolder<SoundEvent, SoundEvent> MECH_GATLING_SPINUP =
            registerVariable("entity.mech.gatling_spinup");
    public static final DeferredHolder<SoundEvent, SoundEvent> MECH_GATLING_SPIN_HOLD =
            registerVariable("entity.mech.gatling_spin_hold");
    public static final DeferredHolder<SoundEvent, SoundEvent> MECH_GATLING_IGNITION =
            registerVariable("entity.mech.gatling_ignition");
    public static final DeferredHolder<SoundEvent, SoundEvent> MECH_GATLING_FIRE =
            registerVariable("entity.mech.gatling_fire");
    public static final DeferredHolder<SoundEvent, SoundEvent> MECH_GATLING_SPINDOWN =
            registerVariable("entity.mech.gatling_spindown");

    private static DeferredHolder<SoundEvent, SoundEvent> registerVariable(String name) {
        return SOUNDS.register(name, () -> SoundEvent.createVariableRangeEvent(VillagerWarfareMod.id(name)));
    }

    private ModSounds() {
    }
}
