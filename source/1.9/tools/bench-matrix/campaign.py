"""Owner workflow for the isolated frozen campaign."""
import argparse
import http.client
from contextlib import contextmanager
import tempfile
import threading
import queue
import math
import time
import shutil
import json
import os
from pathlib import Path
import re
import socket
import statistics
import subprocess
import sys
import zipfile

import frozen
import matrix
import paired
import night_guard
import run_local

GAME = matrix.CACHE.absolute() / "local-game"
ROOT = GAME / "frozen-22"
SHA = "acb9956f8c360726e84b15e65f46c19ad2f50b73f402c102787a13e694562c5f"
CELLS = [(r, s) for s in ("normal", "combat-hud", "multiplayer", "fly", "far")
         for r in frozen.RENDERERS]


ORDER = [(r, s) for r in frozen.RENDERERS for s in frozen.SCENES[:3]] + [
    cell for cell in CELLS if cell[1] in frozen.SCENES[3:]]


def world(scene):
    if scene in matrix.fixture.DRIVERS:
        return "dedicated-flat-2201223"
    suffix = {"normal": "", "fly": "-fly", "far": "-rd32"}[scene]
    return str(GAME / "worlds" / ("seed-8675309" + suffix))


def preflight(args):
    if (GAME / "NO-BENCHMARKS").exists() and args.phase != "check":
        sys.exit("NO-BENCHMARKS is active. Wait for clearance.")
    if args.phase != "night":
        matrix.check_idle(ROOT)
    if not args.jar or matrix.digest(args.jar) != SHA:
        sys.exit("Restore the frozen 7e24bd1 HUD and try again.")
    if shutil.disk_usage(ROOT).free < 21 * 2**30:
        sys.exit("Disk space is low. Free at least 21 GB before continuing.")
    try:
        version = subprocess.check_output(["javac", "-version"], text=True, stderr=subprocess.STDOUT)
        if not re.search(r"javac 21\b", version):
            raise ValueError()
    except (OSError, ValueError, subprocess.SubprocessError):
        sys.exit("Java development tools are missing. Install JDK 21 and reopen PowerShell.")
    for attempt in range(3):
        try:
            with socket.create_connection(("piston-meta.mojang.com", 443), timeout=8):
                break
        except OSError:
            if attempt == 2:
                sys.exit("Minecraft downloads are unreachable. Check your internet connection and try again.")
            night_guard.check()
            time.sleep(2)
    source = (matrix.BASE / "windows/main.go").read_text(encoding="utf8")
    name, sha = re.search(r'var java = .*?/([^/"]+\.zip)", "([a-f0-9]{64})"', source).groups()
    archive = matrix.CACHE / "java21" / name
    if matrix.PLAYER_JAVA not in name or archive.exists() and matrix.digest(archive) != sha:
        sys.exit("Restore the pinned Java archive before continuing.")


def ask():
    if os.name == "nt" and sys.stdin.isatty():
        import msvcrt
        print("Accept Mojang's Minecraft EULA for combat and multiplayer? https://www.minecraft.net/eula "
              "[y/yes then Enter, default no after 60 seconds]", flush=True)
        end = time.monotonic() + 60
        reply = ""
        while time.monotonic() < end:
            if not msvcrt.kbhit():
                time.sleep(.1)
                continue
            char = msvcrt.getwch()
            if char in "\r\n":
                return reply.strip().lower()
            reply = reply[:-1] if char == "\b" else reply + char
        print("No answer. Continuing without combat and multiplayer.")
        return ""
    answers = queue.Queue()

    def read():
        try:
            answers.put(input("Combat and multiplayer need a local server. Accept Mojang's Minecraft EULA "
                              "https://www.minecraft.net/eula ? [y/yes, default no in 60 seconds] ").strip().lower())
        except (EOFError, OSError):
            answers.put("")

    threading.Thread(target=read, daemon=True).start()
    try:
        return answers.get(timeout=60)
    except queue.Empty:
        print("No answer. Continuing without combat and multiplayer.")
        return ""


