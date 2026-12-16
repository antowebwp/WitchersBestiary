"""Build the static Foglet trophy from the remastered anatomy and a new neck."""
import base64
import io
import itertools
import json
import math
from pathlib import Path
import runpy
import sys
from uuid import NAMESPACE_URL, uuid5

ROOT = Path(__file__).resolve().parents[1]
ASSETS = ROOT / "src/main/resources/assets/witchersbestiary"
SOURCE = runpy.run_path(str(ROOT / "tools/generate-foglet.py"))
FACES = SOURCE["FACES"]
SIZE = SOURCE["SIZE"]
SCALE = 1.35
STEM = "foglet_head"

DISPLAY = {
    "gui": ([12, 161, 0], [0, 0, 0], 1.04),
    "ground": ([0, 0, -12], [0, 2.8, 0], .52),
    "fixed": ([0, 0, 0], [0, 0, -.55], 1.08),
    "firstperson_righthand": ([5, 151, -8], [-2.4, 4.5, 0], .52),
    "firstperson_lefthand": ([5, 151, -8], [-2.4, 4.5, 0], .52),
    "thirdperson_righthand": ([4, -115, 0], [0, 2, 0], .57),
    "thirdperson_lefthand": ([4, -115, 0], [0, 2, 0], .57),
}


def sculpt():
    SOURCE["build_rig"]()
    cubes = SOURCE["CUBES"]
    cubes[:] = [part for part in cubes if part[0] in ("head", "jaw")]
    cube = SOURCE["cube"]
    limb = SOURCE["limb"]
    cube("head", "Occipital slope", (0, 31.7, -3.1), (5.4, 2.1, 2.1),
         "moss", (22.5, 0, 0), east="skin", west="skin")
    cube("head", "Neck tendon core", (0, 26.95, -3.9), (3.42, 4.12, 3.38),
         "bruise", (0, 0, 0), south="skin", down="gum")
    cube("head", "Cut rim", (.02, 24.20, -3.81), (3.08, 1.45, 3.02),
         "gum", down="throat")
    cube("head", "Exposed vertebra", (.24, 23.53, -3.32), (1.01, .41, .95),
         "rib", (0, 22.5, 0))
    for index, (x, y, z, drop) in enumerate((
        (-2.05, 32.63, -2.57, 6.05), (-.85, 32.94, -2.21, 5.55),
        (.35, 33.02, -2.30, 7.72), (1.45, 32.79, -2.48, 5.35),
        (2.43, 32.32, -2.73, 6.4),
    )):
        limb("head", f"Nape root {index + 1}", (x, y, z),
             (x + .28 * (-1)**index, y - drop, z + .34), .86, .76,
             ("root", "moss", "reed")[index % 3], .16)
    return cubes


def rotate(point, axis, angle):
    result = list(point)
    a, b = (axis + 1) % 3, (axis + 2) % 3
    theta = math.radians(angle)
    result[a] = point[a] * math.cos(theta) - point[b] * math.sin(theta)
    result[b] = point[a] * math.sin(theta) + point[b] * math.cos(theta)
    return result


def java_rotation(rotation):
    # The static Java format can rotate a cuboid on one axis in 22.5 degree steps.
    # Preserve the dominant tilt. Small slopes still show on the brows and fangs.
    rx, ry, rz = rotation
    angles = [-rx, -ry, rz]
    axis = max(range(3), key=lambda index: abs(angles[index]))
    angle = max(-45, min(45, 22.5 * round(angles[axis] / 22.5)))
    if not angle and abs(angles[axis]) >= 8:
        angle = math.copysign(22.5, angles[axis])
    return axis, angle


def corners(center, size, axis, angle):
    for sign in itertools.product((-1, 1), repeat=3):
        offset = rotate([s * width / 2 for s, width in zip(sign, size)], axis, angle)
        yield [a + b for a, b in zip(center, offset)]


def bounds(parts):
    points = [p for _, c, s, a, r, _ in parts for p in corners(c, s, a, r)]
    return [(min(axis), max(axis)) for axis in zip(*points)]


def element(name, center, size, axis, angle, faces):
    model = {
        "name": name,
        "from": [round(c - s / 2, 4) for c, s in zip(center, size)],
        "to": [round(c + s / 2, 4) for c, s in zip(center, size)],
        "faces": faces,
    }
    if angle:
        model["rotation"] = {"origin": [round(c, 4) for c in center],
                             "axis": "xyz"[axis], "angle": angle}
    return model


def model(parts, offset):
    return [element(n, [c + d for c, d in zip(center, offset)], size, axis, angle, faces)
            for n, center, size, axis, angle, faces in parts]


