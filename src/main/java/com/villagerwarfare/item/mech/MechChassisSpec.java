package com.villagerwarfare.item.mech;

import java.util.List;

/**
 * Declarative chassis hardpoint & workbench UI specification shared across modular mechs
 * ({@code HeavyMechEntity}, {@code BastionMechEntity}, and future variants).
 */
public final class MechChassisSpec {
    public record SlotDef(
            int index,
            MechSlotType slotType,
            int uiX,
            int uiY,
            String labelKey,
            String emptyHintKey
    ) {
    }

    private final List<SlotDef> slots;
    private final int maxShieldGenerators;
    private final float previewScale;
    private final int imageWidth;
    private final int imageHeight;
    private final int playerInvX;
    private final int playerInvY;
    private final int inventoryLabelY;
    private final int infoX;
    private final int infoY;
    private final int infoW;
    private final int infoH;
    private final int previewX;
    private final int previewY;
    private final int previewW;
    private final int previewH;
    private final boolean compactRows;
    private final String screenTitleKey;
    private final boolean hasDeployMode;

    private MechChassisSpec(
            List<SlotDef> slots,
            int maxShieldGenerators,
            float previewScale,
            int imageWidth,
            int imageHeight,
            int playerInvX,
            int playerInvY,
            int inventoryLabelY,
            int infoX,
            int infoY,
            int infoW,
            int infoH,
            int previewX,
            int previewY,
            int previewW,
            int previewH,
            boolean compactRows,
            String screenTitleKey,
            boolean hasDeployMode
    ) {
        this.slots = List.copyOf(slots);
        this.maxShieldGenerators = maxShieldGenerators;
        this.previewScale = previewScale;
        this.imageWidth = imageWidth;
        this.imageHeight = imageHeight;
        this.playerInvX = playerInvX;
        this.playerInvY = playerInvY;
        this.inventoryLabelY = inventoryLabelY;
        this.infoX = infoX;
        this.infoY = infoY;
        this.infoW = infoW;
        this.infoH = infoH;
        this.previewX = previewX;
        this.previewY = previewY;
        this.previewW = previewW;
        this.previewH = previewH;
        this.compactRows = compactRows;
        this.screenTitleKey = screenTitleKey;
        this.hasDeployMode = hasDeployMode;
    }

    public static final MechChassisSpec HEAVY_MECH = new MechChassisSpec(
            List.of(
                    new SlotDef(0, MechSlotType.ARM_WEAPON, 14, 29, "slot.villagerwarfare.mech_right_arm", "screen.villagerwarfare.mech_slot_bare_fist"),
                    new SlotDef(1, MechSlotType.ARM_WEAPON, 14, 57, "slot.villagerwarfare.mech_left_arm", "screen.villagerwarfare.mech_slot_bare_fist"),
                    new SlotDef(2, MechSlotType.SHOULDER_WEAPON, 14, 85, "slot.villagerwarfare.mech_left_shoulder", "screen.villagerwarfare.mech_slot_empty_shoulder")
            ),
            1,
            24.0F,
            248,
            222,
            43,
            142,
            131,
            36,
            22,
            98,
            106,
            140,
            22,
            100,
            106,
            false,
            "screen.villagerwarfare.mech_mod",
            false
    );

    public static final MechChassisSpec BASTION_MECH = new MechChassisSpec(
            List.of(
                    new SlotDef(0, MechSlotType.ARM_WEAPON, 12, 22, "slot.villagerwarfare.mech_right_arm", "screen.villagerwarfare.mech_slot_bare_fist"),
                    new SlotDef(1, MechSlotType.ARM_WEAPON, 12, 43, "slot.villagerwarfare.mech_left_arm", "screen.villagerwarfare.mech_slot_bare_fist"),
                    new SlotDef(2, MechSlotType.SHOULDER_WEAPON, 12, 64, "slot.villagerwarfare.mech_left_shoulder", "screen.villagerwarfare.mech_slot_empty_shoulder"),
                    new SlotDef(3, MechSlotType.SHOULDER_WEAPON, 12, 85, "slot.villagerwarfare.mech_right_shoulder", "screen.villagerwarfare.mech_slot_empty_shoulder"),
                    new SlotDef(4, MechSlotType.BACK_DEPLOY_WEAPON, 12, 106, "slot.villagerwarfare.mech_back_deploy_short", "screen.villagerwarfare.mech_slot_empty_back")
            ),
            1,
            15.2F,
            256,
            232,
            47,
            152,
            141,
            34,
            20,
            108,
            122,
            148,
            20,
            100,
            122,
            true,
            "screen.villagerwarfare.bastion_mech_mod",
            true
    );

    public List<SlotDef> slots() {
        return this.slots;
    }

    public int slotCount() {
        return this.slots.size();
    }

    public SlotDef slot(int index) {
        return this.slots.get(index);
    }

    public boolean hasSlotType(MechSlotType type) {
        for (SlotDef def : this.slots) {
            if (def.slotType() == type) {
                return true;
            }
        }
        return false;
    }

    public int maxShieldGenerators() {
        return this.maxShieldGenerators;
    }

    public float previewScale() {
        return this.previewScale;
    }

    public int imageWidth() {
        return this.imageWidth;
    }

    public int imageHeight() {
        return this.imageHeight;
    }

    public int playerInvX() {
        return this.playerInvX;
    }

    public int playerInvY() {
        return this.playerInvY;
    }

    public int inventoryLabelY() {
        return this.inventoryLabelY;
    }

    public int infoX() {
        return this.infoX;
    }

    public int infoY() {
        return this.infoY;
    }

    public int infoW() {
        return this.infoW;
    }

    public int infoH() {
        return this.infoH;
    }

    public int previewX() {
        return this.previewX;
    }

    public int previewY() {
        return this.previewY;
    }

    public int previewW() {
        return this.previewW;
    }

    public int previewH() {
        return this.previewH;
    }

    public boolean compactRows() {
        return this.compactRows;
    }

    public String screenTitleKey() {
        return this.screenTitleKey;
    }

    public boolean hasDeployMode() {
        return this.hasDeployMode;
    }
}
