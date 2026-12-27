#!/usr/bin/env python3
"""Benchmark matrix: run named mod lineups several times each, interleaved, on this PC's GPU.

Calls tools/local-game/run_local.py for every run, so all of its guarantees apply: identical no-throttle options
(no VSync, no frame cap, no inactivity or unfocused throttling, dynamic-fps excluded), the shared GPU lock, a hard
timeout with the game killed afterwards, and invalid-run detection (exit 3). The runner samples resources and archives reports.
Rounds interleave all selected configs and balance pair precedence by default. State is saved after every run in <batch>/state.json, so an interrupted
batch resumes where it stopped:

  py matrix.py --configs configs.json --world <world folder> --scenario normal [--rounds N] [--only normal-vanilla,normal-engine] [--batch <dir>]
  py analyze.py <batch dir>        (each config against its "baseline" or its -off twin; --baseline X forces one)

--rounds defaults to the configs file's top-level "rounds" (else 3). Every attempt records what the engine ran
("engine": {"report", "engaged", "refused"} in state.json, from the attempt's own vesper-engine.json).

Config entry: {"name": "velocity-on", "setup": "velocity", "props": {"vesper.render": "on"}, "exclude": [], "no_hud": false,
               "setup_file": null, "runner_args": [], "expect": null, "expect_on": [], "allow_off": {}, "note": "..."}

Engine module check: when a config sets vesper.engine.<id> props (or "expect_on"), a valid run is only kept if the
engine's vesper-engine.json report (written by this attempt, never an older copy) lists every toggled module, "off"
modules report off, modules the config does not toggle report off, and every "on" module is accounted for:
  "expect_on": ids that must report on (entityvis / renderstack must also show non-zero counters);
  "allow_off": {id: reason substring} ids that may refuse, but only with a reason containing the substring ("" = any
               reason). A reason saying the hook was unavailable or failed, or that the engine is disabled, is always
               rejected.
  "expect_positive": ["<id>.<counter>"] report values that must be > 0 (cumulative: they survive a later fallback);
  "expect_equal": {"<id>.<field>": value} report values that must match exactly in the final report.
A config that forces a module on without listing it in expect_on or allow_off, or forces modules on with an empty
expect_on, is rejected before any run starts, so an "on" arm can never pass with the engine silently disabled.
"expect": "<key>" copies expect_on / allow_off from the configs file's top-level "expectations" (one entry per lineup).
Otherwise the run is marked "failed (engine modules)" with the reasons.

Exit code: 0 only when every config has at least one valid run; otherwise 1, after all runs, naming the configs.
"""
import gzip, base64, random
import hashlib
import argparse, csv, json, os, re, shutil, subprocess, sys, time
from pathlib import Path
import uuid

HERE = Path(__file__).resolve().parent
BASE = HERE.parent.parent
RUNNER = BASE / "tools" / "local-game" / "run_local.py"
CACHE = Path(os.environ.get("VESPER_DEV_CACHE", Path.home() / ".cache" / "vesper-dev"))
COMMON = {"vesper.bench.auto": "25", "vesper.bench.length": "45", "vesper.bench.path": "spin", "vesper.bench.quit": "true",
          "vesper.render.startup": "on"}
EXTRA = ("options.txt", "benchmark-scene.json", "vesper-startup.json", "vesper-render-gui.json", "vesper-render.json", "vesper-engine.json")

sys.path.insert(0, str(RUNNER.parent))
import fixture
import night_guard
from batch_paths import refuse_links


def runner_flags():
    try:
        return subprocess.run([sys.executable, str(RUNNER), "--help"], capture_output=True, text=True, timeout=60).stdout
    except Exception:
        return ""

def load_state(batch):
    p = batch / "state.json"
    state = json.loads(p.read_text()) if p.exists() else {"runs": []}
    for run in state["runs"]:
        if run.get("out"):
            out = Path(run["out"])
            # Matrix attempts always live directly under runs, even after a batch moves.
            if out.parent.name == "runs":
                run["out"] = str(batch.resolve() / "runs" / out.name)
    return state

def save_state(batch, state):
    tmp = batch / "state.json.tmp"
    refuse_links(tmp, batch / "state.json")
    tmp.write_text(json.dumps(state, indent=1)); tmp.replace(batch / "state.json")


def sodium_family():
    # run_local resolves dependencies before exclusions. Cover all groups, including FPS defaults.
    rows = [line.split("	") for line in (BASE / "resources/catalog.tsv").read_text(
        encoding="utf-8").splitlines() if line.strip()]
    # Relief declares only Fabric API. Keep it out until independently verified.
    blocked = {r[2] for r in rows if r[1] in ("sodium", "sodium-relief")}
    while True:
        dependents = {r[2] for r in rows if len(r) > 6 and blocked.intersection(r[6].split(","))}
        if dependents <= blocked:
            return blocked
        blocked.update(dependents)


def lineup(cfg):
    if not cfg.get("setup_file"):
        return {}
    return json.loads((HERE / cfg["setup_file"]).read_text(encoding="utf-8"))

def exclusions(cfg, spec):
    return dict.fromkeys(["dynamic-fps", *spec.get("exclude", []), *cfg.get("exclude", [])])

def renderer_errors(cfg):
    spec = lineup(cfg)
    names = set(spec.get("mods", [])) | set(spec.get("slugs", []))
    jars = [Path(j).name.lower() for j in cfg.get("mod_jars", [])]
    if not (names & {"vulkanmod", "JYQhtZtO"} or "vulkan" in spec.get("groups", [])
            or any(j.startswith("vulkanmod") for j in jars)):
        return []
    missing = sodium_family().difference(exclusions(cfg, spec))
    errors = ["VulkanMod requires Sodium exclusions: " + ", ".join(sorted(missing))] if missing else []
    if any(j.startswith(("sodium", "sspb")) for j in jars):
        errors.append("VulkanMod conflicts with explicit Sodium jars")
    return errors

def boost_setup(cfg):
    return (Path(cfg["setup_file"]).stem == "fps-boost-preset" if cfg.get("setup_file")
            else cfg.get("setup") == "fps-boost")


def valid_traversal(scene):
    return isinstance(scene, dict) and all(
        type(scene.get(k)) is int and 0 < scene[k] <= 2**63 - 1
        for k in ("samples", "totalNs", "frames"))


