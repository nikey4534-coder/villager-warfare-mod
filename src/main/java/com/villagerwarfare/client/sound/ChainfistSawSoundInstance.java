package com.villagerwarfare.client.sound;

import com.villagerwarfare.combat.IChainfistWielder;
import com.villagerwarfare.registry.ModSounds;
import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.resources.sounds.AbstractTickableSoundInstance;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.client.sounds.SoundManager;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.ClientTickEvent;

/**
 * Loops the seamless sustained sawing roar continuously on the client while any
 * {@link IChainfistWielder} is embedded in and sawing an armored target, eliminating gaps
 * between discrete server ticks.
 */
public final class ChainfistSawSoundInstance extends AbstractTickableSoundInstance {
    private static final double AUDIBLE_START_RANGE_SQR = 40.0D * 40.0D;
    private static final Map<Integer, ChainfistSawSoundInstance> ACTIVE_SOUNDS = new HashMap<>();

    private final IChainfistWielder wielder;

    public ChainfistSawSoundInstance(IChainfistWielder wielder) {
        super(ModSounds.HEAVY_MECH_CHAINFIST_SAW.get(), SoundSource.HOSTILE, SoundInstance.createUnseededRandom());
        this.wielder = wielder;
        this.looping = true;
        this.delay = 0;
        this.volume = 0.65F;
        this.pitch = 0.96F;
        this.updatePosition();
    }

    @Override
    public boolean canStartSilent() {
        return true;
    }

    @Override
    public void tick() {
        if (!shouldPlaySawSound(this.wielder)) {
            this.stop();
            return;
        }
        this.updatePosition();
        this.volume = Mth.approach(this.volume, 1.15F, 0.20F);
        float ramp = this.wielder.getMaxChainfistSawRampClient();
        float targetPitch = 0.96F + (ramp - 1.0F) * 0.13F;
        this.pitch = Mth.approach(this.pitch, targetPitch, 0.04F);
    }

    private void updatePosition() {
        Entity sawTarget = this.wielder.getActiveChainfistSawTargetClient();
        if (sawTarget != null) {
            Vec3 center = sawTarget.getBoundingBox().getCenter();
            this.x = center.x;
            this.y = center.y;
            this.z = center.z;
        } else {
            Mob mob = this.wielder.asChainfistEntity();
            this.x = mob.getX();
            this.y = mob.getY() + this.wielder.getChainfistProfile().waistY();
            this.z = mob.getZ();
        }
    }

    public static boolean shouldPlaySawSound(IChainfistWielder wielder) {
        Mob mob = wielder.asChainfistEntity();
        return mob.isAlive()
                && !mob.isRemoved()
                && !wielder.isChainfistSuppressed()
                && wielder.isAnyChainfistSawingClient();
    }

    public static void onClientTick(ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        ClientLevel level = mc.level;
        if (level == null) {
            ACTIVE_SOUNDS.clear();
            return;
        }
        if (mc.isPaused()) {
            return;
        }

        SoundManager soundManager = mc.getSoundManager();
        Iterator<Map.Entry<Integer, ChainfistSawSoundInstance>> it = ACTIVE_SOUNDS.entrySet().iterator();
        while (it.hasNext()) {
            ChainfistSawSoundInstance active = it.next().getValue();
            if (!shouldPlaySawSound(active.wielder)) {
                if (!active.isStopped()) {
                    active.stop();
                }
                if (soundManager.isActive(active)) {
                    soundManager.stop(active);
                }
                it.remove();
            } else if (active.isStopped() || !soundManager.isActive(active)) {
                it.remove();
            }
        }

        Vec3 camPos = mc.gameRenderer.getMainCamera().getPosition();
        for (Entity entity : level.entitiesForRendering()) {
            if (!(entity instanceof IChainfistWielder wielder)) {
                continue;
            }
            if (!shouldPlaySawSound(wielder)) {
                continue;
            }
            if (entity.distanceToSqr(camPos) > AUDIBLE_START_RANGE_SQR) {
                continue;
            }
            if (!ACTIVE_SOUNDS.containsKey(entity.getId())) {
                ChainfistSawSoundInstance instance = new ChainfistSawSoundInstance(wielder);
                ACTIVE_SOUNDS.put(entity.getId(), instance);
                soundManager.play(instance);
            }
        }
    }
}
