package com.villagerwarfare.entity.infantry;

import com.villagerwarfare.ai.FactionNearestTargetGoal;
import com.villagerwarfare.ai.SquadCommandGoal;
import com.villagerwarfare.combat.CombatFacingGuard;
import com.villagerwarfare.combat.RaycastHelper;
import com.villagerwarfare.entity.projectile.ShellStats;
import java.util.EnumSet;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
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
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import software.bernie.geckolib.animation.AnimatableManager;
import software.bernie.geckolib.animation.AnimationController;
import software.bernie.geckolib.animation.PlayState;
import software.bernie.geckolib.animation.RawAnimation;

/**
 * [枪] 霰弹兵：战术头盔、胸挂弹带、泵动霰弹枪；近中距离 7 弹丸散射与泵动上膛动作。
 */
public class ShotgunVillagerEntity extends AbstractInfantryEntity {
    private static final EntityDataAccessor<Boolean> DATA_AIMING =
            SynchedEntityData.defineId(ShotgunVillagerEntity.class, EntityDataSerializers.BOOLEAN);

    private static final RawAnimation IDLE_ANIM = RawAnimation.begin().thenLoop("animation.shotgun_villager.idle");
    private static final RawAnimation WALK_ANIM = RawAnimation.begin().thenLoop("animation.shotgun_villager.walk");
    private static final RawAnimation AIM_ANIM = RawAnimation.begin().thenLoop("animation.shotgun_villager.aim");
    private static final RawAnimation FIRE_PUMP_ANIM = RawAnimation.begin().thenPlay("animation.shotgun_villager.fire_pump");

    private static final int PELLET_COUNT = 7;
    private static final int FIRE_COOLDOWN_TICKS = 52;
    private static final int FIRE_COOLDOWN_JITTER_TICKS = 11;
    private static final int AIM_STARTUP_TICKS = 8;

    private int pumpSoundDelay = -1;
    private int nextFireTick = 0;

    public ShotgunVillagerEntity(EntityType<? extends ShotgunVillagerEntity> entityType, Level level) {
        super(entityType, level);
        this.xpReward = 6;
    }

