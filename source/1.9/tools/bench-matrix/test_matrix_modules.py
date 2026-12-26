"""Engine module checks in matrix.py: an "on" arm must not pass with the engine disabled, a broken hook, or a stale report,
and every shipped engine config must declare what each forced-on module is expected to do."""
import json, os, re, tempfile, time, unittest
from pathlib import Path
from unittest.mock import patch
import matrix

HERE = Path(__file__).resolve().parent
IDS = ["regionscan", "cullreuse", "taskbudget", "lightscan", "lightbudget", "farbudget", "entityvis", "renderstack",
       "frameclock", "entityglow"]

def on_cfg(**extra):
    cfg = {"name": "x-on", "props": {f"vesper.engine.{m}": "on" for m in IDS},
           "expect_on": ["taskbudget", "renderstack"],
           "allow_off": {m: "" for m in IDS if m not in ("taskbudget", "renderstack")}}
    cfg["allow_off"]["lightbudget"] = "requires ScalableLux"
    cfg.update(extra); return cfg

def report(states, **counters):
    mods = {m: {"state": s[0], "reason": s[1]} for m, s in states.items()}
    for m, c in counters.items(): mods[m].update(c)
    d = Path(tempfile.mkdtemp()); p = d / "vesper-engine.json"
    p.write_text(json.dumps({"finalReport": True, "modules": mods})); return p

def all_on():
    s = {m: ("on", "explicit on") for m in IDS}
    s["lightbudget"] = ("off", "requires ScalableLux")
    return s

class BenchShots(unittest.TestCase):
    def test_arms(self):
        off, on = json.loads((HERE / "archive" / "configs-benchshots.json").read_text())["configs"]
        for cfg, value in ((off, "false"), (on, "true"), ({"name": "default"}, "false")):
            self.assertEqual(matrix.validate_config(cfg), [])
            self.assertIn("vesper.bench.shot=" + value, matrix.command(cfg, None, None, 200, "test", ""))
        self.assertFalse(matrix.wants_shot({"no_hud": True}))
        self.assertEqual(matrix.toggled_modules(off), matrix.toggled_modules(on))
        self.assertEqual(set(matrix.toggled_modules(on).values()), {"off"})

    def test_shuffle(self):
        configs = list("abcdef")
        def plan(seed):
            return [matrix.round_order(configs, r, {"order_seed": seed}) for r in range(1, 8)]
        orders = plan(42)
        self.assertEqual(orders, plan(42))
        self.assertNotEqual(orders, plan(43))
        self.assertTrue(all(sorted(order) == configs for order in orders))
        self.assertTrue(any("".join(order) not in "".join(orders[0] * 2) for order in orders))

    def test_rotation(self):
        self.assertEqual([matrix.round_order(list("abc"), r, {"start_offset": 2}) for r in range(1, 5)],
                         list(map(list, ["cab", "abc", "bca", "cab"])))

    def test_archive(self):
        import base64
        png = base64.b64decode("iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mNk+A8AAQUBAScY42YAAAAASUVORK5CYII=")
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            src = root / "screenshots" / "vesper-bench-a_b.png"
            src.parent.mkdir()
            src.write_bytes(png)
            self.assertFalse(matrix.archive_shot(root, root, "a b", time.time()+10))
            self.assertTrue(matrix.archive_shot(root, root, "a b", 0))
            self.assertEqual((root / "screenshot.png").read_bytes(), png)
            src.write_bytes(png[:-1])
            self.assertFalse(matrix.archive_shot(root, root, "a b", 0))
            src.write_bytes(bytes(2000000))
            with patch.object(matrix, "smaller_png", return_value=png):
                self.assertTrue(matrix.archive_shot(root, root, "a b", 0))

