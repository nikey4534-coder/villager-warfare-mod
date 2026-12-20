package com.villagerwarfare.client.input;

import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import com.villagerwarfare.client.screen.MechModScreen;
import com.villagerwarfare.client.screen.WeaponModScreen;
import com.villagerwarfare.combat.RaycastHelper;
import com.villagerwarfare.entity.mech.AbstractModularMechEntity;
import com.villagerwarfare.item.BallisticRiotShieldItem;
import com.villagerwarfare.item.IFirearmItem;
import com.villagerwarfare.item.IModifiableWeapon;
import com.villagerwarfare.item.attachment.OpticStyle;
import com.villagerwarfare.network.C2SOpenMechModPayload;
import com.villagerwarfare.network.C2SOpenWeaponModPayload;
import com.villagerwarfare.network.C2SReloadWeaponPayload;
import com.villagerwarfare.network.C2SShieldBashPayload;
import com.villagerwarfare.network.C2SWeaponTriggerPayload;
import net.minecraft.ChatFormatting;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.player.Input;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.CalculatePlayerTurnEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.ComputeFovModifierEvent;
import net.neoforged.neoforge.client.event.InputEvent;
import net.neoforged.neoforge.client.event.MovementInputUpdateEvent;
import net.neoforged.neoforge.client.event.RegisterKeyMappingsEvent;
import net.neoforged.neoforge.client.event.RenderFrameEvent;
import net.neoforged.neoforge.client.event.RenderHandEvent;
import net.neoforged.neoforge.client.event.ScreenEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import org.jetbrains.annotations.Nullable;
import org.lwjgl.glfw.GLFW;

/**
 * Registers firearm keybindings, intercepts Left/Right-Click while wielding an {@link IFirearmItem},
 * enforces the optic-required ADS lock, drives smooth scope FOV & sensitivity scaling,
 * stabilizes the 3D weapon & optical scope with zero ADS sway/bob, caps ADS movement speed to crouch speed,
 * hides first-person weapon hands when zoomed in, and measures live laser rangefinder distance.
 */
public final class ClientInputHandler {
    public static final KeyMapping RELOAD_KEY = new KeyMapping(
            "key.villagerwarfare.reload",
            InputConstants.Type.KEYSYM,
            GLFW.GLFW_KEY_R,
            "key.categories.villagerwarfare"
    );

    public static final KeyMapping SHIELD_BASH_KEY = new KeyMapping(
            "key.villagerwarfare.shield_bash",
            InputConstants.Type.KEYSYM,
            GLFW.GLFW_KEY_V,
            "key.categories.villagerwarfare"
    );

    private static boolean lastSentFiring = false;
    private static boolean lastSentAiming = false;
    private static boolean queuedAttackTap = false;

    private static float prevAdsProgress = 0.0F;
    private static float adsProgress = 0.0F;
    private static boolean wasAiming = false;
    @Nullable
    private static OpticStyle activeOptic = null;
    private static long lastNoOpticHintTick = -100L;
    private static float prevScopeRecoilKick = 0.0F;
    private static float scopeRecoilKick = 0.0F;

    private static float breathStamina = 1.0F;
    private static boolean breathExhausted = false;
    private static boolean holdingBreath = false;
    private static int measuredRangeMeters = -1;
    @Nullable
    private static AbstractModularMechEntity hoveredModifiableMech = null;

    public static void onRegisterKeyMappings(RegisterKeyMappingsEvent event) {
        event.register(RELOAD_KEY);
        event.register(SHIELD_BASH_KEY);
    }

    public static float getInterpolatedAdsProgress(float partialTick) {
        return Mth.lerp(partialTick, prevAdsProgress, adsProgress);
    }

    @Nullable
    public static OpticStyle getActiveOptic() {
        return activeOptic;
    }

    public static float getScopeRecoilKick() {
        return scopeRecoilKick;
    }

    public static float getInterpolatedScopeRecoil(float partialTick) {
        return Mth.lerp(partialTick, prevScopeRecoilKick, scopeRecoilKick);
    }

    public static float getBreathStamina() {
        return breathStamina;
    }

    public static boolean isBreathExhausted() {
        return breathExhausted;
    }

    public static boolean isHoldingBreath() {
        return holdingBreath;
    }

    public static int getMeasuredRangeMeters() {
        return measuredRangeMeters;
    }

    @Nullable
    public static AbstractModularMechEntity getHoveredModifiableMech() {
        return hoveredModifiableMech;
    }

