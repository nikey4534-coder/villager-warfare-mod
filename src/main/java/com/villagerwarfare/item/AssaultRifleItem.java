package com.villagerwarfare.item;

import com.villagerwarfare.combat.RaycastHelper;
import com.villagerwarfare.combat.WeaponTooltipHelper;
import com.villagerwarfare.entity.projectile.ShellStats;
import com.villagerwarfare.item.attachment.AttachmentType;
import com.villagerwarfare.item.attachment.OpticStyle;
import com.villagerwarfare.item.attachment.WeaponAttachmentItem;
import org.jetbrains.annotations.Nullable;
import java.util.List;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

/**
 * Player-usable Standard Assault Rifle (制式突击步枪):
 * Left-Click full-auto/tap hitscan at 500 RPM, 3.75 damage, 150-block range,
 * Right-Click precision ADS aim (0.7° ADS vs 14.0° wide hip-fire), 30/45-round modular magazine,
 * optic/suppressor/extended-mag attachment support, and 1.9s reload.
 */
public class AssaultRifleItem extends Item implements IFirearmItem, IModifiableWeapon {
    public static final int BASE_MAGAZINE_SIZE = 30;
    public static final int MAGAZINE_SIZE = BASE_MAGAZINE_SIZE;
    public static final int FIRE_RATE_RPM = 500;
    private static final int FIRE_ACCUM_NUM = 5;
    private static final int FIRE_ACCUM_DENOM = 12; // 5/12 rounds/tick = 8.333 rounds/sec = exact 500 RPM
    public static final int RELOAD_TICKS = 38;       // 1.9 seconds

    private static final String TAG_AMMO = "Ammo";
    private static final String TAG_LAST_FIRE_TICK = "LastFireTick";
    private static final String TAG_FIRE_ACCUM = "FireAccum";
    private static final String TAG_RELOAD_START_TICK = "ReloadStartTick";
    private static final String TAG_RELOAD_END_TICK = "ReloadEndTick";
    private static final String TAG_MOD_OPTIC = "ModOptic";
    private static final String TAG_MOD_MUZZLE = "ModMuzzle";
    private static final String TAG_MOD_MAGAZINE = "ModMagazine";

    private static long lastClientRecoilTick = -100L;
    private static int clientRecoilAccum = 0;

    public AssaultRifleItem(Properties properties) {
        super(properties);
    }

    private static String attachmentTagKey(AttachmentType type) {
        return switch (type) {
            case OPTIC -> TAG_MOD_OPTIC;
            case MUZZLE -> TAG_MOD_MUZZLE;
            case MAGAZINE -> TAG_MOD_MAGAZINE;
        };
    }

