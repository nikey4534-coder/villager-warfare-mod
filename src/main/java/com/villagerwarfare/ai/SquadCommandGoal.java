package com.villagerwarfare.ai;

import com.villagerwarfare.entity.common.SquadOrderMode;
import com.villagerwarfare.entity.infantry.AbstractInfantryEntity;
import com.villagerwarfare.entity.infantry.ShieldVillagerEntity;
import java.util.EnumSet;
import java.util.Objects;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.entity.ai.util.DefaultRandomPos;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.pathfinder.PathType;
import net.minecraft.world.level.pathfinder.WalkNodeEvaluator;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/**
 * Executes Tactical Baton squad orders for commanded infantry:
 * <ul>
 *   <li>{@link PriorityBand#MOVE_TO}: Highest-priority advance command (preempts combat and idle goals)
 *       that marches directly to the designated waypoint and clears upon arrival so combat resumes at
 *       the new position.</li>
 *   <li>{@link PriorityBand#FOLLOW}: Secondary formation-follow order when no active combat target exists.</li>
 * </ul>
 *
 * <p>All periodic repath and stuck timers use {@link AbstractInfantryEntity#tickCount} timestamps
 * (never per-call counters) so cadence stays accurate at the default 10 Hz goal update rate (AGENTS.md §6).
 */
public class SquadCommandGoal extends Goal {
    public enum PriorityBand {
        MOVE_TO,
        FOLLOW
    }

    private static final int REPATH_INTERVAL_TICKS = 8;
    private static final int UNREACHABLE_TIMEOUT_TICKS = 140; // 7.0s zero-progress safety release
    private static final double FOLLOW_LATERAL_SPACING = 1.15D;
    private static final double FOLLOW_STOP_DIST_SQR = 3.2D * 3.2D;
    private static final double FOLLOW_SPEED = 1.18D;
    private static final double TELEPORT_DISTANCE_SQR = 42.0D * 42.0D;
    private static final int TELEPORT_RADIUS = 3;
    private static final int TELEPORT_RANDOM_ATTEMPTS = 16;

    private static final double MOVE_TO_SPREAD = 0.9D;
    private static final double MOVE_TO_STOP_DIST_SQR = 3.0D * 3.0D;
    private static final double MOVE_TO_SPEED = 1.25D;

    private final AbstractInfantryEntity mob;
    private final PriorityBand band;
    private int nextRepathTick = 0;
    private SquadOrderMode lastOrderMode = SquadOrderMode.NONE;
    @Nullable
    private BlockPos lastOrderPos;
    private Vec3 stuckAnchorPos = Vec3.ZERO;
    private int stuckSinceTick = 0;

    public SquadCommandGoal(AbstractInfantryEntity mob, PriorityBand band) {
        this.mob = mob;
        this.band = band;
        // Only claim Flag.MOVE so combat fire-control goals retain Flag.LOOK and shoot on the move
        this.setFlags(EnumSet.of(Flag.MOVE));
    }

    @Override
    public boolean canUse() {
        SquadOrderMode mode = this.mob.getSquadOrderMode();
        if (this.band == PriorityBand.MOVE_TO) {
            // Highest-priority tactical advance: intentionally overrides active combat targets
            return mode == SquadOrderMode.MOVE_TO && this.mob.getSquadOrderPos() != null;
        }
        LivingEntity target = this.mob.getTarget();
        if (target != null && target.isAlive()) {
            return false;
        }
        return mode == SquadOrderMode.FOLLOW && this.resolveCommander() != null;
    }

    @Override
    public boolean canContinueToUse() {
        return this.canUse();
    }

    @Override
    public void start() {
        this.nextRepathTick = 0;
        this.lastOrderMode = this.mob.getSquadOrderMode();
        this.lastOrderPos = this.mob.getSquadOrderPos();
        this.stuckAnchorPos = this.mob.position();
        this.stuckSinceTick = this.mob.tickCount;
        this.mob.getMoveControl().strafe(0.0F, 0.0F);
    }

    @Override
    public void stop() {
        this.mob.getNavigation().stop();
        this.mob.getMoveControl().strafe(0.0F, 0.0F);
        this.lastOrderMode = SquadOrderMode.NONE;
        this.lastOrderPos = null;
    }

