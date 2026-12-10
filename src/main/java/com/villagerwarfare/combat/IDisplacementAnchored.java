package com.villagerwarfare.combat;

/**
 * Capability interface for units that lock down into a displacement-immune anchored stance
 * (decouples {@code combat} control-tenacity rules from concrete mech entities).
 */
public interface IDisplacementAnchored {
    boolean isDisplacementAnchored();
}
