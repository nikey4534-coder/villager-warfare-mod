"""Generates crisp 32x32 tactical pixel-art icons and item model JSONs for all remaining
Villager Warfare entities, tools, and optical sights (eliminating vanilla placeholders).

Run from repo root:
    python tools/model_gen/generate_entity_and_item_icons.py
"""

from __future__ import annotations

import json
import math
from pathlib import Path
from typing import Dict, List, Optional

from geo_builder import Color, write_png

ASSETS = Path(__file__).resolve().parents[2] / "src" / "main" / "resources" / "assets" / "villagerwarfare"
TEX_ITEM = ASSETS / "textures" / "item"
MOD_ITEM = ASSETS / "models" / "item"

OUTLINE: Color = (20, 24, 28, 255)
OLIVE_MAIN: Color = (78, 94, 62, 255)
OLIVE_DARK: Color = (52, 64, 42, 255)
OLIVE_LIGHT: Color = (104, 122, 82, 255)
GUNMETAL: Color = (74, 82, 92, 255)
GUNMETAL_DARK: Color = (38, 42, 48, 255)
GUNMETAL_LIGHT: Color = (122, 132, 144, 255)
POLYMER_DARK: Color = (28, 30, 35, 255)
ARMOR_SLATE: Color = (56, 62, 68, 255)

GLOW_EMERALD: Color = (52, 255, 178, 255)
GLOW_CORE: Color = (210, 255, 240, 255)
GLASS_TINT: Color = (40, 178, 142, 225)
AMBER: Color = (242, 172, 44, 255)
HAZARD_YELLOW: Color = (234, 188, 40, 255)
BRASS: Color = (214, 174, 62, 255)
SHELL_RED: Color = (188, 46, 42, 255)
CYAN_TRACER: Color = (118, 238, 255, 255)

SKIN: Color = (188, 138, 108, 255)
SKIN_SHADE: Color = (158, 112, 84, 255)
BROW: Color = (68, 42, 28, 255)
EYE_WHITE: Color = (240, 242, 244, 255)
EYE_GREEN: Color = (44, 148, 76, 255)


def blank_canvas(size: int = 32) -> List[List[Optional[Color]]]:
    return [[None for _ in range(size)] for _ in range(size)]


def put(canvas: List[List[Optional[Color]]], x: int, y: int, col: Color) -> None:
    if 0 <= x < len(canvas[0]) and 0 <= y < len(canvas):
        canvas[y][x] = col


def fill_rect(canvas: List[List[Optional[Color]]], x0: int, y0: int, x1: int, y1: int, col: Color) -> None:
    for y in range(y0, y1 + 1):
        for x in range(x0, x1 + 1):
            put(canvas, x, y, col)


def draw_segment(
    canvas: List[List[Optional[Color]]],
    x0: float,
    y0: float,
    x1: float,
    y1: float,
    radius: float,
    col: Color,
) -> None:
    vx, vy = x1 - x0, y1 - y0
    len_sq = vx * vx + vy * vy
    if len_sq < 1e-6:
        return
    min_x = max(0, int(math.floor(min(x0, x1) - radius - 1)))
    max_x = min(31, int(math.ceil(max(x0, x1) + radius + 1)))
    min_y = max(0, int(math.floor(min(y0, y1) - radius - 1)))
    max_y = min(31, int(math.ceil(max(y0, y1) + radius + 1)))
    for py in range(min_y, max_y + 1):
        for px in range(min_x, max_x + 1):
            t = max(0.0, min(1.0, ((px + 0.5 - x0) * vx + (py + 0.5 - y0) * vy) / len_sq))
            dist = math.hypot((px + 0.5) - (x0 + t * vx), (py + 0.5) - (y0 + t * vy))
            if dist <= radius:
                put(canvas, px, py, col)


def finalize_icon_with_outline(pixels: List[List[Optional[Color]]], out_path: Path, size: int = 32) -> None:
    outlined: List[List[Color]] = [[(0, 0, 0, 0) for _ in range(size)] for _ in range(size)]
    for py in range(size):
        for px in range(size):
            if pixels[py][px] is not None:
                outlined[py][px] = pixels[py][px]  # type: ignore[assignment]
                continue
            for oy, ox in ((-1, 0), (1, 0), (0, -1), (0, 1)):
                ny, nx = py + oy, px + ox
                if 0 <= ny < size and 0 <= nx < size and pixels[ny][nx] is not None:
                    outlined[py][px] = OUTLINE
                    break

    rgba = bytearray(size * size * 4)
    for py in range(size):
        for px in range(size):
            r, g, b, a = outlined[py][px]
            idx = (py * size + px) * 4
            rgba[idx : idx + 4] = bytes((r, g, b, a))
    write_png(out_path, size, size, rgba)


