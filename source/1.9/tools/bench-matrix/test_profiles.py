import json
from pathlib import Path
import tempfile
import runpy
import unittest

import analyze
import matrix


class Profiles(unittest.TestCase):
    def setUp(self):
        tmp = tempfile.TemporaryDirectory()
        self.addCleanup(tmp.cleanup)
        self.out = Path(tmp.name)
        self.cfg = dict(name="a", setup="fps-boost", props={"vesper.engine.environment": "off"})
        self.env = dict(profile="sodium", fpsBoost=True, preset="fps-boost", overridesHonoured=False,
                        versions=dict(sodium="1", krypton="1"))

    def check(self, **changes):
        (self.out / "vesper-engine.json").write_text(json.dumps(dict(environment=dict(self.env, **changes))))
        return matrix.profile_errors(self.cfg, self.out)

    def test_preset_and_lineup(self):
        cmd = matrix.command(self.cfg, None, None, 60, "label", "")
        preset = runpy.run_path(str(matrix.RUNNER))["preset_props"]
        props = [cmd[i+1] for i, arg in enumerate(cmd) if arg == "--prop"]
        self.assertNotIn("vesper.preset=fps-boost", props)
        for setup in ("fps-boost", "fps-boost-preset"):
            applied = preset(setup, props)
            self.assertEqual(applied.count("vesper.preset=fps-boost"), 1)
            self.assertEqual(preset(setup, applied), applied)
            self.assertEqual(preset(setup, ["vesper.preset=custom"]), ["vesper.preset=custom"])
        self.assertFalse(self.check())
        for change in (dict(fpsBoost=False), dict(profile="both"), dict(overridesHonoured=True),
                       dict(versions={"sodium": "1"}), dict(preset="custom")):
            self.assertTrue(self.check(**change))

    def test_no_engine_archive(self):
        configs = json.loads((matrix.HERE / "archive" / "configs-vulkanram.json").read_text())["configs"]
        cfg = next(c for c in configs if c["name"] == "vulkan-fly-noengine")
        run = dict(config=cfg["name"], status="valid", out=str(self.out))
        (self.out / "state.json").write_text(json.dumps(dict(configs=[cfg], runs=[run])))
        state, data = analyze.collect(self.out)
        self.assertIn(cfg["name"], data)
        self.assertTrue(matrix.profile_errors(dict(cfg, mod_jars=["vesper-engine.jar"]), self.out))

    def test_cpu_pair(self):
        off, on = json.loads((matrix.HERE / "archive" / "configs-cpubound.json").read_text())["configs"]
        self.assertEqual(on["expect_on"], ["cullreuse"])
        self.assertEqual(off["props"]["vesper.engine.cullreuse"], "off")
        self.assertEqual(on["props"], dict(off["props"], **{"vesper.engine.cullreuse": "on"}))
        self.assertNotIn("vesper.engine.cpubound", on["props"])

    def test_bad_scene_rows(self):
        run = dict(config="a", status="valid", out=str(self.out))
        for raw in ("{", "[]", '{"frames":0,"samples":1,"totalNs":2}', '{"frames":"1"}'):
            (self.out / "benchmark-scene.json").write_text(raw)
            row = analyze.attempt_rows(dict(runs=[run]), {})[0]
            self.assertEqual(row["traversal_ms_per_frame"], "")
            self.assertEqual(row["traversal_samples"], "")

    def test_archive_recheck(self):
        self.check(fpsBoost=False)
        run = dict(config="a", status="valid", out=str(self.out))
        (self.out / "state.json").write_text(json.dumps(dict(configs=[self.cfg], runs=[run])))
        state, data = analyze.collect(self.out)
        self.assertFalse(data)
        self.assertEqual(state["runs"][0]["status"], "invalid")

    def test_cpu_scene(self):
        spec = json.loads((matrix.HERE / "archive" / "configs-cullreuse-cpubound.json").read_text())
        self.assertEqual((spec["rounds"], len(spec["configs"])), (8, 6))
        self.cfg = spec["configs"][0]
        self.env.update(fpsBoost=False, versions={"sodium": "1"}, overlay={})
        self.assertTrue(self.check())
        (self.out / "options.txt").write_text("renderDistance:32")
        scene = self.out / "benchmark-scene.json"
        scene.write_text(json.dumps(dict(path="fly", samples=5, frames=10, totalNs=1000000)))
        self.assertFalse(self.check())
        self.assertTrue(self.check(overlay={"iris": True}))
        run = dict(config="a", status="valid", out=str(self.out))
        self.assertEqual(analyze.attempt_rows(dict(runs=[run]), {})[0]["traversal_ms_per_frame"], 0.1)
        scene.write_text(json.dumps(dict(path="fly", samples=0, frames=10, totalNs=0)))
        self.assertTrue(self.check())

    def test_cpu_scene_vanilla(self):
        """Vanilla-renderer arms at RD32: the Sodium traversal timer has nothing to hook (samples 0), frames must be > 0."""
        spec = json.loads((matrix.HERE / "archive" / "configs-candidate3.json").read_text())
        vanilla = next(c for c in spec["configs"] if c["name"] == "c3-vanilla-fly")
        sodium = next(c for c in spec["configs"] if c["name"] == "c3-sodium-fly")
        self.assertFalse(matrix.sodium_renderer(vanilla))
        self.assertTrue(matrix.sodium_renderer(sodium))
        self.assertTrue(matrix.sodium_renderer(self.cfg))  # fps-boost
        self.cfg = vanilla
        self.env = dict(overridesHonoured=False, versions={"minecraft": "1.21.11"}, overlay={})
        (self.out / "options.txt").write_text("renderDistance:32")
        scene = self.out / "benchmark-scene.json"
        scene.write_text(json.dumps(dict(path="fly", samples=0, frames=10, totalNs=0)))
        self.assertFalse(self.check())
        for bad in (dict(path="spin", samples=0, frames=10, totalNs=0), dict(path="fly", samples=0, frames=0, totalNs=0),
                    dict(path="fly", frames=10)):
            scene.write_text(json.dumps(bad))
            self.assertTrue(self.check(), bad)
        scene.write_text(json.dumps(dict(path="fly", samples=0, frames=10, totalNs=0)))
        (self.out / "options.txt").write_text("renderDistance:12")
        self.assertTrue(self.check())
        # The Sodium arm keeps the strict rule: 0 traversal samples is an inactive timer.
        self.cfg = sodium
        self.env = dict(profile="sodium", fpsBoost=False, overridesHonoured=False, versions={"sodium": "1"}, overlay={})
        (self.out / "options.txt").write_text("renderDistance:32")
        self.assertTrue(self.check())
        scene.write_text(json.dumps(dict(path="fly", samples=5, frames=10, totalNs=1000)))
        self.assertFalse(self.check())

    def test_candidate3(self):
        spec = json.loads((matrix.HERE / "archive" / "configs-candidate3.json").read_text())
        configs = spec["configs"]
        self.assertEqual(spec["rounds"], 1)
        self.assertFalse([p for c in configs for p in matrix.validate_config(c)])
        arms = ("vanilla", "vt", "vt-mdi", "vt-mdi-hiz", "sodium")
        names = [f"c3-{a}-{p}" for p in ("fly", "spin") for a in arms]
        self.assertEqual(sorted(c["name"] for c in configs), sorted(names))
        by = {c["name"]: c for c in configs}
        for p in ("fly", "spin"):
            base = by[f"c3-vanilla-{p}"]
            for c in (by[f"c3-{a}-{p}"] for a in arms):
                self.assertEqual(c["props"]["vesper.bench.path"], p)
                self.assertEqual(c["props"]["vesper.bench.shot"], "true")
                self.assertIn("--cpu-scene", c["runner_args"])
                self.assertEqual(c.get("baseline"), None if c is base else base["name"])
            # Each arm adds exactly one switch to the previous one.
            vt, mdi, hiz = by[f"c3-vt-{p}"], by[f"c3-vt-mdi-{p}"], by[f"c3-vt-mdi-hiz-{p}"]
            self.assertEqual({k: v for k, v in vt["props"].items() if base["props"].get(k) != v},
                             {"vesper.engine.vesperterrain": "on"})
            self.assertEqual({k: v for k, v in mdi["props"].items() if vt["props"].get(k) != v},
                             {"vesper.engine.vesperterrain.mdi": "true"})
            self.assertEqual({k: v for k, v in hiz["props"].items() if mdi["props"].get(k) != v},
                             {"vesper.engine.vesperhiz": "on"})
            self.assertEqual(vt["expect_on"], ["vesperterrain"])
            self.assertEqual(mdi["expect_on"], ["vesperterrain"])
            for arm in (mdi, hiz):
                self.assertIn("vesperterrain.mdi.mdiCalls", arm["expect_positive"])
                self.assertEqual(arm["expect_equal"], {"vesperterrain.mdi.state": "engaged"})
            self.assertEqual("vesperhiz.regionsHizCulled" in hiz["expect_positive"], p == "spin")
            self.assertEqual(sorted(hiz["expect_on"]), ["vesperhiz", "vesperterrain"])
            self.assertEqual(by[f"c3-sodium-{p}"]["setup_file"], "lineups/sodium-only.json")
            self.assertEqual(by[f"c3-sodium-{p}"]["props"], base["props"])
            self.assertNotIn("setup_file", base)

    def candidate3_problems(self, name, mdi=None, hiz=None):
        """check_modules of one arm against a healthy report with the given vesperterrain.mdi / vesperhiz changes."""
        spec = json.loads((matrix.HERE / "archive" / "configs-candidate3.json").read_text())
        cfg = next(c for c in spec["configs"] if c["name"] == name)
        modules = {m: dict(state=v, reason=f"explicit {v}") for m, v in matrix.toggled_modules(cfg).items()}
        modules["vesperterrain"]["mdi"] = {"state": "engaged", "mdiCalls": 5000, **(mdi or {})}
        modules["vesperhiz"].update({"regionsTested": 900, "regionsHizCulled": 40, **(hiz or {})})
        path = self.out / "vesper-engine.json"
        path.write_text(json.dumps(dict(finalReport=True, modules=modules)))
        return matrix.check_modules(cfg, path)

    def test_candidate3_mdi_fallback_fails(self):
        """A permanent MDI fallback keeps its earlier positive mdiCalls: the arm must still fail."""
        for name in ("c3-vt-mdi-fly", "c3-vt-mdi-hiz-fly", "c3-vt-mdi-spin", "c3-vt-mdi-hiz-spin"):
            self.assertEqual(self.candidate3_problems(name), [])
            for state in ("stage-1 multi-draw: GL error 0x505 after MDI region draws", None):
                problems = self.candidate3_problems(name, mdi=dict(state=state))
                self.assertEqual(len(problems), 1, name)
                self.assertIn("vesperterrain.mdi.state: expected 'engaged'", problems[0])

    def test_candidate3_spin_needs_hiz_culls(self):
        """Spin is the arm where HiZ can cull: zero culls fails there; in fly zero is by design."""
        problems = self.candidate3_problems("c3-vt-mdi-hiz-spin", hiz=dict(regionsHizCulled=0))
        self.assertEqual(len(problems), 1)
        self.assertIn("vesperhiz.regionsHizCulled", problems[0])
        self.assertEqual(self.candidate3_problems("c3-vt-mdi-hiz-fly", hiz=dict(regionsHizCulled=0)), [])

    def test_candidate3_plan(self):
        """What --dry-run validates, plus the runner command each arm would launch (nothing is started)."""
        spec = json.loads((matrix.HERE / "archive" / "configs-candidate3.json").read_text())
        configs = matrix.apply_expectations(spec["configs"], spec.get("expectations", {}))
        self.assertEqual(len(configs) * int(spec["rounds"]), 10)
        for cfg in configs:
            self.assertEqual(matrix.renderer_errors(cfg), [])
            cmd = matrix.command(cfg, "world", None, 200, "c3", "--setup-file")
            self.assertIsNotNone(cmd, cfg["name"])
            props = [cmd[i + 1] for i, a in enumerate(cmd) if a == "--prop"]
            self.assertIn("--cpu-scene", cmd)
            self.assertIn("vesper.bench.shot=true", props)
            self.assertIn(f"vesper.bench.path={cfg['props']['vesper.bench.path']}", props)
            self.assertEqual(sum(a == "--mod-jar" for a in cmd), 1)
            self.assertEqual("vesper.engine.vesperterrain.mdi=true" in props, "-mdi" in cfg["name"])
            self.assertEqual("vesper.engine.vesperhiz=on" in props, "-hiz" in cfg["name"])
            self.assertEqual("--setup-file" in cmd, cfg["name"].startswith("c3-sodium"))
            # Without --setup-file support the runner would skip the Sodium arm instead of running it as vanilla.
            if cfg.get("setup_file"): self.assertIsNone(matrix.command(cfg, "world", None, 200, "c3", ""))
