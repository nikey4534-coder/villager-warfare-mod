package com.villagerwarfare.client.input;

import com.mojang.blaze3d.platform.InputConstants;
import com.villagerwarfare.combat.RaycastHelper;
import com.villagerwarfare.entity.common.IFactionUnit;
import com.villagerwarfare.entity.vehicle.MainBattleTankEntity;
import com.villagerwarfare.network.C2STankControlPayload;
import com.villagerwarfare.network.C2SVehicleDeployTogglePayload;
import net.minecraft.client.Camera;
import net.minecraft.client.CameraType;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.Input;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.CalculateDetachedCameraDistanceEvent;
import net.neoforged.neoforge.client.event.CalculatePlayerTurnEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.ComputeFovModifierEvent;
import net.neoforged.neoforge.client.event.InputEvent;
import net.neoforged.neoforge.client.event.MovementInputUpdateEvent;
import net.neoforged.neoforge.client.event.RegisterKeyMappingsEvent;
import net.neoforged.neoforge.client.event.RenderHandEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import net.neoforged.neoforge.client.event.RenderPlayerEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.joml.Vector4f;
import org.lwjgl.glfw.GLFW;

/**
 * Client-side single-seat pilot controller for {@link MainBattleTankEntity}.
 * Handles auto third-person chase camera (8.5b Tank / 10.5b Siege), Right-Click Gunner Optic zoom,
 * enclosed cabin rider/hand hiding, W/S/A/D hull control capture, Left-Click fire & G-key deploy
 * packets, parallax-free 3D crosshair raycasting, and live matrix capture for the real barrel HUD reticle.
 */
public final class TankClientController {
    public static final KeyMapping VEHICLE_DEPLOY_KEY = new KeyMapping(
            "key.villagerwarfare.vehicle_deploy",
            InputConstants.Type.KEYSYM,
            GLFW.GLFW_KEY_G,
            "key.categories.villagerwarfare"
    );

    private static final float TANK_CAMERA_DISTANCE = 8.5F;
    private static final float SIEGE_CAMERA_DISTANCE = 10.5F;
    private static final float TANK_OPTIC_FOV_MULT = 0.42F;
    private static final float SIEGE_OPTIC_FOV_MULT = 0.30F;
    private static final double TANK_OPTIC_SENS_SCALE = 0.50D;
    private static final double SIEGE_OPTIC_SENS_SCALE = 0.36D;

    private static boolean wasPiloting = false;
    @Nullable
    private static CameraType savedCameraType = null;
    @Nullable
    private static CameraType nonZoomCameraType = null;
    private static boolean inGunnerOptic = false;
    private static float prevOpticZoom = 0.0F;
    private static float opticZoom = 0.0F;
    private static float currentCameraDistance = TANK_CAMERA_DISTANCE;

    private static float capturedThrottle = 0.0F;
    private static float capturedSteer = 0.0F;
    private static boolean queuedAttackTap = false;

    private static Vec3 lastAimWorldPos = Vec3.ZERO;
    private static double measuredRangeBlocks = 72.0D;
    private static int measuredRangeMeters = -1;

    private static final Matrix4f cachedModelView = new Matrix4f();
    private static final Matrix4f cachedProjection = new Matrix4f();
    private static Vec3 cachedCameraPos = Vec3.ZERO;
    private static boolean hasValidMatrices = false;

    public static void onRegisterKeyMappings(RegisterKeyMappingsEvent event) {
        event.register(VEHICLE_DEPLOY_KEY);
    }

    public static boolean isLocalPlayerPilotingTank(Minecraft mc) {
        return getLocalPilotedTank(mc) != null;
    }

    @Nullable
    public static MainBattleTankEntity getLocalPilotedTank(Minecraft mc) {
        if (mc.player != null
                && mc.player.getVehicle() instanceof MainBattleTankEntity tank
                && tank.isAlive()
                && !tank.isDeadOrDying()) {
            return tank;
        }
        return null;
    }

