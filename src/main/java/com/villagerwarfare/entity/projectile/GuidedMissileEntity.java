package com.villagerwarfare.entity.projectile;

import com.villagerwarfare.combat.CustomExplosion;
import com.villagerwarfare.combat.RaycastHelper;
import com.villagerwarfare.combat.ShieldFieldHelper;
import com.villagerwarfare.config.ModServerConfig;
import com.villagerwarfare.registry.ModEntities;
import com.villagerwarfare.registry.ModParticles;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/**
 * Two-stage guided missile projectile:
 * Stage 1 (boostTicks): launches diagonally upward to clear the launcher shoulder and cover;
 * Stage 2: ignites main sustainer and smoothly steers toward the locked target within a capped angular turn rate.
 */
public class GuidedMissileEntity extends Projectile {
    private static final EntityDataAccessor<Boolean> DATA_GUIDING =
            SynchedEntityData.defineId(GuidedMissileEntity.class, EntityDataSerializers.BOOLEAN);
    private static final EntityDataAccessor<Integer> DATA_COLOR =
            SynchedEntityData.defineId(GuidedMissileEntity.class, EntityDataSerializers.INT);

    private static final double MAX_TURN_RATE_RAD = Math.toRadians(10.5D);
    private static final double INITIAL_BOOST_SPEED = 0.52D;
    private static final double BOOST_FINAL_SPEED = 0.68D;

    private ShellStats stats = ShellStats.HEAVY_MECH_MISSILE;
    private int ageTicks = 0;
    private int boostTicks = 8;
    private int targetEntityId = -1;
    private Vec3 lastKnownTargetPos = Vec3.ZERO;
    private Vec3 spawnPos = Vec3.ZERO;

    public GuidedMissileEntity(EntityType<? extends GuidedMissileEntity> entityType, Level level) {
        super(entityType, level);
    }

