package com.villagerwarfare.combat;

import com.villagerwarfare.config.ModServerConfig;
import com.villagerwarfare.entity.common.Faction;
import com.villagerwarfare.entity.common.IFactionUnit;
import com.villagerwarfare.item.mech.MechWeaponKind;
import com.villagerwarfare.registry.ModDamageTypes;
import com.villagerwarfare.registry.ModParticles;
import com.villagerwarfare.registry.ModSounds;
import java.util.List;
import java.util.function.BiConsumer;
import java.util.function.BooleanSupplier;
import java.util.function.IntConsumer;
import java.util.function.IntSupplier;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/**
 * 链锯剑（Heavy Chainfist）自有战斗状态机、破甲/流血打击、液压蒸汽与斜劈粒子、以及客户端齿链运动学。
 * <p>
 * 将挥砍、重甲持续咬合切削、腰部轴承咬合声与液压白汽喷口完全绑定在链锯剑本身，
 * 任何实现 {@link IChainfistWielder} 的机体（通用重装机甲、堡垒机甲、迅捷机甲等）均可零复制直接复用。
 */
public final class ChainfistBehavior {
    public static final byte STATE_IDLE = 0;
    public static final byte STATE_WINDUP = 1;
    public static final byte STATE_CLEAVING = 2;
    public static final byte STATE_SAWING = 3;
    public static final byte STATE_FOLLOWTHROUGH = 4;

    public static final double CLEAVE_CONE_COS_HALF = Math.cos(Math.toRadians(75.0D)); // 150° 前向狂暴斜劈扇区
    public static final double REV_RADIUS = 9.0D;
    public static final double REV_RADIUS_SQR = REV_RADIUS * REV_RADIUS;
    public static final float SWEEP_DAMAGE = 12.0F;
    public static final float SAW_BASE_DAMAGE = 5.5F;
    public static final int SAW_INTERVAL_TICKS = 4;
    public static final float SAW_RAMP_PER_HIT = 0.10F;
    public static final float SAW_MAX_RAMP = 3.0F;
    public static final float HEAVY_BITE_MIN_MAX_HP = 80.0F;

    /**
     * 机身几何尺度与动作时序配置，不同体型/定位的机甲可传入专属 Profile 缩放声光坐标与出手快慢。
     */
    public record Profile(
            double reach,
            double waistY,
            double shoulderLateral,
            double shoulderY,
            double wristLateral,
            double wristY,
            double slashTopY,
            double slashBottomY,
            int windupTicks,
            int cleaveTotalTicks,
            int cleaveImpactRemaining,
            int followThroughTicks,
            int sweepCooldownTicks,
            float damageScale
    ) {
        public static final Profile HEAVY_MECH = new Profile(
                4.4D,
                1.35D,
                0.88D,
                2.28D,
                0.92D,
                1.98D,
                3.60D,
                0.45D,
                13,
                15,
                12,
                12,
                14,
                1.0F
        );

        public static final Profile BASTION_MECH = new Profile(
                4.8D,
                2.16D,
                1.47D,
                3.63D,
                1.47D,
                2.66D,
                5.35D,
                0.75D,
                14,
                16,
                12,
                13,
                16,
                1.05F
        );
    }

    /**
     * 单个可挂载链锯剑的臂部运行通道，封装服务端状态机计数器与客户端插值状态。
     */
    public static final class ArmChannel {
        private final int sideSign;
        private final EntityDataAccessor<Byte> chainStateAcc;
        private final EntityDataAccessor<Float> chainRampAcc;
        private final EntityDataAccessor<Integer> sawTargetIdAcc;
        private final EntityDataAccessor<Integer> fireSeqAcc;
        private final BooleanSupplier equippedSupplier;
        private final IntSupplier meleeCooldownGetter;
        private final IntConsumer meleeCooldownSetter;
        private final BiConsumer<Boolean, Boolean> activeFiringSetter;

        // 服务端状态机字段
        public int sawTargetId = -1;
        public int sawHitCount = 0;
        public float sawRamp = 1.0F;
        public int chainWindupTicks = 0;
        public int chainCleaveTicks = 0;
        public boolean chainCleaveImpactDone = false;
        public int chainFollowThroughTicks = 0;
        public int soundCooldown = 0;

        // 客户端动画插值字段
        private byte prevClientChainState = STATE_IDLE;
        private int clientCleaveStep = 0;
        private float prevChainPoseWeight = 0.0F;
        private float chainPoseWeight = 0.0F;
        private float prevChainArcU = 0.0F;
        private float chainArcU = 0.0F;
        private float prevChainSawBlend = 0.0F;
        private float chainSawBlend = 0.0F;
        private float prevChainSpin = 0.0F;
        private float chainSpin = 0.0F;
        private float chainSpinSpeed = 0.0F;

