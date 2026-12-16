"""Original QE-07 parts. Dimensions are in model pixels and share the legacy skeleton."""
from dataclasses import dataclass

HAIR = ("none", "short_gray", "loose_brown", "braid_black", "hood", "short_messy_02",
        "shaved_01", "bun_copper_01", "braid_ash_01", "wave_flax_01")
BEARDS = ("none", "gray_fork", "short_beard_01", "moustache_01", "pointed_beard_01")
HEADWEAR = ("none", "hood_dark_01", "cap_fur_01", "hat_feather_01", "coif_linen_01")
ACCESSORIES = ("satchel", "scarf", "spectacles", "leather_bag", "herb_pouch", "brooch")
FACE_IDS = {body: tuple(f"{body}_{i:02}" for i in range(1, count + 1))
            for body, count in (("male", 10), ("female", 6))}
PALETTE = {
    "russet": (119, 60, 38), "flax": (150, 117, 60), "ash": (132, 123, 108),
    "ochre": (145, 105, 54), "indigo": (63, 66, 94), "moss": (70, 82, 53),
    "plum": (77, 52, 70), "undyed": (174, 159, 130), "teal": (48, 77, 75),
    "wine": (92, 40, 49), "olive": (100, 96, 59), "weathered": (98, 87, 72),
    "bronze": (125, 93, 52), "glass": (98, 113, 109), "herbs": (103, 113, 54),
    "pale": (204, 153, 117), "warm": (163, 106, 74),
    "iris_amber": (103, 71, 41), "iris_blue": (69, 92, 105),
}


@dataclass(frozen=True)
class Cut:
    fabric: str
    trim: str
    front: str
    hem: str
    cuffs: str


# Front, hem and sleeve construction are specified independently for each garment.
WARDROBE = {
    "peasant": (
        Cut("tunic", "undyed", "laced", "short", "rolled"),
        Cut("olive", "linen", "vest", "split", "linen"),
        Cut("indigo", "ash", "wrap", "knee", "bare"),
        Cut("weathered", "ochre", "smock", "patch", "wide")),
    "artisan": (
        Cut("wool", "leather", "apron", "bibs", "rolled"),
        Cut("linen", "edge", "vest", "short", "bracer"),
        Cut("russet", "leather", "wrap", "tool", "linen"),
        Cut("indigo", "bronze", "smock", "split", "gloves")),
    "merchant": (
        Cut("plum", "brass", "double", "knee", "wide"),
        Cut("teal", "ochre", "lapels", "back", "bound"),
        Cut("wine", "linen", "sash", "split", "lace"),
        Cut("indigo", "bronze", "vest", "tool", "linen")),
    "hunter": (
        Cut("olive", "edge", "harness", "back", "bracer"),
        Cut("wool", "fur", "mantle", "short", "bare"),
        Cut("travel", "bronze", "double", "short", "gloves"),
        Cut("moss", "leather", "wrap", "knee", "bound")),
    "cleric": (
        Cut("undyed", "ochre", "stole", "robe", "wide"),
        Cut("wool", "undyed", "tabard", "bibs", "linen"),
        Cut("indigo", "ash", "mantle", "knee", "bound"),
        Cut("wine", "brass", "sash", "back", "lace")),
    "burgher": (
        Cut("wine", "brass", "double", "robe", "lace"),
        Cut("plum", "undyed", "lapels", "knee", "wide"),
        Cut("teal", "bronze", "tabard", "split", "bound"),
        Cut("russet", "ochre", "vest", "short", "gloves")),
    "beggar": (
        Cut("weathered", "linen", "wrap", "patch", "bare"),
        Cut("coal", "ash", "mantle", "knee", "frayed"),
        Cut("tunic", "wool", "laced", "short", "gloves"),
        Cut("travel", "leather", "smock", "back", "rolled")),
    "wanderer": (
        Cut("travel", "fur", "mantle", "back", "bracer"),
        Cut("moss", "ochre", "lapels", "split", "rolled"),
        Cut("coal", "russet", "sash", "knee", "frayed"),
        Cut("ash", "bronze", "harness", "short", "wide")),
    "herbalist": (
        Cut("moss", "undyed", "apron", "tool", "rolled"),
        Cut("teal", "herbs", "stole", "knee", "lace"),
        Cut("olive", "bronze", "vest", "bibs", "bare"),
        Cut("wool", "ochre", "smock", "tool", "gloves")),
    "mysterious": (
        Cut("coal", "plum", "mantle", "robe", "gloves"),
        Cut("plum", "bronze", "harness", "knee", "frayed"),
        Cut("indigo", "teal", "tabard", "back", "bracer"),
        Cut("wine", "ash", "wrap", "split", "wide")),
}
OUTFITS = {f"{family}_{index:02}": cut for family, cuts in WARDROBE.items()
           for index, cut in enumerate(cuts, 1)}
