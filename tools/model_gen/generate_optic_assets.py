"""Generates 256x256 tactical scope overlay textures (icons are generated at 32x32
by generate_entity_and_item_icons.py).

Run from repo root:
    python tools/model_gen/generate_optic_assets.py
"""

from __future__ import annotations

import math
from pathlib import Path
from typing import Callable

from geo_builder import Color, write_png

ASSETS = Path(__file__).resolve().parents[2] / "src" / "main" / "resources" / "assets" / "villagerwarfare"


def blend_px(buf: bytearray, size: int, x: int, y: int, col: Color) -> None:
    if x < 0 or y < 0 or x >= size or y >= size or col[3] <= 0:
        return
    idx = (y * size + x) * 4
    sr, sg, sb, sa = col
    if sa >= 255:
        buf[idx : idx + 4] = bytes((sr, sg, sb, 255))
        return
    dr, dg, db, da = buf[idx], buf[idx + 1], buf[idx + 2], buf[idx + 3]
    a_src = sa / 255.0
    a_dst = da / 255.0
    out_a = a_src + a_dst * (1.0 - a_src)
    if out_a <= 1e-6:
        return
    out_r = int((sr * a_src + dr * a_dst * (1.0 - a_src)) / out_a)
    out_g = int((sg * a_src + dg * a_dst * (1.0 - a_src)) / out_a)
    out_b = int((sb * a_src + db * a_dst * (1.0 - a_src)) / out_a)
    buf[idx : idx + 4] = bytes((min(255, out_r), min(255, out_g), min(255, out_b), min(255, int(out_a * 255))))


def set_px(buf: bytearray, size: int, x: int, y: int, col: Color) -> None:
    if x < 0 or y < 0 or x >= size or y >= size:
        return
    idx = (y * size + x) * 4
    buf[idx : idx + 4] = bytes(col)


def _clamp01(v: float) -> float:
    return 0.0 if v < 0.0 else (1.0 if v > 1.0 else v)


def _smoothstep(edge0: float, edge1: float, x: float) -> float:
    t = _clamp01((x - edge0) / (edge1 - edge0))
    return t * t * (3.0 - 2.0 * t)


def _rounded_box_sdf(dx: float, dy: float, half_w: float, half_h: float, radius: float) -> float:
    qx = abs(dx) - (half_w - radius)
    qy = abs(dy) - (half_h - radius)
    return math.hypot(max(qx, 0.0), max(qy, 0.0)) + min(max(qx, qy), 0.0) - radius


def _segment_dist(px: float, py: float, ax: float, ay: float, bx: float, by: float) -> float:
    vx, vy = bx - ax, by - ay
    wx, wy = px - ax, py - ay
    len_sq = vx * vx + vy * vy
    t = _clamp01((wx * vx + wy * vy) / len_sq) if len_sq > 1e-8 else 0.0
    return math.hypot(px - (ax + t * vx), py - (ay + t * vy))


