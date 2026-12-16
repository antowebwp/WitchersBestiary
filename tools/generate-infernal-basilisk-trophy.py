"""Export static Infernal Basilisk trophies from the live basalt, bone and ember palette."""
import argparse
import base64
import io
import itertools
import json
import math
from pathlib import Path
from uuid import NAMESPACE_URL, uuid5

from PIL import Image, ImageDraw

ROOT = Path(__file__).resolve().parents[1]
ASSETS = ROOT / "src/main/resources/assets/witchersbestiary"
ART = ROOT / "art_source/infernal_basilisk"
FACES = ("north", "south", "east", "west", "up", "down")
RESOLUTION = 128
ATLAS = "witchersbestiary:block/infernal_basilisk_head"

# Tile indices match the existing Infernal Basilisk atlas.
MATERIALS = {"basalt": 0, "plate": 1, "ember": 2, "belly": 3, "bone": 4,
             "horn": 5, "claw": 6, "mouth": 7, "iris": 10, "leather": 11,
             "metal": 12, "scale": 13, "fissure": 14}
uv = {}
image = Image.new("RGB", (RESOLUTION, RESOLUTION), (43, 35, 36))
with Image.open(ASSETS / "textures/entity/infernal_basilisk.png") as source:
    for i, (material, tile) in enumerate(MATERIALS.items()):
        sx, sy = tile % 5 * 96, tile // 5 * 96
        x, y = i % 4 * 32 + 4, i // 4 * 32 + 4
        image.paste(source.crop((sx, sy, sx + 24, sy + 24)).convert("RGB"), (x, y))
        uv[material] = [x / 8, y / 8, (x + 24) / 8, (y + 24) / 8]
draw = ImageDraw.Draw(image)
draw.rectangle((68, 100, 91, 123), fill=(78, 48, 35))
for y in range(103, 123, 3):
    variation = y * 7 % 16
    draw.line([(68,y),(79,y),(83,y+1),(91,y+1)], fill=(96+variation,58+variation,40))
uv["walnut"] = [8.5, 12.5, 11.5, 15.5]


def cuboid(name, center, size, material, rotation=None, accent=None):
    element = {
        "name": name,
        "from": [round(v - d / 2, 4) for v, d in zip(center, size)],
        "to": [round(v + d / 2, 4) for v, d in zip(center, size)],
        "faces": {face: {"uv": uv[(accent or {}).get(face, material)], "texture": "#atlas"} for face in FACES},
    }
    if rotation:
        axis, angle = rotation
        element["rotation"] = {"origin": center, "axis": axis, "angle": angle}
    return element


head = []
def detail(*args, **kwargs):
    head.append(cuboid(*args, **kwargs))


detail("swept neck", [8,6.2,8.65], [7.2,6.7,4.65], "basalt", ("x",-22.5))
detail("segmented throat", [8,6.25,7.35], [5.3,5.2,3.25], "belly", ("x",-22.5))
detail("cranium", [8,9.65,7.45], [7.1,4.9,5.25], "basalt")
detail("sloping crown", [8,11.7,7.45], [5.3,2.7,4.4], "plate", ("x",22.5))
detail("bony maxilla", [8,9.15,4.68], [5.45,2.2,4.0], "bone")
detail("broad squared nose", [8,9.04,3.05], [4.55,1.95,1.54], "bone", accent={"north":"plate"})
detail("dark gape", [8,7.94,4.84], [4.8,.58,4.05], "mouth")
detail("lower mandible", [8,7.24,4.78], [5.08,1.36,4.14], "scale", accent={"down":"bone"})
detail("upper midline plate", [8,10.4,5.0], [3.65,.88,3.9], "bone", ("x",22.5))

for sign, outward in ((-1,"west"),(1,"east")):
    def side(x,y,z):
        return [round(8+sign*x, 4),y,z]
    detail("deep orbital rim", side(3.1,9.84,5.65), [1.25,1.91,2.72], "claw", ("y",sign*22.5))
    detail("amber slit eye", side(3.72,9.9,5.48), [.22,1.36,1.88], "claw", ("y",sign*22.5), {outward:"iris"})
    detail("low bone brow", side(3.20,10.87,5.61), [1.42,.86,3.2], "bone", ("x",22.5))
    detail("nostril", side(2.25,9.31,2.81), [.26,.45,.68], "claw")
    for i in range(3):
        detail("exposed tooth", side(2.35,7.90,3.82+i*.63), [.34,.78-i*.1,.28], "bone", ("x",-22.5))
        detail("cheek armor", side(3.36-i*.18,8.5-i*.86,6.15+i*.64),
               [1.64,1.06,3.0-i*.1], ("plate","ember","scale")[i], ("x",22.5))
        detail("neck plates", side(3.25-i*.53,7.56+i*1.38,9.30),
               [1.82,1.53,2.71], ("basalt","plate","fissure")[i], ("x",-22.5))
    for i in range(2):
        detail("red orbital horn", side(2.08+i*1.43,12.42-i*.88,8.55+i*.34),
               [1.31,1.65,3.34-i*.46], "horn", ("x",22.5))
        detail("horn tip", side(2.08+i*1.43,12.19-i*.88,10.01+i*.32),
               [.7,.84,1.6-i*.18], "horn", ("x",22.5))
