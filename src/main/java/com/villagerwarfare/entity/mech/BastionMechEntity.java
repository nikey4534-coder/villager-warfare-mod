package com.villagerwarfare.entity.mech;

import com.villagerwarfare.VillagerWarfareMod;
import com.villagerwarfare.ai.FactionNearestTargetGoal;
import com.villagerwarfare.combat.AoETargetingHelper;
import com.villagerwarfare.combat.BallisticsMath;
import com.villagerwarfare.combat.ChainfistBehavior;
import com.villagerwarfare.combat.CombatFacingGuard;
import com.villagerwarfare.combat.CustomExplosion;
import com.villagerwarfare.combat.IRailgunBeamEmitter;
import com.villagerwarfare.combat.MachineDestructionHelper;
import com.villagerwarfare.combat.RaycastHelper;
import com.villagerwarfare.combat.UnitTag;
import com.villagerwarfare.combat.UnitTagHelper;
import com.villagerwarfare.entity.common.Faction;
import com.villagerwarfare.entity.common.IFactionUnit;
import com.villagerwarfare.entity.common.SquadOrderMode;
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
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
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
 * Uses Anchor/Deploy mode to brace its heavy armored legs, expand firing arcs,
 * buff shoulder range/cooldown, and deploy its exclusive dorsal heavy weapon.
 * Balanced by slow mobility/turn rate, deploy transition windows, and a 1.5x rear ±60° exhaust weakpoint.
 */
public class BastionMechEntity extends AbstractModularMechEntity implements IRailgunBeamEmitter {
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

    public static final byte MISSILE_PHASE_COOLDOWN = MechShoulderRuntime.MISSILE_PHASE_COOLDOWN;
    public static final byte MISSILE_PHASE_OPENING = MechShoulderRuntime.MISSILE_PHASE_OPENING;
    public static final byte MISSILE_PHASE_ELEVATING = MechShoulderRuntime.MISSILE_PHASE_ELEVATING;
    public static final byte MISSILE_PHASE_FIRING = MechShoulderRuntime.MISSILE_PHASE_FIRING;
    public static final byte MISSILE_PHASE_STOWING = MechShoulderRuntime.MISSILE_PHASE_STOWING;

    public static final byte CHAIN_STATE_IDLE = ChainfistBehavior.STATE_IDLE;

    private static final float BACK_MAX_REL_YAW_DEG = 115.0F;
    private static final double REAR_WEAKPOINT_COS_HALF = 0.5D; // cos(60°) -> ±60° rear blind spot

    private static final ResourceLocation ANCHOR_ARMOR_MOD_ID = VillagerWarfareMod.id("bastion_anchor_armor");
    private static final ResourceLocation ANCHOR_TOUGHNESS_MOD_ID = VillagerWarfareMod.id("bastion_anchor_toughness");
    private static final ResourceLocation ANCHOR_KB_MOD_ID = VillagerWarfareMod.id("bastion_anchor_knockback");

    // -------------------------------------------------------------------------
    // Synched EntityData (order MUST NOT change for network/protocol stability)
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
    private static final int MISSILE_OPEN_TICKS = MechShoulderRuntime.MISSILE_OPEN_TICKS;
    private static final int MISSILE_ELEVATE_TICKS = MechShoulderRuntime.MISSILE_ELEVATE_TICKS;
    private static final int MISSILE_SALVO_SIZE = MechShoulderRuntime.MISSILE_SALVO_SIZE;
    private static final int MISSILE_INTERVAL_TICKS = 4;
    private static final int MISSILE_COOLDOWN_TICKS = MechShoulderRuntime.MISSILE_COOLDOWN_TICKS;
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

    private static final MechMeleeStats MELEE_STATS = new MechMeleeStats(
            14.0F, 32, 4.6D, 1.6D, 0.90D, 0.76F,
            34.0F, 4.5D, 4.4D,
            48.0F, 4.2D
    );

    private final AnimatableInstanceCache animCache = GeckoLibUtil.createInstanceCache(this);

