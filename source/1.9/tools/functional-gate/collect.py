#!/usr/bin/env python3
"""Collect the functional-gate evidence that Gate.ps1 evaluates. Default is a dry-run: no game is started.

  py collect.py                 check jars, hashes, setups, paths and disk space, print the plan
  py collect.py --fetch         the same, but first download missing (hash-checked) public files into the dev cache
  py collect.py --run           play the nine steps (needs permission for this machine), one after another
  py collect.py --partial       only standalone and restart, with or without --run; can never pass the whole gate

Every game step goes through tools/local-game/run_local.py: offline test user, copied world, own folder
~/.cache/vesper-dev/local-game/gate-<step>, shared GPU lock, and only the process it started is ever stopped.
Functional evidence only: no benchmark is run and no frame rate is recorded.
"""
import argparse
from collections import deque
import contextlib
import hashlib
import json
import os
from pathlib import Path
import re
import shutil
import subprocess
import sys
import tempfile
import time
import zipfile
import uuid

HERE = Path(__file__).resolve().parent
TOOLS = HERE.parent
BASE = TOOLS.parent
sys.path[:0] = [str(TOOLS / "local-game"), str(TOOLS / "bench-matrix")]
import matrix      # noqa: E402  lineup, exclusion and world checks
import run_local   # noqa: E402  the only launcher

CACHE = run_local.CACHE
LOCAL = CACHE / "local-game"
WORLDS = LOCAL / "worlds"
MARKER = ".vesper-gate"
SHUTDOWN = 25                     # seconds of each step kept for setup and closing the game
SPARE = 3 << 30                   # free space to leave on the drive
GAME = re.compile(r"net\.minecraft|net\.fabricmc|knotclient|--gamedir|minecraft|launchwrapper|modlauncher", re.I)
PARTIAL = "PARTIAL run: only standalone and restart. Gate.ps1 never passes the whole gate on it (exit 3 at best)."
# Same start for every step. Clouds drift and the tutorial pops up, so both are off.
FIRST_OPTIONS = 'renderClouds:"false"\ntutorialStep:none\nbobView:true\nshowSubtitles:false\n'


class Refused(Exception):
    pass


# ---- plan ----
def load_plan():
    plan = json.loads((HERE / "configs-gate.json").read_text(encoding="utf-8"))
    count = len(plan["providers"]) + 1
    if plan["rounds"] != 1 or count * plan["timeoutSeconds"] >= 1500:
        raise Refused("invalid gate budget")
    return plan


def only_restart(plan):
    """The restart and the step whose folder it reuses. Gate.ps1 learns from the manifest that this is no whole run."""
    return {**plan, "providers": [s for s in plan["providers"] if s["name"] == plan["restart"]["reuse"]]}


def steps(plan):
    return [s for s in [*plan["providers"], plan["restart"]]
            if "selected" not in plan or s["name"] in plan["selected"]]


def lineup(name):
    """The matrix config for one bench-matrix lineup name (None = Fabric API only)."""
    return {"setup_file": f"lineups/{name}.json"} if name else {}


def spec(step):
    if step.get("lithium"):
        return {"name": folder(step), "slugs": ["fabric-api", "sodium", "lithium"]}, []
    cfg = lineup(step.get("setup"))
    base = matrix.lineup(cfg) or {"slugs": ["fabric-api"]}
    return {**base, "name": folder(step)}, list(matrix.exclusions(cfg, base))


def folder(step):
    return "gate-" + step.get("reuse", step["name"])


def props(step, plan):
    source = next(s for s in plan["providers"] if s["name"] == step["reuse"]) if step.get("reuse") else step
    out = {"vesper.engine": "off"} if source.get("engine") == "off" else {
        f"vesper.engine.{m}": "on" for m in source["on"]
    }
    if source.get("validation"):
        out = {"vesper.engine.validateVulkan": "true", "vesper.engine.renderer": "vulkan"}
    if source.get("defaults"):
        out = {}  # Observe the build's defaults without forcing expected states.
    if "videosettings" in source["on"]:
        out["vesper.gate.video"] = "true"
    if step.get("setup") == "fps-boost-preset":
        out["vesper.preset"] = "fps-boost"
    out["vesper.bench.join.delay"] = "2000"
    out["vesper.gate.shots"] = "" if step.get("reuse") else ",".join(plan["shots"])
    if step["name"] == plan["restart"]["reuse"]:
        out["vesper.gate.change"] = "true"
    if step.get("forceFailure"):
        out["vesper.gate.fail"] = step["forceFailure"]
    return out


