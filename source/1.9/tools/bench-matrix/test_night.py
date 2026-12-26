import json
import tempfile
import unittest
from pathlib import Path
from types import SimpleNamespace
from unittest.mock import patch

import campaign as c


class Night(unittest.TestCase):
    def setUp(self):
        tmp = tempfile.TemporaryDirectory()
        self.addCleanup(tmp.cleanup)
        root = Path(tmp.name)
        for change in (patch.object(c, "ROOT", root), patch.object(c, "GAME", root),
                       patch.dict(c.os.environ, {"VESPER_UNTIL": "inf", "VESPER_BENCH_EULA": ""})):
            change.start()
            self.addCleanup(change.stop)
        self.args = SimpleNamespace(phase="night", jar="fake", accepted=False)

    def test_plain(self):
        self.assertEqual(c.band("average_fps", [-100+100/.967, 5, -100+100/.928]),
                         "FPS: between 3.3% and 7.2% lower with the engine.")
        self.assertIn("24 pairs", c.power(12, 4))
        rows = [({k: 100 for k in c.paired.PRIMARY},
                 dict.fromkeys(c.paired.PRIMARY, 100+i%2)) for i in range(12)]
        for a, b in rows:
            b["peak_ram_mib"] *= 2
            a["stutter_flag"] = 1
        result = c.paired.estimate(rows)
        self.assertEqual(result["stutters"], [12, 0])
        self.assertEqual(result["verdict"], "no relevant difference")

    def test_resume(self):
        with patch.object(c.subprocess, "run", side_effect=[
                SimpleNamespace(returncode=i) for i in (22, 0, 20, 21)]) as fake:
            args = self.args, c.ROOT / "batch", {}, "normal", 4
            c.run(*args)
            self.assertEqual(fake.call_count, 2)
            for _ in range(2):
                with self.assertRaises(c.Pause):
                    c.run(*args)

    def test_consent(self):
        with patch("builtins.input", return_value="no") as ask:
            for _ in range(2):
                self.assertIn("skipped", c.server(self.args))
            ask.assert_called_once()

    def test_order_and_failure(self):
        seen = []

        def fake(args, batch, plan, scene, n):
            seen.append(batch.name)
            if batch.name == "short-sodium-fly":
                raise ValueError("native crash")

        with patch.object(c, "prepare"), patch.object(c, "server", return_value=""), \
                patch.object(c, "run", fake), patch.object(c, "pilot", return_value=({}, 12, 2, 90)):
            c.schedule(self.args)
        self.assertEqual(len(seen), 19)
        self.assertEqual(seen[10:13], ["A-sodium-normal", "A-sodium-combat-hud", "A-vulkanmod-normal"])
        self.assertIn("native crash", (c.ROOT / "night.txt").read_text(encoding="utf8"))

    def test_partial(self):
        self.args.phase = "report"
        batch = c.ROOT / "A-sodium-normal"
        batch.mkdir()
        (c.ROOT / "design.json").write_text(json.dumps({"sodium/normal": dict(
            plan={"identity": {}}, pairs=12, detectable_pct=4)}))
        (batch / "state.json").write_text(json.dumps(dict(identity={}, runs=[dict(round=1, status="valid")])))
        with patch.object(c.paired, "report", side_effect=AssertionError) as judge:
            c.schedule(self.args)
            judge.assert_not_called()
        report = (c.ROOT / "report.txt").read_text(encoding="utf8")
        for word in ("in progress", "not started", "finished"):
            self.assertIn(word, report)

    def test_exit(self):
        for status in ("timeout, exit code 0", "frozen, exit code 0", "exited, exit code 10",
                       "failed (exit 1), exit code 1", ""):
            self.assertFalse(c.matrix.clean_exit("Status " + status))
        self.assertTrue(c.matrix.clean_exit("Status exited, exit code 0 after 10 s"))

    def test_inputs(self):
        with patch.object(c.matrix, "check_idle"), patch.object(c.matrix, "digest", return_value=c.SHA), \
                patch.object(c.shutil, "disk_usage") as disk, patch.object(c.subprocess, "check_output") as java, \
                patch.object(c.socket, "create_connection", side_effect=OSError):
            disk.return_value.free = 0
            with self.assertRaisesRegex(SystemExit, "Disk"):
                c.preflight(self.args)
            disk.return_value.free = 50 * 2**30
            java.return_value = "javac 17"
            with self.assertRaisesRegex(SystemExit, "JDK 21"):
                c.preflight(self.args)
            java.return_value = "javac 21.0.1"
            with self.assertRaisesRegex(SystemExit, "internet"):
                c.preflight(self.args)
        with patch.object(c, "guard", side_effect=c.Pause("stop")), self.assertRaises(c.Pause):
            c.prepare(self.args, "normal")

    def test_worlds(self):
        with patch.object(c.matrix, "check_idle"), patch.object(c.matrix, "require_terrain"), \
                patch.object(c.subprocess, "run") as fake:
            with self.assertRaises(ValueError):
                c.prepare(self.args, "far")
            self.assertIn("--cpu-scene", fake.call_args.args[0])
            normal = Path(c.world("normal"))
            normal.mkdir(parents=True)
            (normal / "level.dat").write_bytes(b"seed")
            c.prepare(self.args, "fly")
            self.assertEqual((Path(c.world("fly")) / "level.dat").read_bytes(), b"seed")
