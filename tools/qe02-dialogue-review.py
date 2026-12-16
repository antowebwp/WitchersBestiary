import contextlib, json, pathlib, shutil, socket, subprocess, time

build=pathlib.Path("build").resolve()
import tempfile
root=pathlib.Path(tempfile.mkdtemp(prefix="qe02-native-",dir=build))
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
        (folder/"quests").mkdir(parents=True)
        (folder/"npcs").mkdir()
        shutil.copyfile("docs/quest-engine/examples/night_watch.json",folder/"quests/night_watch.json")
        # Long-text fixture on the same old quest without modifying its JSON.
        profile={"id":"example:watchman","entity":"minecraft:villager","tag":"wb_night_watch",
                 "name":"Watchkeeper","quest":"example:watch"}
        (folder/"npcs/a-watch.json").write_text(json.dumps(profile))
        profile={"id":"example:stories","entity":"minecraft:villager","tag":"wb_night_watch",
                 "name":"Stories of the Watch","line":"\n".join(f"Night watch, day {day}." for day in range(1, 24))}
        (folder/"npcs/b-stories.json").write_text(json.dumps(profile))
    jvm=launch["jvm"]+[f"-Dfabric.dli.config={pathlib.Path('.gradle/loom-cache/launch.cfg').resolve()}",
        "-Dfabric.dli.env=client","-Dfabric.dli.main=net.fabricmc.loader.impl.launch.knot.KnotClient",
        f"-Dwitchersbestiary.qe02Review={role}",f"-Dwitchersbestiary.qe02ReviewDir={root}",
        f"-Dwitchersbestiary.qe02ReviewPort={port}", "-Xmx1200m"]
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

try:
    start("host","QuestHost"); start("guest","QuestGuest")
    wait(lambda:(root/"host.ready").exists(),105)
    send("guest",seconds=45)
    send("host","teleport QuestHost"); send("host","teleport QuestGuest"); time.sleep(1)
    send("host","trade"); expect("host",lambda v:v.get("screen")=="MerchantScreen")
    send("host","close")
    step("Ordinary right-click opened vanilla trading")
    send("host","talk"); send("guest","talk")
    a=expect("host",lambda v:v.get("enabled")==1)
    b=expect("guest",lambda v:v.get("enabled")==1)
    assert a["session"]!=b["session"] and a["speaker"]==b["speaker"] and a["speaker"] in ("Edmund", "Эдмунд"),(a,b)
    step("Two simultaneous native sessions", (a["session"], b["session"]))
    send("host","select 0"); expect("host",lambda v:v.get("options")==2 and v.get("enabled")==0)
    send("guest","select 0"); expect("guest",lambda v:v.get("page")==2 and v.get("options")==0)
    sequence += 1
    publish("guest", f"{sequence} disconnect")
    time.sleep(8)
    send("guest",seconds=35)
    send("guest","talk"); expect("guest",lambda v:v.get("page")==1 and v.get("options")==0)
    step("Guest reconnected while exclusive lock was held")
    send("host","shot disabled")
    send("host","close"); send("host","kill QuestHost zombie"); send("host","talk")
    expect("host",lambda v:v.get("enabled")==2)
    send("host","select 0"); expect("host",lambda v:v.get("enabled")==1)
    send("host","select 0"); expect("host",lambda v:v["crowns"]==12)
    send("guest","close"); send("guest","talk"); expect("guest",lambda v:v.get("enabled")==1)
    send("guest","select 0"); expect("guest",lambda v:v.get("options")==2)
    send("guest","close"); send("host","kill QuestGuest zombie"); send("guest","talk")
    expect("guest",lambda v:v.get("enabled")==2)
    send("guest","select 1"); expect("guest",lambda v:v.get("enabled")==1)
    send("guest","select 0"); expect("guest",lambda v:v["crowns"]==8)
    step("Native independent endings and crowns", (12,8))
    send("host","close"); send("host","teleport QuestHost watch"); time.sleep(1)
    send("host","talk"); expect("host",lambda v:v.get("enabled")==2)
    send("host","select 1"); expect("host",lambda v:v.get("speaker")=="Stories of the Watch")
    send("host","scale 3"); send("host","scroll"); expect("host",lambda v:v.get("scroll",0)>0 and v.get("guiScale")==3)
    time.sleep(.3); send("host","shot long-scale3")
    send("host","scale 2"); expect("host",lambda v:v.get("guiScale")==2); time.sleep(.3); send("host","shot long-scale2")
    step("Native long reply and scrolling at GUI scales 2/3")
    send("host","close"); send("host","talk"); expect("host",lambda v:v.get("enabled")==2)
    send("host","select 0"); expect("host",lambda v:v.get("speaker")=="Watchkeeper")
    send("host","select 0"); expect("host",lambda v:v.get("page")==3)
    send("host","close"); send("host","kill QuestHost zombie"); send("host","kill QuestHost skeleton")
    send("host","talk"); expect("host",lambda v:v.get("enabled")==2)
    send("host","select 0"); expect("host",lambda v:v.get("enabled")==1)
    send("host","select 0"); expect("host",lambda v:v["crowns"]==16)
    step("Unmodified Night Watch pays four crowns")
    send("host","remove wb_night_watch"); expect("host",lambda v:v.get("screen")=="none")
    step("Server removal dismissed native window")
finally:
    for role,proc in processes.items():
        if proc.poll() is None:
            sequence+=1
            with contextlib.suppress(OSError): publish(role, f"{sequence} stop")
    for proc in processes.values():
        try: proc.wait(timeout=8)
        except subprocess.TimeoutExpired:
            proc.terminate()
            proc.wait(timeout=10)
