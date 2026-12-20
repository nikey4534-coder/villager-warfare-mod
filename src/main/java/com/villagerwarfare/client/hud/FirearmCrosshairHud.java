package com.villagerwarfare.client.hud;

import com.mojang.blaze3d.systems.RenderSystem;
import com.villagerwarfare.VillagerWarfareMod;
import com.villagerwarfare.client.input.ClientInputHandler;
import com.villagerwarfare.client.input.TankClientController;
import com.villagerwarfare.entity.mech.AbstractModularMechEntity;
import com.villagerwarfare.item.AssaultRifleItem;
import com.villagerwarfare.item.IFirearmItem;
import com.villagerwarfare.item.attachment.OpticStyle;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.tags.TagKey;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.client.event.RenderGuiLayerEvent;
import net.neoforged.neoforge.client.gui.VanillaGuiLayers;

/**
 * Replaces the vanilla crosshair with a single crisp green dot during hip-fire,
 * and transitions into a full Delta Force-style optical scope overlay when aiming down sights.
 */
public final class FirearmCrosshairHud {
    public static final TagKey<Item> FIREARMS_TAG = TagKey.create(Registries.ITEM, VillagerWarfareMod.id("firearms"));

    private static final int HALO_COLOR = 0x99061409;
    private static final int DOT_COLOR = 0xFF39FF6E;

    public static boolean isFirearm(ItemStack stack) {
        return !stack.isEmpty()
                && (stack.getItem() instanceof IFirearmItem
                || stack.getItem() instanceof AssaultRifleItem
                || stack.is(FIREARMS_TAG));
    }

    public static boolean isHoldingFirearm(Player player) {
        return isFirearm(player.getMainHandItem()) || isFirearm(player.getOffhandItem());
    }

    public static void onRenderGuiLayerPre(RenderGuiLayerEvent.Pre event) {
        if (!VanillaGuiLayers.CROSSHAIR.equals(event.getName())) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null
                || mc.options.hideGui
                || mc.screen != null
                || mc.player.isSpectator()
                || TankClientController.isLocalPlayerPilotingTank(mc)
                || !mc.options.getCameraType().isFirstPerson()
                || mc.getDebugOverlay().showDebugScreen()) {
            return;
        }
        if (!isHoldingFirearm(mc.player)) {
            return;
        }

        event.setCanceled(true);

        GuiGraphics gui = event.getGuiGraphics();
        float partialTick = event.getPartialTick().getGameTimeDeltaPartialTick(false);
        float ads = ClientInputHandler.getInterpolatedAdsProgress(partialTick);
        OpticStyle optic = ClientInputHandler.getActiveOptic();

        if (optic != null && ads > 0.44F) {
            renderScopeView(gui, mc, optic, ads, partialTick);
        }

