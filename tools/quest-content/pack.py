"""Read and validate a standalone authoring project."""
from dataclasses import dataclass
import json
from pathlib import Path
import re

from jsonschema import Draft202012Validator
from structure_io import MAX_BLOCKS, ROOT, check, ident, inside, native, nbt_file, template_bytes

MAX_JSON = 128 * 1024


@dataclass
class Pack:
    manifest: dict
    namespace: str
    data: dict
    client: dict
    warnings: list

    @property
    def description(self):
        return f"{self.manifest['name']} {self.manifest['version']}"


def unique_dict(pairs):
    result = {}
    for key, value in pairs:
        check(key not in result, f"Duplicate JSON key: {key}")
        result[key] = value
    return result


def read_json(path):
    check(path.stat().st_size <= MAX_JSON, f"JSON exceeds 128 KiB: {path}")
    return json.loads(path.read_text(encoding="utf-8-sig"), object_pairs_hook=unique_dict,
                      parse_constant=lambda value: check(False, f"Invalid number: {value}"))


def json_bytes(row):
    return (json.dumps(row, ensure_ascii=False, indent=2, allow_nan=False) + "\n").encode("utf-8")


def manifest(row):
    check(isinstance(row, dict) and set(row) - {"clientPack"} == {"id", "version", "name", "requires"},
          "manifest.json requires id, version, name and requires, with optional clientPack")
    namespace = ident(row["id"]).split(":")[0]
    check(namespace not in {"minecraft", "witchersbestiary"}, f"Reserved namespace: {namespace}")
    check(isinstance(row["version"], str) and len(row["version"]) <= 48
          and re.fullmatch(r"[0-9]+\.[0-9]+\.[0-9]+", row["version"]), "Expected numeric pack version x.y.z")
    check(isinstance(row["name"], str) and row["name"].strip() and len(row["name"]) <= 100, "Invalid pack name")
    check(row["requires"] == {"minecraft": "1.21.1", "witchersbestiary": "0.23.0"},
          "Dependencies must specify Minecraft 1.21.1 and Witcher's Bestiary 0.23.0")
    if "clientPack" in row:
        ident(row["clientPack"])
    return namespace


def entries(root, folder, suffix, limit):
    directory = root / folder
    check(not directory.exists() or directory.is_dir(), f"Expected directory: {directory}")
    paths = sorted(directory.rglob(f"*{suffix}"))
    check(len(paths) <= limit, f"{folder} has more than {limit} files")
    for path in paths:
        check(path.is_file() and path.resolve().is_relative_to(root.resolve()), f"Invalid content path {path}")
        name = path.relative_to(directory).with_suffix("").as_posix()
        ident(f"example:{name}")
        yield name, path


def schema_check(schema_name, document, path):
    schema = read_json(ROOT / "docs/quest-engine" / schema_name)
    errors = list(Draft202012Validator(schema).iter_errors(document))
    if errors:
        def specificity(error):
            return (len(error.absolute_path), not error.context)

        error = max((error for root_error in errors for error in nested_errors(root_error)), key=specificity)
        where = "/".join(map(str, error.absolute_path))
        raise ValueError(f"{path}: {where or 'root'}: {error.message}")


def nested_errors(error):
    yield error
    for child in error.context:
        yield from nested_errors(child)


