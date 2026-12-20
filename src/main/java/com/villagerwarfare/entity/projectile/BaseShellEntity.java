package com.villagerwarfare.entity.projectile;

import com.villagerwarfare.combat.CustomExplosion;
import com.villagerwarfare.combat.RaycastHelper;
import com.villagerwarfare.combat.ShieldFieldHelper;
import com.villagerwarfare.config.ModServerConfig;
import com.villagerwarfare.network.S2CExplosionVfxPayload;
import com.villagerwarfare.registry.ModDamageTypes;
import com.villagerwarfare.registry.ModEntities;
import com.villagerwarfare.registry.ModParticles;
import java.util.HashSet;
import java.util.Set;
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

/**
 * Universal ballistic shell entity with anti-tunneling raycast stepping, gravity/drag physics,
 * PartEntity deduplication, piercing support, and custom non-griefing explosion fallback.
 */
public class BaseShellEntity extends Projectile {
    private static final EntityDataAccessor<Integer> DATA_COLOR =
            SynchedEntityData.defineId(BaseShellEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Float> DATA_SCALE =
            SynchedEntityData.defineId(BaseShellEntity.class, EntityDataSerializers.FLOAT);

    private ShellStats stats = ShellStats.LIGHT_HE_SHELL;
    private int ageTicks = 0;
    private int remainingPierces = 0;
    private float currentDamage = 10.0F;
    private final Set<Integer> piercedRootIds = new HashSet<>();
    private Vec3 spawnPos = Vec3.ZERO;

    public BaseShellEntity(EntityType<? extends BaseShellEntity> entityType, Level level) {
        super(entityType, level);
    }

    public BaseShellEntity(Level level, LivingEntity owner, Vec3 muzzlePos, Vec3 direction, ShellStats stats) {
        this(ModEntities.BASE_SHELL.get(), level);
        this.setOwner(owner);
        this.stats = stats;
        this.remainingPierces = stats.pierceCount();
        this.currentDamage = stats.damage();
        this.entityData.set(DATA_COLOR, stats.tracerColorRgb());
        this.entityData.set(DATA_SCALE, Math.max(0.06F, stats.tracerWidth() * 2.0F));
        this.setPos(muzzlePos.x, muzzlePos.y, muzzlePos.z);
        this.spawnPos = muzzlePos;

        Vec3 shotDir = RaycastHelper.applySpread(direction.normalize(), stats.spreadDegrees(), level.getRandom());
        this.setDeltaMovement(shotDir.scale(stats.speedOrRange()));
        this.updateRotationFromVelocity(this.getDeltaMovement());
        this.yRotO = this.getYRot();
        this.xRotO = this.getXRot();
    }

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder builder) {
        builder.define(DATA_COLOR, 0xFF9F43);
        builder.define(DATA_SCALE, 0.16F);
    }

    public int getTracerColor() {
        return this.entityData.get(DATA_COLOR);
    }

    public float getShellScale() {
        return this.entityData.get(DATA_SCALE);
    }

    @Override
    public void tick() {
        super.tick();
        this.ageTicks++;
        if (this.ageTicks > this.stats.maxAgeTicks()) {
            this.discard();
            return;
        }

        Vec3 pos = this.position();
        Vec3 vel = this.getDeltaMovement();
        Vec3 nextPos = pos.add(vel);

        if (!this.level().isClientSide) {
            if (this.spawnPos.lengthSqr() < 1.0E-5D) {
                this.spawnPos = pos;
            }
            RaycastHelper.RayHitResult hit = RaycastHelper.raycastStep(
                    this.level(),
                    pos,
                    nextPos,
                    candidate -> RaycastHelper.canHit(this.getOwner(), candidate),
                    this.piercedRootIds,
                    0.15D
            );

            Vec3 checkEnd = hit.kind() != RaycastHelper.HitKind.MISS ? hit.hitPos() : nextPos;
            if (this.level() instanceof ServerLevel serverLevel
                    && ShieldFieldHelper.tryInterceptProjectile(
                            serverLevel,
                            this,
                            this.getOwner(),
                            this.spawnPos,
                            pos,
                            checkEnd,
                            this.currentDamage,
                            this.stats
                    ) != null) {
                this.discard();
                return;
            }

            if (hit.kind() == RaycastHelper.HitKind.ENTITY && hit.hitEntity() != null && hit.rootEntity() != null) {
                this.onHitShellEntity(hit);
                if (this.isRemoved()) {
                    return;
                }
            } else if (hit.kind() == RaycastHelper.HitKind.BLOCK) {
                this.setPos(hit.hitPos());
                this.onHitShellBlock(hit.hitPos());
                this.discard();
                return;
            }
        } else {
            this.spawnClientFlightTrail(pos);
        }

        this.setPos(nextPos);
        Vec3 updatedVel = vel.scale(this.stats.drag()).add(0.0D, -this.stats.gravity(), 0.0D);
        this.setDeltaMovement(updatedVel);
        this.updateRotationFromVelocity(updatedVel);
    }

