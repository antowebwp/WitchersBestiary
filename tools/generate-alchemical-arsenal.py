"""Original 32 px illustrations and native-volume item models for the alchemical arsenal."""
from pathlib import Path
import argparse
import json
import math
import random

from PIL import Image, ImageColor, ImageDraw, ImageFont

ROOT = Path(__file__).resolve().parents[1]
ASSETS = ROOT / "src/main/resources/assets/witchersbestiary"

# Each part supplies independent model geometry and an illustrated silhouette.
# Each palette runs from occlusion through reflected light to the specular edge.
PALETTES = {
    "iron": ["#191d22", "#303840", "#4b5459", "#6f797b", "#9aa3a3", "#c3c4b8"],
    "brass": ["#29231e", "#4c392b", "#765139", "#9b7549", "#c2a16a", "#e7d09a"],
    "silver": ["#202e32", "#364c52", "#57747b", "#80a3aa", "#b8d2cf", "#deeeea"],
    "leather": ["#281b1a", "#422721", "#624134", "#835847", "#a57b58", "#c29369"],
    "moon": ["#1d283c", "#2f425e", "#4c6988", "#78a2bc", "#add4df", "#e5f4ed"],
    "gas": ["#242b20", "#3b4c29", "#5a7132", "#829044", "#aeb168", "#d4d69f"],
    "red": ["#301f21", "#532d28", "#873c2c", "#b85636", "#dd8150", "#ffc583"],
    "cap": ["#22241b", "#383926", "#54573a", "#767652", "#a19d69", "#c6bb91"],
    "wood": ["#2b211b", "#493626", "#715130", "#9a7245", "#bc925e", "#d8b27f"],
    "ice": ["#213642", "#38586e", "#5e8ca3", "#8dbbce", "#c3e1e2", "#f0f3e5"],
    "dim": ["#222c2d", "#354542", "#52675e", "#779384", "#a6bcb0", "#d7dcd0"],
}

def part(material, start, end, outline):
    return material, start, end, [tuple(map(int, point.split(","))) for point in outline.split()]

