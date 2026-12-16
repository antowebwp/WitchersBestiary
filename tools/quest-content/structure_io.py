"""Bounded Structure Template and Sponge Schematic conversion for Minecraft 1.21.1."""
from dataclasses import dataclass
from pathlib import Path
import gzip
import io
import json
import re

import nbtlib as nbt

ROOT = Path(__file__).resolve().parents[2]
MATERIALS = json.loads((ROOT / "src/main/resources/witchersbestiary/quest-structure-materials.json").read_text(encoding="utf-8"))
EMPTY = {"air", "cave_air", "void_air", "structure_void"}
VERSION = 3955
MAX_NBT = 32 * 1024 * 1024
MAX_BLOCKS = 32768
ID = re.compile(r"[a-z0-9_.-]+:[a-z0-9/._-]+\Z")
KEY = re.compile(r"[a-z0-9_.-]{1,64}\Z")


@dataclass
class Template:
    size: tuple
    blocks: dict
    stripped: int = 0


def check(condition, message):
    if not condition:
        raise ValueError(message)


def dimensions(size):
    check(len(size) == 3 and all(1 <= v <= limit for v, limit in zip(size, (64, 32, 64))),
          "Structure size must fit 64 × 32 × 64")
    return size


def inside(size, pos):
    return len(pos) == 3 and all(0 <= v < limit for v, limit in zip(pos, size))


def ident(value):
    check(isinstance(value, str) and ID.fullmatch(value) and len(value) <= 128
          and all(part not in ("", ".", "..") for part in value.split(":", 1)[1].split("/")),
          f"Invalid resource ID: {value}")
    return value


def state(name, properties):
    namespace, block = ident(name).split(":", 1)
    check(namespace == "minecraft" and block in MATERIALS, f"Unknown or unsupported block: {name}")
    for key, value in properties.items():
        check(value in MATERIALS[block].get(key, ()), f"Unknown block state: {name}[{key}={value}]")
    check(properties.get("waterlogged") != "true", f"Wet block state: {name}")
    return name, tuple(sorted(properties.items()))


def state_snbt(raw):
    name, bracket, tail = raw.partition("[")
    props = {}
    if bracket:
        check(tail.endswith("]"), f"Invalid Sponge block state: {raw}")
        for prop in tail[:-1].split(","):
            key, equals, value = prop.partition("=")
            check(equals and key not in props, f"Invalid Sponge block state: {raw}")
            props[key] = value
    return state(name, props)


def state_nbt(row):
    props = row.get("Properties", {})
    check(isinstance(props, dict) and all(isinstance(v, nbt.String) for v in props.values()),
          f"Invalid NBT properties on {row.get('Name')}")
    return state(str(row["Name"]), {k: str(v) for k, v in props.items()})


def nbt_file(path):
    check(path.stat().st_size <= 8 * 1024 * 1024, f"Compressed input too large: {path}")
    with path.open("rb") as file:
        zipped = file.read(2) == b"\x1f\x8b"
        file.seek(0)
        if zipped:
            with gzip.GzipFile(fileobj=file) as stream:
                data = stream.read(MAX_NBT + 1)
        else:
            data = file.read(MAX_NBT + 1)
    check(len(data) <= MAX_NBT, f"Decompressed input too large: {path}")
    stream = io.BytesIO(data)
    root = nbt.File.parse(stream)
    check(stream.tell() == len(data), f"Trailing or malformed NBT: {path}")
    return root


def filtered_data(count, strip):
    check(not count or strip, f"Contains {count} entities or block entity records. Review them or use --strip-data.")
    return count


def native(root, strip=False, palette_index=None):
    size = dimensions(tuple(map(int, root["size"])))
    check(int(root["DataVersion"]) == VERSION, "Re-export Structure NBT in Minecraft 1.21.1 (DataVersion 3955)")
    count = len(root.get("entities", ()))
    palettes = root.get("palettes")
    if palettes is not None:
        check(palette_index is not None and 0 <= palette_index < len(palettes),
              "Multiple palettes require --palette INDEX")
        palette = palettes[palette_index]
    else:
        check(palette_index is None, "--palette applies only to multi-palette NBT")
        palette = root["palette"]
    palette = list(map(state_nbt, palette))
    blocks, seen = {}, set()
    for row in root["blocks"]:
        at, index = tuple(map(int, row["pos"])), int(row["state"])
        check(inside(size, at) and at not in seen and 0 <= index < len(palette), f"Invalid or duplicate block at {at}")
        seen.add(at)
        count += "nbt" in row
        value = palette[index]
        if value[0].split(":")[1] not in EMPTY:
            blocks[at] = value
    return Template(size, blocks, filtered_data(count, strip))


def varints(values):
    value = shift = 0
    for byte in values:
        byte = int(byte) & 255
        check(shift < 35 and (shift != 28 or byte <= 7), "Invalid palette VarInt")
        value |= (byte & 127) << shift
        if byte & 128:
            shift += 7
        else:
            yield value
            value = shift = 0
    check(shift == 0, "Truncated palette VarInt")


