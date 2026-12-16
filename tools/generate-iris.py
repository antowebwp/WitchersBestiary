"""Build the original Iris saber, charge atlas and editable Blockbench project."""
import base64
import io
import json
import uuid
from pathlib import Path

from PIL import Image, ImageDraw

ROOT = Path(__file__).resolve().parents[1]
ASSETS = ROOT / "src/main/resources/assets/witchersbestiary"
SOURCE = ROOT / "art/iris"

def save_json(path, value):
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(json.dumps(value, indent=2) + "\n", encoding="utf-8")

shape = []
def box(name, x, y, w, h, depth, material):
    assert -16 <= x < x+w <= 32 and -16 <= y < y+h <= 32 and depth > 0
    shape.append((name, x, y, w, h, depth, material))

# Short overlapping lengths give the cutting edge a shallow curve and a rising tip.
for i in range(24):
    y = 1.8 + i * 1.1
    x = 7.1 + 6.7 * (i / 23) ** 2.45
    width = 2.22 - 0.04*i - max(0, i-19)*0.18
    height = 1.13 if i < 23 else .78
    box(f"steel {i+1}", x, y, width, height, .58 - .011*i, "steel")
    box(f"edge {i+1}", x+width-.23, y, .31, height, .27-.005*i, "edge")
    if 1 <= i < 23:
        box(f"fuller {i+1}", x+width*.29, y, .16, height, .60-.011*i, "rune" if i % 7 != 2 else "steel")
for i in range(8):
    box(f"leather wrap {i+1}", 7.12+i*.045, -5.15+i*.75, 1.55, .75, .94, "wrap" if i%2 else "leather")
box("pommel foot", 6.87, -5.77, 1.92, .63, 1.13, "brass")
box("pommel cap", 7.02, -5.98, 1.62, .24, .93, "edge")
box("guard", 5.85, .91, 4.12, .70, 1.03, "brass")
box("downturned quillon", 5.62, .65, .73, .62, .78, "brass")
box("upper quillon", 9.56, 1.36, .86, .48, .82, "brass")
box("blade collar", 7.15, 1.55, 1.91, .44, .9, "brass")
box("oxblood inset", 7.66, 1.08, .74, .36, 1.08, "wrap")

