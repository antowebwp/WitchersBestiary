"""Build the Noonwraith trophy directly from the accepted entity head and pixel atlas."""
import base64
import io
from copy import deepcopy
import json
import math
import random
import sys
from pathlib import Path
from uuid import NAMESPACE_URL, uuid5

from PIL import Image, ImageDraw

ROOT = Path(__file__).resolve().parents[1]
ASSETS = ROOT / "src/main/resources/assets/witchersbestiary"
ART = ROOT / "art_source/noonwraith"
FACES = ("north", "south", "east", "west", "up", "down")
rig = json.loads((ASSETS / "geo/noonwraith.geo.json").read_bytes())["minecraft:geometry"][0]
bones = {bone["name"]: bone for bone in rig["bones"]}
texture = Image.open(ASSETS / "textures/entity/noonwraith.png").convert("RGBA")
atlas_width, atlas_height = texture.size
outputs = {}


def json_bytes(value):
    return (json.dumps(value, indent=2) + "\n").encode()


def png_bytes(img):
    buffer = io.BytesIO()
    img.save(buffer, "PNG", optimize=True)
    return buffer.getvalue()


def uv_faces(cube):
    faces = {}
    for direction, face in cube["uv"].items():
        u, v = face["uv"]
        w, h = face["uv_size"]
        faces[direction] = {"uv": [u * 16 / atlas_width, v * 16 / atlas_height,
                                    (u + w) * 16 / atlas_width, (v + h) * 16 / atlas_height],
                            "texture": "#trophy"}
    return faces


def rotate(vector, axis, degrees):
    a, b = (axis + 1) % 3, (axis + 2) % 3
    x, y = vector[a], vector[b]
    angle = math.radians(degrees)
    result = list(vector)
    result[a] = math.cos(angle) * x - math.sin(angle) * y
    result[b] = math.sin(angle) * x + math.cos(angle) * y
    return result


def element(name, center, size, faces, axis=0, angle=0):
    lo = [round(c - s / 2, 5) for c, s in zip(center, size)]
    hi = [round(c + s / 2, 5) for c, s in zip(center, size)]
    assert all(-16 <= a < b <= 32 for a, b in zip(lo, hi)), (name, lo, hi)
    result = {"name": name, "from": lo, "to": hi, "faces": faces}
    if angle:
        result["rotation"] = {"origin": [round(c, 5) for c in center], "axis": "xyz"[axis], "angle": angle}
    return result


def convert(group, index, cube):
    origin, size = cube["origin"], list(cube["size"])
    center = [a + b / 2 for a, b in zip(origin, size)]
    raw = cube.get("rotation", [0, 0, 0])
    rotation = [-raw[0], -raw[1], -raw[2]]
    axis = max(range(3), key=lambda k: abs(rotation[k]))
    angle = min((-45, -22.5, 0, 22.5, 45), key=lambda v: abs(v - rotation[axis]))
    if any(rotation):
        pivot = cube["pivot"]
        local = [c - p for c, p in zip(center, pivot)]
        for k in (2, 1, 0):
            local = rotate(local, k, rotation[k])
        center = [a + b for a, b in zip(pivot, local)]
    scale = .94
    scaled = [8 + center[0] * scale, 2.8 + (center[1] - 30.7) * scale, 6.91 + center[2] * .64]
    return element(f"{group} {index + 1}", scaled, [size[0] * scale, size[1] * scale, size[2] * .64],
                   uv_faces(cube), axis, angle)


chosen = [
    (name, i, cube)
    for name, bone in bones.items()
    if name in {"head", "jaw", "wreath"} or name.startswith("hair_")
    for i, cube in enumerate(bone["cubes"])
    if not name.startswith("hair_") or cube["origin"][1] + cube["size"][1] / 2 >= 30.9
]
# Use the living neck's material for the torn stump and the collar's linen at its edge.
parts = [convert(*part) for part in chosen]
neck_uv = uv_faces(bones["head"]["cubes"][0])
cloth_uv = uv_faces(bones["chest"]["cubes"][3])
parts.extend((
    element("Severed neck", [8.05, 4.32, 7.13], [1.73, 4.18, 1.64], neck_uv, 2, -22.5),
    element("Torn collar", [8.34, 3.35, 6.85], [2.28, 1.29, 1.86], cloth_uv, 2, -22.5),
    element("Hanging seam", [7.54, 2.49, 6.49], [.74, 1.91, .54], cloth_uv, 2, 22.5),
))

