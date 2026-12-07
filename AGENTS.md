# Villager Warfare 开发约束（武装与模型对齐规范）

适用于本仓库中所有带远距武器的实体与模块化装备（机甲、炮塔、步兵、载具、舰炮等）。在设计、重构或修改任何实体武器、骨骼层级、动画或弹道代码时，必须严格遵守以下 5 条工程不变量并在完工前逐项核对。

## 1. 坐标基准与旋转符号约定

- **GeckoLib 模型轴向**：模型正前方为 `-Z`，实体右侧为 `-X`，左侧为 `+X`，上方为 `+Y`（1 格 = 16 像素，世界枢轴换算公式：`pos + right * (-pivotX / 16) + up * (pivotY / 16) + fwd * (-pivotZ / 16)`，需与 `.geo.json` 骨骼 `pivot` 1:1 对齐）。
- **程序瞄准旋转符号**：
  - 相对偏航（`relYawDeg = wrapDegrees(targetWorldYaw - bodyYaw)`，右转为正）：`yawBone.setRotY(-effectiveRelYawDeg * Mth.DEG_TO_RAD)`。
  - 俯仰（Minecraft `pitchDeg < 0` 为抬头）：`pitchBone.setRotX(-pitchDeg * Mth.DEG_TO_RAD)`。
- **弹道同源原则**：子弹/炮弹/射线发射方向必须由同步给客户端的同一组角度（`bodyYaw + relYawDeg` 与 `pitchDeg`）经 `Vec3.directionFromRotation(pitchDeg, bodyYaw + relYawDeg)` 生成，禁止用 `entity.getLookAngle()` 或临时重算的方向直接开火而不同步模型角。

## 2. `yBodyRot` 双端同步与防覆盖

- **禁止仅靠原版实体同步身体偏航**：任何依赖相对 `yBodyRot` 瞄准的可移动武装实体（尤其停止行走但仍旋转瞄准的场景），必须将战斗朝向通过 `SynchedEntityData` 显式同步给客户端（参考 `HeavyMechEntity.DATA_BODY_YAW`）。
- **防止移动控制覆写**：在服务端 Goal 更新朝向并记录锁定值，同时在 `tickServerSystems`（即 `super.tick()` 的 `MoveControl` / `BodyRotationControl` 执行之后）重新锁定战斗 `yBodyRot` 再写入同步字段。
- **客户端残差补偿与预览隔离**：客户端在 `tickClientVisuals()` 中平滑拉齐 `yBodyRot`，并在 `GeoModel` 中叠加 `wrapDegrees(syncedBodyYaw - renderedBodyYaw)` 残差；若实体支持 UI/图鉴 3D 实时预览（如改装界面）或处于静止整备态，必须通过显式状态位（如 `isInGuiPreview()`、`isUnderModification()`）屏蔽该残差补偿。

## 3. 未打关键帧骨骼每帧显式覆写（严禁累加）

- 若某根骨骼未在 `.animation.json` 的所有循环动画中同时声明该通道关键帧，GeckoLib 不会在每帧开始时为其复位。
- **严禁**对程序驱动的手臂/炮塔/腿部骨骼编写 `bone.setRotX(bone.getRotX() + delta)` 或 `setRotY(getRotY() + ...)` 等读改写累加逻辑；必须每帧显式用绝对目标角调用 `setRotX / setRotY / setRotZ` 全量覆写。
- 切换武装槽位、进入近战挥击或恢复空手状态时，必须对闲置万向节与父手臂骨骼显式归零，防止残留角度污染后续状态。

## 4. 父骨骼动画解耦与轴向后坐层级

- **禁止动画角覆盖程序瞄准**：严禁在 `.animation.json`（如开火、待机、行走动画）里给受程序控制的瞄准臂/万向节或目标骨骼叠加额外俯仰/偏航旋转。
- **上游躯干扭转补偿**：若父骨骼（如 `torso`）存在呼吸、近战横扫或齐射后仰等程序/动画旋转，挂在其下但需要精准指向世界目标的万向节与肩部炮塔必须从当前骨骼读取 `torsoRotX / torsoRotY / torsoRotZ` 并予以下游抵消（`-torsoRotY`、`-torsoRotX`、`-torsoRotZ`）。
- **后坐力骨骼分层**：GeckoLib `RenderUtil.prepMatrixForBone` 的矩阵顺序为先 `translate(pos)` 后 `rotateZYX(rot)`。因此轴向后坐（`posZ`）**绝对不能**写在执行 `rotY / rotX` 的同一根万向节骨骼上，必须施加在其专门的**子武器/子枪管骨骼**上，使后坐始终沿瞄准后的局部 `-Z` 轴方向移动。

## 5. 贴脸枪口防穿模夹紧

- 从机械枢轴沿枪管长度 `barrelLen` 推算开火点时，若目标已贴近本体（距离小于 `barrelLen`），必须把本次开火发射点沿瞄准方向向枢轴回缩夹紧（如 `spawnDist = Math.min(barrelLen, Math.max(0.45D, distToTargetCenter - 0.25D))`），并与固体方块做 `ClipContext.Block.COLLIDER` 校验，确保近距离目标不会落到射线/弹体起点后方。

## 6. 武装实体完工前强制自检清单

每次新增或修改武装实体/模块武器后，交付前必须逐条核对代码确认以下 6 项均成立：

1. 实体世界射线/炮弹起点与 `.geo.json` 枪管口坐标（含左右镜像符号）严格对应，且已做近距离防穿模夹紧。
2. 服务端 `Vec3.directionFromRotation(pitch, bodyYaw + relYaw)` 与客户端 `GeoModel` 的 `setRotY` / `setRotX` 使用完全相同的角度来源与符号约定。
3. 可移动实体已在服务端 `super.tick()` 后锁紧/同步 `DATA_BODY_YAW`，并在客户端 `GeoModel` 做了体态偏航差值与 UI 3D 预览模式隔离。
4. `.animation.json` 未对程序瞄准骨骼施加冲突旋转；存在 `torso` 晃动时已在 `GeoModel` 中反向抵消。
5. 所有 `GeoModel` 程序控制骨骼均采用绝对覆写而非 `getRot*() + ...` 累加；空手/换装/近战切换时已复位相关万向节。
6. 所有后坐力 `setPosZ(...)` 仅作用在已完成 `rotY / rotX` 的子武器或子枪管骨骼上。
