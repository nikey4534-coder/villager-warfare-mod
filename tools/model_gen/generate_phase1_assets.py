"""Generates Phase 1 GeckoLib 4 models, animations, textures, glowmasks, and voxel particle sprites.

Run from repo root:
    python tools/model_gen/generate_phase1_assets.py
"""

from __future__ import annotations

import json
import math
from pathlib import Path

from geo_builder import DualTextureAtlas, GeoModelBuilder, shade, write_png

ASSETS = Path(__file__).resolve().parents[2] / "src" / "main" / "resources" / "assets" / "villagerwarfare"

# Shared matte military palette
OLIVE_MAIN = (78, 92, 62, 255)
OLIVE_DARK = (56, 68, 46, 255)
OLIVE_LIGHT = (98, 112, 78, 255)
CAMO_WOODLAND = (
    (74, 88, 58, 255),
    (52, 64, 44, 255),
    (96, 86, 62, 255),
    (42, 48, 38, 255),
)
GUNMETAL = (66, 72, 78, 255)
GUNMETAL_DARK = (42, 46, 52, 255)
GUNMETAL_LIGHT = (96, 104, 112, 255)
ARMOR_SLATE = (60, 66, 62, 255)
BRASS = (208, 168, 58, 255)
BOOT_DARK = (36, 38, 40, 255)
VILLAGER_SKIN = (188, 138, 108, 255)
GLOW_CYAN_GREEN = (52, 255, 185, 255)
GLOW_AMBER = (255, 200, 62, 255)


def matte(color, noise=6, border=-12, emissive=False):
    return lambda atlas, rect: atlas.fill_matte(rect, color, noise=noise, border_delta=border, emissive=emissive)


def camo(palette=CAMO_WOODLAND):
    return lambda atlas, rect: atlas.fill_camo(rect, palette)


def hazard():
    return lambda atlas, rect: atlas.fill_hazard_stripes(rect)


def vented_metal():
    return lambda atlas, rect: atlas.fill_perforated_metal(rect, GUNMETAL, (22, 25, 28, 255))


def emerald_plate(bg=ARMOR_SLATE):
    return lambda atlas, rect: atlas.draw_emerald_emblem(rect, bg)


def optic_lens(lens=GLOW_CYAN_GREEN):
    return lambda atlas, rect: atlas.draw_glow_optic(rect, GUNMETAL_DARK, lens)


