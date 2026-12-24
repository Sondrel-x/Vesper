"""Campaign contract checks. No game, downloads or performance measurements."""
import json
import unittest
from unittest.mock import patch

import matrix


class Campaign(unittest.TestCase):
    def test_scenarios(self):
        spec = json.loads((matrix.HERE / "configs.json").read_text())
        self.assertGreater(spec["rounds"], 0)
        scenes = {"normal", "fly", "menus", "far", "combat-hud", "multiplayer", "particles", "soak"}
        for scene in scenes:
            arms = [c for c in spec["configs"] if c["scenario"] == scene]
            names = {c["name"] for c in arms}
            self.assertEqual(len(names), 9)
            for arm in arms:
                self.assertFalse(matrix.validate_config(arm))
                self.assertTrue(matrix.wants_shot(arm))
                self.assertEqual(arm["props"]["vesper.bench.lift"], "true")
                if "baseline" in arm:
                    self.assertIn(arm["baseline"], names)
                self.assertIn(arm["expect_environment"]["profile"], {"standalone", "sodium", "vulkanmod"})
            with patch("sys.argv", ["matrix", "--world", "offline", "--scenario", scene, "--dry-run"]), \
                    patch.object(matrix, "run_one") as run, patch("builtins.print") as output:
                matrix.main()
                self.assertEqual(output.call_args_list[0].args[0], f"45 planned runs (5 rounds)")
                run.assert_not_called()

    def test_missing_drivers_stop_before_runner(self):
        for scene in ("multiplayer", "combat-hud"):
            with patch("sys.argv", ["matrix", "--world", "offline", "--scenario", scene]), \
                    patch.object(matrix, "run_one") as run, self.assertRaisesRegex(SystemExit, "Missing scenario drivers"):
                matrix.main()
            run.assert_not_called()
