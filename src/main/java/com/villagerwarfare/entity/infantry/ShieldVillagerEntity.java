package com.villagerwarfare.entity.infantry;

import com.villagerwarfare.ai.FactionNearestTargetGoal;
import com.villagerwarfare.combat.CombatFacingGuard;
import com.villagerwarfare.combat.ControlTenacityHelper;
import com.villagerwarfare.combat.RaycastHelper;
import com.villagerwarfare.entity.common.Faction;
import com.villagerwarfare.entity.common.IFactionUnit;
import com.villagerwarfare.entity.projectile.ShellStats;
import com.villagerwarfare.network.S2CMachineDestructionPayload;
import com.villagerwarfare.registry.ModParticles;
import java.util.EnumSet;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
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
import net.minecraft.world.entity.PathfinderMob;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.goal.FloatGoal;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.entity.ai.goal.LookAtPlayerGoal;
import net.minecraft.world.entity.ai.goal.RandomLookAroundGoal;
import net.minecraft.world.entity.ai.goal.WaterAvoidingRandomStrollGoal;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.network.PacketDistributor;
import software.bernie.geckolib.animatable.GeoEntity;
import software.bernie.geckolib.animatable.instance.AnimatableInstanceCache;
import software.bernie.geckolib.animation.AnimatableManager;
import software.bernie.geckolib.animation.AnimationController;
import software.bernie.geckolib.animation.PlayState;
import software.bernie.geckolib.animation.RawAnimation;
import software.bernie.geckolib.util.GeckoLibUtil;

/**
 * [盾] 防爆盾兵：重型防弹盾（独立 100 血）+ 右手战术手枪 + 贴脸盾击。
 * 正面 ±65° 扇区可强力格挡轻火力与部分高爆冲击；盾牌耐久归零后进入 0.5 秒（10 tick）硬直并抛弃盾牌，
 * 随后切换无盾轻装高机动形态继续作战。
 */
public class ShieldVillagerEntity extends PathfinderMob implements GeoEntity, IFactionUnit {
    public static final byte STATE_SHIELDED = 0;
    public static final byte STATE_DROPPING = 1;
    public static final byte STATE_UNSHIELDED = 2;

    public static final float MAX_SHIELD_HP = 100.0F;
    private static final int SHIELD_DROP_DURATION_TICKS = 10; // Exact 0.5s stagger at 20 TPS
    private static final int SHIELD_DETACH_AT_REMAINING = 4;  // Detaches physical 3D shield mid-toss (0.3s)
    private static final double FRONT_ARC_COS = 0.4226D;      // cos(65 deg) -> 130 deg frontal shield coverage
    private static final double SHIELDED_MOVE_SPEED = 0.22D;
    private static final double UNSHIELDED_MOVE_SPEED = 0.30D;
    private static final double SHIELDED_KB_RESIST = 0.65D;
    private static final double UNSHIELDED_KB_RESIST = 0.15D;

