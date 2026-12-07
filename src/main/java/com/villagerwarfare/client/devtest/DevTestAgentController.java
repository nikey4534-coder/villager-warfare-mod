package com.villagerwarfare.client.devtest;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.blaze3d.platform.NativeImage;
import com.villagerwarfare.VillagerWarfareMod;
import com.villagerwarfare.client.devtest.DevTelemetrySnapshot.TimedMessage;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayDeque;
import java.util.Comparator;
import java.util.Deque;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.stream.Stream;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.neoforged.neoforge.client.event.ClientChatReceivedEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RenderFrameEvent;
import net.neoforged.neoforge.common.NeoForge;
import org.jetbrains.annotations.Nullable;

/**
 * Dev-only in-mod client testing controller (Scheme A):
 * polls atomic JSON commands in {@code run/dev_agent/inbox/}, drives real Minecraft inputs/menus,
 * captures OpenGL framebuffer screenshots in {@link RenderFrameEvent.Post}, and emits structured
 * telemetry snapshots in {@code outbox/} and {@code state.json}.
 *
 * <p>Stripped from release JARs in {@code build.gradle} and never initialized in production.
 */
public final class DevTestAgentController {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().serializeNulls().create();
    private static final AtomicBoolean REGISTERED = new AtomicBoolean(false);
    private static final DevTestAgentController INSTANCE = new DevTestAgentController();

    private final DevInputState inputState = new DevInputState();
    private final DevActionExecutor executor = new DevActionExecutor(this);
    private final Deque<PendingScreenshot> screenshotQueue = new ArrayDeque<>();
    private final Deque<TimedMessage> recentMessages = new ArrayDeque<>();
    private final AtomicLong screenshotSeq = new AtomicLong(0L);

    private Path baseDir;
    private Path inboxDir;
    private Path outboxDir;
    private Path shotsDir;
    private Path stateFile;

    private long clientTick = 0L;
    private boolean sessionActive = false;
    @Nullable
    private Boolean savedPauseOnLostFocus = null;
    @Nullable
    private TimedMessage lastActionBar = null;

    private static final class PendingScreenshot {
        final Path finalPath;
        final CompletableFuture<Path> future;
        int framesToWait;

        PendingScreenshot(Path finalPath, CompletableFuture<Path> future, int framesToWait) {
            this.finalPath = finalPath;
            this.future = future;
            this.framesToWait = framesToWait;
        }
    }

    private DevTestAgentController() {
    }

    public static void register() {
        if (!REGISTERED.compareAndSet(false, true)) {
            return;
        }
        INSTANCE.initDirectories();
        NeoForge.EVENT_BUS.addListener(INSTANCE::onClientTickPre);
        NeoForge.EVENT_BUS.addListener(INSTANCE::onClientTickPost);
        NeoForge.EVENT_BUS.addListener(INSTANCE::onRenderFramePost);
        NeoForge.EVENT_BUS.addListener(INSTANCE::onSystemChat);
        VillagerWarfareMod.LOGGER.info("DevTestAgentController active (dev-only) at {}", INSTANCE.baseDir.toAbsolutePath());
    }

    private void initDirectories() {
        Minecraft mc = Minecraft.getInstance();
        this.baseDir = mc.gameDirectory.toPath().resolve("dev_agent");
        this.inboxDir = this.baseDir.resolve("inbox");
        this.outboxDir = this.baseDir.resolve("outbox");
        this.shotsDir = this.baseDir.resolve("shots");
        this.stateFile = this.baseDir.resolve("state.json");
        try {
            Files.createDirectories(this.inboxDir);
            Files.createDirectories(this.outboxDir);
            Files.createDirectories(this.shotsDir);
            // Discard leftover commands from an earlier exited client session
            try (Stream<Path> stale = Files.list(this.inboxDir)) {
                for (Path p : stale.toList()) {
                    if (Files.isRegularFile(p) && p.getFileName().toString().endsWith(".json")) {
                        Files.deleteIfExists(p);
                    }
                }
            }
        } catch (IOException e) {
            VillagerWarfareMod.LOGGER.warn("Failed to initialize dev_agent directories", e);
        }
    }

    public DevInputState getInputState() {
        return this.inputState;
    }

