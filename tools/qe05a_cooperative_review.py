"""Exercise the cooperative field trial through two Minecraft clients."""

QUEST = "example:cooperative_field_trial"
NPC = "example:field_keeper"


def review(send, expect, camera, wait, step, root):
    x, y, z = map(int, (root / "location-origin").read_text().split())

    def command(role, value):
        send(role, f"quest_command {value}")

    def talk(role):
        camera(role, x + 2.5, y, z + .5, 90, 10)
        keeper = expect(role, lambda state: NPC in state.get("storyNpcs", {}))["storyNpcs"][NPC]
        camera(role, keeper["x"] + 2, keeper["y"], keeper["z"], 90, 10)
        send(role, f"talk {NPC}")
        return expect(role, lambda state: state.get("speaker") == "Keeper")

    def choose(role, screen):
        send(role, "select 0")
        return expect(role, lambda data: data.get("session") == screen["session"]
                      and data.get("page", 0) > screen["page"])

    def close(role):
        send(role, "close")
        expect(role, lambda data: data["screen"] == "none")

    for value in (f"prepare {QUEST} existing 1", f"bind {QUEST}"):
        sent = send("host", f"location_command {value}", seconds=40)
        result = expect("host", lambda state: state.get("locationNonce") == sent["nonce"], seconds=40)
        assert result["locationOutcome"] == 1, result

    for player in ("QuestHost", "QuestGuest"):
        command("host", f"gamemode survival {player}")
        command("host", f"give {player} minecraft:netherite_sword")
        command("host", f"effect give {player} minecraft:regeneration 180 4 true")

    unavailable = talk("host")
    assert unavailable["enabled"] == 0 and "/wbparty" in unavailable["body"], unavailable
    close("host")
    command("host", "wbparty create")
    command("host", "wbparty invite QuestGuest")
    command("guest", "wbparty accept QuestHost")

    member = talk("guest")
    assert member["enabled"] == 0 and "лидер" in member["body"], member
    close("guest")
    start = talk("host")
    assert start["enabled"] == 1, start
    choose("host", start)
    close("host")

    command("host", f"wbquest pause {QUEST}")
    paused = talk("host")
    assert paused["enabled"] == 0 and "paused" in paused["body"].lower(), paused
    close("host")
    command("host", f"wbquest resume {QUEST}")

    camera("host", x + 2.8, y, z + 2.5, 90, 33)
    send("host", "block")
    expect("host", lambda data: data["screen"] == "NoteScreen")
    close("host")
    camera("guest", x + 2.8, y, z + 4.5, 90, 33)
    send("guest", "senses true")
    expect("guest", lambda data: data.get("sense", {}).get("point"))
    send("guest", "inspect")
    expect("guest", lambda data: "point" not in data.get("sense", {}))
    send("guest", "senses false")

    member = talk("guest")
    assert member["enabled"] == 0 and member["body"].count("(1/1)") == 2, member
    send("guest", "shot shared-progress")
    close("guest")
    leader = talk("host")
    assert leader["enabled"] == 1 and leader["body"].count("(1/1)") == 2, leader
    choose("host", leader)
    close("host")
    step("Different clients completed the two shared objectives. Only the leader could advance the story.")

    camera("guest", x + 2.5, y, z + 7.5, 90, 10)
    enemy = expect("guest", lambda data: data["enemyCount"] == 1)["enemyHealth"]
    send("guest", "disconnect", seconds=45)
    paused = talk("host")
    assert paused["enabled"] == 0 and "quorum" in paused["body"], paused
    close("host")
    send("host", "aim_enemy QuestHost")
    send("host", "attack_enemy")
    assert send("host")["enemyHealth"] == enemy
    command("host", f"wbquest resume {QUEST}")
    step("Client disconnect paused the live encounter. Reconnection left it paused and attacks did no damage.")

    send("host", "restart", seconds=105)
    wait(lambda: (root / "host.ready").exists() and (root / "host.ready").read_text() == "reopened", 105)
    send("guest", seconds=50)
    camera("guest", x + 2.5, y, z + 7.5, 90, 10)
    restored = expect("guest", lambda data: data["enemyCount"] == 1)["enemyHealth"]
    assert restored.keys() == enemy.keys(), (restored, enemy)
    paused = talk("host")
    assert "quorum" in paused["body"], paused
    close("host")
    command("host", f"wbquest resume {QUEST}")
    step("Both clients rejoined the same world, roster and encounter after restart. Guard UUID was preserved.")

    for _ in range(22):
        if send("guest")["enemyCount"] == 0:
            break
        send("host", "aim_enemy QuestGuest")
        send("guest", "attack_enemy")
    expect("guest", lambda data: data["enemyCount"] == 0)
    member = talk("guest")
    assert member["enabled"] == 0 and "(1/1)" in member["body"], member
    close("guest")
    leader = talk("host")
    assert leader["enabled"] == 1 and "(1/1)" in leader["body"], leader
    result = choose("host", leader)
    assert "The storehouse is safe" in result["body"]
    close("host")
    member = talk("guest")
    assert member["enabled"] == 0 and "cleared" in member["body"], member
    close("guest")
    for role in ("host", "guest"):
        command(role, f"wbquest claim {QUEST}")
        command(role, f"wbquest claim {QUEST}")
        assert send(role)["crowns"] == 0
    step("The guest killed the only guard. The leader committed the shared ending and repeated claims paid zero crowns.")
