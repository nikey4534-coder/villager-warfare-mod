package com.villagerwarfare.registry;

import com.villagerwarfare.VillagerWarfareMod;
import com.villagerwarfare.item.AssaultRifleItem;
import com.villagerwarfare.item.BallisticRiotShieldItem;
import com.villagerwarfare.item.MilitaryStructureSpawnEggItem;
import com.villagerwarfare.item.TacticalBatonItem;
import com.villagerwarfare.item.attachment.AttachmentType;
import com.villagerwarfare.item.attachment.OpticStyle;
import com.villagerwarfare.item.attachment.WeaponAttachmentItem;
import com.villagerwarfare.item.mech.MechWeaponItem;
import com.villagerwarfare.item.mech.MechWeaponKind;
import com.villagerwarfare.world.PlacementSpec;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Rarity;
import net.neoforged.neoforge.common.DeferredSpawnEggItem;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;

public final class ModItems {
    public static final DeferredRegister.Items ITEMS = DeferredRegister.createItems(VillagerWarfareMod.MOD_ID);

    public static final DeferredItem<TacticalBatonItem> TACTICAL_BATON = ITEMS.register(
            "tactical_baton",
            () -> new TacticalBatonItem(new Item.Properties().stacksTo(1).rarity(Rarity.UNCOMMON))
    );

    public static final DeferredItem<AssaultRifleItem> ASSAULT_RIFLE = ITEMS.register(
            "assault_rifle",
            () -> new AssaultRifleItem(new Item.Properties().stacksTo(1).rarity(Rarity.RARE))
    );

    public static final DeferredItem<BallisticRiotShieldItem> RIOT_SHIELD = ITEMS.register(
            "riot_shield",
            () -> new BallisticRiotShieldItem(
                    new Item.Properties()
                            .stacksTo(1)
                            .rarity(Rarity.UNCOMMON)
                            .attributes(BallisticRiotShieldItem.createHeldAttributes())
            )
    );

    public static final DeferredItem<WeaponAttachmentItem> SUPPRESSOR = ITEMS.register(
            "suppressor",
            () -> new WeaponAttachmentItem(
                    AttachmentType.MUZZLE,
                    0,
                    true,
                    0.85F,
                    0.82F,
                    new Item.Properties().stacksTo(1).rarity(Rarity.UNCOMMON)
            )
    );

    public static final DeferredItem<WeaponAttachmentItem> RIFLE_EXTENDED_MAG = ITEMS.register(
            "rifle_extended_mag",
            () -> new WeaponAttachmentItem(
                    AttachmentType.MAGAZINE,
                    15,
                    false,
                    1.0F,
                    1.0F,
                    new Item.Properties().stacksTo(1).rarity(Rarity.UNCOMMON)
            )
    );

    public static final DeferredItem<WeaponAttachmentItem> HOLO_SIGHT = ITEMS.register(
            "holo_sight",
            () -> new WeaponAttachmentItem(
                    AttachmentType.OPTIC,
                    0,
                    false,
                    0.92F,
                    0.95F,
                    OpticStyle.HOLO_1X,
                    new Item.Properties().stacksTo(1).rarity(Rarity.UNCOMMON)
            )
    );

    public static final DeferredItem<WeaponAttachmentItem> TACTICAL_SCOPE_4X = ITEMS.register(
            "tactical_scope_4x",
            () -> new WeaponAttachmentItem(
                    AttachmentType.OPTIC,
                    0,
                    false,
                    0.78F,
                    0.90F,
                    OpticStyle.ACOG_4X,
                    new Item.Properties().stacksTo(1).rarity(Rarity.RARE)
            )
    );

    public static final DeferredItem<WeaponAttachmentItem> SNIPER_SCOPE_8X = ITEMS.register(
            "sniper_scope_8x",
            () -> new WeaponAttachmentItem(
                    AttachmentType.OPTIC,
                    0,
                    false,
                    0.65F,
                    0.88F,
                    OpticStyle.SNIPER_8X,
                    new Item.Properties().stacksTo(1).rarity(Rarity.RARE)
            )
    );