def consent(args):
    answer = ROOT / "server-consent.txt"
    if args.accepted or os.getenv("VESPER_BENCH_EULA") == "accepted":
        answer.write_text("yes")
    if not answer.exists() and args.phase != "check":
        reply = ask()
        if reply in ("y", "yes", "no", "n"):
            answer.write_text("yes" if reply.startswith("y") else "no")
    return answer


def download_server(path):
    manifest = run_local.get("https://piston-meta.mojang.com/mc/game/version_manifest_v2.json",
                             GAME / "server-manifest.json")
    version = next(v for v in json.loads(manifest.read_bytes())["versions"] if v["id"] == "1.21.11")
    meta = run_local.get(version["url"], GAME / "server-version.json", version["sha1"], "sha1")
    server = json.loads(meta.read_bytes())["downloads"]["server"]
    run_local.get(server["url"], path, server["sha1"], "sha1")


def server(args):
    answer = getattr(args, "consent_file", None) or consent(args)
    if not answer.exists() or answer.read_text() != "yes":
        return "Local server skipped without EULA acceptance."
    os.environ["VESPER_BENCH_EULA"] = "accepted"
    try:
        if not getattr(args, "server", None) and args.phase != "check":
            download_server(GAME / "server-1.21.11.jar")
        with zipfile.ZipFile(matrix.fixture.server_jar()) as jar:
            if b"\t1.21.11\t" in jar.read("META-INF/versions.list"):
                return ""
    except (SystemExit, OSError, http.client.HTTPException, zipfile.BadZipFile, KeyError, ValueError, StopIteration):
        pass
    return "Local server missing or incompatible. Supply the vanilla 1.21.11 server with -Server."


def prepare(args, scene):
    path = Path(world(scene))
    if not path.exists() and args.phase != "check":
        guard()
        matrix.check_idle(ROOT)
        if scene == "fly":
            matrix.require_terrain(Path(world("normal")))
            with tempfile.TemporaryDirectory(dir=path.parent) as tmp:
                stage = Path(tmp) / "fly"
                shutil.copytree(world("normal"), stage)
                stage.rename(path)
        else:
            subprocess.run([sys.executable, "-B", str(matrix.RUNNER), "--make-world", "8675309",
                            "--hud", str(args.jar), "--seconds", "240",
                            *(["--cpu-scene"] if scene == "far" else [])], check=True)
    matrix.require_terrain(path)
    if (path / "vesper-normal-world-rd32").is_file() != (scene == "far"):
        raise ValueError("Wrong terrain marker")


class Exhausted(Exception):
    pass


class Pause(Exception):
    pass


STOPS = {
    20: "Paused. Paste the same line to continue.",
    21: "Time limit reached. Paste the same line next night to continue.",
    23: "This computer is on battery. Plug it in and restart the night.",
}


def stop(code):
    if code in STOPS:
        raise Pause(STOPS[code])


@contextmanager
def control():
    home = Path(os.getenv("LOCALAPPDATA", "")) / "VesperControl"
    ctl = home / "bin/vctl.cmd"
    command = str(ctl) if ctl.is_file() else shutil.which("vctl")
    if not command:
        print("Vesper Control not found. Continuing without pausing it.")
        yield
        return
    machine = json.loads((home / "local.json").read_bytes())["machine"]
    if machine not in ("desktop", "laptop"):
        raise ValueError("Unknown Vesper Control machine")
    state = home / "state/control/state"
    # Control has no ownership token. A saved marker cannot authorize resume.
    while True:
        if machine not in json.loads((state / "control.json").read_bytes())["paused_machines"]:
            sys.exit(f"Please pause Vesper Control on {machine} before the night and resume it manually afterwards.")
        if not any(json.loads(p.read_bytes()).get("current_task")
                   for p in (state / "workers").glob(machine + "-*.json")):
            break
        night_guard.wait("Vesper Control tasks to finish")
    yield


def guard():
    if time.time() + 420 >= float(os.getenv("VESPER_UNTIL", "inf")):
        raise Pause("Time limit reached. Paste the same line next night to continue.")
    if (GAME / "NO-BENCHMARKS").exists():
        raise Pause("NO-BENCHMARKS is active. Wait for clearance.")


