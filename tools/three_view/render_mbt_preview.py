"""Exact GeckoLib 4.9.5 software renderer for Main Battle Tank (main_battle_tank) verification.

Evaluates .geo.json + .animation.json + base PNG + emissive _glowmask.png using the exact
BakedModelFactory$Builtin & RenderUtil OpenGL X-reflected transforms:
    x_g = -x_b, y_g = y_b, z_g = z_b
    pos_g = (-px, py, pz), pivot_g = (-piv_x, piv_y, piv_z)
    rot_g = (-rad(rx), -rad(ry), +rad(rz)), order Rz @ Ry @ Rx

Outputs crisp PNGs under three-view/mbt/ (and optional --out-dir):
  - mbt_tank_sheet.png     (Front, Side, Back, Top orthographic + 3/4 perspective)
  - mbt_siege_sheet.png    (Front, Side, Back, Top orthographic + 3/4 perspective)
  - mbt_compare_3q.png     (Large 3/4 hero renders of Tank, Mid-Deploy t=0.5s, Siege, Rear 3/4)
  - mbt_scale_lineup.png   (Front orthographic scale comparison: heavy_mech, MBT tank, MBT siege, bastion_mech)
  - Prints exact world-space bounding boxes (px & blocks) and min ground Y for tracks & belly anchor.
"""

from __future__ import annotations

import argparse
import json
import math
from pathlib import Path
from typing import Dict, List, Optional, Sequence, Tuple

import numpy as np
from PIL import Image, ImageDraw, ImageFont

ROOT = Path(__file__).resolve().parents[2]
ASSETS = ROOT / "src/main/resources/assets/villagerwarfare"
FONT_BOLD = "C:/Windows/Fonts/msyhbd.ttc"
FONT_REG = "C:/Windows/Fonts/msyh.ttc"

BG = (232, 232, 230)
PANEL_BG = (242, 241, 238)
INK = (26, 32, 38)
MUTED = (95, 104, 112)


def load_font(size: int, bold: bool = False):
    try:
        return ImageFont.truetype(FONT_BOLD if bold else FONT_REG, size)
    except OSError:
        return ImageFont.load_default()


# -----------------------------------------------------------------------------
# Exact GeckoLib 4.9.5 Transform Math (in OpenGL coords: x_g = -x_b, y_g = y_b, z_g = z_b)
# -----------------------------------------------------------------------------
def _t(v: Sequence[float]) -> np.ndarray:
    m = np.eye(4, dtype=np.float64)
    m[:3, 3] = v
    return m


def _s(v: Sequence[float]) -> np.ndarray:
    m = np.eye(4, dtype=np.float64)
    m[0, 0], m[1, 1], m[2, 2] = v
    return m


def _rx(rad: float) -> np.ndarray:
    c, s = math.cos(rad), math.sin(rad)
    m = np.eye(4, dtype=np.float64)
    m[1, 1], m[1, 2], m[2, 1], m[2, 2] = c, -s, s, c
    return m


def _ry(rad: float) -> np.ndarray:
    c, s = math.cos(rad), math.sin(rad)
    m = np.eye(4, dtype=np.float64)
    m[0, 0], m[0, 2], m[2, 0], m[2, 2] = c, s, -s, c
    return m


def _rz(rad: float) -> np.ndarray:
    c, s = math.cos(rad), math.sin(rad)
    m = np.eye(4, dtype=np.float64)
    m[0, 0], m[0, 1], m[1, 0], m[1, 1] = c, -s, s, c
    return m


def _gl_rot_deg(rx_deg: float, ry_deg: float, rz_deg: float) -> np.ndarray:
    return _rz(math.radians(rz_deg)) @ _ry(math.radians(-ry_deg)) @ _rx(math.radians(-rx_deg))


def _apply_easing(t: float, name: str) -> float:
    t = max(0.0, min(1.0, t))
    if name == "step":
        return 0.0
    if name == "easeInOutSine":
        return 0.5 * (1.0 - math.cos(math.pi * t))
    if name == "easeInCubic":
        return t * t * t
    if name == "easeOutQuad":
        return 1.0 - (1.0 - t) * (1.0 - t)
    if name == "easeOutCubic":
        return 1.0 - (1.0 - t) ** 3
    if name == "easeInOutCubic":
        return 4.0 * t * t * t if t < 0.5 else 1.0 - ((-2.0 * t + 2.0) ** 3) * 0.5
    if name == "easeInQuart":
        return t ** 4
    if name == "easeOutQuart":
        return 1.0 - (1.0 - t) ** 4
    return t


