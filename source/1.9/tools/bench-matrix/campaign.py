"""Owner workflow for the isolated frozen campaign."""
import argparse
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

GAME = matrix.CACHE.resolve() / "local-game"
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
    try:
        with socket.create_connection(("piston-meta.mojang.com", 443), timeout=8):
            pass
    except OSError:
        sys.exit("Minecraft downloads are unreachable. Check your internet connection and try again.")
    source = (matrix.BASE / "windows/main.go").read_text(encoding="utf8")
    name, sha = re.search(r'var java = .*?/([^/"]+\.zip)", "([a-f0-9]{64})"', source).groups()
    archive = matrix.CACHE / "java21" / name
    if matrix.PLAYER_JAVA not in name or archive.exists() and matrix.digest(archive) != sha:
        sys.exit("Restore the pinned Java archive before continuing.")


def server(args):
    answer = ROOT / "server-consent.txt"
    if args.accepted or os.getenv("VESPER_BENCH_EULA") == "accepted":
        answer.write_text("yes")
    if not answer.exists() and args.phase != "check":
        try:
            reply = input("Combat and multiplayer need a local server. Do you accept Mojang's Minecraft EULA "
                          "https://www.minecraft.net/eula ? Type yes to accept or no to skip: ").strip().lower()
        except EOFError:
            reply = ""
        if reply in ("yes", "no"):
            answer.write_text(reply)
    if not answer.exists() or answer.read_text() != "yes":
        return "Local server skipped without EULA acceptance."
    os.environ["VESPER_BENCH_EULA"] = "accepted"
    try:
        with zipfile.ZipFile(matrix.fixture.server_jar()) as jar:
            if b"\t1.21.11\t" in jar.read("META-INF/versions.list"):
                return ""
    except (SystemExit, OSError, zipfile.BadZipFile, KeyError):
        pass
    return "Local server missing or incompatible. Supply the vanilla 1.21.11 server with -Server."


def prepare(args, scene):
    path = Path(world(scene))
    if not path.exists() and args.phase != "check":
        guard()
        matrix.check_idle(ROOT)
        if scene == "fly":
            matrix.require_terrain(Path(world("normal")))
            shutil.copytree(world("normal"), path)
        else:
            subprocess.run([sys.executable, "-B", str(matrix.RUNNER), "--make-world", "8675309",
                            "--hud", str(args.jar), "--seconds", "240",
                            *(["--cpu-scene"] if scene == "far" else [])], check=True)
    matrix.require_terrain(path)
    if (path / "vesper-normal-world-rd32").is_file() != (scene == "far"):
        raise ValueError("Wrong terrain marker")


class Pause(Exception):
    pass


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
    if path.exists() and json.loads(path.read_text()) != plan:
        sys.exit("Saved plan changed. Review before restarting.")
    if not path.exists():
        path.write_text(json.dumps(plan))
    while True:
        guard()
        rc = subprocess.run([sys.executable, "-B", str(matrix.HERE / "matrix.py"),
                             "--configs", str(path), "--world", world(scene), "--batch", str(batch),
                             "--hud", str(args.jar), "--expect-hud-sha256", SHA, "--rounds", str(n)]).returncode
        if rc == 20:
            raise Pause("Paused. Paste the same line to continue.")
        if rc == 21:
            raise Pause("Time limit reached. Paste the same line next night to continue.")
        if rc != 22:  # matrix replaces both arms on resume and enforces two replacements
            if rc:
                raise ValueError("Review failed run")
            return


def band(key, interval):
    lo, _, hi = interval
    if key in paired.PRIMARY[:2]:  # harm uses off/on, display on/off
        lo, hi = -100*hi/(100+hi), -100*lo/(100+lo)
    if hi <= 0:
        words = f"{-hi:.1f}% and {-lo:.1f}% lower"
    elif lo >= 0:
        words = f"{lo:.1f}% and {hi:.1f}% higher"
    else:
        words = f"{-lo:.1f}% lower and {hi:.1f}% higher"
    return f"{paired.LABEL[key]}: between {words} with the engine."


def power(n, effect):
    second = 100*math.expm1(math.log1p(effect/100)*(paired.critical(2*n)+.842)
                            / (paired.critical(n)+.842)/math.sqrt(2))
    return (f"Estimated smallest detectable harm at 80% power from four pilot pairs: "
            f"{effect:.2f}% at {n} pairs, {second:.2f}% at {2*n} pairs if needed.")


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
        if sum(not r.get("excluded") for r in state["runs"]) != 2*target:
            return "in progress"
        result = paired.report(state, n)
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
    reasons = sorted({r.get("excluded", r["status"]) for r in state["runs"]
                      if r["status"] != "valid"})
    return f" {counts} replacement pairs. " + ", ".join(reasons) if reasons else ""


def schedule(args):
    lock = ROOT / "design.json"
    design = json.loads(lock.read_text()) if lock.exists() else {}
    lines = [socket.gethostname() + " " + args.phase + ". Input latency not measured."]
    skip = {}
    if args.phase != "report":
        reason = server(args)
        if reason:
            skip.update(dict.fromkeys(matrix.fixture.DRIVERS, reason))
        for scene in ("normal", "fly", "far"):
            try:
                prepare(args, scene)
            except Pause:
                raise
            except (Exception, SystemExit):
                skip[scene] = f"World missing or unusable. Restore {world(scene)} and resume."
    if args.phase == "check":
        print(*skip.values(), sep="\n")
        print("Input checks complete.")
        return
    ready = {}
    for renderer, scene in CELLS:
        key = renderer + "/" + scene
        batch = ROOT / f"short-{renderer}-{scene}"
        if scene in skip:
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
            lines.append(f"{key} discovery incomplete. {exc}")
    if args.phase != "short":
        for renderer, scene in ORDER:
            key = renderer + "/" + scene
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
                lines.append(f"{key} A in progress or needs review. {exc}")
    for batch in ROOT.glob("*/state.json"):
        try:
            note = notes(batch.parent)
            if note:
                lines.append(batch.parent.name + note)
        except (Exception, SystemExit):
            lines.append(batch.parent.name + " in progress or unreadable")
    summary = "\n".join(lines)
    print(summary)
    (ROOT / (args.phase + ".txt")).write_text(summary, encoding="utf8")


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
    ROOT.mkdir(parents=True, exist_ok=True)
    os.environ["VESPER_BENCH_SERVER"] = str((args.server or GAME / "server-1.21.11.jar").resolve())
    if args.phase != "report":
        preflight(args)
    try:
        schedule(args)
    except Pause as pause:
        args.phase = "report"
        schedule(args)
        print(pause)
    except (OSError, ValueError, KeyError, TypeError):
        sys.exit("Saved progress is unreadable. Check the campaign folder and try again.")


if __name__ == "__main__":
    main()
