"""Run the Katakan and Sign integration on a dedicated server with two localhost clients."""
import json
from pathlib import Path
import shutil
import socket
import sys
import subprocess
import time

root = Path.cwd()
plans = root / "build/stage20e-network"
out = root / "build/integration" / (sys.argv[1] if len(sys.argv)>1 else "network")
out.mkdir(parents=True, exist_ok=False)
java = shutil.which("java")
if not java:
    raise RuntimeError("Java 21 is required")

with socket.socket() as sock:
    sock.bind(("127.0.0.1", 0))
    port = sock.getsockname()[1]

processes = []
logs = []


def start(plan_name, folder, properties, args):
    plan = json.loads((plans / f"{plan_name}.launch.json").read_text())
    cwd = out / folder
    cwd.mkdir(exist_ok=True)
    jvm = [value for value in plan["jvm"] if "witchersbestiary.stage20e" not in value]
    environment = "server" if plan_name == "Server" else "client"
    entrypoint = "KnotServer" if plan_name == "Server" else "KnotClient"
    jvm.extend([
        f"-Dfabric.dli.config={root / '.gradle/loom-cache/launch.cfg'}",
        f"-Dfabric.dli.env={environment}",
        f"-Dfabric.dli.main=net.fabricmc.loader.impl.launch.knot.{entrypoint}",
    ])
    command = jvm + properties + ["-cp", plan["classpath"], plan["main"]] + args
    argfile = out / f"{folder}.args"
    argfile.write_text("\n".join('"' + arg.replace("\\","\\\\").replace('"','\\"') + '"' for arg in command))
    log = (out / f"{folder}.log").open("w", encoding="utf-8")
    logs.append(log)
    process = subprocess.Popen([java, f"@{argfile}"], cwd=cwd, stdout=log, stderr=subprocess.STDOUT)
    processes.append(process)
    return process


server_dir = out / "server"
server_dir.mkdir(exist_ok=True)
(server_dir / "eula.txt").write_text("eula=true\n")
(server_dir / "server.properties").write_text(
    f"server-ip=127.0.0.1\nserver-port={port}\nonline-mode=false\nenforce-secure-profile=false\n"
    "view-distance=4\nsimulation-distance=4\nmax-players=2\nlevel-name=KatakanSignIntegration\n"
    "level-type=minecraft\\:flat\ngenerate-structures=false\nspawn-protection=0\ndifficulty=normal\n")
try:
    server = start("Server", "server", ["-Dwitchersbestiary.integrationNetworkServer=true"], ["--nogui"])
    deadline = time.monotonic() + 100
    while True:
        if server.poll() is not None:
            raise RuntimeError("Dedicated server exited before startup")
        if "Done (" in (out / "server.log").read_text(errors="replace"):
            break
        if time.monotonic() >= deadline:
            raise TimeoutError("Dedicated server startup timed out")
        time.sleep(.5)
    for plan_name, name in (("One", "KatakanCaster"), ("Two", "KatakanObserver")):
        directory = out / name
        directory.mkdir(exist_ok=True)
        (directory / "options.txt").write_text("tutorialStep:none\nsoundCategory_master:0.0\n")
        args = ["--username", name, "--width", "900", "--height", "540"]
        start(plan_name, name, [f"-Dwitchersbestiary.integrationNetworkClient=127.0.0.1:{port}"], args)
    deadline = time.monotonic() + 210
    for process in processes:
        if process.wait(timeout=max(1, deadline - time.monotonic())) != 0:
            raise RuntimeError(f"Localhost process exited with {process.returncode}")
    for name in ("server-pass", "KatakanCaster", "KatakanObserver"):
        path = out / f"{name}.txt"
        if not path.is_file():
            raise RuntimeError(f"Missing real packet recipient result: {name}")
        print(path.read_text().strip())
finally:
    for process in processes:
        if process.poll() is None:
            process.terminate()
            try:
                process.wait(timeout=10)
            except subprocess.TimeoutExpired:
                process.kill()
                process.wait()
    for log in logs:
        log.close()