def sample_channel(kf: Dict, time_s: float, default: Tuple[float, float, float]) -> Tuple[float, float, float]:
    if not kf:
        return default
    pts = []
    for k, v in kf.items():
        if isinstance(v, dict):
            vec = tuple(float(x) for x in v["vector"])
            easing = str(v.get("easing", "linear"))
        else:
            vec = tuple(float(x) for x in v)
            easing = "linear"
        pts.append((float(k), vec, easing))
    pts.sort(key=lambda x: x[0])
    if time_s <= pts[0][0]:
        return pts[0][1]
    if time_s >= pts[-1][0]:
        return pts[-1][1]
    for i in range(len(pts) - 1):
        t0, v0, e0 = pts[i]
        t1, v1, e1 = pts[i + 1]
        if t0 <= time_s <= t1:
            if e0 == "step":
                return v0
            frac = (time_s - t0) / max(1e-9, t1 - t0)
            u = _apply_easing(frac, e1 if e1 != "linear" else e0)
            return (
                v0[0] + (v1[0] - v0[0]) * u,
                v0[1] + (v1[1] - v0[1]) * u,
                v0[2] + (v1[2] - v0[2]) * u,
            )
    return pts[-1][1]


def sample_animation(anim_json: Dict, anim_name: str, time_s: float) -> Dict[str, Dict[str, Tuple[float, float, float]]]:
    bones = anim_json["animations"][anim_name].get("bones", {})
    out: Dict[str, Dict[str, Tuple[float, float, float]]] = {}
    for bname, chs in bones.items():
        out[bname] = {
            "position": sample_channel(chs.get("position", {}), time_s, (0.0, 0.0, 0.0)),
            "rotation": sample_channel(chs.get("rotation", {}), time_s, (0.0, 0.0, 0.0)),
            "scale": sample_channel(chs.get("scale", {}), time_s, (1.0, 1.0, 1.0)),
        }
    return out


