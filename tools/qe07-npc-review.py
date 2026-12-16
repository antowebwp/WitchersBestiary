"""Run one isolated two-client QE-07 review, including a same-world server restart."""
import argparse
from contextlib import suppress
import json
from pathlib import Path
import shutil
import socket
import subprocess
import tempfile
import time

ROOT = Path(__file__).resolve().parents[1]
POSITIONS = {
    "qe07:hunter": -8.45, "qe07:herbalist": -6.05, "example:halvar": -3.65,
    "witchersbestiary:edmund": -1.25, "qe07:default": 0, "witchersbestiary:mirta": 1.25,
    "example:vesna": 3.65, "qe07:merchant": 6.05, "qe07:cleric": 8.45, "last_candle:velimir": 10.85,
}


class Review:
    def __init__(self, packs):
        self.packs = packs
        self.directory = Path(tempfile.mkdtemp(prefix="qe07-native-", dir=ROOT/"build"))
        print(self.directory, flush=True)
        self.launch = json.loads((ROOT/"build/qe02-client-launch.json").read_bytes())
        with socket.socket() as listener:
            listener.bind(("127.0.0.1", 0))
            self.port = listener.getsockname()[1]
        self.processes = {}
        self.nonce = 0

    def start(self, role, name):
        cwd = self.directory/role
        cwd.mkdir()
        if role == "host":
            profiles = cwd/"config/witchersbestiary/npcs"
            profiles.mkdir(parents=True)
            examples = ROOT/"docs/quest-engine/examples"
            for file in [examples/"halvar.npc.json", examples/"vesna.npc.json", *(examples/"qe07").glob("*.json")]:
                if file.stem == "merchant.npc":
                    # An intentionally unknown cosmetic ID exercises warning and fallback during real pack loading.
                    profile = json.loads(file.read_bytes())
                    profile["appearance"]["accessories"] = ["qe07_unknown_probe"]
                    (profiles/file.name).write_text(json.dumps(profile), encoding="utf-8")
                else:
                    shutil.copyfile(file, profiles/file.name)
            datapacks = cwd/"saves/QuestDialogueReview/datapacks"
            datapacks.mkdir(parents=True)
            for filename, path in zip(("last-candle.zip", "last-candle-site.zip"), self.packs, strict=True):
                shutil.copyfile(path, datapacks/filename)
        jvm = self.launch["jvm"] + [
            f"-Dfabric.dli.config={ROOT/'.gradle/loom-cache/launch.cfg'}",
            "-Dfabric.dli.env=client", "-Dfabric.dli.main=net.fabricmc.loader.impl.launch.knot.KnotClient",
            f"-Dwitchersbestiary.qe02Review={role}", f"-Dwitchersbestiary.qe02ReviewDir={self.directory}",
            f"-Dwitchersbestiary.qe02ReviewPort={self.port}", "-Dwitchersbestiary.qe07Review=true",
            "-Xmx1400m", "-XX:ActiveProcessorCount=4",
        ]
        args = jvm + ["-classpath", self.launch["classpath"], self.launch["main"], "--username", name,
                      "--width", "1056", "--height", "816"]
        argfile = self.directory/(role+".args")
        argfile.write_text("\n".join(json.dumps(arg) for arg in args), encoding="utf-8")
        with (self.directory/(role+".log")).open("wb") as log:
            self.processes[role] = subprocess.Popen([self.launch["java"], "@"+str(argfile)], cwd=cwd,
                                                     stdout=log, stderr=subprocess.STDOUT)

    def wait(self, predicate, timeout=25):
        until = time.monotonic()+timeout
        while time.monotonic() < until:
            for role, process in self.processes.items():
                if process.poll() is not None:
                    raise RuntimeError(f"{role} exited with {process.returncode}")
            value = predicate()
            if value:
                return value
            time.sleep(.15)
        raise TimeoutError(f"No matching state after {timeout} s")

    def publish(self, role, command):
        self.nonce += 1
        target = self.directory/(role+".command")
        temporary = target.with_suffix(".tmp")
        temporary.write_text(f"{self.nonce} {command}", encoding="utf-8")
        def replace():
            try:
                temporary.replace(target)
                return True
            except PermissionError:
                return False
        self.wait(replace)
        return self.nonce

    def send(self, role, command="state"):
        nonce = self.publish(role, command)
        def matching_reply():
            try:
                reply = json.loads((self.directory/(role+".reply")).read_bytes())
                return reply if reply["nonce"] == nonce else None
            except (OSError, ValueError):
                return None
        return self.wait(matching_reply)

    def state(self, role, condition):
        return self.wait(lambda: (state if condition(state := self.send(role)) else None), timeout=40)

    def camera(self, role, x, z, height=-60, yaw=180, pitch=9):
        name = "QuestHost" if role == "host" else "QuestGuest"
        self.send("host", f"camera {name} {x} {height} {z} {yaw} {pitch}")
        time.sleep(.40)

    def log(self, line):
        print(line, flush=True)
        with (self.directory/"results.txt").open("a", encoding="utf-8") as handle:
            print(line, file=handle)

    def cast(self, role):
        state = self.state(role, lambda view: POSITIONS.keys() <= view["storyNpcs"].keys())
        return {name: (state["storyNpcs"][name]["uuid"], state["storyNpcs"][name]["appearance"])
                for name in POSITIONS}

    def motion(self, role, name):
        self.state(role, lambda view: "animation.story_npc."+name in view["motions"])

    def run(self):
        self.start("host", "QuestHost")
        self.start("guest", "QuestGuest")
        ready = self.directory/"host.ready"
        self.wait(ready.exists, timeout=140)
        self.camera("host", 1, 10, height=-59)
        self.send("guest")
        self.camera("guest", 1, 9, height=-59)
        expected = self.cast("host")
        assert expected == self.cast("guest")
        assert expected["qe07:hunter"][1]["accessories"] == ["leather_bag"]
        assert expected["qe07:hunter"][1]["beard"] == "short_beard_01"
        assert expected["qe07:hunter"][1]["headwear"] == "hood_dark_01"
        assert expected["qe07:herbalist"][1]["body"] == "female"
        assert expected["qe07:merchant"][1]["accessories"] == []
        assert expected["qe07:default"][1]["outfit"] == "peasant"
        assert expected["last_candle:velimir"][1]["outfit"] == "candlekeeper"
        assert expected["last_candle:velimir"][1]["beard"] == "gray_fork"
        (self.directory/"appearance-before.json").write_text(json.dumps(expected, indent=2), encoding="utf-8")
        self.log("Two clients agree on ten UUIDs and complete appearances, including legacy Velimir, default and unknown ID fallback.")
        self.send("host", "shot lineup")
        for profile, x in POSITIONS.items():
            self.camera("host", x-.12, 3.05, yaw=183, pitch=10)
            self.send("host", "shot "+profile.split(":")[1])
        self.camera("host", -8.45, 5.6)
        self.send("host", "story_gesture wb_qe07_hunter think")
        self.motion("host", "think")
        self.send("host", "story_walk wb_qe07_hunter")
        self.motion("host", "walk")
        self.send("host", "shot walking")
        self.motion("guest", "idle")
        self.camera("host", -1.25, 2.55)
        self.camera("guest", -1.25, 2.45)
        self.send("host", "talk witchersbestiary:edmund")
        self.motion("guest", "greet")
        self.motion("guest", "talk")
        self.send("host", "close")
        self.log("Observed GeckoLib idle, walk, think, greet and talk with the native clients.")
        self.camera("host", 208, 208)
        self.camera("guest", 208, 207)
        self.state("host", lambda view: not view["storyNpcs"])
        time.sleep(4)
        self.camera("host", 1, 9)
        self.camera("guest", 1, 9)
        assert expected == self.cast("host") == self.cast("guest")
        self.log("Both clients received identical appearances again after leaving entity tracking range.")
        self.publish("host", "restart")
        self.wait(lambda: ready.exists() and ready.read_text() == "reopened", timeout=100)
        self.camera("host", 1, 9)
        self.send("guest")
        self.camera("guest", 1, 9)
        after = self.cast("host")
        assert expected == after == self.cast("guest")
        (self.directory/"appearance-after.json").write_text(json.dumps(after, indent=2), encoding="utf-8")
        self.log("Genuine integrated server restart preserved all ten UUIDs and appearances on both clients.")

    def stop(self):
        for role, process in self.processes.items():
            if process.poll() is None:
                with suppress(OSError, RuntimeError):
                    self.publish(role, "stop")
        for process in self.processes.values():
            try:
                process.wait(timeout=10)
            except subprocess.TimeoutExpired:
                process.terminate()
                process.wait(timeout=10)


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("story_pack", type=Path)
    parser.add_argument("site_pack", type=Path)
    options = parser.parse_args()
    review = Review((options.story_pack, options.site_pack))
    try:
        review.run()
    finally:
        review.stop()
