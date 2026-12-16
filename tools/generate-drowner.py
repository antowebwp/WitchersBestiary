"""Generate the original Drowner rig, pixel atlas, motion and editable Blockbench project."""
import base64
import io
import json
import math
from pathlib import Path
import random
import re
import sys
from uuid import NAMESPACE_URL, uuid5

from PIL import Image

ROOT = Path(__file__).resolve().parents[1]
ASSETS = ROOT / "src/main/resources/assets/witchersbestiary"
ART = ROOT / "art_source/drowner"
SIZE = 256
FACES = ("north", "south", "east", "west", "up", "down")
PALETTE = {
    "hide": (67, 100, 99), "pale": (121, 146, 133), "back": (48, 74, 71),
    "rib": (132, 125, 102), "bruise": (90, 65, 74), "sinew": (79, 86, 76),
    "gill": (40, 46, 42), "weed": (60, 74, 40), "fin": (87, 99, 64),
    "mouth": (64, 33, 42), "throat": (28, 19, 25), "tongue": (99, 48, 56),
    "tooth": (172, 161, 123), "claw": (70, 61, 51), "eye": (181, 182, 139),
    "pupil": (23, 42, 39), "web": (86, 76, 70), "walnut": (57, 40, 31), "brass": (121, 98, 64),
}
texture = Image.new("RGBA", (SIZE, SIZE))
rng = random.Random(234)
bones, labels, clips = {}, {}, {}
u_cursor = v_cursor = row_height = 1


