"""Generate original unicorn armor atlas sections."""
from pathlib import Path
import json
from PIL import Image, ImageDraw

ROOT = Path(__file__).resolve().parents[1] / "src/main/resources/assets/witchersbestiary"
model_path = ROOT / "geo/unicorn.geo.json"
model = json.loads(model_path.read_text())
bones = model["minecraft:geometry"][0]["bones"]
cubes = [
    dict(origin=[-5.69,16,-7],size=[11.38,9.6,15],uv=[0,384]),
    dict(origin=[-6.32,19,-12],size=[12.64,5.6,6],uv=[66,384]),
    dict(origin=[-6.38,18,6],size=[12.76,6.8,7],uv=[110,384]),
    dict(origin=[-4.64,17,-14],size=[9.28,7,4],uv=[160,384]),
]
bones[:] = [bone for bone in bones if bone["name"] != "armor_shell"]
bones.append({"name": "armor_shell", "parent": "body", "pivot": [0, 20.16, 0], "cubes": cubes})
model_path.write_text(json.dumps(model, indent=2) + "\n")
base = Image.open(ROOT / "textures/entity/unicorn.png").convert("RGBA")
materials = {
    "leather": ((119, 74, 44), (174, 114, 66), (71, 45, 34)),
    "iron": ((136, 151, 160), (215, 224, 225), (70, 86, 97)),
    "gold": ((173, 107, 32), (247, 199, 91), (101, 62, 29)),
    "diamond": ((45, 156, 155), (120, 231, 223), (29, 96, 109)),
}
for name, (body, rim, shadow) in materials.items():
    atlas = base.copy()
    draw = ImageDraw.Draw(atlas)
    for cube in cubes:
        x, y = cube["uv"]
        w, h, depth = [int(dim + .99999) for dim in cube["size"]]
        right, bottom = x + 2 * (w + depth), y + h + depth
        draw.rectangle((x,y,right,bottom),fill=shadow)
        draw.rectangle((x+1,y+1,right-1,bottom-1),fill=body)
        draw.line((x+1,y+1,right-1,y+1),fill=rim)
        draw.line((x+1,y+depth,right-1,y+depth),fill=rim)
        for i in range(x+4,right-1,5):
            draw.point((i,y+depth+1),fill=rim)
            draw.point((i,bottom-2),fill=shadow)
    atlas.save(ROOT / f"textures/entity/unicorn_armor_{name}.png")