        public ArmChannel(
                int sideSign,
                EntityDataAccessor<Byte> chainStateAcc,
                EntityDataAccessor<Float> chainRampAcc,
                EntityDataAccessor<Integer> sawTargetIdAcc,
                EntityDataAccessor<Integer> fireSeqAcc,
                BooleanSupplier equippedSupplier,
                IntSupplier meleeCooldownGetter,
                IntConsumer meleeCooldownSetter,
                BiConsumer<Boolean, Boolean> activeFiringSetter
        ) {
            this.sideSign = sideSign;
            this.chainStateAcc = chainStateAcc;
            this.chainRampAcc = chainRampAcc;
            this.sawTargetIdAcc = sawTargetIdAcc;
            this.fireSeqAcc = fireSeqAcc;
            this.equippedSupplier = equippedSupplier;
            this.meleeCooldownGetter = meleeCooldownGetter;
            this.meleeCooldownSetter = meleeCooldownSetter;
            this.activeFiringSetter = activeFiringSetter;
        }

        public boolean isEquipped() {
            return this.equippedSupplier.getAsBoolean();
        }

        public int sideSign() {
            return this.sideSign;
        }

        public boolean isLeft() {
            return this.sideSign < 0;
        }

        public void resetServerState(SynchedEntityData data) {
            this.sawTargetId = -1;
            this.sawHitCount = 0;
            this.sawRamp = 1.0F;
            this.chainWindupTicks = 0;
            this.chainCleaveTicks = 0;
            this.chainCleaveImpactDone = false;
            this.chainFollowThroughTicks = 0;
            this.soundCooldown = 0;
            data.set(this.chainStateAcc, STATE_IDLE);
            data.set(this.chainRampAcc, 1.0F);
            data.set(this.sawTargetIdAcc, -1);
        }

        public void resetClientMotion() {
            this.prevClientChainState = STATE_IDLE;
            this.clientCleaveStep = 0;
            this.chainPoseWeight = 0.0F;
            this.prevChainPoseWeight = 0.0F;
            this.chainArcU = 0.0F;
            this.prevChainArcU = 0.0F;
            this.chainSawBlend = 0.0F;
            this.prevChainSawBlend = 0.0F;
            this.prevChainSpin = this.chainSpin;
            this.chainSpinSpeed = 0.0F;
        }

        public byte getState(SynchedEntityData data) {
            return data.get(this.chainStateAcc);
        }

        public float getRamp(SynchedEntityData data) {
            return data.get(this.chainRampAcc);
        }

        public int getSawTargetId(SynchedEntityData data) {
            return data.get(this.sawTargetIdAcc);
        }

        public boolean isActivelyExecuting(SynchedEntityData data) {
            return this.getState(data) != STATE_IDLE;
        }

        public boolean isFinishingSwing(SynchedEntityData data) {
            byte state = this.getState(data);
            return state == STATE_CLEAVING || state == STATE_FOLLOWTHROUGH;
        }

        public float getInterpolatedPoseWeight(float partialTick) {
            return Mth.lerp(partialTick, this.prevChainPoseWeight, this.chainPoseWeight);
        }

        public float getInterpolatedArcU(float partialTick) {
            return Mth.lerp(partialTick, this.prevChainArcU, this.chainArcU);
        }

        public float getInterpolatedSawBlend(float partialTick) {
            return Mth.lerp(partialTick, this.prevChainSawBlend, this.chainSawBlend);
        }

        public float getInterpolatedSpin(float partialTick) {
            float delta = this.chainSpin - this.prevChainSpin;
            if (delta < -Mth.PI) {
                delta += Mth.TWO_PI * 16.0F;
            }
            return this.prevChainSpin + delta * partialTick;
        }
    }

    private ChainfistBehavior() {
    }

    public static boolean isHeavyBiteTarget(LivingEntity entity) {
        return UnitTagHelper.hasTag(entity, UnitTag.ARMORED)
                && entity.getMaxHealth() >= HEAVY_BITE_MIN_MAX_HP;
    }

    public static float computeTargetSpinSpeed(byte chainState, float chainRamp, boolean targetLocked) {
        if (chainState == STATE_SAWING) {
            return 1.35F + (chainRamp - 1.0F) * 0.75F;
        }
        if (chainState == STATE_CLEAVING || chainState == STATE_FOLLOWTHROUGH) {
            return 1.85F;
        }
        if (chainState == STATE_WINDUP) {
            return 1.60F;
        }
        return targetLocked ? 1.25F : 0.22F;
    }

    public static boolean shouldRevThrottle(ServerLevel serverLevel, IChainfistWielder wielder) {
        Mob mob = wielder.asChainfistEntity();
        if (!mob.isAlive() || wielder.isChainfistSuppressed() || !wielder.hasChainfistEquipped()) {
            return false;
        }
        LivingEntity target = mob.getTarget();
        if (target != null && target.isAlive() && !target.isSpectator() && mob.distanceToSqr(target) <= REV_RADIUS_SQR) {
            return true;
        }
        Faction myFaction = wielder.getChainfistFaction();
        List<LivingEntity> nearby = serverLevel.getEntitiesOfClass(
                LivingEntity.class,
                mob.getBoundingBox().inflate(REV_RADIUS),
                candidate -> candidate != mob
                        && candidate.isAlive()
                        && !candidate.isSpectator()
                        && myFaction.isHostileTo(IFactionUnit.resolveFaction(candidate))
                        && mob.distanceToSqr(candidate) <= REV_RADIUS_SQR
        );
        return !nearby.isEmpty();
    }

