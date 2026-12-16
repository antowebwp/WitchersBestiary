"""Generate the original Ghoul rig, pixel atlas, motion and editable Blockbench project."""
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
ART = ROOT / "art_source/ghoul"
SIZE = 256
FACES = ("north", "south", "east", "west", "up", "down")
PALETTE = {
    "hide": (119, 93, 83), "pale": (151, 126, 109), "back": (83, 67, 66),
    "rib": (155, 132, 110), "bruise": (86, 55, 68), "sinew": (101, 66, 59),
    "wound": (95, 48, 49), "mouth": (61, 35, 39), "throat": (18, 11, 15),
    "tongue": (83, 40, 48), "tooth": (184, 161, 116), "claw": (51, 43, 43),
    "eye": (187, 149, 92), "pupil": (31, 19, 16),
    "scab": (61, 34, 40), "worn_bone": (130, 108, 91),
}
texture = Image.new("RGBA", (SIZE, SIZE))
rng = random.Random(236)
face_rng = random.Random(1661)
bones, labels, clips = {}, {}, {}
u_cursor = v_cursor = row_height = 1


def paint(w, h, material, shade):
    global u_cursor, v_cursor, row_height
    w, h = max(2, math.ceil(w * 1.3)), max(2, math.ceil(h * 1.3))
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
            if material in {"rib", "tooth", "claw"}:
                value += 11 - 18 * y / h
            if material in {"hide", "pale", "back"}:
                value += (6 if y % 7 == 1 and x % 5 == 0 else 0) - (8 if patch < -14 else 0)
            if material in {"eye", "pupil", "throat"}:
                value = shade + rng.randint(-3, 3)
            texture.putpixel((u + x, v + y), tuple(round(max(0, min(255, c + value))) for c in base) + (255,))
    return {"uv": [u, v], "uv_size": [w, h]}


def weather_face(uv, material):
    """Add bone flecks, bruise and dark seams in the head's reserved atlas cells."""
    if material in {"eye", "pupil", "throat"}:
        return
    u, v = uv["uv"]
    w, h = uv["uv_size"]
    for y in range(h):
        for x in range(w):
            color = texture.getpixel((u+x, v+y))
            grain = face_rng.choice((-20, -14, -8, -2, 3, 8, 14, 20))
            if material in {"pale", "worn_bone", "hide"} and face_rng.randrange(5) == 0:
                color = tuple(round(c*.69 + tint*.31) for c, tint in zip(color, (80, 44, 46))) + (255,)
            texture.putpixel((u+x, v+y), tuple(max(0, min(255, c+grain)) for c in color[:3]) + (255,))


def bone(name, pivot, parent=None):
    bones[name] = {"name": name, "pivot": pivot, "cubes": []}
    if parent:
        assert parent in bones
        bones[name]["parent"] = parent


def part(group, label, center, size, material, rotation=None, faces=None, *, uv_size=None):
    # Keep the previous head allocations so the rest of the atlas stays stable.
    x, y, z = uv_size or size
    dimensions = ((x, y), (x, y), (z, y), (z, y), (x, z), (x, z))
    uv = {face: paint(*dims, (faces or {}).get(face, material), shade)
          for face, dims, shade in zip(FACES, dimensions, (2, -5, -6, -3, 11, -12))}
    if group == "head" or group == "jaw":
        for face, mapping in uv.items():
            weather_face(mapping, (faces or {}).get(face, material))
    cube = {"origin": [round(c - s / 2, 4) for c, s in zip(center, size)], "size": size, "uv": uv}
    if rotation:
        cube.update(rotation=rotation, pivot=center)
    labels[group, len(bones[group]["cubes"])] = label
    bones[group]["cubes"].append(cube)