ART = {
    "grapeshot": ("Grapeshot", [
        part("iron", (4,4,4), (12,11,12), "7,12 24,12 28,17 28,24 24,28 7,28 3,24 3,17"),
        part("iron", (5,3,5), (11,13,11), "9,10 22,10 25,15 24,25 20,28 10,27 6,22 6,15"),
        part("leather", (7,4,3.8), (9,12,12.2), "11,11 14,10 15,28 12,28 10,24"),
        part("brass", (4,7,3.8), (12,9,12.2), "4,18 13,19 27,16 29,18 28,21 13,24 4,21"),
        part("brass", (7,12,7), (10,14,10), "11,9 14,7 20,7 22,12 19,14 13,13"),
        part("wood", (8,14,8), (9.5,15,9.5), "15,8 16,4 19,2 23,3 23,5 19,5 18,9"),
    ]),
    "moon_dust": ("Moon Dust", [
        part("silver", (5,2,6), (11,4,10), "8,23 24,23 25,26 22,29 10,29 7,27"),
        part("moon", (4.5,4,5.5), (11.5,10,10.5), "7,13 13,10 20,10 25,14 25,22 22,26 11,27 6,23 5,18"),
        part("moon", (6,10,6.5), (10,12,9.5), "12,7 19,7 21,12 12,14 10,12"),
        part("silver", (6,12,6), (10,13,10), "10,6 19,4 21,7 18,9 10,10 8,8"),
        part("leather", (7,13,7), (9,14,9), "11,5 11,3 16,2 19,4 18,6"),
        part("silver", (7,6,5.35), (9,8,5.5), "12,16 16,14 15,17 16,19 20,19 17,22 13,22 11,19"),
    ]),
    "samum": ("Samum", [
        part("brass", (5,3,5), (11,12,11), "11,8 18,7 23,10 25,16 23,24 19,29 13,29 9,25 7,17"),
        part("brass", (6,12,6), (10,13.5,10), "10,7 14,5 20,5 22,8 20,11 12,11"),
        part("wood", (7,13.5,7), (9.5,15,9.5), "13,5 14,2 18,2 19,6"),
        part("leather", (4.8,5,4.8), (11.2,7,11.2), "8,19 15,21 24,18 24,21 15,25 9,23"),
        part("silver", (7.2,7.5,4.8), (9,11,5), "16,10 18,15 22,15 18,17 16,21 15,17 11,16 15,15"),
    ]),
    "dragons_dream": ("Dragon's Dream", [
        part("gas", (3,5,5), (12,10,11), "5,14 10,11 24,12 27,16 25,23 20,26 8,26 4,22"),
        part("brass", (2.5,4.5,4.5), (5,10.5,11.5), "3,14 6,12 9,13 8,19 10,26 6,27 3,23"),
        part("leather", (6,4.8,4.8), (8,10.2,11.2), "12,12 15,12 16,19 19,26 15,28 12,23"),
        part("brass", (11,6,6), (14,9,10), "24,13 29,13 30,16 28,20 24,21 22,17"),
        part("iron", (3,10,7.5), (12,11.5,8.5), "6,13 7,9 11,7 22,8 25,12 22,13 20,10 11,10 9,14"),
    ]),
    "dancing_star": ("Dancing Star", [
        part("red", (4,4,4), (12,10,12), "5,13 10,10 22,10 27,15 28,22 23,27 9,28 4,23"),
        part("iron", (5,3,5), (11,12,11), "8,12 12,9 13,12 10,15 11,23 16,27 23,23 25,24 22,29 10,29 7,24 7,16"),
        part("brass", (6,11,6), (10,13,10), "11,10 13,6 20,6 23,9 20,12 13,13"),
        part("wood", (7.6,13,7.5), (8.8,15,8.6), "14,7 15,4 18,2 22,3 21,5 18,5 17,8"),
        part("brass", (7,6,3.7), (9,9,4), "16,12 19,16 17,18 22,21 17,25 12,22 12,18 15,20 14,17"),
    ]),
    "devils_puffball": ("Devil's Puffball", [
        part("leather", (5,3,5), (11,10,11), "8,13 21,13 24,18 23,25 19,29 11,29 7,25 6,18"),
        part("cap", (3,9,4), (13,12,12), "3,15 5,11 10,8 22,8 27,11 29,15 25,17 9,19 4,18"),
        part("cap", (5,12,5), (11,14,11), "7,11 8,7 14,4 19,4 24,7 24,11 19,14 10,14"),
        part("wood", (5,8,4.7), (11,9.3,11.3), "7,16 14,18 24,15 24,18 15,21 7,19"),
        part("gas", (7,5.5,4.7), (9,7.5,5), "13,22 16,20 19,22 17,24 14,25"),
    ]),
    "northern_wind": ("Northern Wind", [
        part("silver", (5,2,6), (11,4,10), "11,23 22,23 22,26 17,30 11,27"),
        part("ice", (5,4,5), (11,12,11), "12,9 19,8 24,12 24,20 20,26 13,28 8,23 7,16"),
        part("silver", (6,12,6), (10,14,10), "11,9 12,4 18,2 22,5 21,9 17,11 12,11"),
        part("iron", (4.8,5,7), (6.2,12,9), "8,13 10,12 10,20 13,25 11,27 7,23 6,18"),
        part("ice", (7.5,7,4.8), (8.5,10,5), "16,13 17,16 21,14 19,18 22,20 18,20 17,24 15,21 11,22 14,18 12,15 15,16"),
    ]),
    "dimeritium_bomb": ("Dimeritium Bomb", [
        part("dim", (5,3,5), (11,12,11), "9,10 21,9 25,13 25,24 21,28 10,29 6,25 6,15"),
        part("dim", (4,12,4), (12,14,12), "6,8 10,5 22,5 26,8 25,11 10,13 6,12"),
        part("iron", (6,14,6), (10,15,10), "11,5 13,2 19,2 22,5 21,7 13,7"),
        part("iron", (4,3,4), (12,5,12), "6,24 11,26 24,23 26,25 24,28 11,30 6,28"),
        part("leather", (5,5,4.8), (6,12,5), "7,12 10,12 10,24 7,25 6,22"),
        part("silver", (7,6,4.7), (9,10,5), "14,14 18,12 22,16 20,22 16,24 13,20 14,17 16,20 19,20 19,16 17,15 15,17"),
    ]),
    "dimeritium_ingot": ("Dimeritium Ingot", [
        part("dim", (2.5,5,5), (13.5,8,11), "3,17 7,12 20,7 27,10 29,14 27,19 12,24 5,23"),
        part("dim", (4,8,6), (12,9.5,10), "7,13 20,8 26,11 25,14 11,20 5,17"),
        part("silver", (6,9.5,7.8), (10,9.7,8.2), "12,15 17,12 20,12 17,13 18,15 15,16 15,14"),
    ]),
    "dimeritium_dust": ("Dimeritium Dust", [
        part("leather", (4,3,5), (12,9,11), "7,13 23,12 26,18 24,24 19,28 10,28 5,23 4,18"),
        part("leather", (5,9,6), (11,11,10), "8,10 12,7 20,7 24,11 21,14 10,15"),
        part("dim", (6,11,6.5), (10,12,9.5), "9,10 12,6 15,7 17,4 21,7 22,10 18,12 12,12"),
        part("wood", (4.8,8.4,4.8), (11.2,9.1,11.2), "6,13 13,14 24,11 25,13 23,16 13,17 7,16"),
    ]),
}

