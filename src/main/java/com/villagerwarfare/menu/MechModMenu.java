package com.villagerwarfare.menu;

import com.villagerwarfare.entity.mech.HeavyMechEntity;
import com.villagerwarfare.item.mech.MechSlotType;
import com.villagerwarfare.item.mech.MechWeaponItem;
import com.villagerwarfare.registry.ModMenuTypes;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.Container;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;

/**
 * Container menu binding directly to a {@link HeavyMechEntity}'s 3 modular weapon hardpoints:
 * Slot 0 = Right Arm ({@link MechSlotType#ARM_WEAPON}),
 * Slot 1 = Left Arm ({@link MechSlotType#ARM_WEAPON}),
 * Slot 2 = Left Shoulder ({@link MechSlotType#SHOULDER_WEAPON}).
 */
public class MechModMenu extends AbstractContainerMenu {
    public static final int SLOT_RIGHT_ARM = HeavyMechEntity.SLOT_RIGHT_ARM;
    public static final int SLOT_LEFT_ARM = HeavyMechEntity.SLOT_LEFT_ARM;
    public static final int SLOT_LEFT_SHOULDER = HeavyMechEntity.SLOT_LEFT_SHOULDER;
    public static final int MECH_SLOT_COUNT = HeavyMechEntity.WEAPON_SLOT_COUNT;
    public static final int PLAYER_INV_START = MECH_SLOT_COUNT;
    private static final int PLAYER_INV_END = MECH_SLOT_COUNT + 36;

    private final Player player;
    @Nullable
    private final HeavyMechEntity mech;
    private final Container mechContainer;

    public MechModMenu(int containerId, Inventory playerInventory, int entityId) {
        this(containerId, playerInventory, resolveClientMech(playerInventory, entityId));
    }

    public MechModMenu(int containerId, Inventory playerInventory, @Nullable HeavyMechEntity mech) {
        super(ModMenuTypes.MECH_MOD_MENU.get(), containerId);
        this.player = playerInventory.player;
        this.mech = mech;
        this.mechContainer = mech != null ? mech.getWeaponInventory() : new SimpleContainer(MECH_SLOT_COUNT);

        this.addSlot(new MechWeaponSlot(this.mechContainer, SLOT_RIGHT_ARM, 14, 29, MechSlotType.ARM_WEAPON));
        this.addSlot(new MechWeaponSlot(this.mechContainer, SLOT_LEFT_ARM, 14, 57, MechSlotType.ARM_WEAPON));
        this.addSlot(new MechWeaponSlot(this.mechContainer, SLOT_LEFT_SHOULDER, 14, 85, MechSlotType.SHOULDER_WEAPON));

        // Main backpack (27 slots), centered within 248px panel (left offset 43)
        for (int row = 0; row < 3; row++) {
            for (int col = 0; col < 9; col++) {
                this.addSlot(new Slot(playerInventory, col + row * 9 + 9, 43 + col * 18, 142 + row * 18));
            }
        }
        // Hotbar (9 slots)
        for (int col = 0; col < 9; col++) {
            this.addSlot(new Slot(playerInventory, col, 43 + col * 18, 200));
        }
    }

    @Nullable
    private static HeavyMechEntity resolveClientMech(Inventory playerInventory, int entityId) {
        Entity entity = playerInventory.player.level().getEntity(entityId);
        return entity instanceof HeavyMechEntity resolved ? resolved : null;
    }

    @Nullable
    public HeavyMechEntity getMech() {
        return this.mech;
    }

    @Override
    public ItemStack quickMoveStack(Player player, int index) {
        Slot sourceSlot = this.slots.get(index);
        if (sourceSlot == null || !sourceSlot.hasItem()) {
            return ItemStack.EMPTY;
        }
        ItemStack sourceStack = sourceSlot.getItem();
        ItemStack copy = sourceStack.copy();

        if (index < MECH_SLOT_COUNT) {
            if (!this.moveItemStackTo(sourceStack, PLAYER_INV_START, PLAYER_INV_END, true)) {
                return ItemStack.EMPTY;
            }
        } else {
            if (!(sourceStack.getItem() instanceof MechWeaponItem weaponItem)) {
                return ItemStack.EMPTY;
            }
            if (weaponItem.getSlotType() == MechSlotType.ARM_WEAPON) {
                if (!this.moveItemStackTo(sourceStack, SLOT_RIGHT_ARM, SLOT_LEFT_ARM + 1, false)) {
                    return ItemStack.EMPTY;
                }
            } else if (!this.moveItemStackTo(sourceStack, SLOT_LEFT_SHOULDER, SLOT_LEFT_SHOULDER + 1, false)) {
                return ItemStack.EMPTY;
            }
        }

        if (sourceStack.isEmpty()) {
            sourceSlot.setByPlayer(ItemStack.EMPTY);
        } else {
            sourceSlot.setChanged();
        }
        sourceSlot.onTake(player, sourceStack);
        return copy;
    }

    @Override
    public boolean stillValid(Player player) {
        if (this.mech == null || !this.mech.isAlive() || this.mech.isRemoved() || !player.isAlive()) {
            return false;
        }
        if (player.distanceToSqr(this.mech) > 7.5D * 7.5D) {
            return false;
        }
        if (!this.mech.canBeModifiedBy(player)) {
            return false;
        }
        return player.level().isClientSide || this.mech.isModifiedBy(player);
    }

    @Override
    public void removed(Player player) {
        super.removed(player);
        if (!player.level().isClientSide && this.mech != null) {
            this.mech.endModification(player);
        }
    }

    private class MechWeaponSlot extends Slot {
        private final MechSlotType expectedType;

        MechWeaponSlot(Container container, int slot, int x, int y, MechSlotType expectedType) {
            super(container, slot, x, y);
            this.expectedType = expectedType;
        }

        @Override
        public boolean mayPlace(ItemStack stack) {
            return stack.getItem() instanceof MechWeaponItem weaponItem
                    && weaponItem.getSlotType() == this.expectedType;
        }

        @Override
        public int getMaxStackSize() {
            return 1;
        }

        @Override
        public void setChanged() {
            super.setChanged();
            if (!MechModMenu.this.player.level().isClientSide) {
                MechModMenu.this.player.level().playSound(
                        null,
                        MechModMenu.this.player.getX(),
                        MechModMenu.this.player.getEyeY(),
                        MechModMenu.this.player.getZ(),
                        SoundEvents.IRON_TRAPDOOR_CLOSE,
                        SoundSource.PLAYERS,
                        0.60F,
                        1.45F
                );
            }
        }
    }
}
