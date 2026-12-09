package com.villagerwarfare.item.mech;

import com.villagerwarfare.combat.UnitTag;
import com.villagerwarfare.combat.WeaponDamageProfile;
import com.villagerwarfare.combat.WeaponDamageProfile.WeaponTrait;
import com.villagerwarfare.entity.projectile.ShellStats;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;

/**
 * Catalog of modular arm and left-shoulder weapon systems mountable on {@code HeavyMechEntity}.
 */
public enum MechWeaponKind {
    NONE((byte) 0, null, "none", 0.0D, 0.0D, false),
    ARM_GATLING((byte) 1, MechSlotType.ARM_WEAPON, "mech_arm_gatling", 44.0D, 32.0D, true),
    ARM_SHOTGUN((byte) 2, MechSlotType.ARM_WEAPON, "mech_arm_shotgun", 22.0D, 15.0D, true),
    ARM_BURST_RIFLE((byte) 3, MechSlotType.ARM_WEAPON, "mech_arm_burst_rifle", 42.0D, 30.0D, true),
    SHOULDER_MISSILE_POD((byte) 4, MechSlotType.SHOULDER_WEAPON, "mech_shoulder_missile_pod", 54.0D, 46.0D, false),
    SHOULDER_HOWITZER((byte) 5, MechSlotType.SHOULDER_WEAPON, "mech_shoulder_howitzer", 56.0D, 44.0D, false),
    SHOULDER_ANTI_MATERIEL((byte) 6, MechSlotType.SHOULDER_WEAPON, "mech_shoulder_anti_materiel", 60.0D, 48.0D, false),
    ARM_CHAINFIST((byte) 7, MechSlotType.ARM_WEAPON, "mech_arm_chainfist", 4.4D, 3.1D, false),
    ARM_SEISMIC_HAMMER((byte) 8, MechSlotType.ARM_WEAPON, "mech_arm_seismic_hammer", 4.2D, 3.0D, false),
    ARM_PILE_BUNKER((byte) 9, MechSlotType.ARM_WEAPON, "mech_arm_pile_bunker", 3.8D, 2.9D, false),
    SHOULDER_SHIELD_GENERATOR((byte) 10, MechSlotType.SHOULDER_WEAPON, "mech_shoulder_shield_generator", 5.0D, 0.0D, false),
    BACK_RAILGUN((byte) 11, MechSlotType.BACK_DEPLOY_WEAPON, "mech_back_railgun", 78.0D, 58.0D, true),
    BACK_SIEGE_CANNON((byte) 12, MechSlotType.BACK_DEPLOY_WEAPON, "mech_back_siege_cannon", 76.0D, 56.0D, true),
    BACK_SATURATION_ROCKET((byte) 13, MechSlotType.BACK_DEPLOY_WEAPON, "mech_back_saturation_rocket", 68.0D, 48.0D, true),
    BACK_BEACON_ARTILLERY((byte) 14, MechSlotType.BACK_DEPLOY_WEAPON, "mech_back_beacon_artillery", 80.0D, 60.0D, true);

    public static final WeaponDamageProfile CHAINFIST_DAMAGE_PROFILE = WeaponDamageProfile.builder()
            .melee()
            .trait(WeaponTrait.ANTI_LIGHT)
            .trait(WeaponTrait.ANTI_ARMORED)
            .bonus(UnitTag.LIGHT, 1.50F)
            .bonus(UnitTag.BIOLOGICAL, 1.50F)
            .bonus(UnitTag.INFANTRY, 1.50F)
            .bonus(UnitTag.ARMORED, 1.20F)
            .build();

    public static final WeaponDamageProfile SEISMIC_HAMMER_DAMAGE_PROFILE = WeaponDamageProfile.builder()
            .melee()
            .trait(WeaponTrait.ANTI_ARMORED)
            .trait(WeaponTrait.ANTI_STRUCTURE)
            .bonus(UnitTag.STRUCTURE, 1.65F)
            .bonus(UnitTag.ARMORED, 1.55F)
            .build();

    public static final WeaponDamageProfile PILE_BUNKER_DAMAGE_PROFILE = WeaponDamageProfile.builder()
            .melee()
            .trait(WeaponTrait.ANTI_ARMORED)
            .trait(WeaponTrait.ANTI_SHIELDED)
            .bonus(UnitTag.MASSIVE, 1.55F)
            .bonus(UnitTag.ARMORED, 1.50F)
            .bonus(UnitTag.SHIELDED, 1.50F)
            .build();

    private static final MechWeaponKind[] BY_ID = values();