LONG_COATS = ("candlekeeper", "guard", "traveler", *(
    key for key, cut in OUTFITS.items() if cut.hem != "short"))
RAISED_FRONTS = tuple(key for key, cut in OUTFITS.items() if cut.front in {
    "mantle", "stole", "harness", "tabard", "sash", "apron", "lapels", "double", "wrap",
})


# Width, jaw, complexion, brow, iris, eye height, nose width, nose projection, brow angle, feature.
FACES = {
    "male": (
        (4.72, 2.77, "pale", "russet", "iris_blue", .49, .60, .46, 9, "freckles"),
        (4.96, 3.60, "umber", "coal", "iris_amber", .32, .91, .61, -12, "scar"),
        (5.06, 3.72, "warm", "brown", "iris", .41, 1.07, .58, 2, "dimple"),
        (4.87, 2.91, "ivory", "ash", "iris_blue", .28, .69, .79, -5, "creases"),
        (5.12, 3.34, "tan", "coal", "iris_amber", .34, .89, .78, -15, "scar"),
        (4.76, 3.13, "skin", "flax", "iris_blue", .47, .77, .44, 13, "freckles"),
        (4.90, 3.57, "ivory", "grey", "iris", .29, .98, .73, 4, "creases"),
        (5.11, 3.31, "umber", "brown", "iris_amber", .40, .80, .54, -3, "dimple")),
    "female": (
        (4.68, 2.78, "pale", "russet", "iris", .53, .58, .54, 7, "freckles"),
        (4.94, 3.37, "tan", "coal", "iris_amber", .32, .92, .63, -10, "scar"),
        (4.81, 3.18, "ivory", "ash", "iris_blue", .28, .77, .73, 4, "creases"),
        (4.90, 2.91, "warm", "brown", "iris", .44, .68, .47, -2, "dimple")),
}