    private void onHitShellEntity(RaycastHelper.RayHitResult hit) {
        if (!(this.level() instanceof ServerLevel serverLevel) || hit.hitEntity() == null || hit.rootEntity() == null) {
            return;
        }
        this.piercedRootIds.add(hit.rootEntity().getId());

        float finalDamage = (float) (this.currentDamage * ModServerConfig.GLOBAL_DAMAGE_MULTIPLIER.get());
        finalDamage *= this.stats.damageProfile().computeMultiplier(hit.rootEntity());
        DamageSource source = ModDamageTypes.source(serverLevel, this.stats.damageType(), this, this.getOwner());
        boolean hurt = hit.hitEntity().hurt(source, finalDamage);

        if (this.stats.explosionRadius() > 0.0F) {
            if (hurt && this.stats.knockbackStrength() > 0.0F) {
                CustomExplosion.applyLaunchImpulse(hit.rootEntity(), hit.hitPos(), this.stats.knockbackStrength(), 1.0D);
            }
            // Exclude direct-hit root from splash damage to prevent double-hit under #bypasses_cooldown
            CustomExplosion.explode(
                    serverLevel,
                    this,
                    this.getOwner(),
                    hit.hitPos(),
                    this.stats.explosionRadius(),
                    this.currentDamage,
                    this.stats.knockbackStrength(),
                    this.stats.damageType(),
                    hit.rootEntity().getId(),
                    this.stats.damageProfile(),
                    true,
                    this.resolveExplosionVfxStyle()
            );
            this.discard();
            return;
        }

        if (this.remainingPierces > 0) {
            this.remainingPierces--;
            this.currentDamage *= this.stats.pierceDamageFalloff();
        } else {
            this.discard();
        }
    }

    private void onHitShellBlock(Vec3 hitPos) {
        if (!(this.level() instanceof ServerLevel serverLevel)) {
            return;
        }
        if (this.stats.explosionRadius() > 0.0F) {
            CustomExplosion.explode(
                    serverLevel,
                    this,
                    this.getOwner(),
                    hitPos,
                    this.stats.explosionRadius(),
                    this.currentDamage,
                    this.stats.knockbackStrength(),
                    this.stats.damageType(),
                    -1,
                    this.stats.damageProfile(),
                    true,
                    this.resolveExplosionVfxStyle()
            );
        } else {
            serverLevel.sendParticles(ModParticles.VOXEL_DEBRIS.get(), hitPos.x, hitPos.y, hitPos.z, 4, 0.08D, 0.08D, 0.08D, 0.12D);
        }
    }

    private byte resolveExplosionVfxStyle() {
        if (ShellStats.MBT_SIEGE_SHOCK_SHELL.id().equals(this.stats.id())) {
            return S2CExplosionVfxPayload.STYLE_PULSE_SIEGE_SHOCK;
        }
        if (this.stats.explosionRadius() >= 4.5F) {
            return S2CExplosionVfxPayload.STYLE_HEAVY_ARTILLERY;
        }
        return S2CExplosionVfxPayload.STYLE_STANDARD_HE;
    }

    private void spawnClientFlightTrail(Vec3 pos) {
        float scale = this.getShellScale();
        int color = this.getTracerColor();
        if (color == 0x34FFB9 && scale >= 0.20F) {
            // 180mm Pulse Siege Shock Shell: luminous cyan-emerald plasma + heavy smoke comet trail
            this.level().addParticle(ParticleTypes.SOUL_FIRE_FLAME, true, pos.x, pos.y, pos.z, 0.0D, 0.01D, 0.0D);
            this.level().addParticle(ModParticles.VOXEL_SMOKE.get(), true, pos.x, pos.y, pos.z, 0.0D, 0.02D, 0.0D);
            if ((this.ageTicks & 1) == 0) {
                this.level().addParticle(ParticleTypes.END_ROD, true, pos.x, pos.y, pos.z, 0.0D, 0.0D, 0.0D);
            }
        } else if (scale >= 0.18F) {
            this.level().addParticle(ModParticles.VOXEL_SMOKE.get(), true, pos.x, pos.y, pos.z, 0.0D, 0.02D, 0.0D);
            if ((this.ageTicks & 1) == 0) {
                this.level().addParticle(ParticleTypes.FLAME, true, pos.x, pos.y, pos.z, 0.0D, 0.01D, 0.0D);
            }
        } else if (this.ageTicks % 2 == 0) {
            this.level().addParticle(ModParticles.VOXEL_SMOKE.get(), pos.x, pos.y, pos.z, 0.0D, 0.01D, 0.0D);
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
        compound.putInt("RemainingPierces", this.remainingPierces);
        compound.putFloat("CurrentDamage", this.currentDamage);
        compound.putInt("Color", this.getTracerColor());
        compound.putFloat("Scale", this.getShellScale());
        compound.putDouble("SpawnX", this.spawnPos.x);
        compound.putDouble("SpawnY", this.spawnPos.y);
        compound.putDouble("SpawnZ", this.spawnPos.z);
    }

    @Override
    protected void readAdditionalSaveData(CompoundTag compound) {
        super.readAdditionalSaveData(compound);
        if (compound.contains("StatsId")) {
            this.stats = ShellStats.byId(compound.getString("StatsId"));
        }
        this.ageTicks = compound.getInt("AgeTicks");
        this.remainingPierces = compound.getInt("RemainingPierces");
        this.currentDamage = compound.contains("CurrentDamage") ? compound.getFloat("CurrentDamage") : this.stats.damage();
        if (compound.contains("Color")) {
            this.entityData.set(DATA_COLOR, compound.getInt("Color"));
        }
        if (compound.contains("Scale")) {
            this.entityData.set(DATA_SCALE, compound.getFloat("Scale"));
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
