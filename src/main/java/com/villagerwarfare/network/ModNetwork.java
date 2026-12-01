package com.villagerwarfare.network;

import com.villagerwarfare.VillagerWarfareMod;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;

public final class ModNetwork {
    public static final String PROTOCOL_VERSION = "1";

    public static void registerPayloads(RegisterPayloadHandlersEvent event) {
        final PayloadRegistrar registrar = event.registrar(PROTOCOL_VERSION);
        VillagerWarfareMod.LOGGER.debug("Registered Villager Warfare network channel (protocol {}).", registrar);
    }

    private ModNetwork() {
    }
}
