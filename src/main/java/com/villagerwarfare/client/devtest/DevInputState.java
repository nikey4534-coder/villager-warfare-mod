package com.villagerwarfare.client.devtest;

import com.villagerwarfare.client.input.ClientInputHandler;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.util.Mth;
import org.jetbrains.annotations.Nullable;

/**
 * Drives Minecraft client {@link KeyMapping} state and smooth camera look interpolation
 * for the dev-only playtest controller without touching OS-level mouse/keyboard hardware.
 */
public final class DevInputState {
    private final Set<String> persistentHeldKeys = new HashSet<>();
    private final Map<String, Integer> timedHeldKeys = new HashMap<>();
    private final Set<String> ownedKeys = new HashSet<>();
    private final List<String> queuedClicks = new ArrayList<>();

    @Nullable
    private LookInterpolation lookLerp = null;

    private record LookInterpolation(
            float startYaw,
            float startPitch,
            float deltaYaw,
            float deltaPitch,
            int totalTicks,
            int elapsedTicks
    ) {
        LookInterpolation advance() {
            return new LookInterpolation(startYaw, startPitch, deltaYaw, deltaPitch, totalTicks, elapsedTicks + 1);
        }
    }

    @Nullable
    public static String normalizeKeyName(String raw) {
        if (raw == null) {
            return null;
        }
        String key = raw.trim().toLowerCase(Locale.ROOT);
        return switch (key) {
            case "w", "forward", "up" -> "w";
            case "s", "back", "backward", "down" -> "s";
            case "a", "left" -> "a";
            case "d", "right" -> "d";
            case "jump", "space" -> "jump";
            case "sneak", "shift", "crouch" -> "sneak";
            case "sprint", "ctrl" -> "sprint";
            case "attack", "lmb", "left_click" -> "attack";
            case "use", "rmb", "right_click", "ads" -> "use";
            case "reload", "r" -> "reload";
            case "inventory", "e" -> "inventory";
            default -> null;
        };
    }

    @Nullable
    public static KeyMapping resolveMapping(Minecraft mc, String normalizedKey) {
        return switch (normalizedKey) {
            case "w" -> mc.options.keyUp;
            case "s" -> mc.options.keyDown;
            case "a" -> mc.options.keyLeft;
            case "d" -> mc.options.keyRight;
            case "jump" -> mc.options.keyJump;
            case "sneak" -> mc.options.keyShift;
            case "sprint" -> mc.options.keySprint;
            case "attack" -> mc.options.keyAttack;
            case "use" -> mc.options.keyUse;
            case "reload" -> ClientInputHandler.RELOAD_KEY;
            case "inventory" -> mc.options.keyInventory;
            default -> null;
        };
    }

    public boolean setPersistentKey(Minecraft mc, String rawKey, boolean down) {
        String key = normalizeKeyName(rawKey);
        if (key == null) {
            return false;
        }
        if (down) {
            this.persistentHeldKeys.add(key);
        } else {
            this.persistentHeldKeys.remove(key);
            this.timedHeldKeys.remove(key);
            if (this.ownedKeys.remove(key)) {
                KeyMapping mapping = resolveMapping(mc, key);
                if (mapping != null) {
                    applyKeyDown(mc, mapping, false);
                }
            }
        }
        return true;
    }

    public boolean holdKeyForTicks(String rawKey, int ticks) {
        String key = normalizeKeyName(rawKey);
        if (key == null || ticks <= 0) {
            return false;
        }
        this.timedHeldKeys.merge(key, ticks, Math::max);
        return true;
    }

    public boolean queueClick(String rawKey) {
        String key = normalizeKeyName(rawKey);
        if (key == null) {
            return false;
        }
        this.queuedClicks.add(key);
        return true;
    }

    public void startSmoothLook(float startYaw, float startPitch, float targetYaw, float targetPitch, int totalTicks) {
        float dYaw = Mth.wrapDegrees(targetYaw - startYaw);
        float clampedTargetPitch = Mth.clamp(targetPitch, -90.0F, 90.0F);
        float dPitch = clampedTargetPitch - startPitch;
        this.lookLerp = new LookInterpolation(startYaw, startPitch, dYaw, dPitch, Math.max(1, totalTicks), 0);
    }

    public boolean isLookInterpolating() {
        return this.lookLerp != null;
    }

    public void applyPreTick(Minecraft mc) {
        if (this.lookLerp != null && mc.player != null) {
            LookInterpolation next = this.lookLerp.advance();
            float progress = Mth.clamp(next.elapsedTicks() / (float) next.totalTicks(), 0.0F, 1.0F);
            float ease = progress * progress * (3.0F - 2.0F * progress);
            mc.player.setYRot(next.startYaw() + next.deltaYaw() * ease);
            mc.player.setXRot(Mth.clamp(next.startPitch() + next.deltaPitch() * ease, -90.0F, 90.0F));
            this.lookLerp = next.elapsedTicks() >= next.totalTicks() ? null : next;
        }

        Set<String> desired = new HashSet<>(this.persistentHeldKeys);
        desired.addAll(this.timedHeldKeys.keySet());

        Iterator<String> ownedIt = this.ownedKeys.iterator();
        while (ownedIt.hasNext()) {
            String held = ownedIt.next();
            if (!desired.contains(held)) {
                KeyMapping mapping = resolveMapping(mc, held);
                if (mapping != null) {
                    applyKeyDown(mc, mapping, false);
                }
                ownedIt.remove();
            }
        }

        for (String key : desired) {
            KeyMapping mapping = resolveMapping(mc, key);
            if (mapping != null) {
                applyKeyDown(mc, mapping, true);
                this.ownedKeys.add(key);
            }
        }

        if (!this.timedHeldKeys.isEmpty()) {
            Iterator<Map.Entry<String, Integer>> it = this.timedHeldKeys.entrySet().iterator();
            while (it.hasNext()) {
                Map.Entry<String, Integer> entry = it.next();
                int remaining = entry.getValue() - 1;
                if (remaining <= 0) {
                    it.remove();
                } else {
                    entry.setValue(remaining);
                }
            }
        }

        if (!this.queuedClicks.isEmpty()) {
            for (String key : this.queuedClicks) {
                KeyMapping mapping = resolveMapping(mc, key);
                if (mapping != null) {
                    KeyMapping.click(mapping.getKey());
                }
            }
            this.queuedClicks.clear();
        }
    }

    public void releaseAll(Minecraft mc) {
        this.persistentHeldKeys.clear();
        this.timedHeldKeys.clear();
        this.queuedClicks.clear();
        this.lookLerp = null;
        for (String key : this.ownedKeys) {
            KeyMapping mapping = resolveMapping(mc, key);
            if (mapping != null) {
                applyKeyDown(mc, mapping, false);
            }
        }
        this.ownedKeys.clear();
    }

    private static void applyKeyDown(Minecraft mc, KeyMapping mapping, boolean desired) {
        boolean isToggle = (mapping == mc.options.keyShift && mc.options.toggleCrouch().get())
                || (mapping == mc.options.keySprint && mc.options.toggleSprint().get());
        if (isToggle) {
            if (mapping.isDown() != desired) {
                mapping.setDown(true);
            }
        } else {
            mapping.setDown(desired);
        }
    }
}