def faces(rig, y):
    for key, traits in zip(FACE_IDS[rig.body][2:], FACES[rig.body], strict=True):
        w, jaw, skin, brow, iris, eye, nose, projection, angle, feature = traits
        b = rig.module("face", key, "head")
        box = rig.box
        box(b, "Cranium", (0, y+.74, .15), (w, 3.86, 4.24), skin)
        box(b, "Cheeks", (0, y-.51, -.18), (w-.39, 1.53, 3.88), skin)
        box(b, "Jaw", (0, y-1.54, -.17), (jaw, 1.52, 3.62), skin)
        box(b, "Chin", (0, y-2.17, -.47), (jaw-.51, .42, 2.83), skin)
        box(b, "Nose bridge", (0, y-.30, -2.04), (nose*.79, 1.32, projection*1.35), skin,
            (8 if projection < .6 else -14, 0, 0))
        box(b, "Nose tip", (0, y-.83, -2.12-projection*.44), (nose, .39, projection), skin)
        box(b, "Mouth", (0, y-1.54, -2.04), (jaw*.40, .12 if feature == "creases" else .19, .15), "lip")
        for side, sign in (("l", 1), ("r", -1)):
            x = sign*w*.229
            box(b, "Ear", (sign*w/2, y-.20, .04), (.45, 1.11, .83), skin)
            box(b, "Eye socket", (x, y+.10, -2.046), (1.11, eye+.15, .20), "warm",
                (0, 0, sign*angle*.32))
            box(b, "Eye", (x, y+.10, -2.16), (1.0, eye, .16), "sclera", (0, 0, sign*angle*.32))
            box(b, "Iris", (x+.03, y+.10, -2.254), (.35, eye*.82, .10), iris)
            box(b, "Pupil", (x+.045, y+.10, -2.312), (.14, eye*.74, .047), "coal")
            box(b, "Brow", (x, y+.53, -2.09), (1.22, .21+abs(angle)*.012, .25), brow, (0, 0, sign*angle))
            lid = rig.bone(f"blink__{key}__{side}", (x, y+.10+eye*.5, -2.35), "head")
            box(lid, "Eyelid", (x, y+.1, -2.35), (1.08, eye+.11, .13), skin)
            if feature == "freckles":
                for dx, dy in ((.09, -.37), (.37, -.45), (.59, -.35), (.72, -.60)):
                    box(b, "Freckle", (x+sign*dx, y+dy, -2.14), (.095, .08, .055), "russet")
            if feature == "creases":
                for dx, dy in ((.43, -.23), (.50, -.36)):
                    box(b, "Eye crease", (x+sign*dx, y+dy, -2.125), (.36, .075, .05), "warm",
                        (0, 0, sign*-15))
                box(b, "Mouth crease", (sign*jaw*.246, y-1.47, -1.99), (.09, .43, .06), "warm",
                    (0, 0, sign*-17))
        if feature == "scar":
            box(b, "Healed scar above left eye", (-1.71, y+.84, -2.012), (.16, .63, .18), "scar", (0, 0, -22))
            box(b, "Healed scar on left cheek", (-1.39, y-.51, -2.14), (.12, .58, .07), "scar", (0, 0, -22))
        if feature == "dimple":
            box(b, "Dimple", (.88, y-1.49, -2.016), (.24, .20, .09), "lip")


