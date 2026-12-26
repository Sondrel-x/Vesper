import tempfile
import unittest
from pathlib import Path
from unittest.mock import patch

import matrix
import paired


class Analysis(unittest.TestCase):
    def test_quantiles(self):
        self.assertAlmostEqual(paired.critical(12, .05), 2.200985, places=5)
        self.assertAlmostEqual(paired.critical(13, .05), 2.178813, places=5)

    def rows(self, ratio, noise=.0001):
        return [(dict.fromkeys(paired.PRIMARY, 100),
                 {k: 100*(ratio + noise*(-1)**i)**(-1 if k in paired.PRIMARY[:2] else 1)
                  for k in paired.PRIMARY}) for i in range(12)]

    def test_verdict(self):
        for ratio, verdict in [(1.1, "slower"), (.9, "faster"), (1, "no relevant difference")]:
            self.assertTrue(paired.estimate(self.rows(ratio))["verdict"].startswith(verdict))
        rows = self.rows(1)
        del rows[0][1]["peak_ram_mib"]
        self.assertEqual(paired.estimate(rows)["verdict"], "no relevant difference")

    def test_design_and_looks(self):
        self.assertEqual(paired.design(self.rows(1)[:4])[0], 12)
        self.assertEqual(paired.design(self.rows(1, .1)[:4])[0], 48)
        state = dict(configs=[{}, dict(frozen_mode="locked")])
        rows = self.rows(1, .1)
        with patch.object(paired, "pairs", return_value=rows):
            self.assertTrue(paired.report(state, 12)["second_required"])
        with patch.object(paired, "pairs", return_value=rows*2):
            self.assertFalse(paired.report(state, 12)["second_required"])
        with patch.object(paired, "pairs", return_value=self.rows(1)*2):
            with self.assertRaises(ValueError):
                paired.report(state, 12)

    def test_stutter_only(self):
        with tempfile.TemporaryDirectory() as tmp:
            path = Path(tmp) / "status.txt"
            reason = "invalid: inactivity/background throttle signature (0.1% low 20 FPS vs median 144)"
            path.write_text(reason)
            self.assertTrue(matrix.stutter_flags(path.parent))
            path.write_text(reason + "; failure")
            self.assertFalse(matrix.stutter_flags(path.parent))
