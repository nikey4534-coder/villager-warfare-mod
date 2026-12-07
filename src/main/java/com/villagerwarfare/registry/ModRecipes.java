package com.villagerwarfare.registry;

import com.villagerwarfare.VillagerWarfareMod;
import com.villagerwarfare.recipe.ShieldGeneratorRechargeRecipe;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.item.crafting.RecipeSerializer;
import net.minecraft.world.item.crafting.SimpleCraftingRecipeSerializer;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

public final class ModRecipes {
    public static final DeferredRegister<RecipeSerializer<?>> RECIPE_SERIALIZERS =
            DeferredRegister.create(Registries.RECIPE_SERIALIZER, VillagerWarfareMod.MOD_ID);

    public static final DeferredHolder<RecipeSerializer<?>, SimpleCraftingRecipeSerializer<ShieldGeneratorRechargeRecipe>> SHIELD_GENERATOR_RECHARGE =
            RECIPE_SERIALIZERS.register(
                    "shield_generator_recharge",
                    () -> new SimpleCraftingRecipeSerializer<>(ShieldGeneratorRechargeRecipe::new)
            );

    private ModRecipes() {
    }
}
