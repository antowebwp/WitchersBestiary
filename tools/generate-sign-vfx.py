"""Build the original Yrden seal and the Quen energy texture."""
from math import cos, pi, sin
from pathlib import Path

from PIL import Image, ImageDraw, ImageFilter

ROOT = Path(__file__).resolve().parents[1] / "src/main/resources/assets/witchersbestiary/textures/effect"
SIZE = 768
MID = SIZE / 2


def polar(angle, radius):
    return MID + cos(angle) * radius * MID, MID + sin(angle) * radius * MID


def yrden():
    mask = Image.new("L", (SIZE, SIZE))
    lines = ImageDraw.Draw(mask)

    def ring(r, width, opacity):
        lines.ellipse((*polar(5*pi/4, 2**.5*r), *polar(pi/4, 2**.5*r)), outline=opacity, width=width)

    def polygon(sides, radius, rotation, alpha, width):
        points = [polar(rotation + i*2*pi/sides, radius) for i in range(sides)]
        lines.line(points + points[:1], fill=alpha, width=width, joint="curve")

    for radii in ((.991, 5, 245), (.959, 2, 188), (.770, 3, 208), (.738, 2, 145),
                  (.420, 2, 170), (.350, 2, 110), (.126, 3, 210)):
        ring(*radii)
    for rotation in (pi/6, -pi/6):
        polygon(3, .722, rotation, 188, 3)
    polygon(6, .625, 0, 130, 2)
    polygon(4, .213, 0, 230, 4)
    for index in range(24):
        angle = index * pi / 12
        if index % 4 == 0:
            points = [polar(angle, .931), polar(angle + .041, .865),
                      polar(angle, .795), polar(angle - .041, .865)]
            lines.line(points + points[:1], fill=248, width=4)
            lines.line([polar(angle, .724), polar(angle, .652)], fill=180, width=3)
            continue
        def stroke(coords, alpha=228, width=4):
            lines.line([polar(angle + offset, distance) for offset, distance in coords],
                       fill=alpha, width=width)
        hand = 1 if index % 2 else -1
        stroke([(0, .799), (0, .915), (.035*hand, .895)])
        stroke([(-.037*hand, .84), (0, .875), (.030*hand, .844)])
        if index % 3 == 0:
            stroke([(-.037, .823), (.030, .823)], 183, 3)
    halo = mask.filter(ImageFilter.GaussianBlur(8))
    image = Image.new("RGBA", (SIZE, SIZE))
    image.putdata([
        (min(255, 104 + ink//2), 34 + ink//2, 174 + ink//3,
         min(255, (31 if (x+.5-MID)**2 + (y+.5-MID)**2 < (.995*MID)**2 else 0)
             + ink + glow//2))
        for y in range(SIZE) for x in range(SIZE)
        for ink, glow in [(mask.getpixel((x, y)), halo.getpixel((x, y)))]
    ])
    image.resize((512, 512), Image.Resampling.LANCZOS).save(ROOT / "yrden_seal.png")


def quen():
    size = 256
    image = Image.new("RGBA", (size, size))
    pixels = []
    for y in range(size):
        for x in range(size):
            u, v = x / size * 2*pi, y / size * 2*pi
            wave = .5 + .5*sin(5*u + 3*v + .9*sin(2*u-v) + .55*cos(7*u+v))
            filament = wave**11
            veil = (.5 + .5*cos(2*u-2*v+sin(3*u+v)))**3
            pixels.append((255, int(156+82*filament), int(48+143*filament),
                           int(48+147*filament+55*veil)))
    image.putdata(pixels)
    image.save(ROOT / "quen_filaments.png")


if __name__ == "__main__":
    ROOT.mkdir(parents=True, exist_ok=True)
    yrden()
    quen()
