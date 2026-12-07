"""Generates GeckoLib 4 model, animations, 1024x1024 matte texture, and emissive glowmask
for the modular Heavy Iron Golem Mech ([重] 重装铁傀儡 / heavy_mech).

Includes symmetric left/right arm bare fists, 3 modular ranged arm weapons (Gatling, Heavy Shotgun,
Precision Burst Rifle), 3 modular melee arm weapons (Heavy Chainfist, Siege Seismic Hammer,
Hydraulic Pile Bunker), plus 4 left-shoulder modules (6-Tube Missile Pod, Heavy Howitzer,
Anti-Materiel Rail Cannon, Team Shield Generator) and bare shoulder hardpoint cover.

Run from repo root:
    python tools/model_gen/generate_heavy_mech_assets.py
"""

from __future__ import annotations

import json
import math
from pathlib import Path

from geo_builder import DualTextureAtlas, GeoModelBuilder, shade

ASSETS = Path(__file__).resolve().parents[2] / "src" / "main" / "resources" / "assets" / "villagerwarfare"

OLIVE_MAIN = (78, 92, 62, 255)
OLIVE_DARK = (52, 64, 44, 255)
OLIVE_LIGHT = (98, 114, 78, 255)
CAMO_WOODLAND = (
    (74, 88, 58, 255),
    (52, 64, 44, 255),
    (96, 86, 62, 255),
    (42, 48, 38, 255),
)
ARMOR_SLATE = (56, 62, 60, 255)
GUNMETAL = (68, 74, 82, 255)
GUNMETAL_DARK = (36, 40, 46, 255)
GUNMETAL_LIGHT = (108, 116, 126, 255)
CHASSIS_DARK = (26, 29, 34, 255)
BRASS = (214, 174, 62, 255)
SHELL_RED = (186, 46, 42, 255)
BORE_BLACK = (14, 16, 18, 255)
GLOW_CYAN_GREEN = (52, 255, 185, 255)
GLOW_CYAN_BLUE = (82, 232, 255, 255)
GLOW_CORE = (210, 255, 242, 255)
GLOW_AMBER = (255, 190, 48, 255)
GLOW_WARHEAD = (255, 76, 44, 255)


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
    arm_bone = f"{side}_arm"
    cx = 14.0 if is_left else -14.0
    sign = 1.0 if is_left else -1.0

    model.add_bone(arm_bone, [cx, 35.0, 0.0], parent="torso")
    model.add_bone(f"{side}_fist", [cx, 23.0, 0.0], parent=arm_bone)
    model.add_bone(f"{side}_weapon_gimbal", [cx, 24.5, -6.0], parent=arm_bone)

    model.add_bone(f"{side}_gatling", [cx, 24.5, -6.0], parent=f"{side}_weapon_gimbal")
    model.add_bone(f"{side}_gatling_barrels", [cx, 24.5, -14.0], parent=f"{side}_gatling")
    model.add_bone(f"{side}_shotgun", [cx, 24.5, -6.0], parent=f"{side}_weapon_gimbal")
    model.add_bone(f"{side}_burst_rifle", [cx, 24.5, -6.0], parent=f"{side}_weapon_gimbal")

    model.add_bone(f"{side}_chainfist", [cx, 23.0, 0.0], parent=arm_bone)
    bar_x = cx + sign * 4.1
    model.add_bone(f"{side}_chainfist_blade", [bar_x, 17.7, -10.0], parent=f"{side}_chainfist")
    model.add_bone(f"{side}_chain_teeth_top", [bar_x, 20.8, -14.0], parent=f"{side}_chainfist_blade")
    model.add_bone(f"{side}_chain_teeth_bot", [bar_x, 14.4, -14.0], parent=f"{side}_chainfist_blade")
    model.add_bone(f"{side}_chainfist_sprocket_front", [bar_x, 17.7, -26.5], parent=f"{side}_chainfist_blade")
    model.add_bone(f"{side}_chainfist_sprocket_rear", [bar_x, 17.7, -3.5], parent=f"{side}_chainfist_blade")
    model.add_bone(f"{side}_seismic_hammer", [cx, 23.0, 0.0], parent=arm_bone)
    model.add_bone(f"{side}_pile_bunker", [cx, 23.0, 0.0], parent=arm_bone)
    model.add_bone(f"{side}_pile_bunker_spike", [cx, 17.5, -7.5], parent=f"{side}_pile_bunker")

    # Upper arm & armored shoulder pauldron (always visible)
    model.add_cube(arm_bone, origin=[sym_x(-18.0, 7.6, is_left), 30.8, -4.8], size=[7.6, 7.8, 9.6], painter=matte(ARMOR_SLATE))
    model.add_cube(arm_bone, origin=[sym_x(-18.6, 7.2, is_left), 34.8, -4.2], size=[7.2, 2.6, 8.4], painter=matte(OLIVE_LIGHT))
    model.add_cube(arm_bone, origin=[sym_x(-16.8, 5.6, is_left), 25.0, -3.4], size=[5.6, 6.6, 6.8], painter=camo())

    # Bare heavy manipulator gauntlet & shield forearm (shown when arm slot is empty)
    fist_bone = f"{side}_fist"
    model.add_cube(fist_bone, origin=[sym_x(-17.6, 6.2, is_left), 15.2, -4.2], size=[6.2, 9.8, 8.4], painter=matte(ARMOR_SLATE))
    model.add_cube(
        fist_bone,
        origin=[sym_x(-18.2, 1.4, is_left), 16.0, -3.8],
        size=[1.4, 7.0, 7.6],
        painter=matte(OLIVE_DARK),
        face_painters=sym_faces({"west": hazard()}, is_left),
    )
    model.add_cube(fist_bone, origin=[sym_x(-17.4, 5.8, is_left), 12.6, -4.4], size=[5.8, 3.0, 6.6], painter=matte(CHASSIS_DARK))

    # =========================================================================
    # Arm Weapon 1: 6-Barrel Rotary Gatling (exact parity with original chassis)
    # =========================================================================
    g_bone = f"{side}_gatling"
    model.add_cube(g_bone, origin=[sym_x(-17.6, 7.2, is_left), 20.6, -13.8], size=[7.2, 7.8, 11.4], painter=matte(GUNMETAL_DARK))
    model.add_cube(g_bone, origin=[sym_x(-16.8, 5.6, is_left), 21.4, -14.2], size=[5.6, 6.2, 10.6], painter=vented_metal())
    model.add_cube(g_bone, origin=[sym_x(-12.2, 2.0, is_left), 22.8, -11.2], size=[2.0, 3.4, 5.2], painter=paint_brass_belt)
    model.add_cube(
        g_bone,
        origin=[sym_x(-19.0, 1.6, is_left), 25.0, -13.5],
        size=[1.6, 2.2, 5.4],
        painter=matte(OLIVE_DARK),
        face_painters={"north": optic_lens(GLOW_CYAN_GREEN)},
    )
    model.add_cube(g_bone, origin=[sym_x(-15.2, 2.4, is_left), 18.8, -12.0], size=[2.4, 2.0, 6.0], painter=matte(CHASSIS_DARK))

    gb_bone = f"{side}_gatling_barrels"
    model.add_cube(gb_bone, origin=[cx - 0.7, 23.8, -26.8], size=[1.4, 1.4, 13.2], painter=matte(GUNMETAL_DARK))
    barrel_radius = 1.85
    for idx in range(6):
        ang = math.radians(idx * 60.0)
        bx = cx + barrel_radius * math.cos(ang)
        by = 24.5 + barrel_radius * math.sin(ang)
        bw = 1.08
        model.add_cube(
            gb_bone,
            origin=[bx - bw * 0.5, by - bw * 0.5, -28.0],
            size=[bw, bw, 14.2],
            painter=matte(GUNMETAL_LIGHT if idx % 2 == 0 else GUNMETAL),
            face_painters={"north": matte(BORE_BLACK, noise=2)},
        )
    model.add_cube(gb_bone, origin=[cx - 2.6, 21.9, -25.2], size=[5.2, 5.2, 1.4], painter=matte(OLIVE_DARK))
    model.add_cube(gb_bone, origin=[cx - 2.5, 22.0, -17.6], size=[5.0, 5.0, 1.4], painter=matte(GUNMETAL_DARK))

    # =========================================================================
    # Arm Weapon 2: Twin-Bore Heavy Flak Shotgun (Z=-6..-23 -> 1.0625 blocks)
    # =========================================================================
    s_bone = f"{side}_shotgun"
    # Heavy receiver & olive heat shroud
    model.add_cube(s_bone, origin=[cx - 3.3, 21.0, -14.2], size=[6.6, 7.0, 11.2], painter=matte(ARMOR_SLATE))
    model.add_cube(
        s_bone,
        origin=[cx - 3.6, 25.4, -15.0],
        size=[7.2, 2.6, 10.0],
        painter=matte(OLIVE_MAIN),
        face_painters={"east": hazard(), "west": hazard()},
    )
    # Side red shell rack + drum magazine underneath
    model.add_cube(s_bone, origin=[cx - 2.2, 17.6, -12.6], size=[4.4, 3.8, 5.2], painter=matte(GUNMETAL_DARK))
    for k in range(3):
        model.add_cube(
            s_bone,
            origin=[cx + sign * 3.2 - (1.0 if is_left else 0.0), 22.0, -11.5 + k * 2.2],
            size=[1.0, 2.2, 1.4],
            painter=matte(SHELL_RED, noise=3),
        )
    # Twin wide-bore smoothbore cannons + ventilated flash suppressor shroud
    for offset in (-1.35, 1.35):
        model.add_cube(
            s_bone,
            origin=[cx + offset - 1.1, 22.6, -23.0],
            size=[2.2, 2.4, 9.2],
            painter=matte(GUNMETAL_LIGHT),
            face_painters={"north": matte(BORE_BLACK, noise=2)},
        )
    model.add_cube(s_bone, origin=[cx - 3.0, 22.2, -21.2], size=[6.0, 3.2, 4.0], painter=vented_metal())
    model.add_cube(s_bone, origin=[cx - 1.2, 19.2, -13.0], size=[2.4, 1.8, 5.5], painter=matte(CHASSIS_DARK))

    # =========================================================================
    # Arm Weapon 3: Precision Burst Rifle Autocannon (Z=-6..-27 -> 1.3125 blocks)
    # =========================================================================
    r_bone = f"{side}_burst_rifle"
    # Long slim olive/gunmetal precision receiver & underside box mag
    model.add_cube(r_bone, origin=[cx - 2.4, 21.8, -16.8], size=[4.8, 5.4, 13.8], painter=matte(OLIVE_MAIN))
    model.add_cube(r_bone, origin=[cx - 2.6, 25.0, -17.4], size=[5.2, 2.2, 12.2], painter=matte(GUNMETAL_DARK))
    model.add_cube(r_bone, origin=[cx - 1.4, 17.2, -13.4], size=[2.8, 4.8, 4.4], painter=matte(CHASSIS_DARK))
    # Side green precision laser rangefinder optic
    model.add_cube(
        r_bone,
        origin=[sym_x(-17.8, 1.6, is_left), 25.2, -15.5],
        size=[1.6, 2.0, 5.8],
        painter=matte(GUNMETAL_DARK),
        face_painters={"north": optic_lens(GLOW_CYAN_GREEN)},
    )
    # Long fluted barrel + perforated cooling jacket + slotted flash hider
    model.add_cube(r_bone, origin=[cx - 1.15, 23.3, -27.0], size=[2.3, 2.3, 10.6], painter=matte(GUNMETAL_LIGHT))
    model.add_cube(r_bone, origin=[cx - 1.65, 22.8, -22.2], size=[3.3, 3.3, 5.6], painter=vented_metal())
    model.add_cube(
        r_bone,
        origin=[cx - 1.4, 23.1, -27.2],
        size=[2.8, 2.7, 2.0],
        painter=matte(GUNMETAL_DARK),
        face_painters={"north": matte(BORE_BLACK, noise=1)},
    )

    # =========================================================================
    # Arm Melee 1: Forearm-Integrated Heavy Chainsword (~1.66 blocks long, cycling chain loop)
    # =========================================================================
    cf_bone = f"{side}_chainfist"
    # Heavy armored gauntlet core
    model.add_cube(cf_bone, origin=[sym_x(-17.8, 6.8, is_left), 14.5, -4.6], size=[6.8, 10.4, 9.2], painter=matte(ARMOR_SLATE))
    # Massive outer forearm chainsaw engine housing spanning elbow-to-wrist
    model.add_cube(
        cf_bone,
        origin=[bar_x - 1.9, 15.2, -9.5],
        size=[3.8, 10.8, 16.3],
        painter=matte(OLIVE_MAIN),
        face_painters=sym_faces({"west": hazard(), "up": hazard()}, is_left),
    )
    model.add_cube(cf_bone, origin=[bar_x - 2.1, 20.0, -7.8], size=[4.2, 4.0, 11.4], painter=vented_metal())
    # Rear twin exhaust pipes + glowing amber RPM core window
    for ex_y in (20.2, 23.0):
        model.add_cube(cf_bone, origin=[bar_x - 1.0, ex_y, 6.5], size=[2.0, 1.8, 2.5], painter=matte(GUNMETAL_DARK))
    model.add_cube(
        cf_bone,
        origin=[bar_x + sign * 1.4 - (1.0 if not is_left else 0.0), 17.6, -5.2],
        size=[1.0, 2.4, 4.4],
        painter=matte(GUNMETAL_DARK),
        face_painters=sym_faces({"west": optic_lens(GLOW_AMBER)}, is_left),
    )

    cfb_bone = f"{side}_chainfist_blade"
    # 26.5-pixel (~1.66-block) heavy dual-rail steel guide bar extending >1 block past the fist
    model.add_cube(cfb_bone, origin=[bar_x - 1.1, 15.4, -28.0], size=[2.2, 4.6, 26.5], painter=matte(GUNMETAL_LIGHT))
    model.add_cube(cfb_bone, origin=[bar_x - 1.25, 16.9, -26.8], size=[2.5, 1.6, 23.6], painter=matte(GUNMETAL_DARK))
    model.add_cube(
        cfb_bone,
        origin=[bar_x - 1.35, 19.6, -16.0],
        size=[2.7, 1.4, 14.5],
        painter=matte(OLIVE_DARK),
        face_painters={"up": hazard(), "east": hazard(), "west": hazard()},
    )
    # Heated chain edge trim rails
    model.add_cube(cfb_bone, origin=[bar_x - 0.55, 19.8, -26.5], size=[1.1, 0.8, 24.0], painter=matte(GLOW_AMBER, noise=0, border=0, emissive=True))
    model.add_cube(cfb_bone, origin=[bar_x - 0.55, 14.7, -26.5], size=[1.1, 0.8, 24.0], painter=matte(GLOW_WARHEAD, noise=0, border=0, emissive=True))

    # Real cycling chain teeth loops (6 teeth top + 6 teeth bottom, spaced every 3.6 px)
    top_teeth_bone = f"{side}_chain_teeth_top"
    bot_teeth_bone = f"{side}_chain_teeth_bot"
    for i in range(6):
        tz = -23.0 + i * 3.6
        model.add_cube(
            top_teeth_bone,
            origin=[bar_x - 0.8, 20.0, tz],
            size=[1.6, 1.5, 1.6],
            painter=matte(GLOW_AMBER if i % 2 == 0 else GLOW_WARHEAD, noise=0, border=0, emissive=True),
        )
        bz = -26.6 + i * 3.6
        model.add_cube(
            bot_teeth_bone,
            origin=[bar_x - 0.8, 13.9, bz],
            size=[1.6, 1.5, 1.6],
            painter=matte(GLOW_WARHEAD if i % 2 == 0 else GLOW_AMBER, noise=0, border=0, emissive=True),
        )

    # Spinning nose & drive sprockets (4-point toothed wheels rotating around X)
    for sp_name, sp_z in ((f"{side}_chainfist_sprocket_front", -26.5), (f"{side}_chainfist_sprocket_rear", -3.5)):
        model.add_cube(sp_name, origin=[bar_x - 1.35, 17.0, sp_z - 1.9], size=[2.7, 1.4, 3.8], painter=matte(GUNMETAL))
        model.add_cube(sp_name, origin=[bar_x - 1.35, 15.8, sp_z - 0.7], size=[2.7, 3.8, 1.4], painter=matte(GUNMETAL_LIGHT))
        model.add_cube(sp_name, origin=[bar_x - 1.45, 17.1, sp_z - 2.1], size=[2.9, 1.2, 0.7], painter=matte(GLOW_AMBER, noise=0, border=0, emissive=True))
        model.add_cube(sp_name, origin=[bar_x - 1.45, 17.1, sp_z + 1.4], size=[2.9, 1.2, 0.7], painter=matte(GLOW_AMBER, noise=0, border=0, emissive=True))

    # =========================================================================
    # Arm Melee 2: Siege Seismic Hammer (massive structural kinetic maul)
    # =========================================================================
    sh_bone = f"{side}_seismic_hammer"
    model.add_cube(sh_bone, origin=[sym_x(-17.4, 6.0, is_left), 15.0, -4.0], size=[6.0, 9.8, 8.0], painter=matte(ARMOR_SLATE))
    model.add_cube(sh_bone, origin=[cx - 1.6, 5.2, -2.0], size=[3.2, 12.2, 4.0], painter=matte(GUNMETAL_DARK))
    model.add_cube(
        sh_bone,
        origin=[cx - 4.0, 1.2, -9.8],
        size=[8.0, 7.6, 16.4],
        painter=matte(OLIVE_MAIN),
        face_painters={"east": hazard(), "west": hazard(), "north": hazard()},
    )
    model.add_cube(sh_bone, origin=[cx - 4.3, 2.2, -10.6], size=[8.6, 5.6, 2.0], painter=matte(GUNMETAL_LIGHT))
    model.add_cube(sh_bone, origin=[cx - 3.6, 2.5, 5.4], size=[7.2, 5.0, 2.2], painter=matte(GUNMETAL_DARK))
    model.add_cube(sh_bone, origin=[cx - 4.2, 4.2, -5.2], size=[8.4, 1.4, 7.8], painter=matte(GLOW_AMBER, noise=0, border=0, emissive=True))

    # =========================================================================
    # Arm Melee 3: Hydraulic Pile Bunker (armor- & shield-piercing AP spike)
    # =========================================================================
    pb_bone = f"{side}_pile_bunker"
    model.add_cube(pb_bone, origin=[sym_x(-17.8, 6.8, is_left), 15.2, -4.6], size=[6.8, 9.6, 9.2], painter=matte(ARMOR_SLATE))
    model.add_cube(pb_bone, origin=[cx - 3.0, 15.0, -9.6], size=[6.0, 6.4, 15.2], painter=matte(GUNMETAL_DARK))
    model.add_cube(pb_bone, origin=[cx - 3.4, 19.6, -8.2], size=[6.8, 2.2, 11.4], painter=matte(OLIVE_MAIN))
    model.add_cube(pb_bone, origin=[cx - 1.6, 13.8, -6.0], size=[3.2, 1.8, 9.0], painter=matte(BRASS, noise=3))
    model.add_cube(
        pb_bone,
        origin=[sym_x(-18.6, 1.4, is_left), 17.5, -6.5],
        size=[1.4, 2.0, 4.4],
        painter=matte(GUNMETAL_DARK),
        face_painters={"north": optic_lens(GLOW_CYAN_BLUE)},
    )
    pbs_bone = f"{side}_pile_bunker_spike"
    model.add_cube(pbs_bone, origin=[cx - 1.45, 16.4, -22.5], size=[2.9, 2.9, 14.5], painter=matte(GUNMETAL_LIGHT))
    model.add_cube(pbs_bone, origin=[cx - 0.85, 17.0, -25.5], size=[1.7, 1.7, 3.6], painter=matte(GLOW_CYAN_BLUE, noise=0, border=0, emissive=True))


