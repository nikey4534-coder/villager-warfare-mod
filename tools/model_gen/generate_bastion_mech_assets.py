"""Generates GeckoLib 4 model, animations, 2048x2048 matte texture, emissive glowmask,
and 32x32 item icons for the Bastion Heavy Mech ([重] 堡垒重装机甲 / bastion_mech)
plus all 4 dorsal deployable heavy weapon modules and spawn egg.

Run from repo root:
    python tools/model_gen/generate_bastion_mech_assets.py
"""

from __future__ import annotations

import json
import math
from pathlib import Path
from typing import List, Optional

from geo_builder import Color, DualTextureAtlas, GeoModelBuilder, shade, write_png

ASSETS = Path(__file__).resolve().parents[2] / "src" / "main" / "resources" / "assets" / "villagerwarfare"
TEX_ITEM = ASSETS / "textures" / "item"
MOD_ITEM = ASSETS / "models" / "item"

PELVIS_LIFT_PX: float = 6.0      # pelvis & hip pivot at Y=31.0 (compact knee + stocky armored thigh)
UPPER_BODY_LIFT_PX: float = 4.0  # torso pivot at Y=34.5 (tight emerald chest directly above pelvis belt)

OLIVE_MAIN: Color = (72, 86, 56, 255)
OLIVE_DARK: Color = (46, 58, 38, 255)
OLIVE_LIGHT: Color = (94, 110, 74, 255)
CAMO_WOODLAND = (
    (68, 82, 54, 255),
    (48, 60, 40, 255),
    (90, 80, 58, 255),
    (38, 44, 34, 255),
)
ARMOR_SLATE: Color = (50, 56, 58, 255)
GUNMETAL: Color = (68, 74, 82, 255)
GUNMETAL_DARK: Color = (34, 38, 44, 255)
GUNMETAL_LIGHT: Color = (114, 122, 132, 255)
CHASSIS_DARK: Color = (24, 27, 32, 255)
BRASS: Color = (214, 174, 62, 255)
SHELL_RED: Color = (188, 46, 42, 255)
BORE_BLACK: Color = (14, 16, 18, 255)
GLOW_CYAN_GREEN: Color = (52, 255, 185, 255)
GLOW_CYAN_BLUE: Color = (82, 232, 255, 255)
GLOW_CORE: Color = (214, 255, 244, 255)
GLOW_AMBER: Color = (255, 172, 42, 255)
GLOW_EXHAUST: Color = (255, 108, 28, 255)
GLOW_WARHEAD: Color = (255, 72, 42, 255)
HAZARD_YELLOW: Color = (234, 188, 40, 255)
OUTLINE: Color = (20, 24, 28, 255)


def matte(color, noise=5, border=-10, emissive=False):
    return lambda atlas, rect: atlas.fill_matte(rect, color, noise=noise, border_delta=border, emissive=emissive)


def camo(palette=CAMO_WOODLAND):
    return lambda atlas, rect: atlas.fill_camo(rect, palette)


def hazard():
    return lambda atlas, rect: atlas.fill_hazard_stripes(rect, stripe_w=2)


def vented_metal():
    return lambda atlas, rect: atlas.fill_perforated_metal(rect, GUNMETAL, (20, 22, 26, 255))


def emerald_plate(bg=ARMOR_SLATE):
    return lambda atlas, rect: atlas.draw_emerald_emblem(rect, bg)


def optic_lens(lens=GLOW_CYAN_GREEN):
    return lambda atlas, rect: atlas.draw_glow_optic(rect, GUNMETAL_DARK, lens, GLOW_CORE)


def paint_brass_belt(atlas: DualTextureAtlas, rect) -> None:
    x0, y0, w, h = rect
    atlas.fill_matte(rect, GUNMETAL_DARK, noise=3, border_delta=-6)
    for dy in range(h):
        for dx in range(w):
            if dx % 2 == 0 and 1 <= dy <= max(1, h - 2):
                atlas.set_px(x0 + dx, y0 + dy, shade(BRASS, 8 if dy == 1 else -4))


def sym_x(rx0: float, width: float, is_left: bool) -> float:
    return (-rx0 - width) if is_left else rx0


def sym_faces(face_painters, is_left: bool):
    if not face_painters or not is_left:
        return face_painters
    remapped = {}
    for k, v in face_painters.items():
        if k == "east":
            remapped["west"] = v
        elif k == "west":
            remapped["east"] = v
        else:
            remapped[k] = v
    return remapped


