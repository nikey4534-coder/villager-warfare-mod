# 村民重装军武 Mod（Villager Warfare）开发规划文档

> **项目定位**：参考 B 站视频《村民装备演示》（UP 主：`KKKKKQAQ`，`BV12xsq67Ear`）呈现的像素/体素风现代军武村民单位与模拟战斗表现，规划并开发一款 Minecraft Java 版军武载具与兵种作战 Mod。
>
> **合规说明**：原视频标注“未经作者授权，禁止转载”，且原作者正在调研官方 Mod 方向。本项目用于个人学习、技术复刻与工程练手；若未来计划公开发布，需采用原创外观模型或先取得原作者授权。

---

## 一、目标模型清单与表现规格

### 1. 单位与装备清单

| 类别 | 单位名称 | 核心结构与造型特征 | 核心战斗与动画机制 |
| :--- | :--- | :--- | :--- |
| **步兵单位** | `[枪] 霰弹兵` | 战术头盔、胸挂弹带、泵动霰弹枪 | 近中距离多弹丸散射、上膛与射击动作 |
| **步兵单位** | `[枪] 狙击手` | 吉利服伪装、带瞄准镜与两脚架的反器材狙击枪 | 跪姿射击、超高初速、**一枪穿一串（实体穿透）** |
| **重装机甲** | `[重] 重装铁傀儡` | 绿色自发光护目镜战术头盔、带天线的战术背包、肩载多联装导弹巢、带弹链的旋转加特林 | 多武器切换：高射速旋转加特林 + 多发肩部导弹齐射 |
| **防御工事** | `[塔] 机枪塔` | 黄黑警戒条纹底座、装甲化四联装重机枪炮塔 | 固定部署、360° 独立旋转索敌、超高射速火力压制 |
| **地面载具** | `[车] 侦察车` | 四轮敞篷越野车体、车尾架设旋转机枪 | 机动巡逻/撤退、**后置机枪手支持 180° 向后旋转射击** |
| **地面载具** | `[车] 步战车` | 履带与负重轮、独立炮塔、尾部可开合载员舱门 | 炮塔直射/抛射炮击、**运载 8 人步兵班组**并可下车展开 |
| **大型舰艇** | `[舰] 登陆艇` | 35 号两栖船体、前部铰链登陆跳板、橙色舷窗 | 水面航行、靠岸后**放下前部跳板释放坦克与步兵抢滩** |
| **大型舰艇** | `[舰] 战列舰` | 巨型多炮塔战舰、舰桥、桅杆、烟囱、三座三联装主炮 | 水面机动、**侧舷摆角（Broadside）使三座主炮同时对齐目标执行 9 炮齐射** |

### 2. 美术、材质与特效规格
- **几何风格**：子体素（Sub-voxel）级高精度方块堆叠（炮管、瞄具、弹链、负重轮、履带、桅杆等），保持 Minecraft 硬朗体素审美，不使用高面数平滑曲面。
- **材质贴图**：哑光像素风（橄榄绿、林地迷彩、枪铁灰、黄黑警戒条纹、船底红、白色舷号、绿宝石派系徽章）。
- **自发光通道（Emissive / `_glowmask`）**：青/绿色光学瞄具与护目镜、信号灯、派系徽章、舰船橙色舷窗、枪口星形火光、曳光弹道。
- **粒子与动态特效**：方块状白色硝烟与尾气、轮胎/履带尘土、海面白色浪花尾迹、抛壳粒子、青/蓝/紫/白体素命中碎块粒子。

---

## 二、可行性与核心技术难点分析

