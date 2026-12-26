#!/usr/bin/env python3
"""First real start of Vesper's own Vulkan renderer, for a person. Without --run it is a dry-run and starts no game.

  py start.py                  check everything and print the plan
  py start.py --run            play it: one start with OpenGL, then the same with Vulkan, then the result (also in the clipboard)
  py start.py --run --sodium   later: the same with Fabric API, Sodium and Lithium (the world has no terrain on Vulkan yet)

Every start goes through tools/local-game/run_local.py: offline test user, own folder, copied test world, shared GPU lock, and only
the process it started is ever stopped. A picture test: no benchmark, no frame rates. See README.md.
"""
import argparse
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

HERE = Path(__file__).resolve().parent
TOOLS = HERE.parent
BASE = TOOLS.parent
sys.path.insert(0, str(TOOLS / "local-game"))
import run_local   # noqa: E402  the only launcher

CACHE = run_local.CACHE
LOCAL = CACHE / "local-game"
WORLDS = LOCAL / "worlds"
MARKER = ".vesper-vulkan-start"
CRASH_MARK = "vesper-vulkan-running"      # VkGame.MARKER: left behind by a start on Vulkan that ended badly
SECONDS = 300                             # hard limit of each start
SPARE = 3 << 30
SODIUM_PART = BASE / "hud" / "sodium-vulkan"
SODIUM_JAR = "sodium-fabric-0.8.12+mc1.21.11.jar"
TEST_JAR = "vesper-sodium-vulkan-TEST-ONLY.jar"
SAME, LITTLE = 0.01, 0.05                 # share of a picture that may differ
GAME = re.compile(r"net\.minecraft|net\.fabricmc|knotclient|--gamedir|minecraft|launchwrapper|modlauncher", re.I)
FIRST_OPTIONS = 'renderClouds:"false"\ntutorialStep:none\n'
# In the order of StartDriver.plan(); test_start.py compares the two.
PICTURES = ["blocks", "water", "mobs", "landscape", "clouds", "night", "hud", "inventory", "chat", "settings", "back",
            "small-window", "fullscreen", "window-again"]
MOVING = {"water", "clouds", "chat"}      # differ a little between any two starts: waves, drifting clouds, blinking cursor


class Refused(Exception):
    pass


# ---- plan ----
def starts(sodium):
    """The two starts: name, setup for run_local, properties. They differ in the switch only."""
    slugs = ["fabric-api", "sodium", "lithium"] if sodium else ["fabric-api"]
    tail = "-sodium" if sodium else ""
    vulkan = {"vesper.engine.vkgame": "on"}
    if sodium:
        vulkan["vesper.vkgame.sodiumWithoutTerrain"] = "true"   # Vesper's chunk renderer is not connected to the game yet
    return [("opengl", {"name": "vulkan-start-opengl" + tail, "slugs": slugs}, {}),
            ("vulkan", {"name": "vulkan-start-vulkan" + tail, "slugs": slugs}, vulkan)]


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
        raise Refused("Minecraft is already running, please close it first: " + ", ".join(found))


@contextlib.contextmanager
def exclusive(wait=5):
    """The shared GPU lock from the first folder cleanup to the last copied file. run_local takes the same lock for each game and
    would wait for ours, so its own calls do nothing meanwhile."""
    take, release = run_local.take_lock, run_local.release_lock
    take(wait)
    run_local.take_lock, run_local.release_lock = lambda *_: None, lambda: None
    try:
        yield
    finally:
        run_local.take_lock, run_local.release_lock = take, release
        release()


def fresh_folder(name):
    """Empty one of this tool's own game folders. Anything without the marker, or behind a link, is left alone."""
    path = LOCAL / name
    if path.exists():
        if path.resolve() != LOCAL.resolve() / name or not (path / MARKER).is_file():
            raise Refused(f"{path} was not made by this tool")
        shutil.rmtree(path)
    path.mkdir(parents=True)
    (path / MARKER).write_text("isolated test folder of tools/vulkan-start\n", encoding="utf-8")
    (path / "options.txt").write_text(FIRST_OPTIONS, encoding="utf-8")
    return path


