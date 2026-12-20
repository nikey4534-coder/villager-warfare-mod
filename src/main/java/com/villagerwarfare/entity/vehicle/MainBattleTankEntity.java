package com.villagerwarfare.entity.vehicle;

import com.villagerwarfare.VillagerWarfareMod;
import com.villagerwarfare.ai.FactionNearestTargetGoal;
import com.villagerwarfare.ai.TurretBarrelObstacleSolver;
import com.villagerwarfare.combat.AoETargetingHelper;
import com.villagerwarfare.combat.BallisticsMath;
import com.villagerwarfare.combat.ControlTenacityHelper;
import com.villagerwarfare.combat.IDisplacementAnchored;
import com.villagerwarfare.combat.MachineDestructionHelper;
import com.villagerwarfare.combat.UnitTagHelper;
import com.villagerwarfare.entity.common.Faction;
import com.villagerwarfare.entity.common.IControllableVehicle;
import com.villagerwarfare.entity.common.IFactionUnit;
import com.villagerwarfare.entity.common.ISquadCommandable;
import com.villagerwarfare.entity.common.SquadOrderMode;
import com.villagerwarfare.entity.projectile.BaseShellEntity;
import com.villagerwarfare.entity.projectile.ShellStats;
import com.villagerwarfare.network.S2CMachineDestructionPayload;
import com.villagerwarfare.registry.ModDamageTypes;
import com.villagerwarfare.registry.ModParticles;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundAddEntityPacket;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.util.Mth;
import net.minecraft.world.DifficultyInstance;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraft.world.entity.PathfinderMob;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.SpawnGroupData;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.control.BodyRotationControl;
import net.minecraft.world.entity.ai.control.MoveControl;
import net.minecraft.world.entity.ai.goal.FloatGoal;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.entity.ai.goal.WaterAvoidingRandomStrollGoal;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.ServerLevelAccessor;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.neoforged.neoforge.entity.PartEntity;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;
import org.jetbrains.annotations.Nullable;
import software.bernie.geckolib.animatable.GeoEntity;
import software.bernie.geckolib.animatable.instance.AnimatableInstanceCache;
import software.bernie.geckolib.animation.AnimatableManager;
import software.bernie.geckolib.animation.AnimationController;
import software.bernie.geckolib.animation.PlayState;
import software.bernie.geckolib.animation.RawAnimation;
import software.bernie.geckolib.util.GeckoLibUtil;

/**
 * [载] 重装主战坦克（Main Battle Tank）：
 * 四履带分体底盘超重型陆战载具，支持机动形态（双联装主炮交替射击、履带碾压与植被压平）与
 * 5 拍架设形态（四履带 X 形展开锁地 + 180mm 脉冲攻城炮远程打击 + 三向装甲与散热弱点）双形态切换。
 */
public class MainBattleTankEntity extends PathfinderMob implements GeoEntity, ISquadCommandable, IDisplacementAnchored, IControllableVehicle {
    public static final byte STATE_TANK = 0;
    public static final byte STATE_DEPLOYING = 1;
    public static final byte STATE_SIEGE = 2;
    public static final byte STATE_UNDEPLOYING = 3;

    public static final byte STANCE_AUTO = 0;
    public static final byte STANCE_MANUAL_SIEGE = 1;
    public static final byte STANCE_MANUAL_TANK = 2;

    public static final int DEPLOY_DURATION_TICKS = 40;      // 2.00s 5-beat deploy matching .animation.json
    public static final int UNDEPLOY_DURATION_TICKS = 32;    // 1.60s asymmetric undeploy matching .animation.json
    private static final int EARLY_CANCEL_TICKS = 10;        // before anchor slam (< 0.50s)
    private static final int TWIN_FIRE_INTERVAL_TICKS = 22;  // alternating left/right twin cannons
    private static final int SIEGE_FIRE_INTERVAL_TICKS = 70; // heavy 180mm pulse shock cannon
    private static final int SIEGE_READY_DELAY_TICKS = 12;   // readiness buffer upon entering STATE_SIEGE
    private static final int SIEGE_CHARGE_GLOW_TICKS = 18;   // rail pulse ramp window before firing

    // Hysteresis, cooldown & safety timers (all evaluated in 20 Hz tickServerSystems via tickCount per AGENTS.md §6)
    private static final int DEPLOY_DWELL_TICKS = 12;
    private static final int SITE_CACHE_TICKS = 10;
    private static final int SITE_FAIL_BACKOFF_TICKS = 25;
    private static final int MIN_SIEGE_HOLD_TICKS = 60;
    private static final int REDEPLOY_COOLDOWN_TICKS = 80;
    private static final int AUTO_UNDEPLOY_IDLE_TICKS = 100;
    private static final int OBSTRUCTED_UNDEPLOY_TICKS = 80;
    private static final int CLOSE_SCAN_INTERVAL_TICKS = 10;
    private static final int CLOSE_THREAT_DWELL_TICKS = 20;
    private static final int REAR_THREAT_DWELL_TICKS = 35;
    private static final int REAR_THREAT_DECAY_TICKS = 28;
    private static final int ADVANCE_STUCK_TICKS = 30;
    private static final int EMERGENCY_AIRBORNE_TICKS = 10;
    private static final int EMERGENCY_LIQUID_TICKS = 6;

    // Ranges
    private static final double TANK_ENGAGE_RANGE = 38.0D;
    private static final double TANK_IDEAL_RANGE = 22.0D;
    private static final double SIEGE_MIN_RANGE = 13.0D;
    private static final double SIEGE_AUTO_DEPLOY_MIN_RANGE = 22.0D;
    private static final double SIEGE_STUCK_DEPLOY_MIN_RANGE = 18.0D;
    private static final double SIEGE_AUTO_DEPLOY_FAR_RANGE = 38.0D;
    private static final double SIEGE_MAX_RANGE = 74.0D;
    private static final double CLOSE_SCAN_RADIUS = 16.0D;
    private static final double CLOSE_UNDEPLOY_RANGE = 14.0D;
    private static final double EMERGENCY_CLOSE_RANGE = 10.0D;
    private static final double EMERGENCY_DOUBLE_CLOSE_RANGE = 13.0D;
    private static final double CLUSTER_CHECK_RADIUS = 4.0D;
    private static final int CLUSTER_MIN_HOSTILES = 3;

    // Turret / barrel angular limits & rates (package-visible where shared with TankDeploySiteValidator)
    private static final float TANK_TURRET_YAW_SPEED = 5.8F;
    private static final float SIEGE_TURRET_YAW_SPEED = 3.2F;
    private static final float DEPLOY_TURRET_YAW_SPEED = 1.6F;
    private static final float GUN_PITCH_SPEED = 4.2F;
    private static final float TANK_MIN_PITCH = -24.0F;
    private static final float TANK_MAX_PITCH = 18.0F;
    static final float SIEGE_MIN_PITCH = -56.0F;
    static final float SIEGE_MAX_PITCH = 4.0F;
    public static final float SIEGE_IDLE_PITCH = -32.0F;

    // Forward-only chassis turning & mobile track crush
    private static final float CHASSIS_MOVE_TURN_SPEED_DEG = 8.5F;
    private static final float FORWARD_MOVE_ALIGN_TOLERANCE_DEG = 24.0F;
    private static final float TRACK_CRUSH_DAMAGE = 4.0F;
    private static final int TRACK_CRUSH_COOLDOWN_TICKS = 18;

    // Player single-seat pilot driving & manual gunnery tuning
    private static final float PLAYER_TANK_TURRET_YAW_SPEED = 6.8F;
    private static final float PLAYER_SIEGE_TURRET_YAW_SPEED = 4.2F;
    private static final float PLAYER_GUN_PITCH_SPEED = 5.4F;
    private static final float PLAYER_NEUTRAL_TURN_SPEED_DEG = 4.2F;
    private static final float PLAYER_MOVING_TURN_SPEED_DEG = 3.2F;
    private static final float PLAYER_FORWARD_SPEED_MULT = 1.18F;
    private static final float PLAYER_REVERSE_SPEED_MULT = 0.56F;
    private static final float PLAYER_THROTTLE_ACCEL = 0.14F;
    private static final float PLAYER_THROTTLE_DECEL = 0.22F;
    private static final int PLAYER_INPUT_TIMEOUT_TICKS = 8;
    private static final int IMMOBILE_HINT_COOLDOWN_TICKS = 40;
    private static final int BARREL_BLOCKED_HINT_COOLDOWN_TICKS = 24;

    // Three-way directional armor
    private static final double FRONT_ARMOR_COS_HALF = 0.70710678D;    // cos(45 deg) -> hull front ±45° = 0.70x
    private static final double REAR_WEAKPOINT_COS_HALF = 0.50D;       // cos(60 deg) -> siege turret rear ±60° = 1.50x
    private static final float FRONT_ARMOR_MULTIPLIER = 0.70F;
    private static final float REAR_WEAKPOINT_MULTIPLIER = 1.50F;
    private static final ResourceLocation SIEGE_ARMOR_MOD_ID = VillagerWarfareMod.id("mbt_siege_armor");
    private static final ResourceLocation SIEGE_TOUGHNESS_MOD_ID = VillagerWarfareMod.id("mbt_siege_toughness");

    // Exact 15:12 .geo.json pivot offsets (16 px = 1 block; forward = -Z, left = +X)
    private static final double TURRET_PIVOT_Z = 4.0D / 16.0D;
    private static final double TWIN_GUN_PIVOT_Y = 50.0D / 16.0D;
    private static final double TWIN_GUN_FWD_FROM_TURRET = 22.5D / 16.0D;   // turret Z=+4 -> twin pitch Z=-18.5
    private static final double TWIN_GUN_SIDE_OFFSET = 6.4D / 16.0D;
    private static final double TWIN_BARREL_LENGTH = 37.0D / 16.0D;         // 2.3125 blocks exact (-18.5 -> -55.5)

    private static final double SIEGE_GUN_PIVOT_Y = (52.0D + 4.5D - 3.0D) / 16.0D; // +turret_lift -chassis_drop
    private static final double SIEGE_GUN_FWD_FROM_TURRET = 8.0D / 16.0D;          // turret Z=+4 -> siege pitch Z=-4
    static final double SIEGE_BARREL_LENGTH = 64.3D / 16.0D;                       // 4.01875 blocks exact (-4.0 -> -68.3)

    private static final String TAG_COMMANDER_UUID = "CommanderUuid";
    private static final String TAG_SQUAD_ORDER_MODE = "SquadOrderMode";
    private static final String TAG_SQUAD_ORDER_POS = "SquadOrderPos";

