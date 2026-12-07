package com.villagerwarfare.combat;

import com.villagerwarfare.entity.common.IFactionUnit;
import com.villagerwarfare.entity.infantry.ShieldVillagerEntity;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.player.Player;
import org.jetbrains.annotations.Nullable;

/**
 * Runtime query utilities for {@link UnitTag}, unwrapping multipart {@code PartEntity} children,
 * tracking live riot-shield loss on {@link ShieldVillagerEntity}, and keeping {@link Player}
 * restricted strictly to biological/infantry/ground identity.
 */
public final class UnitTagHelper {
    public static boolean hasTag(@Nullable Entity entity, UnitTag tag) {
        if (entity == null || tag == null) {
            return false;
        }
        Entity root = IFactionUnit.rootEntity(entity);

        // Players are treated strictly as biological/infantry/ground (never light/armored/massive/shielded)
        if (root instanceof Player) {
            return tag == UnitTag.BIOLOGICAL || tag == UnitTag.INFANTRY || tag == UnitTag.GROUND;
        }

        if (tag == UnitTag.SHIELDED && root instanceof ShieldVillagerEntity shieldVillager) {
            return shieldVillager.shouldRenderShieldBone();
        }

        return root.getType().is(tag.tagKey());
    }

    public static boolean hasTag(@Nullable EntityType<?> entityType, UnitTag tag) {
        return entityType != null && tag != null && entityType.is(tag.tagKey());
    }

    public static boolean isHeavyTarget(@Nullable Entity entity) {
        return hasTag(entity, UnitTag.ARMORED)
                || hasTag(entity, UnitTag.MASSIVE)
                || hasTag(entity, UnitTag.STRUCTURE);
    }

    public static boolean isStructure(@Nullable Entity entity) {
        return hasTag(entity, UnitTag.STRUCTURE);
    }

    public static boolean isAir(@Nullable Entity entity) {
        return hasTag(entity, UnitTag.AIR);
    }

    public static boolean isLight(@Nullable Entity entity) {
        return hasTag(entity, UnitTag.LIGHT);
    }

    public static boolean isActivelyShielded(@Nullable Entity entity) {
        return hasTag(entity, UnitTag.SHIELDED);
    }

    public static List<UnitTag> getDisplayTags(@Nullable EntityType<?> entityType) {
        List<UnitTag> result = new ArrayList<>();
        if (entityType == null) {
            return result;
        }
        for (UnitTag tag : UnitTag.values()) {
            if (entityType.is(tag.tagKey())) {
                result.add(tag);
            }
        }
        return result;
    }

    public static List<UnitTag> getDisplayTags(@Nullable Entity entity) {
        List<UnitTag> result = new ArrayList<>();
        if (entity == null) {
            return result;
        }
        for (UnitTag tag : UnitTag.values()) {
            if (hasTag(entity, tag)) {
                result.add(tag);
            }
        }
        return result;
    }

    private UnitTagHelper() {
    }
}
