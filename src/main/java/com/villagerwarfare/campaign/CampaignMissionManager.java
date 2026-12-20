package com.villagerwarfare.campaign;

import com.villagerwarfare.VillagerWarfareMod;
import com.villagerwarfare.combat.CustomExplosion;
import com.villagerwarfare.entity.common.Faction;
import com.villagerwarfare.entity.infantry.AbstractInfantryEntity;
import com.villagerwarfare.item.AssaultRifleItem;
import com.villagerwarfare.item.attachment.AttachmentType;
import com.villagerwarfare.registry.ModAttachments;
import com.villagerwarfare.registry.ModDamageTypes;
import com.villagerwarfare.registry.ModEntities;
import com.villagerwarfare.registry.ModItems;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerBossEvent;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.BossEvent;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.goal.RandomStrollGoal;
import net.minecraft.world.entity.ai.goal.RangedCrossbowAttackGoal;
import net.minecraft.world.entity.ai.goal.target.NearestAttackableTargetGoal;
import net.minecraft.world.entity.monster.Evoker;
import net.minecraft.world.entity.monster.Pillager;
import net.minecraft.world.entity.monster.Vex;
import net.minecraft.world.entity.monster.Vindicator;
import net.minecraft.world.entity.npc.Villager;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.raid.Raider;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.alchemy.PotionContents;
import net.minecraft.world.item.alchemy.Potions;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.ServerLevelAccessor;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.FenceGateBlock;
import net.minecraft.world.level.block.LanternBlock;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.neoforged.neoforge.event.entity.ProjectileImpactEvent;
import net.neoforged.neoforge.event.entity.living.FinalizeSpawnEvent;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;
import net.neoforged.neoforge.event.level.BlockEvent;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import org.jetbrains.annotations.Nullable;

/**
 * Coordinates the single active campaign mission: dimension entry/return, spawn suppression,
 * squad/hostage/prop/wave spawning, interactive barrels and totems, progression triggers, and BossBar.
 */
public final class CampaignMissionManager {
    public static final String TAG_ENTITY = MissionStructureLoader.MISSION_ENTITY_TAG;
    public static final String TAG_ALLY = "vw_mission_ally";
    public static final String TAG_ENEMY = "vw_mission_enemy";
    public static final String TAG_HOSTAGE = "vw_mission_hostage";
    private static final String TAG_RUN_PREFIX = "vw_mission_run_";

    private static final String WAVE_CHECKPOINT = "checkpoint";
    private static final String WAVE_SQUARE = "square";
    private static final String WAVE_QUARRY = "quarry";
    private static final String WAVE_CAMP_OUTER = "campOuter";
    private static final String WAVE_CAMP_INNER = "campInner";
    private static final String WAVE_CAMP_BARRACKS = "campBarracks";

    private static final String KEY_PHASE_CHECKPOINT = "campaign.villagerwarfare.phase.checkpoint";
    private static final String KEY_PHASE_SQUARE = "campaign.villagerwarfare.phase.square";
    private static final String KEY_PHASE_QUARRY = "campaign.villagerwarfare.phase.quarry";
    private static final String KEY_PHASE_CAMP = "campaign.villagerwarfare.phase.camp";
    private static final String KEY_PHASE_WARDEN = "campaign.villagerwarfare.phase.warden";

    private static final double BARREL_CHAIN_RADIUS_SQR = 16.0D;
    private static final double ENEMY_FOLLOW_RANGE = 32.0D;
    private static final double ENEMY_VERTICAL_SEARCH = 16.0D;
    private static final double WAVE_ALERT_RADIUS_SQR = 36.0D * 36.0D;
    private static final double WARDEN_MAX_HEALTH = 90.0D;
    private static final float WARDEN_BARRACKS_HP_THRESHOLD = 54.0F;

    private static final Map<UUID, ReturnPoint> RETURN_POINTS = new HashMap<>();

    @Nullable
    private static ActiveMission activeMission;

    public enum StartResult {
        STARTED,
        UNKNOWN_MISSION,
        MISSING_DIMENSION,
        STRUCTURE_MISSING
    }

    private record ReturnPoint(
            ResourceKey<Level> dimension,
            double x,
            double y,
            double z,
            float yaw,
            float pitch
    ) {
    }

    private static final class ActiveMission {
        final String runTag;
        final MissionDefinition definition;
        final BlockPos origin;
        final UUID commanderUuid;
        final int startServerTick;
        final ServerBossEvent bossBar;
        final int totalHostages;
        final int totalTotems;

        final Set<UUID> squadUuids = new LinkedHashSet<>();
        final Map<String, List<UUID>> hostageGroupUuids = new HashMap<>();
        final Map<String, Set<UUID>> waveEnemies = new LinkedHashMap<>();
        final Map<String, Integer> waveInitialCounts = new HashMap<>();
        final Set<String> spawnedWaves = new HashSet<>();
        final Set<BlockPos> activeBarrels = new HashSet<>();
        final List<List<BlockPos>> activeTotems = new ArrayList<>();

        @Nullable
        UUID wardenUuid;
        boolean squareRescued;
        boolean prisonRescued;
        boolean completed;
        int hostagesRescued;
        int totemsDestroyed;
        int completedElapsedSec = -1;
        String currentPhaseKey = KEY_PHASE_CHECKPOINT;

        ActiveMission(
                MissionDefinition definition,
                BlockPos origin,
                UUID commanderUuid,
                int startServerTick,
                int totalHostages,
                int totalTotems
        ) {
            this.runTag = TAG_RUN_PREFIX + UUID.randomUUID();
            this.definition = definition;
            this.origin = origin;
            this.commanderUuid = commanderUuid;
            this.startServerTick = startServerTick;
            this.totalHostages = totalHostages;
            this.totalTotems = totalTotems;
            this.bossBar = new ServerBossEvent(
                    Component.empty(),
                    BossEvent.BossBarColor.BLUE,
                    BossEvent.BossBarOverlay.PROGRESS
            );
        }

        Component buildBossBarTitle() {
            return Component.translatable(
                    "campaign.villagerwarfare.bossbar",
                    Component.translatable(this.currentPhaseKey),
                    this.hostagesRescued,
                    this.totalHostages,
                    this.totemsDestroyed,
                    this.totalTotems
            );
        }

        int totalAliveEnemies() {
            int count = 0;
            for (Set<UUID> set : this.waveEnemies.values()) {
                count += set.size();
            }
            return count;
        }
    }