def write_item_model(item_id: str, parent: str = "minecraft:item/generated") -> None:
    MOD_ITEM.mkdir(parents=True, exist_ok=True)
    payload: Dict = {
        "parent": parent,
        "textures": {"layer0": f"villagerwarfare:item/{item_id}"},
    }
    (MOD_ITEM / f"{item_id}.json").write_text(json.dumps(payload, indent=2) + "\n", encoding="utf-8")


def generate_quad_mg_turret_icon() -> None:
    c = blank_canvas()
    # Armored tripod base & hazard stripe apron
    fill_rect(c, 5, 25, 21, 27, GUNMETAL_DARK)
    fill_rect(c, 6, 22, 20, 24, OLIVE_DARK)
    for x in range(6, 21):
        put(c, x, 23, HAZARD_YELLOW if (x % 3 != 0) else POLYMER_DARK)
    fill_rect(c, 8, 19, 18, 21, OLIVE_MAIN)
    fill_rect(c, 10, 17, 16, 18, GUNMETAL)

    # Rotating turret housing & rear ammo box
    fill_rect(c, 4, 11, 7, 16, OLIVE_DARK)
    fill_rect(c, 5, 12, 6, 15, OLIVE_MAIN)
    fill_rect(c, 8, 9, 18, 16, GUNMETAL)
    fill_rect(c, 9, 9, 17, 10, GUNMETAL_LIGHT)
    fill_rect(c, 9, 14, 17, 16, GUNMETAL_DARK)

    # Top glowing emerald target-acquisition sensor
    fill_rect(c, 11, 6, 15, 8, GUNMETAL_DARK)
    fill_rect(c, 14, 7, 16, 8, GLOW_EMERALD)
    put(c, 15, 7, GLOW_CORE)

    # Quad heavy rotary barrels (upper pair + middle gap + lower pair) + amber muzzle bands
    fill_rect(c, 18, 10, 28, 11, GUNMETAL_LIGHT)
    fill_rect(c, 19, 11, 28, 11, GUNMETAL)
    fill_rect(c, 18, 12, 22, 13, POLYMER_DARK)
    fill_rect(c, 18, 14, 28, 15, GUNMETAL_LIGHT)
    fill_rect(c, 19, 15, 28, 15, GUNMETAL_DARK)
    for y in (10, 11, 14, 15):
        put(c, 27, y, AMBER)
    # Barrel clamp collar
    fill_rect(c, 22, 10, 23, 15, OLIVE_MAIN)

    finalize_icon_with_outline(c, TEX_ITEM / "quad_mg_turret_spawn_egg.png")
    write_item_model("quad_mg_turret_spawn_egg")


def generate_cannon_turret_icon() -> None:
    c = blank_canvas()
    # 3x3 heavy armored fortification base
    fill_rect(c, 3, 24, 23, 27, POLYMER_DARK)
    fill_rect(c, 4, 20, 22, 24, ARMOR_SLATE)
    fill_rect(c, 5, 18, 21, 20, OLIVE_DARK)
    for x in range(5, 22, 4):
        put(c, x, 22, GUNMETAL_LIGHT)
    # Amber caution beacon slits on bunker wall
    fill_rect(c, 11, 21, 15, 22, GUNMETAL_DARK)
    fill_rect(c, 12, 21, 14, 21, AMBER)

    # Heavy turret citadel & sloped roof
    fill_rect(c, 5, 11, 17, 17, OLIVE_MAIN)
    fill_rect(c, 6, 10, 15, 11, OLIVE_LIGHT)
    fill_rect(c, 5, 15, 17, 17, OLIVE_DARK)
    # Turret roof beacon & emerald optic periscope
    fill_rect(c, 8, 8, 10, 9, AMBER)
    fill_rect(c, 12, 9, 14, 10, GLOW_EMERALD)

    # Long angled artillery barrel (center-right -> top-right) + recoil cradle + slotted brake
    draw_segment(c, 15.0, 13.5, 27.5, 4.5, 1.8, GUNMETAL)
    draw_segment(c, 15.0, 13.0, 27.5, 4.0, 0.9, GUNMETAL_LIGHT)
    draw_segment(c, 15.0, 14.3, 21.5, 9.8, 2.2, GUNMETAL_DARK)  # hydraulic recoil cradle
    draw_segment(c, 25.8, 5.7, 28.5, 3.8, 2.3, GUNMETAL_DARK)   # heavy slotted muzzle brake
    put(c, 27, 4, AMBER)

    # Front armored gun mantlet overlapping barrel base
    fill_rect(c, 14, 11, 18, 16, GUNMETAL_DARK)
    fill_rect(c, 15, 12, 17, 15, GUNMETAL)

    finalize_icon_with_outline(c, TEX_ITEM / "cannon_turret_spawn_egg.png")
    write_item_model("cannon_turret_spawn_egg")