def sinew(group, label, a, b, width, depth, material, overlap=.35, faces=None, *, uv_size=None):
    """Orient a single cuboid along an anatomical axis, with covered joint seams."""
    dx, dy, dz = (end - start for start, end in zip(a, b))
    if dy < 0:
        dx, dy, dz = -dx, -dy, -dz
    center = [round((start + end) / 2, 4) for start, end in zip(a, b)]
    length = math.dist(a, b)
    pitch = math.atan2(dz, math.hypot(dx, dy))
    roll = math.atan2(dx, dy)
    # GeckoLib reflects pivot X and negates raw pitch, then applies Z * Y * X.
    rotation = [round(-math.degrees(pitch), 3), 0, round(math.degrees(roll), 3)]
    rendered = (-math.sin(roll)*math.cos(pitch), math.cos(roll)*math.cos(pitch), math.sin(pitch))
    assert math.dist(rendered, (-dx/length, dy/length, dz/length)) < .0001
    part(group, label, center, [width, round(length + overlap, 4), depth], material, rotation, faces, uv_size=uv_size)


bone("root", [0, 0, 0])
bone("chest", [0, 16.0, -4.1], "root")
part("chest", "Heart and sternum", [0, 14.95, -3.5], [7.30, 5.9, 9.5], "back", [-8, 0, 0])
sinew("chest", "Thoracic ridge", [0, 18.4, -8], [0, 18.1, 3.0], 4.2, 3.5, "hide")
bone("ribs", [0, 16, -2], "chest")
for side in (-1, 1):
    for i in range(4):
        z = -5.7 + i * 2.16
        sinew("ribs", f"Rib crest {side}/{i}", [side * (2.4-i*.18), 18.85-i*.27, z],
              [side * (4.45-i*.25), 16.05-i*.32, z+.66], .91, 1.11, "rib")
        sinew("ribs", f"Rib hook {side}/{i}", [side * (4.45-i*.25), 16.05-i*.32, z+.66],
              [side * (2.9-i*.31), 13.63+i*.22, z+.26], .82, 1, "rib")
    part("chest", f"Scapular ridge {side}", [side*3.51, 18.65, -5.27+side*.23],
         [2.85, 2.25, 5.59], "hide", [12, side*19, side*16])
for i in range(6):
    z = -6 + i * 1.75
    part("chest", f"Dorsal scute {i}", [(i%3-1)*.24, 20.37-abs(i-2)*.38, z],
         [1.22-i*.043, 1.43+(i%3)*.38, 1.18], "rib" if i < 4 else "hide", [-28-i*3, 5-i*2, i*2-5])
bone("pelvis", [0, 14.6, 9.55], "root")
sinew("pelvis", "Sunken abdomen", [0, 14.65, .4], [0, 14.75, 9.98], 4.70, 3.65, "bruise")
sinew("pelvis", "Lumbar sinew", [0, 17.6, 1.2], [0, 16.3, 10.95], 3.83, 2.65, "hide")
part("pelvis", "Sacrum", [0, 15.37, 10.9], [5.42, 3.84, 4.18], "back", [-7, 0, 0])
for side in (-1, 1):
    sinew("pelvis", f"Iliac blade {side}", [side*2.68, 16.05, 8.58], [side*2.57, 14.23, 11.87],
          1.92, 2.25, "pale")
part("pelvis", "Uneven coccyx", [.3, 14.11, 13.13], [1.60, 1.65, 2.21], "sinew", [29, -11, 2])
bone("neck", [0, 17.2, -6.4], "chest")
sinew("neck", "Trapezius", [0, 17.75, -5.6], [0, 15.65, -10.1], 5.6, 4.42, "back", .9)
for side in (-1, 1):
    sinew("neck", f"Neck cable {side}", [side*2.75, 17.05, -6.03], [side*2.14, 14.46, -10.23],
          1.63, 1.91, "sinew")
bone("look", [0, 15.2, -10.2], "neck")
bone("head", [0, 15.2, -10.2], "look")
# The rear vault flows down into a long, tapered muzzle along the same sloping line.
sinew("head", "Sunken vault", [.06, 16.08, -9.83], [-.04, 15.43, -13.96],
      4.54, 3.00, "hide", .85, {"up": "hide"}, uv_size=(6.42, 4.5, 4.8))
sinew("head", "Split cranial ridge", [-.32, 17.16, -10.75], [-.25, 15.25, -15.34],
      3.24, 1.25, "pale", .42, uv_size=(5.84, 2.01, 2.39))