    private static final EntityDataAccessor<Integer> DATA_FACTION =
            SynchedEntityData.defineId(MainBattleTankEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Byte> DATA_DEPLOY_STATE =
            SynchedEntityData.defineId(MainBattleTankEntity.class, EntityDataSerializers.BYTE);
    private static final EntityDataAccessor<Byte> DATA_STANCE_MODE =
            SynchedEntityData.defineId(MainBattleTankEntity.class, EntityDataSerializers.BYTE);
    private static final EntityDataAccessor<Float> DATA_DEPLOY_PROGRESS =
            SynchedEntityData.defineId(MainBattleTankEntity.class, EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Float> DATA_BODY_YAW =
            SynchedEntityData.defineId(MainBattleTankEntity.class, EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Float> DATA_TURRET_REL_YAW =
            SynchedEntityData.defineId(MainBattleTankEntity.class, EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Float> DATA_GUN_PITCH =
            SynchedEntityData.defineId(MainBattleTankEntity.class, EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Float> DATA_COMMANDER_YAW =
            SynchedEntityData.defineId(MainBattleTankEntity.class, EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Float> DATA_SIEGE_CHARGE_GLOW =
            SynchedEntityData.defineId(MainBattleTankEntity.class, EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Float> DATA_RELOAD_PROGRESS =
            SynchedEntityData.defineId(MainBattleTankEntity.class, EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Boolean> DATA_MOVING_VISUAL =
            SynchedEntityData.defineId(MainBattleTankEntity.class, EntityDataSerializers.BOOLEAN);

    private static final RawAnimation ANIM_IDLE = RawAnimation.begin().thenLoop("animation.main_battle_tank.idle");
    private static final RawAnimation ANIM_MOVE = RawAnimation.begin().thenLoop("animation.main_battle_tank.move");
    private static final RawAnimation ANIM_DEPLOY = RawAnimation.begin().thenPlayAndHold("animation.main_battle_tank.deploy");
    private static final RawAnimation ANIM_SIEGE_IDLE = RawAnimation.begin().thenLoop("animation.main_battle_tank.siege_idle");
    private static final RawAnimation ANIM_UNDEPLOY = RawAnimation.begin().thenPlayAndHold("animation.main_battle_tank.undeploy");
    private static final RawAnimation ANIM_FIRE_TWIN_LEFT = RawAnimation.begin().thenPlay("animation.main_battle_tank.fire_twin_left");
    private static final RawAnimation ANIM_FIRE_TWIN_RIGHT = RawAnimation.begin().thenPlay("animation.main_battle_tank.fire_twin_right");
    private static final RawAnimation ANIM_FIRE_SIEGE = RawAnimation.begin().thenPlay("animation.main_battle_tank.fire_siege");

    private final AnimatableInstanceCache animCache = GeckoLibUtil.createInstanceCache(this);

    // Server-side 20 Hz state (all timers strictly tickCount-based per AGENTS.md §6)
    private int stateStartTick = 0;
    private int siegeEnteredTick = -MIN_SIEGE_HOLD_TICKS;
    private int lastUndeployFinishedTick = -REDEPLOY_COOLDOWN_TICKS;
    private int nextFireTick = 0;
    private int lastSiegeFiredTick = -100;
    private int lastTargetSeenTick = 0;
    private int deployQualifySinceTick = -1;
    private int obstructedSinceTick = -1;
    private int closeThreatSinceTick = -1;
    private int rearAttackFirstTick = -1;
    private int lastRearAttackTick = -100;
    private int lastSiteCheckTick = -SITE_CACHE_TICKS;
    private int siteFailBackoffUntilTick = 0;
    @Nullable
    private TankDeploySiteValidator.ValidationResult cachedSiteResult = null;

    // Periodic close-threat scan & stability tracking
    private int lastCloseScanTick = -CLOSE_SCAN_INTERVAL_TICKS;
    private double cachedNearestGroundThreatDist = Double.MAX_VALUE;
    private int cachedCloseUnder13Count = 0;
    private boolean cachedHasThreatUnder16 = false;
    private int airborneTicks = 0;
    private int liquidTicks = 0;

    // Advance-stuck detector for AUTO tactical deploy
    private Vec3 stuckCheckPos = Vec3.ZERO;
    private int stuckSinceTick = -1;
    private boolean advanceStuck = false;

    // Firing, chassis yaw & movement state
    private boolean fireLeftNext = true;
    private boolean lockedBodyYawValid = false;
    private float lockedBodyYaw = 0.0F;
    private boolean pivotingInPlace = false;
    private float serverTurretRelYaw = 0.0F;
    private float serverGunPitch = 0.0F;
    private float serverCommanderYaw = 0.0F;
    private float commanderScanDir = 1.0F;
    private boolean destructionTriggered = false;
    private final Map<Integer, Integer> crushCooldownUntilTick = new HashMap<>();

    // Squad command state (explicit binding required via TacticalBatonItem)
    @Nullable
    private UUID commanderUuid;
    private SquadOrderMode squadOrderMode = SquadOrderMode.NONE;
    @Nullable
    private BlockPos squadOrderPos;

    // Server-authoritative player driving & manual gunnery inputs (C2STankControlPayload)
    private float playerThrottleInput = 0.0F;
    private float playerSmoothedThrottle = 0.0F;
    private float playerSteerInput = 0.0F;
    private boolean playerFiringInput = false;
    @Nullable
    private Vec3 playerAimWorldPos = null;
    private int lastPlayerInputTick = -100;
    private int lastImmobileHintTick = -IMMOBILE_HINT_COOLDOWN_TICKS;
    private int lastBarrelBlockedHintTick = -BARREL_BLOCKED_HINT_COOLDOWN_TICKS;

    // Client interpolation cache
    private float prevClientTurretRelYaw = 0.0F;
    private float clientTurretRelYaw = 0.0F;
    private float prevClientGunPitch = 0.0F;
    private float clientGunPitch = 0.0F;
    private float prevClientCommanderYaw = 0.0F;
    private float clientCommanderYaw = 0.0F;
    private boolean guiPreview = false;

    // 11-segment dynamic multipart hitboxes covering full Tank Mode (6.0x8.85b) & Siege Mode (8.9x10.0b)
    private final TankPartEntity partHullFront;
    private final TankPartEntity partHullCore;
    private final TankPartEntity partHullRear;
    private final TankPartEntity partTrackFl;
    private final TankPartEntity partTrackFr;
    private final TankPartEntity partTrackRl;
    private final TankPartEntity partTrackRr;
    private final TankPartEntity partSideLegL;
    private final TankPartEntity partSideLegR;
    private final TankPartEntity partTurretCore;
    private final TankPartEntity partTurretRearVent;
    private final TankPartEntity[] hitboxParts;
    private boolean partsInitialized = false;

    public MainBattleTankEntity(EntityType<? extends MainBattleTankEntity> entityType, Level level) {
        super(entityType, level);
        this.xpReward = 45;
        this.setPersistenceRequired();
        this.moveControl = new ForwardOnlyTankMoveControl(this);

        this.partHullFront = new TankPartEntity(this, "hull_front", TankPartEntity.TankHitZone.FRONT_GLACIS, 2.80F, 1.65F);
        this.partHullCore = new TankPartEntity(this, "hull_core", TankPartEntity.TankHitZone.CORE_HULL, 2.90F, 1.90F);
        this.partHullRear = new TankPartEntity(this, "hull_rear", TankPartEntity.TankHitZone.REAR_ENGINE, 2.80F, 1.75F);
        this.partTrackFl = new TankPartEntity(this, "track_fl", TankPartEntity.TankHitZone.TRACK_POD, 2.15F, 1.50F);
        this.partTrackFr = new TankPartEntity(this, "track_fr", TankPartEntity.TankHitZone.TRACK_POD, 2.15F, 1.50F);
        this.partTrackRl = new TankPartEntity(this, "track_rl", TankPartEntity.TankHitZone.TRACK_POD, 2.15F, 1.50F);
        this.partTrackRr = new TankPartEntity(this, "track_rr", TankPartEntity.TankHitZone.TRACK_POD, 2.15F, 1.50F);
        this.partSideLegL = new TankPartEntity(this, "side_leg_l", TankPartEntity.TankHitZone.SIDE_LEG, 1.65F, 1.40F);
        this.partSideLegR = new TankPartEntity(this, "side_leg_r", TankPartEntity.TankHitZone.SIDE_LEG, 1.65F, 1.40F);
        this.partTurretCore = new TankPartEntity(this, "turret_core", TankPartEntity.TankHitZone.TURRET_CORE, 2.50F, 1.65F);
        this.partTurretRearVent = new TankPartEntity(this, "turret_rear_vent", TankPartEntity.TankHitZone.TURRET_REAR_VENT, 1.90F, 1.15F);
        this.hitboxParts = new TankPartEntity[]{
                this.partHullFront,
                this.partHullCore,
                this.partHullRear,
                this.partTrackFl,
                this.partTrackFr,
                this.partTrackRl,
                this.partTrackRr,
                this.partSideLegL,
                this.partSideLegR,
                this.partTurretCore,
                this.partTurretRearVent
        };
        this.setId(ENTITY_COUNTER.getAndAdd(this.hitboxParts.length + 1) + 1);
    }

    @Override
    public void setId(int id) {
        super.setId(id);
        if (this.hitboxParts != null) {
            for (int i = 0; i < this.hitboxParts.length; i++) {
                this.hitboxParts[i].setId(id + i + 1);
            }
        }
    }

    @Override
    public void recreateFromPacket(ClientboundAddEntityPacket packet) {
        super.recreateFromPacket(packet);
        this.updateHitboxParts(true);
    }

    @Override
    public boolean isMultipartEntity() {
        return true;
    }

    @Override
    public PartEntity<?>[] getParts() {
        return this.hitboxParts;
    }

    @Override
    public boolean canCollideWith(Entity other) {
        if (other instanceof PartEntity<?> part && part.getParent() == this) {
            return false;
        }
        return super.canCollideWith(other);
    }

    public static AttributeSupplier.Builder createAttributes() {
        return PathfinderMob.createMobAttributes()
                .add(Attributes.MAX_HEALTH, 420.0D)
                .add(Attributes.ARMOR, 22.0D)
                .add(Attributes.ARMOR_TOUGHNESS, 8.0D)
                .add(Attributes.KNOCKBACK_RESISTANCE, 1.0D)
                .add(Attributes.MOVEMENT_SPEED, 0.21D)
                .add(Attributes.FOLLOW_RANGE, SIEGE_MAX_RANGE)
                .add(Attributes.STEP_HEIGHT, 1.25D);
    }

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder builder) {
        super.defineSynchedData(builder);
        builder.define(DATA_FACTION, Faction.EMERALD.id());
        builder.define(DATA_DEPLOY_STATE, STATE_TANK);
        builder.define(DATA_STANCE_MODE, STANCE_AUTO);
        builder.define(DATA_DEPLOY_PROGRESS, 0.0F);
        builder.define(DATA_BODY_YAW, 0.0F);
        builder.define(DATA_TURRET_REL_YAW, 0.0F);
        builder.define(DATA_GUN_PITCH, 0.0F);
        builder.define(DATA_COMMANDER_YAW, 0.0F);
        builder.define(DATA_SIEGE_CHARGE_GLOW, 0.0F);
        builder.define(DATA_RELOAD_PROGRESS, 1.0F);
        builder.define(DATA_MOVING_VISUAL, false);
    }

    @Override
    protected void registerGoals() {
        this.goalSelector.addGoal(0, new TankFloatGoal(this));
        this.goalSelector.addGoal(1, new TankSquadOrderGoal(this));
        this.goalSelector.addGoal(2, new TankCombatGoal(this));
        this.goalSelector.addGoal(3, new TankStrollGoal(this, 0.78D));

        this.targetSelector.addGoal(1, new FactionNearestTargetGoal(
                this,
                SIEGE_MAX_RANGE,
                FactionNearestTargetGoal.TargetPreference.BALANCED,
                20,
                null,
                null
        ));
    }

    @Override
    protected BodyRotationControl createBodyControl() {
        return new BodyRotationControl(this) {
            @Override
            public void clientTick() {
                if (!MainBattleTankEntity.this.level().isClientSide && !MainBattleTankEntity.this.isInGuiPreview()) {
                    MainBattleTankEntity.this.yBodyRot = MainBattleTankEntity.this.getYRot();
                }
                MainBattleTankEntity.this.yHeadRot = Mth.rotateIfNecessary(
                        MainBattleTankEntity.this.yHeadRot,
                        MainBattleTankEntity.this.yBodyRot,
                        (float) MainBattleTankEntity.this.getMaxHeadYRot()
                );
            }
        };
    }

    @Override
    @Nullable
    public SpawnGroupData finalizeSpawn(
            ServerLevelAccessor level,
            DifficultyInstance difficulty,
            MobSpawnType spawnType,
            @Nullable SpawnGroupData spawnGroupData
    ) {
        SpawnGroupData data = super.finalizeSpawn(level, difficulty, spawnType, spawnGroupData);
        float initYaw = this.getYRot();
        this.yBodyRot = initYaw;
        this.yBodyRotO = initYaw;
        this.yRotO = initYaw;
        this.yHeadRot = initYaw;
        this.yHeadRotO = initYaw;
        this.lockedBodyYaw = initYaw;
        this.entityData.set(DATA_BODY_YAW, initYaw);
        this.updateHitboxParts(true);
        return data;
    }

    // -------------------------------------------------------------------------
    // Faction, Squad Command & State Accessors
    // -------------------------------------------------------------------------
    @Override
    public Faction getFaction() {
        return factionById(this.entityData.get(DATA_FACTION));
    }

    @Override
    public void setFaction(Faction faction) {
        this.entityData.set(DATA_FACTION, faction.id());
        this.setTarget(null);
    }

    @Override
    public void assignCommander(@Nullable UUID commanderUuid) {
        this.commanderUuid = commanderUuid;
    }

    @Override
    @Nullable
    public UUID getCommanderUuid() {
        return this.commanderUuid;
    }

    @Override
    public boolean requiresExplicitCommandBinding() {
        return true;
    }

    @Override
    public void setSquadFollow() {
        this.squadOrderMode = SquadOrderMode.FOLLOW;
        this.squadOrderPos = null;
        if (this.level() instanceof ServerLevel serverLevel && this.commanderUuid != null) {
            Player commander = serverLevel.getPlayerByUUID(this.commanderUuid);
            if (commander != null && this.distanceToSqr(commander) > 14.0D * 14.0D) {
                this.breakSiegeForSquadOrder();
            }
        }
    }

    @Override
    public void setSquadMoveTo(@Nullable BlockPos targetPos) {
        if (targetPos == null) {
            this.clearSquadOrder();
            return;
        }
        this.squadOrderPos = targetPos.immutable();
        this.squadOrderMode = SquadOrderMode.MOVE_TO;
        double distSqr = this.distanceToSqr(targetPos.getX() + 0.5D, targetPos.getY(), targetPos.getZ() + 0.5D);
        if (distSqr > 5.5D * 5.5D) {
            this.breakSiegeForSquadOrder();
        }
    }

    @Override
    public void clearSquadOrder() {
        this.squadOrderMode = SquadOrderMode.NONE;
        this.squadOrderPos = null;
    }

    @Override
    public SquadOrderMode getSquadOrderMode() {
        return this.squadOrderMode;
    }

    @Override
    @Nullable
    public BlockPos getSquadOrderPos() {
        return this.squadOrderPos;
    }

    private void breakSiegeForSquadOrder() {
        if (this.getStanceMode() == STANCE_MANUAL_SIEGE) {
            this.entityData.set(DATA_STANCE_MODE, STANCE_AUTO);
        }
        byte state = this.getDeployState();
        if (state == STATE_SIEGE) {
            this.beginUndeploy();
        } else if (state == STATE_DEPLOYING) {
            this.tryEarlyCancelDeploy();
        }
    }

    public byte getDeployState() {
        return this.entityData.get(DATA_DEPLOY_STATE);
    }

    public byte getStanceMode() {
        return this.entityData.get(DATA_STANCE_MODE);
    }

    public float getDeployProgress() {
        return this.entityData.get(DATA_DEPLOY_PROGRESS);
    }

    public float getSiegeChargeGlow() {
        return this.entityData.get(DATA_SIEGE_CHARGE_GLOW);
    }

    public float getReloadProgress() {
        return this.entityData.get(DATA_RELOAD_PROGRESS);
    }

    public boolean isMovingVisually() {
        return this.entityData.get(DATA_MOVING_VISUAL);
    }

    public boolean isInSiegeMode() {
        return this.getDeployState() == STATE_SIEGE;
    }

    public boolean isImmobileMode() {
        return this.getDeployState() != STATE_TANK;
    }

    @Override
    public boolean isDisplacementAnchored() {
        return this.isImmobileMode();
    }

    public boolean isManualSiegeLocked() {
        return this.getStanceMode() == STANCE_MANUAL_SIEGE;
    }

    public boolean isInGuiPreview() {
        return this.guiPreview;
    }

    public void setGuiPreview(boolean preview) {
        this.guiPreview = preview;
    }

    public float getSyncedBodyYaw() {
        return this.entityData.get(DATA_BODY_YAW);
    }

    public float getTurretRelYaw() {
        return this.entityData.get(DATA_TURRET_REL_YAW);
    }

    public float getInterpolatedTurretRelYaw(float partialTick) {
        return Mth.rotLerp(partialTick, this.prevClientTurretRelYaw, this.clientTurretRelYaw);
    }

    public float getInterpolatedGunPitch(float partialTick) {
        return Mth.lerp(partialTick, this.prevClientGunPitch, this.clientGunPitch);
    }

    public float getInterpolatedCommanderYaw(float partialTick) {
        return Mth.rotLerp(partialTick, this.prevClientCommanderYaw, this.clientCommanderYaw);
    }

    public ShellStats getActiveShellStats() {
        return this.isInSiegeMode() ? ShellStats.MBT_SIEGE_SHOCK_SHELL : ShellStats.MBT_TWIN_CANNON_SHELL;
    }

    public double getActiveBarrelLength() {
        return this.isInSiegeMode() ? SIEGE_BARREL_LENGTH : TWIN_BARREL_LENGTH;
    }

    /**
     * Client-side interpolated gun pivot aligned with the rendered turret centerline for HUD aim projection.
     */
    public Vec3 getInterpolatedGunPivotWorld(float partialTick) {
        double ix = Mth.lerp(partialTick, this.xo, this.getX());
        double iy = Mth.lerp(partialTick, this.yo, this.getY());
        double iz = Mth.lerp(partialTick, this.zo, this.getZ());
        float renderedBodyYaw = Mth.rotLerp(partialTick, this.yBodyRotO, this.yBodyRot);
        float worldTurretYaw = this.getSyncedBodyYaw() + this.getInterpolatedTurretRelYaw(partialTick);
        boolean siegeMode = this.isInSiegeMode();

        Vec3 bodyFwd = Vec3.directionFromRotation(0.0F, renderedBodyYaw);
        Vec3 turretCenter = new Vec3(ix, iy, iz)
                .add(bodyFwd.scale(-TURRET_PIVOT_Z))
                .add(0.0D, siegeMode ? SIEGE_GUN_PIVOT_Y : TWIN_GUN_PIVOT_Y, 0.0D);
        Vec3 turretFwd = Vec3.directionFromRotation(0.0F, worldTurretYaw);
        return turretCenter.add(turretFwd.scale(siegeMode ? SIEGE_GUN_FWD_FROM_TURRET : TWIN_GUN_FWD_FROM_TURRET));
    }

    /**
     * Client-side interpolated world barrel direction matching the exact GeckoLib rendered gun angle (AGENTS.md §1).
     */
    public Vec3 getInterpolatedBarrelDirection(float partialTick) {
        float worldTurretYaw = this.getSyncedBodyYaw() + this.getInterpolatedTurretRelYaw(partialTick);
        float gunPitch = this.getInterpolatedGunPitch(partialTick);
        return Vec3.directionFromRotation(gunPitch, worldTurretYaw);
    }

    // -------------------------------------------------------------------------
    // Single-Seat Pilot Control (IControllableVehicle), Seating & Cabin Protection
    // -------------------------------------------------------------------------
    @Override
    @Nullable
    public Entity getDriverPassenger() {
        Entity first = this.getFirstPassenger();
        if (first instanceof Player && first.isAlive() && !first.isSpectator()) {
            return first;
        }
        return null;
    }

    @Override
    @Nullable
    public Entity getGunnerPassenger(int weaponSlot) {
        return this.getDriverPassenger();
    }

    @Override
    protected boolean canAddPassenger(Entity passenger) {
        return this.getPassengers().isEmpty()
                && passenger instanceof Player
                && this.isAlive()
                && !this.isDeadOrDying();
    }

    @Override
    protected void positionRider(Entity passenger, MoveFunction callback) {
        if (!this.hasPassenger(passenger)) {
            return;
        }
        float progress = this.getDeployProgress();
        double chassisYOffset = -0.1875D * smoothstep(0.45F, 0.65F, progress);
        double turretLiftOffset = 0.28125D * smoothstep(0.58F, 0.83F, progress);
        Vec3 fwd = Vec3.directionFromRotation(0.0F, this.yBodyRot);
        Vec3 turretPivot = this.position().add(fwd.scale(-TURRET_PIVOT_Z));
        // Seat base at tankY + 3.25 -> player eye (+1.62) sits at tankY + 4.87, clearing the 4.40b turret roof cleanly
        double seatY = this.getY() + 3.25D + chassisYOffset + turretLiftOffset;
        callback.accept(passenger, turretPivot.x, seatY, turretPivot.z);
    }

    @Override
    public Vec3 getDismountLocationForPassenger(LivingEntity passenger) {
        Vec3 fwd = Vec3.directionFromRotation(0.0F, this.yBodyRot);
        Vec3 left = new Vec3(fwd.z, 0.0D, -fwd.x);
        double sideDist = this.isImmobileMode() ? 4.45D : 3.65D;
        double[][] offsets = {
                {sideDist, 0.0D},
                {-sideDist, 0.0D},
                {sideDist, -1.8D},
                {-sideDist, -1.8D},
                {0.0D, -5.0D},
                {0.0D, 5.0D}
        };
        for (double[] off : offsets) {
            double cx = this.getX() + left.x * off[0] + fwd.x * off[1];
            double cz = this.getZ() + left.z * off[0] + fwd.z * off[1];
            for (int dy = 0; dy <= 2; dy++) {
                double cy = this.getY() + dy;
                AABB standBox = passenger.getDimensions(Pose.STANDING).makeBoundingBox(cx, cy, cz);
                if (this.level().noCollision(passenger, standBox)) {
                    return new Vec3(cx, cy + 0.05D, cz);
                }
            }
        }
        return new Vec3(this.getX(), this.getY() + 4.45D, this.getZ());
    }

    @Override
    protected void removePassenger(Entity passenger) {
        super.removePassenger(passenger);
        if (!this.level().isClientSide) {
            this.resetPlayerControlState();
            if (this.level() instanceof ServerLevel serverLevel) {
                serverLevel.playSound(null, this.getX(), this.getY() + 3.2D, this.getZ(),
                        SoundEvents.IRON_TRAPDOOR_OPEN, SoundSource.PLAYERS, 0.70F, 0.72F);
            }
        }
    }

    private void resetPlayerControlState() {
        this.playerThrottleInput = 0.0F;
        this.playerSmoothedThrottle = 0.0F;
        this.playerSteerInput = 0.0F;
        this.playerFiringInput = false;
        this.playerAimWorldPos = null;
        this.pivotingInPlace = false;
    }

    /**
     * Enclosed armored cabin protection: cancels external non-void/non-kill damage to a player riding a live tank.
     */
    public static void onLivingIncomingDamage(LivingIncomingDamageEvent event) {
        if (event.getEntity() instanceof Player player
                && player.getVehicle() instanceof MainBattleTankEntity tank
                && tank.isAlive()
                && !tank.isDeadOrDying()
                && !event.getSource().is(DamageTypeTags.BYPASSES_INVULNERABILITY)) {
            event.setCanceled(true);
        }
    }

    public void applyPlayerControlInput(
            ServerPlayer driver,
            float throttle,
            float steer,
            boolean firing,
            Vec3 aimWorldPos
    ) {
        if (this.getDriverPassenger() != driver) {
            return;
        }
        this.playerThrottleInput = Mth.clamp(throttle, -1.0F, 1.0F);
        this.playerSteerInput = Mth.clamp(steer, -1.0F, 1.0F);
        this.playerFiringInput = firing;
        this.playerAimWorldPos = aimWorldPos;
        this.lastPlayerInputTick = this.tickCount;
    }

    public void togglePlayerDeploy(ServerPlayer driver) {
        if (this.getDriverPassenger() != driver || !(this.level() instanceof ServerLevel serverLevel)) {
            return;
        }
        byte state = this.getDeployState();
        if (state == STATE_TANK) {
            TankDeploySiteValidator.ValidationResult site = TankDeploySiteValidator.validate(this, this.yBodyRot, null);
            if (!site.valid()) {
                driver.displayClientMessage(site.buildFailureMessage(), true);
                TankDeploySiteValidator.sendFailureParticles(serverLevel, driver, site);
                serverLevel.playSound(null, this.getX(), this.getY() + 2.5D, this.getZ(),
                        SoundEvents.VILLAGER_NO, SoundSource.PLAYERS, 0.75F, 0.85F);
                return;
            }
            this.entityData.set(DATA_STANCE_MODE, STANCE_MANUAL_SIEGE);
            this.clearSquadOrder();
            this.beginDeploy();
            driver.displayClientMessage(
                    Component.translatable("message.villagerwarfare.mbt.pilot_deploying").withStyle(ChatFormatting.GOLD),
                    true
            );
        } else if (state == STATE_SIEGE) {
            this.entityData.set(DATA_STANCE_MODE, STANCE_AUTO);
            this.beginUndeploy();
            driver.displayClientMessage(
                    Component.translatable("message.villagerwarfare.mbt.pilot_undeploying").withStyle(ChatFormatting.AQUA),
                    true
            );
        } else if (state == STATE_DEPLOYING) {
            int elapsed = Math.max(0, this.tickCount - this.stateStartTick);
            if (elapsed < EARLY_CANCEL_TICKS) {
                this.entityData.set(DATA_STANCE_MODE, STANCE_AUTO);
                this.tryEarlyCancelDeploy();
                driver.displayClientMessage(
                        Component.translatable("message.villagerwarfare.mbt.pilot_deploy_cancelled").withStyle(ChatFormatting.AQUA),
                        true
                );
            } else {
                this.entityData.set(DATA_STANCE_MODE, STANCE_MANUAL_TANK);
                driver.displayClientMessage(
                        Component.translatable("message.villagerwarfare.mbt.pilot_undeploy_queued").withStyle(ChatFormatting.YELLOW),
                        true
                );
            }
        }
    }

    // -------------------------------------------------------------------------
    // Player Interaction (Bare-Hand = Board Tank; Shift + Bare-Hand = Cycle AI Stance)
    // -------------------------------------------------------------------------
    @Override
    protected InteractionResult mobInteract(Player player, InteractionHand hand) {
        if (hand != InteractionHand.MAIN_HAND || !player.getItemInHand(hand).isEmpty()) {
            return InteractionResult.PASS;
        }
        if (!player.isCreative() && !IFactionUnit.areAllied(player, this)) {
            return InteractionResult.PASS;
        }
        if (this.hasPassenger(player)) {
            return InteractionResult.PASS;
        }
        if (this.level() instanceof ServerLevel serverLevel) {
            if (!player.isShiftKeyDown()) {
                if (!this.getPassengers().isEmpty()) {
                    player.displayClientMessage(
                            Component.translatable("message.villagerwarfare.mbt.seat_occupied").withStyle(ChatFormatting.RED),
                            true
                    );
                    return InteractionResult.sidedSuccess(false);
                }
                this.clearSquadOrder();
                this.getNavigation().stop();
                this.setTarget(null);
                if (player.startRiding(this)) {
                    this.resetPlayerControlState();
                    this.lastPlayerInputTick = this.tickCount;
                    serverLevel.playSound(null, this.getX(), this.getY() + 3.2D, this.getZ(),
                            SoundEvents.IRON_TRAPDOOR_CLOSE, SoundSource.PLAYERS, 0.80F, 0.68F);
                    player.displayClientMessage(
                            Component.translatable(
                                    "message.villagerwarfare.mbt.boarded",
                                    Component.keybind("key.villagerwarfare.vehicle_deploy"),
                                    Component.keybind("key.sneak")
                            ).withStyle(ChatFormatting.GREEN),
                            true
                    );
                }
                return InteractionResult.sidedSuccess(false);
            }

            byte currentStance = this.getStanceMode();
            byte nextStance = switch (currentStance) {
                case STANCE_AUTO -> STANCE_MANUAL_SIEGE;
                case STANCE_MANUAL_SIEGE -> STANCE_MANUAL_TANK;
                default -> STANCE_AUTO;
            };

            byte state = this.getDeployState();
            if (nextStance == STANCE_MANUAL_SIEGE) {
                if (state == STATE_TANK) {
                    TankDeploySiteValidator.ValidationResult site = TankDeploySiteValidator.validate(this, this.yBodyRot, null);
                    if (!site.valid()) {
                        player.displayClientMessage(site.buildFailureMessage(), true);
                        if (player instanceof ServerPlayer serverPlayer) {
                            TankDeploySiteValidator.sendFailureParticles(serverLevel, serverPlayer, site);
                        }
                        serverLevel.playSound(null, this.getX(), this.getY() + 1.5D, this.getZ(),
                                SoundEvents.VILLAGER_NO, SoundSource.PLAYERS, 0.75F, 0.85F);
                        return InteractionResult.sidedSuccess(false);
                    }
                    this.entityData.set(DATA_STANCE_MODE, STANCE_MANUAL_SIEGE);
                    this.clearSquadOrder();
                    this.beginDeploy();
                } else {
                    this.entityData.set(DATA_STANCE_MODE, STANCE_MANUAL_SIEGE);
                    this.clearSquadOrder();
                }
                player.displayClientMessage(
                        Component.translatable("message.villagerwarfare.mbt.stance_manual_siege").withStyle(ChatFormatting.GOLD),
                        true
                );
            } else if (nextStance == STANCE_MANUAL_TANK) {
                this.entityData.set(DATA_STANCE_MODE, STANCE_MANUAL_TANK);
                if (state == STATE_SIEGE) {
                    this.beginUndeploy();
                } else if (state == STATE_DEPLOYING) {
                    this.tryEarlyCancelDeploy();
                }
                player.displayClientMessage(
                        Component.translatable("message.villagerwarfare.mbt.stance_manual_tank").withStyle(ChatFormatting.AQUA),
                        true
                );
            } else {
                this.entityData.set(DATA_STANCE_MODE, STANCE_AUTO);
                player.displayClientMessage(
                        Component.translatable("message.villagerwarfare.mbt.stance_auto").withStyle(ChatFormatting.GREEN),
                        true
                );
            }
        }
        return InteractionResult.sidedSuccess(this.level().isClientSide);
    }

    // -------------------------------------------------------------------------
    // Core 20 Hz Tick & Client Interpolation
    // -------------------------------------------------------------------------
    @Override
    public void tick() {
        super.tick();
        if (this.level() instanceof ServerLevel serverLevel) {
            this.tickServerSystems(serverLevel);
        } else {
            this.tickClientVisuals();
        }
    }

    private void tickServerSystems(ServerLevel serverLevel) {
        // 1. Resolve active pilot or validate autonomous AI combat target
        Entity driverEntity = this.getDriverPassenger();
        ServerPlayer pilot = driverEntity instanceof ServerPlayer sp ? sp : null;
        LivingEntity target = null;
        if (pilot != null) {
            if (this.getTarget() != null) {
                this.setTarget(null);
            }
            if (this.tickCount - this.lastPlayerInputTick > PLAYER_INPUT_TIMEOUT_TICKS) {
                this.playerThrottleInput = 0.0F;
                this.playerSteerInput = 0.0F;
                this.playerFiringInput = false;
            }
        } else {
            target = this.getTarget();
            if (target != null && !this.isValidCombatTarget(target)) {
                this.setTarget(null);
                target = null;
            }
            if (this.tickCount - this.lastCloseScanTick >= CLOSE_SCAN_INTERVAL_TICKS) {
                this.scanNearbyGroundThreats(serverLevel);
            }
        }

        // 2. Stability & liquid emergency check (overrides both AUTO and MANUAL_SIEGE!)
        byte state = this.getDeployState();
        if (state == STATE_DEPLOYING || state == STATE_SIEGE) {
            this.airborneTicks = !this.onGround() ? this.airborneTicks + 1 : 0;
            this.liquidTicks = (this.isInWaterOrBubble() || this.isInLava()) ? this.liquidTicks + 1 : 0;
            if (this.airborneTicks >= EMERGENCY_AIRBORNE_TICKS || this.liquidTicks >= EMERGENCY_LIQUID_TICKS) {
                this.triggerEmergencyUndeploy(serverLevel);
                state = this.getDeployState();
            }
        } else {
            this.airborneTicks = 0;
            this.liquidTicks = 0;
        }

        // 3. 5-Beat DEPLOYING & Asymmetric UNDEPLOYING timers, SFX/VFX, and smooth pitch handoffs
        if (state == STATE_DEPLOYING) {
            this.getNavigation().stop();
            this.setDeltaMovement(0.0D, this.getDeltaMovement().y, 0.0D);
            int elapsed = Math.max(0, this.tickCount - this.stateStartTick);
            this.entityData.set(DATA_DEPLOY_PROGRESS, Mth.clamp(elapsed / (float) DEPLOY_DURATION_TICKS, 0.0F, 1.0F));
            this.tickDeployBeatEffects(serverLevel, elapsed);

            // Smooth pitch handoff: level twin cannons early, pre-lock -32 deg before entering STATE_SIEGE
            if (elapsed <= 14) {
                this.serverGunPitch = stepPitch(this.serverGunPitch, 0.0F, GUN_PITCH_SPEED * 1.4F);
            } else if (elapsed >= 28) {
                this.serverGunPitch = SIEGE_IDLE_PITCH;
            }
            // Slow turret yaw pre-aim during deployment
            if (pilot != null && this.playerAimWorldPos != null) {
                double dx = this.playerAimWorldPos.x - this.getX();
                double dz = this.playerAimWorldPos.z - this.getZ();
                if (dx * dx + dz * dz > 1.0E-4D) {
                    float aimYaw = (float) (Mth.atan2(-dx, dz) * Mth.RAD_TO_DEG);
                    float desiredRelYaw = Mth.wrapDegrees(aimYaw - this.yBodyRot);
                    this.serverTurretRelYaw = stepAngle(this.serverTurretRelYaw, desiredRelYaw, DEPLOY_TURRET_YAW_SPEED * 1.4F);
                }
            } else if (target != null) {
                float desiredRelYaw = Mth.wrapDegrees(this.computeYawTo(target) - this.yBodyRot);
                this.serverTurretRelYaw = stepAngle(this.serverTurretRelYaw, desiredRelYaw, DEPLOY_TURRET_YAW_SPEED);
            }

            if (elapsed >= DEPLOY_DURATION_TICKS) {
                this.finishDeploy();
                state = this.getDeployState();
            }
        } else if (state == STATE_UNDEPLOYING) {
            this.getNavigation().stop();
            this.setDeltaMovement(0.0D, this.getDeltaMovement().y, 0.0D);
            int elapsed = Math.max(0, this.tickCount - this.stateStartTick);
            this.entityData.set(DATA_DEPLOY_PROGRESS, Mth.clamp(1.0F - elapsed / (float) UNDEPLOY_DURATION_TICKS, 0.0F, 1.0F));
            this.tickUndeployBeatEffects(serverLevel, elapsed);

            // Smooth pitch handoff: return siege pitch to -32 deg in early retract, then level to 0 deg before STATE_TANK
            if (elapsed <= 8) {
                this.serverGunPitch = stepPitch(this.serverGunPitch, SIEGE_IDLE_PITCH, 7.5F);
            } else if (elapsed >= 16) {
                this.serverGunPitch = 0.0F;
            }

            if (elapsed >= UNDEPLOY_DURATION_TICKS) {
                this.finishUndeploy(serverLevel);
                state = this.getDeployState();
            }
        } else if (state == STATE_SIEGE) {
            this.getNavigation().stop();
            this.setDeltaMovement(0.0D, this.getDeltaMovement().y, 0.0D);
            this.entityData.set(DATA_DEPLOY_PROGRESS, 1.0F);
        } else {
            this.entityData.set(DATA_DEPLOY_PROGRESS, 0.0F);
        }

        // 4. Lock body yaw after super.tick() MoveControl / BodyRotationControl (AGENTS.md §2)
        if (this.isImmobileMode()) {
            if (!this.lockedBodyYawValid) {
                this.lockedBodyYaw = this.yBodyRot;
                this.lockedBodyYawValid = true;
            }
            this.yBodyRot = this.lockedBodyYaw;
            this.yBodyRotO = this.lockedBodyYaw;
            this.setYRot(this.lockedBodyYaw);
            this.yHeadRot = this.lockedBodyYaw;
        } else {
            this.lockedBodyYaw = this.yBodyRot;
            this.lockedBodyYawValid = false;
        }

        // 5. Mobile track crush, foliage trampling & visual movement sync
        double dxMoved = this.getX() - this.xo;
        double dzMoved = this.getZ() - this.zo;
        double horizMoveSqr = dxMoved * dxMoved + dzMoved * dzMoved;
        boolean movingNow = state == STATE_TANK && (horizMoveSqr > 2.5E-4D || this.pivotingInPlace);
        this.entityData.set(DATA_MOVING_VISUAL, movingNow);
        if (state == STATE_TANK && this.onGround() && horizMoveSqr > 9.0E-4D) {
            this.tickMobileTrackEffects(serverLevel);
        }

        // 6. Track advance-stuck progress for tactical auto-deploy (AI only)
        if (pilot == null) {
            this.updateAdvanceStuckTracker(state, target);
        }

        // 7. Player manual gunnery OR autonomous tactical state machine + ballistic aiming & firing
        float chargeGlow = 0.0F;
        if (state == STATE_SIEGE) {
            // Post-fire radiator vent steam puffs
            int sinceFire = this.tickCount - this.lastSiegeFiredTick;
            if (sinceFire > 0 && sinceFire <= 22 && sinceFire % 5 == 0) {
                this.emitRearVentSteam(serverLevel, 3);
            }
        }

        if (pilot != null) {
            chargeGlow = this.tickPlayerGunnery(serverLevel, pilot, state);
        } else {
            // Highest-priority tactical MOVE_TO order always breaks siege so the tank advances immediately
            if (state == STATE_SIEGE && this.hasActiveSquadMoveOrder()) {
                this.breakSiegeForSquadOrder();
                state = this.getDeployState();
            }

            if (state == STATE_SIEGE) {
                // Exclude AIR targets from Siege Cannon: switch to a ground hostile if one is available
                if (target != null && UnitTagHelper.isAir(target)) {
                    LivingEntity groundAlt = this.findNearestSiegeGroundTarget(serverLevel);
                    if (groundAlt != null) {
                        this.setTarget(groundAlt);
                        target = groundAlt;
                    }
                }

                // Evaluate AUTO undeploy triggers
                if (this.getStanceMode() == STANCE_AUTO && this.shouldAutoUndeployFromSiege(serverLevel, target)) {
                    this.beginUndeploy();
                    state = STATE_UNDEPLOYING;
                }
            }

            if (state == STATE_TANK && this.getStanceMode() == STANCE_AUTO) {
                this.evaluateAutoDeploy(serverLevel, target);
                state = this.getDeployState();
            }

            if (target != null) {
                this.lastTargetSeenTick = this.tickCount;
                double dist = this.distanceTo(target);
                boolean canSee = this.hasLineOfSight(target);

                if (state == STATE_TANK) {
                    this.aimAndMaybeFire(serverLevel, target, false, dist, canSee);
                } else if (state == STATE_SIEGE) {
                    if (!UnitTagHelper.isAir(target)) {
                        boolean readyToEngage = this.aimAndMaybeFire(serverLevel, target, true, dist, canSee);
                        int rem = this.nextFireTick - this.tickCount;
                        if (readyToEngage && rem >= 0 && rem <= SIEGE_CHARGE_GLOW_TICKS) {
                            chargeGlow = 1.0F - (rem / (float) SIEGE_CHARGE_GLOW_TICKS);
                        }
                    } else {
                        // Air target only: cannot engage with siege cannon -> accumulate obstruction timer
                        if (this.obstructedSinceTick < 0) {
                            this.obstructedSinceTick = this.tickCount;
                        }
                        this.serverGunPitch = stepPitch(this.serverGunPitch, SIEGE_IDLE_PITCH, 2.0F);
                    }
                }
            } else {
                this.obstructedSinceTick = -1;
                this.deployQualifySinceTick = -1;
                this.serverCommanderYaw += this.commanderScanDir * 1.4F;
                if (Math.abs(this.serverCommanderYaw) > 75.0F) {
                    this.commanderScanDir = -this.commanderScanDir;
                }
                if (state == STATE_TANK) {
                    this.serverTurretRelYaw = stepAngle(this.serverTurretRelYaw, 0.0F, 2.0F);
                    this.serverGunPitch = stepPitch(this.serverGunPitch, 0.0F, 2.0F);
                } else if (state == STATE_SIEGE) {
                    this.serverGunPitch = stepPitch(this.serverGunPitch, SIEGE_IDLE_PITCH, 2.0F);
                }
            }
        }

        // 8. Sync body yaw, turret angles, reload progress & charge glow every server tick (AGENTS.md §1/§2)
        float reloadProgress = 0.0F;
        if (state == STATE_TANK) {
            reloadProgress = Mth.clamp(
                    1.0F - Math.max(0, this.nextFireTick - this.tickCount) / (float) TWIN_FIRE_INTERVAL_TICKS,
                    0.0F,
                    1.0F
            );
        } else if (state == STATE_SIEGE) {
            reloadProgress = Mth.clamp(
                    1.0F - Math.max(0, this.nextFireTick - this.tickCount) / (float) SIEGE_FIRE_INTERVAL_TICKS,
                    0.0F,
                    1.0F
            );
        }
        this.entityData.set(DATA_RELOAD_PROGRESS, reloadProgress);
        this.entityData.set(DATA_SIEGE_CHARGE_GLOW, chargeGlow);
        this.entityData.set(DATA_BODY_YAW, this.yBodyRot);
        this.entityData.set(DATA_TURRET_REL_YAW, this.serverTurretRelYaw);
        this.entityData.set(DATA_GUN_PITCH, this.serverGunPitch);
        this.entityData.set(DATA_COMMANDER_YAW, this.serverCommanderYaw);
        this.updateHitboxParts(!this.partsInitialized);
    }

    private void tickClientVisuals() {
        float syncedBody = this.getSyncedBodyYaw();
        if (this.isImmobileMode()) {
            this.yBodyRot = syncedBody;
            this.yBodyRotO = syncedBody;
        } else {
            this.yBodyRot = Mth.rotLerp(0.35F, this.yBodyRot, syncedBody);
        }

        this.prevClientTurretRelYaw = this.clientTurretRelYaw;
        this.clientTurretRelYaw = Mth.rotLerp(0.45F, this.clientTurretRelYaw, this.entityData.get(DATA_TURRET_REL_YAW));

        this.prevClientGunPitch = this.clientGunPitch;
        this.clientGunPitch = Mth.lerp(0.45F, this.clientGunPitch, this.entityData.get(DATA_GUN_PITCH));

        this.prevClientCommanderYaw = this.clientCommanderYaw;
        this.clientCommanderYaw = Mth.rotLerp(0.35F, this.clientCommanderYaw, this.entityData.get(DATA_COMMANDER_YAW));

        this.updateHitboxParts(!this.partsInitialized);
    }

    /**
     * Synchronizes all 11 dynamic {@link TankPartEntity} hitboxes to the exact 5-beat Tank/Siege geometry
     * on both server and client so projectiles, hitscan rays, melee hits, interactions, and F3+B boxes
     * match the full 6.0x8.85 -> 8.9x10.0 block silhouette without clipping or dead spots.
     */
    private void updateHitboxParts(boolean snapOld) {
        if (this.hitboxParts == null) {
            return;
        }
        float bodyYawDeg = this.yBodyRot;
        float turretRelDeg = this.level().isClientSide ? this.clientTurretRelYaw : this.serverTurretRelYaw;
        float progress = this.getDeployProgress();

        double chassisDropFrac = smoothstep(0.45F, 0.65F, progress);
        double trackFrac = smoothstep(0.12F, 0.43F, progress);
        double legFrac = smoothstep(0.15F, 0.60F, progress);
        double turretFrac = smoothstep(0.58F, 0.83F, progress);

        double chassisYOffset = -0.1875D * chassisDropFrac;          // -3.0 px drop in Siege Mode
        double turretLiftOffset = 0.28125D * turretFrac;             // +4.5 px lift in Siege Mode

        Vec3 origin = this.position();
        Vec3 fwd = Vec3.directionFromRotation(0.0F, bodyYawDeg);
        Vec3 left = new Vec3(fwd.z, 0.0D, -fwd.x);

        // 1. Hull front glacis, core tub, and rear engine deck
        placeTankPart(this.partHullFront, origin, left, fwd, 0.00D, 0.56D + chassisYOffset, 2.35D, snapOld);
        placeTankPart(this.partHullCore, origin, left, fwd, 0.00D, 0.56D + chassisYOffset, -0.05D, snapOld);
        placeTankPart(this.partHullRear, origin, left, fwd, 0.00D, 0.62D + chassisYOffset, -2.25D, snapOld);

        // 2. Four independent split track pods (Tank parallel -> Siege X-splay)
        double frontTrackL = Mth.lerp(trackFrac, 2.16D, 3.03D);
        double frontTrackF = Mth.lerp(trackFrac, 2.95D, 3.31D);
        double rearTrackL = Mth.lerp(trackFrac, 2.28D, 2.97D);
        double rearTrackF = Mth.lerp(trackFrac, -2.95D, -3.26D);
        placeTankPart(this.partTrackFl, origin, left, fwd, frontTrackL, 0.00D, frontTrackF, snapOld);
        placeTankPart(this.partTrackFr, origin, left, fwd, -frontTrackL, 0.00D, frontTrackF, snapOld);
        placeTankPart(this.partTrackRl, origin, left, fwd, rearTrackL, 0.00D, rearTrackF, snapOld);
        placeTankPart(this.partTrackRr, origin, left, fwd, -rearTrackL, 0.00D, rearTrackF, snapOld);

        // 3. Built-in mid-hull side sponsons -> 282 deg flipped flush-docked ground stabilizer legs
        double sideLegL = Mth.lerp(legFrac, 1.80D, 2.65D);
        double sideLegY = Mth.lerp(legFrac, 0.68D, 0.00D);
        placeTankPart(this.partSideLegL, origin, left, fwd, sideLegL, sideLegY, 0.00D, snapOld);
        placeTankPart(this.partSideLegR, origin, left, fwd, -sideLegL, sideLegY, 0.00D, snapOld);

        // 4. Independent 360 deg turret body & Siege Mode glowing rear radiator weakpoint
        Vec3 turretPivot = origin.add(fwd.scale(-TURRET_PIVOT_Z));
        double turretBaseY = 2.55D + chassisYOffset + turretLiftOffset;
        this.partTurretCore.moveToBottom(turretPivot.x, origin.y + turretBaseY, turretPivot.z, snapOld);

        Vec3 turretBack = Vec3.directionFromRotation(0.0F, bodyYawDeg + turretRelDeg).scale(-1.0D);
        double bustleBackDist = Mth.lerp(turretFrac, 1.55D, 2.20D);
        Vec3 ventPos = turretPivot.add(turretBack.scale(bustleBackDist));
        this.partTurretRearVent.moveToBottom(ventPos.x, origin.y + turretBaseY + 0.05D, ventPos.z, snapOld);

        this.partsInitialized = true;
    }

    private static void placeTankPart(
            TankPartEntity part,
            Vec3 origin,
            Vec3 left,
            Vec3 fwd,
            double localLeft,
            double localBaseY,
            double localFwd,
            boolean snapOld
    ) {
        double wx = origin.x + left.x * localLeft + fwd.x * localFwd;
        double wy = origin.y + localBaseY;
        double wz = origin.z + left.z * localLeft + fwd.z * localFwd;
        part.moveToBottom(wx, wy, wz, snapOld);
    }

    private static double smoothstep(float edge0, float edge1, float x) {
        if (edge1 <= edge0) {
            return x >= edge1 ? 1.0D : 0.0D;
        }
        float t = Mth.clamp((x - edge0) / (edge1 - edge0), 0.0F, 1.0F);
        return t * t * (3.0F - 2.0F * t);
    }

    // -------------------------------------------------------------------------
    // Deploy / Undeploy State Transitions & 5-Beat SFX / VFX
    // -------------------------------------------------------------------------
    private void beginDeploy() {
        this.entityData.set(DATA_DEPLOY_STATE, STATE_DEPLOYING);
        this.entityData.set(DATA_DEPLOY_PROGRESS, 0.0F);
        this.stateStartTick = this.tickCount;
        this.deployQualifySinceTick = -1;
        this.obstructedSinceTick = -1;
        this.lockedBodyYaw = this.yBodyRot;
        this.lockedBodyYawValid = true;
        this.getNavigation().stop();
        if (this.level() instanceof ServerLevel serverLevel) {
            serverLevel.playSound(null, this.getX(), this.getY(), this.getZ(),
                    SoundEvents.PISTON_EXTEND, SoundSource.HOSTILE, 1.0F, 0.55F);
            serverLevel.playSound(null, this.getX(), this.getY() + 1.0D, this.getZ(),
                    SoundEvents.FIRE_EXTINGUISH, SoundSource.HOSTILE, 0.35F, 1.50F);
            this.emitCornerHydraulicSteam(serverLevel);
        }
    }

    private void finishDeploy() {
        this.entityData.set(DATA_DEPLOY_STATE, STATE_SIEGE);
        this.entityData.set(DATA_DEPLOY_PROGRESS, 1.0F);
        this.stateStartTick = this.tickCount;
        this.siegeEnteredTick = this.tickCount;
        this.serverGunPitch = SIEGE_IDLE_PITCH;
        this.nextFireTick = Math.max(this.nextFireTick, this.tickCount + SIEGE_READY_DELAY_TICKS);
        this.obstructedSinceTick = -1;
        this.closeThreatSinceTick = -1;
        this.rearAttackFirstTick = -1;
        this.applySiegeArmorModifiers();

        // Converge queued stance or highest-priority pending MOVE_TO order
        if (this.getStanceMode() == STANCE_MANUAL_TANK
                || (!this.isPlayerDriving() && this.hasActiveSquadMoveOrder())) {
            if (this.isPlayerDriving()) {
                this.entityData.set(DATA_STANCE_MODE, STANCE_AUTO);
            }
            this.beginUndeploy();
        }
    }

    private void beginUndeploy() {
        this.removeSiegeArmorModifiers();
        this.entityData.set(DATA_DEPLOY_STATE, STATE_UNDEPLOYING);
        this.entityData.set(DATA_DEPLOY_PROGRESS, 1.0F);
        this.stateStartTick = this.tickCount;
        this.deployQualifySinceTick = -1;
        this.obstructedSinceTick = -1;
        this.closeThreatSinceTick = -1;
        this.rearAttackFirstTick = -1;
        this.getNavigation().stop();
        if (this.level() instanceof ServerLevel serverLevel) {
            serverLevel.playSound(null, this.getX(), this.getY(), this.getZ(),
                    SoundEvents.PISTON_CONTRACT, SoundSource.HOSTILE, 0.95F, 0.65F);
            serverLevel.playSound(null, this.getX(), this.getY() + 2.4D, this.getZ(),
                    SoundEvents.FIRE_EXTINGUISH, SoundSource.HOSTILE, 0.35F, 1.35F);
            this.emitRearVentSteam(serverLevel, 6);
        }
    }

    private void tryEarlyCancelDeploy() {
        int elapsed = Math.max(0, this.tickCount - this.stateStartTick);
        if (elapsed < EARLY_CANCEL_TICKS) {
            // Early abort before anchor slam (< 0.50s): smoothly cross-fade directly back to STATE_TANK
            this.removeSiegeArmorModifiers();
            this.entityData.set(DATA_DEPLOY_STATE, STATE_TANK);
            this.entityData.set(DATA_DEPLOY_PROGRESS, 0.0F);
            this.stateStartTick = this.tickCount;
            this.lockedBodyYawValid = false;
            this.serverGunPitch = Mth.clamp(this.serverGunPitch, TANK_MIN_PITCH, TANK_MAX_PITCH);
            if (this.level() instanceof ServerLevel serverLevel) {
                serverLevel.playSound(null, this.getX(), this.getY(), this.getZ(),
                        SoundEvents.PISTON_CONTRACT, SoundSource.HOSTILE, 0.85F, 0.72F);
            }
        }
    }

    private void finishUndeploy(ServerLevel serverLevel) {
        this.removeSiegeArmorModifiers();
        this.entityData.set(DATA_DEPLOY_STATE, STATE_TANK);
        this.entityData.set(DATA_DEPLOY_PROGRESS, 0.0F);
        this.stateStartTick = this.tickCount;
        this.lastUndeployFinishedTick = this.tickCount;
        this.serverGunPitch = 0.0F;
        this.lockedBodyYawValid = false;
        serverLevel.playSound(null, this.getX(), this.getY(), this.getZ(),
                SoundEvents.IRON_TRAPDOOR_CLOSE, SoundSource.HOSTILE, 0.90F, 0.65F);

        // Converge queued MANUAL_SIEGE if player switched mid-undeploy
        if (this.getStanceMode() == STANCE_MANUAL_SIEGE) {
            TankDeploySiteValidator.ValidationResult site = TankDeploySiteValidator.validate(this, this.yBodyRot, null);
            if (site.valid()) {
                this.beginDeploy();
            } else {
                this.entityData.set(DATA_STANCE_MODE, STANCE_AUTO);
            }
        }
    }

    private void triggerEmergencyUndeploy(ServerLevel serverLevel) {
        boolean wasManual = this.getStanceMode() == STANCE_MANUAL_SIEGE;
        if (wasManual) {
            this.entityData.set(DATA_STANCE_MODE, STANCE_AUTO);
            Component alert = Component.translatable("message.villagerwarfare.mbt.emergency_undeploy")
                    .withStyle(ChatFormatting.GOLD);
            for (ServerPlayer player : serverLevel.players()) {
                if (player.distanceToSqr(this) <= 48.0D * 48.0D && IFactionUnit.areAllied(player, this)) {
                    player.displayClientMessage(alert, true);
                }
            }
        }
        if (this.getDeployState() == STATE_DEPLOYING) {
            int elapsed = Math.max(0, this.tickCount - this.stateStartTick);
            if (elapsed < EARLY_CANCEL_TICKS) {
                this.tryEarlyCancelDeploy();
                return;
            }
        }
        this.beginUndeploy();
    }

    private void tickDeployBeatEffects(ServerLevel serverLevel, int elapsed) {
        if (elapsed == 7) {
            // Side sponson outrigger slide-out & 282 deg outward flip initiation cue
            serverLevel.playSound(null, this.getX(), this.getY() + 1.3D, this.getZ(),
                    SoundEvents.PISTON_EXTEND, SoundSource.HOSTILE, 0.78F, 0.76F);
            this.emitSideLegSteam(serverLevel);
        }
        if (elapsed == 10) {
            serverLevel.playSound(null, this.getX(), this.getY(), this.getZ(),
                    SoundEvents.IRON_TRAPDOOR_CLOSE, SoundSource.HOSTILE, 0.90F, 0.62F);
        }
        if (elapsed == 9 || elapsed == 13 || elapsed == 17) {
            this.emitTrackGroundDust(serverLevel, elapsed == 17 ? 5 : 3);
        }
        if (elapsed == 17) {
            serverLevel.playSound(null, this.getX(), this.getY(), this.getZ(),
                    SoundEvents.IRON_DOOR_CLOSE, SoundSource.HOSTILE, 0.95F, 0.60F);
        }
        if (elapsed == 19) {
            // Connecting girder retracts inward so flipped side legs dock flush against hull
            serverLevel.playSound(null, this.getX(), this.getY() + 1.2D, this.getZ(),
                    SoundEvents.PISTON_CONTRACT, SoundSource.HOSTILE, 0.88F, 0.66F);
        }
        if (elapsed == 24) {
            // Beat 3 Anchor + Dual Side-Leg Spade Slam + Beat 4 Turret Lift cue
            serverLevel.playSound(null, this.getX(), this.getY(), this.getZ(),
                    SoundEvents.ANVIL_LAND, SoundSource.HOSTILE, 1.0F, 0.52F);
            serverLevel.playSound(null, this.getX(), this.getY() + 2.5D, this.getZ(),
                    SoundEvents.PISTON_EXTEND, SoundSource.HOSTILE, 0.95F, 0.85F);
            this.emitAnchorSlamImpact(serverLevel);
        }
        if (elapsed == 30) {
            serverLevel.playSound(null, this.getX(), this.getY() + 2.6D, this.getZ(),
                    SoundEvents.FIRE_EXTINGUISH, SoundSource.HOSTILE, 0.45F, 1.15F);
            this.emitRearVentSteam(serverLevel, 8);
        }
        if (elapsed == 37) {
            serverLevel.playSound(null, this.getX(), this.getY() + 3.0D, this.getZ(),
                    SoundEvents.IRON_DOOR_CLOSE, SoundSource.HOSTILE, 0.95F, 0.95F);
        }
        if (elapsed == 39) {
            serverLevel.playSound(null, this.getX(), this.getY() + 3.0D, this.getZ(),
                    SoundEvents.BEACON_POWER_SELECT, SoundSource.HOSTILE, 0.55F, 1.35F);
        }
    }

    private void tickUndeployBeatEffects(ServerLevel serverLevel, int elapsed) {
        if (elapsed == 12) {
            serverLevel.playSound(null, this.getX(), this.getY() + 2.6D, this.getZ(),
                    SoundEvents.IRON_DOOR_CLOSE, SoundSource.HOSTILE, 0.85F, 0.78F);
        } else if (elapsed == 16) {
            serverLevel.playSound(null, this.getX(), this.getY() + 2.2D, this.getZ(),
                    SoundEvents.PISTON_CONTRACT, SoundSource.HOSTILE, 0.90F, 0.72F);
        } else if (elapsed == 20) {
            serverLevel.playSound(null, this.getX(), this.getY() + 0.8D, this.getZ(),
                    SoundEvents.PISTON_EXTEND, SoundSource.HOSTILE, 0.95F, 0.58F);
        } else if (elapsed == 24 || elapsed == 28) {
            this.emitTrackGroundDust(serverLevel, 2);
        }
    }

    private void emitCornerHydraulicSteam(ServerLevel serverLevel) {
        Vec3 fwd = Vec3.directionFromRotation(0.0F, this.yBodyRot);
        Vec3 left = new Vec3(fwd.z, 0.0D, -fwd.x);
        double[][] corners = {{1.75D, 2.2D}, {-1.75D, 2.2D}, {1.85D, -2.2D}, {-1.85D, -2.2D}};
        for (double[] c : corners) {
            Vec3 p = this.position().add(left.scale(c[0])).add(fwd.scale(c[1])).add(0.0D, 0.85D, 0.0D);
            serverLevel.sendParticles(ParticleTypes.CLOUD, p.x, p.y, p.z, 3, 0.14D, 0.06D, 0.14D, 0.03D);
            serverLevel.sendParticles(ModParticles.VOXEL_SMOKE.get(), p.x, p.y, p.z, 2, 0.14D, 0.06D, 0.14D, 0.03D);
        }
    }

    private void emitTrackGroundDust(ServerLevel serverLevel, int countPerPod) {
        Vec3 fwd = Vec3.directionFromRotation(0.0F, this.yBodyRot);
        Vec3 left = new Vec3(fwd.z, 0.0D, -fwd.x);
        double[][] podCenters = {{3.03D, 3.31D}, {-3.03D, 3.31D}, {2.97D, -3.26D}, {-2.97D, -3.26D}};
        BlockState ground = serverLevel.getBlockState(this.blockPosition().below());
        BlockParticleOption blockOpt = !ground.isAir() ? new BlockParticleOption(ParticleTypes.BLOCK, ground) : null;
        for (double[] c : podCenters) {
            Vec3 p = this.position().add(left.scale(c[0])).add(fwd.scale(c[1])).add(0.0D, 0.18D, 0.0D);
            serverLevel.sendParticles(ModParticles.VOXEL_SMOKE.get(), p.x, p.y, p.z, countPerPod, 0.35D, 0.08D, 0.35D, 0.04D);
            if (blockOpt != null) {
                serverLevel.sendParticles(blockOpt, p.x, p.y, p.z, countPerPod, 0.32D, 0.12D, 0.32D, 0.08D);
            }
        }
    }

    private void emitSideLegSteam(ServerLevel serverLevel) {
        Vec3 fwd = Vec3.directionFromRotation(0.0F, this.yBodyRot);
        Vec3 left = new Vec3(fwd.z, 0.0D, -fwd.x);
        for (double side : new double[]{1.85D, -1.85D}) {
            Vec3 p = this.position().add(left.scale(side)).add(0.0D, 1.35D, 0.0D);
            serverLevel.sendParticles(ParticleTypes.CLOUD, p.x, p.y, p.z, 4, 0.18D, 0.10D, 0.18D, 0.04D);
            serverLevel.sendParticles(ModParticles.VOXEL_SMOKE.get(), p.x, p.y, p.z, 3, 0.16D, 0.08D, 0.16D, 0.03D);
        }
    }

    private void emitAnchorSlamImpact(ServerLevel serverLevel) {
        Vec3 fwd = Vec3.directionFromRotation(0.0F, this.yBodyRot);
        Vec3 left = new Vec3(fwd.z, 0.0D, -fwd.x);
        Vec3 anchor = this.position().add(fwd.scale(2.84D)).add(0.0D, 0.15D, 0.0D);
        BlockState ground = serverLevel.getBlockState(BlockPos.containing(anchor.x, anchor.y - 0.5D, anchor.z));
        BlockParticleOption blockOpt = !ground.isAir() ? new BlockParticleOption(ParticleTypes.BLOCK, ground) : null;

        serverLevel.sendParticles(ModParticles.VOXEL_DEBRIS.get(), anchor.x, anchor.y, anchor.z, 12, 0.45D, 0.14D, 0.45D, 0.16D);
        serverLevel.sendParticles(ModParticles.VOXEL_SMOKE.get(), anchor.x, anchor.y, anchor.z, 10, 0.55D, 0.10D, 0.55D, 0.06D);
        if (blockOpt != null) {
            serverLevel.sendParticles(blockOpt, anchor.x, anchor.y, anchor.z, 14, 0.55D, 0.18D, 0.55D, 0.14D);
        }

        // Dual flush-docked side sponson stabilizer spades impact at exact ±2.96 blocks lateral center (Z = 0)
        for (double side : new double[]{2.96D, -2.96D}) {
            Vec3 padPos = this.position().add(left.scale(side)).add(0.0D, 0.15D, 0.0D);
            BlockState padGround = serverLevel.getBlockState(BlockPos.containing(padPos.x, padPos.y - 0.5D, padPos.z));
            BlockParticleOption padBlockOpt = !padGround.isAir() ? new BlockParticleOption(ParticleTypes.BLOCK, padGround) : blockOpt;
            serverLevel.sendParticles(ModParticles.VOXEL_DEBRIS.get(), padPos.x, padPos.y, padPos.z, 10, 0.42D, 0.14D, 0.50D, 0.15D);
            serverLevel.sendParticles(ModParticles.VOXEL_SMOKE.get(), padPos.x, padPos.y, padPos.z, 9, 0.48D, 0.10D, 0.55D, 0.06D);
            if (padBlockOpt != null) {
                serverLevel.sendParticles(padBlockOpt, padPos.x, padPos.y, padPos.z, 12, 0.48D, 0.18D, 0.55D, 0.13D);
            }
        }
        this.emitTrackGroundDust(serverLevel, 4);
    }

    private void emitRearVentSteam(ServerLevel serverLevel, int count) {
        float turretYaw = this.yBodyRot + this.serverTurretRelYaw;
        Vec3 turretBack = Vec3.directionFromRotation(0.0F, turretYaw).scale(-1.0D);
        Vec3 vent = this.position().add(turretBack.scale(2.1D)).add(0.0D, 3.15D, 0.0D);
        serverLevel.sendParticles(ModParticles.VOXEL_SMOKE.get(), vent.x, vent.y, vent.z, count, 0.45D, 0.22D, 0.45D, 0.05D);
    }

    private void applySiegeArmorModifiers() {
        AttributeInstance armor = this.getAttribute(Attributes.ARMOR);
        if (armor != null && !armor.hasModifier(SIEGE_ARMOR_MOD_ID)) {
            armor.addTransientModifier(new AttributeModifier(SIEGE_ARMOR_MOD_ID, 6.0D, AttributeModifier.Operation.ADD_VALUE));
        }
        AttributeInstance toughness = this.getAttribute(Attributes.ARMOR_TOUGHNESS);
        if (toughness != null && !toughness.hasModifier(SIEGE_TOUGHNESS_MOD_ID)) {
            toughness.addTransientModifier(new AttributeModifier(SIEGE_TOUGHNESS_MOD_ID, 4.0D, AttributeModifier.Operation.ADD_VALUE));
        }
    }

    private void removeSiegeArmorModifiers() {
        AttributeInstance armor = this.getAttribute(Attributes.ARMOR);
        if (armor != null) {
            armor.removeModifier(SIEGE_ARMOR_MOD_ID);
        }
        AttributeInstance toughness = this.getAttribute(Attributes.ARMOR_TOUGHNESS);
        if (toughness != null) {
            toughness.removeModifier(SIEGE_TOUGHNESS_MOD_ID);
        }
    }

    // -------------------------------------------------------------------------
    // Tactical Auto-Deploy / Auto-Undeploy Decision Engine
    // -------------------------------------------------------------------------
    private void scanNearbyGroundThreats(ServerLevel serverLevel) {
        this.lastCloseScanTick = this.tickCount;
        AABB box = this.getBoundingBox().inflate(CLOSE_SCAN_RADIUS, 10.0D, CLOSE_SCAN_RADIUS);
        List<LivingEntity> nearby = serverLevel.getEntitiesOfClass(
                LivingEntity.class,
                box,
                e -> !UnitTagHelper.isAir(e) && this.isValidCombatTarget(e)
        );

        double nearest = Double.MAX_VALUE;
        int under13 = 0;
        for (LivingEntity hostile : nearby) {
            double d = this.distanceTo(hostile);
            if (d < nearest) {
                nearest = d;
            }
            if (d < EMERGENCY_DOUBLE_CLOSE_RANGE) {
                under13++;
            }
        }
        this.cachedNearestGroundThreatDist = nearest;
        this.cachedCloseUnder13Count = under13;
        this.cachedHasThreatUnder16 = nearest < CLOSE_SCAN_RADIUS;
    }

    private void updateAdvanceStuckTracker(byte state, @Nullable LivingEntity target) {
        if (state != STATE_TANK || target == null) {
            this.stuckSinceTick = -1;
            this.advanceStuck = false;
            return;
        }
        double dist = this.distanceTo(target);
        if (dist <= TANK_IDEAL_RANGE) {
            this.stuckSinceTick = -1;
            this.advanceStuck = false;
            return;
        }
        if (this.stuckSinceTick < 0) {
            this.stuckSinceTick = this.tickCount;
            this.stuckCheckPos = this.position();
            this.advanceStuck = false;
            return;
        }
        double dx = this.getX() - this.stuckCheckPos.x;
        double dz = this.getZ() - this.stuckCheckPos.z;
        if (dx * dx + dz * dz >= 0.25D) {
            this.stuckCheckPos = this.position();
            this.stuckSinceTick = this.tickCount;
            this.advanceStuck = false;
        } else if (this.tickCount - this.stuckSinceTick >= ADVANCE_STUCK_TICKS
                || (this.getNavigation().isDone() && this.tickCount - this.stuckSinceTick >= 15)) {
            this.advanceStuck = true;
        }
    }

    private void evaluateAutoDeploy(ServerLevel serverLevel, @Nullable LivingEntity target) {
        if (target == null || this.hasActiveSquadMoveOrder()) {
            this.deployQualifySinceTick = -1;
            return;
        }
        if (this.tickCount - this.lastUndeployFinishedTick < REDEPLOY_COOLDOWN_TICKS
                || this.tickCount < this.siteFailBackoffUntilTick
                || this.cachedHasThreatUnder16
                || UnitTagHelper.isAir(target)
                || !this.hasLineOfSight(target)) {
            this.deployQualifySinceTick = -1;
            return;
        }

        double dist = this.distanceTo(target);
        if (dist < SIEGE_STUCK_DEPLOY_MIN_RANGE || dist > SIEGE_MAX_RANGE) {
            this.deployQualifySinceTick = -1;
            return;
        }

        boolean tacticalQualifies = false;
        if (dist > SIEGE_AUTO_DEPLOY_FAR_RANGE) {
            // > 38m: beyond twin cannon range -> deploy for any ground target unless a lone weak light unit we can roll up on
            boolean loneWeakLight = UnitTagHelper.isLight(target)
                    && target.getHealth() <= 15.0F
                    && !this.advanceStuck
                    && AoETargetingHelper.countHostileUnitsInRadius(
                            serverLevel, this, this.getFaction(), target, CLUSTER_CHECK_RADIUS, true) <= 1;
            tacticalQualifies = !loneWeakLight;
        } else if (dist >= SIEGE_AUTO_DEPLOY_MIN_RANGE) {
            // 22-38m: deploy only for heavy/shielded targets, dense clusters (>= 3 in 4m), or when advance is blocked
            if (UnitTagHelper.isHeavyTarget(target)
                    || UnitTagHelper.isActivelyShielded(target)
                    || this.advanceStuck) {
                tacticalQualifies = true;
            } else {
                int cluster = AoETargetingHelper.countHostileUnitsInRadius(
                        serverLevel, this, this.getFaction(), target, CLUSTER_CHECK_RADIUS, true);
                tacticalQualifies = cluster >= CLUSTER_MIN_HOSTILES;
            }
        } else {
            // 18-22m: only if movement forward is blocked
            tacticalQualifies = this.advanceStuck;
        }

        if (!tacticalQualifies) {
            this.deployQualifySinceTick = -1;
            return;
        }

        if (this.deployQualifySinceTick < 0) {
            this.deployQualifySinceTick = this.tickCount;
            return;
        }
        if (this.tickCount - this.deployQualifySinceTick < DEPLOY_DWELL_TICKS) {
            return;
        }

        // Cached rotated 5-pad site & firing-line validation
        if (this.cachedSiteResult == null || this.tickCount - this.lastSiteCheckTick >= SITE_CACHE_TICKS) {
            this.cachedSiteResult = TankDeploySiteValidator.validate(this, this.yBodyRot, target);
            this.lastSiteCheckTick = this.tickCount;
        }
        if (this.cachedSiteResult.valid()) {
            this.beginDeploy();
        } else {
            this.siteFailBackoffUntilTick = this.tickCount + SITE_FAIL_BACKOFF_TICKS;
            this.deployQualifySinceTick = -1;
            this.cachedSiteResult = null;
        }
    }

    private boolean shouldAutoUndeployFromSiege(ServerLevel serverLevel, @Nullable LivingEntity target) {
        // 1. Emergency close threat skips minimum hold time
        if (this.cachedNearestGroundThreatDist < EMERGENCY_CLOSE_RANGE
                || this.cachedCloseUnder13Count >= 2) {
            return true;
        }

        // Track sustained close threat (< 14m)
        if (this.cachedNearestGroundThreatDist < CLOSE_UNDEPLOY_RANGE) {
            if (this.closeThreatSinceTick < 0) {
                this.closeThreatSinceTick = this.tickCount;
            }
        } else {
            this.closeThreatSinceTick = -1;
        }

        // Decay rear-threat dwell if no recent rear hit
        if (this.rearAttackFirstTick >= 0 && this.tickCount - this.lastRearAttackTick > REAR_THREAT_DECAY_TICKS) {
            this.rearAttackFirstTick = -1;
        }

        // Respect minimum siege hold time for non-emergency undeploy
        if (this.tickCount - this.siegeEnteredTick < MIN_SIEGE_HOLD_TICKS) {
            return false;
        }

        // 2. Sustained close threat (< 14m for >= 20t)
        if (this.closeThreatSinceTick >= 0 && this.tickCount - this.closeThreatSinceTick >= CLOSE_THREAT_DWELL_TICKS) {
            return true;
        }

        // 3. Sustained turret-rear weakpoint attack (>= 35t)
        if (this.rearAttackFirstTick >= 0 && this.tickCount - this.rearAttackFirstTick >= REAR_THREAT_DWELL_TICKS) {
            return true;
        }

        // 4. Out of combat timeout (100t)
        if (target == null) {
            return this.tickCount - this.lastTargetSeenTick >= AUTO_UNDEPLOY_IDLE_TICKS;
        }

        // 5. Target beyond max siege range or sustained inability to fire (80t)
        double dist = this.distanceTo(target);
        if (dist > SIEGE_MAX_RANGE) {
            return this.findNearestSiegeGroundTarget(serverLevel) == null;
        }
        if (this.obstructedSinceTick >= 0 && this.tickCount - this.obstructedSinceTick >= OBSTRUCTED_UNDEPLOY_TICKS) {
            LivingEntity alt = this.findNearestSiegeGroundTarget(serverLevel);
            if (alt != null && alt != target) {
                this.setTarget(alt);
                this.obstructedSinceTick = -1;
                return false;
            }
            return true;
        }
        return false;
    }

    @Nullable
    private LivingEntity findNearestSiegeGroundTarget(ServerLevel serverLevel) {
        AABB box = this.getBoundingBox().inflate(SIEGE_MAX_RANGE, 20.0D, SIEGE_MAX_RANGE);
        List<LivingEntity> candidates = serverLevel.getEntitiesOfClass(
                LivingEntity.class,
                box,
                e -> !UnitTagHelper.isAir(e)
                        && this.isValidCombatTarget(e)
                        && this.distanceTo(e) >= SIEGE_MIN_RANGE
                        && this.hasLineOfSight(e)
        );
        LivingEntity best = null;
        double bestScore = -Double.MAX_VALUE;
        for (LivingEntity c : candidates) {
            double score = 100.0D - this.distanceTo(c);
            if (UnitTagHelper.isHeavyTarget(c)) {
                score += 35.0D;
            }
            if (score > bestScore) {
                bestScore = score;
                best = c;
            }
        }
        return best;
    }

    /**
     * Player-piloted fire-control computer: smoothly slews turret & elevation at real mechanical
     * traverse speeds toward the parallax-free 3D crosshair aim point and fires strictly along the
     * synced barrel direction (AGENTS.md §1).
     */
    private float tickPlayerGunnery(ServerLevel serverLevel, ServerPlayer pilot, byte state) {
        if (state != STATE_TANK && state != STATE_SIEGE) {
            return 0.0F;
        }
        boolean siegeMode = state == STATE_SIEGE;
        Vec3 aimTarget = this.playerAimWorldPos;
        if (aimTarget == null) {
            aimTarget = pilot.getEyePosition().add(pilot.getLookAngle().scale(48.0D));
        }

        ShellStats stats = siegeMode ? ShellStats.MBT_SIEGE_SHOCK_SHELL : ShellStats.MBT_TWIN_CANNON_SHELL;
        float minPitch = siegeMode ? SIEGE_MIN_PITCH : TANK_MIN_PITCH;
        float maxPitch = siegeMode ? SIEGE_MAX_PITCH : TANK_MAX_PITCH;
        double barrelLen = siegeMode ? SIEGE_BARREL_LENGTH : TWIN_BARREL_LENGTH;
        double barrelRadius = siegeMode ? 0.30D : 0.22D;

        Vec3 pivotWorld = this.computeGunPivotWorld(siegeMode, this.yBodyRot, this.serverTurretRelYaw, this.fireLeftNext);
        BallisticsMath.AimSolution solution = BallisticsMath.solveParabolicAim(
                pivotWorld,
                aimTarget,
                Vec3.ZERO,
                stats.speedOrRange(),
                stats.gravity(),
                stats.drag(),
                minPitch,
                maxPitch
        );

        float desiredRelYaw = Mth.wrapDegrees(solution.yawDeg() - this.yBodyRot);
        float desiredPitch = Mth.clamp(solution.pitchDeg(), minPitch, maxPitch);
        float yawSpeed = siegeMode ? PLAYER_SIEGE_TURRET_YAW_SPEED : PLAYER_TANK_TURRET_YAW_SPEED;

        float candidateRelYaw = stepAngle(this.serverTurretRelYaw, desiredRelYaw, yawSpeed);
        float candidatePitch = stepPitch(this.serverGunPitch, desiredPitch, PLAYER_GUN_PITCH_SPEED);
        Vec3 nextPivot = this.computeGunPivotWorld(siegeMode, this.yBodyRot, candidateRelYaw, this.fireLeftNext);

        boolean nextClear = TurretBarrelObstacleSolver.isBarrelClearFromPivot(
                serverLevel, this, nextPivot, this.yBodyRot + candidateRelYaw, candidatePitch, barrelLen, barrelRadius
        );
        if (nextClear) {
            this.serverTurretRelYaw = candidateRelYaw;
            this.serverGunPitch = candidatePitch;
        } else {
            // Allow smooth pitch adjustment or reverse-arc yaw around obstacles without clipping walls
            float elevatedPitch = stepPitch(this.serverGunPitch, minPitch, PLAYER_GUN_PITCH_SPEED);
            float shortDiff = Mth.wrapDegrees(desiredRelYaw - this.serverTurretRelYaw);
            if (TurretBarrelObstacleSolver.isBarrelClearFromPivot(
                    serverLevel, this, pivotWorld, this.yBodyRot + this.serverTurretRelYaw, elevatedPitch, barrelLen, barrelRadius)) {
                this.serverGunPitch = elevatedPitch;
            } else if (Math.abs(shortDiff) > 20.0F) {
                float reverseRelYaw = Mth.wrapDegrees(this.serverTurretRelYaw - Math.signum(shortDiff) * yawSpeed);
                Vec3 revPivot = this.computeGunPivotWorld(siegeMode, this.yBodyRot, reverseRelYaw, this.fireLeftNext);
                if (TurretBarrelObstacleSolver.isBarrelClearFromPivot(
                        serverLevel, this, revPivot, this.yBodyRot + reverseRelYaw, candidatePitch, barrelLen, barrelRadius)) {
                    this.serverTurretRelYaw = reverseRelYaw;
                    this.serverGunPitch = candidatePitch;
                }
            }
        }

        // Commander panoramic sight tracks pilot camera direction ahead of heavy turret slew
        float desiredSightRel = Mth.wrapDegrees(pilot.getYHeadRot() - (this.yBodyRot + this.serverTurretRelYaw));
        this.serverCommanderYaw = stepAngle(this.serverCommanderYaw, desiredSightRel, 14.0F);

        if (this.playerFiringInput && this.tickCount >= this.nextFireTick) {
            float worldYaw = this.yBodyRot + this.serverTurretRelYaw;
            Vec3 finalPivot = this.computeGunPivotWorld(siegeMode, this.yBodyRot, this.serverTurretRelYaw, this.fireLeftNext);
            boolean barrelClear = TurretBarrelObstacleSolver.isBarrelClearFromPivot(
                    serverLevel, this, finalPivot, worldYaw, this.serverGunPitch, barrelLen, barrelRadius
            );
            if (!barrelClear) {
                if (this.tickCount - this.lastBarrelBlockedHintTick >= BARREL_BLOCKED_HINT_COOLDOWN_TICKS) {
                    this.lastBarrelBlockedHintTick = this.tickCount;
                    pilot.displayClientMessage(
                            Component.translatable("message.villagerwarfare.mbt.barrel_blocked").withStyle(ChatFormatting.RED),
                            true
                    );
                    serverLevel.playSound(null, finalPivot.x, finalPivot.y, finalPivot.z,
                            SoundEvents.UI_BUTTON_CLICK.value(), SoundSource.PLAYERS, 0.55F, 0.65F);
                }
            } else {
                LivingEntity shellOwner = IFactionUnit.areAllied(pilot, this) ? pilot : this;
                if (siegeMode) {
                    this.fireSiegeCannon(serverLevel, aimTarget, shellOwner);
                    this.lastSiegeFiredTick = this.tickCount;
                    this.nextFireTick = this.tickCount + SIEGE_FIRE_INTERVAL_TICKS;
                } else {
                    this.fireTwinCannon(serverLevel, aimTarget, this.fireLeftNext, shellOwner);
                    this.fireLeftNext = !this.fireLeftNext;
                    this.nextFireTick = this.tickCount + TWIN_FIRE_INTERVAL_TICKS;
                }
            }
        }

        if (siegeMode) {
            int rem = this.nextFireTick - this.tickCount;
            if (rem <= 0) {
                return 0.72F;
            }
            if (rem <= SIEGE_CHARGE_GLOW_TICKS) {
                return (1.0F - (rem / (float) SIEGE_CHARGE_GLOW_TICKS)) * 0.72F;
            }
        }
        return 0.0F;
    }

    // -------------------------------------------------------------------------
    // Ballistic Aiming, Barrel Obstacle Avoidance & Firing
    // -------------------------------------------------------------------------
    private boolean aimAndMaybeFire(
            ServerLevel serverLevel,
            LivingEntity target,
            boolean siegeMode,
            double dist,
            boolean canSee
    ) {
        Vec3 targetCenter = target.getBoundingBox().getCenter();
        Vec3 targetVel = new Vec3(target.getX() - target.xo, target.getY() - target.yo, target.getZ() - target.zo);
        if (targetVel.lengthSqr() > 1.44D) {
            targetVel = Vec3.ZERO;
        }

        ShellStats stats = siegeMode ? ShellStats.MBT_SIEGE_SHOCK_SHELL : ShellStats.MBT_TWIN_CANNON_SHELL;
        float minPitch = siegeMode ? SIEGE_MIN_PITCH : TANK_MIN_PITCH;
        float maxPitch = siegeMode ? SIEGE_MAX_PITCH : TANK_MAX_PITCH;
        double barrelLen = siegeMode ? SIEGE_BARREL_LENGTH : TWIN_BARREL_LENGTH;
        double barrelRadius = siegeMode ? 0.30D : 0.22D;

        Vec3 pivotWorld = this.computeGunPivotWorld(siegeMode, this.yBodyRot, this.serverTurretRelYaw, this.fireLeftNext);
        BallisticsMath.AimSolution solution = BallisticsMath.solveParabolicAim(
                pivotWorld,
                targetCenter,
                targetVel,
                stats.speedOrRange(),
                stats.gravity(),
                stats.drag(),
                minPitch,
                maxPitch
        );

        float desiredRelYaw = Mth.wrapDegrees(solution.yawDeg() - this.yBodyRot);
        float desiredPitch = Mth.clamp(solution.pitchDeg(), minPitch, maxPitch);
        float yawSpeed = siegeMode ? SIEGE_TURRET_YAW_SPEED : TANK_TURRET_YAW_SPEED;

        float candidateRelYaw = stepAngle(this.serverTurretRelYaw, desiredRelYaw, yawSpeed);
        float candidatePitch = stepPitch(this.serverGunPitch, desiredPitch, GUN_PITCH_SPEED);
        Vec3 nextPivot = this.computeGunPivotWorld(siegeMode, this.yBodyRot, candidateRelYaw, this.fireLeftNext);

        // Barrel obstacle guard: avoid rotating long barrels straight through solid walls
        boolean nextClear = TurretBarrelObstacleSolver.isBarrelClearFromPivot(
                serverLevel, this, nextPivot, this.yBodyRot + candidateRelYaw, candidatePitch, barrelLen, barrelRadius
        );
        if (nextClear) {
            this.serverTurretRelYaw = candidateRelYaw;
            this.serverGunPitch = candidatePitch;
        } else {
            // 1. Try elevating over low cover while holding yaw; 2. Else try reverse-arc yaw if target is far around
            float elevatedPitch = stepPitch(this.serverGunPitch, minPitch, GUN_PITCH_SPEED);
            float shortDiff = Mth.wrapDegrees(desiredRelYaw - this.serverTurretRelYaw);
            if (TurretBarrelObstacleSolver.isBarrelClearFromPivot(
                    serverLevel, this, pivotWorld, this.yBodyRot + this.serverTurretRelYaw, elevatedPitch, barrelLen, barrelRadius)) {
                this.serverGunPitch = elevatedPitch;
            } else if (Math.abs(shortDiff) > 20.0F) {
                float reverseRelYaw = Mth.wrapDegrees(this.serverTurretRelYaw - Math.signum(shortDiff) * yawSpeed);
                Vec3 revPivot = this.computeGunPivotWorld(siegeMode, this.yBodyRot, reverseRelYaw, this.fireLeftNext);
                if (TurretBarrelObstacleSolver.isBarrelClearFromPivot(
                        serverLevel, this, revPivot, this.yBodyRot + reverseRelYaw, candidatePitch, barrelLen, barrelRadius)) {
                    this.serverTurretRelYaw = reverseRelYaw;
                    this.serverGunPitch = candidatePitch;
                }
            }
        }
        this.serverCommanderYaw = stepAngle(this.serverCommanderYaw, 0.0F, 5.0F);

        float worldYaw = this.yBodyRot + this.serverTurretRelYaw;
        Vec3 finalPivot = this.computeGunPivotWorld(siegeMode, this.yBodyRot, this.serverTurretRelYaw, this.fireLeftNext);
        boolean barrelClear = TurretBarrelObstacleSolver.isBarrelClearFromPivot(
                serverLevel, this, finalPivot, worldYaw, this.serverGunPitch, barrelLen, barrelRadius
        );

        float yawErr = Math.abs(Mth.wrapDegrees(desiredRelYaw - this.serverTurretRelYaw));
        float pitchErr = Math.abs(desiredPitch - this.serverGunPitch);
        boolean inRange = siegeMode
                ? (dist >= SIEGE_MIN_RANGE && dist <= SIEGE_MAX_RANGE)
                : (dist <= TANK_ENGAGE_RANGE);

        // Strictly forbid blind-firing when unclamped ideal pitch is outside mechanical limits or out of ballistic envelope
        boolean canFireGeometry = inRange && canSee && solution.inPitchLimits() && barrelClear;
        if (siegeMode) {
            if (!canFireGeometry) {
                if (this.obstructedSinceTick < 0) {
                    this.obstructedSinceTick = this.tickCount;
                }
            } else {
                this.obstructedSinceTick = -1;
            }
        }

        if (canFireGeometry && yawErr <= 5.5F && pitchErr <= 5.5F && this.tickCount >= this.nextFireTick) {
            if (siegeMode) {
                this.fireSiegeCannon(serverLevel, targetCenter);
                this.lastSiegeFiredTick = this.tickCount;
                this.nextFireTick = this.tickCount + SIEGE_FIRE_INTERVAL_TICKS;
            } else {
                this.fireTwinCannon(serverLevel, targetCenter, this.fireLeftNext);
                this.fireLeftNext = !this.fireLeftNext;
                this.nextFireTick = this.tickCount + TWIN_FIRE_INTERVAL_TICKS;
            }
        }
        return canFireGeometry;
    }

    private void fireTwinCannon(ServerLevel serverLevel, Vec3 targetCenter, boolean leftBarrel) {
        this.fireTwinCannon(serverLevel, targetCenter, leftBarrel, this);
    }

    private void fireTwinCannon(ServerLevel serverLevel, Vec3 targetCenter, boolean leftBarrel, LivingEntity shellOwner) {
        float worldYaw = this.yBodyRot + this.serverTurretRelYaw;
        Vec3 aimDir = Vec3.directionFromRotation(this.serverGunPitch, worldYaw);
        Vec3 pivot = this.computeGunPivotWorld(false, this.yBodyRot, this.serverTurretRelYaw, leftBarrel);
        Vec3 visualMuzzle = pivot.add(aimDir.scale(TWIN_BARREL_LENGTH));
        Vec3 spawnPos = this.computeClampedMuzzlePos(serverLevel, pivot, aimDir, TWIN_BARREL_LENGTH, targetCenter);

        BaseShellEntity shell = new BaseShellEntity(serverLevel, shellOwner, spawnPos, aimDir, ShellStats.MBT_TWIN_CANNON_SHELL);
        serverLevel.addFreshEntity(shell);

        serverLevel.sendParticles(ModParticles.MUZZLE_FLASH.get(),
                visualMuzzle.x, visualMuzzle.y, visualMuzzle.z, 3, 0.14D, 0.14D, 0.14D, 0.04D);
        serverLevel.sendParticles(ModParticles.VOXEL_SMOKE.get(),
                visualMuzzle.x, visualMuzzle.y, visualMuzzle.z, 10, 0.25D, 0.20D, 0.25D, 0.06D);

        serverLevel.playSound(null, visualMuzzle.x, visualMuzzle.y, visualMuzzle.z,
                SoundEvents.GENERIC_EXPLODE.value(), SoundSource.HOSTILE, 1.9F, 0.85F + this.random.nextFloat() * 0.12F);

        this.triggerAnim("fire_controller", leftBarrel ? "fire_twin_left" : "fire_twin_right");
    }

    private void fireSiegeCannon(ServerLevel serverLevel, Vec3 targetCenter) {
        this.fireSiegeCannon(serverLevel, targetCenter, this);
    }

    private void fireSiegeCannon(ServerLevel serverLevel, Vec3 targetCenter, LivingEntity shellOwner) {
        float worldYaw = this.yBodyRot + this.serverTurretRelYaw;
        Vec3 aimDir = Vec3.directionFromRotation(this.serverGunPitch, worldYaw);
        Vec3 pivot = this.computeGunPivotWorld(true, this.yBodyRot, this.serverTurretRelYaw, false);
        Vec3 visualMuzzle = pivot.add(aimDir.scale(SIEGE_BARREL_LENGTH));
        Vec3 spawnPos = this.computeClampedMuzzlePos(serverLevel, pivot, aimDir, SIEGE_BARREL_LENGTH, targetCenter);

        BaseShellEntity shell = new BaseShellEntity(serverLevel, shellOwner, spawnPos, aimDir, ShellStats.MBT_SIEGE_SHOCK_SHELL);
        serverLevel.addFreshEntity(shell);

        serverLevel.sendParticles(ModParticles.MUZZLE_FLASH.get(),
                visualMuzzle.x, visualMuzzle.y, visualMuzzle.z, 8, 0.30D, 0.30D, 0.30D, 0.08D);
        serverLevel.sendParticles(ParticleTypes.SOUL_FIRE_FLAME,
                visualMuzzle.x, visualMuzzle.y, visualMuzzle.z, 12, 0.26D, 0.26D, 0.26D, 0.14D);
        serverLevel.sendParticles(ParticleTypes.END_ROD,
                visualMuzzle.x, visualMuzzle.y, visualMuzzle.z, 6, 0.22D, 0.22D, 0.22D, 0.16D);
        serverLevel.sendParticles(ModParticles.VOXEL_SMOKE.get(),
                visualMuzzle.x, visualMuzzle.y, visualMuzzle.z, 22, 0.45D, 0.35D, 0.45D, 0.09D);
        serverLevel.sendParticles(ModParticles.VOXEL_DEBRIS.get(),
                visualMuzzle.x, visualMuzzle.y, visualMuzzle.z, 10, 0.25D, 0.25D, 0.25D, 0.18D);

        serverLevel.playSound(null, visualMuzzle.x, visualMuzzle.y, visualMuzzle.z,
                SoundEvents.GENERIC_EXPLODE.value(), SoundSource.HOSTILE, 3.2F, 0.52F + this.random.nextFloat() * 0.08F);
        serverLevel.playSound(null, visualMuzzle.x, visualMuzzle.y, visualMuzzle.z,
                SoundEvents.FIREWORK_ROCKET_LARGE_BLAST, SoundSource.HOSTILE, 2.4F, 0.46F + this.random.nextFloat() * 0.08F);

        this.triggerAnim("fire_controller", "fire_siege");
    }

    /**
     * Package-visible helper for {@link TankDeploySiteValidator} to compute the deployed siege trunnion
     * pivot at an arbitrary candidate world turret yaw.
     */
    Vec3 computeSiegePivotAtYaw(float bodyYawDeg, float worldTurretYawDeg) {
        return this.computeGunPivotWorld(true, bodyYawDeg, Mth.wrapDegrees(worldTurretYawDeg - bodyYawDeg), false);
    }

    /**
     * Computes world-space gun pivot aligned 1:1 with .geo.json pivots (AGENTS.md §1).
     */
    private Vec3 computeGunPivotWorld(boolean siegeMode, float bodyYawDeg, float turretRelYawDeg, boolean leftBarrel) {
        Vec3 bodyFwd = Vec3.directionFromRotation(0.0F, bodyYawDeg);
        Vec3 turretCenter = this.position()
                .add(bodyFwd.scale(-TURRET_PIVOT_Z))
                .add(0.0D, siegeMode ? SIEGE_GUN_PIVOT_Y : TWIN_GUN_PIVOT_Y, 0.0D);

        float worldTurretYaw = bodyYawDeg + turretRelYawDeg;
        Vec3 turretFwd = Vec3.directionFromRotation(0.0F, worldTurretYaw);
        Vec3 turretRight = new Vec3(-turretFwd.z, 0.0D, turretFwd.x);

        if (siegeMode) {
            return turretCenter.add(turretFwd.scale(SIEGE_GUN_FWD_FROM_TURRET));
        }
        double sideSign = leftBarrel ? -1.0D : 1.0D; // left = -right in Minecraft world coords
        return turretCenter
                .add(turretFwd.scale(TWIN_GUN_FWD_FROM_TURRET))
                .add(turretRight.scale(sideSign * TWIN_GUN_SIDE_OFFSET));
    }

    /**
     * Close-range anti-clipping clamp + solid block collider check (AGENTS.md §5).
     */
    private Vec3 computeClampedMuzzlePos(ServerLevel level, Vec3 pivot, Vec3 aimDir, double barrelLen, Vec3 targetCenter) {
        double distToTarget = pivot.distanceTo(targetCenter);
        double spawnDist = Math.min(barrelLen, Math.max(0.75D, distToTarget - 0.35D));
        Vec3 candidate = pivot.add(aimDir.scale(spawnDist));
        BlockHitResult clip = level.clip(new ClipContext(
                pivot,
                candidate,
                ClipContext.Block.COLLIDER,
                ClipContext.Fluid.NONE,
                CollisionContext.empty()
        ));
        if (clip.getType() != HitResult.Type.MISS) {
            return clip.getLocation().subtract(aimDir.scale(0.18D));
        }
        return candidate;
    }

    // -------------------------------------------------------------------------
    // Mobile Track Crush (Hostile LIGHT Ground Units) & Foliage Trampling
    // -------------------------------------------------------------------------
    private void tickMobileTrackEffects(ServerLevel serverLevel) {
        // 1. Trample replaceable non-solid vegetation & thin snow along track footprint
        if ((this.tickCount & 1) == 0) {
            AABB footBox = this.getBoundingBox().inflate(0.35D, 0.0D, 0.35D);
            int minX = Mth.floor(footBox.minX);
            int maxX = Mth.floor(footBox.maxX);
            int minY = Mth.floor(this.getY());
            int maxY = minY + 1;
            int minZ = Mth.floor(footBox.minZ);
            int maxZ = Mth.floor(footBox.maxZ);
            for (BlockPos pos : BlockPos.betweenClosed(minX, minY, minZ, maxX, maxY, maxZ)) {
                BlockState state = serverLevel.getBlockState(pos);
                if (!state.isAir()
                        && state.getFluidState().isEmpty()
                        && state.canBeReplaced()
                        && state.getCollisionShape(serverLevel, pos).isEmpty()) {
                    serverLevel.destroyBlock(pos, false, this);
                }
            }
        }

        // 2. Crush & shove hostile LIGHT ground units touching track footprint
        if (this.crushCooldownUntilTick.size() > 32) {
            this.crushCooldownUntilTick.entrySet().removeIf(entry -> entry.getValue() <= this.tickCount);
        }
        AABB crushBox = this.getBoundingBox().inflate(0.55D, 0.05D, 0.55D);
        List<LivingEntity> victims = serverLevel.getEntitiesOfClass(
                LivingEntity.class,
                crushBox,
                e -> e != this
                        && e.isAlive()
                        && !e.isSpectator()
                        && !UnitTagHelper.isAir(e)
                        && UnitTagHelper.isLight(e)
                        && this.getFaction().isHostileTo(IFactionUnit.resolveFaction(e))
        );
        for (LivingEntity victim : victims) {
            int until = this.crushCooldownUntilTick.getOrDefault(victim.getId(), 0);
            if (this.tickCount < until) {
                continue;
            }
            this.crushCooldownUntilTick.put(victim.getId(), this.tickCount + TRACK_CRUSH_COOLDOWN_TICKS);
            victim.hurt(this.damageSources().mobAttack(this), TRACK_CRUSH_DAMAGE);
            Vec3 out = new Vec3(victim.getX() - this.getX(), 0.0D, victim.getZ() - this.getZ());
            Vec3 pushDir = out.lengthSqr() > 1.0E-4D
                    ? out.normalize()
                    : Vec3.directionFromRotation(0.0F, this.yBodyRot);
            ControlTenacityHelper.applyControlledImpulse(victim, pushDir.x * 0.45D, 0.16D, pushDir.z * 0.45D);
            serverLevel.sendParticles(ModParticles.VOXEL_SMOKE.get(),
                    victim.getX(), victim.getY() + 0.3D, victim.getZ(), 4, 0.25D, 0.15D, 0.25D, 0.04D);
            serverLevel.playSound(null, victim.getX(), victim.getY(), victim.getZ(),
                    SoundEvents.IRON_GOLEM_ATTACK, SoundSource.HOSTILE, 0.45F, 0.75F);
        }
    }

    // -------------------------------------------------------------------------
    // Three-Way Directional Armor, Multipart Hit Forwarding & Anchored Immunity
    // -------------------------------------------------------------------------
    public boolean hurtFromPart(TankPartEntity part, DamageSource source, float amount) {
        return this.applyDirectionalHurt(source, amount, part);
    }

    @Override
    public boolean hurt(DamageSource source, float amount) {
        return this.applyDirectionalHurt(source, amount, null);
    }

    private boolean applyDirectionalHurt(DamageSource source, float amount, @Nullable TankPartEntity hitPart) {
        if (!this.level().isClientSide
                && amount > 0.0F
                && !source.is(DamageTypeTags.BYPASSES_INVULNERABILITY)
                && !source.is(ModDamageTypes.BLEEDING)
                && !source.is(DamageTypeTags.IS_FALL)
                && !source.is(DamageTypeTags.IS_DROWNING)
                && !source.is(DamageTypeTags.IS_FIRE)) {
            Vec3 origin = resolveDamageOrigin(source);
            Vec3 delta = origin != null ? new Vec3(origin.x - this.getX(), 0.0D, origin.z - this.getZ()) : Vec3.ZERO;
            Vec3 toAttacker = delta.lengthSqr() > 1.0E-4D ? delta.normalize() : null;
            boolean rearCritApplied = false;

            // 1. Siege-mode turret rear radiator weakpoint (1.5x): direct hit on TURRET_REAR_VENT or rear ±60° arc
            if (this.getDeployState() == STATE_SIEGE) {
                float turretWorldYaw = this.yBodyRot + this.serverTurretRelYaw;
                Vec3 turretBack = Vec3.directionFromRotation(0.0F, turretWorldYaw).scale(-1.0D).normalize();
                boolean hitRearPart = hitPart != null && hitPart.getZone() == TankPartEntity.TankHitZone.TURRET_REAR_VENT;
                boolean hitRearArc = toAttacker != null && turretBack.dot(toAttacker) >= REAR_WEAKPOINT_COS_HALF;
                if (hitRearPart || hitRearArc) {
                    amount *= REAR_WEAKPOINT_MULTIPLIER;
                    rearCritApplied = true;
                    if (origin != null && delta.lengthSqr() <= 18.0D * 18.0D) {
                        if (this.rearAttackFirstTick < 0) {
                            this.rearAttackFirstTick = this.tickCount;
                        }
                        this.lastRearAttackTick = this.tickCount;
                    }
                    if (this.level() instanceof ServerLevel serverLevel) {
                        Vec3 vent = hitRearPart
                                ? hitPart.getBoundingBox().getCenter()
                                : this.position().add(turretBack.scale(2.05D)).add(0.0D, 3.10D, 0.0D);
                        serverLevel.sendParticles(ParticleTypes.CRIT, vent.x, vent.y, vent.z, 7, 0.25D, 0.22D, 0.25D, 0.16D);
                        serverLevel.sendParticles(ParticleTypes.FLAME, vent.x, vent.y, vent.z, 5, 0.18D, 0.18D, 0.18D, 0.06D);
                        serverLevel.playSound(null, vent.x, vent.y, vent.z,
                                SoundEvents.PLAYER_ATTACK_CRIT, SoundSource.HOSTILE, 0.90F, 0.82F);
                    }
                }
            }

            // 2. Hull frontal heavy composite glacis (0.70x vs non-AP / non-explosion / non-siege-melee)
            if (!rearCritApplied && !isFrontalArmorBypassed(source)) {
                Vec3 hullFwd = Vec3.directionFromRotation(0.0F, this.yBodyRot).normalize();
                boolean hitFrontPart = hitPart != null && hitPart.getZone() == TankPartEntity.TankHitZone.FRONT_GLACIS;
                boolean hitRearEngine = hitPart != null && hitPart.getZone() == TankPartEntity.TankHitZone.REAR_ENGINE;
                boolean hitFrontArc = !hitRearEngine && toAttacker != null && hullFwd.dot(toAttacker) >= FRONT_ARMOR_COS_HALF;
                if (hitFrontPart || hitFrontArc) {
                    amount *= FRONT_ARMOR_MULTIPLIER;
                    if (this.level() instanceof ServerLevel serverLevel) {
                        Vec3 glacis = hitFrontPart
                                ? hitPart.getBoundingBox().getCenter()
                                : this.position().add(hullFwd.scale(2.55D)).add(0.0D, 1.55D, 0.0D);
                        serverLevel.sendParticles(ParticleTypes.CRIT, glacis.x, glacis.y, glacis.z, 4, 0.30D, 0.20D, 0.30D, 0.14D);
                        serverLevel.sendParticles(ModParticles.VOXEL_DEBRIS.get(), glacis.x, glacis.y, glacis.z, 3, 0.20D, 0.16D, 0.20D, 0.12D);
                        serverLevel.playSound(null, glacis.x, glacis.y, glacis.z,
                                SoundEvents.ANVIL_PLACE, SoundSource.HOSTILE, 0.65F, 1.55F);
                    }
                }
            }
        }
        return super.hurt(source, amount);
    }

    private static boolean isFrontalArmorBypassed(DamageSource source) {
        return source.is(ModDamageTypes.ARMOR_PIERCING)
                || source.is(ModDamageTypes.HIGH_EXPLOSIVE_SHELL)
                || source.is(ModDamageTypes.GUIDED_MISSILE)
                || source.is(ModDamageTypes.MECH_CHAINSAW)
                || source.is(ModDamageTypes.MECH_PILE_BUNKER)
                || source.is(ModDamageTypes.SEISMIC_SLAM)
                || source.is(DamageTypeTags.IS_EXPLOSION)
                || source.is(DamageTypeTags.BYPASSES_ARMOR);
    }

    @Nullable
    private static Vec3 resolveDamageOrigin(DamageSource source) {
        if (source.getDirectEntity() != null) {
            return source.getDirectEntity().position();
        }
        if (source.getEntity() != null) {
            return source.getEntity().position();
        }
        return source.getSourcePosition();
    }

    @Override
    public void knockback(double strength, double x, double z) {
        if (this.isDisplacementAnchored()) {
            return;
        }
        super.knockback(strength, x, z);
    }

    @Override
    public void push(double x, double y, double z) {
        if (this.isDisplacementAnchored()) {
            return;
        }
        super.push(x, y, z);
    }

    @Override
    public void push(Entity entity) {
        if (this.isDisplacementAnchored()) {
            return;
        }
        super.push(entity);
    }

    @Override
    public boolean isPushable() {
        return !this.isDisplacementAnchored() && super.isPushable();
    }

    // -------------------------------------------------------------------------
    // Forward-Only Travel, Vanilla Overrides, Audio & Destruction
    // -------------------------------------------------------------------------
    @Override
    public void travel(Vec3 travelVector) {
        if (this.isImmobileMode()) {
            Vec3 vel = this.getDeltaMovement();
            super.travel(Vec3.ZERO);
            if (!this.level().isClientSide) {
                this.setDeltaMovement(0.0D, this.getDeltaMovement().y, 0.0D);
            } else {
                this.setDeltaMovement(0.0D, vel.y, 0.0D);
            }
            return;
        }

        boolean allowReverse = this.isPlayerDriving();
        double zInput = allowReverse ? travelVector.z : Math.max(0.0D, travelVector.z);
        Vec3 axialInput = new Vec3(0.0D, travelVector.y, zInput);
        if (!this.level().isClientSide) {
            this.setYRot(this.yBodyRot);
        }
        super.travel(axialInput);

        if (!this.level().isClientSide && this.onGround() && this.hurtTime <= 0 && !this.hasImpulse) {
            Vec3 vel = this.getDeltaMovement();
            if (Math.abs(axialInput.z) > 1.0E-4D) {
                Vec3 fwd = Vec3.directionFromRotation(0.0F, this.yBodyRot);
                double axialSpeed = vel.x * fwd.x + vel.z * fwd.z;
                if (!allowReverse) {
                    axialSpeed = Math.max(0.0D, axialSpeed);
                }
                this.setDeltaMovement(fwd.x * axialSpeed, vel.y, fwd.z * axialSpeed);
            } else if (this.pivotingInPlace) {
                this.setDeltaMovement(0.0D, vel.y, 0.0D);
            }
        }
    }

    @Override
    public AABB getBoundingBoxForCulling() {
        return super.getBoundingBoxForCulling().inflate(3.0D, 2.2D, 3.0D);
    }

    @Override
    public boolean canBeLeashed() {
        return false;
    }

    @Override
    public boolean onClimbable() {
        return false;
    }

    @Override
    protected SoundEvent getHurtSound(DamageSource damageSource) {
        return SoundEvents.IRON_GOLEM_HURT;
    }

    @Override
    @Nullable
    protected SoundEvent getDeathSound() {
        return null;
    }

    @Override
    protected void playStepSound(BlockPos pos, BlockState block) {
        if (this.isImmobileMode()) {
            return;
        }
        this.playSound(SoundEvents.IRON_GOLEM_STEP, 0.65F, 0.55F + this.random.nextFloat() * 0.08F);
        this.playSound(SoundEvents.CHAIN_STEP, 0.45F, 0.62F + this.random.nextFloat() * 0.08F);
    }

    private boolean isValidCombatTarget(LivingEntity candidate) {
        if (!candidate.isAlive() || candidate.isRemoved() || candidate == this || candidate.isSpectator()) {
            return false;
        }
        if (!this.canAttack(candidate)) {
            return false;
        }
        if (!this.getFaction().isHostileTo(IFactionUnit.resolveFaction(candidate))) {
            return false;
        }
        return this.distanceToSqr(candidate) <= SIEGE_MAX_RANGE * SIEGE_MAX_RANGE;
    }

    private boolean hasActiveSquadMoveOrder() {
        return this.squadOrderMode == SquadOrderMode.MOVE_TO && this.squadOrderPos != null;
    }

    private float computeYawTo(Entity target) {
        double dx = target.getX() - this.getX();
        double dz = target.getZ() - this.getZ();
        return (float) (Mth.atan2(-dx, dz) * Mth.RAD_TO_DEG);
    }

    @Override
    public void die(DamageSource damageSource) {
        if (!this.level().isClientSide && this.isVehicle()) {
            this.ejectPassengers();
        }
        super.die(damageSource);
        if (!this.destructionTriggered && this.level() instanceof ServerLevel serverLevel) {
            this.destructionTriggered = true;
            MachineDestructionHelper.triggerCollapse(
                    serverLevel,
                    this,
                    this.yBodyRot,
                    this.serverTurretRelYaw,
                    S2CMachineDestructionPayload.PROFILE_MAIN_BATTLE_TANK,
                    1.55F
            );
        }
    }

    @Override
    protected void tickDeath() {
        this.deathTime++;
        if (this.deathTime >= 2 && !this.level().isClientSide) {
            this.remove(Entity.RemovalReason.KILLED);
        }
    }

    @Override
    public boolean removeWhenFarAway(double distanceToClosestPlayer) {
        return false;
    }

    // -------------------------------------------------------------------------
    // NBT Persistence
    // -------------------------------------------------------------------------
    @Override
    public void addAdditionalSaveData(CompoundTag tag) {
        super.addAdditionalSaveData(tag);
        tag.putString("Faction", this.getFaction().getSerializedName());
        tag.putByte("DeployState", this.getDeployState());
        tag.putByte("StanceMode", this.getStanceMode());
        tag.putFloat("BodyYaw", this.yBodyRot);
        tag.putFloat("TurretRelYaw", this.serverTurretRelYaw);
        tag.putFloat("GunPitch", this.serverGunPitch);
        if (this.commanderUuid != null) {
            tag.putUUID(TAG_COMMANDER_UUID, this.commanderUuid);
        }
        if (this.squadOrderMode != SquadOrderMode.NONE) {
            tag.putString(TAG_SQUAD_ORDER_MODE, this.squadOrderMode.name());
        }
        if (this.squadOrderPos != null) {
            tag.put(TAG_SQUAD_ORDER_POS, NbtUtils.writeBlockPos(this.squadOrderPos));
        }
    }

    @Override
    public void readAdditionalSaveData(CompoundTag tag) {
        super.readAdditionalSaveData(tag);
        if (tag.contains("Faction")) {
            this.setFaction(factionByName(tag.getString("Faction")));
        }
        if (tag.contains("DeployState")) {
            byte saved = tag.getByte("DeployState");
            // Normalize transient transition states safely on reload
            if (saved == STATE_DEPLOYING) {
                saved = STATE_SIEGE;
            } else if (saved == STATE_UNDEPLOYING) {
                saved = STATE_TANK;
            }
            this.entityData.set(DATA_DEPLOY_STATE, saved);
            this.entityData.set(DATA_DEPLOY_PROGRESS, saved == STATE_SIEGE ? 1.0F : 0.0F);
            if (saved == STATE_SIEGE) {
                this.applySiegeArmorModifiers();
            } else {
                this.removeSiegeArmorModifiers();
            }
        }
        if (tag.contains("StanceMode")) {
            byte stance = tag.getByte("StanceMode");
            if (stance < STANCE_AUTO || stance > STANCE_MANUAL_TANK) {
                stance = STANCE_AUTO;
            }
            this.entityData.set(DATA_STANCE_MODE, stance);
        } else if (tag.contains("ManualSiege")) {
            // Backward compatibility with legacy saves
            this.entityData.set(DATA_STANCE_MODE, tag.getBoolean("ManualSiege") ? STANCE_MANUAL_SIEGE : STANCE_AUTO);
        }
        if (tag.contains("BodyYaw")) {
            float yaw = tag.getFloat("BodyYaw");
            this.yBodyRot = yaw;
            this.yBodyRotO = yaw;
            this.setYRot(yaw);
            this.yRotO = yaw;
            this.yHeadRot = yaw;
            this.yHeadRotO = yaw;
            this.lockedBodyYaw = yaw;
            this.lockedBodyYawValid = this.isImmobileMode();
            this.entityData.set(DATA_BODY_YAW, yaw);
        }
        if (tag.contains("TurretRelYaw")) {
            this.serverTurretRelYaw = tag.getFloat("TurretRelYaw");
            this.entityData.set(DATA_TURRET_REL_YAW, this.serverTurretRelYaw);
        }
        if (tag.contains("GunPitch")) {
            this.serverGunPitch = tag.getFloat("GunPitch");
            this.entityData.set(DATA_GUN_PITCH, this.serverGunPitch);
        }
        this.commanderUuid = tag.hasUUID(TAG_COMMANDER_UUID) ? tag.getUUID(TAG_COMMANDER_UUID) : null;
        this.squadOrderMode = SquadOrderMode.NONE;
        if (tag.contains(TAG_SQUAD_ORDER_MODE, Tag.TAG_STRING)) {
            try {
                this.squadOrderMode = SquadOrderMode.valueOf(tag.getString(TAG_SQUAD_ORDER_MODE));
            } catch (IllegalArgumentException ignored) {
                this.squadOrderMode = SquadOrderMode.NONE;
            }
        }
        this.squadOrderPos = NbtUtils.readBlockPos(tag, TAG_SQUAD_ORDER_POS).orElse(null);
        if (this.squadOrderMode == SquadOrderMode.MOVE_TO && this.squadOrderPos == null) {
            this.squadOrderMode = SquadOrderMode.NONE;
        }
        this.updateHitboxParts(true);
    }

    // -------------------------------------------------------------------------
    // GeckoLib Animation Controllers
    // -------------------------------------------------------------------------
    @Override
    public void registerControllers(AnimatableManager.ControllerRegistrar controllers) {
        controllers.add(new AnimationController<>(this, "mode_controller", 3, state -> {
            if (this.isInGuiPreview()) {
                return state.setAndContinue(this.getDeployState() == STATE_SIEGE ? ANIM_SIEGE_IDLE : ANIM_IDLE);
            }
            byte deployState = this.getDeployState();
            if (deployState == STATE_DEPLOYING) {
                return state.setAndContinue(ANIM_DEPLOY);
            }
            if (deployState == STATE_SIEGE) {
                return state.setAndContinue(ANIM_SIEGE_IDLE);
            }
            if (deployState == STATE_UNDEPLOYING) {
                return state.setAndContinue(ANIM_UNDEPLOY);
            }
            double clientDx = this.getX() - this.xo;
            double clientDz = this.getZ() - this.zo;
            boolean moving = this.isMovingVisually() || state.isMoving() || (clientDx * clientDx + clientDz * clientDz > 2.5E-4D);
            if (moving) {
                return state.setAndContinue(ANIM_MOVE);
            }
            return state.setAndContinue(ANIM_IDLE);
        }));

        controllers.add(new AnimationController<>(this, "fire_controller", 0, state -> PlayState.STOP)
                .triggerableAnim("fire_twin_left", ANIM_FIRE_TWIN_LEFT)
                .triggerableAnim("fire_twin_right", ANIM_FIRE_TWIN_RIGHT)
                .triggerableAnim("fire_siege", ANIM_FIRE_SIEGE));
    }

    @Override
    public AnimatableInstanceCache getAnimatableInstanceCache() {
        return this.animCache;
    }

    // -------------------------------------------------------------------------
    // Utility Helpers
    // -------------------------------------------------------------------------
    private static Faction factionById(int id) {
        for (Faction f : Faction.values()) {
            if (f.id() == id) {
                return f;
            }
        }
        return Faction.EMERALD;
    }

    private static Faction factionByName(String name) {
        for (Faction f : Faction.values()) {
            if (f.getSerializedName().equalsIgnoreCase(name)) {
                return f;
            }
        }
        return Faction.EMERALD;
    }

    private static float stepAngle(float current, float target, float maxStep) {
        float diff = Mth.wrapDegrees(target - current);
        return Mth.wrapDegrees(current + Mth.clamp(diff, -maxStep, maxStep));
    }

    private static float stepPitch(float current, float target, float maxStep) {
        float diff = target - current;
        return current + Mth.clamp(diff, -maxStep, maxStep);
    }

    // -------------------------------------------------------------------------
    // Forward-Only MoveControl & Tank Goals
    // -------------------------------------------------------------------------
    private static final class ForwardOnlyTankMoveControl extends MoveControl {
        private final MainBattleTankEntity tank;

        private ForwardOnlyTankMoveControl(MainBattleTankEntity tank) {
            super(tank);
            this.tank = tank;
        }

        @Override
        public void strafe(float forward, float strafe) {
            // Tracked tanks pivot in place and drive straight forward; crab-strafing is forbidden.
        }

        @Override
        public void tick() {
            this.mob.setXxa(0.0F);
            this.tank.pivotingInPlace = false;
            if (this.tank.isImmobileMode()) {
                this.operation = Operation.WAIT;
                this.tank.playerSmoothedThrottle = 0.0F;
                this.mob.setZza(0.0F);
                this.mob.setSpeed(0.0F);
                if (this.tank.getDriverPassenger() instanceof ServerPlayer pilot
                        && (Math.abs(this.tank.playerThrottleInput) > 0.1F || Math.abs(this.tank.playerSteerInput) > 0.1F)
                        && this.tank.tickCount - this.tank.lastImmobileHintTick >= IMMOBILE_HINT_COOLDOWN_TICKS) {
                    this.tank.lastImmobileHintTick = this.tank.tickCount;
                    pilot.displayClientMessage(
                            Component.translatable(
                                    "message.villagerwarfare.mbt.cannot_move_deployed",
                                    Component.keybind("key.villagerwarfare.vehicle_deploy")
                            ).withStyle(ChatFormatting.GOLD),
                            true
                    );
                }
                return;
            }

            if (this.tank.isPlayerDriving()) {
                this.operation = Operation.WAIT;
                float targetThrottle = this.tank.playerThrottleInput;
                float accelRate = Math.abs(targetThrottle) > Math.abs(this.tank.playerSmoothedThrottle)
                        ? PLAYER_THROTTLE_ACCEL : PLAYER_THROTTLE_DECEL;
                if (Math.abs(targetThrottle) < 0.05F) {
                    this.tank.playerSmoothedThrottle = Mth.approach(this.tank.playerSmoothedThrottle, 0.0F, PLAYER_THROTTLE_DECEL);
                } else {
                    this.tank.playerSmoothedThrottle = Mth.approach(this.tank.playerSmoothedThrottle, targetThrottle, accelRate);
                }

                float steer = this.tank.playerSteerInput;
                boolean hasThrottle = Math.abs(this.tank.playerSmoothedThrottle) > 0.08F;
                if (Math.abs(steer) > 0.05F) {
                    float turnRate = hasThrottle ? PLAYER_MOVING_TURN_SPEED_DEG : PLAYER_NEUTRAL_TURN_SPEED_DEG;
                    float nextYaw = Mth.wrapDegrees(this.tank.yBodyRot + steer * turnRate);
                    this.tank.yBodyRot = nextYaw;
                    this.tank.setYRot(nextYaw);
                    this.tank.yHeadRot = nextYaw;
                    if (!hasThrottle) {
                        this.tank.pivotingInPlace = true;
                    }
                }

                float baseSpeed = (float) this.mob.getAttributeValue(Attributes.MOVEMENT_SPEED);
                if (this.tank.playerSmoothedThrottle > 0.02F) {
                    this.mob.setSpeed(baseSpeed * PLAYER_FORWARD_SPEED_MULT * this.tank.playerSmoothedThrottle);
                    this.mob.setZza(1.0F);
                } else if (this.tank.playerSmoothedThrottle < -0.02F) {
                    this.mob.setSpeed(baseSpeed * PLAYER_REVERSE_SPEED_MULT * (-this.tank.playerSmoothedThrottle));
                    this.mob.setZza(-1.0F);
                } else {
                    this.mob.setSpeed(0.0F);
                    this.mob.setZza(0.0F);
                }
                return;
            }

            if (this.operation == Operation.MOVE_TO) {
                this.operation = Operation.WAIT;
                double dx = this.wantedX - this.mob.getX();
                double dz = this.wantedZ - this.mob.getZ();
                double dy = this.wantedY - this.mob.getY();
                double horizDistSqr = dx * dx + dz * dz;
                if (horizDistSqr < 2.5E-7D) {
                    this.mob.setZza(0.0F);
                    this.mob.setSpeed(0.0F);
                    return;
                }

                float desiredYaw = (float) (Mth.atan2(dz, dx) * Mth.RAD_TO_DEG) - 90.0F;
                float nextYaw = Mth.approachDegrees(this.tank.yBodyRot, desiredYaw, CHASSIS_MOVE_TURN_SPEED_DEG);
                this.tank.yBodyRot = nextYaw;
                this.tank.setYRot(nextYaw);
                this.tank.yHeadRot = nextYaw;

                float absErr = Math.abs(Mth.wrapDegrees(desiredYaw - nextYaw));
                if (absErr > FORWARD_MOVE_ALIGN_TOLERANCE_DEG) {
                    this.tank.pivotingInPlace = true;
                    this.mob.setSpeed(0.0F);
                    this.mob.setZza(0.0F);
                    return;
                }

                float alignScale = Mth.lerp(absErr / FORWARD_MOVE_ALIGN_TOLERANCE_DEG, 1.0F, 0.72F);
                this.mob.setSpeed((float) (this.speedModifier
                        * this.mob.getAttributeValue(Attributes.MOVEMENT_SPEED)
                        * alignScale));
                if (dy > (double) this.mob.maxUpStep()
                        && horizDistSqr < (double) Math.max(1.0F, this.mob.getBbWidth())) {
                    this.mob.getJumpControl().jump();
                    this.operation = Operation.JUMPING;
                }
            } else if (this.operation == Operation.JUMPING) {
                this.mob.setSpeed((float) (this.speedModifier * this.mob.getAttributeValue(Attributes.MOVEMENT_SPEED)));
                if (this.mob.onGround()) {
                    this.operation = Operation.WAIT;
                }
            } else {
                this.operation = Operation.WAIT;
                this.mob.setZza(0.0F);
                this.mob.setSpeed(0.0F);
            }
        }
    }

    private static final class TankFloatGoal extends FloatGoal {
        private final MainBattleTankEntity tank;

        private TankFloatGoal(MainBattleTankEntity tank) {
            super(tank);
            this.tank = tank;
        }

        @Override
        public boolean canUse() {
            return !this.tank.isImmobileMode() && super.canUse();
        }

        @Override
        public boolean canContinueToUse() {
            return !this.tank.isImmobileMode() && super.canContinueToUse();
        }
    }

    private static final class TankSquadOrderGoal extends Goal {
        private static final double MOVE_ARRIVE_DIST_SQR = 5.5D * 5.5D;
        private static final double FOLLOW_START_DIST_SQR = 12.0D * 12.0D;
        private static final double FOLLOW_STOP_DIST_SQR = 8.5D * 8.5D;
        private static final double FOLLOW_MAX_DIST_SQR = 64.0D * 64.0D;

        private final MainBattleTankEntity tank;
        private int nextRepathTick = 0;
        @Nullable
        private BlockPos lastOrderPos = null;

        private TankSquadOrderGoal(MainBattleTankEntity tank) {
            this.tank = tank;
            this.setFlags(EnumSet.of(Flag.MOVE));
        }

        @Override
        public boolean canUse() {
            if (this.tank.isImmobileMode() || !this.tank.shouldUseAiNavigation()) {
                return false;
            }
            SquadOrderMode mode = this.tank.getSquadOrderMode();
            if (mode == SquadOrderMode.MOVE_TO) {
                return this.tank.getSquadOrderPos() != null;
            }
            if (mode == SquadOrderMode.FOLLOW) {
                Player commander = this.resolveCommander();
                if (commander == null) {
                    return false;
                }
                double d2 = this.tank.distanceToSqr(commander);
                return d2 > FOLLOW_START_DIST_SQR && d2 <= FOLLOW_MAX_DIST_SQR;
            }
            return false;
        }

        @Override
        public boolean canContinueToUse() {
            if (this.tank.isImmobileMode() || !this.tank.shouldUseAiNavigation()) {
                return false;
            }
            SquadOrderMode mode = this.tank.getSquadOrderMode();
            if (mode == SquadOrderMode.MOVE_TO) {
                return this.tank.getSquadOrderPos() != null;
            }
            if (mode == SquadOrderMode.FOLLOW) {
                Player commander = this.resolveCommander();
                if (commander == null) {
                    return false;
                }
                double d2 = this.tank.distanceToSqr(commander);
                return d2 > FOLLOW_STOP_DIST_SQR && d2 <= FOLLOW_MAX_DIST_SQR;
            }
            return false;
        }

        @Override
        public void start() {
            this.nextRepathTick = 0;
            this.lastOrderPos = this.tank.getSquadOrderPos();
        }

        @Override
        public void stop() {
            this.tank.getNavigation().stop();
            this.lastOrderPos = null;
        }

        @Override
        public void tick() {
            BlockPos currentOrderPos = this.tank.getSquadOrderPos();
            boolean orderChanged = !java.util.Objects.equals(currentOrderPos, this.lastOrderPos);
            this.lastOrderPos = currentOrderPos;
            if (!orderChanged && this.tank.tickCount < this.nextRepathTick) {
                return;
            }
            this.nextRepathTick = this.tank.tickCount + 10;

            SquadOrderMode mode = this.tank.getSquadOrderMode();
            if (mode == SquadOrderMode.MOVE_TO) {
                BlockPos pos = this.tank.getSquadOrderPos();
                if (pos == null) {
                    return;
                }
                double tx = pos.getX() + 0.5D;
                double ty = pos.getY();
                double tz = pos.getZ() + 0.5D;
                if (this.tank.distanceToSqr(tx, ty, tz) <= MOVE_ARRIVE_DIST_SQR) {
                    this.tank.clearSquadOrder();
                    this.tank.getNavigation().stop();
                    return;
                }
                this.tank.getNavigation().moveTo(tx, ty, tz, 1.05D);
            } else if (mode == SquadOrderMode.FOLLOW) {
                Player commander = this.resolveCommander();
                if (commander == null) {
                    this.tank.getNavigation().stop();
                    return;
                }
                if (this.tank.distanceToSqr(commander) <= FOLLOW_STOP_DIST_SQR) {
                    this.tank.getNavigation().stop();
                    return;
                }
                this.tank.getNavigation().moveTo(commander, 1.05D);
            }
        }

        @Nullable
        private Player resolveCommander() {
            UUID uuid = this.tank.getCommanderUuid();
            if (uuid == null || !(this.tank.level() instanceof ServerLevel serverLevel)) {
                return null;
            }
            Player player = serverLevel.getPlayerByUUID(uuid);
            if (player == null || !player.isAlive() || player.isSpectator()) {
                return null;
            }
            return player;
        }
    }

    private static final class TankCombatGoal extends Goal {
        private final MainBattleTankEntity tank;

        private TankCombatGoal(MainBattleTankEntity tank) {
            this.tank = tank;
            this.setFlags(EnumSet.of(Flag.MOVE));
        }

        @Override
        public boolean canUse() {
            return !this.tank.isImmobileMode()
                    && this.tank.shouldUseAiNavigation()
                    && !this.tank.hasActiveSquadMoveOrder()
                    && this.tank.getTarget() != null;
        }

        @Override
        public boolean canContinueToUse() {
            return !this.tank.isImmobileMode()
                    && this.tank.shouldUseAiNavigation()
                    && !this.tank.hasActiveSquadMoveOrder()
                    && this.tank.getTarget() != null
                    && this.tank.getTarget().isAlive();
        }

        @Override
        public void stop() {
            this.tank.getNavigation().stop();
        }

        @Override
        public void tick() {
            LivingEntity target = this.tank.getTarget();
            if (target == null || this.tank.isImmobileMode()) {
                this.tank.getNavigation().stop();
                return;
            }
            double dist = this.tank.distanceTo(target);
            if (dist > TANK_IDEAL_RANGE || !this.tank.hasLineOfSight(target)) {
                this.tank.getNavigation().moveTo(target, 1.0D);
            } else {
                this.tank.getNavigation().stop();
            }
        }
    }

    private static final class TankStrollGoal extends WaterAvoidingRandomStrollGoal {
        private final MainBattleTankEntity tank;

        private TankStrollGoal(MainBattleTankEntity tank, double speedModifier) {
            super(tank, speedModifier);
            this.tank = tank;
        }

        @Override
        public boolean canUse() {
            return !this.tank.isImmobileMode()
                    && this.tank.shouldUseAiNavigation()
                    && this.tank.getTarget() == null
                    && this.tank.getSquadOrderMode() == SquadOrderMode.NONE
                    && super.canUse();
        }

        @Override
        public boolean canContinueToUse() {
            return !this.tank.isImmobileMode()
                    && this.tank.shouldUseAiNavigation()
                    && this.tank.getTarget() == null
                    && this.tank.getSquadOrderMode() == SquadOrderMode.NONE
                    && super.canContinueToUse();
        }
    }
}
