package com.villagerwarfare.combat;

import java.util.Collections;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import net.minecraft.world.entity.Entity;
import org.jetbrains.annotations.Nullable;

/**
 * Immutable counter-damage profile attached to weapons and shells.
 * Multipliers apply pre-armor; when multiple counter tags match a target, only the single highest
 * multiplier applies (never stacked). Ranged profiles lacking {@code ANTI_ARMORED} or
 * {@code ANTI_STRUCTURE} deal only 10% damage against {@link UnitTag#STRUCTURE} targets.
 */
public final class WeaponDamageProfile {
    public static final float NON_SIEGE_RANGED_STRUCTURE_MULTIPLIER = 0.10F;
    public static final WeaponDamageProfile NEUTRAL = new WeaponDamageProfile(false, Set.of(), Map.of());

    public enum WeaponTrait {
        ANTI_LIGHT("trait.villagerwarfare.anti_light"),
        ANTI_ARMORED("trait.villagerwarfare.anti_armored"),
        ANTI_STRUCTURE("trait.villagerwarfare.anti_structure"),
        ANTI_SHIELDED("trait.villagerwarfare.anti_shielded"),
        ANTI_AIR("trait.villagerwarfare.anti_air");

        private final String translationKey;

        WeaponTrait(String translationKey) {
            this.translationKey = translationKey;
        }

        public String translationKey() {
            return this.translationKey;
        }
    }

    private final boolean ranged;
    private final Set<WeaponTrait> traits;
    private final Map<UnitTag, Float> tagMultipliers;

    private WeaponDamageProfile(boolean ranged, Set<WeaponTrait> traits, Map<UnitTag, Float> tagMultipliers) {
        this.ranged = ranged;
        this.traits = traits.isEmpty()
                ? Collections.emptySet()
                : Collections.unmodifiableSet(EnumSet.copyOf(traits));
        this.tagMultipliers = tagMultipliers.isEmpty()
                ? Collections.emptyMap()
                : Collections.unmodifiableMap(new LinkedHashMap<>(tagMultipliers));
    }

    public boolean ranged() {
        return this.ranged;
    }

    public Set<WeaponTrait> traits() {
        return this.traits;
    }

    public Map<UnitTag, Float> tagMultipliers() {
        return this.tagMultipliers;
    }

    public boolean hasStructureExemption() {
        return !this.ranged
                || this.traits.contains(WeaponTrait.ANTI_ARMORED)
                || this.traits.contains(WeaponTrait.ANTI_STRUCTURE);
    }

    public boolean isStructurePenalized() {
        return this.ranged && !this.hasStructureExemption();
    }

    public float computeMultiplier(@Nullable Entity target) {
        if (target == null) {
            return 1.0F;
        }
        if (this.isStructurePenalized() && UnitTagHelper.isStructure(target)) {
            return NON_SIEGE_RANGED_STRUCTURE_MULTIPLIER;
        }
        float highest = 1.0F;
        for (Map.Entry<UnitTag, Float> entry : this.tagMultipliers.entrySet()) {
            if (UnitTagHelper.hasTag(target, entry.getKey())) {
                highest = Math.max(highest, entry.getValue());
            }
        }
        return highest;
    }

    public static Builder builder() {
        return new Builder();
    }

    public static final class Builder {
        private boolean ranged = true;
        private final EnumSet<WeaponTrait> traits = EnumSet.noneOf(WeaponTrait.class);
        private final Map<UnitTag, Float> tagMultipliers = new LinkedHashMap<>();

        private Builder() {
        }

        public Builder ranged() {
            this.ranged = true;
            return this;
        }

        public Builder melee() {
            this.ranged = false;
            return this;
        }

        public Builder trait(WeaponTrait trait) {
            this.traits.add(trait);
            return this;
        }

        public Builder bonus(UnitTag tag, float multiplier) {
            this.tagMultipliers.put(tag, multiplier);
            return this;
        }

        public WeaponDamageProfile build() {
            return new WeaponDamageProfile(this.ranged, this.traits, this.tagMultipliers);
        }
    }
}
