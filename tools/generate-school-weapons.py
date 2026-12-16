"""Build the twelve original school sword models and their pixel-material atlases."""
import json
import math
from pathlib import Path

from PIL import Image, ImageColor

ASSETS = Path(__file__).resolve().parents[1] / "src/main/resources/assets/witchersbestiary"
REFERENCE = json.loads((ASSETS / "models/item/steel_hunter_sword.json").read_text())
FACES = ("north", "south", "east", "west", "up", "down")
# Profile stations are (height, center offset, half width). Silver forgings use separate dies.
PROFILES = {
    "wolf": (
        [(0,0,1.22),(3,0,1.38),(18,0,1.02),(23,0,.79),(26,0,.02)],
        [(0,0,1.05),(2,0,1.42),(15,0,1.15),(22,0,.85),(28,0,.02)]),
    "cat": (
        [(0,0,.84),(9,.27,.76),(18,1.1,.69),(24,2.4,.43),(26,3.0,.02)],
        [(0,0,1.12),(2,0,.73),(15,.13,.69),(22,.45,.56),(28,1.25,.02)]),
    "bear": (
        [(0,0,1.68),(3,0,1.89),(17,0,1.66),(23,0,1.45),(26,0,.02)],
        [(0,0,1.28),(3,0,1.74),(19,0,1.52),(25,0,1.18),(29,0,.02)]),
    "griffin": (
        [(0,0,1.46),(3,0,1.14),(12,0,1.19),(21,0,1.04),(27,0,.02)],
        [(0,0,.91),(3,0,1.46),(13,0,1.32),(22,0,.97),(29,0,.02)]),
    "viper": (
        [(0,-.12,1.02),(6,.68,.94),(12,.85,.86),(18,.45,.75),(24,1.2,.51),(27,2.05,.02)],
        [(0,0,.79),(4,-.54,.9),(10,-.62,.84),(17,.4,.8),(22,.76,.53),(27,.12,.02)]),
    "manticore": (
        [(0,0,1.13),(6,.38,1.14),(17,1.46,1.43),(22,2.15,1.14),(26,2.98,.02)],
        [(0,0,1.15),(8,.37,1.03),(19,1.52,1.38),(25,2.52,.83),(28,3.23,.02)]),
}
FITTINGS = {
    "wolf": ("56606a", "87949d", "ac653e", "472a25"),
    "cat": ("363742", "827983", "b17871", "402334"),
    "bear": ("695142", "b49972", "a2784c", "463227"),
    "griffin": ("8b673b", "d2a762", "527685", "283c50"),
    "viper": ("544731", "a99763", "6e9171", "293633"),
    "manticore": ("704a31", "c79256", "4d8883", "564139"),
}
MATERIALS = ("edge", "bevel", "blade", "fuller", "iron", "trim", "inlay", "hide", "binding", "engraving")


def rgb(hex_color):
    return ImageColor.getrgb("#" + hex_color)