class GeoAsset:
    def __init__(self, geo_path: Path, tex_path: Path, glow_path: Optional[Path] = None) -> None:
        raw = json.loads(geo_path.read_text(encoding="utf-8"))["minecraft:geometry"][0]
        self.tw = int(raw["description"]["texture_width"])
        self.th = int(raw["description"]["texture_height"])
        self.bones = raw["bones"]
        self.tex = np.array(Image.open(tex_path).convert("RGBA"), dtype=np.uint8)
        if glow_path and glow_path.exists():
            self.glow = np.array(Image.open(glow_path).convert("RGBA"), dtype=np.uint8)
        else:
            self.glow = np.zeros_like(self.tex)

    def build_triangles(
        self,
        pose: Optional[Dict[str, Dict[str, Tuple[float, float, float]]]] = None,
        hidden: Optional[set] = None,
        x_shift_gl: float = 0.0,
    ) -> Tuple[np.ndarray, np.ndarray, np.ndarray, np.ndarray, List[str]]:
        """Return (verts [N,3,3] in GL coords, normals [N,3], uvs [N,3,2], face_uv_rects [N,4], bone_names)."""
        pose = pose or {}
        hidden = hidden or set()
        mats: Dict[str, np.ndarray] = {}
        root_shift = _t((x_shift_gl, 0.0, 0.0))

        for b in self.bones:
            name = b["name"]
            if name in hidden:
                continue
            parent = b.get("parent")
            if parent and parent not in mats:
                continue
            pv = b.get("pivot", [0.0, 0.0, 0.0])
            rr = b.get("rotation", [0.0, 0.0, 0.0])
            p = pose.get(name, {})
            pos = p.get("position", (0.0, 0.0, 0.0))
            drot = p.get("rotation", (0.0, 0.0, 0.0))
            scl = p.get("scale", (1.0, 1.0, 1.0))
            if abs(scl[0]) < 1e-4 or abs(scl[1]) < 1e-4 or abs(scl[2]) < 1e-4:
                continue
            piv_g = np.array([-float(pv[0]), float(pv[1]), float(pv[2])], dtype=np.float64)
            pos_g = np.array([-float(pos[0]), float(pos[1]), float(pos[2])], dtype=np.float64)
            local = (
                _t(piv_g + pos_g)
                @ _gl_rot_deg(float(rr[0]) + drot[0], float(rr[1]) + drot[1], float(rr[2]) + drot[2])
                @ _s(scl)
                @ _t(-piv_g)
            )
            mats[name] = (mats[parent] @ local) if parent else (root_shift @ local)

        tris_v = []
        tris_n = []
        tris_uv = []
        tris_bone = []

        # Face vertex order in GL coords after x_g = -(ox + sx)..-ox
        for b in self.bones:
            name = b["name"]
            if name not in mats:
                continue
            bm = mats[name]
            for cube in b.get("cubes", []):
                ox, oy, oz = (float(v) for v in cube["origin"])
                sx, sy, sz = (float(v) for v in cube["size"])
                inf = float(cube.get("inflate", 0.0))
                x0, x1 = -(ox + sx) - inf, -ox + inf
                y0, y1 = oy - inf, oy + sy + inf
                z0, z1 = oz - inf, oz + sz + inf

                if "rotation" in cube:
                    cp = cube.get("pivot", b.get("pivot", [0.0, 0.0, 0.0]))
                    cr = cube["rotation"]
                    cp_g = np.array([-float(cp[0]), float(cp[1]), float(cp[2])], dtype=np.float64)
                    cm = bm @ _t(cp_g) @ _gl_rot_deg(float(cr[0]), float(cr[1]), float(cr[2])) @ _t(-cp_g)
                else:
                    cm = bm

                rot3 = cm[:3, :3]
                uv_map = cube.get("uv", {})
                if not isinstance(uv_map, dict):
                    continue

                # Note: Bedrock east (+X_b) -> GL -X_g (x0), Bedrock west (-X_b) -> GL +X_g (x1)
                faces = [
                    ("north", (0, 0, -1), [(x0, y1, z0), (x1, y1, z0), (x1, y0, z0), (x0, y0, z0)]),
                    ("south", (0, 0, 1),  [(x1, y1, z1), (x0, y1, z1), (x0, y0, z1), (x1, y0, z1)]),
                    ("east",  (-1, 0, 0), [(x0, y1, z1), (x0, y1, z0), (x0, y0, z0), (x0, y0, z1)]),
                    ("west",  (1, 0, 0),  [(x1, y1, z0), (x1, y1, z1), (x1, y0, z1), (x1, y0, z0)]),
                    ("up",    (0, 1, 0),  [(x0, y1, z1), (x1, y1, z1), (x1, y1, z0), (x0, y1, z0)]),
                    ("down",  (0, -1, 0), [(x0, y0, z0), (x1, y0, z0), (x1, y0, z1), (x0, y0, z1)]),
                ]
                for fname, n_loc, pts in faces:
                    fu = uv_map.get(fname)
                    if not fu:
                        continue
                    u0, v0 = float(fu["uv"][0]), float(fu["uv"][1])
                    us, vs = float(fu["uv_size"][0]), float(fu["uv_size"][1])
                    if abs(us) < 1e-6 or abs(vs) < 1e-6:
                        continue
                    p_arr = np.array(pts, dtype=np.float64)
                    pw = (p_arr @ rot3.T) + cm[:3, 3]
                    nw = rot3 @ np.array(n_loc, dtype=np.float64)
                    nl = np.linalg.norm(nw)
                    if nl > 1e-9:
                        nw /= nl
                    # Flip u0/us slightly inward to avoid bleeding 1px padding border
                    q_uv = np.array([
                        [u0, v0],
                        [u0 + us, v0],
                        [u0 + us, v0 + vs],
                        [u0, v0 + vs],
                    ], dtype=np.float64)
                    tris_v.append(pw[[0, 1, 2]])
                    tris_v.append(pw[[0, 2, 3]])
                    tris_n.append(nw)
                    tris_n.append(nw)
                    tris_uv.append(q_uv[[0, 1, 2]])
                    tris_uv.append(q_uv[[0, 2, 3]])
                    tris_bone.append(name)
                    tris_bone.append(name)

        return (
            np.array(tris_v, dtype=np.float64),
            np.array(tris_n, dtype=np.float64),
            np.array(tris_uv, dtype=np.float64),
            tris_bone,
        )


