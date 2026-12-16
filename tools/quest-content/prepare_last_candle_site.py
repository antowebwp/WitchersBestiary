"""Build the private QP-01 variant from the verified QP-00 native cottage, without changing the input."""
import argparse
import hashlib
import json
from pathlib import Path
from zipfile import ZipFile

import nbtlib as nbt

BASE_BLOCKS = 3237
SIZE = (26, 25, 24)
AIR = {"minecraft:air", "minecraft:cave_air", "minecraft:void_air"}
POINTS = {
    "p_quest_start": (18, 3, 11), "p_velimir_idle": (15, 3, 15),
    "p_worktable": (14, 3, 14), "p_family_wall": (10, 4, 14), "p_cup_shelf": (15, 4, 12),
    "p_bedroom_door": (14, 3, 9), "p_bedroom_threshold": (14, 3, 10),
    "p_bedroom_window": (15, 4, 7), "p_bedroom_chest": (11, 3, 7),
    "p_apple_tree": (5, 1, 19), "p_epilog_table": (13, 3, 14), "p_exit_safe": (21, 1, 11),
    "note": (15, 3, 8), "letter": (11, 3, 8), "draft": (13, 3, 15)
}


def state(name, **properties):
    row = nbt.Compound({"Name": nbt.String("minecraft:" + name)})
    if properties:
        row["Properties"] = nbt.Compound({key: nbt.String(value) for key, value in properties.items()})
    return row


def build(source):
    document = nbt.load(source)
    if int(document["DataVersion"]) != 3955 or tuple(document["size"]) != SIZE or document.get("entities"):
        raise ValueError("Use the verified QP-00 native Medieval Cozy Cottage")
    palette = list(document["palette"])
    blocks = {tuple(map(int, row["pos"])):row for row in document["blocks"]
              if str(palette[int(row["state"])]["Name"]) not in AIR}
    if len(blocks) != BASE_BLOCKS:
        raise ValueError("Incorrect QP-00 cottage block count")

    def name(pos):
        return str(palette[int(blocks[pos]["state"])]["Name"]) if pos in blocks else "minecraft:air"

    patches = {}
    def add(pos, material, *, expected=("minecraft:air",), **properties):
        if not all(0 <= coordinate < limit for coordinate, limit in zip(pos, SIZE)):
            raise ValueError(f"Outside cottage selection {pos}")
        if name(pos) not in expected:
            raise ValueError(f"Unexpected {name(pos)} at {pos}; expected {expected}")
        row = state(material, **properties)
        if row not in palette:
            palette.append(row)
        blocks[pos] = nbt.Compound({"pos":nbt.List[nbt.Int](pos),"state":nbt.Int(palette.index(row))})
        patches[pos] = name(pos)

    vegetation=("minecraft:air","minecraft:short_grass","minecraft:poppy","minecraft:dandelion",
                "minecraft:azure_bluet","minecraft:oxeye_daisy")
    for step in ((19,1,11),(18,2,11)):
        if name(step) != "minecraft:stone_brick_stairs":
            raise ValueError("Original porch stairs missing")
    # The original door at x14/z9 separates the two ground-floor rooms.
    if name(POINTS["p_bedroom_door"]) != "minecraft:dark_oak_door":
        raise ValueError("Ground-floor bedroom door missing")
    for x,part in ((12,"foot"),(13,"head")):
        add((x,3,7),"gray_bed",facing="east",part=part,occupied="false")
    add((15,3,7),"spruce_planks")
    add(POINTS["p_bedroom_window"],"white_candle",candles="1",lit="true",waterlogged="false")
    add(POINTS["note"],"spruce_trapdoor",facing="south",half="bottom",open="false",powered="false",waterlogged="false")
    add(POINTS["p_bedroom_chest"],"barrel",facing="south",open="false")
    add(POINTS["letter"],"barrel",facing="east",open="false")
    add(POINTS["p_worktable"],"lectern",facing="south",has_book="false",powered="false")
    add(POINTS["p_epilog_table"],"lectern",facing="south",has_book="false",powered="false")
    add(POINTS["draft"],"chiseled_bookshelf",facing="east",**{f"slot_{i}_occupied":"false" for i in range(6)})
    add(POINTS["p_family_wall"],"blue_wall_banner",facing="east")
    add((15,3,12),"spruce_planks")
    add(POINTS["p_cup_shelf"],"flower_pot")
    # Two pale candles and an empty space on the original southern mantel.
    for x in (13,14):
        add((x,3,16),"spruce_planks")
        add((x,4,16),"white_candle",candles="1",lit="true",waterlogged="false")
    for y in range(1,6):
        add((3,y,19),"oak_log",expected=vegetation,axis="y")
    for y,radius in ((4,2),(5,2),(6,1),(7,0)):
        for x in range(3-radius,4+radius):
            for z in range(19-radius,20+radius):
                if (x,z)==(3,19) and y<6: continue
                if radius>1 and abs(x-3)==abs(z-19)==radius: continue
                add((x,y,z),"oak_leaves",expected=vegetation,distance="1",persistent="true",waterlogged="false")
    add(POINTS["p_apple_tree"],"mossy_stone_bricks",expected=vegetation)
    add((5,1,20),"mossy_cobblestone",expected=vegetation)
    add((5,2,19),"white_candle",candles="1",lit="false",waterlogged="false")
    for key in ("p_velimir_idle","p_exit_safe","p_bedroom_threshold"):
        x,y,z=POINTS[key]
        if name((x,y,z))!="minecraft:air" or name((x,y+1,z))!="minecraft:air" or name((x,y-1,z))=="minecraft:air":
            raise ValueError(f"Expected standing clearance at {key}")

    result=nbt.File({"DataVersion":nbt.Int(3955),"size":nbt.List[nbt.Int](SIZE),
        "palette":nbt.List[nbt.Compound](palette),"blocks":nbt.List[nbt.Compound]([blocks[pos] for pos in sorted(blocks)]),
        "entities":nbt.List[nbt.Compound]()})
    return result, patches