def shade(part_points, palette, rng):
    tile = Image.new("RGBA", (32, 32))
    mask = Image.new("1", tile.size)
    ImageDraw.Draw(mask).polygon(part_points, fill=1)
    left, top, right, bottom = mask.getbbox()
    for y in range(top, bottom):
        for x in range(left, right):
            if not mask.getpixel((x, y)):
                continue
            edge_light = y == 0 or x == 0 or not mask.getpixel((x, y - 1)) or not mask.getpixel((x - 1, y))
            edge_dark = y == 31 or x == 31 or not mask.getpixel((x, y + 1)) or not mask.getpixel((x + 1, y))
            u = (x - left) / max(1, right - left - 1)
            v = (y - top) / max(1, bottom - top - 1)
            tone = 4.7 - 2.4 * u - 1.1 * v + rng.choice((-.6, -.2, 0, .4, .55))
            index = 0 if edge_dark else (4 if edge_light else max(1, min(5, round(tone))))
            tile.putpixel((x, y), ImageColor.getcolor(palette[index], "RGBA"))
    return tile

def illustration(name, parts):
    rng = random.Random(name)
    icon = Image.new("RGBA", (32, 32))
    for material, _, _, points in parts:
        icon.alpha_composite(shade(points, PALETTES[material], rng))
    draw = ImageDraw.Draw(icon)
    highlights = {
        "grapeshot": [(6,19),(11,21),(20,19),(25,18),(20,4)],
        "moon_dust": [(9,16),(10,15),(12,14),(12,23),(17,23),(20,15),(21,20),(26,16),(5,11)],
        "samum": [(11,12),(12,11),(16,15),(18,16),(23,19),(20,4)],
        "dragons_dream": [(10,15),(11,16),(16,20),(19,15),(20,17),(22,18)],
        "dancing_star": [(20,4),(12,15),(22,16),(23,18),(17,22),(10,26)],
        "devils_puffball": [(8,12),(11,9),(14,7),(15,8),(20,8),(24,12),(16,22),(26,5)],
        "northern_wind": [(11,15),(12,14),(18,16),(16,19),(19,21),(13,23),(25,11),(27,9),(5,24)],
        "dimeritium_bomb": [(9,9),(10,8),(23,9),(22,25),(11,27),(17,16),(19,18)],
        "dimeritium_ingot": [(8,14),(9,14),(11,13),(13,12),(20,10),(24,12),(12,21)],
        "dimeritium_dust": [(15,7),(17,6),(18,7),(15,10),(11,9),(20,9),(23,6),(26,10)],
    }
    for i, pixel in enumerate(highlights[name]):
        draw.point(pixel, fill=PALETTES[parts[1][0]][5 if i % 3 != 2 else 4])
    return icon

