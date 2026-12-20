package com.villagerwarfare;

import com.mojang.logging.LogUtils;
import com.villagerwarfare.campaign.CampaignCommands;
import com.villagerwarfare.campaign.CampaignMissionManager;
import com.villagerwarfare.combat.ServerWeaponTriggerManager;
import com.villagerwarfare.config.ModClientConfig;
import com.villagerwarfare.config.ModServerConfig;
import com.villagerwarfare.network.ModNetwork;
import com.villagerwarfare.registry.ModAttachments;
import com.villagerwarfare.registry.ModCreativeTabs;
import com.villagerwarfare.registry.ModEffects;
import com.villagerwarfare.registry.ModEntities;
import com.villagerwarfare.registry.ModItems;
import com.villagerwarfare.registry.ModMenuTypes;
import com.villagerwarfare.registry.ModParticles;
import com.villagerwarfare.registry.ModRecipes;
import com.villagerwarfare.registry.ModSounds;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.config.ModConfig;
import net.neoforged.neoforge.common.NeoForge;
import org.slf4j.Logger;

@Mod(VillagerWarfareMod.MOD_ID)
public final class VillagerWarfareMod {
    public static final String MOD_ID = "villagerwarfare";
    public static final Logger LOGGER = LogUtils.getLogger();

    public VillagerWarfareMod(IEventBus modEventBus, ModContainer modContainer) {
        ModAttachments.ATTACHMENTS.register(modEventBus);
        ModSounds.SOUNDS.register(modEventBus);
        ModParticles.PARTICLES.register(modEventBus);
        ModEntities.ENTITIES.register(modEventBus);
        ModItems.ITEMS.register(modEventBus);
        ModEffects.MOB_EFFECTS.register(modEventBus);
        ModMenuTypes.MENU_TYPES.register(modEventBus);
        ModRecipes.RECIPE_SERIALIZERS.register(modEventBus);
        ModCreativeTabs.CREATIVE_TABS.register(modEventBus);

        modEventBus.addListener(ModEntities::registerAttributes);
        modEventBus.addListener(ModNetwork::registerPayloads);

        NeoForge.EVENT_BUS.addListener(ServerWeaponTriggerManager::onPlayerTick);
        NeoForge.EVENT_BUS.addListener(ServerWeaponTriggerManager::onLeftClickBlock);
        NeoForge.EVENT_BUS.addListener(ServerWeaponTriggerManager::onPlayerLoggedOut);
        NeoForge.EVENT_BUS.addListener(com.villagerwarfare.combat.ControlTenacityHelper::onLivingKnockBack);
        NeoForge.EVENT_BUS.addListener(com.villagerwarfare.combat.ControlTenacityHelper::onExplosionKnockback);
        NeoForge.EVENT_BUS.addListener(com.villagerwarfare.combat.ControlTenacityHelper::onMobEffectApplicable);
        NeoForge.EVENT_BUS.addListener(com.villagerwarfare.combat.ControlTenacityHelper::onMobEffectAdded);
        NeoForge.EVENT_BUS.addListener(com.villagerwarfare.combat.ControlTenacityHelper::onEntityTickPost);
        NeoForge.EVENT_BUS.addListener(com.villagerwarfare.combat.ControlTenacityHelper::onEntityLeaveLevel);
        NeoForge.EVENT_BUS.addListener(com.villagerwarfare.combat.ShieldFieldHelper::onLivingIncomingDamage);
        NeoForge.EVENT_BUS.addListener(com.villagerwarfare.item.BallisticRiotShieldItem::onLivingIncomingDamage);
        NeoForge.EVENT_BUS.addListener(com.villagerwarfare.entity.vehicle.MainBattleTankEntity::onLivingIncomingDamage);
        NeoForge.EVENT_BUS.addListener(com.villagerwarfare.item.BallisticRiotShieldItem::onPlayerLoggedOut);
        NeoForge.EVENT_BUS.addListener(com.villagerwarfare.combat.ArmorShredHelper::onEntityInteract);
        NeoForge.EVENT_BUS.addListener(CampaignCommands::onRegisterCommands);
        NeoForge.EVENT_BUS.addListener(CampaignMissionManager::onServerTick);
        NeoForge.EVENT_BUS.addListener(CampaignMissionManager::onFinalizeSpawn);
        NeoForge.EVENT_BUS.addListener(CampaignMissionManager::onEntityJoinLevel);
        NeoForge.EVENT_BUS.addListener(CampaignMissionManager::onBlockBreak);
        NeoForge.EVENT_BUS.addListener(CampaignMissionManager::onProjectileImpact);
        NeoForge.EVENT_BUS.addListener(CampaignMissionManager::onLivingDeath);
        NeoForge.EVENT_BUS.addListener(CampaignMissionManager::onServerStopping);

        modContainer.registerConfig(ModConfig.Type.SERVER, ModServerConfig.SPEC);
        modContainer.registerConfig(ModConfig.Type.CLIENT, ModClientConfig.SPEC);

        LOGGER.info("Villager Warfare ({}) initialized.", MOD_ID);
    }

    public static ResourceLocation id(String path) {
        return ResourceLocation.fromNamespaceAndPath(MOD_ID, path);
    }
}
