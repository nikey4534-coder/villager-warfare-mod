package com.villagerwarfare.entity.mech;

import com.villagerwarfare.ai.FactionNearestTargetGoal;
import com.villagerwarfare.combat.AoETargetingHelper;
import com.villagerwarfare.combat.BallisticsMath;
import com.villagerwarfare.combat.ChainfistBehavior;
import com.villagerwarfare.combat.CombatFacingGuard;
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
import com.villagerwarfare.network.S2CMachineDestructionPayload;
import com.villagerwarfare.registry.ModParticles;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.goal.FloatGoal;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.entity.ai.goal.LookAtPlayerGoal;
import net.minecraft.world.entity.ai.goal.RandomLookAroundGoal;
import net.minecraft.world.entity.ai.goal.WaterAvoidingRandomStrollGoal;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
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
 * Delegates shared dual-arm ranged/thermal/melee/stride/death systems to {@link AbstractModularMechEntity}.
 */
public class HeavyMechEntity extends AbstractModularMechEntity {
    public static final int SLOT_RIGHT_ARM = 0;
    public static final int SLOT_LEFT_ARM = 1;
    public static final int SLOT_LEFT_SHOULDER = 2;
    public static final int WEAPON_SLOT_COUNT = 3;

    public static final byte MISSILE_PHASE_COOLDOWN = MechShoulderRuntime.MISSILE_PHASE_COOLDOWN;
    public static final byte MISSILE_PHASE_OPENING = MechShoulderRuntime.MISSILE_PHASE_OPENING;
    public static final byte MISSILE_PHASE_ELEVATING = MechShoulderRuntime.MISSILE_PHASE_ELEVATING;
    public static final byte MISSILE_PHASE_FIRING = MechShoulderRuntime.MISSILE_PHASE_FIRING;
    public static final byte MISSILE_PHASE_STOWING = MechShoulderRuntime.MISSILE_PHASE_STOWING;

    public static final byte CHAIN_STATE_IDLE = ChainfistBehavior.STATE_IDLE;
    public static final byte CHAIN_STATE_WINDUP = ChainfistBehavior.STATE_WINDUP;
    public static final byte CHAIN_STATE_CLEAVING = ChainfistBehavior.STATE_CLEAVING;
    public static final byte CHAIN_STATE_SAWING = ChainfistBehavior.STATE_SAWING;
    public static final byte CHAIN_STATE_FOLLOWTHROUGH = ChainfistBehavior.STATE_FOLLOWTHROUGH;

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

    private static final RawAnimation IDLE_ANIM = RawAnimation.begin().thenLoop("animation.heavy_mech.idle");
    private static final RawAnimation FIRE_GATLING_ANIM = RawAnimation.begin().thenLoop("animation.heavy_mech.fire_gatling");
    private static final RawAnimation MISSILE_SALVO_ANIM = RawAnimation.begin().thenPlay("animation.heavy_mech.missile_salvo");
    private static final RawAnimation MELEE_SLAM_LEFT_ANIM = RawAnimation.begin().thenPlay("animation.heavy_mech.melee_slam_left");
    private static final RawAnimation MELEE_SLAM_RIGHT_ANIM = RawAnimation.begin().thenPlay("animation.heavy_mech.melee_slam_right");

    private static final int MISSILE_OPEN_TICKS = MechShoulderRuntime.MISSILE_OPEN_TICKS;
    private static final int MISSILE_ELEVATE_TICKS = MechShoulderRuntime.MISSILE_ELEVATE_TICKS;
    private static final int MISSILE_SALVO_SIZE = MechShoulderRuntime.MISSILE_SALVO_SIZE;
    private static final int MISSILE_INTERVAL_TICKS = 4;
    private static final int MISSILE_COOLDOWN_TICKS = MechShoulderRuntime.MISSILE_COOLDOWN_TICKS;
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

    private static final int MELEE_TARGET_REFRESH_TICKS = 10;
    private static final double HYBRID_MELEE_COMMIT_RANGE = 14.0D;

    private static final MechMeleeStats MELEE_STATS = new MechMeleeStats(
            12.0F, 30, 4.4D, 1.2D, 0.85D, 0.80F,
            32.0F, 4.2D, 4.0D,
            46.0F, 3.8D
    );

    private final AnimatableInstanceCache animCache = GeckoLibUtil.createInstanceCache(this);

    private final MechArmRuntime rightArm = new MechArmRuntime(
            1, -25.0F, 48.0F,
            DATA_RIGHT_ARM_WEAPON, DATA_RIGHT_ACTIVE, DATA_RIGHT_FIRING, DATA_RIGHT_REL_YAW, DATA_RIGHT_PITCH,
            DATA_RIGHT_HEAT, DATA_RIGHT_OVERHEATED, DATA_RIGHT_FIRE_SEQ, DATA_RIGHT_CHAIN_STATE, DATA_RIGHT_CHAIN_RAMP,
            DATA_RIGHT_SAW_TARGET_ID, () -> this.entityData, () -> this.getRightArmWeapon() == MechWeaponKind.ARM_CHAINFIST
    );

