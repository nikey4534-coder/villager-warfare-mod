"""Generates GeckoLib 4 model, animations, 512x512 matte texture, and emissive glowmask
for the Riot Shield Villager ([盾] 防爆盾兵 / shield_villager).

Run from repo root:
    python tools/model_gen/generate_shield_villager_assets.py
"""

from __future__ import annotations

import json
from pathlib import Path

from geo_builder import DualTextureAtlas, GeoModelBuilder, shade

ASSETS = Path(__file__).resolve().parents[2] / "src" / "main" / "resources" / "assets" / "villagerwarfare"

# Shared Villager Warfare military palette
OLIVE_MAIN = (78, 92, 62, 255)
OLIVE_DARK = (52, 64, 44, 255)
CAMO_WOODLAND = (
    (74, 88, 58, 255),
    (52, 64, 44, 255),
    (96, 86, 62, 255),
    (42, 48, 38, 255),
)
GUNMETAL = (66, 72, 78, 255)
GUNMETAL_DARK = (38, 42, 48, 255)
GUNMETAL_LIGHT = (98, 106, 114, 255)
ARMOR_SLATE = (52, 58, 56, 255)
BOOT_DARK = (34, 36, 39, 255)
VILLAGER_SKIN = (188, 138, 108, 255)
GLOW_CYAN_GREEN = (52, 255, 185, 255)
GLOW_STROBE = (225, 255, 250, 255)
GLOW_AMBER = (255, 196, 56, 255)


def matte(color, noise=5, border=-12, emissive=False):
    return lambda atlas, rect: atlas.fill_matte(rect, color, noise=noise, border_delta=border, emissive=emissive)


def camo(palette=CAMO_WOODLAND):
    return lambda atlas, rect: atlas.fill_camo(rect, palette)


def hazard():
    return lambda atlas, rect: atlas.fill_hazard_stripes(rect, stripe_w=2)


def emerald_plate(bg=ARMOR_SLATE):
    return lambda atlas, rect: atlas.draw_emerald_emblem(rect, bg)


def optic_lens(lens=GLOW_CYAN_GREEN):
    return lambda atlas, rect: atlas.draw_glow_optic(rect, GUNMETAL_DARK, lens)


