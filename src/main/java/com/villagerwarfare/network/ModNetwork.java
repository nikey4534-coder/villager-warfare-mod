package com.villagerwarfare.network;

import com.villagerwarfare.VillagerWarfareMod;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;

public final class ModNetwork {
    public static final String PROTOCOL_VERSION = "1";

    public static void registerPayloads(RegisterPayloadHandlersEvent event) {
        final PayloadRegistrar registrar = event.registrar(PROTOCOL_VERSION);
        registrar.playToClient(
                S2CTracerPayload.TYPE,
                S2CTracerPayload.STREAM_CODEC,
                S2CTracerPayload::handleClient
        );
        registrar.playToClient(
                S2CMachineDestructionPayload.TYPE,
                S2CMachineDestructionPayload.STREAM_CODEC,
                S2CMachineDestructionPayload::handleClient
        );
        registrar.playToClient(
                S2CArtilleryBeaconPayload.TYPE,
                S2CArtilleryBeaconPayload.STREAM_CODEC,
                S2CArtilleryBeaconPayload::handleClient
        );
        registrar.playToClient(
                S2CExplosionVfxPayload.TYPE,
                S2CExplosionVfxPayload.STREAM_CODEC,
                S2CExplosionVfxPayload::handleClient
        );
        registrar.playToServer(
                C2SReloadWeaponPayload.TYPE,
                C2SReloadWeaponPayload.STREAM_CODEC,
                C2SReloadWeaponPayload::handleServer
        );
        registrar.playToServer(
                C2SWeaponTriggerPayload.TYPE,
                C2SWeaponTriggerPayload.STREAM_CODEC,
                C2SWeaponTriggerPayload::handleServer
        );
        registrar.playToServer(
                C2SOpenWeaponModPayload.TYPE,
                C2SOpenWeaponModPayload.STREAM_CODEC,
                C2SOpenWeaponModPayload::handleServer
        );
        registrar.playToServer(
                C2SOpenMechModPayload.TYPE,
                C2SOpenMechModPayload.STREAM_CODEC,
                C2SOpenMechModPayload::handleServer
        );
        registrar.playToServer(
                C2SShieldBashPayload.TYPE,
                C2SShieldBashPayload.STREAM_CODEC,
                C2SShieldBashPayload::handleServer
        );
        registrar.playToServer(
                C2STankControlPayload.TYPE,
                C2STankControlPayload.STREAM_CODEC,
                C2STankControlPayload::handleServer
        );
        registrar.playToServer(
                C2SVehicleDeployTogglePayload.TYPE,
                C2SVehicleDeployTogglePayload.STREAM_CODEC,
                C2SVehicleDeployTogglePayload::handleServer
        );
        VillagerWarfareMod.LOGGER.debug("Registered Villager Warfare network payloads (protocol {}).", PROTOCOL_VERSION);
    }

    private ModNetwork() {
    }
}
