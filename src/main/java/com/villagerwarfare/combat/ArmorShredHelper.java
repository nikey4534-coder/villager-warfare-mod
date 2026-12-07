package com.villagerwarfare.combat;

import com.villagerwarfare.VillagerWarfareMod;
import com.villagerwarfare.entity.common.IFactionUnit;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;

/**
 * Permanent attribute-based armor shredding for Heavy Chainfist sustained sawing,
 * capped at stripping up to 80% of original armor (or preserving a minimum 2.0 frame armor floor).
 * Stripped armor persists across disengagement and is restored alongside HP via Iron Ingot repairs.
 */
public final class ArmorShredHelper {
    public static final ResourceLocation CHAINFIST_SHRED_ID = VillagerWarfareMod.id("chainfist_armor_shred");
    public static final double MAX_SHRED_RATIO = 0.80D;
    public static final double MIN_ARMOR_FLOOR = 2.0D;

    public static double getShreddedArmor(LivingEntity target) {
        AttributeInstance armor = target.getAttribute(Attributes.ARMOR);
        if (armor == null) {
            return 0.0D;
        }
        AttributeModifier existing = armor.getModifier(CHAINFIST_SHRED_ID);
        return existing != null ? Math.max(0.0D, -existing.amount()) : 0.0D;
    }

    public static boolean applyPermanentArmorShred(LivingEntity target, double delta) {
        AttributeInstance armor = target.getAttribute(Attributes.ARMOR);
        if (armor == null || delta <= 0.0D) {
            return false;
        }
        double currentShred = getShreddedArmor(target);
        double originalArmor = armor.getValue() + currentShred;
        double maxShred = Math.min(originalArmor * MAX_SHRED_RATIO, Math.max(0.0D, originalArmor - MIN_ARMOR_FLOOR));
        double nextShred = Math.min(maxShred, currentShred + delta);
        if (nextShred <= currentShred + 1.0E-4D) {
            return false;
        }
        armor.removeModifier(CHAINFIST_SHRED_ID);
        armor.addPermanentModifier(new AttributeModifier(
                CHAINFIST_SHRED_ID,
                -nextShred,
                AttributeModifier.Operation.ADD_VALUE
        ));
        return true;
    }

    public static boolean repairShreddedArmor(LivingEntity target, double restoreAmount) {
        AttributeInstance armor = target.getAttribute(Attributes.ARMOR);
        if (armor == null || restoreAmount <= 0.0D) {
            return false;
        }
        double currentShred = getShreddedArmor(target);
        if (currentShred <= 1.0E-4D) {
            return false;
        }
        double nextShred = Math.max(0.0D, currentShred - restoreAmount);
        armor.removeModifier(CHAINFIST_SHRED_ID);
        if (nextShred > 1.0E-4D) {
            armor.addPermanentModifier(new AttributeModifier(
                    CHAINFIST_SHRED_ID,
                    -nextShred,
                    AttributeModifier.Operation.ADD_VALUE
            ));
        }
        return true;
    }

    public static void onEntityInteract(PlayerInteractEvent.EntityInteract event) {
        Player player = event.getEntity();
        ItemStack stack = event.getItemStack();
        if (!stack.is(Items.IRON_INGOT) || player.level().isClientSide()) {
            return;
        }
        Entity root = IFactionUnit.rootEntity(event.getTarget());
        if (!(root instanceof LivingEntity living) || !living.isAlive()) {
            return;
        }
        if (!UnitTagHelper.hasTag(living, UnitTag.MECHANICAL)) {
            return;
        }
        if (!player.isCreative() && IFactionUnit.resolveFaction(living).isHostileTo(IFactionUnit.resolveFaction(player))) {
            return;
        }
        boolean needsHeal = living.getHealth() < living.getMaxHealth();
        boolean needsArmorRepair = getShreddedArmor(living) > 0.01D;
        if (!needsHeal && !needsArmorRepair) {
            return;
        }

        if (needsHeal) {
            living.heal(35.0F);
        }
        repairShreddedArmor(living, 4.0D);
        if (!player.getAbilities().instabuild) {
            stack.shrink(1);
        }

        if (living.level() instanceof ServerLevel serverLevel) {
            Vec3 center = living.getBoundingBox().getCenter();
            serverLevel.playSound(null, center.x, center.y, center.z,
                    SoundEvents.IRON_GOLEM_REPAIR, SoundSource.PLAYERS, 1.0F, 1.0F);
            serverLevel.sendParticles(ParticleTypes.HAPPY_VILLAGER, center.x, center.y + 0.3D, center.z,
                    8, 0.45D, 0.45D, 0.45D, 0.05D);
            serverLevel.sendParticles(ParticleTypes.ELECTRIC_SPARK, center.x, center.y + 0.2D, center.z,
                    6, 0.40D, 0.40D, 0.40D, 0.08D);
        }
        event.setCanceled(true);
        event.setCancellationResult(InteractionResult.SUCCESS);
    }

    private ArmorShredHelper() {
    }
}
