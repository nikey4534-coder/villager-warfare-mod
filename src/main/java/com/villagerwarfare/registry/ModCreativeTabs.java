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
                        output.accept(ModItems.ASSAULT_RIFLE.get());
                        output.accept(ModItems.RIOT_SHIELD.get());
                        output.accept(ModItems.SUPPRESSOR.get());
                        output.accept(ModItems.RIFLE_EXTENDED_MAG.get());
                        output.accept(ModItems.HOLO_SIGHT.get());
                        output.accept(ModItems.TACTICAL_SCOPE_4X.get());
                        output.accept(ModItems.SNIPER_SCOPE_8X.get());
                        output.accept(ModItems.QUAD_MG_TURRET_SPAWN_EGG.get());
                        output.accept(ModItems.CANNON_TURRET_SPAWN_EGG.get());
                        output.accept(ModItems.SHOTGUN_VILLAGER_SPAWN_EGG.get());
                        output.accept(ModItems.SHIELD_VILLAGER_SPAWN_EGG.get());
                        output.accept(ModItems.HEAVY_MECH_SPAWN_EGG.get());
                        output.accept(ModItems.BASTION_MECH_SPAWN_EGG.get());
                        output.accept(ModItems.MAIN_BATTLE_TANK_SPAWN_EGG.get());
                        output.accept(ModItems.MECH_ARM_GATLING.get());
                        output.accept(ModItems.MECH_ARM_SHOTGUN.get());
                        output.accept(ModItems.MECH_ARM_BURST_RIFLE.get());
                        output.accept(ModItems.MECH_SHOULDER_MISSILE_POD.get());
                        output.accept(ModItems.MECH_SHOULDER_HOWITZER.get());
                        output.accept(ModItems.MECH_SHOULDER_ANTI_MATERIEL.get());
                        output.accept(ModItems.MECH_ARM_CHAINFIST.get());
                        output.accept(ModItems.MECH_ARM_SEISMIC_HAMMER.get());
                        output.accept(ModItems.MECH_ARM_PILE_BUNKER.get());
                        output.accept(ModItems.MECH_SHOULDER_SHIELD_GENERATOR.get());
                        output.accept(ModItems.MECH_BACK_RAILGUN.get());
                        output.accept(ModItems.MECH_BACK_SIEGE_CANNON.get());
                        output.accept(ModItems.MECH_BACK_SATURATION_ROCKET.get());
                        output.accept(ModItems.MECH_BACK_BEACON_ARTILLERY.get());
                    })
                    .build()
    );

    private ModCreativeTabs() {
    }
}
