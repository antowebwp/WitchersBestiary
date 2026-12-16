"""Two Survival clients exercising Quest Locations in a generated overworld."""

QUEST = "example:anchored_practice"
NPC = "example:anchor_keeper"


def review(send, expect, camera, wait, step, root):
    x, y, z = map(int, (root / "location-origin").read_text().split())

    def location_command(text, result=1):
        sent = send("host", f"location_command {text}", seconds=40)
        state = expect("host", lambda data: data.get("locationNonce") == sent["nonce"], seconds=40)
        assert state["locationOutcome"] == result, (text, state)

    def block(role, dx, dz, expected):
        send(role, f"sample_block {x + dx} {y} {z + dz}")
        expect(role, lambda state: state.get("sampleBlock") == f"minecraft:{expected}")

    def arrive(role):
        camera(role, x + 2.5, y, z + .5, 90, 10)

    def talk(role):
        arrive(role)
        npc = expect(role, lambda state: state.get("storyNpcs", {}).get(NPC))["storyNpcs"][NPC]
        camera(role, npc["x"] + 2, npc["y"], npc["z"], 90, 10)
        send(role, f"talk {NPC}")
        return expect(role, lambda data: data.get("speaker") == "Keeper")

    def choose(role, screen):
        send(role, "select 0")
        return expect(role, lambda data: data.get("session") == screen["session"]
                      and data.get("page", 0) > screen["page"])

    def close(role):
        send(role, "close")
        expect(role, lambda data: data["screen"] == "none")

    arrive("host")
    location_command(f"check {QUEST} template 1", 0)
    block("host", -1, 3, "diamond_block")
    location_command(f"check {QUEST} existing 1")
    location_command(f"prepare {QUEST} existing 1")
    location_command(f"cancel {QUEST}")
    location_command(f"prepare {QUEST} existing 1")
    location_command(f"bind {QUEST}")
    location_command(f"bind {QUEST}", 0)
    location_command(f"inspect {QUEST}")
    block("host", -1, 3, "diamond_block")
    block("host", 0, 2, "chiseled_stone_bricks")
    keeper = expect("host", lambda data: data.get("storyNpcs", {}).get(NPC))["storyNpcs"][NPC]
    assert keeper["appearance"]["body"] == "female" and keeper["appearance"]["accessories"] == ["scarf"]
    send("host", "shot placed-keeper")
    step("Generated world: rotated existing location bound once; template refusal and unchanged blocks verified.")

    for player in ("QuestHost", "QuestGuest"):
        send("host", f"quest_command gamemode survival {player}")
        send("host", f"quest_command give {player} minecraft:netherite_sword")
    send("host", "quest_command effect give QuestGuest minecraft:regeneration 180 4 true")

    trial = talk("guest")
    trial = choose("guest", trial)
    assert trial["enabled"] == 0, trial
    close("guest")
    busy = talk("host")
    assert busy["enabled"] == 0 and "Another player" in busy["body"], busy
    close("host")

    camera("guest", x + 2.8, y, z + 2.5, 90, 33)
    send("guest", "block")
    note = expect("guest", lambda data: data["screen"] == "NoteScreen")
    assert note["noteTitle"] == "Storehouse ledger"
    send("guest", "shot document")
    close("guest")
    camera("guest", x + 2.8, y, z + 4.5, 90, 33)
    send("guest", "senses true")
    point = expect("guest", lambda data: data.get("sense", {}).get("point"))["sense"]["point"]
    assert (point["x"], point["y"], point["z"]) == (x, y, z + 4)
    send("guest", "inspect")
    expect("guest", lambda data: "point" not in data.get("sense", {}))
    send("guest", "senses false")
    trial = talk("guest")
    assert trial["enabled"] == 1 and trial["body"].count("(1/1)") == 2, trial
    battle = choose("guest", trial)
    assert battle["enabled"] == 0, battle
    close("guest")
    camera("guest", x + 2.5, y, z + 7.5, 90, 10)
    enemy = expect("guest", lambda data: data["enemyCount"] == 1)["enemyHealth"]
    assert len(enemy) == 1
    send("guest", "disconnect", seconds=45)
    assert expect("guest", lambda data: data["enemyCount"] == 1)["enemyHealth"].keys() == enemy.keys()
    busy = talk("host")
    assert busy["enabled"] == 0
    close("host")

    send("host", "restart", seconds=105)
    wait(lambda: (root / "host.ready").exists() and (root / "host.ready").read_text() == "reopened", 105)
    send("guest", seconds=50)
    location_command(f"inspect {QUEST}")
    arrive("host")
    restored = expect("host", lambda state: state.get("storyNpcs", {}).get(NPC))["storyNpcs"][NPC]
    assert restored["appearance"] == keeper["appearance"] and restored["uuid"] == keeper["uuid"]
    assert expect("guest", lambda data: data["enemyCount"] == 1)["enemyHealth"].keys() == enemy.keys()
    step("Both clients rejoined; bound location, NPC UUID/appearance and original living guard survived server restart.")

    send("host", "aim_enemy QuestHost")
    send("host", "attack_enemy")
    assert send("guest")["enemyHealth"] == enemy
    for _ in range(22):
        if send("guest")["enemyCount"] == 0:
            break
        send("host", "aim_enemy QuestGuest")
        send("guest", "attack_enemy")
    expect("guest", lambda data: data["enemyCount"] == 0)
    finish = talk("guest")
    assert finish["enabled"] == 1 and "(1/1)" in finish["body"], finish
    result = choose("guest", finish)
    assert result["crowns"] == 4 and "The storehouse is safe" in result["body"]
    send("guest", "shot result")
    close("guest")
    send("guest", f"quest_command wbquest claim {QUEST}")
    send("host", f"quest_command wbquest claim {QUEST}")
    assert send("guest")["crowns"] == 4 and send("host")["crowns"] == 0
    fresh = talk("host")
    assert fresh["enabled"] == 1
    choose("host", fresh)
    close("host")
    assert send("host")["crowns"] == 0
    step("Real note, Witcher Senses, owner-only combat and four crowns confirmed; second client can begin after completion.")