    public static StartResult startMission(MinecraftServer server, ServerPlayer player, String rawMissionId) {
        Optional<MissionDefinition> defOpt = MissionDefinition.load(server, rawMissionId);
        if (defOpt.isEmpty()) {
            return StartResult.UNKNOWN_MISSION;
        }
        MissionDefinition definition = defOpt.get();

        ServerLevel campaignLevel = server.getLevel(CampaignDimension.KEY);
        if (campaignLevel == null) {
            VillagerWarfareMod.LOGGER.error("Campaign dimension '{}' is not registered.", CampaignDimension.KEY.location());
            return StartResult.MISSING_DIMENSION;
        }

        stopMission(server);
        sweepStaleCampaignEntities(campaignLevel, null);

        if (!CampaignDimension.isCampaignLevel(player.serverLevel())) {
            RETURN_POINTS.put(
                    player.getUUID(),
                    new ReturnPoint(
                            player.serverLevel().dimension(),
                            player.getX(),
                            player.getY(),
                            player.getZ(),
                            player.getYRot(),
                            player.getXRot()
                    )
            );
        }

        BlockPos origin = CampaignDimension.DEFAULT_ORIGIN;
        if (!MissionStructureLoader.placeMission(campaignLevel, origin, definition, true)) {
            return StartResult.STRUCTURE_MISSING;
        }

        campaignLevel.setWeatherParameters(12000, 0, false, false);

        player.setData(ModAttachments.FACTION, Faction.EMERALD);
        player.setHealth(player.getMaxHealth());
        player.getFoodData().setFoodLevel(20);
        player.getFoodData().setSaturation(10.0F);
        player.clearFire();
        player.resetFallDistance();

        int totalHostages = countConfiguredHostages(definition);
        int totalTotems = definition.totems != null ? definition.totems.size() : 0;
        ActiveMission mission = new ActiveMission(
                definition,
                origin,
                player.getUUID(),
                server.getTickCount(),
                totalHostages,
                totalTotems
        );
        // Set activeMission BEFORE teleporting or spawning so EntityJoinLevelEvent rejects stale
        // disk-loaded entities from earlier runs while allowing entities stamped with mission.runTag.
        activeMission = mission;
        mission.bossBar.addPlayer(player);

        Vec3 spawnPos = definition.playerSpawn != null
                ? definition.toWorldVec(origin, definition.playerSpawn.x, definition.playerSpawn.y, definition.playerSpawn.z)
                : Vec3.atBottomCenterOf(origin.offset(8, definition.groundYOffset + 1, 58));
        float spawnYaw = definition.playerSpawn != null ? definition.playerSpawn.yaw : 0.0F;
        player.teleportTo(campaignLevel, spawnPos.x, spawnPos.y, spawnPos.z, spawnYaw, 0.0F);
        player.resetFallDistance();

        ensureStarterLoadout(player);

        spawnSquadList(campaignLevel, mission, definition.initialSquad, spawnYaw);
        spawnHostages(campaignLevel, mission);
        placeBarrels(campaignLevel, mission);
        placeTotems(campaignLevel, mission);
        placeSupplyCrates(campaignLevel, mission, null);
        spawnWave(campaignLevel, mission, WAVE_CHECKPOINT);

        sweepStaleCampaignEntities(campaignLevel, mission.runTag);
        updateBossBar(campaignLevel, mission);

        player.sendSystemMessage(
                Component.translatable(
                        "campaign.villagerwarfare.start",
                        Component.translatable(definition.titleKey)
                ).withStyle(ChatFormatting.GOLD)
        );
        return StartResult.STARTED;
    }

    public static boolean stopMission(MinecraftServer server) {
        ActiveMission mission = activeMission;
        if (mission == null) {
            return false;
        }
        activeMission = null;
        mission.bossBar.removeAllPlayers();

        ServerLevel campaignLevel = server.getLevel(CampaignDimension.KEY);
        if (campaignLevel != null) {
            MissionStructureLoader.discardMissionEntities(campaignLevel, mission.origin, mission.definition);
            discardTrackedEntities(campaignLevel, mission.squadUuids);
            for (List<UUID> group : mission.hostageGroupUuids.values()) {
                discardTrackedEntities(campaignLevel, group);
            }
            for (Set<UUID> wave : mission.waveEnemies.values()) {
                discardTrackedEntities(campaignLevel, wave);
            }
            sweepStaleCampaignEntities(campaignLevel, null);
        }
        return true;
    }

    public static boolean leaveMission(MinecraftServer server, ServerPlayer player) {
        if (!CampaignDimension.isCampaignLevel(player.serverLevel())) {
            return false;
        }
        if (activeMission != null) {
            activeMission.bossBar.removePlayer(player);
            if (activeMission.completed && activeMission.commanderUuid.equals(player.getUUID())) {
                stopMission(server);
            }
        }

        ReturnPoint returnPoint = RETURN_POINTS.remove(player.getUUID());
        if (returnPoint != null) {
            ServerLevel target = server.getLevel(returnPoint.dimension());
            if (target != null) {
                player.teleportTo(
                        target,
                        returnPoint.x(),
                        returnPoint.y(),
                        returnPoint.z(),
                        returnPoint.yaw(),
                        returnPoint.pitch()
                );
                player.resetFallDistance();
                return true;
            }
        }

        ServerLevel overworld = server.overworld();
        BlockPos spawn = overworld.getSharedSpawnPos();
        player.teleportTo(
                overworld,
                spawn.getX() + 0.5D,
                spawn.getY() + 1.0D,
                spawn.getZ() + 0.5D,
                overworld.getSharedSpawnAngle(),
                0.0F
        );
        player.resetFallDistance();
        return true;
    }

    public static void tagActiveMissionAlly(Entity entity) {
        ActiveMission mission = activeMission;
        if (mission != null && CampaignDimension.isCampaignLevel(entity.level())) {
            entity.addTag(TAG_ENTITY);
            entity.addTag(mission.runTag);
            entity.addTag(TAG_ALLY);
        }
    }

    public static Optional<Component> getStatusComponent(MinecraftServer server) {
        ActiveMission mission = activeMission;
        if (mission == null) {
            return Optional.empty();
        }
        int elapsedSec = mission.completedElapsedSec >= 0
                ? mission.completedElapsedSec
                : Math.max(0, (server.getTickCount() - mission.startServerTick) / 20);
        Component summary = Component.translatable(mission.definition.titleKey).withStyle(ChatFormatting.GOLD)
                .append(Component.literal(" - ").withStyle(ChatFormatting.GRAY))
                .append(mission.buildBossBarTitle().copy().withStyle(ChatFormatting.WHITE))
                .append(Component.literal(" (" + mission.totalAliveEnemies() + ", " + elapsedSec + "s)")
                        .withStyle(ChatFormatting.GRAY));
        return Optional.of(summary);
    }

    public static void onHitscanBlockHit(ServerLevel level, @Nullable LivingEntity shooter, BlockPos pos) {
        handlePropInteraction(level, shooter, pos);
    }

    public static void onBlockBreak(BlockEvent.BreakEvent event) {
        if (activeMission == null || !(event.getLevel() instanceof ServerLevel serverLevel)) {
            return;
        }
        if (handlePropInteraction(serverLevel, event.getPlayer(), event.getPos())) {
            event.setCanceled(true);
        }
    }

    public static void onProjectileImpact(ProjectileImpactEvent event) {
        if (activeMission == null) {
            return;
        }
        if (!(event.getRayTraceResult() instanceof BlockHitResult blockHit)) {
            return;
        }
        if (!(event.getProjectile().level() instanceof ServerLevel serverLevel)) {
            return;
        }
        LivingEntity shooter = event.getProjectile().getOwner() instanceof LivingEntity living ? living : null;
        if (handlePropInteraction(serverLevel, shooter, blockHit.getBlockPos())) {
            event.getProjectile().discard();
            event.setCanceled(true);
        }
    }

