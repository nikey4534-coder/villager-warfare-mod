package com.villagerwarfare.campaign;

import com.villagerwarfare.combat.BallisticsMath;
import java.util.EnumSet;
import net.minecraft.core.component.DataComponents;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.entity.monster.Pillager;
import net.minecraft.world.entity.projectile.AbstractArrow;
import net.minecraft.world.entity.projectile.Arrow;
import net.minecraft.world.entity.projectile.ProjectileUtil;
import net.minecraft.world.item.CrossbowItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.ChargedProjectiles;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/**
 * Custom ranged crossbow combat goal for campaign Pillagers.
 * Fixes vanilla's 8-block firing radius, slow 1.6F velocity, hardcoded 0.2*d drop compensation,
 * and suicidal stepping off elevated perches. Uses {@link BallisticsMath} for drag/gravity-aware
 * aiming and spawns high-velocity, non-pickup arrows inheriting weapon enchantments (e.g. Piercing).
 */
public final class CampaignCrossbowAttackGoal extends Goal {
    private static final double ARROW_GRAVITY = 0.05D;
    private static final double ARROW_DRAG = 0.99D;
    private static final double TARGET_LEAD_FACTOR = 0.55D;
    private static final int REPATH_INTERVAL_TICKS = 16;
    private static final int MIN_SEE_TICKS = 4;
    private static final float MULTISHOT_SPREAD_DEG = 9.0F;
    private static final double ANCHOR_RETURN_DIST_SQR = 2.25D;

    private enum CrossbowState {
        UNCHARGED,
        CHARGING,
        CHARGED,
        READY_TO_ATTACK
    }

    private final Pillager mob;
    private final double speedModifier;
    private final float attackRadiusSqr;
    private final boolean holdPosition;
    @Nullable
    private final Vec3 anchorPos;
    private final float boltVelocity;
    private final double boltBaseDamage;
    private final float inaccuracy;
    private final int minCooldownTicks;
    private final int maxCooldownTicks;
    private final boolean multishot;

    private CrossbowState state = CrossbowState.UNCHARGED;
    private int seeTicks = 0;
    private int readyTick = 0;
    private int nextRepathTick = 0;

