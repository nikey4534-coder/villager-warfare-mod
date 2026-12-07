"""Generates GeckoLib 4 model, animations, 1024x1024 matte texture, and emissive glowmask
for the 3x3x4 Heavy Cannon Turret (cannon_turret).

Run from repo root:
    python tools/model_gen/generate_cannon_turret_assets.py
"""

from __future__ import annotations

import json
from pathlib import Path

from geo_builder import DualTextureAtlas, GeoModelBuilder

ASSETS = Path(__file__).resolve().parents[2] / "src" / "main" / "resources" / "assets" / "villagerwarfare"

# Shared matte military palette matching Villager Warfare art direction
OLIVE_MAIN = (78, 92, 62, 255)
OLIVE_DARK = (54, 66, 44, 255)
CAMO_WOODLAND = (
    (74, 88, 58, 255),
    (52, 64, 44, 255),
    (96, 86, 62, 255),
    (42, 48, 38, 255),
)
GUNMETAL = (66, 72, 78, 255)
GUNMETAL_DARK = (40, 44, 50, 255)
GUNMETAL_LIGHT = (98, 106, 114, 255)
ARMOR_SLATE = (58, 64, 60, 255)
BRASS = (212, 172, 58, 255)
GLOW_CYAN_GREEN = (52, 255, 185, 255)
GLOW_AMBER = (255, 188, 48, 255)
GLOW_ORANGE = (255, 126, 38, 255)


def matte(color, noise=6, border=-12, emissive=False):
    return lambda atlas, rect: atlas.fill_matte(rect, color, noise=noise, border_delta=border, emissive=emissive)


def camo(palette=CAMO_WOODLAND):
    return lambda atlas, rect: atlas.fill_camo(rect, palette)


def hazard():
    return lambda atlas, rect: atlas.fill_hazard_stripes(rect, stripe_w=3)


def vented_metal():
    return lambda atlas, rect: atlas.fill_perforated_metal(rect, GUNMETAL, (22, 25, 28, 255))


def emerald_plate(bg=ARMOR_SLATE):
    return lambda atlas, rect: atlas.draw_emerald_emblem(rect, bg)


def optic_lens(lens=GLOW_CYAN_GREEN):
    return lambda atlas, rect: atlas.draw_glow_optic(rect, GUNMETAL_DARK, lens)


