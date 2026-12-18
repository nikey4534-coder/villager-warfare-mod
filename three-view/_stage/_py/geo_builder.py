"""Reusable pure-Python Bedrock/GeckoLib 4 (.geo.json) and RGBA PNG pixel-art builder.

Zero third-party dependencies (stdlib only: json, math, random, struct, zlib).
All generated .geo.json models follow Bedrock format_version 1.12.0 with exact per-face UVs,
making them 100% compatible with both GeckoLib 4 and Blockbench for later manual refinement.
"""

from __future__ import annotations

import json
import math
import random
import struct
import zlib
from pathlib import Path
from typing import Dict, List, Optional, Sequence, Tuple

Color = Tuple[int, int, int, int]


def write_png(path: Path, width: int, height: int, rgba: bytearray) -> None:
    """Write an RGBA byte buffer (len == width * height * 4) to a standard PNG file."""
    path.parent.mkdir(parents=True, exist_ok=True)

    def chunk(chunk_type: bytes, data: bytes) -> bytes:
        crc = zlib.crc32(chunk_type + data) & 0xFFFFFFFF
        return struct.pack(">I", len(data)) + chunk_type + data + struct.pack(">I", crc)

    raw_rows = bytearray()
    stride = width * 4
    for y in range(height):
        raw_rows.append(0)  # filter type 0 (None)
        start = y * stride
        raw_rows.extend(rgba[start : start + stride])

    ihdr = struct.pack(">IIBBBBB", width, height, 8, 6, 0, 0, 0)
    png_bytes = (
        b"\x89PNG\r\n\x1a\n"
        + chunk(b"IHDR", ihdr)
        + chunk(b"IDAT", zlib.compress(bytes(raw_rows), level=9))
        + chunk(b"IEND", b"")
    )
    path.write_bytes(png_bytes)


def clamp_byte(v: int) -> int:
    return 0 if v < 0 else (255 if v > 255 else v)


def shade(color: Color, delta: int) -> Color:
    r, g, b, a = color
    return (clamp_byte(r + delta), clamp_byte(g + delta), clamp_byte(b + delta), a)


