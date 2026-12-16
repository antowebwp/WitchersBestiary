"""Generate the original torn parchment textures for Stage 23N."""
import math
import random
from pathlib import Path

from PIL import Image, ImageDraw

ROOT = Path(__file__).resolve().parents[1] / "src/main/resources/assets/witchersbestiary/textures"


def paper_panel(style):
    width, height = 256, 192
    rng = random.Random(23901 + ("aged", "sealed", "torn", "alchemist").index(style) * 113)
    result = Image.new("RGBA", (width, height))
    ragged = style == "torn"
    base = {"aged": (244, 209, 151), "sealed": (248, 219, 169),
            "torn": (233, 202, 153), "alchemist": (236, 213, 160)}[style]
    rim = [rng.uniform(-2, 2) for _ in range(112)]
    fibers = [rng.randrange(-4, 5) for _ in range(height)]
    blemishes = [(rng.randrange(width), rng.choice((rng.randrange(18, 55), rng.randrange(151, 192))),
                  rng.uniform(5, 27), rng.uniform(2, 8)) for _ in range(14)]
    for y in range(height):
        for x in range(width):
            left = 4 + rim[y//4] + 1.8*math.sin(y/9)
            right = 4 + rim[48+y//4] + 1.5*math.sin(y/11)
            top = 4 + rim[48+x//4] + 1.3*math.sin(x/10)
            bottom = 4 + rim[x//4] + 1.4*math.sin(x/8)
            if ragged:
                left += max(0, 19 - abs(y-145)*1.3)
                right += max(0, 17 - abs(y-33)*1.45)
                top += max(0, 8 - abs(x-189)*.7)
                bottom += max(0, 15 - abs(x-59)*.86)
            edge = min(y-top, height-1-y-bottom, x-left, width-1-x-right)
            edge -= max(0, 12-min(x,width-1-x)-min(y,height-1-y))
            if edge < 0:
                continue
            stain = max(0, 20-edge) ** 1.12 * (1.35 if ragged else .96)
            stain += sum(strength*(1-distance/radius)**2 for bx,by,radius,strength in blemishes
                         if (distance:=math.hypot((x-bx)*.79,y-by))<radius)
            stain += 5*math.sin(x/29+y/22)*math.cos(y/26) + (17 if edge<1.6 else 0)
            grain = rng.randint(-5, 5) + fibers[y]*.45
            if ragged and edge<23:
                stain += max(0, math.sin((y+x)*.72)*3)
            rgb = tuple(round(max(0,min(255,c-stain*k+grain))) for c,k in zip(base,(1,1.08,1.14)))
            result.putpixel((x,y),rgb+(255,))
    draw = ImageDraw.Draw(result)
    if style == "sealed":
        light, dark = (177,116,74,255), (127,65,47,255)
        draw.rectangle((11,10,244,181),outline=light)
        draw.rectangle((13,12,242,179),outline=dark)
        for x,sx in ((15,1),(240,-1)):
            for y,sy in ((14,1),(177,-1)):
                draw.line([(x,y+sy*10),(x+sx*3,y+sy*3),(x+sx*11,y+sy)],fill=dark)
                draw.line([(x+sx*2,y+sy*14),(x+sx*5,y+sy*6),(x+sx*14,y+sy*3)],fill=light)
        draw.polygon([(122,9),(134,9),(134,16),(128,21),(122,16)],fill=dark)
        draw.line([(125,12),(128,16),(131,12)],fill=(235,190,120,255))
        draw.line([(227,181),(245,166),(252,160)],fill=(112,71,43,255),width=3)
        draw.line([(230,184),(246,170),(252,164)],fill=(190,139,76,255),width=2)
        cx,cy,r = 237,171,11
        wax = [(round(cx+(r+(i%3-1)*.7)*math.cos(i*math.tau/20)),
                round(cy+(r+(i%3-1)*.7)*math.sin(i*math.tau/20))) for i in range(20)]
        draw.polygon(wax,fill=(103,34,30,255))
        draw.ellipse((227,161,246,180),fill=(159,54,41,255),outline=(211,103,70,255))
        draw.ellipse((230,164,243,177),outline=(96,31,27,255))
        draw.line([(233,169),(234,173),(237,174),(240,171),(240,167),(237,168),(235,166)],fill=(104,33,26,255),width=2)
    elif style == "torn":
        for x0,y0 in ((27,25),(216,14),(209,163),(44,167),(245,108)):
            for _ in range(rng.randint(12,27)):
                x,y=rng.randrange(x0-12,x0+13),rng.randrange(y0-9,y0+10)
                if 0<=x<width and 0<=y<height and result.getpixel((x,y))[3]:
                    c=result.getpixel((x,y))
                    shade=rng.randrange(13,39)
                    draw.point((x,y),fill=tuple(max(0,v-shade) for v in c[:3])+(255,))
        for line in ([(7,116),(13,120),(20,131),(25,132)],
                     [(200,11),(205,15),(210,16),(215,27)],
                     [(230,180),(225,172),(218,169),(215,161)],[(45,178),(49,171),(55,157)]):
            draw.line(line,fill=(173,125,84,255))
    elif style == "alchemist":
        faint, ink = (168,137,87,255), (111,105,63,255)
        draw.rectangle((10,10,245,180),outline=faint)
        for side in (0,1):
            reflect=lambda x: 255-x if side else x
            nodes=[(reflect(13),151),(reflect(15),132),(reflect(12),106),(reflect(15),81),(reflect(11),63)]
            draw.line(nodes,fill=ink)
            for index,(x,y) in enumerate(nodes[1:]):
                dx=1 if side else -1
                draw.polygon([(x,y),(x+dx*(5+index%2),y-7),(x+dx*5,y-12),(x+dx*2,y-6)],fill=(139,132,76,255))
        cx,cy=211,17
        draw.ellipse((cx-9,cy-9,cx+9,cy+9),outline=ink)
        draw.line([(cx,cy-8),(cx-7,cy+6),(cx+7,cy+6),(cx,cy-8)],fill=ink)
        draw.ellipse((cx-3,cy-2,cx+3,cy+4),outline=faint)
        draw.line([(32,172),(35,168),(36,158),(41,158),(41,168),(46,173)],fill=ink)
        draw.arc((30,163,46,179),0,180,fill=ink)
        draw.arc((212,164,235,177),181,356,fill=ink)
        draw.line([(214,170),(232,170)],fill=ink)
        draw.line([(223,170),(223,179)],fill=ink)
    name = "torn_page.png" if style == "aged" else "note_"+style+".png"
    result.save(ROOT / "gui" / name, optimize=True)


def item_texture():
    tex = Image.new("RGBA", (32, 32), (204, 157, 98, 255))
    draw = ImageDraw.Draw(tex)
    rng = random.Random(23902)
    draw.rectangle((4, 2, 27, 29), fill=(239, 207, 147, 255))
    for _ in range(120):
        x, y = rng.randrange(5, 27), rng.randrange(3, 29)
        draw.point((x, y), fill=rng.choice(((221, 181, 119, 255), (250, 225, 170, 255))))
    for i, length in enumerate((13, 17, 15, 11, 17)):
        y = 8 + 4 * i
        draw.line((8, y, 8 + length - 1, y), fill=(137, 93, 63, 255))
    tex.save(ROOT / "item/torn_page.png")


if __name__ == "__main__":
    (ROOT / "gui").mkdir(parents=True, exist_ok=True)
    for style in ("aged", "sealed", "torn", "alchemist"):
        paper_panel(style)
    item_texture()
