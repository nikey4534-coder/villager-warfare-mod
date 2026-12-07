"""Generates the dedicated 2D GUI icons, high-detail 3D sub-voxel models, 128x128
matte pixel atlas, attachment item icons (suppressor & 45-rd extended magazine), and
4-state NeoForge separate_transforms overrides for villagerwarfare:assault_rifle.

Run from repo root:
    python tools/model_gen/generate_assault_rifle_assets.py
"""

from __future__ import annotations

import json
from pathlib import Path
from typing import Dict, List, Optional, Sequence, Tuple

from geo_builder import Color, DualTextureAtlas, shade, write_png

ASSETS = Path(__file__).resolve().parents[2] / "src" / "main" / "resources" / "assets" / "villagerwarfare"
TEX_SIZE = 128

OLIVE_MAIN: Color = (78, 94, 62, 255)
OLIVE_DARK: Color = (52, 64, 42, 255)
OLIVE_LIGHT: Color = (98, 114, 78, 255)
CAMO_WOODLAND: Tuple[Color, ...] = (
    (74, 88, 58, 255),
    (52, 64, 44, 255),
    (96, 86, 62, 255),
    (42, 48, 38, 255),
)
GUNMETAL: Color = (72, 78, 86, 255)
GUNMETAL_DARK: Color = (38, 42, 48, 255)
GUNMETAL_LIGHT: Color = (114, 122, 132, 255)
POLYMER_DARK: Color = (30, 32, 36, 255)
GLOW_CYAN_GREEN: Color = (52, 255, 185, 255)
GLOW_CORE: Color = (205, 255, 240, 255)
BRASS: Color = (214, 174, 62, 255)
BORE_BLACK: Color = (14, 16, 18, 255)

VALID_VANILLA_ROTATIONS = (-45.0, -22.5, 0.0, 22.5, 45.0)


def to_uv(rect: Tuple[int, int, int, int], tex_size: int = TEX_SIZE) -> List[float]:
    x, y, w, h = rect
    scale = 16.0 / float(tex_size)
    return [
        round(x * scale, 4),
        round(y * scale, 4),
        round((x + w) * scale, 4),
        round((y + h) * scale, 4),
    ]


def validate_item_model_3d(elements: Sequence[Dict]) -> None:
    """Validates all vanilla Minecraft BlockElement invariants before exporting JSON."""
    for idx, elem in enumerate(elements):
        frm = elem["from"]
        to = elem["to"]
        for axis_i in range(3):
            if not (-16.0 <= frm[axis_i] <= 32.0 and -16.0 <= to[axis_i] <= 32.0):
                raise ValueError(f"Element #{idx} out of [-16, 32] bounds: from={frm}, to={to}")
            if frm[axis_i] > to[axis_i]:
                raise ValueError(f"Element #{idx} inverted bounds: from={frm}, to={to}")
        rot = elem.get("rotation")
        if rot is not None:
            if rot.get("axis") not in ("x", "y", "z"):
                raise ValueError(f"Element #{idx} invalid rotation axis: {rot}")
            if float(rot.get("angle", 0.0)) not in VALID_VANILLA_ROTATIONS:
                raise ValueError(
                    f"Element #{idx} angle {rot.get('angle')} is not in {VALID_VANILLA_ROTATIONS}"
                )
        for face_name, face_data in elem["faces"].items():
            for u in face_data["uv"]:
                if not (0.0 <= u <= 16.0):
                    raise ValueError(f"Element #{idx} face {face_name} UV out of [0, 16]: {face_data['uv']}")


def make_box(
    from_xyz: Sequence[float],
    to_xyz: Sequence[float],
    uv_all: List[float],
    face_uvs: Optional[Dict[str, List[float]]] = None,
    rotation: Optional[Dict] = None,
) -> Dict:
    faces = {}
    for face in ("north", "south", "east", "west", "up", "down"):
        uv = (face_uvs or {}).get(face, uv_all)
        faces[face] = {"uv": uv, "texture": "#0"}
    elem: Dict = {
        "from": [round(float(v), 3) for v in from_xyz],
        "to": [round(float(v), 3) for v in to_xyz],
        "faces": faces,
    }
    if rotation is not None:
        elem["rotation"] = rotation
    return elem


def fill_stippled_grip(atlas: DualTextureAtlas, rect: Tuple[int, int, int, int]) -> None:
    x0, y0, w, h = rect
    for dy in range(h):
        for dx in range(w):
            checker = 6 if (dx + dy) % 2 == 0 else -5
            edge = -6 if (dx == 0 or dy == 0 or dx == w - 1 or dy == h - 1) else 0
            atlas.set_px(x0 + dx, y0 + dy, shade(POLYMER_DARK, checker + edge))


def fill_picatinny_rail(atlas: DualTextureAtlas, rect: Tuple[int, int, int, int]) -> None:
    x0, y0, w, h = rect
    for dy in range(h):
        slot = dy % 2 == 0
        base = GUNMETAL if slot else (22, 25, 29, 255)
        for dx in range(w):
            ridge = -8 if (dx == 0 or dx == w - 1) else (4 if slot and 1 < dx < w - 2 else 0)
            atlas.set_px(x0 + dx, y0 + dy, shade(base, ridge))


def fill_mag_window(atlas: DualTextureAtlas, rect: Tuple[int, int, int, int]) -> None:
    x0, y0, w, h = rect
    atlas.fill_matte(rect, GUNMETAL_DARK, noise=3, border_delta=-8)
    for dy in range(2, h - 2):
        for dx in range(3, w - 3):
            if dy % 2 == 0:
                atlas.set_px(x0 + dx, y0 + dy, shade(BRASS, -10 if dx == w - 4 else 6))
            else:
                atlas.set_px(x0 + dx, y0 + dy, (88, 70, 30, 255))


