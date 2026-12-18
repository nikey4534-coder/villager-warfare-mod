"""Orthographic three-view renderer for the Bastion heavy mech GeckoLib model.

Reads the shipped .geo.json + atlas PNG, reproduces the runtime bone pose
(deployed/anchored dorsal gantry plus the per-slot weapon visibility rules of
BastionMechModel / MechModelBoneHelper), software-rasterises front / side / top
orthographic projections (z-buffer, per-face UV sampling, part-edge outline)
and composes an annotated drawing sheet.

Usage:
    python tools/three_view/render_three_view.py                # sheet + single views
    python tools/three_view/render_three_view.py --loadout bare
"""

from __future__ import annotations

import argparse
import json
import math
from dataclasses import dataclass, field
from pathlib import Path
from typing import Dict, List, Optional, Sequence, Tuple

import numpy as np
from PIL import Image, ImageDraw, ImageFilter, ImageFont

ROOT = Path(__file__).resolve().parents[2]
GEO_PATH = ROOT / "src/main/resources/assets/villagerwarfare/geo/entity/bastion_mech.geo.json"
TEX_PATH = ROOT / "src/main/resources/assets/villagerwarfare/textures/entity/bastion_mech.png"
OUT_DIR = ROOT / "three-view"

FONT_BOLD = "C:/Windows/Fonts/msyhbd.ttc"
FONT_REG = "C:/Windows/Fonts/msyh.ttc"
FONT_MONO = "C:/Windows/Fonts/consola.ttf"

PAPER = (246, 244, 238)
INK = (26, 34, 41)
INK_SOFT = (96, 106, 114)
ACCENT = (176, 58, 46)
GRID = (226, 222, 212)
PANEL = (252, 251, 247)


# --------------------------------------------------------------------------------------
# 4x4 matrix helpers (always M @ v)
# --------------------------------------------------------------------------------------
def mat_translate(v: Sequence[float]) -> np.ndarray:
    m = np.eye(4)
    m[:3, 3] = v
    return m


def mat_rot_x(deg: float) -> np.ndarray:
    a = math.radians(deg)
    c, s = math.cos(a), math.sin(a)
    m = np.eye(4)
    m[1, 1], m[1, 2], m[2, 1], m[2, 2] = c, -s, s, c
    return m


def mat_rot_y(deg: float) -> np.ndarray:
    a = math.radians(deg)
    c, s = math.cos(a), math.sin(a)
    m = np.eye(4)
    m[0, 0], m[0, 2], m[2, 0], m[2, 2] = c, s, -s, c
    return m


def mat_rot_z(deg: float) -> np.ndarray:
    a = math.radians(deg)
    c, s = math.cos(a), math.sin(a)
    m = np.eye(4)
    m[0, 0], m[0, 1], m[1, 0], m[1, 1] = c, -s, s, c
    return m


def mat_rot(rx: float, ry: float, rz: float) -> np.ndarray:
    """GeckoLib RenderUtil.prepMatrixForBone (rotateZYX in X-reflected Bedrock coords): Rz(-rz) @ Ry(-ry) @ Rx(rx)."""
    return mat_rot_z(-rz) @ mat_rot_y(-ry) @ mat_rot_x(rx)


# --------------------------------------------------------------------------------------
# model loading + posing
# --------------------------------------------------------------------------------------
@dataclass
class Bone:
    name: str
    pivot: np.ndarray
    parent: Optional[str]
    cubes: List[dict]
    rest_rot: Tuple[float, float, float]


@dataclass
class PoseOverride:
    rot: Optional[Tuple[float, float, float]] = None
    pos: Optional[Tuple[float, float, float]] = None


class MechModel:
    def __init__(self, geo_path: Path) -> None:
        raw = json.loads(geo_path.read_text(encoding="utf-8"))
        geo = raw["minecraft:geometry"][0]
        self.bones: Dict[str, Bone] = {}
        self.order: List[str] = []
        for b in geo["bones"]:
            rot = tuple(float(v) for v in b.get("rotation", (0.0, 0.0, 0.0)))
            self.bones[b["name"]] = Bone(
                name=b["name"],
                pivot=np.array(b.get("pivot", (0.0, 0.0, 0.0)), dtype=float),
                parent=b.get("parent"),
                cubes=b.get("cubes", []),
                rest_rot=(rot[0], rot[1], rot[2]),
            )
            self.order.append(b["name"])

    def world_matrices(
        self,
        overrides: Optional[Dict[str, PoseOverride]] = None,
        hidden: Optional[set] = None,
    ) -> Dict[str, np.ndarray]:
        overrides = overrides or {}
        hidden = hidden or set()
        out: Dict[str, np.ndarray] = {}
        for name in self.order:
            bone = self.bones[name]
            if name in hidden:
                continue  # culled bone: whole subtree vanishes, like GeckoLib
            if bone.parent is not None and bone.parent not in out:
                continue
            ov = overrides.get(name, PoseOverride())
            rot = ov.rot if ov.rot is not None else bone.rest_rot
            pos = ov.pos if ov.pos is not None else (0.0, 0.0, 0.0)
            local = (
                mat_translate(bone.pivot + np.array(pos, dtype=float))
                @ mat_rot(*rot)
                @ mat_translate(-bone.pivot)
            )
            out[name] = local if bone.parent is None else out[bone.parent] @ local
        return out