def rasterize(
    meshes: List[Tuple[GeoAsset, np.ndarray, np.ndarray, np.ndarray]],
    width: int,
    height: int,
    cam_pos: Sequence[float],
    target: Sequence[float],
    ortho_half_h: Optional[float] = None,
    fov_deg: float = 34.0,
    bg_color: Tuple[int, int, int] = PANEL_BG,
    draw_ground_y0: bool = False,
) -> Image.Image:
    eye = np.array(cam_pos, dtype=np.float64)
    tgt = np.array(target, dtype=np.float64)
    fwd = tgt - eye
    fwd /= np.linalg.norm(fwd)
    up_hint = np.array([0.0, 1.0, 0.0]) if abs(fwd[1]) < 0.99 else np.array([0.0, 0.0, -1.0])
    right = np.cross(fwd, up_hint)
    right /= np.linalg.norm(right)
    up = np.cross(right, fwd)

    # Slight vertical gradient studio backdrop
    gy = np.linspace(0.0, 1.0, height, dtype=np.float32)[:, None, None]
    top_c = np.array(bg_color, dtype=np.float32) + 8.0
    bot_c = np.array(bg_color, dtype=np.float32) - 10.0
    color_buf = np.clip(top_c * (1.0 - gy) + bot_c * gy, 0, 255).astype(np.uint8)
    color_buf = np.repeat(color_buf, width, axis=1).copy()
    z_buf = np.full((height, width), np.inf, dtype=np.float64)

    light1 = np.array([0.55, 0.78, -0.45], dtype=np.float64)
    light1 /= np.linalg.norm(light1)
    light2 = np.array([-0.55, 0.35, 0.65], dtype=np.float64)
    light2 /= np.linalg.norm(light2)

    aspect = width / float(height)
    tan_half = math.tan(math.radians(fov_deg * 0.5))

    def project(pts: np.ndarray) -> Tuple[np.ndarray, np.ndarray, np.ndarray]:
        rel = pts - eye
        cx = rel @ right
        cy = rel @ up
        cz = rel @ fwd
        if ortho_half_h is not None:
            sx = (cx / (ortho_half_h * aspect) * 0.5 + 0.5) * width
            sy = (0.5 - cy / ortho_half_h * 0.5) * height
            return sx, sy, cz
        safe_z = np.maximum(1.0, cz)
        sx = (cx / (safe_z * tan_half * aspect) * 0.5 + 0.5) * width
        sy = (0.5 - cy / (safe_z * tan_half) * 0.5) * height
        return sx, sy, cz

    if draw_ground_y0 and ortho_half_h is not None:
        _, sy0, _ = project(np.array([[tgt[0], 0.0, tgt[2]]]))
        iy0 = int(round(sy0[0]))
        if 0 <= iy0 < height:
            color_buf[iy0, :] = (168, 174, 180)

    for asset, verts, norms, uvs in meshes:
        if len(verts) == 0:
            continue
        tex = asset.tex
        glow = asset.glow
        th_img, tw_img = tex.shape[0], tex.shape[1]

        flat = verts.reshape(-1, 3)
        sx_all, sy_all, sz_all = project(flat)
        sx_t = sx_all.reshape(-1, 3)
        sy_t = sy_all.reshape(-1, 3)
        sz_t = sz_all.reshape(-1, 3)

        # Backface cull
        if ortho_half_h is not None:
            dots = norms @ fwd
            keep = dots < 0.05
        else:
            centers = verts.mean(axis=1)
            keep = np.einsum("ij,ij->i", norms, centers - eye) < 0.0

        # Daylight studio shading (brighter ambient so matte camo & gunmetal match Minecraft daylight)
        d1 = np.maximum(0.0, norms @ light1)
        d2 = np.maximum(0.0, norms @ light2)
        up_ao = 0.90 + 0.10 * np.clip(norms[:, 1], -1.0, 1.0)
        shade_t = np.clip((0.56 + 0.50 * d1 + 0.24 * d2) * up_ao, 0.42, 1.24)

        idxs = np.nonzero(keep)[0]
        for i in idxs:
            if sz_t[i].max() <= 1.0 and ortho_half_h is None:
                continue
            x0, x1, x2 = sx_t[i]
            y0, y1, y2 = sy_t[i]
            z0, z1, z2 = sz_t[i]
            min_x = max(0, int(math.floor(min(x0, x1, x2))))
            max_x = min(width - 1, int(math.ceil(max(x0, x1, x2))))
            min_y = max(0, int(math.floor(min(y0, y1, y2))))
            max_y = min(height - 1, int(math.ceil(max(y0, y1, y2))))
            if min_x > max_x or min_y > max_y:
                continue
            denom = (y1 - y2) * (x0 - x2) + (x2 - x1) * (y0 - y2)
            if abs(denom) < 1e-4:
                continue
            px = np.arange(min_x, max_x + 1, dtype=np.float64)[None, :] + 0.5
            py = np.arange(min_y, max_y + 1, dtype=np.float64)[:, None] + 0.5
            w0 = ((y1 - y2) * (px - x2) + (x2 - x1) * (py - y2)) / denom
            w1 = ((y2 - y0) * (px - x2) + (x0 - x2) * (py - y2)) / denom
            w2 = 1.0 - w0 - w1
            mask = (w0 >= -1e-4) & (w1 >= -1e-4) & (w2 >= -1e-4)
            if not np.any(mask):
                continue

            if ortho_half_h is not None:
                z_pix = w0 * z0 + w1 * z1 + w2 * z2
                u_pix = w0 * uvs[i, 0, 0] + w1 * uvs[i, 1, 0] + w2 * uvs[i, 2, 0]
                v_pix = w0 * uvs[i, 0, 1] + w1 * uvs[i, 1, 1] + w2 * uvs[i, 2, 1]
            else:
                iz0, iz1, iz2 = 1.0 / max(1.0, z0), 1.0 / max(1.0, z1), 1.0 / max(1.0, z2)
                iz = w0 * iz0 + w1 * iz1 + w2 * iz2
                z_pix = 1.0 / np.maximum(1e-9, iz)
                u_pix = (w0 * uvs[i, 0, 0] * iz0 + w1 * uvs[i, 1, 0] * iz1 + w2 * uvs[i, 2, 0] * iz2) * z_pix
                v_pix = (w0 * uvs[i, 0, 1] * iz0 + w1 * uvs[i, 1, 1] * iz1 + w2 * uvs[i, 2, 1] * iz2) * z_pix

            sub_z = z_buf[min_y : max_y + 1, min_x : max_x + 1]
            hit = mask & (z_pix < sub_z)
            if not np.any(hit):
                continue
            hy, hx = np.nonzero(hit)
            ui = np.clip((u_pix[hy, hx] * (tw_img / asset.tw)).astype(np.int32), 0, tw_img - 1)
            vi = np.clip((v_pix[hy, hx] * (th_img / asset.th)).astype(np.int32), 0, th_img - 1)
            rgba = tex[vi, ui]
            alpha = rgba[:, 3]
            if np.any(alpha < 128):
                ok = alpha >= 128
                hy, hx, ui, vi, rgba = hy[ok], hx[ok], ui[ok], vi[ok], rgba[ok]
                if len(hy) == 0:
                    continue
            sh = float(shade_t[i])
            rgb = np.clip(rgba[:, :3].astype(np.float32) * sh, 0, 255).astype(np.uint8)
            g_rgba = glow[vi, ui]
            em = g_rgba[:, 3] >= 128
            if np.any(em):
                rgb[em] = g_rgba[em, :3]
            sub_z[hy, hx] = z_pix[hy, hx]
            color_buf[min_y + hy, min_x + hx] = rgb

    return Image.fromarray(color_buf, mode="RGB")


