"""Generate the original Last Candle decorations. Run from the project root with Pillow."""
import json
import random
from pathlib import Path

from PIL import Image, ImageDraw

ASSETS = Path("src/main/resources/assets/witchersbestiary")
MODELS = ASSETS / "models/block/quest_props"
TEXTURES = ASSETS / "textures/block/quest_props"
SIDES = ("north", "south", "east", "west", "up", "down")
RANDOM = random.Random(8414)


def texture(name, base):
    image = Image.new("RGB", (32, 32), base)
    pixels = image.load()
    for y in range(image.height):
        for x in range(image.width):
            noise = RANDOM.randint(-8, 8)
            pixels[x, y] = tuple(min(255, max(0, channel + noise)) for channel in base)
    return image


def cuboid(start, end, material, surfaces=None, rotation=None):
    sides = {side: {"texture": "#" + material, "uv": [0, 0, 16, 16]} for side in SIDES}
    for side, other in (surfaces or {}).items():
        sides[side]["texture"] = "#" + other
    element = {"from": start, "to": end, "faces": sides}
    if rotation:
        element["rotation"] = {"origin": [8, 8, 8], "axis": rotation[0], "angle": rotation[1]}
    return element


def model(name, elements, materials):
    textures = {label: "witchersbestiary:block/quest_props/" + label for label in materials}
    data = {"ambientocclusion": False, "textures": textures, "elements": elements}
    (MODELS / (name + ".json")).write_text(json.dumps(data, separators=(",", ":")) + "\n", encoding="utf-8")


def drawing():
    image = texture("family_art", (216, 192, 146))
    pen = ImageDraw.Draw(image)
    pen.line([(1, 28), (9, 27), (15, 28), (24, 26), (31, 28)], fill=(104, 96, 57), width=1)
    pen.line([(25, 26), (25, 11), (24, 7)], fill=(105, 69, 47), width=2)
    pen.ellipse((18, 4, 31, 13), fill=(117, 129, 67), outline=(70, 92, 51))
    for x, y in ((20, 7), (24, 10), (29, 7), (27, 5), (28, 11)):
        pen.point((x, y), fill=(166, 64, 48))
    for x, y, color, long in ((6, 16, (115, 83, 58), 7), (14, 16, (108, 97, 130), 7),
                              (10, 20, (163, 74, 68), 5)):
        ink = (89, 66, 57)
        pen.ellipse((x-2, y-3, x+2, y+1), fill=(226, 184, 140), outline=ink)
        pen.line([(x-2, y-2), (x, y-4), (x+2, y-2)], fill=ink)
        pen.polygon([(x, y+2), (x-2, y+long), (x+2, y+long)], fill=color)
        pen.line([(x-3, y+4), (x, y+2), (x+3, y+4)], fill=color)
        pen.line([(x-1, y+long), (x-1, y+long+2)], fill=ink)
        pen.line([(x+1, y+long), (x+1, y+long+2)], fill=ink)
        pen.point((x-1, y-1), fill=ink)
        pen.point((x+1, y-1), fill=ink)
    pen.line([(3, 6), (5, 4), (7, 5), (10, 3), (12, 5)], fill=(145, 135, 105))
    return image


def manuscript(name, base, margin, stroke, sealed=False):
    image = texture(name, base)
    pen = ImageDraw.Draw(image)
    for y in range(6, 28, 4):
        for x in range(margin + RANDOM.randint(0, 2), RANDOM.randint(21, 30), 3):
            pen.line([(x, y), (x+1, y+RANDOM.choice((-1, 0, 1)))], fill=stroke)
    if sealed:
        pen.line([(4, 22), (27, 22)], fill=(126, 82, 57))
        pen.ellipse((18, 20, 24, 26), fill=(133, 44, 42), outline=(91, 38, 30))
        pen.line([(21, 21), (21, 24)], fill=(187, 86, 63))
    return image


