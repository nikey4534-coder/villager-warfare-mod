package com.villagerwarfare.client.devtest;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.villagerwarfare.item.AssaultRifleItem;
import com.villagerwarfare.item.IModifiableWeapon;
import com.villagerwarfare.menu.WeaponModMenu;
import com.villagerwarfare.client.screen.WeaponModScreen;
import com.villagerwarfare.network.C2SOpenWeaponModPayload;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import net.minecraft.client.CameraType;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.PauseScreen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.network.PacketDistributor;
import org.jetbrains.annotations.Nullable;

/**
 * Tick-driven executor for dev-only playtest actions and multi-step batches.
 */
public final class DevActionExecutor {
    private final DevTestAgentController controller;
    @Nullable
    private TaskRunner activeTask = null;

    public DevActionExecutor(DevTestAgentController controller) {
        this.controller = controller;
    }

    public boolean isBusy() {
        return this.activeTask != null;
    }

    public void startCommand(Minecraft mc, String requestId, JsonObject cmd, long currentTick) {
        String action = getString(cmd, "action", "").toLowerCase(Locale.ROOT);
        if (action.isEmpty()) {
            this.controller.finishCommand(mc, requestId, action, currentTick, false, "Missing 'action' field", null, null, List.of());
            return;
        }
        try {
            TaskContext ctx = new TaskContext(requestId, action, cmd, currentTick);
            TaskRunner runner = this.buildRunner(mc, action, cmd);
            this.activeTask = new PostScreenshotWrapper(ctx, runner, getStringOrNull(cmd, "screenshot"));
            // Allow immediate single-tick actions if ready during tickPre/tickPost lifecycle
        } catch (Exception e) {
            this.controller.finishCommand(mc, requestId, action, currentTick, false, e.getMessage(), null, null, List.of());
        }
    }

    public void tickPre(Minecraft mc) {
        if (this.activeTask != null) {
            try {
                this.activeTask.onPreTick(mc);
            } catch (Exception e) {
                this.failActive(mc, e.getMessage());
            }
        }
    }

    public void tickPost(Minecraft mc, long currentTick) {
        if (this.activeTask == null) {
            return;
        }
        try {
            if (this.activeTask.onPostTick(mc, currentTick)) {
                PostScreenshotWrapper completed = (PostScreenshotWrapper) this.activeTask;
                this.activeTask = null;
                this.controller.finishCommand(
                        mc,
                        completed.ctx.requestId,
                        completed.ctx.action,
                        completed.ctx.startedTick,
                        completed.ok,
                        completed.error,
                        completed.result,
                        completed.finalScreenshotPath,
                        completed.capturedScreenshots
                );
            }
        } catch (Exception e) {
            this.failActive(mc, e.getMessage());
        }
    }

    private void failActive(Minecraft mc, @Nullable String reason) {
        if (this.activeTask instanceof PostScreenshotWrapper wrapper) {
            this.activeTask = null;
            this.controller.getInputState().releaseAll(mc);
            this.controller.finishCommand(
                    mc,
                    wrapper.ctx.requestId,
                    wrapper.ctx.action,
                    wrapper.ctx.startedTick,
                    false,
                    reason != null ? reason : "Unexpected execution error",
                    wrapper.result,
                    wrapper.finalScreenshotPath,
                    wrapper.capturedScreenshots
            );
        } else {
            this.activeTask = null;
        }
    }

    private TaskRunner buildRunner(Minecraft mc, String action, JsonObject cmd) {
        return switch (action) {
            case "ping", "get_state" -> ImmediateTask.success(new JsonObject());
            case "begin_session" -> new BeginSessionTask();
            case "end_session" -> new EndSessionTask();
            case "load_world" -> new LoadWorldTask(getStringOrNull(cmd, "world"), getInt(cmd, "timeoutTicks", 600));
            case "resume_game" -> new ResumeGameTask();
            case "close_screen" -> new CloseScreenTask();
            case "set_camera" -> new SetCameraTask(getString(cmd, "mode", "FIRST_PERSON"));
            case "run_command" -> new RunCommandTask(getString(cmd, "command", ""), getInt(cmd, "waitTicks", 2));
            case "select_hotbar" -> new SelectHotbarTask(getInt(cmd, "slot", 0));
            case "look" -> new LookTask(cmd);
            case "turn_mouse" -> new TurnMouseTask(
                    getDouble(cmd, "dx", 0.0D),
                    getDouble(cmd, "dy", 0.0D),
                    Math.max(1, getInt(cmd, "ticks", 1))
            );
            case "key_down" -> new PersistentKeyTask(cmd, true);
            case "key_up" -> new PersistentKeyTask(cmd, false);
            case "release_all" -> new ReleaseAllTask();
            case "move" -> buildMoveTask(cmd);
            case "hold_keys" -> new HoldKeysTask(
                    parseStringList(cmd, "keys"),
                    parseStringList(cmd, "tapOnStart"),
                    Math.max(1, getInt(cmd, "ticks", 10)),
                    parseIntSet(cmd, "captureAtTicks"),
                    getString(cmd, "shotPrefix", "hold"),
                    null,
                    0,
                    0
            );
            case "attack" -> buildAttackTask(cmd);
            case "use" -> buildUseTask(cmd);
            case "reload" -> new ReloadTask(getBool(cmd, "waitComplete", false), getInt(cmd, "waitTicks", 3));
            case "open_inventory" -> new OpenInventoryTask();
            case "open_weapon_mod" -> new OpenWeaponModTask(cmd.has("slot") ? cmd.get("slot").getAsInt() : null);
            case "click_slot" -> new ClickSlotTask(
                    getInt(cmd, "menuSlot", 0),
                    getInt(cmd, "button", 0),
                    getString(cmd, "clickType", "QUICK_MOVE")
            );
            case "mod_weapon" -> new ModWeaponTask(cmd);
            case "wait" -> new WaitTask(Math.max(0, getInt(cmd, "ticks", 20)));
            case "screenshot" -> new ScreenshotTask(getStringOrNull(cmd, "name"));
            case "batch" -> new BatchTask(cmd);
            default -> throw new IllegalArgumentException("Unknown action: " + action);
        };
    }

    private TaskRunner buildMoveTask(JsonObject cmd) {
        List<String> keys = new ArrayList<>();
        if (getBool(cmd, "w", false) || getBool(cmd, "forward", false)) keys.add("w");
        if (getBool(cmd, "s", false) || getBool(cmd, "back", false)) keys.add("s");
        if (getBool(cmd, "a", false) || getBool(cmd, "left", false)) keys.add("a");
        if (getBool(cmd, "d", false) || getBool(cmd, "right", false)) keys.add("d");
        if (getBool(cmd, "jump", false)) keys.add("jump");
        if (getBool(cmd, "sneak", false)) keys.add("sneak");
        if (getBool(cmd, "sprint", false)) keys.add("sprint");
        int ticks = Math.max(1, getInt(cmd, "ticks", 10));
        return new HoldKeysTask(
                keys,
                List.of(),
                ticks,
                parseIntSet(cmd, "captureAtTicks"),
                getString(cmd, "shotPrefix", "move"),
                null,
                0,
                0
        );
    }