def valid_frames(scene):
    """Scene record of a run without Sodium (nothing for the traversal timer to hook): frames measured, samples 0."""
    return (isinstance(scene, dict) and type(scene.get("frames")) is int and 0 < scene["frames"] <= 2**63 - 1
            and all(type(scene.get(k)) is int and scene[k] >= 0 for k in ("samples", "totalNs")))


def sodium_renderer(cfg):
    """Whether the lineup draws terrain with Sodium (the --cpu-scene traversal timer then must have samples)."""
    if boost_setup(cfg): return True
    spec = lineup(cfg)
    names = set(spec.get("mods", [])) | set(spec.get("slugs", []))
    return "sodium" in names or cfg.get("setup", "vanilla") not in ("vanilla",)


def profile_errors(cfg, out):
    """Check archived evidence too, so old mislabeled pairs cannot enter a new summary."""
    if cfg.get("no_hud"): return []
    props = cfg.get("props", {})
    boost = boost_setup(cfg)
    lineup_name = Path(cfg.get("setup_file") or "").stem
    sodium = lineup_name == "sodium-only"
    lux = lineup_name == "sodium-scalablelux"
    vulkan = lineup_name in ("vulkan-preset", "vulkan-only")
    expected = dict(cfg.get("expect_environment", {}))
    declared = expected.copy()
    if vulkan:
        expected["profile"] = "vulkanmod"
    if boost or sodium or lux:
        expected.update(profile="sodium", fpsBoost=boost)
    if boost:
        expected["preset"] = "fps-boost"
    mode = props.get("vesper.engine.environment")
    if mode in ("on", "off"):
        expected["overridesHonoured"] = mode == "on"
    errors = [f"conflicting declaration for {k}" for k, v in declared.items() if expected[k] != v]
    try:
        no_engine = (Path(cfg.get("hud") or "").name == "vesper-hud-noengine.jar"
                     and not cfg.get("mod_jars") and not cfg.get("expect_environment")
                     and not cfg.get("expect_on") and not any(k.startswith("vesper.engine.") and k != "vesper.engine.benchshots"
                                                         for k in props))
        if expected and not no_engine:
            env = json.loads((out / "vesper-engine.json").read_text(encoding="utf8"))["environment"]
            for key, value in expected.items():
                if env.get(key) != value or type(env.get(key)) != type(value):
                    errors.append(f"environment.{key}: expected {value}, got {env.get(key)}")
            versions = env["versions"]
            if vulkan and ("vulkanmod" not in versions or "sodium" in versions):
                errors.append("VulkanMod lineup mismatch")
            if lux and "scalablelux" not in versions:
                errors.append("missing ScalableLux")
            if boost or sodium or lux:
                if "sodium" not in versions or "vulkanmod" in versions or ("krypton" in versions) != boost:
                    errors.append("renderer or Krypton lineup mismatch")
                if sodium and any(env["overlay"].values()):
                    errors.append("unexpected overlay in Sodium-only lineup")
        if "--cpu-scene" in cfg.get("runner_args", []):
            scene = json.loads((out / "benchmark-scene.json").read_text())
            # The traversal timer hooks Sodium's culler: a vanilla-renderer arm (no Sodium) legitimately has 0 samples,
            # but must still show the right path and a measured window.
            timed = valid_traversal(scene) if sodium_renderer(cfg) else valid_frames(scene)
            if scene["path"] != props["vesper.bench.path"] or not timed:
                errors.append("wrong path or traversal timer inactive")
            if "renderDistance:32" not in (out / "options.txt").read_text(encoding="utf8").splitlines():
                errors.append("render distance mismatch")
    except (OSError, ValueError, TypeError, AttributeError, KeyError) as exc:
        errors.append(f"missing or malformed profile evidence: {exc}")
    return errors


def round_order(configs, rnd, state=None):
    if state is None or ("order_seed" not in state and "start_offset" not in state
                         and (state.get("balanced") or not state.get("runs") or len(configs) == 3)):
        return balanced_order(configs, rnd)
    order = list(configs)
    if "order_seed" in state:
        random.Random(f"{state['order_seed']}:{rnd}").shuffle(order)
        return order
    # Preserve the original rotation when resuming a legacy batch.
    offset = (state.get("start_offset", 0) + rnd - 1) % len(order)
    return order[offset:] + order[:offset]

def wants_shot(cfg):
    props = cfg.get("props", {})
    legacy = props.get("vesper.engine.benchshots")
    return (not cfg.get("no_hud") and legacy != "off"
            and str(props.get("vesper.bench.shot", legacy == "on")).lower() == "true")

def smaller_png(src):
    # Windows runners have System.Drawing. Resize only after the measured process exits.
    script = """
    $ErrorActionPreference = 'Stop'
    Add-Type -AssemblyName System.Drawing
    $img = [Drawing.Image]::FromFile($env:VESPER_SHOT)
    try {
        $scale = [Math]::Sqrt(450000.0 / ($img.Width * $img.Height))
        $w = [Math]::Max(1, [int]($img.Width * $scale))
        $h = [Math]::Max(1, [int]($img.Height * $scale))
        $small = [Drawing.Bitmap]::new($img, $w, $h)
        $stream = [IO.MemoryStream]::new()
        $small.Save($stream, [Drawing.Imaging.ImageFormat]::Png)
        [Console]::Write([Convert]::ToBase64String($stream.ToArray()))
    } finally {
        if ($null -ne $stream) { $stream.Dispose() }
        if ($null -ne $small) { $small.Dispose() }
        $img.Dispose()
    }
    """
    return base64.b64decode(subprocess.check_output(
        ["powershell.exe", "-NoProfile", "-NonInteractive", "-Command", script],
        env=dict(os.environ, VESPER_SHOT=str(src)), timeout=30))

def archive_shot(run_dir, out, label, since):
    # The HUD sanitizes its label. Never pick up a manual screenshot or a previous retry.
    safe = re.sub(r"[^A-Za-z0-9._-]", "_", label)
    src = run_dir / "screenshots" / f"vesper-bench-{safe}.png"
    try:
        stat = src.stat()
        if stat.st_mtime < since:
            return False
        data = src.read_bytes() if stat.st_size < 2_000_000 else smaller_png(src)
        if len(data) >= 2_000_000: return False
        if not data.startswith(b"\x89PNG\r\n\x1a\n") or not data.endswith(b"IEND\xaeB`\x82"):
            return False
        (out / "screenshot.png").write_bytes(data)
        return True
    except (OSError, subprocess.SubprocessError, ValueError):
        return False

