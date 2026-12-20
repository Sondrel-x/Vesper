import json
from pathlib import Path
import tempfile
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
        self.assertIn("vesper.preset=fps-boost", cmd)
        self.assertFalse(self.check())
        for change in (dict(fpsBoost=False), dict(profile="both"), dict(overridesHonoured=True),
                       dict(versions={"sodium": "1"}), dict(preset="custom")):
            self.assertTrue(self.check(**change))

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