def fill_ejection_port(atlas: DualTextureAtlas, rect: Tuple[int, int, int, int]) -> None:
    x0, y0, w, h = rect
    atlas.fill_matte(rect, BORE_BLACK, noise=2, border_delta=-4)
    for dy in range(1, h - 1):
        for dx in range(2, w - 2):
            delta = 8 if dx == w // 2 else 0
            atlas.set_px(x0 + dx, y0 + dy, shade(GUNMETAL_LIGHT, delta))


def fill_fluted_suppressor(atlas: DualTextureAtlas, rect: Tuple[int, int, int, int]) -> None:
    x0, y0, w, h = rect
    atlas.fill_matte(rect, (34, 38, 44, 255), noise=3, border_delta=-6)
    for dy in range(1, h - 1):
        for dx in range(1, w - 1):
            if dx % 3 == 0:
                atlas.set_px(x0 + dx, y0 + dy, (22, 25, 30, 255))
            elif dy == 2:
                atlas.set_px(x0 + dx, y0 + dy, shade(GUNMETAL, 10))
    if w >= 8 and h >= 6:
        for dy in range(1, h - 1):
            atlas.set_px(x0 + 2, y0 + dy, GLOW_CYAN_GREEN, emissive=True)


def fill_holo_control_pad(atlas: DualTextureAtlas, rect: Tuple[int, int, int, int]) -> None:
    x0, y0, w, h = rect
    atlas.fill_matte(rect, (24, 27, 32, 255), noise=1, border_delta=-5)
    # Recessed rear control bezel with crisp UP (+), DOWN (-), and NV indicators
    if w >= 12 and h >= 6:
        for dy in range(2, h - 2):
            for dx in range(2, w - 2):
                atlas.set_px(x0 + dx, y0 + dy, (18, 20, 24, 255))
        mid_y = y0 + h // 2
        atlas.set_px(x0 + 3, mid_y, (64, 210, 145, 255))
        atlas.set_px(x0 + 4, mid_y, (64, 210, 145, 255))
        atlas.set_px(x0 + 6, mid_y, (46, 170, 220, 255), emissive=True)
        atlas.set_px(x0 + 7, mid_y, (46, 170, 220, 255), emissive=True)
        atlas.set_px(x0 + 9, mid_y, (64, 210, 145, 255))
        atlas.set_px(x0 + 10, mid_y, (64, 210, 145, 255))


def finalize_icon_with_outline(pixels: List[List[Optional[Color]]], out_path: Path, size: int = 32) -> None:
    outline_col: Color = (20, 24, 28, 255)
    outlined: List[List[Color]] = [[(0, 0, 0, 0) for _ in range(size)] for _ in range(size)]
    for py in range(size):
        for px in range(size):
            if pixels[py][px] is not None:
                outlined[py][px] = pixels[py][px]  # type: ignore[assignment]
                continue
            for oy, ox in ((-1, 0), (1, 0), (0, -1), (0, 1)):
                ny, nx = py + oy, px + ox
                if 0 <= ny < size and 0 <= nx < size and pixels[ny][nx] is not None:
                    outlined[py][px] = outline_col
                    break

    rgba = bytearray(size * size * 4)
    for py in range(size):
        for px in range(size):
            r, g, b, a = outlined[py][px]
            idx = (py * size + px) * 4
            rgba[idx : idx + 4] = bytes((r, g, b, a))
    write_png(out_path, size, size, rgba)


