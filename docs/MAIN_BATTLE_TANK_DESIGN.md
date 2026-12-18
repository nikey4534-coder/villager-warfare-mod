# 主战坦克（Main Battle Tank）外观、体量与骨骼设计文档

> 所属模组：《村民重装军武》（Villager Warfare）
> 当前阶段：超重型体量定型（非架设态 `4.40` 格高）、双形态外观规范、架设动作/判断条件、3 槽专属武器改装及修复清单定型（`2026-12-18`）

---

## 一、画风定位与超重型体量基准

严格承接《村民重装军武》现有 `bastion_mech`（堡垒重装机甲）与 `cannon_turret`（加农炮塔）的美术规范：

- **几何风格**：硬边子体素（Sub-Voxel）高密度方块堆叠，`16 px = 1 格`，全部由矩形体素块与倾角方块装甲板构成，禁用高模光滑曲面。
- **贴图风格**：哑光像素风（Matte Pixel Art）+ `1 px` 暗色板缝描边（`OUTLINE: #14181C`）+ 轻微像素噪点。
- **超重型体量定位（已定型）**：定位为**陆战主力超重型攻城载具（陆地战列舰级）**，非架设状态下即拥有压过通用重装机甲的压迫体量，架设展开后主炮高度与占地跨度全面超越堡垒重装机甲。
  - **机动形态（Tank Mode）**：**宽 `6.00` 格（`96.0 px`）× 高 `4.40` 格（`70.4 px`，不含细天线）× 长 `8.80` 格（`140.8 px`）**
  - **架设形态（Siege Mode）**：**宽 `8.90` 格（`142.4 px`）× 高 `5.75` 格（`92.0 px`，至抬升攻城炮口顶）× 长 `10.00` 格（`160.0 px`）**

### 模组内全单位实模尺寸对比（基于现有 `.geo.json`）

| 单位 | 宽 W（格 / px） | 高 H（格 / px） | 长 D（格 / px） | 占地面积（格²） | 外包体积（格³） |
| :--- | :--- | :--- | :--- | :--- | :--- |
| 霰弹兵 (`shotgun_villager`) | 0.96 / 15.4 | 2.16 / 34.6 | 1.56 / 25.0 | 1.5 | 3.2 |
| 通用重装机甲 (`heavy_mech`) | 2.56 / 41.0 | 3.29 / 52.6 | 2.66 / 42.6 | 6.8 | 22.4 |
| 加农炮塔 (`cannon_turret`) | 3.00 / 48.0 | 4.00 / 64.0 | 5.38 / 86.0 | 16.1 | 64.5 |
| 堡垒重装机甲 (`bastion_mech`) | 3.89 / 62.2 | 5.27 / 84.4 | 3.39 / 54.3 | 13.2 | 69.5 |
| **主战坦克 · 机动形态（新版）** | **6.00 / 96.0** | **4.40 / 70.4** | **8.80 / 140.8** | **52.8** | **232.3** |
| **主战坦克 · 架设形态（新版）** | **8.90 / 142.4** | **5.75 / 92.0** | **10.00 / 160.0** | **89.0** | **511.8** |

![主战坦克与重型机甲、堡垒机甲体积对比](./images/mbt_scale_comparison.jpg)

---

## 二、双形态概念预览

### 1. 机动形态（Tank Mode · 四履带分体底盘）

![主战坦克机动形态概念图](./images/mbt_tank_mode.jpg)

### 2. 架设形态（Siege Mode · X 形履带锁地 + 攻城重炮）

![主战坦克架设形态概念图](./images/mbt_siege_mode.jpg)

---

## 三、核心机械结构设计（参考《星际争霸2》攻城坦克）

### 1. 四组独立分体式履带舱（底盘核心）
- 取消传统一体式长履带，改为 **前二后二共 4 组重装甲独立履带总成**，通过粗壮方柱液压转轴与中央车体相连。
- **机动形态**：4 组履带舱平行收拢在车体四角正常行驶；前缘挡泥板带黄黑斜向警戒条纹。
- **架设形态**：无需额外“外挂细腿”，直接由 **4 组厚重履带舱本身向外放射状平转约 42°–45° 并向下倾压贴地**，形成稳固的 **X 形重甲斜撑底座**；同时车体正下方伸出单组紧凑型**中央液压地锚爪**锁死地面。

### 2. 中央装甲车体
- **大倾角首上装甲**：采用斜置方块装甲板拼接，中央嵌有 `emerald_plate` 风格的**绿宝石菱形发光派系徽章**（`#34FFB9`），上方紧邻驾驶室青绿发光潜望镜与两侧进气格栅。
- **尾部动力舱**：保留穿孔金属散热格栅（`vented_metal`），与现有重型单位共享工业设计语言。

### 3. 双形态可变炮塔与攻城主炮
- **机动形态武器**：紧凑低矮的方形重甲炮塔，正面平置**双联装短身管主炮**，顶置可独立旋转的方盒式车长周视瞄准镜（青绿发光镜头）、储物箱与双根细体素通信天线。
- **架设形态武器（解锁终极攻城武器）**：
  - 原双联装主炮向左右两侧滑开锁止，腾出中央炮架空间。
  - 炮塔中央伸出一门**大口径、高仰角（约 32°–35°）重型脉冲攻城炮**，厚重枪铁灰与橄榄绿复合炮罩侧面内嵌**青绿色 `#34FFB9` 蓄能导轨**。
  - 炮塔尾部同步向后推出双组重型配重平衡块，裸露大面积**炽橙色 `#FF6C1C` 高温散热栅格核心**（既解释重炮散热机制，又提供架设态背部弱点的清晰视觉提示，呼应 `bastion_mech` 的散热弱点设计）。

---

## 四、配色方案与自发光通道（`_glowmask.png`）

配色直接沿用 `tools/model_gen/generate_bastion_mech_assets.py` 与 `generate_cannon_turret_assets.py` 的共享军工色板：