    public static void onFinalizeSpawn(FinalizeSpawnEvent event) {
        ServerLevelAccessor levelAccessor = event.getLevel();
        if (levelAccessor == null) {
            return;
        }
        ServerLevel serverLevel = levelAccessor.getLevel();
        if (!CampaignDimension.isCampaignLevel(serverLevel)) {
            return;
        }
        MobSpawnType spawnType = event.getSpawnType();
        if (spawnType == MobSpawnType.NATURAL
                || spawnType == MobSpawnType.CHUNK_GENERATION
                || spawnType == MobSpawnType.PATROL
                || spawnType == MobSpawnType.EVENT) {
            event.setSpawnCancelled(true);
        }
    }

    public static void onLivingDeath(LivingDeathEvent event) {
        ActiveMission mission = activeMission;
        if (mission == null || mission.completed) {
            return;
        }
        if (event.getEntity() instanceof ServerPlayer player
                && player.getUUID().equals(mission.commanderUuid)
                && CampaignDimension.isCampaignLevel(player.serverLevel())) {
            mission.completed = true;
            mission.completedElapsedSec = Math.max(0, (player.server.getTickCount() - mission.startServerTick) / 20);
            mission.bossBar.removeAllPlayers();
            player.sendSystemMessage(
                    Component.translatable("campaign.villagerwarfare.defeat")
                            .withStyle(ChatFormatting.RED, ChatFormatting.BOLD)
            );
        }
    }

    public static void onEntityJoinLevel(EntityJoinLevelEvent event) {
        if (!(event.getLevel() instanceof ServerLevel serverLevel)
                || !CampaignDimension.isCampaignLevel(serverLevel)) {
            return;
        }
        Entity entity = event.getEntity();
        if (entity instanceof Player) {
            return;
        }
        if (entity.getTags().contains(TAG_ENTITY) || (event.loadedFromDisk() && entity instanceof Vex)) {
            ActiveMission current = activeMission;
            if (current == null || !entity.getTags().contains(current.runTag)) {
                event.setCanceled(true);
            }
        }
    }

    public static void onServerStopping(ServerStoppingEvent event) {
        MinecraftServer server = event.getServer();
        stopMission(server);
        ServerLevel campaignLevel = server.getLevel(CampaignDimension.KEY);
        if (campaignLevel != null) {
            sweepStaleCampaignEntities(campaignLevel, null);
        }
        RETURN_POINTS.clear();
    }

    private static void sweepStaleCampaignEntities(ServerLevel level, @Nullable String keepRunTag) {
        List<Entity> toDiscard = new ArrayList<>();
        for (Entity entity : level.getAllEntities()) {
            if (entity instanceof Player || entity.isRemoved()) {
                continue;
            }
            boolean isMissionEntity = entity.getTags().contains(TAG_ENTITY);
            boolean isStaleVex = keepRunTag == null && entity instanceof Vex;
            if (!isMissionEntity && !isStaleVex) {
                continue;
            }
            if (keepRunTag == null || !entity.getTags().contains(keepRunTag)) {
                toDiscard.add(entity);
            }
        }
        for (Entity entity : toDiscard) {
            entity.discard();
        }
    }

    public static void onServerTick(ServerTickEvent.Post event) {
        ActiveMission mission = activeMission;
        if (mission == null || mission.completed) {
            return;
        }
        MinecraftServer server = event.getServer();
        if (server.getTickCount() % 4 != 0) {
            return;
        }
        ServerLevel level = server.getLevel(CampaignDimension.KEY);
        if (level == null) {
            return;
        }
        ServerPlayer commander = server.getPlayerList().getPlayer(mission.commanderUuid);
        if (commander == null) {
            return;
        }
        if (!CampaignDimension.isCampaignLevel(commander.serverLevel())) {
            mission.bossBar.removePlayer(commander);
            return;
        }
        if (!mission.bossBar.getPlayers().contains(commander)) {
            mission.bossBar.addPlayer(commander);
        }
        if (!commander.isAlive()) {
            return;
        }

        sweepStaleCampaignEntities(level, mission.runTag);
        pruneDeadEntities(level, mission.squadUuids);
        for (Set<UUID> wave : mission.waveEnemies.values()) {
            pruneDeadEntities(level, wave);
        }

        AABB commanderBox = commander.getBoundingBox();
        if (!mission.spawnedWaves.contains(WAVE_SQUARE) && isAnyAllyInsideTrigger(level, mission, WAVE_SQUARE, commanderBox)) {
            spawnWave(level, mission, WAVE_SQUARE);
        }
        if (!mission.spawnedWaves.contains(WAVE_QUARRY) && isAnyAllyInsideTrigger(level, mission, WAVE_QUARRY, commanderBox)) {
            spawnWave(level, mission, WAVE_QUARRY);
        }
        if (!mission.spawnedWaves.contains(WAVE_CAMP_OUTER) && isAnyAllyInsideTrigger(level, mission, WAVE_CAMP_OUTER, commanderBox)) {
            spawnWave(level, mission, WAVE_CAMP_OUTER);
        }
        if (!mission.spawnedWaves.contains(WAVE_CAMP_INNER)
                && (isAnyAllyInsideTrigger(level, mission, WAVE_CAMP_INNER, commanderBox)
                || (mission.spawnedWaves.contains(WAVE_CAMP_OUTER) && getWaveAliveCount(mission, WAVE_CAMP_OUTER) <= 4))) {
            // Ensure campOuter is also spawned if the player flanked straight into campInner.
            if (!mission.spawnedWaves.contains(WAVE_CAMP_OUTER)) {
                spawnWave(level, mission, WAVE_CAMP_OUTER);
            }
            spawnWave(level, mission, WAVE_CAMP_INNER);
        }
        if (!mission.spawnedWaves.contains(WAVE_CAMP_BARRACKS)
                && mission.spawnedWaves.contains(WAVE_CAMP_INNER)
                && ((mission.spawnedWaves.contains(WAVE_CAMP_OUTER) && getWaveAliveCount(mission, WAVE_CAMP_OUTER) <= 3)
                || isWardenBelowHealth(level, mission, WARDEN_BARRACKS_HP_THRESHOLD))) {
            openDoorGroup(level, mission, "barracks");
            spawnWave(level, mission, WAVE_CAMP_BARRACKS);
            commander.sendSystemMessage(
                    Component.translatable("campaign.villagerwarfare.barracks_alert").withStyle(ChatFormatting.RED)
            );
        }

        propagateWaveAlerts(level, mission);

        if (mission.spawnedWaves.contains(WAVE_SQUARE)
                && getWaveAliveCount(mission, WAVE_SQUARE) == 0
                && !mission.squareRescued) {
            handleSquareRescue(level, mission, commander);
        }

        if (mission.spawnedWaves.contains(WAVE_CAMP_OUTER)
                && mission.spawnedWaves.contains(WAVE_CAMP_INNER)
                && mission.spawnedWaves.contains(WAVE_CAMP_BARRACKS)
                && getWaveAliveCount(mission, WAVE_CAMP_OUTER) == 0
                && getWaveAliveCount(mission, WAVE_CAMP_INNER) == 0
                && getWaveAliveCount(mission, WAVE_CAMP_BARRACKS) == 0
                && !mission.completed) {
            handleVictory(server, level, mission, commander);
            return;
        }

        updateBossBar(level, mission);
    }