def graph(quest):
    nodes = {node["id"]: node for node in quest["nodes"]}
    check(len(nodes) == len(quest["nodes"]), "Duplicate node ID")
    seen, visiting, endings = set(), set(), {}

    def visit(key):
        check(key in nodes, f"Unknown node: {key}")
        check(key not in visiting or quest.get("dialogueLoops", False), f"Cycle at node {key}")
        if key in seen:
            return
        visiting.add(key)
        seen.add(key)
        for choice in nodes[key]["choices"]:
            if "next" in choice:
                visit(choice["next"])
            else:
                ending = choice["ending"]
                check(endings.setdefault(ending["id"], ending) == ending, f"Conflicting ending {ending['id']}")
        for entry in nodes[key].get("dialogueEntries", []):
            target = nodes.get(entry["next"])
            check(target is not None and target.get("speaker") == entry["npc"], "Invalid dialogue entry")
            visit(entry["next"])
        visiting.remove(key)

    visit(quest["start"])
    check(seen == nodes.keys(), f"Unreachable nodes: {', '.join(sorted(nodes.keys() - seen))}")
    can_finish = set()
    while True:
        reachable = {node_id for node_id, node in nodes.items()
                     if any("ending" in choice or choice.get("next") in can_finish for choice in node["choices"])
                     or any(entry["next"] in can_finish for entry in node.get("dialogueEntries", []))}
        if reachable == can_finish:
            break
        can_finish = reachable
    check(can_finish == nodes.keys(), "Dialogue without a terminal route")
    prologue = quest.get("prologue")
    if prologue:
        pages = {page["id"]: page for page in prologue["pages"]}
        terminal = {"accept", "decline"}
        check(len(pages) == len(prologue["pages"]) and not terminal.intersection(pages), "Invalid prologue pages")
        for page in pages.values():
            ids = [reply["id"] for reply in page["replies"] if "id" in reply]
            check(len(ids) == len(set(ids)), "Duplicate prologue option ID")
        seen, todo = set(), [prologue["start"]]
        while todo:
            key = todo.pop()
            check(key in pages, "Unknown prologue page " + key)
            if key not in seen:
                seen.add(key)
                todo.extend(reply["next"] for reply in pages[key]["replies"] if reply["next"] not in terminal)
        choices = {reply["next"] for page in pages.values() for reply in page["replies"]}
        check(seen == pages.keys() and "accept" in choices, "Unreachable or unaccepting prologue")
        exits = set(terminal)
        while True:
            reachable = exits | {page_id for page_id, page in pages.items()
                                 if any(reply["next"] in exits for reply in page["replies"])}
            if reachable == exits:
                break
            exits = reachable
        check(seen.issubset(exits), "Prologue page without a terminal route")
    return nodes


def spec_geometry(loc, structures):
    definitions = [(loc["structure"], (0, 0, 0))] if "structure" in loc else [
        (row["structure"], tuple(row["offset"][key] for key in "xyz")) for row in loc["pieces"]]
    combined, extents = {}, []
    for identifier, offset in definitions:
        check(identifier in structures, f"Unknown structure {identifier}")
        template = structures[identifier]
        end = tuple(a + b for a, b in zip(offset, template.size))
        check(not any(all(a < d and c < b for a, b, c, d in zip(offset, end, lo, hi))
                      for lo, hi in extents), f"Overlapping piece at {offset}")
        extents.append((offset, end))
        check(len(combined) + len(template.blocks) <= MAX_BLOCKS, "Composite exceeds block budget")
        for pos, value in template.blocks.items():
            combined[tuple(a + b for a, b in zip(pos, offset))] = value
    size = tuple(max(end[i] for _, end in extents) for i in range(3))
    limit = (12, 16, 12) if loc.get("policy", "STRICT") == "STRICT" else (64, 32, 64)
    check(bool(combined) and all(a <= b for a, b in zip(size, limit)), f"{loc['id']} exceeds {limit} or is empty")
    span = max(size[0], size[2])
    count = len(combined)
    actual = ("MICRO" if span <= 7 and size[1] <= 8 and count <= 256
              else "SMALL" if span <= 12 and size[1] <= 16 and count <= 2304
              else "MEDIUM" if span <= 32 and size[1] <= 24 and count <= 8192 else "LARGE")
    check(loc.get("category", actual) == actual, f"Declared placement category differs from {actual}")
    return size, combined


def offers(npc, quest):
    if npc.get("quest") == quest["id"]:
        return True
    pool = npc.get("pool")
    director = quest.get("director", {})
    return bool(pool and director.get("enabled", False)
                and "STORY_NPC" in director.get("offerSources", ["STORY_NPC"])
                and npc["entity"] == quest["npc"]["entity"] and npc["tag"] == quest["npc"]["tag"]
                and (not pool.get("quests") or quest["id"] in pool["quests"])
                and (not pool.get("categories") or director.get("category", "story") in pool["categories"])
                and (not pool.get("themes") or set(pool["themes"]).intersection(director.get("themes", [])))
                and (not pool.get("namespaces") or quest["id"].split(":", 1)[0] in pool["namespaces"]))