    public CampaignCrossbowAttackGoal(
            Pillager mob,
            double speedModifier,
            float attackRadius,
            boolean holdPosition,
            @Nullable Vec3 anchorPos,
            float boltVelocity,
            double boltBaseDamage,
            float inaccuracy,
            int minCooldownTicks,
            int maxCooldownTicks,
            boolean multishot
    ) {
        this.mob = mob;
        this.speedModifier = speedModifier;
        this.attackRadiusSqr = attackRadius * attackRadius;
        this.holdPosition = holdPosition;
        this.anchorPos = anchorPos;
        this.boltVelocity = boltVelocity;
        this.boltBaseDamage = boltBaseDamage;
        this.inaccuracy = inaccuracy;
        this.minCooldownTicks = Math.max(2, minCooldownTicks);
        this.maxCooldownTicks = Math.max(this.minCooldownTicks, maxCooldownTicks);
        this.multishot = multishot;
        this.setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK));
    }

    @Override
    public boolean canUse() {
        return hasValidTarget() && isHoldingCrossbow();
    }

    @Override
    public boolean canContinueToUse() {
        return hasValidTarget() && isHoldingCrossbow();
    }

    @Override
    public boolean requiresUpdateEveryTick() {
        return true;
    }

    @Override
    public void start() {
        this.seeTicks = 0;
        this.readyTick = this.mob.tickCount;
        this.nextRepathTick = this.mob.tickCount;
        this.mob.setAggressive(true);
    }

    @Override
    public void stop() {
        this.mob.setAggressive(false);
        this.mob.getNavigation().stop();
        this.seeTicks = 0;
        this.state = CrossbowState.UNCHARGED;
        if (this.mob.isUsingItem()) {
            this.mob.stopUsingItem();
            this.mob.setChargingCrossbow(false);
            this.mob.getUseItem().set(DataComponents.CHARGED_PROJECTILES, ChargedProjectiles.EMPTY);
        }
    }

    @Override
    public void tick() {
        LivingEntity target = this.mob.getTarget();
        if (target == null || !target.isAlive()) {
            return;
        }

        boolean canSee = this.mob.getSensing().hasLineOfSight(target);
        if (canSee) {
            this.seeTicks = Math.max(1, this.seeTicks + 1);
        } else {
            this.seeTicks = Math.min(0, this.seeTicks - 1);
        }

        double distSqr = this.mob.distanceToSqr(target);
        boolean inFireRange = distSqr <= this.attackRadiusSqr && this.seeTicks >= MIN_SEE_TICKS;
        int now = this.mob.tickCount;

        if (this.holdPosition) {
            maintainAnchorPosition(now);
        } else {
            boolean shouldAdvance = !inFireRange && this.state != CrossbowState.CHARGED;
            if (shouldAdvance) {
                if (now >= this.nextRepathTick) {
                    double moveSpeed = this.state == CrossbowState.CHARGING
                            ? this.speedModifier * 0.55D
                            : this.speedModifier;
                    this.mob.getNavigation().moveTo(target, moveSpeed);
                    this.nextRepathTick = now + REPATH_INTERVAL_TICKS;
                }
            } else {
                this.nextRepathTick = now;
                this.mob.getNavigation().stop();
            }
        }

        this.mob.getLookControl().setLookAt(target, 35.0F, 45.0F);
        tickCrossbowCycle(target, canSee, inFireRange, now);
    }

    private void maintainAnchorPosition(int now) {
        if (this.anchorPos == null) {
            this.mob.getNavigation().stop();
            return;
        }
        double dy = Math.abs(this.mob.getY() - this.anchorPos.y);
        double dx = this.mob.getX() - this.anchorPos.x;
        double dz = this.mob.getZ() - this.anchorPos.z;
        double horizSqr = dx * dx + dz * dz;
        if (dy <= 1.2D && horizSqr > ANCHOR_RETURN_DIST_SQR) {
            if (now >= this.nextRepathTick) {
                this.mob.getNavigation().moveTo(this.anchorPos.x, this.anchorPos.y, this.anchorPos.z, 0.9D);
                this.nextRepathTick = now + REPATH_INTERVAL_TICKS;
            }
        } else {
            this.mob.getNavigation().stop();
        }
    }

    private void tickCrossbowCycle(LivingEntity target, boolean canSee, boolean inFireRange, int now) {
        if (this.state == CrossbowState.UNCHARGED) {
            if (inFireRange) {
                InteractionHand hand = ProjectileUtil.getWeaponHoldingHand(
                        this.mob,
                        item -> item instanceof CrossbowItem
                );
                this.mob.startUsingItem(hand);
                this.mob.setChargingCrossbow(true);
                this.state = CrossbowState.CHARGING;
            }
            return;
        }

        if (this.state == CrossbowState.CHARGING) {
            if (!this.mob.isUsingItem()) {
                this.state = CrossbowState.UNCHARGED;
                this.mob.setChargingCrossbow(false);
                return;
            }
            ItemStack useItem = this.mob.getUseItem();
            if (this.mob.getTicksUsingItem() >= CrossbowItem.getChargeDuration(useItem, this.mob)) {
                this.mob.releaseUsingItem();
                this.mob.setChargingCrossbow(false);
                int jitter = this.maxCooldownTicks > this.minCooldownTicks
                        ? this.mob.getRandom().nextInt(this.maxCooldownTicks - this.minCooldownTicks + 1)
                        : 0;
                this.readyTick = now + this.minCooldownTicks + jitter;
                this.state = CrossbowState.CHARGED;
            }
            return;
        }

        if (this.state == CrossbowState.CHARGED) {
            if (now >= this.readyTick) {
                this.state = CrossbowState.READY_TO_ATTACK;
            }
            return;
        }

        if (this.state == CrossbowState.READY_TO_ATTACK && canSee) {
            fireVolleyAt(target);
            this.state = CrossbowState.UNCHARGED;
        }
    }

    private void fireVolleyAt(LivingEntity target) {
        if (!(this.mob.level() instanceof ServerLevel serverLevel)) {
            return;
        }
        InteractionHand hand = ProjectileUtil.getWeaponHoldingHand(
                this.mob,
                item -> item instanceof CrossbowItem
        );
        ItemStack weapon = this.mob.getItemInHand(hand);
        weapon.set(DataComponents.CHARGED_PROJECTILES, ChargedProjectiles.EMPTY);

        Vec3 origin = new Vec3(this.mob.getX(), this.mob.getEyeY() - 0.1D, this.mob.getZ());
        Vec3 targetAim = new Vec3(target.getX(), target.getY(0.55D), target.getZ());
        Vec3 leadVel = target.getDeltaMovement().scale(TARGET_LEAD_FACTOR);

        BallisticsMath.AimSolution solution = BallisticsMath.solveParabolicAim(
                origin,
                targetAim,
                leadVel,
                this.boltVelocity,
                ARROW_GRAVITY,
                ARROW_DRAG,
                -55.0F,
                60.0F
        );

        float[] yawOffsets = this.multishot
                ? new float[] {-MULTISHOT_SPREAD_DEG, 0.0F, MULTISHOT_SPREAD_DEG}
                : new float[] {0.0F};

        for (int i = 0; i < yawOffsets.length; i++) {
            float yaw = Mth.wrapDegrees(solution.yawDeg() + yawOffsets[i]);
            Vec3 dir = Vec3.directionFromRotation(solution.pitchDeg(), yaw);
            Arrow arrow = new Arrow(serverLevel, this.mob, new ItemStack(Items.ARROW), weapon);
            arrow.setPos(origin.x, origin.y, origin.z);
            arrow.setBaseDamage(this.boltBaseDamage);
            arrow.setSoundEvent(SoundEvents.CROSSBOW_HIT);
            arrow.pickup = AbstractArrow.Pickup.DISALLOWED;
            arrow.shoot(dir.x, dir.y, dir.z, this.boltVelocity, this.inaccuracy);
            serverLevel.addFreshEntity(arrow);
        }

        serverLevel.playSound(
                null,
                origin.x,
                origin.y,
                origin.z,
                SoundEvents.CROSSBOW_SHOOT,
                this.mob.getSoundSource(),
                1.0F,
                0.92F + this.mob.getRandom().nextFloat() * 0.16F
        );
        this.mob.onCrossbowAttackPerformed();
    }

    private boolean hasValidTarget() {
        LivingEntity target = this.mob.getTarget();
        return target != null && target.isAlive() && !target.isSpectator();
    }

    private boolean isHoldingCrossbow() {
        return this.mob.isHolding(stack -> stack.getItem() instanceof CrossbowItem);
    }
}
