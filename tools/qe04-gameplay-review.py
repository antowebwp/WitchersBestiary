import contextlib, json, pathlib, os, shutil, socket, subprocess, sys, time, zipfile

build=pathlib.Path("build").resolve()
import tempfile
presentation = "--mill-presentation" in sys.argv
mill = "--mill" in sys.argv or presentation
cooperative_vote = "--cooperative-vote" in sys.argv
cooperative = "--cooperative" in sys.argv or cooperative_vote
summon = "--grave-blade" in sys.argv
bell = "--bell" in sys.argv
external = "--external-pack" in sys.argv
last_candle = "--last-candle" in sys.argv
qp014_review = "--qp014-review" in sys.argv
artifact_root = (pathlib.Path(sys.argv[sys.argv.index("--qp01-artifacts") + 1]).resolve()
                 if "--qp01-artifacts" in sys.argv else None)
dependency_root = (pathlib.Path(sys.argv[sys.argv.index("--qp01-dependencies") + 1]).resolve()
                   if artifact_root else None)
artifact_jar = (pathlib.Path(sys.argv[sys.argv.index("--qp01-jar") + 1]).resolve()
                if artifact_root else None)
legacy_world = (pathlib.Path(sys.argv[sys.argv.index("--qp01-legacy-copy") + 1]).resolve()
                if "--qp01-legacy-copy" in sys.argv else None)
director = "--director" in sys.argv
adaptive = "--adaptive" in sys.argv
adventure = "--adventure" in sys.argv or external or adaptive or director or last_candle
location = "--location" in sys.argv or cooperative or summon or bell or adventure
root=pathlib.Path(tempfile.mkdtemp(prefix="qp01-native-" if last_candle else "qe06d-native-" if director else "qe06c-native-" if adaptive else "qe06b-native-" if external else "qe06a-native-" if adventure else "qe05c-bell-native-" if bell else "qe05d-mill-native-" if presentation else "qe05d-spectral-native-" if summon else "qe05b-native-" if cooperative_vote else "qe05a-native-" if cooperative else "qe04c-native-" if location else "qe04b-native-" if mill else "qe04-native-",dir=build))
print(root,flush=True)
launch=json.loads((build/"qe02-client-launch.json").read_text())
with socket.socket() as s:
    s.bind(("127.0.0.1",0))
    port=s.getsockname()[1]
processes={}
sequence=0

def wait(check, seconds=22):
    deadline=time.monotonic()+seconds
    while time.monotonic()<deadline:
        failure = root / "host.failure"
        if failure.exists():
            raise RuntimeError(failure.read_text(encoding="utf-8"))
        for name, proc in processes.items():
            if proc.poll() is not None:
                raise RuntimeError(f"{name} exited: {proc.returncode}")
        value=check()
        if value: return value
        time.sleep(.12)
    raise TimeoutError("Review step timed out")