def head_parts(rig, y):
    m, box = rig.module, rig.box
    for name, material in (("short_messy_02", "coal"), ("shaved_01", "brown"), ("bun_copper_01", "russet"),
                           ("braid_ash_01", "ash"), ("wave_flax_01", "flax")):
        b = m("hair", name, "head")
        shaved = name == "shaved_01"
        box(b, "Crown", (0, y+2.60, .12), (5.30, .30 if shaved else .82, 4.94), material)
        box(b, "Nape", (0, y+1.12, 2.04), (5.20, 2.09, .84), material)
        if shaved:
            box(b, "Cropped top", (0, y+2.92, -.03), (2.91, .39, 4.18), material)
            continue
        for sign in (-1, 1):
            box(b, "Temple", (sign*2.39, y+.94, .61), (.78, 2.75, 3.82), material,
                (0, 0, sign*6))
        if name == "short_messy_02":
            for i, x in enumerate((-1.69, -.79, .29, 1.37)):
                box(b, "Forelock", (x, y+2.52+(i%2)*.28, -1.82), (1.20, .91, 1.77), material,
                    (-12+i*7, 0, -21+i*12))
        if name == "bun_copper_01":
            box(b, "Low knot", (0, y+.27, 2.65), (2.61, 2.07, 1.76), material, (13, 0, -10))
            box(b, "Knot band", (0, y+.40, 2.56), (2.72, .46, 1.91), "bronze")
            box(b, "Twisted sweep", (.74, y+2.55, -1.00), (3.03, .78, 3.03), material, (0, 0, -15))
        if name == "braid_ash_01":
            for i in range(4):
                box(b, "Rear twist", (.65+i*.09, y-.49-i*.59, 2.55+i*.04), (.99-i*.10, .83, .91),
                    material, (0, 0, (-1)**i*23))
            box(b, "Braid band", (.95, y-2.58, 2.67), (.56, .28, .66), "teal")
        if name == "wave_flax_01":
            box(b, "Swoop", (-.41, y+2.43, -1.87), (4.21, 1.02, .99), material, (0, 0, 15))
            box(b, "Side fall", (2.42, y-.33, 1.22), (.86, 2.80, 2.29), material, (0, 0, 11))

    for name, material in (("short_beard_01", "brown"), ("moustache_01", "coal"),
                           ("pointed_beard_01", "russet")):
        b = m("beard", name, "head")
        for sign in (-1, 1):
            box(b, "Moustache", (sign*.47, y-1.28, -2.27), (.98, .27, .33), material, (0, 0, -sign*13))
        if name == "short_beard_01":
            box(b, "Close-trimmed jaw", (0, y-1.96, -1.73), (3.34, .70, 1.06), material)
            for sign in (-1, 1):
                box(b, "Beard cheek", (sign*1.41, y-1.57, -1.60), (.60, .92, .99), material,
                    (0, 0, -sign*10))
        if name == "pointed_beard_01":
            box(b, "Goatee", (0, y-2.24, -1.94), (1.35, 1.13, .85), material,
                (12, 0, 0))
            box(b, "Goatee point", (0, y-2.80, -1.78), (.74, .62, .66), material,
                (12, 0, 0))

    for name, material in (("hood_dark_01", "plum"), ("cap_fur_01", "fur"),
                           ("hat_feather_01", "coal"), ("coif_linen_01", "undyed")):
        b = m("headwear", name, "head")
        box(b, "Crown", (0, y+2.72, .13), (5.77, 1.16, 5.19), material)
        if name == "hood_dark_01":
            box(b, "Raised seam", (0, y+3.36, .35), (.37, .33, 4.25), "wine")
            box(b, "Hood back", (0, y+.12, 2.53), (5.56, 4.78, .82), material)
            for sign in (-1, 1):
                box(b, "Hood side", (sign*2.72, y+.05, .02), (.64, 4.82, 5.01), material,
                    (0, 0, sign*4))
                box(b, "Bound opening", (sign*2.66, y+.17, -2.55), (.23, 4.31, .23), "wine")
        if name == "cap_fur_01":
            box(b, "Fur roll", (0, y+2.20, .13), (5.99, .53, 5.38), "ash")
            for sign in (-1, 1):
                box(b, "Ear flap", (sign*2.67, y+.88, .53), (.65, 2.41, 2.63), material)
        if name == "hat_feather_01":
            box(b, "Felt brim", (0, y+2.49, .01), (7.02, .40, 6.18), material)
            box(b, "Crown band", (0, y+2.88, .13), (5.85, .29, 5.24), "bronze")
            box(b, "Cock feather", (-2.85, y+3.67, .72), (.51, 2.12, .32), "russet", (17, 0, -37))
        if name == "coif_linen_01":
            box(b, "Wrapped headband", (0, y+2.30, .11), (5.84, .52, 5.29), "linen")
            box(b, "Linen tail", (0, y+.42, 2.54), (4.83, 3.14, .75), material)
            for sign in (-1, 1):
                box(b, "Bound temple", (sign*2.65, y+.82, .59), (.55, 2.72, 2.98), material)

    b = m("acc", "spectacles", "head")
    box(b, "Bridge", (0, y+.22, -2.94), (1.15, .11, .15), "bronze")
    for sign in (-1, 1):
        x = sign*1.11
        for dy in (-.31, .35):
            box(b, "Rim", (x, y+dy, -2.99), (1.04, .11, .16), "bronze")
        for dx in (-.52, .52):
            box(b, "Rim", (x+dx, y+.02, -2.99), (.11, .64, .16), "bronze")
        box(b, "Frame hinge", (sign*1.67, y+.10, -2.74), (.18, .13, .48), "bronze")


