"""Generate the original Nekker rig, pixel atlas, motion and editable Blockbench project."""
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
ART = ROOT / "art_source/nekker"
SIZE = 256
FACES = ("north", "south", "east", "west", "up", "down")
PALETTE = {
    "hide": (112, 91, 77), "pale": (147, 118, 102), "back": (83, 70, 62),
    "rib": (133, 113, 86), "bruise": (79, 56, 65), "sinew": (91, 70, 56),
    "wound": (98, 53, 53), "mouth": (63, 35, 39), "throat": (21, 15, 20),
    "tongue": (100, 52, 54), "tooth": (174, 149, 103), "claw": (55, 44, 41),
    "eye": (208, 163, 76), "pupil": (31, 17, 13), "bone": (181, 166, 135),
    "horn": (120, 97, 65), "binding": (70, 49, 39), "rag": (69, 64, 42),
}
texture = Image.new("RGBA", (SIZE, SIZE))
rng = random.Random(237)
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


def bone(name, pivot, parent=None):
    bones[name] = {"name": name, "pivot": pivot, "cubes": []}
    if parent:
        assert parent in bones
        bones[name]["parent"] = parent


def part(group, label, center, size, material, rotation=None, faces=None, *, uv_size=None):
    # Refits keep the allocated texture cells so the body needs no repack or repaint.
    x, y, z = uv_size or size
    dimensions = ((x, y), (x, y), (z, y), (z, y), (x, z), (x, z))
    uv = {face: paint(*dims, (faces or {}).get(face, material), shade)
          for face, dims, shade in zip(FACES, dimensions, (2, -5, -6, -3, 11, -12))}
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
bone("pelvis", [0, 10.6, .45], "root")
part("pelvis", "Ilium", [0, 10.57, .49], [5.2, 2.5, 3.22], "hide", [-10, 0, 0])
sinew("pelvis", "Drawn flank", [.13, 10.66, .98], [0, 13.88, -.24], 3.53, 2.58, "back")
part("pelvis", "Rotted cloth", [-.2, 9.47, -1.12], [2.53, 2.93, .64], "rag", [12, 3, -9])
part("pelvis", "Frayed side rag", [1.35, 9.41, -.51], [.73, 2.22, .58], "rag", [-10, 22, -9])
bone("spine", [0, 12.45, .02], "pelvis")
sinew("spine", "Narrow breast", [0, 12.24, -.14], [0, 17.91, -1.66], 5.12, 3.57, "hide")
sinew("spine", "Humped backbone", [0, 12.77, 1.31], [0, 18.88, -.29], 2.55, 2.11, "back")
bone("ribs", [0, 14.82, -1.30], "spine")
sinew("ribs", "Sternum", [0, 13.47, -2.24], [0, 16.96, -3.12], .90, .78, "rib")
for side in (-1, 1):
    for i in range(3):
        y = 13.75 + i*.95
        sinew("ribs", f"Curved rib {side}/{i}", [side*.4, y, -2.72-i*.10],
              [side*(1.62+i*.23), y+.51, -2.12-i*.15], .55, .64, "rib")
    sinew("spine", f"Scapula {side}", [side*1.26, 15.21, .66], [side*2.65, 17.65, -.53],
          1.24, 1.05, "pale")
for i in range(4):
    part("spine", f"Vertebra {i}", [(-.17 if i%2 else .13), 15.97+i*.90, .82-i*.27],
         [1.14, .71, 1.04], "rib", [-16-i*4, 5-i*3, i*2])
bone("neck", [0, 18.05, -1.48], "spine")
sinew("neck", "Canted neck", [0, 17.79, -1.45], [0, 19.88, -4.26], 3.45, 2.74, "back", .73)
for side in (-1, 1):
    sinew("neck", f"Neck cord {side}", [side*1.39, 17.83, -2.86], [side*1.48, 19.40, -4.88],
          .77, .85, "wound" if side<0 else "sinew")
