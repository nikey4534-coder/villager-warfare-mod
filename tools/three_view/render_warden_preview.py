"""Exact GeckoLib 4.9.5 software verification renderer for Mechanized Warden (mechanized_warden).

Reuses GeoAsset / rasterize / sample_animation from render_mbt_preview.py to guarantee
exact OpenGL X-reflected GeckoLib transform parity and emissive _glowmask.png rendering.

Run from repo root:
    python tools/three_view/render_warden_preview.py
"""

from __future__ import annotations

import argparse
import json
import sys
from pathlib import Path

from PIL import ImageDraw

sys.path.insert(0, str(Path(__file__).resolve().parent))
import render_mbt_preview as r  # noqa: E402


def report_warden_bounds(label: str, verts, bones) -> None:
    xs = -verts[:, :, 0]  # back to Bedrock X (+left, -right)
    ys = verts[:, :, 1]
    zs = verts[:, :, 2]
    w = float(xs.max() - xs.min())
    h = float(ys.max() - ys.min())
    d = float(zs.max() - zs.min())
    print(
        f"[{label}] W={w:.2f}px ({w/16:.2f}b) H={h:.2f}px ({h/16:.2f}b) D={d:.2f}px ({d/16:.2f}b) "
        f"| X=[{xs.min():.1f},{xs.max():.1f}] Y=[{ys.min():.2f},{ys.max():.2f}] Z=[{zs.min():.1f},{zs.max():.1f}]"
    )
    for bname in ("left_leg", "right_leg", "left_hammer", "right_hand"):
        mask = [b == bname for b in bones]
        if any(mask):
            by = ys[mask]
            print(f"  {bname:14s}: Y_min={by.min():.2f}px  Y_max={by.max():.2f}px")