        if (optic == null || ads < 0.56F) {
            float dotFade = optic == null ? 1.0F : 1.0F - Mth.clamp((ads - 0.10F) / 0.46F, 0.0F, 1.0F);
            if (dotFade > 0.02F) {
                int haloA = Math.round(0x99 * dotFade);
                int dotA = Math.round(0xFF * dotFade);
                int haloCol = (haloA << 24) | (HALO_COLOR & 0x00FFFFFF);
                int dotCol = (dotA << 24) | (DOT_COLOR & 0x00FFFFFF);
                int cx = gui.guiWidth() / 2;
                int cy = gui.guiHeight() / 2;
                gui.fill(cx - 2, cy - 1, cx + 2, cy + 1, haloCol);
                gui.fill(cx - 1, cy - 2, cx + 1, cy + 2, haloCol);
                gui.fill(cx - 1, cy - 1, cx + 1, cy + 1, dotCol);
            }
        }
        if (ads <= 0.35F) {
            renderMechPromptIfTarget(gui, mc);
        }
    }

    public static void onRenderGuiLayerPost(RenderGuiLayerEvent.Post event) {
        if (!VanillaGuiLayers.CROSSHAIR.equals(event.getName())) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null
                || mc.options.hideGui
                || mc.screen != null
                || mc.player.isSpectator()
                || TankClientController.isLocalPlayerPilotingTank(mc)
                || !mc.options.getCameraType().isFirstPerson()
                || mc.getDebugOverlay().showDebugScreen()) {
            return;
        }
        if (isHoldingFirearm(mc.player)) {
            return;
        }
        renderMechPromptIfTarget(event.getGuiGraphics(), mc);
    }

    private static void renderMechPromptIfTarget(GuiGraphics gui, Minecraft mc) {
        AbstractModularMechEntity mech = ClientInputHandler.getHoveredModifiableMech();
        if (mech == null || !mech.isAlive()) {
            return;
        }
        Component keyName = mc.options.keyInventory.getTranslatedKeyMessage();
        Component prompt = Component.translatable("hud.villagerwarfare.press_e_mod_mech", keyName);
        int cx = gui.guiWidth() / 2;
        int y = gui.guiHeight() / 2 + 16;
        int textW = mc.font.width(prompt);
        int padX = 5;
        gui.fill(cx - textW / 2 - padX, y - 2, cx + textW / 2 + padX, y + 10, 0xAA14181E);
        gui.renderOutline(cx - textW / 2 - padX, y - 2, textW + padX * 2, 12, 0xCC34FFB9);
        gui.drawCenteredString(mc.font, prompt, cx, y, 0xFF34FFB9);

        if (mech.isUnderModification()) {
            Component busy = Component.translatable("hud.villagerwarfare.mech_busy");
            gui.drawCenteredString(mc.font, busy, cx, y + 12, 0xFFFFAA44);
        }
    }

    private static void renderScopeView(GuiGraphics gui, Minecraft mc, OpticStyle optic, float ads, float partialTick) {
        int w = gui.guiWidth();
        int h = gui.guiHeight();
        float alphaRaw = optic.keeps3dGunInAds()
                ? Mth.clamp((ads - 0.48F) / 0.42F, 0.0F, 1.0F)
                : Mth.clamp((ads - 0.44F) / 0.36F, 0.0F, 1.0F);
        float alpha = alphaRaw * alphaRaw * (3.0F - 2.0F * alphaRaw);
        if (alpha <= 0.01F) {
            return;
        }
        float scaleConverge = optic.keeps3dGunInAds()
                ? 1.0F
                : Mth.lerp(alpha, 0.90F, 1.0F);
        int baseSize = (int) (Math.min(w, h) * optic.frameScale() * scaleConverge);
        int x0 = (w - baseSize) / 2;
        int y0 = (h - baseSize) / 2;
        int outerAlpha = optic.outerMaskAlpha();

        if (outerAlpha > 0) {
            int bgAlpha = Mth.clamp(Math.round(alpha * outerAlpha), 0, 255);
            int maskColor = bgAlpha << 24;
            int cTop = Mth.clamp(y0, 0, h);
            int cBot = Mth.clamp(y0 + baseSize, 0, h);
            int cLeft = Mth.clamp(x0, 0, w);
            int cRight = Mth.clamp(x0 + baseSize, 0, w);
            if (cTop > 0) {
                gui.fill(0, 0, w, cTop, maskColor);
            }
            if (cBot < h) {
                gui.fill(0, cBot, w, h, maskColor);
            }
            if (cLeft > 0 && cBot > cTop) {
                gui.fill(0, cTop, cLeft, cBot, maskColor);
            }
            if (cRight < w && cBot > cTop) {
                gui.fill(cRight, cTop, w, cBot, maskColor);
            }
        }

        // Flush RenderType.gui() fills BEFORE enabling GL_BLEND; setColor() triggers flushIfManaged()
        // which calls clearRenderState() and disables blending for raw innerBlit textures.
        gui.flush();
        RenderSystem.disableDepthTest();
        RenderSystem.depthMask(false);
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        mc.getTextureManager().getTexture(optic.scopeTexture()).setFilter(true, false);
        int texSize = optic.textureSize();
        RenderSystem.setShaderColor(1.0F, 1.0F, 1.0F, alpha);
        gui.blit(optic.scopeTexture(), x0, y0, baseSize, baseSize, 0.0F, 0.0F, texSize, texSize, texSize, texSize);
        RenderSystem.setShaderColor(1.0F, 1.0F, 1.0F, 1.0F);
        RenderSystem.disableBlend();
        RenderSystem.depthMask(true);
        RenderSystem.enableDepthTest();

        if (ads >= 0.78F) {
            int telX = optic.keeps3dGunInAds() ? (w - Math.round(Math.min(w, h) * 0.72F)) / 2 : x0;
            int telY = optic.keeps3dGunInAds() ? (h - Math.round(Math.min(w, h) * 0.72F)) / 2 : y0;
            int telSize = optic.keeps3dGunInAds() ? Math.round(Math.min(w, h) * 0.72F) : baseSize;
            renderScopeTelemetry(gui, mc, optic, telX, telY, telSize);
        }
    }

    private static void renderScopeTelemetry(GuiGraphics gui, Minecraft mc, OpticStyle optic, int x0, int y0, int size) {
        int range = ClientInputHandler.getMeasuredRangeMeters();
        String rangeText = range > 0 ? range + "m" : ">180m";
        Component leftInfo = Component.literal(optic.zoomLabel() + "  |  " + rangeText);
        int textY = y0 + size - 16;
        int leftX = Math.max(8, x0 + 14);
        gui.drawString(mc.font, leftInfo, leftX, textY, 0xCC39FF88, true);

        ItemStack mainHand = mc.player.getMainHandItem();
        if (mainHand.getItem() instanceof AssaultRifleItem) {
            int ammo = AssaultRifleItem.getAmmo(mainHand);
            int maxMag = AssaultRifleItem.getMagazineSize(mainHand);
            String ammoStr = ammo + " / " + maxMag;
            int rightX = Math.min(gui.guiWidth() - 8, x0 + size - 14) - mc.font.width(ammoStr);
            int ammoCol = ammo == 0 ? 0xFFFF5555 : (ammo <= Math.max(5, maxMag / 5) ? 0xFFFFCC44 : 0xCCE6F4EE);
            gui.drawString(mc.font, ammoStr, rightX, textY, ammoCol, true);
        }

        if (optic.swayAmplitudeDeg() > 0.0F) {
            int cx = gui.guiWidth() / 2;
            int barW = 56;
            int barX = cx - barW / 2;
            int barY = Math.min(gui.guiHeight() - 18, y0 + size - 12);

            float stamina = ClientInputHandler.getBreathStamina();
            boolean holding = ClientInputHandler.isHoldingBreath();
            boolean exhausted = ClientInputHandler.isBreathExhausted();

            Component label = exhausted
                    ? Component.translatable("hud.villagerwarfare.scope_breath_recover")
                    : (holding
                            ? Component.translatable("hud.villagerwarfare.scope_breath_steady")
                            : Component.translatable("hud.villagerwarfare.scope_breath_hold"));
            int labelCol = exhausted ? 0xFFFF6655 : (holding ? 0xFF39FF88 : 0xFFAEC4BA);
            gui.drawCenteredString(mc.font, label, cx, barY - 11, labelCol);

            gui.fill(barX - 1, barY - 1, barX + barW + 1, barY + 3, 0xAA08100C);
            int fillW = Math.round(barW * stamina);
            int barCol = exhausted ? 0xFFFF5544 : (holding ? 0xFF39FF88 : 0xFF6CD6A4);
            if (fillW > 0) {
                gui.fill(barX, barY, barX + fillW, barY + 2, barCol);
            }
        }
    }

    private FirearmCrosshairHud() {
    }
}