def references(quest, npcs, structures):
    nodes = graph(quest)
    locations, geometry, points = {}, {}, {}
    rules = quest.get("placement", {})
    near = rules.get("nearMax", 300)
    check(near <= rules.get("primaryMax", max(near, 500)), "primaryMax must be at least nearMax")
    if rules.get("strategy") == "PREEXISTING_SITE":
        check(all(loc["mode"] == "EXISTING" for loc in quest.get("locations", [])),
              "PREEXISTING_SITE requires existing locations")
    for loc in quest.get("locations", []):
        location = loc["id"]
        check(location not in locations, f"Duplicate location {location}")
        local = {p["id"]: tuple(p[key] for key in "xyz") for p in loc["points"]}
        check(len(local) == len(loc["points"]), f"Duplicate point in {location}")
        if loc["mode"] == "GENERATED":
            distance = loc.get("distance", {"min": 200, "max": 800})
            check(loc["from"] in locations and distance["min"] <= distance["max"],
                  f"Invalid parent or distance in {location}")
            options = [loc] + loc.get("variants", [])
            geometry[location] = []
            option_ids = set()
            for option in options:
                if option is not loc:
                    check(option["id"] not in option_ids, f"Duplicate placement variant {option['id']}")
                    option_ids.add(option["id"])
                markers = {p["id"]: tuple(p[key] for key in "xyz") for p in option.get("points", loc["points"])}
                check(len(markers) == len(option.get("points", loc["points"])) and markers.keys() == local.keys(),
                      f"Invalid points for variant {option['id']}")
                distances = option.get("distance", distance)
                check(distances["min"] <= distances["max"], f"Invalid distance in {option['id']}")
                if "position" in option:
                    continue
                size, blocks = spec_geometry(option, structures)
                for point, pos in markers.items():
                    check(inside(size, pos), f"Point outside footprint: {location}/{point}")
                geometry[location].append((size, blocks, markers))
        else:
            check(not locations or "position" in loc, f"Only the first location can use the quest giver")
        locations[location], points[location] = loc, local
    check(sum(len(blocks) for variants in geometry.values() for _, blocks, _ in variants) <= MAX_BLOCKS, "Quest exceeds installation block budget")

    def linked_actor(npc_id):
        check(npc_id in npcs and offers(npcs[npc_id], quest), f"Unknown NPC {npc_id}")

    village = quest.get("village")
    village_points = {point["id"]: point for point in village.get("points", [])} if village else {}
    if village:
        check(quest["type"] == "PERSONAL" and quest["access"]["mode"] == "EXCLUSIVE"
              and quest["npc"]["entity"] == "minecraft:villager" and not locations
              and "location" not in quest and "director" not in quest, "Invalid village quest access or placement")
        check(len(village_points) == len(village.get("points", [])), "Duplicate village point")
        actors = {role["npc"] for role in village["roles"]}
        check(nodes[quest["start"]].get("speaker") == village["roles"][0]["npc"], "First village role must speak at the start")
        for actor in actors:
            linked_actor(actor)
            check(npcs[actor]["entity"] == "minecraft:villager", "Village roles must be villagers")
        for point in village_points.values():
            check(not point.get("combat") or point["x"] ** 2 + point["z"] ** 2 >= 24 ** 2,
                  f"Village point is too close: {point['id']}")

    def site(row, encounter=False):
        if "villagePoint" in row:
            point = village_points.get(row["villagePoint"])
            check(point is not None, f"Unknown village point {row['villagePoint']}")
            check(not encounter or point.get("combat"), "Village combat requires a surveyed combat point")
            return
        if "location" not in row:
            if "anchor" in row:
                check("location" in quest and row["anchor"] == quest["id"], "Invalid legacy scene anchor")
            return
        loc, point = row["location"], row["point"]
        check(loc in points and point in points[loc], f"Unknown point {loc}/{point}")
        for size, blocks, markers in geometry.get(loc, []):
            pos = markers[point]
            if "block" in row:
                check(blocks.get(pos, (None,))[0] == row["block"], f"Wrong block at {loc}/{point}")
            if encounter:
                x, y, z = pos
                check(y + 1 < size[1] and pos not in blocks and (x, y + 1, z) not in blocks
                      and (y == 0 or (x, y - 1, z) in blocks), f"Insufficient standing room at {loc}/{point}")

    if quest["npc"]["entity"] == "witchersbestiary:story_npc":
        check(any(offers(npc, quest) and npc["tag"] == quest["npc"]["tag"]
                  and npc["entity"] == quest["npc"]["entity"] for npc in npcs.values()),
              f"No story quest giver for {quest['id']}")
    for actor in quest.get("location", {}).get("npcs", []):
        linked_actor(actor["profile"])
        check(npcs[actor["profile"]]["entity"] == "witchersbestiary:story_npc", f"NPC cannot spawn: {actor['profile']}")
    for node in nodes.values():
        item_rows = node.get("items", [])
        choices = node["choices"]
        mutations = [choice for choice in choices if choice.get("transferItems") or choice.get("grantItems")]
        check(not (item_rows or mutations) or quest["type"] == "PERSONAL",
              f"Item objectives and inventory changes require PERSONAL at {node['id']}")
        check(not node.get("autoAdvance") or not (item_rows or mutations),
              f"Item objectives and inventory changes require a dialogue reply at {node['id']}")
        for choice in choices:
            check(item_rows or not ("itemStatus" in choice or choice.get("transferItems")),
                  f"itemStatus and transferItems require node items at {node['id']}")
            check(not choice.get("transferItems") or choice.get("itemStatus", "COMPLETE") == "COMPLETE",
                  f"transferItems requires the complete set at {node['id']}")
        objectives = node.get("objectives", [])
        if "speaker" in node:
            linked_actor(node["speaker"])
            check(not village or node["speaker"] in actors, "Unknown village speaker")
        for field in ("speakerSite", "navigation"):
            if field in node:
                site(node[field]["site"])
        required = sum(not objective.get("optional", False) for objective in objectives)
        check(node.get("minimumObjectives", required) <= required, "minimumObjectives exceeds required objectives")
        if node.get("autoAdvance"):
            choices = node["choices"]
            check(bool((locations or village) and (required or node.get("onEnter"))) and len(choices) == 1 and "next" in choices[0]
                  and not choices[0].get("conditions")
                  and node.get("decision", {}).get("mode") != "VOTE" and "speakerSite" not in node,
                  f"Invalid autoAdvance at {node['id']}")
        spawns = node.get("onEnter", [])
        tags = {}
        for spawn in spawns:
            if spawn["type"] == "combat":
                check(quest["access"]["mode"] == "EXCLUSIVE", "Combat groups require an exclusive scene lock")
                check(spawn["count"] == len(spawn["points"]), "Combat count must match the number of points")
                spawns_at = [(f"{spawn['id']}_{i}", point["site"]) for i, point in enumerate(spawn["points"], 1)]
            else:
                spawns_at = [(spawn["tag"], spawn["site"])]
            for tag, at in spawns_at:
                check(tag not in tags, f"Duplicate enemy tag in {node['id']}")
                tags[tag] = spawn["entity"]
                site(at, True)
        check(len(tags) <= 12, "At most twelve encounter participants per node")
        for objective in objectives:
            if "site" in objective:
                site(objective["site"])
            if "targetTag" in objective:
                check(tags.get(objective["targetTag"]) == objective["entity"],
                      f"Unknown or mismatched enemy {objective['targetTag']}")
            if objective["type"] == "talk_to_npc":
                linked_actor(objective["target"])
        ordered = sorted(obj["order"] for obj in objectives if "order" in obj)
        check(ordered == list(range(1, len(ordered) + 1)), f"Clue order must be contiguous in {node['id']}")


