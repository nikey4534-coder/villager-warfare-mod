package com.villagerwarfare.item;

import com.villagerwarfare.entity.common.Faction;
import com.villagerwarfare.entity.common.IFactionUnit;
import com.villagerwarfare.entity.common.ISquadCommandable;
import com.villagerwarfare.entity.common.SquadOrderMode;
import com.villagerwarfare.registry.ModAttachments;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;

public class TacticalBatonItem extends Item {
    private static final double COMMAND_RANGE = 48.0D;
    private static final double COMMAND_RANGE_SQR = COMMAND_RANGE * COMMAND_RANGE;
    private static final int MOVE_RING_PARTICLES = 12;
    private static final double MOVE_RING_RADIUS = 0.85D;
    private static final double PARTICLE_VIEW_RANGE_SQR = 64.0D * 64.0D;

    public TacticalBatonItem(Properties properties) {
        super(properties);
    }

    @Override
    public InteractionResult useOn(UseOnContext context) {
        Player player = context.getPlayer();
        if (player == null) {
            return InteractionResult.PASS;
        }
        Level level = context.getLevel();
        if (level instanceof ServerLevel serverLevel) {
            if (player.isShiftKeyDown()) {
                issueFollowOrder(serverLevel, player);
            } else {
                issueMoveOrder(serverLevel, player, context.getClickedPos().above());
            }
        }
        return InteractionResult.sidedSuccess(level.isClientSide);
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand usedHand) {
        ItemStack stack = player.getItemInHand(usedHand);
        if (player.isShiftKeyDown()) {
            if (!level.isClientSide) {
                Faction current = player.getData(ModAttachments.FACTION);
                Faction next = current.nextPlayableFaction();
                player.setData(ModAttachments.FACTION, next);
                player.displayClientMessage(
                        Component.translatable("message.villagerwarfare.faction_switched", next.displayName()),
                        true
                );
            }
            return InteractionResultHolder.sidedSuccess(stack, level.isClientSide);
        }

        HitResult hit = player.pick(COMMAND_RANGE, 0.0F, false);
        if (hit.getType() == HitResult.Type.BLOCK && hit instanceof BlockHitResult blockHit) {
            if (level instanceof ServerLevel serverLevel) {
                issueMoveOrder(serverLevel, player, blockHit.getBlockPos().above());
            }
            return InteractionResultHolder.sidedSuccess(stack, level.isClientSide);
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
            if (target instanceof ISquadCommandable commandable) {
                commandable.assignCommander(player.getUUID());
                if (commandable.requiresExplicitCommandBinding()) {
                    player.displayClientMessage(
                            Component.translatable("message.villagerwarfare.tank_bound", target.getDisplayName(), commanderFaction.displayName()),
                            true
                    );
                    player.level().playSound(
                            null,
                            target.getX(),
                            target.getY() + 1.5D,
                            target.getZ(),
                            SoundEvents.EXPERIENCE_ORB_PICKUP,
                            SoundSource.PLAYERS,
                            0.55F,
                            1.15F
                    );
                    return InteractionResult.sidedSuccess(false);
                }
                if (commandable.getSquadOrderMode() == SquadOrderMode.NONE) {
                    commandable.setSquadFollow();
                }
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
        tooltipComponents.add(Component.translatable("item.villagerwarfare.tactical_baton.controls").withStyle(ChatFormatting.DARK_GRAY));
    }

    private static List<ISquadCommandable> findCommandableUnits(ServerLevel level, Player player) {
        Faction playerFaction = IFactionUnit.resolveFaction(player);
        UUID playerUuid = player.getUUID();
        AABB area = player.getBoundingBox().inflate(COMMAND_RANGE);
        List<LivingEntity> candidates = level.getEntitiesOfClass(LivingEntity.class, area, entity -> {
            if (!(entity instanceof ISquadCommandable unit)) {
                return false;
            }
            if (!entity.isAlive() || entity.distanceToSqr(player) > COMMAND_RANGE_SQR) {
                return false;
            }
            if (playerFaction.isHostileTo(unit.getFaction())) {
                return false;
            }
            UUID commander = unit.getCommanderUuid();
            if (playerUuid.equals(commander)) {
                return true;
            }
            return !unit.requiresExplicitCommandBinding()
                    && commander == null
                    && playerFaction.isAlliedTo(unit.getFaction());
        });
        List<ISquadCommandable> result = new ArrayList<>(candidates.size());
        for (LivingEntity candidate : candidates) {
            result.add((ISquadCommandable) candidate);
        }
        return result;
    }

    private static void issueFollowOrder(ServerLevel level, Player player) {
        List<ISquadCommandable> squad = findCommandableUnits(level, player);
        if (squad.isEmpty()) {
            player.displayClientMessage(Component.translatable("message.villagerwarfare.squad_none_nearby"), true);
            return;
        }
        UUID playerUuid = player.getUUID();
        for (ISquadCommandable unit : squad) {
            if (unit.getCommanderUuid() == null) {
                unit.assignCommander(playerUuid);
            }
            unit.setSquadFollow();
        }
        player.displayClientMessage(
                Component.translatable("message.villagerwarfare.squad_follow_order", squad.size()),
                true
        );
    }

    private static void issueMoveOrder(ServerLevel level, Player player, BlockPos targetPos) {
        List<ISquadCommandable> squad = findCommandableUnits(level, player);
        if (squad.isEmpty()) {
            player.displayClientMessage(Component.translatable("message.villagerwarfare.squad_none_nearby"), true);
            return;
        }
        UUID playerUuid = player.getUUID();
        for (ISquadCommandable unit : squad) {
            if (unit.getCommanderUuid() == null) {
                unit.assignCommander(playerUuid);
            }
            unit.setSquadMoveTo(targetPos);
        }

        double centerX = targetPos.getX() + 0.5D;
        double centerY = targetPos.getY() + 0.2D;
        double centerZ = targetPos.getZ() + 0.5D;
        for (int i = 0; i < MOVE_RING_PARTICLES; i++) {
            double angle = (Math.PI * 2.0D * i) / MOVE_RING_PARTICLES;
            double px = centerX + Math.cos(angle) * MOVE_RING_RADIUS;
            double pz = centerZ + Math.sin(angle) * MOVE_RING_RADIUS;
            for (ServerPlayer viewer : level.players()) {
                if (viewer.distanceToSqr(centerX, centerY, centerZ) <= PARTICLE_VIEW_RANGE_SQR) {
                    level.sendParticles(viewer, ParticleTypes.HAPPY_VILLAGER, true, px, centerY, pz, 1, 0.0D, 0.02D, 0.0D, 0.0D);
                }
            }
        }

        level.playSound(
                null,
                player.getX(),
                player.getY(),
                player.getZ(),
                SoundEvents.EXPERIENCE_ORB_PICKUP,
                SoundSource.PLAYERS,
                0.5F,
                1.25F
        );
        player.displayClientMessage(
                Component.translatable(
                        "message.villagerwarfare.squad_move_order",
                        squad.size(),
                        targetPos.getX(),
                        targetPos.getY(),
                        targetPos.getZ()
                ),
                true
        );
    }
}
