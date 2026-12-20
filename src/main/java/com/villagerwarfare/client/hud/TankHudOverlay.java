package com.villagerwarfare.client.hud;

import com.villagerwarfare.client.input.TankClientController;
import com.villagerwarfare.entity.projectile.ShellStats;
import com.villagerwarfare.entity.vehicle.MainBattleTankEntity;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.neoforged.neoforge.client.event.RenderGuiLayerEvent;
import net.neoforged.neoforge.client.gui.VanillaGuiLayers;

/**
 * Tactical Main Battle Tank HUD overlay:
 * - Suppresses vanilla crosshair and vanilla 210-heart vehicle health bar while piloting.
 * - Renders Gunner Optic vignette & ballistic stadia lines when Right-Click zoomed.
 * - Renders center camera target designator + live laser rangefinder readout.
 * - Projects the real ballistic impact point of the synced gun barrel into a live aim circle.
 * - Renders a compact top-right status panel with HP, mode/deploy progress, reload bar,
 *   a live top-down hull-vs-turret armor-angling compass, and dynamic keybind hints.
 */
public final class TankHudOverlay {
    private static final int COL_BG_DARK = 0xB80C1216;
    private static final int COL_BORDER = 0xCC3C5560;
    private static final int COL_READY = 0xFF34FFB9;
    private static final int COL_SIEGE_GOLD = 0xFFFFC145;
    private static final int COL_AMBER = 0xFFFFB84D;
    private static final int COL_DANGER = 0xFFFF5555;
    private static final int COL_MUTED = 0x9995A8B3;
    private static final int COL_WHITE = 0xFFE8F5F0;

    public static void onRenderGuiLayerPre(RenderGuiLayerEvent.Pre event) {
        Minecraft mc = Minecraft.getInstance();
        MainBattleTankEntity tank = TankClientController.getLocalPilotedTank(mc);
        if (tank == null) {
            return;
        }

        // Suppress vanilla 420-HP horse-heart spam while riding the Main Battle Tank
        if (VanillaGuiLayers.VEHICLE_HEALTH.equals(event.getName())) {
            event.setCanceled(true);
            return;
        }

        if (!VanillaGuiLayers.CROSSHAIR.equals(event.getName())) {
            return;
        }
        if (mc.options.hideGui || mc.screen != null || mc.player == null || mc.player.isSpectator()) {
            return;
        }

        event.setCanceled(true);

        GuiGraphics gui = event.getGuiGraphics();
        float partialTick = event.getPartialTick().getGameTimeDeltaPartialTick(false);
        int w = gui.guiWidth();
        int h = gui.guiHeight();
        int cx = w / 2;
        int cy = h / 2;

        float opticZoom = TankClientController.getInterpolatedOpticZoom(partialTick);
        if (opticZoom > 0.18F) {
            renderGunnerOpticOverlay(gui, mc, tank, w, h, cx, cy, opticZoom);
        }

        if (!mc.getDebugOverlay().showDebugScreen()) {
            renderCenterCameraCrosshair(gui, mc, tank, cx, cy, opticZoom);
            renderRealBarrelReticle(gui, mc, tank, w, h, cx, cy, partialTick);
        }

        renderTopRightTacticalPanel(gui, mc, tank, w, h, partialTick);
    }

