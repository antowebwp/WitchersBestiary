"""Build the Foglet rig, hand-directed pixel atlas, keyframes and editable project."""
import base64
import io
import json
import math
from pathlib import Path
import random
import re
from uuid import NAMESPACE_URL, uuid5

from PIL import Image

ROOT = Path(__file__).resolve().parents[1]
ASSETS = ROOT / "src/main/resources/assets/witchersbestiary"
SIZE = 128
FACES = ("north", "south", "east", "west", "up", "down")
PALETTE = {
    "skin": (100, 97, 105), "pale": (133, 125, 126), "bruise": (80, 65, 78),
    "rib": (116, 105, 102), "spine": (108, 108, 121), "moss": (63, 69, 40),
    "reed": (85, 87, 49), "root": (49, 51, 32), "socket": (47, 36, 51),
    "throat": (27, 18, 26), "gum": (84, 48, 56), "teeth": (150, 133, 113),
    "claw": (58, 37, 49), "eye": (224, 205, 248),
}
BONES = {}
CUBES = []
CLIPS = {}
ZERO = (0, 0, 0)


def bone(name, pivot, parent=None):
    assert parent is None or parent in BONES
    BONES[name] = {"name": name, "pivot": pivot}
    if parent:
        BONES[name]["parent"] = parent


def cube(group, label, center, size, material, rotation=None, **faces):
    assert group in BONES and min(size) > 0
    shape = {"origin": [round(c - s / 2, 3) for c, s in zip(center, size)],
             "size": size, "uv": {}}
    if rotation:
        shape.update(pivot=center, rotation=rotation)
    CUBES.append((group, label, shape, material, faces))


def limb(group, label, start, end, width, depth, material, overlap=.65):
    dx, dy, dz = (b - a for a, b in zip(start, end))
    if dy < 0:
        dx, dy, dz = -dx, -dy, -dz
    center = tuple(round((a + b) / 2, 3) for a, b in zip(start, end))
    rotation = (round(-math.degrees(math.atan2(dz, math.hypot(dx, dy))), 3),
                0, round(math.degrees(math.atan2(dx, dy)), 3))
    cube(group, label, center, (width, round(math.dist(start, end) + overlap, 3), depth),
         material, rotation)


