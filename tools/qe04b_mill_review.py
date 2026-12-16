"""Native two-client walkthrough for the bundled QE-04B scene."""

QUEST = "witchersbestiary:blood_at_old_mill"
ACTORS = {
    "borislav": (102.5, 98.5, "Борислав"),
    "edmund": (107.5, 98.5, "Эдмунд"),
    "ratibor": (132.5, 103.5, "Ратибор"),
}


def review(send, expect, camera, wait, step, root):
    owner = "guest"
    other = "host"

    def talk(role, actor):
        x, z, name = ACTORS[actor]
        camera(role, x, -60, z + 2.25, 180, 8)
        send(role, f"talk witchersbestiary:mill_{actor}")
        return expect(role, lambda data: data.get("speaker") == (name if role == owner else actor.capitalize()))

    def choose(role, screen, index):
        send(role, f"select {index}")
        return expect(role, lambda data: data.get("session") == screen["session"]
                      and data.get("page", 0) > screen["page"])

    def close(role):
        send(role, "close")
        expect(role, lambda data: data["screen"] == "none")

    def site(role, x, z):
        if x in (114, 119):
            camera(role, x + .5, -60, z + 1.95, 180, 53)
        else:
            camera(role, x + .5, -60, z + 2.5, 180, 33)

    def point(role, x):
        return expect(role, lambda data: data.get("sense", {}).get("point", {}).get("x") == x)["sense"]["point"]

    def empty_point(role):
        return expect(role, lambda data: "point" not in data.get("sense", {}))

    def command(role, name):
        send(role, f"quest_command wbquest {name} {QUEST}")

    def look_after_choice(role, actor, screen, index):
        updated = choose(role, screen, index)
        close(role)
        return updated, talk(role, actor)

    def begin(evidence):
        screen = talk(owner, "borislav")
        assert screen["enabled"] == 1, screen
        screen = choose(owner, screen, 0)
        screen, hunter = look_after_choice(owner, "edmund", screen, 0)
        assert screen["enabled"] == 0 and "Эдмунд" in screen["body"], screen
        assert hunter["enabled"] == 2 and "(1/1)" not in hunter["body"], hunter
        updated = choose(owner, hunter, 0 if evidence else 1)
        assert updated["enabled"] == 0 and "Ратибор" in updated["body"], updated
        close(owner)

    def investigate(restart):
        # Even while standing at the second clue, the first one is the only marker.
        site(owner, 119, 103)
        send(owner, "senses true")
        first = point(owner, 114)
        assert first["id"] == point(owner, 114)["id"]
        send(owner, "inspect")
        assert point(owner, 114)["id"] == first["id"]
        site(other, 114, 101)
        send(other, "senses true")
        empty_point(other)
        send(other, "senses false")
        camera(other, 112.5, -60, 105, 180, 8)

        site(owner, 110, 100)
        send(owner, "block")
        note = expect(owner, lambda data: data["screen"] == "NoteScreen")
        assert note["noteTitle"] == "Обрывок из дорожной книги" and "Только дочь не троньте" in note["noteText"], note
        if restart:
            send(owner, "shot mill-document")
        close(owner)

        site(owner, 114, 101)
        if restart:
            send(owner, "shot mill-blood-clue")
        send(owner, "inspect")
        second = point(owner, 119)
        assert second["id"] != first["id"]
        if restart:
            command(owner, "pause")
            empty_point(owner)
            paused = talk(owner, "borislav")
            assert paused["enabled"] == 0 and "resume" in paused["body"], paused
            close(owner)
            busy = talk(other, "borislav")
            assert "Another player" in busy["body"] and busy["enabled"] == 0, busy
            close(other)
            send(other, "restart", seconds=100)
            wait(lambda: (root / "host.ready").exists()
                 and (root / "host.ready").read_text() == "reopened", 100)
            send(owner, seconds=45)
            command(owner, "claim")
            assert send(owner)["crowns"] == 14, "Restart duplicated or lost the previously paid reward"
            paused = talk(owner, "borislav")
            assert paused["enabled"] == 0 and "resume" in paused["body"], paused
            close(owner)
            busy = talk(other, "borislav")
            assert "Another player" in busy["body"] and busy["enabled"] == 0, busy
            close(other)
            command(owner, "resume")
            site(owner, 119, 103)
            send(owner, "senses true")
            assert point(owner, 119)["id"] == second["id"]
            step("Saved server reopened. Paused quest, lock, note, first clue and the prior one-time payment persisted.")
        else:
            site(owner, 119, 103)
        send(owner, "inspect")
        empty_point(owner)
        send(owner, "senses false")
        screen = talk(owner, "ratibor")
        assert screen["enabled"] == 1 and "(1/1)" not in screen["body"], screen
        choose(owner, screen, 0)
        close(owner)

    def combat(prove_owner):
        camera(owner, 123.5, -60, 106)
        state = expect(owner, lambda data: data["enemyCount"] == 2)
        if prove_owner:
            camera(other, 124.5, -60, 106)
            expect(other, lambda data: data["enemyCount"] == 2)
            send(other, "aim_enemy QuestHost")
            send(other, "attack_enemy")
            assert send(owner)["enemyHealth"] == state["enemyHealth"]
            command(owner, "pause")
            blocked = talk(owner, "borislav")
            assert "resume" not in blocked["body"], blocked
            close(owner)
            camera(owner, 123.5, -60, 106)
            send(owner, "shot mill-battle")
        for _ in range(22):
            if send(owner)["enemyCount"] == 0:
                break
            send(other, "aim_enemy QuestGuest")
            send(owner, "attack_enemy")
        expect(owner, lambda data: data["enemyCount"] == 0)
        screen = talk(owner, "ratibor")
        assert screen["enabled"] == 1 and "(1/1)" not in screen["body"], screen
        _, screen = look_after_choice(owner, "ratibor", screen, 0)
        return screen

    def rescue(screen):
        assert screen["enabled"] == 2 and "Я знаю" in screen["labels"][0], screen
        screen = choose(owner, screen, 0)
        assert screen["enabled"] == 0 and "(0/1)" not in screen["body"], screen
        close(owner)
        # Open the ordinary spruce door, enter, then interact with the authored bolt.
        camera(owner, 139.5, -60, 105.0, 180, 10)
        send(owner, "block")
        camera(owner, 141.5, -60, 102.65, 180, 38)
        send(owner, "block")
        screen = talk(owner, "ratibor")
        assert screen["enabled"] == 1 and "(1/1)" not in screen["body"], screen
        choose(owner, screen, 0)
        close(owner)

    def finish(choice, text, crowns, total):
        screen = talk(owner, "borislav")
        assert screen["enabled"] == 2, screen
        result = choose(owner, screen, choice)
        assert text in result["body"] and result["crowns"] == total, result
        send(owner, f"shot mill-ending-{total}")
        close(owner)
        command(owner, "claim")
        assert send(owner)["crowns"] == total and send(other)["crowns"] == 0
        step("Native ending and one payment confirmed", f"{text} | +{crowns}, total={total}")

    send(other, "quest_command gamemode survival QuestHost")
    send(other, "quest_command gamemode survival QuestGuest")
    send(other, "quest_command give QuestGuest minecraft:netherite_sword")
    send(other, "quest_command give QuestHost minecraft:netherite_sword")
    send(other, "quest_command effect give QuestGuest minecraft:regeneration 300 4 true")
    secondary = talk(owner, "edmund")
    assert secondary["enabled"] == 0 and "Мельница" in secondary["body"], secondary
    close(owner)

    begin(True)
    busy = talk(other, "borislav")
    assert "Another player" in busy["body"] and busy["enabled"] == 0, busy
    close(other)
    investigate(restart=False)
    rescue(combat(prove_owner=True))
    finish(0, "Мирослав спасён. Эдмунду придётся отвечать", 14, 14)

    # A different client can accept immediately. Declining releases the lock with zero reward.
    screen = talk(other, "borislav")
    screen = choose(other, screen, 0)
    screen = choose(other, screen, 1)
    assert "You declined" in screen["body"] and screen["crowns"] == 0, screen
    close(other)
    step("Second client accepted after lock release and declined for zero crowns.")

    begin(True)
    investigate(restart=True)
    rescue(combat(prove_owner=False))
    finish(1, "Мирослав жив. Эдмунд остаётся с дочерью", 10, 24)

    for index, text, reward, total in (
        (0, "Староста начинает разбирательство", 8, 32),
        (1, "Борислав получает лишь сведения", 6, 38),
    ):
        begin(False)
        screen = combat(prove_owner=False)
        assert screen["enabled"] == 1 and screen["labels"] == ["Я передам старосте твои слова."], screen
        choose(owner, screen, 0)
        close(owner)
        finish(index, text, reward, total)
