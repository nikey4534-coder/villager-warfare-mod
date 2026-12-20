package com.villagerwarfare.entity.mech;

import com.villagerwarfare.combat.ChainfistBehavior;
import com.villagerwarfare.combat.CombatFacingGuard;
import com.villagerwarfare.combat.ControlTenacityHelper;
import com.villagerwarfare.combat.IChainfistWielder;
import com.villagerwarfare.combat.IDisplacementAnchored;
import com.villagerwarfare.combat.IShieldFieldProjector;
import com.villagerwarfare.combat.MechMeleePolicy;
import com.villagerwarfare.combat.RaycastHelper;
import com.villagerwarfare.combat.ShieldFieldHelper;
import com.villagerwarfare.combat.UnitTag;
import com.villagerwarfare.combat.UnitTagHelper;
import com.villagerwarfare.config.ModServerConfig;
import com.villagerwarfare.entity.common.Faction;
import com.villagerwarfare.entity.common.IFactionUnit;
import com.villagerwarfare.entity.common.ISquadCommandable;
import com.villagerwarfare.entity.common.SquadOrderMode;
import com.villagerwarfare.entity.projectile.ShellStats;
import com.villagerwarfare.item.mech.MechChassisSpec;
import com.villagerwarfare.item.mech.MechSlotType;
import com.villagerwarfare.item.mech.MechWeaponItem;
import com.villagerwarfare.item.mech.MechWeaponKind;
import com.villagerwarfare.menu.MechModMenu;
import com.villagerwarfare.registry.ModDamageTypes;
import com.villagerwarfare.registry.ModParticles;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.nbt.Tag;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.Container;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.PathfinderMob;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.control.BodyRotationControl;
import net.minecraft.world.entity.ai.control.MoveControl;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.entity.ai.util.DefaultRandomPos;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;
import org.jetbrains.annotations.Nullable;
import software.bernie.geckolib.animatable.GeoEntity;

/**
 * Shared base class for all modular heavy mechs ({@link HeavyMechEntity}, {@link BastionMechEntity}, etc.):
 * handles multi-slot weapon inventories, modification locking, Shield Generator field interception,
 * synchronized combat body yaw + GUI preview isolation, dual-arm ranged/thermal/melee systems,
 * stride & death collapse lifecycle, battle salvage drops, and {@link IChainfistWielder}.
 */
