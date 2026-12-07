"""Generate a crisp Minecraft-voxel-style emerald military emblem .ico icon (pure stdlib)."""

from __future__ import annotations

import struct
import zlib
from pathlib import Path


def make_png_bytes(width: int, height: int, rgba: bytearray) -> bytes:
    def chunk(ctype: bytes, data: bytes) -> bytes:
        crc = zlib.crc32(ctype + data) & 0xFFFFFFFF
        return struct.pack(">I", len(data)) + ctype + data + struct.pack(">I", crc)

    raw = bytearray()
    stride = width * 4
    for y in range(height):
        raw.append(0)
        raw.extend(rgba[y * stride : (y + 1) * stride])

    ihdr = struct.pack(">IIBBBBB", width, height, 8, 6, 0, 0, 0)
    return b"\x89PNG\r\n\x1a\n" + chunk(b"IHDR", ihdr) + chunk(b"IDAT", zlib.compress(bytes(raw), 9)) + chunk(b"IEND", b"")


def render_icon(size: int) -> bytes:
    # Draw on a 16x16 crisp pixel grid and nearest-neighbor upscale to `size`
    grid = [[(0, 0, 0, 0) for _ in range(16)] for _ in range(16)]

    bg_dark = (42, 50, 38, 255)
    bg_olive = (68, 82, 54, 255)
    border = (26, 30, 26, 255)
    hazard_y = (232, 185, 35, 255)
    hazard_d = (34, 38, 42, 255)
    em_dark = (22, 168, 96, 255)
    em_mid = (48, 238, 148, 255)
    em_hi = (165, 255, 212, 255)
    reticle = (240, 252, 255, 255)

    for y in range(16):
        for x in range(16):
            if (x in (0, 15) and y in (0, 15)):
                continue  # subtle rounded voxel corner
            if x in (0, 15) or y in (0, 15):
                grid[y][x] = border
            elif y >= 13:
                # Bottom yellow-black hazard stripe trim
                grid[y][x] = hazard_y if ((x + y) // 2) % 2 == 0 else hazard_d
            elif x == 1 or x == 14 or y == 1:
                grid[y][x] = bg_dark
            else:
                grid[y][x] = bg_olive

    # Central glowing emerald diamond emblem
    cx, cy = 7.5, 6.5
    for y in range(2, 12):
        for x in range(2, 14):
            d = abs(x - cx) + abs(y - cy)
            if d <= 4.0:
                if d <= 1.2:
                    grid[y][x] = em_hi
                elif d <= 2.6:
                    grid[y][x] = em_mid
                else:
                    grid[y][x] = em_dark

    # Crisp tactical crosshair ticks
    for p in (2, 3, 12, 13):
        grid[6][p] = reticle
        grid[7][p] = reticle
    for p in (2, 3):
        grid[p][7] = reticle
        grid[p][8] = reticle
    grid[11][7] = reticle
    grid[11][8] = reticle

    rgba = bytearray(size * size * 4)
    scale = size // 16
    for y in range(size):
        sy = y // scale
        for x in range(size):
            sx = x // scale
            idx = (y * size + x) * 4
            rgba[idx : idx + 4] = bytes(grid[sy][sx])
    return make_png_bytes(size, size, rgba)


def write_ico(path: Path, sizes: tuple[int, ...] = (32, 64)) -> None:
    images = [(s, render_icon(s)) for s in sizes]
    header = struct.pack("<HHH", 0, 1, len(images))
    offset = 6 + 16 * len(images)
    entries = bytearray()
    payload = bytearray()
    for s, png in images:
        dim = 0 if s >= 256 else s
        entries.extend(struct.pack("<BBBBHHII", dim, dim, 0, 0, 1, 32, len(png), offset))
        payload.extend(png)
        offset += len(png)
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_bytes(header + bytes(entries) + bytes(payload))


if __name__ == "__main__":
    out = Path(__file__).resolve().parent / "villager_warfare.ico"
    write_ico(out, (32, 64))
    print(f"Wrote icon: {out} ({out.stat().st_size} bytes)")
