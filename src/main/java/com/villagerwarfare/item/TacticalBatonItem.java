package com.villagerwarfare.item;

import com.villagerwarfare.entity.common.Faction;
import com.villagerwarfare.entity.common.IFactionUnit;
import com.villagerwarfare.registry.ModAttachments;
import java.util.List;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.level.Level;

public class TacticalBatonItem extends Item {
    public TacticalBatonItem(Properties properties) {
        super(properties);
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand usedHand) {
        ItemStack stack = player.getItemInHand(usedHand);
        if (!level.isClientSide && player.isShiftKeyDown()) {
            Faction current = player.getData(ModAttachments.FACTION);
            Faction next = current.nextPlayableFaction();
            player.setData(ModAttachments.FACTION, next);
            player.displayClientMessage(
                    Component.translatable("message.villagerwarfare.faction_switched", next.displayName()),
                    true
            );
            return InteractionResultHolder.sidedSuccess(stack, false);
        }
        return InteractionResultHolder.pass(stack);
    }

    @Override
    public InteractionResult interactLivingEntity(ItemStack stack, Player player, LivingEntity target, InteractionHand usedHand) {
        if (!player.level().isClientSide) {
            Faction commanderFaction = player.getData(ModAttachments.FACTION);
            if (commanderFaction == Faction.NEUTRAL) {
                commanderFaction = Faction.EMERALD;
                player.setData(ModAttachments.FACTION, commanderFaction);
            }
            if (target instanceof IFactionUnit unit) {
                unit.setFaction(commanderFaction);
            } else {
                target.setData(ModAttachments.FACTION, commanderFaction);
            }
            player.displayClientMessage(
                    Component.translatable("message.villagerwarfare.unit_assigned", target.getDisplayName(), commanderFaction.displayName()),
                    true
            );
        }
        return InteractionResult.sidedSuccess(player.level().isClientSide);
    }

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> tooltipComponents, TooltipFlag tooltipFlag) {
        tooltipComponents.add(Component.translatable("item.villagerwarfare.tactical_baton.desc").withStyle(ChatFormatting.GRAY));
    }
}
