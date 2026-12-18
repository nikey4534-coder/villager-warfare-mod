package com.villagerwarfare.entity.vehicle;

import com.villagerwarfare.ai.FactionNearestTargetGoal;
import com.villagerwarfare.combat.BallisticsMath;
import com.villagerwarfare.combat.MachineDestructionHelper;
import com.villagerwarfare.entity.common.Faction;
import com.villagerwarfare.entity.common.IFactionUnit;
import com.villagerwarfare.entity.projectile.BaseShellEntity;
import com.villagerwarfare.entity.projectile.ShellStats;
import com.villagerwarfare.network.S2CMachineDestructionPayload;
import com.villagerwarfare.registry.ModParticles;
import java.util.EnumSet;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.PathfinderMob;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.goal.FloatGoal;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.entity.ai.goal.WaterAvoidingRandomStrollGoal;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import software.bernie.geckolib.animatable.GeoEntity;
import software.bernie.geckolib.animatable.instance.AnimatableInstanceCache;
import software.bernie.geckolib.animation.AnimatableManager;
import software.bernie.geckolib.animation.AnimationController;
import software.bernie.geckolib.animation.PlayState;
import software.bernie.geckolib.animation.RawAnimation;
import software.bernie.geckolib.util.GeckoLibUtil;

/**
 * [载] 重装主战坦克（Main Battle Tank）：
 * 四履带分体底盘超重型陆战载具，支持机动形态（双联装主炮交替射击）与
 * 架设形态（四履带 X 形展开锁地 + 高仰角重型脉冲攻城炮远程打击）双形态切换。
 */
public class MainBattleTankEntity extends PathfinderMob implements GeoEntity, IFactionUnit {
    public static final byte STATE_TANK = 0;
    public static final byte STATE_DEPLOYING = 1;
    public static final byte STATE_SIEGE = 2;
    public static final byte STATE_UNDEPLOYING = 3;

    private static final int DEPLOY_DURATION_TICKS = 30;     // 1.5s matching .animation.json
    private static final int TWIN_FIRE_INTERVAL_TICKS = 22;  // alternating left/right twin cannons
    private static final int SIEGE_FIRE_INTERVAL_TICKS = 70; // heavy 180mm pulse shock artillery
    private static final int AUTO_UNDEPLOY_IDLE_TICKS = 100; // 5.0s without target -> undeploy

    private static final double TANK_ENGAGE_RANGE = 38.0D;
    private static final double TANK_IDEAL_RANGE = 22.0D;
    private static final double SIEGE_MIN_RANGE = 13.0D;
    private static final double SIEGE_AUTO_DEPLOY_RANGE = 24.0D;
    private static final double SIEGE_MAX_RANGE = 74.0D;

    private static final float TANK_TURRET_YAW_SPEED = 5.8F;
    private static final float SIEGE_TURRET_YAW_SPEED = 3.2F;
    private static final float GUN_PITCH_SPEED = 4.2F;
    private static final float TANK_MIN_PITCH = -24.0F;
    private static final float TANK_MAX_PITCH = 10.0F;
    private static final float SIEGE_MIN_PITCH = -56.0F;
    private static final float SIEGE_MAX_PITCH = -12.0F;

    // Exact .geo.json pivot offsets (16 px = 1 block; forward = -Z, left = +X)
    private static final double TURRET_PIVOT_Y = 41.0D / 16.0D;
    private static final double TURRET_PIVOT_Z = 4.0D / 16.0D;
    private static final double TWIN_GUN_PIVOT_Y = 50.0D / 16.0D;
    private static final double TWIN_GUN_FWD_FROM_TURRET = 22.5D / 16.0D;   // turret Z=+4 -> twin pitch Z=-18.5
    private static final double TWIN_GUN_SIDE_OFFSET = 6.4D / 16.0D;
    private static final double TWIN_BARREL_LENGTH = 2.65D;