class Checks(unittest.TestCase):
    def test_candidate_smoke(self):
        spec = json.loads((HERE / "archive" / "configs-smoke.json").read_text())
        self.assertEqual(spec["rounds"], 1)
        configs = {c["name"]: c for c in spec["configs"]}
        self.assertEqual(len(configs), 4)
        for setup, ids in [("vanilla", {"vesperterrain", "terraincontract", "vkprobe", "entityocclusion"}),
                           ("fps-boost", {"threadplan", "videosettings"})]:
            on = configs[f"smoke-{setup}-on"]
            off = configs[on["baseline"]]
            self.assertEqual(set(on["expect_on"]), ids)
            self.assertEqual({k.split(".")[0] for k in on["expect_positive"]}, ids)
            states = {m: (v, "explicit") for m, v in matrix.toggled_modules(on).items()}
            counters = {}
            for key in on["expect_positive"]:
                *parts, field = key.split(".")
                entry = counters
                for part in parts:
                    entry = entry.setdefault(part, {})
                entry[field] = 1
            self.assertEqual(matrix.check_modules(on, report(states, **counters)), [])
            self.assertEqual(len(matrix.check_modules(on, report(states))), len(on["expect_positive"]))
            for cfg in (off, on):
                self.assertEqual(cfg["setup"], setup)
                self.assertEqual(matrix.lineup(cfg)["name"], "vanilla" if setup == "vanilla" else "fps-boost-preset")
                self.assertEqual(cfg["props"]["vesper.bench.shot"], "true")
                self.assertEqual(matrix.validate_config(cfg), [])
                self.assertEqual(matrix.toggled_modules(cfg), {
                    m: "on" if cfg is on and m in ids else "off" for m in matrix.toggled_modules(off)})
            self.assertTrue(ids <= matrix.toggled_modules(off).keys())
        props = configs["smoke-vanilla-on"]["props"]
        self.assertEqual(props["vesper.engine.vesperterrain.translucent"], "true")
        # A debug tool, not part of the candidate. It was on in bench-1223-184225-17ad together with the other modules, so
        # its share of that RAM and lows regression is unmeasured until configs-replay.json has results.
        self.assertNotIn(matrix.REPLAY, props)

    def test_partial_replay_failure_fails_run(self):
        cfg = next(c for c in json.loads((HERE / "archive" / "configs-replay.json").read_text())["configs"]
                   if c["name"] == "split-replay-on")
        self.assertEqual(cfg["props"][matrix.REQUIRE_EXTRAS], "true")
        # A verified frame alone is not enough: with requireExtras the engine reports a later stop as module off
        # (TerrainContractCheck.module checks that side), and the run must fail on it.
        evidence = {"vkmeshreplay": {"verifiedFrames": 1}}
        states = {"vesperterrain": ("on", "explicit on"), "terraincontract": ("on", "explicit on")}
        states.update({m: ("off", "explicit off") for m in
                       ("entityglow", "entityvis", "lightscan", "regionscan", "renderstack")})
        self.assertEqual(matrix.check_modules(cfg, report(states, terraincontract=evidence)), [])
        states["terraincontract"] = ("off", "replay: stopped: replay frame failed: x")
        problems = matrix.check_modules(cfg, report(states, terraincontract=evidence))
        self.assertEqual(len(problems), 1)
        self.assertIn("terraincontract: expected on but reports off (replay: stopped", problems[0])
        # Dropping the flag is a config error, caught before any run.
        del cfg["props"][matrix.REQUIRE_EXTRAS]
        self.assertTrue(any(matrix.REQUIRE_EXTRAS in p for p in matrix.validate_config(cfg)))

    def test_replay_must_be_named(self):
        def problems(name, value):
            return matrix.validate_config({"name": name, "expect_on": ["terraincontract"], "props": {
                "vesper.engine.terraincontract": "on", matrix.REPLAY: value, matrix.REQUIRE_EXTRAS: "true"}})
        self.assertEqual(problems("split-replay-on", "bench"), [])
        self.assertEqual(problems("smoke-on", "false"), [])
        for name, value in (("smoke-on", "true"), ("smoke-on", "bench"), ("split-replay-on", "true")):
            self.assertTrue(any("debug only" in p for p in problems(name, value)), (name, value))
        # No shipped config runs it by accident, and each arm of the split adds one thing to its baseline.
        for path in HERE.rglob("configs*.json"):
            for cfg in json.loads(path.read_text(encoding="utf-8"))["configs"]:
                self.assertFalse([p for p in matrix.validate_config(cfg) if "debug only" in p], f"{path.name}: {cfg['name']}")
        split = {c["name"]: c for c in json.loads((HERE / "archive" / "configs-replay.json").read_text())["configs"]}
        for cfg in split.values():
            self.assertEqual(matrix.validate_config(cfg), [])
            if "baseline" in cfg:
                a, b = split[cfg["baseline"]]["props"], cfg["props"]
                diff = {k for k in {*a, *b} if a.get(k) != b.get(k)}
                if matrix.REPLAY in diff: diff.discard(matrix.REQUIRE_EXTRAS)  # only changes what the report accepts
                self.assertEqual(len(diff), 1, cfg["name"])

    def test_vulkan_exclusions(self):
        cfg = {"setup_file": "lineups/vulkan-preset.json", "exclude": ["extra"]}
        cmd = matrix.command(cfg, None, None, 90, "test", "--setup-file")
        excluded = {cmd[i+1] for i, arg in enumerate(cmd) if arg == "--exclude"}
        self.assertTrue({"dynamic-fps", "extra", "AANobbMI", "EIa1eiMm", "PtjYWJkn", "hoTWysuQ"} <= excluded)
        self.assertEqual(matrix.renderer_errors(cfg), [])
        for key in matrix.sodium_family():
            spec = {"mods": ["JYQhtZtO"], "exclude": list(excluded - {key})}
            with patch.object(matrix, "lineup", return_value=spec):
                self.assertIn(key, matrix.validate_config(dict(cfg, no_hud=True))[0])
        self.assertTrue(matrix.renderer_errors(dict(cfg, mod_jars=["sodium.jar"])))

    def test_engaged_on_arm_passes(self):
        p = report(all_on(), renderstack={"fastPushes": 5, "threadSwitches": 0})
        self.assertEqual(matrix.check_modules(on_cfg(), p, time.time() - 60), [])
    def test_disabled_engine_fails(self):
        p = report({m: ("off", "engine disabled") for m in IDS})
        problems = matrix.check_modules(on_cfg(), p)
        self.assertTrue(any("taskbudget: expected on" in x for x in problems))
        self.assertTrue(any("hook broken: engine disabled" in x for x in problems))
    def test_unavailable_hook_fails_even_when_allowed_off(self):
        s = all_on(); s["cullreuse"] = ("off", "culler hook unavailable: java.lang.NoSuchFieldException")
        p = report(s, renderstack={"fastPushes": 1})
        self.assertTrue(any(x.startswith("cullreuse: hook broken") for x in matrix.check_modules(on_cfg(), p)))
    def test_wrong_refusal_reason_fails(self):
        s = all_on(); s["lightbudget"] = ("off", "awaiting light")
        p = report(s, renderstack={"fastPushes": 1})
        self.assertTrue(any("lightbudget: expected to refuse" in x for x in matrix.check_modules(on_cfg(), p)))
    def test_on_without_counters_fails(self):
        p = report(all_on(), renderstack={"fastPushes": 0, "threadSwitches": 0})
        self.assertTrue(any("renderstack: reports on but its hook never ran" in x for x in matrix.check_modules(on_cfg(), p)))
    def test_untoggled_module_must_be_off(self):
        cfg = {"name": "sub", "props": {"vesper.engine.taskbudget": "on"}, "expect_on": ["taskbudget"]}
        p = report({"taskbudget": ("on", "explicit on"), "frameclock": ("on", "auto")})
        self.assertTrue(any("frameclock: not toggled" in x for x in matrix.check_modules(cfg, p)))
    def test_stale_report_rejected(self):
        p = report(all_on(), renderstack={"fastPushes": 1})
        old = time.time() - 3600; os.utime(p, (old, old))
        self.assertIn("predates", matrix.check_modules(on_cfg(), p, time.time() - 60)[0])
    def test_missing_report_rejected(self):
        self.assertIn("no engine report", matrix.check_modules(on_cfg(), Path(tempfile.mkdtemp()) / "vesper-engine.json")[0])

