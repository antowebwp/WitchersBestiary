"""Run the Iris client review against an isolated dedicated server and two clients."""
import json
from pathlib import Path
import shutil
import socket
import subprocess
import time

ROOT = Path.cwd()
OUT = ROOT / "build/iris-network"
OUT.mkdir(parents=True, exist_ok=False)
JAVA = shutil.which("java")
if not JAVA:
    raise RuntimeError("Java 21 is required")
with socket.socket() as sock:
    sock.bind(("127.0.0.1", 0))
    PORT = sock.getsockname()[1]
PROCESSES = []

def launch(role, name, args):
    plan = json.loads((ROOT / "build/stage20e-network" / f"{role}.launch.json").read_text())
    cwd = OUT / name
    cwd.mkdir(exist_ok=True)
    env = "server" if role == "Server" else "client"
    entry = "KnotServer" if role == "Server" else "KnotClient"
    jvm = [arg for arg in plan["jvm"] if "witchersbestiary.stage20e" not in arg and not arg.startswith("-Xmx")]
    jvm += [f"-Dfabric.dli.config={ROOT / '.gradle/loom-cache/launch.cfg'}",
            f"-Dfabric.dli.env={env}", f"-Dfabric.dli.main=net.fabricmc.loader.impl.launch.knot.{entry}",
            "-XX:ActiveProcessorCount=4", "-Xmx1650m" if role == "Server" else "-Xmx1200m"]
    if env == "client":
        jvm.append(f"-Dwitchersbestiary.irisReview=127.0.0.1:{PORT}")
        (cwd / "options.txt").write_text("tutorialStep:none\nsoundCategory_master:0.0\nlang:en_us\n")
    arguments = jvm + ["-cp", plan["classpath"], plan["main"]] + args
    argfile = OUT / f"{name}.args"
    argfile.write_text("\n".join(json.dumps(arg, ensure_ascii=False) for arg in arguments), encoding="utf-8")
    with (OUT / f"{name}.log").open("w", encoding="utf-8") as log:
        process = subprocess.Popen([JAVA, f"@{argfile}"], cwd=cwd,
                                   stdin=subprocess.PIPE, stdout=log, stderr=subprocess.STDOUT, text=True)
    PROCESSES.append(process)
    return process

def wait_for(predicate, seconds, description):
    deadline = time.monotonic() + seconds
    while not predicate():
        if any(process.poll() is not None for process in PROCESSES):
            raise RuntimeError(f"A process exited while waiting for {description}")
        if time.monotonic() >= deadline:
            raise TimeoutError(description)
        time.sleep(.25)

def command(server, line):
    server.stdin.write(line + "\n")
    server.stdin.flush()

server_directory = OUT / "server"
server_directory.mkdir()
(server_directory / "eula.txt").write_text("eula=true\n")
(server_directory / "server.properties").write_text(
    f"server-ip=127.0.0.1\nserver-port={PORT}\nonline-mode=false\nenforce-secure-profile=false\n"
    "view-distance=4\nsimulation-distance=4\nmax-players=2\nlevel-name=IrisTest\ngamemode=creative\nforce-gamemode=true\n"
    "level-type=minecraft\\:flat\ngenerate-structures=false\nspawn-protection=0\ndifficulty=normal\n")
server_log = lambda: (OUT / "server.log").read_text(errors="replace")
try:
    server = launch("Server", "server", ["--nogui"])
    wait_for(lambda: "Done (" in server_log(), 125, "isolated dedicated server startup")
    for line in ["gamerule doMobSpawning false", "gamerule doImmediateRespawn true",
                 "gamerule keepInventory true", "gamerule doDaylightCycle false", "time set day"]:
        command(server, line)
    observer = launch("One", "IrisObserver", ["--username", "IrisObserver", "--width", "1056", "--height", "660"])
    caster = launch("Two", "IrisCaster", ["--username", "IrisCaster", "--width", "1056", "--height", "660"])
    wait_for(lambda: all(name + " joined the game" in server_log() for name in ("IrisCaster", "IrisObserver")),
             260, "both clients to join")
    for line in [
        "gamerule doMobSpawning false", "gamerule doDaylightCycle false", "gamerule naturalRegeneration false",
        "time set 13300", "weather clear", "fill -9 79 -9 9 79 9 minecraft:stone_bricks",
        "fill -7 80 6 7 82 6 minecraft:mossy_stone_bricks",
        "setblock -3 80 -2 minecraft:lantern", "setblock 3 80 2 minecraft:lantern",
        "tp IrisCaster 0.5 80 0.5 0 0", "tp IrisObserver 3.8 80 3.5 131 0",
        "spawnpoint IrisCaster 0 80 0", "spawnpoint IrisObserver 3 80 3",
        "kill @e[type=!minecraft:player]", "gamemode survival IrisCaster", "give IrisCaster witchersbestiary:iris",
        'summon minecraft:husk 0.5 80 2.85 {NoAI:1b,PersistenceRequired:1b,Tags:["iris_target"]}',
        "attribute @e[tag=iris_target,limit=1] minecraft:generic.max_health base set 200",
        "attribute @e[tag=iris_target,limit=1] minecraft:generic.knockback_resistance base set 1",
        "data merge entity @e[tag=iris_target,limit=1] {Health:200f}",
    ]:
        command(server, line)
    (OUT / "ready.txt").touch()
    wait_for(lambda: all((OUT / f"{name}.txt").is_file() for name in ("caster", "observer")), 80,
             "five real Better Combat attacks with both clients observing")
    wait_for(lambda: (OUT / "dropped.txt").is_file(), 30, "recharged saber dropped")
    time.sleep(2.0)
    command(server, 'tp IrisObserver @e[type=minecraft:item,nbt={Item:{id:"witchersbestiary:iris"}},limit=1]')
    wait_for(lambda: (OUT / "rejoined.txt").is_file(), 55, "observer pickup and rejoin with charge")
    command(server, "data get entity IrisObserver SelectedItem")
    command(server, "data get entity IrisCaster Health")
    command(server, "data get entity @e[tag=iris_target,limit=1] Health")
    command(server, "save-all flush")
    (OUT / "done.txt").touch()
    for process in (caster, observer):
        if process.wait(timeout=25):
            raise RuntimeError(f"Client exited with {process.returncode}")
    command(server, "stop")
    if server.wait(timeout=30):
        raise RuntimeError(f"Server exited with {server.returncode}")
    for name in ("caster", "observer", "dropped", "picked-up", "rejoined"):
        print((OUT / f"{name}.txt").read_text().strip())
finally:
    for process in reversed(PROCESSES):
        if process.poll() is None:
            process.terminate()
            try:
                process.wait(timeout=10)
            except subprocess.TimeoutExpired:
                process.kill()
                process.wait()
