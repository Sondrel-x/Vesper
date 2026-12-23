#!/usr/bin/env python3
"""Benchmark matrix: run named mod lineups several times each, interleaved, on this PC's GPU.

Calls tools/local-game/run_local.py for every run, so all of its guarantees apply: identical no-throttle options
(no VSync, no frame cap, no inactivity or unfocused throttling, dynamic-fps excluded), the shared GPU lock, a hard
timeout with the game killed afterwards, and invalid-run detection (exit 3). For each run this script also starts
sampler.py (CPU, RAM, GPU, VRAM) and copies the engine's own reports (vesper-startup.json, vesper-render-gui.json,
vesper-render.json) into the run's results folder.

Rounds are interleaved (round 1 runs every config, then round 2 ...), and the config order rotates each round, so slow
drift (heat, background load) spreads evenly. State is saved after every run in <batch>/state.json, so an interrupted
batch resumes where it stopped:

  py matrix.py --configs configs.json --world <world folder> [--rounds N] [--only velocity-off,velocity-on] [--batch <dir>]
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
import argparse, csv, json, os, re, shutil, subprocess, sys, time
from pathlib import Path

HERE = Path(__file__).resolve().parent
BASE = HERE.parent.parent
RUNNER = BASE / "tools" / "local-game" / "run_local.py"
CACHE = Path(os.environ.get("VESPER_DEV_CACHE", Path.home() / ".cache" / "vesper-dev"))
COMMON = {"vesper.bench.auto": "25", "vesper.bench.length": "45", "vesper.bench.path": "spin", "vesper.bench.quit": "true",
          "vesper.render.startup": "on"}
EXTRA = ("options.txt", "benchmark-scene.json", "vesper-startup.json", "vesper-render-gui.json", "vesper-render.json", "vesper-engine.json")

def runner_flags():
    try:
        return subprocess.run([sys.executable, str(RUNNER), "--help"], capture_output=True, text=True, timeout=60).stdout
    except Exception:
        return ""

def load_state(batch):
    p = batch / "state.json"
    return json.loads(p.read_text()) if p.exists() else {"runs": []}

def save_state(batch, state):
    tmp = batch / "state.json.tmp"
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
    vulkan = lineup_name == "vulkan-preset"
    expected = dict(cfg.get("expect_environment", {}))
    if vulkan:
        expected["profile"] = "vulkanmod"
    if boost or sodium or lux:
        expected.update(profile="sodium", fpsBoost=boost)
    if boost:
        expected["preset"] = "fps-boost"
    mode = props.get("vesper.engine.environment")
    if mode in ("on", "off"):
        expected["overridesHonoured"] = mode == "on"
    errors = []
    try:
        no_engine = (Path(cfg.get("hud") or "").name == "vesper-hud-noengine.jar"
                     and not cfg.get("mod_jars") and not cfg.get("expect_environment")
                     and not cfg.get("expect_on") and not any(k.startswith("vesper.engine.") for k in props))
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


def command(cfg, world, hud, seconds, label, flags):
    cmd = [sys.executable, str(RUNNER), "--setup", cfg.get("setup", "vanilla"), "--label", label, "--seconds", str(seconds)]
    if world: cmd += ["--world", str(world)]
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

def run_one(cfg, rnd, batch, args, flags):
    label = f"{args.tag}-{cfg['name']}"
    cmd = command(cfg, args.world, args.hud, args.seconds, label, flags)
    if cmd is None:
        return {"status": "skipped: runner lacks --setup-file", "exit": None, "dir": None}
    # One fresh folder per attempt: a retry must never see (or be validated by) files an earlier attempt copied.
    n = 1
    while (batch / "runs" / f"{cfg['name']}-r{rnd}-a{n}").exists(): n += 1
    out = batch / "runs" / f"{cfg['name']}-r{rnd}-a{n}"
    out.mkdir(parents=True)
    sampler = subprocess.Popen([sys.executable, str(HERE / "sampler.py"), "--out", str(out / "resources"),
                                "--wait", "600", "--max", str(args.seconds + 60), "--skip", "25"],
                               stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
    t0 = time.time()
    proc = subprocess.run(cmd, capture_output=True, text=True, encoding="utf-8", errors="replace")
    try: sampler.wait(120)
    except subprocess.TimeoutExpired: sampler.kill()
    (out / "runner.txt").write_text(proc.stdout + proc.stderr, encoding="utf-8")
    m = re.search(r"Saved results to (.+)", proc.stdout)
    saved = Path(m.group(1).strip()) if m else None
    setup = cfg.get("setup", "vanilla")
    if cfg.get("setup_file"):
        spec = lineup(cfg)
        setup = re.sub(r"[^a-z0-9-]+", "-", spec.get("name", "custom").lower()).strip("-") or "custom"
    run_dir = CACHE / "local-game" / setup
    for name in EXTRA:
        src = run_dir / name
        if src.exists() and src.stat().st_mtime >= t0:  # only reports written during this attempt
            shutil.copy2(src, out / name)
    if saved and saved.exists():
        for f in ("benchmark-rows.csv", "status.txt"):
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
    if status == "valid":
        if not cfg.get("no_hud") and unsafe_player(out, require=True):
            res.update(status="invalid", reasons=["missing dry creative confirmation or player died"])
            return res
        problems = check_modules(cfg, out / "vesper-engine.json", t0) + profile_errors(cfg, out)
        if problems:  # the engine build cannot produce this config's A/B: retrying would not help
            res.update(status="failed (engine modules)", reasons=problems)
            return res
    return mark_disturbed(res)

# Modules whose report state does not downgrade itself when the hook never fires: "on" also needs one of these > 0.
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
    p = "vesper.engine."
    return {k[len(p):]: v for k, v in cfg.get("props", {}).items() if k.startswith(p) and "." not in k[len(p):]}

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
    errors = renderer_errors(cfg)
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
    valid = {r["config"] for r in runs if r["status"] == "valid"}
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
    if not toggled and not expect_on: return []
    try:
        # 1 s slack for timestamp rounding in copy2; an earlier attempt's report is older by the gap plus a whole run.
        if since is not None and report_path.stat().st_mtime < since - 1:
            return [f"engine report ({report_path.name}) predates this run"]
        modules = json.loads(report_path.read_text(encoding="utf-8")).get("modules") or {}
    except (OSError, ValueError, AttributeError): return [f"no engine report ({report_path.name}) from this run"]
    problems = validate_config(cfg)
    problems += [f"{m}: not registered in this engine build" for m in sorted(set(toggled) | set(expect_on)) if m not in modules]
    def desc(m): return f"{modules[m].get('state')} ({modules[m].get('reason')})"
    for m, entry in modules.items():
        state, reason = entry.get("state"), str(entry.get("reason") or "")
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
    try: bg = json.loads((Path(res["out"]) / "resources.json").read_text()).get("background") or {}
    except (OSError, ValueError, KeyError, TypeError): return res
    if res["status"] == "valid" and bg.get("disturbed"):
        res.update(status="disturbed", reasons=bg.get("reasons", []))
    return res

def keep_awake():
    """Ask Windows not to sleep while this batch runs (ES_CONTINUOUS | ES_SYSTEM_REQUIRED). Released automatically when
    the process exits; no power settings are changed. The display may still turn off (that does not pause the GPU runs)."""
    if os.name == "nt":
        try:
            import ctypes
            ctypes.windll.kernel32.SetThreadExecutionState(0x80000000 | 0x00000001)
        except Exception:
            pass

def main():
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("--configs", default=str(HERE / "configs.json"))
    ap.add_argument("--world", required=True); ap.add_argument("--hud", default=str(BASE / "build" / "vesper-hud.jar"))
    ap.add_argument("--rounds", type=int, default=None,
                    help="rounds per config (default: the configs file's top-level \"rounds\", else 3)")
    ap.add_argument("--only", default="")
    ap.add_argument("--seconds", type=int, default=200); ap.add_argument("--retries", type=int, default=1)
    ap.add_argument("--disturbed-retries", type=int, default=2, help="extra attempts for runs disturbed by other work on the PC")
    ap.add_argument("--fresh-retries", action="store_true",
                    help="on resume, give every unfinished slot a new retry budget (earlier attempts stay in the batch)")
    ap.add_argument("--gap", type=float, default=12, help="seconds to wait between runs (lets other sessions take the GPU lock)"); ap.add_argument("--batch", default=""); ap.add_argument("--tag", default="mx")
    ap.add_argument("--dry-run", action="store_true", help="validate and print the run plan without starting a batch")
    args = ap.parse_args()
    spec = json.loads(Path(args.configs).read_text())
    if args.rounds is None: args.rounds = int(spec.get("rounds", 3))
    configs = apply_expectations(spec["configs"], spec.get("expectations", {}))
    if args.only:
        want = args.only.split(","); configs = [c for c in configs if c["name"] in want]
    if not configs or args.rounds <= 0 or args.retries < 0:
        sys.exit("Batch plans 0 runs. Check --configs, --only, --rounds and --retries.")
    bad = [f"{c['name']}: {p}" for c in configs for p in validate_config(c)]
    if bad: sys.exit("Config errors (no runs started):\n  " + "\n  ".join(bad))
    if args.dry_run:
        print(f"{len(configs) * args.rounds} planned runs ({args.rounds} rounds)")
        for cfg in configs:
            print(cfg["name"], cfg.get("setup_file") or cfg.get("setup", ""))
        return
    keep_awake()
    batch = Path(args.batch) if args.batch else CACHE / "local-game" / "matrix" / time.strftime("%Y%m%d-%H%M%S")
    batch.mkdir(parents=True, exist_ok=True)
    # Snapshot the HUD jar so a rebuild during the batch cannot change what is measured.
    if args.hud and Path(args.hud).exists() and not (batch / "hud.jar").exists():
        shutil.copy2(args.hud, batch / "hud.jar")
    args.hud = batch / "hud.jar" if (batch / "hud.jar").exists() else None
    state = load_state(batch)
    state.setdefault("configs", configs); state["world"] = str(args.world); save_state(batch, state)
    flags = runner_flags()
    done = {(r["config"], r["round"]) for r in state["runs"] if r["status"] in ("valid",) or r["status"].startswith("skipped")}
    tries, disturbed = {}, {}
    for r in state["runs"] if not args.fresh_retries else []:
        tries[(r["config"], r["round"])] = tries.get((r["config"], r["round"]), 0) + 1
        if r["status"] == "disturbed": disturbed[(r["config"], r["round"])] = True
    print(f"Batch {batch}: {len(configs)} configs x {args.rounds} rounds", flush=True)
    for rnd in range(1, args.rounds + 1):
        order = configs[(rnd - 1) % len(configs):] + configs[:(rnd - 1) % len(configs)]
        for cfg in order:
            key = (cfg["name"], rnd)
            while key not in done and tries.get(key, 0) <= args.retries + (args.disturbed_retries if disturbed.get(key) else 0):
                tries[key] = tries.get(key, 0) + 1
                res = run_one(cfg, rnd, batch, args, flags)
                res.update(config=cfg["name"], round=rnd, time=time.strftime("%Y-%m-%dT%H:%M:%S"))
                state["runs"].append(res); save_state(batch, state)
                print(f"  round {rnd} {cfg['name']}: {res['status']} ({res.get('seconds', 0)} s)"
                      + (f" engaged={engaged_label(res.get('engine'))}" if "engine" in res else "")
                      + (f" - {'; '.join(res['reasons'])}" if res.get("reasons") else ""), flush=True)
                if res["status"] == "disturbed": disturbed[key] = True
                time.sleep(args.gap)  # the GPU lock is not FIFO: give other sessions' waiting runs a chance
                if res["status"] == "valid" or res["status"].startswith("skipped"):
                    done.add(key)
                elif res["status"].startswith("failed"):
                    break  # a crash is a result in itself; don't burn GPU time retrying it
    print(f"Done. Report: py {HERE / 'analyze.py'} {batch}  (pairs each config with its declared or matching -off "
          f"baseline; writes rows.csv and report.json into the batch)", flush=True)
    missing = configs_without_valid_runs(configs, state["runs"])
    if missing:
        sys.exit("BATCH FAILED: no valid run for:\n  " + "\n  ".join(
            f"{name}: {', '.join(sorted(set(tried))) or 'not run'} ({len(tried)} attempts)" for name, tried in missing.items()))

if __name__ == "__main__":
    main()
