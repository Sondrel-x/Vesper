"""py -m unittest test_collect   (starts no game and downloads nothing)"""
import hashlib
from pathlib import Path
import tempfile
import unittest
from unittest import mock

import collect


class CollectTest(unittest.TestCase):
    def setUp(self):
        self.plan = collect.load_plan()
        self.step = {s["name"]: s for s in collect.steps(self.plan)}

    def test_flags(self):
        flags = {n: collect.props(s, self.plan) for n, s in self.step.items() if not s.get("refusal")}
        self.assertEqual(len(flags), 8)
        for control in ("vanilla", "sodium", "vulkanmod"):
            self.assertEqual(flags[control]["vesper.engine"], "off")
        self.assertEqual(flags["standalone"]["vesper.engine.vesperterrain"], "on")
        self.assertEqual(flags["restart"]["vesper.engine.vesperterrain"], "on")
        self.assertEqual(flags["restart"]["vesper.gate.fail"], self.plan["restart"]["forceFailure"])
        self.assertEqual(flags["restart"]["vesper.gate.shots"], "")
        self.assertEqual([n for n, f in flags.items() if "vesper.gate.change" in f], ["standalone"])
        self.assertEqual([n for n, f in flags.items() if "vesper.preset" in f], ["boost-engine"])

    def test_no_benchmark(self):
        for step in self.step.values():
            if not step.get("refusal"):
                self.assertFalse([k for k in collect.props(step, self.plan) if k.startswith("vesper.bench.auto")])

    def test_setups(self):
        self.assertEqual(collect.folder(self.step["restart"]), "gate-standalone")
        setup, exclude = collect.spec(self.step["vulkanmod"])
        self.assertEqual(setup["name"], "gate-vulkanmod")
        self.assertIn("AANobbMI", exclude)

    def test_running_games(self):
        listing = ("10\tjavaw.exe\tjavaw -jar Vesper.jar\n11\tjava.exe\tjava net.fabricmc.loader.impl.launch.knot.KnotClient\n"
                   "12\tjavaw.exe\t\n13\tMinecraft.Windows.exe\tx\n")
        self.assertEqual(len(collect.games(listing)), 3)
        self.assertEqual(collect.games(""), [])

    def test_foreign_folder_is_kept(self):
        with tempfile.TemporaryDirectory() as tmp, mock.patch.object(collect, "LOCAL", Path(tmp)):
            (Path(tmp) / "gate-x").mkdir()
            (Path(tmp) / "gate-x" / "file").write_text("keep")
            with self.assertRaises(collect.Refused):
                collect.fresh_folder("gate-x")
            self.assertTrue((Path(tmp) / "gate-x" / "file").exists())
            made = collect.fresh_folder("gate-y")
            (made / "old").write_text("old")
            self.assertFalse((collect.fresh_folder("gate-y") / "old").exists())

    def test_cached_only(self):
        with tempfile.TemporaryDirectory() as tmp:
            jar = Path(tmp) / "a.jar"
            jar.write_bytes(b"a")
            missing = []
            get = collect.cached_only(missing)
            get("https://invalid.example/a.jar", jar, hashlib.sha512(b"a").hexdigest())
            self.assertEqual(missing, [])
            get("https://invalid.example/a.jar", jar, "0" * 128)
            get("https://invalid.example/b.jar", Path(tmp) / "b.jar")
            self.assertEqual(len(missing), 2)


if __name__ == "__main__":
    unittest.main()