    private static final double SIEGE_GUN_PIVOT_Y = (52.0D + 4.5D - 3.0D) / 16.0D; // +turret_lift -chassis_drop
    private static final double SIEGE_GUN_FWD_FROM_TURRET = 8.0D / 16.0D;          // turret Z=+4 -> siege pitch Z=-4
    private static final double SIEGE_BARREL_LENGTH = 4.35D;

    private static final EntityDataAccessor<Integer> DATA_FACTION =
            SynchedEntityData.defineId(MainBattleTankEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Byte> DATA_DEPLOY_STATE =
            SynchedEntityData.defineId(MainBattleTankEntity.class, EntityDataSerializers.BYTE);
    private static final EntityDataAccessor<Boolean> DATA_MANUAL_SIEGE =
            SynchedEntityData.defineId(MainBattleTankEntity.class, EntityDataSerializers.BOOLEAN);
    private static final EntityDataAccessor<Float> DATA_BODY_YAW =
            SynchedEntityData.defineId(MainBattleTankEntity.class, EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Float> DATA_TURRET_REL_YAW =
            SynchedEntityData.defineId(MainBattleTankEntity.class, EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Float> DATA_GUN_PITCH =
            SynchedEntityData.defineId(MainBattleTankEntity.class, EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Float> DATA_COMMANDER_YAW =
            SynchedEntityData.defineId(MainBattleTankEntity.class, EntityDataSerializers.FLOAT);

    private static final RawAnimation ANIM_IDLE = RawAnimation.begin().thenLoop("animation.main_battle_tank.idle");
    private static final RawAnimation ANIM_MOVE = RawAnimation.begin().thenLoop("animation.main_battle_tank.move");
    private static final RawAnimation ANIM_DEPLOY = RawAnimation.begin().thenPlayAndHold("animation.main_battle_tank.deploy");
    private static final RawAnimation ANIM_SIEGE_IDLE = RawAnimation.begin().thenLoop("animation.main_battle_tank.siege_idle");
    private static final RawAnimation ANIM_UNDEPLOY = RawAnimation.begin().thenPlay("animation.main_battle_tank.undeploy");
    private static final RawAnimation ANIM_FIRE_TWIN_LEFT = RawAnimation.begin().thenPlay("animation.main_battle_tank.fire_twin_left");
    private static final RawAnimation ANIM_FIRE_TWIN_RIGHT = RawAnimation.begin().thenPlay("animation.main_battle_tank.fire_twin_right");
    private static final RawAnimation ANIM_FIRE_SIEGE = RawAnimation.begin().thenPlay("animation.main_battle_tank.fire_siege");

    private final AnimatableInstanceCache animCache = GeckoLibUtil.createInstanceCache(this);

    // Server-side 20 Hz state (all timers strictly tickCount-based per AGENTS.md §6)
    private int stateStartTick = 0;
    private int nextFireTick = 0;
    private int lastTargetSeenTick = 0;
    private boolean fireLeftNext = true;
    private boolean lockedBodyYawValid = false;
    private float lockedBodyYaw = 0.0F;
    private float serverTurretRelYaw = 0.0F;
    private float serverGunPitch = 0.0F;
    private float serverCommanderYaw = 0.0F;
    private float commanderScanDir = 1.0F;
    private boolean destructionTriggered = false;

    // Client interpolation cache
    private float prevClientTurretRelYaw = 0.0F;
    private float clientTurretRelYaw = 0.0F;
    private float prevClientGunPitch = 0.0F;
    private float clientGunPitch = 0.0F;
    private float prevClientCommanderYaw = 0.0F;
    private float clientCommanderYaw = 0.0F;
    private boolean guiPreview = false;

    public MainBattleTankEntity(EntityType<? extends MainBattleTankEntity> entityType, Level level) {
        super(entityType, level);
        this.xpReward = 45;
        this.setPersistenceRequired();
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
        builder.define(DATA_MANUAL_SIEGE, false);
        builder.define(DATA_BODY_YAW, 0.0F);
        builder.define(DATA_TURRET_REL_YAW, 0.0F);
        builder.define(DATA_GUN_PITCH, 0.0F);
        builder.define(DATA_COMMANDER_YAW, 0.0F);
    }

    @Override
    protected void registerGoals() {
        this.goalSelector.addGoal(0, new FloatGoal(this));
        this.goalSelector.addGoal(1, new TankCombatGoal(this));
        this.goalSelector.addGoal(3, new TankStrollGoal(this, 0.85D));

        this.targetSelector.addGoal(1, new FactionNearestTargetGoal(this, SIEGE_MAX_RANGE));
    }

    @Override
    public Faction getFaction() {
        return factionById(this.entityData.get(DATA_FACTION));
    }

    @Override
    public void setFaction(Faction faction) {
        this.entityData.set(DATA_FACTION, faction.id());
    }

    public byte getDeployState() {
        return this.entityData.get(DATA_DEPLOY_STATE);
    }

    public boolean isInSiegeMode() {
        return this.getDeployState() == STATE_SIEGE;
    }

    public boolean isImmobileMode() {
        return this.getDeployState() != STATE_TANK;
    }

    public boolean isManualSiegeLocked() {
        return this.entityData.get(DATA_MANUAL_SIEGE);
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

    public float getInterpolatedTurretRelYaw(float partialTick) {
        return Mth.rotLerp(partialTick, this.prevClientTurretRelYaw, this.clientTurretRelYaw);
    }

    public float getInterpolatedGunPitch(float partialTick) {
        return Mth.lerp(partialTick, this.prevClientGunPitch, this.clientGunPitch);
    }

    public float getInterpolatedCommanderYaw(float partialTick) {
        return Mth.rotLerp(partialTick, this.prevClientCommanderYaw, this.clientCommanderYaw);
    }

    @Override
    protected InteractionResult mobInteract(Player player, InteractionHand hand) {
        if (hand != InteractionHand.MAIN_HAND) {
            return InteractionResult.PASS;
        }
        if (!player.isCreative() && !IFactionUnit.areAllied(player, this)) {
            return InteractionResult.PASS;
        }
        if (!this.level().isClientSide) {
            boolean nextManual = !this.isManualSiegeLocked();
            this.entityData.set(DATA_MANUAL_SIEGE, nextManual);
            if (nextManual) {
                if (this.getDeployState() == STATE_TANK) {
                    this.beginDeploy();
                }
                player.displayClientMessage(Component.translatable("message.villagerwarfare.mbt.siege_engaged"), true);
            } else {
                if (this.getDeployState() == STATE_SIEGE) {
                    this.beginUndeploy();
                }
                player.displayClientMessage(Component.translatable("message.villagerwarfare.mbt.tank_engaged"), true);
            }
        }
        return InteractionResult.sidedSuccess(this.level().isClientSide);
    }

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
        // 1. State transition timers (strictly 20 Hz tickCount-based per AGENTS.md §6)
        byte state = this.getDeployState();
        if (state == STATE_DEPLOYING) {
            this.getNavigation().stop();
            this.setDeltaMovement(0.0D, this.getDeltaMovement().y, 0.0D);
            if (this.tickCount - this.stateStartTick >= DEPLOY_DURATION_TICKS) {
                this.entityData.set(DATA_DEPLOY_STATE, STATE_SIEGE);
                this.stateStartTick = this.tickCount;
                this.serverGunPitch = -32.0F;
                serverLevel.playSound(null, this.getX(), this.getY(), this.getZ(),
                        SoundEvents.ANVIL_LAND, SoundSource.HOSTILE, 1.3F, 0.55F);
            }
        } else if (state == STATE_UNDEPLOYING) {
            this.getNavigation().stop();
            this.setDeltaMovement(0.0D, this.getDeltaMovement().y, 0.0D);
            if (this.tickCount - this.stateStartTick >= DEPLOY_DURATION_TICKS) {
                this.entityData.set(DATA_DEPLOY_STATE, STATE_TANK);
                this.stateStartTick = this.tickCount;
                this.serverGunPitch = 0.0F;
                this.lockedBodyYawValid = false;
                serverLevel.playSound(null, this.getX(), this.getY(), this.getZ(),
                        SoundEvents.PISTON_CONTRACT, SoundSource.HOSTILE, 1.2F, 0.65F);
            }
        } else if (state == STATE_SIEGE) {
            this.getNavigation().stop();
            this.setDeltaMovement(0.0D, this.getDeltaMovement().y, 0.0D);
        }

        // 2. Lock body yaw after super.tick() MoveControl / BodyRotationControl (AGENTS.md §2)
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
        }

        // 3. Validate current combat target
        LivingEntity target = this.getTarget();
        if (target != null && !this.isValidCombatTarget(target)) {
            this.setTarget(null);
            target = null;
        }

        // 4. Auto-deploy / auto-undeploy state machine + ballistic aiming & firing
        state = this.getDeployState();
        if (target != null) {
            this.lastTargetSeenTick = this.tickCount;
            double dist = this.distanceTo(target);
            boolean canSee = this.hasLineOfSight(target);

            if (!this.isManualSiegeLocked()) {
                if (state == STATE_TANK && this.onGround() && dist >= SIEGE_AUTO_DEPLOY_RANGE && dist <= SIEGE_MAX_RANGE && canSee) {
                    this.beginDeploy();
                    state = STATE_DEPLOYING;
                } else if (state == STATE_SIEGE && dist < SIEGE_MIN_RANGE) {
                    this.beginUndeploy();
                    state = STATE_UNDEPLOYING;
                }
            }

            if (state == STATE_TANK || state == STATE_SIEGE) {
                this.aimAndMaybeFire(serverLevel, target, state == STATE_SIEGE, dist, canSee);
            }
        } else {
            // Idle patrol scan for commander optic; gently re-center turret when out of combat
            this.serverCommanderYaw += this.commanderScanDir * 1.4F;
            if (Math.abs(this.serverCommanderYaw) > 75.0F) {
                this.commanderScanDir = -this.commanderScanDir;
            }
            if (state == STATE_TANK) {
                this.serverTurretRelYaw = stepAngle(this.serverTurretRelYaw, 0.0F, 2.0F);
                this.serverGunPitch = stepPitch(this.serverGunPitch, 0.0F, 2.0F);
            } else if (state == STATE_SIEGE) {
                this.serverGunPitch = stepPitch(this.serverGunPitch, -32.0F, 2.0F);
                if (!this.isManualSiegeLocked() && this.tickCount - this.lastTargetSeenTick >= AUTO_UNDEPLOY_IDLE_TICKS) {
                    this.beginUndeploy();
                }
            }
        }

        // 5. Sync body yaw & turret angles every server tick (AGENTS.md §1/§2)
        this.entityData.set(DATA_BODY_YAW, this.yBodyRot);
        this.entityData.set(DATA_TURRET_REL_YAW, this.serverTurretRelYaw);
        this.entityData.set(DATA_GUN_PITCH, this.serverGunPitch);
        this.entityData.set(DATA_COMMANDER_YAW, this.serverCommanderYaw);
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
    }

    private void beginDeploy() {
        this.entityData.set(DATA_DEPLOY_STATE, STATE_DEPLOYING);
        this.stateStartTick = this.tickCount;
        this.lockedBodyYaw = this.yBodyRot;
        this.lockedBodyYawValid = true;
        this.getNavigation().stop();
        if (this.level() instanceof ServerLevel serverLevel) {
            serverLevel.playSound(null, this.getX(), this.getY(), this.getZ(),
                    SoundEvents.PISTON_EXTEND, SoundSource.HOSTILE, 1.4F, 0.58F);
        }
    }

    private void beginUndeploy() {
        this.entityData.set(DATA_DEPLOY_STATE, STATE_UNDEPLOYING);
        this.stateStartTick = this.tickCount;
        this.getNavigation().stop();
        if (this.level() instanceof ServerLevel serverLevel) {
            serverLevel.playSound(null, this.getX(), this.getY(), this.getZ(),
                    SoundEvents.PISTON_CONTRACT, SoundSource.HOSTILE, 1.3F, 0.62F);
        }
    }

    private void aimAndMaybeFire(ServerLevel serverLevel, LivingEntity target, boolean siegeMode, double dist, boolean canSee) {
        Vec3 targetCenter = target.getBoundingBox().getCenter();
        Vec3 targetVel = new Vec3(target.getX() - target.xo, target.getY() - target.yo, target.getZ() - target.zo);
        if (targetVel.lengthSqr() > 1.44D) {
            targetVel = Vec3.ZERO;
        }

        ShellStats stats = siegeMode ? ShellStats.MBT_SIEGE_SHOCK_SHELL : ShellStats.MBT_TWIN_CANNON_SHELL;
        float minPitch = siegeMode ? SIEGE_MIN_PITCH : TANK_MIN_PITCH;
        float maxPitch = siegeMode ? SIEGE_MAX_PITCH : TANK_MAX_PITCH;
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
        float yawSpeed = siegeMode ? SIEGE_TURRET_YAW_SPEED : TANK_TURRET_YAW_SPEED;
        this.serverTurretRelYaw = stepAngle(this.serverTurretRelYaw, desiredRelYaw, yawSpeed);
        this.serverGunPitch = stepPitch(this.serverGunPitch, Mth.clamp(solution.pitchDeg(), minPitch, maxPitch), GUN_PITCH_SPEED);
        this.serverCommanderYaw = stepAngle(this.serverCommanderYaw, 0.0F, 5.0F);

        float yawErr = Math.abs(Mth.wrapDegrees(desiredRelYaw - this.serverTurretRelYaw));
        float pitchErr = Math.abs(Mth.clamp(solution.pitchDeg(), minPitch, maxPitch) - this.serverGunPitch);
        boolean inRange = siegeMode
                ? (dist >= SIEGE_MIN_RANGE && dist <= SIEGE_MAX_RANGE)
                : (dist <= TANK_ENGAGE_RANGE);

        if (inRange && canSee && yawErr <= 5.5F && pitchErr <= 5.5F && this.tickCount >= this.nextFireTick) {
            if (siegeMode) {
                this.fireSiegeCannon(serverLevel, targetCenter);
                this.nextFireTick = this.tickCount + SIEGE_FIRE_INTERVAL_TICKS;
            } else {
                this.fireTwinCannon(serverLevel, targetCenter, this.fireLeftNext);
                this.fireLeftNext = !this.fireLeftNext;
                this.nextFireTick = this.tickCount + TWIN_FIRE_INTERVAL_TICKS;
            }
        }
    }

    private void fireTwinCannon(ServerLevel serverLevel, Vec3 targetCenter, boolean leftBarrel) {
        float worldYaw = this.yBodyRot + this.serverTurretRelYaw;
        Vec3 aimDir = Vec3.directionFromRotation(this.serverGunPitch, worldYaw);
        Vec3 pivot = this.computeGunPivotWorld(false, this.yBodyRot, this.serverTurretRelYaw, leftBarrel);
        Vec3 visualMuzzle = pivot.add(aimDir.scale(TWIN_BARREL_LENGTH));
        Vec3 spawnPos = this.computeClampedMuzzlePos(serverLevel, pivot, aimDir, TWIN_BARREL_LENGTH, targetCenter);

        BaseShellEntity shell = new BaseShellEntity(serverLevel, this, spawnPos, aimDir, ShellStats.MBT_TWIN_CANNON_SHELL);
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
        float worldYaw = this.yBodyRot + this.serverTurretRelYaw;
        Vec3 aimDir = Vec3.directionFromRotation(this.serverGunPitch, worldYaw);
        Vec3 pivot = this.computeGunPivotWorld(true, this.yBodyRot, this.serverTurretRelYaw, false);
        Vec3 visualMuzzle = pivot.add(aimDir.scale(SIEGE_BARREL_LENGTH));
        Vec3 spawnPos = this.computeClampedMuzzlePos(serverLevel, pivot, aimDir, SIEGE_BARREL_LENGTH, targetCenter);

        BaseShellEntity shell = new BaseShellEntity(serverLevel, this, spawnPos, aimDir, ShellStats.MBT_SIEGE_SHOCK_SHELL);
        serverLevel.addFreshEntity(shell);

        serverLevel.sendParticles(ModParticles.MUZZLE_FLASH.get(),
                visualMuzzle.x, visualMuzzle.y, visualMuzzle.z, 6, 0.28D, 0.28D, 0.28D, 0.06D);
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
                net.minecraft.world.phys.shapes.CollisionContext.empty()
        ));
        if (clip.getType() != HitResult.Type.MISS) {
            return clip.getLocation().subtract(aimDir.scale(0.18D));
        }
        return candidate;
    }

    private boolean isValidCombatTarget(LivingEntity candidate) {
        if (!candidate.isAlive() || candidate.isRemoved() || candidate == this) {
            return false;
        }
        if (IFactionUnit.areAllied(this, candidate)) {
            return false;
        }
        return this.distanceToSqr(candidate) <= SIEGE_MAX_RANGE * SIEGE_MAX_RANGE;
    }

    @Override
    public void die(DamageSource damageSource) {
        super.die(damageSource);
        if (!this.destructionTriggered && this.level() instanceof ServerLevel serverLevel) {
            this.destructionTriggered = true;
            MachineDestructionHelper.triggerCollapse(
                    serverLevel,
                    this,
                    this.yBodyRot + this.serverTurretRelYaw,
                    this.serverGunPitch,
                    S2CMachineDestructionPayload.PROFILE_BASTION_MECH,
                    1.45F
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

    @Override
    public void addAdditionalSaveData(CompoundTag tag) {
        super.addAdditionalSaveData(tag);
        tag.putString("Faction", this.getFaction().getSerializedName());
        tag.putByte("DeployState", this.getDeployState());
        tag.putBoolean("ManualSiege", this.isManualSiegeLocked());
        tag.putFloat("BodyYaw", this.yBodyRot);
        tag.putFloat("TurretRelYaw", this.serverTurretRelYaw);
        tag.putFloat("GunPitch", this.serverGunPitch);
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
        }
        if (tag.contains("ManualSiege")) {
            this.entityData.set(DATA_MANUAL_SIEGE, tag.getBoolean("ManualSiege"));
        }
        if (tag.contains("BodyYaw")) {
            float yaw = tag.getFloat("BodyYaw");
            this.yBodyRot = yaw;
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
    }

    @Override
    public void registerControllers(AnimatableManager.ControllerRegistrar controllers) {
        controllers.add(new AnimationController<>(this, "mode_controller", 3, state -> {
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
            if (state.isMoving() && this.getDeltaMovement().horizontalDistanceSqr() > 1.0E-4D) {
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

    private static final class TankCombatGoal extends Goal {
        private final MainBattleTankEntity tank;

        private TankCombatGoal(MainBattleTankEntity tank) {
            this.tank = tank;
            this.setFlags(EnumSet.of(Flag.MOVE));
        }

        @Override
        public boolean canUse() {
            return !this.tank.isImmobileMode() && this.tank.getTarget() != null;
        }

        @Override
        public boolean canContinueToUse() {
            return !this.tank.isImmobileMode() && this.tank.getTarget() != null && this.tank.getTarget().isAlive();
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
            return !this.tank.isImmobileMode() && this.tank.getTarget() == null && super.canUse();
        }

        @Override
        public boolean canContinueToUse() {
            return !this.tank.isImmobileMode() && this.tank.getTarget() == null && super.canContinueToUse();
        }
    }
}
