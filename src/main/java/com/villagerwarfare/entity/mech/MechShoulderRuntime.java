package com.villagerwarfare.entity.mech;

import com.villagerwarfare.item.mech.MechWeaponKind;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;

/**
 * Shared shoulder hardpoint runtime holding missile pod open/elevate/salvo/stow state,
 * cooldown timers, gimbal targets, and client interpolation for both single-shoulder
 * ({@link HeavyMechEntity}) and dual-shoulder ({@link BastionMechEntity}) mechs.
 */
public final class MechShoulderRuntime {
    public static final byte MISSILE_PHASE_COOLDOWN = 0;
    public static final byte MISSILE_PHASE_OPENING = 1;
    public static final byte MISSILE_PHASE_ELEVATING = 2;
    public static final byte MISSILE_PHASE_FIRING = 3;
    public static final byte MISSILE_PHASE_STOWING = 4;

    public static final int MISSILE_OPEN_TICKS = 14;
    public static final int MISSILE_ELEVATE_TICKS = 12;
    public static final int MISSILE_STOW_TICKS = 16;
    public static final int MISSILE_SALVO_SIZE = 6;
    public static final int MISSILE_COOLDOWN_TICKS = 140;
    public static final float MAX_POD_ELEV_RAD = 38.0F * Mth.DEG_TO_RAD;

    public final int sideSign; // -1 left shoulder, +1 right shoulder
    public final float stowedMinYawDeg;
    public final float stowedMaxYawDeg;
    public final float anchoredMinYawDeg;
    public final float anchoredMaxYawDeg;
    public final EntityDataAccessor<Byte> missilePhaseAcc;
    public final EntityDataAccessor<Float> relYawAcc;
    public final EntityDataAccessor<Float> pitchAcc;
    public final EntityDataAccessor<Integer> fireSeqAcc;
    public final EntityDataAccessor<Boolean> chargingAcc;

    public int howitzerCooldown = 25;
    public int amCooldown = 20;
    public int amChargeTimer = 0;
    public int missileCooldown = 40;
    public int pendingMissileCooldown = MISSILE_COOLDOWN_TICKS;
    public int missileStowTimer = 0;
    public boolean closedDoorSoundPlayed = false;
    public int missilePhaseTimer = 0;
    public int missileScanCooldown = 0;
    public int salvoRemaining = 0;
    public int salvoFiredCount = 0;
    public int salvoDelay = 0;
    public int nextTubeIndex = 0;
    public int targetId = -1;
    public int[] plannedSalvoTargetIds = new int[MISSILE_SALVO_SIZE];
    public final Set<Integer> committedSalvoTargetIds = new LinkedHashSet<>();
    public final Map<Integer, Integer> firedCountByTargetId = new HashMap<>();

    private float prevLidOpen = 0.0F;
    private float lidOpen = 0.0F;
    private float prevPodElev = 0.0F;
    private float podElev = 0.0F;
    private float prevRelYaw = 0.0F;
    private float clientRelYaw = 0.0F;
    private float prevPitch = 0.0F;
    private float clientPitch = 0.0F;
    private float prevRecoil = 0.0F;
    private float recoil = 0.0F;
    private int lastFireSeq = 0;

    public MechShoulderRuntime(
            int sideSign,
            float minYawDeg,
            float maxYawDeg,
            EntityDataAccessor<Byte> missilePhaseAcc,
            EntityDataAccessor<Float> relYawAcc,
            EntityDataAccessor<Float> pitchAcc,
            EntityDataAccessor<Integer> fireSeqAcc,
            EntityDataAccessor<Boolean> chargingAcc
    ) {
        this(sideSign, minYawDeg, maxYawDeg, minYawDeg, maxYawDeg, missilePhaseAcc, relYawAcc, pitchAcc, fireSeqAcc, chargingAcc);
    }

