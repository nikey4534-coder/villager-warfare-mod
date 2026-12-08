package com.villagerwarfare.ai;

import com.villagerwarfare.combat.UnitTag;
import com.villagerwarfare.combat.UnitTagHelper;
import com.villagerwarfare.entity.common.Faction;
import com.villagerwarfare.entity.common.IFactionUnit;
import java.util.EnumSet;
import java.util.List;
import java.util.function.BiPredicate;
import java.util.function.BooleanSupplier;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.phys.AABB;
import org.jetbrains.annotations.Nullable;

/**
 * Reusable faction-aware target acquisition goal supporting Emerald, Raider, Red, and Blue teams,
 * with optional light-infantry prioritization that avoids structures when active mobile hostiles exist.
 */
public class FactionNearestTargetGoal extends Goal {
    public enum TargetPreference {
        BALANCED,
        LIGHT_INFANTRY
    }

    private final Mob mob;
    private final double range;
    private final TargetPreference preference;
    private final int retargetIntervalTicks;
    @Nullable
    private final BooleanSupplier shouldRetarget;
    @Nullable
    private final BiPredicate<LivingEntity, LivingEntity> acceptRetarget;
    private int scanCooldown = 0;
    private int fallbackReevalTicks = 0;
    private long lastRetargetGameTime = Long.MIN_VALUE;
    @Nullable
    private LivingEntity pendingTarget;

    public FactionNearestTargetGoal(Mob mob, double range) {
        this(mob, range, TargetPreference.BALANCED);
    }

    public FactionNearestTargetGoal(Mob mob, double range, TargetPreference preference) {
        this(mob, range, preference, 0, null, null);
    }

    public FactionNearestTargetGoal(
            Mob mob,
            double range,
            TargetPreference preference,
            int retargetIntervalTicks,
            @Nullable BooleanSupplier shouldRetarget,
            @Nullable BiPredicate<LivingEntity, LivingEntity> acceptRetarget
    ) {
        this.mob = mob;
        this.range = range;
        this.preference = preference;
        this.retargetIntervalTicks = Math.max(0, retargetIntervalTicks);
        this.shouldRetarget = shouldRetarget;
        this.acceptRetarget = acceptRetarget;
        this.setFlags(EnumSet.of(Flag.TARGET));
    }

    @Override
    public boolean canUse() {
        if (this.scanCooldown-- > 0) {
            return false;
        }
        this.scanCooldown = 6;
        this.pendingTarget = this.findBestHostile();
        return this.pendingTarget != null;
    }

    @Override
    public boolean canContinueToUse() {
        LivingEntity target = this.mob.getTarget();
        if (target == null || !this.isValidHostile(target)) {
            return false;
        }
        if (this.preference == TargetPreference.LIGHT_INFANTRY
                && (UnitTagHelper.isStructure(target) || UnitTagHelper.isAir(target))) {
            if (++this.fallbackReevalTicks >= 15) {
                this.fallbackReevalTicks = 0;
                LivingEntity better = this.findBestHostile();
                if (better != null && better != target && !UnitTagHelper.isStructure(better) && !UnitTagHelper.isAir(better)) {
                    this.mob.setTarget(better);
                }
            }
        } else {
            this.fallbackReevalTicks = 0;
        }
        if (this.retargetIntervalTicks > 0
                && (this.shouldRetarget == null || this.shouldRetarget.getAsBoolean())) {
            long now = this.mob.level().getGameTime();
            if (this.lastRetargetGameTime == Long.MIN_VALUE) {
                this.lastRetargetGameTime = now;
            } else if (now - this.lastRetargetGameTime >= this.retargetIntervalTicks) {
                this.lastRetargetGameTime = now;
                LivingEntity refreshed = this.findBestHostile();
                if (refreshed != null
                        && refreshed != target
                        && (this.acceptRetarget == null || this.acceptRetarget.test(target, refreshed))) {
                    this.mob.setTarget(refreshed);
                }
            }
        }
        return true;
    }

    @Override
    public void start() {
        this.mob.setTarget(this.pendingTarget);
        this.fallbackReevalTicks = 0;
        this.lastRetargetGameTime = this.mob.level().getGameTime();
        super.start();
    }

    @Override
    public void stop() {
        this.pendingTarget = null;
        this.fallbackReevalTicks = 0;
        this.lastRetargetGameTime = Long.MIN_VALUE;
        if (this.retargetIntervalTicks > 0) {
            this.scanCooldown = 0;
        }
        this.mob.setTarget(null);
    }

    @Nullable
    private LivingEntity findBestHostile() {
        AABB box = this.mob.getBoundingBox().inflate(this.range, 16.0D, this.range);
        List<LivingEntity> list = this.mob.level().getEntitiesOfClass(LivingEntity.class, box, this::isValidHostile);
        if (list.isEmpty()) {
            return null;
        }
        if (this.preference == TargetPreference.BALANCED) {
            LivingEntity nearest = null;
            double minD2 = Double.MAX_VALUE;
            for (LivingEntity c : list) {
                double d2 = this.mob.distanceToSqr(c);
                if (d2 < minD2) {
                    minD2 = d2;
                    nearest = c;
                }
            }
            return nearest;
        }

        LivingEntity best = null;
        double bestScore = -Double.MAX_VALUE;
        for (LivingEntity c : list) {
            double dist = Math.sqrt(this.mob.distanceToSqr(c));
            double score = 50.0D - dist * 1.4D;
            if (UnitTagHelper.isStructure(c)) {
                score -= 200.0D;
            } else if (UnitTagHelper.isAir(c)) {
                score -= 120.0D;
            } else {
                if (UnitTagHelper.isLight(c)) {
                    score += 40.0D;
                }
                if (UnitTagHelper.hasTag(c, UnitTag.INFANTRY)) {
                    score += 25.0D;
                }
                if (UnitTagHelper.hasTag(c, UnitTag.ARMORED)) {
                    score -= 15.0D;
                }
            }
            if (score > bestScore) {
                bestScore = score;
                best = c;
            }
        }
        return best;
    }

    private boolean isValidHostile(LivingEntity candidate) {
        if (candidate == this.mob || !candidate.isAlive() || candidate.isSpectator()) {
            return false;
        }
        if (this.mob.distanceToSqr(candidate) > this.range * this.range) {
            return false;
        }
        Faction mine = IFactionUnit.resolveFaction(this.mob);
        Faction theirs = IFactionUnit.resolveFaction(candidate);
        if (!mine.isHostileTo(theirs)) {
            return false;
        }
        return this.mob.getSensing().hasLineOfSight(candidate);
    }
}
