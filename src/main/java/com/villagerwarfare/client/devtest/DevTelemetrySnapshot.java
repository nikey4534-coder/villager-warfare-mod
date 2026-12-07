package com.villagerwarfare.client.devtest;

import com.google.gson.JsonArray;
import com.google.gson.JsonNull;
import com.google.gson.JsonObject;
import com.villagerwarfare.VillagerWarfareMod;
import com.villagerwarfare.client.input.ClientInputHandler;
import com.villagerwarfare.combat.UnitTag;
import com.villagerwarfare.combat.UnitTagHelper;
import com.villagerwarfare.item.AssaultRifleItem;
import com.villagerwarfare.item.attachment.AttachmentType;
import com.villagerwarfare.item.attachment.OpticStyle;
import com.villagerwarfare.menu.WeaponModMenu;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.List;
import java.util.stream.Stream;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;
import org.jetbrains.annotations.Nullable;

/**
 * Captures structured client telemetry (screen, player kinematics, firearms & attachments,
 * ADS optics telemetry, action bar feedback, container slots, and nearby entities) for external agents.
 */
public final class DevTelemetrySnapshot {
    public record TimedMessage(String text, long gameTime, long timestampMs) {
    }

    private record SaveEntry(String folderName, long lastModifiedMs) {
    }

    public static JsonObject capture(
            Minecraft mc,
            long clientTick,
            boolean sessionActive,
            @Nullable TimedMessage lastActionBar,
            Deque<TimedMessage> recentMessages
    ) {
        JsonObject root = new JsonObject();
        root.addProperty("protocolVersion", 1);
        root.addProperty("timestampMs", System.currentTimeMillis());
        root.addProperty("clientTick", clientTick);
        root.addProperty("sessionActive", sessionActive);
        root.addProperty("pauseOnLostFocus", mc.options.pauseOnLostFocus);
        root.addProperty("windowActive", mc.isWindowActive());
        root.addProperty("paused", mc.isPaused());

        JsonObject windowObj = new JsonObject();
        windowObj.addProperty("width", mc.getWindow().getWidth());
        windowObj.addProperty("height", mc.getWindow().getHeight());
        windowObj.addProperty("guiWidth", mc.getWindow().getGuiScaledWidth());
        windowObj.addProperty("guiHeight", mc.getWindow().getGuiScaledHeight());
        root.add("window", windowObj);

        Screen screen = mc.screen;
        if (screen == null) {
            root.add("screen", JsonNull.INSTANCE);
        } else {
            JsonObject screenObj = new JsonObject();
            screenObj.addProperty("className", screen.getClass().getName());
            screenObj.addProperty("simpleName", screen.getClass().getSimpleName());
            screenObj.addProperty("title", screen.getTitle().getString());
            root.add("screen", screenObj);
        }

        if (lastActionBar == null) {
            root.add("lastActionBar", JsonNull.INSTANCE);
        } else {
            JsonObject ab = new JsonObject();
            ab.addProperty("text", lastActionBar.text());
            ab.addProperty("gameTime", lastActionBar.gameTime());
            ab.addProperty("timestampMs", lastActionBar.timestampMs());
            root.add("lastActionBar", ab);
        }

        JsonArray msgArr = new JsonArray();
        for (TimedMessage msg : recentMessages) {
            JsonObject m = new JsonObject();
            m.addProperty("text", msg.text());
            m.addProperty("gameTime", msg.gameTime());
            m.addProperty("timestampMs", msg.timestampMs());
            msgArr.add(m);
        }
        root.add("recentMessages", msgArr);

        LocalPlayer player = mc.player;
        ClientLevel level = mc.level;
        boolean inWorld = player != null && level != null;
        root.addProperty("inWorld", inWorld);

        if (!inWorld) {
            root.add("availableWorlds", listAvailableWorlds(mc));
            return root;
        }

        root.addProperty("dimension", level.dimension().location().toString());
        root.addProperty("gameTime", level.getGameTime());
        root.addProperty("cameraType", mc.options.getCameraType().name());

        root.add("player", capturePlayer(mc, player, level.getGameTime()));
        root.add("ads", captureAdsState());
        root.add("crosshairTarget", captureHitResult(mc, player, level));
        root.add("nearbyEntities", captureNearbyEntities(player, level));

        if (screen instanceof AbstractContainerScreen<?> containerScreen) {
            root.add("activeContainer", captureContainer(containerScreen, player.getInventory()));
        } else {
            root.add("activeContainer", JsonNull.INSTANCE);
        }

        return root;
    }

