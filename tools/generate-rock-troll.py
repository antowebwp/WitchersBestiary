"""Rock Troll geometry, hand-directed surface atlas and stable combat keyframes."""
import base64
import copy
import io
import json
import math
from pathlib import Path
import random
from uuid import NAMESPACE_URL, uuid5

from PIL import Image, ImageDraw

REPO = Path(__file__).resolve().parents[1]
ASSETS = REPO / "src/main/resources/assets/witchersbestiary"
SIZE = 512
PALETTE = {
    "slate": (126, 118, 110), "shale": (105, 99, 91), "broken": (143, 133, 120),
    "warm": (129, 115, 101), "granite": (120, 108, 101), "seam": (87, 78, 70),
    "skin": (104, 81, 64), "fold": (81, 63, 53), "callus": (119, 96, 74),
    "face": (143, 105, 86), "flush": (138, 92, 77), "nose": (144, 92, 75),
    "socket": (44, 30, 30), "gum": (100, 48, 47), "mouth": (34, 20, 25),
    "tooth": (202, 172, 132), "eye": (212, 155, 74),
    "moss": (100, 107, 57), "moss_tip": (127, 133, 70),
    "hide": (99, 54, 39), "worn_hide": (129, 78, 50), "rope": (165, 122, 74),
    "wood": (124, 91, 64), "bone": (188, 152, 107), "mark": (182, 164, 133),
}
FACES = ("north", "south", "east", "west", "up", "down")
STONE = {"slate", "shale", "broken", "warm", "granite", "seam", "mark"}
SKIN = {"skin", "fold", "callus", "face", "flush", "nose"}
SHADES = {"north": 4, "south": -3, "east": -5, "west": 2, "up": 16, "down": -19}
ZERO = [0, 0, 0]
BONES = {}
PARTS = []
ATLAS = Image.new("RGB", (SIZE, SIZE), (56, 53, 58))


def bone(name, parent, pivot):
    if parent:
        assert parent in BONES
    BONES[name] = {"name": name, "pivot": pivot, "cubes": [],
                   **({"parent": parent} if parent else {})}


def cube(group, name, center, size, material, rotation=None, **faces):
    assert min(size) > 0
    shape = {"origin": [round(c - s / 2, 4) for c, s in zip(center, size)], "size": size, "uv": {}}
    if rotation:
        shape.update(pivot=center, rotation=rotation)
    BONES[group]["cubes"].append(shape)
    PARTS.append((group, name, shape, material, faces))


