package com.villagerwarfare.world;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;

/**
 * Validates whether a target site satisfies space clearance, solid flat foundation, liquid exclusion,
 * world bounds, and entity non-overlap rules for a deployable military structure.
 */
public final class StructurePlacementValidator {
    private static final DustParticleOptions ERROR_DUST = new DustParticleOptions(new Vector3f(1.0F, 0.18F, 0.18F), 1.25F);
    private static final DustParticleOptions OUTLINE_DUST = new DustParticleOptions(new Vector3f(1.0F, 0.65F, 0.12F), 0.95F);

    public enum FailureReason {
        OUT_OF_WORLD("message.villagerwarfare.placement.out_of_world"),
        NO_FOUNDATION("message.villagerwarfare.placement.no_foundation"),
        LIQUID_BLOCKED("message.villagerwarfare.placement.liquid"),
        SPACE_BLOCKED("message.villagerwarfare.placement.space_blocked"),
        ENTITY_OVERLAP("message.villagerwarfare.placement.entity_overlap");

        private final String translationKey;

        FailureReason(String translationKey) {
            this.translationKey = translationKey;
        }

        public String translationKey() {
            return this.translationKey;
        }
    }

    public record ValidationResult(
            boolean valid,
            @Nullable FailureReason failureReason,
            BlockPos minCorner,
            Vec3 spawnCenter,
            List<BlockPos> problemPositions
    ) {
        public Component buildFailureMessage(Component structureName, PlacementSpec spec) {
            if (this.failureReason == null) {
                return Component.empty();
            }
            return switch (this.failureReason) {
                case NO_FOUNDATION -> Component.translatable(
                        this.failureReason.translationKey(),
                        structureName,
                        spec.footprintText()
                ).withStyle(ChatFormatting.RED);
                case SPACE_BLOCKED, ENTITY_OVERLAP -> Component.translatable(
                        this.failureReason.translationKey(),
                        structureName,
                        spec.dimensionsText()
                ).withStyle(ChatFormatting.RED);
                case LIQUID_BLOCKED, OUT_OF_WORLD -> Component.translatable(
                        this.failureReason.translationKey(),
                        structureName
                ).withStyle(ChatFormatting.RED);
            };
        }
    }

    /**
     * Computes candidate grid-aligned footprints around the clicked anchor block and returns the first valid site,
     * or the failure diagnostics of the preferred candidate if none qualify.
     */
    public static ValidationResult validateAtClick(
            Level level,
            BlockPos clickedPos,
            Direction clickedFace,
            Vec3 clickLocation,
            PlacementSpec spec
    ) {
        BlockPos anchorPos = resolveAnchorPos(level, clickedPos, clickedFace);
        List<BlockPos> candidates = buildCandidates(anchorPos, clickLocation, spec);
        ValidationResult preferredFailure = null;

        for (BlockPos minCorner : candidates) {
            ValidationResult result = evaluateFootprint(level, minCorner, spec);
            if (result.valid()) {
                return result;
            }
            if (preferredFailure == null) {
                preferredFailure = result;
            }
        }

        return preferredFailure != null
                ? preferredFailure
                : evaluateFootprint(level, anchorPos, spec);
    }

    /**
     * Computes the grid-aligned preferred spawn center without enforcing restrictions (used when validation config is disabled).
     */
    public static Vec3 computePreferredSpawnCenter(
            Level level,
            BlockPos clickedPos,
            Direction clickedFace,
            Vec3 clickLocation,
            PlacementSpec spec
    ) {
        BlockPos anchorPos = resolveAnchorPos(level, clickedPos, clickedFace);
        BlockPos preferredMin = buildCandidates(anchorPos, clickLocation, spec).get(0);
        return toSpawnCenter(preferredMin, spec);
    }

    public static BlockPos computeMinCornerFromCenter(BlockPos centerPos, PlacementSpec spec) {
        return new BlockPos(
                centerPos.getX() - (spec.widthX() / 2),
                centerPos.getY(),
                centerPos.getZ() - (spec.depthZ() / 2)
        );
    }