    private static void renderGunnerOpticOverlay(
            GuiGraphics gui,
            Minecraft mc,
            MainBattleTankEntity tank,
            int w,
            int h,
            int cx,
            int cy,
            float opticZoom
    ) {
        float alpha = Mth.clamp((opticZoom - 0.18F) / 0.65F, 0.0F, 1.0F);
        alpha = alpha * alpha * (3.0F - 2.0F * alpha);
        if (alpha <= 0.02F) {
            return;
        }

        // Stepped tactical steel aperture vignette along edges (wide clear field of view inside)
        int edgeA = Math.round(alpha * 165.0F);
        int innerA = Math.round(alpha * 72.0F);
        int edgeCol = (edgeA << 24) | 0x050B09;
        int innerCol = (innerA << 24) | 0x050B09;
        int barH = Math.max(18, h / 11);
        int barW = Math.max(24, w / 10);
        gui.fill(0, 0, w, barH, edgeCol);
        gui.fill(0, h - barH, w, h, edgeCol);
        gui.fill(0, barH, barW, h - barH, edgeCol);
        gui.fill(w - barW, barH, w, h - barH, edgeCol);

        int pad = 12;
        gui.fill(barW, barH, w - barW, barH + pad, innerCol);
        gui.fill(barW, h - barH - pad, w - barW, h - barH, innerCol);
        gui.fill(barW, barH + pad, barW + pad, h - barH - pad, innerCol);
        gui.fill(w - barW - pad, barH + pad, w - barW, h - barH - pad, innerCol);

        // Crisp tactical green/gold corner brackets & mil-dot stadia lines
        int lineA = Math.round(alpha * 185.0F);
        int lineRgb = tank.isInSiegeMode() ? 0xFFC145 : 0x34FFB9;
        int lineCol = (lineA << 24) | lineRgb;
        int faintCol = (Math.round(alpha * 105.0F) << 24) | lineRgb;

        int boxLeft = barW + 14;
        int boxRight = w - barW - 14;
        int boxTop = barH + 14;
        int boxBot = h - barH - 14;
        int corner = 18;
        // Top-left
        gui.fill(boxLeft, boxTop, boxLeft + corner, boxTop + 1, lineCol);
        gui.fill(boxLeft, boxTop, boxLeft + 1, boxTop + corner, lineCol);
        // Top-right
        gui.fill(boxRight - corner, boxTop, boxRight, boxTop + 1, lineCol);
        gui.fill(boxRight - 1, boxTop, boxRight, boxTop + corner, lineCol);
        // Bottom-left
        gui.fill(boxLeft, boxBot - 1, boxLeft + corner, boxBot, lineCol);
        gui.fill(boxLeft, boxBot - corner, boxLeft + 1, boxBot, lineCol);
        // Bottom-right
        gui.fill(boxRight - corner, boxBot - 1, boxRight, boxBot, lineCol);
        gui.fill(boxRight - 1, boxBot - corner, boxRight, boxBot, lineCol);

        // Horizontal windage stadia & vertical ballistic drop ticks
        int spanX = Math.min(110, (boxRight - boxLeft) / 3);
        int spanY = Math.min(72, (boxBot - boxTop) / 3);
        gui.fill(cx - spanX, cy, cx - 12, cy + 1, faintCol);
        gui.fill(cx + 13, cy, cx + spanX + 1, cy + 1, faintCol);
        gui.fill(cx, cy + 13, cx + 1, cy + spanY + 1, faintCol);

        for (int dx = 28; dx <= spanX - 8; dx += 24) {
            gui.fill(cx - dx, cy - 3, cx - dx + 1, cy + 4, lineCol);
            gui.fill(cx + dx, cy - 3, cx + dx + 1, cy + 4, lineCol);
        }
        for (int dy = 22; dy <= spanY - 4; dy += 16) {
            int tickHalf = dy == 22 ? 6 : 4;
            gui.fill(cx - tickHalf, cy + dy, cx + tickHalf + 1, cy + dy + 1, lineCol);
        }

        if (alpha > 0.55F) {
            Component opticTitle = Component.translatable(
                    tank.isInSiegeMode()
                            ? "hud.villagerwarfare.mbt.optic_siege"
                            : "hud.villagerwarfare.mbt.optic_tank"
            );
            gui.drawString(mc.font, opticTitle, boxLeft + 6, boxTop + 5, lineCol, true);
        }
    }

