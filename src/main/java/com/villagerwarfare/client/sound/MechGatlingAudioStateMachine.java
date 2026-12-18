package com.villagerwarfare.client.sound;

/**
 * Pure-Java client-side state machine coordinating continuous, gap-free transitions across all
 * six-barrel Gatling acoustic stages (single native 1.0x spin-up, full-RPM spin-hold bridge,
 * ignition + continuous fire loop, and momentum-scaled spin-down).
 * <p>
 * Kept free of Minecraft/OpenAL imports so transition logic and timing invariants can be exercised
 * deterministically outside a live client.
 */
final class MechGatlingAudioStateMachine {
    enum Stage {
        IDLE,
        SPINUP,
        SPIN_HOLD,
        FIRING,
        SPINDOWN
    }

    enum Layer {
        SPINUP,
        SPIN_HOLD,
        IGNITION,
        FIRE,
        SPINDOWN
    }

    interface AudioSink {
        boolean isLayerActive(Layer layer);

        default boolean isLayerPlaybackStarted(Layer layer) {
            return this.isLayerActive(layer);
        }

        void startOrResume(Layer layer, boolean looping, float startVolume, float targetVolume, int fadeTicks, float pitch);

        void updateActive(Layer layer, float targetVolume, float volumeStep, float targetPitch, float pitchStep);

        void fadeOut(Layer layer, int fadeTicks);

        void replaceAndStart(Layer layer, boolean looping, float startVolume, float targetVolume, int fadeTicks, float pitch);

        /**
         * Holds fade-out countdowns on outgoing layers until at least one of {@code incoming} has
         * actually started OpenAL playback (bounded by a sink timeout), preventing silence if an
         * uncached buffer is decoding asynchronously.
         */
        default void holdFadeOutsUntilStarted(Layer... incoming) {
        }

        void stopAll();
    }

    // gatling_spinup.ogg contains the 1.17s native spin-up core plus a seamless full-RPM tail to 1.45s.
    // Server spin-up is 24 real ticks (1.20s), and handleFiring() runs before handleSpinning(), so
    // normal 24-tick firing transitions directly SPINUP -> FIRING with 250ms of tail remaining. Any
    // longer wait (odd tick-1 parity, gimbal slew, lag, dual-arm stagger) hands off to SPIN_HOLD at
    // 1.20s (250ms before EOF) without ever replaying the spin-up ramp.
    static final long SPINUP_HANDOFF_MS = 1200L;
    static final long SPINUP_CLIP_DURATION_MS = 1450L;
    static final long SPINUP_TAIL_MARGIN_MS = 50L;
    static final long SPINUP_GRACE_MARGIN_MS = 100L;
    static final long MAX_PENDING_START_MS = 1000L;
    static final float SPINUP_NOMINAL_MS = 1200.0F;
    static final long SPINDOWN_DURATION_MS = 1800L;
    static final long MIN_SPINUP_FOR_SPINDOWN_MS = 150L;
    static final long IGNITION_COOLDOWN_MS = 200L;

    // Combat goals run at 10 Hz (every 2 server ticks = 100ms), so 3 ticks (150ms) absorbs a single
    // goal-tick firing dropout during target sweep without chattering FIRING -> SPIN_HOLD -> FIRING.
    // Spin-up/hold keeps a 2-tick (100ms) grace so 1200ms + 100ms still leaves 150ms of tail for
    // the 3-tick crossfade into SPINDOWN before EOF at 1450ms.
    static final int FIRING_STOP_GRACE_TICKS = 3;
    static final int SPIN_STOP_GRACE_TICKS = 2;
    static final int CROSSFADE_TICKS = 3;
    static final int FIRE_WITH_IGNITION_FADEIN_TICKS = 5;
    static final int REENGAGE_FADE_TICKS = 2;
    static final int SPINDOWN_FROM_FIRE_FADE_TICKS = 3;
    static final int SPINDOWN_FROM_SPIN_FADE_TICKS = 4;