    public static List<String> getSortedSaveFolders(Minecraft mc) {
        Path savesDir = mc.getLevelSource().getBaseDir();
        if (!Files.isDirectory(savesDir)) {
            return List.of();
        }
        List<SaveEntry> entries = new ArrayList<>();
        try (Stream<Path> stream = Files.list(savesDir)) {
            for (Path dir : stream.toList()) {
                if (!Files.isDirectory(dir)) {
                    continue;
                }
                Path levelDat = dir.resolve("level.dat");
                if (Files.isRegularFile(levelDat)) {
                    long mtime = 0L;
                    try {
                        mtime = Files.getLastModifiedTime(levelDat).toMillis();
                    } catch (IOException ignored) {
                    }
                    entries.add(new SaveEntry(dir.getFileName().toString(), mtime));
                }
            }
        } catch (IOException ignored) {
            return List.of();
        }
        entries.sort(Comparator.comparingLong(SaveEntry::lastModifiedMs).reversed());
        return entries.stream().map(SaveEntry::folderName).toList();
    }

    private static JsonArray listAvailableWorlds(Minecraft mc) {
        JsonArray arr = new JsonArray();
        for (String name : getSortedSaveFolders(mc)) {
            arr.add(name);
        }
        return arr;
    }

    private static JsonObject capturePlayer(Minecraft mc, LocalPlayer player, long gameTime) {
        JsonObject p = new JsonObject();
        p.add("pos", vecArray(player.getX(), player.getY(), player.getZ()));
        p.add("vel", vecArray(player.getDeltaMovement().x, player.getDeltaMovement().y, player.getDeltaMovement().z));
        p.addProperty("yaw", round2(player.getYRot()));
        p.addProperty("pitch", round2(player.getXRot()));
        p.addProperty("yHeadRot", round2(player.getYHeadRot()));
        p.addProperty("health", round2(player.getHealth()));
        p.addProperty("maxHealth", round2(player.getMaxHealth()));
        p.addProperty("isSneaking", player.isCrouching());
        p.addProperty("isSprinting", player.isSprinting());
        p.addProperty("onGround", player.onGround());
        if (mc.gameMode != null) {
            p.addProperty("gameMode", mc.gameMode.getPlayerMode().getName());
        }

        Inventory inv = player.getInventory();
        p.addProperty("selectedHotbarSlot", inv.selected);
        p.add("mainHand", summarizeItem(player.getMainHandItem(), gameTime));
        p.add("offHand", summarizeItem(player.getOffhandItem(), gameTime));

        JsonArray hotbar = new JsonArray();
        for (int i = 0; i < 9; i++) {
            ItemStack stack = inv.getItem(i);
            if (!stack.isEmpty()) {
                JsonObject slotObj = new JsonObject();
                slotObj.addProperty("slot", i);
                slotObj.addProperty("id", BuiltInRegistries.ITEM.getKey(stack.getItem()).toString());
                slotObj.addProperty("count", stack.getCount());
                hotbar.add(slotObj);
            }
        }
        p.add("hotbar", hotbar);

        JsonArray modInv = new JsonArray();
        for (int i = 0; i < Math.min(36, inv.getContainerSize()); i++) {
            ItemStack stack = inv.getItem(i);
            if (!stack.isEmpty()) {
                ResourceLocation key = BuiltInRegistries.ITEM.getKey(stack.getItem());
                if (VillagerWarfareMod.MOD_ID.equals(key.getNamespace())) {
                    JsonObject entry = new JsonObject();
                    entry.addProperty("invSlot", i);
                    entry.addProperty("id", key.toString());
                    entry.addProperty("count", stack.getCount());
                    modInv.add(entry);
                }
            }
        }
        p.add("modInventory", modInv);
        return p;
    }

