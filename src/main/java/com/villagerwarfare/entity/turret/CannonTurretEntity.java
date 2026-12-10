package com.villagerwarfare.entity.turret;

import com.villagerwarfare.ai.TurretBarrelObstacleSolver;
import com.villagerwarfare.combat.AoETargetingHelper;
import com.villagerwarfare.combat.BallisticsMath;
import com.villagerwarfare.combat.UnitTag;
import com.villagerwarfare.combat.UnitTagHelper;
import com.villagerwarfare.entity.common.BarrelPartEntity;
import com.villagerwarfare.entity.common.Faction;
import com.villagerwarfare.entity.projectile.BaseShellEntity;
import com.villagerwarfare.entity.projectile.ShellStats;
import com.villagerwarfare.network.S2CMachineDestructionPayload;
import com.villagerwarfare.registry.ModParticles;
import java.util.List;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.entity.PartEntity;
import org.jetbrains.annotations.Nullable;
import software.bernie.geckolib.animation.AnimatableManager;
import software.bernie.geckolib.animation.AnimationController;
import software.bernie.geckolib.animation.PlayState;
import software.bernie.geckolib.animation.RawAnimation;

/**
 * [塔] 重型炮塔：3×3×4 格重装甲固定工事，360° 独立炮塔与弹道仰角解算，
 * 射速严格 30 发/分钟（每 40 tick 一发），发射 5.0 格爆炸半径的高爆加农炮弹。
 */
public class CannonTurretEntity extends AbstractTurretEntity {
    private static final EntityDataAccessor<Integer> DATA_FIRE_SEQ =
            SynchedEntityData.defineId(CannonTurretEntity.class, EntityDataSerializers.INT);

    private static final RawAnimation IDLE_ANIM = RawAnimation.begin().thenLoop("animation.cannon_turret.idle");
    private static final RawAnimation FIRE_ANIM = RawAnimation.begin().thenPlay("animation.cannon_turret.fire");

    private static final double MIN_DETECTION_RANGE = 5.0D;
    private static final double MAX_DETECTION_RANGE = 48.0D;
    private static final double SPLASH_SCORING_RADIUS = ShellStats.CANNON_TURRET_SHELL.explosionRadius();
    private static final double TRUNNION_Y_OFFSET = 2.5625D;       // 41/16 blocks matching barrel_pitch Y pivot
    private static final double TRUNNION_FORWARD_OFFSET = 0.8125D; // 13/16 blocks matching mantlet trunnion
    private static final double BARREL_FROM_TRUNNION = 3.0625D;    // 49/16 blocks (total reach 3.875, 2.375 outside 3x3 base)
    private static final int FIRE_INTERVAL_TICKS = 40;             // 1200 ticks/min / 40 = 30 RPM exact
    private static final float MIN_PITCH_DEG = -45.0F;
    private static final float MAX_PITCH_DEG = 20.0F;

    private static final TurretBarrelObstacleSolver.BarrelGeometry BARREL_GEOM =
            new TurretBarrelObstacleSolver.BarrelGeometry(
                    TRUNNION_Y_OFFSET,
                    TRUNNION_FORWARD_OFFSET,
                    BARREL_FROM_TRUNNION,
                    0.26D,
                    MIN_PITCH_DEG,
                    MAX_PITCH_DEG
            );

    private final BarrelPartEntity barrelNearPart;
    private final BarrelPartEntity barrelMidPart;
    private final BarrelPartEntity barrelTipPart;
    private final BarrelPartEntity[] parts;

    private int scanCooldown = 0;
    private int fireCooldown = 0;
    private float patrolYaw = 0.0F;
    private float patrolDir = 1.0F;

    private int lastClientFireSeq = 0;
    private float barrelRecoil = 0.0F;
    private float prevBarrelRecoil = 0.0F;

    public CannonTurretEntity(EntityType<? extends CannonTurretEntity> entityType, Level level) {
        super(entityType, level, 8.5F, 6.5F, MIN_PITCH_DEG, MAX_PITCH_DEG);
        this.xpReward = 20;
        this.barrelNearPart = new BarrelPartEntity(this, "barrel_near", 0.56F, 0.56F);
        this.barrelMidPart = new BarrelPartEntity(this, "barrel_mid", 0.54F, 0.54F);
        this.barrelTipPart = new BarrelPartEntity(this, "barrel_tip", 0.52F, 0.52F);
        this.parts = new BarrelPartEntity[]{this.barrelNearPart, this.barrelMidPart, this.barrelTipPart};
        this.setId(ENTITY_COUNTER.getAndAdd(this.parts.length + 1) + 1);
    }

    @Override
    public void setId(int id) {
        super.setId(id);
        if (this.parts != null) {
            for (int i = 0; i < this.parts.length; i++) {
                this.parts[i].setId(id + i + 1);
            }
        }
    }

