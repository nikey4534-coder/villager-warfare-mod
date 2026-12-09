package com.villagerwarfare.menu;

import com.villagerwarfare.entity.mech.AbstractModularMechEntity;
import com.villagerwarfare.item.mech.MechChassisSpec;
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
 * Dynamic container menu binding to any {@link AbstractModularMechEntity} via its {@link MechChassisSpec}
 * (e.g., 3-slot Heavy Mech or 5-slot Bastion Mech). Enforces slot types and chassis limits such as max 1 Shield Generator.
 */
public class MechModMenu extends AbstractContainerMenu {
    private final Player player;
    @Nullable
    private final AbstractModularMechEntity mech;
    private final MechChassisSpec chassisSpec;
    private final Container mechContainer;
    private final int mechSlotCount;
    private final int playerInvStart;
    private final int playerInvEnd;

    public MechModMenu(int containerId, Inventory playerInventory, int entityId) {
        this(containerId, playerInventory, resolveClientMech(playerInventory, entityId));
    }

    public MechModMenu(int containerId, Inventory playerInventory, @Nullable AbstractModularMechEntity mech) {
        super(ModMenuTypes.MECH_MOD_MENU.get(), containerId);
        this.player = playerInventory.player;
        this.mech = mech;
        this.chassisSpec = mech != null ? mech.getChassisSpec() : MechChassisSpec.HEAVY_MECH;
        this.mechSlotCount = this.chassisSpec.slotCount();
        this.playerInvStart = this.mechSlotCount;
        this.playerInvEnd = this.mechSlotCount + 36;
        this.mechContainer = mech != null ? mech.getWeaponInventory() : new SimpleContainer(this.mechSlotCount);

        for (MechChassisSpec.SlotDef def : this.chassisSpec.slots()) {
            this.addSlot(new MechWeaponSlot(
                    this.mechContainer,
                    def.index(),
                    def.uiX(),
                    def.uiY(),
                    def.slotType()
            ));
        }

        int invX = this.chassisSpec.playerInvX();
        int invY = this.chassisSpec.playerInvY();
        for (int row = 0; row < 3; row++) {
            for (int col = 0; col < 9; col++) {
                this.addSlot(new Slot(playerInventory, col + row * 9 + 9, invX + col * 18, invY + row * 18));
            }
        }
        for (int col = 0; col < 9; col++) {
            this.addSlot(new Slot(playerInventory, col, invX + col * 18, invY + 58));
        }
    }

    @Nullable
    private static AbstractModularMechEntity resolveClientMech(Inventory playerInventory, int entityId) {
        Entity entity = playerInventory.player.level().getEntity(entityId);
        return entity instanceof AbstractModularMechEntity resolved ? resolved : null;
    }

    @Nullable
    public AbstractModularMechEntity getMech() {
        return this.mech;
    }

    public MechChassisSpec getChassisSpec() {
        return this.chassisSpec;
    }

    public int getMechSlotCount() {
        return this.mechSlotCount;
    }

    @Override
    public ItemStack quickMoveStack(Player player, int index) {
        Slot sourceSlot = this.slots.get(index);
        if (sourceSlot == null || !sourceSlot.hasItem()) {
            return ItemStack.EMPTY;
        }
        ItemStack sourceStack = sourceSlot.getItem();
        ItemStack copy = sourceStack.copy();

        if (index < this.mechSlotCount) {
            if (!this.moveItemStackTo(sourceStack, this.playerInvStart, this.playerInvEnd, true)) {
                return ItemStack.EMPTY;
            }
        } else {
            if (!(sourceStack.getItem() instanceof MechWeaponItem)) {
                return ItemStack.EMPTY;
            }
            boolean placed = false;
            for (int targetSlot = 0; targetSlot < this.mechSlotCount; targetSlot++) {
                Slot candidate = this.slots.get(targetSlot);
                if (candidate.mayPlace(sourceStack) && !candidate.hasItem()) {
                    if (this.moveItemStackTo(sourceStack, targetSlot, targetSlot + 1, false)) {
                        placed = true;
                        break;
                    }
                }
            }
            if (!placed) {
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
        private final int slotIndex;
        private final MechSlotType expectedType;

        MechWeaponSlot(Container container, int slotIndex, int x, int y, MechSlotType expectedType) {
            super(container, slotIndex, x, y);
            this.slotIndex = slotIndex;
            this.expectedType = expectedType;
        }

        @Override
        public boolean mayPlace(ItemStack stack) {
            if (MechModMenu.this.mech != null) {
                return MechModMenu.this.mech.canPlaceWeaponInSlot(this.slotIndex, stack);
            }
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