    private final byte id;
    @Nullable
    private final MechSlotType slotType;
    private final String itemId;
    private final double effectiveRange;
    private final double preferredRange;
    private final boolean ranged;

    MechWeaponKind(
            byte id,
            @Nullable MechSlotType slotType,
            String itemId,
            double effectiveRange,
            double preferredRange,
            boolean ranged
    ) {
        this.id = id;
        this.slotType = slotType;
        this.itemId = itemId;
        this.effectiveRange = effectiveRange;
        this.preferredRange = preferredRange;
        this.ranged = ranged;
    }

    public byte id() {
        return this.id;
    }

    @Nullable
    public MechSlotType slotType() {
        return this.slotType;
    }

    public String itemId() {
        return this.itemId;
    }

    public double effectiveRange() {
        return this.effectiveRange;
    }

    public double preferredRange() {
        return this.preferredRange;
    }

    public boolean isRanged() {
        return this.ranged;
    }

    public boolean isArmWeapon() {
        return this.slotType == MechSlotType.ARM_WEAPON;
    }

    public boolean isShoulderWeapon() {
        return this.slotType == MechSlotType.SHOULDER_WEAPON;
    }

    public boolean isRangedArmWeapon() {
        return this.isArmWeapon() && this.ranged;
    }

    public boolean isMeleeArmWeapon() {
        return this.isArmWeapon() && !this.ranged;
    }

    public boolean isHeavyMeleeWeapon() {
        return this == ARM_SEISMIC_HAMMER || this == ARM_PILE_BUNKER;
    }

    public boolean isOffensiveShoulderWeapon() {
        return this.isShoulderWeapon() && this != SHOULDER_SHIELD_GENERATOR;
    }

    public boolean isShieldGenerator() {
        return this == SHOULDER_SHIELD_GENERATOR;
    }

    public boolean isBackDeployWeapon() {
        return this.slotType == MechSlotType.BACK_DEPLOY_WEAPON;
    }

    @Nullable
    public WeaponDamageProfile weaponDamageProfile() {
        return switch (this) {
            case ARM_CHAINFIST -> CHAINFIST_DAMAGE_PROFILE;
            case ARM_SEISMIC_HAMMER -> SEISMIC_HAMMER_DAMAGE_PROFILE;
            case ARM_PILE_BUNKER -> PILE_BUNKER_DAMAGE_PROFILE;
            default -> {
                ShellStats stats = this.primaryShellStats();
                yield stats != null ? stats.damageProfile() : null;
            }
        };
    }

    public String shortNameKey() {
        return "mech_weapon.villagerwarfare." + this.itemId + ".short";
    }

    public String statsKey() {
        return "mech_weapon.villagerwarfare." + this.itemId + ".stats";
    }

    public String roleKey() {
        return "mech_weapon.villagerwarfare." + this.itemId + ".role";
    }

    public static MechWeaponKind byId(byte id) {
        if (id >= 0 && id < BY_ID.length) {
            return BY_ID[id];
        }
        return NONE;
    }

    public static MechWeaponKind fromItemStack(ItemStack stack) {
        if (!stack.isEmpty() && stack.getItem() instanceof MechWeaponItem weaponItem) {
            return weaponItem.getWeaponKind();
        }
        return NONE;
    }

    @Nullable
    public ShellStats primaryShellStats() {
        return switch (this) {
            case ARM_GATLING -> ShellStats.HEAVY_MECH_GATLING_ROUND;
            case ARM_SHOTGUN -> ShellStats.MECH_HEAVY_SHOTGUN_PELLET;
            case ARM_BURST_RIFLE -> ShellStats.MECH_BURST_RIFLE_ROUND;
            case SHOULDER_MISSILE_POD -> ShellStats.HEAVY_MECH_MISSILE;
            case SHOULDER_HOWITZER -> ShellStats.MECH_SHOULDER_HOWITZER_SHELL;
            case SHOULDER_ANTI_MATERIEL -> ShellStats.MECH_ANTI_MATERIEL_ROUND;
            case BACK_RAILGUN -> ShellStats.BASTION_RAILGUN_BEAM;
            case BACK_SIEGE_CANNON -> ShellStats.BASTION_SIEGE_SHELL;
            case BACK_SATURATION_ROCKET -> ShellStats.BASTION_SATURATION_ROCKET;
            case BACK_BEACON_ARTILLERY -> ShellStats.BASTION_BEACON_STRIKE;
            case NONE, ARM_CHAINFIST, ARM_SEISMIC_HAMMER, ARM_PILE_BUNKER, SHOULDER_SHIELD_GENERATOR -> null;
        };
    }
}