def uuid(key):
    return str(uuid5(NAMESPACE_URL, f"witchersbestiary:foglet_trophy/{key}"))


def blockbench(stem, elements, png, display=None):
    cubes = []
    for part in elements:
        rotation = part.get("rotation")
        angles = [0, 0, 0]
        if rotation:
            angles["xyz".index(rotation["axis"])] = rotation["angle"]
        cubes.append({
            **{key: part[key] for key in ("name", "from", "to")},
            "uuid": uuid(stem + "/" + part["name"]), "type": "cube", "box_uv": False,
            "autouv": 0, "rotation": angles,
            "origin": rotation["origin"] if rotation else [8, 8, 8],
            "faces": {face: {"uv": data["uv"], "texture": 0} for face, data in part["faces"].items()},
        })
    source = {
        "meta": {"format_version": "4.10", "model_format": "java_block", "box_uv": False},
        "name": stem, "resolution": {"width": 16, "height": 16},
        "elements": cubes, "outliner": [cube["uuid"] for cube in cubes],
        "textures": [{
            "id": "0", "uuid": uuid("atlas"), "name": STEM + ".png", "mode": "bitmap",
            "width": SIZE, "height": SIZE, "uv_width": 16, "uv_height": 16,
            "source": "data:image/png;base64," + base64.b64encode(png).decode("ascii"),
        }],
    }
    if display:
        source["display"] = display
    return source


def main():
    cubes = sculpt()
    texture, _ = SOURCE["atlas"]()
    parts = []
    used_pixels = set()
    for _, name, shape, _, _ in cubes:
        size = [s * SCALE for s in shape["size"]]
        x, y, z = [o + s / 2 for o, s in zip(shape["origin"], shape["size"])]
        center = [-x * SCALE, y * SCALE, z * SCALE]
        axis, angle = java_rotation(shape.get("rotation", (0, 0, 0)))
        faces = {}
        for face in FACES:
            u, v = shape["uv"][face]["uv"]
            w, h = shape["uv"][face]["uv_size"]
            pixels = set(itertools.product(range(u, u + w), range(v, v + h)))
            assert pixels and not used_pixels.intersection(pixels), (name, face)
            assert all(0 < i < SIZE - 1 and 0 < j < SIZE - 1 and
                       texture.getpixel((i, j))[3] == 255 for i, j in pixels)
            used_pixels.update(pixels)
            uv = [u, v, u + w, v + h]
            if face in ("up", "down"):
                uv = uv[2:] + uv[:2]
            faces[face] = {"uv": [n * 16 / SIZE for n in uv], "texture": "#atlas"}
        parts.append((name, center, size, axis, angle, faces))

    (x0, x1), (y0, y1), (z0, z1) = bounds(parts)
    center_x = 8 - (x0 + x1) / 2
    center_z = 8 - (z0 + z1) / 2
    offsets = [(center_x, -y0, center_z), (center_x, 1.15 - y0, 16 - z1)]
    assert len({part[0] for part in parts}) == len(parts)
    for offset in offsets:
        assert all(-.0001 <= lo + shift < hi + shift <= 16.0001
                   for (lo, hi), shift in zip(bounds(parts), offset))

    stream = io.BytesIO()
    texture.save(stream, format="PNG", optimize=True)
    png = stream.getvalue()
    skin = "witchersbestiary:block/" + STEM
    display = {name: {"rotation": rotation, "translation": translation, "scale": [scale] * 3}
               for name, (rotation, translation, scale) in DISPLAY.items()}
    for name in ("gui", "fixed"):
        display[name]["translation"][1] = round((8 - (y1 - y0) / 2) * display[name]["scale"][1], 3)
    files = {
        ASSETS / "textures/block/foglet_head.png": png,
        ASSETS / "models/item/foglet_head.json": {
            "parent": skin, "gui_light": "side", "display": display,
        },
    }
    for stem, offset in zip((STEM, STEM + "_wall"), offsets):
        elements = model(parts, offset)
        files[ASSETS / f"models/block/{stem}.json"] = {
            "textures": {"atlas": skin, "particle": skin}, "elements": elements,
        }
        files[ROOT / f"art_source/foglet_trophy/{stem}.bbmodel"] = blockbench(
            stem, elements, png, display if stem == STEM else None)
    for path, content in files.items():
        data = content if isinstance(content, bytes) else (json.dumps(content, indent=2) + "\n").encode()
        if "--check" in sys.argv:
            assert path.read_bytes() == data, path
        else:
            path.parent.mkdir(parents=True, exist_ok=True)
            path.write_bytes(data)
    print(f"{len(parts)} closed cuboids per model, {len(used_pixels)} mapped texels, {SIZE}x{SIZE} atlas")


if __name__ == "__main__":
    main()
