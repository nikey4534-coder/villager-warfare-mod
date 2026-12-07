package com.villagerwarfare.client.screen;

import com.villagerwarfare.entity.projectile.ShellStats;
import com.villagerwarfare.item.AssaultRifleItem;
import com.villagerwarfare.item.attachment.OpticStyle;
import com.villagerwarfare.menu.WeaponModMenu;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;

/**
 * Tactical military workbench screen displaying 3 modular attachment slots (Optic, Muzzle, Magazine),
 * live scaled weapon preview, dynamic stat bonuses, and locked weapon slot highlighting.
 */
public class WeaponModScreen extends AbstractContainerScreen<WeaponModMenu> {
    private static final int COL_BG = 0xFF1E232A;
    private static final int COL_BORDER_OUTER = 0xFF0D1014;
    private static final int COL_BORDER_INNER = 0xFF3A4452;
    private static final int COL_PANEL_DARK = 0xFF14181E;
    private static final int COL_SLOT_BG = 0xFF282F38;
    private static final int COL_SLOT_DARK = 0xFF111419;
    private static final int COL_SLOT_LIGHT = 0xFF424D5C;
    private static final int COL_ACCENT = 0xFF34FFB9;

    public WeaponModScreen(WeaponModMenu menu, Inventory playerInventory, Component title) {
        super(menu, playerInventory, title);
        this.imageWidth = 176;
        this.imageHeight = 200;
        this.titleLabelX = 8;
        this.titleLabelY = 6;
        this.inventoryLabelX = 8;
        this.inventoryLabelY = 107;
    }

    @Override
    protected void renderBg(GuiGraphics gui, float partialTick, int mouseX, int mouseY) {
        int x = this.leftPos;
        int y = this.topPos;

        // Main tactical workbench frame
        gui.fill(x, y, x + this.imageWidth, y + this.imageHeight, COL_BG);
        gui.renderOutline(x, y, this.imageWidth, this.imageHeight, COL_BORDER_OUTER);
        gui.renderOutline(x + 1, y + 1, this.imageWidth - 2, this.imageHeight - 2, COL_BORDER_INNER);

        // Header accent bar
        gui.fill(x + 6, y + 15, x + this.imageWidth - 6, y + 16, COL_ACCENT);

        // Blueprint weapon preview box (right side of upper workbench)
        int boxX = x + 54;
        int boxY = y + 22;
        int boxW = 114;
        int boxH = 78;
        gui.fill(boxX, boxY, boxX + boxW, boxY + boxH, COL_PANEL_DARK);
        gui.renderOutline(boxX, boxY, boxW, boxH, COL_BORDER_INNER);
        gui.fill(boxX, boxY, boxX + 6, boxY + 2, COL_ACCENT);
        gui.fill(boxX, boxY, boxX + 2, boxY + 6, COL_ACCENT);
        gui.fill(boxX + boxW - 6, boxY + boxH - 2, boxX + boxW, boxY + boxH, COL_ACCENT);
        gui.fill(boxX + boxW - 2, boxY + boxH - 6, boxX + boxW, boxY + boxH, COL_ACCENT);

        // Attachment slots (Optic @ 26,26; Muzzle @ 26,52; Magazine @ 26,78) + connector lines
        this.drawSlotBox(gui, x + 26, y + 26);
        this.drawSlotBox(gui, x + 26, y + 52);
        this.drawSlotBox(gui, x + 26, y + 78);
        gui.fill(x + 44, y + 34, x + 54, y + 35, COL_ACCENT);
        gui.fill(x + 44, y + 60, x + 54, y + 61, COL_ACCENT);
        gui.fill(x + 44, y + 86, x + 54, y + 87, COL_ACCENT);

        // Player backpack & hotbar slots
        for (int i = WeaponModMenu.PLAYER_INV_START; i < this.menu.slots.size(); i++) {
            Slot slot = this.menu.slots.get(i);
            this.drawSlotBox(gui, x + slot.x, y + slot.y);
            if (slot.getSlotIndex() == this.menu.getWeaponSlot()) {
                gui.renderOutline(x + slot.x - 1, y + slot.y - 1, 18, 18, COL_ACCENT);
            }
        }

        // Enlarged live weapon preview inside blueprint box
        ItemStack weapon = this.menu.getWeaponStack();
        if (!weapon.isEmpty()) {
            gui.pose().pushPose();
            gui.pose().translate(boxX + 10.0F, boxY + 20.0F, 100.0F);
            gui.pose().scale(2.35F, 2.35F, 1.0F);
            gui.renderFakeItem(weapon, 0, 0);
            gui.pose().popPose();
        }

        this.renderWeaponStats(gui, weapon, boxX + 54, boxY + 6);
    }