bone("look", [0, 20.30, -4.65], "neck")
bone("head", [0, 20.30, -4.65], "look")
sinew("head", "Wrinkled cranial vault", [.14, 20.30, -4.53], [-.06, 22.40, -5.53], 4.47, 3.71, "hide", 1.16)
part("head", "Crown and forehead", [-.28, 22.01, -6.11], [3.36, 1.40, 2.49], "pale", [16, -9, 9],
     uv_size=(2.98, .98, 2.57))
part("head", "Continuous maxilla", [.04, 19.04, -6.46], [3.55, .96, 1.92], "mouth", [0, -3, -3],
     uv_size=(3.70, .66, 1.69))
part("head", "Dark throat", [0, 18.09, -5.64], [3.02, 2.42, .64], "throat")
part("head", "Nasal bridge", [.07, 19.97, -7.03], [1.02, 1.58, 1.29], "pale", [19, 7, -6],
     uv_size=(.93, 1.42, .87))
bone("jaw", [0, 18.58, -5.20], "head")
JAW_REST = 14
bones["jaw"]["rotation"] = [JAW_REST, 0, 0]
part("jaw", "Mandibular arch", [.06, 17.39, -6.56], [3.15, .96, 1.93], "mouth", [7, -5, 1], {"north":"hide"})
part("jaw", "Tongue", [.15, 17.95, -6.28], [1.46, .29, 1.25], "tongue")
for side, suffix in ((-1, "left"), (1, "right")):
    y = 20.17 + (.10 if side < 0 else -.11)
    sinew("head", f"Pointed torn ear {suffix}", [side*1.93, 20.54, -4.91],
          [side*(2.86 if side<0 else 2.66), 21.14, -4.48], .74, .56, "bruise", .18)
    part("head", f"Recessed orbit {suffix}", [side*1.17, y, -6.98], [1.36, 1.09, 1.02], "throat",
         uv_size=(1.57, 1.19, .87))
    eye = [side*1.16, y-.06, -7.44]
    part("head", f"Amber iris {suffix}", eye, [.55, .37, .32], "eye", [3, side*18, -side*12], uv_size=(.65, .43, .29))
    part("head", f"Pupil {suffix}", [eye[0]+side*.03, eye[1]+.01, -7.61], [.22, .31, .13], "pupil")
    part("head", f"Supraorbital ridge {suffix}", [side*1.19, y+.56, -6.93], [1.73, .70, 1.62], "pale",
         [10, side*13, -side*11], uv_size=(1.54, .61, 1.14))
    sinew("head", f"Strained cheek {suffix}", [side*1.96, 19.89, -5.43],
          [side*1.64, 19.00, -6.98], .85, .70, "wound" if side<0 else "sinew")
    part("head", f"Dark naris {suffix}", [side*.25, 19.45, -7.71], [.31, .38, .20], "throat")
    lid = [eye[0],eye[1],-7.72]
    bone(f"lid_{suffix}", lid, "head")
    part(f"lid_{suffix}", f"Lid {suffix}", lid, [.76, .57, .14], "hide", [0, side*18, -side*10])
    sinew("jaw", f"Jaw ramus {suffix}", [side*1.38, 18.55, -5.23], [side*1.29, 17.53, -6.75],
          .69, .67, "hide")
    for i, (x,z) in enumerate(zip((.31,.80,1.27,1.58),(-7.31,-7.26,-7.05,-6.68))):
        x *= side
        h = (.54,.42,.99,.61)[i] + (0 if side<0 else (.12,0,-.14,-.07)[i])
        sinew("head", f"Upper tooth {suffix}/{i}", [x,18.69,z], [x+side*.09,18.69-h,z+.11],
              .33 if i==2 else .28,.32,"tooth",.04)
        inset = .74 if i==2 else .87
        toe_z = z+(.32 if i==2 else .12)
        sinew("jaw", f"Lower tooth {suffix}/{i}", [x*inset,17.79,toe_z],
              [x*(inset+.04),17.79+h*(.52 if i==2 else .71),toe_z-.06],
              .28 if i==2 else .31,.33,"tooth",.04)