| 模块 | 可行性 | 关键工程策略与风险点 |
| :--- | :---: | :--- |
| **模型与贴图还原** | 高 | 天然契合 MC 块状几何，使用 Blockbench + GeckoLib 4 + `AutoGlowingGeoLayer` 即可高度还原。 |
| **骨骼动画与特效** | 高 | 独立炮塔/枪管旋转通过代码实时驱动骨骼实现；硝烟、曳光、浪花用自定义粒子与轻量渲染实现。 |
| **步兵、机甲与炮塔** | 高 | 标准自定义 Entity + AI 状态机 + 弹道系统，核心是处理好高射速无敌帧与友伤过滤。 |
| **多人载具与旋转机枪** | 中 | 需多乘客槽位（Passenger Seats）、网络同步炮塔偏航/俯仰、**座位控制权仲裁（`IControllableVehicle`：驾驶位与武器位解耦，无缝兼容纯 AI 交战与玩家骑乘接管）**，并用**多部件实体（PartEntity）**改善大型载具受击判定（规避原版单一不可旋转 AABB）。 |
| **登陆艇装坦克 & 战列舰** | 中偏难 | ① **载具装载**：推荐采用**舱位收纳/释放机制**（登船收纳数据，靠岸放跳板后生成载具沿路径开出），稳定可控；非刚需不引入 Valkyrien Skies 2，避免物理与兼容复杂度暴涨。<br>② **巨型实体渲染与 AI**：直接重写原版 `EntityRenderer#getBoundingBoxForCulling` 外扩裁剪包围盒（零 Mixin 侵入，防止转视角船体消失），并编写专门的水域导航与侧舷摆角齐射状态机。 |
| **大规模模拟战斗** | 中 | MC 逻辑运行在单线程 20 TPS，百人同屏需降低非关键 AI 刷新频率、机枪类尽量走 Hitscan + 客户端假弹道，并限制客户端粒子总量。 |

---

## 三、炮弹与弹道实体设计规范

### 1. 按武器类型分级处理（性能与表现兼顾）

| 武器类型 | 推荐实现方式 | 设计要点 |
| :--- | :--- | :--- |
| **加特林 / 机枪塔 / 霰弹枪**（极高射速、多弹丸） | **优先：射线检测（Hitscan）+ 客户端纯视觉曳光**<br>次选：极简 `Projectile` 实体 | 服务端直接射线结算伤害，发轻量 S2C 包通知客户端绘制“枪口火光 + 发光曳光条 + 命中粒子”，避免几百发子弹实体拖垮 TPS。 |
| **狙击枪**（超高初速、穿透） | **连续射线扫描（穿透逻辑）** | 每 Tick 线段检测；命中后不立即销毁，递减 `pierceCount` 并记录已命中实体 ID 防重复结算，衰减伤害后继续穿透。 |
| **重装铁傀儡导弹**（多联装、弧线制导） | **独立 `Projectile` 实体** | 两段式运动：**初段弹出**（斜向上飞 5~10 tick 避开自身与掩体）→ **制导段**（限制每 Tick 最大转向角速度平滑拐向目标），附加白烟拖尾。 |
| **步战车炮 / 战列舰主炮**（抛物线、大爆炸轰飞） | **独立重型炮弹实体** | 含重力加速度与空气阻力，每 Tick 按速度向量更新弹头 `yaw/pitch`，命中触发自定义范围伤害与击飞。 |

### 2. 必须处理的 7 大核心坑点
1. **防高速穿模（Tunneling）与多部件实体（`PartEntity`）去重**：
   - 不依赖实体自身碰撞箱相交；每 Tick 在 `pos` 与 `pos + velocity` 之间执行方块射线（`ClipContext`）+ 实体射线（`RaycastHelper` 显式兼容 `isMultipartEntity()` 的 `getParts()` 子包围盒），取最近命中点。
   - **主实体归并去重**：狙击穿透列表（`piercedEntityIds`）与范围爆炸（`CustomExplosion`）命中 `PartEntity` 时统一归并至 `part.getParent()` 主实体 ID 去重（子部件仅参与弱点伤害倍率计算），杜绝单发弹药对战列舰造成多倍重叠伤害。
