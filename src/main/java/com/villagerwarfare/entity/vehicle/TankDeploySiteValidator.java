package com.villagerwarfare.entity.vehicle;

import com.villagerwarfare.ai.TurretBarrelObstacleSolver;
import com.villagerwarfare.combat.BallisticsMath;
import com.villagerwarfare.entity.common.IFactionUnit;
import com.villagerwarfare.entity.projectile.ShellStats;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;

/**
 * Balanced-mode rotated 5-pad site & clearance validator for Main Battle Tank siege deployment.
 * Sample points match the exact 15:12 .geo.json deployed kinematics (+L = tank left, +F = tank forward).
 */
public final class TankDeploySiteValidator {
    private static final DustParticleOptions ERROR_DUST = new DustParticleOptions(new Vector3f(1.0F, 0.18F, 0.18F), 1.35F);
    private static final DustParticleOptions OUTLINE_DUST = new DustParticleOptions(new Vector3f(1.0F, 0.65F, 0.12F), 1.05F);

    // Exact deployed ground-contact offsets in blocks (left, forward) from tank center
    private static final double BELLY_ANCHOR_L = 0.00D;
    private static final double BELLY_ANCHOR_F = 2.84D;

    // 4 splayed track pods x 3 points (inner, center, outer)
    private static final double[][][] TRACK_PADS = {
            // fl
            {{2.37D, 2.40D}, {3.03D, 3.31D}, {3.69D, 4.22D}},
            // fr
            {{-2.37D, 2.40D}, {-3.03D, 3.31D}, {-3.69D, 4.22D}},
            // rl
            {{2.31D, -2.35D}, {2.97D, -3.26D}, {3.64D, -4.17D}},
            // rr
            {{-2.31D, -2.35D}, {-2.97D, -3.26D}, {-3.64D, -4.17D}}
    };

    private static final double TURRET_PIVOT_FWD = -4.0D / 16.0D; // turret_yaw pivot Z = +4.0 px (rearward)
    private static final double LATERAL_HALF_WIDTH = 0.65D;
    private static final double ROOF_RADIUS = 1.80D;

    public enum FailureReason {
        AIRBORNE("message.villagerwarfare.mbt.deploy_fail.airborne"),
        LIQUID_BLOCKED("message.villagerwarfare.mbt.deploy_fail.liquid"),
        NO_FOUNDATION("message.villagerwarfare.mbt.deploy_fail.no_foundation"),
        SLOPE_TOO_STEEP("message.villagerwarfare.mbt.deploy_fail.slope"),
        SPACE_BLOCKED("message.villagerwarfare.mbt.deploy_fail.space"),
        LOW_CEILING("message.villagerwarfare.mbt.deploy_fail.ceiling"),
        ENTITY_OVERLAP("message.villagerwarfare.mbt.deploy_fail.entity"),
        FIRE_LINE_BLOCKED("message.villagerwarfare.mbt.deploy_fail.fire_line");

        private final String translationKey;

        FailureReason(String translationKey) {
            this.translationKey = translationKey;
        }

        public String translationKey() {
            return this.translationKey;
        }
    }

    public record ValidationResult(
            boolean valid,
            @Nullable FailureReason failureReason,
            List<BlockPos> problemPositions,
            List<Vec3> outlinePoints
    ) {
        public Component buildFailureMessage() {
            if (this.failureReason == null) {
                return Component.empty();
            }
            return Component.translatable(this.failureReason.translationKey()).withStyle(ChatFormatting.RED);
        }
    }