    private static BlockPos resolveAnchorPos(Level level, BlockPos clickedPos, Direction clickedFace) {
        BlockState clickedState = level.getBlockState(clickedPos);
        return clickedState.getCollisionShape(level, clickedPos).isEmpty()
                ? clickedPos
                : clickedPos.relative(clickedFace);
    }

    private static List<BlockPos> buildCandidates(BlockPos anchorPos, Vec3 clickLocation, PlacementSpec spec) {
        Set<BlockPos> ordered = new LinkedHashSet<>();
        int baseY = anchorPos.getY();

        int prefMinX = preferredMinCoord(anchorPos.getX(), clickLocation.x, spec.widthX());
        int prefMinZ = preferredMinCoord(anchorPos.getZ(), clickLocation.z, spec.depthZ());
        ordered.add(new BlockPos(prefMinX, baseY, prefMinZ));

        for (int dx = -(spec.widthX() - 1); dx <= 0; dx++) {
            for (int dz = -(spec.depthZ() - 1); dz <= 0; dz++) {
                ordered.add(new BlockPos(anchorPos.getX() + dx, baseY, anchorPos.getZ() + dz));
            }
        }
        return new ArrayList<>(ordered);
    }

    private static int preferredMinCoord(int blockCoord, double hitCoord, int span) {
        if (span <= 1) {
            return blockCoord;
        }
        if (span % 2 == 1) {
            return blockCoord - (span / 2);
        }
        double frac = hitCoord - Math.floor(hitCoord);
        int half = span / 2;
        return frac >= 0.5D ? blockCoord - (half - 1) : blockCoord - half;
    }

    public static ValidationResult evaluateFootprint(Level level, BlockPos minCorner, PlacementSpec spec) {
        Vec3 spawnCenter = toSpawnCenter(minCorner, spec);
        int minX = minCorner.getX();
        int minY = minCorner.getY();
        int minZ = minCorner.getZ();

        // 1. World height bounds check (including foundation layer if required)
        if (!level.isInWorldBounds(minCorner)
                || !level.isInWorldBounds(new BlockPos(minX + spec.widthX() - 1, minY + spec.heightY() - 1, minZ + spec.depthZ() - 1))
                || (spec.requireSolidFoundation() && !level.isInWorldBounds(new BlockPos(minX, minY - 1, minZ)))) {
            return new ValidationResult(false, FailureReason.OUT_OF_WORLD, minCorner, spawnCenter, List.of(minCorner));
        }

        List<BlockPos> liquidBlocks = new ArrayList<>();
        List<BlockPos> obstructingBlocks = new ArrayList<>();

        // 2 & 3. Volume clearance & liquid check across W x H x D
        for (int dy = 0; dy < spec.heightY(); dy++) {
            for (int dx = 0; dx < spec.widthX(); dx++) {
                for (int dz = 0; dz < spec.depthZ(); dz++) {
                    BlockPos pos = new BlockPos(minX + dx, minY + dy, minZ + dz);
                    BlockState state = level.getBlockState(pos);
                    if (!spec.allowLiquid() && !state.getFluidState().isEmpty()) {
                        liquidBlocks.add(pos);
                        continue;
                    }
                    boolean clear = state.isAir()
                            || (state.canBeReplaced() && state.getCollisionShape(level, pos).isEmpty());
                    if (!clear) {
                        obstructingBlocks.add(pos);
                    }
                }
            }
        }

        if (!obstructingBlocks.isEmpty()) {
            return new ValidationResult(false, FailureReason.SPACE_BLOCKED, minCorner, spawnCenter, obstructingBlocks);
        }
        if (!liquidBlocks.isEmpty()) {
            return new ValidationResult(false, FailureReason.LIQUID_BLOCKED, minCorner, spawnCenter, liquidBlocks);
        }

        // 4. Flat solid foundation check on layer minY - 1
        if (spec.requireSolidFoundation()) {
            List<BlockPos> badFoundation = new ArrayList<>();
            int floorY = minY - 1;
            for (int dx = 0; dx < spec.widthX(); dx++) {
                for (int dz = 0; dz < spec.depthZ(); dz++) {
                    BlockPos floorPos = new BlockPos(minX + dx, floorY, minZ + dz);
                    BlockState floorState = level.getBlockState(floorPos);
                    if (!floorState.isFaceSturdy(level, floorPos, Direction.UP)
                            || !floorState.getFluidState().isEmpty()) {
                        badFoundation.add(floorPos);
                    }
                }
            }
            if (!badFoundation.isEmpty()) {
                return new ValidationResult(false, FailureReason.NO_FOUNDATION, minCorner, spawnCenter, badFoundation);
            }
        }

        // 5. Entity overlap check within footprint volume
        AABB volumeBox = new AABB(
                minX + 0.05D,
                minY + 0.05D,
                minZ + 0.05D,
                minX + spec.widthX() - 0.05D,
                minY + spec.heightY() - 0.05D,
                minZ + spec.depthZ() - 0.05D
        );
        List<Entity> blockers = level.getEntities(
                (Entity) null,
                volumeBox,
                entity -> entity.isAlive() && !entity.isSpectator() && entity.blocksBuilding
        );
        if (!blockers.isEmpty()) {
            List<BlockPos> entityBlocks = new ArrayList<>();
            for (Entity blocker : blockers) {
                entityBlocks.add(blocker.blockPosition());
            }
            return new ValidationResult(false, FailureReason.ENTITY_OVERLAP, minCorner, spawnCenter, entityBlocks);
        }

        return new ValidationResult(true, null, minCorner, spawnCenter, List.of());
    }