def command(cfg, world, hud, seconds, label, flags):
    cmd = [sys.executable, str(RUNNER), "--setup", cfg.get("setup", "vanilla"), "--label", label, "--seconds", str(seconds)]
    if cfg.get("requires_driver"):
        cmd += ["--fixture", cfg["requires_driver"]]
    elif world: cmd += ["--world", str(world)]
    if cfg.get("setup_file"):
        if "--setup-file" not in flags: return None
        cmd += ["--setup-file", str((HERE / cfg["setup_file"]).resolve())]
    if cfg.get("no_hud"): cmd.append("--no-hud")
    elif cfg.get("hud"):  # per-config HUD for jar A/B tests; relative paths are relative to this folder (like mod_jars)
        h = Path(cfg["hud"]); cmd += ["--hud", str(h if h.is_absolute() else (HERE / h).resolve())]
    elif hud: cmd += ["--hud", str(hud)]  # per-config HUD for jar A/B tests
    for jar in cfg.get("mod_jars", []):  # e.g. the standalone Vesper Engine jar
        cmd += ["--mod-jar", str(Path(jar) if Path(jar).is_absolute() else (HERE / jar).resolve())]
    for slug in exclusions(cfg, lineup(cfg)):
        cmd += ["--exclude", slug]
    props = dict(COMMON); props.update(cfg.get("props", {}))
    if cfg.get("no_hud"):
        props = {k: v for k, v in props.items() if not k.startswith("vesper.")}
    else: props["vesper.bench.shot"] = str(wants_shot(cfg)).lower()
    for k, v in props.items():
        cmd += ["--prop", f"{k}={v}"]
    cmd += [str(x) for x in cfg.get("runner_args", [])]  # e.g. ["--collector", "low-latency"]
    return cmd

def unsafe_player(out, require=False):
    """New attempts need positive evidence. Keep historical pre-guard rows readable."""
    path = Path(out) / "benchmark-rows.csv"
    if not path.exists(): return require
    with path.open(encoding="utf-8") as stream:
        rows = [row for row in csv.reader(stream) if row and row[0] != "time"]
    return (require and not rows) or any(
        row[-3:] != ["creative", "false", "false"]
        and not (not require and len(row) == 29 and row[-3:] == ["creative", "true", "false"])
        for row in rows if require or len(row) >= 29)

def require_terrain(world):
    # Modern level.dat stores the overworld generator as a named NBT string.
    try:
        with gzip.open(Path(world) / "level.dat") as f:
            data = f.read()
    except (OSError, EOFError) as exc:
        raise SystemExit(f"Cannot verify benchmark world: {exc}")
    legacy = re.search(rb"\x08\x00\x0dgeneratorName\x00(.)", data, re.S)
    if legacy:
        start = legacy.end()
        if data[start:start + legacy[1][0]].lower() in (b"default", b"default_1_1", b"largebiomes", b"amplified"):
            return
    if b"\x08\x00\x04type\x00\x0eminecraft:flat" in data or b"minecraft:noise" not in data:
        raise SystemExit("Expected a normal terrain template, not a flat or unknown generator.")

def digest(path):
    h = hashlib.sha256()
    with Path(path).open("rb") as stream:
        for chunk in iter(lambda: stream.read(1024 * 1024), b""):
            h.update(chunk)
    return h.hexdigest()


def identity(hud, world, configs):
    commit = subprocess.check_output(["git", "rev-parse", "HEAD"], cwd=HERE, text=True).strip()
    h = hashlib.sha256()
    if any(c.get("requires_driver") for c in configs):
        # Generated loopback world has no directory template.
        h.update(json.dumps(sorted({(fixture.signature(c["requires_driver"]), c["server_sha256"])
                                    for c in configs}), sort_keys=True).encode())
        h.update(str(world).encode())
    else:
        root = Path(world)
        if not root.is_dir():
            raise ValueError("Missing world template")
        for path in sorted(root.rglob("*")):
            if path.is_file():
                h.update(path.relative_to(root).as_posix().encode() + b"\0")
                h.update(bytes.fromhex(digest(path)))
    jars = {HERE / c["hud"] for c in configs if c.get("hud")}
    if hud:
        jars.add(Path(hud))
    mods = {HERE / jar for c in configs for jar in c.get("mod_jars", [])}
    return dict(sourceCommit=commit, hudSha256=sorted(map(digest, jars)),
                worldSha256=h.hexdigest(), modSha256=sorted(map(digest, mods)))


def snapshot_configs(configs, batch, verify_only=False):

    def snapshot(jar):
        src = (HERE / jar).resolve()
        key = hashlib.sha256(str(src).encode()).hexdigest()
        dest = batch.resolve() / "jars" / key / src.name
        if not verify_only and not dest.exists():
            dest.parent.mkdir(parents=True, exist_ok=True)
            stage = dest.with_suffix(".tmp")
            shutil.copy2(src, stage)
            stage.replace(dest)
        return str(dest)

    result = []
    for cfg in configs:
        arm = cfg.copy()
        if arm.get("hud"):
            arm["hud"] = snapshot(arm["hud"])
        if arm.get("mod_jars"):
            arm["mod_jars"] = list(map(snapshot, arm["mod_jars"]))
        result.append(arm)
    return result


def balanced_order(configs, rnd):
    # For three arms, balance every position over six rounds, keeping off/on alternating.
    if len(configs) == 3:
        a, b, c = configs
        return [[a,b,c], [c,b,a], [c,a,b], [b,a,c], [a,c,b], [b,c,a]][(rnd - 1) % 6]
    # Reverse the entire lineup so every pair swaps precedence, even in large matrices.
    return configs if rnd % 2 else configs[::-1]

PLAYER_JAVA = "21.0.13.1"


def native_failure(out, output):
    fatal = next(out.glob("hs_err_pid*.log"), None)
    if fatal:
        return fatal.name
    match = re.search(r"exit code (-?\d+)", output)
    if match and (int(match[1]) & 0xffffffff) in range(0xc0000000, 0xc0010000):
        return "Windows exception " + match[1]
    marker = re.search(r"EXCEPTION_ACCESS_VIOLATION|SIGSEGV|SIGBUS|A fatal error has been detected by the Java Runtime Environment", output)
    return marker[0] if marker else None


def clean_exit(output):
    return re.findall(r"^Status (.+?), exit code (-?\d+)(?: |$)", output, re.M) == [("exited", "0")]