def pilot(renderer, scene):
    batch = ROOT / ("short-" + renderer + "-" + scene)
    state = matrix.load_state(batch)
    n, effect = paired.design(paired.pairs(state))
    valid = [r for r in state["runs"] if r["status"] == "valid"]
    reports = [Path(r["out"]) / "vesper-engine.json" for r in valid if r["config"].endswith("-on")]
    plan = frozen.pair(renderer, scene, reports[0])
    if plan["identity"]["hudSha256"] != [SHA]:
        sys.exit("Unexpected discovery HUD")
    seconds = statistics.mean(r["seconds"] + 12 for r in valid)
    return plan, n, effect, seconds


def run(args, batch, plan, scene, n):
    path = batch.with_suffix(".json")
    matrix.refuse_links(path, batch, inside=True)
    if path.exists() and json.loads(path.read_text()) != plan:
        sys.exit("Saved plan changed. Review before restarting.")
    if not path.exists():
        path.write_text(json.dumps(plan))
    while True:
        guard()
        # State survives a Q or deadline during the cooldown.
        state = matrix.load_state(batch)
        for row in state["runs"]:
            if row.get("excluded") or row["status"] != "disturbed":
                continue
            count = state.get("replacements", {}).get(str(row["round"]), 0)
            if count >= 2:
                raise Exhausted("Replacement limit reached for " + row["config"])
            minutes = (10, 40)[count]
            remaining = (batch / "state.json").stat().st_mtime + minutes*60 - time.time()
            if remaining > 0:
                message = f"{batch.name} disturbed, waiting up to {minutes} minutes"
                with (ROOT / "waits.log").open("a") as log:
                    print(time.ctime(), message, file=log)
                for _ in range(math.ceil(min(remaining, minutes*60)/30)):
                    guard()
                    if "VESPER_UNTIL" in os.environ:
                        try:
                            night_guard.wait(message)
                        except SystemExit as exc:
                            stop(exc.code)
                            raise
                    else:
                        time.sleep(30)
        guard()
        rc = subprocess.run([sys.executable, "-B", str(matrix.HERE / "matrix.py"),
                             "--configs", str(path), "--world", world(scene), "--batch", str(batch),
                             "--hud", str(args.jar), "--expect-hud-sha256", SHA, "--rounds", str(n)]).returncode
        stop(rc)
        if rc != 22:  # matrix replaces both arms on resume and enforces two replacements
            if rc:
                state = matrix.load_state(batch)
                for row in state["runs"]:
                    if (not row.get("excluded") and row["status"] != "valid"
                            and state.get("replacements", {}).get(str(row["round"]), 0) >= 2):
                        raise Exhausted("Replacement limit reached for " + row["config"])
                raise ValueError("Review failed run")
            return


def band(key, interval):
    lo, _, hi = interval
    if key in paired.PRIMARY[:2]:  # harm uses off/on, display on/off
        lo, hi = -100*hi/(100+hi), -100*lo/(100+lo)
    def value(x):
        worse = x < 0 if key in paired.PRIMARY[:2] else x > 0
        if not x:
            return "0% (unchanged)"
        return f"{abs(x):.1f}% {'lower' if x < 0 else 'higher'} ({'worse' if worse else 'better'})"
    return f"{paired.LABEL[key]}: between {value(lo)} and {value(hi)} with the engine."


def power(n, effect):
    second = 100*math.expm1(math.log1p(effect/100)*(paired.critical(2*n)+.842)
                            / (paired.critical(n)+.842)/math.sqrt(2))
    return (f"Estimated loss needed for a slower verdict at 80% power (pilot noise, 3% margin): "
            f"{3+1.03*effect:.2f}% at {n} pairs, {3+1.03*second:.2f}% at {2*n} pairs. "
            "Smaller losses are not ruled out.")