2. **绕过原版 0.5 秒无敌帧（`invulnerableTime`）与连发副作用控制**：
   - 基于 `1.21.1` 数据包机制，为自定义高射速 `DamageType` 添加 `#minecraft:bypasses_cooldown` 标签绕过受击冷却。
   - 同步添加 `#minecraft:no_knockback`（改由 `ShellStats` 独立施加可控微冲量，防止每秒 20 发原版固定击退将目标打飞脱靶）与 `#minecraft:avoids_guardian_thorns`（防止荆棘反伤秒杀高射速射手），并对受击音效做节流。
3. **防误伤友军、“炸膛”与阵营识别**：通过 NeoForge `AttachmentType`（Data Attachments）+ `SynchedEntityData` 维护单位阵营（`EMERALD` 绿宝石村民军团、`RAIDER` 灾厄敌军、沙盒对抗 `RED` / `BLUE` 队），在 `canHitEntity` 中过滤发射者、所属载具、同车乘客及同阵营单位；生成坐标偏移至炮口前端。
4. **自定义爆炸与“轰飞”效果**：不直接调用原版毁地形 TNT 爆炸（避免把地面炸成天坑卡死载具、避免高开销）；手写半径实体筛选 + 距离衰减伤害 + 手动叠加向外及向上的击飞速度向量；地形破坏做成配置开关，视觉爆炸交由客户端自定义粒子完成。
5. **超远射程同步与渲染**：注册 `EntityType` 时调高 `.clientTrackingRange(16)` 与 `.updateInterval(1~2)`，重写 `shouldRenderAtSqrDistance` 放宽渲染距离，采用自发光渲染层保证远距离可见。
6. **抛物线弹道解算（AI 瞄准）**：服务端根据水平距离、高度差、初速与重力求解发射仰角；对移动目标按估算飞行时间叠加一阶提前量预判。
7. **通用攻击朝向限制（严禁背身攻击）**：所有非独立炮塔单位（步兵、防爆盾兵、重装机甲等）在发动任何近战或远程攻击前，必须通过 `CombatFacingGuard.turnBodyTowardTarget()` 同步转向（`yRot` / `yBodyRot` / `yHeadRot`）并通过 `CombatFacingGuard.isFacingTarget()` 校验正面夹角（默认远程 `≤ 22°`、近战 `≤ 35°`）；拥有独立旋转炮塔的炮塔/坦克/舰艇则通过炮塔偏航与俯仰对齐判定开火，杜绝任何背身开枪或背身近战。
8. **步枪类玩家枪械腰射散布规范**：所有步枪类玩家手持枪械必须使用高腰射扩散基准（`ShellStats.RIFLE_HIP_SPREAD_DEGREES = 14.0F` / `IFirearmItem.RIFLE_DEFAULT_HIP_SPREAD_DEGREES`，在 `0.45` 高斯偏移下 5 格内腰射有效、5 格以外命中率明显下滑），且光学瞄具的散布减免仅在开镜瞄准（`ads == true`）时生效，不降低腰射散布，以突显加装瞄具与右键开镜的战术价值。
9. **重装机甲通用近战优先级规范（`MechMeleePolicy`）**：所有重装机甲实体的近战攻击必须采用两阶段优先级调度——先调度所有已挂载近战武器（`MechWeaponKind.isMeleeArmWeapon()`）；空手攻击（`MechWeaponKind.NONE`）优先级最低，仅当已挂载的所有近战武器均处于纯冷却状态（未就绪且未正在执行起手/劈砍/持续切削等动作，见 `MechMeleePolicy.isBareHandUnlocked`）时才解锁执行。

