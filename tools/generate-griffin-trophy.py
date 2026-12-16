"""Export static Griffin trophies from the current Griffin palette."""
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
ART = ROOT / "art_source/griffin"
FACES = ("north", "south", "east", "west", "up", "down")
RESOLUTION = 128
ATLAS = "witchersbestiary:block/griffin_head"

# The first fifteen tiles use the original Griffin's texels, including both iris and brow.
MATERIALS = {"mane": 5, "crown": 23, "ivory": 4, "chest": 3, "barred": 8, "coverts": 7,
             "rufous": 6, "pinion": 9, "beak": 11, "talon": 10, "iris": 14, "socket": 15,
             "down": 16, "sienna": 17, "enamel": 19}
uv = {}
image = Image.new("RGB", (RESOLUTION, RESOLUTION), (55, 36, 31))
with Image.open(ASSETS / "textures/entity/griffin.png") as source:
    for i, (material, tile) in enumerate(MATERIALS.items()):
        sx, sy = tile % 5 * 96, tile // 5 * 96
        x, y = i % 4 * 32 + 4, i // 4 * 32 + 4
        image.paste(source.crop((sx, sy, sx + 24, sy + 24)).convert("RGB"), (x, y))
        uv[material] = [x / 8, y / 8, (x + 24) / 8, (y + 24) / 8]
draw = ImageDraw.Draw(image)
draw.rectangle((96, 96, 127, 127), fill=(90, 55, 39))
for y in range(99, 127, 3):
    delta = (y * 7) % 18
    draw.line([(96, y), (109, y), (116, y + 1), (127, y + 1)],
              fill=(104 + delta, 63 + delta, 43 + delta // 2))
uv["walnut"] = [12.5, 12.5, 15.5, 15.5]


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


detail("lower neck", [8, 5.2, 8.20], [6.8, 6.4, 5.3], "coverts", ("x", -22.5))
detail("pale throat", [8, 6.25, 6.85], [5.15, 5.75, 3.85], "down", ("x", -22.5))
detail("sloping crown", [8, 10.55, 7.55], [6.5, 4.1, 5.7], "mane", ("x", 22.5))
detail("dorsal skull", [8, 11.7, 8.7], [5.4, 3.1, 3.5], "crown", ("x", 22.5))
detail("pale face", [8, 9.75, 6.4], [5.75, 3.9, 3.3], "ivory")
detail("nasal bridge", [8, 10.2, 4.82], [3.6, 2.6, 2.15], "beak", ("x", 22.5))
detail("upper bill", [8, 9.65, 3.53], [3.0, 1.9, 1.95], "talon", ("x", -22.5))
detail("downturned hook", [8, 9.05, 2.87], [1.9, 1.75, 1.1], "talon", ("x", 22.5))
detail("mandible", [8, 8.5, 4.3], [2.75, 1.05, 2.7], "beak", ("x", -22.5))

for sign, outward in ((-1, "west"), (1, "east")):
    def side(x, y, z):
        return [round(8 + sign * x, 4), y, z]

    detail("orbital rim", side(2.7, 10.2, 5.84), [1.15, 1.96, 2.85], "socket", ("y", sign * 45))
    detail("amber iris", side(3.10, 10.2, 5.45), [.22, 1.54, 2.35], "socket", ("y", sign * 45),
           {outward: "iris"})
    detail("low slanted brow", side(2.75, 11.12, 5.65), [1.15, .76, 2.85], "ivory", ("z", sign * 22.5))
    detail("nostril", side(1.36, 10.05, 4.17), [.18, .38, .6], "socket", ("y", sign * 22.5))
    for i in range(4):
        detail("cheek feather", side(3.0+i*.22, 9.95-i*.78, 6.7+i*.57),
               [1.18, .89, 3.06+i*.15], "ivory" if i<2 else "down", ("x", -22.5))
        detail("crown feather", side(.67+i*.73, 12.52-i*.37, 9+i*.22),
               [1.1, .9, 3.53-i*.25], "crown" if i%2==0 else "mane", ("x", 22.5))
        detail("back hackle", side(3.22+i*.22, 10.5-i*1.36, 9.5-i*.1),
               [1.17, 2.55, 2.27], ("sienna","rufous","coverts","pinion")[i], ("x", -22.5))
    for i in range(3):
        detail("overlapping bib vane", side(.65+i*1.1, 5.6+i*.46, 5.5+i*.31),
               [1.32, 3.22, .75], ("ivory","down","chest")[i], ("x", -22.5))


def translated(element, dz):
    out = {**element, "from": [*element["from"][:2], round(element["from"][2]+dz, 4)],
           "to": [*element["to"][:2], round(element["to"][2]+dz, 4)]}
    if "rotation" in element:
        pivot = element["rotation"]["origin"]
        out["rotation"] = {**element["rotation"], "origin": [*pivot[:2], round(pivot[2]+dz, 4)]}
    return out


floor = [
    cuboid("plinth lower edge",[8,.53,7.8],[11.9,1.06,10.9],"walnut"),
    cuboid("plinth bevel", [8,1.35,7.8],[10.8,.9,9.8],"sienna"),
    cuboid("dark collar", [8,2.15,8.15],[7.8,1.25,6.2],"socket"),
] + head
wall = [
    cuboid("wall backing",[8,7.9,15.55],[11.8,13.6,.9],"walnut"),
    cuboid("relieved shield",[8,7.9,14.87],[10.25,12.05,.7],"sienna"),
    cuboid("mount collar",[8,5.8,13.68],[7.75,6.35,1.9],"socket"),
] + [translated(part, 3.99) for part in head]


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
outputs = {ASSETS / "textures/block/griffin_head.png": png}
for name, elements in (("griffin_head", floor), ("griffin_head_wall", wall)):
    validate(elements, name.endswith("_wall"))
    outputs[ASSETS / "models/block" / f"{name}.json"] = encoded({
        "textures": {"atlas": ATLAS, "particle": ATLAS}, "elements": elements})
    bb = {
        "meta": {"format_version": "4.10", "model_format": "java_block", "box_uv": False},
        "name": name, "resolution": {"width": RESOLUTION, "height": RESOLUTION}, "elements": [], "outliner": [],
        "textures": [{"id": "0", "name": "griffin_head.png", "width": RESOLUTION, "height": RESOLUTION,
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
