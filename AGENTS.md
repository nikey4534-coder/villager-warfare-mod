# Villager Warfare 开发约束（武装、时序与音效工程规范）

适用于本仓库中所有带远距武器的实体与模块化装备（机甲、炮塔、步兵、载具、舰炮等）。在设计、重构或修改任何实体武器、骨骼层级、动画、弹道、战斗 AI 计时或武器音效代码时，必须严格遵守以下 7 条工程不变量并在完工前逐项核对。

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

## 6. AI Goal 10 Hz 节拍与跨帧计时规范

- **严禁在默认 `Goal` 中用 `ticks++` 当作 20 Hz 计时器**：Minecraft `1.21.1` 中未覆写 `requiresUpdateEveryTick()`（默认 `false`）的 `Goal` 仅在 `Mob.serverAiStep()` 的 `(tickCount + id) % 2 == 0 || tickCount <= 1` 时运行（每 2 tick = **10 Hz**）。任何需要按真实时间衡量的蓄力、预热、冷却、扫射保持等计时，必须使用 `entity.tickCount - startTick`（或 `tickCount < untilTick` 截止刻）计算，或移至每 tick 必跑的 `tickServerSystems()`，禁止假设 `Goal.tick()` 为 20 Hz。
- **兼顾 10 Hz 奇偶空档与双端同步周期**：当状态依赖 10 Hz `Goal` 更新时，非 Goal tick 的空闲清理逻辑（如 `relaxIdleArm`）及 `!hasPrimary` 分支不得在 1 tick 空档内误清空未到期的热机保持或预热进度；客户端滞回宽限（grace）须大于单个 Goal 周期（如 `>= 3 ticks / 150 ms`）以吸收单次抖动，并结合 `EntityType.updateInterval(...)` 与首 tick 奇偶偏移预留余量。

## 7. 远距多阶段武器音效无缝衔接规范

- **资源格式与 `sounds.json` 统一声明**：3D 空间音效 `.ogg` 必须为**单声道（mono）44100 Hz** OGG Vorbis。所有多阶段/远距武器音效在 `sounds.json` 中必须显式配置 `"preload": true` 与统一的 `"attenuation_distance"`（匹配客户端启停半径，避免退化为原版默认 16 格）；运行时各音轨基础 `volume` 须保持 `<= 1.0F`，防止 `SoundEngine.play` 按 `Math.max(volume, 1.0F) * attenuation_distance` 放大衰减半径导致阶段间听距不一致。
- **区分常驻循环叠混与定长一次性音轨**：全循环状态音（如链锯 `rev` / `saw`）可用 `looping = true` 常驻兜底并做音量叠混；若存在定长爬升类一次性音轨（`looping = false`，如加特林预热），必须以服务端真实 `20 Hz` `tickCount` 时长为基准（裁去前导静音、使用真实单调挂钟 `deltaMs` 对齐 OpenAL 暂停/恢复），并在末端预留足够的满转重叠尾段供等功率交叉淡出；若目标延迟对准、卡顿或扫射换目标可能超出单段时长，必须提供同响度、同音色的峰值循环兜底（仅超时接管，绝不重播爬坡段，参考 `MechGatlingAudioStateMachine`）。
- **重载预加载与异步解码护栏**：原版 `SoundEngine.loadLibrary()` 在首次启动后会清空 `preloadQueue`，且切耳机/扬声器触发 `SoundEngine.reload()` 后缓冲需重新异步解码。多阶段音效控制器须在 mod 总线监听 `SoundEngineLoadEvent`（确认引擎 `loaded` 后）重新预加载缓冲，并在 `NeoForge.EVENT_BUS` 监听 `PlaySoundSourceEvent`（音轨真正开播后才释放旧音轨淡出倒计时并推进淡入/计时，同时对已终止音轨立即 `channel.stop()` 并设置等待上限，参考 `MechGatlingSoundController`）。宽限期等待前须校验传出音轨仍处于活跃且有剩余尾段状态，无活跃音轨时（如刚进听距或刚重载）立即切入目标阶段。
- **跨层时序/音频排障先查证据再改参**：修改与 tick 节拍、音频切换或引擎生命周期相关的 bug 若首次修复未生效，**禁止**凭假设反复微调时长/倍速/裁剪；必须先核查 `run/logs/latest.log`（如 `SoundEngine` 重载/设备切换/缺失音效日志）并查阅 `build/moddev/artifacts/*-sources.jar` 中的 Minecraft/NeoForge 真实实现与原始参考音频波形。

## 8. 武装实体完工前强制自检清单

每次新增或修改武装实体/模块武器后，交付前必须逐条核对代码确认以下 10 项均成立（未涉及 AI 计时或音效时可跳过对应项）：

1. 实体世界射线/炮弹起点与 `.geo.json` 枪管口坐标（含左右镜像符号）严格对应，且已做近距离防穿模夹紧。
2. 服务端 `Vec3.directionFromRotation(pitch, bodyYaw + relYaw)` 与客户端 `GeoModel` 的 `setRotY` / `setRotX` 使用完全相同的角度来源与符号约定。
3. 可移动实体已在服务端 `super.tick()` 后锁紧/同步 `DATA_BODY_YAW`，并在客户端 `GeoModel` 做了体态偏航差值与 UI 3D 预览模式隔离。
4. `.animation.json` 未对程序瞄准骨骼施加冲突旋转；存在 `torso` 晃动时已在 `GeoModel` 中反向抵消。
5. 所有 `GeoModel` 程序控制骨骼均采用绝对覆写而非 `getRot*() + ...` 累加；空手/换装/近战切换时已复位相关万向节。
6. 所有后坐力 `setPosZ(...)` 仅作用在已完成 `rotY / rotX` 的子武器或子枪管骨骼上。
7. 所有在默认 10 Hz `Goal` 内驱动的预热/蓄力/保持计时均基于真实 `entity.tickCount` 差值或 `tickServerSystems()`，未被 2-tick 节拍翻倍，且 `!hasPrimary` 与奇偶空档不会误清热机状态。
8. 新增或修改的武器音效 `.ogg` 为单声道 44100 Hz，`sounds.json` 已声明 `"preload": true` 与统一的 `"attenuation_distance"`，运行时基础 `volume <= 1.0F`，且已接入 `isInGuiPreview()` / `isUnderModification()` 静音隔离。
9. 多阶段音效已处理 `SoundEngineLoadEvent` 重载预加载、异步解码开播等待（`PlaySoundSourceEvent`）与无活跃传出音轨时的即时切换；定长一次性预热音轨已预留交叉淡出尾段及超时峰值兜底。
10. 若本次修复涉及反复出现的时序/音频问题，已先核对 `run/logs/latest.log` 与反编译 Minecraft/NeoForge 源码（及参考音频）验证假设。
