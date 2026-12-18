package com.villagerwarfare.client.sound;

import com.villagerwarfare.client.sound.MechGatlingAudioStateMachine.AudioSink;
import com.villagerwarfare.client.sound.MechGatlingAudioStateMachine.Layer;
import com.villagerwarfare.entity.mech.AbstractModularMechEntity;
import com.villagerwarfare.registry.ModSounds;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.resources.sounds.AbstractTickableSoundInstance;
import net.minecraft.client.resources.sounds.Sound;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.client.sounds.SoundBufferLibrary;
import net.minecraft.client.sounds.SoundEngine;
import net.minecraft.client.sounds.SoundManager;
import net.minecraft.client.sounds.WeighedSoundEvents;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.sound.PlaySoundSourceEvent;
import net.neoforged.neoforge.client.event.sound.SoundEngineLoadEvent;

/**
 * Manages client-side rotary Gatling acoustics (single native 1.0x spin-up matched to
 * {@link AbstractModularMechEntity#getGatlingSpinupDurationSec()}, seamless full-RPM spin-hold
 * bridge, ignition + continuous firing loop, and momentum-scaled coast-down) across all modular
 * mechs using a single authoritative state machine per entity.
 */
public final class MechGatlingSoundController {
    private static final double AUDIBLE_START_RANGE_SQR = 56.0D * 56.0D;
    private static final double AUDIBLE_KEEP_RANGE_SQR = 64.0D * 64.0D;
    private static final long DEFAULT_TICK_MS = 50L;
    private static final int MAX_WAIT_FOR_START_TICKS = 20;
    private static final Map<Integer, MechAudioEntry> MECH_STATES = new HashMap<>();
    private static long lastUnpausedMs = -1L;
    private static boolean soundBufferFieldsResolved = false;
    private static Field soundBuffersField;
    private static Field soundEngineLoadedField;

    private MechGatlingSoundController() {
    }

    /**
     * Re-preloads the five Gatling buffers after every {@link SoundEngine#reload()} (such as an OS
     * audio device switch), because vanilla {@code SoundEngine.loadLibrary()} clears its preload
     * queue after the initial startup load.
     */
    public static void onSoundEngineLoad(SoundEngineLoadEvent event) {
        SoundEngine engine = event.getEngine();
        if (!isSoundEngineLoaded(engine)) {
            return;
        }
        SoundManager manager = engine.soundManager;
        if (manager == null) {
            return;
        }
        List<Sound> toPreload = new ArrayList<>(Layer.values().length);
        RandomSource random = SoundInstance.createUnseededRandom();
        for (Layer layer : Layer.values()) {
            WeighedSoundEvents weighed = manager.getSoundEvent(soundIdFor(layer));
            if (weighed == null) {
                continue;
            }
            Sound sound = weighed.getSound(random);
            if (sound != null
                    && sound != SoundManager.EMPTY_SOUND
                    && sound != SoundManager.INTENTIONALLY_EMPTY_SOUND) {
                toPreload.add(sound);
            }
        }
        if (!toPreload.isEmpty()) {
            preloadBuffers(engine, toPreload);
        }
    }

    /**
     * Fires on the Sound engine thread immediately after {@code Channel.attachStaticBuffer} and
     * {@code Channel.play()}. Tracks actual playback start and halts layers that were stopped while
     * their buffer was still decoding.
     */
    public static void onPlaySoundSource(PlaySoundSourceEvent event) {
        if (event.getSound() instanceof GatlingLayerSound layerSound) {
            if (layerSound.isTerminated()) {
                event.getChannel().stop();
            } else {
                layerSound.markPlaybackStarted();
            }
        }
    }

    private static void resolveSoundBufferFields() {
        if (soundBufferFieldsResolved) {
            return;
        }
        soundBufferFieldsResolved = true;
        try {
            Field buffers = SoundEngine.class.getDeclaredField("soundBuffers");
            buffers.setAccessible(true);
            Field loaded = SoundEngine.class.getDeclaredField("loaded");
            loaded.setAccessible(true);
            soundBuffersField = buffers;
            soundEngineLoadedField = loaded;
        } catch (ReflectiveOperationException ignored) {
            soundBuffersField = null;
            soundEngineLoadedField = null;
        }
    }

    private static boolean isSoundEngineLoaded(SoundEngine engine) {
        resolveSoundBufferFields();
        if (soundEngineLoadedField == null) {
            return false;
        }
        try {
            return soundEngineLoadedField.getBoolean(engine);
        } catch (ReflectiveOperationException ignored) {
            return false;
        }
    }

