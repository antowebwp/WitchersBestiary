"""Verify the Grave Blade summon and its attack animation from two clients."""

def review(send, expect, camera, wait, step, root):
    x, y, z = map(int, (root / "location-origin").read_text().split())

    def command(text):
        send("host", f"quest_command {text}")

    command("gamerule doMobLoot false")
    command("gamemode survival QuestHost")
    command("gamemode survival QuestGuest")
    command("item replace entity QuestHost weapon.mainhand with witchersbestiary:grave_blade")
    camera("host", x + 2.5, y, z + .5, 0, 5)
    camera("guest", x + .5, y, z + .6, -27, 5)
    command(f'summon minecraft:zombie {x + 2.5} {y} {z + 3.95} {{NoAI:1b,NoGravity:1b,IsBaby:0b,Tags:["summon_fixture"]}}')
    for role in ("host", "guest"):
        expect(role, lambda state: state["summonTargets"].get("zombie") == 20)
    send("host", "grave_blade")
    ghost = next(iter(expect("host", lambda state: len(state["summonHealth"]) == 1)["summonHealth"]))
    for role in ("host", "guest"):
        expect(role, lambda state: ghost in state["summonHealth"]
               and f"{ghost}/animation.wraith.attack" in state["summonAnimations"]
               and state["summonTargets"].get("zombie", 20) < 20)
        send(role, "shot grave-blade")
    step("Owner and observer saw the same Wraith, server damage to the zombie, and the GeckoLib attack animation.")

    command('kill @e[tag=summon_fixture]')
    command(f'summon minecraft:skeleton {x + 2.5} {y} {z + 6.4} {{NoAI:1b,NoGravity:1b,Tags:["summon_fixture"]}}')
    for role in ("host", "guest"):
        expect(role, lambda state: state["summonTargets"].get("skeleton", 20) < 20)
    step("The same summon found and damaged a skeleton without an owner attack.")

    command('kill @e[tag=summon_fixture]')
    command(f'tp @e[type=witchersbestiary:wraith] {x + 2.5} {y} {z + 56}')
    expect("host", lambda state: not state["spectralForms"])
    command(f'summon witchersbestiary:wraith {x + 2.5} {y} {z + 2.9} {{NoAI:1b,NoGravity:1b,Tags:["spectral_fixture"]}}')
    wild = next(iter(expect("host", lambda state: len(state["spectralForms"]) == 1)["spectralForms"]))
    for role in ("host", "guest"):
        expect(role, lambda state: state["spectralForms"].get(wild) is False)
        send(role, "shot wild-spectral")
    send("host", "test_yrden")
    for role in ("host", "guest"):
        expect(role, lambda state: state["spectralForms"].get(wild) is True)
        send(role, "shot wild-yrden")
    command(f'tp @e[tag=spectral_fixture] {x + 2.5} {y} {z + 9.9}')
    for role in ("host", "guest"):
        expect(role, lambda state: state["spectralForms"].get(wild) is False)
    step("Both clients saw the polished wild Wraith become material inside Yrden and spectral again outside it.")
