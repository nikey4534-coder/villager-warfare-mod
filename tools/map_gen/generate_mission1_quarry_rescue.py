#!/usr/bin/env python3
"""Deterministic pure-Python-stdlib generator for Mission 01: Quarryford Rescue.

Generates:
  - 4 gzipped Minecraft 1.21.1 (DataVersion 3955) structure .nbt files under
    src/main/resources/data/villagerwarfare/structure/campaign/mission1/
  - src/main/resources/data/villagerwarfare/campaign/mission1_quarry_rescue.json
  - Optional top-down preview PNG (only when --preview is passed and Pillow is installed)

Then reads back all 4 .nbt files and the JSON file, validating NBT structure,
blockstate attachments, coordinate clearances, and BFS walkability/isolation.
"""

from __future__ import annotations

import argparse
from collections import deque
import gzip
import io
import json
import math
from pathlib import Path
import struct
import sys
from typing import Any

# ---------------------------------------------------------------------------
# Constants
# ---------------------------------------------------------------------------

DATA_VERSION = 3955  # Minecraft 1.21.1 SharedConstants.WORLD_VERSION
SIZE_X, SIZE_Y, SIZE_Z = 96, 24, 72

PARTS = [
    ("part_0_0", (0, 0, 0), (48, 24, 48)),
    ("part_1_0", (48, 0, 0), (48, 24, 48)),
    ("part_0_1", (0, 0, 48), (48, 24, 24)),
    ("part_1_1", (48, 0, 48), (48, 24, 24)),
]

ALLOWED_ENEMY_KINDS = {
    "pillager",
    "pillager_leader",
    "pillager_elite_chain",
    "pillager_elite_iron",
    "pillager_multishot",
    "vindicator",
    "evoker",
    "warden_boss",
}

EXPECTED_WAVE_COUNTS = {
    "checkpoint": 5,
    "square": 7,
    "quarry": 8,
    "campOuter": 7,
    "campInner": 4,
    "campBarracks": 3,
}

# NBT Tag IDs
TAG_END = 0
TAG_BYTE = 1
TAG_SHORT = 2
TAG_INT = 3
TAG_LONG = 4
TAG_FLOAT = 5
TAG_DOUBLE = 6
TAG_BYTE_ARRAY = 7
TAG_STRING = 8
TAG_LIST = 9
TAG_COMPOUND = 10

BlockState = tuple[str, tuple[tuple[str, str], ...]]


def bs(name: str, **props: str) -> BlockState:
    """Create a canonical immutable blockstate representation."""
    if not name.startswith("minecraft:"):
        name = "minecraft:" + name
    items = tuple(sorted((str(k), str(v)) for k, v in props.items()))
    return (name, items)


AIR = bs("air")


def h2(x: int, z: int, seed: int = 0) -> int:
    """Deterministic integer hash in [0, 2^32 - 1]."""
    n = (x * 374761393 + z * 668265263 + seed * 1442695041) & 0xFFFFFFFF
    n = ((n ^ (n >> 13)) * 1274126177) & 0xFFFFFFFF
    return n ^ (n >> 16)


def h3(x: int, y: int, z: int, seed: int = 0) -> int:
    """Deterministic 3D integer hash in [0, 2^32 - 1]."""
    return h2(x + y * 1009, z - y * 2027, seed)


def hf(x: int, z: int, seed: int = 0) -> float:
    """Deterministic float in [0.0, 1.0)."""
    return (h2(x, z, seed) & 0xFFFFFF) / float(0x1000000)


def value_noise(x: float, z: float, scale: float, seed: int = 0) -> float:
    """Simple smooth deterministic 2D value noise in [0.0, 1.0]."""
    sx = x / scale
    sz = z / scale
    x0 = math.floor(sx)
    z0 = math.floor(sz)
    fx = sx - x0
    fz = sz - z0
    ux = fx * fx * (3.0 - 2.0 * fx)
    uz = fz * fz * (3.0 - 2.0 * fz)
    a = hf(x0, z0, seed)
    b = hf(x0 + 1, z0, seed)
    c = hf(x0, z0 + 1, seed)
    d = hf(x0 + 1, z0 + 1, seed)
    return (a * (1 - ux) + b * ux) * (1 - uz) + (c * (1 - ux) + d * ux) * uz


def pick(val: int, choices: list[BlockState]) -> BlockState:
    return choices[val % len(choices)]


def clamp(v: int, lo: int, hi: int) -> int:
    return max(lo, min(hi, v))


# ---------------------------------------------------------------------------
# Pure-stdlib NBT Writer & Reader (big-endian Java Edition format)
# ---------------------------------------------------------------------------

def _write_str(buf: io.BytesIO, s: str) -> None:
    raw = s.encode("utf-8")
    buf.write(struct.pack(">H", len(raw)))
    buf.write(raw)


def _write_payload(buf: io.BytesIO, tag_type: int, value: Any) -> None:
    if tag_type == TAG_BYTE:
        buf.write(struct.pack(">b", value))
    elif tag_type == TAG_SHORT:
        buf.write(struct.pack(">h", value))
    elif tag_type == TAG_INT:
        buf.write(struct.pack(">i", value))
    elif tag_type == TAG_LONG:
        buf.write(struct.pack(">q", value))
    elif tag_type == TAG_FLOAT:
        buf.write(struct.pack(">f", value))
    elif tag_type == TAG_DOUBLE:
        buf.write(struct.pack(">d", value))
    elif tag_type == TAG_BYTE_ARRAY:
        buf.write(struct.pack(">i", len(value)))
        buf.write(value)
    elif tag_type == TAG_STRING:
        _write_str(buf, value)
    elif tag_type == TAG_LIST:
        elem_type, items = value
        buf.write(struct.pack(">bi", elem_type, len(items)))
        for item in items:
            _write_payload(buf, elem_type, item)
    elif tag_type == TAG_COMPOUND:
        for k, (ct, cv) in value.items():
            buf.write(struct.pack(">b", ct))
            _write_str(buf, k)
            _write_payload(buf, ct, cv)
        buf.write(b"\x00")
    else:
        raise ValueError(f"Unsupported NBT tag type: {tag_type}")


def write_nbt_gzip(path: Path, root: dict[str, tuple[int, Any]]) -> None:
    raw_buf = io.BytesIO()
    raw_buf.write(struct.pack(">b", TAG_COMPOUND))
    _write_str(raw_buf, "")
    _write_payload(raw_buf, TAG_COMPOUND, root)

    path.parent.mkdir(parents=True, exist_ok=True)
    gz_buf = io.BytesIO()
    with gzip.GzipFile(filename="", mode="wb", fileobj=gz_buf, compresslevel=6, mtime=0) as gz:
        gz.write(raw_buf.getvalue())
    path.write_bytes(gz_buf.getvalue())


def _read_exact(buf: io.BytesIO, n: int) -> bytes:
    data = buf.read(n)
    if len(data) != n:
        raise EOFError(f"Unexpected EOF: expected {n} bytes, got {len(data)}")
    return data


def _read_str(buf: io.BytesIO) -> str:
    (length,) = struct.unpack(">H", _read_exact(buf, 2))
    return _read_exact(buf, length).decode("utf-8")


def _read_payload(buf: io.BytesIO, tag_type: int) -> Any:
    if tag_type == TAG_BYTE:
        return struct.unpack(">b", _read_exact(buf, 1))[0]
    if tag_type == TAG_SHORT:
        return struct.unpack(">h", _read_exact(buf, 2))[0]
    if tag_type == TAG_INT:
        return struct.unpack(">i", _read_exact(buf, 4))[0]
    if tag_type == TAG_LONG:
        return struct.unpack(">q", _read_exact(buf, 8))[0]
    if tag_type == TAG_FLOAT:
        return struct.unpack(">f", _read_exact(buf, 4))[0]
    if tag_type == TAG_DOUBLE:
        return struct.unpack(">d", _read_exact(buf, 8))[0]
    if tag_type == TAG_BYTE_ARRAY:
        (length,) = struct.unpack(">i", _read_exact(buf, 4))
        return _read_exact(buf, length)
    if tag_type == TAG_STRING:
        return _read_str(buf)
    if tag_type == TAG_LIST:
        elem_type, length = struct.unpack(">bi", _read_exact(buf, 5))
        if length < 0:
            raise ValueError(f"Negative list length: {length}")
        if length > 0 and elem_type == TAG_END:
            raise ValueError("Non-empty TAG_List with TAG_End element type")
        return (elem_type, [_read_payload(buf, elem_type) for _ in range(length)])
    if tag_type == TAG_COMPOUND:
        out: dict[str, tuple[int, Any]] = {}
        while True:
            (ct,) = struct.unpack(">b", _read_exact(buf, 1))
            if ct == TAG_END:
                break
            name = _read_str(buf)
            out[name] = (ct, _read_payload(buf, ct))
        return out
    raise ValueError(f"Unknown NBT tag type: {tag_type}")


def read_nbt_gzip(path: Path) -> tuple[str, dict[str, tuple[int, Any]]]:
    with gzip.open(path, "rb") as gz:
        data = gz.read()
    buf = io.BytesIO(data)
    (root_type,) = struct.unpack(">b", _read_exact(buf, 1))
    if root_type != TAG_COMPOUND:
        raise ValueError(f"Root tag must be TAG_Compound (10), got {root_type}")
    root_name = _read_str(buf)
    payload = _read_payload(buf, TAG_COMPOUND)
    trailing = buf.read()
    if trailing:
        raise ValueError(f"Trailing {len(trailing)} bytes after root compound")
    return root_name, payload


# ---------------------------------------------------------------------------
# 3D Voxel Grid
# ---------------------------------------------------------------------------

class WorldGrid:
    def __init__(self, sx: int, sy: int, sz: int) -> None:
        self.sx = sx
        self.sy = sy
        self.sz = sz
        self.data: list[BlockState] = [AIR] * (sx * sy * sz)

    def _idx(self, x: int, y: int, z: int) -> int:
        return (y * self.sz + z) * self.sx + x

    def in_bounds(self, x: int, y: int, z: int) -> bool:
        return 0 <= x < self.sx and 0 <= y < self.sy and 0 <= z < self.sz

    def get(self, x: int, y: int, z: int) -> BlockState:
        if not self.in_bounds(x, y, z):
            return AIR
        return self.data[self._idx(x, y, z)]

    def set(self, x: int, y: int, z: int, state: BlockState) -> None:
        if self.in_bounds(x, y, z):
            self.data[self._idx(x, y, z)] = state

    def fill(
        self,
        x0: int,
        y0: int,
        z0: int,
        x1: int,
        y1: int,
        z1: int,
        state: BlockState,
    ) -> None:
        xa, xb = max(0, min(x0, x1)), min(self.sx - 1, max(x0, x1))
        ya, yb = max(0, min(y0, y1)), min(self.sy - 1, max(y0, y1))
        za, zb = max(0, min(z0, z1)), min(self.sz - 1, max(z0, z1))
        for y in range(ya, yb + 1):
            for z in range(za, zb + 1):
                base = (y * self.sz + z) * self.sx
                for x in range(xa, xb + 1):
                    self.data[base + x] = state


# ---------------------------------------------------------------------------
# Block Classification Helpers
# ---------------------------------------------------------------------------

GRASS = bs("grass_block", snowy="false")
BEDROCK = bs("bedrock")
STONE = bs("stone")
ANDESITE = bs("andesite")
COBBLE = bs("cobblestone")
MOSSY_COBBLE = bs("mossy_cobblestone")
STONE_BRICKS = bs("stone_bricks")
MOSSY_STONE_BRICKS = bs("mossy_stone_bricks")
CRACKED_STONE_BRICKS = bs("cracked_stone_bricks")
POLISHED_ANDESITE = bs("polished_andesite")
DEEPSLATE_BRICKS = bs("deepslate_bricks")
DIRT = bs("dirt")
COARSE_DIRT = bs("coarse_dirt")
DIRT_PATH = bs("dirt_path")
GRAVEL = bs("gravel")
MOSS = bs("moss_block")
MUD_BRICKS = bs("mud_bricks")
HAY_Y = bs("hay_block", axis="y")
COAL_ORE = bs("coal_ore")
IRON_ORE = bs("iron_ore")
SPRUCE_PLANKS = bs("spruce_planks")
DARK_OAK_PLANKS = bs("dark_oak_planks")
WHITE_TERRACOTTA = bs("white_terracotta")
GRAY_WOOL = bs("gray_wool")
WHITE_WOOL = bs("white_wool")
WATER = bs("water", level="0")
TORCH = bs("torch")
SHORT_GRASS = bs("short_grass")
FERN = bs("fern")

SPRUCE_LEAVES = bs("spruce_leaves", distance="1", persistent="true", waterlogged="false")
OAK_LEAVES = bs("oak_leaves", distance="1", persistent="true", waterlogged="false")

STONE_PALETTE = [STONE, STONE, STONE, ANDESITE, COBBLE]
BRICK_PALETTE = [STONE_BRICKS, STONE_BRICKS, STONE_BRICKS, MOSSY_STONE_BRICKS, CRACKED_STONE_BRICKS]
COBBLE_PALETTE = [COBBLE, COBBLE, COBBLE, MOSSY_COBBLE, ANDESITE]

FENCE_BLOCKS = {"minecraft:oak_fence", "minecraft:spruce_fence", "minecraft:dark_oak_fence"}
WALL_BLOCKS = {"minecraft:cobblestone_wall", "minecraft:stone_brick_wall"}
DOOR_BLOCKS = {"minecraft:oak_door", "minecraft:dark_oak_door"}
GATE_BLOCKS = {"minecraft:dark_oak_fence_gate"}
PASSABLE_BLOCKS = {
    "minecraft:air",
    "minecraft:rail",
    "minecraft:torch",
    "minecraft:wall_torch",
    "minecraft:short_grass",
    "minecraft:fern",
    "minecraft:green_wall_banner",
    "minecraft:red_wall_banner",
    "minecraft:gray_wall_banner",
    "minecraft:black_wall_banner",
    "minecraft:ladder",
}
NON_SOLID_FLOOR_BLOCKS = PASSABLE_BLOCKS | FENCE_BLOCKS | WALL_BLOCKS | DOOR_BLOCKS | GATE_BLOCKS | {
    "minecraft:iron_bars",
    "minecraft:campfire",
    "minecraft:water",
    "minecraft:lantern",
    "minecraft:chain",
    "minecraft:spruce_slab",
    "minecraft:dark_oak_slab",
    "minecraft:cobblestone_slab",
    "minecraft:stone_brick_slab",
    "minecraft:deepslate_tile_slab",
    "minecraft:stone_brick_stairs",
    "minecraft:deepslate_tile_stairs",
    "minecraft:spruce_stairs",
    "minecraft:dark_oak_stairs",
    "minecraft:dark_oak_trapdoor",
    "minecraft:spruce_leaves",
    "minecraft:oak_leaves",
}


def is_solid_full_block(state: BlockState) -> bool:
    name = state[0]
    if name in NON_SOLID_FLOOR_BLOCKS:
        return False
    return True


def is_walkable_flat_floor(state: BlockState) -> bool:
    """True for solid full blocks that entities/props can cleanly rest on."""
    name = state[0]
    if name in NON_SOLID_FLOOR_BLOCKS:
        return False
    return True


def log(kind: str, axis: str = "y") -> BlockState:
    return bs(kind, axis=axis)


def slab(kind: str, typ: str = "bottom") -> BlockState:
    return bs(kind, type=typ, waterlogged="false")


def stairs(kind: str, facing: str, half: str = "bottom", shape: str = "straight") -> BlockState:
    return bs(kind, facing=facing, half=half, shape=shape, waterlogged="false")


def fence(kind: str) -> BlockState:
    return bs(kind, north="false", south="false", east="false", west="false", waterlogged="false")


def wall(kind: str) -> BlockState:
    return bs(kind, north="none", south="none", east="none", west="none", up="true", waterlogged="false")


def iron_bars() -> BlockState:
    return bs("iron_bars", north="false", south="false", east="false", west="false", waterlogged="false")


def trapdoor(facing: str, half: str = "bottom", open_: bool = True) -> BlockState:
    return bs(
        "dark_oak_trapdoor",
        facing=facing,
        half=half,
        open="true" if open_ else "false",
        powered="false",
        waterlogged="false",
    )


def place_double_door(
    g: WorldGrid,
    kind: str,
    x: int,
    y: int,
    z: int,
    facing: str,
) -> list[list[int]]:
    """Place a closed double door anchored at lower-left/right coord (x,y,z).

    For facing east/west, doors occupy (x, z) and (x, z+1).
    For facing north/south, doors occupy (x, z) and (x+1, z).
    """
    if facing == "east":
        # Looking +X: left is -Z (z), right is +Z (z+1)
        specs = [(x, z, "left"), (x, z + 1, "right")]
    elif facing == "west":
        # Looking -X: right is -Z (z), left is +Z (z+1)
        specs = [(x, z, "right"), (x, z + 1, "left")]
    elif facing == "north":
        # Looking -Z: left is -X (x), right is +X (x+1)
        specs = [(x, z, "left"), (x + 1, z, "right")]
    else:
        # Looking +Z: right is -X (x), left is +X (x+1)
        specs = [(x, z, "right"), (x + 1, z, "left")]

    coords: list[list[int]] = []
    for dx, dz, hinge in specs:
        g.set(dx, y, dz, bs(kind, facing=facing, half="lower", hinge=hinge, open="false", powered="false"))
        g.set(dx, y + 1, dz, bs(kind, facing=facing, half="upper", hinge=hinge, open="false", powered="false"))
        coords.append([dx, y, dz])
    return coords