def start(role,name):
    cwd=root/role
    cwd.mkdir()
    (cwd/"options.txt").write_text("lang:" + ("ru_ru" if role == "guest" or "--qp013-ux" in sys.argv or qp014_review else "en_us") + "\n", encoding="utf-8")
    if role == "host" and adaptive:
        config = cwd / "config/witchersbestiary"
        source = pathlib.Path("src/main/resources/witchersbestiary/quests")
        quest = json.loads((source / "roadside_trail.json").read_text(encoding="utf-8"))
        npc = json.loads((source / "roadside_guide.npc.json").read_text(encoding="utf-8"))
        quest["id"] = npc["quest"] = "adaptive_demo:trail"
        quest["access"]["lock"] = quest["id"]
        quest["npc"]["tag"] = npc["tag"] = "wb_adaptive_guide"
        npc["id"] = "adaptive_demo:guide"
        quest["placement"] = {"strategy": "PREPARE_NEAR_NPC", "clearPlants": True, "maxCandidates": 24}
        camp = quest["locations"][1]
        camp["biomes"] = [{"id": "minecraft:the_end"}]
        camp["variants"] = [{"id": "field_camp", "structure": camp["structure"], "biomes": [], "category": "MICRO"}]
        for folder, row in (("quests", quest), ("npcs", npc)):
            (config / folder).mkdir(parents=True)
            (config / folder / "adaptive.json").write_text(json.dumps(row), encoding="utf-8")
    if role == "host" and last_candle:
        save = cwd / "saves/QuestDialogueReview"
        if legacy_world:
            if not legacy_world.is_relative_to(build):
                raise ValueError("Copy an isolated previous test world from build/")
            shutil.copytree(legacy_world, save, ignore=shutil.ignore_patterns("session.lock"))
            if "--qp013-review" in sys.argv and "--qp013-ux" not in sys.argv:
                # Keep the old player's instance and progress, but exercise rebinding its missing scene record.
                (save / "witchersbestiary-quest-scenes").rename(root / "checkpoint-scene-before")
        if "--qp014-old-skills" in sys.argv:
            import hashlib
            import uuid
            import nbtlib
            index = sys.argv.index("--qp014-old-skills")
            source = pathlib.Path(sys.argv[index + 1])
            old_player = sys.argv[index + 2]
            legacy = nbtlib.load(source)["data"]["players"][old_player]["categories"]["witchersbestiary:mastery_of_signs"]
            assert "intensity" in legacy["unlocked_skills"]
            player = str(uuid.UUID(bytes=hashlib.md5(b"OfflinePlayer:QuestGuest").digest(), version=3))
            data = save / "data" / "puffish_skills.dat"
            if data.exists():
                raise ValueError("Import old test skills into a clean fixture only")
            nbtlib.File({"data": nbtlib.Compound({"players": nbtlib.Compound({player: nbtlib.Compound({
                "categories": nbtlib.Compound({"witchersbestiary:mastery_of_signs": legacy})
            })})}), "DataVersion": nbtlib.Int(3955)}).save(data, gzipped=True)
        pack_dir = save / "datapacks"
        pack_dir.mkdir(parents=True, exist_ok=True)
        story_pack = (artifact_root or build / "qp01") / "witchersbestiary-last-candle.zip"
        site_pack = (artifact_root or build / "qp01/site-with-installer") / "last-candle-private-site.zip"
        shutil.copyfile(story_pack, pack_dir / "last-candle.zip")
        shutil.copyfile(site_pack, pack_dir / "last-candle-site.zip")
        if artifact_root:
            discovery = "--qp01-natural" in sys.argv and not {
                "--qp01-terrain-at", "--qp01-prepare-old", "--qp01-force-at", "--qe-stability-admin", "--qe-stability-override"
            } & set(sys.argv)
            properties = (f"enabled={str(discovery).lower()}\nspacingChunks=4\n"
                          f"allowExistingChunks={str('--qp01-old' in sys.argv).lower()}\n")
            (save / "witchersbestiary-quest-sites.properties").write_text(properties, encoding="ascii")
    if role == "host" and (external or director):
        pack_dir = cwd / "saves/QuestDialogueReview/datapacks"
        pack_dir.mkdir(parents=True)
        filename = "director-stories.zip" if director else "forest-mystery.zip"
        stage = "qe06d-" if director else "qe06b-"
        shutil.copyfile(build / (stage + filename), pack_dir / filename)
    if role == "host" and location and not (summon or bell or adventure):
        folder = cwd / "config/witchersbestiary"
        quest_file, npc_file = (("cooperative_field_trial.json", "field_keeper.npc.json") if cooperative
                                else ("anchored_practice.json", "anchor_keeper.npc.json"))
        for kind, filename in (("quests", quest_file), ("npcs", npc_file)):
            (folder / kind).mkdir(parents=True)
            source = pathlib.Path("docs/quest-engine/examples") / filename
            if cooperative and not cooperative_vote and kind == "quests":
                source = pathlib.Path("src/gametest/resources/quest-fixtures/cooperative_field_trial_qe05a.json")
            shutil.copyfile(source, folder / kind / filename)
    if role=="host" and not mill and not location:
        folder=cwd/"config/witchersbestiary"
        (folder/"npcs").mkdir(parents=True)
        for example in ("halvar", "vesna"):
            shutil.copyfile(f"docs/quest-engine/examples/{example}.npc.json", folder/"npcs"/f"{example}.json")
        (folder/"quests").mkdir()
        sample = json.loads(pathlib.Path("docs/quest-engine/examples/field_practice.json").read_text(encoding="utf-8"))
        for node in sample["nodes"]:
            for entry in node.get("objectives", []) + node.get("onEnter", []):
                if "site" in entry:
                    entry["site"]["y"] = -60
        (folder/"quests/practice.json").write_text(json.dumps(sample),encoding="utf-8")
        profile={"id":"example:practice_topic","entity":"witchersbestiary:story_npc","tag":"wb_edmund",
                 "name":"Field practice","quest":"example:field_practice"}
        (folder/"npcs/practice.json").write_text(json.dumps(profile),encoding="utf-8")
    jvm=launch["jvm"]+[f"-Dfabric.dli.config={pathlib.Path('.gradle/loom-cache/launch.cfg').resolve()}",
        "-Dfabric.dli.env=client","-Dfabric.dli.main=net.fabricmc.loader.impl.launch.knot.KnotClient",
        f"-Dwitchersbestiary.qe02Review={role}",f"-Dwitchersbestiary.qe02ReviewDir={root}",
        f"-Dwitchersbestiary.qe02ReviewPort={port}", "-Dwitchersbestiary.qe03Review=true", "-Dwitchersbestiary.qe04Review=true", "-Xmx1200m"]
    if mill:
        jvm.append("-Dwitchersbestiary.qe04bReview=true")
    if location:
        jvm.append("-Dwitchersbestiary.qe04cReview=true")
    if adventure:
        jvm.append("-Dwitchersbestiary.qe06aReview=true")
    if external:
        jvm.append("-Dwitchersbestiary.qe06bReview=true")
    if last_candle:
        jvm.append("-Dwitchersbestiary.qp01Review=true")
    if "--qp01-flat" in sys.argv:
        jvm.append("-Dwitchersbestiary.qp01Flat=true")
    if "--qp01-natural" in sys.argv:
        jvm.append("-Dwitchersbestiary.qp01Natural=true")
        jvm.append("-Dwb.site.profile=true")
    if legacy_world:
        jvm.append("-Dwitchersbestiary.qp01Legacy=true")
    if director:
        jvm.extend(("-Dwitchersbestiary.qe06dReview=true", "-Dwb.director.profile=true"))
    if adaptive:
        jvm.append("-Dwitchersbestiary.qe06cReview=true")
    if bell:
        jvm.append("-Dwitchersbestiary.qe05cBellReview=true")
    if summon:
        jvm.append("-Dwitchersbestiary.qe05dSummonReview=true")
    args=jvm+["-classpath",launch["classpath"],launch["main"],"--username",name,"--width","1056","--height","816"]
    if artifact_root:
        cache = pathlib.Path.home() / ".gradle/caches"
        minecraft = cache / "fabric-loom/minecraftMaven/net/minecraft"
        intermediaries = [next(minecraft.rglob(pattern)) for pattern in (
            "minecraft-common-intermediary-1.21.1-*.jar", "minecraft-clientonly-intermediary-1.21.1-*.jar")]
        intermediaries.append(next((cache / "modules-2/files-2.1/net.fabricmc/intermediary").rglob("intermediary-1.21.1-v2.jar")))
        libraries = list(intermediaries)
        for item in launch["classpath"].split(os.pathsep):
            path = pathlib.Path(item)
            if not path.is_file() or path.suffix != ".jar" or "remapped_mods" in item or path.name.startswith("minecraft-"):
                continue
            with zipfile.ZipFile(path) as jar:
                if path.name.startswith(("fabric-loader-", "mixinextras-")) or "fabric.mod.json" not in jar.namelist():
                    libraries.append(path)
        (cwd / "mods").mkdir()
        dependencies = [next(dependency_root.glob(pattern)) for pattern in (
            "fabric-api-*.jar", "geckolib-fabric-*.jar", "Patchouli-*.jar", "cascade-fabric-*.jar")]
        if qp014_review or "--qe-stability-client" in sys.argv:
            dependencies.append(next(dependency_root.glob("puffish_skills-0.17.3*.jar")))
            dependencies.extend((build / "sign-skills-compat").glob("cloth-config*.jar"))
        if "--qe-stability-client" in sys.argv:
            dependencies.extend(next(dependency_root.glob(pattern)) for pattern in (
                "BiomesOPlenty-fabric-*.jar", "GlitchCore-fabric-*.jar", "TerraBlender-fabric-*.jar"))
        harness = next((build / "qp012/harness").glob("*-quest-dialogue-review.jar"))
        for artifact in [artifact_jar, harness, *dependencies]:
            shutil.copyfile(artifact, cwd / "mods" / artifact.name)
        launch_config = [line.strip() for line in pathlib.Path(".gradle/loom-cache/launch.cfg").read_text().splitlines()]
        asset_arguments = [value for option in ("--assetIndex", "--assetsDir")
                           for value in (option, launch_config[launch_config.index(option) + 1])]
        launch_properties = [arg for arg in jvm if arg.startswith(("-Dwitchersbestiary", "-Dwb.site.profile", "-Xmx", "-Djava.library.path"))]
        args = launch_properties + ["-Dfabric.development=false", "-classpath",
               os.pathsep.join(str(path) for path in dict.fromkeys(libraries)),
               "net.fabricmc.loader.impl.launch.knot.KnotClient", "--username", name, "--width", "1056",
               "--height", "816", "--accessToken", "0", "--version", "1.21.1", *asset_arguments]
    argfile=root/(role+".args")
    argfile.write_text("\n".join(json.dumps(i,ensure_ascii=False) for i in args), encoding="utf-8")
    with (root/(role+".log")).open("wb") as log:
        processes[role]=subprocess.Popen([launch["java"],"@"+str(argfile)],cwd=cwd,stdout=log,stderr=subprocess.STDOUT)

