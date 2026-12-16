"""Fast binary and authoring regressions with miniature original fixtures."""
import argparse
import json
from pathlib import Path
import shutil
import subprocess
import sys
import tempfile
import unittest
from zipfile import ZipFile

import nbtlib as nbt

from convert_structure import convert_project
from pack import load
from structure_io import convert, state_snbt, template_bytes


def vector(values):
    return nbt.Compound({axis: nbt.Int(value) for axis, value in zip("xyz", values)})


def palette_row(name):
    return nbt.Compound({"Name": nbt.String(name)})


class Pipeline(unittest.TestCase):
    def setUp(self):
        temp = tempfile.TemporaryDirectory()
        self.addCleanup(temp.cleanup)
        self.folder = Path(temp.name)

    def write(self, filename, content):
        path = self.folder / filename
        content.save(path, gzipped=True)
        return path

    def test_director_pack_and_invalid_pool(self):
        source = Path(__file__).resolve().parents[2] / "examples/quest-packs/director-stories"
        root = self.folder / "director"
        shutil.copytree(source, root)
        pack, sizes = load(root)
        self.assertEqual(sizes, (5, 1, 1))
        profile = root / "npcs/keeper.json"
        npc = json.loads(profile.read_text(encoding="utf-8"))
        npc["pool"]["quests"] = ["director_stories:missing"]
        profile.write_text(json.dumps(npc), encoding="utf-8")
        with self.assertRaisesRegex(ValueError, "cannot offer"):
            load(root)
        npc["pool"].pop("quests")
        profile.write_text(json.dumps(npc), encoding="utf-8")
        quest = root / "quests/river_oath.json"
        row = json.loads(quest.read_text(encoding="utf-8"))
        row["director"]["repeat"]["mode"] = "REPEATABLE"
        quest.write_text(json.dumps(row), encoding="utf-8")
        with self.assertRaises(ValueError):
            load(root)

    def test_sponge_versions_preserve_order_states_and_split(self):
        stair = "minecraft:oak_stairs[facing=east,half=top,shape=straight,waterlogged=false]"
        width, height, depth = 20, 3, 18
        idx = (1 * depth + 17) * width + 19
        data = [0] * (width * height * depth)
        data[0], data[idx] = 1, 1
        compounds = nbt.Compound({"Palette": nbt.Compound({"minecraft:air": nbt.Int(0), stair: nbt.Int(1)})})
        for version in (2, 3):
            region = {"Version": nbt.Int(version), "DataVersion": nbt.Int(3955), "Width": nbt.Short(width),
                      "Height": nbt.Short(height), "Length": nbt.Short(depth)}
            if version == 3:
                region["Blocks"] = nbt.Compound({**compounds, "Data": nbt.ByteArray(data)})
                file = nbt.File({"Schematic": nbt.Compound(region)})
            else:
                file = nbt.File({**region, **compounds, "BlockData": nbt.ByteArray(data)}, root_name="Schematic")
            source = self.write(f"in-{version}.schem", file)
            converted = convert(source)
            self.assertEqual(converted.size, (width, height, depth))
            self.assertEqual(converted.blocks[(19, 1, 17)], state_snbt(stair))
            if version == 3:
                output = self.folder / "out"
                marker = self.folder / "markers.json"
                marker.write_text('{"points":[{"id":"door","x":19,"y":1,"z":17}]}', encoding="utf-8")
                convert_project(argparse.Namespace(input=source, output=output, namespace="fixture", name="hall",
                                                  split=16, points=marker, strip_data=False, palette=None))
                report = json.loads((output / "structure-manifest.json").read_text())["locationFields"]
                self.assertEqual(len(report["pieces"]), 4)
                self.assertEqual(report["points"][0]["x"], 19)
                part = convert(output / "structures/hall/part_16_16.nbt")
                self.assertEqual(part.blocks[(3, 1, 1)], state_snbt(stair))

    def test_litematica_region_coordinates_and_word_boundary(self):
        blocks = ["air", "spruce_planks", "cobblestone", "white_wool", "bricks"]
        words = [0, 0, 0]
        for index, value in {0: 1, 21: 4, 31: 3}.items():
            word, bit = divmod(index * 3, 64)
            words[word] |= (value << bit) & ((1 << 64) - 1)
            if bit + 3 > 64:
                words[word + 1] |= value >> (64 - bit)
        region = nbt.Compound({"Position": vector((7, 0, 5)), "Size": vector((-16, 2, 1)),
                               "BlockStatePalette": nbt.List[nbt.Compound]([palette_row("minecraft:" + key) for key in blocks]),
                               "BlockStates": nbt.LongArray(words[:2])})
        second = nbt.Compound({"Position": vector((8, 0, 5)), "Size": vector((1, 1, 1)),
                               "BlockStatePalette": nbt.List[nbt.Compound]([palette_row("minecraft:stone")]),
                               "BlockStates": nbt.LongArray([0])})
        file = nbt.File({"Version": nbt.Int(6), "MinecraftDataVersion": nbt.Int(3955),
                         "Regions": nbt.Compound({"first": region, "extension": second})})
        result = convert(self.write("regions.litematic", file))
        self.assertEqual(result.size, (17, 2, 1))
        self.assertEqual(result.blocks[(5, 1, 0)][0], "minecraft:bricks")
        self.assertEqual(result.blocks[(16, 0, 0)][0], "minecraft:stone")
        self.assertEqual(result.blocks[(15, 1, 0)][0], "minecraft:white_wool")

    def test_unsafe_blocks_and_entity_data_require_explicit_policy(self):
        with self.assertRaisesRegex(ValueError, "Unknown or unsupported block: anothermod:custom_stone"):
            state_snbt("anothermod:custom_stone")
        with self.assertRaisesRegex(ValueError, "Unknown block state"):
            state_snbt("minecraft:oak_stairs[facing=sideways]")
        with self.assertRaisesRegex(ValueError, "Wet block"):
            state_snbt("minecraft:oak_stairs[waterlogged=true]")
        row = nbt.Compound({"pos": nbt.List[nbt.Int]([0, 0, 0]), "state": nbt.Int(0),
                            "nbt": nbt.Compound({"front_text": nbt.String("untrusted")})})
        file = nbt.File({"DataVersion": nbt.Int(3955), "size": nbt.List[nbt.Int]([1, 1, 1]),
                         "palette": nbt.List[nbt.Compound]([palette_row("minecraft:oak_sign")]),
                         "blocks": nbt.List[nbt.Compound]([row])})
        path = self.write("sign.nbt", file)
        with self.assertRaisesRegex(ValueError, "entities or block entity"):
            convert(path)
        cleaned = convert(path, strip=True)
        self.assertEqual(cleaned.stripped, 1)
        output = self.folder / "clean.nbt"
        output.write_bytes(template_bytes(cleaned))
        self.assertEqual(convert(output).blocks, cleaned.blocks)

    def test_variants_keep_marker_ids_and_policy(self):
        from pack import references
        from structure_io import Template
        marker = {"id":"blood","x":0,"y":0,"z":0}
        location = {"id":"camp","mode":"GENERATED","from":"start","points":[marker],
                    "structure":"test:camp","variants":[{"id":"fallback","structure":"test:camp","category":"MICRO"}]}
        quest = {"id":"test:walk","npc":{"entity":"minecraft:villager","tag":"test"},"start":"first",
                 "locations":[{"id":"start","mode":"EXISTING","points":[marker]}, location],
                 "placement":{"strategy":"PREPARE_NEAR_NPC"},
                 "nodes":[{"id":"first","choices":[{"ending":{"id":"done"}}]}]}
        resources = {"test:camp": Template((1,1,1), {(0,0,0):("minecraft:stone",())})}
        references(quest, {}, resources)
        location["variants"][0]["points"] = [{**marker, "id":"missing"}]
        with self.assertRaisesRegex(ValueError, "Invalid points for variant"):
            references(quest, {}, resources)

    def test_pack_zip_layout_and_graph_errors(self):
        sample = Path(__file__).resolve().parents[2] / "examples/quest-packs/forest-mystery"
        copied = self.folder / "source"
        shutil.copytree(sample, copied)
        _, stats = load(copied)
        self.assertEqual(stats, (1, 1, 4))
        cli = Path(__file__).with_name("build_pack.py")
        output = self.folder / "pack.zip"
        client = self.folder / "lang.zip"
        command = [sys.executable, str(cli), "--input", str(copied), "--output", str(output)]
        subprocess.run([*command, "--client-output", str(client)], check=True, capture_output=True)
        with ZipFile(output) as archive:
            self.assertIn("data/forest_mystery/witcher_quest_pack/manifest.json", archive.namelist())
            self.assertIn("data/forest_mystery/structure/hall/part_16_0.nbt", archive.namelist())
            self.assertTrue(all(not key.startswith("assets/") for key in archive.namelist()))
        with ZipFile(client) as archive:
            self.assertIn("assets/forest_mystery/lang/ru_ru.json", archive.namelist())

        path = copied / "quests/forest_mystery.json"
        quest = json.loads(path.read_text(encoding="utf-8"))
        quest["nodes"][0]["choices"][0]["next"] = "trace"
        path.write_text(json.dumps(quest), encoding="utf-8")
        failure = self.folder / "invalid.zip"
        result = subprocess.run([*command[:-1], str(failure)], capture_output=True, text=True)
        self.assertNotEqual(result.returncode, 0)
        self.assertIn("Cycle at node trace", result.stderr)
        self.assertFalse(failure.exists())


if __name__ == "__main__":
    unittest.main()