# ---- safety ----
def games(listing):
    """Running games in 'pid<TAB>name<TAB>command line' lines. An unreadable command line counts as a game."""
    found = []
    for line in listing.splitlines():
        pid, _, rest = line.partition("\t")
        name, _, command = rest.partition("\t")
        if pid.strip().isdigit() and (name.lower().startswith("minecraft") or not command.strip() or GAME.search(command)):
            found.append(f"{name} (PID {pid.strip()})")
    return found


def refuse_if_playing(*_):
    script = ("$ErrorActionPreference='Stop'; Get-CimInstance Win32_Process -Filter "
              "\"Name='java.exe' or Name='javaw.exe' or Name='Minecraft.Windows.exe'\" | "
              "ForEach-Object { \"$($_.ProcessId)`t$($_.Name)`t$($_.CommandLine)\" }")
    try:
        done = subprocess.run(["powershell", "-NoProfile", "-Command", script], capture_output=True, text=True,
                              timeout=60, check=True)
    except (OSError, subprocess.SubprocessError) as exc:
        raise Refused(f"cannot check for running games: {exc}") from None
    found = games(done.stdout)
    if found:
        raise Refused("a game is already running: " + ", ".join(found))


@contextlib.contextmanager
def exclusive(wait=5):
    """Hold the shared GPU lock from the first folder cleanup to the last copied evidence. run_local takes the same
    lock for every game it starts, and a second handle would block on ours, so its own calls do nothing meanwhile."""
    take, release = run_local.take_lock, run_local.release_lock
    take(wait)
    run_local.take_lock, run_local.release_lock = lambda *_: None, lambda: None
    try:
        yield
    finally:
        run_local.take_lock, run_local.release_lock = take, release
        release()


def fresh_folder(name):
    """Empty one of this tool's own sandboxes. Anything without the marker, or behind a link, is left alone.
    Call it only inside exclusive(): another collector may be using the folder."""
    path = LOCAL / name
    if path.exists():
        if path.resolve() != LOCAL.resolve() / name or not (path / MARKER).is_file():
            raise Refused(f"{path} was not made by the functional gate")
        shutil.rmtree(path)
    path.mkdir(parents=True)
    (path / MARKER).write_text(uuid.uuid4().hex, encoding="utf-8")
    (path / "options.txt").write_text(FIRST_OPTIONS, encoding="utf-8")
    return path


def inside(path, parent):
    return parent.resolve() in path.resolve().parents


# ---- checks ----
def sha256(path):
    digest = hashlib.sha256()
    with Path(path).open("rb") as stream:
        for block in iter(lambda: stream.read(1 << 20), b""):
            digest.update(block)
    return digest.hexdigest()


def size(path):
    return sum(f.stat().st_size for f in Path(path).rglob("*") if f.is_file())


def cached_only(missing):
    """Stands in for run_local.get, so neither a check nor a timed step can download."""
    def get(url, dest, digest=None, algo="sha512"):
        dest = Path(dest)
        if not dest.is_file() or not dest.stat().st_size:
            missing.append(f"not in the dev cache: {dest.name}")
        elif digest and hashlib.new(algo, dest.read_bytes()).hexdigest() != digest:
            missing.append(f"wrong {algo}: {dest.name}")
        return dest
    return get


def check_hud(hud):
    if not hud.is_file():
        return [f"no HUD jar at {hud} (build it with tools/build-hud.sh)"]
    want = {f"vesper/engine/{p.stem}.class" for p in (BASE / "hud/src/vesper/engine").glob("*.java")
            if not p.stem.endswith("Check")}
    try:
        with zipfile.ZipFile(hud) as jar:
            lost = sorted(want - set(jar.namelist()))
    except (OSError, zipfile.BadZipFile) as exc:
        return [f"unreadable HUD jar: {exc}"]
    return [f"HUD jar is not from this source, missing {', '.join(lost[:5])}"] if lost else []


