"""Generates the standalone player Ballistic Riot Shield (villagerwarfare:riot_shield) assets.

Matches the Shield Villager's ballistic riot shield 1:1 in geometry, proportions, and matte
industrial pixel-art palette:
  - textures/item/riot_shield.png        (64x64 3D item atlas)
  - textures/item/riot_shield_icon.png   (32x32 crisp pixel GUI icon with 1px outline)
  - models/item/riot_shield_3d.json      (sub-voxel 3D handheld model)
  - models/item/riot_shield_icon.json    (2D GUI icon model)
  - models/item/riot_shield.json         (neoforge:separate_transforms combining 3D + GUI icon)
"""

from __future__ import annotations

import json
import random
from pathlib import Path
from typing import Callable, Dict, List, Optional, Tuple

from geo_builder import write_png

ROOT = Path(__file__).resolve().parents[2]
ASSETS = ROOT / "src" / "main" / "resources" / "assets" / "villagerwarfare"
TEX_ITEM = ASSETS / "textures" / "item"
MOD_ITEM = ASSETS / "models" / "item"

Color = Tuple[int, int, int, int]
Painter = Callable[[int, int, int, int, random.Random], Color]

OUTLINE: Color = (20, 24, 28, 255)
OLIVE_DARK: Color = (46, 58, 38, 255)
ARMOR_SLATE: Color = (50, 56, 58, 255)
GUNMETAL_DARK: Color = (34, 38, 44, 255)
GUNMETAL_LIGHT: Color = (98, 106, 114, 255)
BOOT_DARK: Color = (30, 32, 36, 255)
HAZARD_YELLOW: Color = (234, 188, 40, 255)
HAZARD_BLACK: Color = (24, 27, 32, 255)
GLOW_CYAN_GREEN: Color = (52, 255, 185, 255)
GLOW_CORE: Color = (214, 255, 244, 255)
GLOW_STROBE: Color = (240, 252, 255, 255)


def clamp_byte(v: int) -> int:
    return max(0, min(255, v))


def shade(c: Color, delta: int) -> Color:
    return (clamp_byte(c[0] + delta), clamp_byte(c[1] + delta), clamp_byte(c[2] + delta), c[3])


def matte(base: Color, noise: int = 5, border: int = -12) -> Painter:
    def paint(x: int, y: int, w: int, h: int, rng: random.Random) -> Color:
        if (x == 0 or y == 0 or x == w - 1 or y == h - 1) and w >= 3 and h >= 3 and border != 0:
            return shade(base, border)
        d = rng.randint(-noise, noise) if noise > 0 else 0
        return shade(base, d)

    return paint


def emerald_plate(base: Color) -> Painter:
    def paint(x: int, y: int, w: int, h: int, rng: random.Random) -> Color:
        if (x == 0 or y == 0 or x == w - 1 or y == h - 1) and w >= 4 and h >= 4:
            return OUTLINE
        cx, cy = w * 0.5, h * 0.5
        dx = abs(x + 0.5 - cx)
        dy = abs(y + 0.5 - cy)
        r = max(2.2, min(w, h) * 0.28)
        dist = dx + dy
        if dist <= r * 0.45:
            return GLOW_CORE
        if dist <= r:
            return GLOW_CYAN_GREEN
        if dist <= r + 1.1:
            return OUTLINE
        return shade(base, rng.randint(-4, 4))

    return paint


