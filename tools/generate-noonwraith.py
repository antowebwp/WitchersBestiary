"""Build the Noonwraith's GeckoLib rig, original pixel atlas, and clips."""
import json
import math
import random
from pathlib import Path

from PIL import Image, ImageDraw

ASSETS = Path(__file__).resolve().parents[1] / "src/main/resources/assets/witchersbestiary"
SIZE = 512
atlas = Image.new("RGBA", (SIZE, SIZE))
glow = Image.new("RGBA", (SIZE, SIZE))
rng = random.Random(217)
bones = {}
u, v, row = 1, 1, 0

PALETTE = {
    "linen": (152, 145, 129), "fold": (118, 112, 101),
    "binding": (76, 53, 46), "skin": (157, 151, 139),
    "straw": (110, 93, 62), "grain": (155, 129, 83),
    "mouth": (25, 16, 16), "claw": (51, 41, 36),
    "skull": (142, 128, 112), "temple": (104, 89, 77),
    "socket": (49, 37, 36), "iris": (228, 223, 201),
    "gum": (68, 46, 40), "enamel": (158, 143, 111),
    "lock": (57, 48, 41), "shadow_lock": (39, 34, 30), "chaff": (153, 122, 76),
    "petal": (131, 84, 79), "pale_petal": (161, 140, 113), "seed": (92, 63, 42),
}


