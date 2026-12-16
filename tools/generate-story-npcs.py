"""Build the original Story NPC geometry, painted atlases and editable Blockbench sources."""
import argparse
import base64
import io
import json
import math
import random
import re
import uuid
from pathlib import Path

from PIL import Image

import story_npc_expansion as expansion

ROOT = Path(__file__).resolve().parents[1]
ASSETS = ROOT / "src/main/resources/assets/witchersbestiary"
ART = ROOT / "art_source/story_npc"
SIZE = 1024
LEGACY_ROW_WIDTH = 512
FACES = ("north", "south", "east", "west", "up", "down")
PALETTE = {
    "skin": (171, 115, 81), "tan": (147, 96, 72), "ivory": (185, 127, 99), "umber": (134, 91, 68),
    "coal": (44, 36, 34), "brown": (73, 46, 32), "grey": (111, 104, 95), "lip": (115, 58, 50),
    "sclera": (190, 168, 143), "iris": (71, 84, 68), "scar": (126, 65, 52),
    "linen": (143, 130, 104), "tunic": (85, 51, 42), "wool": (64, 69, 53), "travel": (92, 67, 50),
    "leather": (79, 51, 35), "edge": (118, 84, 54), "sole": (48, 35, 29),
    "fur": (133, 119, 102), "iron": (98, 105, 104), "dark_iron": (58, 66, 66),
    "brass": (166, 122, 62), "red": (111, 48, 44), "hood": (67, 62, 68),
    "pants": (56, 52, 51),
}
OUTFITS = ("peasant", "traveler", "guard")


def clean(values):
    return [round(value, 4) for value in values]