def comparison(args, batch, scene, spec):
    n, plan = spec["pairs"], spec["plan"]
    state = matrix.load_state(batch)
    live = args.phase != "report"
    target = 2*n if any(r["round"] > n for r in state["runs"]) else n
    while True:
        if live:
            run(args, batch, plan, scene, target)
            state = matrix.load_state(batch)
        if not state["runs"]:
            return "not started"
        if state.get("identity") != plan["identity"]:
            return "inputs changed, review this cell"
        if any(not r.get("excluded") and r["status"] != "valid" for r in state["runs"]):
            return "needs a look"
        if sum(not r.get("excluded") for r in state["runs"]) != 2*target:
            return "in progress"
        result = paired.report(state, n)
        discovery = ROOT / batch.name.replace("A-", "short-", 1)
        paired.review(result, matrix.load_state(discovery))
        if not live or not result["second_required"]:
            break
        target = 2*n
    renderer = batch.name.split("-")[1]
    result.update(machine=socket.gethostname(), renderer=renderer, scene=scene, planned=n,
                  detectable_pct=spec["detectable_pct"], interval_error=paired.ERROR)
    if live:
        (batch / "paired.json").write_text(json.dumps(result, indent=2))
    off, on = result["stutters"]
    words = " ".join(band(k, v) for k, v in result["harm_pct"].items())
    missing = " ".join(paired.LABEL[k]+" unavailable." for k in result["unavailable"])
    status = "in progress" if result["second_required"] else "finished"
    return (f"{status}, {result['verdict']} ({target} pairs). {words} {missing} "
            f"Runs with stutter: engine off {off}, engine on {on}.")


def notes(batch):
    state = matrix.load_state(batch)
    counts = sum(state.get("replacements", {}).values())
    reasons = sorted({r.get("config", "unknown arm") + " " + r.get("excluded", r["status"])
                      + " " + ", ".join(r.get("reasons", [])) for r in state["runs"]
                      if r["status"] != "valid"})
    return f" {counts} replacement pairs. " + ", ".join(r.strip() for r in reasons) if reasons else ""