# ---- checks ----
def java21(places=None):
    """A Java 21 found by the version in its `release` file; nothing is started for this."""
    if places is None:
        env = [os.environ.get("VESPER_TEST_JAVA"), shutil.which("java")]
        places = [Path(p) for p in env if p]
        if os.environ.get("JAVA_HOME"):
            places.append(Path(os.environ["JAVA_HOME"]) / "bin" / "java.exe")
        places += sorted((CACHE / "java21").glob("*/bin/java.exe"), reverse=True)
        files = Path(os.environ.get("ProgramFiles", "C:/Program Files"))
        for maker in ("Eclipse Adoptium", "Java", "Zulu", "Microsoft"):
            places += sorted((files / maker).glob("*21*/bin/java.exe"), reverse=True)
    for exe in places:
        release = exe.parent.parent / "release"
        if exe.is_file() and release.is_file() and re.search(r'^JAVA_VERSION="21[."]', release.read_text(encoding="utf-8"), re.M):
            return str(exe)
    raise Refused("no Java 21 found")


def cached_only(missing):
    """Stands in for run_local.get, so neither a check nor a start can download."""
    def get(url, dest, digest=None, algo="sha512"):
        dest = Path(dest)
        if not dest.is_file() or not dest.stat().st_size:
            missing.append(f"not downloaded yet: {dest.name}")
        elif digest and hashlib.new(algo, dest.read_bytes()).hexdigest() != digest:
            missing.append(f"wrong {algo}: {dest.name}")
        return dest
    return get


def check_hud(hud):
    if not hud.is_file():
        return [f"no Vesper jar at {hud} (it is made by tools/build-hud.sh)"]
    want = {f"vesper/engine/{p.stem}.class" for p in (BASE / "hud/src/vesper/engine").glob("*.java") if not p.stem.endswith("Check")}
    try:
        with zipfile.ZipFile(hud) as jar:
            names = set(jar.namelist())
    except (OSError, zipfile.BadZipFile) as exc:
        return [f"unreadable Vesper jar: {exc}"]
    out = []
    if want - names:
        out.append("the Vesper jar is not from this source, missing " + ", ".join(sorted(want - names)[:5]))
    if any(n.startswith("vesper/engine/sodiumvk/") for n in names):
        out.append("the Vesper jar contains the test part for Sodium, which must never be in it")
    return out


# ---- the two test-only jars ----
def javac(sources, out, classpath, *extra):
    out.mkdir(parents=True, exist_ok=True)
    done = subprocess.run(["javac", "-proc:none", "--release", "21", "-nowarn", "-encoding", "UTF-8", "-cp", os.pathsep.join(map(str, classpath)),
                           *extra, "-d", str(out), *map(str, sources)], capture_output=True, text=True, timeout=180)
    if done.returncode:
        raise Refused("javac: " + done.stderr.strip()[:800])


def game_classes():
    cache = run_local.HUD_CACHE
    return [cache / "mapped.jar", cache / "loader.jar", cache / "libs" / "*"]


def pack(path, meta, classes, more=()):
    with zipfile.ZipFile(path, "w", zipfile.ZIP_DEFLATED) as jar:
        jar.writestr("fabric.mod.json", json.dumps({"schemaVersion": 1, "version": "1.0.0", "environment": "client", **meta}))
        for name, text in more:
            jar.writestr(name, text)
        for item in sorted(classes.rglob("*.class")):
            jar.write(item, item.relative_to(classes).as_posix())
    return path


def build_driver(work):
    classes = work / "driver"
    gate = TOOLS / "functional-gate" / "driver"
    javac([*sorted((HERE / "driver").glob("*.java")), gate / "GateAim.java", gate / "GateCoords.java"], classes, game_classes())
    mixins = {"required": True, "package": "vesper.gatedriver.start", "compatibilityLevel": "JAVA_21",
              "client": ["StartTick", "StartFrame"], "injectors": {"defaultRequire": 1}}
    return pack(work / "vesper-start-driver.jar", {"id": "vesper_start_driver", "mixins": ["startdriver.mixins.json"]}, classes,
                [("startdriver.mixins.json", json.dumps(mixins))])