def javac(sources, out, classpath, *extra):
    out.mkdir(parents=True, exist_ok=True)
    done = subprocess.run(["javac", "-proc:none", "--release", "21", "-nowarn", "-encoding", "UTF-8", "-cp", classpath,
                           *extra, "-d", str(out), *map(str, sources)], capture_output=True, text=True, timeout=180)
    if done.returncode:
        raise Refused("javac: " + done.stderr.strip()[:800])


def build_driver(work):
    """The in-game half of the collector: a test-only mod that exists only in the gate folders."""
    cache = run_local.HUD_CACHE
    classes = work / "driver"
    javac(sorted((HERE / "driver").glob("Gate*.java")), classes,
          os.pathsep.join([str(cache / "mapped.jar"), str(cache / "loader.jar"), str(cache / "libs" / "*")]))
    path = work / "vesper-gate-driver.jar"
    with zipfile.ZipFile(path, "w") as jar:
        jar.writestr("fabric.mod.json", json.dumps({
            "schemaVersion": 1, "id": "vesper_gate_driver", "version": "1.0.0", "environment": "client",
            "mixins": ["gatedriver.mixins.json"]}))
        jar.writestr("gatedriver.mixins.json", json.dumps({
            "required": True, "package": "vesper.gatedriver.mixin", "compatibilityLevel": "JAVA_21",
            "client": ["GateTick", "GateFrame"], "injectors": {"defaultRequire": 1}}))
        for item in classes.rglob("*.class"):
            jar.write(item, item.relative_to(classes).as_posix())
    return path


def probe_conflict(step, work):
    """Both lineups in one throwaway profile, judged by the launcher's own pre-launch check."""
    vendor = str(CACHE / "vendor" / "*")
    classes = work / "probe"
    javac([HERE / "driver" / "ConflictProbe.java", *sorted((BASE / "src").glob("*.java"))], classes, vendor)
    # Without the exclusions: they exist to keep these two lineups apart.
    jars = [str(jar) for name in step["setup"] for jar in run_local.mods(matrix.lineup(lineup(name)), [])]
    done = subprocess.run([run_local.game_java(), "-Djava.awt.headless=true", "-cp", os.pathsep.join([str(classes), vendor]),
                           "ConflictProbe", str(work / "conflict-profile"), str(run_local.java_feature()), *jars],
                          capture_output=True, text=True, timeout=60)
    refused = re.search(r"^REFUSED (\S+)\s*$", done.stdout, re.M)
    return {"booted": False, "cleanExit": done.returncode == 0, "exitCode": done.returncode, "crashReports": 0,
            "refusal": refused.group(1) if refused else None}, done.stdout + done.stderr


def gate_java():
    version = run_local.runtime()[1]
    if not re.fullmatch(r"21(?:\.\d+)*(?:[-+][\w.+-]+)?", version):
        raise Refused(f"Functional gate requires Java 21, got {version}")
    return version


