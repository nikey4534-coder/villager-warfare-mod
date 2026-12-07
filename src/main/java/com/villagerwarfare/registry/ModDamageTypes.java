package com.villagerwarfare.registry;

import com.villagerwarfare.VillagerWarfareMod;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageType;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.Nullable;

public final class ModDamageTypes {
    public static final ResourceKey<DamageType> RAPID_BALLISTIC = key("rapid_ballistic");
    public static final ResourceKey<DamageType> ARMOR_PIERCING = key("armor_piercing");
    public static final ResourceKey<DamageType> HIGH_EXPLOSIVE_SHELL = key("high_explosive_shell");
    public static final ResourceKey<DamageType> GUIDED_MISSILE = key("guided_missile");
    public static final ResourceKey<DamageType> MECH_CHAINSAW = key("mech_chainsaw");
    public static final ResourceKey<DamageType> SEISMIC_SLAM = key("seismic_slam");
    public static final ResourceKey<DamageType> MECH_PILE_BUNKER = key("mech_pile_bunker");
    public static final ResourceKey<DamageType> BLEEDING = key("bleeding");

    private static ResourceKey<DamageType> key(String name) {
        return ResourceKey.create(Registries.DAMAGE_TYPE, VillagerWarfareMod.id(name));
    }

    public static DamageSource source(
            Level level,
            ResourceKey<DamageType> damageTypeKey,
            @Nullable Entity directEntity,
            @Nullable Entity causingEntity
    ) {
        Holder<DamageType> holder = level.registryAccess()
                .lookupOrThrow(Registries.DAMAGE_TYPE)
                .getOrThrow(damageTypeKey);
        return new DamageSource(holder, directEntity, causingEntity);
    }

    private ModDamageTypes() {
    }
}