    private TaskRunner buildAttackTask(JsonObject cmd) {
        String mode = getString(cmd, "mode", "tap").toLowerCase(Locale.ROOT);
        if ("hold".equals(mode)) {
            int ticks = Math.max(1, getInt(cmd, "ticks", 10));
            return new HoldKeysTask(
                    List.of("attack"),
                    List.of("attack"),
                    ticks,
                    parseIntSet(cmd, "captureAtTicks"),
                    getString(cmd, "shotPrefix", "attack"),
                    null,
                    0,
                    0
            );
        }
        return new TapKeyTask("attack", Math.max(1, getInt(cmd, "waitTicks", 2)));
    }

    private TaskRunner buildUseTask(JsonObject cmd) {
        String mode = getString(cmd, "mode", "tap").toLowerCase(Locale.ROOT);
        if ("hold".equals(mode)) {
            int ticks = Math.max(1, getInt(cmd, "ticks", 15));
            List<String> keys = new ArrayList<>();
            keys.add("use");
            if (getBool(cmd, "holdBreath", false)) {
                keys.add("sneak");
            }
            String subKey = null;
            int subStart = 0;
            int subEnd = 0;
            if (cmd.has("fireTicks") && cmd.get("fireTicks").isJsonArray()) {
                JsonArray arr = cmd.getAsJsonArray("fireTicks");
                if (arr.size() >= 2) {
                    subKey = "attack";
                    subStart = arr.get(0).getAsInt();
                    subEnd = arr.get(1).getAsInt();
                }
            }
            return new HoldKeysTask(
                    keys,
                    List.of("use"),
                    ticks,
                    parseIntSet(cmd, "captureAtTicks"),
                    getString(cmd, "shotPrefix", "use"),
                    subKey,
                    subStart,
                    subEnd
            );
        }
        return new TapKeyTask("use", Math.max(1, getInt(cmd, "waitTicks", 2)));
    }

    // ---- Internal runner framework ----

    private record TaskContext(String requestId, String action, JsonObject cmd, long startedTick) {
    }

    private interface TaskRunner {
        default void onPreTick(Minecraft mc) {
        }

        /**
         * @return true when finished (success or error populated on outcome).
         */
        boolean onPostTick(Minecraft mc, long currentTick);

        default boolean isOk() {
            return true;
        }

        @Nullable
        default String getError() {
            return null;
        }

        default JsonObject getResult() {
            return new JsonObject();
        }

        default List<String> getCapturedScreenshots() {
            return List.of();
        }
    }

    private final class PostScreenshotWrapper implements TaskRunner {
        final TaskContext ctx;
        final TaskRunner inner;
        @Nullable
        final String postShotName;

        boolean innerDone = false;
        boolean ok = true;
        @Nullable
        String error = null;
        JsonObject result = new JsonObject();
        final List<String> capturedScreenshots = new ArrayList<>();
        @Nullable
        String finalScreenshotPath = null;
        @Nullable
        CompletableFuture<Path> shotFuture = null;

        PostScreenshotWrapper(TaskContext ctx, TaskRunner inner, @Nullable String postShotName) {
            this.ctx = ctx;
            this.inner = inner;
            this.postShotName = postShotName;
        }

        @Override
        public void onPreTick(Minecraft mc) {
            if (!this.innerDone) {
                this.inner.onPreTick(mc);
            }
        }

        @Override
        public boolean onPostTick(Minecraft mc, long currentTick) {
            if (!this.innerDone) {
                boolean done = this.inner.onPostTick(mc, currentTick);
                if (!done) {
                    return false;
                }
                this.innerDone = true;
                this.ok = this.inner.isOk();
                this.error = this.inner.getError();
                this.result = this.inner.getResult();
                this.capturedScreenshots.addAll(this.inner.getCapturedScreenshots());
                if (this.ok && this.postShotName != null && !this.postShotName.isBlank()) {
                    this.shotFuture = DevActionExecutor.this.controller.requestScreenshot(this.postShotName, 0);
                    return false;
                }
                return true;
            }
            if (this.shotFuture != null) {
                if (!this.shotFuture.isDone()) {
                    return false;
                }
                try {
                    Path p = this.shotFuture.get();
                    this.finalScreenshotPath = p.toAbsolutePath().toString();
                    this.capturedScreenshots.add(this.finalScreenshotPath);
                } catch (Exception e) {
                    this.ok = false;
                    this.error = "Screenshot failed: " + e.getMessage();
                }
                this.shotFuture = null;
            }
            return true;
        }
    }

    private static final class ImmediateTask implements TaskRunner {
        private final boolean ok;
        @Nullable
        private final String error;
        private final JsonObject result;

        private ImmediateTask(boolean ok, @Nullable String error, JsonObject result) {
            this.ok = ok;
            this.error = error;
            this.result = result;
        }

        static ImmediateTask success(JsonObject result) {
            return new ImmediateTask(true, null, result);
        }

        @Override
        public boolean onPostTick(Minecraft mc, long currentTick) {
            return true;
        }

        @Override
        public boolean isOk() {
            return this.ok;
        }

        @Override
        public @Nullable String getError() {
            return this.error;
        }

        @Override
        public JsonObject getResult() {
            return this.result;
        }
    }

    private final class BeginSessionTask implements TaskRunner {
        private boolean initialized = false;
        private int wait = 0;

        @Override
        public boolean onPostTick(Minecraft mc, long currentTick) {
            if (!this.initialized) {
                this.initialized = true;
                DevActionExecutor.this.controller.beginSession(mc);
                if (mc.screen instanceof PauseScreen) {
                    mc.setScreen(null);
                    this.wait = 1;
                    return false;
                }
            }
            if (this.wait > 0) {
                this.wait--;
                return this.wait <= 0;
            }
            return true;
        }
    }

    private final class EndSessionTask implements TaskRunner {
        @Override
        public boolean onPostTick(Minecraft mc, long currentTick) {
            DevActionExecutor.this.controller.endSession(mc);
            return true;
        }
    }

    private static final class LoadWorldTask implements TaskRunner {
        @Nullable
        private final String requestedWorld;
        private final int timeoutTicks;
        private boolean started = false;
        private int elapsed = 0;
        private int settleTicks = 5;
        private boolean ok = true;
        @Nullable
        private String error = null;
        private final JsonObject result = new JsonObject();

