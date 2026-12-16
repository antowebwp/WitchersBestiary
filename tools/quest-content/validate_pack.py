"""Validate a Quest Pack source folder without Minecraft or Gradle."""
import argparse
from pathlib import Path

from pack import load


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--input", type=Path, required=True)
    args = parser.parse_args()
    try:
        pack, (quests, npcs, structures) = load(args.input)
    except (OSError, ValueError, KeyError, TypeError, AttributeError, IndexError, RecursionError) as error:
        parser.exit(1, f"ERROR: {error}\n")
    for warning in pack.warnings:
        print(f"WARNING: {warning}")
    print(f"OK {pack.description}: {quests} quest(s), {npcs} NPC(s), {structures} structure file(s).")
    if pack.client:
        print("WARNING: lang/ requires a separate client resource pack. In-game fallbacks are sent by the server.")


if __name__ == "__main__":
    main()
