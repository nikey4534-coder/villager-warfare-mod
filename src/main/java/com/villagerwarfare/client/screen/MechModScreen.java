package com.villagerwarfare.client.screen;

import com.villagerwarfare.entity.mech.HeavyMechEntity;
import com.villagerwarfare.item.mech.MechWeaponKind;
import com.villagerwarfare.menu.MechModMenu;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.Slot;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * Tactical engineering workbench UI for the Heavy Iron Golem Mech:
 * Left side hosts the 3 modular weapon hardpoints (Right Arm, Left Arm, Left Shoulder),
 * live melee capability readout, and effective range summaries;
 * Right side renders a live draggable 3D preview of the mech chassis updating in real time.
 */
public class MechModScreen extends AbstractContainerScreen<MechModMenu> {
    private static final int COL_BG = 0xFF1E232A;
    private static final int COL_BORDER_OUTER = 0xFF0D1014;
    private static final int COL_BORDER_INNER = 0xFF3A4452;
    private static final int COL_PANEL_DARK = 0xFF14181E;
    private static final int COL_SLOT_BG = 0xFF282F38;
    private static final int COL_SLOT_DARK = 0xFF111419;
    private static final int COL_SLOT_LIGHT = 0xFF424D5C;
    private static final int COL_ACCENT = 0xFF34FFB9;
    private static final int COL_WARN = 0xFFFF6644;

    private static final int PREVIEW_X_REL = 140;
    private static final int PREVIEW_Y_REL = 22;
    private static final int PREVIEW_W = 100;
    private static final int PREVIEW_H = 106;

    private float previewYawDeg = 24.0F;
    private boolean draggingPreview = false;

    public MechModScreen(MechModMenu menu, Inventory playerInventory, Component title) {
        super(menu, playerInventory, title);
        this.imageWidth = 248;
        this.imageHeight = 222;
        this.titleLabelX = 8;
        this.titleLabelY = 6;
        this.inventoryLabelX = 43;
        this.inventoryLabelY = 131;
    }

    @Override
    protected void renderBg(GuiGraphics gui, float partialTick, int mouseX, int mouseY) {
        int x = this.leftPos;
        int y = this.topPos;

        // Main tactical chassis frame
        gui.fill(x, y, x + this.imageWidth, y + this.imageHeight, COL_BG);
        gui.renderOutline(x, y, this.imageWidth, this.imageHeight, COL_BORDER_OUTER);
        gui.renderOutline(x + 1, y + 1, this.imageWidth - 2, this.imageHeight - 2, COL_BORDER_INNER);

        // Header accent bar
        gui.fill(x + 6, y + 15, x + this.imageWidth - 6, y + 16, COL_ACCENT);

        // Left modular telemetry box (adjacent to the 3 slots)
        int infoX = x + 36;
        int infoY = y + 22;
        int infoW = 98;
        int infoH = 106;
        gui.fill(infoX, infoY, infoX + infoW, infoY + infoH, COL_PANEL_DARK);
        gui.renderOutline(infoX, infoY, infoW, infoH, COL_BORDER_INNER);

        // 3 weapon slots (Right Arm @ 14,29; Left Arm @ 14,57; Left Shoulder @ 14,85) + connector traces
        this.drawSlotBox(gui, x + 14, y + 29);
        this.drawSlotBox(gui, x + 14, y + 57);
        this.drawSlotBox(gui, x + 14, y + 85);
        gui.fill(x + 31, y + 37, x + 36, y + 38, COL_ACCENT);
        gui.fill(x + 31, y + 65, x + 36, y + 66, COL_ACCENT);
        gui.fill(x + 31, y + 93, x + 36, y + 94, COL_ACCENT);

        // Right 3D live chassis preview viewport
        int boxX = x + PREVIEW_X_REL;
        int boxY = y + PREVIEW_Y_REL;
        gui.fill(boxX, boxY, boxX + PREVIEW_W, boxY + PREVIEW_H, COL_PANEL_DARK);
        gui.renderOutline(boxX, boxY, PREVIEW_W, PREVIEW_H, COL_BORDER_INNER);
        gui.fill(boxX, boxY, boxX + 6, boxY + 2, COL_ACCENT);
        gui.fill(boxX, boxY, boxX + 2, boxY + 6, COL_ACCENT);
        gui.fill(boxX + PREVIEW_W - 6, boxY + PREVIEW_H - 2, boxX + PREVIEW_W, boxY + PREVIEW_H, COL_ACCENT);
        gui.fill(boxX + PREVIEW_W - 2, boxY + PREVIEW_H - 6, boxX + PREVIEW_W, boxY + PREVIEW_H, COL_ACCENT);

        // Player backpack & hotbar slots
        for (int i = MechModMenu.PLAYER_INV_START; i < this.menu.slots.size(); i++) {
            Slot slot = this.menu.slots.get(i);
            this.drawSlotBox(gui, x + slot.x, y + slot.y);
        }

        HeavyMechEntity mech = this.menu.getMech();
        if (mech != null) {
            this.renderLoadoutInfo(gui, mech, infoX + 4, infoY + 4);
            this.renderLiveMechPreview(gui, mech, boxX, boxY);
        }
    }

