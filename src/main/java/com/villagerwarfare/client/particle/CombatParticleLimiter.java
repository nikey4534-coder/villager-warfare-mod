package com.villagerwarfare.client.particle;

import com.villagerwarfare.config.ModClientConfig;
import java.util.concurrent.atomic.AtomicInteger;

public final class CombatParticleLimiter {
    private static final AtomicInteger ACTIVE_COUNT = new AtomicInteger(0);

    public static boolean tryAcquire() {
        int limit = ModClientConfig.MAX_COMBAT_PARTICLES.get();
        int current = ACTIVE_COUNT.get();
        if (current >= limit) {
            return false;
        }
        ACTIVE_COUNT.incrementAndGet();
        return true;
    }

    public static void release() {
        ACTIVE_COUNT.updateAndGet(v -> Math.max(0, v - 1));
    }

    private CombatParticleLimiter() {
    }
}