    /**
     * Evaluates whether {@code tank} can safely deploy at its current position and body yaw.
     *
     * @param targetForFireLine non-null only for AI auto-deploy; when provided, also verifies the siege
     *                          barrel and initial 8-12 block ballistic arc are not blocked by a close wall.
     */
    public static ValidationResult validate(
            MainBattleTankEntity tank,
            float bodyYawDeg,
            @Nullable LivingEntity targetForFireLine
    ) {
        Level level = tank.level();
        Vec3 origin = tank.position();
        Vec3 fwd = Vec3.directionFromRotation(0.0F, bodyYawDeg);
        Vec3 left = new Vec3(fwd.z, 0.0D, -fwd.x);

        List<Vec3> outlinePoints = new ArrayList<>(5);
        Vec3 bellyWorld = toWorld(origin, left, fwd, BELLY_ANCHOR_L, BELLY_ANCHOR_F, 0.0D);
        outlinePoints.add(bellyWorld);
        for (double[][] track : TRACK_PADS) {
            outlinePoints.add(toWorld(origin, left, fwd, track[2][0], track[2][1], 0.0D));
        }

        // 1. Tank self stability & fluid state
        if (!tank.onGround() || Math.abs(tank.getDeltaMovement().y) >= 0.08D) {
            return new ValidationResult(false, FailureReason.AIRBORNE, List.of(tank.blockPosition()), outlinePoints);
        }
        if (tank.isInWaterOrBubble() || tank.isInLava()) {
            return new ValidationResult(false, FailureReason.LIQUID_BLOCKED, List.of(tank.blockPosition()), outlinePoints);
        }

        int floorY = Mth.floor(origin.y - 0.05D);
        Set<BlockPos> liquidProblems = new LinkedHashSet<>();
        Set<BlockPos> foundationProblems = new LinkedHashSet<>();
        int minSupportY = Integer.MAX_VALUE;
        int maxSupportY = Integer.MIN_VALUE;

        // 2a. Central belly anchor pad (1/1 required)
        SupportProbe bellyProbe = probeGroundSupport(level, bellyWorld.x, bellyWorld.z, floorY);
        if (bellyProbe.liquid()) {
            liquidProblems.add(bellyProbe.pos());
        } else if (!bellyProbe.sturdy()) {
            foundationProblems.add(bellyProbe.pos());
        } else {
            minSupportY = Math.min(minSupportY, bellyProbe.supportY());
            maxSupportY = Math.max(maxSupportY, bellyProbe.supportY());
        }

        // 2b. Four splayed track pods (each requires >= 2/3 sturdy hits; any liquid immediately disqualifies)
        for (double[][] track : TRACK_PADS) {
            int hits = 0;
            List<BlockPos> missedThisTrack = new ArrayList<>(3);
            for (double[] pt : track) {
                Vec3 worldPt = toWorld(origin, left, fwd, pt[0], pt[1], 0.0D);
                SupportProbe probe = probeGroundSupport(level, worldPt.x, worldPt.z, floorY);
                if (probe.liquid()) {
                    liquidProblems.add(probe.pos());
                } else if (probe.sturdy()) {
                    hits++;
                    minSupportY = Math.min(minSupportY, probe.supportY());
                    maxSupportY = Math.max(maxSupportY, probe.supportY());
                } else {
                    missedThisTrack.add(probe.pos());
                }
            }
            if (hits < 2) {
                foundationProblems.addAll(missedThisTrack);
            }
        }

        if (!liquidProblems.isEmpty()) {
            return new ValidationResult(false, FailureReason.LIQUID_BLOCKED, new ArrayList<>(liquidProblems), outlinePoints);
        }
        if (!foundationProblems.isEmpty()) {
            return new ValidationResult(false, FailureReason.NO_FOUNDATION, new ArrayList<>(foundationProblems), outlinePoints);
        }
        if (minSupportY != Integer.MAX_VALUE && (maxSupportY - minSupportY) > 1) {
            return new ValidationResult(false, FailureReason.SLOPE_TOO_STEEP, List.of(tank.blockPosition().below()), outlinePoints);
        }

        // 3. Lateral track-pod swing clearance: Y in [tankY + 0.5, tankY + 2.0] at center & outer samples
        Set<BlockPos> spaceProblems = new LinkedHashSet<>();
        for (double[][] track : TRACK_PADS) {
            for (int idx = 1; idx <= 2; idx++) {
                Vec3 pt = toWorld(origin, left, fwd, track[idx][0], track[idx][1], 0.0D);
                AABB checkBox = new AABB(
                        pt.x - LATERAL_HALF_WIDTH, origin.y + 0.50D, pt.z - LATERAL_HALF_WIDTH,
                        pt.x + LATERAL_HALF_WIDTH, origin.y + 2.00D, pt.z + LATERAL_HALF_WIDTH
                );
                collectObstructingBlocks(level, checkBox, liquidProblems, spaceProblems);
            }
        }
        if (!liquidProblems.isEmpty()) {
            return new ValidationResult(false, FailureReason.LIQUID_BLOCKED, new ArrayList<>(liquidProblems), outlinePoints);
        }
        if (!spaceProblems.isEmpty()) {
            return new ValidationResult(false, FailureReason.SPACE_BLOCKED, new ArrayList<>(spaceProblems), outlinePoints);
        }

        // 4. Overhead turret/siege-barrel roof clearance: turret pivot radius 1.8, Y in [tankY + 4.0, tankY + 6.0]
        Vec3 turretPivot = toWorld(origin, left, fwd, 0.0D, TURRET_PIVOT_FWD, 0.0D);
        AABB roofBox = new AABB(
                turretPivot.x - ROOF_RADIUS, origin.y + 4.00D, turretPivot.z - ROOF_RADIUS,
                turretPivot.x + ROOF_RADIUS, origin.y + 6.00D, turretPivot.z + ROOF_RADIUS
        );
        Set<BlockPos> roofProblems = new LinkedHashSet<>();
        collectObstructingBlocks(level, roofBox, liquidProblems, roofProblems);
        if (!roofProblems.isEmpty()) {
            return new ValidationResult(false, FailureReason.LOW_CEILING, new ArrayList<>(roofProblems), outlinePoints);
        }

        // 5. Hard-entity exclusion around the 4 deployed track centers (infantry & players do not block)
        Set<BlockPos> entityProblems = new LinkedHashSet<>();
        for (double[][] track : TRACK_PADS) {
            Vec3 centerPt = toWorld(origin, left, fwd, track[1][0], track[1][1], 0.0D);
            AABB padEntityBox = new AABB(
                    centerPt.x - 0.90D, origin.y + 0.10D, centerPt.z - 0.90D,
                    centerPt.x + 0.90D, origin.y + 2.50D, centerPt.z + 0.90D
            );
            List<Entity> hardEntities = level.getEntities(
                    tank,
                    padEntityBox,
                    e -> e.isAlive()
                            && IFactionUnit.rootEntity(e) != tank
                            && e.canBeCollidedWith()
                            && !e.isPushable()
            );
            for (Entity blocking : hardEntities) {
                entityProblems.add(blocking.blockPosition());
            }
        }
        if (!entityProblems.isEmpty()) {
            return new ValidationResult(false, FailureReason.ENTITY_OVERLAP, new ArrayList<>(entityProblems), outlinePoints);
        }

        // 6. Auto-only firing-line & initial 8-12 block ballistic arc check
        if (targetForFireLine != null) {
            BlockPos blockedFirePos = checkInitialSiegeFireLine(level, tank, bodyYawDeg, targetForFireLine);
            if (blockedFirePos != null) {
                return new ValidationResult(false, FailureReason.FIRE_LINE_BLOCKED, List.of(blockedFirePos), outlinePoints);
            }
        }

        return new ValidationResult(true, null, List.of(), outlinePoints);
    }

