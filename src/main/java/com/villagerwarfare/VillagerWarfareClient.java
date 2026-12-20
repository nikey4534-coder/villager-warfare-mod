package com.villagerwarfare;

import com.villagerwarfare.client.hud.FirearmCrosshairHud;
import com.villagerwarfare.client.hud.TankHudOverlay;
import com.villagerwarfare.client.input.ClientInputHandler;
import com.villagerwarfare.client.input.TankClientController;
import com.villagerwarfare.client.input.WindowsImeController;
import com.villagerwarfare.client.particle.MuzzleFlashParticle;
import com.villagerwarfare.client.particle.VoxelDebrisParticle;
import com.villagerwarfare.client.particle.VoxelSmokeParticle;
import com.villagerwarfare.client.renderer.BaseShellRenderer;
import com.villagerwarfare.client.renderer.BastionMechRenderer;
import com.villagerwarfare.client.renderer.CannonTurretRenderer;
import com.villagerwarfare.client.renderer.ClientBastionVfxRenderer;
import com.villagerwarfare.client.renderer.ClientDebrisManager;
import com.villagerwarfare.client.renderer.ClientExplosionVfxRenderer;
import com.villagerwarfare.client.renderer.ClientTracerManager;
import com.villagerwarfare.client.renderer.GuidedMissileRenderer;
import com.villagerwarfare.client.renderer.HeavyMechRenderer;
import com.villagerwarfare.client.renderer.MainBattleTankRenderer;
import com.villagerwarfare.client.renderer.QuadMgTurretRenderer;
import com.villagerwarfare.client.renderer.ShieldDomeRenderer;
import com.villagerwarfare.client.renderer.ShieldVillagerRenderer;
import com.villagerwarfare.client.renderer.ShotgunVillagerRenderer;
import com.villagerwarfare.client.screen.MechModScreen;
import com.villagerwarfare.client.screen.WeaponModScreen;
import com.villagerwarfare.client.sound.ChainfistRevSoundInstance;
import com.villagerwarfare.client.sound.ChainfistSawSoundInstance;
import com.villagerwarfare.client.sound.MechGatlingSoundController;
import com.villagerwarfare.client.tooltip.UnitTagTooltipHandler;
import com.villagerwarfare.item.AssaultRifleItem;
import com.villagerwarfare.network.S2CArtilleryBeaconPayload;
import com.villagerwarfare.network.S2CExplosionVfxPayload;
import com.villagerwarfare.network.S2CMachineDestructionPayload;
import com.villagerwarfare.network.S2CTracerPayload;
import com.villagerwarfare.registry.ModEntities;
import com.villagerwarfare.registry.ModItems;
import com.villagerwarfare.registry.ModMenuTypes;
import com.villagerwarfare.registry.ModParticles;
import net.minecraft.client.renderer.item.ItemProperties;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.event.lifecycle.FMLClientSetupEvent;
import net.neoforged.fml.loading.FMLEnvironment;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;
import net.neoforged.neoforge.client.event.RegisterMenuScreensEvent;
import net.neoforged.neoforge.client.event.RegisterParticleProvidersEvent;
import net.neoforged.neoforge.client.gui.ConfigurationScreen;
import net.neoforged.neoforge.client.gui.IConfigScreenFactory;
import net.neoforged.neoforge.common.NeoForge;

