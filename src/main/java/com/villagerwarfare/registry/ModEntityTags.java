package com.villagerwarfare.registry;

import com.villagerwarfare.combat.UnitTag;
import net.minecraft.tags.TagKey;
import net.minecraft.world.entity.EntityType;

/**
 * Entity type tag keys for Villager Warfare RTS unit classification and counter mechanics.
 */
public final class ModEntityTags {
    public static final TagKey<EntityType<?>> BIOLOGICAL = UnitTag.BIOLOGICAL.tagKey();
    public static final TagKey<EntityType<?>> MECHANICAL = UnitTag.MECHANICAL.tagKey();
    public static final TagKey<EntityType<?>> LIGHT = UnitTag.LIGHT.tagKey();
    public static final TagKey<EntityType<?>> ARMORED = UnitTag.ARMORED.tagKey();
    public static final TagKey<EntityType<?>> MASSIVE = UnitTag.MASSIVE.tagKey();
    public static final TagKey<EntityType<?>> INFANTRY = UnitTag.INFANTRY.tagKey();
    public static final TagKey<EntityType<?>> SHIELDED = UnitTag.SHIELDED.tagKey();
    public static final TagKey<EntityType<?>> MECH = UnitTag.MECH.tagKey();
    public static final TagKey<EntityType<?>> VEHICLE = UnitTag.VEHICLE.tagKey();
    public static final TagKey<EntityType<?>> NAVAL = UnitTag.NAVAL.tagKey();
    public static final TagKey<EntityType<?>> STRUCTURE = UnitTag.STRUCTURE.tagKey();
    public static final TagKey<EntityType<?>> GROUND = UnitTag.GROUND.tagKey();
    public static final TagKey<EntityType<?>> AIR = UnitTag.AIR.tagKey();

    private ModEntityTags() {
    }
}