| 视觉区域 | 基础贴图色板 / 材质 | 自发光通道（`AutoGlowingGeoLayer`） |
| :--- | :--- | :--- |
| 车体与炮塔主装甲 | 橄榄绿 `#485638`、暗橄榄 `#2E3A26`、四色林地迷彩（`#445236` / `#303C28` / `#5A503A` / `#262C22`） | 无 |
| 机械关节 / 炮管 / 履带 | 装甲板岩灰 `#32383A`、枪铁灰 `#444A52`、深枪铁 `#22262C`、底盘黑 `#181B20` | 无 |
| 履带前缘警示带 | 警戒黄 `#EABC28` + 深炭黑 `#181B20`（2–3 px 斜条纹） | 无 |
| 派系徽章 / 瞄具 / 潜望镜 | 深枪铁镜框 + 绿宝石底板 | 青绿色 `#34FFB9` + 中心高光 `#D6FFF4` |
| 攻城主炮蓄能导轨 | 炮身两侧内嵌导轨槽 | 架设态常亮 `#34FFB9`，蓄力/装填时脉冲高亮至 `#D6FFF4` |
| 炮塔尾舱散热配重核心 | 穿孔金属格栅（`vented_metal`） | 架设态弹出后常亮炽橙色 `#FF6C1C`（开火/过热脉冲呼吸） |

---

## 五、GeckoLib 4 骨骼层级与变形参数（适配 `4.40` 格车高）

坐标系严格遵循项目约定：正前方 `-Z`、左侧 `+X`、右侧 `-X`、上方 `+Y`，`16 px = 1 格`。采用**旋转轴分层 + 瞄准与变形解耦**设计，确保 Java 程序化追踪不与关键帧动画冲突。

### 1. 完整骨骼层级树（含枢轴 `pivot` 像素坐标）

```text
root [0, 0, 0]                                      # 实体根节点
└── chassis [0, 22, 0]                              # 中央车体主干（架设时微降 -3.0 px）
    ├── hull_armor [0, 22, 0]                       # 斜面首上装甲、绿宝石徽章、潜望镜、尾部格栅
    ├── belly_anchor_housing [0, 11, -18]           # 车腹液压地锚座
    │   └── belly_anchor_pad [0, 7, -18]            # 地锚爪（架设时沿 -Y 下伸 -8.5 px 锁地）
    │
    ├── track_fl_yaw [28, 18.5, -30]                # 左前履带舱 · 水平外摆轴（+Y 转 +42°）
    │   └── track_fl_pod [37, 18.5, -33]            # 左前履带总成（外倾 16° 贴地）
    ├── track_fr_yaw [-28, 18.5, -30]               # 右前履带舱 · 水平外摆轴（+Y 转 -42°）
    │   └── track_fr_pod [-37, 18.5, -33]           # 右前履带总成
    ├── track_rl_yaw [31.5, 18.5, 30]               # 左后履带舱 · 水平外摆轴（+Y 转 -42°）
    │   └── track_rl_pod [41, 18.5, 33]             # 左后履带总成
    ├── track_rr_yaw [-31.5, 18.5, 30]              # 右后履带舱 · 水平外摆轴（+Y 转 +42°）
    │   └── track_rr_pod [-41, 18.5, 33]            # 右后履带总成
    │
    └── turret_yaw [0, 41, 4]                       # 炮塔水平旋转轴（Java 程序化 360° 追踪）
        └── turret_lift [0, 41, 4]                  # 炮塔升降层（架设时沿 +Y 抬升 +4.5 px）
            ├── turret_body [0, 48, 4]              # 炮塔主体装甲、侧储物箱
            ├── commander_sight_yaw [11, 63, -4]    # 车长周视瞄具（可独立扫描旋转）
            ├── antenna_l [20, 61, 26]              # 左通信天线（行进/开火惯性微晃）
            ├── antenna_r [-20, 61, 26]             # 右通信天线
            │
            ├── rear_bustle_l [13, 50, 30]          # 左尾舱散热配重（架设时沿 +Z 后推并外展）
            ├── rear_bustle_r [-13, 50, 30]         # 右尾舱散热配重（露出炽橙色高温散热核心）
            │
            ├── twin_gun_pitch [0, 50, -18.5]       # 机动双联炮 · 俯仰轴（仅机动态程序化俯仰）
            │   ├── twin_gun_slide_l [9.5, 50, -18.5]   # 左炮横移导轨（架设时沿 +X 滑开 +15 px）
            │   │   └── twin_barrel_l [9.5, 50, -26]    # 左炮管（独立后坐 +5.5 px）
            │   └── twin_gun_slide_r [-9.5, 50, -18.5]  # 右炮横移导轨（架设时沿 -X 滑开 -15 px）
            │       └── twin_barrel_r [-9.5, 50, -26]   # 右炮管（独立后坐 +5.5 px）
            │
            └── siege_cannon_pitch [0, 52, -7.5]    # 攻城重炮 · 高仰角俯仰轴（架设时抬升 25°~40°）
                └── siege_cannon_extend [0, 52, -7.5]   # 重炮伸出滑轨（机动态内缩 +26 px，架设归零伸出）
                    ├── siege_barrel_recoil [0, 52, -26] # 重炮炮管主体（长行程开火后坐 +16.5 px）
                    ├── siege_energy_rails [0, 52, -33]  # 青绿蓄能导轨（自发光脉冲/显隐控制）
                    └── siege_muzzle_flash [0, 52, -78]  # 炮口星形火光（默认隐藏，开火触发）
```

### 2. 双形态关键骨骼变换参数（`deploy: 0.0 → 1.0`）

| 骨骼分组 | 机动形态（`deploy = 0.0`） | 架设形态（`deploy = 1.0`） | 视觉作用 |
| :--- | :--- | :--- | :--- |
| `chassis` | `posY = 0` | `posY = -3.0 px` | 车体重心下沉锁死 |
| `track_fl_yaw` / `track_rr_yaw` | `rotY = 0°` | `rotY = +42°` | 左前、右后履带舱向外放射展开 |
| `track_fr_yaw` / `track_rl_yaw` | `rotY = 0°` | `rotY = -42°` | 右前、左后履带舱向外放射展开，构成 X 底座 |
| `track_*_pod`（4 组履带总成） | `rotZ / rotX = 0°` | 外端下倾 `16°`，微降 `Y -1.8 px` | 四组履带斜压贴地 |
| `belly_anchor_pad` | `posY = 0` | `posY = -8.5 px` | 中央液压地锚爪砸实地面 |
| `turret_lift` | `posY = 0` | `posY = +4.5 px` | 抬高炮塔，为高仰角重炮留出净空 |
| `twin_gun_slide_l` / `_r` | `posX = 0`（并列居中） | `posX = +15.0 / -15.0 px`，`posZ = +7.5 px` | 双联机动炮向左右后方退开让位 |
| `siege_cannon_extend` | `posZ = +26.0 px`（内缩隐藏） | `posZ = 0`（完全伸出） | 重型脉冲攻城炮从炮塔中央推出 |
| `siege_cannon_pitch` | `rotX = 0°` | `rotX = +32°`（待发仰角，可随弹道微调） | 呈现标志性攻城高抛仰角姿态 |
| `rear_bustle_l` / `_r` | `posZ = 0, rotY = 0°` | `posZ = +10.0 px, rotY = ±14°` | 尾舱配重弹出，暴露炽橙色散热弱点核心 |