def generate_shotgun_villager_icon() -> None:
    c = blank_canvas()
    # Combat helmet & side comms badge
    fill_rect(c, 9, 3, 21, 8, OLIVE_MAIN)
    fill_rect(c, 11, 3, 19, 4, OLIVE_LIGHT)
    fill_rect(c, 8, 7, 22, 9, OLIVE_DARK)
    put(c, 10, 6, GLOW_EMERALD)

    # Villager head: unibrow, green eyes, distinct villager nose
    fill_rect(c, 10, 9, 20, 17, SKIN)
    fill_rect(c, 10, 15, 20, 17, SKIN_SHADE)
    fill_rect(c, 10, 10, 20, 10, BROW)
    put(c, 12, 12, EYE_WHITE)
    put(c, 13, 12, EYE_GREEN)
    put(c, 17, 12, EYE_GREEN)
    put(c, 18, 12, EYE_WHITE)
    fill_rect(c, 14, 13, 16, 16, SKIN_SHADE)
    fill_rect(c, 14, 13, 15, 15, SKIN)

    # Tactical armor chest rig + diagonal red-and-brass shell bandolier
    fill_rect(c, 8, 18, 22, 27, OLIVE_DARK)
    fill_rect(c, 9, 18, 21, 25, OLIVE_MAIN)
    for step in range(9):
        bx = 10 + step
        by = 18 + step
        fill_rect(c, bx - 1, by, bx + 1, by, POLYMER_DARK)
        if step % 2 == 1:
            put(c, bx, by, SHELL_RED)
            put(c, bx + 1, by, BRASS)

    # Pump-action shotgun held across foreground + olive pump + cyan pellet glint
    draw_segment(c, 5.5, 26.5, 26.5, 17.5, 1.3, GUNMETAL_DARK)
    draw_segment(c, 15.0, 22.4, 27.5, 17.1, 0.9, GUNMETAL_LIGHT)
    draw_segment(c, 16.5, 22.0, 21.5, 19.9, 1.4, OLIVE_LIGHT)
    put(c, 28, 16, CYAN_TRACER)
    put(c, 29, 15, GLOW_CORE)

    finalize_icon_with_outline(c, TEX_ITEM / "shotgun_villager_spawn_egg.png")
    write_item_model("shotgun_villager_spawn_egg")


def generate_shield_villager_icon() -> None:
    c = blank_canvas()
    # Riot helmet + tactical visor peeking behind top of ballistic shield
    fill_rect(c, 9, 3, 19, 8, ARMOR_SLATE)
    fill_rect(c, 11, 3, 17, 4, GUNMETAL_LIGHT)
    fill_rect(c, 9, 8, 19, 10, SKIN)
    fill_rect(c, 10, 8, 18, 8, BROW)
    put(c, 12, 9, EYE_GREEN)
    put(c, 16, 9, EYE_GREEN)

    # Right arm & tactical pistol extending from shield gun port
    fill_rect(c, 18, 16, 22, 22, OLIVE_DARK)
    fill_rect(c, 20, 15, 27, 17, GUNMETAL_DARK)
    fill_rect(c, 21, 15, 27, 15, GUNMETAL_LIGHT)
    fill_rect(c, 21, 17, 23, 20, POLYMER_DARK)
    put(c, 28, 15, BRASS)

    # Boots peeking under shield
    fill_rect(c, 8, 27, 11, 28, POLYMER_DARK)
    fill_rect(c, 14, 27, 17, 28, POLYMER_DARK)

    # Heavy Riot Ballistic Shield (prominent front-center)
    fill_rect(c, 5, 11, 18, 26, GUNMETAL_DARK)
    fill_rect(c, 6, 12, 17, 25, ARMOR_SLATE)
    fill_rect(c, 7, 12, 16, 15, OLIVE_DARK)
    # Armored glowing cyan-tinted viewport slot
    fill_rect(c, 8, 13, 15, 14, GLASS_TINT)
    fill_rect(c, 9, 13, 12, 13, GLOW_CORE)
    # Emerald Corps diamond shield crest + corner rivets
    put(c, 11, 19, GLOW_EMERALD)
    put(c, 12, 19, GLOW_EMERALD)
    put(c, 11, 20, GLOW_CORE)
    put(c, 12, 20, GLOW_EMERALD)
    put(c, 11, 21, GLOW_EMERALD)
    put(c, 12, 21, GLOW_EMERALD)
    for rx, ry in ((7, 17), (16, 17), (7, 24), (16, 24)):
        put(c, rx, ry, GUNMETAL_LIGHT)

    finalize_icon_with_outline(c, TEX_ITEM / "shield_villager_spawn_egg.png")
    write_item_model("shield_villager_spawn_egg")