    public static void tickServerArm(
            ServerLevel serverLevel,
            IChainfistWielder wielder,
            ArmChannel channel,
            @Nullable LivingEntity primaryTarget
    ) {
        if (!channel.isEquipped()) {
            return;
        }
        Mob mob = wielder.asChainfistEntity();
        SynchedEntityData data = mob.getEntityData();
        Faction myFaction = wielder.getChainfistFaction();
        Profile profile = wielder.getChainfistProfile();
        byte currentState = channel.getState(data);

        // 1. 过肩后扭蓄力：腰部旋转轴承咬合后扭，举起肩甲与巨型链锯剑，接近顶点喷出预压白汽
        if (currentState == STATE_WINDUP) {
            channel.chainWindupTicks--;
            if (channel.chainWindupTicks == 9) {
                spawnWristSteam(serverLevel, mob, channel, profile, true);
            } else if (channel.chainWindupTicks == 3) {
                spawnWristSteam(serverLevel, mob, channel, profile, false);
            }
            if (channel.chainWindupTicks <= 0) {
                channel.chainCleaveTicks = profile.cleaveTotalTicks();
                channel.chainCleaveImpactDone = false;
                data.set(channel.fireSeqAcc, data.get(channel.fireSeqAcc) + 1);
                data.set(channel.chainStateAcc, STATE_CLEAVING);
                channel.activeFiringSetter.accept(true, false);
                spawnHydraulicSteamBurst(serverLevel, mob, channel, profile, true);
            }
            return;
        }

        // 2. 45° 向左下方狂暴 150° 斜劈：腰部猛拧下压、液压推杆喷汽，中段弧线命中并视情况咬合重甲
        if (currentState == STATE_CLEAVING) {
            channel.chainCleaveTicks--;
            if (channel.chainCleaveTicks >= profile.cleaveTotalTicks() - 3) {
                spawnHydraulicSteamBurst(serverLevel, mob, channel, profile, false);
            }
            if (!channel.chainCleaveImpactDone && channel.chainCleaveTicks <= profile.cleaveImpactRemaining()) {
                channel.chainCleaveImpactDone = true;
                List<LivingEntity> victims = scanFanTargets(serverLevel, mob, myFaction, profile.reach());
                executeCleaveImpact(serverLevel, mob, channel, profile, victims, primaryTarget);
                if (channel.getState(data) == STATE_SAWING) {
                    return;
                }
            }
            if (channel.chainCleaveTicks <= 0) {
                data.set(channel.chainStateAcc, STATE_IDLE);
                channel.activeFiringSetter.accept(false, false);
                channel.meleeCooldownSetter.accept(profile.sweepCooldownTicks());
            }
            return;
        }

        // 3. 嵌刃持续锯切：对存活重甲目标递增伤害、周期永久削甲并爆出火花，击杀后完整扫完余势斜劈
        if (currentState == STATE_SAWING) {
            Entity found = channel.sawTargetId != -1 ? serverLevel.getEntity(channel.sawTargetId) : null;
            boolean valid = false;
            if (found instanceof LivingEntity locked
                    && locked.isAlive()
                    && !locked.isSpectator()
                    && myFaction.isHostileTo(IFactionUnit.resolveFaction(locked))
                    && isHeavyBiteTarget(locked)) {
                double dx = locked.getX() - mob.getX();
                double dz = locked.getZ() - mob.getZ();
                double horizDist = Math.hypot(dx, dz);
                double dy = Math.abs(locked.getY() - mob.getY());
                if (horizDist <= profile.reach() + 0.35D && dy <= 2.6D) {
                    if (horizDist <= 1.5D) {
                        valid = true;
                    } else {
                        Vec3 fwd = Vec3.directionFromRotation(0.0F, mob.yBodyRot).normalize();
                        Vec3 toEnemy = new Vec3(dx / horizDist, 0.0D, dz / horizDist);
                        valid = fwd.dot(toEnemy) >= Math.cos(Math.toRadians(72.0D));
                    }
                }
            }
            if (!valid || !(found instanceof LivingEntity locked)) {
                boolean killed = !(found instanceof LivingEntity living && living.isAlive());
                finishSaw(serverLevel, mob, channel, profile, data, killed);
                return;
            }

            data.set(channel.chainStateAcc, STATE_SAWING);
            channel.activeFiringSetter.accept(true, true);
            if (channel.meleeCooldownGetter.getAsInt() <= 0) {
                channel.meleeCooldownSetter.accept(SAW_INTERVAL_TICKS);
                channel.sawHitCount++;
                channel.sawRamp = Math.min(SAW_MAX_RAMP, 1.0F + (channel.sawHitCount - 1) * SAW_RAMP_PER_HIT);
                data.set(channel.chainRampAcc, channel.sawRamp);
                executeSawTick(serverLevel, mob, profile, locked, channel.sawRamp, channel.sawHitCount % 2 == 0);
                if (!locked.isAlive()) {
                    finishSaw(serverLevel, mob, channel, profile, data, true);
                }
            }
            return;
        }

        // 4. 斩击收尾余势：走完下段斜劈弧线并归位
        if (currentState == STATE_FOLLOWTHROUGH) {
            channel.chainFollowThroughTicks--;
            if (channel.chainFollowThroughTicks <= 0) {
                channel.resetServerState(data);
                channel.activeFiringSetter.accept(false, false);
                channel.meleeCooldownSetter.accept(10);
            }
            return;
        }

        // 5. 待机就绪扫描：检查前向扇区敌军，并避免多条臂装链锯剑同帧抢起手动画
        if (channel.meleeCooldownGetter.getAsInt() > 0) {
            return;
        }
        for (ChainfistBehavior.ArmChannel sibling : wielder.getChainfistChannels()) {
            if (sibling == channel || !sibling.isEquipped()) {
                continue;
            }
            byte siblingState = sibling.getState(data);
            if (siblingState == STATE_WINDUP || siblingState == STATE_CLEAVING) {
                return;
            }
        }
        List<LivingEntity> fanVictims = scanFanTargets(serverLevel, mob, myFaction, profile.reach());
        if (!fanVictims.isEmpty()) {
            channel.chainWindupTicks = profile.windupTicks();
            data.set(channel.chainStateAcc, STATE_WINDUP);
            channel.activeFiringSetter.accept(true, false);
            playWaistCoilSound(serverLevel, mob, profile);
        }
    }