    private static boolean handlePropInteraction(ServerLevel level, @Nullable LivingEntity shooter, BlockPos pos) {
        ActiveMission mission = activeMission;
        if (mission == null || mission.completed || !CampaignDimension.isCampaignLevel(level)) {
            return false;
        }
        if (shooter != null && shooter.getTags().contains(TAG_ENEMY)) {
            return false;
        }

        if (mission.activeBarrels.contains(pos)) {
            detonateBarrel(level, mission, shooter, pos.immutable());
            return true;
        }

        Iterator<List<BlockPos>> iterator = mission.activeTotems.iterator();
        while (iterator.hasNext()) {
            List<BlockPos> pillar = iterator.next();
            if (!pillar.contains(pos)) {
                continue;
            }
            iterator.remove();
            // Remove top -> base so the soul lantern is cleared before its supporting fence without dropping an item.
            for (int i = pillar.size() - 1; i >= 0; i--) {
                level.setBlock(pillar.get(i), Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL | Block.UPDATE_SUPPRESS_DROPS);
            }
            BlockPos mid = pillar.size() > 1 ? pillar.get(1) : pillar.get(0);
            Vec3 center = Vec3.atCenterOf(mid);
            level.playSound(null, center.x, center.y, center.z, SoundEvents.WOOD_BREAK, SoundSource.BLOCKS, 1.0F, 0.85F);
            level.playSound(null, center.x, center.y, center.z, SoundEvents.TOTEM_USE, SoundSource.BLOCKS, 0.5F, 1.3F);
            level.sendParticles(ParticleTypes.LARGE_SMOKE, center.x, center.y, center.z, 18, 0.45D, 0.9D, 0.45D, 0.04D);

            mission.totemsDestroyed++;
            notifyCommander(
                    level.getServer(),
                    mission,
                    Component.translatable(
                            "campaign.villagerwarfare.totem_destroyed",
                            mission.totemsDestroyed,
                            mission.totalTotems
                    ).withStyle(ChatFormatting.AQUA)
            );
            updateBossBar(level, mission);
            return true;
        }
        return false;
    }

