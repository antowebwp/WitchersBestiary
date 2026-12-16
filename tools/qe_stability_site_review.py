"""Exercise the release JAR on isolated existing or newly generated chunks."""

import argparse
import json
import re
import shutil
import socket
import subprocess
import time
from pathlib import Path

import nbtlib

SITE = "last_candle_site:velimir_cottage"
INSTALL = re.compile(r"Quest site " + SITE + r" installed at (-?\d+), (-?\d+), (-?\d+)\.")
JOURNAL = Path("data/witchersbestiary_native_quest_sites.dat")


def present(region, x, z):
    with (region / f"r.{x >> 5}.{z >> 5}.mca").open("rb") as stream:
        stream.seek(4 * ((z & 31) * 32 + (x & 31)))
        return int.from_bytes(stream.read(4), "big") > 0


def run(server, log, steps):
    with log.open("wb") as output:
        process = subprocess.Popen(server, cwd=log.parent, stdin=subprocess.PIPE,
                                   stdout=output, stderr=subprocess.STDOUT)
        def command(text):
            process.stdin.write((text + "\n").encode())
            process.stdin.flush()

        def wait(pattern, seconds=90):
            deadline = time.monotonic() + seconds
            while time.monotonic() < deadline:
                match = re.search(pattern, log.read_text(encoding="utf-8", errors="replace"))
                if match:
                    return match
                if process.poll() is not None:
                    break
                time.sleep(.2)
            raise AssertionError(f"{pattern!r} missing from {log}")
        try:
            wait(r'Done \(')
            return steps(command, wait)
        finally:
            if process.poll() is None:
                command("stop")
                try:
                    process.wait(45)
                except subprocess.TimeoutExpired:
                    process.terminate()
                    process.wait(10)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("artifacts", type=Path)
    parser.add_argument("client_args", type=Path, help="Artifact review host.args with intermediary classpath")
    parser.add_argument("dependencies", type=Path)
    parser.add_argument("fixture", type=Path, help="Isolated seed-239 world from --qp01-prepare-old -1243 65 103")
    parser.add_argument("destination", type=Path)
    parser.add_argument("--java", default="java")
    parser.add_argument("--resume", action="store_true", help="Reopen completed installations in the destination")
    parser.add_argument("--new-chunks", action="store_true", help="Test natural discovery in a fresh seed-239 world")
    parser.add_argument("--interrupted", action="store_true", help="Stop during an override and verify rollback on restart")
    args = parser.parse_args()
    build = Path("build").resolve()
    fixture = args.fixture.resolve()
    destination = args.destination.resolve()
    assert fixture.is_relative_to(build) and destination.is_relative_to(build)
    assert not (fixture / JOURNAL).exists()
    assert all(present(fixture / "region", x, z) for x in range(-80, -74) for z in range(4, 9))
    launch = [json.loads(line) for line in args.client_args.read_text().splitlines()]
    classpath = launch[launch.index("-classpath") + 1]
    java = [args.java, "-Xmx2G", "-Dwb.site.profile=true", "-Dfabric.development=false",
            "-classpath", classpath, "net.fabricmc.loader.impl.launch.knot.KnotServer", "--nogui"]

    modes = ("new",) if args.new_chunks else ("interrupted",) if args.interrupted else ("admin", "retrogen")
    for mode in modes:
        work = destination / mode
        world = work / "world"
        if not world.exists():
            if mode == "new":
                (world / "datapacks").mkdir(parents=True)
            else:
                shutil.copytree(fixture, world, ignore=shutil.ignore_patterns("session.lock"))
            for name, pattern in (("last-candle.zip", "witchersbestiary-last-candle.zip"),
                                  ("last-candle-site.zip", "last-candle-private-site.zip")):
                shutil.copyfile(next(args.artifacts.glob(pattern)), world / "datapacks" / name)
            mods = work / "mods"
            mods.mkdir()
            for pattern in ("fabric-api-*", "cascade-fabric-*", "geckolib-fabric-*", "Patchouli-*"):
                shutil.copyfile((source := next(args.dependencies.glob(pattern))), mods / source.name)
            jar = next(args.artifacts.glob("witchersbestiary-*-dev.jar"))
            shutil.copyfile(jar, mods / jar.name)
            (world / "witchersbestiary-quest-sites.properties").write_text(
                f"enabled={str(mode in ('retrogen', 'new')).lower()}\nspacingChunks=4\nallowExistingChunks=false\n", encoding="ascii")
            with socket.socket() as listener:
                listener.bind(("127.0.0.1", 0))
                port = listener.getsockname()[1]
            (work / "eula.txt").write_text("eula=true\n", encoding="ascii")
            (work / "server.properties").write_text(
                f"server-port={port}\nserver-ip=127.0.0.1\nonline-mode=false\n"
                "level-name=world\nlevel-seed=239\nsimulation-distance=4\nview-distance=4\n", encoding="ascii")

        def first(command, wait):
            if mode == "retrogen":
                command("wbsite retrogen enable")
                wait("retrogen true")
            command("forceload add -1280 64 -1185 143")
            wait("marked for force loading|Marked .*force loaded")
            if mode in ("admin", "interrupted"):
                time.sleep(3)
                if mode == "admin":
                    command(f"execute positioned -1243 65 103 run wbsite find {SITE}")
                    wait("Run /wbsite preview")
                    command(f"wbsite preview {SITE}")
                else:
                    command(f"execute positioned -1275 150 111 run wbsite preview {SITE} force")
                token = wait(r"Audit: ([a-f0-9-]{36})\.txt").group(1)
                command("wbsite confirm " + token)
            if mode == "interrupted":
                wait("Queued at")
                for _ in range(15):
                    command("wbsite status")
                    try:
                        wait("placement Installing", .25)
                        return
                    except AssertionError:
                        continue
                raise AssertionError("Missed the installation window")
            pos = tuple(map(int, wait(INSTALL).groups()))
            if mode != "new":
                assert present(fixture / "region", pos[0] >> 4, pos[2] >> 4)
            command("wbsite status")
            wait(r"placement Installed .*recovery chunk requests 0")
            if mode != "new":
                command("data get block -1207 65 113 Items")
                wait(r'minecraft:bread.*count\s*:\s*7|count\s*:\s*7.*minecraft:bread')
            return pos

        if mode == "interrupted":
            run(java, work / "initial.log", first)
            saved = nbtlib.load(world / JOURNAL)["data"]
            assert saved["Pending"] and not saved["Installed"]
            def recover(command, wait):
                wait("Restored the interrupted quest site")
                command("wbsite status")
                wait(r"placement Failed; interrupted placement rolled back.*registered \[\]")
                command("execute unless entity @e[type=witchersbestiary:story_npc,tag=wb_last_candle_velimir] run say NO_VELIMIR")
                wait("NO_VELIMIR")
                command("data get block -1207 65 113 Items")
                wait(r'minecraft:bread.*count\s*:\s*7|count\s*:\s*7.*minecraft:bread')
            run(java, work / "reopened.log", recover)
            saved = nbtlib.load(world / JOURNAL)["data"]
            assert not saved["Pending"] and not saved["Installed"]
            print("interrupted override rolled back after restart", flush=True)
            continue

        if not (args.resume and (world / JOURNAL).exists()):
            pos = run(java, work / "initial.log", first)
            print(mode, "installed at", pos, flush=True)
        saved = nbtlib.load(world / JOURNAL)["data"]
        assert not saved["Pending"] and list(saved["Installed"]) == [SITE]

        def reopened(command, wait):
            command("wbsite status")
            wait(r"registered \[" + SITE + r"\]")
            if mode == "retrogen":
                wait("retrogen true")
            command(f"wbsite install {SITE}")
            wait("already installed")
            for _ in range(6):
                command("execute if entity @e[type=witchersbestiary:story_npc,tag=wb_last_candle_velimir,limit=1] run say VELIMIR_LOADED")
                try:
                    wait("VELIMIR_LOADED", 4)
                    break
                except AssertionError:
                    continue
            else:
                raise AssertionError("Velimir missing after restart")
        run(java, work / "reopened.log", reopened)
        print(mode, "persistent registration, duplicate refusal", flush=True)


if __name__ == "__main__":
    main()