def generate_tactical_baton_icon() -> None:
    c = blank_canvas()
    inv_sqrt2 = 0.70710678
    for py in range(32):
        for px in range(32):
            cx = (px + 0.5) - 15.5
            cy = (py + 0.5) - 15.5
            along = (cx - cy) * inv_sqrt2
            perp = (-cx - cy) * inv_sqrt2

            col: Optional[Color] = None
            # Ergonomic rubber handle + pommel cap
            if -14.5 <= along <= -12.6 and -1.8 <= perp <= 1.8:
                col = GUNMETAL
            elif -12.6 < along <= -4.5 and -1.55 <= perp <= 1.55:
                col = GUNMETAL_DARK if (px + py) % 2 == 0 else POLYMER_DARK
            # Guard collar ring
            elif -4.5 < along <= -2.6 and -2.6 <= perp <= 2.6:
                col = BRASS if perp > 0.0 else (152, 118, 36, 255)
            # Alloy shaft with glowing cyan telemetry strip
            elif -2.6 < along <= 8.8 and -1.35 <= perp <= 1.35:
                if abs(perp) <= 0.45 and -0.5 <= along <= 7.2:
                    col = GLOW_EMERALD
                elif perp > 0.45:
                    col = GUNMETAL_LIGHT
                else:
                    col = GUNMETAL_DARK
            # Tactical beacon emitter crown & bright core tip
            elif 8.8 < along <= 13.8 and -2.2 <= perp <= 2.2:
                if abs(perp) <= 1.1 and 9.8 <= along <= 12.9:
                    col = GLOW_CORE if along >= 11.4 and abs(perp) <= 0.6 else GLOW_EMERALD
                elif along > 12.9:
                    col = GUNMETAL_LIGHT
                else:
                    col = OLIVE_MAIN if perp > 0 else OLIVE_DARK
            c[py][px] = col

    finalize_icon_with_outline(c, TEX_ITEM / "tactical_baton.png")
    write_item_model("tactical_baton", parent="minecraft:item/handheld")


def generate_holo_sight_icon() -> None:
    c = blank_canvas()
    # Picatinny QD base clamp
    fill_rect(c, 5, 21, 26, 24, GUNMETAL_DARK)
    fill_rect(c, 6, 22, 25, 23, POLYMER_DARK)
    fill_rect(c, 7, 24, 24, 25, GUNMETAL)
    for x in range(8, 25, 4):
        put(c, x, 25, GUNMETAL_LIGHT)

    # Forward olive battery housing
    fill_rect(c, 5, 16, 12, 20, OLIVE_DARK)
    fill_rect(c, 6, 17, 11, 19, OLIVE_MAIN)

    # Armored EOTech protective shroud & translucent holographic window
    fill_rect(c, 8, 7, 25, 20, GUNMETAL_DARK)
    fill_rect(c, 9, 8, 24, 10, GUNMETAL_LIGHT)
    fill_rect(c, 9, 10, 11, 19, GUNMETAL)
    fill_rect(c, 22, 10, 24, 19, GUNMETAL)
    fill_rect(c, 11, 10, 22, 19, GLASS_TINT)
    # Window specular gleam & glowing 65-MOA reticle center
    for i in range(4):
        put(c, 12 + i, 11 + i, (130, 255, 225, 220))
    fill_rect(c, 15, 13, 18, 16, GLOW_EMERALD)
    put(c, 16, 14, GLOW_CORE)
    put(c, 17, 14, GLOW_CORE)
    # Windage adjustment knob on side
    fill_rect(c, 25, 14, 26, 17, GUNMETAL_LIGHT)

    finalize_icon_with_outline(c, TEX_ITEM / "holo_sight.png")
    write_item_model("holo_sight")


def generate_tactical_scope_4x_icon() -> None:
    c = blank_canvas()
    # High-profile rail mount pedestal
    fill_rect(c, 7, 21, 23, 24, GUNMETAL_DARK)
    fill_rect(c, 9, 19, 21, 21, GUNMETAL)
    put(c, 11, 23, GUNMETAL_LIGHT)
    put(c, 19, 23, GUNMETAL_LIGHT)

    # Sloped ACOG 4x olive/gunmetal housing
    fill_rect(c, 4, 12, 10, 17, GUNMETAL_DARK)  # eyepiece cup
    fill_rect(c, 5, 13, 9, 16, POLYMER_DARK)
    fill_rect(c, 9, 11, 22, 18, GUNMETAL)
    fill_rect(c, 11, 11, 20, 17, OLIVE_MAIN)
    fill_rect(c, 12, 14, 19, 16, OLIVE_DARK)
    # Top glowing green fiber-optic tritium collector bar
    fill_rect(c, 11, 8, 21, 10, GUNMETAL_DARK)
    fill_rect(c, 12, 9, 20, 9, GLOW_EMERALD)
    fill_rect(c, 15, 9, 17, 9, GLOW_CORE)
    # Top elevation turret knob
    fill_rect(c, 15, 11, 17, 12, GUNMETAL_LIGHT)

    # Flared objective bell + glowing emerald-cyan lens
    fill_rect(c, 22, 10, 27, 19, GUNMETAL_DARK)
    fill_rect(c, 23, 11, 25, 18, GUNMETAL_LIGHT)
    fill_rect(c, 25, 11, 27, 18, GLASS_TINT)
    fill_rect(c, 26, 12, 26, 14, GLOW_CORE)

    finalize_icon_with_outline(c, TEX_ITEM / "tactical_scope_4x.png")
    write_item_model("tactical_scope_4x")