    private final MechArmRuntime rightArm = new MechArmRuntime(
            1, -25.0F, 48.0F, -32.0F, 105.0F,
            DATA_RIGHT_ARM_WEAPON, DATA_RIGHT_ACTIVE, DATA_RIGHT_FIRING, DATA_RIGHT_REL_YAW, DATA_RIGHT_PITCH,
            DATA_RIGHT_HEAT, DATA_RIGHT_OVERHEATED, DATA_RIGHT_FIRE_SEQ, DATA_RIGHT_CHAIN_STATE, DATA_RIGHT_CHAIN_RAMP,
            DATA_RIGHT_SAW_TARGET_ID, () -> this.entityData, () -> this.getRightArmWeapon() == MechWeaponKind.ARM_CHAINFIST
    );
    private final MechArmRuntime leftArm = new MechArmRuntime(
            -1, -48.0F, 25.0F, -105.0F, 32.0F,
            DATA_LEFT_ARM_WEAPON, DATA_LEFT_ACTIVE, DATA_LEFT_FIRING, DATA_LEFT_REL_YAW, DATA_LEFT_PITCH,
            DATA_LEFT_HEAT, DATA_LEFT_OVERHEATED, DATA_LEFT_FIRE_SEQ, DATA_LEFT_CHAIN_STATE, DATA_LEFT_CHAIN_RAMP,
            DATA_LEFT_SAW_TARGET_ID, () -> this.entityData, () -> this.getLeftArmWeapon() == MechWeaponKind.ARM_CHAINFIST
    );

    private final MechShoulderRuntime leftShoulder = new MechShoulderRuntime(
            -1, -55.0F, 35.0F, -115.0F, 45.0F,
            DATA_LS_MISSILE_PHASE, DATA_LS_REL_YAW, DATA_LS_PITCH, DATA_LS_FIRE_SEQ, DATA_LS_CHARGING
    );
    private final MechShoulderRuntime rightShoulder = new MechShoulderRuntime(
            1, -35.0F, 55.0F, -45.0F, 115.0F,
            DATA_RS_MISSILE_PHASE, DATA_RS_REL_YAW, DATA_RS_PITCH, DATA_RS_FIRE_SEQ, DATA_RS_CHARGING
    );

    private int deployTimerTicks = 0;
    private int recentRearWeakpointHitsTicks = 0;
    private int globalMissileStaggerCooldown = 0;

    // Active Beacon-Guided Artillery strike state
    private int activeBeaconId = -1;
    private Vec3 activeBeaconPos = Vec3.ZERO;
    private int activeBeaconRemainingTicks = 0;
    private boolean activeBeaconLaunched = false;
    private boolean activeBeaconDirectFallback = false;

    // Client interpolation state (deploy + dorsal weapon)
    private float prevDeployProgress = 0.0F;
    private float clientDeployProgress = 0.0F;
    private float prevBackRelYaw = 0.0F;
    private float clientBackRelYaw = 0.0F;
    private float prevBackPitch = 0.0F;
    private float clientBackPitch = 0.0F;
    private float prevBackRecoil = 0.0F;
    private float backRecoil = 0.0F;
    private int lastBackFireSeq = 0;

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

    @Override
    protected MechMeleeStats getMeleeStats() {
        return MELEE_STATS;
    }

    @Override
    protected float getChassisMoveTurnSpeedDeg() {
        return this.getDeployState() == DEPLOY_STOWED ? 10.0F : 0.0F;
    }