def cube_faces(cube: dict) -> List[Tuple[str, np.ndarray, List[Tuple[float, float, float, float, float]]]]:
    """(face, outward normal, [(x, y, z, u_frac, v_frac) x4]).

    u grows to the viewer's right and v downward, i.e. every Bedrock face reads
    un-mirrored when looked at from outside.
    """
    ox, oy, oz = (float(v) for v in cube["origin"])
    sx, sy, sz = (float(v) for v in cube["size"])

    def c(i, j, k, uf, vf):
        return (ox + i * sx, oy + j * sy, oz + k * sz, uf, vf)

    return [
        ("north", np.array([0.0, 0.0, -1.0]),
         [c(1, 1, 0, 0, 0), c(0, 1, 0, 1, 0), c(0, 0, 0, 1, 1), c(1, 0, 0, 0, 1)]),
        ("south", np.array([0.0, 0.0, 1.0]),
         [c(0, 1, 1, 0, 0), c(1, 1, 1, 1, 0), c(1, 0, 1, 1, 1), c(0, 0, 1, 0, 1)]),
        ("east", np.array([1.0, 0.0, 0.0]),
         [c(1, 1, 1, 0, 0), c(1, 1, 0, 1, 0), c(1, 0, 0, 1, 1), c(1, 0, 1, 0, 1)]),
        ("west", np.array([-1.0, 0.0, 0.0]),
         [c(0, 1, 0, 0, 0), c(0, 1, 1, 1, 0), c(0, 0, 1, 1, 1), c(0, 0, 0, 0, 1)]),
        ("up", np.array([0.0, 1.0, 0.0]),
         [c(0, 1, 0, 0, 0), c(1, 1, 0, 1, 0), c(1, 1, 1, 1, 1), c(0, 1, 1, 0, 1)]),
        ("down", np.array([0.0, -1.0, 0.0]),
         [c(0, 0, 1, 0, 0), c(1, 0, 1, 1, 0), c(1, 0, 0, 1, 1), c(0, 0, 0, 0, 1)]),
    ]


# --------------------------------------------------------------------------------------
# loadout / runtime pose
# --------------------------------------------------------------------------------------
LOADOUTS: Dict[str, Dict[str, str]] = {
    "full": {
        "left_arm": "ARM_CHAINFIST",
        "right_arm": "ARM_GATLING",
        "left_shoulder": "SHOULDER_MISSILE_POD",
        "right_shoulder": "SHOULDER_HOWITZER",
        "back": "BACK_RAILGUN",
    },
    "bare": {
        "left_arm": "NONE", "right_arm": "NONE",
        "left_shoulder": "NONE", "right_shoulder": "NONE", "back": "NONE",
    },
    "siege": {
        "left_arm": "ARM_PILE_BUNKER", "right_arm": "ARM_SHOTGUN",
        "left_shoulder": "SHOULDER_ANTI_MATERIEL", "right_shoulder": "SHOULDER_SHIELD_GENERATOR",
        "back": "BACK_SIEGE_CANNON",
    },
    "rocket": {
        "left_arm": "ARM_SEISMIC_HAMMER", "right_arm": "ARM_BURST_RIFLE",
        "left_shoulder": "SHOULDER_MISSILE_POD", "right_shoulder": "SHOULDER_MISSILE_POD",
        "back": "BACK_SATURATION_ROCKET",
    },
}