### 3. 形态切换动画节奏与代码分工（已升级，详见第六章）
- **实模骨骼对齐说明**：上表 5.1–5.2 为初版设计基准；实际已生成的 `70` 骨模型（`tools/model_gen/generate_main_battle_tank_assets.py`）已引入 `track_*_arm` 伸缩臂（履带外摆角 `±36°`、保持平直贴地 `Y = 0`）、`siege_cannon_mount_pitch`（与程序骨 `siege_cannon_pitch` 解耦）、`siege_barrel_stage2`、`turret_vent_core` 及 `rear_bustle_*_glow` 等骨骼，下文第六章全部基于该实际 `70` 骨层级编写。
- **变形节奏**：由初版 `1.5s` 三段式升级为 **重型 5 拍非对称方案**——架设展开 `2.00s`（`40 ticks`）、收起撤收 `1.60s`（`32 ticks`），具体节拍、SFX/VFX 与判断条件见 **第六章**。
- **Java `setCustomAnimations` 与动画源分工**：`.animation.json` 保留为变形动画的单一视觉源（确保 Blockbench 与 `render_mbt_preview.py` 1:1 预览）；服务端通过 `DATA_DEPLOY_PROGRESS`（`0.0 → 1.0`）同步过渡进度，Java 侧 `setCustomAnimations` 负责 4 根程序瞄准骨（`turret_yaw`、`commander_sight_yaw`、`twin_gun_pitch`、`siege_cannon_pitch`，动画中零关键帧）的实时追踪与过渡期俯仰平滑衔接，严格遵守 `AGENTS.md` §3/§4。

---

## 六、架设动作与架设判断条件规范（`2026-12-18` 已定型，待代码落地）

> **已确认决策**：① 动作节奏采用 **重型 5 拍（架设 `2.0s / 40t`，收起 `1.6s / 32t`）**；② 地形与空间校验采用 **平衡模式（旋转 5 点、允许 `1` 格缓坡、忽略草/雪/树叶）**；③ AI 自动架设采用 **战术分流（`> 38` 格任意地面目标；`22–38` 格仅高价值/集群）**。

### 1. 架构不变量
- **零新增骨骼**：完全复用现有 `70` 骨 `main_battle_tank.geo.json`。
- **全程贴地补偿（`Y_min = 0.00 px`）**：因 `track_*_arm` 挂在 `chassis` 下，车体顿挫与砸地过冲**仅使用 `chassis.posY`**，并在 `track_*_arm.posY` 做**等量反向补偿**（地锚砸地瞬间的 `chassis` 过冲同理在 `belly_anchor_pad.posY` 补偿），**不对 `chassis` 施加 `rotX/rotZ`**。
- **瞄准骨解耦**：`turret_yaw`、`commander_sight_yaw`、`twin_gun_pitch`、`siege_cannon_pitch` 在 `.animation.json` 中保持零关键帧，并在 `MainBattleTankModel` 每帧绝对覆写。
- **真实 20 Hz 计时**：所有驻留、冷却、最短保持与失稳计时均在 `MainBattleTankEntity.tickServerSystems()` 中基于 `tickCount` 差值计算（禁止在 10 Hz `Goal` 中用 `ticks++`，符合 `AGENTS.md` §6）。

### 2. 架设展开 `deploy`（`2.00s = 40 ticks`，`hold_on_last_frame`）

| 节拍 | 时间 / Tick | 关键骨骼运动与缓动 | 音效（SFX）与粒子（VFX） |
| :--- | :--- | :--- | :--- |
| **Beat 1 · 制动泄压** | `0.00–0.30s` (`t 0–6`) | `chassis.posY: 0 → -0.40 → 0`（`track_*_arm` 反向补偿）；双天线前倾回弹（`rotX: 0 → -8° → +2°`）；`tread_a/b` 显式归 `[1,1,1]`；**Java** 在 `0.00–0.35s` 将 `twin_gun_pitch` 平滑归 `0°`（防斜炮切穿炮塔前颊） | `t 0`：低音液压制动 `PISTON_EXTEND`（`0.55F`）+ 轻短泄压 `FIRE_EXTINGUISH`（`0.35F, 1.5F`）；四角液压基座向外喷出白色 `CLOUD` / `VOXEL_SMOKE` 蒸汽 |
| **Beat 2 · 悬臂外伸与 X 形摆展** | `0.20–0.85s` (`t 4–17`) | ① `0.20–0.50s` `track_*_arm` 先水平外伸（前 `±7.8`、后 `±5.5 px`，`easeOutCubic`），减少旋转擦碰基座；② `0.40–0.85s` `track_*_yaw` 外摆 `±36°`（`easeInOutCubic`）；③ `0.45–0.85s` `track_*_pod` 沿导轨外滑（前 `-10.5`、后 `+9.5 px`，`easeOutQuart`）；④ **轮组伴随搓转**：`sprocket_f/r` 与 `wheel_1..3` 随外滑方向滚动（前 `+95°`、后 `-95°`）；`0.85s` 到位微顿 `-0.35 px` | `t 9, 13, 17`：四履带中点扬起贴地 `VOXEL_SMOKE` 与 `BlockParticleOption` 碎屑；`t 10` 悬臂到位锁止 `IRON_TRAPDOOR_CLOSE`（`0.62F`）；`t 17` 履带 X 形锁扣 `IRON_DOOR_CLOSE`（`0.60F`） |
| **Beat 3 · 沉降与地锚砸地** | `0.85–1.30s` (`t 17–26`) | `chassis.posY: 0 → -3.45 px`（`1.20s`，`easeInCubic`）→ `-3.00 px`（`1.30s`，`easeOutQuad`）；`track_*_arm` 严格反向 `+3.45 → +3.00 px`；`belly_anchor_pad` `0.88–1.20s` 加速下砸 `0 → -8.05 px` → `1.30s` 稳至 `-8.50 px`（在 `t 24` 砸实地面且不插方块）；双天线剧烈甩动回弹（`-11° → +5° → 0°`） | **`t 24`（砸地瞬间）**：重锤 `ANVIL_LAND`（`0.52F`）+ 闷响撞击；地锚点 `(0, +2.84b F)` 爆发 `VOXEL_DEBRIS` + `BlockParticleOption` + `VOXEL_SMOKE` 冲击环，四履带外沿同步扬尘（参考 `BastionMechEntity.emitAnchorLockImpact`） |
| **Beat 4 · 顶升炮塔与尾舱弹开** | `1.15–1.65s` (`t 23–33`) | `turret_lift.posY: 0 → +4.75 → +4.50 px` 露出八角升降颈柱；**双联炮 L 形两段退位**（`1.18–1.40s` 先横移 `±11.8 px`，`1.32–1.58s` 再后缩 `+18.0 px`）；`rear_bustle_l/r` `1.25–1.65s` 后推 `+10.5 px`、外移 `±2.2 px`、外展 `±14°`；`turret_vent_core`（`1.25s`）与 `rear_bustle_*_glow`（`1.35s`）亮起 | `t 24` 炮塔顶升 `PISTON_EXTEND`（`0.85F`）；`t 30` 尾舱弹开向炮塔后方喷出 `VOXEL_SMOKE` 散热蒸汽 |
| **Beat 5 · 两段出炮与充能自检** | `1.40–2.00s` (`t 28–40`) | `1.38s` `siege_cannon_extend` 显形，`1.40–1.72s` 一级滑出（`+20 → 0 px`，`easeOutCubic`）；`1.56–1.86s` `siege_barrel_stage2` 二级套筒甩出（`+32 → 0 px`，`easeOutQuart`），到位微震 `-0.25 px`；`1.52–2.00s` `siege_cannon_mount_pitch` 抬升 `0° → -32.0°`（`easeInOutSine`）；`1.65s` `siege_energy_rails` 亮起；`1.82–2.00s` `siege_energy_rails_pulse` 与 `turret_vent_core_pulse` 闪过一次充能自检脉冲 | `t 37` 炮管闭锁 `IRON_DOOR_CLOSE`（`0.95F`）；`t 39` 充能就绪轻音 `BEACON_POWER_SELECT`（低音量 `1.35F`）；进入 `STATE_SIEGE` 并施加护甲/韧性加成与位移免疫 |