    private void renderLoadoutInfo(GuiGraphics gui, HeavyMechEntity mech, int textX, int textY) {
        this.renderSlotReadout(gui, mech, mech.getRightArmWeapon(), true, textX, textY);
        this.renderSlotReadout(gui, mech, mech.getLeftArmWeapon(), true, textX, textY + 28);
        this.renderSlotReadout(gui, mech, mech.getShoulderWeapon(), false, textX, textY + 56);

        // Divider + melee availability banner
        gui.fill(textX, textY + 83, textX + 90, textY + 84, COL_BORDER_INNER);
        boolean meleeOk = mech.canUseMeleeSlam();
        Component meleeText = Component.translatable(meleeOk
                ? "screen.villagerwarfare.mech_melee_active"
                : "screen.villagerwarfare.mech_melee_disabled");
        gui.drawString(this.font, meleeText, textX, textY + 88, meleeOk ? COL_ACCENT : COL_WARN, false);
    }

    private void renderSlotReadout(GuiGraphics gui, HeavyMechEntity mech, MechWeaponKind kind, boolean armSlot, int textX, int y) {
        if (kind == MechWeaponKind.NONE) {
            Component emptyLabel = Component.translatable(armSlot
                    ? "screen.villagerwarfare.mech_slot_bare_fist"
                    : "screen.villagerwarfare.mech_slot_empty_shoulder");
            gui.drawString(this.font, emptyLabel, textX, y + 5, 0x8A94A6, false);
            return;
        }
        gui.drawString(this.font, Component.translatable(kind.shortNameKey()), textX, y + 1, 0xE6F2FF, false);
        if (kind.isShieldGenerator()) {
            int cur = mech.getShieldBattery();
            int max = mech.getShieldMaxBattery();
            Component batteryLine = cur > 0
                    ? Component.translatable("screen.villagerwarfare.mech_shield_battery", cur, max)
                    : Component.translatable("screen.villagerwarfare.mech_shield_empty");
            gui.drawString(this.font, batteryLine, textX, y + 11, cur > 0 ? 0x5CE8FF : COL_WARN, false);
        } else {
            gui.drawString(this.font, Component.translatable(kind.roleKey()), textX, y + 11, 0x76D8B4, false);
        }
    }

    private void renderLiveMechPreview(GuiGraphics gui, HeavyMechEntity mech, int boxX, int boxY) {
        float prevYBodyRot = mech.yBodyRot;
        float prevYBodyRotO = mech.yBodyRotO;
        float prevYRot = mech.getYRot();
        float prevYRotO = mech.yRotO;
        float prevXRot = mech.getXRot();
        float prevXRotO = mech.xRotO;
        float prevYHeadRot = mech.yHeadRot;
        float prevYHeadRotO = mech.yHeadRotO;

        gui.enableScissor(boxX + 1, boxY + 1, boxX + PREVIEW_W - 1, boxY + PREVIEW_H - 1);
        mech.setInGuiPreview(true);
        try {
            mech.yBodyRot = 180.0F;
            mech.yBodyRotO = 180.0F;
            mech.setYRot(180.0F);
            mech.yRotO = 180.0F;
            mech.setXRot(0.0F);
            mech.xRotO = 0.0F;
            mech.yHeadRot = 180.0F;
            mech.yHeadRotO = 180.0F;

            Quaternionf pose = new Quaternionf()
                    .rotateZ(Mth.PI)
                    .rotateX(-10.0F * Mth.DEG_TO_RAD)
                    .rotateY(this.previewYawDeg * Mth.DEG_TO_RAD);
            Quaternionf cameraOrientation = new Quaternionf().rotateX(10.0F * Mth.DEG_TO_RAD);

            InventoryScreen.renderEntityInInventory(
                    gui,
                    boxX + PREVIEW_W * 0.5F,
                    boxY + PREVIEW_H - 14.0F,
                    24.0F,
                    new Vector3f(0.0F, 0.0F, 0.0F),
                    pose,
                    cameraOrientation,
                    mech
            );
        } finally {
            gui.disableScissor();
            mech.setInGuiPreview(false);
            mech.yBodyRot = prevYBodyRot;
            mech.yBodyRotO = prevYBodyRotO;
            mech.setYRot(prevYRot);
            mech.yRotO = prevYRotO;
            mech.setXRot(prevXRot);
            mech.xRotO = prevXRotO;
            mech.yHeadRot = prevYHeadRot;
            mech.yHeadRotO = prevYHeadRotO;
        }
    }