    // Kept <= 1.0F so SoundEngine.calculateVolume() does not silently clip them and every event shares
    // the exact same attenuation_distance (56 blocks) declared in sounds.json.
    static final float SPINUP_VOL = 0.92F;
    static final float SPINUP_REENGAGE_START_VOL = 0.55F;
    static final float SPIN_HOLD_VOL = 0.92F;
    static final float SPIN_HOLD_START_VOL = 0.35F;
    static final float FIRE_SINGLE_VOL = 0.90F;
    static final float FIRE_DUAL_VOL = 1.00F;
    static final float FIRE_START_VOL = 0.20F;
    static final float IGNITION_SINGLE_VOL = 0.72F;
    static final float IGNITION_DUAL_VOL = 0.78F;
    static final float SPINDOWN_MIN_VOL = 0.45F;
    static final float SPINDOWN_MAX_VOL = 0.88F;
    static final float SPINDOWN_FROM_FIRE_START_RATIO = 0.45F;
    static final float SPINDOWN_FROM_SPIN_START_RATIO = 0.25F;
    static final float SPINDOWN_MIN_PITCH = 0.86F;
    static final float SPINDOWN_MAX_PITCH = 0.98F;

    private Stage stage = Stage.IDLE;
    private boolean audible = false;
    private long timeMs = 0L;
    private long spinupElapsedMs = 0L;
    private long spinupDrivenMs = 0L;
    private long spinupPendingMs = 0L;
    private long spindownElapsedMs = 0L;
    private long currentSpindownDurationMs = SPINDOWN_DURATION_MS;
    private long lastIgnitionMs = -IGNITION_COOLDOWN_MS;
    private int holdGraceTicks = 0;
    private int idleTicks = 0;
    private float spinEnergy = 0.0F;

    Stage getStage() {
        return this.stage;
    }

    long getSpinupElapsedMs() {
        return this.spinupElapsedMs;
    }

    float getSpinEnergy() {
        return this.spinEnergy;
    }

    boolean isAudible() {
        return this.audible;
    }

    boolean canPrune() {
        return this.stage == Stage.IDLE && this.idleTicks > 10;
    }

    void tick(
            boolean firing,
            boolean spinningUp,
            int firingCount,
            float heatRatio,
            boolean inStartRange,
            boolean inKeepRange,
            long deltaMs,
            AudioSink sink
    ) {
        boolean effectivelySpinning = !firing && spinningUp;
        long dt = Math.max(0L, deltaMs);
        this.timeMs += dt;

        boolean justEnteredRange = false;
        if (!this.audible) {
            if (!inStartRange) {
                this.tickInaudible(firing, effectivelySpinning, dt);
                return;
            }
            this.audible = true;
            justEnteredRange = true;
        } else if (!inKeepRange) {
            this.audible = false;
            sink.stopAll();
            this.tickInaudible(firing, effectivelySpinning, dt);
            return;
        }

        if (firing) {
            this.handleFiring(firingCount, heatRatio, justEnteredRange, sink);
            return;
        }
        if (effectivelySpinning) {
            this.handleSpinning(dt, sink);
            return;
        }
        this.handleIdle(dt, sink);
    }