@Mod(value = VillagerWarfareMod.MOD_ID, dist = Dist.CLIENT)
public final class VillagerWarfareClient {
    public VillagerWarfareClient(IEventBus modEventBus, ModContainer modContainer) {
        modContainer.registerExtensionPoint(IConfigScreenFactory.class, ConfigurationScreen::new);

        modEventBus.addListener(VillagerWarfareClient::onClientSetup);
        modEventBus.addListener(VillagerWarfareClient::onRegisterRenderers);
        modEventBus.addListener(VillagerWarfareClient::onRegisterParticles);
        modEventBus.addListener(VillagerWarfareClient::onRegisterMenuScreens);
        modEventBus.addListener(ClientInputHandler::onRegisterKeyMappings);
        modEventBus.addListener(TankClientController::onRegisterKeyMappings);
        modEventBus.addListener(MechGatlingSoundController::onSoundEngineLoad);

        S2CTracerPayload.setClientHandler(ClientTracerManager::handleTracerPayload);
        NeoForge.EVENT_BUS.addListener(ClientTracerManager::onClientTick);
        NeoForge.EVENT_BUS.addListener(ClientTracerManager::onRenderLevelStage);
        NeoForge.EVENT_BUS.addListener(ChainfistRevSoundInstance::onClientTick);
        NeoForge.EVENT_BUS.addListener(ChainfistSawSoundInstance::onClientTick);
        NeoForge.EVENT_BUS.addListener(MechGatlingSoundController::onClientTick);
        NeoForge.EVENT_BUS.addListener(MechGatlingSoundController::onPlaySoundSource);

        S2CMachineDestructionPayload.setClientHandler(ClientDebrisManager::handleDestruction);
        NeoForge.EVENT_BUS.addListener(ClientDebrisManager::onClientTick);
        NeoForge.EVENT_BUS.addListener(ClientDebrisManager::onRenderLevelStage);
        NeoForge.EVENT_BUS.addListener(ShieldDomeRenderer::onRenderLevelStage);

        S2CArtilleryBeaconPayload.setClientHandler(ClientBastionVfxRenderer::handleBeaconPayload);
        NeoForge.EVENT_BUS.addListener(ClientBastionVfxRenderer::onClientTick);
        NeoForge.EVENT_BUS.addListener(ClientBastionVfxRenderer::onRenderLevelStage);

        S2CExplosionVfxPayload.setClientHandler(ClientExplosionVfxRenderer::handleExplosionPayload);
        NeoForge.EVENT_BUS.addListener(ClientExplosionVfxRenderer::onClientTick);
        NeoForge.EVENT_BUS.addListener(ClientExplosionVfxRenderer::onRenderLevelStage);
        NeoForge.EVENT_BUS.addListener(ClientExplosionVfxRenderer::onComputeCameraAngles);

        NeoForge.EVENT_BUS.addListener(ClientInputHandler::onInteractionKeyTriggered);
        NeoForge.EVENT_BUS.addListener(ClientInputHandler::onClientTickPre);
        NeoForge.EVENT_BUS.addListener(ClientInputHandler::onClientTick);
        NeoForge.EVENT_BUS.addListener(WindowsImeController::onClientTick);
        NeoForge.EVENT_BUS.addListener(ClientInputHandler::onComputeFovModifier);
        NeoForge.EVENT_BUS.addListener(ClientInputHandler::onCalculatePlayerTurn);
        NeoForge.EVENT_BUS.addListener(ClientInputHandler::onMovementInputUpdate);
        NeoForge.EVENT_BUS.addListener(ClientInputHandler::onRenderFramePre);
        NeoForge.EVENT_BUS.addListener(ClientInputHandler::onRenderHand);
        NeoForge.EVENT_BUS.addListener(ClientInputHandler::onScreenKeyPressedPre);
        NeoForge.EVENT_BUS.addListener(FirearmCrosshairHud::onRenderGuiLayerPre);
        NeoForge.EVENT_BUS.addListener(FirearmCrosshairHud::onRenderGuiLayerPost);
        NeoForge.EVENT_BUS.addListener(TankClientController::onInteractionKeyTriggered);
        NeoForge.EVENT_BUS.addListener(TankClientController::onMovementInputUpdate);
        NeoForge.EVENT_BUS.addListener(TankClientController::onClientTick);
        NeoForge.EVENT_BUS.addListener(TankClientController::onCalculateCameraDistance);
        NeoForge.EVENT_BUS.addListener(TankClientController::onComputeFovModifier);
        NeoForge.EVENT_BUS.addListener(TankClientController::onCalculatePlayerTurn);
        NeoForge.EVENT_BUS.addListener(TankClientController::onRenderPlayerPre);
        NeoForge.EVENT_BUS.addListener(TankClientController::onRenderHand);
        NeoForge.EVENT_BUS.addListener(TankClientController::onRenderLevelStage);
        NeoForge.EVENT_BUS.addListener(TankHudOverlay::onRenderGuiLayerPre);
        NeoForge.EVENT_BUS.addListener(UnitTagTooltipHandler::onItemTooltip);

        if (!FMLEnvironment.production && !"false".equalsIgnoreCase(System.getProperty("villagerwarfare.devAgent", "true"))) {
            registerDevTestAgent();
        }
    }

    private static void registerDevTestAgent() {
        try {
            Class.forName("com.villagerwarfare.client.devtest.DevTestAgentController")
                    .getMethod("register")
                    .invoke(null);
        } catch (ClassNotFoundException ignored) {
            // Stripped from release JAR builds
        } catch (Throwable t) {
            VillagerWarfareMod.LOGGER.warn("Failed to initialize dev-only test agent controller.", t);
        }
    }

    private static void onClientSetup(FMLClientSetupEvent event) {
        event.enqueueWork(() -> ItemProperties.register(
                ModItems.ASSAULT_RIFLE.get(),
                VillagerWarfareMod.id("mod_state"),
                (stack, level, entity, seed) -> AssaultRifleItem.getModelState(stack)
        ));
        VillagerWarfareMod.LOGGER.info("Villager Warfare client initialized.");
    }

    private static void onRegisterMenuScreens(RegisterMenuScreensEvent event) {
        event.register(ModMenuTypes.WEAPON_MOD_MENU.get(), WeaponModScreen::new);
        event.register(ModMenuTypes.MECH_MOD_MENU.get(), MechModScreen::new);
    }

    private static void onRegisterRenderers(EntityRenderersEvent.RegisterRenderers event) {
        event.registerEntityRenderer(ModEntities.BASE_SHELL.get(), BaseShellRenderer::new);
        event.registerEntityRenderer(ModEntities.GUIDED_MISSILE.get(), GuidedMissileRenderer::new);
        event.registerEntityRenderer(ModEntities.QUAD_MG_TURRET.get(), QuadMgTurretRenderer::new);
        event.registerEntityRenderer(ModEntities.CANNON_TURRET.get(), CannonTurretRenderer::new);
        event.registerEntityRenderer(ModEntities.SHOTGUN_VILLAGER.get(), ShotgunVillagerRenderer::new);
        event.registerEntityRenderer(ModEntities.SHIELD_VILLAGER.get(), ShieldVillagerRenderer::new);
        event.registerEntityRenderer(ModEntities.HEAVY_MECH.get(), HeavyMechRenderer::new);
        event.registerEntityRenderer(ModEntities.BASTION_MECH.get(), BastionMechRenderer::new);
        event.registerEntityRenderer(ModEntities.MAIN_BATTLE_TANK.get(), MainBattleTankRenderer::new);
    }

    private static void onRegisterParticles(RegisterParticleProvidersEvent event) {
        event.registerSpriteSet(ModParticles.VOXEL_SMOKE.get(), VoxelSmokeParticle.Provider::new);
        event.registerSpriteSet(ModParticles.MUZZLE_FLASH.get(), MuzzleFlashParticle.Provider::new);
        event.registerSpriteSet(ModParticles.VOXEL_DEBRIS.get(), VoxelDebrisParticle.Provider::new);
    }
}
