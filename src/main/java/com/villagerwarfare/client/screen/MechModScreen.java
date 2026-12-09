package com.villagerwarfare.client.screen;

import com.villagerwarfare.entity.mech.AbstractModularMechEntity;
import com.villagerwarfare.item.mech.MechChassisSpec;
import com.villagerwarfare.item.mech.MechWeaponKind;
import com.villagerwarfare.menu.MechModMenu;
import java.util.List;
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
 * Dynamic tactical engineering workbench UI for any {@link AbstractModularMechEntity}:
 * adapts slot count, telemetry layout, and 3D preview scale from {@link MechChassisSpec}.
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

    private float previewYawDeg = 24.0F;
    private boolean draggingPreview = false;

    public MechModScreen(MechModMenu menu, Inventory playerInventory, Component title) {
        super(menu, playerInventory, title);
        MechChassisSpec spec = menu.getChassisSpec();
        this.imageWidth = spec.imageWidth();
        this.imageHeight = spec.imageHeight();
        this.titleLabelX = 8;
        this.titleLabelY = 6;
        this.inventoryLabelX = spec.playerInvX();
        this.inventoryLabelY = spec.inventoryLabelY();
    }

    @Override
    protected void renderBg(GuiGraphics gui, float partialTick, int mouseX, int mouseY) {
        int x = this.leftPos;
        int y = this.topPos;
        MechChassisSpec spec = this.menu.getChassisSpec();

        // Main tactical chassis frame
        gui.fill(x, y, x + this.imageWidth, y + this.imageHeight, COL_BG);
        gui.renderOutline(x, y, this.imageWidth, this.imageHeight, COL_BORDER_OUTER);
        gui.renderOutline(x + 1, y + 1, this.imageWidth - 2, this.imageHeight - 2, COL_BORDER_INNER);

        // Header accent bar
        gui.fill(x + 6, y + 15, x + this.imageWidth - 6, y + 16, COL_ACCENT);

        // Left modular telemetry box
        int infoX = x + spec.infoX();
        int infoY = y + spec.infoY();
        int infoW = spec.infoW();
        int infoH = spec.infoH();
        gui.fill(infoX, infoY, infoX + infoW, infoY + infoH, COL_PANEL_DARK);
        gui.renderOutline(infoX, infoY, infoW, infoH, COL_BORDER_INNER);

        // Dynamic weapon slots + connector traces into telemetry panel
        for (MechChassisSpec.SlotDef def : spec.slots()) {
            this.drawSlotBox(gui, x + def.uiX(), y + def.uiY());
            gui.fill(x + def.uiX() + 17, y + def.uiY() + 8, infoX, y + def.uiY() + 9, COL_ACCENT);
        }

        // Right 3D live chassis preview viewport
        int boxX = x + spec.previewX();
        int boxY = y + spec.previewY();
        int boxW = spec.previewW();
        int boxH = spec.previewH();
        gui.fill(boxX, boxY, boxX + boxW, boxY + boxH, COL_PANEL_DARK);
        gui.renderOutline(boxX, boxY, boxW, boxH, COL_BORDER_INNER);
        gui.fill(boxX, boxY, boxX + 6, boxY + 2, COL_ACCENT);
        gui.fill(boxX, boxY, boxX + 2, boxY + 6, COL_ACCENT);
        gui.fill(boxX + boxW - 6, boxY + boxH - 2, boxX + boxW, boxY + boxH, COL_ACCENT);
        gui.fill(boxX + boxW - 2, boxY + boxH - 6, boxX + boxW, boxY + boxH, COL_ACCENT);

        // Player backpack & hotbar slots
        for (int i = this.menu.getMechSlotCount(); i < this.menu.slots.size(); i++) {
            Slot slot = this.menu.slots.get(i);
            this.drawSlotBox(gui, x + slot.x, y + slot.y);
        }

        AbstractModularMechEntity mech = this.menu.getMech();
        if (mech != null) {
            this.renderLoadoutInfo(gui, mech, spec, infoX + 4, infoY + 4);
            this.renderLiveMechPreview(gui, mech, spec, boxX, boxY, boxW, boxH);
        }
    }

    private void renderLoadoutInfo(
            GuiGraphics gui,
            AbstractModularMechEntity mech,
            MechChassisSpec spec,
            int textX,
            int textY
    ) {
        List<MechChassisSpec.SlotDef> defs = spec.slots();
        if (!spec.compactRows()) {
            for (int i = 0; i < defs.size(); i++) {
                MechChassisSpec.SlotDef def = defs.get(i);
                MechWeaponKind kind = mech.getSlotWeapon(def.index());
                int rowY = textY + i * 28;
                if (kind == MechWeaponKind.NONE) {
                    gui.drawString(this.font, Component.translatable(def.emptyHintKey()), textX, rowY + 5, 0x8A94A6, false);
                } else {
                    gui.drawString(this.font, Component.translatable(kind.shortNameKey()), textX, rowY + 1, 0xE6F2FF, false);
                    this.drawSubReadout(gui, mech, kind, textX, rowY + 11);
                }
            }
            gui.fill(textX, textY + 83, textX + 90, textY + 84, COL_BORDER_INNER);
            boolean meleeOk = mech.canUseMeleeSlam();
            Component meleeText = Component.translatable(meleeOk
                    ? "screen.villagerwarfare.mech_melee_active"
                    : "screen.villagerwarfare.mech_melee_disabled");
            gui.drawString(this.font, meleeText, textX, textY + 88, meleeOk ? COL_ACCENT : COL_WARN, false);
        } else {
            // Compact 5-slot telemetry rows (e.g. Bastion Mech): 21px per row matching slot spacing
            for (int i = 0; i < defs.size(); i++) {
                MechChassisSpec.SlotDef def = defs.get(i);
                MechWeaponKind kind = mech.getSlotWeapon(def.index());
                int rowY = textY + i * 21 - 2;
                String slotTag = Component.translatable(def.labelKey()).getString();
                if (kind == MechWeaponKind.NONE) {
                    String empty = Component.translatable(def.emptyHintKey()).getString();
                    gui.drawString(this.font, slotTag + ": " + empty, textX, rowY + 4, 0x8A94A6, false);
                } else {
                    String shortName = Component.translatable(kind.shortNameKey()).getString();
                    gui.drawString(this.font, slotTag + ": " + shortName, textX, rowY, 0xE6F2FF, false);
                    this.drawSubReadout(gui, mech, kind, textX, rowY + 9);
                }
            }
            String extraStatusKey = mech.getExtraScreenStatusKey();
            int footerY = textY + defs.size() * 21 + 1;
            gui.fill(textX, footerY - 3, textX + spec.infoW() - 8, footerY - 2, COL_BORDER_INNER);
            if (extraStatusKey != null) {
                gui.drawString(this.font, Component.translatable(extraStatusKey), textX, footerY, mech.getExtraScreenStatusColor(), false);
            } else {
                boolean meleeOk = mech.canUseMeleeSlam();
                gui.drawString(this.font, Component.translatable(meleeOk
                        ? "screen.villagerwarfare.mech_melee_active"
                        : "screen.villagerwarfare.mech_melee_disabled"), textX, footerY, meleeOk ? COL_ACCENT : COL_WARN, false);
            }
        }
    }

    private void drawSubReadout(GuiGraphics gui, AbstractModularMechEntity mech, MechWeaponKind kind, int textX, int y) {
        if (kind.isShieldGenerator()) {
            int cur = mech.getShieldBattery();
            int max = mech.getShieldMaxBattery();
            Component batteryLine = cur > 0
                    ? Component.translatable("screen.villagerwarfare.mech_shield_battery", cur, max)
                    : Component.translatable("screen.villagerwarfare.mech_shield_empty");
            gui.drawString(this.font, batteryLine, textX, y, cur > 0 ? 0x5CE8FF : COL_WARN, false);
        } else {
            gui.drawString(this.font, Component.translatable(kind.roleKey()), textX, y, 0x76D8B4, false);
        }
    }

    private void renderLiveMechPreview(
            GuiGraphics gui,
            AbstractModularMechEntity mech,
            MechChassisSpec spec,
            int boxX,
            int boxY,
            int boxW,
            int boxH
    ) {
        float prevYBodyRot = mech.yBodyRot;
        float prevYBodyRotO = mech.yBodyRotO;
        float prevYRot = mech.getYRot();
        float prevYRotO = mech.yRotO;
        float prevXRot = mech.getXRot();
        float prevXRotO = mech.xRotO;
        float prevYHeadRot = mech.yHeadRot;
        float prevYHeadRotO = mech.yHeadRotO;

        gui.enableScissor(boxX + 1, boxY + 1, boxX + boxW - 1, boxY + boxH - 1);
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
                    boxX + boxW * 0.5F,
                    boxY + boxH - 14.0F,
                    spec.previewScale(),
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
        MechChassisSpec spec = this.menu.getChassisSpec();
        gui.drawString(this.font, this.title, this.titleLabelX, this.titleLabelY, 0xE6F2FF, false);
        gui.drawString(this.font, this.playerInventoryTitle, this.inventoryLabelX, this.inventoryLabelY, 0xA8B3C2, false);

        if (!spec.compactRows()) {
            for (MechChassisSpec.SlotDef def : spec.slots()) {
                gui.drawString(this.font, Component.translatable(def.labelKey()), 6, def.uiY() - 10, 0x9BB0C9, false);
            }
        }

        AbstractModularMechEntity mech = this.menu.getMech();
        if (mech != null) {
            int previewX = spec.previewX();
            int previewY = spec.previewY();
            int previewW = spec.previewW();
            int previewH = spec.previewH();

            Component hpLine = Component.translatable(
                    "screen.villagerwarfare.mech_hp_line",
                    Math.round(mech.getHealth()),
                    Math.round(mech.getMaxHealth())
            );
            gui.drawString(this.font, hpLine, previewX + 4, previewY + 4, 0xD8E0EA, false);

            Component factionText = mech.getFaction().displayName();
            int fw = this.font.width(factionText);
            gui.drawString(this.font, factionText, previewX + previewW - fw - 4, previewY + 4, 0xFFFFFF, false);

            Component dragHint = Component.translatable("screen.villagerwarfare.mech_drag_rotate");
            int dw = this.font.width(dragHint);
            gui.drawString(this.font, dragHint, previewX + (previewW - dw) / 2, previewY + previewH - 11, 0x6E7D91, false);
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
        MechChassisSpec spec = this.menu.getChassisSpec();
        int px = this.leftPos + spec.previewX();
        int py = this.topPos + spec.previewY();
        return mouseX >= px && mouseX <= px + spec.previewW() && mouseY >= py && mouseY <= py + spec.previewH();
    }

    @Override
    public void render(GuiGraphics gui, int mouseX, int mouseY, float partialTick) {
        this.renderBackground(gui, mouseX, mouseY, partialTick);
        super.render(gui, mouseX, mouseY, partialTick);
        this.renderTooltip(gui, mouseX, mouseY);
    }
}