def hidden_bones_for_loadout(loadout: Dict[str, str]) -> set:
    """Mirror BastionMechModel / MechModelBoneHelper visibility rules."""
    hidden = set()
    for side in ("left", "right"):
        weapon = loadout.get(side + "_arm", "NONE")
        ranged = weapon in ("ARM_GATLING", "ARM_SHOTGUN", "ARM_BURST_RIFLE")
        if weapon != "NONE":
            hidden.add(side + "_fist")
        if not ranged:
            hidden.add(side + "_weapon_gimbal")
        for bone, kind in (
            ("_gatling", "ARM_GATLING"), ("_ammo_feed", "ARM_GATLING"),
            ("_shotgun", "ARM_SHOTGUN"), ("_burst_rifle", "ARM_BURST_RIFLE"),
            ("_chainfist", "ARM_CHAINFIST"), ("_seismic_hammer", "ARM_SEISMIC_HAMMER"),
            ("_pile_bunker", "ARM_PILE_BUNKER"),
        ):
            if weapon != kind:
                hidden.add(side + bone)

        shoulder = loadout.get(side + "_shoulder", "NONE")
        prefix = side + "_sh_"
        if shoulder != "NONE":
            hidden.add(prefix + "bare_cap")
        for bone, kind in (
            ("missile_mount", "SHOULDER_MISSILE_POD"),
            ("howitzer_mount", "SHOULDER_HOWITZER"),
            ("am_mount", "SHOULDER_ANTI_MATERIEL"),
            ("shield_gen_mount", "SHOULDER_SHIELD_GENERATOR"),
        ):
            if shoulder != kind:
                hidden.add(prefix + bone)

    back = loadout.get("back", "NONE")
    if back != "NONE":
        hidden.add("back_bare_cap")
    else:
        hidden.add("back_weapon_turret")
    for bone, kind in (
        ("back_railgun", "BACK_RAILGUN"),
        ("back_siege_cannon", "BACK_SIEGE_CANNON"),
        ("back_saturation_rocket", "BACK_SATURATION_ROCKET"),
        ("back_beacon_artillery", "BACK_BEACON_ARTILLERY"),
    ):
        if back != kind:
            hidden.add(bone)
    return hidden


def deployed_pose(deploy_ease: float = 1.0) -> Dict[str, PoseOverride]:
    """Runtime rest pose as imposed every frame by BastionMechModel."""
    piston = 20.0 + 2.5 * deploy_ease
    stowed = 1.0 - deploy_ease
    return {
        "pelvis": PoseOverride(pos=(0.0, -2.0 * deploy_ease, 0.0)),
        "left_thigh_piston": PoseOverride(rot=(0.0, 0.0, -piston)),
        "right_thigh_piston": PoseOverride(rot=(0.0, 0.0, piston)),
        "back_weapon_lift": PoseOverride(pos=(0.0, -15.0 * stowed, 0.0)),
        "back_weapon_turret": PoseOverride(rot=(0.0, 0.0, 0.0), pos=(0.0, 0.0, 0.0)),
        "back_weapon_pitch": PoseOverride(rot=(0.0, 0.0, 0.0), pos=(0.0, 0.0, 0.0)),
    }


# --------------------------------------------------------------------------------------
# scene
# --------------------------------------------------------------------------------------
@dataclass
class Quad:
    pts: np.ndarray
    uv: np.ndarray
    bone: str
    normal: np.ndarray


@dataclass
class Scene:
    quads: List[Quad] = field(default_factory=list)
    bbox_min: np.ndarray = field(default_factory=lambda: np.zeros(3))
    bbox_max: np.ndarray = field(default_factory=lambda: np.zeros(3))
    bone_anchors: Dict[str, np.ndarray] = field(default_factory=dict)

    def anchor(self, name: str) -> np.ndarray:
        return self.bone_anchors[name][:3]


def build_scene(model: MechModel, loadout: Dict[str, str], deploy_ease: float = 1.0) -> Scene:
    hidden = hidden_bones_for_loadout(loadout)
    mats = model.world_matrices(deployed_pose(deploy_ease), hidden)
    scene = Scene()
    lo = np.array([1e9, 1e9, 1e9])
    hi = np.array([-1e9, -1e9, -1e9])

    for name, mat in mats.items():
        bone = model.bones[name]
        scene.bone_anchors[name] = mat @ np.array([*bone.pivot, 1.0])
        for cube in bone.cubes:
            uvmap = cube["uv"]
            for face, n_local, corners in cube_faces(cube):
                entry = uvmap.get(face)
                if entry is None:
                    continue
                ux, uy = float(entry["uv"][0]), float(entry["uv"][1])
                uw, uh = float(entry["uv_size"][0]), float(entry["uv_size"][1])
                pts = np.empty((4, 3))
                uvs = np.empty((4, 2))
                for i, (px, py, pz, uf, vf) in enumerate(corners):
                    w = mat @ np.array([px, py, pz, 1.0])
                    pts[i] = w[:3]
                    uvs[i] = (ux + uf * uw, uy + vf * uh)
                n_world = mat[:3, :3] @ n_local
                n_world /= (np.linalg.norm(n_world) or 1.0)
                scene.quads.append(Quad(pts, uvs, name, n_world))
                lo = np.minimum(lo, pts.min(axis=0))
                hi = np.maximum(hi, pts.max(axis=0))

    scene.bbox_min, scene.bbox_max = lo, hi
    return scene