    public static void tickClientArm(SynchedEntityData data, ArmChannel channel, boolean targetLocked) {
        channel.prevChainPoseWeight = channel.chainPoseWeight;
        channel.prevChainArcU = channel.chainArcU;
        channel.prevChainSawBlend = channel.chainSawBlend;
        channel.prevChainSpin = channel.chainSpin;

        if (!channel.isEquipped()) {
            channel.resetClientMotion();
            return;
        }

        byte chainState = channel.getState(data);
        float chainRamp = Mth.clamp(channel.getRamp(data), 1.0F, SAW_MAX_RAMP);

        float targetSpeed = computeTargetSpinSpeed(chainState, chainRamp, targetLocked);
        channel.chainSpinSpeed = Mth.lerp(0.36F, channel.chainSpinSpeed, targetSpeed);
        channel.chainSpin = (channel.chainSpin + channel.chainSpinSpeed) % (Mth.TWO_PI * 16.0F);

        switch (chainState) {
            case STATE_WINDUP -> {
                if (channel.prevClientChainState == STATE_IDLE && channel.chainPoseWeight < 0.08F) {
                    channel.chainArcU = 0.0F;
                    channel.prevChainArcU = 0.0F;
                }
                channel.clientCleaveStep = 0;
                channel.chainPoseWeight = Mth.approach(channel.chainPoseWeight, 1.0F, 0.30F);
                if (channel.chainPoseWeight >= 0.85F) {
                    channel.chainArcU = Mth.approach(channel.chainArcU, -0.06F, 0.025F);
                } else {
                    channel.chainArcU = Mth.approach(channel.chainArcU, 0.0F, 0.30F);
                }
                channel.chainSawBlend = Mth.approach(channel.chainSawBlend, 0.0F, 0.35F);
            }
            case STATE_CLEAVING -> {
                if (channel.prevClientChainState != STATE_CLEAVING) {
                    channel.clientCleaveStep = 0;
                    channel.chainPoseWeight = Math.max(channel.chainPoseWeight, 0.95F);
                }
                channel.clientCleaveStep++;
                if (channel.clientCleaveStep <= 7) {
                    float rawT = Mth.clamp(channel.clientCleaveStep / 7.0F, 0.0F, 1.0F);
                    float eased = rawT * rawT * (3.0F - 2.0F * rawT);
                    channel.chainArcU = Math.max(channel.chainArcU, eased * 1.03F);
                } else {
                    channel.chainArcU = Mth.approach(channel.chainArcU, 1.0F, 0.02F);
                }
                if (channel.clientCleaveStep <= 11) {
                    channel.chainPoseWeight = Mth.approach(channel.chainPoseWeight, 1.0F, 0.35F);
                } else {
                    channel.chainPoseWeight = Mth.approach(channel.chainPoseWeight, 0.15F, 0.16F);
                }
                channel.chainSawBlend = Mth.approach(channel.chainSawBlend, 0.0F, 0.32F);
            }
            case STATE_SAWING -> {
                channel.clientCleaveStep = 0;
                channel.chainPoseWeight = Mth.approach(channel.chainPoseWeight, 1.0F, 0.35F);
                channel.chainSawBlend = Mth.approach(channel.chainSawBlend, 1.0F, 0.32F);
                channel.chainArcU = Mth.approach(channel.chainArcU, 0.56F, 0.22F);
            }
            case STATE_FOLLOWTHROUGH -> {
                if (channel.prevClientChainState != STATE_FOLLOWTHROUGH) {
                    channel.clientCleaveStep = 0;
                }
                channel.clientCleaveStep++;
                channel.chainSawBlend = Mth.approach(channel.chainSawBlend, 0.0F, 0.42F);
                if (channel.clientCleaveStep <= 4) {
                    channel.chainArcU = Math.min(1.04F, channel.chainArcU + 0.16F);
                } else {
                    channel.chainArcU = Mth.approach(channel.chainArcU, 1.0F, 0.02F);
                }
                if (channel.clientCleaveStep <= 7) {
                    channel.chainPoseWeight = Mth.approach(channel.chainPoseWeight, 1.0F, 0.30F);
                } else {
                    channel.chainPoseWeight = Mth.approach(channel.chainPoseWeight, 0.0F, 0.18F);
                }
            }
            default -> {
                channel.clientCleaveStep = 0;
                channel.chainSawBlend = Mth.approach(channel.chainSawBlend, 0.0F, 0.28F);
                channel.chainPoseWeight = Mth.approach(channel.chainPoseWeight, 0.0F, 0.16F);
            }
        }
        channel.prevClientChainState = chainState;
    }