### 3. 收起撤收 `undeploy`（`1.60s = 32 ticks`，`hold_on_last_frame`，非对称缓动）
保留每段缓动曲线（禁止丢弃 `easing` 做线性倒放），按“**先收炮 → 合舱降塔 → 拔锚起升 → 收腿入槽**”顺序执行：
- **`0.00–0.45s`**：`siege_energy_rails` 熄灭；**Java** 在 `0.00–0.25s` 将 `siege_cannon_pitch` 从当前角平滑拉回 `-32°`；二级/一级炮管先后缩回并放平 `0°`（配泄压蒸汽与 `PISTON_CONTRACT`）。
- **`0.35–0.80s`**：双联炮 **L 形逆序归位**（先前推再并拢）；尾舱散热板闭合锁死（`glow` 熄灭）；`turret_lift` 降回 `0` 并微顿锁止。
- **`0.70–1.05s`**：`belly_anchor_pad` 拔起回 `0`；`chassis` 顶升回 `0`（`track_*_arm` 同步反向 `-posY` 补偿）。
- **`0.95–1.60s`**：`track_*_pod` 回滑、`track_*_yaw` 回正 `0°`（轮组反向滚动 `-95°`、少量扬尘）→ `track_*_arm` 缩回液压基座。使用 `hold_on_last_frame`（`thenPlayAndHold`）避免 `1–2 tick` 网络延迟导致末端跳帧。

### 4. 过渡期瞄准、待机与架设物理
- **炮塔水平预瞄**：`DEPLOYING` 期间 `turret_yaw` 允许以慢速（`1.6°/tick`）预转向目标；`UNDEPLOYING` 期间冻结炮塔偏航或缓慢回中。
- **俯仰零跳变衔接**：`DEPLOYING` 后半段将 `serverGunPitch` 与 `clientGunPitch` 同步锁在 `-32.0F`，进入 `STATE_SIEGE` 首帧 `siege_cannon_pitch` 补偿角为 `0°`。
- **待机与装填反馈（`siege_idle`）**：`tread_a/b` 显式保持 `[1,1,1]`（同样加入 `idle` 默认值）；装填末期（距下次开火 `≤ 18 ticks`）驱动 `siege_energy_rails_pulse` 渐强脉冲提示即将发射；开火后 `turret_vent_core_pulse` 缓退并偶发尾部散热白烟。
- **位移免疫与属性加成**：`DEPLOYING / SIEGE / UNDEPLOYING` 期间覆写 `knockback` / `push` / `isPushable() = false`；`STATE_SIEGE` 期间附加临时属性修正 `ARMOR +6`、`ARMOR_TOUGHNESS +4`（进入 `UNDEPLOYING` 时移除）。
- **裁剪包围盒**：`MainBattleTankEntity` 覆写 `getBoundingBoxForCulling()`（对齐 `AbstractModularMechEntity` 惯例），外扩至覆盖架设态 `±5.2 × 6.5 × ±5.5` 格。

### 5. 状态机与控制姿态（`DeployState × StanceMode`）
将原单一布尔 `DATA_MANUAL_SIEGE` 升级为 `DATA_STANCE_MODE`：
- `AUTO (0)`：AI 按三层条件自动展开与撤收（默认）。
- `MANUAL_SIEGE (1)`：玩家手动锁定架设（跳过战术/目标条件，**仍执行**物理安全校验与应急撤收）。
- `MANUAL_TANK (2)`：玩家手动锁定机动（行军/转移时禁止 AI 自动展开）。

```mermaid
stateDiagram-v2
    [*] --> TANK
    TANK --> DEPLOYING: "手动请求 且 场地安全\n或 AUTO 满足三层条件且驻留≥12t"
    DEPLOYING --> SIEGE: "progress=1.0 (40t)"
    DEPLOYING --> UNDEPLOYING: "脚下失稳/浸液\n或手动极早期取消(<10t)"
    SIEGE --> UNDEPLOYING: "手动解除\n或 AUTO 满足撤收条件\n或 失稳/浸液应急撤收"
    UNDEPLOYING --> TANK: "progress=0.0 (32t)\n记录撤收冷却 80t"
```