    private void tickInaudible(boolean firing, boolean effectivelySpinning, long dt) {
        if (firing) {
            this.stage = Stage.FIRING;
            this.idleTicks = 0;
            this.holdGraceTicks = 0;
            this.spinEnergy = 1.0F;
        } else if (effectivelySpinning) {
            this.idleTicks = 0;
            this.holdGraceTicks = 0;
            if (this.stage == Stage.IDLE || this.stage == Stage.SPINDOWN) {
                this.stage = Stage.SPINUP;
                this.spinupElapsedMs = 0L;
                this.spinupDrivenMs = 0L;
                this.spinupPendingMs = 0L;
            } else if (this.stage == Stage.SPINUP) {
                this.spinupElapsedMs += dt;
                this.spinupDrivenMs += dt;
                this.spinEnergy = Math.max(this.spinEnergy, clamp01(this.spinupDrivenMs / SPINUP_NOMINAL_MS));
                if (this.spinupElapsedMs >= SPINUP_HANDOFF_MS) {
                    this.stage = Stage.SPIN_HOLD;
                    this.spinEnergy = 1.0F;
                }
            } else if (this.stage == Stage.FIRING) {
                this.stage = Stage.SPIN_HOLD;
                this.spinEnergy = 1.0F;
            }
        } else {
            this.holdGraceTicks = 0;
            this.idleTicks++;
            this.stage = Stage.IDLE;
            this.spinEnergy = 0.0F;
        }
    }

    private void handleFiring(int firingCount, float heatRatio, boolean justEnteredRange, AudioSink sink) {
        this.idleTicks = 0;
        this.holdGraceTicks = 0;
        this.spinEnergy = 1.0F;

        float targetFireVol = firingCount >= 2 ? FIRE_DUAL_VOL : FIRE_SINGLE_VOL;
        float targetPitch = 0.99F + clamp01(heatRatio) * 0.04F;

        if (this.stage != Stage.FIRING) {
            Stage prev = this.stage;
            this.stage = Stage.FIRING;
            int outFade = prev == Stage.SPINDOWN ? REENGAGE_FADE_TICKS : CROSSFADE_TICKS;
            fadeOutExcept(sink, Layer.FIRE, outFade);

            boolean playIgnition = !justEnteredRange && (this.timeMs - this.lastIgnitionMs >= IGNITION_COOLDOWN_MS);
            if (playIgnition) {
                float ignVol = firingCount >= 2 ? IGNITION_DUAL_VOL : IGNITION_SINGLE_VOL;
                sink.replaceAndStart(Layer.IGNITION, false, ignVol, ignVol, 0, 1.0F);
                this.lastIgnitionMs = this.timeMs;
                sink.startOrResume(Layer.FIRE, true, FIRE_START_VOL, targetFireVol, FIRE_WITH_IGNITION_FADEIN_TICKS, targetPitch);
                sink.holdFadeOutsUntilStarted(Layer.IGNITION, Layer.FIRE);
            } else {
                sink.startOrResume(Layer.FIRE, true, targetFireVol, targetFireVol, 0, targetPitch);
                sink.holdFadeOutsUntilStarted(Layer.FIRE);
            }
        } else if (!sink.isLayerActive(Layer.FIRE)) {
            sink.startOrResume(Layer.FIRE, true, targetFireVol, targetFireVol, 0, targetPitch);
        } else {
            sink.updateActive(Layer.FIRE, targetFireVol, 0.08F, targetPitch, 0.02F);
        }
    }

