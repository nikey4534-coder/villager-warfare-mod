"""Generates GeckoLib 4 model, animations, 1024x1024 matte texture, emissive glowmask,
and 32x32 spawn egg icon + item model for the Mechanized Warden (mechanized_warden).

Conventions (verified against GeckoLib 4.9.5 BakedModelFactory$Builtin & RenderUtil):
  - Bedrock coordinates: forward = -Z, rear = +Z, character left = +X, character right = -X, up = +Y.
  - 16 px = 1 block.
  - Target scale: body top Y = 59.5 px (3.72 blocks), antenna tips Y = 68.0 px (4.25 blocks),
    ground contact Y_min = 0.00 px exact.
  - Programmatic look bone (ZERO keyframes in .animation.json per AGENTS.md §3/§4):
      * head_yaw_pitch (parent of animated head_body)

Run from repo root:
    python tools/model_gen/generate_mechanized_warden_assets.py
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
# Palette: Deep Sculk Organic + Villager Warfare Military + Crimson/Amber BCI
# -----------------------------------------------------------------------------
# Organic Warden sculk & bone palette
SCULK_DEEP: Color = (12, 34, 44, 255)         # #0C222C base deep sculk flesh
SCULK_MID: Color = (18, 52, 66, 255)          # #123442 highlighted sculk ridge
SCULK_DARK: Color = (7, 20, 27, 255)          # #07141B recessed sculk cavity / maw
SCULK_TEAL_SPOT: Color = (28, 98, 110, 255)   # #1C626E organic sculk speckles
BONE_IVORY: Color = (210, 204, 174, 255)      # #D2CCAE Warden bone ribs / shoulder crest
BONE_SHADE: Color = (162, 156, 128, 255)      # #A29C80 shaded bone edges
BONE_CREAM: Color = (228, 224, 198, 255)      # #E4E0C6 top bone highlight

# Villager Warfare matte military armor palette
OLIVE_MAIN: Color = (84, 96, 62, 255)         # #54603E matte olive-drab armor
OLIVE_DARK: Color = (54, 64, 42, 255)         # #36402A shaded olive armor
OLIVE_LIGHT: Color = (108, 120, 82, 255)      # #6C7852 worn olive highlight
ARMOR_SLATE: Color = (62, 68, 70, 255)        # #3E4446 weathered slate armor
GUNMETAL: Color = (86, 92, 98, 255)           # #565C62 riveted steel clamps/hammer
GUNMETAL_DARK: Color = (44, 48, 54, 255)      # #2C3036 dark mechanical recesses
GUNMETAL_LIGHT: Color = (128, 134, 140, 255)  # #80868C hammered steel edges / bolts
STEEL_PISTON: Color = (168, 174, 182, 255)    # #A8AEB6 hydraulic piston rods
CABLE_DARK: Color = (26, 30, 34, 255)         # #1A1E22 neural cable casing
HAZARD_YELLOW: Color = (228, 182, 38, 255)    # #E4B626 warning hazard stripes
RUST_ACCENT: Color = (112, 82, 54, 255)       # #705236 subtle battle grime/rust
OUTLINE: Color = (20, 24, 28, 255)

# Dual emissive narrative coding:
#   Cyan-turquoise = captive Warden sculk soul & kinetic energy
#   Crimson-red / Amber-orange = invasive Brain-Computer Interface (BCI) override hardware
GLOW_SCULK_CYAN: Color = (36, 232, 212, 255)  # #24E8D4 soul-core / tendrils / kinetic coils
GLOW_SCULK_BRIGHT: Color = (158, 255, 246, 255)
GLOW_SCULK_DEEP: Color = (18, 132, 136, 255)
GLOW_BCI_RED: Color = (255, 52, 32, 255)      # #FF3420 invasive BCI visor & override LEDs
GLOW_BCI_HOT: Color = (255, 164, 96, 255)     # #FFA460 visor inner core
GLOW_AMBER: Color = (255, 162, 36, 255)       # #FFA224 cable rings / BCI status
GLOW_ORANGE_VENT: Color = (255, 114, 28, 255) # #FF721C dorsal backpack heat louvers
GLOW_ORANGE_HOT: Color = (255, 206, 98, 255)


# -----------------------------------------------------------------------------
# Procedural Pixel-Art Painters
# -----------------------------------------------------------------------------
def _draw_outline(atlas: DualTextureAtlas, rect: Tuple[int, int, int, int], min_dim: int = 4) -> None:
    x0, y0, w, h = rect
    if w < min_dim or h < min_dim:
        return
    for dx in range(w):
        atlas.set_px(x0 + dx, y0, OUTLINE)
        atlas.set_px(x0 + dx, y0 + h - 1, OUTLINE)
    for dy in range(h):
        atlas.set_px(x0, y0 + dy, OUTLINE)
        atlas.set_px(x0 + w - 1, y0 + dy, OUTLINE)


def _draw_rivets(atlas: DualTextureAtlas, rect: Tuple[int, int, int, int], col: Color = GUNMETAL_LIGHT) -> None:
    x0, y0, w, h = rect
    if w < 6 or h < 6:
        return
    for rx in (x0 + 1, x0 + w - 2):
        for ry in (y0 + 1, y0 + h - 2):
            atlas.set_px(rx, ry, col)


def matte(color: Color, noise: int = 5, border: int = -12, emissive: bool = False, rivets: bool = False, grime: bool = False):
    def paint(atlas: DualTextureAtlas, rect: Tuple[int, int, int, int]) -> None:
        atlas.fill_matte(rect, color, noise=noise, border_delta=border, emissive=emissive)
        x0, y0, w, h = rect
        if grime and not emissive and w >= 5 and h >= 5:
            for dy in range(1, h - 1):
                for dx in range(1, w - 1):
                    hv = ((x0 + dx) * 374761393 ^ (y0 + dy) * 668265263) & 0xFF
                    if hv < 16:
                        atlas.set_px(x0 + dx, y0 + dy, shade(RUST_ACCENT, atlas.rng.randint(-8, 8)))
                    elif hv > 242:
                        atlas.set_px(x0 + dx, y0 + dy, shade(color, -18))
        if rivets and not emissive:
            _draw_rivets(atlas, rect)
    return paint


def olive_plate(rivets: bool = True, grime: bool = True):
    def paint(atlas: DualTextureAtlas, rect: Tuple[int, int, int, int]) -> None:
        atlas.fill_matte(rect, OLIVE_MAIN, noise=6, border_delta=-14)
        x0, y0, w, h = rect
        for dy in range(1, max(1, h - 1)):
            for dx in range(1, max(1, w - 1)):
                hv = (((x0 + dx) // 2) * 73856093 ^ ((y0 + dy) // 2) * 19349663) & 0xFF
                if hv < 36:
                    atlas.set_px(x0 + dx, y0 + dy, shade(OLIVE_DARK, atlas.rng.randint(-5, 5)))
                elif hv > 224:
                    atlas.set_px(x0 + dx, y0 + dy, shade(OLIVE_LIGHT, atlas.rng.randint(-5, 5)))
                elif grime and 115 <= hv <= 122:
                    atlas.set_px(x0 + dx, y0 + dy, shade(RUST_ACCENT, atlas.rng.randint(-6, 6)))
        _draw_outline(atlas, rect, min_dim=5)
        if rivets:
            _draw_rivets(atlas, rect)
    return paint


def steel_plate(base: Color = GUNMETAL, rivets: bool = True, grime: bool = True):
    def paint(atlas: DualTextureAtlas, rect: Tuple[int, int, int, int]) -> None:
        atlas.fill_matte(rect, base, noise=6, border_delta=-14)
        x0, y0, w, h = rect
        if grime and w >= 5 and h >= 5:
            for dy in range(1, h - 1):
                for dx in range(1, w - 1):
                    hv = ((x0 + dx) * 19349663 ^ (y0 + dy) * 83492791) & 0xFF
                    if hv < 18:
                        atlas.set_px(x0 + dx, y0 + dy, shade(RUST_ACCENT, -6))
                    elif hv > 236:
                        atlas.set_px(x0 + dx, y0 + dy, shade(GUNMETAL_LIGHT, -6))
        _draw_outline(atlas, rect, min_dim=4)
        if rivets:
            _draw_rivets(atlas, rect)
    return paint


def hazard(stripe_w: int = 2, flip: bool = False):
    def paint(atlas: DualTextureAtlas, rect: Tuple[int, int, int, int]) -> None:
        x0, y0, w, h = rect
        for dy in range(h):
            for dx in range(w):
                idx = (dx - dy) if flip else (dx + dy)
                band = (idx // stripe_w) % 2
                col = HAZARD_YELLOW if band == 0 else GUNMETAL_DARK
                atlas.set_px(x0 + dx, y0 + dy, shade(col, atlas.rng.randint(-5, 5)))
    return paint


def sculk_skin(veins: bool = False, glow_veins: bool = False):
    """Organic deep-sculk Warden flesh with subtle teal mottling and optional glowing sculk veins."""
    def paint(atlas: DualTextureAtlas, rect: Tuple[int, int, int, int]) -> None:
        x0, y0, w, h = rect
        for dy in range(h):
            for dx in range(w):
                hv = ((x0 + dx) * 73856093 ^ (y0 + dy) * 19349663 ^ ((x0 + dx) * (y0 + dy) * 83492791)) & 0xFF
                if hv < 42:
                    col = shade(SCULK_DARK, atlas.rng.randint(-3, 4))
                    em = False
                elif hv > 218:
                    col = shade(SCULK_MID, atlas.rng.randint(-4, 5))
                    em = False
                elif veins and 118 <= hv <= 130:
                    col = GLOW_SCULK_CYAN if glow_veins else SCULK_TEAL_SPOT
                    em = glow_veins
                else:
                    col = shade(SCULK_DEEP, atlas.rng.randint(-4, 4))
                    em = False
                atlas.set_px(x0 + dx, y0 + dy, col, emissive=em)
    return paint


def sculk_bone_shoulder():
    """Organic sculk arm outer/front face with pale ivory bone ridge cascading down from shoulder."""
    def paint(atlas: DualTextureAtlas, rect: Tuple[int, int, int, int]) -> None:
        sculk_skin(veins=True, glow_veins=True)(atlas, rect)
        x0, y0, w, h = rect
        for dy in range(h):
            frac_y = dy / max(1.0, h - 1.0)
            for dx in range(w):
                frac_x = abs((dx / max(1.0, w - 1.0)) - 0.5) * 2.0
                # Iconic jagged Warden bone shoulder plate covering top ~55% of arm
                jagged_limit = 0.56 - 0.16 * frac_x + 0.08 * math.sin(dx * 1.45)
                if frac_y < jagged_limit and frac_x < 0.82:
                    if frac_y > jagged_limit - 0.10 or frac_x > 0.66:
                        col = shade(BONE_SHADE, atlas.rng.randint(-6, 6))
                    elif frac_y < 0.20:
                        col = shade(BONE_CREAM, atlas.rng.randint(-5, 5))
                    else:
                        col = shade(BONE_IVORY, atlas.rng.randint(-7, 7))
                    atlas.set_px(x0 + dx, y0 + dy, col, emissive=False)
                elif frac_y > 0.66 and frac_x < 0.45 and ((dx + dy) % 4 == 0):
                    # Glowing cyan sculk veins on lower forearm
                    atlas.set_px(x0 + dx, y0 + dy, GLOW_SCULK_CYAN, emissive=True)
    return paint


def warden_face_maw():
    """Warden front skull face with iconic dark sculk skin and wide gaping shadowed maw."""
    def paint(atlas: DualTextureAtlas, rect: Tuple[int, int, int, int]) -> None:
        sculk_skin(veins=False)(atlas, rect)
        x0, y0, w, h = rect
        # Subtle brighter teal brow/cheek framing pixels
        for dx in range(1, max(1, w - 1)):
            atlas.set_px(x0 + dx, y0 + 1, SCULK_MID)
        # Wide gaping Warden maw in lower half (y in 45%..84%, x in 20%..80%)
        mx0 = int(w * 0.18)
        mx1 = int(w * 0.82)
        my0 = int(h * 0.46)
        my1 = int(h * 0.84)
        for dy in range(my0, min(h, my1)):
            for dx in range(mx0, min(w, mx1)):
                # Arch shape at top corners & flat/stepped bottom jaw
                in_corner = (dy == my0 and (dx == mx0 or dx == mx1 - 1))
                in_jaw_notch = (dy >= my1 - 2 and int(w * 0.32) <= dx < int(w * 0.68))
                if in_corner or in_jaw_notch:
                    atlas.set_px(x0 + dx, y0 + dy, SCULK_TEAL_SPOT)
                else:
                    atlas.set_px(x0 + dx, y0 + dy, SCULK_DARK)
            # Teal lip rim around maw
            if mx0 - 1 >= 0:
                atlas.set_px(x0 + mx0 - 1, y0 + dy, SCULK_MID)
            if mx1 < w:
                atlas.set_px(x0 + mx1, y0 + dy, SCULK_MID)
        for dx in range(mx0, min(w, mx1)):
            if my0 - 1 >= 0:
                atlas.set_px(x0 + dx, y0 + my0 - 1, SCULK_MID)
    return paint


def soul_core_heart(bright: bool = False):
    """Swirling glowing cyan-turquoise Warden soul-core cavity with organic dark sculk negative space."""
    def paint(atlas: DualTextureAtlas, rect: Tuple[int, int, int, int]) -> None:
        x0, y0, w, h = rect
        cx, cy = (w - 1) * 0.5, (h - 1) * 0.5
        for dy in range(h):
            for dx in range(w):
                nx = (dx - cx) / max(1.0, w * 0.5)
                ny = (dy - cy) / max(1.0, h * 0.5)
                dist = math.sqrt(nx * nx * 1.35 + ny * ny * 0.85)
                # Swirling organic soul-wisps matching vanilla Minecraft Warden chest texture
                swirl = 0.26 * math.sin(dx * 0.95 + dy * 0.65) + 0.20 * math.cos(dy * 1.15 - dx * 0.85)
                hv = ((dx * 73856093) ^ (dy * 19349663)) & 0xFF
                val = dist + swirl
                if val < (0.36 if bright else 0.26) and hv > 60:
                    atlas.set_px(x0 + dx, y0 + dy, GLOW_SCULK_BRIGHT, emissive=True)
                elif val < (0.68 if bright else 0.56) and hv > 52:
                    atlas.set_px(x0 + dx, y0 + dy, GLOW_SCULK_CYAN, emissive=True)
                elif val < (0.90 if bright else 0.78) and hv > 85:
                    atlas.set_px(x0 + dx, y0 + dy, GLOW_SCULK_DEEP, emissive=True)
                else:
                    atlas.set_px(x0 + dx, y0 + dy, SCULK_DARK if hv > 90 else SCULK_DEEP, emissive=False)
    return paint


def bci_status_leds():
    """Three crisp horizontal crimson BCI telemetry LED bars recessed inside dark gunmetal panel."""
    def paint(atlas: DualTextureAtlas, rect: Tuple[int, int, int, int]) -> None:
        steel_plate(GUNMETAL_DARK, rivets=False, grime=False)(atlas, rect)
        x0, y0, w, h = rect
        for row_idx, frac in enumerate((0.26, 0.50, 0.74)):
            ry = y0 + max(1, min(h - 2, int(h * frac)))
            bar_end = w - (2 if row_idx != 1 else 3)
            for dx in range(1, max(2, bar_end)):
                col = GLOW_BCI_HOT if (dx == 2 and row_idx == 0) else GLOW_BCI_RED
                atlas.set_px(x0 + dx, ry, col, emissive=True)
    return paint


def bci_red_visor():
    """Menacing horizontal crimson-red BCI override slit with hot orange-white center core."""
    def paint(atlas: DualTextureAtlas, rect: Tuple[int, int, int, int]) -> None:
        x0, y0, w, h = rect
        cy = (h - 1) * 0.5
        for dy in range(h):
            for dx in range(w):
                if dx == 0 or dx == w - 1 or dy == 0 or dy == h - 1:
                    atlas.set_px(x0 + dx, y0 + dy, (120, 18, 14, 255), emissive=True)
                elif abs(dy - cy) < 0.6 and 2 <= dx < w - 2:
                    atlas.set_px(x0 + dx, y0 + dy, GLOW_BCI_HOT, emissive=True)
                else:
                    atlas.set_px(x0 + dx, y0 + dy, GLOW_BCI_RED, emissive=True)
    return paint


def orange_louver_vent():
    """Glowing orange radiator louver grille for the dorsal BCI neural relay backpack."""
    def paint(atlas: DualTextureAtlas, rect: Tuple[int, int, int, int]) -> None:
        x0, y0, w, h = rect
        for dy in range(h):
            for dx in range(w):
                if dx == 0 or dx == w - 1 or dy == 0 or dy == h - 1:
                    atlas.set_px(x0 + dx, y0 + dy, GUNMETAL_DARK)
                elif dy % 2 == 0:
                    atlas.set_px(x0 + dx, y0 + dy, shade(GUNMETAL_DARK, 12))
                else:
                    hot = 2 <= dx < w - 2
                    atlas.set_px(x0 + dx, y0 + dy, GLOW_ORANGE_HOT if hot else GLOW_ORANGE_VENT, emissive=True)
    return paint


def neural_cable_segmented():
    """Segmented black-and-amber armored neural fiber cable wrapping shoulders/neck."""
    def paint(atlas: DualTextureAtlas, rect: Tuple[int, int, int, int]) -> None:
        x0, y0, w, h = rect
        for dy in range(h):
            for dx in range(w):
                stripe = ((dx + dy) % 3) == 0
                if stripe:
                    atlas.set_px(x0 + dx, y0 + dy, GLOW_AMBER, emissive=True)
                else:
                    atlas.set_px(x0 + dx, y0 + dy, shade(CABLE_DARK, atlas.rng.randint(-4, 6)))
    return paint


def kinetic_coil_window():
    """Recessed glowing cyan sculk-kinetic energy capacitor bars inlaid into gauntlet & T-hammer."""
    def paint(atlas: DualTextureAtlas, rect: Tuple[int, int, int, int]) -> None:
        x0, y0, w, h = rect
        for dy in range(h):
            for dx in range(w):
                if dx == 0 or dx == w - 1 or dy == 0 or dy == h - 1:
                    atlas.set_px(x0 + dx, y0 + dy, GUNMETAL_DARK)
                elif dy % 2 == 1:
                    col = GLOW_SCULK_BRIGHT if (w >= 4 and 1 < dx < w - 2) else GLOW_SCULK_CYAN
                    atlas.set_px(x0 + dx, y0 + dy, col, emissive=True)
                else:
                    atlas.set_px(x0 + dx, y0 + dy, GUNMETAL_DARK)
    return paint


def bone_claw_plate():
    """Pale ivory-cream mutated Warden bone talon/crest with shaded root and crisp outline."""
    def paint(atlas: DualTextureAtlas, rect: Tuple[int, int, int, int]) -> None:
        x0, y0, w, h = rect
        for dy in range(h):
            frac_y = dy / max(1.0, h - 1.0)
            for dx in range(w):
                if frac_y < 0.22:
                    col = shade(BONE_SHADE, atlas.rng.randint(-5, 5))
                elif frac_y > 0.72:
                    col = shade(BONE_CREAM, atlas.rng.randint(-4, 4))
                else:
                    col = shade(BONE_IVORY, atlas.rng.randint(-6, 6))
                atlas.set_px(x0 + dx, y0 + dy, col)
        _draw_outline(atlas, rect, min_dim=4)
    return paint


def sculk_fused_flesh():
    """Dense mutated sculk muscle & glowing cyan vein tissue bridging organic forearm into warhammer."""
    def paint(atlas: DualTextureAtlas, rect: Tuple[int, int, int, int]) -> None:
        x0, y0, w, h = rect
        for dy in range(h):
            for dx in range(w):
                hv = ((x0 + dx) * 73856093 ^ (y0 + dy) * 19349663 ^ ((x0 + dx) * (y0 + dy) * 83492791)) & 0xFF
                vein_wave = math.sin((dx * 0.85) + (dy * 0.55)) + math.cos((dy * 0.90) - (dx * 0.45))
                if vein_wave > 1.38 and hv > 70:
                    atlas.set_px(x0 + dx, y0 + dy, GLOW_SCULK_BRIGHT if hv > 195 else GLOW_SCULK_CYAN, emissive=True)
                elif hv < 50:
                    atlas.set_px(x0 + dx, y0 + dy, shade(SCULK_DARK, atlas.rng.randint(-3, 4)))
                elif hv > 210:
                    atlas.set_px(x0 + dx, y0 + dy, shade(SCULK_MID, atlas.rng.randint(-4, 5)))
                else:
                    atlas.set_px(x0 + dx, y0 + dy, shade(SCULK_DEEP, atlas.rng.randint(-4, 4)))
    return paint


def hammer_side_panel(sculk_creep: bool = False):
    """Matte olive-drab hammer cheek armor with hazard borders and optional fused sculk-vein overgrowth."""
    def paint(atlas: DualTextureAtlas, rect: Tuple[int, int, int, int]) -> None:
        olive_plate(rivets=True, grime=True)(atlas, rect)
        x0, y0, w, h = rect
        # Yellow-black hazard warning trim strip along top & bottom edges of hammer cheek
        band_h = max(2, min(3, h // 4))
        for dy in range(h):
            if dy < band_h or dy >= h - band_h:
                for dx in range(w):
                    col = HAZARD_YELLOW if ((dx + dy) // 2) % 2 == 0 else GUNMETAL_DARK
                    atlas.set_px(x0 + dx, y0 + dy, shade(col, atlas.rng.randint(-4, 4)))
        if sculk_creep and w >= 6 and h >= 6:
            # Organic dark-sculk tissue & cyan vein roots creeping down from top fused weld edge
            for dy in range(h):
                frac_y = dy / max(1.0, h - 1.0)
                for dx in range(w):
                    jagged = 0.28 + 0.12 * math.sin(dx * 1.15)
                    if frac_y < jagged:
                        hv = ((x0 + dx) * 374761393 ^ (y0 + dy) * 668265263) & 0xFF
                        if frac_y > jagged - 0.08 and hv > 140:
                            atlas.set_px(x0 + dx, y0 + dy, GLOW_SCULK_CYAN, emissive=True)
                        elif hv > 205:
                            atlas.set_px(x0 + dx, y0 + dy, SCULK_MID, emissive=False)
                        else:
                            atlas.set_px(x0 + dx, y0 + dy, SCULK_DEEP if hv > 80 else SCULK_DARK, emissive=False)
        _draw_outline(atlas, rect, min_dim=4)
    return paint


def hammer_anvil_face():
    """Heavy flat steel striking face with bold corner bolts and forged battle scratches."""
    def paint(atlas: DualTextureAtlas, rect: Tuple[int, int, int, int]) -> None:
        steel_plate(GUNMETAL_LIGHT, rivets=False, grime=True)(atlas, rect)
        x0, y0, w, h = rect
        # Recessed darker center seam + 4 chunky bolted corner studs
        if w >= 6 and h >= 6:
            cy = h // 2
            for dx in range(2, w - 2):
                atlas.set_px(x0 + dx, y0 + cy, GUNMETAL_DARK)
            for bx in (2, w - 3):
                for by in (2, h - 3):
                    atlas.set_px(x0 + bx, y0 + by, OUTLINE)
                    atlas.set_px(x0 + bx - 1, y0 + by - 1, STEEL_PISTON)
    return paint


def box_centered(
    model: GeoModelBuilder,
    bone: str,
    cx: float,
    y0: float,
    cz: float,
    w: float,
    h: float,
    d: float,
    painter,
    face_painters: Optional[Dict] = None,
    pivot: Optional[List[float]] = None,
    rotation: Optional[List[float]] = None,
    inflate: float = 0.0,
) -> None:
    model.add_cube(
        bone,
        origin=[cx - w * 0.5, y0, cz - d * 0.5],
        size=[w, h, d],
        painter=painter,
        face_painters=face_painters,
        pivot=pivot,
        rotation=rotation,
        inflate=inflate,
    )


# -----------------------------------------------------------------------------
# 1. Legs & Armored Hydraulic Greaves (Y = 0.0 .. 19.5 px, exact Y_min = 0.00 px)
# -----------------------------------------------------------------------------
def build_legs(model: GeoModelBuilder) -> None:
    for is_left in (True, False):
        sx = 1.0 if is_left else -1.0
        bname = "left_leg" if is_left else "right_leg"
        lx = sx * 8.2

        # Heavy armored iron sabaton boot base (exact Y = 0.00 px ground contact!)
        box_centered(model, bname, lx, 0.0, -1.0, 9.6, 3.6, 12.0, steel_plate(GUNMETAL, rivets=True))
        # Yellow-black diagonal hazard toe bumper protruding forward
        box_centered(
            model, bname, lx, 0.0, -6.4, 8.8, 2.8, 3.0,
            matte(GUNMETAL_DARK),
            face_painters={"north": hazard(stripe_w=2, flip=not is_left), "up": hazard(stripe_w=2, flip=not is_left)},
        )
        # Heel stabilizer block
        box_centered(model, bname, lx, 0.0, 5.2, 8.2, 2.8, 2.2, steel_plate(GUNMETAL_DARK, rivets=False))

        # Armored steel shin greave + olive side plates (Y = 3.2 .. 11.4)
        box_centered(model, bname, lx, 3.2, -0.4, 9.8, 8.2, 9.8, steel_plate(GUNMETAL, rivets=True))
        box_centered(model, bname, lx + sx * 4.9, 4.0, -0.4, 1.4, 6.8, 7.6, olive_plate(rivets=True))
        # Ankle cuff ring
        box_centered(model, bname, lx, 2.8, -0.4, 10.4, 1.8, 10.4, steel_plate(GUNMETAL_DARK, rivets=False))

        # Organic deep-sculk thigh (Y = 10.0 .. 19.8, visible above greaves!)
        box_centered(model, bname, lx, 10.0, 0.0, 8.4, 9.8, 8.4, sculk_skin(veins=True, glow_veins=True))

        # Chunky riveted front knee guard + side hinge bolts (Y = 10.2 .. 15.8)
        box_centered(model, bname, lx, 10.2, -4.8, 8.4, 5.6, 2.8, steel_plate(GUNMETAL_LIGHT, rivets=True))
        box_centered(model, bname, lx, 10.8, -5.8, 6.4, 4.0, 1.2, olive_plate(rivets=False))
        box_centered(model, bname, lx + sx * 4.7, 11.4, -1.0, 1.8, 3.2, 3.2, steel_plate(GUNMETAL_DARK, rivets=False))

        # Asymmetric thigh armor strap (olive hazard plate on right thigh, steel strap on left thigh)
        if not is_left:
            box_centered(model, bname, lx - 0.5, 15.0, -0.6, 9.4, 4.2, 9.2, olive_plate(rivets=True))
            box_centered(model, bname, lx - 0.5, 14.4, -4.8, 8.6, 1.6, 1.2, hazard(stripe_w=2))
        else:
            box_centered(model, bname, lx, 15.4, 0.0, 9.2, 2.2, 9.2, steel_plate(GUNMETAL, rivets=True))

        # External outer-side hydraulic shock absorber piston spanning ankle to upper thigh
        px = lx + sx * 5.6
        box_centered(model, bname, px, 5.0, 1.2, 2.0, 6.4, 2.0, steel_plate(GUNMETAL_DARK, rivets=False))
        box_centered(model, bname, px, 11.2, 1.2, 1.3, 6.4, 1.3, matte(STEEL_PISTON, noise=2, border=-6))
        box_centered(model, bname, px - sx * 0.6, 16.8, 1.2, 2.4, 2.2, 2.4, steel_plate(GUNMETAL, rivets=False))


# -----------------------------------------------------------------------------
# 2. Broad Warden Torso, Soul-Core Containment Cage & Dorsal BCI Backpack
# -----------------------------------------------------------------------------
def build_torso_and_backpack(model: GeoModelBuilder) -> None:
    # Pelvis & lower waist organic sculk core (Y = 18.2 .. 24.0)
    box_centered(model, "torso", 0.0, 18.2, 0.0, 23.0, 6.0, 13.6, sculk_skin(veins=True, glow_veins=False))
    # Armored belt buckle & side hip clamp plates
    box_centered(model, "torso", 0.0, 21.0, 0.0, 24.4, 2.4, 14.4, steel_plate(GUNMETAL_DARK, rivets=True))
    for sx in (-1.0, 1.0):
        box_centered(model, "torso", sx * 12.2, 17.8, 0.5, 2.2, 5.6, 9.6, olive_plate(rivets=True))

    # Massive broad Warden upper torso (Y = 23.5 .. 45.2, W = 28.0, D = 16.0)
    box_centered(model, "torso", 0.0, 23.5, -0.4, 28.0, 21.7, 16.0, sculk_skin(veins=True, glow_veins=False))
    # Broad organic trapezius neck collar
    box_centered(model, "torso", 0.0, 44.0, -0.8, 21.0, 2.8, 13.2, sculk_skin(veins=False))

    # Recessed Glowing Cyan-Turquoise Soul-Core Cavity on chest front (Z = -8.6)
    box_centered(
        model, "torso", 0.0, 26.2, -8.3, 18.2, 14.4, 1.0,
        matte(SCULK_DARK),
        face_painters={"north": soul_core_heart(bright=False)},
    )
    # Pulsing soul-core glow overlay (animated subtle scale/pulse in idle & sonic charge!)
    box_centered(
        model, "soul_core_pulse", 0.0, 27.0, -8.65, 16.4, 12.8, 0.6,
        matte(SCULK_DARK),
        face_painters={"north": soul_core_heart(bright=True)},
    )

    # 4 pairs of iconic horizontal Warden ivory-bone ribs framing the glowing soul heart
    for ry in (27.2, 30.6, 34.0, 37.4):
        for sx in (-1.0, 1.0):
            box_centered(model, "torso", sx * 6.8, ry, -8.9, 5.6, 2.0, 1.4, matte(BONE_IVORY, noise=6, border=-14))

    # Heavy Bolted Gunmetal Acoustic Containment Cage bolted over the chest (Z = -9.9..-8.6)
    # Upper & lower horizontal steel frame beams with centered yellow-black hazard strips
    box_centered(model, "torso", 0.0, 40.4, -9.2, 22.4, 2.6, 2.4, steel_plate(GUNMETAL, rivets=True))
    box_centered(model, "torso", 0.0, 40.8, -10.1, 7.6, 1.8, 1.0, hazard(stripe_w=2))
    box_centered(model, "torso", 0.0, 24.4, -9.2, 22.4, 2.4, 2.4, steel_plate(GUNMETAL, rivets=True))
    box_centered(model, "torso", 0.0, 24.8, -10.1, 7.6, 1.6, 1.0, hazard(stripe_w=2, flip=True))
    # Outer left/right vertical stanchions & 2 inner containment bars
    for sx in (-1.0, 1.0):
        box_centered(model, "torso", sx * 10.2, 24.4, -9.3, 2.2, 18.6, 2.4, steel_plate(GUNMETAL, rivets=True))
        box_centered(model, "torso", sx * 3.8, 26.2, -9.5, 1.8, 14.8, 1.8, steel_plate(GUNMETAL_LIGHT, rivets=False))
        # Side chest harness straps locking cage around the torso to the dorsal backpack
        box_centered(model, "torso", sx * 14.2, 30.8, 0.2, 1.6, 2.4, 17.6, steel_plate(GUNMETAL, rivets=True))
        box_centered(model, "torso", sx * 14.2, 39.2, 0.2, 1.6, 2.2, 17.6, steel_plate(GUNMETAL_DARK, rivets=False))

    # Over-the-shoulder prominent segmented black-and-amber neural fiber cables (chest cage -> dorsal backpack)
    for sx in (-1.0, 1.0):
        box_centered(
            model, "torso", sx * 7.8, 42.4, -7.8, 2.8, 5.2, 2.8,
            neural_cable_segmented(),
            pivot=[sx * 7.8, 45.0, -7.8], rotation=[26.0, 0.0, 0.0],
        )
        box_centered(
            model, "torso", sx * 8.2, 45.4, -0.4, 2.8, 2.8, 13.0,
            neural_cable_segmented(),
        )
        box_centered(
            model, "torso", sx * 8.2, 42.6, 6.4, 2.8, 5.4, 2.8,
            neural_cable_segmented(),
            pivot=[sx * 8.2, 45.4, 6.4], rotation=[-24.0, 0.0, 0.0],
        )

    # --- DORSAL BCI NEURAL INHIBITOR & COMMAND RELAY BACKPACK (child bone bci_backpack, Z = +7.4..+17.4) ---
    bp = "bci_backpack"
    # Main armored olive-drab neural relay housing bolted to spine
    box_centered(model, bp, 0.0, 24.4, 11.4, 19.6, 20.6, 8.2, olive_plate(rivets=True))
    # Heavy dark gunmetal frame rails & bottom spine mount
    box_centered(model, bp, 0.0, 22.8, 10.6, 16.4, 2.6, 6.8, steel_plate(GUNMETAL_DARK, rivets=True))
    box_centered(model, bp, 0.0, 44.4, 11.4, 20.6, 2.0, 8.8, steel_plate(GUNMETAL, rivets=True))
    # Yellow-black diagonal hazard warning bars on outer vertical edges of backpack
    for sx in (-1.0, 1.0):
        box_centered(
            model, bp, sx * 9.4, 34.8, 15.2, 2.2, 9.2, 1.4,
            matte(GUNMETAL_DARK),
            face_painters={"south": hazard(stripe_w=2, flip=(sx < 0)), "east" if sx > 0 else "west": hazard(stripe_w=2)},
        )
        box_centered(
            model, bp, sx * 9.4, 25.0, 15.2, 2.2, 5.2, 1.4,
            matte(GUNMETAL_DARK),
            face_painters={"south": hazard(stripe_w=2, flip=(sx > 0))},
        )
    # Recessed lower glowing orange heat radiator vent (weakpoint visual landmark!)
    box_centered(
        model, bp, 2.2, 26.8, 15.4, 8.2, 7.2, 1.4,
        matte(GUNMETAL_DARK),
        face_painters={"south": orange_louver_vent()},
    )
    # Side glowing orange radiator pod (left side +X of backpack)
    box_centered(
        model, bp, 10.6, 27.6, 11.6, 2.6, 7.6, 5.6,
        olive_plate(rivets=False),
        face_painters={"south": orange_louver_vent(), "east": orange_louver_vent()},
    )
    # Upper-right crimson BCI override telemetry panel (3 crisp LED bars) & twin vertical glowing neural capacitors
    box_centered(
        model, bp, -5.0, 36.6, 15.4, 5.8, 6.2, 1.6,
        steel_plate(GUNMETAL, rivets=True),
        face_painters={"south": bci_status_leds()},
    )
    box_centered(
        model, bp, 2.8, 36.8, 15.5, 4.6, 6.0, 1.4,
        matte(GUNMETAL_DARK),
        face_painters={"south": orange_louver_vent()},
    )
    # Armored vertical conduit piping running up center-left of backpack
    box_centered(model, bp, -4.4, 26.8, 15.6, 1.6, 9.2, 1.4, steel_plate(GUNMETAL_LIGHT, rivets=False))
    box_centered(model, bp, -2.0, 26.8, 15.6, 1.4, 9.2, 1.4, steel_plate(GUNMETAL_LIGHT, rivets=False))

    # Dual unequal tall tactical command antennas on top of dorsal backpack
    box_centered(model, "antenna_tall", -5.8, 46.2, 11.4, 2.4, 2.8, 2.4, steel_plate(GUNMETAL_DARK, rivets=False))
    box_centered(model, "antenna_tall", -5.8, 49.0, 11.4, 1.3, 19.0, 1.3, matte(GUNMETAL, noise=2))
    box_centered(model, "antenna_tall", -5.8, 67.4, 11.4, 1.8, 1.6, 1.8, matte(GLOW_BCI_RED, noise=0, emissive=True))

    box_centered(model, "antenna_short", 5.8, 46.2, 11.4, 2.2, 2.4, 2.2, steel_plate(GUNMETAL_DARK, rivets=False))
    box_centered(model, "antenna_short", 5.8, 48.6, 11.4, 1.1, 13.8, 1.1, matte(GUNMETAL_DARK, noise=2))
    box_centered(model, "antenna_short", 5.8, 62.0, 11.4, 1.6, 1.4, 1.6, matte(GLOW_AMBER, noise=0, emissive=True))

    # Curved neck neural cables jacking directly from backpack into back of skull
    for sx in (-1.0, 1.0):
        box_centered(
            model, bp, sx * 6.0, 45.2, 7.6, 2.4, 7.0, 2.4,
            neural_cable_segmented(),
            pivot=[sx * 6.0, 48.5, 7.6], rotation=[22.0, 0.0, -sx * 8.0],
        )


# -----------------------------------------------------------------------------
# 3. Warden Head, Bolted BCI Cranial Clamp, Red Override Visor & Clamped Tendrils
# -----------------------------------------------------------------------------
def build_head(model: GeoModelBuilder) -> None:
    hb = "head_body"
    # Iconic wide blocky Minecraft Warden skull (W = 19.0, H = 14.6, D = 13.6, Y = 45.0..59.6)
    box_centered(
        model, hb, 0.0, 45.0, -1.6, 19.0, 14.6, 13.6,
        sculk_skin(veins=True, glow_veins=False),
        face_painters={"north": warden_face_maw()},
    )

    # Brutal bolted gunmetal BCI Cranial Control Halo & Blindfold Visor Housing (Y = 52.6..57.8)
    box_centered(model, hb, 0.0, 52.6, -8.8, 20.4, 5.0, 2.4, steel_plate(GUNMETAL, rivets=True))
    # Menacing glowing CRIMSON-RED BCI override visor slit across face
    box_centered(
        model, hb, 0.0, 54.0, -9.9, 14.6, 2.2, 0.8,
        matte(GUNMETAL_DARK),
        face_painters={"north": bci_red_visor()},
    )
    # Side temple clamping plates & rear skull neural jack plate
    for sx in (-1.0, 1.0):
        box_centered(model, hb, sx * 9.8, 52.6, -1.4, 1.8, 4.8, 15.2, steel_plate(GUNMETAL, rivets=True))
    box_centered(model, hb, 0.0, 52.2, 5.4, 19.6, 5.4, 1.8, steel_plate(GUNMETAL_DARK, rivets=True))
    # Central top crown bolted locking strap running front-to-back across top of skull
    box_centered(model, hb, 0.0, 57.4, -8.8, 4.2, 3.0, 2.4, steel_plate(GUNMETAL_LIGHT, rivets=True))
    box_centered(model, hb, 0.0, 59.4, -1.6, 4.2, 1.4, 14.6, steel_plate(GUNMETAL, rivets=True))
    box_centered(model, hb, 0.0, 57.4, 5.4, 4.2, 2.8, 2.0, steel_plate(GUNMETAL_DARK, rivets=False))

    # Iconic Blocky Acoustic Tendril-Horns clamped inside BCI Signal Transceiver Brackets
    for is_left in (True, False):
        sx = 1.0 if is_left else -1.0
        tbone = "tendril_l" if is_left else "tendril_r"
        # Organic glowing cyan stair-stepped Warden antler/tendril
        box_centered(model, tbone, sx * 12.2, 53.6, -1.6, 4.6, 2.4, 2.0, matte(SCULK_TEAL_SPOT, noise=4))
        box_centered(model, tbone, sx * 14.8, 55.2, -1.6, 3.2, 4.2, 2.0, matte(GLOW_SCULK_CYAN, noise=3, emissive=True))
        box_centered(model, tbone, sx * 16.4, 58.6, -1.6, 2.8, 3.8, 2.0, matte(GLOW_SCULK_BRIGHT, noise=2, emissive=True))
        box_centered(model, tbone, sx * 12.6, 57.6, -1.6, 2.4, 3.0, 2.0, matte(GLOW_SCULK_CYAN, noise=3, emissive=True))

        # Bolted BCI signal transceiver clamp locked onto outer tendril + red/amber override LED + short whip antenna
        box_centered(model, tbone, sx * 11.4, 53.2, -1.6, 2.2, 3.6, 3.4, steel_plate(GUNMETAL_DARK, rivets=False))
        box_centered(model, tbone, sx * 18.0, 56.6, -1.6, 2.6, 4.4, 3.2, steel_plate(GUNMETAL, rivets=True))
        box_centered(model, tbone, sx * 18.0, 57.4, -3.3, 1.4, 1.4, 0.6, matte(GLOW_BCI_RED, noise=0, emissive=True))
        box_centered(model, tbone, sx * 18.0, 59.2, -3.3, 1.4, 1.0, 0.6, matte(GLOW_AMBER, noise=0, emissive=True))
        box_centered(model, tbone, sx * 18.2, 60.8, -1.6, 1.0, 6.2, 1.0, matte(GUNMETAL_DARK, noise=1))


# -----------------------------------------------------------------------------
# 4. Character's RIGHT Arm (-X): Full Mechanical Hydraulic Siege Gauntlet
# -----------------------------------------------------------------------------
def build_right_mechanical_arm(model: GeoModelBuilder) -> None:
    ra = "right_arm"
    rf = "right_forearm"
    rh = "right_hand"
    rx = -19.5

    # Massive matte olive-drab armored shoulder pauldron with yellow-black hazard stripe band
    box_centered(model, ra, rx - 0.8, 36.2, -0.5, 12.8, 12.6, 14.4, olive_plate(rivets=True))
    box_centered(model, ra, rx - 1.4, 46.8, -0.5, 11.2, 2.4, 12.8, olive_plate(rivets=True))
    # Bold diagonal yellow-black hazard warning trim wrapping front/outer lower shoulder
    box_centered(
        model, ra, rx - 1.2, 36.8, -7.8, 12.2, 3.2, 1.0,
        matte(GUNMETAL_DARK),
        face_painters={"north": hazard(stripe_w=2, flip=True)},
    )
    box_centered(
        model, ra, rx - 7.3, 36.8, -0.5, 1.0, 3.2, 13.6,
        matte(GUNMETAL_DARK),
        face_painters={"west": hazard(stripe_w=2, flip=False)},
    )
    # Shoulder mechanical drum joint connecting into torso
    box_centered(model, ra, -14.2, 37.8, -0.5, 4.4, 7.4, 8.8, steel_plate(GUNMETAL_DARK, rivets=False))

    # Exposed mechanical upper arm & hydraulic piston elbow assembly (Y = 27.0..36.6)
    box_centered(model, ra, rx, 27.6, -0.5, 7.6, 9.2, 7.8, steel_plate(GUNMETAL_DARK, rivets=True))
    # 4 gleaming steel hydraulic piston rods & dark cylinders flanking upper arm
    for ox, oz in ((-3.8, -2.6), (-3.8, 2.2), (3.4, -2.6), (3.4, 2.2)):
        box_centered(model, ra, rx + ox, 31.6, -0.5 + oz, 2.0, 5.2, 2.0, steel_plate(GUNMETAL, rivets=False))
        box_centered(model, ra, rx + ox, 27.6, -0.5 + oz, 1.2, 4.4, 1.2, matte(STEEL_PISTON, noise=2, border=-4))
    # Rear neural/hydraulic power cable looping from shoulder down into elbow
    box_centered(
        model, ra, rx - 4.4, 29.0, 4.2, 2.0, 9.2, 2.0,
        neural_cable_segmented(),
        pivot=[rx - 4.4, 33.6, 4.2], rotation=[-12.0, 0.0, 10.0],
    )
    # Heavy circular/blocky mechanical elbow hinge joint
    box_centered(model, rf, rx, 25.4, -0.5, 10.6, 4.4, 9.6, steel_plate(GUNMETAL, rivets=True))

    # Massive Hydraulic Siege Forearm Gauntlet (Y = 17.4..26.0, W = 11.4, D = 11.6)
    box_centered(model, rf, rx - 0.2, 17.6, -0.5, 11.2, 8.4, 11.4, olive_plate(rivets=True))
    box_centered(model, rf, rx - 0.2, 16.6, -0.5, 12.0, 2.2, 12.2, steel_plate(GUNMETAL, rivets=True))
    # Twin recessed glowing cyan kinetic capacitor tubes inlaid on outer (-X) forearm
    box_centered(
        model, rf, rx - 5.9, 19.2, -2.4, 1.2, 5.4, 2.8,
        matte(GUNMETAL_DARK), face_painters={"west": kinetic_coil_window(), "north": kinetic_coil_window()},
    )
    box_centered(
        model, rf, rx - 5.9, 19.2, 1.4, 1.2, 5.4, 2.8,
        matte(GUNMETAL_DARK), face_painters={"west": kinetic_coil_window(), "south": kinetic_coil_window()},
    )

    # Articulated Oversized Armored Mechanical Fist (child bone right_hand, Y = 10.0..17.4)
    box_centered(model, rh, rx - 0.2, 12.2, -0.5, 10.8, 5.2, 10.4, olive_plate(rivets=True))
    # Armored front knuckle guard & 3 segmented mechanical curling fingers
    box_centered(model, rh, rx - 1.2, 10.6, -4.8, 9.4, 3.6, 2.4, steel_plate(GUNMETAL_LIGHT, rivets=True))
    for fi, fz in enumerate((-3.4, -0.4, 2.6)):
        box_centered(model, rh, rx - 3.0, 8.6, fz, 4.6, 3.8, 2.4, steel_plate(GUNMETAL, rivets=False))
        box_centered(
            model, rh, rx - 0.4, 7.8, fz, 3.4, 2.6, 2.2,
            steel_plate(GUNMETAL_LIGHT, rivets=False),
            pivot=[rx - 0.4, 9.2, fz], rotation=[0.0, 0.0, -24.0],
        )
    # Opposing heavy armored mechanical thumb (inner side +X)
    box_centered(
        model, rh, rx + 4.4, 9.8, -3.2, 3.4, 4.6, 3.4,
        steel_plate(GUNMETAL_LIGHT, rivets=True),
        pivot=[rx + 4.4, 12.4, -3.2], rotation=[18.0, 0.0, 22.0],
    )


# -----------------------------------------------------------------------------
# 5. Character's LEFT Arm (+X): Organic Sculk Arm FUSED Seamlessly Into 90° T-Warhammer
# -----------------------------------------------------------------------------
def build_left_hammer_arm(model: GeoModelBuilder) -> None:
    la = "left_arm"
    lf = "left_forearm"
    lh = "left_hammer"
    lx = 19.0

    # Organic deep-sculk upper arm with jagged ivory bone shoulder ridge (Y = 30.0..44.2)
    box_centered(
        model, la, lx, 30.0, -0.5, 9.4, 14.2, 9.4,
        sculk_skin(veins=True, glow_veins=False),
        face_painters={"north": sculk_bone_shoulder(), "east": sculk_bone_shoulder()},
    )
    # External steel exoskeleton splint & pistons bridging upper arm down into grafted elbow
    box_centered(model, la, lx + 4.8, 36.2, -0.5, 2.0, 8.2, 4.6, steel_plate(GUNMETAL, rivets=True))
    box_centered(model, la, lx + 5.2, 30.0, -2.2, 1.4, 11.6, 1.4, matte(STEEL_PISTON, noise=2, border=-4))
    box_centered(model, la, lx + 5.2, 30.0, 1.4, 1.4, 11.6, 1.4, matte(STEEL_PISTON, noise=2, border=-4))
    # Olive-drab riveted surgical elbow reinforcement plate starting the arm-to-hammer armor transition
    box_centered(model, la, lx + 3.4, 29.8, -0.5, 4.2, 4.6, 8.6, olive_plate(rivets=True))
    # Neural fiber hose arcing from torso neck over left shoulder into arm graft
    box_centered(
        model, la, lx - 3.6, 42.6, -0.5, 5.2, 2.2, 2.2,
        neural_cable_segmented(),
        pivot=[lx - 3.6, 43.7, -0.5], rotation=[0.0, 0.0, -18.0],
    )

    # Organic deep-sculk muscular forearm plunging DEEP into the fused hammer core (Y = 17.8..30.8, ZERO wrist gap!)
    box_centered(
        model, lf, lx, 17.8, -0.5, 9.4, 13.0, 9.4,
        sculk_fused_flesh(),
    )
    # Mid-forearm surgical grafting armor cuff (olive + gunmetal + hazard strip welded onto flesh!)
    box_centered(model, lf, lx, 24.0, -0.5, 10.6, 3.8, 10.4, steel_plate(GUNMETAL, rivets=True))
    box_centered(
        model, lf, lx + 4.9, 24.4, -0.5, 1.6, 3.0, 8.6,
        olive_plate(rivets=True),
        face_painters={"east": hazard(stripe_w=2)},
    )
    # Continuous glowing cyan sculk-energy bypass channel piping energy from forearm flesh straight into hammer core
    box_centered(
        model, lf, lx + 5.1, 19.2, -0.5, 1.2, 5.2, 3.2,
        matte(GUNMETAL_DARK), face_painters={"east": kinetic_coil_window()},
    )

    # --- BIO-MECHANICALLY FUSED 90° T-SHAPED DOUBLE-HEADED WARHAMMER (left_hammer, locked 0° to left_forearm!) ---
    # 1. Swollen Fused Sculk-Flesh Palm/Wrist Graft Core engulfing top of hammer waist (Y = 16.4..23.6)
    box_centered(model, lh, lx, 16.6, -0.5, 10.8, 7.0, 11.4, sculk_fused_flesh())
    # Jagged mutated ivory-bone wrist crest erupting along outer weld seam (echoes shoulder bone!)
    box_centered(model, lh, lx + 5.1, 19.4, -0.5, 1.4, 4.4, 4.8, bone_claw_plate())
    # Angled organic sculk muscle sinews growing directly from lower forearm onto BOTH front & rear hammer decks!
    box_centered(
        model, lh, lx, 18.4, -5.8, 7.4, 5.4, 6.2,
        sculk_fused_flesh(),
        pivot=[lx, 21.1, -5.8], rotation=[-30.0, 0.0, 0.0],
    )
    box_centered(
        model, lh, lx, 18.4, 4.8, 7.4, 5.4, 6.2,
        sculk_fused_flesh(),
        pivot=[lx, 21.1, 4.8], rotation=[30.0, 0.0, 0.0],
    )

    # 2. Diagonal Surgical Hydraulic Fusion Pistons bolting forearm cuff straight into BOTH hammer heads!
    for is_front in (True, False):
        sz = -1.0 if is_front else 1.0
        tilt_x = -42.0 if is_front else 42.0
        strut_z = -0.5 + sz * 6.9
        anchor_z = -0.5 + sz * 9.3
        for ox in (-4.3, 4.3):
            # Upper dark hydraulic barrel + lower bright steel piston rod flanking the sculk muscle sinew
            box_centered(
                model, lh, lx + ox, 21.2, strut_z, 1.8, 6.4, 1.8,
                steel_plate(GUNMETAL_DARK, rivets=False),
                pivot=[lx + ox, 23.6, strut_z], rotation=[tilt_x, 0.0, 0.0],
            )
            box_centered(
                model, lh, lx + ox, 19.6, strut_z, 1.2, 5.6, 1.2,
                matte(STEEL_PISTON, noise=2, border=-4),
                pivot=[lx + ox, 23.6, strut_z], rotation=[tilt_x, 0.0, 0.0],
            )
        # Heavy riveted steel anchor socket welded onto top deck of each hammer head receiving pistons
        box_centered(model, lh, lx, 21.4, anchor_z, 10.6, 2.2, 3.4, steel_plate(GUNMETAL, rivets=True))

    # 3. Four Mutated Splayed Warden Claw-Talons (fused left hand clutching & sinking directly into hammer collars!)
    for side_x in (-1.0, 1.0):
        cx_claw = lx + side_x * 4.9
        curl_z = -12.0 * side_x  # hug tightly inward onto hammer waist
        for cz_off in (-4.1, 4.1):
            cz_claw = -0.5 + cz_off
            curl_x = 12.0 if cz_off < 0 else -12.0  # angle talon tips inward toward glowing kinetic core
            # Upper fused sculk knuckle root
            box_centered(model, lh, cx_claw, 18.0, cz_claw, 2.0, 3.6, 2.5, sculk_fused_flesh())
            # Curved mutated ivory-bone talon clamped flush onto the steel waist collar (frames cyan core!)
            box_centered(
                model, lh, cx_claw + side_x * 0.15, 13.5, cz_claw, 1.6, 5.0, 2.0,
                bone_claw_plate(),
                pivot=[cx_claw, 18.2, cz_claw], rotation=[curl_x, 0.0, curl_z],
            )

    # 4. Central Recessed Kinetic Waist / Shock-Absorber Core (Z = -5.0..+4.0, Y = 11.6..19.2, sunk UP into wrist!)
    box_centered(model, lh, lx, 11.6, -0.5, 8.8, 7.6, 9.0, steel_plate(GUNMETAL_DARK, rivets=True))
    # Prominent unobstructed glowing cyan-teal sculk-kinetic energy windows on outer (+X), inner (-X), and bottom faces
    box_centered(
        model, lh, lx + 4.6, 12.8, -0.5, 1.2, 5.2, 5.4,
        matte(GUNMETAL_DARK), face_painters={"east": kinetic_coil_window()},
    )
    box_centered(
        model, lh, lx - 4.6, 12.8, -0.5, 1.2, 5.2, 5.4,
        matte(GUNMETAL_DARK), face_painters={"west": kinetic_coil_window()},
    )
    box_centered(
        model, lh, lx, 11.1, -0.5, 5.2, 1.0, 5.2,
        matte(GUNMETAL_DARK), face_painters={"down": kinetic_coil_window()},
    )
    # Reinforcement collar rings flanking the recessed waist
    for sz in (-1.0, 1.0):
        box_centered(model, lh, lx, 10.8, -0.5 + sz * 4.8, 10.4, 10.8, 2.0, steel_plate(GUNMETAL, rivets=True))

    # 5. MASSIVE DOUBLE-ENDED RECTANGULAR ANVIL HEADS (front Z = -17.5..-5.5, rear Z = +4.5..+16.5 -> total L = 34.0 px!)
    for is_front in (True, False):
        sz = -1.0 if is_front else 1.0
        hz = -0.5 + sz * 11.2
        # Main heavy olive-and-hazard armored hammer body block with creeping sculk fusion along top weld seam
        box_centered(
            model, lh, lx, 9.9, hz, 12.0, 12.4, 11.2,
            olive_plate(rivets=True),
            face_painters={
                "east": hammer_side_panel(sculk_creep=True),
                "west": hammer_side_panel(sculk_creep=True),
                "up": hammer_side_panel(sculk_creep=False),
                "down": hammer_side_panel(sculk_creep=False),
            },
        )
        # 3D creeping sculk-flesh & glowing vein tendril collar gripping over the inner lip of each hammer head!
        lip_z = -0.5 + sz * 6.9
        box_centered(model, lh, lx, 19.0, lip_z, 12.6, 3.6, 3.2, sculk_fused_flesh())
        # Heavy thick beveled steel impact anvil cap at outer striking end (protrudes +2.2 px!)
        face_key = "north" if is_front else "south"
        cap_z = -0.5 + sz * 17.2
        box_centered(
            model, lh, lx, 9.4, cap_z, 13.0, 13.4, 2.6,
            steel_plate(GUNMETAL_LIGHT, rivets=True),
            face_painters={face_key: hammer_anvil_face()},
        )
        # Raised locking steel clasp bands bridging the anvil cap to the olive body
        for ox in (-1.0, 1.0):
            box_centered(model, lh, lx + ox * 6.0, 13.8, hz, 1.2, 4.4, 4.6, steel_plate(GUNMETAL_LIGHT, rivets=False))


# -----------------------------------------------------------------------------
# 6. Animations (.animation.json — ZERO keyframes on head_yaw_pitch per AGENTS.md §4)
# -----------------------------------------------------------------------------
def _eased(vec: List[float], easing: str = "easeInOutSine") -> Dict:
    return {"vector": vec, "easing": easing}


def build_animations() -> Dict:
    # Base menacing combat stance: slight forward torso hunch, heavy left T-hammer angled ~32° down-forward
    # Note: rx_json > 0 pitches -Z forward end DOWN; rx_json < 0 pitches -Z forward end UP!
    idle_bones = {
        "torso": {
            "position": {"0.0": [0, 0, 0], "1.4": _eased([0, -0.45, 0]), "2.8": _eased([0, 0, 0])},
            "rotation": {"0.0": [4.0, 0, 0], "1.4": _eased([6.5, 0, 0]), "2.8": _eased([4.0, 0, 0])},
        },
        "soul_core_pulse": {
            "scale": {
                "0.0": [0.92, 0.92, 1.0],
                "0.45": _eased([1.06, 1.06, 1.0], "easeOutQuad"),
                "0.9": _eased([0.92, 0.92, 1.0], "easeInOutSine"),
                "1.4": [0.92, 0.92, 1.0],
                "1.85": _eased([1.06, 1.06, 1.0], "easeOutQuad"),
                "2.3": _eased([0.92, 0.92, 1.0], "easeInOutSine"),
                "2.8": [0.92, 0.92, 1.0],
            }
        },
        "head_body": {
            "rotation": {"0.0": [-3.0, 0, 0], "1.4": _eased([-5.0, 0, 0]), "2.8": _eased([-3.0, 0, 0])},
        },
        "tendril_l": {
            "rotation": {"0.0": [0, 0, 0], "0.7": [0, 0, 4.5], "1.4": [0, 0, -2.0], "2.1": [0, 0, 3.0], "2.8": [0, 0, 0]},
        },
        "tendril_r": {
            "rotation": {"0.0": [0, 0, 0], "0.7": [0, 0, -3.5], "1.4": [0, 0, 2.5], "2.1": [0, 0, -4.0], "2.8": [0, 0, 0]},
        },
        "right_arm": {
            "rotation": {"0.0": [-6.0, 0, 6.0], "1.4": _eased([-9.5, 0, 8.5]), "2.8": _eased([-6.0, 0, 6.0])},
        },
        "right_forearm": {
            "rotation": {"0.0": [-14.0, 0, -4.0], "1.4": _eased([-18.0, 0, -6.0]), "2.8": _eased([-14.0, 0, -4.0])},
        },
        "right_hand": {"rotation": {"0.0": [0, 0, 0], "2.8": [0, 0, 0]}},
        "left_arm": {
            "rotation": {"0.0": [8.0, -16.0, -14.0], "1.4": _eased([10.5, -18.0, -16.0]), "2.8": _eased([8.0, -16.0, -14.0])},
        },
        "left_forearm": {
            "rotation": {"0.0": [-2.0, -2.0, -2.0], "1.4": _eased([-3.5, -2.0, -2.0]), "2.8": _eased([-2.0, -2.0, -2.0])},
        },
        # Rigidly fused to left_forearm (0° break -> zero wrist discontinuity, entire limb moves as one bio-mechanical graft!)
        "left_hammer": {
            "rotation": {"0.0": [0.0, 0.0, 0.0], "2.8": [0.0, 0.0, 0.0]},
        },
        "left_leg": {"rotation": {"0.0": [0, 0, 0], "2.8": [0, 0, 0]}},
        "right_leg": {"rotation": {"0.0": [0, 0, 0], "2.8": [0, 0, 0]}},
        "antenna_tall": {
            "rotation": {"0.0": [0, 0, 0], "1.4": [-2.8, 0, 1.6], "2.8": [0, 0, 0]},
        },
        "antenna_short": {
            "rotation": {"0.0": [0, 0, 0], "1.4": [2.2, 0, -1.8], "2.8": [0, 0, 0]},
        },
    }

    # Heavy stomping brute walk (1.2s loop)
    walk_bones = {
        "torso": {
            "position": {
                "0.0": [0, 0, 0],
                "0.3": _eased([0, 1.0, 0], "easeOutQuad"),
                "0.6": _eased([0, -0.5, 0], "easeInQuad"),
                "0.9": _eased([0, 1.0, 0], "easeOutQuad"),
                "1.2": _eased([0, 0, 0], "easeInQuad"),
            },
            "rotation": {
                "0.0": [7.5, -5.0, -3.5],
                "0.6": _eased([7.5, 5.0, 3.5], "easeInOutSine"),
                "1.2": _eased([7.5, -5.0, -3.5], "easeInOutSine"),
            },
        },
        "left_leg": {
            "rotation": {
                "0.0": [-22.0, 0, 0],
                "0.6": _eased([22.0, 0, 0], "easeInOutSine"),
                "1.2": _eased([-22.0, 0, 0], "easeInOutSine"),
            }
        },
        "right_leg": {
            "rotation": {
                "0.0": [22.0, 0, 0],
                "0.6": _eased([-22.0, 0, 0], "easeInOutSine"),
                "1.2": _eased([22.0, 0, 0], "easeInOutSine"),
            }
        },
        "right_arm": {
            "rotation": {
                "0.0": [-24.0, 0, 7.0],
                "0.6": _eased([16.0, 0, 7.0], "easeInOutSine"),
                "1.2": _eased([-24.0, 0, 7.0], "easeInOutSine"),
            }
        },
        "right_forearm": {"rotation": {"0.0": [-18.0, 0, -4.0], "1.2": [-18.0, 0, -4.0]}},
        "left_arm": {
            "rotation": {
                "0.0": [18.0, -14.0, -14.0],
                "0.6": _eased([-12.0, -18.0, -14.0], "easeInOutSine"),
                "1.2": _eased([18.0, -14.0, -14.0], "easeInOutSine"),
            }
        },
        "left_forearm": {"rotation": {"0.0": [-4.0, -2.0, -2.0], "1.2": [-4.0, -2.0, -2.0]}},
        "left_hammer": {
            "rotation": {"0.0": [0.0, 0.0, 0.0], "1.2": [0.0, 0.0, 0.0]},
        },
        "antenna_tall": {
            "rotation": {"0.0": [-5.0, 0, -2.5], "0.6": [-8.0, 0, 2.5], "1.2": [-5.0, 0, -2.5]},
        },
        "antenna_short": {
            "rotation": {"0.0": [-4.0, 0, 2.0], "0.6": [-6.5, 0, -2.0], "1.2": [-4.0, 0, 2.0]},
        },
    }

    # Signature Left T-Hammer Seismic Ground Slam (1.35s)
    hammer_slam_bones = {
        "torso": {
            "position": {
                "0.0": [0, 0, 0],
                "0.42": _eased([0, 1.2, 0], "easeOutCubic"),
                "0.64": _eased([0, -2.6, 0], "easeInCubic"),
                "0.84": [0, -2.2, 0],
                "1.35": _eased([0, 0, 0], "easeOutQuad"),
            },
            "rotation": {
                "0.0": [4.0, 0, 0],
                "0.42": _eased([-14.0, -18.0, 6.0], "easeOutCubic"),
                "0.64": _eased([26.0, 16.0, -8.0], "easeInCubic"),
                "0.84": [24.0, 14.0, -6.0],
                "1.35": _eased([4.0, 0, 0], "easeOutQuad"),
            },
        },
        "left_arm": {
            "rotation": {
                "0.0": [8.0, -16.0, -14.0],
                "0.42": _eased([-138.0, 6.0, -16.0], "easeOutCubic"),
                "0.64": _eased([-36.0, -10.0, -4.0], "easeInCubic"),
                "0.84": [-36.0, -10.0, -4.0],
                "1.35": _eased([8.0, -16.0, -14.0], "easeOutQuad"),
            }
        },
        "left_forearm": {
            "rotation": {
                "0.0": [-2.0, -2.0, -2.0],
                "0.42": _eased([-18.0, 0.0, 2.0], "easeOutCubic"),
                "0.64": _eased([-4.0, 0.0, 0.0], "easeInCubic"),
                "0.72": [-7.0, 0.0, 0.0],
                "0.84": [-4.0, 0.0, 0.0],
                "1.35": _eased([-2.0, -2.0, -2.0], "easeOutQuad"),
            }
        },
        "left_hammer": {
            "rotation": {"0.0": [0.0, 0.0, 0.0], "1.35": [0.0, 0.0, 0.0]},
        },
        "right_arm": {
            "rotation": {
                "0.0": [-6.0, 0, 6.0],
                "0.42": _eased([24.0, 0, 20.0], "easeOutCubic"),
                "0.64": _eased([32.0, 0, 16.0], "easeInCubic"),
                "1.35": _eased([-6.0, 0, 6.0], "easeOutQuad"),
            }
        },
        "antenna_tall": {
            "rotation": {
                "0.0": [0, 0, 0],
                "0.42": [10.0, 0, -4.0],
                "0.68": _eased([-20.0, 0, 5.0], "easeOutQuad"),
                "0.95": [8.0, 0, -2.5],
                "1.35": [0, 0, 0],
            }
        },
    }

    # Right Mechanical Hydraulic Gauntlet Haymaker Punch (0.90s)
    right_punch_bones = {
        "torso": {
            "rotation": {
                "0.0": [4.0, 0, 0],
                "0.26": _eased([2.0, 24.0, -6.0], "easeOutQuad"),
                "0.44": _eased([14.0, -28.0, 6.0], "easeOutQuart"),
                "0.9": _eased([4.0, 0, 0], "easeInOutSine"),
            }
        },
        "right_arm": {
            "rotation": {
                "0.0": [-6.0, 0, 6.0],
                "0.26": _eased([36.0, -14.0, 24.0], "easeOutQuad"),
                "0.44": _eased([-98.0, 18.0, -8.0], "easeOutQuart"),
                "0.9": _eased([-6.0, 0, 6.0], "easeInOutSine"),
            }
        },
        "right_forearm": {
            "rotation": {
                "0.0": [-14.0, 0, -4.0],
                "0.26": _eased([-48.0, 0, -8.0], "easeOutQuad"),
                "0.44": _eased([-6.0, 0, 0.0], "easeOutQuart"),
                "0.9": _eased([-14.0, 0, -4.0], "easeInOutSine"),
            }
        },
        "left_arm": {
            "rotation": {
                "0.0": [8.0, -16.0, -14.0],
                "0.44": _eased([26.0, -12.0, -22.0], "easeOutQuart"),
                "0.9": _eased([8.0, -16.0, -14.0], "easeInOutSine"),
            }
        },
    }

    # Focused Chest Sonic Cannon Charge (1.60s, hold_on_last_frame)
    sonic_charge_bones = {
        "torso": {
            "position": {"0.0": [0, 0, 0], "1.6": _eased([0, -1.2, 0], "easeInOutSine")},
            "rotation": {"0.0": [4.0, 0, 0], "1.6": _eased([-12.0, 0, 0], "easeInOutSine")},
        },
        "soul_core_pulse": {
            "scale": {
                "0.0": [1.0, 1.0, 1.0],
                "0.4": [1.14, 1.14, 1.0],
                "0.8": [1.04, 1.04, 1.0],
                "1.2": [1.20, 1.20, 1.0],
                "1.6": [1.26, 1.26, 1.0],
            }
        },
        "right_arm": {
            "rotation": {"0.0": [-6.0, 0, 6.0], "1.6": _eased([28.0, -16.0, 34.0], "easeOutCubic")},
        },
        "left_arm": {
            "rotation": {"0.0": [8.0, -16.0, -14.0], "1.6": _eased([26.0, -18.0, -34.0], "easeOutCubic")},
        },
        "tendril_l": {
            "rotation": {
                "0.0": [0, 0, 0], "0.2": [0, 0, 14], "0.4": [0, 0, -12], "0.6": [0, 0, 16],
                "0.8": [0, 0, -14], "1.0": [0, 0, 18], "1.2": [0, 0, -16], "1.4": [0, 0, 20], "1.6": [0, 0, -18],
            }
        },
        "tendril_r": {
            "rotation": {
                "0.0": [0, 0, 0], "0.2": [0, 0, -14], "0.4": [0, 0, 12], "0.6": [0, 0, -16],
                "0.8": [0, 0, 14], "1.0": [0, 0, -18], "1.2": [0, 0, 16], "1.4": [0, 0, -20], "1.6": [0, 0, 18],
            }
        },
    }

    # Focused Chest Sonic Cannon Fire Recoil (0.85s)
    sonic_fire_bones = {
        "torso": {
            "rotation": {
                "0.0": [-12.0, 0, 0],
                "0.08": _eased([-24.0, 0, 0], "easeOutQuart"),
                "0.85": _eased([4.0, 0, 0], "easeOutCubic"),
            }
        },
        "soul_core_pulse": {
            "scale": {"0.0": [1.30, 1.30, 1.0], "0.25": [1.0, 1.0, 1.0], "0.85": [0.92, 0.92, 1.0]},
        },
        "right_arm": {
            "rotation": {"0.0": [28.0, -16.0, 34.0], "0.10": [42.0, -24.0, 46.0], "0.85": _eased([-6.0, 0, 6.0], "easeOutCubic")},
        },
        "left_arm": {
            "rotation": {"0.0": [26.0, -18.0, -34.0], "0.10": [40.0, -24.0, -46.0], "0.85": _eased([8.0, -16.0, -14.0], "easeOutCubic")},
        },
        "antenna_tall": {
            "rotation": {"0.0": [0, 0, 0], "0.12": [-18.0, 0, 4.0], "0.45": [8.0, 0, -2.0], "0.85": [0, 0, 0]},
        },
    }

    # Dorsal BCI Neural Backpack Overload Stagger (1.50s)
    bci_overload_bones = {
        "torso": {
            "rotation": {
                "0.0": [4.0, 0, 0],
                "0.2": [18.0, -10.0, -8.0],
                "0.5": [16.0, 12.0, 8.0],
                "0.85": [20.0, -8.0, -6.0],
                "1.5": _eased([4.0, 0, 0], "easeOutQuad"),
            }
        },
        "head_body": {
            "rotation": {
                "0.0": [0, 0, 0],
                "0.18": [-16.0, -22.0, -12.0],
                "0.42": [12.0, 24.0, 14.0],
                "0.68": [-14.0, -18.0, -10.0],
                "0.95": [10.0, 14.0, 8.0],
                "1.5": _eased([-3.0, 0, 0], "easeOutQuad"),
            }
        },
        "right_arm": {
            "rotation": {
                "0.0": [-6.0, 0, 6.0],
                "0.25": _eased([-104.0, -22.0, -18.0], "easeOutQuad"),
                "0.95": [-96.0, -16.0, -14.0],
                "1.5": _eased([-6.0, 0, 6.0], "easeInOutSine"),
            }
        },
        "right_forearm": {
            "rotation": {"0.0": [-14.0, 0, -4.0], "0.25": [-52.0, 0, -20.0], "1.5": [-14.0, 0, -4.0]},
        },
        "tendril_l": {
            "rotation": {"0.0": [0, 0, 0], "0.25": [0, 0, 24], "0.5": [0, 0, -22], "0.8": [0, 0, 22], "1.1": [0, 0, -16], "1.5": [0, 0, 0]},
        },
        "tendril_r": {
            "rotation": {"0.0": [0, 0, 0], "0.25": [0, 0, -24], "0.5": [0, 0, 22], "0.8": [0, 0, -22], "1.1": [0, 0, 16], "1.5": [0, 0, 0]},
        },
    }

    return {
        "format_version": "1.8.0",
        "animations": {
            "animation.mechanized_warden.idle": {
                "loop": True,
                "animation_length": 2.8,
                "bones": idle_bones,
            },
            "animation.mechanized_warden.walk": {
                "loop": True,
                "animation_length": 1.2,
                "bones": walk_bones,
            },
            "animation.mechanized_warden.hammer_slam": {
                "loop": False,
                "animation_length": 1.35,
                "bones": hammer_slam_bones,
            },
            "animation.mechanized_warden.right_punch": {
                "loop": False,
                "animation_length": 0.9,
                "bones": right_punch_bones,
            },
            "animation.mechanized_warden.sonic_charge": {
                "loop": "hold_on_last_frame",
                "animation_length": 1.6,
                "bones": sonic_charge_bones,
            },
            "animation.mechanized_warden.sonic_fire": {
                "loop": False,
                "animation_length": 0.85,
                "bones": sonic_fire_bones,
            },
            "animation.mechanized_warden.bci_overload": {
                "loop": False,
                "animation_length": 1.5,
                "bones": bci_overload_bones,
            },
        },
    }


# -----------------------------------------------------------------------------
# 7. Assembly & 32x32 Spawn Egg Icon
# -----------------------------------------------------------------------------
def generate_mechanized_warden_model() -> None:
    atlas = DualTextureAtlas(width=1024, height=1024, seed=2027)
    model = GeoModelBuilder(
        identifier="geometry.mechanized_warden",
        atlas=atlas,
        visible_bounds_w=5.5,
        visible_bounds_h=5.0,
    )

    # Clean hierarchical skeleton (parent always declared before children)
    model.add_bone("root", [0.0, 0.0, 0.0])
    model.add_bone("left_leg", [8.2, 19.0, 0.0], parent="root")
    model.add_bone("right_leg", [-8.2, 19.0, 0.0], parent="root")

    model.add_bone("torso", [0.0, 19.0, 0.0], parent="root")
    model.add_bone("soul_core_pulse", [0.0, 33.4, -8.65], parent="torso")
    model.add_bone("bci_backpack", [0.0, 34.0, 11.4], parent="torso")
    model.add_bone("antenna_tall", [-5.8, 46.2, 11.4], parent="bci_backpack")
    model.add_bone("antenna_short", [5.8, 46.2, 11.4], parent="bci_backpack")

    # Decoupled programmatic look bone (ZERO keyframes in .animation.json!)
    model.add_bone("head_yaw_pitch", [0.0, 45.0, -1.6], parent="torso")
    model.add_bone("head_body", [0.0, 45.0, -1.6], parent="head_yaw_pitch")
    model.add_bone("tendril_l", [9.5, 54.8, -1.6], parent="head_body")
    model.add_bone("tendril_r", [-9.5, 54.8, -1.6], parent="head_body")

    # Right arm (-X): full mechanical hydraulic siege gauntlet
    model.add_bone("right_arm", [-17.5, 41.5, -0.5], parent="torso")
    model.add_bone("right_forearm", [-19.5, 27.6, -0.5], parent="right_arm")
    model.add_bone("right_hand", [-19.5, 16.6, -0.5], parent="right_forearm")

    # Left arm (+X): organic sculk arm fused seamlessly into 90° T-shaped double-headed warhammer
    model.add_bone("left_arm", [17.5, 41.5, -0.5], parent="torso")
    model.add_bone("left_forearm", [19.0, 30.0, -0.5], parent="left_arm")
    model.add_bone("left_hammer", [19.0, 16.0, -0.5], parent="left_forearm")

    # Build all voxel geometry
    build_legs(model)
    build_torso_and_backpack(model)
    build_head(model)
    build_right_mechanical_arm(model)
    build_left_hammer_arm(model)

    geo_path = ASSETS / "geo" / "entity" / "mechanized_warden.geo.json"
    tex_path = ASSETS / "textures" / "entity" / "mechanized_warden.png"
    glow_path = ASSETS / "textures" / "entity" / "mechanized_warden_glowmask.png"
    anim_path = ASSETS / "animations" / "entity" / "mechanized_warden.animation.json"

    model.save(geo_path)
    atlas.save(tex_path, glow_path)
    anim_path.parent.mkdir(parents=True, exist_ok=True)
    anim_path.write_text(json.dumps(build_animations(), indent=2) + "\n", encoding="utf-8")

    used_h = atlas._cursor_y + atlas._shelf_h
    cube_count = sum(len(b["cubes"]) for b in model.bones)
    print(
        f"Saved Mechanized Warden model: {len(model.bones)} bones, {cube_count} cubes, "
        f"atlas {atlas.width}x{atlas.height} (used height {used_h} px = {used_h / atlas.height * 100:.1f}%)"
    )


def generate_spawn_egg_icon() -> None:
    canvas: List[List[Optional[Color]]] = [[None for _ in range(32)] for _ in range(32)]

    def fill(x0: int, y0: int, x1: int, y1: int, col: Color) -> None:
        for y in range(max(0, y0), min(32, y1 + 1)):
            for x in range(max(0, x0), min(32, x1 + 1)):
                canvas[y][x] = col

    # Clamped acoustic tendrils & antennas
    fill(4, 4, 5, 8, GLOW_SCULK_CYAN)
    fill(6, 7, 8, 9, SCULK_TEAL_SPOT)
    fill(26, 4, 27, 8, GLOW_SCULK_CYAN)
    fill(23, 7, 25, 9, SCULK_TEAL_SPOT)
    fill(4, 2, 4, 5, GUNMETAL_DARK)
    fill(27, 2, 27, 5, GUNMETAL_DARK)

    # Warden head + bolted BCI helmet + glowing crimson visor
    fill(9, 5, 22, 13, SCULK_DEEP)
    fill(8, 7, 23, 10, GUNMETAL)
    fill(10, 8, 21, 9, GLOW_BCI_RED)
    fill(12, 11, 19, 12, SCULK_DARK)

    # Broad sculk torso + caged glowing cyan soul core
    fill(8, 14, 23, 24, SCULK_DEEP)
    fill(10, 15, 21, 22, GUNMETAL)
    fill(12, 16, 19, 21, GLOW_SCULK_CYAN)
    fill(15, 17, 16, 20, GLOW_SCULK_BRIGHT)
    fill(14, 15, 17, 15, HAZARD_YELLOW)

    # Right mechanical hydraulic gauntlet (viewer left)
    fill(3, 13, 8, 19, OLIVE_MAIN)
    fill(3, 18, 8, 19, HAZARD_YELLOW)
    fill(3, 20, 7, 26, GUNMETAL)
    fill(4, 21, 5, 23, GLOW_SCULK_CYAN)

    # Left sculk arm + perpendicular T-shaped embedded warhammer (viewer right)
    fill(24, 14, 27, 21, SCULK_DEEP)
    fill(25, 14, 27, 17, BONE_IVORY)
    fill(22, 21, 30, 26, GUNMETAL_LIGHT)
    fill(24, 22, 28, 25, OLIVE_MAIN)
    fill(25, 23, 27, 24, GLOW_SCULK_CYAN)

    # Armored legs
    fill(9, 24, 14, 29, GUNMETAL)
    fill(17, 24, 22, 29, GUNMETAL)
    fill(9, 29, 14, 29, HAZARD_YELLOW)
    fill(17, 29, 22, 29, HAZARD_YELLOW)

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

    write_png(TEX_ITEM / "mechanized_warden_spawn_egg.png", 32, 32, rgba)
    MOD_ITEM.mkdir(parents=True, exist_ok=True)
    (MOD_ITEM / "mechanized_warden_spawn_egg.json").write_text(
        json.dumps(
            {
                "parent": "minecraft:item/generated",
                "textures": {"layer0": "villagerwarfare:item/mechanized_warden_spawn_egg"},
            },
            indent=2,
        )
        + "\n",
        encoding="utf-8",
    )


if __name__ == "__main__":
    generate_mechanized_warden_model()
    generate_spawn_egg_icon()
    print("Generated Mechanized Warden assets successfully.")
