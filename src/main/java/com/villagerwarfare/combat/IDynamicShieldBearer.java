package com.villagerwarfare.combat;

/**
 * Capability interface for units carrying an active physical shield that can be
 * dynamically raised, damaged, or dropped at runtime (decouples {@code combat}
 * from concrete infantry entities).
 */
public interface IDynamicShieldBearer {
    boolean hasActivePhysicalShield();
}