- **中途右键防错位**：`DEPLOYING / UNDEPLOYING` 期间右键仅更新 `DATA_STANCE_MODE`；若处于 `DEPLOYING` 极早期（`< 10 ticks`，未下砸地锚）可直接中止回退，否则完成当前过渡后在下一 tick 按新 `StanceMode` 自动收敛。
- **交互防误触与失败反馈**：仅友军/创造模式玩家**空手**（或非 `TacticalBatonItem` / 非刷怪蛋）主手右键时切换（与准星对准按 `E` 打开改装界面互不冲突）；场地不通过时拒绝切换，向操作玩家在 ActionBar 显示本地化原因，并在违规方块刷红/琥珀色 `DustParticleOptions` 粒子（复用 `StructurePlacementValidator` 反馈风格）。

### 6. 三层架设判断条件

#### 第一层：物理与地形硬条件（`TankDeploySiteValidator`，手动 & 自动共用，平衡模式）
不直接套用要求 `9×10` 绝对平整的 `StructurePlacementValidator`，改为按 `yBodyRot` 旋转的 **精确 5 点实际接地几何**，每 `10 ticks` 缓存一次：
1. **自身状态**：`onGround() == true`、`|deltaMovement.y| < 0.08`、`!isInWaterOrBubble() && !isInLava()`。
2. **旋转 5 点接地采样**（单位：格，`+L` 为左、`+F` 为前，源自 `15:12` 版 `.geo.json`）：
   - **中央车腹地锚（1 点）**：`(0.00 L, +2.84 F)`（`Z = -45.5 px`）— 须在 `[floorY - 1, floorY]` 内命中坚固非液体顶面（`isFaceSturdy(UP)`）。
   - **四组展开履带平直接地段（每组 `inner / center / outer` 共 3 点）**：
     - 左前 `fl`：`(+2.37, +2.40)`、`(+3.03, +3.31)`、`(+3.69, +4.22)`（右前 `fr` 镜像 `L` 取反）
     - 左后 `rl`：`(+2.31, -2.35)`、`(+2.97, -3.26)`、`(+3.64, -4.17)`（右后 `rr` 镜像 `L` 取反）
   - **合格标准**：全部 4 组履带每组 3 点中至少 **2 点**在 `[floorY - 1, floorY]` 内命中坚固非液体支撑；任意点命中水/岩浆直接判 `LIQUID_BLOCKED`；所有命中支撑面高度极差 `maxY - minY <= 1` 格（允许 `1` 格自然缓坡，拒绝 `≥ 2` 格陡坎）。
3. **侧向展开净空**：4 组履带的 `center` 与 `outer`（半宽 `0.65` 格），检查 `Y ∈ [tankY + 0.5, tankY + 2.0]` 无非树叶实心碰撞方块（忽略可替换草/雪/花与 `BlockTags.LEAVES`）。
4. **顶部净空**：以炮塔枢轴 `(0, -0.25 F)` 为中心、半径 `1.8` 格，检查 `Y ∈ [tankY + 4.0, tankY + 6.0]` 无非树叶实心碰撞方块（覆盖 `5.75` 格总高）。
5. **硬实体互斥**：4 履带 `center` 附近无其他 `canBeCollidedWith() && !isPushable()` 实体（防止两辆坦克/炮塔履带叠死）；步兵与玩家不阻挡。
6. **炮口/初段弹道净空（仅自动）**：参考 `TurretBarrelObstacleSolver`，沿解算发射方向采样 `1.2–4.4` 格炮管段与前 `8–12` 格抛物线，避免对着眼前近墙架设自阻。
7. **失败原因枚举**：`AIRBORNE`、`LIQUID_BLOCKED`、`NO_FOUNDATION`、`SLOPE_TOO_STEEP`、`SPACE_BLOCKED`、`LOW_CEILING`、`ENTITY_OVERLAP`、`FIRE_LINE_BLOCKED`。

#### 第二层：AI 自动架设战术条件（仅 `AUTO`，战术分流）
- **基础前提**：有效敌对目标、非空中单位（`!UnitTagHelper.isAir(target)`）、`hasLineOfSight(target)`、距离 `22.0 <= dist <= 74.0` 格、半径 `16.0` 格内无其他敌对地面单位，且满足撤收再架设冷却（`≥ 80t`）与场地失败退避冷却（`≥ 25t`）。
- **触发场景（满足其一）**：
  1. **超双联炮射程（`38.0 < dist <= 74.0`）**：任意非空中目标均触发（若为孤立单个 `HP ≤ 15` 轻甲且寻路畅通，可优先推进）。
  2. **高价值 / 集群目标（`22.0 <= dist <= 38.0`）**：`UnitTagHelper.isHeavyTarget(target)`（`ARMORED / MASSIVE / STRUCTURE`）或 `UnitTagHelper.isActivelyShielded(target)`；**或**目标周围 `4.0` 格内存在 `≥ 3` 名敌对地面单位（复用 `AoETargetingHelper` 计数工具）。单个普通轻甲目标在 `22–38` 格内不架设，保持机动用双联炮清理。
  3. **推进受阻（`18.0 <= dist <= 38.0`）**：导航无路径或连续 `30 ticks` 水平位移 `< 0.5` 格，但射界通畅 → 就地架设。
- **配套索敌补强**：`FactionNearestTargetGoal` 的 `retargetIntervalTicks` 设为 `20`，并在 `tickServerSystems` 每 `10 ticks` 独立执行一次半径 `16.0` 格全向近身威胁扫描。

#### 第三层：撤收条件与迟滞参数总表
- **常规自动撤收（仅 `AUTO`，满足任一）**：
  - 脱战超时：无有效目标连续 `100 ticks`（`5.0s`）。
  - 近身威胁（全向扫描）：任意敌对地面单位 `< 14.0` 格持续 `20 ticks`；**紧急贴脸**（`< 10.0` 格，或 `≥ 2` 名 `< 13.0` 格）**立即撤收并跳过最短保持时间**。
  - 尾部散热区受袭：连续 `35 ticks` 内受到炮塔后方 `±60°`、距离 `≤ 18` 格的持续攻击。
  - 持续失能：主目标超出 `74.0` 格，或连续 `80 ticks`（`4.0s`）被阻挡无法开火且射程内无其他可打击目标。
