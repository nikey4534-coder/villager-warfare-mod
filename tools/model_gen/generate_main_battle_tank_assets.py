"""Generates GeckoLib 4 model, animations, 2048x2048 matte texture, emissive glowmask,
and 32x32 spawn egg icon + item model for the Main Battle Tank (main_battle_tank).

Conventions (verified against GeckoLib 4.9.5 BakedModelFactory$Builtin & RenderUtil):
  - Bedrock coordinates: forward = -Z, rear = +Z, tank left = +X, tank right = -X, up = +Y.
  - 16 px = 1 block.
  - In .geo.json & .animation.json:
      * rotation [rx, ry, rz] (deg) -> GeckoLib rotX=-rad(rx), rotY=-rad(ry), rotZ=+rad(rz),
        applied in OpenGL coords (-x, y, z) as Rz(rotZ) @ Ry(rotY) @ Rx(rotX).
        - rx < 0 pitches forward (-Z) UP; rx > 0 pitches forward (-Z) DOWN.
        - ry < 0 swings forward (-Z) LEFT (+X); ry > 0 swings forward (-Z) RIGHT (-X).
      * position [px, py, pz] (px) -> Bedrock translation (+px, +py, +pz).
  - Target bounding boxes:
      * Tank Mode (deploy=0):  W=96.0 px (6.00 b), H=70.4 px (4.40 b, excl. antennas), L=140.8 px (8.80 b)
      * Siege Mode (deploy=1): W=142.4 px (8.90 b), H=92.0 px (5.75 b, muzzle top),    L=160.0 px (10.00 b)
  - Programmatic-aim bones (NEVER keyframed in .animation.json, per AGENTS.md §3/§4):
      * turret_yaw, commander_sight_yaw, twin_gun_pitch, siege_cannon_pitch

Run from repo root:
    python tools/model_gen/generate_main_battle_tank_assets.py
"""

from __future__ import annotations

import json
import math
from pathlib import Path
from typing import Dict, List, Optional, Tuple

from geo_builder import Color, DualTextureAtlas, GeoModelBuilder, shade, write_png

ASSETS = Path(__file__).resolve().parents[2] / "src" / "main" / "resources" / "assets" / "villagerwarfare"
TEX_ITEM = ASSETS / "textures" / "item"
MOD_ITEM = ASSETS / "models" / "item"

# -----------------------------------------------------------------------------
# Shared Villager Warfare Matte Military Palette (matches bastion_mech / cannon_turret)
# -----------------------------------------------------------------------------
OLIVE_MAIN: Color = (72, 86, 56, 255)       # #485638
OLIVE_DARK: Color = (46, 58, 38, 255)       # #2E3A26
OLIVE_LIGHT: Color = (94, 110, 74, 255)     # #5E6E4A
CAMO_WOODLAND = (
    (68, 82, 54, 255),                      # #445236
    (48, 60, 40, 255),                      # #303C28
    (90, 80, 58, 255),                      # #5A503A
    (38, 44, 34, 255),                      # #262C22
)
ARMOR_SLATE: Color = (50, 56, 58, 255)      # #32383A
GUNMETAL: Color = (68, 74, 82, 255)         # #444A52
GUNMETAL_DARK: Color = (34, 38, 44, 255)    # #22262C
GUNMETAL_LIGHT: Color = (114, 122, 132, 255)
STEEL_PISTON: Color = (142, 150, 160, 255)
CHASSIS_DARK: Color = (24, 27, 32, 255)     # #181B20
BORE_BLACK: Color = (14, 16, 18, 255)       # #0E1012
OUTLINE: Color = (20, 24, 28, 255)          # #14181C
PACK_TAN: Color = (122, 102, 70, 255)
PACK_DARK: Color = (84, 68, 46, 255)
STRAP_DARK: Color = (42, 38, 34, 255)
BRASS: Color = (214, 174, 62, 255)
HAZARD_YELLOW: Color = (234, 188, 40, 255)  # #EABC28
GLOW_CYAN_GREEN: Color = (52, 255, 185, 255)  # #34FFB9
GLOW_CYAN_MID: Color = (30, 198, 140, 255)
GLOW_CORE: Color = (214, 255, 244, 255)     # #D6FFF4
GLOW_ORANGE: Color = (255, 108, 28, 255)    # #FF6C1C
GLOW_ORANGE_HOT: Color = (255, 196, 92, 255)
GLOW_ORANGE_DEEP: Color = (176, 54, 12, 255)
GLOW_TAIL: Color = (228, 62, 36, 255)
GLOW_AMBER: Color = (255, 172, 42, 255)

# -----------------------------------------------------------------------------
# Exact Solved Kinematic Constants (pixels, 16 px = 1 block)
# -----------------------------------------------------------------------------
CHASSIS_DROP_Y = -3.0
BELLY_ANCHOR_DROP_Y = -8.5   # total drop = -11.5 px -> pad bottom 11.5 -> 0.0 px
TURRET_LIFT_Y = 4.5

TRACK_SWING_DEG = 36.0
FRONT_POD_W = 21.0
FRONT_POD_L = 52.0
FRONT_POD_CX = 34.5          # outer X = 45.0
FRONT_POD_CZ = -44.4         # Z in [-70.4, -18.4]
FRONT_ARM_EXT_X = 7.8
FRONT_POD_SLIDE_Z = -10.5

REAR_POD_W = 23.0
REAR_POD_L = 52.0
REAR_POD_CX = 36.5           # outer X = 48.0 -> Tank W = 96.0 px (6.00 b)
REAR_POD_CZ = 44.4           # Z in [+18.4, +70.4] -> Tank L = 140.8 px (8.80 b)
REAR_ARM_EXT_X = 5.5
REAR_POD_SLIDE_Z = 9.5

# Built-in mid-hull side sponson ~270° (282°) flip-over stabilizer legs
SIDE_LEG_PIVOT_X = 34.5
SIDE_LEG_PIVOT_Y = 22.5
SIDE_LEG_SLIDE_CLEAR_X = 16.0   # slides out during flip to clear hull & turret by >7 px
SIDE_LEG_SLIDE_LOCKED_X = 3.8   # retracts connecting girder back inside hull so flipped leg docks flush!
SIDE_LEG_FLIP_DEG = 282.0       # ~270°+12° outward-over flip: sloped brace leg angling down into earth
SIDE_LEG_JACK_EXT_X = -5.058    # exact solved local -X extension for pad Y_min = 0.00 px at chassis -3.0 px
SIDE_LEG_JACK_EXT_Y = -9.6      # local -Y outward extension thrusting footpad cleanly out of nose
SIDE_LEG_PAD_COUNTER_Z = -12.0  # counter-levels footpad flat onto Y = 0.00 px

# -----------------------------------------------------------------------------
# Pixel-Art Procedural Painters
# -----------------------------------------------------------------------------
def _draw_outline(atlas: DualTextureAtlas, rect: Tuple[int, int, int, int], min_dim: int = 5) -> None:
    x0, y0, w, h = rect
    if w < min_dim or h < min_dim:
        return
    for dx in range(w):
        atlas.set_px(x0 + dx, y0, OUTLINE)
        atlas.set_px(x0 + dx, y0 + h - 1, OUTLINE)
    for dy in range(h):
        atlas.set_px(x0, y0 + dy, OUTLINE)
        atlas.set_px(x0 + w - 1, y0 + dy, OUTLINE)


def _draw_corner_rivets(atlas: DualTextureAtlas, rect: Tuple[int, int, int, int], col: Color = GUNMETAL_LIGHT) -> None:
    x0, y0, w, h = rect
    if w < 7 or h < 7:
        return
    for rx in (x0 + 2, x0 + w - 3):
        for ry in (y0 + 2, y0 + h - 3):
            atlas.set_px(rx, ry, shade(col, -8))


def matte(color: Color, noise: int = 4, border: int = -10, emissive: bool = False, outline: bool = True, rivets: bool = False):
    def paint(atlas: DualTextureAtlas, rect: Tuple[int, int, int, int]) -> None:
        _, _, w, h = rect
        use_hard = outline and not emissive and w >= 5 and h >= 5
        atlas.fill_matte(rect, color, noise=noise, border_delta=0 if use_hard else (0 if emissive else border), emissive=emissive)
        if use_hard:
            _draw_outline(atlas, rect, min_dim=5)
        if rivets and not emissive:
            _draw_corner_rivets(atlas, rect, shade(color, 20))
    return paint


def muzzle_face(rim_col: Color = GUNMETAL_LIGHT, inner_col: Color = GUNMETAL_DARK, rim_frac: float = 0.24):
    """Crisp squared light-gunmetal muzzle rim framing a dark recessed hollow bore."""
    def paint(atlas: DualTextureAtlas, rect: Tuple[int, int, int, int]) -> None:
        x0, y0, w, h = rect
        rw = max(1, int(round(w * rim_frac)))
        rh = max(1, int(round(h * rim_frac)))
        for dy in range(h):
            for dx in range(w):
                on_edge = dx == 0 or dy == 0 or dx == w - 1 or dy == h - 1
                in_bore = rw <= dx < w - rw and rh <= dy < h - rh
                in_bevel = (rw - 1 <= dx < w - rw + 1 and rh - 1 <= dy < h - rh + 1) and not in_bore
                if on_edge and w >= 5 and h >= 5:
                    col = shade(rim_col, -45)
                elif in_bore:
                    col = BORE_BLACK
                elif in_bevel and w >= 7:
                    col = inner_col
                else:
                    col = shade(rim_col, atlas.rng.randint(-4, 4))
                atlas.set_px(x0 + dx, y0 + dy, col)
    return paint


def camo(palette=CAMO_WOODLAND, outline: bool = True, rivets: bool = True):
    def paint(atlas: DualTextureAtlas, rect: Tuple[int, int, int, int]) -> None:
        atlas.fill_camo(rect, palette, border_delta=0)
        if outline:
            _draw_outline(atlas, rect)
        if rivets:
            _draw_corner_rivets(atlas, rect, OLIVE_LIGHT)
    return paint


def camo_olive_framed(palette=CAMO_WOODLAND, border_w: int = 2):
    """Olive-framed camo armor plate matching concept art glacis and fender panels."""
    def paint(atlas: DualTextureAtlas, rect: Tuple[int, int, int, int]) -> None:
        x0, y0, w, h = rect
        atlas.fill_camo(rect, palette, border_delta=0)
        if w >= border_w * 2 + 4 and h >= border_w * 2 + 4:
            for dy in range(h):
                for dx in range(w):
                    if dx < border_w or dy < border_w or dx >= w - border_w or dy >= h - border_w:
                        atlas.set_px(x0 + dx, y0 + dy, shade(OLIVE_MAIN, atlas.rng.randint(-4, 4)))
        _draw_outline(atlas, rect)
        _draw_corner_rivets(atlas, rect, OLIVE_LIGHT)
    return paint


def emerald_glacis_plate():
    """Sloped glacis plate with glowing hollow diamond + core pip emerald emblem (concept art)."""
    def paint(atlas: DualTextureAtlas, rect: Tuple[int, int, int, int]) -> None:
        camo_olive_framed(border_w=2)(atlas, rect)
        x0, y0, w, h = rect
        cx = w / 2.0 - 0.5
        cy = h / 2.0 + 0.5
        outer_r = max(4.5, min(w, h) * 0.30)
        for dy in range(h):
            for dx in range(w):
                d = abs(dx - cx) + abs(dy - cy)
                if outer_r - 1.9 <= d <= outer_r + 0.25:
                    col = GLOW_CORE if abs(d - (outer_r - 0.85)) <= 0.45 else GLOW_CYAN_GREEN
                    atlas.set_px(x0 + dx, y0 + dy, col, emissive=True)
                elif d <= outer_r * 0.40:
                    col = GLOW_CORE if d <= outer_r * 0.18 else GLOW_CYAN_GREEN
                    atlas.set_px(x0 + dx, y0 + dy, col, emissive=True)
                elif outer_r * 0.40 < d < outer_r - 1.9:
                    atlas.set_px(x0 + dx, y0 + dy, shade(OLIVE_DARK, -8))
    return paint