    public static float getInterpolatedOpticZoom(float partialTick) {
        return Mth.lerp(partialTick, prevOpticZoom, opticZoom);
    }

    public static boolean isInGunnerOptic() {
        return inGunnerOptic;
    }

    public static int getMeasuredRangeMeters() {
        return measuredRangeMeters;
    }

    public static double getMeasuredRangeBlocks() {
        return measuredRangeBlocks;
    }

    public static Vec3 getLastAimWorldPos() {
        return lastAimWorldPos;
    }

    /**
     * Projects a 3D world position onto Minecraft GUI pixel coordinates using the latest rendered frame matrices.
     * Returns {@code null} if matrices are unavailable or the point lies behind the camera near plane.
     */
    @Nullable
    public static float[] projectWorldToGui(Vec3 worldPos, int guiWidth, int guiHeight) {
        if (!hasValidMatrices) {
            return null;
        }
        Vector4f clip = new Vector4f(
                (float) (worldPos.x - cachedCameraPos.x),
                (float) (worldPos.y - cachedCameraPos.y),
                (float) (worldPos.z - cachedCameraPos.z),
                1.0F
        );
        clip.mul(cachedModelView);
        clip.mul(cachedProjection);
        if (clip.w <= 0.05F) {
            return null;
        }
        float ndcX = clip.x / clip.w;
        float ndcY = clip.y / clip.w;
        float sx = (ndcX * 0.5F + 0.5F) * guiWidth;
        float sy = (0.5F - ndcY * 0.5F) * guiHeight;
        return new float[]{sx, sy};
    }