def main():
    MODELS.mkdir(parents=True, exist_ok=True)
    TEXTURES.mkdir(parents=True, exist_ok=True)
    colors = {
        "walnut": (83, 56, 40), "bevel": (145, 104, 63), "gouge": (104, 69, 47),
        "exposed": (175, 127, 79), "glaze": (107, 129, 122), "brass": (157, 120, 64),
        "leather": (76, 45, 38), "parchment": (191, 168, 128), "wax": (135, 45, 39),
    }
    art = {name: texture(name, color) for name, color in colors.items()}
    art["family_art"] = drawing()
    art["ledger_ink"] = manuscript("ledger_ink", (181, 156, 113), 4, (87, 68, 48))
    art["note_ink"] = manuscript("note_ink", (214, 191, 153), 5, (108, 81, 65))
    art["rules_ink"] = manuscript("rules_ink", (205, 179, 112), 3, (89, 63, 46))
    art["letter_ink"] = manuscript("letter_ink", (196, 168, 126), 6, (89, 78, 68), True)
    art["draft_ink"] = manuscript("draft_ink", (164, 148, 126), 2, (78, 67, 65))
    for name, image in art.items():
        image.save(TEXTURES / (name + ".png"))

    model("drawing", [
        cuboid([2,2,7], [14,14,8.4], "walnut"),
        cuboid([3,3,8.4], [13,13,8.55], "parchment", {"south": "family_art"}),
        cuboid([2,2,8.4], [3,14,9], "bevel"),
        cuboid([13,2,8.4], [14,14,9], "bevel"),
        cuboid([3,2,8.4], [13,3,9], "bevel"),
        cuboid([3,13,8.4], [13,14,9], "bevel"),
    ], ("walnut", "bevel", "parchment", "family_art"))

    scratches = []
    for x, y, length in ((5.4, 7, 3.1), (7.2, 6.5, 4.2), (9, 6.2, 3.8)):
        scratches.extend((
            cuboid([x,y,7.9], [x+.43,y+length,8.14], "gouge", rotation=("z", -22.5)),
            cuboid([x+.43,y+.55,7.91], [x+.57,y+length,8.12], "exposed", rotation=("z", -22.5)),
        ))
    model("scratches", scratches, ("gouge", "exposed"))
    model("ledger", [
        cuboid([3,8,4], [13,8.4,12], "leather"),
        cuboid([3.4,8.4,4.2], [12.6,9.15,11.8], "parchment", {"up": "ledger_ink"}),
        cuboid([7.8,9.15,4.3], [8.2,9.23,11.7], "leather"),
    ], ("leather", "parchment", "ledger_ink"))
    model("cup", [
        cuboid([9.9,7,7.3], [11.3,7.6,8.7], "glaze"),
        cuboid([10.8,7.6,7.3], [11.3,9.3,8.7], "glaze"),
        cuboid([9.8,9.3,7.3], [11.3,9.85,8.7], "glaze"),
        cuboid([5.45,8,5.45], [10.55,8.38,6.05], "glaze"),
        cuboid([5.45,8,9.95], [10.55,8.38,10.55], "glaze"),
        cuboid([5.45,8,6.05], [6.05,8.38,9.95], "glaze"),
        cuboid([9.95,8,6.05], [10.55,8.38,9.95], "glaze"),
    ], ("glaze",))
    model("wick", [
        cuboid([5.7,8,5.7], [10.3,8.4,10.3], "brass"),
        cuboid([7,9.3,6.8], [9,9.65,9.2], "wax"),
    ], ("brass", "wax"))
    for name, material, width, length in (
        ("note", "note_ink", 4, 3), ("instructions", "rules_ink", 7, 5),
        ("letter", "letter_ink", 6, 4), ("draft", "draft_ink", 6, 5),
    ):
        elements = [cuboid([8-width/2,8,8-length/2], [8+width/2,8.19,8+length/2],
                           "parchment", {"up": material})]
        if name == "letter":
            elements.append(cuboid([8.2,8.19,8.1], [9.2,8.37,8.99], "wax"))
        if name == "draft":
            elements.append(cuboid([5.3,7.8,6], [11.5,8,10.85], "parchment"))
        model(name, elements, ("parchment", material, "wax") if name == "letter" else ("parchment", material))

    model("toy", [
        cuboid([5,8,5.5], [6.1,10,6.8], "walnut"),
        cuboid([9.9,8,5.5], [11,10,6.8], "walnut"),
        cuboid([5,8,9.3], [6.1,10,10.6], "walnut"),
        cuboid([9.9,8,9.3], [11,10,10.6], "walnut"),
        cuboid([5,10,5.5], [11,11.35,10.6], "bevel"),
        cuboid([9.15,11.35,6.85], [10.5,13.2,8.4], "bevel"),
        cuboid([9.15,12.55,6.85], [11.65,13.5,8.4], "bevel"),
        cuboid([9.4,13.5,6.85], [10,14,7.45], "walnut"),
        cuboid([9.4,13.5,7.8], [10,14,8.4], "walnut"),
        cuboid([5.9,10.05,5.44], [6.42,11.42,10.65], "parchment"),
    ], ("bevel", "walnut", "parchment"))
    model("workshop_notes", [
        cuboid([4,8,4.1], [11.8,8.55,11.5], "walnut"),
        cuboid([4.25,8.55,4.4], [11.55,9.1,11.15], "parchment", {"up": "rules_ink"}),
        cuboid([5,9.1,8.4], [5.7,9.26,9.1], "wax"),
    ], ("walnut", "parchment", "rules_ink", "wax"))


if __name__ == "__main__":
    main()