def walk_objects(value):
    if isinstance(value, dict):
        yield value
        for child in value.values():
            yield from walk_objects(child)
    elif isinstance(value, list):
        for child in value:
            yield from walk_objects(child)


def authoring_warnings(pack, quests, npcs, translations):
    translation_keys = {
        row["key"] for row in walk_objects([*quests.values(), *npcs.values()])
        if isinstance(row.get("key"), str) and isinstance(row.get("fallback"), str)
        and not row["key"].startswith(("item.minecraft.", "block.minecraft."))
    }
    for locale in ("en_us", "ru_ru"):
        missing = sorted(translation_keys - translations.get(locale, {}).keys())
        if missing:
            sample = ", ".join(missing[:5])
            pack.warnings.append(f"{locale}: {len(missing)} translation keys absent from the pack ({sample}); fallbacks apply")
    for quest in quests.values():
        rows = list(walk_objects(quest))
        written = {row["key"] for row in rows if row.get("type") == "set_flag"}
        written.update(row["remember"] for row in rows if isinstance(row.get("remember"), str))
        for row in rows:
            if row.get("type") in ("flag_equals", "flag_not_equals") and row["key"] not in written:
                message = f"{quest['id']}: flag {row['key']} has no writer in this definition"
                if message not in pack.warnings:
                    pack.warnings.append(message)
        for node in quest["nodes"]:
            choices = node["choices"]
            if all(choice.get("transferItems") or choice.get("itemStatus") == "COMPLETE" for choice in choices):
                pack.warnings.append(f"{quest['id']}/{node['id']}: every reply needs the full item set; verify lost items can be recovered")