def build_rig():
    bone("root", ZERO)
    bone("pelvis", (0, 16, 2), "root")
    bone("chest", (0, 19, 1.4), "pelvis")
    bone("neck", (0, 28, -.9), "chest")
    bone("head", (0, 29, -4.6), "neck")
    bone("jaw", (0, 26.9, -3.7), "head")
    cube("pelvis", "Iliac girdle", (0, 16.3, 2), (6.6, 4.7, 4.7), "bruise", (13, 0, 0))
    limb("chest", "Bent spine", (0, 18, 2.1), (0, 29.8, -.15), 5.6, 5, "skin", 1.2)
    cube("chest", "Scapular ridge", (0, 27.4, .6), (9.4, 4.6, 5.45), "skin", (17, 0, -4))
    limb("chest", "Sternal keel", (0, 20, -.4), (0, 28, -3.1), 1.65, 1.5, "bruise")
    limb("neck", "Forward neck", (0, 28.2, .25), (0, 29.9, -4.7), 3.9, 3.5, "skin", 1)
    for index, (y, z) in enumerate(((21, 5), (23.3, 4.6), (25.6, 4.2),
                                     (27.9, 4.0), (30.1, 3.0), (31, 1))):
        cube("chest", f"Exposed vertebra {index + 1}", (.16 * (-1)**index, y, z),
             (1.15, 1.3 + index*.10, 1.9), "spine", (-24, 0, 13*(-1)**index))
    cube("head", "Cranium", (0, 30, -5.65), (6.8, 5.7, 5.35), "skin",
         north="pale", south="moss", up="moss")
    cube("head", "Open throat", (0, 26.4, -5.85), (3.6, 2, 2.4), "throat")
    cube("head", "Nasal ridge", (.13, 28.8, -8.34), (.92, 1.9, .85), "pale", (-14, 0, -6))
    cube("jaw", "Lower mandible", (.06, 24.95, -6.55), (3.65, 1.05, 3.45), "bruise",
         up="gum", north="pale")
    for side, sign in (("left", 1), ("right", -1)):
        socket_y = 29.48 + .17 * sign
        cube("head", f"{side} orbital hollow", (sign*1.77, socket_y, -8.28),
             (2.47, 1.45, .4), "socket")
        cube("head", f"{side} pale eye", (sign*1.68, socket_y + .08, -8.53),
             (1.26, .88, .24), "eye")
        cube("head", f"{side} brow", (sign*1.8, socket_y+.83, -8.47),
             (2.65, .95, .79), "skin", (0, 0, sign*12), north="pale")
        limb("head", f"{side} cheekbone", (sign*2.61, 30, -7.03),
             (sign*2.13, 26.72, -7.9), 1.27, 1.17, "pale")
        limb("jaw", f"{side} mandibular hinge", (sign*1.38, 27.25, -4.29),
             (sign*1.38, 25.05, -7.31), .81, .94, "gum")
        for i in range(3):
            cube("head", f"{side} upper fang {i+1}", (sign*(.5+i*.62), 27.02-i*.09, -7.86+i*.25),
                 (.38, .84+i*.12, .46), "teeth", (10, 0, sign*6))
            cube("jaw", f"{side} lower tooth {i+1}", (sign*(.45+i*.58), 25.85-i*.08, -7.78+i*.31),
                 (.32, .66+i*.10, .4), "teeth", (-8, 0, -sign*9))

        shoulder = (sign*4.2, 27.8 - .38*sign, .15)
        elbow = (sign*7.1, 18.35 - .3*sign, 1.4)
        wrist = (sign*7.95, 9.2 + .38*sign, -2.47)
        hip = (sign*2.15, 16.4, 2.15)
        knee = (sign*3.15, 8.45, -2.05 + .29*sign)
        ankle = (sign*3.41, 2.04, .75 - .3*sign)
        for joint, pivot, parent in (
            ("arm", shoulder, "chest"), ("elbow", elbow, "arm"), ("hand", wrist, "elbow"),
            ("thigh", hip, "root"), ("shin", knee, "thigh"), ("foot", ankle, "shin"),
        ):
            bone(f"{joint}_{side}", pivot, parent if parent in ("chest", "root") else f"{parent}_{side}")
        arm, forearm, hand, thigh, shin, foot = (f"{joint}_{side}" for joint in
                                                ("arm", "elbow", "hand", "thigh", "shin", "foot"))
        cube(arm, "Knotted deltoid", shoulder, (3.1, 3.75, 3.55), "spine", (14, 0, sign*24))
        limb(arm, "Long upper arm", shoulder, elbow, 2.46, 2.72, "skin", 1.6)
        cube(forearm, "Elbow cap", elbow, (2.53, 2.38, 2.4), "bruise", (-17, 0, sign*14))
        limb(forearm, "Sinewed forearm", elbow, wrist, 2.21, 2.24, "pale", 1.05)
        limb(forearm, "Raised ulna", (elbow[0]+sign*.64, elbow[1]-.5, elbow[2]+.78),
             (wrist[0]+sign*.68, wrist[1]+2.0, wrist[2]+.76), .81, .84, "spine")
        limb(hand, "Palm", wrist, (wrist[0]+sign*.22, wrist[1]-2.2, wrist[2]-.68), 2.25, 1.65, "bruise")
        for i in range(3):
            x = wrist[0] + sign*(-.55+i*.7)
            base = (x, wrist[1]-1.8, wrist[2]-.55)
            joint = (x+sign*(i-.9)*.34, wrist[1]-3.65-.39*(i==1), wrist[2]-1.12)
            tip = (joint[0]-sign*.18, joint[1]-1.65, joint[2]-1.02)
            limb(hand, f"Finger {i+1}", base, joint, .69, .77, "gum", .32)
            limb(hand, f"Hooked claw {i+1}", joint, tip, .56, .66, "claw", .4)
        limb(hand, "Opposable hook", (wrist[0]-sign*.94, wrist[1]-.92, wrist[2]-.37),
             (wrist[0]-sign*1.52, wrist[1]-2.87, wrist[2]-1.69), .69, .73, "claw")
        limb(thigh, "Bowed thigh", hip, knee, 3.05, 3.1, "skin", 1.25)
        cube(shin, "Patella", (knee[0], knee[1]-.12, knee[2]-.56), (2.48, 2.52, 2.25), "spine")
        limb(shin, "Bent tibia", knee, ankle, 2.28, 2.45, "skin", 1.15)
        cube(foot, "Weight-bearing foot", (ankle[0], 1.12, ankle[2]-1.25), (2.75, 2.24, 4.04), "bruise")
        for i in range(3):
            cube(foot, f"Splayed toe {i+1}", (ankle[0] + (i-1)*.86, .6, ankle[2]-3.36-.34*(i==1)),
                 (.8, 1.2, 1.77), "claw", (0, (i-1)*12, 0))
        for i in range(3):
            x = sign*(.76+i*.85)
            limb("pelvis", f"{side} hanging peat root {i+1}", (x, 17.9, -.1),
                 (x+sign*.2, 12.3+i*.68 + .48*sign, -.9+i*.45), .82, .83,
                 ("moss", "root", "reed")[i])
        for i in range(3):
            y = 21.4+i*1.62
            limb("chest", f"{side} rib {i+1}", (sign*.64, y, -1.7-i*.36),
                 (sign*(2.4+i*.36), y+.9, -.77-i*.36), .75, .9, "rib")

    for i, (x, y, z, drop) in enumerate((
        (-3.07, 32.1, -7.45, 7.9), (-2.46, 32.9, -8.18, 5.1), (-1.35, 33.05, -8.39, 2.25),
        (-.36, 33, -8.49, 1.8), (.66, 33.18, -8.39, 2.73), (1.64, 32.97, -8.1, 1.85),
        (2.65, 32.4, -8.02, 4.4), (3.25, 31.7, -6.89, 5.61), (2.65, 32.7, -3.5, 6.6),
        (-2.81, 31.8, -3.64, 8.4),
    )):
        limb("head", f"Moss veil {i+1}", (x, y, z), (x+(i%3-1)*.34, y-drop, z-.34),
             .81+(i%2)*.2, .79, ("moss", "root", "reed")[i%3], .17)
    for i, (x, y, z) in enumerate(((-4.6, 28.5, 2.2), (-3.4, 29.2, 2.6),
                                    (3.15, 28.4, 2.1), (3.8, 27.3, 2.85),
                                    (-2.1, 25.5, 3.4), (1.8, 23.6, 3.7))):
        limb("chest", f"Scapular drape {i+1}", (x, y, z),
             (x+(i%2-.5)*.93, y-3.7-(i%3)*1.23, z+.8), 1.12, 1.3,
             ("moss", "root", "reed")[i%3], .3)