    public static void onInteractionKeyTriggered(InputEvent.InteractionKeyMappingTriggered event) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.screen != null || mc.player == null || mc.player.isSpectator() || !isLocalPlayerPilotingTank(mc)) {
            return;
        }
        if (event.isAttack()) {
            event.setCanceled(true);
            event.setSwingHand(false);
            queuedAttackTap = true;
        } else if (event.isUseItem()) {
            event.setCanceled(true);
            event.setSwingHand(false);
        }
    }

    public static void onMovementInputUpdate(MovementInputUpdateEvent event) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || event.getEntity() != mc.player || !isLocalPlayerPilotingTank(mc)) {
            return;
        }
        Input input = event.getInput();
        // Minecraft KeyboardInput: forwardImpulse (+1 W / -1 S), leftImpulse (+1 A / -1 D)
        // Map A -> -1.0F (CCW hull left), D -> +1.0F (CW hull right); keep shiftKeyDown intact for dismount.
        capturedThrottle = Mth.clamp(input.forwardImpulse, -1.0F, 1.0F);
        capturedSteer = Mth.clamp(-input.leftImpulse, -1.0F, 1.0F);
        input.forwardImpulse = 0.0F;
        input.leftImpulse = 0.0F;
        input.jumping = false;
    }

    public static void onClientTick(ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        MainBattleTankEntity tank = (mc.level != null) ? getLocalPilotedTank(mc) : null;

        if (tank == null) {
            if (wasPiloting) {
                if (savedCameraType != null) {
                    mc.options.setCameraType(savedCameraType);
                }
                resetPilotState();
            }
            // Drain stray clicks when not piloting a tank
            while (VEHICLE_DEPLOY_KEY.consumeClick()) {
                // no-op
            }
            return;
        }

        // First tick after boarding: save user camera and smoothly switch to pulled-back chase camera
        if (!wasPiloting) {
            savedCameraType = mc.options.getCameraType();
            mc.options.setCameraType(CameraType.THIRD_PERSON_BACK);
            nonZoomCameraType = CameraType.THIRD_PERSON_BACK;
            currentCameraDistance = tank.isInSiegeMode() ? SIEGE_CAMERA_DISTANCE : TANK_CAMERA_DISTANCE;
            wasPiloting = true;
        }

        // Smooth camera distance target (8.5b Tank / 10.5b Siege)
        float desiredDist = (tank.isInSiegeMode() || tank.getDeployState() == MainBattleTankEntity.STATE_DEPLOYING)
                ? SIEGE_CAMERA_DISTANCE
                : TANK_CAMERA_DISTANCE;
        currentCameraDistance = Mth.approach(currentCameraDistance, desiredDist, 0.18F);

        // Right-Click hold = Gunner Optic Zoom (temporary first-person at commander panoramic sight)
        boolean canAcceptInput = mc.screen == null && !mc.player.isSpectator();
        boolean wantZoom = canAcceptInput && mc.options.keyUse.isDown();
        if (wantZoom && !inGunnerOptic) {
            CameraType cur = mc.options.getCameraType();
            nonZoomCameraType = (cur == CameraType.FIRST_PERSON) ? CameraType.THIRD_PERSON_BACK : cur;
            mc.options.setCameraType(CameraType.FIRST_PERSON);
            mc.player.playSound(SoundEvents.SPYGLASS_USE, 0.45F, 1.15F);
            inGunnerOptic = true;
        } else if (!wantZoom && inGunnerOptic) {
            mc.options.setCameraType(nonZoomCameraType != null ? nonZoomCameraType : CameraType.THIRD_PERSON_BACK);
            mc.player.playSound(SoundEvents.SPYGLASS_STOP_USING, 0.38F, 1.10F);
            inGunnerOptic = false;
        }

        prevOpticZoom = opticZoom;
        opticZoom = Mth.clamp(opticZoom + (inGunnerOptic ? 0.28F : -0.32F), 0.0F, 1.0F);

        // Stabilize view bobbing while inside the armored turret
        mc.player.oBob = 0.0F;
        mc.player.bob = 0.0F;

        // Parallax-free 3D crosshair raycast along active camera look ray (ignoring behind-tank obstacles in 3rd person)
        updateCrosshairAim(mc, tank);

        // Dispatch driving & gunnery inputs to server
        float throttle = canAcceptInput ? capturedThrottle : 0.0F;
        float steer = canAcceptInput ? capturedSteer : 0.0F;
        boolean firing = canAcceptInput && (mc.options.keyAttack.isDown() || queuedAttackTap);
        queuedAttackTap = false;

        PacketDistributor.sendToServer(new C2STankControlPayload(
                throttle,
                steer,
                firing,
                lastAimWorldPos.x,
                lastAimWorldPos.y,
                lastAimWorldPos.z
        ));

        // Deploy / Undeploy hotkey (default G)
        while (VEHICLE_DEPLOY_KEY.consumeClick()) {
            if (canAcceptInput) {
                PacketDistributor.sendToServer(C2SVehicleDeployTogglePayload.INSTANCE);
            }
        }
    }

    private static void updateCrosshairAim(Minecraft mc, MainBattleTankEntity tank) {
        if (mc.level == null || mc.player == null) {
            return;
        }
        Camera cam = mc.gameRenderer.getMainCamera();
        Vec3 camPos;
        Vec3 camLook;
        if (cam.isInitialized()) {
            camPos = cam.getPosition();
            Vector3f lookVec = cam.getLookVector();
            camLook = new Vec3(lookVec.x(), lookVec.y(), lookVec.z());
            if (camLook.lengthSqr() < 1.0E-4D) {
                camLook = mc.player.getLookAngle();
            } else {
                camLook = camLook.normalize();
            }
        } else {
            camPos = mc.player.getEyePosition();
            camLook = mc.player.getLookAngle().normalize();
        }

        Vec3 turretPivot = tank.getInterpolatedGunPivotWorld(1.0F);
        double maxRayDist = tank.isInSiegeMode() ? 120.0D : 96.0D;
        double startOffset = 0.35D;
        if (cam.isInitialized() && cam.isDetached()) {
            double distAlongRayToTurret = turretPivot.subtract(camPos).dot(camLook);
            startOffset = Math.max(0.5D, distAlongRayToTurret + 0.65D);
        }

        Vec3 rayStart = camPos.add(camLook.scale(startOffset));
        Vec3 rayEnd = camPos.add(camLook.scale(startOffset + maxRayDist));
        RaycastHelper.RayHitResult hit = RaycastHelper.raycastStep(
                mc.level,
                rayStart,
                rayEnd,
                candidate -> candidate.isAlive()
                        && !candidate.isSpectator()
                        && candidate.isPickable()
                        && candidate != mc.player
                        && IFactionUnit.rootEntity(candidate) != tank,
                null,
                0.15D
        );

        lastAimWorldPos = hit.hitPos();
        double gunDist = turretPivot.distanceTo(lastAimWorldPos);
        measuredRangeBlocks = Mth.clamp(gunDist, 4.0D, maxRayDist);
        measuredRangeMeters = hit.kind() == RaycastHelper.HitKind.MISS
                ? -1
                : Math.max(1, (int) Math.round(gunDist));
    }

    public static void onCalculateCameraDistance(CalculateDetachedCameraDistanceEvent event) {
        Minecraft mc = Minecraft.getInstance();
        if (isLocalPlayerPilotingTank(mc)) {
            event.setDistance(currentCameraDistance);
        }
    }

    public static void onComputeFovModifier(ComputeFovModifierEvent event) {
        Minecraft mc = Minecraft.getInstance();
        MainBattleTankEntity tank = getLocalPilotedTank(mc);
        if (tank == null || opticZoom <= 0.005F) {
            return;
        }
        float targetMult = tank.isInSiegeMode() ? SIEGE_OPTIC_FOV_MULT : TANK_OPTIC_FOV_MULT;
        float t = Mth.clamp(opticZoom, 0.0F, 1.0F);
        float smooth = t * t * (3.0F - 2.0F * t);
        float base = event.getNewFovModifier();
        event.setNewFovModifier(Mth.lerp(smooth, base, base * targetMult));
    }

    public static void onCalculatePlayerTurn(CalculatePlayerTurnEvent event) {
        Minecraft mc = Minecraft.getInstance();
        MainBattleTankEntity tank = getLocalPilotedTank(mc);
        if (tank == null || opticZoom <= 0.01F) {
            return;
        }
        double targetSens = tank.isInSiegeMode() ? SIEGE_OPTIC_SENS_SCALE : TANK_OPTIC_SENS_SCALE;
        double scale = Mth.lerp(opticZoom, 1.0D, targetSens);
        event.setMouseSensitivity(event.getMouseSensitivity() * scale);
    }

    public static void onRenderPlayerPre(RenderPlayerEvent.Pre event) {
        // Enclosed armored cabin: hide any player riding a live Main Battle Tank (local & remote)
        if (event.getEntity().getVehicle() instanceof MainBattleTankEntity tank && tank.isAlive()) {
            event.setCanceled(true);
        }
    }

    public static void onRenderHand(RenderHandEvent event) {
        Minecraft mc = Minecraft.getInstance();
        if (isLocalPlayerPilotingTank(mc)) {
            event.setCanceled(true);
        }
    }

    public static void onRenderLevelStage(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_PARTICLES) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        if (!isLocalPlayerPilotingTank(mc)) {
            hasValidMatrices = false;
            return;
        }
        cachedModelView.set(event.getModelViewMatrix());
        cachedProjection.set(event.getProjectionMatrix());
        cachedCameraPos = event.getCamera().getPosition();
        hasValidMatrices = true;
    }

    private static void resetPilotState() {
        wasPiloting = false;
        savedCameraType = null;
        nonZoomCameraType = null;
        inGunnerOptic = false;
        prevOpticZoom = 0.0F;
        opticZoom = 0.0F;
        currentCameraDistance = TANK_CAMERA_DISTANCE;
        capturedThrottle = 0.0F;
        capturedSteer = 0.0F;
        queuedAttackTap = false;
        measuredRangeMeters = -1;
        measuredRangeBlocks = 72.0D;
        hasValidMatrices = false;
    }

    private TankClientController() {
    }
}