def functions(blocks):
    # Check every written cell. Air is never written by the sparse Vanilla template.
    cells = [tuple(map(int, block["pos"])) for block in blocks]
    air = "#last_candle_site:air"
    def rel(pos):
        return " ".join(f"~{value}" if value else "~" for value in pos)
    failures = {
        "dimension": "Choose a site in the Overworld.",
        "already_placed": "Velimir's house has already been installed in this world.",
        "actor_exists": "A candlekeeper is already present in this dimension.",
        "unloaded": "The site contains an unloaded chunk.",
        "obstructed": "The site contains existing blocks in the house footprint.",
        "placement": "Minecraft did not place the native template.",
        "actor_missing": "Minecraft placed the house, but did not create the candlekeeper.",
    }
    def abort(reason):
        return f"run return run function last_candle_site:failure/{reason}"

    check = [f"execute unless dimension minecraft:overworld {abort('dimension')}",
             f"execute if data storage last_candle_site:install {{placed:1b}} {abort('already_placed')}",
             f"execute if entity @e[type=witchersbestiary:story_npc,tag=wb_last_candle_velimir] {abort('actor_exists')}"]
    check.extend(f"execute unless loaded {rel((x,0,z))} {abort('unloaded')}"
                 for x in (0,8,16,25) for z in (0,8,16,23))
    check.extend(f"execute unless block {rel(pos)} {air} {abort('obstructed')}" for pos in cells)
    x, y, z = POINTS["p_velimir_idle"]
    actor = rel((x + .5, y, z + .5))
    target = "@e[type=witchersbestiary:story_npc,tag=wb_last_candle_velimir,distance=..2,limit=1]"
    install = [*check,
               "execute store success storage last_candle_site:install placed byte 1 run place template last_candle_site:velimir_cottage ~ ~ ~",
               f"execute unless data storage last_candle_site:install {{placed:1b}} {abort('placement')}",
               f"execute positioned {actor} rotated -150 0 run wbnpc spawn last_candle:velimir",
               f"execute positioned {actor} unless entity {target} {abort('actor_missing')}",
               f"execute positioned {actor} run data merge entity {target} {{NoAI:1b,Invulnerable:1b,PersistenceRequired:1b}}",
               "return 1"]
    scripts = {"check": "\n".join([*check, "return 1"])+"\n", "install": "\n".join(install)+"\n"}
    for reason, message in failures.items():
        scripts[f"failure/{reason}"] = f"tellraw @a[distance=..100] {json.dumps(message)}\nreturn fail\n"
    return scripts