def generate_shield_villager() -> None:
    # 512x512 crisp 1:1 texel atlas for heavy riot armor + full-body ballistic shield
    atlas = DualTextureAtlas(width=512, height=512, seed=404)
    model = GeoModelBuilder("geometry.villagerwarfare.shield_villager", atlas, visible_bounds_w=3.2, visible_bounds_h=3.0)

    model.add_bone("root", [0, 0, 0])
    model.add_bone("body", [0, 12, 0], parent="root")
    model.add_bone("head", [0, 24, 0], parent="body")
    model.add_bone("right_arm", [-5.8, 22, 0], parent="body")
    model.add_bone("pistol", [-5.8, 15.2, -2.5], parent="right_arm")
    model.add_bone("left_arm", [5.8, 22, 0], parent="body")
    model.add_bone("shield", [5.8, 15.5, -5.0], parent="left_arm")
    model.add_bone("left_leg", [2.2, 12, 0], parent="root")
    model.add_bone("right_leg", [-2.2, 12, 0], parent="root")

    # =========================================================================
    # 1. LEGS: armored cargo trousers, heavy shin/knee guards, tactical boots
    # =========================================================================
    for lname, lx in (("left_leg", 0.2), ("right_leg", -4.2)):
        model.add_cube(lname, origin=[lx, 3.0, -2.2], size=[4.0, 9.0, 4.4], painter=camo())
        # Heavy combat boots
        model.add_cube(lname, origin=[lx - 0.2, 0.0, -2.7], size=[4.4, 3.4, 5.2], painter=matte(BOOT_DARK, noise=4))
        # Armored shin & knee plates
        model.add_cube(lname, origin=[lx + 0.2, 3.6, -2.8], size=[3.6, 4.6, 0.9], painter=matte(ARMOR_SLATE, noise=4, border=-6))
        model.add_cube(lname, origin=[lx + 0.4, 8.2, -2.6], size=[3.2, 1.6, 0.7], painter=matte(GUNMETAL_DARK, noise=3))

    # =========================================================================
    # 2. BODY: heavy ballistic juggernaut plate carrier, neck collar, groin flap, pack
    # =========================================================================
    model.add_cube("body", origin=[-4.4, 12.0, -2.8], size=[8.8, 12.0, 5.6], painter=camo())
    # Thick ceramic front & rear ballistic armor carrier
    model.add_cube(
        "body",
        origin=[-5.0, 14.0, -3.7],
        size=[10.0, 9.5, 7.4],
        painter=matte(ARMOR_SLATE, noise=5),
        face_painters={"north": emerald_plate(ARMOR_SLATE)},
    )
    # Armored high ballistic throat/neck collar
    model.add_cube("body", origin=[-4.6, 23.0, -3.5], size=[9.2, 2.0, 7.0], painter=matte(OLIVE_DARK, noise=4))
    # Heavy utility belt + ballistic groin armor flap
    model.add_cube("body", origin=[-5.1, 12.0, -3.8], size=[10.2, 2.2, 7.6], painter=matte(BOOT_DARK, noise=4))
    model.add_cube("body", origin=[-3.2, 9.4, -3.7], size=[6.4, 3.0, 1.0], painter=matte(OLIVE_DARK, noise=4))
    # Rear tactical radio pack + spare mag pouches + whip antenna
    model.add_cube("body", origin=[-3.8, 14.8, 3.7], size=[7.6, 7.8, 3.2], painter=matte(OLIVE_MAIN, noise=5))
    model.add_cube("body", origin=[2.4, 22.0, 5.0], size=[0.7, 7.0, 0.7], painter=matte(GUNMETAL_DARK, noise=2, border=0))
    model.add_cube("body", origin=[2.15, 29.0, 4.75], size=[1.2, 1.2, 1.2], painter=matte(GLOW_CYAN_GREEN, noise=0, border=0, emissive=True))

    # =========================================================================
    # 3. HEAD: villager face + heavy riot helmet + ballistic face shield visor
    # =========================================================================
    model.add_cube(
        "head",
        origin=[-4.0, 24.0, -4.0],
        size=[8.0, 10.0, 8.0],
        painter=matte(VILLAGER_SKIN, noise=4, border=-6),
        face_painters={"north": lambda a, r: a.draw_villager_face(r)},
    )
    model.add_cube("head", origin=[-1.0, 23.0, -6.0], size=[2.0, 4.0, 2.0], painter=matte(shade(VILLAGER_SKIN, -10), noise=4, border=-6))
    # Heavy matte ballistic riot helmet dome + rear nape guard
    model.add_cube("head", origin=[-4.9, 29.6, -4.9], size=[9.8, 5.2, 9.8], painter=matte(ARMOR_SLATE, noise=5))
    model.add_cube("head", origin=[-4.8, 26.8, 2.8], size=[9.6, 3.2, 2.3], painter=matte(OLIVE_DARK, noise=4))
    # Side helmet rails & ballistic ear-pro armor
    model.add_cube("head", origin=[-5.5, 26.6, -2.0], size=[1.4, 3.8, 4.2], painter=matte(GUNMETAL_DARK, noise=3))
    model.add_cube("head", origin=[4.1, 26.6, -2.0], size=[1.4, 3.8, 4.2], painter=matte(GUNMETAL_DARK, noise=3))
    # Flip-down armored riot visor frame & glowing cyan tactical HUD lens strip
    model.add_cube(
        "head",
        origin=[-4.6, 28.4, -5.7],
        size=[9.2, 3.4, 1.2],
        painter=matte(GUNMETAL_DARK, noise=3),
        face_painters={"north": optic_lens(GLOW_CYAN_GREEN)},
    )
    # Top helmet amber friend-or-foe strobe marker
    model.add_cube("head", origin=[-1.0, 34.8, 0.5], size=[2.0, 0.9, 2.0], painter=matte(GLOW_AMBER, noise=1, border=0, emissive=True))

    # =========================================================================
    # 4. ARMS: heavy armored pauldrons, padded sleeves, tactical gloves
    # =========================================================================
    # Right arm (weapon hand)
    model.add_cube("right_arm", origin=[-8.0, 12.8, -2.2], size=[3.8, 10.2, 4.4], painter=camo())
    model.add_cube("right_arm", origin=[-8.6, 19.6, -2.8], size=[4.8, 4.2, 5.6], painter=matte(ARMOR_SLATE, noise=5))
    model.add_cube("right_arm", origin=[-8.2, 12.5, -2.4], size=[4.2, 3.0, 4.8], painter=matte(BOOT_DARK, noise=4))
    # Left arm (shield arm, extra thick pauldron & forearm vambrace)
    model.add_cube("left_arm", origin=[4.2, 12.8, -2.2], size=[3.8, 10.2, 4.4], painter=camo())
    model.add_cube("left_arm", origin=[3.8, 19.6, -2.8], size=[4.8, 4.4, 5.6], painter=matte(ARMOR_SLATE, noise=5))
    model.add_cube("left_arm", origin=[4.0, 12.5, -2.5], size=[4.2, 4.6, 5.0], painter=matte(GUNMETAL_DARK, noise=4))

    # =========================================================================
    # 5. PISTOL: sub-voxel modern tactical sidearm with reflex sight & laser
    # =========================================================================
    # Grip
    model.add_cube("pistol", origin=[-6.8, 12.2, -3.2], size=[1.5, 3.2, 2.0], painter=matte(BOOT_DARK, noise=3))
    # Frame & slide
    model.add_cube("pistol", origin=[-6.9, 15.0, -9.2], size=[1.7, 1.8, 7.6], painter=matte(GUNMETAL, noise=4, border=-6))
    # Muzzle compensator / threaded barrel tip
    model.add_cube("pistol", origin=[-6.65, 15.3, -11.0], size=[1.2, 1.2, 2.0], painter=matte(GUNMETAL_DARK, noise=3))
    # Top micro reflex optic with glowing green dot
    model.add_cube(
        "pistol",
        origin=[-6.6, 16.8, -5.8],
        size=[1.1, 1.0, 1.8],
        painter=matte(GUNMETAL_DARK, noise=2),
        face_painters={"north": optic_lens(GLOW_CYAN_GREEN), "south": optic_lens(GLOW_CYAN_GREEN)},
    )
    # Under-barrel mini laser module
    model.add_cube(
        "pistol",
        origin=[-6.6, 14.0, -8.8],
        size=[1.1, 1.0, 2.8],
        painter=matte(GUNMETAL_DARK, noise=2),
        face_painters={"north": optic_lens(GLOW_CYAN_GREEN)},
    )

    # =========================================================================
    # 6. SHIELD: imposing full-body modern ballistic riot shield (parent: left_arm)
    #    Width ~15 units (0.94 blk), Height ~23.5 units (1.47 blk), hidden on toss!
    # =========================================================================
    # Forearm brace & rear grab handle connecting cleanly to left forearm
    model.add_cube("shield", origin=[4.4, 14.5, -5.8], size=[3.2, 2.2, 3.0], painter=matte(BOOT_DARK, noise=3))
    model.add_cube("shield", origin=[2.5, 14.8, -6.8], size=[6.6, 1.4, 1.2], painter=matte(GUNMETAL_DARK, noise=3))

    # Main heavy composite armor slab (centered at x=3.8 so left_arm inward hold covers full torso)
    # Lower & mid armored plate
    model.add_cube(
        "shield",
        origin=[-3.4, 5.6, -8.8],
        size=[14.4, 15.4, 1.8],
        painter=matte(ARMOR_SLATE, noise=5),
        face_painters={"north": emerald_plate(ARMOR_SLATE)},
    )
    # Bottom yellow-black hazard warning apron strip
    model.add_cube(
        "shield",
        origin=[-3.6, 3.6, -9.0],
        size=[14.8, 2.2, 2.0],
        painter=matte(GUNMETAL_DARK, noise=4),
        face_painters={"north": hazard(), "east": hazard(), "west": hazard()},
    )
    # Upper shield frame surrounding the armored viewport (with right-side pistol notch cut cleanly!)
    # Left pillar of viewport frame
    model.add_cube("shield", origin=[7.2, 21.0, -8.8], size=[3.8, 4.2, 1.8], painter=matte(OLIVE_DARK, noise=4))
    # Right pillar (slightly narrower to leave right-side tactical pistol firing notch!)
    model.add_cube("shield", origin=[-2.6, 21.0, -8.8], size=[2.6, 4.2, 1.8], painter=matte(OLIVE_DARK, noise=4))
    # Top armored deflection brow
    model.add_cube("shield", origin=[-3.2, 25.0, -8.6], size=[14.0, 2.2, 2.2], painter=matte(GUNMETAL_DARK, noise=4))

    # Glowing cyan-green ballistic glass viewport window
    model.add_cube(
        "shield",
        origin=[0.0, 21.2, -8.5],
        size=[7.2, 3.6, 1.2],
        painter=matte(GUNMETAL_DARK, noise=2),
        face_painters={"north": optic_lens(GLOW_CYAN_GREEN), "south": optic_lens(GLOW_CYAN_GREEN)},
    )

    # Twin high-intensity tactical strobe flashlights flanking the viewport
    model.add_cube(
        "shield",
        origin=[8.0, 21.8, -9.4],
        size=[2.0, 2.2, 1.0],
        painter=matte(GUNMETAL_DARK, noise=2),
        face_painters={"north": matte(GLOW_STROBE, noise=0, border=0, emissive=True)},
    )
    model.add_cube(
        "shield",
        origin=[-2.2, 21.8, -9.4],
        size=[2.0, 2.2, 1.0],
        painter=matte(GUNMETAL_DARK, noise=2),
        face_painters={"north": matte(GLOW_STROBE, noise=0, border=0, emissive=True)},
    )

    # Front vertical armor bumper ribs on shield edges
    model.add_cube("shield", origin=[10.2, 5.8, -9.2], size=[1.2, 19.2, 0.8], painter=matte(GUNMETAL_LIGHT, noise=4))
    model.add_cube("shield", origin=[-3.6, 5.8, -9.2], size=[1.2, 15.2, 0.8], painter=matte(GUNMETAL_LIGHT, noise=4))

    model.save(ASSETS / "geo" / "entity" / "shield_villager.geo.json")
    atlas.save(
        ASSETS / "textures" / "entity" / "shield_villager.png",
        ASSETS / "textures" / "entity" / "shield_villager_glowmask.png",
    )

    # =========================================================================
    # 7. Animations (shielded march, brace, bash, 0.5s drop_shield, unshielded)
    # =========================================================================
    animations = {
        "format_version": "1.8.0",
        "animations": {
            "animation.shield_villager.idle": {
                "loop": True,
                "animation_length": 2.4,
                "bones": {
                    "left_arm": {
                        "rotation": {
                            "0.0": [-46, -24, 0],
                            "1.2": [-44, -24, 0],
                            "2.4": [-46, -24, 0],
                        }
                    },
                    "shield": {
                        "rotation": [46, 24, 0],
                        "position": [-2.2, 1.2, -1.0],
                    },
                    "right_arm": {
                        "rotation": {
                            "0.0": [-72, 10, 0],
                            "1.2": [-70, 10, 0],
                            "2.4": [-72, 10, 0],
                        }
                    },
                    "pistol": {
                        "rotation": [72, -10, 0],
                        "position": [0.6, 2.2, -2.2],
                    },
                },
            },
            "animation.shield_villager.walk": {
                "loop": True,
                "animation_length": 0.9,
                "bones": {
                    "left_leg": {
                        "rotation": {
                            "0.0": [24, 0, 0],
                            "0.45": [-24, 0, 0],
                            "0.9": [24, 0, 0],
                        }
                    },
                    "right_leg": {
                        "rotation": {
                            "0.0": [-24, 0, 0],
                            "0.45": [24, 0, 0],
                            "0.9": [-24, 0, 0],
                        }
                    },
                    "body": {
                        "position": {
                            "0.0": [0, 0, 0],
                            "0.225": [0, 0.4, 0],
                            "0.45": [0, 0, 0],
                            "0.675": [0, 0.4, 0],
                            "0.9": [0, 0, 0],
                        }
                    },
                    "left_arm": {"rotation": [-50, -26, 0]},
                    "shield": {"rotation": [50, 26, 0], "position": [-2.4, 1.4, -1.2]},
                    "right_arm": {"rotation": [-74, 10, 0]},
                    "pistol": {"rotation": [74, -10, 0], "position": [0.6, 2.3, -2.4]},
                },
            },
            "animation.shield_villager.brace": {
                "loop": True,
                "animation_length": 1.2,
                "bones": {
                    "body": {
                        "position": [0, -1.6, 0.6],
                        "rotation": [8, -10, 0],
                    },
                    "left_leg": {"rotation": [-12, 0, 0]},
                    "right_leg": {"rotation": [14, 0, 0]},
                    "left_arm": {"rotation": [-56, -32, 0]},
                    "shield": {"rotation": [50, 38, 0], "position": [-2.8, 1.6, -1.8]},
                    "right_arm": {"rotation": [-78, 12, 0]},
                    "pistol": {"rotation": [72, -6, 0], "position": [0.8, 2.2, -2.2]},
                },
            },
            "animation.shield_villager.fire": {
                "loop": False,
                "animation_length": 0.25,
                "bones": {
                    "right_arm": {
                        "rotation": {
                            "0.0": [-74, 10, 0],
                            "0.06": [-88, 10, 0],
                            "0.18": [-73, 10, 0],
                            "0.25": [-74, 10, 0],
                        }
                    },
                    "pistol": {
                        "rotation": {
                            "0.0": [74, -10, 0],
                            "0.06": [82, -10, 0],
                            "0.25": [74, -10, 0],
                        },
                        "position": {
                            "0.0": [0.6, 2.3, -2.4],
                            "0.06": [0.6, 2.5, -1.3],
                            "0.25": [0.6, 2.3, -2.4],
                        },
                    },
                },
            },
            "animation.shield_villager.bash": {
                "loop": False,
                "animation_length": 0.45,
                "bones": {
                    "body": {
                        "rotation": {
                            "0.0": [0, 0, 0],
                            "0.1": [4, 18, 0],
                            "0.22": [-14, -22, 0],
                            "0.45": [0, 0, 0],
                        },
                        "position": {
                            "0.0": [0, 0, 0],
                            "0.22": [0, -0.5, -2.5],
                            "0.45": [0, 0, 0],
                        },
                    },
                    "left_arm": {
                        "rotation": {
                            "0.0": [-50, -26, 0],
                            "0.1": [-38, -14, 0],
                            "0.22": [-72, -32, 0],
                            "0.45": [-50, -26, 0],
                        }
                    },
                    "shield": {
                        "rotation": {
                            "0.0": [50, 26, 0],
                            "0.1": [38, 14, 0],
                            "0.22": [70, 34, 0],
                            "0.45": [50, 26, 0],
                        },
                        "position": {
                            "0.0": [-2.4, 1.4, -1.2],
                            "0.22": [-2.4, 1.8, -4.6],
                            "0.45": [-2.4, 1.4, -1.2],
                        },
                    },
                },
            },
            "animation.shield_villager.drop_shield": {
                "loop": False,
                "animation_length": 0.5,
                "bones": {
                    "body": {
                        "rotation": {
                            "0.0": [0, 0, 0],
                            "0.12": [14, -12, 0],
                            "0.3": [4, 24, 0],
                            "0.5": [0, 0, 0],
                        },
                        "position": {
                            "0.0": [0, 0, 0],
                            "0.15": [0, -1.0, 1.5],
                            "0.5": [0, 0, 0],
                        },
                    },
                    "left_arm": {
                        "rotation": {
                            "0.0": [-50, -26, 0],
                            "0.12": [-28, 12, -16],
                            "0.3": [-32, 62, -46],
                            "0.5": [-68, -28, 0],
                        }
                    },
                    "shield": {
                        "rotation": {
                            "0.0": [50, 26, 0],
                            "0.15": [28, 12, -22],
                            "0.3": [18, -10, -45],
                        },
                        "position": {
                            "0.0": [-2.4, 1.4, -1.2],
                            "0.3": [3.5, 0.5, -2.0],
                        },
                    },
                    "right_arm": {
                        "rotation": {
                            "0.0": [-74, 10, 0],
                            "0.15": [-38, 18, 10],
                            "0.5": [-78, 14, 0],
                        }
                    },
                },
            },
            "animation.shield_villager.idle_unshielded": {
                "loop": True,
                "animation_length": 2.0,
                "bones": {
                    "right_arm": {
                        "rotation": {
                            "0.0": [-78, 14, 0],
                            "1.0": [-75, 14, 0],
                            "2.0": [-78, 14, 0],
                        }
                    },
                    "left_arm": {
                        "rotation": {
                            "0.0": [-76, -34, 0],
                            "1.0": [-73, -34, 0],
                            "2.0": [-76, -34, 0],
                        }
                    },
                    "pistol": {
                        "rotation": [78, -14, 0],
                        "position": [1.8, 2.4, -2.0],
                    },
                },
            },
            "animation.shield_villager.walk_unshielded": {
                "loop": True,
                "animation_length": 0.72,
                "bones": {
                    "left_leg": {
                        "rotation": {
                            "0.0": [30, 0, 0],
                            "0.36": [-30, 0, 0],
                            "0.72": [30, 0, 0],
                        }
                    },
                    "right_leg": {
                        "rotation": {
                            "0.0": [-30, 0, 0],
                            "0.36": [30, 0, 0],
                            "0.72": [-30, 0, 0],
                        }
                    },
                    "body": {
                        "position": {
                            "0.0": [0, 0, 0],
                            "0.18": [0, 0.55, 0],
                            "0.36": [0, 0, 0],
                            "0.54": [0, 0.55, 0],
                            "0.72": [0, 0, 0],
                        }
                    },
                    "right_arm": {"rotation": [-76, 14, 0]},
                    "left_arm": {"rotation": [-74, -34, 0]},
                    "pistol": {"rotation": [76, -14, 0], "position": [1.8, 2.4, -2.0]},
                },
            },
            "animation.shield_villager.fire_unshielded": {
                "loop": False,
                "animation_length": 0.22,
                "bones": {
                    "right_arm": {
                        "rotation": {
                            "0.0": [-78, 14, 0],
                            "0.05": [-92, 14, 0],
                            "0.22": [-78, 14, 0],
                        }
                    },
                    "left_arm": {
                        "rotation": {
                            "0.0": [-76, -34, 0],
                            "0.05": [-88, -34, 0],
                            "0.22": [-76, -34, 0],
                        }
                    },
                    "pistol": {
                        "rotation": {
                            "0.0": [78, -14, 0],
                            "0.05": [86, -14, 0],
                            "0.22": [78, -14, 0],
                        },
                        "position": {
                            "0.0": [1.8, 2.4, -2.0],
                            "0.05": [1.8, 2.6, -1.0],
                            "0.22": [1.8, 2.4, -2.0],
                        },
                    },
                },
            },
        },
    }
    anim_path = ASSETS / "animations" / "entity" / "shield_villager.animation.json"
    anim_path.parent.mkdir(parents=True, exist_ok=True)
    anim_path.write_text(json.dumps(animations, indent=2), encoding="utf-8")
    print("Generated Riot Shield Villager (shield_villager) GeckoLib 4 model, textures, glowmask, and animations.")


if __name__ == "__main__":
    generate_shield_villager()