    public static final DeferredItem<MilitaryStructureSpawnEggItem> QUAD_MG_TURRET_SPAWN_EGG = ITEMS.register(
            "quad_mg_turret_spawn_egg",
            () -> new MilitaryStructureSpawnEggItem(
                    ModEntities.QUAD_MG_TURRET,
                    0xFFFFFF,
                    0xFFFFFF,
                    PlacementSpec.QUAD_MG_TURRET,
                    new Item.Properties()
            )
    );

    public static final DeferredItem<MilitaryStructureSpawnEggItem> CANNON_TURRET_SPAWN_EGG = ITEMS.register(
            "cannon_turret_spawn_egg",
            () -> new MilitaryStructureSpawnEggItem(
                    ModEntities.CANNON_TURRET,
                    0xFFFFFF,
                    0xFFFFFF,
                    PlacementSpec.CANNON_TURRET,
                    new Item.Properties()
            )
    );

    public static final DeferredItem<DeferredSpawnEggItem> SHOTGUN_VILLAGER_SPAWN_EGG = ITEMS.register(
            "shotgun_villager_spawn_egg",
            () -> new DeferredSpawnEggItem(ModEntities.SHOTGUN_VILLAGER, 0xFFFFFF, 0xFFFFFF, new Item.Properties())
    );

    public static final DeferredItem<DeferredSpawnEggItem> SHIELD_VILLAGER_SPAWN_EGG = ITEMS.register(
            "shield_villager_spawn_egg",
            () -> new DeferredSpawnEggItem(ModEntities.SHIELD_VILLAGER, 0xFFFFFF, 0xFFFFFF, new Item.Properties())
    );

    public static final DeferredItem<DeferredSpawnEggItem> HEAVY_MECH_SPAWN_EGG = ITEMS.register(
            "heavy_mech_spawn_egg",
            () -> new DeferredSpawnEggItem(ModEntities.HEAVY_MECH, 0xFFFFFF, 0xFFFFFF, new Item.Properties())
    );

    public static final DeferredItem<DeferredSpawnEggItem> BASTION_MECH_SPAWN_EGG = ITEMS.register(
            "bastion_mech_spawn_egg",
            () -> new DeferredSpawnEggItem(ModEntities.BASTION_MECH, 0xFFFFFF, 0xFFFFFF, new Item.Properties())
    );

    public static final DeferredItem<DeferredSpawnEggItem> MAIN_BATTLE_TANK_SPAWN_EGG = ITEMS.register(
            "main_battle_tank_spawn_egg",
            () -> new DeferredSpawnEggItem(ModEntities.MAIN_BATTLE_TANK, 0xFFFFFF, 0xFFFFFF, new Item.Properties())
    );

    public static final DeferredItem<MechWeaponItem> MECH_ARM_GATLING = ITEMS.register(
            "mech_arm_gatling",
            () -> new MechWeaponItem(
                    MechWeaponKind.ARM_GATLING,
                    new Item.Properties().stacksTo(1).rarity(Rarity.RARE)
            )
    );

    public static final DeferredItem<MechWeaponItem> MECH_ARM_SHOTGUN = ITEMS.register(
            "mech_arm_shotgun",
            () -> new MechWeaponItem(
                    MechWeaponKind.ARM_SHOTGUN,
                    new Item.Properties().stacksTo(1).rarity(Rarity.RARE)
            )
    );

    public static final DeferredItem<MechWeaponItem> MECH_ARM_BURST_RIFLE = ITEMS.register(
            "mech_arm_burst_rifle",
            () -> new MechWeaponItem(
                    MechWeaponKind.ARM_BURST_RIFLE,
                    new Item.Properties().stacksTo(1).rarity(Rarity.RARE)
            )
    );

