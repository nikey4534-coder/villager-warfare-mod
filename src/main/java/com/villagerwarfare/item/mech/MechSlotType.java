package com.villagerwarfare.item.mech;

/**
 * Modular hardpoint categories on the Heavy Iron Golem Mech.
 */
public enum MechSlotType {
    ARM_WEAPON("arm_weapon", "slot.villagerwarfare.mech_arm"),
    SHOULDER_WEAPON("shoulder_weapon", "slot.villagerwarfare.mech_shoulder");

    private final String id;
    private final String translationKey;

    MechSlotType(String id, String translationKey) {
        this.id = id;
        this.translationKey = translationKey;
    }

    public String id() {
        return this.id;
    }

    public String translationKey() {
        return this.translationKey;
    }
}
