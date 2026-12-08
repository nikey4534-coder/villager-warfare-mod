# 更新日志 (Changelog)

本文档记录 **Villager Warfare（村民重装军武）** 项目的每日功能开发、机制重构、音效与视觉资源迭代以及规范更新。

---

## [2026-12-08]

### 1. 重装机甲链锯拳（Chainfist）斜劈状态机与音效系统重制
- **多阶段动作与状态机**：在 `HeavyMechEntity.java` 与 `HeavyMechModel.java` 中重制链锯拳攻击流程，实现蓄力举臂与腕部液压蒸汽（`CHAIN_STATE_WINDUP`）、150° 斜劈命中（`CHAIN_STATE_CLEAVING`）、重甲持续切削咬合（`CHAIN_STATE_SAWING`）及收招下斩（`CHAIN_STATE_FOLLOWTHROUGH`）四阶段切换，并联动骨盆下沉与躯干扭转动画。
- **循环空间音效与字幕**：新增 `ChainfistRevSoundInstance.java` 与 `ChainfistSawSoundInstance.java`，在 `ModSounds.java`、`VillagerWarfareClient.java`、`sounds.json` 及 `zh_cn.json` / `en_us.json` 注册 5 组音效、双语字幕及 9 个单声道 `.ogg` 音频资产，支持高速空转预热与持续锯切音效。

### 2. 肩部护盾发生器范围升级与渲染重构
- **力场扩至 5 格**：更新 `ShieldFieldHelper.java`、`MechWeaponKind.java` 及双语工具提示文本，将肩部护盾发生器防护力场半径由 `3.0` 格扩大至 `5.0` 格。
- **两通道世界级半透明护盾渲染**：在 `HeavyMechRenderer.java` 与 `VillagerWarfareClient.java` 中迁移护盾罩至 `RenderLevelStageEvent` 渲染，拆分为无深度写入的半透明半球壳层与全息边界光环 / 加强筋 / 旋转经线弧通道，彻底解决护盾罩遮挡内部实体的问题。

### 3. 重装机甲近战索敌 0.5 秒周期刷新（链锯剑重甲切削豁免）
- **通用周期索敌支持**：扩展 `FactionNearestTargetGoal.java`，支持按 `level().getGameTime()` 精确间隔重选最近敌对目标，并在启用周期刷新时于目标阵亡后立即清零扫描冷却（保持旧构造向后兼容）。
- **链锯剑持续切削锁定**：在 `HeavyMechEntity.java` 中为近战/混装机甲开启每 `0.5` 秒（`10` tick）刷新索敌；当链锯拳咬合重甲目标处于持续切削状态、导弹齐射或改装整备期间，自动锁定当前目标并暂停刷新，切削结束后立即恢复。

### 4. 全重装机甲通用近战攻击优先级规范与实现
- **新增 `MechMeleePolicy.java`**：明确所有重装机甲实体的两阶段近战调度原则——阶段一优先执行所有已挂载的近战武器（`MechWeaponKind.isMeleeArmWeapon()`）；**空手攻击（`MechWeaponKind.NONE`）优先级最低，仅当机甲上所有已挂载近战武器均处于纯冷却状态时才解锁**。
- **适配 `HeavyMechEntity` 与防死锁修复**：`tickMeleeArms` 接入 `MechMeleePolicy.isBareHandUnlocked(...)`（含多臂变体集合重载），并修复 `pickPileBunkerVictim` 在“打桩机 + 空手”面对轻甲目标时与空手锁互相等待的死锁问题。
- **规划与 TODO 文档同步**：在 `docs/PLAN.md` 与 `docs/TODO.md` 中补充全机甲近战优先级共性开发规范，供协作者遵循。
