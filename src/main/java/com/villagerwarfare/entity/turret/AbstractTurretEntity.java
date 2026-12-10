package com.villagerwarfare.entity.turret;

import com.villagerwarfare.ai.TurretAimController;
import com.villagerwarfare.combat.MachineDestructionHelper;
import com.villagerwarfare.combat.UnitTagHelper;
import com.villagerwarfare.entity.common.Faction;
import com.villagerwarfare.entity.common.IFactionUnit;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.util.Mth;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import software.bernie.geckolib.animatable.GeoEntity;
import software.bernie.geckolib.animatable.instance.AnimatableInstanceCache;
import software.bernie.geckolib.util.GeckoLibUtil;

/**
 * Shared base class for all stationary defensive turrets ({@link QuadMgTurretEntity},
 * {@link CannonTurretEntity}): consolidates synced faction/turret angles, client smooth
 * interpolation, immovable bunker physics, edge-distance target checks, mechanical death
 * collapse, and turret NBT persistence while preserving exact {@link SynchedEntityData} ID order.
 */
public abstract class AbstractTurretEntity extends Mob implements GeoEntity, IFactionUnit {
    protected static final EntityDataAccessor<Integer> DATA_FACTION =
            SynchedEntityData.defineId(AbstractTurretEntity.class, EntityDataSerializers.INT);
    protected static final EntityDataAccessor<Float> DATA_TURRET_YAW =
            SynchedEntityData.defineId(AbstractTurretEntity.class, EntityDataSerializers.FLOAT);
    protected static final EntityDataAccessor<Float> DATA_TURRET_PITCH =
            SynchedEntityData.defineId(AbstractTurretEntity.class, EntityDataSerializers.FLOAT);

    private final AnimatableInstanceCache animCache = GeckoLibUtil.createInstanceCache(this);
    protected final TurretAimController aimController;

    private boolean destructionTriggered = false;
    private boolean clientAnglesInitialized = false;
    private float clientYaw = 0.0F;
    private float prevClientYaw = 0.0F;
    private float clientPitch = 0.0F;
    private float prevClientPitch = 0.0F;

