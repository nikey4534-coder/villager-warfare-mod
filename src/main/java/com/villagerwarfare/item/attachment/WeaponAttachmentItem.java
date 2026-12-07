package com.villagerwarfare.item.attachment;

import java.util.List;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import org.jetbrains.annotations.Nullable;

/**
 * Modular weapon attachment item (e.g. optics, suppressor, extended magazine) that can be
 * dragged into compatible slots in the weapon modification workbench.
 */
public class WeaponAttachmentItem extends Item {
    private final AttachmentType slotType;
    private final int bonusMagazineSize;
    private final boolean suppressed;
    private final float spreadMultiplier;
    private final float recoilMultiplier;
    @Nullable
    private final OpticStyle opticStyle;

    public WeaponAttachmentItem(
            AttachmentType slotType,
            int bonusMagazineSize,
            boolean suppressed,
            float spreadMultiplier,
            float recoilMultiplier,
            Properties properties
    ) {
        this(slotType, bonusMagazineSize, suppressed, spreadMultiplier, recoilMultiplier, null, properties);
    }

    public WeaponAttachmentItem(
            AttachmentType slotType,
            int bonusMagazineSize,
            boolean suppressed,
            float spreadMultiplier,
            float recoilMultiplier,
            @Nullable OpticStyle opticStyle,
            Properties properties
    ) {
        super(properties);
        this.slotType = slotType;
        this.bonusMagazineSize = bonusMagazineSize;
        this.suppressed = suppressed;
        this.spreadMultiplier = spreadMultiplier;
        this.recoilMultiplier = recoilMultiplier;
        this.opticStyle = opticStyle;
    }

    public AttachmentType getSlotType() {
        return this.slotType;
    }

    public int getBonusMagazineSize() {
        return this.bonusMagazineSize;
    }

    public boolean isSuppressed() {
        return this.suppressed;
    }

    public float getSpreadMultiplier() {
        return this.spreadMultiplier;
    }

    public float getRecoilMultiplier() {
        return this.recoilMultiplier;
    }

    @Nullable
    public OpticStyle getOpticStyle() {
        return this.opticStyle;
    }

    public boolean isOptic() {
        return this.opticStyle != null;
    }

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> tooltipComponents, TooltipFlag tooltipFlag) {
        tooltipComponents.add(
                Component.translatable("tooltip.villagerwarfare.attachment_slot", Component.translatable(this.slotType.translationKey()))
                        .withStyle(ChatFormatting.GOLD)
        );
        if (this.opticStyle != null) {
            tooltipComponents.add(
                    Component.translatable("tooltip.villagerwarfare.attachment_optic_zoom", this.opticStyle.zoomLabel())
                            .withStyle(ChatFormatting.AQUA)
            );
            if (this.opticStyle.swayAmplitudeDeg() > 0.0F) {
                tooltipComponents.add(
                        Component.translatable("tooltip.villagerwarfare.attachment_optic_breath")
                                .withStyle(ChatFormatting.DARK_AQUA)
                );
            }
        }
        if (this.bonusMagazineSize > 0) {
            tooltipComponents.add(
                    Component.translatable("tooltip.villagerwarfare.attachment_mag", this.bonusMagazineSize)
                            .withStyle(ChatFormatting.GREEN)
            );
        }
        if (this.suppressed) {
            tooltipComponents.add(
                    Component.translatable("tooltip.villagerwarfare.attachment_suppressed")
                            .withStyle(ChatFormatting.AQUA)
            );
        }
        if (this.spreadMultiplier < 0.999F) {
            int pct = Math.round((1.0F - this.spreadMultiplier) * 100.0F);
            String spreadKey = this.slotType == AttachmentType.OPTIC
                    ? "tooltip.villagerwarfare.attachment_ads_spread"
                    : "tooltip.villagerwarfare.attachment_spread";
            tooltipComponents.add(
                    Component.translatable(spreadKey, pct)
                            .withStyle(ChatFormatting.GREEN)
            );
        }
        if (this.recoilMultiplier < 0.999F) {
            int pct = Math.round((1.0F - this.recoilMultiplier) * 100.0F);
            tooltipComponents.add(
                    Component.translatable("tooltip.villagerwarfare.attachment_recoil", pct)
                            .withStyle(ChatFormatting.GREEN)
            );
        }
        tooltipComponents.add(
                Component.translatable("tooltip.villagerwarfare.attachment_usage")
                        .withStyle(ChatFormatting.GRAY)
        );
    }
}
