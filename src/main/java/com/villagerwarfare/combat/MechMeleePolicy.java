package com.villagerwarfare.combat;

import com.villagerwarfare.item.mech.MechWeaponKind;
import java.util.Collection;

/**
 * 通用重装机甲近战攻击优先级调度策略（适用于通用机甲及后续堡垒/迅捷等所有机甲变体）。
 * <p>
 * 强制采用两阶段近战调度规范：
 * 1. 阶段一（高优先级）：优先评估并执行所有已挂载的近战武器（{@link MechWeaponKind#isMeleeArmWeapon()}）；
 * 2. 阶段二（最低优先级）：空手挥击（{@link MechWeaponKind#NONE}）默认锁定，仅当机甲当前已挂载的所有近战武器
 *    全部处于纯冷却中（{@code cooldownTicks > 0 && !activelyExecuting}）或完全未装备近战武器时，才解锁空手攻击。
 */
public final class MechMeleePolicy {
    public record MeleeArmStatus(MechWeaponKind kind, int cooldownTicks, boolean activelyExecuting) {
        public boolean isEquippedMeleeWeapon() {
            return this.kind != null && this.kind.isMeleeArmWeapon();
        }

        public boolean isCoolingDown() {
            return this.isEquippedMeleeWeapon() && !this.activelyExecuting && this.cooldownTicks > 0;
        }
    }

    public static boolean isBareHandUnlocked(MeleeArmStatus... arms) {
        if (arms == null) {
            return true;
        }
        for (MeleeArmStatus arm : arms) {
            if (arm != null && arm.isEquippedMeleeWeapon() && !arm.isCoolingDown()) {
                return false;
            }
        }
        return true;
    }

    public static boolean isBareHandUnlocked(Collection<MeleeArmStatus> arms) {
        if (arms == null) {
            return true;
        }
        for (MeleeArmStatus arm : arms) {
            if (arm != null && arm.isEquippedMeleeWeapon() && !arm.isCoolingDown()) {
                return false;
            }
        }
        return true;
    }

    private MechMeleePolicy() {
    }
}
