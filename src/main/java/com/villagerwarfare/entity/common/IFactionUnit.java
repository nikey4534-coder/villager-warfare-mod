package com.villagerwarfare.entity.common;

import com.villagerwarfare.registry.ModAttachments;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.animal.AbstractGolem;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.npc.AbstractVillager;
import net.minecraft.world.entity.raid.Raider;
import net.neoforged.neoforge.entity.PartEntity;
import org.jetbrains.annotations.Nullable;

public interface IFactionUnit {
    Faction getFaction();

    void setFaction(Faction faction);

    static Entity rootEntity(Entity entity) {
        if (entity instanceof PartEntity<?> part) {
            return part.getParent();
        }
        return entity;
    }

    static Faction resolveFaction(@Nullable Entity entity) {
        if (entity == null) {
            return Faction.NEUTRAL;
        }
        Entity root = rootEntity(entity);
        if (root instanceof IFactionUnit unit) {
            return unit.getFaction();
        }
        if (root.hasData(ModAttachments.FACTION)) {
            Faction attached = root.getData(ModAttachments.FACTION);
            if (attached != Faction.NEUTRAL) {
                return attached;
            }
        }
        Entity controller = root.getControllingPassenger();
        if (controller != null && controller != root) {
            Faction driverFaction = resolveFaction(controller);
            if (driverFaction != Faction.NEUTRAL) {
                return driverFaction;
            }
        }
        if (root instanceof AbstractVillager || root instanceof AbstractGolem) {
            return Faction.EMERALD;
        }
        if (root instanceof Raider || root instanceof Enemy) {
            return Faction.RAIDER;
        }
        return Faction.NEUTRAL;
    }

    static boolean areAllied(@Nullable Entity a, @Nullable Entity b) {
        if (a == null || b == null) {
            return false;
        }
        Entity rootA = rootEntity(a);
        Entity rootB = rootEntity(b);
        if (rootA == rootB) {
            return true;
        }
        if (rootA.getRootVehicle() == rootB.getRootVehicle() && rootA.isPassengerOfSameVehicle(rootB)) {
            return true;
        }
        return resolveFaction(rootA).isAlliedTo(resolveFaction(rootB));
    }
}
