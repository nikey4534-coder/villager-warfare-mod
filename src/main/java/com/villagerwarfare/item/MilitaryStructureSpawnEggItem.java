package com.villagerwarfare.item;

import com.villagerwarfare.config.ModServerConfig;
import com.villagerwarfare.entity.common.Faction;
import com.villagerwarfare.entity.common.IFactionUnit;
import com.villagerwarfare.registry.ModAttachments;
import com.villagerwarfare.world.PlacementSpec;
import com.villagerwarfare.world.StructurePlacementValidator;
import java.util.List;
import java.util.function.Supplier;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.dispenser.BlockSource;
import net.minecraft.core.dispenser.DefaultDispenseItemBehavior;
import net.minecraft.core.dispenser.DispenseItemBehavior;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.stats.Stats;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.DispenserBlock;
import net.minecraft.world.level.block.LevelEvent;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.gameevent.GameEvent;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.DeferredSpawnEggItem;
import org.jetbrains.annotations.Nullable;

/**
 * Spawn/deployment egg for fixed military structures (turrets, emplacements) that enforces
 * dimensional clearance, flat solid foundation, liquid exclusion, and grid-aligned positioning.
 */
public class MilitaryStructureSpawnEggItem extends DeferredSpawnEggItem {
    private final PlacementSpec placementSpec;

    public MilitaryStructureSpawnEggItem(
            Supplier<? extends EntityType<? extends Mob>> type,
            int backgroundColor,
            int highlightColor,
            PlacementSpec placementSpec,
            Properties props
    ) {
        super(type, backgroundColor, highlightColor, props);
        this.placementSpec = placementSpec;
    }

    public PlacementSpec getPlacementSpec() {
        return this.placementSpec;
    }

    @Override
    public InteractionResult useOn(UseOnContext context) {
        Level level = context.getLevel();
        if (!(level instanceof ServerLevel serverLevel)) {
            return InteractionResult.SUCCESS;
        }

        ItemStack stack = context.getItemInHand();
        Player player = context.getPlayer();
        BlockPos clickedPos = context.getClickedPos();
        Direction clickedFace = context.getClickedFace();
        Vec3 clickLocation = context.getClickLocation();
        EntityType<?> entityType = this.getType(stack);

        Vec3 spawnCenter;
        if (ModServerConfig.REQUIRE_STRUCTURE_PLACEMENT_CHECK.get()) {
            StructurePlacementValidator.ValidationResult result = StructurePlacementValidator.validateAtClick(
                    serverLevel,
                    clickedPos,
                    clickedFace,
                    clickLocation,
                    this.placementSpec
            );
            if (!result.valid()) {
                if (player instanceof ServerPlayer serverPlayer) {
                    notifyFailure(serverLevel, serverPlayer, result, entityType.getDescription(), this.placementSpec);
                }
                return InteractionResult.FAIL;
            }
            StructurePlacementValidator.clearReplaceableBlocks(serverLevel, result.minCorner(), this.placementSpec);
            spawnCenter = result.spawnCenter();
        } else {
            spawnCenter = StructurePlacementValidator.computePreferredSpawnCenter(
                    serverLevel,
                    clickedPos,
                    clickedFace,
                    clickLocation,
                    this.placementSpec
            );
        }

        if (!this.spawnStructure(serverLevel, stack, player, entityType, spawnCenter)) {
            return InteractionResult.PASS;
        }

        if (player == null || !player.getAbilities().instabuild) {
            stack.shrink(1);
        }
        return InteractionResult.CONSUME;
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);
        BlockHitResult hit = getPlayerPOVHitResult(level, player, ClipContext.Fluid.SOURCE_ONLY);
        if (hit.getType() != HitResult.Type.BLOCK) {
            return InteractionResultHolder.pass(stack);
        }
        if (!(level instanceof ServerLevel serverLevel)) {
            return InteractionResultHolder.success(stack);
        }