        LoadWorldTask(@Nullable String requestedWorld, int timeoutTicks) {
            this.requestedWorld = requestedWorld;
            this.timeoutTicks = Math.max(40, timeoutTicks);
        }

        @Override
        public boolean onPostTick(Minecraft mc, long currentTick) {
            if (!this.started) {
                this.started = true;
                if (mc.player != null && mc.level != null) {
                    this.result.addProperty("note", "already_in_world");
                    return true;
                }
                List<String> saves = DevTelemetrySnapshot.getSortedSaveFolders(mc);
                String target = (this.requestedWorld != null && !this.requestedWorld.isBlank())
                        ? this.requestedWorld
                        : (saves.isEmpty() ? null : saves.getFirst());
                if (target == null || !mc.getLevelSource().levelExists(target)) {
                    this.ok = false;
                    this.error = "Save folder not found: " + target + " (available: " + saves + ")";
                    return true;
                }
                this.result.addProperty("world", target);
                mc.createWorldOpenFlows().openWorld(target, () -> mc.setScreen(new TitleScreen()));
                return false;
            }
            this.elapsed++;
            if (mc.player != null && mc.level != null && mc.screen == null) {
                this.settleTicks--;
                return this.settleTicks <= 0;
            }
            if (this.elapsed >= this.timeoutTicks) {
                this.ok = false;
                this.error = "Timed out waiting for world to load after " + this.timeoutTicks + " ticks";
                return true;
            }
            return false;
        }

        @Override
        public boolean isOk() {
            return this.ok;
        }

        @Override
        public @Nullable String getError() {
            return this.error;
        }

        @Override
        public JsonObject getResult() {
            return this.result;
        }
    }

    private static final class ResumeGameTask implements TaskRunner {
        private int ticks = -1;

        @Override
        public boolean onPostTick(Minecraft mc, long currentTick) {
            if (this.ticks < 0) {
                if (mc.screen instanceof PauseScreen) {
                    mc.setScreen(null);
                    this.ticks = 1;
                    return false;
                }
                return true;
            }
            this.ticks--;
            return this.ticks <= 0;
        }
    }

    private static final class CloseScreenTask implements TaskRunner {
        private int ticks = -1;

        @Override
        public boolean onPostTick(Minecraft mc, long currentTick) {
            if (this.ticks < 0) {
                if (mc.screen != null) {
                    if (mc.player != null && mc.screen instanceof AbstractContainerScreen<?>) {
                        mc.player.closeContainer();
                    } else {
                        mc.setScreen(null);
                    }
                    this.ticks = 1;
                    return false;
                }
                return true;
            }
            this.ticks--;
            return this.ticks <= 0;
        }
    }

    private static final class SetCameraTask implements TaskRunner {
        private final String mode;
        private boolean applied = false;
        private boolean ok = true;
        @Nullable
        private String error = null;

        SetCameraTask(String mode) {
            this.mode = mode;
        }

        @Override
        public boolean onPostTick(Minecraft mc, long currentTick) {
            if (!this.applied) {
                this.applied = true;
                CameraType type = switch (this.mode.trim().toUpperCase(Locale.ROOT)) {
                    case "FIRST", "FIRST_PERSON" -> CameraType.FIRST_PERSON;
                    case "THIRD_BACK", "THIRD_PERSON_BACK", "BACK" -> CameraType.THIRD_PERSON_BACK;
                    case "THIRD_FRONT", "THIRD_PERSON_FRONT", "FRONT" -> CameraType.THIRD_PERSON_FRONT;
                    default -> null;
                };
                if (type == null) {
                    this.ok = false;
                    this.error = "Invalid camera mode: " + this.mode;
                    return true;
                }
                mc.options.setCameraType(type);
                return false;
            }
            return true;
        }

        @Override
        public boolean isOk() {
            return this.ok;
        }

        @Override
        public @Nullable String getError() {
            return this.error;
        }
    }

    private static final class RunCommandTask implements TaskRunner {
        private final String command;
        private int waitTicks;
        private boolean sent = false;
        private boolean ok = true;
        @Nullable
        private String error = null;

        RunCommandTask(String command, int waitTicks) {
            this.command = command.startsWith("/") ? command.substring(1) : command;
            this.waitTicks = Math.max(1, waitTicks);
        }

        @Override
        public boolean onPostTick(Minecraft mc, long currentTick) {
            if (!this.sent) {
                this.sent = true;
                if (mc.player == null || mc.getConnection() == null) {
                    this.ok = false;
                    this.error = "Not connected to a world";
                    return true;
                }
                if (this.command.isBlank()) {
                    this.ok = false;
                    this.error = "Empty command";
                    return true;
                }
                mc.getConnection().sendCommand(this.command);
                return false;
            }
            this.waitTicks--;
            return this.waitTicks <= 0;
        }

        @Override
        public boolean isOk() {
            return this.ok;
        }

        @Override
        public @Nullable String getError() {
            return this.error;
        }
    }

    private static final class SelectHotbarTask implements TaskRunner {
        private final int slot;
        private boolean applied = false;
        private boolean ok = true;
        @Nullable
        private String error = null;

        SelectHotbarTask(int slot) {
            this.slot = slot;
        }

        @Override
        public void onPreTick(Minecraft mc) {
            if (!this.applied && mc.player != null && this.slot >= 0 && this.slot < 9) {
                mc.player.getInventory().selected = this.slot;
                KeyMapping.click(mc.options.keyHotbarSlots[this.slot].getKey());
                this.applied = true;
            }
        }

        @Override
        public boolean onPostTick(Minecraft mc, long currentTick) {
            if (mc.player == null) {
                this.ok = false;
                this.error = "Not in a world";
                return true;
            }
            if (this.slot < 0 || this.slot >= 9) {
                this.ok = false;
                this.error = "Hotbar slot out of range [0..8]: " + this.slot;
                return true;
            }
            if (!this.applied) {
                mc.player.getInventory().selected = this.slot;
                this.applied = true;
                return false;
            }
            return true;
        }

        @Override
        public boolean isOk() {
            return this.ok;
        }

        @Override
        public @Nullable String getError() {
            return this.error;
        }
    }

    private final class LookTask implements TaskRunner {
        private final JsonObject cmd;
        private boolean initialized = false;
        private int remainingSettle = 1;
        private boolean ok = true;
        @Nullable
        private String error = null;

        LookTask(JsonObject cmd) {
            this.cmd = cmd;
        }