def build_sodium_part(work, hud, sodium=None):
    """hud/sodium-vulkan as a mod of its own. No build script knows this folder; the jar lives in a temporary folder and in the
    isolated game folder only. VkSodium finds the classes by name, whichever jar they are in."""
    sodium = sodium or CACHE / "mods" / SODIUM_JAR
    classes = work / "sodium-vulkan"
    javac(sorted(SODIUM_PART.rglob("*.java")), classes, [hud, sodium, *game_classes()])
    return pack(work / TEST_JAR, {"id": "vesper_sodium_vulkan_test", "name": "Vesper test only: Sodium on Vulkan, not for release",
                                  "depends": {"minecraft": "1.21.11", "sodium": "0.8.12", "vesperhud": "*"}}, classes)


# ---- before the start ----
def size(path):
    return sum(f.stat().st_size for f in Path(path).rglob("*") if f.is_file())


def preflight(plan, world, hud, work):
    """Everything that can be checked without the game. Returns (problems, extra jars, notes)."""
    problems, notes, extra, missing = [], [], {}, []
    download, run_local.get = run_local.get, cached_only(missing)
    try:
        if (LOCAL / "NO-BENCHMARKS").exists():
            problems.append(f"this computer is marked as not allowed to start the game ({LOCAL / 'NO-BENCHMARKS'})")
        try:
            os.environ["VESPER_TEST_JAVA"] = java21()
            notes.append(f"Java 21: {os.environ['VESPER_TEST_JAVA']}")
        except Refused as exc:
            problems.append(str(exc))
        if not shutil.which("javac"):
            problems.append("javac is not on PATH")
        try:
            notes.append(f"game files: {len(run_local.classpath()[0])}")
        except (OSError, ValueError, KeyError, StopIteration) as exc:
            missing.append(f"game or loader description: {exc}")
        needed = 0
        for name, setup, _ in plan:
            jars = run_local.mods(setup, [])
            notes.append(f"{name}: {', '.join(j.name for j in jars)}")
            needed += sum(j.stat().st_size for j in jars if j.is_file())
            path = LOCAL / setup["name"]
            if path.exists() and not (path / MARKER).is_file():
                problems.append(f"{path} was not made by this tool")
    finally:
        run_local.get = download
    problems += dict.fromkeys(missing)
    if WORLDS.resolve() not in world.resolve().parents or not (world / "level.dat").is_file():
        problems.append(f"no test world at {world} (it has to be a template inside {WORLDS})")
    else:
        needed += 4 * size(world)
    problems += (bad := check_hud(hud))
    free = shutil.disk_usage(CACHE).free if CACHE.is_dir() else 0
    if free < needed + SPARE:
        problems.append("not enough free disk space")
    try:
        extra = {name: [build_driver(work)] for name, _, _ in plan}
        notes.append("the in-game driver compiles")
        if "sodium" in plan[1][1]["slugs"] and not bad and not missing:
            extra["vulkan"].append(build_sodium_part(work, hud))
            notes.append(f"{TEST_JAR} compiles")
        javac([HERE / "Compare.java"], work / "compare", ["."])
    except (Refused, OSError, subprocess.SubprocessError) as exc:
        problems.append(str(exc))
    try:
        refuse_if_playing()
        notes.append("no other game is running")
    except Refused as exc:
        problems.append(str(exc))
    return problems, extra, notes


# ---- one start ----
def read_json(path, since=0.0):
    try:
        if path.stat().st_mtime >= since:
            value = json.loads(path.read_text(encoding="utf-8"))
            return value if isinstance(value, dict) else {}
    except (OSError, ValueError):
        pass
    return {}


def read_text(path):
    try:
        return path.read_text(encoding="utf-8", errors="replace")
    except OSError:
        return ""


def keep(source, target, since):
    """Copy only what this start wrote."""
    if source.is_file() and source.stat().st_mtime >= since:
        target.parent.mkdir(parents=True, exist_ok=True)
        shutil.copy2(source, target)
        return True
    return False