def main() -> None:
    parser = argparse.ArgumentParser()
    parser.add_argument("--out-dir", type=Path, default=r.ROOT / "three-view" / "mechanized_warden")
    args = parser.parse_args()
    out_dir: Path = args.out_dir
    out_dir.mkdir(parents=True, exist_ok=True)

    warden = r.GeoAsset(
        r.ASSETS / "geo/entity/mechanized_warden.geo.json",
        r.ASSETS / "textures/entity/mechanized_warden.png",
        r.ASSETS / "textures/entity/mechanized_warden_glowmask.png",
    )
    anims = json.loads((r.ASSETS / "animations/entity/mechanized_warden.animation.json").read_text(encoding="utf-8"))

    # Contract check: programmatic look bone must have ZERO keyframes in all animations
    for anim_name, ad in anims["animations"].items():
        if "head_yaw_pitch" in ad.get("bones", {}):
            raise RuntimeError(f"Forbidden keyframe on programmatic bone head_yaw_pitch in {anim_name}")

    pose_rest = {}
    pose_idle = r.sample_animation(anims, "animation.mechanized_warden.idle", 0.45)
    pose_slam_top = r.sample_animation(anims, "animation.mechanized_warden.hammer_slam", 0.42)
    pose_slam_hit = r.sample_animation(anims, "animation.mechanized_warden.hammer_slam", 0.64)
    pose_sonic = r.sample_animation(anims, "animation.mechanized_warden.sonic_charge", 1.60)
    pose_punch = r.sample_animation(anims, "animation.mechanized_warden.right_punch", 0.44)

    vr, nr, uvr, br = warden.build_triangles(pose_rest)
    vi, ni, uvi, bi = warden.build_triangles(pose_idle)
    vst, nst, uvst, _ = warden.build_triangles(pose_slam_top)
    vsh, nsh, uvsh, bsh = warden.build_triangles(pose_slam_hit)
    vsc, nsc, uvsc, _ = warden.build_triangles(pose_sonic)
    vp, np_, uvp, _ = warden.build_triangles(pose_punch)

    report_warden_bounds("REST POSE", vr, br)
    report_warden_bounds("IDLE POSE t=0.45s", vi, bi)
    report_warden_bounds("HAMMER SLAM HIT t=0.64s", vsh, bsh)

    # 1. Four-view orthographic turnaround sheet (Idle stance)
    pw, ph = 520, 440
    ortho_panels = [
        ("FRONT (-Z)", r.rasterize([(warden, vi, ni, uvi)], pw, ph, (0, 34, -260), (0, 34, 0), ortho_half_h=42, draw_ground_y0=True)),
        ("LEFT SIDE (+X T-HAMMER)", r.rasterize([(warden, vi, ni, uvi)], pw, ph, (-260, 34, 0), (0, 34, 0), ortho_half_h=42, draw_ground_y0=True)),
        ("RIGHT SIDE (-X GAUNTLET)", r.rasterize([(warden, vi, ni, uvi)], pw, ph, (260, 34, 0), (0, 34, 0), ortho_half_h=42, draw_ground_y0=True)),
        ("BACK (+Z BCI PACK)", r.rasterize([(warden, vi, ni, uvi)], pw, ph, (0, 34, 260), (0, 34, 0), ortho_half_h=42, draw_ground_y0=True)),
    ]
    r.compose_sheet("Mechanized Warden — Orthographic 4-View (Idle Combat Stance)", ortho_panels, cols=2).save(out_dir / "warden_ortho_sheet.png")

    # 2. Hero 3/4 perspective views + action poses
    # Note GL coords: x_g = -x_b, so camera at (+X_g, +Y, -Z) looks from character's front-right!
    hw, hh = 640, 480
    hero_panels = [
        ("3/4 FRONT-RIGHT (HERO)", r.rasterize([(warden, vi, ni, uvi)], hw, hh, (92, 42, -148), (0, 31, 0), fov_deg=34)),
        ("3/4 REAR-LEFT (BCI PACK + T-HAMMER)", r.rasterize([(warden, vi, ni, uvi)], hw, hh, (-105, 48, 138), (0, 33, 2), fov_deg=34)),
        ("HAMMER SLAM IMPACT (t=0.64s)", r.rasterize([(warden, vsh, nsh, uvsh)], hw, hh, (-96, 40, -145), (4, 28, -8), fov_deg=34)),
        ("CHEST SONIC CHARGE (t=1.60s)", r.rasterize([(warden, vsc, nsc, uvsc)], hw, hh, (86, 40, -148), (0, 32, 0), fov_deg=34)),
    ]
    r.compose_sheet("Mechanized Warden — 3/4 Hero & Action Poses (GeckoLib 4.9.5 Exact)", hero_panels, cols=2).save(out_dir / "warden_hero_sheet.png")

    # 3. Standalone large hero 3/4 renders (front-right & front-left showing T-hammer prominently)
    r.rasterize([(warden, vi, ni, uvi)], 860, 740, (82, 40, -142), (0, 32, 0), fov_deg=33).save(out_dir / "warden_hero_front_right.png")
    r.rasterize([(warden, vi, ni, uvi)], 860, 740, (-96, 40, -142), (0, 32, 0), fov_deg=33).save(out_dir / "warden_hero_front_left.png")

    # 4. Detail close-up sheet (BCI head/chest, T-hammer, Right gauntlet, Dorsal BCI pack)
    cw, ch = 560, 420
    closeup_panels = [
        ("BCI CRANIAL CLAMP + CAGED SOUL CORE", r.rasterize([(warden, vi, ni, uvi)], cw, ch, (36, 48, -76), (0, 44, -4), fov_deg=34)),
        ("LEFT FUSED T-WARHAMMER", r.rasterize([(warden, vi, ni, uvi)], cw, ch, (-82, 26, -68), (-19, 20, -2), fov_deg=35)),
        ("RIGHT HYDRAULIC SIEGE GAUNTLET", r.rasterize([(warden, vi, ni, uvi)], cw, ch, (82, 28, -68), (19, 25, -2), fov_deg=34)),
        ("DORSAL BCI NEURAL RELAY BACKPACK", r.rasterize([(warden, vi, ni, uvi)], cw, ch, (-44, 44, 86), (0, 38, 10), fov_deg=34)),
    ]
    r.compose_sheet("Mechanized Warden — Sub-Voxel Detail Close-Ups", closeup_panels, cols=2).save(out_dir / "warden_closeup_sheet.png")

    # 5. Scale lineup against heavy_mech, main_battle_tank, and bastion_mech
    heavy = r.GeoAsset(
        r.ASSETS / "geo/entity/heavy_mech.geo.json",
        r.ASSETS / "textures/entity/heavy_mech.png",
        r.ASSETS / "textures/entity/heavy_mech_glowmask.png",
    )
    bastion = r.GeoAsset(
        r.ASSETS / "geo/entity/bastion_mech.geo.json",
        r.ASSETS / "textures/entity/bastion_mech.png",
        r.ASSETS / "textures/entity/bastion_mech_glowmask.png",
    )
    mbt = r.GeoAsset(
        r.ASSETS / "geo/entity/main_battle_tank.geo.json",
        r.ASSETS / "textures/entity/main_battle_tank.png",
        r.ASSETS / "textures/entity/main_battle_tank_glowmask.png",
    )
    mbt_anims = json.loads((r.ASSETS / "animations/entity/main_battle_tank.animation.json").read_text(encoding="utf-8"))
    pose_mbt = r.sample_animation(mbt_anims, "animation.main_battle_tank.idle", 0.0)

    vh, nh, uvh, _ = heavy.build_triangles(x_shift_gl=175.0)
    vw, nw, uvw, _ = warden.build_triangles(pose_idle, x_shift_gl=92.0)
    vm, nm, uvm, _ = mbt.build_triangles(pose_mbt, x_shift_gl=-26.0)
    vb, nb, uvb, _ = bastion.build_triangles(x_shift_gl=-156.0)
    lineup = r.rasterize(
        [(heavy, vh, nh, uvh), (warden, vw, nw, uvw), (mbt, vm, nm, uvm), (bastion, vb, nb, uvb)],
        1360, 480, (8, 46, -560), (8, 44, 0), ortho_half_h=78, draw_ground_y0=True,
    )
    draw = ImageDraw.Draw(lineup)
    draw.text(
        (16, 12),
        "Scale Lineup (Front Ortho): heavy_mech (3.1b) | Mechanized Warden (3.72b / 4.25b ant) | MBT Tank (4.40b) | bastion_mech (5.27b)",
        fill=r.INK,
        font=r.load_font(16, bold=True),
    )
    lineup.save(out_dir / "warden_scale_lineup.png")
    print(f"Rendered Mechanized Warden verification sheets to {out_dir}")


if __name__ == "__main__":
    main()