    protected AbstractTurretEntity(
            EntityType<? extends AbstractTurretEntity> entityType,
            Level level,
            float yawTurnSpeedDeg,
            float pitchTurnSpeedDeg,
            float minPitchDeg,
            float maxPitchDeg
    ) {
        super(entityType, level);
        this.aimController = new TurretAimController(yawTurnSpeedDeg, pitchTurnSpeedDeg, minPitchDeg, maxPitchDeg);
    }

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder builder) {
        super.defineSynchedData(builder);
        builder.define(DATA_FACTION, Faction.EMERALD.id());
        builder.define(DATA_TURRET_YAW, 0.0F);
        builder.define(DATA_TURRET_PITCH, 0.0F);
    }

    @Override
    protected void registerGoals() {
        // Stationary turrets use dedicated server-tick ballistics & TurretAimController
    }

    @Override
    public void tick() {
        super.tick();

        // Keep stationary base locked neatly on world axes
        this.setYRot(0.0F);
        this.yRotO = 0.0F;
        this.yBodyRot = 0.0F;
        this.yBodyRotO = 0.0F;
        this.yHeadRot = this.getTurretYaw();
        this.yHeadRotO = this.prevClientYaw;

        if (!this.level().isClientSide && this.level() instanceof ServerLevel serverLevel) {
            this.tickServerTurret(serverLevel);
        } else {
            this.tickClientTurret();
        }
    }

    protected abstract void tickServerTurret(ServerLevel serverLevel);

    protected void tickClientTurret() {
        float targetYaw = this.getTurretYaw();
        float targetPitch = this.getTurretPitch();
        if (!this.clientAnglesInitialized) {
            this.clientYaw = targetYaw;
            this.prevClientYaw = targetYaw;
            this.clientPitch = targetPitch;
            this.prevClientPitch = targetPitch;
            this.clientAnglesInitialized = true;
        } else {
            this.prevClientYaw = this.clientYaw;
            this.prevClientPitch = this.clientPitch;
            this.clientYaw = targetYaw;
            this.clientPitch = targetPitch;
        }
    }

    protected void syncTurretAnglesFromController() {
        this.entityData.set(DATA_TURRET_YAW, this.aimController.getCurrentYaw());
        this.entityData.set(DATA_TURRET_PITCH, this.aimController.getCurrentPitch());
    }

    protected boolean isValidTurretTarget(
            LivingEntity candidate,
            double minRange,
            double maxRange,
            boolean allowAir
    ) {
        if (candidate == this || !candidate.isAlive() || candidate.isSpectator()) {
            return false;
        }
        if (!allowAir && UnitTagHelper.isAir(candidate)) {
            return false;
        }
        double distSqr = this.distanceToTurretEdgeSqr(candidate);
        if (distSqr < minRange * minRange || distSqr > maxRange * maxRange) {
            return false;
        }
        if (!this.getFaction().isHostileTo(IFactionUnit.resolveFaction(candidate))) {
            return false;
        }
        return this.hasLineOfSight(candidate);
    }

    protected double distanceToTurretEdgeSqr(LivingEntity candidate) {
        AABB myBox = this.getBoundingBox();
        AABB targetBox = candidate.getBoundingBox();
        double dx = Math.max(0.0D, Math.max(myBox.minX - targetBox.maxX, targetBox.minX - myBox.maxX));
        double dy = Math.max(0.0D, Math.max(myBox.minY - targetBox.maxY, targetBox.minY - myBox.maxY));
        double dz = Math.max(0.0D, Math.max(myBox.minZ - targetBox.maxZ, targetBox.minZ - myBox.maxZ));
        return dx * dx + dy * dy + dz * dz;
    }

    public abstract Vec3 getTurretPivotPos();

    protected abstract byte getDestructionProfileId();

    protected abstract float getDestructionScale();

    protected void onTurretAnglesLoaded(float yaw, float pitch) {
    }

    public float getTurretYaw() {
        return this.entityData.get(DATA_TURRET_YAW);
    }

    public float getTurretPitch() {
        return this.entityData.get(DATA_TURRET_PITCH);
    }

    public float getInterpolatedTurretYaw(float partialTick) {
        return Mth.rotLerp(partialTick, this.prevClientYaw, this.clientYaw);
    }

    public float getInterpolatedTurretPitch(float partialTick) {
        return Mth.lerp(partialTick, this.prevClientPitch, this.clientPitch);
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
        this.setTarget(null);
    }

    @Override
    public boolean canBeCollidedWith() {
        return this.isAlive();
    }

    @Override
    public boolean isPushable() {
        return false;
    }

    @Override
    protected void doPush(Entity entity) {
    }

    @Override
    public void push(double x, double y, double z) {
    }

    @Override
    public void knockback(double strength, double x, double z) {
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
        MachineDestructionHelper.triggerCollapse(
                serverLevel,
                this,
                this.getTurretYaw(),
                this.getTurretPitch(),
                this.getDestructionProfileId(),
                this.getDestructionScale()
        );
    }

    @Override
    public boolean removeWhenFarAway(double distanceToClosestPlayer) {
        return false;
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
        compound.putFloat("TurretYaw", this.aimController.getCurrentYaw());
        compound.putFloat("TurretPitch", this.aimController.getCurrentPitch());
    }

    @Override
    public void readAdditionalSaveData(CompoundTag compound) {
        super.readAdditionalSaveData(compound);
        if (compound.contains("Faction")) {
            int id = compound.getInt("Faction");
            Faction[] values = Faction.values();
            this.setFaction(id >= 0 && id < values.length ? values[id] : Faction.EMERALD);
        }
        float yaw = compound.getFloat("TurretYaw");
        float pitch = compound.getFloat("TurretPitch");
        this.aimController.setAngles(yaw, pitch);
        this.entityData.set(DATA_TURRET_YAW, yaw);
        this.entityData.set(DATA_TURRET_PITCH, pitch);
        this.onTurretAnglesLoaded(yaw, pitch);
    }

    @Override
    public AnimatableInstanceCache getAnimatableInstanceCache() {
        return this.animCache;
    }
}