    @Nullable
    public TimedMessage getLastActionBar() {
        return this.lastActionBar;
    }

    public void beginSession(Minecraft mc) {
        if (!this.sessionActive) {
            this.savedPauseOnLostFocus = mc.options.pauseOnLostFocus;
        }
        this.sessionActive = true;
        mc.options.pauseOnLostFocus = false;
        this.inputState.releaseAll(mc);
    }

    public void endSession(Minecraft mc) {
        this.inputState.releaseAll(mc);
        if (this.savedPauseOnLostFocus != null) {
            mc.options.pauseOnLostFocus = this.savedPauseOnLostFocus;
            this.savedPauseOnLostFocus = null;
        }
        this.sessionActive = false;
    }

    public CompletableFuture<Path> requestScreenshot(@Nullable String rawName, int framesToWait) {
        String safeName = sanitizeFilename(rawName, "shot_" + this.clientTick + "_" + this.screenshotSeq.incrementAndGet());
        if (!safeName.toLowerCase().endsWith(".png")) {
            safeName = safeName + ".png";
        }
        Path finalPath = this.shotsDir.resolve(safeName);
        CompletableFuture<Path> future = new CompletableFuture<>();
        this.screenshotQueue.addLast(new PendingScreenshot(finalPath, future, Math.max(0, framesToWait)));
        return future;
    }

    public void finishCommand(
            Minecraft mc,
            String requestId,
            String action,
            long startedTick,
            boolean ok,
            @Nullable String error,
            @Nullable JsonObject result,
            @Nullable String screenshotPath,
            List<String> screenshots
    ) {
        JsonObject resp = new JsonObject();
        resp.addProperty("id", requestId);
        resp.addProperty("ok", ok);
        resp.addProperty("action", action);
        resp.addProperty("startedTick", startedTick);
        resp.addProperty("finishedTick", this.clientTick);
        if (error != null) {
            resp.addProperty("error", error);
        }
        if (result != null && result.size() > 0) {
            resp.add("result", result);
        }
        if (screenshotPath != null) {
            resp.addProperty("screenshotPath", screenshotPath);
        }
        if (!screenshots.isEmpty()) {
            JsonArray arr = new JsonArray();
            for (String s : screenshots) {
                arr.add(s);
            }
            resp.add("screenshots", arr);
        }
        JsonObject state = DevTelemetrySnapshot.capture(mc, this.clientTick, this.sessionActive, this.lastActionBar, this.recentMessages);
        resp.add("state", state);

        Path respFile = this.outboxDir.resolve("resp_" + sanitizeFilename(requestId, "unknown") + ".json");
        writeJsonAtomically(respFile, resp);
        writeJsonAtomically(this.stateFile, state);
    }

    private void onClientTickPre(ClientTickEvent.Pre event) {
        Minecraft mc = Minecraft.getInstance();
        if (!this.executor.isBusy()) {
            this.pollInbox(mc);
        }
        this.executor.tickPre(mc);
        this.inputState.applyPreTick(mc);
    }

    private void onClientTickPost(ClientTickEvent.Post event) {
        this.clientTick++;
        Minecraft mc = Minecraft.getInstance();
        this.executor.tickPost(mc, this.clientTick);

        if (this.clientTick % 10L == 0L) {
            JsonObject state = DevTelemetrySnapshot.capture(mc, this.clientTick, this.sessionActive, this.lastActionBar, this.recentMessages);
            writeJsonAtomically(this.stateFile, state);
        }
    }

