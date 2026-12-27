"""Resolve the actual matrix commands offline, stopping at the download boundary."""
import json
import sys
import unittest
from pathlib import Path
from unittest.mock import patch

import matrix

with patch.object(sys, "path", [str(matrix.RUNNER.parent), *sys.path]):
    import run_local


class ArcGC(unittest.TestCase):
    def test_isolated_flight(self):
        spec = json.loads((matrix.HERE / "archive" / "configs-arc-gc.json").read_text())
        self.assertIs(spec["real_terrain"], True)
        self.assertEqual(spec["rounds"], 6)
        off, on, ablation = spec["configs"]
        self.assertEqual(on["baseline"], off["name"])
        self.assertEqual(ablation["baseline"], on["name"])
        self.assertEqual(ablation["props"], {**on["props"], "vesper.engine.entityglow": "off"})
        self.assertEqual(set(matrix.toggled_modules(off).values()), {"off"})

        catalog = (run_local.BASE / "resources/catalog.tsv").read_text(encoding="utf-8")
        rows = [line.split("\t") for line in catalog.splitlines() if line.strip()]
        excluded = set("AANobbMI EIa1eiMm ONZm0H7Y PtjYWJkn SfMw2IZN YL57xq9U alhWWxax fxxUqruK hoTWysuQ znQnhrkQ".split())
        self.assertTrue(excluded <= {r[2] for r in rows})
        reference = None
        for arm in spec["configs"]:
            with self.subTest(arm=arm["name"]):
                self.assertEqual(matrix.validate_config(arm), [])
                required = set() if arm is off else {"taskbudget", "frameclock"}
                if arm is on:
                    required.add("entityglow")
                self.assertEqual(set(arm.get("expect_on", [])), required)
                self.assertEqual(arm["props"]["vesper.bench.path"], "fly")
                cmd = matrix.command(arm, "seed", None, 200, "offline", "--setup-file")
                setup = json.loads(Path(cmd[cmd.index("--setup-file") + 1]).read_text())
                omit = {v for flag, v in zip(cmd, cmd[1:]) if flag == "--exclude"}
                self.assertEqual(omit, excluded | {"dynamic-fps"})
                with patch.object(run_local, "get", lambda url, path, digest: path):
                    jars = {p.name for p in run_local.mods(setup, omit)}
                picked = {r[2]: r for r in rows if r[3] in jars}
                self.assertNotIn("rrls", {r[1] for r in picked.values()})
                self.assertIn("vulkanmod", {r[1] for r in picked.values()})
                self.assertFalse(excluded.intersection(picked))
                for row in picked.values():
                    if len(row) > 6 and row[6]:
                        self.assertFalse(set(row[6].split(",")) - picked.keys(), row[1])
                if reference is None:
                    reference = jars
                self.assertEqual(jars, reference)


if __name__ == "__main__":
    unittest.main()