def garments(rig, shoulder, arm, width, hip):
    m, box = rig.module, rig.box
    waist = 5.73 if rig.body == "female" else 6.45
    for key, cut in OUTFITS.items():
        cloth, trim = cut.fabric, cut.trim
        chest, torso, pelvis = (m("outfit", key, part) for part in ("chest", "torso", "pelvis"))
        chest_w = width*1.79+.24
        box(chest, "Shoulder to rib cloth", (0, 20.43, .01), (chest_w, 4.55, 4.04), cloth)
        box(torso, "Waist panel", (0, 16.51, 0), (waist, 4.72, 3.78), cloth)
        box(pelvis, "Waistband", (0, 14.54, 0), (waist+.47, .52, 4.09), "leather")
        box(pelvis, "Waist clasp", (.62, 14.54, -2.10), (.65, .47, .33), trim)
        front(chest, torso, box, cut, chest_w, waist)
        for side, sign in (("l", 1), ("r", -1)):
            x, leg = sign*shoulder, sign*hip
            sleeve = m("outfit", key, "upper_arm_"+side)
            upper_material = "undyed" if cut.front in {"vest", "apron"} else cloth
            box(sleeve, "Upper sleeve", (x, 19.24, .01), (arm+.16, 5.02, arm+.18), upper_material)
            if cut.front == "mantle":
                box(sleeve, "Mantle shoulder", (x+sign*.09, 21.33, .02), (arm+.43, 1.43, arm+.66), trim)
            if cut.cuffs != "bare":
                lower = m("outfit", key, "forearm_"+side)
                length, center, material, flare = {
                    "rolled": (.91, 16.66, upper_material, .16), "linen": (3.87, 15.18, "linen", -.03),
                    "wide": (3.94, 15.19, upper_material, .29), "bound": (3.91, 15.14, cloth, .01),
                    "bracer": (2.69, 14.70, "leather", .05), "lace": (4, 15.17, cloth, .09),
                    "frayed": (2.65, 15.79, upper_material, -.07), "gloves": (2.48, 14.42, "leather", -.09),
                }[cut.cuffs]
                box(lower, "Lower sleeve", (x, center, -.04), (arm+flare, length, arm+flare+.04), material)
                end = center-length/2+.13
                box(lower, "Cuff edge", (x, end, -.04), (arm+flare+.09, .29, arm+flare+.14), trim)
                if cut.cuffs == "lace":
                    for offset in (-.42, 0, .42):
                        box(lower, "Picot edging", (x+offset, end-.20, -.04), (.16, .23, arm+flare+.09), "undyed")
            if cut.hem in {"short", "tool"}:
                continue
            thigh = m("outfit", key, "thigh_"+side)
            length = {"split": 3.02, "knee": 5.31, "robe": 5.92, "back": 5.17,
                      "patch": 4.83 if sign == 1 else 2.87, "bibs": 4.35}[cut.hem]
            center = 13.77-length/2
            panel_w = 2.02 if cut.hem == "bibs" else 3.11
            if cut.hem != "back":
                box(thigh, "Front skirt panel", (leg, center, -1.65), (panel_w, length, .40), cloth)
                box(thigh, "Front hem", (leg, center-length/2+.19, -1.91), (panel_w, .38, .16), trim)
            if cut.hem != "bibs":
                box(thigh, "Rear skirt panel", (leg, center, 1.59), (3.14, length, .49), cloth)
            if cut.hem in {"robe", "knee", "patch"}:
                box(thigh, "Side skirt gore", (sign*(hip+1.45), center, 0), (.38, length, 3.2), cloth)
            if cut.hem == "robe":
                lower_leg = m("outfit", key, "lower_leg_"+side)
                box(lower_leg, "Lower robe front", (leg, 6.52, -1.53), (3.03, 2.22, .43), cloth)
                box(lower_leg, "Lower robe back", (leg, 6.52, 1.35), (3.03, 2.22, .43), cloth)
                box(lower_leg, "Woven border", (leg, 5.46, -1.81), (3.03, .40, .17), trim)
            if cut.hem == "patch":
                box(thigh, "Hand-sewn knee patch", (leg-.30, center-.41, -1.95), (1.09, 1.14, .22),
                    trim, (0, 0, sign*14))
        if cut.hem == "tool":
            box(pelvis, "Belt pocket", (-2.10, 13.61, -2.18), (1.61, 1.61, .76), "leather")
            box(pelvis, "Belt pocket flap", (-2.10, 14.10, -2.62), (1.70, .44, .23), trim)
            box(pelvis, "Belt loop", (2.30, 13.89, -2.07), (.29, 1.38, .31), trim)


