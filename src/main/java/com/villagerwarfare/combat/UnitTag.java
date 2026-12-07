package com.villagerwarfare.combat;

import com.villagerwarfare.VillagerWarfareMod;
import net.minecraft.ChatFormatting;
import net.minecraft.core.registries.Registries;
import net.minecraft.tags.TagKey;
import net.minecraft.world.entity.EntityType;

/**
 * Orthogonal RTS-style unit categorization tags (material, armor weight, role/structure, and domain),
 * backed directly by NeoForge/Minecraft {@code data/villagerwarfare/tags/entity_type/*.json} data packs.
 */
public enum UnitTag {
    BIOLOGICAL("biological", ChatFormatting.GREEN),
    MECHANICAL("mechanical", ChatFormatting.AQUA),
    LIGHT("light", ChatFormatting.YELLOW),
    ARMORED("armored", ChatFormatting.GOLD),
    MASSIVE("massive", ChatFormatting.RED),
    INFANTRY("infantry", ChatFormatting.WHITE),
    SHIELDED("shielded", ChatFormatting.BLUE),
    MECH("mech", ChatFormatting.LIGHT_PURPLE),
    VEHICLE("vehicle", ChatFormatting.GRAY),
    NAVAL("naval", ChatFormatting.DARK_AQUA),
    STRUCTURE("structure", ChatFormatting.DARK_RED),
    GROUND("ground", ChatFormatting.GRAY),
    AIR("air", ChatFormatting.AQUA);

    private final String id;
    private final TagKey<EntityType<?>> tagKey;
    private final String translationKey;
    private final ChatFormatting color;

    UnitTag(String id, ChatFormatting color) {
        this.id = id;
        this.tagKey = TagKey.create(Registries.ENTITY_TYPE, VillagerWarfareMod.id(id));
        this.translationKey = "tag.villagerwarfare.unit." + id;
        this.color = color;
    }

    public String id() {
        return this.id;
    }

    public TagKey<EntityType<?>> tagKey() {
        return this.tagKey;
    }

    public String translationKey() {
        return this.translationKey;
    }

    public ChatFormatting color() {
        return this.color;
    }
}