def add_arm_module_bones(model: GeoModelBuilder, side: str, is_left: bool) -> None:
    """Builds heavy armored arm chassis + 6 modular arm weapons matching Bastion gimbal (±23.5, 43.5, -7.5)."""
    arm_bone = f"{side}_arm"
    cx = 23.5 if is_left else -23.5
    dy_arm = 15.0 + UPPER_BODY_LIFT_PX   # gimbal Y=43.5 vs heavy_mech 24.5
    dz_arm = -1.5                        # gimbal Z=-7.5 vs heavy_mech -6.0
    dy_fist = 15.5 + UPPER_BODY_LIFT_PX  # fist Y=42.5 vs heavy_mech 23.0
    dz_fist = -1.0                       # fist Z=-1.0 vs heavy_mech 0.0
    sign = 1.0 if is_left else -1.0

    model.add_bone(arm_bone, [cx, 54.0 + UPPER_BODY_LIFT_PX, -1.0], parent="torso")
    model.add_bone(f"{side}_fist", [cx, 38.5 + UPPER_BODY_LIFT_PX, -1.0], parent=arm_bone)
    model.add_bone(f"{side}_weapon_gimbal", [cx, 39.5 + UPPER_BODY_LIFT_PX, -7.5], parent=arm_bone)

    model.add_bone(f"{side}_gatling", [cx, 39.5 + UPPER_BODY_LIFT_PX, -7.5], parent=f"{side}_weapon_gimbal")
    model.add_bone(f"{side}_gatling_barrels", [cx, 39.5 + UPPER_BODY_LIFT_PX, -15.5], parent=f"{side}_gatling")
    model.add_bone(f"{side}_shotgun", [cx, 39.5 + UPPER_BODY_LIFT_PX, -7.5], parent=f"{side}_weapon_gimbal")
    model.add_bone(f"{side}_burst_rifle", [cx, 39.5 + UPPER_BODY_LIFT_PX, -7.5], parent=f"{side}_weapon_gimbal")

    model.add_bone(f"{side}_chainfist", [cx, 38.5 + UPPER_BODY_LIFT_PX, -1.0], parent=arm_bone)
    bar_x = cx + sign * 4.8
    model.add_bone(f"{side}_chainfist_blade", [bar_x, 17.7 + dy_fist, -10.0 + dz_fist], parent=f"{side}_chainfist")
    model.add_bone(f"{side}_chain_teeth_top", [bar_x, 20.8 + dy_fist, -14.0 + dz_fist], parent=f"{side}_chainfist_blade")
    model.add_bone(f"{side}_chain_teeth_bot", [bar_x, 14.4 + dy_fist, -14.0 + dz_fist], parent=f"{side}_chainfist_blade")
    model.add_bone(f"{side}_chainfist_sprocket_front", [bar_x, 17.7 + dy_fist, -26.5 + dz_fist], parent=f"{side}_chainfist_blade")
    model.add_bone(f"{side}_chainfist_sprocket_rear", [bar_x, 17.7 + dy_fist, -3.5 + dz_fist], parent=f"{side}_chainfist_blade")
    model.add_bone(f"{side}_seismic_hammer", [cx, 38.5 + UPPER_BODY_LIFT_PX, -1.0], parent=arm_bone)
    model.add_bone(f"{side}_pile_bunker", [cx, 38.5 + UPPER_BODY_LIFT_PX, -1.0], parent=arm_bone)
    model.add_bone(f"{side}_pile_bunker_spike", [cx, 17.5 + dy_fist - 1.0, -7.5 + dz_fist], parent=f"{side}_pile_bunker")

    # Heavy fortress shoulder axle, tiered pauldron, thick upper arm & elbow housing
    model.add_cube(
        arm_bone,
        origin=[cx - (4.0 if is_left else 1.6), 50.8 + UPPER_BODY_LIFT_PX, -5.0],
        size=[5.6, 6.4, 8.0],
        painter=matte(GUNMETAL_DARK),
    )
    model.add_cube(
        arm_bone,
        origin=[cx - (3.2 if is_left else 6.4), 47.6 + UPPER_BODY_LIFT_PX, -6.8],
        size=[9.6, 10.4, 12.4],
        painter=matte(ARMOR_SLATE),
    )
    model.add_cube(
        arm_bone,
        origin=[cx - (3.0 if is_left else 7.2), 55.6 + UPPER_BODY_LIFT_PX, -6.2],
        size=[10.2, 3.4, 11.2],
        painter=matte(OLIVE_MAIN),
    )
    model.add_cube(
        arm_bone,
        origin=[cx + sign * 6.2 - (1.4 if not is_left else 0.0), 48.6 + UPPER_BODY_LIFT_PX, -5.4],
        size=[1.4, 7.2, 9.6],
        painter=matte(OLIVE_DARK),
        face_painters=sym_faces({"west": hazard()}, is_left),
    )
    model.add_cube(arm_bone, origin=[cx - 3.8, 39.0 + UPPER_BODY_LIFT_PX, -4.8], size=[7.6, 10.2, 8.8], painter=camo())
    model.add_cube(arm_bone, origin=[cx - 4.2, 36.4 + UPPER_BODY_LIFT_PX, -5.2], size=[8.4, 4.4, 9.4], painter=matte(GUNMETAL_DARK))

    # Bare heavy siege gauntlet
    fist_bone = f"{side}_fist"
    model.add_cube(fist_bone, origin=[cx - 4.0, 22.8 + UPPER_BODY_LIFT_PX, -5.6], size=[8.0, 14.6, 9.6], painter=matte(ARMOR_SLATE))
    model.add_cube(
        fist_bone,
        origin=[cx + sign * 3.8 - (1.6 if not is_left else 0.0), 23.8 + UPPER_BODY_LIFT_PX, -5.0],
        size=[1.6, 11.4, 8.4],
        painter=matte(OLIVE_DARK),
        face_painters=sym_faces({"west": hazard()}, is_left),
    )
    model.add_cube(fist_bone, origin=[cx - 3.6, 19.8 + UPPER_BODY_LIFT_PX, -5.8], size=[7.2, 4.0, 8.0], painter=matte(CHASSIS_DARK))

    # 1. Rotary Gatling (muzzle z = -29.5 -> 22.0 px = 1.375 blocks from gimbal z = -7.5)
    g_bone = f"{side}_gatling"
    model.add_cube(g_bone, origin=[cx - 3.8, 20.4 + dy_arm, -13.8 + dz_arm], size=[7.6, 8.2, 11.6], painter=matte(GUNMETAL_DARK))
    model.add_cube(g_bone, origin=[cx - 3.0, 21.2 + dy_arm, -14.2 + dz_arm], size=[6.0, 6.6, 10.8], painter=vented_metal())
    model.add_cube(
        g_bone,
        origin=[cx - sign * 4.0 - (2.0 if is_left else 0.0), 22.8 + dy_arm, -11.2 + dz_arm],
        size=[2.0, 3.4, 5.2],
        painter=paint_brass_belt,
    )
    model.add_cube(
        g_bone,
        origin=[cx + sign * 3.8 - (1.6 if not is_left else 0.0), 25.0 + dy_arm, -13.5 + dz_arm],
        size=[1.6, 2.2, 5.4],
        painter=matte(OLIVE_DARK),
        face_painters={"north": optic_lens(GLOW_CYAN_GREEN)},
    )
    gb_bone = f"{side}_gatling_barrels"
    model.add_cube(gb_bone, origin=[cx - 0.7, 23.8 + dy_arm, -26.8 + dz_arm], size=[1.4, 1.4, 13.2], painter=matte(GUNMETAL_DARK))
    for idx in range(6):
        ang = math.radians(idx * 60.0)
        bx = cx + 1.9 * math.cos(ang)
        by = 24.5 + dy_arm + 1.9 * math.sin(ang)
        model.add_cube(
            gb_bone,
            origin=[bx - 0.56, by - 0.56, -28.0 + dz_arm],
            size=[1.12, 1.12, 14.2],
            painter=matte(GUNMETAL_LIGHT if idx % 2 == 0 else GUNMETAL),
            face_painters={"north": matte(BORE_BLACK, noise=2)},
        )
    model.add_cube(gb_bone, origin=[cx - 2.7, 21.8 + dy_arm, -25.2 + dz_arm], size=[5.4, 5.4, 1.4], painter=matte(OLIVE_DARK))

    # 2. Heavy Shotgun (muzzle z = -24.5 -> 17.0 px = 1.0625 blocks from gimbal z = -7.5)
    s_bone = f"{side}_shotgun"
    model.add_cube(s_bone, origin=[cx - 3.6, 20.8 + dy_arm, -14.2 + dz_arm], size=[7.2, 7.4, 11.4], painter=matte(ARMOR_SLATE))
    model.add_cube(
        s_bone,
        origin=[cx - 3.9, 25.4 + dy_arm, -15.0 + dz_arm],
        size=[7.8, 2.8, 10.2],
        painter=matte(OLIVE_MAIN),
        face_painters={"east": hazard(), "west": hazard()},
    )
    model.add_cube(s_bone, origin=[cx - 2.4, 17.4 + dy_arm, -12.6 + dz_arm], size=[4.8, 4.0, 5.4], painter=matte(GUNMETAL_DARK))
    for off in (-1.35, 1.35):
        model.add_cube(
            s_bone,
            origin=[cx + off - 1.15, 22.5 + dy_arm, -23.0 + dz_arm],
            size=[2.3, 2.5, 9.2],
            painter=matte(GUNMETAL_LIGHT),
            face_painters={"north": matte(BORE_BLACK, noise=2)},
        )
    model.add_cube(s_bone, origin=[cx - 3.2, 22.1 + dy_arm, -21.2 + dz_arm], size=[6.4, 3.4, 4.2], painter=vented_metal())

    # 3. Precision Burst Rifle (muzzle z = -28.5 -> 21.0 px = 1.3125 blocks from gimbal z = -7.5)
    r_bone = f"{side}_burst_rifle"
    model.add_cube(r_bone, origin=[cx - 2.6, 21.6 + dy_arm, -16.8 + dz_arm], size=[5.2, 5.8, 13.8], painter=matte(OLIVE_MAIN))
    model.add_cube(r_bone, origin=[cx - 2.8, 25.0 + dy_arm, -17.4 + dz_arm], size=[5.6, 2.4, 12.2], painter=matte(GUNMETAL_DARK))
    model.add_cube(
        r_bone,
        origin=[cx - 1.2, 23.2 + dy_arm, -27.0 + dz_arm],
        size=[2.4, 2.4, 10.6],
        painter=matte(GUNMETAL_LIGHT),
        face_painters={"north": matte(BORE_BLACK, noise=1)},
    )
    model.add_cube(r_bone, origin=[cx - 1.75, 22.7 + dy_arm, -22.2 + dz_arm], size=[3.5, 3.5, 5.8], painter=vented_metal())

    # 4. Heavy Chainfist (exact bone structure expected by ChainfistModelAnimator)
    cf_bone = f"{side}_chainfist"
    model.add_cube(cf_bone, origin=[cx - 3.8, 14.5 + dy_fist, -4.6 + dz_fist], size=[7.6, 11.4, 9.6], painter=matte(ARMOR_SLATE))
    model.add_cube(
        cf_bone,
        origin=[bar_x - 2.0, 15.2 + dy_fist, -9.5 + dz_fist],
        size=[4.0, 11.2, 16.3],
        painter=matte(OLIVE_MAIN),
        face_painters=sym_faces({"west": hazard(), "up": hazard()}, is_left),
    )
    model.add_cube(cf_bone, origin=[bar_x - 2.2, 20.0 + dy_fist, -7.8 + dz_fist], size=[4.4, 4.2, 11.4], painter=vented_metal())
    cfb_bone = f"{side}_chainfist_blade"
    model.add_cube(cfb_bone, origin=[bar_x - 1.15, 15.4 + dy_fist, -28.0 + dz_fist], size=[2.3, 4.6, 26.5], painter=matte(GUNMETAL_LIGHT))
    model.add_cube(cfb_bone, origin=[bar_x - 1.3, 16.9 + dy_fist, -26.8 + dz_fist], size=[2.6, 1.6, 23.6], painter=matte(GUNMETAL_DARK))
    model.add_cube(cfb_bone, origin=[bar_x - 0.55, 19.8 + dy_fist, -26.5 + dz_fist], size=[1.1, 0.8, 24.0], painter=matte(GLOW_AMBER, noise=0, border=0, emissive=True))
    model.add_cube(cfb_bone, origin=[bar_x - 0.55, 14.7 + dy_fist, -26.5 + dz_fist], size=[1.1, 0.8, 24.0], painter=matte(GLOW_WARHEAD, noise=0, border=0, emissive=True))
    for i in range(6):
        model.add_cube(
            f"{side}_chain_teeth_top",
            origin=[bar_x - 0.8, 20.0 + dy_fist, -23.0 + i * 3.6 + dz_fist],
            size=[1.6, 1.5, 1.6],
            painter=matte(GLOW_AMBER, noise=0, border=0, emissive=True),
        )
        model.add_cube(
            f"{side}_chain_teeth_bot",
            origin=[bar_x - 0.8, 13.9 + dy_fist, -26.6 + i * 3.6 + dz_fist],
            size=[1.6, 1.5, 1.6],
            painter=matte(GLOW_WARHEAD, noise=0, border=0, emissive=True),
        )
    for sp_name, sp_z in (
        (f"{side}_chainfist_sprocket_front", -26.5 + dz_fist),
        (f"{side}_chainfist_sprocket_rear", -3.5 + dz_fist),
    ):
        model.add_cube(sp_name, origin=[bar_x - 1.4, 17.0 + dy_fist, sp_z - 1.9], size=[2.8, 1.4, 3.8], painter=matte(GUNMETAL))
        model.add_cube(sp_name, origin=[bar_x - 1.4, 15.8 + dy_fist, sp_z - 0.7], size=[2.8, 3.8, 1.4], painter=matte(GUNMETAL_LIGHT))

    # 5. Seismic Hammer
    sh_bone = f"{side}_seismic_hammer"
    model.add_cube(sh_bone, origin=[cx - 3.6, 15.0 + dy_fist, -4.4 + dz_fist], size=[7.2, 11.2, 8.8], painter=matte(ARMOR_SLATE))
    model.add_cube(sh_bone, origin=[cx - 1.8, 5.2 + dy_fist, -2.2 + dz_fist], size=[3.6, 12.6, 4.4], painter=matte(GUNMETAL_DARK))
    model.add_cube(
        sh_bone,
        origin=[cx - 4.4, 0.8 + dy_fist, -10.2 + dz_fist],
        size=[8.8, 8.2, 17.2],
        painter=matte(OLIVE_MAIN),
        face_painters={"east": hazard(), "west": hazard(), "north": hazard()},
    )
    model.add_cube(sh_bone, origin=[cx - 4.6, 4.2 + dy_fist, -5.4 + dz_fist], size=[9.2, 1.5, 8.2], painter=matte(GLOW_AMBER, noise=0, border=0, emissive=True))

    # 6. Pile Bunker
    pb_bone = f"{side}_pile_bunker"
    model.add_cube(pb_bone, origin=[cx - 3.8, 15.2 + dy_fist, -4.8 + dz_fist], size=[7.6, 11.0, 9.6], painter=matte(ARMOR_SLATE))
    model.add_cube(pb_bone, origin=[cx - 3.2, 15.0 + dy_fist, -9.8 + dz_fist], size=[6.4, 6.8, 15.4], painter=matte(GUNMETAL_DARK))
    model.add_cube(pb_bone, origin=[cx - 3.6, 19.6 + dy_fist, -8.4 + dz_fist], size=[7.2, 2.4, 11.6], painter=matte(OLIVE_MAIN))
    pbs_bone = f"{side}_pile_bunker_spike"
    model.add_cube(pbs_bone, origin=[cx - 1.55, 16.4 + dy_fist, -22.5 + dz_fist], size=[3.1, 3.1, 14.5], painter=matte(GUNMETAL_LIGHT))
    model.add_cube(pbs_bone, origin=[cx - 0.9, 17.0 + dy_fist, -25.5 + dz_fist], size=[1.8, 1.8, 3.8], painter=matte(GLOW_CYAN_BLUE, noise=0, border=0, emissive=True))