sinew("head", "Palate", [.04, 13.42, -11.46], [0, 13.21, -16.05],
      2.97, .63, "mouth", .43, uv_size=(5.15, 1.12, 3.86))
part("head", "Deep throat", [0, 11.85, -11.62], [3.16, 3.19, 1.15], "throat", [16, 0, 0],
     uv_size=(4.05, 3.50, 1.03))
sinew("head", "Sloping nasal bones", [.10, 15.75, -13.13], [.16, 13.87, -16.30],
      1.58, 1.24, "pale", .39, uv_size=(1.49, 1.63, 1.2))

for side, suffix in ((-1, "left"), (1, "right")):
    stagger = .11 if side < 0 else -.05
    part("head", f"Hollow orbit {suffix}", [side*1.54, 14.96+stagger, -13.57],
         [1.66, 1.37, 1.65], "throat", [13, side*26, -side*8], uv_size=(2.49, 1.68, 1.19))
    eye = [side*(1.79 if side < 0 else 1.63), 14.83+stagger-(.16 if side < 0 else 0),
           -14.61+side*.045]
    part("head", f"Amber iris {suffix}", eye, [.63, .45, .39], "eye",
         [0, side*24, -side*8], {"down": "eye"}, uv_size=(1.13, .68, .35))
    part("head", f"Pupil {suffix}", [eye[0]+side*.030, eye[1]+.025, eye[2]-.225],
         [.19, .30, .14], "pupil", [0, side*15, 0], uv_size=(.37, .50, .19))
    sinew("head", f"Supraorbital ridge {suffix}", [side*1.87, 16.19+stagger, -12.63],
          [side*1.13, 15.13+stagger, -14.94], .81 if side < 0 else .96, .76, "pale", .26,
          uv_size=(2.99, .92, 1.4))
    sinew("head", f"Undercut cheek {suffix}", [side*2.06, 14.85+stagger, -11.72],
          [side*1.69, 14.14+stagger, -14.74], .70 if side < 0 else .89, .63, "sinew", .45,
          {"up": "pale"}, uv_size=(1.78, 1.44, 2.98))
    sinew("head", f"Frayed masseter {suffix}", [side*1.97, 14.88, -10.40],
          [side*1.56, 12.02, -11.68], .93 if side < 0 else 1.20, 1.04, "wound" if side < 0 else "bruise",
          uv_size=(1.74, 3.8304, 1.65))
    part("head", f"Eroded naris {suffix}", [side*.37+.13, 13.89+stagger, -16.48+side*.06],
         [.49 if side < 0 else .41, .59, .32], "throat", [19, side*17, side*14],
         uv_size=(.48, .54, .25))
    lid = [eye[0]+side*.02, eye[1], eye[2]-.34]
    bone(f"lid_{suffix}", lid, "head")
    part(f"lid_{suffix}", f"Eyelid {suffix}", lid, [.73, .57, .18], "hide",
         [0, side*22, -side*8], uv_size=(1.27, .75, .22))

bone("jaw", [0, 12.64, -10.68], "head")
JAW_REST = 34
JAW_MAX = 51
bones["jaw"]["rotation"] = [JAW_REST, 0, 0]
sinew("jaw", "Tapered jaw floor", [-.06, 11.94, -11.16], [.10, 11.96, -15.36],
      2.47, .69, "mouth", .37, {"north": "hide", "down": "back"}, uv_size=(4.62, 1.14, 3.65))
sinew("jaw", "Tongue", [.17, 12.34, -11.89], [.06, 12.28, -14.21],
      1.27, .28, "tongue", .34, uv_size=(2.06, .31, 2.52))