def generate_scope_holo_1x() -> None:
    """Generates a 512x512 ultra-smooth anti-aliased EOTech EXPS3-2 optical glass + holographic reticle."""
    size = 512
    buf = bytearray(size * size * 4)
    cx, cy = 255.5, 255.5

    ring_r = 78.0
    gap_half_rad = math.radians(7.5)
    inv_sqrt2 = 0.70710678

    for y in range(size):
        dy = y - cy
        for x in range(size):
            dx = x - cx

            # 1. Anti-reflective holographic optical window coating (strictly inside 3D frame)
            sdf = _rounded_box_sdf(dx, dy, 228.0, 188.0, 28.0)
            if sdf < 0.0:
                window_fade = _smoothstep(0.0, -14.0, sdf)
                rim = _smoothstep(-26.0, -3.0, sdf)
                # Diagonal subtle lens coating reflection sheen across upper-left glass
                diag = (dx + dy * 1.15) * inv_sqrt2
                sheen = math.exp(-((diag + 78.0) / 42.0) ** 2) * 0.65 + math.exp(-((diag - 48.0) / 28.0) ** 2) * 0.30
                glass_alpha = (9.0 + 19.0 * rim + 14.0 * sheen) * window_fade
                gr = int(round(36.0 * (1.0 - rim) + 12.0 * rim + 95.0 * sheen))
                gg = int(round(135.0 * (1.0 - rim) + 38.0 * rim + 120.0 * sheen))
                gb = int(round(115.0 * (1.0 - rim) + 36.0 * rim + 115.0 * sheen))
                ga = int(round(_clamp01(glass_alpha / 255.0) * 255.0))
                if ga > 0:
                    set_px(buf, size, x, y, (min(255, gr), min(255, gg), min(255, gb), ga))

            # 2. Analytic Gaussian holographic reticle (pinpoint 1-MOA dot, 150m sub-dot, 65-MOA ring, cardinal hashes)
            r = math.hypot(dx, dy)
            if r > 118.0:
                continue

            # Center 1-MOA dot
            core = math.exp(-((r / 1.65) ** 2))
            bloom = math.exp(-((r / 4.6) ** 2)) * 0.58

            # Secondary 150m BDC ballistic sub-dot
            d_sub = math.hypot(dx, dy - 24.0)
            core = max(core, 0.78 * math.exp(-((d_sub / 1.10) ** 2)))
            bloom = max(bloom, 0.42 * math.exp(-((d_sub / 3.0) ** 2)))

            # 65-MOA outer ring with smooth cardinal notches
            ring_err = abs(r - ring_r)
            if ring_err <= 10.0 and r > 1.0:
                ang_axis = min(
                    abs(math.atan2(abs(dy), abs(dx))),
                    abs(math.atan2(abs(dx), abs(dy))),
                )
                gap_mask = _smoothstep(gap_half_rad - 0.035, gap_half_rad + 0.035, ang_axis)
                core = max(core, gap_mask * math.exp(-((ring_err / 1.45) ** 2)))
                bloom = max(bloom, gap_mask * 0.52 * math.exp(-((ring_err / 4.8) ** 2)))

            # 4 crisp cardinal stadia ticks spanning r in [58.0, 96.0]
            tick_d = min(
                _segment_dist(dx, dy, 0.0, -96.0, 0.0, -58.0),
                _segment_dist(dx, dy, 0.0, 58.0, 0.0, 96.0),
                _segment_dist(dx, dy, -96.0, 0.0, -58.0, 0.0),
                _segment_dist(dx, dy, 58.0, 0.0, 96.0, 0.0),
            )
            if tick_d <= 8.0:
                core = max(core, 0.94 * math.exp(-((tick_d / 1.35) ** 2)))
                bloom = max(bloom, 0.48 * math.exp(-((tick_d / 4.2) ** 2)))

            if bloom > 0.015 or core > 0.015:
                intensity = _clamp01(core + bloom * 0.65)
                hot = _clamp01(core * 1.15)
                rr = int(round(48.0 + (235.0 - 48.0) * (hot * hot)))
                rg = 255
                rb = int(round(162.0 + (245.0 - 162.0) * (hot * hot)))
                ra = int(round(intensity * 255.0))
                if ra > 2:
                    blend_px(buf, size, x, y, (rr, rg, rb, ra))

    write_png(ASSETS / "textures" / "misc" / "scope_holo_1x.png", size, size, buf)