    @Override
    public void tick() {
        SquadOrderMode mode = this.mob.getSquadOrderMode();
        BlockPos orderPos = this.mob.getSquadOrderPos();
        boolean orderChanged = mode != this.lastOrderMode || !Objects.equals(orderPos, this.lastOrderPos);
        this.lastOrderMode = mode;
        this.lastOrderPos = orderPos;

        int now = this.mob.tickCount;
        if (orderChanged) {
            this.stuckAnchorPos = this.mob.position();
            this.stuckSinceTick = now;
        }
        boolean repathDue = orderChanged || now >= this.nextRepathTick;

        if (this.band == PriorityBand.MOVE_TO && mode == SquadOrderMode.MOVE_TO && orderPos != null) {
            this.tickMoveTo(orderPos, now, repathDue);
        } else if (this.band == PriorityBand.FOLLOW && mode == SquadOrderMode.FOLLOW) {
            this.tickFollow(now, repathDue);
        }
    }

    private void tickFollow(int now, boolean repathDue) {
        Player commander = this.resolveCommander();
        if (commander == null) {
            return;
        }

        double distToCommanderSqr = this.mob.distanceToSqr(commander);
        if (distToCommanderSqr > TELEPORT_DISTANCE_SQR
                && commander.onGround()
                && this.mob.getTarget() == null
                && !this.mob.isPassenger()
                && !this.mob.isLeashed()) {
            if (repathDue) {
                if (this.tryTeleportNearCommander(commander)) {
                    this.nextRepathTick = now + REPATH_INTERVAL_TICKS;
                    return;
                }
            }
        }

        Vec3 forward = Vec3.directionFromRotation(0.0F, commander.getYRot());
        Vec3 right = new Vec3(-forward.z, 0.0D, forward.x);
        double lateralOffset = (Math.floorMod(this.mob.getId(), 5) - 2) * FOLLOW_LATERAL_SPACING;
        double forwardOffset = this.mob.getFormationForwardOffset();
        Vec3 desired = commander.position()
                .add(forward.scale(forwardOffset))
                .add(right.scale(lateralOffset));

        if (this.mob.distanceToSqr(desired) > FOLLOW_STOP_DIST_SQR) {
            if (repathDue) {
                boolean started = this.mob.getNavigation().moveTo(desired.x, desired.y, desired.z, FOLLOW_SPEED);
                if (!started) {
                    started = this.mob.getNavigation().moveTo(commander, FOLLOW_SPEED);
                }
                if (!started) {
                    Vec3 step = DefaultRandomPos.getPosTowards(this.mob, 16, 7, commander.position(), Math.PI / 2.0D);
                    if (step != null) {
                        this.mob.getNavigation().moveTo(step.x, step.y, step.z, FOLLOW_SPEED);
                    }
                }
                this.nextRepathTick = now + REPATH_INTERVAL_TICKS;
            }
        } else if (!this.mob.getNavigation().isDone()) {
            this.mob.getNavigation().stop();
        }
    }