    private static void renderCenterCameraCrosshair(
            GuiGraphics gui,
            Minecraft mc,
            MainBattleTankEntity tank,
            int cx,
            int cy,
            float opticZoom
    ) {
        int shadow = 0xAA070C10;
        int main = opticZoom > 0.45F
                ? (tank.isInSiegeMode() ? COL_SIEGE_GOLD : COL_READY)
                : COL_WHITE;

        // Crisp 4-arm target designator with center micro-dot
        int gap = 4;
        int arm = 7;
        // Left & right arms
        gui.fill(cx - gap - arm - 1, cy - 1, cx - gap + 1, cy + 2, shadow);
        gui.fill(cx + gap, cy - 1, cx + gap + arm + 2, cy + 2, shadow);
        gui.fill(cx - gap - arm, cy, cx - gap, cy + 1, main);
        gui.fill(cx + gap + 1, cy, cx + gap + arm + 1, cy + 1, main);
        // Top & bottom arms
        gui.fill(cx - 1, cy - gap - arm - 1, cx + 2, cy - gap + 1, shadow);
        gui.fill(cx - 1, cy + gap, cx + 2, cy + gap + arm + 2, shadow);
        gui.fill(cx, cy - gap - arm, cx + 1, cy - gap, main);
        gui.fill(cx, cy + gap + 1, cx + 1, cy + gap + arm + 1, main);
        // Center dot
        gui.fill(cx, cy, cx + 1, cy + 1, main);

        // Live laser rangefinder readout tucked neatly below-right
        int rangeM = TankClientController.getMeasuredRangeMeters();
        String maxLabel = tank.isInSiegeMode() ? ">120m" : ">96m";
        String rangeStr = rangeM > 0 ? (rangeM + "m") : maxLabel;
        gui.drawString(mc.font, rangeStr, cx + 12, cy + 9, 0xCCCAE8DC, true);
    }

    private static void renderRealBarrelReticle(
            GuiGraphics gui,
            Minecraft mc,
            MainBattleTankEntity tank,
            int w,
            int h,
            int cx,
            int cy,
            float partialTick
    ) {
        if (mc.level == null) {
            return;
        }
        byte state = tank.getDeployState();
        boolean transitioning = state == MainBattleTankEntity.STATE_DEPLOYING
                || state == MainBattleTankEntity.STATE_UNDEPLOYING;

        // Trace the real ballistic trajectory from the synced rendered barrel (AGENTS.md §1)
        Vec3 pivot = tank.getInterpolatedGunPivotWorld(partialTick);
        Vec3 barrelDir = tank.getInterpolatedBarrelDirection(partialTick);
        double barrelLen = tank.getActiveBarrelLength();
        ShellStats stats = tank.getActiveShellStats();
        Vec3 predictedPoint = simulateBallisticPoint(
                mc,
                pivot.add(barrelDir.scale(barrelLen)),
                barrelDir,
                stats,
                TankClientController.getMeasuredRangeBlocks()
        );

        float[] screen = TankClientController.projectWorldToGui(predictedPoint, w, h);
        if (screen == null) {
            return;
        }

        int margin = 16;
        boolean clamped = screen[0] < margin || screen[0] > w - margin || screen[1] < margin || screen[1] > h - margin;
        int bx = Math.round(Mth.clamp(screen[0], margin, w - margin));
        int by = Math.round(Mth.clamp(screen[1], margin, h - margin));

        float reload = tank.getReloadProgress();
        float errPx = Mth.sqrt((bx - cx) * (bx - cx) + (by - cy) * (by - cy));
        boolean lockedOn = !transitioning && !clamped && errPx <= 11.0F;
        boolean ready = !transitioning && reload >= 0.99F;

        int ringCol;
        if (transitioning) {
            ringCol = COL_MUTED;
        } else if (ready && lockedOn) {
            ringCol = tank.isInSiegeMode() ? COL_SIEGE_GOLD : COL_READY;
        } else {
            ringCol = COL_AMBER;
        }

        int radius = tank.isInSiegeMode() ? 11 : 8;
        drawReticleRing(gui, bx, by, radius, ringCol);
        // Center barrel pip
        gui.fill(bx - 1, by - 1, bx + 2, by + 2, 0xAA081012);
        gui.fill(bx, by, bx + 1, by + 1, ringCol);

        // Micro reload bar directly beneath the barrel reticle so pilot eyes never leave target
        if (!transitioning && reload < 0.99F) {
            int barW = 20;
            int rx = bx - barW / 2;
            int ry = by + radius + 4;
            gui.fill(rx - 1, ry - 1, rx + barW + 1, ry + 3, 0xAA070C10);
            int fillW = Math.round(barW * reload);
            if (fillW > 0) {
                gui.fill(rx, ry, rx + fillW, ry + 2, COL_AMBER);
            }
        }
    }