def generate_cannon_turret() -> None:
    # Full 3x3x4 block scale (48x48x64 model units) with 1024x1024 crisp 1:1 texel atlas
    atlas = DualTextureAtlas(width=1024, height=1024, seed=303)
    model = GeoModelBuilder("geometry.villagerwarfare.cannon_turret", atlas, visible_bounds_w=8.5, visible_bounds_h=5.5)

    model.add_bone("root", [0, 0, 0])
    model.add_bone("base", [0, 0, 0], parent="root")
    model.add_bone("turret_yaw", [0, 30.0, 0], parent="base")
    model.add_bone("barrel_pitch", [0, 41.0, -13.0], parent="turret_yaw")
    model.add_bone("cannon_barrel", [0, 41.0, -13.0], parent="barrel_pitch")
    model.add_bone("radar_dish", [9.5, 56.5, 10.5], parent="turret_yaw")
    model.add_bone("antenna_l", [-12.5, 50.0, 14.5], parent="turret_yaw")
    model.add_bone("antenna_r", [12.5, 50.0, 14.5], parent="turret_yaw")

    # =========================================================================
    # 1. BASE: 3x3 heavy armored bunker foundation ([-24..+24] X/Z, y=0..30)
    # =========================================================================
    model.add_cube(
        "base",
        origin=[-21.0, 0.0, -21.0],
        size=[42.0, 7.0, 42.0],
        painter=matte(ARMOR_SLATE, noise=5),
        face_painters={
            "north": hazard(),
            "south": hazard(),
            "east": hazard(),
            "west": hazard(),
        },
    )

    # 4 corner hydraulic stabilizer outriggers reaching exact [-24..+24] (3.0x3.0 blocks)
    for sx in (-1, 1):
        for sz in (-1, 1):
            ox = -24.0 if sx < 0 else 16.0
            oz = -24.0 if sz < 0 else 16.0
            # Heavy ground anchor pad
            model.add_cube("base", origin=[ox, 0.0, oz], size=[8.0, 5.0, 8.0], painter=matte(GUNMETAL_DARK, noise=5))
            # Armored outrigger housing
            model.add_cube("base", origin=[ox + 1.0, 5.0, oz + 1.0], size=[6.0, 7.0, 6.0], painter=matte(OLIVE_DARK, noise=5))
            # Hydraulic piston rod
            model.add_cube("base", origin=[ox + 2.25, 12.0, oz + 2.25], size=[3.5, 5.0, 3.5], painter=matte(GUNMETAL_LIGHT, noise=4))
            # Corner safety beacon cap (glowing amber)
            model.add_cube(
                "base",
                origin=[ox + 3.0, 17.0, oz + 3.0],
                size=[2.0, 1.5, 2.0],
                painter=matte(GLOW_AMBER, noise=2, border=0, emissive=True),
            )

    # Central fortified pedestal bastion (y=7..23) with 4 glowing Emerald Corps emblems
    model.add_cube(
        "base",
        origin=[-16.5, 7.0, -16.5],
        size=[33.0, 16.0, 33.0],
        painter=camo(),
        face_painters={
            "north": emerald_plate(OLIVE_DARK),
            "south": emerald_plate(OLIVE_DARK),
            "east": emerald_plate(OLIVE_DARK),
            "west": emerald_plate(OLIVE_DARK),
        },
    )

    # 4 armored diagonal corner buttress ribs connecting pedestal to outriggers
    for sx in (-1, 1):
        for sz in (-1, 1):
            bx = -19.0 if sx < 0 else 14.0
            bz = -19.0 if sz < 0 else 14.0
            model.add_cube("base", origin=[bx, 7.0, bz], size=[5.0, 13.5, 5.0], painter=matte(ARMOR_SLATE, noise=5))

    # 4 recessed louver ventilation panels around pedestal waist
    model.add_cube("base", origin=[-5.0, 10.0, -17.3], size=[10.0, 6.0, 0.9], painter=vented_metal())
    model.add_cube("base", origin=[-5.0, 10.0, 16.4], size=[10.0, 6.0, 0.9], painter=vented_metal())
    model.add_cube("base", origin=[-17.3, 10.0, -5.0], size=[0.9, 6.0, 10.0], painter=vented_metal())
    model.add_cube("base", origin=[16.4, 10.0, -5.0], size=[0.9, 6.0, 10.0], painter=vented_metal())

    # Heavy turret ring collar & toothed slewing bearing (y=23..30)
    model.add_cube("base", origin=[-14.0, 23.0, -14.0], size=[28.0, 3.5, 28.0], painter=matte(GUNMETAL_DARK, noise=5))
    model.add_cube("base", origin=[-12.5, 26.5, -12.5], size=[25.0, 3.5, 25.0], painter=vented_metal())

    # =========================================================================
    # 2. TURRET_YAW: Heavy armored cannon casemate (y=30..64, exact 4.0 blocks tall)
    # =========================================================================
    model.add_cube("turret_yaw", origin=[-14.5, 30.0, -14.5], size=[29.0, 20.0, 31.0], painter=camo())

    # Heavy front armored cheeks flanking the gun mantlet opening (clearance at x = ±9.2)
    model.add_cube("turret_yaw", origin=[-16.5, 31.5, -17.5], size=[7.3, 17.0, 8.5], painter=matte(OLIVE_DARK, noise=5))
    model.add_cube("turret_yaw", origin=[9.2, 31.5, -17.5], size=[7.3, 17.0, 8.5], painter=matte(OLIVE_DARK, noise=5))
    # Armored brow overhang above mantlet (pulled higher & back for -45 deg clearance)
    model.add_cube("turret_yaw", origin=[-10.5, 48.2, -16.0], size=[21.0, 2.4, 5.0], painter=matte(ARMOR_SLATE, noise=5))

    # Spaced composite side armor skirts with Emerald Corps insignia
    model.add_cube(
        "turret_yaw",
        origin=[-17.5, 32.5, -9.5],
        size=[3.0, 14.5, 23.0],
        painter=matte(OLIVE_MAIN, noise=5),
        face_painters={"west": emerald_plate(OLIVE_MAIN)},
    )
    model.add_cube(
        "turret_yaw",
        origin=[14.5, 32.5, -9.5],
        size=[3.0, 14.5, 23.0],
        painter=matte(OLIVE_MAIN, noise=5),
        face_painters={"east": emerald_plate(OLIVE_MAIN)},
    )

    # Dual 4-tube smoke grenade discharger clusters on left/right turret shoulders
    for side_x in (-18.6, 16.4):
        model.add_cube("turret_yaw", origin=[side_x, 42.5, -15.5], size=[2.2, 4.2, 4.5], painter=matte(GUNMETAL_DARK, noise=4))
        model.add_cube("turret_yaw", origin=[side_x + 0.3, 44.5, -17.8], size=[1.6, 1.6, 2.5], painter=matte(GUNMETAL_LIGHT, noise=3))
        model.add_cube("turret_yaw", origin=[side_x + 0.3, 42.4, -17.3], size=[1.6, 1.6, 2.2], painter=matte(GUNMETAL_LIGHT, noise=3))

    # Rear autoloader bustle & ammo ready-magazine (extends cleanly to z=+24)
    model.add_cube(
        "turret_yaw",
        origin=[-12.5, 32.5, 16.5],
        size=[25.0, 16.0, 7.5],
        painter=matte(GUNMETAL_DARK, noise=5),
        face_painters={"south": emerald_plate(GUNMETAL_DARK)},
    )
    # Rear cooling radiator vents on bustle flanks
    model.add_cube("turret_yaw", origin=[-13.3, 35.0, 17.5], size=[0.9, 10.0, 5.5], painter=vented_metal())
    model.add_cube("turret_yaw", origin=[12.4, 35.0, 17.5], size=[0.9, 10.0, 5.5], painter=vented_metal())

    # Exposed ready-rack heavy brass artillery rounds clipped to upper side bustle
    for side_x in (-15.0, 13.0):
        for shell_idx in range(3):
            sz = 17.2 + shell_idx * 2.1
            model.add_cube("turret_yaw", origin=[side_x, 38.0, sz], size=[2.0, 5.0, 1.6], painter=matte(BRASS, noise=7, border=-6))
            model.add_cube("turret_yaw", origin=[side_x + 0.2, 43.0, sz + 0.15], size=[1.6, 2.2, 1.3], painter=matte(OLIVE_DARK, noise=4))

    # Roof deck plate & armored commander's cupola (y=50..56.5)
    model.add_cube("turret_yaw", origin=[-12.5, 50.0, -11.0], size=[25.0, 2.0, 24.0], painter=matte(OLIVE_DARK, noise=5))
    model.add_cube(
        "turret_yaw",
        origin=[-10.5, 52.0, -4.5],
        size=[11.5, 4.5, 12.5],
        painter=camo(),
        face_painters={"north": optic_lens(GLOW_CYAN_GREEN)},
    )

    # Top Panoramic Thermal Fire-Control Optics Pod (top at exact y=64.0 = 4.0 blocks!)
    model.add_cube("turret_yaw", origin=[-4.5, 56.5, -5.5], size=[9.0, 2.0, 9.0], painter=matte(GUNMETAL, noise=4))
    model.add_cube(
        "turret_yaw",
        origin=[-5.8, 58.5, -6.5],
        size=[11.6, 5.5, 10.0],
        painter=matte(OLIVE_DARK, noise=5),
        face_painters={"north": optic_lens(GLOW_CYAN_GREEN)},
    )
    # Side glowing laser rangefinder accent on optics pod
    model.add_cube(
        "turret_yaw",
        origin=[5.8, 59.5, -4.0],
        size=[1.4, 3.2, 4.0],
        painter=matte(GUNMETAL_DARK, noise=3),
        face_painters={"north": optic_lens(GLOW_CYAN_GREEN)},
    )

    # Radar mast pedestal & rotating phased-array radar bar (radar_dish bone)
    model.add_cube("turret_yaw", origin=[7.5, 52.0, 8.5], size=[4.0, 4.5, 4.0], painter=matte(GUNMETAL, noise=4))
    model.add_cube(
        "radar_dish",
        origin=[3.5, 56.5, 9.2],
        size=[12.0, 4.2, 2.6],
        painter=matte(GUNMETAL_DARK, noise=4),
        face_painters={"north": optic_lens(GLOW_CYAN_GREEN)},
    )

    # Amber warning strobe beacon on rear-left roof
    model.add_cube(
        "turret_yaw",
        origin=[-11.8, 52.0, 9.0],
        size=[2.8, 3.4, 2.8],
        painter=matte(GLOW_AMBER, noise=2, border=0, emissive=True),
    )

    # Twin rear comm whip antennas staying neatly inside 4.0-block height ceiling
    model.add_cube("antenna_l", origin=[-13.0, 50.0, 14.0], size=[1.0, 12.4, 1.0], painter=matte(GUNMETAL_DARK, noise=2, border=0))
    model.add_cube("antenna_l", origin=[-13.3, 62.4, 13.7], size=[1.6, 1.6, 1.6], painter=matte(GLOW_CYAN_GREEN, noise=0, border=0, emissive=True))
    model.add_cube("antenna_r", origin=[12.0, 50.0, 14.0], size=[1.0, 12.4, 1.0], painter=matte(GUNMETAL_DARK, noise=2, border=0))
    model.add_cube("antenna_r", origin=[11.7, 62.4, 13.7], size=[1.6, 1.6, 1.6], painter=matte(GLOW_CYAN_GREEN, noise=0, border=0, emissive=True))

    # =========================================================================
    # 3. BARREL_PITCH: Armored gun mantlet & recoil cradle (trunnion [0, 41.0, -13.0])
    # =========================================================================
    model.add_cube("barrel_pitch", origin=[-8.2, 35.8, -17.5], size=[16.4, 10.4, 7.0], painter=matte(GUNMETAL, noise=5))
    # Twin flanking hydro-pneumatic recoil recuperator cylinders (clear of ±3.8 bore evacuator)
    model.add_cube("barrel_pitch", origin=[-7.4, 39.2, -23.0], size=[2.4, 3.6, 8.5], painter=matte(GUNMETAL_DARK, noise=4))
    model.add_cube("barrel_pitch", origin=[5.0, 39.2, -23.0], size=[2.4, 3.6, 8.5], painter=matte(GUNMETAL_DARK, noise=4))
    # Under-barrel recoil sled cradle (strictly below y=37.6 bore evacuator)
    model.add_cube("barrel_pitch", origin=[-3.4, 35.8, -24.0], size=[6.8, 1.6, 9.5], painter=matte(ARMOR_SLATE, noise=5))
    # Coaxial gunner laser sight on mantlet right
    model.add_cube(
        "barrel_pitch",
        origin=[5.0, 43.2, -17.8],
        size=[2.8, 2.4, 4.5],
        painter=matte(GUNMETAL_DARK, noise=3),
        face_painters={"north": optic_lens(GLOW_CYAN_GREEN)},
    )

    # =========================================================================
    # 4. CANNON_BARREL: Full-length heavy rifled gun (tip z=-62.0 = 3.875 blk center, 2.375 blk outside base)
    # =========================================================================
    # Thermal-sleeved heavy breech jacket (slides cleanly during 6.0-unit recoil)
    model.add_cube("cannon_barrel", origin=[-3.0, 38.0, -34.5], size=[6.0, 6.0, 21.5], painter=camo())
    # Signature Bore Evacuator (Fume Extractor) bulge with brass band
    model.add_cube("cannon_barrel", origin=[-4.2, 37.6, -42.5], size=[8.4, 7.6, 8.5], painter=matte(GUNMETAL, noise=5))
    model.add_cube("cannon_barrel", origin=[-4.35, 37.5, -39.0], size=[8.7, 7.8, 1.5], painter=matte(BRASS, noise=6, border=-6))
    # Forward rifled steel barrel tube
    model.add_cube("cannon_barrel", origin=[-2.5, 38.5, -56.0], size=[5.0, 5.0, 14.0], painter=matte(GUNMETAL_LIGHT, noise=4, border=-8))
    # Heavy slotted artillery muzzle brake (muzzle tip at exact z=-62.0)
    model.add_cube("cannon_barrel", origin=[-4.0, 37.6, -62.0], size=[8.0, 6.8, 6.5], painter=vented_metal())
    # Side muzzle brake blast deflectors
    model.add_cube("cannon_barrel", origin=[-4.4, 38.6, -61.2], size=[0.55, 4.8, 4.8], painter=matte(GUNMETAL_DARK, noise=3))
    model.add_cube("cannon_barrel", origin=[3.85, 38.6, -61.2], size=[0.55, 4.8, 4.8], painter=matte(GUNMETAL_DARK, noise=3))
    # Subtle hot amber bore rim accent inside muzzle face
    model.add_cube(
        "cannon_barrel",
        origin=[-1.7, 39.3, -62.05],
        size=[3.4, 3.4, 0.3],
        painter=matte(GUNMETAL_DARK, noise=2, border=0),
        face_painters={"north": optic_lens(GLOW_ORANGE)},
    )

    model.save(ASSETS / "geo" / "entity" / "cannon_turret.geo.json")
    atlas.save(
        ASSETS / "textures" / "entity" / "cannon_turret.png",
        ASSETS / "textures" / "entity" / "cannon_turret_glowmask.png",
    )

    # =========================================================================
    # 5. Animations: continuous radar sweep + antenna recoil whip
    # =========================================================================
    animations = {
        "format_version": "1.8.0",
        "animations": {
            "animation.cannon_turret.idle": {
                "loop": True,
                "animation_length": 4.0,
                "bones": {
                    "radar_dish": {
                        "rotation": {
                            "0.0": [0, 0, 0],
                            "2.0": [0, 180, 0],
                            "4.0": [0, 360, 0],
                        }
                    },
                    "antenna_l": {
                        "rotation": {
                            "0.0": [0, 0, -2.5],
                            "2.0": [0, 0, 2.5],
                            "4.0": [0, 0, -2.5],
                        }
                    },
                    "antenna_r": {
                        "rotation": {
                            "0.0": [0, 0, 2.5],
                            "2.0": [0, 0, -2.5],
                            "4.0": [0, 0, 2.5],
                        }
                    },
                },
            },
            "animation.cannon_turret.fire": {
                "loop": False,
                "animation_length": 0.65,
                "bones": {
                    "antenna_l": {
                        "rotation": {
                            "0.0": [0, 0, 0],
                            "0.08": [-16.0, 0, -6.0],
                            "0.26": [9.0, 0, 4.0],
                            "0.45": [-4.0, 0, -2.0],
                            "0.65": [0, 0, 0],
                        }
                    },
                    "antenna_r": {
                        "rotation": {
                            "0.0": [0, 0, 0],
                            "0.08": [-16.0, 0, 6.0],
                            "0.26": [9.0, 0, -4.0],
                            "0.45": [-4.0, 0, 2.0],
                            "0.65": [0, 0, 0],
                        }
                    },
                },
            },
        },
    }
    anim_path = ASSETS / "animations" / "entity" / "cannon_turret.animation.json"
    anim_path.parent.mkdir(parents=True, exist_ok=True)
    anim_path.write_text(json.dumps(animations, indent=2), encoding="utf-8")
    print("Generated 3x3x4 Heavy Cannon Turret (cannon_turret) GeckoLib 4 model, textures, glowmask, and animations.")


if __name__ == "__main__":
    generate_cannon_turret()
