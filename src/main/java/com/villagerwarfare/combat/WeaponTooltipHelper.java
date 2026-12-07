package com.villagerwarfare.combat;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;

/**
 * Common-safe tooltip formatting helper for unit tags and weapon counter damage profiles.
 */
public final class WeaponTooltipHelper {
    public static MutableComponent formatTagList(List<UnitTag> tags) {
        MutableComponent combined = Component.empty();
        for (int i = 0; i < tags.size(); i++) {
            UnitTag tag = tags.get(i);
            if (i > 0) {
                combined.append(Component.literal(" · ").withStyle(ChatFormatting.DARK_GRAY));
            }
            combined.append(Component.translatable(tag.translationKey()).withStyle(tag.color()));
        }
        return combined;
    }

    public static void appendWeaponDamageTooltips(List<Component> tooltip, WeaponDamageProfile profile) {
        if (!profile.traits().isEmpty()) {
            MutableComponent traitList = Component.empty();
            int idx = 0;
            for (WeaponDamageProfile.WeaponTrait trait : profile.traits()) {
                if (idx > 0) {
                    traitList.append(Component.literal(" · ").withStyle(ChatFormatting.DARK_GRAY));
                }
                traitList.append(Component.translatable(trait.translationKey()).withStyle(ChatFormatting.AQUA));
                idx++;
            }
            tooltip.add(Component.translatable("tooltip.villagerwarfare.weapon_traits", traitList)
                    .withStyle(ChatFormatting.GRAY));
        }

        if (!profile.tagMultipliers().isEmpty()) {
            List<Map.Entry<UnitTag, Float>> sorted = new ArrayList<>(profile.tagMultipliers().entrySet());
            sorted.sort(Comparator.<Map.Entry<UnitTag, Float>>comparingDouble(Map.Entry::getValue).reversed());

            MutableComponent bonuses = Component.empty();
            for (int i = 0; i < sorted.size(); i++) {
                Map.Entry<UnitTag, Float> entry = sorted.get(i);
                if (i > 0) {
                    bonuses.append(Component.literal(" / ").withStyle(ChatFormatting.DARK_GRAY));
                }
                bonuses.append(Component.translatable(entry.getKey().translationKey()).withStyle(entry.getKey().color()));
                bonuses.append(Component.literal(" ×" + String.format(Locale.ROOT, "%.2f", entry.getValue()))
                        .withStyle(ChatFormatting.GREEN));
            }
            tooltip.add(Component.translatable("tooltip.villagerwarfare.weapon_counter_bonus", bonuses)
                    .withStyle(ChatFormatting.GRAY));
        }

        if (profile.isStructurePenalized()) {
            tooltip.add(Component.translatable("tooltip.villagerwarfare.weapon_structure_penalty")
                    .withStyle(ChatFormatting.RED));
        }
    }

    private WeaponTooltipHelper() {
    }
}
