"""Native two-client review of the Last Candle pack in a disposable world."""
import math
import re
import sys
import time

ORIGIN = (48, -60 if "--qp01-flat" in sys.argv else 138, 48)
PROFILE = "last_candle:velimir"
TITLE = "Пока не погаснет последняя свеча"


def review(send, expect, camera, wait, step, root):
    global ORIGIN
    natural = "--qp01-natural" in sys.argv
    activation = "--qp013-review" in sys.argv
    ux = "--qp013-ux" in sys.argv
    ux_resume = "--qp013-ux-resume" in sys.argv
    qp014 = "--qp014-review" in sys.argv
    qp014_resume = "--qp014-resume" in sys.argv
    if qp014_resume:
        index = sys.argv.index("--qp014-resume")
        ORIGIN = tuple(map(int, sys.argv[index+1:index+4]))
    limited = not qp014 and bool({"--qp01-terrain-at", "--qp01-old", "--qp01-force-at"} & set(sys.argv))
    repaired = "--qp01-legacy-copy" in sys.argv and "--qe-stability-client" not in sys.argv and not limited and not activation and not qp014
    hotfix = "--qp01-artifacts" in sys.argv and not activation
    if activation:
        ORIGIN = (97, 72, -31)
    def hdr(s):
        return s["sense"].get("questHud", {})
    def close(role):
        if send(role).get("screen") != "none":
            send(role, "close")
    def talk(role, prefix=None):
        close(role)
        send(role, f"talk {PROFILE}")
        return expect(role, lambda s: s.get("speaker") == "Велимир"
                      and (prefix is None or prefix in s.get("body","")))
    def select(role, label):
        page = send(role)
        matches = [i for i, line in enumerate(page.get("labels",())) if label in line]
        assert len(matches) == 1, (label, page)
        send(role, f"select {matches[0]}")
    def walk(role, *points):
        for x, z in points:
            x, z = x+ORIGIN[0], z+ORIGIN[2]
            send(role, f"qp01_walk {x} {z}")
            s = expect(role, lambda s: not s.get("walking"), seconds=9)
            assert math.hypot(x-s["x"],z-s["z"]) < .70, (role, x, z, s)
    def setup(role, x, y, z):
        # The operator positions the client before the playtest. All subsequent moves use forward input.
        camera(role, x+ORIGIN[0],y+ORIGIN[1],z+ORIGIN[2])
    def aim(role, x, y, z):
        world = (x+ORIGIN[0],y+ORIGIN[1],z+ORIGIN[2])
        target = ", ".join(map(str,world))
        for dx,dy,dz in ((.5,.55,.5),(.5,.8,.5),(.5,.2,.5),(.5,.96,.5),
                         (.3,.5,.7),(.7,.5,.3),(.08,.65,.5),(.92,.65,.5),
                         (.5,.65,.08),(.5,.65,.92)):
            send(role,f"qp01_look {world[0]+dx} {world[1]+dy} {world[2]+dz}")
            time.sleep(.19)
            if send(role).get("aimed") == target:
                return
        raise AssertionError((role,"missed block",world,send(role)))
    def use(role, p, document=None):
        aim(role,*p)
        send(role,"block")
        if document:
            expect(role,lambda s:s.get("noteTitle")==document)
            close(role)
    def target_for(state, p, verb=None):
        x, y, z = (offset + start for offset, start in zip(p, ORIGIN))
        return next((target for target in state["sense"].get("questTargets", [])
                     if (target["x"], target["y"], target["z"]) == (x, y, z)
                     and (verb is None or target["verb"] == verb)), None)
    def sample_door(role):
        return send(role, "sample_block %d %d %d" % tuple(a + b for a, b in zip((14, 3, 9), ORIGIN)))
    def locked_door(role):
        assert sample_door(role)["sampleOpen"] is False
        for y in (3, 4):
            use(role, (14, y, 9))
            time.sleep(.4)
            sampled = sample_door(role)
            assert sampled["sampleBlock"] == "minecraft:dark_oak_door" and sampled["sampleOpen"] is False
        send(role, "shot qp013-locked")
        send(role, "qp013_mine")
        time.sleep(.4)
        assert sample_door(role)["sampleBlock"] == "minecraft:dark_oak_door"
    def barrel(role, pos, empty=False):
        use(role, pos)
        after = expect(role, lambda s: "loot" in s and (empty or s["loot"]))["loot"]
        if empty:
            assert not after, after
        else:
            assert after and 1 <= sum(after.values()) <= 6, after
        return after
    def clue(role, p):
        aim(role,*p)
        if ux:
            expect(role, lambda s: target_for(s, p, "inspect"))
        else:
            expect(role,lambda s:s["sense"].get("point",{}).get("x")==p[0]+ORIGIN[0]
                   and s["sense"]["point"].get("z")==p[2]+ORIGIN[2])
        send(role,"inspect")
    def entry(role):
        walk(role,(19.12,11.52))
        use(role,(17,3,11))
        walk(role,(16.55,11.52),(16.55,13.65))
    def take(role):
        first=talk(role)
        if not first.get("labels"):
            time.sleep(1.8)
            talk(role)
        select(role,"Какая дверь?")
        select(role,"Я осмотрю дом")
        if (role == "guest" if activation else role == "host") and "--qp013-slow-confirm" in sys.argv:
            expect(role, lambda s: any("Договорились" in label for label in s.get("labels", ())))
            time.sleep(34)
        select(role,"Договорились")
        opening_goal = "Осмотрите две улики" if ux else "Осмотрите дом"
        expect(role,lambda s:opening_goal in hdr(s).get("objective",{}).get("fallback",""))
        if activation:
            opening = expect(role, lambda s: s.get("screen") == "none" and hdr(s).get("done") == 0)
            assert hdr(opening)["total"] == 2 and not opening["sense"]["enabled"], opening
            send(role, "shot qp013-hud-accepted")
            reopened = talk(role, "Осмотрите дом")
            assert "Какая дверь?" not in reopened.get("labels", []), reopened
            step("Fresh acceptance closed dialogue, showed 0/2 with senses off, and Velimir reopened the active objective.")
        close(role)
        send(role,"senses true")
    def clues(role):
        if role == "host":
            walk(role,(16.4,10.70),(14.45,10.70))
            clue(role,(14,3,9))
            expect(role,lambda s:hdr(s).get("done")==1)
            time.sleep(.45)
            clue(role,(14,3,9))
            assert hdr(send(role))["done"]==1
            walk(role,(16.4,10.70),(16.4,13.45))
        elif not ux_resume:
            clue(role,(14,3,14))
            expect(role,lambda s:hdr(s).get("done")==1)
            if activation:
                send(role, "shot qp013-hud-one-clue")
                send(role, "qp013_hud true")
                send(role, "qp013_journal")
                journal = expect(role, lambda s: "1/2" in s.get("body", "") and s.get("screen") == "DialogueScreen")
                assert ("Осмотрите две улики" if ux else "Осмотрите дом") in journal["body"], journal
                send(role, "shot qp013-journal-hidden-hud")
                close(role)
                send(role, "qp013_hud false")
        walk(role,(16.4,13.45),(12.45,13.45),(12.45,14.55))
        if ux:
            aim(role,10,4,14)
            drawing = expect(role, lambda s: (target_for(s, (10,4,14), "inspect") or {}).get("outline"))
            assert target_for(drawing, (15,4,7)) is None
            assert any(row["model"] == "drawing" for row in drawing["sense"]["questProps"])
            send(role, "shot qp013-drawing-sense")
            send(role, "senses false")
            expect(role, lambda s: not s["sense"]["enabled"])
            send(role, "shot qp013-drawing-normal")
            send(role, "senses true")
            expect(role, lambda s: s["sense"]["enabled"])
        clue(role,(10,4,14))
        expect(role,lambda s:hdr(s).get("done")==2)
        if ux:
            expect(role, lambda s: not (target_for(s, (10,4,14)) or {}).get("outline"))
        if activation:
            goal = hdr(send(role))
            assert ("Расскажите Велимиру" if ux else "Рассказать Велимиру") in goal["objective"]["fallback"] and not goal["showProgress"], goal
            send(role, "shot qp013-hud-return")
        step(f"{role} credited its pair of clues.")
        walk(role,(12.45,13.45),(16.4,13.45),(16.4,13.65))
        talk(role)
        select(role,"Рассказать Велимиру")
        select(role,"Мне нужен ключ от спальни")
        select(role,"Открою аккуратно")
        select(role,"Я открою")
        close(role)
        walk(role,(16.4,10.70),(14.45,10.70))
    def bedroom(role, first_open):
        if not ux or first_open:
            use(role,(14,4 if activation else 3,9))
            expect(role,lambda s:hdr(s).get("total")==2)
            if first_open and not ux:
                use(role,(14,3,9))
        else:
            # The host left the shared physical door open. The guest opens it after gaining its own permission.
            use(role,(14,4,9))
            expect(role, lambda s: sample_door(role)["sampleOpen"] is False)
            use(role,(14,4,9))
        if ux:
            assert sample_door(role)["sampleOpen"] is True
            send(role, "shot qp013-door-open")
        walk(role,(14.45,8.45),(14.45,7.95))
        clue(role,(15,4,7))
        expect(role,lambda s:hdr(s).get("done")==1)
        send(role, "shot qp01-bedroom")
        walk(role,(12.4,8.4))
        use(role,(11,3,7),"О поминальном фитиле")
        walk(role,(14.45,8.45),(14.45,10.72),(16.4,10.72),(16.4,13.65))
    def reveal(role, branch):
        talk(role,"Вы видели")
        select(role,"Расскажите о болезни")
        select(role,"А лекарка Зоряна")
        select(role,"Что говорили соседям")
        select(role,"Зоряна не брала денег")
        select(role,"Вы погубили её имя")
        select(role,"Вы ещё можете сказать правду")
        select(role,"Да. Но решать вам")
        select(role,"Напишите свидетельство" if branch=="a" else "Не станем предавать")
        select(role,"Пишите." if branch=="a" else "Пойдём к двери")
        select(role,"Подпишите" if branch=="a" else "Уничтожьте черновик")
        select(role,"Развяжем")
        close(role)
    def wick(role):
        walk(role,(16.4,10.72),(14.45,10.72),(14.45,8.45),(14.45,7.95))
        if ux:
            send(role, "senses true")
            aim(role,15,4,7)
            before = expect(role, lambda s: (target_for(s, (15,4,7), "untie") or {}).get("outline"))
            assert target_for(before, (15,4,7), "untie")["sneak"]
            assert "Shift + ПКМ" in hdr(before)["objective"]["fallback"]
            send(role, "shot qp013-wick-active")
            send(role, "block")
            time.sleep(.5)
            assert "Shift + ПКМ" in hdr(send(role))["objective"]["fallback"]
            send(role, "qp013_duck true")
            expect(role, lambda s:s["sneaking"])
            use(role, (15,4,7))
            send(role, "qp013_duck false")
            expect(role, lambda s: not target_for(s, (15,4,7), "untie"))
            send(role, "shot qp013-wick-complete")
        else:
            use(role,(15,4,7))
        walk(role,(14.45,8.45),(14.45,10.72),(16.4,10.72),(16.4,13.65))
    def host_final():
        talk("host","Я всю жизнь")
        select("host","Вы можете сказать правду теперь")
        select("host","Берегите себя")
        select("host","Прощайте, Велимир")
        expect("host",lambda s:s["crowns"]==22)
        select("host","Свидетельство Велимира")
        expect("host",lambda s:s.get("noteTitle")=="Свидетельство Велимира")
        send("host", "shot qp01-testimony")
        close("host")
        talk("host","Свидетельство написано")
        assert send("host")["crowns"]==22
        close("host")

    def finish_guest():
        bedroom("guest",False)
        reveal("guest","b")
        if ux_resume:
            send("host", "quest_command time set midnight")
            time.sleep(.8)
        wick("guest")
        walk("guest",(16.54,11.52),(19.12,11.52),(22.55,11.55),(22.55,20.52),(7.3,20.52),(6.3,19.6))
        use("guest",(5,1,19))
        step("The second client reached Mila's grave on foot and used the memorial.")
        send("guest", "shot qp01-grave")
        walk("guest",(7.3,20.52),(22.55,20.52),(22.55,11.55),(19.12,11.52),(16.55,11.52),(16.55,13.65))
        talk("guest","Здесь Мила")
        select("guest","Вы наконец можете попрощаться")
        select("guest","Прощайте")
        select("guest","Пусть здесь будет тихо")
        expect("guest",lambda s:s["crowns"]==18)
        send("guest", "shot qp01-silence")
        assert send("host")["crowns"]==22
        step("The second client completed the independent silent ending and received exactly 18 crowns.")
        close("guest")
        talk("guest")
        assert send("guest")["crowns"] == 18
        close("guest")
        step("Repeated conversations kept the two independent rewards at 22 and 18 crowns.")

    if "--qp013-ux-frame" in sys.argv:
        expect("guest", lambda s: hdr(s).get("done") == 2, seconds=30)
        walk("guest",(16.4,13.45),(12.45,13.45),(12.45,14.55))
        aim("guest",10,4,14)
        send("guest", "shot qp013-drawing-normal")
        send("guest", "senses true")
        expect("guest", lambda s: (target_for(s, (10,4,14), "inspect") or {}).get("outline"))
        send("guest", "shot qp013-drawing-sense")
        clue("guest", (10,4,14))
        expect("guest", lambda s: not (target_for(s, (10,4,14)) or {}).get("outline"))
        step("The family drawing rendered with the final frame-aligned contour. It stopped glowing after inspection.")
        return

    if ux_resume:
        saved = expect("guest", lambda s: hdr(s).get("done") == 2, seconds=30)
        assert saved["crowns"] == 0 and send("host")["crowns"] == 22
        walk("guest", (16.4,10.72),(14.45,10.72),(14.45,8.45))
        assert not send("guest")["sense"]["enabled"]
        use("guest",(14,4,9))
        time.sleep(.4)
        assert sample_door("guest")["sampleOpen"] is True and hdr(send("guest"))["done"] == 2
        send("guest", "shot qp013-lock-from-bedroom")
        walk("guest",(14.45,10.72),(16.4,10.72),(16.4,13.65))
        step("An ordinary right-click from inside the bedroom was denied for the player without a key.")
        send("guest", "senses true")
        expect("guest", lambda s: s["sense"]["enabled"])
        clues("guest")
        finish_guest()
        return

    if "--wb02-dialogue-at" in sys.argv:
        index = sys.argv.index("--wb02-dialogue-at")
        ORIGIN = tuple(map(int, sys.argv[index+1:index+4]))
        labels = {"host": "Кто ещё живёт в доме?", "guest": "Почему не позвали соседей?"}
        for role, question in labels.items():
            setup(role, 16.55, 3, 13.65)
            page = talk(role)
            assert not any(page["readOptions"])
            select(role, question)
            expect(role, lambda state: state.get("body") and state["body"] != page["body"])
            close(role)
            page = talk(role)
            assert page["readOptions"] == [label == question for label in page["labels"]]
            send(role, "shot wb02-dialogue-" + role)
            close(role)
        send("guest", "disconnect")
        send("host", "restart", seconds=105)
        wait(lambda: (root / "host.ready").read_text() == "reopened", 105)
        for role, question in labels.items():
            setup(role, 16.55, 3, 13.65)
            page = talk(role)
            assert page["readOptions"] == [label == question for label in page["labels"]]
            close(role)
        step("Personal reply history persisted for both players across a server restart.")
        return

    if repaired:
        first = talk("host")
        if not first.get("labels"):
            time.sleep(1.8)
            first = talk("host")
        assert "Какая дверь?" in first.get("labels", []), first
        guide = first["storyNpcs"][PROFILE]
        assert (guide["x"], guide["z"]) == (63.5, 63.5), guide
        take("host")
        walk("host", (16.4,10.70), (14.45,10.70))
        clue("host", (14,3,9))
        expect("host", lambda s: hdr(s).get("done") == 1)
        step("The original failed production save was copied, repaired in place with its existing NPC, and credited the first real clue.")
        return

    if "--qe-stability-client" in sys.argv:
        def log():
            return (root / "host.log").read_text(encoding="utf-8", errors="replace")
        site = "last_candle_site:velimir_cottage"
        command = lambda cmd: send("host", "quest_command " + cmd)
        def found():
            match = re.search(r"Quest site " + site + r" installed at (-?\d+), (-?\d+), (-?\d+)\.", log())
            return tuple(map(int, match.groups())) if match else None
        if "--qe-stability-override" in sys.argv:
            x, z = -1275, 111
            send("host", f"qp01_explore QuestHost {x-5} {z+12}", seconds=45)
            command("gamerule drowningDamage false")
            command("gamerule fallDamage false")
            command("gamerule doMobSpawning false")
            command("time set day")
            command("forceload add -1280 64 -1185 143")
            command(f'setblock {x-1} 66 {z+11} minecraft:barrel{{Items:[{{Slot:0b,id:"minecraft:bread",count:7}}]}}')
            preview = f"execute positioned {x} 150 {z} run wbsite preview {site} force"
            def token_after(previous=None):
                matches = re.findall(r"Audit: ([a-f0-9-]{36})\.txt", log())
                return next((token for token in reversed(matches) if token != previous), None)
            command(preview)
            token = wait(token_after, 25)
            audit = next((root / "host" / "saves").glob(f"*/witchersbestiary-quest-site-audit/{token}.txt"))
            lines = audit.read_text(encoding="utf-8")
            assert "OPERATOR_FORCE" in lines and "FOUNDATION" in lines
            edit = re.search(r"^STRUCTURE (-?\d+), (-?\d+), (-?\d+) Block\{(minecraft:(?:air|dirt|grass_block))\}(\[[^]]+\])? ->", lines, re.MULTILINE)
            assert edit, lines[:500]
            px, py, pz, block, properties = edit.groups()
            command(f"setblock {px} {py} {pz} minecraft:glass")
            command("wbsite confirm " + token)
            wait(lambda: "STALE_PLAN" in log(), 20)
            command(f"setblock {px} {py} {pz} {block}{properties or ''}")
            command(preview)
            fresh = wait(lambda: token_after(token), 25)
            command("wbsite confirm " + fresh)
            ORIGIN = wait(found, 55)
            command("wbsite confirm " + fresh)
            wait(lambda: "Preview missing, expired or confirmation token differs" in log(), 15)
            command(f"data get block {x-1} 66 {z+11} Items")
            wait(lambda: re.search(r'count: 7.*minecraft:bread', log()), 15)
            step("Force preview used the selected X/Z, rejected a stale snapshot, and preserved a neighboring barrel.", ORIGIN)
        elif "--qe-stability-admin" in sys.argv:
            # These are ordinary seed-239 positions, not a flattened fixture.
            for x, z in ((75, -43), (-1265, 90), (588, 348), (320, 320)):
                send("host", f"qp01_explore QuestHost {x} {z}", seconds=45)
                time.sleep(5)
                command(f"wbsite find {site}")
                try:
                    wait(lambda: "Found " in log(), 8)
                    break
                except TimeoutError:
                    continue
            else:
                raise AssertionError("No administrator candidate found")
            wait(lambda: "Run /wbsite preview" in log(), 12)
            command(f"wbsite preview {site}")
            token = wait(lambda: re.search(r"Audit: ([0-9a-f-]{36})\.txt", log()), 12).group(1)
            command("wbsite confirm " + token)
            ORIGIN = wait(found, 60)
        else:
            command("gamerule drowningDamage false")
            command("gamerule fallDamage false")
            command("gamerule doImmediateRespawn true")
            command("locate biome biomesoplenty:prairie")
            prairie = wait(lambda: re.search(r"biomesoplenty:prairie.*?\[(-?\d+), [^,]+, (-?\d+)\]", log()), 25)
            x, z = map(int, prairie.groups())
            for dx, dz in ((0, 0), (80, 0), (0, 80), (-80, 0), (0, -80)):
                send("host", f"qp01_explore QuestHost {x + dx} {z + dz}", seconds=45)
                try:
                    ORIGIN = wait(found, 35)
                    break
                except TimeoutError:
                    pass
            else:
                raise AssertionError("Discovery produced no site near the located prairie")
        step("Installed in the Overworld with BOP loaded.", ORIGIN)
        camera("host", ORIGIN[0] + 21.5, ORIGIN[1] + 1, ORIGIN[2] + 11.5)
        walk("host", (19.12, 11.52))
        use("host", (17, 3, 11))
        walk("host", (16.55, 11.52), (16.55, 13.65))
        intro = talk("host")
        assert intro["storyNpcs"][PROFILE]
        close("host")
        send("host", "shot qe-stability-cottage")
        command("wbsite status")
        command(f"wbsite install {site}")
        wait(lambda: "already installed" in log() or "SITE_ALREADY_EXISTS" in log(), 15)
        send("host", "restart", seconds=105)
        wait(lambda: (root / "host.ready").exists() and (root / "host.ready").read_text() == "reopened", 105)
        camera("host", ORIGIN[0] + 16.55, ORIGIN[1] + 3, ORIGIN[2] + 13.65)
        expect("host", lambda state: PROFILE in state.get("storyNpcs", {}), seconds=35)
        command("wbsite status")
        step("Walked through the entrance, opened Velimir’s dialogue, refused a duplicate and reopened the saved world.")
        return

    if natural:
        def command(args):
            send("host", "quest_command " + args)

        def host_log():
            return (root / "host.log").read_text(encoding="utf-8", errors="replace")

        def found():
            match = re.search(r"Quest site last_candle_site:velimir_cottage installed at (-?\d+), (-?\d+), (-?\d+)\.", host_log())
            return tuple(map(int, match.groups())) if match else None
        mode = next((name for name in ("--qp01-terrain-at", "--qp01-prepare-old", "--qp01-old", "--qp01-force-at")
                     if name in sys.argv), None)
        if mode:
            at = sys.argv.index(mode)
            x, y, z = map(int, sys.argv[at+1:at+4])
            send("host", f"qp01_explore QuestHost {x+30} {z+11}", seconds=45)
            time.sleep(3)
            if mode == "--qp01-prepare-old":
                command(f'setblock {x+36} {y} {z+10} minecraft:barrel{{Items:[{{Slot:0b,id:"minecraft:bread",count:7}}]}}')
                command(f"data get block {x+36} {y} {z+10} Items")
                wait(lambda: re.search(r"minecraft:bread.*count\s*:\s*7|count\s*:\s*7.*minecraft:bread", host_log()), 20)
                step("Prepared existing chunks and a private sentinel barrel in an isolated old-world fixture.", (x,y,z))
                return
            if mode == "--qp01-terrain-at":
                command(f"forceload add {x} {z} {x+26} {z+23}")
                for _ in range(8):
                    command(f"execute positioned {x} {y} {z} run wbsite check last_candle_site:velimir_cottage terrain_fit")
                    try:
                        wait(lambda: "Site is clear at" in host_log(), 4)
                        break
                    except TimeoutError:
                        continue
                else:
                    raise AssertionError("Terrain fit preflight did not approve the loaded plot")
                command(f"execute positioned {x} {y} {z} run wbsite install last_candle_site:velimir_cottage terrain_fit")
            if mode == "--qp01-force-at":
                prefix = f"execute positioned {x} {y} {z} run wbsite"
                command(f"setblock {x+1} {y} {z} minecraft:short_grass")
                command(f"{prefix} check last_candle_site:velimir_cottage")
                wait(lambda: "Site is clear at" in host_log(), 15)
                command(f"setblock {x} {y} {z} minecraft:diamond_block")
                command(f"{prefix} check last_candle_site:velimir_cottage")
                wait(lambda: "Obstruction minecraft:diamond_block" in host_log(), 15)
                def previews():
                    return re.findall(r"Audit: ([0-9a-f-]{36})\.txt", host_log())
                command(f"{prefix} preview last_candle_site:velimir_cottage")
                first = wait(previews, 15)[0]
                command("wbsite cancel")
                command("wbsite confirm " + first)
                wait(lambda: "Preview missing, expired or confirmation token differs." in host_log(), 15)
                assert send("host", f"sample_block {x} {y} {z}")["sampleBlock"] == "minecraft:diamond_block"
                command(f"{prefix} preview last_candle_site:velimir_cottage")
                second = wait(lambda: next((token for token in previews() if token != first), None), 15)
                command("wbsite confirm " + second)
                step("SAFE preview accepted vegetation, refused a protected obstruction, and FORCE required a fresh confirmation token.")
            ORIGIN = wait(found, 40)
            if mode == "--qp01-terrain-at":
                command(f"forceload remove {x} {z} {x+26} {z+23}")
            step("The recorded site was placed on the ordinary Overworld surface.", ORIGIN)
            if mode == "--qp01-old":
                command(f"data get block {x+36} {y} {z+10} Items")
                wait(lambda: re.search(r"minecraft:bread.*count\s*:\s*7|count\s*:\s*7.*minecraft:bread", host_log()), 20)
                step("The existing-world sentinel barrel retained its seven bread.")
        else:
            targets = ((75,-43), (588,348), (-1265,90), (320,320), (512,320), (320,512), (-320,320), (-512,512), (640,-512),
                       (-704,-512), (1056,32), (1056,288), (-1280,32), (-1280,-320), (1536,512))
            if "--qp01-target" in sys.argv:
                at = sys.argv.index("--qp01-target")
                targets = tuple(dict.fromkeys((tuple(map(int, sys.argv[at + 1:at + 3])), (75, -43), (-1265,90))))
            for x, z in targets:
                send("host", f"qp01_explore QuestHost {x} {z}", seconds=45)
                for dx in (12, 24, 36):
                    send("host", f"qp01_walk {x + dx} {z + .5}")
                    expect("host", lambda s: not s.get("walking"), seconds=14)
                    if found():
                        break
                if not found():
                    try:
                        wait(found, 50 if "--qp01-target" in sys.argv else 21)
                    except TimeoutError:
                        pass
                if found():
                    break
            ORIGIN = found()
            assert ORIGIN, "No natural site found along the explored route"
            step("A cottage was generated through chunk discovery while exploring a new Survival world.", ORIGIN)

    if qp014:
        def read_flag(state, label):
            return state["readOptions"][next(i for i, option in enumerate(state["labels"]) if label in option)]

        def room(role):
            walk(role,(21.5,11.52),(19.12,11.52),(16.55,11.52),(16.55,13.65))

        label = "Кто ещё живёт в доме?"
        other_label = "Почему не позвали соседей?"

        def explore_upper(at_workshop=False):
            if "--qp014-attic-only" not in sys.argv:
                if not at_workshop:
                    walk("host",(16.4,10.70),(13.15,10.52),(10.62,10.52),(10.55,12.45),(13.45,12.45))
                    assert abs(send("host")["y"]-(ORIGIN[1]+8)) < .15
                    use("host",(13,8,13))
                walk("host",(13.45,14.45),(11.5,14.45),(11.5,15.45))
                first = barrel("host", (10,8,16))
                send("host", "shot qp014-workshop-loot")
                send("host", "qp01_take_loot")
                expect("host",lambda s:s.get("loot")=={})
                close("host")
                use("host",(12,8,15))
                send("host","shot qp014-workshop")
                walk("host",(11.5,14.45),(13.43,14.45),(13.43,12.45),(14.42,12.45))
                use("host",(15,8,12))
                walk("host",(17.52,12.5))
                step("Reached the workshop on foot, read the notebook and emptied the wax barrel.", first)
            walk("host",(18.48,12.5),(18.48,11.5),(13.48,11.5))
            assert abs(send("host")["y"]-(ORIGIN[1]+12)) < .15
            walk("host",(11.5,11.5))
            use("host",(11,12,12))
            send("host","shot qp014-toy")
            stash = barrel("host",(11,12,10))
            assert stash.get("witchersbestiary:witcher_crown")==2, stash
            send("host","shot qp014-attic-stash")
            send("host","qp01_take_loot")
            expect("host",lambda s:s.get("loot")=={})
            close("host")
            step("Walked upstairs to the attic, examined the toy and emptied the stash.", stash)

            send("guest","disconnect")
            send("host","restart",seconds=105)
            wait(lambda:(root/"host.ready").exists() and (root/"host.ready").read_text()=="reopened",105)
            expect("host",lambda s:s.get("skillsIntegrated") and s.get("skillShared",0)&1,seconds=40)
            barrel("host",(11,12,10),empty=True)
            close("host")
            assert send("host")["crowns"]==24
            send("guest",seconds=45)
            setup("guest",16.55,3,13.65)
            select_guest = talk("guest")
            assert not read_flag(select_guest,label)
            assert read_flag(select_guest,"Почему не позвали соседей?")
            close("guest")
            setup("guest", 11.5,12,11.5)
            barrel("guest",(11,12,10),empty=True)
            close("guest")
            step("After restart the purchased skill remained, the stash stayed empty and the guest's history remained independent.")

        if {"--qp014-house-only", "--qp014-attic-only"} & set(sys.argv):
            state = send("host")
            assert state["crowns"] == 22 and abs(state["y"]-(ORIGIN[1]+8)) < .2, state
            explore_upper(at_workshop=True)
            return

        setup("host",21.5,1,11.5)
        if not qp014_resume:
            entry("host")
            assert not read_flag(talk("host"), label)
            select("host", label)
            expect("host", lambda s:"Один живу" in s.get("body",""))
            close("host")
            assert read_flag(talk("host"), label)
            send("host", "shot qp014-dialogue-read")
            select("host", label)
            expect("host", lambda s:"Один живу" in s.get("body",""))
            close("host")
        else:
            room("host")
            assert read_flag(talk("host"), label)
            close("host")
            step("The host's read marker survived reopening the same saved world.")

        setup("guest",21.5,1,13.5)
        room("guest")
        if "--qp014-old-skills" in sys.argv or qp014_resume:
            expect("guest", lambda s:s.get("skillsIntegrated") and s.get("skillShared",0)&1)
            step("The guest's original Sign Reforged save still loaded its unlocked passive.")
        guest_menu = talk("guest")
        assert not read_flag(guest_menu, label)
        if qp014_resume:
            assert read_flag(guest_menu, other_label)
        else:
            select("guest", other_label)
            expect("guest", lambda s:"Соседи умеют" in s.get("body",""))
        close("guest")
        walk("guest",(16.55,11.52),(19.12,11.52),(21.5,11.52))
        step("The two players had independent dialogue history.")

        if not send("host").get("learnedSigns") == 31:
            send("host", "qp014_fixture_signs")
        expect("host",lambda s:s.get("skillsIntegrated") and s.get("skillShared",0)&1 and s.get("learnedSigns")==31)
        send("host", "qp014_skills")
        expect("host",lambda s:"Skill" in s.get("screen",""))
        send("host", "shot qp014-skill-tree")
        send("host", "qp014_menu")
        # Fixed-range target on an isolated test-only platform clear of the cottage and sentinel.
        x, y, z = (ORIGIN[0]+33, ORIGIN[1]+7, ORIGIN[2]+5)
        send("host", f"quest_command fill {x} {y} {z} {x+5} {y} {z+2} minecraft:stone")
        setup("host",33.5,8,5.5)
        send("host", "quest_command time set midnight")
        tx, ty, tz = x+2.75, y+1, z+.5
        send("host", f'quest_command summon minecraft:zombie {tx} {ty} {tz} {{PersistenceRequired:1b,Tags:["qp014_target"]}}')
        send("host", "quest_command effect give @e[tag=qp014_target] minecraft:slowness 45 127 true")
        for sign in (4,0,1,2,3):
            send("host", f"qp01_look {tx} {ty+1.62} {tz}")
            send("host", "qp014_cast_prepare")
            send("host", f"qp014_cast {sign}")
            expect("host", lambda s: s["signCooldowns"][sign] > 0)
            step("Accepted native sign cast.", sign)
        step("The actual skill screen opened and the server accepted casts of all five signs.")
        send("host", "quest_command time set day")
        setup("host",21.5,1,11.5)
        room("host")
        take("host")
        clues("host")
        bedroom("host", True)
        reveal("host", "a")
        wick("host")
        host_final()
        step("Testimony passed through the original gameplay with 22 crowns and no repeat payout.")

        explore_upper()
        return

    if not activation:
        setup("host",21.5,1,11.5)
    if not limited:
        setup("guest",21.5,1,13.5)
    if activation:
        expect("host", lambda s: ("Откройте дверь спальни" if ux else "Откройте спальню") in hdr(s).get("objective", {}).get("fallback", ""), seconds=25)
        walk("host", (16.4,10.70), (16.4,13.65))
        again = talk("host", "Ключ у вас")
        assert not again.get("labels"), again
        close("host")
        send("host", "senses true")
        walk("host", (16.4,10.70), (14.45,10.70))
        step("The copied QP-01.2 player resumed at the bedroom with the original key and two saved clues.")
    else:
        entry("host")
    step("The host reached the living room on foot.", {k: send("host")[k] for k in ("x", "y", "z")})
    send("host", f"qp01_look {ORIGIN[0] + 15.5} {ORIGIN[1] + 4.3} {ORIGIN[2] + 15.5}")
    send("host", "shot qp01-velimir")
    if not activation:
        intro=talk("host")
        if not intro.get("labels"):
            for _ in range(4):
                time.sleep(.8)
                intro=talk("host")
                if intro.get("labels"):
                    break
            assert "Какая дверь?" in intro.get("labels", []), intro
        step("The host walked from the yard and opened Velimir's authored introduction.",intro.get("labels"))
    if hotfix:
        close("host")
        walk("host", (16.4,13.45), (12.45,13.45), (12.45,14.55))
        original_loot = barrel("host", (12,3,16))
        send("host", "qp01_take_loot")
        expect("host", lambda s: s.get("loot") == {})
        close("host")
        walk("host", (12.45,13.45), (16.4,13.45), (16.4,13.65))
        step("Opened and emptied the supplies barrel through normal Survival input.", original_loot)
    if not activation:
        take("host")
    if limited:
        clues("host")
        step("Velimir offered the real prologue and credited distinct clues in this placement mode.")
        return
    assert not hdr(send("guest"))
    if not activation:
        clues("host")
    if ux:
        setup("guest", 14.45, 3, 10.75)
        locked_door("guest")
        setup("guest", 21.5, 1, 13.5)
        step("Guest without a run could not open either half or begin breaking the closed bedroom door.")
    bedroom("host",True)
    step("Two distinct clues, duplicate rejection, bedroom permission and mandatory evidence passed on foot.")
    reveal("host","a")
    send("guest","disconnect")
    send("host","restart",seconds=105)
    wait(lambda:(root/"host.ready").exists() and (root/"host.ready").read_text()=="reopened",105)
    expect("host",lambda s:"Развяжите" in hdr(s).get("objective",{}).get("fallback",""),seconds=35)
    if hotfix:
        walk("host", (16.4,13.45), (12.45,13.45), (12.45,14.55))
        barrel("host", (12,3,16), empty=True)
        close("host")
        walk("host", (12.45,13.45), (16.4,13.45), (16.4,13.65))
        step("The emptied supplies barrel stayed empty after reopening the world.")
    wick("host")
    host_final()
    step("The committed testimony branch survived reopening and paid exactly 22 crowns.")
    send("guest",seconds=45)
    # The outer door is still open from the host. The guest follows the same entry without toggling it.
    walk("guest",(21.5,11.5),(19.12,11.52),(16.55,11.52),(16.55,13.65))
    take("guest")
    if ux:
        walk("guest", (16.4,10.72),(14.45,10.72),(14.45,8.45),(14.45,7.95))
        aim("guest",15,4,7)
        early = send("guest")
        assert target_for(early, (15,4,7)) is None
        send("guest", "block")
        assert hdr(send("guest"))["done"] == 0
        walk("guest",(14.45,8.45))
        send("guest", "senses false")
        expect("guest", lambda s: not s["sense"]["enabled"])
        use("guest",(14,4,9))
        assert sample_door("guest")["sampleOpen"] is True and hdr(send("guest"))["done"] == 0
        send("guest", "senses true")
        expect("guest", lambda s: s["sense"]["enabled"])
        walk("guest",(14.45,10.72),(16.4,10.72),(16.4,13.65))
        step("Through the shared open door, the guest could neither activate the future wick nor operate the door from the bedroom.")
    clues("guest")
    finish_guest()