def anatomy():
    bone("root", None, ZERO)
    bone("hips", "root", [0, 25, 4])
    bone("body", "hips", [0, 29, 4])
    bone("chest", "body", [0, 44, -2])
    bone("back_plates", "chest", [0, 53, 6])
    cube("hips", "Heavy pelvis", [0, 25, 5], [26, 13, 23], "fold")
    cube("body", "Sagging abdomen", [0, 33, -2], [27, 21, 23], "skin", [-15, 0, 0])
    cube("chest", "Forward rib cage", [0, 43.8, -4], [36, 18.9, 28], "skin", [-14, 0, 0])
    cube("chest", "Broad sternum", [-.5, 41, -16.3], [13, 19, 5.2], "callus", [16, -5, -9], down="fold")
    cube("chest", "Seat hollow floor", [0, 53.0, 4.2], [13.6, 3.2, 15.6], "worn_hide",
         east="fold", west="fold", up="skin")
    cube("back_plates", "Narrow seat back", [0, 57, 14.4], [16, 11, 6], "shale", [-12, 0, 0], up="slate")
    cube("back_plates", "Left lower shale shelf", [6.8, 41.1, 16.7], [13.8, 10.1, 10.3], "shale",
         [16, -15, 11], south="slate", down="seam")
    cube("back_plates", "Right lower shale shelf", [-7.8, 39.9, 16.9], [12.4, 8.5, 9.2], "granite",
         [19, 11, -16], up="broken", down="seam")
    cube("back_plates", "Sacral ridge", [-3, 32, 17], [14, 8, 6], "warm", [17, 7, -13])

    bone("neck", "chest", [0, 46, -11])
    bone("head", "neck", [0, 51, -18])
    bone("jaw", "head", [0, 43.5, -18.2])
    cube("neck", "Forward neck", [0, 48, -12], [15.5, 16, 14], "fold", [-24, 0, 0])
    cube("head", "Cranial wedge", [0, 51.5, -21.7], [18, 14, 15], "face",
         [8, 0, 0], up="shale", south="skin")
    cube("head", "Crown outcrop", [-.3, 57.4, -24.3], [17.8, 4, 12.4], "slate", [-13, 6, 3], up="broken")
    cube("head", "Wide hooked nose", [.65, 48.8, -30.4], [5.9, 6.6, 5.8], "nose", [-14, -5, -7], down="socket")
    cube("head", "Sunken throat", [0, 43.7, -25.0], [12.4, 8.6, 5.3], "mouth")
    cube("head", "Upper gum and muzzle", [0, 46.7, -28.35], [12, 3.8, 5], "face", north="flush", down="gum")
    cube("jaw", "Forward chin", [.3, 40.1, -26], [13.6, 5.45, 10.6], "warm",
         [-9, -4, 0], up="gum", north="broken")
    for sign, side in ((-1, "right"), (1, "left")):
        offset = .37 * sign
        cube("head", f"{side} orbital hollow", [sign * 5.1, 51.4 + offset, -28.92], [6.9, 3.3, 2.8],
             "socket", [0, sign * 11, 0])
        cube("head", f"{side} amber eye", [sign * 4.9, 51.48 + offset, -30.14],
             [2.63, 1.86, 1.1], "eye", [0, sign * 12, 0])
        cube("head", f"{side} heavy brow", [sign * 5.48, 54.0 + offset, -30.1],
             [8.2, 3.45, 5.25], "slate", [8, sign * 10, -sign * 13], down="seam", north="broken")
        cube("head", f"{side} cheekbone", [sign * 7.6, 47.1 + offset, -25.9],
             [4.8, 8.4, 7.5], "face", [-16, sign * 17, -sign * 12], north="flush")
        cube("head", f"{side} ear slab", [sign * 9.5, 51.7 + offset, -20.6],
             [3.8, 4.3, 5.7], "flush", [13, sign * 19, sign * 19])
        cube("jaw", f"{side} jaw hinge", [sign * 6.2, 42.6, -21.2],
             [3.45, 7.0, 8.0], "fold", [-20, sign * 13, sign * 13], north="face")
        cube("jaw", f"{side} long tusk", [sign * 5.15, 43.45 + offset, -30.1],
             [2.15, 5.8 + offset, 2.2], "tooth", [-17, sign * 11, sign * 12])
        for i in range(3):
            cube("head", f"{side} upper tooth {i + 1}", [sign * (1.0 + i * 1.78), 44.65 - i * .12, -30.07 + .23 * i],
                 [1.32, 2.1 + .26 * (i % 2), 1.45], "tooth", [9, 0, sign * (i * 6 - 4)])
        for i in range(2):
            cube("jaw", f"{side} lower tooth {i + 1}", [sign * (1.17 + i * 2.12), 42.8 + i * .14, -30 + .16 * i],
                 [1.53, 1.95 - .13 * i, 1.58], "tooth", [-12, 0, -sign * (i + 1) * 5])

        bone(f"{side}_shoulder", "chest", [sign * 17, 53, 2])
        bone(f"{side}_arm", f"{side}_shoulder", [sign * 23, 55, 1])
        bone(f"{side}_forearm", f"{side}_arm", [sign * 29, 34, -.5])
        bone(f"{side}_fist", f"{side}_forearm", [sign * 31, 16, -4])
        bone(f"{side}_leg", "hips", [sign * 9.5, 25, 5])
        bone(f"{side}_shin", f"{side}_leg", [sign * 11.6, 13, 1])
        bone(f"{side}_foot", f"{side}_shin", [sign * 12, 5, 3])

        cube(f"{side}_arm", "Upper arm muscle", [sign * 25.8, 44, 1.8], [14.5, 25, 17.7],
             "skin", [-6, sign * 8, sign * 13])
        cube(f"{side}_arm", "Outer biceps slab", [sign * 29.7, 45.6, .2], [9.5, 16.8, 16.8],
             "shale", [12, sign * 11, sign * 19], north="slate")
        cube(f"{side}_forearm", "Long forearm", [sign * 31, 25.8, -1.6], [14.5, 20.7, 16],
             "fold", [-11, -sign * 6, sign * 5])
        cube(f"{side}_forearm", "Elbow stone", [sign * 32.7, 34.2, 3.7], [12.8, 11, 13],
             "slate", [-18, sign * 15, -sign * 9], south="broken")
        cube(f"{side}_forearm", "Forearm bedrock", [sign * 32.8, 24.9, -5.3],
             [15.9 - sign * .5, 17.4, 10.5], "shale", [-9, sign * 13, -sign * 11], down="seam")
        cube(f"{side}_forearm", "Upper shield fracture", [sign * 33.3, 27.1, -8.8],
             [15.3 - sign * .62, 10.5, 8.4], "slate", [-16, sign * 18, -sign * 9],
             north="mark" if sign == -1 else "slate", up="broken", down="seam")
        cube(f"{side}_forearm", "Lower shield tooth", [sign * 34, 20.25, -9.05],
             [12.0 + sign * .6, 4.8, 8.8], "warm", [11, sign * -12, sign * 13], up="broken", down="seam")
        cube(f"{side}_forearm", "Broken wrist bevel", [sign * 34, 17.9, -5.7], [14.2, 4.1, 12.7],
             "broken", [14, -sign * 17, sign * 11], down="seam")
        cube(f"{side}_fist", "Padded palm", [sign * 32.4, 10.4, -5.6], [17.3, 14.2, 16.2],
             "skin", [-9, sign * 8, sign * 5])
        cube(f"{side}_fist", "Knuckle mantle", [sign * 33.0, 12.7, -9.1], [16.1, 7.8, 11.6],
             "shale", [8, sign * 13, sign * 5], north="slate", down="seam")
        for i in range(4):
            cube(f"{side}_fist", f"Finger block {i + 1}", [sign * (25.9 + i * 4.6), 6.6 + (i % 3) * .75, -10.5 + i * .86],
                 [4.18, 8.1 + (i % 2) * 1.1, 7.8], ("slate", "warm", "slate", "granite")[i],
                 [-17 + i * 5, sign * (9-i), (i - 1.5) * 7], north="broken", down="seam")
        cube(f"{side}_fist", "Hooked thumb", [sign * 24.5, 11.4, -2.7], [5.8, 10.7, 7.0],
             "warm", [16, sign * 16, -sign * 26])

        cube(f"{side}_leg", "Thick thigh", [sign * 10.4, 19.7, 3.2], [14.4, 15, 17.1],
             "skin", [-17, 0, sign * 11])
        cube(f"{side}_leg", "Hip shale", [sign * 14.1, 23.3, -1.8], [8.3, 10.9, 15],
             "warm", [-16, sign * 16, sign * 20])
        cube(f"{side}_shin", "Bound shin", [sign * 12.1, 8.5, 2.3], [12.3, 12, 13.2], "fold",
             [12, 0, sign * 5])
        cube(f"{side}_shin", "Broad kneecap", [sign * 12, 12.0, -3.1], [11.8, 9.0, 6.0],
             "slate", [11, sign * 7, -sign * 9], north="broken")
        cube(f"{side}_foot", "Wide foot", [sign * 12.4, 3.25, -2.1], [14.9, 6.5, 18.5],
             "shale", [0, sign * 7, 0], up="warm")
        for i in range(3):
            cube(f"{side}_foot", f"Toe {i + 1}", [sign * (7.5 + 4.7 * i), 2.6 - .2 * i, -11.2 + i * 1.2],
                 [4.4, 5.05, 6], "broken", [0, sign * (i + 1) * 6, 0])

        cube("chest", f"{side} curved rib slab", [sign * 12.3, 45, -14.1], [13.8, 13.7 + sign * 1.1, 9.5],
             ("slate" if sign > 0 else "granite"), [-15, sign * 23, -sign * 25], down="seam")
        cube("body", f"{side} flank plate", [sign * 14.3, 33.1, 1.6], [8.2, 13.2, 16.4],
             "warm", [9, sign * 13, sign * 20], south="shale")

    # The shoulders build a U around a real central pocket rather than a solid flat cap.
    for side, sign, height, twist in (("left", 1, 0, 1), ("right", -1, 2.6, -1)):
        group = f"{side}_shoulder"
        cube(group, "High trapezius", [sign * 18.5, 58, 2.7], [17, 20, 23], "skin",
             [-17, sign * 14, sign * 19])
        cube(group, "Large summit", [sign * 19.7, 65.2 + height, 1.2], [17.45, 11.6, 19.8],
             "slate", [-14 + twist * 6, sign * 20, sign * 23], up="crusted", south="slate", down="seam")
        cube(group, "Detached crown wedge", [sign * (24.3 + twist), 67.1 + height * .58, 2.4 + twist * 2.1],
             [8.3 + twist * .7, 6.3, 12.2 - twist * 1.2], ("warm" if sign > 0 else "granite"),
             [-8 + twist * 4, -sign * 24, sign * (22 + twist * 5)], up="crusted", down="seam")
        cube(group, "Breaking shoulder shelf", [sign * 26.8, 59.9 + height * .5, -4.7], [14.5, 8.9, 16.1],
             "broken", [-19, sign * 24, sign * 27], up="crusted", down="seam")
        cube(group, "Rear shoulder slab", [sign * 20.5, 58.2 + height, 13.5], [15.3, 12.8, 11.5],
             "shale", [19, sign * 26, -sign * 10], up="crusted", down="seam")
        cube("back_plates", f"{side} diagonal dorsal shield", [sign * 12.3, 51.5, 15.8],
             [13.0, 15.8, 10.6], "slate", [23, sign * 20, sign * 31], up="crusted", south="shale", down="seam")
        cube("back_plates", f"{side} split dorsal tip", [sign * 10.6, 47.2, 20.5 + twist],
             [8.15, 9.1, 5.4], "warm", [29, sign * 12, -sign * 19], up="crusted", down="seam")
        for i, (x, y, z) in enumerate(((12.6, 54.0, 20.0), (15.1, 51.9, 21.3), (9.4, 51.3, 21.8))):
            cube("back_plates", f"{side} hanging fern {i + 1}", [sign * x, y, z],
                 [1.35 + i * .41, 5.6 + i * 1.25, 1.4], "moss", [15, sign * 7, sign * (13 - i * 10)], up="moss_tip")
        for i, (x, y, z, drop) in enumerate(((15, 70, 5, 5), (21, 69, -.8, 7),
                                             (27, 66, -4, 6.2), (25, 66, 9, 9), (17, 65, 18, 7.3))):
            cube(group, f"Moss root {i + 1}", [sign * x, y + height * .55 - drop / 2, z],
                 [1.6 + i % 2 * 1.05, drop, 1.5 + (i % 3) * .65], "moss",
                 [-15 + i * 8, sign * 13, sign * (8 - i * 4)])
        # Growth follows the exposed lip and falls in two localized curtains.
        for i, (x, y, z, drop) in enumerate(((20.8, 64.8, -9.8, 6.7), (24.1, 62.8, -11.9, 5.2),
                                              (28.2, 60.8, -11.7, 4.4))):
            if sign > 0 and i == 1:
                continue
            cube(group, f"Forward moss curtain {i + 1}", [sign * x, y + height * .54, z],
                 [2.4 - i * .29, drop, 2.45], "moss", [-18 + i * 7, sign * 11, sign * (7 + i * 6)],
                 up="moss_tip")
        cube(group, "Matted moss on chipped lip", [sign * (22.1 + twist), 66.6 + height * .54, -10.0],
             [4.5, 2.2, 3.2], "moss", [-16, sign * 21, sign * 12], up="moss_tip")
        cube(group, "Ragged moss on shelf break", [sign * (25.5 + twist), 65.5 + height * .54, -9.55],
             [3.8, 2.05, 2.75], "moss", [-10, sign * -16, sign * 26], up="moss_tip")
        cube(group, "Lichen crest", [sign * 20.2, 70.0 + height, 4.0], [8.9, 2.1, 6.3],
             "moss", [-9, sign * 20, sign * 24], up="moss_tip")

    bone("loincloth", "hips", [0, 26, 2])
    for i, bottom in enumerate((16.1, 12.5, 10.9, 14.3, 11.7, 15.2)):
        height = 28 - bottom
        cube("loincloth", f"Frayed front hide {i + 1}", [(i - 2.5) * 4.15, bottom + height / 2, -11 + abs(i - 2.5) * .7],
             [4.1 + i % 2 * .5, height, 2.3], ("hide", "worn_hide")[i % 2], [-9, (i - 2.5) * 8, (i - 2.5) * 4])
    for i in range(4):
        cube("loincloth", f"Back hide panel {i + 1}", [(i - 1.5) * 5.7, 21.3 + i * .55, 16.9 - abs(i - 1.5) * .8],
             [6, 14.9 - i, 2.65], ("hide", "worn_hide")[i % 2], [15, (i - 1.5) * -12, (i - 1.5) * 7])
    for i in range(12):
        t = i * math.tau / 12
        cube("loincloth", f"Belt twist {i + 1}", [round(14.5 * math.cos(t), 4), 28.1 + (i % 2) * .3,
             round(3.1 + 13.8 * math.sin(t), 4)], [7.6, 2.74, 3.05], "rope",
             [(-1)**i * 9, round(90 - math.degrees(t), 4), 0])
    cube("loincloth", "Bone clasp", [3.8, 26.1, -12.4], [4.3, 4.4, 2.7], "bone", [7, 8, -17])
    cube("loincloth", "Knotted pendant", [5.2, 20.9, -12], [2.9, 8.5, 2.2], "wood", [-12, -17, 13])

    bone("held_rock", "right_fist", [-30.7, 8.5, -15])
    cube("held_rock", "Thrown stone core", [-30.7, 8.5, -15], [8.5, 7.4, 7.6], "slate",
         [20, 13, -12], up="broken")
    cube("held_rock", "Chipped cap", [-30.1, 11.0, -16.2], [6.2, 3.7, 6.6], "warm", [-17, 27, -18])
    cube("held_rock", "Exposed split", [-33.25, 8.1, -14.45], [3.5, 5.5, 6.2], "shale", [6, 21, -17])