    public static ItemStack getAttachmentStack(ItemStack weaponStack, AttachmentType type) {
        CompoundTag tag = weaponStack.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).copyTag();
        String idStr = tag.getString(attachmentTagKey(type));
        if (idStr.isEmpty()) {
            return ItemStack.EMPTY;
        }
        ResourceLocation id = ResourceLocation.tryParse(idStr);
        if (id == null) {
            return ItemStack.EMPTY;
        }
        Item item = BuiltInRegistries.ITEM.get(id);
        if (item instanceof WeaponAttachmentItem attachment && attachment.getSlotType() == type) {
            return new ItemStack(attachment);
        }
        return ItemStack.EMPTY;
    }

    public static int getMagazineSize(ItemStack stack) {
        ItemStack mag = getAttachmentStack(stack, AttachmentType.MAGAZINE);
        if (mag.getItem() instanceof WeaponAttachmentItem attachment) {
            return Math.max(BASE_MAGAZINE_SIZE, BASE_MAGAZINE_SIZE + attachment.getBonusMagazineSize());
        }
        return BASE_MAGAZINE_SIZE;
    }

    public static boolean isSuppressed(ItemStack stack) {
        ItemStack muzzle = getAttachmentStack(stack, AttachmentType.MUZZLE);
        return muzzle.getItem() instanceof WeaponAttachmentItem attachment && attachment.isSuppressed();
    }

    public static boolean hasExtendedMag(ItemStack stack) {
        return getMagazineSize(stack) > BASE_MAGAZINE_SIZE;
    }

    @Nullable
    public static OpticStyle getOpticStyle(ItemStack stack) {
        ItemStack optic = getAttachmentStack(stack, AttachmentType.OPTIC);
        if (optic.getItem() instanceof WeaponAttachmentItem attachment) {
            return attachment.getOpticStyle();
        }
        return null;
    }

    public static boolean hasOpticEquipped(ItemStack stack) {
        return getOpticStyle(stack) != null;
    }

    public static float getSpreadMultiplier(ItemStack stack) {
        return getSpreadMultiplier(stack, false);
    }

    public static float getSpreadMultiplier(ItemStack stack, boolean ads) {
        float mul = 1.0F;
        for (AttachmentType type : AttachmentType.values()) {
            // Optics only tighten precision ADS spread, never hip-fire spread.
            if (!ads && type == AttachmentType.OPTIC) {
                continue;
            }
            if (getAttachmentStack(stack, type).getItem() instanceof WeaponAttachmentItem attachment) {
                mul *= attachment.getSpreadMultiplier();
            }
        }
        return mul;
    }

    public static float getHipSpreadDegreesStatic(ItemStack stack) {
        return ShellStats.ASSAULT_RIFLE_HIP.spreadDegrees() * getSpreadMultiplier(stack, false);
    }

    public static float getAdsSpreadDegreesStatic(ItemStack stack) {
        return ShellStats.ASSAULT_RIFLE_ADS.spreadDegrees() * getSpreadMultiplier(stack, true);
    }

    public static float getRecoilMultiplier(ItemStack stack) {
        float mul = 1.0F;
        for (AttachmentType type : AttachmentType.values()) {
            if (getAttachmentStack(stack, type).getItem() instanceof WeaponAttachmentItem attachment) {
                mul *= attachment.getRecoilMultiplier();
            }
        }
        return mul;
    }

    /**
     * Model override selector for {@code villagerwarfare:mod_state}:
     * {@code opticCode * 4 + (extMag ? 2 : 0) + (suppressed ? 1 : 0)}, encoding all 16 combinations.
     */
    public static float getModelState(ItemStack stack) {
        OpticStyle optic = getOpticStyle(stack);
        int opticCode = 0;
        if (optic == OpticStyle.HOLO_1X) {
            opticCode = 1;
        } else if (optic == OpticStyle.ACOG_4X) {
            opticCode = 2;
        } else if (optic == OpticStyle.SNIPER_8X) {
            opticCode = 3;
        }
        int base = (isSuppressed(stack) ? 1 : 0) + (hasExtendedMag(stack) ? 2 : 0);
        return (float) (opticCode * 4 + base);
    }

    public static int getAmmo(ItemStack stack) {
        int maxMag = getMagazineSize(stack);
        CompoundTag tag = stack.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).copyTag();
        return tag.contains(TAG_AMMO) ? Mth.clamp(tag.getInt(TAG_AMMO), 0, maxMag) : maxMag;
    }

    private static long getLastFireTick(ItemStack stack) {
        CompoundTag tag = stack.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).copyTag();
        return tag.contains(TAG_LAST_FIRE_TICK) ? tag.getLong(TAG_LAST_FIRE_TICK) : -100L;
    }

    private static int getFireAccum(ItemStack stack) {
        CompoundTag tag = stack.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).copyTag();
        return tag.contains(TAG_FIRE_ACCUM) ? Mth.clamp(tag.getInt(TAG_FIRE_ACCUM), 0, FIRE_ACCUM_DENOM - 1) : 0;
    }

    private static long getReloadStartTick(ItemStack stack) {
        return stack.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).copyTag().getLong(TAG_RELOAD_START_TICK);
    }

    private static long getReloadEndTick(ItemStack stack) {
        return stack.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).copyTag().getLong(TAG_RELOAD_END_TICK);
    }

    public static boolean isReloading(ItemStack stack, long gameTime) {
        long end = getReloadEndTick(stack);
        return end > 0L && gameTime < end;
    }

    @Override
    public boolean shouldCauseReequipAnimation(ItemStack oldStack, ItemStack newStack, boolean slotChanged) {
        return slotChanged;
    }

    @Override
    public boolean canAttackBlock(BlockState state, Level level, BlockPos pos, Player player) {
        return false;
    }

    @Override
    public boolean onLeftClickEntity(ItemStack stack, Player player, Entity entity) {
        return true;
    }

    @Override
    public boolean onEntitySwing(ItemStack stack, LivingEntity entity, InteractionHand hand) {
        return hand == InteractionHand.MAIN_HAND;
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand usedHand) {
        return InteractionResultHolder.pass(player.getItemInHand(usedHand));
    }

    @Override
    @Nullable
    public OpticStyle getInstalledOptic(ItemStack stack) {
        return getOpticStyle(stack);
    }

    @Override
    public boolean canAimDownSights(ItemStack stack, long gameTime) {
        return hasOpticEquipped(stack) && !isReloading(stack, gameTime);
    }

    @Override
    public float getHipSpreadDegrees(ItemStack stack) {
        return getHipSpreadDegreesStatic(stack);
    }

    @Override
    public float getAdsSpreadDegrees(ItemStack stack) {
        return getAdsSpreadDegreesStatic(stack);
    }

    @Override
    public boolean supportsAttachment(WeaponAttachmentItem attachment) {
        return attachment.getSlotType() == AttachmentType.OPTIC
                || attachment.getSlotType() == AttachmentType.MUZZLE
                || attachment.getSlotType() == AttachmentType.MAGAZINE;
    }

    @Override
    public ItemStack getInstalledAttachment(ItemStack weaponStack, AttachmentType type) {
        return getAttachmentStack(weaponStack, type);
    }

    @Override
    public void setInstalledAttachment(ItemStack weaponStack, AttachmentType type, ItemStack attachmentStack) {
        int prevMax = getMagazineSize(weaponStack);
        String key = attachmentTagKey(type);
        String newId = "";
        if (!attachmentStack.isEmpty()
                && attachmentStack.getItem() instanceof WeaponAttachmentItem attachment
                && attachment.getSlotType() == type
                && this.supportsAttachment(attachment)) {
            newId = BuiltInRegistries.ITEM.getKey(attachment).toString();
        }
        final String encodedId = newId;
        CustomData.update(DataComponents.CUSTOM_DATA, weaponStack, tag -> tag.putString(key, encodedId));

        int newMax = getMagazineSize(weaponStack);
        if (type == AttachmentType.MAGAZINE && newMax != prevMax) {
            CustomData.update(DataComponents.CUSTOM_DATA, weaponStack, tag -> {
                int current = tag.contains(TAG_AMMO) ? tag.getInt(TAG_AMMO) : prevMax;
                tag.putInt(TAG_AMMO, Mth.clamp(current, 0, newMax));
                tag.putLong(TAG_RELOAD_START_TICK, 0L);
                tag.putLong(TAG_RELOAD_END_TICK, 0L);
            });
        }
    }

    @Override
    public void onFirearmClientRecoilTick(Player player, ItemStack stack, boolean aiming) {
        long now = player.level().getGameTime();
        if (getAmmo(stack) <= 0 || isReloading(stack, now)) {
            return;
        }
        int nextAccum = nextCadenceAccumOrCooldown(now - lastClientRecoilTick, clientRecoilAccum);
        if (nextAccum >= 0) {
            lastClientRecoilTick = now;
            clientRecoilAccum = nextAccum;
            boolean ads = aiming && hasOpticEquipped(stack);
            float recoilScale = getRecoilMultiplier(stack);
            float pitchKick = (ads ? 0.28F : 0.55F) * recoilScale;
            float yawKick = (player.getRandom().nextFloat() - 0.5F) * (ads ? 0.18F : 0.36F) * recoilScale;
            player.setXRot(Mth.clamp(player.getXRot() - pitchKick, -90.0F, 90.0F));
            player.setYRot(player.getYRot() + yawKick);
        }
    }

    @Override
    public void onFirearmTriggerTick(ServerPlayer player, ItemStack stack, boolean aiming) {
        ServerLevel serverLevel = player.serverLevel();
        long now = serverLevel.getGameTime();
        if (isReloading(stack, now)) {
            return;
        }
        int ammo = getAmmo(stack);
        if (ammo <= 0) {
            this.startReload(serverLevel, player, stack);
            return;
        }

        int nextAccum = nextCadenceAccumOrCooldown(now - getLastFireTick(stack), getFireAccum(stack));
        if (nextAccum < 0) {
            return;
        }

        int newAmmo = ammo - 1;
        int maxMag = getMagazineSize(stack);
        CustomData.update(DataComponents.CUSTOM_DATA, stack, tag -> {
            tag.putInt(TAG_AMMO, newAmmo);
            tag.putLong(TAG_LAST_FIRE_TICK, now);
            tag.putInt(TAG_FIRE_ACCUM, nextAccum);
        });

        boolean ads = aiming && hasOpticEquipped(stack);
        ShellStats baseStats = ads ? ShellStats.ASSAULT_RIFLE_ADS : ShellStats.ASSAULT_RIFLE_HIP;
        ShellStats stats = baseStats.withSpreadMultiplier(getSpreadMultiplier(stack, ads));
        boolean suppressed = isSuppressed(stack);

        Vec3 eye = player.getEyePosition();
        Vec3 look = player.getLookAngle().normalize();
        Vec3 rayEnd = eye.add(look.scale(stats.speedOrRange()));
        RaycastHelper.RayHitResult aimHit = RaycastHelper.raycastStep(
                serverLevel,
                eye,
                rayEnd,
                candidate -> RaycastHelper.canHit(player, candidate),
                null,
                0.12D
        );
        Vec3 aimPoint = aimHit.hitPos();

        double sideSign = player.getMainArm() == HumanoidArm.RIGHT ? 1.0D : -1.0D;
        Vec3 right = look.cross(new Vec3(0.0D, 1.0D, 0.0D));
        right = right.lengthSqr() > 1.0E-5D ? right.normalize() : new Vec3(1.0D, 0.0D, 0.0D);
        Vec3 up = right.cross(look).normalize();
        Vec3 muzzlePos = eye.add(look.scale(0.88D)).add(right.scale(sideSign * 0.22D)).add(up.scale(-0.14D));
        Vec3 shotDir = eye.distanceToSqr(aimPoint) > 1.2D ? aimPoint.subtract(muzzlePos).normalize() : look;

        RaycastHelper.fireHitscan(serverLevel, player, muzzlePos, shotDir, stats, 1, !suppressed);

        if (suppressed) {
            serverLevel.playSound(
                    null,
                    muzzlePos.x,
                    muzzlePos.y,
                    muzzlePos.z,
                    SoundEvents.CROSSBOW_SHOOT,
                    SoundSource.PLAYERS,
                    0.38F,
                    1.85F + player.getRandom().nextFloat() * 0.12F
            );
            serverLevel.playSound(
                    null,
                    muzzlePos.x,
                    muzzlePos.y,
                    muzzlePos.z,
                    SoundEvents.FIRE_EXTINGUISH,
                    SoundSource.PLAYERS,
                    0.18F,
                    2.15F
            );
        } else {
            serverLevel.playSound(
                    null,
                    muzzlePos.x,
                    muzzlePos.y,
                    muzzlePos.z,
                    SoundEvents.FIREWORK_ROCKET_BLAST,
                    SoundSource.PLAYERS,
                    1.15F,
                    1.42F + player.getRandom().nextFloat() * 0.14F
            );
            serverLevel.playSound(
                    null,
                    muzzlePos.x,
                    muzzlePos.y,
                    muzzlePos.z,
                    SoundEvents.GENERIC_EXPLODE.value(),
                    SoundSource.PLAYERS,
                    0.25F,
                    2.05F
            );
        }

        if (newAmmo <= 0) {
            this.startReload(serverLevel, player, stack);
        } else {
            player.displayClientMessage(
                    Component.translatable(
                            ads ? "message.villagerwarfare.rifle_ammo_ads" : "message.villagerwarfare.rifle_ammo",
                            newAmmo,
                            maxMag
                    ),
                    true
            );
        }
    }

    @Override
    public void onFirearmManualReload(ServerPlayer player, ItemStack stack) {
        if (!isReloading(stack, player.serverLevel().getGameTime()) && getAmmo(stack) < getMagazineSize(stack)) {
            this.startReload(player.serverLevel(), player, stack);
        }
    }

    /**
     * Exact 500 RPM cadence check (5/12 rounds/tick): returns the next remainder accumulator [0..11]
     * if ready to fire after {@code elapsed} ticks, or -1 if still cooling down.
     */
    private static int nextCadenceAccumOrCooldown(long elapsed, int currentAccum) {
        int neededTicks = (FIRE_ACCUM_DENOM - currentAccum + FIRE_ACCUM_NUM - 1) / FIRE_ACCUM_NUM;
        if (elapsed < neededTicks) {
            return -1;
        }
        return elapsed == neededTicks
                ? currentAccum + (int) elapsed * FIRE_ACCUM_NUM - FIRE_ACCUM_DENOM
                : 0;
    }

    @Override
    public void inventoryTick(ItemStack stack, Level level, Entity entity, int slotId, boolean isSelected) {
        if (level.isClientSide || !(entity instanceof Player player)) {
            return;
        }
        long end = getReloadEndTick(stack);
        if (end <= 0L) {
            return;
        }

        long now = level.getGameTime();
        boolean held = isSelected || player.getOffhandItem() == stack;
        if (!held) {
            CustomData.update(DataComponents.CUSTOM_DATA, stack, tag -> {
                tag.putLong(TAG_RELOAD_START_TICK, 0L);
                tag.putLong(TAG_RELOAD_END_TICK, 0L);
            });
            player.getCooldowns().removeCooldown(this);
            return;
        }

        if (now >= end) {
            int maxMag = getMagazineSize(stack);
            CustomData.update(DataComponents.CUSTOM_DATA, stack, tag -> {
                tag.putInt(TAG_AMMO, maxMag);
                tag.putInt(TAG_FIRE_ACCUM, 0);
                tag.putLong(TAG_RELOAD_START_TICK, 0L);
                tag.putLong(TAG_RELOAD_END_TICK, 0L);
            });
            level.playSound(
                    null,
                    player.getX(),
                    player.getEyeY(),
                    player.getZ(),
                    SoundEvents.IRON_TRAPDOOR_CLOSE,
                    SoundSource.PLAYERS,
                    0.75F,
                    1.6F
            );
            level.playSound(
                    null,
                    player.getX(),
                    player.getEyeY(),
                    player.getZ(),
                    SoundEvents.LEVER_CLICK,
                    SoundSource.PLAYERS,
                    0.55F,
                    1.4F
            );
            player.displayClientMessage(
                    Component.translatable("message.villagerwarfare.rifle_reloaded", maxMag, maxMag),
                    true
            );
        } else if (now % 4L == 0L) {
            long start = getReloadStartTick(stack);
            int pct = Mth.clamp((int) Math.round(((now - start) / (double) RELOAD_TICKS) * 100.0D), 0, 99);
            player.displayClientMessage(
                    Component.translatable("message.villagerwarfare.rifle_reloading", pct),
                    true
            );
        }
    }

    public static void tryManualReload(ServerPlayer player) {
        ItemStack main = player.getMainHandItem();
        if (main.getItem() instanceof IFirearmItem firearm) {
            firearm.onFirearmManualReload(player, main);
            return;
        }
        ItemStack off = player.getOffhandItem();
        if (off.getItem() instanceof IFirearmItem firearm) {
            firearm.onFirearmManualReload(player, off);
        }
    }

    private void startReload(ServerLevel level, Player player, ItemStack stack) {
        long now = level.getGameTime();
        if (isReloading(stack, now)) {
            return;
        }
        CustomData.update(DataComponents.CUSTOM_DATA, stack, tag -> {
            tag.putInt(TAG_FIRE_ACCUM, 0);
            tag.putLong(TAG_RELOAD_START_TICK, now);
            tag.putLong(TAG_RELOAD_END_TICK, now + RELOAD_TICKS);
        });
        player.getCooldowns().addCooldown(this, RELOAD_TICKS);
        level.playSound(
                null,
                player.getX(),
                player.getEyeY(),
                player.getZ(),
                SoundEvents.IRON_TRAPDOOR_OPEN,
                SoundSource.PLAYERS,
                0.7F,
                1.5F
        );
        player.displayClientMessage(Component.translatable("message.villagerwarfare.rifle_reloading", 0), true);
    }

    @Override
    public boolean isBarVisible(ItemStack stack) {
        return true;
    }

    @Override
    public int getBarWidth(ItemStack stack) {
        return Math.round(13.0F * getAmmo(stack) / (float) getMagazineSize(stack));
    }

    @Override
    public int getBarColor(ItemStack stack) {
        float ratio = getAmmo(stack) / (float) getMagazineSize(stack);
        if (ratio >= 0.5F) {
            return 0x34FFB9;
        }
        if (ratio >= 0.2F) {
            return 0xFFD966;
        }
        return 0xFF5555;
    }

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> tooltipComponents, TooltipFlag tooltipFlag) {
        int maxMag = getMagazineSize(stack);
        tooltipComponents.add(Component.translatable("item.villagerwarfare.assault_rifle.stats", maxMag).withStyle(ChatFormatting.GOLD));
        tooltipComponents.add(Component.translatable("item.villagerwarfare.assault_rifle.desc").withStyle(ChatFormatting.GRAY));
        tooltipComponents.add(Component.translatable("message.villagerwarfare.rifle_ammo", getAmmo(stack), maxMag)
                .withStyle(ChatFormatting.AQUA));
        ItemStack optic = getAttachmentStack(stack, AttachmentType.OPTIC);
        ItemStack muzzle = getAttachmentStack(stack, AttachmentType.MUZZLE);
        ItemStack magazine = getAttachmentStack(stack, AttachmentType.MAGAZINE);
        tooltipComponents.add(
                Component.translatable(
                        "tooltip.villagerwarfare.installed_optic",
                        optic.isEmpty() ? Component.translatable("tooltip.villagerwarfare.optic_empty_no_ads") : optic.getHoverName()
                ).withStyle(optic.isEmpty() ? ChatFormatting.RED : ChatFormatting.GREEN)
        );
        tooltipComponents.add(
                Component.translatable(
                        "tooltip.villagerwarfare.installed_muzzle",
                        muzzle.isEmpty() ? Component.translatable("tooltip.villagerwarfare.slot_empty") : muzzle.getHoverName()
                ).withStyle(muzzle.isEmpty() ? ChatFormatting.DARK_GRAY : ChatFormatting.GREEN)
        );
        tooltipComponents.add(
                Component.translatable(
                        "tooltip.villagerwarfare.installed_magazine",
                        magazine.isEmpty() ? Component.translatable("tooltip.villagerwarfare.slot_empty") : magazine.getHoverName()
                ).withStyle(magazine.isEmpty() ? ChatFormatting.DARK_GRAY : ChatFormatting.GREEN)
        );
        WeaponTooltipHelper.appendWeaponDamageTooltips(tooltipComponents, ShellStats.ASSAULT_RIFLE_ADS.damageProfile());
        tooltipComponents.add(Component.translatable("tooltip.villagerwarfare.press_e_modify").withStyle(ChatFormatting.YELLOW));
    }
}