    private static List<LivingEntity> scanFanTargets(
            ServerLevel serverLevel,
            Mob mob,
            Faction myFaction,
            double reach
    ) {
        Vec3 mechPos = mob.position();
        Vec3 fwd = Vec3.directionFromRotation(0.0F, mob.yBodyRot).normalize();
        AABB box = mob.getBoundingBox().inflate(reach, 2.2D, reach);
        return serverLevel.getEntitiesOfClass(LivingEntity.class, box, candidate -> {
            if (candidate == mob || !candidate.isAlive() || candidate.isSpectator()) {
                return false;
            }
            if (!myFaction.isHostileTo(IFactionUnit.resolveFaction(candidate))) {
                return false;
            }
            if (Math.abs(candidate.getY() - mechPos.y) > 2.4D) {
                return false;
            }
            Vec3 delta = new Vec3(candidate.getX() - mechPos.x, 0.0D, candidate.getZ() - mechPos.z);
            double horizDist = delta.length();
            if (horizDist > reach) {
                return false;
            }
            Vec3 toEnemy = horizDist > 1.0E-4D ? delta.scale(1.0D / horizDist) : fwd;
            return horizDist <= 1.2D || fwd.dot(toEnemy) >= CLEAVE_CONE_COS_HALF;
        });
    }

    private static void executeCleaveImpact(
            ServerLevel serverLevel,
            Mob mob,
            ArmChannel channel,
            Profile profile,
            List<LivingEntity> victims,
            @Nullable LivingEntity primaryTarget
    ) {
        double globalScale = ModServerConfig.GLOBAL_DAMAGE_MULTIPLIER.get();
        DamageSource source = ModDamageTypes.source(serverLevel, ModDamageTypes.MECH_CHAINSAW, mob, mob);
        Vec3 mechPos = mob.position();
        Vec3 fwd = Vec3.directionFromRotation(0.0F, mob.yBodyRot).normalize();
        SynchedEntityData data = mob.getEntityData();
        RandomSource random = mob.getRandom();

        LivingEntity bestHeavySurvivor = null;
        double bestHeavyScore = -Double.MAX_VALUE;

        for (LivingEntity victim : victims) {
            float dmg = (float) (SWEEP_DAMAGE
                    * profile.damageScale()
                    * globalScale
                    * MechWeaponKind.CHAINFIST_DAMAGE_PROFILE.computeMultiplier(victim));
            boolean hurt = victim.hurt(source, dmg);
            boolean isHeavyTarget = isHeavyBiteTarget(victim);

            if (isHeavyTarget && victim.isAlive()) {
                double score = (victim == primaryTarget ? 1000.0D : 0.0D)
                        + (UnitTagHelper.hasTag(victim, UnitTag.MASSIVE) ? 100.0D : 0.0D)
                        + victim.getMaxHealth()
                        - Math.sqrt(mob.distanceToSqr(victim)) * 5.0D;
                if (score > bestHeavyScore) {
                    bestHeavyScore = score;
                    bestHeavySurvivor = victim;
                }
            } else if (hurt && victim.isAlive()) {
                Vec3 delta = new Vec3(victim.getX() - mechPos.x, 0.0D, victim.getZ() - mechPos.z);
                double len = delta.length();
                Vec3 toEnemy = len > 1.0E-4D ? delta.scale(1.0D / len) : fwd;
                ControlTenacityHelper.applyControlledImpulse(victim, toEnemy.x * 0.92D, 0.0D, toEnemy.z * 0.92D);
                BleedingMobEffect.applyBleed(victim);
            }
        }

        if (bestHeavySurvivor != null) {
            spawnDiagonalSlashParticles(serverLevel, mob, profile, channel.sideSign, 0.05F, 0.56F);
            if (mob.getTarget() != bestHeavySurvivor && mob.getSensing().hasLineOfSight(bestHeavySurvivor)) {
                mob.setTarget(bestHeavySurvivor);
            }
            serverLevel.playSound(null, mechPos.x, mechPos.y + profile.waistY(), mechPos.z,
                    ModSounds.HEAVY_MECH_CHAINFIST_BITE.get(), SoundSource.HOSTILE,
                    1.25F, 0.97F + random.nextFloat() * 0.06F);
            channel.sawTargetId = bestHeavySurvivor.getId();
            data.set(channel.sawTargetIdAcc, bestHeavySurvivor.getId());
            channel.sawHitCount = 0;
            channel.sawRamp = 1.0F;
            channel.chainCleaveTicks = 0;
            channel.meleeCooldownSetter.accept(SAW_INTERVAL_TICKS);
            channel.soundCooldown = 14;
            data.set(channel.chainStateAcc, STATE_SAWING);
            data.set(channel.chainRampAcc, 1.0F);
            channel.activeFiringSetter.accept(true, true);
        } else {
            spawnDiagonalSlashParticles(serverLevel, mob, profile, channel.sideSign, 0.05F, 0.96F);
            serverLevel.playSound(null, mechPos.x, mechPos.y + profile.waistY(), mechPos.z,
                    ModSounds.HEAVY_MECH_CHAINFIST_SWEEP.get(), SoundSource.HOSTILE,
                    1.15F, 0.95F + random.nextFloat() * 0.10F);
            channel.sawTargetId = -1;
            data.set(channel.sawTargetIdAcc, -1);
            channel.sawHitCount = 0;
            channel.sawRamp = 1.0F;
            data.set(channel.chainRampAcc, 1.0F);
            channel.activeFiringSetter.accept(true, false);
        }
    }