def sponge(root, strip=False):
    root = root.get("Schematic", root)
    version = int(root["Version"])
    check(version in (2, 3), "Supported Sponge versions are 2 and 3")
    check(int(root["DataVersion"]) == VERSION, "Re-export Sponge schematic in Minecraft 1.21.1 (DataVersion 3955)")
    width, height, length = size = dimensions(tuple(int(root[key]) for key in ("Width", "Height", "Length")))
    data = root["Blocks"] if version == 3 else root
    palette = {}
    for name, index in data["Palette"].items():
        check(int(index) not in palette and int(index) >= 0, "Duplicate or invalid Sponge palette index")
        palette[int(index)] = state_snbt(name)
    total = width * height * length
    blocks = {}
    count = 0
    for i, index in enumerate(varints(data["Data" if version == 3 else "BlockData"])):
        check(i < total and index in palette, "Sponge volume or palette index mismatch")
        value = palette[index]
        if value[0].split(":")[1] not in EMPTY:
            blocks[(i % width, i // (width * length), (i // width) % length)] = value
        count += 1
    check(count == total, f"Expected {total} Sponge blocks, read {count}")
    unsafe = len(root.get("Entities", ())) + len(data.get("BlockEntities", ()))
    return Template(size, blocks, filtered_data(unsafe, strip))


def litematica(root, strip=False):
    check(int(root["Version"]) in (6, 7) and int(root["MinecraftDataVersion"]) == VERSION,
          "Expected Litematica format 6/7 exported in Minecraft 1.21.1 (DataVersion 3955)")
    regions = root["Regions"]
    check(1 <= len(regions) <= 64, "Expected 1–64 Litematica regions")
    extents, blocks = [], {}
    unsafe = 0
    for name, region in regions.items():
        signed = tuple(int(region["Size"][key]) for key in "xyz")
        start = tuple(int(region["Position"][key]) for key in "xyz")
        width, height, depth = size = dimensions(tuple(abs(value) for value in signed))
        low = tuple(a + min(0, value + 1) for a, value in zip(start, signed))
        high = tuple(a + value for a, value in zip(low, size))
        check(not any(all(a < d and c < b for a, b, c, d in zip(low, high, lo, hi))
                      for lo, hi in extents), f"Overlapping Litematica region: {name}")
        extents.append((low, high))
        palette = list(map(state_nbt, region["BlockStatePalette"]))
        check(bool(palette), f"Empty palette in {name}")
        bits = max(2, (len(palette) - 1).bit_length())
        volume = width * height * depth
        words = [int(word) & ((1 << 64) - 1) for word in region["BlockStates"]]
        check(len(words) == (volume * bits + 63) // 64, f"Packed state array length mismatch in {name}")
        for i in range(volume):
            word, offset = divmod(i * bits, 64)
            index = words[word] >> offset
            if offset + bits > 64:
                index |= words[word + 1] << (64 - offset)
            index &= (1 << bits) - 1
            check(index < len(palette), f"Invalid palette index in {name}")
            value = palette[index]
            if value[0].split(":")[1] not in EMPTY:
                pos = (low[0] + i % width, low[1] + i // (width * depth), low[2] + (i // width) % depth)
                blocks[pos] = value
                check(len(blocks) <= MAX_BLOCKS, "Litematica exceeds placed block budget")
        unsafe += sum(len(region.get(key, ())) for key in ("TileEntities", "Entities", "PendingBlockTicks", "PendingFluidTicks"))
    lower = tuple(min(low[i] for low, _ in extents) for i in range(3))
    upper = tuple(max(high[i] for _, high in extents) for i in range(3))
    size = dimensions(tuple(b - a for a, b in zip(lower, upper)))
    normalized = {tuple(b - a for a, b in zip(lower, pos)): value for pos, value in blocks.items()}
    return Template(size, normalized, filtered_data(unsafe, strip))


def convert(path, strip=False, palette_index=None):
    suffix = path.suffix.lower()
    check(suffix in (".nbt", ".schem", ".litematic"),
          "Use Sponge .schem, Litematica .litematic or Minecraft Structure .nbt. Re-export legacy .schematic.")
    data = nbt_file(path)
    if suffix == ".nbt":
        result = native(data, strip, palette_index)
    else:
        check(palette_index is None, "--palette applies only to multi-palette NBT")
        result = sponge(data, strip) if suffix == ".schem" else litematica(data, strip)
    check(0 < len(result.blocks) <= MAX_BLOCKS, f"Structure requires 1–{MAX_BLOCKS} placed blocks")
    return result


def template_bytes(template):
    palette = sorted(set(template.blocks.values())) or [("minecraft:air", ())]
    indices = {value: i for i, value in enumerate(palette)}
    states = []
    for name, props in palette:
        row = nbt.Compound({"Name": nbt.String(name)})
        if props:
            row["Properties"] = nbt.Compound({k: nbt.String(v) for k, v in props})
        states.append(row)
    file = nbt.File({
        "DataVersion": nbt.Int(VERSION),
        "size": nbt.List[nbt.Int](template.size),
        "palette": nbt.List[nbt.Compound](states),
        "blocks": nbt.List[nbt.Compound]([
            nbt.Compound({"pos": nbt.List[nbt.Int](pos), "state": nbt.Int(indices[value])})
            for pos, value in sorted(template.blocks.items())]),
        "entities": nbt.List[nbt.Compound](),
    })
    output = io.BytesIO()
    file.write(output)
    return gzip.compress(output.getvalue(), mtime=0)