# Shared skull rig. Open temples and eye sockets leave the face and moving jaw visible.
for kind in ("horned", "long", "broken", "heavy"):
    k = "skull_"+kind
    bone(k, [0, 20.75, -5.73], "head")
    sinew(k, "Rawhide crown strap", [-1.97,21.41,-4.35], [1.95,21.70,-4.18], .38,.45,"binding")
    width = {"horned": 4.98, "long": 4.79, "broken": 4.42, "heavy": 5.53}[kind]
    part(k, "Crown of scavenged skull", [-.21 if kind=="broken" else 0,22.79,-6.34],
         [width,1.20,3.23], "bone", [12, -6 if kind=="broken" else 2, 4],
         uv_size=(4.76 if kind=="heavy" else 4.24,1.24,2.64))
    for side in (-1,1):
        if kind=="broken" and side>0:
            sinew(k, "Split brow remnant", [.53,22.06,-6.43], [1.13,21.34,-6.73], .50,.66,"bone")
            continue
        orbital_x = 2.62 if kind=="heavy" else 2.16
        edge = .64 if kind=="heavy" else .54
        old_x = 2.45 if kind=="heavy" else 1.99
        sinew(k, f"Orbital crown {side}", [side*orbital_x,21.76,-7.21], [side*.51,21.58,-7.82],
              edge,.79,"bone", uv_size=(edge,math.hypot(old_x-.52,.05,.56)+.35,.79))
        sinew(k, f"Outer cheek brace {side}", [side*orbital_x,21.77,-5.34], [side*orbital_x,19.62,-6.89],
              .54,.61,"bone")
        sinew(k, f"Tied rawhide {side}", [side*2.19,21.11,-4.34], [side*2.29,19.58,-5.72],
              .36,.33,"binding", uv_size=(.36,math.hypot(.20,1.53,1.40)+.35,.33))
    if kind=="horned":
        for side in (-1,1):
            path = [[side*1.79,22.58,-5.82],[side*2.90,23.11,-5.70],[side*3.35,24.13,-6.12],
                    [side*3.41,25.08 if side<0 else 24.41,-6.52]]
            for i,(a,b) in enumerate(zip(path,path[1:])):
                sinew(k,f"Horn {side}/{i}",a,b,(.87,.61,.37)[i],(.85,.62,.40)[i],"horn",.20)
        sinew(k,"Broken bony snout",[-.12,21.50,-7.15],[.08,19.51,-8.28],1.09,.97,"bone",.28)
    if kind=="long":
        sinew(k,"Long nasal bridge",[.04,21.47,-7.19],[.12,19.06,-9.82],1.51,1.01,"bone",.45)
        for side in (-1,1):
            sinew(k,f"Long snout side {side}",[side*.76,20.65,-7.98],[side*.55,18.88,-9.90],.48,.66,"bone")
        part(k,"Broken nasal opening",[.07,19.04,-10.12],[.65,.57,.26],"throat",[19,-7,2])
        sinew(k,"Retained animal tooth",[-.57,18.95,-9.77],[-.54,18.40,-9.80],.29,.35,"tooth")
    if kind=="broken":
        sinew(k,"Torn half mask",[-2.23,21.38,-6.79],[-1.94,19.55,-7.59],.65,.81,"bone")
        sinew(k,"Pale fracture",[-.63,22.56,-6.91],[.23,21.85,-7.85],.43,.50,"bone")
    if kind=="heavy":
        for side in (-1,1):
            sinew(k,f"Wide temple joint {side}",[side*2.23,22.10,-5.90],[side*2.79,21.48,-6.48],
                  .83,.93,"bone")
        sinew(k,"Broad split snout",[.02,21.42,-7.18],[.07,19.41,-8.18],1.36,.91,"bone",.34)
        part(k,"Nasal erosion",[.13,19.58,-8.55],[.72,.45,.27],"throat")