    private static void detonateBarrel(
            ServerLevel level,
            ActiveMission mission,
            @Nullable LivingEntity shooter,
            BlockPos pos
    ) {
        if (!mission.activeBarrels.remove(pos)) {
            return;
        }
        level.setBlock(pos, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
        CustomExplosion.explode(
                level,
                shooter,
                shooter,
                Vec3.atCenterOf(pos),
                3.5F,
                22.0F,
                0.9F,
                ModDamageTypes.HIGH_EXPLOSIVE_SHELL,
                -1,
                null,
                false
        );
        notifyCommander(
                level.getServer(),
                mission,
                Component.translatable("campaign.villagerwarfare.barrel_detonated").withStyle(ChatFormatting.YELLOW)
        );

        List<BlockPos> chained = new ArrayList<>();
        for (BlockPos other : mission.activeBarrels) {
            if (other.distSqr(pos) <= BARREL_CHAIN_RADIUS_SQR) {
                chained.add(other);
            }
        }
        for (BlockPos other : chained) {
            detonateBarrel(level, mission, shooter, other);
        }
    }

    private static void handleSquareRescue(ServerLevel level, ActiveMission mission, ServerPlayer commander) {
        mission.squareRescued = true;
        mission.hostagesRescued += getHostageGroupSize(mission, "square", 3);
        openDoorGroup(level, mission, "safehouse");
        openDoorGroup(level, mission, "hostagePen1");
        freeHostageGroup(level, mission, "square");
        spawnSquadList(level, mission, mission.definition.getReinforcements("square"), 0.0F);
        placeSupplyCrates(level, mission, "square");
        level.playSound(
                null,
                commander.getX(),
                commander.getY(),
                commander.getZ(),
                SoundEvents.UI_TOAST_CHALLENGE_COMPLETE,
                SoundSource.PLAYERS,
                0.85F,
                1.0F
        );
        commander.sendSystemMessage(
                Component.translatable("campaign.villagerwarfare.rescue_square").withStyle(ChatFormatting.GREEN)
        );
    }

    private static void handleVictory(
            MinecraftServer server,
            ServerLevel level,
            ActiveMission mission,
            ServerPlayer commander
    ) {
        mission.completed = true;
        mission.prisonRescued = true;
        mission.hostagesRescued += getHostageGroupSize(mission, "prison", 5);
        int elapsedSec = Math.max(0, (server.getTickCount() - mission.startServerTick) / 20);
        mission.completedElapsedSec = elapsedSec;
        int aliveSquad = mission.squadUuids.size();

        openDoorGroup(level, mission, "prison");
        freeHostageGroup(level, mission, "prison");

        mission.bossBar.setName(mission.buildBossBarTitle());
        mission.bossBar.setColor(BossEvent.BossBarColor.GREEN);
        mission.bossBar.setProgress(1.0F);

        level.playSound(
                null,
                commander.getX(),
                commander.getY(),
                commander.getZ(),
                SoundEvents.UI_TOAST_CHALLENGE_COMPLETE,
                SoundSource.PLAYERS,
                1.0F,
                1.0F
        );
        commander.sendSystemMessage(
                Component.translatable(
                        "campaign.villagerwarfare.victory",
                        mission.hostagesRescued,
                        mission.totalHostages,
                        mission.totemsDestroyed,
                        mission.totalTotems,
                        elapsedSec,
                        aliveSquad
                ).withStyle(ChatFormatting.GREEN, ChatFormatting.BOLD)
        );
    }

    private static void updateBossBar(ServerLevel level, ActiveMission mission) {
        if (mission.completed) {
            return;
        }
        LivingEntity warden = getAliveWarden(level, mission);
        String phaseKey;
        BossEvent.BossBarColor color;
        float progress;

        if (warden != null) {
            phaseKey = KEY_PHASE_WARDEN;
            color = BossEvent.BossBarColor.RED;
            progress = Mth.clamp(warden.getHealth() / Math.max(1.0F, warden.getMaxHealth()), 0.0F, 1.0F);
        } else if (mission.spawnedWaves.contains(WAVE_CAMP_OUTER)
                || mission.spawnedWaves.contains(WAVE_CAMP_INNER)
                || mission.spawnedWaves.contains(WAVE_CAMP_BARRACKS)
                || (mission.spawnedWaves.contains(WAVE_QUARRY) && getWaveAliveCount(mission, WAVE_QUARRY) == 0)) {
            phaseKey = KEY_PHASE_CAMP;
            color = BossEvent.BossBarColor.RED;
            progress = anyWaveSpawned(mission, WAVE_CAMP_OUTER, WAVE_CAMP_INNER, WAVE_CAMP_BARRACKS)
                    ? waveRemainingRatio(mission, WAVE_CAMP_OUTER, WAVE_CAMP_INNER, WAVE_CAMP_BARRACKS)
                    : hostageRemainingRatio(mission);
        } else if (mission.spawnedWaves.contains(WAVE_QUARRY) || mission.squareRescued) {
            phaseKey = KEY_PHASE_QUARRY;
            color = BossEvent.BossBarColor.YELLOW;
            progress = mission.spawnedWaves.contains(WAVE_QUARRY)
                    ? waveRemainingRatio(mission, WAVE_QUARRY)
                    : hostageRemainingRatio(mission);
        } else if (mission.spawnedWaves.contains(WAVE_SQUARE)
                || (mission.spawnedWaves.contains(WAVE_CHECKPOINT) && getWaveAliveCount(mission, WAVE_CHECKPOINT) == 0)) {
            phaseKey = KEY_PHASE_SQUARE;
            color = BossEvent.BossBarColor.YELLOW;
            progress = mission.spawnedWaves.contains(WAVE_SQUARE)
                    ? waveRemainingRatio(mission, WAVE_SQUARE)
                    : 1.0F;
        } else {
            phaseKey = KEY_PHASE_CHECKPOINT;
            color = BossEvent.BossBarColor.BLUE;
            progress = waveRemainingRatio(mission, WAVE_CHECKPOINT);
        }

        mission.currentPhaseKey = phaseKey;
        mission.bossBar.setName(mission.buildBossBarTitle());
        mission.bossBar.setColor(color);
        mission.bossBar.setProgress(Mth.clamp(progress, 0.0F, 1.0F));
    }

    private static void ensureStarterLoadout(ServerPlayer player) {
        boolean hasRifle = false;
        ItemStack holoSight = new ItemStack(ModItems.HOLO_SIGHT.get());
        for (int i = 0; i < player.getInventory().getContainerSize(); i++) {
            ItemStack stack = player.getInventory().getItem(i);
            if (stack.is(ModItems.ASSAULT_RIFLE.get())) {
                hasRifle = true;
                if (!AssaultRifleItem.hasOpticEquipped(stack)) {
                    ModItems.ASSAULT_RIFLE.get().setInstalledAttachment(stack, AttachmentType.OPTIC, holoSight.copy());
                }
            }
        }
        if (!hasRifle) {
            ItemStack rifle = new ItemStack(ModItems.ASSAULT_RIFLE.get());
            ModItems.ASSAULT_RIFLE.get().setInstalledAttachment(rifle, AttachmentType.OPTIC, holoSight.copy());
            if (!player.getInventory().add(rifle)) {
                player.drop(rifle, false);
            }
        }
        if (!player.getInventory().contains(stack -> stack.is(ModItems.TACTICAL_BATON.get()))) {
            ItemStack baton = new ItemStack(ModItems.TACTICAL_BATON.get());
            if (!player.getInventory().add(baton)) {
                player.drop(baton, false);
            }
        }
    }

    private static void spawnSquadList(
            ServerLevel level,
            ActiveMission mission,
            @Nullable List<MissionDefinition.SquadSpec> specs,
            float yaw
    ) {
        if (specs == null) {
            return;
        }
        for (MissionDefinition.SquadSpec spec : specs) {
            if (spec == null || spec.type == null) {
                continue;
            }
            String kind = spec.type.trim().toLowerCase(Locale.ROOT);
            AbstractInfantryEntity unit = switch (kind) {
                case "shield" -> ModEntities.SHIELD_VILLAGER.get().create(level);
                case "shotgun" -> ModEntities.SHOTGUN_VILLAGER.get().create(level);
                default -> {
                    VillagerWarfareMod.LOGGER.warn("Unknown campaign squad type '{}'.", spec.type);
                    yield null;
                }
            };
            if (unit == null) {
                continue;
            }
            Vec3 pos = mission.definition.toWorldVec(mission.origin, spec.x, spec.y, spec.z);
            MissionStructureLoader.ensureChunkLoaded(level, BlockPos.containing(pos));
            unit.moveTo(pos.x, pos.y, pos.z, yaw, 0.0F);
            unit.setYHeadRot(yaw);
            unit.setYBodyRot(yaw);
            unit.setFaction(Faction.EMERALD);
            unit.addTag(TAG_ENTITY);
            unit.addTag(mission.runTag);
            unit.addTag(TAG_ALLY);
            unit.assignCommander(mission.commanderUuid);
            unit.setSquadFollow();
            unit.setPersistenceRequired();
            if (level.addFreshEntity(unit)) {
                mission.squadUuids.add(unit.getUUID());
            }
        }
    }

    private static void spawnHostages(ServerLevel level, ActiveMission mission) {
        if (mission.definition.hostageGroups == null) {
            return;
        }
        for (MissionDefinition.HostageGroup group : mission.definition.hostageGroups) {
            if (group == null || group.id == null || group.members == null) {
                continue;
            }
            List<UUID> uuids = mission.hostageGroupUuids.computeIfAbsent(group.id, key -> new ArrayList<>());
            for (MissionDefinition.HostageSpec spec : group.members) {
                if (spec == null) {
                    continue;
                }
                Villager villager = EntityType.VILLAGER.create(level);
                if (villager == null) {
                    continue;
                }
                Vec3 pos = mission.definition.toWorldVec(mission.origin, spec.x, spec.y, spec.z);
                MissionStructureLoader.ensureChunkLoaded(level, BlockPos.containing(pos));
                villager.moveTo(pos.x, pos.y, pos.z, 0.0F, 0.0F);
                villager.setData(ModAttachments.FACTION, Faction.EMERALD);
                villager.addTag(TAG_ENTITY);
                villager.addTag(mission.runTag);
                villager.addTag(TAG_HOSTAGE);
                villager.setNoAi(true);
                villager.setInvulnerable(true);
                villager.setPersistenceRequired();
                Component name = Component.translatable(
                        spec.leader ? "campaign.villagerwarfare.hostage_elder" : "campaign.villagerwarfare.hostage_miner"
                ).withStyle(spec.leader ? ChatFormatting.GOLD : ChatFormatting.GREEN);
                villager.setCustomName(name);
                villager.setCustomNameVisible(true);
                if (level.addFreshEntity(villager)) {
                    uuids.add(villager.getUUID());
                }
            }
        }
    }

    private static void freeHostageGroup(ServerLevel level, ActiveMission mission, String groupId) {
        List<UUID> uuids = mission.hostageGroupUuids.get(groupId);
        if (uuids == null) {
            return;
        }
        for (UUID uuid : uuids) {
            Entity entity = level.getEntity(uuid);
            if (entity instanceof Mob mob) {
                mob.setNoAi(false);
                mob.setInvulnerable(true);
            }
        }
    }

    private static void placeBarrels(ServerLevel level, ActiveMission mission) {
        if (mission.definition.barrels == null) {
            return;
        }
        for (int[] rel : mission.definition.barrels) {
            if (rel == null || rel.length < 3) {
                continue;
            }
            BlockPos pos = mission.definition.toBlockPos(mission.origin, rel).immutable();
            MissionStructureLoader.ensureChunkLoaded(level, pos);
            level.setBlock(pos, Blocks.TNT.defaultBlockState(), Block.UPDATE_ALL);
            mission.activeBarrels.add(pos);
        }
    }

    private static void placeTotems(ServerLevel level, ActiveMission mission) {
        if (mission.definition.totems == null) {
            return;
        }
        BlockState fence = Blocks.DARK_OAK_FENCE.defaultBlockState();
        BlockState lantern = Blocks.SOUL_LANTERN.defaultBlockState().setValue(LanternBlock.HANGING, false);
        for (int[] rel : mission.definition.totems) {
            if (rel == null || rel.length < 3) {
                continue;
            }
            BlockPos base = mission.definition.toBlockPos(mission.origin, rel).immutable();
            BlockPos mid = base.above().immutable();
            BlockPos top = base.above(2).immutable();
            MissionStructureLoader.ensureChunkLoaded(level, base);
            level.setBlock(base, fence, Block.UPDATE_ALL);
            level.setBlock(mid, fence, Block.UPDATE_ALL);
            level.setBlock(top, lantern, Block.UPDATE_ALL);
            mission.activeTotems.add(List.of(base, mid, top));
        }
    }

    private static void placeSupplyCrates(ServerLevel level, ActiveMission mission, @Nullable String unlockedByRescue) {
        if (mission.definition.supplyCrates == null) {
            return;
        }
        for (MissionDefinition.SupplyCrateSpec crate : mission.definition.supplyCrates) {
            if (crate == null || crate.pos == null || crate.pos.length < 3) {
                continue;
            }
            boolean matches = unlockedByRescue == null
                    ? (crate.lockedUntilRescue == null || crate.lockedUntilRescue.isEmpty())
                    : unlockedByRescue.equals(crate.lockedUntilRescue);
            if (!matches) {
                continue;
            }
            BlockPos pos = mission.definition.toBlockPos(mission.origin, crate.pos).immutable();
            MissionStructureLoader.ensureChunkLoaded(level, pos);
            level.setBlock(pos, Blocks.CHEST.defaultBlockState(), Block.UPDATE_ALL);
            if (level.getBlockEntity(pos) instanceof ChestBlockEntity chest) {
                chest.clearContent();
                chest.setItem(0, new ItemStack(Items.COOKED_BEEF, 8));
                chest.setItem(1, new ItemStack(Items.GOLDEN_APPLE, 2));
                chest.setItem(2, PotionContents.createItemStack(Items.SPLASH_POTION, Potions.STRONG_HEALING));
                chest.setItem(3, PotionContents.createItemStack(Items.SPLASH_POTION, Potions.STRONG_HEALING));
                chest.setChanged();
            }
        }
    }

    private static void spawnWave(ServerLevel level, ActiveMission mission, String waveKey) {
        if (!mission.spawnedWaves.add(waveKey)) {
            return;
        }
        List<MissionDefinition.EnemySpec> specs = mission.definition.getWave(waveKey);
        Set<UUID> spawned = mission.waveEnemies.computeIfAbsent(waveKey, key -> new LinkedHashSet<>());
        for (MissionDefinition.EnemySpec spec : specs) {
            Mob enemy = spawnEnemy(level, mission, spec);
            if (enemy != null) {
                spawned.add(enemy.getUUID());
            }
        }
        mission.waveInitialCounts.put(waveKey, spawned.size());
    }

    @Nullable
    private static Mob spawnEnemy(ServerLevel level, ActiveMission mission, @Nullable MissionDefinition.EnemySpec spec) {
        if (spec == null || spec.kind == null) {
            return null;
        }
        String kind = spec.kind.trim().toLowerCase(Locale.ROOT);
        Mob mob = createConfiguredEnemy(level, mission, kind);
        if (mob == null) {
            return null;
        }
        Vec3 pos = mission.definition.toWorldVec(mission.origin, spec.x, spec.y, spec.z);
        MissionStructureLoader.ensureChunkLoaded(level, BlockPos.containing(pos));
        mob.moveTo(pos.x, pos.y, pos.z, 0.0F, 0.0F);
        mob.addTag(TAG_ENTITY);
        mob.addTag(mission.runTag);
        mob.addTag(TAG_ENEMY);
        mob.setPersistenceRequired();
        if (mob instanceof Raider raider) {
            raider.setCanJoinRaid(false);
            raider.setPatrolLeader(false);
        }
        configureEnemyAi(mob, kind, spec.holdPosition, pos);
        return level.addFreshEntity(mob) ? mob : null;
    }

    private static void configureEnemyAi(Mob mob, String kind, boolean holdPosition, Vec3 spawnPos) {
        setBaseAttribute(mob, Attributes.FOLLOW_RANGE, ENEMY_FOLLOW_RANGE);

        // Replace vanilla NearestAttackableTargetGoal (±4Y vertical box and unblocked targeting of invulnerable hostages)
        // with full 32x16x32 vertical-aware targeting matching ShotgunVillagerEntity / FactionNearestTargetGoal.
        mob.targetSelector.removeAllGoals(goal -> goal instanceof NearestAttackableTargetGoal<?>);
        mob.targetSelector.addGoal(2, new VerticalTargetGoal<>(mob, AbstractInfantryEntity.class));
        mob.targetSelector.addGoal(2, new VerticalTargetGoal<>(mob, Player.class));

        if (holdPosition) {
            mob.goalSelector.removeAllGoals(goal -> goal instanceof RandomStrollGoal);
        }

        if (mob instanceof Pillager pillager) {
            pillager.goalSelector.removeAllGoals(
                    goal -> goal instanceof RangedCrossbowAttackGoal<?>
                            || "HoldGroundAttackGoal".equals(goal.getClass().getSimpleName())
            );
            boolean isElite = kind.equals("pillager_elite_chain") || kind.equals("pillager_elite_iron");
            boolean isMultishot = kind.equals("pillager_multishot");
            boolean isLeader = kind.equals("pillager_leader");

            float attackRadius = (holdPosition || isElite) ? 28.0F : 22.0F;
            float velocity = isElite
                    ? (kind.equals("pillager_elite_iron") ? 2.65F : 2.60F)
                    : (isMultishot ? 2.45F : (isLeader ? 2.50F : 2.40F));
            double baseDamage = switch (kind) {
                case "pillager_elite_iron" -> 4.0D;   // ~10-11 dmg/bolt at v=2.65
                case "pillager_elite_chain", "pillager_leader" -> 3.6D; // ~9 dmg/bolt
                case "pillager_multishot" -> 3.4D;    // ~8 dmg x 3 bolts
                default -> 3.2D;                      // ~7-8 dmg/bolt (vs vanilla ~3-4)
            };
            float inaccuracy = switch (kind) {
                case "pillager_elite_iron" -> 2.0F;
                case "pillager_elite_chain" -> 2.2F;
                case "pillager_leader" -> 2.8F;
                case "pillager_multishot" -> 3.0F;
                default -> 3.2F;
            };
            int minCd = isElite ? 8 : (isLeader ? 10 : 12);
            int maxCd = isElite ? 16 : (isLeader ? 18 : 22);

            pillager.goalSelector.addGoal(
                    2,
                    new CampaignCrossbowAttackGoal(
                            pillager,
                            1.05D,
                            attackRadius,
                            holdPosition,
                            spawnPos,
                            velocity,
                            baseDamage,
                            inaccuracy,
                            minCd,
                            maxCd,
                            isMultishot
                    )
            );
        }
    }

    private static void propagateWaveAlerts(ServerLevel level, ActiveMission mission) {
        for (Set<UUID> waveIds : mission.waveEnemies.values()) {
            if (waveIds.size() < 2) {
                continue;
            }
            List<Mob> mobs = new ArrayList<>(waveIds.size());
            List<Mob> engaged = new ArrayList<>();
            for (UUID id : waveIds) {
                Entity entity = level.getEntity(id);
                if (entity instanceof Mob mob && mob.isAlive()) {
                    mobs.add(mob);
                    LivingEntity target = mob.getTarget();
                    if (isValidEnemyCombatTarget(target)) {
                        engaged.add(mob);
                    }
                }
            }
            if (engaged.isEmpty() || engaged.size() == mobs.size()) {
                continue;
            }
            for (Mob idle : mobs) {
                if (isValidEnemyCombatTarget(idle.getTarget())) {
                    continue;
                }
                LivingEntity sharedTarget = null;
                double bestDistSqr = WAVE_ALERT_RADIUS_SQR;
                for (Mob ally : engaged) {
                    double d2 = idle.distanceToSqr(ally);
                    if (d2 <= bestDistSqr) {
                        bestDistSqr = d2;
                        sharedTarget = ally.getTarget();
                    }
                }
                if (sharedTarget != null && idle.distanceToSqr(sharedTarget) <= WAVE_ALERT_RADIUS_SQR) {
                    idle.setTarget(sharedTarget);
                }
            }
        }
    }

    private static boolean isValidEnemyCombatTarget(@Nullable LivingEntity target) {
        if (target == null || !target.isAlive() || target.isSpectator()) {
            return false;
        }
        if (target instanceof Player player && player.isCreative()) {
            return false;
        }
        return target instanceof Player || target instanceof AbstractInfantryEntity;
    }

    private static boolean isAnyAllyInsideTrigger(
            ServerLevel level,
            ActiveMission mission,
            String triggerKey,
            AABB commanderBox
    ) {
        if (isInsideTrigger(mission, triggerKey, commanderBox)) {
            return true;
        }
        for (UUID squadId : mission.squadUuids) {
            Entity ally = level.getEntity(squadId);
            if (ally != null && ally.isAlive() && isInsideTrigger(mission, triggerKey, ally.getBoundingBox())) {
                return true;
            }
        }
        return false;
    }

    private static void setBaseAttribute(Mob mob, Holder<net.minecraft.world.entity.ai.attributes.Attribute> attr, double value) {
        AttributeInstance instance = mob.getAttribute(attr);
        if (instance != null) {
            instance.setBaseValue(value);
        }
    }

    private static void setMaxHealth(Mob mob, double maxHp) {
        setBaseAttribute(mob, Attributes.MAX_HEALTH, maxHp);
        mob.setHealth((float) maxHp);
    }

    private static final class VerticalTargetGoal<T extends LivingEntity> extends NearestAttackableTargetGoal<T> {
        VerticalTargetGoal(Mob mob, Class<T> targetType) {
            super(mob, targetType, 4, true, false, candidate -> !candidate.getTags().contains(TAG_HOSTAGE));
        }

        @Override
        protected AABB getTargetSearchArea(double targetDistance) {
            return this.mob.getBoundingBox().inflate(targetDistance, ENEMY_VERTICAL_SEARCH, targetDistance);
        }
    }

    @Nullable
    private static Mob createConfiguredEnemy(ServerLevel level, ActiveMission mission, String kind) {
        return switch (kind) {
            case "pillager" -> {
                Pillager mob = EntityType.PILLAGER.create(level);
                if (mob != null) {
                    setMaxHealth(mob, 26.0D);
                    equipNoDrop(mob, EquipmentSlot.MAINHAND, new ItemStack(Items.CROSSBOW));
                }
                yield mob;
            }
            case "pillager_leader" -> {
                Pillager mob = EntityType.PILLAGER.create(level);
                if (mob != null) {
                    setMaxHealth(mob, 30.0D);
                    equipNoDrop(mob, EquipmentSlot.MAINHAND, new ItemStack(Items.CROSSBOW));
                    equipNoDrop(mob, EquipmentSlot.CHEST, new ItemStack(Items.CHAINMAIL_CHESTPLATE));
                }
                yield mob;
            }
            case "pillager_elite_chain" -> {
                Pillager mob = EntityType.PILLAGER.create(level);
                if (mob != null) {
                    setMaxHealth(mob, 28.0D);
                    equipNoDrop(mob, EquipmentSlot.HEAD, new ItemStack(Items.CHAINMAIL_HELMET));
                    equipNoDrop(mob, EquipmentSlot.CHEST, new ItemStack(Items.CHAINMAIL_CHESTPLATE));
                    equipNoDrop(mob, EquipmentSlot.MAINHAND, enchanted(level, Items.CROSSBOW, Enchantments.QUICK_CHARGE, 2));
                }
                yield mob;
            }
            case "pillager_elite_iron" -> {
                Pillager mob = EntityType.PILLAGER.create(level);
                if (mob != null) {
                    setMaxHealth(mob, 32.0D);
                    equipNoDrop(mob, EquipmentSlot.HEAD, new ItemStack(Items.IRON_HELMET));
                    equipNoDrop(mob, EquipmentSlot.CHEST, new ItemStack(Items.IRON_CHESTPLATE));
                    ItemStack crossbow = enchanted(level, Items.CROSSBOW, Enchantments.QUICK_CHARGE, 2);
                    addEnchantment(level, crossbow, Enchantments.PIERCING, 1);
                    equipNoDrop(mob, EquipmentSlot.MAINHAND, crossbow);
                }
                yield mob;
            }
            case "pillager_multishot" -> {
                Pillager mob = EntityType.PILLAGER.create(level);
                if (mob != null) {
                    setMaxHealth(mob, 34.0D);
                    equipNoDrop(mob, EquipmentSlot.HEAD, new ItemStack(Items.IRON_HELMET));
                    equipNoDrop(mob, EquipmentSlot.CHEST, new ItemStack(Items.IRON_CHESTPLATE));
                    ItemStack crossbow = enchanted(level, Items.CROSSBOW, Enchantments.MULTISHOT, 1);
                    addEnchantment(level, crossbow, Enchantments.QUICK_CHARGE, 1);
                    equipNoDrop(mob, EquipmentSlot.MAINHAND, crossbow);
                }
                yield mob;
            }
            case "vindicator" -> {
                Vindicator mob = EntityType.VINDICATOR.create(level);
                if (mob != null) {
                    setMaxHealth(mob, 28.0D);
                    equipNoDrop(mob, EquipmentSlot.CHEST, new ItemStack(Items.LEATHER_CHESTPLATE));
                    equipNoDrop(mob, EquipmentSlot.MAINHAND, new ItemStack(Items.IRON_AXE));
                }
                yield mob;
            }
            case "evoker" -> {
                Evoker mob = EntityType.EVOKER.create(level);
                if (mob != null) {
                    setMaxHealth(mob, 32.0D);
                }
                yield mob;
            }
            case "warden_boss" -> {
                Vindicator mob = EntityType.VINDICATOR.create(level);
                if (mob != null) {
                    setMaxHealth(mob, WARDEN_MAX_HEALTH);
                    setBaseAttribute(mob, Attributes.KNOCKBACK_RESISTANCE, 0.55D);
                    equipNoDrop(mob, EquipmentSlot.HEAD, new ItemStack(Items.IRON_HELMET));
                    equipNoDrop(mob, EquipmentSlot.CHEST, new ItemStack(Items.IRON_CHESTPLATE));
                    equipNoDrop(mob, EquipmentSlot.LEGS, new ItemStack(Items.IRON_LEGGINGS));
                    equipNoDrop(mob, EquipmentSlot.FEET, new ItemStack(Items.IRON_BOOTS));
                    equipNoDrop(mob, EquipmentSlot.MAINHAND, enchanted(level, Items.IRON_AXE, Enchantments.SHARPNESS, 2));
                    mob.setCustomName(
                            Component.translatable("campaign.villagerwarfare.warden_name")
                                    .withStyle(ChatFormatting.RED, ChatFormatting.BOLD)
                    );
                    mob.setCustomNameVisible(true);
                    mission.wardenUuid = mob.getUUID();
                }
                yield mob;
            }
            default -> {
                VillagerWarfareMod.LOGGER.warn("Unknown campaign enemy kind '{}'.", kind);
                yield null;
            }
        };
    }

    private static ItemStack enchanted(ServerLevel level, Item item, ResourceKey<Enchantment> key, int enchantmentLevel) {
        ItemStack stack = new ItemStack(item);
        addEnchantment(level, stack, key, enchantmentLevel);
        return stack;
    }

    private static void addEnchantment(ServerLevel level, ItemStack stack, ResourceKey<Enchantment> key, int enchantmentLevel) {
        Holder<Enchantment> holder = level.registryAccess()
                .lookupOrThrow(Registries.ENCHANTMENT)
                .getOrThrow(key);
        stack.enchant(holder, enchantmentLevel);
    }

    private static void equipNoDrop(Mob mob, EquipmentSlot slot, ItemStack stack) {
        mob.setItemSlot(slot, stack);
        mob.setDropChance(slot, 0.0F);
    }

    private static void openDoorGroup(ServerLevel level, ActiveMission mission, String groupKey) {
        for (int[] rel : mission.definition.getDoors(groupKey)) {
            if (rel == null || rel.length < 3) {
                continue;
            }
            BlockPos pos = mission.definition.toBlockPos(mission.origin, rel);
            MissionStructureLoader.ensureChunkLoaded(level, pos);
            openDoorOrGate(level, pos);
        }
    }

    private static void openDoorOrGate(ServerLevel level, BlockPos pos) {
        BlockState state = level.getBlockState(pos);
        if (state.getBlock() instanceof DoorBlock door) {
            door.setOpen(null, level, state, pos, true);
        } else if (state.getBlock() instanceof FenceGateBlock && !state.getValue(FenceGateBlock.OPEN)) {
            level.setBlock(pos, state.setValue(FenceGateBlock.OPEN, true), Block.UPDATE_ALL | Block.UPDATE_IMMEDIATE);
        }
    }

    private static boolean isInsideTrigger(ActiveMission mission, String triggerKey, AABB entityBox) {
        if (mission.definition.triggers == null) {
            return false;
        }
        MissionDefinition.BoxSpec box = mission.definition.triggers.get(triggerKey);
        return box != null && box.intersects(mission.origin, entityBox);
    }

    @Nullable
    private static LivingEntity getAliveWarden(ServerLevel level, ActiveMission mission) {
        if (mission.wardenUuid == null) {
            return null;
        }
        Entity entity = level.getEntity(mission.wardenUuid);
        if (entity instanceof LivingEntity living && living.isAlive() && !living.isRemoved()) {
            return living;
        }
        return null;
    }

    private static boolean isWardenBelowHealth(ServerLevel level, ActiveMission mission, float threshold) {
        if (mission.wardenUuid == null) {
            return false;
        }
        LivingEntity warden = getAliveWarden(level, mission);
        return warden == null || warden.getHealth() < threshold;
    }

    private static void pruneDeadEntities(ServerLevel level, Set<UUID> uuids) {
        Iterator<UUID> iterator = uuids.iterator();
        while (iterator.hasNext()) {
            Entity entity = level.getEntity(iterator.next());
            if (entity == null || !entity.isAlive() || entity.isRemoved()) {
                iterator.remove();
            }
        }
    }

    private static void discardTrackedEntities(ServerLevel level, Iterable<UUID> uuids) {
        for (UUID uuid : uuids) {
            Entity entity = level.getEntity(uuid);
            if (entity != null && !entity.isRemoved()) {
                entity.discard();
            }
        }
    }

    private static int getWaveAliveCount(ActiveMission mission, String waveKey) {
        Set<UUID> set = mission.waveEnemies.get(waveKey);
        return set != null ? set.size() : 0;
    }

    private static boolean anyWaveSpawned(ActiveMission mission, String... waveKeys) {
        for (String key : waveKeys) {
            if (mission.spawnedWaves.contains(key)) {
                return true;
            }
        }
        return false;
    }

    private static float waveRemainingRatio(ActiveMission mission, String... waveKeys) {
        int alive = 0;
        int initial = 0;
        for (String key : waveKeys) {
            if (!mission.spawnedWaves.contains(key)) {
                continue;
            }
            alive += getWaveAliveCount(mission, key);
            initial += mission.waveInitialCounts.getOrDefault(key, 0);
        }
        if (initial <= 0) {
            return hostageRemainingRatio(mission);
        }
        return (float) alive / (float) initial;
    }

    private static float hostageRemainingRatio(ActiveMission mission) {
        if (mission.totalHostages <= 0) {
            return 1.0F;
        }
        return (float) mission.hostagesRescued / (float) mission.totalHostages;
    }

    private static int countConfiguredHostages(MissionDefinition definition) {
        if (definition.hostageGroups == null) {
            return 0;
        }
        int total = 0;
        for (MissionDefinition.HostageGroup group : definition.hostageGroups) {
            if (group != null && group.members != null) {
                total += group.members.size();
            }
        }
        return total;
    }

    private static int getHostageGroupSize(ActiveMission mission, String groupId, int fallback) {
        if (mission.definition.hostageGroups != null) {
            for (MissionDefinition.HostageGroup group : mission.definition.hostageGroups) {
                if (group != null && groupId.equals(group.id) && group.members != null) {
                    return group.members.size();
                }
            }
        }
        return fallback;
    }

    private static void notifyCommander(MinecraftServer server, ActiveMission mission, Component message) {
        ServerPlayer commander = server.getPlayerList().getPlayer(mission.commanderUuid);
        if (commander != null) {
            commander.sendSystemMessage(message);
        }
    }

    private CampaignMissionManager() {
    }
}
