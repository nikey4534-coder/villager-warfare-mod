package com.villagerwarfare.entity.mech;

import com.villagerwarfare.VillagerWarfareMod;
import com.villagerwarfare.ai.FactionNearestTargetGoal;
import com.villagerwarfare.combat.AoETargetingHelper;
import com.villagerwarfare.combat.BallisticsMath;
import com.villagerwarfare.combat.ChainfistBehavior;
import com.villagerwarfare.combat.CombatFacingGuard;
import com.villagerwarfare.combat.ControlTenacityHelper;
import com.villagerwarfare.combat.CustomExplosion;
import com.villagerwarfare.combat.MachineDestructionHelper;
import com.villagerwarfare.combat.MechMeleePolicy;
import com.villagerwarfare.combat.RaycastHelper;
import com.villagerwarfare.combat.UnitTag;
import com.villagerwarfare.combat.UnitTagHelper;
import com.villagerwarfare.config.ModServerConfig;
import com.villagerwarfare.entity.common.Faction;
import com.villagerwarfare.entity.common.IFactionUnit;
import com.villagerwarfare.entity.projectile.BaseShellEntity;
import com.villagerwarfare.entity.projectile.GuidedMissileEntity;
import com.villagerwarfare.entity.projectile.ShellStats;
import com.villagerwarfare.item.mech.MechChassisSpec;
import com.villagerwarfare.item.mech.MechSlotType;
import com.villagerwarfare.item.mech.MechWeaponKind;
import com.villagerwarfare.network.S2CArtilleryBeaconPayload;
import com.villagerwarfare.network.S2CMachineDestructionPayload;
import com.villagerwarfare.registry.ModDamageTypes;
import com.villagerwarfare.registry.ModParticles;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.util.Mth;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.goal.FloatGoal;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.entity.ai.goal.LookAtPlayerGoal;
import net.minecraft.world.entity.ai.goal.RandomLookAroundGoal;
import net.minecraft.world.entity.ai.goal.WaterAvoidingRandomStrollGoal;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.neoforged.neoforge.network.PacketDistributor;
import org.jetbrains.annotations.Nullable;
import software.bernie.geckolib.animatable.instance.AnimatableInstanceCache;
import software.bernie.geckolib.animation.AnimatableManager;
import software.bernie.geckolib.animation.AnimationController;
import software.bernie.geckolib.animation.PlayState;
import software.bernie.geckolib.animation.RawAnimation;
import software.bernie.geckolib.util.GeckoLibUtil;

/**
 * Bastion Heavy Mech ([重] 堡垒重装机甲):
 * Heavy firepower anchor & mobile siege platform with 5 modular slots
 * (Right Arm, Left Arm, Left Shoulder, Right Shoulder, Dorsal Back Deploy Slot).
 * Uses Anchor/Deploy mode to lock down with hydraulic outriggers, expand firing arcs,
 * buff shoulder range/cooldown, and deploy its exclusive dorsal heavy weapon.
 * Balanced by slow mobility/turn rate, deploy transition windows, and a 1.5x rear ±60° exhaust weakpoint.
 */
public class BastionMechEntity extends AbstractModularMechEntity {
    public static final int SLOT_RIGHT_ARM = 0;
    public static final int SLOT_LEFT_ARM = 1;
    public static final int SLOT_LEFT_SHOULDER = 2;
    public static final int SLOT_RIGHT_SHOULDER = 3;
    public static final int SLOT_BACK_DEPLOY = 4;

    public static final byte DEPLOY_STOWED = 0;
    public static final byte DEPLOY_DEPLOYING = 1;
    public static final byte DEPLOY_ANCHORED = 2;
    public static final byte DEPLOY_UNDEPLOYING = 3;
    public static final int DEPLOY_TRANSITION_TICKS = 30;
    public static final float DEPLOY_PELVIS_DROP_PX = 2.0F;
    public static final double DEPLOY_PELVIS_DROP_BLOCKS = 0.125D;

    public static final byte MISSILE_PHASE_COOLDOWN = 0;
    public static final byte MISSILE_PHASE_OPENING = 1;
    public static final byte MISSILE_PHASE_ELEVATING = 2;
    public static final byte MISSILE_PHASE_FIRING = 3;
    public static final byte MISSILE_PHASE_STOWING = 4;

    public static final byte CHAIN_STATE_IDLE = ChainfistBehavior.STATE_IDLE;

    private static final float MAX_POD_ELEV_RAD = 38.0F * Mth.DEG_TO_RAD;
    private static final float BACK_MAX_REL_YAW_DEG = 115.0F;
    private static final double REAR_WEAKPOINT_COS_HALF = 0.5D; // cos(60°) -> ±60° rear blind spot

    private static final ResourceLocation ANCHOR_ARMOR_MOD_ID = VillagerWarfareMod.id("bastion_anchor_armor");
    private static final ResourceLocation ANCHOR_TOUGHNESS_MOD_ID = VillagerWarfareMod.id("bastion_anchor_toughness");
    private static final ResourceLocation ANCHOR_KB_MOD_ID = VillagerWarfareMod.id("bastion_anchor_knockback");

    // -------------------------------------------------------------------------
    // Synched EntityData
    // -------------------------------------------------------------------------
    private static final EntityDataAccessor<Byte> DATA_DEPLOY_STATE =
            SynchedEntityData.defineId(BastionMechEntity.class, EntityDataSerializers.BYTE);
    private static final EntityDataAccessor<Float> DATA_DEPLOY_PROGRESS =
            SynchedEntityData.defineId(BastionMechEntity.class, EntityDataSerializers.FLOAT);

    private static final EntityDataAccessor<Byte> DATA_RIGHT_ARM_WEAPON =
            SynchedEntityData.defineId(BastionMechEntity.class, EntityDataSerializers.BYTE);
    private static final EntityDataAccessor<Byte> DATA_LEFT_ARM_WEAPON =
            SynchedEntityData.defineId(BastionMechEntity.class, EntityDataSerializers.BYTE);
    private static final EntityDataAccessor<Byte> DATA_LEFT_SHOULDER_WEAPON =
            SynchedEntityData.defineId(BastionMechEntity.class, EntityDataSerializers.BYTE);
    private static final EntityDataAccessor<Byte> DATA_RIGHT_SHOULDER_WEAPON =
            SynchedEntityData.defineId(BastionMechEntity.class, EntityDataSerializers.BYTE);
    private static final EntityDataAccessor<Byte> DATA_BACK_WEAPON =
            SynchedEntityData.defineId(BastionMechEntity.class, EntityDataSerializers.BYTE);