def front(chest, torso, box, cut, w, waist):
    trim, style = cut.trim, cut.front
    if style in {"laced", "vest", "double", "smock"}:
        box(chest, "Placket", (0, 20.52, -2.104), (.44 if style != "smock" else .83, 3.95, .19), trim)
        for i in range(3):
            y = 21.70-i*.84
            if style == "laced":
                for angle in (-31, 31):
                    box(chest, "Cross lace", (0, y, -2.27+angle*.001), (.95, .13, .18), "undyed", (0, 0, angle))
            if style in {"vest", "double"}:
                xs = (-.81, .81) if style == "double" else (.48,)
                for x in xs:
                    box(chest, "Button", (x, y, -2.15), (.25, .26, .23), trim)
        if style in {"vest", "smock"}:
            for sign in (-1, 1):
                box(torso, "Welt pocket", (sign*waist*.28, 16.28, -1.99), (1.40, .33, .23), trim)
    if style in {"wrap", "lapels", "sash", "harness"}:
        strips = {
            "wrap": ((-.66, 20.64, -28),),
            "lapels": ((-.75, 21.16, 26), (.75, 21.16, -26)),
            "sash": ((-.81, 20.58, 31),),
            "harness": ((-.81, 20.58, -31),),
        }
        for x, y, angle in strips[style]:
            width = {"wrap": .50, "lapels": .72, "sash": 1.13, "harness": .51}[style]
            box(chest, "Folded chest strip", (x, y, -2.15), (width, 3.39, .29), trim, (0, 0, angle))
        if style in {"sash", "harness"}:
            box(torso, "Continuation at waist", (.72 if style == "sash" else -2.20, 16.48, -2.06),
                (.90 if style == "sash" else .49, 3.89, .26), trim,
                (0, 0, 32 if style == "sash" else -14))
    if style in {"stole", "tabard", "apron"}:
        straps = (-1.29, 1.29)
        for x in straps:
            box(chest, "Shoulder strip", (x, 20.73, -2.10), (.78 if style == "stole" else .43, 3.88, .25), trim)
        if style == "stole":
            for x in straps:
                box(torso, "Stole", (x, 16.50, -2.06), (.78, 4.22, .32), trim)
                box(torso, "Tassel", (x, 14.45, -2.24), (.72, .54, .24), "brass")
        else:
            box(torso, "Bib", (0, 16.59, -2.04), (3.05, 4.05, .33), trim)
            box(torso, "Bib seam", (0, 15.28, -2.25), (2.91, .24, .17), "leather")
    if style == "mantle":
        box(chest, "Shoulder mantle rear", (0, 21.65, 1.87), (w+.17, 1.51, .88), trim)
        for sign in (-1, 1):
            box(chest, "Mantle at shoulder", (sign*w*.30, 21.74, -.14), (w*.39, 1.24, 4.27), trim)
        box(chest, "Mantle clasp", (0, 21.42, -2.24), (.66, .66, .28), "bronze")


def accessories(rig):
    for key, material in (("leather_bag", "travel"), ("herb_pouch", "moss")):
        b = rig.module("acc", key, "pelvis")
        rig.box(b, "Belt hanger", (1.86, 14.13, -2.14), (1.02, 1.20, .33), "leather")
        rig.box(b, "Pouch", (1.86, 12.98, -2.39), (1.69, 1.75, .93), material)
        rig.box(b, "Pouch flap", (1.86, 13.50, -2.92), (1.77, .59, .25), "edge")
        rig.box(b, "Pouch closure", (1.86, 13.30, -3.08), (.26, .35, .13), "bronze")
        if key == "herb_pouch":
            for x, angle in ((1.38, -20), (1.76, 13), (2.14, 31)):
                rig.box(b, "Dried sprig", (x, 13.89, -2.77), (.16, .90, .15), "herbs", (0, 0, angle))
    b = rig.module("acc", "brooch", "chest")
    rig.box(b, "Cloisonne brooch setting", (-1.78, 21.26, -2.16), (.79, .79, .29), "bronze", (0, 0, 45))
    rig.box(b, "Inlaid stone", (-1.78, 21.26, -2.33), (.49, .49, .11), "teal", (0, 0, 45))