- **强制应急撤收（`AUTO` 与 `MANUAL_SIEGE` 均强制触发）**：`!onGround()` 连续 `10 ticks` 或 `isInWaterOrBubble() || isInLava()` 连续 `6 ticks`；若原为 `MANUAL_SIEGE`，自动退回 `AUTO` 并向附近同阵营玩家发送提示。

| 参数 | 定型值 | 说明 |
| :--- | :--- | :--- |
| 架设条件驻留（Dwell） | `12 ticks`（`0.6s`） | 防止目标在边界或树干后闪一下即架设 |
| 场地校验缓存 / 失败退避 | `10t` / `25t` | 降低扫描开销；失败后继续机动换位再检 |
| 展开 / 收起时长 | `40t`（`2.0s`）/ `32t`（`1.6s`） | 5 拍展开 + 非对称先炮后腿收起 |
| 最短架设保持时间 | `60 ticks`（`3.0s`） | 防止刚架好即收起（紧急贴脸/失稳可跳过） |
| 撤收后再架设冷却 | `80 ticks`（`4.0s`） | 避免反复原地起落（手动右键无视） |
| 脱战 / 受阻自动撤收 | `100t`（`5.0s`）/ `80t`（`4.0s`） | 对齐堡垒机甲与现有实体 |
| 近身撤收 / 紧急贴脸 | `< 14m` 持 `20t` / `< 10m` 立即 | 与 `22m` 自动架设线形成 `8m` 迟滞带 |
| 失稳 / 浸液应急撤收 | `10t` / `6t` | 防止悬空或水下保持架设 |

### 7. 后续代码落地涉及文件与待修清单
- `tools/model_gen/generate_main_battle_tank_assets.py`：更新 `deploy`（40t 5 拍）/ `undeploy`（32t 非对称缓动、`hold_on_last_frame`）、补充 `tread_a/b` 默认复位与轮组伴随搓转，并重新生成 `.animation.json` 与预览图。
- `src/main/java/.../entity/vehicle/TankDeploySiteValidator.java`（新增）：旋转 5 点地形/净空/硬实体/前段弹道校验与粒子提示。
- `src/main/java/.../entity/vehicle/MainBattleTankEntity.java`：接入 `DATA_DEPLOY_PROGRESS`、`DATA_STANCE_MODE`、分拍 SFX/VFX、三层条件与防抖计时、位移免疫与护甲/韧性加成、全向近身扫描与 `retargetIntervalTicks = 20`、中途右键队列与空手防误触，并覆写 `getBoundingBoxForCulling()`。
- `src/main/java/.../client/model/MainBattleTankModel.java`：修复 `twin_gun_pitch` / `siege_cannon_pitch` 切换瞬跳与 `DEPLOYING → SIEGE` 低头跳变，接入装填末期 `siege_energy_rails_pulse`。
- `src/main/resources/assets/villagerwarfare/lang/{zh_cn,en_us}.json`：补充三态切换与 8 项场地失败提示键。
- **关联备注（待单独确认）**：`ShellStats.MBT_SIEGE_SHOCK_SHELL`（`speed = 2.75, gravity = 0.036`）在 `14–74` 格平地上的真空低伸仰角仅 `1.9°–10.3°`，会被 `MainBattleTankEntity.SIEGE_MAX_PITCH = -12.0F` 截断；后续调弹道时建议一并核查，不在架设逻辑落地时擅自改动弹道数值。

---

## 七、模块化武器槽位设计（3 槽坦克专属，`2026-12-18` 已定型，待代码落地）

> **已确认决策**：① 采用 **3 槽布局（1 炮塔顶置 RCWS + 2 炮塔中后侧挂架）**；② **全部使用坦克专属新武器模块**（与现有机甲武器双向隔离，不可混装）；③ **禁止装配任何能量护盾发生器**（双侧挂架仅限输出型模块）。
> 原有的**双联装主炮**与**180mm 脉冲攻城炮**保留为车体固有主武器，不纳入槽位替换，以保证双形态轮廓与变形动画完整。

### 1. 挂点布局、坐标与净空核对（基于 `15:12` 版 `70` 骨实模）

所有新挂点均挂载在 `turret_lift` 之下，随炮塔同步 `360°` 旋转与升降：

| 槽位 | 槽位类型（`MechSlotType` 新增） | 枢轴 `pivot`（px） | 活动射界（程序控制） | 空槽外观 | 与变形/现有部件净空核对 |
| :--- | :--- | :--- | :--- | :--- | :--- |
| **槽 0 · 炮塔顶置遥控武器站（RCWS）** | `TANK_ROOF_WEAPON` | `[+11.0, 62.8, -1.0]` | `360°` 独立偏航<br>`-55° ~ +18°` 俯仰 | 保留左顶舱盖与 IFF 状态灯 | 位于炮塔顶板 `X ∈ [-17.5, +17.5]` 内；外移至 `+11.0` 避开攻城炮（`X ∈ [-8.5, +8.5]`）、右侧车长瞄具（`[-9.5, 61.5, -5.0]`）、后右帆布包（`[-5.5, 62.8, +16.5]`）与后左双天线（`[+16.5, 61.2, +20.5]`）。模块总高须 `≤ 12 px`（架设态顶高 `≤ 4.77` 格，低于攻城炮口 `5.75` 格，不突破 `6.0` 格顶高校验）。 |
| **槽 1 · 炮塔左侧战术挂架** | `TANK_SIDE_POD` | `[+23.0, 56.5, +8.5]` | 随炮塔偏航（可选 `±20°` 独立微调）<br>`-40° ~ +10°` 俯仰 | 显示现有卡其色帆布包（安装后自动隐藏） | 吊舱长度须 `≤ 11 px`（`Z ∈ [+3.0, +14.0]`），严格位于架设态后缩双联炮（`Z ≤ +2.3`）之后、尾舱门（`Z ≥ +21.1`）之前，**与变形零干涉**。 |
| **槽 2 · 炮塔右侧战术挂架** | `TANK_SIDE_POD` | `[-23.0, 56.5, +8.5]` | 随炮塔偏航（可选 `±20°` 独立微调）<br>`-40° ~ +10°` 俯仰 | 显示装甲护盖 `side_mount_r_bare_cap`（安装后隐藏） | 与槽 1 严格镜像对称，同样处于 `Z ∈ [+3.0, +14.0]` 安全区间。 |

### 2. 新增骨骼层级（严格遵守 `AGENTS.md` §1/§3/§4）

