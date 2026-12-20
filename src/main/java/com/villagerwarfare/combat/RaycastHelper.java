package com.villagerwarfare.combat;

import com.villagerwarfare.campaign.CampaignMissionManager;
import com.villagerwarfare.config.ModServerConfig;
import com.villagerwarfare.entity.common.IFactionUnit;
import com.villagerwarfare.entity.projectile.ShellStats;
import com.villagerwarfare.network.S2CTracerPayload;
import com.villagerwarfare.registry.ModDamageTypes;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.function.Predicate;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.entity.PartEntity;
import net.neoforged.neoforge.network.PacketDistributor;
import org.jetbrains.annotations.Nullable;

/**
 * Continuous raycast helper with anti-tunneling, multipart PartEntity root deduplication,
 * faction friendly-fire filtering, and lightweight S2C tracer broadcast.
 */
public final class RaycastHelper {
    public enum HitKind {
        MISS((byte) 0),
        BLOCK((byte) 1),
        ENTITY((byte) 2);

        public final byte code;

        HitKind(byte code) {
            this.code = code;
        }
    }

    public record RayHitResult(
            HitKind kind,
            Vec3 hitPos,
            @Nullable Entity hitEntity,
            @Nullable Entity rootEntity,
            @Nullable BlockHitResult blockHit
    ) {
        public static RayHitResult miss(Vec3 end) {
            return new RayHitResult(HitKind.MISS, end, null, null, null);
        }
    }

    public static boolean canHit(@Nullable Entity shooter, Entity candidate) {
        if (candidate.isSpectator() || !candidate.isAlive() || !candidate.isPickable()) {
            return false;
        }
        Entity rootTarget = IFactionUnit.rootEntity(candidate);
        if (shooter != null) {
            Entity rootShooter = IFactionUnit.rootEntity(shooter);
            if (rootTarget == rootShooter) {
                return false;
            }
            if (rootShooter.getRootVehicle() == rootTarget.getRootVehicle()
                    && (rootShooter.isPassengerOfSameVehicle(rootTarget)
                    || rootShooter.getVehicle() == rootTarget
                    || rootTarget.getVehicle() == rootShooter)) {
                return false;
            }
            if (!ModServerConfig.ALLOW_FRIENDLY_FIRE.get() && IFactionUnit.areAllied(rootShooter, rootTarget)) {
                return false;
            }
        }
        return true;
    }

    public static RayHitResult raycastStep(
            Level level,
            Vec3 start,
            Vec3 end,
            Predicate<Entity> entityFilter,
            @Nullable Set<Integer> ignoredRootIds,
            double hitboxInflation
    ) {
        BlockHitResult blockHit = level.clip(new ClipContext(
                start,
                end,
                ClipContext.Block.COLLIDER,
                ClipContext.Fluid.NONE,
                net.minecraft.world.phys.shapes.CollisionContext.empty()
        ));

        Vec3 searchEnd = blockHit.getType() != HitResult.Type.MISS ? blockHit.getLocation() : end;
        double closestDistSqr = start.distanceToSqr(searchEnd);
        Entity closestHitEntity = null;
        Entity closestRootEntity = null;
        Vec3 closestHitPos = searchEnd;

        AABB searchBox = new AABB(start, searchEnd).inflate(1.0D + hitboxInflation);
        List<Entity> candidates = level.getEntities((Entity) null, searchBox, entityFilter);

        for (Entity candidate : candidates) {
            Entity root = IFactionUnit.rootEntity(candidate);
            if (ignoredRootIds != null && ignoredRootIds.contains(root.getId())) {
                continue;
            }

            if (candidate.isMultipartEntity() && candidate.getParts() != null) {
                for (PartEntity<?> part : candidate.getParts()) {
                    if (part == null || !part.isPickable()) {
                        continue;
                    }
                    AABB partBox = part.getBoundingBox().inflate(hitboxInflation);
                    Optional<Vec3> hitOpt = partBox.clip(start, searchEnd);
                    if (hitOpt.isPresent()) {
                        double distSqr = start.distanceToSqr(hitOpt.get());
                        if (distSqr < closestDistSqr) {
                            closestDistSqr = distSqr;
                            closestHitEntity = part;
                            closestRootEntity = root;
                            closestHitPos = hitOpt.get();
                        }
                    } else if (partBox.contains(start)) {
                        closestDistSqr = 0.0D;
                        closestHitEntity = part;
                        closestRootEntity = root;
                        closestHitPos = start;
                    }
                }
            } else {
                AABB box = candidate.getBoundingBox().inflate(hitboxInflation);
                Optional<Vec3> hitOpt = box.clip(start, searchEnd);
                if (hitOpt.isPresent()) {
                    double distSqr = start.distanceToSqr(hitOpt.get());
                    if (distSqr < closestDistSqr) {
                        closestDistSqr = distSqr;
                        closestHitEntity = candidate;
                        closestRootEntity = root;
                        closestHitPos = hitOpt.get();
                    }
                } else if (box.contains(start)) {
                    closestDistSqr = 0.0D;
                    closestHitEntity = candidate;
                    closestRootEntity = root;
                    closestHitPos = start;
                }
            }
        }

        if (closestHitEntity != null) {
            return new RayHitResult(HitKind.ENTITY, closestHitPos, closestHitEntity, closestRootEntity, null);
        }
        if (blockHit.getType() != HitResult.Type.MISS) {
            return new RayHitResult(HitKind.BLOCK, blockHit.getLocation(), null, null, blockHit);
        }
        return RayHitResult.miss(end);
    }

