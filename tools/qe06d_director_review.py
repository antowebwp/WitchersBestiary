"""Verify a Director NPC and external pack across two native clients and a save reopening."""
import json
import math
import re
import time

PROFILE = "director_stories:keeper"
CAMP = "director_stories:ash_tracks"
OATH = "director_stories:river_oath"
RIVER = "The River Oath"
LETTERS = "The Lost Letters"
TRACKS = "Tracks in the Ash"


def review(send, expect, camera, wait, step, root):
    origin = tuple(map(int, (root / "location-origin").read_text().split()))

    def log():
        return (root / "host.log").read_text(encoding="utf-8", errors="replace")

    def command(text):
        return send("host", f"quest_command {text}")

    def hud(state):
        return state["sense"].get("questHud", {})

    def close(role):
        if send(role).get("screen") == "DialogueScreen":
            send(role, "close")

    def talk(role):
        close(role)
        x, y, z = origin
        if role == "guest":
            camera(role, x + .65, y, z + 2.35, 176, 8)
        else:
            camera(role, x + .5, y, z + 2.35, 180, 8)
        send(role, f"talk {PROFILE}")
        return expect(role, lambda state: state.get("speaker") == "Crossing keeper")

    def choose_story(name):
        menu = talk("host")
        send("host", f"select {menu['labels'].index(name)}")
        expect("host", lambda state: state.get("title") == name and state.get("enabled") == 1)
        send("host", "select 0")

    def points():
        path = root / "scene-points.json"
        path.unlink(missing_ok=True)
        send("host", "scene_points")
        wait(path.exists)
        return json.loads(path.read_text(encoding="utf-8"))

    def offer_id():
        command("wbquest director inspect QuestHost @e[tag=wb_director_keeper,limit=1]")
        def read_offer():
            matches = re.findall(r"Offer\[id=([0-9a-f-]+), quest=director_stories:lost_letters", log())
            return matches[-1] if matches else None
        return wait(read_offer)

    assert "Loaded quest pack director_stories:village_stories@1.0.0 from file/director-stories.zip" in log()
    menu = talk("host")
    guest_menu = talk("guest")
    assert {RIVER, LETTERS} <= set(menu["labels"]) and {RIVER, LETTERS} <= set(guest_menu["labels"])
    assert "The Sealed Camp" not in menu["labels"] and "The Night Watch" not in menu["labels"]
    command("wbquest director explain QuestHost @e[tag=wb_director_keeper,limit=1] director_stories:sealed_camp")
    wait(lambda: "sealed_camp automatic REQUIRES_OPERATOR" in log())
    original_offer = offer_id()
    assert talk("host")["labels"] == menu["labels"]
    send("host", "shot stable-topics")
    step("The two players saw local alternatives while the operator-only camp was unavailable. Reopening preserved the menu.")

    choose_story(RIVER)
    expect("host", lambda state: state.get("labels") == ["Let the ferryman speak to his daughter."])
    send("host", "select 0")
    expect("host", lambda state: state["crowns"] == 3)
    assert send("guest")["crowns"] == 0
    close("host")
    command(f"wbquest claim {OATH}")
    command("wbquest director history QuestHost")
    wait(lambda: "director_stories:river_oath=Completion[count=1" in log())
    assert send("host")["crowns"] == 3 and RIVER not in talk("host")["labels"]
    assert RIVER in talk("guest")["labels"]
    step("ONCE was recorded for the owner. Claim replay kept the balance at three crowns and the guest retained their offer.")

    deadline = time.monotonic() + 85
    while TRACKS not in talk("host")["labels"]:
        close("host")
        assert time.monotonic() < deadline, "The strict scene did not prepare"
        time.sleep(2)
    choose_story(TRACKS)
    live = expect("host", lambda state: hud(state).get("navigation", {}).get("distance"), seconds=45)
    scene = points()
    assert scene["installed"] and scene["camp"]["variant"] == "field_camp", scene
    assert not hud(send("guest"))
    send("host", "shot director-hud")
    step("Director offered the camp after QE-06C found its viable variant. Accept installed that variant and displayed the owner’s HUD.",
         hud(live)["navigation"])

    close("guest")
    send("guest", "disconnect", seconds=45)
    send("host", "restart", seconds=105)
    wait(lambda: (root / "host.ready").exists() and (root / "host.ready").read_text() == "reopened", 105)
    expect("host", lambda state: hud(state).get("navigation", {}).get("distance"), seconds=45)
    assert points() == scene
    command("wbquest director history QuestHost")
    wait(lambda: log().count("director_stories:river_oath=Completion[count=1") >= 2)
    before = log().count(f"id={original_offer}, quest=director_stories:lost_letters")
    owner = talk("host")
    assert LETTERS in owner["labels"] and RIVER not in owner["labels"]
    command("wbquest director inspect QuestHost @e[tag=wb_director_keeper,limit=1]")
    wait(lambda: log().count(f"id={original_offer}, quest=director_stories:lost_letters") > before)
    assert send("host")["crowns"] == 3
    send("guest", seconds=45)
    assert RIVER in talk("guest")["labels"]
    step("World reopening restored the exact offer ID, completion, balance, active HUD and saved camp geometry.")

    x, y, z = scene["camp"]["ash"]
    close("host")
    camera("host", x + .5, y, z + 1.5, 180, math.degrees(math.atan2(1.12, 1)))
    send("host", "senses true")
    expect("host", lambda state: state["sense"].get("point", {}).get("visual") == "BLOOD")
    send("host", "inspect")
    expect("host", lambda state: not hud(state).get("navigation"))
    menu = talk("host")
    send("host", f"select {menu['labels'].index(TRACKS)}")
    expect("host", lambda state: state.get("labels") == ["Tell the keeper where the trail leads."])
    send("host", "select 0")
    close("host")
    assert TRACKS not in talk("host")["labels"]
    assert points() == scene
    step("Witcher Senses advanced the investigation. Its cooldown prevented reoffering and the scene was preserved.")

    choose_story(LETTERS)
    expect("host", lambda state: state.get("labels") == ["Ask the courier to speak with the families."])
    send("host", "select 0")
    renewed = talk("host")["labels"]
    assert LETTERS not in renewed and any(label.endswith(LETTERS) for label in renewed), renewed
    close("host")
    command("wbparty create")
    command("wbparty invite QuestGuest")
    wait(lambda: "QuestGuest" in log().split("The route is ready.")[-1])
    send("guest", "quest_command wbparty accept QuestHost")
    watch = "The Night Watch"
    expect("guest", lambda state: state["crowns"] == 0)
    menu = talk("host")
    if watch not in menu["labels"]:
        time.sleep(1)
        menu = talk("host")
    assert watch in menu["labels"] and watch not in talk("guest")["labels"]
    choose_story(watch)
    expect("host", lambda state: state.get("labels") == ["Agree on the watch rotation."])
    assert watch in talk("guest")["labels"]
    send("host", "select 0")
    command("wbquest director history QuestGuest")
    wait(lambda: "director_stories:night_watch=Completion[count=1" in log())
    assert send("host")["crowns"] == 3 and send("guest")["crowns"] == 0
    step("The completed letters appeared through the explicit repeat option. The registered leader chose the two-player story and both participants received the completion.")