def generate_sniper_scope_8x_icon() -> None:
    c = blank_canvas()
    inv_sqrt2 = 0.70710678
    for py in range(32):
        for px in range(32):
            cx = (px + 0.5) - 15.5
            cy = (py + 0.5) - 15.5
            along = (cx - cy) * inv_sqrt2
            perp = (-cx - cy) * inv_sqrt2

            col: Optional[Color] = None
            # Dual scope mount rings hanging under main tube
            if ((-7.5 <= along <= -5.0) or (2.0 <= along <= 4.5)) and -4.8 <= perp <= -1.2:
                col = GUNMETAL_LIGHT if perp < -3.6 else GUNMETAL_DARK
            # Top elevation turret dial & side windage knob
            elif -2.2 <= along <= 0.6 and 1.8 <= perp <= 4.4:
                col = GUNMETAL_LIGHT if perp > 3.4 else GUNMETAL
            # Ocular bell (bottom-left)
            elif -15.2 <= along <= -10.0 and -2.6 <= perp <= 2.6:
                if along < -14.2:
                    col = POLYMER_DARK
                elif perp > 1.2:
                    col = GUNMETAL_LIGHT
                else:
                    col = GUNMETAL_DARK
            # Long precision main scope tube
            elif -10.0 < along <= 6.2 and -1.9 <= perp <= 1.9:
                if perp > 0.7:
                    col = GUNMETAL_LIGHT
                elif perp < -0.9:
                    col = POLYMER_DARK
                else:
                    col = OLIVE_MAIN if (-5.0 <= along <= 2.0) else GUNMETAL
            # Wide flared 50mm objective bell & sunshade (top-right)
            elif 6.2 < along <= 14.8:
                bell_half = 2.0 + min(1.0, (along - 6.2) / 4.2) * 1.65
                if abs(perp) <= bell_half:
                    if along >= 13.4:
                        col = GLOW_CORE if perp > 0.8 else GLASS_TINT
                    elif 12.6 <= along < 13.4:
                        col = GLOW_EMERALD if abs(perp) < 2.2 else GUNMETAL_DARK
                    elif perp > bell_half - 1.0:
                        col = GUNMETAL_LIGHT
                    elif perp < -bell_half + 1.0:
                        col = POLYMER_DARK
                    else:
                        col = GUNMETAL_DARK
            c[py][px] = col

    finalize_icon_with_outline(c, TEX_ITEM / "sniper_scope_8x.png")
    write_item_model("sniper_scope_8x")


def generate_heavy_mech_icon() -> None:
    c = blank_canvas()
    # Heavy armor shoulders, reactor chest & emerald chest badge
    fill_rect(c, 5, 11, 24, 24, ARMOR_SLATE)
    fill_rect(c, 7, 13, 22, 22, OLIVE_MAIN)
    fill_rect(c, 12, 15, 17, 19, OLIVE_DARK)
    put(c, 14, 17, GLOW_EMERALD)
    put(c, 15, 17, GLOW_CORE)
    # Waist hazard trim
    for x in range(8, 22):
        put(c, x, 24, HAZARD_YELLOW if x % 2 == 0 else POLYMER_DARK)
    # Heavy armored legs
    fill_rect(c, 8, 25, 13, 29, GUNMETAL_DARK)
    fill_rect(c, 16, 25, 21, 29, GUNMETAL_DARK)

    # Left-shoulder (viewer-right) 6-tube missile pod with glowing red warheads
    fill_rect(c, 20, 3, 28, 10, OLIVE_MAIN)
    fill_rect(c, 20, 9, 28, 10, HAZARD_YELLOW)
    for tx in (21, 24, 26):
        put(c, tx, 5, (255, 76, 44, 255))
        put(c, tx, 7, (255, 130, 50, 255))

    # Tactical mech helmet & glowing green visor goggles
    fill_rect(c, 10, 4, 19, 11, ARMOR_SLATE)
    fill_rect(c, 11, 3, 18, 5, OLIVE_LIGHT)
    put(c, 14, 2, AMBER)
    fill_rect(c, 11, 7, 18, 8, GLOW_EMERALD)
    put(c, 13, 7, GLOW_CORE)
    put(c, 16, 7, GLOW_CORE)

    # Right-arm (viewer-left) rotary gatling assembly & barrels
    fill_rect(c, 2, 12, 6, 19, GUNMETAL)
    fill_rect(c, 1, 14, 5, 18, GUNMETAL_DARK)
    for y in (14, 16, 18):
        fill_rect(c, 1, y, 4, y, GUNMETAL_LIGHT)
    put(c, 1, 15, BRASS)

    # Left heavy armored gauntlet
    fill_rect(c, 23, 13, 27, 23, ARMOR_SLATE)
    fill_rect(c, 24, 15, 26, 21, OLIVE_DARK)

    finalize_icon_with_outline(c, TEX_ITEM / "heavy_mech_spawn_egg.png")
    write_item_model("heavy_mech_spawn_egg")