def draw_circular_scope_base(
    inner_r: float,
    outer_r: float,
    outer_alpha: int,
    reticle_fn: Callable[[bytearray, int, float, float], None],
    out_name: str,
) -> None:
    size = 256
    buf = bytearray(size * size * 4)
    cx, cy = 127.5, 127.5
    bezel_alpha = 245

    for y in range(size):
        for x in range(size):
            dx = x - cx
            dy = y - cy
            r = math.hypot(dx, dy)
            if r < inner_r:
                # Center lens is 100% transparent (alpha=0); subtle vignette only on outermost 10px rim
                if r > inner_r - 10.0:
                    edge = (r - (inner_r - 10.0)) / 10.0
                    alpha = int(42 * (edge * edge))
                    set_px(buf, size, x, y, (6, 18, 14, alpha))
            elif r <= outer_r:
                # Machined dark alloy tube bezel + crisp inner ring highlight
                t = (r - inner_r) / max(1.0, outer_r - inner_r)
                if t < 0.16:
                    set_px(buf, size, x, y, (46, 54, 58, bezel_alpha))
                elif t > 0.84:
                    set_px(buf, size, x, y, (14, 16, 18, bezel_alpha))
                else:
                    set_px(buf, size, x, y, (24, 28, 32, bezel_alpha))
            elif r <= outer_r + 2.5:
                # Smooth anti-aliased transition from bezel to translucent outer mask
                blend_t = (r - outer_r) / 2.5
                aa = int(bezel_alpha + (outer_alpha - bezel_alpha) * blend_t)
                set_px(buf, size, x, y, (0, 0, 0, aa))
            else:
                set_px(buf, size, x, y, (0, 0, 0, outer_alpha))

    # Four subtle 12/3/6/9 o'clock turret alignment notches on bezel
    for y in range(size):
        for x in range(size):
            dx = abs(x - cx)
            dy = abs(y - cy)
            r = math.hypot(dx, dy)
            if inner_r + 2.0 <= r <= outer_r - 2.0 and (dx <= 1.2 or dy <= 1.2):
                set_px(buf, size, x, y, (58, 68, 72, bezel_alpha))

    # Machined 6 o'clock rail mount pedestal anchoring the scope ring to the rifle rail below
    mount_top = int(cy + outer_r - 6)
    for y in range(mount_top, size):
        t = (y - mount_top) / max(1.0, float(size - 1 - mount_top))
        half_w = 40.0 + 18.0 * t
        for x in range(size):
            dx = abs(x - cx)
            if dx <= half_w and math.hypot(x - cx, y - cy) >= outer_r - 5.0:
                is_bolt = abs(dx - (half_w - 10.0)) <= 3.5 and abs(t - 0.55) <= 0.20
                is_groove = dx <= 16.0 and y >= size - 4
                if is_groove:
                    set_px(buf, size, x, y, (10, 12, 15, bezel_alpha))
                elif is_bolt:
                    set_px(buf, size, x, y, (68, 76, 84, bezel_alpha))
                else:
                    shade = 34 if t < 0.25 else (18 if y >= size - 3 else 26)
                    set_px(buf, size, x, y, (shade, shade + 4, shade + 8, bezel_alpha))

    # Subtle exterior turret/fiber silhouettes so magnified eyepiece echoes 3D scope exterior
    is_acog = "acog" in out_name
    for y in range(size):
        for x in range(size):
            dx = x - cx
            dy = y - cy
            r = math.hypot(dx, dy)
            if r >= outer_r - 2.0 and r <= outer_r + 12.0:
                if is_acog and abs(dx) <= 14.0 and dy < 0.0:
                    if abs(dx) <= 6.0 and outer_r + 1.0 <= r <= outer_r + 7.5:
                        set_px(buf, size, x, y, (55, 255, 145, bezel_alpha))
                    else:
                        set_px(buf, size, x, y, (54, 66, 44, bezel_alpha))
                elif not is_acog and ((abs(dx) <= 15.0 and dy < 0.0) or (abs(dy) <= 13.0 and dx > 0.0)):
                    turret_col = (56, 62, 70, bezel_alpha) if r <= outer_r + 8.0 else (30, 34, 40, bezel_alpha)
                    set_px(buf, size, x, y, turret_col)

    reticle_fn(buf, size, cx, cy)
    write_png(ASSETS / "textures" / "misc" / out_name, size, size, buf)