def add_ammo_feed(model: GeoModelBuilder, bone_name: str, is_left: bool) -> None:
    model.add_bone(bone_name, [9.0 if is_left else -9.0, 24.0, 4.0], parent="backpack")
    model.add_cube(bone_name, origin=[sym_x(-10.4, 5.4, is_left), 22.8, 4.2], size=[5.4, 6.2, 6.2], painter=matte(OLIVE_MAIN))
    model.add_cube(bone_name, origin=[sym_x(-10.8, 1.2, is_left), 23.6, 5.2], size=[1.2, 4.4, 4.2], painter=matte(BRASS, noise=4))
    model.add_cube(bone_name, origin=[sym_x(-11.8, 2.6, is_left), 23.4, -1.8], size=[2.6, 2.2, 6.2], painter=paint_brass_belt)


def generate_heavy_mech() -> None:
    atlas = DualTextureAtlas(width=1024, height=1024, seed=909)
    model = GeoModelBuilder(
        "geometry.villagerwarfare.heavy_mech",
        atlas,
        visible_bounds_w=4.5,
        visible_bounds_h=4.2,
    )

    model.add_bone("root", [0, 0, 0])
    model.add_bone("pelvis", [0, 17, 0], parent="root")
    model.add_bone("left_leg", [6.5, 17, 0], parent="pelvis")
    model.add_bone("right_leg", [-6.5, 17, 0], parent="pelvis")
    model.add_bone("torso", [0, 21, 0], parent="pelvis")
    model.add_bone("head", [0, 39, -1.5], parent="torso")
    model.add_bone("backpack", [0, 34, 8.5], parent="torso")

    # =========================================================================
    # 1. PELVIS & HYDRAULIC WAIST (y = 15..22)
    # =========================================================================
    model.add_cube("pelvis", origin=[-7.5, 16.0, -5.0], size=[15.0, 5.5, 10.0], painter=matte(ARMOR_SLATE))
    model.add_cube("pelvis", origin=[-4.2, 13.8, -5.5], size=[8.4, 4.2, 2.2], painter=matte(OLIVE_DARK))
    model.add_cube("pelvis", origin=[-8.0, 18.0, -5.4], size=[16.0, 2.2, 10.8], painter=matte(CHASSIS_DARK, noise=3))
    model.add_cube("pelvis", origin=[-8.4, 15.6, -3.5], size=[1.4, 3.0, 7.0], painter=hazard())
    model.add_cube("pelvis", origin=[7.0, 15.6, -3.5], size=[1.4, 3.0, 7.0], painter=hazard())

    # =========================================================================
    # 2. HEAVY LEGS: hydraulic pistons, knee guards, hazard shins, wide feet (y = 0..17)
    # =========================================================================
    for bone_name, sign in (("left_leg", 1.0), ("right_leg", -1.0)):
        cx = sign * 6.5
        model.add_cube(bone_name, origin=[cx - 3.6, 13.5, -3.6], size=[7.2, 4.2, 7.2], painter=matte(GUNMETAL_DARK))
        model.add_cube(bone_name, origin=[cx - 3.9, 7.8, -4.1], size=[7.8, 7.4, 8.2], painter=camo())
        model.add_cube(bone_name, origin=[cx - 3.4, 6.2, -5.1], size=[6.8, 3.8, 1.8], painter=matte(ARMOR_SLATE))
        model.add_cube(bone_name, origin=[cx - 1.4, 5.8, 3.4], size=[2.8, 7.6, 2.0], painter=matte(GUNMETAL_LIGHT))
        model.add_cube(bone_name, origin=[cx - 3.8, 2.2, -4.0], size=[7.6, 5.8, 8.0], painter=matte(OLIVE_DARK))
        model.add_cube(
            bone_name,
            origin=[cx - 4.0, 2.0, -4.4],
            size=[8.0, 1.8, 8.8],
            painter=matte(GUNMETAL_DARK),
            face_painters={"north": hazard(), "east": hazard(), "west": hazard()},
        )
        model.add_cube(bone_name, origin=[cx - 4.3, 0.0, -5.6], size=[8.6, 2.4, 10.6], painter=matte(CHASSIS_DARK))
        model.add_cube(bone_name, origin=[cx - 3.5, 0.0, -6.6], size=[7.0, 1.6, 1.4], painter=matte(GUNMETAL))

    # =========================================================================
    # 3. ARMORED TORSO & POWER REACTOR CORE (y = 21..40)
    # =========================================================================
    model.add_cube("torso", origin=[-9.5, 21.0, -5.8], size=[19.0, 17.5, 11.6], painter=matte(ARMOR_SLATE))
    model.add_cube(
        "torso",
        origin=[-10.5, 24.5, -6.9],
        size=[21.0, 13.0, 13.6],
        painter=camo(),
        face_painters={"north": emerald_plate(ARMOR_SLATE)},
    )
    model.add_cube("torso", origin=[-9.2, 34.0, -7.8], size=[18.4, 4.2, 2.6], painter=matte(OLIVE_DARK))
    model.add_cube("torso", origin=[-6.6, 26.8, -7.3], size=[2.4, 4.6, 0.8], painter=optic_lens(GLOW_CYAN_GREEN))
    model.add_cube("torso", origin=[4.2, 26.8, -7.3], size=[2.4, 4.6, 0.8], painter=optic_lens(GLOW_CYAN_GREEN))
    model.add_cube("torso", origin=[-6.8, 21.0, -6.4], size=[3.0, 4.0, 2.2], painter=matte(GUNMETAL_LIGHT))
    model.add_cube("torso", origin=[3.8, 21.0, -6.4], size=[3.0, 4.0, 2.2], painter=matte(GUNMETAL_LIGHT))
    model.add_cube("torso", origin=[-6.0, 37.5, -5.2], size=[12.0, 2.6, 10.6], painter=matte(GUNMETAL_DARK))
    model.add_cube("torso", origin=[9.8, 36.2, -4.5], size=[4.4, 4.6, 9.0], painter=matte(OLIVE_MAIN))
    model.add_cube("torso", origin=[-14.2, 36.2, -4.5], size=[4.4, 4.2, 9.0], painter=matte(OLIVE_MAIN))

    # =========================================================================
    # 4. HEAD: tactical mech helmet with glowing green visor goggles & amber strobe
    # =========================================================================
    model.add_cube("head", origin=[-4.2, 39.2, -5.2], size=[8.4, 7.6, 8.4], painter=matte(ARMOR_SLATE))
    model.add_cube("head", origin=[-4.8, 42.6, -5.8], size=[9.6, 4.4, 9.4], painter=matte(OLIVE_MAIN))
    model.add_cube("head", origin=[-4.6, 39.4, 1.8], size=[9.2, 3.6, 2.2], painter=matte(OLIVE_DARK))
    model.add_cube("head", origin=[-3.6, 38.8, -6.2], size=[7.2, 2.8, 1.8], painter=vented_metal())
    model.add_cube(
        "head",
        origin=[-4.3, 41.6, -6.4],
        size=[8.6, 2.6, 1.2],
        painter=matte(GUNMETAL_DARK, noise=2),
        face_painters={"north": optic_lens(GLOW_CYAN_GREEN)},
    )
    model.add_cube("head", origin=[-5.4, 41.4, -2.5], size=[1.4, 3.2, 3.8], painter=matte(GUNMETAL_DARK))
    model.add_cube("head", origin=[4.0, 41.4, -2.5], size=[1.4, 3.2, 3.8], painter=matte(GUNMETAL_DARK))
    model.add_cube(
        "head",
        origin=[-1.2, 47.0, -1.0],
        size=[2.4, 1.2, 2.4],
        painter=matte(GLOW_AMBER, noise=1, border=0, emissive=True),
    )

    # =========================================================================
    # 5. TACTICAL POWER BACKPACK, WHIP ANTENNAS & SYMMETRIC GATLING AMMO FEEDS
    # =========================================================================
    model.add_cube("backpack", origin=[-7.6, 24.5, 6.2], size=[15.2, 14.0, 6.4], painter=matte(OLIVE_DARK))
    model.add_cube("backpack", origin=[-6.2, 27.0, 12.2], size=[12.4, 9.2, 1.8], painter=vented_metal())
    model.add_cube("backpack", origin=[-6.8, 36.5, 7.4], size=[3.6, 3.6, 3.8], painter=matte(GUNMETAL_DARK))
    model.add_cube("backpack", origin=[3.2, 36.5, 7.4], size=[3.6, 3.6, 3.8], painter=matte(GUNMETAL_DARK))
    for ax in (-5.6, 4.8):
        model.add_cube("backpack", origin=[ax, 39.8, 9.2], size=[0.9, 11.2, 0.9], painter=matte(CHASSIS_DARK, noise=1, border=0))
        model.add_cube("backpack", origin=[ax - 0.35, 51.0, 8.85], size=[1.6, 1.6, 1.6], painter=matte(GLOW_CYAN_GREEN, noise=0, border=0, emissive=True))

    add_ammo_feed(model, "right_ammo_feed", is_left=False)
    add_ammo_feed(model, "left_ammo_feed", is_left=True)

    # =========================================================================
    # 6. LEFT-SHOULDER BARE HARDPOINT COVER + 3 MODULAR SHOULDER WEAPONS
    # =========================================================================
    model.add_bone("shoulder_bare_cap", [11.5, 39.2, 0.5], parent="torso")
    model.add_cube(
        "shoulder_bare_cap",
        origin=[9.0, 40.5, -3.5],
        size=[5.0, 1.4, 7.0],
        painter=matte(GUNMETAL_DARK),
        face_painters={"up": hazard(), "north": hazard()},
    )
    model.add_cube("shoulder_bare_cap", origin=[9.8, 41.7, -2.0], size=[3.4, 0.8, 4.0], painter=matte(ARMOR_SLATE))

    # --- Shoulder Weapon 1: 6-Tube Guided Missile Pod ---
    model.add_bone("missile_mount", [11.5, 39.2, 0.5], parent="torso")
    model.add_bone("missile_pod", [11.5, 42.5, 1.5], parent="missile_mount")
    model.add_bone("missile_lid_top", [11.5, 48.2, -5.9], parent="missile_pod")
    model.add_bone("missile_lid_bottom", [11.5, 41.4, -5.9], parent="missile_pod")

    model.add_cube("missile_mount", origin=[8.6, 39.2, -2.5], size=[5.8, 2.4, 5.8], painter=matte(GUNMETAL_DARK))
    model.add_cube("missile_pod", origin=[6.5, 41.2, -5.8], size=[10.0, 7.0, 12.2], painter=matte(OLIVE_MAIN))
    model.add_cube(
        "missile_pod",
        origin=[6.2, 40.8, -5.4],
        size=[10.6, 1.8, 11.4],
        painter=matte(GUNMETAL_DARK),
        face_painters={"east": hazard(), "west": hazard(), "north": hazard()},
    )
    model.add_cube(
        "missile_pod",
        origin=[16.5, 42.8, -4.0],
        size=[1.4, 2.4, 5.2],
        painter=matte(GUNMETAL_DARK),
        face_painters={"north": optic_lens(GLOW_CYAN_GREEN)},
    )
    for row in range(2):
        ty = 42.8 + row * 2.6
        for col in range(3):
            tx = 7.5 + col * 2.8
            model.add_cube("missile_pod", origin=[tx, ty, -6.2], size=[2.1, 2.0, 0.6], painter=matte(BORE_BLACK, noise=2))
            model.add_cube(
                "missile_pod",
                origin=[tx + 0.55, ty + 0.5, -6.45],
                size=[1.0, 1.0, 0.45],
                painter=matte(GLOW_WARHEAD, noise=0, border=0, emissive=True),
            )
    model.add_cube("missile_pod", origin=[7.2, 42.2, 6.2], size=[8.6, 5.2, 0.8], painter=vented_metal())
    model.add_cube(
        "missile_lid_top",
        origin=[6.7, 44.8, -6.9],
        size=[9.6, 3.4, 1.0],
        painter=matte(OLIVE_DARK),
        face_painters={"north": matte(OLIVE_MAIN), "south": matte(GUNMETAL_DARK)},
    )
    model.add_cube(
        "missile_lid_bottom",
        origin=[6.7, 41.4, -6.9],
        size=[9.6, 3.4, 1.0],
        painter=matte(GUNMETAL_DARK),
        face_painters={"north": hazard(), "south": matte(GUNMETAL_DARK)},
    )

    # --- Shoulder Weapon 2: Heavy High-Explosive Howitzer (barrel length = 18 px = 1.125 blocks) ---
    model.add_bone("howitzer_mount", [11.5, 39.2, 0.5], parent="torso")
    model.add_bone("howitzer_turret", [11.5, 43.2, 0.5], parent="howitzer_mount")
    model.add_bone("howitzer_cradle", [11.5, 43.2, 0.5], parent="howitzer_turret")
    model.add_bone("howitzer_barrel", [11.5, 43.2, 0.5], parent="howitzer_cradle")

    model.add_cube("howitzer_mount", origin=[8.4, 39.2, -2.7], size=[6.2, 2.2, 6.2], painter=matte(GUNMETAL_DARK))
    model.add_cube("howitzer_turret", origin=[8.2, 41.2, -2.0], size=[6.6, 2.4, 5.8], painter=matte(ARMOR_SLATE))
    model.add_cube(
        "howitzer_cradle",
        origin=[9.0, 41.4, -5.2],
        size=[5.0, 4.4, 10.6],
        painter=matte(OLIVE_MAIN),
        face_painters={"east": hazard(), "west": hazard()},
    )
    model.add_cube("howitzer_cradle", origin=[9.5, 42.0, 5.2], size=[4.0, 3.4, 2.4], painter=matte(GUNMETAL_DARK))
    model.add_cube(
        "howitzer_cradle",
        origin=[14.0, 43.0, -3.5],
        size=[1.4, 2.2, 4.2],
        painter=matte(GUNMETAL_DARK),
        face_painters={"north": optic_lens(GLOW_AMBER)},
    )
    model.add_cube("howitzer_barrel", origin=[9.6, 41.9, -15.5], size=[3.8, 3.4, 11.0], painter=matte(GUNMETAL))
    model.add_cube(
        "howitzer_barrel",
        origin=[9.1, 41.5, -18.0],
        size=[4.8, 4.2, 2.8],
        painter=matte(GUNMETAL_DARK),
        face_painters={"north": matte(BORE_BLACK, noise=1)},
    )
    model.add_cube("howitzer_barrel", origin=[10.2, 45.4, -12.0], size=[2.6, 0.7, 5.0], painter=matte(GLOW_AMBER, noise=0, border=0, emissive=True))

    # --- Shoulder Weapon 3: Anti-Materiel Armor-Piercing Rail Cannon (barrel length = 25 px = 1.5625 blocks) ---
    model.add_bone("am_mount", [11.5, 39.2, 0.5], parent="torso")
    model.add_bone("am_turret", [11.5, 43.4, 0.5], parent="am_mount")
    model.add_bone("am_gun", [11.5, 43.4, 0.5], parent="am_turret")
    model.add_bone("am_barrel", [11.5, 43.4, 0.5], parent="am_gun")

    model.add_cube("am_mount", origin=[8.6, 39.2, -2.5], size=[5.8, 2.2, 5.8], painter=matte(GUNMETAL_DARK))
    model.add_cube("am_turret", origin=[8.4, 41.2, -2.4], size=[6.2, 2.2, 6.0], painter=matte(ARMOR_SLATE))
    model.add_cube("am_gun", origin=[9.5, 41.8, -7.8], size=[4.0, 3.6, 13.4], painter=matte(GUNMETAL_DARK))
    model.add_cube("am_gun", origin=[9.9, 44.8, -6.5], size=[3.2, 1.0, 9.0], painter=matte(OLIVE_DARK))
    model.add_cube(
        "am_gun",
        origin=[13.5, 43.0, -5.0],
        size=[1.5, 2.0, 5.4],
        painter=matte(GUNMETAL_DARK),
        face_painters={"north": optic_lens(GLOW_CYAN_BLUE)},
    )
    # Glowing cyan rail accelerator strips
    model.add_cube("am_barrel", origin=[10.4, 42.6, -24.5], size=[2.2, 2.0, 17.5], painter=matte(GUNMETAL_LIGHT))
    model.add_cube("am_barrel", origin=[11.0, 44.6, -23.0], size=[1.0, 0.55, 14.5], painter=matte(GLOW_CYAN_BLUE, noise=0, border=0, emissive=True))
    model.add_cube(
        "am_barrel",
        origin=[9.8, 42.1, -25.2],
        size=[3.4, 3.0, 2.2],
        painter=matte(GUNMETAL_DARK),
        face_painters={"north": matte(BORE_BLACK, noise=1)},
    )

    # --- Shoulder Weapon 4: Team Shield Generator (3.0-block radius energy dome projector) ---
    model.add_bone("shield_gen_mount", [11.5, 39.2, 0.5], parent="torso")
    model.add_bone("shield_gen_core", [11.5, 44.0, 0.5], parent="shield_gen_mount")

    model.add_cube(
        "shield_gen_mount",
        origin=[8.0, 39.2, -3.0],
        size=[7.0, 2.2, 7.0],
        painter=matte(GUNMETAL_DARK),
        face_painters={"east": hazard(), "west": hazard(), "north": hazard()},
    )
    model.add_cube("shield_gen_mount", origin=[8.6, 41.2, -2.4], size=[5.8, 2.4, 5.8], painter=matte(OLIVE_MAIN))
    for bx in (7.4, 14.2):
        model.add_cube("shield_gen_mount", origin=[bx, 40.6, -1.5], size=[1.4, 3.8, 4.0], painter=matte(GUNMETAL_DARK))
        model.add_cube("shield_gen_mount", origin=[bx + 0.25, 41.4, -0.7], size=[0.9, 2.2, 2.4], painter=matte(GLOW_CYAN_BLUE, noise=0, border=0, emissive=True))
    model.add_cube("shield_gen_core", origin=[9.9, 43.2, -1.1], size=[3.2, 3.8, 3.2], painter=matte(GLOW_CORE, noise=0, border=0, emissive=True))
    model.add_cube("shield_gen_core", origin=[8.5, 44.2, -0.2], size=[6.0, 1.4, 1.4], painter=matte(GUNMETAL_LIGHT))
    model.add_cube("shield_gen_core", origin=[10.8, 44.2, -2.5], size=[1.4, 1.4, 6.0], painter=matte(GUNMETAL_LIGHT))
    model.add_cube("shield_gen_core", origin=[10.2, 46.8, -0.8], size=[2.6, 1.2, 2.6], painter=matte(GLOW_CYAN_BLUE, noise=0, border=0, emissive=True))

    # =========================================================================
    # 7. SYMMETRIC LEFT & RIGHT ARMS (Bare Fist + Gatling + Heavy Shotgun + Burst Rifle)
    # =========================================================================
    add_arm_module_bones(model, "left", is_left=True)
    add_arm_module_bones(model, "right", is_left=False)

    model.save(ASSETS / "geo" / "entity" / "heavy_mech.geo.json")
    atlas.save(
        ASSETS / "textures" / "entity" / "heavy_mech.png",
        ASSETS / "textures" / "entity" / "heavy_mech_glowmask.png",
    )

    # =========================================================================
    # 8. GeckoLib 4 Animations (legs, walk arm swing, and gimbals stay 100% procedural!)
    # =========================================================================
    animations = {
        "format_version": "1.8.0",
        "animations": {
            "animation.heavy_mech.idle": {
                "loop": True,
                "animation_length": 2.4,
                "bones": {
                    "torso": {
                        "position": {
                            "0.0": [0, 0, 0],
                            "1.2": [0, -0.30, 0],
                            "2.4": [0, 0, 0],
                        }
                    },
                },
            },
            "animation.heavy_mech.fire_gatling": {
                "loop": True,
                "animation_length": 0.14,
                "bones": {
                    "torso": {
                        "rotation": {
                            "0.0": [0.5, 0, 0],
                            "0.07": [1.1, 0, 0],
                            "0.14": [0.5, 0, 0],
                        }
                    },
                },
            },
            "animation.heavy_mech.missile_salvo": {
                "loop": False,
                "animation_length": 0.9,
                "bones": {
                    "torso": {
                        "rotation": {
                            "0.0": [0, 0, 0],
                            "0.15": [-4, 0, 0],
                            "0.7": [-4, 0, 0],
                            "0.9": [0, 0, 0],
                        }
                    },
                },
            },
            "animation.heavy_mech.melee_slam_left": {
                "loop": False,
                "animation_length": 0.65,
                "bones": {
                    "torso": {
                        "rotation": {
                            "0.0": [0, 0, 0],
                            "0.16": [-8, -28, 0],
                            "0.34": [14, 34, 0],
                            "0.65": [0, 0, 0],
                        }
                    },
                    "left_arm": {
                        "rotation": {
                            "0.0": [0, 0, 0],
                            "0.16": [-78, -28, 22],
                            "0.34": [-48, 38, -28],
                            "0.65": [0, 0, 0],
                        }
                    },
                },
            },
            "animation.heavy_mech.melee_slam_right": {
                "loop": False,
                "animation_length": 0.65,
                "bones": {
                    "torso": {
                        "rotation": {
                            "0.0": [0, 0, 0],
                            "0.16": [-8, 28, 0],
                            "0.34": [14, -34, 0],
                            "0.65": [0, 0, 0],
                        }
                    },
                    "right_arm": {
                        "rotation": {
                            "0.0": [0, 0, 0],
                            "0.16": [-78, 28, -22],
                            "0.34": [-48, -38, 28],
                            "0.65": [0, 0, 0],
                        }
                    },
                },
            },
        },
    }
    anim_path = ASSETS / "animations" / "entity" / "heavy_mech.animation.json"
    anim_path.parent.mkdir(parents=True, exist_ok=True)
    anim_path.write_text(json.dumps(animations, indent=2), encoding="utf-8")
    print("Generated modular Heavy Mech GeoLib model, textures, glowmask, and animations successfully.")


if __name__ == "__main__":
    generate_heavy_mech()