for side in (-1, 1):
    sinew("jaw", f"Exposed mandible {side}", [side*1.57, 12.61, -10.83], [side*.93, 11.99, -15.31],
          .74 if side < 0 else .90, .76, "hide", .44, uv_size=(1.28, 3.557, 1.21))
    upper = (.55, .73, 1.48, .81, .65) if side < 0 else (.62, .45, 1.56, .51, .74)
    lower = (.44, .55, .78, .33, .65) if side < 0 else (.58, .35, .85, .66, .47)
    for i, (x, z) in enumerate(zip((.32, .80, 1.27, 1.53, 1.55), (-16.37, -16.18, -15.89, -15.08, -14.13))):
        gum = 13.15 + (.11 if i == 0 and side < 0 else 0)
        x *= side
        bend = side*(.08 if i == 2 else -.065)
        sinew("head", f"Upper fang {side}/{i}", [x, gum, z],
              [x+bend*.40, gum-upper[i]*(.73 if i == 2 else 1), z+.15],
              .33 if i == 2 else .28, .35, "tooth", .055, uv_size=(.43, 1.32, .42))
        lower_z = -15.44 + (0, .20, .49, 1.30, 2.15)[i]
        sinew("jaw", f"Lower fang {side}/{i}", [x*.79, 12.23, lower_z],
              [x*.80-bend*.6, 12.23+lower[i], lower_z+.06], .31, .32, "tooth", .04,
              uv_size=(.38, 1.18, .40))

LIMBS = {}
for side, suffix in ((-1, "left"), (1, "right")):
    for front in (True, False):
        key = ("fore_" if front else "hind_") + suffix
        x = side * (4.25 if front else 3.10)
        y, z = (15.8, -6.55) if front else (14.4, 10.55)
        a = [x, y, z]
        b = [x, 8.6, -5.36] if front else [x, 8.9, 7.93]
        c = [x, 1.54, -6.65] if front else [x, 4.15, 11.54]
        paw = c if front else [x, 1.50, 10.61]
        LIMBS[key] = (front, side, a, b, c)
        upper, lower, foot = key, key+"_lower", key+"_foot"
        bone(upper, a, "chest" if front else "pelvis")
        bone(lower, b, upper)
        bone(foot, c, lower)
        sinew(upper, "Upper limb", a, b, 2.52 if front else 2.83, 2.78, "hide", 1.21)
        sinew(upper, "Shoulder muscle" if front else "Haunch muscle", [x+side*.48, y+.35, z],
              [x+side*.41, b[1]+1.68, b[2]-.17], 1.57, 2.34, "pale", .65)
        part(lower, "Elbow" if front else "Stifle", [x, b[1], b[2]], [2.26, 1.85, 2.14], "bruise")
        sinew(lower, "Forearm" if front else "Hind shin", b, c, 1.77 if front else 1.59, 1.93, "sinew", 1.15)
        sinew(lower, "Raised tendon", [x+side*.57, b[1]-.24, b[2]-.12],
              [x+side*.37, c[1]+.42, c[2]], .74, .9, "hide" if side==1 else "wound")
        if not front:
            part(foot, "Hock joint", c, [1.68, 1.65, 1.87], "bruise")
            sinew(foot, "Hind pastern", c, paw, 1.39, 1.59, "hide", .92)
        pz = paw[2]
        part(foot, "Forepaw" if front else "Hindpaw", [x, .96, pz-.38],
             [2.76 if front else 2.29, 1.85, 2.44], "hide", [5, 0, 0])
        for digit in range(4 if front else 3):
            dx = (digit - (1.5 if front else 1)) * (.65 if front else .61)
            start = [x+dx*.84, .81, pz-1.14]
            knuckle = [x+dx*1.15, .69, pz-1.87-(.17 if front else .09)*(2-abs(dx))]
            tip = [x+dx*1.21, .24, knuckle[2]-(1.23 if front else .85)*(1-abs(dx)*.12)]
            sinew(foot, f"Digit {digit+1}", start, knuckle, .66, .77, "sinew")
            sinew(foot, f"Claw {digit+1}", knuckle, tip, .50 if front else .43, .51, "claw", .09)


# New cheek and muzzle details use spare atlas space after the body allocations.
sinew("head", "Asymmetric nasal rim", [-.61, 14.32, -15.70], [-.38, 13.28, -16.44],
      .57, .45, "worn_bone")
sinew("head", "Nasal tip", [.09, 13.98, -16.64], [.51, 13.26, -16.31], .54, .50, "worn_bone")
sinew("head", "Bare right maxilla", [1.39, 13.31, -14.12], [.62, 13.37, -16.16],
      .80, .57, "wound")
