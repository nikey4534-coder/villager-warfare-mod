package com.villagerwarfare.entity.mech;

import com.villagerwarfare.ai.FactionNearestTargetGoal;
import com.villagerwarfare.combat.BallisticsMath;
import com.villagerwarfare.combat.CombatFacingGuard;
import com.villagerwarfare.combat.MachineDestructionHelper;
import com.villagerwarfare.combat.RaycastHelper;
import com.villagerwarfare.config.ModServerConfig;
import com.villagerwarfare.entity.common.Faction;
import com.villagerwarfare.entity.common.IFactionUnit;
import com.villagerwarfare.entity.infantry.ShieldVillagerEntity;
import com.villagerwarfare.entity.projectile.BaseShellEntity;
import com.villagerwarfare.entity.projectile.GuidedMissileEntity;
import com.villagerwarfare.entity.projectile.ShellStats;
import com.villagerwarfare.item.mech.MechSlotType;
import com.villagerwarfare.item.mech.MechWeaponItem;
import com.villagerwarfare.item.mech.MechWeaponKind;
import com.villagerwarfare.menu.MechModMenu;
import com.villagerwarfare.network.S2CMachineDestructionPayload;
import com.villagerwarfare.registry.ModParticles;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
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
    private static final int MISSILE_MIN_SWARM_TRIGGER = 6;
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
    private static final double MELEE_AOE_RANGE = 4.4D;
    private static final double MELEE_CONE_COS_HALF = 0.5D; // cos(60°) -> full 120° frontal fan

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
            DATA_RIGHT_FIRE_SEQ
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
            DATA_LEFT_FIRE_SEQ
    );

    private boolean destructionTriggered = false;
    private boolean syncingInventory = false;
    @Nullable
    private UUID activeModifierId = null;
    private boolean combatBodyLockActive = false;
    private float lockedCombatBodyYaw = 0.0F;

    private int serverMeleeAnimTicks = 0;
    private int missileCooldown = 40;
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

        builder.define(DATA_LEFT_ACTIVE, false);
        builder.define(DATA_LEFT_FIRING, false);
        builder.define(DATA_LEFT_REL_YAW, 0.0F);
        builder.define(DATA_LEFT_PITCH, 0.0F);
        builder.define(DATA_LEFT_HEAT, 0.0F);
        builder.define(DATA_LEFT_OVERHEATED, false);
        builder.define(DATA_LEFT_FIRE_SEQ, 0);

        builder.define(DATA_MISSILE_PHASE, MISSILE_PHASE_COOLDOWN);
        builder.define(DATA_SHOULDER_REL_YAW, 0.0F);
        builder.define(DATA_SHOULDER_PITCH, 0.0F);
        builder.define(DATA_SHOULDER_FIRE_SEQ, 0);
        builder.define(DATA_SHOULDER_CHARGING, false);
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

        this.targetSelector.addGoal(1, new FactionNearestTargetGoal(this, 60.0D));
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
                || this.getShoulderWeapon().isShoulderWeapon();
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
            this.beginMissileStowing(serverLevel);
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
            this.missileStowTimer = 0;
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
        if (!this.isUnderModification() && this.combatBodyLockActive && (hasLivingTarget || this.isMissileLaunchingPhase())) {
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
                    this.missileCooldown = MISSILE_COOLDOWN_TICKS;
                }
            }
        } else if (this.getMissilePhase() != MISSILE_PHASE_COOLDOWN) {
            this.entityData.set(DATA_MISSILE_PHASE, MISSILE_PHASE_COOLDOWN);
        }

        if (!this.isUnderModification() && (this.getTarget() == null || !this.getTarget().isAlive())) {
            this.rightArm.setActiveFiring(this.entityData, false, false);
            this.leftArm.setActiveFiring(this.entityData, false, false);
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

        this.rightArm.tickClient(this.entityData, this.getRightArmWeapon());
        this.leftArm.tickClient(this.entityData, this.getLeftArmWeapon());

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
        if (this.getMissilePhase() == MISSILE_PHASE_STOWING || this.getMissilePhase() == MISSILE_PHASE_COOLDOWN) {
            return;
        }
        this.entityData.set(DATA_MISSILE_PHASE, MISSILE_PHASE_STOWING);
        this.missileStowTimer = MISSILE_STOW_TICKS;
        this.closedDoorSoundPlayed = false;
        serverLevel.playSound(null, this.getX(), this.getY() + 2.6D, this.getZ(),
                SoundEvents.PISTON_CONTRACT, SoundSource.HOSTILE, 0.85F, 1.05F);
    }

    public static boolean isHeavyTarget(LivingEntity entity) {
        return entity.getArmorValue() >= 10 || entity.getBbWidth() >= 1.4F;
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
        AABB box = this.getBoundingBox().inflate(MISSILE_MAX_RANGE, 28.0D, MISSILE_MAX_RANGE);
        List<LivingEntity> candidates = serverLevel.getEntitiesOfClass(
                LivingEntity.class,
                box,
                candidate -> this.isValidMissileCandidate(serverLevel, podFwd, apexPos, candidate)
        );
        candidates.sort(Comparator.comparingDouble(this::computeMissileThreatScore).reversed());
        return candidates;
    }

    private double computeMissileThreatScore(LivingEntity target) {
        double dist = Math.sqrt(this.distanceToSqr(target));
        if (isHeavyTarget(target)) {
            return 100.0D + target.getArmorValue() * 4.0D + target.getMaxHealth() * 0.5D - dist * 0.25D;
        }
        return 20.0D + target.getMaxHealth() * 0.2D - dist * 0.25D;
    }

    public boolean meetsMissileActivationThreshold(List<LivingEntity> pool) {
        if (pool.size() >= MISSILE_MIN_SWARM_TRIGGER) {
            return true;
        }
        for (LivingEntity target : pool) {
            if (isHeavyTarget(target)) {
                return true;
            }
        }
        return false;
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
                int quota = candidate.getMaxHealth() >= 120.0F ? 3 : 2;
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

    private void executeFanMeleeSlam(ServerLevel serverLevel) {
        boolean useLeftArm = !this.getLeftArmWeapon().isRangedArmWeapon();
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
                enemy.push(toEnemy.x * 0.85D, 0.42D, toEnemy.z * 0.85D);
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
        return this.getBoundingBox().inflate(1.8D);
    }

    @Override
    public boolean removeWhenFarAway(double distanceToClosestPlayer) {
        return false;
    }

    @Override
    public void die(DamageSource damageSource) {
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

        private float heat = 0.0F;
        private boolean overheated = false;
        private int spinUpTicks = 0;
        private int gatlingAccum = 0;
        private int cooldownTicks = 0;
        private int burstRemaining = 0;
        private int burstShotDelay = 0;
        private int soundCooldown = 0;
        private int spinSoundCooldown = 0;
        private int targetEntityId = -1;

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
                EntityDataAccessor<Integer> fireSeqAcc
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
        }

        void resetCombatState(SynchedEntityData data) {
            this.spinUpTicks = 0;
            this.gatlingAccum = 0;
            this.burstRemaining = 0;
            this.burstShotDelay = 0;
            this.targetEntityId = -1;
            data.set(this.activeAcc, false);
            data.set(this.firingAcc, false);
        }

        void onWeaponSwapped(SynchedEntityData data) {
            this.heat = 0.0F;
            this.overheated = false;
            this.cooldownTicks = 0;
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

        void tickClient(SynchedEntityData data, MechWeaponKind kind) {
            this.prevBarrelSpin = this.barrelSpin;
            if (kind == MechWeaponKind.ARM_GATLING) {
                float targetSpeed = data.get(this.firingAcc) ? 1.15F : (data.get(this.activeAcc) ? 0.55F : 0.0F);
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
                this.recoil = Math.max(0.0F, this.recoil - (kind == MechWeaponKind.ARM_GATLING ? 0.45F : 0.20F));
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
        private int salvoDelay = 0;
        private int nextTubeIndex = 0;
        private int[] plannedSalvoTargetIds = new int[MISSILE_SALVO_SIZE];
        private final Map<Integer, Integer> firedCountByTargetId = new HashMap<>();

        private int howitzerCooldown = 25;
        private int antiMaterielCooldown = 20;
        private int antiMaterielChargeTimer = 0;
        private int shoulderTargetId = -1;
        private int meleeCooldown = 0;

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
                    || this.mech.isMissileLaunchingPhase();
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
                this.mech.beginMissileStowing(serverLevel);
            }
            this.salvoRemaining = 0;
        }

        @Override
        public void tick() {
            if (!(this.mech.level() instanceof ServerLevel serverLevel)) {
                return;
            }
            if (this.meleeCooldown > 0) {
                this.meleeCooldown--;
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
            } else {
                this.mech.combatBodyLockActive = false;
            }

            // 1. Conditional 120° Frontal Melee Slam (enabled only if at least one arm is empty!)
            if (this.mech.canUseMeleeSlam()) {
                LivingEntity meleeTarget = hasPrimary && this.mech.distanceToSqr(primaryTarget) <= 4.2D * 4.2D
                        && CombatFacingGuard.isFacingTarget(this.mech, primaryTarget, 45.0F)
                        ? primaryTarget
                        : this.mech.findNearbyFrontMeleeTarget(serverLevel);
                if (meleeTarget != null && this.meleeCooldown <= 0) {
                    this.meleeCooldown = MELEE_COOLDOWN_TICKS;
                    this.mech.executeFanMeleeSlam(serverLevel);
                }
            }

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
                this.mech.rightArm.resetCombatState(this.mech.entityData);
                this.mech.leftArm.resetCombatState(this.mech.entityData);
                return;
            }

            // 4. Adaptive Movement Strategy based on equipped arms & melee capability
            this.updateMovementStance(primaryTarget);

            // 5. Dual-Arm Independent Multi-Target Fire Control
            this.tickDualArms(serverLevel, primaryTarget);
        }

        private void updateMovementStance(LivingEntity primaryTarget) {
            double dist = Math.sqrt(this.mech.distanceToSqr(primaryTarget));
            boolean hasLos = this.mech.getSensing().hasLineOfSight(primaryTarget);

            MechWeaponKind rightKind = this.mech.getRightArmWeapon();
            MechWeaponKind leftKind = this.mech.getLeftArmWeapon();

            if (!rightKind.isRangedArmWeapon() && !leftKind.isRangedArmWeapon()
                    && !this.mech.getShoulderWeapon().isShoulderWeapon()) {
                // Pure bare melee chassis: close straight into fist range
                if (dist > 3.1D) {
                    this.mech.getNavigation().moveTo(primaryTarget, 1.12D);
                } else {
                    this.mech.getNavigation().stop();
                }
                return;
            }

            double preferredDist = this.computePreferredCombatDistance(rightKind, leftKind, this.mech.getShoulderWeapon());
            boolean armBusy = (rightKind.isRangedArmWeapon() && this.mech.entityData.get(this.mech.rightArm.activeAcc) && !this.mech.rightArm.overheated)
                    || (leftKind.isRangedArmWeapon() && this.mech.entityData.get(this.mech.leftArm.activeAcc) && !this.mech.leftArm.overheated);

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
            if (shoulderKind.isShoulderWeapon()) {
                return shoulderKind.preferredRange() * 0.75D;
            }
            return 3.0D;
        }

        private void tickDualArms(ServerLevel serverLevel, LivingEntity primaryTarget) {
            MechWeaponKind rightKind = this.mech.getRightArmWeapon();
            MechWeaponKind leftKind = this.mech.getLeftArmWeapon();

            boolean rightRanged = rightKind.isRangedArmWeapon();
            boolean leftRanged = leftKind.isRangedArmWeapon();

            if (!rightRanged && !leftRanged) {
                this.mech.rightArm.resetCombatState(this.mech.entityData);
                this.mech.leftArm.resetCombatState(this.mech.entityData);
                this.mech.relaxArmGimbal(this.mech.rightArm);
                this.mech.relaxArmGimbal(this.mech.leftArm);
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
                // Arm weapons specialize in clearing infantry / light-armored targets
                if (!isHeavyTarget(candidate)) {
                    score += 24.0D;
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
                arm.resetCombatState(this.mech.entityData);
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
            AABB scanBox = this.mech.getBoundingBox().inflate(HOWITZER_MAX_RANGE, 24.0D, HOWITZER_MAX_RANGE);
            List<LivingEntity> candidates = serverLevel.getEntitiesOfClass(LivingEntity.class, scanBox, c -> {
                if (c == this.mech || !c.isAlive() || c.isSpectator()) {
                    return false;
                }
                if (!this.mech.getFaction().isHostileTo(IFactionUnit.resolveFaction(c))) {
                    return false;
                }
                double d2 = this.mech.distanceToSqr(c);
                if (d2 < HOWITZER_MIN_RANGE * HOWITZER_MIN_RANGE || d2 > HOWITZER_MAX_RANGE * HOWITZER_MAX_RANGE) {
                    return false;
                }
                Vec3 horiz = new Vec3(c.getX() - this.mech.getX(), 0.0D, c.getZ() - this.mech.getZ());
                return horiz.lengthSqr() <= 1.0E-4D || bodyFwd.dot(horiz.normalize()) >= sectorCos;
            });

            if (candidates.isEmpty()) {
                return null;
            }
            LivingEntity best = null;
            double bestScore = -Double.MAX_VALUE;
            for (LivingEntity c : candidates) {
                int clusterCount = 0;
                for (LivingEntity other : candidates) {
                    if (other != c && c.distanceToSqr(other) <= 4.2D * 4.2D) {
                        clusterCount++;
                    }
                }
                double score = clusterCount * 28.0D + (isHeavyTarget(c) ? 22.0D : 0.0D) + (c == primaryTarget ? 10.0D : 0.0D);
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
                boolean isShielded = (c instanceof ShieldVillagerEntity sv && sv.shouldRenderShieldBone()) || c.isBlocking();
                double score = c.getArmorValue() * 5.0D
                        + (c.getBbWidth() >= 1.4F ? 45.0D : 0.0D)
                        + (isShielded ? 40.0D : 0.0D)
                        + c.getMaxHealth() * 0.35D
                        + (c.getId() == this.shoulderTargetId ? 15.0D : 0.0D)
                        + (c == primaryTarget ? 6.0D : 0.0D)
                        - Math.sqrt(this.mech.distanceToSqr(c)) * 0.25D;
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

        private void beginMissileSalvo(ServerLevel serverLevel, List<LivingEntity> pool) {
            this.plannedSalvoTargetIds = this.mech.allocateSixSalvoTargets(pool);
            this.firedCountByTargetId.clear();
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
            return livePool.isEmpty() ? null : livePool.get(0);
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
            if (livePool.isEmpty()) {
                return null;
            }
            return livePool.stream()
                    .min(Comparator.comparingInt((LivingEntity e) -> this.firedCountByTargetId.getOrDefault(e.getId(), 0)))
                    .orElse(livePool.get(0));
        }

        private void tickMissileLifecycle(ServerLevel serverLevel, byte phase) {
            switch (phase) {
                case MISSILE_PHASE_OPENING -> {
                    this.missilePhaseTimer--;
                    if (this.missilePhaseTimer <= 0) {
                        this.mech.entityData.set(DATA_MISSILE_PHASE, MISSILE_PHASE_ELEVATING);
                        this.missilePhaseTimer = MISSILE_ELEVATE_TICKS;
                        serverLevel.playSound(null, this.mech.getX(), this.mech.getY() + 2.6D, this.mech.getZ(),
                                SoundEvents.PISTON_EXTEND, SoundSource.HOSTILE, 0.90F, 1.15F);
                    }
                }
                case MISSILE_PHASE_ELEVATING -> {
                    this.missilePhaseTimer--;
                    if (this.missilePhaseTimer <= 0) {
                        this.mech.entityData.set(DATA_MISSILE_PHASE, MISSILE_PHASE_FIRING);
                        this.salvoRemaining = MISSILE_SALVO_SIZE;
                        this.salvoDelay = 2;
                        this.nextTubeIndex = 0;
                        this.mech.triggerAnim("missile_controller", "missile_salvo");
                    }
                }
                case MISSILE_PHASE_FIRING -> {
                    if (this.salvoDelay > 0) {
                        this.salvoDelay--;
                    } else if (this.salvoRemaining > 0) {
                        LivingEntity tubeTarget = this.resolveOrReplaceTubeTarget(serverLevel, this.nextTubeIndex);
                        if (tubeTarget == null) {
                            this.salvoRemaining = 0;
                            this.mech.beginMissileStowing(serverLevel);
                            return;
                        }
                        this.mech.launchSalvoMissile(serverLevel, tubeTarget, this.nextTubeIndex);
                        this.firedCountByTargetId.merge(tubeTarget.getId(), 1, Integer::sum);
                        this.nextTubeIndex = (this.nextTubeIndex + 1) % MISSILE_SALVO_SIZE;
                        this.salvoRemaining--;
                        this.salvoDelay = MISSILE_INTERVAL_TICKS;
                        if (this.salvoRemaining <= 0) {
                            this.mech.beginMissileStowing(serverLevel);
                        }
                    }
                }
                default -> this.mech.beginMissileStowing(serverLevel);
            }
        }
    }
}