    private static void executeSawTick(
            ServerLevel serverLevel,
            Mob mob,
            Profile profile,
            LivingEntity target,
            float ramp,
            boolean shredArmor
    ) {
        float dmg = (float) (SAW_BASE_DAMAGE
                * profile.damageScale()
                * ramp
                * ModServerConfig.GLOBAL_DAMAGE_MULTIPLIER.get()
                * MechWeaponKind.CHAINFIST_DAMAGE_PROFILE.computeMultiplier(target));
        DamageSource source = ModDamageTypes.source(serverLevel, ModDamageTypes.MECH_CHAINSAW, mob, mob);
        boolean hurt = target.hurt(source, dmg);

        Vec3 hitPos = target.getBoundingBox().getCenter();
        if (shredArmor) {
            boolean shredded = ArmorShredHelper.applyPermanentArmorShred(target, 1.0D);
            if (shredded) {
                serverLevel.sendParticles(ParticleTypes.ELECTRIC_SPARK, hitPos.x, hitPos.y, hitPos.z,
                        8, 0.25D, 0.28D, 0.25D, 0.18D);
                serverLevel.playSound(null, hitPos.x, hitPos.y, hitPos.z,
                        SoundEvents.ANVIL_LAND, SoundSource.HOSTILE, 0.42F, 1.45F);
            }
        }
        if (hurt) {
            int sparkCount = Math.min(8, 2 + (int) ((ramp - 1.0F) * 3.0F));
            serverLevel.sendParticles(ModParticles.VOXEL_DEBRIS.get(), hitPos.x, hitPos.y, hitPos.z,
                    3, 0.18D, 0.18D, 0.18D, 0.14D);
            serverLevel.sendParticles(ParticleTypes.ELECTRIC_SPARK, hitPos.x, hitPos.y, hitPos.z,
                    sparkCount, 0.18D, 0.18D, 0.18D, 0.14D);
            if (ramp >= 1.8F) {
                serverLevel.sendParticles(ParticleTypes.CRIT, hitPos.x, hitPos.y, hitPos.z,
                        3, 0.16D, 0.16D, 0.16D, 0.12D);
            }
        }
    }

    private static void finishSaw(
            ServerLevel serverLevel,
            Mob mob,
            ArmChannel channel,
            Profile profile,
            SynchedEntityData data,
            boolean killedTarget
    ) {
        RandomSource random = mob.getRandom();
        if (killedTarget) {
            spawnDiagonalSlashParticles(serverLevel, mob, profile, channel.sideSign, 0.52F, 1.00F);
            serverLevel.playSound(null, mob.getX(), mob.getY() + profile.waistY(), mob.getZ(),
                    ModSounds.HEAVY_MECH_CHAINFIST_SWEEP.get(), SoundSource.HOSTILE,
                    1.05F, 1.06F + random.nextFloat() * 0.08F);
        } else if (channel.sawHitCount > 0) {
            serverLevel.playSound(null, mob.getX(), mob.getY() + profile.waistY(), mob.getZ(),
                    ModSounds.HEAVY_MECH_CHAINFIST_WINDDOWN.get(), SoundSource.HOSTILE,
                    1.00F, 0.96F + random.nextFloat() * 0.08F);
        }
        channel.sawTargetId = -1;
        channel.sawHitCount = 0;
        channel.sawRamp = 1.0F;
        channel.soundCooldown = 0;
        data.set(channel.sawTargetIdAcc, -1);
        data.set(channel.chainRampAcc, 1.0F);
        channel.chainFollowThroughTicks = profile.followThroughTicks();
        data.set(channel.chainStateAcc, STATE_FOLLOWTHROUGH);
        channel.activeFiringSetter.accept(true, false);
    }