def generate_quad_mg_turret() -> None:
    # Full 2x2x2 block scale (32x32x32 model units) with 512x512 crisp 1:1 texel atlas
    atlas = DualTextureAtlas(width=512, height=512, seed=101)
    model = GeoModelBuilder("geometry.villagerwarfare.quad_mg_turret", atlas, visible_bounds_w=4.5, visible_bounds_h=3.5)

    model.add_bone("root", [0, 0, 0])
    model.add_bone("base", [0, 0, 0], parent="root")
    model.add_bone("turret_yaw", [0, 17.5, 0], parent="base")
    model.add_bone("barrel_pitch", [0, 22.0, 0], parent="turret_yaw")
    model.add_bone("barrel_tl", [-4.2, 24.4, 0], parent="barrel_pitch")
    model.add_bone("barrel_tr", [4.2, 24.4, 0], parent="barrel_pitch")
    model.add_bone("barrel_bl", [-4.2, 19.6, 0], parent="barrel_pitch")
    model.add_bone("barrel_br", [4.2, 19.6, 0], parent="barrel_pitch")
    model.add_bone("antenna", [6.0, 27.0, 8.5], parent="turret_yaw")

    # ---- BASE: heavy 2x2 armored platform with yellow-black hazard stripes ----
    model.add_cube(
        "base",
        origin=[-14, 0, -14],
        size=[28, 4, 28],
        painter=matte(ARMOR_SLATE, noise=5),
        face_painters={
            "north": hazard(),
            "south": hazard(),
            "east": hazard(),
            "west": hazard(),
        },
    )
    # 4 heavy corner stabilizer outriggers reaching exact [-16..+16] (2x2 blocks)
    for sx in (-1, 1):
        for sz in (-1, 1):
            ox = -16 if sx < 0 else 10
            oz = -16 if sz < 0 else 10
            model.add_cube("base", origin=[ox, 0, oz], size=[6, 5.5, 6], painter=matte(GUNMETAL_DARK, noise=5))
            model.add_cube("base", origin=[ox + 1, 5.5, oz + 1], size=[4, 2.0, 4], painter=matte(GUNMETAL_LIGHT, noise=4))

    # Central armored pedestal & slewing ring
    model.add_cube(
        "base",
        origin=[-9.5, 4, -9.5],
        size=[19, 9, 19],
        painter=camo(),
        face_painters={
            "north": emerald_plate(OLIVE_DARK),
            "south": emerald_plate(OLIVE_DARK),
        },
    )
    model.add_cube("base", origin=[-7.5, 13, -7.5], size=[15, 4.5, 15], painter=matte(GUNMETAL, noise=5))

    # ---- TURRET_YAW: rotating armored housing, twin ammo drums, targeting pod (height ~32 = 2 blocks) ----
    model.add_cube("turret_yaw", origin=[-8.5, 17.5, -10.0], size=[17, 9.5, 20], painter=camo())
    # Front armored gun shield cheeks
    model.add_cube("turret_yaw", origin=[-10.0, 18.0, -12.0], size=[3.2, 9.0, 6.0], painter=matte(OLIVE_DARK, noise=5))
    model.add_cube("turret_yaw", origin=[6.8, 18.0, -12.0], size=[3.2, 9.0, 6.0], painter=matte(OLIVE_DARK, noise=5))
    # Twin side ammo boxes + brass feed belts
    model.add_cube("turret_yaw", origin=[-13.8, 18.2, -5.0], size=[5.2, 7.2, 10.5], painter=matte(OLIVE_MAIN, noise=5))
    model.add_cube("turret_yaw", origin=[8.6, 18.2, -5.0], size=[5.2, 7.2, 10.5], painter=matte(OLIVE_MAIN, noise=5))
    model.add_cube("turret_yaw", origin=[-9.5, 20.8, -3.5], size=[1.6, 2.0, 6.5], painter=matte(BRASS, noise=8, border=-6))
    model.add_cube("turret_yaw", origin=[7.9, 20.8, -3.5], size=[1.6, 2.0, 6.5], painter=matte(BRASS, noise=8, border=-6))
    # Rear counterbalance electronics box (reaches z = +16)
    model.add_cube(
        "turret_yaw",
        origin=[-6.8, 18.5, 10.0],
        size=[13.6, 7.0, 6.0],
        painter=matte(GUNMETAL_DARK, noise=5),
        face_painters={"south": emerald_plate(GUNMETAL_DARK)},
    )
    # Top optical targeting pod (top at y = 31.8 = 2.0 blocks) with bright glowing green-cyan rangefinder lens
    model.add_cube(
        "turret_yaw",
        origin=[-3.4, 27.0, -6.0],
        size=[6.8, 4.8, 9.0],
        painter=matte(OLIVE_DARK, noise=5),
        face_painters={"north": optic_lens(GLOW_CYAN_GREEN)},
    )
    # Side warning beacon light (glowing amber)
    model.add_cube("turret_yaw", origin=[-7.2, 27.0, 5.5], size=[2.2, 2.5, 2.2], painter=matte(GLOW_AMBER, noise=2, border=0, emissive=True))
    # Whip comm antenna
    model.add_cube("antenna", origin=[5.5, 27.0, 8.0], size=[1.0, 10.5, 1.0], painter=matte(GUNMETAL_DARK, noise=2, border=0))
    model.add_cube("antenna", origin=[5.2, 37.2, 7.7], size=[1.6, 1.6, 1.6], painter=matte(GLOW_CYAN_GREEN, noise=0, border=0, emissive=True))

    # ---- BARREL_PITCH: armored mantlet & quad 2x2 heavy machine gun cluster ----
    model.add_cube("barrel_pitch", origin=[-6.4, 18.4, -12.8], size=[12.8, 7.4, 5.2], painter=matte(GUNMETAL, noise=5))
    # Front iron/optic reflex sight on mantlet
    model.add_cube(
        "barrel_pitch",
        origin=[-1.6, 25.8, -12.4],
        size=[3.2, 2.4, 4.2],
        painter=matte(GUNMETAL_DARK, noise=3),
        face_painters={"north": optic_lens(GLOW_CYAN_GREEN)},
    )

    barrel_specs = [
        ("barrel_tl", -4.2, 24.4),
        ("barrel_tr", 4.2, 24.4),
        ("barrel_bl", -4.2, 19.6),
        ("barrel_br", 4.2, 19.6),
    ]
    for bname, cx, cy in barrel_specs:
        # Perforated cooling jacket
        model.add_cube(bname, origin=[cx - 1.5, cy - 1.5, -23.5], size=[3.0, 3.0, 12.0], painter=vented_metal())
        # Inner steel barrel extending to z = -29.0
        model.add_cube(bname, origin=[cx - 0.9, cy - 0.9, -29.0], size=[1.8, 1.8, 6.0], painter=matte(GUNMETAL_LIGHT, noise=4, border=-6))
        # Flared muzzle flash hider (tip at z = -30.8 = 1.925 blocks from pivot)
        model.add_cube(bname, origin=[cx - 1.3, cy - 1.3, -30.8], size=[2.6, 2.6, 2.2], painter=matte(GUNMETAL_DARK, noise=3, border=-4))

    model.save(ASSETS / "geo" / "entity" / "quad_mg_turret.geo.json")
    atlas.save(
        ASSETS / "textures" / "entity" / "quad_mg_turret.png",
        ASSETS / "textures" / "entity" / "quad_mg_turret_glowmask.png",
    )

    # ---- Animations ----
    animations = {
        "format_version": "1.8.0",
        "animations": {
            "animation.quad_mg_turret.idle": {
                "loop": True,
                "animation_length": 2.0,
                "bones": {
                    "antenna": {
                        "rotation": {
                            "0.0": [0, 0, -2.5],
                            "1.0": [0, 0, 2.5],
                            "2.0": [0, 0, -2.5],
                        }
                    }
                },
            },
            "animation.quad_mg_turret.fire": {
                "loop": True,
                "animation_length": 0.2,
                "bones": {
                    "antenna": {
                        "rotation": {
                            "0.0": [-6.0, 0, -4.0],
                            "0.1": [5.0, 0, 4.0],
                            "0.2": [-6.0, 0, -4.0],
                        }
                    }
                },
            },
        },
    }
    anim_path = ASSETS / "animations" / "entity" / "quad_mg_turret.animation.json"
    anim_path.parent.mkdir(parents=True, exist_ok=True)
    anim_path.write_text(json.dumps(animations, indent=2), encoding="utf-8")


