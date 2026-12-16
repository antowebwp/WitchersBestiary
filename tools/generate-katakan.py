"""Generate the original Katakan and bat rigs, pixel atlases, motion and Blockbench projects."""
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
ART = ROOT / "art_source/katakan"
SIZE = 256
JAW_REST = 23
BEAST_SCALE = 1.66
FACES = ("north", "south", "east", "west", "up", "down")
PALETTE = {
    "hide": (101, 86, 88), "pale": (140, 120, 115), "back": (65, 54, 59),
    "rib": (109, 91, 83), "sinew": (92, 61, 62), "mouth": (57, 26, 32),
    "throat": (23, 12, 17), "tooth": (184, 162, 120), "claw": (72, 60, 51),
    "eye": (181, 27, 32), "iris_core": (247, 87, 44), "pupil": (27, 8, 14), "root_lock": (51, 28, 31),
    "mane": (81, 38, 39), "red_lock": (110, 48, 45), "membrane": (67, 35, 43),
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
            if material in {"rib", "tooth", "claw", "mane", "root_lock", "red_lock"}:
                value += 11 - 18 * y / h
            if material in {"hide", "pale", "back"}:
                value += (6 if y % 7 == 1 and x % 5 == 0 else 0) - (8 if patch < -14 else 0)
            if material in {"eye", "iris_core", "pupil", "throat"}:
                value = shade + rng.randint(-3, 3)
            if material == "eye":
                value += round(33 * max(0, 1 - abs(2*x/max(1,w-1)-1)))
                value -= 30 if y==0 else 0
            texture.putpixel((u + x, v + y), tuple(round(max(0, min(255, c + value))) for c in base) + (255,))
    return {"uv": [u, v], "uv_size": [w, h]}


def bone(name, pivot, parent=None):
    bones[name] = {"name": name, "pivot": pivot, "cubes": []}
    if parent:
        assert parent in bones
        bones[name]["parent"] = parent


def part(group, label, center, size, material, rotation=None, faces=None, *, uv_size=None):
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



def build_beast():
    bone("root", [0, 0, 0])
    bone("pelvis", [0, 16.5, 2], "root")
    bone("chest", [0, 21, 1.4], "pelvis")
    bone("neck", [0, 29, -1.6], "chest")
    bone("head", [0, 31, -4], "neck")
    bone("jaw", [0, 30.35, -5.85], "head")
    bones["jaw"]["rotation"] = [JAW_REST, 0, 0]
    sinew("pelvis", "Taut flanks", (0, 16.2, 2.3), (0, 24, .65), 5.9, 4.7, "back")
    part("pelvis", "Broad pelvic girdle", [0, 16.9, 2.1], [7.1, 4.55, 4.75], "hide", [12, 0, 0])
    sinew("chest", "Hunched spine", (0, 21, 1.9), (0, 31.3, -.3), 6.7, 6.1, "hide")
    sinew("chest", "High shoulder girdle", (0, 25.15, .2), (0, 30.25, -1.2), 9.7, 5.6, "hide")
    sinew("chest", "Sunken sternum", (0, 21.5, -2.45), (0, 28.8, -3.9), 2.1, 1.3, "back")
    for side in (-1, 1):
        sinew("chest", f"Trapezius {side}", (side*.94,32,.52), (side*4.92,28.7,.85),
              2.7, 2.75, "hide")
        sinew("chest", f"Pectoral {side}", (side*1.14,26.2,-3.87), (side*4.14,28.6,-3.05),
              1.9, 1.15, "hide", .52)
        for i in range(3):
            y = 22.9 + i * 1.53
            sinew("chest", f"Rib {side} {i}", (side*1.04, y, -3.12-i*.22),
                  (side*(2.84+i*.43), y+.82, -2.12), .78, .89, "hide", faces={"down":"rib"})
        for i in range(3):
            sinew("pelvis", f"Rump fringe {side} {i}", (side*(.35+i*.72), 19.4+i*.4, 3.52),
                  (side*(.43+i*.95), 11.2+i*1.35, 5.7+i*.3), .95, .78, "mane" if i%2 else "root_lock")
    sinew("neck", "Corded neck", (0, 28.4, -1.6), (0, 32.3, -6.2), 5.2, 5.28, "back")
    sinew("head", "Swept skull", (0, 34, -4.15), (0, 32.2, -7.9), 4.75, 3.65, "hide")
    sinew("head", "Chiseled nasal ridge", (0, 32.8, -7.2), (0, 31.65, -9.35), 1.6, 1.9, "pale")
    part("head", "Recessed split nose", [0, 30.88, -9.4], [1.6, .69, .64], "throat", [-18, 0, 0])
    part("head", "Roof of the mouth", [0, 30.45, -7.72], [3.38, 1.02, 3.61], "mouth")
    part("head", "Dark palate", [0, 29.88, -7.58], [2.75, .26, 3.4], "throat")
    part("head", "Throat", [0, 29.47, -5.67], [2.45, 1.7, .73], "throat", [-11, 0, 0])
    sinew("jaw", "Mandible", (0, 29.85, -5.92), (0, 29.21, -9.06), 2.97, .77, "hide")
    sinew("jaw", "Inner channel", (0, 30.22, -6.22), (0, 29.62, -8.9), 2.14, .35, "mouth")
    sinew("jaw", "Tongue", (0, 30.29, -6.5), (.14, 29.75, -8.77), .87, .37, "sinew")
    for side in (-1, 1):
        suffix = "left" if side < 0 else "right"
        x = side
        sinew("head", f"Sharp ear {suffix}", (x*2.07, 32.6, -5.7),
              (x*3.96, 36.5+side*.24, -3.72), 1.31, .93, "hide", faces={"north": "mouth"})
        sinew("head", f"Ear tip {suffix}", (x*3.26, 34.9+side*.1, -4.52),
              (x*4.1, 37.2+side*.27, -3.1), .48, .52, "pale")
        part("head", f"Shadowed socket {suffix}", [x*1.66, 32.14, -7.90], [1.78, 1.09, .72], "throat", [4, -x*24, -x*12])
        part("head", f"Ruby iris {suffix}", [x*1.60, 32.15, -8.29], [1.13, .33, .23], "eye", [0, -x*19, -x*13])
        part("head", f"Ember around the pupil {suffix}", [x*1.55, 32.15, -8.414], [.39, .29, .075],
             "iris_core", [0, -x*19, -x*10])
        part("head", f"Slit pupil {suffix}", [x*1.53, 32.15, -8.469], [.105, .315, .063], "pupil", [0, -x*19, 0])
        bone("lid_"+suffix, [x*1.57, 32.43, -8.45], "head")
        part("lid_"+suffix, f"Upper eyelid {suffix}", [x*1.62, 32.47, -8.52], [1.26, .26, .15], "back", [0, -x*19, -x*13])
        sinew("head", f"Angular brow {suffix}", (x*.72, 32.52, -8.62),
              (x*2.59, 33.48+side*.13, -7.08), .84, .94, "pale")
        sinew("head", f"Sunken cheek {suffix}", (x*2.28, 31.94, -6.97),
              (x*1.48, 30.76, -8.97), 1.11, 1.0, "hide", faces={"down":"mouth"})
        sinew("head", f"Cheek ligament {suffix}", (x*1.64, 31.83, -6.55),
              (x*1.24, 29.6, -6.16), .61, .43, "sinew")
        sinew("head", f"Upper canine {suffix}", (x*1.30, 30.35, -9.07),
              (x*1.26, 28.95+x*.09, -9.04), .50, .47, "tooth")
        sinew("head", f"Upper canine tip {suffix}", (x*1.26, 29.19+x*.09, -9.04),
              (x*1.16, 28.51+x*.09, -8.96), .27, .29, "tooth", .13)
        sinew("jaw", f"Lower canine {suffix}", (x*1.14, 29.55, -8.96),
              (x*1.02, 30.43+x*.04, -8.89), .38, .38, "tooth", .12)
        for i in range(3):
            part("head", f"Upper incisor {suffix} {i}", [x*(.21+i*.35), 30.04+i*.04, -9.51+i*.075],
                 [.25, .62+i*.055, .31], "tooth", [7+i*3, 0, x*(i*8-7)])
            part("jaw", f"Lower incisor {suffix} {i}", [x*(.21+i*.34), 29.64-i*.04, -9.22+i*.095],
                 [.24, .52+i*.062, .28], "tooth", [-8-i*2, 0, -x*i*6])
        for i in range(3):
            part("head", f"Upper cheek tooth {suffix} {i}", [x*(1.4+i*.08), 30.01, -8.3+i*.65],
                 [.32, .62-(i%2)*.12, .34], "tooth", [12+i*5, 0, -x*9])
            part("jaw", f"Lower cheek tooth {suffix} {i}", [x*(1.21+i*.05), 29.89+i*.16, -8.2+i*.66],
                 [.29, .49+(i%2)*.07, .31], "tooth", [-16+i*4, 0, x*9])
        for row in range(3):
            for i in range(4):
                y = 34.2-row*1.71-i*.83+(i%2)*.25
                start = (x*(.52+row*.84+i*.37), y, -4.82+i*1.37+row*.51)
                end = (x*(.85+row*.95+i*.46), y+1.32-i*.72-row*.57+side*.22, start[2]+3.2+i*.55)
                mid = tuple(a+(b-a)*.59 for a,b in zip(start,end))
                material = ("root_lock","mane","red_lock")[(row+i+int(side>0))%3]
                sinew("head", f"Mane quill {suffix} {row}.{i}", start, mid, 1.67-row*.14, 1.34, material)
                sinew("head", f"Mane tip {suffix} {row}.{i}", mid, end, 1.02-row*.11, .81, material)
    for i in range(5):
        sinew("neck", f"Nape ridge {i}", (0, 32.9-i*.84, -2.66+i*.94),
              (-.18+i*.10, 34.15-i*.84, .48+i*1.02), 1.8-i*.13, .84,
              "red_lock" if i==1 else "mane")
    limb_rig()


def limb_rig():
    for side, key in ((-1,"left"), (1,"right")):
        def point(x,y,z):
            return (x*side,y,z)
        arm, elbow, palm = "arm_"+key,"elbow_"+key,"hand_"+key
        hip,knee,ankle = "thigh_"+key,"shin_"+key,"foot_"+key
        shoulder, joint, wrist = point(4.48,28.64,-.44),point(7.04,20.67,-.75),point(8.03,12.52,-3.66)
        bone(arm, shoulder, "chest")
        bone(elbow, joint, arm)
        bone(palm, wrist, elbow)
        sinew(arm, f"Upper arm {key}", shoulder, joint, 3.25, 3.42, "hide", 1.24)
        sinew(arm, f"Deltoid {key}", point(4.02,29.7,.25), point(5.72,25.23,.57), 3.65, 3.18, "pale")
        sinew(arm, f"Biceps {key}", point(5.11,27.56,-1.61), point(6.75,21.67,-1.24), 1.81, 1.55, "hide")
        sinew(elbow, f"Forearm {key}", joint, wrist, 2.47, 2.95, "hide", .98)
        sinew(elbow, f"Knotted ulna {key}", point(7.64,20.97,.39), point(8.44,14.46,-1.57), .9, 1.1, "pale")
        sinew(palm, f"Palm {key}", wrist, point(8.09,10.02,-4.39), 2.65, 2.01, "sinew")
        for i in range(4):
            base = point(6.86+i*.78,10.62-(i%2)*.18,-4.05+i*.08)
            bend = point(6.60+i*.94,8.79-((i+1)%3)*.16,-4.51+i*.1)
            nail = point(6.91+i*.88,6.99+abs(i-1.4)*.42,-5.25+i*.2)
            tip = point(7.32+i*.73,6.36+abs(i-1.4)*.40,-5.68+i*.23)
            sinew(palm, f"Finger {key} {i}", base,bend,.69,.82,"sinew")
            sinew(palm, f"Claw {key} {i}", bend,nail,.61,.64,"claw")
            sinew(palm, f"Hook {key} {i}", nail,tip,.38,.37,"tooth",.2)
        pelvis, stifle, hock = point(2.8,17.8,2.25),point(4.12,10.05,-1.58),point(4.30,3.54,2.66)
        bone(hip, pelvis, "pelvis")
        bone(knee, stifle, hip)
        bone(ankle, hock, knee)
        sinew(hip, f"Haunch {key}", pelvis,stifle,3.40,3.49,"hide",1.17)
        sinew(knee, f"Hock {key}", stifle,hock,2.23,2.13,"back",.95)
        sinew(knee, f"Rear tendon {key}", point(4.26,9.8,.12),point(4.62,3.6,3.19), .87,.91,"sinew")
        sinew(ankle, f"Pastern {key}", hock,point(4.49,1.1,.24),2.0,1.79,"hide")
        part(ankle, f"Paw {key}", list(point(4.49,.82,-.96)), [2.91,1.57,2.67], "hide", [7,0,side*3])
        for i in range(3):
            sinew(ankle, f"Toe claw {key} {i}", point(3.61+i*.85,.91,-1.49),
                  point(3.52+i*.94,.42,-2.85+abs(i-1)*.3),.46,.5,"claw",.15)


def build_bat():
    bone("root", [0, 0, 0])
    bone("body", [0, 5.7, 0], "root")
    bone("head", [0, 6, -2.6], "body")
    sinew("body","Furred torso",(0,4.3,1.65),(0,6,-1.86),2.85,2.49,"root_lock")
    part("head","Vampire skull",[0,6.41,-2.64],[2.32,2.13,2.01],"hide",[14,0,0])
    part("head","Dark snout",[0,5.85,-3.64],[1.64,1.22,1.17],"mouth")
    for side,key in ((-1,"left"),(1,"right")):
        sinew("head",f"Split ear {key}",(side*.89,6.68,-2.94),(side*1.45,9.34,-1.99),.79,.63,"mane",.25,{"north":"sinew"})
        part("head",f"Crimson eye {key}",[side*.72,6.44,-3.7],[.54,.25,.25],"eye",[0,-side*15,-side*10])
        part("head",f"Slit pupil {key}",[side*.72,6.45,-3.84],[.08,.24,.1],"pupil")
        sinew("head",f"Canine {key}",(side*.55,5.88,-4.10),(side*.50,5.04,-4.03),.31,.36,"tooth")
        wing, outer = "wing_"+key,"tip_"+key
        shoulder, wrist = (side*1.15,5.96,-.72),(side*5.95,6.83,-2.5)
        bone(wing, shoulder, "body")
        bone(outer, wrist, wing)
        sinew(wing,f"Leading edge {key}",shoulder,wrist,.58,.65,"hide")
        for i in range(8):
            x=1.67+i*.55
            front=-1.05-i*.182
            rear=3.7-i*.10+(.40 if i%3==0 else 0)
            part(wing,f"Inner membrane {key} {i}",[side*x,5.93+i*.101,(front+rear)/2],[.66,.19,rear-front],"membrane")
        last=wrist
        for i in range(12):
            x=6.11+i*.52
            front=-2.53+i*.24
            rear=3.13-i*.274+(.47 if i in (2,5,8) else 0)
            part(outer,f"Outer membrane {key} {i}",[side*x,6.8-i*.093,(front+rear)/2],
                 [.65,.16,rear-front],"membrane" if i%4 else "mane")
            upper=(side*x,6.86-i*.093,front)
            sinew(outer,f"Outer edge {key} {i}",last,upper,.31,.30,"hide",.19)
            last=upper
        for i,(x,y,z) in enumerate(((6.81,6.71,3.18),(8.71,6.32,2.10),(10.1,6.04,1.14))):
            sinew(outer,f"Wing finger {key} {i}",wrist,(side*x,y,z),.31,.34,"sinew",.20)
        sinew(wing,f"Wing hand {key}",shoulder,(side*3.27,6.18,3.44),.38,.36,"sinew",.24)
        sinew(outer,f"Thumb hook {key}",wrist,(side*6.38,7.14,-3.51),.33,.35,"claw",.18)
        sinew("body",f"Rear foot {key}",(side*.72,4.38,.88),(side*1.53,3.82,2.83),.49,.53,"hide")
        sinew("body",f"Rear claw {key}",(side*1.53,3.82,2.83),(side*1.44,3.16,3.15),.30,.35,"claw",.18)


def clip(name, ticks, loop=False, hold=False):
    data = {"loop": "hold_on_last_frame" if hold else loop,
            "animation_length": ticks / 20, "bones": {}}
    clips[name] = data
    return data


def track(data, name, frames, channel="rotation"):
    assert name in bones
    # GeckoLib pitch is reflected relative to the sagittal plane used to author the poses.
    if name == "jaw" and channel == "rotation":
        assert all(15 <= JAW_REST - frame[0] <= 48 for _, frame in frames)
    pitch = (-1, 1, 1) if channel == "rotation" else (1, 1, 1)
    data["bones"].setdefault(name, {})[channel] = {
        str(t / 20): [round(value * sign, 3) for value, sign in zip(vector, pitch)] for t, vector in frames
    }


def pose(data, frames):
    for name, keys in frames.items():
        track(data, name, keys)


def keyed(data, times, tracks):
    pose(data, {name: list(zip(times, points)) for name, points in tracks.items()})


def beast_motion():
    idle = clip("idle", 86, True)
    keyed(idle, (0,19,43,64,86), {
        "chest": [(2,0,-1),(-1,0,-.4),(-3,0,1),(0,0,.2),(2,0,-1)],
        "neck": [(-2,-2,0),(-1,1,1),(3,4,0),(1,0,-1),(-2,-2,0)],
        "head": [(0,0,1),(1,2,2),(-2,-2,0),(0,-2,-2),(0,0,1)],
        "jaw": [(-1,0,0),(-3,0,0),(-6,0,0),(-3,0,0),(-1,0,0)],
        "arm_left": [(0,0,2),(1,0,1),(2,1,0),(1,0,1),(0,0,2)],
        "arm_right": [(2,0,0),(1,0,-1),(0,-1,-2),(1,0,-1),(2,0,0)],
    })
    track(idle,"chest",[(0,(1,.99,1)),(43,(1.035,1.02,1.04)),(86,(1,.99,1))],"scale")
    for running,n in ((False,24),(True,14)):
        data=clip("run" if running else "walk",n,True)
        times=[i*n/8 for i in range(9)]
        tracks={name:[] for name in ("pelvis","chest","neck","head","jaw")}
        for side in ("left","right"):
            tracks.update({f"{name}_{side}":[] for name in ("arm","elbow","hand","thigh","shin","foot")})
        heights=[]
        for i,t in enumerate(times):
            phase=i*math.pi/4
            sway=math.sin(phase)
            dip=math.cos(phase*2)
            tracks["pelvis"].append(((-7 if running else 0)+dip*2,4*sway,-3*sway))
            tracks["chest"].append(((-13 if running else -3)-dip*2,-6*sway,3*sway))
            tracks["neck"].append(((10 if running else 2)+dip*3,3*sway,-sway))
            tracks["head"].append(((8 if running else 1)-dip*2,-2*sway,sway))
            tracks["jaw"].append((-4-dip*1.7,0,0))
            heights.append((t,(0,(-1.0 if running else -.1)+dip*(.44 if running else .28),0)))
            for side,sign in (("left",1),("right",-1)):
                stride=sway*sign
                swing=max(0,math.cos(phase)*sign)
                power=1.62 if running else 1
                for name,r in {
                    "arm":(-stride*24*power,2*stride,-sign*(3+swing*3)),
                    "elbow":(-swing*23*power,0,sign*3),
                    "hand":(stride*12,0,0),
                    "thigh":(stride*23*power,0,sign),
                    "shin":(-swing*25*power,0,0),
                    "foot":(swing*19*power-stride*4,0,-sign),
                }.items():
                    tracks[f"{name}_{side}"].append(r)
        keyed(data,times,tracks)
        track(data,"root",heights,"position")
    attack_motion()
    for name in ("idle","walk","run"):
        data=clips[name]
        n=data["animation_length"]*20
        for side,offset in (("left",0),("right",.45)):
            t=n*.62+offset
            track(data,"lid_"+side,[(0,(0,0,0)),(t,(0,0,0)),(t+1.2,(0,-.37,0)),
                                   (t+2.5,(0,-.38,0)),(t+3.4,(0,0,0)),(n,(0,0,0))],"position")


def attack_motion():
    zero = (0, 0, 0)

    def sweep(name, times, right_followup):
        data = clip(name, times[-1])
        rows = {
            "pelvis": [zero, (4, 7, 1), (-9, -8, -1), (-2, -5, 0)],
            "chest": [zero, (3, 12, 2), (-23, -13, -4), (-10, -7, -2)],
            "neck": [zero, (0, -7, -1), (6, 8, 1), (4, 4, 0)],
            "head": [zero, (4, -4, -1), (5, 4, 1), (0, 3, 0)],
            "jaw": [(-2, 0, 0), (-8, 0, 0), (-14, 0, 0), (-7, 0, 0)],
            "arm_left": [zero, (12, 11, 16), (63, 6, -4), (40, -32, -18)],
            "elbow_left": [zero, (39, -1, -5), (20, 0, 0), (17, -4, -4)],
            "hand_left": [zero, (-11, 0, 4), (6, -12, -8), (16, -16, -5)],
            "arm_right": [zero, (24, -7, -8), (19, 6, -6), (26, -8, -11)],
            "elbow_right": [zero, (30, 0, 3), (22, 2, 5), (30, 0, 4)],
            "thigh_left": [zero, (-4, 0, 2), (15, 0, 3), (8, 0, 2)],
            "shin_left": [zero, (-8, 0, 0), (-20, 0, 0), (-8, 0, 0)],
            "thigh_right": [zero, (7, 0, -2), (-3, 0, -3), (3, 0, -1)],
            "shin_right": [zero, (-8, 0, 0), (-12, 0, 0), (-7, 0, 0)],
        }
        positions = [zero, (0, -.38, .52), (0, -.75, -1.55), (0, -.46, -.53)]
        if right_followup:
            # The opposite shoulder loads after the first arm clears the center.
            follow = {
                "pelvis": [(2, -7, -1), (-8, 8, 1), (-2, 4, 0)],
                "chest": [(1, -15, -2), (-24, 17, 5), (-10, 7, 2)],
                "neck": [(1, 9, 0), (6, -10, -1), (4, -4, 0)],
                "head": [(4, 4, 1), (5, -4, -1), (0, -3, 0)],
                "jaw": [(-9, 0, 0), (-16, 0, 0), (-7, 0, 0)],
                "arm_left": [(19, 7, 7), (25, -6, 6), (28, 7, 9)],
                "elbow_left": [(25, 0, -3), (22, -2, -5), (28, 0, -4)],
                "hand_left": [(7, -5, 0), zero, zero],
                "arm_right": [(14, -13, -16), (63, -14, 8), (40, 32, 18)],
                "elbow_right": [(42, 1, 6), (20, 0, 0), (16, 4, 4)],
                "hand_right": [(-10, 0, -4), (8, 11, 9), (17, 16, 5)],
                "thigh_left": [(7, 0, 2), (-2, 0, 3), (3, 0, 1)],
                "shin_left": [(-8, 0, 0), (-13, 0, 0), (-7, 0, 0)],
                "thigh_right": [(-3, 0, -2), (17, 0, -3), (8, 0, -2)],
                "shin_right": [(-7, 0, 0), (-21, 0, 0), (-8, 0, 0)],
            }
            for bone_name, points in follow.items():
                rows.setdefault(bone_name, [zero] * 4).extend(points)
            positions += [(0, -.49, .48), (0, -.79, -1.64), (0, -.39, -.50)]
        for points in rows.values():
            points.append(zero)
        keyed(data, times, rows)
        track(data, "root", list(zip(times, positions + [zero])), "position")

    # The reach peaks are the authoritative contact ticks in KatakanEntity.Attack.
    sweep("swipe", (0, 4, 6, 9, 13), False)
    sweep("claws", (0, 5, 7, 11, 16, 18, 21, 24), True)

    data = clip("bite", 15)
    keyed(data, (0, 5, 8, 10, 15), {
        "pelvis": [zero, (2,0,0), (-12,0,0), (-7,0,0), zero],
        "chest": [zero, (5,0,0), (-35,0,1), (-20,1,0), zero],
        "neck": [zero, (-8,0,0), (-17,0,-1), (-5,0,0), zero],
        "head": [zero, (-4,0,0), (9,0,0), (3,0,0), zero],
        "jaw": [(-3,0,0), (-24,0,0), (8,0,0), (-4,0,0), (-2,0,0)],
        "arm_left": [zero, (26,4,12), (57,-12,12), (43,-7,6), zero],
        "arm_right": [zero, (23,-5,-12), (54,12,-12), (41,7,-6), zero],
        "elbow_left": [zero, (23,0,-2), (19,0,-8), (14,0,-4), zero],
        "elbow_right": [zero, (25,0,2), (23,0,8), (14,0,4), zero],
        "thigh_left": [zero, (6,0,1), (17,0,2), (10,0,1), zero],
        "thigh_right": [zero, (-2,0,-1), (-4,0,-2), (1,0,-1), zero],
        "shin_left": [zero, (-9,0,0), (-25,0,0), (-13,0,0), zero],
        "shin_right": [zero, (-6,0,0), (-11,0,0), (-8,0,0), zero],
    })
    track(data, "root", [(0,zero),(5,(0,-.40,.51)),(8,(0,-1.4,-1.55)),
                         (10,(0,-.72,-.50)),(15,zero)], "position")

    data = clip("charge", 18)
    keyed(data, (0, 4, 7, 9, 12, 14, 18), {
        "pelvis": [zero, (-4,0,1), (-9,2,1), (-11,-4,-2), (-10,-2,-1), (-6,0,0), zero],
        "chest": [zero, (-5,5,2), (-23,5,2), (-29,-8,-3), (-24,-5,-3), (-13,-2,-1), zero],
        "neck": [zero, (1,-3,0), (5,-3,0), (8,4,1), (6,3,0), (4,2,0), zero],
        "jaw": [(-2,0,0), (-9,0,0), (-16,0,0), (-20,0,0), (-16,0,0), (-7,0,0), (-2,0,0)],
        "arm_left": [zero, (14,8,16), (43,2,10), (79,-13,-7), (73,-18,-11), (36,-12,-7), zero],
        "arm_right": [zero, (19,-4,-10), (54,4,-7), (67,13,4), (67,18,8), (39,10,3), zero],
        "elbow_left": [zero, (39,0,-5), (31,0,-6), (16,-2,-4), (14,-3,-5), (19,0,-4), zero],
        "elbow_right": [zero, (30,0,4), (22,0,5), (19,2,4), (15,3,5), (19,0,4), zero],
        "thigh_left": [zero, (9,0,2), (23,1,3), (-11,0,2), (16,0,2), (7,0,1), zero],
        "thigh_right": [zero, (-5,0,-2), (-15,-1,-3), (23,0,-2), (-12,0,-2), (4,0,-1), zero],
        "shin_left": [zero, (-10,0,0), (-24,0,0), (-11,0,0), (-23,0,0), (-10,0,0), zero],
        "shin_right": [zero, (-7,0,0), (-9,0,0), (-24,0,0), (-11,0,0), (-8,0,0), zero],
    })
    track(data, "root", [(0,zero),(4,(0,-.9,.65)),(7,(0,-1.05,-.5)),(9,(0,-1.1,-1.3)),
                         (12,(0,-.92,-1.15)),(14,(0,-.45,-.20)),(18,zero)], "position")

    transform = clip("transform", 8)
    keyed(transform, (0, 3, 6, 8), {
        "pelvis": [zero, (-8,0,0), (-12,0,0), (-10,0,0)],
        "chest": [zero, (-14,0,0), (-29,0,-2), (-29,0,0)],
        "head": [zero, (3,0,0), (13,0,1), (15,0,0)],
        "jaw": [(-3,0,0), (-9,0,0), (-14,0,0), (-8,0,0)],
        "arm_left": [zero, (22,0,8), (47,7,-8), (53,8,-16)],
        "arm_right": [zero, (24,0,-8), (46,-7,8), (53,-8,16)],
        "elbow_left": [zero, (15,0,0), (55,0,-12), (59,0,-14)],
        "elbow_right": [zero, (16,0,0), (55,0,12), (59,0,14)],
    })
    track(transform, "root", [(0,(1,1,1)),(4,(1,1,1)),(6,(.67,.67,.67)),(8,(.29,.29,.29))], "scale")
    data = clip("return", 9)
    keyed(data, (0, 4, 9), {
        "pelvis": [(-10,0,0),(-8,0,0),zero],
        "chest": [(-30,0,0),(-22,0,2),zero],
        "head": [(13,0,0),(7,3,0),zero],
        "jaw": [(-16,0,0),(-12,0,0),(-3,0,0)],
        "arm_left": [(54,8,-16),(28,3,7),zero],
        "arm_right": [(54,-8,16),(27,-4,-7),zero],
        "elbow_left": [(52,0,-12),(19,0,-4),zero],
        "elbow_right": [(53,0,12),(18,0,4),zero],
    })
    track(data, "root", [(0,(.35,.35,.35)),(3,(.8,.8,.8)),(6,(1,1,1)),(9,(1,1,1))], "scale")

    data = clip("return_hurt", 12)
    keyed(data, (0, 4, 8, 12), {
        "pelvis": [(-10,0,0),(-14,5,-2),(-3,1,0),zero],
        "chest": [(-30,0,0),(-21,-14,8),(-9,-6,3),zero],
        "neck": [(4,0,0),(-7,11,-8),(-2,4,-2),zero],
        "jaw": [(-15,0,0),(-19,0,0),(-8,0,0),(-3,0,0)],
        "arm_left": [(54,8,-16),(22,6,16),(11,2,8),zero],
        "arm_right": [(54,-8,16),(30,-11,-19),(12,-4,-8),zero],
    })
    track(data, "root", [(0,(.35,.35,.35)),(4,(.89,.89,.89)),(6,(1,1,1)),(12,(1,1,1))], "scale")

    data = clip("hurt", 10)
    keyed(data, (0, 4, 10), {
        "chest": [zero,(9,-11,7),zero], "head": [zero,(-11,13,-8),zero],
        "jaw": [(-3,0,0),(-12,0,0),(-2,0,0)],
        "arm_left": [zero,(-18,0,7),zero], "arm_right": [zero,(-21,0,-7),zero],
    })
    data = clip("death", 20, hold=True)
    keyed(data, (0,4,10,20), {
        "root":[zero,(0,4,-14),(0,11,-58),(0,13,-88)],
        "chest":[zero,(15,0,0),(8,0,6),(3,0,5)],
        "jaw":[(-10,0,0),(-19,0,0),(-6,0,0),(-2,0,0)],
    })
    track(data, "root", [(0,zero),(4,(0,-.8,0)),(10,(0,-1.1,0)),(20,(0,7.0,0))], "position")


def bat_motion():
    data=clip("bat_fly",10,True)
    times=(0,2.5,5,7.5,10)
    keyed(data,times,{
        "body":[(-8,0,0),(-1,0,1),(7,0,0),(1,0,-1),(-8,0,0)],
        "head":[(7,0,0),(3,0,0),(-6,0,0),(0,0,0),(7,0,0)],
        **{f"wing_{side}":[(0,sign*y,sign*z) for y,z in ((0,-41),(4,-19),(8,39),(3,14),(0,-41))]
           for side,sign in (("left",1),("right",-1))},
        **{f"tip_{side}":[(0,sign*y,sign*z) for y,z in ((4,-15),(7,-25),(16,8),(11,27),(4,-15))]
           for side,sign in (("left",1),("right",-1))},
    })
    track(data,"body",[(0,(0,.30,0)),(2.5,(0,.10,0)),(5,(0,-.42,0)),(7.5,(0,-.15,0)),(10,(0,.30,0))],"position")


def export(form):
    def uid(key):
        return str(uuid5(NAMESPACE_URL, f"witchersbestiary:{form}/" + key))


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
        title = "animation.katakan." + name
        animations[title] = details
        animators = {}
        for key, channels in details["bones"].items():
            frames = []
            for channel, points in channels.items():
                for time, value in points.items():
                    assert 0 <= float(time) <= details["animation_length"]
                    coordinates = reflect_rotation(value) if channel == "rotation" else value if channel == "scale" else reflect(value)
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
          "name": form.replace("_", " ").title(), "model_identifier": form, "visible_box": [5, 5, 1.7] if form == "katakan" else [4, 4, 1],
          "resolution": {"width": SIZE, "height": SIZE}, "elements": elements, "outliner": [groups["root"]],
          "textures": [{"id": "0", "uuid": uid("texture"), "name": form+".png", "mode": "bitmap",
                        "width": SIZE, "height": SIZE, "uv_width": SIZE, "uv_height": SIZE,
                        "source": "data:image/png;base64," + base64.b64encode(atlas).decode("ascii")}],
          "animations": bb_animations}
    geometry = {"format_version": "1.12.0", "minecraft:geometry": [{
        "description": {"identifier": "geometry."+form, "texture_width": SIZE, "texture_height": SIZE,
                        "visible_bounds_width": 6 if form == "katakan" else 4,
                        "visible_bounds_height": 6 if form == "katakan" else 4,
                        "visible_bounds_offset": [0, 2 if form == "katakan" else 1, 0]},
        "bones": [{k: v for k, v in data.items() if v != []} for data in bones.values()]}]}


    outputs = {
        ASSETS / f"geo/{form}.geo.json": encoded(geometry),
        ASSETS / f"textures/entity/{form}.png": atlas,
        ART / f"{form}.bbmodel": encoded(bb),
    }
    print(f"{form}: {len(elements)} cubes, {len(bones)} bones, {len(clips)} clips")
    return outputs, animations


