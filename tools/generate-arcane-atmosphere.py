"""Paint the procedural VFX atlas and the scattered light from the Yrden seal."""
from math import cos, exp, pi, sin, sqrt
from pathlib import Path

from PIL import Image, ImageFilter

ROOT = Path(__file__).resolve().parents[1] / "src/main/resources/assets/witchersbestiary/textures/effect"
TILE = 128
TURN = 2*pi


def unit(value):
    return min(1, max(0, value))


def turbulence(x, y, phase):
    return (.53*sin(3.3*x + 5.7*y + phase + .8*sin(y*5-x*4))
            + .26*cos(10*x - 7*y - phase + sin(x*4+y*4))
            + .14*sin(16*x + 15*y + phase) + .07*cos(33*x - 28*y - phase))


def paint(row, x, y, phase):
    noise = turbulence(x, y, phase)
    edge = unit((1-abs(x)) * 4) * unit((1-abs(y)) * 4)
    if row == 0:
        radius = sqrt((x*.92)**2 + (y*1.03)**2)
        alpha = unit(1-radius)**1.33 * unit(.78 + .59*noise + .22*sin(y*9+x*3+phase))
        vein = unit(1-abs(y+.37*sin(x*3+phase)) * 4) * unit(1-abs(x)) * .19
        return 183, 162, 230, int(255*edge*unit(alpha+vein))
    if row == 1:
        curl = .35*sin(x*2.7+phase*.28) + .08*noise
        density = exp(-5.3*abs(y-curl)) + .40*exp(-5.6*abs(y-curl+.23))
        return 190, 226, 255, int(255*edge*density*unit(.58 + .45*noise)*unit(1-x*x)**.65)
    halo = unit(1-sqrt(x*x+y*y))
    spread = .36*halo**1.7 + .64*halo**7
    star = .23*max(exp(-19*abs(y))*unit(1-abs(x))**3, exp(-25*abs(x))*unit(1-abs(y))**3)
    return 255, 247, 232, int(255*edge*unit(spread+star))


def atlas():
    image = Image.new("RGBA", (TILE*4, TILE*4))
    for row in range(3):
        for frame in range(4):
            tile = Image.new("RGBA", (TILE, TILE))
            tile.putdata([paint(row, (x+.5)/64-1, (y+.5)/64-1, frame*TURN/4)
                          for y in range(TILE) for x in range(TILE)])
            image.paste(tile, (frame*TILE, row*TILE))
    image.save(ROOT / "arcane_atmosphere.png")


def ward_glow():
    with Image.open(ROOT / "yrden_seal.png") as original:
        ink = original.getchannel("A").point(lambda a: max(0, a-43))
    near = ink.filter(ImageFilter.GaussianBlur(3.8))
    far = ink.filter(ImageFilter.GaussianBlur(11))
    image = Image.new("RGBA", near.size)
    image.putdata([(157, 59, 243, min(210, int(a*2.1 + b*2.3))) for a,b in zip(near.tobytes(), far.tobytes())])
    image.save(ROOT / "yrden_glow.png")


def quen_veil():
    size = 256
    image = Image.new("RGBA", (size, size))
    pixels = []
    for row in range(size):
        for column in range(size):
            u, v = column*TURN/size, row*TURN/size
            fold = u*4 + v*3 + .90*sin(2*u-v) + .47*sin(7*u+2*v)
            thread = (.5+.5*cos(fold))**10
            turbulence = .5+.25*sin(3*u+5*v+sin(3*u-v))+.25*sin(u-3*v)
            shaft = (.5+.5*cos(2*u-v+sin(u+3*v)))**3
            ink = unit(.17+.42*thread*(.36+.64*turbulence)+.31*shaft*turbulence)
            pixels.append((255, int(156+89*thread), int(63+132*thread), int(255*ink)))
    image.putdata(pixels)
    image.save(ROOT / "quen_veil_atmosphere.png")


if __name__ == "__main__":
    atlas()
    ward_glow()
    quen_veil()