def paint(w, h, material, shade):
    global u_cursor, v_cursor, row_height
    w, h = max(2, math.ceil(w * 1.5)), max(2, math.ceil(h * 1.5))
    if u_cursor + w >= SIZE:
        u_cursor, v_cursor, row_height = 1, v_cursor + row_height + 1, 1
    assert v_cursor + h < SIZE, "Texture atlas overflow"
    u, v = u_cursor, v_cursor
    u_cursor += w + 1
    row_height = max(row_height, h)
    base = PALETTE[material]
    mottles = [[rng.randint(-21, 21) for _ in range(w // 3 + 2)] for _ in range(h // 3 + 2)]
    for y in range(h):
        for x in range(w):
            patch = mottles[y // 3][(x + y // 3) // 3 % len(mottles[0])]
            value = shade + patch + rng.randint(-5, 5)
            if material in {"hide", "pale", "back", "sinew"}:
                value += 10 if x == (y // 2 + h) % w else 0
                value -= 10 if y > h * .77 else 0
            if material in {"rib", "tooth", "claw", "fin"}:
                value += 11 - 18 * y / h
            if material == "walnut":
                value += ((y + (x // 5) % 2) % 4 - 2) * 7
            if material in {"hide", "pale", "back"}:
                value += (6 if y % 7 == 1 and x % 5 == 0 else 0) - (8 if patch < -14 else 0)
            if material in {"eye", "pupil", "throat"}:
                value = shade + rng.randint(-3, 3)
            texture.putpixel((u + x, v + y), tuple(round(max(0, min(255, c + value))) for c in base) + (255,))
    return {"uv": [u, v], "uv_size": [w, h]}


def bone(name, pivot, parent=None):
    bones[name] = {"name": name, "pivot": pivot, "cubes": []}
    if parent:
        assert parent in bones
        bones[name]["parent"] = parent


def part(group, label, center, size, material, rotation=None, faces=None, uv_size=None):
    # Head refits can retain their original atlas footprint and keep the body texels in place.
    x, y, z = uv_size or size
    dimensions = ((x, y), (x, y), (z, y), (z, y), (x, z), (x, z))
    uv = {face: paint(*dims, (faces or {}).get(face, material), shade)
          for face, dims, shade in zip(FACES, dimensions, (2, -5, -6, -3, 11, -12))}
    cube = {"origin": [round(c - s / 2, 4) for c, s in zip(center, size)], "size": size, "uv": uv}
    if rotation:
        cube.update(rotation=rotation, pivot=center)
    labels[group, len(bones[group]["cubes"])] = label
    bones[group]["cubes"].append(cube)


def sinew(group, label, a, b, width, depth, material, overlap=.35, faces=None):
    """Orient a single cuboid along an anatomical axis, with covered joint seams."""
    dx, dy, dz = (end - start for start, end in zip(a, b))
    center = [round((start + end) / 2, 4) for start, end in zip(a, b)]
    rotation = [round(math.degrees(math.atan2(dz, dy)), 3), 0,
                round(math.degrees(math.atan2(-dx, math.hypot(dy, dz))), 3)]
    part(group, label, center, [width, round(math.dist(a, b) + overlap, 4), depth],
         material, rotation, faces)


bone("steering", [0, 15, 0])
bone("root", [0, 15, 0], "steering")
bone("pelvis", [0, 16, .2], "root")
part("pelvis", "Iliac crest", [0, 16.5, .25], [4.7, 2.68, 3.25], "sinew", [-18, 0, 0])
for side in (-1, 1):
    part("pelvis", f"Hip ridge {side}", [side * 1.82, 16.6, -.29 + side * .13],
         [1.73, 2.29, 2.63], "hide", [-14, side * 19, side * 25])
part("pelvis", "Folded abdomen", [-.2, 18.45, -.65], [3.1, 3.9, 2.45], "sinew", [-14, 0, -5])

bone("chest", [0, 18.4, .35], "pelvis")
bone("ribcage", [0, 22.3, -1.5], "chest")
sinew("chest", "Curved spine", [0, 17.5, .85], [0, 25.3, -.9], 3, 3.05, "back")
part("ribcage", "Upper thorax", [0, 24.02, -1.49], [5.6, 3.4, 3.8], "hide", [-24, 0, 0])
for side in (-1, 1):
    sinew("chest", f"Clavicle to shoulder {side}", [side * .42, 24.73, -2.73],
          [side * 4.24, 24.18, -.87], .95, 1.09, "sinew", .39)
    part("ribcage", f"Collar recess {side}", [side * 1.47, 24.03, -3.17],
         [1.55, .6, .45], "back", [9, side * 12, side * -14])
part("ribcage", "Sunken rib bed", [0, 21.25, -1.55], [4.46, 4.95, 3.34], "gill", [-16, 0, 0])
part("ribcage", "Notched sternum", [0, 22.35, -4.43], [.78, 4.45, .61], "sinew", [-19, 0, 3])
for side in (-1, 1):
    for i in range(4):
        y = 23.35 - i * 1.07
        z = -4.61 + i * .34
        width = 2.96 - i * .4
        sinew("ribcage", f"Rib {side}/{i}", [side * .28, y - .21, z],
              [side * width, y + .74, z + .7], .65, .67, "rib", .2)
    part("chest", f"Scapula {side}", [side * 2.12, 24.05, .9], [2.7, 3.8, 1.35],
         "back", [-22, side * 11, side * 20])
    for i in range(3):
        part("ribcage", f"Gill slit {side}/{i}", [side * (3.15 - i * .18), 23.15 - i * .69, -2.31],
             [.7, .26, 1.55], "gill", [9, side * 17, side * -19])

bone("crest", [0, 23, 1.7], "chest")
for i in range(6):
    y = (18.65, 20.12, 21.22, 22.74, 24.18, 25.27)[i]
    z = 2.1 + (5 - i) * .1
    length = (1.1, 1.5, 2.11, 3.05, 2.32, 1.45)[i]
    part("crest", f"Dorsal ray {i}", [0, y + .2, z + length * .37],
         [.49, .72, length], "rib", [-26 - i * 3, 0, 0])
    if 0 < i < 5:
        part("crest", f"Frayed membrane {i}", [.12, y - .39, z + length * .27],
             [.25, 1.32, length * .8], "fin", [-26 - i * 3, 0, 0])
for i, (x, y, z, length) in enumerate([(-3.6, 24, .45, 3.3), (-2.5, 21.7, 1.95, 4.1),
                                       (-1.9, 18.7, 1.7, 2.75), (2.85, 22, 1.5, 2.65),
                                       (.72, 17.25, 1.75, 3.1)]):
    sinew("chest" if i < 2 or i == 3 else "pelvis", f"Hanging river weed {i}", [x, y, z],
          [x + .44, y - length, z + .4], .44, .27, "weed", .12)

bone("neck", [0, 24.6, -2], "chest")
sinew("neck", "Corded neck", [0, 24.05, -1.35], [0, 27.27, -4.77], 3.25, 3.25, "sinew", 1.65)
sinew("neck", "Exposed throat tendon", [.59, 24.66, -3.44], [.72, 26.65, -5.79], .64, .67, "pale", .5)
bone("look", [0, 26.7, -4.2], "neck")
bone("head", [0, 26.8, -4.35], "look")
part("head", "Rear vault", [0, 28.59, -4.79], [4.56, 3.12, 3.91], "hide", [10, 0, 0],
     {"up": "back", "down": "sinew"}, uv_size=[4.38, 3.26, 3.8])
part("head", "Receding crown", [-.09, 29.61, -4.77], [3.78, 1.68, 3.37], "back", [12, 0, -3],
     {"north": "hide", "up": "hide"}, uv_size=[3.72, 2.08, 3.36])
part("head", "Sloping forehead", [.04, 29.23, -6.21], [3.79, 1.25, 1.36], "hide", [9, 0, -2],
     {"north": "pale"}, uv_size=[3.61, 1.43, 1.47])
part("head", "Narrow upper jaw", [0, 27.02, -6.99], [3.0, 1.21, 2.48], "hide", [-7, 0, 0],
     {"down": "mouth", "north": "sinew"}, uv_size=[2.76, 1.42, 2.74])
part("head", "Keel of the nasal bridge", [.08, 27.94, -7.33], [.86, 1.24, .99], "pale", [18, 0, -6],
     uv_size=[.87, 1.94, 1.86])
for side in (-1, 1):
    part("head", f"Nasal opening {side}", [side * .32, 27.47, -7.9], [.21, .46, .13],
         "gill", [0, 0, side * -22])
part("head", "Recessed throat", [0, 25.78, -6.24], [2.62, 2.27, 1.17], "throat",
     [-14, 0, 0], uv_size=[2.69, 1.9, 1.05])
part("head", "Upper gum", [0, 26.62, -7.24], [2.6, .41, 2.31], "mouth", [-7, 0, 0])

for name, side in (("left", -1), ("right", 1)):
    x, y = side * 1.16, 28.39 + side * .07
    part("head", f"Deep socket {name}", [x, y - .045, -6.91], [1.42, .88, .73], "throat", [0, 0, side * 9])
    part("head", f"Clouded eye {name}", [x, y - .035, -7.29], [.79, .32, .13], "eye", [0, 0, side * -8], uv_size=[.59, .34, .13])
    part("head", f"Slit pupil {name}", [x - side * .045, y - .035, -7.377], [.139, .28, .045], "pupil", uv_size=[.12, .28, .046])
    bone(f"lid_{name}", [x, y + .22, -7.42], "head")
    part(f"lid_{name}", f"Fleshy eyelid {name}", [x, y - .014, -7.44], [.98, .47, .085], "hide", uv_size=[.75, .53, .11])
    part("head", f"Heavy brow {name}", [x + side * .09, y + .43, -6.99],
         [1.63, .49, 1.15], "hide", [7, side * -9, side * -15], {"down": "back"},
         uv_size=[1.58, .72, 1.37])
    part("head", f"Collapsed temple {name}", [side * 1.71, 27.88, -5.52],
         [1.01, 1.96, 1.98], "back", [20, side * 14, side * 10])
    part("head", f"Sloping zygoma {name}", [side * 1.74, 27.5 + side * .07, -6.27], [.99, .62, 2.13],
         "hide", [11, side * -13, side * 11], {"up": "pale"}, uv_size=[1.05, .72, 2.62])
    part("head", f"Fleshy mandibular hinge {name}", [side * 1.65, 26.08, -4.97],
         [.99, 1.76, 1.70], "bruise", [-17, 0, side * 12])
    part("head", f"Torn cheek fold {name}", [side * 1.46, 26.52, -5.86],
         [.57, 1.2, 1.65], "sinew", [-18, side * 20, side * 12])

part("head", "Split scalp", [-1.02, 30.27, -5.11], [.31, .16, 2.35], "bruise", [21, -25, -5])
for i in range(3):
    part("head", f"Split gill below temple {i}", [-2.13 + i * .06, 27.72 - i * .24, -5.43 + i * .18],
         [.24, .18, 1.17], "gill", [-12, -15, -15])

JAW_REST_OPEN = 28
jaw_joint = [0, 26.26, -4.92]
bone("jaw_rest", jaw_joint, "head")
# The bind pose keeps the mouth open even when no clip keys the jaw.
bones["jaw_rest"]["rotation"] = [JAW_REST_OPEN, 0, 0]
bone("jaw", jaw_joint, "jaw_rest")
part("jaw", "Tapered chin", [0, 25.78, -7.23], [2.61, .83, 1.96], "hide", [5, 0, 0],
     {"up": "mouth", "down": "bruise", "north": "sinew"}, uv_size=[2.34, .91, 2.04])
for side in (-1, 1):
    part("jaw", f"Mandibular branch {side}", [side * 1.06, 25.96, -6.12], [.83, .89, 2.79],
         "sinew", [-7, side * -15, 0], {"up": "mouth"})
part("jaw", "Tongue within palate", [-.14, 26.27, -6.98], [1.13, .24, 1.49], "tongue", [10, 0, -7])
for i, (x, z, h) in enumerate([(-1.23, -6.92, .39), (-1.08, -7.63, .7), (-.72, -7.99, .51),
                               (-.27, -8.15, .33), (.29, -8.14, .48), (.72, -8.04, .42),
                               (1.06, -7.66, .61), (1.24, -7.08, .4)]):
    fang = h * (1.38 if i in (1, 6) else 1.14)
    part("head", f"Broken upper tooth {i}", [x, 26.55 - fang * .35, z],
         [.25, fang, .26], "tooth", [8 + i % 3 * 11, 0, (i - 4) * 5], {"south": "rib"},
         uv_size=[.24, h, .25])
    if i not in (2, 4):
        part("jaw", f"Lower tooth {i}", [x * .91, 26.14 + h * .19, z + .42],
             [.21, h * .62, .23], "tooth", [-18 + i * 3, 0, (4 - i) * 5])

HIP = (16.25, .2)
KNEE = (8.4, -2.18)
ANKLE = (1.6, .58)
for name, side in (("left", -1), ("right", 1)):
    mark = "bruise" if side < 0 else "hide"

    def at(x, y, z):
        return [side * x, y, z]

    shoulder, elbow, wrist = at(4.6, 24.05, -.85), at(6.15, 17.25, 1), at(6.6, 10.5, -.9)
    bone(f"shoulder_{name}", shoulder, "chest")
    part(f"shoulder_{name}", f"Scapular cap {name}", at(4.06, 24.03, -.84), [2.49, 2.38, 2.94],
         "hide", [19, side * 23, side * 33], {"south": mark})
    bone(f"arm_{name}", shoulder, f"shoulder_{name}")
    sinew(f"arm_{name}", "Triceps core", shoulder, elbow, 1.71, 1.91, "hide", 1.24)
    sinew(f"arm_{name}", "Tapering lateral deltoid", at(4.3, 24.09, -.61),
          at(5.56, 20.04, .03), 2.48, 2.46, "hide", .5, {"up": mark})
    sinew(f"arm_{name}", "Stringy biceps", at(4.94, 22.9, -2.15), at(5.92, 18.6, -.29),
          1.13, .63, "hide", .45, {"north": "pale"})
    bone(f"forearm_{name}", elbow, f"arm_{name}")
    part(f"forearm_{name}", "Knotted elbow", elbow, [1.94, 1.93, 1.99], mark, [16, 0, side * 9])
    sinew(f"forearm_{name}", "Ulna and wrist", elbow, wrist, 1.63, 1.68, "hide", .95)
    sinew(f"forearm_{name}", "Flexor belly", at(6.04, 16.89, .17), at(6.68, 12.39, -.51),
          2.1, 1.65, "sinew", .58)
    sinew(f"forearm_{name}", "Forearm tendons", at(6.07, 16.7, -.18), at(6.66, 10.78, -1.87),
          1.03, .64, "hide", .56, {"north": "pale"})
    for i in range(2 if side > 0 else 3):
        part(f"forearm_{name}", f"Ulnar spine {i}", at(7.12, 15.7 - i * 1.18, .46 - i * .18),
             [.56, 1.61 - i * .19, .63], "fin", [-27, 0, side * 36])
    bone(f"hand_{name}", wrist, f"forearm_{name}")
    part(f"hand_{name}", "Broad knuckled palm", at(6.63, 9.58, -1.16), [2.22, 1.84, 1.36],
         mark, [9, 0, side * -6])
    bone(f"fingers_{name}", at(6.65, 8.79, -1.12), f"hand_{name}")
    for i, length in enumerate((2.31, 3.08, 2.7, 1.95)):
        x = 5.8 + i * .53
        spread = (i - 1.45) * .32
        start = at(x, 8.92 + abs(i - 1.45) * .13, -1.21)
        joint = at(x + spread, 8.66 - length * .61, -1.04)
        tip = at(x + spread * 1.35, 8.55 - length, -1.92)
        sinew(f"fingers_{name}", f"Finger {i}", start, joint, .44, .52, "bruise", .42)
        sinew(f"fingers_{name}", f"Curved claw {i}", joint, tip, .29, .36, "claw", .25)
        if i < 3:
            part(f"fingers_{name}", f"Web {i}", at(x + .28, 8.35, -1.2), [.59, 1.18, .24],
                 "web", [1, 0, side * (i - 1) * 6])
    sinew(f"hand_{name}", "Opposed thumb", at(5.7, 9.9, -1.44), at(4.96, 8.52, -2.18), .54, .57, mark)
    sinew(f"hand_{name}", "Thumb claw", at(4.96, 8.52, -2.18), at(5.15, 7.73, -2.85), .32, .39, "claw")

    hip, knee, ankle = at(2.25, *HIP), at(2.25, *KNEE), at(2.25, *ANKLE)
    bone(f"thigh_{name}", hip, "pelvis")
    sinew(f"thigh_{name}", "Femur and knee", hip, knee, 2.02, 2.28, "hide", 1.4)
    sinew(f"thigh_{name}", "Withered upper thigh", at(2.14, 16.25, .21), at(2.4, 11.65, -1.36),
          2.67, 2.95, "hide", 1.0)
    sinew(f"thigh_{name}", "Exposed thigh cords", at(2.63, 15.9, -1.32), at(2.51, 9.37, -3.2),
          1.12, 1.01, mark)
    bone(f"shin_{name}", knee, f"thigh_{name}")
    part(f"shin_{name}", "Knee plate", at(2.25, 8.38, -2.54), [1.68, 1.9, 1.77], "hide", [32, 0, 0], {"north": "sinew"})
    sinew(f"shin_{name}", "Splayed shank", knee, ankle, 1.51, 1.57, "back", 1.3)
    sinew(f"shin_{name}", "High calf", at(2.25, 7.84, -1.59), at(2.18, 4.75, .06),
          1.74, 1.46, "hide", .33)
    sinew(f"shin_{name}", "Tibial ridge", at(2.33, 7.73, -2.89), at(2.42, 1.97, -.16),
          .96, 1.1, "hide", .85)
    bone(f"foot_{name}", ankle, f"shin_{name}")
    part(f"foot_{name}", "Heel", at(2.25, .91, .3), [2.12, 1.82, 2.34], "hide")
    part(f"foot_{name}", "Instep", at(2.25, .68, -1.32), [2.77, 1.36, 2.1], "sinew")
    for i in range(3):
        x = 1.42 + .78 * i
        length = (1.91, 2.38, 1.68)[i]
        part(f"foot_{name}", f"Toe {i}", at(x, .46, -2.34), [.7, .92, length],
             "hide", [0, side * (i - 1) * -12, 0])
        if i < 2:
            part(f"foot_{name}", f"Toe web {i}", at(x + .39, .28, -2.36), [.63, .23, 1.25], "web")
        part(f"foot_{name}", f"Toe claw {i}", at(x + (i - 1) * .18, .27, -2.34 - length / 2),
             [.44, .52, .79], "claw", [-12, 0, 0])


def clip(name, ticks, loop=False, hold=False):
    data = {"loop": "hold_on_last_frame" if hold else loop,
            "animation_length": ticks / 20, "bones": {}}
    clips[name] = data
    return data


def track(data, name, frames, channel="rotation"):
    assert name in bones
    if name == "jaw" and channel == "rotation":
        # Clips widen the resting gape; they never rotate back through the closed pose.
        frames = [(t, [-max(0, min(20, (-x - 3) * .58)), y, z]) for t, (x, y, z) in frames]
    # GeckoLib pitch is reflected relative to the sagittal plane used to author the poses.
    pitch = (-1, 1, 1) if channel == "rotation" else (1, 1, 1)
    data["bones"].setdefault(name, {})[channel] = {
        str(t / 20): [round(value * sign, 3) for value, sign in zip(vector, pitch)] for t, vector in frames
    }


def pose(data, frames):
    for name, keys in frames.items():
        track(data, name, keys)


def cycle(data, name, ticks, function):
    track(data, name, [(t, function(2 * math.pi * t / ticks)) for t in range(0, ticks + 1, 2)])


idle = clip("idle", 120, True)
cycle(idle, "chest", 120, lambda p: [2 * math.sin(2 * p), 1.5 * math.sin(p), 1.3 * math.sin(p + .5)])
cycle(idle, "pelvis", 120, lambda p: [0, 1.25 * math.sin(p - .7), 0])
pose(idle, {
    "neck": [(0, [0, 0, 0]), (23, [1, -4, 1]), (42, [-2, 5, 1]), (45, [3, 7, 0]),
             (50, [0, 4, -1]), (78, [-1, 2, 0]), (99, [-2, -4, 1]), (120, [0, 0, 0])],
    "head": [(0, [1, 0, 1]), (29, [0, -4, 2]), (46, [-2, 7, -2]),
             (71, [0, 5, 1]), (95, [3, -2, 0]), (120, [1, 0, 1])],
    "jaw": [(0, [4, 0, 0]), (38, [4, 0, 0]), (43, [-3, 1, 1]), (46, [4, 0, 0]),
            (86, [4, 0, 0]), (90, [-2, -1, 0]), (95, [4, 0, 0]), (120, [4, 0, 0])],
})
for name, side, phase in (("left", -1, .4), ("right", 1, 2.3)):
    cycle(idle, f"shoulder_{name}", 120, lambda p: [2.5 * math.sin(2 * p + phase), 0, 1.5 * side * math.sin(p)])
    cycle(idle, f"forearm_{name}", 120, lambda p: [3.5 * math.sin(p + phase), 0, 1.8 * side])
    cycle(idle, f"fingers_{name}", 120, lambda p: [7 + 6 * math.sin(2 * p + phase) + 4 * math.sin(3 * p), 0, 0])


def leg_pose(y, z, foot_pitch):
    upper, lower = math.dist(HIP, KNEE), math.dist(KNEE, ANKLE)
    down, forward = HIP[0] - y, HIP[1] - z
    distance = min(math.hypot(down, forward), upper + lower - .02)
    angle = math.atan2(forward, down)
    thigh = angle + math.acos((upper ** 2 + distance ** 2 - lower ** 2) / (2 * upper * distance))
    knee = -math.acos((distance ** 2 - upper ** 2 - lower ** 2) / (2 * upper * lower))
    bind_upper = math.atan2(HIP[1] - KNEE[1], HIP[0] - KNEE[0])
    bind_lower = math.atan2(KNEE[1] - ANKLE[1], KNEE[0] - ANKLE[0])
    return (math.degrees(thigh - bind_upper), math.degrees(knee + bind_upper - bind_lower),
            foot_pitch - math.degrees(thigh + knee - bind_lower))


def gait(name, ticks, running):
    data = clip(name, ticks, True)
    reach, lift, stance = (7.3, 4.6, .5) if running else (6.85, 2.85, .56)
    bob = lambda t: (-.93 if running else -.61) - .52 * math.cos(4 * math.pi * t / ticks)
    track(data, "root", [(t, [0, bob(t), 0]) for t in range(ticks + 1)], "position")
    cycle(data, "chest", ticks, lambda p: [-13 + 4 * math.cos(2 * p), 12 * math.sin(p), 4 * math.cos(p)]
          if running else [-3 + 3 * math.cos(2 * p), 7 * math.sin(p), 3 * math.cos(p)])
    cycle(data, "neck", ticks, lambda p: [6 + 4 * math.sin(2 * p), -4 * math.sin(p), 1] if running
          else [2 + 2 * math.sin(2 * p), -3 * math.sin(p), 1])
    track(data, "jaw", [(0, [-9 if running else 2, 0, 0])])
    cycle(data, "crest", ticks, lambda p: [3 * math.sin(2 * p), -4 * math.sin(p - .5), 0])
    for side, phase in (("left", 0), ("right", .5)):
        sign = -1 if side == "left" else 1
        legs = []
        for t in range(ticks + 1):
            p = (t / ticks + phase) % 1
            if p < stance:
                z = ANKLE[1] - reach + 2 * reach * p / stance
                y, pitch = ANKLE[0], 0
            else:
                s = (p - stance) / (1 - stance)
                z = ANKLE[1] + reach * math.cos(math.pi * s)
                y = ANKLE[0] + (lift + sign * .19) * math.sin(math.pi * s)
                pitch = -22 * math.sin(2 * math.pi * s)
            legs.append((t, leg_pose(y - bob(t), z, pitch)))
        for index, joint in enumerate(("thigh", "shin", "foot")):
            track(data, f"{joint}_{side}", [(t, [angles[index], 0, 0]) for t, angles in legs])
        cycle(data, f"arm_{side}", ticks, lambda p: [
            (17 if running else 3) - (40 if running else 21) * math.cos(p + phase * math.tau - .25),
            5 * sign, (10 if running else 5) * sign])
        cycle(data, f"forearm_{side}", ticks, lambda p: [
            (21 if running else 10) + (15 if running else 8) * math.sin(p + phase * math.tau - .55), 0, 0])
        cycle(data, f"hand_{side}", ticks, lambda p: [-7 + 9 * math.sin(p + phase * math.tau - .8), 0, 0])
        cycle(data, f"fingers_{side}", ticks, lambda p: [13 + 10 * math.sin(p + phase * math.tau - .7), 0, 0])


gait("walk", 16, False)
gait("run", 12, True)

wade = clip("wade", 26, True)
cycle(wade, "root", 26, lambda p: [-22 + 4 * math.sin(2 * p), 4 * math.sin(p), 0])
cycle(wade, "neck", 26, lambda p: [17 - 3 * math.sin(2 * p), 0, 0])
swim = clip("swim", 24, True)
cycle(swim, "root", 24, lambda p: [-83 + 3 * math.sin(2 * p), 2 * math.sin(p), 5 * math.sin(p)])
cycle(swim, "chest", 24, lambda p: [4 * math.sin(2 * p - .6), -8 * math.sin(p + .35), 0])
cycle(swim, "pelvis", 24, lambda p: [4 * math.sin(2 * p + .7), 0, 0])
cycle(swim, "crest", 24, lambda p: [0, 9 * math.sin(p - .6), 0])
cycle(swim, "neck", 24, lambda p: [67 + 4 * math.cos(2 * p), 3 * math.sin(p), 0])
cycle(swim, "jaw", 24, lambda p: [-3 - 4 * math.sin(p), 0, 0])
tread = clip("tread", 36, True)
cycle(tread, "root", 36, lambda p: [-67 + 4 * math.sin(2 * p), 0, 4 * math.sin(p)])
cycle(tread, "neck", 36, lambda p: [55 - 4 * math.sin(2 * p), 0, 0])
for name, sign, phase in (("left", -1, 0), ("right", 1, math.pi)):
    cycle(swim, f"arm_{name}", 24, lambda p: [79 + 56 * math.cos(p + phase), sign * 10,
          sign * (14 + 19 * (1 + math.sin(p + phase)) / 2)])
    cycle(swim, f"forearm_{name}", 24, lambda p: [19 + 23 * math.sin(p + phase - .35), sign * 13, 0])
    cycle(swim, f"hand_{name}", 24, lambda p: [-9 + 11 * math.cos(p + phase - .6), sign * 8, 0])
    track(swim, f"hand_{name}", [(0, [0, .24, 0])], "position")
    cycle(swim, f"fingers_{name}", 24, lambda p: [13 - 17 * math.sin(p + phase), 0, 0])
    for data, length, amount in ((swim, 24, 1), (tread, 36, .48)):
        cycle(data, f"thigh_{name}", length, lambda p: [-10 + amount * 16 * math.sin(2 * p + phase), 0, sign * 3])
        cycle(data, f"shin_{name}", length, lambda p: [17 - amount * 18 * (1 + math.cos(2 * p + phase)), 0, 0])
        cycle(data, f"foot_{name}", length, lambda p: [-9 - amount * 9 * math.sin(2 * p + phase - .5), 0, 0])
        track(data, f"foot_{name}", [(0, [0, .58, -.17])], "position")
    cycle(wade, f"thigh_{name}", 26, lambda p: [-14 + .6 * 24 * math.sin(2 * p + phase), 0, sign * 3])
    cycle(wade, f"shin_{name}", 26, lambda p: [-16 + .6 * 20 * math.cos(2 * p + phase), 0, 0])
    cycle(wade, f"foot_{name}", 26, lambda p: [20 - .6 * 15 * math.sin(2 * p + phase - .5), 0, 0])
    for data, length in ((tread, 36), (wade, 26)):
        cycle(data, f"arm_{name}", length, lambda p: [26 + 22 * math.cos(p + phase), 0, sign * (22 + 14 * math.sin(p + phase))])
        cycle(data, f"forearm_{name}", length, lambda p: [18 + 14 * math.sin(p + phase), sign * 12, 0])
        cycle(data, f"fingers_{name}", length, lambda p: [5 + 13 * math.cos(p + phase), 0, 0])


def attack_track(data, joint, poses, times=(0, 4, 6, 8, 11)):
    track(data, joint, list(zip(times, poses, strict=True)))


swipe = clip("attack", 11)
for joint, poses in {
    "pelvis": [[0, 0, 0], [0, -7, -4], [0, 11, 5], [0, 9, 4], [0, 0, 0]],
    "chest": [[-4, 0, 0], [9, -31, -8], [-15, 13, 8], [-14, 32, 6], [-4, 5, 0]],
    "shoulder_right": [[0, 0, 0], [-22, -22, 15], [13, 9, 5], [10, 20, 0], [0, 0, 0]],
    "arm_right": [[10, 0, 0], [5, -22, 49], [75, -15, 15], [74, 26, -15], [12, 0, 6]],
    "forearm_right": [[10, 0, 0], [60, -7, 8], [10, 0, 0], [20, 11, 0], [8, 0, 0]],
    "hand_right": [[0, 0, 0], [-28, -14, 0], [-11, 0, 0], [16, 0, 0], [0, 0, 0]],
    "fingers_right": [[10, 0, 0], [-21, 0, 0], [-11, 0, 0], [24, 0, 0], [10, 0, 0]],
    "arm_left": [[9, 0, 0], [19, 4, -14], [-18, 0, -16], [-23, 0, -25], [9, 0, 0]],
    "head": [[0, 0, 0], [3, 15, 3], [-5, -8, 0], [-3, -14, -3], [0, 0, 0]],
    "jaw": [[3, 0, 0], [-20, 0, 0], [-27, 0, 0], [-7, 0, 0], [4, 0, 0]],
}.items():
    attack_track(swipe, joint, poses)

chop = clip("attack_followup", 13)
for joint, poses in {
    "pelvis": [[0, 0, 0], [0, 5, 3], [0, -5, -5], [0, -7, -4], [0, 0, 0]],
    "chest": [[-6, 8, 0], [16, 11, 8], [-22, -14, -7], [-28, -19, -4], [-4, 0, 0]],
    "shoulder_left": [[0, 0, 0], [23, 3, -7], [15, -7, -2], [6, -13, 0], [0, 0, 0]],
    "arm_left": [[12, 0, -4], [137, 11, -17], [80, 8, -9], [58, -18, 3], [12, 0, -7]],
    "forearm_left": [[11, 0, 0], [26, 0, -9], [-3, 4, 0], [15, -5, 0], [8, 0, 0]],
    "hand_left": [[0, 0, 0], [-26, 0, 0], [-12, 0, 0], [23, 0, 0], [0, 0, 0]],
    "fingers_left": [[8, 0, 0], [-25, 0, 0], [-9, 0, 0], [35, 0, 0], [8, 0, 0]],
    "arm_right": [[16, 0, 5], [-13, 6, 21], [32, -3, 13], [5, -4, 12], [10, 0, 0]],
    "head": [[0, 0, 0], [4, -8, 3], [13, 8, 0], [6, 4, -3], [0, 0, 0]],
    "jaw": [[4, 0, 0], [-16, 0, 0], [-31, 0, 0], [-4, 0, 0], [4, 0, 0]],
}.items():
    attack_track(chop, joint, poses, (0, 4, 6, 8, 13))

snarl = clip("snarl", 12)
pose(snarl, {
    "chest": [(0, [0, 0, 0]), (3, [-12, 0, -4]), (7, [8, 0, 4]), (12, [0, 0, 0])],
    "head": [(0, [0, 0, 0]), (3, [6, -5, 0]), (7, [-11, 0, 1]), (9, [5, 1, 0]), (12, [0, 0, 0])],
    "jaw": [(0, [2, 0, 0]), (3, [-6, 0, 0]), (6, [-38, -2, 0]), (8, [-34, 0, 0]),
            (9, [4, 0, 0]), (12, [2, 0, 0])],
    "arm_left": [(0, [0, 0, 0]), (5, [-22, 0, -24]), (12, [0, 0, 0])],
    "arm_right": [(0, [0, 0, 0]), (5, [-19, 0, 21]), (12, [0, 0, 0])],
})

dash = clip("hunt_dash", 28)
dash_ticks = (0, 5, 12, 14, 16, 19, 22, 25, 28)
for joint, poses in {
    "chest": [[0, 0, 0], [-12, -7, 0], [-25, -9, -3], [-34, -7, -2], [-40, 0, 0],
              [-36, 4, 0], [-19, 0, 0], [-12, 0, 0], [0, 0, 0]],
    "neck": [[0, 0, 0], [8, 0, 0], [14, 0, 0], [17, 0, 0], [22, 0, 0],
             [26, 0, 0], [16, 0, 0], [10, 0, 0], [0, 0, 0]],
    "jaw": [[4, 0, 0], [3, 0, 0], [-12, 0, 0], [-17, 0, 0], [-28, 0, 0],
            [-30, 0, 0], [-18, 0, 0], [-3, 0, 0], [4, 0, 0]],
    "arm_left": [[8, 0, 0], [-17, 0, -12], [-34, 0, -12], [-28, 0, -13], [63, 0, -9],
                 [78, 8, -6], [65, 5, -8], [20, 4, -6], [9, 0, 0]],
    "arm_right": [[8, 0, 0], [-23, 0, 15], [-43, 0, 15], [-30, 0, 12], [72, 0, 9],
                  [83, -8, 7], [64, -7, 8], [22, 0, 8], [9, 0, 0]],
}.items():
    attack_track(dash, joint, poses, dash_ticks)
for side in ("left", "right"):
    sign = -1 if side == "left" else 1
    track(dash, f"forearm_{side}", [(0, [8, 0, 0]), (12, [34, 0, 0]), (16, [10, 0, 0]),
                                    (22, [13, 0, 0]), (26, [28, 0, 0]), (28, [8, 0, 0])])
    leg_frames = []
    root_heights = (0, -1.6, -3.1, -3.25, -.4, 0, -.1, -1.45, 0)
    for time, height in zip(dash_ticks, root_heights):
        reach = sign * (1.55 if 5 <= time <= 14 else 0)
        tuck = (3.8 + sign * .85 if time == 19 else 1.7 if time in (16, 22) else 0)
        leg_frames.append((time, leg_pose(ANKLE[0] - height + tuck, ANKLE[1] + reach + tuck * .62, 0)))
    for index, joint in enumerate(("thigh", "shin", "foot")):
        track(dash, f"{joint}_{side}", [(time, [angles[index], 0, 0]) for time, angles in leg_frames])
track(dash, "root", [(t, [0, y, 0]) for t, y in zip(dash_ticks, root_heights)], "position")
hurt = clip("hurt", 9)
pose(hurt, {"chest": [(0, [0, 0, 0]), (3, [14, -9, 7]), (9, [0, 0, 0])],
            "head": [(0, [0, 0, 0]), (3, [-12, 7, 0]), (9, [0, 0, 0])],
            "jaw": [(0, [1, 0, 0]), (3, [-22, 0, 0]), (9, [2, 0, 0])]})
stun = clip("stun", 20, True)
cycle(stun, "chest", 20, lambda p: [-16 + 4 * math.sin(p), 3 * math.sin(2 * p), 3])
cycle(stun, "neck", 20, lambda p: [-14 + 5 * math.sin(p - .4), -9, 6])
cycle(stun, "jaw", 20, lambda p: [-16 + 5 * math.sin(p + .3), 0, 0])
death = clip("death", 19, hold=True)
pose(death, {"root": [(0, [0, 0, 0]), (6, [-12, 0, 12]), (16, [-16, 0, 83]), (19, [-16, 0, 87])],
             "head": [(0, [0, 0, 0]), (9, [15, 0, -11]), (19, [18, 0, -7])],
             "jaw": [(0, [2, 0, 0]), (6, [-27, 0, 0]), (19, [-13, 0, 0])]})
track(death, "root", [(0, [0, 0, 0]), (6, [0, -4, 0]), (16, [0, -10.5, 0]), (19, [0, -10.7, 0])], "position")


def uid(key):
    return str(uuid5(NAMESPACE_URL, "witchersbestiary:drowner/" + key))


def reflect(vector):
    return [-vector[0], vector[1], vector[2]]


def reflect_rotation(vector):
    return [-vector[0], -vector[1], vector[2]]


elements, groups, bb_animations = [], {}, []
for key, data in bones.items():
    group = {"name": key, "uuid": uid(key), "origin": reflect(data["pivot"]),
             "rotation": reflect_rotation(data.get("rotation", [0, 0, 0])), "children": [], "isOpen": False}
    groups[key] = group
    if "parent" in data:
        groups[data["parent"]]["children"].append(group)
    for i, cube in enumerate(data["cubes"]):
        x, y, z = cube["origin"]
        w, h, depth = cube["size"]
        assert min(w, h, depth) > 0 and set(cube["uv"]) == set(FACES)
        element = {"name": labels[key, i], "uuid": uid(f"{key}/{i}"), "type": "cube",
                   "from": [-x-w, y, z], "to": [-x, y+h, z+depth],
                   "origin": reflect(cube.get("pivot", data["pivot"])),
                   "rotation": reflect_rotation(cube.get("rotation", [0, 0, 0])),
                   "box_uv": False, "autouv": 0, "faces": {}}
        for face, mapping in cube["uv"].items():
            u, v = mapping["uv"]
            du, dv = mapping["uv_size"]
            assert 0 <= u < u + du <= SIZE and 0 <= v < v + dv <= SIZE
            element["faces"][face] = {"uv": [u+du, v+dv, u, v] if face in {"up", "down"} else [u, v, u+du, v+dv],
                                      "texture": 0}
        elements.append(element)
        group["children"].append(element["uuid"])

animations = {}
for name, details in clips.items():
    title = "animation.drowner." + name
    animations[title] = details
    animators = {}
    for key, channels in details["bones"].items():
        frames = []
        for channel, points in channels.items():
            for time, value in points.items():
                assert 0 <= float(time) <= details["animation_length"]
                coordinates = reflect_rotation(value) if channel == "rotation" else reflect(value)
                frames.append({"channel": channel, "data_points": [dict(zip("xyz", coordinates))],
                               "time": float(time), "interpolation": "linear",
                               "uuid": uid(f"{name}/{key}/{channel}/{time}")})
        animators[uid(key)] = {"name": key, "type": "bone", "keyframes": frames}
    loop = "hold" if name == "death" else "loop" if details["loop"] else "once"
    bb_animations.append({"name": title, "uuid": uid(title), "loop": loop, "length": details["animation_length"],
                          "snapping": 20, "animators": animators})

png = io.BytesIO()
texture.save(png, format="PNG", optimize=True)
atlas = png.getvalue()
bb = {"meta": {"format_version": "4.10", "model_format": "bedrock", "box_uv": False},
      "name": "Drowner Reforged", "model_identifier": "drowner", "visible_box": [4, 4, 1],
      "resolution": {"width": SIZE, "height": SIZE}, "elements": elements, "outliner": [groups["steering"]],
      "textures": [{"id": "0", "uuid": uid("texture"), "name": "drowner.png", "mode": "bitmap",
                    "width": SIZE, "height": SIZE, "uv_width": SIZE, "uv_height": SIZE,
                    "source": "data:image/png;base64," + base64.b64encode(atlas).decode("ascii")}],
      "animations": bb_animations}
geometry = {"format_version": "1.12.0", "minecraft:geometry": [{
    "description": {"identifier": "geometry.drowner", "texture_width": SIZE, "texture_height": SIZE,
                    "visible_bounds_width": 4, "visible_bounds_height": 4, "visible_bounds_offset": [0, 1, 0]},
    "bones": [{k: v for k, v in data.items() if v != []} for data in bones.values()]}]}


def encoded(document):
    formatted = json.dumps(document, indent=2)
    vector = r"\[\s*(-?\d+(?:\.\d+)?(?:,\s*-?\d+(?:\.\d+)?)*)\s*\]"
    return (re.sub(vector, lambda match: "[" + " ".join(match[1].split()) + "]", formatted) + "\n").encode()


def trophy_assets():
    """Reuse the live head cuboids and atlas pixels for both static placements."""
    import itertools

    def point(x, y, z):
        return [8 + x * 1.3, (y - 24) * 1.14 + 7.32, 12.55 + z * 1.16]

    def rotate(values, pivot, axis, angle):
        result = list(values)
        j, k = (axis + 1) % 3, (axis + 2) % 3
        a, b = values[j] - pivot[j], values[k] - pivot[k]
        n = math.radians(angle)
        result[j] = pivot[j] + a * math.cos(n) - b * math.sin(n)
        result[k] = pivot[k] + a * math.sin(n) + b * math.cos(n)
        return result

    def cube_for_java(name, center, size, uvs, angles=(0, 0, 0)):
        element = {"name": name, "from": [round(x - w/2, 4) for x, w in zip(center, size)],
                   "to": [round(x + w/2, 4) for x, w in zip(center, size)], "faces": {}}
        for face, data in uvs.items():
            u, v = data["uv"]
            w, h = data["uv_size"]
            coords = [u + w, v + h, u, v] if face in ("up", "down") else [u, v, u + w, v + h]
            element["faces"][face] = {"uv": [n * 16 / SIZE for n in coords], "texture": "#head"}
        axis = max(range(3), key=lambda i: abs(angles[i]))
        angle = 22.5 if angles[axis] > 11.25 else -22.5 if angles[axis] < -11.25 else 0
        if angle:
            element["rotation"] = {"origin": [round(n, 4) for n in center], "axis": "xyz"[axis], "angle": angle}
        return element

    def fitting(name, center, size, material):
        x, y, z = size
        uvs = {face: paint(w, h, material, shade) for face, (w, h), shade in
               zip(FACES, ((x,y), (x,y), (z,y), (z,y), (x,z), (x,z)), (0, -6, -5, -3, 8, -9))}
        return cube_for_java(name, center, size, uvs)

    head = []
    for group in ("head", "jaw"):
        for i, source in enumerate(bones[group]["cubes"]):
            size = source["size"]
            center = [x + w/2 for x, w in zip(source["origin"], size)]
            angles = list(source.get("rotation", (0, 0, 0)))
            if group == "jaw":
                center = rotate(center, jaw_joint, 0, -JAW_REST_OPEN)
                angles[0] -= JAW_REST_OPEN
            head.append(cube_for_java(labels[group, i], point(*center),
                        [1.3 * size[0], 1.14 * size[1], 1.16 * size[2]], source["uv"], angles))

    neck = [
        fitting("ragged cut of the neck", [8, 5.14, 8.96], [3.77, 5.25, 3.18], "sinew"),
        fitting("drowned throat", [7.89, 6.03, 7.89], [2.57, 4.39, 2.66], "hide"),
        fitting("exposed throat tendon", [8.56, 6.39, 6.84], [.62, 2.93, 1.01], "rib"),
    ]
    floor = [
        fitting("walnut plinth", [8, .49, 7.93], [10.6, .98, 9.64], "walnut"),
        fitting("recessed plinth crown", [8, 1.33, 7.93], [9.53, .7, 8.57], "back"),
        fitting("raised display collar", [8, 2.21, 8.67], [6.0, 1.14, 5.25], "walnut"),
        fitting("aged brass nameplate", [8, 1.04, 3.07], [3.6, .65, .18], "brass"),
    ] + neck + head

    def slide(cube, distance):
        result = {**cube, "from": [*cube["from"][:2], round(cube["from"][2] + distance, 4)],
                  "to": [*cube["to"][:2], round(cube["to"][2] + distance, 4)]}
        if "rotation" in cube:
            rot = cube["rotation"]
            result["rotation"] = {**rot, "origin": [*rot["origin"][:2], round(rot["origin"][2] + distance, 4)]}
        return result

    wall = [
        fitting("wall shield", [8, 8, 15.54], [10.7, 13.7, .92], "walnut"),
        fitting("stepped shield shoulders", [8, 8, 14.94], [9.7, 12.4, .34], "back"),
        fitting("carved collar", [8, 7.38, 13.8], [6.1, 6.97, 1.92], "walnut"),
        fitting("left pin", [3.67, 12.86, 14.55], [.46, .46, .47], "brass"),
        fitting("right pin", [12.33, 12.86, 14.55], [.46, .46, .47], "brass"),
        fitting("aged brass nameplate", [8, 2.54, 14.62], [3.9, .75, .28], "brass"),
    ] + [slide(cube, 3.65) for cube in neck + head]

    png = io.BytesIO()
    texture.save(png, format="PNG", optimize=True)
    atlas_bytes = png.getvalue()
    result = {ASSETS / "textures/block/drowner_head.png": atlas_bytes}
    for name, elements, min_depth in (("drowner_head", floor, 2), ("drowner_head_wall", wall, 6)):
        refs = {key: "witchersbestiary:block/drowner_head" for key in ("head", "particle")}
        result[ASSETS / "models/block" / f"{name}.json"] = encoded({"textures": refs, "elements": elements})
        editable = {"meta": {"format_version": "4.10", "model_format": "java_block", "box_uv": False},
                    "name": name, "resolution": {"width": SIZE, "height": SIZE},
                    "elements": [], "outliner": [], "textures": [{"id": "0", "name": "drowner_head.png",
                      "width": SIZE, "height": SIZE, "source": "data:image/png;base64," +
                      base64.b64encode(atlas_bytes).decode()}]}
        for i, part_data in enumerate(elements):
            rot = part_data.get("rotation", {})
            for corner in itertools.product(*zip(part_data["from"], part_data["to"])):
                x, y, z = rotate(corner, rot["origin"], "xyz".index(rot["axis"]), rot["angle"]) if rot else corner
                assert 2 <= x <= 14 and 0 <= y <= 16 and min_depth <= z <= 16, (part_data["name"], x, y, z)
            key = uid(f"{name}/{i}")
            editable["outliner"].append(key)
            editable["elements"].append({
                "name": part_data["name"], "type": "cube", "uuid": key, "from": part_data["from"],
                "to": part_data["to"], "origin": rot.get("origin", [8, 8, 8]),
                "rotation": [rot["angle"] if rot.get("axis") == axis else 0 for axis in "xyz"],
                "faces": {face: {"uv": [n * SIZE / 16 for n in data["uv"]], "texture": 0}
                          for face, data in part_data["faces"].items()},
            })
        result[ART / f"{name}.bbmodel"] = encoded(editable)
    return result


outputs = {
    ASSETS / "geo/drowner.geo.json": encoded(geometry),
    ASSETS / "animations/drowner.animation.json": encoded({"format_version": "1.8.0", "animations": animations}),
    ASSETS / "textures/entity/drowner.png": atlas,
    ART / "drowner.bbmodel": encoded(bb),
}
outputs.update(trophy_assets())
if sys.argv[1:] == ["--check"]:
    for path, data in outputs.items():
        if path.read_bytes() != data:
            raise SystemExit(f"Stale Drowner asset: {path.relative_to(ROOT)}")
else:
    ART.mkdir(parents=True, exist_ok=True)
    for path, data in outputs.items():
        path.write_bytes(data)
print(f"{len(bones)} bones, {len(elements)} cubes, {len(clips)} clips, two static trophy placements")
