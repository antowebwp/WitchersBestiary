"""Run the paid field trial through two Minecraft clients and a world restart."""

import re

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

    def choose(role, screen, index=0):
        send(role, f"select {index}")
        return expect(role, lambda state: state.get("session") == screen["session"]
                      and state.get("page", 0) > screen["page"])

    def close(role):
        send(role, "close")
        expect(role, lambda state: state["screen"] == "none")

    for value in (f"prepare {QUEST} existing 1", f"bind {QUEST}"):
        sent = send("host", f"location_command {value}", seconds=40)
        result = expect("host", lambda state: state.get("locationNonce") == sent["nonce"], seconds=40)
        assert result["locationOutcome"] == 1, result

    command("host", "gamerule doMobLoot false")
    send("host", f"sample_block {x - 1} {y} {z + 3}")
    expect("host", lambda data: data.get("sampleBlock") == "minecraft:diamond_block")

    for player in ("QuestHost", "QuestGuest"):
        command("host", f"gamemode survival {player}")
        command("host", f"give {player} minecraft:netherite_sword")
        command("host", f"effect give {player} minecraft:regeneration 180 4 true")
    command("host", "wbparty create")
    command("host", "wbparty invite QuestGuest")
    command("guest", "wbparty accept QuestHost")
    start = talk("host")
    assert start["enabled"] == 1, start
    choose("host", start)
    close("host")
    for role in ("host", "guest"):
        expect(role, lambda state: state["sense"].get("questHud", {}).get("done") == 0)

    camera("host", x + 2.8, y, z + 2.5, 90, 33)
    send("host", "block")
    expect("host", lambda state: state["screen"] == "NoteScreen")
    close("host")
    camera("guest", x + 2.8, y, z + 4.5, 90, 33)
    send("guest", "senses true")
    expect("guest", lambda state: state.get("sense", {}).get("point"))
    send("guest", "inspect")
    expect("guest", lambda state: "point" not in state.get("sense", {}))
    send("guest", "senses false")
    for role in ("host", "guest"):
        expect(role, lambda state: state["sense"].get("questHud", {}).get("done") == 2)
        send(role, "shot cooperative-hud")
    member = talk("guest")
    assert member["enabled"] == 0 and member["body"].count("(1/1)") == 2, member
    close("guest")
    shared = talk("host")
    assert shared["enabled"] == 1 and shared["body"].count("(1/1)") == 2, shared
    choose("host", shared)
    close("host")

    camera("guest", x + 2.5, y, z + 7.5, 90, 10)
    expect("guest", lambda state: state["enemyCount"] == 1)
    send("host", "aim_enemy QuestHost")
    send("host", "attack_enemy")
    for _ in range(22):
        if send("guest")["enemyCount"] == 0:
            break
        send("host", "aim_enemy QuestGuest")
        send("guest", "attack_enemy")
    expect("guest", lambda state: state["enemyCount"] == 0)
    command("host", "wbparty status")
    wait(lambda: len(re.findall(r"Damage [1-9][0-9]*\.[0-9] · Kills [01]", (root / "host.log").read_text(encoding="utf-8", errors="replace"))) >= 2, 15)
    step("Two clients completed different shared objectives and both dealt confirmed damage to the same guard.")

    fight = talk("host")
    assert "(1/1)" in fight["body"]
    choose("host", fight)
    close("host")
    command("guest", "wbparty quest leave")
    paused = talk("host")
    assert "quorum" in paused["body"], paused
    close("host")
    command("guest", "wbparty quest join")
    command("host", f"wbquest resume {QUEST}")
    regroup = talk("host")
    ballot = choose("host", regroup)
    assert ballot["enabled"] == 2 and "0 of 2 votes" in ballot["body"], ballot
    waiting = choose("host", ballot)
    assert "1 of 2 votes" in waiting["body"] and "Your vote" in waiting["body"], waiting
    step("Guest left and rejoined the active run at the checkpoint. The prior shared progress was retained.")

    send("guest", "disconnect", seconds=45)
    close("host")
    paused = talk("host")
    assert "quorum" in paused["body"], paused
    close("host")
    send("host", "restart", seconds=105)
    wait(lambda: (root / "host.ready").exists() and (root / "host.ready").read_text() == "reopened", 105)
    send("guest", seconds=50)
    command("host", f"wbquest resume {QUEST}")
    for role in ("host", "guest"):
        expect(role, lambda state: state["sense"].get("questHud", {}).get("paused") is False)
    leader = talk("host")
    assert "1 of 2 votes" in leader["body"] and "Your vote" in leader["body"], leader
    voter = talk("guest")
    assert voter["enabled"] == 2, voter
    tied = choose("guest", voter, 1)
    assert tied["enabled"] == 0 and "\u041d\u0438\u0447\u044c\u044f" in tied["body"], tied
    step("The first vote survived reconnect and a world restart. Split ballots displayed a tie on both clients.")

    command("host", "give QuestGuest minecraft:cobblestone 2240")
    tie = expect("host", lambda state: state.get("body") and "Tie." in state["body"])
    assert tie["options"] == 3 and tie["enabled"] == 2, tie
    send("host", "shot tie")
    result = choose("host", tie)
    assert "open to travelers" in result["body"] and result["crowns"] == 10, result
    assert send("guest")["crowns"] == 0
    command("host", "clear QuestGuest minecraft:cobblestone 64")
    command("guest", f"wbquest claim {QUEST}")
    expect("guest", lambda state: state["crowns"] == 10)
    for role in ("host", "guest"):
        command(role, f"wbquest claim {QUEST}")
        assert send(role)["crowns"] == 10
    step("The leader resolved the tie. Each client received exactly 10 crowns, with the guest claiming separately after clearing a slot.")
