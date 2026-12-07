package com.villagerwarfare.entity.turret;

import com.villagerwarfare.ai.TurretAimController;
import com.villagerwarfare.combat.MachineDestructionHelper;
import com.villagerwarfare.combat.RaycastHelper;
import com.villagerwarfare.combat.UnitTag;
import com.villagerwarfare.combat.UnitTagHelper;
import com.villagerwarfare.entity.common.Faction;
import com.villagerwarfare.entity.common.IFactionUnit;
import com.villagerwarfare.entity.projectile.ShellStats;
import com.villagerwarfare.network.S2CMachineDestructionPayload;
import java.util.Comparator;
import java.util.List;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import software.bernie.geckolib.animatable.GeoEntity;
import software.bernie.geckolib.animatable.instance.AnimatableInstanceCache;
import software.bernie.geckolib.animation.AnimatableManager;
import software.bernie.geckolib.animation.AnimationController;
import software.bernie.geckolib.animation.PlayState;
import software.bernie.geckolib.animation.RawAnimation;
import software.bernie.geckolib.util.GeckoLibUtil;

/**
 * [塔] 四联装机枪塔：固定部署、360° 独立旋转索敌、超高射速交替扫射压制。
 */
public class QuadMgTurretEntity extends Mob implements GeoEntity, IFactionUnit {
    private static final EntityDataAccessor<Integer> DATA_FACTION =
            SynchedEntityData.defineId(QuadMgTurretEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Float> DATA_TURRET_YAW =
            SynchedEntityData.defineId(QuadMgTurretEntity.class, EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Float> DATA_TURRET_PITCH =
            SynchedEntityData.defineId(QuadMgTurretEntity.class, EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Boolean> DATA_FIRING =
            SynchedEntityData.defineId(QuadMgTurretEntity.class, EntityDataSerializers.BOOLEAN);
    private static final EntityDataAccessor<Integer> DATA_FIRE_SEQ =
            SynchedEntityData.defineId(QuadMgTurretEntity.class, EntityDataSerializers.INT);

    private static final RawAnimation IDLE_ANIM = RawAnimation.begin().thenLoop("animation.quad_mg_turret.idle");
    private static final RawAnimation FIRE_ANIM = RawAnimation.begin().thenLoop("animation.quad_mg_turret.fire");

    private static final double MIN_DETECTION_RANGE = 1.0D;
    private static final double MAX_DETECTION_RANGE = 32.0D;
    private static final double PIVOT_Y_OFFSET = 1.375D; // 22/16 blocks matching 2x2x2 barrel_pitch pivot
    private static final int FIRE_ACCUM_NUM = 5;
    private static final int FIRE_ACCUM_DENOM = 6;       // 5/6 rounds/tick = 16.667 rounds/sec (exact 1000 RPM)
    private static final int FIRE_ACCUM_IDLE_READY = FIRE_ACCUM_DENOM - FIRE_ACCUM_NUM;

    // Local barrel offsets relative to barrel_pitch pivot in blocks: (right, up, forward)
    private static final double[][] BARREL_OFFSETS = {
            {-0.2625D, 0.15D, 1.925D}, // top-left
            {0.2625D, 0.15D, 1.925D},  // top-right
            {-0.2625D, -0.15D, 1.925D}, // bottom-left
            {0.2625D, -0.15D, 1.925D}   // bottom-right
    };

    private final AnimatableInstanceCache animCache = GeckoLibUtil.createInstanceCache(this);
    private final TurretAimController aimController = new TurretAimController(16.0F, 11.0F, -42.0F, 35.0F);

    private int scanCooldown = 0;
    private int fireAccumulator = FIRE_ACCUM_IDLE_READY;
    private int soundCooldown = 0;
    private int barrelIndex = 0;
    private float idleScanPhase = 0.0F;
    private boolean destructionTriggered = false;

    // Client interpolation & recoil state
    private float prevClientYaw = 0.0F;
    private float prevClientPitch = 0.0F;
    private int lastClientFireSeq = 0;
    private final float[] barrelRecoil = new float[4];

    public QuadMgTurretEntity(EntityType<? extends QuadMgTurretEntity> entityType, Level level) {
        super(entityType, level);
        this.xpReward = 10;
    }

    public static AttributeSupplier.Builder createAttributes() {
        return Mob.createMobAttributes()
                .add(Attributes.MAX_HEALTH, 80.0D)
                .add(Attributes.ARMOR, 10.0D)
                .add(Attributes.KNOCKBACK_RESISTANCE, 1.0D)
                .add(Attributes.MOVEMENT_SPEED, 0.0D)
                .add(Attributes.FOLLOW_RANGE, MAX_DETECTION_RANGE);
    }

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder builder) {
        super.defineSynchedData(builder);
        builder.define(DATA_FACTION, Faction.EMERALD.id());
        builder.define(DATA_TURRET_YAW, 0.0F);
        builder.define(DATA_TURRET_PITCH, 0.0F);
        builder.define(DATA_FIRING, false);
        builder.define(DATA_FIRE_SEQ, 0);
    }

    @Override
    protected void registerGoals() {
        // Stationary turret uses dedicated server tick targeting & TurretAimController
    }

    @Override
    public void tick() {
        super.tick();

        // Keep stationary turret base locked neatly in place
        this.setYRot(0.0F);
        this.yRotO = 0.0F;
        this.yBodyRot = 0.0F;
        this.yBodyRotO = 0.0F;
        this.yHeadRot = this.getTurretYaw();
        this.yHeadRotO = this.prevClientYaw;

        if (!this.level().isClientSide) {
            this.tickServerCombat();
        } else {
            this.tickClientVisuals();
        }
    }

    private void tickServerCombat() {
        if (this.soundCooldown > 0) {
            this.soundCooldown--;
        }

        LivingEntity currentTarget = this.getTarget();
        if (currentTarget != null && !this.isValidTarget(currentTarget)) {
            this.setTarget(null);
            currentTarget = null;
        }

        if (this.scanCooldown-- <= 0) {
            this.scanCooldown = 5;
            LivingEntity scanned = this.findBestTarget();
            if (scanned != null) {
                this.setTarget(scanned);
                currentTarget = scanned;
            }
        }

        boolean firingNow = false;
        if (currentTarget != null) {
            Vec3 pivot = this.getTurretPivotPos();
            Vec3 aimPoint = currentTarget.getBoundingBox().getCenter();
            this.aimController.aimAt(pivot, aimPoint);
            this.aimController.tick();

            if (this.aimController.isAlignedWithin(8.0F) && this.hasLineOfSight(currentTarget)) {
                firingNow = true;
                this.fireAccumulator += FIRE_ACCUM_NUM;
                if (this.fireAccumulator >= FIRE_ACCUM_DENOM && this.level() instanceof ServerLevel serverLevel) {
                    this.fireAccumulator -= FIRE_ACCUM_DENOM;
                    this.fireNextBarrel(serverLevel);
                }
            }
        } else {
            this.idleScanPhase += 0.03F;
            float patrolYaw = Mth.sin(this.idleScanPhase) * 75.0F;
            this.aimController.setTargetAngles(patrolYaw, 0.0F);
            this.aimController.tick();
        }

        if (!firingNow) {
            this.fireAccumulator = Math.min(FIRE_ACCUM_IDLE_READY, this.fireAccumulator + FIRE_ACCUM_NUM);
        }

        this.entityData.set(DATA_TURRET_YAW, this.aimController.getCurrentYaw());
        this.entityData.set(DATA_TURRET_PITCH, this.aimController.getCurrentPitch());
        this.entityData.set(DATA_FIRING, firingNow);
    }

    private void tickClientVisuals() {
        this.prevClientYaw = this.getTurretYaw();
        this.prevClientPitch = this.getTurretPitch();

        int seq = this.entityData.get(DATA_FIRE_SEQ);
        if (seq != this.lastClientFireSeq) {
            int start = Math.max(this.lastClientFireSeq, seq - 4);
            for (int s = start; s < seq; s++) {
                this.barrelRecoil[Math.floorMod(s, 4)] = 1.0F;
            }
            this.lastClientFireSeq = seq;
        }
        for (int i = 0; i < 4; i++) {
            this.barrelRecoil[i] = Math.max(0.0F, this.barrelRecoil[i] - 0.42F);
        }
    }

    private void fireNextBarrel(ServerLevel serverLevel) {
        int idx = this.barrelIndex;
        this.barrelIndex = (this.barrelIndex + 1) % 4;

        Vec3 aimDir = this.aimController.getAimDirection();
        Vec3 muzzlePos = this.computeBarrelMuzzlePos(idx, aimDir);

        RaycastHelper.fireHitscan(
                serverLevel,
                this,
                muzzlePos,
                aimDir,
                ShellStats.QUAD_MG_ROUND,
                1
        );

        if (this.soundCooldown <= 0) {
            this.soundCooldown = 2;
            serverLevel.playSound(
                    null,
                    muzzlePos.x,
                    muzzlePos.y,
                    muzzlePos.z,
                    SoundEvents.FIREWORK_ROCKET_BLAST,
                    SoundSource.HOSTILE,
                    1.35F,
                    1.65F + this.random.nextFloat() * 0.25F
            );
        }

        this.entityData.set(DATA_FIRE_SEQ, this.entityData.get(DATA_FIRE_SEQ) + 1);
    }

    private Vec3 computeBarrelMuzzlePos(int index, Vec3 forward) {
        Vec3 pivot = this.getTurretPivotPos();
        Vec3 worldUp = new Vec3(0.0D, 1.0D, 0.0D);
        Vec3 right = forward.cross(worldUp);
        if (right.lengthSqr() < 1.0E-5D) {
            right = new Vec3(1.0D, 0.0D, 0.0D);
        } else {
            right = right.normalize();
        }
        Vec3 localUp = right.cross(forward).normalize();

        double[] offset = BARREL_OFFSETS[index % BARREL_OFFSETS.length];
        return pivot
                .add(right.scale(offset[0]))
                .add(localUp.scale(offset[1]))
                .add(forward.scale(offset[2]));
    }

    @Nullable
    private LivingEntity findBestTarget() {
        AABB box = this.getBoundingBox().inflate(MAX_DETECTION_RANGE, 24.0D, MAX_DETECTION_RANGE);
        List<LivingEntity> candidates = this.level().getEntitiesOfClass(LivingEntity.class, box, this::isValidTarget);
        if (candidates.isEmpty()) {
            return null;
        }
        LivingEntity current = this.getTarget();
        LivingEntity best = null;
        double bestScore = -Double.MAX_VALUE;
        for (LivingEntity c : candidates) {
            double dist = Math.sqrt(this.distanceToTurretEdgeSqr(c));
            double score = 50.0D - dist * 1.2D;
            if (UnitTagHelper.isAir(c)) {
                score += 65.0D;
            }
            if (UnitTagHelper.isLight(c)) {
                score += 55.0D;
            } else if (UnitTagHelper.hasTag(c, UnitTag.INFANTRY)) {
                score += 35.0D;
            }
            if (UnitTagHelper.isStructure(c)) {
                score -= 200.0D;
            } else if (UnitTagHelper.hasTag(c, UnitTag.ARMORED)) {
                score -= 25.0D;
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

    private boolean isValidTarget(LivingEntity candidate) {
        if (candidate == this || !candidate.isAlive() || candidate.isSpectator()) {
            return false;
        }
        double distSqr = this.distanceToTurretEdgeSqr(candidate);
        if (distSqr < MIN_DETECTION_RANGE * MIN_DETECTION_RANGE || distSqr > MAX_DETECTION_RANGE * MAX_DETECTION_RANGE) {
            return false;
        }
        Faction myFaction = this.getFaction();
        Faction otherFaction = IFactionUnit.resolveFaction(candidate);
        if (!myFaction.isHostileTo(otherFaction)) {
            return false;
        }
        return this.hasLineOfSight(candidate);
    }

    private double distanceToTurretEdgeSqr(LivingEntity candidate) {
        AABB myBox = this.getBoundingBox();
        AABB targetBox = candidate.getBoundingBox();
        double dx = Math.max(0.0D, Math.max(myBox.minX - targetBox.maxX, targetBox.minX - myBox.maxX));
        double dy = Math.max(0.0D, Math.max(myBox.minY - targetBox.maxY, targetBox.minY - myBox.maxY));
        double dz = Math.max(0.0D, Math.max(myBox.minZ - targetBox.maxZ, targetBox.minZ - myBox.maxZ));
        return dx * dx + dy * dy + dz * dz;
    }

    public Vec3 getTurretPivotPos() {
        return new Vec3(this.getX(), this.getY() + PIVOT_Y_OFFSET, this.getZ());
    }

    public float getTurretYaw() {
        return this.entityData.get(DATA_TURRET_YAW);
    }

    public float getTurretPitch() {
        return this.entityData.get(DATA_TURRET_PITCH);
    }

    public float getInterpolatedTurretYaw(float partialTick) {
        return Mth.rotLerp(partialTick, this.prevClientYaw, this.getTurretYaw());
    }

    public float getInterpolatedTurretPitch(float partialTick) {
        return Mth.lerp(partialTick, this.prevClientPitch, this.getTurretPitch());
    }

    public boolean isFiring() {
        return this.entityData.get(DATA_FIRING);
    }

    public float getBarrelRecoil(int barrelIdx) {
        return this.barrelRecoil[Mth.clamp(barrelIdx, 0, 3)];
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
                S2CMachineDestructionPayload.PROFILE_QUAD_MG_TURRET,
                1.0F
        );
    }

    @Override
    public AABB getBoundingBoxForCulling() {
        return this.getBoundingBox().inflate(1.5D);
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
    }

    @Override
    public void registerControllers(AnimatableManager.ControllerRegistrar controllers) {
        controllers.add(new AnimationController<>(this, "turret_controller", 2, state -> {
            if (this.isFiring()) {
                return state.setAndContinue(FIRE_ANIM);
            }
            return state.setAndContinue(IDLE_ANIM);
        }));
    }

    @Override
    public AnimatableInstanceCache getAnimatableInstanceCache() {
        return this.animCache;
    }
}