def generate_mech_arm_gatling_icon() -> None:
    c = blank_canvas()
    # Rear gimbal connector & brass belt
    fill_rect(c, 3, 11, 13, 19, GUNMETAL_DARK)
    fill_rect(c, 4, 12, 12, 17, GUNMETAL)
    fill_rect(c, 5, 9, 10, 11, OLIVE_MAIN)
    for y in range(19, 25):
        put(c, 7, y, BRASS if y % 2 == 0 else GUNMETAL_DARK)
        put(c, 8, y, BRASS if y % 2 == 1 else POLYMER_DARK)
    put(c, 11, 13, GLOW_EMERALD)
    put(c, 12, 13, GLOW_CORE)
    # 6-barrel cluster & clamp rings
    fill_rect(c, 13, 11, 27, 12, GUNMETAL_LIGHT)
    fill_rect(c, 13, 14, 28, 15, GUNMETAL)
    fill_rect(c, 13, 17, 27, 18, GUNMETAL_DARK)
    fill_rect(c, 18, 10, 19, 19, OLIVE_DARK)
    fill_rect(c, 24, 10, 25, 19, OLIVE_MAIN)
    for y in (11, 14, 17):
        put(c, 28, y, AMBER)

    finalize_icon_with_outline(c, TEX_ITEM / "mech_arm_gatling.png")
    write_item_model("mech_arm_gatling")


def generate_mech_arm_shotgun_icon() -> None:
    c = blank_canvas()
    # Drum mag underneath & heavy receiver
    fill_rect(c, 10, 19, 16, 24, GUNMETAL_DARK)
    fill_rect(c, 11, 20, 15, 23, POLYMER_DARK)
    fill_rect(c, 4, 11, 17, 18, ARMOR_SLATE)
    fill_rect(c, 5, 10, 16, 12, OLIVE_MAIN)
    for hx in (7, 10, 13):
        put(c, hx, 11, HAZARD_YELLOW)
    # Side red shotgun shells
    for sx in (8, 11, 14):
        fill_rect(c, sx, 15, sx + 1, 17, SHELL_RED)
        put(c, sx, 17, BRASS)
    # Twin wide flak barrels + vented shroud + cyan muzzle glint
    fill_rect(c, 17, 11, 27, 13, GUNMETAL_LIGHT)
    fill_rect(c, 17, 14, 27, 16, GUNMETAL)
    fill_rect(c, 18, 12, 23, 16, GUNMETAL_DARK)
    for vx in range(19, 23, 2):
        put(c, vx, 13, POLYMER_DARK)
        put(c, vx, 15, POLYMER_DARK)
    put(c, 28, 12, CYAN_TRACER)
    put(c, 28, 15, CYAN_TRACER)

    finalize_icon_with_outline(c, TEX_ITEM / "mech_arm_shotgun.png")
    write_item_model("mech_arm_shotgun")


def generate_mech_arm_burst_rifle_icon() -> None:
    c = blank_canvas()
    # Precision arm autocannon receiver, box mag, laser optic & long fluted barrel
    fill_rect(c, 4, 12, 18, 18, OLIVE_MAIN)
    fill_rect(c, 5, 11, 17, 13, GUNMETAL_DARK)
    fill_rect(c, 11, 18, 15, 24, CHASSIS_DARK if "CHASSIS_DARK" in globals() else POLYMER_DARK)
    # Top green rangefinder optic
    fill_rect(c, 9, 8, 14, 10, GUNMETAL_DARK)
    fill_rect(c, 13, 9, 14, 9, GLOW_EMERALD)
    put(c, 14, 9, GLOW_CORE)
    # Fluted barrel & cooling jacket & flash hider
    fill_rect(c, 18, 13, 26, 16, GUNMETAL_LIGHT)
    fill_rect(c, 19, 12, 23, 17, GUNMETAL)
    for vx in (20, 22):
        put(c, vx, 14, POLYMER_DARK)
    fill_rect(c, 26, 12, 28, 17, GUNMETAL_DARK)
    put(c, 28, 14, GLOW_EMERALD)

    finalize_icon_with_outline(c, TEX_ITEM / "mech_arm_burst_rifle.png")
    write_item_model("mech_arm_burst_rifle")


def generate_mech_shoulder_missile_pod_icon() -> None:
    c = blank_canvas()
    # Turntable pedestal & hazard collar
    fill_rect(c, 9, 22, 22, 25, GUNMETAL_DARK)
    for x in range(9, 23):
        put(c, x, 21, HAZARD_YELLOW if x % 2 == 0 else POLYMER_DARK)
    # Angled 6-tube armored pod + open top blast lid + glowing red warheads
    fill_rect(c, 7, 10, 24, 20, OLIVE_MAIN)
    fill_rect(c, 6, 7, 25, 10, OLIVE_DARK)  # raised top clamshell lid
    fill_rect(c, 9, 12, 22, 18, POLYMER_DARK)
    for row_y in (13, 16):
        for col_x in (11, 15, 19):
            fill_rect(c, col_x, row_y, col_x + 1, row_y + 1, (255, 76, 44, 255))
            put(c, col_x, row_y, AMBER)
    # Side laser designator
    fill_rect(c, 24, 12, 26, 16, GUNMETAL_DARK)
    put(c, 25, 13, GLOW_EMERALD)

    finalize_icon_with_outline(c, TEX_ITEM / "mech_shoulder_missile_pod.png")
    write_item_model("mech_shoulder_missile_pod")