def encoded(document):
    formatted = json.dumps(document, indent=2)
    vector = r"\[\s*(-?\d+(?:\.\d+)?(?:,\s*-?\d+(?:\.\d+)?)*)\s*\]"
    return (re.sub(vector, lambda match: "[" + " ".join(match[1].split()) + "]", formatted) + "\n").encode()




def scale_beast_geometry():
    # Scale the actual rig so the in-game and editable models have identical proportions.
    def scaled(point):
        return [round(v * BEAST_SCALE, 4) for v in point]
    for group in bones.values():
        group["pivot"] = scaled(group["pivot"])
        for cube in group["cubes"]:
            for key in ("origin", "size", "pivot"):
                if key in cube:
                    cube[key] = scaled(cube[key])
    for clip_data in clips.values():
        for channels in clip_data["bones"].values():
            if "position" in channels:
                channels["position"] = {t: scaled(v) for t, v in channels["position"].items()}


def main():
    global texture, rng, u_cursor, v_cursor, row_height
    build_beast()
    beast_motion()
    scale_beast_geometry()
    beast, animations = export("katakan")
    bones.clear()
    labels.clear()
    clips.clear()
    texture = Image.new("RGBA", (SIZE, SIZE))
    rng = random.Random(239)
    u_cursor = v_cursor = row_height = 1
    build_bat()
    bat_motion()
    bat, bat_animations = export("katakan_bat")
    outputs = beast | bat | {
        ASSETS / "animations/katakan.animation.json": encoded({
            "format_version": "1.8.0", "animations": animations | bat_animations,
        }),
    }
    for path, payload in outputs.items():
        if "--check" in sys.argv:
            assert path.read_bytes() == payload, path
        else:
            path.parent.mkdir(parents=True, exist_ok=True)
            path.write_bytes(payload)


if __name__ == "__main__":
    main()