LEGS = {}
for side, suffix in ((-1,"left"),(1,"right")):
    shoulder, arm, forearm, hand = (n+"_"+suffix for n in ("shoulder","arm","forearm","hand"))
    x=side*2.91
    a=[x,17.72,-1.82]
    b=[side*3.77,12.48,-1.38]
    c=[side*4.31,8.08,-3.89]
    bone(shoulder,a,"spine")
    part(shoulder,"Rounded deltoid",[side*2.91,17.38,-1.75],[2.26,2.79,2.62],"hide",[-11,side*9,side*11])
    bone(arm,a,shoulder)
    sinew(arm,"Upper arm",a,b,1.66,1.91,"pale",1.07)
    bone(forearm,b,arm)
    part(forearm,"Knotted elbow",b,[1.87,1.76,1.84],"bruise")
    sinew(forearm,"Sinewy forearm",b,c,1.47,1.57,"hide",1.26)
    sinew(forearm,"Forearm tendon",[b[0]+side*.38,b[1]-.32,b[2]-.34],
          [c[0]+side*.27,c[1]+.55,c[2]-.20],.70,.85,"sinew")
    bone(hand,c,forearm)
    part(hand,"Palm",[c[0],7.72,-4.12],[1.94,1.59,1.35],"hide",[16,0,side*10])
    for i in range(4):
        dx=(i-1.5)*.42
        tip=5.70+abs(dx)*.57 + (.18 if i==3 else 0)
        start=[c[0]+dx,7.12,-4.26]
        knuckle=[c[0]+dx*1.22,tip+.51,-4.57]
        sinew(hand,f"Finger {i}",start,knuckle,.37,.50,"wound" if i==2 and side<0 else "sinew")
        sinew(hand,f"Claw {i}",knuckle,[c[0]+dx*1.25,tip,-4.94],.32,.44,"claw",.12)
    sinew(hand,"Hooked thumb",[c[0]-side*.72,7.82,-3.90],[c[0]-side*1.12,6.84,-4.44],.43,.60,"hide")
    thigh, shin, foot = (n+"_"+suffix for n in ("thigh","shin","foot"))
    x=side*1.64
    a=[x,10.72,.71]
    b=[x,6.33,-1.92]
    c=[x,1.57,.53]
    LEGS[thigh]=(shin,foot,a,b,c)
    bone(thigh,a,"pelvis")
    sinew(thigh,"Thigh",a,b,2.22,2.46,"hide",1.23)
    sinew(thigh,"Quadriceps",[x+side*.45,10.88,.56],[x+side*.44,7.16,-1.79],1.08,1.68,"pale")
    bone(shin,b,thigh)
    part(shin,"Knee",b,[1.69,1.68,1.88],"bruise")
    sinew(shin,"Tibia",b,c,1.32,1.46,"sinew",1.26)
    bone(foot,c,shin)
    part(foot,"Planting foot",[x,.89,-.25],[1.96,1.61,2.32],"hide")
    for i in range(3):
        dx=(i-1)*.54
        sinew(foot,f"Toe {i}",[x+dx,.63,-.94],[x+dx*1.11,.56,-1.74],.53,.61,"sinew")
        sinew(foot,f"Toe claw {i}",[x+dx*1.11,.56,-1.70],[x+dx*1.13,.25,-2.31+abs(dx)*.23],
              .38,.43,"claw",.09)

