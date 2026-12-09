package com.villagerwarfare.item.mech;

import com.villagerwarfare.combat.WeaponDamageProfile;
import com.villagerwarfare.combat.WeaponTooltipHelper;
import java.util.List;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.TooltipFlag;

/**
 * Equippable heavy-mech weapon module item for either interchangeable arm hardpoints
 * ({@link MechSlotType#ARM_WEAPON}) or the left shoulder hardpoint ({@link MechSlotType#SHOULDER_WEAPON}).
 */
public class MechWeaponItem extends Item {
    public static final int SHIELD_MAX_BATTERY = 220;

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

    public static boolean isShieldGeneratorStack(ItemStack stack) {
        return !stack.isEmpty()
                && stack.getItem() instanceof MechWeaponItem weaponItem
                && weaponItem.getWeaponKind().isShieldGenerator();
    }

    public static int getShieldMaxBattery(ItemStack stack) {
        return stack.getMaxDamage() > 0 ? stack.getMaxDamage() : SHIELD_MAX_BATTERY;
    }

    public static int getShieldBattery(ItemStack stack) {
        if (!isShieldGeneratorStack(stack)) {
            return 0;
        }
        return Math.max(0, getShieldMaxBattery(stack) - stack.getDamageValue());
    }

    public static void setShieldBattery(ItemStack stack, int remaining) {
        if (!isShieldGeneratorStack(stack)) {
            return;
        }
        int max = getShieldMaxBattery(stack);
        int clamped = Math.max(0, Math.min(max, remaining));
        stack.setDamageValue(max - clamped);
    }

    @Override
    public boolean isEnchantable(ItemStack stack) {
        return false;
    }

    @Override
    public boolean isValidRepairItem(ItemStack toRepair, ItemStack repair) {
        return this.weaponKind.isShieldGenerator()
                && (repair.is(Items.REDSTONE) || repair.is(Items.REDSTONE_BLOCK));
    }

    @Override
    public int getBarColor(ItemStack stack) {
        if (this.weaponKind.isShieldGenerator()) {
            int max = getShieldMaxBattery(stack);
            float ratio = max > 0 ? (float) getShieldBattery(stack) / (float) max : 0.0F;
            if (ratio > 0.35F) {
                return 0x34E8FF;
            }
            if (ratio > 0.0F) {
                return 0xFFAA22;
            }
            return 0xFF4444;
        }
        return super.getBarColor(stack);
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
                    Component.translatable(this.weaponKind.isRangedArmWeapon()
                                    ? "tooltip.villagerwarfare.mech_arm_dual_no_melee"
                                    : "tooltip.villagerwarfare.mech_arm_melee_hint")
                            .withStyle(ChatFormatting.DARK_AQUA)
            );
        } else if (slotType == MechSlotType.BACK_DEPLOY_WEAPON) {
            tooltipComponents.add(
                    Component.translatable("tooltip.villagerwarfare.mech_back_deploy_hint")
                            .withStyle(ChatFormatting.LIGHT_PURPLE)
            );
        }
        if (this.weaponKind.isShieldGenerator()) {
            int cur = getShieldBattery(stack);
            int max = getShieldMaxBattery(stack);
            if (cur > 0) {
                tooltipComponents.add(
                        Component.translatable("tooltip.villagerwarfare.shield_battery", cur, max)
                                .withStyle(ChatFormatting.AQUA)
                );
            } else {
                tooltipComponents.add(
                        Component.translatable("tooltip.villagerwarfare.shield_battery_empty", max)
                                .withStyle(ChatFormatting.RED)
                );
            }
            tooltipComponents.add(
                    Component.translatable("tooltip.villagerwarfare.shield_field_rules")
                            .withStyle(ChatFormatting.DARK_AQUA)
            );
            tooltipComponents.add(
                    Component.translatable("tooltip.villagerwarfare.shield_recharge_hint")
                            .withStyle(ChatFormatting.YELLOW)
            );
        }
        WeaponDamageProfile profile = this.weaponKind.weaponDamageProfile();
        if (profile != null) {
            WeaponTooltipHelper.appendWeaponDamageTooltips(tooltipComponents, profile);
        }
        tooltipComponents.add(
                Component.translatable("tooltip.villagerwarfare.mech_weapon_usage")
                        .withStyle(ChatFormatting.GRAY)
        );
    }
}