def add_shoulder_hardpoint(model: GeoModelBuilder, prefix: str, sx: float) -> None:
    """Adds a complete mirrored shoulder weapon hardpoint (mount at Y=64.0)."""
    dy = 14.0 + UPPER_BODY_LIFT_PX  # 46.0 -> 64.0

    # Bare cap
    model.add_bone(f"{prefix}_bare_cap", [sx, 46.0 + dy, -0.5], parent="torso")
    model.add_cube(f"{prefix}_bare_cap", origin=[sx - 3.0, 46.5 + dy, -3.8], size=[6.0, 1.8, 7.4], painter=matte(GUNMETAL_DARK), face_painters={"up": hazard(), "north": hazard()})
    model.add_cube(f"{prefix}_bare_cap", origin=[sx - 2.1, 48.2 + dy, -2.2], size=[4.2, 1.0, 4.4], painter=matte(ARMOR_SLATE))

    # 1. Missile Pod (pivot ±18.0, 63.5, +0.5)
    model.add_bone(f"{prefix}_missile_mount", [sx, 46.0 + dy, -0.5], parent="torso")
    model.add_bone(f"{prefix}_missile_pod", [sx, 49.5 + dy, 0.5], parent=f"{prefix}_missile_mount")
    model.add_bone(f"{prefix}_missile_lid_top", [sx, 55.2 + dy, -6.9], parent=f"{prefix}_missile_pod")
    model.add_bone(f"{prefix}_missile_lid_bottom", [sx, 48.4 + dy, -6.9], parent=f"{prefix}_missile_pod")

    model.add_cube(f"{prefix}_missile_mount", origin=[sx - 3.3, 46.0 + dy, -3.8], size=[6.6, 2.4, 6.6], painter=matte(GUNMETAL_DARK))
    model.add_cube(f"{prefix}_missile_pod", origin=[sx - 4.8, 48.2 + dy, -6.8], size=[9.6, 7.0, 12.2], painter=matte(OLIVE_MAIN))
    for row in range(2):
        ty = 49.8 + dy + row * 2.6
        for col in range(3):
            tx = sx - 3.8 + col * 2.7
            model.add_cube(f"{prefix}_missile_pod", origin=[tx, ty, -7.1], size=[2.0, 2.0, 0.5], painter=matte(BORE_BLACK, noise=2))
            model.add_cube(f"{prefix}_missile_pod", origin=[tx + 0.5, ty + 0.5, -7.35], size=[1.0, 1.0, 0.4], painter=matte(GLOW_WARHEAD, noise=0, border=0, emissive=True))
    model.add_cube(f"{prefix}_missile_lid_top", origin=[sx - 4.6, 51.8 + dy, -7.9], size=[9.2, 3.4, 1.0], painter=matte(OLIVE_DARK))
    model.add_cube(f"{prefix}_missile_lid_bottom", origin=[sx - 4.6, 48.4 + dy, -7.9], size=[9.2, 3.4, 1.0], painter=matte(GUNMETAL_DARK), face_painters={"north": hazard()})

    # 2. Shoulder Howitzer (pivot ±18.0, 64.0, -0.5, muzzle z=-19.0 -> 1.15625 blocks)
    model.add_bone(f"{prefix}_howitzer_mount", [sx, 46.0 + dy, -0.5], parent="torso")
    model.add_bone(f"{prefix}_howitzer_turret", [sx, 50.0 + dy, -0.5], parent=f"{prefix}_howitzer_mount")
    model.add_bone(f"{prefix}_howitzer_cradle", [sx, 50.0 + dy, -0.5], parent=f"{prefix}_howitzer_turret")
    model.add_bone(f"{prefix}_howitzer_barrel", [sx, 50.0 + dy, -0.5], parent=f"{prefix}_howitzer_cradle")

    model.add_cube(f"{prefix}_howitzer_mount", origin=[sx - 3.3, 46.0 + dy, -3.8], size=[6.6, 2.2, 6.6], painter=matte(GUNMETAL_DARK))
    model.add_cube(f"{prefix}_howitzer_turret", origin=[sx - 3.4, 48.0 + dy, -3.1], size=[6.8, 2.4, 6.0], painter=matte(ARMOR_SLATE))
    model.add_cube(f"{prefix}_howitzer_cradle", origin=[sx - 2.6, 48.2 + dy, -6.2], size=[5.2, 4.4, 10.6], painter=matte(OLIVE_MAIN), face_painters={"east": hazard(), "west": hazard()})
    model.add_cube(f"{prefix}_howitzer_barrel", origin=[sx - 1.9, 48.7 + dy, -16.5], size=[3.8, 3.4, 11.0], painter=matte(GUNMETAL))
    model.add_cube(f"{prefix}_howitzer_barrel", origin=[sx - 2.4, 48.3 + dy, -19.0], size=[4.8, 4.2, 2.8], painter=matte(GUNMETAL_DARK), face_painters={"north": matte(BORE_BLACK, noise=1)})
    model.add_cube(f"{prefix}_howitzer_barrel", origin=[sx - 1.3, 52.2 + dy, -13.0], size=[2.6, 0.7, 5.0], painter=matte(GLOW_AMBER, noise=0, border=0, emissive=True))

    # 3. Anti-Materiel Cannon (pivot ±18.0, 64.2, -0.5, muzzle z=-26.0 -> 1.59375 blocks)
    model.add_bone(f"{prefix}_am_mount", [sx, 46.0 + dy, -0.5], parent="torso")
    model.add_bone(f"{prefix}_am_turret", [sx, 50.2 + dy, -0.5], parent=f"{prefix}_am_mount")
    model.add_bone(f"{prefix}_am_gun", [sx, 50.2 + dy, -0.5], parent=f"{prefix}_am_turret")
    model.add_bone(f"{prefix}_am_barrel", [sx, 50.2 + dy, -0.5], parent=f"{prefix}_am_gun")

    model.add_cube(f"{prefix}_am_mount", origin=[sx - 3.1, 46.0 + dy, -3.6], size=[6.2, 2.2, 6.2], painter=matte(GUNMETAL_DARK))
    model.add_cube(f"{prefix}_am_turret", origin=[sx - 3.2, 48.0 + dy, -3.4], size=[6.4, 2.2, 6.2], painter=matte(ARMOR_SLATE))
    model.add_cube(f"{prefix}_am_gun", origin=[sx - 2.1, 48.6 + dy, -8.8], size=[4.2, 3.6, 13.4], painter=matte(GUNMETAL_DARK))
    model.add_cube(f"{prefix}_am_barrel", origin=[sx - 1.1, 49.4 + dy, -25.5], size=[2.2, 2.0, 17.5], painter=matte(GUNMETAL_LIGHT))
    model.add_cube(f"{prefix}_am_barrel", origin=[sx - 0.5, 51.4 + dy, -24.0], size=[1.0, 0.55, 14.5], painter=matte(GLOW_CYAN_BLUE, noise=0, border=0, emissive=True))
    model.add_cube(f"{prefix}_am_barrel", origin=[sx - 1.7, 48.9 + dy, -26.2], size=[3.4, 3.0, 2.2], painter=matte(GUNMETAL_DARK), face_painters={"north": matte(BORE_BLACK, noise=1)})

    # 4. Shield Generator
    model.add_bone(f"{prefix}_shield_gen_mount", [sx, 46.0 + dy, -0.5], parent="torso")
    model.add_bone(f"{prefix}_shield_gen_core", [sx, 50.8 + dy, -0.5], parent=f"{prefix}_shield_gen_mount")
    model.add_cube(f"{prefix}_shield_gen_mount", origin=[sx - 3.6, 46.0 + dy, -4.1], size=[7.2, 2.2, 7.2], painter=matte(GUNMETAL_DARK), face_painters={"east": hazard(), "west": hazard(), "north": hazard()})
    model.add_cube(f"{prefix}_shield_gen_mount", origin=[sx - 3.0, 48.0 + dy, -3.5], size=[6.0, 2.4, 6.0], painter=matte(OLIVE_MAIN))
    model.add_cube(f"{prefix}_shield_gen_core", origin=[sx - 1.6, 50.0 + dy, -2.1], size=[3.2, 3.8, 3.2], painter=matte(GLOW_CORE, noise=0, border=0, emissive=True))
    model.add_cube(f"{prefix}_shield_gen_core", origin=[sx - 3.0, 51.0 + dy, -1.2], size=[6.0, 1.4, 1.4], painter=matte(GUNMETAL_LIGHT))
    model.add_cube(f"{prefix}_shield_gen_core", origin=[sx - 0.7, 51.0 + dy, -3.5], size=[1.4, 1.4, 6.0], painter=matte(GUNMETAL_LIGHT))
    model.add_cube(f"{prefix}_shield_gen_core", origin=[sx - 1.3, 53.6 + dy, -1.8], size=[2.6, 1.2, 2.6], painter=matte(GLOW_CYAN_BLUE, noise=0, border=0, emissive=True))