def hazard() -> Painter:
    def paint(x: int, y: int, w: int, h: int, rng: random.Random) -> Color:
        if y == 0 or y == h - 1:
            return OUTLINE
        stripe = ((x + y) // 2) % 2
        return shade(HAZARD_YELLOW if stripe == 0 else HAZARD_BLACK, rng.randint(-5, 5))

    return paint


def optic_lens(core: Color) -> Painter:
    def paint(x: int, y: int, w: int, h: int, rng: random.Random) -> Color:
        if (x == 0 or y == 0 or x == w - 1 or y == h - 1) and w >= 3 and h >= 3:
            return OUTLINE
        cx, cy = w * 0.5, h * 0.5
        if abs(x + 0.5 - cx) <= max(0.8, w * 0.24) and abs(y + 0.5 - cy) <= max(0.6, h * 0.26):
            return GLOW_CORE
        return core

    return paint


class ShelfAtlas:
    def __init__(self, width: int = 64, height: int = 64, seed: int = 4401) -> None:
        self.width = width
        self.height = height
        self.buf = bytearray(width * height * 4)
        self.rng = random.Random(seed)
        self.cx = 0
        self.cy = 0
        self.shelf_h = 0

    def alloc(self, w: int, h: int, painter: Painter) -> List[float]:
        w = max(1, w)
        h = max(1, h)
        if self.cx + w > self.width:
            self.cx = 0
            self.cy += self.shelf_h + 1
            self.shelf_h = 0
        if self.cy + h > self.height:
            raise RuntimeError(f"Riot shield atlas overflow at ({self.cx}, {self.cy}) needing {w}x{h}")
        u0, v0 = self.cx, self.cy
        for py in range(h):
            for px in range(w):
                col = painter(px, py, w, h, self.rng)
                idx = ((v0 + py) * self.width + (u0 + px)) * 4
                self.buf[idx : idx + 4] = bytes(col)
        self.cx += w + 1
        self.shelf_h = max(self.shelf_h, h)
        # Minecraft item model UVs are always in 0..16 space
        sx = 16.0 / self.width
        sy = 16.0 / self.height
        return [round(u0 * sx, 4), round(v0 * sy, 4), round((u0 + w) * sx, 4), round((v0 + h) * sy, 4)]

    def save(self, path: Path) -> None:
        write_png(path, self.width, self.height, self.buf)


def generate_3d_shield_assets() -> None:
    atlas = ShelfAtlas(64, 64, seed=4401)
    elements: List[Dict] = []

    scale = 0.85
    cx_geo, cy_geo, cz_geo = 3.8, 15.4, -7.8

    def add_box(
        origin_geo: Tuple[float, float, float],
        size_geo: Tuple[float, float, float],
        painter: Painter,
        face_painters: Optional[Dict[str, Painter]] = None,
        tex_scale: float = 1.0,
    ) -> None:
        ox, oy, oz = origin_geo
        sx, sy, sz = size_geo
        # Mirror X from GeckoLib entity space (+X = entity left, -X = entity right/pistol notch)
        # to Minecraft item space (-X = left, +X = right/pistol notch beside right-hand weapon).
        x0 = round(8.0 - (ox + sx - cx_geo) * scale, 3)
        x1 = round(8.0 - (ox - cx_geo) * scale, 3)
        y0 = round(8.0 + (oy - cy_geo) * scale, 3)
        y1 = round(8.0 + (oy + sy - cy_geo) * scale, 3)
        z0 = round(8.0 + (oz - cz_geo) * scale, 3)
        z1 = round(8.0 + (oz + sz - cz_geo) * scale, 3)

        fp = face_painters or {}
        pw = max(2, int(round(sx * tex_scale)))
        ph = max(2, int(round(sy * tex_scale)))
        pd = max(2, int(round(sz * tex_scale)))

        default_uv_xy = atlas.alloc(pw, ph, painter)
        default_uv_zy = atlas.alloc(pd, ph, painter)
        default_uv_xz = atlas.alloc(pw, pd, painter)

        faces: Dict[str, Dict] = {}
        face_specs = [
            ("north", pw, ph, default_uv_xy),
            ("south", pw, ph, default_uv_xy),
            ("east", pd, ph, default_uv_zy),
            ("west", pd, ph, default_uv_zy),
            ("up", pw, pd, default_uv_xz),
            ("down", pw, pd, default_uv_xz),
        ]
        for fname, fw, fh, fallback_uv in face_specs:
            uv = atlas.alloc(fw, fh, fp[fname]) if fname in fp else fallback_uv
            faces[fname] = {"uv": uv, "texture": "#0"}

        elements.append({"from": [x0, y0, z0], "to": [x1, y1, z1], "faces": faces})

    # Exact 1:1 parts from generate_shield_villager_assets.py lines 175-232
    # 1. Rear forearm brace & grab handle
    add_box((4.4, 14.5, -5.8), (3.2, 2.2, 3.0), matte(BOOT_DARK, noise=3))
    add_box((2.5, 14.8, -6.8), (6.6, 1.4, 1.2), matte(GUNMETAL_DARK, noise=3))

    # 2. Main heavy composite armor slab with glowing emerald diamond emblem
    add_box(
        (-3.4, 5.6, -8.8),
        (14.4, 15.4, 1.8),
        matte(ARMOR_SLATE, noise=5),
        face_painters={"north": emerald_plate(ARMOR_SLATE)},
    )

    # 3. Bottom yellow-black hazard warning apron strip
    add_box(
        (-3.6, 3.6, -9.0),
        (14.8, 2.2, 2.0),
        matte(GUNMETAL_DARK, noise=4),
        face_painters={"north": hazard(), "east": hazard(), "west": hazard()},
    )

    # 4. Upper viewport frame (left pillar + narrower right pillar leaving firing notch + top brow)
    add_box((7.2, 21.0, -8.8), (3.8, 4.2, 1.8), matte(OLIVE_DARK, noise=4))
    add_box((-2.6, 21.0, -8.8), (2.6, 4.2, 1.8), matte(OLIVE_DARK, noise=4))
    add_box((-3.2, 25.0, -8.6), (14.0, 2.2, 2.2), matte(GUNMETAL_DARK, noise=4))

    # 5. Glowing cyan-green ballistic glass viewport
    add_box(
        (0.0, 21.2, -8.5),
        (7.2, 3.6, 1.2),
        matte(GUNMETAL_DARK, noise=2),
        face_painters={"north": optic_lens(GLOW_CYAN_GREEN), "south": optic_lens(GLOW_CYAN_GREEN)},
    )

    # 6. Twin high-intensity tactical strobe flashlights flanking the viewport
    add_box(
        (8.0, 21.8, -9.4),
        (2.0, 2.2, 1.0),
        matte(GUNMETAL_DARK, noise=2),
        face_painters={"north": matte(GLOW_STROBE, noise=0, border=0)},
    )
    add_box(
        (-2.2, 21.8, -9.4),
        (2.0, 2.2, 1.0),
        matte(GUNMETAL_DARK, noise=2),
        face_painters={"north": matte(GLOW_STROBE, noise=0, border=0)},
    )

    # 7. Front vertical armor bumper ribs on shield edges
    add_box((10.2, 5.8, -9.2), (1.2, 19.2, 0.8), matte(GUNMETAL_LIGHT, noise=4))
    add_box((-3.6, 5.8, -9.2), (1.2, 15.2, 0.8), matte(GUNMETAL_LIGHT, noise=4))

    TEX_ITEM.mkdir(parents=True, exist_ok=True)
    MOD_ITEM.mkdir(parents=True, exist_ok=True)
    atlas.save(TEX_ITEM / "riot_shield.png")

    model_3d = {
        "credit": "Villager Warfare - Ballistic Riot Shield (matches ShieldVillagerEntity 1:1)",
        "texture_size": [64, 64],
        "textures": {
            "0": "villagerwarfare:item/riot_shield",
            "particle": "villagerwarfare:item/riot_shield",
        },
        "elements": elements,
        "display": {
            "firstperson_lefthand": {
                "rotation": [6, -16, -4],
                "translation": [-0.8, -1.8, 1.2],
                "scale": [0.68, 0.68, 0.68],
            },
            "firstperson_righthand": {
                "rotation": [6, 16, 4],
                "translation": [0.8, -1.8, 1.2],
                "scale": [0.68, 0.68, 0.68],
            },
            "thirdperson_lefthand": {
                "rotation": [0, -18, 0],
                "translation": [1.5, 0.5, -1.5],
                "scale": [1.02, 1.02, 1.02],
            },
            "thirdperson_righthand": {
                "rotation": [0, 18, 0],
                "translation": [-1.5, 0.5, -1.5],
                "scale": [1.02, 1.02, 1.02],
            },
            "ground": {
                "rotation": [0, 0, 0],
                "translation": [0.0, 2.5, 0.0],
                "scale": [0.48, 0.48, 0.48],
            },
            "fixed": {
                "rotation": [0, 180, 0],
                "translation": [0.0, 0.0, -1.0],
                "scale": [0.65, 0.65, 0.65],
            },
        },
    }
    (MOD_ITEM / "riot_shield_3d.json").write_text(json.dumps(model_3d, indent=2) + "\n", encoding="utf-8")

    icon_model = {
        "parent": "minecraft:item/generated",
        "textures": {
            "layer0": "villagerwarfare:item/riot_shield_icon",
        },
    }
    (MOD_ITEM / "riot_shield_icon.json").write_text(json.dumps(icon_model, indent=2) + "\n", encoding="utf-8")

    root_model = {
        "loader": "neoforge:separate_transforms",
        "gui_light": "front",
        "textures": {
            "particle": "villagerwarfare:item/riot_shield_icon",
        },
        "base": {
            "parent": "villagerwarfare:item/riot_shield_3d",
        },
        "perspectives": {
            "gui": {
                "parent": "villagerwarfare:item/riot_shield_icon",
            },
        },
    }
    (MOD_ITEM / "riot_shield.json").write_text(json.dumps(root_model, indent=2) + "\n", encoding="utf-8")
    print(f"Generated 3D riot shield model ({len(elements)} elements), atlas used height={atlas.cy + atlas.shelf_h}px")


def generate_icon_png() -> None:
    canvas: List[List[Optional[Color]]] = [[None for _ in range(32)] for _ in range(32)]

    def fill(x0: int, y0: int, x1: int, y1: int, col: Color) -> None:
        for y in range(max(0, y0), min(32, y1 + 1)):
            for x in range(max(0, x0), min(32, x1 + 1)):
                canvas[y][x] = col

    # Top deflection brow
    fill(8, 3, 23, 5, GUNMETAL_DARK)
    # Upper viewport frame (with right-side pistol notch at x=23..24, y=6..10)
    fill(7, 6, 11, 10, OLIVE_DARK)
    fill(20, 6, 22, 10, OLIVE_DARK)
    # Cyan-green ballistic glass viewport
    fill(12, 6, 19, 10, GLOW_CYAN_GREEN)
    fill(14, 7, 17, 9, GLOW_CORE)
    # Twin white tactical strobes
    fill(8, 7, 10, 9, GLOW_STROBE)
    fill(20, 7, 21, 9, GLOW_STROBE)
    # Main heavy armor slab
    fill(7, 11, 24, 25, ARMOR_SLATE)
    # Vertical steel edge ribs
    fill(7, 6, 7, 25, GUNMETAL_LIGHT)
    fill(24, 11, 24, 25, GUNMETAL_LIGHT)
    # Glowing emerald diamond faction emblem centered at (15.5, 18)
    for y in range(14, 23):
        for x in range(11, 21):
            d = abs(x - 15.5) + abs(y - 18.0)
            if d <= 1.6:
                canvas[y][x] = GLOW_CORE
            elif d <= 3.6:
                canvas[y][x] = GLOW_CYAN_GREEN
            elif d <= 4.6:
                canvas[y][x] = OUTLINE
    # Bottom yellow-black hazard apron strip
    for y in range(26, 29):
        for x in range(7, 24):
            stripe = ((x + y) // 2) % 2
            canvas[y][x] = HAZARD_YELLOW if stripe == 0 else HAZARD_BLACK

    # 1px dark outline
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

    write_png(TEX_ITEM / "riot_shield_icon.png", 32, 32, rgba)
    print("Generated 32x32 riot_shield_icon.png")


if __name__ == "__main__":
    generate_3d_shield_assets()
    generate_icon_png()
