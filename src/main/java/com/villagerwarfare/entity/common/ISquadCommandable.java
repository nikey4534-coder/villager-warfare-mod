package com.villagerwarfare.entity.common;

import java.util.UUID;
import net.minecraft.core.BlockPos;
import org.jetbrains.annotations.Nullable;

/**
 * Shared contract for faction units that can be assigned a player commander and receive
 * squad movement/follow orders via {@link com.villagerwarfare.item.TacticalBatonItem}.
 */
public interface ISquadCommandable extends IFactionUnit {
    void assignCommander(@Nullable UUID commanderUuid);

    @Nullable
    UUID getCommanderUuid();

    void setSquadFollow();

    void setSquadMoveTo(@Nullable BlockPos targetPos);

    void clearSquadOrder();

    SquadOrderMode getSquadOrderMode();

    @Nullable
    BlockPos getSquadOrderPos();

    default float getFormationForwardOffset() {
        return 0.0F;
    }

    /**
     * When {@code true}, the unit will NOT auto-respond to area baton commands just by sharing a faction;
     * the player must explicitly right-click the unit with the Tactical Baton to bind it first.
     */
    default boolean requiresExplicitCommandBinding() {
        return false;
    }
}
