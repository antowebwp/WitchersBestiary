"""Generate the original Arcane Merchant rig, pixel atlas, motion and editable Blockbench project."""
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
ART = ROOT / "art_source/arcane_merchant"
SIZE = 256
FACES = ("north", "south", "east", "west", "up", "down")
PALETTE = {
    "hood": (47,61,83), "trim": (121,91,58), "cloth": (59,70,86), "lining": (35,43,55),
    "leather": (86,58,44), "edge": (123,91,57), "boots": (58,42,32),
    "skin": (157,110,82), "shadow": (82,59,48), "hair": (64,44,37),
    "eye": (130,138,113), "pupil": (28,28,24), "wood": (86,63,41),
    "iron": (102,102,93), "brass": (152,118,64), "paper": (168,143,97),
    "glass": (117,127,116), "elixir": (142,46,45), "lamp": (221,166,81),
    "herb": (99,111,57), "root": (129,91,61), "fur": (136,122,108),
}
OUTFITS = [
    {},
    {"hood": (65,75,39), "cloth": (76,83,55), "lining": (44,49,27), "trim": (104,100,54)},
    {"hood": (95,45,47), "cloth": (60,47,51), "lining": (54,30,35), "trim": (126,69,56)},
]
textures = [Image.new("RGBA", (SIZE, SIZE)) for _ in OUTFITS]
rng = random.Random(241)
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
    mottles = [[rng.randint(-21, 21) for _ in range(w // 3 + 2)] for _ in range(h // 3 + 2)]
    for y in range(h):
        for x in range(w):
            patch = mottles[y // 3][(x + y // 3) // 3 % len(mottles[0])]
            value = shade + patch + rng.randint(-5, 5)
            if material in {"hood", "cloth", "lining", "leather", "wood"}:
                value += 10 if x == (y // 2 + h) % w else 0
                value -= 10 if y > h * .77 else 0
            if material in {"brass", "iron", "paper"}:
                value += 11 - 18 * y / h
            if material in {"hood", "cloth", "leather"}:
                value += (6 if y % 7 == 1 and x % 5 == 0 else 0) - (8 if patch < -14 else 0)
            if material in {"eye", "pupil", "throat"}:
                value = shade + rng.randint(-3, 3)
            for target,outfit in zip(textures,OUTFITS):
                base = outfit.get(material,PALETTE[material])
                target.putpixel((u+x,v+y),tuple(round(max(0,min(255,c+value))) for c in base)+(255,))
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


bone("root", [0,0,0])
bone("hips",[0,13,0],"root")
part("hips","Leather-backed breeches",[0,13.1,.15],[7.2,3.5,4.35],"cloth")
bone("torso",[0,14.7,0],"hips")
part("torso","Heavy traveler coat",[0,19.3,.08],[8.25,10.3,4.82],"cloth",[-3,0,0])
part("torso","Lapped coat front",[-.57,18.75,-2.36],[4.5,9.35,.55],"hood",[0,0,3])
part("torso","Coat facing",[.98,19.05,-2.73],[.61,9.0,.33],"trim",[0,0,-6])
part("torso","Padded collar",[0,23.29,-.07],[7.36,2.48,5.07],"lining")
part("torso","Travel sash",[0,15.6,0],[8.18,1.45,5.09],"leather")
part("torso","Dull clasp",[.14,15.58,-2.71],[1.30,.96,.36],"brass")
part("torso","Clasp inset",[.14,15.58,-2.92],[.79,.56,.20],"boots")
for side in (-1,1):
    sinew("torso",f"Shoulder strap {side}",[side*2.48,23.79,-1.91],
          [side*2.20,16.19,-2.68],.73,.54,"leather",.46)
    part("torso",f"Strap rivet {side}",[side*2.35,20.31,-2.71],[.38,.50,.19],"iron")
    part("torso",f"Belt pouch {side}",[side*3.03,14.42,-2.05+side*.19],[2.18,2.72,1.62],"leather",[0,side*12,-side*7])
    part("torso",f"Pouch flap {side}",[side*3.06,15.12,-2.85+side*.19],[2.20,.93,.30],"edge",[0,side*12,-side*7])
    part("torso",f"Pouch fastener {side}",[side*2.90,14.92,-3.02+side*.19],[.44,.48,.19],"iron")
bone("pack",[0,21.2,2.54],"torso")
part("pack","Framed pack",[.12,21.4,4.17],[7.40,7.62,3.62],"leather",[7,0,0])
part("pack","Pack lid",[.08,24.30,4.58],[7.44,1.86,3.50],"edge",[10,0,0])
part("pack","Outer pocket",[.39,20.6,6.02],[4.66,4.6,1.09],"cloth",[4,0,1])
for side in (-1,1):
    sinew("pack",f"Pack frame {side}",[side*3.95,17.98,4.74],[side*3.83,25.03,4.19],
          .73,.78,"wood",.60)
    sinew("pack",f"Pack strap {side}",[side*2.15,17.75,5.96],[side*2.38,24.25,6.03],.65,.39,"boots")
    part("pack",f"Strap clasp {side}",[side*2.25,19.55,6.25],[.74,.72,.26],"brass")
part("pack","Frame crossbar",[0,24.92,4.67],[8.43,.67,.80],"wood")
part("pack","Canvas bedroll",[.03,25.55,4.60],[6.75,1.66,1.63],"paper",[0,0,-3])
for x in (-2.08,2.1):
    part("pack","Bedroll lashing",[x,25.55,4.60],[.47,1.78,1.72],"leather")
part("pack","Lantern hook",[-4.28,23.10,4.58],[.44,.51,1.44],"iron")
part("pack","Lantern handle",[-4.34,22.35,5.01],[.40,1.43,.40],"iron")
part("pack","Lantern glazing",[-4.34,21.44,5.06],[1.16,1.49,1.22],"lamp")
for y in (20.68,22.15):
    part("pack","Lantern cap",[-4.34,y,5.06],[1.44,.39,1.48],"iron")
for x,z in [(-4.91,4.51),(-3.77,4.51),(-4.91,5.62),(-3.77,5.62)]:
    part("pack","Lantern corner",[x,21.45,z],[.18,1.36,.19],"wood")

bone("cloak",[0,23.65,2.01],"torso")
part("cloak","Weathered mantle",[0,22.84,1.35],[9.59,2.63,4.14],"hood",[-8,0,0])
for side in (-1,1):
    cape="cape_left" if side<0 else "cape_right"
    bone(cape,[side*2.34,22.92,2.42],"cloak")
    sinew(cape,"Split cape cloth",[side*2.85,21.72,2.89],[side*2.94,9.65+side*.59,3.36],
          3.42,.51,"hood",.62)
    sinew(cape,"Weathered hem",[side*4.21,15.49,3.27],[side*4.20,10.10+side*.54,3.41],
          .61,.47,"trim",.22)
    part(cape,"Stitched repair",[side*2.55,13.22+side*.83,3.65],[1.32,2.34,.24],"cloth",[0,0,side*14])
bone("look",[0,25.01,-.10],"torso")
bone("head",[0,25.01,-.10],"look")
part("head","Human face",[0,27.19,-.61],[5.70,5.16,4.10],"skin")
part("head","Short hair shadow",[0,29.41,-1.08],[5.80,1.50,3.51],"hair")
part("head","Unshaven chin",[.08,25.17,-1.87],[4.72,1.40,1.38],"shadow")
for side in (-1,1):
    part("head",f"Upper eye shadow {side}",[side*1.30,27.96,-2.71],[1.46,.54,.24],"shadow")
    part("head",f"Eye {side}",[side*1.26,27.58,-2.72],[1.09,.39,.23],"eye")
    part("head",f"Pupil {side}",[side*1.16,27.58,-2.87],[.35,.37,.13],"pupil")
part("head","Small nose",[.06,27.15,-2.81],[.72,.92,.67],"skin",[11,2,0])
part("head","Mouth line",[.12,26.05,-2.76],[1.42,.22,.24],"shadow")
part("head","Deep rear of hood",[0,27.92,1.28],[6.80,6.89,2.16],"hood",[-7,0,0])
part("head","Hood crown",[0,30.63,-.69],[6.91,1.58,5.26],"hood",[9,0,1])
part("head","Overhanging peak",[0,30.11,-3.14],[6.75,.94,1.45],"hood",[14,0,-1])
part("head","Peak facing",[0,29.73,-3.51],[5.77,.39,.71],"trim",[13,0,0])
for side in (-1,1):
    sinew("head",f"Hood cheek {side}",[side*3.14,30.45,-2.08],[side*3.04,25.19,-2.48],
          .93,3.07,"hood",.81)
    sinew("head",f"Hood binding {side}",[side*3.05,29.70,-3.65],[side*2.64,25.62,-3.66],
          .34,.35,"trim",.41)
part("head","Folded scarf",[0,24.91,-2.78],[6.16,1.39,1.66],"hood",[13,-2,-5])
part("head","Lower scarf fold",[.12,24.36,-2.50],[6.19,.92,1.65],"lining",[12,1,5])

for side, suffix in ((-1,"left"),(1,"right")):
    x=side*4.25
    a=[x,22.37,.02]
    elbow=[side*5.07,17.47,-.10]
    wrist=[side*5.03,13.68,-.58]
    bone("arm_"+suffix,a,"torso")
    part("arm_"+suffix,"Layered shoulder",[side*4.40,22.26,.19],[2.52,2.31,3.18],"hood",[0,-side*7,side*12])
    sinew("arm_"+suffix,"Coat sleeve",a,elbow,2.12,2.55,"cloth",.82)
    bone("sleeve_"+suffix,elbow,"arm_"+suffix)
    sinew("sleeve_"+suffix,"Inner sleeve",elbow,wrist,1.93,2.14,"cloth",.62)
    part("sleeve_"+suffix,"Stitched cuff",[side*5.04,14.01,-.51],[2.06,1.04,2.24],"trim")
    part("sleeve_"+suffix,"Leather glove",[side*5.04,12.82,-.71],[1.83,1.83,1.89],"leather")
    part("sleeve_"+suffix,"Knuckles",[side*5.04,12.36,-1.62],[1.39,.59,.36],"leather")
    x=side*1.91
    bone("leg_"+suffix,[x,12.86,.12],"hips")
    sinew("leg_"+suffix,"Wool trousers",[x,12.68,.11],[x,6.53,-.01],3.08,3.40,"cloth",.79)
    part("leg_"+suffix,"Lower coat skirt",[x,10.50,-1.58],[3.49,4.12,.73],"hood",[3,0,side*3])
    bone("boot_"+suffix,[x,6.53,-.01],"leg_"+suffix)
    sinew("boot_"+suffix,"Boot shaft",[x,6.81,.02],[x,1.78,.00],2.66,2.86,"boots")
    bone("foot_"+suffix,[x,1.60,.19],"boot_"+suffix)
    part("foot_"+suffix,"Boot toe",[x,1.22,-.84],[2.98,2.39,4.16],"boots")
    part("foot_"+suffix,"Thick tread",[x,.29,-.84],[3.04,.54,4.30],"lining")
    part("boot_"+suffix,"Ankle strap",[x,3.34,-.04],[2.85,.59,3.00],"leather")

bone("outfit_northern",[0,21,0],"torso")
bone("outfit_herbalist",[0,21,0],"torso")
bone("outfit_relic",[0,21,0],"torso")
n="outfit_northern"
sinew(n,"Long map case",[3.51,22.80,2.23],[4.47,17.95,3.28],1.21,1.26,"paper",.49)
part(n,"Map tube cap",[4.40,18.10,3.32],[1.36,.56,1.42],"leather",[0,0,9])
part(n,"Folded scarf tail",[-1.02,21.65,-2.90],[1.49,3.71,.56],"hood",[5,0,-9])
part(n,"Worn chest patch",[2.91,18.37,-2.68],[1.34,1.17,.30],"lining",[0,0,9])
h="outfit_herbalist"
part(h,"Herbalist satchel",[3.77,16.85,1.89],[2.49,3.55,2.52],"leather",[0,12,8])
part(h,"Satchel flap",[3.77,18.10,.71],[2.46,1.30,.52],"edge",[0,12,8])
for i in range(4):
    x=3.06+.44*i
    sinew(h,f"Dry stems {i}",[x,18.0,1.27],[x+.36,19.81+i*.17,1.49],.26,.31,"herb")
    part(h,f"Pressed leaves {i}",[x+.38,19.51+i*.19,1.49],[.58,.86,.43],"herb",[13,i*15,21])
for x,y in ((-.83,15.34),(1.02,14.3)):
    part(h,"Stoppered tincture",[x,y,-3.04],[1.11,1.45,.73],"elixir" if x<0 else "herb")
    part(h,"Pale bottle neck",[x,y+.88,-3.04],[.52,.62,.53],"glass")
    part(h,"Cork",[x,y+1.22,-3.04],[.58,.31,.56],"root")
r="outfit_relic"
for side in (-1,1):
    part(r,f"Shearling shoulder {side}",[side*3.38,23.44,.07],[2.65,1.39,3.34],"fur",[5,12*side,side*13])
    part(r,f"Shearling drop {side}",[side*3.53,22.68,-1.24],[1.91,1.25,1.18],"fur",[7,12*side,side*13])
    sinew(r,f"Amulet chain {side}",[side*1.9,23.82,-2.64],[0,20.67,-2.91],.24,.30,"iron")
part(r,"Worn geometric medallion",[0,20.39,-3.16],[1.32,1.32,.35],"iron",[0,0,45])
part(r,"Oxblood inlay",[.04,20.39,-3.36],[.45,.46,.12],"elixir",[0,0,45])
sinew(r,"Wax-sealed letter",[2.80,17.97,-2.48],[3.98,16.35,-2.62],.72,.70,"paper")
part(r,"Red wax seal",[3.32,17.12,-3.02],[.46,.51,.26],"elixir")

# Match each lid to the iris and keep it in front of the pupil inside the hood.
for side,suffix in ((-1,"left"),(1,"right")):
    face=[side*1.26,27.79,-2.985]
    lid="lid_"+suffix
    bone(lid,face,"head")
    part(lid,"Upper eyelid",[face[0],27.58,face[2]],[1.16,.52,.15],"skin")

def clip(name, ticks, loop=False, hold=False):
    data = {"loop": "hold_on_last_frame" if hold else loop,
            "animation_length": ticks / 20, "bones": {}}
    clips[name] = data
    return data


def track(data, name, frames, channel="rotation"):
    assert name in bones
    # GeckoLib pitch is reflected relative to the sagittal plane used to author the poses.
    pitch = (-1, 1, 1) if channel == "rotation" else (1, 1, 1)
    data["bones"].setdefault(name, {})[channel] = {
        str(t / 20): [round(value * sign, 3) for value, sign in zip(vector, pitch)] for t, vector in frames
    }


def pose(data, frames):
    for name, keys in frames.items():
        track(data, name, keys)


def keyed(data, times, tracks):
    pose(data, {name: list(zip(times, values)) for name, values in tracks.items()})


def keyed(data,times,tracks):
    pose(data,{name:list(zip(times,keys)) for name,keys in tracks.items()})

zero=[0,0,0]
idle=clip("idle",120,True)
keyed(idle,[0,24,50,70,95,120],{
    "torso":[zero,[1,-1,.7],[-.8,0,1.1],[2,3,-.65],[-1,-2,0],zero],
    "head":[zero,[1,-6,1],[-3,2,0],[4,8,-1],[-1,2,.5],zero],
    "pack":[zero,[2,0,-1],[-1,1,0],[2,-2,1],[0,1,0],zero],
    "arm_left":[zero,[1,0,1],[-2,0,0],[11,-8,-5],[2,0,1],zero],
    "sleeve_left":[zero,zero,[3,0,0],[35,2,2],[8,0,0],zero],
    "arm_right":[zero,[-3,0,0],[2,0,-1],[-3,0,1],[2,2,-1],zero],
    "cape_left":[zero,[1,0,2],[2,-2,0],[-1,0,-2],[1,1,0],zero],
    "cape_right":[zero,[-1,0,0],[.7,0,-2],[1,3,1],[-1,-2,0],zero],
})
walk=clip("walk",20,True)
walk_ticks=20
for bone_name,fn in {
    "torso":lambda t:[4+1.7*math.cos(2*t),3*math.sin(t),2.5*math.cos(t)],
    "pack":lambda t:[3+2.8*math.sin(t),-2.6*math.sin(t),2.2*math.cos(t+.7)],
    "head":lambda t:[-2-1.4*math.cos(2*t),-2.4*math.sin(t),-1.2*math.cos(t)],
    "cape_left":lambda t:[-6+7*math.cos(t-.4),1.9*math.sin(t),2.4*math.sin(t)],
    "cape_right":lambda t:[-6-7*math.cos(t-.4),-1.9*math.sin(t),2.4*math.sin(t)],
}.items():
    track(walk,bone_name,[(t,fn(2*math.pi*t/walk_ticks)) for t in range(0,walk_ticks+1,2)])

# Solve grounded legs around alternating stance and swing foot targets.
# A 9 px stance stride over 12 ticks corresponds to about .047 blocks/tick.
hip, knee, ankle = (12.86,.12), (6.53,-.01), (1.60,.19)
upper, lower = math.dist(hip,knee), math.dist(knee,ankle)
rest_upper = math.atan2(knee[1]-hip[1],knee[0]-hip[0])
rest_lower = math.atan2(ankle[1]-knee[1],ankle[0]-knee[0])
sink, stance, stride = 1.04, .60, 9
track(walk,"root",[(0,[0,-sink,0]),(walk_ticks,[0,-sink,0])],"position")
for index,suffix in enumerate(("left","right")):
    thigh, calf, foot = [], [], []
    for tick in range(walk_ticks+1):
        phase = (tick/walk_ticks+index*.5)%1
        if phase < stance:
            z,lift,curl = stride*(phase/stance-.5),0,0
        else:
            swing = (phase-stance)/(1-stance)
            z = stride*.5*math.cos(math.pi*swing)
            lift = 1.45*math.sin(math.pi*swing)
            curl = 10*math.sin(2*math.pi*swing)
        ly,lz = ankle[0]+lift+sink-hip[0],ankle[1]+z-hip[1]
        distance = math.hypot(ly,lz)
        assert abs(upper-lower) < distance < upper+lower, (tick,ly,lz)
        # The knee bends forward; the planted foot keeps its world-space pitch.
        angle = math.atan2(lz,ly)+math.acos((distance**2+upper**2-lower**2)/(2*distance*upper))
        shin = math.atan2(lz-upper*math.sin(angle),ly-upper*math.cos(angle))
        a = math.remainder(math.degrees(angle-rest_upper),360)
        b = math.remainder(math.degrees(shin-rest_lower),360)
        thigh.append((tick,[a,0,0]))
        calf.append((tick,[b-a,0,0]))
        foot.append((tick,[curl-b,0,0]))
    track(walk,"leg_"+suffix,thigh)
    track(walk,"boot_"+suffix,calf)
    track(walk,"foot_"+suffix,foot)
    sign = 1 if index==0 else -1
    track(walk,"arm_"+suffix,[(t,[-sign*18*math.cos(2*math.pi*t/walk_ticks),sign*4,sign*3])
                             for t in range(0,walk_ticks+1,2)])
    track(walk,"sleeve_"+suffix,[(t,[6+9*max(0,-sign*math.cos(2*math.pi*t/walk_ticks)),0,0])
                                for t in range(0,walk_ticks+1,2)])
greet=clip("greet",28)
keyed(greet,[0,6,11,16,22,28],{
    "torso":[zero,[-3,3,-2],[-9,3,-1],[-3,0,0],[0,0,1],zero],
    "head":[zero,[2,0,0],[13,2,0],[3,0,-1],[-2,0,0],zero],
    "arm_right":[zero,[18,-14,14],[45,-17,13],[39,-11,15],[13,-8,8],zero],
    "sleeve_right":[zero,[37,0,0],[58,12,-5],[49,-8,8],[20,0,-3],zero],
})

def uid(key):
    return str(uuid5(NAMESPACE_URL, "witchersbestiary:arcane_merchant/" + key))


def reflect(vector):
    return [-vector[0], vector[1], vector[2]]


def reflect_rotation(vector):
    return [-vector[0], -vector[1], vector[2]]


elements, groups, bb_animations = [], {}, []
for key, data in bones.items():
    group = {"name": key, "uuid": uid(key), "origin": reflect(data["pivot"]),
             "rotation": reflect_rotation(data.get("rotation", [0, 0, 0])), "children": [], "isOpen": False}
    if key.startswith("lid_") or (key.startswith("outfit_") and key != "outfit_northern"):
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
    title = "animation.merchant." + name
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

atlases = []
for texture in textures:
    png = io.BytesIO()
    texture.save(png,format="PNG",optimize=True)
    atlases.append(png.getvalue())
geometry = {"format_version": "1.12.0", "minecraft:geometry": [{
    "description": {"identifier": "geometry.arcane_merchant", "texture_width": SIZE, "texture_height": SIZE,
                    "visible_bounds_width": 4, "visible_bounds_height": 4, "visible_bounds_offset": [0, 1, 0]},
    "bones": [{k: v for k, v in data.items() if v != []} for data in bones.values()]}]}


def encoded(document):
    formatted = json.dumps(document, indent=2)
    vector = r"\[\s*(-?\d+(?:\.\d+)?(?:,\s*-?\d+(?:\.\d+)?)*)\s*\]"
    return (re.sub(vector, lambda match: "[" + " ".join(match[1].split()) + "]", formatted) + "\n").encode()


outputs = {
    ASSETS/"geo/arcane_merchant.geo.json":encoded(geometry),
    ASSETS/"animations/arcane_merchant.animation.json":encoded({"format_version":"1.8.0","animations":animations}),
}
for index,kind in enumerate(("northern","herbalist","relic")):
    file = "arcane_merchant"+("_"+kind if index else "")
    outputs[ASSETS/"textures/entity"/(file+".png")] = atlases[index]
    for key,group in groups.items():
        if key.startswith("outfit_"):
            group["visibility"] = key=="outfit_"+kind
    bb={"meta":{"format_version":"4.10","model_format":"bedrock","box_uv":False},
        "name":"Arcane Merchant – "+kind,"model_identifier":"arcane_merchant","visible_box":[4,4,1],
        "resolution":{"width":SIZE,"height":SIZE},"elements":elements,"outliner":[groups["root"]],
        "textures":[{"id":"0","uuid":uid(kind),"name":file+".png","mode":"bitmap","width":SIZE,"height":SIZE,
                     "uv_width":SIZE,"uv_height":SIZE,"source":"data:image/png;base64,"+base64.b64encode(atlases[index]).decode()}],
        "animations":bb_animations}
    outputs[ART/(file+".bbmodel")] = encoded(bb)
for path,data in outputs.items():
    if "--check" in sys.argv: assert path.read_bytes()==data,path
    else:
        path.parent.mkdir(parents=True,exist_ok=True)
        path.write_bytes(data)
print(f"Merchant: {len(elements)} cubes, {len(bones)} bones, {len(clips)} clips, three matching outfits")
