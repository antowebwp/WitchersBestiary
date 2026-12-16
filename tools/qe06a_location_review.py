"""Exercise the permanent route on two native clients in a normal world."""

import json
import math

QUEST = "witchersbestiary:roadside_trail"
GUIDE = "witchersbestiary:roadside_guide"


def review(send, expect, camera, wait, step, root, adaptive=False):
    quest = "adaptive_demo:trail" if adaptive else QUEST
    guide = "adaptive_demo:guide" if adaptive else GUIDE
    x, y, z = map(int, (root / "location-origin").read_text().split())

    def command(text):
        send("host", f"quest_command {text}")

    def hud(state):
        return state["sense"].get("questHud", {})

    def goal(state, name):
        return hud(state).get("objective", {}).get("key") == f"quest.witchersbestiary.route.{name}"

    def talk():
        camera("host", x + .5, y, z + 2.25, 180, 8)
        send("host", f"talk {guide}")
        return expect("host", lambda s: s.get("speaker") == "Village guide")

    def points():
        path = root / "scene-points.json"
        path.unlink(missing_ok=True)
        send("host", "scene_points")
        wait(path.exists)
        return json.loads(path.read_text(encoding="utf-8"))

    def aim(pos, dx, dz):
        px, py, pz = pos
        eye_y = py + 1.62
        pitch = math.degrees(math.atan2(eye_y - py - .5, math.hypot(dx, dz)))
        yaw = math.degrees(math.atan2(-dx, dz)) + 180
        camera("host", px + .5 + dx, py, pz + .5 + dz, yaw, pitch)

    sentinel = (x + 2, y + 3, z)
    command("setblock %s %s %s minecraft:diamond_block" % sentinel)
    offer = talk()
    if adaptive:
        def ready_offer():
            nonlocal offer
            if offer["enabled"] == 1:
                return offer
            send("host", "close")
            offer = talk()
            return None
        offer = wait(ready_offer, 120)
        step("Approach and dialogue initiated prewarm; the offer opened only after READY.")
    assert offer["enabled"] == 1, offer
    send("host", "select 0")
    first = expect("host", lambda s: goal(s, "clue"), seconds=85)
    assert first["screen"] == "none"
    assert 175 <= hud(first)["navigation"]["distance"] <= 375, first
    assert not hud(send("guest"))
    before = points()
    assert before["installed"] and set(before) == {"installed", "village", "camp", "chapel"}, before
    for a, b, low, high in (("village", "camp", 200, 350), ("camp", "chapel", 350, 600)):
        pa, pb = before[a]["origin"], before[b]["origin"]
        distance = math.hypot(pa[0] - pb[0], pa[2] - pb[2])
        assert low <= distance <= high, (a, b, distance)
        step(f"{a} -> {b}", f"{distance:.1f} horizontal blocks; rotation {before[b]['rotation']}")
    send("host", "shot route-hud")

    if adaptive:
        assert before["camp"]["variant"] == "field_camp", before
        step("The author-defined field camp fallback was selected and recorded.")
        camp_x, camp_y, camp_z = before["camp"]["origin"]
        yaw = math.degrees(math.atan2(-(camp_x - x), camp_z - z))
        camera("host", x + 2.5, min(280, max(y, camp_y) + 90), z + 2.5, yaw, 0)
        here = send("host")
        start_distance = math.hypot(here["x"] - camp_x, here["z"] - camp_z)
        send("host", "fly_forward 1000")
        flown = expect("host", lambda s: math.hypot(s["x"] - camp_x, s["z"] - camp_z) < 22, seconds=70)
        send("host", "stop_flight")
        step("Controlled client flight reached the camp area", f"{start_distance - math.hypot(flown['x']-camp_x, flown['z']-camp_z):.1f} blocks")
    blood = before["camp"]["blood"]
    assert "questMark" not in first["sense"]
    dx, dz = {"NONE": (1, 0), "CLOCKWISE_90": (0, 1),
              "CLOCKWISE_180": (-1, 0), "COUNTERCLOCKWISE_90": (0, -1)}[before["camp"]["rotation"]]
    aim(blood, dx, dz)
    send("host", "senses true")
    expect("host", lambda s: s["sense"].get("point", {}).get("visual") == "BLOOD")
    camera("guest", blood[0] + .5, blood[1] + 1, blood[2] + 2.5)
    send("guest", "senses true")
    assert "questMark" not in send("guest")["sense"]
    send("host", "shot local-evidence")
    send("host", "inspect")
    expect("host", lambda s: goal(s, "note"))
    step("The clue appeared locally to the owner and advanced the route to the chapel.")

    send("guest", "disconnect", seconds=45)
    send("host", "restart", seconds=110)
    wait(lambda: (root / "host.ready").exists() and (root / "host.ready").read_text() == "reopened", 110)
    expect("host", lambda s: goal(s, "note"), seconds=45)
    assert points() == before
    send("guest", seconds=45)
    step("World reopened with both original anchors and the completed camp objective.")

    command("time set 13000")
    command("give QuestHost minecraft:netherite_sword")
    command("effect give QuestHost minecraft:strength 120 3 true")
    note_pos = before["chapel"]["document"]
    origin = before["chapel"]["origin"]
    # Aim from the interior side of the document's pillar for every quarter turn.
    dx, dz = {"NONE": (-1, 0), "CLOCKWISE_90": (0, -1),
              "CLOCKWISE_180": (1, 0), "COUNTERCLOCKWISE_90": (0, 1)}[before["chapel"]["rotation"]]
    aim(note_pos, dx, dz)
    send("host", "sample_block %s %s %s" % tuple(note_pos))
    expect("host", lambda s: s.get("sampleBlock") == "minecraft:chiseled_stone_bricks")
    send("host", "block")
    expect("host", lambda s: s.get("noteTitle") == "Traveller's note")
    send("host", "shot chapel-note")
    send("host", "close")
    expect("host", lambda s: s["enemyCount"] == 1)
    for _ in range(12):
        if goal(send("host"), "return"):
            break
        send("host", "aim_enemy QuestHost")
        send("host", "attack_enemy")
    expect("host", lambda s: goal(s, "return") and s["enemyCount"] == 0)
    assert origin != before["camp"]["origin"]

    final = talk()
    assert final["enabled"] == 1 and "road is safe" in final["body"], final
    send("host", "select 0")
    expect("host", lambda s: s["crowns"] == 4)
    send("host", "close")
    command(f"wbquest claim {quest}")
    assert send("host")["crowns"] == 4 and send("guest")["crowns"] == 0
    send("host", "sample_block %s %s %s" % sentinel)
    assert send("host")["sampleBlock"] == "minecraft:diamond_block"
    assert talk()["enabled"] == 1
    send("host", "select 0")
    expect("host", lambda s: goal(s, "clue"))
    assert points() == before
    step("Read the note, defeated one guard, returned to the guide, received four crowns once and reused both buildings.")