def publish(role, text):
    path = root / (role + ".command")
    temp = path.with_suffix(".tmp")
    temp.write_text(text, encoding="utf-8")
    for attempt in range(100):
        try:
            temp.replace(path)
            return
        except PermissionError:
            if attempt == 99:
                raise
            time.sleep(.01)

def send(role,cmd="state",seconds=18):
    global sequence
    sequence+=1
    publish(role, f"{sequence} {cmd}")
    def read():
        try:
            value=json.loads((root/(role+".reply")).read_text(encoding="utf-8"))
            if value["nonce"]==sequence: return value
        except (OSError,ValueError): return None
    return wait(read,seconds)

def expect(role, check, seconds=12):
    return wait(lambda: (state if check(state:=send(role)) else None),seconds)

def step(label,value=None):
    print(label, value or "", flush=True)
    with (root/"results.txt").open("a",encoding="utf-8") as f: f.write(f"{label} {value or ''}\n")



def camera(role, x, y, z, yaw=180, pitch=0):
    name = "QuestHost" if role == "host" else "QuestGuest"
    send("host", f"camera {name} {x} {y} {z} {yaw} {pitch}")
    time.sleep(.45)


def open_practice(role):
    camera(role, -1.25, -60, 2.30, 180, 8)
    send(role, "talk witchersbestiary:edmund")
    expect(role, lambda value: value.get("options") == 3)
    send(role, "select 2")
    return expect(role, lambda value: value.get("page") == 2)


