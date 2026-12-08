# 村民重装军武 (Villager Warfare)

基于 **Minecraft Java Edition `1.21.1`** + **NeoForge `21.1.215`** + **GeckoLib 4 (`4.9.5`)** 开发的现代体素军武村民、重装机甲与防御工事作战 Mod。

---

## 核心已实现模块

- **弹道与战斗核心 (`com.villagerwarfare.combat` / `ai`)**
  - `RaycastHelper`：步进射线命中检测、弹道防穿模、曳光与碎屑网络广播
  - `TurretAimController` / `TurretBarrelObstacleSolver`：独立炮塔偏航/俯仰平滑追踪与近距防穿模夹紧
  - `CustomExplosion`：自定义范围伤害与体素破片特效
- **单位与防御工事 (`com.villagerwarfare.entity`)**
  - 步兵：`ShotgunVillagerEntity`（霰弹兵）、`ShieldVillagerEntity`（防爆盾兵）
  - 防御工事：`QuadMgTurretEntity`（2×2×2 四联装重机枪塔）、`CannonTurretEntity`（3×4×3 加农炮塔）
  - 重装机甲：`HeavyMechEntity`（多武器臂部/肩部挂载与改装）
  - 选址校验：`StructurePlacementValidator` 与 `PlacementSpec`（部署军武建筑前检测地形与可用空间）
- **模块化枪械、瞄具与开镜系统 (`com.villagerwarfare.item` / `menu` / `client`)**
  - `AssaultRifleItem`：500 RPM 全自动步枪、换弹机制、3 槽改枪台（瞄具 / 枪口 / 弹匣）
  - 瞄具模块：`HOLO_1X`（1.25x 全息）、`ACOG_4X`（4.0x 战术瞄准镜）、`SNIPER_8X`（8.0x 精密狙击镜）；未装瞄具禁止右键开镜，开镜期间保持枪械/瞄具稳定并将移速限制在蹲姿移速以内
  - 绿点准星 HUD（`FirearmCrosshairHud`）与 Windows 中文输入法兼容（`WindowsImeController`）
- **开发环境自动化测试代理 (`com.villagerwarfare.client.devtest` + `tools/playtest/`)**
  - 通过 `FMLEnvironment.production` 与 `build.gradle` `jar` 任务 `exclude` 双重隔离，正式发布包零残留

---

## 环境要求

- **JDK 21**（推荐 Microsoft OpenJDK 21 LTS）
- **Git**
- **Python 3.10+**（可选，仅用于运行 `tools/model_gen/` 资产生成脚本或 `tools/playtest/dev_agent.py`）

---

## 快速开始

```powershell
# 启动中文开发测试客户端（建议附加 --no-daemon 避免残留后台进程）
.\gradlew.bat runClient --no-daemon

# 仅编译代码与处理资源
.\gradlew.bat compileJava processResources --no-daemon

# 打包发布 JAR（自动排除 devtest 测试类，产物位于 build/libs/）
.\gradlew.bat jar --no-daemon
```

Windows 下也可直接双击根目录的 `Start-VillagerWarfare.bat` 启动测试客户端；Linux/macOS 开发者可直接运行 `./gradlew runClient --no-daemon`。首次启动客户端或 IDE 同步时，Gradle 前置任务 `initClientOptions` 会在 `run/options.txt` 不存在时自动初始化默认配置（简体中文、关闭教程提示），不会覆盖你已有的本地设置。

### 首次拉取与网络加速说明

- 首次构建或执行 `runClient` 时会联网拉取 **Gradle 8.10.2**、**NeoForge**、**Parchment**、**Mojang 原版资产** 以及 **`dl.cloudsmith.io`（GeckoLib）**。
- 若下载缓慢，建议配合**本地代理**或镜像源：
  - 命令行临时指定：附加 Gradle JVM 参数 `-Dhttp.proxyHost=127.0.0.1 -Dhttp.proxyPort=<端口> -Dhttps.proxyHost=127.0.0.1 -Dhttps.proxyPort=<端口>`；
  - 全局持久化配置：在用户目录 `~/.gradle/gradle.properties`（Windows 为 `%USERPROFILE%\.gradle\gradle.properties`）中写入对应的 `systemProp.http.*` / `systemProp.https.*` 代理属性。
- 若仅面向**内部小圈子协作者**提速，可私下共享一份清理过本机路径信息的 `GRADLE_USER_HOME` 预热缓存，并由协作者通过本地环境变量 `GRADLE_USER_HOME` 指定使用（**请勿**将该缓存打包上传至公开 GitHub Releases）。

---

## 协作与工程规范文档

- [AGENTS.md](AGENTS.md) — 武装实体坐标系、双端同步、骨骼覆写与后坐层级强制开发规范
- [CHANGELOG.md](CHANGELOG.md) — 项目版本与每日开发改动日志
- [docs/PLAN.md](docs/PLAN.md) — 整体单位规划与技术架构设计
- [docs/TODO.md](docs/TODO.md) — 团队待办任务清单与重装机甲生态扩展规划
- [docs/DEV_PLAYTEST_AGENT.md](docs/DEV_PLAYTEST_AGENT.md) — 开发环境自动化控制与视觉测试接口说明
