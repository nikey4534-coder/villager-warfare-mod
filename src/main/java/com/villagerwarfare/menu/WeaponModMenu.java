package com.villagerwarfare.menu;

import com.villagerwarfare.item.IModifiableWeapon;
import com.villagerwarfare.item.attachment.AttachmentType;
import com.villagerwarfare.item.attachment.WeaponAttachmentItem;
import com.villagerwarfare.registry.ModMenuTypes;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.Container;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;

/**
 * Container menu for modular weapon customization: 3 attachment slots (Optic, Muzzle, Magazine)
 * synchronized directly with the mounted weapon's CUSTOM_DATA, plus locked weapon slot protection.
 */
public class WeaponModMenu extends AbstractContainerMenu {
    public static final int SLOT_OPTIC = 0;
    public static final int SLOT_MUZZLE = 1;
    public static final int SLOT_MAGAZINE = 2;
    public static final int ATTACHMENT_COUNT = 3;
    public static final int PLAYER_INV_START = ATTACHMENT_COUNT;
    private static final int PLAYER_INV_END = ATTACHMENT_COUNT + 36;

    private final Inventory playerInventory;
    private final int weaponSlot;
    private final SimpleContainer attachmentContainer;
    private boolean syncing = false;

    public WeaponModMenu(int containerId, Inventory playerInventory, int weaponSlot) {
        super(ModMenuTypes.WEAPON_MOD_MENU.get(), containerId);
        this.playerInventory = playerInventory;
        this.weaponSlot = weaponSlot;
        this.attachmentContainer = new SimpleContainer(ATTACHMENT_COUNT);

        this.loadAttachmentsFromWeapon();
        this.attachmentContainer.addListener(this::onAttachmentsChanged);

        this.addSlot(new AttachmentSlot(this.attachmentContainer, SLOT_OPTIC, 26, 26, AttachmentType.OPTIC));
        this.addSlot(new AttachmentSlot(this.attachmentContainer, SLOT_MUZZLE, 26, 52, AttachmentType.MUZZLE));
        this.addSlot(new AttachmentSlot(this.attachmentContainer, SLOT_MAGAZINE, 26, 78, AttachmentType.MAGAZINE));

        // Main backpack (27 slots)
        for (int row = 0; row < 3; row++) {
            for (int col = 0; col < 9; col++) {
                int invIndex = col + row * 9 + 9;
                this.addPlayerSlot(invIndex, 8 + col * 18, 118 + row * 18);
            }
        }
        // Hotbar (9 slots)
        for (int col = 0; col < 9; col++) {
            this.addPlayerSlot(col, 8 + col * 18, 176);
        }
    }

    private void addPlayerSlot(int invIndex, int x, int y) {
        if (invIndex == this.weaponSlot) {
            this.addSlot(new LockedWeaponSlot(this.playerInventory, invIndex, x, y));
        } else {
            this.addSlot(new Slot(this.playerInventory, invIndex, x, y));
        }
    }

    private void loadAttachmentsFromWeapon() {
        this.syncing = true;
        try {
            ItemStack weapon = this.getWeaponStack();
            if (weapon.getItem() instanceof IModifiableWeapon modifiable) {
                this.attachmentContainer.setItem(SLOT_OPTIC, modifiable.getInstalledAttachment(weapon, AttachmentType.OPTIC));
                this.attachmentContainer.setItem(SLOT_MUZZLE, modifiable.getInstalledAttachment(weapon, AttachmentType.MUZZLE));
                this.attachmentContainer.setItem(SLOT_MAGAZINE, modifiable.getInstalledAttachment(weapon, AttachmentType.MAGAZINE));
            }
        } finally {
            this.syncing = false;
        }
    }