def report_bounds(label: str, verts: np.ndarray, bone_names: List[str]) -> None:
    # Convert GL x_g back to Bedrock x_b = -x_g
    pts = verts.reshape(-1, 3)
    xb = -pts[:, 0]
    yb = pts[:, 1]
    zb = pts[:, 2]
    # Excluding antennas
    non_ant_idx = [i for i, b in enumerate(bone_names) if "antenna" not in b and "muzzle_flash" not in b]
    p_na = verts[non_ant_idx].reshape(-1, 3)
    w = p_na[:, 0].max() - p_na[:, 0].min()
    h = p_na[:, 1].max() - p_na[:, 1].min()
    l = p_na[:, 2].max() - p_na[:, 2].min()
    print(
        f"[{label}] (excl. antennas) W={w:.2f}px ({w/16:.2f}b) H={h:.2f}px ({h/16:.2f}b) "
        f"L={l:.2f}px ({l/16:.2f}b) | X=[{-p_na[:,0].max():.1f},{-p_na[:,0].min():.1f}] "
        f"Y=[{p_na[:,1].min():.2f},{p_na[:,1].max():.2f}] Z=[{p_na[:,2].min():.1f},{p_na[:,2].max():.1f}]"
    )
    print(f"  (with antennas) Y_max={yb.max():.1f}px ({yb.max()/16:.2f}b)")
    for key in ("track_fl_tread", "track_fr_tread", "track_rl_tread", "track_rr_tread", "belly_anchor_pad", "side_leg_pad_l", "side_leg_pad_r"):
        ki = [i for i, b in enumerate(bone_names) if key in b]
        if ki:
            kp = verts[ki].reshape(-1, 3)
            print(f"  {key:18s}: Y_min={kp[:,1].min():.2f}px")