        @Override
        public void onPreTick(Minecraft mc) {
            if (this.initialized || mc.player == null || mc.level == null) {
                return;
            }
            this.initialized = true;
            float curYaw = mc.player.getYRot();
            float curPitch = mc.player.getXRot();
            float targetYaw = curYaw;
            float targetPitch = curPitch;

            if (this.cmd.has("yaw")) targetYaw = this.cmd.get("yaw").getAsFloat();
            if (this.cmd.has("pitch")) targetPitch = this.cmd.get("pitch").getAsFloat();
            if (this.cmd.has("deltaYaw")) targetYaw = curYaw + this.cmd.get("deltaYaw").getAsFloat();
            if (this.cmd.has("deltaPitch")) targetPitch = curPitch + this.cmd.get("deltaPitch").getAsFloat();

            if (this.cmd.has("targetPos") && this.cmd.get("targetPos").isJsonArray()) {
                JsonArray arr = this.cmd.getAsJsonArray("targetPos");
                if (arr.size() >= 3) {
                    Vec3 aim = new Vec3(arr.get(0).getAsDouble(), arr.get(1).getAsDouble(), arr.get(2).getAsDouble());
                    float[] yp = computeYawPitch(mc.player.getEyePosition(), aim);
                    targetYaw = yp[0];
                    targetPitch = yp[1];
                }
            } else if (this.cmd.has("entityId") || this.cmd.has("entityType")) {
                Entity found = findTargetEntity(mc);
                if (found == null) {
                    this.ok = false;
                    this.error = "No matching target entity found within 64 blocks";
                    return;
                }
                double yOffset = this.cmd.has("yOffset")
                        ? this.cmd.get("yOffset").getAsDouble()
                        : found.getBbHeight() * 0.55D;
                Vec3 aim = new Vec3(found.getX(), found.getY() + yOffset, found.getZ());
                float[] yp = computeYawPitch(mc.player.getEyePosition(), aim);
                targetYaw = yp[0];
                targetPitch = yp[1];
            }

            targetPitch = Mth.clamp(targetPitch, -90.0F, 90.0F);
            int smoothTicks = Math.max(1, getInt(this.cmd, "smoothTicks", 1));
            if (smoothTicks <= 1) {
                mc.player.setYRot(targetYaw);
                mc.player.setXRot(targetPitch);
                this.remainingSettle = 1;
            } else {
                DevActionExecutor.this.controller.getInputState()
                        .startSmoothLook(curYaw, curPitch, targetYaw, targetPitch, smoothTicks);
                this.remainingSettle = smoothTicks + 1;
            }
        }

        @Nullable
        private Entity findTargetEntity(Minecraft mc) {
            if (mc.player == null || mc.level == null) {
                return null;
            }
            if (this.cmd.has("entityId")) {
                return mc.level.getEntity(this.cmd.get("entityId").getAsInt());
            }
            String wantType = getString(this.cmd, "entityType", "");
            AABB box = mc.player.getBoundingBox().inflate(64.0D);
            return mc.level.getEntities(mc.player, box, e -> {
                        if (e == mc.player || !e.isAlive()) return false;
                        ResourceLocation key = BuiltInRegistries.ENTITY_TYPE.getKey(e.getType());
                        return key.toString().equals(wantType) || key.getPath().equals(wantType);
                    }).stream()
                    .min(Comparator.comparingDouble(mc.player::distanceToSqr))
                    .orElse(null);
        }

        @Override
        public boolean onPostTick(Minecraft mc, long currentTick) {
            if (mc.player == null || mc.level == null) {
                this.ok = false;
                this.error = "Not in a world";
                return true;
            }
            if (!this.ok) {
                return true;
            }
            if (!this.initialized) {
                return false;
            }
            this.remainingSettle--;
            return this.remainingSettle <= 0 && !DevActionExecutor.this.controller.getInputState().isLookInterpolating();
        }

        @Override
        public boolean isOk() {
            return this.ok;
        }

        @Override
        public @Nullable String getError() {
            return this.error;
        }
    }

    private static float[] computeYawPitch(Vec3 from, Vec3 to) {
        double dx = to.x - from.x;
        double dy = to.y - from.y;
        double dz = to.z - from.z;
        double horiz = Math.sqrt(dx * dx + dz * dz);
        float yaw = (float) (Mth.atan2(dz, dx) * (180.0D / Math.PI)) - 90.0F;
        float pitch = (float) (-(Mth.atan2(dy, horiz) * (180.0D / Math.PI)));
        return new float[]{yaw, Mth.clamp(pitch, -90.0F, 90.0F)};
    }

    private static final class TurnMouseTask implements TaskRunner {
        private final double dx;
        private final double dy;
        private final int ticks;
        private int remaining;
        private boolean ok = true;
        @Nullable
        private String error = null;

        TurnMouseTask(double dx, double dy, int ticks) {
            this.dx = dx;
            this.dy = dy;
            this.ticks = ticks;
            this.remaining = ticks;
        }

        @Override
        public void onPreTick(Minecraft mc) {
            if (mc.player != null && this.remaining > 0) {
                mc.player.turn(this.dx / this.ticks, this.dy / this.ticks);
            }
        }

        @Override
        public boolean onPostTick(Minecraft mc, long currentTick) {
            if (mc.player == null) {
                this.ok = false;
                this.error = "Not in a world";
                return true;
            }
            this.remaining--;
            return this.remaining <= 0;
        }

        @Override
        public boolean isOk() {
            return this.ok;
        }

        @Override
        public @Nullable String getError() {
            return this.error;
        }
    }

    private final class PersistentKeyTask implements TaskRunner {
        private final List<String> keys;
        private final boolean down;
        private int waitTicks;
        private boolean applied = false;
        private boolean ok = true;
        @Nullable
        private String error = null;

        PersistentKeyTask(JsonObject cmd, boolean down) {
            this.keys = parseStringList(cmd, "keys");
            if (this.keys.isEmpty() && cmd.has("key")) {
                this.keys.add(cmd.get("key").getAsString());
            }
            this.down = down;
            this.waitTicks = Math.max(1, getInt(cmd, "waitTicks", 1));
        }

        @Override
        public void onPreTick(Minecraft mc) {
            if (!this.applied) {
                this.applied = true;
                for (String k : this.keys) {
                    if (!DevActionExecutor.this.controller.getInputState().setPersistentKey(mc, k, this.down)) {
                        this.ok = false;
                        this.error = "Unknown key name: " + k;
                        return;
                    }
                }
            }
        }

        @Override
        public boolean onPostTick(Minecraft mc, long currentTick) {
            if (!this.ok) {
                return true;
            }
            if (!this.applied) {
                return false;
            }
            this.waitTicks--;
            return this.waitTicks <= 0;
        }

        @Override
        public boolean isOk() {
            return this.ok;
        }

        @Override
        public @Nullable String getError() {
            return this.error;
        }
    }