# --------------------------------------------------------------------------------------
# orthographic cameras
# --------------------------------------------------------------------------------------
@dataclass
class Camera:
    right: np.ndarray
    up: np.ndarray
    dir: np.ndarray
    label: str = ""


CAM_FRONT = Camera(np.array([-1.0, 0, 0]), np.array([0, 1.0, 0]), np.array([0, 0, 1.0]), "front")
CAM_SIDE = Camera(np.array([0, 0, -1.0]), np.array([0, 1.0, 0]), np.array([-1.0, 0, 0]), "side")
CAM_TOP = Camera(np.array([-1.0, 0, 0]), np.array([0, 0, 1.0]), np.array([0, -1.0, 0]), "top")


def project(cam: Camera, pts: np.ndarray) -> Tuple[np.ndarray, np.ndarray, np.ndarray]:
    return pts @ cam.right, pts @ cam.up, pts @ cam.dir


def view_extent(scene: Scene, cam: Camera) -> Tuple[float, float, float, float]:
    x, y, _ = project(cam, np.stack([scene.bbox_min, scene.bbox_max]))
    verts = np.array([[bx, by, bz] for bx in (scene.bbox_min[0], scene.bbox_max[0])
                      for by in (scene.bbox_min[1], scene.bbox_max[1])
                      for bz in (scene.bbox_min[2], scene.bbox_max[2])])
    x, y, _ = project(cam, verts)
    return float(x.min()), float(x.max()), float(y.min()), float(y.max())


def rasterize(scene: Scene, cam: Camera, scale: float, size: Tuple[int, int],
              anchor_x: float, ground_px: float, tex: np.ndarray, ss: int = 2) -> Image.Image:
    """Render one orthographic view; model X=0 lands on anchor_x, model Y=0 on ground_px."""
    w, h = size[0] * ss, size[1] * ss
    s = scale * ss
    ax = anchor_x * ss
    gy = ground_px * ss

    zbuf = np.full((h, w), np.inf)
    idbuf = np.full((h, w), -1, dtype=np.int32)
    rgb = np.zeros((h, w, 3))
    filled = np.zeros((h, w), dtype=bool)

    light = cam.right * (-0.40) + cam.up * 0.80 + (-cam.dir) * 0.60
    light /= np.linalg.norm(light)
    tex_h, tex_w = tex.shape[:2]

    for qid, quad in enumerate(scene.quads):
        n = quad.normal
        diffuse = 0.50 + 0.50 * max(0.0, float(n @ light))
        px, py, depth = project(cam, quad.pts)
        sx = ax + px * s
        sy = gy - py * s
        for tri in ((0, 1, 2), (0, 2, 3)):
            xs, ys, zs = sx[list(tri)], sy[list(tri)], depth[list(tri)]
            uvs = quad.uv[list(tri)]
            minx = max(0, int(math.floor(xs.min())))
            maxx = min(w - 1, int(math.ceil(xs.max())))
            miny = max(0, int(math.floor(ys.min())))
            maxy = min(h - 1, int(math.ceil(ys.max())))
            if minx > maxx or miny > maxy:
                continue
            area = (xs[1] - xs[0]) * (ys[2] - ys[0]) - (xs[2] - xs[0]) * (ys[1] - ys[0])
            if abs(area) < 1e-9:
                continue
            XX, YY = np.meshgrid(np.arange(minx, maxx + 1) + 0.5, np.arange(miny, maxy + 1) + 0.5)
            w0 = ((xs[1] - XX) * (ys[2] - YY) - (xs[2] - XX) * (ys[1] - YY)) / area
            w1 = ((xs[2] - XX) * (ys[0] - YY) - (xs[0] - XX) * (ys[2] - YY)) / area
            w2 = 1.0 - w0 - w1
            mask = (w0 >= -1e-6) & (w1 >= -1e-6) & (w2 >= -1e-6)
            if not mask.any():
                continue
            z = w0 * zs[0] + w1 * zs[1] + w2 * zs[2]
            sl = np.s_[miny:maxy + 1, minx:maxx + 1]
            keep = mask & (z < zbuf[sl])
            if not keep.any():
                continue
            u = w0 * uvs[0][0] + w1 * uvs[1][0] + w2 * uvs[2][0]
            v = w0 * uvs[0][1] + w1 * uvs[1][1] + w2 * uvs[2][1]
            col = tex[np.clip(v.astype(np.int32), 0, tex_h - 1),
                      np.clip(u.astype(np.int32), 0, tex_w - 1)] * diffuse
            rgb[sl][keep] = col[keep]
            zbuf[sl][keep] = z[keep]
            idbuf[sl][keep] = qid
            filled[sl][keep] = True

    edge = np.zeros((h, w), dtype=bool)
    edge[:, :-1] |= idbuf[:, :-1] != idbuf[:, 1:]
    edge[:-1, :] |= idbuf[:-1, :] != idbuf[1:, :]
    edge = edge | np.roll(edge, 1, axis=0) | np.roll(edge, -1, axis=0) \
                | np.roll(edge, 1, axis=1) | np.roll(edge, -1, axis=1)
    edge &= filled
    rgb[edge] *= 0.10
    alpha = filled.astype(np.uint8) * 255

    img = Image.fromarray(np.dstack([(np.clip(rgb, 0, 1) * 255).astype(np.uint8), alpha]), "RGBA")
    return img.resize(size, Image.LANCZOS)


