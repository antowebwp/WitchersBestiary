"""Build five pairs of static Nekker trophy models from the accepted live heads."""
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
ART = ROOT / "art_source/nekker_trophy"
KINDS = ("bare", "horned", "long", "broken", "heavy")
FACES = {"east": (0, 1), "west": (0, -1), "up": (1, 1), "down": (1, -1),
         "south": (2, 1), "north": (2, -1)}
geo = json.loads((ASSETS / "geo/nekker.geo.json").read_bytes())["minecraft:geometry"][0]
rig = {b["name"]: b for b in geo["bones"]}
head_image = (ASSETS / "textures/entity/nekker.png").read_bytes()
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
    if group=="jaw":
        pivot=rig[group]["pivot"]
        angle = -rig[group]["rotation"][0]-5
        center = [p+v for p,v in zip(pivot,rotate([x-p for x,p in zip(center,pivot)],0,angle))]
        axes = [rotate(v,0,angle) for v in axes]
    choice,order,signs=simplify(axes)
    center=[8+center[0]*1.20,4.4+(center[1]-17)*1.20,13.7+center[2]*1.20+(2.85 if wall else 0)]
    faces={}
    for name,(axis,sign) in FACES.items():
        side = next(f for f,p in FACES.items() if p==(order[axis],sign*signs[axis]))
        uv=source["uv"][side]
        u,v=uv["uv"]
        w,h=uv["uv_size"]
        faces[name]={"texture":"#head","uv":[x/16 for x in (u,v,u+w,v+h)]}
    return element(f"{group} {index+1}",center,[size[j]*1.20 for j in order],faces,choice)


def fitting(name, center, size, material, rotation=(0,0)):
    u=list(palette).index(material)*2
    return element(name,center,size,{face:{"texture":"#mount","uv":[u,0,u+2,2]} for face in FACES},rotation)


def mounting(wall):
    if wall:
        pieces=[fitting("Carved walnut plaque",[8,7.9,15.12],[11.8,11.9,1.73],"wood"),
                fitting("Beveled base",[8,2.68,15.10],[7.25,2.22,1.69],"rim"),
                fitting("Point of shield",[8,2.03,15.21],[2.65,2.65,1.48],"rim",(2,45)),
                fitting("Top rail",[8,13.34,14.38],[11.82,1.15,.78],"rim"),
                fitting("Collar behind head",[8,7.35,13.55],[4.61,4.42,2.51],"wood")]
        for side in (-1,1):
            pieces.append(fitting("Plaque side rail",[8+side*5.48,7.91,14.31],[.78,10.44,.71],"rim"))
            for y in (4.0,11.89):
                pieces.append(fitting("Iron nail",[8+side*5.42,y,13.85],[.54,.55,.51],"iron"))
        return pieces
    pieces=[fitting("Lower walnut plinth",[8,.66,8.6],[13.50,1.30,11.8],"wood"),
            fitting("Raised bevel",[8,1.72,8.6],[12.71,.93,10.85],"rim"),
            fitting("Rear mounting block",[8,4.37,10.50],[4.76,4.75,3.62],"wood"),
            fitting("Brass nameplate",[8,1.36,2.91],[4.0,1.34,.34],"brass"),
            fitting("Engraved head",[8,1.46,2.71],[1.12,.6,.09],"iron")]
    for side in (-1,1):
        pieces.append(fitting("Rag on plinth",[8+side*3.57,1.38,2.94],[.87,1.45,.27],"cloth"))
        pieces.append(fitting("Tusk socket",[8+side*4.35,2.54,8.64],[1.21,1.01,1.28],"brass"))
        pieces.append(fitting("Scrimshaw tusk",[8+side*4.66,3.50,8.64],[.98,2.27,1.02],"bone",(2,-side*22.5)))
    return pieces


def uuid(key):
    return str(uuid5(NAMESPACE_URL,"witchersbestiary:nekker_trophy/"+key))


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


paths={ASSETS/"textures/block/nekker_trophy_mount.png":mount_png, ASSETS/"textures/block/nekker_trophy_head.png":head_image}
states={}
for index,kind in enumerate(KINDS):
    groups = ("head","jaw") if index==0 else ("head","jaw","skull_"+kind)
    for wall in (False,True):
        suffix = "_wall" if wall else ""
        stem = "nekker_head"+suffix+("_"+kind if index else "")
        model = mounting(wall)+[head_cube(group,i,c,wall) for group in groups for i,c in enumerate(rig[group]["cubes"])]
        paths[ASSETS/"models/block"/(stem+".json")]=encoded({"textures":{
            "head":"witchersbestiary:block/nekker_trophy_head","mount":"witchersbestiary:block/nekker_trophy_mount",
            "particle":"witchersbestiary:block/nekker_trophy_mount"},"elements":model})
        paths[ART/(kind+("_wall" if wall else "_floor")+".bbmodel")]=encoded(bb_source(stem,model))
        for facing,angle in (("north",0),("east",90),("south",180),("west",270)):
            for face in (("wall",) if wall else ("floor","ceiling")):
                data={"model":"witchersbestiary:block/"+stem}
                if angle: data["y"]=angle
                states[f"face={face},facing={facing},skull={index}"]=data
paths[ASSETS/"blockstates/nekker_head.json"]=encoded({"variants":states})
display={
    "gui":{"rotation":[20,210,0],"translation":[0,0,0],"scale":[.76,.76,.76]},
    "ground":{"translation":[0,2,0],"scale":[.34,.34,.34]},
    "fixed":{"rotation":[0,180,0],"scale":[.69,.69,.69]},
    "thirdperson_righthand":{"rotation":[68,138,0],"translation":[0,2.4,1],"scale":[.41,.41,.41]},
    "firstperson_righthand":{"rotation":[0,207,0],"scale":[.52,.52,.52]},
}
for index,kind in enumerate(KINDS):
    name="nekker_head"+("_"+kind if index else "")
    item={"parent":"witchersbestiary:block/"+name,"display":display}
    if index==0:
        item["overrides"]=[{"predicate":{"witchersbestiary:nekker_skull":i/4},
                            "model":"witchersbestiary:item/nekker_head_"+kind} for i,kind in enumerate(KINDS) if i]
    paths[ASSETS/"models/item"/(name+".json")]=encoded(item)
for path,data in paths.items():
    if "--check" in sys.argv:
        assert path.read_bytes()==data,path
    else:
        path.parent.mkdir(parents=True,exist_ok=True)
        path.write_bytes(data)
print("Nekker: 5 collectible heads, 10 mounts, 60 block states and 10 editable displays")