    private void handleSpinning(long dt, AudioSink sink) {
        this.idleTicks = 0;

        switch (this.stage) {
            case FIRING -> {
                boolean hasFire = sink.isLayerActive(Layer.FIRE);
                if (hasFire) {
                    this.holdGraceTicks++;
                    if (this.holdGraceTicks < FIRING_STOP_GRACE_TICKS) {
                        return;
                    }
                }
                this.stage = Stage.SPIN_HOLD;
                this.holdGraceTicks = 0;
                this.spinEnergy = 1.0F;
                fadeOutExcept(sink, Layer.SPIN_HOLD, CROSSFADE_TICKS);
                float startVol = hasFire ? SPIN_HOLD_START_VOL : SPIN_HOLD_VOL;
                int fadeIn = hasFire ? CROSSFADE_TICKS : 0;
                sink.startOrResume(Layer.SPIN_HOLD, true, startVol, SPIN_HOLD_VOL, fadeIn, 1.0F);
                sink.holdFadeOutsUntilStarted(Layer.SPIN_HOLD);
            }
            case IDLE, SPINDOWN -> {
                boolean fromSpindown = this.stage == Stage.SPINDOWN && sink.isLayerActive(Layer.SPINDOWN);
                this.stage = Stage.SPINUP;
                this.spinupElapsedMs = 0L;
                this.spinupDrivenMs = 0L;
                this.spinupPendingMs = 0L;
                this.holdGraceTicks = 0;
                fadeOutExcept(sink, Layer.SPINUP, REENGAGE_FADE_TICKS);
                float startVol = fromSpindown ? SPINUP_REENGAGE_START_VOL : SPINUP_VOL;
                int fadeIn = fromSpindown ? REENGAGE_FADE_TICKS : 0;
                sink.replaceAndStart(Layer.SPINUP, false, startVol, SPINUP_VOL, fadeIn, 1.0F);
                sink.holdFadeOutsUntilStarted(Layer.SPINUP);
            }
            case SPINUP -> {
                boolean spinupActive = sink.isLayerActive(Layer.SPINUP);
                this.advanceSpinupClock(dt, spinupActive, sink.isLayerPlaybackStarted(Layer.SPINUP), true);
                if (this.spinupElapsedMs >= SPINUP_HANDOFF_MS || !spinupActive) {
                    this.stage = Stage.SPIN_HOLD;
                    this.spinEnergy = 1.0F;
                    boolean spinupHasTail = spinupActive && this.spinupElapsedMs < SPINUP_CLIP_DURATION_MS - SPINUP_TAIL_MARGIN_MS;
                    if (spinupActive) {
                        sink.fadeOut(Layer.SPINUP, CROSSFADE_TICKS);
                    }
                    float startVol = spinupHasTail ? SPIN_HOLD_START_VOL : SPIN_HOLD_VOL;
                    int fadeIn = spinupHasTail ? CROSSFADE_TICKS : 0;
                    sink.startOrResume(Layer.SPIN_HOLD, true, startVol, SPIN_HOLD_VOL, fadeIn, 1.0F);
                    sink.holdFadeOutsUntilStarted(Layer.SPIN_HOLD);
                }
            }
            case SPIN_HOLD -> {
                this.spinEnergy = 1.0F;
                if (!sink.isLayerActive(Layer.SPIN_HOLD)) {
                    sink.startOrResume(Layer.SPIN_HOLD, true, SPIN_HOLD_VOL, SPIN_HOLD_VOL, 0, 1.0F);
                }
            }
        }
    }