def load_texture(path: Path) -> np.ndarray:
    arr = np.array(Image.open(path).convert("RGBA")).astype(np.float64) / 255.0
    a = arr[:, :, 3:4]
    return arr[:, :, :3] * a + np.array([0.22, 0.23, 0.25]) * (1 - a)


# --------------------------------------------------------------------------------------
# sheet helpers
# --------------------------------------------------------------------------------------
class Fonts:
    def __init__(self) -> None:
        self.cache: Dict[Tuple[str, int], ImageFont.FreeTypeFont] = {}

    def get(self, kind: str, size: int):
        key = (kind, size)
        if key not in self.cache:
            path = {"b": FONT_BOLD, "r": FONT_REG, "m": FONT_MONO}[kind]
            self.cache[key] = ImageFont.truetype(path, size)
        return self.cache[key]


def font_for(f: "Fonts", s: str, size: int, prefer: str = "m"):
    """mono only holds ASCII; fall back to YaHei as soon as the string has CJK."""
    kind = "r" if any(ord(ch) > 127 for ch in s) else prefer
    return f.get(kind, size)


def text(d: ImageDraw.ImageDraw, xy, s, font, fill=INK, anchor="la"):
    d.text(xy, s, font=font, fill=fill, anchor=anchor)


def dim_v(d, f, x, y1, y2, label, label_at="middle"):
    d.line([(x, y1), (x, y2)], fill=INK_SOFT, width=2)
    d.polygon([(x, y1), (x - 8, y1 + 16), (x + 8, y1 + 16)], fill=INK_SOFT)
    d.polygon([(x, y2), (x - 8, y2 - 16), (x + 8, y2 - 16)], fill=INK_SOFT)
    fo = font_for(f, label, 24)
    if label_at == "top":
        text(d, (x, y1 - 14), label, fo, INK, "mb")
        return
    yy = (y1 + y2) / 2
    tw = d.textlength(label, font=fo)
    d.rectangle([x - tw / 2 - 10, yy - 19, x + tw / 2 + 10, yy + 19], fill=PAPER)
    text(d, (x, yy), label, fo, INK, "mm")


def dim_h(d, f, y, x1, x2, label):
    d.line([(x1, y), (x2, y)], fill=INK_SOFT, width=2)
    d.polygon([(x1, y), (x1 + 16, y - 8), (x1 + 16, y + 8)], fill=INK_SOFT)
    d.polygon([(x2, y), (x2 - 16, y - 8), (x2 - 16, y + 8)], fill=INK_SOFT)
    fo = font_for(f, label, 24)
    tw = d.textlength(label, font=fo)
    xx = (x1 + x2) / 2
    d.rectangle([xx - tw / 2 - 12, y - 20, xx + tw / 2 + 12, y + 20], fill=PAPER)
    text(d, (xx, y), label, fo, INK, "mm")


def badge(d, f, xy, num, target=None):
    r = 20
    if target is not None:
        d.line([xy, target], fill=(120, 128, 136), width=2)
        d.ellipse([target[0] - 7, target[1] - 7, target[0] + 7, target[1] + 7], fill=PAPER)
        d.ellipse([target[0] - 5, target[1] - 5, target[0] + 5, target[1] + 5], fill=INK)
    d.ellipse([xy[0] - r, xy[1] - r, xy[0] + r, xy[1] + r], fill=INK, outline=PANEL, width=3)
    text(d, xy, str(num), f.get("b", 23), PAPER, "mm")


# --------------------------------------------------------------------------------------
# main sheet
# --------------------------------------------------------------------------------------
SHEET_W, SHEET_H = 2600, 2300
SCALE = 8.8
GROUND_Y = 1250
LANE_X = {("front", "L"): 250, ("front", "R"): 1040, ("side", "R"): 2390}


@dataclass
class Callout:
    num: int
    name: str
    detail: str
    bone: str
    view: str
    lane: str