    private final class ReleaseAllTask implements TaskRunner {
        private boolean released = false;

        @Override
        public void onPreTick(Minecraft mc) {
            if (!this.released) {
                this.released = true;
                DevActionExecutor.this.controller.getInputState().releaseAll(mc);
            }
        }

        @Override
        public boolean onPostTick(Minecraft mc, long currentTick) {
            return this.released;
        }
    }

    private final class TapKeyTask implements TaskRunner {
        private final String keyName;
        private int waitTicks;
        private boolean clicked = false;

        TapKeyTask(String keyName, int waitTicks) {
            this.keyName = keyName;
            this.waitTicks = waitTicks;
        }

        @Override
        public void onPreTick(Minecraft mc) {
            if (!this.clicked) {
                this.clicked = true;
                DevActionExecutor.this.controller.getInputState().queueClick(this.keyName);
            }
        }

        @Override
        public boolean onPostTick(Minecraft mc, long currentTick) {
            if (!this.clicked) {
                return false;
            }
            this.waitTicks--;
            return this.waitTicks <= 0;
        }
    }

    private final class HoldKeysTask implements TaskRunner {
        private final List<String> keys;
        private final List<String> tapOnStart;
        private final int totalTicks;
        private final Set<Integer> captureAtTicks;
        private final String shotPrefix;
        @Nullable
        private final String subKey;
        private final int subStart;
        private final int subEnd;

        private boolean started = false;
        private int elapsed = 0;
        private final List<CompletableFuture<Path>> pendingShots = new ArrayList<>();
        private final List<String> shots = new ArrayList<>();
        private boolean ok = true;
        @Nullable
        private String error = null;

        HoldKeysTask(
                List<String> keys,
                List<String> tapOnStart,
                int totalTicks,
                Set<Integer> captureAtTicks,
                String shotPrefix,
                @Nullable String subKey,
                int subStart,
                int subEnd
        ) {
            this.keys = keys;
            this.tapOnStart = tapOnStart;
            this.totalTicks = totalTicks;
            this.captureAtTicks = captureAtTicks;
            this.shotPrefix = shotPrefix;
            this.subKey = subKey;
            this.subStart = subStart;
            this.subEnd = subEnd;
        }

        @Override
        public void onPreTick(Minecraft mc) {
            if (this.elapsed >= this.totalTicks) {
                return;
            }
            DevInputState input = DevActionExecutor.this.controller.getInputState();
            if (!this.started) {
                this.started = true;
                for (String k : this.keys) {
                    if (!input.holdKeyForTicks(k, this.totalTicks)) {
                        this.ok = false;
                        this.error = "Unknown key: " + k;
                        return;
                    }
                }
                for (String tap : this.tapOnStart) {
                    input.queueClick(tap);
                }
            }
            if (this.subKey != null && this.elapsed >= this.subStart && this.elapsed < this.subEnd) {
                input.holdKeyForTicks(this.subKey, 1);
                if (this.elapsed == this.subStart) {
                    input.queueClick(this.subKey);
                }
            }
        }

        @Override
        public boolean onPostTick(Minecraft mc, long currentTick) {
            if (!this.ok) {
                return true;
            }
            if (!this.started) {
                return false;
            }
            if (this.elapsed < this.totalTicks) {
                this.elapsed++;
                if (this.captureAtTicks.contains(this.elapsed)) {
                    String shotName = this.shotPrefix + "_t" + this.elapsed;
                    this.pendingShots.add(DevActionExecutor.this.controller.requestScreenshot(shotName, 0));
                }
                if (this.elapsed < this.totalTicks) {
                    return false;
                }
            }
            for (CompletableFuture<Path> fut : this.pendingShots) {
                if (!fut.isDone()) {
                    return false;
                }
            }
            for (CompletableFuture<Path> fut : this.pendingShots) {
                try {
                    this.shots.add(fut.get().toAbsolutePath().toString());
                } catch (Exception e) {
                    this.ok = false;
                    this.error = "Intermediate screenshot failed: " + e.getMessage();
                }
            }
            return true;
        }

        @Override
        public boolean isOk() {
            return this.ok;
        }

        @Override
        public @Nullable String getError() {
            return this.error;
        }

        @Override
        public List<String> getCapturedScreenshots() {
            return this.shots;
        }
    }

    private final class ReloadTask implements TaskRunner {
        private final boolean waitComplete;
        private int waitTicks;
        private boolean clicked = false;
        private int elapsed = 0;

        ReloadTask(boolean waitComplete, int waitTicks) {
            this.waitComplete = waitComplete;
            this.waitTicks = Math.max(1, waitTicks);
        }

        @Override
        public void onPreTick(Minecraft mc) {
            if (!this.clicked) {
                this.clicked = true;
                DevActionExecutor.this.controller.getInputState().queueClick("reload");
            }
        }

        @Override
        public boolean onPostTick(Minecraft mc, long currentTick) {
            if (!this.clicked) {
                return false;
            }
            this.elapsed++;
            if (!this.waitComplete) {
                this.waitTicks--;
                return this.waitTicks <= 0;
            }
            if (this.elapsed < 3) {
                return false;
            }
            if (mc.player != null && mc.level != null) {
                ItemStack main = mc.player.getMainHandItem();
                if (main.getItem() instanceof AssaultRifleItem
                        && AssaultRifleItem.isReloading(main, mc.level.getGameTime())
                        && this.elapsed < 45) {
                    return false;
                }
            }
            return true;
        }
    }

    private final class OpenInventoryTask implements TaskRunner {
        private boolean clicked = false;
        private int elapsed = 0;
        private int settle = 2;
        private boolean ok = true;
        @Nullable
        private String error = null;

        @Override
        public void onPreTick(Minecraft mc) {
            if (!this.clicked) {
                this.clicked = true;
                DevActionExecutor.this.controller.getInputState().queueClick("inventory");
            }
        }

        @Override
        public boolean onPostTick(Minecraft mc, long currentTick) {
            if (!this.clicked) {
                return false;
            }
            this.elapsed++;
            if (mc.screen instanceof InventoryScreen) {
                this.settle--;
                return this.settle <= 0;
            }
            if (this.elapsed >= 20) {
                this.ok = false;
                this.error = "Timed out waiting for InventoryScreen";
                return true;
            }
            return false;
        }

        @Override
        public boolean isOk() {
            return this.ok;
        }

        @Override
        public @Nullable String getError() {
            return this.error;
        }
    }

    private static final class OpenWeaponModTask implements TaskRunner {
        @Nullable
        private final Integer requestedSlot;
        private boolean sent = false;
        private int elapsed = 0;
        private int settle = 2;
        private boolean ok = true;
        @Nullable
        private String error = null;