def add_back_deploy_weapons(model: GeoModelBuilder) -> None:
    """Adds dorsal lifting gantry + 4 deployable heavy weapons (pivoting at [0, 79.0, 11.0])."""
    dy = 19.0 + UPPER_BODY_LIFT_PX  # 56.0 -> 79.0 (pivot height)
    dz = 12.0                       # -1.0 -> +11.0 (pivot depth, behind the head crown at z = +1.2)

    model.add_bone("back_weapon_lift", [0.0, 56.0 + dy, -1.0 + dz], parent="torso")
    model.add_bone("back_bare_cap", [0.0, 61.0 + UPPER_BODY_LIFT_PX, 6.0], parent="torso")
    model.add_cube("back_bare_cap", origin=[-6.5, 59.8 + UPPER_BODY_LIFT_PX, 1.5], size=[13.0, 2.6, 9.6], painter=matte(ARMOR_SLATE), face_painters={"up": hazard()})
    model.add_cube("back_bare_cap", origin=[-4.2, 62.4 + UPPER_BODY_LIFT_PX, 3.0], size=[8.4, 1.5, 6.4], painter=matte(GUNMETAL_DARK))

    # Telescoping dorsal turret housing riding the lift bone: a wide bustle sunk into the
    # backpack roof (60.5) narrowing into the yaw collar at 74.2. Deployed it reads as an
    # armored turret basket behind the head; stowed it slides back down inside the pack.
    model.add_cube("back_weapon_lift", origin=[-8.0, 56.5 + UPPER_BODY_LIFT_PX, 6.0], size=[16.0, 8.0, 12.0], painter=matte(OLIVE_DARK), face_painters={"south": vented_metal(), "up": matte(GUNMETAL_DARK)})
    model.add_cube("back_weapon_lift", origin=[-8.0, 56.5 + UPPER_BODY_LIFT_PX, 5.2], size=[16.0, 2.2, 0.9], painter=matte(ARMOR_SLATE))
    model.add_cube("back_weapon_lift", origin=[-6.6, 64.5 + UPPER_BODY_LIFT_PX, 6.4], size=[13.2, 5.7, 10.2], painter=matte(GUNMETAL_DARK), face_painters={"north": hazard()})

    model.add_bone("back_weapon_turret", [0.0, 56.0 + dy, -1.0 + dz], parent="back_weapon_lift")
    model.add_bone("back_weapon_pitch", [0.0, 56.0 + dy, -1.0 + dz], parent="back_weapon_turret")

    # Shared armored yaw ring, now sitting on the pedestal head (top of the pack, not the head)
    model.add_cube(
        "back_weapon_turret",
        origin=[-5.2, 70.2 + UPPER_BODY_LIFT_PX, 7.4],
        size=[10.4, 3.4, 9.8],
        painter=matte(GUNMETAL_DARK),
        face_painters={"north": hazard(), "east": hazard(), "west": hazard()},
    )
    model.add_cube("back_weapon_turret", origin=[-4.2, 73.6 + UPPER_BODY_LIFT_PX, 8.2], size=[8.4, 1.6, 8.4], painter=matte(ARMOR_SLATE))

    # 1. Super-Heavy Railgun (muzzle z = -32.5 -> 34.0 px = 2.125 blocks from z = +1.5)
    model.add_bone("back_railgun", [0.0, 56.0 + dy, -1.0 + dz], parent="back_weapon_pitch")
    model.add_bone("back_railgun_barrel", [0.0, 56.0 + dy, -12.0 + dz], parent="back_railgun")
    model.add_cube("back_railgun", origin=[-4.2, 53.8 + dy, -11.5 + dz], size=[8.4, 6.6, 20.5], painter=matte(ARMOR_SLATE))
    model.add_cube("back_railgun", origin=[-4.8, 55.2 + dy, -9.0 + dz], size=[9.6, 3.8, 16.0], painter=matte(OLIVE_DARK))
    model.add_cube("back_railgun", origin=[4.0, 55.8 + dy, -10.5 + dz], size=[1.6, 2.6, 8.0], painter=matte(GUNMETAL_DARK), face_painters={"north": optic_lens(GLOW_CYAN_BLUE)})
    for cz in (-8.0, -3.5, 1.0):
        model.add_cube("back_railgun", origin=[-4.5, 56.2 + dy, cz + dz], size=[9.0, 1.6, 2.2], painter=matte(GLOW_CYAN_BLUE, noise=0, border=0, emissive=True))
    model.add_cube("back_railgun_barrel", origin=[-2.6, 56.8 + dy, -34.0 + dz], size=[5.2, 1.8, 22.8], painter=matte(GUNMETAL_LIGHT))
    model.add_cube("back_railgun_barrel", origin=[-2.6, 54.0 + dy, -34.0 + dz], size=[5.2, 1.8, 22.8], painter=matte(GUNMETAL))
    model.add_cube("back_railgun_barrel", origin=[-1.2, 55.6 + dy, -34.5 + dz], size=[2.4, 1.4, 23.2], painter=matte(GLOW_CORE, noise=0, border=0, emissive=True))
    model.add_cube("back_railgun_barrel", origin=[-3.0, 53.6 + dy, -35.0 + dz], size=[6.0, 5.4, 2.2], painter=matte(GUNMETAL_DARK), face_painters={"north": matte(BORE_BLACK, noise=1)})

    # 2. Siege Cannon (muzzle z = -28.5 -> 30.0 px = 1.875 blocks from z = +1.5)
    model.add_bone("back_siege_cannon", [0.0, 56.0 + dy, -1.0 + dz], parent="back_weapon_pitch")
    model.add_bone("back_siege_barrel", [0.0, 56.0 + dy, -11.0 + dz], parent="back_siege_cannon")
    model.add_cube("back_siege_cannon", origin=[-4.6, 53.4 + dy, -10.5 + dz], size=[9.2, 7.2, 19.5], painter=matte(OLIVE_MAIN), face_painters={"east": hazard(), "west": hazard()})
    model.add_cube("back_siege_cannon", origin=[-3.4, 54.2 + dy, 8.8 + dz], size=[6.8, 5.4, 4.0], painter=matte(GUNMETAL_DARK))
    model.add_cube("back_siege_cannon", origin=[-5.6, 55.6 + dy, -8.5 + dz], size=[1.4, 2.8, 6.0], painter=matte(GUNMETAL_DARK), face_painters={"north": optic_lens(GLOW_AMBER)})
    model.add_cube("back_siege_barrel", origin=[-2.6, 54.0 + dy, -28.0 + dz], size=[5.2, 5.0, 18.0], painter=matte(GUNMETAL))
    model.add_cube("back_siege_barrel", origin=[-3.1, 53.6 + dy, -18.5 + dz], size=[6.2, 5.8, 4.2], painter=matte(OLIVE_DARK))
    model.add_cube("back_siege_barrel", origin=[-3.2, 53.4 + dy, -31.0 + dz], size=[6.4, 6.0, 3.4], painter=matte(GUNMETAL_DARK), face_painters={"north": matte(BORE_BLACK, noise=1)})
    model.add_cube("back_siege_barrel", origin=[-1.6, 59.0 + dy, -24.0 + dz], size=[3.2, 0.9, 7.0], painter=matte(GLOW_AMBER, noise=0, border=0, emissive=True))

    # 3. 12-Tube Saturation Rocket Launcher (front z = -12.5 -> 14.0 px = 0.875 blocks from z = +1.5)
    model.add_bone("back_saturation_rocket", [0.0, 56.0 + dy, -1.0 + dz], parent="back_weapon_pitch")
    model.add_bone("back_rocket_pod", [0.0, 56.0 + dy, -1.0 + dz], parent="back_saturation_rocket")
    model.add_cube("back_rocket_pod", origin=[-6.6, 52.6 + dy, -14.8 + dz], size=[13.2, 8.8, 18.0], painter=matte(OLIVE_MAIN), face_painters={"east": hazard(), "west": hazard()})
    model.add_cube("back_rocket_pod", origin=[-7.0, 52.2 + dy, -13.6 + dz], size=[14.0, 2.0, 16.0], painter=matte(GUNMETAL_DARK))
    model.add_cube("back_rocket_pod", origin=[-6.0, 53.4 + dy, 3.0 + dz], size=[12.0, 7.2, 1.2], painter=vented_metal())
    for row in range(3):
        ry = 53.4 + dy + row * 2.5
        for col in range(4):
            rx = -5.4 + col * 2.9
            model.add_cube("back_rocket_pod", origin=[rx, ry, -15.0 + dz], size=[2.1, 2.0, 0.5], painter=matte(BORE_BLACK, noise=2))
            model.add_cube("back_rocket_pod", origin=[rx + 0.55, ry + 0.5, -15.25 + dz], size=[1.0, 1.0, 0.4], painter=matte(GLOW_WARHEAD, noise=0, border=0, emissive=True))

    # 4. Beacon-Guided Artillery Mortar (front z = -20.5 -> 22.0 px = 1.375 blocks from z = +1.5)
    model.add_bone("back_beacon_artillery", [0.0, 56.0 + dy, -1.0 + dz], parent="back_weapon_pitch")
    model.add_bone("back_beacon_tube", [0.0, 56.0 + dy, -4.0 + dz], parent="back_beacon_artillery")
    model.add_cube("back_beacon_artillery", origin=[-4.8, 53.2 + dy, -8.5 + dz], size=[9.6, 6.2, 15.0], painter=matte(ARMOR_SLATE))
    model.add_cube("back_beacon_artillery", origin=[-7.6, 55.2 + dy, -7.0 + dz], size=[3.0, 4.4, 4.8], painter=matte(GUNMETAL_DARK), face_painters={"north": optic_lens(GLOW_WARHEAD)})
    model.add_cube("back_beacon_artillery", origin=[4.6, 55.0 + dy, -6.0 + dz], size=[2.2, 3.8, 6.0], painter=matte(OLIVE_DARK))
    model.add_cube("back_beacon_tube", origin=[-3.0, 53.8 + dy, -22.8 + dz], size=[6.0, 6.0, 19.0], painter=matte(GUNMETAL))
    model.add_cube("back_beacon_tube", origin=[-3.6, 53.2 + dy, -23.0 + dz], size=[7.2, 7.2, 2.6], painter=matte(GUNMETAL_DARK), face_painters={"north": matte(BORE_BLACK, noise=1)})
    model.add_cube("back_beacon_tube", origin=[-1.4, 59.8 + dy, -18.0 + dz], size=[2.8, 1.0, 10.0], painter=matte(GLOW_WARHEAD, noise=0, border=0, emissive=True))