def preflight(plan, world, hud, work):
    """Everything that can be checked without the game. Returns (problems, driver jar, notes)."""
    problems, notes, driver = [], [], None
    missing = []
    run_local.get = cached_only(missing)
    if (LOCAL / "NO-BENCHMARKS").exists():
        problems.append(f"{LOCAL / 'NO-BENCHMARKS'} marks this machine as not allowed to start the game")
    try:
        notes.append(f"game Java: {gate_java()} ({run_local.game_java()})")
    except SystemExit as exc:
        problems.append(str(exc))
    for tool in ("java", "javac", "powershell"):
        if not shutil.which(tool):
            problems.append(f"{tool} is not on PATH")
    try:
        notes.append(f"game libraries: {len(run_local.classpath()[0])}")
    except (OSError, ValueError, KeyError, StopIteration) as exc:
        missing.append(f"game or loader metadata: {exc}")
    needed = 0
    world_size = size(world) if world.is_dir() else 0
    for step in steps(plan):
        if step.get("refusal"):
            for name in step["setup"]:
                run_local.mods(matrix.lineup(lineup(name)), [])
            continue
        setup, exclude = spec(step)
        problems += matrix.renderer_errors(lineup(step.get("setup")))
        jars = run_local.mods(setup, exclude)
        notes.append(f"{step['name']}: {len(jars)} mods")
        if not step.get("reuse"):
            needed += 2 * world_size + sum(j.stat().st_size for j in jars if j.is_file())
    problems += dict.fromkeys(missing)
    problems += check_hud(hud)
    if not inside(world, WORLDS):
        problems.append(f"world must be a benchmark template inside {WORLDS}")
    else:
        try:
            matrix.require_terrain(world)
        except SystemExit as exc:
            problems.append(str(exc))
    for step in steps(plan):
        path = LOCAL / folder(step)
        if path.exists() and not (path / MARKER).is_file():
            problems.append(f"{path} was not made by the functional gate")
    free = shutil.disk_usage(CACHE).free if CACHE.is_dir() else 0
    notes.append(f"disk: {needed / 2**30:.1f} GB needed, {free / 2**30:.1f} GB free, {SPARE / 2**30:.0f} GB kept spare")
    if free < needed + SPARE:
        problems.append("not enough free disk space")
    try:
        driver = build_driver(work)
        notes.append("in-game driver compiles")
    except (Refused, OSError, subprocess.SubprocessError) as exc:
        problems.append(f"in-game driver: {exc}")
    step = next((s for s in steps(plan) if s.get("refusal")), None)
    if step and not missing:
        try:
            record, _ = probe_conflict(step, work)
            notes.append(f"launcher answer to Sodium + VulkanMod: {record['refusal'] or 'not refused'}")
            if record["refusal"] != step["refusal"]:
                problems.append("the launcher check did not refuse Sodium + VulkanMod")
        except (Refused, SystemExit, OSError, subprocess.SubprocessError) as exc:
            problems.append(f"launcher check: {exc}")
    try:
        refuse_if_playing()
        notes.append("no other game is running")
    except Refused as exc:
        problems.append(str(exc))
    return problems, driver, notes


def describe(plan):
    for number, step in enumerate(steps(plan), 1):
        if step.get("refusal"):
            print(f"  {number}. {step['name']}: {' + '.join(step['setup'])}, launcher check only, "
                  f"expects {step['refusal']}")
            continue
        flags = " ".join(f"-D{k}={v}" for k, v in props(step, plan).items())
        print(f"  {number}. {step['name']}: {step.get('setup', 'Fabric API only')} in {LOCAL / folder(step)}"
              f"{' (kept from ' + step['reuse'] + ')' if step.get('reuse') else ''}\n     {flags}")


# ---- one step ----
class Tee:
    def __init__(self, *streams):
        self.streams = streams

    def write(self, text):
        for stream in self.streams:
            stream.write(text)
        return len(text)

    def flush(self):
        for stream in self.streams:
            stream.flush()


def read_json(path, since):
    try:
        if path.stat().st_mtime >= since:
            value = json.loads(path.read_text(encoding="utf-8"))
            return value if isinstance(value, dict) else {}
    except (OSError, ValueError):
        pass
    return {}


def keep(source, target, since):
    """Copy only what this step wrote, never a file left by an earlier one."""
    if source.is_file() and source.stat().st_mtime >= since:
        target.parent.mkdir(parents=True, exist_ok=True)
        shutil.copy2(source, target)
        return True
    return False


def crash_details(record, run, out, started, pid):
    code = record["exitCode"]
    if code is not None:
        record["exitHex"] = f"0x{code & 0xffffffff:08X}"
    for source in (out / "latest.log", run / "local-run.log", out / "runner.log"):
        if source.is_file() and source.stat().st_mtime >= started:
            with source.open(encoding="utf-8", errors="replace") as log:
                (out / (source.stem + "-tail.log")).write_text("".join(deque(log, 200)), encoding="utf-8")
    if not pid:
        return
    record["pid"] = pid
    # Application Error's ProcessId field identifies the victim, unlike the event writer PID.
    query = f"""
    $start = [DateTimeOffset]::FromUnixTimeSeconds({int(started)}).LocalDateTime
    Get-WinEvent -FilterHashtable @{{LogName='Application'; ProviderName='Application Error'; Id=1000; StartTime=$start}} |
      Where-Object {{
        $field = ([xml]$_.ToXml()).Event.EventData.Data | Where-Object Name -eq ProcessId
        $field -and [long]$field.InnerText -eq {pid}
      }} | Select-Object -First 1 | ForEach-Object {{ $_.ToXml() }}
    """
    try:
        result = subprocess.run(["powershell", "-NoProfile", "-Command", query],
                                capture_output=True, text=True, errors="replace", timeout=10)
        if result.stdout.strip():
            (out / "application-error.xml").write_text(result.stdout, encoding="utf-8")
        else:
            record["event"] = "no readable matching Application Error"
    except (OSError, subprocess.SubprocessError) as exc:
        record["event"] = str(exc)


