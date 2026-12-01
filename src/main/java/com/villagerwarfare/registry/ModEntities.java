package com.villagerwarfare.registry;

import com.villagerwarfare.VillagerWarfareMod;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.entity.EntityType;
import net.neoforged.neoforge.registries.DeferredRegister;

public final class ModEntities {
    public static final DeferredRegister<EntityType<?>> ENTITIES =
            DeferredRegister.create(Registries.ENTITY_TYPE, VillagerWarfareMod.MOD_ID);

    private ModEntities() {
    }
}