    private static void playWaistCoilSound(ServerLevel serverLevel, Mob mob, Profile profile) {
        double cx = mob.getX();
        double cy = mob.getY() + profile.waistY();
        double cz = mob.getZ();
        RandomSource random = mob.getRandom();
        serverLevel.playSound(null, cx, cy, cz,
                SoundEvents.IRON_GOLEM_REPAIR, SoundSource.HOSTILE, 1.15F, 0.52F + random.nextFloat() * 0.06F);
        serverLevel.playSound(null, cx, cy, cz,
                SoundEvents.PISTON_CONTRACT, SoundSource.HOSTILE, 0.95F, 0.54F + random.nextFloat() * 0.08F);
    }

    private static void spawnWristSteam(
            ServerLevel serverLevel,
            Mob mob,
            ArmChannel channel,
            Profile profile,
            boolean playVentSound
    ) {
        Vec3 fwd = Vec3.directionFromRotation(0.0F, mob.yBodyRot).normalize();
        Vec3 right = new Vec3(-fwd.z, 0.0D, fwd.x).normalize();
        Vec3 valvePos = mob.position()
                .add(right.scale(channel.sideSign * profile.wristLateral()))
                .add(0.0D, profile.wristY(), 0.0D)
                .add(fwd.scale(0.40D));

        Vec3 jetOut = right.scale(channel.sideSign * 0.65D).add(0.0D, 0.72D, 0.0D).add(fwd.scale(-0.25D)).normalize();
        Vec3 jetSide = right.scale(channel.sideSign * 0.85D).add(0.0D, 0.38D, 0.0D).add(fwd.scale(0.30D)).normalize();
        serverLevel.sendParticles(ParticleTypes.CLOUD, valvePos.x, valvePos.y, valvePos.z,
                0, jetOut.x, jetOut.y, jetOut.z, 0.28D);
        serverLevel.sendParticles(ParticleTypes.CLOUD, valvePos.x, valvePos.y, valvePos.z,
                0, jetSide.x, jetSide.y, jetSide.z, 0.24D);
        serverLevel.sendParticles(ParticleTypes.CLOUD, valvePos.x, valvePos.y, valvePos.z,
                3, 0.09D, 0.09D, 0.09D, 0.04D);
        serverLevel.sendParticles(ModParticles.VOXEL_SMOKE.get(), valvePos.x, valvePos.y, valvePos.z,
                2, 0.08D, 0.08D, 0.08D, 0.04D);

        if (playVentSound) {
            RandomSource random = mob.getRandom();
            serverLevel.playSound(null, valvePos.x, valvePos.y, valvePos.z,
                    SoundEvents.FIRE_EXTINGUISH, SoundSource.HOSTILE, 0.42F, 1.75F + random.nextFloat() * 0.12F);
            serverLevel.playSound(null, valvePos.x, valvePos.y, valvePos.z,
                    SoundEvents.PISTON_EXTEND, SoundSource.HOSTILE, 0.50F, 1.38F);
        }
    }

