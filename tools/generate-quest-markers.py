"""Build the native 16x16 quest marker sprites from their editable pixel rows."""
from pathlib import Path
import struct
import zlib

PALETTE = {
    ".": (0, 0, 0, 0), "X": (49, 28, 14, 255),
    "H": (255, 241, 161, 255), "G": (255, 203, 54, 255),
    "S": (205, 119, 18, 255),
}
SYMBOLS = {
    "offer": (
        "....XXXX....",
        "...XHHHGX...",
        "...XHGGGX...",
        "...XHGGGX...",
        "...XGGSX....",
        "....XGSX....",
        "....XGSX....",
        "....XXXX....",
        "............",
        "....XXXX....",
        "...XHGGX....",
        "...XGGSX....",
        "....XXXX....",
    ),
    "active": (
        "...XXXXXX...",
        "..XHHHGGX...",
        ".XHGGGGSX...",
        ".XGXXXGSX...",
        "..XX.XGSX...",
        "....XGSX....",
        "...XGSX.....",
        "...XXXX.....",
        "............",
        "...XXXX.....",
        "..XHGGX.....",
        "..XGGSX.....",
        "...XXXX.....",
    ),
}

def chunk(kind, data):
    return struct.pack(">I", len(data)) + kind + data + struct.pack(">I", zlib.crc32(kind + data))

def sprite(rows):
    assert len(rows) == 13 and all(len(row) == 12 for row in rows)
    square = ["." * 16] + [".." + row + ".." for row in rows] + ["." * 16] * 2
    pixels = b"".join(b"\0" + b"".join(bytes(PALETTE[pixel]) for pixel in row) for row in square)
    return (b"\x89PNG\r\n\x1a\n" + chunk(b"IHDR", struct.pack(">IIBBBBB", 16, 16, 8, 6, 0, 0, 0))
            + chunk(b"IDAT", zlib.compress(pixels, 9)) + chunk(b"IEND", b""))

if __name__ == "__main__":
    textures = Path(__file__).resolve().parents[1] / "src/main/resources/assets/witchersbestiary/textures/gui"
    for name, rows in SYMBOLS.items():
        (textures / f"quest_marker_{name}.png").write_bytes(sprite(rows))
