"""Exercise a standalone Quest Pack ZIP in an isolated Minecraft world."""
import json
import math

QUEST = "forest_mystery:forest_mystery"


def review(send, expect, camera, wait, step, root):
    def command(text):
        send("host", f"quest_command {text}")

    def log_has(phrase):
        return phrase in (root / "host.log").read_text(encoding="utf-8", errors="replace")

    def hud(state):
        return state["sense"].get("questHud", {})

    def goal(state, name):
        return hud(state).get("objective", {}).get("key") == f"quest.forest_mystery.{name}"

    def talk():
        camera("host", .5, -60, 2.25, 180, 8)
        send("host", "talk forest_mystery:caretaker")
        return expect("host", lambda s: s.get("speaker") == "Forest caretaker")

    def points():
        path = root / "scene-points.json"
        path.unlink(missing_ok=True)
        send("host", "scene_points")
        wait(path.exists)
        return json.loads(path.read_text(encoding="utf-8"))

    def sample(pos, expected):
        send("host", "sample_block %s %s %s" % tuple(pos))
        return expect("host", lambda s: s.get("sampleBlock") == expected)

    def aim(pos):
        x, y, z = pos
        camera("host", x + .5, y, z + 1.5, 180, math.degrees(math.atan2(1.12, 1)))

    assert log_has("Loaded quest pack forest_mystery:forest_mystery@1.0.0 from file/forest-mystery.zip")
    camera("guest", 234.5, -60, 25.5)
    camera("host", 234.5, -60, 25.5)
    sample((240, -61, 0), "minecraft:grass_block")
    command(f"execute positioned 240 -60 0 run wbquest location approve {QUEST} hall 1")
    wait(lambda: log_has("Approved " + QUEST + "/hall"))
    assert talk()["enabled"] == 1
    send("host", "select 0")
    first = expect("host", lambda s: goal(s, "clue"), seconds=40)
    assert hud(first)["navigation"]["distance"] in (225, 250), first
    assert not hud(send("guest"))
    scene = points()
    assert scene["installed"] and scene["hall"]["origin"] == [240, -60, 0]
    assert scene["hall"]["rotation"] == "CLOCKWISE_90" and scene["hall"]["blood"] == [235, -59, 6]
    send("host", "shot pack-hud")
    step("External ZIP loaded; four pieces accepted at 240 blocks with one rotated anchor.")

    aim(scene["hall"]["blood"])
    sample(scene["hall"]["blood"], "minecraft:red_wool")
    sample((240, -60, 8), "minecraft:oak_stairs")
    sample((221, -60, 19), "minecraft:spruce_planks")
    send("host", "senses true")
    expect("host", lambda s: s["sense"].get("point", {}).get("visual") == "BLOOD")
    assert not send("guest")["sense"].get("questMark")
    send("host", "shot pack-trace")
    send("host", "inspect")
    expect("host", lambda s: goal(s, "note"))

    send("guest", "disconnect", seconds=45)
    send("host", "restart", seconds=105)
    wait(lambda: (root / "host.ready").exists() and (root / "host.ready").read_text() == "reopened", 105)
    expect("host", lambda s: goal(s, "note"), seconds=45)
    assert points() == scene
    send("guest", seconds=45)
    step("Actual reopening retained progress, the blueprint and both anchor locations.")

    command("time set 13000")
    command("give QuestHost minecraft:netherite_sword")
    command("effect give QuestHost minecraft:strength 120 3 true")
    aim(scene["hall"]["document"])
    sample(scene["hall"]["document"], "minecraft:chiseled_stone_bricks")
    send("host", "block")
    expect("host", lambda s: s.get("noteTitle") == "Forest ledger")
    send("host", "close")
    expect("host", lambda s: s["enemyCount"] == 1)
    for _ in range(12):
        if goal(send("host"), "return"):
            break
        send("host", "aim_enemy QuestHost")
        send("host", "attack_enemy")
    expect("host", lambda s: goal(s, "return"))
    assert talk()["enabled"] == 1
    send("host", "select 0")
    expect("host", lambda s: s["crowns"] == 4)
    send("host", "close")
    command(f"wbquest claim {QUEST}")
    assert send("host")["crowns"] == 4 and send("guest")["crowns"] == 0
    assert talk()["enabled"] == 1
    send("host", "select 0")
    expect("host", lambda s: goal(s, "clue"))
    assert points() == scene
    step("The owner read the note, defeated the guard, returned, received four crowns once and reused the scene.")
