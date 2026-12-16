"""Generate the Griffin's GeckoLib assets and matching editable Blockbench project."""
import base64
import copy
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
ART = ROOT / "art_source/griffin"
SIZE = 512
FACES = ("north", "south", "east", "west", "up", "down")
HINDQUARTERS_SHIFT = 9.0
TILE = 24
CELL = TILE * 4
PALETTE = {
    "hide": (126, 79, 47), "dark hide": (94, 53, 36), "tawny": (155, 104, 58),
    "chest": (157, 125, 88), "ivory": (213, 191, 151), "mane": (63, 39, 34),
    "rufous": (135, 68, 44), "coverts": (100, 58, 43), "barred": (167, 133, 90),
    "pinion": (55, 39, 39), "talon": (47, 40, 45), "beak": (170, 115, 49),
    "mouth": (94, 35, 42), "tongue": (171, 67, 78), "eye": (248, 158, 29),
    "socket": (42, 24, 22), "down": (186, 155, 115), "sienna": (116, 56, 38),
    "gullet": (29, 11, 20), "enamel": (215, 178, 120), "scale": (186, 129, 65),
    "lip": (61, 31, 34), "slate": (95, 70, 62), "crown": (114, 76, 52),
}
CELLS = {name: ((i % 5) * CELL, (i // 5) * CELL) for i, name in enumerate(PALETTE)}
rng = random.Random(723022)
texture = Image.new("RGBA", (SIZE, SIZE))
feather_materials = {"mane", "chest", "ivory", "rufous", "coverts", "barred",
                     "pinion", "down", "sienna", "slate", "crown"}

for material, rgb in PALETTE.items():
    ox, oy = CELLS[material]
    for y in range(CELL):
        for x in range(CELL):
            u, v = x % TILE, y % TILE
            center = abs(u - 11.5)
            shade = rng.choice((-4, -2, 0, 0, 2, 4))
            if material in feather_materials:
                # Quill, radial barbs and alternating pigments continue across each feather.
                shade += int(13 - center * 1.4) + (7 if (v - int(center * .65)) % 5 < 2 else -3)
                shade += 10 if center < 1.5 else 0
                if material in {"barred", "down"}:
                    shade += 13 if (v + x // TILE * 2 - int(center * .25)) % 14 < 8 else -13
                shade -= max(0, v - 19) * 2
            elif material in {"hide", "dark hide", "tawny"}:
                shade += (x * 11 + y // 2 * 7) % 11 - 5
                shade += 4 if (v + u // 5) % 9 < 5 else -3
            elif material == "scale":
                edge = abs((u + 3 * (v // 5 % 2)) % 7 - 3)
                shade += -15 if v % 5 < 1 or edge == 3 else 9
            elif material in {"mouth", "tongue", "gullet"}:
                shade += int(10 - center * 1.15) + (9 if (v + int(center)) % 6 == 0 else 0)
                if material == "tongue" and center < 1.5:
                    shade -= 21
            elif material in {"beak", "enamel", "talon"}:
                shade += (12 - v) + (u % 5 if material == "talon" else 0)
            if material == "eye":
                radius = math.hypot((u - 11.5) / 11.5, (v - 11.5) / 11.5)
                pupil = ((u - 11.5) / 6.8)**2 + ((v - 11.5) / 7.6)**2
                if (u - 8)**2 + (v - 7)**2 <= 5:
                    color = (255, 237, 185)
                elif pupil <= 1:
                    color = (22, 13, 15)
                elif radius >= 1:
                    color = (74, 38, 22)
                else:
                    glow = int(34 * (1 - radius) + 8 * math.cos(12 * math.atan2(v - 11.5, u - 11.5)))
                    brow_shadow = max(0, 8-v)*5
                    color = (min(253, 218 + glow)-brow_shadow, 132 + glow-brow_shadow, 30 + glow // 2)
                texture.putpixel((ox + x, oy + y), (*color, 255))
                continue
            texture.putpixel((ox + x, oy + y), tuple(max(0, min(255, c + shade)) for c in rgb) + (255,))

bones = {}
labels = {}
clips = {}


def bone(name, pivot, parent=None):
    bones[name] = {"name": name, "pivot": pivot, "cubes": []}
    if parent:
        bones[name]["parent"] = parent


def part(group, label, center, size, material, rotation=None, pivot=None, faces=None):
    origin = [round(c - d / 2, 3) for c, d in zip(center, size)]
    uv = {}
    for i, side in enumerate(FACES):
        color = (faces or {}).get(side, material)
        x, y = CELLS[color]
        uv[side] = {"uv": [x + (i % 4) * TILE, y + (i // 4) * TILE], "uv_size": [TILE, TILE]}
    cube = {"origin": origin, "size": size, "uv": uv}
    if rotation:
        cube.update(rotation=rotation, pivot=pivot or center)
    labels[group, len(bones[group]["cubes"])] = label
    bones[group]["cubes"].append(cube)


def shaft(group, label, start, end, width, depth, material, overlap=0):
    """A volume along its anatomical axis, with joint overlap at both ends."""
    dx, dy, dz = [b-a for a,b in zip(start,end)]
    length = math.sqrt(dx*dx + dy*dy + dz*dz)
    pitch = math.degrees(math.atan2(dy, math.hypot(dx,dz)))
    yaw = math.degrees(math.atan2(dx,dz))
    center = [(a+b)*.5 for a,b in zip(start,end)]
    part(group,label,center,[width,depth,round(length+overlap,3)],material,
         [round(pitch,3),round(yaw,3),0])


def feather(group, label, start, end, width, thickness, material, tip_material=None):
    # A broad vane narrows to a beveled, slightly stepped tip. Both pieces are solid.
    joint = [a+(b-a)*.72 for a,b in zip(start,end)]
    shaft(group,label,start,joint,width,thickness,material,.40)
    shaft(group,label+" tip",joint,end,width*.61,thickness*.78,tip_material or material,.52)


def mass(group, label, center, size, material, roll=0, highlight=None):
    # Two interlocking cross sections bevel the side walls without adding surface plates.
    w,h,d = size
    part(group,label,center,[w*.81,h,d*.89],material,[0,0,roll] if roll else None)
    part(group,label+" flanks",center,[w,h*.78,d*.84],material,[0,0,roll] if roll else None)
    part(group,label+" taper",center,[w*.69,h*.75,d],highlight or material,[0,0,roll+19])


bone("root", [0, 0, 0])
bone("body", [0, 24, 7], "root")
bone("pelvis", [0, 23, 16], "body")
bone("chest", [0, 28.5, -5], "body")
bone("breast", [0, 24, -13], "chest")
bone("neck", [0, 29, -10], "chest")
bone("neck_upper", [0, 34.8, -17.8], "neck")
bone("look", [0, 36.3, -22], "neck_upper")
bone("head", [0, 36.3, -22], "look")
bone("jaw", [0, 33.8, -24.1], "head")
bone("mane", [0, 35.3, -15], "neck_upper")

mass("body","rib barrel",[0,24.2,2.6],[17.1,15.8,21.4],"dark hide",highlight="hide")
mass("body","drawn waist",[0,23.65,13.2],[12.75,12.25,22.9],"hide",highlight="tawny")
shaft("body","dorsal arch",[0,30.1,-3],[0,29.15,19.5],10.65,5.9,"sienna",4.9)
shaft("body","sloped lumbar bridge",[0,28.7,14.8],[0,25.15,25.8],11.35,7.7,"hide",3.4)
shaft("body","abdominal tuck",[0,18.2,7.1],[0,21.9,24.3],10.6,5.5,"tawny",6.15)
mass("pelvis","sacrum",[0,23,17.5],[13.1,13.3,13.9],"hide",highlight="tawny")
mass("chest","sternum and ribs",[0,25.9,-6.9],[19.7,18.4,16.8],"chest",highlight="coverts")
mass("chest","dorsal shoulder girdle",[0,31.6,-4.2],[17.9,11.5,14.2],"mane",highlight="sienna")
shaft("breast","rounded keel",[0,18,-10.4],[0,31,-15.6],11.8,6.4,"down",3)
shaft("neck","lower neck",[0,28,-8.8],[0,34.8,-17.8],10.5,9.7,"chest",5)
shaft("neck_upper","upper neck",[0,34.8,-16.8],[0,36.1,-21.9],8.9,8.8,"mane",4)
shaft("neck_upper","feathered throat",[0,31.7,-14.6],[0,33,-21.0],8.0,5.4,"down",2.1)

mass("head","sloped skull",[0,37.1,-23.2],[11.1,7.25,10.2],"mane",highlight="crown")
shaft("head","upper nasal bridge",[0,37.1,-25.6],[0,35.8,-30.3],6.5,3.1,"beak",2)
shaft("head","upper bill ridge",[0,35.9,-28.7],[0,35.65,-33.9],5.85,2.85,"talon",1)
shaft("head","upper hook crown",[0,36,-32.7],[0,34.6,-35.35],4.0,2.55,"talon",.55)
shaft("head","upper hook point",[0,34.85,-35.1],[0,32.85,-34.9],2.55,1.34,"talon",.50)

# The shell has two ribs and a palate under the snout; the gullet is recessed behind the hinge.
part("head","ridged palate",[0,34.62,-28.7],[6.15,1.45,9.65],"mouth")
part("head","recessed pharynx",[0,33.4,-22.9],[5.75,5.35,2.65],"gullet",[9,0,0])
part("head","soft palate",[0,35.57,-23.9],[6.15,1.15,5.4],"mouth",[-9,0,0])
part("jaw","hinge base",[0,33.5,-24.1],[5.3,2.8,3.8],"mouth",[4,0,0])
part("jaw","mandibular floor",[0,32.68,-28.3],[7.55,1.75,9.9],"lip",[1,0,0])
shaft("jaw","lower bill taper",[0,32.83,-30.7],[0,33.33,-33.75],5.3,1.55,"talon",1)
part("jaw","tongue root",[0,33.73,-25.5],[4.15,1.37,4.9],"tongue",[-4,0,0])
shaft("jaw","raised tongue",[0,33.9,-26.4],[0,34.15,-31.25],3.45,1.05,"tongue",.9)
shaft("jaw","tongue tip",[0,34.13,-30.9],[0,33.86,-32.15],2.4,.82,"tongue",.4)

for side, sign in (("left", -1), ("right", 1)):
    def at(x, y, z):
        return [sign * x, y, z]

    eye_face = "west" if sign > 0 else "east"
    lid = "lid_" + side
    # The outer side face looks 46 degrees forward. Its artwork is the same on either side.
    eye_angle = sign * 46
    eye_center = at(5.0,36.77,-28.39)
    bone(lid,at(5.29,37.92,-28.70),"head")
    part("head","dark orbital rim",at(4.77,36.78,-28.10),[1.72,2.83,4.20],"socket",[0,eye_angle,0])
    part("head","amber iris and pupil",eye_center,[1.67,2.18,3.55],"socket",
         [0,eye_angle,0],faces={eye_face:"eye"})
    part(lid,"upper eyelid",at(5.63,36.80,-29.04),[.21,2.30,3.64],"crown",[0,eye_angle,0])
    shaft("head","slanted ivory brow",at(4.64,37.53,-30.71),at(6.49,38.45,-26.68),
          1.68,1.13,"ivory",.54)
    shaft("head","facial cheek ridge",at(3.7,34.9,-28.76),at(5.35,35.9,-23.02),2.1,2.65,"down",1)
    part("head","nostril",at(3.21,36.03,-30.25),[.31,.61,1.26],"socket",[10,-sign*16,0])
    shaft("head","quadrate joint",at(4.1,36.48,-23.2),at(4.11,32.72,-23.82),2.9,3.1,"crown",1.2)
    shaft("head","upper gum rail",at(2.3,34.45,-33),at(3.38,34.63,-24.5),1.39,1.4,"mouth",.66)
    part("head","fixed inner cheek",at(3.58,33.92,-23.24),[1.6,3.75,4.3],"mouth",[0,-sign*13,0])
    part("jaw","rotating condyle",at(3.23,33.6,-24.08),[2.13,2.9,3.62],"beak",[0,-sign*9,0])
    shaft("jaw","mandibular ramus",at(3.32,33.2,-23.97),at(2.37,32.98,-33.05),1.7,2.0,"beak",1.05)
    shaft("jaw","inner mouth wall",at(3.25,34.02,-24.56),at(2.24,33.81,-32.32),1.03,1.6,"mouth",.78)
    for i in range(3):
        z = -31.8 + i*2.1
        x = 2.53+i*.24
        shaft("head","curved upper tooth",at(x,34.52,z),at(x-.1,33.34+i*.23,z+.49),
              .72-i*.09,.68-i*.09,"enamel",.25)
    for i in range(2):
        shaft("jaw","lower tooth",at(3.04,34.04,-29.89+i*2.65),
              at(2.9,34.94-i*.15,-29.52+i*2.65),.65,.68,"enamel",.22)

    for i in range(5):
        feather("head","crown plume",at(.82+i*.80,39.65-i*.34,-26.36+i*.31),
                at(1.68+i*1.13,42.2-i*.46,-17.4+i*.43),1.92,1.03,
                "crown" if i<2 else "mane","pinion")
        feather("head","cheek plumage",at(4.07+i*.25,35.83+i*.56,-27.4+i*.44),
                at(5.47+i*.38,34.73+i*.40,-20.65+i*.71),1.94,1.18,
                "ivory" if i<3 else "down","down")
    for i in range(6):
        feather("mane","upper hackle",at(1.0+i*.81,38.59-i*.67,-20.5+i*.48),
                at(2.0+i*.99,40.2-i*1.21,-10.0+i*.51),2.8,1.48,
                ("mane","rufous","crown")[i%3],"pinion" if i<3 else "sienna")
        feather("neck","lower hackle",at(3.7+i*.37,34.2-i*.94,-16.85+i*.77),
                at(6.05+i*.51,29.5-i*.88,-5.1+i*.77),3.21,1.49,
                ("sienna","rufous","coverts")[i%3],"mane")
    for row in range(3):
        for i in range(3):
            x = .9+i*2.20
            y = 32.6-row*4.55-i*.64
            z = -20.7+row*1.99+i*.54
            feather("breast","overlapping bib feather",at(x,y,z),at(x+.77,y-7.3+i*.65,z+1.65),
                    2.96,1.29,("ivory","down","chest")[row],"down" if row<2 else "coverts")

    front, fore, paw = (f"{prefix}_{side}" for prefix in ("front","forearm","front_paw"))
    hind, hock, heel = (f"{prefix}_{side}" for prefix in ("hind","hock","hind_paw"))
    bone(front,at(7.5,28,-7.4),"chest")
    bone(fore,at(9.4,14.25,-5.7),front)
    bone(paw,at(10.7,3.75,-12.65),fore)
    bone(hind,at(6.0,23.7,15.95),"pelvis")
    bone(hock,at(8.15,13,10.90),hind)
    bone(heel,at(9.0,3.55,17.25),hock)
    mass(front,"rotator and deltoid",at(8.75,24,-7.1),[8.9,13.75,10.5],"rufous",
         roll=sign*9,highlight="coverts")
    shaft(front,"upper arm and elbow",at(8.65,23,-7.7),at(9.40,14.25,-5.7),5.85,6.15,"chest",3)
    shaft(fore,"flared forearm",at(9.4,14.4,-5.65),at(10.45,7.6,-9.85),5.6,5.8,"scale",3)
    shaft(fore,"tapered wrist",at(10.43,8.58,-9.72),at(10.7,3.75,-12.67),4.0,4.2,"beak",2.9)
    mass(paw,"forefoot pad",at(10.7,2.35,-12.9),[7.7,4.15,6.5],"scale")
    mass(hind,"powerful haunch",at(6.95,20.35,16),[9.1,13.9,12.8],"hide",highlight="tawny")
    shaft(hind,"sloping thigh",at(7.1,21.7,16.4),at(8.15,13,10.9),6.6,7.0,"tawny",3.65)
    shaft(hock,"calf",at(8.15,13.2,10.9),at(8.7,7.45,16.62),5.0,5.3,"hide",2.3)
    shaft(hock,"hock tendon",at(8.7,8.6,16.55),at(9,3.55,17.25),3.65,4.3,"dark hide",1.9)
    mass(heel,"hind foot pad",at(9,2.0,16.94),[6.1,3.8,6.8],"tawny")
    for i in range(4):
        x = 10.7+(i-1.5)*1.52
        spread = (i-1.5)*.9
        z = -17.52+abs(i-1.5)*.82
        digit = f"fore_digit_{side}_{i}"
        bone(digit,at(x,2.55,-14.3),paw)
        shaft(digit,"spread digit",at(x,2.55,-14.3),at(x+spread,1.69,z),2.02,1.94,"scale",.66)
        shaft(digit,"arched claw",at(x+spread,1.95,z+.17),at(x+spread,1.75,z-1.61),1.38,1.58,"talon",.38)
        shaft(digit,"hook point",at(x+spread,1.82,z-1.45),at(x+spread,.40,z-2.45),.90,.97,"talon",.35)
        xh = 9+(i-1.5)*1.34
        digit = f"hind_digit_{side}_{i}"
        bone(digit,at(xh,2.02,15.35),heel)
        shaft(digit,"hind digit",at(xh,2.02,15.35),at(xh+spread*.45,1.10,13.5+abs(spread)*.5),
              1.57,1.59,"tawny",.66)
        shaft(digit,"hind claw",at(xh+spread*.45,1.21,13.6+abs(spread)*.5),
              at(xh+spread*.45,.45,12.3+abs(spread)*.5),.96,.9,"talon",.30)
    for i in range(5):
        feather(front,"shoulder covert",at(7.2+i*.64,29-i*.94,-11.8+i*1.01),
                at(10.1+i*.57,19.95-i*.79,-9.7+i*1.37),3.01,1.49,
                ("sienna","rufous","barred","down","chest")[i])
        feather(fore,"gauntlet feather",at(8.68+i*.46,14.45,-8.61+i*.95),
                at(9.7+i*.43,8.8,-10.25+i*.78),2.31,1.1,"ivory" if i<3 else "down")

    wing, elbow, wrist = (f"{prefix}_{side}" for prefix in ("wing","wing_fore","wing_tip"))
    shoulder_at, elbow_at, wrist_at = at(7.65,32.0,-4.3),at(23.5,35.8,-7.1),at(40.4,35.0,-4.2)
    bone(wing,shoulder_at,"chest")
    bone(elbow,elbow_at,wing)
    bone(wrist,wrist_at,elbow)
    mass(wing,"scapular shoulder",at(10.55,32.83,-3.35),[11.74,9.7,13.65],"mane",
         roll=sign*10,highlight="sienna")
    shaft(wing,"humerus and leading edge",shoulder_at,elbow_at,9.85,5.8,"coverts",3.4)
    shaft(elbow,"radius and leading edge",elbow_at,wrist_at,8.4,4.65,"sienna",3.35)
    shaft(wrist,"arched outer spar",wrist_at,at(50.8,32.72,1.65),6.65,3.6,"coverts",2.6)
    shaft(wrist,"tapered outer spar",at(49.5,33.02,.8),at(57.05,30.9,6.45),4.7,2.7,"mane",2.1)

    wing_fans = (
        (wing, [(8.8+i*2.5,32.3+i*.59,-5.3-i*.24,12.1+i*3.17,28.4+i*.39,17.5+i*.77)
                for i in range(7)], 4.64, "barred"),
        (elbow, [(24.0+i*2.62,35.42-i*.12,-6.81+i*.39,31.9+i*3.16,29.9-i*.48,23.4+i*.19)
                 for i in range(7)], 4.85, "slate"),
        (wrist, [(40.8+i*2.19,34.85-i*.58,-3.71+i*1.19,50.4+i*2.95,27.95-i*.70,24.25-i*1.96)
                 for i in range(7)], 4.72, "pinion"),
    )
    for group, fan, width, material in wing_fans:
        for i, (x,y,z,tx,ty,tz) in enumerate(fan):
            feather(group,"flight feather",at(x,y-.58,z),at(tx,ty,tz),width,1.55,material,
                    "slate" if group==elbow and i<3 else "pinion")
            feather(group,"greater covert",at(x-.17,y+1.73,z-.38),
                    at(x+(tx-x)*.69,y+(ty-y)*.72+1.35,z+(tz-z)*.70),width*.93,1.54,
                    ("barred","down","barred")[i%3] if group!=wrist else "coverts",
                    "barred" if group!=wrist else "slate")
            shaft(group,"median covert",at(x-.35,y+2.87,z-.16),
                    at(x+(tx-x)*.50,y+(ty-y)*.38+2.63,z+(tz-z)*.45),width*.87,1.40,
                    ("coverts","rufous","sienna")[i%3])
            # A second color band is visible from below when the wings are lifted.
            shaft(group,"underwing covert",at(x-.1,y-2.08,z+.31),
                    at(x+(tx-x)*.67,y+(ty-y)*.65-1.39,z+(tz-z)*.61),width*.85,1.10,
                    "down" if group!=wrist else "barred",.25)

# Every moving joint is buried in both adjoining volumes. Tail motion begins inside the sacrum.
root_at, middle_at, tip_at = [0,23.9,21.15],[0,20.65,35.15],[0,20.9,48.3]
bone("tail_turn",root_at,"pelvis")
bone("tail_base",root_at,"tail_turn")
bone("tail_mid",middle_at,"tail_base")
bone("tail_tip",tip_at,"tail_mid")
mass("tail_base","embedded saddle of the tail",root_at,[7.35,6.5,8.75],"dark hide",highlight="hide")
shaft("tail_base","muscular tail base",[0,23.75,21.02],[0,21.88,29.46],4.97,4.91,"hide",3.8)
shaft("tail_base","taper approaching first joint",[0,22.15,27.75],middle_at,3.77,3.71,"tawny",3.4)
shaft("tail_mid","tapered tail",[0,20.65,34.7],[0,20.37,42],3.06,2.84,"tawny",2.83)
shaft("tail_mid","tail tendon",[0,20.37,40.35],tip_at,2.30,2.20,"dark hide",2.6)
mass("tail_tip","feather brush root",[0,20.8,50.81],[4.12,3.52,8.6],"mane")
for i in range(-3,4):
    feather("tail_tip","fanned terminal plume",[i*.49,21.95-abs(i)*.46,47.85+abs(i)*.52],
            [i*1.9,17.5+abs(i)*1.03,65-abs(i)*2.32],2.75-abs(i)*.18,1.42,
            "rufous" if abs(i)%2 else "mane","pinion")


rear = {"pelvis"}
for name, data in bones.items():
    if data.get("parent") in rear:
        rear.add(name)
    if name not in rear:
        continue
    data["pivot"] = [*data["pivot"][:2], round(data["pivot"][2] + HINDQUARTERS_SHIFT, 3)]
    for cube in data["cubes"]:
        for key in ("origin", "pivot"):
            if key in cube:
                cube[key] = [*cube[key][:2], round(cube[key][2] + HINDQUARTERS_SHIFT, 3)]


def clip(name, ticks, loop=False):
    clips[name] = {"animation_length": ticks / 20, "loop": loop, "bones": {}}
    return clips[name]["bones"]


def track(animation, name, points, channel="rotation"):
    animation.setdefault(name, {})[channel] = {
        f"{tick / 20:g}": value for tick, value in sorted(points.items())
    }


def pose(animation, frames):
    for name, points in frames.items():
        track(animation, name, points)


def tail(animation, frames):
    for index, name in enumerate(("tail_base", "tail_mid", "tail_tip")):
        track(animation, name, {tick: angles[index] for tick, angles in frames.items()})


def wings(animation, frames):
    """Frames contain pitch, inward fold, and downward roll for each joint."""
    for side, sign in (("left", -1), ("right", 1)):
        for index, prefix in enumerate(("wing", "wing_fore", "wing_tip")):
            track(animation, f"{prefix}_{side}", {
                t: [frame[index][0], sign*frame[index][1], -sign*frame[index][2]]
                for t, frame in frames.items()
            })


folded = ([3, -57, -34], [2, -21, -18], [3, -15, -4])
open_wings = ([-3, 0, 1], [-1, 2, 6], [2, 5, -8])
raised = ([-6, -1, 34], [-5, 1, 7], [0, 2, -19])
downstroke = ([7, 3, -40], [3, -4, -12], [5, -4, 21])
tucked = ([-9, -20, -24], [6, -39, -3], [0, -19, 8])

idle = clip("idle", 76, True)
wings(idle, {0: folded, 20: ([2,-55,-31],[2,-22,-17],[4,-16,-3]), 47: folded, 76: folded})
pose(idle, {
    "chest": {0:[0,0,0], 19:[-1.2,0,-.6], 42:[.4,0,.5], 76:[0,0,0]},
    "neck": {0:[0,0,0], 19:[-2,-2,0], 42:[1,3,0], 76:[0,0,0]},
    "neck_upper": {0:[0,0,0], 22:[-1.7,1,0], 49:[2,-1.5,.8], 76:[0,0,0]},
    "head": {0:[0,0,0], 26:[1,-5,1], 52:[-1,3,-1], 76:[0,0,0]},
    "jaw": {0:[0,0,0], 22:[1.1,0,0], 45:[0,0,0], 76:[0,0,0]},
    "mane": {0:[0,0,0], 25:[2,0,0], 51:[-1,0,0], 76:[0,0,0]},
})
low_tail = ([-17,-2,0],[-9,4,0],[12,-4,0])
tail(idle, {
    0: low_tail,
    13: ([-18,-7,0],[-10,3,0],[12,4,-3]),
    29: ([-15,2,0],[-11,-5,2],[11,7,1]),
    47: ([-17,8,0],[-8,-3,-2],[10,-8,2]),
    61: ([-18,1,0],[-10,7,0],[11,-1,-1]),
    76: low_tail,
})

rage = clip("rage_idle", 48, True)
for key, channels in copy.deepcopy(idle).items():
    rage[key] = {channel:{f"{float(time)*48/76:.5g}":value for time,value in points.items()}
                 for channel, points in channels.items()}
track(rage, "head", {0:[7,0,0],13:[9,-3,0],28:[6,4,0],48:[7,0,0]})
track(rage, "jaw", {0:[5,0,0],14:[10,0,0],31:[5,0,0],48:[5,0,0]})

for name, length, amplitude in (("walk", 28, 17), ("run", 16, 28), ("fly", 16, 0), ("glide", 32, 0)):
    moving = clip(name, length, True)
    quarter = length / 4
    if amplitude:
        track(moving, "pelvis", {0:[0,0,0],quarter:[-2,4,-2],3*quarter:[2,-4,2],length:[0,0,0]})
        track(moving, "body", {0:[0,0,0],quarter:[0,.75,0],2*quarter:[0,0,0],
                               3*quarter:[0,.75,0],length:[0,0,0]}, "position")
        wings(moving, {0:folded, quarter:([4,-54,-30],[2,-23,-18],[3,-17,-5]), length:folded})
        for side, sign in (("left", 1), ("right", -1)):
            for limb, direction in (("front_paw", 1), ("hind_paw", -1)):
                track(moving, f"{limb}_{side}", {
                    quarter*i: [round(-amplitude*.32*sign*direction*math.sin(i*math.pi/2), 2),0,0]
                    for i in range(5)
                })
            for limb, bias, phase in (("front", 0, 0), ("hind", -5, 2)):
                angles = [round(bias + amplitude * sign * math.sin((i+phase)*math.pi/2)) for i in range(5)]
                track(moving, f"{limb}_{side}", {quarter*i:[v,0,0] for i,v in enumerate(angles)})
            for limb, offset in (("forearm", 0), ("hock", 2)):
                track(moving, f"{limb}_{side}", {
                    quarter*i: [max(0, v) * .65,0,0] for i, v in enumerate(
                        [round(amplitude*sign*math.cos((i+offset)*math.pi/2)) for i in range(5)])
                })
    else:
        wings(moving, {0:open_wings, quarter:raised if name=="fly" else open_wings,
                       3*quarter:downstroke if name=="fly" else ([1,1,-12],[2,0,7],[1,2,5]),
                       length:open_wings})
        for side in ("left", "right"):
            for limb, held, flex in (
                ("front",68,73), ("forearm",-135,-142), ("front_paw",26,30),
                ("hind",89,95), ("hock",-51,-61), ("hind_paw",13,16),
            ):
                track(moving, limb+"_"+side, {0:[held,0,0],2*quarter:[flex,0,0],length:[held,0,0]})
    track(moving, "body", {0:[0,0,0],quarter:[3,0,2],3*quarter:[-3,0,-2],length:[0,0,0]})
    track(moving, "neck", {0:[1,0,0],quarter:[-3,0,0],3*quarter:[2,0,0],length:[1,0,0]})
    track(moving, "neck_upper", {0:[0,0,0],quarter:[1,-3,0],3*quarter:[-1,2,0],length:[0,0,0]})
    if amplitude:
        height = -12 if name == "walk" else -4
        swing = 8 if name == "walk" else 13
        tail(moving, {
            0: ([height,0,0],[-5,-swing,0],[5,-5,2]),
            quarter: ([height+4,swing,0],[-6,1,0],[8,-9,0]),
            2*quarter: ([height,0,0],[-5,swing,0],[5,5,-2]),
            3*quarter: ([height-2,-swing,0],[-6,-1,0],[7,9,0]),
            length: ([height,0,0],[-5,-swing,0],[5,-5,2]),
        })
    else:
        tail(moving, {
            0: ([3,0,0],[-3,-3,0],[4,-4,0]),
            quarter: ([5,5,0],[-1,2,0],[5,-1,0]),
            3*quarter: ([0,-5,0],[1,3,0],[2,5,0]),
            length: ([3,0,0],[-3,-3,0],[4,-4,0]),
        })

bite = clip("bite", 28)
wings(bite, {0: folded, 8:tucked, 15:folded, 28:folded})
pose(bite, {
    "body": {0:[0,0,0], 6:[-6,0,0], 11:[9,0,0], 17:[3,0,0], 28:[0,0,0]},
    "neck": {0:[0,0,0], 8:[-19,0,0], 11:[18,0,0], 16:[6,0,0], 28:[0,0,0]},
    "neck_upper": {0:[0,0,0], 8:[-10,0,0], 11:[8,0,0], 17:[3,0,0], 28:[0,0,0]},
    "head": {0:[0,0,0], 8:[-11,0,0], 11:[-8,0,0], 16:[-3,0,0], 28:[0,0,0]},
    "jaw": {0:[0,0,0], 5:[8,0,0], 9:[43,0,0], 10:[26,0,0], 11:[0,0,0], 28:[0,0,0]},
})
tail(bite, {0:low_tail, 7:([-4,-9,0],[-8,2,0],[9,4,0]),
            11:([6,11,0],[-5,-6,0],[1,-9,0]),
            18:([-8,2,0],[-7,7,0],[8,-4,0]), 28:low_tail})
track(bite, "neck", {0:[0,0,0], 7:[0,1,1], 11:[0,-1,-4], 14:[0,-.5,-2], 28:[0,0,0]}, "position")

claw = clip("claw_attack", 23)
wings(claw, {0:folded, 5:tucked, 10:folded, 15:tucked, 23:folded})
pose(claw, {
    "body": {0:[0,0,0], 4:[-5,-10,5], 7:[7,12,-5], 13:[-6,11,-5], 18:[7,-11,5], 23:[0,0,0]},
    "front_left": {0:[0,0,0], 4:[38,0,9], 7:[-36,0,-2], 12:[0,0,0], 23:[0,0,0]},
    "front_right": {0:[0,0,0], 11:[0,0,0], 15:[38,0,-9], 18:[-36,0,2], 23:[0,0,0]},
    "forearm_left": {0:[0,0,0], 4:[28,0,0], 7:[-12,0,0], 12:[0,0,0]},
    "forearm_right": {0:[0,0,0], 15:[28,0,0], 18:[-12,0,0], 23:[0,0,0]},
    "neck_upper": {0:[0,0,0], 4:[-12,-6,0], 7:[9,8,0], 15:[-12,5,0], 18:[9,-8,0], 23:[0,0,0]},
})
tail(claw, {0:low_tail, 7:([1,-12,0],[-5,-14,0],[7,3,0]),
            13:([-5,0,0],[-9,-4,0],[10,-12,0]),
            18:([3,13,0],[-5,16,0],[6,-2,0]), 23:low_tail})

for name, first, start_angle, step, spin, attacking in (
    ("sweep_left", 7, 24, 22, False, "left"), ("sweep_right", 7, 24, 22, False, "right"),
    ("wing_spin", 9, 70, 23, True, "left"), ("wing_spin_right", 9, 70, 23, True, "right"),
):
    duration = 20 if spin else 19
    sweep = clip(name, duration)
    opposite = "right" if attacking=="left" else "left"
    sign = -1 if attacking=="left" else 1
    turn = lambda angle: -sign * (angle - 90) * (.63 if spin else .43)
    track(sweep, "body", {0:[0,0,0],first-3:[-3,-sign*13,sign*6],
          **{first+i:[4+i*.8,turn(start_angle+i*step),-sign*(5+i)] for i in range(5)},
          first+6:[3,turn(start_angle+4*step)*.7,-sign*3], duration:[0,0,0]})
    for index, prefix in enumerate(("wing","wing_fore","wing_tip")):
        neutral = folded[index]
        track(sweep, f"{prefix}_{opposite}", {
            0:[neutral[0],-sign*neutral[1],sign*neutral[2]],
            first-2:[-5,sign*(22-index*5),-sign*(15-index*5)],
            first+2:[2,sign*(10-index*2),-sign*(7-index*3)],
            duration:[neutral[0],-sign*neutral[1],sign*neutral[2]],
        })
        values = {
            0:[neutral[0],sign*neutral[1],-sign*neutral[2]],
            first-3:[-10,sign*(18+index*4),-sign*(24-index*7)],
            first-1:[-3,sign*(12-index*5),-sign*(10-index*3)],
            duration:[neutral[0],sign*neutral[1],-sign*neutral[2]],
        }
        for i in range(5):
            angle = start_angle + i * step
            values[first+i] = ([5,-sign*(angle-90)-turn(angle),sign*(14+i*2)]
                              if index==0 else [2,-sign*(4-index),sign*(3+index)])
        values[first+6] = [3,sign*(-28-index*5),sign*(14-index*3)]
        track(sweep, f"{prefix}_{attacking}", values)
    pose(sweep, {
        "front_"+attacking: {0:[0,0,0],first-2:[13,0,sign*13],first+3:[-15,0,-sign*9],duration:[0,0,0]},
        "front_"+opposite: {0:[0,0,0],first:[-7,0,sign*9],first+3:[-10,0,sign*11],duration:[0,0,0]},
        "head": {0:[0,0,0],first-2:[-8,sign*21,0],first+4:[8,sign*17,0],duration:[0,0,0]},
        "pelvis": {0:[0,0,0],first-2:[0,-sign*9,sign*3],first+4:[0,sign*9,-sign*2],duration:[0,0,0]},
    })
    tail(sweep, {
        0:low_tail,
        first-2:([-9,-sign*13,0],[-6,-sign*18,0],[8,sign*4,0]),
        first+2:([-2,-sign*17,0],[-4,-sign*24,0],[11,-sign*15,0]),
        first+6:([-11,sign*8,0],[-5,-sign*9,0],[8,-sign*21,0]),
        duration:low_tail,
    })

threat_display = ([-10, -2, 44], [-3, 4, 7], [6, 8, -21])
for name, length, width in (("intimidate",22,67),("roar",18,59)):
    roar = clip(name, length)
    wings(roar, {0:folded,4:tucked,8:threat_display,length-5:open_wings,length:folded})
    pose(roar, {
        "body": {0:[0,0,0],4:[9,0,0],8:[-3,0,0],length-5:[-2,0,0],length:[0,0,0]},
        "neck": {0:[0,0,0],4:[12,0,0],8:[-15,0,0],length-5:[-9,0,0],length:[0,0,0]},
        "neck_upper": {0:[0,0,0],4:[6,0,0],8:[-14,0,0],length-5:[-9,0,0],length:[0,0,0]},
        "head": {0:[0,0,0],4:[3,0,0],8:[-3,0,0],length-5:[-1,0,0],length:[0,0,0]},
        "jaw": {0:[0,0,0],4:[13,0,0],7:[width-6,0,0],9:[width,0,0],length-5:[width-6,0,0],
                length-2:[7,0,0],length:[0,0,0]},
        "mane": {0:[0,0,0],6:[17,0,0],10:[26,0,0],length-5:[17,0,0],length:[0,0,0]},
    })
    tail(roar, {0:low_tail, 5:([-19,-3,0],[-2,8,0],[8,6,0]),
                9:([1,1,0],[-8,-6,0],[6,-3,0]),
                length-5:([-4,4,0],[-7,-3,0],[8,3,0]),length:low_tail})
    track(roar,"body",{0:[0,0,0],4:[0,-3.25,0],8:[0,-2.8,0],
                       length-5:[0,-2.1,0],length:[0,0,0]},"position")
    track(roar,"neck",{0:[0,0,0],4:[0,0,1.1],8:[0,0,-1.8],
                       length-5:[0,0,-1.1],length:[0,0,0]},"position")
    for side, sign in (("left",1),("right",-1)):
        track(roar,"front_"+side,{0:[0,0,0],4:[-13,0,sign*15],8:[-8,0,sign*17],
              length-5:[-7,0,sign*13],length:[0,0,0]})
        track(roar,"forearm_"+side,{0:[0,0,0],4:[19,0,-sign*3],8:[12,0,-sign*4],
              length-5:[9,0,-sign*3],length:[0,0,0]})
        track(roar,"hind_"+side,{0:[0,0,0],4:[16,0,sign*5],9:[9,0,sign*4],
              length-5:[7,0,sign*2],length:[0,0,0]})
        track(roar,"hock_"+side,{0:[0,0,0],4:[-27,0,0],9:[-14,0,0],
              length-5:[-12,0,0],length:[0,0,0]})

for name, length, shape, pitch in (
    ("takeoff_prepare",14, {0:folded, 7:tucked, 14:raised}, (0,9,-16)),
    ("takeoff",20, {0:raised, 5:downstroke, 12:raised, 17:downstroke, 20:open_wings}, (-16,-16,0)),
    ("landing",81, {0:open_wings, 6:raised, 12:open_wings, 81:open_wings}, (12,-8,-6)),
    ("touchdown",11, {0:open_wings, 4:tucked, 11:folded}, (-6,10,0)),
    ("lunge",20, {0:folded, 5:tucked, 10:tucked, 20:folded}, (0,15,0)),
    ("hurt",8, {0:folded,3:tucked,8:folded}, (0,-8,0)),
    ("stagger",30, {0:open_wings,7:downstroke,15:tucked,30:folded}, (-8,14,0)),
    ("death",30, {0:folded,5:tucked,11:folded,30:folded}, (0,9,12)),
):
    action = clip(name,length)
    wings(action,shape)
    middle = min(8,length/2)
    pose(action, {
        "body": {0:[pitch[0],0,0],middle:[pitch[1],0,0],length:[pitch[2],0,0]},
        "neck": {0:[0,0,0],middle:[-pitch[1]*.65,0,0],length:[-pitch[2]*.4,0,0]},
        "neck_upper": {0:[0,0,0],middle:[-pitch[1]*.34,0,0],length:[0,0,0]},
        "tail_base": {0:[0,0,0],middle:[-pitch[1]*.6,0,0],length:[0,0,0]},
        "jaw": {0:[0,0,0],middle:[12 if name=="stagger" else 3,0,0],length:[0,0,0]},
    })
    air = name in {"takeoff","landing"}
    compress = name in {"takeoff_prepare","touchdown","stagger"}
    for side in ("left","right"):
        track(action,"front_"+side,{0:[-25 if air else 0,0,0],
              middle:[-42 if air else -24 if compress else 17,0,0],length:[-26 if air else 0,0,0]})
        track(action,"hind_"+side,{0:[-18 if air else 0,0,0],
              middle:[-31 if air else 25 if compress else -12,0,0],length:[-18 if air else 0,0,0]})
        track(action,"forearm_"+side,{0:[25 if air else 0,0,0],
              middle:[49 if air else 28 if compress else -8,0,0],length:[27 if air else 0,0,0]})
        track(action,"hock_"+side,{0:[19 if air else 0,0,0],
              middle:[35 if air else -37 if compress else 12,0,0],
              length:[15 if air else 0,0,0]})
        track(action,"front_paw_"+side,{0:[17 if air else 0,0,0],
              middle:[34 if air else -9 if compress else -7,0,0],
              length:[13 if air else 0,0,0]})
    if name=="takeoff":
        for side in ("left","right"):
            for limb, flight_angle in (
                ("front",68), ("forearm",-135), ("front_paw",26),
                ("hind",89), ("hock",-51), ("hind_paw",13),
            ):
                track(action,limb+"_"+side,{0:[0,0,0],length:[flight_angle,0,0]})
    if compress:
        track(action,"body",{0:[0,0,0],middle:[0,-3,0],length:[0,0,0]},"position")
    if name=="death":
        track(action,"root",{0:[0,0,0],4:[0,0,9],10:[0,0,42],17:[0,0,79],30:[0,0,79]})
        # Lift the root as the contact point moves from the feet to the folded wing.
        track(action,"root",{0:[0,.1,0],2:[0,2.3,0],4:[0,4.2,0],6:[0,7.4,0],8:[0,10.1,0],
              10:[0,12.2,0],12:[0,13.8,0],14:[0,14.8,0],17:[0,18.4,0],30:[0,18.4,0]},"position")
    if name=="landing":
        for side in ("left","right"):
            for limb, angle in (("front",29),("forearm",-70),("hind",-18),("hock",15),("front_paw",19)):
                track(action,limb+"_"+side,{0:[angle,0,0],9:[angle*.55,0,0],81:[0,0,0]})

# Contact poses are sampled at ticks 9-15 (grab) and 8-13 (beak) by GriffinEntity.
flight_limbs = (68,-135,26,89,-51,13)
limbs = ("front","forearm","front_paw","hind","hock","hind_paw")
braking = ([-9,-8,17],[-3,3,9],[2,5,-13])
beak_fold = ([4,-27,-22],[9,-31,-6],[1,-19,8])
grab_entry = (30,-74,23,50,-56,12)
beak_entry = (72,-139,31,92,-58,16)
landing_entry = (29,-70,19,-18,15,0)

for name, fold, entry, pitch in (("grab",braking,grab_entry,15),("beak",beak_fold,beak_entry,31)):
    warning = clip(f"dive_{name}_warning",11)
    wings(warning,{0:open_wings,5:raised if name=="grab" else open_wings,11:fold})
    track(warning,"body",{0:[0,0,0],5:[-7 if name=="grab" else 12,0,0],11:[pitch,0,0]})
    track(warning,"neck",{0:[0,0,0],5:[-7 if name=="grab" else 2,0,0],11:[-8 if name=="grab" else 1,0,0]})
    for side in ("left","right"):
        for limb, held, prepared in zip(limbs,flight_limbs,entry):
            track(warning,limb+"_"+side,{0:[held,0,0],11:[prepared,0,0]})

grab = clip("dive_grab",22)
wings(grab,{0:braking,5:tucked,8:braking,13:braking,17:raised,22:open_wings})
pose(grab,{
    "body": {0:[15,0,0],4:[29,0,0],8:[-7,0,0],11:[-10,0,0],15:[-5,0,0],22:[12,0,0]},
    "neck": {0:[-8,0,0],5:[-16,0,0],9:[-15,0,0],15:[-9,0,0],22:[0,0,0]},
    "neck_upper": {0:[0,0,0],8:[-9,0,0],14:[5,0,0],22:[0,0,0]},
    "jaw": {0:[0,0,0],8:[8,0,0],12:[16,0,0],16:[3,0,0],22:[0,0,0]},
    "pelvis": {0:[0,0,0],8:[-12,0,0],12:[-9,0,0],17:[4,0,0],22:[0,0,0]},
})
track(grab,"pelvis",{0:[0,0,0],8:[0,-1,-3.2],13:[0,-1,-3.2],22:[0,0,0]},"position")
track(grab,"body",{0:[0,0,0],4:[0,0,0],8:[0,-1,4],12:[0,-1,4],16:[0,0,1.5],22:[0,0,0]},"position")
tail(grab,{
    0:([3,0,0],[-3,0,0],[4,0,0]),5:([4,0,0],[-4,0,0],[3,0,0]),
    9:([19,-3,0],[3,2,0],[-7,0,0]),14:([11,5,0],[-6,-3,0],[4,-2,0]),
    22:([0,0,0],[0,0,0],[0,0,0]),
})
for side,sign in (("left",1),("right",-1)):
    for limb,entry,spread,clamp,out in zip(
        limbs,grab_entry,(-37,17,3,-47,-32,11),(-29,14,25,-41,-37,28),landing_entry
    ):
        spread_roll=13 if limb in {"front","hind"} else 0
        track(grab,limb+"_"+side,{
            0:[entry,0,0],5:[entry*.4,0,0],
            8:[spread,0,sign*spread_roll],9:[spread,0,sign*spread_roll],
            12:[clamp,0,sign*spread_roll*.7],15:[clamp,0,sign*spread_roll*.6],
            22:[out,0,0],
        })
    for prefix in ("fore","hind"):
        for i in range(4):
            fan = (i-1.5)*sign
            track(grab,f"{prefix}_digit_{side}_{i}",{
                0:[0,0,0],7:[-10,fan*11,0],9:[-13,fan*12,0],
                11:[31,-fan*4,0],14:[29,-fan*3,0],17:[5,0,0],22:[0,0,0],
            })

beak = clip("dive_beak",22)
wings(beak,{0:beak_fold,6:beak_fold,12:beak_fold,16:raised,22:open_wings})
pose(beak,{
    "body": {0:[31,0,0],5:[39,0,0],8:[58,0,0],11:[56,0,0],13:[49,0,0],22:[12,0,0]},
    "neck": {0:[1,0,0],5:[3,0,0],8:[7,0,0],12:[5,0,0],16:[-14,0,0],22:[0,0,0]},
    "neck_upper": {0:[0,0,0],6:[3,0,0],8:[5,0,0],13:[2,0,0],22:[0,0,0]},
    "head": {0:[0,0,0],5:[-4,0,0],8:[3,0,0],11:[2,0,0],16:[-4,0,0],22:[0,0,0]},
    "jaw": {0:[0,0,0],5:[5,0,0],8:[0,0,0],13:[0,0,0],22:[0,0,0]},
})
track(beak,"neck",{0:[0,0,0],5:[0,0,-.9],8:[0,0,-3],12:[0,0,-2.7],17:[0,0,-.9],22:[0,0,0]},"position")
tail(beak,{
    0:([3,0,0],[-3,0,0],[4,0,0]),8:([9,1,0],[-6,-2,0],[4,1,0]),
    13:([4,-3,0],[-3,4,0],[7,-2,0]),22:([0,0,0],[0,0,0],[0,0,0]),
})
for side in ("left","right"):
    for limb,entry,out in zip(limbs,beak_entry,landing_entry):
        track(beak,limb+"_"+side,{0:[entry,0,0],13:[entry,0,0],22:[out,0,0]})


# Both exports are generated from the same coordinates and frame data.
def uid(name):
    return str(uuid5(NAMESPACE_URL, "witchersbestiary:griffin/" + name))


def reflection(vector):
    return [-vector[0], vector[1], vector[2]]


def rotation_reflection(vector):
    return [-vector[0], -vector[1], vector[2]]


elements = []
groups = {}
bb_animations = []
for key, data in bones.items():
    group = {"name": key, "uuid": uid(key), "origin": reflection(data["pivot"]),
             "rotation": [0,0,0], "children": [], "isOpen": False}
    groups[key] = group
    if "parent" in data:
        groups[data["parent"]]["children"].append(group)
    for i, cube in enumerate(data["cubes"]):
        x, y, z = cube["origin"]
        w, h, depth = cube["size"]
        element = {"name":labels[key,i],"uuid":uid(f"{key}/{i}"),"type":"cube",
                   "from":[-x-w,y,z],"to":[-x,y+h,z+depth],
                   "origin":reflection(cube.get("pivot",data["pivot"])),
                   "rotation":rotation_reflection(cube.get("rotation",[0,0,0])),
                   "box_uv":False,"autouv":0,"faces":{}}
        for face, mapping in cube["uv"].items():
            u, v = mapping["uv"]
            du, dv = mapping["uv_size"]
            element["faces"][face] = {"uv":[u+du,v+dv,u,v] if face in {"up","down"} else [u,v,u+du,v+dv],
                                      "texture":0}
        elements.append(element)
        group["children"].append(element["uuid"])

for name, details in clips.items():
    title = "animation.griffin." + name
    animators = {}
    for key, channels in details["bones"].items():
        frames = []
        for channel, points in channels.items():
            for time, value in points.items():
                coordinates = rotation_reflection(value) if channel=="rotation" else reflection(value)
                frames.append({"channel":channel,"data_points":[dict(zip("xyz",coordinates))],
                               "time":float(time),"interpolation":"linear",
                               "uuid":uid(f"{name}/{key}/{channel}/{time}")})
        animators[uid(key)] = {"name":key,"type":"bone","keyframes":frames}
    loop = "loop" if details["loop"] else "hold" if name=="death" else "once"
    bb_animations.append({"name":title,"uuid":uid(title),"loop":loop,"length":details["animation_length"],
                          "snapping":20,"animators":animators})

png = io.BytesIO()
texture.save(png, format="PNG", optimize=True)
png_data = png.getvalue()
bb = {"meta":{"format_version":"4.10","model_format":"bedrock","box_uv":False},
      "name":"Griffin Reforged","model_identifier":"griffin","visible_box":[16,12,2],
      "resolution":{"width": SIZE,"height": SIZE},"elements":elements,"outliner":[groups["root"]],
      "textures":[{"id":"0","uuid":uid("texture"),"name":"griffin.png","mode":"bitmap",
                   "width":SIZE,"height":SIZE,"uv_width":SIZE,"uv_height":SIZE,
                   "source":"data:image/png;base64,"+base64.b64encode(png_data).decode("ascii")}],
      "animations":bb_animations}
geometry = {"format_version":"1.12.0","minecraft:geometry":[{
    "description":{"identifier":"geometry.griffin","texture_width":SIZE,"texture_height":SIZE,
                   "visible_bounds_width":16,"visible_bounds_height":12,"visible_bounds_offset":[0,2,0]},
    "bones":[{k:v for k,v in data.items() if v != []} for data in bones.values()]}]}
animation = {"format_version":"1.8.0","animations":{
    "animation.griffin."+name:details for name,details in clips.items()}}


def encoded(document):
    formatted = json.dumps(document, indent=2)
    numeric_vector = r"\[\s*(-?\d+(?:\.\d+)?(?:,\s*-?\d+(?:\.\d+)?)*)\s*\]"
    formatted = re.sub(numeric_vector, lambda match: "[" + " ".join(match[1].split()) + "]", formatted)
    return (formatted + "\n").encode()


outputs = {
    ASSETS/"geo/griffin.geo.json": encoded(geometry),
    ASSETS/"animations/griffin.animation.json": encoded(animation),
    ASSETS/"textures/entity/griffin.png": png_data,
    ART/"griffin.bbmodel": encoded(bb),
}
if sys.argv[1:] == ["--check"]:
    for path, data in outputs.items():
        if path.read_bytes() != data:
            raise SystemExit(f"Stale Griffin asset: {path.relative_to(ROOT)}")
else:
    ART.mkdir(parents=True, exist_ok=True)
    for path, data in outputs.items():
        path.write_bytes(data)
print(f"{len(bones)} bones, {len(elements)} cubes, {len(clips)} clips")
