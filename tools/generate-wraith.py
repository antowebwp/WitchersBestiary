"""Generate the original Wraith rig, pixel atlases, motion and Blockbench projects."""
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
ART = ROOT / "art_source/wraith"
SIZE = 256
FACES = ("north", "south", "east", "west", "up", "down")
PALETTE = {
    "cloth": (57, 52, 56), "fold": (40, 39, 45), "rag": (77, 66, 62),
    "skin": (116, 108, 101), "bone": (151, 141, 126), "void": (24, 24, 27),
    "ash": (200, 176, 146), "mist": (81, 112, 111),
}

texture = Image.new("RGBA", (SIZE, SIZE))
rng = random.Random(237)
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
    base = PALETTE[material]
    mottles = [[rng.randint(-21, 21) for _ in range(w // 3 + 2)] for _ in range(h // 3 + 2)]
    for y in range(h):
        for x in range(w):
            patch = mottles[y // 3][(x + y // 3) // 3 % len(mottles[0])]
            value = shade + patch + rng.randint(-5, 5)
            if material in {"cloth", "rag", "skin", "fold"}:
                value += 10 if x == (y // 2 + h) % w else 0
                value -= 10 if y > h * .77 else 0
            if material in {"bone", "rag", "mist"}:
                value += 11 - 18 * y / h
            if material in {"cloth", "rag", "skin"}:
                value += (6 if y % 7 == 1 and x % 5 == 0 else 0) - (8 if patch < -14 else 0)
            if material in {"ash", "void"}:
                value = shade + rng.randint(-3, 3)
            alpha = round(214 - 110*y/max(1,h-1)) if material == "mist" else 255
            texture.putpixel((u + x, v + y), tuple(round(max(0, min(255, c + value))) for c in base) + (alpha,))
    return {"uv": [u, v], "uv_size": [w, h]}


def bone(name, pivot, parent=None):
    bones[name] = {"name": name, "pivot": pivot, "cubes": []}
    if parent:
        assert parent in bones
        bones[name]["parent"] = parent


def part(group, label, center, size, material, rotation=None, faces=None, *, uv_size=None):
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
    pose(data, {name: list(zip(times, points)) for name, points in tracks.items()})


def geometry():
    bone("root",[0,0,0])
    bone("body",[0,22,0],"root")
    bone("head",[0,33,-.4],"body")
    bone("hood",[0,37,0],"head")
    bone("jaw",[0,34.25,-1.55],"head")
    bone("mantle",[0,31,1.5],"body")
    bone("shroud_turn",[0,21,0],"body")
    bone("hem",[0,21,0],"shroud_turn")
    bone("veil",[0,12,.4],"hem")
    for name,x in (("stream_left",-1.6),("stream_center",0),("stream_right",1.6)):
        bone(name,[x,13,.4],"veil")
    part("body","Wrapped torso",[0,28,0],[7.3,11,3.8],"cloth",[-5,0,0])
    sinew("body","Torn diagonal sash",(-3,25,-2.2),(2.7,31,-2.5),1.25,.55,"rag")
    for side,name in ((-1,"left"),(1,"right")):
        p=lambda x,y,z:(side*x,y,z)
        sinew("body","Sunken ribs "+name,p(.55,25.2,-1.98),p(2.4,29.4,-2.17),1.23,.64,"fold")
        sinew("mantle","Burial mantle "+name,p(1.85,30.4,1.37),p(3.2,22.1,2.75),3.1,1.17,"cloth")
        sinew("body","Shoulder folds "+name,p(2.45,31.8,-.05),p(4.89,29.5,.02),2.3,3.4,"rag")
        arm,fore,hand=(f"{joint}_{name}" for joint in ("arm","fore","hand"))
        shoulder,elbow,wrist=p(3.75,30.6,-.18),p(5.82,24.2,.11),p(6.51,18.9,-2.17)
        bone(arm,shoulder,"body")
        bone(fore,elbow,arm)
        bone(hand,wrist,fore)
        sinew(arm,"Rotten sleeve "+name,shoulder,elbow,2.02,2.28,"cloth",.8)
        sinew(arm,"Unstitched sleeve flap "+name,p(4.7,27.2,1.18),p(5.65,22.5,2.18),1.01,.51,"rag")
        sinew(fore,"Wrapped ulna "+name,elbow,wrist,1.31,1.28,"skin",.7)
        sinew(fore,"Frayed cuff "+name,p(6.1,22.1,-.36),p(6.37,20.9,-1.18),1.47,1.50,"rag",.58)
        sinew(hand,"Metacarpals "+name,wrist,p(6.71,17.35,-2.7),1.56,1.06,"skin")
        for digit in range(5):
            x=6.10+.31*digit
            inset=abs(digit-2)
            a=p(x,17.59+inset*.15,-2.9)
            b=p(x+(digit-2)*.17,16.65+inset*.28,-3.36)
            c=p(x+(digit-2)*.14,15.84+inset*.42,-3.76)
            sinew(hand,f"Finger {name} {digit}",a,b,.32,.42,"bone",.22)
            sinew(hand,f"Hook {name} {digit}",b,c,.23,.29,"skin",.15)

    part("head","Recess behind the skull",[0,36.9,.03],[5.52,6.96,3.2],"void")
    sinew("hood","Hood crown",(0,38.1,1.91),(-.29,41.18,-.94),5.8,2.68,"cloth",.55)
    part("hood","Fold at nape",[0,36.78,1.96],[5.68,6.55,1.43],"fold",[-5,0,1])
    part("head","Receding cranium",[0,37.63,-.98],[4.36,3.43,2.22],"skin",[6,0,0])
    part("head","Frontal bone",[0,38.11,-1.83],[3.62,1.55,.72],"bone",[6,0,-2])
    part("head","Upper maxilla",[.07,35.02,-1.61],[2.62,1.32,1.24],"skin",[6,0,-3])
    part("head","Nasal cavity",[.02,35.96,-2.18],[.74,1.12,.31],"void",[0,0,6])
    part("head","Short nasal ridge",[.01,36.70,-2.25],[.57,.53,.43],"skin",[25,0,0])
    part("head","Palate shadow",[.10,34.42,-1.89],[2.21,1.15,.57],"void")
    sinew("jaw","Fractured mandible",(-.98,33.45,-2.04),(1.02,33.59,-2.10),.56,.72,"skin")
    for side in (-1,1):
        sinew("hood",f"Edge of the cowl {side}",(side*2.12,39.92,-1.98),(side*2.95,32.35+side*.62,-1.54),1.56,1.62,"rag")
        sinew("hood",f"Side fold {side}",(side*2.25,39.03,.63),(side*3.03,32.16+side*.41,.20),1.81,2.02,"cloth")
        sinew("head",f"Zygomatic arch {side}",(side*.94,36.12,-2.16),(side*1.95,36.44,-1.53),.62,.64,"skin")
        part("head",f"Deep orbit {side}",[side*.99,37.14,-2.12],[1.36,.94,.32],"void",[0,side*9,side*7])
        part("head",f"Faint point in orbit {side}",[side*1.04,37.09,-2.30],[.14,.13,.10],"ash")
        sinew("head",f"Supraorbital rim {side}",(side*.36,37.64,-2.24),(side*1.79,37.77,-1.84),.42,.46,"bone")
        sinew("jaw",f"Mandibular hinge {side}",(side*1.26,34.94,-1.06),(side*.98,33.53,-1.99),.48,.64,"skin")
        for i in range(3):
            part("head",f"Worn upper teeth {side} {i}",[side*(.19+i*.30),34.66+i*.041,-2.23],[.20,.27+i*.021,.21],"skin",[0,0,side*(i*4)])
            if side>0 or i!=2:
                part("jaw",f"Lower teeth {side} {i}",[side*(.20+i*.28),33.89+i*.038,-2.23],[.19,.22,.20],"skin")
    for i in range(11):
        x=(i%6-2.5)*1.16
        z=-1.57 if i<6 else 1.57
        stop=9.9+(i*7%8)*.93
        sinew("hem",f"Uneven burial panel {i}",(x,23,z),(x*.64+(i%3-1)*.35,stop,z*1.1+.53),
              1.27 if i<6 else 1.45,.67,"cloth" if i%3 else "rag",.45,
              {"north":"fold"} if i%4==1 else None)
    for i in range(8):
        x=(i%4-1.5)*1.18
        z=(i//4-.5)*2.53
        strand="stream_center" if abs(x)<.7 else "stream_left" if x<0 else "stream_right"
        sinew(strand,f"Fraying ectoplasm {i}",(x,14+i%3,z),
              (x*.55+(i%3-1)*.26,4+(i*9%7)*.89,z+.97), .67,.49,"mist" if i%3 else "fold",.28)


def motion():
    zero=(0,0,0)
    for name,length,lean,drift in (("idle",100,-3,0),("float",40,-12,2),("chase",26,-26,5)):
        c=clip(name,length,True)
        t=(0,length*.24,length*.48,length*.73,length)
        keyed(c,t,{
            "body":[(lean,0,-1),(lean+2,2,1),(lean-2,0,2),(lean+1,-2,-2),(lean,0,-1)],
            "head":[(1,0,2),(3,4,-1),(-4,-7,5),(2,3,0),(1,0,2)],
            "hood":[zero,(2,0,2),(-3,1,-3),(1,-1,1),zero],
            "arm_left":[(drift,0,2),(drift+5,3,4),(drift-3,-2,-1),(drift-1,1,1),(drift,0,2)],
            "arm_right":[(drift-2,0,-1),(drift-5,-3,1),(drift+4,2,-3),(drift+1,0,1),(drift-2,0,-1)],
            "mantle":[(drift,0,0),(drift+5,2,-2),(drift-2,0,2),(drift+2,-2,1),(drift,0,0)],
            "hem":[(drift*2,-3,-4),(drift*2+8,5,6),(drift*2+3,7,3),(drift*2-4,-5,-7),(drift*2,-3,-4)],
            "veil":[(drift*2+4,2,3),(drift*2-5,-6,-2),(drift*2+5,1,6),(drift*2+11,6,0),(drift*2+4,2,3)],
            "stream_left":[(-3,1,-4),(3,-6,-8),(8,0,5),(-6,4,8),(-3,1,-4)],
            "stream_center":[(1,0,-2),(-4,1,3),(3,0,5),(7,-1,-4),(1,0,-2)],
            "stream_right":[(3,1,5),(7,3,6),(-5,-4,-5),(-2,0,-8),(3,1,5)],
        })
        track(c,"root",list(zip(t,[(0,.3,0),(0,1.13,0),(0,.48,0),(0,-.25,0),(0,.3,0)])),"position")
    for name,side,contact in (("attack",1,6),("followup",-1,5)):
        arm="arm_left" if side>0 else "arm_right"
        fore=arm.replace("arm","fore")
        c=clip(name,12)
        keyed(c,(0,3,contact,9,12),{
            "body":[zero,(5,side*13,side*4),(-24,side*-16,side*-4),(-7,side*-9,0),zero],
            "head":[zero,(-7,side*-3,0),(13,side*11,side*4),(4,side*4,0),zero],
            arm:[zero,(10,side*9,side*20),(86,side*7,side*-10),(43,side*-20,side*-17),zero],
            fore:[zero,(46,side*1,0),(13,0,0),(28,0,0),zero],
            "hem":[zero,(9,0,side*6),(17,side*3,-side*4),(5,0,0),zero],
        })
    for name,n,body,head,jaw,arms in (
        ("scream",22,(-18,0,0),(-18,0,8),-34,(44,5,31)),
        ("hurt",9,(13,0,10),(-13,16,-7),-9,(12,3,12)),
        ("summon_illusions",16,(-8,0,-4),(-5,9,0),-14,(62,2,38)),
        ("vanish",12,(-25,0,6),(9,0,-2),-12,(34,1,4)),
        ("appear",10,(-22,0,4),(9,0,-4),-12,(32,0,10)),
    ):
        c=clip(name,n)
        keyed(c,(0,round(n*.55),n),{
            "body":[zero,body,zero],"head":[zero,head,zero],"jaw":[zero,(jaw,0,0),zero],
            "arm_left":[zero,arms,zero],"arm_right":[zero,(arms[0],-arms[1],-arms[2]),zero],
        })
    for name,sign in (("materialize",1),("dematerialize",-1)):
        c=clip(name,8)
        keyed(c,(0,3,8),{"veil":[zero,(sign*18,sign*7,0),zero],"mantle":[zero,(sign*13,0,sign*4),zero]})
    c=clip("death",20,hold=True)
    keyed(c,(0,7,20),{"body":[zero,(-16,0,14),(-24,0,41)],"head":[zero,(16,9,-14),(29,15,-28)],"jaw":[zero,(-29,0,0),(-5,0,0)]})
    track(c,"root",[(0,zero),(9,(0,-3,0)),(20,(0,-9,0))],"position")


def export(form):
    def uid(key):
        return str(uuid5(NAMESPACE_URL, f"witchersbestiary:{form}/" + key))


    def reflect(vector):
        return [-vector[0], vector[1], vector[2]]


    def reflect_rotation(vector):
        return [-vector[0], -vector[1], vector[2]]


    elements, groups, bb_animations = [], {}, []
    for key, data in bones.items():
        group = {"name": key, "uuid": uid(key), "origin": reflect(data["pivot"]),
                 "rotation": reflect_rotation(data.get("rotation", [0, 0, 0])), "children": [], "isOpen": False}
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
        title = "animation.wraith." + name
        animations[title] = details
        animators = {}
        for key, channels in details["bones"].items():
            frames = []
            for channel, points in channels.items():
                for time, value in points.items():
                    assert 0 <= float(time) <= details["animation_length"]
                    coordinates = reflect_rotation(value) if channel == "rotation" else value if channel == "scale" else reflect(value)
                    frames.append({"channel": channel, "data_points": [dict(zip("xyz", coordinates))],
                                   "time": float(time), "interpolation": "linear",
                                   "uuid": uid(f"{name}/{key}/{channel}/{time}")})
            animators[uid(key)] = {"name": key, "type": "bone", "keyframes": frames}
        loop = "hold" if details["loop"] == "hold_on_last_frame" else "loop" if details["loop"] else "once"
        bb_animations.append({"name": title, "uuid": uid(title), "loop": loop, "length": details["animation_length"],
                              "snapping": 20, "animators": animators})

    png = io.BytesIO()
    texture.save(png, format="PNG", optimize=True)
    atlas = png.getvalue()
    bb = {"meta": {"format_version": "4.10", "model_format": "bedrock", "box_uv": False},
          "name": form.replace("_", " ").title(), "model_identifier": form, "visible_box": [4, 4, 1.25],
          "resolution": {"width": SIZE, "height": SIZE}, "elements": elements, "outliner": [groups["root"]],
          "textures": [{"id": "0", "uuid": uid("texture"), "name": form+".png", "mode": "bitmap",
                        "width": SIZE, "height": SIZE, "uv_width": SIZE, "uv_height": SIZE,
                        "source": "data:image/png;base64," + base64.b64encode(atlas).decode("ascii")}],
          "animations": bb_animations}
    geometry = {"format_version": "1.12.0", "minecraft:geometry": [{
        "description": {"identifier": "geometry."+form, "texture_width": SIZE, "texture_height": SIZE,
                        "visible_bounds_width": 4,
                        "visible_bounds_height": 4,
                        "visible_bounds_offset": [0, 1, 0]},
        "bones": [{k: v for k, v in data.items() if v != []} for data in bones.values()]}]}


    outputs = {
        ASSETS / f"geo/{form}.geo.json": encoded(geometry),
        ASSETS / f"textures/entity/{form}.png": atlas,
        ART / f"{form}.bbmodel": encoded(bb),
    }
    print(f"{form}: {len(elements)} cubes, {len(bones)} bones, {len(clips)} clips")
    return outputs, animations


def encoded(document):
    formatted = json.dumps(document, indent=2)
    vector = r"\[\s*(-?\d+(?:\.\d+)?(?:,\s*-?\d+(?:\.\d+)?)*)\s*\]"
    return (re.sub(vector, lambda match: "[" + " ".join(match[1].split()) + "]", formatted) + "\n").encode()





if __name__ == "__main__":
    geometry()
    motion()
    outputs, animations = export("wraith")
    outputs[ASSETS / "animations/wraith.animation.json"] = encoded({
        "format_version": "1.8.0", "animations": animations
    })
    for path, data in outputs.items():
        if "--check" in sys.argv:
            assert path.read_bytes() == data, path
        else:
            path.parent.mkdir(parents=True, exist_ok=True)
            path.write_bytes(data)
