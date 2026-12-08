package com.villagerwarfare.entity.mech;

import com.villagerwarfare.ai.FactionNearestTargetGoal;
import com.villagerwarfare.combat.AoETargetingHelper;
import com.villagerwarfare.combat.ArmorShredHelper;
import com.villagerwarfare.combat.BallisticsMath;
import com.villagerwarfare.combat.BleedingMobEffect;
import com.villagerwarfare.combat.CombatFacingGuard;
import com.villagerwarfare.combat.ControlTenacityHelper;
import com.villagerwarfare.combat.MachineDestructionHelper;
import com.villagerwarfare.combat.MechMeleePolicy;
import com.villagerwarfare.combat.RaycastHelper;
import com.villagerwarfare.combat.ShieldFieldHelper;
import com.villagerwarfare.combat.UnitTag;
import com.villagerwarfare.combat.UnitTagHelper;
import com.villagerwarfare.config.ModServerConfig;
import com.villagerwarfare.entity.common.Faction;
import com.villagerwarfare.entity.common.IFactionUnit;
import com.villagerwarfare.entity.projectile.BaseShellEntity;
import com.villagerwarfare.entity.projectile.GuidedMissileEntity;
import com.villagerwarfare.entity.projectile.ShellStats;
import com.villagerwarfare.item.mech.MechSlotType;
import com.villagerwarfare.item.mech.MechWeaponItem;
import com.villagerwarfare.item.mech.MechWeaponKind;
import com.villagerwarfare.menu.MechModMenu;
import com.villagerwarfare.network.S2CMachineDestructionPayload;
import com.villagerwarfare.registry.ModDamageTypes;
import com.villagerwarfare.registry.ModParticles;
import com.villagerwarfare.registry.ModSounds;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.Container;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.PathfinderMob;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.goal.FloatGoal;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.entity.ai.goal.LookAtPlayerGoal;
import net.minecraft.world.entity.ai.goal.RandomLookAroundGoal;
import net.minecraft.world.entity.ai.goal.WaterAvoidingRandomStrollGoal;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;
import org.jetbrains.annotations.Nullable;
import software.bernie.geckolib.animatable.GeoEntity;
import software.bernie.geckolib.animatable.instance.AnimatableInstanceCache;
import software.bernie.geckolib.animation.AnimatableManager;
import software.bernie.geckolib.animation.AnimationController;
import software.bernie.geckolib.animation.PlayState;
import software.bernie.geckolib.animation.RawAnimation;
import software.bernie.geckolib.util.GeckoLibUtil;

/**
 * Heavy Iron Golem Mech ([重] 重装铁傀儡):
 * Modular 3-hardpoint combat platform (Right Arm, Left Arm, Left Shoulder).
 * Spawns as a bare melee chassis; weapons are installed/swapped in-world via E-key modification UI.
 * Supports independent dual-arm multi-target fire control, specialization shoulder ordnance,
 * conditional 120° frontal melee slam (disabled when both arms mount ranged weapons), and
 * probabilistic weapon salvage drops upon mechanical destruction.
 */
public class HeavyMechEntity extends PathfinderMob implements GeoEntity, IFactionUnit {
    public static final int SLOT_RIGHT_ARM = 0;
    public static final int SLOT_LEFT_ARM = 1;
    public static final int SLOT_LEFT_SHOULDER = 2;
    public static final int WEAPON_SLOT_COUNT = 3;

    public static final byte MISSILE_PHASE_COOLDOWN = 0;
    public static final byte MISSILE_PHASE_OPENING = 1;
    public static final byte MISSILE_PHASE_ELEVATING = 2;
    public static final byte MISSILE_PHASE_FIRING = 3;
    public static final byte MISSILE_PHASE_STOWING = 4;

    public static final byte CHAIN_STATE_IDLE = 0;
    public static final byte CHAIN_STATE_WINDUP = 1;
    public static final byte CHAIN_STATE_CLEAVING = 2;
    public static final byte CHAIN_STATE_SAWING = 3;
    public static final byte CHAIN_STATE_FOLLOWTHROUGH = 4;

    private static final float MAX_POD_ELEV_RAD = 38.0F * Mth.DEG_TO_RAD;
    private static final double MOD_INTERACT_MAX_DIST = 7.5D;