    private final MechArmRuntime leftArm = new MechArmRuntime(
            -1, -48.0F, 25.0F,
            DATA_LEFT_ARM_WEAPON, DATA_LEFT_ACTIVE, DATA_LEFT_FIRING, DATA_LEFT_REL_YAW, DATA_LEFT_PITCH,
            DATA_LEFT_HEAT, DATA_LEFT_OVERHEATED, DATA_LEFT_FIRE_SEQ, DATA_LEFT_CHAIN_STATE, DATA_LEFT_CHAIN_RAMP,
            DATA_LEFT_SAW_TARGET_ID, () -> this.entityData, () -> this.getLeftArmWeapon() == MechWeaponKind.ARM_CHAINFIST
    );

    private final MechShoulderRuntime leftShoulder = new MechShoulderRuntime(
            -1, -HOWITZER_MAX_REL_YAW_DEG, HOWITZER_MAX_REL_YAW_DEG,
            DATA_MISSILE_PHASE, DATA_SHOULDER_REL_YAW, DATA_SHOULDER_PITCH, DATA_SHOULDER_FIRE_SEQ, DATA_SHOULDER_CHARGING
    );

    public HeavyMechEntity(EntityType<? extends HeavyMechEntity> entityType, Level level) {
        super(entityType, level);
        this.xpReward = 24;
    }

    @Override
    public MechChassisSpec getChassisSpec() {
        return MechChassisSpec.HEAVY_MECH;
    }

    @Override
    public MechWeaponKind getSlotWeapon(int slotIndex) {
        return switch (slotIndex) {
            case SLOT_RIGHT_ARM -> this.getRightArmWeapon();
            case SLOT_LEFT_ARM -> this.getLeftArmWeapon();
            case SLOT_LEFT_SHOULDER -> this.getShoulderWeapon();
            default -> MechWeaponKind.NONE;
        };
    }

    @Override
    protected MechMeleeStats getMeleeStats() {
        return MELEE_STATS;
    }

    @Override
    protected float getChassisMoveTurnSpeedDeg() {
        return 16.0F;
    }

    public static AttributeSupplier.Builder createAttributes() {
        return AbstractModularMechEntity.createMobAttributes()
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
    }