    public static void fireHitscan(
            ServerLevel level,
            LivingEntity shooter,
            Vec3 muzzlePos,
            Vec3 baseDirection,
            ShellStats stats,
            int pelletCount
    ) {
        fireHitscan(level, shooter, muzzlePos, baseDirection, stats, pelletCount, true);
    }

    public static void fireHitscan(
            ServerLevel level,
            LivingEntity shooter,
            Vec3 muzzlePos,
            Vec3 baseDirection,
            ShellStats stats,
            int pelletCount,
            boolean showMuzzleFlash
    ) {
        Vec3 normDir = baseDirection.lengthSqr() > 1.0E-6D ? baseDirection.normalize() : shooter.getLookAngle().normalize();
        RandomSource random = shooter.getRandom();
        double range = Math.max(2.0D, stats.speedOrRange());
        double damageMultiplier = ModServerConfig.GLOBAL_DAMAGE_MULTIPLIER.get();

        for (int pellet = 0; pellet < pelletCount; pellet++) {
            Vec3 shotDir = applySpread(normDir, stats.spreadDegrees(), random);
            Vec3 segmentStart = muzzlePos;
            Vec3 rayEnd = muzzlePos.add(shotDir.scale(range));

            Set<Integer> hitRootIds = new HashSet<>();
            float currentDamage = (float) (stats.damage() * damageMultiplier);
            int remainingPierces = Math.max(0, stats.pierceCount());
            Vec3 finalTracerEnd = rayEnd;
            HitKind finalHitKind = HitKind.MISS;

            for (int step = 0; step <= stats.pierceCount(); step++) {
                RayHitResult hit = raycastStep(
                        level,
                        segmentStart,
                        rayEnd,
                        candidate -> canHit(shooter, candidate),
                        hitRootIds,
                        0.12D
                );

                Vec3 shieldHit = ShieldFieldHelper.tryInterceptRay(
                        level,
                        shooter,
                        muzzlePos,
                        segmentStart,
                        hit.hitPos(),
                        currentDamage,
                        stats
                );
                if (shieldHit != null) {
                    finalTracerEnd = shieldHit;
                    finalHitKind = HitKind.MISS;
                    break;
                }

                finalTracerEnd = hit.hitPos();
                finalHitKind = hit.kind();

                if (hit.kind() == HitKind.ENTITY && hit.hitEntity() != null && hit.rootEntity() != null) {
                    hitRootIds.add(hit.rootEntity().getId());
                    DamageSource source = ModDamageTypes.source(level, stats.damageType(), shooter, shooter);
                    float appliedDamage = currentDamage * stats.damageProfile().computeMultiplier(hit.rootEntity());
                    boolean hurt = hit.hitEntity().hurt(source, appliedDamage);
                    if (hurt && stats.knockbackStrength() > 0.0F) {
                        Vec3 horiz = new Vec3(shotDir.x, 0.0D, shotDir.z);
                        if (horiz.lengthSqr() > 1.0E-5D) {
                            Vec3 push = horiz.normalize().scale(stats.knockbackStrength());
                            ControlTenacityHelper.applyControlledImpulse(hit.rootEntity(), push.x, stats.knockbackStrength() * 0.25D, push.z);
                        }
                    }

                    if (remainingPierces > 0) {
                        remainingPierces--;
                        currentDamage *= stats.pierceDamageFalloff();
                        segmentStart = hit.hitPos().add(shotDir.scale(0.15D));
                        if (segmentStart.distanceToSqr(muzzlePos) >= range * range) {
                            break;
                        }
                    } else {
                        break;
                    }
                } else {
                    if (hit.kind() == HitKind.BLOCK && hit.blockHit() != null) {
                        CampaignMissionManager.onHitscanBlockHit(level, shooter, hit.blockHit().getBlockPos());
                    }
                    break;
                }
            }

            S2CTracerPayload payload = new S2CTracerPayload(
                    (float) muzzlePos.x, (float) muzzlePos.y, (float) muzzlePos.z,
                    (float) finalTracerEnd.x, (float) finalTracerEnd.y, (float) finalTracerEnd.z,
                    stats.tracerColorRgb(),
                    stats.tracerWidth(),
                    finalHitKind.code,
                    pellet == 0 && showMuzzleFlash
            );
            PacketDistributor.sendToPlayersNear(
                    level,
                    null,
                    muzzlePos.x,
                    muzzlePos.y,
                    muzzlePos.z,
                    Math.max(128.0D, range + 32.0D),
                    payload
            );
        }
    }

    public static Vec3 applySpread(Vec3 direction, float spreadDegrees, RandomSource random) {
        if (spreadDegrees <= 0.001F) {
            return direction.normalize();
        }
        double spreadRad = Math.toRadians(spreadDegrees);
        double dx = random.nextGaussian() * spreadRad * 0.45D;
        double dy = random.nextGaussian() * spreadRad * 0.45D;
        double dz = random.nextGaussian() * spreadRad * 0.45D;
        return direction.add(dx, dy, dz).normalize();
    }

    private RaycastHelper() {
    }
}