    private void onRenderFramePost(RenderFrameEvent.Post event) {
        if (this.screenshotQueue.isEmpty()) {
            return;
        }
        PendingScreenshot head = this.screenshotQueue.peekFirst();
        if (head == null) {
            return;
        }
        if (head.framesToWait > 0) {
            head.framesToWait--;
            return;
        }
        this.screenshotQueue.pollFirst();

        Minecraft mc = Minecraft.getInstance();
        if (mc.getWindow().getWidth() <= 0 || mc.getWindow().getHeight() <= 0) {
            head.future.completeExceptionally(new IllegalStateException("Minecraft window is minimized (0x0 framebuffer)"));
            return;
        }
        try {
            NativeImage image = Screenshot.takeScreenshot(mc.getMainRenderTarget());
            Path finalPath = head.finalPath;
            Util.ioPool().execute(() -> {
                Path tmp = finalPath.resolveSibling(finalPath.getFileName().toString() + ".tmp");
                try {
                    Files.createDirectories(finalPath.getParent());
                    image.writeToFile(tmp);
                    moveAtomically(tmp, finalPath);
                    head.future.complete(finalPath);
                } catch (Throwable t) {
                    try {
                        Files.deleteIfExists(tmp);
                    } catch (IOException ignored) {
                    }
                    head.future.completeExceptionally(t);
                } finally {
                    image.close();
                }
            });
        } catch (Throwable t) {
            head.future.completeExceptionally(t);
        }
    }

    private void onSystemChat(ClientChatReceivedEvent.System event) {
        Minecraft mc = Minecraft.getInstance();
        long gameTime = mc.level != null ? mc.level.getGameTime() : 0L;
        TimedMessage msg = new TimedMessage(event.getMessage().getString(), gameTime, System.currentTimeMillis());
        if (event.isOverlay()) {
            this.lastActionBar = msg;
        } else {
            this.recentMessages.addLast(msg);
            while (this.recentMessages.size() > 10) {
                this.recentMessages.pollFirst();
            }
        }
    }

    private void pollInbox(Minecraft mc) {
        if (this.inboxDir == null || !Files.isDirectory(this.inboxDir)) {
            return;
        }
        Optional<Path> nextFile;
        try (Stream<Path> stream = Files.list(this.inboxDir)) {
            nextFile = stream
                    .filter(Files::isRegularFile)
                    .filter(p -> {
                        String n = p.getFileName().toString();
                        return n.endsWith(".json") && !n.endsWith(".tmp");
                    })
                    .min(Comparator.comparing(p -> p.getFileName().toString()));
        } catch (IOException e) {
            return;
        }

        if (nextFile.isEmpty()) {
            return;
        }
        Path cmdFile = nextFile.get();
        String fileName = cmdFile.getFileName().toString();
        String fallbackId = fileName.startsWith("cmd_") && fileName.endsWith(".json")
                ? fileName.substring(4, fileName.length() - 5)
                : fileName.substring(0, fileName.length() - 5);

        String raw;
        try {
            raw = Files.readString(cmdFile, StandardCharsets.UTF_8);
            Files.deleteIfExists(cmdFile);
        } catch (IOException e) {
            return;
        }

        try {
            JsonObject cmd = JsonParser.parseString(raw).getAsJsonObject();
            String id = cmd.has("id") && !cmd.get("id").isJsonNull() ? cmd.get("id").getAsString() : fallbackId;
            this.executor.startCommand(mc, id, cmd, this.clientTick);
        } catch (Throwable t) {
            this.finishCommand(
                    mc,
                    fallbackId,
                    "parse_error",
                    this.clientTick,
                    false,
                    "Invalid command JSON: " + t.getMessage(),
                    null,
                    null,
                    List.of()
            );
        }
    }

    private static void writeJsonAtomically(Path target, JsonObject obj) {
        Path tmp = target.resolveSibling(target.getFileName().toString() + ".tmp");
        try {
            Files.createDirectories(target.getParent());
            Files.writeString(tmp, GSON.toJson(obj), StandardCharsets.UTF_8);
            moveAtomically(tmp, target);
        } catch (IOException e) {
            try {
                Files.deleteIfExists(tmp);
            } catch (IOException ignored) {
            }
        }
    }

    private static void moveAtomically(Path tmp, Path target) throws IOException {
        try {
            Files.move(tmp, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } catch (AtomicMoveNotSupportedException e) {
            Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING);
        }
    }

    private static String sanitizeFilename(@Nullable String raw, String fallback) {
        if (raw == null || raw.isBlank()) {
            return fallback;
        }
        String cleaned = raw.trim().replace('\\', '_').replace('/', '_').replaceAll("[^A-Za-z0-9._-]", "_");
        while (cleaned.startsWith(".")) {
            cleaned = cleaned.substring(1);
        }
        return cleaned.isEmpty() ? fallback : cleaned;
    }
}