def generate_rifle_icon_32x32(
    out_path: Path,
    suppressed: bool = False,
    ext_mag: bool = False,
    optic_id: str = "none",
) -> None:
    """Draws a crisp 32x32 diagonal pixel-art 2D rifle icon matching installed attachments."""
    size = 32
    pixels: List[List[Optional[Color]]] = [[None for _ in range(size)] for _ in range(size)]
    inv_sqrt2 = 0.70710678

    for py in range(size):
        for px in range(size):
            cx = (px + 0.5) - (14.9 if suppressed else 15.8)
            cy = (py + 0.5) - (16.4 if suppressed else 15.8)
            along = (cx - cy) * inv_sqrt2
            perp = (-cx - cy) * inv_sqrt2

            col: Optional[Color] = None

            # 1. Buttstock
            if -16.8 <= along <= -15.4 and -3.0 <= perp <= 1.25:
                col = POLYMER_DARK
            elif -15.4 < along <= -8.4 and -0.4 <= perp <= 1.25:
                col = OLIVE_MAIN if perp > 0.45 else OLIVE_DARK
            elif -15.4 < along <= -10.4 and -2.6 <= perp <= -1.25:
                col = OLIVE_DARK
            elif -12.6 <= along <= -10.8 and -1.6 <= perp <= 0.0:
                col = GUNMETAL
            elif -10.8 < along <= -8.0 and -0.75 <= perp <= 0.85:
                col = GUNMETAL

            # 2. Angled pistol grip & trigger guard
            grip_center = -5.6 + (perp + 0.8) * 0.48
            if -5.0 <= perp <= -0.75 and abs(along - grip_center) <= 1.05:
                col = (52, 56, 62, 255) if (px + py) % 2 == 0 else POLYMER_DARK
            if -2.6 <= perp <= -1.8 and -5.0 <= along <= -1.6:
                col = GUNMETAL_DARK

            # 3. Magazine (30-rd vs 45-rd long curved PMAG)
            mag_depth = 7.7 if ext_mag else 5.4
            mag_t = (-0.85 - perp) / mag_depth
            if 0.0 <= mag_t <= 1.0:
                mag_center = 1.65 + (mag_t * mag_t) * (3.1 if ext_mag else 1.95)
                if abs(along - mag_center) <= 1.32:
                    if 0.28 <= mag_t <= 0.72 and abs(along - mag_center) <= 0.45:
                        col = BRASS
                    elif mag_t > 0.88:
                        col = OLIVE_LIGHT if ext_mag else POLYMER_DARK
                    else:
                        col = (54, 58, 64, 255) if mag_center - along > 0.2 else GUNMETAL_DARK

            # 4. Upper & Lower Receiver
            if -8.2 <= along <= 1.8 and -1.1 <= perp <= 1.45:
                if perp >= 0.15:
                    if -2.8 <= along <= -0.8 and 0.3 <= perp <= 1.0:
                        col = BRASS
                    elif -7.2 <= along <= -5.2 and 0.3 <= perp <= 1.05:
                        col = GLOW_CYAN_GREEN
                    else:
                        col = OLIVE_LIGHT if perp > 0.95 else OLIVE_MAIN
                else:
                    col = GUNMETAL if perp > -0.6 else GUNMETAL_DARK

            # 5. Top Rail & Modular Optic Silhouette
            if -6.6 <= along <= -5.4 and 1.45 <= perp <= 2.35 and optic_id != "sniper":
                col = GUNMETAL_LIGHT  # folded rear BUIS

            if optic_id == "holo":
                if -4.2 <= along <= 0.2 and 1.45 <= perp <= 2.25:
                    col = GUNMETAL_DARK
                if -4.0 <= along <= -0.1 and 2.25 < perp <= 4.15:
                    if -2.9 <= along <= -1.1 and 2.45 <= perp <= 3.55:
                        col = GLOW_CORE if abs(along + 2.0) < 0.65 and abs(perp - 3.0) < 0.55 else GLOW_CYAN_GREEN
                    elif perp > 3.55:
                        col = GUNMETAL_LIGHT
                    else:
                        col = GUNMETAL
            elif optic_id == "acog":
                if -4.6 <= along <= -0.2 and 1.45 <= perp <= 2.15:
                    col = GUNMETAL_DARK
                if -6.2 <= along <= 1.4 and 2.15 < perp <= 4.05:
                    if 3.55 < perp <= 4.05 and -4.2 <= along <= 0.2:
                        col = GLOW_CORE if -2.5 <= along <= -1.2 else GLOW_CYAN_GREEN
                    elif along > 0.4:
                        col = GUNMETAL_LIGHT if perp > 3.1 else (86, 200, 165, 255)
                    elif along < -5.2:
                        col = POLYMER_DARK
                    else:
                        col = OLIVE_LIGHT if perp > 2.95 else OLIVE_MAIN
            elif optic_id == "sniper":
                if (-5.8 <= along <= -4.4 or -0.6 <= along <= 0.8) and 1.45 <= perp <= 2.25:
                    col = GUNMETAL_DARK
                if -7.4 <= along <= 3.6 and 2.15 < perp <= 3.85:
                    if -3.1 <= along <= -1.6 and perp >= 3.45:
                        col = GUNMETAL_LIGHT  # central elevation turret
                    elif 1.8 <= along <= 3.6:
                        if along >= 2.9:
                            col = GLOW_CORE if perp > 3.1 else (90, 225, 180, 255)
                        else:
                            col = GUNMETAL_LIGHT if perp > 3.2 else GUNMETAL_DARK
                    elif perp <= 3.45:
                        col = GUNMETAL_LIGHT if perp > 3.05 else (POLYMER_DARK if perp < 2.55 else GUNMETAL)

            # 6. Handguard + Foregrip + Laser
            if 1.8 < along <= 10.6 and -1.0 <= perp <= 1.45:
                if perp > 0.9:
                    col = GUNMETAL_LIGHT if int(round(along * 2.0)) % 2 == 0 else GUNMETAL_DARK
                elif -0.35 <= perp <= 0.65 and 2.8 <= along <= 9.6:
                    col = OLIVE_LIGHT if perp > 0.15 else OLIVE_MAIN
                else:
                    col = GUNMETAL_DARK if int(round(along * 1.5)) % 2 == 0 else GUNMETAL
            if -3.0 <= perp <= -1.0 and 5.4 + (-1.0 - perp) * 0.4 <= along <= 8.4 + (-1.0 - perp) * 0.3:
                col = POLYMER_DARK
            if 8.2 <= along <= 10.5 and 1.35 <= perp <= 2.4:
                col = GLOW_CYAN_GREEN if along > 9.9 else GUNMETAL_DARK

            # 7. Gas block + Front Sight + Barrel + Muzzle (Flash Hider vs Suppressor)
            if 10.6 < along <= 12.2 and 0.9 <= perp <= 2.6:
                col = GUNMETAL_LIGHT if perp > 2.0 else GUNMETAL
            barrel_end = 13.8 if suppressed else 15.3
            if 10.6 < along <= barrel_end and -0.48 <= perp <= 0.65:
                col = GUNMETAL_LIGHT if perp > 0.1 else GUNMETAL

            if suppressed:
                if 13.8 < along <= 19.6 and -1.05 <= perp <= 1.15:
                    if 14.3 <= along <= 15.0:
                        col = GLOW_CYAN_GREEN  # tactical emerald QD ring
                    elif perp > 0.45:
                        col = GUNMETAL
                    elif int(round(along)) % 2 == 0:
                        col = POLYMER_DARK
                    else:
                        col = GUNMETAL_DARK
            else:
                if 15.3 < along <= 17.8 and -0.78 <= perp <= 0.95:
                    if along > 16.9 and abs(perp) < 0.35:
                        col = GUNMETAL_DARK
                    else:
                        col = GUNMETAL_LIGHT if perp > 0.25 else GUNMETAL_DARK

            pixels[py][px] = col

    finalize_icon_with_outline(pixels, out_path, size)