def atlas():
    faces = []
    for _, _, shape, material, overrides in CUBES:
        w, h, d = shape["size"]
        for face, (width, height), shade in zip(FACES, ((w,h),(w,h),(d,h),(d,h),(w,d),(w,d)),
                                               (3, -8, -3, -5, 12, -15)):
            faces.append((math.ceil(height), math.ceil(width), shape, face,
                          overrides.get(face, material), shade))
    texture = Image.new("RGBA", (SIZE, SIZE))
    glow = Image.new("RGBA", (SIZE, SIZE))
    rng = random.Random(417)
    u = v = 1
    row = 0
    for height, width, shape, face, material, shade in sorted(faces, key=lambda f: (-f[0], -f[1])):
        if u + width >= SIZE:
            u, v, row = 1, v+row+2, 0
        assert v + height < SIZE
        shape["uv"][face] = {"uv": [u, v], "uv_size": [width, height]}
        patches = [[rng.randrange(-17, 18) for _ in range((width+height//3)//2+2)] for _ in range(height//3+1)]
        for y in range(height):
            for x in range(width):
                stain = patches[y//3][(x+y//3)//2]
                value = shade + stain + rng.randrange(-6, 7)
                tint = (0, 0, 0)
                if material in {"moss", "root", "reed"}:
                    value += (9 if x % 3 == 0 else -4) - 13*y/height
                elif material in {"skin", "pale", "spine", "rib"}:
                    tint = (7, -7, -3) if stain < -9 else (-5, 2, -8) if stain < -4 else tint
                    value -= 8*y/height
                elif material in {"throat", "socket", "eye"}:
                    value = shade//2 + rng.randrange(-3, 4)
                base = PALETTE[material]
                pixel = tuple(round(min(255, max(0, b + t + value))) for b, t in zip(base, tint)) + (255,)
                texture.putpixel((u+x, v+y), pixel)
                if material == "eye" and face == "north":
                    glow.putpixel((u+x, v+y), pixel)
        u += width + 2
        row = max(row, height)
    return texture, glow


def clip(name, ticks, loop=False):
    data = {"loop": loop, "animation_length": ticks / 20, "bones": {}}
    CLIPS[f"animation.foglet.{name}"] = data
    return data


def track(data, name, times, values, channel="rotation"):
    assert name in BONES and len(times) == len(values) and len(set(times)) == len(times)
    assert 0 <= times[0] < times[-1] <= data["animation_length"] * 20 + 1e-7
    if data["loop"] is True:
        assert all(abs(a-b) < 1e-6 for a,b in zip(values[0], values[-1]))
    sign = (-1, 1, 1) if channel == "rotation" else (1, 1, 1)
    data["bones"].setdefault(name, {})[channel] = {
        f"{tick / 20:.4g}": [round(v*s, 3) for v, s in zip(value, sign)]
        for tick, value in zip(times, values)
    }


def pose(data, times, **tracks):
    for name, values in tracks.items():
        track(data, name, times, values)


def animate():
    idle = clip("idle", 103, True)
    t = (0, 20, 44, 57, 73, 103)
    pose(idle, t, chest=[ZERO, (-2,1,-1), (1,-1,1.5), (-3,-1,.2), (-.5,1,0), ZERO],
         neck=[ZERO, (1,1,.5), (0,-2,-1), (3,4,2), (1,1,-1), ZERO],
         head=[ZERO, (1,3,2), (-1,-3,-1), (4,-8,4), (0,-1,2), ZERO],
         jaw=[ZERO, (-3,0,0), (1,0,0), (-8,0,0), (-2,0,0), ZERO],
         hand_left=[ZERO, (1,2,0), (-5,-1,2), (6,6,7), (3,1,0), ZERO],
         hand_right=[ZERO, (-3,1,-4), (-7,0,-2), (3,-3,-6), (1,0,0), ZERO])
    track(idle, "chest", t, [(1,1,1), (1.045,1.015,1.055), (1,.995,.98),
                              (1.018,1.01,1.03), (1.028,1.007,1.014), (1,1,1)], "scale")

    for name, duration, power in (("walk", 24, 1), ("run", 14, 1.59)):
        running = name == "run"
        walk = clip(name, duration, True)
        times = [duration*i/8 for i in range(9)]
        phases = [i*math.pi/4 for i in range(9)]
        swings = [math.sin(p) for p in phases]
        dip = [math.cos(2*p) for p in phases]
        track(walk, "root", times, [(0,(-.82 if running else -.18)+(.5 if running else .24)*d,0)
                                    for d in dip], "position")
        track(walk, "pelvis", times, [(1 if running else 0,4*s,-2*s) for s in swings])
        track(walk, "chest", times, [((-12 if running else -2)-2*d,-6*s,3*s) for s,d in zip(swings,dip)])
        track(walk, "neck", times, [((7 if running else 1)+2*d,3*s,-s) for s,d in zip(swings,dip)])
        track(walk, "jaw", times, [((-4 if running else -1)+d,0,0) for d in dip])
        for side, sign in (("left", 1), ("right", -1)):
            stride = [s*sign for s in swings]
            lift = [max(0, math.cos(p)*sign) for p in phases]
            for part, points in {
                "thigh": [(23*power*s,0,sign) for s in stride],
                "shin": [(-power*(5+25*l),0,0) for l in lift],
                "foot": [(power*(8*l-6*s),0,-sign) for s,l in zip(stride,lift)],
                "arm": [(-15*power*s,3*s,-sign*(3+2*l)) for s,l in zip(stride,lift)],
                "elbow": [(8+power*13*l,0,sign*2) for l in lift],
                "hand": [(6*power*s,0,-sign*2) for s in stride],
            }.items():
                track(walk, f"{part}_{side}", times, points)

    # ResponsiveMeleeGoal opens its contact window at tick 6 and clears at tick 14.
    for name, side, sign in (("attack", "right", -1), ("attack_rake", "left", 1)):
        rake = sign == 1
        other = "right" if rake else "left"
        action = clip(name, 14)
        t = (0, 3, 5, 6, 8, 11, 14)
        pose(action, t,
             chest=[ZERO,(3,sign*12,-sign*4),(6,sign*16,-sign*5),
                    (-11,-sign*9,sign*5),(-12,-sign*14,sign*6),(-4,-sign*5,sign*3),ZERO],
             neck=[ZERO,(-2,-sign*6,0),(-5,-sign*8,0),(7,sign*4,0),(8,sign*5,0),(3,0,0),ZERO],
             jaw=[ZERO,(-4,0,0),(-8,0,0),(-13,0,0),(-9,0,0),(-2,0,0),ZERO])
        track(action, "chest", t, [ZERO,(0,-.16,.2),(0,-.3,.65),(0,-.68,-1.25),
                                   (0,-.72,-1.0),(0,-.22,-.36),ZERO], "position")
        track(action, f"arm_{side}", t,
              [ZERO,((-16 if rake else 21),sign*11,-sign*21),
               ((-22 if rake else 44),sign*18,-sign*31),
               ((68 if rake else 84),-sign*8,-sign*15),
               ((49 if rake else 56),-sign*18,-sign*12),(22,-sign*5,-sign*5),ZERO])
        track(action, f"elbow_{side}", t,
              [ZERO,(28,0,-sign*6),(47,sign*8,0),(11,0,0),(17,-sign*5,0),(12,0,0),ZERO])
        track(action, f"hand_{side}", t,
              [ZERO,(9,0,0),(17,sign*12,0),(-10,-sign*5,-sign*12),(-13,-sign*12,0),(-4,0,0),ZERO])
        track(action, f"arm_{other}", t,
              [ZERO,(8,0,sign*8),(12,-sign*6,sign*12),(-13,0,sign*12),(-16,0,sign*9),(-4,0,sign*5),ZERO])

    hurt = clip("hurt", 9)
    pose(hurt, (0,2,4,9), chest=[ZERO,(13,-8,9),(5,4,-2),ZERO],
         neck=[ZERO,(-9,4,-4),(6,2,3),ZERO], jaw=[ZERO,(-11,0,0),(-5,0,0),ZERO],
         arm_left=[ZERO,(-20,0,-11),(-8,0,-7),ZERO], arm_right=[ZERO,(-14,0,9),(-4,0,4),ZERO])

    death = clip("death", 18, "hold_on_last_frame")
    t = (0, 3, 7, 12, 16, 18)
    pose(death,t,root=[ZERO,(5,0,-3),(-9,2,-12),(-16,6,-60),(-12,10,-84),(-12,10,-84)],
         chest=[ZERO,(8,-4,3),(-20,7,-2),(-19,9,-6),(-12,8,-4),(-12,8,-4)],
         head=[ZERO,(-7,-4,2),(8,13,4),(10,20,5),(11,19,7),(11,19,7)],
         jaw=[ZERO,(-10,0,0),(-14,0,0),(-3,0,0),(-2,0,0),(-2,0,0)],
         thigh_left=[ZERO,(13,0,-2),(32,0,3),(47,6,11),(30,11,9),(30,11,9)],
         thigh_right=[ZERO,(10,0,1),(26,4,-3),(32,10,-8),(23,14,-13),(23,14,-13)],
         shin_left=[ZERO,(-14,0,0),(-43,0,-4),(-82,0,-8),(-66,3,-8),(-66,3,-8)],
         shin_right=[ZERO,(-11,0,0),(-36,0,3),(-61,2,6),(-41,2,12),(-41,2,12)],
         arm_left=[ZERO,(15,0,-5),(50,-7,-16),(49,-8,-8),(16,-10,8),(16,-10,8)],
         arm_right=[ZERO,(10,0,7),(72,7,8),(59,4,-35),(40,3,-32),(40,3,-32)],
         elbow_left=[ZERO,(6,0,0),(20,0,0),(36,0,0),(26,0,-8),(26,0,-8)],
         elbow_right=[ZERO,(12,0,0),(17,0,0),(12,0,0),(6,0,2),(6,0,2)])
    # Keep the feet, bracing palm and cheek at floor level through the roll.
    track(death, "root", (0,3,7,9,10,11,12,13,14,15,16,18),
          [ZERO,(0,-.8,0),(1.1,-.65,-.33),(2.06,1.0,-1),
           (2.54,3.7,-1.33),(3.02,6.65,-1.67),(3.5,8.2,-2),
           (4.125,8.2,-2.4),(4.75,8,-2.8),(5.375,7.65,-3.2),
           (6,7.2,-3.6),(6,7.2,-3.6)], "position")

    for name, times, amounts in (("vanish", (0,2,4,6), (0,.24,.76,1)),
                                 ("appear", (0,4,8,12), (1,.62,-.15,0)),
                                 ("summon_illusions", (0,4,7,12), (0,-.5,-.72,0))):
        phase = clip(name, times[-1])
        for group, r in {"chest":(-31,-9,4), "neck":(17,7,0), "head":(-9,12,-4),
                         "jaw":(13,0,0),"arm_left":(-30,4,-9),"arm_right":(-32,-7,12),
                         "thigh_left":(19,0,0),"thigh_right":(19,0,0),
                         "shin_left":(-30,0,0),"shin_right":(-30,0,0)}.items():
            track(phase, group, times, [tuple(v*a for v in r) for a in amounts])
        track(phase, "root", times, [(0,-3.7*a,0) for a in amounts], "position")


def output():
    texture, glow = atlas()
    def uid(key):
        return str(uuid5(NAMESPACE_URL, f"witchersbestiary:foglet/{key}"))

    def png(image):
        stream = io.BytesIO()
        image.save(stream, format="PNG", optimize=True)
        return stream.getvalue()

    groups, elements = {}, []
    for key, data in BONES.items():
        x, y, z = data["pivot"]
        group = groups[key] = {"name": key, "uuid": uid(key), "origin": [-x,y,z], "children": []}
        if "parent" in data:
            groups[data["parent"]]["children"].append(group)
    for group, label, shape, _, _ in CUBES:
        BONES[group].setdefault("cubes", []).append(shape)
        x, y, z = shape["origin"]
        w, h, d = shape["size"]
        px, py, pz = shape.get("pivot", BONES[group]["pivot"])
        rx, ry, rz = shape.get("rotation", ZERO)
        element = {"name": label, "type": "cube", "uuid": uid(f"cube/{len(elements)}"),
                   "from": [-x-w,y,z], "to": [-x,y+h,z+d], "origin": [-px,py,pz],
                   "rotation": [-rx,-ry,rz], "box_uv": False, "autouv": 0, "faces": {}}
        for face, mapping in shape["uv"].items():
            u, v = mapping["uv"]
            du, dv = mapping["uv_size"]
            bounds = [u,v,u+du,v+dv]
            if face in {"up", "down"}:
                bounds = [u+du,v+dv,u,v]
            element["faces"][face] = {"uv": bounds, "texture": 0}
        groups[group]["children"].append(element["uuid"])
        elements.append(element)

    animations = []
    for name, data in CLIPS.items():
        animators = {}
        for key, channels in data["bones"].items():
            frames = []
            for channel, points in channels.items():
                for time, (x,y,z) in points.items():
                    coordinates = (-x,-y,z) if channel == "rotation" else (-x,y,z) if channel == "position" else (x,y,z)
                    frames.append({"channel": channel, "data_points": [dict(zip("xyz", coordinates))],
                                   "time": float(time), "interpolation": "linear",
                                   "uuid": uid(f"{name}/{key}/{channel}/{time}")})
            animators[uid(key)] = {"name": key, "type": "bone", "keyframes": frames}
        loop = data["loop"]
        animations.append({"name": name, "uuid": uid(name), "length": data["animation_length"],
                           "loop": "hold" if loop == "hold_on_last_frame" else "loop" if loop else "once",
                           "snapping": 20, "animators": animators})

    atlas_png = png(texture)
    model = {"meta": {"format_version": "4.10", "model_format": "bedrock", "box_uv": False},
             "name": "Foglet", "model_identifier": "foglet", "visible_box": [4,4,1.1],
             "resolution": {"width": SIZE, "height": SIZE}, "elements": elements,
             "outliner": [groups["root"]], "animations": animations,
             "textures": [{"id": "0", "uuid": uid("texture"), "name": "foglet.png", "mode": "bitmap",
                           "width": SIZE, "height": SIZE, "uv_width": SIZE, "uv_height": SIZE,
                           "source": "data:image/png;base64," + base64.b64encode(atlas_png).decode()}]}
    geometry = {"format_version": "1.12.0", "minecraft:geometry": [{
        "description": {"identifier": "geometry.foglet", "texture_width": SIZE, "texture_height": SIZE,
                        "visible_bounds_width": 4, "visible_bounds_height": 4,
                        "visible_bounds_offset": [0, 1.1, 0]},
        "bones": list(BONES.values())}]}
    files = {
        ASSETS/"geo/foglet.geo.json": geometry,
        ASSETS/"textures/entity/foglet.png": atlas_png,
        ASSETS/"textures/entity/foglet_glowmask.png": png(glow),
        ASSETS/"animations/foglet.animation.json": {"format_version": "1.8.0", "animations": CLIPS},
        ROOT/"art_source/foglet/foglet.bbmodel": model,
    }
    for path, data in files.items():
        path.parent.mkdir(parents=True, exist_ok=True)
        if isinstance(data, bytes):
            payload = data
        else:
            formatted = json.dumps(data, indent=2)
            vector = r"\[\s*(-?\d+(?:\.\d+)?(?:,\s*-?\d+(?:\.\d+)?)*)\s*\]"
            payload = (re.sub(vector, lambda m: "[" + " ".join(m[1].split()) + "]", formatted) + "\n").encode()
        path.write_bytes(payload)
    print(f"{len(elements)} cubes, {len(BONES)} bones, {len(CLIPS)} clips, {SIZE}x{SIZE} atlas")


if __name__ == "__main__":
    build_rig()
    animate()
    output()