    private static void preloadBuffers(SoundEngine engine, List<Sound> sounds) {
        if (soundBuffersField == null) {
            return;
        }
        try {
            if (soundBuffersField.get(engine) instanceof SoundBufferLibrary library) {
                library.preload(sounds);
            }
        } catch (ReflectiveOperationException ignored) {
            // Deferred crossfade hold via PlaySoundSourceEvent still bridges async decode if unavailable.
        }
    }

    public static void onClientTick(ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        ClientLevel level = mc.level;
        if (level == null) {
            MECH_STATES.clear();
            lastUnpausedMs = -1L;
            return;
        }
        if (mc.isPaused()) {
            // Freeze elapsed wall-clock tracking in lockstep with OpenAL pause().
            lastUnpausedMs = -1L;
            return;
        }

        long nowMs = Util.getMillis();
        // Default to one 20 Hz tick after unpausing because Minecraft.setScreen(null) resumes OpenAL
        // before mc.isPaused() clears at the end of runTick(); brand-new spin-ups reset elapsed to 0.
        long deltaMs = lastUnpausedMs < 0L ? DEFAULT_TICK_MS : Math.max(0L, nowMs - lastUnpausedMs);
        lastUnpausedMs = nowMs;

        boolean muted = mc.options.getSoundSourceVolume(SoundSource.MASTER) <= 0.0F
                || mc.options.getSoundSourceVolume(SoundSource.HOSTILE) <= 0.0F;
        if (muted) {
            if (!MECH_STATES.isEmpty()) {
                for (MechAudioEntry entry : MECH_STATES.values()) {
                    entry.sink.stopAll();
                }
                MECH_STATES.clear();
            }
            return;
        }

        SoundManager soundManager = mc.getSoundManager();
        Vec3 camPos = mc.gameRenderer.getMainCamera().getPosition();

        for (MechAudioEntry entry : MECH_STATES.values()) {
            entry.seenThisTick = false;
        }

        for (Entity entity : level.entitiesForRendering()) {
            if (!(entity instanceof AbstractModularMechEntity mech)) {
                continue;
            }
            if (!mech.isAlive() || mech.isRemoved() || mech.isGatlingSoundSuppressed()) {
                continue;
            }

            boolean firing = mech.isAnyGatlingFiringClient();
            boolean spinningUp = !firing && mech.isAnyGatlingSpinningUpClient();
            MechAudioEntry entry = MECH_STATES.get(mech.getId());
            if (!firing && !spinningUp && entry == null) {
                continue;
            }
            if (entry == null) {
                entry = new MechAudioEntry(mech, soundManager);
                MECH_STATES.put(mech.getId(), entry);
            } else if (!entry.sink.isBoundTo(mech)) {
                entry.sink.stopAll();
                entry = new MechAudioEntry(mech, soundManager);
                MECH_STATES.put(mech.getId(), entry);
            } else {
                entry.sink.setSoundManager(soundManager);
            }
            entry.seenThisTick = true;
            entry.sink.prune();

            double distSqr = mech.getGatlingSoundAnchorClient().distanceToSqr(camPos);
            boolean inStartRange = distSqr <= AUDIBLE_START_RANGE_SQR;
            boolean inKeepRange = distSqr <= AUDIBLE_KEEP_RANGE_SQR;

            entry.machine.tick(
                    firing,
                    spinningUp,
                    mech.getFiringGatlingCountClient(),
                    mech.getMaxGatlingHeatRatioClient(),
                    inStartRange,
                    inKeepRange,
                    deltaMs,
                    entry.sink
            );
        }

        Iterator<Map.Entry<Integer, MechAudioEntry>> it = MECH_STATES.entrySet().iterator();
        while (it.hasNext()) {
            MechAudioEntry entry = it.next().getValue();
            if (!entry.seenThisTick) {
                entry.sink.stopAll();
                it.remove();
            } else {
                entry.sink.prune();
                if (entry.machine.canPrune() && !entry.sink.hasAnySound()) {
                    it.remove();
                }
            }
        }
    }

    private static SoundEvent soundEventFor(Layer layer) {
        return switch (layer) {
            case SPINUP -> ModSounds.MECH_GATLING_SPINUP.get();
            case SPIN_HOLD -> ModSounds.MECH_GATLING_SPIN_HOLD.get();
            case IGNITION -> ModSounds.MECH_GATLING_IGNITION.get();
            case FIRE -> ModSounds.MECH_GATLING_FIRE.get();
            case SPINDOWN -> ModSounds.MECH_GATLING_SPINDOWN.get();
        };
    }