sinew("head", "Bare left maxilla", [-1.56, 13.44, -14.04], [-.77, 13.34, -16.14],
      .80, .59, "worn_bone")
sinew("head", "Torn jaw hinge", [-1.82, 14.06, -12.14], [-1.56, 12.08, -12.14], .46, .61, "scab")
sinew("head", "Split flank of muzzle", [1.66, 14.13, -14.10], [1.37, 13.26, -14.76], .51, .49, "scab")
sinew("head", "Raised crown fragment", [1.02, 16.88, -11.1], [1.27, 16.18, -12.73], .47, .57, "worn_bone")
sinew("head", "Crown fissure", [-.63, 16.75, -11.61], [-.82, 16.20, -13.09], .26, .23, "scab")
for side, height in ((-1, 1.48), (1, 1.56)):
    sinew("head", f"Canine tip {side}", [side*1.302, 13.15-height*.69, -15.75],
          [side*1.38, 13.15-height, -15.62], .19, .24, "tooth", .035)
sinew("jaw", "Shorn chin", [-.69, 11.95, -15.53], [.65, 11.85, -15.18], .56, .61, "worn_bone")
sinew("jaw", "Frayed left lower gum", [-1.26, 12.16, -13.38], [-.74, 12.04, -15.07], .40, .41, "wound")
sinew("jaw", "Exposed right tendon", [1.53, 12.58, -11.32], [1.14, 11.69, -14.50], .39, .47, "scab")


def clip(name, ticks, loop=False, hold=False):
    data = {"loop": "hold_on_last_frame" if hold else loop,
            "animation_length": ticks / 20, "bones": {}}
    clips[name] = data
    return data


def track(data, name, frames, channel="rotation"):
    assert name in bones
    # GeckoLib pitch is reflected relative to the sagittal plane used to author the poses.
    if name == "jaw" and channel == "rotation":
        assert all(JAW_REST <= JAW_REST - frame[0] <= JAW_MAX for _, frame in frames)
    pitch = (-1, 1, 1) if channel == "rotation" else (1, 1, 1)
    data["bones"].setdefault(name, {})[channel] = {
        str(t / 20): [round(value * sign, 3) for value, sign in zip(vector, pitch)] for t, vector in frames
    }


def pose(data, frames):
    for name, keys in frames.items():
        track(data, name, keys)