    private static JsonObject summarizeItem(ItemStack stack, long gameTime) {
        JsonObject obj = new JsonObject();
        if (stack.isEmpty()) {
            obj.addProperty("empty", true);
            return obj;
        }
        obj.addProperty("empty", false);
        obj.addProperty("id", BuiltInRegistries.ITEM.getKey(stack.getItem()).toString());
        obj.addProperty("count", stack.getCount());
        obj.addProperty("displayName", stack.getHoverName().getString());

        if (stack.getItem() instanceof AssaultRifleItem) {
            JsonObject firearm = new JsonObject();
            firearm.addProperty("ammo", AssaultRifleItem.getAmmo(stack));
            firearm.addProperty("maxMag", AssaultRifleItem.getMagazineSize(stack));
            firearm.addProperty("reloading", AssaultRifleItem.isReloading(stack, gameTime));
            OpticStyle optic = AssaultRifleItem.getOpticStyle(stack);
            firearm.addProperty("optic", optic != null ? optic.name() : null);
            firearm.addProperty("opticItem", itemIdOrNull(AssaultRifleItem.getAttachmentStack(stack, AttachmentType.OPTIC)));
            firearm.addProperty("muzzleItem", itemIdOrNull(AssaultRifleItem.getAttachmentStack(stack, AttachmentType.MUZZLE)));
            firearm.addProperty("magazineItem", itemIdOrNull(AssaultRifleItem.getAttachmentStack(stack, AttachmentType.MAGAZINE)));
            firearm.addProperty("suppressed", AssaultRifleItem.isSuppressed(stack));
            firearm.addProperty("extendedMag", AssaultRifleItem.hasExtendedMag(stack));
            firearm.addProperty("modelState", AssaultRifleItem.getModelState(stack));
            obj.add("firearm", firearm);
        }
        return obj;
    }

    @Nullable
    private static String itemIdOrNull(ItemStack stack) {
        return stack.isEmpty() ? null : BuiltInRegistries.ITEM.getKey(stack.getItem()).toString();
    }

    private static JsonObject captureAdsState() {
        JsonObject ads = new JsonObject();
        ads.addProperty("progress", round3(ClientInputHandler.getInterpolatedAdsProgress(1.0F)));
        OpticStyle activeOptic = ClientInputHandler.getActiveOptic();
        ads.addProperty("activeOptic", activeOptic != null ? activeOptic.name() : null);
        ads.addProperty("holdingBreath", ClientInputHandler.isHoldingBreath());
        ads.addProperty("breathStamina", round3(ClientInputHandler.getBreathStamina()));
        ads.addProperty("breathExhausted", ClientInputHandler.isBreathExhausted());
        ads.addProperty("measuredRangeMeters", ClientInputHandler.getMeasuredRangeMeters());
        ads.addProperty("scopeRecoilKick", round3(ClientInputHandler.getScopeRecoilKick()));
        return ads;
    }

    private static JsonObject captureHitResult(Minecraft mc, LocalPlayer player, ClientLevel level) {
        JsonObject target = new JsonObject();
        HitResult hit = mc.hitResult;
        if (hit == null || hit.getType() == HitResult.Type.MISS) {
            target.addProperty("type", "MISS");
            return target;
        }
        target.addProperty("type", hit.getType().name());
        target.addProperty("distance", round2(player.getEyePosition().distanceTo(hit.getLocation())));
        if (hit instanceof BlockHitResult bhr) {
            BlockPos pos = bhr.getBlockPos();
            JsonArray posArr = new JsonArray();
            posArr.add(pos.getX());
            posArr.add(pos.getY());
            posArr.add(pos.getZ());
            target.add("blockPos", posArr);
            target.addProperty("direction", bhr.getDirection().getName());
            target.addProperty("blockId", BuiltInRegistries.BLOCK.getKey(level.getBlockState(pos).getBlock()).toString());
        } else if (hit instanceof EntityHitResult ehr) {
            Entity e = ehr.getEntity();
            target.addProperty("entityId", e.getId());
            target.addProperty("entityType", BuiltInRegistries.ENTITY_TYPE.getKey(e.getType()).toString());
            target.addProperty("entityName", e.getName().getString());
        }
        return target;
    }

