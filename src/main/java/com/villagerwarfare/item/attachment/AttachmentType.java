package com.villagerwarfare.item.attachment;

/**
 * Supported modular attachment slots for modifiable player weapons.
 */
public enum AttachmentType {
    OPTIC("optic", "slot.villagerwarfare.optic"),
    MUZZLE("muzzle", "slot.villagerwarfare.muzzle"),
    MAGAZINE("magazine", "slot.villagerwarfare.magazine");

    private final String id;
    private final String translationKey;

    AttachmentType(String id, String translationKey) {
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