# Facial volumes close the orbit and jaw seams. These cells follow the body atlas.
for side, suffix in ((-1, "left"), (1, "right")):
    y = 20.17 + (.10 if side < 0 else -.11)
    sinew("head", f"Temporal muscle {suffix}", [side*1.81,21.37,-5.49],
          [side*1.35,18.66,-5.23], 1.10, 1.10, "hide", .38)
    sinew("head", f"Fleshy orbital wall {suffix}", [side*1.69,y+.33,-6.64],
          [side*1.60,y-.48,-7.01], .59,.85,"bruise", .25)
    sinew("head", f"Lower eyelid and cheek {suffix}", [side*1.72,y-.39,-6.88],
          [side*.54,y-.34,-7.24], .36,.60,"sinew", .27)
    sinew("head", f"Maxillary cheek {suffix}", [side*1.81,19.76,-5.96],
          [side*1.38,18.97,-7.00], 1.03,.89,"hide", .47)
    part("jaw", f"Covered condyle {suffix}", [side*1.31,18.53,-5.24],
         [.83,1.14,1.18],"bruise",[9,side*9,side*5])

# Each skull is an outer shell with lateral contact points and a rawhide wrap.
for kind in ("horned","long","broken","heavy"):
    mask = "skull_"+kind
    for side in (-1,1):
        x = side*(2.58 if kind=="heavy" else 2.19)
        sinew(mask,f"Rawhide rear wrap {side}",[side*1.97,21.42,-4.31],[x,20.66,-5.54],
              .34,.33,"binding",.26)
        if kind=="broken" and side>0:
            continue
        sinew(mask,f"Upper temple shell {side}",[x,22.71,-5.12],[x,21.67,-6.66],
              .67 if kind=="heavy" else .55,.80,"bone",.45)
        sinew(mask,f"Zygomatic arch {side}",[x,20.00,-6.40],[x-side*.22,19.58,-7.52],
              .44,.57,"bone",.33)
    if kind=="heavy":
        sinew(mask,"Heavy split left cheek",[-2.66,21.47,-6.58],[-2.43,19.86,-7.45],.76,.75,"bone",.25)
        sinew(mask,"Heavy split right cheek",[2.59,21.54,-6.44],[2.53,20.03,-7.56],.67,.74,"bone",.19)
    if kind=="long":
        sinew(mask,"Thin maxillary rail",[-.74,19.72,-8.48],[-.47,19.09,-10.06],.37,.48,"bone",.23)


def clip(name, ticks, loop=False, hold=False):
    data = {"loop": "hold_on_last_frame" if hold else loop,
            "animation_length": ticks / 20, "bones": {}}
    clips[name] = data
    return data


def track(data, name, frames, channel="rotation"):
    assert name in bones
    # GeckoLib pitch is reflected relative to the sagittal plane used to author the poses.
    if name == "jaw" and channel == "rotation":
        assert all(JAW_REST <= JAW_REST - frame[0] <= 44 for _, frame in frames)
    pitch = (-1, 1, 1) if channel == "rotation" else (1, 1, 1)
    data["bones"].setdefault(name, {})[channel] = {
        str(t / 20): [round(value * sign, 3) for value, sign in zip(vector, pitch)] for t, vector in frames
    }


def pose(data, frames):
    for name, keys in frames.items():
        track(data, name, keys)


def keyed(data, times, tracks):
    pose(data, {name: list(zip(times, values)) for name, values in tracks.items()})