# Separate fitting patches sit outside all of the entity UVs.
rng = random.Random(168)
wood_faces = {}
for index, color in enumerate(((70, 49, 35), (93, 66, 45))):
    x, y = 16 * index, atlas_height - 16
    assert texture.crop((x, y, x + 16, y + 16)).getbbox() is None
    for v in range(16):
        for u in range(16):
            shade = rng.randint(-7, 7) + (-8 if v in (4, 10) else 0)
            texture.putpixel((x + u, y + v), tuple(c + shade for c in color) + (255,))
    wood_faces[index] = {f: {"uv": [x * 16 / atlas_width, y * 16 / atlas_height,
                                     (x + 16) * 16 / atlas_width, 16], "texture": "#trophy"} for f in FACES}

floor = [element("Ashwood foot", [8, .53, 8.15], [12, 1.06, 9.6], wood_faces[0]),
         element("Beveled edge", [8, 1.30, 8.15], [10.85, .49, 8.6], wood_faces[1]),
         element("Neck support", [8, 1.96, 7.31], [2.47, 1.22, 2.72], wood_faces[0])]
wall = [element("Ashwood wall board", [8, 8.25, 15.37], [11.1, 13.1, 1.26], wood_faces[0]),
        element("Upper trim", [8, 15.09, 15.42], [9.6, .59, 1.16], wood_faces[1]),
        element("Lower trim", [8, 1.41, 15.36], [8.5, .61, 1.28], wood_faces[1]),
        element("Wall peg", [8, 3.05, 11.44], [2.3, 1.47, 7.1], wood_faces[0])]

def resolve_coplanar_faces(elements):
    """Inset overlapping outward faces on coincident, axis-aligned planes."""
    result = deepcopy(elements)
    for i, current in enumerate(result):
        if "rotation" in current:
            continue
        for other in result[:i]:
            if "rotation" in other:
                continue
            for axis in range(3):
                if not all(min(current["to"][j], other["to"][j]) >
                           max(current["from"][j], other["from"][j]) for j in range(3) if j != axis):
                    continue
                for field, inset in (("from", .003), ("to", -.003)):
                    if current[field][axis] == other[field][axis]:
                        current[field][axis] = round(current[field][axis] + inset, 5)
    return result


display = {
    "ground": {"translation": [0, 2, 0], "scale": [.42] * 3},
    "fixed": {"rotation": [0, 180, 0], "scale": [.69] * 3},
    "thirdperson_righthand": {"rotation": [4, -105, 5], "translation": [0, 1.3, 0], "scale": [.36] * 3},
    "thirdperson_lefthand": {"rotation": [4, 105, -5], "translation": [0, 1.3, 0], "scale": [.36] * 3},
    "firstperson_righthand": {"rotation": [4, 160, -5], "translation": [-.4, 1.4, 0], "scale": [.43] * 3},
    "firstperson_lefthand": {"rotation": [4, -160, 5], "translation": [.4, 1.4, 0], "scale": [.43] * 3},
}