    private static Vec3 simulateBallisticPoint(
            Minecraft mc,
            Vec3 muzzle,
            Vec3 barrelDir,
            ShellStats stats,
            double targetRangeBlocks
    ) {
        Vec3 pos = muzzle;
        Vec3 vel = barrelDir.normalize().scale(stats.speedOrRange());
        double maxDist = Mth.clamp(targetRangeBlocks, 6.0D, 120.0D);
        double traveled = 0.0D;

        for (int step = 0; step < 48; step++) {
            Vec3 next = pos.add(vel);
            double stepDist = pos.distanceTo(next);
            if (traveled + stepDist >= maxDist) {
                double frac = stepDist > 1.0E-4D ? (maxDist - traveled) / stepDist : 0.0D;
                Vec3 endAtRange = pos.lerp(next, Mth.clamp(frac, 0.0D, 1.0D));
                BlockHitResult clip = mc.level.clip(new ClipContext(
                        pos, endAtRange, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, CollisionContext.empty()
                ));
                return clip.getType() != HitResult.Type.MISS ? clip.getLocation() : endAtRange;
            }
            BlockHitResult clip = mc.level.clip(new ClipContext(
                    pos, next, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, CollisionContext.empty()
            ));
            if (clip.getType() != HitResult.Type.MISS) {
                return clip.getLocation();
            }
            traveled += stepDist;
            pos = next;
            vel = new Vec3(
                    vel.x * stats.drag(),
                    vel.y * stats.drag() - stats.gravity(),
                    vel.z * stats.drag()
            );
        }
        return pos;
    }

    private static void drawReticleRing(GuiGraphics gui, int cx, int cy, int r, int color) {
        int shadow = 0x88060B0E;
        int segs = 16;
        int prevX = cx + r;
        int prevY = cy;
        for (int i = 1; i <= segs; i++) {
            double ang = (Math.PI * 2.0D * i) / segs;
            int nx = cx + (int) Math.round(Math.cos(ang) * r);
            int ny = cy + (int) Math.round(Math.sin(ang) * r);
            // Leave tiny crisp 4-quadrant gaps like a real fire-control reticle
            if (i % 4 != 0) {
                drawPixelLine(gui, prevX + 1, prevY + 1, nx + 1, ny + 1, shadow);
                drawPixelLine(gui, prevX, prevY, nx, ny, color);
            }
            prevX = nx;
            prevY = ny;
        }
    }