def tone(rgb, amount, tint=(0, 0, 0)):
    return tuple(max(0, min(255, c + amount + hue)) for c, hue in zip(rgb, tint))


def fracture(tile, rng, base, face, rooted, worn):
    """Paint strata first, then broken edges, an undershadow and localized growth."""
    w, h = tile.size
    pen = ImageDraw.Draw(tile)
    up = face == "up"
    down = face == "down"
    skew = rng.choice((-1, 1))

    def polygon(points, color):
        pen.polygon([(round((x if skew > 0 else 1 - x) * (w - 1)), round(y * (h - 1)))
                     for x, y in points], fill=color)

    # Broad mapped facets with hard pixel boundaries. They belong to the same stone family.
    ridge = rng.choice((.28, .38, .48))
    shoulder = rng.choice((.59, .67, .75))
    if w >= 5 and h >= 5:
        polygon(((0, 0), (1, 0), (1, .2), (shoulder, .33), (ridge, .27), (0, .53)),
                tone(base, 10 if not down else 5, (3, 1, -2)))
        polygon(((0, .53), (ridge, .27), (shoulder, .33), (.70, .62), (.32, .78), (0, .71)),
                tone(base, rng.choice((-6, 2, 6)), (-2, 1, -3)))
        polygon(((0, .71), (.32, .78), (.70, .62), (1, .54), (1, 1), (0, 1)),
                tone(base, -10 if not up else -7, (1, -2, -3)))
        # A chipped corner reads as a cut plane, with light on the fracture lip.
        polygon(((1, 0), (.81, 0), (.73, .13), (.83, .23), (1, .29)),
                tone(base, -12 if down else 17, (3, 1, -2)))
        polygon(((0, 1), (.31, 1), (.23, .86), (.11, .83), (0, .88)),
                tone(base, -18, (3, -2, -3)))
    if w >= 8 and h >= 7:
        # Planar mineral bands are deliberately broad and intermittent at this texel density.
        for _ in range(2 if w < 15 else 3):
            x = rng.randrange(1, w - 3)
            y = rng.randrange(1, h - 2)
            length = min(w - x, rng.randint(2, 5))
            layer = tone(tile.getpixel((x, y)), rng.choice((-10, 7, 11)), (4, 1, -7))
            pen.line((x, y, x + length - 1, max(0, y - 1)), fill=layer, width=1)
        # Small irregular deposits break up planar bands without single-pixel noise.
        for _ in range(max(2, w * h // 42)):
            x, y = rng.randrange(w - 2), rng.randrange(h - 2)
            dx, dy = rng.choice((2, 3, 4)), rng.choice((2, 3))
            grain = tone(tile.getpixel((x, y)), rng.choice((-12, -7, -4, 5, 8, 12)),
                         rng.choice(((5, 0, -6), (-4, 1, -5), (1, 0, 4))))
            pen.polygon(((x, y+1), (x+1, y), (x+dx-1, y), (x+dx, y+dy-1),
                         (x+dx-2, y+dy), (x+1, y+dy)), fill=grain)
        if not down and rng.randrange(5) != 0:
            x = rng.randrange(w // 4, 3 * w // 4)
            turn = max(1, min(w - 2, x + rng.randint(-3, 3)))
            end = max(1, min(w - 2, turn + skew * rng.randint(1, 4)))
            knee = rng.randrange(max(1, h // 4), max(2, h // 2 + 1))
            length = min(h - 2, knee + rng.randint(2, max(2, h // 3)))
            start = rng.choice((0, 1, max(0, knee // 3)))
            points = [(x, start), (x+skew, knee//2), (turn, knee), (end, length)]
            pen.line(((min(w-1, turn+1), knee), (min(w-1, end+1), length)),
                     fill=tone(base, 13, (2, 0, -5)))
            pen.line(points, fill=tone(base, -35, (1, -2, -3)), width=1)
            if w > 13 and h > 10:
                fork = [(turn, knee), (turn - skew * 3, min(h - 2, knee + 2)),
                        (max(0, min(w - 1, turn - skew * 5)), min(h - 1, knee + 3))]
                pen.line(fork, fill=tone(base, -30), width=1)
    if not down and w >= 6 and h >= 6:
        if rooted:
            moss = PALETTE["moss"]
            lit = PALETTE["moss_tip"]
            lo, hi = rng.choice(((.06, .48), (.41, .83), (.15, .81)))
            reach = rng.choice((.28, .46, .59))
            polygon(((lo, 0), (hi, 0), (hi, .15), (hi - .12, .15), (hi - .14, reach),
                     ((lo + hi) / 2, reach), ((lo + hi) / 2, .30), (lo - .02, .25)),
                    tone(moss, -16 if not up else -4))
            polygon(((lo + .07, .02), (hi - .07, .02), (hi - .10, .12),
                     (hi - .18, .16), (hi - .24, .33), (lo + .12, .21)), tone(moss, 11 if up else 2))
            polygon(((lo + .12, 0), (lo + .29, 0), (lo + .25, .13), (lo + .15, .14)), tone(lit, 9 if up else -7))
        elif rng.randrange(5) == 1 and not worn:
            lichen = tone(base, 17, (4, 8, -13))
            x, y = rng.randrange(1, w - 2), rng.randrange(1, h - 2)
            pen.line((x-1, y+1, x+2, y), fill=lichen)
            pen.line((x, y, x, max(0, y-1)), fill=tone(lichen, 9))
    if worn and w >= 5:
        for x in range(w // 5, max(w // 5 + 1, w - 2), 3):
            y = h - rng.choice((2, 3))
            pen.line((x, y, min(w - 1, x + 1), y), fill=tone(base, 9))
    if not up and not down and h > 4:
        for x in range(0, w - 2, 4):
            if rng.randrange(4):
                pen.line((x, h-1, min(w-1, x + rng.choice((1, 2, 3))), h-1), fill=tone(base, -16))


def organic(tile, material, base, rng):
    w, h = tile.size
    pen = ImageDraw.Draw(tile)
    if material == "eye":
        pen.line((0, 0, w - 1, 0), fill=tone(base, -32))
        pen.line((1, max(1, h - 2), w - 2, max(1, h - 2)), fill=(226, 172, 84))
        if w >= 4 and h >= 3:
            pen.point((w // 2, 1), fill=(81, 47, 31))
            pen.point((max(1, w // 2 - 1), 1), fill=(235, 197, 121))
        return
    if material == "mouth":
        if h >= 4:
            pen.rectangle((0, h * 2 // 3, w - 1, h - 1), fill=tone(base, 17, (12, -2, -4)))
        return
    if material == "tooth":
        if h >= 3:
            pen.line((0, 0, 0, h - 1), fill=tone(base, -25, (0, -3, -6)))
            pen.line((w - 1, 0, w - 1, max(0, h - 2)), fill=tone(base, 19))
        return
    if material == "rope":
        for x in range(-h, w, 4):
            pen.line((x, h - 1, x + h, 0), fill=tone(base, -22), width=1)
            pen.line((x + 1, h - 1, x + h + 1, 0), fill=tone(base, 17), width=1)
        return
    if material in {"moss", "moss_tip"}:
        pen.rectangle((0, 0, w-1, max(0, h // 4)), fill=tone(base, 22, (4, 1, -5)))
        if h > 3:
            pen.line((0, 1, 0, h - 1), fill=tone(base, -20))
            pen.line((w - 1, h//3, w - 1, h - 1), fill=tone(base, -17))
        return

    if w < 4 or h < 4:
        return
    if material in SKIN or material in {"hide", "worn_hide", "wood", "bone", "gum"}:
        # Wrinkles and rubbed highlights follow the anatomy instead of a random speckle grid.
        quarter, half = w // 4, w // 2
        y = max(1, h // 3)
        pen.polygon(((quarter, 0), (w-2, 0), (w-1, y), (half, y+1), (1, y)),
                    fill=tone(base, 12, (4, 0, -4)))
        pen.polygon(((0, h-1), (0, h*2//3), (quarter, h*2//3),
                     (half, h-2), (w-1, h-2), (w-1, h-1)), fill=tone(base, -23, (2, -2, -2)))
        for i in range(1 if w < 8 else 3):
            x = rng.randrange(1, max(2, w - 3))
            yy = min(h - 2, y + i * max(1, h // 6))
            span = min(w - 1 - x, rng.randint(2, 5))
            pen.line((x, yy, x + span, min(h - 1, yy + 1)), fill=tone(base, -20))
            if yy + 2 < h:
                pen.line((x + 1, yy + 1, x + span, yy + 2), fill=tone(base, 9))


def paint_face(u, v, w, h, material, face, group, name):
    block_rng = random.Random(f"rock-01.2:{group}/{name}")
    rng = random.Random(f"rock-01.2:{group}/{name}/{face}")
    stone = material in STONE or material == "crusted"
    material_base = {"mark": "slate", "crusted": "slate"}.get(material, material)
    shade = SHADES[face] if stone else round(SHADES[face] * .46)
    bias = block_rng.choice((-9, -3, 3, 8)) if stone else 0
    base = tone(PALETTE[material_base], shade + bias)
    tile = Image.new("RGB", (w, h), base)
    if stone:
        fracture(tile, rng, base, face, material == "crusted", "Finger" in name or "wrist" in name)
    else:
        organic(tile, material, base, rng)
    if material == "mark" and w >= 9 and h >= 8:
        x, y = w // 2, h // 2
        pen = ImageDraw.Draw(tile)
        strokes = ((x, y-3, x, y+3), (x-3, y-1, x+3, y-1), (x-3, y+2, x+3, y+2),
                   (x-3, y-3, x-3, y), (x+3, y+1, x+3, y+3))
        for a,b,c,d in strokes:
            pen.line((a+1, b, c+1, d), fill=tone(base,-27))
            pen.line((a, b, c, d), fill=PALETTE["mark"])
    # Entity texture sampling stays nearest. Two edge texels also keep islands independent.
    region = Image.new("RGB", (w + 4, h + 4))
    region.paste(tile, (2, 2))
    region.paste(tile.crop((0, 0, w, 1)).resize((w, 2), Image.Resampling.NEAREST), (2, 0))
    region.paste(tile.crop((0, h-1, w, h)).resize((w, 2), Image.Resampling.NEAREST), (2, h+2))
    region.paste(region.crop((2, 0, 3, h+4)).resize((2, h+4), Image.Resampling.NEAREST), (0, 0))
    region.paste(region.crop((w+1, 0, w+2, h+4)).resize((2, h+4), Image.Resampling.NEAREST), (w+2, 0))
    ATLAS.paste(region, (u - 2, v - 2))


def texture():
    faces = []
    for group, name, shape, material, overrides in PARTS:
        w, h, d = shape["size"]
        for face, size in zip(FACES, ((w, h), (w, h), (d, h), (d, h), (w, d), (w, d))):
            surface = overrides.get(face, material)
            density = 1.48 if group in {"head", "jaw"} else 1.10
            fw, fh = (max(2, math.ceil(s * density)) for s in size)
            faces.append((fh, fw, shape, face, surface, group, name))
    u = v = 2
    row = 0
    for h, w, shape, face, material, group, name in sorted(faces, key=lambda value: value[:2], reverse=True):
        if u + w + 2 > SIZE:
            u, v, row = 2, v + row + 4, 0
        assert v + h + 2 <= SIZE, "Atlas exhausted"
        paint_face(u, v, w, h, material, face, group, name)
        shape["uv"][face] = {"uv": [u, v + h], "uv_size": [w, -h]} if face == "down" else {
            "uv": [u, v], "uv_size": [w, h]}
        u += w + 4
        row = max(row, h)


def keys(*points):
    return {str(t): [x, y, z] for t, x, y, z in points}


def animations():
    inherited = json.loads((ASSETS / "animations/fighter.animation.json").read_bytes())["animations"]
    clips = {name: copy.deepcopy(inherited[f"animation.fighter.{name}"])
             for name in ("stance", "block", "dodge", "counter", "victory")}
    clips["alert"] = {"animation_length": .8, "bones": {
        "head": {"rotation": keys((0, 0, 0, 0), (.3, -6, -8, 3), (.8, 0, 0, 0))}}}

    def clip(name, duration, rotation, position=None, loop=False):
        data = {"loop": loop, "animation_length": duration, "bones": {}}
        for channel, entries in (("rotation", rotation), ("position", position or {})):
            for target, points in entries.items():
                assert target in BONES
                data["bones"].setdefault(target, {})[channel] = keys(*points)
        clips[name] = data

    clip("idle", 3.6, {
        "body": [(0, 0, 0, 0), (1.3, -2.6, 1, 1), (2.4, .8, -1, -1), (3.6, 0, 0, 0)],
        "head": [(0, 0, 0, 0), (.9, -4, -7, 2), (2.1, 3, 5, -2), (3.6, 0, 0, 0)],
        "jaw": [(0, -4, 0, 0), (1.5, 1, 0, 0), (3.6, -4, 0, 0)],
        "right_arm": [(0, 0, 0, 0), (1.4, -4, 0, -2), (3.6, 0, 0, 0)],
        "left_arm": [(0, 0, 0, 0), (2.1, -4, 0, 2), (3.6, 0, 0, 0)],
    }, loop=True)

    def stride(name, duration, swing, arm, mounted=False):
        d = duration
        motion = {}
        for side, sign in (("right", -1), ("left", 1)):
            def cycle(a, b, c, e):
                samples = (a, b, c, e) if sign > 0 else (c, e, a, b)
                return [(round(i * d / 4, 5), x, 0, 0) for i, x in enumerate((*samples, samples[0]))]
            motion[f"{side}_leg"] = cycle(swing, -2, -swing, -5)
            motion[f"{side}_shin"] = cycle(7, 3, -5, 23)
            motion[f"{side}_foot"] = cycle(-10, 4, 12, -15)
            motion[f"{side}_arm"] = cycle(-arm, 1, arm, 3)
            motion[f"{side}_forearm"] = cycle(-10, 2, 8, -19)
        motion["head"] = [(0, 2, -4, 2), (d / 2, 3, 3, -2), (d, 2, -4, 2)]
        if not mounted:
            motion["body"] = [(0, 2, 6, 3), (d / 2, 4, -6, -3), (d, 2, 6, 3)]
        position = {} if mounted else {"root": [(0, 0, -.5, 0), (d / 4, 0, .45, 0),
                                               (d / 2, 0, -.5, 0), (d * .75, 0, .45, 0), (d, 0, -.5, 0)]}
        clip(name, d, motion, position, loop=True)

    stride("walk", 1.28, 22, 16)
    stride("run", .8, 34, 30)
    stride("combat_walk", 1.05, 24, 19)
    stride("mount_walk", 1.24, 21, 17, mounted=True)

    def fist(name, side, contact, end, mounted=False):
        sign = -1 if side == "right" else 1
        wind = round(contact * .60, 3)
        follow = round(contact + (end - contact) * .32, 3)
        motion = {
            f"{side}_arm": [(0, 0, 0, 0), (wind, 21, sign * 2, -sign * 8),
                            (contact, -39, 0, sign * 21), (follow, -48, sign * 10, sign * 24), (end, 0, 0, 0)],
            f"{side}_forearm": [(0, 0, 0, 0), (wind, -58, 0, 0), (contact, -10, 0, 0),
                                (follow, -24, 0, 0), (end, 0, 0, 0)],
            f"{side}_fist": [(0, 0, 0, 0), (wind, -9, 0, 0), (contact, 7, 0, 0), (end, 0, 0, 0)],
            "jaw": [(0, -2, 0, 0), (wind, 5, 0, 0), (contact, 10, 0, 0), (end, -2, 0, 0)],
            "head": [(0, 0, 0, 0), (wind, -5, sign * 6, 1), (contact, 6, -sign * 4, -1), (end, 0, 0, 0)],
        }
        if not mounted:
            motion["body"] = [(0, 0, 0, 0), (wind, -6, -sign * 14, -sign * 5),
                              (contact, 11, sign * 13, sign * 3), (end, 0, 0, 0)]
        clip(name, end, motion)

    fist("attack_1", "right", .4, 1)
    fist("attack_2", "left", .9, 1.7)
    fist("mount_attack", "right", .4, 1, mounted=True)
    clip("heavy_slam", 1.9, {
        "body": [(0, 0, 0, 0), (.76, -14, -3, 0), (1.1, 34, 5, -6), (1.9, 0, 0, 0)],
        "right_arm": [(0, 0, 0, 0), (.76, -143, 0, 5), (1.1, -10, 5, -20), (1.9, 0, 0, 0)],
        "right_forearm": [(0, 0, 0, 0), (.76, -34, 0, 0), (1.1, 14, 0, 0), (1.9, 0, 0, 0)],
        "left_leg": [(0, 0, 0, 0), (.8, -9, 0, 0), (1.1, -19, 0, 0), (1.9, 0, 0, 0)],
        "jaw": [(0, 0, 0, 0), (.76, 11, 0, 0), (1.1, 18, 0, 0), (1.9, 0, 0, 0)],
    }, {"root": [(0, 0, 0, 0), (1.1, 0, -1, 1), (1.9, 0, 0, 0)]})
    for name, end, pitch, roll in (("hurt", .35, -8, -4), ("stagger", .65, -15, 11)):
        clip(name, end, {
            "chest": [(0, 0, 0, 0), (.12, pitch, 0, roll), (end, 0, 0, 0)],
            "head": [(0, 0, 0, 0), (.14, pitch, roll, 0), (end, 0, 0, 0)],
            "jaw": [(0, 0, 0, 0), (.14, 8, 0, 0), (end, 0, 0, 0)],
            "left_arm": [(0, 0, 0, 0), (.18, -18, 0, -roll), (end, 0, 0, 0)],
        })
    for name, direction in (("death", -1), ("knockout", 1)):
        clip(name, 1.45, {
            "root": [(0, 0, 0, 0), (.23, 8, 0, -5), (1.04, direction * 77, 2, -15),
                     (1.45, direction * 84, 2, -15)],
            "right_arm": [(0, 0, 0, 0), (.43, -47, -8, -13), (1.45, -8, 0, -6)],
            "left_leg": [(0, 0, 0, 0), (.50, -28, 0, 7), (1.45, -8, 0, 8)],
            "jaw": [(0, 0, 0, 0), (.8, 18, 0, 0), (1.45, 9, 0, 0)],
        }, {"root": [(0, 0, 0, 0), (.27, 0, -1, 0), (1.05, 0, 19, direction * 6), (1.45, 0, 18, direction * 7)]})
    clip("look_talk", 1, {
        "neck": [(0, 0, 0, 0), (.21, -6, 0, 0), (.74, -3, 0, 0), (1, 0, 0, 0)],
        "head": [(0, 0, 0, 0), (.24, -4, -9, 3), (.58, -1, 6, -2), (1, 0, 0, 0)],
        "jaw": [(0, 0, 0, 0), (.22, 16, 0, 0), (.33, 3, 0, 0), (.51, 13, 0, 0),
                (.68, 2, 0, 0), (1, 0, 0, 0)],
    })
    clip("mount_idle", 3.2, {
        "head": [(0, 0, -3, 0), (.96, -2, 2, 2), (2.4, 2, 4, -2), (3.2, 0, -3, 0)],
        "right_forearm": [(0, 0, 0, 0), (1.5, -3, 0, -1), (3.2, 0, 0, 0)],
    }, loop=True)
    lift = {"right_arm": [-153, 0, 18], "right_forearm": [-41, 0, 0], "right_fist": [9, 0, 0]}
    release = {"right_arm": [-64, 0, -10], "right_forearm": [-12, 0, 0], "right_fist": [0, 0, 0]}
    follow = {"right_arm": [-36, 0, -7], "right_forearm": [-7, 0, 0], "right_fist": [7, 0, 0]}
    clip("rock_prepare", .55, {
        name: [(0, *ZERO), (.17, *[x * .30 for x in v]), (.36, *[x * .83 for x in v]), (.55, *v)]
        for name, v in lift.items()})
    clip("rock_throw", .65, {
        name: [(0, *v), (.10, *v), (.30, *release[name]), (.65, *follow[name])] for name, v in lift.items()})
    clip("rock_recover", .5, {name: [(0, *v), (.5, *ZERO)] for name, v in follow.items()})
    clip("throw", 1.8, {
        name: [(0, *ZERO), (.64, *v), (1.0, *release[name]), (1.75, *ZERO)] for name, v in lift.items()})
    # The duel uses the same contact poses as real combat, plus its existing defense states.
    return {"animations": {f"animation.fighter.{name}": data for name, data in clips.items()}, "format_version": "1.8.0"}


def uid(key):
    return str(uuid5(NAMESPACE_URL, f"witchersbestiary:rock_troll_01_1/{key}"))


def point(coords):
    x, y, z = coords
    return [-x, y, z]


def blockbench(clips, png):
    groups = {}
    for name, b in BONES.items():
        group = groups[name] = {"name": name, "uuid": uid(name), "origin": point(b["pivot"]), "children": []}
        if "parent" in b:
            groups[b["parent"]]["children"].append(group)
    elements = []
    for group, name, c, _, _ in PARTS:
        x, y, z = c["origin"]
        w, h, d = c["size"]
        rx, ry, rz = c.get("rotation", ZERO)
        entry = {"name": name, "uuid": uid(f"{group}/{name}"), "type": "cube", "from": [-x-w, y, z],
                 "to": [-x, y+h, z+d], "origin": point(c.get("pivot", BONES[group]["pivot"])),
                 "rotation": [-rx, -ry, rz], "box_uv": False, "autouv": 0, "faces": {}}
        for face, mapping in c["uv"].items():
            u, v = mapping["uv"]
            du, dv = mapping["uv_size"]
            bounds = [u, v, u+du, v+dv]
            if face in ("up", "down"):
                bounds = bounds[2:] + bounds[:2]
            entry["faces"][face] = {"uv": bounds, "texture": 0}
        elements.append(entry)
        groups[group]["children"].append(entry["uuid"])
    moves = []
    for name, data in clips["animations"].items():
        animators = {}
        for bone_name, channels in data["bones"].items():
            frames = []
            for channel, values in channels.items():
                points = values.items() if isinstance(values, dict) else [("0", values)]
                for t, (x, y, z) in points:
                    local = (-x, -y, z) if channel == "rotation" else (-x, y, z)
                    frames.append({"channel": channel, "data_points": [dict(zip("xyz", local))],
                                   "time": float(t), "interpolation": "linear",
                                   "uuid": uid(f"{name}/{bone_name}/{channel}/{t}")})
            animators[uid(bone_name)] = {"name": bone_name, "type": "bone", "keyframes": frames}
        moves.append({"name": name, "uuid": uid(name), "length": data["animation_length"],
                      "loop": "loop" if data.get("loop") is True else "once", "snapping": 20, "animators": animators})
    return {"meta": {"format_version": "4.10", "model_format": "bedrock", "box_uv": False},
            "name": "Rock Troll Remaster 01.2", "model_identifier": "rock_troll",
            "resolution": {"width": SIZE, "height": SIZE}, "elements": elements,
            "outliner": [groups["root"]], "animations": moves,
            "textures": [{"id": "0", "uuid": uid("atlas"), "name": "rock_troll.png", "mode": "bitmap",
                          "width": SIZE, "height": SIZE, "uv_width": SIZE, "uv_height": SIZE,
                          "source": "data:image/png;base64," + base64.b64encode(png).decode("ascii")}]}


def main():
    anatomy()
    texture()
    clips = animations()
    geo = {"format_version": "1.12.0", "minecraft:geometry": [{
        "description": {"identifier": "geometry.rock_troll", "texture_width": SIZE, "texture_height": SIZE,
                        "visible_bounds_width": 9, "visible_bounds_height": 8, "visible_bounds_offset": [0, 2.4, 0]},
        "bones": list(BONES.values())}]}
    stream = io.BytesIO()
    ATLAS.save(stream, format="PNG")
    png = stream.getvalue()
    paths = {ASSETS / "geo/rock_troll.geo.json": geo, ASSETS / "animations/rock_troll.animation.json": clips,
             ASSETS / "textures/entity/rock_troll.png": png,
             REPO / "art_source/rock_troll/rock_troll.bbmodel": blockbench(clips, png)}
    import sys
    for path, content in paths.items():
        data = content if isinstance(content, bytes) else (json.dumps(content, indent=2) + "\n").encode()
        if "--check" in sys.argv:
            assert path.read_bytes() == data, path
        else:
            path.write_bytes(data)
    print(f"{len(PARTS)} solids, {len(BONES)} bones, {len(clips['animations'])} clips")


if __name__ == "__main__":
    main()