    private static final EntityDataAccessor<Integer> DATA_FACTION =
            SynchedEntityData.defineId(ShieldVillagerEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Float> DATA_SHIELD_HP =
            SynchedEntityData.defineId(ShieldVillagerEntity.class, EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Byte> DATA_SHIELD_STATE =
            SynchedEntityData.defineId(ShieldVillagerEntity.class, EntityDataSerializers.BYTE);
    private static final EntityDataAccessor<Boolean> DATA_SHIELD_VISIBLE =
            SynchedEntityData.defineId(ShieldVillagerEntity.class, EntityDataSerializers.BOOLEAN);
    private static final EntityDataAccessor<Boolean> DATA_BRACING =
            SynchedEntityData.defineId(ShieldVillagerEntity.class, EntityDataSerializers.BOOLEAN);

    private static final RawAnimation IDLE_SHIELD = RawAnimation.begin().thenLoop("animation.shield_villager.idle");
    private static final RawAnimation WALK_SHIELD = RawAnimation.begin().thenLoop("animation.shield_villager.walk");
    private static final RawAnimation BRACE_SHIELD = RawAnimation.begin().thenLoop("animation.shield_villager.brace");
    private static final RawAnimation IDLE_UNSHIELDED = RawAnimation.begin().thenLoop("animation.shield_villager.idle_unshielded");
    private static final RawAnimation WALK_UNSHIELDED = RawAnimation.begin().thenLoop("animation.shield_villager.walk_unshielded");

    private static final RawAnimation FIRE_SHIELD = RawAnimation.begin().thenPlay("animation.shield_villager.fire");
    private static final RawAnimation FIRE_UNSHIELDED = RawAnimation.begin().thenPlay("animation.shield_villager.fire_unshielded");
    private static final RawAnimation BASH_ANIM = RawAnimation.begin().thenPlay("animation.shield_villager.bash");
    private static final RawAnimation DROP_SHIELD_ANIM = RawAnimation.begin().thenPlay("animation.shield_villager.drop_shield");

    private final AnimatableInstanceCache animCache = GeckoLibUtil.createInstanceCache(this);

    private int shieldDropTicks = 0;
    private int braceHoldTicks = 0;
    private int ricochetSoundCooldown = 0;

    public ShieldVillagerEntity(EntityType<? extends ShieldVillagerEntity> entityType, Level level) {
        super(entityType, level);
        this.xpReward = 8;
    }

    public static AttributeSupplier.Builder createAttributes() {
        return PathfinderMob.createMobAttributes()
                .add(Attributes.MAX_HEALTH, 50.0D)
                .add(Attributes.ARMOR, 12.0D)
                .add(Attributes.ARMOR_TOUGHNESS, 2.0D)
                .add(Attributes.KNOCKBACK_RESISTANCE, SHIELDED_KB_RESIST)
                .add(Attributes.MOVEMENT_SPEED, SHIELDED_MOVE_SPEED)
                .add(Attributes.FOLLOW_RANGE, 36.0D);
    }

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder builder) {
        super.defineSynchedData(builder);
        builder.define(DATA_FACTION, Faction.EMERALD.id());
        builder.define(DATA_SHIELD_HP, MAX_SHIELD_HP);
        builder.define(DATA_SHIELD_STATE, STATE_SHIELDED);
        builder.define(DATA_SHIELD_VISIBLE, true);
        builder.define(DATA_BRACING, false);
    }

    @Override
    protected void registerGoals() {
        this.goalSelector.addGoal(0, new FloatGoal(this));
        this.goalSelector.addGoal(2, new ShieldCombatGoal(this));
        this.goalSelector.addGoal(5, new WaterAvoidingRandomStrollGoal(this, 0.85D));
        this.goalSelector.addGoal(6, new LookAtPlayerGoal(this, Player.class, 8.0F));
        this.goalSelector.addGoal(7, new RandomLookAroundGoal(this));

        this.targetSelector.addGoal(1, new FactionNearestTargetGoal(
                this,
                36.0D,
                FactionNearestTargetGoal.TargetPreference.LIGHT_INFANTRY
        ));
    }

    @Override
    public void tick() {
        super.tick();
        if (this.level().isClientSide) {
            return;
        }

        if (this.ricochetSoundCooldown > 0) {
            this.ricochetSoundCooldown--;
        }

        if (this.braceHoldTicks > 0) {
            this.braceHoldTicks--;
            if (this.braceHoldTicks == 0) {
                this.entityData.set(DATA_BRACING, false);
            }
        }

        if (this.getShieldState() == STATE_DROPPING) {
            // 0.5s hard stagger while tossing away the depleted ballistic shield
            this.getNavigation().stop();
            this.getMoveControl().strafe(0.0F, 0.0F);
            Vec3 vel = this.getDeltaMovement();
            this.setDeltaMovement(vel.x * 0.25D, vel.y, vel.z * 0.25D);

            if (this.shieldDropTicks > 0) {
                this.shieldDropTicks--;
                if (this.shieldDropTicks == SHIELD_DETACH_AT_REMAINING && this.shouldRenderShieldBone()) {
                    this.detachAndSpawnDroppedShield();
                }
            }
            if (this.shieldDropTicks <= 0) {
                this.finishShieldDiscard();
            }
        }
    }

    @Override
    public boolean hurt(DamageSource source, float amount) {
        if (!this.level().isClientSide && amount > 0.0F && this.isShieldIntact() && this.canShieldBlock(source)) {
            Vec3 sourcePos = resolveSourcePosition(source);
            if (sourcePos != null && this.isInFrontArc(sourcePos)) {
                this.alertFromBlockedAttack(source);

                if (source.is(DamageTypeTags.IS_EXPLOSION)) {
                    // Frontal shield absorbs 60% of explosive blast; body takes remaining 40%
                    float absorbed = amount * 0.60F;
                    float bodyDamage = amount * 0.40F;
                    this.applyShieldDamage(absorbed, sourcePos, true);
                    return super.hurt(source, bodyDamage);
                }

                // Gunfire, arrows, and melee within frontal ±65° arc are fully intercepted by the 100 HP shield
                this.applyShieldDamage(amount, sourcePos, false);
                return false;
            }
        }
        return super.hurt(source, amount);
    }

    private boolean canShieldBlock(DamageSource source) {
        return !source.is(DamageTypeTags.BYPASSES_INVULNERABILITY)
                && !source.is(DamageTypeTags.BYPASSES_SHIELD)
                && !source.is(DamageTypeTags.BYPASSES_ARMOR);
    }

    private Vec3 resolveSourcePosition(DamageSource source) {
        Vec3 pos = source.getSourcePosition();
        if (pos != null) {
            return pos;
        }
        if (source.getDirectEntity() != null) {
            return source.getDirectEntity().position();
        }
        if (source.getEntity() != null) {
            return source.getEntity().position();
        }
        return null;
    }

    private boolean isInFrontArc(Vec3 sourcePos) {
        Vec3 toSource = new Vec3(sourcePos.x - this.getX(), 0.0D, sourcePos.z - this.getZ());
        if (toSource.lengthSqr() < 1.0E-5D) {
            return true;
        }
        Vec3 dirToSource = toSource.normalize();
        Vec3 bodyForward = Vec3.directionFromRotation(0.0F, this.yBodyRot).normalize();
        return bodyForward.dot(dirToSource) >= FRONT_ARC_COS;
    }

    private void alertFromBlockedAttack(DamageSource source) {
        if (this.getTarget() == null && source.getEntity() instanceof LivingEntity attacker && attacker.isAlive()) {
            if (this.getFaction().isHostileTo(IFactionUnit.resolveFaction(attacker))) {
                this.setTarget(attacker);
            }
        }
    }

    private void applyShieldDamage(float dmg, Vec3 sourcePos, boolean heavyBlast) {
        float nextHp = Math.max(0.0F, this.getShieldHp() - dmg);
        this.entityData.set(DATA_SHIELD_HP, nextHp);

        if (this.level() instanceof ServerLevel serverLevel) {
            Vec3 facing = Vec3.directionFromRotation(0.0F, this.yBodyRot).normalize();
            Vec3 shieldFace = new Vec3(this.getX(), this.getY() + 1.15D, this.getZ()).add(facing.scale(0.58D));
            serverLevel.sendParticles(
                    ModParticles.VOXEL_DEBRIS.get(),
                    shieldFace.x,
                    shieldFace.y,
                    shieldFace.z,
                    heavyBlast ? 7 : 3,
                    0.14D,
                    0.22D,
                    0.14D,
                    0.16D
            );
            if (this.ricochetSoundCooldown <= 0 || heavyBlast) {
                serverLevel.playSound(
                        null,
                        shieldFace.x,
                        shieldFace.y,
                        shieldFace.z,
                        SoundEvents.SHIELD_BLOCK,
                        SoundSource.HOSTILE,
                        heavyBlast ? 1.15F : 0.78F,
                        heavyBlast ? 0.75F : (1.15F + this.random.nextFloat() * 0.25F)
                );
                if (!heavyBlast) {
                    serverLevel.playSound(
                            null,
                            shieldFace.x,
                            shieldFace.y,
                            shieldFace.z,
                            SoundEvents.ANVIL_PLACE,
                            SoundSource.HOSTILE,
                            0.25F,
                            1.85F + this.random.nextFloat() * 0.25F
                    );
                }
                this.ricochetSoundCooldown = 3;
            }
        }

        if (nextHp <= 0.0F) {
            this.beginShieldDiscardStagger();
        } else {
            this.braceHoldTicks = 18;
            this.entityData.set(DATA_BRACING, true);
        }
    }

    private void beginShieldDiscardStagger() {
        this.entityData.set(DATA_SHIELD_STATE, STATE_DROPPING);
        this.entityData.set(DATA_BRACING, false);
        this.braceHoldTicks = 0;
        this.shieldDropTicks = SHIELD_DROP_DURATION_TICKS;
        this.getNavigation().stop();
        this.getMoveControl().strafe(0.0F, 0.0F);
        this.triggerAnim("action_controller", "drop_shield");

        if (this.level() instanceof ServerLevel serverLevel) {
            serverLevel.playSound(
                    null,
                    this.getX(),
                    this.getY() + 1.1D,
                    this.getZ(),
                    SoundEvents.SHIELD_BREAK,
                    SoundSource.HOSTILE,
                    1.25F,
                    0.82F
            );
            serverLevel.sendParticles(
                    ModParticles.VOXEL_SMOKE.get(),
                    this.getX(),
                    this.getY() + 1.1D,
                    this.getZ(),
                    6,
                    0.25D,
                    0.25D,
                    0.25D,
                    0.05D
            );
        }
    }

    private void detachAndSpawnDroppedShield() {
        this.entityData.set(DATA_SHIELD_VISIBLE, false);
        if (this.level() instanceof ServerLevel serverLevel) {
            serverLevel.playSound(
                    null,
                    this.getX(),
                    this.getY() + 0.9D,
                    this.getZ(),
                    SoundEvents.ANVIL_LAND,
                    SoundSource.HOSTILE,
                    0.55F,
                    1.15F
            );
            S2CMachineDestructionPayload payload = new S2CMachineDestructionPayload(
                    this.getX(),
                    this.getY(),
                    this.getZ(),
                    this.yBodyRot,
                    0.0F,
                    S2CMachineDestructionPayload.PROFILE_DROPPED_SHIELD
            );
            PacketDistributor.sendToPlayersNear(serverLevel, null, this.getX(), this.getY() + 1.0D, this.getZ(), 96.0D, payload);
        }
    }

    private void finishShieldDiscard() {
        if (this.shouldRenderShieldBone()) {
            this.detachAndSpawnDroppedShield();
        }
        this.entityData.set(DATA_SHIELD_STATE, STATE_UNSHIELDED);
        this.entityData.set(DATA_SHIELD_VISIBLE, false);
        this.applyMobilityForState(STATE_UNSHIELDED);
    }

    private void applyMobilityForState(byte state) {
        boolean lightMode = state == STATE_UNSHIELDED;
        AttributeInstance speedAttr = this.getAttribute(Attributes.MOVEMENT_SPEED);
        if (speedAttr != null) {
            speedAttr.setBaseValue(lightMode ? UNSHIELDED_MOVE_SPEED : SHIELDED_MOVE_SPEED);
        }
        AttributeInstance kbAttr = this.getAttribute(Attributes.KNOCKBACK_RESISTANCE);
        if (kbAttr != null) {
            kbAttr.setBaseValue(lightMode ? UNSHIELDED_KB_RESIST : SHIELDED_KB_RESIST);
        }
    }

    public boolean fireTacticalPistolAt(LivingEntity target) {
        if (!(this.level() instanceof ServerLevel serverLevel)
                || !CombatFacingGuard.isFacingTarget(this, target, CombatFacingGuard.DEFAULT_RANGED_MAX_ANGLE_DEG)) {
            return false;
        }
        Vec3 shoulderPos = new Vec3(this.getX(), this.getY() + 1.38D, this.getZ());
        Vec3 targetCenter = target.getBoundingBox().getCenter();
        Vec3 aimDir = targetCenter.subtract(shoulderPos).normalize();
        Vec3 right = aimDir.cross(new Vec3(0.0D, 1.0D, 0.0D));
        right = right.lengthSqr() > 1.0E-5D ? right.normalize() : new Vec3(1.0D, 0.0D, 0.0D);
        Vec3 muzzlePos = shoulderPos.add(right.scale(0.32D)).add(aimDir.scale(0.75D));

        RaycastHelper.fireHitscan(
                serverLevel,
                this,
                muzzlePos,
                aimDir,
                ShellStats.TACTICAL_PISTOL_ROUND,
                1
        );

        serverLevel.playSound(
                null,
                muzzlePos.x,
                muzzlePos.y,
                muzzlePos.z,
                SoundEvents.FIREWORK_ROCKET_BLAST,
                SoundSource.HOSTILE,
                0.95F,
                1.82F + this.random.nextFloat() * 0.16F
        );

        this.triggerAnim("action_controller", this.isShieldIntact() ? "fire" : "fire_unshielded");
        return true;
    }

    public boolean performShieldBash(LivingEntity target) {
        if (!(this.level() instanceof ServerLevel serverLevel)
                || !CombatFacingGuard.isFacingTarget(this, target, CombatFacingGuard.DEFAULT_MELEE_MAX_ANGLE_DEG)) {
            return false;
        }
        boolean hurt = target.hurt(this.damageSources().mobAttack(this), 5.0F);
        if (hurt) {
            Vec3 pushDir = target.position().subtract(this.position());
            Vec3 horiz = new Vec3(pushDir.x, 0.0D, pushDir.z);
            if (horiz.lengthSqr() > 1.0E-4D) {
                horiz = horiz.normalize();
                ControlTenacityHelper.applyControlledImpulse(target, horiz.x * 0.88D, 0.36D, horiz.z * 0.88D);
            }
        }

        serverLevel.playSound(
                null,
                this.getX(),
                this.getY() + 1.1D,
                this.getZ(),
                SoundEvents.SHIELD_BLOCK,
                SoundSource.HOSTILE,
                1.15F,
                0.72F
        );
        serverLevel.playSound(
                null,
                this.getX(),
                this.getY() + 1.1D,
                this.getZ(),
                SoundEvents.IRON_GOLEM_ATTACK,
                SoundSource.HOSTILE,
                0.85F,
                1.05F
        );

        this.triggerAnim("action_controller", "bash");
        return true;
    }

    public float getShieldHp() {
        return this.entityData.get(DATA_SHIELD_HP);
    }

    public byte getShieldState() {
        return this.entityData.get(DATA_SHIELD_STATE);
    }

    public boolean isShieldIntact() {
        return this.getShieldState() == STATE_SHIELDED && this.getShieldHp() > 0.0F;
    }

    public boolean isDroppingShield() {
        return this.getShieldState() == STATE_DROPPING;
    }

    public boolean shouldRenderShieldBone() {
        return this.entityData.get(DATA_SHIELD_VISIBLE);
    }

    public boolean isBracing() {
        return this.entityData.get(DATA_BRACING) && this.isShieldIntact();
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
    public boolean removeWhenFarAway(double distanceToClosestPlayer) {
        return false;
    }

    @Override
    protected SoundEvent getAmbientSound() {
        return SoundEvents.VILLAGER_AMBIENT;
    }

    @Override
    protected SoundEvent getHurtSound(DamageSource damageSource) {
        return SoundEvents.VILLAGER_HURT;
    }

    @Override
    protected SoundEvent getDeathSound() {
        return SoundEvents.VILLAGER_DEATH;
    }

    @Override
    public void addAdditionalSaveData(CompoundTag compound) {
        super.addAdditionalSaveData(compound);
        compound.putInt("Faction", this.getFaction().id());
        compound.putFloat("ShieldHp", this.getShieldHp());
        compound.putByte("ShieldState", this.getShieldState());
        compound.putBoolean("ShieldVisible", this.shouldRenderShieldBone());
        compound.putInt("ShieldDropTicks", this.shieldDropTicks);
    }

    @Override
    public void readAdditionalSaveData(CompoundTag compound) {
        super.readAdditionalSaveData(compound);
        if (compound.contains("Faction")) {
            int id = compound.getInt("Faction");
            Faction[] values = Faction.values();
            this.setFaction(id >= 0 && id < values.length ? values[id] : Faction.EMERALD);
        }
        float hp = compound.contains("ShieldHp") ? compound.getFloat("ShieldHp") : MAX_SHIELD_HP;
        byte state = compound.contains("ShieldState") ? compound.getByte("ShieldState") : STATE_SHIELDED;
        boolean visible = compound.contains("ShieldVisible") ? compound.getBoolean("ShieldVisible") : (state != STATE_UNSHIELDED);
        this.shieldDropTicks = compound.getInt("ShieldDropTicks");

        this.entityData.set(DATA_SHIELD_HP, Mth.clamp(hp, 0.0F, MAX_SHIELD_HP));
        this.entityData.set(DATA_SHIELD_STATE, state);
        this.entityData.set(DATA_SHIELD_VISIBLE, visible);
        this.applyMobilityForState(state);
    }

    @Override
    public void registerControllers(AnimatableManager.ControllerRegistrar controllers) {
        controllers.add(new AnimationController<>(this, "locomotion_controller", 3, state -> {
            if (this.getShieldState() == STATE_UNSHIELDED) {
                return state.setAndContinue(state.isMoving() ? WALK_UNSHIELDED : IDLE_UNSHIELDED);
            }
            if (this.isBracing() && !state.isMoving()) {
                return state.setAndContinue(BRACE_SHIELD);
            }
            return state.setAndContinue(state.isMoving() ? WALK_SHIELD : IDLE_SHIELD);
        }));

        controllers.add(new AnimationController<>(this, "action_controller", 1, state -> PlayState.STOP)
                .triggerableAnim("fire", FIRE_SHIELD)
                .triggerableAnim("fire_unshielded", FIRE_UNSHIELDED)
                .triggerableAnim("bash", BASH_ANIM)
                .triggerableAnim("drop_shield", DROP_SHIELD_ANIM));
    }

    @Override
    public AnimatableInstanceCache getAnimatableInstanceCache() {
        return this.animCache;
    }

    private static class ShieldCombatGoal extends Goal {
        private final ShieldVillagerEntity mob;
        private int fireCooldown = 10;
        private int bashCooldown = 0;
        private int strafeTicks = 0;
        private boolean strafeLeft = false;

        ShieldCombatGoal(ShieldVillagerEntity mob) {
            this.mob = mob;
            this.setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK));
        }

        @Override
        public boolean canUse() {
            LivingEntity target = this.mob.getTarget();
            return target != null && target.isAlive();
        }

        @Override
        public void start() {
            this.fireCooldown = 10;
        }

        @Override
        public void stop() {
            this.mob.getNavigation().stop();
            this.mob.getMoveControl().strafe(0.0F, 0.0F);
        }

        @Override
        public boolean requiresUpdateEveryTick() {
            return true;
        }

        @Override
        public void tick() {
            LivingEntity target = this.mob.getTarget();
            if (target == null || !target.isAlive()) {
                return;
            }

            if (this.fireCooldown > 0) {
                this.fireCooldown--;
            }
            if (this.bashCooldown > 0) {
                this.bashCooldown--;
            }

            // Hard 0.5s stagger during shield discard: no moving, shooting, or bashing
            if (this.mob.isDroppingShield()) {
                this.mob.getNavigation().stop();
                this.mob.getMoveControl().strafe(0.0F, 0.0F);
                return;
            }

            double distSqr = this.mob.distanceToSqr(target);
            boolean canSee = this.mob.getSensing().hasLineOfSight(target);

            // Keep body & ballistic shield tightly squared toward the active threat (synced yRot + yBodyRot + yHeadRot)
            CombatFacingGuard.turnBodyTowardTarget(this.mob, target, CombatFacingGuard.DEFAULT_TURN_SPEED_DEG, 35.0F);

            if (this.mob.isShieldIntact()) {
                this.tickShieldedAdvance(target, distSqr, canSee);
            } else {
                this.tickLightSkirmish(target, distSqr, canSee);
            }
        }

        private void tickShieldedAdvance(LivingEntity target, double distSqr, boolean canSee) {
            boolean facingMelee = CombatFacingGuard.isFacingTarget(this.mob, target, CombatFacingGuard.DEFAULT_MELEE_MAX_ANGLE_DEG);
            boolean facingRanged = CombatFacingGuard.isFacingTarget(this.mob, target, CombatFacingGuard.DEFAULT_RANGED_MAX_ANGLE_DEG);

            // Pivot in place before attacking if the enemy flanked behind or beside the shield
            if (canSee && distSqr <= 22.0D * 22.0D && !facingRanged) {
                this.mob.getNavigation().stop();
                this.mob.getMoveControl().strafe(0.0F, 0.0F);
            } else if (!canSee || distSqr > 9.5D * 9.5D) {
                this.mob.getNavigation().moveTo(target, 1.08D);
                this.mob.getMoveControl().strafe(0.0F, 0.0F);
            } else {
                this.mob.getNavigation().stop();
                this.strafeTicks++;
                if (this.strafeTicks >= 34) {
                    this.strafeTicks = 0;
                    this.strafeLeft = this.mob.getRandom().nextBoolean();
                }
                float forward = distSqr > 5.5D * 5.5D ? 0.36F : (distSqr < 2.3D * 2.3D ? -0.15F : 0.12F);
                float sideways = this.strafeLeft ? 0.16F : -0.16F;
                this.mob.getMoveControl().strafe(forward, sideways);
            }

            // Close-quarters shield bash against melee threats (only when facing target)
            if (canSee && facingMelee && distSqr <= 2.6D * 2.6D && this.bashCooldown <= 0
                    && this.mob.performShieldBash(target)) {
                this.bashCooldown = 36;
                this.fireCooldown = Math.max(this.fireCooldown, 12);
                return;
            }

            // Tactical pistol fire through the right-side shield gun port (only when facing target)
            if (canSee && facingRanged && distSqr <= 22.0D * 22.0D && this.fireCooldown <= 0
                    && this.mob.fireTacticalPistolAt(target)) {
                this.fireCooldown = 16 + this.mob.getRandom().nextInt(4);
            }
        }

        private void tickLightSkirmish(LivingEntity target, double distSqr, boolean canSee) {
            boolean facingRanged = CombatFacingGuard.isFacingTarget(this.mob, target, CombatFacingGuard.DEFAULT_RANGED_MAX_ANGLE_DEG);

            if (canSee && distSqr <= 24.0D * 24.0D && !facingRanged) {
                this.mob.getNavigation().stop();
                this.mob.getMoveControl().strafe(0.0F, 0.0F);
            } else if (!canSee || distSqr > 16.0D * 16.0D) {
                this.mob.getNavigation().moveTo(target, 1.15D);
                this.mob.getMoveControl().strafe(0.0F, 0.0F);
            } else {
                this.mob.getNavigation().stop();
                this.strafeTicks++;
                if (this.strafeTicks >= 22) {
                    this.strafeTicks = 0;
                    this.strafeLeft = this.mob.getRandom().nextBoolean();
                }
                float forward = distSqr < 6.5D * 6.5D ? -0.45F : (distSqr > 12.5D * 12.5D ? 0.42F : 0.0F);
                float sideways = this.strafeLeft ? 0.44F : -0.44F;
                this.mob.getMoveControl().strafe(forward, sideways);
            }

            if (canSee && facingRanged && distSqr <= 24.0D * 24.0D && this.fireCooldown <= 0
                    && this.mob.fireTacticalPistolAt(target)) {
                this.fireCooldown = 13 + this.mob.getRandom().nextInt(4);
            }
        }
    }
}