    public static AttributeSupplier.Builder createAttributes() {
        return PathfinderMob.createMobAttributes()
                .add(Attributes.MAX_HEALTH, 30.0D)
                .add(Attributes.ARMOR, 6.0D)
                .add(Attributes.MOVEMENT_SPEED, 0.31D)
                .add(Attributes.FOLLOW_RANGE, 32.0D);
    }

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder builder) {
        super.defineSynchedData(builder);
        builder.define(DATA_AIMING, false);
    }

    @Override
    public float getFormationForwardOffset() {
        return -1.8F;
    }

    @Override
    protected void registerGoals() {
        this.goalSelector.addGoal(0, new FloatGoal(this));
        this.goalSelector.addGoal(2, new ShotgunCombatGoal(this, 1.12D, 15.0F, 5.5F));
        this.goalSelector.addGoal(3, new SquadCommandGoal(this));
        this.goalSelector.addGoal(5, new WaterAvoidingRandomStrollGoal(this, 0.85D));
        this.goalSelector.addGoal(6, new LookAtPlayerGoal(this, Player.class, 8.0F));
        this.goalSelector.addGoal(7, new RandomLookAroundGoal(this));

        this.targetSelector.addGoal(1, new FactionNearestTargetGoal(
                this,
                32.0D,
                FactionNearestTargetGoal.TargetPreference.LIGHT_INFANTRY
        ));
    }

    @Override
    public void tick() {
        super.tick();
        if (!this.level().isClientSide && this.pumpSoundDelay >= 0) {
            if (this.pumpSoundDelay == 0) {
                this.level().playSound(
                        null,
                        this.getX(),
                        this.getEyeY(),
                        this.getZ(),
                        SoundEvents.DISPENSER_DISPENSE,
                        SoundSource.HOSTILE,
                        0.75F,
                        1.45F
                );
            }
            this.pumpSoundDelay--;
        }
    }

    public boolean fireShotgunAt(LivingEntity target) {
        if (!(this.level() instanceof ServerLevel serverLevel)
                || !CombatFacingGuard.isFacingTarget(this, target, CombatFacingGuard.DEFAULT_RANGED_MAX_ANGLE_DEG)) {
            return false;
        }
        Vec3 eyePos = new Vec3(this.getX(), this.getY() + 1.32D, this.getZ());
        Vec3 targetCenter = target.getBoundingBox().getCenter();
        Vec3 aimDir = targetCenter.subtract(eyePos).normalize();
        Vec3 muzzlePos = eyePos.add(aimDir.scale(0.85D));

        RaycastHelper.fireHitscan(
                serverLevel,
                this,
                muzzlePos,
                aimDir,
                ShellStats.SHOTGUN_PELLET,
                PELLET_COUNT
        );

        serverLevel.playSound(
                null,
                muzzlePos.x,
                muzzlePos.y,
                muzzlePos.z,
                SoundEvents.FIREWORK_ROCKET_LARGE_BLAST,
                SoundSource.HOSTILE,
                1.4F,
                0.78F + this.random.nextFloat() * 0.14F
        );
        serverLevel.playSound(
                null,
                muzzlePos.x,
                muzzlePos.y,
                muzzlePos.z,
                SoundEvents.GENERIC_EXPLODE.value(),
                SoundSource.HOSTILE,
                0.45F,
                1.7F
        );

        this.triggerAnim("action_controller", "fire_pump");
        this.pumpSoundDelay = 8;
        this.nextFireTick = this.tickCount + FIRE_COOLDOWN_TICKS + this.random.nextInt(FIRE_COOLDOWN_JITTER_TICKS);
        return true;
    }

    private boolean isShotReady() {
        return this.tickCount >= this.nextFireTick;
    }

    private void ensureMinFireDelay(int delayTicks) {
        int earliest = this.tickCount + delayTicks;
        if (this.nextFireTick < earliest) {
            this.nextFireTick = earliest;
        }
    }

    public boolean isAiming() {
        return this.entityData.get(DATA_AIMING);
    }

    public void setAiming(boolean aiming) {
        this.entityData.set(DATA_AIMING, aiming);
    }

    @Override
    public void registerControllers(AnimatableManager.ControllerRegistrar controllers) {
        controllers.add(new AnimationController<>(this, "locomotion_controller", 3, state -> {
            if (state.isMoving()) {
                return state.setAndContinue(WALK_ANIM);
            }
            if (this.isAiming()) {
                return state.setAndContinue(AIM_ANIM);
            }
            return state.setAndContinue(IDLE_ANIM);
        }));

        controllers.add(new AnimationController<>(this, "action_controller", 1, state -> PlayState.STOP)
                .triggerableAnim("fire_pump", FIRE_PUMP_ANIM));
    }

    private static class ShotgunCombatGoal extends Goal {
        private final ShotgunVillagerEntity mob;
        private final double moveSpeed;
        private final float engageRangeSqr;
        private final float minRangeSqr;
        private int strafeTicks = 0;
        private boolean strafeLeft = false;

        ShotgunCombatGoal(ShotgunVillagerEntity mob, double moveSpeed, float engageRange, float minRange) {
            this.mob = mob;
            this.moveSpeed = moveSpeed;
            this.engageRangeSqr = engageRange * engageRange;
            this.minRangeSqr = minRange * minRange;
            this.setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK));
        }

        @Override
        public boolean canUse() {
            LivingEntity target = this.mob.getTarget();
            return target != null && target.isAlive();
        }

        @Override
        public void start() {
            this.mob.setAiming(true);
            this.mob.ensureMinFireDelay(AIM_STARTUP_TICKS);
        }

        @Override
        public void stop() {
            this.mob.setAiming(false);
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

            double distSqr = this.mob.distanceToSqr(target);
            boolean canSee = this.mob.getSensing().hasLineOfSight(target);

            CombatFacingGuard.turnBodyTowardTarget(this.mob, target, CombatFacingGuard.DEFAULT_TURN_SPEED_DEG, 35.0F);
            boolean facingTarget = CombatFacingGuard.isFacingTarget(this.mob, target, CombatFacingGuard.DEFAULT_RANGED_MAX_ANGLE_DEG);

            if (canSee && distSqr <= this.engageRangeSqr * 1.35D && !facingTarget) {
                this.mob.getNavigation().stop();
                this.mob.getMoveControl().strafe(0.0F, 0.0F);
            } else if (!canSee || distSqr > this.engageRangeSqr) {
                this.mob.getNavigation().moveTo(target, this.moveSpeed);
                this.mob.getMoveControl().strafe(0.0F, 0.0F);
            } else {
                this.mob.getNavigation().stop();
                this.strafeTicks++;
                if (this.strafeTicks >= 24) {
                    this.strafeTicks = 0;
                    this.strafeLeft = this.mob.getRandom().nextBoolean();
                }
                float forward = distSqr < this.minRangeSqr ? -0.45F : (distSqr > this.engageRangeSqr * 0.65D ? 0.45F : 0.0F);
                float sideways = this.strafeLeft ? 0.42F : -0.42F;
                this.mob.getMoveControl().strafe(forward, sideways);
            }

            if (canSee && facingTarget && distSqr <= this.engageRangeSqr * 1.35D && this.mob.isShotReady()) {
                this.mob.fireShotgunAt(target);
            }
        }
    }
}
