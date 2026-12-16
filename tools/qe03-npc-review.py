import contextlib, json, pathlib, shutil, socket, subprocess, time

build=pathlib.Path("build").resolve()
import tempfile
root=pathlib.Path(tempfile.mkdtemp(prefix="qe03-native-",dir=build))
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
    if role=="host":
        folder=cwd/"config/witchersbestiary"
        (folder/"npcs").mkdir(parents=True)
        for example in ("halvar", "vesna"):
            shutil.copyfile(f"docs/quest-engine/examples/{example}.npc.json", folder/"npcs"/f"{example}.json")
    jvm=launch["jvm"]+[f"-Dfabric.dli.config={pathlib.Path('.gradle/loom-cache/launch.cfg').resolve()}",
        "-Dfabric.dli.env=client","-Dfabric.dli.main=net.fabricmc.loader.impl.launch.knot.KnotClient",
        f"-Dwitchersbestiary.qe02Review={role}",f"-Dwitchersbestiary.qe02ReviewDir={root}",
        f"-Dwitchersbestiary.qe02ReviewPort={port}", "-Dwitchersbestiary.qe03Review=true", "-Xmx1200m"]
    args=jvm+["-classpath",launch["classpath"],launch["main"],"--username",name,"--width","1056","--height","816"]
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


def camera(role, x, z, yaw=180, pitch=9):
    name = "QuestHost" if role == "host" else "QuestGuest"
    send("host", f"camera {name} {x} -60 {z} {yaw} {pitch}")
    time.sleep(.42)


def motion(role, name):
    return expect(role, lambda state: "animation.story_npc." + name in state.get("motions", []), seconds=18)


profiles = ("witchersbestiary:edmund", "witchersbestiary:mirta", "example:halvar", "example:vesna")
try:
    start("host", "QuestHost")
    start("guest", "QuestGuest")
    wait(lambda: (root / "host.ready").exists(), 110)
    send("guest", seconds=45)
    camera("host", 0, 7)
    camera("guest", .03, 1)
    a = expect("host", lambda state: all(profile in state.get("storyNpcs", {}) for profile in profiles))
    b = expect("guest", lambda state: all(profile in state.get("storyNpcs", {}) for profile in profiles))
    for profile in profiles:
        assert a["storyNpcs"][profile]["appearance"] == b["storyNpcs"][profile]["appearance"], profile
        assert a["storyNpcs"][profile]["uuid"] == b["storyNpcs"][profile]["uuid"], profile
    assert {a["storyNpcs"][profile]["appearance"]["face"] for profile in profiles} == {
        "male_01", "male_02", "female_01", "female_02"
    }
    step("Both clients match all four faces, tracked variants, and entity UUIDs")
    send("host", "shot lineup")
    for label, x in (("halvar", -3.65), ("edmund", -1.25), ("mirta", 1.25), ("vesna", 3.65)):
        camera("host", x-.21, 3.0, 185, 11)
        send("host", "shot " + label)

    camera("host", -1.25, 2.55)
    camera("guest", -.12, 1.90, 143)
    send("host", "story_look wb_edmund")
    send("host", "talk witchersbestiary:edmund")
    send("guest", "talk witchersbestiary:edmund")
    a = expect("host", lambda state: state.get("enabled") == 2)
    b = expect("guest", lambda state: state.get("enabled") == 2)
    assert a["session"] != b["session"] and a["speaker"] == b["speaker"] and a["speaker"] in ("Edmund", "\u042d\u0434\u043c\u0443\u043d\u0434")
    send("host", "shot dialogue")
    motion("guest", "greet")
    motion("guest", "talk")
    send("host", "select 0")
    expect("host", lambda state: state.get("enabled") == 1)
    send("host", "select 0")
    expect("host", lambda state: state.get("options") == 2 and state.get("enabled") == 0)
    send("guest", "select 0")
    expect("guest", lambda state: state.get("options") == 0)

    send("host", "close")
    send("host", "kill QuestHost zombie")
    send("host", "talk witchersbestiary:edmund")
    expect("host", lambda state: state.get("enabled") == 2 and state.get("page") == 1)
    send("host", "select 0")
    expect("host", lambda state: state.get("enabled") == 2 and state.get("page") == 2)
    send("host", "select 0")
    expect("host", lambda state: state.get("enabled") == 1)
    send("host", "select 0")
    expect("host", lambda state: state["crowns"] == 12)
    send("host", "close")
    send("guest", "close")
    send("guest", "talk witchersbestiary:edmund")
    expect("guest", lambda state: state.get("enabled") == 2)
    send("guest", "select 0")
    expect("guest", lambda state: state.get("enabled") == 1)
    send("guest", "select 0")
    expect("guest", lambda state: state.get("options") == 2 and state.get("enabled") == 0)
    send("guest", "close")
    send("host", "kill QuestGuest zombie")
    send("guest", "talk witchersbestiary:edmund")
    expect("guest", lambda state: state.get("enabled") == 2 and state.get("page") == 1)
    send("guest", "select 0")
    expect("guest", lambda state: state.get("enabled") == 2 and state.get("page") == 2)
    send("guest", "select 1")
    expect("guest", lambda state: state.get("enabled") == 1)
    send("guest", "select 0")
    expect("guest", lambda state: state["crowns"] == 8)
    send("guest", "close")
    step("Two native conversations, exclusive lock, separate endings and payouts (12, 8)")

    for gesture in ("think", "surprise", "disagree"):
        send("host", "story_gesture wb_edmund " + gesture)
        motion("host", gesture)
        if gesture == "think":
            send("host", "shot thinking")
        time.sleep(1)
    camera("host", -3.65, 6)
    send("host", "story_walk wb_halvar")
    motion("host", "walk")
    send("host", "shot walking")
    motion("host", "idle")
    expect("host", lambda state: state.get("blink") and state.get("headTurn") and state.get("breathRange", 0) > .01)
    step("Native animation controllers: idle, walk, greet, talk, think, surprise, disagree; eye, breath, and head tracks observed")
    sequence += 1
    publish("guest", f"{sequence} disconnect")
    time.sleep(8)
    again = expect("guest", lambda state: all(profile in state.get("storyNpcs", {}) for profile in profiles), seconds=30)
    for profile in profiles:
        assert again["storyNpcs"][profile]["uuid"] == b["storyNpcs"][profile]["uuid"]
        assert again["storyNpcs"][profile]["appearance"] == b["storyNpcs"][profile]["appearance"]
    assert again["crowns"] == 8
    step("Reconnected client retained appearance, UUIDs and crowns")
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
