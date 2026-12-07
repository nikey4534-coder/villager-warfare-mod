package com.villagerwarfare.recipe;

import com.villagerwarfare.item.mech.MechWeaponItem;
import com.villagerwarfare.registry.ModItems;
import com.villagerwarfare.registry.ModRecipes;
import net.minecraft.core.HolderLookup;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.CraftingBookCategory;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.CustomRecipe;
import net.minecraft.world.item.crafting.RecipeSerializer;
import net.minecraft.world.level.Level;

/**
 * Shapeless crafting-grid recharge recipe for the Heavy Mech Shoulder Shield Generator:
 * 1 Redstone Dust restores 30 battery points; 1 Redstone Block fully recharges (220 points).
 */
public class ShieldGeneratorRechargeRecipe extends CustomRecipe {
    public static final int REDSTONE_CHARGE = 30;
    public static final int REDSTONE_BLOCK_CHARGE = 220;

    public ShieldGeneratorRechargeRecipe(CraftingBookCategory category) {
        super(category);
    }

    @Override
    public boolean matches(CraftingInput input, Level level) {
        ItemStack generatorStack = ItemStack.EMPTY;
        int fuelCount = 0;

        for (int i = 0; i < input.size(); i++) {
            ItemStack stack = input.getItem(i);
            if (stack.isEmpty()) {
                continue;
            }
            if (stack.is(ModItems.MECH_SHOULDER_SHIELD_GENERATOR.get())) {
                if (!generatorStack.isEmpty()) {
                    return false;
                }
                generatorStack = stack;
            } else if (stack.is(Items.REDSTONE) || stack.is(Items.REDSTONE_BLOCK)) {
                fuelCount++;
            } else {
                return false;
            }
        }

        return !generatorStack.isEmpty()
                && fuelCount > 0
                && MechWeaponItem.getShieldBattery(generatorStack) < MechWeaponItem.getShieldMaxBattery(generatorStack);
    }

    @Override
    public ItemStack assemble(CraftingInput input, HolderLookup.Provider registries) {
        ItemStack generatorStack = ItemStack.EMPTY;
        int addedCharge = 0;

        for (int i = 0; i < input.size(); i++) {
            ItemStack stack = input.getItem(i);
            if (stack.isEmpty()) {
                continue;
            }
            if (stack.is(ModItems.MECH_SHOULDER_SHIELD_GENERATOR.get())) {
                generatorStack = stack;
            } else if (stack.is(Items.REDSTONE)) {
                addedCharge += REDSTONE_CHARGE;
            } else if (stack.is(Items.REDSTONE_BLOCK)) {
                addedCharge += REDSTONE_BLOCK_CHARGE;
            }
        }

        if (generatorStack.isEmpty() || addedCharge <= 0) {
            return ItemStack.EMPTY;
        }
        ItemStack result = generatorStack.copyWithCount(1);
        int nextBattery = MechWeaponItem.getShieldBattery(result) + addedCharge;
        MechWeaponItem.setShieldBattery(result, nextBattery);
        return result;
    }

    @Override
    public boolean canCraftInDimensions(int width, int height) {
        return width * height >= 2;
    }

    @Override
    public RecipeSerializer<?> getSerializer() {
        return ModRecipes.SHIELD_GENERATOR_RECHARGE.get();
    }
}