def generate_suppressor_icon_32x32(out_path: Path) -> None:
    """Draws a crisp 32x32 diagonal tactical cylindrical suppressor icon."""
    size = 32
    pixels: List[List[Optional[Color]]] = [[None for _ in range(size)] for _ in range(size)]
    inv_sqrt2 = 0.70710678

    for py in range(size):
        for px in range(size):
            cx = (px + 0.5) - 15.5
            cy = (py + 0.5) - 15.5
            along = (cx - cy) * inv_sqrt2
            perp = (-cx - cy) * inv_sqrt2

            col: Optional[Color] = None
            if -12.5 <= along <= -8.5 and -2.2 <= perp <= 2.2:
                col = GUNMETAL if perp > 0.5 else GUNMETAL_DARK  # QD thread collar
            elif -8.5 < along <= -6.8 and -2.5 <= perp <= 2.5:
                col = GLOW_CYAN_GREEN if abs(perp) < 1.6 else OLIVE_DARK  # emerald lock ring
            elif -6.8 < along <= 10.5 and -2.7 <= perp <= 2.7:
                if perp > 1.3:
                    col = GUNMETAL_LIGHT
                elif perp < -1.4:
                    col = POLYMER_DARK
                elif int(round(along)) % 2 == 0:
                    col = (44, 48, 56, 255)
                else:
                    col = GUNMETAL_DARK
            elif 10.5 < along <= 12.2 and -2.1 <= perp <= 2.1:
                col = BORE_BLACK if abs(perp) < 0.9 else GUNMETAL
            pixels[py][px] = col

    finalize_icon_with_outline(pixels, out_path, size)


def generate_extended_mag_icon_32x32(out_path: Path) -> None:
    """Draws a crisp 32x32 45-round curved extended PMAG item icon."""
    size = 32
    pixels: List[List[Optional[Color]]] = [[None for _ in range(size)] for _ in range(size)]

    for py in range(size):
        for px in range(size):
            col: Optional[Color] = None
            # Curve down from top-left feed lips (x~12, y~4) toward bottom-right baseplate (x~20, y~26)
            if 4 <= py <= 26:
                t = (py - 4) / 22.0
                center_x = 11.2 + (t * t) * 7.8 + t * 1.4
                half_w = 3.6
                dx = px + 0.5 - center_x
                if abs(dx) <= half_w:
                    if py <= 6:
                        col = GUNMETAL if abs(dx) > 1.2 else BRASS  # top feed lips & exposed round
                    elif py >= 24:
                        col = OLIVE_LIGHT if dx < 0 else OLIVE_DARK  # extended tactical floorplate
                    elif 10 <= py <= 20 and abs(dx) <= 1.25:
                        col = BRASS if py % 2 == 0 else (112, 88, 36, 255)  # stacked 5.56 ammo window
                    elif py in (9, 13, 17, 21) and dx < 0:
                        col = GUNMETAL_LIGHT  # polymer grip ribs
                    elif dx < -1.0:
                        col = (56, 62, 70, 255)
                    elif dx > 1.5:
                        col = POLYMER_DARK
                    else:
                        col = GUNMETAL_DARK
                # Baseplate front toe
                if 24 <= py <= 26 and half_w < dx <= half_w + 1.6:
                    col = OLIVE_MAIN
            pixels[py][px] = col

    finalize_icon_with_outline(pixels, out_path, size)


