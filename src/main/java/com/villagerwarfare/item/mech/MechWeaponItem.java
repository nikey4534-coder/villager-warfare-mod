package com.villagerwarfare.item.mech;

import java.util.List;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;

/**
 * Equippable heavy-mech weapon module item for either interchangeable arm hardpoints
 * ({@link MechSlotType#ARM_WEAPON}) or the left shoulder hardpoint ({@link MechSlotType#SHOULDER_WEAPON}).
 */
public class MechWeaponItem extends Item {
    private final MechWeaponKind weaponKind;

    public MechWeaponItem(MechWeaponKind weaponKind, Properties properties) {
        super(properties);
        if (weaponKind == MechWeaponKind.NONE || weaponKind.slotType() == null) {
            throw new IllegalArgumentException("MechWeaponItem requires a concrete mountable weapon kind");
        }
        this.weaponKind = weaponKind;
    }

    public MechWeaponKind getWeaponKind() {
        return this.weaponKind;
    }

    public MechSlotType getSlotType() {
        return this.weaponKind.slotType();
    }

    @Override
    public void appendHoverText(
            ItemStack stack,
            TooltipContext context,
            List<Component> tooltipComponents,
            TooltipFlag tooltipFlag
    ) {
        MechSlotType slotType = this.getSlotType();
        tooltipComponents.add(
                Component.translatable(
                        "tooltip.villagerwarfare.mech_weapon_slot",
                        Component.translatable(slotType.translationKey())
                ).withStyle(ChatFormatting.AQUA)
        );
        tooltipComponents.add(
                Component.translatable(this.weaponKind.roleKey())
                        .withStyle(slotType == MechSlotType.ARM_WEAPON ? ChatFormatting.YELLOW : ChatFormatting.GOLD)
        );
        tooltipComponents.add(
                Component.translatable(this.weaponKind.statsKey())
                        .withStyle(ChatFormatting.GREEN)
        );
        if (slotType == MechSlotType.ARM_WEAPON) {
            tooltipComponents.add(
                    Component.translatable("tooltip.villagerwarfare.mech_arm_dual_no_melee")
                            .withStyle(ChatFormatting.DARK_AQUA)
            );
        }
        tooltipComponents.add(
                Component.translatable("tooltip.villagerwarfare.mech_weapon_usage")
                        .withStyle(ChatFormatting.GRAY)
        );
    }
}