def geometry(name, parts):
    atlas = Image.new("RGB", (64, 64))
    draw = ImageDraw.Draw(atlas)
    rng = random.Random(name)
    elements = []
    for i, (material, start, end, _) in enumerate(parts):
        palette = PALETTES[material]
        for face, direction in enumerate(("north", "south", "west", "east", "up", "down")):
            x, y = face % 4 * 8, (face // 4 * 2 + i * 4) % 16 * 4
            x += (i // 4) * 32
            faces = elements[-1]["faces"] if face else {}
            if not face:
                elements.append({"from": start, "to": end, "faces": faces})
            faces[direction] = {"uv": [x/4, y/4, (x+8)/4, (y+8)/4], "texture": "#body"}
            for row in range(8):
                for column in range(8):
                    tone = 4.4 - row*.22 - column*.16 + rng.choice((-.55, -.2, .15, .55))
                    if row == 7 or column == 7:
                        tone -= 1
                    if direction == "up":
                        tone += .7
                    if direction == "down":
                        tone -= 1
                    draw.point((x+column, y+row), fill=palette[max(0,min(5,round(tone)))])
            if material in ("moon", "ice", "gas", "red"):
                draw.line((x+1, y+2, x+1, y+4), fill=palette[5])
                draw.point((x+5, y+5), fill=palette[4])

    display = {}
    for hand, scale, pitch in (("firstperson", .57, 15), ("thirdperson", .62, 65)):
        for side, sign in (("right", 1), ("left", -1)):
            display[f"{hand}_{side}hand"] = {
                "rotation": [pitch, 25 * sign, 14 * sign], "translation": [0, 1, 0], "scale": [scale]*3,
            }
    display["gui"] = {"rotation": [20, 32, -12], "translation": [0, 0, 0], "scale": [1.01]*3}
    display["ground"] = {"rotation": [15, 0, 12], "translation": [0, 2.4, 0], "scale": [.65]*3}
    display["fixed"] = {"rotation": [0, 180, 0], "scale": [.86]*3}
    texture = f"witchersbestiary:item/arsenal/{name}"
    return atlas, {"ambientocclusion": False, "textures": {"body": texture, "particle": texture},
                   "elements": elements, "display": display, "gui_light": "front"}

def mist_atlas():
    """Four looping, soft-edged frames with shifting pockets of density."""
    tile = Image.new("RGBA", (128, 32))
    for frame in range(4):
        phase = frame * math.tau / 4
        for y in range(32):
            for x in range(32):
                u, v = (x - 15.5)/15.5, (y - 15.5)/15.5
                radius = math.hypot(u, v)
                edge = max(0, 1 - radius) ** 1.65
                density = .71 + .16 * math.sin(u*11+phase) * math.cos(v*9-phase)
                density += .12 * math.sin(u*18-v*16+phase)
                tile.putpixel((frame*32+x, y), (255, 255, 255, int(255*edge*density)))
    tile.save(ASSETS / "textures/effect/arsenal_mist.png")

def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--review", type=Path, help="write the illustrated atlas to this directory")
    args = parser.parse_args()
    mist_atlas()
    textures = ASSETS / "textures/item"
    (textures / "arsenal").mkdir(exist_ok=True)
    sheet = Image.new("RGB", (960, 440), "#242325")
    draw = ImageDraw.Draw(sheet)
    title = ImageFont.truetype("arial.ttf", 28)
    label = ImageFont.truetype("arial.ttf", 16)
    draw.text((40, 22), "WITCHER’S BESTIARY   /   ALCHEMICAL ARSENAL", font=title, fill="#ecdfc7")
    for index, (name, (caption, parts)) in enumerate(ART.items()):
        icon = illustration(name, parts)
        icon.save(textures / f"{name}.png")
        atlas, model = geometry(name, parts)
        atlas.save(textures / "arsenal" / f"{name}.png")
        (ASSETS / "models/item" / f"{name}.json").write_text(json.dumps(model, indent=2) + "\n", encoding="utf-8")
        page = ASSETS / "textures/gui/bestiary" / f"{name}.png"
        book = Image.new("RGBA", (128, 128))
        book.alpha_composite(icon.resize((96, 96), Image.Resampling.NEAREST), (16, 16))
        book.save(page)
        x, y = 40 + (index % 5)*182, 74 + (index // 5)*178
        draw.rectangle((x, y, x+151, y+151), fill="#302e30", outline="#625748")
        sheet.paste(icon.resize((112, 112), Image.Resampling.NEAREST), (x+20, y+8),
                    icon.resize((112, 112), Image.Resampling.NEAREST))
        draw.text((x+76, y+132), caption, anchor="mm", font=label, fill="#ecdfc7")
    if args.review:
        args.review.mkdir(parents=True, exist_ok=True)
        sheet.save(args.review / "Arsenal Icons.png")

if __name__ == "__main__":
    main()