```text
turret_lift [0, 41, 4]
├── roof_mount_yaw [11.0, 62.8, -1.0]           # 程序骨：零关键帧，每帧绝对覆写
│   └── roof_mount_pitch [11.0, 66.5, -1.0]     # 程序骨：零关键帧
│       └── roof_mount_recoil [11.0, 66.5, -2.5]# 后坐子骨：仅在此骨施加 setPosZ
│           ├── roof_weapon_hmg                 # 按已装模块切换 hidden
│           ├── roof_weapon_autocannon
│           └── roof_weapon_aglauncher
├── side_mount_l_pitch [23.0, 56.5, 8.5]        # 程序骨：零关键帧（如需微调再外包 side_mount_l_yaw）
│   └── side_mount_l_recoil [23.0, 56.5, 8.5]   # 后坐子骨：仅在此骨施加 setPosZ
│       ├── side_l_atgm_pod
│       ├── side_l_rocket_pod
│       └── side_l_ap_cannon
└── side_mount_r_pitch [-23.0, 56.5, 8.5]       # 程序骨：零关键帧（镜像）
    └── side_mount_r_recoil [-23.0, 56.5, 8.5]  # 后坐子骨
        ├── side_r_bare_cap                     # 空槽护盖
        ├── side_r_atgm_pod
        ├── side_r_rocket_pod
        └── side_r_ap_cannon
```

- 现有左侧卡其色帆布包（`[+23.6, 48.0, +12.0]`）需从 `turret_body` 拆至独立子骨 `turret_pack_l`，以便在槽 1 装入模块时隐藏。
- 空槽或切换模块时，必须显式将对应挂点的 `yaw / pitch / recoil` 骨骼归零。
- 每条副武器开火均须从其自身枢轴与实模炮管长执行 `ClipContext.Block.COLLIDER` 与近距离防穿模夹紧（`AGENTS.md` §5）。

### 3. 坦克专属武器模块目录（初始数值基准，落地时可微调）

采用独立枚举/物品族（如 `TankWeaponItem` + `TankWeaponKind`，与 `MechWeaponItem` / `MechWeaponKind` 隔离），均**禁止装配护盾发生器或机甲近战武器**。

#### A. 顶置遥控武器站模块（`TANK_ROOF_WEAPON` · 防空 / 清杂 / 近防自卫）

| 模块 ID | 中文名 | 射程 | 弹种与节奏 | 战术定位与特攻倾向 |
| :--- | :--- | :--- | :--- | :--- |
| `tank_roof_hmg` | `12.7mm 遥控重机枪` | `44` 格 | 高速直瞄连射（无预热，响应快） | 全天候通用清杂与自卫；对轻甲 `×1.25`、空中 `×1.20` |
| `tank_roof_autocannon` | `双联 20mm 防空机炮` | `52` 格 | 交替高速曳光弹（仰角可放宽至 `-65°`） | 专精反空与高速目标；对空中 `×1.55`、轻甲 `×1.20`，索敌优先 `AIR` |
| `tank_roof_aglauncher` | `40mm 近防榴弹发射器` | `4–28` 格 | `3` 连发轻型抛物线高爆（`2.4` 格溅射） | 弥补架设态 `< 14` 格死区，驱离贴脸步兵群；对轻甲/步兵/生物 `×1.35` |

#### B. 炮塔双侧挂架模块（`TANK_SIDE_POD` · 仅限输出型，双侧独立冷却交替发射）

| 模块 ID | 中文名 | 射程 | 弹种与节奏 | 战术定位与特攻倾向 |
| :--- | :--- | :--- | :--- | :--- |
| `tank_side_atgm_pod` | `四联装反坦克导弹巢` | `56` 格 | `4` 联装制导导弹（复用 `GuidedMissileEntity`） | 反重甲/拆塔斩杀；对巨型 `×1.50`、重甲 `×1.45`、建筑 `×1.40`、盾卫 `×1.25` |
| `tank_side_rocket_pod` | `六联装 80mm 火箭巢` | `12–48` 格 | `6` 发快速齐射面覆盖（`2.8` 格溅射） | 中远距压制步兵集群与阵地；对轻甲/步兵 `×1.30`、建筑 `×1.20`（复用 `AoETargetingHelper` 准入） |
| `tank_side_ap_cannon` | `双联高初速穿甲炮` | `60` 格 | 精准直瞄穿甲弹（贯穿 `1–2` 目标） | 架设态主炮装填间隙点杀高威胁单目标；对巨型 `×1.50`、重甲 `×1.45`、盾卫 `×1.40` |

### 4. 双态协同规则与改装界面复用
- **双态运作**：
  - `TANK_ROOF_WEAPON` 拥有独立副目标（优先 `AIR` / 近身 `< 16` 格敌对地面单位 / 轻甲），**`STATE_TANK` 与 `STATE_SIEGE` 均独立开火**；`DEPLOYING / UNDEPLOYING` 期间暂停并缓慢归平。
  - `TANK_SIDE_POD` 在 **`STATE_TANK` 与 `STATE_SIEGE` 均独立运作**，双侧交错冷却避免同时齐射浪费弹药；`DEPLOYING / UNDEPLOYING` 期间暂停。
- **复用 `MechModMenu` / `MechModScreen`**：
  - 从 `AbstractModularMechEntity` 抽取最小共享接口 `IModularChassis`（暴露 `getChassisSpec()`、`getWeaponInventory()`、`canBeModifiedBy()`、`tryBeginModification()`、`endModification()`、`isUnderModification()`、`setInGuiPreview()` 等），由 `AbstractModularMechEntity` 与 `MainBattleTankEntity` 共同实现。
  - `MechChassisSpec` 新增 `MAIN_BATTLE_TANK`（`3` 槽、`maxShieldGenerators = 0`、`hasDeployMode = true`、`previewScale ≈ 8.5F`），100% 复用现有 3D 实时预览改装界面。
  - 槽位校验严格匹配 `MechSlotType`（`TANK_ROOF_WEAPON` / `TANK_SIDE_POD`），机甲武器与坦克武器**无法交叉放入**。
- **交互与隔离**：
  - 准星对准坦克按 `E` 打开改装界面；`ClientInputHandler` 与 `C2SOpenMechModPayload` 的距离判定需从“质心 `6.0–6.5` 格”升级为 **AABB 表面距离 `≤ 5.5` 格**，防止在架设态车头前因体量过大而无法打开。
  - 改装中（`isUnderModification() == true`）须冻结移动、炮塔追踪、自动架设与开火，并在 `MainBattleTankModel` 与音效层接入 `isInGuiPreview()` / `isUnderModification()` 隔离（`AGENTS.md` §2/§8.8）。
  - 若后续为专属模块新增 `.ogg` 音效，须统一为单声道 `44100 Hz`、`preload: true`、统一 `attenuation_distance`、基础 `volume <= 1.0F`。