    private static void renderTopRightTacticalPanel(
            GuiGraphics gui,
            Minecraft mc,
            MainBattleTankEntity tank,
            int w,
            int h,
            float partialTick
    ) {
        int margin = 8;
        int panelW = 224;
        int panelH = 44;
        int px = Math.max(margin, w - panelW - margin);
        int py = margin;

        // Compact dark military glass backing
        gui.fill(px, py, px + panelW, py + panelH, COL_BG_DARK);
        gui.renderOutline(px, py, panelW, panelH, COL_BORDER);

        // Left: 38x38 Mini Top-Down Hull-vs-Turret Orientation Compass
        int compX = px + 3;
        int compY = py + 3;
        int compSize = 38;
        renderHullCompass(gui, mc, tank, compX, compY, compSize, partialTick);

        // Right: Telemetry bars
        int infoX = compX + compSize + 6;
        int infoW = panelW - (compSize + 13);

        // Row 1: Mode & deploy badge
        byte state = tank.getDeployState();
        Component modeText;
        int modeCol;
        if (state == MainBattleTankEntity.STATE_SIEGE) {
            modeText = Component.translatable("hud.villagerwarfare.mbt.mode_siege");
            modeCol = COL_SIEGE_GOLD;
        } else if (state == MainBattleTankEntity.STATE_DEPLOYING) {
            int pct = Math.round(tank.getDeployProgress() * 100.0F);
            modeText = Component.translatable("hud.villagerwarfare.mbt.mode_deploying", pct);
            modeCol = COL_AMBER;
        } else if (state == MainBattleTankEntity.STATE_UNDEPLOYING) {
            int pct = Math.round((1.0F - tank.getDeployProgress()) * 100.0F);
            modeText = Component.translatable("hud.villagerwarfare.mbt.mode_undeploying", pct);
            modeCol = 0xFF6CD6FF;
        } else {
            modeText = Component.translatable("hud.villagerwarfare.mbt.mode_tank");
            modeCol = COL_READY;
        }
        gui.drawString(mc.font, modeText, infoX, py + 4, modeCol, true);

        // Row 2: Hull Armor HP Bar
        float hp = Math.max(0.0F, tank.getHealth());
        float maxHp = Math.max(1.0F, tank.getMaxHealth());
        float hpFrac = Mth.clamp(hp / maxHp, 0.0F, 1.0F);
        int hpBarY = py + 16;
        int hpBarH = 7;
        gui.fill(infoX, hpBarY, infoX + infoW, hpBarY + hpBarH, 0xCC11191E);
        int hpFill = Math.round(infoW * hpFrac);
        int hpCol = hpFrac <= 0.30F ? COL_DANGER : (hpFrac <= 0.60F ? COL_AMBER : COL_READY);
        if (hpFill > 0) {
            gui.fill(infoX, hpBarY, infoX + hpFill, hpBarY + hpBarH, hpCol);
        }
        gui.renderOutline(infoX, hpBarY, infoW, hpBarH, 0x99354952);
        String hpLabel = Math.round(hp) + " / " + Math.round(maxHp);
        gui.drawString(mc.font, hpLabel, infoX + infoW - mc.font.width(hpLabel) - 2, hpBarY - 1, COL_WHITE, true);

        // Row 3: Main Cannon Reload / Deploy Progress Bar
        int relBarY = py + 28;
        int relBarH = 7;
        gui.fill(infoX, relBarY, infoX + infoW, relBarY + relBarH, 0xCC11191E);
        boolean transitioning = state == MainBattleTankEntity.STATE_DEPLOYING
                || state == MainBattleTankEntity.STATE_UNDEPLOYING;
        float barFrac;
        int barCol;
        Component barLabel;
        if (transitioning) {
            barFrac = state == MainBattleTankEntity.STATE_DEPLOYING
                    ? tank.getDeployProgress()
                    : (1.0F - tank.getDeployProgress());
            barCol = COL_AMBER;
            barLabel = Component.translatable("hud.villagerwarfare.mbt.weapon_locked");
        } else {
            barFrac = tank.getReloadProgress();
            boolean ready = barFrac >= 0.99F;
            barCol = ready ? (tank.isInSiegeMode() ? COL_SIEGE_GOLD : COL_READY) : COL_AMBER;
            barLabel = ready
                    ? Component.translatable("hud.villagerwarfare.mbt.weapon_ready")
                    : Component.translatable("hud.villagerwarfare.mbt.weapon_reloading", Math.round(barFrac * 100.0F));
        }
        int relFill = Math.round(infoW * Mth.clamp(barFrac, 0.0F, 1.0F));
        if (relFill > 0) {
            gui.fill(infoX, relBarY, infoX + relFill, relBarY + relBarH, barCol);
        }
        gui.renderOutline(infoX, relBarY, infoW, relBarH, 0x99354952);
        gui.drawString(mc.font, barLabel, infoX + 3, relBarY - 1, COL_WHITE, true);

        // Compact single-line control hint right-aligned directly beneath the top-right panel
        Component deployKey = TankClientController.VEHICLE_DEPLOY_KEY.getTranslatedKeyMessage();
        Component dismountKey = mc.options.keyShift.getTranslatedKeyMessage();
        Component hints = Component.translatable("hud.villagerwarfare.mbt.controls_hint", deployKey, dismountKey);
        int hintW = mc.font.width(hints);
        int hintPadX = 4;
        int hintBoxW = hintW + hintPadX * 2;
        int hintX = Math.max(margin, w - margin - hintBoxW);
        int hintY = py + panelH + 3;
        gui.fill(hintX, hintY - 1, hintX + hintBoxW, hintY + 10, 0x990C1216);
        gui.drawString(mc.font, hints, hintX + hintPadX, hintY, 0xCCBFD3CE, true);
    }

