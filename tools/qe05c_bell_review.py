"""Play the bundled Bell story on two Minecraft clients in an isolated natural world."""

import re

QUEST = "witchersbestiary:bell_for_the_dead"
PREFIX = "witchersbestiary:bell_"


def review(send, expect, camera, wait, step, root):
    x, y, z = map(int, (root / "location-origin").read_text().split())
    roles = ("host", "guest")
    names = {"radomir": ("Radomir", "Радомир"), "mirena": ("Mirena", "Мирена"),
             "saveliy": ("Saveliy", "Савелий")}

    def command(role, text):
        send(role, f"quest_command {text}")

    def position(role, dx, dz, yaw=180, pitch=0):
        camera(role, x + dx, y, z + dz, yaw, pitch)

    def talk(role, who):
        npcs = expect(role, lambda state: PREFIX + who in state.get("storyNpcs", {}))["storyNpcs"]
        npc = npcs[PREFIX + who]
        camera(role, npc["x"], npc["y"], npc["z"] + 2.1, 180, 8)
        send(role, f"talk {PREFIX}{who}")
        return expect(role, lambda state: state.get("speaker") in names[who])

    def choose(role, screen, index=0):
        send(role, f"select {index}")
        return expect(role, lambda state: state.get("session") == screen["session"]
                      and state.get("page", 0) > screen["page"])

    def close(role):
        send(role, "close")
        expect(role, lambda state: state["screen"] == "none")

    def shared(done, total):
        for role in roles:
            expect(role, lambda state: state["sense"].get("questHud", {}).get("done") == done
                   and state["sense"]["questHud"]["total"] == total)

    def advance(who):
        screen = talk("host", who)
        assert screen["enabled"] == 1, screen
        choose("host", screen)
        close("host")

    def inspect(role, target, visual, dx, dz, pitch):
        position(role, dx, dz, pitch=pitch)
        send(role, "senses true")
        marker = expect(role, lambda state: state["sense"].get("point", {}).get("visual") == visual)
        point = marker["sense"]["point"]["id"]
        assert marker["sense"]["questMark"]["visual"] == visual, marker
        send(role, f"shot {target}")
        send(role, "inspect")
        expect(role, lambda state: state["sense"].get("point", {}).get("id") != point)
        send(role, f"shot {target}-feedback")

    def read_note(role, dx, dz, pitch, title, shot):
        position(role, dx, dz, pitch=pitch)
        send(role, "block")
        note = expect(role, lambda state: state.get("noteTitle") == title)
        send(role, f"shot {shot}")
        close(role)
        return note

    for text in (f"prepare {QUEST} existing 0", f"bind {QUEST}"):
        sent = send("host", f"location_command {text}", seconds=40)
        result = expect("host", lambda state: state.get("locationNonce") == sent["nonce"], seconds=40)
        assert result["locationOutcome"] == 1, result
    for role in roles:
        position(role, .5, 5.5, 180, 10)
    profiles = expect("host", lambda state: all(PREFIX + who in state.get("storyNpcs", {}) for who in names))["storyNpcs"]
    ids = {who: profiles[PREFIX + who]["uuid"] for who in names}
    assert len(set(ids.values())) == 3
    pre = talk("guest", "mirena")
    assert "ветер" not in pre["body"] and pre["enabled"] == 0, pre
    close("guest")

    command("host", "gamerule doMobLoot false")
    for player in ("QuestHost", "QuestGuest"):
        command("host", f"gamemode survival {player}")
        command("host", f"give {player} minecraft:netherite_sword")
        command("host", f"effect give {player} minecraft:regeneration 240 4 true")
    command("host", "wbparty create")
    command("host", "wbparty invite QuestGuest")
    command("guest", "wbparty accept QuestHost")
    offer = talk("host", "radomir")
    assert "vanished" in offer["body"] and offer["enabled"] == 1, offer
    send("host", "shot radomir")
    choose("host", offer)
    close("host")
    shared(0, 2)
    testimony = talk("guest", "mirena")
    assert testimony["speaker"] == "Мирена" and "и ветер зовёт" in testimony["body"], testimony
    send("guest", "shot mirena")
    close("guest")
    shared(1, 2)
    testimony = talk("host", "saveliy")
    assert "grandmother" in testimony["body"] and testimony["enabled"] == 1, testimony
    shared(2, 2)
    send("host", "shot saveliy")
    choose("host", testimony)
    close("host")
    shared(0, 3)
    step("Two different witnesses updated the HUD for both clients.")

    position("host", .5, 9.2, 0, 8)
    send("host", "shot chapel")
    position("guest", -1.5, 18.8, pitch=28)
    send("guest", "block")
    assert "noteTitle" not in send("guest")
    shared(0, 3)
    inspect("host", "drag_marks", "DRAG_MARKS", .5, 12.45, 40)
    shared(1, 3)
    inspect("guest", "broken_bolt", "GASH", 2.5, 16.55, 22)
    shared(2, 3)
    note = read_note("guest", -1.5, 18.4, 28, "Ведомость у часовни", "closure-record")
    assert "семнадцать" in note["noteText"]
    shared(3, 3)
    send("host", "shot investigation-hud")
    advance("saveliy")
    step("Both ordered clues and the localized closure note unlocked and synchronized.")

    command("host", "time set 13000")
    advance("saveliy")
    position("host", .5, 17.5)
    position("guest", .5, 19.5)
    for role in roles:
        expect(role, lambda state: state["enemyCount"] == 2)
    send("host", "shot chapel-fight")
    for attempt in range(55):
        if send("guest")["enemyCount"] == 0:
            break
        role = roles[attempt % 2]
        player = "QuestHost" if role == "host" else "QuestGuest"
        send("host", f"aim_enemy {player}")
        send(role, "attack_enemy")
    expect("guest", lambda state: state["enemyCount"] == 0)
    shared(2, 2)
    command("host", "wbparty status")
    wait(lambda: len(re.findall(r"Damage [1-9][0-9]*\.[0-9] · Kills [012]",
                                (root / "host.log").read_text(encoding="utf-8", errors="replace"))) >= 2, 15)
    advance("saveliy")
    command("host", "time set 3500")
    note = read_note("host", .5, 26.8, 28, "Under the windlass", "bell-ringer-note")
    assert "still has no fever" in note["noteText"]
    shared(1, 1)
    advance("saveliy")
    mirena = talk("host", "mirena")
    assert "story about a curse" in mirena["body"], mirena
    choose("host", mirena)
    close("host")
    step("Both clients fought the chapel enemies and the bell-ringer note unlocked after combat.")

    ballot = talk("host", "radomir")
    assert ballot["enabled"] == 2 and "0 of 2 votes" in ballot["body"], ballot
    first = choose("host", ballot)
    assert "1 of 2 votes" in first["body"] and "Your vote" in first["body"], first
    close("host")
    send("guest", "disconnect", seconds=45)
    paused = talk("host", "radomir")
    assert "quorum" in paused["body"], paused
    close("host")
    send("host", "restart", seconds=105)
    wait(lambda: (root / "host.ready").exists() and (root / "host.ready").read_text() == "reopened", 105)
    send("guest", seconds=50)
    command("host", f"wbquest resume {QUEST}")

    host = talk("host", "radomir")
    assert "1 of 2 votes" in host["body"] and "Your vote" in host["body"], host
    assert all(host["storyNpcs"][PREFIX + who]["uuid"] == npc for who, npc in ids.items()), host
    guest = talk("guest", "radomir")
    assert guest["enabled"] == 2, guest
    send("guest", "shot vote")
    tied = choose("guest", guest, 1)
    assert tied["enabled"] == 0 and "Ничья" in tied["body"], tied
    tie = expect("host", lambda state: "Tie." in state.get("body", ""))
    assert tie["enabled"] == 2, tie
    send("host", "shot vote-tie")
    command("host", "give QuestGuest minecraft:cobblestone 2240")
    result = choose("host", tie, 1)
    assert "agreed to leave the walls" in result["body"] and result["crowns"] == 12, result
    assert send("guest")["crowns"] == 0
    epilogue = expect("guest", lambda state: "Радомир согласился оставить стены" in state.get("body", ""))
    assert epilogue["enabled"] == 0, epilogue
    close("guest")
    command("host", "clear QuestGuest minecraft:cobblestone 64")
    command("guest", f"wbquest claim {QUEST}")
    expect("guest", lambda state: state["crowns"] == 12)
    for role in roles:
        command(role, f"wbquest claim {QUEST}")
        assert send(role)["crowns"] == 12
    step("Memorial route complete. The ballot and NPC UUIDs survived restart. Exactly 12 crowns each.")
