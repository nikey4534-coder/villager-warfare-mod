package com.villagerwarfare.entity.mech;

import com.villagerwarfare.combat.ChainfistBehavior;
import com.villagerwarfare.item.mech.MechWeaponKind;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.util.Mth;

/**
 * Shared per-arm weapon runtime holding server fire-control timers, thermal accumulation,
 * Chainfist behavior channel, and client animation interpolation for all modular mechs.
 */
public final class MechArmRuntime {
    public final int sideSign; // +1 right arm, -1 left arm
    public final float stowedMinYawDeg;
    public final float stowedMaxYawDeg;
    public final float anchoredMinYawDeg;
    public final float anchoredMaxYawDeg;
    public final EntityDataAccessor<Byte> weaponAcc;
    public final EntityDataAccessor<Boolean> activeAcc;
    public final EntityDataAccessor<Boolean> firingAcc;
    public final EntityDataAccessor<Float> relYawAcc;
    public final EntityDataAccessor<Float> pitchAcc;
    public final EntityDataAccessor<Float> heatAcc;
    public final EntityDataAccessor<Boolean> overheatedAcc;
    public final EntityDataAccessor<Integer> fireSeqAcc;
    public final EntityDataAccessor<Byte> chainStateAcc;
    public final EntityDataAccessor<Float> chainRampAcc;
    public final EntityDataAccessor<Integer> sawTargetIdAcc;

    public float heat = 0.0F;
    public boolean overheated = false;
    public int spinUpTicks = 0;
    public int spinUpStartTick = -1;
    public int gatlingAccum = 0;
    public int cooldownTicks = 0;
    public int meleeCooldownTicks = 0;
    public int burstRemaining = 0;
    public int burstShotDelay = 0;
    public int soundCooldown = 0;
    public int spinSoundCooldown = 0;
    public int gatlingSweepHoldTicks = 0;
    public int gatlingSweepHoldUntilTick = -1;
    public int targetEntityId = -1;
    public final ChainfistBehavior.ArmChannel chainChannel;

    private float prevBarrelSpin = 0.0F;
    private float barrelSpin = 0.0F;
    private float barrelSpinSpeed = 0.0F;
    private float prevRelYaw = 0.0F;
    private float clientRelYaw = 0.0F;
    private float prevPitch = 0.0F;
    private float clientPitch = 0.0F;
    private float prevRecoil = 0.0F;
    private float recoil = 0.0F;
    private int lastFireSeq = 0;

    public MechArmRuntime(
            int sideSign,
            float minYawDeg,
            float maxYawDeg,
            EntityDataAccessor<Byte> weaponAcc,
            EntityDataAccessor<Boolean> activeAcc,
            EntityDataAccessor<Boolean> firingAcc,
            EntityDataAccessor<Float> relYawAcc,
            EntityDataAccessor<Float> pitchAcc,
            EntityDataAccessor<Float> heatAcc,
            EntityDataAccessor<Boolean> overheatedAcc,
            EntityDataAccessor<Integer> fireSeqAcc,
            EntityDataAccessor<Byte> chainStateAcc,
            EntityDataAccessor<Float> chainRampAcc,
            EntityDataAccessor<Integer> sawTargetIdAcc,
            Supplier<SynchedEntityData> dataSupplier,
            BooleanSupplier chainfistEquippedSupplier
    ) {
        this(
                sideSign,
                minYawDeg,
                maxYawDeg,
                minYawDeg,
                maxYawDeg,
                weaponAcc,
                activeAcc,
                firingAcc,
                relYawAcc,
                pitchAcc,
                heatAcc,
                overheatedAcc,
                fireSeqAcc,
                chainStateAcc,
                chainRampAcc,
                sawTargetIdAcc,
                dataSupplier,
                chainfistEquippedSupplier
        );
    }