def stutter_flags(out):
    path = out / "status.txt"
    if not path.exists():
        return []
    status = path.read_text(encoding="utf8").strip()
    flags = status.removeprefix("invalid: ").split("; ")
    return flags if status.startswith("invalid: ") and all(re.fullmatch(
        r"inactivity/background throttle signature \((?:0\.1|1)% low \d+ FPS vs median \d+\)"
        r"|average \d+ far below median \d+: throttled or stalled part of the run", f)
        for f in flags) else []


def run_one(cfg, rnd, batch, args, flags):
    label = f"{args.tag}-{cfg['name']}"
    if args.validation_shot or wants_shot(cfg):
        label = re.sub("[^A-Za-z0-9._-]", "_", label) + "-" + uuid.uuid4().hex[:12]
    cmd = command(cfg, args.world, args.hud, cfg.get("seconds", args.seconds), label, flags)
    if cmd is None:
        return {"status": "skipped: runner lacks --setup-file", "exit": None, "dir": None}
    # One fresh folder per attempt: a retry must never see (or be validated by) files an earlier attempt copied.
    n = 1
    while (batch / "runs" / f"{cfg['name']}-r{rnd}-a{n}").exists(): n += 1
    out = batch / "runs" / f"{cfg['name']}-r{rnd}-a{n}"
    out.mkdir(parents=True)
    cmd += ["--sample-out", str((out / "resources").resolve())]
    if args.validation_shot:
        cmd = ["vesper.bench.shot=true" if x == "vesper.bench.shot=false" else x for x in cmd]
    t0 = time.time()
    env = os.environ.copy()
    if cfg.get("frozen_mode"):
        env.pop("VESPER_TEST_JAVA", None)
        env["VESPER_PAIR"] = "1"
    proc = subprocess.run(cmd, capture_output=True, text=True, encoding="utf-8", errors="replace", env=env)
    (out / "runner.txt").write_text(proc.stdout + proc.stderr, encoding="utf-8")
    if cfg.get("frozen_mode") and proc.returncode in (21, 23):
        sys.exit(proc.returncode)
    m = re.search(r"Saved results to (.+)", proc.stdout)
    saved = Path(m.group(1).strip()) if m else None
    setup = cfg.get("setup", "vanilla")
    if cfg.get("setup_file"):
        spec = lineup(cfg)
        setup = re.sub(r"[^a-z0-9-]+", "-", spec.get("name", "custom").lower()).strip("-") or "custom"
    run_dir = CACHE / "local-game" / setup
    if args.validation_shot:
        shot = run_dir / "screenshots" / f"vesper-bench-{label}.png"
        if shot.is_file() and shot.stat().st_size:
            shutil.copy2(shot, out / "validation.png")
    for name in EXTRA:
        src = run_dir / name
        if src.exists() and src.stat().st_mtime >= t0:  # only reports written during this attempt
            shutil.copy2(src, out / name)
    if saved and saved.exists():
        if proc.returncode or any(saved.glob("hs_err_pid*.log")):
            for pattern in ("diagnosis.json", "latest.log", "crash-*.txt", "hs_err_pid*.log"):
                for src in saved.glob(pattern):
                    if src.is_file(): shutil.copy2(src, out / src.name)
        for f in ("benchmark-rows.csv", "status.txt", "local-run.log", "profile.jfr"):
            if (saved / f).exists(): shutil.copy2(saved / f, out / f)
        # Fallback: run_local.py archived this attempt's reports too (same mtime rule). Covers a game folder that was
        # already reused by the next run, or a setup name this script derived differently.
        for name in EXTRA:
            src = saved / name
            if not (out / name).exists() and src.exists() and src.stat().st_mtime >= t0 - 1:
                shutil.copy2(src, out / name)
    status = {0: "valid", 3: "invalid"}.get(proc.returncode, f"failed (exit {proc.returncode})")
    res = {"status": status, "exit": proc.returncode, "dir": str(saved) if saved else None, "out": str(out),
           "seconds": round(time.time() - t0), "engine": engine_summary(out / "vesper-engine.json")}
    if (cfg.get("frozen_mode") and proc.returncode == 3
            and clean_exit(proc.stdout)
            and (flags := stutter_flags(out))):
        status = "valid"
        res.update(status=status, stutter=flags)
    version = re.search(r"^Game Java (\S+) ", proc.stdout, re.M)
    res["javaVersion"] = version[1] if version else "unknown"
    failure = native_failure(out, proc.stdout + proc.stderr)
    if failure:
        res.update(status="failed (native crash)", reasons=[failure])
        return res
    if cfg.get("frozen_mode") and not version and proc.returncode:
        return res  # Launcher failed before identifying a runtime.
    if cfg.get("frozen_mode") and res["javaVersion"] != PLAYER_JAVA:
        res.update(status="failed (Java)", reasons=["expected player Java " + PLAYER_JAVA])
        return res
    if wants_shot(cfg):
        res["screenshot"] = archive_shot(run_dir, out, label, t0)
        if not res["screenshot"]:
            print(f"Missing, stale, incomplete or oversized screenshot for {out.name}", flush=True)
            if status == "valid":
                res.update(status="invalid", reasons=["missing benchmark screenshot"])
                return res
    if status == "valid":
        if args.validation_shot and not (out / "validation.png").exists():
            res.update(status="invalid", reasons=["missing validation screenshot"])
            return res
        if not cfg.get("no_hud") and unsafe_player(out, require=True):
            res.update(status="invalid", reasons=["missing dry creative confirmation or player died"])
            return res
        problems = check_modules(cfg, out / "vesper-engine.json", t0) + profile_errors(cfg, out)
        if problems:  # the engine build cannot produce this config's A/B: retrying would not help
            res.update(status="failed (engine modules)", reasons=problems)
            return res
    return mark_disturbed(res)

# Modules whose report state does not downgrade itself when the hook never fires: "on" also needs one of these > 0.
# AutoRules.java at 7e24bd1. Fly proves chunk activity, combat proves entity work.
DEFAULTS = {"vulkanmod": {"lightscan", "entityvis"},
            "sodium": {"lightscan", "entityvis", "entityglow", "regionscan", "renderstack"}}


def idle_default(name, entry, scene):
    if name == "lightscan":
        return scene != "fly" and entry.get("state") == "off" and entry.get("reason") == "awaiting light chunks"
    return (scene != "combat-hud" and name in ("entityvis", "renderstack")
            and entry.get("state") == "on" and all(entry.get(k) == 0 for k in ENGAGED[name]))