def generate_shotgun_villager() -> None:
    atlas = DualTextureAtlas(width=256, height=256, seed=202)
    model = GeoModelBuilder("geometry.villagerwarfare.shotgun_villager", atlas, visible_bounds_w=2.4, visible_bounds_h=2.6)

    model.add_bone("root", [0, 0, 0])
    model.add_bone("body", [0, 12, 0], parent="root")
    model.add_bone("head", [0, 24, 0], parent="body")
    model.add_bone("right_arm", [-5.5, 22, 0], parent="body")
    model.add_bone("weapon", [-5.5, 16, -2], parent="right_arm")
    model.add_bone("pump_forend", [-5.5, 15.6, -10], parent="weapon")
    model.add_bone("left_arm", [5.5, 22, 0], parent="body")
    model.add_bone("left_leg", [2, 12, 0], parent="root")
    model.add_bone("right_leg", [-2, 12, 0], parent="root")

    # ---- LEGS: olive cargo pants, knee pads, combat boots ----
    for lname, lx in (("left_leg", 0.0), ("right_leg", -4.0)):
        model.add_cube(lname, origin=[lx, 3.0, -2.0], size=[4.0, 9.0, 4.0], painter=camo())
        model.add_cube(lname, origin=[lx - 0.15, 0.0, -2.35], size=[4.3, 3.2, 4.7], painter=matte(BOOT_DARK, noise=4))
        model.add_cube(lname, origin=[lx + 0.4, 5.2, -2.4], size=[3.2, 2.2, 0.8], painter=matte(GUNMETAL_DARK, noise=4, border=-4))

    # ---- BODY: tactical coat, armored chest rig + shotgun shell bandolier + rucksack ----
    model.add_cube("body", origin=[-4.0, 12.0, -2.5], size=[8.0, 12.0, 5.0], painter=camo())
    model.add_cube(
        "body",
        origin=[-4.4, 14.0, -3.1],
        size=[8.8, 9.2, 6.2],
        painter=matte(OLIVE_DARK, noise=5),
        face_painters={"north": lambda a, r: a.draw_bandolier_chest(r, OLIVE_DARK)},
    )
    # Waist utility belt & hip pouches
    model.add_cube("body", origin=[-4.5, 12.0, -3.2], size=[9.0, 2.0, 6.4], painter=matte(BOOT_DARK, noise=4))
    model.add_cube("body", origin=[4.2, 12.2, -1.5], size=[1.3, 2.5, 3.0], painter=matte(OLIVE_MAIN, noise=5))
    model.add_cube("body", origin=[-5.5, 12.2, -1.5], size=[1.3, 2.5, 3.0], painter=matte(OLIVE_MAIN, noise=5))
    # Rear tactical backpack + short antenna
    model.add_cube("body", origin=[-3.2, 15.0, 3.0], size=[6.4, 7.2, 2.8], painter=matte(OLIVE_MAIN, noise=6))
    model.add_cube("body", origin=[2.0, 21.5, 4.2], size=[0.6, 5.5, 0.6], painter=matte(GUNMETAL_DARK, noise=2, border=0))

    # ---- HEAD: villager face + nose + tactical helmet + glowing green tactical visor ----
    model.add_cube(
        "head",
        origin=[-4.0, 24.0, -4.0],
        size=[8.0, 10.0, 8.0],
        painter=matte(VILLAGER_SKIN, noise=4, border=-6),
        face_painters={"north": lambda a, r: a.draw_villager_face(r)},
    )
    # Iconic villager nose on front (-Z)
    model.add_cube("head", origin=[-1.0, 23.0, -6.0], size=[2.0, 4.0, 2.0], painter=matte(shade(VILLAGER_SKIN, -10), noise=4, border=-6))
    # Matte olive tactical helmet shell & side rails
    model.add_cube("head", origin=[-4.6, 29.8, -4.6], size=[9.2, 4.8, 9.2], painter=camo())
    model.add_cube("head", origin=[-4.8, 29.5, -5.2], size=[9.6, 1.4, 2.0], painter=matte(OLIVE_DARK, noise=4, border=-6))
    # Tactical headset ear-pro muffs
    model.add_cube("head", origin=[-5.2, 27.0, -1.5], size=[1.2, 3.2, 3.0], painter=matte(GUNMETAL_DARK, noise=3, border=-4))
    model.add_cube("head", origin=[4.0, 27.0, -1.5], size=[1.2, 3.2, 3.0], painter=matte(GUNMETAL_DARK, noise=3, border=-4))
    # Front tactical helmet goggles with glowing green-cyan visor strip
    model.add_cube(
        "head",
        origin=[-4.2, 30.8, -5.3],
        size=[8.4, 2.2, 1.1],
        painter=matte(GUNMETAL_DARK, noise=2, border=-4),
        face_painters={"north": optic_lens(GLOW_CYAN_GREEN)},
    )

    # ---- ARMS ----
    model.add_cube("right_arm", origin=[-7.5, 13.0, -2.0], size=[3.5, 10.0, 4.0], painter=camo())
    model.add_cube("right_arm", origin=[-7.7, 13.0, -2.2], size=[3.9, 2.8, 4.4], painter=matte(BOOT_DARK, noise=4))
    model.add_cube("left_arm", origin=[4.0, 13.0, -2.0], size=[3.5, 10.0, 4.0], painter=camo())
    model.add_cube("left_arm", origin=[3.8, 13.0, -2.2], size=[3.9, 2.8, 4.4], painter=matte(BOOT_DARK, noise=4))

    # ---- WEAPON: sub-voxel pump-action tactical shotgun (parent: right_arm) ----
    # Stock
    model.add_cube("weapon", origin=[-6.5, 14.3, 1.0], size=[1.8, 2.8, 5.5], painter=matte(BOOT_DARK, noise=4, border=-6))
    # Pistol grip
    model.add_cube("weapon", origin=[-6.3, 12.2, -0.8], size=[1.4, 2.6, 1.8], painter=matte(BOOT_DARK, noise=4, border=-4))
    # Receiver
    model.add_cube("weapon", origin=[-6.6, 14.6, -6.5], size=[2.0, 2.6, 7.6], painter=matte(GUNMETAL, noise=5, border=-8))
    # Top reflex sight with glowing green optic dot
    model.add_cube(
        "weapon",
        origin=[-6.2, 17.2, -5.2],
        size=[1.2, 1.4, 2.4],
        painter=matte(GUNMETAL_DARK, noise=2, border=-4),
        face_painters={"south": optic_lens(GLOW_CYAN_GREEN), "north": optic_lens(GLOW_CYAN_GREEN)},
    )
    # Upper barrel + perforated heat shield
    model.add_cube("weapon", origin=[-6.2, 16.0, -17.5], size=[1.2, 1.2, 11.2], painter=vented_metal())
    # Lower tubular magazine
    model.add_cube("weapon", origin=[-6.1, 14.9, -15.8], size=[1.0, 1.0, 9.5], painter=matte(GUNMETAL_DARK, noise=4, border=-4))
    # Muzzle choke tip
    model.add_cube("weapon", origin=[-6.35, 15.85, -18.5], size=[1.5, 1.5, 1.2], painter=matte(GUNMETAL_LIGHT, noise=3, border=-4))
    # Sliding pump-action forend (animated child bone!)
    model.add_cube("pump_forend", origin=[-6.7, 14.5, -13.2], size=[2.2, 1.8, 4.6], painter=matte(OLIVE_DARK, noise=5, border=-8))

    model.save(ASSETS / "geo" / "entity" / "shotgun_villager.geo.json")
    atlas.save(
        ASSETS / "textures" / "entity" / "shotgun_villager.png",
        ASSETS / "textures" / "entity" / "shotgun_villager_glowmask.png",
    )

    # ---- Animations ----
    animations = {
        "format_version": "1.8.0",
        "animations": {
            "animation.shotgun_villager.idle": {
                "loop": True,
                "animation_length": 2.4,
                "bones": {
                    "right_arm": {
                        "rotation": {
                            "0.0": [-28, 12, 0],
                            "1.2": [-25, 12, 0],
                            "2.4": [-28, 12, 0],
                        }
                    },
                    "left_arm": {
                        "rotation": {
                            "0.0": [-38, -28, 6],
                            "1.2": [-35, -28, 6],
                            "2.4": [-38, -28, 6],
                        }
                    },
                    "weapon": {
                        "rotation": [24, -10, 0],
                        "position": [1.5, 1.5, -1.0],
                    },
                },
            },
            "animation.shotgun_villager.walk": {
                "loop": True,
                "animation_length": 0.8,
                "bones": {
                    "left_leg": {
                        "rotation": {
                            "0.0": [28, 0, 0],
                            "0.4": [-28, 0, 0],
                            "0.8": [28, 0, 0],
                        }
                    },
                    "right_leg": {
                        "rotation": {
                            "0.0": [-28, 0, 0],
                            "0.4": [28, 0, 0],
                            "0.8": [-28, 0, 0],
                        }
                    },
                    "body": {
                        "position": {
                            "0.0": [0, 0, 0],
                            "0.2": [0, 0.5, 0],
                            "0.4": [0, 0, 0],
                            "0.6": [0, 0.5, 0],
                            "0.8": [0, 0, 0],
                        }
                    },
                    "right_arm": {
                        "rotation": [-52, 10, 0],
                    },
                    "left_arm": {
                        "rotation": [-58, -32, 4],
                    },
                    "weapon": {
                        "rotation": [48, -8, 0],
                        "position": [1.8, 2.2, -1.5],
                    },
                },
            },
            "animation.shotgun_villager.aim": {
                "loop": True,
                "animation_length": 1.6,
                "bones": {
                    "right_arm": {
                        "rotation": [-78, 8, 0],
                    },
                    "left_arm": {
                        "rotation": [-74, -36, 4],
                    },
                    "weapon": {
                        "rotation": [76, -8, 0],
                        "position": [2.2, 2.8, -1.8],
                    },
                },
            },
            "animation.shotgun_villager.fire_pump": {
                "loop": False,
                "animation_length": 0.72,
                "bones": {
                    "right_arm": {
                        "rotation": {
                            "0.0": [-78, 8, 0],
                            "0.08": [-94, 8, 0],
                            "0.22": [-76, 8, 0],
                            "0.72": [-78, 8, 0],
                        }
                    },
                    "left_arm": {
                        "rotation": {
                            "0.0": [-74, -36, 4],
                            "0.08": [-88, -36, 4],
                            "0.28": [-66, -42, 4],
                            "0.44": [-56, -46, 4],
                            "0.58": [-74, -36, 4],
                            "0.72": [-74, -36, 4],
                        }
                    },
                    "weapon": {
                        "rotation": {
                            "0.0": [76, -8, 0],
                            "0.08": [84, -8, 0],
                            "0.24": [74, -8, 0],
                            "0.72": [76, -8, 0],
                        },
                        "position": {
                            "0.0": [2.2, 2.8, -1.8],
                            "0.08": [2.2, 2.8, -0.2],
                            "0.24": [2.2, 2.8, -1.8],
                            "0.72": [2.2, 2.8, -1.8],
                        },
                    },
                    "pump_forend": {
                        "position": {
                            "0.0": [0, 0, 0],
                            "0.26": [0, 0, 0],
                            "0.44": [0, 0, 3.0],
                            "0.58": [0, 0, 0],
                            "0.72": [0, 0, 0],
                        }
                    },
                },
            },
        },
    }
    anim_path = ASSETS / "animations" / "entity" / "shotgun_villager.animation.json"
    anim_path.parent.mkdir(parents=True, exist_ok=True)
    anim_path.write_text(json.dumps(animations, indent=2), encoding="utf-8")


