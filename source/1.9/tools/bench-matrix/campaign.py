"""Owner workflow for the isolated frozen campaign."""
import argparse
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


def world(scene):
    if scene in matrix.fixture.DRIVERS:
        return "dedicated-flat-2201223"
    suffix = {"normal": "", "fly": "-fly", "far": "-rd32"}[scene]
    return str(GAME / "worlds" / ("seed-8675309" + suffix))


def preflight(args):
    matrix.check_idle(ROOT)
    if not args.jar or matrix.digest(args.jar) != SHA:
        sys.exit("Wrong frozen HUD")
    if args.accepted:
        os.environ["VESPER_BENCH_EULA"] = "accepted"
    server = args.server or GAME / "server-1.21.11.jar"
    os.environ["VESPER_BENCH_SERVER"] = str(server.resolve())
    with zipfile.ZipFile(matrix.fixture.server_jar()) as jar:
        if b"\t1.21.11\t" not in jar.read("META-INF/versions.list"):
            sys.exit("Require vanilla Minecraft 1.21.11 server")
    for scene in ("normal", "fly", "far"):
        path = Path(world(scene))
        matrix.require_terrain(path)
        if (path / "vesper-normal-world-rd32").is_file() != (scene == "far"):
            sys.exit("Check RD32 marker in " + str(path))
    javac = subprocess.check_output(["javac", "-version"], text=True, stderr=subprocess.STDOUT)
    if int(re.search(r"javac (\d+)", javac)[1]) < 21:
        sys.exit("Far requires javac 21+")
    source = (matrix.BASE / "windows/main.go").read_text(encoding="utf8")
    name, sha = re.search(r'var java = .*?/([^/"]+\.zip)", "([a-f0-9]{64})"', source).groups()
    archive = matrix.CACHE / "java21" / name
    if matrix.PLAYER_JAVA not in name or archive.exists() and matrix.digest(archive) != sha:
        sys.exit("Check pinned Java archive")
    if not archive.exists():
        print("Player Java archive needs verified download at first launch.")
    if (GAME / "NO-BENCHMARKS").exists() and args.phase != "check":
        sys.exit("Owner hold. Leave NO-BENCHMARKS intact.")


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
    subprocess.run([sys.executable, "-B", str(matrix.HERE / "matrix.py"),
                    "--configs", str(path), "--world", world(scene), "--batch", str(batch),
                    "--hud", str(args.jar), "--expect-hud-sha256", SHA, "--rounds", str(n)],
                   check=True)


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("phase", choices=("check", "short", "A", "report"))
    parser.add_argument("--jar", type=Path)
    parser.add_argument("--server", type=Path)
    parser.add_argument("--accepted", action="store_true")
    parser.add_argument("--dry-run", action="store_true")
    args = parser.parse_args()
    for renderer, scene in CELLS:
        for arm in frozen.pair(renderer, scene)["configs"]:
            errors = matrix.validate_config(arm)
            if errors:
                sys.exit(str(errors))
    if args.dry_run:
        print("Offline templates checked. Live inputs and pilot evidence not evaluated.")
        return
    if args.phase != "report":
        preflight(args)
    if args.phase == "check":
        print("Input checks complete. Short requires clearance.")
        return
    ROOT.mkdir(parents=True, exist_ok=True)
    lines = [socket.gethostname() + " " + args.phase + ". Input latency not measured."]
    if args.phase == "short":
        if any(ROOT.glob("A-*/state.json")):
            sys.exit("Discovery locked after A starts")
        for i, (renderer, scene) in enumerate(CELLS):
            print(f"Cell {i+1}/10. Roughly {(10-i)*20}-{(10-i)*24} minutes including this cell.", flush=True)
            run(args, ROOT / f"short-{renderer}-{scene}", frozen.pair(renderer, scene), scene, paired.PILOT)
    plans = {cell: pilot(*cell) for cell in CELLS}
    lock = ROOT / "design.json"
    design = {"/".join(cell): dict(plan=plan, pairs=n, detectable_pct=effect)
              for cell, (plan, n, effect, _) in plans.items()}
    if args.phase == "short":
        lock.write_text(json.dumps(design, indent=2))
    elif not lock.exists() or json.loads(lock.read_text()) != design:
        sys.exit("Missing or changed short design. Review before A.")
    remaining = sum(n*2*t for _, n, _, t in plans.values())
    if args.phase == "short":
        for cell, (_, n, effect, seconds) in plans.items():
            lines.append(f"{'/'.join(cell)} {n} pairs, estimated detectable harm {effect:.2f}%, {2*n*seconds/60:.0f} min")
        lines.append(f"A first look about {remaining/3600:.1f} h. All pilots valid. Start A only after visual review and clearance.")
    else:
        for (renderer, scene), (plan, n, effect, seconds) in plans.items():
            batch = ROOT / f"A-{renderer}-{scene}"
            state = matrix.load_state(batch)
            if args.phase == "A":
                print(f"{renderer} {scene}. About {remaining/60:.0f} min including this and later first looks.", flush=True)
                target = 2*n if any(r["round"] > n for r in state["runs"]) else n
                run(args, batch, plan, scene, target)
                state = matrix.load_state(batch)
            if args.phase == "report" and not state["runs"]:
                lines.append(f"{renderer}/{scene} pending")
                continue
            if state.get("identity") != plan["identity"]:
                sys.exit("Missing or mismatched A batch: " + str(batch))
            result = paired.report(state, n)
            if result["second_required"] and args.phase == "A":
                print(f"Undecided. One extra look adds about {2*n*seconds/60:.0f} min.", flush=True)
                run(args, batch, plan, scene, 2*n)
                result = paired.report(matrix.load_state(batch), n)
            result.update(machine=socket.gethostname(), renderer=renderer, scene=scene, planned=n,
                          detectable_pct=effect, interval_error=paired.ERROR)
            (batch / "paired.json").write_text(json.dumps(result, indent=2))
            bands = " ".join(f"{k} [{lo:.2f},{hi:.2f}]%" for k, (lo, _, hi) in result["harm_pct"].items())
            lines.append(f"{renderer}/{scene} {result['verdict']} ({result['pairs']} pairs) {bands}")
            remaining -= 2*n*seconds
    summary = "\n".join(lines)
    print(summary)
    (ROOT / (args.phase + ".txt")).write_text(summary, encoding="utf8")


if __name__ == "__main__":
    main()