    /**
     * Highlights offending blocks in red dust and the 5 deployed ground pads in amber dust to the player.
     */
    public static void sendFailureParticles(ServerLevel level, ServerPlayer player, ValidationResult result) {
        int shown = 0;
        for (BlockPos pos : result.problemPositions()) {
            if (shown++ >= 24) {
                break;
            }
            level.sendParticles(
                    player,
                    ERROR_DUST,
                    true,
                    pos.getX() + 0.5D,
                    pos.getY() + 0.65D,
                    pos.getZ() + 0.5D,
                    5,
                    0.22D,
                    0.22D,
                    0.22D,
                    0.0D
            );
        }
        for (Vec3 pad : result.outlinePoints()) {
            level.sendParticles(
                    player,
                    OUTLINE_DUST,
                    true,
                    pad.x,
                    pad.y + 0.20D,
                    pad.z,
                    3,
                    0.18D,
                    0.08D,
                    0.18D,
                    0.0D
            );
        }
    }

    @Nullable
    private static BlockPos checkInitialSiegeFireLine(
            Level level,
            MainBattleTankEntity tank,
            float bodyYawDeg,
            LivingEntity target
    ) {
        Vec3 targetAim = target.getBoundingBox().getCenter().add(0.0D, target.getBbHeight() * 0.12D, 0.0D);
        Vec3 roughTrunnion = tank.computeSiegePivotAtYaw(bodyYawDeg, tank.yBodyRot);
        BallisticsMath.AimSolution prelim = BallisticsMath.solveParabolicAim(
                roughTrunnion,
                targetAim,
                target.getDeltaMovement(),
                ShellStats.MBT_SIEGE_SHOCK_SHELL.speedOrRange(),
                ShellStats.MBT_SIEGE_SHOCK_SHELL.gravity(),
                ShellStats.MBT_SIEGE_SHOCK_SHELL.drag(),
                MainBattleTankEntity.SIEGE_MIN_PITCH,
                MainBattleTankEntity.SIEGE_MAX_PITCH
        );
        Vec3 trunnion = tank.computeSiegePivotAtYaw(bodyYawDeg, prelim.yawDeg());
        BallisticsMath.AimSolution sol = BallisticsMath.solveParabolicAim(
                trunnion,
                targetAim,
                target.getDeltaMovement(),
                ShellStats.MBT_SIEGE_SHOCK_SHELL.speedOrRange(),
                ShellStats.MBT_SIEGE_SHOCK_SHELL.gravity(),
                ShellStats.MBT_SIEGE_SHOCK_SHELL.drag(),
                MainBattleTankEntity.SIEGE_MIN_PITCH,
                MainBattleTankEntity.SIEGE_MAX_PITCH
        );
        if (!sol.inPitchLimits()) {
            return tank.blockPosition().above(3);
        }
        if (!TurretBarrelObstacleSolver.isBarrelClearFromPivot(
                level,
                tank,
                trunnion,
                sol.yawDeg(),
                sol.pitchDeg(),
                MainBattleTankEntity.SIEGE_BARREL_LENGTH,
                0.30D
        )) {
            Vec3 dir = Vec3.directionFromRotation(sol.pitchDeg(), sol.yawDeg()).normalize();
            return BlockPos.containing(trunnion.add(dir.scale(2.6D)));
        }

        // Simulate initial 4 ticks (~10.8 blocks) of shell trajectory from muzzle to catch close cover walls
        Vec3 dir = Vec3.directionFromRotation(sol.pitchDeg(), sol.yawDeg()).normalize();
        Vec3 pos = trunnion.add(dir.scale(MainBattleTankEntity.SIEGE_BARREL_LENGTH));
        Vec3 vel = dir.scale(ShellStats.MBT_SIEGE_SHOCK_SHELL.speedOrRange());
        double targetDist = trunnion.distanceTo(targetAim);
        double maxCheckDist = Math.min(12.0D, Math.max(0.0D, targetDist - 2.0D));
        double traveled = 0.0D;

        for (int step = 0; step < 5 && traveled < maxCheckDist; step++) {
            Vec3 next = pos.add(vel);
            BlockHitResult clip = level.clip(new ClipContext(
                    pos,
                    next,
                    ClipContext.Block.COLLIDER,
                    ClipContext.Fluid.NONE,
                    CollisionContext.empty()
            ));
            if (clip.getType() != HitResult.Type.MISS) {
                BlockState hitState = level.getBlockState(clip.getBlockPos());
                if (!hitState.is(BlockTags.LEAVES)) {
                    return clip.getBlockPos();
                }
            }
            traveled += pos.distanceTo(next);
            pos = next;
            vel = new Vec3(
                    vel.x * ShellStats.MBT_SIEGE_SHOCK_SHELL.drag(),
                    vel.y * ShellStats.MBT_SIEGE_SHOCK_SHELL.drag() - ShellStats.MBT_SIEGE_SHOCK_SHELL.gravity(),
                    vel.z * ShellStats.MBT_SIEGE_SHOCK_SHELL.drag()
            );
        }
        return null;
    }