public abstract class AbstractModularMechEntity extends PathfinderMob
        implements GeoEntity, IFactionUnit, ISquadCommandable, IChainfistWielder, IDisplacementAnchored, IShieldFieldProjector {

    public record MechMeleeStats(
            float bareDamage,
            int bareCooldownTicks,
            double bareAoeRange,
            double bareInnerRadius,
            double barePushScale,
            float bareAttackPitch,
            float seismicDamage,
            double seismicRange,
            double seismicShockwaveRadius,
            float pileBunkerDamage,
            double pileBunkerRange
    ) {
    }

    public static final class MechMeleeStepState {
        public int heavyMeleeStaggerTicks = 0;
        public boolean nextBareSwingLeft = true;

        public void tickCooldown() {
            if (this.heavyMeleeStaggerTicks > 0) {
                this.heavyMeleeStaggerTicks--;
            }
        }
    }

    protected static final double MOD_INTERACT_MAX_DIST = 7.5D;
    protected static final int SHIELD_HOLD_TICKS = 100;
    protected static final float FORWARD_MOVE_ALIGN_TOLERANCE_DEG = 12.0F;
    private static final String TAG_COMMANDER_UUID = "CommanderUuid";
    private static final String TAG_SQUAD_ORDER_MODE = "SquadOrderMode";
    private static final String TAG_SQUAD_ORDER_POS = "SquadOrderPos";

    protected static final int GATLING_ACCUM_NUM = 5;
    protected static final int GATLING_ACCUM_DENOM = 6;
    // 24 real 20 Hz server ticks (1.20s, tracked via entity.tickCount so combat goals running at 10 Hz
    // without requiresUpdateEveryTick() do not double the duration) matches the 1.18s native 1.0x spin-up
    // core of gatling_spinup.ogg, which retains a seamless full-RPM tail through 1.45s for crossfading.
    protected static final int GATLING_SPINUP_TICKS = 24;
    protected static final int GATLING_SWEEP_HOLD_TICKS = 10;
    protected static final float GATLING_HEAT_PER_ROUND = 1.35F;
    protected static final float GATLING_COOL_NORMAL_PER_TICK = 1.10F;
    protected static final float GATLING_COOL_OVERHEAT_PER_TICK = 1.25F;
    protected static final int SHOTGUN_COOLDOWN_TICKS = 24;
    protected static final int SHOTGUN_PELLET_COUNT = 9;
    protected static final int BURST_SHOT_COUNT = 3;
    protected static final int BURST_SHOT_INTERVAL_TICKS = 2;
    protected static final int BURST_CYCLE_COOLDOWN_TICKS = 16;

    protected static final int SEISMIC_HAMMER_COOLDOWN_TICKS = 48;
    protected static final int PILE_BUNKER_COOLDOWN_TICKS = 76;
    protected static final int HEAVY_MELEE_STAGGER_TICKS = 12;
    protected static final double MELEE_CONE_COS_HALF = 0.5D; // cos(60°) -> full 120° frontal fan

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

    protected boolean destructionTriggered = false;
    protected boolean combatBodyLockActive = false;
    protected float lockedCombatBodyYaw = 0.0F;
    protected boolean pivotingInPlace = false;
    protected int serverMeleeAnimTicks = 0;
    protected float prevStridePhase = 0.0F;
    protected float stridePhase = 0.0F;
    protected float prevStrideAmplitude = 0.0F;
    protected float strideAmplitude = 0.0F;
    protected int clientLeftMeleeTicks = 0;
    protected int clientRightMeleeTicks = 0;

    // Tactical Baton squad command state (shared by HeavyMechEntity & BastionMechEntity)
    @Nullable
    private UUID commanderUuid;
    private SquadOrderMode squadOrderMode = SquadOrderMode.NONE;
    @Nullable
    private BlockPos squadOrderPos;

    protected AbstractModularMechEntity(EntityType<? extends AbstractModularMechEntity> entityType, Level level) {
        super(entityType, level);
        this.moveControl = new ForwardOnlyMechMoveControl(this);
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

    public abstract MechArmRuntime getRightArmRuntime();

    public abstract MechArmRuntime getLeftArmRuntime();

    public abstract MechWeaponKind getRightArmWeapon();

    public abstract MechWeaponKind getLeftArmWeapon();

    public abstract Vec3 getArmGimbalPos(MechArmRuntime arm);

    protected abstract MechMeleeStats getMeleeStats();

    protected abstract void onTriggerMechanicalDestruction(ServerLevel serverLevel);

    protected abstract void onWeaponInventoryUpdated();

    protected abstract void onEnterMaintenanceStandby();

    protected abstract void onRelaxGimbalsForMaintenance();

    public boolean canUseMeleeSlam() {
        return !(this.getRightArmWeapon().isRangedArmWeapon() && this.getLeftArmWeapon().isRangedArmWeapon());
    }

    @Nullable
    public String getExtraScreenStatusKey() {
        return null;
    }

    public int getExtraScreenStatusColor() {
        return 0xFF34FFB9;
    }

    @Override
    public boolean isDisplacementAnchored() {
        return false;
    }

    @Override
    public Entity asShieldEntity() {
        return this;
    }

    @Override
    public boolean isShieldHiddenInPreview() {
        return this.isInGuiPreview();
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

    protected void saveCommonMechData(CompoundTag compound) {
        compound.putInt("Faction", this.getFaction().id());
        this.getRightArmRuntime().saveThermal(compound, "Right");
        this.getLeftArmRuntime().saveThermal(compound, "Left");
        this.saveMechWeapons(compound);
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

    protected void loadCommonMechData(CompoundTag compound) {
        if (compound.contains("Faction")) {
            int id = compound.getInt("Faction");
            Faction[] values = Faction.values();
            this.setFaction(id >= 0 && id < values.length ? values[id] : Faction.EMERALD);
        }
        this.getRightArmRuntime().loadThermal(compound, this.entityData, "Right");
        this.getLeftArmRuntime().loadThermal(compound, this.entityData, "Left");
        this.loadMechWeapons(compound);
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

    // -------------------------------------------------------------------------
    // Forward-Only Chassis Locomotion & Body-Yaw Lock
    // -------------------------------------------------------------------------
    @Override
    protected BodyRotationControl createBodyControl() {
        return new BodyRotationControl(this) {
            @Override
            public void clientTick() {
                if (!AbstractModularMechEntity.this.level().isClientSide && !AbstractModularMechEntity.this.isInGuiPreview()) {
                    AbstractModularMechEntity.this.yBodyRot = AbstractModularMechEntity.this.getYRot();
                }
                AbstractModularMechEntity.this.yHeadRot = Mth.rotateIfNecessary(
                        AbstractModularMechEntity.this.yHeadRot,
                        AbstractModularMechEntity.this.yBodyRot,
                        (float) AbstractModularMechEntity.this.getMaxHeadYRot()
                );
            }
        };
    }

    protected float getChassisMoveTurnSpeedDeg() {
        return 14.0F;
    }

    protected boolean canChassisMoveForward() {
        return !this.isUnderModification() && !this.isDisplacementAnchored();
    }

    public boolean isActivelySteeringAlongPath() {
        return this.canChassisMoveForward()
                && !this.getNavigation().isDone()
                && this.getNavigation().getPath() != null
                && !this.getNavigation().getPath().isDone();
    }

    @Override
    public void travel(Vec3 travelVector) {
        Vec3 forwardOnlyInput = new Vec3(0.0D, travelVector.y, Math.max(0.0D, travelVector.z));
        if (!this.level().isClientSide) {
            this.setYRot(this.yBodyRot);
        }
        super.travel(forwardOnlyInput);

        if (!this.level().isClientSide && this.onGround() && this.hurtTime <= 0 && !this.hasImpulse) {
            Vec3 vel = this.getDeltaMovement();
            if (forwardOnlyInput.z > 1.0E-4D) {
                Vec3 fwd = this.getHorizontalForward();
                double forwardSpeed = Math.max(0.0D, vel.x * fwd.x + vel.z * fwd.z);
                this.setDeltaMovement(fwd.x * forwardSpeed, vel.y, fwd.z * forwardSpeed);
            } else if (this.pivotingInPlace) {
                this.setDeltaMovement(0.0D, vel.y, 0.0D);
            }
        }
    }

    protected static class ForwardOnlyMechMoveControl extends MoveControl {
        private final AbstractModularMechEntity mech;

        protected ForwardOnlyMechMoveControl(AbstractModularMechEntity mech) {
            super(mech);
            this.mech = mech;
        }

        @Override
        public void strafe(float forward, float strafe) {
            // Mechs can only move straight forward along their chassis facing; strafing/backpedaling is forbidden.
        }

        @Override
        public void tick() {
            this.mob.setXxa(0.0F);
            this.mech.pivotingInPlace = false;
            if (!this.mech.canChassisMoveForward()) {
                this.operation = Operation.WAIT;
                this.mob.setZza(0.0F);
                this.mob.setSpeed(0.0F);
                return;
            }

            if (this.operation == Operation.MOVE_TO) {
                this.operation = Operation.WAIT;
                double dx = this.wantedX - this.mob.getX();
                double dz = this.wantedZ - this.mob.getZ();
                double dy = this.wantedY - this.mob.getY();
                double horizDistSqr = dx * dx + dz * dz;
                if (horizDistSqr < 2.5E-7D) {
                    this.mob.setZza(0.0F);
                    this.mob.setSpeed(0.0F);
                    return;
                }

                float desiredYaw = (float) (Mth.atan2(dz, dx) * Mth.RAD_TO_DEG) - 90.0F;
                float turnSpeed = this.mech.getChassisMoveTurnSpeedDeg();
                float nextYaw = turnSpeed > 0.0F
                        ? Mth.approachDegrees(this.mech.yBodyRot, desiredYaw, turnSpeed)
                        : this.mech.yBodyRot;
                this.mech.yBodyRot = nextYaw;
                this.mech.setYRot(nextYaw);
                if (this.mech.getTarget() == null) {
                    this.mech.yHeadRot = Mth.approachDegrees(
                            this.mech.yHeadRot,
                            nextYaw,
                            Math.max(turnSpeed, 16.0F)
                    );
                }
                this.mech.recordCombatBodyYaw(nextYaw);

                float absErr = Math.abs(Mth.wrapDegrees(desiredYaw - nextYaw));
                if (absErr > FORWARD_MOVE_ALIGN_TOLERANCE_DEG) {
                    this.mech.pivotingInPlace = true;
                    this.mob.setSpeed(0.0F);
                    this.mob.setZza(0.0F);
                    return;
                }

                float alignScale = Mth.lerp(absErr / FORWARD_MOVE_ALIGN_TOLERANCE_DEG, 1.0F, 0.72F);
                this.mob.setSpeed((float) (this.speedModifier
                        * this.mob.getAttributeValue(Attributes.MOVEMENT_SPEED)
                        * alignScale));
                if (dy > (double) this.mob.maxUpStep()
                        && horizDistSqr < (double) Math.max(1.0F, this.mob.getBbWidth())) {
                    this.mob.getJumpControl().jump();
                    this.operation = Operation.JUMPING;
                }
            } else if (this.operation == Operation.JUMPING) {
                this.mob.setSpeed((float) (this.speedModifier * this.mob.getAttributeValue(Attributes.MOVEMENT_SPEED)));
                if (this.mob.onGround()) {
                    this.operation = Operation.WAIT;
                }
            } else {
                this.operation = Operation.WAIT;
                this.mob.setZza(0.0F);
                this.mob.setSpeed(0.0F);
            }
        }
    }

    // -------------------------------------------------------------------------
    // Shared Body-Yaw Lock, Geometry, Stride, Arm Combat & Death Lifecycle
    // -------------------------------------------------------------------------
    protected void recordCombatBodyYaw(float bodyYaw) {
        this.combatBodyLockActive = true;
        this.lockedCombatBodyYaw = bodyYaw;
    }

    protected void clearCombatBodyLock() {
        this.combatBodyLockActive = false;
    }

    protected void applyPostTickCombatBodyYawLock(boolean keepLocked) {
        if (!this.isUnderModification() && this.combatBodyLockActive && keepLocked) {
            this.yBodyRot = this.lockedCombatBodyYaw;
            this.setYRot(this.lockedCombatBodyYaw);
        } else {
            this.combatBodyLockActive = false;
        }
        this.entityData.set(DATA_BODY_YAW, this.yBodyRot);
    }

    protected Vec3 getHorizontalForward() {
        return Vec3.directionFromRotation(0.0F, this.yBodyRot).normalize();
    }

    protected Vec3 getHorizontalRight(Vec3 fwd) {
        return new Vec3(-fwd.z, 0.0D, fwd.x).normalize();
    }

    protected Vec3 horizontalAwayDir(Vec3 targetPos) {
        Vec3 away = targetPos.subtract(this.position());
        Vec3 horiz = new Vec3(away.x, 0.0D, away.z);
        return horiz.lengthSqr() > 1.0E-4D ? horiz.normalize() : this.getHorizontalForward();
    }

    protected static boolean hasColliderBlock(Level level, Vec3 start, Vec3 end) {
        return level.clip(new ClipContext(
                start, end, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, CollisionContext.empty()
        )).getType() != HitResult.Type.MISS;
    }

    protected Vec3 clampMuzzleForTarget(
            Vec3 pivot,
            Vec3 aimDir,
            double barrelLen,
            @Nullable LivingEntity target,
            ServerLevel level
    ) {
        double spawnDist = barrelLen;
        if (target != null && target.isAlive()) {
            double distToCenter = pivot.distanceTo(target.getBoundingBox().getCenter());
            spawnDist = Math.min(barrelLen, Math.max(0.45D, distToCenter - 0.25D));
        }
        Vec3 desired = pivot.add(aimDir.scale(spawnDist));
        BlockHitResult clip = level.clip(new ClipContext(
                pivot, desired, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, CollisionContext.empty()
        ));
        if (clip.getType() != HitResult.Type.MISS) {
            double hitDist = pivot.distanceTo(clip.getLocation());
            spawnDist = Math.max(0.25D, Math.min(spawnDist, hitDist - 0.15D));
            desired = pivot.add(aimDir.scale(spawnDist));
        }
        return desired;
    }

    public static double getArmBarrelLength(MechWeaponKind kind) {
        return switch (kind) {
            case ARM_SHOTGUN -> 1.0625D;
            case ARM_BURST_RIFLE -> 1.3125D;
            default -> 1.375D;
        };
    }

    public Vec3 getArmAimDirection(MechArmRuntime arm) {
        float relYaw = this.entityData.get(arm.relYawAcc);
        float pitch = this.entityData.get(arm.pitchAcc);
        return Vec3.directionFromRotation(pitch, this.yBodyRot + relYaw).normalize();
    }

    public Vec3 getArmMuzzlePos(MechArmRuntime arm, MechWeaponKind kind) {
        return this.getArmGimbalPos(arm).add(this.getArmAimDirection(arm).scale(getArmBarrelLength(kind)));
    }

    protected Vec3 getArmMuzzlePosForTarget(
            MechArmRuntime arm,
            MechWeaponKind kind,
            @Nullable LivingEntity target,
            ServerLevel level
    ) {
        return this.clampMuzzleForTarget(
                this.getArmGimbalPos(arm),
                this.getArmAimDirection(arm),
                getArmBarrelLength(kind),
                target,
                level
        );
    }

    protected void relaxArmGimbal(MechArmRuntime arm) {
        float relYaw = Mth.approachDegrees(this.entityData.get(arm.relYawAcc), 0.0F, 8.0F);
        float pitch = Mth.approachDegrees(this.entityData.get(arm.pitchAcc), 0.0F, 8.0F);
        this.entityData.set(arm.relYawAcc, relYaw);
        this.entityData.set(arm.pitchAcc, pitch);
    }

    protected void relaxIdleArmsIfNotFinishingChainfist() {
        MechArmRuntime rightArm = this.getRightArmRuntime();
        MechArmRuntime leftArm = this.getLeftArmRuntime();
        this.relaxIdleArm(rightArm, this.getRightArmWeapon());
        this.relaxIdleArm(leftArm, this.getLeftArmWeapon());
        this.relaxArmGimbal(rightArm);
        this.relaxArmGimbal(leftArm);
    }

    protected void relaxRangedArmsWithoutPrimary() {
        this.relaxRangedArmWithoutPrimary(this.getRightArmRuntime(), this.getRightArmWeapon());
        this.relaxRangedArmWithoutPrimary(this.getLeftArmRuntime(), this.getLeftArmWeapon());
    }

    private void relaxRangedArmWithoutPrimary(MechArmRuntime arm, MechWeaponKind weapon) {
        if (weapon.isMeleeArmWeapon()) {
            return;
        }
        if (weapon == MechWeaponKind.ARM_GATLING && arm.isGatlingSweepingHot(this.tickCount)) {
            arm.setActiveFiring(this.entityData, true, false);
            return;
        }
        arm.resetCombatState(this.entityData);
    }

    private void relaxIdleArm(MechArmRuntime arm, MechWeaponKind weapon) {
        if (weapon == MechWeaponKind.ARM_GATLING) {
            if (arm.isGatlingSweepingHot(this.tickCount)) {
                return;
            }
            // Wait one tick for the 10 Hz targetSelector/goalSelector update when a target dies on
            // an off-parity tick mid-spin-up so immediate retargeting does not discard spool progress.
            if (arm.spinUpStartTick >= 0 && this.tickCount > 1 && ((this.tickCount + this.getId()) & 1) != 0) {
                return;
            }
            arm.resetCombatState(this.entityData);
            return;
        }
        if (!arm.getChainChannel().isEquipped()
                || !arm.getChainChannel().isFinishingSwing(this.entityData)) {
            arm.resetChainfistState(this.entityData);
            arm.setActiveFiring(this.entityData, false, false);
        }
    }

    protected void tickArmThermal(ServerLevel serverLevel, MechArmRuntime arm, MechWeaponKind weapon) {
        if (weapon != MechWeaponKind.ARM_GATLING) {
            if (arm.heat > 0.0F || arm.overheated) {
                arm.heat = 0.0F;
                arm.overheated = false;
                this.entityData.set(arm.heatAcc, 0.0F);
                this.entityData.set(arm.overheatedAcc, false);
            }
            return;
        }

        boolean firingNow = this.entityData.get(arm.firingAcc);
        if (arm.overheated) {
            arm.heat = Math.max(0.0F, arm.heat - GATLING_COOL_OVERHEAT_PER_TICK);
            if (this.tickCount % 2 == 0) {
                Vec3 muzzle = this.getArmMuzzlePos(arm, weapon);
                Vec3 barrelDir = this.getArmAimDirection(arm);
                serverLevel.sendParticles(ModParticles.VOXEL_SMOKE.get(), muzzle.x, muzzle.y, muzzle.z,
                        2, 0.08D, 0.08D, 0.08D, 0.03D);
                serverLevel.sendParticles(ParticleTypes.SMOKE, muzzle.x, muzzle.y, muzzle.z,
                        2, 0.05D, 0.05D, 0.05D, 0.02D);
                if (arm.heat > 55.0F && this.tickCount % 4 == 0) {
                    serverLevel.sendParticles(
                            ParticleTypes.FLAME,
                            muzzle.x - barrelDir.x * 0.25D,
                            muzzle.y - barrelDir.y * 0.25D,
                            muzzle.z - barrelDir.z * 0.25D,
                            1, 0.04D, 0.04D, 0.04D, 0.01D
                    );
                }
            }
            if (this.tickCount % 16 == 0) {
                Vec3 muzzle = this.getArmMuzzlePos(arm, weapon);
                serverLevel.playSound(null, muzzle.x, muzzle.y, muzzle.z,
                        SoundEvents.FIRE_EXTINGUISH, SoundSource.HOSTILE, 0.45F, 1.35F);
            }
            if (arm.heat <= 0.0F) {
                arm.overheated = false;
            }
        } else if (!firingNow && arm.heat > 0.0F) {
            arm.heat = Math.max(0.0F, arm.heat - GATLING_COOL_NORMAL_PER_TICK);
        }

        if (firingNow && arm.heat >= 65.0F && this.tickCount % 3 == 0) {
            Vec3 muzzle = this.getArmMuzzlePos(arm, weapon);
            serverLevel.sendParticles(ModParticles.VOXEL_SMOKE.get(), muzzle.x, muzzle.y, muzzle.z,
                    1, 0.04D, 0.04D, 0.04D, 0.02D);
        }

        this.entityData.set(arm.heatAcc, arm.heat);
        this.entityData.set(arm.overheatedAcc, arm.overheated);
    }

    protected void fireArmGatlingRound(ServerLevel serverLevel, MechArmRuntime arm, @Nullable LivingEntity target) {
        Vec3 barrelDir = this.getArmAimDirection(arm);
        Vec3 muzzle = this.getArmMuzzlePosForTarget(arm, MechWeaponKind.ARM_GATLING, target, serverLevel);
        RaycastHelper.fireHitscan(serverLevel, this, muzzle, barrelDir, ShellStats.HEAVY_MECH_GATLING_ROUND, 1, true);
        this.entityData.set(arm.fireSeqAcc, this.entityData.get(arm.fireSeqAcc) + 1);

        if (target != null && !target.isAlive() && this.getTarget() == target) {
            LivingEntity nextTarget = this.findImmediateSweepTarget(serverLevel, target);
            if (nextTarget != null) {
                this.setTarget(nextTarget);
            }
        }

        arm.heat = Math.min(100.0F, arm.heat + GATLING_HEAT_PER_ROUND);
        if (arm.heat >= 100.0F && !arm.overheated) {
            arm.overheated = true;
            serverLevel.playSound(null, muzzle.x, muzzle.y, muzzle.z,
                    SoundEvents.LAVA_EXTINGUISH, SoundSource.HOSTILE, 0.95F, 0.78F);
            serverLevel.playSound(null, muzzle.x, muzzle.y, muzzle.z,
                    SoundEvents.FIRE_EXTINGUISH, SoundSource.HOSTILE, 0.90F, 0.75F);
            serverLevel.sendParticles(ModParticles.VOXEL_SMOKE.get(), muzzle.x, muzzle.y, muzzle.z,
                    8, 0.14D, 0.14D, 0.14D, 0.06D);
        }
    }

    protected void fireArmShotgunBlast(ServerLevel serverLevel, MechArmRuntime arm, @Nullable LivingEntity target) {
        Vec3 barrelDir = this.getArmAimDirection(arm);
        Vec3 muzzle = this.getArmMuzzlePosForTarget(arm, MechWeaponKind.ARM_SHOTGUN, target, serverLevel);
        RaycastHelper.fireHitscan(
                serverLevel, this, muzzle, barrelDir,
                ShellStats.MECH_HEAVY_SHOTGUN_PELLET, SHOTGUN_PELLET_COUNT, true
        );
        this.entityData.set(arm.fireSeqAcc, this.entityData.get(arm.fireSeqAcc) + 1);

        serverLevel.sendParticles(ModParticles.MUZZLE_FLASH.get(), muzzle.x, muzzle.y, muzzle.z,
                2, 0.08D, 0.08D, 0.08D, 0.03D);
        serverLevel.sendParticles(ModParticles.VOXEL_SMOKE.get(), muzzle.x, muzzle.y, muzzle.z,
                5, 0.12D, 0.10D, 0.12D, 0.04D);
        serverLevel.playSound(null, muzzle.x, muzzle.y, muzzle.z,
                SoundEvents.GENERIC_EXPLODE.value(), SoundSource.HOSTILE,
                0.75F, 1.48F + this.random.nextFloat() * 0.14F);
        serverLevel.playSound(null, muzzle.x, muzzle.y, muzzle.z,
                SoundEvents.FIREWORK_ROCKET_BLAST, SoundSource.HOSTILE,
                1.15F, 0.72F + this.random.nextFloat() * 0.12F);
    }

    protected void fireArmBurstRound(ServerLevel serverLevel, MechArmRuntime arm, @Nullable LivingEntity target) {
        Vec3 barrelDir = this.getArmAimDirection(arm);
        Vec3 muzzle = this.getArmMuzzlePosForTarget(arm, MechWeaponKind.ARM_BURST_RIFLE, target, serverLevel);
        RaycastHelper.fireHitscan(serverLevel, this, muzzle, barrelDir, ShellStats.MECH_BURST_RIFLE_ROUND, 1, true);
        this.entityData.set(arm.fireSeqAcc, this.entityData.get(arm.fireSeqAcc) + 1);

        serverLevel.playSound(null, muzzle.x, muzzle.y, muzzle.z,
                SoundEvents.FIREWORK_ROCKET_BLAST, SoundSource.HOSTILE,
                0.95F, 1.55F + this.random.nextFloat() * 0.12F);
    }

    protected void tickDualRangedArms(
            ServerLevel serverLevel,
            LivingEntity primaryTarget,
            boolean anchored,
            double scanHalfAngleDeg
    ) {
        MechArmRuntime rightArm = this.getRightArmRuntime();
        MechArmRuntime leftArm = this.getLeftArmRuntime();
        MechWeaponKind rightKind = this.getRightArmWeapon();
        MechWeaponKind leftKind = this.getLeftArmWeapon();

        boolean rightRanged = rightKind.isRangedArmWeapon();
        boolean leftRanged = leftKind.isRangedArmWeapon();

        if (!rightRanged) {
            if (!rightKind.isMeleeArmWeapon()) {
                rightArm.resetCombatState(this.entityData);
            }
            this.relaxArmGimbal(rightArm);
        }
        if (!leftRanged) {
            if (!leftKind.isMeleeArmWeapon()) {
                leftArm.resetCombatState(this.entityData);
            }
            this.relaxArmGimbal(leftArm);
        }
        if (!rightRanged && !leftRanged) {
            return;
        }

        double scanRadius = Math.max(
                rightRanged ? rightKind.effectiveRange() : 0.0D,
                leftRanged ? leftKind.effectiveRange() : 0.0D
        );
        Vec3 bodyFwd = this.getHorizontalForward();
        double coneCos = Math.cos(Math.toRadians(scanHalfAngleDeg));

        AABB box = this.getBoundingBox().inflate(scanRadius, 20.0D, scanRadius);
        List<LivingEntity> pool = serverLevel.getEntitiesOfClass(LivingEntity.class, box, candidate -> {
            if (candidate == this || !candidate.isAlive() || candidate.isSpectator()) {
                return false;
            }
            if (!this.getFaction().isHostileTo(IFactionUnit.resolveFaction(candidate))) {
                return false;
            }
            if (this.distanceToSqr(candidate) > scanRadius * scanRadius) {
                return false;
            }
            Vec3 horiz = new Vec3(candidate.getX() - this.getX(), 0.0D, candidate.getZ() - this.getZ());
            if (horiz.lengthSqr() > 1.0E-4D && bodyFwd.dot(horiz.normalize()) < coneCos) {
                return false;
            }
            return this.getSensing().hasLineOfSight(candidate);
        });

        if (primaryTarget.isAlive() && this.getSensing().hasLineOfSight(primaryTarget) && !pool.contains(primaryTarget)) {
            pool.add(primaryTarget);
        }

        // Acquire shorter-range arm first (or right arm on tie) so second arm splits onto flanking threats
        MechArmRuntime firstArm;
        MechWeaponKind firstKind;
        MechArmRuntime secondArm;
        MechWeaponKind secondKind;
        if (rightRanged && (!leftRanged || rightKind.effectiveRange() <= leftKind.effectiveRange())) {
            firstArm = rightArm;
            firstKind = rightKind;
            secondArm = leftArm;
            secondKind = leftKind;
        } else {
            firstArm = leftArm;
            firstKind = leftKind;
            secondArm = rightArm;
            secondKind = rightKind;
        }

        LivingEntity firstTarget = firstKind.isRangedArmWeapon()
                ? this.pickRangedArmTarget(firstArm, firstKind, pool, -1, anchored)
                : null;
        int claimedId = firstTarget != null ? firstTarget.getId() : -1;
        LivingEntity secondTarget = secondKind.isRangedArmWeapon()
                ? this.pickRangedArmTarget(secondArm, secondKind, pool, claimedId, anchored)
                : null;

        this.tickSingleRangedArm(serverLevel, firstArm, firstKind, firstTarget, anchored);
        this.tickSingleRangedArm(serverLevel, secondArm, secondKind, secondTarget, anchored);
    }

    @Nullable
    protected LivingEntity pickRangedArmTarget(
            MechArmRuntime arm,
            MechWeaponKind kind,
            List<LivingEntity> pool,
            int claimedTargetId,
            boolean anchored
    ) {
        if (pool.isEmpty()) {
            return null;
        }
        double maxRangeSqr = kind.effectiveRange() * kind.effectiveRange();
        float minYaw = arm.minYawDeg(anchored);
        float maxYaw = arm.maxYawDeg(anchored);
        LivingEntity best = null;
        double bestScore = -Double.MAX_VALUE;

        for (LivingEntity candidate : pool) {
            double distSqr = this.distanceToSqr(candidate);
            if (distSqr > maxRangeSqr) {
                continue;
            }
            Vec3 gimbalPos = this.getArmGimbalPos(arm);
            Vec3 delta = candidate.getBoundingBox().getCenter().subtract(gimbalPos);
            float worldYaw = (float) (Mth.atan2(-delta.x, delta.z) * Mth.RAD_TO_DEG);
            float relYaw = Mth.wrapDegrees(worldYaw - this.yBodyRot);
            if (relYaw < minYaw - 5.0F || relYaw > maxYaw + 5.0F) {
                continue;
            }

            double dist = Math.sqrt(distSqr);
            double score = 50.0D - dist * 1.1D;
            ShellStats armStats = kind.primaryShellStats();
            float dmgMult = armStats != null ? armStats.damageProfile().computeMultiplier(candidate) : 1.0F;
            if (dmgMult <= 0.15F) {
                score -= 160.0D;
            } else {
                if (UnitTagHelper.isLight(candidate)) {
                    score += 36.0D;
                }
                if (UnitTagHelper.isAir(candidate) && kind != MechWeaponKind.ARM_SHOTGUN) {
                    score += 32.0D;
                } else if (UnitTagHelper.hasTag(candidate, UnitTag.INFANTRY)) {
                    score += 22.0D;
                }
                if (UnitTagHelper.hasTag(candidate, UnitTag.ARMORED)) {
                    score -= 12.0D;
                }
            }
            boolean matchesSide = arm.sideSign > 0 ? relYaw >= -3.0F : relYaw <= 3.0F;
            score += matchesSide ? 18.0D : -8.0D;
            if (candidate.getId() == arm.targetEntityId) {
                score += 12.0D;
            }
            if (claimedTargetId != -1 && candidate.getId() == claimedTargetId) {
                score -= 42.0D;
            }
            if (score > bestScore) {
                bestScore = score;
                best = candidate;
            }
        }
        return best;
    }

    protected void tickSingleRangedArm(
            ServerLevel serverLevel,
            MechArmRuntime arm,
            MechWeaponKind kind,
            @Nullable LivingEntity target,
            boolean anchored
    ) {
        if (arm.cooldownTicks > 0) {
            arm.cooldownTicks--;
        }
        if (arm.soundCooldown > 0) {
            arm.soundCooldown--;
        }
        if (arm.spinSoundCooldown > 0) {
            arm.spinSoundCooldown--;
        }

        if (!kind.isRangedArmWeapon()) {
            if (!kind.isMeleeArmWeapon()) {
                arm.resetCombatState(this.entityData);
            }
            this.relaxArmGimbal(arm);
            return;
        }

        if (target == null || !target.isAlive()) {
            if (kind == MechWeaponKind.ARM_GATLING && arm.isGatlingSweepingHot(this.tickCount)) {
                arm.setActiveFiring(this.entityData, true, false);
            } else {
                arm.resetCombatState(this.entityData);
            }
            this.relaxArmGimbal(arm);
            return;
        }

        arm.targetEntityId = target.getId();
        Vec3 gimbalPos = this.getArmGimbalPos(arm);
        Vec3 delta = target.getBoundingBox().getCenter().subtract(gimbalPos);
        double horizDist = Math.sqrt(delta.x * delta.x + delta.z * delta.z);
        float desiredWorldYaw = (float) (Mth.atan2(-delta.x, delta.z) * Mth.RAD_TO_DEG);
        float desiredRelYaw = Mth.wrapDegrees(desiredWorldYaw - this.yBodyRot);
        float clampedRelYaw = Mth.clamp(desiredRelYaw, arm.minYawDeg(anchored), arm.maxYawDeg(anchored));
        float desiredPitch = Mth.clamp(
                (float) (-Mth.atan2(delta.y, Math.max(1.0E-4D, horizDist)) * Mth.RAD_TO_DEG),
                -42.0F,
                38.0F
        );

        float nextRelYaw = Mth.approachDegrees(this.entityData.get(arm.relYawAcc), clampedRelYaw, 15.0F);
        float nextPitch = Mth.approachDegrees(this.entityData.get(arm.pitchAcc), desiredPitch, 15.0F);
        this.entityData.set(arm.relYawAcc, nextRelYaw);
        this.entityData.set(arm.pitchAcc, nextPitch);

        boolean targetInArc = Math.abs(Mth.wrapDegrees(desiredRelYaw - clampedRelYaw)) <= 12.0F;
        boolean gimbalAligned = Math.abs(Mth.wrapDegrees(desiredRelYaw - nextRelYaw)) <= 8.5F
                && Math.abs(desiredPitch - nextPitch) <= 8.5F;

        switch (kind) {
            case ARM_GATLING -> this.tickArmGatling(serverLevel, arm, gimbalAligned, targetInArc, target);
            case ARM_SHOTGUN -> this.tickArmShotgun(serverLevel, arm, gimbalAligned, target);
            case ARM_BURST_RIFLE -> this.tickArmBurstRifle(serverLevel, arm, gimbalAligned, target);
            default -> arm.resetCombatState(this.entityData);
        }
    }

    private void tickArmGatling(
            ServerLevel serverLevel,
            MechArmRuntime arm,
            boolean gimbalAligned,
            boolean targetInArc,
            LivingEntity target
    ) {
        if (arm.overheated) {
            arm.resetGatlingState();
            arm.setActiveFiring(this.entityData, false, false);
            return;
        }

        this.entityData.set(arm.activeAcc, true);
        if (arm.spinUpStartTick < 0 || this.tickCount < arm.spinUpStartTick) {
            arm.spinUpStartTick = this.tickCount;
        }
        int elapsedSpinTicks = Math.min(GATLING_SPINUP_TICKS, this.tickCount - arm.spinUpStartTick);
        arm.spinUpTicks = elapsedSpinTicks;
        boolean spunUp = elapsedSpinTicks >= GATLING_SPINUP_TICKS;
        boolean sweepingHot = arm.isGatlingSweepingHot(this.tickCount);
        boolean canSweepFire = spunUp && (gimbalAligned || (sweepingHot && targetInArc));
        if (!canSweepFire) {
            this.entityData.set(arm.firingAcc, false);
            if (spunUp) {
                arm.gatlingAccum = GATLING_ACCUM_DENOM;
            }
            return;
        }

        if (!this.entityData.get(arm.firingAcc)) {
            arm.gatlingAccum = GATLING_ACCUM_DENOM;
        }
        arm.gatlingSweepHoldUntilTick = this.tickCount + GATLING_SWEEP_HOLD_TICKS;
        arm.gatlingSweepHoldTicks = GATLING_SWEEP_HOLD_TICKS;
        this.entityData.set(arm.firingAcc, true);
        arm.gatlingAccum += GATLING_ACCUM_NUM;
        if (arm.gatlingAccum >= GATLING_ACCUM_DENOM) {
            arm.gatlingAccum -= GATLING_ACCUM_DENOM;
            this.fireArmGatlingRound(serverLevel, arm, target);

            if (arm.overheated) {
                arm.resetGatlingState();
                arm.setActiveFiring(this.entityData, false, false);
            }
        }
    }

    private void tickArmShotgun(ServerLevel serverLevel, MechArmRuntime arm, boolean gimbalAligned, LivingEntity target) {
        if (!gimbalAligned || arm.cooldownTicks > 0) {
            arm.setActiveFiring(this.entityData, true, false);
            return;
        }
        arm.setActiveFiring(this.entityData, true, true);
        this.fireArmShotgunBlast(serverLevel, arm, target);
        arm.cooldownTicks = SHOTGUN_COOLDOWN_TICKS;
    }

    private void tickArmBurstRifle(ServerLevel serverLevel, MechArmRuntime arm, boolean gimbalAligned, LivingEntity target) {
        if (arm.burstRemaining > 0) {
            if (arm.burstShotDelay > 0) {
                arm.burstShotDelay--;
                arm.setActiveFiring(this.entityData, true, true);
                return;
            }
            arm.setActiveFiring(this.entityData, true, true);
            this.fireArmBurstRound(serverLevel, arm, target);
            arm.burstRemaining--;
            if (arm.burstRemaining > 0) {
                arm.burstShotDelay = BURST_SHOT_INTERVAL_TICKS;
            } else {
                arm.cooldownTicks = BURST_CYCLE_COOLDOWN_TICKS;
            }
            return;
        }

        if (gimbalAligned && arm.cooldownTicks <= 0) {
            arm.burstRemaining = BURST_SHOT_COUNT - 1;
            arm.burstShotDelay = BURST_SHOT_INTERVAL_TICKS;
            arm.setActiveFiring(this.entityData, true, true);
            this.fireArmBurstRound(serverLevel, arm, target);
        } else {
            arm.setActiveFiring(this.entityData, true, false);
        }
    }

    @Nullable
    public LivingEntity findNearbyFrontMeleeTarget(ServerLevel serverLevel) {
        MechMeleeStats stats = this.getMeleeStats();
        AABB box = this.getBoundingBox().inflate(stats.bareAoeRange(), 1.5D, stats.bareAoeRange());
        List<LivingEntity> candidates = serverLevel.getEntitiesOfClass(LivingEntity.class, box, candidate ->
                candidate != this
                        && candidate.isAlive()
                        && !candidate.isSpectator()
                        && this.getFaction().isHostileTo(IFactionUnit.resolveFaction(candidate))
                        && this.distanceToSqr(candidate) <= stats.bareAoeRange() * stats.bareAoeRange()
                        && CombatFacingGuard.isFacingTarget(this, candidate, 45.0F)
        );
        return candidates.stream()
                .min(Comparator.comparingDouble(this::distanceToSqr))
                .orElse(null);
    }

    protected void executeFanMeleeSlam(ServerLevel serverLevel, boolean useLeftArm) {
        MechMeleeStats stats = this.getMeleeStats();
        this.serverMeleeAnimTicks = 14;
        serverLevel.broadcastEntityEvent(this, useLeftArm ? (byte) 61 : (byte) 62);
        this.triggerAnim("melee_controller", useLeftArm ? "melee_slam_left" : "melee_slam_right");

        Vec3 mechPos = this.position();
        Vec3 fwd = this.getHorizontalForward();
        float damage = (float) (stats.bareDamage() * ModServerConfig.GLOBAL_DAMAGE_MULTIPLIER.get());
        boolean allowFriendlyFire = ModServerConfig.ALLOW_FRIENDLY_FIRE.get();
        Faction myFaction = this.getFaction();

        AABB scanBox = this.getBoundingBox().inflate(stats.bareAoeRange(), 1.5D, stats.bareAoeRange());
        List<LivingEntity> candidates = serverLevel.getEntitiesOfClass(LivingEntity.class, scanBox,
                e -> e != this && e.isAlive() && !e.isSpectator());

        for (LivingEntity enemy : candidates) {
            if (!allowFriendlyFire && myFaction.isAlliedTo(IFactionUnit.resolveFaction(enemy))) {
                continue;
            }
            Vec3 delta = new Vec3(enemy.getX() - mechPos.x, 0.0D, enemy.getZ() - mechPos.z);
            double horizDist = delta.length();
            if (horizDist > stats.bareAoeRange()) {
                continue;
            }
            Vec3 toEnemy = horizDist > 1.0E-4D ? delta.scale(1.0D / horizDist) : fwd;
            if (horizDist <= stats.bareInnerRadius() || fwd.dot(toEnemy) >= MELEE_CONE_COS_HALF) {
                enemy.hurt(this.damageSources().mobAttack(this), damage);
                ControlTenacityHelper.applyControlledImpulse(
                        enemy, toEnemy.x * stats.barePushScale(), 0.42D, toEnemy.z * stats.barePushScale());
            }
        }

        for (int step = -5; step <= 5; step++) {
            float angleDeg = this.yBodyRot + step * 12.0F;
            Vec3 ray = Vec3.directionFromRotation(0.0F, angleDeg).normalize();
            Vec3 fxPos = mechPos.add(ray.scale(2.1D)).add(0.0D, 0.55D, 0.0D);
            serverLevel.sendParticles(ModParticles.VOXEL_DEBRIS.get(), fxPos.x, fxPos.y, fxPos.z,
                    2, 0.12D, 0.08D, 0.12D, 0.14D);
            if (step % 2 == 0) {
                serverLevel.sendParticles(ModParticles.VOXEL_SMOKE.get(), fxPos.x, fxPos.y, fxPos.z,
                        1, 0.08D, 0.06D, 0.08D, 0.05D);
            }
        }

        serverLevel.playSound(null, mechPos.x, mechPos.y + 1.5D, mechPos.z,
                SoundEvents.IRON_GOLEM_ATTACK, SoundSource.HOSTILE, 1.45F, stats.bareAttackPitch());
        serverLevel.playSound(null, mechPos.x, mechPos.y + 0.5D, mechPos.z,
                SoundEvents.ANVIL_LAND, SoundSource.HOSTILE, 0.65F, 0.72F);
    }

    protected void executeSeismicHammerSlam(ServerLevel serverLevel, MechArmRuntime arm, LivingEntity primaryVictim) {
        MechMeleeStats stats = this.getMeleeStats();
        boolean useLeftArm = arm.sideSign < 0;
        this.serverMeleeAnimTicks = 14;
        serverLevel.broadcastEntityEvent(this, useLeftArm ? (byte) 61 : (byte) 62);
        this.triggerAnim("melee_controller", useLeftArm ? "melee_slam_left" : "melee_slam_right");
        this.entityData.set(arm.fireSeqAcc, this.entityData.get(arm.fireSeqAcc) + 1);

        double globalScale = ModServerConfig.GLOBAL_DAMAGE_MULTIPLIER.get();
        DamageSource source = ModDamageTypes.source(serverLevel, ModDamageTypes.SEISMIC_SLAM, this, this);
        Vec3 impactCenter = primaryVictim.position();

        float directDmg = (float) (stats.seismicDamage()
                * globalScale
                * MechWeaponKind.SEISMIC_HAMMER_DAMAGE_PROFILE.computeMultiplier(primaryVictim));
        if (primaryVictim.hurt(source, directDmg)) {
            Vec3 dir = this.horizontalAwayDir(primaryVictim.position());
            ControlTenacityHelper.applyControlledImpulse(primaryVictim, dir.x * 1.15D, 0.56D, dir.z * 1.15D);
        }

        boolean allowFriendlyFire = ModServerConfig.ALLOW_FRIENDLY_FIRE.get();
        Faction myFaction = this.getFaction();
        double shockRadius = stats.seismicShockwaveRadius();
        AABB shockBox = new AABB(impactCenter, impactCenter).inflate(shockRadius);
        List<LivingEntity> nearby = serverLevel.getEntitiesOfClass(
                LivingEntity.class,
                shockBox,
                e -> e != this && e != primaryVictim && e.isAlive() && !e.isSpectator()
        );
        for (LivingEntity splashVictim : nearby) {
            if (!allowFriendlyFire && myFaction.isAlliedTo(IFactionUnit.resolveFaction(splashVictim))) {
                continue;
            }
            double d = impactCenter.distanceTo(splashVictim.position());
            if (d > shockRadius) {
                continue;
            }
            double falloff = Math.max(0.45D, 1.0D - (d / shockRadius));
            float splashDmg = (float) (stats.seismicDamage() * 0.72D * falloff
                    * globalScale
                    * MechWeaponKind.SEISMIC_HAMMER_DAMAGE_PROFILE.computeMultiplier(splashVictim));
            if (splashVictim.hurt(source, splashDmg)) {
                Vec3 out = splashVictim.position().subtract(impactCenter);
                Vec3 horizOut = new Vec3(out.x, 0.0D, out.z);
                Vec3 pushDir = horizOut.lengthSqr() > 1.0E-4D ? horizOut.normalize() : this.getHorizontalForward();
                ControlTenacityHelper.applyControlledImpulse(
                        splashVictim, pushDir.x * 1.05D * falloff, 0.48D * falloff, pushDir.z * 1.05D * falloff);
            }
        }

        serverLevel.sendParticles(ParticleTypes.EXPLOSION, impactCenter.x, impactCenter.y + 0.35D, impactCenter.z,
                1, 0.0D, 0.0D, 0.0D, 0.0D);
        for (int step = 0; step < 16; step++) {
            double ang = (Math.PI * 2.0D * step) / 16.0D;
            Vec3 ringPos = impactCenter.add(Math.cos(ang) * 2.4D, 0.25D, Math.sin(ang) * 2.4D);
            serverLevel.sendParticles(ModParticles.VOXEL_DEBRIS.get(), ringPos.x, ringPos.y, ringPos.z,
                    2, 0.18D, 0.08D, 0.18D, 0.18D);
            if (step % 2 == 0) {
                serverLevel.sendParticles(ModParticles.VOXEL_SMOKE.get(), ringPos.x, ringPos.y, ringPos.z,
                        1, 0.12D, 0.06D, 0.12D, 0.06D);
            }
        }

        serverLevel.playSound(null, impactCenter.x, impactCenter.y + 0.5D, impactCenter.z,
                SoundEvents.GENERIC_EXPLODE.value(), SoundSource.HOSTILE, 1.45F, 0.72F);
        serverLevel.playSound(null, impactCenter.x, impactCenter.y + 0.5D, impactCenter.z,
                SoundEvents.ANVIL_LAND, SoundSource.HOSTILE, 0.95F, 0.62F);
    }

    protected void executePileBunkerThrust(ServerLevel serverLevel, MechArmRuntime arm, LivingEntity victim) {
        MechMeleeStats stats = this.getMeleeStats();
        this.entityData.set(arm.fireSeqAcc, this.entityData.get(arm.fireSeqAcc) + 1);
        float dmg = (float) (stats.pileBunkerDamage()
                * ModServerConfig.GLOBAL_DAMAGE_MULTIPLIER.get()
                * MechWeaponKind.PILE_BUNKER_DAMAGE_PROFILE.computeMultiplier(victim));
        DamageSource source = ModDamageTypes.source(serverLevel, ModDamageTypes.MECH_PILE_BUNKER, this, this);
        if (victim.hurt(source, dmg)) {
            Vec3 dir = this.horizontalAwayDir(victim.position());
            ControlTenacityHelper.applyControlledImpulse(victim, dir.x * 0.95D, 0.30D, dir.z * 0.95D);
        }

        Vec3 hitPos = victim.getBoundingBox().getCenter();
        serverLevel.sendParticles(ParticleTypes.CRIT, hitPos.x, hitPos.y, hitPos.z,
                10, 0.20D, 0.20D, 0.20D, 0.16D);
        serverLevel.sendParticles(ParticleTypes.ELECTRIC_SPARK, hitPos.x, hitPos.y, hitPos.z,
                8, 0.18D, 0.18D, 0.18D, 0.14D);
        serverLevel.sendParticles(ModParticles.VOXEL_DEBRIS.get(), hitPos.x, hitPos.y, hitPos.z,
                6, 0.18D, 0.18D, 0.18D, 0.18D);
        serverLevel.playSound(null, hitPos.x, hitPos.y, hitPos.z,
                SoundEvents.ANVIL_LAND, SoundSource.HOSTILE, 1.35F, 1.18F);
        serverLevel.playSound(null, hitPos.x, hitPos.y, hitPos.z,
                SoundEvents.PISTON_EXTEND, SoundSource.HOSTILE, 1.10F, 1.55F);
        serverLevel.playSound(null, hitPos.x, hitPos.y, hitPos.z,
                SoundEvents.GENERIC_EXPLODE.value(), SoundSource.HOSTILE, 0.85F, 1.42F);
    }

    protected MechMeleePolicy.MeleeArmStatus toMeleeArmStatus(MechArmRuntime arm, MechWeaponKind kind) {
        boolean activelyExecuting = kind == MechWeaponKind.ARM_CHAINFIST
                && arm.chainChannel.isActivelyExecuting(this.entityData);
        return new MechMeleePolicy.MeleeArmStatus(kind, arm.meleeCooldownTicks, activelyExecuting);
    }

    protected void tickDualMeleeArms(
            ServerLevel serverLevel,
            @Nullable LivingEntity primaryTarget,
            MechMeleeStepState meleeState
    ) {
        if (!this.canUseMeleeSlam()) {
            return;
        }
        MechArmRuntime rightArm = this.getRightArmRuntime();
        MechArmRuntime leftArm = this.getLeftArmRuntime();
        MechWeaponKind rightKind = this.getRightArmWeapon();
        MechWeaponKind leftKind = this.getLeftArmWeapon();
        MechMeleeStats stats = this.getMeleeStats();

        if (rightKind == MechWeaponKind.NONE && leftKind == MechWeaponKind.NONE) {
            if (rightArm.meleeCooldownTicks <= 0) {
                LivingEntity bareTarget = (primaryTarget != null
                        && this.distanceToSqr(primaryTarget) <= stats.bareAoeRange() * stats.bareAoeRange()
                        && CombatFacingGuard.isFacingTarget(this, primaryTarget, 55.0F))
                        ? primaryTarget
                        : this.findNearbyFrontMeleeTarget(serverLevel);
                if (bareTarget != null) {
                    rightArm.meleeCooldownTicks = stats.bareCooldownTicks();
                    this.executeFanMeleeSlam(serverLevel, meleeState.nextBareSwingLeft);
                    meleeState.nextBareSwingLeft = !meleeState.nextBareSwingLeft;
                }
            }
            return;
        }

        // Phase 1 (High Priority): evaluate all equipped melee weapons first
        if (rightKind.isMeleeArmWeapon()) {
            this.tickSingleMeleeArm(serverLevel, rightArm, rightKind, leftArm, leftKind, primaryTarget, meleeState);
        }
        if (leftKind.isMeleeArmWeapon()) {
            this.tickSingleMeleeArm(serverLevel, leftArm, leftKind, rightArm, rightKind, primaryTarget, meleeState);
        }

        // Phase 2 (Lowest Priority): bare-hand melee (NONE) unlocks only when all equipped melee weapons are in pure cooldown
        boolean bareHandUnlocked = MechMeleePolicy.isBareHandUnlocked(
                this.toMeleeArmStatus(rightArm, rightKind),
                this.toMeleeArmStatus(leftArm, leftKind)
        );
        if (bareHandUnlocked) {
            if (rightKind == MechWeaponKind.NONE) {
                this.tickSingleMeleeArm(serverLevel, rightArm, rightKind, leftArm, leftKind, primaryTarget, meleeState);
            }
            if (leftKind == MechWeaponKind.NONE) {
                this.tickSingleMeleeArm(serverLevel, leftArm, leftKind, rightArm, rightKind, primaryTarget, meleeState);
            }
        }
    }

    private void tickSingleMeleeArm(
            ServerLevel serverLevel,
            MechArmRuntime arm,
            MechWeaponKind kind,
            MechArmRuntime otherArm,
            MechWeaponKind otherKind,
            @Nullable LivingEntity primaryTarget,
            MechMeleeStepState meleeState
    ) {
        if (arm.soundCooldown > 0 && kind.isMeleeArmWeapon()) {
            arm.soundCooldown--;
        }
        if (kind.isRangedArmWeapon()) {
            return;
        }
        MechMeleeStats stats = this.getMeleeStats();
        switch (kind) {
            case ARM_CHAINFIST -> ChainfistBehavior.tickServerArm(serverLevel, this, arm.chainChannel, primaryTarget);
            case ARM_SEISMIC_HAMMER -> {
                if (arm.meleeCooldownTicks > 0 || meleeState.heavyMeleeStaggerTicks > 0) {
                    return;
                }
                LivingEntity victim = this.pickMeleeVictim(serverLevel, stats.seismicRange(), 70.0F, kind, primaryTarget);
                if (victim != null) {
                    arm.meleeCooldownTicks = SEISMIC_HAMMER_COOLDOWN_TICKS;
                    meleeState.heavyMeleeStaggerTicks = HEAVY_MELEE_STAGGER_TICKS;
                    this.executeSeismicHammerSlam(serverLevel, arm, victim);
                }
            }
            case ARM_PILE_BUNKER -> {
                if (arm.meleeCooldownTicks > 0 || meleeState.heavyMeleeStaggerTicks > 0) {
                    return;
                }
                LivingEntity victim = this.pickPileBunkerVictim(serverLevel, stats.pileBunkerRange(), otherArm, otherKind, primaryTarget);
                if (victim != null) {
                    arm.meleeCooldownTicks = PILE_BUNKER_COOLDOWN_TICKS;
                    meleeState.heavyMeleeStaggerTicks = HEAVY_MELEE_STAGGER_TICKS;
                    this.executePileBunkerThrust(serverLevel, arm, victim);
                }
            }
            case NONE -> {
                if (arm.meleeCooldownTicks > 0 || meleeState.heavyMeleeStaggerTicks > 0) {
                    return;
                }
                LivingEntity bareTarget = this.pickMeleeVictim(serverLevel, stats.bareAoeRange(), 55.0F, kind, primaryTarget);
                if (bareTarget != null) {
                    arm.meleeCooldownTicks = stats.bareCooldownTicks();
                    meleeState.heavyMeleeStaggerTicks = 10;
                    this.executeFanMeleeSlam(serverLevel, arm.sideSign < 0);
                }
            }
            default -> {
            }
        }
    }

    protected List<LivingEntity> scanMeleeReachTargets(ServerLevel serverLevel, double range, float halfAngleDeg) {
        Faction myFaction = this.getFaction();
        double rangeSqr = range * range;
        AABB box = this.getBoundingBox().inflate(range, 2.0D, range);
        return serverLevel.getEntitiesOfClass(LivingEntity.class, box, candidate -> {
            if (candidate == this || !candidate.isAlive() || candidate.isSpectator()) {
                return false;
            }
            if (!myFaction.isHostileTo(IFactionUnit.resolveFaction(candidate))) {
                return false;
            }
            double d2 = this.distanceToSqr(candidate);
            if (d2 > rangeSqr) {
                return false;
            }
            return d2 <= 1.6D * 1.6D || CombatFacingGuard.isFacingTarget(this, candidate, halfAngleDeg);
        });
    }

    @Nullable
    protected LivingEntity pickMeleeVictim(
            ServerLevel serverLevel,
            double range,
            float halfAngleDeg,
            MechWeaponKind kind,
            @Nullable LivingEntity primaryTarget
    ) {
        List<LivingEntity> candidates = this.scanMeleeReachTargets(serverLevel, range, halfAngleDeg);
        if (candidates.isEmpty()) {
            return null;
        }
        LivingEntity best = null;
        double bestScore = -Double.MAX_VALUE;
        for (LivingEntity c : candidates) {
            double dist = Math.sqrt(this.distanceToSqr(c));
            double score = 30.0D - dist * 2.5D;
            if (kind == MechWeaponKind.ARM_CHAINFIST) {
                if (UnitTagHelper.isLight(c)) {
                    score += 36.0D;
                }
                if (UnitTagHelper.hasTag(c, UnitTag.BIOLOGICAL)) {
                    score += 24.0D;
                }
                if (UnitTagHelper.hasTag(c, UnitTag.INFANTRY)) {
                    score += 20.0D;
                }
                if (UnitTagHelper.hasTag(c, UnitTag.ARMORED) || UnitTagHelper.isStructure(c)) {
                    score -= 22.0D;
                }
            } else if (kind == MechWeaponKind.ARM_SEISMIC_HAMMER) {
                if (UnitTagHelper.isStructure(c)) {
                    score += 65.0D;
                } else if (UnitTagHelper.hasTag(c, UnitTag.MASSIVE)) {
                    score += 55.0D;
                } else if (UnitTagHelper.hasTag(c, UnitTag.ARMORED)) {
                    score += 48.0D;
                }
            }
            if (c == primaryTarget) {
                score += 8.0D;
            }
            if (score > bestScore) {
                bestScore = score;
                best = c;
            }
        }
        return best;
    }

    @Nullable
    protected LivingEntity pickPileBunkerVictim(
            ServerLevel serverLevel,
            double range,
            MechArmRuntime otherArm,
            MechWeaponKind otherKind,
            @Nullable LivingEntity primaryTarget
    ) {
        List<LivingEntity> candidates = this.scanMeleeReachTargets(serverLevel, range, 55.0F);
        if (candidates.isEmpty()) {
            return null;
        }
        LivingEntity bestHighValue = null;
        double bestHighScore = -Double.MAX_VALUE;
        LivingEntity nearestFallback = null;
        double bestFallbackDistSqr = Double.MAX_VALUE;

        for (LivingEntity c : candidates) {
            boolean isHighValue = UnitTagHelper.hasTag(c, UnitTag.MASSIVE)
                    || UnitTagHelper.isActivelyShielded(c)
                    || UnitTagHelper.hasTag(c, UnitTag.ARMORED)
                    || UnitTagHelper.isStructure(c);
            double d2 = this.distanceToSqr(c);
            if (isHighValue) {
                double score = (UnitTagHelper.hasTag(c, UnitTag.MASSIVE) ? 80.0D : 0.0D)
                        + (UnitTagHelper.isActivelyShielded(c) ? 72.0D : 0.0D)
                        + (UnitTagHelper.hasTag(c, UnitTag.ARMORED) ? 62.0D : 0.0D)
                        + (UnitTagHelper.isStructure(c) ? 45.0D : 0.0D)
                        + (c == primaryTarget ? 10.0D : 0.0D)
                        - Math.sqrt(d2) * 2.0D;
                if (score > bestHighScore) {
                    bestHighScore = score;
                    bestHighValue = c;
                }
            } else if (d2 < bestFallbackDistSqr) {
                bestFallbackDistSqr = d2;
                nearestFallback = c;
            }
        }
        if (bestHighValue != null) {
            return bestHighValue;
        }
        boolean otherCanTakeOver = otherKind != MechWeaponKind.NONE
                && otherKind != MechWeaponKind.ARM_PILE_BUNKER
                && !(otherKind == MechWeaponKind.ARM_GATLING && otherArm.overheated);
        return otherCanTakeOver ? null : nearestFallback;
    }

    protected void tickClientStrideAndMeleeTimers(
            double moveNormDenominator,
            double maxInstSpeed,
            float basePhaseStep,
            float ampPhaseMult,
            boolean suppressMove
    ) {
        double dx = this.getX() - this.xo;
        double dz = this.getZ() - this.zo;
        double horizMove = Math.hypot(dx, dz);
        float instSpeed = suppressMove
                ? 0.0F
                : (float) Math.max(Mth.clamp(horizMove / moveNormDenominator, 0.0D, maxInstSpeed), this.walkAnimation.speed());
        this.prevStrideAmplitude = this.strideAmplitude;
        this.strideAmplitude = Mth.lerp(0.35F, this.strideAmplitude, instSpeed);
        if (this.strideAmplitude < 0.025F && instSpeed < 0.02F) {
            this.strideAmplitude = 0.0F;
        }
        this.prevStridePhase = this.stridePhase;
        if (this.strideAmplitude > 0.02F) {
            this.stridePhase += basePhaseStep + this.strideAmplitude * ampPhaseMult;
        }

        if (this.clientLeftMeleeTicks > 0) {
            this.clientLeftMeleeTicks--;
        }
        if (this.clientRightMeleeTicks > 0) {
            this.clientRightMeleeTicks--;
        }
    }

    public boolean isAnyGatlingSweepingHot() {
        return (this.getRightArmWeapon() == MechWeaponKind.ARM_GATLING
                && this.getRightArmRuntime().isGatlingSweepingHot(this.tickCount))
                || (this.getLeftArmWeapon() == MechWeaponKind.ARM_GATLING
                && this.getLeftArmRuntime().isGatlingSweepingHot(this.tickCount));
    }

    @Nullable
    public LivingEntity findImmediateSweepTarget(ServerLevel serverLevel, @Nullable LivingEntity excludedTarget) {
        double range = Math.max(MechWeaponKind.ARM_GATLING.effectiveRange(), 44.0D);
        double rangeSqr = range * range;
        Vec3 bodyFwd = this.getHorizontalForward();
        Faction myFaction = this.getFaction();
        AABB box = this.getBoundingBox().inflate(range, 20.0D, range);

        List<LivingEntity> candidates = serverLevel.getEntitiesOfClass(LivingEntity.class, box, candidate -> {
            if (candidate == this
                    || candidate == excludedTarget
                    || !candidate.isAlive()
                    || candidate.isSpectator()
                    || (candidate instanceof Player p && p.isCreative())) {
                return false;
            }
            if (!myFaction.isHostileTo(IFactionUnit.resolveFaction(candidate))) {
                return false;
            }
            if (this.distanceToSqr(candidate) > rangeSqr) {
                return false;
            }
            return this.getSensing().hasLineOfSight(candidate);
        });

        LivingEntity best = null;
        double bestScore = -Double.MAX_VALUE;
        for (LivingEntity candidate : candidates) {
            double dist = Math.sqrt(this.distanceToSqr(candidate));
            double score = 50.0D - dist * 1.1D;
            Vec3 horiz = new Vec3(candidate.getX() - this.getX(), 0.0D, candidate.getZ() - this.getZ());
            if (horiz.lengthSqr() > 1.0E-4D && bodyFwd.dot(horiz.normalize()) >= 0.35D) {
                score += 24.0D;
            }
            if (score > bestScore) {
                bestScore = score;
                best = candidate;
            }
        }
        return best;
    }

    public boolean isGatlingActive() {
        return (this.getRightArmWeapon() == MechWeaponKind.ARM_GATLING
                && this.getRightArmRuntime().isActiveClient(this.entityData))
                || (this.getLeftArmWeapon() == MechWeaponKind.ARM_GATLING
                && this.getLeftArmRuntime().isActiveClient(this.entityData));
    }

    public boolean isGatlingSoundSuppressed() {
        return this.isInGuiPreview() || this.isUnderModification() || !this.hasAnyGatlingEquipped();
    }

    public boolean hasAnyGatlingEquipped() {
        return this.getRightArmWeapon() == MechWeaponKind.ARM_GATLING
                || this.getLeftArmWeapon() == MechWeaponKind.ARM_GATLING;
    }

    public static float getGatlingSpinupDurationSec() {
        return GATLING_SPINUP_TICKS / 20.0F;
    }

    public boolean isAnyGatlingFiringClient() {
        if (this.isGatlingSoundSuppressed()) {
            return false;
        }
        return (this.getRightArmWeapon() == MechWeaponKind.ARM_GATLING
                && this.getRightArmRuntime().isFiringClient(this.entityData))
                || (this.getLeftArmWeapon() == MechWeaponKind.ARM_GATLING
                && this.getLeftArmRuntime().isFiringClient(this.entityData));
    }

    public boolean isAnyGatlingSpinningUpClient() {
        if (this.isGatlingSoundSuppressed()) {
            return false;
        }
        boolean rightSpinning = this.getRightArmWeapon() == MechWeaponKind.ARM_GATLING
                && this.getRightArmRuntime().isActiveClient(this.entityData)
                && !this.getRightArmRuntime().isFiringClient(this.entityData);
        boolean leftSpinning = this.getLeftArmWeapon() == MechWeaponKind.ARM_GATLING
                && this.getLeftArmRuntime().isActiveClient(this.entityData)
                && !this.getLeftArmRuntime().isFiringClient(this.entityData);
        return rightSpinning || leftSpinning;
    }

    public int getFiringGatlingCountClient() {
        if (this.isGatlingSoundSuppressed()) {
            return 0;
        }
        int count = 0;
        if (this.getRightArmWeapon() == MechWeaponKind.ARM_GATLING
                && this.getRightArmRuntime().isFiringClient(this.entityData)) {
            count++;
        }
        if (this.getLeftArmWeapon() == MechWeaponKind.ARM_GATLING
                && this.getLeftArmRuntime().isFiringClient(this.entityData)) {
            count++;
        }
        return count;
    }

    public float getMaxGatlingHeatRatioClient() {
        float maxHeat = 0.0F;
        if (this.getRightArmWeapon() == MechWeaponKind.ARM_GATLING) {
            maxHeat = Math.max(maxHeat, this.entityData.get(this.getRightArmRuntime().heatAcc));
        }
        if (this.getLeftArmWeapon() == MechWeaponKind.ARM_GATLING) {
            maxHeat = Math.max(maxHeat, this.entityData.get(this.getLeftArmRuntime().heatAcc));
        }
        return Mth.clamp(maxHeat / 100.0F, 0.0F, 1.0F);
    }

    public Vec3 getGatlingSoundAnchorClient() {
        boolean rightEquipped = this.getRightArmWeapon() == MechWeaponKind.ARM_GATLING;
        boolean leftEquipped = this.getLeftArmWeapon() == MechWeaponKind.ARM_GATLING;
        boolean rightEngaged = rightEquipped && this.getRightArmRuntime().isActiveClient(this.entityData);
        boolean leftEngaged = leftEquipped && this.getLeftArmRuntime().isActiveClient(this.entityData);

        if (rightEngaged && leftEngaged) {
            return this.getArmGimbalPos(this.getRightArmRuntime())
                    .add(this.getArmGimbalPos(this.getLeftArmRuntime()))
                    .scale(0.5D);
        }
        if (rightEngaged) {
            return this.getArmGimbalPos(this.getRightArmRuntime());
        }
        if (leftEngaged) {
            return this.getArmGimbalPos(this.getLeftArmRuntime());
        }
        if (rightEquipped && leftEquipped) {
            return this.getArmGimbalPos(this.getRightArmRuntime())
                    .add(this.getArmGimbalPos(this.getLeftArmRuntime()))
                    .scale(0.5D);
        }
        if (rightEquipped) {
            return this.getArmGimbalPos(this.getRightArmRuntime());
        }
        if (leftEquipped) {
            return this.getArmGimbalPos(this.getLeftArmRuntime());
        }
        return this.position().add(0.0D, this.getBbHeight() * 0.55D, 0.0D);
    }

    public boolean isRightArmActive() {
        return this.getRightArmRuntime().isActiveClient(this.entityData);
    }

    public boolean isLeftArmActive() {
        return this.getLeftArmRuntime().isActiveClient(this.entityData);
    }

    public boolean isChainfistFinishingSwing() {
        return this.isAnyChainfistFinishingSwing();
    }

    public float getInterpolatedStridePhase(float partialTick) {
        return Mth.lerp(partialTick, this.prevStridePhase, this.stridePhase);
    }

    public float getInterpolatedStrideAmplitude(float partialTick) {
        return Mth.lerp(partialTick, this.prevStrideAmplitude, this.strideAmplitude);
    }

    public boolean isLeftMeleeSwingingClient() {
        return this.clientLeftMeleeTicks > 0;
    }

    public boolean isRightMeleeSwingingClient() {
        return this.clientRightMeleeTicks > 0;
    }

    public boolean shouldResetIdleTorsoPose() {
        return !this.isGatlingActive();
    }

    @Override
    public void handleEntityEvent(byte id) {
        if (id == 61) {
            this.clientLeftMeleeTicks = 14;
            return;
        }
        if (id == 62) {
            this.clientRightMeleeTicks = 14;
            return;
        }
        super.handleEntityEvent(id);
    }

    @Override
    public void die(DamageSource damageSource) {
        this.entityData.set(DATA_COMBAT_TARGET_LOCKED, false);
        super.die(damageSource);
        if (!this.level().isClientSide && !this.destructionTriggered && this.level() instanceof ServerLevel serverLevel) {
            this.destructionTriggered = true;
            this.onTriggerMechanicalDestruction(serverLevel);
        }
    }

    @Override
    protected void tickDeath() {
        if (!this.level().isClientSide && !this.isRemoved()) {
            if (!this.destructionTriggered && this.level() instanceof ServerLevel serverLevel) {
                this.destructionTriggered = true;
                this.onTriggerMechanicalDestruction(serverLevel);
            }
            this.remove(Entity.RemovalReason.KILLED);
        }
    }

    @Override
    protected SoundEvent getHurtSound(DamageSource damageSource) {
        return SoundEvents.IRON_GOLEM_HURT;
    }

    @Nullable
    @Override
    protected SoundEvent getDeathSound() {
        return null;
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
        this.setTarget(null);
    }

    // -------------------------------------------------------------------------
    // Tactical Baton Squad Command (ISquadCommandable)
    // -------------------------------------------------------------------------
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
        this.onSquadOrderIssued(SquadOrderMode.FOLLOW, null);
    }

    @Override
    public void setSquadMoveTo(@Nullable BlockPos targetPos) {
        if (targetPos == null) {
            this.clearSquadOrder();
            return;
        }
        this.squadOrderPos = targetPos.immutable();
        this.squadOrderMode = SquadOrderMode.MOVE_TO;
        this.onSquadOrderIssued(SquadOrderMode.MOVE_TO, this.squadOrderPos);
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
        return -3.2F;
    }

    protected void onSquadOrderIssued(SquadOrderMode mode, @Nullable BlockPos targetPos) {
        // Subclasses with deploy/anchor stances (e.g. BastionMechEntity) override to unpack immediately.
    }

    protected void onPrepareForSquadMove() {
        // Subclasses with deploy/anchor stances override to ensure movement is unlocked.
    }

    /**
     * Shared two-band Tactical Baton order goal for modular mechs:
     * {@link PriorityBand#MOVE_TO} runs at priority 1 (overrides combat & forces undeploy) and clears
     * upon arrival; {@link PriorityBand#FOLLOW} runs at priority 3 when idle to escort the commander.
     */
    protected static final class MechSquadOrderGoal extends Goal {
        public enum PriorityBand {
            MOVE_TO,
            FOLLOW
        }

        private static final int REPATH_INTERVAL_TICKS = 10;
        private static final int UNREACHABLE_TIMEOUT_TICKS = 180; // 9.0s zero-progress release
        private static final double MOVE_ARRIVE_DIST_SQR = 4.2D * 4.2D;
        private static final double MOVE_SPREAD = 2.0D;
        private static final double FOLLOW_START_DIST_SQR = 9.0D * 9.0D;
        private static final double FOLLOW_STOP_DIST_SQR = 6.5D * 6.5D;
        private static final double FOLLOW_MAX_DIST_SQR = 64.0D * 64.0D;
        private static final double FOLLOW_LATERAL_SPACING = 2.6D;

        private final AbstractModularMechEntity mech;
        private final PriorityBand band;
        private int nextRepathTick = 0;
        @Nullable
        private BlockPos lastOrderPos = null;
        private Vec3 stuckAnchorPos = Vec3.ZERO;
        private int stuckSinceTick = 0;

        public MechSquadOrderGoal(AbstractModularMechEntity mech, PriorityBand band) {
            this.mech = mech;
            this.band = band;
            // Only claim Flag.MOVE so mech combat fire-control retains Flag.LOOK and fires while advancing
            this.setFlags(EnumSet.of(Flag.MOVE));
        }

        @Override
        public boolean canUse() {
            if (this.mech.isUnderModification()) {
                return false;
            }
            if (this.band == PriorityBand.MOVE_TO) {
                return this.mech.hasActiveMoveOrder();
            }
            if (this.mech.isDisplacementAnchored()) {
                return false;
            }
            LivingEntity target = this.mech.getTarget();
            if (target != null && target.isAlive() && !target.isSpectator()) {
                return false;
            }
            if (this.mech.getSquadOrderMode() != SquadOrderMode.FOLLOW) {
                return false;
            }
            Player commander = this.resolveCommander();
            if (commander == null) {
                return false;
            }
            double d2 = this.mech.distanceToSqr(commander);
            return d2 > FOLLOW_START_DIST_SQR && d2 <= FOLLOW_MAX_DIST_SQR;
        }

        @Override
        public boolean canContinueToUse() {
            if (this.mech.isUnderModification()) {
                return false;
            }
            if (this.band == PriorityBand.MOVE_TO) {
                return this.mech.hasActiveMoveOrder();
            }
            if (this.mech.isDisplacementAnchored()) {
                return false;
            }
            LivingEntity target = this.mech.getTarget();
            if (target != null && target.isAlive() && !target.isSpectator()) {
                return false;
            }
            if (this.mech.getSquadOrderMode() != SquadOrderMode.FOLLOW) {
                return false;
            }
            Player commander = this.resolveCommander();
            if (commander == null) {
                return false;
            }
            double d2 = this.mech.distanceToSqr(commander);
            return d2 > FOLLOW_STOP_DIST_SQR && d2 <= FOLLOW_MAX_DIST_SQR;
        }

        @Override
        public void start() {
            this.nextRepathTick = 0;
            this.lastOrderPos = this.mech.getSquadOrderPos();
            this.stuckAnchorPos = this.mech.position();
            this.stuckSinceTick = this.mech.tickCount;
            this.mech.clearCombatBodyLock();
            if (this.band == PriorityBand.MOVE_TO) {
                this.mech.onPrepareForSquadMove();
            }
        }

        @Override
        public void stop() {
            this.mech.getNavigation().stop();
            this.lastOrderPos = null;
        }

        @Override
        public void tick() {
            int now = this.mech.tickCount;
            if (this.band == PriorityBand.MOVE_TO) {
                this.tickMoveTo(now);
            } else {
                this.tickFollow(now);
            }
        }

        private void tickMoveTo(int now) {
            BlockPos orderPos = this.mech.getSquadOrderPos();
            if (orderPos == null) {
                return;
            }
            boolean orderChanged = !Objects.equals(orderPos, this.lastOrderPos);
            this.lastOrderPos = orderPos;
            if (orderChanged) {
                this.stuckAnchorPos = this.mech.position();
                this.stuckSinceTick = now;
                this.nextRepathTick = 0;
            }

            if (!this.mech.canChassisMoveForward()) {
                this.mech.onPrepareForSquadMove();
                this.mech.getNavigation().stop();
                this.stuckSinceTick = now;
                return;
            }

            int id = this.mech.getId();
            double spreadX = (Math.floorMod(id, 3) - 1) * MOVE_SPREAD;
            double spreadZ = (Math.floorMod(id / 3, 3) - 1) * MOVE_SPREAD;
            double centerX = orderPos.getX() + 0.5D;
            double centerY = orderPos.getY();
            double centerZ = orderPos.getZ() + 0.5D;
            double targetX = centerX + spreadX;
            double targetZ = centerZ + spreadZ;

            if (this.mech.distanceToSqr(targetX, centerY, targetZ) <= MOVE_ARRIVE_DIST_SQR
                    || this.mech.distanceToSqr(centerX, centerY, centerZ) <= MOVE_ARRIVE_DIST_SQR) {
                this.mech.clearSquadOrder();
                this.mech.getNavigation().stop();
                return;
            }

            if (this.mech.position().distanceToSqr(this.stuckAnchorPos) >= 0.35D * 0.35D) {
                this.stuckAnchorPos = this.mech.position();
                this.stuckSinceTick = now;
            } else if (now - this.stuckSinceTick >= UNREACHABLE_TIMEOUT_TICKS) {
                this.mech.clearSquadOrder();
                this.mech.getNavigation().stop();
                return;
            }

            LivingEntity combatTarget = this.mech.getTarget();
            if (combatTarget == null || !combatTarget.isAlive() || combatTarget.isSpectator()) {
                this.mech.getLookControl().setLookAt(targetX, centerY + 1.5D, targetZ, 24.0F, 24.0F);
            }
            if (orderChanged || now >= this.nextRepathTick || this.mech.getNavigation().isDone()) {
                boolean started = this.mech.getNavigation().moveTo(targetX, centerY, targetZ, 1.08D);
                if (!started) {
                    started = this.mech.getNavigation().moveTo(centerX, centerY, centerZ, 1.08D);
                }
                if (!started) {
                    Vec3 step = DefaultRandomPos.getPosTowards(
                            this.mech, 16, 7, Vec3.atBottomCenterOf(orderPos), Math.PI / 2.0D
                    );
                    if (step != null) {
                        this.mech.getNavigation().moveTo(step.x, step.y, step.z, 1.08D);
                    }
                }
                this.nextRepathTick = now + REPATH_INTERVAL_TICKS;
            }
        }

        private void tickFollow(int now) {
            Player commander = this.resolveCommander();
            if (commander == null) {
                this.mech.getNavigation().stop();
                return;
            }
            if (this.mech.distanceToSqr(commander) <= FOLLOW_STOP_DIST_SQR) {
                this.mech.getNavigation().stop();
                return;
            }
            if (now >= this.nextRepathTick || this.mech.getNavigation().isDone()) {
                Vec3 fwd = Vec3.directionFromRotation(0.0F, commander.getYRot());
                Vec3 right = new Vec3(-fwd.z, 0.0D, fwd.x);
                double lateral = (Math.floorMod(this.mech.getId(), 3) - 1) * FOLLOW_LATERAL_SPACING;
                Vec3 desired = commander.position()
                        .add(fwd.scale(this.mech.getFormationForwardOffset()))
                        .add(right.scale(lateral));
                boolean started = this.mech.getNavigation().moveTo(desired.x, desired.y, desired.z, 1.05D);
                if (!started) {
                    this.mech.getNavigation().moveTo(commander, 1.05D);
                }
                this.nextRepathTick = now + REPATH_INTERVAL_TICKS;
            }
        }

        @Nullable
        private Player resolveCommander() {
            UUID uuid = this.mech.getCommanderUuid();
            if (uuid == null || !(this.mech.level() instanceof ServerLevel serverLevel)) {
                return null;
            }
            Player player = serverLevel.getPlayerByUUID(uuid);
            if (player == null || !player.isAlive() || player.isSpectator() || player.level() != serverLevel) {
                return null;
            }
            return player;
        }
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
        return List.of(this.getRightArmRuntime().chainChannel, this.getLeftArmRuntime().chainChannel);
    }
}
