package com.villagerwarfare.client.tooltip;

import com.villagerwarfare.combat.UnitTag;
import com.villagerwarfare.combat.UnitTagHelper;
import com.villagerwarfare.combat.WeaponTooltipHelper;
import java.util.List;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.SpawnEggItem;
import net.neoforged.neoforge.event.entity.player.ItemTooltipEvent;

/**
 * Client-side item tooltip injector showing RTS unit tags on spawn eggs.
 */
public final class UnitTagTooltipHandler {
    public static void onItemTooltip(ItemTooltipEvent event) {
        ItemStack stack = event.getItemStack();
        if (!(stack.getItem() instanceof SpawnEggItem spawnEgg)) {
            return;
        }
        EntityType<?> entityType = spawnEgg.getType(stack);
        List<UnitTag> tags = UnitTagHelper.getDisplayTags(entityType);
        if (tags.isEmpty()) {
            return;
        }
        List<Component> tooltip = event.getToolTip();
        int insertIndex = Math.min(1, tooltip.size());
        Component line = Component.translatable(
                "tooltip.villagerwarfare.unit_tags",
                WeaponTooltipHelper.formatTagList(tags)
        ).withStyle(ChatFormatting.GRAY);
        tooltip.add(insertIndex++, line);

        if (UnitTagHelper.hasTag(entityType, UnitTag.STRUCTURE)) {
            tooltip.add(insertIndex++, Component.translatable("tooltip.villagerwarfare.tenacity_structure")
                    .withStyle(ChatFormatting.GOLD));
        } else if (UnitTagHelper.hasTag(entityType, UnitTag.ARMORED)) {
            tooltip.add(insertIndex++, Component.translatable("tooltip.villagerwarfare.tenacity_armored")
                    .withStyle(ChatFormatting.GOLD));
        }
        if (UnitTagHelper.hasTag(entityType, UnitTag.MECHANICAL)) {
            tooltip.add(insertIndex++, Component.translatable("tooltip.villagerwarfare.tenacity_mechanical")
                    .withStyle(ChatFormatting.AQUA));
        }
    }

    private UnitTagTooltipHandler() {
    }
}