    public MechArmRuntime(
            int sideSign,
            float stowedMinYawDeg,
            float stowedMaxYawDeg,
            float anchoredMinYawDeg,
            float anchoredMaxYawDeg,
            EntityDataAccessor<Byte> weaponAcc,
            EntityDataAccessor<Boolean> activeAcc,
            EntityDataAccessor<Boolean> firingAcc,
            EntityDataAccessor<Float> relYawAcc,
            EntityDataAccessor<Float> pitchAcc,
            EntityDataAccessor<Float> heatAcc,
            EntityDataAccessor<Boolean> overheatedAcc,
            EntityDataAccessor<Integer> fireSeqAcc,
            EntityDataAccessor<Byte> chainStateAcc,
            EntityDataAccessor<Float> chainRampAcc,
            EntityDataAccessor<Integer> sawTargetIdAcc,
            Supplier<SynchedEntityData> dataSupplier,
            BooleanSupplier chainfistEquippedSupplier
    ) {
        this.sideSign = sideSign;
        this.stowedMinYawDeg = stowedMinYawDeg;
        this.stowedMaxYawDeg = stowedMaxYawDeg;
        this.anchoredMinYawDeg = anchoredMinYawDeg;
        this.anchoredMaxYawDeg = anchoredMaxYawDeg;
        this.weaponAcc = weaponAcc;
        this.activeAcc = activeAcc;
        this.firingAcc = firingAcc;
        this.relYawAcc = relYawAcc;
        this.pitchAcc = pitchAcc;
        this.heatAcc = heatAcc;
        this.overheatedAcc = overheatedAcc;
        this.fireSeqAcc = fireSeqAcc;
        this.chainStateAcc = chainStateAcc;
        this.chainRampAcc = chainRampAcc;
        this.sawTargetIdAcc = sawTargetIdAcc;
        this.chainChannel = new ChainfistBehavior.ArmChannel(
                sideSign,
                chainStateAcc,
                chainRampAcc,
                sawTargetIdAcc,
                fireSeqAcc,
                chainfistEquippedSupplier,
                () -> this.meleeCooldownTicks,
                cd -> this.meleeCooldownTicks = cd,
                (active, firing) -> this.setActiveFiring(dataSupplier.get(), active, firing)
        );
    }

    public float minYawDeg(boolean anchored) {
        return anchored ? this.anchoredMinYawDeg : this.stowedMinYawDeg;
    }

    public float maxYawDeg(boolean anchored) {
        return anchored ? this.anchoredMaxYawDeg : this.stowedMaxYawDeg;
    }

    public ChainfistBehavior.ArmChannel getChainChannel() {
        return this.chainChannel;
    }

    public void resetChainfistState(SynchedEntityData data) {
        this.soundCooldown = 0;
        this.chainChannel.resetServerState(data);
    }

    public boolean isGatlingSweepingHot(int currentTick) {
        return !this.overheated && this.gatlingSweepHoldUntilTick >= 0 && currentTick < this.gatlingSweepHoldUntilTick;
    }

    public void resetGatlingState() {
        this.spinUpTicks = 0;
        this.spinUpStartTick = -1;
        this.gatlingAccum = 0;
        this.gatlingSweepHoldTicks = 0;
        this.gatlingSweepHoldUntilTick = -1;
    }

    public void resetCombatState(SynchedEntityData data) {
        this.resetGatlingState();
        this.burstRemaining = 0;
        this.burstShotDelay = 0;
        this.targetEntityId = -1;
        this.resetChainfistState(data);
        data.set(this.activeAcc, false);
        data.set(this.firingAcc, false);
    }

    public void onWeaponSwapped(SynchedEntityData data) {
        this.heat = 0.0F;
        this.overheated = false;
        this.cooldownTicks = 0;
        this.meleeCooldownTicks = 0;
        this.gatlingSweepHoldTicks = 0;
        data.set(this.heatAcc, 0.0F);
        data.set(this.overheatedAcc, false);
        this.resetCombatState(data);
    }