class DualTextureAtlas:
    """Manages paired base (.png) and emissive (_glowmask.png) RGBA canvases with simple shelf packing."""

    def __init__(self, width: int = 128, height: int = 128, seed: int = 42) -> None:
        self.width = width
        self.height = height
        self.base = bytearray(width * height * 4)
        self.glow = bytearray(width * height * 4)
        self.rng = random.Random(seed)
        self._cursor_x = 1
        self._cursor_y = 1
        self._shelf_h = 0

    def alloc(self, w: int, h: int) -> Tuple[int, int, int, int]:
        pw = max(1, int(math.ceil(w)))
        ph = max(1, int(math.ceil(h)))
        if self._cursor_x + pw + 1 >= self.width:
            self._cursor_x = 1
            self._cursor_y += self._shelf_h + 1
            self._shelf_h = 0
        if self._cursor_y + ph + 1 >= self.height:
            raise RuntimeError(f"Texture atlas ({self.width}x{self.height}) overflow while packing {pw}x{ph}")
        x, y = self._cursor_x, self._cursor_y
        self._cursor_x += pw + 1
        self._shelf_h = max(self._shelf_h, ph)
        return (x, y, pw, ph)

    def set_px(self, x: int, y: int, color: Color, emissive: bool = False) -> None:
        if x < 0 or y < 0 or x >= self.width or y >= self.height:
            return
        idx = (y * self.width + x) * 4
        r, g, b, a = color
        self.base[idx : idx + 4] = bytes((r, g, b, a))
        if emissive:
            self.glow[idx : idx + 4] = bytes((r, g, b, a))

    def fill_matte(
        self,
        rect: Tuple[int, int, int, int],
        color: Color,
        noise: int = 7,
        border_delta: int = -14,
        emissive: bool = False,
    ) -> None:
        x0, y0, w, h = rect
        for dy in range(h):
            for dx in range(w):
                is_edge = (dx == 0 or dy == 0 or dx == w - 1 or dy == h - 1) and (w >= 3 and h >= 3)
                jitter = self.rng.randint(-noise, noise) if noise > 0 else 0
                delta = jitter + (border_delta if is_edge else 0)
                self.set_px(x0 + dx, y0 + dy, shade(color, delta), emissive=emissive)

    def fill_camo(self, rect: Tuple[int, int, int, int], palette: Sequence[Color], border_delta: int = -12) -> None:
        x0, y0, w, h = rect
        for dy in range(h):
            for dx in range(w):
                bx = (x0 + dx) // 2
                by = (y0 + dy) // 2
                hval = ((bx * 73856093) ^ (by * 19349663) ^ (bx * by * 83492791)) & 0xFF
                c = palette[hval % len(palette)]
                jitter = self.rng.randint(-5, 5)
                is_edge = (dx == 0 or dy == 0 or dx == w - 1 or dy == h - 1) and (w >= 4 and h >= 4)
                self.set_px(x0 + dx, y0 + dy, shade(c, jitter + (border_delta if is_edge else 0)))

    def fill_hazard_stripes(
        self,
        rect: Tuple[int, int, int, int],
        yellow: Color = (232, 185, 35, 255),
        dark: Color = (34, 38, 42, 255),
        stripe_w: int = 2,
    ) -> None:
        x0, y0, w, h = rect
        for dy in range(h):
            for dx in range(w):
                band = ((dx + dy) // stripe_w) % 2
                base_col = yellow if band == 0 else dark
                self.set_px(x0 + dx, y0 + dy, shade(base_col, self.rng.randint(-5, 5)))

    def fill_perforated_metal(
        self,
        rect: Tuple[int, int, int, int],
        metal: Color = (68, 73, 79, 255),
        hole: Color = (24, 27, 30, 255),
    ) -> None:
        x0, y0, w, h = rect
        self.fill_matte(rect, metal, noise=5, border_delta=-10)
        for dy in range(1, h - 1, 2):
            for dx in range(1, w - 1, 2):
                self.set_px(x0 + dx, y0 + dy, hole)

    def draw_emerald_emblem(self, rect: Tuple[int, int, int, int], bg: Color) -> None:
        x0, y0, w, h = rect
        self.fill_matte(rect, bg, noise=4, border_delta=-10)
        cx = w // 2
        cy = h // 2
        em = (42, 245, 148, 255)
        em_hi = (155, 255, 208, 255)
        for dy in range(h):
            for dx in range(w):
                dist = abs(dx - cx) + abs(dy - cy)
                if dist <= max(1, min(w, h) // 2 - 1):
                    self.set_px(x0 + dx, y0 + dy, em_hi if dist == 0 else em, emissive=True)

    def draw_glow_optic(
        self,
        rect: Tuple[int, int, int, int],
        housing: Color = (45, 50, 56, 255),
        lens: Color = (55, 255, 195, 255),
        lens_core: Color = (210, 255, 245, 255),
    ) -> None:
        x0, y0, w, h = rect
        self.fill_matte(rect, housing, noise=3, border_delta=-8)
        for dy in range(1, max(2, h - 1)):
            for dx in range(1, max(2, w - 1)):
                if dx < w - 1 and dy < h - 1:
                    col = lens_core if (dx == w // 2 and dy == h // 2) else lens
                    self.set_px(x0 + dx, y0 + dy, col, emissive=True)

    def draw_villager_face(self, rect: Tuple[int, int, int, int]) -> None:
        x0, y0, w, h = rect
        skin = (188, 138, 108, 255)
        self.fill_matte(rect, skin, noise=4, border_delta=-8)
        brow = (72, 46, 32, 255)
        eye_white = (238, 238, 238, 255)
        eye_green = (42, 138, 72, 255)
        mouth = (115, 76, 58, 255)

        if w >= 8 and h >= 10:
            # Classic villager unibrow
            for dx in range(1, 7):
                self.set_px(x0 + dx, y0 + 4, brow)
            # Eyes
            self.set_px(x0 + 1, y0 + 5, eye_white)
            self.set_px(x0 + 2, y0 + 5, eye_green)
            self.set_px(x0 + 5, y0 + 5, eye_green)
            self.set_px(x0 + 6, y0 + 5, eye_white)
            # Stoic tactical mouth
            for dx in range(2, 6):
                self.set_px(x0 + dx, y0 + 8, mouth)

    def draw_bandolier_chest(self, rect: Tuple[int, int, int, int], vest: Color = (62, 74, 52, 255)) -> None:
        x0, y0, w, h = rect
        self.fill_matte(rect, vest, noise=5, border_delta=-12)
        strap = (38, 42, 36, 255)
        shell_red = (186, 42, 38, 255)
        shell_brass = (212, 174, 62, 255)
        for dy in range(h):
            for dx in range(w):
                diag = dx - int(dy * (w / max(1.0, float(h))))
                if abs(diag) <= 1:
                    self.set_px(x0 + dx, y0 + dy, strap)
                    if dy % 2 == 1 and dx + 1 < w:
                        self.set_px(x0 + dx, y0 + dy, shell_red)
                        self.set_px(x0 + dx + 1, y0 + dy, shell_brass)
        # Small glowing emerald tactical patch on upper left chest
        if w >= 7 and h >= 6:
            self.set_px(x0 + w - 2, y0 + 1, (48, 245, 148, 255), emissive=True)
            self.set_px(x0 + w - 2, y0 + 2, (48, 245, 148, 255), emissive=True)

    def save(self, base_path: Path, glow_path: Path) -> None:
        write_png(base_path, self.width, self.height, self.base)
        write_png(glow_path, self.width, self.height, self.glow)


class GeoModelBuilder:
    """Builds Bedrock 1.12.0 .geo.json models with automatic per-face UV allocation."""

    def __init__(self, identifier: str, atlas: DualTextureAtlas, visible_bounds_w: float = 3.0, visible_bounds_h: float = 3.0) -> None:
        self.identifier = identifier
        self.atlas = atlas
        self.visible_bounds_w = visible_bounds_w
        self.visible_bounds_h = visible_bounds_h
        self.bones: List[Dict] = []
        self._bone_map: Dict[str, Dict] = {}

    def add_bone(
        self,
        name: str,
        pivot: Sequence[float],
        parent: Optional[str] = None,
        rotation: Optional[Sequence[float]] = None,
    ) -> Dict:
        bone: Dict = {
            "name": name,
            "pivot": [round(float(v), 3) for v in pivot],
            "cubes": [],
        }
        if parent:
            bone["parent"] = parent
        if rotation:
            bone["rotation"] = [round(float(v), 3) for v in rotation]
        self.bones.append(bone)
        self._bone_map[name] = bone
        return bone

    def add_cube(
        self,
        bone_name: str,
        origin: Sequence[float],
        size: Sequence[float],
        painter,
        face_painters: Optional[Dict[str, object]] = None,
        pivot: Optional[Sequence[float]] = None,
        rotation: Optional[Sequence[float]] = None,
        inflate: float = 0.0,
    ) -> None:
        sx, sy, sz = float(size[0]), float(size[1]), float(size[2])
        face_dims = {
            "north": (sx, sy),
            "south": (sx, sy),
            "east": (sz, sy),
            "west": (sz, sy),
            "up": (sx, sz),
            "down": (sx, sz),
        }
        uv_dict: Dict[str, Dict[str, List[int]]] = {}
        for face, (fw, fh) in face_dims.items():
            rect = self.atlas.alloc(fw, fh)
            fn = (face_painters or {}).get(face, painter)
            fn(self.atlas, rect)
            uv_dict[face] = {"uv": [rect[0], rect[1]], "uv_size": [rect[2], rect[3]]}

        cube: Dict = {
            "origin": [round(float(v), 3) for v in origin],
            "size": [round(float(v), 3) for v in size],
            "uv": uv_dict,
        }
        if pivot is not None:
            cube["pivot"] = [round(float(v), 3) for v in pivot]
        if rotation is not None:
            cube["rotation"] = [round(float(v), 3) for v in rotation]
        if abs(inflate) > 1e-5:
            cube["inflate"] = round(float(inflate), 3)

        self._bone_map[bone_name]["cubes"].append(cube)

    def to_dict(self) -> Dict:
        return {
            "format_version": "1.12.0",
            "minecraft:geometry": [
                {
                    "description": {
                        "identifier": self.identifier,
                        "texture_width": self.atlas.width,
                        "texture_height": self.atlas.height,
                        "visible_bounds_width": self.visible_bounds_w,
                        "visible_bounds_height": self.visible_bounds_h,
                        "visible_bounds_offset": [0, round(self.visible_bounds_h * 0.5, 2), 0],
                    },
                    "bones": self.bones,
                }
            ],
        }

    def save(self, geo_path: Path) -> None:
        geo_path.parent.mkdir(parents=True, exist_ok=True)
        geo_path.write_text(json.dumps(self.to_dict(), indent=2), encoding="utf-8")