    private static ResourceLocation soundIdFor(Layer layer) {
        return switch (layer) {
            case SPINUP -> ModSounds.MECH_GATLING_SPINUP.getId();
            case SPIN_HOLD -> ModSounds.MECH_GATLING_SPIN_HOLD.getId();
            case IGNITION -> ModSounds.MECH_GATLING_IGNITION.getId();
            case FIRE -> ModSounds.MECH_GATLING_FIRE.getId();
            case SPINDOWN -> ModSounds.MECH_GATLING_SPINDOWN.getId();
        };
    }

    private static final class MechAudioEntry {
        final MechGatlingAudioStateMachine machine = new MechGatlingAudioStateMachine();
        final SoundManagerSink sink;
        boolean seenThisTick = false;

        MechAudioEntry(AbstractModularMechEntity mech, SoundManager soundManager) {
            this.sink = new SoundManagerSink(mech, soundManager);
        }
    }

    private static final class SoundManagerSink implements AudioSink {
        private final EnumMap<Layer, GatlingLayerSound> slots = new EnumMap<>(Layer.class);
        private final List<GatlingLayerSound> fadingOut = new ArrayList<>();
        private AbstractModularMechEntity mech;
        private SoundManager soundManager;

        SoundManagerSink(AbstractModularMechEntity mech, SoundManager soundManager) {
            this.mech = mech;
            this.soundManager = soundManager;
        }

        boolean isBoundTo(AbstractModularMechEntity candidate) {
            return this.mech == candidate;
        }

        void setSoundManager(SoundManager soundManager) {
            this.soundManager = soundManager;
        }

        void prune() {
            Iterator<Map.Entry<Layer, GatlingLayerSound>> slotIt = this.slots.entrySet().iterator();
            while (slotIt.hasNext()) {
                GatlingLayerSound s = slotIt.next().getValue();
                if (!this.isHandleAlive(s)) {
                    slotIt.remove();
                }
            }
            this.fadingOut.removeIf(s -> !this.isHandleAlive(s));
        }

        boolean hasAnySound() {
            return !this.slots.isEmpty() || !this.fadingOut.isEmpty();
        }

        private boolean isHandleAlive(GatlingLayerSound sound) {
            return sound != null && !sound.isStopped() && this.soundManager.isActive(sound);
        }

        @Override
        public boolean isLayerActive(Layer layer) {
            GatlingLayerSound sound = this.slots.get(layer);
            if (!this.isHandleAlive(sound)) {
                this.slots.remove(layer);
                return false;
            }
            return true;
        }

        @Override
        public boolean isLayerPlaybackStarted(Layer layer) {
            GatlingLayerSound sound = this.slots.get(layer);
            return this.isHandleAlive(sound) && sound.hasPlaybackStarted();
        }

        @Override
        public void startOrResume(Layer layer, boolean looping, float startVolume, float targetVolume, int fadeTicks, float pitch) {
            GatlingLayerSound existing = this.slots.get(layer);
            if (this.isHandleAlive(existing)) {
                existing.resumeFadeIn(targetVolume, fadeTicks, pitch);
                return;
            }
            this.slots.remove(layer);
            GatlingLayerSound created = new GatlingLayerSound(
                    this.mech, soundEventFor(layer), looping, startVolume, targetVolume, fadeTicks, pitch
            );
            this.soundManager.play(created);
            if (this.isHandleAlive(created)) {
                this.slots.put(layer, created);
            }
        }

        @Override
        public void updateActive(Layer layer, float targetVolume, float volumeStep, float targetPitch, float pitchStep) {
            GatlingLayerSound sound = this.slots.get(layer);
            if (this.isHandleAlive(sound)) {
                sound.setSteadyTargets(targetVolume, volumeStep, targetPitch, pitchStep);
            }
        }

        @Override
        public void fadeOut(Layer layer, int fadeTicks) {
            GatlingLayerSound sound = this.slots.get(layer);
            if (this.isHandleAlive(sound)) {
                sound.beginFadeOut(fadeTicks);
            } else {
                this.slots.remove(layer);
            }
        }