class Validation(unittest.TestCase):
    @patch.object(matrix, 'digest', new=lambda path: '0'*64)
    @patch.object(matrix, 'snapshot_configs', new=lambda configs, batch: configs)
    def test_laptop_campaign_plans(self):
        # Exercise the actual round rotation without launching the runner.
        for campaign, count in (("vulkanram", 7), ("vkvisibilityprobe", 2), ("uploadbudget-heavy", 4),
                                ("latencyprobe-4arm", 4), ("fpsboost-tail", 4), ("nextcampaign", 2)):
            path = HERE / "archive" / f"configs-{campaign}.json"
            spec = json.loads(path.read_text())
            rounds = spec["rounds"]
            self.assertTrue(1 <= rounds <= 10)
            names = {c["name"] for c in spec["configs"]}
            self.assertEqual(len(names), count)
            for cfg in spec["configs"]:
                if "baseline" in cfg:
                    self.assertIn(cfg["baseline"], names)
                if campaign != "nextcampaign":
                    self.assertTrue((HERE / cfg["setup_file"]).is_file())
                cmd = matrix.command(cfg, "world", None, 200, "plan", "--setup-file")
                if cfg["name"] == "vulkan-fly-noengine":
                    self.assertEqual(matrix.check_modules(cfg, Path("absent-report.json")), [])
                    self.assertTrue(cfg["hud"].endswith("vesper-hud-noengine.jar"))
                self.assertEqual("--mod-jar" in cmd, cfg["name"] != "vulkan-fly-noengine")
            with tempfile.TemporaryDirectory() as batch, patch("sys.argv", [
                    "matrix.py", "--configs", str(path), "--world", str(matrix.HERE / "lineups"), "--batch", batch,
                    "--hud", __file__, "--gap", "0"]), patch.object(matrix, "keep_awake"), \
                    patch.object(matrix, "runner_flags", return_value="--setup-file"), \
                    patch.object(matrix, "run_one", side_effect=lambda *args: {"status": "valid"}) as run, \
                    patch("builtins.print"):
                matrix.main()
            self.assertCountEqual([(call.args[0]["name"], call.args[1]) for call in run.call_args_list],
                                  [(name, r) for name in names for r in range(1, rounds + 1)])

    def test_integration_configs_dry_run(self):
        # Every config file merged into the integration build plans > 0 runs and starts nothing.
        for path in sorted(HERE.rglob("configs*.json")):
            name = path.name
            printed = []
            with patch("sys.argv", ["matrix", "--world", "test", "--dry-run", "--configs", str(path)]), \
                    patch.object(matrix, "keep_awake") as awake, patch.object(matrix, "run_one") as run, \
                    patch("builtins.print", side_effect=lambda *a, **k: printed.append(" ".join(map(str, a)))):
                matrix.main()
            planned = int(printed[0].split()[0])
            self.assertGreater(planned, 0, name)
            run.assert_not_called(); awake.assert_not_called()

    def test_no_arm_relies_on_engine_defaults(self):
        # The engine is on by default since 2.2. Every arm that loads it names each default-on module or sets the master
        # switch off, so a baseline stays a baseline. videosettings is only the settings screen and was on before.
        rules = (matrix.BASE / "hud" / "src" / "vesper" / "engine" / "AutoRules.java").read_text(encoding="utf-8")
        default_on = {m for m, *setups in re.findall(r'Map\.entry\("(\w+)", new Rule\((true|false), (true|false)', rules)
                      if "true" in setups} - {"videosettings"}
        self.assertIn("lightscan", default_on)
        for path in sorted(HERE.rglob("configs*.json")):
            for cfg in json.loads(path.read_text(encoding="utf-8"))["configs"]:
                no_engine = Path(cfg.get("hud") or "").name == "vesper-hud-noengine.jar" and not cfg.get("mod_jars")
                if cfg.get("no_hud") or no_engine or cfg.get("props", {}).get("vesper.engine") == "off": continue
                self.assertEqual(default_on - matrix.toggled_modules(cfg).keys(), set(), f"{path.name}: {cfg['name']}")

    def test_integration_module_switches(self):
        # The integration build registers uploadbudget, latencyprobe and environment; the vulkanram on/off arms differ
        # only in their module switches and keep the new modules off.
        spec = json.loads((HERE / "archive" / "configs-vulkanram.json").read_text(encoding="utf-8"))
        for cfg in spec["configs"]:
            if cfg["name"] == "vulkan-fly-noengine":
                self.assertFalse(matrix.toggled_modules(cfg))
                continue
            self.assertEqual(cfg["props"]["vesper.engine.uploadbudget"], "off", cfg["name"])
            self.assertEqual(cfg["props"]["vesper.engine.latencyprobe"], "off", cfg["name"])
            self.assertNotIn("vesper.engine.environment", cfg["props"], cfg["name"])
        # An untoggled environment module must still report off (it is off by default).
        cfg = next(c for c in spec["configs"] if c["name"] == "vulkan-fly-off")
        states = {m: ("off", "explicit off") for m in IDS + ["uploadbudget", "latencyprobe"]}
        states["environment"] = ("off", "auto environment (all (startup record)): unverified")
        self.assertEqual(matrix.check_modules(cfg, report(states), time.time() - 60), [])

    @patch.object(matrix, 'digest', new=lambda path: '0'*64)
    @patch.object(matrix, 'snapshot_configs', new=lambda configs, batch: configs)
    def test_config_without_valid_run_fails_batch(self):
        # bench-1223-184225-17ad: both FPS Boost arms crashed in every attempt and the batch still ended as a success.
        def batch(status):
            with tempfile.TemporaryDirectory() as tmp, patch("sys.argv", [
                    "matrix", "--configs", str(HERE / "archive" / "configs-smoke.json"), "--world", str(matrix.HERE / "lineups"), "--batch", tmp, "--hud", __file__,
                    "--gap", "0"]), patch.object(matrix, "keep_awake"), patch.object(matrix, "runner_flags", return_value=""), \
                    patch.object(matrix, "run_one", side_effect=lambda cfg, *a: {"status": status(cfg["name"])}) as run, \
                    patch("builtins.print"):
                try: matrix.main()
                finally: self.names = [c.args[0]["name"] for c in run.call_args_list]
        batch(lambda name: "valid")
        for bad in ("failed (exit 1)", "invalid", "skipped: runner lacks --setup-file"):
            with self.assertRaises(SystemExit) as stop:
                batch(lambda name: bad if "fps-boost" in name else "valid")
            text = str(stop.exception.code)
            self.assertIn("BATCH FAILED", text)
            self.assertIn(f"smoke-fps-boost-off: {bad}", text)
            self.assertIn(f"smoke-fps-boost-on: {bad}", text)
            self.assertNotIn("smoke-vanilla", text)
            self.assertEqual(len(set(self.names)), 4)  # the other configs still ran

    def test_empty_plan_fails(self):
        for option in (["--only", "missing"], ["--rounds", "0"], ["--retries", "-1"]):
            with patch("sys.argv", ["matrix", "--world", "test", "--dry-run", "--configs",
                                    str(HERE / "archive" / "configs-uploadbudget.json"), *option]):
                with self.assertRaisesRegex(SystemExit, "0 runs"):
                    matrix.main()

    def test_uploadbudget_needs_admissions(self):
        cfg = {"expect_on": ["uploadbudget"]}
        states = {"uploadbudget": ("on", "explicit on")}
        for count in (0, 1):
            path = report(states, uploadbudget={"sectionsAdmitted": count})
            self.assertEqual(matrix.check_modules(cfg, path, time.time() - 60) == [], count > 0)

    def test_undeclared_on_module(self):
        cfg = on_cfg(); del cfg["allow_off"]["cullreuse"]
        self.assertTrue(any("cullreuse: forced on" in x for x in matrix.validate_config(cfg)))
    def test_on_arm_without_expect_on(self):
        cfg = on_cfg(expect_on=[], allow_off={m: "" for m in IDS})
        self.assertTrue(any("a disabled engine would pass" in x for x in matrix.validate_config(cfg)))
    def test_off_arm_needs_nothing(self):
        self.assertEqual(matrix.validate_config({"name": "o", "props": {f"vesper.engine.{m}": "off" for m in IDS}}), [])
    def test_shipped_configs_are_valid(self):
        for name in ("configs-compatbench.json", "configs-engine-compat.json", "configs-farbudget.json",
                     "configs-compatbench-vulkan-fpsboost.json", "configs-benchharness.json", "configs-uploadbudget.json",
                     "configs-latencyprobe.json", "configs-environment.json", "configs-vulkanram.json",
                     "configs-uploadbudget-heavy.json", "configs-latencyprobe-4arm.json", "configs-fpsboost-tail.json",
                     "configs-nextcampaign.json", "configs-cullreuse.json"):
            spec = json.loads((HERE / "archive" / name).read_text(encoding="utf-8"))
            for cfg in matrix.apply_expectations(spec["configs"], spec.get("expectations", {})):
                self.assertEqual(matrix.validate_config(cfg), [], f"{name}: {cfg['name']}")
                if any(v == "on" for k, v in cfg.get("props", {}).items() if k.startswith("vesper.engine.")):
                    self.assertTrue(cfg.get("expect_on"), f"{name}: {cfg['name']} has no expect_on")
    def test_module_sub_option_is_not_a_module(self):
        cfg = {"props": {"vesper.engine.cullreuse": "on", "vesper.engine.cullreuse.adaptive": "off"}}
        self.assertEqual(matrix.toggled_modules(cfg), {"cullreuse": "on"})
    def test_cullreuse_arms_differ_only_in_cullreuse(self):
        # Each arm differs from its baseline only in the cullreuse switch and its adaptive sub-option; the no-adaptive
        # control exists on every path, and a stationary (free) path is covered.
        configs = {c["name"]: c for c in json.loads((HERE / "archive" / "configs-cullreuse.json").read_text(encoding="utf-8"))["configs"]}
        paths = set()
        for cfg in configs.values():
            paths.add(cfg["props"]["vesper.bench.path"])
            if "baseline" not in cfg: continue
            base = configs[cfg["baseline"]]
            diff = {k for k in set(base["props"]) | set(cfg["props"]) if base["props"].get(k) != cfg["props"].get(k)}
            self.assertLessEqual(diff, {"vesper.engine.cullreuse", "vesper.engine.cullreuse.adaptive"}, cfg["name"])
            self.assertIn("vesper.engine.cullreuse", diff, cfg["name"])
            self.assertEqual(base.get("setup", base.get("setup_file")), cfg.get("setup", cfg.get("setup_file")), cfg["name"])
        self.assertEqual(paths, {"fly", "spin", "free"})
        for name in ("cullreuse-noadaptive", "cullreuse-spin-noadaptive", "cullreuse-still-noadaptive"):
            self.assertEqual(configs[name]["props"]["vesper.engine.cullreuse.adaptive"], "off", name)
    def test_compatbench_toggles_all_ten(self):
        spec = json.loads((HERE / "archive" / "configs-compatbench.json").read_text(encoding="utf-8"))
        for cfg in spec["configs"]:
            self.assertEqual(sorted(matrix.toggled_modules(cfg)), sorted(IDS), cfg["name"])

    def test_followup_configs_match_compatbench(self):
        """The 10-per-side follow-up reuses the compat configs unchanged, and its rounds give >= 10 slots per config."""
        full = {c["name"]: c for c in json.loads((HERE / "archive" / "configs-compatbench.json").read_text(encoding="utf-8"))["configs"]}
        spec = json.loads((HERE / "archive" / "configs-compatbench-vulkan-fpsboost.json").read_text(encoding="utf-8"))
        names = [c["name"] for c in spec["configs"]]
        self.assertEqual(sorted(names), sorted(n for n in full if n.startswith(("vulkan-", "fpsboost-"))))
        for cfg in spec["configs"]: self.assertEqual(cfg, full[cfg["name"]], cfg["name"])
        full_exp = json.loads((HERE / "archive" / "configs-compatbench.json").read_text(encoding="utf-8"))["expectations"]
        for k, v in spec["expectations"].items(): self.assertEqual(v, full_exp[k], k)
        self.assertGreaterEqual(spec["rounds"], 12)
    def test_far_fly_has_longer_warmup(self):
        for cfg in json.loads((HERE / "archive" / "configs-compatbench.json").read_text(encoding="utf-8"))["configs"]:
            if cfg["name"].startswith("far-fly-"):
                self.assertGreaterEqual(int(cfg["props"]["vesper.bench.auto"]), 45, cfg["name"])
                cmd = matrix.command(cfg, None, None, 200, "t", "")
                secs = [cmd[i + 1] for i, x in enumerate(cmd) if x == "--seconds"]
                self.assertEqual(secs[-1], "240")  # argparse keeps the last --seconds
    def test_benchharness_pair_differs_only_in_benchharness(self):
        spec = json.loads((HERE / "archive" / "configs-benchharness.json").read_text(encoding="utf-8"))
        off, on = (next(c for c in spec["configs"] if c["name"] == n) for n in ("benchharness-off", "benchharness-on"))
        diff = {k for k in set(off["props"]) | set(on["props"]) if off["props"].get(k) != on["props"].get(k)}
        self.assertEqual(diff, {"vesper.engine.benchharness"})
        self.assertEqual(sorted(matrix.toggled_modules(off)), sorted(IDS + ["benchharness"]))
        for c in (off, on):
            self.assertEqual((c["setup"], c["hud"], c["mod_jars"]), ("fps-boost", "../../build/vesper-hud-noengine.jar",
                                                                     ["../../build/vesper-engine.jar"]))
            self.assertEqual((c["props"]["vesper.render"], c["props"]["vesper.render.startup"],
                              c["props"]["vesper.bench.path"]), ("off", "on", "fly"))
        # Today's engine has no such module: both arms must fail loudly rather than "pass" unmeasured.
        p = report({m: ("off", "explicit off") for m in IDS})
        self.assertTrue(any("benchharness: not registered" in x for x in matrix.check_modules(on, p)))
        self.assertTrue(any("benchharness: not registered" in x for x in matrix.check_modules(off, p)))

