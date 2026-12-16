"""Build Wraith and Ghoul trophies from their live meshes and textures."""
import base64
import io
import itertools
import json
import math
import random
import sys
from pathlib import Path
from uuid import NAMESPACE_URL, uuid5
from PIL import Image

ROOT = Path(__file__).resolve().parents[1]
ASSETS = ROOT / "src/main/resources/assets/witchersbestiary"
SPECIES = "ghoul" if "--ghoul" in sys.argv else "wraith"
ART = ROOT / "art_source" / SPECIES
FACES = {"east": (0, 1), "west": (0, -1), "up": (1, 1), "down": (1, -1),
         "south": (2, 1), "north": (2, -1)}
geo = json.loads((ASSETS / f"geo/{SPECIES}.geo.json").read_bytes())["minecraft:geometry"][0]
rig = {b["name"]: b for b in geo["bones"]}

head_image = (ASSETS / f"textures/entity/{SPECIES}.png").read_bytes()
palette = {"wood": (83, 50, 30), "rim": (116, 73, 39), "brass": (147, 113, 62),
           "iron": (81, 77, 69), "bone": (160, 143, 104), "cloth": (91, 37, 42)}
mount_image = Image.new("RGBA", (128, 128))
rng = random.Random(238)
for i,(name, color) in enumerate(palette.items()):
    for y in range(16):
        for x in range(16):
            stripe = (5 if y%5 in (1,2) else -7) if name in {"wood","rim","cloth"} else 0
            shade = rng.randrange(-13,14) + stripe + (3 if x%5 == 2 else 0)
            mount_image.putpixel((i*16+x,y), tuple(c+shade for c in color)+(255,))
buffer = io.BytesIO()
mount_image.save(buffer, "PNG", optimize=True)
mount_png = buffer.getvalue()


def rotate(v, axis, angle):
    a,b = (axis+1)%3,(axis+2)%3
    x,y = v[a],v[b]
    t = math.radians(angle)
    result = list(v)
    result[a] = math.cos(t)*x-math.sin(t)*y
    result[b] = math.sin(t)*x+math.cos(t)*y
    return result


def transform(v, r):
    for axis,angle in enumerate(r):
        v = rotate(v,axis,angle)
    return v


def dot(a,b):
    return sum(x*y for x,y in zip(a,b))


ACTIONS = [(axis,angle) for axis in range(3) for angle in (0,-22.5,22.5,-45,45)]
BASES = [[int(i==j) for i in range(3)] for j in range(3)]


def simplify(axes):
    # Java block elements accept one bounded axis. Remap local axes before choosing it.
    def score(option):
        axis,angle = option
        basis = [rotate(v,axis,angle) for v in BASES]
        candidates = [(sum(abs(dot(basis[i],axes[j])) for i,j in enumerate(order)), order)
                      for order in itertools.permutations(range(3))]
        fit, order = max(candidates)
        return fit, order, basis
    choice = max(ACTIONS,key=lambda action: score(action)[0])
    _,order,basis = score(choice)
    return choice,order,[1 if dot(basis[i],axes[j])>=0 else -1 for i,j in enumerate(order)]


def element(name, center, size, faces, rotation=(0,0)):
    lo = [round(x-w/2,4) for x,w in zip(center,size)]
    hi = [round(x+w/2,4) for x,w in zip(center,size)]
    assert all(-.01 < a < b < 16.01 for a,b in zip(lo,hi)), (name,lo,hi)
    result = {"name":name,"from":lo,"to":hi,"faces":faces}
    if rotation[1]:
        result["rotation"]={"origin":[round(x,4) for x in center],"axis":"xyz"[rotation[0]],"angle":rotation[1]}
    return result


def head_cube(group, index, source, wall):
    size = source["size"]
    center = [o+s/2 for o,s in zip(source["origin"],size)]
    raw = source.get("rotation",[0,0,0])
    axes = [transform(v,[-raw[0],raw[1],-raw[2]]) for v in BASES]
    if SPECIES=="ghoul":
        if group=="jaw":
            pivot=rig[group]["pivot"]
            angle=-rig[group]["rotation"][0]
            center=[p+v for p,v in zip(pivot,rotate([x-p for x,p in zip(center,pivot)],0,angle))]
            axes=[rotate(axis,0,angle) for axis in axes]
        scale=1.09
        center=[8+center[0]*scale,2.0+(center[1]-7.4)*scale+(1.20 if wall else 0),
                11.28+(center[2]+12)*scale+(1.18 if wall else 0)]
    else:
        scale=1.04
        center=[8+center[0]*scale,2.62+(center[1]-32)*scale+(2.4 if wall else 0),9+center[2]*scale+(3.1 if wall else 0)]
    choice,order,signs=simplify(axes)
    faces={}
    for name,(axis,sign) in FACES.items():
        side = next(f for f,p in FACES.items() if p==(order[axis],sign*signs[axis]))
        uv=source["uv"][side]
        u,v=uv["uv"]
        w,h=uv["uv_size"]
        faces[name]={"texture":"#head","uv":[x/16 for x in (u,v,u+w,v+h)]}
    return element(f"{group} {index+1}",center,[size[j]*scale for j in order],faces,choice)


