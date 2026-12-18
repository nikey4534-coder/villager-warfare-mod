# 堡垒型重装机甲 · 三视图

本目录的图片由 `tools/three_view/render_three_view.py` 直接读取模组资源生成，**不依赖游戏内截图**：

- 几何：`src/main/resources/assets/villagerwarfare/geo/entity/bastion_mech.geo.json`
- 贴图：`src/main/resources/assets/villagerwarfare/textures/entity/bastion_mech.png`

脚本会复算 85 根骨骼的层级矩阵（含架设态的程序化姿态），逐面采样每个方块的六面独立 UV，
再用 z-buffer 做正投影栅格化并叠加零件描边。

## 文件

| 文件 | 说明 |
| :--- | :--- |
| `bastion_mech_three_view_full.png` | 2600×2300 图纸：正视图 / 侧视图(+X) / 俯视图 + 尺寸标注 + 零件图例 |
| `bastion_mech_front_full.png` | 正视图（−Z → +Z），透明背景，780×1052 |
| `bastion_mech_side_full.png` | 侧视图（+X → −X），透明背景，678×1052 |
| `bastion_mech_top_full.png` | 俯视图（+Y → −Y），透明背景，780×678 |

## 绘制约定

- 姿态取 **驻锚架设态**（`deploy = 1.0`）：骨盆下沉 2 px、大腿液压撑杆外倾 20.5°、
  背部龙门架抬升到 82.5 px 且俯仰归零；其余骨骼取模型静止角（动画一律不参与）。
- 轴向遵循 GeckoLib 约定：机体正前方 **−Z**、右侧 **−X**、左侧 **+X**、上方 **+Y**。
  正视图屏幕左为 +X（机甲左侧），侧视图机体面朝屏幕右侧，俯视图上方为机尾。
- 尺寸标注是模型像素，**16 px = 1 格**；当前配置的包围盒为 62.2 × 86.9 × 52.9 px
  （3.89 × 5.43 × 3.31 格），未计入动画摆动与枪口特效。
- 图纸配置：左臂链锯拳、右臂加特林、左肩四联导弹舱、右肩榴弹炮、背部超重型磁轨炮。

## 重新生成

```bash
python tools/three_view/render_three_view.py                  # 默认输出到 three-view/
python tools/three_view/render_three_view.py --loadout siege  # 换一套武装（siege / rocket / bare）
python tools/three_view/render_three_view.py --out docs/three-view
```

`--loadout` 只切换骨骼显隐（与 `BastionMechModel` / `MechModelBoneHelper` 的换装规则一致），
枢轴位置与包围盒不受影响，所以换装后尺寸标注仍然有效。

## 已知建模现象（非渲染误差）

侧视图在小腿与膝部之间能看到一条贯穿前后的空隙：`left_leg` / `right_leg` 的小腿方块顶端
止于 y = 15.4，膝部方块自 y = 18.4 起，中间只靠前后两块护板（z 方向）遮挡，正视图看不出来，
侧视与俯视会露缝。需要的话可以在 `.geo.json` 里补一块 y 15.4 → 18.4 的膝部填充。