    @Override
    protected boolean canChassisMoveForward() {
        return super.canChassisMoveForward() && this.getDeployState() == DEPLOY_STOWED;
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
        this.goalSelector.addGoal(1, new MechSquadOrderGoal(this, MechSquadOrderGoal.PriorityBand.MOVE_TO));
        this.goalSelector.addGoal(2, new BastionCombatGoal(this));
        this.goalSelector.addGoal(3, new MechSquadOrderGoal(this, MechSquadOrderGoal.PriorityBand.FOLLOW));
        this.goalSelector.addGoal(5, new WaterAvoidingRandomStrollGoal(this, 0.72D) {
            @Override
            public boolean canUse() {
                return !BastionMechEntity.this.isUnderModification()
                        && BastionMechEntity.this.getTarget() == null
                        && BastionMechEntity.this.getDeployState() == DEPLOY_STOWED
                        && BastionMechEntity.this.getSquadOrderMode() == SquadOrderMode.NONE
                        && super.canUse();
            }

            @Override
            public boolean canContinueToUse() {
                return !BastionMechEntity.this.isUnderModification()
                        && BastionMechEntity.this.getTarget() == null
                        && BastionMechEntity.this.getDeployState() == DEPLOY_STOWED
                        && BastionMechEntity.this.getSquadOrderMode() == SquadOrderMode.NONE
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
    @Override
    public MechWeaponKind getRightArmWeapon() {
        return MechWeaponKind.byId(this.entityData.get(DATA_RIGHT_ARM_WEAPON));
    }

    @Override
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

    @Override
    public MechArmRuntime getRightArmRuntime() {
        return this.rightArm;
    }

    @Override
    public MechArmRuntime getLeftArmRuntime() {
        return this.leftArm;
    }

    public MechShoulderRuntime getLeftShoulderRuntime() {
        return this.leftShoulder;
    }

    public MechShoulderRuntime getRightShoulderRuntime() {
        return this.rightShoulder;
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

    public boolean isAnyShoulderMissileLaunching() {
        return this.leftShoulder.isMissileLaunching(this.entityData, this.getLeftShoulderWeapon())
                || this.rightShoulder.isMissileLaunching(this.entityData, this.getRightShoulderWeapon());
    }

    @Override
    public boolean shouldResetIdleTorsoPose() {
        return !this.isGatlingActive() && !this.isAnyShoulderMissileLaunching();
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

    @Override
    protected void onSquadOrderIssued(SquadOrderMode mode, @Nullable BlockPos targetPos) {
        if (!(this.level() instanceof ServerLevel serverLevel)) {
            return;
        }
        if (mode == SquadOrderMode.MOVE_TO) {
            if (this.getDeployState() == DEPLOY_ANCHORED || this.getDeployState() == DEPLOY_DEPLOYING) {
                this.beginUndeploying(serverLevel);
            }
        } else if (mode == SquadOrderMode.FOLLOW && this.getCommanderUuid() != null) {
            Player commander = serverLevel.getPlayerByUUID(this.getCommanderUuid());
            if (commander != null && this.distanceToSqr(commander) > 10.0D * 10.0D) {
                if (this.getDeployState() == DEPLOY_ANCHORED || this.getDeployState() == DEPLOY_DEPLOYING) {
                    this.beginUndeploying(serverLevel);
                }
            }
        }
    }

    @Override
    protected void onPrepareForSquadMove() {
        if (this.level() instanceof ServerLevel serverLevel
                && (this.getDeployState() == DEPLOY_ANCHORED || this.getDeployState() == DEPLOY_DEPLOYING)) {
            this.beginUndeploying(serverLevel);
        }
    }

    private void tickDeployStateMachine(ServerLevel serverLevel) {
        byte state = this.getDeployState();
        if (this.hasActiveMoveOrder() && (state == DEPLOY_DEPLOYING || state == DEPLOY_ANCHORED)) {
            this.beginUndeploying(serverLevel);
            state = this.getDeployState();
        }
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
        Vec3 fwd = this.getHorizontalForward();
        Vec3 right = this.getHorizontalRight(fwd);
        for (int sx : new int[]{-1, 1}) {
            for (int sz : new int[]{-1, 1}) {
                Vec3 foot = this.position().add(right.scale(sx * 0.70D)).add(fwd.scale(sz * 0.45D)).add(0.0D, 0.15D, 0.0D);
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
                            Vec3 vent = this.position().add(back.scale(1.22D)).add(0.0D, 2.75D, 0.0D);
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
                int fullCd = this.isAnchored() ? Math.round(MISSILE_COOLDOWN_TICKS * 0.80F) : MISSILE_COOLDOWN_TICKS;
                this.leftShoulder.beginStowing(serverLevel, this, this.entityData,
                        this.entityData.get(DATA_LS_MISSILE_PHASE) == MISSILE_PHASE_FIRING ? fullCd : 0, 4.0D);
            }
            if (this.rightShoulder.isMissileLaunching(this.entityData, this.getRightShoulderWeapon())) {
                int fullCd = this.isAnchored() ? Math.round(MISSILE_COOLDOWN_TICKS * 0.80F) : MISSILE_COOLDOWN_TICKS;
                this.rightShoulder.beginStowing(serverLevel, this, this.entityData,
                        this.entityData.get(DATA_RS_MISSILE_PHASE) == MISSILE_PHASE_FIRING ? fullCd : 0, 4.0D);
            }
            this.cancelPendingBeaconIfUnlaunched(serverLevel);
        }
    }

    @Override
    protected void onRelaxGimbalsForMaintenance() {
        this.relaxArmGimbal(this.rightArm);
        this.relaxArmGimbal(this.leftArm);
        this.leftShoulder.relaxGimbal(this.entityData);
        this.rightShoulder.relaxGimbal(this.entityData);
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

        if (this.getDeployState() != DEPLOY_STOWED) {
            this.getNavigation().stop();
            Vec3 vel = this.getDeltaMovement();
            this.setDeltaMovement(0.0D, vel.y, 0.0D);
        }

        LivingEntity currentTarget = this.getTarget();
        boolean hasLivingTarget = currentTarget != null && currentTarget.isAlive() && !currentTarget.isSpectator();
        this.applyPostTickCombatBodyYawLock(
                hasLivingTarget
                        || this.isAnyShoulderMissileLaunching()
                        || this.isAnyChainfistFinishingSwing()
                        || this.isAnchored()
        );

        this.tickModificationLock(serverLevel);
        this.tickDeployStateMachine(serverLevel);
        this.tickPendingBeaconCountdown(serverLevel);
        this.entityData.set(DATA_COMBAT_TARGET_LOCKED, ChainfistBehavior.shouldRevThrottle(serverLevel, this));

        this.tickArmThermal(serverLevel, this.rightArm, this.getRightArmWeapon());
        this.tickArmThermal(serverLevel, this.leftArm, this.getLeftArmWeapon());

        this.leftShoulder.tickMissileCoolingAndStow(serverLevel, this, this.entityData, this.getLeftShoulderWeapon(), 4.0D);
        this.rightShoulder.tickMissileCoolingAndStow(serverLevel, this, this.entityData, this.getRightShoulderWeapon(), 4.0D);
        this.tickServerShieldField(serverLevel, hasLivingTarget);

        if (!this.isUnderModification() && !hasLivingTarget) {
            this.relaxIdleArmsIfNotFinishingChainfist();
            this.leftShoulder.relaxGimbal(this.entityData);
            this.rightShoulder.relaxGimbal(this.entityData);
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

        this.tickClientStrideAndMeleeTimers(0.15D, 1.15D, 0.14F, 0.38F, this.getDeployProgress() > 0.15F);
        this.tickClientShieldVisuals();
    }

    // -------------------------------------------------------------------------
    // Geometry Pivots & Aim Vectors (1:1 aligned with bastion_mech.geo.json)
    // -------------------------------------------------------------------------
    @Override
    public Vec3 getArmGimbalPos(MechArmRuntime arm) {
        Vec3 fwd = this.getHorizontalForward();
        Vec3 right = this.getHorizontalRight(fwd);
        double drop = this.getDeployProgress() * DEPLOY_PELVIS_DROP_BLOCKS;
        // bastion_mech.geo.json: right (-23.5, 43.5, -7.5) / left (+23.5, 43.5, -7.5)
        return new Vec3(this.getX(), this.getY(), this.getZ())
                .add(right.scale(arm.sideSign * 1.46875D))
                .add(0.0D, 2.71875D - drop, 0.0D)
                .add(fwd.scale(0.46875D));
    }

    public Vec3 getShoulderMissilePivotPos(MechShoulderRuntime sh) {
        Vec3 fwd = this.getHorizontalForward();
        Vec3 right = this.getHorizontalRight(fwd);
        double drop = this.getDeployProgress() * DEPLOY_PELVIS_DROP_BLOCKS;
        // bastion_mech.geo.json: (±18.0, 67.5, +0.5)
        return new Vec3(this.getX(), this.getY(), this.getZ())
                .add(right.scale(sh.sideSign * 1.125D))
                .add(0.0D, 4.21875D - drop, 0.0D)
                .add(fwd.scale(-0.03125D));
    }

    public Vec3 getShoulderWeaponPivotPos(MechShoulderRuntime sh, MechWeaponKind weapon) {
        Vec3 fwd = this.getHorizontalForward();
        Vec3 right = this.getHorizontalRight(fwd);
        double drop = this.getDeployProgress() * DEPLOY_PELVIS_DROP_BLOCKS;
        // bastion_mech.geo.json: howitzer (±18.0, 68.0, -0.5), anti-materiel (±18.0, 68.2, -0.5)
        double yBase = weapon == MechWeaponKind.SHOULDER_ANTI_MATERIEL ? 4.2625D : 4.25D;
        return new Vec3(this.getX(), this.getY(), this.getZ())
                .add(right.scale(sh.sideSign * 1.125D))
                .add(0.0D, yBase - drop, 0.0D)
                .add(fwd.scale(0.03125D));
    }

    public Vec3 getShoulderAimDirection(MechShoulderRuntime sh) {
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
        // bastion_mech.geo.json: back_weapon_turret (0.0, 79.0, +11.0) — dorsal pedestal on the backpack
        return new Vec3(ix, iy, iz).add(0.0D, 4.9375D - drop, 0.0D).add(fwd.scale(-0.6875D));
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

    private void relaxBackGimbal() {
        this.entityData.set(DATA_BACK_REL_YAW, Mth.approachDegrees(this.entityData.get(DATA_BACK_REL_YAW), 0.0F, 6.0F));
        this.entityData.set(DATA_BACK_PITCH, Mth.approachDegrees(this.entityData.get(DATA_BACK_PITCH), 0.0F, 6.0F));
    }

    // -------------------------------------------------------------------------
    // Shoulder Weapon Firing Methods
    // -------------------------------------------------------------------------
    private void fireShoulderHowitzer(ServerLevel level, MechShoulderRuntime sh, @Nullable LivingEntity target) {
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

    private void fireShoulderAntiMateriel(ServerLevel level, MechShoulderRuntime sh, @Nullable LivingEntity target) {
        Vec3 pivot = this.getShoulderWeaponPivotPos(sh, MechWeaponKind.SHOULDER_ANTI_MATERIEL);
        Vec3 aimDir = this.getShoulderAimDirection(sh);
        Vec3 muzzle = this.clampMuzzleForTarget(pivot, aimDir, 1.59375D, target, level);
        RaycastHelper.fireHitscan(level, this, muzzle, aimDir, ShellStats.MECH_ANTI_MATERIEL_ROUND, 1, true);
        this.entityData.set(sh.fireSeqAcc, this.entityData.get(sh.fireSeqAcc) + 1);
        level.sendParticles(ModParticles.MUZZLE_FLASH.get(), muzzle.x, muzzle.y, muzzle.z, 3, 0.10D, 0.10D, 0.10D, 0.03D);
        level.playSound(null, muzzle.x, muzzle.y, muzzle.z, SoundEvents.GENERIC_EXPLODE.value(), SoundSource.HOSTILE, 1.65F, 1.65F);
    }

    private void launchSalvoMissile(ServerLevel level, MechShoulderRuntime sh, LivingEntity target, int tubeIdx) {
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
        level.playSound(null, this.getX(), this.getY() + 4.4D, this.getZ(),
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
    // IRailgunBeamEmitter & Dorsal Client Accessors
    // -------------------------------------------------------------------------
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

    @Override
    public boolean isEmittingRailgunAimBeam() {
        return !this.isInGuiPreview()
                && this.getBackWeapon() == MechWeaponKind.BACK_RAILGUN
                && this.getBackChargeTicksClient() > 0;
    }

    @Override
    public int getRailgunChargeTicksClient() {
        return this.getBackChargeTicksClient();
    }

    @Override
    public int getRailgunChargeMaxTicks() {
        return this.getBackRailgunChargeMaxTicks();
    }

    @Override
    public int getRailgunLockStartTick() {
        return this.getBackRailgunLockStartTick();
    }

    @Override
    public float getRailgunLaserLengthClient() {
        return this.getBackLaserLengthClient();
    }

    @Override
    public double getRailgunBarrelLength() {
        return getBackBarrelLen(MechWeaponKind.BACK_RAILGUN);
    }

    @Override
    public Vec3 getRailgunPivotPos(float partialTick) {
        return this.getBackWeaponPivotPos(partialTick);
    }

    @Override
    public Vec3 getInterpolatedRailgunAimDirection(float partialTick) {
        return this.getInterpolatedBackAimDirection(partialTick);
    }

    // -------------------------------------------------------------------------
    // Destruction, Sounds & NBT Serialization
    // -------------------------------------------------------------------------
    @Override
    protected void onTriggerMechanicalDestruction(ServerLevel serverLevel) {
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
    public void addAdditionalSaveData(CompoundTag compound) {
        super.addAdditionalSaveData(compound);
        this.saveCommonMechData(compound);
        compound.putByte("DeployState", this.getDeployState());
        compound.putFloat("DeployProgress", this.getDeployProgress());
        compound.putInt("DeployTimer", this.deployTimerTicks);
    }

    @Override
    public void readAdditionalSaveData(CompoundTag compound) {
        super.readAdditionalSaveData(compound);
        this.loadCommonMechData(compound);
        byte savedDeploy = compound.getByte("DeployState");
        if (savedDeploy == DEPLOY_ANCHORED || savedDeploy == DEPLOY_DEPLOYING || savedDeploy == DEPLOY_UNDEPLOYING) {
            this.entityData.set(DATA_DEPLOY_STATE, savedDeploy);
            this.entityData.set(DATA_DEPLOY_PROGRESS, Mth.clamp(compound.getFloat("DeployProgress"), 0.0F, 1.0F));
            this.deployTimerTicks = Mth.clamp(compound.getInt("DeployTimer"), 0, DEPLOY_TRANSITION_TICKS);
            if (savedDeploy == DEPLOY_ANCHORED) {
                this.applyAnchoredModifiers();
            }
        }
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

    // -------------------------------------------------------------------------
    // Bastion Combat AI Goal (Deploy/Undeploy, 5-Slot Dispatch, Staggered Salvos)
    // -------------------------------------------------------------------------
    private static final class BastionCombatGoal extends Goal {
        private final BastionMechEntity mech;
        private final MechMeleeStepState meleeState = new MechMeleeStepState();

        private int noTargetTicks = 0;
        private int outOfRangeTicks = 0;
        private int rearThreatTicks = 0;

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
            // Claim Flag.LOOK only so arm & shoulder weapons keep firing during MechSquadOrderGoal (Flag.MOVE)
            this.setFlags(EnumSet.of(Flag.LOOK));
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
            if (this.mech.isUnderModification()) {
                return false;
            }
            return this.canUse() || this.mech.isAnyGatlingSweepingHot();
        }

        @Override
        public void start() {
            this.noTargetTicks = 0;
            this.outOfRangeTicks = 0;
            this.rearThreatTicks = 0;
        }

        @Override
        public void stop() {
            if (!this.mech.hasActiveMoveOrder()) {
                this.mech.getNavigation().stop();
            }
            this.mech.clearCombatBodyLock();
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
            if (!hasPrimary && this.mech.isAnyGatlingSweepingHot()) {
                LivingEntity swept = this.mech.findImmediateSweepTarget(level, null);
                if (swept != null) {
                    this.mech.setTarget(swept);
                    primary = swept;
                    hasPrimary = true;
                }
            }

            boolean movingByOrder = this.mech.hasActiveMoveOrder();

            this.tickDeployPolicy(level, primary, hasPrimary, movingByOrder);
            byte deployState = this.mech.getDeployState();
            boolean anchored = deployState == DEPLOY_ANCHORED;
            boolean inTransition = deployState == DEPLOY_DEPLOYING || deployState == DEPLOY_UNDEPLOYING;

            if (movingByOrder) {
                if (this.mech.isActivelySteeringAlongPath()) {
                    this.mech.clearCombatBodyLock();
                }
                if (hasPrimary) {
                    this.mech.getLookControl().setLookAt(primary, 20.0F, 20.0F);
                }
            } else {
                if (hasPrimary) {
                    this.updateMovementStance(primary, deployState);
                } else {
                    this.mech.getNavigation().stop();
                }

                if (hasPrimary && this.mech.isActivelySteeringAlongPath()) {
                    this.mech.clearCombatBodyLock();
                    this.mech.getLookControl().setLookAt(primary, 20.0F, 20.0F);
                } else if (hasPrimary) {
                    double distSqr = this.mech.distanceToSqr(primary);
                    float turnSpeed = inTransition ? 3.0F
                            : (anchored ? (distSqr <= 64.0D ? 6.0F : 4.0F) : (distSqr <= 64.0D ? 12.0F : 8.0F));
                    CombatFacingGuard.turnBodyTowardTarget(this.mech, primary, turnSpeed, 20.0F);
                    this.mech.recordCombatBodyYaw(this.mech.yBodyRot);
                } else if (anchored || this.mech.isAnyChainfistFinishingSwing()) {
                    this.mech.recordCombatBodyYaw(this.mech.yBodyRot);
                } else {
                    this.mech.clearCombatBodyLock();
                }
            }

            this.mech.tickDualMeleeArms(level, hasPrimary ? primary : null, this.meleeState);

            if (hasPrimary) {
                this.mech.tickDualRangedArms(level, primary, anchored, anchored ? 110.0D : 55.0D);
            } else {
                this.mech.relaxRangedArmsWithoutPrimary();
            }

            this.tickShoulderSlot(level, this.mech.leftShoulder, this.mech.getLeftShoulderWeapon(), primary, anchored);
            this.tickShoulderSlot(level, this.mech.rightShoulder, this.mech.getRightShoulderWeapon(), primary, anchored);
            this.tickBackDeployWeapon(level, primary, anchored);
        }

        private void decrementCooldowns() {
            if (this.mech.rightArm.meleeCooldownTicks > 0) this.mech.rightArm.meleeCooldownTicks--;
            if (this.mech.leftArm.meleeCooldownTicks > 0) this.mech.leftArm.meleeCooldownTicks--;
            this.meleeState.tickCooldown();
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

        private void tickDeployPolicy(ServerLevel level, @Nullable LivingEntity primary, boolean hasPrimary, boolean movingByOrder) {
            byte state = this.mech.getDeployState();
            if (movingByOrder) {
                // Highest-priority MOVE_TO forbids auto-deploying and forces immediate unpack if anchored
                if (state == DEPLOY_ANCHORED || state == DEPLOY_DEPLOYING) {
                    this.mech.beginUndeploying(level);
                }
                return;
            }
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
        // Dual Mirrored Shoulders (+20% range & -20% CD anchored, staggered missiles)
        // ---------------------------------------------------------------------
        private void tickShoulderSlot(
                ServerLevel level, MechShoulderRuntime sh, MechWeaponKind kind, @Nullable LivingEntity primary, boolean anchored
        ) {
            if (!kind.isOffensiveShoulderWeapon()) {
                this.mech.entityData.set(sh.chargingAcc, false);
                sh.relaxGimbal(this.mech.entityData);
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

        private void tickShoulderHowitzer(ServerLevel level, MechShoulderRuntime sh, @Nullable LivingEntity primary, boolean anchored) {
            double maxRange = HOWITZER_MAX_RANGE * (anchored ? 1.20D : 1.0D);
            LivingEntity target = this.pickHowitzerTarget(level, sh, primary, maxRange, anchored);
            if (target == null) {
                sh.relaxGimbal(this.mech.entityData);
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
                ServerLevel level, MechShoulderRuntime sh, @Nullable LivingEntity primary, double maxRange, boolean anchored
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

        private void tickShoulderAntiMateriel(ServerLevel level, MechShoulderRuntime sh, @Nullable LivingEntity primary, boolean anchored) {
            double maxRange = AM_MAX_RANGE * (anchored ? 1.20D : 1.0D);
            LivingEntity target = this.pickAntiMaterielTarget(level, sh, primary, maxRange, anchored);
            if (target == null) {
                sh.amChargeTimer = 0;
                this.mech.entityData.set(sh.chargingAcc, false);
                sh.relaxGimbal(this.mech.entityData);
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
                ServerLevel level, MechShoulderRuntime sh, @Nullable LivingEntity primary, double maxRange, boolean anchored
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

        private boolean hasMissileOverheadClearance(ServerLevel level, MechShoulderRuntime sh) {
            Vec3 pivot = this.mech.getShoulderMissilePivotPos(sh);
            Vec3 dir = Vec3.directionFromRotation(-38.0F, this.mech.yBodyRot).normalize();
            return !hasColliderBlock(level, pivot, pivot.add(dir.scale(MISSILE_CLEARANCE_DIST)))
                    && !hasColliderBlock(level, pivot, pivot.add(0.0D, 3.2D, 0.0D));
        }

        private List<LivingEntity> scanMissileTargetPool(ServerLevel level, MechShoulderRuntime sh, boolean anchored) {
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

        private void beginShoulderMissileSalvo(ServerLevel level, MechShoulderRuntime sh, List<LivingEntity> pool) {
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
            level.playSound(null, this.mech.getX(), this.mech.getY() + 4.0D, this.mech.getZ(),
                    SoundEvents.IRON_DOOR_OPEN, SoundSource.HOSTILE, 1.0F, 0.75F);
        }

        private void tickShoulderMissileLifecycle(ServerLevel level, MechShoulderRuntime sh, boolean anchored) {
            int fullCd = anchored ? Math.round(MISSILE_COOLDOWN_TICKS * 0.80F) : MISSILE_COOLDOWN_TICKS;
            byte phase = this.mech.entityData.get(sh.missilePhaseAcc);
            switch (phase) {
                case MISSILE_PHASE_OPENING -> {
                    if (--sh.missilePhaseTimer <= 0) {
                        this.mech.entityData.set(sh.missilePhaseAcc, MISSILE_PHASE_ELEVATING);
                        sh.missilePhaseTimer = MISSILE_ELEVATE_TICKS;
                        level.playSound(null, this.mech.getX(), this.mech.getY() + 4.0D, this.mech.getZ(),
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
                        sh.beginStowing(level, this.mech, this.mech.entityData, fullCd, 4.0D);
                        return;
                    }
                    LivingEntity tgt = this.resolveSalvoTarget(level, sh, anchored);
                    if (tgt == null) {
                        sh.salvoRemaining = 0;
                        sh.beginStowing(level, this.mech, this.mech.entityData, sh.salvoFiredCount > 0 ? fullCd : 0, 4.0D);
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
                        sh.beginStowing(level, this.mech, this.mech.entityData, fullCd, 4.0D);
                    }
                }
                default -> sh.beginStowing(level, this.mech, this.mech.entityData, sh.salvoFiredCount > 0 ? fullCd : 0, 4.0D);
            }
        }

        @Nullable
        private LivingEntity resolveSalvoTarget(ServerLevel level, MechShoulderRuntime sh, boolean anchored) {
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
            // +15° depression ceiling: the dorsal barrel now runs over the head crown, so a deeper
            // muzzle-down angle would visibly cut through the chassis' own head armor.
            boolean aligned = this.aimBackWeaponToward(target.getBoundingBox().getCenter(), -42.0F, 15.0F, 8.0F, 7.0F);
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