class Rig:
    def __init__(self, body):
        self.body = body
        self.bones = {}
        self.labels = {}
        self.texture = Image.new("RGBA", (SIZE, SIZE))
        self.rng = random.Random(703 if body == "male" else 709)
        self.u = self.v = 1
        self.shelf = 0
        self.row_width = LEGACY_ROW_WIDTH

    def bone(self, name, pivot, parent=None):
        assert name not in self.bones and (parent is None or parent in self.bones)
        self.bones[name] = {"name": name, "pivot": clean(pivot), "cubes": []}
        if parent:
            self.bones[name]["parent"] = parent
        return name

    def module(self, kind, choice, parent):
        key = f"v__{kind}__{choice}__{parent}"
        if key not in self.bones:
            self.bone(key, self.bones[parent]["pivot"], "chest_breathe" if parent == "chest" else parent)
        return key

    def paint(self, width, height, material, tone):
        width, height = max(2, math.ceil(width * 2)), max(2, math.ceil(height * 2))
        if self.u + width + 1 >= self.row_width:
            self.u, self.v, self.shelf = 1, self.v + self.shelf + 1, 0
        u, v = self.u, self.v
        assert v + height + 1 < SIZE, (self.body, material, u, v)
        self.u += width + 1
        self.shelf = max(self.shelf, height)
        base = PALETTE[material]
        patches = [[self.rng.randrange(-13, 14) for _ in range(width // 3 + 1)] for _ in range(height // 3 + 1)]
        for y in range(height):
            for x in range(width):
                grain = patches[y // 3][x // 3] + self.rng.randrange(-3, 4)
                if material in {"coal", "brown", "grey"}:
                    grain += 8 if (x + y // 4) % 5 == 0 else -2
                if material in {"linen", "wool", "tunic", "red", "travel", "hood"}:
                    grain += (5 if y % 4 == 0 else -3) + (5 if x == 0 else 0)
                if material in {"iron", "dark_iron", "brass"}:
                    grain += round(18 * (1 - y / height)) + (12 if x == 0 else 0)
                if material in {"sclera", "iris", "lip"}:
                    grain = 0
                light = tone + grain + round(6 - 12 * y / height)
                self.texture.putpixel((u + x, v + y), tuple(max(0, min(255, c + light)) for c in base) + (255,))
        return {"uv": [u, v], "uv_size": [width, height]}

    def box(self, bone, label, center, size, material, rotation=None):
        assert min(size) > 0
        w, h, d = size
        uv = {face: self.paint(x, y, material, light) for face, (x, y), light in
              zip(FACES, ((w, h), (w, h), (d, h), (d, h), (w, d), (w, d)), (4, -4, -7, -2, 13, -15))}
        cube = {"origin": clean(c - s / 2 for c, s in zip(center, size)), "size": clean(size), "uv": uv}
        if rotation:
            cube.update(rotation=rotation, pivot=clean(center))
        self.labels[bone, len(self.bones[bone]["cubes"])] = label
        self.bones[bone]["cubes"].append(cube)


def human(body):
    rig = Rig(body)
    box, bone, module = rig.box, rig.bone, rig.module
    female = body == "female"
    w = 3.52 if female else 4.12
    hip = 1.69 if female else 1.61
    arm = 1.83 if female else 2.06
    shoulder = w + .47
    head_y = 26.1 if female else 26.55
    bone("root", (0, 0, 0))
    bone("pelvis", (0, 13.5, 0), "root")
    bone("torso", (0, 15, 0), "pelvis")
    bone("chest", (0, 19.3, 0), "torso")
    bone("chest_breathe", (0, 19.3, 0), "chest")
    bone("neck", (0, head_y-2.65, 0), "chest")
    bone("head", (0, head_y-2.42, -.08), "neck")
    box("pelvis", "Trousers seat", (0, 13.88, .12), (6.3 if female else 6.45, 2.78, 3.8), "pants")
    box("torso", "Waist", (0, 16.5, 0), (5.37 if female else 6.05, 4.65, 3.55), "linen")
    box("chest_breathe", "Tapered rib cage", (0, 20.42, 0), (w * 1.79, 4.5, 3.85), "linen")
    box("neck", "Neck", (0, head_y-3.27, 0), (2.12, 2.0, 2.0), "skin")
    for side, sign in (("l", 1), ("r", -1)):
        x = sign * shoulder
        sx = sign * hip
        bone("shoulder_"+side, (x, 21.73, 0), "chest")
        bone("upper_arm_"+side, (x, 21.42, 0), "shoulder_"+side)
        bone("forearm_"+side, (x, 17.12, 0), "upper_arm_"+side)
        bone("hand_"+side, (x, 12.96, 0), "forearm_"+side)
        box("upper_arm_"+side, "Upper sleeve", (x, 19.2, 0), (arm, 4.9, arm+ .04), "linen")
        box("forearm_"+side, "Forearm", (x, 15.1, -.05), (arm-.34, 4.35, arm-.25), "skin")
        box("hand_"+side, "Palm", (x, 12.12, -.15), (arm-.44, 1.84, 1.45), "skin")
        box("hand_"+side, "Thumb", (x-sign*.66, 12.45, -.67), (.55, 1.02, .63), "tan")
        bone("thigh_"+side, (sx, 13.34, 0), "pelvis")
        bone("lower_leg_"+side, (sx, 7.42, -.07), "thigh_"+side)
        bone("foot_"+side, (sx, 1.88, 0), "lower_leg_"+side)
        box("thigh_"+side, "Trousers", (sx, 10.39, 0), (2.83, 6.11, 2.9), "pants")
        box("lower_leg_"+side, "Boot shaft", (sx, 4.92, .09), (2.5, 5.55, 2.63), "leather")
        box("foot_"+side, "Foot", (sx, 1.0, -.51), (2.65, 1.8, 3.94), "leather")
        box("foot_"+side, "Stacked sole", (sx, .245, -.55), (2.75, .45, 4.04), "sole")
    faces(rig, head_y)
    hairstyles(rig, head_y)
    garments(rig, female, shoulder, arm, w, hip)
    return rig


def faces(rig, y):
    box, module = rig.box, rig.module
    traits = {
        "male": ((4.82, 4.17, 2.95, "tan", "brown", False), (5.13, 4.69, 3.54, "skin", "grey", True)),
        "female": ((4.63, 4.2, 2.72, "ivory", "coal", False), (4.96, 4.28, 3.27, "umber", "brown", False)),
    }
    for i, (width, depth, jaw, skin, brow, beard) in enumerate(traits[rig.body], 1):
        key = f"{rig.body}_{i:02}"
        layer = module("face", key, "head")
        front = -depth / 2
        box(layer, "Cranium", (0, y+.73, .19), (width, 3.9, depth), skin)
        box(layer, "Cheek plane", (0, y-.42, -.47), (width-.28, 1.53, depth-.3), skin)
        box(layer, "Jaw", (0, y-1.54, -.12), (jaw, 1.48, depth-.54), skin)
        box(layer, "Chin", (0, y-2.18, -.54), (jaw-.69, .43, depth-1.32), skin)
        box(layer, "Nose bridge", (0, y-.26, front-.17), (.59 if i==1 else .75, 1.40, .75), skin,
            (9 if i==1 else -7, 0, 0))
        box(layer, "Nose tip", (0, y-.78, front-.5), (.81 if i==1 else .98, .45, .72), skin)
        mouth_z = -.12-(depth-.54)/2-.10
        box(layer, "Mouth", (0, y-1.58, mouth_z), (1.12 if i==1 else 1.36, .14, .13), "lip")
        for side, sign in (("l", 1), ("r", -1)):
            x = sign * width * .237
            box(layer, "Ear "+side, (sign * width/2, y-.16, .04), (.48, 1.08, .83), skin)
            box(layer, "Eye "+side, (x, y+.03, front-.34), (.95, .42, .27), "sclera")
            box(layer, "Iris "+side, (x+.05, y+.015, front-.495), (.38, .37, .12), "iris")
            box(layer, "Brow "+side, (x, y+.48, front-.31), (1.15, .22 if i==1 else .34, .28), brow,
                (0, 0, sign*(5 if i==1 else -8)))
            lid = rig.bone(f"blink__{key}__{side}", (x, y+.23, front-.53), "head")
            box(lid, "Eyelid "+side, (x, y+.025, front-.53), (1.01, .48, .20), skin)
        if beard:
            box(layer, "Chin beard", (0, y-1.98, -1.05), (jaw+.13, 1.43, 2.55), "grey")
            box(layer, "Beard point", (0, y-2.64, -1.44), (2.45, .62, 1.51), "grey")
            for sign in (-1, 1):
                box(layer, "Beard cheek", (sign*1.67, y-1.15, -1.35), (.78, 1.37, 1.87), "grey")
                box(layer, "Moustache", (sign*.5, y-1.31, mouth_z-.12), (1.12, .31, .43), "grey", (0, 0, -sign*10))
            box(layer, "Old brow scar", (-1.72, y+.78, front+.02), (.11, .79, .12), "scar", (0, 0, 20))
        elif i == 2:
            box(layer, "Beauty mark", (.91, y-.63, front-.22), (.15, .14, .12), "brown")


def hairstyles(rig, y):
    box, m = rig.box, rig.module
    short = m("hair", "short_gray", "head")
    box(short, "Cropped ash crown", (0, y+2.62, .1), (5.38, .79, 4.96), "grey")
    box(short, "Crown ridge", (-.56, y+3.04, -.36), (3.32, .42, 3.21), "grey", (0, 0, 4))
    box(short, "Broken forelock", (-1.69, y+2.30, -2.13), (1.1, .57, .92), "grey", (0, 0, 13))
    box(short, "Sweep", (.69, y+2.33, -2.19), (3.48, .65, .86), "grey", (0, 0, -8))
    box(short, "Nape", (0, y+.50, 2.02), (5.18, 3.32, .88), "grey")
    for sign in (-1, 1):
        box(short, "Hairline", (sign*2.46, y+.91, .49), (.66, 2.78, 3.58), "grey")
    for hair, material, braid in (("loose_brown", "brown", False), ("braid_black", "coal", True)):
        layer = m("hair", hair, "head")
        box(layer, "Parted crown", (0, y+2.68, .08), (5.5, .96, 5.17), material)
        box(layer, "Parting ridge", (-.47, y+3.08, -.58), (3.69, .36, 3.02), material, (0, 0, 7))
        box(layer, "Back fall", (0, y-.22 if braid else y-1.05, 2.27), (5.47, 4.40 if braid else 6.50, 1.14), material)
        for sign in (-1, 1):
            box(layer, "Temple lock", (sign*2.5, y+.26, -.12), (.71, 4.63, 3.91), material,
                (0, 0, sign*4))
            box(layer, "Side sweep", (sign*1.62, y+2.25, -2.13), (1.96, .72, .64), material,
                (0, 0, -sign*18))
        if braid:
            for step in range(5):
                box(layer, "Braid knot", (2.45+step*.058, y-.95-step*.80, -1.73),
                    (.81-step*.06, .97, .83-step*.065), material, (6, 0, (-1)**step*18))
            box(layer, "Braid tie", (2.71, y-4.48, -1.77), (.59, .32, .62), "edge")
    hood = m("hair", "hood", "head")
    box(hood, "Crown overhang", (0, y+2.73, .16), (5.93, 1.17, 5.58), "hood")
    box(hood, "Hood back", (0, y-.21, 2.48), (5.60, 4.72, 1.02), "hood")
    for sign in (-1, 1):
        box(hood, "Hood opening", (sign*2.81, y-.31, -.04), (.66, 5.04, 5.03), "hood", (0, 0, sign*4))
        box(hood, "Opening seam", (sign*2.78, y-.18, -2.52), (.26, 5.02, .27), "edge")
    box(hood, "Hood nape", (0, y-2.84, .91), (5.9, 1.41, 3.72), "hood")


def garments(rig, female, shoulder, arm, width, hip):
    box, m = rig.box, rig.module
    for style, fabric in (("peasant", "tunic"), ("traveler", "travel"), ("guard", "dark_iron")):
        chest = m("outfit", style, "chest")
        torso = m("outfit", style, "torso")
        pelvis = m("outfit", style, "pelvis")
        box(chest, "Doublet", (0, 20.17, -.06), (width*1.79+.19, 4.25, 4.18), fabric)
        box(torso, "Tapered waistcloth", (0, 16.55, -.03), (5.67 if female else 6.37, 4.59, 4.02), fabric)
        box(pelvis, "Waist belt", (0, 14.48, -.07), (6.8, .83, 4.23), "leather")
        box(pelvis, "Buckle", (.56, 14.50, -2.26), (.95, .80, .31), "brass")
        for sign in (-1, 1):
            if style != "guard":
                box(chest, "Lapel", (sign*.63, 21.18, -2.20), (.59, 2.40, .29),
                    "linen" if style=="peasant" else "edge", (0, 0, sign*29))
            if style == "peasant" and female:
                side = "l" if sign == 1 else "r"
                thigh = m("outfit", style, "thigh_"+side)
                box(thigh, "Split skirt front", (sign*hip, 10.77, -1.71), (3.23, 6.26, .64), "tunic")
                box(thigh, "Split skirt back", (sign*hip, 10.77, 1.64), (3.23, 6.26, .64), "tunic")
                box(thigh, "Skirt side", (sign*(hip+1.47), 10.74, 0), (.43, 6.27, 3.55), "tunic")
        if style == "traveler":
            box(chest, "Shearling mantle back", (0, 21.58, 1.96), (width*2+.05, 1.92, 1.20), "fur")
            box(torso, "Coat back", (0, 16.68, 1.94), (5.50 if female else 6.32, 4.15, .91), "travel")
            for sign in (-1, 1):
                side = "l" if sign == 1 else "r"
                leg = m("outfit", style, "thigh_"+side)
                box(leg, "Split coat tail", (sign*hip, 11.60, 1.74), (3.26, 4.02, .78), "travel")
        if style == "guard":
            box(chest, "Breastplate", (0, 20.33, -2.08), (width*1.66, 3.68, .87), "iron")
            box(chest, "Raised keel", (0, 20.37, -2.61), (.33, 3.2, .25), "dark_iron")
            for band in range(3):
                box(torso, "Abdominal lame", (0, 17.92-band*.83, -2.04),
                    (5.48 if female else 5.96, .84, .54), "iron")
        for side, sign in (("l", 1), ("r", -1)):
            x = sign * shoulder
            up = m("outfit", style, "upper_arm_"+side)
            fa = m("outfit", style, "forearm_"+side)
            box(up, "Outer upper sleeve", (x, 19.45, 0), (arm+.26, 4.18, arm+.32), fabric)
            if style != "peasant":
                box(up, "Shoulder cap", (x+sign*.09, 21.37, -.04), (arm+.56, 1.33, arm+.8),
                    "iron" if style=="guard" else "fur")
                box(fa, "Bracer", (x, 14.77, -.07), (arm+.11, 2.88, arm+.11),
                    "iron" if style=="guard" else "leather")
                box(fa, "Bracer binding", (x, 13.55, -.07), (arm+.18, .32, arm+.18), "edge")
            else:
                box(fa, "Linen cuff", (x, 16.88, -.06), (arm-.05, .87, arm), "linen")
            if style == "guard":
                knee = m("outfit", style, "lower_leg_"+side)
                box(knee, "Shin plate", (sign*hip, 5.0, -1.13), (2.44, 4.04, .61), "iron")
                box(knee, "Ridge", (sign*hip, 5.0, -1.46), (.28, 3.65, .17), "dark_iron")
    chest = m("acc", "satchel", "chest")
    box(chest, "Shoulder harness", (-1.2, 20.22, -2.25), (.55, 5.01, .23), "edge", (0, 0, -30))
    torso = m("acc", "satchel", "torso")
    box(torso, "Cross harness", (1.11, 16.44, -2.24), (.55, 4.57, .24), "edge", (0, 0, -31))
    belt = m("acc", "satchel", "pelvis")
    box(belt, "Hip pouch", (2.86, 13.36, -1.78), (2.31, 2.28, 1.38), "leather")
    box(belt, "Pouch flap", (2.86, 14.12, -2.43), (2.42, .82, .38), "edge")
    box(belt, "Pouch clasp", (2.87, 13.78, -2.68), (.47, .54, .22), "brass")
    scarf = m("acc", "scarf", "chest")
    box(scarf, "Wound scarf", (0, 22.39, -.07), (4.05, 1.0, 3.4), "red", (0, 0, -7))
    box(scarf, "Fold", (0, 22.59, -.21), (3.62, .52, 3.48), "red", (0, 0, 5))
    box(scarf, "Scarf tail", (1.03, 20.86, -2.43), (1.13, 2.6, .34), "red", (0, 0, 12))


def candlekeeper(rig):
    chest = rig.module("outfit", "candlekeeper", "chest")
    torso = rig.module("outfit", "candlekeeper", "torso")
    pelvis = rig.module("outfit", "candlekeeper", "pelvis")
    rig.box(chest, "Waxed brown waistcoat", (0, 20.03, -.05), (6.97, 4.22, 4.24), "travel")
    rig.box(torso, "Fitted waistcoat", (0, 16.48, -.1), (6.08, 4.59, 3.96), "travel")
    rig.box(torso, "Apron bib", (0, 17.66, -2.16), (3.18, 3.69, .42), "leather")
    rig.box(pelvis, "Apron skirt", (0, 12.2, -2.18), (4.80, 4.78, .47), "leather", (5, 0, 0))
    rig.box(pelvis, "Apron hem", (0, 10.06, -2.39), (4.64, .25, .30), "edge")
    rig.box(pelvis, "Wax stain", (.64, 13.25, -2.52), (.73, .87, .11), "linen")
    for sign, side in ((-1,"r"),(1,"l")):
        sleeve = rig.module("outfit", "candlekeeper", "upper_arm_"+side)
        forearm = rig.module("outfit", "candlekeeper", "forearm_"+side)
        rig.box(sleeve, "Rolled linen sleeve", (sign*4.81, 19.45, 0), (2.53, 4.16, 2.57), "linen")
        rig.box(forearm, "Linen cuff", (sign*4.81, 16.86, -.08), (2.35, .81, 2.40), "linen")
        rig.box(chest, "Apron shoulder tie", (sign*1.40, 20.6, -2.22), (.34, 3.67, .25), "edge", (0, 0, sign*11))
    rig.box(torso, "Leather waist tie", (0, 14.51, -2.23), (6.29, .46, .39), "leather")


def clip(length, loop, rotation, position=None):
    entries = {bone: {"rotation": channels} for bone, channels in rotation.items()}
    for bone, channel in (position or {}).items():
        entries.setdefault(bone, {})["position"] = channel
    return {"loop": loop, "animation_length": length, "bones": entries}


def retarget_motion():
    merchant = json.loads((ASSETS/"animations/arcane_merchant.animation.json").read_text(encoding="utf-8"))["animations"]
    raw = lambda name: merchant["animation.merchant."+name]["bones"]

    def remap(tracks, rules):
        result = {}
        for old, (new, scale, center) in rules.items():
            channel = tracks[old]["rotation"]
            shift = [sum(v[i] for v in list(channel.values())[:-1]) / max(1, len(channel)-1)
                     if center else 0 for i in range(3)]
            result[new] = {t: clean((v[i]-shift[i])*scale for i in range(3)) for t,v in channel.items()}
        return result

    idle = remap(raw("idle"), {"torso": ("torso", .64, True), "head": ("head", .56, True),
                               "arm_left": ("upper_arm_l", .48, True), "arm_right": ("upper_arm_r", .48, True)})
    walk = remap(raw("walk"), {"torso": ("torso", .62, True), "head": ("head", .61, True),
        "leg_left": ("thigh_l", .78, True), "leg_right": ("thigh_r", .78, True),
        "arm_left": ("upper_arm_l", .78, True), "arm_right": ("upper_arm_r", .78, True)})
    # Restore modest heel lift at the human knee and ankle rather than inheriting merchant boot offsets.
    knee = [[-6,0,0],[-34,0,0],[-13,0,0],[-4,0,0]]
    ankle = [[5,0,0],[16,0,0],[5,0,0],[-5,0,0]]
    for side, phase in (("l", 0), ("r", 2)):
        for stem, angles in (("lower_leg_", knee), ("foot_", ankle)):
            walk[stem+side] = {str(i/4): angles[(i+phase)%4] for i in range(5)}
    bob = {"root": {"0":[0,0,0],".25":[0,-.21,0],".5":[0,0,0],".75":[0,-.21,0],"1":[0,0,0]}}
    greet = remap(raw("greet"), {"torso": ("torso", .68, False), "head": ("head", .75, False),
                                 "arm_right": ("upper_arm_r", .65, False), "sleeve_right": ("forearm_r", .66, False)})
    zero = [0,0,0]
    return {
        "idle": clip(6, True, idle),
        "walk": clip(1, True, walk, bob),
        "greet": clip(1.4, False, greet),
        "talk": clip(4, True, {
            "torso":{"0":zero,"1":[-2,3,0],"2.1":[1,-2,0],"4":zero},
            "head":{"0":zero,".6":[4,0,2],"1.3":[-2,1,0],"2.7":[6,-1,-1],"4":zero},
            "upper_arm_r":{"0":zero,".55":[-18,-10,-6],"1.5":[-12,-9,-5],"2.1":zero,"4":zero},
            "forearm_r":{"0":zero,".55":[-32,0,-5],"1.15":[-29,-6,-1],"2.1":zero,"4":zero},
            "upper_arm_l":{"0":zero,"2.26":zero,"2.87":[-18,3,7],"3.28":[-16,4,6],"4":zero},
            "forearm_l":{"0":zero,"2.32":zero,"2.89":[-28,2,8],"3.34":[-31,2,7],"4":zero}}),
        "think": clip(2.4, False, {"head":{"0":zero,".6":[11,9,-6],"1.8":[8,9,-5],"2.4":zero},
            "upper_arm_r":{"0":zero,".6":[-41,2,5],"1.8":[-40,1,4],"2.4":zero},
            "forearm_r":{"0":zero,".6":[-74,2,3],"1.8":[-72,2,3],"2.4":zero}}),
        "surprise": clip(1.4, False, {"torso":{"0":zero,".22":[-9,0,2],"1.4":zero},
            "head":{"0":zero,".2":[-17,0,0],".64":[-7,0,0],"1.4":zero},
            "upper_arm_l":{"0":zero,".35":[-17,-5,12],"1.4":zero},
            "upper_arm_r":{"0":zero,".35":[-19,3,-12],"1.4":zero},
            "forearm_l":{"0":zero,".35":[-24,0,5],"1.4":zero},
            "forearm_r":{"0":zero,".35":[-26,0,-5],"1.4":zero}}),
        "disagree": clip(1.8, False, {"head":{"0":zero,".3":[5,-14,-2],".6":[6,12,3],
            ".94":[5,-8,-1],"1.25":[3,4,0],"1.8":zero},
            "torso":{"0":zero,".47":[-4,4,1],"1.8":zero},
            "upper_arm_r":{"0":zero,".55":[-19,-5,-8],"1.8":zero},
            "forearm_r":{"0":zero,".55":[-34,-3,-4],"1.8":zero}}),
    }


def encoded(data):
    formatted = json.dumps(data, indent=2, ensure_ascii=False)
    vector = r"\[\s*(-?\d+(?:\.\d+)?(?:,\s*-?\d+(?:\.\d+)?)*)\s*\]"
    return (re.sub(vector, lambda m: "["+" ".join(m[1].split())+"]", formatted) + "\n").encode()


def blockbench(rig, title, atlas, animations):
    def uid(name):
        return str(uuid.uuid5(uuid.NAMESPACE_URL, f"witchersbestiary/story/{rig.body}/{name}"))

    def mirror(v): return [-v[0], v[1], v[2]]
    def rotate(v): return [v[0], -v[1], -v[2]]

    groups, elements, clips = {}, [], []
    default = {("face", rig.body+"_01"), ("hair", "loose_brown"), ("outfit", "peasant")}
    for key, data in rig.bones.items():
        group = {"name":key,"uuid":uid(key),"origin":mirror(data["pivot"]),"rotation":[0,0,0],
                 "children":[],"isOpen":False}
        if key.startswith("v__"):
            group["visibility"] = tuple(key.split("__")[1:3]) in default
        if key.startswith("blink__"):
            group["visibility"] = False
        groups[key] = group
        if "parent" in data:
            groups[data["parent"]]["children"].append(group)
        for i, cube in enumerate(data["cubes"]):
            x,y,z = cube["origin"]
            w,h,d = cube["size"]
            face_map = {}
            for face, cell in cube["uv"].items():
                u,v = cell["uv"]
                a,b = cell["uv_size"]
                assert 0 <= u < u+a <= SIZE and 0 <= v < v+b <= SIZE
                face_map[face] = {"uv":[u+a,v+b,u,v] if face in {"up","down"} else [u,v,u+a,v+b],"texture":0}
            element = {"name":rig.labels[key,i],"uuid":uid(f"{key}/{i}"),"type":"cube",
                       "from":clean([-x-w,y,z]),"to":clean([-x,y+h,z+d]),"box_uv":False,"autouv":0,
                       "origin":mirror(cube.get("pivot",data["pivot"])),
                       "rotation":rotate(cube.get("rotation",[0,0,0])),"faces":face_map}
            group["children"].append(element["uuid"])
            elements.append(element)
    for title_anim, data in animations.items():
        animators = {}
        for key, channels in data["bones"].items():
            assert key in groups, key
            frames = []
            for channel, points in channels.items():
                for t, v in points.items():
                    assert 0 <= float(t) <= data["animation_length"]
                    coords = rotate(v) if channel=="rotation" else mirror(v)
                    frames.append({"channel":channel,"data_points":[dict(zip("xyz",coords))],"time":float(t),
                                   "interpolation":"linear","uuid":uid(f"{title_anim}/{key}/{channel}/{t}")})
            animators[uid(key)] = {"name":key,"type":"bone","keyframes":frames}
        clips.append({"name":title_anim,"uuid":uid(title_anim),"loop":"loop" if data["loop"] else "once",
                      "length":data["animation_length"],"snapping":20,"animators":animators})
    return {"meta":{"format_version":"4.10","model_format":"bedrock","box_uv":False},"name":title,
            "model_identifier":title,"visible_box":[3,3,1],"resolution":{"width":SIZE,"height":SIZE},
            "elements":elements,"outliner":[groups["root"]],"animations":clips,
            "textures":[{"id":"0","uuid":uid("atlas"),"name":title+".png","mode":"bitmap","width":SIZE,"height":SIZE,
                         "uv_width":SIZE,"uv_height":SIZE,"source":"data:image/png;base64,"+base64.b64encode(atlas).decode()}]}


def generate(check):
    animations = {"animation.story_npc."+name: data for name, data in retarget_motion().items()}
    # The published motion resource remains authoritative, including its original float formatting.
    motion = ASSETS/"animations/story_npc.animation.json"
    assert json.loads(motion.read_bytes())["animations"] == animations
    outputs = {}
    for body in ("male", "female"):
        rig = human(body)
        outfits = OUTFITS
        if body == "male":
            candlekeeper(rig)
            outfits = (*OUTFITS, "candlekeeper")
        expansion.expand(rig, PALETTE)
        modules = {tuple(bone.split("__")[1:3]) for bone in rig.bones if bone.startswith("v__")}
        beards = set(expansion.BEARDS) - {"none"}
        if body == "female":
            beards.remove("gray_fork")
        choices_by_slot = {
            "face": expansion.FACE_IDS[body],
            "hair": set(expansion.HAIR) - {"none"},
            "outfit": (*outfits, *expansion.OUTFITS),
            "acc": expansion.ACCESSORIES,
            "beard": beards,
            "headwear": set(expansion.HEADWEAR) - {"none"},
        }
        for slot, choices in choices_by_slot.items():
            assert {choice for kind, choice in modules if kind == slot} == set(choices), (body, slot)
        signatures = set()
        for outfit in expansion.OUTFITS:
            signature = tuple(
                (part["parent"], tuple(cube["origin"]), tuple(cube["size"]), tuple(cube.get("rotation", ())))
                for key, part in rig.bones.items() if key.startswith(f"v__outfit__{outfit}__")
                for cube in part["cubes"]
            )
            assert signature and signature not in signatures, (body, outfit)
            signatures.add(signature)
        title = "story_npc_"+body
        png = io.BytesIO()
        rig.texture.save(png,format="PNG",optimize=True)
        atlas = png.getvalue()
        geometry = {"format_version":"1.12.0","minecraft:geometry":[{"description":{
            "identifier":"geometry."+title,"texture_width":SIZE,"texture_height":SIZE,
            "visible_bounds_width":3,"visible_bounds_height":3,"visible_bounds_offset":[0,1,0]},
            "bones":[{k:v for k,v in row.items() if v != []} for row in rig.bones.values()]}]}
        outputs[ASSETS/"geo"/(title+".geo.json")] = encoded(geometry)
        outputs[ASSETS/"textures/entity"/(title+".png")] = atlas
        outputs[ART/(title+".bbmodel")] = encoded(blockbench(rig,title,atlas,animations))
    catalog = expansion.catalog(OUTFITS)
    outputs[ASSETS/"story_npc/appearance_catalog.json"] = encoded(catalog)
    schema_path = ROOT/"docs/quest-engine/npc-schema.json"
    source = schema_path.read_bytes()
    newline = "\r\n" if b"\r\n" in source else "\n"
    schema = source.decode()
    marker = '    "appearance": '
    appearance_start = schema.index(marker, schema.index('  "$defs": {')) + len(marker)
    _, appearance_end = json.JSONDecoder().raw_decode(schema, appearance_start)
    definition = json.dumps(expansion.appearance_schema(catalog), indent=2, ensure_ascii=False)
    definition = definition.replace("\n", newline + "    ")
    outputs[schema_path] = (schema[:appearance_start] + definition + schema[appearance_end:]).encode()
    for path, data in outputs.items():
        if check:
            assert path.read_bytes()==data, path
        else:
            path.parent.mkdir(parents=True,exist_ok=True)
            path.write_bytes(data)
    print(f"Verified two Story NPC rigs, {len(animations)} clips, and {len(outputs)} deterministic assets")


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--check", action="store_true")
    generate(parser.parse_args().check)
