package com.villagerwarfare.client.sound;

import com.villagerwarfare.entity.mech.HeavyMechEntity;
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
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.ClientTickEvent;

/**
 * Loops a high-RPM chain free-spin / throttle-revving sound on the client while a Heavy Mech
 * equipped with a Heavy Chainfist has a locked-on hostile target, stopping immediately once no
 * enemy is locked.
 */
public final class ChainfistRevSoundInstance extends AbstractTickableSoundInstance {
    private static final double AUDIBLE_START_RANGE_SQR = 40.0D * 40.0D;
    private static final Map<Integer, ChainfistRevSoundInstance> ACTIVE_SOUNDS = new HashMap<>();

    private final HeavyMechEntity mech;
    private int revTicks = 0;

    public ChainfistRevSoundInstance(HeavyMechEntity mech) {
        super(ModSounds.HEAVY_MECH_CHAINFIST_REV.get(), SoundSource.HOSTILE, SoundInstance.createUnseededRandom());
        this.mech = mech;
        this.looping = true;
        this.delay = 0;
        this.volume = 0.50F;
        this.pitch = 0.95F;
        this.updatePosition();
    }

    @Override
    public boolean canStartSilent() {
        return true;
    }

    @Override
    public void tick() {
        if (!shouldPlayRevSound(this.mech)) {
            this.stop();
            return;
        }
        this.updatePosition();
        this.revTicks++;

        if (this.mech.isAnyChainfistSawingClient()) {
            this.volume = Mth.approach(this.volume, 0.05F, 0.25F);
            this.pitch = 1.04F;
        } else if (this.mech.isAnyChainfistSweepingClient()) {
            this.volume = Mth.approach(this.volume, 0.35F, 0.16F);
            this.pitch = 1.02F;
        } else {
            this.volume = Mth.approach(this.volume, 0.90F, 0.16F);
            this.pitch = 0.93F + 0.07F * Mth.sin(this.revTicks * 0.18F);
        }
    }

    private void updatePosition() {
        this.x = this.mech.getX();
        this.y = this.mech.getY() + 1.5D;
        this.z = this.mech.getZ();
    }

    public static boolean shouldPlayRevSound(HeavyMechEntity mech) {
        return mech.isAlive()
                && !mech.isRemoved()
                && !mech.isInGuiPreview()
                && !mech.isUnderModification()
                && mech.hasChainfistEquipped()
                && mech.isCombatTargetLockedClient();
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
            if (!shouldPlayRevSound(active.mech)) {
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
            if (!(entity instanceof HeavyMechEntity mech)) {
                continue;
            }
            if (!shouldPlayRevSound(mech)) {
                continue;
            }
            if (mech.distanceToSqr(camPos) > AUDIBLE_START_RANGE_SQR) {
                continue;
            }
            if (!ACTIVE_SOUNDS.containsKey(mech.getId())) {
                ChainfistRevSoundInstance instance = new ChainfistRevSoundInstance(mech);
                ACTIVE_SOUNDS.put(mech.getId(), instance);
                soundManager.play(instance);
            }
        }
    }
}
