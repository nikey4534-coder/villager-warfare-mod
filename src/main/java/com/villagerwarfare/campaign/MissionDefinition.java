package com.villagerwarfare.campaign;

import com.google.gson.Gson;
import com.google.gson.JsonParseException;
import com.villagerwarfare.VillagerWarfareMod;
import java.io.IOException;
import java.io.Reader;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.packs.resources.Resource;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/**
 * Data-driven campaign mission definition loaded from
 * {@code data/villagerwarfare/campaign/<id>.json}.
 */
public final class MissionDefinition {
    public static final String MISSION1_ALIAS = "mission1";
    public static final String MISSION1_ID = "mission1_quarry_rescue";

    private static final Gson GSON = new Gson();

    public String id;
    public String titleKey;
    public int[] size;
    public int groundYOffset;
    public List<StructurePart> structureParts;
    public SpawnPoint playerSpawn;
    public List<SquadSpec> initialSquad;
    public Map<String, List<SquadSpec>> reinforcements;
    public Map<String, List<int[]>> doors;
    public List<HostageGroup> hostageGroups;
    public List<int[]> barrels;
    public List<int[]> totems;
    public List<SupplyCrateSpec> supplyCrates;
    public Map<String, BoxSpec> triggers;
    public Map<String, List<EnemySpec>> waves;

    public static final class StructurePart {
        public String template;
        public int[] offset;
    }

    public static final class SpawnPoint {
        public double x;
        public double y;
        public double z;
        public float yaw;
    }

    public static final class SquadSpec {
        public String type;
        public double x;
        public double y;
        public double z;
    }

    public static final class HostageGroup {
        public String id;
        public List<HostageSpec> members;
    }

    public static final class HostageSpec {
        public double x;
        public double y;
        public double z;
        public boolean leader;
    }

    public static final class SupplyCrateSpec {
        public String id;
        public int[] pos;
        @Nullable
        public String lockedUntilRescue;
    }

    public static final class BoxSpec {
        public int[] min;
        public int[] max;

        public boolean intersects(BlockPos origin, AABB entityBox) {
            if (this.min == null || this.max == null || this.min.length < 3 || this.max.length < 3) {
                return false;
            }
            double minX = origin.getX() + Math.min(this.min[0], this.max[0]);
            double minY = origin.getY() + Math.min(this.min[1], this.max[1]);
            double minZ = origin.getZ() + Math.min(this.min[2], this.max[2]);
            double maxX = origin.getX() + Math.max(this.min[0], this.max[0]) + 1.0D;
            double maxY = origin.getY() + Math.max(this.min[1], this.max[1]) + 1.0D;
            double maxZ = origin.getZ() + Math.max(this.min[2], this.max[2]) + 1.0D;
            return entityBox.intersects(minX, minY, minZ, maxX, maxY, maxZ);
        }
    }

    public static final class EnemySpec {
        public String kind;
        public double x;
        public double y;
        public double z;
        public boolean holdPosition;
    }

    public static String resolveId(@Nullable String rawId) {
        if (rawId == null) {
            return "";
        }
        String normalized = rawId.trim().toLowerCase(Locale.ROOT);
        if (MISSION1_ALIAS.equals(normalized)) {
            return MISSION1_ID;
        }
        return normalized;
    }

    public static Optional<MissionDefinition> load(MinecraftServer server, String rawId) {
        String resolvedId = resolveId(rawId);
        if (resolvedId.isEmpty()) {
            return Optional.empty();
        }
        String path = "campaign/" + resolvedId + ".json";
        if (!ResourceLocation.isValidPath(path)) {
            return Optional.empty();
        }
        ResourceLocation location = VillagerWarfareMod.id(path);
        Optional<Resource> resourceOpt = server.getResourceManager().getResource(location);
        if (resourceOpt.isEmpty()) {
            return Optional.empty();
        }
        try (Reader reader = resourceOpt.get().openAsReader()) {
            MissionDefinition definition = GSON.fromJson(reader, MissionDefinition.class);
            if (definition == null || !definition.isValid()) {
                VillagerWarfareMod.LOGGER.warn("Campaign mission definition '{}' is missing required fields.", location);
                return Optional.empty();
            }
            if (definition.id == null || definition.id.isBlank()) {
                definition.id = resolvedId;
            }
            if (definition.titleKey == null || definition.titleKey.isBlank()) {
                definition.titleKey = "campaign.villagerwarfare.mission1.title";
            }
            return Optional.of(definition);
        } catch (IOException | JsonParseException ex) {
            VillagerWarfareMod.LOGGER.warn("Failed to load campaign mission definition '{}'.", location, ex);
            return Optional.empty();
        }
    }

    public boolean isValid() {
        return this.size != null
                && this.size.length == 3
                && this.size[0] > 0
                && this.size[1] > 0
                && this.size[2] > 0
                && this.structureParts != null
                && !this.structureParts.isEmpty();
    }

    public int sizeX() {
        return this.size[0];
    }

    public int sizeY() {
        return this.size[1];
    }

    public int sizeZ() {
        return this.size[2];
    }

    public BlockPos toBlockPos(BlockPos origin, int[] rel) {
        return origin.offset(rel[0], rel[1], rel[2]);
    }

    public Vec3 toWorldVec(BlockPos origin, double relX, double relY, double relZ) {
        return new Vec3(origin.getX() + relX, origin.getY() + relY, origin.getZ() + relZ);
    }

    public List<EnemySpec> getWave(String key) {
        if (this.waves == null) {
            return List.of();
        }
        List<EnemySpec> wave = this.waves.get(key);
        return wave != null ? wave : List.of();
    }

    public List<int[]> getDoors(String key) {
        if (this.doors == null) {
            return List.of();
        }
        List<int[]> list = this.doors.get(key);
        return list != null ? list : List.of();
    }

    public List<SquadSpec> getReinforcements(String key) {
        if (this.reinforcements == null) {
            return List.of();
        }
        List<SquadSpec> list = this.reinforcements.get(key);
        return list != null ? list : List.of();
    }
}
