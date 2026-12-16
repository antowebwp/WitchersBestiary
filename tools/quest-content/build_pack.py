"""Validate and build a Minecraft 1.21.1 Quest Pack ZIP."""
import argparse
from pathlib import Path
import tempfile
from zipfile import ZipFile, ZipInfo, ZIP_DEFLATED

from pack import json_bytes, load
from structure_io import check


def write_zip(output, payload):
    check(not output.exists(), f"Output already exists: {output}")
    output.parent.mkdir(parents=True, exist_ok=True)
    with tempfile.TemporaryDirectory(dir=output.parent) as tmp:
        stage = Path(tmp) / "pack.zip"
        with ZipFile(stage, "w") as archive:
            for name, data in sorted(payload.items()):
                info = ZipInfo(name)
                info.compress_type = ZIP_DEFLATED
                archive.writestr(info, data)
        stage.rename(output)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--input", type=Path, required=True)
    parser.add_argument("--output", type=Path, required=True, help="New datapack ZIP path")
    parser.add_argument("--client-output", type=Path, help="Optional companion resource pack ZIP for lang/")
    args = parser.parse_args()
    try:
        pack, _ = load(args.input)
        check(args.output.suffix.lower() == ".zip", "Expected .zip output")
        check(not args.output.exists(), f"Output already exists: {args.output}")
        if args.client_output:
            check(pack.client and args.client_output.suffix.lower() == ".zip"
                  and args.output.resolve() != args.client_output.resolve(), "Provide a separate client ZIP path with lang/ content")
            check(not args.client_output.exists(), f"Output already exists: {args.client_output}")
            pack.client["pack.mcmeta"] = json_bytes({"pack": {"pack_format": 34, "description": pack.description}})
            write_zip(args.client_output, pack.client)
        elif pack.client:
            print("WARNING: lang/ is client-side. Use --client-output to export it into a resource pack.")
        pack.data["pack.mcmeta"] = json_bytes({"pack": {"pack_format": 48, "description": pack.description}})
        write_zip(args.output, pack.data)
    except (OSError, ValueError, KeyError, TypeError, AttributeError, IndexError, RecursionError) as error:
        parser.exit(1, f"ERROR: {error}\n")
    for warning in pack.warnings:
        print(f"WARNING: {warning}")
    print(f"OK {args.output}")


if __name__ == "__main__":
    main()