    private void tickMoveTo(BlockPos orderPos, int now, boolean repathDue) {
        if (this.mob instanceof ShieldVillagerEntity shield && shield.isDroppingShield()) {
            this.mob.getNavigation().stop();
            this.mob.getMoveControl().strafe(0.0F, 0.0F);
            this.stuckSinceTick = now;
            return;
        }

        this.mob.getMoveControl().strafe(0.0F, 0.0F);

        int id = this.mob.getId();
        double spreadX = (Math.floorMod(id, 5) - 2) * MOVE_TO_SPREAD;
        double spreadZ = (Math.floorMod(id / 5, 3) - 1) * MOVE_TO_SPREAD;
        double centerX = orderPos.getX() + 0.5D;
        double centerY = orderPos.getY();
        double centerZ = orderPos.getZ() + 0.5D;
        double targetX = centerX + spreadX;
        double targetZ = centerZ + spreadZ;

        // Arrival check: once reached, release MOVE_TO so combat AI immediately engages from the new position
        if (this.mob.distanceToSqr(targetX, centerY, targetZ) <= MOVE_TO_STOP_DIST_SQR
                || this.mob.distanceToSqr(centerX, centerY, centerZ) <= MOVE_TO_STOP_DIST_SQR) {
            this.mob.clearSquadOrder();
            this.mob.getNavigation().stop();
            return;
        }

        // Unreachable destination safety release so soldiers never stall forever on blocked cliffs/islands
        if (this.mob.position().distanceToSqr(this.stuckAnchorPos) >= 0.25D) {
            this.stuckAnchorPos = this.mob.position();
            this.stuckSinceTick = now;
        } else if (now - this.stuckSinceTick >= UNREACHABLE_TIMEOUT_TICKS) {
            this.mob.clearSquadOrder();
            this.mob.getNavigation().stop();
            return;
        }

        // Only look at waypoint when no live combat target is present so combat aiming keeps Flag.LOOK
        LivingEntity combatTarget = this.mob.getTarget();
        if (combatTarget == null || !combatTarget.isAlive() || combatTarget.isSpectator()) {
            this.mob.getLookControl().setLookAt(targetX, centerY + 1.0D, targetZ, 35.0F, 35.0F);
        }

        if (repathDue || this.mob.getNavigation().isDone()) {
            boolean started = this.mob.getNavigation().moveTo(targetX, centerY, targetZ, MOVE_TO_SPEED);
            if (!started) {
                started = this.mob.getNavigation().moveTo(centerX, centerY, centerZ, MOVE_TO_SPEED);
            }
            if (!started) {
                Vec3 step = DefaultRandomPos.getPosTowards(
                        this.mob,
                        16,
                        7,
                        Vec3.atBottomCenterOf(orderPos),
                        Math.PI / 2.0D
                );
                if (step != null) {
                    this.mob.getNavigation().moveTo(step.x, step.y, step.z, MOVE_TO_SPEED);
                }
            }
            this.nextRepathTick = now + REPATH_INTERVAL_TICKS;
        }
    }

    @Nullable
    private Player resolveCommander() {
        UUID commanderUuid = this.mob.getCommanderUuid();
        if (commanderUuid == null || !(this.mob.level() instanceof ServerLevel serverLevel)) {
            return null;
        }
        Player commander = serverLevel.getPlayerByUUID(commanderUuid);
        if (commander == null || !commander.isAlive() || commander.isSpectator() || commander.level() != serverLevel) {
            return null;
        }
        return commander;
    }

    private boolean tryTeleportNearCommander(Player commander) {
        BlockPos center = commander.blockPosition();
        int span = TELEPORT_RADIUS * 2 + 1;
        for (int attempt = 0; attempt < TELEPORT_RANDOM_ATTEMPTS; attempt++) {
            int dx = this.mob.getRandom().nextInt(span) - TELEPORT_RADIUS;
            int dy = this.mob.getRandom().nextInt(3) - 1;
            int dz = this.mob.getRandom().nextInt(span) - TELEPORT_RADIUS;
            if (dx == 0 && dz == 0) {
                continue;
            }
            BlockPos candidate = center.offset(dx, dy, dz);
            if (this.canTeleportTo(candidate)) {
                this.teleportTo(candidate, commander.getYRot());
                return true;
            }
        }

        int[] dyOrder = {0, 1, -1};
        for (int dy : dyOrder) {
            for (int dx = -TELEPORT_RADIUS; dx <= TELEPORT_RADIUS; dx++) {
                for (int dz = -TELEPORT_RADIUS; dz <= TELEPORT_RADIUS; dz++) {
                    BlockPos candidate = center.offset(dx, dy, dz);
                    if (this.canTeleportTo(candidate)) {
                        this.teleportTo(candidate, commander.getYRot());
                        return true;
                    }
                }
            }
        }
        return false;
    }

    private void teleportTo(BlockPos pos, float yaw) {
        this.mob.moveTo(pos.getX() + 0.5D, pos.getY(), pos.getZ() + 0.5D, yaw, this.mob.getXRot());
        this.mob.getNavigation().stop();
    }

    private boolean canTeleportTo(BlockPos pos) {
        Level level = this.mob.level();
        if (!level.isLoaded(pos)) {
            return false;
        }
        PathType pathType = WalkNodeEvaluator.getPathTypeStatic(this.mob, pos);
        if (pathType != PathType.WALKABLE) {
            return false;
        }
        BlockState below = level.getBlockState(pos.below());
        if (below.getBlock() instanceof LeavesBlock) {
            return false;
        }
        double dx = pos.getX() + 0.5D - this.mob.getX();
        double dy = pos.getY() - this.mob.getY();
        double dz = pos.getZ() + 0.5D - this.mob.getZ();
        return level.noCollision(this.mob, this.mob.getBoundingBox().move(dx, dy, dz));
    }
}