    private static final EntityDataAccessor<Integer> DATA_FACTION =
            SynchedEntityData.defineId(HeavyMechEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Boolean> DATA_UNDER_MODIFICATION =
            SynchedEntityData.defineId(HeavyMechEntity.class, EntityDataSerializers.BOOLEAN);
    private static final EntityDataAccessor<Float> DATA_BODY_YAW =
            SynchedEntityData.defineId(HeavyMechEntity.class, EntityDataSerializers.FLOAT);

    private static final EntityDataAccessor<Byte> DATA_RIGHT_ARM_WEAPON =
            SynchedEntityData.defineId(HeavyMechEntity.class, EntityDataSerializers.BYTE);
    private static final EntityDataAccessor<Byte> DATA_LEFT_ARM_WEAPON =
            SynchedEntityData.defineId(HeavyMechEntity.class, EntityDataSerializers.BYTE);
    private static final EntityDataAccessor<Byte> DATA_SHOULDER_WEAPON =
            SynchedEntityData.defineId(HeavyMechEntity.class, EntityDataSerializers.BYTE);

    private static final EntityDataAccessor<Boolean> DATA_RIGHT_ACTIVE =
            SynchedEntityData.defineId(HeavyMechEntity.class, EntityDataSerializers.BOOLEAN);
    private static final EntityDataAccessor<Boolean> DATA_RIGHT_FIRING =
            SynchedEntityData.defineId(HeavyMechEntity.class, EntityDataSerializers.BOOLEAN);
    private static final EntityDataAccessor<Float> DATA_RIGHT_REL_YAW =
            SynchedEntityData.defineId(HeavyMechEntity.class, EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Float> DATA_RIGHT_PITCH =
            SynchedEntityData.defineId(HeavyMechEntity.class, EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Float> DATA_RIGHT_HEAT =
            SynchedEntityData.defineId(HeavyMechEntity.class, EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Boolean> DATA_RIGHT_OVERHEATED =
            SynchedEntityData.defineId(HeavyMechEntity.class, EntityDataSerializers.BOOLEAN);
    private static final EntityDataAccessor<Integer> DATA_RIGHT_FIRE_SEQ =
            SynchedEntityData.defineId(HeavyMechEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Byte> DATA_RIGHT_CHAIN_STATE =
            SynchedEntityData.defineId(HeavyMechEntity.class, EntityDataSerializers.BYTE);
    private static final EntityDataAccessor<Float> DATA_RIGHT_CHAIN_RAMP =
            SynchedEntityData.defineId(HeavyMechEntity.class, EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Integer> DATA_RIGHT_SAW_TARGET_ID =
            SynchedEntityData.defineId(HeavyMechEntity.class, EntityDataSerializers.INT);

    private static final EntityDataAccessor<Boolean> DATA_LEFT_ACTIVE =
            SynchedEntityData.defineId(HeavyMechEntity.class, EntityDataSerializers.BOOLEAN);
    private static final EntityDataAccessor<Boolean> DATA_LEFT_FIRING =
            SynchedEntityData.defineId(HeavyMechEntity.class, EntityDataSerializers.BOOLEAN);
    private static final EntityDataAccessor<Float> DATA_LEFT_REL_YAW =
            SynchedEntityData.defineId(HeavyMechEntity.class, EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Float> DATA_LEFT_PITCH =
            SynchedEntityData.defineId(HeavyMechEntity.class, EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Float> DATA_LEFT_HEAT =
            SynchedEntityData.defineId(HeavyMechEntity.class, EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Boolean> DATA_LEFT_OVERHEATED =
            SynchedEntityData.defineId(HeavyMechEntity.class, EntityDataSerializers.BOOLEAN);
    private static final EntityDataAccessor<Integer> DATA_LEFT_FIRE_SEQ =
            SynchedEntityData.defineId(HeavyMechEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Byte> DATA_LEFT_CHAIN_STATE =
            SynchedEntityData.defineId(HeavyMechEntity.class, EntityDataSerializers.BYTE);
    private static final EntityDataAccessor<Float> DATA_LEFT_CHAIN_RAMP =
            SynchedEntityData.defineId(HeavyMechEntity.class, EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Integer> DATA_LEFT_SAW_TARGET_ID =
            SynchedEntityData.defineId(HeavyMechEntity.class, EntityDataSerializers.INT);

    private static final EntityDataAccessor<Byte> DATA_MISSILE_PHASE =
            SynchedEntityData.defineId(HeavyMechEntity.class, EntityDataSerializers.BYTE);
    private static final EntityDataAccessor<Float> DATA_SHOULDER_REL_YAW =
            SynchedEntityData.defineId(HeavyMechEntity.class, EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Float> DATA_SHOULDER_PITCH =
            SynchedEntityData.defineId(HeavyMechEntity.class, EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Integer> DATA_SHOULDER_FIRE_SEQ =
            SynchedEntityData.defineId(HeavyMechEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Boolean> DATA_SHOULDER_CHARGING =
            SynchedEntityData.defineId(HeavyMechEntity.class, EntityDataSerializers.BOOLEAN);
    private static final EntityDataAccessor<Boolean> DATA_SHIELD_ACTIVE =
            SynchedEntityData.defineId(HeavyMechEntity.class, EntityDataSerializers.BOOLEAN);
    private static final EntityDataAccessor<Integer> DATA_SHIELD_BATTERY =
            SynchedEntityData.defineId(HeavyMechEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> DATA_SHIELD_MAX_BATTERY =
            SynchedEntityData.defineId(HeavyMechEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> DATA_SHIELD_HIT_SEQ =
            SynchedEntityData.defineId(HeavyMechEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Boolean> DATA_COMBAT_TARGET_LOCKED =
            SynchedEntityData.defineId(HeavyMechEntity.class, EntityDataSerializers.BOOLEAN);

    private static final RawAnimation IDLE_ANIM = RawAnimation.begin().thenLoop("animation.heavy_mech.idle");
    private static final RawAnimation FIRE_GATLING_ANIM = RawAnimation.begin().thenLoop("animation.heavy_mech.fire_gatling");
    private static final RawAnimation MISSILE_SALVO_ANIM = RawAnimation.begin().thenPlay("animation.heavy_mech.missile_salvo");
    private static final RawAnimation MELEE_SLAM_LEFT_ANIM = RawAnimation.begin().thenPlay("animation.heavy_mech.melee_slam_left");
    private static final RawAnimation MELEE_SLAM_RIGHT_ANIM = RawAnimation.begin().thenPlay("animation.heavy_mech.melee_slam_right");

    // 5/6 rounds/tick = 16.667 rounds/sec = exact 1000 RPM
    private static final int GATLING_ACCUM_NUM = 5;
    private static final int GATLING_ACCUM_DENOM = 6;
    private static final int GATLING_SPINUP_TICKS = 9;
    private static final float GATLING_HEAT_PER_ROUND = 1.35F;
    private static final float GATLING_COOL_NORMAL_PER_TICK = 1.10F;
    private static final float GATLING_COOL_OVERHEAT_PER_TICK = 1.25F;

    private static final int SHOTGUN_COOLDOWN_TICKS = 24;
    private static final int SHOTGUN_PELLET_COUNT = 9;
    private static final int BURST_SHOT_COUNT = 3;
    private static final int BURST_SHOT_INTERVAL_TICKS = 2;
    private static final int BURST_CYCLE_COOLDOWN_TICKS = 16;

    private static final int MISSILE_OPEN_TICKS = 14;
    private static final int MISSILE_ELEVATE_TICKS = 12;
    private static final int MISSILE_STOW_TICKS = 16;
    private static final int MISSILE_SALVO_SIZE = 6;
    private static final int MISSILE_INTERVAL_TICKS = 4;
    private static final int MISSILE_COOLDOWN_TICKS = 140;
    private static final double MISSILE_MIN_LIGHT_RANGE = 12.0D;
    private static final double MISSILE_MIN_HEAVY_RANGE = 9.0D;
    private static final double MISSILE_MAX_RANGE = 54.0D;
    private static final double MISSILE_SECTOR_COS_HALF = Math.cos(Math.toRadians(85.0D));
    private static final double MISSILE_CLEARANCE_DIST = 4.2D;
    private static final double MISSILE_APEX_DIST = 4.6D;

    private static final int HOWITZER_COOLDOWN_TICKS = 75;
    private static final double HOWITZER_MIN_RANGE = 10.0D;
    private static final double HOWITZER_MAX_RANGE = 56.0D;
    private static final float HOWITZER_MAX_REL_YAW_DEG = 55.0F;
    private static final float HOWITZER_MIN_PITCH_DEG = -52.0F;
    private static final float HOWITZER_MAX_PITCH_DEG = 18.0F;

    private static final int AM_COOLDOWN_TICKS = 64;
    private static final int AM_CHARGE_TICKS = 10;
    private static final double AM_MIN_RANGE = 6.0D;
    private static final double AM_MAX_RANGE = 60.0D;
    private static final float AM_MAX_REL_YAW_DEG = 55.0F;
    private static final float AM_MIN_PITCH_DEG = -40.0F;
    private static final float AM_MAX_PITCH_DEG = 35.0F;

    private static final int MELEE_COOLDOWN_TICKS = 30;
    private static final int MELEE_TARGET_REFRESH_TICKS = 10;
    private static final double MELEE_AOE_RANGE = 4.4D;
    private static final double MELEE_CONE_COS_HALF = 0.5D; // cos(60°) -> full 120° frontal fan
    private static final double CHAINFIST_RANGE = MELEE_AOE_RANGE;
    private static final double CHAINFIST_CLEAVE_CONE_COS_HALF = Math.cos(Math.toRadians(75.0D)); // full 150° wide horizontal fan
    private static final float CHAINFIST_SWEEP_DAMAGE = 12.0F;
    private static final int CHAINFIST_SWEEP_COOLDOWN_TICKS = 16;
    private static final int CHAINFIST_WINDUP_TICKS = 7;
    private static final int CHAINFIST_CLEAVE_TOTAL_TICKS = 11;
    private static final int CHAINFIST_CLEAVE_IMPACT_REMAINING = 8;
    private static final int CHAINFIST_FOLLOWTHROUGH_TICKS = 9;
    private static final float CHAINFIST_SAW_BASE_DAMAGE = 5.5F;
    private static final int CHAINFIST_INTERVAL_TICKS = 4;
    private static final float CHAINFIST_SAW_RAMP_PER_HIT = 0.10F;
    private static final float CHAINFIST_SAW_MAX_RAMP = 3.0F;
    private static final float CHAINFIST_HEAVY_BITE_MIN_MAX_HP = 80.0F;
    private static final float SEISMIC_HAMMER_DAMAGE = 32.0F;
    private static final int SEISMIC_HAMMER_COOLDOWN_TICKS = 48;
    private static final double SEISMIC_HAMMER_RANGE = 4.2D;
    private static final double SEISMIC_SHOCKWAVE_RADIUS = 4.0D;
    private static final float PILE_BUNKER_DAMAGE = 46.0F;
    private static final int PILE_BUNKER_COOLDOWN_TICKS = 76;
    private static final double PILE_BUNKER_RANGE = 3.8D;
    private static final int HEAVY_MELEE_STAGGER_TICKS = 12;
    private static final double HYBRID_MELEE_COMMIT_RANGE = 14.0D;
    private static final int SHIELD_HOLD_TICKS = 100;

    private final AnimatableInstanceCache animCache = GeckoLibUtil.createInstanceCache(this);
    private final SimpleContainer weaponInventory = new SimpleContainer(WEAPON_SLOT_COUNT);

    private final ArmRuntime rightArm = new ArmRuntime(
            1,
            -25.0F,
            48.0F,
            DATA_RIGHT_ARM_WEAPON,
            DATA_RIGHT_ACTIVE,
            DATA_RIGHT_FIRING,
            DATA_RIGHT_REL_YAW,
            DATA_RIGHT_PITCH,
            DATA_RIGHT_HEAT,
            DATA_RIGHT_OVERHEATED,
            DATA_RIGHT_FIRE_SEQ,
            DATA_RIGHT_CHAIN_STATE,
            DATA_RIGHT_CHAIN_RAMP,
            DATA_RIGHT_SAW_TARGET_ID
    );

    private final ArmRuntime leftArm = new ArmRuntime(
            -1,
            -48.0F,
            25.0F,
            DATA_LEFT_ARM_WEAPON,
            DATA_LEFT_ACTIVE,
            DATA_LEFT_FIRING,
            DATA_LEFT_REL_YAW,
            DATA_LEFT_PITCH,
            DATA_LEFT_HEAT,
            DATA_LEFT_OVERHEATED,
            DATA_LEFT_FIRE_SEQ,
            DATA_LEFT_CHAIN_STATE,
            DATA_LEFT_CHAIN_RAMP,
            DATA_LEFT_SAW_TARGET_ID
    );

    private boolean destructionTriggered = false;
    private boolean syncingInventory = false;
    @Nullable
    private UUID activeModifierId = null;
    private boolean combatBodyLockActive = false;
    private float lockedCombatBodyYaw = 0.0F;

    private int serverMeleeAnimTicks = 0;
    private int missileCooldown = 40;
    private int pendingMissileCooldown = MISSILE_COOLDOWN_TICKS;
    private int missileStowTimer = 0;
    private boolean closedDoorSoundPlayed = false;

    private float prevSyncedBodyYaw = 0.0F;
    private float syncedBodyYaw = 0.0F;
    private boolean bodyYawInitialized = false;
    private boolean inGuiPreview = false;

    private float prevLidOpenProgress = 0.0F;
    private float lidOpenProgress = 0.0F;
    private float prevPodElevationRad = 0.0F;
    private float podElevationRad = 0.0F;
    private float prevShoulderRelYaw = 0.0F;
    private float clientShoulderRelYaw = 0.0F;
    private float prevShoulderPitch = 0.0F;
    private float clientShoulderPitch = 0.0F;
    private float prevShoulderRecoil = 0.0F;
    private float shoulderRecoil = 0.0F;
    private int lastShoulderFireSeq = 0;

    private float prevStridePhase = 0.0F;
    private float stridePhase = 0.0F;
    private float prevStrideAmplitude = 0.0F;
    private float strideAmplitude = 0.0F;
    private int clientLeftMeleeTicks = 0;
    private int clientRightMeleeTicks = 0;
    private int shieldActiveHoldTicks = 0;
    private float shieldDrainRemainder = 0.0F;
    private float prevShieldFieldAlpha = 0.0F;
    private float shieldFieldAlpha = 0.0F;
    private float prevShieldHitFlash = 0.0F;
    private float shieldHitFlash = 0.0F;
    private int lastShieldHitSeq = 0;
    private float prevShieldCoreSpin = 0.0F;
    private float shieldCoreSpin = 0.0F;

    public HeavyMechEntity(EntityType<? extends HeavyMechEntity> entityType, Level level) {
        super(entityType, level);
        this.xpReward = 24;
        this.weaponInventory.addListener(this::onWeaponInventoryChanged);
    }

    public static AttributeSupplier.Builder createAttributes() {
        return PathfinderMob.createMobAttributes()
                .add(Attributes.MAX_HEALTH, 240.0D)
                .add(Attributes.ARMOR, 18.0D)
                .add(Attributes.ARMOR_TOUGHNESS, 6.0D)
                .add(Attributes.KNOCKBACK_RESISTANCE, 0.92D)
                .add(Attributes.MOVEMENT_SPEED, 0.22D)
                .add(Attributes.FOLLOW_RANGE, 60.0D)
                .add(Attributes.STEP_HEIGHT, 1.1F);
    }

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder builder) {
        super.defineSynchedData(builder);
        builder.define(DATA_FACTION, Faction.EMERALD.id());
        builder.define(DATA_UNDER_MODIFICATION, false);
        builder.define(DATA_BODY_YAW, 0.0F);

        builder.define(DATA_RIGHT_ARM_WEAPON, MechWeaponKind.NONE.id());
        builder.define(DATA_LEFT_ARM_WEAPON, MechWeaponKind.NONE.id());
        builder.define(DATA_SHOULDER_WEAPON, MechWeaponKind.NONE.id());

        builder.define(DATA_RIGHT_ACTIVE, false);
        builder.define(DATA_RIGHT_FIRING, false);
        builder.define(DATA_RIGHT_REL_YAW, 0.0F);
        builder.define(DATA_RIGHT_PITCH, 0.0F);
        builder.define(DATA_RIGHT_HEAT, 0.0F);
        builder.define(DATA_RIGHT_OVERHEATED, false);
        builder.define(DATA_RIGHT_FIRE_SEQ, 0);
        builder.define(DATA_RIGHT_CHAIN_STATE, CHAIN_STATE_IDLE);
        builder.define(DATA_RIGHT_CHAIN_RAMP, 1.0F);
        builder.define(DATA_RIGHT_SAW_TARGET_ID, -1);

        builder.define(DATA_LEFT_ACTIVE, false);
        builder.define(DATA_LEFT_FIRING, false);
        builder.define(DATA_LEFT_REL_YAW, 0.0F);
        builder.define(DATA_LEFT_PITCH, 0.0F);
        builder.define(DATA_LEFT_HEAT, 0.0F);
        builder.define(DATA_LEFT_OVERHEATED, false);
        builder.define(DATA_LEFT_FIRE_SEQ, 0);
        builder.define(DATA_LEFT_CHAIN_STATE, CHAIN_STATE_IDLE);
        builder.define(DATA_LEFT_CHAIN_RAMP, 1.0F);
        builder.define(DATA_LEFT_SAW_TARGET_ID, -1);

        builder.define(DATA_MISSILE_PHASE, MISSILE_PHASE_COOLDOWN);
        builder.define(DATA_SHOULDER_REL_YAW, 0.0F);
        builder.define(DATA_SHOULDER_PITCH, 0.0F);
        builder.define(DATA_SHOULDER_FIRE_SEQ, 0);
        builder.define(DATA_SHOULDER_CHARGING, false);
        builder.define(DATA_SHIELD_ACTIVE, false);
        builder.define(DATA_SHIELD_BATTERY, 0);
        builder.define(DATA_SHIELD_MAX_BATTERY, MechWeaponItem.SHIELD_MAX_BATTERY);
        builder.define(DATA_SHIELD_HIT_SEQ, 0);
        builder.define(DATA_COMBAT_TARGET_LOCKED, false);
    }

    @Override
    protected void registerGoals() {
        this.goalSelector.addGoal(0, new FloatGoal(this));
        this.goalSelector.addGoal(2, new HeavyMechCombatGoal(this));
        this.goalSelector.addGoal(5, new WaterAvoidingRandomStrollGoal(this, 0.78D) {
            @Override
            public boolean canUse() {
                return !HeavyMechEntity.this.isUnderModification() && super.canUse();
            }

            @Override
            public boolean canContinueToUse() {
                return !HeavyMechEntity.this.isUnderModification() && super.canContinueToUse();
            }
        });
        this.goalSelector.addGoal(6, new LookAtPlayerGoal(this, Player.class, 10.0F));
        this.goalSelector.addGoal(7, new RandomLookAroundGoal(this) {
            @Override
            public boolean canUse() {
                return !HeavyMechEntity.this.isUnderModification() && super.canUse();
            }
        });

        this.targetSelector.addGoal(1, new FactionNearestTargetGoal(
                this,
                60.0D,
                FactionNearestTargetGoal.TargetPreference.BALANCED,
                MELEE_TARGET_REFRESH_TICKS,
                this::shouldRefreshMeleeTarget,
                this::shouldSwitchMeleeTarget
        ));
    }

    public SimpleContainer getWeaponInventory() {
        return this.weaponInventory;
    }

    public MechWeaponKind getRightArmWeapon() {
        return MechWeaponKind.byId(this.entityData.get(DATA_RIGHT_ARM_WEAPON));
    }

    public MechWeaponKind getLeftArmWeapon() {
        return MechWeaponKind.byId(this.entityData.get(DATA_LEFT_ARM_WEAPON));
    }

    public MechWeaponKind getShoulderWeapon() {
        return MechWeaponKind.byId(this.entityData.get(DATA_SHOULDER_WEAPON));
    }

    public boolean canUseMeleeSlam() {
        return !(this.getRightArmWeapon().isRangedArmWeapon() && this.getLeftArmWeapon().isRangedArmWeapon());
    }

    public boolean hasAnyRangedWeapon() {
        return this.getRightArmWeapon().isRangedArmWeapon()
                || this.getLeftArmWeapon().isRangedArmWeapon()
                || this.getShoulderWeapon().isOffensiveShoulderWeapon();
    }

    public boolean isChainfistSawingHeavyTarget() {
        return this.isArmSawingHeavyTarget(this.rightArm, this.getRightArmWeapon())
                || this.isArmSawingHeavyTarget(this.leftArm, this.getLeftArmWeapon());
    }

    private boolean isArmSawingHeavyTarget(ArmRuntime arm, MechWeaponKind kind) {
        if (kind != MechWeaponKind.ARM_CHAINFIST || arm.sawTargetId == -1) {
            return false;
        }
        Entity found = this.level().getEntity(arm.sawTargetId);
        return found instanceof LivingEntity locked
                && locked.isAlive()
                && !locked.isSpectator()
                && isHeavyChainfistBiteTarget(locked);
    }

    private boolean shouldRefreshMeleeTarget() {
        if (this.isUnderModification()
                || this.isMissileLaunchingPhase()
                || !this.canUseMeleeSlam()
                || this.isChainfistSawingHeavyTarget()) {
            return false;
        }
        return true;
    }

    private boolean shouldSwitchMeleeTarget(LivingEntity currentTarget, LivingEntity candidateTarget) {
        boolean rightRanged = this.getRightArmWeapon().isRangedArmWeapon();
        boolean leftRanged = this.getLeftArmWeapon().isRangedArmWeapon();
        if (!rightRanged && !leftRanged) {
            return true;
        }
        double commitRangeSqr = HYBRID_MELEE_COMMIT_RANGE * HYBRID_MELEE_COMMIT_RANGE;
        return this.distanceToSqr(currentTarget) <= commitRangeSqr
                || this.distanceToSqr(candidateTarget) <= commitRangeSqr;
    }

    public boolean isUnderModification() {
        return this.entityData.get(DATA_UNDER_MODIFICATION);
    }

    public boolean canBeModifiedBy(Player player) {
        if (!this.isAlive() || this.isRemoved() || player.isSpectator()) {
            return false;
        }
        if (player.isCreative()) {
            return true;
        }
        return !this.getFaction().isHostileTo(IFactionUnit.resolveFaction(player));
    }

    public boolean tryBeginModification(ServerPlayer player) {
        if (!this.canBeModifiedBy(player)) {
            return false;
        }
        if (this.activeModifierId != null && !this.activeModifierId.equals(player.getUUID())) {
            ServerPlayer existing = this.level().getServer() != null
                    ? this.level().getServer().getPlayerList().getPlayer(this.activeModifierId)
                    : null;
            if (existing != null
                    && existing.isAlive()
                    && existing.distanceToSqr(this) <= MOD_INTERACT_MAX_DIST * MOD_INTERACT_MAX_DIST
                    && existing.containerMenu instanceof MechModMenu menu
                    && menu.getMech() == this) {
                return false;
            }
        }
        this.activeModifierId = player.getUUID();
        this.entityData.set(DATA_UNDER_MODIFICATION, true);
        this.enterMaintenanceStandby();
        return true;
    }

    public void endModification(Player player) {
        if (this.activeModifierId != null && this.activeModifierId.equals(player.getUUID())) {
            this.activeModifierId = null;
            this.entityData.set(DATA_UNDER_MODIFICATION, false);
        }
    }

    public boolean isModifiedBy(Player player) {
        return this.activeModifierId != null && this.activeModifierId.equals(player.getUUID());
    }

    private void clearModificationLock() {
        this.activeModifierId = null;
        this.entityData.set(DATA_UNDER_MODIFICATION, false);
    }

    private void enterMaintenanceStandby() {
        this.getNavigation().stop();
        Vec3 vel = this.getDeltaMovement();
        this.setDeltaMovement(0.0D, vel.y, 0.0D);
        this.rightArm.resetCombatState(this.entityData);
        this.leftArm.resetCombatState(this.entityData);
        this.entityData.set(DATA_SHOULDER_CHARGING, false);
        if (this.level() instanceof ServerLevel serverLevel && this.isMissileLaunchingPhase()) {
            this.beginMissileStowing(serverLevel, this.getMissilePhase() == MISSILE_PHASE_FIRING);
        }
    }

    private void onWeaponInventoryChanged(Container container) {
        if (this.syncingInventory || this.level().isClientSide) {
            return;
        }
        MechWeaponKind prevRight = this.getRightArmWeapon();
        MechWeaponKind prevLeft = this.getLeftArmWeapon();
        MechWeaponKind prevShoulder = this.getShoulderWeapon();

        MechWeaponKind nextRight = sanitizeSlotKind(this.weaponInventory.getItem(SLOT_RIGHT_ARM), MechSlotType.ARM_WEAPON);
        MechWeaponKind nextLeft = sanitizeSlotKind(this.weaponInventory.getItem(SLOT_LEFT_ARM), MechSlotType.ARM_WEAPON);
        MechWeaponKind nextShoulder = sanitizeSlotKind(this.weaponInventory.getItem(SLOT_LEFT_SHOULDER), MechSlotType.SHOULDER_WEAPON);

        this.entityData.set(DATA_RIGHT_ARM_WEAPON, nextRight.id());
        this.entityData.set(DATA_LEFT_ARM_WEAPON, nextLeft.id());
        this.entityData.set(DATA_SHOULDER_WEAPON, nextShoulder.id());

        if (prevRight != nextRight) {
            this.rightArm.onWeaponSwapped(this.entityData);
        }
        if (prevLeft != nextLeft) {
            this.leftArm.onWeaponSwapped(this.entityData);
        }
        if (prevShoulder != nextShoulder) {
            this.entityData.set(DATA_SHOULDER_CHARGING, false);
            this.entityData.set(DATA_SHOULDER_REL_YAW, 0.0F);
            this.entityData.set(DATA_SHOULDER_PITCH, 0.0F);
            this.entityData.set(DATA_MISSILE_PHASE, MISSILE_PHASE_COOLDOWN);
            this.missileCooldown = 20;
            this.pendingMissileCooldown = MISSILE_COOLDOWN_TICKS;
            this.missileStowTimer = 0;
        }
        this.syncShieldBatteryFromInventory();
    }

    private void syncShieldBatteryFromInventory() {
        ItemStack shoulderStack = this.weaponInventory.getItem(SLOT_LEFT_SHOULDER);
        if (MechWeaponItem.isShieldGeneratorStack(shoulderStack)) {
            int max = MechWeaponItem.getShieldMaxBattery(shoulderStack);
            int cur = MechWeaponItem.getShieldBattery(shoulderStack);
            this.entityData.set(DATA_SHIELD_MAX_BATTERY, max);
            this.entityData.set(DATA_SHIELD_BATTERY, cur);
            if (cur <= 0) {
                this.shieldActiveHoldTicks = 0;
                this.entityData.set(DATA_SHIELD_ACTIVE, false);
            }
        } else {
            this.entityData.set(DATA_SHIELD_MAX_BATTERY, MechWeaponItem.SHIELD_MAX_BATTERY);
            this.entityData.set(DATA_SHIELD_BATTERY, 0);
            this.shieldActiveHoldTicks = 0;
            this.shieldDrainRemainder = 0.0F;
            this.entityData.set(DATA_SHIELD_ACTIVE, false);
        }
    }

    public boolean canInterceptWithShield() {
        return this.isAlive()
                && !this.isUnderModification()
                && this.getShoulderWeapon() == MechWeaponKind.SHOULDER_SHIELD_GENERATOR
                && this.getShieldBattery() > 0;
    }

    public void absorbShieldEnergyDamage(
            ServerLevel serverLevel,
            float rawDrain,
            Vec3 impactPos,
            @Nullable Entity attacker
    ) {
        if (!this.canInterceptWithShield() || rawDrain <= 0.0F) {
            return;
        }
        ItemStack shieldStack = this.weaponInventory.getItem(SLOT_LEFT_SHOULDER);
        if (!MechWeaponItem.isShieldGeneratorStack(shieldStack)) {
            return;
        }

        this.shieldActiveHoldTicks = SHIELD_HOLD_TICKS;
        this.entityData.set(DATA_SHIELD_ACTIVE, true);

        if (this.getTarget() == null && attacker != null) {
            Entity rootAttacker = IFactionUnit.rootEntity(attacker);
            if (rootAttacker instanceof LivingEntity living && living.isAlive() && !living.isSpectator()) {
                if (this.getFaction().isHostileTo(IFactionUnit.resolveFaction(living))) {
                    this.setTarget(living);
                }
            }
        }

        float totalDrain = Math.max(0.0F, rawDrain) + this.shieldDrainRemainder;
        int wholeDrain = (int) Math.floor(totalDrain);
        if (wholeDrain <= 0 && totalDrain >= 0.5F) {
            wholeDrain = 1;
            this.shieldDrainRemainder = 0.0F;
        } else {
            this.shieldDrainRemainder = totalDrain - wholeDrain;
        }

        int curBattery = MechWeaponItem.getShieldBattery(shieldStack);
        int nextBattery = Math.max(0, curBattery - wholeDrain);
        if (nextBattery != curBattery) {
            this.syncingInventory = true;
            try {
                MechWeaponItem.setShieldBattery(shieldStack, nextBattery);
                this.weaponInventory.setChanged();
            } finally {
                this.syncingInventory = false;
            }
            this.entityData.set(DATA_SHIELD_BATTERY, nextBattery);
        }
        this.entityData.set(DATA_SHIELD_HIT_SEQ, this.entityData.get(DATA_SHIELD_HIT_SEQ) + 1);

        serverLevel.sendParticles(ParticleTypes.ELECTRIC_SPARK, impactPos.x, impactPos.y, impactPos.z,
                8, 0.16D, 0.16D, 0.16D, 0.09D);
        serverLevel.sendParticles(ModParticles.VOXEL_SMOKE.get(), impactPos.x, impactPos.y, impactPos.z,
                3, 0.10D, 0.10D, 0.10D, 0.03D);
        serverLevel.playSound(null, impactPos.x, impactPos.y, impactPos.z,
                SoundEvents.AMETHYST_BLOCK_CHIME, SoundSource.HOSTILE, 0.85F, 1.35F + this.random.nextFloat() * 0.15F);
        serverLevel.playSound(null, impactPos.x, impactPos.y, impactPos.z,
                SoundEvents.SHIELD_BLOCK, SoundSource.HOSTILE, 0.70F, 1.15F);

        if (nextBattery <= 0) {
            this.shieldActiveHoldTicks = 0;
            this.shieldDrainRemainder = 0.0F;
            this.entityData.set(DATA_SHIELD_ACTIVE, false);
            serverLevel.playSound(null, this.getX(), this.getY() + 2.5D, this.getZ(),
                    SoundEvents.BEACON_DEACTIVATE, SoundSource.HOSTILE, 1.25F, 0.75F);
            serverLevel.playSound(null, this.getX(), this.getY() + 2.5D, this.getZ(),
                    SoundEvents.GLASS_BREAK, SoundSource.HOSTILE, 1.05F, 0.85F);
            for (int step = 0; step < 24; step++) {
                double ang = (Math.PI * 2.0D * step) / 24.0D;
                double px = this.getX() + Math.cos(ang) * ShieldFieldHelper.SHIELD_RADIUS;
                double pz = this.getZ() + Math.sin(ang) * ShieldFieldHelper.SHIELD_RADIUS;
                serverLevel.sendParticles(ParticleTypes.ELECTRIC_SPARK, px, this.getY() + 0.6D, pz,
                        3, 0.12D, 0.28D, 0.12D, 0.12D);
            }
        }
    }

    private static MechWeaponKind sanitizeSlotKind(ItemStack stack, MechSlotType expected) {
        MechWeaponKind kind = MechWeaponKind.fromItemStack(stack);
        return kind.slotType() == expected ? kind : MechWeaponKind.NONE;
    }

    @Override
    public void tick() {
        super.tick();
        if (!this.level().isClientSide && this.level() instanceof ServerLevel serverLevel) {
            this.tickServerSystems(serverLevel);
        } else {
            this.tickClientVisuals();
        }
    }

    private void tickServerSystems(ServerLevel serverLevel) {
        if (this.serverMeleeAnimTicks > 0) {
            this.serverMeleeAnimTicks--;
        }

        // Re-lock combat body yaw after MoveControl / BodyRotationControl so gimbal relYaw & barrel match bullets 1:1
        LivingEntity currentTarget = this.getTarget();
        boolean hasLivingTarget = currentTarget != null && currentTarget.isAlive() && !currentTarget.isSpectator();
        if (!this.isUnderModification()
                && this.combatBodyLockActive
                && (hasLivingTarget || this.isMissileLaunchingPhase() || this.isChainfistFinishingSwing())) {
            this.yBodyRot = this.lockedCombatBodyYaw;
            this.setYRot(this.lockedCombatBodyYaw);
        } else {
            this.combatBodyLockActive = false;
        }
        this.entityData.set(DATA_BODY_YAW, this.yBodyRot);

        // Verify exclusive modification lock validity
        if (this.activeModifierId != null) {
            ServerPlayer modifier = serverLevel.getServer().getPlayerList().getPlayer(this.activeModifierId);
            boolean valid = modifier != null
                    && modifier.isAlive()
                    && !modifier.isSpectator()
                    && modifier.distanceToSqr(this) <= MOD_INTERACT_MAX_DIST * MOD_INTERACT_MAX_DIST
                    && this.canBeModifiedBy(modifier)
                    && modifier.containerMenu instanceof MechModMenu menu
                    && menu.getMech() == this;
            if (!valid) {
                this.clearModificationLock();
            } else {
                this.enterMaintenanceStandby();
                this.relaxArmGimbal(this.rightArm);
                this.relaxArmGimbal(this.leftArm);
                this.relaxShoulderGimbal();
            }
        }
        this.entityData.set(DATA_COMBAT_TARGET_LOCKED, hasLivingTarget && !this.isUnderModification() && this.isAlive());

        this.tickArmThermal(serverLevel, this.rightArm, this.getRightArmWeapon());
        this.tickArmThermal(serverLevel, this.leftArm, this.getLeftArmWeapon());

        // Advance shoulder missile pod cooldown & stowing independently so movement/arms resume immediately
        if (this.getShoulderWeapon() == MechWeaponKind.SHOULDER_MISSILE_POD) {
            byte missilePhase = this.getMissilePhase();
            if (missilePhase == MISSILE_PHASE_COOLDOWN) {
                if (this.missileCooldown > 0) {
                    this.missileCooldown--;
                }
            } else if (missilePhase == MISSILE_PHASE_STOWING) {
                this.missileStowTimer--;
                if (!this.closedDoorSoundPlayed && this.missileStowTimer <= MISSILE_STOW_TICKS / 2) {
                    this.closedDoorSoundPlayed = true;
                    serverLevel.playSound(null, this.getX(), this.getY() + 2.6D, this.getZ(),
                            SoundEvents.IRON_DOOR_CLOSE, SoundSource.HOSTILE, 0.95F, 0.82F);
                }
                if (this.missileStowTimer <= 0) {
                    this.entityData.set(DATA_MISSILE_PHASE, MISSILE_PHASE_COOLDOWN);
                    this.missileCooldown = this.pendingMissileCooldown;
                    this.pendingMissileCooldown = MISSILE_COOLDOWN_TICKS;
                }
            }
        } else if (this.getMissilePhase() != MISSILE_PHASE_COOLDOWN) {
            this.entityData.set(DATA_MISSILE_PHASE, MISSILE_PHASE_COOLDOWN);
        }

        // Advance shoulder shield field active state when deployed in combat
        if (this.getShoulderWeapon() == MechWeaponKind.SHOULDER_SHIELD_GENERATOR
                && !this.isUnderModification()
                && this.getShieldBattery() > 0) {
            boolean engageHold = hasLivingTarget;
            if (!engageHold && this.tickCount % 10 == 0) {
                Faction myFaction = this.getFaction();
                AABB alertBox = this.getBoundingBox().inflate(40.0D, 16.0D, 40.0D);
                engageHold = !serverLevel.getEntitiesOfClass(
                        LivingEntity.class,
                        alertBox,
                        candidate -> candidate != this
                                && candidate.isAlive()
                                && !candidate.isSpectator()
                                && myFaction.isHostileTo(IFactionUnit.resolveFaction(candidate))
                ).isEmpty();
            }
            if (engageHold) {
                this.shieldActiveHoldTicks = SHIELD_HOLD_TICKS;
            } else if (this.shieldActiveHoldTicks > 0) {
                this.shieldActiveHoldTicks--;
            }
            this.entityData.set(DATA_SHIELD_ACTIVE, this.shieldActiveHoldTicks > 0);
        } else {
            this.shieldActiveHoldTicks = 0;
            this.entityData.set(DATA_SHIELD_ACTIVE, false);
        }

        if (!this.isUnderModification() && (this.getTarget() == null || !this.getTarget().isAlive())) {
            if (!this.isArmChainfistFinishingSwing(this.rightArm, this.getRightArmWeapon())) {
                this.rightArm.resetChainfistState(this.entityData);
                this.rightArm.setActiveFiring(this.entityData, false, false);
            }
            if (!this.isArmChainfistFinishingSwing(this.leftArm, this.getLeftArmWeapon())) {
                this.leftArm.resetChainfistState(this.entityData);
                this.leftArm.setActiveFiring(this.entityData, false, false);
            }
            this.relaxArmGimbal(this.rightArm);
            this.relaxArmGimbal(this.leftArm);
            this.relaxShoulderGimbal();
            this.entityData.set(DATA_SHOULDER_CHARGING, false);
        }
    }

    private void relaxArmGimbal(ArmRuntime arm) {
        float relYaw = Mth.approachDegrees(this.entityData.get(arm.relYawAcc), 0.0F, 8.0F);
        float pitch = Mth.approachDegrees(this.entityData.get(arm.pitchAcc), 0.0F, 8.0F);
        this.entityData.set(arm.relYawAcc, relYaw);
        this.entityData.set(arm.pitchAcc, pitch);
    }

    private void relaxShoulderGimbal() {
        float relYaw = Mth.approachDegrees(this.getShoulderRelYaw(), 0.0F, 6.0F);
        float pitch = Mth.approachDegrees(this.getShoulderPitch(), 0.0F, 6.0F);
        this.entityData.set(DATA_SHOULDER_REL_YAW, relYaw);
        this.entityData.set(DATA_SHOULDER_PITCH, pitch);
    }

    private void tickArmThermal(ServerLevel serverLevel, ArmRuntime arm, MechWeaponKind weapon) {
        if (weapon != MechWeaponKind.ARM_GATLING) {
            if (arm.heat > 0.0F || arm.overheated) {
                arm.heat = 0.0F;
                arm.overheated = false;
                this.entityData.set(arm.heatAcc, 0.0F);
                this.entityData.set(arm.overheatedAcc, false);
            }
            return;
        }

        boolean firingNow = this.entityData.get(arm.firingAcc);
        if (arm.overheated) {
            arm.heat = Math.max(0.0F, arm.heat - GATLING_COOL_OVERHEAT_PER_TICK);
            if (this.tickCount % 2 == 0) {
                Vec3 muzzle = this.getArmMuzzlePos(arm, weapon);
                Vec3 barrelDir = this.getArmAimDirection(arm);
                serverLevel.sendParticles(ModParticles.VOXEL_SMOKE.get(), muzzle.x, muzzle.y, muzzle.z, 2, 0.08D, 0.08D, 0.08D, 0.03D);
                serverLevel.sendParticles(ParticleTypes.SMOKE, muzzle.x, muzzle.y, muzzle.z, 2, 0.05D, 0.05D, 0.05D, 0.02D);
                if (arm.heat > 55.0F && this.tickCount % 4 == 0) {
                    serverLevel.sendParticles(
                            ParticleTypes.FLAME,
                            muzzle.x - barrelDir.x * 0.25D,
                            muzzle.y - barrelDir.y * 0.25D,
                            muzzle.z - barrelDir.z * 0.25D,
                            1,
                            0.04D,
                            0.04D,
                            0.04D,
                            0.01D
                    );
                }
            }
            if (this.tickCount % 16 == 0) {
                Vec3 muzzle = this.getArmMuzzlePos(arm, weapon);
                serverLevel.playSound(null, muzzle.x, muzzle.y, muzzle.z,
                        SoundEvents.FIRE_EXTINGUISH, SoundSource.HOSTILE, 0.45F, 1.35F);
            }
            if (arm.heat <= 0.0F) {
                arm.overheated = false;
            }
        } else if (!firingNow && arm.heat > 0.0F) {
            arm.heat = Math.max(0.0F, arm.heat - GATLING_COOL_NORMAL_PER_TICK);
        }

        if (firingNow && arm.heat >= 65.0F && this.tickCount % 3 == 0) {
            Vec3 muzzle = this.getArmMuzzlePos(arm, weapon);
            serverLevel.sendParticles(ModParticles.VOXEL_SMOKE.get(), muzzle.x, muzzle.y, muzzle.z, 1, 0.04D, 0.04D, 0.04D, 0.02D);
        }

        this.entityData.set(arm.heatAcc, arm.heat);
        this.entityData.set(arm.overheatedAcc, arm.overheated);
    }

    private void tickClientVisuals() {
        float targetBodyYaw = this.getSyncedBodyYaw();
        if (!this.bodyYawInitialized) {
            this.prevSyncedBodyYaw = targetBodyYaw;
            this.syncedBodyYaw = targetBodyYaw;
            this.yBodyRot = targetBodyYaw;
            this.yBodyRotO = targetBodyYaw;
            this.bodyYawInitialized = true;
        } else {
            this.prevSyncedBodyYaw = this.syncedBodyYaw;
            this.syncedBodyYaw = Mth.rotLerp(0.65F, this.syncedBodyYaw, targetBodyYaw);
            if (!this.inGuiPreview) {
                this.yBodyRot = Mth.rotLerp(0.65F, this.yBodyRot, targetBodyYaw);
            }
        }

        boolean targetLocked = this.isCombatTargetLockedClient() && !this.isUnderModification() && !this.isInGuiPreview();
        this.rightArm.tickClient(this.entityData, this.getRightArmWeapon(), targetLocked);
        this.leftArm.tickClient(this.entityData, this.getLeftArmWeapon(), targetLocked);

        this.prevLidOpenProgress = this.lidOpenProgress;
        this.prevPodElevationRad = this.podElevationRad;
        if (this.getShoulderWeapon() == MechWeaponKind.SHOULDER_MISSILE_POD) {
            byte phase = this.getMissilePhase();
            switch (phase) {
                case MISSILE_PHASE_OPENING -> {
                    this.lidOpenProgress = Mth.approach(this.lidOpenProgress, 1.0F, 0.19F);
                    this.podElevationRad = Mth.approach(this.podElevationRad, 0.0F, 0.08F);
                }
                case MISSILE_PHASE_ELEVATING, MISSILE_PHASE_FIRING -> {
                    this.lidOpenProgress = 1.0F;
                    this.podElevationRad = Mth.approach(this.podElevationRad, MAX_POD_ELEV_RAD, 0.075F);
                }
                case MISSILE_PHASE_STOWING -> {
                    this.podElevationRad = Mth.approach(this.podElevationRad, 0.0F, 0.085F);
                    if (this.podElevationRad < 0.08F) {
                        this.lidOpenProgress = Mth.approach(this.lidOpenProgress, 0.0F, 0.19F);
                    }
                }
                default -> {
                    this.podElevationRad = Mth.approach(this.podElevationRad, 0.0F, 0.085F);
                    this.lidOpenProgress = Mth.approach(this.lidOpenProgress, 0.0F, 0.19F);
                }
            }
        } else {
            this.podElevationRad = 0.0F;
            this.lidOpenProgress = 0.0F;
        }

        this.prevShoulderRelYaw = this.clientShoulderRelYaw;
        this.prevShoulderPitch = this.clientShoulderPitch;
        this.clientShoulderRelYaw = Mth.lerp(0.55F, this.clientShoulderRelYaw, this.getShoulderRelYaw());
        this.clientShoulderPitch = Mth.lerp(0.55F, this.clientShoulderPitch, this.getShoulderPitch());

        this.prevShoulderRecoil = this.shoulderRecoil;
        int shoulderSeq = this.entityData.get(DATA_SHOULDER_FIRE_SEQ);
        if (shoulderSeq != this.lastShoulderFireSeq) {
            this.lastShoulderFireSeq = shoulderSeq;
            this.shoulderRecoil = 1.0F;
        } else {
            this.shoulderRecoil = Math.max(0.0F, this.shoulderRecoil - 0.14F);
        }

        // Procedural ground-synchronized heavy mech leg stride
        double dx = this.getX() - this.xo;
        double dz = this.getZ() - this.zo;
        double horizMove = Math.hypot(dx, dz);
        float instSpeed = (float) Math.max(
                Mth.clamp(horizMove / 0.18D, 0.0D, 1.25D),
                this.walkAnimation.speed()
        );
        this.prevStrideAmplitude = this.strideAmplitude;
        this.strideAmplitude = Mth.lerp(0.35F, this.strideAmplitude, instSpeed);
        if (this.strideAmplitude < 0.025F && instSpeed < 0.02F) {
            this.strideAmplitude = 0.0F;
        }
        this.prevStridePhase = this.stridePhase;
        if (this.strideAmplitude > 0.02F) {
            this.stridePhase += 0.16F + this.strideAmplitude * 0.42F;
        }

        if (this.clientLeftMeleeTicks > 0) {
            this.clientLeftMeleeTicks--;
        }
        if (this.clientRightMeleeTicks > 0) {
            this.clientRightMeleeTicks--;
        }

        this.prevShieldFieldAlpha = this.shieldFieldAlpha;
        float targetShieldAlpha = (this.getShoulderWeapon() == MechWeaponKind.SHOULDER_SHIELD_GENERATOR
                && this.isShieldActiveClient()
                && this.getShieldBattery() > 0) ? 1.0F : 0.0F;
        this.shieldFieldAlpha = Mth.approach(this.shieldFieldAlpha, targetShieldAlpha, 0.16F);

        this.prevShieldHitFlash = this.shieldHitFlash;
        int hitSeq = this.entityData.get(DATA_SHIELD_HIT_SEQ);
        if (hitSeq != this.lastShieldHitSeq) {
            this.lastShieldHitSeq = hitSeq;
            this.shieldHitFlash = 1.0F;
        } else {
            this.shieldHitFlash = Math.max(0.0F, this.shieldHitFlash - 0.18F);
        }

        this.prevShieldCoreSpin = this.shieldCoreSpin;
        if (this.getShoulderWeapon() == MechWeaponKind.SHOULDER_SHIELD_GENERATOR) {
            float spinRate = this.isShieldActiveClient() ? 0.14F : (this.getShieldBattery() > 0 ? 0.03F : 0.0F);
            this.shieldCoreSpin = (this.shieldCoreSpin + spinRate) % Mth.TWO_PI;
        } else {
            this.shieldCoreSpin = 0.0F;
        }
    }

    public ArmRuntime getRightArmRuntime() {
        return this.rightArm;
    }

    public ArmRuntime getLeftArmRuntime() {
        return this.leftArm;
    }

    public boolean isGatlingActive() {
        return (this.getRightArmWeapon() == MechWeaponKind.ARM_GATLING && this.entityData.get(DATA_RIGHT_ACTIVE))
                || (this.getLeftArmWeapon() == MechWeaponKind.ARM_GATLING && this.entityData.get(DATA_LEFT_ACTIVE));
    }

    public boolean isCombatTargetLockedClient() {
        return this.entityData.get(DATA_COMBAT_TARGET_LOCKED);
    }

    public boolean hasChainfistEquipped() {
        return this.getRightArmWeapon() == MechWeaponKind.ARM_CHAINFIST
                || this.getLeftArmWeapon() == MechWeaponKind.ARM_CHAINFIST;
    }

    public boolean isAnyChainfistSawingClient() {
        return (this.getRightArmWeapon() == MechWeaponKind.ARM_CHAINFIST
                && this.rightArm.getChainStateClient(this.entityData) == CHAIN_STATE_SAWING)
                || (this.getLeftArmWeapon() == MechWeaponKind.ARM_CHAINFIST
                && this.leftArm.getChainStateClient(this.entityData) == CHAIN_STATE_SAWING);
    }

    public float getMaxChainfistSawRampClient() {
        float maxRamp = 1.0F;
        if (this.getRightArmWeapon() == MechWeaponKind.ARM_CHAINFIST
                && this.rightArm.getChainStateClient(this.entityData) == CHAIN_STATE_SAWING) {
            maxRamp = Math.max(maxRamp, Mth.clamp(this.rightArm.getChainRampClient(this.entityData), 1.0F, CHAINFIST_SAW_MAX_RAMP));
        }
        if (this.getLeftArmWeapon() == MechWeaponKind.ARM_CHAINFIST
                && this.leftArm.getChainStateClient(this.entityData) == CHAIN_STATE_SAWING) {
            maxRamp = Math.max(maxRamp, Mth.clamp(this.leftArm.getChainRampClient(this.entityData), 1.0F, CHAINFIST_SAW_MAX_RAMP));
        }
        return maxRamp;
    }

    @Nullable
    public Entity getActiveChainfistSawTargetClient() {
        if (this.getRightArmWeapon() == MechWeaponKind.ARM_CHAINFIST
                && this.rightArm.getChainStateClient(this.entityData) == CHAIN_STATE_SAWING) {
            Entity target = this.level().getEntity(this.rightArm.getSawTargetIdClient(this.entityData));
            if (target != null && target.isAlive()) {
                return target;
            }
        }
        if (this.getLeftArmWeapon() == MechWeaponKind.ARM_CHAINFIST
                && this.leftArm.getChainStateClient(this.entityData) == CHAIN_STATE_SAWING) {
            Entity target = this.level().getEntity(this.leftArm.getSawTargetIdClient(this.entityData));
            if (target != null && target.isAlive()) {
                return target;
            }
        }
        return null;
    }

    public boolean isAnyChainfistSweepingClient() {
        return this.isArmChainfistFinishingSwing(this.rightArm, this.getRightArmWeapon())
                || this.isArmChainfistFinishingSwing(this.leftArm, this.getLeftArmWeapon());
    }

    public boolean isChainfistFinishingSwing() {
        return this.isArmChainfistFinishingSwing(this.rightArm, this.getRightArmWeapon())
                || this.isArmChainfistFinishingSwing(this.leftArm, this.getLeftArmWeapon());
    }

    private boolean isArmChainfistFinishingSwing(ArmRuntime arm, MechWeaponKind kind) {
        if (kind != MechWeaponKind.ARM_CHAINFIST) {
            return false;
        }
        byte state = arm.getChainStateClient(this.entityData);
        return state == CHAIN_STATE_CLEAVING || state == CHAIN_STATE_FOLLOWTHROUGH;
    }

    public float getSyncedBodyYaw() {
        return this.entityData.get(DATA_BODY_YAW);
    }

    public float getInterpolatedSyncedBodyYaw(float partialTick) {
        return Mth.rotLerp(partialTick, this.prevSyncedBodyYaw, this.syncedBodyYaw);
    }

    public void setInGuiPreview(boolean inGuiPreview) {
        this.inGuiPreview = inGuiPreview;
    }

    public boolean isInGuiPreview() {
        return this.inGuiPreview;
    }

    public boolean isRightArmActive() {
        return this.rightArm.isActiveClient(this.entityData);
    }

    public boolean isLeftArmActive() {
        return this.leftArm.isActiveClient(this.entityData);
    }

    private void recordCombatBodyYaw(float bodyYaw) {
        this.combatBodyLockActive = true;
        this.lockedCombatBodyYaw = bodyYaw;
    }

    public byte getMissilePhase() {
        return this.entityData.get(DATA_MISSILE_PHASE);
    }

    public float getShoulderRelYaw() {
        return this.entityData.get(DATA_SHOULDER_REL_YAW);
    }

    public float getShoulderPitch() {
        return this.entityData.get(DATA_SHOULDER_PITCH);
    }

    public boolean isShoulderCharging() {
        return this.entityData.get(DATA_SHOULDER_CHARGING);
    }

    public float getInterpolatedLidOpen(float partialTick) {
        return Mth.lerp(partialTick, this.prevLidOpenProgress, this.lidOpenProgress);
    }

    public float getInterpolatedPodElevationRad(float partialTick) {
        return Mth.lerp(partialTick, this.prevPodElevationRad, this.podElevationRad);
    }

    public float getInterpolatedShoulderRelYaw(float partialTick) {
        return Mth.lerp(partialTick, this.prevShoulderRelYaw, this.clientShoulderRelYaw);
    }

    public float getInterpolatedShoulderPitch(float partialTick) {
        return Mth.lerp(partialTick, this.prevShoulderPitch, this.clientShoulderPitch);
    }

    public float getInterpolatedShoulderRecoil(float partialTick) {
        return Mth.lerp(partialTick, this.prevShoulderRecoil, this.shoulderRecoil);
    }

    public float getInterpolatedStridePhase(float partialTick) {
        return Mth.lerp(partialTick, this.prevStridePhase, this.stridePhase);
    }

    public float getInterpolatedStrideAmplitude(float partialTick) {
        return Mth.lerp(partialTick, this.prevStrideAmplitude, this.strideAmplitude);
    }

    public boolean isLeftMeleeSwingingClient() {
        return this.clientLeftMeleeTicks > 0;
    }

    public boolean isRightMeleeSwingingClient() {
        return this.clientRightMeleeTicks > 0;
    }

    public boolean isShieldActiveClient() {
        return this.entityData.get(DATA_SHIELD_ACTIVE);
    }

    public int getShieldBattery() {
        return this.entityData.get(DATA_SHIELD_BATTERY);
    }

    public int getShieldMaxBattery() {
        return Math.max(1, this.entityData.get(DATA_SHIELD_MAX_BATTERY));
    }

    public float getInterpolatedShieldFieldAlpha(float partialTick) {
        return Mth.lerp(partialTick, this.prevShieldFieldAlpha, this.shieldFieldAlpha);
    }

    public float getInterpolatedShieldHitFlash(float partialTick) {
        return Mth.lerp(partialTick, this.prevShieldHitFlash, this.shieldHitFlash);
    }

    public float getInterpolatedShieldCoreSpin(float partialTick) {
        return Mth.rotLerp(partialTick, this.prevShieldCoreSpin, this.shieldCoreSpin);
    }

    public Vec3 getArmGimbalPos(ArmRuntime arm) {
        Vec3 fwd = Vec3.directionFromRotation(0.0F, this.yBodyRot).normalize();
        Vec3 right = new Vec3(-fwd.z, 0.0D, fwd.x).normalize();
        // Matches right (-14, 24.5, -6) and left (+14, 24.5, -6) arm gimbal pivots
        return new Vec3(this.getX(), this.getY(), this.getZ())
                .add(right.scale(arm.sideSign * 0.875D))
                .add(0.0D, 1.53125D, 0.0D)
                .add(fwd.scale(0.375D));
    }

    public Vec3 getArmAimDirection(ArmRuntime arm) {
        float relYaw = this.entityData.get(arm.relYawAcc);
        float pitch = this.entityData.get(arm.pitchAcc);
        return Vec3.directionFromRotation(pitch, this.yBodyRot + relYaw).normalize();
    }

    public Vec3 getArmMuzzlePos(ArmRuntime arm, MechWeaponKind kind) {
        double barrelLen = switch (kind) {
            case ARM_SHOTGUN -> 1.0625D;
            case ARM_BURST_RIFLE -> 1.3125D;
            default -> 1.375D;
        };
        return this.getArmGimbalPos(arm).add(this.getArmAimDirection(arm).scale(barrelLen));
    }

    private Vec3 getArmMuzzlePosForTarget(ArmRuntime arm, MechWeaponKind kind, @Nullable LivingEntity target) {
        double barrelLen = switch (kind) {
            case ARM_SHOTGUN -> 1.0625D;
            case ARM_BURST_RIFLE -> 1.3125D;
            default -> 1.375D;
        };
        Vec3 gimbalPos = this.getArmGimbalPos(arm);
        double spawnDist = barrelLen;
        if (target != null && target.isAlive()) {
            double distToCenter = gimbalPos.distanceTo(target.getBoundingBox().getCenter());
            spawnDist = Math.min(barrelLen, Math.max(0.45D, distToCenter - 0.25D));
        }
        return gimbalPos.add(this.getArmAimDirection(arm).scale(spawnDist));
    }

    private void fireArmGatlingRound(ServerLevel serverLevel, ArmRuntime arm, @Nullable LivingEntity target) {
        Vec3 barrelDir = this.getArmAimDirection(arm);
        Vec3 muzzle = this.getArmMuzzlePosForTarget(arm, MechWeaponKind.ARM_GATLING, target);
        RaycastHelper.fireHitscan(serverLevel, this, muzzle, barrelDir, ShellStats.HEAVY_MECH_GATLING_ROUND, 1, true);
        this.entityData.set(arm.fireSeqAcc, this.entityData.get(arm.fireSeqAcc) + 1);

        arm.heat = Math.min(100.0F, arm.heat + GATLING_HEAT_PER_ROUND);
        if (arm.heat >= 100.0F && !arm.overheated) {
            arm.overheated = true;
            serverLevel.playSound(null, muzzle.x, muzzle.y, muzzle.z,
                    SoundEvents.LAVA_EXTINGUISH, SoundSource.HOSTILE, 0.95F, 0.78F);
            serverLevel.playSound(null, muzzle.x, muzzle.y, muzzle.z,
                    SoundEvents.FIRE_EXTINGUISH, SoundSource.HOSTILE, 0.90F, 0.75F);
            serverLevel.sendParticles(ModParticles.VOXEL_SMOKE.get(), muzzle.x, muzzle.y, muzzle.z,
                    8, 0.14D, 0.14D, 0.14D, 0.06D);
        }
    }

    private void fireArmShotgunBlast(ServerLevel serverLevel, ArmRuntime arm, @Nullable LivingEntity target) {
        Vec3 barrelDir = this.getArmAimDirection(arm);
        Vec3 muzzle = this.getArmMuzzlePosForTarget(arm, MechWeaponKind.ARM_SHOTGUN, target);
        RaycastHelper.fireHitscan(
                serverLevel,
                this,
                muzzle,
                barrelDir,
                ShellStats.MECH_HEAVY_SHOTGUN_PELLET,
                SHOTGUN_PELLET_COUNT,
                true
        );
        this.entityData.set(arm.fireSeqAcc, this.entityData.get(arm.fireSeqAcc) + 1);

        serverLevel.sendParticles(ModParticles.MUZZLE_FLASH.get(), muzzle.x, muzzle.y, muzzle.z, 2, 0.08D, 0.08D, 0.08D, 0.03D);
        serverLevel.sendParticles(ModParticles.VOXEL_SMOKE.get(), muzzle.x, muzzle.y, muzzle.z, 5, 0.12D, 0.10D, 0.12D, 0.04D);
        serverLevel.playSound(null, muzzle.x, muzzle.y, muzzle.z,
                SoundEvents.GENERIC_EXPLODE.value(), SoundSource.HOSTILE, 0.75F, 1.48F + this.random.nextFloat() * 0.14F);
        serverLevel.playSound(null, muzzle.x, muzzle.y, muzzle.z,
                SoundEvents.FIREWORK_ROCKET_BLAST, SoundSource.HOSTILE, 1.15F, 0.72F + this.random.nextFloat() * 0.12F);
    }

    private void fireArmBurstRound(ServerLevel serverLevel, ArmRuntime arm, @Nullable LivingEntity target) {
        Vec3 barrelDir = this.getArmAimDirection(arm);
        Vec3 muzzle = this.getArmMuzzlePosForTarget(arm, MechWeaponKind.ARM_BURST_RIFLE, target);
        RaycastHelper.fireHitscan(serverLevel, this, muzzle, barrelDir, ShellStats.MECH_BURST_RIFLE_ROUND, 1, true);
        this.entityData.set(arm.fireSeqAcc, this.entityData.get(arm.fireSeqAcc) + 1);

        serverLevel.playSound(null, muzzle.x, muzzle.y, muzzle.z,
                SoundEvents.FIREWORK_ROCKET_BLAST, SoundSource.HOSTILE, 0.95F, 1.55F + this.random.nextFloat() * 0.12F);
    }

    public boolean isMissileLaunchingPhase() {
        if (this.getShoulderWeapon() != MechWeaponKind.SHOULDER_MISSILE_POD) {
            return false;
        }
        byte phase = this.getMissilePhase();
        return phase == MISSILE_PHASE_OPENING
                || phase == MISSILE_PHASE_ELEVATING
                || phase == MISSILE_PHASE_FIRING;
    }

    public boolean isMissileReady() {
        return this.getShoulderWeapon() == MechWeaponKind.SHOULDER_MISSILE_POD
                && this.getMissilePhase() == MISSILE_PHASE_COOLDOWN
                && this.missileCooldown <= 0;
    }

    public void beginMissileStowing(ServerLevel serverLevel) {
        this.beginMissileStowing(serverLevel, true);
    }

    public void beginMissileStowing(ServerLevel serverLevel, boolean applyFullCooldown) {
        if (this.getMissilePhase() == MISSILE_PHASE_STOWING || this.getMissilePhase() == MISSILE_PHASE_COOLDOWN) {
            return;
        }
        this.pendingMissileCooldown = applyFullCooldown ? MISSILE_COOLDOWN_TICKS : 0;
        this.entityData.set(DATA_MISSILE_PHASE, MISSILE_PHASE_STOWING);
        this.missileStowTimer = MISSILE_STOW_TICKS;
        this.closedDoorSoundPlayed = false;
        serverLevel.playSound(null, this.getX(), this.getY() + 2.6D, this.getZ(),
                SoundEvents.PISTON_CONTRACT, SoundSource.HOSTILE, 0.85F, 1.05F);
    }

    public static boolean isHeavyTarget(LivingEntity entity) {
        return UnitTagHelper.isHeavyTarget(entity);
    }

    public Vec3 getMissilePodPivotPos() {
        Vec3 fwd = Vec3.directionFromRotation(0.0F, this.yBodyRot).normalize();
        Vec3 right = new Vec3(-fwd.z, 0.0D, fwd.x).normalize();
        return new Vec3(this.getX(), this.getY(), this.getZ())
                .add(right.scale(-0.71875D))
                .add(0.0D, 2.65625D, 0.0D)
                .add(fwd.scale(-0.09375D));
    }

    public Vec3 getShoulderWeaponPivotPos(MechWeaponKind shoulder) {
        Vec3 fwd = Vec3.directionFromRotation(0.0F, this.yBodyRot).normalize();
        Vec3 right = new Vec3(-fwd.z, 0.0D, fwd.x).normalize();
        double yPx = shoulder == MechWeaponKind.SHOULDER_ANTI_MATERIEL ? 2.7125D : 2.70D;
        return new Vec3(this.getX(), this.getY(), this.getZ())
                .add(right.scale(-0.71875D))
                .add(0.0D, yPx, 0.0D)
                .add(fwd.scale(-0.03125D));
    }

    public Vec3 getShoulderAimDirection() {
        return Vec3.directionFromRotation(this.getShoulderPitch(), this.yBodyRot + this.getShoulderRelYaw()).normalize();
    }

    public boolean hasMissileOverheadClearance(ServerLevel serverLevel) {
        Vec3 fwd = Vec3.directionFromRotation(0.0F, this.yBodyRot).normalize();
        Vec3 right = new Vec3(-fwd.z, 0.0D, fwd.x).normalize();
        Vec3 podPivot = this.getMissilePodPivotPos();
        Vec3 podDir = Vec3.directionFromRotation(-38.0F, this.yBodyRot).normalize();

        for (double sideOffset : new double[]{0.0D, -0.32D, 0.32D}) {
            Vec3 start = podPivot.add(right.scale(sideOffset));
            Vec3 end = start.add(podDir.scale(MISSILE_CLEARANCE_DIST));
            if (hasColliderBlock(serverLevel, start, end)) {
                return false;
            }
        }
        return !hasColliderBlock(serverLevel, podPivot, podPivot.add(0.0D, 3.2D, 0.0D));
    }

    private static boolean hasColliderBlock(Level level, Vec3 start, Vec3 end) {
        BlockHitResult clip = level.clip(new ClipContext(
                start,
                end,
                ClipContext.Block.COLLIDER,
                ClipContext.Fluid.NONE,
                CollisionContext.empty()
        ));
        return clip.getType() != HitResult.Type.MISS;
    }

    private Vec3 getMissileApexPos() {
        Vec3 podDir = Vec3.directionFromRotation(-38.0F, this.yBodyRot).normalize();
        return this.getMissilePodPivotPos().add(podDir.scale(MISSILE_APEX_DIST));
    }

    private boolean canMissileEngageTarget(ServerLevel serverLevel, Vec3 apexPos, LivingEntity candidate) {
        if (this.getSensing().hasLineOfSight(candidate)) {
            return true;
        }
        return !hasColliderBlock(serverLevel, apexPos, candidate.getBoundingBox().getCenter());
    }

    public boolean isValidMissileCandidate(ServerLevel serverLevel, Vec3 podFwd, Vec3 apexPos, LivingEntity candidate) {
        if (candidate == this || !candidate.isAlive() || candidate.isSpectator()) {
            return false;
        }
        if (!this.getFaction().isHostileTo(IFactionUnit.resolveFaction(candidate))) {
            return false;
        }
        double distSqr = this.distanceToSqr(candidate);
        double minRange = isHeavyTarget(candidate) ? MISSILE_MIN_HEAVY_RANGE : MISSILE_MIN_LIGHT_RANGE;
        if (distSqr < minRange * minRange || distSqr > MISSILE_MAX_RANGE * MISSILE_MAX_RANGE) {
            return false;
        }
        Vec3 horizDelta = new Vec3(candidate.getX() - this.getX(), 0.0D, candidate.getZ() - this.getZ());
        if (horizDelta.lengthSqr() > 1.0E-4D) {
            if (podFwd.dot(horizDelta.normalize()) < MISSILE_SECTOR_COS_HALF) {
                return false;
            }
        }
        return this.canMissileEngageTarget(serverLevel, apexPos, candidate);
    }

    public List<LivingEntity> scanMissileTargetPool(ServerLevel serverLevel) {
        Vec3 podFwd = Vec3.directionFromRotation(0.0F, this.yBodyRot).normalize();
        Vec3 apexPos = this.getMissileApexPos();
        Faction myFaction = this.getFaction();
        AABB box = this.getBoundingBox().inflate(
                MISSILE_MAX_RANGE + AoETargetingHelper.NON_HEAVY_CLUSTER_RADIUS,
                28.0D + AoETargetingHelper.NON_HEAVY_CLUSTER_RADIUS,
                MISSILE_MAX_RANGE + AoETargetingHelper.NON_HEAVY_CLUSTER_RADIUS
        );
        List<LivingEntity> allHostiles = serverLevel.getEntitiesOfClass(
                LivingEntity.class,
                box,
                candidate -> AoETargetingHelper.isCountableHostileUnit(this, myFaction, candidate, false)
        );
        List<LivingEntity> qualifiedCandidates = new ArrayList<>();
        Map<Integer, Double> scores = new HashMap<>();
        for (LivingEntity candidate : allHostiles) {
            if (!this.isValidMissileCandidate(serverLevel, podFwd, apexPos, candidate)) {
                continue;
            }
            int denseClusterCount = AoETargetingHelper.countHostileUnitsInRadius(
                    candidate,
                    allHostiles,
                    AoETargetingHelper.NON_HEAVY_CLUSTER_RADIUS_SQR
            );
            if (!AoETargetingHelper.isQualifiedAoETarget(candidate, denseClusterCount)) {
                continue;
            }
            qualifiedCandidates.add(candidate);
            scores.put(candidate.getId(), this.computeMissileThreatScore(candidate, denseClusterCount));
        }
        qualifiedCandidates.sort(
                Comparator.comparingDouble((LivingEntity e) -> scores.getOrDefault(e.getId(), 0.0D)).reversed()
        );
        return qualifiedCandidates;
    }

    private double computeMissileThreatScore(LivingEntity target, int denseClusterCount) {
        double dist = Math.sqrt(this.distanceToSqr(target));
        double baseScore;
        if (UnitTagHelper.hasTag(target, UnitTag.MASSIVE)) {
            baseScore = 125.0D;
        } else if (UnitTagHelper.isStructure(target)) {
            baseScore = 115.0D;
        } else if (UnitTagHelper.hasTag(target, UnitTag.ARMORED)) {
            baseScore = 100.0D;
        } else if (UnitTagHelper.isAir(target)) {
            baseScore = 75.0D;
        } else if (UnitTagHelper.isActivelyShielded(target)) {
            baseScore = 38.0D;
        } else {
            baseScore = 20.0D;
        }
        int denseNeighbors = Math.max(0, denseClusterCount - 1);
        return baseScore + target.getMaxHealth() * 0.35D + denseNeighbors * 12.0D - dist * 0.25D;
    }

    public boolean meetsMissileActivationThreshold(List<LivingEntity> pool) {
        return !pool.isEmpty();
    }

    public int[] allocateSixSalvoTargets(List<LivingEntity> sortedPool) {
        int[] allocatedIds = new int[MISSILE_SALVO_SIZE];
        if (sortedPool.isEmpty()) {
            return allocatedIds;
        }
        int cursor = 0;

        for (LivingEntity candidate : sortedPool) {
            if (cursor >= MISSILE_SALVO_SIZE) {
                break;
            }
            if (isHeavyTarget(candidate)) {
                int quota = (UnitTagHelper.hasTag(candidate, UnitTag.MASSIVE) || candidate.getMaxHealth() >= 120.0F) ? 3 : 2;
                for (int q = 0; q < quota && cursor < MISSILE_SALVO_SIZE; q++) {
                    allocatedIds[cursor++] = candidate.getId();
                }
            }
        }

        for (LivingEntity candidate : sortedPool) {
            if (cursor >= MISSILE_SALVO_SIZE) {
                break;
            }
            if (!isHeavyTarget(candidate)) {
                allocatedIds[cursor++] = candidate.getId();
            }
        }

        List<LivingEntity> fallback = new ArrayList<>();
        for (LivingEntity candidate : sortedPool) {
            if (isHeavyTarget(candidate)) {
                fallback.add(candidate);
            }
        }
        if (fallback.isEmpty()) {
            fallback.addAll(sortedPool);
        }
        int rr = 0;
        while (cursor < MISSILE_SALVO_SIZE) {
            allocatedIds[cursor++] = fallback.get(rr % fallback.size()).getId();
            rr++;
        }
        return allocatedIds;
    }

    @Nullable
    public LivingEntity findNearbyFrontMeleeTarget(ServerLevel serverLevel) {
        AABB box = this.getBoundingBox().inflate(MELEE_AOE_RANGE, 1.5D, MELEE_AOE_RANGE);
        List<LivingEntity> candidates = serverLevel.getEntitiesOfClass(LivingEntity.class, box, candidate ->
                candidate != this
                        && candidate.isAlive()
                        && !candidate.isSpectator()
                        && this.getFaction().isHostileTo(IFactionUnit.resolveFaction(candidate))
                        && this.distanceToSqr(candidate) <= 4.2D * 4.2D
                        && CombatFacingGuard.isFacingTarget(this, candidate, 45.0F)
        );
        return candidates.stream()
                .min(Comparator.comparingDouble(this::distanceToSqr))
                .orElse(null);
    }

    private void launchSalvoMissile(ServerLevel serverLevel, LivingEntity target, int tubeIdx) {
        float bodyYaw = this.yBodyRot;
        Vec3 fwd = Vec3.directionFromRotation(0.0F, bodyYaw).normalize();
        Vec3 right = new Vec3(-fwd.z, 0.0D, fwd.x).normalize();

        Vec3 podDir = Vec3.directionFromRotation(-38.0F, bodyYaw).normalize();
        Vec3 podPivot = this.getMissilePodPivotPos();

        int col = tubeIdx % 3;
        int row = (tubeIdx / 3) % 2;
        double sideOff = (col - 1) * 0.175D;
        double rowOff = row * 0.16D;

        Vec3 launchPos = podPivot
                .add(podDir.scale(0.50D))
                .add(right.scale(sideOff))
                .add(0.0D, rowOff, 0.0D);

        double lateralFan = (col - 1) * 0.13D;
        Vec3 initialDir = podDir.add(right.scale(lateralFan)).normalize();

        int boostTicks = 7 + (tubeIdx % 3);
        GuidedMissileEntity missile = new GuidedMissileEntity(
                serverLevel,
                this,
                launchPos,
                initialDir,
                target,
                ShellStats.HEAVY_MECH_MISSILE,
                boostTicks
        );
        serverLevel.addFreshEntity(missile);

        serverLevel.sendParticles(ModParticles.MUZZLE_FLASH.get(), launchPos.x, launchPos.y, launchPos.z, 2, 0.06D, 0.06D, 0.06D, 0.02D);
        Vec3 backblast = podPivot.add(podDir.scale(-0.55D));
        serverLevel.sendParticles(ModParticles.VOXEL_SMOKE.get(), backblast.x, backblast.y, backblast.z, 6, 0.16D, 0.14D, 0.16D, 0.06D);

        serverLevel.playSound(null, launchPos.x, launchPos.y, launchPos.z,
                SoundEvents.FIREWORK_ROCKET_LAUNCH, SoundSource.HOSTILE, 1.35F, 0.78F + this.random.nextFloat() * 0.16F);
        serverLevel.playSound(null, launchPos.x, launchPos.y, launchPos.z,
                SoundEvents.BLAZE_SHOOT, SoundSource.HOSTILE, 0.95F, 0.65F + this.random.nextFloat() * 0.12F);
    }

    private void fireShoulderHowitzer(ServerLevel serverLevel) {
        Vec3 pivot = this.getShoulderWeaponPivotPos(MechWeaponKind.SHOULDER_HOWITZER);
        Vec3 aimDir = this.getShoulderAimDirection();
        Vec3 muzzle = pivot.add(aimDir.scale(1.125D));

        BaseShellEntity shell = new BaseShellEntity(
                serverLevel,
                this,
                muzzle,
                aimDir,
                ShellStats.MECH_SHOULDER_HOWITZER_SHELL
        );
        serverLevel.addFreshEntity(shell);
        this.entityData.set(DATA_SHOULDER_FIRE_SEQ, this.entityData.get(DATA_SHOULDER_FIRE_SEQ) + 1);

        serverLevel.sendParticles(ModParticles.MUZZLE_FLASH.get(), muzzle.x, muzzle.y, muzzle.z, 3, 0.14D, 0.14D, 0.14D, 0.04D);
        serverLevel.sendParticles(ModParticles.VOXEL_SMOKE.get(), muzzle.x, muzzle.y, muzzle.z, 10, 0.24D, 0.20D, 0.24D, 0.06D);
        serverLevel.playSound(null, muzzle.x, muzzle.y, muzzle.z,
                SoundEvents.GENERIC_EXPLODE.value(), SoundSource.HOSTILE, 1.9F, 0.78F + this.random.nextFloat() * 0.12F);
        serverLevel.playSound(null, muzzle.x, muzzle.y, muzzle.z,
                SoundEvents.FIREWORK_ROCKET_LARGE_BLAST, SoundSource.HOSTILE, 1.35F, 0.62F + this.random.nextFloat() * 0.10F);
    }

    private void fireShoulderAntiMateriel(ServerLevel serverLevel) {
        Vec3 pivot = this.getShoulderWeaponPivotPos(MechWeaponKind.SHOULDER_ANTI_MATERIEL);
        Vec3 aimDir = this.getShoulderAimDirection();
        Vec3 muzzle = pivot.add(aimDir.scale(1.5625D));

        RaycastHelper.fireHitscan(
                serverLevel,
                this,
                muzzle,
                aimDir,
                ShellStats.MECH_ANTI_MATERIEL_ROUND,
                1,
                true
        );
        this.entityData.set(DATA_SHOULDER_FIRE_SEQ, this.entityData.get(DATA_SHOULDER_FIRE_SEQ) + 1);

        serverLevel.sendParticles(ModParticles.MUZZLE_FLASH.get(), muzzle.x, muzzle.y, muzzle.z, 3, 0.10D, 0.10D, 0.10D, 0.03D);
        serverLevel.sendParticles(ModParticles.VOXEL_SMOKE.get(), muzzle.x, muzzle.y, muzzle.z, 6, 0.14D, 0.12D, 0.14D, 0.04D);
        serverLevel.playSound(null, muzzle.x, muzzle.y, muzzle.z,
                SoundEvents.GENERIC_EXPLODE.value(), SoundSource.HOSTILE, 1.65F, 1.65F + this.random.nextFloat() * 0.12F);
        serverLevel.playSound(null, muzzle.x, muzzle.y, muzzle.z,
                SoundEvents.FIREWORK_ROCKET_LARGE_BLAST, SoundSource.HOSTILE, 1.4F, 1.35F + this.random.nextFloat() * 0.10F);
    }

    private void executeFanMeleeSlam(ServerLevel serverLevel, boolean useLeftArm) {
        this.serverMeleeAnimTicks = 14;
        serverLevel.broadcastEntityEvent(this, useLeftArm ? (byte) 61 : (byte) 62);
        this.triggerAnim("melee_controller", useLeftArm ? "melee_slam_left" : "melee_slam_right");

        Vec3 mechPos = this.position();
        Vec3 fwd = Vec3.directionFromRotation(0.0F, this.yBodyRot).normalize();
        float damage = (float) (12.0F * ModServerConfig.GLOBAL_DAMAGE_MULTIPLIER.get());
        boolean allowFriendlyFire = ModServerConfig.ALLOW_FRIENDLY_FIRE.get();
        Faction myFaction = this.getFaction();

        AABB scanBox = this.getBoundingBox().inflate(MELEE_AOE_RANGE, 1.5D, MELEE_AOE_RANGE);
        List<LivingEntity> candidates = serverLevel.getEntitiesOfClass(LivingEntity.class, scanBox,
                e -> e != this && e.isAlive() && !e.isSpectator());

        for (LivingEntity enemy : candidates) {
            if (!allowFriendlyFire && myFaction.isAlliedTo(IFactionUnit.resolveFaction(enemy))) {
                continue;
            }
            Vec3 delta = new Vec3(enemy.getX() - mechPos.x, 0.0D, enemy.getZ() - mechPos.z);
            double horizDist = delta.length();
            if (horizDist > MELEE_AOE_RANGE) {
                continue;
            }
            Vec3 toEnemy = horizDist > 1.0E-4D ? delta.scale(1.0D / horizDist) : fwd;
            if (horizDist <= 1.2D || fwd.dot(toEnemy) >= MELEE_CONE_COS_HALF) {
                enemy.hurt(this.damageSources().mobAttack(this), damage);
                com.villagerwarfare.combat.ControlTenacityHelper.applyControlledImpulse(
                        enemy, toEnemy.x * 0.85D, 0.42D, toEnemy.z * 0.85D);
            }
        }

        for (int step = -5; step <= 5; step++) {
            float angleDeg = this.yBodyRot + step * 12.0F;
            Vec3 ray = Vec3.directionFromRotation(0.0F, angleDeg).normalize();
            Vec3 fxPos = mechPos.add(ray.scale(2.1D)).add(0.0D, 0.55D, 0.0D);
            serverLevel.sendParticles(ModParticles.VOXEL_DEBRIS.get(), fxPos.x, fxPos.y, fxPos.z, 2, 0.12D, 0.08D, 0.12D, 0.14D);
            if (step % 2 == 0) {
                serverLevel.sendParticles(ModParticles.VOXEL_SMOKE.get(), fxPos.x, fxPos.y, fxPos.z, 1, 0.08D, 0.06D, 0.08D, 0.05D);
            }
        }

        serverLevel.playSound(null, mechPos.x, mechPos.y + 1.5D, mechPos.z,
                SoundEvents.IRON_GOLEM_ATTACK, SoundSource.HOSTILE, 1.45F, 0.80F);
        serverLevel.playSound(null, mechPos.x, mechPos.y + 0.5D, mechPos.z,
                SoundEvents.ANVIL_LAND, SoundSource.HOSTILE, 0.65F, 0.72F);
    }

    public static boolean isHeavyChainfistBiteTarget(LivingEntity entity) {
        return UnitTagHelper.hasTag(entity, UnitTag.ARMORED)
                && entity.getMaxHealth() >= CHAINFIST_HEAVY_BITE_MIN_MAX_HP;
    }

    private void spawnChainfistWristSteam(ServerLevel serverLevel, ArmRuntime arm, boolean playVentSound) {
        Vec3 fwd = Vec3.directionFromRotation(0.0F, this.yBodyRot).normalize();
        Vec3 right = new Vec3(-fwd.z, 0.0D, fwd.x).normalize();
        Vec3 valvePos = this.position()
                .add(right.scale(arm.sideSign * 0.91D))
                .add(0.0D, 2.05D, 0.0D)
                .add(fwd.scale(0.40D));

        Vec3 jetOut = right.scale(arm.sideSign * 0.65D).add(0.0D, 0.72D, 0.0D).add(fwd.scale(-0.25D)).normalize();
        Vec3 jetSide = right.scale(arm.sideSign * 0.85D).add(0.0D, 0.38D, 0.0D).add(fwd.scale(0.30D)).normalize();
        serverLevel.sendParticles(ParticleTypes.CLOUD, valvePos.x, valvePos.y, valvePos.z,
                0, jetOut.x, jetOut.y, jetOut.z, 0.28D);
        serverLevel.sendParticles(ParticleTypes.CLOUD, valvePos.x, valvePos.y, valvePos.z,
                0, jetSide.x, jetSide.y, jetSide.z, 0.24D);
        serverLevel.sendParticles(ParticleTypes.CLOUD, valvePos.x, valvePos.y, valvePos.z,
                3, 0.09D, 0.09D, 0.09D, 0.04D);

        if (playVentSound) {
            serverLevel.playSound(null, valvePos.x, valvePos.y, valvePos.z,
                    SoundEvents.FIRE_EXTINGUISH, SoundSource.HOSTILE, 0.42F, 1.75F + this.random.nextFloat() * 0.12F);
            serverLevel.playSound(null, valvePos.x, valvePos.y, valvePos.z,
                    SoundEvents.PISTON_EXTEND, SoundSource.HOSTILE, 0.50F, 1.38F);
        }
    }

    private void spawnDiagonalSlashParticles(ServerLevel serverLevel, int sideSign, float uStart, float uEnd) {
        Vec3 mechPos = this.position();
        Vec3 fwd = Vec3.directionFromRotation(0.0F, this.yBodyRot).normalize();
        Vec3 right = new Vec3(-fwd.z, 0.0D, fwd.x).normalize();
        int steps = 9;
        for (int i = 0; i <= steps; i++) {
            float u = Mth.lerp(i / (float) steps, uStart, uEnd);
            double lateral = sideSign * (2.45D - 3.45D * u);
            double vertical = 2.60D - 1.85D * u;
            double forwardReach = 1.35D + 1.25D * Math.sin(u * Math.PI);
            Vec3 fxPos = mechPos
                    .add(right.scale(lateral))
                    .add(0.0D, vertical, 0.0D)
                    .add(fwd.scale(forwardReach));
            serverLevel.sendParticles(ModParticles.VOXEL_DEBRIS.get(), fxPos.x, fxPos.y, fxPos.z,
                    2, 0.12D, 0.12D, 0.12D, 0.16D);
            serverLevel.sendParticles(ParticleTypes.ELECTRIC_SPARK, fxPos.x, fxPos.y, fxPos.z,
                    2, 0.12D, 0.12D, 0.12D, 0.14D);
            if (i % 2 == 0) {
                serverLevel.sendParticles(ParticleTypes.CRIT, fxPos.x, fxPos.y, fxPos.z,
                        1, 0.08D, 0.08D, 0.08D, 0.10D);
            }
        }
    }

    private void executeChainfistCleaveImpact(
            ServerLevel serverLevel,
            ArmRuntime arm,
            List<LivingEntity> victims,
            @Nullable LivingEntity primaryTarget
    ) {
        double globalScale = ModServerConfig.GLOBAL_DAMAGE_MULTIPLIER.get();
        DamageSource source = ModDamageTypes.source(serverLevel, ModDamageTypes.MECH_CHAINSAW, this, this);
        Vec3 mechPos = this.position();
        Vec3 fwd = Vec3.directionFromRotation(0.0F, this.yBodyRot).normalize();

        LivingEntity bestHeavySurvivor = null;
        double bestHeavyScore = -Double.MAX_VALUE;

        for (LivingEntity victim : victims) {
            float dmg = (float) (CHAINFIST_SWEEP_DAMAGE
                    * globalScale
                    * MechWeaponKind.CHAINFIST_DAMAGE_PROFILE.computeMultiplier(victim));
            boolean hurt = victim.hurt(source, dmg);
            boolean isHeavyTarget = isHeavyChainfistBiteTarget(victim);

            if (isHeavyTarget && victim.isAlive()) {
                double score = (victim == primaryTarget ? 1000.0D : 0.0D)
                        + (UnitTagHelper.hasTag(victim, UnitTag.MASSIVE) ? 100.0D : 0.0D)
                        + victim.getMaxHealth()
                        - Math.sqrt(this.distanceToSqr(victim)) * 5.0D;
                if (score > bestHeavyScore) {
                    bestHeavyScore = score;
                    bestHeavySurvivor = victim;
                }
            } else if (hurt && victim.isAlive()) {
                Vec3 delta = new Vec3(victim.getX() - mechPos.x, 0.0D, victim.getZ() - mechPos.z);
                double len = delta.length();
                Vec3 toEnemy = len > 1.0E-4D ? delta.scale(1.0D / len) : fwd;
                // Horizontal-only knockback (dy = 0) + biological bleed on non-heavy cleave victims
                ControlTenacityHelper.applyControlledImpulse(victim, toEnemy.x * 0.92D, 0.0D, toEnemy.z * 0.92D);
                BleedingMobEffect.applyBleed(victim);
            }
        }

        if (bestHeavySurvivor != null) {
            this.spawnDiagonalSlashParticles(serverLevel, arm.sideSign, 0.05F, 0.56F);
            if (this.getTarget() != bestHeavySurvivor && this.getSensing().hasLineOfSight(bestHeavySurvivor)) {
                this.setTarget(bestHeavySurvivor);
            }
            serverLevel.playSound(null, mechPos.x, mechPos.y + 1.5D, mechPos.z,
                    ModSounds.HEAVY_MECH_CHAINFIST_BITE.get(), SoundSource.HOSTILE,
                    1.25F, 0.97F + this.random.nextFloat() * 0.06F);
            arm.sawTargetId = bestHeavySurvivor.getId();
            this.entityData.set(arm.sawTargetIdAcc, bestHeavySurvivor.getId());
            arm.sawHitCount = 0;
            arm.sawRamp = 1.0F;
            arm.chainCleaveTicks = 0;
            arm.meleeCooldownTicks = CHAINFIST_INTERVAL_TICKS;
            arm.soundCooldown = 14;
            this.entityData.set(arm.chainStateAcc, CHAIN_STATE_SAWING);
            this.entityData.set(arm.chainRampAcc, 1.0F);
            arm.setActiveFiring(this.entityData, true, true);
        } else {
            this.spawnDiagonalSlashParticles(serverLevel, arm.sideSign, 0.05F, 0.96F);
            serverLevel.playSound(null, mechPos.x, mechPos.y + 1.5D, mechPos.z,
                    ModSounds.HEAVY_MECH_CHAINFIST_SWEEP.get(), SoundSource.HOSTILE,
                    1.15F, 0.95F + this.random.nextFloat() * 0.10F);
            arm.sawTargetId = -1;
            this.entityData.set(arm.sawTargetIdAcc, -1);
            arm.sawHitCount = 0;
            arm.sawRamp = 1.0F;
            this.entityData.set(arm.chainRampAcc, 1.0F);
            arm.setActiveFiring(this.entityData, true, false);
        }
    }

    private void executeChainfistSawTick(
            ServerLevel serverLevel,
            ArmRuntime arm,
            LivingEntity target,
            float ramp,
            boolean shredArmor
    ) {
        float dmg = (float) (CHAINFIST_SAW_BASE_DAMAGE
                * ramp
                * ModServerConfig.GLOBAL_DAMAGE_MULTIPLIER.get()
                * MechWeaponKind.CHAINFIST_DAMAGE_PROFILE.computeMultiplier(target));
        DamageSource source = ModDamageTypes.source(serverLevel, ModDamageTypes.MECH_CHAINSAW, this, this);
        boolean hurt = target.hurt(source, dmg);

        Vec3 hitPos = target.getBoundingBox().getCenter();
        if (shredArmor) {
            boolean shredded = ArmorShredHelper.applyPermanentArmorShred(target, 1.0D);
            if (shredded) {
                serverLevel.sendParticles(ParticleTypes.ELECTRIC_SPARK, hitPos.x, hitPos.y, hitPos.z,
                        8, 0.25D, 0.28D, 0.25D, 0.18D);
                serverLevel.playSound(null, hitPos.x, hitPos.y, hitPos.z,
                        SoundEvents.ANVIL_LAND, SoundSource.HOSTILE, 0.42F, 1.45F);
            }
        }
        if (hurt) {
            int sparkCount = Math.min(8, 2 + (int) ((ramp - 1.0F) * 3.0F));
            serverLevel.sendParticles(ModParticles.VOXEL_DEBRIS.get(), hitPos.x, hitPos.y, hitPos.z,
                    3, 0.18D, 0.18D, 0.18D, 0.14D);
            serverLevel.sendParticles(ParticleTypes.ELECTRIC_SPARK, hitPos.x, hitPos.y, hitPos.z,
                    sparkCount, 0.18D, 0.18D, 0.18D, 0.14D);
            if (ramp >= 1.8F) {
                serverLevel.sendParticles(ParticleTypes.CRIT, hitPos.x, hitPos.y, hitPos.z,
                        3, 0.16D, 0.16D, 0.16D, 0.12D);
            }
        }
    }

    private void executeSeismicHammerSlam(ServerLevel serverLevel, ArmRuntime arm, LivingEntity primaryVictim) {
        boolean useLeftArm = arm.sideSign < 0;
        this.serverMeleeAnimTicks = 14;
        serverLevel.broadcastEntityEvent(this, useLeftArm ? (byte) 61 : (byte) 62);
        this.triggerAnim("melee_controller", useLeftArm ? "melee_slam_left" : "melee_slam_right");
        this.entityData.set(arm.fireSeqAcc, this.entityData.get(arm.fireSeqAcc) + 1);

        double globalScale = ModServerConfig.GLOBAL_DAMAGE_MULTIPLIER.get();
        DamageSource source = ModDamageTypes.source(serverLevel, ModDamageTypes.SEISMIC_SLAM, this, this);
        Vec3 impactCenter = primaryVictim.position();

        float directDmg = (float) (SEISMIC_HAMMER_DAMAGE
                * globalScale
                * MechWeaponKind.SEISMIC_HAMMER_DAMAGE_PROFILE.computeMultiplier(primaryVictim));
        boolean directHurt = primaryVictim.hurt(source, directDmg);
        if (directHurt) {
            Vec3 away = primaryVictim.position().subtract(this.position());
            Vec3 horiz = new Vec3(away.x, 0.0D, away.z);
            Vec3 dir = horiz.lengthSqr() > 1.0E-4D
                    ? horiz.normalize()
                    : Vec3.directionFromRotation(0.0F, this.yBodyRot).normalize();
            ControlTenacityHelper.applyControlledImpulse(primaryVictim, dir.x * 1.15D, 0.56D, dir.z * 1.15D);
        }

        boolean allowFriendlyFire = ModServerConfig.ALLOW_FRIENDLY_FIRE.get();
        Faction myFaction = this.getFaction();
        AABB shockBox = new AABB(impactCenter, impactCenter).inflate(SEISMIC_SHOCKWAVE_RADIUS);
        List<LivingEntity> nearby = serverLevel.getEntitiesOfClass(
                LivingEntity.class,
                shockBox,
                e -> e != this && e != primaryVictim && e.isAlive() && !e.isSpectator()
        );
        for (LivingEntity splashVictim : nearby) {
            if (!allowFriendlyFire && myFaction.isAlliedTo(IFactionUnit.resolveFaction(splashVictim))) {
                continue;
            }
            double d = impactCenter.distanceTo(splashVictim.position());
            if (d > SEISMIC_SHOCKWAVE_RADIUS) {
                continue;
            }
            double falloff = Math.max(0.45D, 1.0D - (d / SEISMIC_SHOCKWAVE_RADIUS));
            float splashDmg = (float) (SEISMIC_HAMMER_DAMAGE * 0.72D * falloff
                    * globalScale
                    * MechWeaponKind.SEISMIC_HAMMER_DAMAGE_PROFILE.computeMultiplier(splashVictim));
            if (splashVictim.hurt(source, splashDmg)) {
                Vec3 out = splashVictim.position().subtract(impactCenter);
                Vec3 horizOut = new Vec3(out.x, 0.0D, out.z);
                Vec3 pushDir = horizOut.lengthSqr() > 1.0E-4D
                        ? horizOut.normalize()
                        : Vec3.directionFromRotation(0.0F, this.yBodyRot).normalize();
                ControlTenacityHelper.applyControlledImpulse(
                        splashVictim,
                        pushDir.x * 1.05D * falloff,
                        0.48D * falloff,
                        pushDir.z * 1.05D * falloff
                );
            }
        }

        serverLevel.sendParticles(ParticleTypes.EXPLOSION, impactCenter.x, impactCenter.y + 0.35D, impactCenter.z,
                1, 0.0D, 0.0D, 0.0D, 0.0D);
        for (int step = 0; step < 16; step++) {
            double ang = (Math.PI * 2.0D * step) / 16.0D;
            Vec3 ringPos = impactCenter.add(Math.cos(ang) * 2.4D, 0.25D, Math.sin(ang) * 2.4D);
            serverLevel.sendParticles(ModParticles.VOXEL_DEBRIS.get(), ringPos.x, ringPos.y, ringPos.z,
                    2, 0.18D, 0.08D, 0.18D, 0.18D);
            if (step % 2 == 0) {
                serverLevel.sendParticles(ModParticles.VOXEL_SMOKE.get(), ringPos.x, ringPos.y, ringPos.z,
                        1, 0.12D, 0.06D, 0.12D, 0.06D);
            }
        }

        serverLevel.playSound(null, impactCenter.x, impactCenter.y + 0.5D, impactCenter.z,
                SoundEvents.GENERIC_EXPLODE.value(), SoundSource.HOSTILE, 1.45F, 0.72F);
        serverLevel.playSound(null, impactCenter.x, impactCenter.y + 0.5D, impactCenter.z,
                SoundEvents.ANVIL_LAND, SoundSource.HOSTILE, 0.95F, 0.62F);
    }

    private void executePileBunkerThrust(ServerLevel serverLevel, ArmRuntime arm, LivingEntity victim) {
        this.entityData.set(arm.fireSeqAcc, this.entityData.get(arm.fireSeqAcc) + 1);
        float dmg = (float) (PILE_BUNKER_DAMAGE
                * ModServerConfig.GLOBAL_DAMAGE_MULTIPLIER.get()
                * MechWeaponKind.PILE_BUNKER_DAMAGE_PROFILE.computeMultiplier(victim));
        DamageSource source = ModDamageTypes.source(serverLevel, ModDamageTypes.MECH_PILE_BUNKER, this, this);
        boolean hurt = victim.hurt(source, dmg);

        Vec3 hitPos = victim.getBoundingBox().getCenter();
        if (hurt) {
            Vec3 away = victim.position().subtract(this.position());
            Vec3 horiz = new Vec3(away.x, 0.0D, away.z);
            Vec3 dir = horiz.lengthSqr() > 1.0E-4D
                    ? horiz.normalize()
                    : Vec3.directionFromRotation(0.0F, this.yBodyRot).normalize();
            ControlTenacityHelper.applyControlledImpulse(victim, dir.x * 0.95D, 0.30D, dir.z * 0.95D);
        }

        serverLevel.sendParticles(ParticleTypes.CRIT, hitPos.x, hitPos.y, hitPos.z,
                10, 0.20D, 0.20D, 0.20D, 0.16D);
        serverLevel.sendParticles(ParticleTypes.ELECTRIC_SPARK, hitPos.x, hitPos.y, hitPos.z,
                8, 0.18D, 0.18D, 0.18D, 0.14D);
        serverLevel.sendParticles(ModParticles.VOXEL_DEBRIS.get(), hitPos.x, hitPos.y, hitPos.z,
                6, 0.18D, 0.18D, 0.18D, 0.18D);
        serverLevel.playSound(null, hitPos.x, hitPos.y, hitPos.z,
                SoundEvents.ANVIL_LAND, SoundSource.HOSTILE, 1.35F, 1.18F);
        serverLevel.playSound(null, hitPos.x, hitPos.y, hitPos.z,
                SoundEvents.PISTON_EXTEND, SoundSource.HOSTILE, 1.10F, 1.55F);
        serverLevel.playSound(null, hitPos.x, hitPos.y, hitPos.z,
                SoundEvents.GENERIC_EXPLODE.value(), SoundSource.HOSTILE, 0.85F, 1.42F);
    }

    @Override
    public void handleEntityEvent(byte id) {
        if (id == 61) {
            this.clientLeftMeleeTicks = 14;
            return;
        }
        if (id == 62) {
            this.clientRightMeleeTicks = 14;
            return;
        }
        super.handleEntityEvent(id);
    }

    @Override
    public AABB getBoundingBoxForCulling() {
        double pad = this.getShoulderWeapon() == MechWeaponKind.SHOULDER_SHIELD_GENERATOR
                ? ShieldFieldHelper.SHIELD_RADIUS + 0.5D
                : 1.8D;
        return this.getBoundingBox().inflate(pad);
    }

    @Override
    public boolean removeWhenFarAway(double distanceToClosestPlayer) {
        return false;
    }

    @Override
    public void die(DamageSource damageSource) {
        this.entityData.set(DATA_COMBAT_TARGET_LOCKED, false);
        super.die(damageSource);
        if (!this.level().isClientSide && !this.destructionTriggered && this.level() instanceof ServerLevel serverLevel) {
            this.triggerMechanicalDestruction(serverLevel);
        }
    }

    @Override
    protected void tickDeath() {
        if (!this.level().isClientSide && !this.isRemoved()) {
            if (!this.destructionTriggered && this.level() instanceof ServerLevel serverLevel) {
                this.triggerMechanicalDestruction(serverLevel);
            }
            this.remove(Entity.RemovalReason.KILLED);
        }
    }

    private void triggerMechanicalDestruction(ServerLevel serverLevel) {
        this.destructionTriggered = true;
        this.clearModificationLock();

        // Probabilistic battle-loss salvage drops: clear each slot BEFORE rolling/spawning to prevent dupes
        double salvageChance = ModServerConfig.MECH_WEAPON_SALVAGE_CHANCE.get();
        this.syncingInventory = true;
        try {
            for (int slot = 0; slot < WEAPON_SLOT_COUNT; slot++) {
                ItemStack installed = this.weaponInventory.getItem(slot);
                this.weaponInventory.setItem(slot, ItemStack.EMPTY);
                if (installed.isEmpty()) {
                    continue;
                }
                if (serverLevel.random.nextDouble() < salvageChance) {
                    ItemEntity drop = new ItemEntity(
                            serverLevel,
                            this.getX() + (serverLevel.random.nextDouble() - 0.5D) * 0.9D,
                            this.getY() + 1.4D,
                            this.getZ() + (serverLevel.random.nextDouble() - 0.5D) * 0.9D,
                            installed.copy()
                    );
                    drop.setDeltaMovement(
                            (serverLevel.random.nextDouble() - 0.5D) * 0.28D,
                            0.25D + serverLevel.random.nextDouble() * 0.18D,
                            (serverLevel.random.nextDouble() - 0.5D) * 0.28D
                    );
                    serverLevel.addFreshEntity(drop);
                } else {
                    serverLevel.sendParticles(ParticleTypes.FLAME, this.getX(), this.getY() + 1.5D, this.getZ(),
                            6, 0.35D, 0.35D, 0.35D, 0.08D);
                    serverLevel.sendParticles(ModParticles.VOXEL_DEBRIS.get(), this.getX(), this.getY() + 1.5D, this.getZ(),
                            6, 0.35D, 0.35D, 0.35D, 0.16D);
                }
            }
        } finally {
            this.syncingInventory = false;
        }
        this.entityData.set(DATA_RIGHT_ARM_WEAPON, MechWeaponKind.NONE.id());
        this.entityData.set(DATA_LEFT_ARM_WEAPON, MechWeaponKind.NONE.id());
        this.entityData.set(DATA_SHOULDER_WEAPON, MechWeaponKind.NONE.id());

        MachineDestructionHelper.triggerCollapse(
                serverLevel,
                this,
                this.yBodyRot,
                0.0F,
                S2CMachineDestructionPayload.PROFILE_HEAVY_MECH,
                1.55F
        );
    }

    @Override
    protected void playStepSound(BlockPos pos, BlockState state) {
        this.playSound(SoundEvents.IRON_GOLEM_STEP, 0.95F, 0.72F + this.random.nextFloat() * 0.08F);
    }

    @Override
    protected SoundEvent getHurtSound(DamageSource damageSource) {
        return SoundEvents.IRON_GOLEM_HURT;
    }

    @Nullable
    @Override
    protected SoundEvent getDeathSound() {
        return null;
    }

    @Override
    public Faction getFaction() {
        int id = this.entityData.get(DATA_FACTION);
        Faction[] values = Faction.values();
        return id >= 0 && id < values.length ? values[id] : Faction.EMERALD;
    }

    @Override
    public void setFaction(Faction faction) {
        this.entityData.set(DATA_FACTION, faction.id());
    }

    @Override
    public void addAdditionalSaveData(CompoundTag compound) {
        super.addAdditionalSaveData(compound);
        compound.putInt("Faction", this.getFaction().id());
        compound.putFloat("RightHeat", this.rightArm.heat);
        compound.putBoolean("RightOverheated", this.rightArm.overheated);
        compound.putFloat("LeftHeat", this.leftArm.heat);
        compound.putBoolean("LeftOverheated", this.leftArm.overheated);

        ListTag weaponList = new ListTag();
        for (int slot = 0; slot < WEAPON_SLOT_COUNT; slot++) {
            ItemStack stack = this.weaponInventory.getItem(slot);
            if (!stack.isEmpty()) {
                CompoundTag entry = new CompoundTag();
                entry.putByte("Slot", (byte) slot);
                entry.put("Item", stack.save(this.registryAccess()));
                weaponList.add(entry);
            }
        }
        compound.put("MechWeapons", weaponList);
    }

    @Override
    public void readAdditionalSaveData(CompoundTag compound) {
        super.readAdditionalSaveData(compound);
        if (compound.contains("Faction")) {
            int id = compound.getInt("Faction");
            Faction[] values = Faction.values();
            this.setFaction(id >= 0 && id < values.length ? values[id] : Faction.EMERALD);
        }

        this.rightArm.heat = Mth.clamp(compound.getFloat("RightHeat"), 0.0F, 100.0F);
        this.rightArm.overheated = compound.getBoolean("RightOverheated");
        this.leftArm.heat = Mth.clamp(compound.getFloat("LeftHeat"), 0.0F, 100.0F);
        this.leftArm.overheated = compound.getBoolean("LeftOverheated");
        this.entityData.set(DATA_RIGHT_HEAT, this.rightArm.heat);
        this.entityData.set(DATA_RIGHT_OVERHEATED, this.rightArm.overheated);
        this.entityData.set(DATA_LEFT_HEAT, this.leftArm.heat);
        this.entityData.set(DATA_LEFT_OVERHEATED, this.leftArm.overheated);

        this.syncingInventory = true;
        try {
            for (int slot = 0; slot < WEAPON_SLOT_COUNT; slot++) {
                this.weaponInventory.setItem(slot, ItemStack.EMPTY);
            }
            if (compound.contains("MechWeapons", Tag.TAG_LIST)) {
                ListTag weaponList = compound.getList("MechWeapons", Tag.TAG_COMPOUND);
                for (int i = 0; i < weaponList.size(); i++) {
                    CompoundTag entry = weaponList.getCompound(i);
                    int slot = entry.getByte("Slot") & 0xFF;
                    if (slot < 0 || slot >= WEAPON_SLOT_COUNT || !entry.contains("Item", Tag.TAG_COMPOUND)) {
                        continue;
                    }
                    ItemStack parsed = ItemStack.parseOptional(this.registryAccess(), entry.getCompound("Item"));
                    if (parsed.getItem() instanceof MechWeaponItem weaponItem) {
                        MechSlotType expected = slot == SLOT_LEFT_SHOULDER ? MechSlotType.SHOULDER_WEAPON : MechSlotType.ARM_WEAPON;
                        if (weaponItem.getSlotType() == expected) {
                            this.weaponInventory.setItem(slot, parsed);
                        }
                    }
                }
            }
        } finally {
            this.syncingInventory = false;
        }
        this.entityData.set(DATA_RIGHT_ARM_WEAPON, sanitizeSlotKind(this.weaponInventory.getItem(SLOT_RIGHT_ARM), MechSlotType.ARM_WEAPON).id());
        this.entityData.set(DATA_LEFT_ARM_WEAPON, sanitizeSlotKind(this.weaponInventory.getItem(SLOT_LEFT_ARM), MechSlotType.ARM_WEAPON).id());
        this.entityData.set(DATA_SHOULDER_WEAPON, sanitizeSlotKind(this.weaponInventory.getItem(SLOT_LEFT_SHOULDER), MechSlotType.SHOULDER_WEAPON).id());
        this.syncShieldBatteryFromInventory();
    }

    @Override
    public void registerControllers(AnimatableManager.ControllerRegistrar controllers) {
        controllers.add(new AnimationController<>(this, "upper_controller", 3, state -> {
            if (this.isGatlingActive()) {
                return state.setAndContinue(FIRE_GATLING_ANIM);
            }
            return state.setAndContinue(IDLE_ANIM);
        }));

        controllers.add(new AnimationController<>(this, "missile_controller", 2, state -> PlayState.STOP)
                .triggerableAnim("missile_salvo", MISSILE_SALVO_ANIM));

        controllers.add(new AnimationController<>(this, "melee_controller", 2, state -> PlayState.STOP)
                .triggerableAnim("melee_slam_left", MELEE_SLAM_LEFT_ANIM)
                .triggerableAnim("melee_slam_right", MELEE_SLAM_RIGHT_ANIM));
    }

    @Override
    public AnimatableInstanceCache getAnimatableInstanceCache() {
        return this.animCache;
    }

    /**
     * Per-arm state holding server fire-control timers and client animation interpolation.
     */
    public static final class ArmRuntime {
        public final int sideSign; // +1 right arm, -1 left arm
        public final float minYawDeg;
        public final float maxYawDeg;
        public final EntityDataAccessor<Byte> weaponAcc;
        public final EntityDataAccessor<Boolean> activeAcc;
        public final EntityDataAccessor<Boolean> firingAcc;
        public final EntityDataAccessor<Float> relYawAcc;
        public final EntityDataAccessor<Float> pitchAcc;
        public final EntityDataAccessor<Float> heatAcc;
        public final EntityDataAccessor<Boolean> overheatedAcc;
        public final EntityDataAccessor<Integer> fireSeqAcc;
        public final EntityDataAccessor<Byte> chainStateAcc;
        public final EntityDataAccessor<Float> chainRampAcc;
        public final EntityDataAccessor<Integer> sawTargetIdAcc;

        private float heat = 0.0F;
        private boolean overheated = false;
        private int spinUpTicks = 0;
        private int gatlingAccum = 0;
        private int cooldownTicks = 0;
        private int meleeCooldownTicks = 0;
        private int burstRemaining = 0;
        private int burstShotDelay = 0;
        private int soundCooldown = 0;
        private int spinSoundCooldown = 0;
        private int targetEntityId = -1;
        private int sawTargetId = -1;
        private int sawHitCount = 0;
        private float sawRamp = 1.0F;
        private int chainWindupTicks = 0;
        private int chainCleaveTicks = 0;
        private boolean chainCleaveImpactDone = false;
        private int chainFollowThroughTicks = 0;

        private float prevBarrelSpin = 0.0F;
        private float barrelSpin = 0.0F;
        private float barrelSpinSpeed = 0.0F;
        private float prevRelYaw = 0.0F;
        private float clientRelYaw = 0.0F;
        private float prevPitch = 0.0F;
        private float clientPitch = 0.0F;
        private float prevRecoil = 0.0F;
        private float recoil = 0.0F;
        private int lastFireSeq = 0;
        private byte prevClientChainState = CHAIN_STATE_IDLE;
        private float prevChainPoseWeight = 0.0F;
        private float chainPoseWeight = 0.0F;
        private float prevChainArcU = 0.0F;
        private float chainArcU = 0.0F;
        private float prevChainSawBlend = 0.0F;
        private float chainSawBlend = 0.0F;

        ArmRuntime(
                int sideSign,
                float minYawDeg,
                float maxYawDeg,
                EntityDataAccessor<Byte> weaponAcc,
                EntityDataAccessor<Boolean> activeAcc,
                EntityDataAccessor<Boolean> firingAcc,
                EntityDataAccessor<Float> relYawAcc,
                EntityDataAccessor<Float> pitchAcc,
                EntityDataAccessor<Float> heatAcc,
                EntityDataAccessor<Boolean> overheatedAcc,
                EntityDataAccessor<Integer> fireSeqAcc,
                EntityDataAccessor<Byte> chainStateAcc,
                EntityDataAccessor<Float> chainRampAcc,
                EntityDataAccessor<Integer> sawTargetIdAcc
        ) {
            this.sideSign = sideSign;
            this.minYawDeg = minYawDeg;
            this.maxYawDeg = maxYawDeg;
            this.weaponAcc = weaponAcc;
            this.activeAcc = activeAcc;
            this.firingAcc = firingAcc;
            this.relYawAcc = relYawAcc;
            this.pitchAcc = pitchAcc;
            this.heatAcc = heatAcc;
            this.overheatedAcc = overheatedAcc;
            this.fireSeqAcc = fireSeqAcc;
            this.chainStateAcc = chainStateAcc;
            this.chainRampAcc = chainRampAcc;
            this.sawTargetIdAcc = sawTargetIdAcc;
        }

        void resetChainfistState(SynchedEntityData data) {
            this.sawTargetId = -1;
            this.sawHitCount = 0;
            this.sawRamp = 1.0F;
            this.chainWindupTicks = 0;
            this.chainCleaveTicks = 0;
            this.chainCleaveImpactDone = false;
            this.chainFollowThroughTicks = 0;
            this.soundCooldown = 0;
            data.set(this.chainStateAcc, CHAIN_STATE_IDLE);
            data.set(this.chainRampAcc, 1.0F);
            data.set(this.sawTargetIdAcc, -1);
        }

        void resetCombatState(SynchedEntityData data) {
            this.spinUpTicks = 0;
            this.gatlingAccum = 0;
            this.burstRemaining = 0;
            this.burstShotDelay = 0;
            this.targetEntityId = -1;
            this.resetChainfistState(data);
            data.set(this.activeAcc, false);
            data.set(this.firingAcc, false);
        }

        void onWeaponSwapped(SynchedEntityData data) {
            this.heat = 0.0F;
            this.overheated = false;
            this.cooldownTicks = 0;
            this.meleeCooldownTicks = 0;
            data.set(this.heatAcc, 0.0F);
            data.set(this.overheatedAcc, false);
            this.resetCombatState(data);
        }

        void setActiveFiring(SynchedEntityData data, boolean active, boolean firing) {
            data.set(this.activeAcc, active);
            data.set(this.firingAcc, firing);
        }

        public boolean isActiveClient(SynchedEntityData data) {
            return data.get(this.activeAcc);
        }

        public boolean isFiringClient(SynchedEntityData data) {
            return data.get(this.firingAcc);
        }

        public byte getChainStateClient(SynchedEntityData data) {
            return data.get(this.chainStateAcc);
        }

        public float getChainRampClient(SynchedEntityData data) {
            return data.get(this.chainRampAcc);
        }

        public int getSawTargetIdClient(SynchedEntityData data) {
            return data.get(this.sawTargetIdAcc);
        }

        public float getInterpolatedChainPoseWeight(float partialTick) {
            return Mth.lerp(partialTick, this.prevChainPoseWeight, this.chainPoseWeight);
        }

        public float getInterpolatedChainArcU(float partialTick) {
            return Mth.lerp(partialTick, this.prevChainArcU, this.chainArcU);
        }

        public float getInterpolatedChainSawBlend(float partialTick) {
            return Mth.lerp(partialTick, this.prevChainSawBlend, this.chainSawBlend);
        }

        void tickClient(SynchedEntityData data, MechWeaponKind kind, boolean targetLocked) {
            this.prevBarrelSpin = this.barrelSpin;
            this.prevChainPoseWeight = this.chainPoseWeight;
            this.prevChainArcU = this.chainArcU;
            this.prevChainSawBlend = this.chainSawBlend;

            byte chainState = data.get(this.chainStateAcc);
            float chainRamp = Mth.clamp(data.get(this.chainRampAcc), 1.0F, CHAINFIST_SAW_MAX_RAMP);

            if (kind == MechWeaponKind.ARM_GATLING || kind == MechWeaponKind.ARM_CHAINFIST) {
                float targetSpeed;
                if (kind == MechWeaponKind.ARM_CHAINFIST) {
                    if (chainState == CHAIN_STATE_SAWING) {
                        targetSpeed = 1.35F + (chainRamp - 1.0F) * 0.75F;
                    } else if (chainState == CHAIN_STATE_CLEAVING || chainState == CHAIN_STATE_FOLLOWTHROUGH) {
                        targetSpeed = 1.85F;
                    } else if (chainState == CHAIN_STATE_WINDUP) {
                        targetSpeed = 1.60F;
                    } else {
                        targetSpeed = targetLocked ? 1.25F : 0.22F;
                    }
                } else {
                    targetSpeed = data.get(this.firingAcc) ? 1.15F : (data.get(this.activeAcc) ? 0.55F : 0.0F);
                }
                if (targetSpeed > 0.0F) {
                    this.barrelSpinSpeed = Mth.lerp(0.36F, this.barrelSpinSpeed, targetSpeed);
                } else {
                    this.barrelSpinSpeed *= 0.88F;
                    if (this.barrelSpinSpeed < 0.005F) {
                        this.barrelSpinSpeed = 0.0F;
                    }
                }
                this.barrelSpin = (this.barrelSpin + this.barrelSpinSpeed) % (Mth.TWO_PI * 16.0F);
            } else {
                this.barrelSpinSpeed = 0.0F;
            }

            this.prevRelYaw = this.clientRelYaw;
            this.prevPitch = this.clientPitch;
            this.clientRelYaw = Mth.lerp(0.72F, this.clientRelYaw, data.get(this.relYawAcc));
            this.clientPitch = Mth.lerp(0.72F, this.clientPitch, data.get(this.pitchAcc));

            this.prevRecoil = this.recoil;
            int seq = data.get(this.fireSeqAcc);
            boolean newTrigger = seq != this.lastFireSeq;
            if (newTrigger) {
                this.lastFireSeq = seq;
                this.recoil = 1.0F;
            } else {
                float decay = switch (kind) {
                    case ARM_GATLING -> 0.45F;
                    case ARM_PILE_BUNKER -> 0.09F;
                    default -> 0.20F;
                };
                this.recoil = Math.max(0.0F, this.recoil - decay);
            }

            if (kind == MechWeaponKind.ARM_CHAINFIST) {
                switch (chainState) {
                    case CHAIN_STATE_WINDUP -> {
                        if (this.prevClientChainState == CHAIN_STATE_IDLE && this.chainPoseWeight < 0.08F) {
                            this.chainArcU = 0.0F;
                            this.prevChainArcU = 0.0F;
                        }
                        this.chainPoseWeight = Mth.approach(this.chainPoseWeight, 1.0F, 0.24F);
                        this.chainArcU = Mth.approach(this.chainArcU, 0.0F, 0.28F);
                        this.chainSawBlend = Mth.approach(this.chainSawBlend, 0.0F, 0.30F);
                    }
                    case CHAIN_STATE_CLEAVING -> {
                        if (this.prevClientChainState != CHAIN_STATE_CLEAVING) {
                            this.chainPoseWeight = Math.max(this.chainPoseWeight, 0.85F);
                        }
                        this.chainArcU = Math.min(1.0F, this.chainArcU + 0.19F);
                        if (this.chainArcU < 0.96F) {
                            this.chainPoseWeight = Mth.approach(this.chainPoseWeight, 1.0F, 0.30F);
                        } else {
                            this.chainPoseWeight = Mth.approach(this.chainPoseWeight, 0.20F, 0.16F);
                        }
                        this.chainSawBlend = Mth.approach(this.chainSawBlend, 0.0F, 0.32F);
                    }
                    case CHAIN_STATE_SAWING -> {
                        this.chainPoseWeight = Mth.approach(this.chainPoseWeight, 1.0F, 0.35F);
                        this.chainSawBlend = Mth.approach(this.chainSawBlend, 1.0F, 0.32F);
                        this.chainArcU = Mth.approach(this.chainArcU, 0.56F, 0.25F);
                    }
                    case CHAIN_STATE_FOLLOWTHROUGH -> {
                        this.chainSawBlend = Mth.approach(this.chainSawBlend, 0.0F, 0.42F);
                        this.chainArcU = Math.min(1.0F, this.chainArcU + 0.14F);
                        if (this.chainArcU < 0.96F) {
                            this.chainPoseWeight = Mth.approach(this.chainPoseWeight, 1.0F, 0.30F);
                        } else {
                            this.chainPoseWeight = Mth.approach(this.chainPoseWeight, 0.0F, 0.20F);
                        }
                    }
                    default -> {
                        this.chainSawBlend = Mth.approach(this.chainSawBlend, 0.0F, 0.28F);
                        this.chainPoseWeight = Mth.approach(this.chainPoseWeight, 0.0F, 0.18F);
                    }
                }
                this.prevClientChainState = chainState;
            } else {
                this.prevClientChainState = CHAIN_STATE_IDLE;
                this.chainPoseWeight = 0.0F;
                this.prevChainPoseWeight = 0.0F;
                this.chainArcU = 0.0F;
                this.prevChainArcU = 0.0F;
                this.chainSawBlend = 0.0F;
                this.prevChainSawBlend = 0.0F;
            }
        }

        public float getInterpolatedBarrelSpin(float partialTick) {
            return Mth.lerp(partialTick, this.prevBarrelSpin, this.barrelSpin);
        }

        public float getInterpolatedRelYaw(float partialTick) {
            return Mth.lerp(partialTick, this.prevRelYaw, this.clientRelYaw);
        }

        public float getInterpolatedPitch(float partialTick) {
            return Mth.lerp(partialTick, this.prevPitch, this.clientPitch);
        }

        public float getInterpolatedRecoil(float partialTick) {
            return Mth.lerp(partialTick, this.prevRecoil, this.recoil);
        }
    }

    private static final class HeavyMechCombatGoal extends Goal {
        private final HeavyMechEntity mech;

        private int missileScanCooldown = 0;
        private int missilePhaseTimer = 0;
        private int salvoRemaining = 0;
        private int salvoFiredCount = 0;
        private int salvoDelay = 0;
        private int nextTubeIndex = 0;
        private int[] plannedSalvoTargetIds = new int[MISSILE_SALVO_SIZE];
        private final Set<Integer> committedSalvoTargetIds = new LinkedHashSet<>();
        private final Map<Integer, Integer> firedCountByTargetId = new HashMap<>();

        private int howitzerCooldown = 25;
        private int antiMaterielCooldown = 20;
        private int antiMaterielChargeTimer = 0;
        private int shoulderTargetId = -1;
        private int heavyMeleeStaggerTicks = 0;
        private boolean nextBareSwingLeft = true;

        HeavyMechCombatGoal(HeavyMechEntity mech) {
            this.mech = mech;
            this.setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK));
        }

        @Override
        public boolean canUse() {
            if (this.mech.isUnderModification()) {
                return false;
            }
            LivingEntity target = this.mech.getTarget();
            if (target != null && target.isAlive() && !target.isSpectator()) {
                return true;
            }
            if (this.mech.isMissileLaunchingPhase()) {
                return true;
            }
            if (this.mech.isMissileReady()
                    && this.mech.level() instanceof ServerLevel serverLevel
                    && this.mech.tickCount % 10 == 0
                    && this.mech.hasMissileOverheadClearance(serverLevel)) {
                List<LivingEntity> pool = this.mech.scanMissileTargetPool(serverLevel);
                return this.mech.meetsMissileActivationThreshold(pool);
            }
            return false;
        }

        @Override
        public boolean canContinueToUse() {
            if (this.mech.isUnderModification()) {
                return false;
            }
            LivingEntity target = this.mech.getTarget();
            return (target != null && target.isAlive() && !target.isSpectator())
                    || this.mech.isMissileLaunchingPhase()
                    || this.mech.isChainfistFinishingSwing();
        }

        @Override
        public void start() {
            this.mech.rightArm.resetCombatState(this.mech.entityData);
            this.mech.leftArm.resetCombatState(this.mech.entityData);
            this.antiMaterielChargeTimer = 0;
            this.mech.entityData.set(DATA_SHOULDER_CHARGING, false);
        }

        @Override
        public void stop() {
            this.mech.getNavigation().stop();
            this.mech.combatBodyLockActive = false;
            this.mech.rightArm.resetCombatState(this.mech.entityData);
            this.mech.leftArm.resetCombatState(this.mech.entityData);
            this.antiMaterielChargeTimer = 0;
            this.mech.entityData.set(DATA_SHOULDER_CHARGING, false);
            if (this.mech.level() instanceof ServerLevel serverLevel && this.mech.isMissileLaunchingPhase()) {
                this.mech.beginMissileStowing(serverLevel, this.salvoFiredCount > 0);
            }
            this.salvoRemaining = 0;
            this.salvoFiredCount = 0;
            this.committedSalvoTargetIds.clear();
        }

        @Override
        public void tick() {
            if (!(this.mech.level() instanceof ServerLevel serverLevel)) {
                return;
            }
            if (this.mech.rightArm.meleeCooldownTicks > 0) {
                this.mech.rightArm.meleeCooldownTicks--;
            }
            if (this.mech.leftArm.meleeCooldownTicks > 0) {
                this.mech.leftArm.meleeCooldownTicks--;
            }
            if (this.heavyMeleeStaggerTicks > 0) {
                this.heavyMeleeStaggerTicks--;
            }
            if (this.missileScanCooldown > 0) {
                this.missileScanCooldown--;
            }
            if (this.howitzerCooldown > 0) {
                this.howitzerCooldown--;
            }
            if (this.antiMaterielCooldown > 0) {
                this.antiMaterielCooldown--;
            }

            LivingEntity primaryTarget = this.mech.getTarget();
            boolean hasPrimary = primaryTarget != null && primaryTarget.isAlive() && !primaryTarget.isSpectator();

            if (hasPrimary) {
                CombatFacingGuard.turnBodyTowardTarget(this.mech, primaryTarget, 16.0F, 24.0F);
                this.mech.recordCombatBodyYaw(this.mech.yBodyRot);
            } else if (this.mech.isMissileLaunchingPhase()) {
                LivingEntity nextFocus = this.resolveSalvoFocusTarget(serverLevel);
                if (nextFocus != null) {
                    CombatFacingGuard.turnBodyTowardTarget(this.mech, nextFocus, 16.0F, 24.0F);
                    this.mech.recordCombatBodyYaw(this.mech.yBodyRot);
                }
            } else if (this.mech.isChainfistFinishingSwing()) {
                this.mech.recordCombatBodyYaw(this.mech.yBodyRot);
            } else {
                this.mech.combatBodyLockActive = false;
            }

            // 1. Independent Dual-Arm Melee Dispatch (enabled whenever at least one arm is non-ranged)
            this.tickMeleeArms(serverLevel, hasPrimary ? primaryTarget : null);

            // 2. Shoulder Missile Salvo Lockout (if missile pod is mid-salvo)
            if (this.mech.isMissileLaunchingPhase()) {
                this.mech.rightArm.resetCombatState(this.mech.entityData);
                this.mech.leftArm.resetCombatState(this.mech.entityData);
                this.mech.getNavigation().stop();
                this.tickMissileLifecycle(serverLevel, this.mech.getMissilePhase());
                return;
            }

            // 3. Shoulder Ordnance Selection & Execution
            MechWeaponKind shoulderKind = this.mech.getShoulderWeapon();
            if (shoulderKind == MechWeaponKind.SHOULDER_MISSILE_POD) {
                if (this.mech.isMissileReady() && this.missileScanCooldown <= 0) {
                    this.missileScanCooldown = 4;
                    if (this.mech.hasMissileOverheadClearance(serverLevel)) {
                        List<LivingEntity> pool = this.mech.scanMissileTargetPool(serverLevel);
                        if (this.mech.meetsMissileActivationThreshold(pool)) {
                            this.beginMissileSalvo(serverLevel, pool);
                            return;
                        }
                    }
                }
            } else if (shoulderKind == MechWeaponKind.SHOULDER_HOWITZER) {
                this.tickShoulderHowitzer(serverLevel, primaryTarget);
            } else if (shoulderKind == MechWeaponKind.SHOULDER_ANTI_MATERIEL) {
                this.tickShoulderAntiMateriel(serverLevel, primaryTarget);
            }

            if (!hasPrimary) {
                this.mech.getNavigation().stop();
                if (!this.mech.getRightArmWeapon().isMeleeArmWeapon()) {
                    this.mech.rightArm.resetCombatState(this.mech.entityData);
                }
                if (!this.mech.getLeftArmWeapon().isMeleeArmWeapon()) {
                    this.mech.leftArm.resetCombatState(this.mech.entityData);
                }
                return;
            }

            // 4. Adaptive Movement Strategy based on equipped arms & melee capability
            this.updateMovementStance(primaryTarget);

            // 5. Dual-Arm Independent Multi-Target Fire Control
            this.tickDualArms(serverLevel, primaryTarget);
        }

        private MechMeleePolicy.MeleeArmStatus toMeleeArmStatus(ArmRuntime arm, MechWeaponKind kind) {
            boolean activelyExecuting = kind == MechWeaponKind.ARM_CHAINFIST
                    && arm.getChainStateClient(this.mech.entityData) != CHAIN_STATE_IDLE;
            return new MechMeleePolicy.MeleeArmStatus(kind, arm.meleeCooldownTicks, activelyExecuting);
        }

        private void tickMeleeArms(ServerLevel serverLevel, @Nullable LivingEntity primaryTarget) {
            if (!this.mech.canUseMeleeSlam()) {
                return;
            }
            MechWeaponKind rightKind = this.mech.getRightArmWeapon();
            MechWeaponKind leftKind = this.mech.getLeftArmWeapon();

            if (rightKind == MechWeaponKind.NONE && leftKind == MechWeaponKind.NONE) {
                if (this.mech.rightArm.meleeCooldownTicks <= 0) {
                    LivingEntity bareTarget = (primaryTarget != null
                            && this.mech.distanceToSqr(primaryTarget) <= MELEE_AOE_RANGE * MELEE_AOE_RANGE
                            && CombatFacingGuard.isFacingTarget(this.mech, primaryTarget, 55.0F))
                            ? primaryTarget
                            : this.mech.findNearbyFrontMeleeTarget(serverLevel);
                    if (bareTarget != null) {
                        this.mech.rightArm.meleeCooldownTicks = MELEE_COOLDOWN_TICKS;
                        this.mech.executeFanMeleeSlam(serverLevel, this.nextBareSwingLeft);
                        this.nextBareSwingLeft = !this.nextBareSwingLeft;
                    }
                }
                return;
            }

            // Phase 1 (High Priority): evaluate all equipped melee weapons first
            if (rightKind.isMeleeArmWeapon()) {
                this.tickSingleMeleeArm(serverLevel, this.mech.rightArm, rightKind, this.mech.leftArm, leftKind, primaryTarget);
            }
            if (leftKind.isMeleeArmWeapon()) {
                this.tickSingleMeleeArm(serverLevel, this.mech.leftArm, leftKind, this.mech.rightArm, rightKind, primaryTarget);
            }

            // Phase 2 (Lowest Priority): bare-hand melee (NONE) unlocks only when all equipped melee weapons are in pure cooldown
            boolean bareHandUnlocked = MechMeleePolicy.isBareHandUnlocked(
                    this.toMeleeArmStatus(this.mech.rightArm, rightKind),
                    this.toMeleeArmStatus(this.mech.leftArm, leftKind)
            );
            if (bareHandUnlocked) {
                if (rightKind == MechWeaponKind.NONE) {
                    this.tickSingleMeleeArm(serverLevel, this.mech.rightArm, rightKind, this.mech.leftArm, leftKind, primaryTarget);
                }
                if (leftKind == MechWeaponKind.NONE) {
                    this.tickSingleMeleeArm(serverLevel, this.mech.leftArm, leftKind, this.mech.rightArm, rightKind, primaryTarget);
                }
            }
        }

        private void tickSingleMeleeArm(
                ServerLevel serverLevel,
                ArmRuntime arm,
                MechWeaponKind kind,
                ArmRuntime otherArm,
                MechWeaponKind otherKind,
                @Nullable LivingEntity primaryTarget
        ) {
            if (arm.soundCooldown > 0 && kind.isMeleeArmWeapon()) {
                arm.soundCooldown--;
            }
            if (kind.isRangedArmWeapon()) {
                return;
            }
            switch (kind) {
                case ARM_CHAINFIST -> this.tickChainfistArm(serverLevel, arm, otherArm, otherKind, primaryTarget);
                case ARM_SEISMIC_HAMMER -> {
                    if (arm.meleeCooldownTicks > 0 || this.heavyMeleeStaggerTicks > 0) {
                        return;
                    }
                    LivingEntity victim = this.pickMeleeVictim(serverLevel, SEISMIC_HAMMER_RANGE, 70.0F, kind, primaryTarget);
                    if (victim != null) {
                        arm.meleeCooldownTicks = SEISMIC_HAMMER_COOLDOWN_TICKS;
                        this.heavyMeleeStaggerTicks = HEAVY_MELEE_STAGGER_TICKS;
                        this.mech.executeSeismicHammerSlam(serverLevel, arm, victim);
                    }
                }
                case ARM_PILE_BUNKER -> {
                    if (arm.meleeCooldownTicks > 0 || this.heavyMeleeStaggerTicks > 0) {
                        return;
                    }
                    LivingEntity victim = this.pickPileBunkerVictim(serverLevel, otherArm, otherKind, primaryTarget);
                    if (victim != null) {
                        arm.meleeCooldownTicks = PILE_BUNKER_COOLDOWN_TICKS;
                        this.heavyMeleeStaggerTicks = HEAVY_MELEE_STAGGER_TICKS;
                        this.mech.executePileBunkerThrust(serverLevel, arm, victim);
                    }
                }
                case NONE -> {
                    if (arm.meleeCooldownTicks > 0 || this.heavyMeleeStaggerTicks > 0) {
                        return;
                    }
                    LivingEntity bareTarget = this.pickMeleeVictim(serverLevel, MELEE_AOE_RANGE, 55.0F, kind, primaryTarget);
                    if (bareTarget != null) {
                        arm.meleeCooldownTicks = MELEE_COOLDOWN_TICKS;
                        this.heavyMeleeStaggerTicks = 10;
                        this.mech.executeFanMeleeSlam(serverLevel, arm.sideSign < 0);
                    }
                }
                default -> {
                }
            }
        }

        private void tickChainfistArm(
                ServerLevel serverLevel,
                ArmRuntime arm,
                ArmRuntime otherArm,
                MechWeaponKind otherKind,
                @Nullable LivingEntity primaryTarget
        ) {
            SynchedEntityData data = this.mech.entityData;
            Faction myFaction = this.mech.getFaction();
            byte currentState = arm.getChainStateClient(data);

            // 1. Over-shoulder windup: hoist sword, spray wrist hydraulic steam, then snap into cleave
            if (currentState == CHAIN_STATE_WINDUP) {
                arm.chainWindupTicks--;
                if (arm.chainWindupTicks >= 1 && arm.chainWindupTicks <= CHAINFIST_WINDUP_TICKS - 1) {
                    this.mech.spawnChainfistWristSteam(serverLevel, arm, arm.chainWindupTicks == CHAINFIST_WINDUP_TICKS - 1);
                }
                if (arm.chainWindupTicks <= 0) {
                    arm.chainCleaveTicks = CHAINFIST_CLEAVE_TOTAL_TICKS;
                    arm.chainCleaveImpactDone = false;
                    data.set(arm.fireSeqAcc, data.get(arm.fireSeqAcc) + 1);
                    data.set(arm.chainStateAcc, CHAIN_STATE_CLEAVING);
                    arm.setActiveFiring(data, true, false);
                }
                return;
            }

            // 2. 45-degree 150-degree diagonal downstroke; impact fires mid-arc (~55%), embedding if heavy survives
            if (currentState == CHAIN_STATE_CLEAVING) {
                arm.chainCleaveTicks--;
                if (!arm.chainCleaveImpactDone && arm.chainCleaveTicks <= CHAINFIST_CLEAVE_IMPACT_REMAINING) {
                    arm.chainCleaveImpactDone = true;
                    List<LivingEntity> victims = this.scanChainfistFanTargets(serverLevel);
                    this.mech.executeChainfistCleaveImpact(serverLevel, arm, victims, primaryTarget);
                    if (arm.getChainStateClient(data) == CHAIN_STATE_SAWING) {
                        return;
                    }
                }
                if (arm.chainCleaveTicks <= 0) {
                    data.set(arm.chainStateAcc, CHAIN_STATE_IDLE);
                    arm.setActiveFiring(data, false, false);
                    arm.meleeCooldownTicks = CHAINFIST_SWEEP_COOLDOWN_TICKS;
                }
                return;
            }

            // 3. Embedded heavy sawing against surviving armored unit; kill finishes the rest of the diagonal slash
            if (currentState == CHAIN_STATE_SAWING) {
                Entity found = arm.sawTargetId != -1 ? serverLevel.getEntity(arm.sawTargetId) : null;
                boolean valid = false;
                if (found instanceof LivingEntity locked
                        && locked.isAlive()
                        && !locked.isSpectator()
                        && myFaction.isHostileTo(IFactionUnit.resolveFaction(locked))
                        && isHeavyChainfistBiteTarget(locked)) {
                    double dx = locked.getX() - this.mech.getX();
                    double dz = locked.getZ() - this.mech.getZ();
                    double horizDist = Math.hypot(dx, dz);
                    double dy = Math.abs(locked.getY() - this.mech.getY());
                    if (horizDist <= CHAINFIST_RANGE + 0.35D && dy <= 2.6D) {
                        if (horizDist <= 1.5D) {
                            valid = true;
                        } else {
                            Vec3 fwd = Vec3.directionFromRotation(0.0F, this.mech.yBodyRot).normalize();
                            Vec3 toEnemy = new Vec3(dx / horizDist, 0.0D, dz / horizDist);
                            valid = fwd.dot(toEnemy) >= Math.cos(Math.toRadians(72.0D));
                        }
                    }
                }
                if (!valid || !(found instanceof LivingEntity locked)) {
                    boolean killed = !(found instanceof LivingEntity living && living.isAlive());
                    this.finishChainfistSaw(serverLevel, arm, data, killed);
                    return;
                }

                data.set(arm.chainStateAcc, CHAIN_STATE_SAWING);
                arm.setActiveFiring(data, true, true);
                if (arm.meleeCooldownTicks <= 0) {
                    arm.meleeCooldownTicks = CHAINFIST_INTERVAL_TICKS;
                    arm.sawHitCount++;
                    arm.sawRamp = Math.min(CHAINFIST_SAW_MAX_RAMP, 1.0F + (arm.sawHitCount - 1) * CHAINFIST_SAW_RAMP_PER_HIT);
                    data.set(arm.chainRampAcc, arm.sawRamp);
                    this.mech.executeChainfistSawTick(serverLevel, arm, locked, arm.sawRamp, arm.sawHitCount % 2 == 0);
                    if (!locked.isAlive()) {
                        this.finishChainfistSaw(serverLevel, arm, data, true);
                    }
                }
                return;
            }

            // 4. Post-kill / post-sawing completion of the remaining lower diagonal slash arc
            if (currentState == CHAIN_STATE_FOLLOWTHROUGH) {
                arm.chainFollowThroughTicks--;
                if (arm.chainFollowThroughTicks <= 0) {
                    arm.resetChainfistState(data);
                    arm.setActiveFiring(data, false, false);
                    arm.meleeCooldownTicks = 10;
                }
                return;
            }

            // 5. Idle & ready: scan 4.4-block / 120-deg frontal fan and raise blade into windup
            if (arm.meleeCooldownTicks > 0) {
                return;
            }
            if (otherKind == MechWeaponKind.ARM_CHAINFIST) {
                byte otherState = otherArm.getChainStateClient(data);
                if (otherState == CHAIN_STATE_WINDUP || otherState == CHAIN_STATE_CLEAVING) {
                    return;
                }
            }
            List<LivingEntity> fanVictims = this.scanChainfistFanTargets(serverLevel);
            if (!fanVictims.isEmpty()) {
                arm.chainWindupTicks = CHAINFIST_WINDUP_TICKS;
                data.set(arm.chainStateAcc, CHAIN_STATE_WINDUP);
                arm.setActiveFiring(data, true, false);
            }
        }

        private void finishChainfistSaw(ServerLevel serverLevel, ArmRuntime arm, SynchedEntityData data, boolean killedTarget) {
            if (killedTarget) {
                this.mech.spawnDiagonalSlashParticles(serverLevel, arm.sideSign, 0.52F, 1.00F);
                serverLevel.playSound(null, this.mech.getX(), this.mech.getY() + 1.5D, this.mech.getZ(),
                        ModSounds.HEAVY_MECH_CHAINFIST_SWEEP.get(), SoundSource.HOSTILE,
                        1.05F, 1.06F + this.mech.random.nextFloat() * 0.08F);
            } else if (arm.sawHitCount > 0) {
                serverLevel.playSound(null, this.mech.getX(), this.mech.getY() + 1.5D, this.mech.getZ(),
                        ModSounds.HEAVY_MECH_CHAINFIST_WINDDOWN.get(), SoundSource.HOSTILE,
                        1.00F, 0.96F + this.mech.random.nextFloat() * 0.08F);
            }
            arm.sawTargetId = -1;
            arm.sawHitCount = 0;
            arm.sawRamp = 1.0F;
            arm.soundCooldown = 0;
            data.set(arm.sawTargetIdAcc, -1);
            data.set(arm.chainRampAcc, 1.0F);
            arm.chainFollowThroughTicks = CHAINFIST_FOLLOWTHROUGH_TICKS;
            data.set(arm.chainStateAcc, CHAIN_STATE_FOLLOWTHROUGH);
            arm.setActiveFiring(data, true, false);
        }

        private List<LivingEntity> scanChainfistFanTargets(ServerLevel serverLevel) {
            Faction myFaction = this.mech.getFaction();
            Vec3 mechPos = this.mech.position();
            Vec3 fwd = Vec3.directionFromRotation(0.0F, this.mech.yBodyRot).normalize();
            AABB box = this.mech.getBoundingBox().inflate(CHAINFIST_RANGE, 2.2D, CHAINFIST_RANGE);
            return serverLevel.getEntitiesOfClass(LivingEntity.class, box, candidate -> {
                if (candidate == this.mech || !candidate.isAlive() || candidate.isSpectator()) {
                    return false;
                }
                if (!myFaction.isHostileTo(IFactionUnit.resolveFaction(candidate))) {
                    return false;
                }
                if (Math.abs(candidate.getY() - mechPos.y) > 2.4D) {
                    return false;
                }
                Vec3 delta = new Vec3(candidate.getX() - mechPos.x, 0.0D, candidate.getZ() - mechPos.z);
                double horizDist = delta.length();
                if (horizDist > CHAINFIST_RANGE) {
                    return false;
                }
                Vec3 toEnemy = horizDist > 1.0E-4D ? delta.scale(1.0D / horizDist) : fwd;
                return horizDist <= 1.2D || fwd.dot(toEnemy) >= CHAINFIST_CLEAVE_CONE_COS_HALF;
            });
        }

        private List<LivingEntity> scanMeleeReachTargets(ServerLevel serverLevel, double range, float halfAngleDeg) {
            Faction myFaction = this.mech.getFaction();
            double rangeSqr = range * range;
            AABB box = this.mech.getBoundingBox().inflate(range, 2.0D, range);
            return serverLevel.getEntitiesOfClass(LivingEntity.class, box, candidate -> {
                if (candidate == this.mech || !candidate.isAlive() || candidate.isSpectator()) {
                    return false;
                }
                if (!myFaction.isHostileTo(IFactionUnit.resolveFaction(candidate))) {
                    return false;
                }
                double d2 = this.mech.distanceToSqr(candidate);
                if (d2 > rangeSqr) {
                    return false;
                }
                return d2 <= 1.6D * 1.6D || CombatFacingGuard.isFacingTarget(this.mech, candidate, halfAngleDeg);
            });
        }

        @Nullable
        private LivingEntity pickMeleeVictim(
                ServerLevel serverLevel,
                double range,
                float halfAngleDeg,
                MechWeaponKind kind,
                @Nullable LivingEntity primaryTarget
        ) {
            List<LivingEntity> candidates = this.scanMeleeReachTargets(serverLevel, range, halfAngleDeg);
            if (candidates.isEmpty()) {
                return null;
            }
            LivingEntity best = null;
            double bestScore = -Double.MAX_VALUE;
            for (LivingEntity c : candidates) {
                double dist = Math.sqrt(this.mech.distanceToSqr(c));
                double score = 30.0D - dist * 2.5D;
                if (kind == MechWeaponKind.ARM_CHAINFIST) {
                    if (UnitTagHelper.isLight(c)) {
                        score += 36.0D;
                    }
                    if (UnitTagHelper.hasTag(c, UnitTag.BIOLOGICAL)) {
                        score += 24.0D;
                    }
                    if (UnitTagHelper.hasTag(c, UnitTag.INFANTRY)) {
                        score += 20.0D;
                    }
                    if (UnitTagHelper.hasTag(c, UnitTag.ARMORED) || UnitTagHelper.isStructure(c)) {
                        score -= 22.0D;
                    }
                } else if (kind == MechWeaponKind.ARM_SEISMIC_HAMMER) {
                    if (UnitTagHelper.isStructure(c)) {
                        score += 65.0D;
                    } else if (UnitTagHelper.hasTag(c, UnitTag.MASSIVE)) {
                        score += 55.0D;
                    } else if (UnitTagHelper.hasTag(c, UnitTag.ARMORED)) {
                        score += 48.0D;
                    }
                }
                if (c == primaryTarget) {
                    score += 8.0D;
                }
                if (score > bestScore) {
                    bestScore = score;
                    best = c;
                }
            }
            return best;
        }

        @Nullable
        private LivingEntity pickPileBunkerVictim(
                ServerLevel serverLevel,
                ArmRuntime otherArm,
                MechWeaponKind otherKind,
                @Nullable LivingEntity primaryTarget
        ) {
            List<LivingEntity> candidates = this.scanMeleeReachTargets(serverLevel, PILE_BUNKER_RANGE, 55.0F);
            if (candidates.isEmpty()) {
                return null;
            }
            LivingEntity bestHighValue = null;
            double bestHighScore = -Double.MAX_VALUE;
            LivingEntity nearestFallback = null;
            double bestFallbackDistSqr = Double.MAX_VALUE;

            for (LivingEntity c : candidates) {
                boolean isHighValue = UnitTagHelper.hasTag(c, UnitTag.MASSIVE)
                        || UnitTagHelper.isActivelyShielded(c)
                        || UnitTagHelper.hasTag(c, UnitTag.ARMORED)
                        || UnitTagHelper.isStructure(c);
                double d2 = this.mech.distanceToSqr(c);
                if (isHighValue) {
                    double score = (UnitTagHelper.hasTag(c, UnitTag.MASSIVE) ? 80.0D : 0.0D)
                            + (UnitTagHelper.isActivelyShielded(c) ? 72.0D : 0.0D)
                            + (UnitTagHelper.hasTag(c, UnitTag.ARMORED) ? 62.0D : 0.0D)
                            + (UnitTagHelper.isStructure(c) ? 45.0D : 0.0D)
                            + (c == primaryTarget ? 10.0D : 0.0D)
                            - Math.sqrt(d2) * 2.0D;
                    if (score > bestHighScore) {
                        bestHighScore = score;
                        bestHighValue = c;
                    }
                } else if (d2 < bestFallbackDistSqr) {
                    bestFallbackDistSqr = d2;
                    nearestFallback = c;
                }
            }
            if (bestHighValue != null) {
                return bestHighValue;
            }
            // Anti-waste rule: reserve Pile Bunker when only light targets exist and the other arm can handle them
            boolean otherCanTakeOver = otherKind != MechWeaponKind.NONE
                    && otherKind != MechWeaponKind.ARM_PILE_BUNKER
                    && !(otherKind == MechWeaponKind.ARM_GATLING && otherArm.overheated);
            return otherCanTakeOver ? null : nearestFallback;
        }

        private void updateMovementStance(LivingEntity primaryTarget) {
            double dist = Math.sqrt(this.mech.distanceToSqr(primaryTarget));
            boolean hasLos = this.mech.getSensing().hasLineOfSight(primaryTarget);

            MechWeaponKind rightKind = this.mech.getRightArmWeapon();
            MechWeaponKind leftKind = this.mech.getLeftArmWeapon();

            boolean rightRanged = rightKind.isRangedArmWeapon();
            boolean leftRanged = leftKind.isRangedArmWeapon();

            if (!rightRanged && !leftRanged) {
                // Pure melee / bare / shield loadout: always close straight into melee reach
                if (dist > 3.1D) {
                    this.mech.getNavigation().moveTo(primaryTarget, 1.12D);
                } else {
                    this.mech.getNavigation().stop();
                }
                return;
            }

            boolean isHybrid = rightRanged ^ leftRanged;
            if (isHybrid && dist <= HYBRID_MELEE_COMMIT_RANGE) {
                // Hybrid ("1 gun + 1 melee/fist"): hold standoff until enemy closes <= 14 blocks, then charge into melee
                if (dist > 3.1D) {
                    this.mech.getNavigation().moveTo(primaryTarget, 1.08D);
                } else {
                    this.mech.getNavigation().stop();
                }
                return;
            }

            double preferredDist = this.computePreferredCombatDistance(rightKind, leftKind, this.mech.getShoulderWeapon());
            boolean armBusy = (rightRanged && this.mech.entityData.get(this.mech.rightArm.activeAcc) && !this.mech.rightArm.overheated)
                    || (leftRanged && this.mech.entityData.get(this.mech.leftArm.activeAcc) && !this.mech.leftArm.overheated);

            if (!this.mech.canUseMeleeSlam() && dist < Math.max(8.0D, preferredDist * 0.45D) && hasLos) {
                // Dual ranged loadout lacks melee slam: stop advancing once inside close standoff
                this.mech.getNavigation().stop();
                return;
            }

            if (dist > preferredDist + 4.0D || !hasLos || (!armBusy && dist > preferredDist * 0.72D)) {
                this.mech.getNavigation().moveTo(primaryTarget, 1.0D);
            } else {
                this.mech.getNavigation().stop();
            }
        }

        private double computePreferredCombatDistance(MechWeaponKind rightKind, MechWeaponKind leftKind, MechWeaponKind shoulderKind) {
            double best = Double.MAX_VALUE;
            if (rightKind.isRangedArmWeapon()) {
                best = Math.min(best, rightKind.preferredRange());
            }
            if (leftKind.isRangedArmWeapon()) {
                best = Math.min(best, leftKind.preferredRange());
            }
            if (best < Double.MAX_VALUE) {
                return best;
            }
            if (shoulderKind.isOffensiveShoulderWeapon()) {
                return shoulderKind.preferredRange() * 0.75D;
            }
            return 3.0D;
        }

        private void tickDualArms(ServerLevel serverLevel, LivingEntity primaryTarget) {
            MechWeaponKind rightKind = this.mech.getRightArmWeapon();
            MechWeaponKind leftKind = this.mech.getLeftArmWeapon();

            boolean rightRanged = rightKind.isRangedArmWeapon();
            boolean leftRanged = leftKind.isRangedArmWeapon();

            if (!rightRanged) {
                if (!rightKind.isMeleeArmWeapon()) {
                    this.mech.rightArm.resetCombatState(this.mech.entityData);
                }
                this.mech.relaxArmGimbal(this.mech.rightArm);
            }
            if (!leftRanged) {
                if (!leftKind.isMeleeArmWeapon()) {
                    this.mech.leftArm.resetCombatState(this.mech.entityData);
                }
                this.mech.relaxArmGimbal(this.mech.leftArm);
            }
            if (!rightRanged && !leftRanged) {
                return;
            }

            double scanRadius = Math.max(
                    rightRanged ? rightKind.effectiveRange() : 0.0D,
                    leftRanged ? leftKind.effectiveRange() : 0.0D
            );
            Vec3 bodyFwd = Vec3.directionFromRotation(0.0F, this.mech.yBodyRot).normalize();
            double coneCos = Math.cos(Math.toRadians(55.0D));

            AABB box = this.mech.getBoundingBox().inflate(scanRadius, 18.0D, scanRadius);
            List<LivingEntity> pool = serverLevel.getEntitiesOfClass(LivingEntity.class, box, candidate -> {
                if (candidate == this.mech || !candidate.isAlive() || candidate.isSpectator()) {
                    return false;
                }
                if (!this.mech.getFaction().isHostileTo(IFactionUnit.resolveFaction(candidate))) {
                    return false;
                }
                if (this.mech.distanceToSqr(candidate) > scanRadius * scanRadius) {
                    return false;
                }
                Vec3 horiz = new Vec3(candidate.getX() - this.mech.getX(), 0.0D, candidate.getZ() - this.mech.getZ());
                if (horiz.lengthSqr() > 1.0E-4D && bodyFwd.dot(horiz.normalize()) < coneCos) {
                    return false;
                }
                return this.mech.getSensing().hasLineOfSight(candidate);
            });

            if (primaryTarget.isAlive() && this.mech.getSensing().hasLineOfSight(primaryTarget) && !pool.contains(primaryTarget)) {
                pool.add(primaryTarget);
            }

            // Acquire shorter-range arm first (or right arm on tie) so second arm splits onto flanking targets when multiple enemies exist
            ArmRuntime firstArm;
            MechWeaponKind firstKind;
            ArmRuntime secondArm;
            MechWeaponKind secondKind;
            if (rightRanged && (!leftRanged || rightKind.effectiveRange() <= leftKind.effectiveRange())) {
                firstArm = this.mech.rightArm;
                firstKind = rightKind;
                secondArm = this.mech.leftArm;
                secondKind = leftKind;
            } else {
                firstArm = this.mech.leftArm;
                firstKind = leftKind;
                secondArm = this.mech.rightArm;
                secondKind = rightKind;
            }

            LivingEntity firstTarget = firstKind.isRangedArmWeapon()
                    ? this.pickArmTarget(firstArm, firstKind, pool, -1)
                    : null;
            int claimedId = firstTarget != null ? firstTarget.getId() : -1;
            LivingEntity secondTarget = secondKind.isRangedArmWeapon()
                    ? this.pickArmTarget(secondArm, secondKind, pool, claimedId)
                    : null;

            this.tickSingleArm(serverLevel, firstArm, firstKind, firstTarget);
            this.tickSingleArm(serverLevel, secondArm, secondKind, secondTarget);
        }

        @Nullable
        private LivingEntity pickArmTarget(ArmRuntime arm, MechWeaponKind kind, List<LivingEntity> pool, int claimedTargetId) {
            if (pool.isEmpty()) {
                return null;
            }
            double maxRangeSqr = kind.effectiveRange() * kind.effectiveRange();
            LivingEntity best = null;
            double bestScore = -Double.MAX_VALUE;

            for (LivingEntity candidate : pool) {
                double distSqr = this.mech.distanceToSqr(candidate);
                if (distSqr > maxRangeSqr) {
                    continue;
                }
                Vec3 gimbalPos = this.mech.getArmGimbalPos(arm);
                Vec3 delta = candidate.getBoundingBox().getCenter().subtract(gimbalPos);
                float worldYaw = (float) (Mth.atan2(-delta.x, delta.z) * Mth.RAD_TO_DEG);
                float relYaw = Mth.wrapDegrees(worldYaw - this.mech.yBodyRot);
                if (relYaw < arm.minYawDeg - 5.0F || relYaw > arm.maxYawDeg + 5.0F) {
                    continue;
                }

                double dist = Math.sqrt(distSqr);
                double score = 50.0D - dist * 1.1D;
                ShellStats armStats = kind.primaryShellStats();
                float dmgMult = armStats != null ? armStats.damageProfile().computeMultiplier(candidate) : 1.0F;
                if (dmgMult <= 0.15F) {
                    // Non-siege arm guns deal only 10% damage to structures; keep structures as strict fallback
                    score -= 160.0D;
                } else {
                    if (UnitTagHelper.isLight(candidate)) {
                        score += 36.0D;
                    }
                    if (UnitTagHelper.isAir(candidate) && kind != MechWeaponKind.ARM_SHOTGUN) {
                        score += 32.0D;
                    } else if (UnitTagHelper.hasTag(candidate, UnitTag.INFANTRY)) {
                        score += 22.0D;
                    }
                    if (UnitTagHelper.hasTag(candidate, UnitTag.ARMORED)) {
                        score -= 12.0D;
                    }
                }
                // Side-matching bias (+relYaw = right, -relYaw = left)
                boolean matchesSide = arm.sideSign > 0 ? relYaw >= -3.0F : relYaw <= 3.0F;
                score += matchesSide ? 18.0D : -8.0D;
                // Sticky target hysteresis
                if (candidate.getId() == arm.targetEntityId) {
                    score += 12.0D;
                }
                // Encourage independent multi-target splitting while allowing overlap onto a lone threat
                if (claimedTargetId != -1 && candidate.getId() == claimedTargetId) {
                    score -= 42.0D;
                }
                if (score > bestScore) {
                    bestScore = score;
                    best = candidate;
                }
            }
            return best;
        }

        private void tickSingleArm(
                ServerLevel serverLevel,
                ArmRuntime arm,
                MechWeaponKind kind,
                @Nullable LivingEntity target
        ) {
            if (arm.cooldownTicks > 0) {
                arm.cooldownTicks--;
            }
            if (arm.soundCooldown > 0) {
                arm.soundCooldown--;
            }
            if (arm.spinSoundCooldown > 0) {
                arm.spinSoundCooldown--;
            }

            if (!kind.isRangedArmWeapon()) {
                if (!kind.isMeleeArmWeapon()) {
                    arm.resetCombatState(this.mech.entityData);
                }
                this.mech.relaxArmGimbal(arm);
                return;
            }

            if (target == null || !target.isAlive()) {
                arm.resetCombatState(this.mech.entityData);
                this.mech.relaxArmGimbal(arm);
                return;
            }

            arm.targetEntityId = target.getId();
            Vec3 gimbalPos = this.mech.getArmGimbalPos(arm);
            Vec3 delta = target.getBoundingBox().getCenter().subtract(gimbalPos);
            double horizDist = Math.sqrt(delta.x * delta.x + delta.z * delta.z);
            float desiredWorldYaw = (float) (Mth.atan2(-delta.x, delta.z) * Mth.RAD_TO_DEG);
            float desiredRelYaw = Mth.wrapDegrees(desiredWorldYaw - this.mech.yBodyRot);
            float clampedRelYaw = Mth.clamp(desiredRelYaw, arm.minYawDeg, arm.maxYawDeg);
            float desiredPitch = Mth.clamp(
                    (float) (-Mth.atan2(delta.y, Math.max(1.0E-4D, horizDist)) * Mth.RAD_TO_DEG),
                    -42.0F,
                    38.0F
            );

            float nextRelYaw = Mth.approachDegrees(this.mech.entityData.get(arm.relYawAcc), clampedRelYaw, 15.0F);
            float nextPitch = Mth.approachDegrees(this.mech.entityData.get(arm.pitchAcc), desiredPitch, 15.0F);
            this.mech.entityData.set(arm.relYawAcc, nextRelYaw);
            this.mech.entityData.set(arm.pitchAcc, nextPitch);

            boolean gimbalAligned = Math.abs(Mth.wrapDegrees(desiredRelYaw - nextRelYaw)) <= 8.5F
                    && Math.abs(desiredPitch - nextPitch) <= 8.5F;

            switch (kind) {
                case ARM_GATLING -> this.tickArmGatling(serverLevel, arm, gimbalAligned, target);
                case ARM_SHOTGUN -> this.tickArmShotgun(serverLevel, arm, gimbalAligned, target);
                case ARM_BURST_RIFLE -> this.tickArmBurstRifle(serverLevel, arm, gimbalAligned, target);
                default -> arm.resetCombatState(this.mech.entityData);
            }
        }

        private void tickArmGatling(ServerLevel serverLevel, ArmRuntime arm, boolean gimbalAligned, LivingEntity target) {
            if (arm.overheated) {
                arm.spinUpTicks = 0;
                arm.gatlingAccum = 0;
                arm.setActiveFiring(this.mech.entityData, false, false);
                return;
            }

            this.mech.entityData.set(arm.activeAcc, true);
            if (arm.spinUpTicks < GATLING_SPINUP_TICKS || !gimbalAligned) {
                if (arm.spinUpTicks < GATLING_SPINUP_TICKS) {
                    arm.spinUpTicks++;
                }
                this.mech.entityData.set(arm.firingAcc, false);
                if (arm.spinSoundCooldown <= 0) {
                    arm.spinSoundCooldown = 4;
                    serverLevel.playSound(null, this.mech.getX(), this.mech.getY() + 1.6D, this.mech.getZ(),
                            SoundEvents.IRON_TRAPDOOR_OPEN, SoundSource.HOSTILE, 0.32F, 1.70F);
                }
                if (arm.spinUpTicks >= GATLING_SPINUP_TICKS) {
                    arm.gatlingAccum = GATLING_ACCUM_DENOM;
                }
                return;
            }

            this.mech.entityData.set(arm.firingAcc, true);
            arm.gatlingAccum += GATLING_ACCUM_NUM;
            if (arm.gatlingAccum >= GATLING_ACCUM_DENOM) {
                arm.gatlingAccum -= GATLING_ACCUM_DENOM;
                this.mech.fireArmGatlingRound(serverLevel, arm, target);

                if (arm.soundCooldown <= 0) {
                    arm.soundCooldown = 2;
                    Vec3 muzzle = this.mech.getArmMuzzlePos(arm, MechWeaponKind.ARM_GATLING);
                    serverLevel.playSound(null, muzzle.x, muzzle.y, muzzle.z,
                            SoundEvents.FIREWORK_ROCKET_BLAST, SoundSource.HOSTILE, 1.15F, 1.28F + this.mech.getRandom().nextFloat() * 0.14F);
                    serverLevel.playSound(null, muzzle.x, muzzle.y, muzzle.z,
                            SoundEvents.GENERIC_EXPLODE.value(), SoundSource.HOSTILE, 0.30F, 1.90F);
                }

                if (arm.overheated) {
                    arm.spinUpTicks = 0;
                    arm.gatlingAccum = 0;
                    arm.setActiveFiring(this.mech.entityData, false, false);
                }
            }
        }

        private void tickArmShotgun(ServerLevel serverLevel, ArmRuntime arm, boolean gimbalAligned, LivingEntity target) {
            if (!gimbalAligned || arm.cooldownTicks > 0) {
                arm.setActiveFiring(this.mech.entityData, true, false);
                return;
            }
            arm.setActiveFiring(this.mech.entityData, true, true);
            this.mech.fireArmShotgunBlast(serverLevel, arm, target);
            arm.cooldownTicks = SHOTGUN_COOLDOWN_TICKS;
        }

        private void tickArmBurstRifle(ServerLevel serverLevel, ArmRuntime arm, boolean gimbalAligned, LivingEntity target) {
            if (arm.burstRemaining > 0) {
                if (arm.burstShotDelay > 0) {
                    arm.burstShotDelay--;
                    arm.setActiveFiring(this.mech.entityData, true, true);
                    return;
                }
                arm.setActiveFiring(this.mech.entityData, true, true);
                this.mech.fireArmBurstRound(serverLevel, arm, target);
                arm.burstRemaining--;
                if (arm.burstRemaining > 0) {
                    arm.burstShotDelay = BURST_SHOT_INTERVAL_TICKS;
                } else {
                    arm.cooldownTicks = BURST_CYCLE_COOLDOWN_TICKS;
                }
                return;
            }

            if (gimbalAligned && arm.cooldownTicks <= 0) {
                arm.burstRemaining = BURST_SHOT_COUNT - 1;
                arm.burstShotDelay = BURST_SHOT_INTERVAL_TICKS;
                arm.setActiveFiring(this.mech.entityData, true, true);
                this.mech.fireArmBurstRound(serverLevel, arm, target);
            } else {
                arm.setActiveFiring(this.mech.entityData, true, false);
            }
        }

        private void tickShoulderHowitzer(ServerLevel serverLevel, @Nullable LivingEntity primaryTarget) {
            LivingEntity target = this.pickHowitzerTarget(serverLevel, primaryTarget);
            if (target == null) {
                this.mech.relaxShoulderGimbal();
                return;
            }

            Vec3 pivot = this.mech.getShoulderWeaponPivotPos(MechWeaponKind.SHOULDER_HOWITZER);
            Vec3 targetCenter = target.getBoundingBox().getCenter();
            Vec3 targetVel = new Vec3(target.getX() - target.xo, target.getY() - target.yo, target.getZ() - target.zo);
            if (targetVel.lengthSqr() > 1.44D) {
                targetVel = Vec3.ZERO;
            }

            ShellStats stats = ShellStats.MECH_SHOULDER_HOWITZER_SHELL;
            BallisticsMath.AimSolution sol = BallisticsMath.solveParabolicAim(
                    pivot,
                    targetCenter,
                    targetVel,
                    stats.speedOrRange(),
                    stats.gravity(),
                    stats.drag(),
                    HOWITZER_MIN_PITCH_DEG,
                    HOWITZER_MAX_PITCH_DEG
            );
            float clampedRelYaw = Mth.clamp(Mth.wrapDegrees(sol.yawDeg() - this.mech.yBodyRot), -HOWITZER_MAX_REL_YAW_DEG, HOWITZER_MAX_REL_YAW_DEG);
            float nextYaw = Mth.approachDegrees(this.mech.getShoulderRelYaw(), clampedRelYaw, 8.0F);
            float nextPitch = Mth.approachDegrees(this.mech.getShoulderPitch(), sol.pitchDeg(), 7.0F);
            this.mech.entityData.set(DATA_SHOULDER_REL_YAW, nextYaw);
            this.mech.entityData.set(DATA_SHOULDER_PITCH, nextPitch);

            boolean aligned = Math.abs(Mth.wrapDegrees(clampedRelYaw - nextYaw)) <= 5.0F
                    && Math.abs(sol.pitchDeg() - nextPitch) <= 5.0F;
            if (aligned && this.howitzerCooldown <= 0) {
                Vec3 dir = this.mech.getShoulderAimDirection();
                if (!hasColliderBlock(serverLevel, pivot.add(dir.scale(0.6D)), pivot.add(dir.scale(2.8D)))) {
                    this.mech.fireShoulderHowitzer(serverLevel);
                    this.howitzerCooldown = HOWITZER_COOLDOWN_TICKS;
                }
            }
        }

        @Nullable
        private LivingEntity pickHowitzerTarget(ServerLevel serverLevel, @Nullable LivingEntity primaryTarget) {
            Vec3 bodyFwd = Vec3.directionFromRotation(0.0F, this.mech.yBodyRot).normalize();
            double sectorCos = Math.cos(Math.toRadians(75.0D));
            Faction myFaction = this.mech.getFaction();
            double splashRadius = ShellStats.MECH_SHOULDER_HOWITZER_SHELL.explosionRadius();
            double neighborPadding = Math.max(AoETargetingHelper.NON_HEAVY_CLUSTER_RADIUS, splashRadius);
            AABB scanBox = this.mech.getBoundingBox().inflate(
                    HOWITZER_MAX_RANGE + neighborPadding,
                    24.0D + AoETargetingHelper.NON_HEAVY_CLUSTER_RADIUS,
                    HOWITZER_MAX_RANGE + neighborPadding
            );
            List<LivingEntity> allHostileGround = serverLevel.getEntitiesOfClass(
                    LivingEntity.class,
                    scanBox,
                    c -> AoETargetingHelper.isCountableHostileUnit(this.mech, myFaction, c, true)
            );
            if (allHostileGround.isEmpty()) {
                return null;
            }
            LivingEntity best = null;
            double bestScore = -Double.MAX_VALUE;
            for (LivingEntity c : allHostileGround) {
                double d2 = this.mech.distanceToSqr(c);
                if (d2 < HOWITZER_MIN_RANGE * HOWITZER_MIN_RANGE || d2 > HOWITZER_MAX_RANGE * HOWITZER_MAX_RANGE) {
                    continue;
                }
                Vec3 horiz = new Vec3(c.getX() - this.mech.getX(), 0.0D, c.getZ() - this.mech.getZ());
                if (horiz.lengthSqr() > 1.0E-4D && bodyFwd.dot(horiz.normalize()) < sectorCos) {
                    continue;
                }
                int denseClusterCount = AoETargetingHelper.countHostileUnitsInRadius(
                        c,
                        allHostileGround,
                        AoETargetingHelper.NON_HEAVY_CLUSTER_RADIUS_SQR
                );
                if (!AoETargetingHelper.isQualifiedAoETarget(c, denseClusterCount)) {
                    continue;
                }
                int splashNeighbors = Math.max(
                        0,
                        AoETargetingHelper.countHostileUnitsInRadius(
                                c,
                                allHostileGround,
                                splashRadius * splashRadius
                        ) - 1
                );
                int denseNeighbors = Math.max(0, denseClusterCount - 1);
                double score = splashNeighbors * 28.0D
                        + denseNeighbors * 10.0D
                        + (UnitTagHelper.isStructure(c) ? 48.0D : 0.0D)
                        + ((UnitTagHelper.hasTag(c, UnitTag.ARMORED) || UnitTagHelper.hasTag(c, UnitTag.MASSIVE)) ? 26.0D : 0.0D)
                        + (UnitTagHelper.hasTag(c, UnitTag.INFANTRY) ? 10.0D : 0.0D)
                        + (c == primaryTarget ? 10.0D : 0.0D)
                        - Math.sqrt(d2) * 0.20D;
                if (score > bestScore) {
                    bestScore = score;
                    best = c;
                }
            }
            return best;
        }

        private void tickShoulderAntiMateriel(ServerLevel serverLevel, @Nullable LivingEntity primaryTarget) {
            LivingEntity target = this.pickAntiMaterielTarget(serverLevel, primaryTarget);
            if (target == null) {
                this.antiMaterielChargeTimer = 0;
                this.mech.entityData.set(DATA_SHOULDER_CHARGING, false);
                this.mech.relaxShoulderGimbal();
                return;
            }

            Vec3 pivot = this.mech.getShoulderWeaponPivotPos(MechWeaponKind.SHOULDER_ANTI_MATERIEL);
            Vec3 delta = target.getBoundingBox().getCenter().subtract(pivot);
            double horizDist = Math.sqrt(delta.x * delta.x + delta.z * delta.z);
            float worldYaw = (float) (Mth.atan2(-delta.x, delta.z) * Mth.RAD_TO_DEG);
            float desiredRelYaw = Mth.clamp(Mth.wrapDegrees(worldYaw - this.mech.yBodyRot), -AM_MAX_REL_YAW_DEG, AM_MAX_REL_YAW_DEG);
            float desiredPitch = Mth.clamp(
                    (float) (-Mth.atan2(delta.y, Math.max(1.0E-4D, horizDist)) * Mth.RAD_TO_DEG),
                    AM_MIN_PITCH_DEG,
                    AM_MAX_PITCH_DEG
            );

            float nextYaw = Mth.approachDegrees(this.mech.getShoulderRelYaw(), desiredRelYaw, 11.0F);
            float nextPitch = Mth.approachDegrees(this.mech.getShoulderPitch(), desiredPitch, 10.0F);
            this.mech.entityData.set(DATA_SHOULDER_REL_YAW, nextYaw);
            this.mech.entityData.set(DATA_SHOULDER_PITCH, nextPitch);

            boolean aligned = Math.abs(Mth.wrapDegrees(desiredRelYaw - nextYaw)) <= 4.0F
                    && Math.abs(desiredPitch - nextPitch) <= 4.0F;
            if (!aligned || this.antiMaterielCooldown > 0) {
                this.antiMaterielChargeTimer = 0;
                this.mech.entityData.set(DATA_SHOULDER_CHARGING, false);
                return;
            }

            this.mech.entityData.set(DATA_SHOULDER_CHARGING, true);
            if (this.antiMaterielChargeTimer == 0) {
                serverLevel.playSound(null, pivot.x, pivot.y, pivot.z,
                        SoundEvents.BEACON_ACTIVATE, SoundSource.HOSTILE, 0.75F, 1.85F);
            }
            if (this.antiMaterielChargeTimer % 2 == 0) {
                Vec3 muzzle = pivot.add(this.mech.getShoulderAimDirection().scale(1.5625D));
                serverLevel.sendParticles(ParticleTypes.ELECTRIC_SPARK, muzzle.x, muzzle.y, muzzle.z,
                        2, 0.06D, 0.06D, 0.06D, 0.03D);
            }
            this.antiMaterielChargeTimer++;
            if (this.antiMaterielChargeTimer >= AM_CHARGE_TICKS) {
                this.antiMaterielChargeTimer = 0;
                this.mech.entityData.set(DATA_SHOULDER_CHARGING, false);
                this.mech.fireShoulderAntiMateriel(serverLevel);
                this.antiMaterielCooldown = AM_COOLDOWN_TICKS;
            }
        }

        @Nullable
        private LivingEntity pickAntiMaterielTarget(ServerLevel serverLevel, @Nullable LivingEntity primaryTarget) {
            Vec3 bodyFwd = Vec3.directionFromRotation(0.0F, this.mech.yBodyRot).normalize();
            double sectorCos = Math.cos(Math.toRadians(65.0D));
            AABB scanBox = this.mech.getBoundingBox().inflate(AM_MAX_RANGE, 24.0D, AM_MAX_RANGE);
            List<LivingEntity> candidates = serverLevel.getEntitiesOfClass(LivingEntity.class, scanBox, c -> {
                if (c == this.mech || !c.isAlive() || c.isSpectator()) {
                    return false;
                }
                if (!this.mech.getFaction().isHostileTo(IFactionUnit.resolveFaction(c))) {
                    return false;
                }
                double d2 = this.mech.distanceToSqr(c);
                if (d2 < AM_MIN_RANGE * AM_MIN_RANGE || d2 > AM_MAX_RANGE * AM_MAX_RANGE) {
                    return false;
                }
                Vec3 horiz = new Vec3(c.getX() - this.mech.getX(), 0.0D, c.getZ() - this.mech.getZ());
                if (horiz.lengthSqr() > 1.0E-4D && bodyFwd.dot(horiz.normalize()) < sectorCos) {
                    return false;
                }
                return this.mech.getSensing().hasLineOfSight(c);
            });

            if (candidates.isEmpty()) {
                return null;
            }
            LivingEntity best = null;
            double bestScore = -Double.MAX_VALUE;
            for (LivingEntity c : candidates) {
                boolean isShielded = UnitTagHelper.isActivelyShielded(c) || c.isBlocking();
                double score = (UnitTagHelper.hasTag(c, UnitTag.MASSIVE) ? 85.0D : 0.0D)
                        + (UnitTagHelper.hasTag(c, UnitTag.ARMORED) ? 65.0D : 0.0D)
                        + (UnitTagHelper.isStructure(c) ? 55.0D : 0.0D)
                        + (isShielded ? 55.0D : 0.0D)
                        + (UnitTagHelper.isAir(c) ? 25.0D : 0.0D)
                        + c.getMaxHealth() * 0.25D
                        + (c.getId() == this.shoulderTargetId ? 15.0D : 0.0D)
                        + (c == primaryTarget ? 6.0D : 0.0D)
                        - Math.sqrt(this.mech.distanceToSqr(c)) * 0.30D;
                if (score > bestScore) {
                    bestScore = score;
                    best = c;
                }
            }
            if (best != null) {
                this.shoulderTargetId = best.getId();
            }
            return best;
        }

        private void commitSalvoPlan(List<LivingEntity> qualifiedPool) {
            this.plannedSalvoTargetIds = this.mech.allocateSixSalvoTargets(qualifiedPool);
            this.committedSalvoTargetIds.clear();
            for (LivingEntity candidate : qualifiedPool) {
                this.committedSalvoTargetIds.add(candidate.getId());
            }
        }

        private void abortPreFireSalvo(ServerLevel serverLevel) {
            this.salvoRemaining = 0;
            this.salvoFiredCount = 0;
            this.committedSalvoTargetIds.clear();
            this.mech.beginMissileStowing(serverLevel, false);
        }

        private void beginMissileSalvo(ServerLevel serverLevel, List<LivingEntity> pool) {
            this.commitSalvoPlan(pool);
            this.firedCountByTargetId.clear();
            this.salvoFiredCount = 0;
            this.nextTubeIndex = 0;
            this.salvoRemaining = MISSILE_SALVO_SIZE;
            this.missilePhaseTimer = MISSILE_OPEN_TICKS;
            this.mech.entityData.set(DATA_MISSILE_PHASE, MISSILE_PHASE_OPENING);
            this.mech.rightArm.resetCombatState(this.mech.entityData);
            this.mech.leftArm.resetCombatState(this.mech.entityData);
            this.mech.getNavigation().stop();
            serverLevel.playSound(null, this.mech.getX(), this.mech.getY() + 2.6D, this.mech.getZ(),
                    SoundEvents.IRON_DOOR_OPEN, SoundSource.HOSTILE, 1.0F, 0.75F);
        }

        @Nullable
        private LivingEntity resolveSalvoFocusTarget(ServerLevel serverLevel) {
            int tube = Mth.clamp(this.nextTubeIndex, 0, MISSILE_SALVO_SIZE - 1);
            Entity planned = serverLevel.getEntity(this.plannedSalvoTargetIds[tube]);
            if (planned instanceof LivingEntity living && living.isAlive() && !living.isSpectator()) {
                return living;
            }
            List<LivingEntity> livePool = this.mech.scanMissileTargetPool(serverLevel);
            if (!livePool.isEmpty()) {
                return livePool.get(0);
            }
            if (this.salvoFiredCount > 0) {
                for (int committedId : this.committedSalvoTargetIds) {
                    Entity committed = serverLevel.getEntity(committedId);
                    if (committed instanceof LivingEntity living && living.isAlive() && !living.isSpectator()) {
                        return living;
                    }
                }
            }
            return null;
        }

        @Nullable
        private LivingEntity resolveOrReplaceTubeTarget(ServerLevel serverLevel, int tubeIdx) {
            Vec3 podFwd = Vec3.directionFromRotation(0.0F, this.mech.yBodyRot).normalize();
            Vec3 apexPos = this.mech.getMissileApexPos();
            Entity planned = serverLevel.getEntity(this.plannedSalvoTargetIds[tubeIdx]);
            if (planned instanceof LivingEntity living
                    && this.mech.isValidMissileCandidate(serverLevel, podFwd, apexPos, living)) {
                return living;
            }
            List<LivingEntity> livePool = this.mech.scanMissileTargetPool(serverLevel);
            if (!livePool.isEmpty()) {
                return livePool.stream()
                        .min(Comparator.comparingInt((LivingEntity e) -> this.firedCountByTargetId.getOrDefault(e.getId(), 0)))
                        .orElse(livePool.get(0));
            }
            if (this.salvoFiredCount > 0) {
                List<LivingEntity> committedPool = new ArrayList<>();
                for (int committedId : this.committedSalvoTargetIds) {
                    Entity committed = serverLevel.getEntity(committedId);
                    if (committed instanceof LivingEntity living
                            && this.mech.isValidMissileCandidate(serverLevel, podFwd, apexPos, living)) {
                        committedPool.add(living);
                    }
                }
                if (!committedPool.isEmpty()) {
                    return committedPool.stream()
                            .min(Comparator.comparingInt((LivingEntity e) -> this.firedCountByTargetId.getOrDefault(e.getId(), 0)))
                            .orElse(committedPool.get(0));
                }
            }
            return null;
        }

        private void tickMissileLifecycle(ServerLevel serverLevel, byte phase) {
            switch (phase) {
                case MISSILE_PHASE_OPENING -> {
                    if (!this.mech.hasMissileOverheadClearance(serverLevel)) {
                        this.abortPreFireSalvo(serverLevel);
                        return;
                    }
                    List<LivingEntity> livePool = this.mech.scanMissileTargetPool(serverLevel);
                    if (livePool.isEmpty()) {
                        this.abortPreFireSalvo(serverLevel);
                        return;
                    }
                    this.missilePhaseTimer--;
                    if (this.missilePhaseTimer <= 0) {
                        this.commitSalvoPlan(livePool);
                        this.mech.entityData.set(DATA_MISSILE_PHASE, MISSILE_PHASE_ELEVATING);
                        this.missilePhaseTimer = MISSILE_ELEVATE_TICKS;
                        serverLevel.playSound(null, this.mech.getX(), this.mech.getY() + 2.6D, this.mech.getZ(),
                                SoundEvents.PISTON_EXTEND, SoundSource.HOSTILE, 0.90F, 1.15F);
                    }
                }
                case MISSILE_PHASE_ELEVATING -> {
                    if (!this.mech.hasMissileOverheadClearance(serverLevel)) {
                        this.abortPreFireSalvo(serverLevel);
                        return;
                    }
                    List<LivingEntity> livePool = this.mech.scanMissileTargetPool(serverLevel);
                    if (livePool.isEmpty()) {
                        this.abortPreFireSalvo(serverLevel);
                        return;
                    }
                    this.missilePhaseTimer--;
                    if (this.missilePhaseTimer <= 0) {
                        this.commitSalvoPlan(livePool);
                        this.mech.entityData.set(DATA_MISSILE_PHASE, MISSILE_PHASE_FIRING);
                        this.salvoRemaining = MISSILE_SALVO_SIZE;
                        this.salvoFiredCount = 0;
                        this.salvoDelay = 2;
                        this.nextTubeIndex = 0;
                    }
                }
                case MISSILE_PHASE_FIRING -> {
                    if (this.salvoFiredCount == 0) {
                        if (!this.mech.hasMissileOverheadClearance(serverLevel)) {
                            this.abortPreFireSalvo(serverLevel);
                            return;
                        }
                        List<LivingEntity> livePool = this.mech.scanMissileTargetPool(serverLevel);
                        if (livePool.isEmpty()) {
                            this.abortPreFireSalvo(serverLevel);
                            return;
                        }
                        if (this.salvoDelay > 0) {
                            this.salvoDelay--;
                            return;
                        }
                        this.commitSalvoPlan(livePool);
                        LivingEntity tubeTarget = this.resolveOrReplaceTubeTarget(serverLevel, this.nextTubeIndex);
                        if (tubeTarget == null) {
                            this.abortPreFireSalvo(serverLevel);
                            return;
                        }
                        this.mech.triggerAnim("missile_controller", "missile_salvo");
                        this.mech.launchSalvoMissile(serverLevel, tubeTarget, this.nextTubeIndex);
                        this.salvoFiredCount++;
                        this.firedCountByTargetId.merge(tubeTarget.getId(), 1, Integer::sum);
                        this.nextTubeIndex = (this.nextTubeIndex + 1) % MISSILE_SALVO_SIZE;
                        this.salvoRemaining--;
                        this.salvoDelay = MISSILE_INTERVAL_TICKS;
                        return;
                    }
                    if (this.salvoDelay > 0) {
                        this.salvoDelay--;
                    } else if (this.salvoRemaining > 0) {
                        LivingEntity tubeTarget = this.resolveOrReplaceTubeTarget(serverLevel, this.nextTubeIndex);
                        if (tubeTarget == null) {
                            this.salvoRemaining = 0;
                            this.committedSalvoTargetIds.clear();
                            this.mech.beginMissileStowing(serverLevel, true);
                            return;
                        }
                        this.mech.launchSalvoMissile(serverLevel, tubeTarget, this.nextTubeIndex);
                        this.salvoFiredCount++;
                        this.firedCountByTargetId.merge(tubeTarget.getId(), 1, Integer::sum);
                        this.nextTubeIndex = (this.nextTubeIndex + 1) % MISSILE_SALVO_SIZE;
                        this.salvoRemaining--;
                        this.salvoDelay = MISSILE_INTERVAL_TICKS;
                        if (this.salvoRemaining <= 0) {
                            this.committedSalvoTargetIds.clear();
                            this.mech.beginMissileStowing(serverLevel, true);
                        }
                    }
                }
                default -> {
                    this.committedSalvoTargetIds.clear();
                    this.mech.beginMissileStowing(serverLevel, this.salvoFiredCount > 0);
                }
            }
        }
    }
}
