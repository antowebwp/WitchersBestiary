"""Prepare the local-only automatic mausoleum datapack from the verified QP-00 export."""
import argparse
from hashlib import sha256
from io import BytesIO
from pathlib import Path
from tempfile import TemporaryDirectory
from zipfile import ZIP_DEFLATED, ZipFile, ZipInfo
import gzip

import nbtlib

SOURCE_SHA256 = "6fa0a703a0b9ff8fcf09c3a25e904224ba5e8c53aeeeab83a8d6d661aa8ad508"
SITE = Path(__file__).resolve().parents[2] / "examples/quest-packs/seventh-name-site"


def prepare(source):
    raw = source.read_bytes()
    if sha256(raw).hexdigest() != SOURCE_SHA256:
        raise ValueError("Expected the audited QP-00 private-native mausoleum_crypt.nbt")
    document = nbtlib.File.parse(BytesIO(gzip.decompress(raw)))
    palette = document["palette"]
    blocks = {tuple(map(int, row["pos"])): row for row in document["blocks"]}

    def name(row):
        return str(palette[int(row["state"])]["Name"])

    dry_stone = next(i for i, state in enumerate(palette) if state["Name"] == "minecraft:stone_bricks")
    for pos in ((6, 0, 10), (7, 0, 10), (6, 7, 22), (7, 7, 22)):
        row = blocks[pos]
        row["state"] = nbtlib.Int(dry_stone)
        del row["nbt"]

    # Extend the level path, flatten the outside stair pair and support both NPCs.
    for x in range(5, 9):
        for z in range(25, 30):
            row = blocks[x, 8, z]
            if name(row) == "minecraft:air" or (x in (6, 7) and z == 26):
                row["state"] = nbtlib.Int(dry_stone)

    # Preserve exterior soil below grade. Keep authored air between walls and
    # preserve all air above grade, including the entrance and NPC clearances.
    for y in range(9):
        for z in range(30):
            solids = [x for x in range(13) if name(blocks[x, y, z]) != "minecraft:air"]
            for x in range(13):
                if (not solids or x < solids[0] or x > solids[-1]) and name(blocks[x, y, z]) == "minecraft:air":
                    del blocks[x, y, z]

    used = sorted({int(row["state"]) for row in blocks.values()})
    index = {old: new for new, old in enumerate(used)}
    document["palette"] = nbtlib.List[nbtlib.Compound]([palette[old] for old in used])
    for row in blocks.values():
        row["state"] = nbtlib.Int(index[int(row["state"])])
    document["blocks"] = nbtlib.List[nbtlib.Compound](blocks.values())
    stream = BytesIO()
    document.write(stream)
    return gzip.compress(stream.getvalue(), mtime=0)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("source", type=Path)
    parser.add_argument("output", type=Path)
    args = parser.parse_args()
    files = {path.relative_to(SITE).as_posix(): path.read_bytes() for path in SITE.rglob("*") if path.is_file()}
    files["data/seventh_name/structure/mausoleum_auto.nbt"] = prepare(args.source)
    if args.output.suffix.lower() != ".zip" or args.output.exists():
        parser.error("Choose a new .zip file")
    args.output.parent.mkdir(parents=True, exist_ok=True)
    with TemporaryDirectory(dir=args.output.parent) as temp:
        staged = Path(temp) / "site.zip"
        with ZipFile(staged, "w") as archive:
            for name, data in sorted(files.items()):
                archive.writestr(ZipInfo(name), data, compress_type=ZIP_DEFLATED)
        staged.rename(args.output)


if __name__ == "__main__":
    main()