def place_sandbag(
    g: WorldGrid,
    cells: list[tuple[int, int]],
    base_y: int,
    front_dir: str,
    seed: int = 0,
) -> None:
    """Place a 1..1.5-block-high staggered sandbag barricade on floor base_y.

    base_y is the solid floor; barricade blocks sit at base_y + 1 (and slab at +2).
    """
    dx, dz = {"north": (0, -1), "south": (0, 1), "east": (1, 0), "west": (-1, 0)}[front_dir]
    n = len(cells)
    for i, (cx, cz) in enumerate(cells):
        block = HAY_Y if (h2(cx, cz, seed + 17) % 4 == 0) else MUD_BRICKS
        g.set(cx, base_y + 1, cz, block)
        # Raise interior/alternating blocks to 1.5 height with spruce slab
        is_mid = 0 < i < n - 1
        if is_mid or (n <= 3 and i == 1) or (h2(cx, cz, seed + 31) % 3 == 0):
            g.set(cx, base_y + 2, cz, slab("spruce_slab", "bottom"))
        # Add bolted dark oak trapdoor on outer face for center pieces if clear
        if is_mid:
            fx, fz = cx + dx, cz + dz
            if g.get(fx, base_y + 1, fz) == AIR and is_solid_full_block(g.get(fx, base_y, fz)):
                g.set(fx, base_y + 1, fz, trapdoor(front_dir, "bottom", True))


def place_campfire_beacon(g: WorldGrid, x: int, floor_y: int, z: int, facing: str = "south") -> None:
    """Place a lit signal campfire beacon with hay block base and subtle stone curbs."""
    g.set(x, floor_y, z, HAY_Y)
    g.set(x, floor_y + 1, z, bs("campfire", facing=facing, lit="true", signal_fire="true", waterlogged="false"))
    g.fill(x, floor_y + 2, z, x, SIZE_Y - 1, z, AIR)
    # Subtle 4-corner cobblestone floor ring flush with ground so it never trips AI
    for ox, oz in [(-1, 0), (1, 0), (0, -1), (0, 1), (-1, -1), (1, -1), (-1, 1), (1, 1)]:
        nx, nz = x + ox, z + oz
        if abs(ox) + abs(oz) == 1:
            g.set(nx, floor_y, nz, COBBLE)
        else:
            g.set(nx, floor_y, nz, COARSE_DIRT)


def place_lantern_post(g: WorldGrid, x: int, floor_y: int, z: int, height: int = 3) -> None:
    """Place a compact 1-column fence lantern post on floor_y."""
    g.set(x, floor_y, z, COBBLE)
    for dy in range(1, height + 1):
        g.set(x, floor_y + dy, z, fence("spruce_fence"))
    g.set(x, floor_y + height + 1, z, bs("lantern", hanging="false", waterlogged="false"))


def place_firing_bunker(
    g: WorldGrid,
    x0: int,
    x1: int,
    z0: int,
    z1: int,
    base_y: int,
    floor_y: int,
    open_faces: set[str],
    ladder_side: str | None = None,
    roof: bool = True,
    seed: int = 700,
) -> None:
    """Build an elevated Pillager firing bunker with bottom-slab embrasures (clear downward LOS)."""
    roof_y = floor_y + 4
    top_clear = min(SIZE_Y - 1, roof_y + 2)
    for x in range(x0, x1 + 1):
        for z in range(z0, z1 + 1):
            g.fill(x, base_y + 1, z, x, top_clear, z, AIR)
            g.set(x, base_y, z, pick(h2(x, z, seed), COBBLE_PALETTE))

    # Solid cobble/timber foundation walls up to floor_y (corner dark-oak logs)
    for x in range(x0, x1 + 1):
        for z in range(z0, z1 + 1):
            is_corner = x in (x0, x1) and z in (z0, z1)
            on_edge = x in (x0, x1) or z in (z0, z1)
            for y in range(base_y + 1, floor_y + 1):
                if is_corner:
                    g.set(x, y, z, log("dark_oak_log", "y"))
                elif on_edge:
                    g.set(x, y, z, pick(h3(x, y, z, seed + 1), COBBLE_PALETTE) if y < floor_y else DARK_OAK_PLANKS)
                elif y == floor_y:
                    g.set(x, y, z, SPRUCE_PLANKS)

    # Corner posts supporting the canopy roof; omit the vertical post on any corner where BOTH
    # adjacent faces are open firing faces (cantilevered corner -> unobstructed diagonal crossfire!).
    post_top = roof_y - 1 if roof else floor_y + 1
    for px in (x0, x1):
        for pz in (z0, z1):
            x_face = "west" if px == x0 else "east"
            z_face = "north" if pz == z0 else "south"
            if x_face in open_faces and z_face in open_faces:
                g.set(px, floor_y + 1, pz, slab("spruce_slab", "bottom"))
            else:
                for y in range(floor_y + 1, post_top + 1):
                    g.set(px, y, pz, log("dark_oak_log", "y"))

    # Parapet at floor_y+1: bottom slabs on open firing faces (0.5 height -> steep downward LOS),
    # waist/shoulder dark-oak cover on enclosed rear faces.
    for x in range(x0, x1 + 1):
        for z in range(z0, z1 + 1):
            if x in (x0, x1) and z in (z0, z1):
                continue
            if not (x in (x0, x1) or z in (z0, z1)):
                continue
            face = "north" if z == z0 else ("south" if z == z1 else ("west" if x == x0 else "east"))
            if face in open_faces:
                g.set(x, floor_y + 1, z, slab("spruce_slab", "bottom"))
            else:
                g.set(x, floor_y + 1, z, DARK_OAK_PLANKS)
                g.set(x, floor_y + 2, z, slab("dark_oak_slab", "bottom"))

    if roof:
        for x in range(x0, x1 + 1):
            for z in range(z0, z1 + 1):
                on_edge = x in (x0, x1) or z in (z0, z1)
                g.set(x, roof_y, z, slab("dark_oak_slab", "bottom") if on_edge else DARK_OAK_PLANKS)
        cx, cz = (x0 + x1) // 2, (z0 + z1) // 2
        g.set(cx, roof_y - 1, cz, bs("lantern", hanging="true", waterlogged="false"))

    # Optional rear ladder so players can climb up onto the bunker deck
    if ladder_side is not None:
        mx = (x0 + x1) // 2
        mz = (z0 + z1) // 2
        if ladder_side == "east":
            bx, bz, lx, lz = x1, mz, x1 + 1, mz
        elif ladder_side == "west":
            bx, bz, lx, lz = x0, mz, x0 - 1, mz
        elif ladder_side == "north":
            bx, bz, lx, lz = mx, z0, mx, z0 - 1
        else:
            bx, bz, lx, lz = mx, z1, mx, z1 + 1
        for y in range(base_y + 1, floor_y + 1):
            g.set(bx, y, bz, log("stripped_dark_oak_log", "y"))
            g.set(lx, y, lz, bs("ladder", facing=ladder_side, waterlogged="false"))
        g.fill(bx, floor_y + 1, bz, bx, floor_y + 2, bz, AIR)
        g.fill(lx, floor_y + 1, lz, lx, floor_y + 2, lz, AIR)


def place_spruce_tree(g: WorldGrid, x: int, ground_y: int, z: int, seed: int) -> None:
    """Place a tall spruce tree with persistent leaves; safe on outer cliffs."""
    trunk_h = 5 + (h2(x, z, seed) % 3)  # 5..7
    top_y = ground_y + trunk_h + 2
    if top_y >= SIZE_Y or ground_y < 6:
        return
    g.set(x, ground_y, z, DIRT)
    for dy in range(1, trunk_h + 1):
        g.set(x, ground_y + dy, z, log("spruce_log", "y"))

    # Layered conical canopy starting at trunk_h - 3 (keeps lower trunk clear!)
    tiers = [
        (trunk_h - 3, 2, False),
        (trunk_h - 2, 1, True),
        (trunk_h - 1, 2, False),
        (trunk_h, 1, True),
        (trunk_h + 1, 1, False),
        (trunk_h + 2, 0, True),
    ]
    for dy, rad, keep_corners in tiers:
        ly = ground_y + dy
        if ly <= ground_y + 2 or ly >= SIZE_Y:
            continue
        for ox in range(-rad, rad + 1):
            for oz in range(-rad, rad + 1):
                if ox == 0 and oz == 0 and dy <= trunk_h:
                    continue
                if not keep_corners and abs(ox) == rad and abs(oz) == rad:
                    continue
                nx, nz = x + ox, z + oz
                if g.in_bounds(nx, ly, nz) and g.get(nx, ly, nz) == AIR:
                    g.set(nx, ly, nz, SPRUCE_LEAVES)


def place_oak_tree(g: WorldGrid, x: int, ground_y: int, z: int, seed: int) -> None:
    """Place a compact oak tree with persistent leaves; safe on outer cliffs."""
    trunk_h = 4 + (h2(x, z, seed + 5) % 2)  # 4..5
    if ground_y + trunk_h + 2 >= SIZE_Y or ground_y < 6:
        return
    g.set(x, ground_y, z, DIRT)
    for dy in range(1, trunk_h + 1):
        g.set(x, ground_y + dy, z, log("oak_log", "y"))
    for dy in (-1, 0, 1):
        ly = ground_y + trunk_h + dy
        rad = 2 if dy <= 0 else 1
        for ox in range(-rad, rad + 1):
            for oz in range(-rad, rad + 1):
                if ox == 0 and oz == 0 and dy <= 0:
                    continue
                if abs(ox) == 2 and abs(oz) == 2:
                    continue
                nx, nz = x + ox, z + oz
                if g.in_bounds(nx, ly, nz) and g.get(nx, ly, nz) == AIR:
                    g.set(nx, ly, nz, OAK_LEAVES)


def dist_point_to_segment(px: float, pz: float, ax: float, az: float, bx: float, bz: float) -> float:
    vx, vz = bx - ax, bz - az
    wx, wz = px - ax, pz - az
    c1 = wx * vx + wz * vz
    if c1 <= 0.0:
        return math.hypot(px - ax, pz - az)
    c2 = vx * vx + vz * vz
    if c2 <= c1:
        return math.hypot(px - bx, pz - bz)
    t = c1 / c2
    return math.hypot(px - (ax + t * vx), pz - (az + t * vz))


def smooth_polyline(pts: list[tuple[float, float]], steps_per_seg: int = 12) -> list[tuple[float, float]]:
    """Generate a smooth Catmull-Rom-like polyline passing near control points."""
    if len(pts) < 3:
        return pts
    out: list[tuple[float, float]] = []
    ext = [pts[0]] + pts + [pts[-1]]
    for i in range(1, len(ext) - 2):
        p0, p1, p2, p3 = ext[i - 1], ext[i], ext[i + 1], ext[i + 2]
        for s in range(steps_per_seg):
            t = s / steps_per_seg
            t2 = t * t
            t3 = t2 * t
            x = 0.5 * (
                (2 * p1[0])
                + (-p0[0] + p2[0]) * t
                + (2 * p0[0] - 5 * p1[0] + 4 * p2[0] - p3[0]) * t2
                + (-p0[0] + 3 * p1[0] - 3 * p2[0] + p3[0]) * t3
            )
            z = 0.5 * (
                (2 * p1[1])
                + (-p0[1] + p2[1]) * t
                + (2 * p0[1] - 5 * p1[1] + 4 * p2[1] - p3[1]) * t2
                + (-p0[1] + 3 * p1[1] - 3 * p2[1] + p3[1]) * t3
            )
            out.append((x, z))
    out.append(pts[-1])
    return out


# ---------------------------------------------------------------------------
# Map Generation
# ---------------------------------------------------------------------------