class Engagement(unittest.TestCase):
    def test_summary_lists_engaged_and_refused(self):
        s = all_on(); s["renderstack"] = ("on", "explicit on"); s["frameclock"] = ("off", "explicit off")
        e = matrix.engine_summary(report(s, renderstack={"fastPushes": 0, "threadSwitches": 0}))
        self.assertTrue(e["report"])
        self.assertNotIn("renderstack", e["engaged"])  # on without counters is not engaged
        self.assertIn("renderstack", e["refused"])
        self.assertEqual(e["refused"]["lightbudget"], "requires ScalableLux")
        self.assertNotIn("frameclock", e["refused"])  # explicit off is not a refusal
        self.assertIn("taskbudget", e["engaged"])
        self.assertEqual(matrix.engaged_label(e), "+".join(e["engaged"]))
    def test_missing_report_engages_nothing(self):
        e = matrix.engine_summary(Path(tempfile.mkdtemp()) / "vesper-engine.json")
        self.assertEqual(e, {"report": False, "engaged": [], "refused": {}})
        self.assertEqual(matrix.engaged_label(e), "no report")
        self.assertEqual(matrix.engaged_label(matrix.engine_summary(report({m: ("off", "explicit off") for m in IDS}))), "none")

class Archive(unittest.TestCase):
    """run_one copies each attempt's vesper-engine.json into the attempt folder and records the engaged modules."""
    def run_with(self, write_game, write_saved, stale=False, shot=False):
        import types
        tmp = Path(tempfile.mkdtemp()); saved = tmp / "results" / "r1"; saved.mkdir(parents=True)
        old_cache, old_run = matrix.CACHE, matrix.subprocess.run
        matrix.CACHE = tmp / "cache"; game = matrix.CACHE / "local-game" / "sodium"; game.mkdir(parents=True)
        doc = json.dumps({"finalReport": True, "modules": {m: {"state": "off", "reason": "explicit off"} for m in IDS}})
        def fake_run(cmd, **kw):
            self.assertEqual("vesper.bench.shot=true" in cmd, shot)
            if shot:
                label = cmd[cmd.index("--label") + 1]
                (game / "screenshots").mkdir()
                (game / "screenshots" / f"vesper-bench-{label}.png").write_bytes(b"image")
            resources = Path(cmd[cmd.index("--sample-out") + 1] + ".json")
            resources.write_text(json.dumps({"samples": 10, "background": {"disturbed": False}}))
            time.sleep(0.05)  # file times are coarser than time.time() on Windows: write clearly after run_one's t0
            if write_game: (game / "vesper-engine.json").write_text(doc)
            if write_saved:
                (saved / "vesper-engine.json").write_text(doc)
                if stale: old = time.time() - 3600; os.utime(saved / "vesper-engine.json", (old, old))
            (saved / "benchmark-rows.csv").write_text("x,creative,false,false\n")
            return types.SimpleNamespace(stdout=f"Saved results to {saved}\n", stderr="", returncode=0)
        matrix.subprocess.run = fake_run
        try:
            cfg = {"name": "s-off", "setup": "sodium", "props": {f"vesper.engine.{m}": "off" for m in IDS}}
            args = types.SimpleNamespace(tag="t", world=None, hud=None, seconds=10, validation_shot=shot)
            return matrix.run_one(cfg, 1, tmp / "batch", args, "")
        finally:
            matrix.CACHE, matrix.subprocess.run = old_cache, old_run
    def test_validation_shot(self):
        res = self.run_with(True, False, shot=True)
        self.assertEqual(res["status"], "valid")
        self.assertEqual((Path(res["out"]) / "validation.png").read_bytes(), b"image")

    def test_copied_from_game_folder(self):
        res = self.run_with(True, False)
        self.assertEqual(res["status"], "valid")
        self.assertTrue((Path(res["out"]) / "vesper-engine.json").exists())
        self.assertEqual(res["engine"], {"report": True, "engaged": [], "refused": {}})
    def test_fallback_to_runner_archive(self):
        res = self.run_with(False, True)
        self.assertEqual(res["status"], "valid")
        self.assertTrue(res["engine"]["report"])
    def test_stale_archive_not_copied(self):
        res = self.run_with(False, True, stale=True)
        self.assertEqual(res["status"], "failed (engine modules)")
        self.assertFalse(res["engine"]["report"])