CALLOUTS = [
    Callout(1, "头部观测器", "head：12×6.6×10.6 装甲罩 + 发光目镜", "head", "front", "L"),
    Callout(2, "左肩四联导弹舱", "left_sh_missile_pod：13 块 + 上下开合舱盖", "left_sh_missile_pod", "front", "L"),
    Callout(7, "胸甲 / 翡翠徽记", "torso：36×19.5×21.6 主装甲 + 前倾斜面", "torso", "front", "L"),
    Callout(3, "链锯拳", "left_chainfist：拳体 + 上下链齿 + 前后链轮", "left_chainfist_blade", "front", "L"),
    Callout(6, "背部超重型磁轨炮", "back_railgun：架设态抬升至 79.0 px 高度", "back_railgun_barrel", "front", "R"),
    Callout(4, "右肩榴弹炮", "right_sh_howitzer：炮架 / 摇架 / 炮管三级", "right_sh_howitzer_barrel", "front", "R"),
    Callout(5, "加特林机炮", "right_gatling：机匣 4 块 + 8 根旋转枪管", "right_gatling_barrels", "front", "R"),
    Callout(8, "背部散热格栅", "backpack：身后 ±60° 受击 ×1.5 弱点", "backpack", "side", "R"),
    Callout(9, "液压支撑腿", "thigh_piston：架设时外倾 22.5° 撑地", "left_thigh_piston", "side", "R"),
    Callout(10, "折叠式脚掌", "left_leg：23 块装甲 + 液压膝关节", "left_leg", "side", "R"),
]