palettes = {
    "steel": ("#454c60", "#69768a", "#9aa9bb", "#343b4e"),
    "edge": ("#8997a9", "#c5d2de", "#f0eefa", "#68778e"),
    "rune": ("#33394a", "#505d72", "#8d9aac", "#252a39"),
    "leather": ("#3e252a", "#653434", "#87504a", "#23161d"),
    "wrap": ("#512328", "#853c37", "#aa5145", "#30191d"),
    "brass": ("#82582f", "#b27e48", "#edbc78", "#5a3929"),
}
hot = [
    ("#482833","#85434b","#ae5d62","#362534"),
    ("#632735","#b73843","#e67069","#492031"),
    ("#8e1e32","#e63945","#ff9c83","#611b2b"),
    ("#ad1930","#ff4448","#ffd2ad","#7d162d"),
]
display = {
    "gui": {"rotation": [0,0,-36], "translation": [-2,-3.3,0], "scale": [.44]*3},
    "ground": {"rotation": [0,0,-30], "translation": [-2,3,0], "scale": [.34]*3},
    "fixed": {"rotation": [0,0,-36], "translation": [-2,-3,0], "scale": [.43]*3},
    "firstperson_righthand": {"rotation": [7,-10,12], "translation": [-1.1,4,0], "scale": [.46]*3},
    "firstperson_lefthand": {"rotation": [7,-10,12], "translation": [-1.1,4,0], "scale": [.46]*3},
    "thirdperson_righthand": {"rotation": [18,-90,0], "translation": [0,4,4], "scale": [.60]*3},
    "thirdperson_lefthand": {"rotation": [18,90,0], "translation": [0,4,4], "scale": [.60]*3},
}
faces = ("north", "south", "east", "west", "up", "down")
elements = []
editable = []
for name, x, y, w, h, d, material in shape:
    u = list(palettes).index(material)*8
    bounds = {"from": [round(x,4),round(y,4),round(8-d/2,4)],
              "to": [round(x+w,4),round(y+h,4),round(8+d/2,4)]}
    uv = {face:[u, (index//2)*8, u+8,(index//2+1)*8] for index,face in enumerate(faces)}
    elements.append({"name": name, **bounds, "shade": material not in ("edge","rune"),
        "faces": {face: {"texture":"#iris", "uv":[v/4 for v in rect], **({"tintindex":6 if material=="rune" else 7} if material in ("rune","edge") else {})} for face,rect in uv.items()}})
    editable.append({"name": name, **bounds, "type":"cube", "autouv":0, "box_uv":False,
        "uuid":str(uuid.uuid5(uuid.NAMESPACE_URL, f"witchersbestiary:iris/{name}")),
        "faces": {face:{"texture":0,"uv":rect} for face,rect in uv.items()}})

models = ASSETS / "models/item"
textures = ASSETS / "textures/item"
base = {"textures":{"iris":"witchersbestiary:item/iris_0","particle":"#iris"}}
save_json(models/"iris_geometry.json", {"gui_light":"front","display":display,"elements":elements})
save_json(models/"iris.json", {"parent":"witchersbestiary:item/iris_geometry", **base,
    "overrides":[{"predicate":{"witchersbestiary:iris_charge":i/4},"model":f"witchersbestiary:item/iris_{i}"} for i in range(1,5)]})

for stage in range(5):
    image = Image.new("RGBA",(64,64))
    draw = ImageDraw.Draw(image)
    for index,(material,palette) in enumerate(palettes.items()):
        for side in range(3):
            u,v = index*8,side*8
            colors = hot[stage-1] if stage and material=="rune" else palette
            if stage >= 3 and material == "edge":
                colors = ("#773547","#ba4050","#ffab92","#622b3c") if stage == 3 else ("#a5303f","#ff4e53","#ffcfaa","#822639")
            draw.rectangle((u,v,u+7,v+7),fill=colors[0 if side==0 else 3])
            draw.line((u+1,v,u+1,v+7),fill=colors[1])
            draw.line((u+2,v+1,u+2,v+5),fill=colors[2])
            draw.line((u+6,v+2,u+6,v+6),fill=colors[3])
            if material in ("steel","leather","wrap"):
                draw.line((u+3,v+4,u+5,v+4),fill=colors[1])
    image.save(textures/f"iris_{stage}.png")
    if stage:
        save_json(models/f"iris_{stage}.json", {"parent":"witchersbestiary:item/iris_geometry",
            "textures":{"iris":f"witchersbestiary:item/iris_{stage}","particle":"#iris"}})
    else:
        bitmap=io.BytesIO()
        image.save(bitmap,format="PNG")
        texture_id=str(uuid.uuid5(uuid.NAMESPACE_URL,"witchersbestiary:iris/texture"))
        save_json(SOURCE/"iris.bbmodel",{"meta":{"format_version":"4.10","model_format":"java_block","box_uv":False},
            "name":"Iris","resolution":{"width":64,"height":64},"display":display,
            "elements":editable,"outliner":[element["uuid"] for element in editable],
            "textures":[{"name":"iris_0.png","id":"0","uuid":texture_id,"mode":"bitmap",
                "width":64,"height":64,"uv_width":64,"uv_height":64,
                "source":"data:image/png;base64,"+base64.b64encode(bitmap.getvalue()).decode()}]})

# A standalone front-facing pixel icon for external catalogs.
icon = Image.new("RGBA",(64,64))
pen = ImageDraw.Draw(icon)
for name,x,y,w,h,depth,material in shape:
    corners=[]
    for a,b in ((x,y),(x+w,y),(x+w,y+h),(x,y+h)):
        corners.append((int(13+1.24*(a-7)+1.15*(b+5)), int(56+1.03*(a-7)-1.51*(b+5))))
    pen.polygon(corners,fill=palettes[material][1],outline=palettes[material][0])
icon.save(SOURCE/"iris-icon.png")