def gait(name, ticks, running):
    data = clip(name, ticks, True)
    sample = range(ticks + 1)
    sink = .77 if running else .39
    track(data, "root", [(0, [0, -sink, 0]), (ticks, [0, -sink, 0])], "position")
    for key, (front, side, a, b, c) in LIMBS.items():
        # Solve the two fixed-length segments against a stance/swing foot trajectory.
        length_a, length_b = math.dist(a, b), math.dist(b, c)
        angle_a = math.atan2(b[2]-a[2], b[1]-a[1])
        angle_b = math.atan2(c[2]-b[2], c[1]-b[1])
        upper, lower, foot = [], [], []
        offset = ((0 if front else .48) + (0 if side < 0 else .16)) if running else (
            (0 if front else .75) + (0 if side < 0 else .50))
        stance = .49 if running else .67
        stride = (6.4 if front else 7.35) if running else (4.5 if front else 4.8)
        for t in sample:
            phase = (t / ticks + offset) % 1
            if phase < stance:
                z = stride * (phase / stance - .5)
                y = 0
                curl = 0
            else:
                airborne = (phase - stance) / (1-stance)
                z = stride * .5 * math.cos(math.pi * airborne)
                y = (2.65 if running else 1.40) * math.sin(math.pi * airborne)
                curl = (16 if running else 8)*math.sin(2*math.pi*airborne)
            dy, dz = c[1]+y+sink-a[1], c[2]+z-a[2]
            distance = math.hypot(dy, dz)
            assert abs(length_a-length_b) < distance < length_a+length_b, (name, key, t)
            base = math.atan2(dz, dy)
            bend = math.acos((distance**2+length_a**2-length_b**2)/(2*distance*length_a))
            pitch = base - bend if front else base + bend
            elbow = math.atan2(distance*math.sin(base)-length_a*math.sin(pitch),
                               distance*math.cos(base)-length_a*math.cos(pitch))
            a_delta = math.remainder(math.degrees(pitch-angle_a), 360)
            b_delta = math.remainder(math.degrees(elbow-angle_b), 360)
            upper.append((t, [a_delta, 0, 0]))
            lower.append((t, [b_delta-a_delta, 0, 0]))
            foot.append((t, [curl-b_delta, 0, 0]))
        pose(data, {key: upper, key+"_lower": lower, key+"_foot": foot})
    for joint, magnitude, offset in (("chest", 1.25 if running else .70, 0),
                                      ("pelvis", 1.65 if running else .9, 1.1),
                                      ("neck", 2.8 if running else 1.12, 2.9),
                                      ("head", 1.2, .7)):
        pose(data, {joint: [(t, [(6 if running and joint == "neck" else 0)
                                  + magnitude*math.sin(2*math.pi*t/ticks+offset),
                                  magnitude*.30*math.sin(2*math.pi*t/ticks),
                                  magnitude*.23*math.cos(2*math.pi*t/ticks)])
                             for t in range(0, ticks+1, 2)]})
    pose(data, {"jaw": [(0, [-2, 0, 0]), (ticks//2, [-6 if running else -3, 0, 0]), (ticks, [-2, 0, 0])]})


idle = clip("idle", 88, True)
pose(idle, {
    "chest": [(0,[0,0,0]), (18,[1,0,-.78]), (35,[-1,0,.5]), (60,[.75,.5,1]), (76,[-.5,0,-.4]), (88,[0,0,0])],
    "pelvis": [(0,[0,0,0]), (22,[.6,0,-.6]), (52,[-.7,-.3,.6]), (73,[.6,.4,.9]), (88,[0,0,0])],
    "neck": [(0,[0,0,0]), (11,[1,0,0]), (26,[-3,3,1]), (34,[-2,4,1]), (53,[2,0,-1]), (71,[-1,-3,-1]), (88,[0,0,0])],
    "head": [(0,[0,0,0]), (17,[-1,1,0]), (32,[1.8,-2,0]), (53,[-1,0,.6]), (72,[.7,2,.4]), (88,[0,0,0])],
    "jaw": [(0,[0,0,0]), (17,[-4,0,0]), (34,[-1,0,0]), (54,[-3.5,0,0]), (61,[-6,0,0]), (76,[0,0,0]), (88,[0,0,0])],
})
gait("walk", 24, False)
gait("run", 14, True)


def keyed(data, times, tracks):
    pose(data, {joint: list(zip(times, values)) for joint, values in tracks.items()})


zero = [0, 0, 0]
for name, side, swing, brace in (("attack", 1, "fore_right", "fore_left"),
                                  ("attack_follow", -1, "fore_left", "fore_right")):
    data = clip(name, 13)
    keyed(data, [0, 4, 7, 9, 13], {
        "chest": [zero, [-7,-side*9,side*6], [9,side*16,-side*7], [4,side*8,-side*4], zero],
        "pelvis": [zero, [4,side*5,-side*3], [-5,-side*7,side*4], [-2,-side*4,side*2], zero],
        "neck": [zero, [-9,-side*11,0], [11,side*3,side*6], [3,side*4,0], zero],
        "jaw": [zero, [-11,0,0], [-15,0,0], [-13,0,0], zero],
        swing: [zero, [38,-side*13,side*12], [49,side*22,-side*11], [1,side*28,-side*8], zero],
        swing+"_lower": [zero, [-46,0,0], [5,0,0], [8,0,0], zero],
        swing+"_foot": [zero, [26,0,0], [-28,side*10,0], [19,0,0], zero],
        brace: [zero, [-6,0,-side*5], [-10,0,side*6], [-5,0,side*3], zero],
    })

for name, thrust, end in (("leap", 4, 17), ("grave_leap", 14, 28)):
    data = clip(name, end)
    times = [0, thrust-1, thrust+2, thrust+5, end-3, end]
    keyed(data, times, {
        "chest": [zero, [16,0,0], [-15,0,0], [-10,0,0], [14,0,0], zero],
        "pelvis": [zero, [-11,0,0], [12,0,0], [7,0,0], [-12,0,0], zero],
        "neck": [zero, [-14,0,0], [-5,0,0], [5,0,0], [-10,0,0], zero],
        "jaw": [zero, [-10,0,0], [-15,0,0], [-17,0,0], [-17,0,0], zero],
    })
    track(data, "root", list(zip(times, [zero,[0,-2,0],zero,zero,[0,-.8,0],zero])), "position")
    for limb, (front, side, *_points) in LIMBS.items():
        keyed(data, times, {
            limb: [zero, [-16 if front else 25,0,0], [49 if front else -27,0,side*5],
                   [61 if front else -45,0,side*6], [15 if front else 14,0,0], zero],
            limb+"_lower": [zero, [16 if front else -31,0,0], [2 if front else 45,0,0],
                            [-2 if front else 42,0,0], [-16 if front else -24,0,0], zero],
            limb+"_foot": [zero, [-12 if front else 22,0,0], [-25 if front else 10,0,0],
                           [-37 if front else 4,0,0], [-5,0,0], zero],
        })

hurt = clip("hurt", 8)
keyed(hurt, [0, 2, 5, 8], {"chest": [zero, [-7,6,7], [2,-2,-3],zero],
                          "head": [zero, [-8,7,-9], [4,-4,2],zero],
                          "jaw": [zero, [-11,0,0], [-3,0,0],zero]})
death = clip("death", 20, hold=True)
keyed(death, [0, 8, 20], {"root": [zero, [1,2,23], [2,4,77]],
                          "neck": [zero, [12,0,-7], [4,5,-15]],
                          "jaw": [zero, [-14,0,0], [-6,0,0]]})
track(death, "root", [(0,zero), (8,[0,1.35,0]), (20,[0,1.45,0])], "position")

def uid(key):
    return str(uuid5(NAMESPACE_URL, "witchersbestiary:ghoul/" + key))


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
    title = "animation.ghoul." + name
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
      "name": "Ghoul Reforged", "model_identifier": "ghoul", "visible_box": [4, 4, 1],
      "resolution": {"width": SIZE, "height": SIZE}, "elements": elements, "outliner": [groups["root"]],
      "textures": [{"id": "0", "uuid": uid("texture"), "name": "ghoul.png", "mode": "bitmap",
                    "width": SIZE, "height": SIZE, "uv_width": SIZE, "uv_height": SIZE,
                    "source": "data:image/png;base64," + base64.b64encode(atlas).decode("ascii")}],
      "animations": bb_animations}
geometry = {"format_version": "1.12.0", "minecraft:geometry": [{
    "description": {"identifier": "geometry.ghoul", "texture_width": SIZE, "texture_height": SIZE,
                    "visible_bounds_width": 4, "visible_bounds_height": 4, "visible_bounds_offset": [0, 1, 0]},
    "bones": [{k: v for k, v in data.items() if v != []} for data in bones.values()]}]}


def encoded(document):
    formatted = json.dumps(document, indent=2)
    vector = r"\[\s*(-?\d+(?:\.\d+)?(?:,\s*-?\d+(?:\.\d+)?)*)\s*\]"
    return (re.sub(vector, lambda match: "[" + " ".join(match[1].split()) + "]", formatted) + "\n").encode()


outputs = {
    ASSETS / "geo/ghoul.geo.json": encoded(geometry),
    ASSETS / "animations/ghoul.animation.json": encoded({"format_version": "1.8.0", "animations": animations}),
    ASSETS / "textures/entity/ghoul.png": atlas,
    ART / "ghoul.bbmodel": encoded(bb),
}
for path, payload in outputs.items():
    if "--check" in sys.argv:
        assert path.read_bytes() == payload, path
    else:
        path.parent.mkdir(parents=True, exist_ok=True)
        path.write_bytes(payload)
print(f"{len(elements)} cubes, {len(bones)} bones, {len(clips)} clips, {SIZE}x{SIZE} atlas")