def build_sheet(scene: Scene, loadout_name: str, bone_count: int = 85, cube_count: int = 351,
                tex: Optional[np.ndarray] = None) -> Image.Image:
    f = Fonts()
    if tex is None:
        tex = load_texture(TEX_PATH)

    sheet = Image.new("RGB", (SHEET_W, SHEET_H), PAPER)
    d = ImageDraw.Draw(sheet)

    # ---- paper grid + frame -------------------------------------------------
    for x in range(60, SHEET_W - 40, 40):
        d.line([(x, 40), (x, SHEET_H - 40)], fill=GRID, width=1)
    for y in range(60, SHEET_H - 40, 40):
        d.line([(40, y), (SHEET_W - 40, y)], fill=GRID, width=1)

    # ---- views --------------------------------------------------------------
    views: Dict[str, Dict[str, object]] = {}
    spec = [
        ("front", CAM_FRONT, 700, (60, 260, 1300, 1430), GROUND_Y),
        ("side", CAM_SIDE, 1700, (1300, 260, 2560, 1430), GROUND_Y),
        ("top", CAM_TOP, 700, (60, 1440, 1300, 2300), 1820),
    ]
    for name, cam, anchor_x, rect, ground in spec:
        rx0, ry0, rx1, ry1 = rect
        img = rasterize(scene, cam, SCALE, (rx1 - rx0, ry1 - ry0), anchor_x - rx0,
                        ground - ry0, tex, ss=2)
        region = sheet.crop((rx0, ry0, rx1, ry1)).convert("RGBA")
        if name != "top":
            # soft contact shadow so the elevation views sit on the ground line
            sh = Image.new("RGBA", region.size, (0, 0, 0, 0))
            ds = ImageDraw.Draw(sh)
            cx, cy = anchor_x - rx0, ground - ry0
            ds.ellipse([cx - 200, cy - 12, cx + 200, cy + 16], fill=(20, 25, 30, 110))
            region = Image.alpha_composite(region, sh.filter(ImageFilter.GaussianBlur(14)))
        region.alpha_composite(img)
        sheet.paste(region.convert("RGB"), (rx0, ry0))
        views[name] = {"rect": rect, "anchor_x": anchor_x, "ground": ground, "cam": cam}

    d = ImageDraw.Draw(sheet)

    # ---- header -------------------------------------------------------------
    text(d, (80, 52), "堡垒型重装机甲 · 三视图", f.get("b", 64), INK)
    text(d, (84, 144), "BASTION HEAVY MECH  /  orthographic three-view  /  geometry.villagerwarfare.bastion_mech",
         f.get("m", 24), INK_SOFT)
    text(d, (84, 196),
         "配置：左臂 链锯拳 · 右臂 加特林 · 左肩 四联导弹舱 · 右肩 榴弹炮 · 背部 超重型磁轨炮（架设展开态）",
         f.get("r", 22), INK)
    d.line([(80, 244), (SHEET_W - 80, 244)], fill=INK, width=3)

    info = [
        ("实体", "BastionMechEntity"),
        ("几何", "bastion_mech.geo.json"),
        ("骨骼 / 方块", f"{bone_count} / {cube_count}"),
        ("绘制姿态", "deploy = 1.0（驻锚）"),
        ("网格密度", "1 : 1 模型像素"),
    ]
    for i, (k, v) in enumerate(info):
        text(d, (1930, 54 + i * 30), k, f.get("r", 21), INK_SOFT)
        text(d, (2066, 54 + i * 30), v, font_for(f, v, 21), INK)

    # ---- dimensions ---------------------------------------------------------
    bbox_min, bbox_max = scene.bbox_min, scene.bbox_max
    h_px = bbox_max[1] - bbox_min[1]
    w_px = bbox_max[0] - bbox_min[0]
    d_px = bbox_max[2] - bbox_min[2]

    dim_v(d, f, 340, GROUND_Y - h_px * SCALE, GROUND_Y, f"{h_px:.1f} px   {h_px / 16:.2f} 格", label_at="top")
    dim_h(d, f, GROUND_Y + 46, 700 - w_px * SCALE / 2, 700 + w_px * SCALE / 2,
          f"{w_px:.1f} px   {w_px / 16:.2f} 格")
    sx0, sx1, _, _ = view_extent(scene, CAM_SIDE)
    dim_h(d, f, GROUND_Y + 46, 1700 + sx0 * SCALE, 1700 + sx1 * SCALE,
          f"{d_px:.1f} px   {d_px / 16:.2f} 格")

    # ground line under both elevations
    d.line([(140, GROUND_Y), (2400, GROUND_Y)], fill=(206, 201, 190), width=2)

    # ---- view labels --------------------------------------------------------
    labels = {
        "front": ("正视图  FRONT", "视向 −Z → +Z（正前方正投影）"),
        "side": ("侧视图  SIDE (+X)", "视向 +X → −X（机甲 +X 侧）"),
        "top": ("俯视图  TOP", "视向 +Y → −Y（图下方为机首）"),
    }
    for name, (lab, note) in labels.items():
        v = views[name]
        cx = v["anchor_x"]
        y = GROUND_Y + 100 if name != "top" else 2150
        text(d, (cx, y), lab, f.get("b", 30), INK, "mm")
        text(d, (cx, y + 40), note, f.get("r", 20), INK_SOFT, "mm")

    # ---- callouts -----------------------------------------------------------
    lanes: Dict[Tuple[str, str], List[Tuple[float, Callout, Tuple[float, float]]]] = {}
    for c in CALLOUTS:
        v = views[c.view]
        cam = v["cam"]
        px, py, _ = project(cam, scene.anchor(c.bone)[None, :])
        target = (v["anchor_x"] + float(px[0]) * SCALE, v["ground"] - float(py[0]) * SCALE)
        lanes.setdefault((c.view, c.lane), []).append((target[1], c, target))

    for (view_name, lane), items in lanes.items():
        items.sort(key=lambda t: t[0])
        y = 0.0
        for anchor_y, c, target in items:
            y = max(anchor_y, y + 66)
            y = min(y, GROUND_Y - 40)
            badge(d, f, (LANE_X[(view_name, lane)], y), c.num, target)

    # ---- legend -------------------------------------------------------------
    lx0, ly0, lx1 = 1140, 1462, 1850
    d.rounded_rectangle([lx0, ly0, lx1, ly0 + 646], radius=10, fill=PANEL, outline=(214, 209, 198), width=2)
    text(d, (lx0 + 30, ly0 + 24), "零件 / 模块图例", f.get("b", 28), INK)
    d.line([(lx0 + 30, ly0 + 72), (lx1 - 30, ly0 + 72)], fill=(222, 217, 206), width=2)
    for i, c in enumerate(sorted(CALLOUTS, key=lambda c: c.num)):
        y = ly0 + 92 + i * 54
        d.ellipse([lx0 + 30, y + 4, lx0 + 58, y + 32], fill=INK)
        text(d, (lx0 + 44, y + 18), str(c.num), f.get("b", 19), PAPER, "mm")
        text(d, (lx0 + 74, y), c.name, f.get("b", 23), INK)
        text(d, (lx0 + 74, y + 27), c.detail, f.get("r", 17), INK_SOFT)

    # ---- notes + scale bar --------------------------------------------------
    nx0, ny0, nx1 = 1890, 1462, 2540
    d.rounded_rectangle([nx0, ny0, nx1, ny0 + 528], radius=10, fill=PANEL, outline=(214, 209, 198), width=2)
    text(d, (nx0 + 30, ny0 + 24), "说明", f.get("b", 28), INK)
    d.line([(nx0 + 30, ny0 + 72), (nx1 - 30, ny0 + 72)], fill=(222, 217, 206), width=2)
    lines = [
        "· 三视图直接读取 .geo.json 的骨骼层级与每个方块",
        "  的六面独立 UV，复算骨骼矩阵后做正投影栅格化，",
        "  未经游戏截图描摹或人工修形。",
        "· 姿态取驻锚架设态：骨盆下沉 2 px、大腿液压撑",
        "  杆外倾 22.5°、背部炮塔升到 79.0 px 并归零",
        "  俯仰，其余骨骼取模型静止角。",
        "· 轴向遵循 GeckoLib 约定：机体正前方 −Z、右侧",
        "  −X、左侧 +X、上方 +Y；俯视图上方为机尾。",
        "· 尺寸为模型像素，16 px = 1 格；不含动画摆动、",
        "  枪口焰与护盾特效。",
        "· 臂部 6 种 / 肩部 4 种 / 背部 4 种模块可替换，",
        "  换装只切换骨骼显隐，枢轴与包围盒不变。",
    ]
    for i, line in enumerate(lines):
        text(d, (nx0 + 30, ny0 + 92 + i * 31), line, f.get("r", 19), INK_SOFT)

    sbx, sby = nx0 + 30, ny0 + 486
    d.line([(sbx, sby), (sbx + 16 * SCALE, sby)], fill=INK, width=4)
    for xx in (sbx, sbx + 16 * SCALE):
        d.line([(xx, sby - 9), (xx, sby + 9)], fill=INK, width=3)
    text(d, (sbx + 16 * SCALE + 16, sby - 15), "1 格 = 16 px", f.get("r", 21), INK_SOFT)

    # ---- axis triad (fills the gap between the two elevation views) ---------
    gy_base = 745
    gx_base = 1300
    glen = 112
    triad = [
        ("+X", -0.80, 0.62, "机甲左侧"),
        ("+Y", 0.0, -1.0, "上方"),
        ("−Z", 0.80, 0.62, "正前方"),
    ]
    text(d, (gx_base, gy_base - 190), "轴向示意（等轴测）", f.get("b", 24), INK, "mm")
    for name, dx, dy, note in triad:
        ex, ey = gx_base + dx * glen, gy_base + dy * glen
        d.line([(gx_base, gy_base), (ex, ey)], fill=INK, width=3)
        ang = math.atan2(dy, dx)
        d.polygon([(ex, ey),
                   (ex - 17 * math.cos(ang - 0.36), ey - 17 * math.sin(ang - 0.36)),
                   (ex - 17 * math.cos(ang + 0.36), ey - 17 * math.sin(ang + 0.36))], fill=INK)
        if dy < -0.5:
            lx, ly = ex + 26, ey - 6
        else:
            lx, ly = ex + dx * 30, ey + dy * 30
        text(d, (lx, ly), name, f.get("m", 28), INK, "mm")
        text(d, (lx, ly + 28), note, f.get("r", 18), INK_SOFT, "mm")
    d.ellipse([gx_base - 5, gy_base - 5, gx_base + 5, gy_base + 5], fill=INK)

    return sheet