        @Override
        public void replaceAndStart(Layer layer, boolean looping, float startVolume, float targetVolume, int fadeTicks, float pitch) {
            GatlingLayerSound existing = this.slots.remove(layer);
            if (this.isHandleAlive(existing)) {
                existing.beginFadeOut(Math.max(1, fadeTicks > 0 ? fadeTicks : 2));
                this.fadingOut.add(existing);
            }
            GatlingLayerSound created = new GatlingLayerSound(
                    this.mech, soundEventFor(layer), looping, startVolume, targetVolume, fadeTicks, pitch
            );
            this.soundManager.play(created);
            if (this.isHandleAlive(created)) {
                this.slots.put(layer, created);
                if (this.isHandleAlive(existing)) {
                    existing.setWaitForStart(List.of(created));
                }
            }
        }

        @Override
        public void holdFadeOutsUntilStarted(Layer... incoming) {
            if (incoming == null || incoming.length == 0) {
                return;
            }
            boolean anyStarted = false;
            List<GatlingLayerSound> targets = new ArrayList<>(incoming.length);
            for (Layer layer : incoming) {
                GatlingLayerSound candidate = this.slots.get(layer);
                if (this.isHandleAlive(candidate) && !candidate.isFadingOut()) {
                    if (candidate.hasPlaybackStarted()) {
                        anyStarted = true;
                        break;
                    }
                    targets.add(candidate);
                }
            }
            if (!anyStarted && targets.isEmpty()) {
                return;
            }
            for (GatlingLayerSound sound : this.slots.values()) {
                if (this.isHandleAlive(sound) && sound.isFadingOut() && !targets.contains(sound)) {
                    sound.setWaitForStart(anyStarted ? null : targets);
                }
            }
            for (GatlingLayerSound sound : this.fadingOut) {
                if (this.isHandleAlive(sound) && sound.isFadingOut() && !targets.contains(sound)) {
                    sound.setWaitForStart(anyStarted ? null : targets);
                }
            }
        }

        @Override
        public void stopAll() {
            for (GatlingLayerSound sound : this.slots.values()) {
                this.stopHandle(sound);
            }
            this.slots.clear();
            for (GatlingLayerSound sound : this.fadingOut) {
                this.stopHandle(sound);
            }
            this.fadingOut.clear();
        }

        private void stopHandle(GatlingLayerSound sound) {
            if (sound == null) {
                return;
            }
            if (!sound.isStopped()) {
                sound.forceStop();
            }
            if (this.soundManager.isActive(sound)) {
                this.soundManager.stop(sound);
            }
        }
    }

    /**
     * Controller-driven tickable layer sound using equal-power sine fade-in and cosine fade-out.
     * Never transitions or stops on its own (except when the owning mech dies, is removed, or is
     * suppressed), preventing divergence between individual layer instances and the state machine.
     */
    static final class GatlingLayerSound extends AbstractTickableSoundInstance {
        private final AbstractModularMechEntity mech;
        private boolean fading;
        private boolean stopWhenSilent;
        private int fadeTicksElapsed;
        private int fadeDurationTicks;
        private float fadeStartVolume;
        private float fadeTargetVolume;
        private float steadyTargetVolume;
        private float volumeStep = 0.08F;
        private float targetPitch;
        private float pitchStep = 0.02F;
        private volatile boolean playbackStarted;
        private volatile boolean terminated;
        private List<GatlingLayerSound> waitForStart;
        private int waitForStartTicks;

        GatlingLayerSound(
                AbstractModularMechEntity mech,
                SoundEvent soundEvent,
                boolean looping,
                float startVolume,
                float targetVolume,
                int fadeTicks,
                float pitch
        ) {
            super(soundEvent, SoundSource.HOSTILE, SoundInstance.createUnseededRandom());
            this.mech = mech;
            this.looping = looping;
            this.delay = 0;
            this.steadyTargetVolume = targetVolume;
            this.targetPitch = pitch;
            this.pitch = pitch;
            if (fadeTicks > 0 && Math.abs(targetVolume - startVolume) > 1.0E-4F) {
                this.volume = startVolume;
                this.fadeStartVolume = startVolume;
                this.fadeTargetVolume = targetVolume;
                this.fadeTicksElapsed = 0;
                this.fadeDurationTicks = fadeTicks;
                this.fading = true;
            } else {
                this.volume = targetVolume;
                this.fading = false;
            }
            this.stopWhenSilent = false;
            this.syncPosition();
        }

        @Override
        public boolean canStartSilent() {
            return true;
        }