def paint(width, height, material, shade, detail=None):
    global u, v, row
    if u + width + 1 >= SIZE:
        u, v, row = 1, v + row + 2, 0
    assert v + height + 1 < SIZE, "UV atlas overflow"
    start = u, v
    u += width + 2
    row = max(row, height)
    tile = Image.new("RGBA", (width, height))
    clusters = [[rng.randrange(-16, 17) for _ in range((width + 3) // 3)]
                for _ in range((height + 2) // 3)]
    cut = [rng.randrange(max(1, height // 5)) for _ in range(width)]
    for y in range(height):
        for x in range(width):
            patch = clusters[y // 3][(x + y // 6) % width // 3]
            value = shade + patch + rng.randrange(-8, 9)
            color = PALETTE[material]
            if material in ("skull", "temple", "socket", "gum", "enamel", "mouth", "iris"):
                value = shade + patch // 5 + rng.randrange(-2, 3)
            if material in ("lock", "shadow_lock"):
                streak = (x + (1 if y > height * .63 else 0)) % 4
                value = shade + patch // 2 + (10 if streak == 1 else -4)
            if material in ("linen", "fold"):
                value += 9 if (x + y // 8) % 4 == 1 else -6
            if material in ("linen", "fold") and patch < -8 and x < width * .38:
                color = (106, 79, 68)
            if detail == "fray":
                value -= round(25 * y / height)
                if y >= height - cut[x] or (y > height * .62 and rng.random() < .08):
                    continue
            tile.putpixel((x, y), tuple(max(0, min(255, c + value)) for c in color) + (255,))
    if material == "iris":
        tile.paste((175, 166, 150, 255), (0, 0, width, height))
        if detail == "eye":
            draw = ImageDraw.Draw(tile)
            draw.rectangle((1, 0, width - 2, height - 1), fill=(204, 198, 180, 255))
            if height > 2:
                draw.rectangle((2, 1, width - 3, height - 2), fill=(242, 235, 215, 255))
            mask = ImageDraw.Draw(glow)
            mask.rectangle((start[0] + 1, start[1], start[0] + width - 2, start[1] + height - 1),
                           fill=(205, 197, 177, 235))
            if height > 2:
                mask.rectangle((start[0] + 2, start[1] + 1,
                                start[0] + width - 3, start[1] + height - 2),
                               fill=(244, 235, 214, 255))
    atlas.paste(tile, start)
    return {"uv": list(start), "uv_size": [width, height]}


def bone(name, pivot, parent=None):
    bones[name] = {"name": name, "pivot": pivot, "cubes": []}
    if parent:
        assert parent in bones
        bones[name]["parent"] = parent


def cube(name, origin, size, material, rotation=None, pivot=None, detail=None, front=None):
    x, y, z = size
    dimensions = [(x, y), (x, y), (z, y), (z, y), (x, z), (x, z)]
    uv = {}
    for face, dims, shade in zip(("north", "south", "east", "west", "up", "down"),
                                 dimensions, (4, -7, -9, -5, 9, -15)):
        feature = detail if face == "north" or detail == "fray" and face != "up" else None
        density = 2 if material in {"skull", "temple", "lock", "shadow_lock"} else 1.25
        if material == "iris":
            density = 7
        width, height = (max(1, math.ceil(d * density)) for d in dims)
        uv[face] = front if face == "north" and front is not None else paint(width, height, material, shade, feature)
    box = {"origin": origin, "size": size, "uv": uv}
    if rotation is not None:
        box.update(rotation=rotation, pivot=pivot or bones[name]["pivot"])
    bones[name]["cubes"].append(box)


bone("root", [0, 0, 0])
bone("hips", [0, 23, 0], "root")
bone("chest", [0, 24, 0], "hips")
cube("hips", [-2.4, 20, -1.65], [4.8, 4.3, 3.35], "binding")
cube("chest", [-2.55, 24, -1.65], [5.1, 8.6, 3.3], "fold", [-6, 0, 4])
cube("chest", [-3.35, 29, -1.9], [6.45, 4.25, 3.55], "linen", [-10, -5, 4])
cube("chest", [-2.3, 23.8, -2.02], [1.65, 8.4, .45], "linen", [0, 0, -13], detail="fray")
cube("chest", [.8, 24.9, -2.06], [1.45, 7.3, .46], "linen", [0, 0, 11], detail="fray")
# The neck stays behind the mouth, even as the head tilts. Its base meets the collar.
cube("chest", [-1.03, 31.7, -.52], [2.06, 2.45, 1.94], "temple")
bone("head", [0, 35, -.6], "chest")
cube("head", [-.94, 33.25, -.31], [1.88, 3.46, 1.79], "temple")
cube("head", [-2.84, 36.88, -.95], [5.68, 4.77, 3.83], "temple")
cube("head", [-2.52, 35.67, -1.13], [5.04, 1.48, 3.73], "temple")
bone("jaw", [0, 35.5, -.78], "head")

# A single continuous face map is divided into beveled voxel volumes. Empty cells
# remain open through the front, creating real sockets and a long oral cavity.
relief = (
    "   eeecccee   ",
    "  eeccccccde  ",
    " eeccccccccde ",
    " eeccccccccde ",
    " eedccccccdde ",
    " ed   cc   de ",
    " ed   nn   de ",
    " edd  nn  dde ",
    " edddnnndddde ",
    "  eddccccdde  ",
    "  ed      de  ",
    "  ed      de  ",
    "  ed      de  ",
    "  ed      de  ",
    "  e        e  ",
    "   d      d   ",
    "   j      j   ",
    "   jj    jj   ",
    "    jjjjjj    ",
    "     jjjj     ",
)
assert {len(row) for row in relief} == {14}
depth = {"e": -2.91, "d": -3.34, "c": -3.48, "n": -3.67, "j": -3.31}
tone = {"e": (105, 89, 77), "d": (136, 117, 101), "c": (162, 143, 122),
        "n": (174, 151, 129), "j": (137, 117, 100)}
PX = 3
STEP_X, STEP_Y = .455, .49
face_origin_x, face_top_y = -len(relief[0]) * STEP_X / 2, 41.92
face_width, face_height = len(relief[0]) * PX, len(relief) * PX
face_uv = paint(face_width, face_height, "skull", 0)["uv"]
face = Image.new("RGBA", (face_width, face_height))
face_random = random.Random(1903)
for y in range(face_height):
    for x in range(face_width):
        col, row_index = x // PX, y // PX
        feature = relief[row_index][col]
        if feature == " ":
            continue
        shadow = 0
        if row_index > 4 and any(relief[row_index][neighbor] == " " for neighbor in (max(0, col - 1), min(13, col + 1))):
            shadow -= 8
        if row_index in (7, 8, 9) and feature in "ed":
            shadow -= 11 + (y % 3) * 2
        if row_index in (14, 15, 16, 17) and feature in "dej":
            shadow -= 7
        highlight = 8 if (x + y // 9) % 8 == 3 else 0
        value = shadow + highlight + face_random.randrange(-8, 9)
        face.putpixel((x, y), tuple(channel + value for channel in tone[feature]) + (255,))
draw = ImageDraw.Draw(face)
draw.line([(11, 6), (12, 9), (11, 12), (13, 14)], fill="#796654")
draw.line([(29, 8), (28, 12), (30, 14)], fill="#8e735b")
draw.line([(9, 29), (10, 32), (9, 36)], fill="#655248")
draw.line([(31, 33), (32, 36), (30, 40)], fill="#765b4c")
draw.line([(19, 53), (21, 54), (20, 56)], fill="#806b56")
atlas.paste(face, tuple(face_uv))

visited = set()
for row_index, row_cells in enumerate(relief):
    for col, value in enumerate(row_cells):
        if value == " " or (col, row_index) in visited:
            continue
        width = 1
        while col + width < len(row_cells) and row_cells[col + width] == value and (col + width, row_index) not in visited:
            width += 1
        height = 1
        while row_index + height < len(relief) and all(
                relief[row_index + height][i] == value and (i, row_index + height) not in visited
                for i in range(col, col + width)):
            height += 1
        visited.update((x, y) for x in range(col, col + width) for y in range(row_index, row_index + height))
        z = depth[value]
        detail_uv = {"uv": [face_uv[0] + col * PX, face_uv[1] + row_index * PX],
                     "uv_size": [width * PX, height * PX]}
        cube("jaw" if value == "j" else "head",
             [face_origin_x + col * STEP_X, face_top_y - (row_index + height) * STEP_Y, z],
             [width * STEP_X, height * STEP_Y, (-1.71 if value == "j" else -.91) - z],
             "temple" if value == "e" else "skull", front=detail_uv)

# Recess the small diffuse eye cores within broad, desaturated sockets.
for side in (-1, 1):
    x = side * 1.38 + .02
    y = 38.73 + side * .08
    cube("head", [x - .745, y - .69, -2.72], [1.49, 1.39, 1.66], "socket")
    cube("head", [x - .40, y - .14, -3.08], [.80, .41, .40], "iris",
         [1, 0, side * 7], [x, y, -2.90], detail="eye")

# The inside of the mouth extends down behind the moving chin. Keep it dark in profile.
cube("head", [-1.81, 33.93, -1.71], [3.62, 3.14, 1.34], "mouth")
cube("jaw", [-1.49, 32.6, -1.79], [2.98, 1.89, .78], "mouth")
for side in (-1, 1):
    cube("head", [side * 1.35 - .18, 33.93, -2.58], [.36, 2.93, 1.35], "mouth")
cube("head", [-1.46, 36.79, -3.1], [2.92, .32, .94], "gum")
cube("jaw", [-1.14, 32.89, -2.94], [2.28, .34, .82], "gum")
for x, width, length, angle in ((-1.11, .26, .45, -8), (-.69, .31, .54, 6),
                                (-.21, .29, .38, -7), (.36, .27, .49, 8), (.91, .21, .36, 12)):
    cube("head", [x - width / 2, 36.89 - length, -3.20 + abs(x) * .10], [width, length, .39],
         "enamel", [0, 0, angle], [x, 36.89, -2.96])
for x, length, angle in ((-.79, .37, -17), (-.42, .42, 10), (.18, .34, -6), (.72, .29, 8)):
    cube("jaw", [x - .12, 33.08, -3.02 + abs(x) * .14], [.24, length, .33],
         "enamel", [0, 0, angle], [x, 33.08, -2.81])

# A broken hairline above the temples, with a deeper mass at the crown.
cube("head", [-3.5, 40.78, -3.22], [7, 1.78, 6.24], "shadow_lock")
cube("head", [-3.36, 38.8, 1.67], [6.72, 2.77, 1.55], "lock")
for side in (-1, 1):
    cube("head", [side * 3.03 - .69, 39.8, -3.47], [1.38, 2.33, 2.6], "lock",
         [0, side * 9, side * 15], [side * 2.9, 41.1, -2.65])

bone("wreath", [0, 41.5, 0], "head")
cube("wreath", [-2.92, 41.96, -3.73], [5.84, .51, .67], "straw", [0, 0, 5])
cube("wreath", [-2.65, 41.82, 2.76], [5.3, .50, .68], "straw", [0, 0, -5])
for side in (-1, 1):
    cube("wreath", [side * 3.21 - .35, 41.78, -2.61], [.7, .58, 5.12], "straw",
         [0, side * 5, side * 7], [side * 3.21, 42.07, 0])
    cube("wreath", [side * 2.97 - .40, 41.79, -3.49], [.8, .61, 1.65], "chaff",
         [0, side * 39, 0], [side * 2.97, 42.1, -2.77])
    for i, (x, z, length) in enumerate(((2.02, -2.86, 3.51), (2.94, -1.44, 4.25),
                                        (3.15, .41, 3.15), (2.82, 2.16, 3.82))):
        x *= side
        y = 42.02 - i * .08
        anchor = [x, y, z]
        tilt = [(-12, 12, 27, -16)[i], side * (i * 13 - 15), side * (53 + 12 * i)]
        cube("wreath", [x - .12, y, z - .12], [.24, length, .24], "straw", tilt, anchor)
        for tier in range(3):
            reach = .58 - tier * .11
            for husk_side in (-1, 1):
                cube("wreath", [x + husk_side * .21 - reach / 2, y + length - 1.53 + tier * .48, z - .27],
                     [reach, .56, .52 - tier * .10], "chaff" if (tier + i) % 3 else "grain", tilt, anchor)
        cube("wreath", [x - .09, y + length - .19, z - .09], [.18, .64, .18], "grain", tilt, anchor)

for x, y, z, angle in ((-2.59, 42.35, -3.63, -20), (2.51, 42.18, -3.49, 23),
                       (3.31, 42.4, .58, -14), (-2.47, 42.37, 2.89, 28)):
    center = [x, y, z]
    tilt = [-18 if z < 0 else 21, angle, -12]
    cube("wreath", [x - .33, y - .28, z - .26], [.66, .56, .66], "seed", tilt, center)
    for dx, dy, depth in ((-.51, .19, .23), (.48, .26, .08), (-.28, -.39, .03),
                          (.32, -.39, .15), (0, .54, .12)):
        cube("wreath", [x + dx - .26, y + dy - .25, z + depth - .34],
             [.52, .54, .48], "petal" if x * dx < .22 else "pale_petal", tilt, center)

arm_sides = ("left", "right")
for side, label in zip((-1, 1), arm_sides):
    shoulder = [side * 3.1, 32, -.15]
    elbow = [side * 5.1, 24.0 + side * .45, -.8]
    wrist = [side * 6.65, 16.8 + side * .45, -2.4]
    arm, forearm, hand = (f"{part}_{label}" for part in ("arm", "forearm", "hand"))
    bone(arm, shoulder, "chest")
    bone(forearm, elbow, arm)
    bone(hand, wrist, forearm)
    cube(arm, [elbow[0] - .58, elbow[1] - .65, -.95], [1.45, 9, 1.74], "skin",
         [-5, 0, side * -14], elbow)
    cube(arm, [shoulder[0] - 1.09, 27.1, -1.3], [2.16, 5.5, 2.4], "linen",
         [2, 0, side * -16], shoulder, detail="fray")
    cube(forearm, [wrist[0] - .61, wrist[1] - .45, wrist[2] - .58], [1.32, 8.1, 1.42],
         "skin", [-12, 0, side * -12], wrist)
    cube(hand, [wrist[0] - .93, wrist[1] - 2.15, wrist[2] - .58], [1.85, 2.4, 1.32],
         "skin", [0, side * 11, side * -11])
    for digit in range(4):
        knuckle = [wrist[0] + (digit - 1.5) * .52, wrist[1] - 1.69, wrist[2] - .28]
        length = 2.55 + (.64 if digit in (1, 2) else 0)
        tilt = [-13 - digit * 4, 0, (digit - 1.5) * 13 - side * 12]
        cube(hand, [knuckle[0] - .21, knuckle[1] - length, knuckle[2]], [.42, length, .44],
             "skin", tilt, knuckle)
        cube(hand, [knuckle[0] - .15, knuckle[1] - length - 1.11, knuckle[2] + .12],
             [.30, 1.31, .30], "claw", tilt, knuckle)
    cube(hand, [wrist[0] - side * .85 - .21, wrist[1] - 2.25, wrist[2] - .94], [.43, 2.3, .52],
         "skin", [-20, 0, side * 38], [wrist[0] - side * .8, wrist[1] - .8, wrist[2]])

# Stagger the roots in depth as well as width. Hinged tips follow the curved middle segments.
hair = []
for i, (x, z, y, length, pitch, roll, width) in enumerate((
        (-3.46, -2.11, 40.46, 6.5, 1, 8, .93),
        (-3.51, -.91, 41.26, 8.8, 21, 24, 1.14),
        (-2.92, 1.13, 41.48, 7.5, 26, 18, 1.26),
        (-1.84, 2.43, 41.07, 10.1, 15, 11, 1.26),
        (-.41, 2.77, 41.62, 8.3, 24, 6, 1.2),
        (.84, 2.71, 41.39, 9.9, 16, -2, 1.3),
        (2.17, 2.11, 41.42, 8.1, 27, -15, 1.23),
        (3.18, .46, 41.28, 8.55, 18, -21, 1.1),
        (3.43, -1.92, 40.58, 7.1, 6, -10, .95),
        (-2.84, -3.11, 41.55, 6.4, -5, 5, .61),
        (2.97, -3.09, 41.51, 6.95, -4, -10, .64),
        (1.52, 2.82, 40.86, 6.0, 35, -11, .73))):
    name = f"hair_{i}"
    tip = f"{name}_tip"
    hair.append((name, tip))
    start = [x, y, z]
    finish = start
    material = "lock" if i % 3 == 1 or i in (0, 10) else "shadow_lock"
    bone(name, start, "head")
    for segment, (span, bend, swing, thickness) in enumerate((
            (length, pitch, roll, width),
            (3.1 + (i * 3 % 5) * .48, pitch + (i % 3 - 1) * 16, roll + (i % 4 - 2) * 11, width * .78),
            (2.1 + (i * 2 % 7) * .37, pitch + (i % 4 - 1) * 19, -roll * .43, width * .54))):
        if segment == 1:
            bone(tip, finish, name)
        px, py, pz = finish
        cube(name if segment == 0 else tip,
             [px - thickness / 2, py - span, pz - thickness * .47],
             [thickness, span + .38, thickness * .94], material, [bend, 0, swing], finish,
             detail="fray" if segment == 2 else None)
        rx, rz = map(math.radians, [-bend, -swing])
        finish = [round(px + span * math.sin(rz), 3),
                  round(py - span * math.cos(rz) * math.cos(rx), 3),
                  round(pz - span * math.cos(rz) * math.sin(rx), 3)]

panels = []
for i, (x, z, angle) in enumerate((
        (-1.9, -1.65, -33), (-.75, -1.84, -12), (.58, -1.9, 12), (1.85, -1.6, 34),
        (-1.95, .01, -75), (1.9, .1, 76), (-1.4, 1.42, -144), (.8, 1.58, 153))):
    name = f"shroud_{i}"
    panels.append(name)
    anchor = [x, 22.35, z]
    bone(name, anchor, "hips")
    height = [18, 19.8, 17.1, 19.2, 16.8, 18.1, 19.7, 17.5][i]
    # Yaw wraps the panels around the hips; roll fans the torn hems.
    roll = [9, 5, -4, -10, 9, -10, 8, -7][i]
    pitch = [-9, -12, -9, -9, 4, 6, 12, 10][i]
    cube(name, [x - 1.2, 22.9 - height, z - .31], [2.4, height, .65],
         "fold" if i in (0, 5, 6) else "linen", [pitch, angle, roll], anchor, detail="fray")
    cube(name, [x - .45, 21.9 - height - 1.42, z - .28], [.84, height - 1.4, .49],
         "fold" if i % 3 == 0 else "linen", [pitch + 2, angle, roll + 3], anchor, detail="fray")

cube("hips", [-1.9, 9.5, -.8], [3.8, 11.6, 2.25], "fold", [5, 0, 2], detail="fray")

clips = {}


def track(*keys):
    return {str(t): vector for t, vector in keys}


def clip(name, duration, poses, loop=False):
    for name_in_rig, channels in poses.items():
        assert name_in_rig in bones
        for keys in channels.values():
            assert float(next(reversed(keys))) <= duration
    clips[f"animation.noonwraith.{name}"] = {
        "loop": loop, "animation_length": duration, "bones": poses,
    }


def rotation(*keys):
    return {"rotation": track(*keys)}


def drift(poses, length, strength):
    for i, (strand, tip) in enumerate(hair):
        sign = -1 if bones[strand]["pivot"][0] < 0 else 1
        for name, gain in ((strand, 1), (tip, 1.6)):
            swing = round(strength * gain, 2)
            lag = length * (.30 + i % 3 * .1)
            poses[name] = rotation((0, [0, 0, 0]), (round(lag, 2), [-swing, 0, sign * swing]),
                                   (round(length * .78, 2), [swing * .65, 0, -sign * swing * .53]),
                                   (length, [0, 0, 0]))
    for i, name in enumerate(panels):
        sway = round(strength * (.69 + i % 3 * .18), 2)
        poses[name] = rotation((0, [0, 0, 0]),
                               (round(length * (.29 + i % 3 * .11), 2), [sway, -sway, 0]),
                               (round(length * .76, 2), [-sway, sway, 0]), (length, [0, 0, 0]))
    return poses


def still(y=0):
    return [0, y, 0]


clip("idle", 3.4, drift({
    "root": {"position": track((0, still()), (.85, still(.86)), (1.7, still(.16)),
                               (2.55, still(-.5)), (3.4, still()))},
    "chest": rotation((0, [3, -3, 3]), (1.17, [0, 2, -3]), (2.2, [6, 0, 3]), (3.4, [3, -3, 3])),
    "head": rotation((0, [-6, 4, -11]), (.93, [-7, 4, -13]), (1.02, [5, -12, 9]),
                     (1.15, [-3, -11, 6]), (2.24, [-2, 5, -6]), (2.31, [-7, 3, -11]), (3.4, [-6, 4, -11])),
    "jaw": rotation((0, [1, 0, 0]), (.95, [1, 0, 0]), (1.03, [7, 0, 1]), (1.48, [3, 0, 0]), (3.4, [1, 0, 0])),
    "arm_left": rotation((0, [-4, 0, -3]), (1.1, [5, 0, 0]), (1.23, [-9, 0, 7]), (3.4, [-4, 0, -3])),
    "forearm_right": rotation((0, [-11, 0, 4]), (1.65, [-5, 0, -4]), (3.4, [-11, 0, 4])),
}, 3.4, 7), True)

clip("float_move", 1.25, drift({
    "root": {"position": track((0, still(.22)), (.35, still(.88)), (.83, still(-.15)), (1.25, still(.22)))},
    "chest": rotation((0, [19, -3, 5]), (.42, [27, 4, -4]), (.8, [16, -2, 3]), (1.25, [19, -3, 5])),
    "head": rotation((0, [-15, 1, -10]), (.31, [-23, 1, -10]), (.38, [-17, 4, 4]), (.79, [-13, -2, -7]), (1.25, [-15, 1, -10])),
    "arm_left": rotation((0, [24, 5, 9]), (.51, [18, 5, 3]), (1.25, [24, 5, 9])),
    "arm_right": rotation((0, [30, -9, -5]), (.71, [20, -9, -10]), (1.25, [30, -9, -5])),
}, 1.25, 13), True)

# Melee makes contact six ticks after the trigger, about 0.30 seconds.
clip("attack", .69, drift({
    "root": {"position": track((0, still()), (.18, [0, .3, 1]), (.3, [0, .1, -4]), (.49, [0, -.4, -2]), (.69, still()))},
    "chest": rotation((0, [4, 0, 2]), (.18, [-16, -24, -8]), (.30, [33, 24, 12]), (.45, [26, 13, 6]), (.69, [2, 0, 0])),
    "head": rotation((0, [-8, 0, -8]), (.18, [8, -10, -18]), (.30, [-25, -15, 6]), (.69, [-5, 0, -7])),
    "jaw": rotation((0, [3, 0, 0]), (.17, [11, 0, 0]), (.30, [24, 0, -6]), (.69, [4, 0, 0])),
    "arm_left": rotation((0, [0, 0, 0]), (.18, [-24, -18, 40]), (.30, [-83, 0, 10]), (.48, [-61, 4, 6]), (.69, [0, 0, 0])),
    "arm_right": rotation((0, [0, 0, 0]), (.18, [58, 10, -44]), (.30, [-105, 10, 5]), (.49, [-70, 5, -8]), (.69, [0, 0, 0])),
    "forearm_right": rotation((0, [0, 0, 0]), (.18, [-45, 0, 17]), (.30, [-4, 0, 0]), (.69, [0, 0, 0])),
    "hand_right": rotation((0, [0, 0, 0]), (.18, [-30, 7, 6]), (.30, [26, 4, -15]), (.69, [0, 0, 0])),
}, .69, 16))


def recoil(name, length, peak, chest, head, jaw):
    poses = {
        "chest": rotation((0, [0, 0, 0]), (peak, chest), (length * .7, [chest[0] // 2, chest[1] // 2, chest[2] // 2]), (length, [0, 0, 0])),
        "head": rotation((0, [-5, 0, -8]), (peak, head), (length, [-5, 0, -8])),
        "jaw": rotation((0, [3, 0, 0]), (peak, [jaw, 0, -5]), (length, [4, 0, 0])),
        "arm_left": rotation((0, [0, 0, 0]), (peak, [-34, 3, 27]), (length, [0, 0, 0])),
        "arm_right": rotation((0, [0, 0, 0]), (peak, [-17, -3, -38]), (length, [0, 0, 0])),
    }
    clip(name, length, drift(poses, length, 14))


recoil("hurt", .38, .08, [-20, 16, 14], [20, -18, -24], 14)
recoil("scream", 1.15, .29, [-18, 0, -6], [-32, 2, 12], 33)
recoil("summon_illusions", 1.32, .43, [12, -9, 12], [-20, 17, -13], 22)

clip("vanish", .6, drift({
    "root": {"position": track((0, still()), (.23, still(1.7)), (.6, still(4.5)))},
    "chest": rotation((0, [4, 0, 0]), (.2, [-14, 15, 10]), (.6, [29, -37, -20])),
    "head": rotation((0, [-7, 0, -6]), (.17, [11, -16, 17]), (.6, [-39, 24, -20])),
    "arm_left": rotation((0, [0, 0, 0]), (.22, [5, 0, 19]), (.6, [39, 0, 2])),
    "arm_right": rotation((0, [0, 0, 0]), (.26, [-2, 0, -26]), (.6, [37, 0, -7])),
}, .6, 16))
clip("appear", .5, drift({
    "root": {"position": track((0, still(4)), (.29, still(-.7)), (.5, still()))},
    "chest": rotation((0, [30, 28, -18]), (.29, [-12, -7, 7]), (.50, [3, 0, 2])),
    "head": rotation((0, [-22, -19, 22]), (.28, [17, 9, -18]), (.34, [-15, -3, -10]), (.5, [-6, 0, -9])),
    "arm_left": rotation((0, [38, 0, 0]), (.28, [-35, -10, 31]), (.5, [0, 0, 0])),
    "arm_right": rotation((0, [35, 0, 0]), (.28, [-23, 10, -35]), (.5, [0, 0, 0])),
}, .5, 19))
clip("death", .83, drift({
    "root": {"position": track((0, still()), (.23, still(2)), (.53, still(-2)), (.83, still(-9))),
             "scale": track((0, [1, 1, 1]), (.49, [1, 1, 1]), (.83, [.45, .35, .45]))},
    "chest": rotation((0, [3, 0, 0]), (.24, [-31, 16, 13]), (.55, [34, -12, -27]), (.83, [63, 23, -40])),
    "head": rotation((0, [-6, 0, -7]), (.24, [-27, -10, 17]), (.55, [-12, -25, -24]), (.83, [23, -11, -18])),
    "jaw": rotation((0, [5, 0, 0]), (.24, [26, 0, 8]), (.83, [17, 0, -13])),
    "arm_left": rotation((0, [0, 0, 0]), (.24, [-61, 0, 42]), (.62, [-32, 0, 20]), (.83, [32, 0, 8])),
    "arm_right": rotation((0, [0, 0, 0]), (.24, [-48, 0, -36]), (.62, [-17, 0, -31]), (.83, [27, 0, -8])),
}, .83, 18), "hold_on_last_frame")


def write(path, data):
    path.write_text(json.dumps(data, indent=2) + "\n", encoding="utf-8")


description = {
    "identifier": "geometry.noonwraith", "texture_width": SIZE, "texture_height": SIZE,
    "visible_bounds_width": 5, "visible_bounds_height": 5, "visible_bounds_offset": [0, 1.35, 0],
}
write(ASSETS / "geo/noonwraith.geo.json", {
    "format_version": "1.12.0",
    "minecraft:geometry": [{"description": description, "bones": list(bones.values())}],
})
write(ASSETS / "animations/noonwraith.animation.json", {
    "format_version": "1.8.0", "animations": clips,
})
atlas.save(ASSETS / "textures/entity/noonwraith.png")
glow.save(ASSETS / "textures/entity/noonwraith_glowmask.png")
