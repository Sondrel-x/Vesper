"""Background-activity verdicts (sampler.disturbance) and how matrix.py treats disturbed runs."""
import json, tempfile, unittest
from pathlib import Path
import sampler, matrix

class Disturbance(unittest.TestCase):
    def test_quiet_run(self):
        self.assertFalse(sampler.disturbance([[2.0, 1, 0]] * 60)["disturbed"])
    def test_unfocused_but_idle_is_fine(self):
        self.assertFalse(sampler.disturbance([[3.0, 0, 0]] * 60)["disturbed"])  # nobody touched the PC
    def test_busy_cpu(self):
        d = sampler.disturbance([[4.0, 1, 0]] * 40 + [[40.0, 1, 0]] * 20)
        self.assertTrue(d["disturbed"]); self.assertTrue(any("CPU" in r for r in d["reasons"]))
    def test_someone_using_another_window(self):
        d = sampler.disturbance([[3.0, 0, 1]] * 15 + [[3.0, 1, 0]] * 45)
        self.assertTrue(d["disturbed"]); self.assertIn("another window", d["reasons"][0])
    def test_no_data(self):
        self.assertIsNone(sampler.disturbance([[None, 0, 0]] * 5)["disturbed"])

class Matrix(unittest.TestCase):
    def run_with(self, bg, status="valid", samples=1):
        d = Path(tempfile.mkdtemp()); (d / "resources.json").write_text(json.dumps({"background": bg, "samples": samples}))
        return matrix.mark_disturbed({"status": status, "out": str(d)})
    def test_disturbed_valid_run_is_rerun(self):
        r = self.run_with({"disturbed": True, "reasons": ["x"]})
        self.assertEqual(r["status"], "disturbed"); self.assertEqual(r["reasons"], ["x"])
    def test_only_clean_is_valid(self):
        self.assertEqual(self.run_with({"disturbed": False})["status"], "valid")
        self.assertEqual(self.run_with(None)["status"], "invalid")
        self.assertEqual(self.run_with({"disturbed": None})["status"], "invalid")
        self.assertEqual(self.run_with({"disturbed": False}, samples=0)["status"], "invalid")
    def test_invalid_stays_invalid(self):
        self.assertEqual(self.run_with({"disturbed": True, "reasons": []}, "invalid")["status"], "invalid")

if __name__ == "__main__":
    unittest.main()