    private void handleIdle(long dt, AudioSink sink) {
        this.holdGraceTicks = 0;
        this.idleTicks++;

        if (this.stage == Stage.IDLE) {
            return;
        }
        if (this.stage == Stage.SPINDOWN) {
            this.spindownElapsedMs += dt;
            long dur = Math.max(1L, this.currentSpindownDurationMs);
            this.spinEnergy = Math.max(0.0F, this.spinEnergy - (dt / (float) dur));
            if (this.spindownElapsedMs >= dur || !sink.isLayerActive(Layer.SPINDOWN)) {
                this.stage = Stage.IDLE;
                this.spinEnergy = 0.0F;
            }
            return;
        }

        boolean spinupActive = sink.isLayerActive(Layer.SPINUP);
        if (this.stage == Stage.SPINUP) {
            this.advanceSpinupClock(dt, spinupActive, sink.isLayerPlaybackStarted(Layer.SPINUP), false);
        }

        boolean hasFire = sink.isLayerActive(Layer.FIRE);
        boolean hasSpinHold = sink.isLayerActive(Layer.SPIN_HOLD);
        boolean spinupHasGraceTail = spinupActive && this.spinupElapsedMs < SPINUP_CLIP_DURATION_MS - SPINUP_GRACE_MARGIN_MS;
        boolean spinupHasCrossfadeTail = spinupActive && this.spinupElapsedMs < SPINUP_CLIP_DURATION_MS - SPINUP_TAIL_MARGIN_MS;
        int graceTicks = this.stage == Stage.FIRING ? FIRING_STOP_GRACE_TICKS : SPIN_STOP_GRACE_TICKS;
        boolean canHoldGrace = switch (this.stage) {
            case FIRING -> hasFire;
            case SPIN_HOLD -> hasSpinHold || hasFire;
            case SPINUP -> spinupHasGraceTail;
            default -> false;
        };
        if (canHoldGrace && this.idleTicks < graceTicks) {
            return;
        }

        Stage prevStage = this.stage;
        boolean wasSpinupOnly = prevStage == Stage.SPINUP;
        boolean shouldPlaySpindown = !wasSpinupOnly || this.spinupDrivenMs >= MIN_SPINUP_FOR_SPINDOWN_MS;
        boolean hasOutgoing = hasFire || hasSpinHold || spinupHasCrossfadeTail;
        fadeOutExcept(sink, Layer.SPINDOWN, CROSSFADE_TICKS);

        if (shouldPlaySpindown) {
            this.stage = Stage.SPINDOWN;
            this.spindownElapsedMs = 0L;
            float energy = wasSpinupOnly ? clamp01(this.spinupDrivenMs / SPINUP_NOMINAL_MS) : 1.0F;
            this.spinEnergy = energy;
            float targetVol = SPINDOWN_MIN_VOL + (SPINDOWN_MAX_VOL - SPINDOWN_MIN_VOL) * energy;
            float pitch = SPINDOWN_MIN_PITCH + (SPINDOWN_MAX_PITCH - SPINDOWN_MIN_PITCH) * energy;
            this.currentSpindownDurationMs = Math.round(SPINDOWN_DURATION_MS / pitch);
            boolean fromFiring = prevStage == Stage.FIRING && hasFire;
            float startRatio = fromFiring ? SPINDOWN_FROM_FIRE_START_RATIO : SPINDOWN_FROM_SPIN_START_RATIO;
            int fadeTicks = fromFiring ? SPINDOWN_FROM_FIRE_FADE_TICKS : SPINDOWN_FROM_SPIN_FADE_TICKS;
            float startVol = hasOutgoing ? targetVol * startRatio : targetVol;
            int fadeIn = hasOutgoing ? fadeTicks : 0;
            sink.replaceAndStart(Layer.SPINDOWN, false, startVol, targetVol, fadeIn, pitch);
            sink.holdFadeOutsUntilStarted(Layer.SPINDOWN);
        } else {
            this.stage = Stage.IDLE;
            this.spinEnergy = 0.0F;
        }
    }

    private void advanceSpinupClock(long dt, boolean spinupActive, boolean playbackStarted, boolean driven) {
        if (!spinupActive) {
            return;
        }
        if (playbackStarted) {
            this.spinupPendingMs = 0L;
            this.spinupElapsedMs += dt;
            if (driven) {
                this.spinupDrivenMs += dt;
                this.spinEnergy = Math.max(this.spinEnergy, clamp01(this.spinupDrivenMs / SPINUP_NOMINAL_MS));
            }
            return;
        }
        // Buffer is still decoding asynchronously; wait up to MAX_PENDING_START_MS before advancing
        // so a reload decode stall does not cut off the ramp early or wedge the state machine.
        this.spinupPendingMs += dt;
        if (this.spinupPendingMs >= MAX_PENDING_START_MS) {
            this.spinupElapsedMs += dt;
            if (driven) {
                this.spinupDrivenMs += dt;
                this.spinEnergy = Math.max(this.spinEnergy, clamp01(this.spinupDrivenMs / SPINUP_NOMINAL_MS));
            }
        }
    }

    private static void fadeOutExcept(AudioSink sink, Layer keep, int fadeTicks) {
        for (Layer layer : Layer.values()) {
            if (layer != keep) {
                sink.fadeOut(layer, fadeTicks);
            }
        }
    }

    private static float clamp01(float value) {
        return value <= 0.0F ? 0.0F : Math.min(1.0F, value);
    }
}