detail("crest spine", [8,13.37,9.25],[1.42,1.82,3.64],"horn",("x",22.5))

def translated(element, dz):
    out = {**element, "from": [*element["from"][:2], round(element["from"][2]+dz, 4)],
           "to": [*element["to"][:2], round(element["to"][2]+dz, 4)]}
    if "rotation" in element:
        pivot = element["rotation"]["origin"]
        out["rotation"] = {**element["rotation"], "origin": [*pivot[:2], round(pivot[2]+dz, 4)]}
    return out


floor = [
    cuboid("walnut plinth",[8,.49,7.05],[11.8,.98,10.05],"walnut"),
    cuboid("basalt bevel",[8,1.27,7.05],[10.7,.65,9.20],"basalt"),
    cuboid("bronze inset",[8,1.65,7.05],[9.7,.19,8.28],"metal"),
    cuboid("raised display collar",[8,2.45,8.15],[7.25,1.60,5.63],"plate"),
    cuboid("engraved plaque",[8,1.04,2.32],[3.42,.74,.35],"metal"),
] + head
wall = [
    cuboid("walnut wall shield",[8,7.85,15.6],[11.6,14.35,.8],"walnut"),
    cuboid("basalt shield face",[8,7.85,14.86],[10.6,12.94,.74],"basalt"),
    cuboid("carved mounting collar",[8,6.15,13.69],[7.3,6.4,1.8],"plate"),
    cuboid("shield brass stud left",[3,13.55,14.42],[.57,.57,.25],"metal"),
    cuboid("shield brass stud right",[13,13.55,14.42],[.57,.57,.25],"metal"),
    cuboid("engraved plaque",[8,2.24,14.26],[3.65,1.05,.58],"metal"),
] + [translated(part, 3.8) for part in head]


def validate(elements, wall_mount):
    for part in elements:
        for point in itertools.product(*zip(part["from"], part["to"])):
            point = list(point)
            if "rotation" in part:
                rotation = part["rotation"]
                axis = "xyz".index(rotation["axis"])
                j, k = (axis+1)%3, (axis+2)%3
                pivot = rotation["origin"]
                angle = math.radians(rotation["angle"])
                a, b = point[j]-pivot[j], point[k]-pivot[k]
                point[j], point[k] = (pivot[j]+a*math.cos(angle)-b*math.sin(angle),
                                      pivot[k]+a*math.sin(angle)+b*math.cos(angle))
            assert 2<=point[0]<=14 and 0<=point[1]<=16 and (6 if wall_mount else 2)<=point[2]<=16, (part["name"],point)


def encoded(value):
    return (json.dumps(value, indent=2) + "\n").encode()


png = io.BytesIO()
image.save(png, format="PNG", optimize=True)
png = png.getvalue()
outputs = {ASSETS / "textures/block/infernal_basilisk_head.png": png}
for name, elements in (("infernal_basilisk_head", floor), ("infernal_basilisk_head_wall", wall)):
    validate(elements, name.endswith("_wall"))
    outputs[ASSETS / "models/block" / f"{name}.json"] = encoded({
        "textures": {"atlas": ATLAS, "particle": ATLAS}, "elements": elements})
    bb = {
        "meta": {"format_version": "4.10", "model_format": "java_block", "box_uv": False},
        "name": name, "resolution": {"width": RESOLUTION, "height": RESOLUTION}, "elements": [], "outliner": [],
        "textures": [{"id": "0", "name": "infernal_basilisk_head.png", "width": RESOLUTION, "height": RESOLUTION,
                      "source": "data:image/png;base64," + base64.b64encode(png).decode()}],
    }
    for i, part in enumerate(elements):
        node_id = str(uuid5(NAMESPACE_URL, f"witchersbestiary:{name}/{i}"))
        rotation = part.get("rotation", {})
        angles = [rotation.get("angle",0) if rotation.get("axis")==axis else 0 for axis in "xyz"]
        bb["elements"].append({"name": part["name"], "type": "cube", "uuid": node_id,
                               "from": part["from"], "to": part["to"], "origin": rotation.get("origin",[8,8,8]),
                               "rotation": angles,
                               "faces": {face: {"uv": [v * 8 for v in data["uv"]], "texture": 0}
                                         for face, data in part["faces"].items()}})
        bb["outliner"].append(node_id)
    outputs[ART / f"{name}.bbmodel"] = encoded(bb)

parser = argparse.ArgumentParser(description=__doc__)
parser.add_argument("--check", action="store_true")
if parser.parse_args().check:
    for path, content in outputs.items():
        assert path.read_bytes() == content, path
else:
    ART.mkdir(parents=True, exist_ok=True)
    for path, content in outputs.items():
        path.write_bytes(content)
print(f"{len(floor)} floor and {len(wall)} wall trophy cuboids")