texture_png = png_bytes(texture)
texture_id = "witchersbestiary:block/noonwraith_head"
outputs[ASSETS / "textures/block/noonwraith_head.png"] = texture_png
for context, name, elements in (
        ("item", "noonwraith_head", parts),
        ("block", "noonwraith_head", floor + parts),
        ("block", "noonwraith_head_wall", wall + parts)):
    elements = resolve_coplanar_faces(elements)
    model = {"textures": {"trophy": texture_id, "particle": texture_id}, "elements": elements}
    if context == "item":
        model["display"] = display
    outputs[ASSETS / "models" / context / (name + ".json")] = json_bytes(model)
    if context != "item":
        continue
    namespace = "witchersbestiary:noonwraith_trophy/"
    cubes = []
    for i, part in enumerate(elements):
        r = part.get("rotation")
        rotation = [0, 0, 0]
        if r:
            rotation["xyz".index(r["axis"])] = r["angle"]
        cubes.append({"name": part["name"], "type": "cube", "uuid": str(uuid5(NAMESPACE_URL, namespace + str(i))),
                      "from": part["from"], "to": part["to"], "box_uv": False, "rotation": rotation,
                      "origin": r["origin"] if r else [8, 8, 8],
                      "faces": {key: {"uv": face["uv"], "texture": 0} for key, face in part["faces"].items()}})
    project = {
        "meta": {"format_version": "4.10", "model_format": "java_block", "box_uv": False},
        "name": name, "resolution": {"width": 16, "height": 16}, "display": display,
        "elements": cubes, "outliner": [cube["uuid"] for cube in cubes],
        "textures": [{"id": "0", "uuid": str(uuid5(NAMESPACE_URL, namespace + "atlas")),
                      "name": "noonwraith_head.png", "width": atlas_width, "height": atlas_height,
                      "uv_width": 16, "uv_height": 16, "mode": "bitmap",
                      "source": "data:image/png;base64," + base64.b64encode(texture_png).decode()}],
    }
    outputs[ART / "noonwraith_head.bbmodel"] = json_bytes(project)

# Painted from the frontal silhouette on a small pixel grid, with brighter edges
# and a stronger mouth value than the model to survive inventory scaling.
icon = Image.new("RGBA", (32, 32))
draw = ImageDraw.Draw(icon)
draw.polygon([(8,7),(12,4),(20,4),(24,7),(27,19),(28,26),(24,24),(24,28),
              (20,27),(18,30),(13,29),(11,27),(8,29),(8,24),(4,27),(5,19)], fill="#282421")
for points, color in [
    ([(9,7),(7,13),(6,21),(5,25)], "#4e433a"),
    ([(11,5),(8,14),(9,20),(8,27)], "#3c332c"),
    ([(22,6),(25,12),(26,21),(27,25)], "#4b4139"),
    ([(21,7),(23,15),(22,21),(23,26)], "#51443a"),
]:
    draw.line(points, fill=color, width=2)
draw.polygon([(13,7),(18,7),(21,10),(21,16),(19,20),(19,24),(17,26),(13,26),(10,22),(10,15),(11,10)], fill="#8b8170")
draw.polygon([(13,8),(18,8),(19,11),(18,14),(17,19),(17,24),(14,25),(12,22),(12,16)], fill="#ac9e84")
draw.polygon([(11,12),(14,11),(15,14),(13,16),(11,15)], fill="#48403a")
draw.polygon([(16,12),(19,11),(20,14),(18,16),(16,15)], fill="#413936")
draw.line([(12,13),(13,13)], fill="#e1dcc4")
draw.line([(17,13),(18,12)], fill="#e9e1c4")
draw.line([(15,13),(15,16)], fill="#c6b394")
draw.polygon([(13,17),(17,16),(18,18),(18,22),(16,24),(13,23),(12,21),(12,18)], fill="#211614")
for point in ((13,17),(15,17),(17,17),(14,23),(16,22)):
    draw.point(point, fill="#bba787")
draw.line([(13,27),(17,26),(18,28),(16,29),(13,29)], fill="#867c69", width=2)
draw.line([(8,8),(12,5),(18,5),(23,7)], fill="#957445", width=2)
for points in ([(9,7),(4,3)], [(11,6),(9,2)], [(21,6),(25,2)], [(23,7),(28,5)]):
    draw.line(points, fill="#b79a5e", width=1)
for x, y in ((4,3),(8,2),(25,2),(28,5),(6,4),(26,4)):
    draw.rectangle((x, y, x + 1, y + 1), fill="#cfb47a")
draw.rectangle((8,6,9,7), fill="#885f56")
draw.rectangle((22,6,23,7), fill="#956d60")
outputs[ASSETS / "textures/item/noonwraith_head_icon.png"] = png_bytes(icon)
outputs[ASSETS / "models/item/noonwraith_head_icon.json"] = json_bytes({
    "parent": "minecraft:item/generated",
    "textures": {"layer0": "witchersbestiary:item/noonwraith_head_icon"},
})

for path, payload in outputs.items():
    if "--check" in sys.argv:
        assert path.read_bytes() == payload, path
    else:
        path.parent.mkdir(parents=True, exist_ok=True)
        path.write_bytes(payload)
