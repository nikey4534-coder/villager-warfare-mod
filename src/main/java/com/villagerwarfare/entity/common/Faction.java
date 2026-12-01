package com.villagerwarfare.entity.common;

import com.mojang.serialization.Codec;
import io.netty.buffer.ByteBuf;
import java.util.function.IntFunction;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.util.ByIdMap;
import net.minecraft.util.StringRepresentable;

public enum Faction implements StringRepresentable {
    NEUTRAL(0, "neutral", ChatFormatting.GRAY),
    EMERALD(1, "emerald", ChatFormatting.GREEN),
    RAIDER(2, "raider", ChatFormatting.DARK_RED),
    RED(3, "red", ChatFormatting.RED),
    BLUE(4, "blue", ChatFormatting.AQUA);

    public static final Codec<Faction> CODEC = StringRepresentable.fromEnum(Faction::values);
    private static final IntFunction<Faction> BY_ID = ByIdMap.continuous(Faction::id, values(), ByIdMap.OutOfBoundsStrategy.ZERO);
    public static final StreamCodec<ByteBuf, Faction> STREAM_CODEC = ByteBufCodecs.idMapper(BY_ID, Faction::id);

    private final int id;
    private final String serializedName;
    private final ChatFormatting color;

    Faction(int id, String serializedName, ChatFormatting color) {
        this.id = id;
        this.serializedName = serializedName;
        this.color = color;
    }

    public int id() {
        return this.id;
    }

    public ChatFormatting color() {
        return this.color;
    }

    public Component displayName() {
        return Component.translatable("faction.villagerwarfare." + this.serializedName).withStyle(this.color);
    }

    public boolean isAlliedTo(Faction other) {
        if (this == NEUTRAL || other == NEUTRAL) {
            return false;
        }
        return this == other;
    }

    public boolean isHostileTo(Faction other) {
        if (this == NEUTRAL || other == NEUTRAL) {
            return false;
        }
        return this != other;
    }

    public Faction nextPlayableFaction() {
        return switch (this) {
            case EMERALD -> RAIDER;
            case RAIDER -> RED;
            case RED -> BLUE;
            case BLUE, NEUTRAL -> EMERALD;
        };
    }

    @Override
    public String getSerializedName() {
        return this.serializedName;
    }
}
