package com.villagerwarfare.registry;

import com.villagerwarfare.VillagerWarfareMod;
import com.villagerwarfare.entity.common.Faction;
import java.util.function.Supplier;
import net.neoforged.neoforge.attachment.AttachmentType;
import net.neoforged.neoforge.registries.DeferredRegister;
import net.neoforged.neoforge.registries.NeoForgeRegistries;

public final class ModAttachments {
    public static final DeferredRegister<AttachmentType<?>> ATTACHMENTS =
            DeferredRegister.create(NeoForgeRegistries.ATTACHMENT_TYPES, VillagerWarfareMod.MOD_ID);

    public static final Supplier<AttachmentType<Faction>> FACTION = ATTACHMENTS.register(
            "faction",
            () -> AttachmentType.builder(() -> Faction.NEUTRAL)
                    .serialize(Faction.CODEC)
                    .build()
    );

    private ModAttachments() {
    }
}
