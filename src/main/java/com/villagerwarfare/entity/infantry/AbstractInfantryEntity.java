package com.villagerwarfare.entity.infantry;

import com.villagerwarfare.entity.common.Faction;
import com.villagerwarfare.entity.common.ISquadCommandable;
import com.villagerwarfare.entity.common.SquadOrderMode;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.nbt.Tag;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.PathfinderMob;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.Nullable;
import software.bernie.geckolib.animatable.GeoEntity;
import software.bernie.geckolib.animatable.instance.AnimatableInstanceCache;
import software.bernie.geckolib.util.GeckoLibUtil;

/**
 * Shared base class for all villager combat infantry ({@link ShotgunVillagerEntity},
 * {@link ShieldVillagerEntity}): consolidates synced faction identity, villager voice sounds,
 * despawn suppression, GeckoLib cache management, and faction NBT persistence while preserving
 * exact {@link SynchedEntityData} ID ordering.
 */
public abstract class AbstractInfantryEntity extends PathfinderMob implements GeoEntity, ISquadCommandable {
    protected static final EntityDataAccessor<Integer> DATA_FACTION =
            SynchedEntityData.defineId(AbstractInfantryEntity.class, EntityDataSerializers.INT);

    private static final String TAG_COMMANDER_UUID = "CommanderUuid";
    private static final String TAG_SQUAD_ORDER_MODE = "SquadOrderMode";
    private static final String TAG_SQUAD_ORDER_POS = "SquadOrderPos";

    private final AnimatableInstanceCache animCache = GeckoLibUtil.createInstanceCache(this);
    @Nullable
    private UUID commanderUuid;
    private SquadOrderMode squadOrderMode = SquadOrderMode.NONE;
    @Nullable
    private BlockPos squadOrderPos;

    protected AbstractInfantryEntity(EntityType<? extends AbstractInfantryEntity> entityType, Level level) {
        super(entityType, level);
    }

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder builder) {
        super.defineSynchedData(builder);
        builder.define(DATA_FACTION, Faction.EMERALD.id());
    }

    @Override
    public Faction getFaction() {
        int id = this.entityData.get(DATA_FACTION);
        Faction[] values = Faction.values();
        return id >= 0 && id < values.length ? values[id] : Faction.EMERALD;
    }

    @Override
    public void setFaction(Faction faction) {
        this.entityData.set(DATA_FACTION, faction.id());
        this.setTarget(null);
    }

    @Override
    public void assignCommander(@Nullable UUID commanderUuid) {
        this.commanderUuid = commanderUuid;
    }

    @Override
    @Nullable
    public UUID getCommanderUuid() {
        return this.commanderUuid;
    }

    @Override
    public void setSquadFollow() {
        this.squadOrderMode = SquadOrderMode.FOLLOW;
        this.squadOrderPos = null;
    }

    @Override
    public void setSquadMoveTo(@Nullable BlockPos targetPos) {
        if (targetPos == null) {
            this.clearSquadOrder();
            return;
        }
        this.squadOrderPos = targetPos.immutable();
        this.squadOrderMode = SquadOrderMode.MOVE_TO;
    }

    @Override
    public void clearSquadOrder() {
        this.squadOrderMode = SquadOrderMode.NONE;
        this.squadOrderPos = null;
    }

    @Override
    public SquadOrderMode getSquadOrderMode() {
        return this.squadOrderMode;
    }

    @Override
    @Nullable
    public BlockPos getSquadOrderPos() {
        return this.squadOrderPos;
    }

    public boolean hasActiveMoveOrder() {
        return this.squadOrderMode == SquadOrderMode.MOVE_TO && this.squadOrderPos != null;
    }

    @Override
    public float getFormationForwardOffset() {
        return 0.0F;
    }

    @Override
    public boolean removeWhenFarAway(double distanceToClosestPlayer) {
        return false;
    }

    @Override
    protected SoundEvent getAmbientSound() {
        return SoundEvents.VILLAGER_AMBIENT;
    }

    @Override
    protected SoundEvent getHurtSound(DamageSource damageSource) {
        return SoundEvents.VILLAGER_HURT;
    }

    @Override
    protected SoundEvent getDeathSound() {
        return SoundEvents.VILLAGER_DEATH;
    }

    @Override
    public void addAdditionalSaveData(CompoundTag compound) {
        super.addAdditionalSaveData(compound);
        compound.putInt("Faction", this.getFaction().id());
        if (this.commanderUuid != null) {
            compound.putUUID(TAG_COMMANDER_UUID, this.commanderUuid);
        }
        if (this.squadOrderMode != SquadOrderMode.NONE) {
            compound.putString(TAG_SQUAD_ORDER_MODE, this.squadOrderMode.name());
        }
        if (this.squadOrderPos != null) {
            compound.put(TAG_SQUAD_ORDER_POS, NbtUtils.writeBlockPos(this.squadOrderPos));
        }
    }

    @Override
    public void readAdditionalSaveData(CompoundTag compound) {
        super.readAdditionalSaveData(compound);
        if (compound.contains("Faction")) {
            int id = compound.getInt("Faction");
            Faction[] values = Faction.values();
            this.setFaction(id >= 0 && id < values.length ? values[id] : Faction.EMERALD);
        }
        this.commanderUuid = compound.hasUUID(TAG_COMMANDER_UUID) ? compound.getUUID(TAG_COMMANDER_UUID) : null;
        this.squadOrderMode = SquadOrderMode.NONE;
        if (compound.contains(TAG_SQUAD_ORDER_MODE, Tag.TAG_STRING)) {
            try {
                this.squadOrderMode = SquadOrderMode.valueOf(compound.getString(TAG_SQUAD_ORDER_MODE));
            } catch (IllegalArgumentException ignored) {
                this.squadOrderMode = SquadOrderMode.NONE;
            }
        }
        this.squadOrderPos = NbtUtils.readBlockPos(compound, TAG_SQUAD_ORDER_POS).orElse(null);
        if (this.squadOrderMode == SquadOrderMode.MOVE_TO && this.squadOrderPos == null) {
            this.squadOrderMode = SquadOrderMode.NONE;
        }
    }

    @Override
    public AnimatableInstanceCache getAnimatableInstanceCache() {
        return this.animCache;
    }
}