def expand(rig, palette):
    palette.update(PALETTE)
    # Reserve the original first 512 pixels of each legacy row until every old piece has been painted.
    rig.u, rig.v, rig.shelf, rig.row_width = 1, rig.v+rig.shelf+1, 0, rig.texture.width
    if rig.body == "male":
        source = rig.module("face", "male_02", "head")
        target = rig.module("beard", "gray_fork", "head")
        old_cubes = rig.bones[source]["cubes"]
        rig.bones[source]["cubes"] = []
        for i, cube in enumerate(old_cubes):
            title = rig.labels.pop((source, i))
            destination = target if title.startswith(("Chin beard", "Beard ", "Moustache")) else source
            cubes = rig.bones[destination]["cubes"]
            rig.labels[destination, len(cubes)] = title
            cubes.append(cube)
    female = rig.body == "female"
    y = 26.1 if female else 26.55
    width, arm, hip = (3.52, 1.83, 1.69) if female else (4.12, 2.06, 1.61)
    faces(rig, y)
    head_parts(rig, y)
    garments(rig, width+.47, arm, width, hip)
    accessories(rig)


def catalog(base_outfits):
    return {
        "maleFaces": FACE_IDS["male"], "femaleFaces": FACE_IDS["female"],
        "hair": HAIR, "outfits": (*base_outfits, "candlekeeper", *OUTFITS),
        "beards": BEARDS, "headwear": HEADWEAR, "accessories": ACCESSORIES,
        "longCoats": LONG_COATS, "raisedFronts": RAISED_FRONTS,
    }


def appearance_schema(catalog):
    def choices(values):
        return {"type": "string", "enum": values}

    def when(slot, value):
        return {"required": [slot], "properties": {slot: {"const": value}}}

    def conflict(slot, values, accessories):
        return {"not": {
            "required": [slot, "accessories"],
            "properties": {
                slot: {"enum": values},
                "accessories": {"contains": {"enum": accessories}},
            },
        }}

    def one_per_slot(*values):
        return {"properties": {"accessories": {"contains": {"enum": values}, "minContains": 0, "maxContains": 1}}}

    male, female = catalog["maleFaces"], catalog["femaleFaces"]
    nonempty_headwear = tuple(value for value in HEADWEAR if value != "none")
    return {
        "type": "object",
        "additionalProperties": False,
        "properties": {
            "body": choices(("male", "female")),
            "face": choices((*male, *female)),
            "hair": choices(catalog["hair"]),
            "outfit": choices(catalog["outfits"]),
            "beard": choices(catalog["beards"]),
            "headwear": choices(catalog["headwear"]),
            "accessories": {"type": "array", "maxItems": 4, "uniqueItems": True,
                            "items": choices(catalog["accessories"])},
        },
        "allOf": [
            {"if": when("body", "male"), "then": {"properties": {"face": choices(male)}}},
            {"if": {"anyOf": [when("body", "female"), {
                "not": {"required": ["body"]}, "required": ["face"], "properties": {"face": choices(female)},
            }]}, "then": {"properties": {"face": choices(female),
                                         "outfit": {"not": {"const": "candlekeeper"}}}}},
            {"if": when("beard", "gray_fork"), "then": when("face", "male_02")},
            conflict("hair", ("hood",), ("scarf", "spectacles")),
            conflict("headwear", nonempty_headwear, ("scarf", "spectacles")),
            conflict("outfit", tuple(o for o in catalog["outfits"] if o not in ("peasant", "traveler", "candlekeeper")), ("satchel",)),
            conflict("outfit", LONG_COATS, ("leather_bag", "herb_pouch")),
            conflict("outfit", ("guard", *RAISED_FRONTS), ("brooch",)),
            one_per_slot("satchel", "leather_bag", "herb_pouch"),
            one_per_slot("scarf", "brooch"),
        ],
    }
