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
        configs = json.loads((matrix.HERE / "configs-vulkanram.json").read_text())["configs"]
        cfg = next(c for c in configs if c["name"] == "vulkan-fly-noengine")
        run = dict(config=cfg["name"], status="valid", out=str(self.out))
        (self.out / "state.json").write_text(json.dumps(dict(configs=[cfg], runs=[run])))
        state, data = analyze.collect(self.out)
        self.assertIn(cfg["name"], data)
        self.assertTrue(matrix.profile_errors(dict(cfg, mod_jars=["vesper-engine.jar"]), self.out))

    def test_cpu_pair(self):
        off, on = json.loads((matrix.HERE / "configs-cpubound.json").read_text())["configs"]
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
        spec = json.loads((matrix.HERE / "configs-cullreuse-cpubound.json").read_text())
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