    @Override
    protected void registerGoals() {
        this.goalSelector.addGoal(0, new FloatGoal(this));
        this.goalSelector.addGoal(1, new MechSquadOrderGoal(this, MechSquadOrderGoal.PriorityBand.MOVE_TO));
        this.goalSelector.addGoal(2, new HeavyMechCombatGoal(this));
        this.goalSelector.addGoal(3, new MechSquadOrderGoal(this, MechSquadOrderGoal.PriorityBand.FOLLOW));
        this.goalSelector.addGoal(5, new WaterAvoidingRandomStrollGoal(this, 0.78D) {
            @Override
            public boolean canUse() {
                return !HeavyMechEntity.this.isUnderModification()
                        && HeavyMechEntity.this.getTarget() == null
                        && HeavyMechEntity.this.getSquadOrderMode() == SquadOrderMode.NONE
                        && super.canUse();
            }

            @Override
            public boolean canContinueToUse() {
                return !HeavyMechEntity.this.isUnderModification()
                        && HeavyMechEntity.this.getTarget() == null
                        && HeavyMechEntity.this.getSquadOrderMode() == SquadOrderMode.NONE
                        && super.canContinueToUse();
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

    @Override
    public MechWeaponKind getRightArmWeapon() {
        return MechWeaponKind.byId(this.entityData.get(DATA_RIGHT_ARM_WEAPON));
    }

    @Override
    public MechWeaponKind getLeftArmWeapon() {
        return MechWeaponKind.byId(this.entityData.get(DATA_LEFT_ARM_WEAPON));
    }

    public MechWeaponKind getShoulderWeapon() {
        return MechWeaponKind.byId(this.entityData.get(DATA_SHOULDER_WEAPON));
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

    public boolean hasAnyRangedWeapon() {
        return this.getRightArmWeapon().isRangedArmWeapon()
                || this.getLeftArmWeapon().isRangedArmWeapon()
                || this.getShoulderWeapon().isOffensiveShoulderWeapon();
    }

    public boolean isChainfistSawingHeavyTarget() {
        return this.isAnyChainfistSawingHeavyTarget();
    }

    @Override
    public boolean shouldResetIdleTorsoPose() {
        return !this.isGatlingActive() && !this.isMissileLaunchingPhase();
    }

    private boolean shouldRefreshMeleeTarget() {
        return !this.isUnderModification()
                && !this.isMissileLaunchingPhase()
                && this.canUseMeleeSlam()
                && !this.isChainfistSawingHeavyTarget();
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

    @Override
    protected void onEnterMaintenanceStandby() {
        this.rightArm.resetCombatState(this.entityData);
        this.leftArm.resetCombatState(this.entityData);
        this.entityData.set(DATA_SHOULDER_CHARGING, false);
        if (this.level() instanceof ServerLevel serverLevel && this.isMissileLaunchingPhase()) {
            this.beginMissileStowing(serverLevel, this.getMissilePhase() == MISSILE_PHASE_FIRING);
        }
    }

    @Override
    protected void onRelaxGimbalsForMaintenance() {
        this.relaxArmGimbal(this.rightArm);
        this.relaxArmGimbal(this.leftArm);
        this.leftShoulder.relaxGimbal(this.entityData);
    }

    @Override
    protected void onWeaponInventoryUpdated() {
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
            this.leftShoulder.onWeaponSwapped(this.entityData);
        }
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
        this.applyPostTickCombatBodyYawLock(
                hasLivingTarget || this.isMissileLaunchingPhase() || this.isChainfistFinishingSwing()
        );

        this.tickModificationLock(serverLevel);
        this.entityData.set(DATA_COMBAT_TARGET_LOCKED, ChainfistBehavior.shouldRevThrottle(serverLevel, this));

        this.tickArmThermal(serverLevel, this.rightArm, this.getRightArmWeapon());
        this.tickArmThermal(serverLevel, this.leftArm, this.getLeftArmWeapon());

        this.leftShoulder.tickMissileCoolingAndStow(
                serverLevel, this, this.entityData, this.getShoulderWeapon(), 2.6D
        );
        this.tickServerShieldField(serverLevel, hasLivingTarget);

        if (!this.isUnderModification() && !hasLivingTarget) {
            this.relaxIdleArmsIfNotFinishingChainfist();
            this.leftShoulder.relaxGimbal(this.entityData);
            this.entityData.set(DATA_SHOULDER_CHARGING, false);
        }
    }

    private void tickClientVisuals() {
        this.tickClientBodyYawSync();

        boolean targetLocked = this.isCombatTargetLockedClient() && !this.isUnderModification() && !this.isInGuiPreview();
        this.rightArm.tickClient(this.entityData, this.getRightArmWeapon(), targetLocked);
        this.leftArm.tickClient(this.entityData, this.getLeftArmWeapon(), targetLocked);
        this.leftShoulder.tickClient(this.entityData, this.getShoulderWeapon());

        this.tickClientStrideAndMeleeTimers(0.18D, 1.25D, 0.16F, 0.42F, false);
        this.tickClientShieldVisuals();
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
        return this.leftShoulder.getInterpolatedLidOpen(partialTick);
    }

    public float getInterpolatedPodElevationRad(float partialTick) {
        return this.leftShoulder.getInterpolatedPodElev(partialTick);
    }

    public float getInterpolatedShoulderRelYaw(float partialTick) {
        return this.leftShoulder.getInterpolatedRelYaw(partialTick);
    }

    public float getInterpolatedShoulderPitch(float partialTick) {
        return this.leftShoulder.getInterpolatedPitch(partialTick);
    }

    public float getInterpolatedShoulderRecoil(float partialTick) {
        return this.leftShoulder.getInterpolatedRecoil(partialTick);
    }

    @Override
    public Vec3 getArmGimbalPos(MechArmRuntime arm) {
        Vec3 fwd = this.getHorizontalForward();
        Vec3 right = this.getHorizontalRight(fwd);
        // Matches right (-14, 24.5, -6) and left (+14, 24.5, -6) arm gimbal pivots
        return new Vec3(this.getX(), this.getY(), this.getZ())
                .add(right.scale(arm.sideSign * 0.875D))
                .add(0.0D, 1.53125D, 0.0D)
                .add(fwd.scale(0.375D));
    }

    public boolean isMissileLaunchingPhase() {
        return this.leftShoulder.isMissileLaunching(this.entityData, this.getShoulderWeapon());
    }

    public boolean isMissileReady() {
        return this.leftShoulder.isMissileReady(this.entityData, this.getShoulderWeapon());
    }

    public void beginMissileStowing(ServerLevel serverLevel) {
        this.beginMissileStowing(serverLevel, true);
    }

    public void beginMissileStowing(ServerLevel serverLevel, boolean applyFullCooldown) {
        this.leftShoulder.beginStowing(
                serverLevel,
                this,
                this.entityData,
                applyFullCooldown ? MISSILE_COOLDOWN_TICKS : 0,
                2.6D
        );
    }

    public static boolean isHeavyTarget(LivingEntity entity) {
        return UnitTagHelper.isHeavyTarget(entity);
    }

    public static boolean isHeavyChainfistBiteTarget(LivingEntity entity) {
        return ChainfistBehavior.isHeavyBiteTarget(entity);
    }

    public Vec3 getMissilePodPivotPos() {
        Vec3 fwd = this.getHorizontalForward();
        Vec3 right = this.getHorizontalRight(fwd);
        return new Vec3(this.getX(), this.getY(), this.getZ())
                .add(right.scale(-0.71875D))
                .add(0.0D, 2.65625D, 0.0D)
                .add(fwd.scale(-0.09375D));
    }

    public Vec3 getShoulderWeaponPivotPos(MechWeaponKind shoulder) {
        Vec3 fwd = this.getHorizontalForward();
        Vec3 right = this.getHorizontalRight(fwd);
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
        Vec3 fwd = this.getHorizontalForward();
        Vec3 right = this.getHorizontalRight(fwd);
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
        Vec3 podFwd = this.getHorizontalForward();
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
                    candidate, allHostiles, AoETargetingHelper.NON_HEAVY_CLUSTER_RADIUS_SQR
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

    private void launchSalvoMissile(ServerLevel serverLevel, LivingEntity target, int tubeIdx) {
        float bodyYaw = this.yBodyRot;
        Vec3 fwd = this.getHorizontalForward();
        Vec3 right = this.getHorizontalRight(fwd);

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

        serverLevel.sendParticles(ModParticles.MUZZLE_FLASH.get(), launchPos.x, launchPos.y, launchPos.z,
                2, 0.06D, 0.06D, 0.06D, 0.02D);
        Vec3 backblast = podPivot.add(podDir.scale(-0.55D));
        serverLevel.sendParticles(ModParticles.VOXEL_SMOKE.get(), backblast.x, backblast.y, backblast.z,
                6, 0.16D, 0.14D, 0.16D, 0.06D);

        serverLevel.playSound(null, launchPos.x, launchPos.y, launchPos.z,
                SoundEvents.FIREWORK_ROCKET_LAUNCH, SoundSource.HOSTILE,
                1.35F, 0.78F + this.random.nextFloat() * 0.16F);
        serverLevel.playSound(null, launchPos.x, launchPos.y, launchPos.z,
                SoundEvents.BLAZE_SHOOT, SoundSource.HOSTILE,
                0.95F, 0.65F + this.random.nextFloat() * 0.12F);
    }

    private void fireShoulderHowitzer(ServerLevel serverLevel, @Nullable LivingEntity target) {
        Vec3 pivot = this.getShoulderWeaponPivotPos(MechWeaponKind.SHOULDER_HOWITZER);
        Vec3 aimDir = this.getShoulderAimDirection();
        Vec3 muzzle = this.clampMuzzleForTarget(pivot, aimDir, 1.125D, target, serverLevel);

        BaseShellEntity shell = new BaseShellEntity(
                serverLevel,
                this,
                muzzle,
                aimDir,
                ShellStats.MECH_SHOULDER_HOWITZER_SHELL
        );
        serverLevel.addFreshEntity(shell);
        this.entityData.set(DATA_SHOULDER_FIRE_SEQ, this.entityData.get(DATA_SHOULDER_FIRE_SEQ) + 1);

        serverLevel.sendParticles(ModParticles.MUZZLE_FLASH.get(), muzzle.x, muzzle.y, muzzle.z,
                3, 0.14D, 0.14D, 0.14D, 0.04D);
        serverLevel.sendParticles(ModParticles.VOXEL_SMOKE.get(), muzzle.x, muzzle.y, muzzle.z,
                10, 0.24D, 0.20D, 0.24D, 0.06D);
        serverLevel.playSound(null, muzzle.x, muzzle.y, muzzle.z,
                SoundEvents.GENERIC_EXPLODE.value(), SoundSource.HOSTILE,
                1.9F, 0.78F + this.random.nextFloat() * 0.12F);
        serverLevel.playSound(null, muzzle.x, muzzle.y, muzzle.z,
                SoundEvents.FIREWORK_ROCKET_LARGE_BLAST, SoundSource.HOSTILE,
                1.35F, 0.62F + this.random.nextFloat() * 0.10F);
    }

    private void fireShoulderAntiMateriel(ServerLevel serverLevel, @Nullable LivingEntity target) {
        Vec3 pivot = this.getShoulderWeaponPivotPos(MechWeaponKind.SHOULDER_ANTI_MATERIEL);
        Vec3 aimDir = this.getShoulderAimDirection();
        Vec3 muzzle = this.clampMuzzleForTarget(pivot, aimDir, 1.5625D, target, serverLevel);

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

        serverLevel.sendParticles(ModParticles.MUZZLE_FLASH.get(), muzzle.x, muzzle.y, muzzle.z,
                3, 0.10D, 0.10D, 0.10D, 0.03D);
        serverLevel.sendParticles(ModParticles.VOXEL_SMOKE.get(), muzzle.x, muzzle.y, muzzle.z,
                6, 0.14D, 0.12D, 0.14D, 0.04D);
        serverLevel.playSound(null, muzzle.x, muzzle.y, muzzle.z,
                SoundEvents.GENERIC_EXPLODE.value(), SoundSource.HOSTILE,
                1.65F, 1.65F + this.random.nextFloat() * 0.12F);
        serverLevel.playSound(null, muzzle.x, muzzle.y, muzzle.z,
                SoundEvents.FIREWORK_ROCKET_LARGE_BLAST, SoundSource.HOSTILE,
                1.4F, 1.35F + this.random.nextFloat() * 0.10F);
    }

    @Override
    protected void onTriggerMechanicalDestruction(ServerLevel serverLevel) {
        this.clearModificationLock();
        this.dropSalvagedWeapons(serverLevel);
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
    public void addAdditionalSaveData(CompoundTag compound) {
        super.addAdditionalSaveData(compound);
        this.saveCommonMechData(compound);
    }

    @Override
    public void readAdditionalSaveData(CompoundTag compound) {
        super.readAdditionalSaveData(compound);
        this.loadCommonMechData(compound);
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

    private static final class HeavyMechCombatGoal extends Goal {
        private final HeavyMechEntity mech;
        private final MechMeleeStepState meleeState = new MechMeleeStepState();

        HeavyMechCombatGoal(HeavyMechEntity mech) {
            this.mech = mech;
            // Claim Flag.LOOK only so fire control runs concurrently with MechSquadOrderGoal (Flag.MOVE)
            this.setFlags(EnumSet.of(Flag.LOOK));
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
            if (!this.mech.hasActiveMoveOrder()
                    && this.mech.isMissileReady()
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
                    || this.mech.isChainfistFinishingSwing()
                    || this.mech.isAnyGatlingSweepingHot();
        }

        @Override
        public void start() {
            this.mech.rightArm.resetCombatState(this.mech.entityData);
            this.mech.leftArm.resetCombatState(this.mech.entityData);
            this.mech.leftShoulder.amChargeTimer = 0;
            this.mech.entityData.set(DATA_SHOULDER_CHARGING, false);
        }

        @Override
        public void stop() {
            if (!this.mech.hasActiveMoveOrder()) {
                this.mech.getNavigation().stop();
            }
            this.mech.clearCombatBodyLock();
            this.mech.rightArm.resetCombatState(this.mech.entityData);
            this.mech.leftArm.resetCombatState(this.mech.entityData);
            this.mech.leftShoulder.amChargeTimer = 0;
            this.mech.entityData.set(DATA_SHOULDER_CHARGING, false);
            if (this.mech.level() instanceof ServerLevel serverLevel && this.mech.isMissileLaunchingPhase()) {
                this.mech.beginMissileStowing(serverLevel, this.mech.leftShoulder.salvoFiredCount > 0);
            }
            this.mech.leftShoulder.salvoRemaining = 0;
            this.mech.leftShoulder.salvoFiredCount = 0;
            this.mech.leftShoulder.committedSalvoTargetIds.clear();
        }

        @Override
        public void tick() {
            if (!(this.mech.level() instanceof ServerLevel serverLevel)) {
                return;
            }
            MechShoulderRuntime sh = this.mech.leftShoulder;
            if (this.mech.rightArm.meleeCooldownTicks > 0) {
                this.mech.rightArm.meleeCooldownTicks--;
            }
            if (this.mech.leftArm.meleeCooldownTicks > 0) {
                this.mech.leftArm.meleeCooldownTicks--;
            }
            this.meleeState.tickCooldown();
            if (sh.missileScanCooldown > 0) {
                sh.missileScanCooldown--;
            }
            if (sh.howitzerCooldown > 0) {
                sh.howitzerCooldown--;
            }
            if (sh.amCooldown > 0) {
                sh.amCooldown--;
            }

            LivingEntity primaryTarget = this.mech.getTarget();
            boolean hasPrimary = primaryTarget != null && primaryTarget.isAlive() && !primaryTarget.isSpectator();
            if (!hasPrimary && this.mech.isAnyGatlingSweepingHot()) {
                LivingEntity swept = this.mech.findImmediateSweepTarget(serverLevel, null);
                if (swept != null) {
                    this.mech.setTarget(swept);
                    primaryTarget = swept;
                    hasPrimary = true;
                }
            }

            boolean movingByOrder = this.mech.hasActiveMoveOrder();

            // 1. Shoulder Missile Salvo Lockout (if missile pod is mid-salvo; abort stationary lockout on MOVE_TO)
            if (this.mech.isMissileLaunchingPhase()) {
                if (movingByOrder) {
                    this.mech.beginMissileStowing(serverLevel, sh.salvoFiredCount > 0);
                    sh.salvoRemaining = 0;
                    sh.salvoFiredCount = 0;
                    sh.committedSalvoTargetIds.clear();
                } else {
                    this.mech.getNavigation().stop();
                    LivingEntity focus = hasPrimary ? primaryTarget : this.resolveSalvoFocusTarget(serverLevel);
                    if (focus != null) {
                        CombatFacingGuard.turnBodyTowardTarget(this.mech, focus, 16.0F, 24.0F);
                        this.mech.recordCombatBodyYaw(this.mech.yBodyRot);
                    } else {
                        this.mech.recordCombatBodyYaw(this.mech.yBodyRot);
                    }
                    this.mech.tickDualMeleeArms(serverLevel, hasPrimary ? primaryTarget : null, this.meleeState);
                    this.mech.rightArm.resetCombatState(this.mech.entityData);
                    this.mech.leftArm.resetCombatState(this.mech.entityData);
                    this.tickMissileLifecycle(serverLevel, this.mech.getMissilePhase());
                    return;
                }
            }

            // 2. Adaptive Movement Strategy (skipped under MOVE_TO so MechSquadOrderGoal owns chassis steering)
            if (movingByOrder) {
                if (this.mech.isActivelySteeringAlongPath()) {
                    this.mech.clearCombatBodyLock();
                }
                if (hasPrimary) {
                    this.mech.getLookControl().setLookAt(primaryTarget, 24.0F, 24.0F);
                }
            } else if (hasPrimary) {
                this.updateMovementStance(primaryTarget);
                if (this.mech.isActivelySteeringAlongPath()) {
                    this.mech.clearCombatBodyLock();
                    this.mech.getLookControl().setLookAt(primaryTarget, 24.0F, 24.0F);
                } else {
                    CombatFacingGuard.turnBodyTowardTarget(this.mech, primaryTarget, 16.0F, 24.0F);
                    this.mech.recordCombatBodyYaw(this.mech.yBodyRot);
                }
            } else {
                this.mech.getNavigation().stop();
                if (this.mech.isChainfistFinishingSwing()) {
                    this.mech.recordCombatBodyYaw(this.mech.yBodyRot);
                } else {
                    this.mech.clearCombatBodyLock();
                }
            }

            // 3. Independent Dual-Arm Melee Dispatch (enabled whenever at least one arm is non-ranged)
            this.mech.tickDualMeleeArms(serverLevel, hasPrimary ? primaryTarget : null, this.meleeState);

            // 4. Shoulder Ordnance Selection & Execution (stationary missile pod waits until MOVE_TO completes)
            MechWeaponKind shoulderKind = this.mech.getShoulderWeapon();
            if (shoulderKind == MechWeaponKind.SHOULDER_MISSILE_POD) {
                if (!movingByOrder && this.mech.isMissileReady() && sh.missileScanCooldown <= 0) {
                    sh.missileScanCooldown = 4;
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
                this.mech.relaxRangedArmsWithoutPrimary();
                return;
            }

            // 5. Dual-Arm Independent Multi-Target Fire Control
            this.mech.tickDualRangedArms(serverLevel, primaryTarget, false, 55.0D);
        }

        private void updateMovementStance(LivingEntity primaryTarget) {
            double dist = Math.sqrt(this.mech.distanceToSqr(primaryTarget));
            boolean hasLos = this.mech.getSensing().hasLineOfSight(primaryTarget);

            MechWeaponKind rightKind = this.mech.getRightArmWeapon();
            MechWeaponKind leftKind = this.mech.getLeftArmWeapon();

            boolean rightRanged = rightKind.isRangedArmWeapon();
            boolean leftRanged = leftKind.isRangedArmWeapon();

            if (!rightRanged && !leftRanged) {
                if (dist > 3.1D) {
                    this.mech.getNavigation().moveTo(primaryTarget, 1.12D);
                } else {
                    this.mech.getNavigation().stop();
                }
                return;
            }

            boolean isHybrid = rightRanged ^ leftRanged;
            if (isHybrid && dist <= HYBRID_MELEE_COMMIT_RANGE) {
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

        private void tickShoulderHowitzer(ServerLevel serverLevel, @Nullable LivingEntity primaryTarget) {
            MechShoulderRuntime sh = this.mech.leftShoulder;
            LivingEntity target = this.pickHowitzerTarget(serverLevel, primaryTarget);
            if (target == null) {
                sh.relaxGimbal(this.mech.entityData);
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
                    pivot, targetCenter, targetVel, stats.speedOrRange(), stats.gravity(), stats.drag(),
                    HOWITZER_MIN_PITCH_DEG, HOWITZER_MAX_PITCH_DEG
            );
            float clampedRelYaw = Mth.clamp(Mth.wrapDegrees(sol.yawDeg() - this.mech.yBodyRot), -HOWITZER_MAX_REL_YAW_DEG, HOWITZER_MAX_REL_YAW_DEG);
            float nextYaw = Mth.approachDegrees(this.mech.getShoulderRelYaw(), clampedRelYaw, 8.0F);
            float nextPitch = Mth.approachDegrees(this.mech.getShoulderPitch(), sol.pitchDeg(), 7.0F);
            this.mech.entityData.set(DATA_SHOULDER_REL_YAW, nextYaw);
            this.mech.entityData.set(DATA_SHOULDER_PITCH, nextPitch);

            boolean aligned = Math.abs(Mth.wrapDegrees(clampedRelYaw - nextYaw)) <= 5.0F
                    && Math.abs(sol.pitchDeg() - nextPitch) <= 5.0F;
            if (aligned && sh.howitzerCooldown <= 0) {
                Vec3 dir = this.mech.getShoulderAimDirection();
                if (!hasColliderBlock(serverLevel, pivot.add(dir.scale(0.6D)), pivot.add(dir.scale(2.8D)))) {
                    this.mech.fireShoulderHowitzer(serverLevel, target);
                    sh.howitzerCooldown = HOWITZER_COOLDOWN_TICKS;
                }
            }
        }

        @Nullable
        private LivingEntity pickHowitzerTarget(ServerLevel serverLevel, @Nullable LivingEntity primaryTarget) {
            Vec3 bodyFwd = this.mech.getHorizontalForward();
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
                        c, allHostileGround, AoETargetingHelper.NON_HEAVY_CLUSTER_RADIUS_SQR
                );
                if (!AoETargetingHelper.isQualifiedAoETarget(c, denseClusterCount)) {
                    continue;
                }
                int splashNeighbors = Math.max(
                        0,
                        AoETargetingHelper.countHostileUnitsInRadius(c, allHostileGround, splashRadius * splashRadius) - 1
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
            MechShoulderRuntime sh = this.mech.leftShoulder;
            LivingEntity target = this.pickAntiMaterielTarget(serverLevel, primaryTarget);
            if (target == null) {
                sh.amChargeTimer = 0;
                this.mech.entityData.set(DATA_SHOULDER_CHARGING, false);
                sh.relaxGimbal(this.mech.entityData);
                return;
            }

            Vec3 pivot = this.mech.getShoulderWeaponPivotPos(MechWeaponKind.SHOULDER_ANTI_MATERIEL);
            Vec3 delta = target.getBoundingBox().getCenter().subtract(pivot);
            double horizDist = Math.sqrt(delta.x * delta.x + delta.z * delta.z);
            float worldYaw = (float) (Mth.atan2(-delta.x, delta.z) * Mth.RAD_TO_DEG);
            float desiredRelYaw = Mth.clamp(Mth.wrapDegrees(worldYaw - this.mech.yBodyRot), -AM_MAX_REL_YAW_DEG, AM_MAX_REL_YAW_DEG);
            float desiredPitch = Mth.clamp(
                    (float) (-Mth.atan2(delta.y, Math.max(1.0E-4D, horizDist)) * Mth.RAD_TO_DEG),
                    AM_MIN_PITCH_DEG, AM_MAX_PITCH_DEG
            );

            float nextYaw = Mth.approachDegrees(this.mech.getShoulderRelYaw(), desiredRelYaw, 11.0F);
            float nextPitch = Mth.approachDegrees(this.mech.getShoulderPitch(), desiredPitch, 10.0F);
            this.mech.entityData.set(DATA_SHOULDER_REL_YAW, nextYaw);
            this.mech.entityData.set(DATA_SHOULDER_PITCH, nextPitch);

            boolean aligned = Math.abs(Mth.wrapDegrees(desiredRelYaw - nextYaw)) <= 4.0F
                    && Math.abs(desiredPitch - nextPitch) <= 4.0F;
            if (!aligned || sh.amCooldown > 0) {
                sh.amChargeTimer = 0;
                this.mech.entityData.set(DATA_SHOULDER_CHARGING, false);
                return;
            }

            this.mech.entityData.set(DATA_SHOULDER_CHARGING, true);
            if (sh.amChargeTimer == 0) {
                serverLevel.playSound(null, pivot.x, pivot.y, pivot.z,
                        SoundEvents.BEACON_ACTIVATE, SoundSource.HOSTILE, 0.75F, 1.85F);
            }
            if (sh.amChargeTimer % 2 == 0) {
                Vec3 muzzle = pivot.add(this.mech.getShoulderAimDirection().scale(1.5625D));
                serverLevel.sendParticles(ParticleTypes.ELECTRIC_SPARK, muzzle.x, muzzle.y, muzzle.z,
                        2, 0.06D, 0.06D, 0.06D, 0.03D);
            }
            sh.amChargeTimer++;
            if (sh.amChargeTimer >= AM_CHARGE_TICKS) {
                sh.amChargeTimer = 0;
                this.mech.entityData.set(DATA_SHOULDER_CHARGING, false);
                this.mech.fireShoulderAntiMateriel(serverLevel, target);
                sh.amCooldown = AM_COOLDOWN_TICKS;
            }
        }

        @Nullable
        private LivingEntity pickAntiMaterielTarget(ServerLevel serverLevel, @Nullable LivingEntity primaryTarget) {
            MechShoulderRuntime sh = this.mech.leftShoulder;
            Vec3 bodyFwd = this.mech.getHorizontalForward();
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
                        + (c.getId() == sh.targetId ? 15.0D : 0.0D)
                        + (c == primaryTarget ? 6.0D : 0.0D)
                        - Math.sqrt(this.mech.distanceToSqr(c)) * 0.30D;
                if (score > bestScore) {
                    bestScore = score;
                    best = c;
                }
            }
            if (best != null) {
                sh.targetId = best.getId();
            }
            return best;
        }

        private void commitSalvoPlan(List<LivingEntity> qualifiedPool) {
            MechShoulderRuntime sh = this.mech.leftShoulder;
            sh.plannedSalvoTargetIds = this.mech.allocateSixSalvoTargets(qualifiedPool);
            sh.committedSalvoTargetIds.clear();
            for (LivingEntity candidate : qualifiedPool) {
                sh.committedSalvoTargetIds.add(candidate.getId());
            }
        }

        private void abortPreFireSalvo(ServerLevel serverLevel) {
            MechShoulderRuntime sh = this.mech.leftShoulder;
            sh.salvoRemaining = 0;
            sh.salvoFiredCount = 0;
            sh.committedSalvoTargetIds.clear();
            this.mech.beginMissileStowing(serverLevel, false);
        }

        private void beginMissileSalvo(ServerLevel serverLevel, List<LivingEntity> pool) {
            MechShoulderRuntime sh = this.mech.leftShoulder;
            this.commitSalvoPlan(pool);
            sh.firedCountByTargetId.clear();
            sh.salvoFiredCount = 0;
            sh.nextTubeIndex = 0;
            sh.salvoRemaining = MISSILE_SALVO_SIZE;
            sh.missilePhaseTimer = MISSILE_OPEN_TICKS;
            this.mech.entityData.set(DATA_MISSILE_PHASE, MISSILE_PHASE_OPENING);
            this.mech.rightArm.resetCombatState(this.mech.entityData);
            this.mech.leftArm.resetCombatState(this.mech.entityData);
            this.mech.getNavigation().stop();
            serverLevel.playSound(null, this.mech.getX(), this.mech.getY() + 2.6D, this.mech.getZ(),
                    SoundEvents.IRON_DOOR_OPEN, SoundSource.HOSTILE, 1.0F, 0.75F);
        }

        @Nullable
        private LivingEntity resolveSalvoFocusTarget(ServerLevel serverLevel) {
            MechShoulderRuntime sh = this.mech.leftShoulder;
            int tube = Mth.clamp(sh.nextTubeIndex, 0, MISSILE_SALVO_SIZE - 1);
            Entity planned = serverLevel.getEntity(sh.plannedSalvoTargetIds[tube]);
            if (planned instanceof LivingEntity living && living.isAlive() && !living.isSpectator()) {
                return living;
            }
            List<LivingEntity> livePool = this.mech.scanMissileTargetPool(serverLevel);
            if (!livePool.isEmpty()) {
                return livePool.get(0);
            }
            if (sh.salvoFiredCount > 0) {
                for (int committedId : sh.committedSalvoTargetIds) {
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
            MechShoulderRuntime sh = this.mech.leftShoulder;
            Vec3 podFwd = this.mech.getHorizontalForward();
            Vec3 apexPos = this.mech.getMissileApexPos();
            Entity planned = serverLevel.getEntity(sh.plannedSalvoTargetIds[tubeIdx]);
            if (planned instanceof LivingEntity living
                    && this.mech.isValidMissileCandidate(serverLevel, podFwd, apexPos, living)) {
                return living;
            }
            List<LivingEntity> livePool = this.mech.scanMissileTargetPool(serverLevel);
            if (!livePool.isEmpty()) {
                return livePool.stream()
                        .min(Comparator.comparingInt((LivingEntity e) -> sh.firedCountByTargetId.getOrDefault(e.getId(), 0)))
                        .orElse(livePool.get(0));
            }
            if (sh.salvoFiredCount > 0) {
                List<LivingEntity> committedPool = new ArrayList<>();
                for (int committedId : sh.committedSalvoTargetIds) {
                    Entity committed = serverLevel.getEntity(committedId);
                    if (committed instanceof LivingEntity living
                            && this.mech.isValidMissileCandidate(serverLevel, podFwd, apexPos, living)) {
                        committedPool.add(living);
                    }
                }
                if (!committedPool.isEmpty()) {
                    return committedPool.stream()
                            .min(Comparator.comparingInt((LivingEntity e) -> sh.firedCountByTargetId.getOrDefault(e.getId(), 0)))
                            .orElse(committedPool.get(0));
                }
            }
            return null;
        }

        private void tickMissileLifecycle(ServerLevel serverLevel, byte phase) {
            MechShoulderRuntime sh = this.mech.leftShoulder;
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
                    sh.missilePhaseTimer--;
                    if (sh.missilePhaseTimer <= 0) {
                        this.commitSalvoPlan(livePool);
                        this.mech.entityData.set(DATA_MISSILE_PHASE, MISSILE_PHASE_ELEVATING);
                        sh.missilePhaseTimer = MISSILE_ELEVATE_TICKS;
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
                    sh.missilePhaseTimer--;
                    if (sh.missilePhaseTimer <= 0) {
                        this.commitSalvoPlan(livePool);
                        this.mech.entityData.set(DATA_MISSILE_PHASE, MISSILE_PHASE_FIRING);
                        sh.salvoRemaining = MISSILE_SALVO_SIZE;
                        sh.salvoFiredCount = 0;
                        sh.salvoDelay = 2;
                        sh.nextTubeIndex = 0;
                    }
                }
                case MISSILE_PHASE_FIRING -> {
                    if (sh.salvoFiredCount == 0) {
                        if (!this.mech.hasMissileOverheadClearance(serverLevel)) {
                            this.abortPreFireSalvo(serverLevel);
                            return;
                        }
                        List<LivingEntity> livePool = this.mech.scanMissileTargetPool(serverLevel);
                        if (livePool.isEmpty()) {
                            this.abortPreFireSalvo(serverLevel);
                            return;
                        }
                        if (sh.salvoDelay > 0) {
                            sh.salvoDelay--;
                            return;
                        }
                        this.commitSalvoPlan(livePool);
                        LivingEntity tubeTarget = this.resolveOrReplaceTubeTarget(serverLevel, sh.nextTubeIndex);
                        if (tubeTarget == null) {
                            this.abortPreFireSalvo(serverLevel);
                            return;
                        }
                        this.mech.triggerAnim("missile_controller", "missile_salvo");
                        this.mech.launchSalvoMissile(serverLevel, tubeTarget, sh.nextTubeIndex);
                        sh.salvoFiredCount++;
                        sh.firedCountByTargetId.merge(tubeTarget.getId(), 1, Integer::sum);
                        sh.nextTubeIndex = (sh.nextTubeIndex + 1) % MISSILE_SALVO_SIZE;
                        sh.salvoRemaining--;
                        sh.salvoDelay = MISSILE_INTERVAL_TICKS;
                        return;
                    }
                    if (sh.salvoDelay > 0) {
                        sh.salvoDelay--;
                    } else if (sh.salvoRemaining > 0) {
                        LivingEntity tubeTarget = this.resolveOrReplaceTubeTarget(serverLevel, sh.nextTubeIndex);
                        if (tubeTarget == null) {
                            sh.salvoRemaining = 0;
                            sh.committedSalvoTargetIds.clear();
                            this.mech.beginMissileStowing(serverLevel, true);
                            return;
                        }
                        this.mech.launchSalvoMissile(serverLevel, tubeTarget, sh.nextTubeIndex);
                        sh.salvoFiredCount++;
                        sh.firedCountByTargetId.merge(tubeTarget.getId(), 1, Integer::sum);
                        sh.nextTubeIndex = (sh.nextTubeIndex + 1) % MISSILE_SALVO_SIZE;
                        sh.salvoRemaining--;
                        sh.salvoDelay = MISSILE_INTERVAL_TICKS;
                        if (sh.salvoRemaining <= 0) {
                            sh.committedSalvoTargetIds.clear();
                            this.mech.beginMissileStowing(serverLevel, true);
                        }
                    }
                }
                default -> {
                    sh.committedSalvoTargetIds.clear();
                    this.mech.beginMissileStowing(serverLevel, sh.salvoFiredCount > 0);
                }
            }
        }
    }
}
