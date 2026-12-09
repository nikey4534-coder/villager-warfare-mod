package com.villagerwarfare.combat;

import com.villagerwarfare.entity.common.Faction;
import com.villagerwarfare.entity.common.IFactionUnit;
import java.util.List;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.Attributes;
import org.jetbrains.annotations.Nullable;

/**
 * 链锯剑（Heavy Chainfist）宿主实体通用协议。
 * <p>
 * 任意实体实现本接口并在其槽位上提供 {@link ChainfistBehavior.ArmChannel} 后，
 * 即可直接复用全套链锯剑四阶段斩击/持续锯切逻辑、破甲流血判定、液压白汽与斜劈特效、
 * 3D 骨骼动作编排及客户端循环空间音效，无需在实体类里重复编写实现。
 */
public interface IChainfistWielder {
    Mob asChainfistEntity();

    boolean isChainfistSuppressed();

    boolean isChainfistCombatLockedClient();

    List<ChainfistBehavior.ArmChannel> getChainfistChannels();

    default Faction getChainfistFaction() {
        return IFactionUnit.resolveFaction(this.asChainfistEntity());
    }

    default ChainfistBehavior.Profile getChainfistProfile() {
        return ChainfistBehavior.Profile.HEAVY_MECH;
    }

    default boolean hasChainfistEquipped() {
        for (ChainfistBehavior.ArmChannel channel : this.getChainfistChannels()) {
            if (channel.isEquipped()) {
                return true;
            }
        }
        return false;
    }

    default boolean isAnyChainfistSawingClient() {
        Mob mob = this.asChainfistEntity();
        for (ChainfistBehavior.ArmChannel channel : this.getChainfistChannels()) {
            if (channel.isEquipped() && channel.getState(mob.getEntityData()) == ChainfistBehavior.STATE_SAWING) {
                return true;
            }
        }
        return false;
    }

    default boolean isAnyChainfistSweepingClient() {
        return this.isAnyChainfistFinishingSwing();
    }

    default boolean isAnyChainfistFinishingSwing() {
        Mob mob = this.asChainfistEntity();
        for (ChainfistBehavior.ArmChannel channel : this.getChainfistChannels()) {
            if (channel.isEquipped() && channel.isFinishingSwing(mob.getEntityData())) {
                return true;
            }
        }
        return false;
    }

    default boolean isAnyChainfistSawingHeavyTarget() {
        Mob mob = this.asChainfistEntity();
        for (ChainfistBehavior.ArmChannel channel : this.getChainfistChannels()) {
            if (!channel.isEquipped() || channel.sawTargetId == -1) {
                continue;
            }
            Entity found = mob.level().getEntity(channel.sawTargetId);
            if (found instanceof net.minecraft.world.entity.LivingEntity locked
                    && locked.isAlive()
                    && !locked.isSpectator()
                    && ChainfistBehavior.isHeavyBiteTarget(locked)) {
                return true;
            }
        }
        return false;
    }

    default float getMaxChainfistSawRampClient() {
        Mob mob = this.asChainfistEntity();
        float maxRamp = 1.0F;
        for (ChainfistBehavior.ArmChannel channel : this.getChainfistChannels()) {
            if (channel.isEquipped() && channel.getState(mob.getEntityData()) == ChainfistBehavior.STATE_SAWING) {
                maxRamp = Math.max(maxRamp, net.minecraft.util.Mth.clamp(
                        channel.getRamp(mob.getEntityData()),
                        1.0F,
                        ChainfistBehavior.SAW_MAX_RAMP
                ));
            }
        }
        return maxRamp;
    }

    @Nullable
    default Entity getActiveChainfistSawTargetClient() {
        Mob mob = this.asChainfistEntity();
        for (ChainfistBehavior.ArmChannel channel : this.getChainfistChannels()) {
            if (channel.isEquipped() && channel.getState(mob.getEntityData()) == ChainfistBehavior.STATE_SAWING) {
                Entity target = mob.level().getEntity(channel.getSawTargetId(mob.getEntityData()));
                if (target != null && target.isAlive()) {
                    return target;
                }
            }
        }
        return null;
    }

    default double getChainfistTargetSearchRange() {
        Mob mob = this.asChainfistEntity();
        return mob.getAttribute(Attributes.FOLLOW_RANGE) != null ? mob.getAttributeValue(Attributes.FOLLOW_RANGE) : 48.0D;
    }
}