    public static final DeferredItem<MechWeaponItem> MECH_SHOULDER_MISSILE_POD = ITEMS.register(
            "mech_shoulder_missile_pod",
            () -> new MechWeaponItem(
                    MechWeaponKind.SHOULDER_MISSILE_POD,
                    new Item.Properties().stacksTo(1).rarity(Rarity.EPIC)
            )
    );

    public static final DeferredItem<MechWeaponItem> MECH_SHOULDER_HOWITZER = ITEMS.register(
            "mech_shoulder_howitzer",
            () -> new MechWeaponItem(
                    MechWeaponKind.SHOULDER_HOWITZER,
                    new Item.Properties().stacksTo(1).rarity(Rarity.EPIC)
            )
    );

    public static final DeferredItem<MechWeaponItem> MECH_SHOULDER_ANTI_MATERIEL = ITEMS.register(
            "mech_shoulder_anti_materiel",
            () -> new MechWeaponItem(
                    MechWeaponKind.SHOULDER_ANTI_MATERIEL,
                    new Item.Properties().stacksTo(1).rarity(Rarity.EPIC)
            )
    );

    public static final DeferredItem<MechWeaponItem> MECH_ARM_CHAINFIST = ITEMS.register(
            "mech_arm_chainfist",
            () -> new MechWeaponItem(
                    MechWeaponKind.ARM_CHAINFIST,
                    new Item.Properties().stacksTo(1).rarity(Rarity.RARE)
            )
    );

    public static final DeferredItem<MechWeaponItem> MECH_ARM_SEISMIC_HAMMER = ITEMS.register(
            "mech_arm_seismic_hammer",
            () -> new MechWeaponItem(
                    MechWeaponKind.ARM_SEISMIC_HAMMER,
                    new Item.Properties().stacksTo(1).rarity(Rarity.RARE)
            )
    );

    public static final DeferredItem<MechWeaponItem> MECH_ARM_PILE_BUNKER = ITEMS.register(
            "mech_arm_pile_bunker",
            () -> new MechWeaponItem(
                    MechWeaponKind.ARM_PILE_BUNKER,
                    new Item.Properties().stacksTo(1).rarity(Rarity.RARE)
            )
    );

    public static final DeferredItem<MechWeaponItem> MECH_SHOULDER_SHIELD_GENERATOR = ITEMS.register(
            "mech_shoulder_shield_generator",
            () -> new MechWeaponItem(
                    MechWeaponKind.SHOULDER_SHIELD_GENERATOR,
                    new Item.Properties().stacksTo(1).durability(MechWeaponItem.SHIELD_MAX_BATTERY).rarity(Rarity.EPIC)
            )
    );

    public static final DeferredItem<MechWeaponItem> MECH_BACK_RAILGUN = ITEMS.register(
            "mech_back_railgun",
            () -> new MechWeaponItem(
                    MechWeaponKind.BACK_RAILGUN,
                    new Item.Properties().stacksTo(1).rarity(Rarity.EPIC)
            )
    );

    public static final DeferredItem<MechWeaponItem> MECH_BACK_SIEGE_CANNON = ITEMS.register(
            "mech_back_siege_cannon",
            () -> new MechWeaponItem(
                    MechWeaponKind.BACK_SIEGE_CANNON,
                    new Item.Properties().stacksTo(1).rarity(Rarity.EPIC)
            )
    );

    public static final DeferredItem<MechWeaponItem> MECH_BACK_SATURATION_ROCKET = ITEMS.register(
            "mech_back_saturation_rocket",
            () -> new MechWeaponItem(
                    MechWeaponKind.BACK_SATURATION_ROCKET,
                    new Item.Properties().stacksTo(1).rarity(Rarity.EPIC)
            )
    );

    public static final DeferredItem<MechWeaponItem> MECH_BACK_BEACON_ARTILLERY = ITEMS.register(
            "mech_back_beacon_artillery",
            () -> new MechWeaponItem(
                    MechWeaponKind.BACK_BEACON_ARTILLERY,
                    new Item.Properties().stacksTo(1).rarity(Rarity.EPIC)
            )
    );

    private ModItems() {
    }
}