def generate_bastion_mech_model() -> None:
    atlas = DualTextureAtlas(width=2048, height=2048, seed=911)
    model = GeoModelBuilder(
        "geometry.villagerwarfare.bastion_mech",
        atlas,
        visible_bounds_w=7.5,
        visible_bounds_h=7.4,
    )

    model.add_bone("root", [0, 0, 0])
    model.add_bone("pelvis", [0, 25.0 + PELVIS_LIFT_PX, 0], parent="root")
    model.add_bone("left_leg", [11.2, 25.0 + PELVIS_LIFT_PX, 0], parent="pelvis")
    model.add_bone("right_leg", [-11.2, 25.0 + PELVIS_LIFT_PX, 0], parent="pelvis")

    model.add_bone("torso", [0, 30.5 + UPPER_BODY_LIFT_PX, 0], parent="pelvis")
    model.add_bone("head", [0, 60.0 + UPPER_BODY_LIFT_PX, -4.5], parent="torso")
    model.add_bone("backpack", [0, 46.0 + UPPER_BODY_LIFT_PX, 11.5], parent="torso")

    # =========================================================================
    # 1. COMPACT HEAVY PELVIS & HAZARD BELT (y = 27.6..37.0)
    # =========================================================================
    model.add_cube("pelvis", origin=[-12.0, 29.4, -7.8], size=[24.0, 7.6, 15.6], painter=matte(ARMOR_SLATE))
    model.add_cube("pelvis", origin=[-4.6, 27.6, -8.4], size=[9.2, 6.2, 5.4], painter=matte(ARMOR_SLATE))
    model.add_cube("pelvis", origin=[-11.8, 33.6, -8.8], size=[23.6, 2.4, 1.8], painter=hazard())
    model.add_cube("pelvis", origin=[12.0, 32.8, -6.2], size=[4.0, 4.2, 12.4], painter=matte(OLIVE_MAIN), face_painters={"west": hazard()})
    model.add_cube("pelvis", origin=[-16.0, 32.8, -6.2], size=[4.0, 4.2, 12.4], painter=matte(OLIVE_MAIN), face_painters={"east": hazard()})
    model.add_cube("pelvis", origin=[-11.0, 29.2, 7.2], size=[22.0, 7.2, 2.6], painter=matte(GUNMETAL_DARK))

    # =========================================================================
    # 2. STOCKY FORTRESS LEGS, SOLID KNEE CORE, ARMORED THIGHS & DIAGONAL PISTONS (y = 0..35.4)
    # =========================================================================
    for bone_name, piston_bone, is_left, sign in (
        ("left_leg", "left_thigh_piston", True, 1.0),
        ("right_leg", "right_thigh_piston", False, -1.0),
    ):
        cx = sign * 11.2
        # Massive armored fortress boot (y = 0.0..3.8)
        model.add_cube(bone_name, origin=[cx - 7.2, 0.0, -8.8], size=[14.4, 3.8, 16.8], painter=matte(CHASSIS_DARK))
        model.add_cube(bone_name, origin=[cx - 6.0, 0.0, -10.2], size=[12.0, 2.6, 2.0], painter=matte(GUNMETAL))
        model.add_cube(bone_name, origin=[cx - 5.6, 0.0, 7.2], size=[11.2, 2.6, 1.8], painter=matte(GUNMETAL_DARK))

        # Extra-thick flared lower leg / calf greave (total calf width = 17.2 px)
        model.add_cube(bone_name, origin=[cx - 6.8, 3.2, -6.8], size=[13.6, 12.2, 13.8], painter=matte(OLIVE_DARK))
        model.add_cube(
            bone_name,
            origin=[cx - 7.3, 3.4, -7.4],
            size=[14.6, 2.6, 14.8],
            painter=matte(GUNMETAL_DARK),
            face_painters={"north": hazard(), "east": hazard(), "west": hazard()},
        )
        # Flared outer calf bastion slab
        model.add_cube(
            bone_name,
            origin=[cx + sign * 6.4 - (2.2 if not is_left else 0.0), 3.8, -6.2],
            size=[2.2, 10.6, 12.4],
            painter=camo(),
        )
        # Inner calf reinforcement plate (leaves >= 5.6 px gap between legs)
        model.add_cube(
            bone_name,
            origin=[cx - sign * 6.8 - (1.4 if is_left else 0.0), 4.0, -5.7],
            size=[1.4, 9.8, 11.4],
            painter=matte(ARMOR_SLATE),
        )
        # Heavy protruding front shin shield & stepped reactive plate
        model.add_cube(bone_name, origin=[cx - 5.6, 5.2, -8.6], size=[11.2, 9.6, 2.4], painter=matte(ARMOR_SLATE))
        model.add_cube(bone_name, origin=[cx - 4.8, 6.2, -9.2], size=[9.6, 6.8, 1.0], painter=matte(OLIVE_MAIN))
        # Heavy rear calf hydraulic armor housing & twin vertical steel pistons
        model.add_cube(bone_name, origin=[cx - 4.4, 4.4, 6.4], size=[8.8, 9.4, 2.8], painter=matte(GUNMETAL_DARK))
        for px_off in (-2.5, 2.5):
            model.add_cube(bone_name, origin=[cx + px_off - 1.1, 7.6, 6.8], size=[2.2, 10.2, 2.0], painter=matte(GUNMETAL_LIGHT))

        # Massive knee bastion guard (y = 13.4..19.2)
        model.add_cube(bone_name, origin=[cx - 5.8, 13.4, -9.2], size=[11.6, 5.4, 3.4], painter=matte(ARMOR_SLATE), face_painters={"up": matte(OLIVE_MAIN)})
        model.add_cube(bone_name, origin=[cx - 4.8, 18.2, -8.2], size=[9.6, 1.0, 2.2], painter=matte(OLIVE_DARK))

        # Solid mechanical knee core & joint (y = 14.0..22.6 — eliminates side-view air gap)
        model.add_cube(bone_name, origin=[cx - 4.8, 14.0, -5.6], size=[9.6, 8.6, 11.2], painter=matte(GUNMETAL_DARK))
        model.add_cube(bone_name, origin=[cx - 3.8, 14.6, 4.8], size=[7.6, 7.6, 2.4], painter=matte(GUNMETAL_DARK))
        model.add_cube(bone_name, origin=[cx - 3.6, 19.0, -6.6], size=[7.2, 3.0, 1.8], painter=matte(GUNMETAL))
        model.add_cube(
            bone_name,
            origin=[cx + sign * 4.4 - (1.8 if not is_left else 0.0), 19.2, -2.6],
            size=[1.8, 2.6, 5.2],
            painter=matte(GUNMETAL_LIGHT),
        )
        model.add_cube(
            bone_name,
            origin=[cx - sign * 4.0 - (2.4 if is_left else 0.0), 19.2, -3.6],
            size=[2.4, 2.6, 3.2],
            painter=matte(GUNMETAL_DARK),
        )

        # Stocky heavy armored thigh (y = 21.8..33.4) & upper hip axle drum (y = 30.8..35.4)
        model.add_cube(bone_name, origin=[cx - 5.8, 21.8, -6.0], size=[11.6, 11.6, 12.0], painter=matte(ARMOR_SLATE))
        model.add_cube(bone_name, origin=[cx - 4.8, 22.8, -6.4], size=[9.6, 9.4, 0.7], painter=matte(ARMOR_SLATE, border=-14))
        model.add_cube(
            bone_name,
            origin=[cx + sign * 5.4 - (1.6 if not is_left else 0.0), 22.8, -5.0],
            size=[1.6, 9.4, 10.0],
            painter=camo(),
        )
        model.add_cube(bone_name, origin=[cx - 4.2, 22.4, 5.4], size=[8.4, 9.6, 2.2], painter=matte(GUNMETAL_DARK))
        model.add_cube(bone_name, origin=[cx - 5.0, 30.8, -5.0], size=[10.0, 4.6, 10.0], painter=matte(GUNMETAL_DARK))

        # Compact inner diagonal hydraulic piston strut connecting crotch underside to inner knee anchor
        px = sign * 3.8
        model.add_bone(
            piston_bone,
            [px, 29.4, -2.2],
            parent=bone_name,
            rotation=[0.0, 0.0, -sign * 20.0],
        )
        model.add_cube(piston_bone, origin=[px - 1.2, 28.4, -3.4], size=[2.4, 1.6, 2.4], painter=matte(CHASSIS_DARK))
        model.add_cube(piston_bone, origin=[px - 1.05, 24.0, -3.25], size=[2.1, 4.8, 2.1], painter=matte(GUNMETAL_DARK))
        model.add_cube(piston_bone, origin=[px - 1.25, 23.4, -3.45], size=[2.5, 1.0, 2.5], painter=matte(GUNMETAL))
        model.add_cube(piston_bone, origin=[px - 0.7, 20.2, -2.9], size=[1.4, 3.6, 1.4], painter=matte(GUNMETAL_LIGHT))
        model.add_cube(piston_bone, origin=[px - 1.1, 19.4, -3.3], size=[2.2, 1.4, 2.2], painter=matte(GUNMETAL_DARK))

    # =========================================================================
    # 3. MASSIVE MULTI-LAYERED FORTRESS TORSO & GORGET COLLAR (y = 36.0..67.2)
    # =========================================================================
    model.add_cube("torso", origin=[-16.5, 32.0 + UPPER_BODY_LIFT_PX, -9.2], size=[33.0, 26.0, 18.4], painter=matte(ARMOR_SLATE))
    model.add_cube(
        "torso",
        origin=[-18.0, 35.0 + UPPER_BODY_LIFT_PX, -11.2],
        size=[36.0, 19.5, 21.6],
        painter=camo(),
        face_painters={"north": emerald_plate(ARMOR_SLATE)},
    )
    # Lower abdominal armored waist belt + twin exposed hydraulic pistons (above pelvis hazard belt)
    model.add_cube("torso", origin=[-14.0, 32.0 + UPPER_BODY_LIFT_PX, -10.0], size=[28.0, 3.2, 2.0], painter=matte(OLIVE_DARK))
    for tx in (-9.6, 6.2):
        model.add_cube("torso", origin=[tx, 32.0 + UPPER_BODY_LIFT_PX, -10.6], size=[3.4, 3.6, 1.8], painter=matte(GUNMETAL_LIGHT))
    # Bolt-on reactive pectoral armor blocks & glowing chest sensor slits
    model.add_cube("torso", origin=[-16.8, 37.5 + UPPER_BODY_LIFT_PX, -12.4], size=[6.8, 12.0, 1.8], painter=matte(OLIVE_MAIN))
    model.add_cube("torso", origin=[10.0, 37.5 + UPPER_BODY_LIFT_PX, -12.4], size=[6.8, 12.0, 1.8], painter=matte(OLIVE_MAIN))
    model.add_cube("torso", origin=[-9.2, 39.5 + UPPER_BODY_LIFT_PX, -11.8], size=[3.4, 6.2, 1.0], painter=optic_lens(GLOW_CYAN_GREEN))
    model.add_cube("torso", origin=[5.8, 39.5 + UPPER_BODY_LIFT_PX, -11.8], size=[3.4, 6.2, 1.0], painter=optic_lens(GLOW_CYAN_GREEN))
    # Heavy overhanging upper chest glacis brow shield & beveled roof slab
    model.add_cube("torso", origin=[-16.6, 51.5 + UPPER_BODY_LIFT_PX, -13.0], size=[33.2, 6.8, 4.6], painter=matte(OLIVE_DARK), face_painters={"north": hazard()})
    model.add_cube("torso", origin=[-15.5, 57.5 + UPPER_BODY_LIFT_PX, -11.2], size=[31.0, 2.5, 20.4], painter=matte(ARMOR_SLATE))
    # Fortress neck gorget walls flanking the recessed cupola head
    model.add_cube("torso", origin=[6.8, 58.0 + UPPER_BODY_LIFT_PX, -9.5], size=[3.8, 5.2, 11.5], painter=matte(OLIVE_DARK))
    model.add_cube("torso", origin=[-10.6, 58.0 + UPPER_BODY_LIFT_PX, -9.5], size=[3.8, 5.2, 11.5], painter=matte(OLIVE_DARK))
    # Massive shoulder bastion bolsters (mount deck flush at y = 64.0)
    model.add_cube("torso", origin=[14.5, 51.5 + UPPER_BODY_LIFT_PX, -8.0], size=[7.0, 8.5, 16.0], painter=matte(OLIVE_MAIN))
    model.add_cube("torso", origin=[-21.5, 51.5 + UPPER_BODY_LIFT_PX, -8.0], size=[7.0, 8.5, 16.0], painter=matte(OLIVE_MAIN))

    # =========================================================================
    # 4. RECESSED COMMAND CUPOLA HEAD (helmet top 70.8 px, strobe top 72.2 px)
    # =========================================================================
    model.add_cube("head", origin=[-6.0, 59.0 + UPPER_BODY_LIFT_PX, -10.0], size=[12.0, 6.6, 10.6], painter=matte(ARMOR_SLATE))
    model.add_cube("head", origin=[-6.8, 63.0 + UPPER_BODY_LIFT_PX, -10.8], size=[13.6, 3.8, 12.0], painter=matte(OLIVE_MAIN))
    model.add_cube("head", origin=[-5.8, 60.8 + UPPER_BODY_LIFT_PX, -11.2], size=[11.6, 2.4, 1.4], painter=matte(GUNMETAL_DARK), face_painters={"north": optic_lens(GLOW_CYAN_GREEN)})
    model.add_cube("head", origin=[-7.6, 60.4 + UPPER_BODY_LIFT_PX, -6.0], size=[1.6, 3.6, 4.6], painter=matte(GUNMETAL_DARK))
    model.add_cube("head", origin=[6.0, 60.4 + UPPER_BODY_LIFT_PX, -6.0], size=[1.6, 3.6, 4.6], painter=matte(GUNMETAL_DARK))
    model.add_cube("head", origin=[-1.5, 66.8 + UPPER_BODY_LIFT_PX, -5.5], size=[3.0, 1.4, 3.0], painter=matte(GLOW_AMBER, noise=0, border=0, emissive=True))

    # =========================================================================
    # 5. REAR POWER PACK + GLOWING HEAT VENT WEAKPOINT GRILLE (+Z face)
    # =========================================================================
    model.add_cube("backpack", origin=[-12.5, 34.0 + UPPER_BODY_LIFT_PX, 9.6], size=[25.0, 22.5, 9.2], painter=matte(OLIVE_DARK))
    model.add_cube("backpack", origin=[-14.8, 36.5 + UPPER_BODY_LIFT_PX, 10.2], size=[2.6, 17.5, 7.6], painter=matte(ARMOR_SLATE))
    model.add_cube("backpack", origin=[12.2, 36.5 + UPPER_BODY_LIFT_PX, 10.2], size=[2.6, 17.5, 7.6], painter=matte(ARMOR_SLATE))
    model.add_cube("backpack", origin=[-10.0, 36.0 + UPPER_BODY_LIFT_PX, 18.4], size=[20.0, 15.6, 1.6], painter=matte(GUNMETAL_DARK))
    for vy in (37.2, 40.6, 44.0, 47.4):
        model.add_cube("backpack", origin=[-8.4, vy + UPPER_BODY_LIFT_PX, 19.4], size=[16.8, 2.0, 1.0], painter=matte(GLOW_EXHAUST, noise=0, border=0, emissive=True))
    for ax in (-10.6, 9.6):
        model.add_cube("backpack", origin=[ax, 56.5 + UPPER_BODY_LIFT_PX, 13.5], size=[1.0, 13.0, 1.0], painter=matte(CHASSIS_DARK, noise=1, border=0))
        model.add_cube("backpack", origin=[ax - 0.5, 69.5 + UPPER_BODY_LIFT_PX, 13.0], size=[2.0, 2.0, 2.0], painter=matte(GLOW_AMBER, noise=0, border=0, emissive=True))

    # Ammo feeds for gatlings
    for bname, is_l in (("right_ammo_feed", False), ("left_ammo_feed", True)):
        sx_feed = 16.5 if is_l else -16.5
        model.add_bone(bname, [sx_feed, 39.5 + UPPER_BODY_LIFT_PX, 5.0], parent="backpack")
        model.add_cube(bname, origin=[sx_feed - 3.0, 37.8 + UPPER_BODY_LIFT_PX, 5.2], size=[6.0, 6.8, 6.8], painter=matte(OLIVE_MAIN))
        model.add_cube(bname, origin=[sx_feed - 1.4, 38.4 + UPPER_BODY_LIFT_PX, -2.5], size=[2.8, 2.4, 7.8], painter=paint_brass_belt)

    # =========================================================================
    # 6. DUAL MIRRORED SHOULDERS & DUAL ARMS & DORSAL BACK DEPLOY WEAPONS
    # =========================================================================
    add_shoulder_hardpoint(model, "left_sh", 18.0)
    add_shoulder_hardpoint(model, "right_sh", -18.0)
    add_arm_module_bones(model, "left", is_left=True)
    add_arm_module_bones(model, "right", is_left=False)
    add_back_deploy_weapons(model)

    model.save(ASSETS / "geo" / "entity" / "bastion_mech.geo.json")
    atlas.save(
        ASSETS / "textures" / "entity" / "bastion_mech.png",
        ASSETS / "textures" / "entity" / "bastion_mech_glowmask.png",
    )

    animations = {
        "format_version": "1.8.0",
        "animations": {
            "animation.bastion_mech.idle": {
                "loop": True,
                "animation_length": 2.6,
                "bones": {
                    "torso": {
                        "position": {"0.0": [0, 0, 0], "1.3": [0, -0.25, 0], "2.6": [0, 0, 0]}
                    }
                },
            },
            "animation.bastion_mech.fire_gatling": {
                "loop": True,
                "animation_length": 0.14,
                "bones": {
                    "torso": {
                        "rotation": {"0.0": [0.4, 0, 0], "0.07": [0.9, 0, 0], "0.14": [0.4, 0, 0]}
                    }
                },
            },
            "animation.bastion_mech.missile_salvo": {
                "loop": False,
                "animation_length": 0.9,
                "bones": {
                    "torso": {
                        "rotation": {"0.0": [0, 0, 0], "0.15": [-3, 0, 0], "0.7": [-3, 0, 0], "0.9": [0, 0, 0]}
                    }
                },
            },
            "animation.bastion_mech.melee_slam_left": {
                "loop": False,
                "animation_length": 0.70,
                "bones": {
                    "torso": {"rotation": {"0.0": [0, 0, 0], "0.18": [-6, -24, 0], "0.38": [12, 30, 0], "0.70": [0, 0, 0]}},
                    "left_arm": {"rotation": {"0.0": [0, 0, 0], "0.18": [-74, -24, 20], "0.38": [-44, 34, -24], "0.70": [0, 0, 0]}},
                },
            },
            "animation.bastion_mech.melee_slam_right": {
                "loop": False,
                "animation_length": 0.70,
                "bones": {
                    "torso": {"rotation": {"0.0": [0, 0, 0], "0.18": [-6, 24, 0], "0.38": [12, -30, 0], "0.70": [0, 0, 0]}},
                    "right_arm": {"rotation": {"0.0": [0, 0, 0], "0.18": [-74, 24, -20], "0.38": [-44, -34, 24], "0.70": [0, 0, 0]}},
                },
            },
        },
    }
    anim_path = ASSETS / "animations" / "entity" / "bastion_mech.animation.json"
    anim_path.parent.mkdir(parents=True, exist_ok=True)
    anim_path.write_text(json.dumps(animations, indent=2), encoding="utf-8")