def load(root):
    info = read_json(root / "manifest.json")
    namespace = manifest(info)
    prefix = f"data/{namespace}/witcher_quest_pack/"
    pack = Pack(info, namespace, {prefix + "manifest.json": json_bytes(info)}, {}, [])
    readme = root / "README.md"
    if readme.is_file():
        check(readme.stat().st_size <= MAX_JSON, "README.md exceeds 128 KiB")
        pack.data["README.md"] = readme.read_bytes()
    elif readme.exists():
        raise ValueError("Expected file README.md")
    indexed = []
    for directory, schema in (("quests", "quest-schema.json"), ("npcs", "npc-schema.json")):
        rows = {}
        for name, path in entries(root, directory, ".json", 64):
            row = read_json(path)
            schema_check(schema, row, path)
            identifier = ident(row["id"])
            check(identifier.startswith(namespace + ":") and identifier not in rows, f"Duplicate or foreign ID {identifier}")
            rows[identifier] = row
            pack.data[f"{prefix}{directory}/{name}.json"] = json_bytes(row)
        indexed.append(rows)
    quests, npcs = indexed
    check(bool(quests), "Pack needs at least one quest")
    for npc in npcs.values():
        if "quest" in npc:
            check(npc["quest"] in quests, f"Unknown NPC quest: {npc['quest']}")
        if "pool" in npc:
            for identifier in npc["pool"].get("quests", []):
                check(identifier in quests and offers(npc, quests[identifier]),
                      f"Pool {npc['id']} cannot offer {identifier}")
            check(any(offers(npc, quest) for quest in quests.values()), f"Empty quest pool {npc['id']}")

    structures = {}
    for name, path in entries(root, "structures", ".nbt", 256):
        template = native(nbt_file(path))
        check(len(template.blocks) <= MAX_BLOCKS, f"Too many placed blocks in {name}")
        structures[f"{namespace}:{name}"] = template
        pack.data[f"data/{namespace}/structure/{name}.nbt"] = template_bytes(template)
    for quest in quests.values():
        for requirement in quest.get("director", {}).get("requires", []):
            identifier = requirement["quest"]
            check(identifier != quest["id"], f"Self-referencing prerequisite: {identifier}")
            if identifier.startswith(namespace + ":"):
                check(identifier in quests, f"Unknown prerequisite: {identifier}")
        try:
            references(quest, npcs, structures)
        except ValueError as error:
            raise ValueError(f"{quest['id']}: {error}") from error

    translations = {}
    for name, path in entries(root, "lang", ".json", 32):
        check(re.fullmatch(r"[a-z]{2,3}_[a-z0-9]{2,8}", name), f"Invalid language name: {name}")
        row = read_json(path)
        check(isinstance(row, dict) and all(isinstance(v, str) for v in row.values()), f"Invalid translations: {path}")
        translations[name] = row
        pack.client[f"assets/{namespace}/lang/{name}.json"] = json_bytes(row)
    authoring_warnings(pack, quests, npcs, translations)
    return pack, (len(quests), len(npcs), len(structures))