ENGAGED = {"entityvis": ("hits", "misses", "uncacheable"), "renderstack": ("fastPushes", "threadSwitches"),
           "uploadbudget": ("sectionsAdmitted",)}
# Reasons that mean a hook or the engine broke. Never an acceptable refusal, whatever allow_off says.
BROKEN = ("unavailable", "failed", "not installed", "engine disabled")

def engine_summary(report_path):
    """What the engine says it ran in this attempt, from the archived vesper-engine.json:
    {"report": bool, "engaged": [ids], "refused": {id: reason}}. A module counts as engaged only when it reports "on"
    and, for ENGAGED modules (whose state does not downgrade itself), at least one of its counters is > 0. Without a
    report nothing is engaged: an absent report never reads as "modules ran"."""
    try:
        modules = json.loads(Path(report_path).read_text(encoding="utf-8")).get("modules") or {}
        if not isinstance(modules, dict): raise ValueError("modules is not an object")
    except (OSError, ValueError, AttributeError):
        return {"report": False, "engaged": [], "refused": {}}
    engaged, refused = [], {}
    for m, entry in modules.items():
        entry = entry if isinstance(entry, dict) else {}
        if entry.get("state") == "on":
            if m in ENGAGED and not any((entry.get(c) or 0) > 0 for c in ENGAGED[m]):
                refused[m] = "reports on but its hook never ran"
            else:
                engaged.append(m)
        elif (reason := str(entry.get("reason") or "")) and not reason.endswith(" off"):  # not "explicit/config off"
            refused[m] = reason
    return {"report": True, "engaged": sorted(engaged), "refused": refused}

def engaged_label(summary):
    """One cell for rows.csv: '+'-joined engaged ids, 'none', or 'no report'."""
    if not summary or not summary.get("report"): return "no report"
    return "+".join(summary.get("engaged") or []) or "none"

def toggled_modules(cfg):
    """vesper.engine.<id> module switches. Module sub-options (vesper.engine.<id>.<option>) are passed through as plain
    properties and are not module switches."""
    # benchshots controls the HUD, not a registered engine module.
    p = "vesper.engine."
    return {k[len(p):]: v for k, v in cfg.get("props", {}).items() if k != "vesper.engine.benchshots" and k.startswith(p) and "." not in k[len(p):]}

def apply_expectations(configs, expectations):
    """Copy expect_on / allow_off from the configs file's top-level "expectations" into configs that name one."""
    for cfg in configs:
        key = cfg.get("expect")
        if key is None: continue
        if key not in expectations: raise SystemExit(f"config {cfg['name']}: unknown expectation set '{key}'")
        cfg.setdefault("expect_on", list(expectations[key].get("expect_on", [])))
        cfg.setdefault("allow_off", dict(expectations[key].get("allow_off", {})))
    return configs

def validate_config(cfg):
    """Problems with the config itself (checked before any run): every forced-on module must be declared as required on
    or as an allowed refusal, and an on-arm must require at least one module, so a disabled engine cannot pass."""
    if fixture.DRIVERS.get(cfg.get("scenario")) != cfg.get("requires_driver"):
        return ["scenario driver mismatch"]
    errors = renderer_errors(cfg)
    if cfg.get("frozen_mode") and cfg.get("javaVersion") != PLAYER_JAVA:
        errors.append("regenerate frozen plan for Java " + PLAYER_JAVA)
    if errors or cfg.get("no_hud"): return errors
    toggled = toggled_modules(cfg)
    expect_on, allow_off = set(cfg.get("expect_on", [])), cfg.get("allow_off", {})
    on = {m for m, v in toggled.items() if v == "on"}
    problems = [f"{m}: forced on but neither in expect_on nor allow_off" for m in sorted(on - expect_on - set(allow_off))]
    problems += [f"{m}: in both expect_on and allow_off" for m in sorted(expect_on & set(allow_off))]
    problems += [f"{m}: expected on but the config sets it {toggled[m]}" for m in sorted(expect_on) if toggled.get(m, "on") != "on"]
    if on and not expect_on: problems.append("forces modules on but expects none on: a disabled engine would pass")
    # The replay is a debug tool (extra render-thread work and its own buffers; its share of any measured regression is
    # not established): only a config that is openly about it may run it.
    replay = cfg.get("props", {}).get(REPLAY)
    if replay not in (None, "false"):
        if replay != "bench" or "replay" not in cfg.get("name", ""):
            problems.append(f"{REPLAY}={replay}: debug only; a benchmark needs =bench and 'replay' in the config name")
        # Without the flag the engine still reports terraincontract on after the replay stopped part-way.
        if cfg["props"].get(REQUIRE_EXTRAS) != "true":
            problems.append(f"{REPLAY}={replay}: needs {REQUIRE_EXTRAS}=true, or a replay that stops part-way passes")
    return problems

REPLAY = "vesper.engine.terraincontract.replay"
REQUIRE_EXTRAS = "vesper.bench.requireExtras"

def configs_without_valid_runs(configs, runs):
    """{config name: its attempt statuses} for every config of this batch that has no valid run."""
    valid = {r["config"] for r in runs if r["status"] in ("valid", "validated")}
    return {c["name"]: [r["status"] for r in runs if r["config"] == c["name"]] for c in configs if c["name"] not in valid}

