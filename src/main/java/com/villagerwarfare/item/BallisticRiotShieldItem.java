package com.villagerwarfare.item;

import com.villagerwarfare.VillagerWarfareMod;
import com.villagerwarfare.combat.CombatFacingGuard;
import com.villagerwarfare.combat.ControlTenacityHelper;
import com.villagerwarfare.entity.common.IFactionUnit;
import com.villagerwarfare.entity.infantry.ShieldVillagerEntity;
import com.villagerwarfare.network.S2CMachineDestructionPayload;
import com.villagerwarfare.registry.ModParticles;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.ChatFormatting;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlotGroup;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.component.ItemAttributeModifiers;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import org.jetbrains.annotations.Nullable;

/**
 * 玩家可用独立重型防爆盾（Ballistic Riot Shield），完整复用 {@link ShieldVillagerEntity} 盾牌数值与判定：
 * - 独立 100.0 盾血（CustomData 浮点持久记录）；
 * - 主手或副手持握时自动提供正面 ±65°（130°）扇区防弹格挡：枪弹/箭矢/近战 100% 吸收，爆炸吸收 60%（本体承受 40%）；
 * - 穿甲/破盾（BYPASSES_SHIELD）与无视护甲伤害直接穿透；
 * - 持盾时赋予与盾兵同比例机动/韧性修正（移速 -26.7%，抗击退 +0.50）；
 * - 支持盾击（5.0 伤害 + 0.88/0.36 强击退，36 tick 冷却，2.6 格、正面 ±35°）；
 * - 盾血归零时触发 0.5 秒（10 tick）破盾硬直、飞落 3D 破盾残骸并损毁物品。
 */
public class BallisticRiotShieldItem extends Item {
    public static final float MAX_SHIELD_HP = ShieldVillagerEntity.MAX_SHIELD_HP; // 100.0F
    public static final double FRONT_ARC_COS = 0.4226D;                           // cos(65 deg) -> 130 deg frontal arc
    public static final float EXPLOSION_ABSORB_RATIO = 0.60F;
    public static final float EXPLOSION_BODY_RATIO = 0.40F;
    public static final int SHIELD_BREAK_STAGGER_TICKS = 10;                      // 0.5s stagger matching ShieldVillager
    public static final float BASH_DAMAGE = 5.0F;
    public static final double BASH_RANGE = 2.6D;
    public static final int BASH_COOLDOWN_TICKS = 36;
    private static final int BASH_WHIFF_COOLDOWN_TICKS = 12;
    private static final double HELD_SPEED_MODIFIER = (0.22D / 0.30D) - 1.0D;     // -26.67% matching 0.22 vs 0.30
    private static final double HELD_KB_RESIST_BONUS = 0.65D - 0.15D;             // +0.50 matching 0.65 vs 0.15
    private static final int RICOCHET_SOUND_COOLDOWN_TICKS = 3;

    private static final String TAG_SHIELD_HP = "ShieldHp";
    private static final ResourceLocation SPEED_MOD_ID = VillagerWarfareMod.id("riot_shield_weight");
    private static final ResourceLocation KB_MOD_ID = VillagerWarfareMod.id("riot_shield_brace_kb");

    private static final Map<UUID, Long> LAST_RICOCHET_TICK = new ConcurrentHashMap<>();

    public BallisticRiotShieldItem(Properties properties) {
        super(properties);
    }

    public static ItemAttributeModifiers createHeldAttributes() {
        return ItemAttributeModifiers.builder()
                .add(
                        Attributes.MOVEMENT_SPEED,
                        new AttributeModifier(SPEED_MOD_ID, HELD_SPEED_MODIFIER, AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL),
                        EquipmentSlotGroup.HAND
                )
                .add(
                        Attributes.KNOCKBACK_RESISTANCE,
                        new AttributeModifier(KB_MOD_ID, HELD_KB_RESIST_BONUS, AttributeModifier.Operation.ADD_VALUE),
                        EquipmentSlotGroup.HAND
                )
                .build();
    }