---

## 八、代码与资产巡检修复清单（`2026-12-18`）

> 以下为对照当前代码与模型实查出的遗漏项（不含第六章已列出的架设动作/条件缺口；`armored / ground / massive / mechanical / vehicle` 5 项标签、`ControlTenacityHelper` 毒素与流血免疫、双语键、渲染器注册与 `clientTrackingRange(18)` 均已确认正常）。

### 1. 高优先级（直接影响表现或战斗逻辑）
- [ ] **行进动画客户端不触发**：`MainBattleTankEntity.java:631` 同时检查 `state.isMoving() && getDeltaMovement().horizontalDistanceSqr() > 1.0E-4D`；远程客户端 `PathfinderMob` AI 行走通常不同步 `deltaMovement`，应改为仅判 `state.isMoving()`（或基于位置差），与 `ShotgunVillagerEntity` / `ShieldVillagerEntity` 一致。
- [ ] **架设态仍会被击退推滑**：实现 `IDisplacementAnchored`（`ControlTenacityHelper` 对 `ARMORED` 存在 `0.08D` 水平击退下限，单靠 `KNOCKBACK_RESISTANCE = 1.0` 无法完全免疫位移）。
- [ ] **禁止横移蟹行 & 专属转向控制**：参考 `AbstractModularMechEntity` 接入 `ForwardOnly` `MoveControl` 与自定义 `BodyRotationControl`，避免机动态斜向平移与朝向漂移。
- [ ] **校准炮管长度常量**：`TWIN_BARREL_LENGTH` 从 `2.65` 修正为 `2.3125`（`37.0/16`），`SIEGE_BARREL_LENGTH` 从 `4.35` 修正为 `4.01875`（`64.3/16`），避免炮口粒子悬空飘在炮口前 `~0.33` 格。
- [ ] **补全目标校验与攻城炮开火保护**：
  - `isValidCombatTarget` 改为使用 `getFaction().isHostileTo(...)`，并过滤 `isSpectator()` 与创造模式玩家（`canAttack`）。
  - `STATE_SIEGE` 下的主炮排除 `AIR` 单位并优先重甲/集群；进入 `STATE_SIEGE` 时给 `nextFireTick` 施加 `10–15 ticks` 就绪缓冲。
  - 接入 `TurretBarrelObstacleSolver` 防止 `4.0` 格攻城炮与 `2.3` 格双联炮旋转穿墙。
- [ ] **补齐受击/死亡/行驶音效**：覆写 `getHurtSound`（金属受击）、`getDeathSound`（返回 `null`，由 `MachineDestructionHelper` 接管）与 `playStepSound`（重型履带行进声）。
- [ ] **屏蔽异常原版 `Mob` 行为**：`FloatGoal` 在 `isImmobileMode()` 下禁用；覆写 `canBeLeashed()` 返回 `false`、`onClimbable()` 返回 `false`（防止被拴绳牵引或爬梯子/藤蔓）。

### 2. 中优先级（机制兑现与物理精度）
- [ ] **实现背部 `±60°` 散热弱点**：在 `hurt()` 中于 `STATE_SIEGE` 期间对来自炮塔后方 `±60°` 的攻击施加弱点倍率（参考 `BastionMechEntity` 的 `1.5×`）。
- [ ] **实体裁剪箱与多部位碰撞箱**：在 `MainBattleTankEntity` 覆写 `getBoundingBoxForCulling()`；按第九章规划补充 `PartEntity` 覆盖探出 `4.8 × 4.4` 碰撞箱 `2.0–2.6` 格的前后车体、履带与尾部散热区。
- [ ] **消除生成/读档首帧朝向跳变**：在 `finalizeSpawn` 同步初始 `DATA_BODY_YAW`；在 `readAdditionalSaveData` 一并恢复 `yBodyRotO / yRot / yRotO / yHeadRot / yHeadRotO`。
- [ ] **刷怪蛋防卡墙校验**：评估将 `MAIN_BATTLE_TANK_SPAWN_EGG` 由 `DeferredSpawnEggItem` 升级为 `MilitaryStructureSpawnEggItem`（配 `PlacementSpec`），防止贴墙/室内生成 `4.8 × 4.4` 坦克窒息。

### 3. 低优先级与资产/文档同步
- [ ] **专属解体配置**：将 `die()` 中暂借的 `S2CMachineDestructionPayload.PROFILE_BASTION_MECH` 替换为坦克专属解体 profile。
- [ ] **预览与改装状态隔离**：`registerControllers` 接入 `isInGuiPreview()`；实体与模型接入 `isUnderModification()`。
- [ ] **模型 `15:12` 微瑕（按需）**：前琥珀色示廓灯被前液压基座与首下斜板遮挡、后尾灯外侧被挡 `1.15 px`、4 块石板唇边完全包埋在基座本体内、后履带展开内前角嵌入后基座 `2.62–2.73 px`。
- [ ] **文档 §五.1–§五.2 同步**：后续落地武器槽位后，将 §五.1–§五.2 初版草稿骨骼表（`42°` / `16°` 倾角 / 对称天线）统一替换为含 3 槽挂点的最新实模骨骼树。
- [ ] **攻城弹仰角截断复核**：`ShellStats.MBT_SIEGE_SHOCK_SHELL`（`speed = 2.75, gravity = 0.036`）平地真空低伸仰角 `1.9°–10.3°` 被 `SIEGE_MAX_PITCH = -12.0F` 截断（待单独确认弹道方案）。

---

## 九、后续扩展与工程注意点

- **多部位碰撞箱（`PartEntity`）**：由于新体量达到 `6.0 × 4.4 × 8.8` 格（架设态达 `8.9 × 5.75 × 10.0` 格），远超单实体正方形 Hitbox 精度上限，后续实现建议参考 `bastion_mech` 使用多部位 `PartEntity` 拆出车体、炮塔与尾部散热弱点判定区。
- **阵营涂装复用**：主装甲迷彩与车首绿宝石徽章区域独立分块，后续扩展 `RAIDER` 或 `RED` / `BLUE` 阵营时仅需替换贴图与自发光色。
