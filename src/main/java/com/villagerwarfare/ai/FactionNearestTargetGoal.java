package com.villagerwarfare.ai;

import com.villagerwarfare.entity.common.Faction;
import com.villagerwarfare.entity.common.IFactionUnit;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.List;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.phys.AABB;
import org.jetbrains.annotations.Nullable;

/**
 * Reusable faction-aware target acquisition goal supporting Emerald, Raider, Red, and Blue teams.
 */
public class FactionNearestTargetGoal extends Goal {
    private final Mob mob;
    private final double range;
    private int scanCooldown = 0;
    @Nullable
    private LivingEntity pendingTarget;

    public FactionNearestTargetGoal(Mob mob, double range) {
        this.mob = mob;
        this.range = range;
        this.setFlags(EnumSet.of(Flag.TARGET));
    }

    @Override
    public boolean canUse() {
        if (this.scanCooldown-- > 0) {
            return false;
        }
        this.scanCooldown = 6;
        this.pendingTarget = this.findNearestHostile();
        return this.pendingTarget != null;
    }

    @Override
    public boolean canContinueToUse() {
        LivingEntity target = this.mob.getTarget();
        return target != null && this.isValidHostile(target);
    }

    @Override
    public void start() {
        this.mob.setTarget(this.pendingTarget);
        super.start();
    }

    @Override
    public void stop() {
        this.pendingTarget = null;
        this.mob.setTarget(null);
    }

    @Nullable
    private LivingEntity findNearestHostile() {
        AABB box = this.mob.getBoundingBox().inflate(this.range, 16.0D, this.range);
        List<LivingEntity> list = this.mob.level().getEntitiesOfClass(LivingEntity.class, box, this::isValidHostile);
        return list.stream()
                .min(Comparator.comparingDouble(this.mob::distanceToSqr))
                .orElse(null);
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