def main():
    parser=argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--source",type=Path,required=True)
    parser.add_argument("--output",type=Path,required=True)
    parser.add_argument("--world-discovery",action="store_true",help="Build a QP-01.2 site for the native site installer.")
    parser.add_argument("--furnished", action="store_true", help="Add the QP-01.4 upper-floor furnishings to a new installation.")
    args=parser.parse_args()
    if args.furnished and not args.world_discovery:
        parser.error("--furnished requires --world-discovery")
    result, changes=build(args.source)
    if args.world_discovery:
        add_loot(result, changes)
    if args.furnished:
        furnish(result, changes)
    args.output.mkdir(parents=True,exist_ok=True)
    native=args.output/"velimir_cottage.nbt"
    result.save(native,gzipped=True)
    points=[dict(id=key, x=pos[0],y=pos[1],z=pos[2]) for key,pos in POINTS.items()]
    (args.output/"points.json").write_text(json.dumps(points,indent=2)+"\n",encoding="utf-8")
    manifest={"inputSha256":hashlib.sha256(args.source.read_bytes()).hexdigest(),"size":SIZE,
              "sourceBlocks":BASE_BLOCKS,"adaptedBlocks":len(result["blocks"]),
              "operatorPlacement":"EXISTING","changedPositions":[{"pos":pos,"block":block} for pos,block in changes.items()]}
    (args.output/"site-audit.json").write_text(json.dumps(manifest,indent=2)+"\n",encoding="utf-8")
    with ZipFile(args.output/"last-candle-private-site.zip","x") as pack:
        pack.writestr("pack.mcmeta",json.dumps({"pack":{"pack_format":48,"description":"Last Candle private cottage site"}}))
        pack.write(native,"data/last_candle_site/structure/velimir_cottage.nbt")
        scripts = world_discovery_scripts(pack, args.furnished) if args.world_discovery else functions(result["blocks"])
        for name, script in scripts.items():
            pack.writestr(f"data/last_candle_site/function/{name}.mcfunction", script)
        pack.writestr("data/last_candle_site/tags/block/air.json", json.dumps({"values":sorted(AIR)}))
    print(f"{len(result['blocks'])} blocks in {SIZE}, {len(changes)} edited cells")


def add_loot(document, changes):
    palette = document["palette"]
    for pos, table in (((12,3,16), "supplies"), ((16,3,15), "workshop")):
        if any(tuple(row["pos"]) == pos for row in document["blocks"]):
            raise ValueError(f"Loot container position is occupied: {pos}")
        palette.append(state("barrel", facing="up", open="false"))
        document["blocks"].append(nbt.Compound({
            "pos": nbt.List[nbt.Int](pos), "state": nbt.Int(len(palette) - 1),
            "nbt": nbt.Compound({"id": nbt.String("minecraft:barrel"),
                                 "LootTable": nbt.String("last_candle_site:" + table)})
        }))
        changes[pos] = "minecraft:barrel"