def play(name, setup, props, extra, out, world, hud):
    run = fresh_folder(setup["name"])
    out.mkdir(parents=True)
    setup_file = out / "setup.json"
    setup_file.write_text(json.dumps(setup, indent=1), encoding="utf-8")
    # "legacy": plain memory and collector flags. The launcher's tuned ones are chosen for Java 25. The driver may be silent for a
    # while, so a quiet log is no hang: only the hard limit ends a start.
    argv = ["run_local.py", "--setup-file", str(setup_file), "--world", str(world), "--hud", str(hud), "--label", "vulkan-start-" + name,
            "--collector", "legacy", "--seconds", str(SECONDS), "--freeze", str(SECONDS), "--prop", "vesper.bench.join.delay=2000"]
    for jar in extra:
        argv += ["--mod-jar", str(jar)]
    for key, value in props.items():
        argv += ["--prop", f"{key}={value}"]
    started = time.time() - 1            # file times can be slightly coarser than the clock
    before, results = sys.argv, run_local.RESULTS
    with (out / "runner.log").open("w", encoding="utf-8") as log, contextlib.redirect_stdout(log):
        sys.argv, run_local.RESULTS = argv, out / "runner"
        try:
            run_local.main()
        except (SystemExit, OSError, ValueError, subprocess.SubprocessError) as exc:
            print("Runner stopped:", exc)     # also after the game ended, in its crash analysis: what was written is still kept
        finally:
            sys.argv, run_local.RESULTS = before, results
    ended = re.search(r"^Status (.*), exit code (-?\d+) after", read_text(out / "runner.log"), re.M)
    for file in ("logs/latest.log", "local-run.log", "vesper-engine.json", "vesper-start.json", "options.txt"):
        keep(run / file, out / Path(file).name, started)
    for picture in PICTURES:
        keep(run / "screenshots" / f"start-{picture}.png", out / f"{picture}.png", started)
    crashes = [f.name for f in [*run.glob("crash-reports/*.txt"), *run.glob("hs_err_pid*.log")]
               if keep(f, out / "crash-reports" / f.name, started)]
    config = read_text(run / "config" / "vesper-engine.properties")
    record = {"exitCode": int(ended.group(2)) if ended else None, "ended": ended.group(1) if ended else None, "crashReports": crashes,
              "crashMarkLeft": (run / CRASH_MARK).exists(),
              "switchStored": bool(re.search(r"^\s*vkgame\s*[=:]\s*on\s*$", config, re.M | re.I))}
    (out / "run.json").write_text(json.dumps(record, indent=1), encoding="utf-8")
    return record


def compare(out, work):
    target = out / "compared"
    target.mkdir()
    try:
        done = subprocess.run(["java", "-cp", str(work / "compare"), "Compare", str(out / "opengl"), str(out / "vulkan"), str(target), *PICTURES],
                              capture_output=True, text=True, timeout=300)
        text = done.stdout + done.stderr
    except (OSError, subprocess.SubprocessError) as exc:
        text = f"not compared: {exc}\n"       # the rest of the result still counts
    (target / "numbers.txt").write_text(text, encoding="utf-8")


# ---- the result, read from the evidence folder only ----
def renderer(folder):
    """("vulkan" | "opengl" | "none" | "unknown", why) for one start."""
    entry = (read_json(folder / "vesper-engine.json").get("modules") or {}).get("vkgame") or {}
    log = read_text(folder / "local-run.log")
    shown = entry.get("framesShown") or 0
    if shown or "vkgame shows the game with Vulkan" in log:
        return "vulkan", str(entry.get("device") or "")
    if entry.get("drawsTheGame") or "vkgame the window is made for Vulkan" in log:
        return "none", str(entry.get("reason") or "it ended before the first picture")
    why = entry.get("reasonsForOpenGl") or re.findall(r"vkgame the game uses OpenGL: (.*)", log)[:1]
    if why:
        return "opengl", "; ".join(map(str, why))
    if entry.get("state") == "off" and entry.get("reason"):
        return "opengl", str(entry["reason"])
    return "unknown", "the game ended before it chose"


def crashed(record):
    """What went wrong with the process itself, or None. Closed at the time limit is no crash."""
    if record.get("crashReports"):
        return "yes, report: " + record["crashReports"][0]
    if record.get("ended") in ("timeout", "frozen"):
        return None
    if record.get("ended") is None:
        return "not known, the game was not started or its end was not seen"
    return None if record.get("exitCode") == 0 else f"yes, exit code {record.get('exitCode')}"