def generate_particle_textures() -> None:
    pdir = ASSETS / "textures" / "particle"
    pdir.mkdir(parents=True, exist_ok=True)

    # 1. voxel_smoke.png (16x16 blocky stepped white cloud square)
    w, h = 16, 16
    smoke = bytearray(w * h * 4)
    for y in range(h):
        for x in range(w):
            in_core = 2 <= x <= 13 and 2 <= y <= 13
            in_trim = (1 <= x <= 14 and 4 <= y <= 11) or (4 <= x <= 11 and 1 <= y <= 14)
            if in_core or in_trim:
                hi = 250 if (x < 9 and y < 9) else (228 if (x < 12 and y < 12) else 202)
                alpha = 235 if in_core else 175
                idx = (y * w + x) * 4
                smoke[idx : idx + 4] = bytes((hi, hi, hi, alpha))
    write_png(pdir / "voxel_smoke.png", w, h, smoke)

    # 2. muzzle_flash.png (16x16 crisp 8-point pixel star burst)
    flash = bytearray(w * h * 4)
    cx, cy = 7.5, 7.5
    for y in range(h):
        for x in range(w):
            dx = abs(x - cx)
            dy = abs(y - cy)
            dist = math.hypot(dx, dy)
            on_axis = (dx <= 1.5 and dy <= 7.0) or (dy <= 1.5 and dx <= 7.0)
            on_diag = abs(dx - dy) <= 1.2 and dist <= 6.2
            in_core = dist <= 2.8
            if in_core:
                col = (255, 255, 245, 255)
            elif on_axis or on_diag:
                fade = max(0.0, 1.0 - dist / 7.5)
                col = (255, int(195 + 60 * fade), int(65 + 140 * fade), int(255 * (0.45 + 0.55 * fade)))
            else:
                continue
            idx = (y * w + x) * 4
            flash[idx : idx + 4] = bytes(col)
    write_png(pdir / "muzzle_flash.png", w, h, flash)

    # 3. voxel_debris.png (8x8 solid beveled white voxel cube, tinted at runtime)
    dw, dh = 8, 8
    debris = bytearray(dw * dh * 4)
    for y in range(dh):
        for x in range(dw):
            if 1 <= x <= 6 and 1 <= y <= 6:
                v = 255 if (x <= 4 and y <= 4) else (225 if (x <= 5 and y <= 5) else 195)
                idx = (y * dw + x) * 4
                debris[idx : idx + 4] = bytes((v, v, v, 255))
    write_png(pdir / "voxel_debris.png", dw, dh, debris)

    # 4. debris_metal.png (16x16 neutral riveted metal plate for 3D mechanical wreckage, tinted at runtime)
    import random
    rng = random.Random(777)
    mw, mh = 16, 16
    metal = bytearray(mw * mh * 4)
    for y in range(mh):
        for x in range(mw):
            edge = x == 0 or y == 0 or x == mw - 1 or y == mh - 1
            rivet = x in (2, mw - 3) and y in (2, mh - 3)
            v = 165 if edge else (148 if rivet else max(0, min(255, 232 + rng.randint(-14, 14))))
            idx = (y * mw + x) * 4
            metal[idx : idx + 4] = bytes((v, v, v, 255))
    write_png(pdir / "debris_metal.png", mw, mh, metal)


def main() -> None:
    generate_quad_mg_turret()
    generate_shotgun_villager()
    generate_particle_textures()
    print("Generated Phase 1 GeckoLib 4 models, animations, textures, glowmasks, and particles.")


if __name__ == "__main__":
    main()