def fitting(name, center, size, material, rotation=(0,0)):
    u=list(palette).index(material)*2
    return element(name,center,size,{face:{"texture":"#mount","uv":[u,0,u+2,2]} for face in FACES},rotation)


def mounting(wall):
    if wall:
        pieces = [
            fitting("Walnut shield", [8,8.05,15.29], [12.4,11.3,1.38], "wood"),
            fitting("Lower bevel", [8,3.48,15.24], [9.3,1.7,1.43], "rim"),
            fitting("Shield point", [8,2.62,15.25], [3.4,3.4,1.3], "wood", (2,45)),
            fitting("Crown rim", [8,13.48,14.49], [12.5,1.03,.57], "rim"),
            fitting("Neck support", [8,9.54,13.65], [4.6,4.1,2.64], "wood"),
        ]
        for side in (-1,1):
            pieces.append(fitting("Edge rail", [8+side*5.82,8.38,14.49], [.75,9.52,.53], "rim"))
            for y in (4.4,12.44):
                pieces.append(fitting("Forged pin", [8+side*5.8,y,14.17], [.52,.54,.24], "iron"))
        return pieces
    pieces = [
        fitting("Walnut plinth", [8,.63,8.47], [13.20,1.25,10.8], "wood"),
        fitting("Beveled platform", [8,1.50,8.47], [12.47,.62,10.26], "rim"),
        (fitting("Recessed skull support", [8,5.84,13.05], [2.64,8.30,1.58], "wood")
         if SPECIES=="ghoul" else fitting("Carved neck support", [8,4.36,10.06], [4.15,5.29,4.0], "wood", (0,22.5))),
        fitting("Tarnished nameplate", [8,1.12,3.02], [4.38,1.10,.18], "brass"),
        fitting("Inset red enamel", [8,1.11,2.92], [2.67,.53,.07], "cloth"),
    ]
    for side in (-1,1):
        pieces.append(fitting("Bone inlay", [8+side*3.50,1.90,3.54], [.63,1.40,.65], "bone", (2,-side*22.5)))
    return pieces


def uuid(key):
    return str(uuid5(NAMESPACE_URL,f"witchersbestiary:{SPECIES}_trophy/"+key))


def bb_source(name, model):
    textures=[]
    for i,(key,data,size) in enumerate((("head",head_image,256),("mount",mount_png,128))):
        textures.append({"id":str(i),"uuid":uuid(key),"name":key+".png","width":size,"height":size,
                         "uv_width":16,"uv_height":16,"mode":"bitmap",
                         "source":"data:image/png;base64,"+base64.b64encode(data).decode()})
    elements=[]
    for i,part in enumerate(model):
        r=part.get("rotation")
        rotation=[0,0,0]
        if r: rotation["xyz".index(r["axis"])]=r["angle"]
        elements.append({"name":part["name"],"type":"cube","uuid":uuid(f"{name}/{i}"),"from":part["from"],
                         "to":part["to"],"box_uv":False,"rotation":rotation,
                         "origin":r["origin"] if r else [8,8,8],
                         "faces":{f:{"uv":m["uv"],"texture":int(m["texture"]=="#mount")} for f,m in part["faces"].items()}})
    return {"meta":{"format_version":"4.10","model_format":"java_block","box_uv":False},
            "name":name,"resolution":{"width":16,"height":16},"textures":textures,
            "elements":elements,"outliner":[e["uuid"] for e in elements]}


def encoded(value):
    return (json.dumps(value,indent=2)+"\n").encode()


paths = {ASSETS/f"textures/block/{SPECIES}_trophy_mount.png": mount_png,
         ASSETS/f"textures/block/{SPECIES}_head.png": head_image}
for wall in (False,True):
    stem = f"{SPECIES}_head_wall" if wall else f"{SPECIES}_head"
    model = mounting(wall) + [
        head_cube(group,i,cube,wall)
        for group in (("head","jaw") if SPECIES=="ghoul" else ("head","hood","jaw"))
        for i,cube in enumerate(rig[group]["cubes"])
    ]
    paths[ASSETS/"models/block"/(stem+".json")] = encoded({
        "textures": {"head":f"witchersbestiary:block/{SPECIES}_head",
                     "mount":f"witchersbestiary:block/{SPECIES}_trophy_mount",
                     "particle":f"witchersbestiary:block/{SPECIES}_trophy_mount"},
        "elements": model,
    })
    paths[ART/(stem+".bbmodel")] = encoded(bb_source(stem,model))
for path, payload in paths.items():
    if "--check" in sys.argv:
        assert path.read_bytes() == payload, path
    else:
        path.parent.mkdir(parents=True, exist_ok=True)
        path.write_bytes(payload)