class Validity(unittest.TestCase):
    """run_local.validity: Far fly loading hitches are not an inactivity throttle; a real throttle still is."""
    HEADER = ("time,average_fps,low_1_percent,low_0_1_percent,frames,tuning,preset,frame_time_spread_ms,median_fps,p99_ms,"
              "p999_ms,gc_count,gc_ms,heap_avg_mb,heap_max_mb,label,path,render_flags,sodium")
    @classmethod
    def setUpClass(cls):
        import importlib.util, sys
        spec = importlib.util.spec_from_file_location("run_local", HERE.parent / "local-game" / "run_local.py")
        cls.rl = importlib.util.module_from_spec(spec); spec.loader.exec_module(cls.rl)
    def test_legacy_pid_reuse(self):
        from unittest.mock import patch
        with patch.object(self.rl.subprocess, "run") as query:
            def held(cmd, ticks=10):
                query.return_value.stdout = f"{116444736000000000 + ticks}\t{cmd}\n"
                return self.rl.legacy_holder(19872, 2000)
            self.assertTrue(held(r'python "C:\test folder\run_local.py" --seconds 30'))
            self.assertFalse(held("python run_local.py", 30))
            self.assertFalse(held("", 30))
            self.assertTrue(held(""))
            self.assertFalse(held("python other_run_local.py"))
            query.return_value.stdout = ""
            self.assertFalse(self.rl.legacy_holder(19872, 2000))

    @unittest.skipUnless(os.name == "nt", "Windows byte-range lock")
    def test_empty_legacy_lock(self):
        with tempfile.TemporaryDirectory() as tmp, patch.multiple(
                self.rl, LOCK=Path(tmp)/".run.lock", GPU_LOCK=Path(tmp)/".gpu.lock"):
            lock = self.rl.LOCK
            lock.touch()
            os.utime(lock, (100, 100))
            self.rl.take_lock(wait=1)
            try:
                self.assertEqual(lock.read_text(), str(os.getpid()))
            finally:
                self.rl.release_lock()
            self.assertFalse(lock.exists())

    def test_sampler_early_exit(self):
        from types import SimpleNamespace
        with patch.object(self.rl.subprocess, "Popen") as launch:
            sampler = launch.return_value
            sampler.wait.side_effect = [self.rl.subprocess.TimeoutExpired("sampler", 2), 0]
            with self.rl.sample_game(SimpleNamespace(sample_out="resources", seconds=100)):
                sampler.kill.assert_not_called()
            sampler.kill.assert_called_once()
            self.assertEqual(sampler.wait.call_args_list[0].args, (2,))
            sampler.wait.assert_called_with()

    def test_resume_and_no_hud_validation(self):
        with tempfile.TemporaryDirectory() as tmp:
            batch = Path(tmp)
            spec = batch / "configs.json"
            spec.write_text(json.dumps({"configs": [{"name": "test", "no_hud": True}]}))
            argv = ["matrix", "--configs", str(spec), "--world", str(matrix.HERE / "lineups"), "--batch", tmp,
                    "--rounds", "1", "--hud", __file__, "--retries", "0"]
            with patch("sys.argv", argv + ["--validation-shot", "--dry-run"]):
                with self.assertRaisesRegex(SystemExit, "requires the HUD"):
                    matrix.main()
            runs = []
            for i, prefix in enumerate([Path("relative"), batch / "original"]):
                out = batch / "runs" / str(i)
                out.mkdir(parents=True)
                (out / "resources.json").write_text(json.dumps(
                    {"samples": i, "background": {"disturbed": False}}))
                runs.append(dict(config="test", round=1, status="valid", out=str(prefix/"runs"/str(i))))
            matrix.save_state(batch, {"runs": runs, "identity": matrix.identity(None, matrix.HERE / "lineups", [])})
            with patch("sys.argv", argv), patch.object(matrix, "keep_awake"), patch.object(
                    matrix, "runner_flags"), patch("builtins.print") as log, patch.object(matrix, "run_one") as launch:
                matrix.main()
                launch.assert_not_called()
                self.assertIn("valid -> invalid", str(log.call_args_list))
            first, second = matrix.load_state(batch)["runs"]
            self.assertEqual((first["was"], first["status"], second["status"]), ("valid", "invalid", "valid"))

    def row(self, path, avg, low1, low01, med):
        return f"2026-12-18T10:00:00,{avg},{low1},{low01},9000,balanced,custom,4.00,{med},20.000,60.000,3,40,900,1200,lbl,{path},render=off,0.8.12"
    def test_player_guard(self):
        import analyze
        with tempfile.TemporaryDirectory() as tmp:
            batch = Path(tmp)
            (batch / "state.json").write_text(json.dumps({"runs": [
                {"config": "test", "status": "valid", "out": tmp}]}))
            rows = batch / "benchmark-rows.csv"
            prefix = self.row("fly", 140, 70, 18, 150) + ",,,,,,,opengl,true,"  # wet spawn, then creative lift
            for values, invalid in (("creative,true,false", True), ("creative,false,false", False),
                                    ("survival,false,false", True), ("creative,false,true", True)):
                rows.write_text(prefix + values)
                header = self.HEADER + ",open,max_open,close,max_close,count,scene,backend,spawnInWater,gamemode,startInWater,died"
                self.assertEqual(bool(self.rl.validity(header, prefix + values)), invalid)
                self.assertEqual(matrix.unsafe_player(batch, require=True), invalid)
                state, data = analyze.collect(batch)
                self.assertEqual(state["runs"][0]["status"] == "invalid", invalid)
                self.assertEqual("test" in data, not invalid)
            rows.write_text("legacy")
            self.assertTrue(matrix.unsafe_player(batch, require=True))
            self.assertFalse(matrix.unsafe_player(batch))

    def test_mixed_guard_rows(self):
        import csv
        with tempfile.TemporaryDirectory() as tmp:
            path = Path(tmp) / "benchmark-rows.csv"
            prefix = self.row("fly", 140, 70, 18, 150).replace("lbl", '"a,b"') + ",,,,,,,opengl,"
            legacy = prefix + "creative,true,false"
            path.write_text(legacy)
            self.assertFalse(matrix.unsafe_player(tmp))
            self.assertTrue(matrix.unsafe_player(tmp, require=True))
            path.write_text(prefix + "creative,true,true")
            self.assertTrue(matrix.unsafe_player(tmp))
            current = prefix + "true,creative,false,false"
            for header in ("", self.HEADER + ",open,max_open,close,max_close,count,scene,backend,gamemode,startInWater,died\n"):
                path.write_text(header + legacy + "\n" + current + "\n")
                self.rl.repair_csv(path)
                with path.open(newline="") as stream:
                    columns, old, new = csv.reader(stream)
                self.assertEqual([len(columns), len(old), len(new)], [30, 30, 30])
                self.assertEqual(old[-4:], ["true", "creative", "", "false"])
                self.assertEqual(new, next(csv.reader([current])))

    def test_renderer_campaign_dry_run(self):
        import analyze
        def load(filename):
            doc = json.loads((HERE / "archive" / filename).read_text(encoding="utf-8"))
            self.assertEqual(doc["rounds"], 5)
            for cfg in doc["configs"]:
                self.assertEqual(matrix.validate_config(cfg), [])
                cmd = matrix.command(cfg, "creative", None, 90, "validation", "--setup-file")
                self.assertEqual(cmd[cmd.index("--world") + 1], "creative")
                self.assertIn("--mod-jar", cmd)
            return {c["name"]: c for c in doc["configs"]}

        arms = load("configs-vesper-vs-sodium.json")
        self.assertEqual(len(arms), 6)
        pairs = analyze.baselines_for(arms, arms, arms)
        for scene in ("fly", "spin"):
            vanilla, sodium, vesper = [arm + "-" + scene for arm in ("vanilla", "sodium", "vesper")]
            self.assertEqual(pairs[vesper], sodium)
            self.assertEqual(pairs[sodium], vanilla)
            self.assertEqual(arms[sodium]["setup_file"], "lineups/sodium-only.json")
            self.assertEqual(arms[vesper]["expect_environment"]["profile"], "standalone")
            props = arms[vanilla]["props"]
            self.assertEqual(props["vesper.bench.path"], scene)
            self.assertNotIn("vesper.bench.shot", props)
            self.assertEqual(analyze.baselines_for(arms, arms, arms, alternate=True)[vesper], vanilla)
            self.assertEqual(props["vesper.bench.lift"], "true")
            self.assertEqual(arms[sodium]["props"], props)
            self.assertEqual(arms[vesper]["props"], {**props, "vesper.engine.vesperterrain": "on"})

    def test_archive_shot(self):
        import tempfile
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            shot = root / "screenshots" / "vesper-bench-test_fly.png"
            shot.parent.mkdir()
            shot.write_bytes(b"first")
            self.assertFalse(matrix.archive_shot(root, root, "test fly", 0))

    def test_vesperterrain_configs_start_lifted(self):
        """The M16 STANDALONE A/B (laptop bench 1220-215959: 0/40 wet starts) must start dry at height on both arms."""
        cfgs = json.loads((HERE / "archive" / "configs-vesperterrain.json").read_text(encoding="utf-8"))["configs"]
        self.assertTrue(cfgs)
        for cfg in cfgs:
            self.assertEqual(cfg["props"].get("vesper.bench.lift"), "true", cfg["name"])

    def test_fly_hitches_valid(self):
        self.assertEqual(self.rl.validity(self.HEADER, self.row("fly", 140, 70, 18, 150)), [])
    def test_spin_keeps_strict_rule(self):
        self.assertTrue(any("throttle" in x for x in self.rl.validity(self.HEADER, self.row("spin", 140, 70, 18, 150))))
    def test_fly_sustained_throttle_invalid(self):
        self.assertTrue(any("throttle" in x for x in self.rl.validity(self.HEADER, self.row("fly", 140, 29, 10, 150))))
    def test_fly_stall_still_caught_by_average(self):
        self.assertTrue(any("far below median" in x for x in self.rl.validity(self.HEADER, self.row("fly", 90, 60, 18, 150))))