        void resumeFadeIn(float targetVolume, int fadeTicks, float pitch) {
            this.steadyTargetVolume = targetVolume;
            this.targetPitch = pitch;
            this.stopWhenSilent = false;
            this.waitForStart = null;
            this.waitForStartTicks = 0;
            if (fadeTicks > 0 && Math.abs(targetVolume - this.volume) > 1.0E-4F) {
                this.fadeStartVolume = this.volume;
                this.fadeTargetVolume = targetVolume;
                this.fadeTicksElapsed = 0;
                this.fadeDurationTicks = fadeTicks;
                this.fading = true;
            } else {
                this.volume = targetVolume;
                this.fading = false;
            }
        }

        void setSteadyTargets(float targetVolume, float volumeStep, float targetPitch, float pitchStep) {
            this.steadyTargetVolume = targetVolume;
            this.volumeStep = volumeStep;
            this.targetPitch = targetPitch;
            this.pitchStep = pitchStep;
            if (this.fading && !this.stopWhenSilent) {
                this.fadeTargetVolume = targetVolume;
            }
        }

        void beginFadeOut(int fadeTicks) {
            if (this.stopWhenSilent) {
                return;
            }
            this.stopWhenSilent = true;
            this.fading = true;
            this.fadeStartVolume = this.volume;
            this.fadeTargetVolume = 0.0F;
            this.fadeTicksElapsed = 0;
            this.fadeDurationTicks = Math.max(1, fadeTicks);
        }

        boolean isFadingOut() {
            return this.stopWhenSilent;
        }

        boolean hasPlaybackStarted() {
            return this.playbackStarted;
        }

        void markPlaybackStarted() {
            this.playbackStarted = true;
        }

        boolean isTerminated() {
            return this.terminated;
        }

        void setWaitForStart(List<GatlingLayerSound> targets) {
            if (!this.stopWhenSilent) {
                return;
            }
            this.waitForStart = (targets == null || targets.isEmpty()) ? null : targets;
            this.waitForStartTicks = 0;
        }

        private boolean isWaitingForIncomingStart() {
            List<GatlingLayerSound> targets = this.waitForStart;
            if (targets == null) {
                return false;
            }
            boolean anyPending = false;
            for (GatlingLayerSound target : targets) {
                if (target.hasPlaybackStarted()) {
                    this.waitForStart = null;
                    this.waitForStartTicks = 0;
                    return false;
                }
                if (!target.isStopped()) {
                    anyPending = true;
                }
            }
            if (!anyPending || this.waitForStartTicks >= MAX_WAIT_FOR_START_TICKS) {
                this.waitForStart = null;
                this.waitForStartTicks = 0;
                return false;
            }
            this.waitForStartTicks++;
            return true;
        }

        private void terminate() {
            this.terminated = true;
            this.waitForStart = null;
            this.waitForStartTicks = 0;
            this.stop();
        }

        @Override
        public void tick() {
            if (!this.mech.isAlive() || this.mech.isRemoved() || this.mech.isGatlingSoundSuppressed()) {
                this.terminate();
                return;
            }
            this.syncPosition();

            if (this.fading) {
                if (this.stopWhenSilent && this.isWaitingForIncomingStart()) {
                    this.pitch = Mth.approach(this.pitch, this.targetPitch, this.pitchStep);
                    return;
                }
                if (!this.stopWhenSilent && !this.playbackStarted) {
                    this.pitch = Mth.approach(this.pitch, this.targetPitch, this.pitchStep);
                    return;
                }
                this.fadeTicksElapsed++;
                float p = Mth.clamp(this.fadeTicksElapsed / (float) this.fadeDurationTicks, 0.0F, 1.0F);
                if (this.stopWhenSilent) {
                    this.volume = this.fadeStartVolume * Mth.cos(p * Mth.HALF_PI);
                    if (this.fadeTicksElapsed >= this.fadeDurationTicks || this.volume <= 0.005F) {
                        this.volume = 0.0F;
                        this.fading = false;
                        this.terminate();
                        return;
                    }
                } else {
                    this.volume = Mth.lerp(Mth.sin(p * Mth.HALF_PI), this.fadeStartVolume, this.fadeTargetVolume);
                    if (this.fadeTicksElapsed >= this.fadeDurationTicks) {
                        this.volume = this.fadeTargetVolume;
                        this.fading = false;
                    }
                }
            } else {
                this.volume = Mth.approach(this.volume, this.steadyTargetVolume, this.volumeStep);
            }

            this.pitch = Mth.approach(this.pitch, this.targetPitch, this.pitchStep);
        }

        private void syncPosition() {
            Vec3 pos = this.mech.getGatlingSoundAnchorClient();
            this.x = pos.x;
            this.y = pos.y;
            this.z = pos.z;
        }

        void forceStop() {
            this.terminate();
        }
    }
}