def gait(name, ticks, running=False, crouch=False):
    data = clip(name, ticks, True)
    sink = .82 if crouch else .45 if running else .21
    for side, (thigh, (shin, foot, a, b, c)) in enumerate(LEGS.items()):
        thigh_length, shin_length = math.dist(a,b), math.dist(b,c)
        rest_thigh = math.atan2(b[2]-a[2], b[1]-a[1])
        rest_shin = math.atan2(c[2]-b[2], c[1]-b[1])
        thigh_keys, shin_keys, foot_keys = [], [], []
        stride = 5.8 if running else 3.45
        stance = .48 if running else .65
        for t in range(ticks+1):
            phase = (t/ticks+side*.5)%1
            if phase < stance:
                z, lift, curl = stride*(phase/stance-.5), 0, 0
            else:
                swing = (phase-stance)/(1-stance)
                z, lift = stride*.5*math.cos(math.pi*swing), (2.40 if running else 1.35)*math.sin(math.pi*swing)
                curl = (20 if running else 10)*math.sin(2*math.pi*swing)
            y = c[1]+lift+sink-a[1]
            z += c[2]-a[2]
            distance = math.hypot(y,z)
            assert abs(thigh_length-shin_length) < distance < thigh_length+shin_length
            axis = math.atan2(z,y)
            bend = math.acos((distance**2+thigh_length**2-shin_length**2)/(2*distance*thigh_length))
            upper = axis+bend
            lower = math.atan2(z-thigh_length*math.sin(upper),y-thigh_length*math.cos(upper))
            upper_delta = math.remainder(math.degrees(upper-rest_thigh),360)
            lower_delta = math.remainder(math.degrees(lower-rest_shin),360)
            thigh_keys.append((t,[upper_delta,0,0]))
            shin_keys.append((t,[lower_delta-upper_delta,0,0]))
            foot_keys.append((t,[curl-lower_delta,0,0]))
        pose(data,{thigh:thigh_keys,shin:shin_keys,foot:foot_keys})
    phase = lambda t: 2*math.pi*t/ticks
    track(data,"root",[(0,[0,-sink,0]),(ticks,[0,-sink,0])],"position")
    track(data,"spine",[(t,[(-18 if crouch else -12 if running else -4)+2.7*math.cos(phase(t)*2),
                             (8 if running else 4)*math.sin(phase(t)),3*math.sin(phase(t))])
                         for t in range(0,ticks+1,2)])
    track(data,"neck",[(t,[(10 if running or crouch else 3)-2*math.cos(phase(t)*2),-3*math.sin(phase(t)),0])
                        for t in range(0,ticks+1,2)])
    for i, suffix in enumerate(("left","right")):
        sign=1 if i==0 else -1
        track(data,"arm_"+suffix,[(t,[(-17 if running else -4)+sign*(28 if running else 15)*math.cos(phase(t)),
                                      sign*(9 if running else 2),sign*(12 if running else 3)])
                                  for t in range(0,ticks+1,2)])
        track(data,"forearm_"+suffix,[(t,[(36 if running else 14)-sign*(15 if running else 8)*math.cos(phase(t)),0,0])
                                      for t in range(0,ticks+1,2)])
        track(data,"hand_"+suffix,[(t,[-sign*10*math.sin(phase(t)),0,0]) for t in range(0,ticks+1,2)])
    track(data,"jaw",[(0,[-2,0,0]),(ticks//2,[-7 if running else -4,0,0]),(ticks,[-2,0,0])])


Z=[0,0,0]
idle=clip("idle",88,True)
keyed(idle,[0,18,37,53,70,88],{
    "spine":[Z,[-1,1,-1.1],[2,-1,.6],[-2,0,1.0],[-1,0,-.3],Z],
    "pelvis":[Z,[0,0,.7],[0,.6,-.6],[.9,0,.48],[0,-.5,0],Z],
    "neck":[Z,[-4,-5,1],[2,1,-2],[-3,4,0],[3,-3,2],Z],
    "head":[Z,[2,0,-1],[1,7,0],[-2,-5,1],[1,1,-1],Z],
    "jaw":[Z,[-5,0,0],[-1,0,0],[-7,0,0],[-2,0,0],Z],
    "shoulder_left":[Z,[1,-1,1],[0,0,1],[0,1,-2],[0,0,1],Z],
    "shoulder_right":[Z,[-1,0,0],[2,1,1],[-1,1,0],[0,1,-1],Z],
    "hand_left":[Z,[-4,-2,1],[2,0,4],[-4,1,2],[3,0,-2],Z],
    "hand_right":[Z,[2,1,-1],[-5,1,2],[1,3,-2],[-4,0,0],Z],
})
gait("walk",24)
gait("run",14,running=True)
gait("crawl",26,crouch=True)

for side, suffix in ((1,"right"),(-1,"left")):
    data=clip("claw_attack" if side==1 else "claw_left",19)
    other="left" if side==1 else "right"
    keyed(data,[0,4,7,10,15,19],{
        "spine":[Z,[7,-side*19,side*7],[-17,side*25,-side*8],[-11,side*15,-side*6],[-4,0,0],Z],
        "neck":[Z,[5,-side*12,0],[-12,side*12,0],[-4,0,0],Z,Z],
        "jaw":[Z,[-10,0,0],[-25,0,0],[-17,0,0],[-4,0,0],Z],
        "arm_"+suffix:[Z,[35,-side*25,side*18],[73,side*27,-side*15],[38,side*17,-side*13],[12,0,0],Z],
        "forearm_"+suffix:[Z,[-49,0,0],[7,0,0],[18,0,0],[6,0,0],Z],
        "hand_"+suffix:[Z,[19,0,0],[-22,side*10,0],[-17,0,0],[3,0,0],Z],
        "arm_"+other:[Z,[-14,0,side*7],[14,-side*11,0],[-4,0,0],Z,Z],
    })
bite=clip("bite",12)
keyed(bite,[0,2,4,7,12],{
    "spine":[Z,[11,0,0],[-19,0,0],[-8,0,0],Z],
    "neck":[Z,[8,6,0],[-17,0,-3],[-6,0,0],Z],
    "jaw":[Z,[-26,0,0],[-29,0,0],[-10,0,0],Z],
    "arm_left":[Z,[14,0,-12],[36,0,4],[15,0,0],Z],
    "arm_right":[Z,[14,0,12],[36,0,-4],[15,0,0],Z],
})
leap=clip("leap",31)
times=[0,4,7,11,16,23,29,31]
keyed(leap,times,{
    "spine":[Z,[20,0,0],[26,0,0],[-28,0,0],[-23,0,0],[-9,0,0],[-3,0,0],Z],
    "neck":[Z,[-14,0,0],[-12,0,0],[-12,0,0],[-7,0,0],[7,0,0],Z,Z],
    "jaw":[Z,[-8,0,0],[-19,0,0],[-29,0,0],[-23,0,0],[-8,0,0],Z,Z],
})
track(leap,"root",list(zip(times,[Z,[0,-1.6,0],[0,-2.2,0],Z,Z,[0,-.66,0],Z,Z])),"position")
for side,suffix in ((-1,"left"),(1,"right")):
    keyed(leap,times,{
        "arm_"+suffix:[Z,[-16,0,side*11],[-29,0,side*14],[80,side*7,side*5],[82,0,side*3],[27,0,0],[18,0,0],Z],
        "forearm_"+suffix:[Z,[27,0,0],[38,0,0],[7,0,0],[-12,0,0],[22,0,0],Z,Z],
        "thigh_"+suffix:[Z,[25,0,0],[36,0,0],[-29,0,0],[-37,0,0],[27,0,0],[6,0,0],Z],
        "shin_"+suffix:[Z,[-39,0,0],[-53,0,0],[42,0,0],[24,0,0],[-26,0,0],[-9,0,0],Z],
        "foot_"+suffix:[Z,[14,0,0],[18,0,0],[-12,0,0],[-6,0,0],[3,0,0],Z,Z],
    })
hurt=clip("hurt",8)
keyed(hurt,[0,2,5,8],{
    "spine":[Z,[13,4,8],[-4,0,-3],Z],
    "neck":[Z,[12,11,-5],[-5,-3,2],Z],
    "jaw":[Z,[-14,0,0],[-5,0,0],Z],
})
death=clip("death",20,hold=True)
keyed(death,[0,7,14,20],{
    "root":[Z,[-5,4,29],[-10,8,74],[-8,10,83]],
    "spine":[Z,[12,1,-6],[20,0,-4],[17,0,-3]],
    "neck":[Z,[14,7,2],[16,-2,4],[14,-3,7]],
    "jaw":[Z,[-12,0,0],[-9,0,0],[-3,0,0]],
    "thigh_left":[Z,[10,0,5],[27,0,4],[32,0,5]],
    "thigh_right":[Z,[-7,-2,0],[-11,0,2],[-12,0,3]],
})
track(death,"root",[(0,Z),(7,[0,.3,0]),(14,[0,1.7,0]),(20,[0,1.6,0])],"position")

def uid(key):
    return str(uuid5(NAMESPACE_URL, "witchersbestiary:nekker/" + key))


def reflect(vector):
    return [-vector[0], vector[1], vector[2]]


def reflect_rotation(vector):
    return [-vector[0], -vector[1], vector[2]]


elements, groups, bb_animations = [], {}, []
for key, data in bones.items():
    group = {"name": key, "uuid": uid(key), "origin": reflect(data["pivot"]),
             "rotation": reflect_rotation(data.get("rotation", [0, 0, 0])), "children": [], "isOpen": False}
    if key.startswith("skull_") and key != "skull_horned":
        group["visibility"] = False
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
    title = "animation.nekker." + name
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
    loop = "hold" if details["loop"] == "hold_on_last_frame" else "loop" if details["loop"] else "once"
    bb_animations.append({"name": title, "uuid": uid(title), "loop": loop, "length": details["animation_length"],
                          "snapping": 20, "animators": animators})

png = io.BytesIO()
texture.save(png, format="PNG", optimize=True)
atlas = png.getvalue()
bb = {"meta": {"format_version": "4.10", "model_format": "bedrock", "box_uv": False},
      "name": "Nekker Reforged", "model_identifier": "nekker", "visible_box": [4, 4, 1],
      "resolution": {"width": SIZE, "height": SIZE}, "elements": elements, "outliner": [groups["root"]],
      "textures": [{"id": "0", "uuid": uid("texture"), "name": "nekker.png", "mode": "bitmap",
                    "width": SIZE, "height": SIZE, "uv_width": SIZE, "uv_height": SIZE,
                    "source": "data:image/png;base64," + base64.b64encode(atlas).decode("ascii")}],
      "animations": bb_animations}
geometry = {"format_version": "1.12.0", "minecraft:geometry": [{
    "description": {"identifier": "geometry.nekker", "texture_width": SIZE, "texture_height": SIZE,
                    "visible_bounds_width": 4, "visible_bounds_height": 4, "visible_bounds_offset": [0, 1, 0]},
    "bones": [{k: v for k, v in data.items() if v != []} for data in bones.values()]}]}


def encoded(document):
    formatted = json.dumps(document, indent=2)
    vector = r"\[\s*(-?\d+(?:\.\d+)?(?:,\s*-?\d+(?:\.\d+)?)*)\s*\]"
    return (re.sub(vector, lambda match: "[" + " ".join(match[1].split()) + "]", formatted) + "\n").encode()


outputs = {
    ASSETS / "geo/nekker.geo.json": encoded(geometry),
    ASSETS / "animations/nekker.animation.json": encoded({"format_version": "1.8.0", "animations": animations}),
    ASSETS / "textures/entity/nekker.png": atlas,
    ART / "nekker.bbmodel": encoded(bb),
}
for path, payload in outputs.items():
    if "--check" in sys.argv:
        assert path.read_bytes() == payload, path
    else:
        path.parent.mkdir(parents=True, exist_ok=True)
        path.write_bytes(payload)
print(f"{len(elements)} cubes, {len(bones)} bones, {len(clips)} clips, {SIZE}x{SIZE} atlas")