def atlas(file, school, silver):
    edge, bevel, blade, fuller = ("e5f4fa","b3cbd8","8bafc3","567482") if silver else (
        "aebbc4","7f929f","53616c","374650")
    iron, trim, inlay, hide = FITTINGS[school]
    if silver:
        iron = {"wolf":"54636b","cat":"4e4754","bear":"6d625a","griffin":"796641",
                "viper":"505d48","manticore":"66574a"}[school]
    colors = [edge, bevel, blade, fuller, iron, trim, inlay, hide, trim, inlay]
    image = Image.new("RGB", (128, 128))
    for index, (material, color) in enumerate(zip(MATERIALS, colors)):
        base = rgb(color)
        u, v = (index % 8) * 16, (index // 8) * 64
        for y in range(64):
            for x in range(16):
                local = x % 8
                side = -11 if x >= 8 else 0
                grain = ((x * 19 + y * 31 + x*y*7) % 17) - 8
                if material in ("edge","bevel","blade","fuller"):
                    value = grain // 2 + side + (10 if local in (1, 2) else -5)
                    value += 6 if (y + 3*local) % 23 in (0, 1, 2) else 0
                elif material in ("hide","binding"):
                    value = grain + side + (11 if (y + local//2) % 7 in (1, 2) else -7)
                else:
                    value = grain + side + (18 if local in (1, 2) else -3)
                    if material == "engraving":
                        value += 19 if abs(local-3) == (y//3) % 4 else -11
                image.putpixel((u+x, v+y), tuple(max(0,min(255,c+value)) for c in base))
    image.save(file)


class Sword:
    def __init__(self):
        self.parts = []

    def box(self, name, x, y, width, length, depth, material, angle=0, z=8, blade_uv=None):
        low = [8+x-width/2, y, z-depth/2]
        high = [8+x+width/2, y+length, z+depth/2]
        assert all(-16 <= a < b <= 32 for a,b in zip(low,high)), name
        index = MATERIALS.index(material)
        u, v = (index % 8)*16, (index//8)*64
        top, bottom = blade_uv or (0, 60)
        faces = {}
        for face in FACES:
            side = 8 if face in ("east","west","down") else 0
            uv = [u+side+.25, v+top+.15, u+side+7.75, v+bottom-.15]
            faces[face] = {"texture":"#atlas", "uv":[round(pin/8,5) for pin in uv]}
        part = {"name":name, "from":[round(p,4) for p in low], "to":[round(p,4) for p in high],
                "faces":faces}
        if angle:
            part["rotation"] = {"axis":"z","angle":angle,"origin":[8+x,y+length/2,z]}
        self.parts.append(part)

    def bar(self, name, x, y, length, width, depth, material, angle):
        self.box(name, x, y-length/2, width, length, depth, material, angle)

    def blade(self, profile, school, silver):
        tip = profile[-1][0]
        for (start, c0, w0), (end, c1, w1) in zip(profile,profile[1:]):
            delta = max(abs(c1-c0), abs(w1-w0))
            count = max(1, math.ceil(delta/.22))
            for n in range(count):
                sample = (n+.5)/count
                lo = start+(end-start)*n/count
                hi = start+(end-start)*(n+1)/count
                center = c0+(c1-c0)*sample
                width = (w0+(w1-w0)*sample)*2
                depth = (.72 if school == "bear" else .52) * (1-.65*lo/tip)
                uv = (60*(1-hi/tip),60*(1-lo/tip)+.4)
                self.box("Sharpened edge",center,lo,width,hi-lo,depth*.34,"edge",blade_uv=uv)
                self.box("Bevel",center,lo,width*.82,hi-lo,depth*.68,"bevel",blade_uv=uv)
                core = center if school not in ("cat","manticore") else center-width*.11
                self.box("Blade face",core,lo,width*.58,hi-lo,depth,"blade",blade_uv=uv)
                if width > .7 and hi < tip*(.83 if silver else .75):
                    for z in (8-depth/2-.012,8+depth/2+.012):
                        self.box("Fuller",core,lo,width*(.19 if silver else .13),hi-lo,.035,"fuller",z=z,blade_uv=uv)

    def hilt(self, school, silver):
        self.box("Leather grip",0,-6.7,1.35,6.45,1.28,"hide")
        for turn in range(7):
            self.box("Grip winding",0,-6.46+turn*.88,1.44,.22,1.37,"hide",22.5)
        for y in (-7.0,-.8):
            self.box("Ferrule",0,y,1.53,.39,1.5,"trim")
        self.box("Guard block",0,-.61,2.06,1.17,1.86,"iron")
        self.box("Collar facing",0,.43,1.60,.40,1.15,"trim")
        self.box("School seal",0,-.29,.70,.68,2.02,"engraving")
        quillons = {
            "wolf": [(1.48,-.10,1.9,.75,1.14,45),(2.62,.34,1.32,.59,.9,45),(3.25,.87,.82,.59,.78,22.5)],
            "cat": [(1.37,-.46,1.6,.48,.84,45),(2.26,-1.02,1.05,.46,.74,22.5),(2.53,-1.54,.73,.40,.65,0)],
            "bear": [(1.58,-.06,2.25,.95,1.43,45),(2.82,-.79,1.68,.96,1.21,45),(3.54,-1.3,1.0,1.08,1.34,0)],
            "griffin": [(1.54,.00,1.95,.58,1.06,45),(2.61,.64,1.75,.54,.88,45),(3.43,1.23,1.22,.47,.69,22.5)],
            "viper": [(1.39,-.08,1.6,.63,1.00,45),(2.24,.21,1.2,.57,.84,45),(2.74,.87,1.05,.44,.74,0)],
            "manticore": [(1.43,-.23,1.72,.70,1.12,45),(2.4,-.83,1.37,.59,.93,22.5),(2.85,-1.66,1.28,.49,.79,22.5)],
        }
        upward = school in ("wolf","griffin","viper")
        for side in (-1,1):
            for i,(x,y,length,width,depth,angle) in enumerate(quillons[school]):
                lift = .22 if silver and i else 0
                self.bar("Forged quillon",side*x,y+lift,length,width,depth,
                         "iron" if i==1 else "trim", (1 if upward else -1)*-side*angle)
            x,y,*_ = quillons[school][1]
            self.box("Quillon stud",side*x,y-.15,.42,.38,1.24,"inlay")
        pommels = {
            "wolf": [(0,-7.95,1.64,.81,1.42,0),(0,-8.22,.94,.71,1.24,45)],
            "cat": [(0,-7.9,1.12,.93,1.31,45),(0,-8.14,.58,.61,.98,45)],
            "bear": [(0,-8.21,2.03,1.16,1.72,0),(0,-8.46,1.52,.32,1.43,0)],
            "griffin": [(0,-8.45,1.53,1.27,1.38,0),(0,-8.60,.81,.62,1.06,45)],
            "viper": [(-.40,-8.1,.67,1.15,1.22,22.5),(.40,-8.1,.67,1.15,1.22,-22.5)],
            "manticore": [(0,-8.06,1.70,.96,1.47,45),(.32,-8.43,.68,.76,1.19,-22.5)],
        }
        for i,(x,y,width,length,depth,angle) in enumerate(pommels[school]):
            self.box("Pommel",x,y,width,length,depth,"trim" if i else "iron",angle)
        self.box("Pommel pin",0,-7.67,.43,.45,1.77,"inlay")
        for z in (7.64,8.36):
            for i in range(3):
                self.box("Maker's rune",0,1.12+i*.68,.55,.55,.025,"engraving",z=z)
                part = self.parts[-1]
                part["shade"] = False
                part["faces"] = {
                    "north" if z < 8 else "south": {"texture":"#rune","uv":[0,0,16,16]}
                }


def write_model(name, value):
    (ASSETS / f"models/item/{name}.json").write_text(
        json.dumps(value, indent=2) + "\n", encoding="utf-8")


def main():
    rune_colors = ("776a5d", "ff7430", "75d5ff", "ffcd55", "be73ed", "87cb63")
    for number,color in enumerate(rune_colors):
        rune = Image.new("RGBA",(8,8))
        for y, line in enumerate(("........", "...xx...", "..x..x..", "...xx...", "...xx...", "..x..x..", "...xx...", "........")):
            for x,pixel in enumerate(line):
                if pixel == "x":
                    rune.putpixel((x,y),rgb(color)+(255,))
        rune.save(ASSETS / f"textures/item/school_rune_{number}.png")

    for school, profiles in PROFILES.items():
        for silver, profile in enumerate(profiles):
            name = school + ("_silver_sword" if silver else "_steel_sword")
            sword = Sword()
            sword.blade(profile, school, silver)
            sword.hilt(school, silver)
            display = dict(REFERENCE["display"])
            display["gui"] = dict(rotation=[12,19,-42],translation=[-.6,-.9,0],scale=[.48]*3)
            for hand in ("righthand","lefthand"):
                display["firstperson_"+hand] = dict(
                    rotation=[20,0,15],translation=[-.6,4.6,1.1],scale=[.37]*3)
            display["fixed"] = dict(rotation=[0,180,0],translation=[0,-.8,0],scale=[.56]*3)
            texture = "witchersbestiary:item/" + name
            model = dict(gui_light="front",display=display,
                         textures=dict(atlas=texture,particle="#atlas",rune="witchersbestiary:item/school_rune_0"),
                         elements=sword.parts)
            glow = range(1,6) if school == "wolf" else (3,) if school == "bear" else ()
            if glow:
                write_model(name+"_geometry",model)
                overrides = []
                for number in glow:
                    variant = f"{name}_rune_{number}"
                    write_model(variant, {"parent":f"witchersbestiary:item/{name}_geometry",
                        "textures":{"rune":f"witchersbestiary:item/school_rune_{number}"}})
                    overrides.append({"predicate":{"witchersbestiary:signature_glow":number/5},
                                      "model":f"witchersbestiary:item/{variant}"})
                model = {"parent":f"witchersbestiary:item/{name}_geometry","overrides":overrides}
            write_model(name,model)
            atlas(ASSETS / f"textures/item/{name}.png", school, silver)


if __name__ == "__main__":
    main()