### 3. 推荐代码抽象
- **`BaseShellEntity`**：通用弹道基类（防穿模射线、重力/阻力、友军过滤、无敌帧绕过、最长存活时间防内存泄漏、命中回调）。
- **`ShellStats`**：数据驱动弹药配置（初速、重力、伤害、穿透数、爆炸半径、击飞力度、曳光颜色、制导参数）。
- **`ShellRenderer`**：客户端渲染器（小口径画发光长方体/面片，大口径与导弹渲染 Blockbench 模型 + 拖尾粒子）。

---

## 四、开发工具链与工程框架选型

### 1. 基础开发工具
- **Java IDE**：IntelliJ IDEA（Community 免费版）+ **Minecraft Development 插件**
- **JDK**：JDK 17（对应 MC 1.20.1）或 JDK 21（对应 MC 1.21+）
- **构建工具**：**Gradle**（官方 MDK 自带 Gradle Wrapper `gradlew.bat`；MC Mod 反混淆、打补丁、反向重映射与 Mixin refmap 管线全部依赖 Gradle 官方插件，Maven 无对应生态）
- **3D 建模与动画**：**Blockbench** + **GeckoLib Animation Utils 插件**
- **像素贴图**：**Aseprite**（首选）或 **Pixelorama / GIMP**（负责迷彩贴图与 `_glowmask` 自发光贴图）
- **音效处理**：**Audacity** 或 `ffmpeg`（转码为 MC 3D 空间音效要求的**单声道 `.ogg`**）
- **版本管理与性能调试**：**Git**、**Spark**（游戏内 CPU 火焰图定位卡顿热点）

### 2. Mod 加载器与核心依赖
- **底层基座（已敲定）**：
  - **Minecraft 1.21.1 + NeoForge（ModDevGradle `2.0.x` + JDK 21 + ParchmentMC `2024.11.17`）**：现代架构，原生支持 `#minecraft:bypasses_cooldown` 伤害标签、`CustomPacketPayload` 类型安全网络包与 `Data Attachments` 实体附加数据。
- **必备/可选前置库**：
  - **GeckoLib 4**（`geckolib-neoforge-1.21.1`，配 `jarJar` 打包）：**必选**，处理复杂骨骼模型、动态骨骼旋转（炮塔/枪管独立瞄准）与 `AutoGlowingGeoLayer` 自发光层。
  - **SpongePowered Mixin**（加载器内置，按需启用）：遵循“原生 API 优先、非必要不 Mixin”原则（视锥剔除直接用 `EntityRenderer#getBoundingBoxForCulling`，无敌帧直接用数据包标签），仅在原生钩子不足时启用 Mixin。
  - **SmartBrainLib (SBL)**（可选）：模块化编写复杂兵种/舰船 AI 行为树。
  - **原生 Config（`ModConfigSpec`）** / Cloth Config：暴露地形破坏、伤害倍率、粒子上限等开关。
  - **Valkyrien Skies 2**：**默认不引入**，仅当强需求真实物理甲板时再评估。

### 3. 推荐对标开源参考
1. **Superb Warfare（卓越前线）**：1.20.1 Forge 现代军武、载具、炮塔与 GeckoLib 实战架构。
2. **Villager Recruits**：村民士兵 AI、编队、阵营关系与 RTS 指挥机制。
3. **GeckoLib 官方 ExampleMod**：骨骼绑定、代码控制单根骨骼旋转与自发光渲染最小范例。

---

## 五、推荐工程目录框架

