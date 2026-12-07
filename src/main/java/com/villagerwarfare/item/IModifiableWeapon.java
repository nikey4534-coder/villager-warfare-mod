package com.villagerwarfare.item;

import com.villagerwarfare.item.attachment.AttachmentType;
import com.villagerwarfare.item.attachment.WeaponAttachmentItem;
import net.minecraft.world.item.ItemStack;

/**
 * Contract for modifiable weapons supporting drag-and-drop attachment slots.
 */
public interface IModifiableWeapon {
    boolean supportsAttachment(WeaponAttachmentItem attachment);

    ItemStack getInstalledAttachment(ItemStack weaponStack, AttachmentType type);

    void setInstalledAttachment(ItemStack weaponStack, AttachmentType type, ItemStack attachmentStack);
}
