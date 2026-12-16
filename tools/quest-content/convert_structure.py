"""Convert a local schematic into Quest Engine structure pieces."""
import argparse
import json
from pathlib import Path
import tempfile

from structure_io import KEY, Template, check, convert, ident, inside, template_bytes


def convert_project(args):
    template = convert(args.input, args.strip_data, args.palette)
    check(not args.output.exists(), f"Output already exists: {args.output}")
    name = args.name or args.input.stem.lower().replace(" ", "_")
    ident(f"{args.namespace}:{name}")
    check(KEY.fullmatch(name) and name not in (".", ".."), "Expected one resource name")
    points = []
    if args.points:
        points = json.loads(args.points.read_text(encoding="utf-8-sig"))["points"]
        ids = set()
        for point in points:
            check(set(point) == {"id", "x", "y", "z"} and KEY.fullmatch(point["id"])
                  and point["id"] not in ids, f"Invalid or duplicate point: {point}")
            pos = tuple(point[key] for key in "xyz")
            check(all(type(value) is int for value in pos) and inside(template.size, pos), f"Point outside template: {point}")
            ids.add(point["id"])
        check(1 <= len(points) <= 32, "A point manifest takes 1–32 points")

    args.output.parent.mkdir(parents=True, exist_ok=True)
    width, height, depth = template.size
    automatic = width <= 12 and height <= 16 and depth <= 12
    with tempfile.TemporaryDirectory(dir=args.output.parent) as tmp:
        stage = Path(tmp) / "stage"
        structures = stage / "structures"
        structures.mkdir(parents=True)
        resource = f"{args.namespace}:{name}"
        location = {"policy": "STRICT" if automatic else "OPERATOR_APPROVED", "points": points}
        if automatic or not args.split:
            (structures / f"{name}.nbt").write_bytes(template_bytes(template))
            location["structure"] = resource
        else:
            pieces = []
            size = args.split
            grouped = {}
            for (x, y, z), value in template.blocks.items():
                origin = (x // size * size, 0, z // size * size)
                grouped.setdefault(origin, {})[(x - origin[0], y, z - origin[2])] = value
            for x in range(0, width, size):
                for z in range(0, depth, size):
                    origin = (x, 0, z)
                    path = f"{name}/part_{x}_{z}"
                    piece = Template((min(size, width - x), height, min(size, depth - z)), grouped.get(origin, {}))
                    output = structures / f"{path}.nbt"
                    output.parent.mkdir(exist_ok=True)
                    output.write_bytes(template_bytes(piece))
                    pieces.append({"structure": f"{args.namespace}:{path}", "offset": dict(zip("xyz", origin))})
            location["pieces"] = pieces
        report = {"input": args.input.name, "size": list(template.size), "blocks": len(template.blocks),
                  "discarded_entity_records": template.stripped, "locationFields": location}
        (stage / "structure-manifest.json").write_text(json.dumps(report, indent=2, ensure_ascii=False) + "\n", encoding="utf-8")
        stage.rename(args.output)
    print(f"{len(template.blocks)} blocks in {template.size}, {len(location.get('pieces', [1]))} part(s)")
    if template.stripped:
        print(f"WARNING: discarded {template.stripped} entity/block entity records")
    print(args.output / "structure-manifest.json")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--input", type=Path, required=True)
    parser.add_argument("--output", type=Path, required=True, help="New output folder")
    parser.add_argument("--namespace", default="example")
    parser.add_argument("--name", help="Structure resource basename")
    parser.add_argument("--split", type=int, choices=(16, 32), default=16, help="Horizontal size of large parts")
    parser.add_argument("--single", action="store_const", dest="split", const=0, help="Keep a large structure in one file")
    parser.add_argument("--points", type=Path, help="JSON containing a points array")
    parser.add_argument("--palette", type=int, help="Palette index for multi-palette Structure NBT")
    parser.add_argument("--strip-data", action="store_true", help="Explicitly discard all entities and block entity NBT")
    args = parser.parse_args()
    try:
        convert_project(args)
    except (OSError, TypeError, ValueError, KeyError, AttributeError, IndexError) as error:
        parser.exit(1, f"ERROR: {error}\n")


if __name__ == "__main__":
    main()
