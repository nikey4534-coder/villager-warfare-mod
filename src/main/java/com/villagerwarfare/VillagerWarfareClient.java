package com.villagerwarfare;

import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.event.lifecycle.FMLClientSetupEvent;

@Mod(value = VillagerWarfareMod.MOD_ID, dist = Dist.CLIENT)
public final class VillagerWarfareClient {
    public VillagerWarfareClient(IEventBus modEventBus, ModContainer modContainer) {
        modEventBus.addListener(VillagerWarfareClient::onClientSetup);
    }

    private static void onClientSetup(FMLClientSetupEvent event) {
        VillagerWarfareMod.LOGGER.info("Villager Warfare client initialized.");
    }
}