def reticle_acog_4x(buf: bytearray, size: int, cx: float, cy: float) -> None:
    black_hair: Color = (10, 12, 14, 235)
    green_glow: Color = (55, 255, 142, 255)
    green_core: Color = (205, 255, 225, 255)
    green_halo: Color = (45, 255, 140, 80)
    inner_r = 97.0

    # Black BDC stadia & horizontal crosshairs
    for y in range(size):
        for x in range(size):
            dx = x - cx
            dy = y - cy
            if math.hypot(dx, dy) >= inner_r:
                continue
            # Lower vertical BDC post + horizontal range bars
            if abs(dx) <= 0.7 and 10.0 <= dy <= inner_r:
                blend_px(buf, size, x, y, black_hair)
            if abs(dx) <= 1.8 and 56.0 <= dy <= inner_r:
                blend_px(buf, size, x, y, black_hair)
            if abs(dy) <= 0.7 and 22.0 <= abs(dx) <= inner_r:
                blend_px(buf, size, x, y, black_hair)
            if abs(dy) <= 1.8 and 62.0 <= abs(dx) <= inner_r:
                blend_px(buf, size, x, y, black_hair)
            # Horizontal mil ticks
            if 22.0 <= abs(dx) <= 56.0 and abs(round(abs(dx) / 10.0) * 10.0 - abs(dx)) <= 0.6 and abs(dy) <= 3.0:
                blend_px(buf, size, x, y, black_hair)
            # BDC drop ticks at dy = 14, 24, 36, 48
            for tick_y, half_w in ((14.0, 4.0), (24.0, 5.5), (36.0, 7.0), (48.0, 8.5)):
                if abs(dy - tick_y) <= 0.65 and abs(dx) <= half_w:
                    blend_px(buf, size, x, y, black_hair)

    # Central illuminated green ACOG chevron '^'
    for y in range(int(cy - 6), int(cy + 12)):
        for x in range(int(cx - 12), int(cx + 13)):
            dx = abs(x - cx)
            dy = y - cy
            if 0.0 <= dy <= 8.0:
                chev_err = abs(dx - dy * 1.15)
                if chev_err <= 1.05:
                    blend_px(buf, size, x, y, green_core if dy <= 1.2 else green_glow)
                elif chev_err <= 2.3:
                    blend_px(buf, size, x, y, green_halo)


def reticle_sniper_8x(buf: bytearray, size: int, cx: float, cy: float) -> None:
    black_fine: Color = (8, 10, 12, 235)
    black_heavy: Color = (6, 8, 10, 250)
    dot_glow: Color = (65, 255, 165, 255)
    dot_core: Color = (225, 255, 240, 255)
    inner_r = 101.0

    for y in range(size):
        for x in range(size):
            dx = x - cx
            dy = y - cy
            r = math.hypot(dx, dy)
            if r >= inner_r:
                continue

            # Fine full-span crosshairs
            if (abs(dx) <= 0.55 and r >= 4.0) or (abs(dy) <= 0.55 and r >= 4.0):
                blend_px(buf, size, x, y, black_fine)
            # Heavy outer duplex bars
            if (abs(dx) <= 2.2 and abs(dy) >= 62.0) or (abs(dy) <= 2.2 and abs(dx) >= 62.0):
                blend_px(buf, size, x, y, black_heavy)

            # Mil-dot ticks every 12px along all 4 axes
            for k in range(1, 5):
                m = k * 12.0
                if abs(dy) <= 2.4 and abs(abs(dx) - m) <= 0.65:
                    blend_px(buf, size, x, y, black_heavy)
                if abs(dx) <= 2.4 and abs(abs(dy) - m) <= 0.65:
                    blend_px(buf, size, x, y, black_heavy)

            # Windage Christmas-tree holdover dots in lower hemisphere
            for row, step_y in ((1, 12.0), (2, 24.0), (3, 36.0)):
                if abs(dy - step_y) <= 0.9:
                    for col in range(1, row + 2):
                        if abs(abs(dx) - col * 8.0) <= 0.9:
                            blend_px(buf, size, x, y, black_heavy)

            # Subtle stadiametric rangefinder ladder in lower-left quadrant
            if -54.0 <= dx <= -24.0 and 24.0 <= dy <= 52.0:
                if abs(dy - 50.0) <= 0.6 or (abs(dx - (-54.0 + (dy - 24.0) * 0.9)) <= 0.7 and int(dx) % 6 == 0):
                    blend_px(buf, size, x, y, (45, 220, 130, 170))

            # Illuminated precision center micro-dot
            if r <= 1.7:
                blend_px(buf, size, x, y, dot_core if r <= 0.9 else dot_glow)


def main() -> None:
    generate_scope_holo_1x()
    draw_circular_scope_base(97.0, 116.0, 48, reticle_acog_4x, "scope_acog_4x.png")
    draw_circular_scope_base(101.0, 118.0, 115, reticle_sniper_8x, "scope_sniper_8x.png")
    print("Generated 256x256 tactical scope overlays.")


if __name__ == "__main__":
    main()