    private void onAttachmentsChanged(Container container) {
        if (this.syncing) {
            return;
        }
        ItemStack weapon = this.getWeaponStack();
        if (!(weapon.getItem() instanceof IModifiableWeapon modifiable)) {
            return;
        }
        ItemStack prevOptic = modifiable.getInstalledAttachment(weapon, AttachmentType.OPTIC);
        ItemStack prevMuzzle = modifiable.getInstalledAttachment(weapon, AttachmentType.MUZZLE);
        ItemStack prevMag = modifiable.getInstalledAttachment(weapon, AttachmentType.MAGAZINE);
        ItemStack nextOptic = container.getItem(SLOT_OPTIC);
        ItemStack nextMuzzle = container.getItem(SLOT_MUZZLE);
        ItemStack nextMag = container.getItem(SLOT_MAGAZINE);

        boolean changed = !ItemStack.isSameItemSameComponents(prevOptic, nextOptic)
                || !ItemStack.isSameItemSameComponents(prevMuzzle, nextMuzzle)
                || !ItemStack.isSameItemSameComponents(prevMag, nextMag);
        if (!changed) {
            return;
        }

        this.syncing = true;
        try {
            modifiable.setInstalledAttachment(weapon, AttachmentType.OPTIC, nextOptic);
            modifiable.setInstalledAttachment(weapon, AttachmentType.MUZZLE, nextMuzzle);
            modifiable.setInstalledAttachment(weapon, AttachmentType.MAGAZINE, nextMag);
            this.playerInventory.setChanged();
        } finally {
            this.syncing = false;
        }

        Player player = this.playerInventory.player;
        if (!player.level().isClientSide) {
            player.level().playSound(
                    null,
                    player.getX(),
                    player.getEyeY(),
                    player.getZ(),
                    SoundEvents.IRON_TRAPDOOR_CLOSE,
                    SoundSource.PLAYERS,
                    0.55F,
                    1.7F
            );
            this.broadcastChanges();
        }
    }

    public ItemStack getWeaponStack() {
        if (this.weaponSlot < 0 || this.weaponSlot >= this.playerInventory.getContainerSize()) {
            return ItemStack.EMPTY;
        }
        return this.playerInventory.getItem(this.weaponSlot);
    }

    public int getWeaponSlot() {
        return this.weaponSlot;
    }

    @Override
    public void clicked(int slotId, int button, ClickType clickType, Player player) {
        if (clickType == ClickType.SWAP && (button == this.weaponSlot || (button == 40 && this.weaponSlot == 40))) {
            return;
        }
        if (slotId >= 0 && slotId < this.slots.size()) {
            Slot slot = this.slots.get(slotId);
            if (slot.container == this.playerInventory && slot.getSlotIndex() == this.weaponSlot) {
                return;
            }
        }
        super.clicked(slotId, button, clickType, player);
    }

    @Override
    public ItemStack quickMoveStack(Player player, int index) {
        Slot sourceSlot = this.slots.get(index);
        if (sourceSlot == null || !sourceSlot.hasItem()) {
            return ItemStack.EMPTY;
        }
        ItemStack sourceStack = sourceSlot.getItem();
        ItemStack copy = sourceStack.copy();

        if (index < ATTACHMENT_COUNT) {
            if (!this.moveItemStackTo(sourceStack, PLAYER_INV_START, PLAYER_INV_END, true)) {
                return ItemStack.EMPTY;
            }
        } else {
            if (sourceSlot.getSlotIndex() == this.weaponSlot) {
                return ItemStack.EMPTY;
            }
            if (!(sourceStack.getItem() instanceof WeaponAttachmentItem attachment)) {
                return ItemStack.EMPTY;
            }
            ItemStack weapon = this.getWeaponStack();
            if (!(weapon.getItem() instanceof IModifiableWeapon modifiable) || !modifiable.supportsAttachment(attachment)) {
                return ItemStack.EMPTY;
            }
            int targetSlot = switch (attachment.getSlotType()) {
                case OPTIC -> SLOT_OPTIC;
                case MUZZLE -> SLOT_MUZZLE;
                case MAGAZINE -> SLOT_MAGAZINE;
            };
            if (!this.moveItemStackTo(sourceStack, targetSlot, targetSlot + 1, false)) {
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
        return player.isAlive()
                && this.weaponSlot >= 0
                && this.weaponSlot < this.playerInventory.getContainerSize()
                && this.getWeaponStack().getItem() instanceof IModifiableWeapon;
    }

    private class AttachmentSlot extends Slot {
        private final AttachmentType expectedType;

        AttachmentSlot(Container container, int slot, int x, int y, AttachmentType expectedType) {
            super(container, slot, x, y);
            this.expectedType = expectedType;
        }

        @Override
        public boolean mayPlace(ItemStack stack) {
            if (!(stack.getItem() instanceof WeaponAttachmentItem attachment)) {
                return false;
            }
            if (attachment.getSlotType() != this.expectedType) {
                return false;
            }
            ItemStack weapon = WeaponModMenu.this.getWeaponStack();
            return weapon.getItem() instanceof IModifiableWeapon modifiable && modifiable.supportsAttachment(attachment);
        }

        @Override
        public int getMaxStackSize() {
            return 1;
        }
    }

    private static class LockedWeaponSlot extends Slot {
        LockedWeaponSlot(Container container, int slot, int x, int y) {
            super(container, slot, x, y);
        }

        @Override
        public boolean mayPickup(Player player) {
            return false;
        }

        @Override
        public boolean mayPlace(ItemStack stack) {
            return false;
        }
    }
}