    /**
     * Draws a top-down tactical compass oriented to the pilot's camera look direction (UP = forward look).
     * Shows the tank hull rectangle with bright frontal glacis arc (for ±45° armor angling) and live turret barrel.
     */
    private static void renderHullCompass(
            GuiGraphics gui,
            Minecraft mc,
            MainBattleTankEntity tank,
            int x,
            int y,
            int size,
            float partialTick
    ) {
        gui.fill(x, y, x + size, y + size, 0xCC091014);
        gui.renderOutline(x, y, size, size, 0xAA3A5660);

        int cx = x + size / 2;
        int cy = y + size / 2;

        // Tiny reference tick at top (camera look direction)
        gui.fill(cx, y + 2, cx + 1, y + 5, 0x99E8F5F0);

        Camera cam = mc.gameRenderer.getMainCamera();
        float camYaw = cam.isInitialized() ? cam.getYRot() : (mc.player != null ? mc.player.getYRot() : 0.0F);
        float hullYaw = Mth.rotLerp(partialTick, tank.yBodyRotO, tank.yBodyRot);
        float turretWorldYaw = tank.getSyncedBodyYaw() + tank.getInterpolatedTurretRelYaw(partialTick);

        // Relative angles: 0 deg = UP on compass; +angle = clockwise right
        float hullRelRad = Mth.wrapDegrees(hullYaw - camYaw) * Mth.DEG_TO_RAD;
        float turretRelRad = Mth.wrapDegrees(turretWorldYaw - camYaw) * Mth.DEG_TO_RAD;

        // Rotated tank hull rectangle (half-width 6 px, half-length 10 px)
        double cosH = Math.cos(hullRelRad);
        double sinH = Math.sin(hullRelRad);
        double hw = 6.0D;
        double hl = 9.5D;
        int flX = cx + (int) Math.round(-hw * cosH + hl * sinH);
        int flY = cy + (int) Math.round(-hw * sinH - hl * cosH);
        int frX = cx + (int) Math.round(hw * cosH + hl * sinH);
        int frY = cy + (int) Math.round(hw * sinH - hl * cosH);
        int rlX = cx + (int) Math.round(-hw * cosH - hl * sinH);
        int rlY = cy + (int) Math.round(-hw * sinH + hl * cosH);
        int rrX = cx + (int) Math.round(hw * cosH - hl * sinH);
        int rrY = cy + (int) Math.round(hw * sinH + hl * cosH);

        int hullCol = 0xFF4C8E75;
        int frontGlacisCol = 0xFF4CF5FF;
        // Side & rear walls
        drawPixelLine(gui, flX, flY, rlX, rlY, hullCol);
        drawPixelLine(gui, frX, frY, rrX, rrY, hullCol);
        drawPixelLine(gui, rlX, rlY, rrX, rrY, 0xFF6B7B76);
        // Bright cyan frontal glacis armor bar (2 px thick emphasis)
        drawPixelLine(gui, flX, flY, frX, frY, frontGlacisCol);
        int fl2X = cx + (int) Math.round(-hw * cosH + (hl - 1.2D) * sinH);
        int fl2Y = cy + (int) Math.round(-hw * sinH - (hl - 1.2D) * cosH);
        int fr2X = cx + (int) Math.round(hw * cosH + (hl - 1.2D) * sinH);
        int fr2Y = cy + (int) Math.round(hw * sinH - (hl - 1.2D) * cosH);
        drawPixelLine(gui, fl2X, fl2Y, fr2X, fr2Y, frontGlacisCol);

        // Live turret barrel vector & turret core box
        int barrelLenPx = tank.isInSiegeMode() ? 15 : 13;
        int tipX = cx + (int) Math.round(Math.sin(turretRelRad) * barrelLenPx);
        int tipY = cy - (int) Math.round(Math.cos(turretRelRad) * barrelLenPx);
        int turretCol = tank.isInSiegeMode() ? COL_SIEGE_GOLD : COL_READY;
        drawPixelLine(gui, cx, cy, tipX, tipY, turretCol);
        gui.fill(cx - 2, cy - 2, cx + 3, cy + 3, turretCol);
    }

    private static void drawPixelLine(GuiGraphics gui, int x0, int y0, int x1, int y1, int color) {
        int dx = Math.abs(x1 - x0);
        int dy = Math.abs(y1 - y0);
        int steps = Math.max(dx, dy);
        if (steps == 0) {
            gui.fill(x0, y0, x0 + 1, y0 + 1, color);
            return;
        }
        for (int i = 0; i <= steps; i++) {
            int px = x0 + Math.round((x1 - x0) * (i / (float) steps));
            int py = y0 + Math.round((y1 - y0) * (i / (float) steps));
            gui.fill(px, py, px + 1, py + 1, color);
        }
    }

    private TankHudOverlay() {
    }
}