    public MechShoulderRuntime(
            int sideSign,
            float stowedMinYawDeg,
            float stowedMaxYawDeg,
            float anchoredMinYawDeg,
            float anchoredMaxYawDeg,
            EntityDataAccessor<Byte> missilePhaseAcc,
            EntityDataAccessor<Float> relYawAcc,
            EntityDataAccessor<Float> pitchAcc,
            EntityDataAccessor<Integer> fireSeqAcc,
            EntityDataAccessor<Boolean> chargingAcc
    ) {
        this.sideSign = sideSign;
        this.stowedMinYawDeg = stowedMinYawDeg;
        this.stowedMaxYawDeg = stowedMaxYawDeg;
        this.anchoredMinYawDeg = anchoredMinYawDeg;
        this.anchoredMaxYawDeg = anchoredMaxYawDeg;
        this.missilePhaseAcc = missilePhaseAcc;
        this.relYawAcc = relYawAcc;
        this.pitchAcc = pitchAcc;
        this.fireSeqAcc = fireSeqAcc;
        this.chargingAcc = chargingAcc;
    }

    public float minYawDeg(boolean anchored) {
        return anchored ? this.anchoredMinYawDeg : this.stowedMinYawDeg;
    }

    public float maxYawDeg(boolean anchored) {
        return anchored ? this.anchoredMaxYawDeg : this.stowedMaxYawDeg;
    }

    public boolean isMissileLaunching(SynchedEntityData data, MechWeaponKind kind) {
        if (kind != MechWeaponKind.SHOULDER_MISSILE_POD) {
            return false;
        }
        byte phase = data.get(this.missilePhaseAcc);
        return phase == MISSILE_PHASE_OPENING
                || phase == MISSILE_PHASE_ELEVATING
                || phase == MISSILE_PHASE_FIRING;
    }

    public boolean isMissileReady(SynchedEntityData data, MechWeaponKind kind) {
        return kind == MechWeaponKind.SHOULDER_MISSILE_POD
                && data.get(this.missilePhaseAcc) == MISSILE_PHASE_COOLDOWN
                && this.missileCooldown <= 0;
    }

    public void onWeaponSwapped(SynchedEntityData data) {
        data.set(this.chargingAcc, false);
        data.set(this.relYawAcc, 0.0F);
        data.set(this.pitchAcc, 0.0F);
        data.set(this.missilePhaseAcc, MISSILE_PHASE_COOLDOWN);
        this.amChargeTimer = 0;
        this.missileCooldown = 20;
        this.pendingMissileCooldown = MISSILE_COOLDOWN_TICKS;
        this.missileStowTimer = 0;
        this.closedDoorSoundPlayed = false;
        this.salvoRemaining = 0;
        this.salvoFiredCount = 0;
        this.committedSalvoTargetIds.clear();
    }

    public void beginStowing(
            ServerLevel level,
            AbstractModularMechEntity mech,
            SynchedEntityData data,
            int fullCooldownTicks,
            double soundYOffset
    ) {
        byte cur = data.get(this.missilePhaseAcc);
        if (cur == MISSILE_PHASE_STOWING || cur == MISSILE_PHASE_COOLDOWN) {
            return;
        }
        this.pendingMissileCooldown = fullCooldownTicks;
        data.set(this.missilePhaseAcc, MISSILE_PHASE_STOWING);
        this.missileStowTimer = MISSILE_STOW_TICKS;
        this.closedDoorSoundPlayed = false;
        level.playSound(
                null,
                mech.getX(),
                mech.getY() + soundYOffset,
                mech.getZ(),
                SoundEvents.PISTON_CONTRACT,
                SoundSource.HOSTILE,
                0.85F,
                1.05F
        );
    }