def progress(folder, record):
    """How far the driver came. (finished, words)"""
    state = read_json(folder / "vesper-start.json")
    if state.get("finished") is True:
        return True, f"yes, all {len(state.get('steps', []))} steps"
    steps = re.findall(r"Vesper start: step (\S+)", read_text(folder / "local-run.log"))
    where = f"at step {steps[-1]}" if steps else "before the test world was open"
    if state.get("problem"):
        return False, f"no, it stopped {where}: {state['problem']}"
    if record.get("ended") in ("timeout", "frozen"):
        return False, f"no, it hung {where} and was closed after {SECONDS} seconds"
    return False, f"no, it ended {where}"


def pictures(out):
    """[(name, problem or None, share that differs)]"""
    rows = []
    for line in read_text(out / "compared" / "numbers.txt").splitlines():
        part = line.split("\t")
        if len(part) == 4 and part[0] in PICTURES and part[2].isdigit() and part[3].isdigit():
            rows.append((part[0], None if part[1] == "ok" else part[1], int(part[2]) / max(1, int(part[3]))))
    return rows


def percent(share):
    return "0%" if share == 0 else "under 0.1%" if share < 0.001 else f"{share * 100:.1f}%"


def result(out):
    """(good, text) in plain words."""
    folder, info = out / "vulkan", read_json(out / "manifest.json")
    record, reference = read_json(folder / "run.json"), read_json(out / "opengl" / "run.json")
    what, why = renderer(folder)
    crash = crashed(record)
    finished, how = progress(folder, record)
    base_ok, base_how = progress(out / "opengl", reference)
    entry = (read_json(folder / "vesper-engine.json").get("modules") or {}).get("vkgame") or {}
    head = {"vulkan": "The game RAN ON VULKAN.", "opengl": "The game ran on OPENGL, not on Vulkan.",
            "none": "Vulkan was started, but NO PICTURE was shown.", "unknown": "It is NOT KNOWN what the game ran on."}[what]
    lines = [f"VESPER VULKAN START  {info.get('time', '')}", head, f"{'Graphics card' if what == 'vulkan' else 'Why'}: {why or 'not named'}",
             f"Crash: {crash or 'no'}", f"Finished: {how}"]
    if what == "vulkan" and entry.get("state") == "off" and entry.get("reason"):
        lines.append(f"Trouble on Vulkan: {entry['reason']}")
    if entry.get("lastCallThatHung"):
        lines.append(f"The graphics driver hung: {entry['lastCallThatHung']}")
    if entry.get("postEffectsLeftOut"):
        lines.append("Effects left out: " + "; ".join(map(str, entry["postEffectsLeftOut"])))
    if not base_ok or crashed(reference):
        lines.append(f"The OpenGL start for comparison had a problem too. Crash: {crashed(reference) or 'no'}. Finished: {base_how}")
    if info.get("sodium"):
        lines.append("With Sodium and Lithium. The world has no terrain on Vulkan yet: that is expected here.")
    rows = pictures(out)
    lines.append("")
    if what == "opengl":
        lines.append("Pictures: both starts used OpenGL, so they say nothing about Vulkan.")
    elif not rows:
        lines.append("Pictures: none could be compared.")
    else:
        same = [f"{n} {percent(s)}" for n, bad, s in rows if not bad and s <= SAME]
        little = [f"{n} {percent(s)}" for n, bad, s in rows if not bad and SAME < s <= LITTLE]
        much = [f"{n} {percent(s)}" for n, bad, s in rows if not bad and s > LITTLE]
        broken = [f"{n} ({bad})" for n, bad, _ in rows if bad]
        lines.append(f"Pictures, and how much of each differs from OpenGL ({len(rows)}):")
        for title, items in (("As OpenGL", same), ("A little different", little), ("CLEARLY DIFFERENT", much), ("NO COMPARISON", broken)):
            if items:
                lines.append(f"  {title}: {', '.join(items)}")
        if any(n in MOVING and s > SAME for n, _, s in rows):
            lines.append(f"  ({', '.join(sorted(MOVING))} move by themselves and differ a little in any two starts.)")
    lines.append("")
    if record.get("switchStored"):
        lines.append("Next start: WARNING, the Vulkan switch was stored in the test folder.")
    else:
        lines.append("Next normal start: OpenGL. Vulkan was on for this one test only.")
    lines += ["Your own profiles, accounts and worlds were not used.", f"Version: {str(info.get('commit') or 'not known')[:10]}", f"Details: {out}"]
    good = what == "vulkan" and not crash and finished and entry.get("state") != "off"
    return good, "\n".join(lines).encode("ascii", "replace").decode("ascii") + "\n"