    private record SupportProbe(boolean sturdy, boolean liquid, int supportY, BlockPos pos) {
    }

    private static SupportProbe probeGroundSupport(Level level, double worldX, double worldZ, int floorY) {
        int bx = Mth.floor(worldX);
        int bz = Mth.floor(worldZ);

        // Feet-level fluid (e.g. standing right beside shallow water/lava) immediately disqualifies
        BlockPos feetPos = new BlockPos(bx, floorY + 1, bz);
        if (!level.isInWorldBounds(feetPos)) {
            return new SupportProbe(false, false, floorY, feetPos);
        }
        if (!level.getBlockState(feetPos).getFluidState().isEmpty()) {
            return new SupportProbe(false, true, floorY + 1, feetPos);
        }

        // Check floorY first (level ground), then floorY - 1 (1-block downward slope tolerance)
        for (int y = floorY; y >= floorY - 1; y--) {
            BlockPos pos = new BlockPos(bx, y, bz);
            if (!level.isInWorldBounds(pos)) {
                return new SupportProbe(false, false, y, pos);
            }
            BlockState state = level.getBlockState(pos);
            if (!state.getFluidState().isEmpty()) {
                return new SupportProbe(false, true, y, pos);
            }
            if (state.isFaceSturdy(level, pos, Direction.UP)) {
                return new SupportProbe(true, false, y, pos);
            }
        }
        return new SupportProbe(false, false, floorY, new BlockPos(bx, floorY, bz));
    }