    private static JsonArray captureNearbyEntities(LocalPlayer player, ClientLevel level) {
        AABB box = player.getBoundingBox().inflate(48.0D);
        List<Entity> candidates = level.getEntities(player, box, e -> e != player && e.isAlive());
        candidates.sort(Comparator.comparingDouble(player::distanceToSqr));

        JsonArray arr = new JsonArray();
        int limit = Math.min(24, candidates.size());
        for (int i = 0; i < limit; i++) {
            Entity e = candidates.get(i);
            ResourceLocation typeId = BuiltInRegistries.ENTITY_TYPE.getKey(e.getType());
            JsonObject obj = new JsonObject();
            obj.addProperty("id", e.getId());
            obj.addProperty("type", typeId.toString());
            obj.addProperty("name", e.getName().getString());
            obj.add("pos", vecArray(e.getX(), e.getY(), e.getZ()));
            obj.addProperty("distance", round2(player.distanceTo(e)));
            obj.addProperty("yaw", round2(e.getYRot()));
            obj.addProperty("yHeadRot", round2(e.getYHeadRot()));
            obj.addProperty("pitch", round2(e.getXRot()));
            obj.addProperty("isAlive", e.isAlive());
            obj.addProperty("isModEntity", VillagerWarfareMod.MOD_ID.equals(typeId.getNamespace()));
            if (e instanceof LivingEntity living) {
                obj.addProperty("yBodyRot", round2(living.yBodyRot));
                obj.addProperty("health", round2(living.getHealth()));
                obj.addProperty("maxHealth", round2(living.getMaxHealth()));
            }
            JsonArray tagsArr = new JsonArray();
            for (UnitTag tag : UnitTagHelper.getDisplayTags(e)) {
                tagsArr.add(tag.id());
            }
            obj.add("tags", tagsArr);
            arr.add(obj);
        }
        return arr;
    }

    private static JsonObject captureContainer(AbstractContainerScreen<?> screen, Inventory playerInv) {
        AbstractContainerMenu menu = screen.getMenu();
        JsonObject container = new JsonObject();
        container.addProperty("containerId", menu.containerId);
        container.addProperty("screenClass", screen.getClass().getSimpleName());
        ItemStack carried = menu.getCarried();
        if (carried.isEmpty()) {
            container.add("carried", JsonNull.INSTANCE);
        } else {
            JsonObject c = new JsonObject();
            c.addProperty("id", BuiltInRegistries.ITEM.getKey(carried.getItem()).toString());
            c.addProperty("count", carried.getCount());
            container.add("carried", c);
        }

        JsonArray slotsArr = new JsonArray();
        boolean isWeaponMod = menu instanceof WeaponModMenu;
        for (int i = 0; i < menu.slots.size(); i++) {
            Slot slot = menu.slots.get(i);
            ItemStack stack = slot.getItem();
            boolean alwaysInclude = isWeaponMod && i < WeaponModMenu.ATTACHMENT_COUNT;
            if (!alwaysInclude && stack.isEmpty()) {
                continue;
            }
            JsonObject s = new JsonObject();
            s.addProperty("menuIndex", i);
            s.addProperty("containerSlotIndex", slot.getSlotIndex());
            s.addProperty("x", slot.x);
            s.addProperty("y", slot.y);
            s.addProperty("isPlayerInventory", slot.container == playerInv);
            if (stack.isEmpty()) {
                s.add("itemId", JsonNull.INSTANCE);
                s.addProperty("count", 0);
            } else {
                s.addProperty("itemId", BuiltInRegistries.ITEM.getKey(stack.getItem()).toString());
                s.addProperty("count", stack.getCount());
            }
            slotsArr.add(s);
        }
        container.add("slots", slotsArr);
        return container;
    }

    private static JsonArray vecArray(double x, double y, double z) {
        JsonArray arr = new JsonArray();
        arr.add(round3(x));
        arr.add(round3(y));
        arr.add(round3(z));
        return arr;
    }

    private static double round2(double v) {
        return Math.round(v * 100.0D) / 100.0D;
    }

    private static double round3(double v) {
        return Math.round(v * 1000.0D) / 1000.0D;
    }

    private DevTelemetrySnapshot() {
    }
}