    /**
     * Clears non-air replaceable foliage/snow inside the validated volume before spawning the structure.
     */
    public static void clearReplaceableBlocks(ServerLevel level, BlockPos minCorner, PlacementSpec spec) {
        int minX = minCorner.getX();
        int minY = minCorner.getY();
        int minZ = minCorner.getZ();
        for (int dy = 0; dy < spec.heightY(); dy++) {
            for (int dx = 0; dx < spec.widthX(); dx++) {
                for (int dz = 0; dz < spec.depthZ(); dz++) {
                    BlockPos pos = new BlockPos(minX + dx, minY + dy, minZ + dz);
                    BlockState state = level.getBlockState(pos);
                    if (!state.isAir() && state.canBeReplaced() && state.getCollisionShape(level, pos).isEmpty()) {
                        level.removeBlock(pos, false);
                    }
                }
            }
        }
    }

    /**
     * Highlights offending blocks (obstructions / missing foundation) and the required W x H x D boundary box
     * directly to the player with red/amber dust particles.
     */
    public static void sendFailureParticles(
            ServerLevel level,
            ServerPlayer player,
            ValidationResult result,
            PlacementSpec spec
    ) {
        int shown = 0;
        for (BlockPos pos : result.problemPositions()) {
            if (shown++ >= 24) {
                break;
            }
            sendErrorParticleAt(level, player, pos);
        }

        BlockPos min = result.minCorner();
        double x0 = min.getX();
        double y0 = min.getY();
        double z0 = min.getZ();
        double x1 = x0 + spec.widthX();
        double y1 = y0 + spec.heightY();
        double z1 = z0 + spec.depthZ();

        double[][] corners = {
                {x0, y0, z0}, {x1, y0, z0}, {x0, y0, z1}, {x1, y0, z1},
                {x0, y1, z0}, {x1, y1, z0}, {x0, y1, z1}, {x1, y1, z1}
        };
        for (double[] c : corners) {
            level.sendParticles(player, OUTLINE_DUST, true, c[0], c[1] + 0.05D, c[2], 1, 0.0D, 0.0D, 0.0D, 0.0D);
        }
    }

    public static void sendErrorParticleAt(ServerLevel level, ServerPlayer player, BlockPos pos) {
        level.sendParticles(
                player,
                ERROR_DUST,
                true,
                pos.getX() + 0.5D,
                pos.getY() + 0.55D,
                pos.getZ() + 0.5D,
                4,
                0.22D,
                0.22D,
                0.22D,
                0.0D
        );
    }

    private static Vec3 toSpawnCenter(BlockPos minCorner, PlacementSpec spec) {
        return new Vec3(
                minCorner.getX() + spec.widthX() * 0.5D,
                minCorner.getY(),
                minCorner.getZ() + spec.depthZ() * 0.5D
        );
    }

    private StructurePlacementValidator() {
    }
}