    public static float getShieldHp(ItemStack stack) {
        CompoundTag tag = stack.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).copyTag();
        if (!tag.contains(TAG_SHIELD_HP)) {
            return MAX_SHIELD_HP;
        }
        return Mth.clamp(tag.getFloat(TAG_SHIELD_HP), 0.0F, MAX_SHIELD_HP);
    }

    public static void setShieldHp(ItemStack stack, float hp) {
        float clamped = Mth.clamp(hp, 0.0F, MAX_SHIELD_HP);
        CustomData.update(DataComponents.CUSTOM_DATA, stack, tag -> tag.putFloat(TAG_SHIELD_HP, clamped));
    }

    @Override
    public boolean shouldCauseReequipAnimation(ItemStack oldStack, ItemStack newStack, boolean slotChanged) {
        return slotChanged;
    }

    public static boolean tryShieldBashKeybind(ServerPlayer player) {
        InteractionHand shieldHand = findActiveShieldHand(player);
        if (shieldHand == null) {
            return false;
        }
        ItemStack stack = player.getItemInHand(shieldHand);
        if (!(stack.getItem() instanceof BallisticRiotShieldItem shieldItem)) {
            return false;
        }
        if (player.getCooldowns().isOnCooldown(shieldItem)) {
            return false;
        }

        ServerLevel serverLevel = player.serverLevel();
        LivingEntity target = findFrontBashTarget(serverLevel, player);
        if (target != null) {
            shieldItem.executeShieldBash(serverLevel, player, shieldHand, target);
            return true;
        }

        // Responsive visual & audio feedback on empty-air bash with shorter whiff cooldown
        serverLevel.playSound(
                null,
                player.getX(),
                player.getY() + 1.1D,
                player.getZ(),
                SoundEvents.PLAYER_ATTACK_SWEEP,
                SoundSource.PLAYERS,
                0.55F,
                0.72F
        );
        player.swing(shieldHand, true);
        player.getCooldowns().addCooldown(shieldItem, BASH_WHIFF_COOLDOWN_TICKS);
        return false;
    }

    @Nullable
    private static LivingEntity findFrontBashTarget(ServerLevel level, Player player) {
        AABB box = player.getBoundingBox().inflate(BASH_RANGE + 0.5D, 1.2D, BASH_RANGE + 0.5D);
        List<LivingEntity> candidates = level.getEntitiesOfClass(
                LivingEntity.class,
                box,
                e -> e != player && e.isAlive() && !e.isSpectator() && !IFactionUnit.areAllied(player, e)
        );
        Vec3 forward = Vec3.directionFromRotation(0.0F, player.getYRot()).normalize();
        double minCos = Math.cos(Math.toRadians(CombatFacingGuard.DEFAULT_MELEE_MAX_ANGLE_DEG));
        LivingEntity best = null;
        double bestDistSqr = BASH_RANGE * BASH_RANGE;
        for (LivingEntity candidate : candidates) {
            double distSqr = player.distanceToSqr(candidate);
            if (distSqr > bestDistSqr) {
                continue;
            }
            Vec3 toTarget = new Vec3(candidate.getX() - player.getX(), 0.0D, candidate.getZ() - player.getZ());
            if (toTarget.lengthSqr() > 1.0E-5D && forward.dot(toTarget.normalize()) < minCos) {
                continue;
            }
            bestDistSqr = distSqr;
            best = candidate;
        }
        return best;
    }

    private void executeShieldBash(ServerLevel serverLevel, Player player, InteractionHand hand, LivingEntity target) {
        boolean hurt = target.hurt(player.damageSources().playerAttack(player), BASH_DAMAGE);
        if (hurt) {
            Vec3 pushDir = target.position().subtract(player.position());
            Vec3 horiz = new Vec3(pushDir.x, 0.0D, pushDir.z);
            if (horiz.lengthSqr() > 1.0E-4D) {
                horiz = horiz.normalize();
                ControlTenacityHelper.applyControlledImpulse(target, horiz.x * 0.88D, 0.36D, horiz.z * 0.88D);
            }
        }

        serverLevel.playSound(
                null,
                player.getX(),
                player.getY() + 1.1D,
                player.getZ(),
                SoundEvents.SHIELD_BLOCK,
                SoundSource.PLAYERS,
                1.15F,
                0.72F
        );
        serverLevel.playSound(
                null,
                player.getX(),
                player.getY() + 1.1D,
                player.getZ(),
                SoundEvents.IRON_GOLEM_ATTACK,
                SoundSource.PLAYERS,
                0.85F,
                1.05F
        );

        player.swing(hand, true);
        player.getCooldowns().addCooldown(this, BASH_COOLDOWN_TICKS);
    }

    /**
     * Global NeoForge damage listener mirroring {@link ShieldVillagerEntity#hurt(DamageSource, float)}.
     */
    public static void onLivingIncomingDamage(LivingIncomingDamageEvent event) {
        if (event.isCanceled()) {
            return;
        }
        if (!(event.getEntity() instanceof Player player) || player.isSpectator()) {
            return;
        }
        if (!(player.level() instanceof ServerLevel serverLevel)) {
            return;
        }
        float amount = event.getAmount();
        if (amount <= 0.0F) {
            return;
        }
        DamageSource source = event.getSource();
        if (!canShieldBlock(source)) {
            return;
        }

        InteractionHand shieldHand = findActiveShieldHand(player);
        if (shieldHand == null) {
            return;
        }
        ItemStack shieldStack = player.getItemInHand(shieldHand);
        if (getShieldHp(shieldStack) <= 0.0F) {
            return;
        }

        Vec3 sourcePos = resolveSourcePosition(source);
        if (sourcePos == null || !isInFrontArc(player, sourcePos)) {
            return;
        }

        if (source.is(DamageTypeTags.IS_EXPLOSION)) {
            float absorbed = amount * EXPLOSION_ABSORB_RATIO;
            float bodyDamage = amount * EXPLOSION_BODY_RATIO;
            applyShieldDamage(serverLevel, player, shieldHand, shieldStack, absorbed, true);
            event.setAmount(bodyDamage);
            return;
        }

        applyShieldDamage(serverLevel, player, shieldHand, shieldStack, amount, false);
        event.setCanceled(true);
    }

    public static void onPlayerLoggedOut(PlayerEvent.PlayerLoggedOutEvent event) {
        LAST_RICOCHET_TICK.remove(event.getEntity().getUUID());
    }

    @Nullable
    private static InteractionHand findActiveShieldHand(Player player) {
        ItemStack main = player.getMainHandItem();
        if (main.getItem() instanceof BallisticRiotShieldItem && getShieldHp(main) > 0.0F) {
            return InteractionHand.MAIN_HAND;
        }
        ItemStack off = player.getOffhandItem();
        if (off.getItem() instanceof BallisticRiotShieldItem && getShieldHp(off) > 0.0F) {
            return InteractionHand.OFF_HAND;
        }
        return null;
    }

    private static boolean canShieldBlock(DamageSource source) {
        return !source.is(DamageTypeTags.BYPASSES_INVULNERABILITY)
                && !source.is(DamageTypeTags.BYPASSES_SHIELD)
                && !source.is(DamageTypeTags.BYPASSES_ARMOR);
    }

    @Nullable
    private static Vec3 resolveSourcePosition(DamageSource source) {
        Vec3 pos = source.getSourcePosition();
        if (pos != null) {
            return pos;
        }
        if (source.getDirectEntity() != null) {
            return source.getDirectEntity().position();
        }
        if (source.getEntity() != null) {
            return source.getEntity().position();
        }
        return null;
    }

    private static boolean isInFrontArc(Player player, Vec3 sourcePos) {
        Vec3 toSource = new Vec3(sourcePos.x - player.getX(), 0.0D, sourcePos.z - player.getZ());
        if (toSource.lengthSqr() < 1.0E-5D) {
            return true;
        }
        Vec3 dirToSource = toSource.normalize();
        Vec3 playerForward = Vec3.directionFromRotation(0.0F, player.getYRot()).normalize();
        return playerForward.dot(dirToSource) >= FRONT_ARC_COS;
    }

    private static void applyShieldDamage(
            ServerLevel serverLevel,
            Player player,
            InteractionHand shieldHand,
            ItemStack shieldStack,
            float dmg,
            boolean heavyBlast
    ) {
        float nextHp = Math.max(0.0F, getShieldHp(shieldStack) - dmg);
        if (!player.getAbilities().instabuild) {
            setShieldHp(shieldStack, nextHp);
        }

        Vec3 facing = Vec3.directionFromRotation(0.0F, player.getYRot()).normalize();
        Vec3 shieldFace = new Vec3(player.getX(), player.getY() + 1.15D, player.getZ()).add(facing.scale(0.58D));
        serverLevel.sendParticles(
                ModParticles.VOXEL_DEBRIS.get(),
                shieldFace.x,
                shieldFace.y,
                shieldFace.z,
                heavyBlast ? 7 : 3,
                0.14D,
                0.22D,
                0.14D,
                0.16D
        );

        long now = serverLevel.getGameTime();
        long lastTick = LAST_RICOCHET_TICK.getOrDefault(player.getUUID(), -100L);
        if (heavyBlast || now - lastTick >= RICOCHET_SOUND_COOLDOWN_TICKS) {
            serverLevel.playSound(
                    null,
                    shieldFace.x,
                    shieldFace.y,
                    shieldFace.z,
                    SoundEvents.SHIELD_BLOCK,
                    SoundSource.PLAYERS,
                    heavyBlast ? 1.15F : 0.78F,
                    heavyBlast ? 0.75F : (1.15F + player.getRandom().nextFloat() * 0.25F)
            );
            if (!heavyBlast) {
                serverLevel.playSound(
                        null,
                        shieldFace.x,
                        shieldFace.y,
                        shieldFace.z,
                        SoundEvents.ANVIL_PLACE,
                        SoundSource.PLAYERS,
                        0.25F,
                        1.85F + player.getRandom().nextFloat() * 0.25F
                );
            }
            LAST_RICOCHET_TICK.put(player.getUUID(), now);
        }

        if (!player.getAbilities().instabuild && nextHp <= 0.0F) {
            breakPlayerShield(serverLevel, player, shieldHand, shieldStack);
        } else {
            int shownHp = Math.max(1, Mth.ceil(player.getAbilities().instabuild ? getShieldHp(shieldStack) : nextHp));
            player.displayClientMessage(
                    Component.translatable("message.villagerwarfare.riot_shield_hp", shownHp, (int) MAX_SHIELD_HP)
                            .withStyle(shownHp <= 20 ? ChatFormatting.RED : (shownHp <= 50 ? ChatFormatting.YELLOW : ChatFormatting.AQUA)),
                    true
            );
        }
    }

    private static void breakPlayerShield(ServerLevel serverLevel, Player player, InteractionHand shieldHand, ItemStack shieldStack) {
        serverLevel.playSound(
                null,
                player.getX(),
                player.getY() + 1.1D,
                player.getZ(),
                SoundEvents.SHIELD_BREAK,
                SoundSource.PLAYERS,
                1.25F,
                0.82F
        );
        serverLevel.playSound(
                null,
                player.getX(),
                player.getY() + 0.9D,
                player.getZ(),
                SoundEvents.ANVIL_LAND,
                SoundSource.PLAYERS,
                0.55F,
                1.15F
        );
        serverLevel.sendParticles(
                ModParticles.VOXEL_SMOKE.get(),
                player.getX(),
                player.getY() + 1.1D,
                player.getZ(),
                6,
                0.25D,
                0.25D,
                0.25D,
                0.05D
        );

        S2CMachineDestructionPayload payload = new S2CMachineDestructionPayload(
                player.getX(),
                player.getY(),
                player.getZ(),
                player.getYRot(),
                0.0F,
                S2CMachineDestructionPayload.PROFILE_DROPPED_SHIELD
        );
        PacketDistributor.sendToPlayersNear(serverLevel, null, player.getX(), player.getY() + 1.0D, player.getZ(), 96.0D, payload);

        // 0.5s (10-tick) break stagger matching ShieldVillagerEntity's shield discard stagger
        Vec3 vel = player.getDeltaMovement();
        player.setDeltaMovement(vel.x * 0.25D, vel.y, vel.z * 0.25D);
        player.hurtMarked = true;
        player.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN, SHIELD_BREAK_STAGGER_TICKS, 3, false, false, true));

        shieldStack.shrink(1);
        if (shieldStack.isEmpty()) {
            player.setItemInHand(shieldHand, ItemStack.EMPTY);
        }

        player.displayClientMessage(
                Component.translatable("message.villagerwarfare.riot_shield_broken").withStyle(ChatFormatting.RED),
                true
        );
    }

    @Override
    public boolean isBarVisible(ItemStack stack) {
        return true;
    }

    @Override
    public int getBarWidth(ItemStack stack) {
        return Math.round(13.0F * getShieldHp(stack) / MAX_SHIELD_HP);
    }

    @Override
    public int getBarColor(ItemStack stack) {
        float ratio = getShieldHp(stack) / MAX_SHIELD_HP;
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
        int currentHp = Mth.ceil(getShieldHp(stack));
        tooltipComponents.add(Component.translatable("item.villagerwarfare.riot_shield.stats", currentHp, (int) MAX_SHIELD_HP)
                .withStyle(ChatFormatting.GOLD));
        tooltipComponents.add(Component.translatable("item.villagerwarfare.riot_shield.block_rules")
                .withStyle(ChatFormatting.AQUA));
        tooltipComponents.add(Component.translatable("item.villagerwarfare.riot_shield.bash_desc")
                .withStyle(ChatFormatting.GRAY));
    }
}