    private void drawSlotBox(GuiGraphics gui, int slotX, int slotY) {
        gui.fill(slotX - 1, slotY - 1, slotX + 17, slotY + 17, COL_SLOT_DARK);
        gui.fill(slotX, slotY, slotX + 17, slotY + 17, COL_SLOT_LIGHT);
        gui.fill(slotX, slotY, slotX + 16, slotY + 16, COL_SLOT_BG);
    }

    private void renderWeaponStats(GuiGraphics gui, ItemStack weapon, int textX, int textY) {
        int maxMag = AssaultRifleItem.getMagazineSize(weapon);
        boolean extMag = AssaultRifleItem.hasExtendedMag(weapon);
        boolean suppressed = AssaultRifleItem.isSuppressed(weapon);
        OpticStyle optic = AssaultRifleItem.getOpticStyle(weapon);
        float hipSpread = AssaultRifleItem.getHipSpreadDegreesStatic(weapon);
        float adsSpread = AssaultRifleItem.getAdsSpreadDegreesStatic(weapon);

        gui.drawString(this.font, Component.translatable("screen.villagerwarfare.stat_damage"), textX, textY, 0xD8E0EA, false);
        gui.drawString(this.font, Component.translatable("screen.villagerwarfare.stat_rpm"), textX, textY + 9, 0xD8E0EA, false);
        gui.drawString(
                this.font,
                Component.translatable("screen.villagerwarfare.stat_mag", maxMag),
                textX,
                textY + 18,
                extMag ? 0x34FFB9 : 0xD8E0EA,
                false
        );
        gui.drawString(
                this.font,
                Component.translatable("screen.villagerwarfare.stat_spread", String.format("%.1f", hipSpread)),
                textX,
                textY + 27,
                suppressed ? 0x55FFFF : 0xD8E0EA,
                false
        );
        Component adsSpreadLine = optic != null
                ? Component.translatable("screen.villagerwarfare.stat_ads_spread", String.format("%.2f", adsSpread))
                : Component.translatable("screen.villagerwarfare.stat_ads_locked");
        gui.drawString(
                this.font,
                adsSpreadLine,
                textX,
                textY + 36,
                optic != null ? 0x55FFFF : 0xFFAA44,
                false
        );
        gui.drawString(
                this.font,
                Component.translatable(suppressed
                        ? "screen.villagerwarfare.status_suppressed"
                        : "screen.villagerwarfare.status_standard"),
                textX,
                textY + 47,
                suppressed ? 0x34FFB9 : 0x8A94A6,
                false
        );
        Component opticStatus = optic != null
                ? Component.translatable("screen.villagerwarfare.status_optic", Component.translatable(optic.shortNameKey()))
                : Component.translatable("screen.villagerwarfare.status_no_optic");
        gui.drawString(
                this.font,
                opticStatus,
                textX,
                textY + 57,
                optic != null ? 0x34FFB9 : 0xFFAA44,
                false
        );
    }

    @Override
    protected void renderLabels(GuiGraphics gui, int mouseX, int mouseY) {
        gui.drawString(this.font, this.title, this.titleLabelX, this.titleLabelY, 0xE6F2FF, false);
        gui.drawString(this.font, this.playerInventoryTitle, this.inventoryLabelX, this.inventoryLabelY, 0xA8B3C2, false);
        gui.drawString(this.font, Component.translatable("slot.villagerwarfare.optic"), 6, 17, 0x9BB0C9, false);
        gui.drawString(this.font, Component.translatable("slot.villagerwarfare.muzzle"), 6, 43, 0x9BB0C9, false);
        gui.drawString(this.font, Component.translatable("slot.villagerwarfare.magazine"), 6, 69, 0x9BB0C9, false);
    }

    @Override
    public void render(GuiGraphics gui, int mouseX, int mouseY, float partialTick) {
        this.renderBackground(gui, mouseX, mouseY, partialTick);
        super.render(gui, mouseX, mouseY, partialTick);
        this.renderTooltip(gui, mouseX, mouseY);
    }
}