def check_modules(cfg, report_path, since=None):
    """Verify the engine build actually ran the modules this config toggles, using the vesper-engine.json report written
    by EngineReport during this attempt (mtime >= since). Every vesper.engine.<id> prop must name a registered module;
    "off" must report off; modules the config does not toggle must report off (no auto rule may join the A/B);
    "expect_on" modules must report on (with counters for ENGAGED modules); other "on" modules must be in "allow_off"
    and refuse with the expected reason. Returns a list of problems (empty = OK, or the config toggles no modules)."""
    if cfg.get("no_hud"): return []  # vesper.* props are not passed to no-HUD runs
    toggled = toggled_modules(cfg)
    expect_on, allow_off = list(cfg.get("expect_on", [])), cfg.get("allow_off", {})
    frozen = cfg.get("frozen_mode")
    if not frozen and not toggled and not expect_on and not report_path.exists(): return []
    try:
        # 1 s slack for timestamp rounding in copy2; an earlier attempt's report is older by the gap plus a whole run.
        if since is not None and report_path.stat().st_mtime < since - 1:
            return [f"engine report ({report_path.name}) predates this run"]
        report = json.loads(report_path.read_text(encoding="utf-8"))
        if frozen and report.get("finalReport") is not True:
            return ["missing final engine report"]
        if not frozen and not toggled and not expect_on:
            return []
        modules = report.get("modules") or {}
    except (OSError, ValueError, AttributeError): return [f"no engine report ({report_path.name}) from this run"]
    if frozen:
        if not isinstance(modules, dict) or not modules or any(
                not isinstance(e, dict) or e.get("state") not in ("on", "off")
                for e in modules.values()):
            return ["missing or malformed frozen module evidence"]
        screen = modules.get("videosettings")
        if screen and screen["state"] == "off" and screen.get("reason") != "no settings screen built":
            return ["videosettings: unexpected refusal " + str(screen.get("reason"))]
        expect_on = [] if frozen == "off" else [m for m in expect_on if m != "videosettings"]
        if screen and screen["state"] == "on":
            expect_on.append("videosettings")
        idle = set()
        if frozen != "off":
            defaults = DEFAULTS[cfg["expect_environment"]["profile"]] - set(toggled)
            idle = {m for m in defaults if idle_default(m, modules.get(m, {}), cfg["scenario"])}
            expect_on.extend(sorted(defaults - idle - set(expect_on)))
            if idle:
                print(cfg["name"], "no work:", sorted(idle), file=sys.stderr)
        if frozen == "discover" and not (set(expect_on) - {"videosettings"}) and not toggled:
            return ["no active engine defaults"]
    problems = validate_config(cfg)
    problems += [f"{m}: not registered in this engine build" for m in sorted(set(toggled) | set(expect_on)) if m not in modules]
    def desc(m): return f"{modules[m].get('state')} ({modules[m].get('reason')})"
    for m, entry in modules.items():
        state, reason = entry.get("state"), str(entry.get("reason") or "")
        if frozen and m in idle:
            continue
        want = toggled.get(m)
        if want is None and m not in expect_on:
            if state != "off": problems.append(f"{m}: not toggled by this config but reports {desc(m)}")
        elif want == "off":
            if state != "off": problems.append(f"{m}: requested off but reports {desc(m)}")
        elif m in expect_on:
            if state != "on": problems.append(f"{m}: expected on but reports {desc(m)}")
            elif m in ENGAGED and not any((entry.get(c) or 0) > 0 for c in ENGAGED[m]):
                problems.append(f"{m}: reports on but its hook never ran ({', '.join(c + '=0' for c in ENGAGED[m])})")
        elif state != "on":
            if any(b in reason.lower() for b in BROKEN):
                problems.append(f"{m}: hook broken: {reason}")
            elif m in allow_off and allow_off[m] not in reason:
                problems.append(f"{m}: expected to refuse with '{allow_off[m]}' but reports {desc(m)}")
    # Smoke arms can require individual counters or boolean hook flags, including nested replay evidence.
    def lookup(key):
        value = modules
        for part in key.split("."):
            value = value.get(part) if isinstance(value, dict) else None
        return value
    for key in cfg.get("expect_positive", []):
        value = lookup(key)
        if not isinstance(value, (int, float)) or not value > 0:
            problems.append(f"{key}: expected positive engagement evidence, got {value!r}")
    # Counters are cumulative and stay positive after a permanent fallback: final states are compared exactly.
    for key, want in cfg.get("expect_equal", {}).items():
        value = lookup(key)
        if type(value) is not type(want) or value != want:
            problems.append(f"{key}: expected {want!r}, got {value!r}")
    return problems

def mark_disturbed(res):
    """A valid run during which other work used the PC (see sampler.py) is not comparable: mark it to be rerun."""
    if res["status"] != "valid":
        return res
    try:
        data = json.loads((Path(res["out"]) / "resources.json").read_text())
        samples = data["samples"]
        bg = data["background"]
        if type(samples) is not int or samples <= 0 or not isinstance(bg["disturbed"], bool):
            raise ValueError
    except (OSError, ValueError, KeyError, TypeError):
        res.update(status="invalid", reasons=["missing or invalid resource samples or disturbance verdict"])
        return res
    if bg["disturbed"]:
        res.update(status="disturbed", reasons=bg.get("reasons", []))
    return res

def keep_awake():
    """Ask Windows not to sleep while this batch runs (ES_CONTINUOUS | ES_SYSTEM_REQUIRED). Released automatically when
    the process exits; no power settings are changed. The display may still turn off (that does not pause the GPU runs)."""
    if os.name == "nt":
        try:
            import ctypes
            previous = ctypes.windll.kernel32.SetThreadExecutionState(0x80000001)
            if previous:
                return lambda: ctypes.windll.kernel32.SetThreadExecutionState(previous)
        except Exception:
            pass
        sys.exit("Windows could not keep this PC awake, so the run stopped.")

def check_idle(batch):
    while True:
        try:
            return idle_probe(batch)
        except SystemExit as exc:
            if "VESPER_UNTIL" not in os.environ or (batch / "STOP").exists():
                raise
            night_guard.wait("an idle PC (" + str(exc) + ")")


def idle_probe(batch):
    if (batch / "STOP").exists():
        sys.exit("Paused. Remove STOP and resume this batch.")
    # Fail closed even for inaccessible command lines and unrelated Java applications.
    script = r"""
    $ErrorActionPreference = 'Stop'
    $names = @(Get-Process | ForEach-Object {
        if ($_.Path -match '\\(steamapps\\common|Epic Games|XboxGames|Riot Games)\\') {
            'Game'
        } else {
            $_.ProcessName
        }
    })
    ConvertTo-Json -InputObject $names -Compress
    """
    try:
        names = json.loads(subprocess.check_output(
            ["powershell.exe", "-NoProfile", "-NonInteractive", "-Command", script],
            timeout=15, text=True))
        if not isinstance(names, list) or not names or not all(isinstance(n, str) for n in names):
            raise ValueError()
    except (OSError, ValueError, subprocess.SubprocessError):
        sys.exit("Cannot verify process inventory")
    if any(re.search(r"^(javaw?|minecraft.*|.*-win64-shipping|.*game|robloxplayerbeta|cs2|gta5|overwatch)$", n, re.I) for n in names):
        sys.exit("Close the open game or Java application and paste the same line again.")