class Report(unittest.TestCase):
    """analyze.py: per-pair baselines (no absent global baseline), rows.csv with engaged modules, report.json engine."""
    def test_pairs_and_rows(self):
        import csv as _csv, subprocess, sys
        import analyze
        self.assertEqual(analyze.off_twin("far-fly-on"), "far-fly-off")
        self.assertEqual(analyze.off_twin("on-x-on"), "on-x-off")
        self.assertIsNone(analyze.off_twin("far-fly-off"))
        b = analyze.baselines_for(["a-off", "a-on", "h"], {"h": {"baseline": "a-off"}}, {"a-off": 1, "a-on": 1})
        self.assertEqual(b, {"a-off": None, "a-on": "a-off", "h": "a-off"})
        self.assertEqual(analyze.baselines_for(["a-on"], {}, {"x": 1}, "x"), {"a-on": "x"})
        self.assertEqual(analyze.baselines_for(["a-on"], {}, {"a-off": 1}, "velocity-off"), {"a-on": "a-off"})
        batch = Path(tempfile.mkdtemp()); runs = []
        for name, fps, state in (("far-fly-off", 100, "off"), ("far-fly-on", 110, "on")):
            for i in range(5):
                out = batch / "runs" / f"{name}-r{i}-a1"; out.mkdir(parents=True)
                (out / "benchmark-rows.csv").write_text(f"t,{fps + i},{fps // 2},{fps // 3},9000,b,c,4,{fps + i},20,60,1,10,1,1,l,fly,r,s\n")
                mods = {"taskbudget": {"state": state, "reason": f"explicit {state}"}}
                (out / "vesper-engine.json").write_text(json.dumps({"modules": mods}))
                runs.append({"config": name, "round": i + 1, "status": "valid", "out": str(out)})
        runs.append({"config": "far-fly-on", "round": 6, "status": "invalid", "out": None})
        (batch / "state.json").write_text(json.dumps({"configs": [{"name": "far-fly-off"}, {"name": "far-fly-on"}], "runs": runs}))
        text = subprocess.check_output([sys.executable, str(HERE / "analyze.py"), str(batch)], text=True)
        self.assertNotIn("velocity-off", text)
        rep = json.loads((batch / "report.json").read_text())
        self.assertEqual(rep["baseline"], "per-config")
        on = rep["configs"]["far-fly-on"]
        self.assertEqual(on["baseline"], "far-fly-off")
        self.assertAlmostEqual(on["comparisons"]["average_fps"]["ratio"], 112 / 102)  # medians of 110..114 vs 100..104
        self.assertEqual(on["engine"], {"runs": 5, "reports": 5, "engaged_runs": {"taskbudget": 5}})
        self.assertIsNone(rep["configs"]["far-fly-off"]["baseline"])
        with (batch / "rows.csv").open(encoding="utf-8") as stream:
            rows = list(_csv.DictReader(stream))
        self.assertEqual(len(rows), 11)
        self.assertEqual({r["engaged_modules"] for r in rows if r["config"] == "far-fly-off"}, {"none"})
        self.assertEqual({r["engaged_modules"] for r in rows if r["status"] == "valid" and r["config"] == "far-fly-on"}, {"taskbudget"})
        self.assertEqual([r["engaged_modules"] for r in rows if r["status"] == "invalid"], ["no report"])
        self.assertTrue(all(r["baseline"] == "far-fly-off" for r in rows if r["config"] == "far-fly-on"))

