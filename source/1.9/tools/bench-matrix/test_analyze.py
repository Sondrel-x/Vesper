"""Run with py test_analyze.py."""
import csv
import json
import subprocess
import sys
import tempfile
import unittest
from pathlib import Path

import analyze


class ReportTests(unittest.TestCase):
    def test_terrain_and_gc(self):
        with tempfile.TemporaryDirectory() as tmp:
            batch = Path(tmp)
            runs = []
            for i, (fps, sections) in enumerate([(240, 5000), (250, 4800), (245, 5100), (245, 550), (510, None)]):
                d = batch / str(i)
                d.mkdir()
                (d / "benchmark-rows.csv").write_text(f"t,{fps},100,80,9000,b,c,4,220,20,60,3,12\n")
                module = {"state": "on", "sectionsAdmitted": sections}
                (d / "vesper-engine.json").write_text(json.dumps({"modules": {"uploadbudget": module}}))
                runs.append(dict(config="sodium", status="valid", out=str(d), alloc_est_mib_s=42))
            (batch / "state.json").write_text(json.dumps({"real_terrain": True, "runs": runs}))
            state, groups = analyze.collect(batch)
            self.assertEqual(len(groups["sodium"]["rows"]), 4)
            rows = analyze.attempt_rows(state, {})
            self.assertEqual([r["status"] for r in rows], ["valid"] * 3 + ["invalid", "valid"])
            self.assertIn("sectionsAdmitted", rows[3]["reasons"])
            self.assertEqual(rows[4]["fps_outlier"], "high")
            self.assertEqual([float(rows[0][k]) for k in ("gc_count", "gc_ms")], [3, 12])
            self.assertNotIn("alloc_est_mib_s", rows[0])

    def test_flight_without_uploadbudget(self):
        with tempfile.TemporaryDirectory() as tmp:
            state = {"configs": [{"name": "vk", "props": {"vesper.bench.path": "fly"}}], "runs": []}
            for i, summary in enumerate(["768 blocks, waited 0.0", "670 blocks, waited 6.1", "missing", "120 blocks, waited 0.0"]):
                d = Path(tmp) / str(i)
                d.mkdir()
                (d / "local-run.log").write_text(f"Vesper benchmark fly: {summary} s for terrain")
                state["runs"].append(dict(config="vk", round=i, status="valid", out=str(d), dir=str(d)))
            self.assertEqual(analyze.validate_terrain(state), [])  # legacy batch
            state["real_terrain"] = True
            self.assertEqual(analyze.validate_terrain(state), [("vk", 2), ("vk", 3)])
            self.assertEqual(state["runs"][0]["measurements"]["fly_blocks"], 768)

    def test_fps_flags_use_full_sample(self):
        state = {"real_terrain": True, "runs": [
            dict(config="x", round=i, status="valid", out=".", measurements={"average_fps": fps})
            for i, fps in enumerate([100, 100, 200, 200, 200, 40, 320])]}
        self.assertEqual(analyze.validate_terrain(state), [])
        self.assertEqual([r["measurements"].get("fps_outlier") for r in state["runs"]],
                         [None] * 5 + ["low", "high"])
        self.assertEqual(analyze.validate_terrain(state), [])

    def test_permutations(self):
        for n, expected in [(3, .2), (4, 4 / 70), (5, 12 / 252)]:
            p, exact = analyze.permutation(list(range(n)), list(range(n, 2*n)), n)
            self.assertTrue(exact)
            self.assertEqual(p, expected)
        args = ([0] * 9, [1] * 9, 1)
        result = analyze.permutation(*args)
        self.assertFalse(result[1])
        self.assertGreater(result[0], 0)
        self.assertEqual(result, analyze.permutation(*args))

    def test_reports(self):
        with tempfile.TemporaryDirectory() as tmp:
            batch = Path(tmp)
            cases = {"base": (100, 80, 60), "fast": (120, 90, 70),
                     "noise": (100, 80, 60), "rough": (140, 80, 30),
                     "slow": (70, 50, 40), "single": (200, 100, 80)}
            runs = []
            for name, values in cases.items():
                for i in range(1 if name == "single" else 5):
                    out = batch / f"{name}-{i}"
                    out.mkdir()
                    runs.append(dict(config=name, status="valid", out=str(out)))
                    avg, low, tail = values
                    if name == "noise":
                        avg += [-1, 1, 0, -1, 1][i]
                    avg, low, tail = (v + i - 2 for v in (avg, low, tail))
                    (out / "resources.json").write_text(json.dumps({"vram_game_mib": 800 if name == "fast" else 1000}))
                    with (out / "benchmark-rows.csv").open("w", newline="") as f:
                        writer = csv.DictWriter(f, fieldnames=analyze.HEADER)
                        for _ in range(2):
                            writer.writerow(dict(time=i, average_fps=avg, low_1_percent=low,
                                                 low_0_1_percent=tail, gc_ms=0, median_fps=avg, p999_ms=17))
            state = dict(configs=[dict(name=name) for name in cases], runs=runs)
            (batch / "state.json").write_text(json.dumps(state))
            report = batch / "result.json"

            def cli(script, *args):
                return subprocess.check_output([sys.executable, Path(__file__).with_name(script),
                                                *args], text=True)

            text = cli("analyze.py", batch, "--baseline", "base", "--recommend", "--json", report, "--rows", batch / "rows.csv")
            with (batch / "rows.csv").open() as f:
                row = next(csv.DictReader(f))
                self.assertEqual(float(row["p999_ms"]), 17)
                self.assertEqual(float(row["vram_game_mib"]), 1000)
            configs = json.loads(report.read_text())["configs"]
            fast = configs["fast"]["comparisons"]
            self.assertEqual(fast["median_fps"]["ratio"], 1.2)
            self.assertEqual(fast["vram_game_mib"]["difference"], -200)
            self.assertIn("GPU-wide peak minus idle", text)
            self.assertIn("800 (-20", text)
            self.assertEqual(fast["average_fps"]["ratio"], 1.2)
            self.assertGreater(fast["average_fps"]["ci"][0], 0)
            self.assertEqual(fast["average_fps"]["p"], 12 / 252)
            self.assertTrue(fast["average_fps"]["sig"])
            self.assertIsNone(fast["gc_ms"]["ratio"])
            self.assertEqual(configs["rough"]["flags"], ["lows!"])
            self.assertEqual(configs["single"]["runs"], 1)
            self.assertIn("1 (too few)", text)
            self.assertIn("drop in lows: fast (120 FPS)", text)
            self.assertIn("hurts consistency: rough", text)
            self.assertIn("on measured metrics: noise\n", text)
            state["configs"][1]["alternate_baseline"] = "noise"
            (batch / "state.json").write_text(json.dumps(state))
            original_rows = (batch / "rows.csv").read_bytes()
            cli("analyze.py", batch, "--alternate-baseline")
            alternate = json.loads((batch / "report-alternate.json").read_text())
            self.assertEqual(alternate["configs"]["fast"]["baseline"], "noise")
            with (batch / "rows-alternate.csv").open() as f:
                self.assertEqual({r["baseline"] for r in csv.DictReader(f) if r["config"] == "fast"}, {"noise"})
            self.assertEqual((batch / "rows.csv").read_bytes(), original_rows)
            ablation = cli("ablate.py", "report", batch)
            for name, verdict in [("fast", "hurts"), ("slow", "helps"),
                                  ("noise", "no measurable effect")]:
                self.assertRegex(ablation, rf"\| {name} .*\| {verdict} \|")


if __name__ == "__main__":
    unittest.main()
