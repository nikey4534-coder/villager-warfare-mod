package com.villagerwarfare.entity.vehicle;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityDimensions;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.entity.PartEntity;
import org.jetbrains.annotations.Nullable;

/**
 * Dynamic multipart hitbox segment for {@link MainBattleTankEntity}.
 * Covers the full Tank Mode (6.0 x 8.85 b) and Siege Mode (8.9 x 10.0 b) silhouette including
 * protruding nose, rear engine, four split track pods, flush-docked flipped side legs, turret,
 * and the Siege Mode rear radiator weakpoint while keeping {@code canBeCollidedWith() == false}
 * (matching {@code EnderDragonPart}) so driving, pathfinding, and melee reach never snag.
 */
public class TankPartEntity extends PartEntity<MainBattleTankEntity> {
    public enum TankHitZone {
        FRONT_GLACIS,
        CORE_HULL,
        REAR_ENGINE,
        TRACK_POD,
        SIDE_LEG,
        TURRET_CORE,
        TURRET_REAR_VENT
    }

    private final String partName;
    private final TankHitZone zone;
    private final EntityDimensions size;

    public TankPartEntity(
            MainBattleTankEntity parent,
            String partName,
            TankHitZone zone,
            float width,
            float height
    ) {
        super(parent);
        this.partName = partName;
        this.zone = zone;
        this.size = EntityDimensions.scalable(width, height);
        this.refreshDimensions();
    }

    public String getPartName() {
        return this.partName;
    }

    public TankHitZone getZone() {
        return this.zone;
    }

    /**
     * Moves this hitbox so its horizontal center is {@code (cx, cz)} and its bottom sits at {@code baseY}.
     * When {@code snapOld} is true (first spawn / load / teleport), previous-tick coordinates are also snapped
     * so client interpolation and F3+B wireframes never streak from the world origin.
     */
    public void moveToBottom(double cx, double baseY, double cz, boolean snapOld) {
        if (snapOld) {
            this.xo = cx;
            this.yo = baseY;
            this.zo = cz;
            this.xOld = cx;
            this.yOld = baseY;
            this.zOld = cz;
            this.setPos(cx, baseY, cz);
        } else {
            this.xo = this.getX();
            this.yo = this.getY();
            this.zo = this.getZ();
            this.xOld = this.xo;
            this.yOld = this.yo;
            this.zOld = this.zo;
            this.setPos(cx, baseY, cz);
        }
    }

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder builder) {
    }

    @Override
    protected void readAdditionalSaveData(CompoundTag compound) {
    }

    @Override
    protected void addAdditionalSaveData(CompoundTag compound) {
    }

    @Override
    public boolean isPickable() {
        MainBattleTankEntity parent = this.getParent();
        return parent.isAlive() && !parent.isDeadOrDying();
    }

    @Override
    public boolean canBeCollidedWith() {
        return false;
    }

    @Override
    public boolean isPushable() {
        return false;
    }

    @Override
    public boolean hurt(DamageSource source, float amount) {
        if (this.isInvulnerableTo(source)) {
            return false;
        }
        return this.getParent().hurtFromPart(this, source, amount);
    }

    @Override
    public InteractionResult interact(Player player, InteractionHand hand) {
        MainBattleTankEntity parent = this.getParent();
        if (!parent.isAlive() || parent.isDeadOrDying()) {
            return InteractionResult.PASS;
        }
        InteractionResult direct = parent.interact(player, hand);
        if (direct.consumesAction()) {
            return direct;
        }
        // PartEntity is not a LivingEntity, so manually forward living-entity item interactions (e.g. TacticalBatonItem)
        ItemStack stack = player.getItemInHand(hand);
        if (!stack.isEmpty()) {
            InteractionResult itemResult = stack.interactLivingEntity(player, parent, hand);
            if (itemResult.consumesAction()) {
                return itemResult;
            }
        }
        return InteractionResult.PASS;
    }

    @Nullable
    @Override
    public ItemStack getPickResult() {
        return this.getParent().getPickResult();
    }

    @Override
    public boolean is(Entity entity) {
        return this == entity || this.getParent() == entity;
    }

    @Override
    public boolean shouldBeSaved() {
        return false;
    }

    @Override
    public EntityDimensions getDimensions(Pose pose) {
        return this.size;
    }
}