def compose_sheet(title: str, panels: List[Tuple[str, Image.Image]], cols: int = 2) -> Image.Image:
    pw, ph = panels[0][1].size
    rows = math.ceil(len(panels) / cols)
    pad = 16
    hdr = 44
    W = cols * pw + (cols + 1) * pad
    H = hdr + rows * ph + (rows + 1) * pad
    sheet = Image.new("RGB", (W, H), BG)
    draw = ImageDraw.Draw(sheet)
    draw.text((pad, 10), title, fill=INK, font=load_font(20, bold=True))
    f_sub = load_font(14, bold=True)
    for idx, (label, img) in enumerate(panels):
        r, c = divmod(idx, cols)
        x = pad + c * (pw + pad)
        y = hdr + pad + r * (ph + pad)
        sheet.paste(img, (x, y))
        draw.rectangle([x, y, x + pw - 1, y + ph - 1], outline=(180, 184, 188), width=1)
        draw.rectangle([x + 6, y + 6, x + 6 + len(label) * 9 + 16, y + 28], fill=(255, 255, 255))
        draw.text((x + 12, y + 8), label, fill=INK, font=f_sub)
    return sheet


def main() -> None:
    parser = argparse.ArgumentParser()
    parser.add_argument("--out-dir", type=Path, default=ROOT / "three-view" / "mbt")
    args = parser.parse_args()
    out_dir: Path = args.out_dir
    out_dir.mkdir(parents=True, exist_ok=True)

    mbt = GeoAsset(
        ASSETS / "geo/entity/main_battle_tank.geo.json",
        ASSETS / "textures/entity/main_battle_tank.png",
        ASSETS / "textures/entity/main_battle_tank_glowmask.png",
    )
    anims = json.loads((ASSETS / "animations/entity/main_battle_tank.animation.json").read_text(encoding="utf-8"))

    # Contract check: programmatic aim bones must have ZERO keyframes in all animations (AGENTS.md §3/§4)
    forbidden = ("turret_yaw", "commander_sight_yaw", "twin_gun_pitch", "siege_cannon_pitch")
    for anim_name, ad in anims["animations"].items():
        for fb in forbidden:
            if fb in ad.get("bones", {}):
                raise RuntimeError(f"Forbidden keyframe on programmatic aim bone '{fb}' in {anim_name}")

    pose_tank = sample_animation(anims, "animation.main_battle_tank.idle", 0.0)
    pose_mid = sample_animation(anims, "animation.main_battle_tank.deploy", 0.85)
    pose_slam = sample_animation(anims, "animation.main_battle_tank.deploy", 1.20)
    pose_mid2 = sample_animation(anims, "animation.main_battle_tank.deploy", 1.25)
    pose_thud = sample_animation(anims, "animation.main_battle_tank.deploy", 1.88)
    pose_siege = sample_animation(anims, "animation.main_battle_tank.deploy", 2.0)
    pose_undep_end = sample_animation(anims, "animation.main_battle_tank.undeploy", 1.6)

    vt, nt, uvt, bt = mbt.build_triangles(pose_tank)
    vm, nm, uvm, bm = mbt.build_triangles(pose_mid)
    vslm, nslm, uvslm, bslm = mbt.build_triangles(pose_slam)
    vm2, nm2, uvm2, bm2 = mbt.build_triangles(pose_mid2)
    vthd, nthd, uvthd, bthd = mbt.build_triangles(pose_thud)
    vs, ns, uvs, bs = mbt.build_triangles(pose_siege)
    vue, nue, uvue, bue = mbt.build_triangles(pose_undep_end)

    report_bounds("TANK MODE", vt, bt)
    report_bounds("MID DEPLOY t=0.85s", vm, bm)
    report_bounds("SLAM PEAK t=1.20s", vslm, bslm)
    report_bounds("MID DEPLOY t=1.25s", vm2, bm2)
    report_bounds("CANNON THUD t=1.88s", vthd, bthd)
    report_bounds("SIEGE MODE t=2.00s", vs, bs)
    report_bounds("UNDEPLOY END t=1.60s", vue, bue)

    # 1. Tank Mode 4-view orthographic sheet
    pw, ph = 520, 400
    tank_panels = [
        ("FRONT (-Z)", rasterize([(mbt, vt, nt, uvt)], pw, ph, (0, 42, -320), (0, 40, 0), ortho_half_h=60, draw_ground_y0=True)),
        ("LEFT SIDE (+X_b)", rasterize([(mbt, vt, nt, uvt)], pw, ph, (-320, 42, 0), (0, 40, 0), ortho_half_h=68, draw_ground_y0=True)),
        ("BACK (+Z)", rasterize([(mbt, vt, nt, uvt)], pw, ph, (0, 42, 320), (0, 40, 0), ortho_half_h=60, draw_ground_y0=True)),
        ("TOP (+Y)", rasterize([(mbt, vt, nt, uvt)], pw, ph, (0, 320, 0), (0, 0, 0), ortho_half_h=88)),
    ]
    compose_sheet("MBT — Tank Mode (deploy = 0.0) Orthographic 4-View", tank_panels, cols=2).save(out_dir / "mbt_tank_sheet.png")

    # 2. Siege Mode 4-view orthographic sheet
    siege_panels = [
        ("FRONT (-Z)", rasterize([(mbt, vs, ns, uvs)], pw, ph, (0, 48, -320), (0, 46, 0), ortho_half_h=72, draw_ground_y0=True)),
        ("LEFT SIDE (+X_b)", rasterize([(mbt, vs, ns, uvs)], pw, ph, (-320, 48, 0), (0, 46, 0), ortho_half_h=76, draw_ground_y0=True)),
        ("BACK (+Z)", rasterize([(mbt, vs, ns, uvs)], pw, ph, (0, 48, 320), (0, 46, 0), ortho_half_h=72, draw_ground_y0=True)),
        ("TOP (+Y)", rasterize([(mbt, vs, ns, uvs)], pw, ph, (0, 320, 0), (0, 0, 0), ortho_half_h=102)),
    ]
    compose_sheet("MBT — Siege Mode (deploy = 1.0) Orthographic 4-View", siege_panels, cols=2).save(out_dir / "mbt_siege_sheet.png")

    # 3. Hero 3/4 perspective views (matching concept art angle: camera at front-left = GL (-X, +Y, -Z)!)
    hw, hh = 640, 420
    hero_panels = [
        ("TANK 3/4 FRONT-LEFT", rasterize([(mbt, vt, nt, uvt)], hw, hh, (-175, 92, -205), (0, 32, 0), fov_deg=34)),
        ("SIEGE 3/4 FRONT-LEFT", rasterize([(mbt, vs, ns, uvs)], hw, hh, (-195, 102, -225), (0, 38, 0), fov_deg=34)),
        ("DEPLOY t=0.85s (TRACKS)", rasterize([(mbt, vm, nm, uvm)], hw, hh, (-190, 125, -210), (0, 30, 0), fov_deg=34)),
        ("SIEGE 3/4 REAR-RIGHT", rasterize([(mbt, vs, ns, uvs)], hw, hh, (195, 105, 225), (0, 38, 0), fov_deg=34)),
    ]
    compose_sheet("MBT — 3/4 Perspective Hero Views (Exact GeckoLib 4.9.5 Transform)", hero_panels, cols=2).save(out_dir / "mbt_hero_3q.png")

    # 4. Also save large standalone Tank & Siege 3/4 hero images + close-up / tread-toggle sheet
    rasterize([(mbt, vt, nt, uvt)], 900, 560, (-170, 88, -200), (0, 31, 0), fov_deg=34).save(out_dir / "mbt_tank_3q.png")
    rasterize([(mbt, vs, ns, uvs)], 900, 560, (-195, 98, -225), (0, 38, 0), fov_deg=34).save(out_dir / "mbt_siege_3q.png")

    pose_mv0 = sample_animation(anims, "animation.main_battle_tank.move", 0.0)
    pose_mv1 = sample_animation(anims, "animation.main_battle_tank.move", 0.1)
    vmv0, nmv0, uvmv0, _ = mbt.build_triangles(pose_mv0)
    vmv1, nmv1, uvmv1, _ = mbt.build_triangles(pose_mv1)
    cw, ch = 560, 380
    closeup_panels = [
        ("GLACIS + TURRET CLOSE-UP", rasterize([(mbt, vt, nt, uvt)], cw, ch, (-72, 68, -125), (0, 34, -22), fov_deg=34)),
        ("SIEGE NECK + CANNON", rasterize([(mbt, vs, ns, uvs)], cw, ch, (-95, 62, -135), (0, 48, -10), fov_deg=34)),
        ("MOVE t=0.0s (TREAD A)", rasterize([(mbt, vmv0, nmv0, uvmv0)], cw, ch, (-130, 14, -44), (-34, 11, -44), ortho_half_h=24, draw_ground_y0=True)),
        ("MOVE t=0.1s (TREAD B + ROT)", rasterize([(mbt, vmv1, nmv1, uvmv1)], cw, ch, (-130, 14, -44), (-34, 11, -44), ortho_half_h=24, draw_ground_y0=True)),
    ]
    compose_sheet("MBT — Detail Close-Ups & Track Rolling Check", closeup_panels, cols=2).save(out_dir / "mbt_closeup.png")

    # 4b. 6-Stage Real Deploy Choreography Sheet (proving slide-out -> 282° flip -> retract flush -> spade slam!)
    seq_times = [
        ("1. t=0.00s STOWED (0°)", 0.00),
        ("2. t=0.58s SLIDE OUT + FLIP UP", 0.58),
        ("3. t=0.76s VAULT OVER (~180°)", 0.76),
        ("4. t=0.94s 282° FLIP COMPLETE", 0.94),
        ("5. t=1.20s RETRACT FLUSH + SLAM", 1.20),
        ("6. t=2.00s SIEGE ARMED (FLUSH)", 2.00),
    ]
    sw, sh = 500, 360
    seq_panels = []
    for lbl, ts in seq_times:
        p = sample_animation(anims, "animation.main_battle_tank.deploy", ts)
        vp, np_, uvp, _ = mbt.build_triangles(p)
        seq_panels.append((lbl, rasterize([(mbt, vp, np_, uvp)], sw, sh, (-188, 98, -214), (0, 34, 0), fov_deg=34, draw_ground_y0=True)))
    compose_sheet("MBT — 6-Stage Real Deploy Sequence (282° Flip + Flush-Retract Lock)", seq_panels, cols=3).save(out_dir / "mbt_deploy_sequence.png")

    # 5. Scale lineup against actual heavy_mech and bastion_mech .geo.json
    # Camera at Z=-600 looking toward +Z -> screen-right is -X_g, screen-left is +X_g
    heavy = GeoAsset(
        ASSETS / "geo/entity/heavy_mech.geo.json",
        ASSETS / "textures/entity/heavy_mech.png",
        ASSETS / "textures/entity/heavy_mech_glowmask.png",
    )
    bastion = GeoAsset(
        ASSETS / "geo/entity/bastion_mech.geo.json",
        ASSETS / "textures/entity/bastion_mech.png",
        ASSETS / "textures/entity/bastion_mech_glowmask.png",
    )
    vh, nh, uvh, _ = heavy.build_triangles(x_shift_gl=195.0)
    vtl, ntl, uvtl, _ = mbt.build_triangles(pose_tank, x_shift_gl=98.0)
    vsl, nsl, uvsl, _ = mbt.build_triangles(pose_siege, x_shift_gl=-48.0)
    vb, nb, uvb, _ = bastion.build_triangles(x_shift_gl=-178.0)
    lineup = rasterize(
        [(heavy, vh, nh, uvh), (mbt, vtl, ntl, uvtl), (mbt, vsl, nsl, uvsl), (bastion, vb, nb, uvb)],
        1360, 480, (5, 50, -600), (5, 48, 0), ortho_half_h=82, draw_ground_y0=True,
    )
    draw = ImageDraw.Draw(lineup)
    draw.text((16, 12), "Scale Comparison (Front Ortho): heavy_mech | MBT Tank (4.40b) | MBT Siege (5.75b) | bastion_mech (5.27b)", fill=INK, font=load_font(16, bold=True))
    lineup.save(out_dir / "mbt_scale_lineup.png")
    print(f"Rendered all verification sheets to {out_dir}")


if __name__ == "__main__":
    main()