class HarnessTests(unittest.TestCase):
    def test_order(self):
        arms = list(range(9))
        state = {"runs": []}
        for rnd in range(1, 6):
            self.assertEqual(matrix.round_order(arms, rnd, state), arms if rnd % 2 else arms[::-1])
            state.update(balanced=True, runs=[{}])
        arms = ["a-off", "a-on", "b-off", "b-on"]
        for rnd in range(1, 7):
            self.assertEqual(matrix.round_order(arms, rnd), arms if rnd % 2 else arms[::-1])

        orders = [matrix.round_order(arms[:3], rnd) for rnd in range(1, 7)]
        self.assertEqual(len(set(map(tuple, orders))), 6)
        self.assertEqual([o.index(arms[0]) < o.index(arms[1]) for o in orders], [True, False] * 3)

    def test_resume_only(self):
        with tempfile.TemporaryDirectory() as tmp, patch.object(matrix, "keep_awake"), \
                patch.object(matrix, "runner_flags", return_value=""), \
                patch.object(matrix, "mark_disturbed", side_effect=lambda r: r), \
                patch.object(matrix, "run_one", side_effect=lambda *a: {"status": "valid"}) as run:
            spec = Path(tmp) / "spec.json"
            spec.write_text(json.dumps({"configs": [{"name": "a"}, {"name": "b"}]}))
            argv = ["matrix", "--configs", str(spec), "--world", str(matrix.HERE / "lineups"), "--batch", tmp,
                    "--gap", "0", "--hud", __file__, "--rounds", "1", "--only"]
            for selection in ("a", "b", "a,b"):
                with patch("sys.argv", argv + [selection]):
                    matrix.main()
            self.assertEqual(run.call_count, 2)
            self.assertEqual([c["name"] for c in matrix.load_state(Path(tmp))["configs"]], ["a", "b"])

    def test_retry_earlier_round(self):
        with tempfile.TemporaryDirectory() as tmp:
            spec = Path(tmp) / "spec.json"
            spec.write_text(json.dumps({"real_terrain": True, "configs": [{"name": "x"}]}))
            argv = ["matrix", "--configs", str(spec), "--world", str(matrix.HERE / "lineups"), "--batch", tmp, "--gap", "0", "--hud", __file__]
            results = [dict(status="valid", out=tmp, measurements={"sectionsAdmitted": sections})
                       for sections in (10, 100, 105, 101)]
            with patch("sys.argv", argv), patch.object(matrix, "run_one", side_effect=results), \
                    patch.object(matrix, "require_terrain"), patch.object(matrix, "keep_awake"), \
                    patch.object(matrix, "runner_flags", return_value=""):
                matrix.main()
            runs = matrix.load_state(Path(tmp))["runs"]
            self.assertEqual([r["round"] for r in runs], [1, 2, 3, 1])
            self.assertEqual([r["status"] for r in runs], ["invalid", "valid", "valid", "valid"])

    def test_no_implicit_gc_logging(self):
        self.assertFalse(any("Xlog:gc" in arg for arg in matrix.command({}, "", "", 100, "test", "--jvm-arg")))

    def test_world_generator(self):
        import gzip
        with tempfile.TemporaryDirectory() as tmp:
            level = Path(tmp) / "level.dat"
            level.write_bytes(gzip.compress(b"\x08\x00\x0dgeneratorName\x00\x07default"))
            matrix.require_terrain(tmp)
            level.write_bytes(gzip.compress(b"minecraft:noise"))
            matrix.require_terrain(tmp)
            level.write_bytes(gzip.compress(b"minecraft:noise\x08\x00\x04type\x00\x0eminecraft:flat"))
            with self.assertRaises(SystemExit):
                matrix.require_terrain(tmp)

if __name__ == "__main__":
    unittest.main()