def play(step, plan, out, world, hud, driver):
    run = LOCAL / folder(step)
    if not step.get("reuse"):
        fresh_folder(folder(step))
    elif not (run / MARKER).is_file():
        raise Refused(f"{run} is missing, the restart needs the folder of {step['reuse']}")
    run_id = (run / MARKER).read_text(encoding="utf-8")
    if step.get("reuse"):
        check_pair(out.parent, step)
    setup, exclude = spec(step)
    setup_file = out / "setup.json"
    setup_file.write_text(json.dumps(setup, indent=1), encoding="utf-8")
    # The driver logs nothing between joining and finishing, and its normal waits alone can reach 60 s.
    # A quiet log is therefore no hang: only the hard stop ends a step.
    seconds = str(plan["timeoutSeconds"] - SHUTDOWN)
    argv = ["run_local.py", "--setup-file", str(setup_file), "--world", str(world), "--hud", str(hud),
            "--mod-jar", str(driver), "--label", "gate-" + step["name"], "--seconds", seconds, "--freeze", seconds]
    for slug in exclude:
        argv += ["--exclude", slug]
    for key, value in props(step, plan).items():
        argv += ["--prop", f"{key}={value}"]
    started = time.time() - 1            # file times can be slightly coarser than the clock
    clock = time.monotonic()
    before = sys.argv
    # Observe only the launcher's child in this step's working directory.
    pid = None
    launcher = run_local.subprocess

    class TrackedLauncher:
        def __getattr__(self, name):
            return getattr(launcher, name)

        def Popen(self, args, **kwargs):
            nonlocal pid
            child = launcher.Popen(args, **kwargs)
            if kwargs.get("cwd") == run and Path(args[0]).stem.lower() in ("java", "javaw"):
                pid = child.pid
            return child

    with (out / "runner.log").open("w", encoding="utf-8") as log, contextlib.redirect_stdout(Tee(sys.stdout, log)):
        sys.argv = argv
        run_local.subprocess = TrackedLauncher()
        try:
            run_local.main()
        except SystemExit as exc:
            print("Runner stopped:", exc)
        finally:
            run_local.subprocess = launcher
            sys.argv = before
    elapsed = time.monotonic() - clock
    ended = re.search(r"^Status (.*), exit code (-?\d+) after",(out / "runner.log").read_text(encoding="utf-8"), re.M)
    state = read_json(run / "vesper-gate.json", started)
    keep(run / "logs/latest.log", out / "latest.log", started)
    keep(run / "vesper-engine.json", out / "vesper-engine.json", started)
    crashes = [f for f in [*run.glob("crash-reports/*.txt"), *run.glob("hs_err_pid*.log")]
               if keep(f, out / "crash-reports" / f.name, started)]
    for shot in step.get("pictures", plan["shots"]):
        keep(run / "screenshots" / f"gate-{shot}.png", out / f"{shot}.png", started)
    profile = (read_json(run / "vesper-engine.json", started).get("environment") or {}).get("profile")
    record = {"runId": run_id, "booted": state.get("joined") is True, "exitCode": int(ended.group(2)) if ended else None,
              "runner": ended.group(1) if ended else None,   # "exited", or why run_local closed the game
              "crashReports": len(crashes), "worldReady": state.get("worldReady") is True,
              "savedSettings": state.get("savedSettings"), "savedProfile": profile,
              "loadedSettings": state.get("loadedSettings"), "loadedProfile": profile,
              "origin": state.get("origin"), "problem": state.get("problem"),
              "withinTime": elapsed <= plan["timeoutSeconds"]}
    if record["exitCode"] != 0 or crashes or record["runner"] != "exited":
        crash_details(record, run, out, started, pid)
    return record