    public void setActiveFiring(SynchedEntityData data, boolean active, boolean firing) {
        data.set(this.activeAcc, active);
        data.set(this.firingAcc, firing);
    }

    public boolean isActiveClient(SynchedEntityData data) {
        return data.get(this.activeAcc);
    }

    public boolean isFiringClient(SynchedEntityData data) {
        return data.get(this.firingAcc);
    }

    public void tickClient(SynchedEntityData data, MechWeaponKind kind, boolean targetLocked) {
        this.prevBarrelSpin = this.barrelSpin;

        ChainfistBehavior.tickClientArm(data, this.chainChannel, targetLocked);

        if (kind == MechWeaponKind.ARM_GATLING || kind == MechWeaponKind.ARM_CHAINFIST) {
            float targetSpeed;
            if (kind == MechWeaponKind.ARM_CHAINFIST) {
                byte chainState = this.chainChannel.getState(data);
                float chainRamp = Mth.clamp(this.chainChannel.getRamp(data), 1.0F, ChainfistBehavior.SAW_MAX_RAMP);
                targetSpeed = ChainfistBehavior.computeTargetSpinSpeed(chainState, chainRamp, targetLocked);
            } else {
                targetSpeed = data.get(this.firingAcc) ? 1.15F : (data.get(this.activeAcc) ? 0.55F : 0.0F);
            }
            if (targetSpeed > 0.0F) {
                this.barrelSpinSpeed = Mth.lerp(0.36F, this.barrelSpinSpeed, targetSpeed);
            } else {
                this.barrelSpinSpeed *= 0.88F;
                if (this.barrelSpinSpeed < 0.005F) {
                    this.barrelSpinSpeed = 0.0F;
                }
            }
            this.barrelSpin = (this.barrelSpin + this.barrelSpinSpeed) % (Mth.TWO_PI * 16.0F);
        } else {
            this.barrelSpinSpeed = 0.0F;
        }

        this.prevRelYaw = this.clientRelYaw;
        this.prevPitch = this.clientPitch;
        this.clientRelYaw = Mth.lerp(0.72F, this.clientRelYaw, data.get(this.relYawAcc));
        this.clientPitch = Mth.lerp(0.72F, this.clientPitch, data.get(this.pitchAcc));

        this.prevRecoil = this.recoil;
        int seq = data.get(this.fireSeqAcc);
        if (seq != this.lastFireSeq) {
            this.lastFireSeq = seq;
            this.recoil = 1.0F;
        } else {
            float decay = switch (kind) {
                case ARM_GATLING -> 0.45F;
                case ARM_PILE_BUNKER -> 0.09F;
                default -> 0.20F;
            };
            this.recoil = Math.max(0.0F, this.recoil - decay);
        }
    }

    public void saveThermal(CompoundTag compound, String sidePrefix) {
        compound.putFloat(sidePrefix + "Heat", this.heat);
        compound.putBoolean(sidePrefix + "Overheated", this.overheated);
    }

    public void loadThermal(CompoundTag compound, SynchedEntityData data, String sidePrefix) {
        this.heat = Mth.clamp(compound.getFloat(sidePrefix + "Heat"), 0.0F, 100.0F);
        this.overheated = compound.getBoolean(sidePrefix + "Overheated");
        data.set(this.heatAcc, this.heat);
        data.set(this.overheatedAcc, this.overheated);
    }

    public float getInterpolatedBarrelSpin(float partialTick) {
        return Mth.lerp(partialTick, this.prevBarrelSpin, this.barrelSpin);
    }

    public float getInterpolatedRelYaw(float partialTick) {
        return Mth.lerp(partialTick, this.prevRelYaw, this.clientRelYaw);
    }

    public float getInterpolatedPitch(float partialTick) {
        return Mth.lerp(partialTick, this.prevPitch, this.clientPitch);
    }

    public float getInterpolatedRecoil(float partialTick) {
        return Mth.lerp(partialTick, this.prevRecoil, this.recoil);
    }
}
