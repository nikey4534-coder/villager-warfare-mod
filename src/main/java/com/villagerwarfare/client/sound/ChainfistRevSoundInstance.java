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
 * Loops a high-RPM chain free-spin / throttle-revving sound on the client while any
 * {@link IChainfistWielder} equipped with a Heavy Chainfist has a hostile enemy within the
 * 9.0-block revving radius, stopping immediately once no enemy remains in range.
 */
public final class ChainfistRevSoundInstance extends AbstractTickableSoundInstance {
    private static final double AUDIBLE_START_RANGE_SQR = 40.0D * 40.0D;
    private static final Map<Integer, ChainfistRevSoundInstance> ACTIVE_SOUNDS = new HashMap<>();

    private final IChainfistWielder wielder;
    private int revTicks = 0;

    public ChainfistRevSoundInstance(IChainfistWielder wielder) {
        super(ModSounds.HEAVY_MECH_CHAINFIST_REV.get(), SoundSource.HOSTILE, SoundInstance.createUnseededRandom());
        this.wielder = wielder;
        this.looping = true;
        this.delay = 0;
        this.volume = 0.78F;
        this.pitch = 0.95F;
        this.updatePosition();
    }

    @Override
    public boolean canStartSilent() {
        return true;
    }

    @Override
    public void tick() {
        if (!shouldPlayRevSound(this.wielder)) {
            this.stop();
            return;
        }
        this.updatePosition();
        this.revTicks++;

        if (this.wielder.isAnyChainfistSawingClient()) {
            this.volume = Mth.approach(this.volume, 0.05F, 0.25F);
            this.pitch = 1.04F;
        } else if (this.wielder.isAnyChainfistSweepingClient()) {
            this.volume = Mth.approach(this.volume, 0.35F, 0.16F);
            this.pitch = 1.02F;
        } else {
            this.volume = Mth.approach(this.volume, 0.95F, 0.16F);
            this.pitch = 0.93F + 0.07F * Mth.sin(this.revTicks * 0.18F);
        }
    }

    private void updatePosition() {
        Mob mob = this.wielder.asChainfistEntity();
        this.x = mob.getX();
        this.y = mob.getY() + this.wielder.getChainfistProfile().waistY();
        this.z = mob.getZ();
    }

    public static boolean shouldPlayRevSound(IChainfistWielder wielder) {
        Mob mob = wielder.asChainfistEntity();
        return mob.isAlive()
                && !mob.isRemoved()
                && !wielder.isChainfistSuppressed()
                && wielder.hasChainfistEquipped()
                && wielder.isChainfistCombatLockedClient();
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
        Iterator<Map.Entry<Integer, ChainfistRevSoundInstance>> it = ACTIVE_SOUNDS.entrySet().iterator();
        while (it.hasNext()) {
            ChainfistRevSoundInstance active = it.next().getValue();
            if (!shouldPlayRevSound(active.wielder)) {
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
            if (!shouldPlayRevSound(wielder)) {
                continue;
            }
            if (entity.distanceToSqr(camPos) > AUDIBLE_START_RANGE_SQR) {
                continue;
            }
            if (!ACTIVE_SOUNDS.containsKey(entity.getId())) {
                ChainfistRevSoundInstance instance = new ChainfistRevSoundInstance(wielder);
                ACTIVE_SOUNDS.put(entity.getId(), instance);
                soundManager.play(instance);
            }
        }
    }
}