    @Override
    public boolean isMultipartEntity() {
        return true;
    }

    @Override
    public PartEntity<?>[] getParts() {
        return this.parts;
    }

    public static AttributeSupplier.Builder createAttributes() {
        return Mob.createMobAttributes()
                .add(Attributes.MAX_HEALTH, 180.0D)
                .add(Attributes.ARMOR, 16.0D)
                .add(Attributes.ARMOR_TOUGHNESS, 4.0D)
                .add(Attributes.KNOCKBACK_RESISTANCE, 1.0D)
                .add(Attributes.MOVEMENT_SPEED, 0.0D)
                .add(Attributes.FOLLOW_RANGE, MAX_DETECTION_RANGE);
    }

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder builder) {
        super.defineSynchedData(builder);
        builder.define(DATA_FIRE_SEQ, 0);
    }

    @Override
    protected void tickServerTurret(ServerLevel serverLevel) {
        if (this.fireCooldown > 0) {
            this.fireCooldown--;
        }

        LivingEntity currentTarget = this.getTarget();
        if (currentTarget != null && !this.isQualifiedCombatTarget(currentTarget)) {
            this.setTarget(null);
            currentTarget = null;
            this.scanCooldown = 0;
        }

        if (this.scanCooldown-- <= 0) {
            this.scanCooldown = 6;
            LivingEntity scanned = this.findBestTarget();
            this.setTarget(scanned);
            currentTarget = scanned;
        }

        float prevYaw = this.aimController.getCurrentYaw();
        float prevPitch = this.aimController.getCurrentPitch();

        if (currentTarget != null) {
            Vec3 trunnionPivot = TurretBarrelObstacleSolver.computeTrunnionPos(this, prevYaw, BARREL_GEOM);
            Vec3 targetCenter = currentTarget.getBoundingBox().getCenter();
            Vec3 targetVel = new Vec3(
                    currentTarget.getX() - currentTarget.xo,
                    currentTarget.getY() - currentTarget.yo,
                    currentTarget.getZ() - currentTarget.zo
            );
            if (targetVel.lengthSqr() > 1.44D) {
                targetVel = Vec3.ZERO;
            }

            ShellStats stats = ShellStats.CANNON_TURRET_SHELL;
            BallisticsMath.AimSolution solution = BallisticsMath.solveParabolicAim(
                    trunnionPivot,
                    targetCenter,
                    targetVel,
                    stats.speedOrRange(),
                    stats.gravity(),
                    stats.drag(),
                    MIN_PITCH_DEG,
                    MAX_PITCH_DEG
            );
            TurretBarrelObstacleSolver.StepResult step = TurretBarrelObstacleSolver.stepToward(
                    serverLevel,
                    this,
                    prevYaw,
                    prevPitch,
                    solution.yawDeg(),
                    solution.pitchDeg(),
                    8.5F,
                    6.5F,
                    BARREL_GEOM
            );
            this.aimController.setAngles(step.yawDeg(), step.pitchDeg());
            TurretBarrelObstacleSolver.pushEntitiesOutOfParts(
                    serverLevel,
                    this,
                    this.parts,
                    Mth.wrapDegrees(step.yawDeg() - prevYaw),
                    step.yawDeg()
            );

            if (!step.obstructed()
                    && Math.abs(Mth.wrapDegrees(solution.yawDeg() - step.yawDeg())) <= 5.5F
                    && Math.abs(solution.pitchDeg() - step.pitchDeg()) <= 5.5F
                    && this.fireCooldown <= 0
                    && this.hasLineOfSight(currentTarget)
                    && TurretBarrelObstacleSolver.isBarrelClear(serverLevel, this, step.yawDeg(), step.pitchDeg(), BARREL_GEOM)) {
                this.fireCannon(serverLevel, targetCenter);
                this.fireCooldown = FIRE_INTERVAL_TICKS;
            }
        } else {
            float nextPatrol = Mth.wrapDegrees(this.patrolYaw + this.patrolDir * 1.4F);
            if (!TurretBarrelObstacleSolver.canPatrolAt(serverLevel, this, nextPatrol, -3.0F, BARREL_GEOM)
                    || Math.abs(Mth.wrapDegrees(nextPatrol)) > 75.0F) {
                this.patrolDir = -this.patrolDir;
                float reversedPatrol = Mth.wrapDegrees(this.patrolYaw + this.patrolDir * 1.4F);
                if (TurretBarrelObstacleSolver.canPatrolAt(serverLevel, this, reversedPatrol, -3.0F, BARREL_GEOM)) {
                    this.patrolYaw = reversedPatrol;
                }
            } else {
                this.patrolYaw = nextPatrol;
            }

            TurretBarrelObstacleSolver.StepResult step = TurretBarrelObstacleSolver.stepToward(
                    serverLevel,
                    this,
                    prevYaw,
                    prevPitch,
                    this.patrolYaw,
                    -3.0F,
                    8.5F,
                    6.5F,
                    BARREL_GEOM
            );
            this.aimController.setAngles(step.yawDeg(), step.pitchDeg());
            TurretBarrelObstacleSolver.pushEntitiesOutOfParts(
                    serverLevel,
                    this,
                    this.parts,
                    Mth.wrapDegrees(step.yawDeg() - prevYaw),
                    step.yawDeg()
            );
        }

        this.syncTurretAnglesFromController();
        this.updateBarrelParts(this.aimController.getCurrentYaw(), this.aimController.getCurrentPitch());
    }

    @Override
    protected void tickClientTurret() {
        super.tickClientTurret();

        this.prevBarrelRecoil = this.barrelRecoil;
        int seq = this.entityData.get(DATA_FIRE_SEQ);
        if (seq != this.lastClientFireSeq) {
            this.barrelRecoil = 1.0F;
            this.lastClientFireSeq = seq;
        } else {
            this.barrelRecoil = Math.max(0.0F, this.barrelRecoil - 0.085F);
        }

        this.updateBarrelParts(this.getTurretYaw(), this.getTurretPitch());
    }

    private void updateBarrelParts(float yawDeg, float pitchDeg) {
        Vec3 nearPos = TurretBarrelObstacleSolver.computeBarrelPoint(this, yawDeg, pitchDeg, BARREL_GEOM, 1.15D);
        Vec3 midPos = TurretBarrelObstacleSolver.computeBarrelPoint(this, yawDeg, pitchDeg, BARREL_GEOM, 2.00D);
        Vec3 tipPos = TurretBarrelObstacleSolver.computeBarrelPoint(this, yawDeg, pitchDeg, BARREL_GEOM, 2.82D);
        this.barrelNearPart.moveToBarrelCenter(nearPos.x, nearPos.y, nearPos.z);
        this.barrelMidPart.moveToBarrelCenter(midPos.x, midPos.y, midPos.z);
        this.barrelTipPart.moveToBarrelCenter(tipPos.x, tipPos.y, tipPos.z);
    }

    private void fireCannon(ServerLevel serverLevel, Vec3 targetCenter) {
        Vec3 trunnion = TurretBarrelObstacleSolver.computeTrunnionPos(this, this.aimController.getCurrentYaw(), BARREL_GEOM);
        Vec3 aimDir = this.aimController.getAimDirection();
        Vec3 visualMuzzlePos = trunnion.add(aimDir.scale(BARREL_FROM_TRUNNION));

        double distToTarget = trunnion.distanceTo(targetCenter);
        double spawnDist = Math.min(BARREL_FROM_TRUNNION, Math.max(1.25D, distToTarget - 0.35D));
        Vec3 shellSpawnPos = trunnion.add(aimDir.scale(spawnDist));
        BlockHitResult clip = serverLevel.clip(new ClipContext(
                trunnion,
                shellSpawnPos,
                ClipContext.Block.COLLIDER,
                ClipContext.Fluid.NONE,
                net.minecraft.world.phys.shapes.CollisionContext.empty()
        ));
        if (clip.getType() != HitResult.Type.MISS) {
            shellSpawnPos = clip.getLocation().subtract(aimDir.scale(0.15D));
        }

        BaseShellEntity shell = new BaseShellEntity(
                serverLevel,
                this,
                shellSpawnPos,
                aimDir,
                ShellStats.CANNON_TURRET_SHELL
        );
        serverLevel.addFreshEntity(shell);

        serverLevel.sendParticles(ModParticles.MUZZLE_FLASH.get(),
                visualMuzzlePos.x, visualMuzzlePos.y, visualMuzzlePos.z, 3, 0.15D, 0.15D, 0.15D, 0.04D);
        serverLevel.sendParticles(ModParticles.VOXEL_SMOKE.get(),
                visualMuzzlePos.x, visualMuzzlePos.y, visualMuzzlePos.z, 12, 0.28D, 0.22D, 0.28D, 0.06D);
        serverLevel.sendParticles(ModParticles.VOXEL_DEBRIS.get(),
                visualMuzzlePos.x, visualMuzzlePos.y, visualMuzzlePos.z, 5, 0.16D, 0.16D, 0.16D, 0.14D);

        serverLevel.playSound(null, visualMuzzlePos.x, visualMuzzlePos.y, visualMuzzlePos.z,
                SoundEvents.GENERIC_EXPLODE.value(), SoundSource.HOSTILE, 2.2F, 0.72F + this.random.nextFloat() * 0.12F);
        serverLevel.playSound(null, visualMuzzlePos.x, visualMuzzlePos.y, visualMuzzlePos.z,
                SoundEvents.FIREWORK_ROCKET_LARGE_BLAST, SoundSource.HOSTILE, 1.6F, 0.55F + this.random.nextFloat() * 0.1F);

        this.entityData.set(DATA_FIRE_SEQ, this.entityData.get(DATA_FIRE_SEQ) + 1);
        this.triggerAnim("action_controller", "fire");
    }

    @Nullable
    private LivingEntity findBestTarget() {
        Faction myFaction = this.getFaction();
        double neighborPadding = Math.max(AoETargetingHelper.NON_HEAVY_CLUSTER_RADIUS, SPLASH_SCORING_RADIUS);
        AABB box = this.getBoundingBox().inflate(
                MAX_DETECTION_RANGE + neighborPadding,
                32.0D + AoETargetingHelper.NON_HEAVY_CLUSTER_RADIUS,
                MAX_DETECTION_RANGE + neighborPadding
        );
        List<LivingEntity> allHostileGround = this.level().getEntitiesOfClass(
                LivingEntity.class,
                box,
                e -> AoETargetingHelper.isCountableHostileUnit(this, myFaction, e, true)
        );
        if (allHostileGround.isEmpty()) {
            return null;
        }
        LivingEntity current = this.getTarget();
        LivingEntity best = null;
        double bestScore = -Double.MAX_VALUE;
        for (LivingEntity c : allHostileGround) {
            double distSqr = this.distanceToTurretEdgeSqr(c);
            if (distSqr < MIN_DETECTION_RANGE * MIN_DETECTION_RANGE
                    || distSqr > MAX_DETECTION_RANGE * MAX_DETECTION_RANGE
                    || !this.hasLineOfSight(c)) {
                continue;
            }
            int denseClusterCount = AoETargetingHelper.countHostileUnitsInRadius(
                    c, allHostileGround, AoETargetingHelper.NON_HEAVY_CLUSTER_RADIUS_SQR
            );
            if (!AoETargetingHelper.isQualifiedAoETarget(c, denseClusterCount)) {
                continue;
            }
            double dist = Math.sqrt(distSqr);
            int splashNeighbors = Math.max(
                    0,
                    AoETargetingHelper.countHostileUnitsInRadius(c, allHostileGround, SPLASH_SCORING_RADIUS * SPLASH_SCORING_RADIUS) - 1
            );
            int denseNeighbors = Math.max(0, denseClusterCount - 1);
            double score = 60.0D - dist * 0.9D + splashNeighbors * 18.0D + denseNeighbors * 8.0D;
            if (UnitTagHelper.isStructure(c)) {
                score += 85.0D;
            } else if (UnitTagHelper.hasTag(c, UnitTag.MASSIVE)) {
                score += 80.0D;
            } else if (UnitTagHelper.hasTag(c, UnitTag.ARMORED)) {
                score += 65.0D;
            }
            if (c == current) {
                score += 10.0D;
            }
            if (score > bestScore) {
                bestScore = score;
                best = c;
            }
        }
        return best;
    }

    private boolean isQualifiedCombatTarget(LivingEntity candidate) {
        return this.isValidTurretTarget(candidate, MIN_DETECTION_RANGE, MAX_DETECTION_RANGE, false)
                && AoETargetingHelper.isQualifiedAoETarget(this.level(), this, this.getFaction(), candidate, true);
    }

    @Override
    public Vec3 getTurretPivotPos() {
        return TurretBarrelObstacleSolver.computeTrunnionPos(this, this.getTurretYaw(), BARREL_GEOM);
    }

    @Override
    protected byte getDestructionProfileId() {
        return S2CMachineDestructionPayload.PROFILE_CANNON_TURRET;
    }

    @Override
    protected float getDestructionScale() {
        return 1.6F;
    }

    @Override
    protected void onTurretAnglesLoaded(float yaw, float pitch) {
        this.patrolYaw = yaw;
        this.updateBarrelParts(yaw, pitch);
    }

    public float getInterpolatedRecoil(float partialTick) {
        return Mth.lerp(partialTick, this.prevBarrelRecoil, this.barrelRecoil);
    }

    @Override
    public AABB getBoundingBoxForCulling() {
        return this.getBoundingBox().inflate(3.5D);
    }

    @Override
    public void registerControllers(AnimatableManager.ControllerRegistrar controllers) {
        controllers.add(new AnimationController<>(this, "ambient_controller", 2, state -> state.setAndContinue(IDLE_ANIM)));
        controllers.add(new AnimationController<>(this, "action_controller", 1, state -> PlayState.STOP)
                .triggerableAnim("fire", FIRE_ANIM));
    }
}
