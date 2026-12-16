"""Assemble the portable Witcher's Bestiary authoring SDK from repository sources."""
import argparse
import json
import re
from pathlib import Path

from build_pack import write_zip
from pack import json_bytes, read_json, walk_objects
from structure_io import ROOT

DOCS = (
    "QUEST_ENGINE_CURRENT_STATE.md", "QUEST_CAPABILITIES_MATRIX.md", "JSON_QUEST_AUTHORING_GUIDE.md",
    "AI_QUEST_AUTHORING_PROMPT.md", "INSTALLATION.md", "KNOWN_ISSUES.md", "QE-11_ITEM_OBJECTIVES.md",
    "QUEST_PACK_FORMAT.md", "QUEST_PACK_INSTALLATION.md", "QUEST_COMBAT_AUTHORING.md",
    "COOPERATIVE_QUESTS.md", "NPC_AUTHORING.md", "QUEST_LOCATIONS.md", "MULTI_LOCATION_QUESTS.md",
    "VILLAGE_QUEST_AUTHORING.md", "ADAPTIVE_QUEST_PLACEMENT.md", "STRUCTURE_CONVERTER.md",
    "AUTOMATIC_QUEST_SITES.md", "QUEST_DIRECTOR_JSON.md", "QUEST_DIRECTOR_AUTHOR_GUIDE.md",
    "QUEST_AUTHORING.md", "QUEST_CONTENT_PIPELINE.md",
    "quest-schema.json", "npc-schema.json",
)

TEMPLATES = (
    ("01-village-errand", "item-objectives-demo", "Find an adult resident in a loaded settlement and select the supplies topic."),
    ("02-courier", "sdk-courier", "Find a settlement with two adults. Accept at the sender, take the paper, and confirm delivery at the recipient."),
    ("03-evidence-and-documents", "sdk-investigation", "Find an adult resident in a settlement with two safe points near the edge. Use Witcher Senses on the trace and interact with the note."),
    ("04-branching-investigation", "price-of-silence", "Use a separate world with an adult settlement and three available residents. This SDK copy has a distinct namespace from the bundled story."),
    ("05-monster-hunt", "broken-fish-trap", "Find a settlement with two adults and suitable ground outside it. Follow the fisherman and net mender, then defeat the bound drowner."),
    ("06-cooperative", "sdk-cooperative", "Spawn the captain with /wbnpc spawn sdk_cooperative:captain. Create a party with /wbparty create, invite a player, and vote together."),
    ("07-prepared-structure", "forest-mystery", "Spawn /wbnpc spawn forest_mystery:caretaker. Follow the operator approval example in docs/quest-engine/QUEST_PACK_INSTALLATION.md."),
)

HUNT_RU = {
    "The Broken Fish Trap": "Сломанная верша",
    "Something followed the river cart home.": "За телегой с реки увязалось нечто.",
    "Old fish trap": "Старая верша",
    "Discarded rope": "Брошенная верёвка",
    "Speak to the net mender before you go.": "Перед уходом поговорите с мастером по сетям.",
    "I will.": "Хорошо.",
    "There is one drowner beyond the ditch. Check the rope when it is dead.": "За канавой утопец. После боя осмотрите верёвку.",
    "I will check.": "Проверю.",
    "Defeat the drowner at the trap.": "Одолейте утопца у верши.",
    "Inspect the rope.": "Осмотреть верёвку.",
    "A snapped length of rope. Now I know where the rest of the trap went.": "Оборванная верёвка. Теперь понятно, куда делась остальная верша.",
    "Inspect the rope": "Осмотреть верёвку",
    "Take your rope.": "Вот ваша верёвка.",
    "I can mend it.": "Я смогу её починить.",
    "The trap can be repaired.": "Вершу можно починить.",
    "Fisher": "Рыбак",
    "Net mender": "Мастер по сетям",
}