        BlockPos hitPos = hit.getBlockPos();
        if (level.getBlockState(hitPos).getBlock() instanceof LiquidBlock) {
            if (!this.placementSpec.allowLiquid() && ModServerConfig.REQUIRE_STRUCTURE_PLACEMENT_CHECK.get()) {
                if (player instanceof ServerPlayer serverPlayer) {
                    EntityType<?> entityType = this.getType(stack);
                    StructurePlacementValidator.ValidationResult result = new StructurePlacementValidator.ValidationResult(
                            false,
                            StructurePlacementValidator.FailureReason.LIQUID_BLOCKED,
                            hitPos,
                            Vec3.atBottomCenterOf(hitPos),
                            List.of(hitPos)
                    );
                    notifyFailure(serverLevel, serverPlayer, result, entityType.getDescription(), this.placementSpec);
                }
                return InteractionResultHolder.fail(stack);
            }
        }
        return InteractionResultHolder.pass(stack);
    }

    @Override
    protected DispenseItemBehavior createDispenseBehavior() {
        return new DefaultDispenseItemBehavior() {
            @Override
            protected ItemStack execute(BlockSource source, ItemStack stack) {
                ServerLevel level = source.level();
                Direction facing = source.state().getValue(DispenserBlock.FACING);
                BlockPos targetCenter = source.pos().relative(facing);
                EntityType<?> entityType = MilitaryStructureSpawnEggItem.this.getType(stack);
                PlacementSpec spec = MilitaryStructureSpawnEggItem.this.placementSpec;

                BlockPos minCorner = StructurePlacementValidator.computeMinCornerFromCenter(targetCenter, spec);
                Vec3 spawnCenter;
                if (ModServerConfig.REQUIRE_STRUCTURE_PLACEMENT_CHECK.get()) {
                    StructurePlacementValidator.ValidationResult result =
                            StructurePlacementValidator.evaluateFootprint(level, minCorner, spec);
                    if (!result.valid()) {
                        level.levelEvent(LevelEvent.SOUND_DISPENSER_FAIL, source.pos(), 0);
                        return stack;
                    }
                    StructurePlacementValidator.clearReplaceableBlocks(level, result.minCorner(), spec);
                    spawnCenter = result.spawnCenter();
                } else {
                    spawnCenter = new Vec3(
                            minCorner.getX() + spec.widthX() * 0.5D,
                            minCorner.getY(),
                            minCorner.getZ() + spec.depthZ() * 0.5D
                    );
                }

                if (MilitaryStructureSpawnEggItem.this.spawnStructure(level, stack, null, entityType, spawnCenter)) {
                    stack.shrink(1);
                }
                return stack;
            }
        };
    }

    private boolean spawnStructure(
            ServerLevel serverLevel,
            ItemStack stack,
            @Nullable Player player,
            EntityType<?> entityType,
            Vec3 spawnCenter
    ) {
        Entity entity = entityType.create(serverLevel);
        if (entity == null) {
            return false;
        }

        entity.moveTo(spawnCenter.x, spawnCenter.y, spawnCenter.z, 0.0F, 0.0F);
        if (entity instanceof Mob mob) {
            mob.finalizeSpawn(
                    serverLevel,
                    serverLevel.getCurrentDifficultyAt(BlockPos.containing(spawnCenter)),
                    MobSpawnType.SPAWN_EGG,
                    null
            );
        }
        if (stack.has(DataComponents.CUSTOM_NAME)) {
            entity.setCustomName(stack.getHoverName());
        }
        if (player != null && entity instanceof IFactionUnit unit) {
            Faction commanderFaction = player.getData(ModAttachments.FACTION);
            if (commanderFaction != Faction.NEUTRAL) {
                unit.setFaction(commanderFaction);
            }
        }

        serverLevel.addFreshEntityWithPassengers(entity);
        serverLevel.gameEvent(player, GameEvent.ENTITY_PLACE, BlockPos.containing(spawnCenter));
        serverLevel.playSound(
                null,
                spawnCenter.x,
                spawnCenter.y,
                spawnCenter.z,
                SoundEvents.ANVIL_PLACE,
                SoundSource.BLOCKS,
                0.55F,
                1.25F
        );
        if (player != null) {
            player.awardStat(Stats.ITEM_USED.get(this));
        }
        return true;
    }

    private static void notifyFailure(
            ServerLevel serverLevel,
            ServerPlayer player,
            StructurePlacementValidator.ValidationResult result,
            Component structureName,
            PlacementSpec spec
    ) {
        player.displayClientMessage(result.buildFailureMessage(structureName, spec), true);
        StructurePlacementValidator.sendFailureParticles(serverLevel, player, result, spec);
        serverLevel.playSound(
                null,
                player.getX(),
                player.getY(),
                player.getZ(),
                SoundEvents.VILLAGER_NO,
                SoundSource.PLAYERS,
                0.85F,
                1.0F
        );
    }

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> tooltipComponents, TooltipFlag tooltipFlag) {
        tooltipComponents.add(
                Component.translatable(
                        "item.villagerwarfare.structure.placement_hint",
                        this.placementSpec.dimensionsText(),
                        this.placementSpec.footprintText()
                ).withStyle(ChatFormatting.YELLOW)
        );
    }
}