```text
villager-warfare-mod/
├── docs/
│   └── PLAN.md                         # 本开发规划文档
├── build.gradle / gradle.properties    # ModDevGradle 2.x 构建与依赖配置
├── settings.gradle                     # Foojay Toolchain 与插件仓库配置
└── src/
    ├── generated/resources/            # Datagen 自动生成资源目录
    └── main/
        ├── templates/META-INF/
        │   └── neoforge.mods.toml      # 模组元数据模板（generateModMetadata 自动展开）
        ├── java/com/villagerwarfare/
        │   ├── VillagerWarfareMod.java     # Mod 主入口、注册总线与配置绑定
        │   ├── VillagerWarfareClient.java  # 纯客户端主入口（独立 @Mod Client 分离）
        │   ├── config/                     # ModConfigSpec 服务端/客户端配置
        │   ├── registry/                   # 统一 DeferredRegister 注册中心
        │   │   ├── ModEntities.java        # 兵种、机甲、炮塔、载具、舰船、炮弹实体
        │   │   ├── ModItems.java           # 刷怪蛋、战术指挥棒、测试装备
        │   │   ├── ModCreativeTabs.java    # 创造模式物品栏标签页
        │   │   ├── ModParticles.java       # 方块硝烟、枪口火光、浪花、碎块粒子
        │   │   ├── ModSounds.java          # 枪炮、履带、引擎、爆炸音效
        │   │   ├── ModDamageTypes.java     # 穿甲、爆炸、高射速弹道伤害 ResourceKey
        │   │   └── ModAttachments.java     # 实体阵营与战术指令 Data Attachment
        │   ├── entity/
        │   │   ├── common/                 # Faction 阵营、IFactionUnit、IControllableVehicle（AI/玩家座位仲裁）
        │   │   ├── infantry/               # 霰弹兵、狙击手
        │   │   ├── mech/                   # 重装铁傀儡（加特林 + 导弹切换）
        │   │   ├── turret/                 # 固定四联装机枪塔
        │   │   ├── vehicle/                # 侦察车、步战车、登陆艇、战列舰
        │   │   │   └── part/               # PartEntity 多部件碰撞箱（战列舰分部位受击）
        │   │   └── projectile/             # BaseShellEntity、ShellStats、制导导弹
        │   ├── combat/                     # 战斗核心算法
        │   │   ├── BallisticsMath.java     # 抛物线仰角解算、移动提前量预测
        │   │   ├── CombatFacingGuard.java  # 通用攻击朝向限制（严禁背身攻击）
        │   │   ├── RaycastHelper.java      # 连续射线防穿模、PartEntity 归并去重、狙击穿透
        │   │   └── CustomExplosion.java    # 自定义范围伤害、击飞向量、可选毁地形
        │   ├── ai/                         # AI 状态机与战术控制
        │   │   ├── TurretAimController.java # 独立炮塔偏航/俯仰平滑追踪
        │   │   ├── BroadsideNavGoal.java   # 战列舰侧舷摆角（三炮塔齐射）
        │   │   └── AmphibiousUnloadGoal.java # 登陆艇靠岸 -> 放跳板 -> 释放单位
        │   ├── network/                    # 1.21.1 CustomPacketPayload + StreamCodec 网络同步包
        │   ├── client/                     # 纯客户端渲染与交互代码（严禁服务端引用）
        │   │   ├── model/                  # DefaultedEntityGeoModel 与骨骼偏航/俯仰驱动
        │   │   ├── renderer/               # GeoEntityRenderer + AutoGlowingGeoLayer + 裁剪盒外扩
        │   │   ├── particle/               # 自定义体素烟雾与曳光粒子类
        │   │   ├── input/                  # 载具操控与切武器按键映射（KeyMapping）
        │   │   └── hud/                    # 准星、载具状态与指挥 HUD
        │   ├── mixin/                      # 预留 Mixin 包（原生 API 优先，按需启用）
        │   └── datagen/                    # 数据生成器（语言、伤害类型、标签、配方）
        └── resources/
            ├── villagerwarfare.mixins.json # Mixin 配置文件
            ├── assets/villagerwarfare/
            │   ├── geo/entity/             # GeckoLib 4 实体模型 (.geo.json，必须含 entity/ 子目录)
            │   ├── animations/entity/      # GeckoLib 4 实体骨骼动画 (.animation.json)
            │   ├── textures/
            │   │   ├── entity/             # 单位贴图 (<unit>.png) 与自发光层 (<unit>_glowmask.png)
            │   │   ├── item/               # 物品与指挥工具贴图
            │   │   └── particle/           # 硝烟、火光、碎块粒子贴图
            │   ├── lang/                   # zh_cn.json / en_us.json 语言文件
            │   ├── sounds/                 # 单声道 .ogg 音效
            │   └── sounds.json             # 音效索引
            └── data/
                ├── villagerwarfare/
                │   └── damage_type/        # 弹道、穿甲、高爆、连发机枪自定义伤害定义
                └── minecraft/tags/damage_type/
                    ├── bypasses_cooldown.json      # 高射速绕过无敌帧
                    ├── no_knockback.json           # 禁用原版固定击退（由弹道独立控制冲量）
                    └── avoids_guardian_thorns.json # 禁用荆棘反伤
```