    private static final EntityDataAccessor<Boolean> DATA_RIGHT_ACTIVE =
            SynchedEntityData.defineId(BastionMechEntity.class, EntityDataSerializers.BOOLEAN);
    private static final EntityDataAccessor<Boolean> DATA_RIGHT_FIRING =
            SynchedEntityData.defineId(BastionMechEntity.class, EntityDataSerializers.BOOLEAN);
    private static final EntityDataAccessor<Float> DATA_RIGHT_REL_YAW =
            SynchedEntityData.defineId(BastionMechEntity.class, EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Float> DATA_RIGHT_PITCH =
            SynchedEntityData.defineId(BastionMechEntity.class, EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Float> DATA_RIGHT_HEAT =
            SynchedEntityData.defineId(BastionMechEntity.class, EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Boolean> DATA_RIGHT_OVERHEATED =
            SynchedEntityData.defineId(BastionMechEntity.class, EntityDataSerializers.BOOLEAN);
    private static final EntityDataAccessor<Integer> DATA_RIGHT_FIRE_SEQ =
            SynchedEntityData.defineId(BastionMechEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Byte> DATA_RIGHT_CHAIN_STATE =
            SynchedEntityData.defineId(BastionMechEntity.class, EntityDataSerializers.BYTE);
    private static final EntityDataAccessor<Float> DATA_RIGHT_CHAIN_RAMP =
            SynchedEntityData.defineId(BastionMechEntity.class, EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Integer> DATA_RIGHT_SAW_TARGET_ID =
            SynchedEntityData.defineId(BastionMechEntity.class, EntityDataSerializers.INT);

    private static final EntityDataAccessor<Boolean> DATA_LEFT_ACTIVE =
            SynchedEntityData.defineId(BastionMechEntity.class, EntityDataSerializers.BOOLEAN);
    private static final EntityDataAccessor<Boolean> DATA_LEFT_FIRING =
            SynchedEntityData.defineId(BastionMechEntity.class, EntityDataSerializers.BOOLEAN);
    private static final EntityDataAccessor<Float> DATA_LEFT_REL_YAW =
            SynchedEntityData.defineId(BastionMechEntity.class, EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Float> DATA_LEFT_PITCH =
            SynchedEntityData.defineId(BastionMechEntity.class, EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Float> DATA_LEFT_HEAT =
            SynchedEntityData.defineId(BastionMechEntity.class, EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Boolean> DATA_LEFT_OVERHEATED =
            SynchedEntityData.defineId(BastionMechEntity.class, EntityDataSerializers.BOOLEAN);
    private static final EntityDataAccessor<Integer> DATA_LEFT_FIRE_SEQ =
            SynchedEntityData.defineId(BastionMechEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Byte> DATA_LEFT_CHAIN_STATE =
            SynchedEntityData.defineId(BastionMechEntity.class, EntityDataSerializers.BYTE);
    private static final EntityDataAccessor<Float> DATA_LEFT_CHAIN_RAMP =
            SynchedEntityData.defineId(BastionMechEntity.class, EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Integer> DATA_LEFT_SAW_TARGET_ID =
            SynchedEntityData.defineId(BastionMechEntity.class, EntityDataSerializers.INT);

    private static final EntityDataAccessor<Byte> DATA_LS_MISSILE_PHASE =
            SynchedEntityData.defineId(BastionMechEntity.class, EntityDataSerializers.BYTE);
    private static final EntityDataAccessor<Float> DATA_LS_REL_YAW =
            SynchedEntityData.defineId(BastionMechEntity.class, EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Float> DATA_LS_PITCH =
            SynchedEntityData.defineId(BastionMechEntity.class, EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Integer> DATA_LS_FIRE_SEQ =
            SynchedEntityData.defineId(BastionMechEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Boolean> DATA_LS_CHARGING =
            SynchedEntityData.defineId(BastionMechEntity.class, EntityDataSerializers.BOOLEAN);

    private static final EntityDataAccessor<Byte> DATA_RS_MISSILE_PHASE =
            SynchedEntityData.defineId(BastionMechEntity.class, EntityDataSerializers.BYTE);
    private static final EntityDataAccessor<Float> DATA_RS_REL_YAW =
            SynchedEntityData.defineId(BastionMechEntity.class, EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Float> DATA_RS_PITCH =
            SynchedEntityData.defineId(BastionMechEntity.class, EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Integer> DATA_RS_FIRE_SEQ =
            SynchedEntityData.defineId(BastionMechEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Boolean> DATA_RS_CHARGING =
            SynchedEntityData.defineId(BastionMechEntity.class, EntityDataSerializers.BOOLEAN);

    private static final EntityDataAccessor<Float> DATA_BACK_REL_YAW =
            SynchedEntityData.defineId(BastionMechEntity.class, EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Float> DATA_BACK_PITCH =
            SynchedEntityData.defineId(BastionMechEntity.class, EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Integer> DATA_BACK_FIRE_SEQ =
            SynchedEntityData.defineId(BastionMechEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> DATA_BACK_CHARGE_TICKS =
            SynchedEntityData.defineId(BastionMechEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Float> DATA_BACK_LASER_LEN =
            SynchedEntityData.defineId(BastionMechEntity.class, EntityDataSerializers.FLOAT);

    private static final RawAnimation IDLE_ANIM = RawAnimation.begin().thenLoop("animation.bastion_mech.idle");
    private static final RawAnimation FIRE_GATLING_ANIM = RawAnimation.begin().thenLoop("animation.bastion_mech.fire_gatling");
    private static final RawAnimation MISSILE_SALVO_ANIM = RawAnimation.begin().thenPlay("animation.bastion_mech.missile_salvo");
    private static final RawAnimation MELEE_SLAM_LEFT_ANIM = RawAnimation.begin().thenPlay("animation.bastion_mech.melee_slam_left");
    private static final RawAnimation MELEE_SLAM_RIGHT_ANIM = RawAnimation.begin().thenPlay("animation.bastion_mech.melee_slam_right");

    // -------------------------------------------------------------------------
    // Combat Constants
    // -------------------------------------------------------------------------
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
    private static final int MISSILE_STAGGER_TICKS = 36;
    private static final double MISSILE_MIN_LIGHT_RANGE = 12.0D;
    private static final double MISSILE_MIN_HEAVY_RANGE = 9.0D;
    private static final double MISSILE_MAX_RANGE = 54.0D;
    private static final double MISSILE_CLEARANCE_DIST = 4.2D;
    private static final double MISSILE_APEX_DIST = 4.6D;

    private static final int HOWITZER_COOLDOWN_TICKS = 75;
    private static final double HOWITZER_MIN_RANGE = 10.0D;
    private static final double HOWITZER_MAX_RANGE = 56.0D;
    private static final float HOWITZER_MIN_PITCH_DEG = -52.0F;
    private static final float HOWITZER_MAX_PITCH_DEG = 18.0F;

    private static final int AM_COOLDOWN_TICKS = 64;
    private static final int AM_CHARGE_TICKS = 10;
    private static final double AM_MIN_RANGE = 6.0D;
    private static final double AM_MAX_RANGE = 60.0D;
    private static final float AM_MIN_PITCH_DEG = -40.0F;
    private static final float AM_MAX_PITCH_DEG = 35.0F;

    private static final int RAILGUN_CHARGE_TICKS = 50;
    private static final int RAILGUN_LOCK_START_TICK = 38;
    private static final int RAILGUN_COOLDOWN_TICKS = 140;
    private static final double RAILGUN_MIN_RANGE = 10.0D;
    private static final double RAILGUN_MAX_RANGE = 78.0D;

    private static final int SIEGE_CANNON_COOLDOWN_TICKS = 120;
    private static final double SIEGE_CANNON_MIN_RANGE = 14.0D;
    private static final double SIEGE_CANNON_MAX_RANGE = 76.0D;

    private static final int SAT_ROCKET_SALVO_SIZE = 12;
    private static final int SAT_ROCKET_INTERVAL_TICKS = 2;
    private static final int SAT_ROCKET_COOLDOWN_TICKS = 150;
    private static final double SAT_ROCKET_MIN_RANGE = 12.0D;
    private static final double SAT_ROCKET_MAX_RANGE = 68.0D;

    private static final int BEACON_WARNING_TICKS = 50;
    private static final int BEACON_LAUNCH_REMAINING = 8;
    private static final int BEACON_COOLDOWN_TICKS = 170;
    private static final double BEACON_MIN_RANGE = 14.0D;
    private static final double BEACON_MAX_RANGE = 80.0D;

    private static final int MELEE_COOLDOWN_TICKS = 32;
    private static final double MELEE_AOE_RANGE = 4.6D;
    private static final double MELEE_CONE_COS_HALF = 0.5D;
    private static final float SEISMIC_HAMMER_DAMAGE = 34.0F;
    private static final int SEISMIC_HAMMER_COOLDOWN_TICKS = 48;
    private static final double SEISMIC_HAMMER_RANGE = 4.5D;
    private static final double SEISMIC_SHOCKWAVE_RADIUS = 4.4D;
    private static final float PILE_BUNKER_DAMAGE = 48.0F;
    private static final int PILE_BUNKER_COOLDOWN_TICKS = 76;
    private static final double PILE_BUNKER_RANGE = 4.2D;

    private final AnimatableInstanceCache animCache = GeckoLibUtil.createInstanceCache(this);

    private final ArmRuntime rightArm = new ArmRuntime(
            1, -25.0F, 48.0F, -32.0F, 105.0F,
            DATA_RIGHT_ARM_WEAPON, DATA_RIGHT_ACTIVE, DATA_RIGHT_FIRING, DATA_RIGHT_REL_YAW, DATA_RIGHT_PITCH,
            DATA_RIGHT_HEAT, DATA_RIGHT_OVERHEATED, DATA_RIGHT_FIRE_SEQ, DATA_RIGHT_CHAIN_STATE, DATA_RIGHT_CHAIN_RAMP,
            DATA_RIGHT_SAW_TARGET_ID, () -> this.entityData, () -> this.getRightArmWeapon() == MechWeaponKind.ARM_CHAINFIST
    );
    private final ArmRuntime leftArm = new ArmRuntime(
            -1, -48.0F, 25.0F, -105.0F, 32.0F,
            DATA_LEFT_ARM_WEAPON, DATA_LEFT_ACTIVE, DATA_LEFT_FIRING, DATA_LEFT_REL_YAW, DATA_LEFT_PITCH,
            DATA_LEFT_HEAT, DATA_LEFT_OVERHEATED, DATA_LEFT_FIRE_SEQ, DATA_LEFT_CHAIN_STATE, DATA_LEFT_CHAIN_RAMP,
            DATA_LEFT_SAW_TARGET_ID, () -> this.entityData, () -> this.getLeftArmWeapon() == MechWeaponKind.ARM_CHAINFIST
    );

    private final ShoulderRuntime leftShoulder = new ShoulderRuntime(
            -1, -55.0F, 35.0F, -115.0F, 45.0F,
            DATA_LS_MISSILE_PHASE, DATA_LS_REL_YAW, DATA_LS_PITCH, DATA_LS_FIRE_SEQ, DATA_LS_CHARGING
    );
    private final ShoulderRuntime rightShoulder = new ShoulderRuntime(
            1, -35.0F, 55.0F, -45.0F, 115.0F,
            DATA_RS_MISSILE_PHASE, DATA_RS_REL_YAW, DATA_RS_PITCH, DATA_RS_FIRE_SEQ, DATA_RS_CHARGING
    );

    private boolean destructionTriggered = false;
    private boolean combatBodyLockActive = false;
    private float lockedCombatBodyYaw = 0.0F;
    private int deployTimerTicks = 0;
    private int recentRearWeakpointHitsTicks = 0;
    private int globalMissileStaggerCooldown = 0;
    private int serverMeleeAnimTicks = 0;

    // Active Beacon-Guided Artillery strike state (independent so cooldown ticks cleanly)
    private int activeBeaconId = -1;
    private Vec3 activeBeaconPos = Vec3.ZERO;
    private int activeBeaconRemainingTicks = 0;
    private boolean activeBeaconLaunched = false;
    private boolean activeBeaconDirectFallback = false;

    // Client interpolation state
    private float prevDeployProgress = 0.0F;
    private float clientDeployProgress = 0.0F;
    private float prevBackRelYaw = 0.0F;
    private float clientBackRelYaw = 0.0F;
    private float prevBackPitch = 0.0F;
    private float clientBackPitch = 0.0F;
    private float prevBackRecoil = 0.0F;
    private float backRecoil = 0.0F;
    private int lastBackFireSeq = 0;
    private float prevStridePhase = 0.0F;
    private float stridePhase = 0.0F;
    private float prevStrideAmplitude = 0.0F;
    private float strideAmplitude = 0.0F;
    private int clientLeftMeleeTicks = 0;
    private int clientRightMeleeTicks = 0;

    public BastionMechEntity(EntityType<? extends BastionMechEntity> entityType, Level level) {
        super(entityType, level);
        this.xpReward = 40;
    }

    @Override
    public MechChassisSpec getChassisSpec() {
        return MechChassisSpec.BASTION_MECH;
    }

    @Override
    public MechWeaponKind getSlotWeapon(int slotIndex) {
        return switch (slotIndex) {
            case SLOT_RIGHT_ARM -> this.getRightArmWeapon();
            case SLOT_LEFT_ARM -> this.getLeftArmWeapon();
            case SLOT_LEFT_SHOULDER -> this.getLeftShoulderWeapon();
            case SLOT_RIGHT_SHOULDER -> this.getRightShoulderWeapon();
            case SLOT_BACK_DEPLOY -> this.getBackWeapon();
            default -> MechWeaponKind.NONE;
        };
    }

    public static AttributeSupplier.Builder createAttributes() {
        return AbstractModularMechEntity.createMobAttributes()
                .add(Attributes.MAX_HEALTH, 400.0D)
                .add(Attributes.ARMOR, 22.0D)
                .add(Attributes.ARMOR_TOUGHNESS, 10.0D)
                .add(Attributes.KNOCKBACK_RESISTANCE, 0.96D)
                .add(Attributes.MOVEMENT_SPEED, 0.155D)
                .add(Attributes.FOLLOW_RANGE, 80.0D)
                .add(Attributes.STEP_HEIGHT, 1.1F);
    }

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder builder) {
        super.defineSynchedData(builder);
        builder.define(DATA_DEPLOY_STATE, DEPLOY_STOWED);
        builder.define(DATA_DEPLOY_PROGRESS, 0.0F);

        builder.define(DATA_RIGHT_ARM_WEAPON, MechWeaponKind.NONE.id());
        builder.define(DATA_LEFT_ARM_WEAPON, MechWeaponKind.NONE.id());
        builder.define(DATA_LEFT_SHOULDER_WEAPON, MechWeaponKind.NONE.id());
        builder.define(DATA_RIGHT_SHOULDER_WEAPON, MechWeaponKind.NONE.id());
        builder.define(DATA_BACK_WEAPON, MechWeaponKind.NONE.id());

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

        builder.define(DATA_LS_MISSILE_PHASE, MISSILE_PHASE_COOLDOWN);
        builder.define(DATA_LS_REL_YAW, 0.0F);
        builder.define(DATA_LS_PITCH, 0.0F);
        builder.define(DATA_LS_FIRE_SEQ, 0);
        builder.define(DATA_LS_CHARGING, false);

        builder.define(DATA_RS_MISSILE_PHASE, MISSILE_PHASE_COOLDOWN);
        builder.define(DATA_RS_REL_YAW, 0.0F);
        builder.define(DATA_RS_PITCH, 0.0F);
        builder.define(DATA_RS_FIRE_SEQ, 0);
        builder.define(DATA_RS_CHARGING, false);

        builder.define(DATA_BACK_REL_YAW, 0.0F);
        builder.define(DATA_BACK_PITCH, 0.0F);
        builder.define(DATA_BACK_FIRE_SEQ, 0);
        builder.define(DATA_BACK_CHARGE_TICKS, 0);
        builder.define(DATA_BACK_LASER_LEN, 0.0F);
    }

    @Override
    protected void registerGoals() {
        this.goalSelector.addGoal(0, new FloatGoal(this));
        this.goalSelector.addGoal(2, new BastionCombatGoal(this));
        this.goalSelector.addGoal(5, new WaterAvoidingRandomStrollGoal(this, 0.72D) {
            @Override
            public boolean canUse() {
                return !BastionMechEntity.this.isUnderModification()
                        && BastionMechEntity.this.getDeployState() == DEPLOY_STOWED
                        && super.canUse();
            }

            @Override
            public boolean canContinueToUse() {
                return !BastionMechEntity.this.isUnderModification()
                        && BastionMechEntity.this.getDeployState() == DEPLOY_STOWED
                        && super.canContinueToUse();
            }
        });
        this.goalSelector.addGoal(6, new LookAtPlayerGoal(this, Player.class, 10.0F) {
            @Override
            public boolean canUse() {
                return BastionMechEntity.this.getDeployState() == DEPLOY_STOWED && super.canUse();
            }
        });
        this.goalSelector.addGoal(7, new RandomLookAroundGoal(this) {
            @Override
            public boolean canUse() {
                return !BastionMechEntity.this.isUnderModification()
                        && BastionMechEntity.this.getDeployState() == DEPLOY_STOWED
                        && super.canUse();
            }
        });

        this.targetSelector.addGoal(1, new FactionNearestTargetGoal(
                this,
                80.0D,
                FactionNearestTargetGoal.TargetPreference.BALANCED,
                12,
                this::shouldRefreshTarget,
                this::shouldSwitchTarget
        ));
    }

    private boolean shouldRefreshTarget() {
        return !this.isUnderModification()
                && !this.isAnyShoulderMissileLaunching()
                && !this.isAnyChainfistSawingHeavyTarget();
    }

    private boolean shouldSwitchTarget(LivingEntity currentTarget, LivingEntity candidateTarget) {
        if (!this.hasAnyRangedOrBackWeapon()) {
            return true;
        }
        return this.distanceToSqr(candidateTarget) <= 5.5D * 5.5D
                || this.distanceToSqr(currentTarget) <= 5.5D * 5.5D;
    }

    // -------------------------------------------------------------------------
    // Weapon Accessors & Status
    // -------------------------------------------------------------------------
    public MechWeaponKind getRightArmWeapon() {
        return MechWeaponKind.byId(this.entityData.get(DATA_RIGHT_ARM_WEAPON));
    }

    public MechWeaponKind getLeftArmWeapon() {
        return MechWeaponKind.byId(this.entityData.get(DATA_LEFT_ARM_WEAPON));
    }

    public MechWeaponKind getLeftShoulderWeapon() {
        return MechWeaponKind.byId(this.entityData.get(DATA_LEFT_SHOULDER_WEAPON));
    }

    public MechWeaponKind getRightShoulderWeapon() {
        return MechWeaponKind.byId(this.entityData.get(DATA_RIGHT_SHOULDER_WEAPON));
    }

    public MechWeaponKind getBackWeapon() {
        return MechWeaponKind.byId(this.entityData.get(DATA_BACK_WEAPON));
    }

    public byte getDeployState() {
        return this.entityData.get(DATA_DEPLOY_STATE);
    }

    public float getDeployProgress() {
        return this.entityData.get(DATA_DEPLOY_PROGRESS);
    }

    public float getInterpolatedDeployProgress(float partialTick) {
        return Mth.lerp(partialTick, this.prevDeployProgress, this.clientDeployProgress);
    }

    public boolean isAnchored() {
        return this.getDeployState() == DEPLOY_ANCHORED;
    }

    @Override
    public boolean isDisplacementAnchored() {
        return this.isAnchored();
    }

    @Override
    public boolean canUseMeleeSlam() {
        return !(this.getRightArmWeapon().isRangedArmWeapon() && this.getLeftArmWeapon().isRangedArmWeapon());
    }

    public boolean hasAnyRangedOrBackWeapon() {
        return this.getRightArmWeapon().isRangedArmWeapon()
                || this.getLeftArmWeapon().isRangedArmWeapon()
                || this.getLeftShoulderWeapon().isOffensiveShoulderWeapon()
                || this.getRightShoulderWeapon().isOffensiveShoulderWeapon()
                || this.getBackWeapon().isBackDeployWeapon();
    }

    @Override
    public String getExtraScreenStatusKey() {
        return switch (this.getDeployState()) {
            case DEPLOY_ANCHORED -> "screen.villagerwarfare.bastion_state_anchored";
            case DEPLOY_DEPLOYING -> "screen.villagerwarfare.bastion_state_deploying";
            case DEPLOY_UNDEPLOYING -> "screen.villagerwarfare.bastion_state_undeploying";
            default -> "screen.villagerwarfare.bastion_state_stowed";
        };
    }

    @Override
    public int getExtraScreenStatusColor() {
        return switch (this.getDeployState()) {
            case DEPLOY_ANCHORED -> 0xFF34FFB9;
            case DEPLOY_DEPLOYING, DEPLOY_UNDEPLOYING -> 0xFFFFAA44;
            default -> 0xFFAEC4BA;
        };
    }

    @Override
    public ChainfistBehavior.Profile getChainfistProfile() {
        return ChainfistBehavior.Profile.BASTION_MECH;
    }

    @Override
    public List<ChainfistBehavior.ArmChannel> getChainfistChannels() {
        return List.of(this.rightArm.chainChannel, this.leftArm.chainChannel);
    }

    public boolean isAnyShoulderMissileLaunching() {
        return this.leftShoulder.isMissileLaunching(this.entityData, this.getLeftShoulderWeapon())
                || this.rightShoulder.isMissileLaunching(this.entityData, this.getRightShoulderWeapon());
    }

    public boolean isGatlingActive() {
        return (this.getRightArmWeapon() == MechWeaponKind.ARM_GATLING && this.entityData.get(DATA_RIGHT_ACTIVE))
                || (this.getLeftArmWeapon() == MechWeaponKind.ARM_GATLING && this.entityData.get(DATA_LEFT_ACTIVE));
    }

    // -------------------------------------------------------------------------
    // Deploy Mode Lifecycle & Attribute Bonuses
    // -------------------------------------------------------------------------
    public void beginDeploying(ServerLevel level) {
        if (this.getDeployState() != DEPLOY_STOWED) {
            return;
        }
        this.entityData.set(DATA_DEPLOY_STATE, DEPLOY_DEPLOYING);
        this.deployTimerTicks = 0;
        this.getNavigation().stop();
        level.playSound(null, this.getX(), this.getY() + 1.2D, this.getZ(),
                SoundEvents.PISTON_EXTEND, SoundSource.HOSTILE, 1.35F, 0.72F);
    }

    public void beginUndeploying(ServerLevel level) {
        byte cur = this.getDeployState();
        if (cur == DEPLOY_STOWED || cur == DEPLOY_UNDEPLOYING) {
            return;
        }
        this.removeAnchoredModifiers();
        this.entityData.set(DATA_BACK_CHARGE_TICKS, 0);
        this.entityData.set(DATA_DEPLOY_STATE, DEPLOY_UNDEPLOYING);
        this.deployTimerTicks = Math.round(this.getDeployProgress() * DEPLOY_TRANSITION_TICKS);
        level.playSound(null, this.getX(), this.getY() + 1.2D, this.getZ(),
                SoundEvents.PISTON_CONTRACT, SoundSource.HOSTILE, 1.25F, 0.78F);
    }

    private void tickDeployStateMachine(ServerLevel serverLevel) {
        byte state = this.getDeployState();
        if (state == DEPLOY_DEPLOYING) {
            this.getNavigation().stop();
            this.deployTimerTicks++;
            float progress = Mth.clamp(this.deployTimerTicks / (float) DEPLOY_TRANSITION_TICKS, 0.0F, 1.0F);
            this.entityData.set(DATA_DEPLOY_PROGRESS, progress);
            if (this.deployTimerTicks >= DEPLOY_TRANSITION_TICKS) {
                this.entityData.set(DATA_DEPLOY_STATE, DEPLOY_ANCHORED);
                this.entityData.set(DATA_DEPLOY_PROGRESS, 1.0F);
                this.applyAnchoredModifiers();
                this.emitAnchorLockImpact(serverLevel);
            }
        } else if (state == DEPLOY_UNDEPLOYING) {
            this.getNavigation().stop();
            this.deployTimerTicks = Math.max(0, this.deployTimerTicks - 1);
            float progress = Mth.clamp(this.deployTimerTicks / (float) DEPLOY_TRANSITION_TICKS, 0.0F, 1.0F);
            this.entityData.set(DATA_DEPLOY_PROGRESS, progress);
            this.relaxBackGimbal();
            if (this.deployTimerTicks <= 0) {
                this.entityData.set(DATA_DEPLOY_STATE, DEPLOY_STOWED);
                this.entityData.set(DATA_DEPLOY_PROGRESS, 0.0F);
                this.removeAnchoredModifiers();
            }
        } else if (state == DEPLOY_ANCHORED) {
            this.getNavigation().stop();
            this.applyAnchoredModifiers();
        } else {
            this.removeAnchoredModifiers();
            this.relaxBackGimbal();
        }
    }

    private void applyAnchoredModifiers() {
        AttributeInstance armor = this.getAttribute(Attributes.ARMOR);
        if (armor != null && !armor.hasModifier(ANCHOR_ARMOR_MOD_ID)) {
            armor.addTransientModifier(new AttributeModifier(ANCHOR_ARMOR_MOD_ID, 4.0D, AttributeModifier.Operation.ADD_VALUE));
        }
        AttributeInstance toughness = this.getAttribute(Attributes.ARMOR_TOUGHNESS);
        if (toughness != null && !toughness.hasModifier(ANCHOR_TOUGHNESS_MOD_ID)) {
            toughness.addTransientModifier(new AttributeModifier(ANCHOR_TOUGHNESS_MOD_ID, 2.0D, AttributeModifier.Operation.ADD_VALUE));
        }
        AttributeInstance kb = this.getAttribute(Attributes.KNOCKBACK_RESISTANCE);
        if (kb != null && !kb.hasModifier(ANCHOR_KB_MOD_ID)) {
            kb.addTransientModifier(new AttributeModifier(ANCHOR_KB_MOD_ID, 1.0D, AttributeModifier.Operation.ADD_VALUE));
        }
    }

    private void removeAnchoredModifiers() {
        AttributeInstance armor = this.getAttribute(Attributes.ARMOR);
        if (armor != null) {
            armor.removeModifier(ANCHOR_ARMOR_MOD_ID);
        }
        AttributeInstance toughness = this.getAttribute(Attributes.ARMOR_TOUGHNESS);
        if (toughness != null) {
            toughness.removeModifier(ANCHOR_TOUGHNESS_MOD_ID);
        }
        AttributeInstance kb = this.getAttribute(Attributes.KNOCKBACK_RESISTANCE);
        if (kb != null) {
            kb.removeModifier(ANCHOR_KB_MOD_ID);
        }
    }

    private void emitAnchorLockImpact(ServerLevel serverLevel) {
        serverLevel.playSound(null, this.getX(), this.getY() + 0.5D, this.getZ(),
                SoundEvents.ANVIL_LAND, SoundSource.HOSTILE, 1.15F, 0.65F);
        serverLevel.playSound(null, this.getX(), this.getY() + 1.0D, this.getZ(),
                SoundEvents.IRON_DOOR_CLOSE, SoundSource.HOSTILE, 1.10F, 0.72F);
        Vec3 fwd = Vec3.directionFromRotation(0.0F, this.yBodyRot).normalize();
        Vec3 right = new Vec3(-fwd.z, 0.0D, fwd.x).normalize();
        for (int sx : new int[]{-1, 1}) {
            for (int sz : new int[]{-1, 1}) {
                Vec3 foot = this.position().add(right.scale(sx * 1.12D)).add(fwd.scale(sz * 0.88D)).add(0.0D, 0.15D, 0.0D);
                serverLevel.sendParticles(ModParticles.VOXEL_DEBRIS.get(), foot.x, foot.y, foot.z, 4, 0.16D, 0.08D, 0.16D, 0.12D);
                serverLevel.sendParticles(ModParticles.VOXEL_SMOKE.get(), foot.x, foot.y, foot.z, 3, 0.14D, 0.08D, 0.14D, 0.04D);
            }
        }
    }

    // -------------------------------------------------------------------------
    // Displacement Immunity (Anchored) & Rear ±60° 1.5x Exhaust Weakpoint
    // -------------------------------------------------------------------------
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
    public boolean hurt(DamageSource source, float amount) {
        if (!this.level().isClientSide
                && amount > 0.0F
                && !source.is(DamageTypeTags.BYPASSES_INVULNERABILITY)
                && !source.is(ModDamageTypes.BLEEDING)) {
            Vec3 origin = resolveDamageOrigin(source);
            if (origin != null) {
                Vec3 delta = new Vec3(origin.x - this.getX(), 0.0D, origin.z - this.getZ());
                if (delta.lengthSqr() > 1.0E-4D) {
                    Vec3 toAttacker = delta.normalize();
                    Vec3 back = Vec3.directionFromRotation(0.0F, this.yBodyRot).scale(-1.0D).normalize();
                    if (back.dot(toAttacker) >= REAR_WEAKPOINT_COS_HALF) {
                        amount *= 1.5F;
                        this.recentRearWeakpointHitsTicks = 55;
                        if (this.level() instanceof ServerLevel serverLevel) {
                            Vec3 vent = this.position().add(back.scale(0.88D)).add(0.0D, 2.0D, 0.0D);
                            serverLevel.sendParticles(ParticleTypes.CRIT, vent.x, vent.y, vent.z, 6, 0.22D, 0.22D, 0.22D, 0.16D);
                            serverLevel.sendParticles(ParticleTypes.FLAME, vent.x, vent.y, vent.z, 4, 0.16D, 0.16D, 0.16D, 0.06D);
                            serverLevel.playSound(null, vent.x, vent.y, vent.z,
                                    SoundEvents.PLAYER_ATTACK_CRIT, SoundSource.HOSTILE, 0.85F, 0.82F);
                        }
                    }
                }
            }
        }
        return super.hurt(source, amount);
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

    // -------------------------------------------------------------------------
    // Inventory & Maintenance Hooks
    // -------------------------------------------------------------------------
    @Override
    protected void onWeaponInventoryUpdated() {
        MechWeaponKind prevRight = this.getRightArmWeapon();
        MechWeaponKind prevLeft = this.getLeftArmWeapon();
        MechWeaponKind prevLS = this.getLeftShoulderWeapon();
        MechWeaponKind prevRS = this.getRightShoulderWeapon();
        MechWeaponKind prevBack = this.getBackWeapon();

        MechWeaponKind nextRight = sanitizeSlotKind(this.weaponInventory.getItem(SLOT_RIGHT_ARM), MechSlotType.ARM_WEAPON);
        MechWeaponKind nextLeft = sanitizeSlotKind(this.weaponInventory.getItem(SLOT_LEFT_ARM), MechSlotType.ARM_WEAPON);
        MechWeaponKind nextLS = sanitizeSlotKind(this.weaponInventory.getItem(SLOT_LEFT_SHOULDER), MechSlotType.SHOULDER_WEAPON);
        MechWeaponKind nextRS = sanitizeSlotKind(this.weaponInventory.getItem(SLOT_RIGHT_SHOULDER), MechSlotType.SHOULDER_WEAPON);
        MechWeaponKind nextBack = sanitizeSlotKind(this.weaponInventory.getItem(SLOT_BACK_DEPLOY), MechSlotType.BACK_DEPLOY_WEAPON);

        this.entityData.set(DATA_RIGHT_ARM_WEAPON, nextRight.id());
        this.entityData.set(DATA_LEFT_ARM_WEAPON, nextLeft.id());
        this.entityData.set(DATA_LEFT_SHOULDER_WEAPON, nextLS.id());
        this.entityData.set(DATA_RIGHT_SHOULDER_WEAPON, nextRS.id());
        this.entityData.set(DATA_BACK_WEAPON, nextBack.id());

        if (prevRight != nextRight) {
            this.rightArm.onWeaponSwapped(this.entityData);
        }
        if (prevLeft != nextLeft) {
            this.leftArm.onWeaponSwapped(this.entityData);
        }
        if (prevLS != nextLS) {
            this.leftShoulder.onWeaponSwapped(this.entityData);
        }
        if (prevRS != nextRS) {
            this.rightShoulder.onWeaponSwapped(this.entityData);
        }
        if (prevBack != nextBack) {
            this.entityData.set(DATA_BACK_CHARGE_TICKS, 0);
            this.entityData.set(DATA_BACK_REL_YAW, 0.0F);
            this.entityData.set(DATA_BACK_PITCH, 0.0F);
            this.entityData.set(DATA_BACK_LASER_LEN, 0.0F);
            if (this.level() instanceof ServerLevel serverLevel) {
                this.cancelPendingBeaconIfUnlaunched(serverLevel);
            }
        }
    }

    @Override
    protected void onEnterMaintenanceStandby() {
        this.rightArm.resetCombatState(this.entityData);
        this.leftArm.resetCombatState(this.entityData);
        this.entityData.set(DATA_LS_CHARGING, false);
        this.entityData.set(DATA_RS_CHARGING, false);
        this.entityData.set(DATA_BACK_CHARGE_TICKS, 0);
        if (this.level() instanceof ServerLevel serverLevel) {
            if (this.leftShoulder.isMissileLaunching(this.entityData, this.getLeftShoulderWeapon())) {
                this.leftShoulder.beginStowing(serverLevel, this, this.entityData,
                        this.entityData.get(DATA_LS_MISSILE_PHASE) == MISSILE_PHASE_FIRING);
            }
            if (this.rightShoulder.isMissileLaunching(this.entityData, this.getRightShoulderWeapon())) {
                this.rightShoulder.beginStowing(serverLevel, this, this.entityData,
                        this.entityData.get(DATA_RS_MISSILE_PHASE) == MISSILE_PHASE_FIRING);
            }
            this.cancelPendingBeaconIfUnlaunched(serverLevel);
        }
    }

    @Override
    protected void onRelaxGimbalsForMaintenance() {
        this.relaxArmGimbal(this.rightArm);
        this.relaxArmGimbal(this.leftArm);
        this.relaxShoulderGimbal(this.leftShoulder);
        this.relaxShoulderGimbal(this.rightShoulder);
        this.relaxBackGimbal();
    }

    // -------------------------------------------------------------------------
    // Tick Loop
    // -------------------------------------------------------------------------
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
        if (this.recentRearWeakpointHitsTicks > 0) {
            this.recentRearWeakpointHitsTicks--;
        }
        if (this.globalMissileStaggerCooldown > 0) {
            this.globalMissileStaggerCooldown--;
        }

        // Maintain deployed immobility cleanly
        if (this.getDeployState() != DEPLOY_STOWED) {
            this.getNavigation().stop();
            Vec3 vel = this.getDeltaMovement();
            this.setDeltaMovement(0.0D, vel.y, 0.0D);
        }

        // Re-lock combat body yaw after MoveControl / BodyRotationControl per AGENTS.md §2
        LivingEntity currentTarget = this.getTarget();
        boolean hasLivingTarget = currentTarget != null && currentTarget.isAlive() && !currentTarget.isSpectator();
        if (!this.isUnderModification()
                && this.combatBodyLockActive
                && (hasLivingTarget || this.isAnyShoulderMissileLaunching() || this.isAnyChainfistFinishingSwing() || this.isAnchored())) {
            this.yBodyRot = this.lockedCombatBodyYaw;
            this.setYRot(this.lockedCombatBodyYaw);
        } else {
            this.combatBodyLockActive = false;
        }
        this.entityData.set(DATA_BODY_YAW, this.yBodyRot);

        this.tickModificationLock(serverLevel);
        this.tickDeployStateMachine(serverLevel);
        this.tickPendingBeaconCountdown(serverLevel);
        this.entityData.set(DATA_COMBAT_TARGET_LOCKED, ChainfistBehavior.shouldRevThrottle(serverLevel, this));

        this.tickArmThermal(serverLevel, this.rightArm, this.getRightArmWeapon());
        this.tickArmThermal(serverLevel, this.leftArm, this.getLeftArmWeapon());

        this.leftShoulder.tickMissileCoolingAndStow(serverLevel, this, this.entityData, this.getLeftShoulderWeapon());
        this.rightShoulder.tickMissileCoolingAndStow(serverLevel, this, this.entityData, this.getRightShoulderWeapon());
        this.tickServerShieldField(serverLevel, hasLivingTarget);

        if (!this.isUnderModification() && !hasLivingTarget) {
            if (!this.rightArm.getChainChannel().isEquipped() || !this.rightArm.getChainChannel().isFinishingSwing(this.entityData)) {
                this.rightArm.resetChainfistState(this.entityData);
                this.rightArm.setActiveFiring(this.entityData, false, false);
            }
            if (!this.leftArm.getChainChannel().isEquipped() || !this.leftArm.getChainChannel().isFinishingSwing(this.entityData)) {
                this.leftArm.resetChainfistState(this.entityData);
                this.leftArm.setActiveFiring(this.entityData, false, false);
            }
            this.relaxArmGimbal(this.rightArm);
            this.relaxArmGimbal(this.leftArm);
            this.relaxShoulderGimbal(this.leftShoulder);
            this.relaxShoulderGimbal(this.rightShoulder);
            this.entityData.set(DATA_LS_CHARGING, false);
            this.entityData.set(DATA_RS_CHARGING, false);
            this.entityData.set(DATA_BACK_CHARGE_TICKS, 0);
            this.relaxBackGimbal();
        }
    }

    private void tickClientVisuals() {
        this.tickClientBodyYawSync();

        this.prevDeployProgress = this.clientDeployProgress;
        this.clientDeployProgress = Mth.lerp(0.55F, this.clientDeployProgress, this.getDeployProgress());

        boolean targetLocked = this.isCombatTargetLockedClient() && !this.isUnderModification() && !this.isInGuiPreview();
        this.rightArm.tickClient(this.entityData, this.getRightArmWeapon(), targetLocked);
        this.leftArm.tickClient(this.entityData, this.getLeftArmWeapon(), targetLocked);

        this.leftShoulder.tickClient(this.entityData, this.getLeftShoulderWeapon());
        this.rightShoulder.tickClient(this.entityData, this.getRightShoulderWeapon());

        this.prevBackRelYaw = this.clientBackRelYaw;
        this.prevBackPitch = this.clientBackPitch;
        this.clientBackRelYaw = Mth.lerp(0.60F, this.clientBackRelYaw, this.entityData.get(DATA_BACK_REL_YAW));
        this.clientBackPitch = Mth.lerp(0.60F, this.clientBackPitch, this.entityData.get(DATA_BACK_PITCH));
        this.prevBackRecoil = this.backRecoil;
        int bSeq = this.entityData.get(DATA_BACK_FIRE_SEQ);
        if (bSeq != this.lastBackFireSeq) {
            this.lastBackFireSeq = bSeq;
            this.backRecoil = 1.0F;
        } else {
            this.backRecoil = Math.max(0.0F, this.backRecoil - 0.10F);
        }

        // Procedural heavy leg stride (suppressed while deployed)
        double dx = this.getX() - this.xo;
        double dz = this.getZ() - this.zo;
        double horizMove = Math.hypot(dx, dz);
        float instSpeed = this.getDeployProgress() > 0.15F
                ? 0.0F
                : (float) Math.max(Mth.clamp(horizMove / 0.15D, 0.0D, 1.15D), this.walkAnimation.speed());
        this.prevStrideAmplitude = this.strideAmplitude;
        this.strideAmplitude = Mth.lerp(0.35F, this.strideAmplitude, instSpeed);
        if (this.strideAmplitude < 0.025F && instSpeed < 0.02F) {
            this.strideAmplitude = 0.0F;
        }
        this.prevStridePhase = this.stridePhase;
        if (this.strideAmplitude > 0.02F) {
            this.stridePhase += 0.14F + this.strideAmplitude * 0.38F;
        }

        if (this.clientLeftMeleeTicks > 0) {
            this.clientLeftMeleeTicks--;
        }
        if (this.clientRightMeleeTicks > 0) {
            this.clientRightMeleeTicks--;
        }

        this.tickClientShieldVisuals();
    }

    // -------------------------------------------------------------------------
    // Geometry Pivots & Aim Vectors (1:1 aligned with bastion_mech.geo.json)
    // -------------------------------------------------------------------------
    private void recordCombatBodyYaw(float bodyYaw) {
        this.combatBodyLockActive = true;
        this.lockedCombatBodyYaw = bodyYaw;
    }

    private Vec3 getHorizontalForward() {
        return Vec3.directionFromRotation(0.0F, this.yBodyRot).normalize();
    }

    private Vec3 getHorizontalRight(Vec3 fwd) {
        return new Vec3(-fwd.z, 0.0D, fwd.x).normalize();
    }

    public Vec3 getArmGimbalPos(ArmRuntime arm) {
        Vec3 fwd = this.getHorizontalForward();
        Vec3 right = this.getHorizontalRight(fwd);
        double drop = this.getDeployProgress() * DEPLOY_PELVIS_DROP_BLOCKS;
        // bastion_mech.geo.json: right (-17.5, 30.0, -6.0) / left (+17.5, 30.0, -6.0)
        return new Vec3(this.getX(), this.getY(), this.getZ())
                .add(right.scale(arm.sideSign * 1.09375D))
                .add(0.0D, 1.875D - drop, 0.0D)
                .add(fwd.scale(0.375D));
    }

    public Vec3 getArmAimDirection(ArmRuntime arm) {
        float relYaw = this.entityData.get(arm.relYawAcc);
        float pitch = this.entityData.get(arm.pitchAcc);
        return Vec3.directionFromRotation(pitch, this.yBodyRot + relYaw).normalize();
    }

    private Vec3 getArmMuzzlePosForTarget(ArmRuntime arm, MechWeaponKind kind, @Nullable LivingEntity target, ServerLevel level) {
        double barrelLen = switch (kind) {
            case ARM_SHOTGUN -> 1.0625D;
            case ARM_BURST_RIFLE -> 1.3125D;
            default -> 1.375D;
        };
        return this.clampMuzzleForTarget(this.getArmGimbalPos(arm), this.getArmAimDirection(arm), barrelLen, target, level);
    }

    public Vec3 getShoulderMissilePivotPos(ShoulderRuntime sh) {
        Vec3 fwd = this.getHorizontalForward();
        Vec3 right = this.getHorizontalRight(fwd);
        double drop = this.getDeployProgress() * DEPLOY_PELVIS_DROP_BLOCKS;
        // bastion_mech.geo.json: (±14.0, 49.5, +0.5)
        return new Vec3(this.getX(), this.getY(), this.getZ())
                .add(right.scale(sh.sideSign * 0.875D))
                .add(0.0D, 3.09375D - drop, 0.0D)
                .add(fwd.scale(-0.03125D));
    }

    public Vec3 getShoulderWeaponPivotPos(ShoulderRuntime sh, MechWeaponKind weapon) {
        Vec3 fwd = this.getHorizontalForward();
        Vec3 right = this.getHorizontalRight(fwd);
        double drop = this.getDeployProgress() * DEPLOY_PELVIS_DROP_BLOCKS;
        // bastion_mech.geo.json: howitzer (±14.0, 50.0, -0.5), anti-materiel (±14.0, 50.2, -0.5)
        double yBase = weapon == MechWeaponKind.SHOULDER_ANTI_MATERIEL ? 3.1375D : 3.125D;
        return new Vec3(this.getX(), this.getY(), this.getZ())
                .add(right.scale(sh.sideSign * 0.875D))
                .add(0.0D, yBase - drop, 0.0D)
                .add(fwd.scale(0.03125D));
    }

    public Vec3 getShoulderAimDirection(ShoulderRuntime sh) {
        return Vec3.directionFromRotation(this.entityData.get(sh.pitchAcc), this.yBodyRot + this.entityData.get(sh.relYawAcc)).normalize();
    }

    public Vec3 getBackWeaponPivotPos(float partialTick) {
        float yawDeg = Mth.rotLerp(partialTick, this.yBodyRotO, this.yBodyRot);
        float deploy = this.level().isClientSide ? this.getInterpolatedDeployProgress(partialTick) : this.getDeployProgress();
        double drop = deploy * DEPLOY_PELVIS_DROP_BLOCKS;
        double ix = Mth.lerp(partialTick, this.xOld, this.getX());
        double iy = Mth.lerp(partialTick, this.yOld, this.getY());
        double iz = Mth.lerp(partialTick, this.zOld, this.getZ());
        Vec3 fwd = Vec3.directionFromRotation(0.0F, yawDeg).normalize();
        // bastion_mech.geo.json: back_weapon_turret (0.0, 56.0, -1.0)
        return new Vec3(ix, iy, iz).add(0.0D, 3.50D - drop, 0.0D).add(fwd.scale(0.0625D));
    }

    public Vec3 getBackAimDirection() {
        return Vec3.directionFromRotation(this.entityData.get(DATA_BACK_PITCH), this.yBodyRot + this.entityData.get(DATA_BACK_REL_YAW)).normalize();
    }

    public Vec3 getInterpolatedBackAimDirection(float partialTick) {
        float bodyYaw = Mth.rotLerp(partialTick, this.prevSyncedBodyYaw, this.syncedBodyYaw);
        float relYaw = this.getInterpolatedBackRelYaw(partialTick);
        float pitch = this.getInterpolatedBackPitch(partialTick);
        return Vec3.directionFromRotation(pitch, bodyYaw + relYaw).normalize();
    }

    public static double getBackBarrelLen(MechWeaponKind weapon) {
        return switch (weapon) {
            case BACK_RAILGUN -> 2.125D;
            case BACK_SIEGE_CANNON -> 1.875D;
            case BACK_SATURATION_ROCKET -> 0.875D;
            case BACK_BEACON_ARTILLERY -> 1.375D;
            default -> 1.5D;
        };
    }

    private Vec3 clampMuzzleForTarget(
            Vec3 pivot,
            Vec3 aimDir,
            double barrelLen,
            @Nullable LivingEntity target,
            ServerLevel level
    ) {
        double spawnDist = barrelLen;
        if (target != null && target.isAlive()) {
            double distToCenter = pivot.distanceTo(target.getBoundingBox().getCenter());
            spawnDist = Math.min(barrelLen, Math.max(0.45D, distToCenter - 0.25D));
        }
        Vec3 desired = pivot.add(aimDir.scale(spawnDist));
        BlockHitResult clip = level.clip(new ClipContext(
                pivot, desired, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, CollisionContext.empty()
        ));
        if (clip.getType() != HitResult.Type.MISS) {
            double hitDist = pivot.distanceTo(clip.getLocation());
            spawnDist = Math.max(0.25D, Math.min(spawnDist, hitDist - 0.15D));
            desired = pivot.add(aimDir.scale(spawnDist));
        }
        return desired;
    }

    // -------------------------------------------------------------------------
    // Relaxing & Thermal Helpers
    // -------------------------------------------------------------------------
    private void relaxArmGimbal(ArmRuntime arm) {
        this.entityData.set(arm.relYawAcc, Mth.approachDegrees(this.entityData.get(arm.relYawAcc), 0.0F, 8.0F));
        this.entityData.set(arm.pitchAcc, Mth.approachDegrees(this.entityData.get(arm.pitchAcc), 0.0F, 8.0F));
    }

    private void relaxShoulderGimbal(ShoulderRuntime sh) {
        this.entityData.set(sh.relYawAcc, Mth.approachDegrees(this.entityData.get(sh.relYawAcc), 0.0F, 6.0F));
        this.entityData.set(sh.pitchAcc, Mth.approachDegrees(this.entityData.get(sh.pitchAcc), 0.0F, 6.0F));
    }

    private void relaxBackGimbal() {
        this.entityData.set(DATA_BACK_REL_YAW, Mth.approachDegrees(this.entityData.get(DATA_BACK_REL_YAW), 0.0F, 6.0F));
        this.entityData.set(DATA_BACK_PITCH, Mth.approachDegrees(this.entityData.get(DATA_BACK_PITCH), 0.0F, 6.0F));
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
            if (this.tickCount % 3 == 0) {
                Vec3 muzzle = this.getArmGimbalPos(arm).add(this.getArmAimDirection(arm).scale(1.375D));
                serverLevel.sendParticles(ModParticles.VOXEL_SMOKE.get(), muzzle.x, muzzle.y, muzzle.z, 2, 0.08D, 0.08D, 0.08D, 0.03D);
            }
            if (arm.heat <= 0.0F) {
                arm.overheated = false;
            }
        } else if (!firingNow && arm.heat > 0.0F) {
            arm.heat = Math.max(0.0F, arm.heat - GATLING_COOL_NORMAL_PER_TICK);
        }
        this.entityData.set(arm.heatAcc, arm.heat);
        this.entityData.set(arm.overheatedAcc, arm.overheated);
    }

    // -------------------------------------------------------------------------
    // Arm & Shoulder Weapon Firing Methods
    // -------------------------------------------------------------------------
    private void fireArmGatlingRound(ServerLevel level, ArmRuntime arm, @Nullable LivingEntity target) {
        Vec3 dir = this.getArmAimDirection(arm);
        Vec3 muzzle = this.getArmMuzzlePosForTarget(arm, MechWeaponKind.ARM_GATLING, target, level);
        RaycastHelper.fireHitscan(level, this, muzzle, dir, ShellStats.HEAVY_MECH_GATLING_ROUND, 1, true);
        this.entityData.set(arm.fireSeqAcc, this.entityData.get(arm.fireSeqAcc) + 1);
        arm.heat = Math.min(100.0F, arm.heat + GATLING_HEAT_PER_ROUND);
        if (arm.heat >= 100.0F && !arm.overheated) {
            arm.overheated = true;
            level.playSound(null, muzzle.x, muzzle.y, muzzle.z, SoundEvents.FIRE_EXTINGUISH, SoundSource.HOSTILE, 0.90F, 0.75F);
        }
    }

    private void fireArmShotgunBlast(ServerLevel level, ArmRuntime arm, @Nullable LivingEntity target) {
        Vec3 dir = this.getArmAimDirection(arm);
        Vec3 muzzle = this.getArmMuzzlePosForTarget(arm, MechWeaponKind.ARM_SHOTGUN, target, level);
        RaycastHelper.fireHitscan(level, this, muzzle, dir, ShellStats.MECH_HEAVY_SHOTGUN_PELLET, SHOTGUN_PELLET_COUNT, true);
        this.entityData.set(arm.fireSeqAcc, this.entityData.get(arm.fireSeqAcc) + 1);
        level.sendParticles(ModParticles.MUZZLE_FLASH.get(), muzzle.x, muzzle.y, muzzle.z, 2, 0.08D, 0.08D, 0.08D, 0.03D);
        level.playSound(null, muzzle.x, muzzle.y, muzzle.z, SoundEvents.GENERIC_EXPLODE.value(), SoundSource.HOSTILE, 0.75F, 1.48F);
        level.playSound(null, muzzle.x, muzzle.y, muzzle.z, SoundEvents.FIREWORK_ROCKET_BLAST, SoundSource.HOSTILE, 1.15F, 0.72F);
    }

    private void fireArmBurstRound(ServerLevel level, ArmRuntime arm, @Nullable LivingEntity target) {
        Vec3 dir = this.getArmAimDirection(arm);
        Vec3 muzzle = this.getArmMuzzlePosForTarget(arm, MechWeaponKind.ARM_BURST_RIFLE, target, level);
        RaycastHelper.fireHitscan(level, this, muzzle, dir, ShellStats.MECH_BURST_RIFLE_ROUND, 1, true);
        this.entityData.set(arm.fireSeqAcc, this.entityData.get(arm.fireSeqAcc) + 1);
        level.playSound(null, muzzle.x, muzzle.y, muzzle.z, SoundEvents.FIREWORK_ROCKET_BLAST, SoundSource.HOSTILE, 0.95F, 1.55F);
    }

    private void fireShoulderHowitzer(ServerLevel level, ShoulderRuntime sh, @Nullable LivingEntity target) {
        Vec3 pivot = this.getShoulderWeaponPivotPos(sh, MechWeaponKind.SHOULDER_HOWITZER);
        Vec3 aimDir = this.getShoulderAimDirection(sh);
        Vec3 muzzle = this.clampMuzzleForTarget(pivot, aimDir, 1.15625D, target, level);
        BaseShellEntity shell = new BaseShellEntity(level, this, muzzle, aimDir, ShellStats.MECH_SHOULDER_HOWITZER_SHELL);
        level.addFreshEntity(shell);
        this.entityData.set(sh.fireSeqAcc, this.entityData.get(sh.fireSeqAcc) + 1);
        level.sendParticles(ModParticles.MUZZLE_FLASH.get(), muzzle.x, muzzle.y, muzzle.z, 3, 0.14D, 0.14D, 0.14D, 0.04D);
        level.sendParticles(ModParticles.VOXEL_SMOKE.get(), muzzle.x, muzzle.y, muzzle.z, 10, 0.24D, 0.20D, 0.24D, 0.06D);
        level.playSound(null, muzzle.x, muzzle.y, muzzle.z, SoundEvents.GENERIC_EXPLODE.value(), SoundSource.HOSTILE, 1.9F, 0.78F);
    }

    private void fireShoulderAntiMateriel(ServerLevel level, ShoulderRuntime sh, @Nullable LivingEntity target) {
        Vec3 pivot = this.getShoulderWeaponPivotPos(sh, MechWeaponKind.SHOULDER_ANTI_MATERIEL);
        Vec3 aimDir = this.getShoulderAimDirection(sh);
        Vec3 muzzle = this.clampMuzzleForTarget(pivot, aimDir, 1.59375D, target, level);
        RaycastHelper.fireHitscan(level, this, muzzle, aimDir, ShellStats.MECH_ANTI_MATERIEL_ROUND, 1, true);
        this.entityData.set(sh.fireSeqAcc, this.entityData.get(sh.fireSeqAcc) + 1);
        level.sendParticles(ModParticles.MUZZLE_FLASH.get(), muzzle.x, muzzle.y, muzzle.z, 3, 0.10D, 0.10D, 0.10D, 0.03D);
        level.playSound(null, muzzle.x, muzzle.y, muzzle.z, SoundEvents.GENERIC_EXPLODE.value(), SoundSource.HOSTILE, 1.65F, 1.65F);
    }

    private void launchSalvoMissile(ServerLevel level, ShoulderRuntime sh, LivingEntity target, int tubeIdx) {
        float bodyYaw = this.yBodyRot;
        Vec3 fwd = this.getHorizontalForward();
        Vec3 right = this.getHorizontalRight(fwd);
        Vec3 podDir = Vec3.directionFromRotation(-38.0F, bodyYaw).normalize();
        Vec3 podPivot = this.getShoulderMissilePivotPos(sh);

        int col = tubeIdx % 3;
        int row = (tubeIdx / 3) % 2;
        Vec3 launchPos = podPivot.add(podDir.scale(0.50D)).add(right.scale((col - 1) * 0.175D)).add(0.0D, row * 0.16D, 0.0D);
        Vec3 initialDir = podDir.add(right.scale(sh.sideSign * 0.10D + (col - 1) * 0.13D)).normalize();

        GuidedMissileEntity missile = new GuidedMissileEntity(
                level, this, launchPos, initialDir, target, ShellStats.HEAVY_MECH_MISSILE, 7 + (tubeIdx % 3)
        );
        level.addFreshEntity(missile);
        level.sendParticles(ModParticles.MUZZLE_FLASH.get(), launchPos.x, launchPos.y, launchPos.z, 2, 0.06D, 0.06D, 0.06D, 0.02D);
        level.playSound(null, launchPos.x, launchPos.y, launchPos.z, SoundEvents.FIREWORK_ROCKET_LAUNCH, SoundSource.HOSTILE, 1.35F, 0.78F);
    }

    // -------------------------------------------------------------------------
    // Melee Execution (Defensive Counter Only when Equipped with Ranged/Back Weapons)
    // -------------------------------------------------------------------------
    private void executeFanMeleeSlam(ServerLevel level, boolean useLeftArm) {
        this.serverMeleeAnimTicks = 14;
        level.broadcastEntityEvent(this, useLeftArm ? (byte) 61 : (byte) 62);
        this.triggerAnim("melee_controller", useLeftArm ? "melee_slam_left" : "melee_slam_right");

        Vec3 mechPos = this.position();
        Vec3 fwd = this.getHorizontalForward();
        float damage = (float) (14.0F * ModServerConfig.GLOBAL_DAMAGE_MULTIPLIER.get());
        boolean allowFriendly = ModServerConfig.ALLOW_FRIENDLY_FIRE.get();
        Faction myFaction = this.getFaction();

        AABB scanBox = this.getBoundingBox().inflate(MELEE_AOE_RANGE, 1.5D, MELEE_AOE_RANGE);
        for (LivingEntity enemy : level.getEntitiesOfClass(LivingEntity.class, scanBox, e -> e != this && e.isAlive() && !e.isSpectator())) {
            if (!allowFriendly && myFaction.isAlliedTo(IFactionUnit.resolveFaction(enemy))) {
                continue;
            }
            Vec3 delta = new Vec3(enemy.getX() - mechPos.x, 0.0D, enemy.getZ() - mechPos.z);
            double hDist = delta.length();
            if (hDist > MELEE_AOE_RANGE) {
                continue;
            }
            Vec3 toEnemy = hDist > 1.0E-4D ? delta.scale(1.0D / hDist) : fwd;
            if (hDist <= 1.6D || fwd.dot(toEnemy) >= MELEE_CONE_COS_HALF) {
                enemy.hurt(this.damageSources().mobAttack(this), damage);
                ControlTenacityHelper.applyControlledImpulse(enemy, toEnemy.x * 0.90D, 0.42D, toEnemy.z * 0.90D);
            }
        }
        level.playSound(null, mechPos.x, mechPos.y + 1.5D, mechPos.z, SoundEvents.IRON_GOLEM_ATTACK, SoundSource.HOSTILE, 1.45F, 0.76F);
    }

    private void executeSeismicHammerSlam(ServerLevel level, ArmRuntime arm, LivingEntity primaryVictim) {
        boolean useLeftArm = arm.sideSign < 0;
        this.serverMeleeAnimTicks = 14;
        level.broadcastEntityEvent(this, useLeftArm ? (byte) 61 : (byte) 62);
        this.triggerAnim("melee_controller", useLeftArm ? "melee_slam_left" : "melee_slam_right");
        this.entityData.set(arm.fireSeqAcc, this.entityData.get(arm.fireSeqAcc) + 1);

        double globalScale = ModServerConfig.GLOBAL_DAMAGE_MULTIPLIER.get();
        DamageSource source = ModDamageTypes.source(level, ModDamageTypes.SEISMIC_SLAM, this, this);
        Vec3 impactCenter = primaryVictim.position();

        float directDmg = (float) (SEISMIC_HAMMER_DAMAGE * globalScale * MechWeaponKind.SEISMIC_HAMMER_DAMAGE_PROFILE.computeMultiplier(primaryVictim));
        if (primaryVictim.hurt(source, directDmg)) {
            Vec3 dir = this.horizontalAwayDir(primaryVictim.position());
            ControlTenacityHelper.applyControlledImpulse(primaryVictim, dir.x * 1.15D, 0.56D, dir.z * 1.15D);
        }

        boolean allowFriendly = ModServerConfig.ALLOW_FRIENDLY_FIRE.get();
        Faction myFaction = this.getFaction();
        AABB shockBox = new AABB(impactCenter, impactCenter).inflate(SEISMIC_SHOCKWAVE_RADIUS);
        for (LivingEntity splash : level.getEntitiesOfClass(LivingEntity.class, shockBox,
                e -> e != this && e != primaryVictim && e.isAlive() && !e.isSpectator())) {
            if (!allowFriendly && myFaction.isAlliedTo(IFactionUnit.resolveFaction(splash))) {
                continue;
            }
            double d = impactCenter.distanceTo(splash.position());
            if (d > SEISMIC_SHOCKWAVE_RADIUS) {
                continue;
            }
            double falloff = Math.max(0.45D, 1.0D - (d / SEISMIC_SHOCKWAVE_RADIUS));
            float splashDmg = (float) (SEISMIC_HAMMER_DAMAGE * 0.72D * falloff * globalScale
                    * MechWeaponKind.SEISMIC_HAMMER_DAMAGE_PROFILE.computeMultiplier(splash));
            if (splash.hurt(source, splashDmg)) {
                Vec3 out = splash.position().subtract(impactCenter);
                Vec3 horizOut = new Vec3(out.x, 0.0D, out.z);
                Vec3 pushDir = horizOut.lengthSqr() > 1.0E-4D ? horizOut.normalize() : this.getHorizontalForward();
                ControlTenacityHelper.applyControlledImpulse(splash, pushDir.x * 1.05D * falloff, 0.48D * falloff, pushDir.z * 1.05D * falloff);
            }
        }
        level.sendParticles(ParticleTypes.EXPLOSION, impactCenter.x, impactCenter.y + 0.35D, impactCenter.z, 1, 0, 0, 0, 0);
        level.playSound(null, impactCenter.x, impactCenter.y + 0.5D, impactCenter.z, SoundEvents.GENERIC_EXPLODE.value(), SoundSource.HOSTILE, 1.45F, 0.72F);
    }

    private void executePileBunkerThrust(ServerLevel level, ArmRuntime arm, LivingEntity victim) {
        this.entityData.set(arm.fireSeqAcc, this.entityData.get(arm.fireSeqAcc) + 1);
        float dmg = (float) (PILE_BUNKER_DAMAGE * ModServerConfig.GLOBAL_DAMAGE_MULTIPLIER.get()
                * MechWeaponKind.PILE_BUNKER_DAMAGE_PROFILE.computeMultiplier(victim));
        DamageSource source = ModDamageTypes.source(level, ModDamageTypes.MECH_PILE_BUNKER, this, this);
        if (victim.hurt(source, dmg)) {
            Vec3 dir = this.horizontalAwayDir(victim.position());
            ControlTenacityHelper.applyControlledImpulse(victim, dir.x * 0.95D, 0.30D, dir.z * 0.95D);
        }
        Vec3 hitPos = victim.getBoundingBox().getCenter();
        level.sendParticles(ParticleTypes.CRIT, hitPos.x, hitPos.y, hitPos.z, 10, 0.2D, 0.2D, 0.2D, 0.16D);
        level.playSound(null, hitPos.x, hitPos.y, hitPos.z, SoundEvents.ANVIL_LAND, SoundSource.HOSTILE, 1.35F, 1.18F);
        level.playSound(null, hitPos.x, hitPos.y, hitPos.z, SoundEvents.PISTON_EXTEND, SoundSource.HOSTILE, 1.10F, 1.55F);
    }

    private Vec3 horizontalAwayDir(Vec3 targetPos) {
        Vec3 away = targetPos.subtract(this.position());
        Vec3 horiz = new Vec3(away.x, 0.0D, away.z);
        return horiz.lengthSqr() > 1.0E-4D ? horiz.normalize() : this.getHorizontalForward();
    }

    // -------------------------------------------------------------------------
    // 4 Dorsal Back Deployable Weapons (Unlocked ONLY in DEPLOY_ANCHORED)
    // -------------------------------------------------------------------------
    private void fireBackRailgun(ServerLevel level, @Nullable LivingEntity target) {
        Vec3 pivot = this.getBackWeaponPivotPos(1.0F);
        Vec3 aimDir = this.getBackAimDirection();
        Vec3 muzzle = this.clampMuzzleForTarget(pivot, aimDir, getBackBarrelLen(MechWeaponKind.BACK_RAILGUN), target, level);

        RaycastHelper.fireHitscan(level, this, muzzle, aimDir, ShellStats.BASTION_RAILGUN_BEAM, 1, true);
        this.entityData.set(DATA_BACK_FIRE_SEQ, this.entityData.get(DATA_BACK_FIRE_SEQ) + 1);

        level.sendParticles(ModParticles.MUZZLE_FLASH.get(), muzzle.x, muzzle.y, muzzle.z, 4, 0.14D, 0.14D, 0.14D, 0.04D);
        level.sendParticles(ParticleTypes.ELECTRIC_SPARK, muzzle.x, muzzle.y, muzzle.z, 14, 0.28D, 0.28D, 0.28D, 0.18D);
        level.playSound(null, muzzle.x, muzzle.y, muzzle.z, SoundEvents.WARDEN_SONIC_BOOM, SoundSource.HOSTILE, 2.4F, 1.25F);
        level.playSound(null, muzzle.x, muzzle.y, muzzle.z, SoundEvents.GENERIC_EXPLODE.value(), SoundSource.HOSTILE, 1.8F, 1.55F);
    }

    private void fireBackSiegeCannon(ServerLevel level, @Nullable LivingEntity target) {
        Vec3 pivot = this.getBackWeaponPivotPos(1.0F);
        Vec3 aimDir = this.getBackAimDirection();
        Vec3 muzzle = this.clampMuzzleForTarget(pivot, aimDir, getBackBarrelLen(MechWeaponKind.BACK_SIEGE_CANNON), target, level);

        BaseShellEntity shell = new BaseShellEntity(level, this, muzzle, aimDir, ShellStats.BASTION_SIEGE_SHELL);
        level.addFreshEntity(shell);
        this.entityData.set(DATA_BACK_FIRE_SEQ, this.entityData.get(DATA_BACK_FIRE_SEQ) + 1);

        level.sendParticles(ModParticles.MUZZLE_FLASH.get(), muzzle.x, muzzle.y, muzzle.z, 5, 0.18D, 0.18D, 0.18D, 0.05D);
        level.sendParticles(ModParticles.VOXEL_SMOKE.get(), muzzle.x, muzzle.y, muzzle.z, 16, 0.32D, 0.28D, 0.32D, 0.08D);
        level.playSound(null, muzzle.x, muzzle.y, muzzle.z, SoundEvents.GENERIC_EXPLODE.value(), SoundSource.HOSTILE, 2.5F, 0.56F);
        level.playSound(null, muzzle.x, muzzle.y, muzzle.z, SoundEvents.FIREWORK_ROCKET_LARGE_BLAST, SoundSource.HOSTILE, 1.8F, 0.50F);
    }

    private void fireBackSaturationRocket(ServerLevel level, int tubeIdx, Vec3 zoneCenter, @Nullable LivingEntity fallbackTarget) {
        Vec3 pivot = this.getBackWeaponPivotPos(1.0F);
        Vec3 fwd = this.getHorizontalForward();
        Vec3 right = this.getHorizontalRight(fwd);

        int col = tubeIdx % 4;
        int row = (tubeIdx / 4) % 3;
        Vec3 launchOffset = right.scale((col - 1.5D) * 0.14D).add(0.0D, (row - 1) * 0.12D, 0.0D);
        Vec3 aimDir = this.getBackAimDirection();
        Vec3 muzzle = this.clampMuzzleForTarget(
                pivot.add(launchOffset), aimDir, getBackBarrelLen(MechWeaponKind.BACK_SATURATION_ROCKET), fallbackTarget, level
        );

        // Scatter impacts across a ~4.5m suppression blanket around target zone
        double ringAng = (Math.PI * 2.0D * tubeIdx) / SAT_ROCKET_SALVO_SIZE + (this.random.nextDouble() - 0.5D) * 0.6D;
        double ringDist = (tubeIdx % 3 == 0 ? 1.2D : 2.6D) + this.random.nextDouble() * 2.0D;
        Vec3 scatterTarget = zoneCenter.add(Math.cos(ringAng) * ringDist, 0.0D, Math.sin(ringAng) * ringDist);

        ShellStats stats = ShellStats.BASTION_SATURATION_ROCKET;
        BallisticsMath.AimSolution sol = BallisticsMath.solveParabolicAim(
                muzzle, scatterTarget, Vec3.ZERO, stats.speedOrRange(), stats.gravity(), stats.drag(), -58.0F, 12.0F
        );
        Vec3 shotDir = Vec3.directionFromRotation(sol.pitchDeg(), sol.yawDeg()).normalize();

        BaseShellEntity rocket = new BaseShellEntity(level, this, muzzle, shotDir, stats);
        level.addFreshEntity(rocket);
        this.entityData.set(DATA_BACK_FIRE_SEQ, this.entityData.get(DATA_BACK_FIRE_SEQ) + 1);

        level.sendParticles(ModParticles.MUZZLE_FLASH.get(), muzzle.x, muzzle.y, muzzle.z, 2, 0.06D, 0.06D, 0.06D, 0.02D);
        level.sendParticles(ModParticles.VOXEL_SMOKE.get(), muzzle.x, muzzle.y, muzzle.z, 4, 0.14D, 0.14D, 0.14D, 0.05D);
        level.playSound(null, muzzle.x, muzzle.y, muzzle.z, SoundEvents.FIREWORK_ROCKET_LAUNCH, SoundSource.HOSTILE, 1.35F, 0.84F + this.random.nextFloat() * 0.15F);
    }

    private void startArtilleryBeacon(ServerLevel level, LivingEntity target) {
        Vec3 rawPos = target.position();
        BlockHitResult floorClip = level.clip(new ClipContext(
                rawPos.add(0.0D, 0.5D, 0.0D),
                rawPos.add(0.0D, -12.0D, 0.0D),
                ClipContext.Block.COLLIDER,
                ClipContext.Fluid.NONE,
                CollisionContext.empty()
        ));
        Vec3 beaconPos = floorClip.getType() != HitResult.Type.MISS ? floorClip.getLocation() : rawPos;

        this.activeBeaconId = this.tickCount * 31 + this.getId() * 7 + (this.random.nextInt(99) + 1);
        this.activeBeaconPos = beaconPos;
        this.activeBeaconRemainingTicks = BEACON_WARNING_TICKS;
        this.activeBeaconLaunched = false;
        this.activeBeaconDirectFallback = false;

        PacketDistributor.sendToPlayersNear(
                level, null, beaconPos.x, beaconPos.y, beaconPos.z, 140.0D,
                new S2CArtilleryBeaconPayload(
                        this.activeBeaconId,
                        beaconPos.x, beaconPos.y, beaconPos.z,
                        ShellStats.BASTION_BEACON_STRIKE.explosionRadius(),
                        BEACON_WARNING_TICKS,
                        false
                )
        );
        level.playSound(null, beaconPos.x, beaconPos.y + 0.5D, beaconPos.z,
                SoundEvents.BEACON_POWER_SELECT, SoundSource.HOSTILE, 1.4F, 1.25F);
        level.playSound(null, this.getX(), this.getY() + 3.4D, this.getZ(),
                SoundEvents.BEACON_ACTIVATE, SoundSource.HOSTILE, 1.1F, 1.45F);
    }

    private void tickPendingBeaconCountdown(ServerLevel level) {
        if (this.activeBeaconId < 0 || this.activeBeaconRemainingTicks <= 0) {
            return;
        }
        this.activeBeaconRemainingTicks--;
        if (this.activeBeaconRemainingTicks == 40 || this.activeBeaconRemainingTicks == 30
                || this.activeBeaconRemainingTicks == 20 || this.activeBeaconRemainingTicks == 14
                || this.activeBeaconRemainingTicks == 10 || this.activeBeaconRemainingTicks == 6) {
            float pitch = this.activeBeaconRemainingTicks <= 14 ? 1.75F : 1.35F;
            level.playSound(null, this.activeBeaconPos.x, this.activeBeaconPos.y + 0.5D, this.activeBeaconPos.z,
                    SoundEvents.NOTE_BLOCK_PLING.value(), SoundSource.HOSTILE, 1.2F, pitch);
        }

        if (!this.activeBeaconLaunched && this.activeBeaconRemainingTicks == BEACON_LAUNCH_REMAINING) {
            this.activeBeaconLaunched = true;
            this.entityData.set(DATA_BACK_FIRE_SEQ, this.entityData.get(DATA_BACK_FIRE_SEQ) + 1);

            Vec3 mortarMuzzle = this.getBackWeaponPivotPos(1.0F).add(this.getBackAimDirection().scale(getBackBarrelLen(MechWeaponKind.BACK_BEACON_ARTILLERY)));
            level.sendParticles(ModParticles.MUZZLE_FLASH.get(), mortarMuzzle.x, mortarMuzzle.y, mortarMuzzle.z, 4, 0.16D, 0.16D, 0.16D, 0.04D);
            level.sendParticles(ModParticles.VOXEL_SMOKE.get(), mortarMuzzle.x, mortarMuzzle.y, mortarMuzzle.z, 14, 0.25D, 0.25D, 0.25D, 0.08D);
            level.playSound(null, mortarMuzzle.x, mortarMuzzle.y, mortarMuzzle.z,
                    SoundEvents.GENERIC_EXPLODE.value(), SoundSource.HOSTILE, 2.2F, 0.62F);

            Vec3 skyStart = this.activeBeaconPos.add(0.0D, 0.8D, 0.0D);
            Vec3 skyCheckEnd = this.activeBeaconPos.add(0.0D, 28.0D, 0.0D);
            BlockHitResult ceiling = level.clip(new ClipContext(
                    skyStart, skyCheckEnd, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, CollisionContext.empty()
            ));
            double clearHeight = ceiling.getType() != HitResult.Type.MISS
                    ? Math.max(0.0D, ceiling.getLocation().y - this.activeBeaconPos.y - 0.8D)
                    : 28.0D;

            if (clearHeight >= 5.0D) {
                Vec3 dropSpawn = this.activeBeaconPos.add(0.0D, clearHeight, 0.0D);
                BaseShellEntity strikeShell = new BaseShellEntity(
                        level, this, dropSpawn, new Vec3(0.0D, -1.0D, 0.0D), ShellStats.BASTION_BEACON_STRIKE
                );
                level.addFreshEntity(strikeShell);
            } else {
                this.activeBeaconDirectFallback = true;
            }
        }

        if (this.activeBeaconRemainingTicks <= 0) {
            if (this.activeBeaconDirectFallback) {
                ShellStats stats = ShellStats.BASTION_BEACON_STRIKE;
                CustomExplosion.explode(
                        level, this, this, this.activeBeaconPos.add(0.0D, 0.4D, 0.0D),
                        stats.explosionRadius(), stats.damage(), stats.knockbackStrength(),
                        stats.damageType(), -1, stats.damageProfile()
                );
            }
            this.activeBeaconId = -1;
            this.activeBeaconDirectFallback = false;
        }
    }

    private void cancelPendingBeaconIfUnlaunched(ServerLevel level) {
        if (this.activeBeaconId >= 0 && !this.activeBeaconLaunched) {
            PacketDistributor.sendToPlayersNear(
                    level, null, this.activeBeaconPos.x, this.activeBeaconPos.y, this.activeBeaconPos.z, 140.0D,
                    new S2CArtilleryBeaconPayload(
                            this.activeBeaconId,
                            this.activeBeaconPos.x, this.activeBeaconPos.y, this.activeBeaconPos.z,
                            ShellStats.BASTION_BEACON_STRIKE.explosionRadius(),
                            0,
                            true
                    )
            );
            this.activeBeaconId = -1;
            this.activeBeaconRemainingTicks = 0;
        }
    }

    // -------------------------------------------------------------------------
    // Client Accessors for Model & VFX Renderer
    // -------------------------------------------------------------------------
    public ArmRuntime getRightArmRuntime() {
        return this.rightArm;
    }

    public ArmRuntime getLeftArmRuntime() {
        return this.leftArm;
    }

    public ShoulderRuntime getLeftShoulderRuntime() {
        return this.leftShoulder;
    }

    public ShoulderRuntime getRightShoulderRuntime() {
        return this.rightShoulder;
    }

    public boolean isRightArmActive() {
        return this.rightArm.isActiveClient(this.entityData);
    }

    public boolean isLeftArmActive() {
        return this.leftArm.isActiveClient(this.entityData);
    }

    public boolean isLeftMeleeSwingingClient() {
        return this.clientLeftMeleeTicks > 0;
    }

    public boolean isRightMeleeSwingingClient() {
        return this.clientRightMeleeTicks > 0;
    }

    public float getInterpolatedStridePhase(float partialTick) {
        return Mth.lerp(partialTick, this.prevStridePhase, this.stridePhase);
    }

    public float getInterpolatedStrideAmplitude(float partialTick) {
        return Mth.lerp(partialTick, this.prevStrideAmplitude, this.strideAmplitude);
    }

    public float getInterpolatedBackRelYaw(float partialTick) {
        return Mth.lerp(partialTick, this.prevBackRelYaw, this.clientBackRelYaw);
    }

    public float getInterpolatedBackPitch(float partialTick) {
        return Mth.lerp(partialTick, this.prevBackPitch, this.clientBackPitch);
    }

    public float getInterpolatedBackRecoil(float partialTick) {
        return Mth.lerp(partialTick, this.prevBackRecoil, this.backRecoil);
    }

    public int getBackChargeTicksClient() {
        return this.entityData.get(DATA_BACK_CHARGE_TICKS);
    }

    public int getBackRailgunChargeMaxTicks() {
        return RAILGUN_CHARGE_TICKS;
    }

    public int getBackRailgunLockStartTick() {
        return RAILGUN_LOCK_START_TICK;
    }

    public float getBackLaserLengthClient() {
        return this.entityData.get(DATA_BACK_LASER_LEN);
    }

    // -------------------------------------------------------------------------
    // Destruction, Events, Sounds & NBT Serialization
    // -------------------------------------------------------------------------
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
        this.cancelPendingBeaconIfUnlaunched(serverLevel);
        this.dropSalvagedWeapons(serverLevel);
        this.entityData.set(DATA_RIGHT_ARM_WEAPON, MechWeaponKind.NONE.id());
        this.entityData.set(DATA_LEFT_ARM_WEAPON, MechWeaponKind.NONE.id());
        this.entityData.set(DATA_LEFT_SHOULDER_WEAPON, MechWeaponKind.NONE.id());
        this.entityData.set(DATA_RIGHT_SHOULDER_WEAPON, MechWeaponKind.NONE.id());
        this.entityData.set(DATA_BACK_WEAPON, MechWeaponKind.NONE.id());

        MachineDestructionHelper.triggerCollapse(
                serverLevel,
                this,
                this.yBodyRot,
                0.0F,
                S2CMachineDestructionPayload.PROFILE_BASTION_MECH,
                1.85F
        );
    }

    @Override
    protected void playStepSound(BlockPos pos, BlockState state) {
        this.playSound(SoundEvents.IRON_GOLEM_STEP, 1.15F, 0.58F + this.random.nextFloat() * 0.06F);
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
    public void addAdditionalSaveData(CompoundTag compound) {
        super.addAdditionalSaveData(compound);
        compound.putInt("Faction", this.getFaction().id());
        compound.putByte("DeployState", this.getDeployState());
        compound.putFloat("DeployProgress", this.getDeployProgress());
        compound.putInt("DeployTimer", this.deployTimerTicks);
        compound.putFloat("RightHeat", this.rightArm.heat);
        compound.putBoolean("RightOverheated", this.rightArm.overheated);
        compound.putFloat("LeftHeat", this.leftArm.heat);
        compound.putBoolean("LeftOverheated", this.leftArm.overheated);
        this.saveMechWeapons(compound);
    }

    @Override
    public void readAdditionalSaveData(CompoundTag compound) {
        super.readAdditionalSaveData(compound);
        if (compound.contains("Faction")) {
            int id = compound.getInt("Faction");
            Faction[] values = Faction.values();
            this.setFaction(id >= 0 && id < values.length ? values[id] : Faction.EMERALD);
        }
        byte savedDeploy = compound.getByte("DeployState");
        if (savedDeploy == DEPLOY_ANCHORED || savedDeploy == DEPLOY_DEPLOYING || savedDeploy == DEPLOY_UNDEPLOYING) {
            this.entityData.set(DATA_DEPLOY_STATE, savedDeploy);
            this.entityData.set(DATA_DEPLOY_PROGRESS, Mth.clamp(compound.getFloat("DeployProgress"), 0.0F, 1.0F));
            this.deployTimerTicks = Mth.clamp(compound.getInt("DeployTimer"), 0, DEPLOY_TRANSITION_TICKS);
            if (savedDeploy == DEPLOY_ANCHORED) {
                this.applyAnchoredModifiers();
            }
        }
        this.rightArm.heat = Mth.clamp(compound.getFloat("RightHeat"), 0.0F, 100.0F);
        this.rightArm.overheated = compound.getBoolean("RightOverheated");
        this.leftArm.heat = Mth.clamp(compound.getFloat("LeftHeat"), 0.0F, 100.0F);
        this.leftArm.overheated = compound.getBoolean("LeftOverheated");
        this.entityData.set(DATA_RIGHT_HEAT, this.rightArm.heat);
        this.entityData.set(DATA_RIGHT_OVERHEATED, this.rightArm.overheated);
        this.entityData.set(DATA_LEFT_HEAT, this.leftArm.heat);
        this.entityData.set(DATA_LEFT_OVERHEATED, this.leftArm.overheated);

        this.loadMechWeapons(compound);
        this.entityData.set(DATA_RIGHT_ARM_WEAPON, sanitizeSlotKind(this.weaponInventory.getItem(SLOT_RIGHT_ARM), MechSlotType.ARM_WEAPON).id());
        this.entityData.set(DATA_LEFT_ARM_WEAPON, sanitizeSlotKind(this.weaponInventory.getItem(SLOT_LEFT_ARM), MechSlotType.ARM_WEAPON).id());
        this.entityData.set(DATA_LEFT_SHOULDER_WEAPON, sanitizeSlotKind(this.weaponInventory.getItem(SLOT_LEFT_SHOULDER), MechSlotType.SHOULDER_WEAPON).id());
        this.entityData.set(DATA_RIGHT_SHOULDER_WEAPON, sanitizeSlotKind(this.weaponInventory.getItem(SLOT_RIGHT_SHOULDER), MechSlotType.SHOULDER_WEAPON).id());
        this.entityData.set(DATA_BACK_WEAPON, sanitizeSlotKind(this.weaponInventory.getItem(SLOT_BACK_DEPLOY), MechSlotType.BACK_DEPLOY_WEAPON).id());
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

    private static boolean hasColliderBlock(Level level, Vec3 start, Vec3 end) {
        return level.clip(new ClipContext(
                start, end, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, CollisionContext.empty()
        )).getType() != HitResult.Type.MISS;
    }

    // -------------------------------------------------------------------------
    // Per-Arm & Per-Shoulder Runtimes
    // -------------------------------------------------------------------------
    public static final class ArmRuntime {
        public final int sideSign; // +1 right, -1 left
        public final float stowedMinYawDeg;
        public final float stowedMaxYawDeg;
        public final float anchoredMinYawDeg;
        public final float anchoredMaxYawDeg;
        public final EntityDataAccessor<Byte> weaponAcc;
        public final EntityDataAccessor<Boolean> activeAcc;
        public final EntityDataAccessor<Boolean> firingAcc;
        public final EntityDataAccessor<Float> relYawAcc;
        public final EntityDataAccessor<Float> pitchAcc;
        public final EntityDataAccessor<Float> heatAcc;
        public final EntityDataAccessor<Boolean> overheatedAcc;
        public final EntityDataAccessor<Integer> fireSeqAcc;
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
        private final ChainfistBehavior.ArmChannel chainChannel;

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

        ArmRuntime(
                int sideSign, float stowedMinYawDeg, float stowedMaxYawDeg, float anchoredMinYawDeg, float anchoredMaxYawDeg,
                EntityDataAccessor<Byte> weaponAcc, EntityDataAccessor<Boolean> activeAcc, EntityDataAccessor<Boolean> firingAcc,
                EntityDataAccessor<Float> relYawAcc, EntityDataAccessor<Float> pitchAcc, EntityDataAccessor<Float> heatAcc,
                EntityDataAccessor<Boolean> overheatedAcc, EntityDataAccessor<Integer> fireSeqAcc,
                EntityDataAccessor<Byte> chainStateAcc, EntityDataAccessor<Float> chainRampAcc,
                EntityDataAccessor<Integer> sawTargetIdAcc, Supplier<SynchedEntityData> dataSupplier,
                BooleanSupplier chainfistEquippedSupplier
        ) {
            this.sideSign = sideSign;
            this.stowedMinYawDeg = stowedMinYawDeg;
            this.stowedMaxYawDeg = stowedMaxYawDeg;
            this.anchoredMinYawDeg = anchoredMinYawDeg;
            this.anchoredMaxYawDeg = anchoredMaxYawDeg;
            this.weaponAcc = weaponAcc;
            this.activeAcc = activeAcc;
            this.firingAcc = firingAcc;
            this.relYawAcc = relYawAcc;
            this.pitchAcc = pitchAcc;
            this.heatAcc = heatAcc;
            this.overheatedAcc = overheatedAcc;
            this.fireSeqAcc = fireSeqAcc;
            this.sawTargetIdAcc = sawTargetIdAcc;
            this.chainChannel = new ChainfistBehavior.ArmChannel(
                    sideSign, chainStateAcc, chainRampAcc, sawTargetIdAcc, fireSeqAcc,
                    chainfistEquippedSupplier, () -> this.meleeCooldownTicks, cd -> this.meleeCooldownTicks = cd,
                    (active, firing) -> this.setActiveFiring(dataSupplier.get(), active, firing)
            );
        }

        public float minYawDeg(boolean anchored) {
            return anchored ? this.anchoredMinYawDeg : this.stowedMinYawDeg;
        }

        public float maxYawDeg(boolean anchored) {
            return anchored ? this.anchoredMaxYawDeg : this.stowedMaxYawDeg;
        }

        public ChainfistBehavior.ArmChannel getChainChannel() {
            return this.chainChannel;
        }

        void resetChainfistState(SynchedEntityData data) {
            this.soundCooldown = 0;
            this.chainChannel.resetServerState(data);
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

        void tickClient(SynchedEntityData data, MechWeaponKind kind, boolean targetLocked) {
            this.prevBarrelSpin = this.barrelSpin;
            ChainfistBehavior.tickClientArm(data, this.chainChannel, targetLocked);
            if (kind == MechWeaponKind.ARM_GATLING || kind == MechWeaponKind.ARM_CHAINFIST) {
                float targetSpeed = kind == MechWeaponKind.ARM_CHAINFIST
                        ? ChainfistBehavior.computeTargetSpinSpeed(
                                this.chainChannel.getState(data),
                                Mth.clamp(this.chainChannel.getRamp(data), 1.0F, ChainfistBehavior.SAW_MAX_RAMP),
                                targetLocked)
                        : (data.get(this.firingAcc) ? 1.15F : (data.get(this.activeAcc) ? 0.55F : 0.0F));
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
            if (seq != this.lastFireSeq) {
                this.lastFireSeq = seq;
                this.recoil = 1.0F;
            } else {
                float decay = kind == MechWeaponKind.ARM_GATLING ? 0.45F : (kind == MechWeaponKind.ARM_PILE_BUNKER ? 0.09F : 0.20F);
                this.recoil = Math.max(0.0F, this.recoil - decay);
            }
        }

        public float getInterpolatedBarrelSpin(float pt) { return Mth.lerp(pt, this.prevBarrelSpin, this.barrelSpin); }
        public float getInterpolatedRelYaw(float pt) { return Mth.lerp(pt, this.prevRelYaw, this.clientRelYaw); }
        public float getInterpolatedPitch(float pt) { return Mth.lerp(pt, this.prevPitch, this.clientPitch); }
        public float getInterpolatedRecoil(float pt) { return Mth.lerp(pt, this.prevRecoil, this.recoil); }
    }

    public static final class ShoulderRuntime {
        public final int sideSign; // -1 left, +1 right
        public final float stowedMinYawDeg;
        public final float stowedMaxYawDeg;
        public final float anchoredMinYawDeg;
        public final float anchoredMaxYawDeg;
        public final EntityDataAccessor<Byte> missilePhaseAcc;
        public final EntityDataAccessor<Float> relYawAcc;
        public final EntityDataAccessor<Float> pitchAcc;
        public final EntityDataAccessor<Integer> fireSeqAcc;
        public final EntityDataAccessor<Boolean> chargingAcc;

        private int howitzerCooldown = 25;
        private int amCooldown = 20;
        private int amChargeTimer = 0;
        private int missileCooldown = 40;
        private int pendingMissileCooldown = MISSILE_COOLDOWN_TICKS;
        private int missileStowTimer = 0;
        private int missilePhaseTimer = 0;
        private int missileScanCooldown = 0;
        private int salvoRemaining = 0;
        private int salvoFiredCount = 0;
        private int salvoDelay = 0;
        private int nextTubeIndex = 0;
        private int targetId = -1;
        private int[] plannedSalvoTargetIds = new int[MISSILE_SALVO_SIZE];
        private final Set<Integer> committedSalvoTargetIds = new LinkedHashSet<>();
        private final Map<Integer, Integer> firedCountByTargetId = new HashMap<>();

        private float prevLidOpen = 0.0F;
        private float lidOpen = 0.0F;
        private float prevPodElev = 0.0F;
        private float podElev = 0.0F;
        private float prevRelYaw = 0.0F;
        private float clientRelYaw = 0.0F;
        private float prevPitch = 0.0F;
        private float clientPitch = 0.0F;
        private float prevRecoil = 0.0F;
        private float recoil = 0.0F;
        private int lastFireSeq = 0;

        ShoulderRuntime(
                int sideSign, float stowedMinYawDeg, float stowedMaxYawDeg, float anchoredMinYawDeg, float anchoredMaxYawDeg,
                EntityDataAccessor<Byte> missilePhaseAcc, EntityDataAccessor<Float> relYawAcc, EntityDataAccessor<Float> pitchAcc,
                EntityDataAccessor<Integer> fireSeqAcc, EntityDataAccessor<Boolean> chargingAcc
        ) {
            this.sideSign = sideSign;
            this.stowedMinYawDeg = stowedMinYawDeg;
            this.stowedMaxYawDeg = stowedMaxYawDeg;
            this.anchoredMinYawDeg = anchoredMinYawDeg;
            this.anchoredMaxYawDeg = anchoredMaxYawDeg;
            this.missilePhaseAcc = missilePhaseAcc;
            this.relYawAcc = relYawAcc;
            this.pitchAcc = pitchAcc;
            this.fireSeqAcc = fireSeqAcc;
            this.chargingAcc = chargingAcc;
        }

        public float minYawDeg(boolean anchored) {
            return anchored ? this.anchoredMinYawDeg : this.stowedMinYawDeg;
        }

        public float maxYawDeg(boolean anchored) {
            return anchored ? this.anchoredMaxYawDeg : this.stowedMaxYawDeg;
        }

        public boolean isMissileLaunching(SynchedEntityData data, MechWeaponKind kind) {
            if (kind != MechWeaponKind.SHOULDER_MISSILE_POD) {
                return false;
            }
            byte phase = data.get(this.missilePhaseAcc);
            return phase == MISSILE_PHASE_OPENING || phase == MISSILE_PHASE_ELEVATING || phase == MISSILE_PHASE_FIRING;
        }

        public boolean isMissileReady(SynchedEntityData data, MechWeaponKind kind) {
            return kind == MechWeaponKind.SHOULDER_MISSILE_POD
                    && data.get(this.missilePhaseAcc) == MISSILE_PHASE_COOLDOWN
                    && this.missileCooldown <= 0;
        }

        void onWeaponSwapped(SynchedEntityData data) {
            data.set(this.chargingAcc, false);
            data.set(this.relYawAcc, 0.0F);
            data.set(this.pitchAcc, 0.0F);
            data.set(this.missilePhaseAcc, MISSILE_PHASE_COOLDOWN);
            this.amChargeTimer = 0;
            this.missileCooldown = 20;
            this.missileStowTimer = 0;
            this.salvoRemaining = 0;
            this.salvoFiredCount = 0;
            this.committedSalvoTargetIds.clear();
        }

        void beginStowing(ServerLevel level, BastionMechEntity mech, SynchedEntityData data, boolean fullCooldown) {
            byte cur = data.get(this.missilePhaseAcc);
            if (cur == MISSILE_PHASE_STOWING || cur == MISSILE_PHASE_COOLDOWN) {
                return;
            }
            int cd = fullCooldown
                    ? (mech.isAnchored() ? Math.round(MISSILE_COOLDOWN_TICKS * 0.80F) : MISSILE_COOLDOWN_TICKS)
                    : 0;
            this.pendingMissileCooldown = cd;
            data.set(this.missilePhaseAcc, MISSILE_PHASE_STOWING);
            this.missileStowTimer = MISSILE_STOW_TICKS;
            level.playSound(null, mech.getX(), mech.getY() + 3.0D, mech.getZ(), SoundEvents.PISTON_CONTRACT, SoundSource.HOSTILE, 0.85F, 1.05F);
        }

        void tickMissileCoolingAndStow(ServerLevel level, BastionMechEntity mech, SynchedEntityData data, MechWeaponKind kind) {
            if (kind == MechWeaponKind.SHOULDER_MISSILE_POD) {
                byte phase = data.get(this.missilePhaseAcc);
                if (phase == MISSILE_PHASE_COOLDOWN) {
                    if (this.missileCooldown > 0) {
                        this.missileCooldown--;
                    }
                } else if (phase == MISSILE_PHASE_STOWING) {
                    this.missileStowTimer--;
                    if (this.missileStowTimer <= 0) {
                        data.set(this.missilePhaseAcc, MISSILE_PHASE_COOLDOWN);
                        this.missileCooldown = this.pendingMissileCooldown;
                        this.pendingMissileCooldown = MISSILE_COOLDOWN_TICKS;
                    }
                }
            } else if (data.get(this.missilePhaseAcc) != MISSILE_PHASE_COOLDOWN) {
                data.set(this.missilePhaseAcc, MISSILE_PHASE_COOLDOWN);
            }
        }

        void tickClient(SynchedEntityData data, MechWeaponKind kind) {
            this.prevLidOpen = this.lidOpen;
            this.prevPodElev = this.podElev;
            if (kind == MechWeaponKind.SHOULDER_MISSILE_POD) {
                byte phase = data.get(this.missilePhaseAcc);
                switch (phase) {
                    case MISSILE_PHASE_OPENING -> {
                        this.lidOpen = Mth.approach(this.lidOpen, 1.0F, 0.19F);
                        this.podElev = Mth.approach(this.podElev, 0.0F, 0.08F);
                    }
                    case MISSILE_PHASE_ELEVATING, MISSILE_PHASE_FIRING -> {
                        this.lidOpen = 1.0F;
                        this.podElev = Mth.approach(this.podElev, MAX_POD_ELEV_RAD, 0.075F);
                    }
                    default -> {
                        this.podElev = Mth.approach(this.podElev, 0.0F, 0.085F);
                        if (this.podElev < 0.08F) {
                            this.lidOpen = Mth.approach(this.lidOpen, 0.0F, 0.19F);
                        }
                    }
                }
            } else {
                this.lidOpen = 0.0F;
                this.podElev = 0.0F;
            }
            this.prevRelYaw = this.clientRelYaw;
            this.prevPitch = this.clientPitch;
            this.clientRelYaw = Mth.lerp(0.55F, this.clientRelYaw, data.get(this.relYawAcc));
            this.clientPitch = Mth.lerp(0.55F, this.clientPitch, data.get(this.pitchAcc));
            this.prevRecoil = this.recoil;
            int seq = data.get(this.fireSeqAcc);
            if (seq != this.lastFireSeq) {
                this.lastFireSeq = seq;
                this.recoil = 1.0F;
            } else {
                this.recoil = Math.max(0.0F, this.recoil - 0.14F);
            }
        }

        public float getInterpolatedLidOpen(float pt) { return Mth.lerp(pt, this.prevLidOpen, this.lidOpen); }
        public float getInterpolatedPodElev(float pt) { return Mth.lerp(pt, this.prevPodElev, this.podElev); }
        public float getInterpolatedRelYaw(float pt) { return Mth.lerp(pt, this.prevRelYaw, this.clientRelYaw); }
        public float getInterpolatedPitch(float pt) { return Mth.lerp(pt, this.prevPitch, this.clientPitch); }
        public float getInterpolatedRecoil(float pt) { return Mth.lerp(pt, this.prevRecoil, this.recoil); }
    }

    // -------------------------------------------------------------------------
    // Bastion Combat AI Goal (Deploy/Undeploy, 5-Slot Dispatch, Staggered Salvos)
    // -------------------------------------------------------------------------
    private static final class BastionCombatGoal extends Goal {
        private final BastionMechEntity mech;

        private int noTargetTicks = 0;
        private int outOfRangeTicks = 0;
        private int rearThreatTicks = 0;
        private int heavyMeleeStaggerTicks = 0;
        private boolean nextBareSwingLeft = true;

        private int railgunCooldown = 30;
        private int railgunChargeTimer = 0;
        private int railgunTargetId = -1;
        private int siegeCooldown = 25;
        private int satRocketCooldown = 30;
        private int satRocketSalvoRemaining = 0;
        private int satRocketIntervalTimer = 0;
        private int satRocketTubeIndex = 0;
        private Vec3 satRocketZoneCenter = Vec3.ZERO;
        private int satRocketTargetId = -1;
        private int beaconCooldown = 35;

        BastionCombatGoal(BastionMechEntity mech) {
            this.mech = mech;
            this.setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK));
        }

        @Override
        public boolean canUse() {
            if (this.mech.isUnderModification()) {
                return false;
            }
            LivingEntity target = this.mech.getTarget();
            return (target != null && target.isAlive() && !target.isSpectator())
                    || this.mech.isAnchored()
                    || this.mech.getDeployState() != DEPLOY_STOWED
                    || this.mech.isAnyShoulderMissileLaunching()
                    || this.mech.isAnyChainfistFinishingSwing();
        }

        @Override
        public boolean canContinueToUse() {
            return this.canUse();
        }

        @Override
        public void start() {
            this.noTargetTicks = 0;
            this.outOfRangeTicks = 0;
            this.rearThreatTicks = 0;
        }

        @Override
        public void stop() {
            this.mech.getNavigation().stop();
            this.mech.combatBodyLockActive = false;
            this.mech.rightArm.resetCombatState(this.mech.entityData);
            this.mech.leftArm.resetCombatState(this.mech.entityData);
            this.railgunChargeTimer = 0;
            this.mech.entityData.set(DATA_BACK_CHARGE_TICKS, 0);
            this.satRocketSalvoRemaining = 0;
            if (this.mech.level() instanceof ServerLevel level) {
                if (this.mech.getDeployState() == DEPLOY_ANCHORED || this.mech.getDeployState() == DEPLOY_DEPLOYING) {
                    this.mech.beginUndeploying(level);
                }
            }
        }

        @Override
        public void tick() {
            if (!(this.mech.level() instanceof ServerLevel level)) {
                return;
            }
            this.decrementCooldowns();

            LivingEntity primary = this.mech.getTarget();
            boolean hasPrimary = primary != null && primary.isAlive() && !primary.isSpectator();
            byte deployState = this.mech.getDeployState();
            boolean anchored = deployState == DEPLOY_ANCHORED;
            boolean inTransition = deployState == DEPLOY_DEPLOYING || deployState == DEPLOY_UNDEPLOYING;

            // Body rotation: slow in stowed (8°/12°), very slow in anchored (4°/6°), ultra-slow in transition (3°)
            if (hasPrimary) {
                double distSqr = this.mech.distanceToSqr(primary);
                float turnSpeed = inTransition ? 3.0F
                        : (anchored ? (distSqr <= 64.0D ? 6.0F : 4.0F) : (distSqr <= 64.0D ? 12.0F : 8.0F));
                CombatFacingGuard.turnBodyTowardTarget(this.mech, primary, turnSpeed, 20.0F);
                this.mech.recordCombatBodyYaw(this.mech.yBodyRot);
            } else if (anchored) {
                this.mech.recordCombatBodyYaw(this.mech.yBodyRot);
            } else if (this.mech.isAnyChainfistFinishingSwing()) {
                this.mech.recordCombatBodyYaw(this.mech.yBodyRot);
            } else {
                this.mech.combatBodyLockActive = false;
            }

            // Evaluate Deploy / Undeploy decision
            this.tickDeployPolicy(level, primary, hasPrimary);

            // Defensive close-range arm melee (or pure melee if no ranged/back weapon)
            this.tickMeleeArms(level, hasPrimary ? primary : null);

            // While transitioning deploy legs, suspend heavy dorsal/arm firing? Arms/shoulders can still defend if stowed/anchored
            if (hasPrimary) {
                this.updateMovementStance(primary, deployState);
                this.tickDualArms(level, primary, anchored);
            } else {
                this.mech.getNavigation().stop();
                this.mech.rightArm.resetCombatState(this.mech.entityData);
                this.mech.leftArm.resetCombatState(this.mech.entityData);
            }

            // Dual Shoulders (independent, max 1 shield generator, staggered missiles, +20% range & -20% CD when anchored)
            this.tickShoulderSlot(level, this.mech.leftShoulder, this.mech.getLeftShoulderWeapon(), primary, anchored);
            this.tickShoulderSlot(level, this.mech.rightShoulder, this.mech.getRightShoulderWeapon(), primary, anchored);

            // Dorsal Back Deployable Weapon (STRICTLY locked unless DEPLOY_ANCHORED!)
            this.tickBackDeployWeapon(level, primary, anchored);
        }

        private void decrementCooldowns() {
            if (this.mech.rightArm.meleeCooldownTicks > 0) this.mech.rightArm.meleeCooldownTicks--;
            if (this.mech.leftArm.meleeCooldownTicks > 0) this.mech.leftArm.meleeCooldownTicks--;
            if (this.heavyMeleeStaggerTicks > 0) this.heavyMeleeStaggerTicks--;
            if (this.mech.leftShoulder.howitzerCooldown > 0) this.mech.leftShoulder.howitzerCooldown--;
            if (this.mech.leftShoulder.amCooldown > 0) this.mech.leftShoulder.amCooldown--;
            if (this.mech.leftShoulder.missileScanCooldown > 0) this.mech.leftShoulder.missileScanCooldown--;
            if (this.mech.rightShoulder.howitzerCooldown > 0) this.mech.rightShoulder.howitzerCooldown--;
            if (this.mech.rightShoulder.amCooldown > 0) this.mech.rightShoulder.amCooldown--;
            if (this.mech.rightShoulder.missileScanCooldown > 0) this.mech.rightShoulder.missileScanCooldown--;
            if (this.railgunCooldown > 0) this.railgunCooldown--;
            if (this.siegeCooldown > 0) this.siegeCooldown--;
            if (this.satRocketCooldown > 0) this.satRocketCooldown--;
            if (this.beaconCooldown > 0) this.beaconCooldown--;
        }

        private void tickDeployPolicy(ServerLevel level, @Nullable LivingEntity primary, boolean hasPrimary) {
            byte state = this.mech.getDeployState();
            if (state == DEPLOY_STOWED) {
                if (!hasPrimary || !this.mech.onGround() || !this.mech.hasAnyRangedOrBackWeapon()) {
                    return;
                }
                MechWeaponKind back = this.mech.getBackWeapon();
                double triggerRange = back.isBackDeployWeapon() ? back.effectiveRange() : 48.0D;
                double distSqr = this.mech.distanceToSqr(primary);
                float desiredWorldYaw = CombatFacingGuard.yawTo(this.mech, primary.getBoundingBox().getCenter());
                float relYaw = Math.abs(Mth.wrapDegrees(desiredWorldYaw - this.mech.yBodyRot));
                if (distSqr <= triggerRange * triggerRange && relYaw <= BACK_MAX_REL_YAW_DEG) {
                    this.mech.beginDeploying(level);
                    this.noTargetTicks = 0;
                    this.outOfRangeTicks = 0;
                    this.rearThreatTicks = 0;
                }
            } else if (state == DEPLOY_ANCHORED) {
                if (!hasPrimary) {
                    this.noTargetTicks++;
                    this.outOfRangeTicks = 0;
                    this.rearThreatTicks = 0;
                    if (this.noTargetTicks >= 100 && this.railgunChargeTimer == 0 && this.satRocketSalvoRemaining == 0) {
                        this.mech.beginUndeploying(level);
                    }
                    return;
                }
                this.noTargetTicks = 0;

                double maxWeaponRange = this.computeMaxRangedReach();
                double distSqr = this.mech.distanceToSqr(primary);
                if (distSqr > maxWeaponRange * maxWeaponRange) {
                    this.outOfRangeTicks++;
                } else {
                    this.outOfRangeTicks = 0;
                }

                float worldYaw = CombatFacingGuard.yawTo(this.mech, primary.getBoundingBox().getCenter());
                float absRel = Math.abs(Mth.wrapDegrees(worldYaw - this.mech.yBodyRot));
                if (absRel > BACK_MAX_REL_YAW_DEG && (distSqr <= 12.0D * 12.0D || this.mech.recentRearWeakpointHitsTicks > 0)) {
                    this.rearThreatTicks++;
                } else {
                    this.rearThreatTicks = 0;
                }

                boolean canSafelyPack = this.railgunChargeTimer == 0 && this.satRocketSalvoRemaining == 0 && this.mech.activeBeaconId < 0;
                if (canSafelyPack && (this.outOfRangeTicks >= 60 || this.rearThreatTicks >= 40)) {
                    this.mech.beginUndeploying(level);
                }
            }
        }

        private double computeMaxRangedReach() {
            double best = 0.0D;
            if (this.mech.getRightArmWeapon().isRangedArmWeapon()) {
                best = Math.max(best, this.mech.getRightArmWeapon().effectiveRange());
            }
            if (this.mech.getLeftArmWeapon().isRangedArmWeapon()) {
                best = Math.max(best, this.mech.getLeftArmWeapon().effectiveRange());
            }
            double shMult = this.mech.isAnchored() ? 1.20D : 1.0D;
            if (this.mech.getLeftShoulderWeapon().isOffensiveShoulderWeapon()) {
                best = Math.max(best, this.mech.getLeftShoulderWeapon().effectiveRange() * shMult);
            }
            if (this.mech.getRightShoulderWeapon().isOffensiveShoulderWeapon()) {
                best = Math.max(best, this.mech.getRightShoulderWeapon().effectiveRange() * shMult);
            }
            if (this.mech.getBackWeapon().isBackDeployWeapon()) {
                best = Math.max(best, this.mech.getBackWeapon().effectiveRange());
            }
            return best;
        }

        private void updateMovementStance(LivingEntity primary, byte deployState) {
            if (deployState != DEPLOY_STOWED) {
                this.mech.getNavigation().stop();
                return;
            }
            if (!this.mech.hasAnyRangedOrBackWeapon()) {
                double dist = Math.sqrt(this.mech.distanceToSqr(primary));
                if (dist > 3.2D) {
                    this.mech.getNavigation().moveTo(primary, 1.08D);
                } else {
                    this.mech.getNavigation().stop();
                }
                return;
            }
            // Ranged / Siege Bastion walks until within effective deploy range + LOS (NEVER commits melee charge like HeavyMech)
            double engageDist = this.mech.getBackWeapon().isBackDeployWeapon()
                    ? this.mech.getBackWeapon().preferredRange()
                    : 38.0D;
            double dist = Math.sqrt(this.mech.distanceToSqr(primary));
            if (dist > engageDist || !this.mech.getSensing().hasLineOfSight(primary)) {
                this.mech.getNavigation().moveTo(primary, 1.0D);
            } else {
                this.mech.getNavigation().stop();
            }
        }

        // ---------------------------------------------------------------------
        // Melee Dispatch (Defensive Counter when Ranged/Back Weapons Mounted)
        // ---------------------------------------------------------------------
        private void tickMeleeArms(ServerLevel level, @Nullable LivingEntity primary) {
            if (!this.mech.canUseMeleeSlam()) {
                return;
            }
            MechWeaponKind rightKind = this.mech.getRightArmWeapon();
            MechWeaponKind leftKind = this.mech.getLeftArmWeapon();

            if (rightKind == MechWeaponKind.NONE && leftKind == MechWeaponKind.NONE) {
                if (this.mech.rightArm.meleeCooldownTicks <= 0) {
                    LivingEntity bare = this.findMeleeTarget(level, MELEE_AOE_RANGE, 55.0F, MechWeaponKind.NONE, primary);
                    if (bare != null) {
                        this.mech.rightArm.meleeCooldownTicks = MELEE_COOLDOWN_TICKS;
                        this.mech.executeFanMeleeSlam(level, this.nextBareSwingLeft);
                        this.nextBareSwingLeft = !this.nextBareSwingLeft;
                    }
                }
                return;
            }

            if (rightKind.isMeleeArmWeapon()) {
                this.tickSingleMeleeArm(level, this.mech.rightArm, rightKind, this.mech.leftArm, leftKind, primary);
            }
            if (leftKind.isMeleeArmWeapon()) {
                this.tickSingleMeleeArm(level, this.mech.leftArm, leftKind, this.mech.rightArm, rightKind, primary);
            }
            boolean bareUnlocked = MechMeleePolicy.isBareHandUnlocked(
                    new MechMeleePolicy.MeleeArmStatus(rightKind, this.mech.rightArm.meleeCooldownTicks,
                            rightKind == MechWeaponKind.ARM_CHAINFIST && this.mech.rightArm.chainChannel.isActivelyExecuting(this.mech.entityData)),
                    new MechMeleePolicy.MeleeArmStatus(leftKind, this.mech.leftArm.meleeCooldownTicks,
                            leftKind == MechWeaponKind.ARM_CHAINFIST && this.mech.leftArm.chainChannel.isActivelyExecuting(this.mech.entityData))
            );
            if (bareUnlocked) {
                if (rightKind == MechWeaponKind.NONE) {
                    this.tickSingleMeleeArm(level, this.mech.rightArm, rightKind, this.mech.leftArm, leftKind, primary);
                }
                if (leftKind == MechWeaponKind.NONE) {
                    this.tickSingleMeleeArm(level, this.mech.leftArm, leftKind, this.mech.rightArm, rightKind, primary);
                }
            }
        }

        private void tickSingleMeleeArm(
                ServerLevel level, ArmRuntime arm, MechWeaponKind kind, ArmRuntime otherArm, MechWeaponKind otherKind, @Nullable LivingEntity primary
        ) {
            if (arm.soundCooldown > 0 && kind.isMeleeArmWeapon()) {
                arm.soundCooldown--;
            }
            switch (kind) {
                case ARM_CHAINFIST -> ChainfistBehavior.tickServerArm(level, this.mech, arm.chainChannel, primary);
                case ARM_SEISMIC_HAMMER -> {
                    if (arm.meleeCooldownTicks > 0 || this.heavyMeleeStaggerTicks > 0) return;
                    LivingEntity victim = this.findMeleeTarget(level, SEISMIC_HAMMER_RANGE, 75.0F, kind, primary);
                    if (victim != null) {
                        arm.meleeCooldownTicks = SEISMIC_HAMMER_COOLDOWN_TICKS;
                        this.heavyMeleeStaggerTicks = 12;
                        this.mech.executeSeismicHammerSlam(level, arm, victim);
                    }
                }
                case ARM_PILE_BUNKER -> {
                    if (arm.meleeCooldownTicks > 0 || this.heavyMeleeStaggerTicks > 0) return;
                    LivingEntity victim = this.findMeleeTarget(level, PILE_BUNKER_RANGE, 65.0F, kind, primary);
                    if (victim != null) {
                        arm.meleeCooldownTicks = PILE_BUNKER_COOLDOWN_TICKS;
                        this.heavyMeleeStaggerTicks = 12;
                        this.mech.executePileBunkerThrust(level, arm, victim);
                    }
                }
                case NONE -> {
                    if (arm.meleeCooldownTicks > 0 || this.heavyMeleeStaggerTicks > 0) return;
                    LivingEntity victim = this.findMeleeTarget(level, MELEE_AOE_RANGE, 60.0F, kind, primary);
                    if (victim != null) {
                        arm.meleeCooldownTicks = MELEE_COOLDOWN_TICKS;
                        this.heavyMeleeStaggerTicks = 10;
                        this.mech.executeFanMeleeSlam(level, arm.sideSign < 0);
                    }
                }
                default -> {}
            }
        }

        @Nullable
        private LivingEntity findMeleeTarget(ServerLevel level, double range, float halfAngleDeg, MechWeaponKind kind, @Nullable LivingEntity primary) {
            Faction myFaction = this.mech.getFaction();
            double rangeSqr = range * range;
            AABB box = this.mech.getBoundingBox().inflate(range, 2.0D, range);
            List<LivingEntity> candidates = level.getEntitiesOfClass(LivingEntity.class, box, c ->
                    c != this.mech && c.isAlive() && !c.isSpectator()
                            && myFaction.isHostileTo(IFactionUnit.resolveFaction(c))
                            && this.mech.distanceToSqr(c) <= rangeSqr
                            && (this.mech.distanceToSqr(c) <= 1.8D * 1.8D || CombatFacingGuard.isFacingTarget(this.mech, c, halfAngleDeg))
            );
            return candidates.stream().min(Comparator.comparingDouble(this.mech::distanceToSqr)).orElse(null);
        }

        // ---------------------------------------------------------------------
        // Dual Ranged Arms (Asymmetric Firing Arcs Widened When Anchored)
        // ---------------------------------------------------------------------
        private void tickDualArms(ServerLevel level, LivingEntity primary, boolean anchored) {
            MechWeaponKind rightKind = this.mech.getRightArmWeapon();
            MechWeaponKind leftKind = this.mech.getLeftArmWeapon();
            boolean rightRanged = rightKind.isRangedArmWeapon();
            boolean leftRanged = leftKind.isRangedArmWeapon();
            if (!rightRanged) {
                if (!rightKind.isMeleeArmWeapon()) this.mech.rightArm.resetCombatState(this.mech.entityData);
                this.mech.relaxArmGimbal(this.mech.rightArm);
            }
            if (!leftRanged) {
                if (!leftKind.isMeleeArmWeapon()) this.mech.leftArm.resetCombatState(this.mech.entityData);
                this.mech.relaxArmGimbal(this.mech.leftArm);
            }
            if (!rightRanged && !leftRanged) {
                return;
            }

            double scanRadius = Math.max(rightRanged ? rightKind.effectiveRange() : 0.0D, leftRanged ? leftKind.effectiveRange() : 0.0D);
            double coneCos = Math.cos(Math.toRadians(anchored ? 110.0D : 55.0D));
            Vec3 bodyFwd = this.mech.getHorizontalForward();
            AABB box = this.mech.getBoundingBox().inflate(scanRadius, 20.0D, scanRadius);
            List<LivingEntity> pool = level.getEntitiesOfClass(LivingEntity.class, box, c -> {
                if (c == this.mech || !c.isAlive() || c.isSpectator()) return false;
                if (!this.mech.getFaction().isHostileTo(IFactionUnit.resolveFaction(c))) return false;
                if (this.mech.distanceToSqr(c) > scanRadius * scanRadius) return false;
                Vec3 horiz = new Vec3(c.getX() - this.mech.getX(), 0.0D, c.getZ() - this.mech.getZ());
                if (horiz.lengthSqr() > 1.0E-4D && bodyFwd.dot(horiz.normalize()) < coneCos) return false;
                return this.mech.getSensing().hasLineOfSight(c);
            });
            if (primary.isAlive() && this.mech.getSensing().hasLineOfSight(primary) && !pool.contains(primary)) {
                pool.add(primary);
            }

            LivingEntity rightTarget = rightRanged ? this.pickArmTarget(this.mech.rightArm, rightKind, pool, -1, anchored) : null;
            int claimed = rightTarget != null ? rightTarget.getId() : -1;
            LivingEntity leftTarget = leftRanged ? this.pickArmTarget(this.mech.leftArm, leftKind, pool, claimed, anchored) : null;

            this.tickSingleRangedArm(level, this.mech.rightArm, rightKind, rightTarget, anchored);
            this.tickSingleRangedArm(level, this.mech.leftArm, leftKind, leftTarget, anchored);
        }

        @Nullable
        private LivingEntity pickArmTarget(ArmRuntime arm, MechWeaponKind kind, List<LivingEntity> pool, int claimedId, boolean anchored) {
            if (pool.isEmpty()) return null;
            double maxRangeSqr = kind.effectiveRange() * kind.effectiveRange();
            float minYaw = arm.minYawDeg(anchored);
            float maxYaw = arm.maxYawDeg(anchored);
            LivingEntity best = null;
            double bestScore = -Double.MAX_VALUE;
            for (LivingEntity c : pool) {
                double d2 = this.mech.distanceToSqr(c);
                if (d2 > maxRangeSqr) continue;
                Vec3 delta = c.getBoundingBox().getCenter().subtract(this.mech.getArmGimbalPos(arm));
                float worldYaw = (float) (Mth.atan2(-delta.x, delta.z) * Mth.RAD_TO_DEG);
                float relYaw = Mth.wrapDegrees(worldYaw - this.mech.yBodyRot);
                if (relYaw < minYaw - 5.0F || relYaw > maxYaw + 5.0F) continue;

                double score = 50.0D - Math.sqrt(d2) * 1.1D;
                ShellStats stats = kind.primaryShellStats();
                float mult = stats != null ? stats.damageProfile().computeMultiplier(c) : 1.0F;
                if (mult <= 0.15F) {
                    score -= 160.0D;
                } else {
                    if (UnitTagHelper.isLight(c)) score += 36.0D;
                    if (UnitTagHelper.isAir(c) && kind != MechWeaponKind.ARM_SHOTGUN) score += 32.0D;
                }
                if (c.getId() == arm.targetEntityId) score += 12.0D;
                if (claimedId != -1 && c.getId() == claimedId) score -= 42.0D;
                if (score > bestScore) {
                    bestScore = score;
                    best = c;
                }
            }
            return best;
        }

        private void tickSingleRangedArm(ServerLevel level, ArmRuntime arm, MechWeaponKind kind, @Nullable LivingEntity target, boolean anchored) {
            if (arm.cooldownTicks > 0) arm.cooldownTicks--;
            if (arm.soundCooldown > 0) arm.soundCooldown--;
            if (arm.spinSoundCooldown > 0) arm.spinSoundCooldown--;
            if (!kind.isRangedArmWeapon()) return;
            if (target == null || !target.isAlive()) {
                arm.resetCombatState(this.mech.entityData);
                this.mech.relaxArmGimbal(arm);
                return;
            }
            arm.targetEntityId = target.getId();
            Vec3 gimbal = this.mech.getArmGimbalPos(arm);
            Vec3 delta = target.getBoundingBox().getCenter().subtract(gimbal);
            double hDist = Math.sqrt(delta.x * delta.x + delta.z * delta.z);
            float desiredRel = Mth.wrapDegrees((float) (Mth.atan2(-delta.x, delta.z) * Mth.RAD_TO_DEG) - this.mech.yBodyRot);
            float clampedRel = Mth.clamp(desiredRel, arm.minYawDeg(anchored), arm.maxYawDeg(anchored));
            float desiredPitch = Mth.clamp((float) (-Mth.atan2(delta.y, Math.max(1.0E-4D, hDist)) * Mth.RAD_TO_DEG), -42.0F, 38.0F);
            float nextRel = Mth.approachDegrees(this.mech.entityData.get(arm.relYawAcc), clampedRel, 15.0F);
            float nextPitch = Mth.approachDegrees(this.mech.entityData.get(arm.pitchAcc), desiredPitch, 15.0F);
            this.mech.entityData.set(arm.relYawAcc, nextRel);
            this.mech.entityData.set(arm.pitchAcc, nextPitch);

            boolean aligned = Math.abs(Mth.wrapDegrees(desiredRel - nextRel)) <= 8.5F && Math.abs(desiredPitch - nextPitch) <= 8.5F;
            switch (kind) {
                case ARM_GATLING -> {
                    if (arm.overheated) {
                        arm.spinUpTicks = 0; arm.gatlingAccum = 0;
                        arm.setActiveFiring(this.mech.entityData, false, false);
                        return;
                    }
                    this.mech.entityData.set(arm.activeAcc, true);
                    if (arm.spinUpTicks < GATLING_SPINUP_TICKS || !aligned) {
                        if (arm.spinUpTicks < GATLING_SPINUP_TICKS) arm.spinUpTicks++;
                        this.mech.entityData.set(arm.firingAcc, false);
                        if (arm.spinUpTicks >= GATLING_SPINUP_TICKS) arm.gatlingAccum = GATLING_ACCUM_DENOM;
                        return;
                    }
                    this.mech.entityData.set(arm.firingAcc, true);
                    arm.gatlingAccum += GATLING_ACCUM_NUM;
                    if (arm.gatlingAccum >= GATLING_ACCUM_DENOM) {
                        arm.gatlingAccum -= GATLING_ACCUM_DENOM;
                        this.mech.fireArmGatlingRound(level, arm, target);
                        if (arm.soundCooldown <= 0) {
                            arm.soundCooldown = 2;
                            Vec3 muzzle = this.mech.getArmMuzzlePosForTarget(arm, MechWeaponKind.ARM_GATLING, target, level);
                            level.playSound(null, muzzle.x, muzzle.y, muzzle.z, SoundEvents.FIREWORK_ROCKET_BLAST, SoundSource.HOSTILE, 1.15F, 1.28F);
                        }
                        if (arm.overheated) {
                            arm.spinUpTicks = 0; arm.gatlingAccum = 0;
                            arm.setActiveFiring(this.mech.entityData, false, false);
                        }
                    }
                }
                case ARM_SHOTGUN -> {
                    if (aligned && arm.cooldownTicks <= 0) {
                        arm.setActiveFiring(this.mech.entityData, true, true);
                        this.mech.fireArmShotgunBlast(level, arm, target);
                        arm.cooldownTicks = SHOTGUN_COOLDOWN_TICKS;
                    } else {
                        arm.setActiveFiring(this.mech.entityData, true, false);
                    }
                }
                case ARM_BURST_RIFLE -> {
                    if (arm.burstRemaining > 0) {
                        if (arm.burstShotDelay > 0) {
                            arm.burstShotDelay--;
                            arm.setActiveFiring(this.mech.entityData, true, true);
                            return;
                        }
                        arm.setActiveFiring(this.mech.entityData, true, true);
                        this.mech.fireArmBurstRound(level, arm, target);
                        arm.burstRemaining--;
                        arm.burstShotDelay = arm.burstRemaining > 0 ? BURST_SHOT_INTERVAL_TICKS : 0;
                        if (arm.burstRemaining == 0) arm.cooldownTicks = BURST_CYCLE_COOLDOWN_TICKS;
                    } else if (aligned && arm.cooldownTicks <= 0) {
                        arm.burstRemaining = BURST_SHOT_COUNT - 1;
                        arm.burstShotDelay = BURST_SHOT_INTERVAL_TICKS;
                        arm.setActiveFiring(this.mech.entityData, true, true);
                        this.mech.fireArmBurstRound(level, arm, target);
                    } else {
                        arm.setActiveFiring(this.mech.entityData, true, false);
                    }
                }
                default -> {}
            }
        }

        // ---------------------------------------------------------------------
        // Dual Mirrored Shoulders (+20% range & -20% CD anchored, staggered missiles)
        // ---------------------------------------------------------------------
        private void tickShoulderSlot(
                ServerLevel level, ShoulderRuntime sh, MechWeaponKind kind, @Nullable LivingEntity primary, boolean anchored
        ) {
            if (!kind.isOffensiveShoulderWeapon()) {
                this.mech.entityData.set(sh.chargingAcc, false);
                this.mech.relaxShoulderGimbal(sh);
                return;
            }
            if (kind == MechWeaponKind.SHOULDER_MISSILE_POD) {
                if (sh.isMissileLaunching(this.mech.entityData, kind)) {
                    this.tickShoulderMissileLifecycle(level, sh, anchored);
                } else if (sh.isMissileReady(this.mech.entityData, kind)
                        && sh.missileScanCooldown <= 0
                        && this.mech.globalMissileStaggerCooldown <= 0) {
                    sh.missileScanCooldown = 5;
                    if (this.hasMissileOverheadClearance(level, sh)) {
                        List<LivingEntity> pool = this.scanMissileTargetPool(level, sh, anchored);
                        if (!pool.isEmpty()) {
                            this.beginShoulderMissileSalvo(level, sh, pool);
                        }
                    }
                }
                return;
            }

            if (kind == MechWeaponKind.SHOULDER_HOWITZER) {
                this.tickShoulderHowitzer(level, sh, primary, anchored);
            } else if (kind == MechWeaponKind.SHOULDER_ANTI_MATERIEL) {
                this.tickShoulderAntiMateriel(level, sh, primary, anchored);
            }
        }

        private void tickShoulderHowitzer(ServerLevel level, ShoulderRuntime sh, @Nullable LivingEntity primary, boolean anchored) {
            double maxRange = HOWITZER_MAX_RANGE * (anchored ? 1.20D : 1.0D);
            LivingEntity target = this.pickHowitzerTarget(level, sh, primary, maxRange, anchored);
            if (target == null) {
                this.mech.relaxShoulderGimbal(sh);
                return;
            }
            Vec3 pivot = this.mech.getShoulderWeaponPivotPos(sh, MechWeaponKind.SHOULDER_HOWITZER);
            ShellStats stats = ShellStats.MECH_SHOULDER_HOWITZER_SHELL;
            BallisticsMath.AimSolution sol = BallisticsMath.solveParabolicAim(
                    pivot, target.getBoundingBox().getCenter(), Vec3.ZERO,
                    stats.speedOrRange(), stats.gravity(), stats.drag(), HOWITZER_MIN_PITCH_DEG, HOWITZER_MAX_PITCH_DEG
            );
            float clampedRel = Mth.clamp(Mth.wrapDegrees(sol.yawDeg() - this.mech.yBodyRot), sh.minYawDeg(anchored), sh.maxYawDeg(anchored));
            float nextYaw = Mth.approachDegrees(this.mech.entityData.get(sh.relYawAcc), clampedRel, 8.0F);
            float nextPitch = Mth.approachDegrees(this.mech.entityData.get(sh.pitchAcc), sol.pitchDeg(), 7.0F);
            this.mech.entityData.set(sh.relYawAcc, nextYaw);
            this.mech.entityData.set(sh.pitchAcc, nextPitch);

            boolean aligned = Math.abs(Mth.wrapDegrees(clampedRel - nextYaw)) <= 5.0F && Math.abs(sol.pitchDeg() - nextPitch) <= 5.0F;
            if (aligned && sh.howitzerCooldown <= 0) {
                Vec3 dir = this.mech.getShoulderAimDirection(sh);
                if (!hasColliderBlock(level, pivot.add(dir.scale(0.6D)), pivot.add(dir.scale(2.8D)))) {
                    this.mech.fireShoulderHowitzer(level, sh, target);
                    sh.howitzerCooldown = anchored ? Math.round(HOWITZER_COOLDOWN_TICKS * 0.80F) : HOWITZER_COOLDOWN_TICKS;
                }
            }
        }

        @Nullable
        private LivingEntity pickHowitzerTarget(
                ServerLevel level, ShoulderRuntime sh, @Nullable LivingEntity primary, double maxRange, boolean anchored
        ) {
            Faction myFaction = this.mech.getFaction();
            double minR2 = HOWITZER_MIN_RANGE * HOWITZER_MIN_RANGE;
            double maxR2 = maxRange * maxRange;
            AABB box = this.mech.getBoundingBox().inflate(maxRange + 4.5D, 28.0D, maxRange + 4.5D);
            List<LivingEntity> pool = level.getEntitiesOfClass(LivingEntity.class, box,
                    c -> AoETargetingHelper.isCountableHostileUnit(this.mech, myFaction, c, true));
            LivingEntity best = null;
            double bestScore = -Double.MAX_VALUE;
            float minYaw = sh.minYawDeg(anchored);
            float maxYaw = sh.maxYawDeg(anchored);
            for (LivingEntity c : pool) {
                double d2 = this.mech.distanceToSqr(c);
                if (d2 < minR2 || d2 > maxR2) continue;
                float rel = Mth.wrapDegrees(CombatFacingGuard.yawTo(this.mech, c.getBoundingBox().getCenter()) - this.mech.yBodyRot);
                if (rel < minYaw - 4.0F || rel > maxYaw + 4.0F) continue;
                int dense = AoETargetingHelper.countHostileUnitsInRadius(c, pool, AoETargetingHelper.NON_HEAVY_CLUSTER_RADIUS_SQR);
                if (!AoETargetingHelper.isQualifiedAoETarget(c, dense)) continue;
                double score = dense * 12.0D
                        + (UnitTagHelper.isStructure(c) ? 48.0D : 0.0D)
                        + (UnitTagHelper.hasTag(c, UnitTag.ARMORED) ? 26.0D : 0.0D)
                        + (c == primary ? 10.0D : 0.0D) - Math.sqrt(d2) * 0.2D;
                if (score > bestScore) {
                    bestScore = score;
                    best = c;
                }
            }
            return best;
        }

        private void tickShoulderAntiMateriel(ServerLevel level, ShoulderRuntime sh, @Nullable LivingEntity primary, boolean anchored) {
            double maxRange = AM_MAX_RANGE * (anchored ? 1.20D : 1.0D);
            LivingEntity target = this.pickAntiMaterielTarget(level, sh, primary, maxRange, anchored);
            if (target == null) {
                sh.amChargeTimer = 0;
                this.mech.entityData.set(sh.chargingAcc, false);
                this.mech.relaxShoulderGimbal(sh);
                return;
            }
            Vec3 pivot = this.mech.getShoulderWeaponPivotPos(sh, MechWeaponKind.SHOULDER_ANTI_MATERIEL);
            Vec3 delta = target.getBoundingBox().getCenter().subtract(pivot);
            double hDist = Math.sqrt(delta.x * delta.x + delta.z * delta.z);
            float desiredRel = Mth.clamp(Mth.wrapDegrees((float) (Mth.atan2(-delta.x, delta.z) * Mth.RAD_TO_DEG) - this.mech.yBodyRot),
                    sh.minYawDeg(anchored), sh.maxYawDeg(anchored));
            float desiredPitch = Mth.clamp((float) (-Mth.atan2(delta.y, Math.max(1.0E-4D, hDist)) * Mth.RAD_TO_DEG), AM_MIN_PITCH_DEG, AM_MAX_PITCH_DEG);
            float nextYaw = Mth.approachDegrees(this.mech.entityData.get(sh.relYawAcc), desiredRel, 11.0F);
            float nextPitch = Mth.approachDegrees(this.mech.entityData.get(sh.pitchAcc), desiredPitch, 10.0F);
            this.mech.entityData.set(sh.relYawAcc, nextYaw);
            this.mech.entityData.set(sh.pitchAcc, nextPitch);

            boolean aligned = Math.abs(Mth.wrapDegrees(desiredRel - nextYaw)) <= 4.0F && Math.abs(desiredPitch - nextPitch) <= 4.0F;
            if (!aligned || sh.amCooldown > 0) {
                sh.amChargeTimer = 0;
                this.mech.entityData.set(sh.chargingAcc, false);
                return;
            }
            this.mech.entityData.set(sh.chargingAcc, true);
            sh.amChargeTimer++;
            if (sh.amChargeTimer >= AM_CHARGE_TICKS) {
                sh.amChargeTimer = 0;
                this.mech.entityData.set(sh.chargingAcc, false);
                this.mech.fireShoulderAntiMateriel(level, sh, target);
                sh.amCooldown = anchored ? Math.round(AM_COOLDOWN_TICKS * 0.80F) : AM_COOLDOWN_TICKS;
            }
        }

        @Nullable
        private LivingEntity pickAntiMaterielTarget(
                ServerLevel level, ShoulderRuntime sh, @Nullable LivingEntity primary, double maxRange, boolean anchored
        ) {
            Faction myFaction = this.mech.getFaction();
            double minR2 = AM_MIN_RANGE * AM_MIN_RANGE;
            double maxR2 = maxRange * maxRange;
            float minYaw = sh.minYawDeg(anchored);
            float maxYaw = sh.maxYawDeg(anchored);
            AABB box = this.mech.getBoundingBox().inflate(maxRange, 28.0D, maxRange);
            LivingEntity best = null;
            double bestScore = -Double.MAX_VALUE;
            for (LivingEntity c : level.getEntitiesOfClass(LivingEntity.class, box, c ->
                    c != this.mech && c.isAlive() && !c.isSpectator()
                            && myFaction.isHostileTo(IFactionUnit.resolveFaction(c))
                            && this.mech.getSensing().hasLineOfSight(c))) {
                double d2 = this.mech.distanceToSqr(c);
                if (d2 < minR2 || d2 > maxR2) continue;
                float rel = Mth.wrapDegrees(CombatFacingGuard.yawTo(this.mech, c.getBoundingBox().getCenter()) - this.mech.yBodyRot);
                if (rel < minYaw - 4.0F || rel > maxYaw + 4.0F) continue;
                double score = (UnitTagHelper.hasTag(c, UnitTag.MASSIVE) ? 85.0D : 0.0D)
                        + (UnitTagHelper.hasTag(c, UnitTag.ARMORED) ? 65.0D : 0.0D)
                        + (UnitTagHelper.isStructure(c) ? 55.0D : 0.0D)
                        + (c.getId() == sh.targetId ? 15.0D : 0.0D)
                        + (c == primary ? 6.0D : 0.0D) - Math.sqrt(d2) * 0.3D;
                if (score > bestScore) {
                    bestScore = score;
                    best = c;
                }
            }
            if (best != null) sh.targetId = best.getId();
            return best;
        }

        private boolean hasMissileOverheadClearance(ServerLevel level, ShoulderRuntime sh) {
            Vec3 pivot = this.mech.getShoulderMissilePivotPos(sh);
            Vec3 dir = Vec3.directionFromRotation(-38.0F, this.mech.yBodyRot).normalize();
            return !hasColliderBlock(level, pivot, pivot.add(dir.scale(MISSILE_CLEARANCE_DIST)))
                    && !hasColliderBlock(level, pivot, pivot.add(0.0D, 3.2D, 0.0D));
        }

        private List<LivingEntity> scanMissileTargetPool(ServerLevel level, ShoulderRuntime sh, boolean anchored) {
            double maxRange = MISSILE_MAX_RANGE * (anchored ? 1.20D : 1.0D);
            Faction myFaction = this.mech.getFaction();
            float minYaw = sh.minYawDeg(anchored);
            float maxYaw = sh.maxYawDeg(anchored);
            Vec3 apex = this.mech.getShoulderMissilePivotPos(sh).add(Vec3.directionFromRotation(-38.0F, this.mech.yBodyRot).scale(MISSILE_APEX_DIST));
            AABB box = this.mech.getBoundingBox().inflate(maxRange + 2.5D, 32.0D, maxRange + 2.5D);
            List<LivingEntity> all = level.getEntitiesOfClass(LivingEntity.class, box,
                    c -> AoETargetingHelper.isCountableHostileUnit(this.mech, myFaction, c, false));
            List<LivingEntity> qualified = new ArrayList<>();
            for (LivingEntity c : all) {
                double d2 = this.mech.distanceToSqr(c);
                double minR = UnitTagHelper.isHeavyTarget(c) ? MISSILE_MIN_HEAVY_RANGE : MISSILE_MIN_LIGHT_RANGE;
                if (d2 < minR * minR || d2 > maxRange * maxRange) continue;
                float rel = Mth.wrapDegrees(CombatFacingGuard.yawTo(this.mech, c.getBoundingBox().getCenter()) - this.mech.yBodyRot);
                if (rel < minYaw - 15.0F || rel > maxYaw + 15.0F) continue;
                if (!this.mech.getSensing().hasLineOfSight(c) && hasColliderBlock(level, apex, c.getBoundingBox().getCenter())) continue;
                int dense = AoETargetingHelper.countHostileUnitsInRadius(c, all, AoETargetingHelper.NON_HEAVY_CLUSTER_RADIUS_SQR);
                if (AoETargetingHelper.isQualifiedAoETarget(c, dense)) qualified.add(c);
            }
            qualified.sort(Comparator.comparingDouble((LivingEntity e) ->
                    (UnitTagHelper.hasTag(e, UnitTag.MASSIVE) ? 120.0D : (UnitTagHelper.isHeavyTarget(e) ? 90.0D : 20.0D))
                            - Math.sqrt(this.mech.distanceToSqr(e)) * 0.25D).reversed());
            return qualified;
        }

        private void beginShoulderMissileSalvo(ServerLevel level, ShoulderRuntime sh, List<LivingEntity> pool) {
            sh.firedCountByTargetId.clear();
            sh.committedSalvoTargetIds.clear();
            for (int i = 0; i < MISSILE_SALVO_SIZE; i++) {
                LivingEntity t = pool.get(i % pool.size());
                sh.plannedSalvoTargetIds[i] = t.getId();
                sh.committedSalvoTargetIds.add(t.getId());
            }
            sh.salvoFiredCount = 0;
            sh.nextTubeIndex = 0;
            sh.salvoRemaining = MISSILE_SALVO_SIZE;
            sh.missilePhaseTimer = MISSILE_OPEN_TICKS;
            this.mech.globalMissileStaggerCooldown = MISSILE_STAGGER_TICKS;
            this.mech.entityData.set(sh.missilePhaseAcc, MISSILE_PHASE_OPENING);
            level.playSound(null, this.mech.getX(), this.mech.getY() + 3.0D, this.mech.getZ(),
                    SoundEvents.IRON_DOOR_OPEN, SoundSource.HOSTILE, 1.0F, 0.75F);
        }

        private void tickShoulderMissileLifecycle(ServerLevel level, ShoulderRuntime sh, boolean anchored) {
            byte phase = this.mech.entityData.get(sh.missilePhaseAcc);
            switch (phase) {
                case MISSILE_PHASE_OPENING -> {
                    if (--sh.missilePhaseTimer <= 0) {
                        this.mech.entityData.set(sh.missilePhaseAcc, MISSILE_PHASE_ELEVATING);
                        sh.missilePhaseTimer = MISSILE_ELEVATE_TICKS;
                        level.playSound(null, this.mech.getX(), this.mech.getY() + 3.0D, this.mech.getZ(),
                                SoundEvents.PISTON_EXTEND, SoundSource.HOSTILE, 0.9F, 1.15F);
                    }
                }
                case MISSILE_PHASE_ELEVATING -> {
                    if (--sh.missilePhaseTimer <= 0) {
                        this.mech.entityData.set(sh.missilePhaseAcc, MISSILE_PHASE_FIRING);
                        sh.salvoDelay = 2;
                    }
                }
                case MISSILE_PHASE_FIRING -> {
                    if (sh.salvoDelay > 0) {
                        sh.salvoDelay--;
                        return;
                    }
                    if (sh.salvoRemaining <= 0) {
                        sh.beginStowing(level, this.mech, this.mech.entityData, true);
                        return;
                    }
                    LivingEntity tgt = this.resolveSalvoTarget(level, sh, anchored);
                    if (tgt == null) {
                        sh.salvoRemaining = 0;
                        sh.beginStowing(level, this.mech, this.mech.entityData, sh.salvoFiredCount > 0);
                        return;
                    }
                    if (sh.salvoFiredCount == 0) {
                        this.mech.triggerAnim("missile_controller", "missile_salvo");
                    }
                    this.mech.launchSalvoMissile(level, sh, tgt, sh.nextTubeIndex);
                    sh.salvoFiredCount++;
                    sh.firedCountByTargetId.merge(tgt.getId(), 1, Integer::sum);
                    sh.nextTubeIndex = (sh.nextTubeIndex + 1) % MISSILE_SALVO_SIZE;
                    sh.salvoRemaining--;
                    sh.salvoDelay = MISSILE_INTERVAL_TICKS;
                    if (sh.salvoRemaining <= 0) {
                        sh.beginStowing(level, this.mech, this.mech.entityData, true);
                    }
                }
                default -> sh.beginStowing(level, this.mech, this.mech.entityData, sh.salvoFiredCount > 0);
            }
        }

        @Nullable
        private LivingEntity resolveSalvoTarget(ServerLevel level, ShoulderRuntime sh, boolean anchored) {
            Entity planned = level.getEntity(sh.plannedSalvoTargetIds[sh.nextTubeIndex]);
            if (planned instanceof LivingEntity living && living.isAlive() && !living.isSpectator()) {
                return living;
            }
            List<LivingEntity> pool = this.scanMissileTargetPool(level, sh, anchored);
            return pool.isEmpty() ? null : pool.get(0);
        }

        // ---------------------------------------------------------------------
        // Back Deployable Heavy Weapon Dispatcher (Strictly Anchored Only)
        // ---------------------------------------------------------------------
        private void tickBackDeployWeapon(ServerLevel level, @Nullable LivingEntity primary, boolean anchored) {
            MechWeaponKind backKind = this.mech.getBackWeapon();
            if (!anchored || !backKind.isBackDeployWeapon()) {
                this.railgunChargeTimer = 0;
                this.satRocketSalvoRemaining = 0;
                this.mech.entityData.set(DATA_BACK_CHARGE_TICKS, 0);
                this.mech.entityData.set(DATA_BACK_LASER_LEN, 0.0F);
                return;
            }
            switch (backKind) {
                case BACK_RAILGUN -> this.tickBackRailgun(level, primary);
                case BACK_SIEGE_CANNON -> this.tickBackSiegeCannon(level, primary);
                case BACK_SATURATION_ROCKET -> this.tickBackSaturationRocket(level, primary);
                case BACK_BEACON_ARTILLERY -> this.tickBackBeaconArtillery(level, primary);
                default -> {}
            }
        }

        private void tickBackRailgun(ServerLevel level, @Nullable LivingEntity primary) {
            if (this.railgunChargeTimer > 0) {
                LivingEntity locked = level.getEntity(this.railgunTargetId) instanceof LivingEntity le && le.isAlive() ? le : null;
                boolean inLockPhase = this.railgunChargeTimer >= RAILGUN_LOCK_START_TICK;
                if (!inLockPhase) {
                    if (locked == null || !this.mech.getSensing().hasLineOfSight(locked)) {
                        this.railgunChargeTimer = 0;
                        this.mech.entityData.set(DATA_BACK_CHARGE_TICKS, 0);
                        return;
                    }
                    if (!this.aimBackWeaponToward(locked.getBoundingBox().getCenter(), -42.0F, 32.0F, 7.0F, 6.0F)) {
                        this.railgunChargeTimer = 0;
                        this.mech.entityData.set(DATA_BACK_CHARGE_TICKS, 0);
                        return;
                    }
                }
                Vec3 pivot = this.mech.getBackWeaponPivotPos(1.0F);
                Vec3 dir = this.mech.getBackAimDirection();
                RaycastHelper.RayHitResult laserHit = RaycastHelper.raycastStep(
                        level, pivot.add(dir.scale(0.8D)), pivot.add(dir.scale(RAILGUN_MAX_RANGE)),
                        c -> RaycastHelper.canHit(this.mech, c), null, 0.12D
                );
                this.mech.entityData.set(DATA_BACK_LASER_LEN, (float) pivot.distanceTo(laserHit.hitPos()));

                if (this.railgunChargeTimer % 4 == 0) {
                    Vec3 muzzle = pivot.add(dir.scale(getBackBarrelLen(MechWeaponKind.BACK_RAILGUN)));
                    level.sendParticles(ParticleTypes.ELECTRIC_SPARK, muzzle.x, muzzle.y, muzzle.z,
                            inLockPhase ? 4 : 2, 0.08D, 0.08D, 0.08D, 0.05D);
                }
                if (this.railgunChargeTimer == RAILGUN_LOCK_START_TICK) {
                    level.playSound(null, pivot.x, pivot.y, pivot.z, SoundEvents.BEACON_ACTIVATE, SoundSource.HOSTILE, 1.3F, 1.75F);
                }

                this.railgunChargeTimer++;
                this.mech.entityData.set(DATA_BACK_CHARGE_TICKS, this.railgunChargeTimer);
                if (this.railgunChargeTimer >= RAILGUN_CHARGE_TICKS) {
                    this.railgunChargeTimer = 0;
                    this.mech.entityData.set(DATA_BACK_CHARGE_TICKS, 0);
                    this.mech.entityData.set(DATA_BACK_LASER_LEN, 0.0F);
                    this.mech.fireBackRailgun(level, locked);
                    this.railgunCooldown = RAILGUN_COOLDOWN_TICKS;
                }
                return;
            }

            LivingEntity target = this.pickRailgunOrSiegeTarget(level, RAILGUN_MIN_RANGE, RAILGUN_MAX_RANGE, true, primary);
            if (target == null) {
                this.mech.relaxBackGimbal();
                return;
            }
            boolean aligned = this.aimBackWeaponToward(target.getBoundingBox().getCenter(), -42.0F, 32.0F, 8.0F, 7.0F);
            if (aligned && this.railgunCooldown <= 0) {
                this.railgunTargetId = target.getId();
                this.railgunChargeTimer = 1;
                this.mech.entityData.set(DATA_BACK_CHARGE_TICKS, 1);
                Vec3 pivot = this.mech.getBackWeaponPivotPos(1.0F);
                level.playSound(null, pivot.x, pivot.y, pivot.z, SoundEvents.WARDEN_SONIC_CHARGE, SoundSource.HOSTILE, 1.2F, 1.45F);
            }
        }

        private void tickBackSiegeCannon(ServerLevel level, @Nullable LivingEntity primary) {
            LivingEntity target = this.pickSiegeOrRocketAoETarget(level, SIEGE_CANNON_MIN_RANGE, SIEGE_CANNON_MAX_RANGE, 4, primary);
            if (target == null) {
                this.mech.relaxBackGimbal();
                return;
            }
            Vec3 pivot = this.mech.getBackWeaponPivotPos(1.0F);
            ShellStats stats = ShellStats.BASTION_SIEGE_SHELL;
            BallisticsMath.AimSolution sol = BallisticsMath.solveParabolicAim(
                    pivot, target.getBoundingBox().getCenter(), Vec3.ZERO,
                    stats.speedOrRange(), stats.gravity(), stats.drag(), -58.0F, 15.0F
            );
            float clampedRel = Mth.clamp(Mth.wrapDegrees(sol.yawDeg() - this.mech.yBodyRot), -BACK_MAX_REL_YAW_DEG, BACK_MAX_REL_YAW_DEG);
            float nextYaw = Mth.approachDegrees(this.mech.entityData.get(DATA_BACK_REL_YAW), clampedRel, 7.0F);
            float nextPitch = Mth.approachDegrees(this.mech.entityData.get(DATA_BACK_PITCH), sol.pitchDeg(), 6.0F);
            this.mech.entityData.set(DATA_BACK_REL_YAW, nextYaw);
            this.mech.entityData.set(DATA_BACK_PITCH, nextPitch);

            boolean aligned = Math.abs(Mth.wrapDegrees(clampedRel - nextYaw)) <= 4.5F && Math.abs(sol.pitchDeg() - nextPitch) <= 4.5F;
            if (aligned && this.siegeCooldown <= 0) {
                Vec3 dir = this.mech.getBackAimDirection();
                if (!hasColliderBlock(level, pivot.add(dir.scale(0.8D)), pivot.add(dir.scale(3.2D)))) {
                    this.mech.fireBackSiegeCannon(level, target);
                    this.siegeCooldown = SIEGE_CANNON_COOLDOWN_TICKS;
                }
            }
        }

        private void tickBackSaturationRocket(ServerLevel level, @Nullable LivingEntity primary) {
            if (this.satRocketSalvoRemaining > 0) {
                if (this.satRocketIntervalTimer > 0) {
                    this.satRocketIntervalTimer--;
                    return;
                }
                LivingEntity tracked = level.getEntity(this.satRocketTargetId) instanceof LivingEntity le && le.isAlive() ? le : null;
                if (tracked != null) {
                    this.satRocketZoneCenter = tracked.getBoundingBox().getCenter();
                }
                this.aimBackWeaponToward(this.satRocketZoneCenter, -45.0F, 10.0F, 9.0F, 7.0F);
                this.mech.fireBackSaturationRocket(level, this.satRocketTubeIndex, this.satRocketZoneCenter, tracked);
                this.satRocketTubeIndex = (this.satRocketTubeIndex + 1) % SAT_ROCKET_SALVO_SIZE;
                this.satRocketSalvoRemaining--;
                this.satRocketIntervalTimer = SAT_ROCKET_INTERVAL_TICKS;
                if (this.satRocketSalvoRemaining <= 0) {
                    this.satRocketCooldown = SAT_ROCKET_COOLDOWN_TICKS;
                }
                return;
            }

            LivingEntity target = this.pickSiegeOrRocketAoETarget(level, SAT_ROCKET_MIN_RANGE, SAT_ROCKET_MAX_RANGE, 3, primary);
            if (target == null) {
                this.mech.relaxBackGimbal();
                return;
            }
            boolean aligned = this.aimBackWeaponToward(target.getBoundingBox().getCenter(), -42.0F, 12.0F, 8.0F, 7.0F);
            if (aligned && this.satRocketCooldown <= 0) {
                this.satRocketTargetId = target.getId();
                this.satRocketZoneCenter = target.getBoundingBox().getCenter();
                this.satRocketTubeIndex = 0;
                this.satRocketSalvoRemaining = SAT_ROCKET_SALVO_SIZE;
                this.satRocketIntervalTimer = 0;
            }
        }

        private void tickBackBeaconArtillery(ServerLevel level, @Nullable LivingEntity primary) {
            if (this.mech.activeBeaconId >= 0) {
                this.aimBackWeaponToward(this.mech.activeBeaconPos, -62.0F, -52.0F, 7.0F, 6.0F);
                return;
            }
            LivingEntity target = this.pickSiegeOrRocketAoETarget(level, BEACON_MIN_RANGE, BEACON_MAX_RANGE, 3, primary);
            if (target == null) {
                this.mech.relaxBackGimbal();
                return;
            }
            Vec3 center = target.getBoundingBox().getCenter();
            double hDist = Math.max(1.0D, Math.hypot(center.x - this.mech.getX(), center.z - this.mech.getZ()));
            float desiredRel = Mth.clamp(Mth.wrapDegrees(CombatFacingGuard.yawTo(this.mech, center) - this.mech.yBodyRot),
                    -BACK_MAX_REL_YAW_DEG, BACK_MAX_REL_YAW_DEG);
            float nextYaw = Mth.approachDegrees(this.mech.entityData.get(DATA_BACK_REL_YAW), desiredRel, 7.5F);
            float nextPitch = Mth.approachDegrees(this.mech.entityData.get(DATA_BACK_PITCH), -58.0F, 6.0F);
            this.mech.entityData.set(DATA_BACK_REL_YAW, nextYaw);
            this.mech.entityData.set(DATA_BACK_PITCH, nextPitch);

            if (Math.abs(Mth.wrapDegrees(desiredRel - nextYaw)) <= 6.0F && this.beaconCooldown <= 0 && hDist >= BEACON_MIN_RANGE - 1.0D) {
                this.mech.startArtilleryBeacon(level, target);
                this.beaconCooldown = BEACON_COOLDOWN_TICKS;
            }
        }

        private boolean aimBackWeaponToward(Vec3 targetPos, float minPitchDeg, float maxPitchDeg, float yawStep, float pitchStep) {
            Vec3 pivot = this.mech.getBackWeaponPivotPos(1.0F);
            Vec3 delta = targetPos.subtract(pivot);
            double hDist = Math.sqrt(delta.x * delta.x + delta.z * delta.z);
            float worldYaw = (float) (Mth.atan2(-delta.x, delta.z) * Mth.RAD_TO_DEG);
            float rawRel = Mth.wrapDegrees(worldYaw - this.mech.yBodyRot);
            if (Math.abs(rawRel) > BACK_MAX_REL_YAW_DEG) {
                return false;
            }
            float desiredPitch = Mth.clamp((float) (-Mth.atan2(delta.y, Math.max(1.0E-4D, hDist)) * Mth.RAD_TO_DEG), minPitchDeg, maxPitchDeg);
            float nextYaw = Mth.approachDegrees(this.mech.entityData.get(DATA_BACK_REL_YAW), rawRel, yawStep);
            float nextPitch = Mth.approachDegrees(this.mech.entityData.get(DATA_BACK_PITCH), desiredPitch, pitchStep);
            this.mech.entityData.set(DATA_BACK_REL_YAW, nextYaw);
            this.mech.entityData.set(DATA_BACK_PITCH, nextPitch);
            return Math.abs(Mth.wrapDegrees(rawRel - nextYaw)) <= 4.5F && Math.abs(desiredPitch - nextPitch) <= 4.5F;
        }

        @Nullable
        private LivingEntity pickRailgunOrSiegeTarget(
                ServerLevel level, double minR, double maxR, boolean requireLos, @Nullable LivingEntity primary
        ) {
            Faction myFaction = this.mech.getFaction();
            AABB box = this.mech.getBoundingBox().inflate(maxR, 32.0D, maxR);
            LivingEntity best = null;
            double bestScore = -Double.MAX_VALUE;
            for (LivingEntity c : level.getEntitiesOfClass(LivingEntity.class, box, c ->
                    c != this.mech && c.isAlive() && !c.isSpectator()
                            && myFaction.isHostileTo(IFactionUnit.resolveFaction(c))
                            && (!requireLos || this.mech.getSensing().hasLineOfSight(c)))) {
                double d2 = this.mech.distanceToSqr(c);
                if (d2 < minR * minR || d2 > maxR * maxR) continue;
                float rel = Math.abs(Mth.wrapDegrees(CombatFacingGuard.yawTo(this.mech, c.getBoundingBox().getCenter()) - this.mech.yBodyRot));
                if (rel > BACK_MAX_REL_YAW_DEG) continue;
                double score = (UnitTagHelper.hasTag(c, UnitTag.MASSIVE) ? 105.0D : 0.0D)
                        + (UnitTagHelper.isStructure(c) ? 95.0D : 0.0D)
                        + (UnitTagHelper.hasTag(c, UnitTag.ARMORED) ? 80.0D : 0.0D)
                        + c.getMaxHealth() * 0.25D
                        + (c == primary ? 12.0D : 0.0D)
                        - Math.sqrt(d2) * 0.22D;
                if (score > bestScore) {
                    bestScore = score;
                    best = c;
                }
            }
            return best;
        }

        @Nullable
        private LivingEntity pickSiegeOrRocketAoETarget(
                ServerLevel level, double minR, double maxR, int minClusterForLight, @Nullable LivingEntity primary
        ) {
            Faction myFaction = this.mech.getFaction();
            AABB box = this.mech.getBoundingBox().inflate(maxR + 4.5D, 32.0D, maxR + 4.5D);
            List<LivingEntity> pool = level.getEntitiesOfClass(LivingEntity.class, box,
                    c -> AoETargetingHelper.isCountableHostileUnit(this.mech, myFaction, c, true));
            LivingEntity best = null;
            double bestScore = -Double.MAX_VALUE;
            for (LivingEntity c : pool) {
                double d2 = this.mech.distanceToSqr(c);
                if (d2 < minR * minR || d2 > maxR * maxR) continue;
                float rel = Math.abs(Mth.wrapDegrees(CombatFacingGuard.yawTo(this.mech, c.getBoundingBox().getCenter()) - this.mech.yBodyRot));
                if (rel > BACK_MAX_REL_YAW_DEG) continue;
                int dense = AoETargetingHelper.countHostileUnitsInRadius(c, pool, 4.0D * 4.0D);
                if (!UnitTagHelper.isHeavyTarget(c) && dense < minClusterForLight && c != primary) continue;
                double score = dense * 18.0D
                        + (UnitTagHelper.isStructure(c) ? 65.0D : 0.0D)
                        + (UnitTagHelper.hasTag(c, UnitTag.MASSIVE) ? 55.0D : 0.0D)
                        + (UnitTagHelper.hasTag(c, UnitTag.ARMORED) ? 40.0D : 0.0D)
                        + (c == primary ? 10.0D : 0.0D)
                        - Math.sqrt(d2) * 0.18D;
                if (score > bestScore) {
                    bestScore = score;
                    best = c;
                }
            }
            return best;
        }
    }
}