def render_single(scene: Scene, cam: Camera, tex: np.ndarray, scale: float, pad: int = 48) -> Image.Image:
    x0, x1, y0, y1 = view_extent(scene, cam)
    w = int(round((x1 - x0) * scale)) + pad * 2
    h = int(round((y1 - y0) * scale)) + pad * 2
    return rasterize(scene, cam, scale, (w, h), pad - x0 * scale, pad + y1 * scale, tex, ss=2)


def main() -> None:
    ap = argparse.ArgumentParser()
    ap.add_argument("--loadout", default="full", choices=sorted(LOADOUTS))
    ap.add_argument("--out", default=str(ROOT / "three-view"), help="output directory")
    ap.add_argument("--geo", default=str(GEO_PATH), help="override .geo.json path")
    ap.add_argument("--tex", default=str(TEX_PATH), help="override atlas PNG path")
    ap.add_argument("--suffix", default="", help="extra file-name suffix")
    args = ap.parse_args()

    out_dir = Path(args.out)
    if not out_dir.is_absolute():
        out_dir = (ROOT / out_dir).resolve()
    out_dir.mkdir(parents=True, exist_ok=True)
    model = MechModel(Path(args.geo))
    tex = load_texture(Path(args.tex))
    scene = build_scene(model, LOADOUTS[args.loadout], 1.0)
    print("bbox", scene.bbox_min.round(2), scene.bbox_max.round(2), "quads", len(scene.quads))

    sheet = build_sheet(scene, args.loadout, len(model.bones),
                        sum(len(b.cubes) for b in model.bones.values()), tex)
    out = out_dir / f"bastion_mech_three_view_{args.loadout}{args.suffix}.png"
    sheet.save(out)
    print("wrote", out)

    # individual transparent views, handy for docs / thumbnails
    for cam in (CAM_FRONT, CAM_SIDE, CAM_TOP):
        img = render_single(scene, cam, tex, 11.0)
        p = out_dir / f"bastion_mech_{cam.label}_{args.loadout}{args.suffix}.png"
        img.save(p)
        print("wrote", p, img.size)


if __name__ == "__main__":
    main()
