package com.villagerwarfare.entity.mech;

import com.villagerwarfare.combat.ChainfistBehavior;
import com.villagerwarfare.combat.IChainfistWielder;
import com.villagerwarfare.combat.ShieldFieldHelper;
import com.villagerwarfare.config.ModServerConfig;
import com.villagerwarfare.entity.common.Faction;
import com.villagerwarfare.entity.common.IFactionUnit;
import com.villagerwarfare.item.mech.MechChassisSpec;
import com.villagerwarfare.item.mech.MechSlotType;
import com.villagerwarfare.item.mech.MechWeaponItem;
import com.villagerwarfare.item.mech.MechWeaponKind;
import com.villagerwarfare.menu.MechModMenu;
import com.villagerwarfare.registry.ModParticles;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.Container;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.PathfinderMob;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import software.bernie.geckolib.animatable.GeoEntity;

/**
 * Shared base class for all modular heavy mechs ({@link HeavyMechEntity}, {@link BastionMechEntity}, etc.):
 * handles multi-slot weapon inventories, modification locking, Shield Generator field interception,
 * synchronized combat body yaw + GUI preview isolation, battle salvage drops, and {@link IChainfistWielder}.
 */
public abstract class AbstractModularMechEntity extends PathfinderMob
        implements GeoEntity, IFactionUnit, IChainfistWielder {

    protected static final double MOD_INTERACT_MAX_DIST = 7.5D;
    protected static final int SHIELD_HOLD_TICKS = 100;

    protected static final EntityDataAccessor<Integer> DATA_FACTION =
            SynchedEntityData.defineId(AbstractModularMechEntity.class, EntityDataSerializers.INT);
    protected static final EntityDataAccessor<Boolean> DATA_UNDER_MODIFICATION =
            SynchedEntityData.defineId(AbstractModularMechEntity.class, EntityDataSerializers.BOOLEAN);
    protected static final EntityDataAccessor<Float> DATA_BODY_YAW =
            SynchedEntityData.defineId(AbstractModularMechEntity.class, EntityDataSerializers.FLOAT);

    protected static final EntityDataAccessor<Boolean> DATA_SHIELD_ACTIVE =
            SynchedEntityData.defineId(AbstractModularMechEntity.class, EntityDataSerializers.BOOLEAN);
    protected static final EntityDataAccessor<Integer> DATA_SHIELD_BATTERY =
            SynchedEntityData.defineId(AbstractModularMechEntity.class, EntityDataSerializers.INT);
    protected static final EntityDataAccessor<Integer> DATA_SHIELD_MAX_BATTERY =
            SynchedEntityData.defineId(AbstractModularMechEntity.class, EntityDataSerializers.INT);
    protected static final EntityDataAccessor<Integer> DATA_SHIELD_HIT_SEQ =
            SynchedEntityData.defineId(AbstractModularMechEntity.class, EntityDataSerializers.INT);
    protected static final EntityDataAccessor<Boolean> DATA_COMBAT_TARGET_LOCKED =
            SynchedEntityData.defineId(AbstractModularMechEntity.class, EntityDataSerializers.BOOLEAN);

    protected final SimpleContainer weaponInventory;
    protected boolean syncingInventory = false;
    @Nullable
    protected UUID activeModifierId = null;

    protected float prevSyncedBodyYaw = 0.0F;
    protected float syncedBodyYaw = 0.0F;
    protected boolean bodyYawInitialized = false;
    protected boolean inGuiPreview = false;

    protected int shieldActiveHoldTicks = 0;
    protected float shieldDrainRemainder = 0.0F;
    protected float prevShieldFieldAlpha = 0.0F;
    protected float shieldFieldAlpha = 0.0F;
    protected float prevShieldHitFlash = 0.0F;
    protected float shieldHitFlash = 0.0F;
    protected int lastShieldHitSeq = 0;
    protected float prevShieldCoreSpin = 0.0F;
    protected float shieldCoreSpin = 0.0F;

    protected AbstractModularMechEntity(EntityType<? extends AbstractModularMechEntity> entityType, Level level) {
        super(entityType, level);
        this.weaponInventory = new SimpleContainer(this.getChassisSpec().slotCount());
        this.weaponInventory.addListener(this::onWeaponInventoryChanged);
    }

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder builder) {
        super.defineSynchedData(builder);
        builder.define(DATA_FACTION, Faction.EMERALD.id());
        builder.define(DATA_UNDER_MODIFICATION, false);
        builder.define(DATA_BODY_YAW, 0.0F);
        builder.define(DATA_SHIELD_ACTIVE, false);
        builder.define(DATA_SHIELD_BATTERY, 0);
        builder.define(DATA_SHIELD_MAX_BATTERY, MechWeaponItem.SHIELD_MAX_BATTERY);
        builder.define(DATA_SHIELD_HIT_SEQ, 0);
        builder.define(DATA_COMBAT_TARGET_LOCKED, false);
    }

    public abstract MechChassisSpec getChassisSpec();

    public abstract MechWeaponKind getSlotWeapon(int slotIndex);

    public abstract boolean canUseMeleeSlam();

    protected abstract void onWeaponInventoryUpdated();

    protected abstract void onEnterMaintenanceStandby();

    protected abstract void onRelaxGimbalsForMaintenance();

    @Nullable
    public String getExtraScreenStatusKey() {
        return null;
    }

    public int getExtraScreenStatusColor() {
        return 0xFF34FFB9;
    }

    public boolean isDisplacementAnchored() {
        return false;
    }

    public SimpleContainer getWeaponInventory() {
        return this.weaponInventory;
    }

    public boolean canPlaceWeaponInSlot(int slotIndex, ItemStack stack) {
        MechChassisSpec spec = this.getChassisSpec();
        if (slotIndex < 0 || slotIndex >= spec.slotCount()) {
            return false;
        }
        if (!(stack.getItem() instanceof MechWeaponItem weaponItem)) {
            return false;
        }
        MechSlotType expected = spec.slot(slotIndex).slotType();
        if (weaponItem.getSlotType() != expected) {
            return false;
        }
        if (weaponItem.getWeaponKind().isShieldGenerator()) {
            int shieldCount = 0;
            for (int i = 0; i < spec.slotCount(); i++) {
                if (i == slotIndex) {
                    continue;
                }
                if (MechWeaponKind.fromItemStack(this.weaponInventory.getItem(i)).isShieldGenerator()) {
                    shieldCount++;
                }
            }
            if (shieldCount >= spec.maxShieldGenerators()) {
                return false;
            }
        }
        return true;
    }

    public int findInstalledShieldSlot() {
        MechChassisSpec spec = this.getChassisSpec();
        for (int i = 0; i < spec.slotCount(); i++) {
            if (spec.slot(i).slotType() == MechSlotType.SHOULDER_WEAPON
                    && this.getSlotWeapon(i) == MechWeaponKind.SHOULDER_SHIELD_GENERATOR) {
                return i;
            }
        }
        return -1;
    }

    protected static MechWeaponKind sanitizeSlotKind(ItemStack stack, MechSlotType expected) {
        MechWeaponKind kind = MechWeaponKind.fromItemStack(stack);
        return kind.slotType() == expected ? kind : MechWeaponKind.NONE;
    }

    private void onWeaponInventoryChanged(Container container) {
        if (this.syncingInventory || this.level().isClientSide) {
            return;
        }
        this.onWeaponInventoryUpdated();
        this.syncShieldBatteryFromInventory();
    }

    protected void syncShieldBatteryFromInventory() {
        int shieldSlot = -1;
        MechChassisSpec spec = this.getChassisSpec();
        for (int i = 0; i < spec.slotCount(); i++) {
            if (MechWeaponItem.isShieldGeneratorStack(this.weaponInventory.getItem(i))) {
                shieldSlot = i;
                break;
            }
        }
        if (shieldSlot >= 0) {
            ItemStack shoulderStack = this.weaponInventory.getItem(shieldSlot);
            int max = MechWeaponItem.getShieldMaxBattery(shoulderStack);
            int cur = MechWeaponItem.getShieldBattery(shoulderStack);
            this.entityData.set(DATA_SHIELD_MAX_BATTERY, max);
            this.entityData.set(DATA_SHIELD_BATTERY, cur);
            if (cur <= 0) {
                this.shieldActiveHoldTicks = 0;
                this.entityData.set(DATA_SHIELD_ACTIVE, false);
            }
        } else {
            this.entityData.set(DATA_SHIELD_MAX_BATTERY, MechWeaponItem.SHIELD_MAX_BATTERY);
            this.entityData.set(DATA_SHIELD_BATTERY, 0);
            this.shieldActiveHoldTicks = 0;
            this.shieldDrainRemainder = 0.0F;
            this.entityData.set(DATA_SHIELD_ACTIVE, false);
        }
    }

    public boolean canInterceptWithShield() {
        return this.isAlive()
                && !this.isUnderModification()
                && this.findInstalledShieldSlot() >= 0
                && this.getShieldBattery() > 0;
    }

    public void absorbShieldEnergyDamage(
            ServerLevel serverLevel,
            float rawDrain,
            Vec3 impactPos,
            @Nullable Entity attacker
    ) {
        if (!this.canInterceptWithShield() || rawDrain <= 0.0F) {
            return;
        }
        int shieldSlot = this.findInstalledShieldSlot();
        if (shieldSlot < 0) {
            return;
        }
        ItemStack shieldStack = this.weaponInventory.getItem(shieldSlot);
        if (!MechWeaponItem.isShieldGeneratorStack(shieldStack)) {
            return;
        }

        this.shieldActiveHoldTicks = SHIELD_HOLD_TICKS;
        this.entityData.set(DATA_SHIELD_ACTIVE, true);

        if (this.getTarget() == null && attacker != null) {
            Entity rootAttacker = IFactionUnit.rootEntity(attacker);
            if (rootAttacker instanceof LivingEntity living && living.isAlive() && !living.isSpectator()) {
                if (this.getFaction().isHostileTo(IFactionUnit.resolveFaction(living))) {
                    this.setTarget(living);
                }
            }
        }

        float totalDrain = Math.max(0.0F, rawDrain) + this.shieldDrainRemainder;
        int wholeDrain = (int) Math.floor(totalDrain);
        if (wholeDrain <= 0 && totalDrain >= 0.5F) {
            wholeDrain = 1;
            this.shieldDrainRemainder = 0.0F;
        } else {
            this.shieldDrainRemainder = totalDrain - wholeDrain;
        }

        int curBattery = MechWeaponItem.getShieldBattery(shieldStack);
        int nextBattery = Math.max(0, curBattery - wholeDrain);
        if (nextBattery != curBattery) {
            this.syncingInventory = true;
            try {
                MechWeaponItem.setShieldBattery(shieldStack, nextBattery);
                this.weaponInventory.setChanged();
            } finally {
                this.syncingInventory = false;
            }
            this.entityData.set(DATA_SHIELD_BATTERY, nextBattery);
        }
        this.entityData.set(DATA_SHIELD_HIT_SEQ, this.entityData.get(DATA_SHIELD_HIT_SEQ) + 1);

        serverLevel.sendParticles(ParticleTypes.ELECTRIC_SPARK, impactPos.x, impactPos.y, impactPos.z,
                8, 0.16D, 0.16D, 0.16D, 0.09D);
        serverLevel.sendParticles(ModParticles.VOXEL_SMOKE.get(), impactPos.x, impactPos.y, impactPos.z,
                3, 0.10D, 0.10D, 0.10D, 0.03D);
        serverLevel.playSound(null, impactPos.x, impactPos.y, impactPos.z,
                SoundEvents.AMETHYST_BLOCK_CHIME, SoundSource.HOSTILE, 0.85F, 1.35F + this.random.nextFloat() * 0.15F);
        serverLevel.playSound(null, impactPos.x, impactPos.y, impactPos.z,
                SoundEvents.SHIELD_BLOCK, SoundSource.HOSTILE, 0.70F, 1.15F);

        if (nextBattery <= 0) {
            this.shieldActiveHoldTicks = 0;
            this.shieldDrainRemainder = 0.0F;
            this.entityData.set(DATA_SHIELD_ACTIVE, false);
            serverLevel.playSound(null, this.getX(), this.getY() + 2.5D, this.getZ(),
                    SoundEvents.BEACON_DEACTIVATE, SoundSource.HOSTILE, 1.25F, 0.75F);
            serverLevel.playSound(null, this.getX(), this.getY() + 2.5D, this.getZ(),
                    SoundEvents.GLASS_BREAK, SoundSource.HOSTILE, 1.05F, 0.85F);
            for (int step = 0; step < 24; step++) {
                double ang = (Math.PI * 2.0D * step) / 24.0D;
                double px = this.getX() + Math.cos(ang) * ShieldFieldHelper.SHIELD_RADIUS;
                double pz = this.getZ() + Math.sin(ang) * ShieldFieldHelper.SHIELD_RADIUS;
                serverLevel.sendParticles(ParticleTypes.ELECTRIC_SPARK, px, this.getY() + 0.6D, pz,
                        3, 0.12D, 0.28D, 0.12D, 0.12D);
            }
        }
    }

    protected void tickServerShieldField(ServerLevel serverLevel, boolean hasLivingTarget) {
        if (this.findInstalledShieldSlot() >= 0
                && !this.isUnderModification()
                && this.getShieldBattery() > 0) {
            boolean engageHold = hasLivingTarget;
            if (!engageHold && this.tickCount % 10 == 0) {
                Faction myFaction = this.getFaction();
                AABB alertBox = this.getBoundingBox().inflate(40.0D, 16.0D, 40.0D);
                engageHold = !serverLevel.getEntitiesOfClass(
                        LivingEntity.class,
                        alertBox,
                        candidate -> candidate != this
                                && candidate.isAlive()
                                && !candidate.isSpectator()
                                && myFaction.isHostileTo(IFactionUnit.resolveFaction(candidate))
                ).isEmpty();
            }
            if (engageHold) {
                this.shieldActiveHoldTicks = SHIELD_HOLD_TICKS;
            } else if (this.shieldActiveHoldTicks > 0) {
                this.shieldActiveHoldTicks--;
            }
            this.entityData.set(DATA_SHIELD_ACTIVE, this.shieldActiveHoldTicks > 0);
        } else {
            this.shieldActiveHoldTicks = 0;
            this.entityData.set(DATA_SHIELD_ACTIVE, false);
        }
    }

    protected void tickClientShieldVisuals() {
        boolean hasShield = this.findInstalledShieldSlot() >= 0;
        this.prevShieldFieldAlpha = this.shieldFieldAlpha;
        float targetShieldAlpha = (hasShield
                && this.isShieldActiveClient()
                && this.getShieldBattery() > 0) ? 1.0F : 0.0F;
        this.shieldFieldAlpha = Mth.approach(this.shieldFieldAlpha, targetShieldAlpha, 0.16F);

        this.prevShieldHitFlash = this.shieldHitFlash;
        int hitSeq = this.entityData.get(DATA_SHIELD_HIT_SEQ);
        if (hitSeq != this.lastShieldHitSeq) {
            this.lastShieldHitSeq = hitSeq;
            this.shieldHitFlash = 1.0F;
        } else {
            this.shieldHitFlash = Math.max(0.0F, this.shieldHitFlash - 0.18F);
        }

        this.prevShieldCoreSpin = this.shieldCoreSpin;
        if (hasShield) {
            float spinRate = this.isShieldActiveClient() ? 0.14F : (this.getShieldBattery() > 0 ? 0.03F : 0.0F);
            this.shieldCoreSpin = (this.shieldCoreSpin + spinRate) % Mth.TWO_PI;
        } else {
            this.shieldCoreSpin = 0.0F;
        }
    }

    protected void tickClientBodyYawSync() {
        float targetBodyYaw = this.getSyncedBodyYaw();
        if (!this.bodyYawInitialized) {
            this.prevSyncedBodyYaw = targetBodyYaw;
            this.syncedBodyYaw = targetBodyYaw;
            this.yBodyRot = targetBodyYaw;
            this.yBodyRotO = targetBodyYaw;
            this.bodyYawInitialized = true;
        } else {
            this.prevSyncedBodyYaw = this.syncedBodyYaw;
            this.syncedBodyYaw = Mth.rotLerp(0.65F, this.syncedBodyYaw, targetBodyYaw);
            if (!this.inGuiPreview) {
                this.yBodyRot = Mth.rotLerp(0.65F, this.yBodyRot, targetBodyYaw);
            }
        }
    }

    protected void tickModificationLock(ServerLevel serverLevel) {
        if (this.activeModifierId != null) {
            ServerPlayer modifier = serverLevel.getServer().getPlayerList().getPlayer(this.activeModifierId);
            boolean valid = modifier != null
                    && modifier.isAlive()
                    && !modifier.isSpectator()
                    && modifier.distanceToSqr(this) <= MOD_INTERACT_MAX_DIST * MOD_INTERACT_MAX_DIST
                    && this.canBeModifiedBy(modifier)
                    && modifier.containerMenu instanceof MechModMenu menu
                    && menu.getMech() == this;
            if (!valid) {
                this.clearModificationLock();
            } else {
                this.enterMaintenanceStandby();
                this.onRelaxGimbalsForMaintenance();
            }
        }
    }

    public boolean isUnderModification() {
        return this.entityData.get(DATA_UNDER_MODIFICATION);
    }

    public boolean canBeModifiedBy(Player player) {
        if (!this.isAlive() || this.isRemoved() || player.isSpectator()) {
            return false;
        }
        if (player.isCreative()) {
            return true;
        }
        return !this.getFaction().isHostileTo(IFactionUnit.resolveFaction(player));
    }

    public boolean tryBeginModification(ServerPlayer player) {
        if (!this.canBeModifiedBy(player)) {
            return false;
        }
        if (this.activeModifierId != null && !this.activeModifierId.equals(player.getUUID())) {
            ServerPlayer existing = this.level().getServer() != null
                    ? this.level().getServer().getPlayerList().getPlayer(this.activeModifierId)
                    : null;
            if (existing != null
                    && existing.isAlive()
                    && existing.distanceToSqr(this) <= MOD_INTERACT_MAX_DIST * MOD_INTERACT_MAX_DIST
                    && existing.containerMenu instanceof MechModMenu menu
                    && menu.getMech() == this) {
                return false;
            }
        }
        this.activeModifierId = player.getUUID();
        this.entityData.set(DATA_UNDER_MODIFICATION, true);
        this.enterMaintenanceStandby();
        return true;
    }

    public void endModification(Player player) {
        if (this.activeModifierId != null && this.activeModifierId.equals(player.getUUID())) {
            this.activeModifierId = null;
            this.entityData.set(DATA_UNDER_MODIFICATION, false);
        }
    }

    public boolean isModifiedBy(Player player) {
        return this.activeModifierId != null && this.activeModifierId.equals(player.getUUID());
    }

    protected void clearModificationLock() {
        this.activeModifierId = null;
        this.entityData.set(DATA_UNDER_MODIFICATION, false);
    }

    protected void enterMaintenanceStandby() {
        this.getNavigation().stop();
        Vec3 vel = this.getDeltaMovement();
        this.setDeltaMovement(0.0D, vel.y, 0.0D);
        this.onEnterMaintenanceStandby();
    }

    protected void dropSalvagedWeapons(ServerLevel serverLevel) {
        double salvageChance = ModServerConfig.MECH_WEAPON_SALVAGE_CHANCE.get();
        int slotCount = this.getChassisSpec().slotCount();
        this.syncingInventory = true;
        try {
            for (int slot = 0; slot < slotCount; slot++) {
                ItemStack installed = this.weaponInventory.getItem(slot);
                this.weaponInventory.setItem(slot, ItemStack.EMPTY);
                if (installed.isEmpty()) {
                    continue;
                }
                if (serverLevel.random.nextDouble() < salvageChance) {
                    ItemEntity drop = new ItemEntity(
                            serverLevel,
                            this.getX() + (serverLevel.random.nextDouble() - 0.5D) * 0.9D,
                            this.getY() + 1.4D,
                            this.getZ() + (serverLevel.random.nextDouble() - 0.5D) * 0.9D,
                            installed.copy()
                    );
                    drop.setDeltaMovement(
                            (serverLevel.random.nextDouble() - 0.5D) * 0.28D,
                            0.25D + serverLevel.random.nextDouble() * 0.18D,
                            (serverLevel.random.nextDouble() - 0.5D) * 0.28D
                    );
                    serverLevel.addFreshEntity(drop);
                } else {
                    serverLevel.sendParticles(ParticleTypes.FLAME, this.getX(), this.getY() + 1.5D, this.getZ(),
                            6, 0.35D, 0.35D, 0.35D, 0.08D);
                    serverLevel.sendParticles(ModParticles.VOXEL_DEBRIS.get(), this.getX(), this.getY() + 1.5D, this.getZ(),
                            6, 0.35D, 0.35D, 0.35D, 0.16D);
                }
            }
        } finally {
            this.syncingInventory = false;
        }
    }

    protected void saveMechWeapons(CompoundTag compound) {
        ListTag weaponList = new ListTag();
        int slotCount = this.getChassisSpec().slotCount();
        for (int slot = 0; slot < slotCount; slot++) {
            ItemStack stack = this.weaponInventory.getItem(slot);
            if (!stack.isEmpty()) {
                CompoundTag entry = new CompoundTag();
                entry.putByte("Slot", (byte) slot);
                entry.put("Item", stack.save(this.registryAccess()));
                weaponList.add(entry);
            }
        }
        compound.put("MechWeapons", weaponList);
    }

    protected void loadMechWeapons(CompoundTag compound) {
        MechChassisSpec spec = this.getChassisSpec();
        int slotCount = spec.slotCount();
        int shieldCount = 0;
        this.syncingInventory = true;
        try {
            for (int slot = 0; slot < slotCount; slot++) {
                this.weaponInventory.setItem(slot, ItemStack.EMPTY);
            }
            if (compound.contains("MechWeapons", Tag.TAG_LIST)) {
                ListTag weaponList = compound.getList("MechWeapons", Tag.TAG_COMPOUND);
                for (int i = 0; i < weaponList.size(); i++) {
                    CompoundTag entry = weaponList.getCompound(i);
                    int slot = entry.getByte("Slot") & 0xFF;
                    if (slot < 0 || slot >= slotCount || !entry.contains("Item", Tag.TAG_COMPOUND)) {
                        continue;
                    }
                    ItemStack parsed = ItemStack.parseOptional(this.registryAccess(), entry.getCompound("Item"));
                    if (parsed.getItem() instanceof MechWeaponItem weaponItem) {
                        MechSlotType expected = spec.slot(slot).slotType();
                        if (weaponItem.getSlotType() == expected) {
                            if (weaponItem.getWeaponKind().isShieldGenerator()) {
                                if (shieldCount >= spec.maxShieldGenerators()) {
                                    continue;
                                }
                                shieldCount++;
                            }
                            this.weaponInventory.setItem(slot, parsed);
                        }
                    }
                }
            }
        } finally {
            this.syncingInventory = false;
        }
    }

    public boolean isCombatTargetLockedClient() {
        return this.entityData.get(DATA_COMBAT_TARGET_LOCKED);
    }

    public float getSyncedBodyYaw() {
        return this.entityData.get(DATA_BODY_YAW);
    }

    public float getInterpolatedSyncedBodyYaw(float partialTick) {
        return Mth.rotLerp(partialTick, this.prevSyncedBodyYaw, this.syncedBodyYaw);
    }

    public void setInGuiPreview(boolean inGuiPreview) {
        this.inGuiPreview = inGuiPreview;
    }

    public boolean isInGuiPreview() {
        return this.inGuiPreview;
    }

    public boolean isShieldActiveClient() {
        return this.entityData.get(DATA_SHIELD_ACTIVE);
    }

    public int getShieldBattery() {
        return this.entityData.get(DATA_SHIELD_BATTERY);
    }

    public int getShieldMaxBattery() {
        return Math.max(1, this.entityData.get(DATA_SHIELD_MAX_BATTERY));
    }

    public float getInterpolatedShieldFieldAlpha(float partialTick) {
        return Mth.lerp(partialTick, this.prevShieldFieldAlpha, this.shieldFieldAlpha);
    }

    public float getInterpolatedShieldHitFlash(float partialTick) {
        return Mth.lerp(partialTick, this.prevShieldHitFlash, this.shieldHitFlash);
    }

    public float getInterpolatedShieldCoreSpin(float partialTick) {
        return Mth.rotLerp(partialTick, this.prevShieldCoreSpin, this.shieldCoreSpin);
    }

    @Override
    public AABB getBoundingBoxForCulling() {
        double pad = this.findInstalledShieldSlot() >= 0
                ? ShieldFieldHelper.SHIELD_RADIUS + 0.5D
                : 2.2D;
        return this.getBoundingBox().inflate(pad);
    }

    @Override
    public boolean removeWhenFarAway(double distanceToClosestPlayer) {
        return false;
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
    }

    @Override
    public Mob asChainfistEntity() {
        return this;
    }

    @Override
    public boolean isChainfistSuppressed() {
        return this.isInGuiPreview() || this.isUnderModification();
    }

    @Override
    public boolean isChainfistCombatLockedClient() {
        return this.isCombatTargetLockedClient();
    }

    @Override
    public List<ChainfistBehavior.ArmChannel> getChainfistChannels() {
        return List.of();
    }
}