---

## 六、分阶段实施路线（MVP 计划）

1. **Phase 0：环境与工程初始化**
   - 检查本机 JDK / Git / Python / ffmpeg 环境；
   - 初始化 Forge/NeoForge Gradle 工程，集成 GeckoLib 4 与 Parchment 映射，跑通 `compileJava` / `runClient`。
2. **Phase 1：最小可玩闭环（固定炮塔 + 基础步兵）**
   - 实现 `BaseShellEntity` + `ShellStats` + 无敌帧绕过 + 自定义方块烟雾/曳光粒子；
   - 落地 `[塔] 机枪塔`（跑通独立旋转炮塔骨骼 + 自发光层）与 `[枪] 霰弹兵`。
3. **Phase 2：进阶武器与轻型载具**
   - 落地 `[枪] 狙击手`（连续射线穿透）、`[重] 重装铁傀儡`（加特林 + 制导导弹切换）、`[车] 侦察车`（驾驶 + 180° 后置旋转机枪）。
4. **Phase 3：重型载具与舰艇**
   - 落地 `[车] 步战车`（8 人班组运载部署）→ `[舰] 登陆艇`（跳板动画 + 舱位释放坦克/步兵）→ `[舰] 战列舰`（多部件碰撞箱 + 侧舷摆角 AI + 三主炮 9 发齐射）。

---

## 七、已确认工程选型与本机环境基线

1. **目标 Minecraft 版本与加载器**：**Minecraft `1.21.1` + NeoForge `21.1.x`**（基于 `ModDevGradle 2.x` + `ParchmentMC 2024.11.17` + `GeckoLib 4.9.x`）。
2. **核心玩法定位**：**AI 沙盒模拟交战/指挥为主，关键载具与机甲同时支持玩家骑乘接管操控**（驾驶位与炮塔武器位解耦仲裁）。
3. **本机环境状态**：
   - **JDK**：Microsoft OpenJDK `21.0.9` LTS（`JAVA_HOME` 已配置就绪）
   - **Git**：`2.52.0.windows.1`（已初始化 `main` 分支）
   - **Python**：`3.12.10`（可用于占位贴图、`.geo.json` 原型生成及资源批处理脚本）
   - **IDE**：IntelliJ IDEA `2024.1.5`
   - **ffmpeg**：暂未安装（Phase 0–1 非阻塞，后续制作单声道 `.ogg` 音效时按需通过 `winget` 安装）

---

## 八、待办任务与团队分工（TODO）

当前团队分工与待开发任务已统一维护于 [docs/TODO.md](TODO.md)，欢迎协作者按任务编号认领：

- **完善重装机甲种类生态**（现有：**通用型机甲** `HeavyMechEntity`）
  - `[TODO-MECH-01]` **堡垒机甲**：比通用型机甲更厚重、成本更高、可挂载武器槽位更多、血量与护甲更高，通过牺牲灵活性换取更强火力值。
  - `[TODO-MECH-02]` **迅捷机甲**：比通用型机甲更灵活、速度更快、成本更低；移除肩部武器槽且血量护甲更低，但拥有**液压突进**能力。