def generate_mech_shoulder_howitzer_icon() -> None:
    c = blank_canvas()
    # Armored shoulder turntable & cradle
    fill_rect(c, 6, 22, 19, 25, GUNMETAL_DARK)
    fill_rect(c, 7, 19, 18, 22, ARMOR_SLATE)
    fill_rect(c, 5, 12, 17, 19, OLIVE_MAIN)
    for x in range(6, 17, 2):
        put(c, x, 18, HAZARD_YELLOW)
    put(c, 11, 13, AMBER)
    # Angled heavy stubby 155mm barrel + massive muzzle brake
    draw_segment(c, 14.0, 14.5, 25.0, 7.0, 2.2, GUNMETAL)
    draw_segment(c, 14.0, 13.5, 25.0, 6.0, 1.0, GUNMETAL_LIGHT)
    draw_segment(c, 23.5, 8.0, 27.0, 5.5, 2.7, GUNMETAL_DARK)
    put(c, 19, 9, AMBER)
    put(c, 20, 8, AMBER)

    finalize_icon_with_outline(c, TEX_ITEM / "mech_shoulder_howitzer.png")
    write_item_model("mech_shoulder_howitzer")


def generate_mech_shoulder_anti_materiel_icon() -> None:
    c = blank_canvas()
    # Shoulder servo pedestal & sleek railgun receiver
    fill_rect(c, 6, 22, 16, 25, GUNMETAL_DARK)
    fill_rect(c, 5, 14, 16, 21, ARMOR_SLATE)
    fill_rect(c, 6, 15, 15, 19, GUNMETAL_DARK)
    put(c, 11, 13, GLOW_EMERALD)
    # Long diagonal anti-materiel rail barrel + glowing cyan accelerator strips + dual brake
    draw_segment(c, 13.0, 16.5, 27.0, 5.5, 1.5, GUNMETAL_DARK)
    draw_segment(c, 13.5, 15.8, 26.5, 5.2, 0.7, CYAN_TRACER)
    draw_segment(c, 25.5, 6.6, 28.0, 4.6, 2.0, GUNMETAL_LIGHT)
    put(c, 28, 4, GLOW_CORE)

    finalize_icon_with_outline(c, TEX_ITEM / "mech_shoulder_anti_materiel.png")
    write_item_model("mech_shoulder_anti_materiel")


def generate_mech_arm_chainfist_icon() -> None:
    c = blank_canvas()
    # Heavy gauntlet core & enlarged forearm chainsaw engine housing
    fill_rect(c, 2, 10, 12, 22, ARMOR_SLATE)
    fill_rect(c, 3, 9, 13, 17, OLIVE_MAIN)
    for x in range(4, 12, 2):
        put(c, x, 10, HAZARD_YELLOW)
    fill_rect(c, 1, 12, 3, 15, GUNMETAL_DARK)
    put(c, 10, 12, AMBER)
    # Extended ~1.66x dual-rail steel guide bar & glowing cycling chain loop
    fill_rect(c, 12, 12, 29, 17, GUNMETAL_LIGHT)
    fill_rect(c, 13, 14, 28, 15, GUNMETAL_DARK)
    for tx in range(12, 30, 2):
        put(c, tx, 11, (255, 76, 44, 255))
        put(c, tx + 1, 11, AMBER)
        put(c, tx, 18, AMBER)
        put(c, tx + 1, 18, (255, 76, 44, 255))
    put(c, 30, 14, (255, 76, 44, 255))
    put(c, 30, 15, AMBER)

    finalize_icon_with_outline(c, TEX_ITEM / "mech_arm_chainfist.png")
    write_item_model("mech_arm_chainfist")


def generate_bleeding_effect_icon() -> None:
    c = blank_canvas(18)
    crimson: Color = (182, 16, 20, 255)
    crimson_dark: Color = (118, 10, 14, 255)
    crimson_bright: Color = (232, 48, 42, 255)
    glint: Color = (255, 196, 190, 255)
    # Symmetrical droplet silhouette centered in 18x18
    for py in range(2, 16):
        t = (py - 2) / 13.0
        half_w = 0.6 + math.sin(min(1.0, t * 1.15) * math.pi * 0.68) * 4.4
        if py >= 14:
            half_w *= max(0.35, 1.0 - (py - 13) * 0.35)
        for px in range(2, 16):
            dx = (px + 0.5) - 9.0
            if abs(dx) <= half_w:
                if dx > half_w - 1.3 or py >= 14:
                    c[py][px] = crimson_dark
                elif dx < -1.1 and 7 <= py <= 11:
                    c[py][px] = crimson_bright
                else:
                    c[py][px] = crimson
    put(c, 7, 8, glint)
    put(c, 7, 9, glint)
    effect_dir = ASSETS / "textures" / "mob_effect"
    effect_dir.mkdir(parents=True, exist_ok=True)
    finalize_icon_with_outline(c, effect_dir / "bleeding.png", size=18)