def build_rifle_elements(
    uvs: Dict[str, List[float]],
    suppressed: bool,
    ext_mag: bool,
    optic_id: str = "none",
) -> List[Dict]:
    elements: List[Dict] = [
        # === Skeletonized Adjustable Buttstock (Z: 15.8 .. 24.8) ===
        make_box([7.3, 7.6, 15.8], [8.7, 9.0, 21.8], uvs["gunmetal"]),
        make_box([7.05, 8.2, 17.0], [8.95, 9.3, 23.8], uvs["olive_dark"]),
        make_box([7.15, 9.25, 17.5], [8.85, 9.85, 22.0], uvs["grip"]),
        make_box([7.25, 5.4, 21.4], [8.75, 8.2, 23.8], uvs["olive"]),
        make_box([7.35, 5.4, 18.2], [8.65, 6.2, 21.6], uvs["olive_dark"]),
        make_box(
            [7.4, 5.7, 16.4],
            [8.6, 8.2, 17.4],
            uvs["gunmetal_dark"],
            rotation={"origin": [8.0, 8.0, 16.9], "axis": "x", "angle": -22.5},
        ),
        make_box([6.95, 5.1, 23.8], [9.05, 9.5, 24.8], uvs["grip"]),
        make_box([6.75, 6.0, 22.2], [7.05, 6.9, 23.0], uvs["gunmetal_light"]),

        # === Sculpted Upper & Lower Receiver (Z: 5.4 .. 16.0) ===
        make_box([6.95, 6.3, 5.4], [9.05, 8.2, 16.0], uvs["gunmetal"]),
        make_box([6.85, 5.9, 6.8], [9.15, 6.6, 10.2], uvs["gunmetal_dark"]),
        make_box(
            [6.88, 8.2, 5.4],
            [9.12, 9.85, 16.0],
            uvs["camo"],
            face_uvs={"east": uvs["emerald"], "west": uvs["emerald"]},
        ),
        make_box([9.06, 8.4, 9.0], [9.18, 9.25, 11.8], uvs["bolt"]),
        make_box([9.08, 8.25, 11.8], [9.32, 9.15, 12.6], uvs["brass"]),
        make_box([9.08, 8.5, 12.7], [9.3, 9.0, 14.0], uvs["gunmetal_dark"]),
        make_box([6.55, 8.95, 10.4], [6.95, 9.5, 12.3], uvs["gunmetal_light"]),
        make_box([6.75, 6.8, 13.4], [6.95, 7.6, 14.4], uvs["olive_light"]),
        make_box([9.05, 6.8, 13.4], [9.25, 7.6, 14.4], uvs["olive_light"]),

        # === Ergonomic Pistol Grip & Trigger Guard ===
        make_box(
            [7.25, 2.75, 13.1],
            [8.75, 6.55, 15.1],
            uvs["grip"],
            rotation={"origin": [8.0, 6.4, 14.0], "axis": "x", "angle": -22.5},
        ),
        make_box(
            [7.18, 2.4, 13.0],
            [8.82, 2.9, 15.25],
            uvs["gunmetal_dark"],
            rotation={"origin": [8.0, 6.4, 14.0], "axis": "x", "angle": -22.5},
        ),
        make_box([7.55, 5.15, 10.5], [8.45, 5.65, 13.5], uvs["gunmetal_dark"]),
        make_box([7.75, 5.65, 11.8], [8.25, 6.35, 12.35], uvs["gunmetal_light"]),

        # === Full-Length Top Picatinny Rail & Flip-Up Rear BUIS (folds flat when optic mounted) ===
        make_box([7.42, 9.85, -2.2], [8.58, 10.35, 15.5], uvs["picatinny"]),
        (
            make_box([7.40, 10.35, 13.9], [8.60, 10.52, 15.0], uvs["gunmetal_dark"])
            if optic_id != "none"
            else make_box([7.35, 10.35, 13.8], [8.65, 10.75, 15.1], uvs["gunmetal_dark"])
        ),

        # === Vented M-LOK Tactical Handguard (Z: -2.6 .. 5.4) ===
        make_box([7.05, 7.25, -2.6], [8.95, 9.75, 5.4], uvs["vented"]),
        make_box([7.4, 6.75, -2.4], [8.6, 7.25, 5.2], uvs["picatinny"]),
        make_box([6.82, 7.85, -1.6], [7.05, 9.1, 4.7], uvs["olive"]),
        make_box([8.95, 7.85, -1.6], [9.18, 9.1, 4.7], uvs["olive"]),

        # === Angled Tactical Foregrip + PEQ-15 Laser + Weapon Light ===
        make_box(
            [7.45, 5.2, 0.4],
            [8.55, 6.85, 2.2],
            uvs["grip"],
            rotation={"origin": [8.0, 6.75, 1.3], "axis": "x", "angle": 22.5},
        ),
        make_box([7.42, 6.25, 1.9], [8.58, 6.85, 3.8], uvs["olive_dark"]),
        make_box(
            [6.18, 7.95, -2.2],
            [6.85, 8.95, 0.7],
            uvs["gunmetal_dark"],
            face_uvs={"north": uvs["laser"], "up": uvs["olive_dark"]},
        ),
        make_box(
            [9.12, 7.55, -2.0],
            [9.72, 8.25, 1.2],
            uvs["gunmetal_light"],
            face_uvs={"north": uvs["optic"]},
        ),

        # === Gas Block, Front Sight Post (folded when optic mounted) & Heavy Barrel ===
        make_box([7.78, 9.15, -3.8], [8.22, 9.55, 5.4], uvs["gunmetal_light"]),
        make_box([7.32, 7.95, -4.0], [8.68, 9.85, -2.6], uvs["gunmetal"]),
        (
            make_box([7.68, 9.85, -3.6], [8.32, 10.06, -2.8], uvs["gunmetal_dark"])
            if optic_id != "none"
            else make_box([7.65, 9.85, -3.7], [8.35, 10.55, -2.75], uvs["gunmetal_dark"])
        ),
        make_box([7.52, 8.12, -9.0], [8.48, 9.08, -2.6], uvs["gunmetal_light"]),
    ]

    # === Magazine Module: Standard 30-Rd vs Extended 45-Rd ===
    elements.append(make_box([7.32, 4.1, 7.15], [8.68, 6.4, 9.85], uvs["gunmetal_dark"]))
    if ext_mag:
        elements.extend([
            make_box(
                [7.36, -0.35, 7.15],
                [8.64, 4.35, 9.85],
                uvs["olive_dark"],
                face_uvs={"east": uvs["mag_window"], "west": uvs["mag_window"]},
                rotation={"origin": [8.0, 4.3, 8.5], "axis": "x", "angle": 22.5},
            ),
            make_box(
                [7.22, -0.95, 6.95],
                [8.78, -0.3, 10.05],
                uvs["olive"],
                rotation={"origin": [8.0, 4.3, 8.5], "axis": "x", "angle": 22.5},
            ),
        ])
    else:
        elements.extend([
            make_box(
                [7.38, 1.9, 7.2],
                [8.62, 4.35, 9.8],
                uvs["olive_dark"],
                face_uvs={"east": uvs["mag_window"], "west": uvs["mag_window"]},
                rotation={"origin": [8.0, 4.3, 8.5], "axis": "x", "angle": 22.5},
            ),
            make_box(
                [7.25, 1.5, 7.05],
                [8.75, 1.95, 9.95],
                uvs["grip"],
                rotation={"origin": [8.0, 4.3, 8.5], "axis": "x", "angle": 22.5},
            ),
        ])

    # === Muzzle Module: Flash Hider vs Tactical Suppressor ===
    if suppressed:
        elements.extend([
            make_box([7.18, 7.78, -9.2], [8.82, 9.42, -8.1], uvs["gunmetal_dark"]),   # QD collar
            make_box([7.12, 7.72, -9.8], [8.88, 9.48, -9.2], uvs["suppressor"]),      # emerald lock ring
            make_box([7.05, 7.65, -15.3], [8.95, 9.55, -9.8], uvs["suppressor"]),     # fluted baffle body
            make_box([7.42, 8.02, -15.6], [8.58, 9.18, -15.25], uvs["bore"]),         # recessed dark bore cap
        ])
    else:
        elements.extend([
            make_box([7.28, 7.88, -10.8], [8.72, 9.32, -8.8], uvs["vented"]),
            make_box([7.55, 8.15, -11.0], [8.45, 9.05, -10.75], uvs["bore"]),
        ])

    # === Modular Top-Rail Optics (100% hollow view channels, attached to Picatinny rail) ===
    if optic_id == "holo":
        elements.extend([
            # Refined double-walled CNC EOTech EXPS3 (optical center X=8.0, Y=12.05)
            make_box([7.05, 10.35, 8.00], [8.95, 10.88, 11.15], uvs["holo_body"]),
            make_box([6.82, 10.42, 8.85], [7.05, 10.78, 10.25], uvs["gunmetal_light"]),
            make_box([7.12, 10.48, 7.60], [8.88, 10.92, 8.35], uvs["holo_body"]),
            make_box([8.88, 10.54, 7.72], [9.10, 10.88, 8.22], uvs["gunmetal_light"]),
            make_box(
                [7.22, 10.86, 10.92],
                [8.78, 11.14, 11.24],
                uvs["holo_body"],
                face_uvs={"south": uvs["holo_ctrl"]},
            ),
            # Slender outer armored roll-cage with +/-45-deg chamfered upper shoulders
            make_box(
                [6.74, 10.88, 9.42],
                [6.88, 12.74, 11.08],
                uvs["holo_body"],
                face_uvs={"east": uvs["holo_inner"]},
            ),
            make_box(
                [9.12, 10.88, 9.42],
                [9.26, 12.74, 11.08],
                uvs["holo_body"],
                face_uvs={"west": uvs["holo_inner"]},
            ),
            make_box(
                [7.06, 12.98, 9.42],
                [8.94, 13.12, 11.08],
                uvs["holo_body"],
                face_uvs={"down": uvs["holo_inner"]},
            ),
            make_box(
                [6.74, 12.70, 9.44],
                [6.88, 13.16, 11.06],
                uvs["holo_body"],
                face_uvs={"east": uvs["holo_inner"]},
                rotation={"origin": [6.81, 12.74, 10.25], "axis": "z", "angle": -45.0},
            ),
            make_box(
                [9.12, 12.70, 9.44],
                [9.26, 13.16, 11.06],
                uvs["holo_body"],
                face_uvs={"west": uvs["holo_inner"]},
                rotation={"origin": [9.19, 12.74, 10.25], "axis": "z", "angle": 45.0},
            ),
            # Ultra-thin recessed inner optical glass bezel (clear aperture X=[6.99..9.01], Y=[11.15..12.88])
            make_box([6.92, 11.08, 9.52], [6.99, 12.88, 10.96], uvs["holo_inner"]),
            make_box([9.01, 11.08, 9.52], [9.08, 12.88, 10.96], uvs["holo_inner"]),
            make_box([6.92, 12.88, 9.52], [9.08, 12.95, 10.96], uvs["holo_inner"]),
            make_box([6.92, 11.06, 9.52], [9.08, 11.15, 10.96], uvs["holo_inner"]),
            # Flush brass windage & elevation adjustment screws
            make_box([9.26, 11.35, 9.85], [9.34, 11.68, 10.18], uvs["brass"]),
            make_box([9.26, 11.35, 10.38], [9.34, 11.68, 10.71], uvs["brass"]),
        ])
    elif optic_id == "acog":
        elements.extend([
            make_box([7.35, 10.35, 8.6], [8.65, 11.25, 11.6], uvs["gunmetal_dark"]),  # riser pedestal
            make_box([7.15, 11.25, 7.6], [8.85, 11.55, 12.8], uvs["olive_dark"]),     # lower hollow tube wall
            make_box([7.15, 12.95, 7.6], [8.85, 13.30, 12.8], uvs["olive"]),          # upper hollow tube wall
            make_box([7.00, 11.55, 7.6], [7.30, 12.95, 12.8], uvs["olive_dark"]),     # left hollow wall
            make_box([8.70, 11.55, 7.6], [9.00, 12.95, 12.8], uvs["olive_dark"]),     # right hollow wall
            make_box([7.72, 13.30, 8.2], [8.28, 13.58, 11.8], uvs["optic"]),          # glowing tritium fiber bar
            make_box([6.90, 11.20, 7.2], [9.10, 11.55, 7.8], uvs["gunmetal_dark"]),   # flared front bell bottom
            make_box([6.90, 12.95, 7.2], [9.10, 13.35, 7.8], uvs["gunmetal_light"]),  # flared front bell top
            make_box([6.90, 11.55, 7.2], [7.30, 12.95, 7.8], uvs["gunmetal"]),        # flared front bell left
            make_box([8.70, 11.55, 7.2], [9.10, 12.95, 7.8], uvs["gunmetal"]),        # flared front bell right
        ])
    elif optic_id == "sniper":
        elements.extend([
            make_box([7.30, 10.35, 8.2], [8.70, 11.45, 9.3], uvs["gunmetal_dark"]),   # front cantilever ring base
            make_box([7.30, 10.35, 11.5], [8.70, 11.45, 12.6], uvs["gunmetal_dark"]), # rear cantilever ring base
            make_box([7.10, 11.40, 7.2], [8.90, 11.75, 13.6], uvs["gunmetal_dark"]),  # hollow main tube bottom
            make_box([7.10, 13.15, 7.2], [8.90, 13.50, 13.6], uvs["gunmetal"]),       # hollow main tube top
            make_box([6.95, 11.75, 7.2], [7.30, 13.15, 13.6], uvs["gunmetal_dark"]),  # hollow main tube left
            make_box([8.70, 11.75, 7.2], [9.05, 13.15, 13.6], uvs["gunmetal_dark"]),  # hollow main tube right
            make_box([7.55, 13.45, 9.8], [8.45, 14.05, 10.9], uvs["gunmetal_light"]), # elevation turret knob
            make_box([9.00, 12.05, 9.8], [9.45, 12.85, 10.9], uvs["gunmetal_light"]), # windage turret knob
            make_box([6.82, 11.25, 5.4], [9.18, 11.75, 7.4], uvs["gunmetal_dark"]),   # 50mm sunshade bell bot
            make_box([6.82, 13.15, 5.4], [9.18, 13.65, 7.4], uvs["gunmetal_light"]),  # 50mm sunshade bell top
            make_box([6.82, 11.75, 5.4], [7.30, 13.15, 7.4], uvs["gunmetal"]),        # 50mm sunshade bell left
            make_box([8.70, 11.75, 5.4], [9.18, 13.15, 7.4], uvs["gunmetal"]),        # 50mm sunshade bell right
        ])

    return elements