def collect(plan, out, world, hud, driver, work):
    # run_local calls this right before it starts the game. Refuse instead of waiting for another one to end.
    run_local.ensure_no_test_instance = refuse_if_playing
    done, trouble = {}, []
    identity = read_json(out / "manifest.json", 0)
    first = steps(plan)[0]["name"]       # vanilla, or standalone in a partial run
    for step in steps(plan):
        name = step["name"]
        target = out / name
        target.mkdir()
        print(f"\n== {name}")
        if step.get("refusal"):
            probe = work / "step"
            probe.mkdir()
            record, log = probe_conflict(step, probe)
            (target / "latest.log").write_text(log, encoding="utf-8")
        else:
            if step.get("reuse") and step["reuse"] not in done:
                done[step["reuse"]] = read_json(out / step["reuse"] / "run.json", 0)
            if step.get("reuse") and not done[step["reuse"]].get("savedSettings"):
                trouble.append(f"{name}: skipped, {step['reuse']} saved no settings")
                continue
            refuse_if_playing()
            record = play(step, plan, target, world, hud, driver)
            # Gate.ps1 fails a step for each of these too, so it cannot approve what is reported here.
            if (record["problem"] or not record["booted"] or not record["worldReady"] or record["exitCode"] != 0
                    or record["runner"] != "exited"):
                trouble.append(f"{name}: {record['problem'] or 'did not finish and close cleanly, see runner.log'}")
            elif not record["origin"] or record["origin"] != done.get(first, record)["origin"]:
                trouble.append(f"{name}: camera position differs from {first}, its images are not comparable")
        for key in ("hud", "world", "worldPath"):
            record[key] = identity.get(key)
        record["java"] = gate_java()
        (target / "run.json").write_text(json.dumps(record, indent=1), encoding="utf-8")
        done[name] = record
        if record.get("withinTime") is False:
            trouble.append(f"{name}: took longer than {plan['timeoutSeconds']} s, stopped here")
            break
    return trouble


def check_pair(out, restart):
    prior = read_json(out / restart["reuse"] / "run.json", 0)
    sandbox = LOCAL / folder(restart)
    marker = sandbox / MARKER
    # A failed first launch may never save settings. Both steps are archived and replaced.
    crashed = prior.get("exitCode") != 0 or prior.get("crashReports", 0) > 0
    if (sandbox.resolve() != LOCAL.resolve() / folder(restart) or marker.is_symlink()
            or not marker.is_file() or not re.fullmatch("[0-9a-f]{32}", str(prior.get("runId")))
            or marker.read_text(encoding="utf-8") != prior["runId"]
            or not (crashed and not prior.get("savedSettings")
                    or re.fullmatch("[0-9a-f]{64}", str(prior.get("savedSettings"))))):
        raise Refused("standalone sandbox, run ID or savedSettings invalid. A full run is needed.")


def repeat_manifest(out, plan, hud, world):
    manifest = read_json(out / "manifest.json", 0)
    if not manifest or manifest.get("partial") is not False:
        raise Refused("need a full evidence manifest")
    java = gate_java()
    if manifest.get("java") != java:
        raise Refused(f"Evidence Java {manifest.get('java')} differs from Java {java}. A full run is needed.")
    if manifest.get("hud") != sha256(hud) or manifest.get("world") != world.name:
        raise Refused("HUD hash or world differs")
    if Path(manifest.get("worldPath", "")).resolve() != world.resolve():
        raise Refused("world path differs")
    names = [s["name"] for s in steps(plan)]
    if len(names) != len(plan["selected"]) or not set(names).issubset(manifest.get("steps", [])):
        raise Refused("unknown or duplicate repeat step")
    restart = plan["restart"]
    pair = {restart["reuse"], restart["name"]}
    if pair.intersection(names):
        if not pair.issubset(names):
            raise Refused("repeat standalone and restart together")
        check_pair(out, restart)
    for step in [*plan["providers"], restart]:
        name = step["name"]
        if step.get("refusal") or name in names or not (out / name).exists():
            continue
        record = read_json(out / name / "run.json", 0)
        for key in ("java", "hud", "world", "worldPath"):
            if record.get(key) != manifest.get(key):
                raise Refused(f"{name} {key} differs or is missing. A full run is needed.")
    return manifest