def furnish(document, changes):
    """Add furniture to verified air cells in the two upper rooms, with floor support."""
    palette = document["palette"]
    occupied = {tuple(row["pos"]): row for row in document["blocks"]}

    def add(pos, material, loot=None, **props):
        x, y, z = pos
        if not all(0 <= v < limit for v, limit in zip(pos, SIZE)) or y < 8:
            raise ValueError(f"Outside the upper rooms: {pos}")
        if pos in occupied or (x, y - 1, z) not in occupied:
            raise ValueError(f"Furniture requires empty space and support: {pos}")
        block = state(material, **props)
        if block not in palette:
            palette.append(block)
        row = nbt.Compound({"pos": nbt.List[nbt.Int](pos), "state": nbt.Int(palette.index(block))})
        if loot is not None:
            row["nbt"] = nbt.Compound({"id": nbt.String("minecraft:" + material),
                                       "LootTable": nbt.String("last_candle_site:" + loot)})
        occupied[pos] = row
        document["blocks"].append(row)
        changes[pos] = "minecraft:" + material

    add((10,8,16), "barrel", "upstairs_wax", facing="north", open="false")
    add((11,8,16), "spruce_planks")
    add((11,9,16), "white_candle", candles="3", lit="true", waterlogged="false")
    add((12,8,15), "lectern", facing="north", has_book="false", powered="false")
    add((15,8,16), "crafting_table")
    add((16,8,16), "barrel", "upstairs_tools", facing="north", open="false")
    add((16,8,15), "bookshelf")
    add((15,8,15), "spruce_planks")
    add((15,9,15), "yellow_candle", candles="2", lit="false", waterlogged="false")
    add((11,12,10), "chest", "attic_keepsake", facing="south", type="single", waterlogged="false")
    add((11,12,12), "cartography_table")
    add((12,12,12), "bookshelf")
    add((12,13,12), "brown_candle", candles="1", lit="false", waterlogged="false")
    add((15,12,10), "stripped_spruce_wood", axis="y")
    add((15,12,12), "brown_carpet")
    add((14,12,12), "brown_carpet")


def world_discovery_scripts(pack, furnished=False):
    namespace = "data/last_candle_site/"
    actor = dict(zip(("x", "y", "z"), POINTS["p_velimir_idle"]))
    site = {"quest": "last_candle:last_candle", "npc": "last_candle:velimir",
            "template": "last_candle_site:velimir_cottage", "actor": actor,
            "entrance": {"x": 25, "y": 0, "z": 11}, "facing": -150,
            "biomes": "minecraft:is_overworld", "legacyStorage": "last_candle_site:install"}
    if furnished:
        site["revision"] = 1
    pack.writestr(namespace + "witcher_quest_site/velimir_cottage.json", json.dumps(site))
    for name, items in {
        "supplies": [("bread", 5), ("apple", 5), ("charcoal", 3), ("paper", 3)],
        "workshop": [("string", 5), ("honeycomb", 4), ("white_candle", 4), ("paper", 3),
                     ("witchersbestiary:witcher_crown", 1)],
    }.items():
        entries = [{"type":"minecraft:item", "name": identifier if ":" in identifier else "minecraft:" + identifier,
                    "weight": weight, "functions": [{"function":"minecraft:set_count",
                        "count":{"type":"minecraft:uniform", "min":1, "max":2}}]} for identifier, weight in items]
        pool = {"rolls":{"type":"minecraft:uniform","min":1,"max":3},"entries":entries}
        pack.writestr(namespace + f"loot_table/{name}.json", json.dumps({"type":"minecraft:chest","pools":[pool]}))
    if furnished:
        for name, options in {
            "upstairs_wax": [("honeycomb", 6, 3), ("string", 5, 3), ("white_candle", 4, 2)],
            "upstairs_tools": [("paper", 5, 3), ("charcoal", 4, 2), ("bread", 2, 1)],
            "attic_keepsake": [("leather", 4, 2), ("paper", 4, 2), ("apple", 2, 1)],
        }.items():
            entries = [{"type": "minecraft:item", "name": "minecraft:" + item, "weight": weight,
                        "functions": [{"function": "minecraft:set_count",
                                       "count": {"type": "minecraft:uniform", "min": 1, "max": count}}]}
                       for item, weight, count in options]
            pools = [{"rolls": {"type": "minecraft:uniform", "min": 1, "max": 2}, "entries": entries}]
            if name == "attic_keepsake":
                pools.append({"rolls": 1, "entries": [
                    {"type": "minecraft:item", "name": "witchersbestiary:witcher_crown",
                     "functions": [{"function": "minecraft:set_count", "count": 2}]}
                ]})
            pack.writestr(namespace + f"loot_table/{name}.json", json.dumps({"type": "minecraft:chest", "pools": pools}))
    return {name: f"return run wbsite {name} last_candle_site:velimir_cottage\n"
            for name in ("check", "install")}


if __name__=="__main__":
    main()
