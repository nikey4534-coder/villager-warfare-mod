# Dev-Only Client Playtest Agent (方案 A)

为解决 Windows 沙盒 / UIPI 桌面隔离导致的跨进程键鼠模拟失败问题，在《村民重装军武》Mod 内置了一套**仅限开发环境（Dev-only）**的客户端操控与视觉闭环接口。

---

## 1. 两层生产零残留隔离

1. **编译打包层（`build.gradle`）**：
   `jar` 任务配置了 `exclude 'com/villagerwarfare/client/devtest/**'`，正式打包产物 `build/libs/villagerwarfare-*.jar` 中不包含任何测试控制器字节码。
2. **运行时加载层（`VillagerWarfareClient.java`）**：
   仅当 `!FMLEnvironment.production` 且未显式设置 `-Dvillagerwarfare.devAgent=false` 时，才通过反射加载 `DevTestAgentController.register()`。静态代码中不直接引用任何 `devtest` 类。

---

## 2. 文件 IPC 协议（`run/dev_agent/`）

客户端启动后（包括停留在主菜单 `TitleScreen` 时），控制器自动在 `run/dev_agent/` 初始化：

- `state.json`：每 10 ticks（约 0.5 秒）及每次指令完成后原子更新一次实时状态快照（当前界面、`pauseOnLostFocus`、存档列表、玩家坐标/朝向/手持武器与弹药、ADS 进度与瞄具状态、测距与屏息体力、最近 ActionBar 提示、容器槽位、附近 48 格实体状态与朝向）。
- `inbox/cmd_<id>.json`：外部脚本写入并原子重命名（`.tmp` -> `.json`）的指令文件，客户端读取后立即删除并按 Tick 驱动执行。
- `outbox/resp_<id>.json`：执行完成后原子输出的响应 JSON，包含 `ok`、`error`、`screenshotPath`、`screenshots` 与最新 `state`。
- `shots/*.png`：在 `RenderFrameEvent.Post` 截取真实 OpenGL 主帧缓冲画面（`Screenshot.takeScreenshot(mc.getMainRenderTarget())`），于 IO 线程池异步写入磁盘并在落盘后才返回响应。

---

## 3. Python 驱动常用命令（`tools/playtest/dev_agent.py`）

无需任何第三方库（仅使用 Python 3.12 标准库）。先启动开发客户端（`Start-VillagerWarfare.bat` 或桌面快捷方式），然后可执行：

```powershell
# 查看客户端存活与实时状态
python tools/playtest/dev_agent.py status

# 开启/结束测试会话（临时关闭 pauseOnLostFocus 并退出暂停界面，结束时自动恢复）
python tools/playtest/dev_agent.py session start
python tools/playtest/dev_agent.py session end

# 从标题页自动进入最近存档（或指定存档名）
python tools/playtest/dev_agent.py load-world

# 手持枪械测试：选槽、瞄准实体、点击、长按开镜/屏息/开火并中途抓拍
python tools/playtest/dev_agent.py hotbar 0
python tools/playtest/dev_agent.py look --entity minecraft:pillager --shot target_aim
python tools/playtest/dev_agent.py use --tap --shot no_optic_warning
python tools/playtest/dev_agent.py use --hold 25 --hold-breath --fire-ticks 10,16 --capture-at 10,18 --shot-prefix sniper

# 改枪台真实容器操作（打开 WeaponModScreen、装卸瞄具/消音器/扩容弹匣、抓拍面板）
python tools/playtest/dev_agent.py weapon-mod --slot 0 --optic 1x --muzzle suppressor --mag extended --shot-open mod_ui

# 持续按住 / 松开某按键（适合分步交互测试）
python tools/playtest/dev_agent.py keys --down use
python tools/playtest/dev_agent.py shot scope_hold
python tools/playtest/dev_agent.py keys --up use

# 一键执行全套冒烟实测剧本（枪械+绿点准星+3款瞄具+改枪台+炮塔选址部署+兵种交战）
python tools/playtest/dev_agent.py batch tools/playtest/scenarios/smoke_playtest.json
```

---

## 4. 支持的 Action 清单

`ping` / `get_state`、`begin_session`、`end_session`、`load_world`、`resume_game`、`close_screen`、`set_camera`、`run_command`、`select_hotbar`、`look`、`turn_mouse`、`key_down`、`key_up`、`release_all`、`move`、`hold_keys`、`attack`、`use`、`reload`、`open_inventory`、`open_weapon_mod`、`click_slot`、`mod_weapon`、`wait`、`screenshot`、`batch`。

任意单个 Action 均可附加 `"screenshot": "<name>"`（CLI 对应 `--shot <name>`），在动作完成并渲染一帧后自动输出 PNG 截图路径。