def template(output, folder, source, instructions):
    root = ROOT / "examples/quest-packs" / source
    prefix = f"templates/{folder}/"
    english, russian = {}, {}
    for path in sorted(root.rglob("*")):
        if not path.is_file() or path.suffix not in (".json", ".nbt"):
            continue
        name = path.relative_to(root).as_posix()
        if path.suffix == ".nbt":
            output[prefix + name] = path.read_bytes()
            continue
        data = read_json(path)
        if source == "price-of-silence":
            data = json.loads(json_bytes(data).decode().replace("price_of_silence", "sdk_investigation_paths"))
        if source == "broken-fish-trap" and name != "manifest.json":
            for row in list(walk_objects(data)):
                for field, value in list(row.items()):
                    if isinstance(value, str) and value in HUNT_RU:
                        key = f"quest.broken_fish_trap.template.{len(english)}"
                        english[key], russian[key] = value, HUNT_RU[value]
                        row[field] = {"key": key, "fallback": value}
        if name.startswith(("quests/", "npcs/")):
            for row in walk_objects(data):
                if isinstance(row.get("key"), str) and isinstance(row.get("fallback"), str):
                    english.setdefault(row["key"], row["fallback"])
        if name == "lang/en_us.json":
            english.update(data)
        elif name == "lang/ru_ru.json":
            russian.update(data)
        else:
            output[prefix + name] = json_bytes(data)
    for locale, rows in (("en_us", english), ("ru_ru", russian)):
        output[prefix + f"lang/{locale}.json"] = json_bytes(rows)
    output[prefix + "README.md"] = f"""# {folder}

Technical authoring template for a separate test world.

{instructions}

From the SDK root:

    validate.cmd templates/{folder}
    build.cmd templates/{folder} output/{folder}.zip output/{folder}-lang.zip

Install the first ZIP in the world's datapacks directory and restart it. Enable the
second ZIP from the client's Resource Packs menu. See docs/quest-engine/INSTALLATION.md.
""".encode()


def include_doc_references(files):
    pending = [name for name in files if name.endswith(".md")]
    roots = ("docs/quest-engine/", "examples/quest-packs/", "src/main/resources/witchersbestiary/quests/")
    while pending:
        name = pending.pop()
        source = files[name].decode("utf-8")
        for label, link in re.findall(r"\[([^\]]+)\]\(([^)#]+)", source):
            if "://" in link or link.startswith(("mailto:", "#")):
                continue
            path = (ROOT / name).parent / link
            target = path.resolve()
            if not target.is_relative_to(ROOT):
                continue
            relative = target.relative_to(ROOT).as_posix()
            if relative in files:
                continue
            if relative.startswith(roots) and target.is_file() and target.suffix in (".md", ".json", ".nbt"):
                files[relative] = target.read_bytes()
                if target.suffix == ".md":
                    pending.append(relative)
            elif relative.startswith("examples/quest-packs/") and target.is_dir():
                for child in target.rglob("*"):
                    if child.is_file() and child.suffix in (".md", ".json", ".nbt"):
                        child_name = child.relative_to(ROOT).as_posix()
                        if child_name not in files:
                            files[child_name] = child.read_bytes()
                            if child.suffix == ".md":
                                pending.append(child_name)
            else:
                source = re.sub(r"\[" + re.escape(label) + r"\]\(" + re.escape(link) + r"[^)]*\)", label, source)
        files[name] = source.encode()


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--output", type=Path, required=True)
    args = parser.parse_args()
    files = [f"docs/quest-engine/{file}" for file in DOCS]
    files += [
        f"tools/quest-content/{file}" for file in (
            "pack.py", "structure_io.py", "build_pack.py", "validate_pack.py", "convert_structure.py", "requirements.txt"
        )
    ]
    files += [
        "src/main/resources/witchersbestiary/quest-structure-materials.json",
        "src/main/resources/assets/witchersbestiary/quest_schema/quest-site-schema.json",
    ]
    result = {file: (ROOT / file).read_bytes() for file in files}
    include_doc_references(result)
    result["docs/quest-engine/quest-site-schema.json"] = result[
        "src/main/resources/assets/witchersbestiary/quest_schema/quest-site-schema.json"]
    result["README.md"] = result["docs/quest-engine/INSTALLATION.md"].replace(
        b"](JSON_QUEST_AUTHORING_GUIDE.md)", b"](docs/quest-engine/JSON_QUEST_AUTHORING_GUIDE.md)").replace(
        b"](AI_QUEST_AUTHORING_PROMPT.md)", b"](docs/quest-engine/AI_QUEST_AUTHORING_PROMPT.md)")
    result["validate.cmd"] = b"""@echo off
where py >nul 2>nul
if errorlevel 1 (
  python "%~dp0tools/quest-content/validate_pack.py" --input "%~1"
) else (
  py -3 "%~dp0tools/quest-content/validate_pack.py" --input "%~1"
)
exit /b %errorlevel%
""".replace(b"\n", b"\r\n")
    result["build.cmd"] = b"""@echo off
setlocal
set "PYTHON=py -3"
where py >nul 2>nul
if errorlevel 1 set "PYTHON=python"
if "%~3"=="" (
  %PYTHON% "%~dp0tools/quest-content/build_pack.py" --input "%~1" --output "%~2"
) else (
  %PYTHON% "%~dp0tools/quest-content/build_pack.py" --input "%~1" --output "%~2" --client-output "%~3"
)
exit /b %errorlevel%
""".replace(b"\n", b"\r\n")
    for folder, source, instructions in TEMPLATES:
        template(result, folder, source, instructions)
    write_zip(args.output, result)


if __name__ == "__main__":
    main()