def build_display_transforms() -> Dict:
    return {
        "firstperson_righthand": {
            "rotation": [2, -5, 0],
            "translation": [-1.0, 3.2, -2.5],
            "scale": [0.68, 0.68, 0.68],
        },
        "firstperson_lefthand": {
            "rotation": [2, -5, 0],
            "translation": [-1.0, 3.2, -2.5],
            "scale": [0.68, 0.68, 0.68],
        },
        "thirdperson_righthand": {
            "rotation": [0, 0, 0],
            "translation": [0.0, 1.5, -3.5],
            "scale": [0.58, 0.58, 0.58],
        },
        "thirdperson_lefthand": {
            "rotation": [0, 0, 0],
            "translation": [0.0, 1.5, -3.5],
            "scale": [0.58, 0.58, 0.58],
        },
        "ground": {
            "rotation": [0, 0, 90],
            "translation": [0.0, 2.5, 0.0],
            "scale": [0.45, 0.45, 0.45],
        },
        "fixed": {
            "rotation": [0, 90, 0],
            "translation": [-1.5, 0.5, 0.0],
            "scale": [0.55, 0.55, 0.55],
        },
    }


def generate_assault_rifle() -> None:
    atlas = DualTextureAtlas(width=TEX_SIZE, height=TEX_SIZE, seed=505)

    rects = {
        "olive": atlas.alloc(16, 14),
        "olive_dark": atlas.alloc(16, 14),
        "olive_light": atlas.alloc(14, 12),
        "camo": atlas.alloc(24, 16),
        "gunmetal": atlas.alloc(18, 14),
        "gunmetal_dark": atlas.alloc(18, 14),
        "gunmetal_light": atlas.alloc(16, 12),
        "grip": atlas.alloc(16, 14),
        "picatinny": atlas.alloc(12, 24),
        "vented": atlas.alloc(20, 14),
        "mag_window": atlas.alloc(12, 16),
        "bolt": atlas.alloc(14, 8),
        "emerald": atlas.alloc(14, 14),
        "optic": atlas.alloc(12, 12),
        "laser": atlas.alloc(10, 10),
        "suppressor": atlas.alloc(18, 12),
        "brass": atlas.alloc(8, 8),
        "bore": atlas.alloc(8, 8),
        "holo_body": atlas.alloc(16, 12),
        "holo_inner": atlas.alloc(12, 10),
        "holo_ctrl": atlas.alloc(14, 8),
    }

    atlas.fill_matte(rects["olive"], OLIVE_MAIN, noise=5, border_delta=-10)
    atlas.fill_matte(rects["olive_dark"], OLIVE_DARK, noise=5, border_delta=-10)
    atlas.fill_matte(rects["olive_light"], OLIVE_LIGHT, noise=4, border_delta=-8)
    atlas.fill_camo(rects["camo"], CAMO_WOODLAND, border_delta=-10)
    atlas.fill_matte(rects["gunmetal"], GUNMETAL, noise=5, border_delta=-10)
    atlas.fill_matte(rects["gunmetal_dark"], GUNMETAL_DARK, noise=4, border_delta=-8)
    atlas.fill_matte(rects["gunmetal_light"], GUNMETAL_LIGHT, noise=4, border_delta=-8)
    fill_stippled_grip(atlas, rects["grip"])
    fill_picatinny_rail(atlas, rects["picatinny"])
    atlas.fill_perforated_metal(rects["vented"], GUNMETAL, (18, 20, 24, 255))
    fill_mag_window(atlas, rects["mag_window"])
    fill_ejection_port(atlas, rects["bolt"])
    atlas.draw_emerald_emblem(rects["emerald"], OLIVE_DARK)
    atlas.draw_glow_optic(rects["optic"], GUNMETAL_DARK, GLOW_CYAN_GREEN, GLOW_CORE)
    atlas.draw_glow_optic(rects["laser"], POLYMER_DARK, GLOW_CYAN_GREEN, GLOW_CORE)
    fill_fluted_suppressor(atlas, rects["suppressor"])
    atlas.fill_matte(rects["brass"], BRASS, noise=5, border_delta=-6)
    atlas.fill_matte(rects["bore"], BORE_BLACK, noise=2, border_delta=-4)
    atlas.fill_matte(rects["holo_body"], (28, 31, 36, 255), noise=1, border_delta=7)
    atlas.fill_matte(rects["holo_inner"], (16, 18, 22, 255), noise=0, border_delta=-2)
    fill_holo_control_pad(atlas, rects["holo_ctrl"])

    tex_dir = ASSETS / "textures" / "item"
    models_dir = ASSETS / "models" / "item"
    tex_dir.mkdir(parents=True, exist_ok=True)
    models_dir.mkdir(parents=True, exist_ok=True)

    write_png(tex_dir / "assault_rifle.png", atlas.width, atlas.height, atlas.base)
    generate_suppressor_icon_32x32(tex_dir / "suppressor.png")
    generate_extended_mag_icon_32x32(tex_dir / "rifle_extended_mag.png")

    (models_dir / "suppressor.json").write_text(
        json.dumps({"parent": "minecraft:item/generated", "textures": {"layer0": "villagerwarfare:item/suppressor"}}, indent=2),
        encoding="utf-8",
    )
    (models_dir / "rifle_extended_mag.json").write_text(
        json.dumps({"parent": "minecraft:item/generated", "textures": {"layer0": "villagerwarfare:item/rifle_extended_mag"}}, indent=2),
        encoding="utf-8",
    )

    uvs = {k: to_uv(r) for k, r in rects.items()}
    optic_defs = [
        ("none", "", 0),
        ("holo", "_holo", 1),
        ("acog", "_acog", 2),
        ("sniper", "_sniper", 3),
    ]
    overrides: List[Dict] = []

    for optic_id, optic_sfx, optic_code in optic_defs:
        for ext_mag in (False, True):
            for suppressed in (False, True):
                sup_sfx = "_suppressed" if suppressed else ""
                ext_sfx = "_extmag" if ext_mag else ""
                suffix = f"{optic_sfx}{sup_sfx}{ext_sfx}"
                state_val = float(optic_code * 4 + (2 if ext_mag else 0) + (1 if suppressed else 0))

                icon_name = f"assault_rifle_icon{suffix}"
                model_3d_name = f"assault_rifle_3d{suffix}"
                generate_rifle_icon_32x32(
                    tex_dir / f"{icon_name}.png",
                    suppressed=suppressed,
                    ext_mag=ext_mag,
                    optic_id=optic_id,
                )

                elements = build_rifle_elements(uvs, suppressed=suppressed, ext_mag=ext_mag, optic_id=optic_id)
                validate_item_model_3d(elements)

                model_3d_json = {
                    "credit": f"Villager Warfare - Standard Assault Rifle ({suffix or 'stock'})",
                    "texture_size": [TEX_SIZE, TEX_SIZE],
                    "textures": {
                        "0": "villagerwarfare:item/assault_rifle",
                        "particle": "villagerwarfare:item/assault_rifle",
                    },
                    "elements": elements,
                    "display": build_display_transforms(),
                }
                icon_model_json = {
                    "parent": "minecraft:item/generated",
                    "textures": {"layer0": f"villagerwarfare:item/{icon_name}"},
                }

                (models_dir / f"{model_3d_name}.json").write_text(json.dumps(model_3d_json, indent=2), encoding="utf-8")
                (models_dir / f"{icon_name}.json").write_text(json.dumps(icon_model_json, indent=2), encoding="utf-8")

                wrapper_json: Dict = {
                    "loader": "neoforge:separate_transforms",
                    "gui_light": "front",
                    "textures": {"particle": f"villagerwarfare:item/{icon_name}"},
                    "base": {"parent": f"villagerwarfare:item/{model_3d_name}"},
                    "perspectives": {"gui": {"parent": f"villagerwarfare:item/{icon_name}"}},
                }
                if suffix:
                    overrides.append({
                        "predicate": {"villagerwarfare:mod_state": state_val},
                        "model": f"villagerwarfare:item/assault_rifle{suffix}",
                    })
                (models_dir / f"assault_rifle{suffix}.json").write_text(
                    json.dumps(wrapper_json, indent=2),
                    encoding="utf-8",
                )

    overrides.sort(key=lambda entry: entry["predicate"]["villagerwarfare:mod_state"])
    stock_path = models_dir / "assault_rifle.json"
    stock_json = json.loads(stock_path.read_text(encoding="utf-8"))
    stock_json["overrides"] = overrides
    stock_path.write_text(json.dumps(stock_json, indent=2), encoding="utf-8")

    print("Generated suppressor, extended mag, and all 16 modular assault rifle 2D/3D variants successfully.")


if __name__ == "__main__":
    generate_assault_rifle()