    private void drawSlotBox(GuiGraphics gui, int slotX, int slotY) {
        gui.fill(slotX - 1, slotY - 1, slotX + 17, slotY + 17, COL_SLOT_DARK);
        gui.fill(slotX, slotY, slotX + 17, slotY + 17, COL_SLOT_LIGHT);
        gui.fill(slotX, slotY, slotX + 16, slotY + 16, COL_SLOT_BG);
    }

    @Override
    protected void renderLabels(GuiGraphics gui, int mouseX, int mouseY) {
        gui.drawString(this.font, this.title, this.titleLabelX, this.titleLabelY, 0xE6F2FF, false);
        gui.drawString(this.font, this.playerInventoryTitle, this.inventoryLabelX, this.inventoryLabelY, 0xA8B3C2, false);

        gui.drawString(this.font, Component.translatable("slot.villagerwarfare.mech_right_arm"), 6, 19, 0x9BB0C9, false);
        gui.drawString(this.font, Component.translatable("slot.villagerwarfare.mech_left_arm"), 6, 47, 0x9BB0C9, false);
        gui.drawString(this.font, Component.translatable("slot.villagerwarfare.mech_left_shoulder"), 6, 75, 0x9BB0C9, false);

        HeavyMechEntity mech = this.menu.getMech();
        if (mech != null) {
            Component hpLine = Component.translatable(
                    "screen.villagerwarfare.mech_hp_line",
                    Math.round(mech.getHealth()),
                    Math.round(mech.getMaxHealth())
            );
            gui.drawString(this.font, hpLine, PREVIEW_X_REL + 4, PREVIEW_Y_REL + 4, 0xD8E0EA, false);

            Component factionText = mech.getFaction().displayName();
            int fw = this.font.width(factionText);
            gui.drawString(this.font, factionText, PREVIEW_X_REL + PREVIEW_W - fw - 4, PREVIEW_Y_REL + 4, 0xFFFFFF, false);

            Component dragHint = Component.translatable("screen.villagerwarfare.mech_drag_rotate");
            int dw = this.font.width(dragHint);
            gui.drawString(this.font, dragHint, PREVIEW_X_REL + (PREVIEW_W - dw) / 2, PREVIEW_Y_REL + PREVIEW_H - 11, 0x6E7D91, false);
        }
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (button == 0 && this.isInsidePreview(mouseX, mouseY)) {
            this.draggingPreview = true;
            return true;
        }
        return super.mouseClicked(mouseX, mouseY, button);
    }

    @Override
    public boolean mouseDragged(double mouseX, double mouseY, int button, double dragX, double dragY) {
        if (this.draggingPreview && button == 0) {
            this.previewYawDeg = Mth.wrapDegrees(this.previewYawDeg + (float) dragX * 1.4F);
            return true;
        }
        return super.mouseDragged(mouseX, mouseY, button, dragX, dragY);
    }

    @Override
    public boolean mouseReleased(double mouseX, double mouseY, int button) {
        if (button == 0 && this.draggingPreview) {
            this.draggingPreview = false;
            return true;
        }
        return super.mouseReleased(mouseX, mouseY, button);
    }

    private boolean isInsidePreview(double mouseX, double mouseY) {
        int px = this.leftPos + PREVIEW_X_REL;
        int py = this.topPos + PREVIEW_Y_REL;
        return mouseX >= px && mouseX <= px + PREVIEW_W && mouseY >= py && mouseY <= py + PREVIEW_H;
    }

    @Override
    public void render(GuiGraphics gui, int mouseX, int mouseY, float partialTick) {
        this.renderBackground(gui, mouseX, mouseY, partialTick);
        super.render(gui, mouseX, mouseY, partialTick);
        this.renderTooltip(gui, mouseX, mouseY);
    }
}