    @Nullable
    public static AbstractModularMechEntity findCrosshairTargetMech(Minecraft mc, double maxDistance) {
        if (mc.player == null || mc.level == null) {
            return null;
        }
        Vec3 eye = mc.player.getEyePosition();
        Vec3 look = mc.player.getViewVector(1.0F);
        Vec3 end = eye.add(look.scale(maxDistance));
        RaycastHelper.RayHitResult hit = RaycastHelper.raycastStep(
                mc.level,
                eye,
                end,
                candidate -> candidate != mc.player && candidate.isAlive() && !candidate.isSpectator() && candidate.isPickable(),
                null,
                0.15D
        );
        if (hit.kind() == RaycastHelper.HitKind.ENTITY
                && hit.rootEntity() instanceof AbstractModularMechEntity mech
                && mech.isAlive()
                && mech.canBeModifiedBy(mc.player)) {
            return mech;
        }
        return null;
    }

    public static void onClientTickPre(ClientTickEvent.Pre event) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null || mc.screen != null || mc.player.isSpectator()
                || TankClientController.isLocalPlayerPilotingTank(mc)) {
            hoveredModifiableMech = null;
            return;
        }
        hoveredModifiableMech = findCrosshairTargetMech(mc, 6.0D);
        if (hoveredModifiableMech != null) {
            boolean openRequested = false;
            while (mc.options.keyInventory.consumeClick()) {
                openRequested = true;
            }
            if (openRequested) {
                PacketDistributor.sendToServer(new C2SOpenMechModPayload(hoveredModifiableMech.getId()));
            }
        }
    }

    public static void onInteractionKeyTriggered(InputEvent.InteractionKeyMappingTriggered event) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.screen != null || mc.player.isSpectator()
                || TankClientController.isLocalPlayerPilotingTank(mc)) {
            return;
        }
        ItemStack mainHand = mc.player.getMainHandItem();
        if (!(mainHand.getItem() instanceof IFirearmItem firearm)) {
            return;
        }
        if (event.isAttack()) {
            event.setCanceled(true);
            event.setSwingHand(false);
            queuedAttackTap = true;
        } else if (event.isUseItem()) {
            event.setCanceled(true);
            event.setSwingHand(false);
            if (!firearm.hasOptic(mainHand) && mc.level != null) {
                long now = mc.level.getGameTime();
                if (now - lastNoOpticHintTick >= 25L) {
                    lastNoOpticHintTick = now;
                    mc.player.displayClientMessage(
                            Component.translatable("message.villagerwarfare.no_optic_cannot_ads")
                                    .withStyle(ChatFormatting.YELLOW),
                            true
                    );
                    mc.player.playSound(SoundEvents.UI_BUTTON_CLICK.value(), 0.35F, 0.85F);
                }
            }
        }
    }

    public static void onClientTick(ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null) {
            resetClientAdsState();
            return;
        }
        if (TankClientController.isLocalPlayerPilotingTank(mc)) {
            if (lastSentFiring || lastSentAiming) {
                lastSentFiring = false;
                lastSentAiming = false;
                PacketDistributor.sendToServer(new C2SWeaponTriggerPayload(false, false));
            }
            resetClientAdsState();
            while (RELOAD_KEY.consumeClick()) {
                // ignore firearm reload while piloting tank
            }
            while (SHIELD_BASH_KEY.consumeClick()) {
                // ignore shield bash while piloting tank
            }
            return;
        }

        while (RELOAD_KEY.consumeClick()) {
            boolean holdingFirearm = mc.player.getMainHandItem().getItem() instanceof IFirearmItem
                    || mc.player.getOffhandItem().getItem() instanceof IFirearmItem;
            if (holdingFirearm) {
                PacketDistributor.sendToServer(C2SReloadWeaponPayload.INSTANCE);
            }
        }

        while (SHIELD_BASH_KEY.consumeClick()) {
            if (mc.screen == null && !mc.player.isSpectator()) {
                boolean holdingShield = mc.player.getMainHandItem().getItem() instanceof BallisticRiotShieldItem
                        || mc.player.getOffhandItem().getItem() instanceof BallisticRiotShieldItem;
                if (holdingShield) {
                    PacketDistributor.sendToServer(C2SShieldBashPayload.INSTANCE);
                }
            }
        }

        prevAdsProgress = adsProgress;
        prevScopeRecoilKick = 0.0F;
        scopeRecoilKick = 0.0F;

        ItemStack mainHand = mc.player.getMainHandItem();
        boolean active = mc.screen == null && !mc.player.isSpectator() && mainHand.getItem() instanceof IFirearmItem;
        IFirearmItem firearm = active ? (IFirearmItem) mainHand.getItem() : null;
        OpticStyle optic = firearm != null ? firearm.getInstalledOptic(mainHand) : null;

        boolean firing = active && (mc.options.keyAttack.isDown() || queuedAttackTap);
        queuedAttackTap = false;
        boolean aiming = active && optic != null && mc.options.keyUse.isDown()
                && firearm.canAimDownSights(mainHand, mc.level.getGameTime());

        if (aiming != wasAiming) {
            mc.player.playSound(SoundEvents.ARMOR_EQUIP_IRON.value(), 0.28F, aiming ? 1.55F : 1.20F);
            wasAiming = aiming;
        }

        OpticStyle motionOptic = optic != null ? optic : activeOptic;
        float adsInSpeed = motionOptic != null ? motionOptic.adsSpeed() : 0.22F;
        float adsOutSpeed = motionOptic != null ? Math.max(0.18F, motionOptic.adsSpeed() * 1.15F) : 0.24F;
        adsProgress = Mth.clamp(adsProgress + (aiming ? adsInSpeed : -adsOutSpeed), 0.0F, 1.0F);
        if (optic != null) {
            activeOptic = optic;
        } else if (adsProgress <= 0.001F) {
            activeOptic = null;
        }

        holdingBreath = false;
        breathStamina = 1.0F;
        breathExhausted = false;

        // Live laser rangefinder sampling while scoped
        if (adsProgress > 0.35F && optic != null) {
            if (mc.player.tickCount % 2 == 0) {
                Vec3 eye = mc.player.getEyePosition();
                Vec3 end = eye.add(mc.player.getLookAngle().normalize().scale(180.0D));
                RaycastHelper.RayHitResult hit = RaycastHelper.raycastStep(
                        mc.level,
                        eye,
                        end,
                        candidate -> RaycastHelper.canHit(mc.player, candidate),
                        null,
                        0.12D
                );
                measuredRangeMeters = hit.kind() == RaycastHelper.HitKind.MISS
                        ? -1
                        : Math.max(1, (int) Math.round(eye.distanceTo(hit.hitPos())));
            }
        } else {
            measuredRangeMeters = -1;
        }

        if (firing != lastSentFiring || aiming != lastSentAiming) {
            lastSentFiring = firing;
            lastSentAiming = aiming;
            PacketDistributor.sendToServer(new C2SWeaponTriggerPayload(firing, aiming));
        }

        if (firing && firearm != null) {
            firearm.onFirearmClientRecoilTick(mc.player, mainHand, aiming);
        }

        if (aiming || adsProgress > 0.05F) {
            if (mc.player.isSprinting()) {
                mc.player.setSprinting(false);
            }
        }
        stabilizeAdsViewAndHand(mc);
    }

    private static boolean isActivelyAimingNow(Minecraft mc) {
        if (mc.player == null || mc.level == null || mc.screen != null || mc.player.isSpectator()) {
            return false;
        }
        ItemStack mainHand = mc.player.getMainHandItem();
        if (!(mainHand.getItem() instanceof IFirearmItem firearm)) {
            return false;
        }
        return firearm.hasOptic(mainHand)
                && mc.options.keyUse.isDown()
                && firearm.canAimDownSights(mainHand, mc.level.getGameTime());
    }

    private static void stabilizeAdsViewAndHand(Minecraft mc) {
        if (mc.player == null) {
            return;
        }
        if (isActivelyAimingNow(mc) || adsProgress > 0.005F) {
            mc.player.oBob = 0.0F;
            mc.player.bob = 0.0F;
            mc.player.xBobO = mc.player.xRotO;
            mc.player.xBob = mc.player.getXRot();
            mc.player.yBobO = mc.player.yRotO;
            mc.player.yBob = mc.player.getYRot();
        }
    }

    public static void onRenderFramePre(RenderFrameEvent.Pre event) {
        stabilizeAdsViewAndHand(Minecraft.getInstance());
    }

    public static void onMovementInputUpdate(MovementInputUpdateEvent event) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || event.getEntity() != mc.player || TankClientController.isLocalPlayerPilotingTank(mc)) {
            return;
        }
        if (!isActivelyAimingNow(mc) && adsProgress <= 0.05F) {
            return;
        }
        float maxSneakImpulse = Mth.clamp((float) mc.player.getAttributeValue(Attributes.SNEAKING_SPEED), 0.0F, 1.0F);
        Input input = event.getInput();
        input.forwardImpulse = Mth.clamp(input.forwardImpulse, -maxSneakImpulse, maxSneakImpulse);
        input.leftImpulse = Mth.clamp(input.leftImpulse, -maxSneakImpulse, maxSneakImpulse);
        if (mc.player.isSprinting()) {
            mc.player.setSprinting(false);
        }
    }

    private static void resetClientAdsState() {
        lastSentFiring = false;
        lastSentAiming = false;
        queuedAttackTap = false;
        prevAdsProgress = 0.0F;
        adsProgress = 0.0F;
        wasAiming = false;
        activeOptic = null;
        prevScopeRecoilKick = 0.0F;
        scopeRecoilKick = 0.0F;
        breathStamina = 1.0F;
        breathExhausted = false;
        holdingBreath = false;
        measuredRangeMeters = -1;
    }

    public static void onComputeFovModifier(ComputeFovModifierEvent event) {
        if (adsProgress <= 0.001F || activeOptic == null
                || TankClientController.isLocalPlayerPilotingTank(Minecraft.getInstance())) {
            return;
        }
        ItemStack mainHand = event.getPlayer().getMainHandItem();
        if (mainHand.getItem() instanceof IFirearmItem firearm && firearm.hasOptic(mainHand)) {
            float t = Mth.clamp(adsProgress, 0.0F, 1.0F);
            float smooth = t * t * (3.0F - 2.0F * t);
            float base = event.getNewFovModifier();
            event.setNewFovModifier(Mth.lerp(smooth, base, base * firearm.getAdsFovMultiplier(mainHand)));
        }
    }

    public static void onCalculatePlayerTurn(CalculatePlayerTurnEvent event) {
        if (adsProgress <= 0.01F || activeOptic == null
                || TankClientController.isLocalPlayerPilotingTank(Minecraft.getInstance())) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || !(mc.player.getMainHandItem().getItem() instanceof IFirearmItem firearm)) {
            return;
        }
        if (!firearm.hasOptic(mc.player.getMainHandItem())) {
            return;
        }
        double scale = Mth.lerp(adsProgress, 1.0D, activeOptic.sensitivityScale());
        event.setMouseSensitivity(event.getMouseSensitivity() * scale);
    }

    public static void onRenderHand(RenderHandEvent event) {
        if (activeOptic == null) {
            return;
        }
        float t = getInterpolatedAdsProgress(event.getPartialTick());
        if (t <= 0.005F) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || !(mc.player.getMainHandItem().getItem() instanceof IFirearmItem firearm)) {
            return;
        }
        if (!firearm.hasOptic(mc.player.getMainHandItem())) {
            return;
        }
        float ease = t * t * (3.0F - 2.0F * t);
        if (event.getHand() == InteractionHand.OFF_HAND) {
            if (ease > 0.12F) {
                event.setCanceled(true);
            }
            return;
        }
        if (event.getHand() != InteractionHand.MAIN_HAND) {
            return;
        }
        if (!activeOptic.keeps3dGunInAds() && t >= 0.78F) {
            event.setCanceled(true);
            return;
        }

        // Align the 3D weapon cleanly along the camera optical axis straight through the mounted optic
        float armSign = mc.player.getMainArm() == HumanoidArm.RIGHT ? 1.0F : -1.0F;
        float pivX = armSign * 0.4975F;
        float pivY = -0.32F;
        float pivZ = -0.87625F;

        float tx = -pivX * ease;
        float ty = activeOptic.rifleAdsDy() * ease;
        float tz = activeOptic.rifleAdsDz() * ease;
        float rotYDeg = (5.0F * armSign) * ease;
        float rotXDeg = (-2.0F + activeOptic.rifleAdsPitchDeg()) * ease;

        PoseStack pose = event.getPoseStack();
        pose.translate(pivX + tx, pivY + ty, pivZ + tz);
        pose.mulPose(Axis.YP.rotationDegrees(rotYDeg));
        pose.mulPose(Axis.XP.rotationDegrees(rotXDeg));
        pose.translate(-pivX, -pivY, -pivZ);
    }

    public static void onScreenKeyPressedPre(ScreenEvent.KeyPressed.Pre event) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || !(event.getScreen() instanceof AbstractContainerScreen<?> containerScreen)) {
            return;
        }
        if (containerScreen instanceof WeaponModScreen || containerScreen instanceof MechModScreen) {
            return;
        }
        if (containerScreen.getFocused() instanceof EditBox box && box.canConsumeInput()) {
            return;
        }
        boolean isOpenModKey = event.getKeyCode() == GLFW.GLFW_KEY_E
                || mc.options.keyInventory.matches(event.getKeyCode(), event.getScanCode());
        if (!isOpenModKey) {
            return;
        }
        Slot hovered = containerScreen.getSlotUnderMouse();
        if (hovered == null || !hovered.hasItem() || hovered.container != mc.player.getInventory()) {
            return;
        }
        if (!(hovered.getItem().getItem() instanceof IModifiableWeapon)) {
            return;
        }
        int invSlot = hovered.getSlotIndex();
        if (invSlot < 0 || invSlot >= mc.player.getInventory().getContainerSize()) {
            return;
        }
        if (!(mc.player.getInventory().getItem(invSlot).getItem() instanceof IModifiableWeapon)) {
            return;
        }
        event.setCanceled(true);
        PacketDistributor.sendToServer(new C2SOpenWeaponModPayload(invSlot));
    }

    private ClientInputHandler() {
    }
}