    private static void spawnHydraulicSteamBurst(
            ServerLevel serverLevel,
            Mob mob,
            ArmChannel channel,
            Profile profile,
            boolean playHeavyVentSound
    ) {
        Vec3 fwd = Vec3.directionFromRotation(0.0F, mob.yBodyRot).normalize();
        Vec3 right = new Vec3(-fwd.z, 0.0D, fwd.x).normalize();
        Vec3 shoulderRamPos = mob.position()
                .add(right.scale(channel.sideSign * profile.shoulderLateral()))
                .add(0.0D, profile.shoulderY(), 0.0D)
                .add(fwd.scale(-0.10D));
        Vec3 wristRamPos = mob.position()
                .add(right.scale(channel.sideSign * profile.wristLateral()))
                .add(0.0D, profile.wristY(), 0.0D)
                .add(fwd.scale(0.42D));

        Vec3 shoulderBackUp = right.scale(channel.sideSign * 0.45D).add(0.0D, 0.78D, 0.0D).add(fwd.scale(-0.62D)).normalize();
        Vec3 shoulderOut = right.scale(channel.sideSign * 0.86D).add(0.0D, 0.46D, 0.0D).add(fwd.scale(-0.22D)).normalize();
        serverLevel.sendParticles(ParticleTypes.CLOUD, shoulderRamPos.x, shoulderRamPos.y, shoulderRamPos.z,
                0, shoulderBackUp.x, shoulderBackUp.y, shoulderBackUp.z, 0.36D);
        serverLevel.sendParticles(ParticleTypes.CLOUD, shoulderRamPos.x, shoulderRamPos.y, shoulderRamPos.z,
                0, shoulderOut.x, shoulderOut.y, shoulderOut.z, 0.30D);
        serverLevel.sendParticles(ParticleTypes.CLOUD, shoulderRamPos.x, shoulderRamPos.y, shoulderRamPos.z,
                5, 0.14D, 0.12D, 0.14D, 0.05D);
        serverLevel.sendParticles(ModParticles.VOXEL_SMOKE.get(), shoulderRamPos.x, shoulderRamPos.y, shoulderRamPos.z,
                3, 0.14D, 0.12D, 0.14D, 0.05D);

        Vec3 wristBack = right.scale(channel.sideSign * 0.65D).add(0.0D, 0.52D, 0.0D).add(fwd.scale(-0.55D)).normalize();
        Vec3 wristSide = right.scale(channel.sideSign * 0.88D).add(0.0D, 0.28D, 0.0D).add(fwd.scale(0.18D)).normalize();
        serverLevel.sendParticles(ParticleTypes.CLOUD, wristRamPos.x, wristRamPos.y, wristRamPos.z,
                0, wristBack.x, wristBack.y, wristBack.z, 0.32D);
        serverLevel.sendParticles(ParticleTypes.CLOUD, wristRamPos.x, wristRamPos.y, wristRamPos.z,
                0, wristSide.x, wristSide.y, wristSide.z, 0.26D);
        serverLevel.sendParticles(ParticleTypes.CLOUD, wristRamPos.x, wristRamPos.y, wristRamPos.z,
                4, 0.12D, 0.10D, 0.12D, 0.04D);
        serverLevel.sendParticles(ModParticles.VOXEL_SMOKE.get(), wristRamPos.x, wristRamPos.y, wristRamPos.z,
                2, 0.12D, 0.10D, 0.12D, 0.04D);

        if (playHeavyVentSound) {
            RandomSource random = mob.getRandom();
            serverLevel.playSound(null, shoulderRamPos.x, shoulderRamPos.y, shoulderRamPos.z,
                    SoundEvents.FIRE_EXTINGUISH, SoundSource.HOSTILE, 0.92F, 1.55F + random.nextFloat() * 0.14F);
            serverLevel.playSound(null, shoulderRamPos.x, shoulderRamPos.y, shoulderRamPos.z,
                    SoundEvents.PISTON_EXTEND, SoundSource.HOSTILE, 1.05F, 0.72F + random.nextFloat() * 0.08F);
            serverLevel.playSound(null, shoulderRamPos.x, shoulderRamPos.y, shoulderRamPos.z,
                    SoundEvents.IRON_GOLEM_REPAIR, SoundSource.HOSTILE, 0.85F, 0.68F);
        }
    }

    private static void spawnDiagonalSlashParticles(
            ServerLevel serverLevel,
            Mob mob,
            Profile profile,
            int sideSign,
            float uStart,
            float uEnd
    ) {
        Vec3 mechPos = mob.position();
        Vec3 fwd = Vec3.directionFromRotation(0.0F, mob.yBodyRot).normalize();
        Vec3 right = new Vec3(-fwd.z, 0.0D, fwd.x).normalize();
        int steps = 14;
        double dropHeight = profile.slashTopY() - profile.slashBottomY();
        for (int i = 0; i <= steps; i++) {
            float u = Mth.lerp(i / (float) steps, uStart, uEnd);
            double lateral = sideSign * (2.45D - 3.90D * u);
            double vertical = profile.slashTopY() - dropHeight * u;
            double forwardReach = 0.95D + 1.50D * Math.sin(u * Math.PI);
            Vec3 fxPos = mechPos
                    .add(right.scale(lateral))
                    .add(0.0D, vertical, 0.0D)
                    .add(fwd.scale(forwardReach));
            serverLevel.sendParticles(ModParticles.VOXEL_DEBRIS.get(), fxPos.x, fxPos.y, fxPos.z,
                    2, 0.12D, 0.12D, 0.12D, 0.16D);
            serverLevel.sendParticles(ParticleTypes.ELECTRIC_SPARK, fxPos.x, fxPos.y, fxPos.z,
                    2, 0.12D, 0.12D, 0.12D, 0.14D);
            if (i == steps / 3 || i == (steps * 2) / 3) {
                serverLevel.sendParticles(ParticleTypes.SWEEP_ATTACK, fxPos.x, fxPos.y, fxPos.z,
                        1, 0.0D, 0.0D, 0.0D, 0.0D);
            }
            if (i % 2 == 0) {
                serverLevel.sendParticles(ParticleTypes.CRIT, fxPos.x, fxPos.y, fxPos.z,
                        1, 0.08D, 0.08D, 0.08D, 0.10D);
            }
            if (i % 3 == 0) {
                serverLevel.sendParticles(ParticleTypes.CLOUD, fxPos.x, fxPos.y, fxPos.z,
                        1, 0.08D, 0.08D, 0.08D, 0.03D);
            }
        }
    }
}
