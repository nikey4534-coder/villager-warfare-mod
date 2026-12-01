package com.villagerwarfare.registry;

import com.villagerwarfare.VillagerWarfareMod;
import java.util.function.Supplier;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.registries.DeferredRegister;

public final class ModCreativeTabs {
    public static final DeferredRegister<CreativeModeTab> CREATIVE_TABS =
            DeferredRegister.create(Registries.CREATIVE_MODE_TAB, VillagerWarfareMod.MOD_ID);

    public static final Supplier<CreativeModeTab> MAIN_TAB = CREATIVE_TABS.register(
            "main",
            () -> CreativeModeTab.builder()
                    .title(Component.translatable("itemGroup.villagerwarfare"))
                    .icon(() -> new ItemStack(ModItems.TACTICAL_BATON.get()))
                    .displayItems((parameters, output) -> {
                        output.accept(ModItems.TACTICAL_BATON.get());
                    })
                    .build()
    );

    private ModCreativeTabs() {
    }
}
