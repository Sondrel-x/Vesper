"""Opt-in isolated vanilla fixture. No downloads or shared saves."""
from contextlib import contextmanager
import hashlib
import os
from pathlib import Path
import socket
import subprocess
import tempfile
import time

PLAYER = "VesperLocalTest"
DRIVERS = {"combat-hud": "combat", "multiplayer": "multiplayer"}
SCOPE = "local network handling (loopback only)"
HOST = "127.0.0.1"


def properties(port):
    return f"""server-ip={HOST}
server-port={port}
online-mode=false
enforce-secure-profile=false
max-players=1
gamemode=creative
force-gamemode=true
level-seed=2201223
level-type=minecraft:flat
generate-structures=false
spawn-protection=0
difficulty=peaceful
view-distance=10
simulation-distance=6
"""


def wave(x):
    return [f"tp {PLAYER} {x} -60 0 0 0"] + [
        f"summon husk {x+i} -60 {z} " + '{NoAI:1b,Silent:1b,PersistenceRequired:1b}'
        for z in (5, 8, 11) for i in range(-3, 4)]


def plan(driver):
    if driver not in DRIVERS.values():
        raise ValueError(driver)
    setup = ["gamerule minecraft:spawn_mobs false", "difficulty normal",
             "time set noon", "weather clear 100000", "kill @e[type=!player]"]
    setup += [f"item replace entity {PLAYER} hotbar.{i} with {item}"
              for i, item in enumerate(("stone", "bricks", "sandstone"))]
    setup += wave(0)
    return setup, [(t, wave(t * 32)) for t in range(5, 45, 5)] if driver == "multiplayer" else []


def signature(driver):
    return hashlib.sha256(repr((properties(0), plan(driver), "hud-v1")).encode()).hexdigest()


def server_jar():
    if os.environ.get("VESPER_BENCH_EULA") != "accepted":
        raise SystemExit("Dedicated fixture requires prior EULA acceptance")
    jar = Path(os.environ.get("VESPER_BENCH_SERVER", ""))
    if not jar.is_file():
        raise SystemExit("Set VESPER_BENCH_SERVER to the matching vanilla server jar")
    return jar.resolve(strict=True)


def close_child(child):
    if child.poll() is None:
        child.terminate()
        try:
            child.wait(10)
        except subprocess.TimeoutExpired:
            child.kill()
            child.wait(10)


class LogTail:
    def __init__(self, path):
        self.path = path
        self.offset = 0
        self.partial = b""

    def read(self):
        with self.path.open("rb") as stream:
            stream.seek(self.offset)
            data = self.partial + stream.read()
            self.offset = stream.tell()
        lines, _, self.partial = data.rpartition(b"\n")
        return lines.decode("utf8", errors="replace")


def check(action, client):
    try:
        action(client.read())
    except (RuntimeError, OSError) as exc:
        return f"fixture: {exc}"


class Fixture:
    def __init__(self, driver, server, log):
        self.server, self.log = server, LogTail(log)
        self.summons = 0
        self.joined = False
        self.complete = False
        self.setup, self.events = plan(driver)
        self.expected = 21 * (1 + len(self.events))
        self.started = None
        self.sent = False

    def output(self):
        if self.server.poll() is not None:
            raise RuntimeError("fixture server exited")
        out = self.log.read()
        self.summons += out.count("Summoned new Husk")
        self.joined |= PLAYER + " joined the game" in out
        return out

    def ready(self):
        deadline = time.monotonic() + 120
        while "Done (" not in self.output():
            if time.monotonic() >= deadline:
                raise TimeoutError("fixture startup")
            time.sleep(.2)

    def send(self, commands):
        self.server.stdin.write(("\n".join(commands) + "\n").encode())
        self.server.stdin.flush()

    def tick(self, client_log):
        self.output()
        self.complete |= "Vesper fixture complete" in client_log
        if not self.sent and self.joined:
            self.send(self.setup)
            self.sent = True
        if self.sent and self.started is None and "Vesper fixture measuring" in client_log:
            self.started = time.monotonic()
        if self.started is not None and self.events:
            at, commands = self.events[0]
            if time.monotonic() - self.started >= at:
                self.send(commands)
                self.events.pop(0)

    def verify(self, client_log):
        self.output()
        self.complete |= "Vesper fixture complete" in client_log
        if (self.started is None or self.events or not self.complete
                or self.summons < self.expected):
            raise RuntimeError("incomplete fixture evidence")


@contextmanager
def dedicated(driver, root, java):
    if not driver:
        yield None
        return
    jar = server_jar()
    with socket.socket() as sock:
        sock.bind((HOST, 0))
        port = sock.getsockname()[1]
    directory = Path(tempfile.mkdtemp(prefix="fixture-", dir=root))
    print(SCOPE, directory, signature(driver), flush=True)
    (directory / "server.properties").write_text(properties(port))
    (directory / "eula.txt").write_text("eula=true\n")
    log = directory / "console.log"
    with log.open("wb") as stream:
        server = subprocess.Popen([java, "-Dvesper.local.fixture=true", "-Xmx2G", "-jar", str(jar), "nogui"],
                                  cwd=directory, stdin=subprocess.PIPE, stdout=stream, stderr=subprocess.STDOUT)
        try:
            fixture = Fixture(driver, server, log)
            fixture.address = f"{HOST}:{port}"
            fixture.ready()
            yield fixture
        finally:
            close_child(server)
            server.stdin.close()