        OpenWeaponModTask(@Nullable Integer requestedSlot) {
            this.requestedSlot = requestedSlot;
        }

        @Override
        public boolean onPostTick(Minecraft mc, long currentTick) {
            if (!this.sent) {
                this.sent = true;
                if (mc.player == null) {
                    this.ok = false;
                    this.error = "Not in a world";
                    return true;
                }
                int slot = this.requestedSlot != null ? this.requestedSlot : mc.player.getInventory().selected;
                if (slot < 0 || slot >= mc.player.getInventory().getContainerSize()
                        || !(mc.player.getInventory().getItem(slot).getItem() instanceof IModifiableWeapon)) {
                    this.ok = false;
                    this.error = "Inventory slot " + slot + " does not hold an IModifiableWeapon";
                    return true;
                }
                PacketDistributor.sendToServer(new C2SOpenWeaponModPayload(slot));
                return false;
            }
            this.elapsed++;
            if (mc.screen instanceof WeaponModScreen) {
                this.settle--;
                return this.settle <= 0;
            }
            if (this.elapsed >= 30) {
                this.ok = false;
                this.error = "Timed out waiting for WeaponModScreen";
                return true;
            }
            return false;
        }

        @Override
        public boolean isOk() {
            return this.ok;
        }

        @Override
        public @Nullable String getError() {
            return this.error;
        }
    }

    private static final class ClickSlotTask implements TaskRunner {
        private final int menuSlot;
        private final int button;
        private final String clickTypeStr;
        private boolean clicked = false;
        private int wait = 2;
        private boolean ok = true;
        @Nullable
        private String error = null;

        ClickSlotTask(int menuSlot, int button, String clickTypeStr) {
            this.menuSlot = menuSlot;
            this.button = button;
            this.clickTypeStr = clickTypeStr;
        }

        @Override
        public boolean onPostTick(Minecraft mc, long currentTick) {
            if (!this.clicked) {
                this.clicked = true;
                if (mc.player == null || mc.gameMode == null || !(mc.screen instanceof AbstractContainerScreen<?> cs)) {
                    this.ok = false;
                    this.error = "No AbstractContainerScreen is open";
                    return true;
                }
                AbstractContainerMenu menu = cs.getMenu();
                if (this.menuSlot < 0 || this.menuSlot >= menu.slots.size()) {
                    this.ok = false;
                    this.error = "menuSlot out of range: " + this.menuSlot;
                    return true;
                }
                ClickType clickType = ClickType.valueOf(this.clickTypeStr.trim().toUpperCase(Locale.ROOT));
                mc.gameMode.handleInventoryMouseClick(menu.containerId, this.menuSlot, this.button, clickType, mc.player);
                return false;
            }
            this.wait--;
            return this.wait <= 0;
        }

        @Override
        public boolean isOk() {
            return this.ok;
        }

        @Override
        public @Nullable String getError() {
            return this.error;
        }
    }

    private final class ModWeaponTask implements TaskRunner {
        private enum Phase {
            OPEN_SCREEN, WAIT_OPEN, APPLY_SLOT, WAIT_SYNC, CAPTURE_OPEN, CLOSE_SCREEN, DONE
        }

        private record SlotGoal(int menuSlot, @Nullable String targetItemId) {
        }

        private final JsonObject cmd;
        private Phase phase = Phase.OPEN_SCREEN;
        private int targetWeaponSlot;
        private int timer = 0;
        private final List<SlotGoal> goals = new ArrayList<>();
        private int goalIndex = 0;
        @Nullable
        private CompletableFuture<Path> openShotFuture = null;
        private final List<String> shots = new ArrayList<>();
        private boolean ok = true;
        @Nullable
        private String error = null;
        private final JsonObject result = new JsonObject();

        ModWeaponTask(JsonObject cmd) {
            this.cmd = cmd;
        }

