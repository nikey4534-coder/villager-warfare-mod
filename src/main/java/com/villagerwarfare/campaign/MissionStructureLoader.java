package com.villagerwarfare.campaign;

import com.villagerwarfare.VillagerWarfareMod;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Clearable;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructurePlaceSettings;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplateManager;
import net.minecraft.world.phys.AABB;

/**
 * Loads and places multi-part campaign structure templates cleanly without leaking forced-chunk tickets.
 */
public final class MissionStructureLoader {
    public static final String MISSION_ENTITY_TAG = "vw_mission_entity";

    private static final int CLEAR_FLAGS = Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE | Block.UPDATE_SUPPRESS_DROPS;

    private record ResolvedPart(StructureTemplate template, BlockPos offset) {
    }

    /**
     * Validates all structure parts, loads covering chunks via {@link ServerLevel#getChunk(int, int)}
     * (no persistent chunk tickets), optionally clears the bounding box and tagged mission entities,
     * and places every template part relative to {@code origin}.
     */
    public static boolean placeMission(
            ServerLevel level,
            BlockPos origin,
            MissionDefinition definition,
            boolean clearArea
    ) {
        if (!definition.isValid()) {
            return false;
        }

        StructureTemplateManager structureManager = level.getStructureManager();
        List<ResolvedPart> resolvedParts = new ArrayList<>(definition.structureParts.size());
        for (MissionDefinition.StructurePart part : definition.structureParts) {
            if (part == null || part.template == null || part.offset == null || part.offset.length < 3) {
                VillagerWarfareMod.LOGGER.warn("Invalid structure part entry in mission '{}'.", definition.id);
                return false;
            }
            ResourceLocation templateId = ResourceLocation.tryParse(part.template);
            if (templateId == null) {
                VillagerWarfareMod.LOGGER.warn("Malformed campaign structure template ID: {}", part.template);
                return false;
            }
            Optional<StructureTemplate> templateOpt = structureManager.get(templateId);
            if (templateOpt.isEmpty()) {
                VillagerWarfareMod.LOGGER.warn("Missing campaign structure template: {}", templateId);
                return false;
            }
            resolvedParts.add(new ResolvedPart(
                    templateOpt.get(),
                    new BlockPos(part.offset[0], part.offset[1], part.offset[2])
            ));
        }

        int sizeX = definition.sizeX();
        int sizeY = definition.sizeY();
        int sizeZ = definition.sizeZ();
        loadCoveringChunks(level, origin, sizeX, sizeZ);

        if (clearArea) {
            clearBoundingBox(level, origin, sizeX, sizeY, sizeZ);
            discardMissionEntities(level, origin, sizeX, sizeY, sizeZ);
        }

        StructurePlaceSettings settings = new StructurePlaceSettings().setIgnoreEntities(true);
        for (ResolvedPart part : resolvedParts) {
            BlockPos partOrigin = origin.offset(part.offset());
            part.template().placeInWorld(level, partOrigin, partOrigin, settings, level.random, Block.UPDATE_CLIENTS);
        }
        return true;
    }

    public static void discardMissionEntities(ServerLevel level, BlockPos origin, MissionDefinition definition) {
        if (!definition.isValid()) {
            return;
        }
        discardMissionEntities(level, origin, definition.sizeX(), definition.sizeY(), definition.sizeZ());
    }

    public static void ensureChunkLoaded(ServerLevel level, BlockPos pos) {
        level.getChunk(pos.getX() >> 4, pos.getZ() >> 4);
    }

    private static void loadCoveringChunks(ServerLevel level, BlockPos origin, int sizeX, int sizeZ) {
        int minCx = origin.getX() >> 4;
        int maxCx = (origin.getX() + sizeX - 1) >> 4;
        int minCz = origin.getZ() >> 4;
        int maxCz = (origin.getZ() + sizeZ - 1) >> 4;
        for (int cx = minCx; cx <= maxCx; cx++) {
            for (int cz = minCz; cz <= maxCz; cz++) {
                level.getChunk(cx, cz);
            }
        }
    }

    private static void clearBoundingBox(ServerLevel level, BlockPos origin, int sizeX, int sizeY, int sizeZ) {
        int minY = Math.max(level.getMinBuildHeight(), origin.getY());
        int maxY = Math.min(level.getMaxBuildHeight() - 1, origin.getY() + sizeY - 1);
        BlockState air = Blocks.AIR.defaultBlockState();
        BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();

        for (int dx = 0; dx < sizeX; dx++) {
            int x = origin.getX() + dx;
            for (int dz = 0; dz < sizeZ; dz++) {
                int z = origin.getZ() + dz;
                for (int y = minY; y <= maxY; y++) {
                    cursor.set(x, y, z);
                    BlockState existing = level.getBlockState(cursor);
                    if (existing.isAir()) {
                        continue;
                    }
                    if (existing.hasBlockEntity()) {
                        BlockEntity blockEntity = level.getBlockEntity(cursor);
                        Clearable.tryClear(blockEntity);
                    }
                    level.setBlock(cursor, air, CLEAR_FLAGS);
                }
            }
        }
    }

    private static void discardMissionEntities(ServerLevel level, BlockPos origin, int sizeX, int sizeY, int sizeZ) {
        AABB bounds = new AABB(
                origin.getX(),
                origin.getY(),
                origin.getZ(),
                origin.getX() + sizeX,
                origin.getY() + sizeY,
                origin.getZ() + sizeZ
        ).inflate(16.0D, 16.0D, 16.0D);

        List<Entity> existing = level.getEntities(
                (Entity) null,
                bounds,
                entity -> !(entity instanceof Player) && entity.getTags().contains(MISSION_ENTITY_TAG)
        );
        for (Entity entity : existing) {
            entity.discard();
        }
    }

    private MissionStructureLoader() {
    }
}
