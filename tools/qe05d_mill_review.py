"""Presentation and privacy walkthrough on the bundled mill test scene."""

import time

QUEST = "witchersbestiary:blood_at_old_mill"
ACTORS = {"borislav": (102.5, 98.5), "edmund": (107.5, 98.5), "ratibor": (132.5, 103.5)}


def review(send, expect, camera, wait, step, root):
    owner, observer = "guest", "host"

    def command(value):
        send(observer, f"quest_command {value}")

    def talk(role, actor):
        x, z = ACTORS[actor]
        camera(role, x, -60, z + 2.25, 180, 8)
        send(role, f"talk witchersbestiary:mill_{actor}")
        return expect(role, lambda data: data.get("screen") == "DialogueScreen")

    def choose(role, screen, index=0):
        send(role, f"select {index}")
        return expect(role, lambda data: data.get("session") == screen["session"]
                      and data.get("page", 0) > screen["page"])

    def close(role):
        send(role, "close")
        expect(role, lambda data: data["screen"] == "none")

    def site(role, x, z, pitch=43):
        camera(role, x + .5, -60, z + 2.45, 180, pitch)

    def aim_trace(x, z):
        camera(owner, x + .5, -60, z + 1.95, 180, 53)
        packed = (x << 38) | (z << 12) | (-61 & 4095)
        expect(owner, lambda state: state.get("traceAim") == packed)

    def mark(role, x, active):
        return expect(role, lambda data: data["sense"].get("questMark", {}).get("x") == x
                      and ("point" in data["sense"]) == active)

    for name in ("QuestHost", "QuestGuest"):
        command(f"gamemode survival {name}")
        command(f"give {name} minecraft:netherite_sword")
    command("effect give QuestGuest minecraft:regeneration 300 4 true")

    offer = talk(owner, "borislav")
    prologue = choose(owner, offer)
    choose(owner, prologue)
    close(owner)
    expect(owner, lambda data: data["sense"].get("questHud", {}).get("done") == 0)
    edmund = talk(owner, "edmund")
    assert edmund["enabled"] == 2 and "(1/1)" not in edmund["body"], edmund
    send(owner, "shot mill-edmund-dialogue")
    choose(owner, edmund)
    close(owner)

    site(observer, 114, 101)
    send(observer, "senses true")
    assert "questHud" not in send(observer)["sense"] and "questMark" not in send(observer)["sense"]
    camera(observer, 112.5, -60, 105, 180, 8)
    site(owner, 119, 103)
    assert mark(owner, 114, False)["sense"]["questMark"]["visual"] == "BLOOD"

    site(owner, 110, 100, 33)
    send(owner, "block")
    expect(owner, lambda state: state["screen"] == "NoteScreen")
    close(owner)

    aim_trace(114, 101)
    command("time set noon")
    mark(owner, 114, False)
    send(owner, "shot blood-day-off")
    send(owner, "senses true")
    mark(owner, 114, True)
    send(owner, "shot blood-day-on")
    time.sleep(.65)
    send(owner, "shot blood-pulse")
    send(owner, "senses false")
    mark(owner, 114, False)
    send(owner, "senses true")
    mark(owner, 114, True)
    command("time set midnight")
    time.sleep(1.1)
    send(owner, "shot blood-night-on")
    command("setblock 114 -60 102 minecraft:spruce_slab")
    time.sleep(.6)
    send(owner, "shot blood-low-obstacle")
    command("setblock 114 -60 102 minecraft:air")
    command("time set noon")
    aim_trace(114, 101)
    send(owner, "inspect")
    tracks = mark(owner, 119, True)
    assert tracks["sense"]["questMark"]["visual"] == "DRAG_MARKS" and tracks["sense"]["questHud"]["done"] == 2
    send(owner, "inspect")
    wait(lambda: (root / "guest.log").read_text(encoding="utf-8", errors="replace").count("Кровь ещё свежая.") == 1)
    step("Personal HUD and the ordered natural marks were private. One accepted clue emitted one localized thought.")

    send(owner, f"quest_command wbquest pause {QUEST}")
    expect(owner, lambda data: data["sense"].get("questHud", {}).get("paused") and "questMark" not in data["sense"])
    send(observer, "restart", seconds=105)
    wait(lambda: (root / "host.ready").read_text() == "reopened" if (root / "host.ready").exists() else False, 105)
    send(owner, seconds=50)
    send(owner, f"quest_command wbquest resume {QUEST}")
    aim_trace(119, 103)
    send(owner, "senses true")
    restored = mark(owner, 119, True)
    assert restored["sense"]["questMark"]["id"] == tracks["sense"]["questMark"]["id"]
    send(owner, "shot drag-marks")
    send(owner, "inspect")
    expect(owner, lambda state: "questMark" not in state["sense"] and state["sense"]["questHud"]["done"] == 3)
    step("After restarting the world, the paused quest kept its progress and the next clue kept its ID.")

    ratibor = talk(owner, "ratibor")
    assert ratibor["enabled"] == 1 and "(1/1)" not in ratibor["body"]
    close(owner)
    for dx, dz, yaw, name in ((0, 2.25, 180, "front"), (2.25, 0, 90, "side"), (-1.6, 1.6, 225, "three-quarter")):
        camera(owner, 132.5 + dx, -60, 103.5 + dz, yaw, 2)
        expect(owner, lambda state: state["breathRange"] > .012)
        send(owner, f"shot ratibor-{name}")

    ratibor = talk(owner, "ratibor")
    choose(owner, ratibor)
    close(owner)
    camera(owner, 123.5, -60, 106)
    expect(owner, lambda data: data["enemyCount"] == 2)
    for _ in range(25):
        if send(owner)["enemyCount"] == 0:
            break
        send(observer, "aim_enemy QuestGuest")
        send(owner, "attack_enemy")
    expect(owner, lambda data: data["enemyCount"] == 0)
    screen = talk(owner, "ratibor")
    choose(owner, screen)
    close(owner)
    screen = talk(owner, "ratibor")
    assert screen["enabled"] == 2, screen
    choose(owner, screen, 1)
    close(owner)
    screen = talk(owner, "borislav")
    assert screen["enabled"] == 2, screen
    ending = choose(owner, screen, 1)
    assert ending["crowns"] == 6, ending
    close(owner)
    expect(owner, lambda state: "questHud" not in state["sense"])
    step("Ratibor was captured from three angles with breathing active. The uncertain ending paid six crowns and cleared the HUD.")