        @Override
        public boolean onPostTick(Minecraft mc, long currentTick) {
            if (mc.player == null || mc.gameMode == null) {
                this.ok = false;
                this.error = "Not in a world";
                return true;
            }
            switch (this.phase) {
                case OPEN_SCREEN -> {
                    this.targetWeaponSlot = this.cmd.has("slot")
                            ? this.cmd.get("slot").getAsInt()
                            : mc.player.getInventory().selected;
                    if (this.targetWeaponSlot < 0 || this.targetWeaponSlot >= mc.player.getInventory().getContainerSize()
                            || !(mc.player.getInventory().getItem(this.targetWeaponSlot).getItem() instanceof IModifiableWeapon)) {
                        this.ok = false;
                        this.error = "Inventory slot " + this.targetWeaponSlot + " does not contain an IModifiableWeapon";
                        return true;
                    }
                    if (this.cmd.has("optic")) {
                        this.goals.add(new SlotGoal(WeaponModMenu.SLOT_OPTIC, normalizeAttachment("optic", getStringOrNull(this.cmd, "optic"))));
                    }
                    if (this.cmd.has("muzzle")) {
                        this.goals.add(new SlotGoal(WeaponModMenu.SLOT_MUZZLE, normalizeAttachment("muzzle", getStringOrNull(this.cmd, "muzzle"))));
                    }
                    if (this.cmd.has("magazine")) {
                        this.goals.add(new SlotGoal(WeaponModMenu.SLOT_MAGAZINE, normalizeAttachment("magazine", getStringOrNull(this.cmd, "magazine"))));
                    }

                    if (mc.screen instanceof WeaponModScreen wms && wms.getMenu().getWeaponSlot() == this.targetWeaponSlot) {
                        this.phase = Phase.APPLY_SLOT;
                        this.timer = 1;
                    } else {
                        if (mc.screen != null) {
                            mc.player.closeContainer();
                        }
                        PacketDistributor.sendToServer(new C2SOpenWeaponModPayload(this.targetWeaponSlot));
                        this.phase = Phase.WAIT_OPEN;
                        this.timer = 0;
                    }
                    return false;
                }
                case WAIT_OPEN -> {
                    this.timer++;
                    if (mc.screen instanceof WeaponModScreen wms && wms.getMenu().getWeaponSlot() == this.targetWeaponSlot) {
                        this.phase = Phase.APPLY_SLOT;
                        this.timer = 2;
                        return false;
                    }
                    if (this.timer >= 30) {
                        this.ok = false;
                        this.error = "Timed out waiting for WeaponModScreen";
                        return true;
                    }
                    return false;
                }
                case APPLY_SLOT -> {
                    if (this.timer > 0) {
                        this.timer--;
                        return false;
                    }
                    if (!(mc.screen instanceof WeaponModScreen wms)) {
                        this.ok = false;
                        this.error = "WeaponModScreen closed unexpectedly";
                        return true;
                    }
                    WeaponModMenu menu = wms.getMenu();
                    if (this.goalIndex >= this.goals.size()) {
                        this.phase = Phase.WAIT_SYNC;
                        this.timer = 2;
                        return false;
                    }
                    SlotGoal goal = this.goals.get(this.goalIndex);
                    ItemStack existing = menu.slots.get(goal.menuSlot()).getItem();
                    String existingId = existing.isEmpty() ? null : BuiltInRegistries.ITEM.getKey(existing.getItem()).toString();
                    if ((goal.targetItemId() == null && existingId == null)
                            || (goal.targetItemId() != null && goal.targetItemId().equals(existingId))) {
                        this.goalIndex++;
                        return false;
                    }
                    if (!existing.isEmpty()) {
                        mc.gameMode.handleInventoryMouseClick(menu.containerId, goal.menuSlot(), 0, ClickType.QUICK_MOVE, mc.player);
                        this.timer = 1;
                        return false;
                    }
                    // Existing is empty and goal.targetItemId != null -> find in player inventory slots
                    int foundSlot = -1;
                    for (int i = WeaponModMenu.PLAYER_INV_START; i < menu.slots.size(); i++) {
                        Slot s = menu.slots.get(i);
                        ItemStack stack = s.getItem();
                        if (!stack.isEmpty()) {
                            String id = BuiltInRegistries.ITEM.getKey(stack.getItem()).toString();
                            if (id.equals(goal.targetItemId())) {
                                foundSlot = i;
                                break;
                            }
                        }
                    }
                    if (foundSlot < 0) {
                        this.ok = false;
                        this.error = "Attachment item not found in inventory: " + goal.targetItemId();
                        return true;
                    }
                    mc.gameMode.handleInventoryMouseClick(menu.containerId, foundSlot, 0, ClickType.QUICK_MOVE, mc.player);
                    this.goalIndex++;
                    this.timer = 1;
                    return false;
                }
                case WAIT_SYNC -> {
                    if (this.timer > 0) {
                        this.timer--;
                        return false;
                    }
                    String shotOpen = getStringOrNull(this.cmd, "screenshotWhileOpen");
                    if (shotOpen != null && !shotOpen.isBlank()) {
                        this.openShotFuture = DevActionExecutor.this.controller.requestScreenshot(shotOpen, 0);
                        this.phase = Phase.CAPTURE_OPEN;
                        return false;
                    }
                    this.phase = getBool(this.cmd, "keepOpen", false) ? Phase.DONE : Phase.CLOSE_SCREEN;
                    this.timer = 0;
                    return this.phase == Phase.DONE;
                }
                case CAPTURE_OPEN -> {
                    if (this.openShotFuture != null) {
                        if (!this.openShotFuture.isDone()) {
                            return false;
                        }
                        try {
                            String p = this.openShotFuture.get().toAbsolutePath().toString();
                            this.shots.add(p);
                            this.result.addProperty("openScreenshotPath", p);
                        } catch (Exception e) {
                            this.ok = false;
                            this.error = "Open screen screenshot failed: " + e.getMessage();
                            return true;
                        }
                        this.openShotFuture = null;
                    }
                    this.phase = getBool(this.cmd, "keepOpen", false) ? Phase.DONE : Phase.CLOSE_SCREEN;
                    this.timer = 0;
                    return this.phase == Phase.DONE;
                }
                case CLOSE_SCREEN -> {
                    if (this.timer == 0) {
                        if (mc.screen != null) {
                            mc.player.closeContainer();
                        }
                        this.timer = 2;
                        return false;
                    }
                    this.timer--;
                    return this.timer <= 0;
                }
                case DONE -> {
                    return true;
                }
            }
            return true;
        }

        @Override
        public boolean isOk() {
            return this.ok;
        }

        @Override
        public @Nullable String getError() {
            return this.error;
        }

        @Override
        public JsonObject getResult() {
            return this.result;
        }

        @Override
        public List<String> getCapturedScreenshots() {
            return this.shots;
        }
    }

    @Nullable
    private static String normalizeAttachment(String slotKind, @Nullable String raw) {
        if (raw == null) {
            return null;
        }
        String v = raw.trim().toLowerCase(Locale.ROOT);
        if (v.isEmpty() || "none".equals(v) || "clear".equals(v) || "empty".equals(v)) {
            return null;
        }
        if ("optic".equals(slotKind)) {
            return switch (v) {
                case "1x", "holo", "holo_sight" -> "villagerwarfare:holo_sight";
                case "4x", "acog", "tactical_scope_4x" -> "villagerwarfare:tactical_scope_4x";
                case "8x", "sniper", "sniper_scope_8x" -> "villagerwarfare:sniper_scope_8x";
                default -> v.contains(":") ? v : "villagerwarfare:" + v;
            };
        }
        if ("muzzle".equals(slotKind)) {
            return switch (v) {
                case "suppressor", "silencer" -> "villagerwarfare:suppressor";
                default -> v.contains(":") ? v : "villagerwarfare:" + v;
            };
        }
        if ("magazine".equals(slotKind)) {
            return switch (v) {
                case "extended", "extended_mag", "rifle_extended_mag" -> "villagerwarfare:rifle_extended_mag";
                default -> v.contains(":") ? v : "villagerwarfare:" + v;
            };
        }
        return v.contains(":") ? v : "villagerwarfare:" + v;
    }

    private static final class WaitTask implements TaskRunner {
        private int remaining;

        WaitTask(int remaining) {
            this.remaining = remaining;
        }

        @Override
        public boolean onPostTick(Minecraft mc, long currentTick) {
            if (this.remaining <= 0) {
                return true;
            }
            this.remaining--;
            return this.remaining <= 0;
        }
    }

    private final class ScreenshotTask implements TaskRunner {
        @Nullable
        private final String name;
        @Nullable
        private CompletableFuture<Path> future = null;
        private boolean ok = true;
        @Nullable
        private String error = null;
        private final List<String> shots = new ArrayList<>();
        private final JsonObject result = new JsonObject();

        ScreenshotTask(@Nullable String name) {
            this.name = name;
        }

        @Override
        public boolean onPostTick(Minecraft mc, long currentTick) {
            if (this.future == null) {
                this.future = DevActionExecutor.this.controller.requestScreenshot(this.name, 0);
                return false;
            }
            if (!this.future.isDone()) {
                return false;
            }
            try {
                String path = this.future.get().toAbsolutePath().toString();
                this.shots.add(path);
                this.result.addProperty("path", path);
            } catch (Exception e) {
                this.ok = false;
                this.error = e.getMessage();
            }
            return true;
        }

        @Override
        public boolean isOk() {
            return this.ok;
        }