    public void tickMissileCoolingAndStow(
            ServerLevel level,
            AbstractModularMechEntity mech,
            SynchedEntityData data,
            MechWeaponKind kind,
            double soundYOffset
    ) {
        if (kind == MechWeaponKind.SHOULDER_MISSILE_POD) {
            byte phase = data.get(this.missilePhaseAcc);
            if (phase == MISSILE_PHASE_COOLDOWN) {
                if (this.missileCooldown > 0) {
                    this.missileCooldown--;
                }
            } else if (phase == MISSILE_PHASE_STOWING) {
                this.missileStowTimer--;
                if (!this.closedDoorSoundPlayed && this.missileStowTimer <= MISSILE_STOW_TICKS / 2) {
                    this.closedDoorSoundPlayed = true;
                    level.playSound(
                            null,
                            mech.getX(),
                            mech.getY() + soundYOffset,
                            mech.getZ(),
                            SoundEvents.IRON_DOOR_CLOSE,
                            SoundSource.HOSTILE,
                            0.95F,
                            0.82F
                    );
                }
                if (this.missileStowTimer <= 0) {
                    data.set(this.missilePhaseAcc, MISSILE_PHASE_COOLDOWN);
                    this.missileCooldown = this.pendingMissileCooldown;
                    this.pendingMissileCooldown = MISSILE_COOLDOWN_TICKS;
                }
            }
        } else if (data.get(this.missilePhaseAcc) != MISSILE_PHASE_COOLDOWN) {
            data.set(this.missilePhaseAcc, MISSILE_PHASE_COOLDOWN);
        }
    }

    public void relaxGimbal(SynchedEntityData data) {
        data.set(this.relYawAcc, Mth.approachDegrees(data.get(this.relYawAcc), 0.0F, 6.0F));
        data.set(this.pitchAcc, Mth.approachDegrees(data.get(this.pitchAcc), 0.0F, 6.0F));
    }

    public void tickClient(SynchedEntityData data, MechWeaponKind kind) {
        this.prevLidOpen = this.lidOpen;
        this.prevPodElev = this.podElev;
        if (kind == MechWeaponKind.SHOULDER_MISSILE_POD) {
            byte phase = data.get(this.missilePhaseAcc);
            switch (phase) {
                case MISSILE_PHASE_OPENING -> {
                    this.lidOpen = Mth.approach(this.lidOpen, 1.0F, 0.19F);
                    this.podElev = Mth.approach(this.podElev, 0.0F, 0.08F);
                }
                case MISSILE_PHASE_ELEVATING, MISSILE_PHASE_FIRING -> {
                    this.lidOpen = 1.0F;
                    this.podElev = Mth.approach(this.podElev, MAX_POD_ELEV_RAD, 0.075F);
                }
                case MISSILE_PHASE_STOWING -> {
                    this.podElev = Mth.approach(this.podElev, 0.0F, 0.085F);
                    if (this.podElev < 0.08F) {
                        this.lidOpen = Mth.approach(this.lidOpen, 0.0F, 0.19F);
                    }
                }
                default -> {
                    this.podElev = Mth.approach(this.podElev, 0.0F, 0.085F);
                    this.lidOpen = Mth.approach(this.lidOpen, 0.0F, 0.19F);
                }
            }
        } else {
            this.lidOpen = 0.0F;
            this.podElev = 0.0F;
        }
        this.prevRelYaw = this.clientRelYaw;
        this.prevPitch = this.clientPitch;
        this.clientRelYaw = Mth.lerp(0.55F, this.clientRelYaw, data.get(this.relYawAcc));
        this.clientPitch = Mth.lerp(0.55F, this.clientPitch, data.get(this.pitchAcc));

        this.prevRecoil = this.recoil;
        int seq = data.get(this.fireSeqAcc);
        if (seq != this.lastFireSeq) {
            this.lastFireSeq = seq;
            this.recoil = 1.0F;
        } else {
            this.recoil = Math.max(0.0F, this.recoil - 0.14F);
        }
    }

    public float getInterpolatedLidOpen(float pt) {
        return Mth.lerp(pt, this.prevLidOpen, this.lidOpen);
    }

    public float getInterpolatedPodElev(float pt) {
        return Mth.lerp(pt, this.prevPodElev, this.podElev);
    }

    public float getInterpolatedRelYaw(float pt) {
        return Mth.lerp(pt, this.prevRelYaw, this.clientRelYaw);
    }

    public float getInterpolatedPitch(float pt) {
        return Mth.lerp(pt, this.prevPitch, this.clientPitch);
    }

    public float getInterpolatedRecoil(float pt) {
        return Mth.lerp(pt, this.prevRecoil, this.recoil);
    }
}