def clipboard(text):
    try:
        subprocess.run(["clip"], input=text.encode("ascii", "replace"), check=True, timeout=15)
        return True
    except (OSError, subprocess.SubprocessError):
        return False


def tell(text):
    print("\n" + "=" * 70 + "\n" + text + "=" * 70)
    print("Done. This text is copied already: click into the chat and press Ctrl+V." if clipboard(text)
          else "Done. Please select the text between the two lines with the mouse, copy it (Ctrl+C) and send it back.")


# ---- main ----
def main(argv=None):
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("--run", action="store_true", help="really start the game, twice; without it nothing is launched")
    ap.add_argument("--sodium", action="store_true", help="with Sodium and Lithium, and Vesper's test-only part for Sodium")
    ap.add_argument("--world", type=Path, default=WORLDS / "seed-8675309")
    ap.add_argument("--hud", type=Path, default=BASE / "build" / "vesper-hud.jar")
    a = ap.parse_args(argv)
    out = CACHE / "vulkan-start" / (time.strftime("%Y%m%d-%H%M%S") + ("-sodium" if a.sodium else ""))
    plan = starts(a.sodium)
    try:
        if a.run:
            print("Getting ready. This can take a moment.", flush=True)
            run_local.classpath()                       # public files with a checksum, only what is missing
            run_local.mods(plan[0][1], [])
        with tempfile.TemporaryDirectory(prefix="vesper-vulkan-start-") as tmp:
            work = Path(tmp)
            problems, extra, notes = preflight(plan, a.world, a.hud, work)
            if not a.run:
                print(f"Plan: {len(plan)} starts, at most {SECONDS} s each, {len(PICTURES)} pictures in each. Evidence would be in {out}")
                for name, setup, props in plan:
                    print(f"  {name}: {LOCAL / setup['name']}  " + " ".join(f"-D{k}={v}" for k, v in props.items()))
                for note in notes:
                    print("  ok  ", note)
                for problem in problems:
                    print("  STOP", problem)
                print("Not ready. No game was started." if problems else "Ready. Dry-run only, no game was started.")
                return 1 if problems else 0
            if problems:
                raise Refused("\n  ".join(problems))
            with exclusive():
                # run_local calls this right before it starts the game: refuse instead of waiting for another one to end.
                run_local.ensure_no_test_instance = refuse_if_playing
                run_local.get = cached_only([])
                out.mkdir(parents=True)
                head = subprocess.run(["git", "rev-parse", "HEAD"], cwd=HERE, capture_output=True, text=True).stdout.strip()
                (out / "manifest.json").write_text(json.dumps({"time": time.strftime("%Y-%m-%d %H:%M"), "commit": head, "sodium": a.sodium,
                                                               "hud": hashlib.sha256(a.hud.read_bytes()).hexdigest(), "world": a.world.name,
                                                               "checks": notes}, indent=1), encoding="utf-8")
                print("Minecraft now starts twice, plays by itself and closes. Please do not touch mouse and keyboard.\n"
                      f"This takes {2 * SECONDS // 60} minutes at most. If a message box appears, click OK.", flush=True)
                for number, (name, setup, props) in enumerate(plan, 1):
                    print(f"Start {number} of {len(plan)}: {'the new way (Vulkan)' if name == 'vulkan' else 'the usual way (OpenGL), to compare with'} ...", flush=True)
                    refuse_if_playing()
                    play(name, setup, props, extra[name], out / name, a.world, a.hud)
            print("Comparing the pictures ...", flush=True)
            compare(out, work)
    except (Refused, SystemExit, OSError, subprocess.SubprocessError) as exc:
        text = (f"VESPER VULKAN START\nIt did NOT finish. Reason:\n  {exc}\nUnless it asks you to close Minecraft, there is nothing for you to repair: just send this text.\n"
                "Your own profiles, accounts and worlds were not used.\n")
        if out.is_dir():
            text += f"Details: {out}\n"
        if a.run:
            tell(text)
        else:
            print(text)
        return 1
    good, text = result(out)
    (out / "result.txt").write_text(text, encoding="ascii")
    tell(text)
    return 0 if good else 1


if __name__ == "__main__":
    sys.exit(main())