    private static void collectObstructingBlocks(
            Level level,
            AABB checkBox,
            Set<BlockPos> liquidOut,
            Set<BlockPos> solidOut
    ) {
        int minX = Mth.floor(checkBox.minX);
        int minY = Mth.floor(checkBox.minY);
        int minZ = Mth.floor(checkBox.minZ);
        int maxX = Mth.floor(checkBox.maxX);
        int maxY = Mth.floor(checkBox.maxY);
        int maxZ = Mth.floor(checkBox.maxZ);

        for (BlockPos pos : BlockPos.betweenClosed(minX, minY, minZ, maxX, maxY, maxZ)) {
            if (!level.isInWorldBounds(pos)) {
                continue;
            }
            BlockState state = level.getBlockState(pos);
            if (!state.getFluidState().isEmpty()) {
                liquidOut.add(pos.immutable());
                continue;
            }
            if (state.isAir() || state.is(BlockTags.LEAVES)) {
                continue;
            }
            VoxelShape shape = state.getCollisionShape(level, pos);
            if (shape.isEmpty()) {
                continue;
            }
            if (shape.bounds().move(pos).intersects(checkBox)) {
                solidOut.add(pos.immutable());
            }
        }
    }

    private static Vec3 toWorld(Vec3 origin, Vec3 left, Vec3 fwd, double leftBlocks, double fwdBlocks, double dy) {
        return new Vec3(
                origin.x + left.x * leftBlocks + fwd.x * fwdBlocks,
                origin.y + dy,
                origin.z + left.z * leftBlocks + fwd.z * fwdBlocks
        );
    }

    private TankDeploySiteValidator() {
    }
}