    public GuidedMissileEntity(
            Level level,
            LivingEntity owner,
            Vec3 launchPos,
            Vec3 initialDir,
            @Nullable LivingEntity target,
            ShellStats stats,
            int boostTicks
    ) {
        this(ModEntities.GUIDED_MISSILE.get(), level);
        this.setOwner(owner);
        this.stats = stats;
        this.boostTicks = Math.max(4, boostTicks);
        this.entityData.set(DATA_COLOR, stats.tracerColorRgb());
        this.entityData.set(DATA_GUIDING, false);
        this.setPos(launchPos.x, launchPos.y, launchPos.z);
        this.spawnPos = launchPos;

        Vec3 dir = initialDir.lengthSqr() > 1.0E-5D ? initialDir.normalize() : new Vec3(0.0D, 1.0D, 0.0D);
        this.setDeltaMovement(dir.scale(INITIAL_BOOST_SPEED));
        this.updateRotationFromVelocity(this.getDeltaMovement());
        this.yRotO = this.getYRot();
        this.xRotO = this.getXRot();

        if (target != null) {
            this.targetEntityId = target.getId();
            this.lastKnownTargetPos = target.getBoundingBox().getCenter();
        } else {
            this.lastKnownTargetPos = launchPos.add(dir.scale(32.0D));
        }
    }

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder builder) {
        builder.define(DATA_GUIDING, false);
        builder.define(DATA_COLOR, 0xFF6E2A);
    }

    public boolean isGuiding() {
        return this.entityData.get(DATA_GUIDING);
    }

    public int getThrusterColor() {
        return this.entityData.get(DATA_COLOR);
    }

    @Override
    public void tick() {
        super.tick();
        this.ageTicks++;
        if (this.ageTicks > this.stats.maxAgeTicks()) {
            if (!this.level().isClientSide && this.level() instanceof ServerLevel serverLevel) {
                this.detonateAt(serverLevel, this.position(), -1);
            }
            this.discard();
            return;
        }

        Vec3 pos = this.position();
        Vec3 vel = this.getDeltaMovement();
        Vec3 nextPos = pos.add(vel);

        if (!this.level().isClientSide && this.level() instanceof ServerLevel serverLevel) {
            if (this.spawnPos.lengthSqr() < 1.0E-5D) {
                this.spawnPos = pos;
            }
            RaycastHelper.RayHitResult hit = RaycastHelper.raycastStep(
                    serverLevel,
                    pos,
                    nextPos,
                    candidate -> RaycastHelper.canHit(this.getOwner(), candidate),
                    null,
                    0.22D
            );
            Vec3 checkEnd = hit.kind() != RaycastHelper.HitKind.MISS ? hit.hitPos() : nextPos;
            if (ShieldFieldHelper.tryInterceptProjectile(
                    serverLevel,
                    this,
                    this.getOwner(),
                    this.spawnPos,
                    pos,
                    checkEnd,
                    this.stats.damage(),
                    this.stats
            ) != null) {
                this.discard();
                return;
            }
            if (hit.kind() == RaycastHelper.HitKind.ENTITY && hit.hitEntity() != null && hit.rootEntity() != null) {
                this.onHitEntity(serverLevel, hit);
                this.discard();
                return;
            }
            if (hit.kind() == RaycastHelper.HitKind.BLOCK) {
                this.setPos(hit.hitPos());
                this.detonateAt(serverLevel, hit.hitPos(), -1);
                this.discard();
                return;
            }

            Vec3 updatedVel = this.stepServerGuidance(serverLevel, nextPos, vel);
            this.setPos(nextPos);
            this.setDeltaMovement(updatedVel);
            this.updateRotationFromVelocity(updatedVel);
        } else {
            this.setPos(nextPos);
            this.updateRotationFromVelocity(vel);
            this.spawnClientContrail(pos, vel);
        }
    }

    private Vec3 stepServerGuidance(ServerLevel serverLevel, Vec3 pos, Vec3 vel) {
        double currentSpeed = vel.length();
        Vec3 currentDir = currentSpeed > 1.0E-5D ? vel.scale(1.0D / currentSpeed) : new Vec3(0.0D, 1.0D, 0.0D);

        if (this.ageTicks <= this.boostTicks) {
            double progress = this.ageTicks / (double) this.boostTicks;
            double boostSpeed = Mth.lerp(progress, INITIAL_BOOST_SPEED, BOOST_FINAL_SPEED);
            return currentDir.scale(boostSpeed);
        }

        if (!this.isGuiding()) {
            this.entityData.set(DATA_GUIDING, true);
        }

        Entity targetEntity = this.targetEntityId >= 0 ? serverLevel.getEntity(this.targetEntityId) : null;
        if (targetEntity instanceof LivingEntity living && living.isAlive()) {
            Vec3 center = living.getBoundingBox().getCenter();
            double dist = pos.distanceTo(center);
            double cruiseSpeed = Math.max(0.5D, this.stats.speedOrRange());
            double leadTicks = Math.min(10.0D, (dist / cruiseSpeed) * 0.35D);
            this.lastKnownTargetPos = center.add(living.getDeltaMovement().scale(leadTicks));
        }

        Vec3 desiredDelta = this.lastKnownTargetPos.subtract(pos);
        Vec3 nextDir = desiredDelta.lengthSqr() > 1.0E-5D
                ? steerDirection(currentDir, desiredDelta.normalize(), MAX_TURN_RATE_RAD)
                : currentDir;

        double targetSpeed = this.stats.speedOrRange();
        double nextSpeed = Mth.lerp(0.28D, Math.max(BOOST_FINAL_SPEED, currentSpeed), targetSpeed);
        return nextDir.scale(nextSpeed);
    }

    private static Vec3 steerDirection(Vec3 currentDir, Vec3 targetDir, double maxTurnRad) {
        double dot = Mth.clamp(currentDir.dot(targetDir), -1.0D, 1.0D);
        double angle = Math.acos(dot);
        if (angle <= maxTurnRad || angle < 1.0E-5D) {
            return targetDir;
        }
        double sinAngle = Math.sin(angle);
        if (sinAngle < 1.0E-5D) {
            return currentDir.add(0.0D, 0.08D, 0.0D).normalize();
        }
        double t = maxTurnRad / angle;
        double w1 = Math.sin((1.0D - t) * angle) / sinAngle;
        double w2 = Math.sin(t * angle) / sinAngle;
        return currentDir.scale(w1).add(targetDir.scale(w2)).normalize();
    }

    private void onHitEntity(ServerLevel serverLevel, RaycastHelper.RayHitResult hit) {
        if (hit.hitEntity() == null || hit.rootEntity() == null) {
            return;
        }
        float directDmg = (float) (this.stats.damage() * ModServerConfig.GLOBAL_DAMAGE_MULTIPLIER.get());
        directDmg *= this.stats.damageProfile().computeMultiplier(hit.rootEntity());
        DamageSource source = com.villagerwarfare.registry.ModDamageTypes.source(
                serverLevel,
                this.stats.damageType(),
                this,
                this.getOwner()
        );
        boolean hurt = hit.hitEntity().hurt(source, directDmg);
        if (hurt && this.stats.knockbackStrength() > 0.0F) {
            CustomExplosion.applyLaunchImpulse(hit.rootEntity(), hit.hitPos(), this.stats.knockbackStrength(), 1.0D);
        }
        this.detonateAt(serverLevel, hit.hitPos(), hit.rootEntity().getId());
    }

    private void detonateAt(ServerLevel serverLevel, Vec3 pos, int excludedRootId) {
        CustomExplosion.explode(
                serverLevel,
                this,
                this.getOwner(),
                pos,
                this.stats.explosionRadius(),
                this.stats.damage(),
                this.stats.knockbackStrength(),
                this.stats.damageType(),
                excludedRootId,
                this.stats.damageProfile()
        );
    }

    private void spawnClientContrail(Vec3 pos, Vec3 vel) {
        Vec3 backDir = vel.lengthSqr() > 1.0E-5D ? vel.normalize().scale(-0.35D) : Vec3.ZERO;
        Vec3 tail = pos.add(backDir);
        this.level().addParticle(
                ModParticles.VOXEL_SMOKE.get(),
                tail.x,
                tail.y,
                tail.z,
                backDir.x * 0.08D,
                0.015D,
                backDir.z * 0.08D
        );
        if (this.isGuiding() && this.ageTicks % 2 == 0) {
            this.level().addParticle(
                    ParticleTypes.FLAME,
                    tail.x,
                    tail.y,
                    tail.z,
                    backDir.x * 0.12D,
                    backDir.y * 0.12D,
                    backDir.z * 0.12D
            );
        }
    }

    private void updateRotationFromVelocity(Vec3 vel) {
        if (vel.lengthSqr() < 1.0E-6D) {
            return;
        }
        double horiz = vel.horizontalDistance();
        this.setYRot((float) (Mth.atan2(vel.x, vel.z) * Mth.RAD_TO_DEG));
        this.setXRot((float) (Mth.atan2(vel.y, horiz) * Mth.RAD_TO_DEG));
    }

    @Override
    public boolean shouldRenderAtSqrDistance(double distance) {
        return distance < 256.0D * 256.0D;
    }

    @Override
    protected void addAdditionalSaveData(CompoundTag compound) {
        super.addAdditionalSaveData(compound);
        compound.putString("StatsId", this.stats.id());
        compound.putInt("AgeTicks", this.ageTicks);
        compound.putInt("BoostTicks", this.boostTicks);
        compound.putInt("TargetId", this.targetEntityId);
        compound.putDouble("TargetX", this.lastKnownTargetPos.x);
        compound.putDouble("TargetY", this.lastKnownTargetPos.y);
        compound.putDouble("TargetZ", this.lastKnownTargetPos.z);
        compound.putBoolean("Guiding", this.isGuiding());
        compound.putDouble("SpawnX", this.spawnPos.x);
        compound.putDouble("SpawnY", this.spawnPos.y);
        compound.putDouble("SpawnZ", this.spawnPos.z);
    }

    @Override
    protected void readAdditionalSaveData(CompoundTag compound) {
        super.readAdditionalSaveData(compound);
        if (compound.contains("StatsId")) {
            this.stats = ShellStats.byId(compound.getString("StatsId"));
            this.entityData.set(DATA_COLOR, this.stats.tracerColorRgb());
        }
        this.ageTicks = compound.getInt("AgeTicks");
        this.boostTicks = compound.contains("BoostTicks") ? compound.getInt("BoostTicks") : 8;
        this.targetEntityId = compound.contains("TargetId") ? compound.getInt("TargetId") : -1;
        if (compound.contains("TargetX")) {
            this.lastKnownTargetPos = new Vec3(
                    compound.getDouble("TargetX"),
                    compound.getDouble("TargetY"),
                    compound.getDouble("TargetZ")
            );
        }
        if (compound.contains("Guiding")) {
            this.entityData.set(DATA_GUIDING, compound.getBoolean("Guiding"));
        }
        if (compound.contains("SpawnX")) {
            this.spawnPos = new Vec3(
                    compound.getDouble("SpawnX"),
                    compound.getDouble("SpawnY"),
                    compound.getDouble("SpawnZ")
            );
        }
    }
}