def schedule(args, retry=None):
    lock = ROOT / "design.json"
    design = json.loads(lock.read_text()) if lock.exists() else {}
    lines = [socket.gethostname() + " " + args.phase + ". Input latency not measured."]
    history = ROOT / "reasons.json"
    reasons = json.loads(history.read_bytes()) if history.exists() else []

    def record(message):
        if message not in reasons:
            reasons.append(message)
            tmp = history.with_suffix(".tmp")
            tmp.write_text(json.dumps(reasons))
            tmp.replace(history)

    skip = {}
    pending = set()
    if args.phase != "report":
        reason = server(args)
        if reason:
            record("combat-hud and multiplayer skipped. " + reason)
            skip.update(dict.fromkeys(matrix.fixture.DRIVERS, reason))
        for scene in ("normal", "fly", "far"):
            try:
                prepare(args, scene)
            except Pause:
                raise
            except (Exception, SystemExit) as exc:
                if isinstance(exc, SystemExit):
                    stop(exc.code)
                if isinstance(exc, subprocess.CalledProcessError):
                    stop(exc.returncode)
                skip[scene] = f"World missing or unusable. Restore {world(scene)} and resume."
                record(scene + " skipped. " + skip[scene])
    if args.phase == "check":
        print(*skip.values(), sep="\n")
        print("Input checks complete.")
        return
    ready = {}
    for renderer, scene in CELLS:
        key = renderer + "/" + scene
        if retry is not None and key not in retry:
            continue
        batch = ROOT / f"short-{renderer}-{scene}"
        if scene in skip:
            if "EULA" not in skip[scene]:
                pending.add(key)
            lines.append(key + " skipped. " + skip[scene])
            continue
        try:
            if args.phase == "report":
                if key in design:
                    ready[key] = design[key]
                    lines.append(key + " discovery finished." + notes(batch))
                else:
                    lines.append(key + " discovery " + ("in progress" if matrix.load_state(batch)["runs"]
                                                       else "not started") + notes(batch))
                continue
            if key not in design and (ROOT / f"A-{renderer}-{scene}" / "state.json").exists():
                raise ValueError("Missing original design")
            if key not in design and args.phase in ("night", "short"):
                run(args, batch, frozen.pair(renderer, scene), scene, paired.PILOT)
            plan, n, effect, seconds = pilot(renderer, scene)
            spec = dict(plan=plan, pairs=n, detectable_pct=effect)
            if design.get(key, spec) != spec or args.phase == "A" and key not in design:
                raise ValueError("Missing or changed design")
            design[key] = spec
            tmp = lock.with_suffix(".tmp")
            tmp.write_text(json.dumps(design, indent=2))
            tmp.replace(lock)
            ready[key] = spec
            lines.append(f"{key} discovery finished. {power(n, effect)} First look about "
                         f"{2*n*seconds/60:.0f} minutes." + notes(batch))
        except Pause:
            raise
        except (Exception, SystemExit) as exc:
            record(f"{key} discovery incomplete. {exc}")
            if not isinstance(exc, Exhausted):
                pending.add(key)
    if args.phase != "short":
        for renderer, scene in ORDER:
            key = renderer + "/" + scene
            if retry is not None and key not in retry:
                continue
            if key not in ready:
                lines.append(key + " A not started without valid discovery.")
                continue
            batch = ROOT / f"A-{renderer}-{scene}"
            spec = ready[key]
            try:
                message = comparison(args, batch, scene, spec)
                lines.append(f"{key} A {message}" + notes(batch) + " " +
                             power(spec["pairs"], spec["detectable_pct"]))
            except Pause:
                raise
            except (Exception, SystemExit) as exc:
                record(f"{key} A in progress or needs review. {exc}")
                if not isinstance(exc, Exhausted):
                    pending.add(key)
    for batch in ROOT.glob("*/state.json"):
        try:
            note = notes(batch.parent)
            if note:
                lines.append(batch.parent.name + note)
        except (Exception, SystemExit):
            lines.append(batch.parent.name + " in progress or unreadable")
    if (ROOT / "power.log").exists():
        lines.append("Power at last check: " + (ROOT / "power.log").read_text().splitlines()[-1])
    if (ROOT / "waits.log").exists():
        lines.extend((ROOT / "waits.log").read_text().splitlines())
    lines.extend("History: " + reason for reason in reasons)
    summary = "\n".join(lines)
    print(summary)
    (ROOT / (args.phase + ".txt")).write_text(summary, encoding="utf8")
    return pending


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("phase", choices=("night", "check", "short", "A", "report"))
    parser.add_argument("--jar", type=Path)
    parser.add_argument("--server", type=Path)
    parser.add_argument("--accepted", action="store_true")
    parser.add_argument("--dry-run", action="store_true")
    args = parser.parse_args()
    if args.phase != "report":
        for renderer, scene in CELLS:
            for arm in frozen.pair(renderer, scene)["configs"]:
                errors = matrix.validate_config(arm)
                if errors:
                    sys.exit(str(errors))
    if args.dry_run:
        print("Offline templates checked.")
        return
    matrix.refuse_links(ROOT, inside=True)
    ROOT.mkdir(parents=True, exist_ok=True)
    os.environ["VESPER_BENCH_SERVER"] = str((args.server or GAME / "server-1.21.11.jar").resolve())
    try:
        if args.phase == "report":
            schedule(args)
            return
        args.consent_file = consent(args)
        if args.phase == "night":
            os.environ["VESPER_POWER_LOG"] = str(ROOT / "power.log")
            restore = matrix.keep_awake()
            try:
                night_guard.check()
                preflight(args)
                with control():
                    matrix.check_idle(ROOT)
                    retry = None
                    while True:
                        retry = schedule(args, retry)
                        if not retry:
                            break
                        if "VESPER_UNTIL" not in os.environ:
                            break
                        night_guard.wait("another turn for open cells")
                        guard()
            finally:
                if restore:
                    restore()
            args.phase = "report"
            schedule(args)
        else:
            preflight(args)
            schedule(args)
    except subprocess.SubprocessError as exc:
        args.phase = "report"
        schedule(args)
        sys.exit(f"Campaign command failed: {exc}")
    except (SystemExit, Pause) as exc:
        if isinstance(exc, SystemExit):
            if exc.code not in (20, 21, 23):
                raise
            exc = Pause(STOPS[exc.code])
        args.phase = "report"
        schedule(args)
        print(exc)
    except (OSError, ValueError, KeyError, TypeError):
        sys.exit("Saved progress is unreadable. Check the campaign folder and try again.")


if __name__ == "__main__":
    main()
