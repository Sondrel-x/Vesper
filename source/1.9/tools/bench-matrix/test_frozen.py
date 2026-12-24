import json
import subprocess
import sys
import tempfile
import unittest
from pathlib import Path

import frozen
import matrix


class FrozenTests(unittest.TestCase):
    def test_pairs(self):
        with tempfile.TemporaryDirectory() as folder:
            path = Path(folder) / "pair.json"
            for renderer in frozen.RENDERERS:
                for scene in frozen.SCENES:
                    spec = frozen.pair(renderer, scene)
                    off, on = spec["configs"]
                    self.assertEqual(off["props"], {**on["props"], "vesper.engine": "off"})
                    self.assertFalse(matrix.toggled_modules(on))
                    self.assertEqual(off["setup_file"], on["setup_file"])
                    self.assertEqual(matrix.balanced_order([off, on], 2), [on, off])
                    path.write_text(json.dumps(spec))
                    subprocess.run([sys.executable, "-B", matrix.__file__, "--dry-run",
                                    "--configs", str(path), "--world", "offline"],
                                   check=True, stdout=subprocess.DEVNULL)

    def test_evidence(self):
        with tempfile.TemporaryDirectory() as folder:
            path = Path(folder) / "vesper-engine.json"
            off, on = frozen.pair("sodium", "normal")["configs"]
            self.assertTrue(matrix.check_modules(on, path))

            def write(**states):
                path.write_text(json.dumps(dict(environment=dict(profile="sodium"),
                                                modules={k: dict(state=v) for k, v in states.items()})))

            write()
            self.assertTrue(matrix.check_modules(off, path))
            write(new="off")
            self.assertTrue(matrix.check_modules(on, path))
            self.assertFalse(matrix.check_modules(off, path))
            write(new="on", other="on", dormant="off")
            self.assertTrue(matrix.check_modules(off, path))
            self.assertTrue(matrix.check_modules(on, path, path.stat().st_mtime + 10))
            with self.assertRaises(ValueError):
                frozen.pair("sodium", "normal", path, "dormant")
            reduced, full = frozen.pair("sodium", "normal", path, "new")["configs"]
            self.assertFalse(matrix.check_modules(full, path))
            self.assertTrue(matrix.check_modules(reduced, path))
            write(new="off", other="on")
            self.assertFalse(matrix.check_modules(reduced, path))
            self.assertTrue(matrix.check_modules(full, path))