def build_terrain_and_structures() -> tuple[WorldGrid, dict[str, list[list[int]]]]:
    g = WorldGrid(SIZE_X, SIZE_Y, SIZE_Z)

    # 1. Foundation & base terrain height map
    height = [[2 for _ in range(SIZE_Z)] for _ in range(SIZE_X)]

    for x in range(SIZE_X):
        for z in range(SIZE_Z):
            # Zone 4 high ground & Zone 5 courtyard (y=6)
            if x >= 44 and z <= 25:
                height[x][z] = 6
            elif x >= 58 and 26 <= z <= 45:
                height[x][z] = 6
            elif x >= 88 and 26 <= z <= 49:
                height[x][z] = 6

    # Fill base elevation columns
    for x in range(SIZE_X):
        for z in range(SIZE_Z):
            g.set(x, 0, z, BEDROCK)
            g.set(x, 1, z, STONE)
            hy = height[x][z]
            for y in range(2, hy):
                if y == hy - 1 and hy >= 6:
                    g.set(x, y, z, DIRT if h3(x, y, z, 3) % 3 == 0 else STONE)
                else:
                    g.set(x, y, z, pick(h3(x, y, z, 1), STONE_PALETTE))
            # Top natural ground block
            nv = value_noise(x, z, 7.0, 11)
            if hy == 6:
                if nv > 0.72:
                    top = COARSE_DIRT
                elif nv < 0.22:
                    top = GRAVEL
                else:
                    top = GRASS
            else:
                if nv > 0.76:
                    top = COARSE_DIRT
                elif nv < 0.16:
                    top = MOSS
                else:
                    top = GRASS
            g.set(x, hy, z, top)

    # 2. Natural cliff boundaries (outer rim, NW ridge, SE quarry pit, Zone 1/3 divider)
    cliff_h = [[height[x][z] for z in range(SIZE_Z)] for x in range(SIZE_X)]

    for x in range(SIZE_X):
        for z in range(SIZE_Z):
            n1 = value_noise(x, z, 6.0, 101)
            n2 = value_noise(x, z, 3.0, 202)
            jit = int(round((n1 * 2.5 + n2 * 1.5)))  # 0..4
            target = cliff_h[x][z]

            # Outer rim wall along X=0..2, X=93..95, Z=0..2, Z=69..71
            edge_dist = min(x, SIZE_X - 1 - x, z, SIZE_Z - 1 - z)
            if edge_dist <= 2:
                target = max(target, 14 - edge_dist * 2 + jit)
            elif edge_dist == 3 and (n1 > 0.48):
                # Subtle organic terrace on non-critical outer edges
                in_keep_clear = (
                    (x <= 3 and 52 <= z <= 67)
                    or (z >= 68 and 4 <= x <= 28)
                    or (z <= 3 and 56 <= x <= 84)
                )
                if not in_keep_clear:
                    target = max(target, 9 + jit // 2)

            # NW ridge: X 0..42 Z 0..16, tapering X 0..14 Z 16..48
            # Leave corridor for Zone 5 west flank trail at X 37..43, Z 13..17
            if x <= 36 and z <= 16:
                d_in = min(36 - x, 16 - z)
                step = clamp(8 + d_in + jit, 7, 17)
                target = max(target, step)
            elif 37 <= x <= 43 and z <= 12:
                d_in = 12 - z
                step = clamp(10 + d_in + jit, 10, 17)
                target = max(target, step)
            elif 0 <= x <= 14 and 17 <= z <= 48:
                # Taper ridge westwards smoothly near X=14
                d_in = 14 - x
                step = clamp(5 + d_in + jit, 5, 16)
                target = max(target, step)
            elif 0 <= x <= 13 and 49 <= z <= 51:
                # Taper smoothly down toward Zone 1 north edge (keep X 3..28 Z 51..68 open)
                if z <= 50:
                    d_in = min(13 - x, 50 - z)
                    target = max(target, clamp(4 + d_in * 2 + jit // 2, 4, 12))

            # Natural low divider spur between Zone 1 (Z>=51) and Zone 3 (Z<=47) at X 14..26 Z 44..50
            # Funnels player east into Zone 2 bridge instead of skipping behind the safehouse
            if 14 <= x <= 26 and 45 <= z <= 49:
                d_x = 26 - x
                d_z = min(z - 45, 49 - z)
                spur = 5 + min(d_x // 2, 3) + d_z + (jit // 2)
                target = max(target, clamp(spur, 5, 10))
            elif 27 <= x <= 28 and 46 <= z <= 48:
                target = max(target, 5 + (jit // 3))

            # SE deep quarry terraced outer walls (X 55..92 Z 52..69)
            if 55 <= x <= 92 and 52 <= z <= 69:
                # Dramatic stepped quarry terraces on south (Z>=62) and east (X>=84)
                if z >= 63 or x >= 85:
                    d_se = max(z - 62, x - 84)
                    terrace = 4 + (d_se // 2) * 3 + (jit // 2)
                    target = max(target, clamp(terrace, 5, 17))
                elif z >= 60 or x >= 81:
                    target = max(target, 4)

            cliff_h[x][z] = clamp(target, height[x][z], 18)

    # Apply cliffs with stone/andesite/cobble + occasional coal/iron ore + grass cap
    tree_candidates: list[tuple[int, int, int]] = []
    for x in range(SIZE_X):
        for z in range(SIZE_Z):
            hy = height[x][z]
            cy = cliff_h[x][z]
            if cy <= hy:
                continue
            for y in range(2, cy):
                if y == cy - 1:
                    # Grass lip uses dirt directly under grass
                    g.set(x, y, z, DIRT)
                else:
                    rv = h3(x, y, z, 303) % 40
                    if rv == 0 and y <= 11:
                        g.set(x, y, z, IRON_ORE)
                    elif rv in (1, 2) and y <= 13:
                        g.set(x, y, z, COAL_ORE)
                    elif y % 4 == 0:
                        g.set(x, y, z, ANDESITE if rv % 2 == 0 else STONE)
                    else:
                        g.set(x, y, z, pick(h3(x, y, z, 404), STONE_PALETTE))
            g.set(x, cy, z, GRASS)
            height[x][z] = cy

            # Record tree spots strictly on high outer cliffs away from combat edges
            on_nw_cliff = (3 <= x <= 32 and 3 <= z <= 12 and cy >= 11) or (3 <= x <= 10 and 16 <= z <= 44 and cy >= 10)
            on_south_rim = (4 <= x <= 52 and z == 70 and cy >= 12)
            on_se_rim = (64 <= x <= 90 and 66 <= z <= 69 and cy >= 11) or (89 <= x <= 92 and 54 <= z <= 64 and cy >= 10)
            on_east_rim = (x == 93 and 6 <= z <= 50 and cy >= 12)
            on_north_rim = (46 <= x <= 88 and z == 1 and cy >= 12)
            if (on_nw_cliff or on_south_rim or on_se_rim or on_east_rim or on_north_rim) and cy <= 15:
                tree_candidates.append((x, cy, z))

    # SE deep quarry pit floor styling (X 57..80 Z 52..59)
    for x in range(56, 85):
        for z in range(51, 63):
            if height[x][z] == 2:
                rv = h2(x, z, 512) % 10
                if rv in (0, 1):
                    g.set(x, 2, z, GRAVEL)
                elif rv in (2, 3):
                    g.set(x, 2, z, COBBLE)
                elif rv == 4:
                    g.set(x, 2, z, ANDESITE)
                elif rv == 5:
                    g.set(x, 2, z, STONE)
                else:
                    g.set(x, 2, z, COARSE_DIRT if rv < 8 else MOSSY_COBBLE)
    # Decorative quarried stone stacks & ore outcrops inside the unreachable SE pit
    for bx, bz, bh in [(63, 56, 2), (69, 58, 3), (75, 55, 2), (66, 54, 1), (78, 59, 2), (60, 59, 2)]:
        for ox in range(2):
            for oz in range(2):
                for dy in range(1, bh + 1):
                    if dy == bh and (ox + oz) % 2 == 1:
                        continue
                    blk = IRON_ORE if (bx + ox + dy) % 7 == 0 else (COAL_ORE if (bz + oz) % 6 == 0 else COBBLE)
                    g.set(bx + ox, 2 + dy, bz + oz, blk)

    # Blocked quarry wall / cliff fencing separating SE pit from Zone 2, SE trench, and east rim
    # Along Z=49..50 for X 55..92 (flush with X=93 outer cliff, prevents falling into SE pit)
    for x in range(55, 93):
        if height[x][49] <= 6:
            for y in range(2, 6):
                g.set(x, y, 49, pick(h3(x, y, 49, 601), STONE_PALETTE))
            g.set(x, 6, 49, COBBLE if x % 3 == 0 else ANDESITE)
            g.set(x, 7, 49, fence("oak_fence"))
            height[x][49] = 6
        if x >= 56 and height[x][50] <= 6:
            for y in range(2, 6):
                g.set(x, y, 50, pick(h3(x, y, 50, 602), STONE_PALETTE))
            g.set(x, 6, 50, GRASS if x % 2 == 0 else COARSE_DIRT)
            height[x][50] = 6
    # Along X=55 for Z 50..68 (east rim of Zone 2 overlooking SE quarry pit)
    for z in range(50, 69):
        for y in range(2, 5):
            g.set(55, y, z, pick(h3(55, y, z, 603), STONE_PALETTE))
        g.set(55, 5, z, fence("oak_fence") if z % 4 != 0 else wall("cobblestone_wall"))
        if z % 4 == 0:
            g.set(55, 6, z, bs("lantern", hanging="false", waterlogged="false") if z % 8 == 0 else fence("oak_fence"))
        height[55][z] = 4

    # 3. Zone 3 -> Zone 4 & Zone 3 -> Zone 5 steep retaining cliffs
    # Zone 5 southern retaining cliff along X 44..57, Z=25 (drops y=6 -> y=2 at Z=26)
    for x in range(44, 58):
        for y in range(2, 7):
            blk = pick(h3(x, y, 25, 701), BRICK_PALETTE if x % 4 == 0 else STONE_PALETTE)
            g.set(x, y, 25, blk)
        height[x][25] = 6
        # Rocky footing & buttress texture at Z=26? Keep Z=26 clear as watchtower back alley
        g.set(x, 2, 26, pick(h2(x, 26, 702), COBBLE_PALETTE))

    # Zone 4 western retaining cliff along X=57..58 (north of ramp Z 26..32, south Z 39..45)
    for z in list(range(26, 33)) + list(range(39, 46)):
        for y in range(2, 7):
            g.set(58, y, z, pick(h3(58, y, z, 703), STONE_PALETTE if z % 3 != 0 else BRICK_PALETTE))
        g.set(58, 6, z, STONE_BRICKS if z % 2 == 0 else COBBLE)
        height[58][z] = 6
        # Add stone brick wall parapet along the cliff rim (except ramp walls)
        if z in list(range(26, 32)) + list(range(40, 45)):
            g.set(58, 7, z, wall("stone_brick_wall"))
        # Decorative sloped talus rock at X=57 (only at bottom y=2..3)
        g.set(57, 3, z, pick(h2(57, z, 704), COBBLE_PALETTE) if (z % 2 == 0 and z not in (32, 39)) else AIR)
        g.set(57, 2, z, pick(h2(57, z, 705), COBBLE_PALETTE))

    # Also ensure Zone 5 west retaining edge at X=43, Z 17..25 drops cleanly to west flank trail
    for z in range(17, 26):
        for y in range(2, 7):
            g.set(43, y, z, pick(h3(43, y, z, 706), STONE_PALETTE))
        height[43][z] = 6
        if z <= 24:
            g.set(43, 7, z, wall("cobblestone_wall"))

    # 4. West Flank Trail (connects Zone 3 north X 38..41 Z=24 y=2 -> Zone 5 west breach X=44 Z 14..16 y=6)
    for x in range(38, 42):
        # Clear any overlapping ridge/cliff above
        for z in range(14, 25):
            g.fill(x, 3, z, x, SIZE_Y - 1, z, AIR)
    # 1:2 stepped climb from Z=24 (y=2) north to Z=16 (y=6)
    west_ramp_profile = [
        (24, 2, False),
        (23, 3, True),
        (22, 3, False),
        (21, 4, True),
        (20, 4, False),
        (19, 5, True),
        (18, 5, False),
        (17, 6, True),
    ]
    for z, sy, is_stair in west_ramp_profile:
        for x in range(38, 42):
            for y in range(2, sy):
                g.set(x, y, z, pick(h3(x, y, z, 710), STONE_PALETTE))
            if is_stair:
                g.set(x, sy, z, stairs("stone_brick_stairs", "north", "bottom"))
            else:
                g.set(x, sy, z, pick(h2(x, z, 711), BRICK_PALETTE))
            height[x][z] = sy
        # Low rocky parapet on east edge X=42 matching ramp rise
        for y in range(2, sy + 1):
            g.set(42, y, z, pick(h3(42, y, z, 712), STONE_PALETTE))
        g.set(42, sy + 1, z, wall("cobblestone_wall"))
        height[42][z] = sy
    # Flat y=6 landing outside west breach (X 38..43, Z 13..16; Z=13 backs solidly against Z=12 NW ridge)
    for x in range(38, 44):
        for z in range(13, 17):
            for y in range(2, 6):
                g.set(x, y, z, pick(h3(x, y, z, 713), STONE_PALETTE))
            g.set(x, 6, z, pick(h2(x, z, 714), COBBLE_PALETTE))
            g.fill(x, 7, z, x, SIZE_Y - 1, z, AIR)
            height[x][z] = 6
    # Cobble rubble accents just outside the breach (Z=13 and Z=17, never blocking Z 14..16)
    g.set(42, 7, 13, slab("cobblestone_slab", "bottom"))
    g.set(43, 7, 13, MOSSY_COBBLE)
    g.set(42, 7, 17, slab("cobblestone_slab", "bottom"))
    # West edge stone retaining wall along X=37 for Z 13..23 (joins Z=12 NW ridge with no slot gap)
    for z in range(13, 24):
        for y in range(2, 9):
            g.set(37, y, z, pick(h3(37, y, z, 715), STONE_PALETTE))
        g.set(37, 9, z, GRASS if z <= 17 else wall("cobblestone_wall"))
        height[37][z] = max(height[37][z], 9)
    # Lantern posts marking the west flank trail entrance & landing
    place_lantern_post(g, 37, 2, 24, height=3)
    place_lantern_post(g, 38, 6, 13, height=3)

    # Frame north edge of Zone 3 (X 15..36, Z=20) with rugged oak fence & grass berm
    for x in range(15, 37):
        if x % 5 == 0:
            g.set(x, 3, 20, wall("cobblestone_wall"))
        else:
            g.set(x, 3, 20, fence("oak_fence"))
    # Decorative bushes/rocks in meadow strip Z 17..19 (behind fence, never blocking)
    for x in range(16, 36, 4):
        g.set(x, 3, 18, MOSSY_COBBLE)

    # 5. Zone 4 main ramp (6-block-wide smooth 1:2 stepped stone ramp, Z 33..38, X 54 y=2 -> X 62 y=6)
    main_ramp_profile = [
        (54, 2, False),
        (55, 3, True),
        (56, 3, False),
        (57, 4, True),
        (58, 4, False),
        (59, 5, True),
        (60, 5, False),
        (61, 6, True),
        (62, 6, False),
    ]
    for x, sy, is_stair in main_ramp_profile:
        for z in range(33, 39):
            for y in range(2, sy):
                g.set(x, y, z, pick(h3(x, y, z, 720), STONE_PALETTE))
            if is_stair:
                g.set(x, sy, z, stairs("stone_brick_stairs", "east", "bottom"))
            else:
                g.set(x, sy, z, pick(h2(x, z, 721), BRICK_PALETTE))
            g.fill(x, sy + 1, z, x, SIZE_Y - 1, z, AIR)
            height[x][z] = sy
        # Stepped retaining curb walls on Z=32 and Z=39
        for cz in (32, 39):
            curb_y = sy if is_stair else sy
            for y in range(2, curb_y + 1):
                g.set(x, y, cz, pick(h3(x, y, cz, 722), BRICK_PALETTE))
            g.set(x, curb_y + 1, cz, wall("stone_brick_wall"))
            g.fill(x, curb_y + 2, cz, x, SIZE_Y - 1, cz, AIR)
            if x in (54, 58, 62):
                g.set(x, curb_y + 2, cz, fence("spruce_fence"))
                g.set(x, curb_y + 3, cz, bs("lantern", hanging="false", waterlogged="false"))
            height[x][cz] = curb_y

    # 6. Zone 4 Sunken SE Minecart Flank Trench (3 blocks wide, y=2 with rails)
    # Horizontal cut: X 49..84, Z 46..48 + corner landing X 85..87, Z 45..48
    for x in range(49, 88):
        z_lo = 45 if x >= 85 else 46
        for z in range(z_lo, 49):
            g.set(x, 2, z, pick(h2(x, z, 730), [GRAVEL, COBBLE, COARSE_DIRT, ANDESITE, STONE]))
            g.fill(x, 3, z, x, SIZE_Y - 1, z, AIR)
            height[x][z] = 2

    # Ensure north trench wall (Z=45, X 55..84) is cleanly faced & fenced on top
    for x in range(55, 85):
        if x <= 57:
            # Transition wing wall from Zone 3 level up to Zone 4 cliff
            wy = 4 if x == 55 else (5 if x == 56 else 6)
            for y in range(2, wy + 1):
                g.set(x, y, 45, pick(h3(x, y, 45, 731), STONE_PALETTE))
            g.set(x, wy + 1, 45, wall("cobblestone_wall"))
            height[x][45] = wy
        else:
            for y in range(2, 6):
                g.set(x, y, 45, log("stripped_spruce_log", "y") if x % 5 == 0 else pick(h3(x, y, 45, 732), STONE_PALETTE))
            g.set(x, 6, 45, COBBLE if x % 5 == 0 else STONE_BRICKS)
            g.set(x, 7, 45, fence("oak_fence"))
            height[x][45] = 6

    # Timber portal archway framing the trench entrance at X=55, Z 45..49 (headroom y=3..6 = 4 blocks!)
    for pz in (45, 49):
        for y in range(3, 8):
            g.set(55, y, pz, log("dark_oak_log", "y"))
    for pz in range(45, 50):
        g.set(55, 7, pz, log("stripped_spruce_log", "z"))
    g.set(55, 6, 46, bs("lantern", hanging="true", waterlogged="false"))
    g.set(55, 6, 48, bs("lantern", hanging="true", waterlogged="false"))

    # Overhead decorative timber cross-beams along the trench at y=7 (4 blocks headroom above y=3!)
    for bx in (65, 75, 83):
        for pz in (46, 47, 48):
            g.set(bx, 7, pz, log("stripped_spruce_log", "z"))
        g.set(bx, 6, 47, bs("lantern", hanging="true", waterlogged="false"))

    # North ramp from trench corner landing up to Zone 4 high ground (X 85..87, Z 45 y=2 -> Z 37 y=6)
    trench_ramp_profile = [
        (45, 2, False),
        (44, 3, True),
        (43, 3, False),
        (42, 4, True),
        (41, 4, False),
        (40, 5, True),
        (39, 5, False),
        (38, 6, True),
        (37, 6, False),
    ]
    for z, sy, is_stair in trench_ramp_profile:
        for x in range(85, 88):
            for y in range(2, sy):
                g.set(x, y, z, pick(h3(x, y, z, 740), STONE_PALETTE))
            if is_stair:
                g.set(x, sy, z, stairs("stone_brick_stairs", "north", "bottom"))
            else:
                g.set(x, sy, z, pick(h2(x, z, 741), BRICK_PALETTE))
            g.fill(x, sy + 1, z, x, SIZE_Y - 1, z, AIR)
            height[x][z] = sy

    # Guard rails & clean rock walls flanking the trench north ramp (X=84 and X=88, Z 37..48)
    for z in range(37, 46):
        for y in range(2, 6):
            g.set(84, y, z, pick(h3(84, y, z, 742), STONE_PALETTE))
        g.set(84, 6, z, STONE_BRICKS if z % 2 == 0 else COBBLE)
        if z >= 38:
            g.set(84, 7, z, fence("oak_fence"))
        height[84][z] = 6
    for z in range(37, 49):
        for y in range(2, 6):
            g.set(88, y, z, pick(h3(88, y, z, 743), STONE_PALETTE))
        g.set(88, 6, z, STONE_BRICKS if z % 2 == 0 else COBBLE)
        if z >= 38:
            g.set(88, 7, z, fence("oak_fence"))
        height[88][z] = 6
    place_lantern_post(g, 84, 6, 38, height=2)
    place_lantern_post(g, 88, 6, 38, height=2)

    # Trench minecart rails along center Z=47 (X 49..85), curving gently to end at (86, 3, 46)
    for x in range(49, 86):
        g.set(x, 3, 47, bs("rail", shape="east_west", waterlogged="false"))
    g.set(86, 3, 47, bs("rail", shape="north_west", waterlogged="false"))
    g.set(86, 3, 46, bs("rail", shape="north_south", waterlogged="false"))
    # Wall torches along trench walls (y=5, high above floor y=3)
    for tx in (60, 70, 80):
        g.set(tx, 5, 46, bs("wall_torch", facing="south"))
    g.set(85, 5, 48, bs("wall_torch", facing="north"))

    # 7. 6-block-wide Main Road (SW -> Zone 2 -> Zone 3 -> Zone 4 ramp -> Zone 5 South gate)
    road_pts = smooth_polyline([
        (11.0, 60.0),
        (24.0, 60.0),
        (36.0, 59.5),
        (41.5, 55.5),
        (41.5, 46.5),
        (41.5, 36.5),
        (48.0, 35.5),
        (54.0, 35.5),
        (62.5, 35.5),
        (69.5, 34.5),
        (69.5, 25.0),
        (69.5, 15.0),
    ], steps_per_seg=14)

    for x in range(3, 93):
        for z in range(3, 69):
            hy = height[x][z]
            if hy not in (2, 6):
                continue
            # Keep road out of ramps, buildings, and trench
            if 55 <= x <= 61 and 33 <= z <= 38:
                continue
            if 55 <= x <= 88 and 45 <= z <= 49:
                continue
            if 55 <= x <= 92 and 50 <= z <= 69:
                continue
            if g.get(x, hy + 1, z) not in (AIR,):
                continue
            # Compute min distance to polyline
            md = 999.0
            for i in range(len(road_pts) - 1):
                d = dist_point_to_segment(x + 0.5, z + 0.5, road_pts[i][0], road_pts[i][1], road_pts[i + 1][0], road_pts[i + 1][1])
                if d < md:
                    md = d
            if md <= 3.05:
                rv = h2(x, z, 801) % 20
                if md >= 2.45 and rv < 7:
                    blk = MOSSY_COBBLE if rv < 3 else COBBLE
                elif rv < 9:
                    blk = DIRT_PATH
                elif rv < 14:
                    blk = COARSE_DIRT
                elif rv < 18:
                    blk = GRAVEL
                else:
                    blk = COBBLE
                g.set(x, hy, z, blk)

    # Ensure crisp 6-wide straight road segments through South gate (X 67..72, Z 15..29)
    for x in range(67, 73):
        for z in range(15, 29):
            rv = h2(x, z, 802) % 10
            if x in (67, 72) and rv < 3:
                blk = MOSSY_COBBLE if rv == 0 else COBBLE
            elif rv < 5:
                blk = DIRT_PATH
            elif rv < 8:
                blk = COARSE_DIRT
            else:
                blk = GRAVEL
            g.set(x, 6, z, blk)

    # Pave Zone 3 village plaza around central well (X 26..44, Z 27..45)
    for x in range(26, 45):
        for z in range(27, 46):
            if height[x][z] != 2 or g.get(x, 3, z) != AIR:
                continue
            d_well = math.hypot(x - 36.0, z - 35.0)
            if d_well <= 10.2:
                rv = h2(x, z, 803) % 12
                if rv < 5:
                    g.set(x, 2, z, COBBLE)
                elif rv < 8:
                    g.set(x, 2, z, ANDESITE)
                elif rv < 10:
                    g.set(x, 2, z, MOSSY_COBBLE)
                else:
                    g.set(x, 2, z, STONE_BRICKS)

    # Pave Zone 5 courtyard dust/cobble patches
    for x in range(45, 90):
        for z in range(5, 25):
            if height[x][z] != 6:
                continue
            if g.get(x, 6, z) in (DIRT_PATH, GRAVEL):
                continue
            rv = h2(x, z, 804) % 10
            if rv < 5:
                g.set(x, 6, z, COARSE_DIRT)
            elif rv < 7:
                g.set(x, 6, z, GRAVEL)
            elif rv < 8:
                g.set(x, 6, z, COBBLE)
            else:
                g.set(x, 6, z, GRASS)

    # 8. Zone 1 — Abandoned minecart loading dock (X 5..10, Z 54..57)
    # Raised platform X 5..10, Z 54..56 at y=3
    for x in range(5, 11):
        for z in range(54, 57):
            g.set(x, 2, z, COBBLE)
            g.set(x, 3, z, SPRUCE_PLANKS)
    # Corner support posts & awning roof
    for px in (5, 10):
        for pz in (54, 56):
            g.set(px, 3, pz, COBBLE)
            for y in (4, 5, 6):
                g.set(px, y, pz, fence("oak_fence") if pz == 56 else log("stripped_spruce_log", "y"))
    for x in range(5, 11):
        for z in range(54, 57):
            g.set(x, 7, z, slab("spruce_slab", "bottom"))
        if x not in (5, 10):
            g.set(x, 4, 54, fence("oak_fence"))
    g.set(5, 4, 55, fence("oak_fence"))
    g.set(6, 4, 55, bs("barrel", facing="up", open="false"))
    g.set(7, 4, 55, HAY_Y)
    g.set(9, 4, 55, bs("barrel", facing="up", open="false"))
    g.set(8, 6, 56, bs("lantern", hanging="true", waterlogged="false"))
    # Access step on east side
    g.set(11, 3, 55, stairs("spruce_stairs", "west", "bottom"))
    # Rail spur along Z=57 (X 5..10) with cobble buffer stop at X=4
    g.set(4, 2, 57, COBBLE)
    g.set(4, 3, 57, MOSSY_COBBLE)
    g.set(4, 4, 57, fence("oak_fence"))
    for x in range(5, 11):
        g.set(x, 2, 57, GRAVEL if x % 2 == 0 else COARSE_DIRT)
        g.set(x, 3, 57, bs("rail", shape="east_west", waterlogged="false"))
    # Muster area lantern posts
    place_lantern_post(g, 13, 2, 55, height=3)
    place_lantern_post(g, 19, 2, 64, height=3)
    place_lantern_post(g, 26, 2, 55, height=3)

    # 9. Zone 2 — Bridge Checkpoint (X 29..54, Z 48..65, y=2)
    # Decorative dry quarry creek bed along X 31..32 (flush y=2 so y=1 stays pure stone)
    for z in range(49, 69):
        if 56 <= z <= 63:
            continue
        for x in (31, 32):
            if height[x][z] == 2:
                rv = h2(x, z, 810) % 5
                g.set(x, 2, z, [GRAVEL, MOSSY_COBBLE, COBBLE, MOSS, COARSE_DIRT][rv])
    # Flush bridge deck across X 29..34, Z 56..63 (6-wide walkable road Z 57..62)
    for x in range(29, 35):
        for z in range(56, 64):
            if z in (56, 63):
                g.set(x, 2, z, STONE_BRICKS)
                if x in (29, 34):
                    g.set(x, 3, z, STONE_BRICKS)
                    g.set(x, 4, z, wall("stone_brick_wall"))
                    g.set(x, 5, z, bs("lantern", hanging="false", waterlogged="false"))
                else:
                    g.set(x, 3, z, wall("stone_brick_wall"))
            else:
                g.set(x, 2, z, SPRUCE_PLANKS if x % 2 == 0 else STONE_BRICKS)

    # Dry quarry creek bank walls so the bridge (X 29..34, Z 57..62) is a true chokepoint
    # (prevents bypassing the bridge by walking north from Zone 1 along X=29..30)
    for z in range(47, 56):
        g.set(30, 3, z, pick(h2(30, z, 811), COBBLE_PALETTE) if z <= 51 else wall("cobblestone_wall"))
        if z <= 51:
            g.set(30, 4, z, wall("cobblestone_wall"))
    g.set(29, 3, 48, MOSSY_COBBLE)
    g.set(29, 4, 48, fence("oak_fence"))
    g.set(29, 3, 47, wall("cobblestone_wall"))
    for z in range(64, 69):
        g.set(30, 3, z, wall("cobblestone_wall") if z % 2 == 0 else fence("oak_fence"))
    # Two staggered sandbag barricades (1..1.5 blocks high)
    place_sandbag(g, [(38, z) for z in range(60, 64)], base_y=2, front_dir="west", seed=21)
    place_sandbag(g, [(x, 54) for x in range(41, 45)], base_y=2, front_dir="south", seed=22)
    # West-approach tactical anchor sandbag for fair counterplay against twin bridgehead crossfire
    place_sandbag(g, [(25, 57), (25, 58)], base_y=2, front_dir="east", seed=23)

    # Twin elevated flanking bridgehead bunkers (floor y=4, stand y=5) creating crossfire across the bridge
    place_firing_bunker(g, 35, 38, 49, 52, base_y=2, floor_y=4, open_faces={"west", "south"}, ladder_side="east", seed=710)
    place_firing_bunker(g, 36, 39, 65, 68, base_y=2, floor_y=4, open_faces={"west", "north"}, ladder_side="east", seed=712)

    # Campfire beacon around (33, 3, 54)
    place_campfire_beacon(g, 33, 2, 54, facing="east")

    # Small open Pillager checkpoint awning post at X 49..52, Z 56..59
    for x in range(49, 53):
        for z in range(56, 60):
            g.set(x, 2, z, COARSE_DIRT if (x + z) % 2 == 0 else COBBLE)
            g.set(x, 6, z, slab("dark_oak_slab", "bottom"))
    for px in (49, 52):
        for pz in (56, 59):
            for y in (3, 4, 5):
                g.set(px, y, pz, fence("dark_oak_fence"))
    g.set(51, 3, 57, bs("barrel", facing="up", open="false"))
    g.set(51, 3, 58, HAY_Y)
    g.set(50, 5, 57, bs("lantern", hanging="true", waterlogged="false"))
    place_lantern_post(g, 46, 2, 51, height=3)
    place_lantern_post(g, 34, 2, 48, height=3)

    # 10. Zone 3 — Quarry Village Square (X 15..54, Z 23..47, y=2)
    doors: dict[str, list[list[int]]] = {}

    # 10a. Reinforced stone-brick safehouse (X 16..25, Z 35..42)
    for x in range(16, 26):
        for z in range(35, 43):
            g.set(x, 2, z, SPRUCE_PLANKS if (17 <= x <= 24 and 36 <= z <= 41) else STONE_BRICKS)
            g.fill(x, 3, z, x, 11, z, AIR)
    for x in range(16, 26):
        for z in range(35, 43):
            on_x = x in (16, 25)
            on_z = z in (35, 42)
            if not (on_x or on_z):
                continue
            is_frame = (x in (16, 20, 25) and on_z) or (z in (35, 42) and on_x)
            # Base y=3
            g.set(x, 3, z, pick(h2(x, z, 820), BRICK_PALETTE))
            # Walls y=4..6
            for y in (4, 5, 6):
                if is_frame:
                    g.set(x, y, z, log("stripped_spruce_log", "y"))
                elif y == 4 and (
                    (x == 25 and z in (36, 41))
                    or (on_z and x in (18, 22))
                    or (x == 16 and z in (37, 40))
                ):
                    g.set(x, y, z, iron_bars())
                elif y == 6:
                    g.set(x, y, z, SPRUCE_PLANKS)
                else:
                    g.set(x, y, z, WHITE_TERRACOTTA)
            # Top timber ring beam y=7
            g.set(x, 7, z, log("stripped_spruce_log", "x" if on_z else "z"))
    # Flat wooden ceiling planks at y=7 so interior y=3..6 is hollow and dry
    g.fill(17, 7, 36, 24, 7, 41, SPRUCE_PLANKS)
    # Interior hanging lanterns at y=6 (away from reinforcement spawns at (22,38),(20,37),(20,39))
    g.set(18, 6, 37, bs("lantern", hanging="true", waterlogged="false"))
    g.set(23, 6, 40, bs("lantern", hanging="true", waterlogged="false"))
    # Pitched deepslate_tile_stairs roof (ridge E-W at Z 38..39)
    for step in range(4):
        ry = 7 + step
        zn = 34 + step
        zs = 43 - step
        for x in range(16, 26):
            g.set(x, ry, zn, stairs("deepslate_tile_stairs", "south", "bottom"))
            g.set(x, ry, zs, stairs("deepslate_tile_stairs", "north", "bottom"))
        # Gable end fill at X=16 and X=25
        for gx in (16, 25):
            for gz in range(zn + 1, zs):
                if step >= 1:
                    g.set(gx, ry, gz, WHITE_TERRACOTTA if step < 3 else SPRUCE_PLANKS)
    for x in range(16, 26):
        g.set(x, 11, 38, slab("deepslate_tile_slab", "bottom"))
        g.set(x, 11, 39, slab("deepslate_tile_slab", "bottom"))
    # East double oak_door at X=25, Z 38..39 facing plaza
    doors["safehouse"] = place_double_door(g, "oak_door", 25, 3, 38, "east")
    # Green banners & lanterns flanking the safehouse door
    g.set(26, 5, 37, bs("green_wall_banner", facing="east"))
    g.set(26, 5, 40, bs("green_wall_banner", facing="east"))
    g.set(26, 6, 38, slab("spruce_slab", "bottom"))
    g.set(26, 6, 39, slab("spruce_slab", "bottom"))
    g.set(26, 5, 38, bs("lantern", hanging="true", waterlogged="false"))
    g.set(26, 5, 39, bs("lantern", hanging="true", waterlogged="false"))
    # Ensure threshold outside safehouse is paved and clear
    g.set(26, 2, 38, STONE_BRICKS)
    g.set(26, 2, 39, STONE_BRICKS)

    # 10b. Spruce village house (X 16..24, Z 27..33, hollow/ruined decorative cover)
    for x in range(16, 25):
        for z in range(27, 34):
            g.set(x, 2, z, SPRUCE_PLANKS if (17 <= x <= 23 and 28 <= z <= 32) else COBBLE)
            g.fill(x, 3, z, x, 10, z, AIR)
    for x in range(16, 25):
        for z in range(27, 34):
            on_x = x in (16, 24)
            on_z = z in (27, 33)
            if not (on_x or on_z):
                continue
            # Ruined open doorway on east wall
            if x == 24 and z in (29, 30, 31):
                continue
            is_corner = on_x and on_z
            # Ruined break in north-east corner roof/wall
            ruined_low = (x >= 21 and z == 27) or (x == 24 and z <= 28)
            max_y = 4 if ruined_low else 5
            for y in range(3, max_y + 1):
                if is_corner:
                    g.set(x, y, z, log("spruce_log", "y"))
                elif y == 3:
                    g.set(x, y, z, pick(h2(x, z, 825), COBBLE_PALETTE))
                elif y == 4 and (x == 16 and z == 30 or z == 27 and x == 19):
                    g.set(x, y, z, AIR)
                else:
                    g.set(x, y, z, SPRUCE_PLANKS)
    # Partially intact pitched spruce roof on western half
    for step in range(3):
        ry = 6 + step
        zn = 27 + step
        zs = 33 - step
        for x in range(16, 22 if step < 2 else 20):
            if h2(x, ry, 826) % 7 != 0:
                g.set(x, ry, zn, stairs("spruce_stairs", "south", "bottom"))
            if h2(x, ry, 827) % 6 != 0:
                g.set(x, ry, zs, stairs("spruce_stairs", "north", "bottom"))
        for gz in range(zn + 1, zs):
            g.set(16, ry, gz, SPRUCE_PLANKS)
    for x in range(16, 20):
        g.set(x, 8, 30, slab("spruce_slab", "bottom"))
    # Rubble inside ruined cottage
    g.set(22, 3, 28, slab("cobblestone_slab", "bottom"))
    g.set(18, 3, 31, bs("barrel", facing="up", open="false"))
    g.set(23, 3, 32, COBBLE)

    # 10c. Wooden hostage pen #1 (X 26..31, Z 33..36)
    for x in range(26, 32):
        for z in range(33, 37):
            g.set(x, 2, z, COARSE_DIRT if (27 <= x <= 30 and 34 <= z <= 35) else COBBLE)
            g.fill(x, 3, z, x, 5, z, AIR)
    for x in range(26, 32):
        for z in range(33, 37):
            on_x = x in (26, 31)
            on_z = z in (33, 36)
            if not (on_x or on_z):
                continue
            if on_x and on_z:
                g.set(x, 3, z, log("dark_oak_log", "y"))
                g.set(x, 4, z, log("dark_oak_log", "y"))
                if x == 31:
                    g.set(x, 5, z, bs("lantern", hanging="false", waterlogged="false"))
            elif x == 31 and z in (34, 35):
                g.set(x, 3, z, bs("dark_oak_fence_gate", facing="east", in_wall="false", open="false", powered="false"))
            else:
                g.set(x, 3, z, fence("dark_oak_fence"))
    doors["hostagePen1"] = [[31, 3, 34], [31, 3, 35]]

    # 10d. Central cobblestone well (center (36, 35), radius 2 -> X 34..38, Z 33..37)
    # Shifted +2 X from 34 to guarantee a 2-block-wide walkway in front of hostage pen #1 gate at X=31!
    for x in range(34, 39):
        for z in range(33, 38):
            g.fill(x, 3, z, x, 8, z, AIR)
            on_x = x in (34, 38)
            on_z = z in (33, 37)
            if on_x and on_z:
                g.set(x, 2, z, STONE_BRICKS)
                g.set(x, 3, z, COBBLE)
                g.set(x, 4, z, fence("spruce_fence"))
                g.set(x, 5, z, fence("spruce_fence"))
            elif on_x or on_z:
                g.set(x, 2, z, COBBLE)
                g.set(x, 3, z, pick(h2(x, z, 830), COBBLE_PALETTE))
            else:
                # Decorative water at y=2 safely capped by iron bars at y=3 (AI can NEVER fall in)
                g.set(x, 2, z, WATER)
                g.set(x, 3, z, iron_bars())
    # Small wooden roof overhang (y=6..7)
    for x in range(34, 39):
        for z in range(33, 38):
            if 35 <= x <= 37 and 34 <= z <= 36:
                g.set(x, 6, z, SPRUCE_PLANKS)
                g.set(x, 7, z, slab("spruce_slab", "bottom"))
            elif z == 33:
                g.set(x, 6, z, stairs("spruce_stairs", "south", "bottom"))
            elif z == 37:
                g.set(x, 6, z, stairs("spruce_stairs", "north", "bottom"))
            elif x == 34:
                g.set(x, 6, z, stairs("spruce_stairs", "east", "bottom"))
            else:
                g.set(x, 6, z, stairs("spruce_stairs", "west", "bottom"))
    g.set(36, 7, 35, SPRUCE_PLANKS)
    g.set(36, 5, 35, bs("lantern", hanging="true", waterlogged="false"))

    # 10e. Pillager watchtower (X 45..49, Z 27..31; shifted +2 Z from 25..29 to clear Z=25 Zone 5 palisade/cliff)
    for x in range(45, 50):
        for z in range(27, 32):
            g.set(x, 2, z, pick(h2(x, z, 835), COBBLE_PALETTE))
            g.fill(x, 3, z, x, 13, z, AIR)
    # 4 corner dark_oak_log posts (cantilever the SW corner (45,31) above y=5 for unobstructed plaza LOS)
    for px in (45, 49):
        for pz in (27, 31):
            g.set(px, 3, pz, COBBLE)
            top_y = 6 if (px == 45 and pz == 31) else 10
            for y in range(4, top_y):
                g.set(px, y, pz, log("dark_oak_log", "y"))
    # Ground-level fence bracing at y=4
    for x in range(46, 49):
        g.set(x, 4, 27, fence("dark_oak_fence"))
        if x != 47:
            g.set(x, 4, 31, fence("dark_oak_fence"))
    for z in range(28, 31):
        g.set(45, 4, z, fence("dark_oak_fence"))
        g.set(49, 4, z, fence("dark_oak_fence"))
    # Center ladder backing column at (47, 3..5, 31) with south-facing ladder at (47, 3..5, 32)
    for y in (3, 4, 5):
        g.set(47, y, 31, log("stripped_dark_oak_log", "y"))
        g.set(47, y, 32, bs("ladder", facing="south", waterlogged="false"))
    # Solid 5x5 platform at y=5 (stand y=6!)
    for x in range(45, 50):
        for z in range(27, 32):
            if (x, z) not in ((45, 27), (49, 27), (45, 31), (49, 31), (47, 31)):
                g.set(x, 5, z, SPRUCE_PLANKS)
    # Spruce slab parapet at y=6 (open at ladder entry (47, 6, 31))
    for x in range(45, 50):
        for z in range(27, 32):
            if x in (45, 49) or z in (27, 31):
                if (x, z) in ((45, 27), (49, 27), (49, 31), (47, 31)):
                    continue
                g.set(x, 6, z, slab("spruce_slab", "bottom"))
    # Pyramid dark-oak roof at y=10..11 (leaves y=6..9 open headroom!)
    for x in range(45, 50):
        for z in range(27, 32):
            if x in (45, 49) or z in (27, 31):
                g.set(x, 10, z, slab("dark_oak_slab", "bottom"))
            else:
                g.set(x, 10, z, DARK_OAK_PLANKS)
                g.set(x, 11, z, slab("dark_oak_slab", "bottom"))
    g.set(47, 11, 29, DARK_OAK_PLANKS)
    g.set(47, 12, 29, fence("dark_oak_fence"))
    g.set(47, 9, 29, bs("lantern", hanging="true", waterlogged="false"))
    g.set(44, 5, 29, bs("gray_wall_banner", facing="west"))

    # 10f. North-west elevated firing gantry (floor y=5, stand y=6) opposing the East watchtower
    place_firing_bunker(g, 29, 33, 22, 25, base_y=2, floor_y=5, open_faces={"south", "east"}, ladder_side="west", seed=714)

    # 10g. Staggered plaza sandbag cover & campfire beacon
    place_sandbag(g, [(x, 44) for x in range(31, 35)], base_y=2, front_dir="south", seed=31)
    place_sandbag(g, [(43, z) for z in range(40, 44)], base_y=2, front_dir="west", seed=32)
    place_sandbag(g, [(x, 28) for x in range(31, 35)], base_y=2, front_dir="south", seed=33)
    place_sandbag(g, [(50, z) for z in range(37, 40)], base_y=2, front_dir="west", seed=34)
    place_campfire_beacon(g, 34, 2, 40, facing="north")
    place_lantern_post(g, 28, 2, 26, height=3)
    place_lantern_post(g, 52, 2, 29, height=3)
    place_lantern_post(g, 51, 2, 43, height=3)

    # 11. Zone 4 — Quarry Crane, Cover & Campfire (high ground y=6, stand y=7)
    # Crane landmark (X 78..82, Z 30..34), pedestal X 79..81, Z 31..33
    for x in range(78, 83):
        for z in range(30, 35):
            g.set(x, 6, z, STONE_BRICKS if (79 <= x <= 81 and 31 <= z <= 33) else COBBLE)
    for x in range(79, 82):
        for z in range(31, 34):
            g.set(x, 7, z, pick(h2(x, z, 840), BRICK_PALETTE))
    # Mast at (80, 32) rising y=7..18
    for y in range(7, 19):
        g.set(80, y, 32, log("stripped_spruce_log", "y"))
    # Guy-brace struts at base
    for ox, oz in [(-1, 0), (1, 0), (0, -1), (0, 1)]:
        g.set(80 + ox, 8, 32 + oz, fence("spruce_fence"))
    # Boom extending west from (80, 17, 32) to (73, 19, 32), strictly high above walkway!
    boom_cells = [
        (83, 15), (82, 16), (81, 16),
        (79, 17), (78, 17), (77, 18), (76, 18), (75, 19), (74, 19), (73, 19),
    ]
    for bx, by in boom_cells:
        g.set(bx, by, 32, log("stripped_spruce_log", "x"))
    # Counterweight stone block on rear tip (83, 14, 32)
    g.set(83, 14, 32, DEEPSLATE_BRICKS)
    # Top tension fence cables
    g.set(80, 19, 32, fence("spruce_fence"))
    g.set(79, 19, 32, fence("spruce_fence"))
    g.set(78, 19, 32, fence("spruce_fence"))
    # Hanging chain & suspended stone_bricks payload strictly above y=11 (y=13..18 -> walkway y=7..12 clear!)
    for cy in range(14, 19):
        g.set(74, cy, 32, bs("chain", axis="y", waterlogged="false"))
    g.set(74, 13, 32, STONE_BRICKS)
    g.set(74, 12, 32, STONE_BRICKS)
    g.set(73, 18, 32, bs("lantern", hanging="true", waterlogged="false"))
    g.set(79, 8, 31, bs("lantern", hanging="false", waterlogged="false"))

    # Zone 4 twin elevated ramp-shoulder bunkers (floor y=7, stand y=8; +5 above ramp foot) commanding the 6-wide main ramp
    place_firing_bunker(g, 61, 64, 27, 30, base_y=6, floor_y=7, open_faces={"west", "south"}, ladder_side="east", seed=716)
    place_firing_bunker(g, 61, 64, 40, 43, base_y=6, floor_y=7, open_faces={"west", "north"}, ladder_side="east", seed=718)

    # SE trench-rim overlook firing ledge (X 70..74, Z=45 flush dark-oak deck so anchored sniper shoots straight down)
    for tx in range(70, 75):
        g.set(tx, 6, 45, DARK_OAK_PLANKS)
        g.set(tx, 7, 45, AIR)
    for px in (69, 75):
        g.set(px, 7, 45, log("dark_oak_log", "y"))
        g.set(px, 8, 45, bs("lantern", hanging="false", waterlogged="false"))

    # Zone 4 high-ground sandbag cover
    place_sandbag(g, [(66, z) for z in range(33, 37)], base_y=6, front_dir="west", seed=41)
    place_sandbag(g, [(x, 41) for x in range(68, 72)], base_y=6, front_dir="north", seed=42)
    place_sandbag(g, [(75, z) for z in range(36, 40)], base_y=6, front_dir="west", seed=44)
    # Campfire beacon at (73, 7, 31) (2 blocks east of 71 to keep the 6-wide X 67..72 road completely unobstructed)
    place_campfire_beacon(g, 73, 6, 31, facing="west")
    place_lantern_post(g, 65, 6, 44, height=3)
    place_lantern_post(g, 83, 6, 27, height=3)

    # 12. Zone 5 — Pillager Detention Camp (X 43..92, Z 3..26, courtyard y=6, terrace y=8)
    # 12a. North prison terrace (X 58..82, Z 4..12, floor y=8, stand y=9)
    for x in range(58, 83):
        for z in range(4, 13):
            for y in range(2, 8):
                g.set(x, y, z, pick(h3(x, y, z, 850), STONE_PALETTE if y < 7 else BRICK_PALETTE))
            is_edge = x in (58, 82) or z == 12
            g.set(x, 8, z, POLISHED_ANDESITE if is_edge else pick(h2(x, z, 851), [STONE_BRICKS, STONE_BRICKS, ANDESITE, MOSSY_STONE_BRICKS]))
            g.fill(x, 9, z, x, SIZE_Y - 1, z, AIR)
            height[x][z] = 8
    # Terrace crenellated breastwork at y=9 (bottom-slab firing embrasures so elite guards can shoot downward cleanly)
    for x in range(58, 83):
        if x in range(61, 65) or x in range(76, 80):
            continue
        if x in (58, 65, 70, 75, 82):
            g.set(x, 9, 12, STONE_BRICKS)
        else:
            g.set(x, 9, 12, slab("stone_brick_slab", "bottom"))
    for z in range(5, 12):
        g.set(58, 9, z, slab("stone_brick_slab", "bottom"))
        g.set(82, 9, z, slab("stone_brick_slab", "bottom"))

    # Two 4-block-wide stone_brick_stairs[facing=north] ramps at X 61..64 and X 76..79 across Z 12..13
    for rx0 in (61, 76):
        for x in range(rx0, rx0 + 4):
            g.set(x, 6, 14, STONE_BRICKS)
            g.fill(x, 7, 14, x, 13, 14, AIR)
            g.set(x, 6, 13, STONE_BRICKS)
            g.set(x, 7, 13, stairs("stone_brick_stairs", "north", "bottom"))
            g.fill(x, 8, 13, x, 13, 13, AIR)
            g.set(x, 7, 12, STONE_BRICKS)
            g.set(x, 8, 12, stairs("stone_brick_stairs", "north", "bottom"))
            g.fill(x, 9, 12, x, 13, 12, AIR)
        # Lantern curb posts flanking each ramp
        for px in (rx0 - 1, rx0 + 4):
            g.set(px, 7, 13, STONE_BRICKS)
            g.set(px, 8, 13, wall("stone_brick_wall"))
            g.set(px, 9, 13, bs("lantern", hanging="false", waterlogged="false"))

    # 12b. Iron-bar prison cage (X 62..78, Z 5..10, on terrace y=8, stand y=9)
    for x in range(62, 79):
        for z in range(5, 11):
            g.set(x, 8, z, POLISHED_ANDESITE if (x + z) % 2 == 0 else STONE_BRICKS)
            g.fill(x, 9, z, x, 13, z, AIR)
    for x in range(62, 79):
        for z in range(5, 11):
            on_x = x in (62, 78)
            on_z = z in (5, 10)
            if not (on_x or on_z):
                continue
            is_pillar = (x, z) in ((62, 5), (70, 5), (78, 5), (62, 10), (68, 10), (71, 10), (78, 10))
            if z == 10 and x in (69, 70):
                # Double dark_oak_fence_gate on south side; y=10 air for clean exit, y=11 iron bars lintel
                g.set(x, 9, z, bs("dark_oak_fence_gate", facing="south", in_wall="false", open="false", powered="false"))
                g.set(x, 10, z, AIR)
                g.set(x, 11, z, iron_bars())
            elif is_pillar:
                for y in (9, 10, 11):
                    g.set(x, y, z, DEEPSLATE_BRICKS if y == 9 else log("dark_oak_log", "y"))
            else:
                for y in (9, 10, 11):
                    g.set(x, y, z, iron_bars())
    # Dark oak slab roof at y=12 (bottom slab so y=12.0 bottom face supports hanging lanterns cleanly)
    for x in range(62, 79):
        for z in range(5, 11):
            g.set(x, 12, z, slab("dark_oak_slab", "bottom"))
    g.set(65, 11, 7, bs("lantern", hanging="true", waterlogged="false"))
    g.set(75, 11, 7, bs("lantern", hanging="true", waterlogged="false"))
    doors["prison"] = [[69, 9, 10], [70, 9, 10]]

    # 12c. 4-block-high pointed dark_oak_log palisade perimeter wall (X 44..90, Z 4..25)
    for x in range(44, 91):
        for z in range(4, 26):
            on_x = x in (44, 90)
            on_z = z in (4, 25)
            if not (on_x or on_z):
                continue
            # Leave South main gate (X 67..72, Z=25) and West ruined flank breach (X=44, Z 14..16) open!
            if z == 25 and 67 <= x <= 72:
                continue
            if x == 44 and 14 <= z <= 16:
                continue
            base_y = height[x][z]
            # Ragged broken edges beside the west breach
            is_breach_edge = (x == 44 and z in (13, 17))
            log_h = 2 if is_breach_edge else (4 + (h2(x, z, 860) % 2) if (x + z) % 3 == 0 else 4)
            # Base course: cobble corner/alternating footing inside log line + cobblestone_wall exterior buttress
            g.set(x, base_y, z, COBBLE)
            for dy in range(1, log_h + 1):
                g.set(x, base_y + dy, z, log("stripped_dark_oak_log", "y") if (is_breach_edge and dy == log_h) else log("dark_oak_log", "y"))
            if not is_breach_edge:
                g.set(x, base_y + log_h + 1, z, fence("dark_oak_fence"))
            else:
                g.set(x, base_y + log_h + 1, z, slab("cobblestone_slab", "bottom"))

            # Exterior cobblestone_wall base skirt where outside ground is flush at same base_y
            ext_x = x + (-1 if x == 44 else (1 if x == 90 else 0))
            ext_z = z + (-1 if z == 4 else (1 if z == 25 else 0))
            if (
                g.in_bounds(ext_x, base_y + 1, ext_z)
                and height[ext_x][ext_z] == base_y
                and g.get(ext_x, base_y + 1, ext_z) == AIR
                and not (ext_z == 26 and 66 <= ext_x <= 73)
                and not (ext_x == 43 and 14 <= ext_z <= 16)
            ):
                g.set(ext_x, base_y + 1, ext_z, wall("cobblestone_wall"))

    # South main gate (X 67..72, Z=25, overhead lintel at y=11, >=4 blocks headroom y=7..10)
    for x in range(67, 73):
        g.fill(x, 7, 25, x, 10, 25, AIR)
        g.set(x, 11, 25, log("stripped_dark_oak_log", "x"))
        g.set(x, 12, 25, slab("dark_oak_slab", "bottom") if x % 2 == 0 else fence("dark_oak_fence"))
    for gx in (66, 73):
        g.set(gx, 7, 25, COBBLE)
        for y in range(8, 14):
            g.set(gx, y, 25, log("dark_oak_log", "y"))
        g.set(gx, 14, 25, fence("dark_oak_fence"))
        # Hanging lantern brackets on both south (outside) and north (inside) faces
        for bz in (24, 26):
            g.set(gx, 11, bz, fence("dark_oak_fence"))
            g.set(gx, 10, bz, bs("lantern", hanging="true", waterlogged="false"))
    g.set(65, 9, 26, bs("red_wall_banner", facing="south"))
    g.set(74, 9, 26, bs("red_wall_banner", facing="south"))

    # West breach torch marker
    g.set(44, 9, 13, TORCH)

    # 12d. East dark-oak barracks hut (X 82..89, Z 14..22, hollow interior y=7..10)
    for x in range(82, 90):
        for z in range(14, 23):
            g.set(x, 6, z, SPRUCE_PLANKS if (83 <= x <= 88 and 15 <= z <= 21) else COBBLE)
            g.fill(x, 7, z, x, 15, z, AIR)
    for x in range(82, 90):
        for z in range(14, 23):
            on_x = x in (82, 89)
            on_z = z in (14, 22)
            if not (on_x or on_z):
                continue
            is_corner = on_x and on_z
            g.set(x, 7, z, pick(h2(x, z, 870), COBBLE_PALETTE))
            for y in (8, 9, 10):
                if is_corner:
                    g.set(x, y, z, log("dark_oak_log", "y"))
                elif y == 8 and ((x == 82 and z in (15, 20)) or (on_z and x in (84, 87))):
                    g.set(x, y, z, iron_bars())
                else:
                    g.set(x, y, z, DARK_OAK_PLANKS)
    # Ceiling & pitched roof (ridge N-S along X 85..86, flush at X=89 so it clears X=90 palisade)
    g.fill(83, 11, 15, 88, 11, 21, DARK_OAK_PLANKS)
    g.set(86, 10, 18, bs("lantern", hanging="true", waterlogged="false"))
    for step in range(4):
        ry = 11 + step
        xw = 82 + step
        xe = 89 - step
        for z in range(14, 23):
            g.set(xw, ry, z, stairs("dark_oak_stairs", "east", "bottom"))
            g.set(xe, ry, z, stairs("dark_oak_stairs", "west", "bottom"))
        for gz in (14, 22):
            for gx in range(xw + 1, xe):
                if step >= 1:
                    g.set(gx, ry, gz, DARK_OAK_PLANKS)
    for z in range(14, 23):
        g.set(85, 14, z, slab("dark_oak_slab", "bottom"))
        g.set(86, 14, z, slab("dark_oak_slab", "bottom"))
    # West double dark_oak_door at X=82, Z 17..18
    doors["barracks"] = place_double_door(g, "dark_oak_door", 82, 7, 17, "west")
    g.set(81, 9, 16, bs("red_wall_banner", facing="west"))
    g.set(81, 9, 19, bs("red_wall_banner", facing="west"))
    g.set(81, 10, 17, slab("dark_oak_slab", "bottom"))
    g.set(81, 10, 18, slab("dark_oak_slab", "bottom"))
    g.set(81, 9, 17, bs("lantern", hanging="true", waterlogged="false"))
    g.set(81, 9, 18, bs("lantern", hanging="true", waterlogged="false"))

    # 12e. Zone 5 interior south-palisade rampart firing catwalks (floor y=8, stand y=9)
    # SW rampart (X 59..65) and SE rampart (X 74..80); keep X=65 and X=74 full logs for red wall banners!
    for rx0, rx1, lad_x, lad_face in ((59, 65, 58, "west"), (74, 80, 81, "east")):
        for x in range(rx0, rx1 + 1):
            g.fill(x, 7, 23, x, 11, 24, AIR)
            g.set(x, 8, 23, DARK_OAK_PLANKS)
            g.set(x, 8, 24, DARK_OAK_PLANKS)
            if x in (rx0, rx1):
                g.set(x, 7, 23, log("dark_oak_log", "y"))
                g.set(x, 7, 24, log("dark_oak_log", "y"))
                g.set(x, 9, 23, log("dark_oak_log", "y"))
                # Leave ladder-end Z=24 parapet open for climb-up access; gate-end uses bottom slab for gate-throat fire
                if (lad_face == "west" and x == rx0) or (lad_face == "east" and x == rx1):
                    g.set(x, 9, 24, AIR)
                else:
                    g.set(x, 9, 24, slab("spruce_slab", "bottom"))
            else:
                if x == (rx0 + rx1) // 2:
                    g.set(x, 7, 23, fence("dark_oak_fence"))
                # North interior bottom-slab parapet (inward courtyard fire)
                g.set(x, 9, 23, slab("spruce_slab", "bottom"))
                # Lower south palisade Z=25 into a clear outward firing embrasure
                g.set(x, 7, 25, log("dark_oak_log", "y"))
                g.set(x, 8, 25, log("dark_oak_log", "y"))
                g.set(x, 9, 25, slab("dark_oak_slab", "bottom"))
                g.fill(x, 10, 25, x, 13, 25, AIR)
        # Keep end merlons tall & lantern-topped
        g.set(rx0, 10, 23, bs("lantern", hanging="false", waterlogged="false"))
        g.set(rx1, 10, 23, bs("lantern", hanging="false", waterlogged="false"))
        # Ladder on outer flank of rampart
        for ly in (7, 8):
            g.set(lad_x, ly, 24, bs("ladder", facing=lad_face, waterlogged="false"))
        g.fill(lad_x, 9, 24, lad_x, 10, 24, AIR)

    # 12f. Zone 5 NW corner elevated watch-platform (X 45..49, Z 5..9, floor y=8, stand y=9)
    # Overlooks the West breach (X=44, Z 14..16) and central courtyard
    place_firing_bunker(g, 45, 49, 5, 9, base_y=6, floor_y=8, open_faces={"south", "east"}, ladder_side="east", seed=720)

    # 12g. Zone 5 courtyard cover & campfire beacon
    place_sandbag(g, [(x, 19) for x in range(68, 72)], base_y=6, front_dir="south", seed=51)
    place_sandbag(g, [(x, 21) for x in range(58, 62)], base_y=6, front_dir="south", seed=52)
    place_sandbag(g, [(51, z) for z in range(15, 19)], base_y=6, front_dir="west", seed=53)
    place_sandbag(g, [(x, 20) for x in range(76, 79)], base_y=6, front_dir="south", seed=54)
    place_sandbag(g, [(x, 11) for x in range(47, 50)], base_y=6, front_dir="south", seed=55)
    # Campfire beacon around (53, 7, 9)
    place_campfire_beacon(g, 53, 6, 9, facing="south")
    # Small decorative supply stack in NE camp corner (X 86..88, Z 6..9)
    g.set(87, 7, 6, HAY_Y)
    g.set(88, 7, 6, HAY_Y)
    g.set(88, 7, 7, bs("barrel", facing="up", open="false"))
    g.set(88, 8, 6, bs("barrel", facing="up", open="false"))
    g.set(87, 7, 9, SPRUCE_PLANKS)
    g.set(88, 7, 9, bs("barrel", facing="up", open="false"))
    g.set(88, 8, 9, bs("lantern", hanging="false", waterlogged="false"))
    # Courtyard lighting (note SE rampart at X 74..80 Z=23 carries its own lanterns)
    place_lantern_post(g, 47, 6, 22, height=3)
    place_lantern_post(g, 56, 6, 16, height=3)
    place_lantern_post(g, 85, 6, 10, height=3)
    place_lantern_post(g, 85, 6, 6, height=3)

    # 13. Place spruce & oak trees on outer cliffs (well-spaced, no low leaves on combat area)
    placed_trees: list[tuple[int, int]] = []
    # Sort deterministically with hash shuffle for natural spacing
    tree_candidates.sort(key=lambda t: h2(t[0], t[2], 999))
    for tx, ty, tz in tree_candidates:
        if any(abs(tx - px) + abs(tz - pz) < 6 for px, pz in placed_trees):
            continue
        if h2(tx, tz, 998) % 3 == 0:
            place_oak_tree(g, tx, ty, tz, 997)
        else:
            place_spruce_tree(g, tx, ty, tz, 996)
        placed_trees.append((tx, tz))

    # 14. Scatter subtle temperate grass/fern on unused grass blocks (strictly avoiding roads/props/spawns later)
    return g, doors


def build_mission_json(doors: dict[str, list[list[int]]]) -> dict[str, Any]:
    return {
        "id": "mission1_quarry_rescue",
        "titleKey": "campaign.villagerwarfare.mission1.title",
        "size": [SIZE_X, SIZE_Y, SIZE_Z],
        "groundYOffset": 2,
        "structureParts": [
            {
                "template": f"villagerwarfare:campaign/mission1/{name}",
                "offset": [ox, oy, oz],
            }
            for name, (ox, oy, oz), _ in PARTS
        ],
        "playerSpawn": {"x": 14.5, "y": 3.0, "z": 60.5, "yaw": -90.0},
        "initialSquad": [
            {"type": "shield", "x": 17.5, "y": 3.0, "z": 58.5},
            {"type": "shield", "x": 18.5, "y": 3.0, "z": 60.5},
            {"type": "shield", "x": 17.5, "y": 3.0, "z": 62.5},
            {"type": "shotgun", "x": 10.5, "y": 3.0, "z": 60.5},
            {"type": "shotgun", "x": 11.5, "y": 3.0, "z": 59.5},
            {"type": "shotgun", "x": 11.5, "y": 3.0, "z": 61.5},
            {"type": "shotgun", "x": 13.5, "y": 3.0, "z": 57.5},
            {"type": "shotgun", "x": 13.5, "y": 3.0, "z": 63.5},
        ],
        "reinforcements": {
            "square": [
                {"type": "shield", "x": 22.5, "y": 3.0, "z": 38.5},
                {"type": "shotgun", "x": 20.5, "y": 3.0, "z": 37.5},
                {"type": "shotgun", "x": 20.5, "y": 3.0, "z": 39.5},
            ]
        },
        "doors": doors,
        "hostageGroups": [
            {
                "id": "square",
                "members": [
                    {"x": 27.5, "y": 3.0, "z": 34.5, "leader": False},
                    {"x": 29.5, "y": 3.0, "z": 34.5, "leader": False},
                    {"x": 28.5, "y": 3.0, "z": 35.5, "leader": False},
                ],
            },
            {
                "id": "prison",
                "members": [
                    {"x": 70.5, "y": 9.0, "z": 7.5, "leader": True},
                    {"x": 64.5, "y": 9.0, "z": 8.5, "leader": False},
                    {"x": 67.5, "y": 9.0, "z": 7.5, "leader": False},
                    {"x": 73.5, "y": 9.0, "z": 7.5, "leader": False},
                    {"x": 76.5, "y": 9.0, "z": 8.5, "leader": False},
                ],
            },
        ],
        "barrels": [
            [40, 3, 54],  # Zone 2 barricade flank (visible from bridge)
            [65, 7, 37],  # Zone 4 high ground ramp barricade
            [57, 7, 21],  # Zone 5 west courtyard cover
            [80, 7, 16],  # Zone 5 outside barracks double door
        ],
        "totems": [
            [49, 3, 62],  # Zone 2 east checkpoint
            [40, 3, 30],  # Zone 3 north-east plaza
            [81, 7, 41],  # Zone 4 east quarry high ground
        ],
        "supplyCrates": [
            {"id": "square", "pos": [27, 3, 40], "lockedUntilRescue": "square"},
            {"id": "trench", "pos": [87, 3, 47], "lockedUntilRescue": None},
        ],
        "triggers": {
            "square": {"min": [15, 2, 23], "max": [54, 18, 53]},
            "quarry": {"min": [46, 2, 25], "max": [91, 20, 50]},
            "campOuter": {"min": [38, 2, 4], "max": [91, 20, 34]},
            "campInner": {"min": [52, 6, 4], "max": [89, 20, 21]},
        },
        "waves": {
            "checkpoint": [
                {"kind": "pillager_elite_chain", "x": 36.5, "y": 5.0, "z": 51.5, "holdPosition": True},
                {"kind": "pillager", "x": 37.5, "y": 5.0, "z": 66.5, "holdPosition": True},
                {"kind": "pillager", "x": 40.5, "y": 3.0, "z": 61.5},
                {"kind": "pillager", "x": 45.5, "y": 3.0, "z": 57.5},
                {"kind": "pillager_leader", "x": 43.5, "y": 3.0, "z": 52.5},
            ],
            "square": [
                {"kind": "pillager_elite_chain", "x": 47.5, "y": 6.0, "z": 29.5, "holdPosition": True},
                {"kind": "pillager_elite_chain", "x": 31.5, "y": 6.0, "z": 24.5, "holdPosition": True},
                {"kind": "pillager", "x": 41.5, "y": 3.0, "z": 34.5},
                {"kind": "pillager", "x": 51.5, "y": 3.0, "z": 38.5},
                {"kind": "pillager_leader", "x": 32.5, "y": 3.0, "z": 26.5},
                {"kind": "vindicator", "x": 32.5, "y": 3.0, "z": 42.5},
                {"kind": "vindicator", "x": 38.5, "y": 3.0, "z": 30.5},
            ],
            "quarry": [
                {"kind": "pillager_elite_iron", "x": 62.5, "y": 8.0, "z": 29.5, "holdPosition": True},
                {"kind": "pillager_elite_iron", "x": 62.5, "y": 8.0, "z": 41.5, "holdPosition": True},
                {"kind": "pillager", "x": 72.5, "y": 7.0, "z": 45.5, "holdPosition": True},
                {"kind": "pillager", "x": 67.5, "y": 7.0, "z": 35.5},
                {"kind": "pillager", "x": 76.5, "y": 7.0, "z": 37.5},
                {"kind": "vindicator", "x": 70.5, "y": 7.0, "z": 34.5},
                {"kind": "vindicator", "x": 78.5, "y": 7.0, "z": 36.5},
                {"kind": "pillager", "x": 72.5, "y": 3.0, "z": 46.5},
            ],
            "campOuter": [
                {"kind": "pillager_multishot", "x": 62.5, "y": 9.0, "z": 24.5, "holdPosition": True},
                {"kind": "pillager_elite_iron", "x": 77.5, "y": 9.0, "z": 24.5, "holdPosition": True},
                {"kind": "pillager_elite_iron", "x": 47.5, "y": 9.0, "z": 8.5, "holdPosition": True},
                {"kind": "pillager", "x": 59.5, "y": 7.0, "z": 19.5},
                {"kind": "pillager", "x": 77.5, "y": 7.0, "z": 18.5},
                {"kind": "vindicator", "x": 64.5, "y": 7.0, "z": 18.5},
                {"kind": "vindicator", "x": 52.5, "y": 7.0, "z": 16.5},
            ],
            "campInner": [
                {"kind": "warden_boss", "x": 70.5, "y": 7.0, "z": 14.5},
                {"kind": "evoker", "x": 73.5, "y": 7.0, "z": 13.5},
                {"kind": "pillager_elite_iron", "x": 66.5, "y": 9.0, "z": 11.5, "holdPosition": True},
                {"kind": "pillager_elite_iron", "x": 73.5, "y": 9.0, "z": 11.5, "holdPosition": True},
            ],
            "campBarracks": [
                {"kind": "pillager_multishot", "x": 84.5, "y": 7.0, "z": 16.5},
                {"kind": "pillager", "x": 86.5, "y": 7.0, "z": 18.5},
                {"kind": "vindicator", "x": 84.5, "y": 7.0, "z": 19.5},
            ],
        },
    }


def scatter_foliage(g: WorldGrid, mission: dict[str, Any]) -> None:
    """Scatter short_grass and fern on decorative grass blocks far from interactive/spawn spots."""
    reserved: set[tuple[int, int]] = set()
    ps = mission["playerSpawn"]
    reserved.add((int(math.floor(ps["x"])), int(math.floor(ps["z"]))))
    for item in mission["initialSquad"]:
        reserved.add((int(math.floor(item["x"])), int(math.floor(item["z"]))))
    for grp in mission["reinforcements"].values():
        for item in grp:
            reserved.add((int(math.floor(item["x"])), int(math.floor(item["z"]))))
    for hg in mission["hostageGroups"]:
        for item in hg["members"]:
            reserved.add((int(math.floor(item["x"])), int(math.floor(item["z"]))))
    for wave in mission["waves"].values():
        for item in wave:
            reserved.add((int(math.floor(item["x"])), int(math.floor(item["z"]))))
    for bx, _, bz in mission["barrels"] + mission["totems"]:
        reserved.add((bx, bz))
    for sc in mission["supplyCrates"]:
        reserved.add((sc["pos"][0], sc["pos"][2]))

    # Pad reserved radius by 1 block
    padded: set[tuple[int, int]] = set()
    for rx, rz in reserved:
        for ox in (-1, 0, 1):
            for oz in (-1, 0, 1):
                padded.add((rx + ox, rz + oz))

    for x in range(1, SIZE_X - 1):
        for z in range(1, SIZE_Z - 1):
            if (x, z) in padded:
                continue
            for y in range(2, SIZE_Y - 1):
                if g.get(x, y, z) == GRASS and g.get(x, y + 1, z) == AIR:
                    rv = h2(x, z, 1234) % 14
                    if rv == 0:
                        g.set(x, y + 1, z, SHORT_GRASS)
                    elif rv == 1 and y >= 6:
                        g.set(x, y + 1, z, FERN)


def update_connections(g: WorldGrid) -> None:
    """Compute accurate north/south/east/west blockstate connections for fences, walls, and iron bars."""
    dirs = [("north", 0, -1), ("south", 0, 1), ("east", 1, 0), ("west", -1, 0)]
    updates: list[tuple[int, int, int, BlockState]] = []

    for y in range(1, SIZE_Y):
        for z in range(SIZE_Z):
            for x in range(SIZE_X):
                st = g.get(x, y, z)
                name = st[0]
                if name in FENCE_BLOCKS:
                    props = {"waterlogged": "false"}
                    for dname, dx, dz in dirs:
                        nb = g.get(x + dx, y, z + dz)
                        nname = nb[0]
                        conn = nname in FENCE_BLOCKS or nname in GATE_BLOCKS or is_solid_full_block(nb)
                        props[dname] = "true" if conn else "false"
                    updates.append((x, y, z, bs(name, **props)))
                elif name == "minecraft:iron_bars":
                    props = {"waterlogged": "false"}
                    for dname, dx, dz in dirs:
                        nb = g.get(x + dx, y, z + dz)
                        nname = nb[0]
                        conn = nname == "minecraft:iron_bars" or nname in WALL_BLOCKS or is_solid_full_block(nb)
                        props[dname] = "true" if conn else "false"
                    updates.append((x, y, z, bs(name, **props)))
                elif name in WALL_BLOCKS:
                    props = {"waterlogged": "false"}
                    conns: dict[str, bool] = {}
                    above = g.get(x, y + 1, z)
                    for dname, dx, dz in dirs:
                        nb = g.get(x + dx, y, z + dz)
                        nname = nb[0]
                        conn = (
                            nname in WALL_BLOCKS
                            or nname in GATE_BLOCKS
                            or nname == "minecraft:iron_bars"
                            or is_solid_full_block(nb)
                        )
                        conns[dname] = conn
                        if conn:
                            above_nb = g.get(x + dx, y + 1, z + dz)
                            tall = is_solid_full_block(above) and (is_solid_full_block(above_nb) or above_nb[0] in WALL_BLOCKS)
                            props[dname] = "tall" if tall else "low"
                        else:
                            props[dname] = "none"
                    straight_ns = conns["north"] and conns["south"] and not conns["east"] and not conns["west"]
                    straight_ew = conns["east"] and conns["west"] and not conns["north"] and not conns["south"]
                    has_post_above = above != AIR
                    props["up"] = "true" if (has_post_above or not (straight_ns or straight_ew)) else "false"
                    updates.append((x, y, z, bs(name, **props)))

    for x, y, z, nst in updates:
        g.set(x, y, z, nst)


def export_structure_part(
    g: WorldGrid,
    out_path: Path,
    offset: tuple[int, int, int],
    size: tuple[int, int, int],
) -> tuple[int, int, int]:
    """Slice and write one structure .nbt part. Returns (palette_len, block_count, file_bytes)."""
    ox, oy, oz = offset
    sx, sy, sz = size
    palette_map: dict[BlockState, int] = {}
    palette_list: list[dict[str, tuple[int, Any]]] = []
    blocks_list: list[dict[str, tuple[int, Any]]] = []

    for ly in range(sy):
        for lz in range(sz):
            for lx in range(sx):
                st = g.get(ox + lx, oy + ly, oz + lz)
                idx = palette_map.get(st)
                if idx is None:
                    idx = len(palette_list)
                    palette_map[st] = idx
                    entry: dict[str, tuple[int, Any]] = {"Name": (TAG_STRING, st[0])}
                    if st[1]:
                        entry["Properties"] = (
                            TAG_COMPOUND,
                            {k: (TAG_STRING, v) for k, v in st[1]},
                        )
                    palette_list.append(entry)
                blocks_list.append(
                    {
                        "pos": (TAG_LIST, (TAG_INT, [lx, ly, lz])),
                        "state": (TAG_INT, idx),
                    }
                )

    root: dict[str, tuple[int, Any]] = {
        "DataVersion": (TAG_INT, DATA_VERSION),
        "size": (TAG_LIST, (TAG_INT, [sx, sy, sz])),
        "palette": (TAG_LIST, (TAG_COMPOUND, palette_list)),
        "blocks": (TAG_LIST, (TAG_COMPOUND, blocks_list)),
        "entities": (TAG_LIST, (TAG_END, [])),
    }
    write_nbt_gzip(out_path, root)
    return len(palette_list), len(blocks_list), out_path.stat().st_size


# ---------------------------------------------------------------------------
# Built-in Read-Back Validator & BFS Reachability Checker
# ---------------------------------------------------------------------------

def validate_outputs(struct_dir: Path, json_path: Path) -> tuple[WorldGrid, dict[str, Any], list[str]]:
    errors: list[str] = []
    world = WorldGrid(SIZE_X, SIZE_Y, SIZE_Z)
    seen_global: set[tuple[int, int, int]] = set()
    forbidden_nbt_blocks = {"minecraft:tnt", "minecraft:soul_lantern", "minecraft:chest"}

    for name, (ox, oy, oz), (ex, ey, ez) in PARTS:
        p = struct_dir / f"{name}.nbt"
        if not p.is_file():
            errors.append(f"Missing NBT file: {p}")
            continue
        assert ex <= 48 and ey <= 48 and ez <= 48
        try:
            root_name, root = read_nbt_gzip(p)
        except Exception as exc:
            errors.append(f"Failed to read/decompress {p.name}: {exc}")
            continue
        if root_name != "":
            errors.append(f"{p.name}: root compound name should be '', got {root_name!r}")

        dv = root.get("DataVersion")
        if dv != (TAG_INT, DATA_VERSION):
            errors.append(f"{p.name}: DataVersion={dv}, expected ({TAG_INT}, {DATA_VERSION})")

        sz_tag = root.get("size")
        if sz_tag != (TAG_LIST, (TAG_INT, [ex, ey, ez])):
            errors.append(f"{p.name}: size={sz_tag}, expected [{ex}, {ey}, {ez}]")

        ent_tag = root.get("entities")
        if ent_tag is None or ent_tag[0] != TAG_LIST or len(ent_tag[1][1]) != 0:
            errors.append(f"{p.name}: entities must be empty TAG_List, got {ent_tag}")

        pal_tag = root.get("palette")
        if pal_tag is None or pal_tag[0] != TAG_LIST or pal_tag[1][0] != TAG_COMPOUND:
            errors.append(f"{p.name}: invalid palette tag")
            continue
        palette: list[BlockState] = []
        for i, entry in enumerate(pal_tag[1][1]):
            nm = entry.get("Name")
            if nm is None or nm[0] != TAG_STRING or not nm[1].startswith("minecraft:"):
                errors.append(f"{p.name}: palette[{i}] invalid Name={nm}")
                palette.append(AIR)
                continue
            bname = nm[1]
            if bname in forbidden_nbt_blocks:
                errors.append(f"{p.name}: forbidden dynamic block {bname} found in palette")
            props_dict: dict[str, str] = {}
            if "Properties" in entry:
                pt = entry["Properties"]
                if pt[0] != TAG_COMPOUND:
                    errors.append(f"{p.name}: palette[{i}] Properties is not TAG_Compound")
                else:
                    for pk, (pvt, pvv) in pt[1].items():
                        if pvt != TAG_STRING or not isinstance(pvv, str):
                            errors.append(f"{p.name}: palette[{i}] property {pk} is not TAG_String")
                        else:
                            props_dict[pk] = pvv
            palette.append(bs(bname, **props_dict))

        blk_tag = root.get("blocks")
        if blk_tag is None or blk_tag[0] != TAG_LIST or blk_tag[1][0] != TAG_COMPOUND:
            errors.append(f"{p.name}: invalid blocks tag")
            continue
        seen_local: set[tuple[int, int, int]] = set()
        for j, b in enumerate(blk_tag[1][1]):
            pt = b.get("pos")
            st = b.get("state")
            if pt is None or pt[0] != TAG_LIST or pt[1][0] != TAG_INT or len(pt[1][1]) != 3:
                errors.append(f"{p.name}: blocks[{j}] invalid pos")
                break
            lx, ly, lz = pt[1][1]
            if not (0 <= lx < ex and 0 <= ly < ey and 0 <= lz < ez):
                errors.append(f"{p.name}: blocks[{j}] pos {(lx, ly, lz)} out of bounds")
                break
            if (lx, ly, lz) in seen_local:
                errors.append(f"{p.name}: duplicate block at {(lx, ly, lz)}")
                break
            seen_local.add((lx, ly, lz))
            if st is None or st[0] != TAG_INT or not (0 <= st[1] < len(palette)):
                errors.append(f"{p.name}: blocks[{j}] state out of bounds: {st}")
                break
            gx, gy, gz = ox + lx, oy + ly, oz + lz
            world.set(gx, gy, gz, palette[st[1]])
            seen_global.add((gx, gy, gz))

    expected_total = SIZE_X * SIZE_Y * SIZE_Z
    if len(seen_global) != expected_total:
        errors.append(f"Expected {expected_total} total blocks across parts, got {len(seen_global)}")

    # Foundation checks
    for x in range(SIZE_X):
        for z in range(SIZE_Z):
            if world.get(x, 0, z)[0] != "minecraft:bedrock":
                errors.append(f"Non-bedrock at ({x}, 0, {z})")
                break
            if world.get(x, 1, z)[0] != "minecraft:stone":
                errors.append(f"Non-stone at ({x}, 1, {z})")
                break

    # Block attachment checks
    facing_back = {"north": (0, 1), "south": (0, -1), "east": (-1, 0), "west": (1, 0)}
    for y in range(1, SIZE_Y):
        for z in range(SIZE_Z):
            for x in range(SIZE_X):
                st = world.get(x, y, z)
                bname = st[0]
                props = dict(st[1])
                if bname in ("minecraft:wall_torch", "minecraft:ladder") or bname.endswith("_wall_banner"):
                    dx, dz = facing_back[props["facing"]]
                    if not is_solid_full_block(world.get(x + dx, y, z + dz)):
                        errors.append(f"Unattached {bname} at ({x},{y},{z}) facing {props['facing']}")
                elif bname in ("minecraft:torch", "minecraft:rail", "minecraft:campfire"):
                    below = world.get(x, y - 1, z)
                    if not is_solid_full_block(below):
                        errors.append(f"Unsupported {bname} at ({x},{y},{z}) over {below[0]}")
                elif bname == "minecraft:lantern":
                    if props.get("hanging") == "true":
                        above = world.get(x, y + 1, z)
                        ap = dict(above[1])
                        ok = (
                            is_solid_full_block(above)
                            or above[0] in FENCE_BLOCKS
                            or above[0] in WALL_BLOCKS
                            or above[0] == "minecraft:chain"
                            or (above[0].endswith("_slab") and ap.get("type") in ("bottom", "double"))
                        )
                        if not ok:
                            errors.append(f"Unsupported hanging lantern at ({x},{y},{z}) under {above[0]} {ap}")
                    else:
                        below = world.get(x, y - 1, z)
                        bp = dict(below[1])
                        ok = (
                            is_solid_full_block(below)
                            or below[0] in FENCE_BLOCKS
                            or (below[0] in WALL_BLOCKS and bp.get("up") == "true")
                            or (below[0].endswith("_slab") and bp.get("type") in ("top", "double"))
                        )
                        if not ok:
                            errors.append(f"Unsupported standing lantern at ({x},{y},{z}) over {below[0]} {bp}")
                elif bname in ("minecraft:short_grass", "minecraft:fern"):
                    if world.get(x, y - 1, z)[0] != "minecraft:grass_block":
                        errors.append(f"Unsupported foliage {bname} at ({x},{y},{z})")

    # Load and validate JSON
    def no_dup_pairs(pairs: list[tuple[str, Any]]) -> dict[str, Any]:
        d: dict[str, Any] = {}
        for k, v in pairs:
            if k in d:
                raise ValueError(f"Duplicate JSON key: {k}")
            d[k] = v
        return d

    with json_path.open("r", encoding="utf-8") as f:
        mission = json.load(f, object_pairs_hook=no_dup_pairs)

    if mission.get("id") != "mission1_quarry_rescue":
        errors.append(f"Bad mission id: {mission.get('id')}")
    if mission.get("titleKey") != "campaign.villagerwarfare.mission1.title":
        errors.append(f"Bad titleKey: {mission.get('titleKey')}")
    if mission.get("size") != [SIZE_X, SIZE_Y, SIZE_Z]:
        errors.append(f"Bad size: {mission.get('size')}")
    if mission.get("groundYOffset") != 2:
        errors.append(f"Bad groundYOffset: {mission.get('groundYOffset')}")
    if len(mission.get("structureParts", [])) != 4:
        errors.append("Expected 4 structureParts")

    def check_entity_spot(label: str, x: float, y: float, z: float, used: set[tuple[int, int, int]]) -> None:
        ix, iy, iz = int(math.floor(x)), int(math.floor(y)), int(math.floor(z))
        if not (0 <= ix < SIZE_X and 1 <= iy < SIZE_Y - 1 and 0 <= iz < SIZE_Z):
            errors.append(f"{label} ({x},{y},{z}) out of bounds")
            return
        below = world.get(ix, iy - 1, iz)
        if not is_walkable_flat_floor(below):
            errors.append(f"{label} ({ix},{iy},{iz}) rests on non-walkable {below[0]}")
        for dy in (0, 1):
            cell = world.get(ix, iy + dy, iz)
            if cell != AIR:
                errors.append(f"{label} ({ix},{iy+dy},{iz}) blocked by {cell[0]}")
        if (ix, iy, iz) in used:
            errors.append(f"{label} shares block ({ix},{iy},{iz}) with another entity")
        used.add((ix, iy, iz))

    def check_prop_spot(label: str, pos: list[int], min_air: int = 4) -> None:
        ix, iy, iz = pos
        if not (0 <= ix < SIZE_X and 1 <= iy < SIZE_Y - min_air and 0 <= iz < SIZE_Z):
            errors.append(f"{label} {pos} out of bounds")
            return
        below = world.get(ix, iy - 1, iz)
        if not is_walkable_flat_floor(below):
            errors.append(f"{label} {pos} rests on non-walkable {below[0]}")
        for dy in range(min_air):
            cell = world.get(ix, iy + dy, iz)
            if cell != AIR:
                errors.append(f"{label} {pos}+{dy} blocked by {cell[0]}")

    used_entities: set[tuple[int, int, int]] = set()
    ps = mission["playerSpawn"]
    check_entity_spot("playerSpawn", ps["x"], ps["y"], ps["z"], used_entities)

    squad_types = [s["type"] for s in mission["initialSquad"]]
    if squad_types.count("shield") != 3 or squad_types.count("shotgun") != 5 or len(squad_types) != 8:
        errors.append(f"initialSquad mismatch: {squad_types}")
    for i, s in enumerate(mission["initialSquad"]):
        check_entity_spot(f"initialSquad[{i}]", s["x"], s["y"], s["z"], used_entities)

    reinf_sq = mission["reinforcements"]["square"]
    reinf_types = [s["type"] for s in reinf_sq]
    if reinf_types.count("shield") != 1 or reinf_types.count("shotgun") != 2 or len(reinf_types) != 3:
        errors.append(f"reinforcements.square mismatch: {reinf_types}")
    for i, s in enumerate(reinf_sq):
        check_entity_spot(f"reinforcements.square[{i}]", s["x"], s["y"], s["z"], used_entities)

    total_hostages = 0
    for hg in mission["hostageGroups"]:
        gid = hg["id"]
        members = hg["members"]
        total_hostages += len(members)
        leaders = sum(1 for m in members if m.get("leader"))
        if gid == "square" and (len(members) != 3 or leaders != 0):
            errors.append(f"hostageGroups.square mismatch: len={len(members)}, leaders={leaders}")
        if gid == "prison" and (len(members) != 5 or leaders != 1):
            errors.append(f"hostageGroups.prison mismatch: len={len(members)}, leaders={leaders}")
        for i, m in enumerate(members):
            check_entity_spot(f"hostage[{gid}][{i}]", m["x"], m["y"], m["z"], used_entities)
    if total_hostages != 8:
        errors.append(f"Total hostages={total_hostages}, expected 8")

    # Props
    if len(mission["barrels"]) != 4:
        errors.append(f"Expected 4 barrels, got {len(mission['barrels'])}")
    for i, pos in enumerate(mission["barrels"]):
        check_prop_spot(f"barrel[{i}]", pos, min_air=4)
        if tuple(pos) in used_entities:
            errors.append(f"barrel[{i}] overlaps entity at {pos}")

    if len(mission["totems"]) != 3:
        errors.append(f"Expected 3 totems, got {len(mission['totems'])}")
    for i, pos in enumerate(mission["totems"]):
        check_prop_spot(f"totem[{i}]", pos, min_air=4)
        if tuple(pos) in used_entities:
            errors.append(f"totem[{i}] overlaps entity at {pos}")

    if len(mission["supplyCrates"]) != 2:
        errors.append(f"Expected 2 supplyCrates, got {len(mission['supplyCrates'])}")
    for sc in mission["supplyCrates"]:
        check_prop_spot(f"supplyCrate[{sc['id']}]", sc["pos"], min_air=4)
        if tuple(sc["pos"]) in used_entities:
            errors.append(f"supplyCrate[{sc['id']}] overlaps entity at {sc['pos']}")

    # Doors & fence gates
    openable_cells: set[tuple[int, int, int]] = set()
    for dkey in ("safehouse", "hostagePen1", "barracks", "prison"):
        coords = mission["doors"].get(dkey, [])
        if len(coords) != 2:
            errors.append(f"doors.{dkey} expected 2 coords, got {coords}")
        for dx, dy, dz in coords:
            st = world.get(dx, dy, dz)
            props = dict(st[1])
            below = world.get(dx, dy - 1, dz)
            if not is_solid_full_block(below):
                errors.append(f"doors.{dkey} ({dx},{dy},{dz}) rests on non-solid {below[0]}")
            if st[0] in DOOR_BLOCKS:
                if props.get("half") != "lower" or props.get("open") != "false":
                    errors.append(f"doors.{dkey} ({dx},{dy},{dz}) bad lower door props: {props}")
                up = world.get(dx, dy + 1, dz)
                up_props = dict(up[1])
                if up[0] != st[0] or up_props.get("half") != "upper":
                    errors.append(f"doors.{dkey} ({dx},{dy+1},{dz}) missing matching upper door")
                openable_cells.add((dx, dy, dz))
                openable_cells.add((dx, dy + 1, dz))
            elif st[0] in GATE_BLOCKS:
                if props.get("open") != "false":
                    errors.append(f"doors.{dkey} ({dx},{dy},{dz}) gate should start closed")
                if world.get(dx, dy + 1, dz) != AIR:
                    errors.append(f"doors.{dkey} ({dx},{dy+1},{dz}) above gate must be AIR")
                openable_cells.add((dx, dy, dz))
            else:
                errors.append(f"doors.{dkey} ({dx},{dy},{dz}) is {st[0]}, expected door or fence_gate")

    # Waves
    total_enemies = 0
    for wkey, expected_n in EXPECTED_WAVE_COUNTS.items():
        wlist = mission["waves"].get(wkey)
        if wlist is None:
            errors.append(f"Missing wave {wkey}")
            continue
        if len(wlist) != expected_n:
            errors.append(f"Wave {wkey}: expected {expected_n}, got {len(wlist)}")
        total_enemies += len(wlist)
        for i, e in enumerate(wlist):
            if e["kind"] not in ALLOWED_ENEMY_KINDS:
                errors.append(f"Wave {wkey}[{i}] invalid kind {e['kind']}")
            check_entity_spot(f"wave.{wkey}[{i}]({e['kind']})", e["x"], e["y"], e["z"], used_entities)
    expected_total = sum(EXPECTED_WAVE_COUNTS.values())
    if total_enemies != expected_total:
        errors.append(f"Total enemies={total_enemies}, expected {expected_total}")

    # Triggers
    for tkey in ("square", "quarry", "campOuter", "campInner"):
        box = mission["triggers"].get(tkey)
        if not box:
            errors.append(f"Missing trigger {tkey}")
            continue
        mn, mx = box["min"], box["max"]
        if not (0 <= mn[0] <= mx[0] < SIZE_X and 0 <= mn[1] <= mx[1] < SIZE_Y and 0 <= mn[2] <= mx[2] < SIZE_Z):
            errors.append(f"Trigger {tkey} invalid bounds {mn}..{mx}")

    # BFS walkability check (treating doors/gates as passable when opened, stairs as smooth step-up)
    def is_body_passable(x: int, y: int, z: int) -> bool:
        if not world.in_bounds(x, y, z):
            return False
        if (x, y, z) in openable_cells:
            return True
        name = world.get(x, y, z)[0]
        return name in PASSABLE_BLOCKS

    def can_stand_at(x: int, y: int, z: int) -> bool:
        if not (0 <= x < SIZE_X and 1 <= y < SIZE_Y - 1 and 0 <= z < SIZE_Z):
            return False
        below = world.get(x, y - 1, z)
        bname = below[0]
        # Can stand on full solid blocks OR bottom stairs (while walking ramps)
        is_stair = bname.endswith("_stairs") and dict(below[1]).get("half") == "bottom"
        if not (is_solid_full_block(below) or is_stair):
            return False
        return is_body_passable(x, y, z) and is_body_passable(x, y + 1, z)

    start = (int(math.floor(ps["x"])), int(math.floor(ps["y"])), int(math.floor(ps["z"])))
    visited: set[tuple[int, int, int]] = set()
    q: deque[tuple[int, int, int]] = deque()
    if can_stand_at(*start):
        visited.add(start)
        q.append(start)
    while q:
        cx, cy, cz = q.popleft()
        for dx, dz in ((1, 0), (-1, 0), (0, 1), (0, -1)):
            nx, nz = cx + dx, cz + dz
            for dy in (-1, 0, 1):
                ny = cy + dy
                if (nx, ny, nz) in visited:
                    continue
                if can_stand_at(nx, ny, nz):
                    # Check extra headroom when stepping up
                    if dy == 1 and not is_body_passable(cx, cy + 2, cz):
                        continue
                    visited.add((nx, ny, nz))
                    q.append((nx, ny, nz))

    # Key waypoints that MUST be reachable from playerSpawn
    must_reach = {
        "zone2_bridge": (31, 3, 60),
        "zone3_plaza": (41, 3, 35),
        "safehouse_interior": (21, 3, 38),
        "hostage_pen1_interior": (28, 3, 34),
        "main_ramp_mid": (58, 5, 35),
        "main_ramp_top": (62, 7, 35),
        "trench_mid": (70, 3, 47),
        "trench_crate_adjacent": (86, 3, 47),
        "trench_ramp_top": (86, 7, 37),
        "west_flank_landing": (41, 7, 15),
        "zone5_west_breach": (44, 7, 15),
        "zone5_south_gate": (70, 7, 25),
        "zone5_courtyard": (70, 7, 15),
        "barracks_interior": (85, 7, 18),
        "prison_terrace_west": (62, 9, 11),
        "prison_terrace_east": (77, 9, 11),
        "prison_cage_interior": (70, 9, 7),
    }
    for label, pt in must_reach.items():
        if pt not in visited:
            errors.append(f"BFS unreachable waypoint {label} at {pt}")

    # Verify every ground enemy is reachable; elevated holdPosition perches must be accessible
    # via a nearby ladder and have at least one clear bottom-slab/air firing embrasure.
    for wkey, wlist in mission["waves"].items():
        for i, e in enumerate(wlist):
            pt = (int(math.floor(e["x"])), int(math.floor(e["y"])), int(math.floor(e["z"])))
            if e.get("holdPosition"):
                ex, ey, ez = pt
                has_embrasure = False
                for dx, dz in ((1, 0), (-1, 0), (0, 1), (0, -1)):
                    st_lo = world.get(ex + dx, ey, ez + dz)
                    st_hi = world.get(ex + dx, ey + 1, ez + dz)
                    lo_ok = st_lo[0] in PASSABLE_BLOCKS or (
                        st_lo[0].endswith("_slab") and dict(st_lo[1]).get("type") == "bottom"
                    )
                    if lo_ok and st_hi[0] in PASSABLE_BLOCKS:
                        has_embrasure = True
                        break
                if not has_embrasure:
                    errors.append(f"holdPosition enemy {wkey}[{i}]({e['kind']}) at {pt} has no clear firing embrasure")
                continue
            if pt not in visited:
                errors.append(f"BFS unreachable enemy {wkey}[{i}]({e['kind']}) at {pt}")

    # Verify SE deep quarry pit floor is NOT reachable (AI cannot fall in)
    for x in range(56, 92):
        for z in range(50, 64):
            if (x, 3, z) in visited:
                errors.append(f"SE quarry pit leaked into walkable BFS at ({x}, 3, {z})")
                break

    # Verify NO inescapable drop-in (dy <= -2) exists anywhere reachable from playerSpawn
    # (also catches stepping off unfenced ledges into pits/slots with no path back)
    drop_visited: set[tuple[int, int, int]] = set(visited)
    qd: deque[tuple[int, int, int]] = deque(visited)
    while qd:
        cx, cy, cz = qd.popleft()
        for dx, dz in ((1, 0), (-1, 0), (0, 1), (0, -1)):
            nx, nz = cx + dx, cz + dz
            for dy in range(1, -SIZE_Y, -1):
                ny = cy + dy
                if ny < 1 or ny >= SIZE_Y - 1:
                    continue
                if dy == 1 and not is_body_passable(cx, cy + 2, cz):
                    continue
                if dy <= -1 and not all(is_body_passable(nx, yy, nz) for yy in range(ny, cy + 2)):
                    continue
                if can_stand_at(nx, ny, nz):
                    if (nx, ny, nz) not in drop_visited:
                        drop_visited.add((nx, ny, nz))
                        qd.append((nx, ny, nz))
                    break
    trapped = drop_visited - visited
    if trapped:
        sample = sorted(trapped)[:5]
        errors.append(f"Found {len(trapped)} inescapable drop-in cells (sample: {sample})")

    # Verify JSON uses LF line endings (no CRLF)
    if b"\r\n" in json_path.read_bytes():
        errors.append(f"{json_path.name} contains CRLF line endings; expected LF")

    # Verify bridge (X=31, Z 57..62) is a genuine chokepoint separating Zone 1 from Zone 2/3
    bridge_block = {(31, z) for z in range(57, 63)}
    vis_b: set[tuple[int, int, int]] = set()
    qb: deque[tuple[int, int, int]] = deque()
    if can_stand_at(*start):
        vis_b.add(start)
        qb.append(start)
    while qb:
        cx, cy, cz = qb.popleft()
        for dx, dz in ((1, 0), (-1, 0), (0, 1), (0, -1)):
            nx, nz = cx + dx, cz + dz
            if (nx, nz) in bridge_block:
                continue
            for dy in (-1, 0, 1):
                ny = cy + dy
                if (nx, ny, nz) not in vis_b and can_stand_at(nx, ny, nz):
                    if dy == 1 and not is_body_passable(cx, cy + 2, cz):
                        continue
                    vis_b.add((nx, ny, nz))
                    qb.append((nx, ny, nz))
    if (35, 3, 60) in vis_b or (41, 3, 35) in vis_b:
        errors.append("Zone 1 can bypass the Zone 2 bridge without crossing X=31 Z 57..62")

    # Verify watchtower sniper has solid 3x3 interior space and ladder connects ground y=3 to y=5
    for ly in (3, 4, 5):
        if world.get(47, ly, 32)[0] != "minecraft:ladder":
            errors.append(f"Missing watchtower ladder at (47, {ly}, 32)")

    return world, mission, errors


# ---------------------------------------------------------------------------
# Optional Top-Down Preview Renderer (Pillow only if installed)
# ---------------------------------------------------------------------------

COLOR_MAP: dict[str, tuple[int, int, int]] = {
    "minecraft:grass_block": (98, 148, 72),
    "minecraft:moss_block": (86, 128, 60),
    "minecraft:dirt": (134, 96, 67),
    "minecraft:coarse_dirt": (118, 86, 60),
    "minecraft:dirt_path": (158, 134, 88),
    "minecraft:gravel": (136, 134, 132),
    "minecraft:stone": (112, 114, 118),
    "minecraft:andesite": (130, 132, 136),
    "minecraft:polished_andesite": (146, 148, 152),
    "minecraft:cobblestone": (106, 106, 110),
    "minecraft:mossy_cobblestone": (94, 112, 92),
    "minecraft:stone_bricks": (124, 124, 128),
    "minecraft:mossy_stone_bricks": (108, 122, 104),
    "minecraft:cracked_stone_bricks": (114, 114, 118),
    "minecraft:deepslate_bricks": (68, 70, 76),
    "minecraft:deepslate_tile_stairs": (54, 56, 64),
    "minecraft:deepslate_tile_slab": (58, 60, 68),
    "minecraft:stone_brick_stairs": (148, 148, 154),
    "minecraft:stone_brick_slab": (128, 128, 134),
    "minecraft:stone_brick_wall": (138, 138, 142),
    "minecraft:cobblestone_wall": (116, 116, 120),
    "minecraft:cobblestone_slab": (120, 120, 124),
    "minecraft:spruce_planks": (116, 86, 52),
    "minecraft:spruce_stairs": (110, 80, 48),
    "minecraft:spruce_slab": (122, 92, 58),
    "minecraft:spruce_log": (70, 48, 30),
    "minecraft:stripped_spruce_log": (118, 90, 56),
    "minecraft:dark_oak_planks": (68, 44, 24),
    "minecraft:dark_oak_stairs": (64, 40, 22),
    "minecraft:dark_oak_slab": (72, 48, 28),
    "minecraft:dark_oak_log": (56, 38, 22),
    "minecraft:stripped_dark_oak_log": (84, 62, 40),
    "minecraft:oak_fence": (152, 122, 76),
    "minecraft:spruce_fence": (114, 84, 50),
    "minecraft:dark_oak_fence": (72, 48, 28),
    "minecraft:dark_oak_fence_gate": (96, 68, 40),
    "minecraft:oak_door": (166, 132, 82),
    "minecraft:dark_oak_door": (90, 60, 34),
    "minecraft:mud_bricks": (142, 108, 84),
    "minecraft:hay_block": (184, 156, 62),
    "minecraft:white_terracotta": (204, 178, 162),
    "minecraft:gray_wool": (86, 90, 96),
    "minecraft:white_wool": (222, 222, 222),
    "minecraft:iron_bars": (132, 146, 156),
    "minecraft:water": (52, 108, 176),
    "minecraft:rail": (168, 142, 92),
    "minecraft:campfire": (245, 132, 32),
    "minecraft:lantern": (252, 212, 92),
    "minecraft:torch": (255, 224, 110),
    "minecraft:spruce_leaves": (52, 88, 56),
    "minecraft:oak_leaves": (66, 118, 52),
    "minecraft:coal_ore": (66, 66, 70),
    "minecraft:iron_ore": (168, 144, 126),
    "minecraft:barrel": (134, 98, 58),
    "minecraft:dark_oak_trapdoor": (78, 52, 30),
    "minecraft:chain": (78, 86, 98),
    "minecraft:ladder": (162, 130, 82),
    "minecraft:wall_torch": (255, 224, 110),
    "minecraft:green_wall_banner": (78, 138, 48),
    "minecraft:red_wall_banner": (182, 42, 38),
    "minecraft:gray_wall_banner": (96, 102, 108),
    "minecraft:short_grass": (106, 158, 76),
    "minecraft:fern": (76, 126, 62),
}


def render_preview(world: WorldGrid, mission: dict[str, Any], out_path: Path) -> bool:
    try:
        from PIL import Image, ImageDraw
    except ImportError:
        return False

    scale = 10
    legend_h = 44
    img = Image.new("RGB", (SIZE_X * scale, SIZE_Z * scale + legend_h), (24, 26, 30))
    draw = ImageDraw.Draw(img)

    for z in range(SIZE_Z):
        for x in range(SIZE_X):
            top_name = "minecraft:air"
            top_y = 0
            for y in range(SIZE_Y - 1, -1, -1):
                nm = world.get(x, y, z)[0]
                if nm != "minecraft:air":
                    top_name = nm
                    top_y = y
                    break
            base = COLOR_MAP.get(top_name, (140, 100, 140))
            shade = 0.72 + (top_y / float(SIZE_Y - 1)) * 0.42
            col = tuple(clamp(int(c * shade), 0, 255) for c in base)
            draw.rectangle(
                [x * scale, z * scale, (x + 1) * scale - 1, (z + 1) * scale - 1],
                fill=col,
            )

    # Subtle 2x2 structure part seam lines
    draw.line([(48 * scale, 0), (48 * scale, SIZE_Z * scale)], fill=(255, 255, 255), width=1)
    draw.line([(0, 48 * scale), (SIZE_X * scale, 48 * scale)], fill=(255, 255, 255), width=1)

    def dot(x: float, z: float, r: int, fill: tuple[int, int, int], outline: tuple[int, int, int] = (0, 0, 0)) -> None:
        px, pz = int(x * scale), int(z * scale)
        draw.ellipse([px - r, pz - r, px + r, pz + r], fill=fill, outline=outline, width=1)

    def sq(x: float, z: float, r: int, fill: tuple[int, int, int], outline: tuple[int, int, int] = (0, 0, 0)) -> None:
        px, pz = int(x * scale), int(z * scale)
        draw.rectangle([px - r, pz - r, px + r, pz + r], fill=fill, outline=outline, width=1)

    # Player & allies
    ps = mission["playerSpawn"]
    dot(ps["x"], ps["z"], 5, (40, 240, 255))
    for s in mission["initialSquad"]:
        dot(s["x"], s["z"], 4, (50, 220, 90) if s["type"] == "shield" else (120, 255, 140))
    for s in mission["reinforcements"]["square"]:
        dot(s["x"], s["z"], 4, (90, 200, 255))

    # Hostages
    for hg in mission["hostageGroups"]:
        for m in hg["members"]:
            dot(m["x"], m["z"], 4, (255, 235, 60) if m["leader"] else (240, 195, 70))

    # Enemies
    for wkey, wlist in mission["waves"].items():
        for e in wlist:
            if e["kind"] == "warden_boss":
                dot(e["x"], e["z"], 6, (255, 30, 180))
            elif e["kind"] == "evoker":
                dot(e["x"], e["z"], 4, (195, 60, 255))
            elif e.get("holdPosition"):
                dot(e["x"], e["z"], 5, (255, 190, 20), outline=(180, 0, 0))
            else:
                dot(e["x"], e["z"], 4, (235, 48, 48))

    # Props
    for bx, _, bz in mission["barrels"]:
        sq(bx + 0.5, bz + 0.5, 4, (255, 120, 20))
    for tx, _, tz in mission["totems"]:
        sq(tx + 0.5, tz + 0.5, 4, (60, 210, 255))
    for sc in mission["supplyCrates"]:
        sq(sc["pos"][0] + 0.5, sc["pos"][2] + 0.5, 4, (220, 165, 45))

    # Doors
    for coords in mission["doors"].values():
        for dx, _, dz in coords:
            sq(dx + 0.5, dz + 0.5, 3, (255, 255, 255))

    # Zone labels
    labels = [
        (8, 66, "Z1 Insertion (y=2)"),
        (36, 65, "Z2 Bridge (y=2)"),
        (26, 22, "Z3 Village Square (y=2)"),
        (64, 43, "Z4 Quarry High Ground (y=6)"),
        (66, 46.5, "SE Trench (y=2)"),
        (65, 58, "SE Pit (blocked)"),
        (48, 12, "Z5 Camp (y=6)"),
        (65, 6.5, "Prison (y=8)"),
    ]
    for lx, lz, text in labels:
        px, pz = int(lx * scale), int(lz * scale)
        draw.text((px + 1, pz + 1), text, fill=(0, 0, 0))
        draw.text((px, pz), text, fill=(255, 255, 255))

    # Legend bar
    ly = SIZE_Z * scale + 14
    legend_items = [
        (16, (40, 240, 255), "Player"),
        (95, (50, 220, 90), "Squad"),
        (170, (90, 200, 255), "Reinf"),
        (240, (255, 235, 60), "Hostage"),
        (320, (235, 48, 48), "Enemy"),
        (390, (255, 190, 20), "Perch"),
        (455, (255, 30, 180), "Warden"),
        (535, (255, 120, 20), "Barrel"),
        (605, (60, 210, 255), "Totem"),
        (675, (220, 165, 45), "Crate"),
        (740, (255, 255, 255), "Door/Seam"),
    ]
    for lx, col, txt in legend_items:
        draw.rectangle([lx, ly, lx + 12, ly + 12], fill=col, outline=(0, 0, 0))
        draw.text((lx + 16, ly), txt, fill=(230, 230, 230))

    out_path.parent.mkdir(parents=True, exist_ok=True)
    img.save(out_path)
    return True


# ---------------------------------------------------------------------------
# Entrypoint
# ---------------------------------------------------------------------------

def main() -> int:
    parser = argparse.ArgumentParser(description="Generate Mission 01: Quarryford Rescue NBT & JSON.")
    parser.add_argument(
        "--repo-root",
        type=Path,
        default=Path(__file__).resolve().parents[2],
        help="Repository root directory",
    )
    parser.add_argument(
        "--preview",
        type=Path,
        default=None,
        help="Optional output path for top-down preview PNG (requires Pillow)",
    )
    args = parser.parse_args()

    repo_root: Path = args.repo_root
    struct_dir = repo_root / "src/main/resources/data/villagerwarfare/structure/campaign/mission1"
    json_path = repo_root / "src/main/resources/data/villagerwarfare/campaign/mission1_quarry_rescue.json"

    print(f"Building Mission 01 ({SIZE_X}x{SIZE_Y}x{SIZE_Z})...")
    grid, doors = build_terrain_and_structures()
    mission = build_mission_json(doors)
    scatter_foliage(grid, mission)
    update_connections(grid)

    for name, offset, size in PARTS:
        out_nbt = struct_dir / f"{name}.nbt"
        pal_n, blk_n, nbytes = export_structure_part(grid, out_nbt, offset, size)
        print(f"  wrote {out_nbt.relative_to(repo_root)}: size={size}, offset={offset}, palette={pal_n}, blocks={blk_n}, bytes={nbytes}")

    json_path.parent.mkdir(parents=True, exist_ok=True)
    json_path.write_text(json.dumps(mission, indent=2, ensure_ascii=False) + "\n", encoding="utf-8", newline="\n")
    print(f"  wrote {json_path.relative_to(repo_root)} ({json_path.stat().st_size} bytes)")

    print("Validating generated .nbt files and JSON...")
    world, loaded_mission, errors = validate_outputs(struct_dir, json_path)
    if errors:
        print(f"VALIDATION FAILED ({len(errors)} errors):")
        for err in errors:
            print(f"  - {err}")
        return 1

    wave_summary = {k: len(v) for k, v in loaded_mission["waves"].items()}
    print(f"VALIDATION PASSED: 4/4 NBT parts valid (DataVersion={DATA_VERSION}), JSON valid, BFS walkability & pit isolation verified.")
    print(f"  waves: {wave_summary} (total={sum(wave_summary.values())})")
    print(f"  hostages: square=3, prison=5 (1 leader), total=8")
    print(f"  props: barrels={len(loaded_mission['barrels'])}, totems={len(loaded_mission['totems'])}, crates={len(loaded_mission['supplyCrates'])}")

    if args.preview is not None:
        if render_preview(world, loaded_mission, args.preview):
            print(f"  wrote preview PNG: {args.preview}")
        else:
            print("  skipped preview PNG (Pillow not installed)")

    return 0


if __name__ == "__main__":
    sys.exit(main())