# -----------------------------------------------------------------------------
# 32x32 Item Icons + Item Model JSONs
# -----------------------------------------------------------------------------
def blank_canvas(size: int = 32) -> List[List[Optional[Color]]]:
    return [[None for _ in range(size)] for _ in range(size)]


def put(c: List[List[Optional[Color]]], x: int, y: int, col: Color) -> None:
    if 0 <= x < 32 and 0 <= y < 32:
        c[y][x] = col


def fill_rect(c: List[List[Optional[Color]]], x0: int, y0: int, x1: int, y1: int, col: Color) -> None:
    for y in range(y0, y1 + 1):
        for x in range(x0, x1 + 1):
            put(c, x, y, col)


def finalize_icon(pixels: List[List[Optional[Color]]], item_id: str) -> None:
    outlined = [[(0, 0, 0, 0) for _ in range(32)] for _ in range(32)]
    for py in range(32):
        for px in range(32):
            if pixels[py][px] is not None:
                outlined[py][px] = pixels[py][px]
                continue
            for oy, ox in ((-1, 0), (1, 0), (0, -1), (0, 1)):
                ny, nx = py + oy, px + ox
                if 0 <= ny < 32 and 0 <= nx < 32 and pixels[ny][nx] is not None:
                    outlined[py][px] = OUTLINE
                    break
    rgba = bytearray(32 * 32 * 4)
    for py in range(32):
        for px in range(32):
            r, g, b, a = outlined[py][px]
            idx = (py * 32 + px) * 4
            rgba[idx : idx + 4] = bytes((r, g, b, a))
    write_png(TEX_ITEM / f"{item_id}.png", 32, 32, rgba)
    MOD_ITEM.mkdir(parents=True, exist_ok=True)
    (MOD_ITEM / f"{item_id}.json").write_text(
        json.dumps({"parent": "minecraft:item/generated", "textures": {"layer0": f"villagerwarfare:item/{item_id}"}}, indent=2) + "\n",
        encoding="utf-8",
    )