def scene(role, x):
    camera(role, x + .5, -60, 2.5, 180, 32)


def clue(role):
    return expect(role, lambda value: value.get("sense", {}).get("point"), seconds=15)["sense"]["point"]["id"]


def review_mill():
    from qe04b_mill_review import review
    review(send, expect, camera, wait, step, root)


try:
    start("host", "QuestHost")
    single_client = last_candle and (
        bool({"--qp01-terrain-at", "--qp01-prepare-old", "--qp01-old", "--qp01-force-at"} & set(sys.argv)) or legacy_world
    ) and "--qp013-review" not in sys.argv and not qp014_review
    single_client = single_client or "--qe-stability-client" in sys.argv
    if not single_client:
        start("guest", "QuestGuest")
    wait(lambda: (root / "host.ready").exists(), 180)
    if not single_client:
        send("guest", seconds=45)
    if presentation:
        from qe05d_mill_review import review
        review(send, expect, camera, wait, step, root)
        sys.exit(0)
    if mill:
        review_mill()
        sys.exit(0)
    if summon:
        from qe05d_summon_review import review
        review(send, expect, camera, wait, step, root)
        sys.exit(0)
    if location:
        if last_candle:
            from qp01_last_candle_review import review
        elif director:
            from qe06d_director_review import review
        elif external:
            from qe06b_pack_review import review
        elif adventure:
            from qe06a_location_review import review
        elif bell:
            from qe05c_bell_review import review
        elif cooperative_vote:
            from qe05b_cooperative_review import review
        elif cooperative:
            from qe05a_cooperative_review import review
        else:
            from qe04c_location_review import review
        if adaptive:
            review(send, expect, camera, wait, step, root, adaptive=True)
        else:
            review(send, expect, camera, wait, step, root)
        sys.exit(0)

    camera("host", -1.25, -60, 2.4, 180, 8)
    camera("guest", -.12, -60, 1.9, 143, 8)
    send("host", "story_look wb_edmund")
    send("host", "talk witchersbestiary:edmund")
    send("guest", "talk witchersbestiary:edmund")
    english = expect("host", lambda value: value.get("options") == 3)
    russian = expect("guest", lambda value: value.get("options") == 3)
    assert english["speaker"] == "Edmund" and russian["speaker"] == "\u042d\u0434\u043c\u0443\u043d\u0434", (english, russian)
    assert english["labels"][0] == "The Missing Hunter" and russian["labels"][0] != english["labels"][0]
    assert english["body"].startswith("Ah, witcher") and russian["body"] != english["body"]
    assert english["session"] != russian["session"]
    send("host", "shot english")
    send("guest", "shot russian")
    expect("host", lambda value: "animation.story_npc.greet" in value.get("motions", []))
    expect("host", lambda value: "animation.story_npc.talk" in value.get("motions", []))
    step("RU and EN resolve the same dialogue independently; first greeting and motions observed")
    send("host", "close")
    send("guest", "close")

    trial = open_practice("guest")
    assert trial["enabled"] == 1 and trial["title"] == "Field practice", trial
    send("guest", "select 0")
    expect("guest", lambda value: value.get("enabled") == 0)
    send("guest", "close")
    verdict = open_practice("host")
    assert verdict["enabled"] == 0 and "Another player" in verdict["body"], verdict
    send("host", "close")

    camera("guest", 1.25, -60, 2.4, 180, 8)
    send("guest", "talk witchersbestiary:mirta")
    expect("guest", lambda value: value.get("screen") == "DialogueScreen")
    send("guest", "close")
    scene("guest", 24)
    send("guest", "block")
    scene("guest", 28)
    send("guest", "block")
    expect("guest", lambda value: value.get("screen") == "NoteScreen")
    send("guest", "shot document")
    send("guest", "close")
    scene("guest", 32)
    send("guest", "senses true")
    first = clue("guest")
    send("guest", "shot clue")
    send("guest", "inspect")
    expect("guest", lambda value: value.get("sense", {}).get("point", {}).get("id") not in (None, first))
    send("guest", "quest_command wbquest pause example:field_practice")
    expect("guest", lambda value: "point" not in value.get("sense", {}))
    send("host", "kill QuestGuest zombie")
    scene("guest", 36)
    sequence += 1
    publish("guest", f"{sequence} disconnect")
    time.sleep(8)
    expect("guest", lambda value: value.get("screen") == "none", seconds=35)
    send("guest", "quest_command wbquest resume example:field_practice")
    scene("guest", 36)
    send("guest", "senses true")
    second = clue("guest")
    assert second != first
    send("guest", "inspect")
    expect("guest", lambda value: "point" not in value.get("sense", {}))
    delay = open_practice("guest")
    assert delay["enabled"] == 0 and "(0/1)" in delay["body"], delay
    send("guest", "close")
    send("host", "kill QuestGuest zombie")

    ready = open_practice("guest")
    assert ready["enabled"] == 1, ready
    send("guest", "select 0")
    expect("guest", lambda value: value.get("enabled") == 0)
    send("guest", "close")
    scene("guest", 40)
    expect("guest", lambda value: value.get("enemyCount") == 1)
    send("host", "kill_bound QuestHost")
    assert send("guest")["enemyCount"] == 1
    send("host", "kill_bound QuestGuest")
    expect("guest", lambda value: value.get("enemyCount") == 0)
    result = open_practice("guest")
    assert result["enabled"] == 1, result
    send("guest", "select 0")
    expect("guest", lambda value: value["crowns"] == 3)
    send("guest", "close")
    send("guest", "quest_command wbquest claim example:field_practice")
    assert send("guest")["crowns"] == 3 and send("host")["crowns"] == 0
    step("Native note, ordered clue, paused relog, bound opponent, two owners isolated, one reward")
finally:
    for role, proc in processes.items():
        if proc.poll() is None:
            sequence += 1
            with contextlib.suppress(OSError):
                publish(role, f"{sequence} stop")
    for proc in processes.values():
        try:
            proc.wait(timeout=8)
        except subprocess.TimeoutExpired:
            proc.terminate()
            proc.wait(timeout=10)