        @Override
        public @Nullable String getError() {
            return this.error;
        }

        @Override
        public JsonObject getResult() {
            return this.result;
        }

        @Override
        public List<String> getCapturedScreenshots() {
            return this.shots;
        }
    }

    private final class BatchTask implements TaskRunner {
        private final List<JsonObject> steps = new ArrayList<>();
        private final boolean continueOnError;
        private int index = 0;
        @Nullable
        private PostScreenshotWrapper currentStep = null;
        private final JsonArray stepResults = new JsonArray();
        private final List<String> shots = new ArrayList<>();
        private boolean ok = true;
        @Nullable
        private String error = null;

        BatchTask(JsonObject cmd) {
            this.continueOnError = getBool(cmd, "continueOnError", false);
            if (!cmd.has("steps") || !cmd.get("steps").isJsonArray()) {
                throw new IllegalArgumentException("Batch requires a 'steps' JSON array");
            }
            for (JsonElement el : cmd.getAsJsonArray("steps")) {
                if (!el.isJsonObject()) {
                    throw new IllegalArgumentException("Each batch step must be a JSON object");
                }
                this.steps.add(el.getAsJsonObject());
            }
        }

        private void ensureStepStarted(Minecraft mc, long currentTick) {
            while (this.currentStep == null && this.index < this.steps.size()) {
                JsonObject stepCmd = this.steps.get(this.index);
                String stepAction = getString(stepCmd, "action", "").toLowerCase(Locale.ROOT);
                if ("batch".equals(stepAction)) {
                    throw new IllegalArgumentException("Nested batch steps are not supported");
                }
                TaskContext stepCtx = new TaskContext("step_" + this.index, stepAction, stepCmd, currentTick);
                TaskRunner runner = DevActionExecutor.this.buildRunner(mc, stepAction, stepCmd);
                this.currentStep = new PostScreenshotWrapper(stepCtx, runner, getStringOrNull(stepCmd, "screenshot"));
                break;
            }
        }

        @Override
        public void onPreTick(Minecraft mc) {
            if (this.currentStep == null && this.index < this.steps.size()) {
                this.ensureStepStarted(mc, 0L);
            }
            if (this.currentStep != null) {
                this.currentStep.onPreTick(mc);
            }
        }

        @Override
        public boolean onPostTick(Minecraft mc, long currentTick) {
            if (this.currentStep == null) {
                if (this.index >= this.steps.size()) {
                    return true;
                }
                this.ensureStepStarted(mc, currentTick);
            }
            if (this.currentStep != null) {
                boolean finished = this.currentStep.onPostTick(mc, currentTick);
                if (finished) {
                    PostScreenshotWrapper done = this.currentStep;
                    this.currentStep = null;

                    JsonObject summary = new JsonObject();
                    summary.addProperty("index", this.index);
                    summary.addProperty("action", done.ctx.action);
                    summary.addProperty("ok", done.ok);
                    if (done.error != null) {
                        summary.addProperty("error", done.error);
                    }
                    if (done.finalScreenshotPath != null) {
                        summary.addProperty("screenshotPath", done.finalScreenshotPath);
                    }
                    if (done.result.size() > 0) {
                        summary.add("result", done.result);
                    }
                    if (mc.player != null && mc.level != null) {
                        ItemStack held = mc.player.getMainHandItem();
                        if (held.getItem() instanceof AssaultRifleItem) {
                            summary.addProperty("ammoAfter", AssaultRifleItem.getAmmo(held));
                        }
                        summary.addProperty("adsAfter", Math.round(com.villagerwarfare.client.input.ClientInputHandler.getInterpolatedAdsProgress(1.0F) * 100.0F) / 100.0F);
                    }
                    if (DevActionExecutor.this.controller.getLastActionBar() != null) {
                        summary.addProperty("lastActionBar", DevActionExecutor.this.controller.getLastActionBar().text());
                    }
                    this.stepResults.add(summary);
                    this.shots.addAll(done.capturedScreenshots);

                    if (!done.ok && !this.continueOnError) {
                        this.ok = false;
                        this.error = "Step " + this.index + " (" + done.ctx.action + ") failed: " + done.error;
                        return true;
                    }
                    this.index++;
                    if (this.index < this.steps.size()) {
                        this.ensureStepStarted(mc, currentTick);
                        return false;
                    }
                    return true;
                }
                return false;
            }
            return true;
        }

        @Override
        public boolean isOk() {
            return this.ok;
        }

        @Override
        public @Nullable String getError() {
            return this.error;
        }

        @Override
        public JsonObject getResult() {
            JsonObject out = new JsonObject();
            out.addProperty("totalSteps", this.steps.size());
            out.addProperty("completedSteps", this.stepResults.size());
            out.add("stepResults", this.stepResults);
            return out;
        }

        @Override
        public List<String> getCapturedScreenshots() {
            return this.shots;
        }
    }

    // ---- JSON helpers ----

    private static String getString(JsonObject obj, String key, String fallback) {
        return obj.has(key) && !obj.get(key).isJsonNull() ? obj.get(key).getAsString() : fallback;
    }

    @Nullable
    private static String getStringOrNull(JsonObject obj, String key) {
        return obj.has(key) && !obj.get(key).isJsonNull() ? obj.get(key).getAsString() : null;
    }

    private static int getInt(JsonObject obj, String key, int fallback) {
        return obj.has(key) && !obj.get(key).isJsonNull() ? obj.get(key).getAsInt() : fallback;
    }

    private static double getDouble(JsonObject obj, String key, double fallback) {
        return obj.has(key) && !obj.get(key).isJsonNull() ? obj.get(key).getAsDouble() : fallback;
    }

    private static boolean getBool(JsonObject obj, String key, boolean fallback) {
        return obj.has(key) && !obj.get(key).isJsonNull() ? obj.get(key).getAsBoolean() : fallback;
    }

    private static List<String> parseStringList(JsonObject obj, String key) {
        List<String> out = new ArrayList<>();
        if (!obj.has(key) || obj.get(key).isJsonNull()) {
            return out;
        }
        JsonElement el = obj.get(key);
        if (el.isJsonPrimitive()) {
            out.add(el.getAsString());
        } else if (el.isJsonArray()) {
            for (JsonElement item : el.getAsJsonArray()) {
                if (item.isJsonPrimitive()) {
                    out.add(item.getAsString());
                }
            }
        }
        return out;
    }

    private static Set<Integer> parseIntSet(JsonObject obj, String key) {
        Set<Integer> out = new HashSet<>();
        if (!obj.has(key) || !obj.get(key).isJsonArray()) {
            return out;
        }
        for (JsonElement el : obj.getAsJsonArray(key)) {
            out.add(el.getAsInt());
        }
        return out;
    }
}