def archive_steps(out, manifest, names, reason, head):
    archive = out / (time.strftime("previous-%Y%m%d-%H%M%S-") + str(time.time_ns()))
    archive.mkdir()
    shutil.copy2(out / "manifest.json", archive / "manifest.json")
    manifest.setdefault("repeats", []).append(dict(steps=names, reason=reason, archive=archive.name, commit=head))
    pending = archive / "pending.json"
    pending.write_text(json.dumps(manifest, indent=1), encoding="utf-8")
    for name in names:
        if (out / name).exists():
            (out / name).rename(archive / name)
    pending.replace(out / "manifest.json")


def main():
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("--run", action="store_true", help="start the game for real; without it nothing is launched")
    ap.add_argument("--fetch", action="store_true", help="download missing public files into the dev cache first")
    ap.add_argument("--partial", action="store_true",
                    help="only the standalone and restart steps; the evidence is marked and cannot pass the whole gate")
    ap.add_argument("--world", type=Path, default=WORLDS / "seed-8675309")
    ap.add_argument("--hud", type=Path, default=BASE / "build" / "vesper-hud.jar")
    ap.add_argument("--out", type=Path, help="new evidence folder (default: dev cache, functional-gate/<time>)")
    ap.add_argument("--into", type=Path, help="repeat selected steps in existing full evidence")
    ap.add_argument("--steps", help="comma-separated names in the original plan")
    ap.add_argument("--reason", default="manual repeat to recheck existing evidence")
    a = ap.parse_args()
    out = a.out or CACHE / "functional-gate" / (time.strftime("%Y%m%d-%H%M%S") + ("-partial" if a.partial else ""))
    try:
        plan = load_plan()
        if a.partial:
            plan = only_restart(plan)
        if a.into or a.steps is not None:
            if not a.into or not a.steps or a.partial or a.out or not a.reason.strip():
                raise Refused("use --into and --steps together, without --partial or --out")
            out = a.into
            plan["selected"] = [name.strip() for name in a.steps.split(",")]
        elif out.exists():
            raise Refused(f"evidence folder already exists: {out}")
        if a.fetch:
            run_local.runtime()
            run_local.classpath()
            for step in steps(plan):
                for name in step["setup"] if step.get("refusal") else [step.get("setup")]:
                    run_local.mods(matrix.lineup(lineup(name)) or {"slugs": ["fabric-api"]}, [])
        with tempfile.TemporaryDirectory(prefix="vesper-gate-") as tmp:
            work = Path(tmp)
            problems, driver, notes = preflight(plan, a.world, a.hud, work)
            print(f"Plan: {len(steps(plan))} steps, one round, at most {plan['timeoutSeconds']} s each, evidence in {out}")
            describe(plan)
            if a.partial:
                print(PARTIAL)
            print("Checks:")
            for note in notes:
                print("  ok  ", note)
            for problem in problems:
                print("  STOP", problem)
            if problems:
                print("Not ready. No game was started.")
                return 1
            if a.into:
                repeat_manifest(out, plan, a.hud, a.world)
            if not a.run:
                print("Ready. Dry-run only, no game was started.")
                return 0
            with exclusive():
                head = subprocess.run(["git", "rev-parse", "HEAD"], cwd=HERE, capture_output=True, text=True).stdout.strip()
                names = [s["name"] for s in steps(plan)]
                if a.into:
                    manifest = repeat_manifest(out, plan, a.hud, a.world)
                    archive_steps(out, manifest, names, a.reason, head)
                else:
                    out.mkdir(parents=True)
                    (out / "manifest.json").write_text(json.dumps(
                        {"commit": head, "java": gate_java(), "partial": a.partial, "steps": names, "hud": sha256(a.hud),
                         "world": a.world.name, "worldPath": str(a.world.resolve()), "checks": notes},
                        indent=1), encoding="utf-8")
                trouble = collect(plan, out, a.world, a.hud, driver, work)
    except (Refused, SystemExit, OSError) as exc:
        print("Refused:", exc)
        return 1
    for line in trouble:
        print("INCOMPLETE", line)
    if a.partial:
        print(PARTIAL)
    print(f"\nEvidence: {out}\nEvaluate: powershell -File \"{HERE / 'Gate.ps1'}\" \"{out}\"")
    return 1 if trouble else 0


if __name__ == "__main__":
    sys.exit(main())