def hazard(stripe_w: int = 2, flip: bool = False):
    def paint(atlas: DualTextureAtlas, rect: Tuple[int, int, int, int]) -> None:
        x0, y0, w, h = rect
        for dy in range(h):
            for dx in range(w):
                coord = (w - 1 - dx + dy) if flip else (dx + dy)
                band = (coord // stripe_w) % 2
                base = HAZARD_YELLOW if band == 0 else CHASSIS_DARK
                atlas.set_px(x0 + dx, y0 + dy, shade(base, atlas.rng.randint(-4, 4)))
        _draw_outline(atlas, rect, min_dim=4)
    return paint


def vented_metal():
    def paint(atlas: DualTextureAtlas, rect: Tuple[int, int, int, int]) -> None:
        atlas.fill_perforated_metal(rect, GUNMETAL, CHASSIS_DARK)
        _draw_outline(atlas, rect)
    return paint


def louver_grille(horizontal: bool = True):
    """Recessed armored slat louver for glacis intakes and rear engine radiator deck."""
    def paint(atlas: DualTextureAtlas, rect: Tuple[int, int, int, int]) -> None:
        x0, y0, w, h = rect
        atlas.fill_matte(rect, GUNMETAL_DARK, noise=2, border_delta=0)
        for dy in range(1, max(1, h - 1)):
            for dx in range(1, max(1, w - 1)):
                idx = dy if horizontal else dx
                if idx % 3 == 0:
                    atlas.set_px(x0 + dx, y0 + dy, BORE_BLACK)
                elif idx % 3 == 1:
                    atlas.set_px(x0 + dx, y0 + dy, shade(GUNMETAL, 6))
                else:
                    atlas.set_px(x0 + dx, y0 + dy, GUNMETAL_DARK)
        _draw_outline(atlas, rect)
    return paint


def orange_vent_core(bright: bool = False, vertical_bars: bool = True):
    """Incandescent orange radiator core behind dark armored louver bars (siege weakpoint)."""
    def paint(atlas: DualTextureAtlas, rect: Tuple[int, int, int, int]) -> None:
        x0, y0, w, h = rect
        atlas.fill_matte(rect, GUNMETAL_DARK, noise=2, border_delta=0)
        for dy in range(1, max(1, h - 1)):
            for dx in range(1, max(1, w - 1)):
                idx = dx if vertical_bars else dy
                if idx % 3 == 0:
                    atlas.set_px(x0 + dx, y0 + dy, CHASSIS_DARK)
                else:
                    # Brighter toward the center of the vent
                    fy = 1.0 - abs((dy / max(1.0, h - 1.0)) * 2.0 - 1.0)
                    fx = 1.0 - abs((dx / max(1.0, w - 1.0)) * 2.0 - 1.0)
                    t = min(1.0, 0.35 + 0.65 * (0.6 * fy + 0.4 * fx))
                    if bright:
                        col = GLOW_ORANGE_HOT if t > 0.55 else GLOW_ORANGE
                    else:
                        if t > 0.80:
                            col = GLOW_ORANGE_HOT
                        elif t > 0.45:
                            col = GLOW_ORANGE
                        else:
                            col = GLOW_ORANGE_DEEP
                    atlas.set_px(x0 + dx, y0 + dy, col, emissive=True)
        _draw_outline(atlas, rect)
    return paint


def optic_lens(lens: Color = GLOW_CYAN_GREEN):
    def paint(atlas: DualTextureAtlas, rect: Tuple[int, int, int, int]) -> None:
        x0, y0, w, h = rect
        atlas.fill_matte(rect, GUNMETAL_DARK, noise=2, border_delta=0)
        cx, cy = w / 2.0 - 0.5, h / 2.0 - 0.5
        for dy in range(1, max(1, h - 1)):
            for dx in range(1, max(1, w - 1)):
                if w <= 2 or h <= 2:
                    atlas.set_px(x0 + dx, y0 + dy, lens, emissive=True)
                    continue
                nx = abs(dx - cx) / max(1.0, (w - 2) * 0.5)
                ny = abs(dy - cy) / max(1.0, (h - 2) * 0.5)
                dist = math.hypot(nx, ny)
                if dist < 0.38:
                    col = GLOW_CORE
                elif dist < 0.85:
                    col = lens
                else:
                    col = GLOW_CYAN_MID
                atlas.set_px(x0 + dx, y0 + dy, col, emissive=True)
        _draw_outline(atlas, rect)
    return paint


def stowage_pack():
    """Warm khaki-brown canvas stowage box with dual dark straps and brass buckles."""
    def paint(atlas: DualTextureAtlas, rect: Tuple[int, int, int, int]) -> None:
        x0, y0, w, h = rect
        atlas.fill_matte(rect, PACK_TAN, noise=5, border_delta=0)
        if w >= 6 and h >= 5:
            # Flap seam across upper third
            fy = y0 + max(2, h // 3)
            for dx in range(1, w - 1):
                atlas.set_px(x0 + dx, fy, PACK_DARK)
            # Two vertical straps
            for sx in (x0 + max(2, w // 4), x0 + w - 1 - max(2, w // 4)):
                for dy in range(1, h - 1):
                    atlas.set_px(sx, y0 + dy, STRAP_DARK)
                    if sx + 1 < x0 + w - 1 and w >= 10:
                        atlas.set_px(sx + 1, y0 + dy, STRAP_DARK)
                atlas.set_px(sx, fy + 1, BRASS)
        _draw_outline(atlas, rect)
    return paint


def tread_belt():
    """Ribbed dark gunmetal continuous track belt texture."""
    def paint(atlas: DualTextureAtlas, rect: Tuple[int, int, int, int]) -> None:
        x0, y0, w, h = rect
        for dy in range(h):
            for dx in range(w):
                if dy % 3 == 0:
                    c = CHASSIS_DARK
                elif dy % 3 == 1:
                    c = GUNMETAL_DARK
                else:
                    c = shade(GUNMETAL, -8)
                atlas.set_px(x0 + dx, y0 + dy, shade(c, atlas.rng.randint(-3, 3)))
        _draw_outline(atlas, rect, min_dim=4)
    return paint


def tread_cleat(col: Color = GUNMETAL):
    def paint(atlas: DualTextureAtlas, rect: Tuple[int, int, int, int]) -> None:
        atlas.fill_matte(rect, col, noise=3, border_delta=0)
        x0, y0, w, h = rect
        if w >= 6:
            # Twin rubber track-pad segments with center guide seam
            mid = x0 + w // 2
            for dy in range(h):
                atlas.set_px(mid, y0 + dy, CHASSIS_DARK)
        _draw_outline(atlas, rect, min_dim=3)
    return paint


def roadwheel_face():
    """Armored roadwheel with dark rubber tire, bright gunmetal rim, hub cap, and asymmetric bolt ring."""
    def paint(atlas: DualTextureAtlas, rect: Tuple[int, int, int, int]) -> None:
        x0, y0, w, h = rect
        cx, cy = (w - 1) * 0.5, (h - 1) * 0.5
        r_max = min(w, h) * 0.5
        for dy in range(h):
            for dx in range(w):
                d = math.hypot(dx - cx, dy - cy)
                if d >= r_max - 1.0:
                    atlas.set_px(x0 + dx, y0 + dy, CHASSIS_DARK)
                elif d >= r_max * 0.46:
                    atlas.set_px(x0 + dx, y0 + dy, GUNMETAL_LIGHT)
                elif d >= r_max * 0.24:
                    atlas.set_px(x0 + dx, y0 + dy, GUNMETAL_DARK)
                else:
                    atlas.set_px(x0 + dx, y0 + dy, STEEL_PISTON)
        if r_max >= 2.8:
            br = r_max * 0.58
            for k in range(5):
                ang = math.radians(k * 72.0)
                bx = int(round(cx + br * math.cos(ang)))
                by = int(round(cy + br * math.sin(ang)))
                if 0 <= bx < w and 0 <= by < h:
                    atlas.set_px(x0 + bx, y0 + by, (186, 194, 204, 255))
        _draw_outline(atlas, rect, min_dim=6)
    return paint


def energy_rail_glow(bright: bool = False):
    def paint(atlas: DualTextureAtlas, rect: Tuple[int, int, int, int]) -> None:
        x0, y0, w, h = rect
        for dy in range(h):
            for dx in range(w):
                is_mid = abs(dy - (h - 1) * 0.5) <= max(0.3, h * 0.22)
                if bright:
                    col = GLOW_CORE
                else:
                    col = GLOW_CORE if is_mid and h >= 3 else GLOW_CYAN_GREEN
                atlas.set_px(x0 + dx, y0 + dy, col, emissive=True)
    return paint


def gunmetal_ribbed(horizontal: bool = True):
    def paint(atlas: DualTextureAtlas, rect: Tuple[int, int, int, int]) -> None:
        x0, y0, w, h = rect
        atlas.fill_matte(rect, ARMOR_SLATE, noise=3, border_delta=0)
        for dy in range(1, max(1, h - 1)):
            for dx in range(1, max(1, w - 1)):
                idx = dy if horizontal else dx
                if idx % 4 == 0:
                    atlas.set_px(x0 + dx, y0 + dy, GUNMETAL_DARK)
                elif idx % 4 == 1:
                    atlas.set_px(x0 + dx, y0 + dy, shade(GUNMETAL, 8))
        _draw_outline(atlas, rect)
    return paint


def box_centered(
    model: GeoModelBuilder,
    bone: str,
    cx: float,
    y0: float,
    cz: float,
    w: float,
    h: float,
    l: float,
    painter,
    face_painters=None,
    pivot=None,
    rotation=None,
    inflate: float = 0.0,
) -> None:
    model.add_cube(
        bone,
        origin=[cx - w * 0.5, y0, cz - l * 0.5],
        size=[w, h, l],
        painter=painter,
        face_painters=face_painters,
        pivot=pivot,
        rotation=rotation,
        inflate=inflate,
    )


# -----------------------------------------------------------------------------
# 1. Central Hull & Belly Anchor
# -----------------------------------------------------------------------------
def build_hull(model: GeoModelBuilder) -> None:
    # Widened heavy lower armored tub (X in [-23.2, +23.2], hugs track pod inner walls tightly)
    box_centered(model, "hull_armor", 0.0, 9.5, 0.0, 46.4, 12.0, 98.0, matte(ARMOR_SLATE, rivets=True))
    # Deep belly skid plate
    box_centered(model, "hull_armor", 0.0, 8.5, 2.0, 39.0, 2.2, 84.0, matte(CHASSIS_DARK))

    # Widened front nose block & lower glacis (Z=-51..-36, Y=10..19)
    box_centered(model, "hull_armor", 0.0, 10.2, -45.5, 44.6, 9.0, 13.0, camo_olive_framed(border_w=2))
    box_centered(model, "hull_armor", 0.0, 11.2, -51.2, 41.6, 6.8, 4.2, matte(OLIVE_DARK),
                 pivot=[0.0, 14.5, -50.0], rotation=[-22.0, 0.0, 0.0])

    # Widened stepped internal core fill strictly BELOW the 29° sloped glacis (no gap beside front pods)
    box_centered(model, "hull_armor", 0.0, 13.5, -34.0, 44.0, 8.0, 15.0, matte(OLIVE_DARK))
    box_centered(model, "hull_armor", 0.0, 14.0, -21.0, 45.2, 14.5, 16.5, matte(OLIVE_DARK))
    box_centered(model, "hull_armor", 0.0, 17.5, 0.0, 46.4, 16.0, 36.0, camo(rivets=True))

    # Iconic main sloped upper glacis plate (widened to 43.2 px to flush-meet front track pods)
    # rx_json = +29 tilts forward (-Z) DOWN and rear (+Z) UP in GeckoLib 4.
    glacis_piv = [0.0, 24.8, -36.2]
    box_centered(
        model, "hull_armor", 0.0, 22.8, -36.2, 43.2, 4.2, 28.5,
        matte(OLIVE_DARK),
        face_painters={"up": emerald_glacis_plate(), "north": matte(OLIVE_MAIN)},
        pivot=glacis_piv,
        rotation=[29.0, 0.0, 0.0],
    )
    # Raised heavy outer cheek ribs framing the sloped glacis
    for sx in (-1.0, 1.0):
        box_centered(
            model, "hull_armor", sx * 21.0, 24.0, -36.2, 3.8, 3.6, 29.8,
            matte(OLIVE_MAIN, rivets=True),
            pivot=glacis_piv,
            rotation=[29.0, 0.0, 0.0],
        )
        # Iconic gunmetal vertical armored bumper straps wrapping nose -> lower glacis edge
        box_centered(model, "hull_armor", sx * 12.6, 10.2, -52.0, 3.4, 9.2, 2.4, matte(GUNMETAL_LIGHT))
        box_centered(model, "hull_armor", sx * 12.6, 17.8, -48.6, 3.6, 2.4, 7.4, matte(GUNMETAL),
                     pivot=[sx * 12.6, 18.4, -50.2], rotation=[29.0, 0.0, 0.0])
        # Tow shackle block on chin
        box_centered(model, "hull_armor", sx * 12.6, 11.0, -53.4, 2.6, 2.8, 2.0, matte(STEEL_PISTON))

    # Horizontal seam strip dividing lower & upper glacis (just below the emerald diamond)
    box_centered(
        model, "hull_armor", 0.0, 26.2, -46.8, 42.6, 1.6, 2.2,
        matte(OLIVE_LIGHT),
        pivot=glacis_piv,
        rotation=[29.0, 0.0, 0.0],
    )

    # Raised driver's periscope hood & flanking sloped louvered intake vents (clearly above glacis top!)
    box_centered(model, "hull_armor", 0.0, 30.0, -14.0, 44.0, 6.8, 19.5, matte(OLIVE_MAIN, rivets=True))
    box_centered(model, "hull_armor", 0.0, 31.2, -20.8, 18.4, 6.2, 9.4, matte(OLIVE_DARK))
    box_centered(model, "hull_armor", 0.0, 36.8, -20.2, 20.4, 2.2, 11.2, camo_olive_framed(border_w=1))
    # Glowing cyan-green driver's wide periscope slit (100% unobstructed)
    box_centered(
        model, "hull_armor", 0.0, 33.4, -25.4, 14.8, 3.0, 1.8,
        matte(GUNMETAL_DARK),
        face_painters={"north": optic_lens(GLOW_CYAN_GREEN)},
    )
    # Dual flanking recessed intake louvers on upper glacis brow (100% unobstructed)
    for sx in (-1.0, 1.0):
        box_centered(
            model, "hull_armor", sx * 15.2, 33.6, -20.8, 9.2, 2.4, 10.8,
            matte(GUNMETAL_DARK),
            face_painters={"up": louver_grille(horizontal=True)},
            pivot=[sx * 15.2, 34.2, -20.8],
            rotation=[22.0, 0.0, 0.0],
        )
        # Forward heavy side shoulder armor cheek bridging to front track pod
        box_centered(model, "hull_armor", sx * 21.2, 21.5, -21.0, 5.2, 11.5, 13.0, camo(rivets=True))
        # Front marker lamp (outboard of the vertical bumper strap)
        box_centered(
            model, "hull_armor", sx * 18.4, 14.2, -52.0, 2.8, 2.2, 1.4,
            matte(GUNMETAL_DARK),
            face_painters={"north": matte(GLOW_AMBER, noise=0, emissive=True)},
        )

    # Heavy broad mid-hull armored waist & recessed mechanical docking bays for built-in flipping legs
    box_centered(model, "hull_armor", 0.0, 10.5, 0.0, 46.4, 24.0, 24.0, gunmetal_ribbed(horizontal=True))
    for is_left in (True, False):
        sx = 1.0 if is_left else -1.0
        sfx = "l" if is_left else "r"
        outer_face = "east" if is_left else "west"
        slide_bone = f"side_leg_slide_{sfx}"
        flip_bone = f"side_leg_flip_{sfx}"
        jack_bone = f"side_leg_jack_{sfx}"
        pad_bone = f"side_leg_pad_{sfx}"

        # Recessed mechanical docking bay on hull side (exposed during flip; flipped leg docks flush against X=±23.2!)
        box_centered(model, "hull_armor", sx * 21.8, 11.0, 0.0, 3.6, 21.5, 22.4, matte(GUNMETAL_DARK, rivets=True))
        box_centered(model, "hull_armor", sx * 20.5, 30.8, 0.0, 4.4, 4.6, 22.0, matte(GUNMETAL, rivets=True))
        # Twin glowing cyan/amber hydraulic lock beacons inside recessed docking bay
        box_centered(
            model, "hull_armor", sx * 23.4, 26.8, -7.8, 1.0, 3.2, 2.2,
            matte(GUNMETAL_DARK), face_painters={outer_face: matte(GLOW_CYAN_GREEN, noise=0, emissive=True)},
        )
        box_centered(
            model, "hull_armor", sx * 23.4, 26.8, 7.8, 1.0, 3.2, 2.2,
            matte(GUNMETAL_DARK), face_painters={outer_face: matte(GLOW_AMBER, noise=0, emissive=True)},
        )
        # Guide rail housing collar & lower armored docking sill on hull
        box_centered(model, "hull_armor", sx * 23.2, 19.0, 0.0, 2.4, 7.2, 14.0, matte(ARMOR_SLATE, rivets=True))
        box_centered(model, "hull_armor", sx * 22.4, 9.5, 0.0, 4.0, 3.6, 26.0, matte(GUNMETAL_DARK))
        # Heavy forward/rear transition fillets framing the Z∈[-11.4, +11.4] docking pocket cleanly
        box_centered(model, "hull_armor", sx * 22.2, 12.0, -15.8, 7.6, 21.0, 8.4, camo_olive_framed(border_w=1))
        box_centered(model, "hull_armor", sx * 22.2, 12.0, 15.8, 7.6, 21.0, 8.4, camo_olive_framed(border_w=1))

        # 1. Telescoping Outrigger Slide Girder & Outer Hinge Axle (side_leg_slide_l/r)
        # Extends +16.0 px to clear hull during 282° flip, then retracts back to +3.8 px completely hidden inside hull & leg!
        box_centered(model, slide_bone, sx * 24.5, 19.6, 0.0, 20.6, 5.2, 10.2, matte(ARMOR_SLATE, rivets=True))
        for pz in (-6.6, 6.6):
            box_centered(model, slide_bone, sx * 24.5, 20.9, pz, 20.2, 2.6, 2.4, matte(STEEL_PISTON))
        # Compact outer hinge axle drum (sits strictly inside leg body when retracted flush!)
        box_centered(model, slide_bone, sx * SIDE_LEG_PIVOT_X, SIDE_LEG_PIVOT_Y - 2.6, 0.0, 4.0, 5.2, 21.4, matte(GUNMETAL_DARK, rivets=True))
        box_centered(model, slide_bone, sx * SIDE_LEG_PIVOT_X, SIDE_LEG_PIVOT_Y - 1.8, 0.0, 4.6, 3.6, 22.6, matte(STEEL_PISTON))

        # 2. Built-In Mid-Hull Side Sponson -> 282° Flipping Armored Stabilizer Leg (side_leg_flip_l/r)
        # Identical silhouette to classic Tank Mode at 0°!
        box_centered(model, flip_bone, sx * 28.5, 11.5, 0.0, 12.0, 20.5, 22.0, camo_olive_framed(border_w=2))
        box_centered(model, flip_bone, sx * 34.2, 13.0, 0.0, 3.6, 15.0, 16.0, matte(ARMOR_SLATE, rivets=True))
        box_centered(model, flip_bone, sx * 28.5, 30.8, 0.0, 12.0, 4.6, 22.0, matte(GUNMETAL, rivets=True))
        # Lower armored collar & hazard nose trim (becomes outer sloped nose of flipped leg!)
        box_centered(
            model, flip_bone, sx * 28.5, 10.6, 0.0, 11.6, 2.0, 20.8,
            matte(GUNMETAL_DARK, rivets=True),
            face_painters={"down": hazard(stripe_w=2)},
        )
        # Glowing cyan/amber hydraulic pressure lock indicators on front & rear cheeks of leg
        for sz, fkey in ((-11.1, "north"), (11.1, "south")):
            box_centered(
                model, flip_bone, sx * 28.5, 13.0, sz, 5.2, 2.4, 1.0,
                matte(GUNMETAL_DARK), face_painters={fkey: matte(GLOW_CYAN_GREEN, noise=0, emissive=True)},
            )
            box_centered(
                model, flip_bone, sx * 28.5, 16.0, sz, 3.8, 1.8, 1.0,
                matte(GUNMETAL_DARK), face_painters={fkey: matte(GLOW_AMBER, noise=0, emissive=True)},
            )
        # Recessed underside hydraulic sleeve on inner face (tucked flush against hull at 0°)
        box_centered(model, flip_bone, sx * 23.2, 12.5, 0.0, 2.0, 17.5, 18.0, matte(GUNMETAL_DARK, rivets=True))

        # 3. Telescoping Outer Hydraulic Jack Shaft (side_leg_jack_l/r; stowed inside sponson at 0°)
        box_centered(model, jack_bone, sx * 27.8, 14.2, 0.0, 7.6, 11.0, 13.6, matte(GUNMETAL, rivets=True))
        for pz in (-4.4, 4.4):
            box_centered(model, jack_bone, sx * 27.6, 13.4, pz, 4.2, 12.2, 3.8, matte(STEEL_PISTON))

        # 4. Articulated 4-Claw Hazard Ground Anchor Footpad (side_leg_pad_l/r; counter-levels flat to Y=0.00 px!)
        box_centered(
            model, pad_bone, sx * 23.8, 11.8, 0.0, 2.8, 14.8, 19.6,
            matte(ARMOR_SLATE, rivets=True),
            face_painters={
                "north": hazard(stripe_w=2),
                "south": hazard(stripe_w=2),
                "down": hazard(stripe_w=2),
                "up": hazard(stripe_w=2),
            },
        )
        for cy_off in (-6.0, 6.0):
            for cz_off in (-7.4, 7.4):
                box_centered(model, pad_bone, sx * 24.4, 19.2 + cy_off - 2.0, cz_off, 4.0, 4.2, 4.6, matte(GUNMETAL_DARK))
        box_centered(model, pad_bone, sx * 25.6, 15.0, 0.0, 3.4, 8.4, 11.0, matte(GUNMETAL, rivets=True))

    # Massive armored hydraulic sponson sockets at Z = ±44.4 (tall & wide, zero daylight gap to pods!)
    for sx in (-1.0, 1.0):
        for is_f, sz_pos in ((True, FRONT_POD_CZ), (False, REAR_POD_CZ)):
            sock_x = 19.6 if is_f else 20.2
            lip_x = 22.8 if is_f else 23.8
            box_centered(model, "hull_armor", sx * sock_x, 9.0, sz_pos, 10.5, 16.5, 28.0, matte(GUNMETAL_DARK, rivets=True))
            box_centered(model, "hull_armor", sx * lip_x, 9.5, sz_pos, 3.0, 15.5, 25.0, matte(ARMOR_SLATE, rivets=True))
            # Top beveled olive armor cap over socket (bridges visually to track pod shoulder)
            box_centered(model, "hull_armor", sx * (sock_x + 0.8), 24.0, sz_pos - (6.0 if is_f else -6.0), 8.2, 3.0, 18.0, camo_olive_framed(border_w=1))

    # Upper hull turret deck & octagonal-stepped turret ring collar (centered at Z=4)
    box_centered(model, "hull_armor", 0.0, 32.5, 4.0, 44.5, 5.5, 34.0, camo_olive_framed(border_w=2))
    box_centered(model, "hull_armor", 0.0, 37.5, 4.0, 36.0, 2.2, 36.0, matte(GUNMETAL_DARK))
    box_centered(model, "hull_armor", 0.0, 39.2, 4.0, 31.5, 2.4, 31.5, gunmetal_ribbed(horizontal=False))
    # Corner chamfer blocks on turret ring
    for sx in (-1.0, 1.0):
        for sz in (-1.0, 1.0):
            box_centered(model, "hull_armor", sx * 13.8, 38.0, 4.0 + sz * 13.8, 6.2, 3.2, 6.2,
                         matte(ARMOR_SLATE), pivot=[sx * 13.8, 39.0, 4.0 + sz * 13.8], rotation=[0.0, 45.0, 0.0])

    # Widened rear engine power-pack deck (Z=+18..+54, X in [-23.8, +23.8], flush with rear pods)
    box_centered(model, "hull_armor", 0.0, 15.0, 34.5, 47.4, 17.5, 35.0, camo_olive_framed(border_w=2))
    box_centered(model, "hull_armor", 0.0, 31.5, 34.0, 42.0, 4.0, 31.0, matte(OLIVE_MAIN, rivets=True))
    # Twin horizontal top radiator louver decks
    for sx in (-1.0, 1.0):
        box_centered(
            model, "hull_armor", sx * 11.2, 34.8, 35.0, 15.0, 1.8, 22.5,
            matte(GUNMETAL_DARK),
            face_painters={"up": louver_grille(horizontal=True)},
        )
        # Heavy longitudinal spine rib
        box_centered(model, "hull_armor", sx * 20.2, 32.0, 34.0, 3.2, 3.8, 30.0, matte(GUNMETAL))
    # Rear spine ridge
    box_centered(model, "hull_armor", 0.0, 34.8, 34.0, 4.8, 2.2, 26.5, matte(ARMOR_SLATE, rivets=True))
    # Angled rear exhaust bulkhead (Z=+49..+56)
    box_centered(model, "hull_armor", 0.0, 12.0, 51.0, 45.6, 18.0, 7.2, matte(OLIVE_DARK, rivets=True),
                 pivot=[0.0, 21.0, 51.0], rotation=[12.0, 0.0, 0.0])
    box_centered(
        model, "hull_armor", 0.0, 15.0, 54.0, 24.0, 12.0, 2.2,
        matte(GUNMETAL_DARK),
        face_painters={"south": vented_metal()},
        pivot=[0.0, 21.0, 51.0],
        rotation=[12.0, 0.0, 0.0],
    )
    for sx in (-1.0, 1.0):
        # Twin armored vertical exhaust stacks on rear corners
        box_centered(model, "hull_armor", sx * 15.2, 21.0, 53.0, 4.6, 11.5, 4.8, matte(GUNMETAL_DARK))
        box_centered(model, "hull_armor", sx * 15.2, 31.8, 53.5, 5.2, 2.4, 5.4, matte(GUNMETAL),
                     face_painters={"south": matte(BORE_BLACK, noise=1)})
        # Rear subtle tail/brake lamp + tow hook
        box_centered(
            model, "hull_armor", sx * 14.5, 16.5, 54.8, 3.2, 2.0, 1.2,
            matte(GUNMETAL_DARK),
            face_painters={"south": matte(GLOW_TAIL, noise=0, emissive=True)},
        )
        box_centered(model, "hull_armor", sx * 11.0, 11.8, 54.2, 2.8, 3.0, 2.4, matte(STEEL_PISTON))

    # Belly hydraulic anchor housing (Z=-44, beneath front nose just like mbt_siege_mode.jpg)
    box_centered(model, "belly_anchor_housing", 0.0, 9.6, -45.5, 18.0, 4.8, 12.0, matte(GUNMETAL_DARK, rivets=True))
    box_centered(model, "belly_anchor_housing", 0.0, 9.0, -45.5, 12.0, 3.0, 9.0, matte(ARMOR_SLATE))

    # Belly anchor pad + telescoping piston rod (bottom rests at Y=11.5 -> drops -3.0 - 8.5 = -11.5 -> Y=0.0 EXACT!)
    # Rod top at Y=19.0 stays strictly below the sloped glacis at Z=-45.5, and at Siege Y=7.5 stays seated in housing (Y=6.0..11.4).
    box_centered(model, "belly_anchor_pad", 0.0, 11.5, -45.5, 18.0, 2.6, 11.0, matte(ARMOR_SLATE, rivets=True))
    box_centered(model, "belly_anchor_pad", 0.0, 11.5, -45.5, 10.0, 2.8, 15.0, matte(GUNMETAL_DARK))
    for sx in (-1.0, 1.0):
        box_centered(model, "belly_anchor_pad", sx * 6.2, 13.4, -45.5, 3.8, 3.0, 5.6, matte(GUNMETAL))
    box_centered(model, "belly_anchor_pad", 0.0, 13.4, -45.5, 6.0, 5.6, 5.6, matte(STEEL_PISTON))
    box_centered(model, "belly_anchor_pad", 0.0, 14.4, -45.5, 7.6, 2.4, 7.0, matte(GUNMETAL_DARK))


# -----------------------------------------------------------------------------
# 2. Four Independent Split Track Pods (with Rolling Wheels & Alternating Treads)
# -----------------------------------------------------------------------------
def build_track_pod(model: GeoModelBuilder, tag: str, is_left: bool, is_front: bool) -> None:
    sx = 1.0 if is_left else -1.0
    sz = -1.0 if is_front else 1.0
    pw = FRONT_POD_W if is_front else REAR_POD_W
    pl = FRONT_POD_L if is_front else REAR_POD_L
    cx = sx * (FRONT_POD_CX if is_front else REAR_POD_CX)
    cz = FRONT_POD_CZ if is_front else REAR_POD_CZ

    arm_bone = f"track_{tag}_arm"
    yaw_bone = f"track_{tag}_yaw"
    pod_bone = f"track_{tag}_pod"
    inner_x = cx - sx * (pw * 0.5)
    outer_x = cx + sx * (pw * 0.5)

    # 1. Massive Armored Box-Girder Sponson Arm (replaces skinny axle; deeply seated in widened hull)
    beam_x0 = sx * 10.0
    beam_x1 = inner_x + sx * 3.0
    bx_mid = (beam_x0 + beam_x1) * 0.5
    bx_len = abs(beam_x1 - beam_x0)
    # Primary heavy box-girder armored bridge (Z=22 px wide, Y=8.6..21.2 -> solid tank-grade structure!)
    box_centered(model, arm_bone, bx_mid, 8.6, cz, bx_len, 12.6, 21.5, matte(ARMOR_SLATE, rivets=True))
    # Olive-camo top armored shroud plate over the suspension arm
    box_centered(model, arm_bone, bx_mid, 19.8, cz, bx_len - 1.5, 3.0, 19.5, camo_olive_framed(border_w=1))
    # Upper & lower dark gunmetal structural flanges
    box_centered(model, arm_bone, bx_mid, 7.8, cz, bx_len - 1.0, 2.2, 23.5, matte(GUNMETAL_DARK, rivets=True))
    # Twin heavy flanking hydraulic piston rams (visible on front & rear faces when telescoping out in Siege Mode)
    for pz_off in (-9.6, 9.6):
        box_centered(model, arm_bone, bx_mid, 12.8, cz + pz_off, bx_len, 3.8, 3.8, matte(STEEL_PISTON))
        box_centered(model, arm_bone, inner_x - sx * 2.4, 12.0, cz + pz_off, 5.6, 5.4, 5.2, matte(GUNMETAL_DARK, rivets=True))
    # Heavy armored clevis collar bridging directly into pod inner wall
    box_centered(model, arm_bone, inner_x - sx * 1.8, 8.2, cz, 8.4, 14.2, 24.0, matte(GUNMETAL, rivets=True))
    box_centered(model, arm_bone, cx - sx * (pw * 0.25), 9.0, cz, pw * 0.58, 11.0, 18.0, matte(ARMOR_SLATE))

    # 2. Heavy Yaw Turret-Knuckle & Armored Inner Sliding Guide Rail (solid industrial joint)
    box_centered(model, yaw_bone, inner_x + sx * 1.2, 8.0, cz, 7.2, 14.5, 24.5, matte(GUNMETAL, rivets=True))
    box_centered(model, yaw_bone, inner_x + sx * 2.4, 9.6, cz, 4.8, 10.0, 34.0, matte(GUNMETAL_DARK))

    # 3. Main Track Pod Assembly (ground contact at Y = 0.0)
    belt_w = pw - 5.2
    belt_cx = cx - sx * 0.4  # slightly inward so outer armored skirt overhangs cleanly
    half_l = pl * 0.5        # 26.0 px

    # Continuous solid inner dark track body / core frame (hides gaps between wheels)
    box_centered(model, pod_bone, belt_cx, 3.4, cz, belt_w - 2.0, 11.5, pl - 12.0, matte(CHASSIS_DARK))
    # Bottom flat track belt band (Y = 1.0..3.0; cleats extend 0.0..1.3 below it -> exact Y=0.0!)
    box_centered(model, pod_bone, belt_cx, 1.0, cz, belt_w, 2.2, pl - 14.0, tread_belt())
    # Top return belt band (under fender)
    box_centered(model, pod_bone, belt_cx, 14.0, cz, belt_w, 2.2, pl - 10.0, tread_belt())

    # Outer front/back angled climbing belt ramps wrapping UP around the raised front & rear sprockets!
    # In GeckoLib 4: rx_json = -38 tilts forward (-Z) UP; rx_json = +38 tilts rear (+Z) UP.
    for end_sign, slope_deg in ((-1.0, -38.0), (1.0, 38.0)):
        z_off = end_sign * (half_l - 4.4)
        box_centered(
            model, pod_bone, belt_cx, 4.1, cz + z_off, belt_w, 2.2, 10.4,
            tread_belt(),
            pivot=[belt_cx, 5.2, cz + z_off],
            rotation=[slope_deg, 0.0, 0.0],
        )

    # Raised armored shoulder fender cowl (extends slightly inward to armor-lock with widened hull sponson)
    shoulder_z = cz - sz * 11.5
    shoulder_h = 26.0 if is_front else 27.5
    box_centered(model, pod_bone, cx - sx * 1.1, 14.5, shoulder_z, pw + 0.4, shoulder_h - 14.5, 26.0, camo_olive_framed(border_w=2))
    # Top armored deck hatch/trim on shoulder
    box_centered(model, pod_bone, cx - sx * 0.8, shoulder_h - 1.2, shoulder_z, pw - 3.6, 2.0, 20.0, matte(OLIVE_MAIN, rivets=True))

    # Sloped main armored fender hood descending from shoulder toward outer tip (matches concept art silhouette!)
    hood_z = cz + sz * 9.0
    hood_rx = -sz * 24.0  # front pod (sz=-1): rx=+24 -> front (-Z) slopes DOWN; rear pod (sz=+1): rx=-24 -> rear (+Z) slopes DOWN
    box_centered(
        model, pod_bone, cx - sx * 0.5, 15.8, hood_z, pw - 1.6, 5.4, 26.2,
        matte(OLIVE_DARK),
        face_painters={"up": camo_olive_framed(border_w=2)},
        pivot=[cx - sx * 0.5, 18.5, hood_z],
        rotation=[hood_rx, 0.0, 0.0],
    )
    # Recessed dark inspection plate strip on outer fender slope
    box_centered(
        model, pod_bone, cx - sx * 0.5, 20.5, hood_z + sz * 1.8, pw - 8.2, 1.4, 13.5,
        matte(OLIVE_MAIN, rivets=True),
        pivot=[cx - sx * 0.5, 18.5, hood_z],
        rotation=[hood_rx, 0.0, 0.0],
    )
    # Fill beneath sloped hood so side view has solid gunmetal fender bulkhead
    box_centered(model, pod_bone, cx - sx * 0.5, 11.5, cz + sz * 5.8, pw - 3.2, 7.5, 23.0, matte(ARMOR_SLATE))

    # Outer mudguard prow with bold yellow-black diagonal hazard stripes (flush at ±26.0 px!)
    prow_z = cz + sz * (half_l - 3.1)
    box_centered(
        model, pod_bone, cx - sx * 0.5, 9.6, prow_z, pw - 1.4, 4.2, 4.2,
        matte(OLIVE_DARK),
        face_painters={
            "north" if is_front else "south": hazard(stripe_w=2, flip=not is_left),
            "up": hazard(stripe_w=2, flip=not is_left),
        },
        pivot=[cx - sx * 0.5, 11.7, prow_z],
        rotation=[-sz * 34.0, 0.0, 0.0],
    )
    # Inner-end armored bumper plate (facing mid-hull waist, flush inside ±26.0 px)
    tail_z = cz - sz * (half_l - 2.6)
    box_centered(model, pod_bone, cx - sx * 0.5, 9.8, tail_z, pw - 1.6, 7.0, 5.0, matte(OLIVE_DARK, rivets=True))

    # Chunky outer armored side skirt (flush at outer_x so Tank W = 96.0 px exact; bottom Y=9.2 shows spinning roadwheels!)
    skirt_x = outer_x - sx * 1.9
    box_centered(model, pod_bone, skirt_x, 9.2, cz - sz * 1.5, 2.4, 8.2, pl - 11.0, camo_olive_framed(border_w=1))
    # Prominent rectangular spaced-armor reactive plate on outer side skirt (outer face exact at outer_x!)
    box_centered(
        model, pod_bone, outer_x - sx * 0.9, 7.2, cz - sz * 9.5, 1.8, 12.6, 17.5,
        camo_olive_framed(border_w=1),
    )
    # Iconic diagonal dark-gunmetal hydraulic strut bracing the sloped fender nose (flush at outer_x!)
    strut_z = cz + sz * 7.2
    box_centered(
        model, pod_bone, outer_x - sx * 1.5, 13.0, strut_z, 2.8, 4.0, 22.8,
        matte(GUNMETAL_LIGHT, rivets=True),
        pivot=[outer_x - sx * 1.5, 14.8, strut_z],
        rotation=[-sz * 25.0, 0.0, 0.0],
    )
    # Inner side skirt & recessed dovetail rail housing (mates with track_*_yaw)
    box_centered(model, pod_bone, inner_x + sx * 1.2, 8.4, cz, 2.6, 8.8, pl - 12.0, matte(ARMOR_SLATE, rivets=True))
    box_centered(model, pod_bone, inner_x + sx * 0.4, 15.8, cz, 2.2, 2.4, 34.0, matte(GUNMETAL_DARK))
    box_centered(model, pod_bone, inner_x + sx * 0.4, 9.4, cz, 2.2, 2.0, 34.0, matte(GUNMETAL_DARK))

    # 4. Rotating Roadwheels & Drive Sprockets (children of pod_bone, rotate around X to roll)
    wheel_w = belt_w - 1.2
    wheel_faces = {"east": roadwheel_face(), "west": roadwheel_face()}
    wheel_specs = [
        (f"track_{tag}_sprocket_f", 9.6, cz - half_l + 6.6, 7.6),
        (f"track_{tag}_wheel_1",    6.2, cz - 11.5,         6.8),
        (f"track_{tag}_wheel_2",    6.2, cz,                6.8),
        (f"track_{tag}_wheel_3",    6.2, cz + 11.5,         6.8),
        (f"track_{tag}_sprocket_r", 9.6, cz + half_l - 6.6, 7.6),
    ]
    for wname, wy, wz, diam in wheel_specs:
        # Outer slightly protruding wheel ring + hub cap
        box_centered(model, wname, belt_cx, wy - diam * 0.5, wz, wheel_w, diam, diam,
                     matte(CHASSIS_DARK), face_painters=wheel_faces)
        # Octagonal rotated inner drum overlay (gives crisp blocky wheel silhouette when spinning!)
        in_d = diam * 0.78
        box_centered(model, wname, belt_cx, wy - in_d * 0.5, wz, wheel_w + 0.6, in_d, in_d,
                     matte(GUNMETAL_DARK), face_painters=wheel_faces,
                     pivot=[belt_cx, wy, wz], rotation=[45.0, 0.0, 0.0])
        # Center axle cap protruding slightly to outer & inner side
        box_centered(model, wname, belt_cx, wy - 1.4, wz, wheel_w + 1.8, 2.8, 2.8, matte(GUNMETAL_LIGHT))

    # 5. Alternating Interleaved Tread Cleat Bones (tread_a = even, tread_b = odd)
    # Bottom run: Z from cz - 18.0 to cz + 18.0, 15 cleats spaced 2.5 px apart (cleat len = 2.0 px)
    tread_a = f"track_{tag}_tread_a"
    tread_b = f"track_{tag}_tread_b"
    cleat_w = belt_w + 0.6
    for i in range(15):
        z_pos = cz - 17.5 + i * 2.5
        target = tread_a if (i % 2 == 0) else tread_b
        col = GUNMETAL if (i % 2 == 0) else shade(GUNMETAL, -10)
        box_centered(model, target, belt_cx, 0.0, z_pos, cleat_w, 1.3, 1.9, tread_cleat(col))

    # Front & rear climbing ramp cleats (3 cleats per ramp, hugging the outer underside wrapping UP to sprockets!)
    # Ramp runs from (z_base, y_base) = (end_sign*(half_l-8.2), 1.4) outward/upward at 38 deg.
    for end_idx, end_sign in enumerate((-1.0, 1.0)):
        slope_deg = -38.0 if end_sign < 0 else 38.0
        rad = math.radians(38.0)
        for j in range(3):
            dist = 1.6 + j * 2.8
            z_pos = cz + end_sign * (half_l - 7.8 + dist * math.cos(rad))
            y_pos = 1.4 + dist * math.sin(rad)
            target = tread_a if ((j + end_idx) % 2 == 0) else tread_b
            col = GUNMETAL if ((j + end_idx) % 2 == 0) else shade(GUNMETAL, -10)
            box_centered(
                model, target, belt_cx, y_pos - 0.6, z_pos, cleat_w, 1.2, 1.8,
                tread_cleat(col),
                pivot=[belt_cx, y_pos, z_pos],
                rotation=[slope_deg, 0.0, 0.0],
            )


# -----------------------------------------------------------------------------
# 3. Turret, Bustle Counterweights, Commander Sight, Antennas, Twin & Siege Guns
# -----------------------------------------------------------------------------
def build_turret(model: GeoModelBuilder) -> None:
    # Telescoping hydraulic elevator neck drum (extends down to Y=34.5 so lifting +4.5 px NEVER floats off the turret ring!)
    box_centered(model, "turret_lift", 0.0, 34.5, 4.0, 26.0, 8.0, 26.0, gunmetal_ribbed(horizontal=False))
    box_centered(model, "turret_lift", 0.0, 35.5, 4.0, 28.0, 2.2, 28.0, matte(GUNMETAL_DARK))
    for sx in (-1.0, 1.0):
        for sz in (-1.0, 1.0):
            box_centered(model, "turret_lift", sx * 10.8, 34.8, 4.0 + sz * 10.8, 3.6, 7.6, 3.6, matte(STEEL_PISTON))

    # Main low-profile heavy square turret core (Z=-19..+26, Y=41.5..61.5, W=40 px)
    box_centered(model, "turret_body", 0.0, 41.5, 4.0, 38.0, 19.0, 42.0, camo_olive_framed(border_w=2))
    # Wide chamfered armored roof plate (Y=59.2..61.6)
    box_centered(model, "turret_body", 0.0, 59.2, 4.0, 35.0, 2.4, 39.0, matte(OLIVE_MAIN, rivets=True))
    # Front heavy gun mantlet surround mask (Z=-19.5..-16.5) with dark recessed cannon bay
    box_centered(model, "turret_body", 0.0, 42.5, -18.0, 34.0, 16.5, 3.8, matte(OLIVE_MAIN, rivets=True))
    box_centered(model, "turret_body", 0.0, 45.0, -19.2, 23.0, 11.2, 2.6, matte(CHASSIS_DARK))
    # Armored brow lip above mantlet
    box_centered(model, "turret_body", 0.0, 57.5, -19.0, 30.0, 3.0, 4.2, matte(OLIVE_LIGHT, rivets=True))
    # Sloped outer turret cheek armor plates (left +X & right -X, concept art angular silhouette!)
    for sx in (-1.0, 1.0):
        box_centered(
            model, "turret_body", sx * 20.5, 42.8, 0.0, 5.2, 16.2, 28.0,
            camo_olive_framed(border_w=1),
            pivot=[sx * 20.5, 50.8, 0.0],
            rotation=[0.0, 0.0, -sx * 12.0],
        )
        # Beveled front cheek wedge
        box_centered(
            model, "turret_body", sx * 16.2, 43.2, -14.8, 8.5, 15.0, 8.5,
            camo_olive_framed(border_w=1),
            pivot=[sx * 16.2, 50.5, -14.8],
            rotation=[0.0, sx * 28.0, 0.0],
        )
        # Rear-side turret cheek skirt
        box_centered(model, "turret_body", sx * 19.6, 43.0, 18.0, 4.0, 15.5, 14.0, matte(OLIVE_DARK, rivets=True))
        # Side dark-gunmetal grab rail / stowage bar
        box_centered(model, "turret_body", sx * 22.8, 54.0, 15.0, 1.2, 1.2, 10.0, matte(GUNMETAL_DARK))

    # Roof hatch (left side +X, opposite the right-side commander sight)
    box_centered(model, "turret_body", 8.5, 61.2, -1.0, 11.5, 1.6, 11.5, matte(OLIVE_DARK, rivets=True))
    # Small glowing cyan-green IFF/status strips on turret roof (concept art detail!)
    box_centered(model, "turret_body", 8.5, 62.6, -2.5, 4.2, 0.9, 2.0,
                 matte(GUNMETAL_DARK), face_painters={"up": matte(GLOW_CYAN_GREEN, noise=0, emissive=True)})
    box_centered(model, "turret_body", -14.5, 61.6, -9.0, 2.8, 1.2, 2.6,
                 matte(GUNMETAL_DARK), face_painters={"north": matte(GLOW_CYAN_GREEN, noise=0, emissive=True)})
    # Central armored ammo/blowout hatch lid
    box_centered(model, "turret_body", -2.0, 61.4, 14.0, 16.0, 1.6, 12.0, matte(ARMOR_SLATE, rivets=True))

    # Warm khaki-brown canvas stowage packs (left cheek +X and rear-right roof, matching mbt_tank_mode.jpg!)
    box_centered(
        model, "turret_body", 23.6, 48.0, 12.0, 4.2, 8.2, 13.0,
        matte(PACK_TAN),
        face_painters={"east": stowage_pack(), "up": matte(PACK_DARK)},
    )
    box_centered(
        model, "turret_body", -5.5, 62.8, 16.5, 13.0, 4.0, 8.5,
        matte(PACK_TAN),
        face_painters={"north": stowage_pack(), "south": stowage_pack(), "up": matte(PACK_DARK)},
    )
    # Recessed armored rear-bustle socket spine (visible when bustles slide back)
    box_centered(model, "turret_body", 0.0, 43.0, 24.5, 8.0, 15.5, 8.0, matte(GUNMETAL_DARK, rivets=True))

    # Glowing orange radiator core revealed in Siege Mode (hidden inside closed bustles at deploy=0)
    box_centered(
        model, "turret_vent_core", 0.0, 44.0, 26.8, 30.0, 13.5, 4.4,
        matte(GUNMETAL_DARK),
        face_painters={
            "south": orange_vent_core(bright=False, vertical_bars=True),
            "up": orange_vent_core(bright=False, vertical_bars=False),
            "east": orange_vent_core(bright=False, vertical_bars=True),
            "west": orange_vent_core(bright=False, vertical_bars=True),
        },
    )
    # Bright pulse overlay (slightly inflated; default scale [0,0,0] in animation, Java pulses during overheat/fire)
    box_centered(
        model, "turret_vent_core_pulse", 0.0, 44.4, 27.2, 29.0, 12.7, 4.2,
        matte(GUNMETAL_DARK),
        face_painters={
            "south": orange_vent_core(bright=True, vertical_bars=True),
            "up": orange_vent_core(bright=True, vertical_bars=False),
            "east": orange_vent_core(bright=True, vertical_bars=True),
            "west": orange_vent_core(bright=True, vertical_bars=True),
        },
    )

    # Dual deployable rear bustle counterweights (closed non-glowing louvers in Tank Mode;
    # glowing orange_vent_core child bones pop open in Siege Mode when bustles slide back!)
    for is_left in (True, False):
        sx = 1.0 if is_left else -1.0
        sfx = "l" if is_left else "r"
        bname = f"rear_bustle_{sfx}"
        gname = f"rear_bustle_{sfx}_glow"
        bx = sx * 12.2
        bz = 26.5
        box_centered(model, bname, bx, 42.5, bz, 14.2, 16.5, 10.8, matte(ARMOR_SLATE, rivets=True))
        box_centered(model, bname, bx, 56.8, bz, 15.0, 2.8, 11.6, matte(OLIVE_DARK, rivets=True))
        box_centered(model, bname, bx, 41.8, bz, 15.0, 2.2, 11.6, matte(GUNMETAL_DARK))
        # Closed armored non-glowing louver shutters (visible in Tank Mode, no stray orange glow!)
        outer_face = "east" if is_left else "west"
        box_centered(
            model, bname, bx + sx * 6.8, 44.6, bz + 0.2, 1.2, 11.4, 8.2,
            matte(GUNMETAL_DARK),
            face_painters={outer_face: louver_grille(horizontal=False)},
        )
        box_centered(
            model, bname, bx, 44.6, bz + 5.1, 10.2, 11.4, 1.2,
            matte(GUNMETAL_DARK),
            face_painters={"south": louver_grille(horizontal=False)},
        )
        box_centered(
            model, bname, bx, 59.0, bz + 0.2, 9.8, 1.0, 7.2,
            matte(GUNMETAL_DARK),
            face_painters={"up": louver_grille(horizontal=False)},
        )
        # Heavy dual telescoping slide rails + armored plenum box (no thin floating pins in Siege Mode!)
        box_centered(model, bname, bx - sx * 2.2, 51.8, bz - 8.5, 5.2, 4.6, 14.5, matte(STEEL_PISTON))
        box_centered(model, bname, bx - sx * 2.2, 44.2, bz - 8.5, 5.2, 4.6, 14.5, matte(STEEL_PISTON))
        box_centered(model, bname, bx - sx * 1.8, 45.8, bz - 6.0, 8.6, 9.4, 8.5, matte(GUNMETAL_DARK, rivets=True))

        # Siege-only glowing orange radiator overlays (scale [0,0,0] in Tank Mode -> [1,1,1] in Siege Mode)
        box_centered(
            model, gname, bx + sx * 7.0, 44.5, bz + 0.2, 1.3, 11.6, 8.4,
            matte(GUNMETAL_DARK),
            face_painters={outer_face: orange_vent_core(bright=False, vertical_bars=True)},
        )
        box_centered(
            model, gname, bx, 44.5, bz + 5.3, 10.4, 11.6, 1.3,
            matte(GUNMETAL_DARK),
            face_painters={"south": orange_vent_core(bright=False, vertical_bars=True)},
        )
        box_centered(
            model, gname, bx, 59.2, bz + 0.2, 10.0, 1.2, 7.4,
            matte(GUNMETAL_DARK),
            face_painters={"up": orange_vent_core(bright=False, vertical_bars=True)},
        )

    # Commander's independent panoramic sight — RIGHT side (-X), matching ALL 3 concept images!
    # Top lands at Y = 61.5 + 8.9 = 70.4 px (4.40 blocks EXACT!)
    box_centered(model, "commander_sight_yaw", -9.5, 61.5, -5.0, 7.2, 1.8, 7.2, matte(GUNMETAL_DARK))
    box_centered(model, "commander_sight_yaw", -9.5, 63.0, -5.0, 9.2, 7.4, 8.8, matte(OLIVE_MAIN, rivets=True))
    box_centered(model, "commander_sight_yaw", -9.5, 68.8, -5.6, 9.8, 1.6, 10.0, matte(OLIVE_LIGHT))
    box_centered(
        model, "commander_sight_yaw", -9.5, 64.0, -9.2, 6.8, 4.8, 1.4,
        matte(GUNMETAL_DARK),
        face_painters={"north": optic_lens(GLOW_CYAN_GREEN)},
    )
    box_centered(model, "commander_sight_yaw", -14.2, 64.6, -5.0, 1.6, 3.6, 3.8, matte(GUNMETAL_DARK))

    # Single-side dual unequal whip antennas — LEFT-rear (+X, +Z), matching ALL 3 concept images!
    box_centered(model, "antenna_tall", 16.5, 61.2, 20.5, 3.4, 3.2, 3.4, matte(GUNMETAL_DARK))
    box_centered(model, "antenna_tall", 16.5, 64.2, 20.5, 1.6, 19.8, 1.6, matte(GUNMETAL, noise=1))
    box_centered(model, "antenna_short", 16.8, 61.2, 24.0, 2.4, 2.4, 2.4, matte(GUNMETAL_DARK))
    box_centered(model, "antenna_short", 16.8, 63.4, 24.0, 1.2, 11.6, 1.2, matte(GUNMETAL_DARK, noise=1))

    # Twin-linked Tank Mode cannons (slide sideways ±11.5 px & back +12.0 px in Siege Mode to flank siege cannon!)
    for is_left in (True, False):
        sx = 1.0 if is_left else -1.0
        sfx = "l" if is_left else "r"
        slide_bone = f"twin_gun_slide_{sfx}"
        barrel_bone = f"twin_barrel_{sfx}"
        gx = sx * 6.4
        # Armored gun cradle / trunnion block
        box_centered(model, slide_bone, gx, 46.2, -21.5, 7.2, 7.6, 11.0, matte(GUNMETAL_DARK, rivets=True))
        box_centered(model, slide_bone, gx, 46.8, -26.5, 6.4, 6.4, 5.0, matte(ARMOR_SLATE))
        # Inner horizontal guide rail recessed 0.7 px behind the Z=-20.5 dark mantlet face (zero z-fighting!)
        box_centered(model, slide_bone, gx - sx * 6.0, 48.2, -17.6, 12.0, 3.6, 3.8, matte(STEEL_PISTON))
        # Square armored recoiling barrel (muzzle at Z = -55.0 px -> crisp stubby-heavy twin barrels!)
        box_centered(model, barrel_bone, gx, 47.2, -37.0, 5.6, 5.6, 20.0, matte(GUNMETAL, rivets=True))
        # Barrel cooling jacket collar & thick squared muzzle shroud with crisp bright-grey muzzle rim
        box_centered(model, barrel_bone, gx, 46.6, -42.5, 6.6, 6.6, 4.2, matte(ARMOR_SLATE))
        box_centered(
            model, barrel_bone, gx, 46.2, -50.2, 7.4, 7.4, 10.6,
            matte(GUNMETAL_LIGHT if is_left else shade(GUNMETAL_LIGHT, -6), rivets=True),
            face_painters={
                "north": muzzle_face(STEEL_PISTON, GUNMETAL_DARK, rim_frac=0.25),
                "east": vented_metal(),
                "west": vented_metal(),
            },
        )

    # Two-stage telescoping Siege Pulse Cannon (pivot at [0, 52.0, -4.0], muzzle at Z = -68.0 -> length = 64 px)
    # At 32° elevation in Siege Mode: Y_top = (52 - 3 + 4.5) + 64*sin(32°) + 5.3*cos(32°) = 53.5 + 33.9 + 4.5 = 91.9 px (~5.74 b!)
    # Stage 1: Heavy armored mantlet shroud + lower armored trunnion chin (fills recessed mantlet bay cleanly)
    box_centered(model, "siege_cannon_extend", 0.0, 44.5, -17.0, 17.0, 15.0, 22.0, camo_olive_framed(border_w=1))
    box_centered(model, "siege_cannon_extend", 0.0, 45.8, -26.5, 14.4, 12.4, 11.0, matte(ARMOR_SLATE, rivets=True))
    box_centered(model, "siege_cannon_extend", 0.0, 42.2, -20.5, 16.0, 5.2, 12.0, matte(GUNMETAL_DARK, rivets=True))
    box_centered(model, "siege_cannon_extend", 0.0, 57.6, -21.0, 12.0, 2.2, 16.0, matte(OLIVE_MAIN))
    for sx in (-1.0, 1.0):
        box_centered(model, "siege_cannon_extend", sx * 8.4, 48.0, -16.5, 2.2, 8.0, 14.0, matte(GUNMETAL_DARK))

    # Stage 2: Telescoping mid barrel collar (Z = -40..-24, slides +32 px into stage 1 when stowed)
    box_centered(model, "siege_barrel_stage2", 0.0, 46.8, -32.0, 12.2, 10.4, 16.0, matte(GUNMETAL_DARK, rivets=True))
    box_centered(model, "siege_barrel_stage2", 0.0, 47.4, -39.0, 11.2, 9.2, 6.0, gunmetal_ribbed(horizontal=False))

    # Recoiling heavy siege barrel body + olive armored muzzle shroud (Z = -68..-36, recoil +16.5 px)
    box_centered(model, "siege_barrel_recoil", 0.0, 47.8, -48.5, 10.4, 8.4, 24.0, matte(GUNMETAL, rivets=True))
    # Ribbed dark accelerator barrel jacket rings
    for rz in (-42.0, -45.5, -49.0):
        box_centered(model, "siege_barrel_recoil", 0.0, 47.2, rz, 11.2, 9.6, 2.0, matte(GUNMETAL_DARK))
    # Upper & lower olive armored rail clamp plates
    box_centered(model, "siege_barrel_recoil", 0.0, 55.6, -50.5, 9.4, 1.8, 18.0, camo_olive_framed(border_w=1))
    box_centered(model, "siege_barrel_recoil", 0.0, 46.4, -50.5, 9.4, 1.8, 18.0, matte(OLIVE_DARK))
    # Massive squared armored muzzle shroud & muzzle brake (Z = -68..-57, matching mbt_siege_mode.jpg!)
    box_centered(
        model, "siege_barrel_recoil", 0.0, 46.8, -61.8, 12.4, 10.4, 10.4,
        camo_olive_framed(border_w=1),
    )
    box_centered(
        model, "siege_barrel_recoil", 0.0, 46.4, -67.0, 13.0, 10.8, 2.6,
        matte(GUNMETAL_LIGHT, rivets=True),
        face_painters={"north": muzzle_face(STEEL_PISTON, GUNMETAL_DARK, rim_frac=0.23)},
    )

    # Glowing cyan-green #34FFB9 accelerator rails inlaid along both sides of the siege barrel
    for sx in (-1.0, 1.0):
        side_face = "east" if sx > 0 else "west"
        box_centered(model, "siege_energy_rails", sx * 5.2, 50.0, -52.0, 1.2, 4.0, 17.5, matte(GUNMETAL_DARK))
        box_centered(
            model, "siege_energy_rails", sx * 5.6, 50.7, -52.0, 1.0, 2.6, 15.8,
            matte(GUNMETAL_DARK),
            face_painters={side_face: energy_rail_glow(bright=False)},
        )
        # Bright charge-pulse overlay (default scale [0,0,0], toggled/pulsed by Java during charging)
        box_centered(
            model, "siege_energy_rails_pulse", sx * 5.75, 50.5, -52.0, 1.0, 3.0, 16.0,
            matte(GLOW_CORE, noise=0, emissive=True),
            face_painters={side_face: energy_rail_glow(bright=True)},
        )


# -----------------------------------------------------------------------------
# 4. Animations (.animation.json)
# -----------------------------------------------------------------------------
def _eased(vec: List[float], easing: str = "easeInOutSine") -> Dict:
    return {"vector": vec, "easing": easing}


def _track_deploy_keys() -> Tuple[Dict, Dict, Dict, Dict]:
    """Return bone animation dicts for idle, 5-beat deploy (0->2.0s), siege_idle, and asymmetric undeploy (0->1.6s)."""
    deploy_bones: Dict[str, Dict] = {}
    siege_idle_bones: Dict[str, Dict] = {}
    undeploy_bones: Dict[str, Dict] = {}
    idle_bones: Dict[str, Dict] = {}

    wheel_parts = ("sprocket_f", "wheel_1", "wheel_2", "wheel_3", "sprocket_r")
    # Track swing angles (verified against GeckoLib 4 bytecode: ry < 0 swings -Z toward +X left!)
    # (tag, arm_ext_x, yaw_deg, pod_slide_z, wheel_roll_deg)
    track_cfg = [
        ("fl",  FRONT_ARM_EXT_X, -TRACK_SWING_DEG, FRONT_POD_SLIDE_Z,  95.0),
        ("fr", -FRONT_ARM_EXT_X,  TRACK_SWING_DEG, FRONT_POD_SLIDE_Z,  95.0),
        ("rl",  REAR_ARM_EXT_X,   TRACK_SWING_DEG, REAR_POD_SLIDE_Z,  -95.0),
        ("rr", -REAR_ARM_EXT_X,  -TRACK_SWING_DEG, REAR_POD_SLIDE_Z,  -95.0),
    ]

    def set_stowed_defaults(b: Dict[str, Dict]) -> None:
        b["chassis"] = {"position": {"0.0": [0, 0, 0]}}
        b["belly_anchor_pad"] = {"position": {"0.0": [0, 0, 0]}}
        b["turret_lift"] = {"position": {"0.0": [0, 0, 0]}}
        b["turret_vent_core"] = {"scale": {"0.0": [0, 0, 0]}}
        b["turret_vent_core_pulse"] = {"scale": {"0.0": [0, 0, 0]}}
        b["rear_bustle_l"] = {"position": {"0.0": [0, 0, 0]}, "rotation": {"0.0": [0, 0, 0]}}
        b["rear_bustle_r"] = {"position": {"0.0": [0, 0, 0]}, "rotation": {"0.0": [0, 0, 0]}}
        b["rear_bustle_l_glow"] = {"scale": {"0.0": [0, 0, 0]}}
        b["rear_bustle_r_glow"] = {"scale": {"0.0": [0, 0, 0]}}
        b["twin_gun_slide_l"] = {"position": {"0.0": [0, 0, 0]}}
        b["twin_gun_slide_r"] = {"position": {"0.0": [0, 0, 0]}}
        b["siege_cannon_mount_pitch"] = {"rotation": {"0.0": [0, 0, 0]}}
        b["siege_cannon_extend"] = {"position": {"0.0": [0, 0, 20.0]}, "scale": {"0.0": [0, 0, 0]}}
        b["siege_barrel_stage2"] = {"position": {"0.0": [0, 0, 32.0]}}
        b["siege_energy_rails"] = {"scale": {"0.0": [0, 0, 0]}}
        b["siege_energy_rails_pulse"] = {"scale": {"0.0": [0, 0, 0]}}
        for tag in ("fl", "fr", "rl", "rr"):
            b[f"track_{tag}_arm"] = {"position": {"0.0": [0, 0, 0]}}
            b[f"track_{tag}_yaw"] = {"rotation": {"0.0": [0, 0, 0]}}
            b[f"track_{tag}_pod"] = {"position": {"0.0": [0, 0, 0]}}
            b[f"track_{tag}_tread_a"] = {"scale": {"0.0": [1, 1, 1]}}
            b[f"track_{tag}_tread_b"] = {"scale": {"0.0": [1, 1, 1]}}
            for part in wheel_parts:
                b[f"track_{tag}_{part}"] = {"rotation": {"0.0": [0, 0, 0]}}
        for sfx in ("l", "r"):
            b[f"side_leg_slide_{sfx}"] = {"position": {"0.0": [0, 0, 0]}}
            b[f"side_leg_flip_{sfx}"] = {"rotation": {"0.0": [0, 0, 0]}}
            b[f"side_leg_jack_{sfx}"] = {"position": {"0.0": [0, 0, 0]}}
            b[f"side_leg_pad_{sfx}"] = {"rotation": {"0.0": [0, 0, 0]}}

    set_stowed_defaults(idle_bones)
    idle_bones["chassis"] = {
        "position": {"0.0": [0, 0, 0], "1.2": [0, -0.18, 0], "2.4": [0, 0, 0]}
    }
    for tag in ("fl", "fr", "rl", "rr"):
        idle_bones[f"track_{tag}_arm"] = {
            "position": {"0.0": [0, 0, 0], "1.2": [0, 0.18, 0], "2.4": [0, 0, 0]}
        }
    idle_bones["antenna_tall"] = {
        "rotation": {"0.0": [0, 0, 0], "0.8": [-1.8, 0, 1.2], "1.6": [1.4, 0, -1.0], "2.4": [0, 0, 0]}
    }
    idle_bones["antenna_short"] = {
        "rotation": {"0.0": [0, 0, 0], "0.9": [1.2, 0, -1.4], "1.7": [-1.0, 0, 1.1], "2.4": [0, 0, 0]}
    }

    # --- DEPLOY (0.00 -> 2.00s = 40 ticks, 5 beats, exact Y_min = 0.00 px ground lock throughout) ---
    # Beat 1 (0.00 - 0.24s): Hydraulic brake dip (-0.40 px) & antenna forward whip
    # Beat 2 (0.24 - 0.85s): Arms extend X -> yaw ±36° -> pods slide + wheels counter-roll ±95° -> -0.35 px lock thud
    # Beat 3 (0.85 - 1.30s): Hull slams to -3.45 px -> settles -3.00 px; belly anchor slams to Y=0.00 px at t=1.20s
    # Beat 4 (1.15 - 1.65s): Turret lifts +4.75 -> +4.50 px; twin guns L-splay; rear bustles open + glow on
    # Beat 5 (1.38 - 2.00s): 2-stage siege cannon slides out (-0.25 px lock thud at 1.88s), elevates -32°, charge flash
    deploy_bones["chassis"] = {
        "position": {
            "0.0": [0, 0, 0],
            "0.1": _eased([0, -0.4, 0], "easeOutQuad"),
            "0.24": _eased([0, 0, 0], "easeInOutSine"),
            "0.78": [0, 0, 0],
            "0.85": _eased([0, -0.35, 0], "easeOutQuad"),
            "0.9": [0, -0.35, 0],
            "1.2": _eased([0, -3.45, 0], "easeInCubic"),
            "1.3": _eased([0, CHASSIS_DROP_Y, 0], "easeOutQuad"),
            "1.82": [0, CHASSIS_DROP_Y, 0],
            "1.88": _eased([0, -3.25, 0], "easeOutQuad"),
            "1.98": _eased([0, CHASSIS_DROP_Y, 0], "easeOutQuad"),
            "2.0": [0, CHASSIS_DROP_Y, 0],
        }
    }
    # Belly anchor pad bottom starts at 11.5 px; chassis + anchor_pad == -11.5 px continuously from t=1.20s onward!
    deploy_bones["belly_anchor_pad"] = {
        "position": {
            "0.0": [0, 0, 0],
            "0.9": [0, 0, 0],
            "1.2": _eased([0, -8.05, 0], "easeInCubic"),
            "1.3": _eased([0, BELLY_ANCHOR_DROP_Y, 0], "easeOutQuad"),
            "1.82": [0, BELLY_ANCHOR_DROP_Y, 0],
            "1.88": _eased([0, -8.25, 0], "easeOutQuad"),
            "1.98": _eased([0, BELLY_ANCHOR_DROP_Y, 0], "easeOutQuad"),
            "2.0": [0, BELLY_ANCHOR_DROP_Y, 0],
        }
    }
    deploy_bones["turret_lift"] = {
        "position": {
            "0.0": [0, 0, 0],
            "1.15": [0, 0, 0],
            "1.5": _eased([0, 4.75, 0], "easeOutCubic"),
            "1.6": _eased([0, TURRET_LIFT_Y, 0], "easeOutQuad"),
            "2.0": [0, TURRET_LIFT_Y, 0],
        }
    }
    deploy_bones["turret_vent_core"] = {
        "scale": {"0.0": [0, 0, 0], "1.24": [0, 0, 0], "1.3": [1, 1, 1], "2.0": [1, 1, 1]}
    }
    deploy_bones["turret_vent_core_pulse"] = {
        "scale": {"0.0": [0, 0, 0], "1.8": [0, 0, 0], "1.86": [1, 1, 1], "1.94": [1, 1, 1], "2.0": [0, 0, 0]}
    }
    deploy_bones["rear_bustle_l"] = {
        "position": {"0.0": [0, 0, 0], "1.25": [0, 0, 0], "1.65": _eased([2.2, 0, 10.5], "easeOutCubic"), "2.0": [2.2, 0, 10.5]},
        "rotation": {"0.0": [0, 0, 0], "1.25": [0, 0, 0], "1.65": _eased([0, 14.0, 0], "easeOutCubic"), "2.0": [0, 14.0, 0]},
    }
    deploy_bones["rear_bustle_r"] = {
        "position": {"0.0": [0, 0, 0], "1.25": [0, 0, 0], "1.65": _eased([-2.2, 0, 10.5], "easeOutCubic"), "2.0": [-2.2, 0, 10.5]},
        "rotation": {"0.0": [0, 0, 0], "1.25": [0, 0, 0], "1.65": _eased([0, -14.0, 0], "easeOutCubic"), "2.0": [0, -14.0, 0]},
    }
    deploy_bones["rear_bustle_l_glow"] = {"scale": {"0.0": [0, 0, 0], "1.34": [0, 0, 0], "1.42": [1, 1, 1], "2.0": [1, 1, 1]}}
    deploy_bones["rear_bustle_r_glow"] = {"scale": {"0.0": [0, 0, 0], "1.34": [0, 0, 0], "1.42": [1, 1, 1], "2.0": [1, 1, 1]}}
    # L-shaped 2-phase splay: first slide sideways to clear mantlet cheeks, then slide rearward
    deploy_bones["twin_gun_slide_l"] = {
        "position": {
            "0.0": [0, 0, 0],
            "1.18": [0, 0, 0],
            "1.38": _eased([11.8, 0, 0], "easeOutCubic"),
            "1.58": _eased([11.8, 0, 18.0], "easeInOutSine"),
            "2.0": [11.8, 0, 18.0],
        }
    }
    deploy_bones["twin_gun_slide_r"] = {
        "position": {
            "0.0": [0, 0, 0],
            "1.18": [0, 0, 0],
            "1.38": _eased([-11.8, 0, 0], "easeOutCubic"),
            "1.58": _eased([-11.8, 0, 18.0], "easeInOutSine"),
            "2.0": [-11.8, 0, 18.0],
        }
    }
    deploy_bones["siege_cannon_extend"] = {
        "scale": {"0.0": [0, 0, 0], "1.36": [0, 0, 0], "1.4": [1, 1, 1], "2.0": [1, 1, 1]},
        "position": {"0.0": [0, 0, 20.0], "1.4": [0, 0, 20.0], "1.72": _eased([0, 0, 0], "easeOutCubic"), "2.0": [0, 0, 0]},
    }
    deploy_bones["siege_barrel_stage2"] = {
        "position": {"0.0": [0, 0, 32.0], "1.56": [0, 0, 32.0], "1.86": _eased([0, 0, 0], "easeOutQuart"), "2.0": [0, 0, 0]},
    }
    deploy_bones["siege_cannon_mount_pitch"] = {
        "rotation": {"0.0": [0, 0, 0], "1.52": [0, 0, 0], "2.0": _eased([-32.0, 0, 0], "easeInOutSine")},
    }
    deploy_bones["siege_energy_rails"] = {
        "scale": {"0.0": [0, 0, 0], "1.64": [0, 0, 0], "1.7": [1, 1, 1], "2.0": [1, 1, 1]}
    }
    deploy_bones["siege_energy_rails_pulse"] = {
        "scale": {"0.0": [0, 0, 0], "1.8": [0, 0, 0], "1.86": [1, 1, 1], "1.94": [1, 1, 1], "2.0": [0, 0, 0]}
    }
    deploy_bones["antenna_tall"] = {
        "rotation": {
            "0.0": [0, 0, 0],
            "0.12": _eased([-8.0, 0, 1.5], "easeOutQuad"),
            "0.26": _eased([2.0, 0, -0.8], "easeInOutSine"),
            "0.4": _eased([0, 0, 0], "easeOutQuad"),
            "0.9": [0, 0, 0],
            "1.22": _eased([-11.0, 0, 2.2], "easeOutQuad"),
            "1.38": _eased([5.0, 0, -1.5], "easeInOutSine"),
            "1.56": _eased([0, 0, 0], "easeOutQuad"),
            "1.82": [0, 0, 0],
            "1.9": _eased([-5.5, 0, 1.0], "easeOutQuad"),
            "2.0": _eased([0, 0, 0], "easeOutQuad"),
        }
    }
    deploy_bones["antenna_short"] = {
        "rotation": {
            "0.0": [0, 0, 0],
            "0.12": _eased([-6.0, 0, -1.2], "easeOutQuad"),
            "0.26": _eased([1.5, 0, 0.6], "easeInOutSine"),
            "0.4": _eased([0, 0, 0], "easeOutQuad"),
            "0.9": [0, 0, 0],
            "1.22": _eased([-8.5, 0, -1.8], "easeOutQuad"),
            "1.38": _eased([3.8, 0, 1.2], "easeInOutSine"),
            "1.56": _eased([0, 0, 0], "easeOutQuad"),
            "1.82": [0, 0, 0],
            "1.9": _eased([-4.0, 0, -0.8], "easeOutQuad"),
            "2.0": _eased([0, 0, 0], "easeOutQuad"),
        }
    }

    for tag, ax, ry, pz, roll_deg in track_cfg:
        # Exact opposite Y of chassis at every timestamp & matching easing -> tracks pinned at Y=0.00 px!
        deploy_bones[f"track_{tag}_arm"] = {
            "position": {
                "0.0": [0, 0, 0],
                "0.1": _eased([0, 0.4, 0], "easeOutQuad"),
                "0.24": _eased([0, 0, 0], "easeInOutSine"),
                "0.52": _eased([ax, 0, 0], "easeOutCubic"),
                "0.78": [ax, 0, 0],
                "0.85": _eased([ax, 0.35, 0], "easeOutQuad"),
                "0.9": [ax, 0.35, 0],
                "1.2": _eased([ax, 3.45, 0], "easeInCubic"),
                "1.3": _eased([ax, -CHASSIS_DROP_Y, 0], "easeOutQuad"),
                "1.82": [ax, -CHASSIS_DROP_Y, 0],
                "1.88": _eased([ax, 3.25, 0], "easeOutQuad"),
                "1.98": _eased([ax, -CHASSIS_DROP_Y, 0], "easeOutQuad"),
                "2.0": [ax, -CHASSIS_DROP_Y, 0],
            }
        }
        deploy_bones[f"track_{tag}_yaw"] = {
            "rotation": {
                "0.0": [0, 0, 0],
                "0.4": [0, 0, 0],
                "0.85": _eased([0, ry, 0], "easeInOutCubic"),
                "2.0": [0, ry, 0],
            }
        }
        deploy_bones[f"track_{tag}_pod"] = {
            "position": {
                "0.0": [0, 0, 0],
                "0.45": [0, 0, 0],
                "0.85": _eased([0, 0, pz], "easeOutQuart"),
                "2.0": [0, 0, pz],
            }
        }
        deploy_bones[f"track_{tag}_tread_a"] = {"scale": {"0.0": [1, 1, 1], "2.0": [1, 1, 1]}}
        deploy_bones[f"track_{tag}_tread_b"] = {"scale": {"0.0": [1, 1, 1], "2.0": [1, 1, 1]}}
        for part in wheel_parts:
            deploy_bones[f"track_{tag}_{part}"] = {
                "rotation": {
                    "0.0": [0, 0, 0],
                    "0.45": [0, 0, 0],
                    "0.85": _eased([roll_deg, 0, 0], "easeOutQuart"),
                    "2.0": [roll_deg, 0, 0],
                }
            }

    # Built-in mid-hull side sponson ~282° flip-over stabilizer legs (Deploy):
    #   0.14 -> 0.42s: slide girder out +16.0 px to clear hull & turret
    #   0.36 -> 0.94s: flip entire sponson outward 0° -> 282° cleanly over the top
    #   0.90 -> 1.18s: retract connecting girder back inward (+16.0 -> +3.8 px) so leg docks FLUSH against hull!
    #   0.98 -> 1.20s: thrust hydraulic jack & counter-level clawed hazard spade onto EXACT Y=0.00 px!
    cos_12 = math.cos(math.radians(SIDE_LEG_FLIP_DEG - 270.0))
    jack_x_slam = SIDE_LEG_JACK_EXT_X + 0.45 / cos_12   # absorbs -0.45 px chassis slam at t=1.20s -> Y=0.00 px!
    jack_x_thud = SIDE_LEG_JACK_EXT_X + 0.25 / cos_12   # absorbs -0.25 px cannon lock thud at t=1.88s -> Y=0.00 px!
    for is_left in (True, False):
        sx = 1.0 if is_left else -1.0
        sfx = "l" if is_left else "r"
        deploy_bones[f"side_leg_slide_{sfx}"] = {
            "position": {
                "0.0": [0, 0, 0],
                "0.14": [0, 0, 0],
                "0.42": _eased([sx * SIDE_LEG_SLIDE_CLEAR_X, 0, 0], "easeOutCubic"),
                "0.9": [sx * SIDE_LEG_SLIDE_CLEAR_X, 0, 0],
                "1.18": _eased([sx * SIDE_LEG_SLIDE_LOCKED_X, 0, 0], "easeInOutCubic"),
                "2.0": [sx * SIDE_LEG_SLIDE_LOCKED_X, 0, 0],
            }
        }
        deploy_bones[f"side_leg_flip_{sfx}"] = {
            "rotation": {
                "0.0": [0, 0, 0],
                "0.36": [0, 0, 0],
                "0.94": _eased([0, 0, sx * SIDE_LEG_FLIP_DEG], "easeInOutCubic"),
                "2.0": [0, 0, sx * SIDE_LEG_FLIP_DEG],
            }
        }
        deploy_bones[f"side_leg_jack_{sfx}"] = {
            "position": {
                "0.0": [0, 0, 0],
                "0.98": [0, 0, 0],
                "1.2": _eased([sx * jack_x_slam, SIDE_LEG_JACK_EXT_Y, 0], "easeInCubic"),
                "1.3": _eased([sx * SIDE_LEG_JACK_EXT_X, SIDE_LEG_JACK_EXT_Y, 0], "easeOutQuad"),
                "1.82": [sx * SIDE_LEG_JACK_EXT_X, SIDE_LEG_JACK_EXT_Y, 0],
                "1.88": _eased([sx * jack_x_thud, SIDE_LEG_JACK_EXT_Y, 0], "easeOutQuad"),
                "1.98": _eased([sx * SIDE_LEG_JACK_EXT_X, SIDE_LEG_JACK_EXT_Y, 0], "easeOutQuad"),
                "2.0": [sx * SIDE_LEG_JACK_EXT_X, SIDE_LEG_JACK_EXT_Y, 0],
            }
        }
        deploy_bones[f"side_leg_pad_{sfx}"] = {
            "rotation": {
                "0.0": [0, 0, 0],
                "0.98": [0, 0, 0],
                "1.18": _eased([0, 0, sx * SIDE_LEG_PAD_COUNTER_Z], "easeOutCubic"),
                "2.0": [0, 0, sx * SIDE_LEG_PAD_COUNTER_Z],
            }
        }

    # --- SIEGE IDLE (locked final deploy pose at t=2.0 + subtle antenna sway) ---
    for bname, channels in deploy_bones.items():
        siege_idle_bones[bname] = {}
        for ch, kf in channels.items():
            last_t = sorted(kf.keys(), key=float)[-1]
            val = kf[last_t]["vector"] if isinstance(kf[last_t], dict) else kf[last_t]
            siege_idle_bones[bname][ch] = {"0.0": list(val), "2.4": list(val)}
    siege_idle_bones["antenna_tall"] = {
        "rotation": {"0.0": [0, 0, 0], "0.8": [-2.2, 0, 1.4], "1.6": [1.8, 0, -1.2], "2.4": [0, 0, 0]}
    }
    siege_idle_bones["antenna_short"] = {
        "rotation": {"0.0": [0, 0, 0], "1.0": [1.5, 0, -1.8], "1.8": [-1.2, 0, 1.2], "2.4": [0, 0, 0]}
    }

    # --- ASYMMETRIC UNDEPLOY (0.00 -> 1.60s = 32 ticks, hold_on_last_frame, gun-first -> tracks-last) ---
    undeploy_bones["chassis"] = {
        "position": {
            "0.0": [0, CHASSIS_DROP_Y, 0],
            "0.7": [0, CHASSIS_DROP_Y, 0],
            "1.05": _eased([0, 0, 0], "easeInOutCubic"),
            "1.6": [0, 0, 0],
        }
    }
    undeploy_bones["belly_anchor_pad"] = {
        "position": {
            "0.0": [0, BELLY_ANCHOR_DROP_Y, 0],
            "0.68": [0, BELLY_ANCHOR_DROP_Y, 0],
            "0.98": _eased([0, 0, 0], "easeOutCubic"),
            "1.6": [0, 0, 0],
        }
    }
    undeploy_bones["turret_lift"] = {
        "position": {
            "0.0": [0, TURRET_LIFT_Y, 0],
            "0.42": [0, TURRET_LIFT_Y, 0],
            "0.78": _eased([0, -0.15, 0], "easeInCubic"),
            "0.84": _eased([0, 0, 0], "easeOutQuad"),
            "1.6": [0, 0, 0],
        }
    }
    undeploy_bones["turret_vent_core"] = {
        "scale": {"0.0": [1, 1, 1], "0.66": [1, 1, 1], "0.72": [0, 0, 0], "1.6": [0, 0, 0]}
    }
    undeploy_bones["turret_vent_core_pulse"] = {"scale": {"0.0": [0, 0, 0], "1.6": [0, 0, 0]}}
    undeploy_bones["rear_bustle_l"] = {
        "position": {"0.0": [2.2, 0, 10.5], "0.38": [2.2, 0, 10.5], "0.76": _eased([0, 0, 0], "easeInOutCubic"), "1.6": [0, 0, 0]},
        "rotation": {"0.0": [0, 14.0, 0], "0.38": [0, 14.0, 0], "0.76": _eased([0, 0, 0], "easeInOutCubic"), "1.6": [0, 0, 0]},
    }
    undeploy_bones["rear_bustle_r"] = {
        "position": {"0.0": [-2.2, 0, 10.5], "0.38": [-2.2, 0, 10.5], "0.76": _eased([0, 0, 0], "easeInOutCubic"), "1.6": [0, 0, 0]},
        "rotation": {"0.0": [0, -14.0, 0], "0.38": [0, -14.0, 0], "0.76": _eased([0, 0, 0], "easeInOutCubic"), "1.6": [0, 0, 0]},
    }
    undeploy_bones["rear_bustle_l_glow"] = {"scale": {"0.0": [1, 1, 1], "0.52": [1, 1, 1], "0.58": [0, 0, 0], "1.6": [0, 0, 0]}}
    undeploy_bones["rear_bustle_r_glow"] = {"scale": {"0.0": [1, 1, 1], "0.52": [1, 1, 1], "0.58": [0, 0, 0], "1.6": [0, 0, 0]}}
    # Reverse L-shape: slide forward first, then slide inward to stowed cradle
    undeploy_bones["twin_gun_slide_l"] = {
        "position": {
            "0.0": [11.8, 0, 18.0],
            "0.36": [11.8, 0, 18.0],
            "0.56": _eased([11.8, 0, 0], "easeOutCubic"),
            "0.76": _eased([0, 0, 0], "easeInOutSine"),
            "1.6": [0, 0, 0],
        }
    }
    undeploy_bones["twin_gun_slide_r"] = {
        "position": {
            "0.0": [-11.8, 0, 18.0],
            "0.36": [-11.8, 0, 18.0],
            "0.56": _eased([-11.8, 0, 0], "easeOutCubic"),
            "0.76": _eased([0, 0, 0], "easeInOutSine"),
            "1.6": [0, 0, 0],
        }
    }
    undeploy_bones["siege_cannon_extend"] = {
        "scale": {"0.0": [1, 1, 1], "0.42": [1, 1, 1], "0.46": [0, 0, 0], "1.6": [0, 0, 0]},
        "position": {"0.0": [0, 0, 0], "0.14": [0, 0, 0], "0.42": _eased([0, 0, 20.0], "easeInCubic"), "1.6": [0, 0, 20.0]},
    }
    undeploy_bones["siege_barrel_stage2"] = {
        "position": {"0.0": [0, 0, 0], "0.24": _eased([0, 0, 32.0], "easeInCubic"), "1.6": [0, 0, 32.0]},
    }
    undeploy_bones["siege_cannon_mount_pitch"] = {
        "rotation": {"0.0": [-32.0, 0, 0], "0.38": _eased([0, 0, 0], "easeInOutSine"), "1.6": [0, 0, 0]},
    }
    undeploy_bones["siege_energy_rails"] = {
        "scale": {"0.0": [1, 1, 1], "0.08": [0, 0, 0], "1.6": [0, 0, 0]}
    }
    undeploy_bones["siege_energy_rails_pulse"] = {"scale": {"0.0": [0, 0, 0], "1.6": [0, 0, 0]}}
    undeploy_bones["antenna_tall"] = {
        "rotation": {
            "0.0": [0, 0, 0],
            "0.78": [0, 0, 0],
            "0.86": _eased([-4.5, 0, 1.0], "easeOutQuad"),
            "1.05": _eased([3.5, 0, -1.0], "easeInOutSine"),
            "1.35": _eased([-2.0, 0, 0.5], "easeInOutSine"),
            "1.6": _eased([0, 0, 0], "easeOutQuad"),
        }
    }
    undeploy_bones["antenna_short"] = {
        "rotation": {
            "0.0": [0, 0, 0],
            "0.78": [0, 0, 0],
            "0.86": _eased([-3.2, 0, -0.8], "easeOutQuad"),
            "1.05": _eased([2.5, 0, 0.8], "easeInOutSine"),
            "1.35": _eased([-1.5, 0, -0.4], "easeInOutSine"),
            "1.6": _eased([0, 0, 0], "easeOutQuad"),
        }
    }

    for tag, ax, ry, pz, roll_deg in track_cfg:
        undeploy_bones[f"track_{tag}_arm"] = {
            "position": {
                "0.0": [ax, -CHASSIS_DROP_Y, 0],
                "0.7": [ax, -CHASSIS_DROP_Y, 0],
                "1.05": _eased([ax, 0, 0], "easeInOutCubic"),
                "1.28": [ax, 0, 0],
                "1.6": _eased([0, 0, 0], "easeInOutCubic"),
            }
        }
        undeploy_bones[f"track_{tag}_yaw"] = {
            "rotation": {
                "0.0": [0, ry, 0],
                "1.0": [0, ry, 0],
                "1.36": _eased([0, 0, 0], "easeInOutCubic"),
                "1.6": [0, 0, 0],
            }
        }
        undeploy_bones[f"track_{tag}_pod"] = {
            "position": {
                "0.0": [0, 0, pz],
                "0.95": [0, 0, pz],
                "1.3": _eased([0, 0, 0], "easeInOutCubic"),
                "1.6": [0, 0, 0],
            }
        }
        undeploy_bones[f"track_{tag}_tread_a"] = {"scale": {"0.0": [1, 1, 1], "1.6": [1, 1, 1]}}
        undeploy_bones[f"track_{tag}_tread_b"] = {"scale": {"0.0": [1, 1, 1], "1.6": [1, 1, 1]}}
        for part in wheel_parts:
            undeploy_bones[f"track_{tag}_{part}"] = {
                "rotation": {
                    "0.0": [roll_deg, 0, 0],
                    "0.95": [roll_deg, 0, 0],
                    "1.3": _eased([0, 0, 0], "easeInOutCubic"),
                    "1.6": [0, 0, 0],
                }
            }

    # Built-in side sponson legs reverse undeploy (0.00 -> 1.60s):
    #   0.46 -> 0.70s: retract hydraulic footpad & jack back inside leg body
    #   0.62 -> 0.84s: push slide girder outward (+3.8 -> +16.0 px) to clear hull before un-flipping
    #   0.82 -> 1.32s: reverse-flip sponson 282° -> 0° cleanly over top
    #   1.28 -> 1.56s: retract slide girder (+16.0 -> 0.0 px) snapping flush back into 6.00 b Tank Mode!
    for is_left in (True, False):
        sx = 1.0 if is_left else -1.0
        sfx = "l" if is_left else "r"
        undeploy_bones[f"side_leg_jack_{sfx}"] = {
            "position": {
                "0.0": [sx * SIDE_LEG_JACK_EXT_X, SIDE_LEG_JACK_EXT_Y, 0],
                "0.46": [sx * SIDE_LEG_JACK_EXT_X, SIDE_LEG_JACK_EXT_Y, 0],
                "0.7": _eased([0, 0, 0], "easeOutCubic"),
                "1.6": [0, 0, 0],
            }
        }
        undeploy_bones[f"side_leg_pad_{sfx}"] = {
            "rotation": {
                "0.0": [0, 0, sx * SIDE_LEG_PAD_COUNTER_Z],
                "0.46": [0, 0, sx * SIDE_LEG_PAD_COUNTER_Z],
                "0.68": _eased([0, 0, 0], "easeOutQuad"),
                "1.6": [0, 0, 0],
            }
        }
        undeploy_bones[f"side_leg_slide_{sfx}"] = {
            "position": {
                "0.0": [sx * SIDE_LEG_SLIDE_LOCKED_X, 0, 0],
                "0.62": [sx * SIDE_LEG_SLIDE_LOCKED_X, 0, 0],
                "0.84": _eased([sx * SIDE_LEG_SLIDE_CLEAR_X, 0, 0], "easeOutCubic"),
                "1.28": [sx * SIDE_LEG_SLIDE_CLEAR_X, 0, 0],
                "1.56": _eased([0, 0, 0], "easeInOutCubic"),
                "1.6": [0, 0, 0],
            }
        }
        undeploy_bones[f"side_leg_flip_{sfx}"] = {
            "rotation": {
                "0.0": [0, 0, sx * SIDE_LEG_FLIP_DEG],
                "0.82": [0, 0, sx * SIDE_LEG_FLIP_DEG],
                "1.32": _eased([0, 0, 0], "easeInOutCubic"),
                "1.6": [0, 0, 0],
            }
        }

    return idle_bones, deploy_bones, siege_idle_bones, undeploy_bones


def build_animations() -> Dict:
    idle_bones, deploy_bones, siege_idle_bones, undeploy_bones = _track_deploy_keys()

    # Move loop (0.40s): rolling wheels (rx_json = +360 rolls top forward toward -Z),
    # alternating tread_a / tread_b cleat visibility, and slight chassis/antenna vibration.
    move_bones: Dict[str, Dict] = {
        "chassis": {
            "position": {"0.0": [0, 0, 0], "0.1": [0, 0.35, 0], "0.2": [0, 0, 0], "0.3": [0, 0.35, 0], "0.4": [0, 0, 0]}
        },
        "antenna_tall": {
            "rotation": {"0.0": [-4.0, 0, -1.2], "0.2": [-6.5, 0, 1.4], "0.4": [-4.0, 0, -1.2]}
        },
        "antenna_short": {
            "rotation": {"0.0": [-3.0, 0, 1.0], "0.2": [-5.0, 0, -1.2], "0.4": [-3.0, 0, 1.0]}
        },
    }
    for tag in ("fl", "fr", "rl", "rr"):
        for part in ("sprocket_f", "wheel_1", "wheel_2", "wheel_3", "sprocket_r"):
            move_bones[f"track_{tag}_{part}"] = {
                "rotation": {"0.0": [0, 0, 0], "0.4": [360.0, 0, 0]}
            }
        # Crisp alternating step toggle (both remain [1,1,1] at rest/idle in Blockbench)
        move_bones[f"track_{tag}_tread_a"] = {
            "scale": {
                "0.0": {"vector": [1, 1, 1], "easing": "step"},
                "0.1": {"vector": [0, 0, 0], "easing": "step"},
                "0.2": {"vector": [1, 1, 1], "easing": "step"},
                "0.3": {"vector": [0, 0, 0], "easing": "step"},
                "0.4": {"vector": [1, 1, 1], "easing": "step"},
            }
        }
        move_bones[f"track_{tag}_tread_b"] = {
            "scale": {
                "0.0": {"vector": [0, 0, 0], "easing": "step"},
                "0.1": {"vector": [1, 1, 1], "easing": "step"},
                "0.2": {"vector": [0, 0, 0], "easing": "step"},
                "0.3": {"vector": [1, 1, 1], "easing": "step"},
                "0.4": {"vector": [0, 0, 0], "easing": "step"},
            }
        }

    for sfx in ("l", "r"):
        move_bones[f"side_leg_slide_{sfx}"] = {"position": {"0.0": [0, 0, 0]}}
        move_bones[f"side_leg_flip_{sfx}"] = {"rotation": {"0.0": [0, 0, 0]}}
        move_bones[f"side_leg_jack_{sfx}"] = {"position": {"0.0": [0, 0, 0]}}
        move_bones[f"side_leg_pad_{sfx}"] = {"rotation": {"0.0": [0, 0, 0]}}

    return {
        "format_version": "1.8.0",
        "animations": {
            "animation.main_battle_tank.idle": {
                "loop": True,
                "animation_length": 2.4,
                "bones": idle_bones,
            },
            "animation.main_battle_tank.move": {
                "loop": True,
                "animation_length": 0.4,
                "bones": move_bones,
            },
            "animation.main_battle_tank.deploy": {
                "loop": "hold_on_last_frame",
                "animation_length": 2.0,
                "bones": deploy_bones,
            },
            "animation.main_battle_tank.siege_idle": {
                "loop": True,
                "animation_length": 2.4,
                "bones": siege_idle_bones,
            },
            "animation.main_battle_tank.undeploy": {
                "loop": "hold_on_last_frame",
                "animation_length": 1.6,
                "bones": undeploy_bones,
            },
            "animation.main_battle_tank.fire_twin_left": {
                "loop": False,
                "animation_length": 0.28,
                "bones": {
                    "twin_barrel_l": {
                        "position": {"0.0": [0, 0, 0], "0.05": [0, 0, 5.5], "0.28": _eased([0, 0, 0], "easeOutQuad")}
                    },
                    "antenna_tall": {"rotation": {"0.0": [0, 0, 0], "0.08": [-4.5, 0, 0], "0.28": [0, 0, 0]}},
                },
            },
            "animation.main_battle_tank.fire_twin_right": {
                "loop": False,
                "animation_length": 0.28,
                "bones": {
                    "twin_barrel_r": {
                        "position": {"0.0": [0, 0, 0], "0.05": [0, 0, 5.5], "0.28": _eased([0, 0, 0], "easeOutQuad")}
                    },
                    "antenna_tall": {"rotation": {"0.0": [0, 0, 0], "0.08": [-4.5, 0, 0], "0.28": [0, 0, 0]}},
                },
            },
            "animation.main_battle_tank.fire_siege": {
                "loop": False,
                "animation_length": 0.85,
                "bones": {
                    "siege_barrel_recoil": {
                        "position": {"0.0": [0, 0, 0], "0.06": [0, 0, 16.5], "0.85": _eased([0, 0, 0], "easeOutCubic")}
                    },
                    "siege_energy_rails_pulse": {
                        "scale": {
                            "0.0": [1, 1, 1],
                            "0.18": [0, 0, 0],
                        }
                    },
                    "turret_vent_core_pulse": {
                        "scale": {
                            "0.0": [1, 1, 1],
                            "0.45": [0, 0, 0],
                        }
                    },
                    "antenna_tall": {
                        "rotation": {"0.0": [0, 0, 0], "0.10": [-14.0, 0, 2.0], "0.35": [6.0, 0, -1.5], "0.85": [0, 0, 0]}
                    },
                    "antenna_short": {
                        "rotation": {"0.0": [0, 0, 0], "0.10": [-10.0, 0, -2.0], "0.35": [4.0, 0, 1.0], "0.85": [0, 0, 0]}
                    },
                },
            },
        },
    }


# -----------------------------------------------------------------------------
# 5. Model Assembly & 32x32 Spawn Egg Icon
# -----------------------------------------------------------------------------
def generate_main_battle_tank_model() -> None:
    atlas = DualTextureAtlas(width=2048, height=2048, seed=2026)
    model = GeoModelBuilder(
        identifier="geometry.main_battle_tank",
        atlas=atlas,
        visible_bounds_w=11.0,
        visible_bounds_h=7.0,
    )

    # Root & chassis hierarchy (parent always added before children)
    model.add_bone("root", [0.0, 0.0, 0.0])
    model.add_bone("chassis", [0.0, 22.0, 0.0], parent="root")
    model.add_bone("hull_armor", [0.0, 22.0, 0.0], parent="chassis")
    for is_left in (True, False):
        sx = 1.0 if is_left else -1.0
        sfx = "l" if is_left else "r"
        model.add_bone(f"side_leg_slide_{sfx}", [sx * 24.0, SIDE_LEG_PIVOT_Y, 0.0], parent="hull_armor")
        model.add_bone(f"side_leg_flip_{sfx}", [sx * SIDE_LEG_PIVOT_X, SIDE_LEG_PIVOT_Y, 0.0], parent=f"side_leg_slide_{sfx}")
        model.add_bone(f"side_leg_jack_{sfx}", [sx * 27.6, 16.0, 0.0], parent=f"side_leg_flip_{sfx}")
        model.add_bone(f"side_leg_pad_{sfx}", [sx * 24.0, 19.2, 0.0], parent=f"side_leg_jack_{sfx}")
    model.add_bone("belly_anchor_housing", [0.0, 12.0, -45.5], parent="chassis")
    model.add_bone("belly_anchor_pad", [0.0, 11.5, -45.5], parent="belly_anchor_housing")

    # 4 independent track pods + telescoping arms + yaw knuckles + 5 wheels + 2 interleaved tread cleat bones each
    for tag, is_left, is_front in (("fl", True, True), ("fr", False, True), ("rl", True, False), ("rr", False, False)):
        sx = 1.0 if is_left else -1.0
        cx = sx * (FRONT_POD_CX if is_front else REAR_POD_CX)
        cz = FRONT_POD_CZ if is_front else REAR_POD_CZ
        pw = FRONT_POD_W if is_front else REAR_POD_W
        pl = FRONT_POD_L if is_front else REAR_POD_L
        half_l = pl * 0.5
        belt_cx = cx - sx * 0.4

        model.add_bone(f"track_{tag}_arm", [sx * 20.0, 13.5, cz], parent="chassis")
        model.add_bone(f"track_{tag}_yaw", [cx, 13.5, cz], parent=f"track_{tag}_arm")
        model.add_bone(f"track_{tag}_pod", [cx, 13.5, cz], parent=f"track_{tag}_yaw")
        model.add_bone(f"track_{tag}_sprocket_f", [belt_cx, 9.6, cz - half_l + 6.6], parent=f"track_{tag}_pod")
        model.add_bone(f"track_{tag}_wheel_1", [belt_cx, 6.2, cz - 11.5], parent=f"track_{tag}_pod")
        model.add_bone(f"track_{tag}_wheel_2", [belt_cx, 6.2, cz], parent=f"track_{tag}_pod")
        model.add_bone(f"track_{tag}_wheel_3", [belt_cx, 6.2, cz + 11.5], parent=f"track_{tag}_pod")
        model.add_bone(f"track_{tag}_sprocket_r", [belt_cx, 9.6, cz + half_l - 6.6], parent=f"track_{tag}_pod")
        model.add_bone(f"track_{tag}_tread_a", [belt_cx, 1.0, cz], parent=f"track_{tag}_pod")
        model.add_bone(f"track_{tag}_tread_b", [belt_cx, 1.0, cz], parent=f"track_{tag}_pod")

    # Turret hierarchy (programmatic aim bones decoupled from animation bones per AGENTS.md §4)
    model.add_bone("turret_yaw", [0.0, 41.0, 4.0], parent="chassis")
    model.add_bone("turret_lift", [0.0, 41.0, 4.0], parent="turret_yaw")
    model.add_bone("turret_body", [0.0, 48.0, 4.0], parent="turret_lift")
    model.add_bone("turret_vent_core", [0.0, 50.0, 26.8], parent="turret_lift")
    model.add_bone("turret_vent_core_pulse", [0.0, 50.0, 27.2], parent="turret_lift")
    model.add_bone("commander_sight_yaw", [-9.5, 61.5, -5.0], parent="turret_lift")
    model.add_bone("antenna_tall", [16.5, 61.2, 20.5], parent="turret_lift")
    model.add_bone("antenna_short", [16.8, 61.2, 24.0], parent="turret_lift")
    model.add_bone("rear_bustle_l", [12.2, 50.0, 26.5], parent="turret_lift")
    model.add_bone("rear_bustle_l_glow", [12.2, 50.0, 26.5], parent="rear_bustle_l")
    model.add_bone("rear_bustle_r", [-12.2, 50.0, 26.5], parent="turret_lift")
    model.add_bone("rear_bustle_r_glow", [-12.2, 50.0, 26.5], parent="rear_bustle_r")

    model.add_bone("twin_gun_pitch", [0.0, 50.0, -18.5], parent="turret_lift")
    model.add_bone("twin_gun_slide_l", [6.4, 50.0, -18.5], parent="twin_gun_pitch")
    model.add_bone("twin_barrel_l", [6.4, 50.0, -26.0], parent="twin_gun_slide_l")
    model.add_bone("twin_gun_slide_r", [-6.4, 50.0, -18.5], parent="twin_gun_pitch")
    model.add_bone("twin_barrel_r", [-6.4, 50.0, -26.0], parent="twin_gun_slide_r")

    model.add_bone("siege_cannon_mount_pitch", [0.0, 52.0, -4.0], parent="turret_lift")
    model.add_bone("siege_cannon_pitch", [0.0, 52.0, -4.0], parent="siege_cannon_mount_pitch")
    model.add_bone("siege_cannon_extend", [0.0, 52.0, -4.0], parent="siege_cannon_pitch")
    model.add_bone("siege_barrel_stage2", [0.0, 52.0, -24.0], parent="siege_cannon_extend")
    model.add_bone("siege_barrel_recoil", [0.0, 52.0, -36.0], parent="siege_barrel_stage2")
    model.add_bone("siege_energy_rails", [0.0, 52.0, -52.0], parent="siege_barrel_recoil")
    model.add_bone("siege_energy_rails_pulse", [0.0, 52.0, -52.0], parent="siege_barrel_recoil")

    # Populate cubes
    build_hull(model)
    for tag, is_left, is_front in (("fl", True, True), ("fr", False, True), ("rl", True, False), ("rr", False, False)):
        build_track_pod(model, tag, is_left, is_front)
    build_turret(model)

    geo_path = ASSETS / "geo" / "entity" / "main_battle_tank.geo.json"
    tex_path = ASSETS / "textures" / "entity" / "main_battle_tank.png"
    glow_path = ASSETS / "textures" / "entity" / "main_battle_tank_glowmask.png"
    anim_path = ASSETS / "animations" / "entity" / "main_battle_tank.animation.json"

    model.save(geo_path)
    atlas.save(tex_path, glow_path)
    anim_path.parent.mkdir(parents=True, exist_ok=True)
    anim_path.write_text(json.dumps(build_animations(), indent=2) + "\n", encoding="utf-8")

    used_h = atlas._cursor_y + atlas._shelf_h
    cube_count = sum(len(b["cubes"]) for b in model.bones)
    print(
        f"Saved MBT model: {len(model.bones)} bones, {cube_count} cubes, "
        f"atlas {atlas.width}x{atlas.height} (used height {used_h} px = {used_h / atlas.height * 100:.1f}%)"
    )


def generate_spawn_egg_icon() -> None:
    canvas: List[List[Optional[Color]]] = [[None for _ in range(32)] for _ in range(32)]

    def fill(x0: int, y0: int, x1: int, y1: int, col: Color) -> None:
        for y in range(max(0, y0), min(32, y1 + 1)):
            for x in range(max(0, x0), min(32, x1 + 1)):
                canvas[y][x] = col

    # 4 splayed chunky track pods
    fill(3, 22, 10, 27, GUNMETAL_DARK)
    fill(21, 22, 28, 27, GUNMETAL_DARK)
    fill(4, 21, 9, 23, OLIVE_DARK)
    fill(22, 21, 27, 23, OLIVE_DARK)
    fill(3, 23, 5, 24, HAZARD_YELLOW)
    fill(26, 23, 28, 24, HAZARD_YELLOW)
    fill(7, 20, 12, 24, ARMOR_SLATE)
    fill(19, 20, 24, 24, ARMOR_SLATE)
    # Central sloped armored hull + glowing emerald diamond emblem
    fill(9, 17, 22, 24, OLIVE_MAIN)
    fill(11, 15, 20, 18, OLIVE_LIGHT)
    fill(13, 16, 18, 17, GLOW_CYAN_GREEN)
    canvas[19][15] = GLOW_CYAN_GREEN
    canvas[21][15] = GLOW_CYAN_GREEN
    canvas[20][14] = GLOW_CYAN_GREEN
    canvas[20][16] = GLOW_CYAN_GREEN
    canvas[20][15] = GLOW_CORE
    # Turret body + bustle glow + commander sight
    fill(10, 10, 22, 15, OLIVE_MAIN)
    fill(21, 10, 25, 14, ARMOR_SLATE)
    fill(23, 11, 24, 13, GLOW_ORANGE)
    fill(14, 7, 17, 10, OLIVE_LIGHT)
    fill(14, 8, 15, 9, GLOW_CYAN_GREEN)
    # Dual antennas
    fill(21, 4, 21, 9, GUNMETAL_DARK)
    fill(23, 6, 23, 9, GUNMETAL_DARK)
    # Raised diagonal siege pulse cannon barrel + cyan rail
    for i in range(9):
        bx = 12 - i
        by = 11 - (i * 2) // 3
        fill(bx, by, bx + 2, by + 2, GUNMETAL_LIGHT if i > 5 else GUNMETAL)
    for i in range(3, 7):
        bx = 12 - i
        by = 11 - (i * 2) // 3
        canvas[by + 1][bx + 1] = GLOW_CYAN_GREEN
    fill(3, 5, 5, 7, OLIVE_DARK)
    canvas[6][3] = BORE_BLACK

    # 1 px dark outline
    rgba = bytearray(32 * 32 * 4)
    for y in range(32):
        for x in range(32):
            col = canvas[y][x]
            if col is None:
                for oy, ox in ((-1, 0), (1, 0), (0, -1), (0, 1)):
                    ny, nx = y + oy, x + ox
                    if 0 <= ny < 32 and 0 <= nx < 32 and canvas[ny][nx] is not None:
                        col = OUTLINE
                        break
            if col is not None:
                idx = (y * 32 + x) * 4
                rgba[idx : idx + 4] = bytes(col)

    write_png(TEX_ITEM / "main_battle_tank_spawn_egg.png", 32, 32, rgba)
    MOD_ITEM.mkdir(parents=True, exist_ok=True)
    (MOD_ITEM / "main_battle_tank_spawn_egg.json").write_text(
        json.dumps(
            {
                "parent": "minecraft:item/generated",
                "textures": {"layer0": "villagerwarfare:item/main_battle_tank_spawn_egg"},
            },
            indent=2,
        )
        + "\n",
        encoding="utf-8",
    )


if __name__ == "__main__":
    generate_main_battle_tank_model()
    generate_spawn_egg_icon()
    print("Generated Main Battle Tank assets successfully.")