def generate_icons() -> None:
    # 1. bastion_mech_spawn_egg (thick fortress legs + tall heavy hull)
    c = blank_canvas()
    fill_rect(c, 5, 22, 12, 28, GUNMETAL_DARK)
    fill_rect(c, 19, 22, 26, 28, GUNMETAL_DARK)
    fill_rect(c, 6, 23, 11, 25, OLIVE_DARK)
    fill_rect(c, 20, 23, 25, 25, OLIVE_DARK)
    fill_rect(c, 7, 11, 24, 22, OLIVE_MAIN)
    fill_rect(c, 5, 12, 7, 21, ARMOR_SLATE)
    fill_rect(c, 24, 12, 26, 21, ARMOR_SLATE)
    fill_rect(c, 11, 7, 20, 11, OLIVE_LIGHT)
    fill_rect(c, 12, 9, 19, 10, GLOW_CYAN_GREEN)
    fill_rect(c, 13, 3, 27, 6, GUNMETAL_LIGHT)
    fill_rect(c, 12, 6, 19, 8, GUNMETAL_DARK)
    fill_rect(c, 15, 4, 25, 5, GLOW_CYAN_BLUE)
    finalize_icon(c, "bastion_mech_spawn_egg")

    # 2. mech_back_railgun
    c = blank_canvas()
    fill_rect(c, 3, 12, 13, 20, ARMOR_SLATE)
    fill_rect(c, 4, 13, 12, 15, OLIVE_MAIN)
    fill_rect(c, 7, 20, 12, 24, GUNMETAL_DARK)
    fill_rect(c, 14, 13, 28, 14, GUNMETAL_LIGHT)
    fill_rect(c, 14, 17, 28, 18, GUNMETAL_LIGHT)
    fill_rect(c, 14, 15, 27, 16, GLOW_CYAN_BLUE)
    fill_rect(c, 26, 15, 29, 16, GLOW_CORE)
    for cx in (6, 9, 12):
        fill_rect(c, cx, 16, cx + 1, 18, GLOW_CYAN_BLUE)
    finalize_icon(c, "mech_back_railgun")

    # 3. mech_back_siege_cannon
    c = blank_canvas()
    fill_rect(c, 3, 13, 13, 22, OLIVE_MAIN)
    fill_rect(c, 5, 22, 12, 25, GUNMETAL_DARK)
    fill_rect(c, 13, 14, 25, 19, GUNMETAL)
    fill_rect(c, 14, 13, 18, 20, OLIVE_DARK)
    fill_rect(c, 25, 13, 29, 20, GUNMETAL_DARK)
    fill_rect(c, 27, 15, 28, 18, BORE_BLACK)
    fill_rect(c, 19, 12, 23, 13, GLOW_AMBER)
    finalize_icon(c, "mech_back_siege_cannon")

    # 4. mech_back_saturation_rocket
    c = blank_canvas()
    fill_rect(c, 5, 8, 26, 21, OLIVE_MAIN)
    fill_rect(c, 6, 9, 25, 10, HAZARD_YELLOW)
    fill_rect(c, 10, 21, 21, 25, GUNMETAL_DARK)
    for ry in (12, 15, 18):
        for rx in (7, 12, 17, 22):
            fill_rect(c, rx, ry, rx + 2, ry + 1, BORE_BLACK)
            put(c, rx + 1, ry, GLOW_WARHEAD)
    finalize_icon(c, "mech_back_saturation_rocket")

    # 5. mech_back_beacon_artillery
    c = blank_canvas()
    fill_rect(c, 5, 19, 18, 24, ARMOR_SLATE)
    fill_rect(c, 7, 14, 14, 19, GUNMETAL_DARK)
    for i in range(11):
        fill_rect(c, 12 + i, 17 - i, 15 + i, 20 - i, GUNMETAL_LIGHT if i > 7 else GUNMETAL)
    put(c, 24, 6, GLOW_WARHEAD)
    put(c, 25, 7, GLOW_WARHEAD)
    fill_rect(c, 23, 12, 26, 16, GUNMETAL_DARK)
    fill_rect(c, 24, 13, 25, 14, GLOW_WARHEAD)
    finalize_icon(c, "mech_back_beacon_artillery")


if __name__ == "__main__":
    generate_bastion_mech_model()
    generate_icons()
    print("Generated Bastion Mech GeoLib model, textures, glowmask, animations, and 5 item icons successfully.")