def generate_mech_arm_seismic_hammer_icon() -> None:
    c = blank_canvas()
    # Diagonal heavy steel shaft
    draw_segment(c, 5.5, 26.5, 19.5, 12.5, 1.5, GUNMETAL_DARK)
    draw_segment(c, 6.0, 26.0, 19.0, 13.0, 0.7, GUNMETAL)
    # Massive seismic maul head + hazard trim + glowing kinetic coil
    fill_rect(c, 13, 5, 26, 17, OLIVE_MAIN)
    fill_rect(c, 14, 6, 25, 15, ARMOR_SLATE)
    fill_rect(c, 24, 5, 27, 17, GUNMETAL_LIGHT)
    fill_rect(c, 12, 6, 14, 16, GUNMETAL_DARK)
    for hx in range(15, 24, 2):
        put(c, hx, 6, HAZARD_YELLOW)
    fill_rect(c, 16, 10, 23, 12, AMBER)
    put(c, 19, 11, GLOW_CORE)

    finalize_icon_with_outline(c, TEX_ITEM / "mech_arm_seismic_hammer.png")
    write_item_model("mech_arm_seismic_hammer")


def generate_mech_arm_pile_bunker_icon() -> None:
    c = blank_canvas()
    # Pneumatic pile-driver housing + brass pressure coils
    fill_rect(c, 3, 11, 16, 20, GUNMETAL_DARK)
    fill_rect(c, 4, 12, 15, 16, OLIVE_MAIN)
    fill_rect(c, 6, 19, 14, 21, BRASS)
    fill_rect(c, 12, 13, 14, 14, CYAN_TRACER)
    # Long protruding tungsten armor-piercing stake
    fill_rect(c, 16, 14, 26, 17, GUNMETAL_LIGHT)
    fill_rect(c, 26, 15, 29, 16, CYAN_TRACER)
    put(c, 29, 15, GLOW_CORE)

    finalize_icon_with_outline(c, TEX_ITEM / "mech_arm_pile_bunker.png")
    write_item_model("mech_arm_pile_bunker")


def generate_mech_shoulder_shield_generator_icon() -> None:
    c = blank_canvas()
    # Armored emitter base & side redstone battery cells
    fill_rect(c, 7, 21, 24, 25, GUNMETAL_DARK)
    fill_rect(c, 9, 18, 22, 21, OLIVE_MAIN)
    for hx in range(8, 24, 2):
        put(c, hx, 22, HAZARD_YELLOW)
    fill_rect(c, 6, 16, 9, 21, CYAN_TRACER)
    fill_rect(c, 22, 16, 25, 21, CYAN_TRACER)
    # Glowing hemispherical energy dome arcs above emitter
    fill_rect(c, 13, 11, 18, 17, CYAN_TRACER)
    fill_rect(c, 14, 12, 17, 16, GLOW_CORE)
    draw_segment(c, 7.0, 15.0, 12.0, 7.5, 1.0, CYAN_TRACER)
    draw_segment(c, 12.0, 7.5, 19.0, 7.5, 1.0, GLOW_CORE)
    draw_segment(c, 19.0, 7.5, 24.0, 15.0, 1.0, CYAN_TRACER)

    finalize_icon_with_outline(c, TEX_ITEM / "mech_shoulder_shield_generator.png")
    write_item_model("mech_shoulder_shield_generator")


def main() -> None:
    TEX_ITEM.mkdir(parents=True, exist_ok=True)
    generate_quad_mg_turret_icon()
    generate_cannon_turret_icon()
    generate_shotgun_villager_icon()
    generate_shield_villager_icon()
    generate_heavy_mech_icon()
    generate_tactical_baton_icon()
    generate_holo_sight_icon()
    generate_tactical_scope_4x_icon()
    generate_sniper_scope_8x_icon()
    generate_mech_arm_gatling_icon()
    generate_mech_arm_shotgun_icon()
    generate_mech_arm_burst_rifle_icon()
    generate_mech_shoulder_missile_pod_icon()
    generate_mech_shoulder_howitzer_icon()
    generate_mech_shoulder_anti_materiel_icon()
    generate_mech_arm_chainfist_icon()
    generate_mech_arm_seismic_hammer_icon()
    generate_mech_arm_pile_bunker_icon()
    generate_mech_shoulder_shield_generator_icon()
    generate_bleeding_effect_icon()
    print("Generated 19 custom 32x32 item icons + bleeding mob effect icon.")


if __name__ == "__main__":
    main()
