"""Engine module checks in matrix.py: an "on" arm must not pass with the engine disabled, a broken hook, or a stale report,
and every shipped engine config must declare what each forced-on module is expected to do."""
import gzip, json, os, tempfile, time, unittest
from pathlib import Path
import matrix
from unittest.mock import patch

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
    p.write_text(json.dumps({"modules": mods})); return p

def all_on():
    s = {m: ("on", "explicit on") for m in IDS}
    s["lightbudget"] = ("off", "requires ScalableLux")
    return s

class Checks(unittest.TestCase):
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
    def test_laptop_campaign_plans(self):
        # Exercise the actual round rotation without launching the runner.
        for campaign, count in (("vulkanram", 6), ("uploadbudget-heavy", 4),
                                ("latencyprobe-4arm", 4), ("fpsboost-tail", 6),):
            path = HERE / f"configs-{campaign}.json"
            spec = json.loads(path.read_text())
            rounds = spec["rounds"]
            self.assertTrue(1 <= rounds <= 10)
            names = {c["name"] for c in spec["configs"]}
            self.assertEqual(len(names), count)
            for cfg in spec["configs"]:
                if "baseline" in cfg:
                    self.assertIn(cfg["baseline"], names)
                self.assertTrue((HERE / cfg["setup_file"]).is_file())
                self.assertIn("--mod-jar", matrix.command(cfg, "world", None, 200, "plan", "--setup-file"))
            registered = matrix.registered_modules()
            requested = {m for c in spec["configs"] for m in matrix.toggled_modules(c)}
            dependency = {"uploadbudget-heavy": "uploadbudget", "latencyprobe-4arm": "latencyprobe"}.get(campaign)
            self.assertEqual(requested - registered, {dependency} - registered if dependency else set())
            if dependency and dependency not in registered:
                with self.assertRaisesRegex(SystemExit, "not registered.*" + dependency):
                    matrix.check_campaign(spec, "world")
            with tempfile.TemporaryDirectory() as batch, patch("sys.argv", [
                    "matrix.py", "--configs", str(path), "--world", batch, "--batch", batch,
                    "--hud", "", "--gap", "0"]), patch.object(matrix, "keep_awake"), \
                    patch.object(matrix, "runner_flags", return_value="--setup-file"), \
                    patch.object(matrix, "run_one", side_effect=lambda *args: {"status": "skipped: plan"}) as run, \
                    patch("builtins.print"):
                with gzip.open(Path(batch) / "level.dat", "wb") as f:
                    f.write(b"\x08\x00\x04type\x00\x0fminecraft:noise")
                # Simulate the prerequisite landing only for the scheduling check.
                with patch.object(matrix, "registered_modules", return_value=registered | requested):
                    matrix.main()
            self.assertCountEqual([(call.args[0]["name"], call.args[1]) for call in run.call_args_list],
                                  [(name, r) for name in names for r in range(1, rounds + 1)])

    def test_vulkan_lineup(self):
        compat = {c["name"]: c for c in json.loads((HERE / "configs-compatbench.json").read_text())["configs"]}
        for cfg in json.loads((HERE / "configs-vulkanram.json").read_text())["configs"]:
            original = compat[cfg["name"].removesuffix("-repeat")]
            for key in ("setup_file", "exclude", "hud", "mod_jars", "props"):
                self.assertEqual(cfg[key], original[key], cfg["name"])

    def test_tail_controls(self):
        arms = {c["name"]: c for c in json.loads((HERE / "configs-fpsboost-tail.json").read_text())["configs"]}
        for path in ("fly", "spin"):
            prefix = f"fpsboost-{path}-"
            self.assertEqual(set(matrix.toggled_modules(arms[prefix + "off"]).values()), {"off"})
            self.assertEqual(arms[prefix + "pair"]["baseline"], prefix + "off")
            self.assertEqual(arms[prefix + "all"]["baseline"], prefix + "pair")
        for arm in arms.values():
            self.assertEqual(matrix.toggled_modules(arm).get("latencyprobe", "off"), "off")

    def test_heavy_rejects_flat_world(self):
        spec = json.loads((HERE / "configs-uploadbudget-heavy.json").read_text())
        with tempfile.TemporaryDirectory() as world, patch.object(matrix, "registered_modules",
                return_value=set(IDS) | {"uploadbudget"}):
            with gzip.open(Path(world) / "level.dat", "wb") as f:
                f.write(b"\x08\x00\x04type\x00\x0fminecraft:noise\x08\x00\x04type\x00\x0eminecraft:flat")
            with self.assertRaisesRegex(SystemExit, "non-flat"):
                matrix.check_campaign(spec, world)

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
                     "configs-compatbench-vulkan-fpsboost.json", "configs-benchharness.json"):
            spec = json.loads((HERE / name).read_text(encoding="utf-8"))
            for cfg in matrix.apply_expectations(spec["configs"], spec.get("expectations", {})):
                self.assertEqual(matrix.validate_config(cfg), [], f"{name}: {cfg['name']}")
                if any(v == "on" for k, v in cfg.get("props", {}).items() if k.startswith("vesper.engine.")):
                    self.assertTrue(cfg.get("expect_on"), f"{name}: {cfg['name']} has no expect_on")
    def test_compatbench_toggles_all_ten(self):
        spec = json.loads((HERE / "configs-compatbench.json").read_text(encoding="utf-8"))
        for cfg in spec["configs"]:
            self.assertEqual(sorted(matrix.toggled_modules(cfg)), sorted(IDS), cfg["name"])

    def test_followup_configs_match_compatbench(self):
        """The 10-per-side follow-up reuses the compat configs unchanged, and its rounds give >= 10 slots per config."""
        full = {c["name"]: c for c in json.loads((HERE / "configs-compatbench.json").read_text(encoding="utf-8"))["configs"]}
        spec = json.loads((HERE / "configs-compatbench-vulkan-fpsboost.json").read_text(encoding="utf-8"))
        names = [c["name"] for c in spec["configs"]]
        self.assertEqual(sorted(names), sorted(n for n in full if n.startswith(("vulkan-", "fpsboost-"))))
        for cfg in spec["configs"]: self.assertEqual(cfg, full[cfg["name"]], cfg["name"])
        full_exp = json.loads((HERE / "configs-compatbench.json").read_text(encoding="utf-8"))["expectations"]
        for k, v in spec["expectations"].items(): self.assertEqual(v, full_exp[k], k)
        self.assertGreaterEqual(spec["rounds"], 12)
    def test_far_fly_has_longer_warmup(self):
        for cfg in json.loads((HERE / "configs-compatbench.json").read_text(encoding="utf-8"))["configs"]:
            if cfg["name"].startswith("far-fly-"):
                self.assertGreaterEqual(int(cfg["props"]["vesper.bench.auto"]), 45, cfg["name"])
                cmd = matrix.command(cfg, None, None, 200, "t", "")
                secs = [cmd[i + 1] for i, x in enumerate(cmd) if x == "--seconds"]
                self.assertEqual(secs[-1], "240")  # argparse keeps the last --seconds
    def test_benchharness_pair_differs_only_in_benchharness(self):
        spec = json.loads((HERE / "configs-benchharness.json").read_text(encoding="utf-8"))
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
    def run_with(self, write_game, write_saved, stale=False):
        import types
        tmp = Path(tempfile.mkdtemp()); saved = tmp / "results" / "r1"; saved.mkdir(parents=True)
        old_cache, old_run, old_popen = matrix.CACHE, matrix.subprocess.run, matrix.subprocess.Popen
        matrix.CACHE = tmp / "cache"; game = matrix.CACHE / "local-game" / "sodium"; game.mkdir(parents=True)
        doc = json.dumps({"modules": {m: {"state": "off", "reason": "explicit off"} for m in IDS}})
        def fake_run(cmd, **kw):
            time.sleep(0.05)  # file times are coarser than time.time() on Windows: write clearly after run_one's t0
            if write_game: (game / "vesper-engine.json").write_text(doc)
            if write_saved:
                (saved / "vesper-engine.json").write_text(doc)
                if stale: old = time.time() - 3600; os.utime(saved / "vesper-engine.json", (old, old))
            (saved / "benchmark-rows.csv").write_text("x\n")
            return types.SimpleNamespace(stdout=f"Saved results to {saved}\n", stderr="", returncode=0)
        class Dummy:
            def __init__(self, *a, **k): pass
            def wait(self, t=None): return 0
            def kill(self): pass
        matrix.subprocess.run, matrix.subprocess.Popen = fake_run, Dummy
        try:
            cfg = {"name": "s-off", "setup": "sodium", "props": {f"vesper.engine.{m}": "off" for m in IDS}}
            args = types.SimpleNamespace(tag="t", world=None, hud=None, seconds=10)
            return matrix.run_one(cfg, 1, tmp / "batch", args, "")
        finally:
            matrix.CACHE, matrix.subprocess.run, matrix.subprocess.Popen = old_cache, old_run, old_popen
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
    def row(self, path, avg, low1, low01, med):
        return f"2026-12-18T10:00:00,{avg},{low1},{low01},9000,balanced,custom,4.00,{med},20.000,60.000,3,40,900,1200,lbl,{path},render=off,0.8.12"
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
        rows = list(_csv.DictReader((batch / "rows.csv").open(encoding="utf-8")))
        self.assertEqual(len(rows), 11)
        self.assertEqual({r["engaged_modules"] for r in rows if r["config"] == "far-fly-off"}, {"none"})
        self.assertEqual({r["engaged_modules"] for r in rows if r["status"] == "valid" and r["config"] == "far-fly-on"}, {"taskbudget"})
        self.assertEqual([r["engaged_modules"] for r in rows if r["status"] == "invalid"], ["no report"])
        self.assertTrue(all(r["baseline"] == "far-fly-off" for r in rows if r["config"] == "far-fly-on"))

if __name__ == "__main__":
    unittest.main()
