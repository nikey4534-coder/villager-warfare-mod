package com.villagerwarfare.item.mech;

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
    SHOULDER_ANTI_MATERIEL((byte) 6, MechSlotType.SHOULDER_WEAPON, "mech_shoulder_anti_materiel", 60.0D, 48.0D, false);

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
}