def main():
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("--configs", default=str(HERE / "configs.json"))
    ap.add_argument("--world", required=True); ap.add_argument("--hud", type=str)
    ap.add_argument("--rounds", type=int, default=None,
                    help="rounds per config (default: the configs file's top-level \"rounds\", else 3)")
    ap.add_argument("--scenario", help="select one campaign scenario per world template")
    ap.add_argument("--only", default="")
    ap.add_argument("--seconds", type=int, default=200); ap.add_argument("--retries", type=int, default=1)
    ap.add_argument("--disturbed-retries", type=int, default=2, help="extra attempts for runs disturbed by other work on the PC")
    ap.add_argument("--fresh-retries", action="store_true",
                    help="on resume, give every unfinished slot a new retry budget (earlier attempts stay in the batch)")
    ap.add_argument("--gap", type=float, default=12, help="seconds to wait between runs (lets other sessions take the GPU lock)"); ap.add_argument("--batch", default=""); ap.add_argument("--tag", default="mx")
    ap.add_argument("--validation-shot", "--validate-shots", action="store_true",
                    help="validation only: enable vesper.bench.shot=true (one-frame stall), exclude from timing results")
    ap.add_argument("--seed", type=int, help="optional shuffle seed (default: balanced)")
    ap.add_argument("--dry-run", action="store_true", help="validate and print the run plan without starting a batch")
    ap.add_argument("--expect-hud-sha256")
    args = ap.parse_args()
    if args.hud is not None and not Path(args.hud).is_file():
        sys.exit("Missing HUD jar: " + args.hud)
    spec = json.loads(Path(args.configs).read_text())
    if spec.get("single_attempt") is True:
        args.retries = args.disturbed_retries = 0
    if args.rounds is None: args.rounds = int(spec.get("rounds", 3))
    configs = apply_expectations(spec["configs"], spec.get("expectations", {}))
    names = {cfg["name"] for cfg in configs}
    if len(names) != len(configs):
        sys.exit("Duplicate config names would collapse run slots.")
    if args.scenario:
        configs = [c for c in configs if c.get("scenario") == args.scenario]
    if args.only:
        want = args.only.split(","); configs = [c for c in configs if c["name"] in want]
    if not configs or args.rounds <= 0 or args.retries < 0:
        sys.exit("Batch plans 0 runs. Check --configs, --only, --rounds and --retries.")
    frozen = any(c.get("frozen_mode") for c in configs)
    if args.hud and any(c.get("hud") or c.get("no_hud") for c in configs):
        sys.exit("--hud conflicts with per-arm HUD selection")
    if frozen or args.expect_hud_sha256 is not None:
        if not args.hud or not args.expect_hud_sha256 or any(c.get("mod_jars") for c in configs):
            sys.exit("Require combined --hud and --expect-hud-sha256 without separate jars")
        expected = args.expect_hud_sha256.lower()
        if digest(Path(args.hud)) != expected or spec.get("identity", {}).get("hudSha256", [expected]) != [expected]:
            sys.exit("HUD SHA-256 mismatch")
        print("HUD SHA-256", expected)
    bad = [f"{c['name']}: {p}" for c in configs for p in validate_config(c)]
    if bad: sys.exit("Config errors (no runs started):\n  " + "\n  ".join(bad))
    if args.validation_shot:
        if any(c.get("no_hud") for c in configs):
            sys.exit("--validation-shot requires the HUD for every selected config")
        print("Validation only: vesper.bench.shot=true")
    batch = Path(args.batch) if args.batch else CACHE / "local-game" / "matrix" / time.strftime("%Y%m%d-%H%M%S")
    refuse_links(batch, inside=True)
    state = load_state(batch)
    if not state["runs"]:
        state["balanced"] = True
    if args.seed is not None and "start_offset" not in state and not state["runs"] and "order_seed" not in state:
        state["order_seed"] = args.seed
    drivers = sorted({c["requires_driver"] for c in configs if c.get("requires_driver")})
    for cfg in configs:
        if cfg.get("requires_driver"):
            cfg["driver_signature"] = fixture.signature(cfg["requires_driver"])
            cfg["scope"] = fixture.SCOPE
    if frozen and not args.dry_run:
        check_idle(batch)
    if drivers and not args.dry_run:
        args.world = "dedicated-flat-2201223"
        jar = fixture.server_jar()
        server_hash = digest(jar)
        for cfg in configs:
            cfg["server_sha256"] = server_hash
    if not args.dry_run and len({c.get("scenario") for c in configs}) > 1:
        sys.exit("Select one --scenario per world template and batch.")
    if spec.get("real_terrain") and not drivers and not args.dry_run:
        require_terrain(args.world)
    if args.dry_run:
        if any(c.get("frozen_mode") for c in configs):
            print("Required player Java", PLAYER_JAVA)
        print(f"{len(configs) * args.rounds} planned runs ({args.rounds} rounds)")
        if drivers: print(fixture.SCOPE, *drivers)
        for rnd in range(1, args.rounds + 1):
            for cfg in round_order(configs, rnd, state):
                print(cfg["name"], cfg.get("setup_file") or cfg.get("setup", ""), rnd, "shot", wants_shot(cfg))
        return
    if not frozen and any(r["status"] == "failed (native crash)" for r in state["runs"]):
        sys.exit("Native crash recorded. Diagnose before starting a new batch.")
    if any(c.get("frozen_mode") for c in configs) and any(
            r.get("javaVersion") != PLAYER_JAVA for r in state["runs"]
            if not (r.get("excluded", r["status"]).startswith("failed") and r.get("javaVersion") == "unknown")):
        sys.exit("Missing or mismatched player Java in batch.")
    saved = {c["name"]: c for c in state.get("configs", [])} if state["runs"] else {}
    for cfg in configs:
        if saved.setdefault(cfg["name"], cfg) != cfg:
            sys.exit("Config changed. Use a fresh batch.")
    if state["runs"] and (state.get("world", args.world) != args.world or
                          {c.get("scenario") for c in saved.values()} != {configs[0].get("scenario")} or
                          state.get("real_terrain", False) != bool(spec.get("real_terrain"))):
        sys.exit("World or scenario changed. Use a fresh batch.")
    if all(c.get("no_hud") or c.get("hud") for c in configs):
        args.hud = None
    elif args.hud is None:
        args.hud = BASE / "build" / "vesper-hud.jar"
    inputs = identity(args.hud, args.world, configs)
    if (frozen or args.expect_hud_sha256) and inputs["hudSha256"] != [expected]:
        sys.exit("HUD changed")
    if ((batch / "state.json").exists() and state.get("identity") != inputs or
            any(c.get("frozen_mode") == "locked" for c in configs) and spec.get("identity") != inputs):
        sys.exit("HUD, source commit or world differs from batch or discovery.")
    if frozen:
        state["toolsCommit"] = inputs["sourceCommit"]
        state["expectedHudSha256"] = expected
    state["identity"] = inputs
    state["configs"] = list(saved.values())
    keep_awake()
    refuse_links(batch, inside=True)
    batch.mkdir(parents=True, exist_ok=True)
    # Snapshot the HUD jar so a rebuild during the batch cannot change what is measured.
    if args.hud and Path(args.hud).exists() and not (batch / "hud.jar").exists():
        shutil.copy2(args.hud, batch / "hud.jar")
    configs = snapshot_configs(configs, batch)
    args.hud = batch / "hud.jar" if args.hud else None
    if identity(args.hud, args.world, configs) != inputs:
        sys.exit("Batch snapshot differs from inputs.")
    if state["runs"] and state.get("validation_shot", False) != args.validation_shot:
        sys.exit("Use a separate batch for screenshot validation")
    state["validation_shot"] = args.validation_shot
    cooldown = False
    for run in state["runs"]:
        if run["status"] == "valid" and mark_disturbed(run)["status"] != "valid":
            cooldown |= run["status"] == "disturbed"
            run["was"] = "valid"
            print(f"Resume {run['config']} r{run['round']}: valid -> {run['status']} ({run['reasons']})", flush=True)
    from analyze import validate_terrain
    if not state["runs"]:
        state["real_terrain"] = bool(spec.get("real_terrain"))
    validate_terrain(state)
    state["world"] = str(args.world); save_state(batch, state)
    if frozen and cooldown:
        sys.exit(22)  # Return newly disturbed rows to campaign before replacing either arm.
    flags = runner_flags()
    if frozen:
        if args.fresh_retries:
            sys.exit("Replace frozen pairs together by resuming normally.")
        for rnd in range(1, args.rounds + 1):
            rows = [r for r in state["runs"] if r["round"] == rnd and not r.get("excluded")]
            if any(r["status"] not in ("valid", "validated") for r in rows):
                if state.setdefault("replacements", {}).get(str(rnd), 0) >= 2:
                    sys.exit(f"Round {rnd}: replacement limit reached. Diagnose before restarting.")
                for row in rows:
                    row["excluded"] = row["status"]
                    row["status"] = "excluded"
                state["replacements"][str(rnd)] = state["replacements"].get(str(rnd), 0) + 1
                save_state(batch, state)
    done = {(r["config"], r["round"]) for r in state["runs"] if r["status"] in ("valid", "validated") or r["status"].startswith("skipped")}
    tries, disturbed = {}, {}
    for r in state["runs"] if not args.fresh_retries else []:
        if r.get("excluded"):
            continue
        tries[(r["config"], r["round"])] = tries.get((r["config"], r["round"]), 0) + 1
        if r["status"] == "disturbed": disturbed[(r["config"], r["round"])] = True
    print(f"Batch {batch}: {len(configs)} configs x {args.rounds} rounds", flush=True)
    # Requeue previously completed slots when later evidence invalidates them.
    slots = {(cfg["name"], rnd): cfg for rnd in range(1, args.rounds + 1) for cfg in round_order(configs, rnd, state)}
    from collections import deque
    pending = deque(slots)
    active_round = None
    while pending:
        key = pending.popleft()
        cfg, rnd = slots[key], key[1]
        while key not in done and tries.get(key, 0) <= args.retries + (args.disturbed_retries if disturbed.get(key) else 0):
            tries[key] = tries.get(key, 0) + 1
            if identity(args.hud, args.world, configs) != inputs:
                sys.exit("Batch inputs changed.")
            if frozen:
                if active_round != rnd:
                    check_idle(batch)
                    night_guard.check(420)
                    active_round = rnd
                if (CACHE / "local-game" / "NO-BENCHMARKS").exists():
                    sys.exit("Benchmarks are on hold. Wait for clearance.")
                night_guard.check_power()
            res = run_one(cfg, rnd, batch, args, flags)
            if cfg.get("frozen_mode") == "discover" and res["status"] == "valid":
                res["no_work"] = sorted(DEFAULTS[cfg["expect_environment"]["profile"]]
                                        - set(res["engine"]["engaged"]))
            res.update(config=cfg["name"], round=rnd, time=time.strftime("%Y-%m-%dT%H:%M:%S"))
            state["runs"].append(res)
            rejected_slots = validate_terrain(state)
            for rejected in rejected_slots:
                if rejected in done and rejected in slots:
                    done.remove(rejected)
                    pending.append(rejected)
            if args.validation_shot and res["status"] == "valid":
                res["status"] = "validated"
            save_state(batch, state)
            print(f"  round {rnd} {cfg['name']}: {res['status']} ({res.get('seconds', 0)} s)"
                  + (f" engaged={engaged_label(res.get('engine'))}" if "engine" in res else "")
                  + (f" - {'; '.join(res['reasons'])}" if res.get("reasons") else ""), flush=True)
            if not frozen and res["status"] in ("failed (native crash)", "failed (Java)"):
                sys.exit(f"Stopped batch at {res['out']}: {res['status']}")
            if frozen and (rejected_slots or res["status"] not in ("valid", "validated")):
                sys.exit(22)
            if res["status"] == "disturbed": disturbed[key] = True
            time.sleep(args.gap)  # the GPU lock is not FIFO: give other sessions' waiting runs a chance
            if res["status"] in ("valid", "validated") or res["status"].startswith("skipped"):
                done.add(key)
            elif res["status"].startswith("failed"):
                break  # a crash is a result in itself; don't burn GPU time retrying it
    if frozen:
        print("Frozen batch complete. Use paired.py for locked comparisons.")
        return
    print(f"Done. Report: py {HERE / 'analyze.py'} {batch}  (pairs each config with its declared or matching -off "
          f"baseline; writes rows.csv and report.json into the batch)", flush=True)
    missing = configs_without_valid_runs(configs, state["runs"])
    if missing:
        sys.exit("BATCH FAILED: no valid run for:\n  " + "\n  ".join(
            f"{name}: {', '.join(sorted(set(tried))) or 'not run'} ({len(tried)} attempts)" for name, tried in missing.items()))

if __name__ == "__main__":
    main()
